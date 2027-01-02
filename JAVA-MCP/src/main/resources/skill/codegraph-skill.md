# CodeGraph 使用技能

本技能说明如何用 CodeGraph 的 MCP 工具在 Java 仓库里省掉反复 grep 的轮次，并如实读出结果的证据层级与覆盖缺口。
图谱由 `codegraph index <repo>` 构建（增量：只重解析内容哈希变化的文件），数据落在 `<repo>/.codegraph/graph.db`。

## 工具速查（8 个）

| 工具 | 用途 | 关键参数 |
|---|---|---|
| `explore` | 定位符号 + 上下文包：按关键字/名称打分，返回定位、源码切片、一跳关系；默认再给按文件分组源码、调用链、影响摘要、相关测试、下一步 | `query`，`mode`(auto)，`limit`(8)，`includeSource`(true)，`detail`(normal)，`compact`(false)，`maxTokens`(4000) |
| `callers` | 谁调用了它（反向 CALLS，可逐层；默认沿接口/父类分发边 DISPATCHES_TO 扩展） | `symbol`，`depth`(1, 最大 3)，`limit`(50)，`includeImplementations`(true)，`compact`，`maxTokens` |
| `impact` | 改动影响面（反向 CALLS + EXTENDS/IMPLEMENTS + REFERENCES_TYPE + DISPATCHES_TO） | `symbol`，`depth`(3, 最大 6)，`limit`(100)，`includeImplementations`(true)，`compact`，`maxTokens` |
| `affected-tests` | 受影响测试（静态可达 + 可选 JaCoCo 覆盖率；每条带 risk/reason/why/via/confidence/evidence；顶层 confidence/runAllFallback/caveat） | `symbol`，`depth`(4, 最大 8)，`limit`(100)，`includeImplementations`(true)，`coverage`(可选：jacoco.xml/目录/@stored)，`shadow`(false)，`compact`，`maxTokens` |
| `change-context` | git 改动上下文：改动文件→变更符号→影响→测试→最小阅读集→风险分级 | `base`，`files`(数组)，`format`(json)，`compact`，`maxTokens` |
| `index-status` | 图谱新鲜度与健康：stale、待同步改动、git 状态、覆盖率、索引锁、journal_mode | `sync`(false，true 时先同步) |
| `sync` | 立即增量同步图谱（只重解析变化文件） | `force`(true) |
| `overview` | 仓库全景：规模/覆盖率、构建模块与模块依赖、包分布、Spring 路由/组件/JPA 实体/仓库、质量摘要（环/死代码/复杂度） | `limit`(10) |

## explore 的 mode 怎么选

- `mode="auto"`（默认）：符号匹配 + context pack —— `files`（按文件分组源码）、`callPaths`（调用链）、`impact`（影响摘要 count+top）、`tests`（相关测试，带 risk）、`nextSteps`。问「某功能/流程怎么实现」用这个。
- `mode="symbol"`：只要匹配列表（定位、源码、一跳关系），最小输出。
- `mode="flow"`：以调用链为主（最多 3 个根、4 跳、每层 3 分支、8 条链），链上符号所在文件也一并给源码。问「下单流程 handler→service→repo→entity」用这个。
- `mode="area"`：按包看区域概览（匹配类型按包分组并补全同包类型）。问「这个包/模块里有什么」用这个。
- 查询为空时：`hint` 列出图谱中的类型示例，`nextSteps` 给出可执行的下一步命令。

## symbol 怎么写

- 全限定名：`com.acme.shop.OrderService`
- 方法：`com.acme.shop.OrderService#placeOrder` 或 `OrderService#placeOrder`
- 也可用 `OrderService.placeOrder`（最后一个点自动当作 `#`）
- 唯一简单名：`placeOrder`、`PricingCalculator`
- 重载方法：`OrderService#placeOrder(String,double)`（参数写简单类型名）

拿不准就直接把 `explore` 返回的 `key` 字段原样传给其他工具，这是最稳的写法。

## 输出预算与精简（先看这个）

- 所有带 `maxTokens` 的工具在 MCP 下默认 `maxTokens=4000`。返回里的 `budget` 块：
  - `truncated: true` 表示被裁剪过；`omitted` 给出 `sourceDropped`（丢了多少段源码）/ `relationsTrimmed`（去掉多少条关系）/ `itemsDropped`（省略多少条尾部结果）。
  - `returnedCount` 是主列表实际返回条数；顶层计数类字段（`callerCount`/`impactCount`/`testCount`/`changedSymbolCount` 等）仍是裁剪前总数。
  - `next` 是重新取数的建议命令（通常加大 `maxTokens` 或改用 `compact`/`detail=brief`）。按它再取，不要硬猜被省掉的内容。
- 裁剪顺序固定：explore pack 先丢 files 源码 → matches 源码 → matches 关系 → callPaths → tests → impact.top → area → files 条目 → nextSteps → matches 尾部；change-context 先丢 markdown → tests → impacted → minimalReadSet → changedSymbols → changedFiles；其他工具从尾部省略。**不会从字符串中间截断**。
- `compact: true`：符号对象压成 `{key,kind,name,file,line}`，去掉 `source`/`relations`/`signature`/`javadoc`，适合先要结构、后按需读取源码。
- `explore.detail`：`brief` 不返回源码、每方向最多 3 条关系；`normal` 默认（源码最多 60 行、每方向最多 5 条关系）；`full` 含 `javadoc`/`modifiers` 与更长源码（120 行）。

## 典型工作流

1. **摸清一个流程**：`explore("下单 placeOrder", mode="auto")` → `matches` 定位 + `files` 源码 + `callPaths` 调用链 + `impact`/`tests` 摘要；想看更深的链再 `mode="flow", detail="brief"`。
2. **评估某方法的改动影响**：`impact("OrderService#placeOrder", depth=3)` → `impacted` 按 `distance` 分层，每条带 `edgeKind`（CALLS 调用 / EXTENDS 继承 / IMPLEMENTS 实现 / REFERENCES_TYPE 类型依赖）、`callSite` 与 `tier`。
3. **挑回归测试**：`affected-tests("PricingCalculator#calculate")` → 每条给 `testClass`/`testMethod`/`file:line`/`distance`/`reachedThrough`/`risk`（1 跳 HIGH / 2 跳 MEDIUM / 更远 LOW）/`reason`（`static`/`coverage`/`both`）/`why`（可读理由）/`via`（到达路径）/`evidence{static,coverage}`/`confidence`；顶层给 `confidence{level,score,basis}`、`runAllFallback`、`caveat`。传 `coverage`（`jacoco.xml` 文件 / per-test 报告目录 / `@stored` 用已导入库的覆盖率）把覆盖率证据合并进来：聚合报告只能提升整体置信度（目标是否覆盖见 `coverage.target`），按测试拆分的报告能把测试标为 `both`/`coverage` 并可能关闭 `runAllFallback`；`shadow=true` 附 `shadow{建议运行集 vs 图中全部测试}` 差异（先观察再 gating）。
4. **反向追调用链**：`callers("OrderRepository#save", depth=2)` → `callsInto` 指向上游被调符号，`distance=2` 表示间接调用方；`unresolvedCalls` 提示同名未解析调用点数。
5. **改动一个类**：`impact("com.acme.shop.Order")` 会自动覆盖该类的全部方法/构造器/字段，也会带出子类（EXTENDS/IMPLEMENTS）和引用它的类（REFERENCES_TYPE，置信度 0.8）。
6. **改动前/Code Review**：`change-context(base="main")`（或 `files=[...]` 指定文件）→ 看 `riskSummary.level`、`changedSymbols[].reasons`、`tests`、`minimalReadSet`（先读哪几个文件）；需要贴报告用 `format="markdown"`。
7. **图谱是否新鲜**：`index-status` 看 `stale` 与 `pending`；MCP 每次查询前会自动做轻量 catch-up（默认 30 秒冷却，检测到改动才增量索引），也可以显式 `sync`。

