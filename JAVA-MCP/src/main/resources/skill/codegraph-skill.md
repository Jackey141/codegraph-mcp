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

## 边界与限制（v0.4：Symbol Solver + 分发边 + Lombok + 框架/构建模型 + 图分析）

- 默认 `resolver=auto`：源码根 + 仓库内 `lib/libs/local-lib` + `target/classes` + pom/gradle 依赖（本地仓库，含传递依赖，深度 ≤ 4）可做声明级解析；**没有 classpath 时**外部库类型仍会解析失败并回退启发式层，相关调用多为 `METHOD_NOT_FOUND` / `SOLVER_UNRESOLVED`——这不是「没有调用」，可参阅 `graph.coverage`。
- 解析失败或解析到外部类型时不会产生边：对外部库方法只跟踪到「调用点存在」，不生成跨出仓库的节点；复杂链式泛型（`stream().map(...).collect(...)`）、Lambda 形参推断、匿名类/反射/框架回调（注解驱动、SPI）仍可能缺边。
- 分发边只覆盖仓库内类型（接口/父类与实现都在图谱内）；实现类通过 Lambda、匿名类或外部接口（如直接 extends `JpaRepository`）实现的方法不会被建立分发边；`DISPATCHES_TO` 不改变 `callers` 的调用点归属（`callsInto` 仍指向声明方法）。
- 框架语义只读注解（Spring MVC 路由、组件与 `@Autowired/@Inject/@Resource` 字段注入、JPA `@Entity/@Table/@Id`、`@Repository`/继承仓库内 `*Repository` 的仓库）；不解析 XML 配置、Spring Boot 自动配置、自定义注解别名或运行时 Bean 装配。
- 构建模型静态解析 Maven `pom.xml` 与 Gradle `settings.gradle`/`build.gradle`（不执行构建工具）；Gradle 传递/变量版本与 Maven profile/import BOM 不展开。
- Lombok 只覆盖上述常用注解的成员合成，不生成 `@EqualsAndHashCode`/`@ToString`/`@Slf4j` 之外的日志框架字段，也不改变 record/普通类的语义。
- **没查到 ≠ 不存在**：结果为空时务必结合 `graph.coverage`（`unresolvedRefs`、`edgesByTier`、`exactRatio`）与 `unresolvedCalls` 判断，必要时用 Read/Grep 兜底。
- 测试映射靠「测试方法 →（调用/依赖反向传播）→ 被测符号」推断，静态可达 ≠ 覆盖率；风险分级与最小阅读集是启发式，不是精确模型；没有测试文件时 `affected-tests` 会明确说明。
- P2 精确解析模式（v0.5）：`--resolver jdt` 用内嵌 Eclipse JDT 逐文件绑定解析（`EXACT`、`resolver=jdt`，索引更慢、fat jar 更大）；`--resolver scip` 导入 scip-java 的 `index.scip`（`resolver=scip`，未覆盖处回退 Symbol Solver、不回退启发式）。JDT 不可用或 SCIP 文件缺失/损坏时自动回退 `auto`，并在 `index` 输出的 `precise.fallback` 记录原因，不会静默失败。
- P2 JaCoCo 覆盖率（v0.5）：`coverage import <jacoco.xml> [--test <TestClass|Class#method>] [--reset]` 落库（表 `coverage_methods`，schema v4）；按符号 key 存方法级覆盖，映射不到的方法计入 `unmatched` 不硬凑。**普通聚合报告无法把覆盖归因到具体测试**——只有按测试拆分的报告（目录内文件名解析为测试标签，或 `label=path`）才能标 `coverage`/`both` 并关闭 `runAllFallback`；聚合覆盖率只提升整体 confidence。覆盖率对应某次执行，代码改动后可能过期；`--shadow` 用于先观察建议集与全量集的差异。
- `change-context` 默认看工作区与 HEAD 的差异（含未跟踪的新 `.java`）；`base` 给出时看 `base...head` 的已提交差异；`files` 给出时整文件视为改动，不依赖 git。
- 语义向量检索尚未接入：`explore` 是 token 打分检索，中文描述里请保留英文标识符（如「下单 placeOrder」）。
