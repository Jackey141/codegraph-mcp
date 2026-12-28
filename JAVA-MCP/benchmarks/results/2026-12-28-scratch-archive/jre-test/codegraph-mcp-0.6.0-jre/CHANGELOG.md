# Changelog

本项目遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 的记录方式；v0.2 为 P0 全套，v0.3/v0.4 为 P1 精度与深度分析，v0.5 为 P2 精确模式（JDT/SCIP）与 JaCoCo 覆盖率驱动测试选择，v0.5.1 为 P2 精度/性能收尾（真实 scip-java 验证 + JDT 优化 + 未解析清零），v0.5.2 为真实多模块仓库压测（4 个修复）+ LLM A/B 量化实验框架，v0.5.3 为全量体验测试 P1 修复与版本文案同步，v0.5.4 为 B1 批次（校验/错误码/反馈一致性），v0.5.5 为 B2 批次（Web 闭环、HTTP 能力对齐与编码/体验修复），v0.6.0 为 B3 批次（Schema v5 + FTS5/文档节点/ADR/外部父类型/内存 GC 采集与 SCIP 真实模块验证）。

## [0.6.0] - 2026-12-27

v0.6.0 = **B3 批次：检索、文档与精度增强**（`word/13` B3：M-1/M-2/M-3/M-7/M-9 完成，M-10 仅 spike 评估；详见 `word/14-B3-检索与精度增强报告.md`）。Schema **v5** 自动迁移，**124 个测试全绿**。

### 新增
- **Schema v5（M-1）**：`symbols_fts`（FTS5：name/qualified_name/signature/javadoc，unicode61）、`documents`、`documents_fts`、`external_types`；旧库打开时自动回填 `symbols_fts`，`index` 结束时重建（`deleteFile` 同步清理）。
- **`explore --mode fts` 与 `--mode docs`（M-1/M-2）**：FTS5 全文检索（英文标识符前缀 + 中文短语 AND，按 bm25 排序带 `snippet`）；文档检索返回 Javadoc / Markdown / ADR 的 `documents[]` 与关联符号；CLI/MCP/HTTP 同步（MCP explore schema 增加 `fts`/`docs`）。
- **文档节点（M-2）**：Javadoc 来自 `symbols.javadoc`；仓库 `.md`（跳过构建/依赖目录与规则文件）与 `.codegraph/adr/*.md` 入 `documents`，自动关联内容中出现的仓库类型（最长类型名优先）。
- **memory/ADR CLI（M-3）**：`codegraph memory add <title> (--content|--file) [--symbols] | list | show <id> | search <query>`，仅写仓库内 `.codegraph/adr/NNNN-slug.md`，写入即刷新 documents。
- **外部父类型（M-9）**：`external_types` 记录 classpath 外的 `EXTENDS/IMPLEMENTS` 父类型/接口（增量维护 + 失效清理）；`stats`/`overview` 输出 `externalParents{count,byParent}`；不改变 symbols/edges 统计口径。
- **`bench` 内存/GC（M-7）**：输出 `memory{peakHeapUsedBytes,maxHeapBytes,gcCount,gcTimeMs}` 与每任务 `peakHeapUsedBytes`（JVM 堆采样，非 OS RSS）。

### 实测
- **SCIP 真实模块（M-7）**：零依赖 `sa-token-core`（187 文件 / 2,215 符号 / 2,618 边）用真实 `scip-java 0.12.3` 生成索引；`scip` 模式 **EXACT 2,618（100%）**、未解析 31，与 `auto`/`jdt` 边集合一致；结果归档 `benchmarks/results/2026-12-27-b3/satoken-core-scip-compare.json`。
- **测试**：新增 `SearchAndDocsTest`（4）与 `BenchTest` memory 断言；**124 全绿**；页面文案 0.6.0 / 124 项测试；发布包 `dist/codegraph-mcp-0.6.0.zip`。

### 未做 / 披露
- **M-10（JDT 接管类型/继承绑定）仅做 spike 评估**：完整接管需重写类型/继承解析并保留 Lombok 的 Solver 路径，按 `word/13` 作为单独里程碑；结论与建议见 `word/14` §4。
- FTS5 使用 unicode61（不是 trigram）：英文标识符与空格分隔词最佳，无空格中文长句建议拆词或用 `--mode docs`；embedding 语义检索按计划未做。
- SCIP 大仓验证为单模块（sa-token-core）单次运行，非整个 134 模块多仓库、非多次均值。

## [0.5.5] - 2026-12-27

v0.5.5 = **B2 批次：交互体验、Web 引导与 HTTP 能力对齐**（对应 `word/13-后续排期与路线图.md` B2 全部条目 + C-1/C-2/C-7 伴随项）。**120 个测试全绿**，Schema 仍 v4。

### 新增
- **HTTP REST 与 MCP 能力对齐（M-12）**：新增 6 个只读端点 `/api/coverage`、`/api/test-impact`（仅接受 `coverage=@stored`）、`/api/report`（`?format=json` 或 Markdown）、`/api/change-context`、`/api/doctor`、`/api/analysis/coupling`；沿用全局 CORS、限流与参数校验。
- **Web 图谱控制（M-11）**：两页面新增 depth 1–3 子图深度选择、最近 8 条查询历史、导出当前子图 JSON；在线查询按所选 depth 请求 `/api/graph`。
- **教程 §7.15（C-1）**：补齐 `serve` 启动、18 个 REST 端点、在线页 `?api=` 与 `deploy-site` 部署说明；Web 页内置本地 serve 启动引导（C-2）。

### 修复
- **P2-4 Windows 中文乱码**：`Main.main` 启动时强制 stdout/stderr UTF-8（MCP JSON-RPC 与 SDK 校验 WARN 日志、中文路径回显均不再 GBK 乱码）。
- **P2-7 `file://` 控制台 CORS 报错**：无 `API_BASE` 时不再发起 `/api/health` fetch，零控制台 error；手动重试时给出未配置 API 的引导。
- **P2-8 离线/断线提示区分**：区分「未配置 API / 本地后端未启动 / 远程冷启动或地址有误」，并给出 `codegraph serve --db … --web web --port 7860` 与 `?api=http://127.0.0.1:7860` 示例。
- **P2-13 `change --files` 评分**：`--files` 模式仍保留整文件语义，同时尝试 `git diff -U0 HEAD` 取行级命中，命中声明首行/区间加分并排序；无 diff 时按 callable 给启发式分并在 `reasons` 说明口径。
- **P2-16 窄屏代码块提示**：≤640px 显示「← 左右滑动查看完整命令 →」提示。
- **P2-17 `#liveBack` 语义**：按 `data-back="overview|node"` 区分「返回图谱」（重置选中回概览）与「返回当前节点」。
- **M-15 正式关闭**：v0.5.3 默认 `command="java"` + `--launcher` 已覆盖可移植诉求；各 MCP 客户端环境变量占位不统一且 fat jar 位于仓库外，相对路径方案不可靠，不再实现。

### 测试与验证
- 新增 `HttpServerRunnerTest#alignedRestEndpointsAreReadOnlyAndValidated`、`ChangeContextServiceTest#filesModeScoresChangedSymbolsWithDiffOrHeuristic`；**120 个测试全绿**；`mcp_probe.py` PROBE OK；发布包 `dist/codegraph-mcp-0.5.5.zip`。
- 披露：B3（FTS5/文档节点/memory/精度）与 B4（多仓/生态/GLM A/B）未处理，见 `word/13`。

## [0.5.4] - 2026-12-27

v0.5.4 = **B1 批次：正确性、校验与错误提示一致性**（对应 `word/13-后续排期与路线图.md` B1 全部 14 项 + C-9 伴随项）。CLI/MCP/HTTP 三端参数校验与业务错误语义统一；**118 个测试全绿**，Schema 仍 v4。