## 结果怎么读

- `tier`（证据层级，绝不把猜测冒充精确；默认 `resolver=auto`＝JavaParser Symbol Solver 优先、失败回退启发式）：
  - `EXACT`：**声明级解析**成功（默认由 Symbol Solver 解析到仓库内声明的调用/构造/类型引用，以及声明的继承/实现），`resolver=symbol-solver`，置信度 1.0；`--resolver jdt`（Eclipse JDT 绑定解析，`resolver=jdt`）与 `--resolver scip`（导入 `index.scip`，`resolver=scip`）同样产出 `EXACT` 边；
  - `INFERRED`：启发式层（`resolver=java-ast`）推断——接收者类型可判定 + 参数个数唯一匹配的方法调用、类型依赖（0.8）、隐式默认构造指向类（0.6）；也用于 Solver 失败后 `auto` 兜底的快速层结果；
  - `HEURISTIC`：多个重载候选取最优，或参数类型不一致；
  - `NAME_ONLY`：仅凭全局唯一方法名兜底（0.3；`auto` 下这类兜底结果**不落边**，改记未解析 `SOLVER_UNRESOLVED`，避免跨类型假边）。
- `affected-tests` 证据口径（v0.5）：
  - `reason`：`static`（仅静态反向可达）/ `coverage`（per-test 覆盖率证明该测试覆盖了受影响符号，静态不可达）/ `both`（两者皆有）；`why` 是可读说明，`evidence{static,coverage}` 是机器可读依据，`confidence`（数值）为 `both 0.9 / coverage 0.75 / static 0.5`。
  - 顶层 `confidence{level,score,basis}`：无覆盖率 `low/static-only`；仅聚合覆盖率且目标被覆盖 `medium/static+aggregate-coverage`；per-test 且目标被覆盖 `high/static+per-test-coverage`（证据不完整则 `medium`）；覆盖率显示目标完全未执行 `low/coverage-target-not-covered`。
  - `runAllFallback`：只有「per-test 覆盖率可用 + 目标被覆盖 + 所有建议测试都有 coverage 证据」才为 `false`；无覆盖率 / 聚合覆盖率 / 证据不完整都为 `true` —— CI 不要仅凭静态结果跳过其余测试。
  - `coverage` 块：`provided`、`aggregate`、`perTestAttribution`、`sources[]`（每份报告 matched/unmatched）、`target{covered,methods[]}`、`impactedCoveredCount/impactedTotal`；`unmatchedMethods` 是 JaCoCo 里无法映射到图谱符号的方法数（诚实披露）。
  - `shadow` 块（`shadow=true`）：`suggested`（建议运行集 key）、`allTests`（图中全部测试方法含 `inSuggested`）、`notSuggested`/`notSuggestedCount`、`extraInSuggested`、`suggestedCount`/`allCount`。
- `confidence`：随解析依据变化（1.0 / 0.8 / 0.6 / 0.3 等）；与 `tier` 一起看，低置信度边要人工核实。
- `graph` 状态块（每个查询结果都有）：
  - `indexedAt`：上次索引时间；`stale: true` 表示仓库里有比索引更新的 `.java` 文件。
  - `commit` / `dirty`：索引时的 git 提交与已跟踪文件是否有改动（非 git 仓库不出现）。
  - `coverage.parsed` / `failed`：成功解析与解析失败的文件数；`coverage.unresolvedRefs`：未解析引用数；`coverage.edgesByTier` / `edgesByResolver`：各层级/各解析来源边数；`coverage.exactRatio`：EXACT 边占比。
- `change-context` 风险口径：影响面 ≥10 → +3、≥3 → +2、≥1 → +1；无静态可达测试且（有依赖或可调用）→ +1；声明/签名行被改 → +1；≥4 HIGH、2–3 MEDIUM、≤1 LOW。`reasons` 写明每一条来源，`untestedChanges` 列出有依赖但无测试可达的变更。
- `DISPATCHES_TO`（v0.4）：接口/父类方法 → 实现/覆写方法（`EXACT`，resolver 优先 `symbol-solver`，结构级兜底 `java-ast`）。`callers`/`impact`/`affected-tests` 默认把二者视作同一组调用面：查实现方法会带出「经接口调用的调用方」，查接口方法会带出实现里的下游影响。`includeImplementations=false` 可关闭。
- Lombok：带 `import lombok.*` 的类会合成 `@Data/@Value/@Getter/@Setter/@Builder/@NoArgsConstructor/@AllArgsConstructor/@RequiredArgsConstructor/@Slf4j` 等成员（符号 `origin=lombok`），调用点默认 EXACT（fast 模式下 resolver 标 `lombok`）。
- 近似口径提醒：静态分析与 LSP 级语义不同，`symbol` 解析到声明类型（非运行时虚分派）；`cycles`/`dead-code`/`hotspots`/`coupling`/`complexity` 都是启发式（反射、动态代理、框架回调不可见）。
- `note` / `hint`：没有命中或没有调用方时给出的下一步建议（如增大 `depth`、换关键字、先 sync）。

## 文档检索与 ADR（v0.6.0，Schema v5）

- `explore` 新增两个 mode：`fts`（SQLite FTS5 全文检索：符号名/限定名/签名/Javadoc，返回 `matches[].snippet`）与 `docs`（检索 `documents` 表：Javadoc / 仓库 Markdown / `.codegraph/adr/*.md`，返回 `documents[]` 与关联 `matches`）。`mode=fts` 支持英文标识符前缀 + 中文短语（unicode61 tokenizer）；v0.8.3 起 FTS 无命中时自动用 LIKE 做子串兜底（`支付` 可匹配 `支付订单`），v0.8.4 起多词按空格拆分后逐词 AND（`支付 退款` 要求两个词都出现在同一符号/文档中），v0.8.5 起兜底不再限含汉字查询——任意非空查询在 FTS 无命中时都回退 LIKE 子串（驼峰/英文子串如 `pplyTax` 可命中 `applyTax`）；v0.8.6 起片段定位对 ASCII 大小写不敏感并保留原文高亮（`ALCULATES` 可命中 `Calculates` 并给出 `[alculates]`）。
- `index` 结束时自动刷新：`symbols_fts`（由 symbols 重建）、`documents` + `documents_fts`（Javadoc 来自 `symbols.javadoc`；README/docs 下 `.md` 与 `.codegraph/adr/*.md` 会入表并尝试关联内容中出现的仓库类型）、`external_types`（classpath 外的父类/父接口，如 `JpaRepository`）。
- ADR/memory：`codegraph memory add "<title>" --content "<text>" [--symbols k1,k2] [--repo <dir>]` 写 `.codegraph/adr/NNNN-slug.md`（仅仓库内目录）；`memory list|show <id>|search <query>` 查看与检索；`stats`/`overview` 含 `documents` 与 `externalParents` 摘要。
- `bench` 输出新增 `memory` 块：`peakHeapUsedBytes`（每次查询后堆 used 最大值，非 OS RSS）、`maxHeapBytes`、`gcCount`/`gcTimeMs`（全部 GarbageCollectorMXBean 增量）。

## 传输、报告与生态（v0.7.0）