### 新增
- **`CommandSpec`（M-13 / P2-1）**：集中定义 25 个子命令的选项白名单、数值范围与子命令级帮助（`codegraph <cmd> --help`）；CLI 拒绝未知选项、越界 `--max-tokens/--depth/--limit/--runs/--interval/--max-polls/--min-exact-ratio` 等（rc=2），数值范围常量由 HTTP 共用。
- **`doctor` 覆盖率检查项（M-8）**：新增 `coverageData` 检查（记录行数/标签数/悬挂符号数）；无覆盖率或覆盖率含失效符号时 warn。
- **`watch` 结构化事件（P2-11）**：启动 `watch-start` 与退出 `watch-stop`（含 polls 数），变更时仍输出 `event=sync` JSON。

### 修复
- **P2-2 业务错误退出码/状态码**：`callers`/`impact`/`affected-tests`/`test-impact select`/`change` 结果含 `error` 时 CLI 返回 1；HTTP 对应端点返回 404 + `error`/`hint`；两页面解析 4xx JSON 错误并展示中文 `error` 与 `hint`。
- **P2-3 损坏图谱库报错**：不暴露 `IllegalStateException`/SQLITE_NOTADB 内部异常原文，给出「删除 graph.db 及 -wal/-shm 后重新 index」修复建议（rc=2）。
- **P2-5 HTTP CORS 与 HEAD**：`OPTIONS`/`405`/`404` 均带 `Access-Control-Allow-Origin`；`HEAD /api/health` 返回 200 空 body；允许方法 `GET, HEAD, OPTIONS`。
- **P2-6 HTTP 参数边界**：depth/limit/minSize/查询词长度越界由静默夹紧改为 400 + 中文 `error`（与 CLI 共用范围）。
- **P2-9 Web 在线统计位**：在线时状态栏第 4 位标签由 `--full` 改为 `files`（与 `10 files` 语义一致），断线恢复 `--full`。
- **P2-12 `change --markdown` 行号**：`[[33, 34]]` 改为 `L33–34` 可读区间。
- **P2-14 空图谱 `explore` nextSteps**：首位改为 `codegraph index <repo> --full`，不再建议继续 explore。
- **P2-15 坏 JaCoCo XML 提示**：报错含文件路径、解析原因与 `mvn jacoco:report` 重新生成建议。
- **P2-18 `start.cmd`**：参数转发支持任意数量（原 `%3..%9` 上限 7）；直通 `install/doctor/sync/status/change/stats` 不再丢失命令关键字；修正帮助中的 JDK 目录描述（保持纯 ASCII）。
- **C-9 历史 `.sha256`**：`dist/` 下 0.2.0~0.5.3 校验文件统一为纯文件名（此前写绝对路径，换目录无法 `sha256sum -c`）。

### 测试与验证
- 新增 `CommandSpecTest`（3）及 `HttpServerRunnerTest`/`DoctorTest`/`ChangeContextServiceTest`/`GraphQueryServiceTest` 回归（6）；**118 个测试全绿**；`mcp_probe.py` PROBE OK；页面文案同步至 0.5.4 / 118 项测试；发布包 `dist/codegraph-mcp-0.5.4.zip`。
- 披露：B2~B4 批次（`word/13`）未处理；P2-4（Windows 中文日志编码）、P2-7/8/13/16/17 与 M-11/12 留在 B2。

## [0.5.3] - 2026-12-27

v0.5.3 = **全量体验测试 P1 修复 + 版本文案同步**：针对 `word/12-全量体验测试报告.md` 中的 4 项 P1 问题逐条修复，补 3 个回归测试，同步 `web/index.html` 与 `deploy-site/static-web/index.html` 的过期版本文案；CLI/MCP 主行为向后兼容，Schema 仍 v4。**109 个测试全绿**。

### 修复（体验测试 P1-1 ~ P1-4）
- **P1-1 Web 在线统计污染**：`web/index.html` 与 `deploy-site/static-web/index.html` 的 `setMode()` 在 `liveMode || liveOnline` 时直接返回；`connectLive()` 成功后锁定解析器按钮（`disabled` + 提示「解析器由后端决定」），状态栏注明 `resolver=<后端值>`；断线回退演示时解锁。
- **P1-2 Web 动作按钮取错符号**：`runLiveAction()` / `runLocalSnapshotAction()` 改为优先使用输入框内容，空值才回退选中节点并给明确提示；`select()` 同步把选中节点 key 写入输入框，二者始终一致。
- **P1-3 MCP 未知工具错误名硬编码**：MCP SDK 2.2.1 对未知工具固定返回 `Unknown tool: invalid_tool_name`；新增 `UnknownToolGuardInputStream` 在 stdio 层按行拦截未知 `tools/call`，回写带真实工具名的 `-32602` 错误响应，其余请求原样透传；`McpServerRunner` 与注册工具名共用 `TOOL_NAMES`。
- **P1-4 `install` 绝对路径不可移植**：默认不再把当前便携 JDK 绝对路径写进 `.mcp.json`——优先写 `"java"`（客户端 PATH 中的 JDK 21+），PATH 非 21+ 时回退当前 JVM 并附 `javaWarning`；新增 `--launcher` 写入发布包 `Start/start.cmd|start.sh`（由启动器定位 JDK 21）；输出新增 `mode` 与 `portability` 字段，hint 提示迁移后需重新 install。

### 文档与页面文案
- `web/index.html`、`deploy-site/static-web/index.html`：版本 0.5.1 → **0.5.3**、测试数 100 → **109**、发布包名 `0.5.3.zip`、页脚日期与指标口径说明（解析器对比为 v0.5.1 自身工程实测、真实仓库压测见 `word/10`）；新增 `word/12` 文档链接。
- `codegraph-skill.md`：边界与限制标题更新至 v0.5.3，classpath 深度 ≤ 4 → ≤ 8（与 v0.5.2 实现一致）；`mcp_probe.py` 技能检查覆盖 8 工具（含 `overview`）。
- `HttpServerRunner.VERSION` 一并同步 0.5.3；`Main` 帮助补充 `--launcher` 说明。

### 测试与验证
- 新增 `UnknownToolGuardTest#unknownToolUsesActualNameAndKnownLinesPassThrough`、`InstallerTest#defaultInstallAvoidsHardcodingPortableJdkPath`、`InstallerTest#launcherOptionWritesStartScriptInsteadOfJdkPath`；**109 个测试全绿**。
- 发布包 `dist/codegraph-mcp-0.5.3.zip`（含新页面）；`mcp_probe.py` PROBE OK。
- 披露：`word/12` 中其余 P2 问题、15 项缺失功能与 9 项缺失内容本轮未处理，留待后续版本。

## [0.5.2] - 2026-12-27

v0.5.2 = **真实大型多模块仓库压测 + 修复 + LLM A/B 实验**：在 Hutool 5.8.48（23 模块 / 2,277 文件 / 26,945 符号）与 Sa-Token（134 模块 / 1,034 文件 / 6,647 符号）上首次接入并完整索引，暴露并修复 4 个真实问题；新增 `benchmarks/llm_ab/`（8 题三臂 A/C/B 对比）并完成首轮实测；100 → **102 测试全绿**。CLI/MCP 参数与输出结构无破坏性变化，Schema 仍 v4。

### 新增
- **LLM A/B 量化实验（`benchmarks/llm_ab/`）**：`prepare_tasks.py` 从图谱库生成 8 题冻结任务（callers / callees / inheritance / detail / module / affected-tests，共 48 个期望项）；`run_ab.py` 单文件零依赖，三臂（A = 按方法名 grep 命中行 ≤3200 字符；C = 类名文件优先 + 按文件轮转的 grep 强基线，同预算；B = 图谱上下文）+ 同一 system 提示、`temperature=0`、`max_tokens=500`，支持 `--arms/--keys/--runs/--delay/--resume`（续跑跳过已成功单元格），设 `ZHIPUAI_API_KEY` 走智谱 `glm-4.7-flash`、无 key 默认匿名免费接口、`LLM_BASE_URL/LLM_API_KEY/LLM_MODEL` 任意兼容端点；`402/429` 退避重试；输出 JSON + Markdown；`README.md`；结果 `results/2026-12-27-pollinations-openai-fast.{json,md}`（24/24 调用成功）；报告 `word/11-LLM-AB量化实验报告.md`。
- **LLM A/B 首轮实测（匿名免费模型 `openai-fast`，服务端回显 `nemotron-lightning-3p5-30b-a3b`，非 GLM）**：macro 平均召回 A **3.1%** / C **15.6%** / B **65.3%**；全对率 A 0% / C 12.5% / B **62.5%**（B 5 道非 callers 题全部满分）；平均上下文字符 A 2,979 / C 2,996 / **B 756**，平均 prompt tokens A 1,053 / C 1,079 / **B 437（省约 59%）**；上下文含答案率（micro）A 6.3% / C 8.3% / **B 100%（48/48）** —— grep 输在 3200 字符预算内根本没装下答案；B 的失分集中在 3 道 9 项 callers 题（弱模型只回显被问符号或只列前 2 项，上下文里 9/9 全在）。
- **真实仓库压测原始结果**：`benchmarks/results/2026-12-27-realrepo/{hutool-nodep-auto,hutool-nodep-jdt,hutool-dep-auto,hutool-dep-jdt,satoken-auto,satoken-jdt}.json`；报告 `word/10-真实仓库压测报告.md`。
- **回归测试（+2）**：`LombokSupportTest#existingMembersDoNotCrashLombokSynthesis`（类已有显式构造/同名方法时 Lombok 合成不崩，`@AllArgsConstructor` 仍补 `<init>(int,int)`）；`PreciseResolverTest#jdtDisambiguatesOverloadedConstructorsByParamTypes`（JDT 下 `new Overload("s")`/`new Overload(1)` 按实参简单类型连到 `<init>(String)`/`<init>(int)`，不指向类型节点）。

### 修复（真实仓库暴露）
- **Lombok `isSynthetic` 崩溃**：`Node.getData(DataKey)` 在未 `setData` 时抛 `IllegalStateException: No data of this type found`（Hutool 索引约 60 s 处必崩）→ 改 `n.containsData(SYNTHETIC) && Boolean.TRUE.equals(n.getData(SYNTHETIC))`；顺带修 `@AllArgsConstructor` 在类已有显式构造时被跳过（`skip = !allArgs && hasAnyCtor(cid, params.size())`）。
- **JDT 构造器重载消歧**：`PreciseTargets.map` 的 ctor 分支在同参数个数构造器 >1 时直接回退 owner 类型节点（`new StrBuilder(n)` 连到 `cn.hutool.core.text.StrBuilder` 而非 `#<init>(int)`）→ 按实参简单类型 `paramSimple` 与声明参数 `paramsCompatible` 消歧，唯一命中指向 `<init>(...)`，无同参数个数构造器时再试 varargs；Hutool auto/jdt 边差 2,095/2,208 → **773/884**。
- **多模块 / classpath 扫描上限**：`BuildModel` `MAX_FILES 64 → 1024`、`MAX_DEPTH 4 → 8`；`ClasspathInference` `MAX_POMS 64 → 1024`、`MAX_JARS 200 → 400`、`MAX_DEPTH 4 → 8`、`MAX_COORDS 600 → 1500`（`Files.walk(repoRoot, MAX_DEPTH)`）；Sa-Token 模块 64 → **134**、module_deps 0 → **260**。
- **调试开关**：`Main` 捕获异常时若 `-Dcodegraph.debug=true` 打印完整堆栈（默认输出不变）。
- **发布校验可移植**：`scripts/release.sh` 生成 `.sha256` 改为在 `dist/` 内写入纯文件名（原先写 `/f/WWProJect/dist/...` 绝对路径，换目录 `sha256sum -c` 会失败；本版本起已修正）。

### 实测（2026-12-27，`--full`，`CODEGRAPH_M2_REPOSITORY` 指向对应本地仓）

| 仓库 / 条件 | 模式 | 文件 / 符号 | 边 | EXACT 占比 | 未解析 | `--full` |
|---|---|---|---:|---:|---:|---:|
| Hutool 缺依赖（DLC） | auto | 2,277 / 26,945 | 42,231 | — | 9,844 | 105.6 s |
| Hutool 缺依赖（DLC） | jdt（修复前） | 2,277 / 26,945 | 42,357 | — | 9,192 | 158.2 s |
| Hutool 预取依赖（m2-hutool 557 MB） | auto | 2,277 / 26,945 | 42,235 | 97.2% | **2,377** | 172.5 s |
| Hutool 预取依赖（m2-hutool） | jdt（修复后） | 2,277 / 26,945 | 42,346 | **99.7%** | **1,637** | 179.5 s |
| Sa-Token 缺依赖（DLC） | auto | 1,034 / 6,647 | 11,983 | 98.2% | 2,527 | 110.3 s |
| Sa-Token 缺依赖（DLC） | jdt | 1,034 / 6,647 | 11,768 | 91.1% | 3,980 | **55.8 s（2.0×）** |

- Hutool 1 个语法错误测试资源（`ErrorClazz.java`）解析失败后继续其余 2,277 文件，不中断索引；195 文件 import lombok → `jdt` 保留 Solver 调用解析（≈1.04×）；Sa-Token 无 Lombok → `jdt` 跳过逐调用点 Solver（**2.0×**）。
- `mvn dependency:go-offline` 预取（`-fn`）把 Hutool 未解析从 9,844 降到 2,377（auto）/ 9,192 降到 1,637（jdt）；`TYPE_NOT_IN_GRAPH` 多为指向 JDK/第三方外部类型的引用口径。
- fat jar 40,424,425 → **40,424,592 字节**；测试 100 → **102 全绿**；`mcp_probe.py` → `PROBE OK`（version 0.5.2）；发布包 `dist/codegraph-mcp-0.5.2.zip`。
- 版本号 0.5.1 → **0.5.2**（`pom.xml`、`Main`/`McpServerRunner`/`Bench`/`Doctor`、`BenchTest`、`scripts/mcp_probe.py`、`scripts/release.sh|.cmd` 注释）。

### 已知限制（本轮披露）
- Sa-Token 依赖未预取（仅 `DLC/m2-repository`），未解析偏高（2,527 / 3,980），**不可与 Hutool 横比精度**；仅用于规模、模块识别与速度差验证。
- 未采集峰值内存 / GC；SCIP 未在真实大仓运行（需完整构建生成 semanticdb）；`auto` 在复杂重载/链式表达式仍有少量误配（精度要求高用 `jdt`）。
- LLM A/B 为**单轮上下文注入**（非多轮 tool-use Agent；真实多轮 grep/read Agent 上限会更高），runs=1 无方差统计，字符串包含评分；ground truth 与 B 上下文同源（B 上下文含答案率 100% 属方法学必然，不证明图谱相对真实世界零漏边）；本轮用匿名免费弱模型（非 GLM-4.7-Flash，本机无 key），限流约 1 次/45 秒（跨 3 轮 `--resume` 合并补齐，偶发 402/502 已剔除重跑）；配置 `ZHIPUAI_API_KEY` 即可用 GLM 复现（详见 `word/11`）。

## [0.5.1] - 2026-12-26

v0.5.1 = **P2 收尾**：真实 `scip-java 0.12.3` 产物端到端打通并修复兼容问题；JDT 批量解析/行索引/按需跳过 Solver 调用解析；精确层与类型边未解析清零（自身工程 `jdt`/`scip` 均 0，边集合三者逐条一致）。不新增 CLI/MCP 参数，行为向后兼容，Schema 仍 v4。