- MCP 传输：默认 stdio；`codegraph mcp --http [--host 127.0.0.1] [--port 8765] [--path /mcp] [--token T]` 提供 **Streamable HTTP**（POST /mcp，单条/批量 JSON-RPC；initialize 返回 `Mcp-Session-Id`，后续请求须携带；通知 202；DELETE 结束会话；GET /mcp 支持 SSE（`Accept` 含 `text/event-stream` 时返回 200 事件流：初始注释 + 默认 15s 心跳 + 会话推送帧，DELETE 会话自动关流；显式只接受 JSON 的 Accept 返回 405；POST /mcp 自 v0.8.54 起按 Accept 协商，显式优先 SSE 时分块返回响应帧，默认/等权仍一次性 JSON）；Bearer 鉴权；工具与资源语义同 stdio）。
- 交互依赖图：`codegraph report --html [--out file.html] [--max-nodes N] [--check]` 生成单文件 HTML（类型级依赖图、缩放/平移/搜索/边过滤/节点详情/门禁徽标）；HTTP `GET /api/report?format=html`。
- CI 门禁：`codegraph install --ci` 写入 `.github/workflows/codegraph.yml`（index → report → `report --check --max-cycles --min-exact-ratio --max-unresolved --max-complexity` → 上传产物）；已有工作流默认不覆盖（`--force`）。
- jlink 运行时：`scripts/runtime.sh|.cmd` 生成 `dist/codegraph-mcp-<ver>-jre.zip`（包内 `runtime/`；Start 脚本优先用它，无需外部 JDK）。
- 多仓：多个仓库放在同一父目录下，对父目录 `index` 即共享图谱并可跨仓解析调用（git 改动用 `--files`）；git worktree 各自 `.codegraph/graph.db` 隔离，需各自索引。
- **workspace 清单（v0.7.1/v0.7.2）**：`codegraph workspace init [dir] [--force]` 扫描直接子目录中的 Java 仓库写入 `.codegraph/workspace.json`（保留已有 exclude）；`workspace add <相对路径> [dir]` / `workspace remove <name|path> [dir]` 增删仓库（支持嵌套路径）；`workspace exclude <相对路径|glob> [dir]` / `unexclude` 排除冲突文件或目录；`workspace list` / `workspace status`（逐仓 files/symbols/edges 计数、excludes、冲突、隔离）。**有清单时索引只覆盖清单内仓库**（`FreshnessManager` 同规则，清单外/被排除文件不会让图谱 stale）。
- **跨仓冲突隔离（v0.7.3）**：同一 FQN 被多个清单仓库声明时按「仓库命名空间」隔离——清单 `repos` 顺序中第一个声明仓库保留原名（canonical，如 `demo.Util`），其余仓库的该类型及其方法/字段/嵌套类型加 `<repo>::` 前缀（如 `appb::demo.Util`、`appb::demo.Util#hi()`），`qualified_name` 同步前缀；边/未解析引用/外部父类型/注解按「边所在文件所属仓库」改写端点，同仓调用落到本仓隔离符号、canonical 仓库调用落到原名。`index`/`stats`/`overview`/`workspace status` 的 `workspace` 块含 `conflictCount`、`conflicts[]`（`key`/`files`/`canonicalRepo`/`isolated`/`scoped`）、`isolated`、`scopedCount`、`scoped[]`；`doctor` 的 `workspace` 检查提示已隔离（仍建议 `workspace exclude` 消除冲突）。冲突集合或清单变化时增量索引自动升级为全量重建（`meta.workspace_scope_sig` 比较）；查询隔离符号直接传隔离 key（`callers "appb::demo.Util#hi()"`）。跨仓按 FQN 引用冲突类型时 canonical 优先（无法区分调用方意图），需精确到非首个仓库请用 `workspace exclude` 或直接以隔离 key 查询。
- **workspace 收尾（v0.7.4）**：`workspace init [dir] [--deep] [--depth 1..5]` 支持递归发现嵌套仓库（`--deep` 等价 `--depth 3`，默认 1 保持只扫描直接子目录；遇到「像 Java 仓库」的目录即记录并停止向下深入，跳过隐藏/`target`/`build` 等）；`workspace add <相对路径> [dir] [--force]` 校验目录像 Java 仓库（`pom.xml`/`build.gradle(.kts)`/`src/main/java`/浅层 `.java`；`--force` 可跳过），拒绝根目录 `.` 与 `..`/绝对路径，拒绝与已有仓库路径重叠（嵌套包含/被包含，提示先 `workspace remove`）；`workspace status` 增加 `unlisted`（检测到但未列入清单的 Java 仓库）与对应 `hint`；v0.8.3 起支持 `--deep`（等价 3）与 `--depth 1..5` 加深扫描；v0.8.52 起 `status.unlisted` 默认扫 3 层（此前 2 层）。
- **JDT 完整接管（v0.8.0，M-10 完成）**：`--resolver jdt` 下无 Lombok 的仓库**不再初始化 Symbol Solver**（`precise.solver="skipped"`）：继承（`typeFacts`，仓库外父类型 FQN 入 `external_types`）、调用（`callFacts`）、类型引用（`refFacts`，只在仓库内类型间建 `REFERENCES_TYPE`）与方法覆写（`overrideFacts`，生成 `DISPATCHES_TO`）四类事实全部来自一次 JDT 批量绑定解析，全部边为 `EXACT`/`resolver=jdt`；JDT 对某文件无事实（绑定恢复失败）时退回 AST 简单名解析（`INFERRED`，不记类型缺口）。使用 Lombok 的仓库保留 Solver 兜底（JDT 无注解处理，看不到合成成员），`precise.solver="enabled"`；JDT 初始化失败自动回退 `auto`（需 Solver）或 `fast`，`precise.fallback` 记录原因。实测 Sa-Token（1,034 文件，无 Lombok）：jdt 17.8–18.3 s（v0.7.1 55.7 s，约 3×；auto 88.8 s → 约 5×），边数/未解析与 Solver 基线基本一致（11,767 vs 11,782；3,930 vs 3,934）。
- **JDT 限制修复（v0.8.1）**：varargs 覆写（`run(String...)`）按组件类型 `String` 与符号 key 对齐，重载下不再丢失 `DISPATCHES_TO`；JDT 使用全部源码根（发现上限 1024），Symbol Solver 仍只取前 128 个；Lombok 判定结果复用，不再对全仓做第二次 `usesLombok` 扫描。
- **v0.8.3 检索与推断修复**：Gradle classpath 推断递归扫描子模块 `build.gradle(.kts)`（与 Maven 多模块对齐）；`SolverContext.readPackage` 流式扫描并剥离注释（不再受 4KB 头部限制，长注释后的 `package` 不再误判源码根）；`explore mode=fts` / `docs` 中文子串用 LIKE 兜底；`workspace status --deep/--depth N` 加深 `unlisted` 扫描；仓库 `lib/` jar 上限按总量 400 生效并告警。
- **v0.8.4 同步与 POM 解析修复**：显式 `--classpath` 写入图谱元数据 `classpath`，自动同步/增量索引（`sync` / `watch` / MCP 自动同步）沿用，不再在首次增量同步后丢失外部依赖 jar；中文多词查询的 LIKE 兜底改为逐词 AND（与 FTS 的 AND 语义一致）；pom 解析不再截断（超 32MB 才跳过并告警）、自动剥离 UTF-8 BOM；`explore` usage 补全 `--mode ...|fts|docs`。
- **v0.8.5 同步与检索修复续**：显式 `--classpath` 变化（新增/替换/清空）在增量 `index` 时触发一次全量重建（比较元数据 `classpath`），未变文件不再保留旧解析边；`explore mode=fts` / `docs` 在 FTS 无命中时对任意非空查询回退 LIKE 逐词 AND 子串匹配（驼峰/英文子串可命中）；Gradle Groovy map 写法依赖（`group:`/`name|module:`/`version:`）纳入 classpath 推断。
- **v0.8.6 增量重建与自检健壮性修复**：SCIP 索引路径/内容（大小/mtime，元数据 `scip_sig`）变化时增量 `index` 自动全量重建，`--full` 未传 `--scip` 时沿用库中 `scip_file` 不再回退 auto；LIKE 兜底片段大小写不敏感定位并保留原文高亮；`doctor` 对损坏 `repo_root` 元数据不再崩溃（按目录不存在给 graph error）；`explore` 缺参用法补 `--mode ...|fts|docs`，`workspace status` 用法/帮助补 `--deep`/`--depth`。
- **v0.8.7 参数解析与元数据健壮性修复**：`--html`/`--ci`/`--launcher`/`--http` 补入布尔旗标表（后接位置参数不再被当选项值）；`--include-implementations` 仅当下一参数是布尔值（或已有位置参数）时才作为选项值，`callers --include-implementations com.acme.Foo#bar` 不吞符号；损坏 `repo_root` 元数据时 `explore` 源码读取按无源码降级、`change-context` 返回结构化 `error`、HTTP `/api/doctor` 返回 200 + `ok=false`。
- **v0.8.8 编号与删除文件修复**：`memory add` ADR 编号改为已有最大编号 + 1（删除中间 ADR 后不再冲突）；`change-context` git 差异含删除文件（`--diff-filter=ACMRD`），删除的 `.java` 进入 `changedFiles`（未重新索引时旧符号按整文件变更提示影响面）。
- **v0.8.9 死代码可见性与报告字节数修复**：`dead-code` 有效可见性按最外层类型可见性降级（包级私有类里的 public 方法不再按 public 豁免，默认进入候选）；`report --html` 的 `bytes` 改为 UTF-8 字节数。
- **v0.8.10 子进程超时与覆盖率会话修复**：`Git.run` 与 `install` 的 java 版本探测改为独立读线程收集输出 + 主线程按超时 `waitFor` 强制终止（此前先读输出再等待导致超时不生效）；`JaCoCoXml` 解析根下 `<sessioninfo id>` 填充 `Report.sessions`，`coverage import` / `test-impact publish` 输出新增 `sessions`。
- **v0.8.11 静态托管与命令输出修复**：静态托管直接使用 `getRequestURI().getPath()`（已解码一次），不再二次 `URLDecoder`（文件名含 `+`/`%` 的页面可访问）；`memory search` 无库兜底关闭目录流并跳过 `*.md` 目录；`change-context --markdown` 排序副本，不改变 JSON 中 `changedSymbols` 顺序。
- **v0.8.12 参数、workspace 路径与扫描口径修复**：布尔旗标支持 `--flag=true/false`（非法布尔值报中文错误）；`workspace add` 拒绝任意路径段为 `..`；`SourceScanner` 与 `rebuildDocuments` 跳过 `临时产物`（及 `.gradle/.vscode/.mvn`），与 `Workspace.SKIP_DIRS` 口径一致。
- **v0.8.13 记忆文件过滤与命令退出码修复**：`memory list/show/findAdr/add` 跳过名为 `*.md` 的目录（统一 `Files.isRegularFile`）；`sync` 在 `no-index`/`repo-missing`/`sync-failed*` 返回退出码 1；`install` 冲突（`ok=false`）返回 1。
- **v0.8.14 ADR 编码与 workspace 状态修复**：`memory add --file/show/search/list` 按 UTF-8→GBK 回退读取 ADR（`util/Text.read`）；`workspace status` 的 `unlisted` 排除 `excludes` 命中的仓库；`Workspace.withoutRepo(null, ...)` 容忍 null。
- **v0.8.15 MCP 参数容错与 ADR 规范化修复**：MCP `ToolArgs.boolValue` 按布尔字面量解析（`true/false/1/0/yes/no/on/off`，非法值报中文错误，不再静默判 false）；`ToolArgs.intValue` 接受整数值的字符串浮点（如 `"8.0"`，小数/非数字报错）；`memory add` 标题换行折叠为空格，`--symbols` 去空白去空项并以 `", "` 连接。
- **v0.8.16 CLI 参数口径与文档索引修复**：`--include-implementations` 校验与 `Args`/`Main.boolOption`/`ToolArgs` 同口径（接受 `true/false/1/0/yes/no/on/off`）；`memory` 子命令未显式 `--db` 时默认库随 `--repo` 定位（`<repo>/.codegraph/graph.db`）；`rebuildDocuments` 读取 Markdown/ADR 按 UTF-8→GBK 回退（GBK 文档不再被静默跳过）。
- **v0.8.17 MCP schema 与参数校验修复**：MCP `change-context` 工具 schema（stdio + HTTP 两处）补 `head` 属性（此前 `additionalProperties=false` 会拒绝 `head`，与 handler/CLI `--head` 不一致）；`serve` 的 `PORT` 环境变量与 `--port` 同口径校验（1..65535，中文错误）；`Workspace.isExcluded` 的 `**/X` 通配模式可匹配根目录下的 `X`。
- **v0.8.18 MCP 参数校验与 workspace 深度修复**：HTTP `tools/call` 补齐 `inputSchema` 校验（`required`/`additionalProperties=false`/`enum`/整数范围/基础类型，与 stdio 一致，保留字符串布尔/整数值浮点容错）；`ToolArgs.intValue` 对 Number 与字符串统一拒绝小数/越界值；`workspace init/status` 显式 `--depth` 优先于 `--deep`。
- **v0.8.19 CLI 参数规格与 HTTP 参数校验修复**：CLI 缺值选项不再静默回退默认值（仅 `--coverage`/`--include-implementations` 允许裸旗标）；`test-impact select` 白名单补齐 `--depth/--limit/--max-tokens/--include-implementations/--no-implementations`；`workspace init` 已有清单先返回 `exists` 再扫描（嵌套仓库不再误报未发现）；HTTP `tools/call` 校验非对象 `arguments`、数组元素类型与可选参数 `null`。
- **v0.8.20 基准任务参数与 HTTP 查询参数修复**：`bench` 任务级 `compact`/`maxTokens` 覆盖全局默认（此前任务集标了 `compact:true` 实际未精简），任务参数 Number 拒绝小数/越界、布尔字面量按统一口径解析；HTTP 只读接口布尔查询参数接受 `true/false/1/0/yes/no/on/off` 并拒绝非法值，`/api/report?format=` 仅接受 `json/html/markdown`；CLI `--db=`/`--out=` 空值报「不能为空」。
- **v0.8.21 CLI 空值选项、HTTP 编码与 JSON 解析修复**：CLI `--repo=`/`--web=`/`--host=`/`--mode=`/`--detail=`/`--resolver=`/`--files=`/`--scip=`/`--file=`/`--path=`/`--client=`/`--rules-file=`/`--tasks=` 空值报「不能为空」（此前静默回退默认或落到当前目录，`serve --web=` 甚至把当前目录当静态根）；HTTP 查询参数非法 percent 编码由静默跳过改为 400；`change-context` 只拒绝 `..` 路径段，不再误伤 `Foo..bar.java` 等合法文件名；`MiniJson` 拒绝前导零/缺小数位/缺指数等非法 JSON 数字与字符串内未转义控制字符。
- **v0.8.22 CLI 空值与 MCP HTTP JSON-RPC 修复**：CLI 补充 `--coverage=`/`--test=`/`--min-exact-ratio=`/`--java=`/`--jar=` 空值报「不能为空」；`index ""`、`coverage import ""`、`test-impact publish ""` 报用法错误（此前 `index ""` 会索引当前目录）；MCP HTTP 缺 `Mcp-Session-Id` 的请求返回 HTTP 400（此前 200）；JSON-RPC `id:null` 按请求回包而非通知；无会话通知静默忽略并返回 202。
- **v0.8.23 CLI/HTTP 空值口径与覆盖率规格修复**：CLI/HTTP 数值参数显式空值（`--limit=`/`?limit=` 等）报「不能为空」；HTTP `?mode=`/`?detail=`/`?format=`/`?coverage=` 空值返回 400（此前静默回退默认/库内覆盖率）；`coverage=@STORED` 大小写与 CLI 一致；覆盖率规格 `label=`（空路径）与 `,`/`;`（仅分隔符）报错，不再扫描仓库根或静默返回空覆盖率。
- **v0.8.24 增量索引解析失败清理旧符号修复**：已成功索引的 Java 文件改为语法错误后，增量索引解析失败（`parse_ok=0`）会先删除该文件旧符号、边、未解析引用与注解，并清理其他文件中指向它的悬空边，不再保留过期符号；再次索引仍按哈希跳过坏文件不重试。
- **v0.8.25 CLI 空查询位置参数修复**：`explore ""`、`callers ""`、`impact ""`、`affected-tests ""`、`test-impact select ""` 显式空/纯空白查询参数报中文「用法」错误（退出码 2），不再返回「未找到符号: 」/空查询结果 JSON（此前 `explore ""` 退出码 0）。
- **v0.8.26 workspace 空目录参数修复**：`workspace init/list/status/add/remove/exclude/unexclude` 显式空 workspace 目录参数（如 `workspace init ""`、`workspace remove repo ""`）报「workspace 目录不能为空」（退出码 2），不再回退当前目录；省略参数仍默认当前目录。
- **v0.8.27 change 空文件列表修复**：`change --files ","`/`" , , "`（仅逗号分隔符）与 HTTP `/api/change-context?files=`/`?files=,` 报「不能为空或仅包含分隔符」（HTTP 400），不再静默退回 git 工作区模式。
- **v0.8.28 serve 空 CORS 来源修复**：`serve --cors=`/`--cors ""` 显式空值报「参数 --cors 不能为空」（退出码 2），不再被 `HttpServerRunner` 当成 `*`（允许任意来源）；省略 `--cors` 仍默认 `*`。
- **v0.8.29 解析失败/恢复自动全量重建**：增量索引检测到「之前正常解析的文件变为语法错误」或「之前 `parse_ok=0` 的文件恢复解析」时自动触发一次全量重建，确保未变文件重新解析：坏文件旧符号/旧边被清理并记录未解析引用，修复后调用方指向恢复符号的边能重建（此前只做单文件清理/恢复，未变调用方的边永久丢失）。
- **v0.8.54 POST /mcp SSE 流式响应模式**：`Accept` 显式优先 `text/event-stream` 时分块返回 `id:`/`event: message`/`data:` 帧与 `: done`，默认/等权 Accept 保持一次性 JSON；
- **v0.8.53 注释对齐与边界修复**：`watch` 用法补 `--max-failures N`、`status.unlisted` 默认 3 层与 Javadoc 对齐；FTS 片段回退到符号名/签名；`clearAll` 保留 `fts_layout`；SSE `Last-Event-ID` 超前不清队列；uninstall 保护第三方脚本运行时；exclude 大小写判等；`MiniJson` Unicode 转义严格化；
- **v0.8.52 剩余 17 项清单收口**：FTS5 索引按汉字逐字/驼峰边界切分（`meta.fts_layout`，旧库自动重建）；外部父类型由 import 补全 FQN；Lombok 仓库 JDT 完整接管（同行合成桩，`solver=skipped`）；坏清单 `Workspace.read` 抛错（索引/同步失败终止、`init --force` 恢复旧 exclude）；`workspace status` 默认 3 层、`remove --all`；SSE 支持 `Last-Event-ID` 重放与 `codegraph.sse.maxStreams`；`watch --max-failures`；`Git.run`/java 探测清理后代进程；
- **v0.8.51 workspace 深层 src 布局仓库识别**：`Workspace.isRepoDir` 新增「直接 `src/` 下任意深度有 `.java`」判据（覆盖无构建标记、非 `src/main/java` 层级的简单项目，如 `src/com/example/Foo.java`）；仅含子仓库的分组目录不误判；`workspace init/status/add` 与 `doctor` 自动受益；
- **v0.8.50 change --files 被拒路径原因细化**：`change`/`change-context` 的 `rejectedFiles` 保留原始输入字符串列表，新增 `rejectedFileDetails`（`{input, reason, detail}`，reason 为 `path-traversal`/`outside-repo`/`repo-root`/`invalid-path`/`empty-input`，detail 为中文说明）；`--markdown` 报告同步列出被拒文件；
- **v0.8.49 install 推断参数校验补全**：省略 `--jar` 自动推断 fat jar 失败时 fail fast（不再写入不存在的占位路径，提示 `scripts/build.sh package`/`--jar`）；显式 `--java` 裸命令名按 PATH 查找（Windows PATHEXT，POSIX 可执行位），找不到报错；`--db` 不存在仍允许但最近已存在祖先必须是目录；
- **v0.8.48 新增重载调用改绑的增量修复**：增量 `index`/`sync` 在变更文件新增方法/构造器重载后，按同名方法调用边（`CALLS` 边 `dst_key LIKE '%#<方法名>(%'`）与构造器所属类型的构造器调用边（`%<owner>#<init>(%`）找到未变调用方文件定向重解析，使此前已解析到旧重载的调用改绑到更具体的新重载（增量与全量一致，纯方法体改动不触发）；
- **v0.8.47 uninstall 第三方同名配置归属保护**：`install --uninstall` 只删除识别为 codegraph-mcp 自有形态的 `codegraph` 条目（`codegraph-mcp*.jar`+`mcp`、`start.cmd/sh` 启动器、`mcp --db` 参数形态）；第三方同名或非标准条目默认跳过（`ok=false, action=skipped-foreign`，CLI 退出码 1，不改文件），`--force` 才强制移除。
- **v0.8.46 符号删除/改名后增量漏记未解析引用修复**：增量 `index`/`sync` 对删除/改名/移除的符号同时定向重解析「旧入边来源文件」与相关未解析文件，坏调用如实进入 `unresolved_refs`（增量 `graph.coverage.unresolvedRefs` 与全量一致）；纯方法体修改仍只重解析本文件。
- **v0.8.45 touch 文件新鲜度永久 stale 修复**：仅 mtime 变化的文件在增量 `sync` 后同步更新 `files.mtime`，`index-status.stale` / `sync` 输出恢复 `stale=false`，内容未变时 `reason` 为 `up-to-date`（不再永久 `changes-detected`）。
- **v0.8.44 MCP HTTP `GET /mcp` SSE 支持**：`codegraph mcp --http` 的 `GET /mcp` 支持 Streamable HTTP SSE 流（`Accept` 含 `text/event-stream` 返回 200 `text/event-stream`；携带 `Mcp-Session-Id` 需会话有效；不带会话头可开独立流；`DELETE /mcp` 或会话失效自动关流；并发上限 64）。
- **v0.8.43 增量同步跨文件新符号漏建边修复**：增量 `index`/`sync` 在变更文件新增方法/重载/类型符号时，自动把「`unresolved_refs` 中对这些新名字有未解析引用」的未变文件一并重解析，增量 `callers` 与全量一致（纯方法体改动不触发）。
- **v0.8.42 CLI 多余位置参数与子命令选项误用拦截**：CLI 多余位置参数（如 `explore q1 q2`、`install /path/repo` 漏 `--repo`）报「多余的位置参数」退出码 2；`memory list/show/search` 不接受 `--content`/`--file`/`--symbols`，`workspace remove/list` 等不接受 `--force`/`--deep`/`--depth`，`coverage show/clear` 不接受 `--test`/`--reset`，`test-impact publish` 仅接受 `--test`/`--reset`（通用 `--repo`/`--db` 与 `--help` 除外）。
- **v0.8.41 workspace 路径大小写不敏感匹配**：Windows 上 `workspace add` 对仅大小写不同的路径判重为 exists、嵌套重叠校验与 `remove` 的 name/path 匹配忽略大小写（此前 `Shop`/`shop` 被当成两个仓库重复索引）；Linux/WSL 保持字符串精确比较原语义。
- **v0.8.40 watch 失败事件显式化与图谱库文案统一**：`watch` 对 `repo-missing`/`sync-failed*`/`poll-failed*` 每轮回调失败事件（此前完全静默）；查询命令/bench/doctor/mcp 的 `--db` 目录报错统一「不存在或不是普通文件」；`install --ci` 工作流路径已是目录时 fail fast。
- **v0.8.39 memory 输入边界与目录型配置路径校验**：`memory add/list/show/search` 要求 `--repo` 是已存在的目录（不存在报「仓库目录不存在」）；`memory add` 同时给出 `--content` 与 `--file` 报「只能二选一」；`install` 客户端配置/规则文件路径已是目录时 fail fast 报错。
- **v0.8.38 install 指向性校验与文件文案显式化**：`install` 显式 `--jar` 指向不存在/非 `.jar` 文件、显式 `--java` 为路径写法（含 `/` 或 `\`）但文件不存在、显式 `--db` 指向目录等非普通文件时直接报错（`--dry-run` 同样先校验），不再静默把坏配置写进 `.mcp.json`/`.cursor/mcp.json`/`.vscode/mcp.json`；省略 `--jar` 的自动推断与裸命令名 `--java java`（PATH 查找）不校验；`coverage import`/`test-impact publish`/`bench --tasks`/`memory add --file` 对「存在但是目录」的路径报「不存在或不是普通文件」。
- **v0.8.37 workspace 清单健壮性与 change 越界路径显式化**：损坏的 `.codegraph/workspace.json` 不再被 `workspace add` 静默覆盖或忽略（`add/list/remove/exclude/init` 报「格式非法」、`status` 给 `manifestError`、`doctor` 给 `workspace` warn）；`workspace add` 同名叶目录退化为相对路径展示名、`remove` 匹配多个时要求改用路径；`workspace exclude` 拒绝非法 glob 与 `..` 段，`add/exclude/unexclude` 在归一化前拦绝对路径；`change --files` 越界/非法路径输出 `rejectedFiles`（三端共用）。\n- **v0.8.36 MCP 空白参数与 cycles kind 校验统一**：MCP 工具 `affected-tests.coverage`、`change-context.base/head/files` 显式空白/空数组报工具级参数错误（不再静默退回 `@stored` 或 git 工作区模式，`ToolArgs.nonBlankOr/nonBlankOrNull/nonEmptyListWhenPresent`）；CLI `cycles --kind=` 与非空白选项白名单补齐；`/api/analysis/cycles?kind=` 空值与非法值文案改为三端通用的「参数 kind」。
- **v0.8.35 编码兼容补齐与索引 git 调用修复**：`SolverContext.readPackage`（源码根反推）、`Workspace.read`（workspace 清单）、`Bench.loadTasks`（任务文件）、`JaCoCoXml.parse`（覆盖率 XML）统一 `Text.stripBom(Text.read(...))`（UTF-8→GBK 回退并剥 BOM）；`Git.runCommand` 输出用 `Text.decode`（GBK 报错不再乱码）；`ProjectIndexer` 写 git 元数据委托 `Git.run`（并发读流 + 超时）；MCP HTTP 请求体容忍 UTF-8 BOM。
- **v0.8.34 配置编码与子图默认中心修复**：Installer/Doctor 规则段与 MCP 配置读取统一 UTF-8→GBK 回退与 BOM 剥离（写回仍为 UTF-8）；HTTP `/api/graph` 省略 `q` 时按当前图 `CALLS` 入度动态选中心（不再写死 `placeOrder`）。
- **v0.8.33 源码与构建文件编码兼容修复**：JDT 批量 `createASTs` 按文件探测 UTF-8/GBK、单文件懒解析与 pom/Gradle 读取统一 `Text.read`（UTF-8→GBK 回退），并剥离 UTF-8 BOM；UTF-16 等其它编码仍不支持。
- **v0.8.32 排除通配与报告输出修复**：`workspace exclude` 补齐 JDK glob 的 `?`/`[...]`/`{...}` 元字符，`**/dir` 同时命中目录路径与子树（影响索引范围与 `workspace status.unlisted`）；`report --out` 指向目录或不可写位置报中文参数错误（退出码 2）。
- **v0.8.31 change 空 ref 与 HTTP 空布尔参数修复**：CLI `change --base=`/`--head=` 与 HTTP `/api/change-context?base=`/`?head=` 显式空值报「不能为空」；HTTP 显式空布尔查询参数（`source/compact/shadow/check/markdown`）400；`watch --max-polls 0` 允许不限轮询次数（范围 0..100000）。
- **v0.8.30 mcp 空 token 修复**：`mcp --http --token=` / `--token ""` 显式空值报「参数 --token 不能为空」（退出码 2），不再静默回退 `CODEGRAPH_MCP_TOKEN`（环境有 token 时仍强制鉴权）；省略 `--token` 仍读取环境变量。

## 边界与限制（v0.8.54：JDT 完整接管（可选 Symbol Solver）+ JDT/SCIP 精确模式 + 分发边 + Lombok + 框架/构建模型 + 图分析 + 覆盖率选测 + FTS5/文档节点/ADR/外部父类型 + Streamable HTTP/多仓 workspace（冲突符号命名空间隔离、嵌套发现与清单校验）/worktree/CI）

- 默认 `resolver=auto`：源码根 + 仓库内 `lib/libs/local-lib` + `target/classes` + pom/gradle 依赖（本地仓库，含传递依赖，深度 ≤ 8；上限 1024 poms / 400 jars / 1500 coords）可做声明级解析；**没有 classpath 时**外部库类型仍会解析失败并回退启发式层，相关调用多为 `METHOD_NOT_FOUND` / `SOLVER_UNRESOLVED`——这不是「没有调用」，可参阅 `graph.coverage`。
- 解析失败或解析到外部类型时不会产生边：对外部库方法只跟踪到「调用点存在」，不生成跨出仓库的节点；复杂链式泛型（`stream().map(...).collect(...)`）、Lambda 形参推断、匿名类/反射/框架回调（注解驱动、SPI）仍可能缺边。
- 分发边只覆盖仓库内类型（接口/父类与实现都在图谱内）；实现类通过 Lambda、匿名类或外部接口（如直接 extends `JpaRepository`）实现的方法不会被建立分发边；`DISPATCHES_TO` 不改变 `callers` 的调用点归属（`callsInto` 仍指向声明方法）。
- 框架语义只读注解（Spring MVC 路由、组件与 `@Autowired/@Inject/@Resource` 字段注入、JPA `@Entity/@Table/@Id`、`@Repository`/继承仓库内 `*Repository` 的仓库）；不解析 XML 配置、Spring Boot 自动配置、自定义注解别名或运行时 Bean 装配。
- 构建模型静态解析 Maven `pom.xml` 与 Gradle `settings.gradle`/`build.gradle`（不执行构建工具）；Gradle 传递/变量版本与 Maven profile/import BOM 不展开。
- Lombok 只覆盖上述常用注解的成员合成，不生成 `@EqualsAndHashCode`/`@ToString`/`@Slf4j` 之外的日志框架字段，也不改变 record/普通类的语义。
- **没查到 ≠ 不存在**：结果为空时务必结合 `graph.coverage`（`unresolvedRefs`、`edgesByTier`、`exactRatio`）与 `unresolvedCalls` 判断，必要时用 Read/Grep 兜底。
- 测试映射靠「测试方法 →（调用/依赖反向传播）→ 被测符号」推断，静态可达 ≠ 覆盖率；风险分级与最小阅读集是启发式，不是精确模型；没有测试文件时 `affected-tests` 会明确说明。
- 子进程与覆盖率会话边界（v0.8.10）：`Git.run` 超时返回 exitCode=-1 与「git 超时」，不含被终止进程已输出的部分，且只结束直接子进程（其派生孙进程可能残留）；`install` 版本探测超时上限 5 秒、超时按不可用回退当前 JVM；`sessions` 只收集根下 `<sessioninfo id>` 的非空 id，不解析 start/dump，`coverage show` 不存会话。
- 静态托管与命令输出边界（v0.8.11）：静态托管只做 `normalize + startsWith(webDir)` 防穿越，不支持目录列表与自定义 MIME；文件名含 `#`/`?` 需客户端正常 percent-encode；`memory search` 无库兜底只扫仓库根或 `.codegraph/adr` 一层；`--markdown` 只影响 markdown 表格排序（按分数降序），不改变 JSON 的 `changedSymbols` 顺序（按文件/行号）。
- 参数与扫描口径边界（v0.8.12）：布尔旗标 `--flag=value` 只接受 `true/false/1/0/yes/no/on/off`；`workspace add` 拒绝任意 `..` 段但不折叠中间 `.` 段；`临时产物` 为项目约定跳过目录名；`SourceScanner` 仍不跳过 `.vscode`；`rebuildDocuments` 深度上限仍 8 层。
- 记忆过滤与退出码边界（v0.8.13）：`memory` 只认 `.codegraph/adr` 下普通 `.md` 文件；`sync` 的 `no-index`/`repo-missing` 返回 1 属口径收紧（依赖退出码 0 的脚本需改读 JSON 的 `reason`/`synced`）；`install --dry-run` 不写文件仍返回 0。
- ADR 编码与 workspace 状态边界（v0.8.14）：GBK 回退仅用于 `memory` 的 ADR/markdown 读取（写入仍为 UTF-8）；`workspace status` 的 `unlisted` 仍按 `--deep/--depth`（v0.8.52 起默认 3 层）扫描，只是不再把 `excludes` 命中的仓库算作未列入。
- MCP 参数与 ADR 规范化边界（v0.8.15）：`ToolArgs.boolValue` 非法布尔字符串改为抛参数错误（此前静默 false）；`intValue` 仅接受整数值的浮点（`"8.5"` 报错；Number 类型此前按 `intValue()` 截断，v0.8.18 起统一拒绝小数/越界）；`memory add` 标题中的换行折叠为空格，`--symbols` 去空白、去空项并统一以 `", "` 连接（写入 frontmatter 与返回 JSON 的 `symbols` 数组一致）。
- CLI 参数口径与文档索引边界（v0.8.16）：`--include-implementations` 接受 `true/false/1/0/yes/no/on/off`（非法值仍报错）；`memory` 未传 `--db` 且传 `--repo` 时使用 `<repo>/.codegraph/graph.db`（未传 `--repo` 时仍为当前目录）；`rebuildDocuments` 的 GBK 回退仅影响 Markdown/ADR 读取（写入仍为 UTF-8）。
- MCP schema 与参数校验边界（v0.8.17）：MCP `change-context` 现接受 `head`（仅 `base` 非空时生效，默认 HEAD）；`serve` 未传 `--port` 时 `PORT` 环境变量须为 1..65535 的整数（非法值抛中文参数错误，退出码 2）；`Workspace.isExcluded` 的 `**/X` 同时匹配根目录下的 `X` 与任意子目录下的 `X`。
- MCP 参数校验与 workspace 深度边界（v0.8.18）：HTTP `tools/call` 不合规参数返回 `isError=true` + 中文错误（此前静默接受或截断）；`workspace init/status` 同时传 `--deep` 与 `--depth N` 时显式 `--depth` 优先；
- CLI 参数与 HTTP 参数边界（v0.8.19）：除 `--coverage` 与 `--include-implementations` 外，选项缺值（如 `--limit` 后无值）报中文「缺少值」错误（退出码 2）而非回退默认值；`test-impact select` 支持 `--depth/--limit/--max-tokens/--include-implementations/--no-implementations`；`workspace init` 已有清单且未传 `--force` 时直接返回 `exists`（不再扫描，因此不会因默认深度不足误报）；HTTP `tools/call` 的 `arguments` 必须是 JSON 对象，schema 声明 `type` 的可选参数不接受 `null`，`items.type=string` 的数组只接受字符串元素；
- 基准任务与 HTTP 查询参数边界（v0.8.20）：`bench` 任务级 `compact`/`maxTokens` 优先于 CLI 全局值；任务参数整数拒绝小数/非有限/越界（整数值浮点仍接受），布尔接受 `true/false/1/0/yes/no/on/off`（非法值报错）；HTTP 只读接口布尔查询参数（`source/shadow/compact/markdown/check`）同口径，非法值 400；`/api/report` 的 `format` 仅接受 `json/html/markdown`（空值默认 markdown）；CLI `--db=`/`--out=` 空值报「不能为空」；
- CLI 空值选项与解析边界（v0.8.21）：`--repo/--web/--host/--mode/--detail/--resolver/--files/--scip/--file/--path/--client/--rules-file/--tasks` 显式空值（`--x=` 或 `--x ""`）报「参数 --x 不能为空」（退出码 2）；`--base=`/`--head=`/`--coverage=`/`--symbols=`/`--content=` 仍允许空值（分别表示默认 ref/库内覆盖率/空列表/无内容）；HTTP 查询参数非法 percent 编码返回 400「查询参数编码非法」；`change-context` 仅拒绝 `..` 路径段（`Foo..bar.java` 合法）；`MiniJson` 按 JSON 数字语法拒绝 `01/1./.5/+1` 等并拒绝字符串内未转义控制字符；
- CLI 空值与 MCP HTTP 边界（v0.8.22）：`--coverage=`/`--test=`/`--min-exact-ratio=`/`--java=`/`--jar=` 空值报「不能为空」（`--coverage` 裸旗标仍表示库内覆盖率）；`index ""`、`coverage import ""`、`test-impact publish ""` 报用法错误；MCP HTTP 缺少 `Mcp-Session-Id` 的请求返回 400 + JSON-RPC error（初始化与通知除外）；JSON-RPC `id:null` 视为请求并回 `id:null`；无会话通知不产生响应体并返回 202；
- CLI/HTTP 空值与覆盖率规格边界（v0.8.23）：CLI `--limit=`/`--depth=`/`--max-tokens=` 等数值选项与 HTTP `?limit=`/`?depth=`/`?maxCycles=`/`?minExactRatio=` 等空值报「不能为空」（HTTP 400）；HTTP `?mode=`/`?detail=`/`?format=`/`?coverage=` 空值 400，`coverage=@stored` 忽略大小写；覆盖率规格 `label=` 报「覆盖率路径不能为空」、仅分隔符报「覆盖率规格不能为空或仅包含分隔符」、`=path` 报「覆盖率标签不能为空」；
- 增量索引解析失败边界（v0.8.24）：解析失败的文件会记录新哈希并置 `parse_ok=0`，同时清理其旧符号/边/未解析引用/注解（此前保留过期符号）；坏文件修正后哈希变化会重新解析，未修正时再次索引不重试；
- CLI 空查询位置参数边界（v0.8.25）：`explore/callers/impact/affected-tests/test-impact select` 的查询/符号位置参数为空或纯空白时报「用法」错误（退出码 2）；含空白但非空（如 `" A "`）仍原样传入查询层；
- workspace 空目录参数边界（v0.8.26）：显式空/纯空白 workspace 目录参数报「workspace 目录不能为空」（退出码 2）；完全省略目录参数仍默认当前目录；
- change 文件列表边界（v0.8.27）：`--files` 仅支持逗号分隔；显式传空项/仅分隔符（`","`/`" , , "`）与 HTTP `files=`/`files=,` 报错（CLI 退出码 2 / HTTP 400）；完全省略 `--files` 仍按 git 工作区/提交区间模式；
- serve CORS 来源边界（v0.8.28）：`--cors` 显式空/纯空白报「参数 --cors 不能为空」（退出码 2），不再落入 `*`；省略 `--cors` 或环境变量为空时仍默认 `*`；
- 解析失败/恢复重建边界（v0.8.29）：正常→语法错误、`parse_ok=0`→恢复解析都会触发一次全量重建（文件数较多时耗时接近 `--full`）；仍按哈希跳过未变化坏文件；新增文件/删除文件仍为增量路径（未变文件的未解析引用不会因新增文件自动重解析）；
- 卸载归属边界（v0.8.47）：非自有形态同名 `codegraph` 条目卸载需 `--force`；手工改得失去 `-jar`/`mcp` 特征的自有条目也会被当作非归属；
- MCP SSE 边界（v0.8.44；v0.8.54 起 POST 按 Accept 协商支持 SSE 分块流，见下）：`POST /mcp` 默认/等权 Accept 保持 JSON 响应；`GET` SSE 空闲期输出心跳注释，推送消费会话通知队列；并发 SSE 上限 64；
- v0.8.52 边界：Lombok 桩仅覆盖 getter/setter/构造器/builder/log（无 `@EqualsAndHashCode`/`@ToString`）；SSE 事件历史每会话 256 条、不跨重启，POST 仍 JSON；`watch --max-failures` 默认 0；`workspace remove` 同名默认需路径（`--all` 批量）；坏清单阻断索引/同步；`status.unlisted` 默认 3 层；M-14 待 `ZHIPUAI_API_KEY`；
- workspace 仓库识别边界（v0.8.51）：直接 `src/` 下深层有 `.java` 可识别；无构建标记、无直接 `src/` 且浅层 ≤2 层无 `.java` 的目录仍识别不到（不误判分组目录）；
- change 被拒路径边界（v0.8.50）：只有 `--files` 模式会输出 `rejectedFiles`/`rejectedFileDetails`；同一输入去重保留首次，`reason` 为英文枚举、`detail` 为中文说明；
- install 推断参数边界（v0.8.49）：省略 `--jar` 自动推断失败直接报错；裸命令名 `--java` 须在 PATH 中找到（路径写法不校验版本）；`--db` 上级已有路径必须是目录；
- 增量重载改绑边界（v0.8.48）：新增方法/构造器重载会按同名方法（任意 owner）与构造器所属类型匹配调用边源文件并定向重解析（v0.8.43 的需全量重建边界已消除）；按 simple name 匹配，常见方法名新增重载可能多解析部分同名调用方文件；
- CLI 位置参数边界（v0.8.42）：多余位置参数报错，含空格的值必须加引号；子动词专属参数不可跨子动词混用；
- workspace 大小写边界（v0.8.41）：大小写不敏感匹配只在 Windows（os.name 探测）生效，Linux 上仅大小写不同的目录仍视为两个仓库；
- watch 与 --db 文案边界（v0.8.40）：`watch` 连续失败时每 `--interval` 输出一条失败事件（需自行中断）；`--db` 目录报错文案统一但行为不变；
- memory 与目录型路径边界（v0.8.39）：`memory` 子命令要求 `--repo` 已存在（不自动创建目录树）；`--content`/`--file` 二选一为硬约束；install 配置/规则路径已是目录需手工处理；
- install 指向性校验边界（v0.8.38）：显式 `--jar`/`--java`/`--db` 校验只针对显式给出的值（省略 `--jar` 的自动推断不校验，`doctor` 仍以 warn 提示开发模式；裸命令名 `--java` 按 PATH 查找不校验）；`--db` 不存在仍允许安装（`dbExists=false` + hint）；
- workspace 清单与 change 路径边界（v0.8.37）：`Workspace.read` 对坏清单仍返回空（索引/freshness 扫描按「无清单」处理，不阻断索引），仅 workspace 子命令与 doctor 显式暴露；`workspace init --force` 遇损坏清单仍按显式覆盖重建；`rejectedFiles` 保留原始输入写法且不细分原因；`workspace remove` 对旧清单同名条目收紧为报错要求路径；\n- MCP 空白参数与 cycles kind 边界（v0.8.36）：MCP `coverage`/`base`/`head` 显式空白与 `files:[]`/仅空白项报参数错误（缺省仍用默认；`files` 混合空项丢弃空项）；`cycles` 非法 kind 文案改为「参数 kind 仅支持…」，行为不变；
- 编码兼容补齐与索引 git 调用边界（v0.8.35）：源码根反推/workspace 清单/bench 任务文件/JaCoCo XML 读取统一 UTF-8→GBK 回退并剥离 BOM（写回仍 UTF-8）；`Git` 输出解码回退 GBK（混有合法 UTF-8 段与非法字节时整体按 GBK）；索引写 git 元数据超时/失败记空串；MCP HTTP 请求体可带 UTF-8 BOM；
- 配置编码与子图默认中心边界（v0.8.34）：规则段/MCP 配置读取统一编码回退与 BOM 剥离（写回仍 UTF-8）；`/api/graph` 省略 `q` 按入度动态选中心；
- 源码与构建文件编码边界（v0.8.33）：JDT 与 pom/Gradle 读取统一 UTF-8→GBK 回退与 BOM 剥离；UTF-16 等其它编码仍不支持；
- 排除通配与报告输出边界（v0.8.32）：`workspace exclude` 支持 JDK glob 全元字符与 `**/dir` 目录路径（非法 glob 仍静默忽略）；`report --out` 指向目录/不可写位置报中文错误（退出码 2）；
- change 空 ref、HTTP 空布尔与 watch 轮询边界（v0.8.31）：`change --base=`/`--head=` 与 HTTP `base=`/`head=` 显式空值报错；HTTP 显式空布尔查询参数 400；`watch --max-polls 0` 可无限轮询；
- mcp HTTP token 边界（v0.8.30）：`--token` 显式空/纯空白报「参数 --token 不能为空」（退出码 2）；省略 `--token` 仍读取 `CODEGRAPH_MCP_TOKEN`；
- P2 精确解析模式（v0.5，v0.8.1 起 JDT 源码根不再受 128 限制）：`--resolver jdt` 用内嵌 Eclipse JDT 逐文件绑定解析（`EXACT`、`resolver=jdt`，索引更慢、fat jar 更大）；`--resolver scip` 导入 scip-java 的 `index.scip`（`resolver=scip`，未覆盖处回退 Symbol Solver、不回退启发式）。JDT 不可用或 SCIP 文件缺失/损坏时自动回退 `auto`，并在 `index` 输出的 `precise.fallback` 记录原因，不会静默失败。
- P2 JaCoCo 覆盖率（v0.5）：`coverage import <jacoco.xml> [--test <TestClass|Class#method>] [--reset]` 落库（表 `coverage_methods`，schema v4）；按符号 key 存方法级覆盖，映射不到的方法计入 `unmatched` 不硬凑。**普通聚合报告无法把覆盖归因到具体测试**——只有按测试拆分的报告（目录内文件名解析为测试标签，或 `label=path`）才能标 `coverage`/`both` 并关闭 `runAllFallback`；聚合覆盖率只提升整体 confidence。覆盖率对应某次执行，代码改动后可能过期；`--shadow` 用于先观察建议集与全量集的差异。
- `change-context` 默认看工作区与 HEAD 的差异（含未跟踪的新 `.java`）；`base` 给出时看 `base...head` 的已提交差异；`files` 给出时整文件视为改动，不依赖 git。
- 语义向量检索尚未接入：`explore` 是 token 打分检索，中文描述里请保留英文标识符（如「下单 placeOrder」）。