### 新增
- **真实 scip-java 回归夹具**：`src/test/resources/scip/shop-index.scip`（真实 scip-java 0.12.3：先 javac 挂内嵌 semanticdb 插件产出 `.semanticdb`，再 `ScipJava index-semanticdb` 汇总；10 文档 / 373 occurrence / 112 调用事实）。
- **测试**：`PreciseResolverTest#realScipJavaIndexProducesExactGraph`（真实 SCIP 索引 fixtures/shop → 53 边全 EXACT、`documents=10`、`unresolvedRefs=0`、`scip` 贡献 29 条边，断言 `shouldPlaceOrder → placeOrder/NotificationSender/OrderService#<init>` 的 `resolver=scip`）；`PreciseResolverTest#scipSymbolDescriptorParsing` 增补转义构造器 ``#`#`<init>`().``、重载消歧 `assertEquals(+90).`、字段 ``#`status`.``；`LombokSupportTest#jdtModeKeepsSolverFallbackWhenLombokIsUsed`（Lombok 仓库 `--resolver jdt` 仍走 Solver 解析调用点，8 条调用边全 EXACT）。98 → **100** 个测试全绿。
- **文档**：`word/09-v0.5.1-优化与对比报告.md`（v0.4.0 / v0.5.0 / v0.5.1 并排对比、真实 scip-java 链路、JDT 阶段分解与限制披露；含 `CODEGRAPH_M2_REPOSITORY` 口径说明）。
- **产品展示页**：`web/index.html`（单文件静态页、无外部依赖：可交互代码图谱浏览器取 fixtures/shop 真实符号/边、auto/jdt/scip 解析器对比、能力卡片与接入终端）；写入根 `README.md`、`Start/使用教程.md`、`JAVA-MCP/README.md`，并由 `release.sh`/`release.cmd` 纳入发布包（`web/index.html`，重新打包并刷新 sha256）。

### 变更
- **`ScipResolver` 真实 scip-java 兼容**：
  - 反引号转义（`` `#`<init>` ``、`` `status` ``）`unquote()` 去反引号；
  - 重载消歧后缀（`assertEquals(+90).`、`collect(+1).`）截断取纯方法名；
  - 构造调用只取与源码 `new` 类型简单名一致的 owner 事实，`<init>` 与类型符号两类事实合并去重；
  - 形参/方法内变量符号（`Owner#method().param.`，自身工程 694 个）不再被误判为方法事实（`parseSymbol` 括号后存在非点内容即忽略）；
  - `RawCall` 新增 `nameLine`（方法名/类型记号所在行；10 参主构造器 + 9/8 参兼容构造器，`JavaFileAnalyzer` 对方法调用、`new`、方法引用、`this/super(...)` 传记号行）；`ScipResolver.resolveCall` 先按 `nameLine` 收集候选，空则回退表达式起始行，游标按命中行分组；同文件 7 条曾被丢失/错配的边（`Main#complexity/coupling/hotspots/overview → AnalysisService#*`、`FreshnessManagerTest#map`、`GraphQueryServiceTest#map` ×2）全部恢复。
- **JDT 性能**：`PreciseResolver` 新增默认空方法 `prepare(Collection<String> relPaths)`；`JdtResolver.prepare` 用 `ASTParser.createASTs` 批量建 AST（失败静默退回逐文件懒解析），事实按「行号 → 事实」索引（`resolveCall` O(1) 取行内候选），`summary()` 增 `batchParse`；`ProjectIndexer` 在第二遍解析前调用 `precise.prepare(...)`。`JavaFileAnalyzer(SolverContext, boolean resolveCallsWithSolver)`：JDT 生效且仓库未用 Lombok（`LombokSupport.usesLombok(root, files)`）时跳过逐调用点 Solver 解析，用 Lombok 的仓库保留 Solver 兜底（JDT 无注解处理，看不到合成成员）。
- **未解析清零**：`PreciseTargets` 补可变参匹配（`Json.obj(Object...)` 等）、枚举合成 `values()/valueOf(String)`（两处分支）、record 内建 `toString/hashCode/equals` → EXTERNAL、匿名/局部类型 owner `<local>` → EXTERNAL；`CallResolver.resolveTypeEdges` 对 Solver 已解析为外部全限定名且图谱无此类型的继承/实现链静默（与调用 `EXTERNAL` 同口径）；`CallResolver.resolveCall` 对数组类型接收者（`new String[]::new`、`arr.clone()`）直接忽略。
- 版本号 0.5.0 → **0.5.1**（`pom.xml`、`Bench`/`Doctor`/`Main`/`McpServerRunner`、`BenchTest`、`scripts/mcp_probe.py`）；`NOTICE` 加注开发期验证工具 scip-java（不内嵌、不随产品分发）。

### 实测（2026-12-26，均带 `CODEGRAPH_M2_REPOSITORY=F:/WWProJect/DLC/m2-repository`）
- **自身工程（89 文件 / 1743 符号 / 4408 边）**：

  | 版本 / 模式 | 边 | 未解析 | `--full` |
  |---|---:|---:|---:|
  | 0.4.0 `auto` | 4408 | 57 | 12,061 ms |
  | 0.5.0 `auto` | 4408 | 57 | 12,134 ms |
  | 0.5.0 `jdt` | 4408 | 11 | 16,392 / 17,380 ms |
  | 0.5.0 `scip`（真实 0.12.3） | 4358 | 20 | 12,202 ms |
  | 0.5.1 `auto` | 4408 | **44** | 13,164 ms（基准 12,280） |
  | 0.5.1 `jdt` | 4408（EXACT 4408：jdt 4092 + solver 316） | **0** | **14,856 / 15,214 / 15,785 ms** |
  | 0.5.1 `scip`（真实 0.12.3） | 4408（EXACT 4408：scip 4063 + solver 345） | **0** | 12,615 ms（基准 12,355） |

  `auto`/`jdt`/`scip` 边集合逐条一致（四元组差集为空）；JDT 阶段分解（单次插桩）：初始化 1.15 s / `analyze` 10.88 s / JDT `prepare` 2.91 s / 调用边 0.30 s。
- **fixtures/shop（10 文件 / 44 符号 / 53 边）**：`auto` 53 边 + 2 未解析（JUnit 断言）；`jdt` 53 + 2；`scip`（真实）**53 + 0**；0.5.0 `scip` 跑同一真实索引仅 47 边。
- **SCIP 规模**：自身 79 文档 / 49,764 occurrence / 23,136 调用事实（3.68 MB）；shop 10 文档 / 373 occurrence / 112 调用事实（34,133 B）。
- **fat jar**：40,417,814 → **40,424,425 字节**；`mcp_probe.py` → `PROBE OK`（version 0.5.1）；基准 `2026-12-26-p4-{shop,self,self-jdt,self-scip}.*`；发布包 `dist/codegraph-mcp-0.5.1.zip`。

### 已知限制
- SCIP 仍依赖外部生成的 `index.scip`（本机用「semanticdb 插件 + `index-semanticdb`」手工流程；`scip-java index --build-tool maven` 需 `mvn` 在 PATH）；SCIP 索引须与源码版本同步重新生成，否则按行错配；同一行同名同参调用的配对依赖 occurrence 顺序（极端嵌套顺序差异可能错配，当前样本与 JDT 逐条一致）。
- 用 Lombok 的仓库在 `--resolver jdt` 下保留 Solver 逐调用点解析（无提速）。
- JDT 可复现提速约 10%（批量解析 + 行索引）；主要耗时在 JavaParser/Solver 的逐文件分析（~10.6 s），进一步优化需 JDT 接管类型/继承绑定（未做）。
- 基准须带 `CODEGRAPH_M2_REPOSITORY` 才是完整 classpath 口径；`word/05` §9 的 p3 数据为无该变量口径，不可与 p4 横比精度。

## [0.5.0] - 2026-12-26

v0.5 = **P2 精确解析模式（JDT / SCIP）+ JaCoCo 覆盖率驱动测试选择**，并保持 v0.4 行为完全向后兼容（不传新参数时输出仅多出 v0.5 的置信度字段）。

### 新增
- **P2 精确模式 `--resolver jdt`（Eclipse JDT 绑定解析）**：新增依赖 `org.eclipse.jdt:org.eclipse.jdt.core:3.40.0`（EPL-2.0，见 `NOTICE`）。`indexer/JdtResolver` 用独立 `ASTParser`（`setResolveBindings(true)` + `setEnvironment(classpath, sourcepath)` + Java 21 合规选项）逐文件解析，产出声明级绑定：`ITypeBinding.getMethodDeclaration()`、`getErasure().getQualifiedName()`、`CreationReference.resolveMethodBinding()`；同一行多次调用按游标（`file#line|method|argCount`）配对，跳过匿名/局部类型声明。命中的 `CALLS`/`EXTENDS`/`IMPLEMENTS`/`REFERENCES_TYPE` 边标 `EXACT`、`resolver=jdt`。
- **P2 精确模式 `--resolver scip`（导入 scip-java 索引）**：`indexer/ScipResolver` 内置最小 protobuf wire 读取器（不引 protobuf 依赖），解析 `index.scip` 的 `Index→Document→Occurrence`（单行/多行 occurrence、跳过 Definition/字段/`local` 符号），把 `<scheme> <manager> <package> <version> <descriptor>` 符号映射为图谱 key（`#<init>().` 构造器、`#m().` 方法、`#` 结尾类型），按 `(file, line, method/ctor, argCount)` 游标匹配调用点。索引文件查找顺序：`--scip <file>` > 库中 `meta.scip_file` > `<repo>/index.scip`；成功后把路径写入 `meta.scip_file`。命中边标 `EXACT`、`resolver=scip`。
- **精确模式回退**：`jdt`/`scip` 初始化失败（缺文件、损坏、解析异常）不中断索引，回退到 `auto`（有 `symbol-solver` 时）或 `fast`，`index` 输出 `preciseInfo.fallback = "scip-unavailable: …"` 并打 stderr 警告；`meta.resolver_mode` 与实际生效模式保持一致。
- **JaCoCo 覆盖率导入与存储（Schema v4）**：新表 `coverage_methods`（`symbol_key, class_name, method_name, descriptor, line, line_covered, line_missed, instr_covered, instr_missed, branch_covered, branch_missed, method_covered, test_label, matched_by`，唯一键 `(symbol_key, test_label)`，索引 `ix_coverage_label`）；旧库打开自动建表，`clearAll()`、增量重建后自动清理悬空覆盖行（`pruneDanglingCoverage`）。
- **覆盖率解析与映射**：`coverage/JaCoCoXml`（`w3c.dom`，禁用 DOCTYPE/外部实体；按 `report/package/class/method/counter` 解析 LINE/INSTRUCTION/BRANCH 计数，类名 `/`、`$` 归一为 `.`）、`coverage/CoverageMapper`（四级匹配：① 同一行 ② 方法名 + JVM 描述符参数个数 ③ 同名唯一 ④ 隐式默认构造器回退到类型符号 `type-fallback`；`<clinit>`/类名为空计未匹配）、`coverage/CoverageLoader`（规格串 `--coverage [spec]`：空 = 读库内已存覆盖率；`@stored` 同义；否则为文件/目录列表，目录内每个 `*.xml` 按文件名归因为聚合报告或 `测试标签`，也支持 `标签=路径` 显式归因；路径非法或 XML 无效快速失败）与 `coverage/LoadedCoverage`。
- **`affected-tests` 证据化输出（覆盖率驱动测试选择）**：
  - 新参数 `--coverage [spec]`（CLI / MCP `coverage`）与 `--shadow`（CLI / MCP `shadow`）。
  - 每条测试项新增 `reason`（`static|coverage|both`）、`why`（可读理由）、`confidence`（数值：`both=0.9`、`coverage=0.75`、`static=0.5`）、`evidence{static,coverage}`；旧的 `reason` 文本移到 `why`。新增 `edgeKind=COVERAGE` 的条目：静态不可达、但按测试覆盖率证明覆盖了相关符号的测试也会被建议（`reachedThrough` 指向被覆盖符号，`via` 从测试符号链出）。
  - 顶层新增 `confidence{level, score, basis}`（`low/0.3/static-only`、`low/0.2/coverage-empty`、`low/0.25/coverage-target-not-covered`、`medium/0.55/static+aggregate-coverage`、`high/0.85/static+per-test-coverage`、证据不全时 `medium/0.6`）、`runAllFallback`、`caveat`（无覆盖率 / 有覆盖率两套文案）；仅当提供覆盖率时输出 `coverage{provided, aggregate, perTestAttribution, sources[], totalMethods, matchedMethods, unmatchedMethods, target{covered, methods[]}, impactedCoveredCount, impactedTotal}`。
  - 严格口径：**聚合报告不能归因到具体测试** —— 测试仍保持 `static`，只把整体 `confidence` 提升到 `medium/static+aggregate-coverage`，`runAllFallback` 仍为 `true`；只有按测试拆分的报告（per-test 目录/显式标签）才能标 `coverage`/`both` 并在「目标被覆盖且所有建议测试都有覆盖证据」时把 `runAllFallback` 置 `false`、置信度 `high`。
  - `shadow=true` 输出 `shadow{enabled, suggestedCount, allCount, suggested[], notSuggestedCount, notSuggested[], extraInSuggested[], allTests[]}`，用于灰度观察建议集与全量测试的差异（先 shadow 再 gating）。
  - 预算裁剪器扩展：优先裁剪 `shadow.allTests` 尾部，再裁剪 `tests` 尾部，保证 4000 token 默认预算下不超限。
- **CLI**：`coverage import <xml> [--test <label>] [--reset] [--db]`、`coverage show|status`、`coverage clear`；`test-impact select <symbol> [...同 affected-tests]`、`test-impact publish <xml> [--test <label>] [--reset]`。`affected-tests` 支持 `--coverage`（裸旗标读取库内覆盖率）与 `--shadow`。`index` 支持 `--resolver jdt|scip` 与 `--scip <file>`。
- **MCP**：`affected-tests` 工具 schema 增加可选 `coverage`（string）与 `shadow`（boolean），描述与 `INSTRUCTIONS`、技能资源 `codegraph://skill`、`rules/codegraph-rules.md` 同步更新；`stats` 在库中存在覆盖率时输出 `testCoverage{rows, coveredRows, aggregateRows, labels, labelCount}`。

### 变更
- 版本号 0.4.0 → **0.5.0**；Schema `3` → **`4`**（新增 `coverage_methods`，旧库自动升级）。
- `affected-tests` 无覆盖率时也输出 `reason=static`、`why`、`confidence`（数值）、`evidence`、顶层 `confidence`/`runAllFallback`/`caveat`；无覆盖率时不输出 `coverage` 块。
- `benchmarks/run_bench.py` 的 `--resolver` 说明加入 `jdt|scip` 并新增 `--scip` 透传。
- 测试 82 → **98 个**（新增 `PreciseResolverTest` 5、`JaCoCoCoverageTest` 10、`CliCoverageTest` 1；`McpServerStdioTest` 增加覆盖率与错误路径断言；`mcp_probe.py` 增加覆盖率选测/shadow/错误路径检查）。

### 实测（2026-12-26）
- **fixtures/shop**：`--resolver jdt` → 53 边全 EXACT（jdt 29 + symbol-solver 24），`precise.callFacts=35`；合成 `index.scip` → 53 边全 EXACT（scip 29 + symbol-solver 24）；`default(auto)` 仍 53/53。
- **自身工程（89 文件 / 1717 符号 / 4304 边）**：`auto` → EXACT 4118（symbol-solver）、未解析 1834、`--full` 9154 ms；`--resolver jdt` → **EXACT 4300（jdt 3737 + symbol-solver 563），未解析 1745**、`--full` 15658 ms。（文件数较 v0.4 的 77 增加，因为 v0.5 新增的覆盖率主代码与测试类也进入索引。）
- **覆盖率（fixtures/shop 合成报告）**：聚合 `jacoco.xml` 19 方法 / 18 映射成功 / 1 未匹配（外部类 `com.acme.external.ExternalUtil`），`runAllFallback=true`、`confidence=medium/static+aggregate-coverage`；per-test 三份报告导入后 `PricingCalculator#calculate` → 2 条 `both`、`runAllFallback=false`、`confidence=high`、`shadow: suggested 2 / all 3 / notSuggested 1`。
- **fat jar 体积**：25.8 MB → **40.4 MB**（40,417,814 字节，因打包 Eclipse JDT 及传递依赖）；`mcp_probe.py` `PROBE OK`（8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow），tools/list compact 5956 字节。
- **基准（v0.5）**：`2026-12-26-p3-shop.*`（8 任务 Σ P50 20.58 ms / 34065 B / 11355 token）、`2026-12-26-p3-self.*`（9 任务 Σ P50 125.02 ms / 77521 B / 25841 token）、`2026-12-26-p3-self-jdt.*`（JDT 解析库的同任务查询延迟）。

### 已知限制
- **SCIP 验证使用合成索引**：本机无 scip-java 环境，`ScipResolver` 仅用按 wire 格式手工构造的 `index.scip`（从图谱 CALLS 边反推）验证端到端；scip-java 真实输出中的宏展开、多行 occurrence、外部 jar 符号表等未实测，仅按协议通用结构解析。
- **JDT 代价**：fat jar 25.8→40.4 MB；`--full` 索引耗时约为 `auto` 的 1.7 倍（自身工程 9.2 s → 15.7 s）；需 classpath 完整才能解析 JDK/第三方类型，测试依赖（JUnit 等）缺失时相关调用仍留未解析或回退 symbol-solver。
- **覆盖率归因**：JaCoCo 聚合报告无法归因到具体测试；per-test 报告（每个测试单独生成/拆分的 JaCoCo XML，或 `标签=路径` 显式归因）才能产生 `coverage`/`both` 与关闭 `runAllFallback`；覆盖率可能随改动过期，需重新导入；动态代理/反射调用在静态图中不可达时，覆盖率虽可补条目但依赖测试标签能解析到图谱测试符号。
- 显式 `label=path` 与目录归因依赖文件名/标签；未识别的标签会保留为原始字符串，不产生 `coverage` 证据。

## [0.4.0] - 2026-12-26

v0.4 = P1 收尾：**接口→实现分发边（P1-2）+ 构建模型与框架语义/Lombok（P1-3）+ 图分析与报告/watch（P1-4）**，并把 classpath 推断升级为递归传递依赖。

### 新增
- **P1-2 接口→实现分发边**：新边类型 `DISPATCHES_TO`（接口/父类方法 → 实现/覆写方法，`EXACT`；优先 `symbol-solver` 的覆写解析，失败或 `fast` 模式用结构级兜底「同方法签名 + 类型层级传递闭包」，`resolver=java-ast`）。支持多层继承、`super.m()` 调用、泛型接口实现（如 `Repo<String>#save(String)` → `Repo#save(T)`）。Schema 升至 **v3**（`symbols` 增 `complexity/origin`，新表 `annotations` / `modules` / `module_deps`；旧库自动迁移补列）。
- **查询扩展**：`callers` / `impact` / `affected-tests` 新增 `includeImplementations`（CLI `--include-implementations true|false` / `--no-implementations`，MCP 参数同名，默认 `true`）：查实现方法会带出「经接口/父类方法调用的调用方」，查接口方法会覆盖实现里的下游影响。
- **P1-3 Lombok**：`indexer/LombokSupport`（仅对 `import lombok.*` 或 `lombok.*` 注解生效）合成 `@Data/@Value/@Getter/@Setter/@Builder/@NoArgsConstructor/@AllArgsConstructor/@RequiredArgsConstructor/@Slf4j/@Log/@Log4j2/@CommonsLog` 的 getter/setter/构造器/`builder()` 与嵌套 `XBuilder`；合成符号 `origin=lombok`，调用点 `EXACT`（`auto` 由 Solver 解析为 `symbol-solver`，`fast` 下 `resolver=lombok`）。Symbol Solver 侧用 Lombok 感知的编译单元缓存保持合成成员可见。
- **P1-3 构建模型**：`indexer/BuildModel` 静态解析 Maven 多模块（`<modules>` + 模块间 `<dependency>`，识别 parent/properties/`${project.version}`）与 Gradle 多项目（`settings.gradle(.kts)` 的 `include` 与 `project(':x')` 依赖），写入 `modules` / `module_deps`；`report` 输出 Mermaid 模块依赖图。
- **P1-3 框架语义**：`analysis/FrameworkAnalyzer` 从注解表推导 Spring MVC 路由（类级 `@RequestMapping` 前缀 + `@GetMapping/@PostMapping/.../@RequestMapping(method=...)`，支持无参映射与 `value/path`）、组件与 `@Autowired/@Inject/@Resource` 字段依赖、JPA 实体（`@Entity/@Embeddable/@MappedSuperclass`、`@Table(name=...)` 或蛇形表名、`@Id/@EmbeddedId` 字段）、Spring Data 仓库（`@Repository` 或继承仓库内 `*Repository` 接口）。
- **P1-4 图分析**：`analysis/AnalysisService` + CLI 命令：
  - `cycles [--kind calls|types|all] [--min-size N] [--limit N]`（迭代式 Kosaraju SCC，返回成员与最短环样例）；
  - `dead-code [--limit N] [--include-public]`（无入边且非入口/框架注解/测试/动态方法；沿 `DISPATCHES_TO` 反向视作已使用；工具类私有构造器豁免；public 候选默认只计数）；
  - `hotspots [--limit N]`（`fanIn × max(1, complexity)`）、`coupling [--limit N]`（Ca/Ce/instability）、`complexity [--limit N]`（圈复杂度 = 1 + if/for/while/do/catch/条件表达式/case/`&&`/`||`）；
  - `overview [--limit N]`（规模/覆盖率、模块、包、框架语义、质量摘要）与 MCP 第 8 个工具 `overview`；
  - `report [--out file.md] [--check] [--json] [--limit N] [--max-cycles N] [--min-exact-ratio R] [--max-unresolved N] [--max-complexity N]`：Markdown 报告（含 Mermaid 模块图），`--check` 按阈值门禁、不通过退出码 1；默认阈值 `max-cycles=3`、`min-exact-ratio=0.8`、`max-unresolved=100`、`max-complexity=25`。
- **P1-4 watch 模式**：`watch/Watcher` + CLI `codegraph watch [--interval ms] [--max-polls N]`，轮询 `mtime+size` 变化触发增量同步并在事件回调输出 JSON。
- **classpath 推断递归传递依赖**：`ClasspathInference` 对每个已定位 jar 读取本地仓库同目录 `<a>-<v>.pom`（沿 parent 链合并 properties 与 dependencyManagement），展开 compile/runtime 且非 optional 的传递依赖（深度 ≤ 4、坐标 ≤ 600、jar ≤ 200）。

### 变更
- 版本号 0.3.0 → **0.4.0**；Schema `2` → **`3`**；`Tool` 数 7 → **8**。
- `meta.resolver_mode`/`schema_version` 不一致时自动迁移或重建；`callers/impact/affected-tests` 输出新增 `includeImplementations` 字段。
- `report` 检查表结果列改用文字「通过/未通过」（GBK 控制台不可输出 emoji）。
- 测试 70 → **82 个**（新增 `DispatchEdgeTest` 2、`LombokSupportTest` 2、`BuildModelTest` 3、`FrameworkAnalyzerTest` 1、`AnalysisServiceTest` 1、`WatcherTest` 2、`ClasspathInferenceTest` 传递依赖 1；`McpServerStdioTest` 覆盖 8 工具/`overview`/`includeImplementations`；`mcp_probe.py` 同步扩展）。
- `fixtures/shop` 边 51 → **53**（+2 条 `DISPATCHES_TO`：`OrderRepository#save/findById` → `InMemoryOrderRepository` 实现）；`fast` 模式 EXACT 1 → 3（1 实现边 + 2 结构分发边）；`auto/solver` 仍 **53/53 EXACT**。

### 修复
- 无参 `@PostMapping`/`@GetMapping` 未生成路由（此前只在有路径字符串时产出）。
- `@Table(name = "...")` 表名解析为空（此前只认 `value/path`）。
- 死代码分析把工具类私有构造器误报为死代码（现豁免：所属类其余成员全为 `static`）。
- `report` 检查表 emoji 在 Windows GBK 控制台显示为 `?`。

### 实测（2026-12-26）
- **fixtures/shop**：10 文件 / 44 符号 / **53 边全部 EXACT（symbol-solver）**，`DISPATCHES_TO=2`，未解析 2（JUnit）；`callers InMemoryOrderRepository#save` 默认返回 `OrderService#placeOrder`，关闭 `includeImplementations` 返回 0 条；`report --check` 通过。
- **自身工程（77 文件 / 1366 符号）**：`auto` + pom 推断（**含传递依赖**，无需 `--classpath`）→ **3512 边，EXACT 3503（99.7%）**、INFERRED 9（java-ast）、未解析 **47**（此前仅直接依赖时 855）；`--full` 索引 7.7 s；`overview`：调用环 1（MiniJson 递归解析）、类型依赖环 0、死代码 nonPublic 0 / public 若干、最大复杂度 105（`ChangeContextService#changeContext`，422 行）；`report --check` 因最大复杂度阈值未通过（诚实门禁，可 `--max-complexity` 调整）。
- **框架/构建模型/Lombok 迷你仓库**：Spring 路由 3 条（GET `/api/orders/{id}`、POST `/api/orders`、GET `/api/orders/health`）、组件依赖 3 个、JPA 实体表名/主键、仓库 1 个；Maven 三模块依赖 `api→core`、Gradle `app→lib`；Lombok 迷你仓库 18 个符号中 13 个 `origin=lombok`，`auto` 下 11/11 边 EXACT（`fast` 下命中合成成员的 6 条调用为 EXACT、`resolver=lombok`，builder 链式剩余 3 条为 NAME_ONLY）。
- **基准（P1 新）**：`benchmarks/results/2026-12-26-p2-shop.*`（8 任务合计 P50 Σ 21.1 ms、输出 33.7 KB / 估算 11233 token）、`2026-12-26-p2-self.*`（9 任务 P50 Σ 100.3 ms、输出 75.3 KB / 估算 25088 token），与 P1 基准同量级（±15% 抖动内）。

### 已知限制
- 分发边只覆盖仓库内类型；Lambda/匿名类/外部接口（如直接 `extends JpaRepository`）实现的方法不建 `DISPATCHES_TO`；外部接口不落边。
- 框架语义只读注解，不解析 XML/自定义组合注解/运行时 Bean 装配；`@Repository` 缺失且仅继承外部 `JpaRepository` 的接口不会被识别为仓库。
- `dead-code`/`cycles`/`coupling` 为启发式口径（反射、动态代理、框架回调不可见）；`coupling` 未计 `DISPATCHES_TO`；`cycles(types)` 含字段引用 `REFERENCES_TYPE`，字段互引会成环。
- Gradle 构建模型只识别 `project('...')` 与 `settings` 的 `include` 静态字符串；Maven 不展开 profile/import BOM。

## [0.3.0] - 2026-12-26

v0.3 第一步（P1-1 精度）：接入 **JavaParser Symbol Solver + classpath 推断**，把声明级解析成功的边标为 `EXACT`、把未解析引用压下去。`--resolver` 默认从 `fast` 改为 `auto`（Solver + fast 兜底）。

### 新增
- **Symbol Solver 解析层**：新增依赖 `com.github.javaparser:javaparser-symbol-solver-core:3.29.0`；新增 `indexer/ResolverMode`（`fast|auto|solver`）、`indexer/SolverContext`（类型求解器链：源码根 → `--classpath` → 仓库内 `lib/libs/local-lib` 的 jar、`target/classes`、`build/classes/java/{main,test}` → pom/gradle 推断 jar → JDK 反射）、`indexer/ClasspathInference`（解析 `pom.xml` 直接依赖/parent/properties/dependencyManagement 与 `build.gradle(.kts)` 坐标，按本地仓 `codegraph.m2.repo` 系统属性 → `CODEGRAPH_M2_REPOSITORY` 环境变量 → `~/.m2/repository` 定位 jar；XML 禁用 DOCTYPE/外部实体）、`indexer/SymbolKeys`（索引器与 Solver 共用的符号 key 规则）。
- 新 CLI 参数：`index --resolver fast|auto|solver`（默认 `auto`）、`--classpath <p1;p2>`（jar/目录，`;` 或路径分隔符分隔）。
- `index` 输出新增 `resolverMode`；`stats` / `status` / `doctor` 增加 `edgesByResolver`、`coverage.edgesByResolver`、`coverage.exactRatio`、`resolverMode`。
- record 补齐隐藏成员：组件访问器 `fqn#name()`、规范构造器 `fqn#<init>(...)`（无显式构造器时自动补符号），紧凑构造器 body 正常分析。
- `benchmarks/run_bench.py` 新增 `--resolver`、`--classpath`，结果与 Markdown 增加 `resolverMode` / 解析来源；P1 基线结果 `benchmarks/results/2026-12-26-p1-shop.*`、`2026-12-26-p1-self.*`。

### 变更
- **默认解析模式 `fast` → `auto`**：`auto` = Symbol Solver 解析，失败时用 `fast` 启发式兜底；`fast` 保留 v0.2 行为；`solver` 为严格模式（Solver 失败只记 `SOLVER_UNRESOLVED`，不兜底）。
- 声明级解析规则：解析到**仓库内声明**（`SymbolIndex` 命中）→ `EXACT`、`confidence=1.0`、`resolver=symbol-solver`；解析到**外部类型**（JDK/第三方库）→ 静默忽略（不建边、不记未解析）；解析到仓库内但 key 未命中时：构造器按参数个数匹配唯一构造函数或回退类型符号，方法按参数匹配唯一候选，枚举 `values()`/`valueOf(String)` 指向枚举类型，否则记 `MEMBER_NOT_IN_GRAPH`。
- `auto` 兜底抑制：Solver 失败且 `fast` 结果仅为 `NAME_ONLY`（全局同名猜测）时不建边，改记 `SOLVER_UNRESOLVED`；其余 `fast` 兜底仍为 `INFERRED`/`HEURISTIC`（`resolver=java-ast`）。
- `REFERENCES_TYPE`：Solver 解析到仓库内类型时也标 `EXACT`（`resolver=symbol-solver`），解析到外部类型丢弃；回退 `fast` 时为 `INFERRED`（0.8）。
- `meta.resolver_mode` 与请求模式不一致时自动全量重建图谱（v0.2 旧库为 `fast`，升级后首次 `index` 会重建）；`sync` 沿用库中记录的解析模式。
- 测试 63 → **70 个**（新增 `SolverResolutionTest` 4 个、`ClasspathInferenceTest` 3 个）。

### 修复
- 同名撞名误连：仓库内 `demo.List` 与 `java.util.List` 同名时，`fast` 会把对 JDK `List` 的引用/调用连到 `demo.List`；Solver 解析到外部类型后不再误连（测试含 FAST 对照组验证旧行为）。
- 链式调用后 `NAME_ONLY` 兜底假边（如 `map.computeIfAbsent(k, ...).add(v)` 连到全局唯一 `add`）不再生成，改记 `SOLVER_UNRESOLVED`。
- record 的隐式规范构造器/访问器此前不入符号表，导致构造调用与访问器调用无法解析；已补齐。

### 实测（2026-12-26，fixtures/shop 10 文件；自身工程 63 文件 / 1063 符号）
- **fixtures/shop**：`fast` 51 边（EXACT 1 / INFERRED 47 / HEURISTIC 3）、未解析 7；`auto`/`solver` **51/51 全部 EXACT（symbol-solver）**，未解析 **2**（JUnit `assertEquals`/`assertNotNull` 缺测试依赖）；索引 518 ms → 约 640–700 ms。
- **自身工程 · fast**：2756 边（EXACT 1 / INFERRED 2393 / HEURISTIC 58 / NAME_ONLY 304），未解析 **5557**，1655 ms。
- **自身工程 · auto + `--classpath`（33 个 jar，完整依赖）**：2625 边（**EXACT 2618 = 99.7%** / INFERRED 7 为 record 旧式调用 fast 兜底），未解析 **29**（`TYPE_NOT_IN_GRAPH` 15 / `SOLVER_UNRESOLVED` 8 / `METHOD_NOT_FOUND` 6），`index --full` 5222–6201 ms。
- **自身工程 · auto + pom 自动推断（不传 `--classpath`，仅直接依赖）**：EXACT 2617 / INFERRED 8，未解析 855（缺传递依赖 jar 与部分 JDK 泛型链，不递归解析依赖的 pom）。
- 公平口径：同一文件集下 `fast` 2756 边里含大量跨类型假边（NAME_ONLY 304），`auto` 边数略少（2625）但 99.7% 为声明级 EXACT。

### 已知限制
- `ClasspathInference` 只解析**直接依赖**（不递归传递依赖），仓库没有预先 `mvn dependency:build-classpath` 时仍可能有较多外部类型未解析 → 建议 `index --classpath <file>` 或设置 `CODEGRAPH_M2_REPOSITORY`。
- 复杂链式泛型流式调用（`u.stream().map(...).toList()`、`Comparator.comparingInt(...).thenComparing(...)`）Solver 仍会失败，`auto` 回退 fast 后多为 `METHOD_NOT_FOUND`/`SOLVER_UNRESOLVED`。
- 接口→实现分发边、框架注解语义（Spring/JUnit/JPA）、Lombok 仍未做（P1 后续项）。
- 索引耗时约 3–4 倍（fixtures 约 1.3×，自身 1.7 s → 5.2–6.2 s），查询延迟基本不变。

## [0.2.0] - 2026-12-26

v0.2 = P0 全套（P0-1 ~ P0-8）：Agent 可用性 + 变更上下文 + 新鲜度 + 采用套件 + 基准与发布准备。

### 新增
- **P0-3 explore context pack**：`explore` 新增 `mode=auto|symbol|flow|area`（CLI `--mode`、MCP `mode`）。`auto` 在原有 `matches` 之外返回上下文包：`files`（按文件合并源码切片）、`callPaths`（BFS 短链在前）、`impact{count,top}`、`tests`（带 risk）、`nextSteps`；`flow` 追踪最多 3 根 / 4 跳 / 8 条调用链；`area` 按包分组并补全同包类型；`symbol` 保持旧结构。预算裁剪器抽象为 `BudgetTrimmer`，explore 有专用裁剪顺序。
- **P0-4 change-context + 风险分级**：新 CLI `codegraph change [--base|--head|--files|--markdown|--compact|--max-tokens]` 与新 MCP 工具 `change-context`。输出 `changedFiles → changedSymbols → impacted → tests → minimalReadSet → riskSummary`（可附 `markdown`）。`affected-tests` 每条结果新增 `risk/reason/via`，顶层新增 `caveat`（静态可达 ≠ 覆盖率）。新增 `util/Git`。
- **P0-5 新鲜度**：`FreshnessManager`（轻量 `mtime+size` 差异、30s 冷却的 `catchUp`、`status`），MCP 每个查询前自动 catch-up；新增 MCP 工具 `index-status`、`sync` 与 CLI `sync`、`status`；`IndexLock` 单写者 OS 文件锁（`<db>.lock`，默认等 5s）；`stats` 与 `index-status` 增加 `journalMode`。冷却/锁等待可用 `CODEGRAPH_SYNC_COOLDOWN_MS`、`CODEGRAPH_INDEX_LOCK_WAIT_MS` 或 `-Dcodegraph.sync.cooldownMs`、`-Dcodegraph.index.lockWaitMs` 调整。
- **P0-6 Agent 采用套件**：新 CLI `codegraph install`（`--client project|claude-code|cursor|vscode`、`--repo`、`--db`、`--java`、`--jar`、`--write-rules`、`--rules-file`、`--dry-run`、`--uninstall`、`--force`）与 `codegraph doctor [--repo] [--db]`；新增 `util/MiniJson` 零依赖 JSON 解析器；新增规则模板 `resources/rules/codegraph-rules.md`（`<!-- codegraph:start -->…<!-- codegraph:end -->` 围栏）；`install` **只写仓库内**配置（默认 `<repo>/.mcp.json`），幂等合并、冲突默认不覆盖、原配置非法时拒绝覆盖；`doctor` 12 项只读自检。MCP `instructions` 与 7 个工具描述改写为「何时用/何时不用」口径。
- **P0-7 基准测试**：新 CLI `codegraph bench --tasks <file.json> [--runs N] [--max-tokens N] [--compact]`（进程内 P50/P95/字节数/估算 token）；`benchmarks/run_bench.py`、任务集 `benchmarks/tasks/shop.json` / `codegraph-self.json`、结果 `benchmarks/results/2026-12-26-*.json|.md`、报告 `word/05-基准测试报告.md`。
- **P0-8 文档与发布**：根 `CHANGELOG.md`；`scripts/release.sh` / `release.cmd` 生成 `dist/codegraph-mcp-0.2.0.zip`（fat jar + LICENSE + NOTICE + Start 脚本 + 规则模板 + 配置示例 + README + CHANGELOG）；`scripts/mcp_probe.py` 覆盖 7 工具；`Start/start.cmd|sh` 直通 `install`/`doctor`/`sync`/`status`/`change`/`stats`。

### 变更
- MCP 工具从 4 个增至 **7 个**（explore / callers / impact / affected-tests / change-context / index-status / sync）；资源仍为 `codegraph://skill`。
- `stats` 新增 `journalMode`；查询结果 `graph` 块的 `stale` 判断在 v0.2 初版基础上接入新鲜度管理。
- 测试从 16（v0.1）→ 25（P0-1/2）→ 43（P0-3/4/5）→ 59（P0-6）→ **63**（P0-7）。
- LICENSE 确定为 Apache-2.0（根 `LICENSE`、`NOTICE`、`pom.xml` `<licenses>`）。

### 修复
- `explore` 紧预算下 `returnedCount` 占位导致估算超预算 5 token。
- `flow` 调用链由 DFS 改为 BFS 短链在前，避免构造器调用占满链；测试符号不作链根。
- `change-context` 整文件模式不再把类型与其构造器重复计入变更符号（避免测试风险被高估一档）。
- 冷却跳过时 `synced` 如实返回 `false` 并附 `skippedByCooldown=true`。

### 已知限制（详见 `JAVA-MCP/README.md`）
- 未接入 JavaParser Symbol Solver / classpath：`EXACT` 边极少（fixtures 1/51、自身 1/1735），`unresolved_refs` 偏高；静态可达 ≠ 覆盖率，没查到 ≠ 不存在。
- token 为 `bytes/3` 估算，不是精确 tokenizer；基准为单机 7 次采样。
- `install` 不支持写全局个人目录（`~/.claude*`、`%APPDATA%` 等）。

## [0.1.0] - 2026-12-26

第一块基底：
- JavaParser 索引器（增量、坏文件容错、测试识别）、SQLite 图谱（符号/调用/继承/类型依赖）。
- 4 个 MCP 工具（explore / callers / impact / affected-tests）+ 资源 `codegraph://skill`（Skills over MCP）；stdio 只输出 JSON-RPC。
- `Start/start.cmd`、`Start/start.sh` 工作区启动脚本；`Start/使用教程.md`。
- 样例仓库 `fixtures/shop`（10 文件 / 44 符号 / 51 边，含 1 个故意解析失败文件）与 16 个测试。
