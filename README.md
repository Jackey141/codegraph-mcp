# 工作区说明（ShadowBlade / JAVA-MCP 项目大文件夹）

本目录（`F:\WWProJect`）是整个项目的大文件夹，各目录职责固定：

| 目录 | 职责 |
|---|---|
| `JAVA-MCP/` | **项目系统代码放置地**：Java 代码图谱 + MCP Server 的全部源码、测试、脚本、样例仓库 |
| `DLC/` | **依赖 / 插件**：目前是 Maven 本地仓库 `DLC/m2-repository`（`临时产物/tools/settings.xml` 的 `localRepository` 指向这里），后续下载的依赖/插件也放这里 |
| `word/` | **需求与错误文档**：项目蓝图、架构设计、开发日志与踩坑记录、同类调研（04）、基准报告（05）、自主执行日志（06） |
| `临时产物/` | **临时下载仓库**：所有下载物先放这里（当前有 `tools/`：便携 JDK 21、Maven 3.9.16、settings.xml、下载包）。后续看系统发展决定去留；脚本会自动优先使用这里面的工具链 |
| `Start/` | **启动脚本**：工作区级启动入口 `start.cmd`（Windows）与 `start.sh`（Git Bash），自动定位便携 JDK 21、缺 jar 自动构建、缺图谱自动建索引，默认启动 MCP stdio server |
| `web/` | **产品展示页**：单文件静态页 `web/index.html`（无外部依赖，浏览器直接打开；含可交互代码图谱浏览器、解析器对比与接入示例，数据为 fixtures/shop 真实符号/边与 v0.5.1 实测） |

注意：Windows 路径大小写不敏感，`F:/WWProject` 与 `F:/WWProJect` 是同一个目录。

## 启动方式（`Start/`）

```bat
rem 默认：需要时构建 + 需要时建索引（fixtures/shop）+ 启动 MCP stdio server
Start\start.cmd

rem 指定仓库：建索引（若缺）并启动 MCP
Start\start.cmd D:\work\my-java-repo

rem 其他入口
Start\start.cmd index D:\work\my-java-repo     rem 建/增量同步图谱
Start\start.cmd install --repo D:\work\my-java-repo --write-rules   rem 写仓库内 .mcp.json + AGENTS.md 规则段（不碰全局目录）
Start\start.cmd doctor --repo D:\work\my-java-repo                  rem 只读自检：JDK/图谱/新鲜度/配置/规则
Start\start.cmd cli explore "place order" --db D:\work\my-java-repo\.codegraph\graph.db
Start\start.cmd change --base main --markdown  rem git 改动上下文报告（变更符号→影响→测试→最小阅读集→风险）
Start\start.cmd sync / status                  rem 增量同步 / 查看新鲜度（也可 Start\start.cmd cli sync|status|stats|bench ...）
Start\start.cmd build                          rem 重新构建 jar
Start\start.cmd env                            rem 查看解析到的 JDK / jar / 默认库路径
```

Git Bash 用 `Start/start.sh`（参数相同）。脚本环境变量：`CODEGRAPH_JAVA_HOME`（指定 JDK 21+）、`CODEGRAPH_REPO`（默认仓库）、`CODEGRAPH_DB`（覆盖默认图谱库）。脚本自身日志全部走 stderr，stdout 只留给 MCP JSON-RPC。
MCP 客户端接入推荐用 `codegraph install --repo <仓库> --write-rules`（默认只写仓库内 `.mcp.json`，不修改 `~/.claude*`、`%APPDATA%` 等全局个人目录；`--client cursor|vscode` 写对应仓库内配置，`--dry-run` 可预览，`--uninstall` 可卸载）；也可手动把命令配置为 `Start\start.cmd mcp --db <repo>\.codegraph\graph.db`。

完整使用教程（命令详解、MCP 接入配置、演示、FAQ、已知限制）见 [`Start/使用教程.md`](Start/使用教程.md)。
同类项目调研与开发借鉴（GitHub 20+ 项目对比、设计模式、v0.2/v0.3/v0.4 路线图）见 [`word/04-同类项目调研与借鉴.md`](word/04-同类项目调研与借鉴.md)。
基准测试报告见 [`word/05-基准测试报告.md`](word/05-基准测试报告.md)；变更历史见 [`CHANGELOG.md`](CHANGELOG.md)；自主执行日志见 [`word/06-自主执行日志.md`](word/06-自主执行日志.md)（P0-3~P0-8、P1、P2 与 v0.5.1 进度）；更新与对比报告见 [`word/07-更新说明-v0.3至v0.4.md`](word/07-更新说明-v0.3至v0.4.md)、[`word/08-更新说明-v0.5.md`](word/08-更新说明-v0.5.md)、[`word/09-v0.5.1-优化与对比报告.md`](word/09-v0.5.1-优化与对比报告.md)。
产品展示页见 [`web/index.html`](web/index.html)（单文件静态页，无需服务端，浏览器直接打开；图谱视图取 fixtures/shop 的真实符号与边，解析器对比与指标为 v0.5.1 实测）。
真实多模块仓库压测报告见 [`word/10-真实仓库压测报告.md`](word/10-真实仓库压测报告.md)（Hutool / Sa-Token，v0.5.2）；LLM A/B 量化实验见 [`word/11-LLM-AB量化实验报告.md`](word/11-LLM-AB量化实验报告.md)（`JAVA-MCP/benchmarks/llm_ab/`）；B3 检索与精度报告见 [`word/14-B3-检索与精度增强报告.md`](word/14-B3-检索与精度增强报告.md)（v0.6.0）；B4 生态与 Agent 评估见 [`word/15-B4-生态与Agent评估报告.md`](word/15-B4-生态与Agent评估报告.md)（v0.7.0，含 jlink 运行时、Streamable HTTP、多仓/worktree、Agent A/B）；v0.7.1 的 JDT 类型绑定与 workspace 清单见 [`word/16-v0.7.1-JDT类型绑定与workspace清单.md`](word/16-v0.7.1-JDT类型绑定与workspace清单.md)；v0.7.2 的 workspace 增强见 [`word/17-v0.7.2-workspace清单增强.md`](word/17-v0.7.2-workspace清单增强.md)；v0.7.3 的冲突符号命名空间隔离见 [`word/18-v0.7.3-冲突符号命名空间隔离.md`](word/18-v0.7.3-冲突符号命名空间隔离.md)；v0.7.4 的 workspace 收尾见 [`word/19-v0.7.4-workspace收尾与嵌套发现.md`](word/19-v0.7.4-workspace收尾与嵌套发现.md)；v0.8.0 的 M-10 完整接管见 [`word/20-v0.8.0-JDT完整接管.md`](word/20-v0.8.0-JDT完整接管.md)；v0.8.1 的 JDT 限制修复见 [`word/21-v0.8.1-JDT限制修复.md`](word/21-v0.8.1-JDT限制修复.md)；v0.8.2 的 classpath 上限与 doctor 缺陷修复见 [`word/22-v0.8.2-classpath与doctor修复.md`](word/22-v0.8.2-classpath与doctor修复.md)；v0.8.3 的检索与推断修复见 [`word/23-v0.8.3-检索与推断修复.md`](word/23-v0.8.3-检索与推断修复.md)；v0.8.4 的同步与 POM 解析修复见 [`word/24-v0.8.4-同步与POM修复.md`](word/24-v0.8.4-同步与POM修复.md)；v0.8.5 的同步与检索修复续见 [`word/25-v0.8.5-同步与检索修复续.md`](word/25-v0.8.5-同步与检索修复续.md)；v0.8.6 的增量重建与自检健壮性修复见 [`word/26-v0.8.6-增量重建与自检健壮性修复.md`](word/26-v0.8.6-增量重建与自检健壮性修复.md)；v0.8.7 的参数解析与元数据健壮性修复见 [`word/27-v0.8.7-参数解析与元数据健壮性修复.md`](word/27-v0.8.7-参数解析与元数据健壮性修复.md)；v0.8.8 的编号与删除文件修复见 [`word/28-v0.8.8-编号与删除文件修复.md`](word/28-v0.8.8-编号与删除文件修复.md)；v0.8.9 的死代码可见性与报告字节数修复见 [`word/29-v0.8.9-死代码可见性与报告字节数修复.md`](word/29-v0.8.9-死代码可见性与报告字节数修复.md)；v0.8.10 的子进程超时与覆盖率会话修复见 [`word/30-v0.8.10-子进程超时与覆盖率会话修复.md`](word/30-v0.8.10-子进程超时与覆盖率会话修复.md)；v0.8.11 的静态托管与命令输出修复见 [`word/31-v0.8.11-静态托管与命令输出修复.md`](word/31-v0.8.11-静态托管与命令输出修复.md)；v0.8.12 的参数、workspace 路径与扫描口径修复见 [`word/32-v0.8.12-参数与扫描口径修复.md`](word/32-v0.8.12-参数与扫描口径修复.md)；v0.8.13 的记忆文件过滤与命令退出码修复见 [`word/33-v0.8.13-记忆文件过滤与退出码修复.md`](word/33-v0.8.13-记忆文件过滤与退出码修复.md)；v0.8.14 的 ADR 编码与 workspace 状态修复见 [`word/34-v0.8.14-ADR编码与workspace状态修复.md`](word/34-v0.8.14-ADR编码与workspace状态修复.md)；v0.8.15 的 MCP 参数容错与 ADR 规范化修复见 [`word/35-v0.8.15-MCP参数与ADR规范化修复.md`](word/35-v0.8.15-MCP参数与ADR规范化修复.md)；v0.8.16 的 CLI 参数口径与文档索引修复见 [`word/36-v0.8.16-CLI参数口径与文档索引修复.md`](word/36-v0.8.16-CLI参数口径与文档索引修复.md)；v0.8.17 的 MCP schema 与参数校验修复见 [`word/37-v0.8.17-MCP-schema与参数校验修复.md`](word/37-v0.8.17-MCP-schema与参数校验修复.md)；v0.8.18 的 MCP 参数校验与 workspace 深度修复见 [`word/38-v0.8.18-MCP参数校验与workspace深度修复.md`](word/38-v0.8.18-MCP参数校验与workspace深度修复.md)；v0.8.19 的 CLI 参数规格与 HTTP 参数校验修复见 [`word/39-v0.8.19-CLI参数规格与HTTP参数校验修复.md`](word/39-v0.8.19-CLI参数规格与HTTP参数校验修复.md)；v0.8.20 的基准任务参数与 HTTP 查询参数修复见 [`word/40-v0.8.20-基准任务参数与HTTP查询参数修复.md`](word/40-v0.8.20-基准任务参数与HTTP查询参数修复.md)；v0.8.21 的 CLI 空值选项、HTTP 查询编码与 JSON 解析修复见 [`word/41-v0.8.21-CLI空值选项与HTTP编码及JSON解析修复.md`](word/41-v0.8.21-CLI空值选项与HTTP编码及JSON解析修复.md)；v0.8.22 的 CLI 空值与 MCP HTTP JSON-RPC 修复见 [`word/42-v0.8.22-CLI空值与MCP-HTTP-JSON-RPC修复.md`](word/42-v0.8.22-CLI空值与MCP-HTTP-JSON-RPC修复.md)；v0.8.23 的 CLI/HTTP 空值口径与覆盖率规格修复见 [`word/43-v0.8.23-CLI与HTTP空值口径及覆盖率规格修复.md`](word/43-v0.8.23-CLI与HTTP空值口径及覆盖率规格修复.md)；v0.8.24 的增量索引解析失败清理旧符号修复见 [`word/44-v0.8.24-增量索引解析失败清理旧符号修复.md`](word/44-v0.8.24-增量索引解析失败清理旧符号修复.md)；v0.8.25 的 CLI 空查询位置参数修复见 [`word/45-v0.8.25-CLI空查询位置参数修复.md`](word/45-v0.8.25-CLI空查询位置参数修复.md)；v0.8.26 的 workspace 空目录参数修复见 [`word/46-v0.8.26-workspace空目录参数修复.md`](word/46-v0.8.26-workspace空目录参数修复.md)；v0.8.27 的 change 空文件列表修复见 [`word/47-v0.8.27-change空文件列表修复.md`](word/47-v0.8.27-change空文件列表修复.md)；v0.8.28 的 serve 空 CORS 来源修复见 [`word/48-v0.8.28-serve空CORS来源修复.md`](word/48-v0.8.28-serve空CORS来源修复.md)；v0.8.29 的解析失败/恢复自动全量重建见 [`word/49-v0.8.29-解析失败恢复自动全量重建.md`](word/49-v0.8.29-解析失败恢复自动全量重建.md)；v0.8.30 的 mcp 空 token 修复见 [`word/50-v0.8.30-mcp空token修复.md`](word/50-v0.8.30-mcp空token修复.md)；v0.8.31 的 change 空 ref 与 HTTP 空布尔参数修复见 [`word/51-v0.8.31-change空ref与HTTP空布尔修复.md`](word/51-v0.8.31-change空ref与HTTP空布尔修复.md)；v0.8.32 的排除通配与报告输出修复见 [`word/52-v0.8.32-排除通配与报告输出修复.md`](word/52-v0.8.32-排除通配与报告输出修复.md)；v0.8.33 的源码与构建文件编码兼容修复见 [`word/53-v0.8.33-源码与构建文件编码兼容修复.md`](word/53-v0.8.33-源码与构建文件编码兼容修复.md)；v0.8.34 的配置编码与子图默认中心修复见 [`word/54-v0.8.34-配置编码与子图默认中心修复.md`](word/54-v0.8.34-配置编码与子图默认中心修复.md)；v0.8.35 的编码兼容补齐与索引 git 调用修复见 [`word/55-v0.8.35-编码兼容补齐与索引git调用修复.md`](word/55-v0.8.35-编码兼容补齐与索引git调用修复.md)；v0.8.36 的 MCP 空白参数与 cycles kind 校验统一见 [`word/56-v0.8.36-MCP空白参数与cycles-kind校验统一.md`](word/56-v0.8.36-MCP空白参数与cycles-kind校验统一.md)；v0.8.37 的 workspace 清单健壮性与 change 越界路径见 [`word/57-v0.8.37-workspace清单健壮性与change越界路径.md`](word/57-v0.8.37-workspace清单健壮性与change越界路径.md)；v0.8.38 的 install 指向性校验见 [`word/58-v0.8.38-install指向性校验与文件文案显式化.md`](word/58-v0.8.38-install指向性校验与文件文案显式化.md)；v0.8.39 的 memory 输入边界见 [`word/59-v0.8.39-memory输入边界与目录型配置路径校验.md`](word/59-v0.8.39-memory输入边界与目录型配置路径校验.md)；v0.8.40 的 watch 失败事件与文案统一见 [`word/60-v0.8.40-watch失败事件与图谱库文案统一.md`](word/60-v0.8.40-watch失败事件与图谱库文案统一.md)；全量体验测试与 P1 修复见 [`word/12-全量体验测试报告.md`](word/12-全量体验测试报告.md)（v0.5.3）。

## 当前进度

- 2026-12-26：完成 JAVA-MCP **v0.1.0** 第一块基底（索引器 + SQLite 图谱 + 四个 MCP 工具 + 技能资源 + 测试 + 文档）。
  详见 `JAVA-MCP/README.md` 与 `word/01-项目蓝图与需求.md`。
- 2026-12-26：完成 **v0.2.0（P0 全套 P0-1 ~ P0-8）**，见 `word/06-自主执行日志.md` 与 `CHANGELOG.md`：
  - **P0-1 边溯源与覆盖率**：Schema v2（`edges.tier/resolver`、`files.mtime/parse_ok`、`unresolved_refs` 表、`meta` 的 git/indexed_at/resolver_mode）+ 旧库自动迁移；每个查询结果带 `graph{indexedAt,stale,commit,coverage}`；`stats` 输出 `edgesByTier / unresolvedByReason / parseFailures / coverage`。
  - **P0-2 输出预算/精简**：`TokenBudget`（字节/3）；四工具 `maxTokens`（MCP 默认 4000）与 `compact`；`explore --detail brief|normal|full`；超预算按 源码→关系→尾部条目 裁剪并返回 `budget{truncated,omitted,next}`。
  - **P0-3 explore context pack**：`mode=auto|symbol|flow|area`，auto 返回源码分组 + 调用链 + 影响摘要 + 相关测试 + nextSteps。
  - **P0-4 change-context**：git diff / `--files` → 变更符号 → 影响面 → 测试（risk/reason/via）→ 最小阅读集 → 风险分级，可出 Markdown；`affected-tests` 增风险与口径提示。
  - **P0-5 新鲜度**：查询前自动轻量 catch-up（30s 冷却）、`index-status` / `sync` 工具与 CLI、`index.lock` 单写者锁、journalMode。
  - **P0-6 采用套件**：`install`（只写仓库内配置，幂等合并、冲突不覆盖、`--dry-run`/`--uninstall`/`--write-rules`）+ `doctor`（12 项只读自检）+ 规则围栏模板 + 7 工具描述重写。
  - **P0-7 基准**：`codegraph bench` + `benchmarks/run_bench.py` + `word/05-基准测试报告.md`（fixtures/shop 与自身源码两份基线：P50 合计 20.3 ms / 87.8 ms，默认 4000 预算有效约束输出；诚实披露 EXACT 边少、unresolved 高的精度现状）。
  - **P0-8 文档与发布**：`CHANGELOG.md`、README/教程/word 同步、`scripts/mcp_probe.py` 覆盖 7 工具、`scripts/release.sh|release.cmd` 生成 `dist/codegraph-mcp-0.2.0.zip`；测试 **63 个全绿**；**LICENSE 已补：Apache-2.0**（根 `LICENSE` + `NOTICE` + `pom.xml` `<licenses>`）。
  详见 `JAVA-MCP/README.md`、`Start/使用教程.md`、`word/03-开发日志与踩坑记录.md`、`word/05-基准测试报告.md`、`word/06-自主执行日志.md`。
- 2026-12-26：完成 **v0.3.0 第一步（P1-1 精度）**：接入 **JavaParser Symbol Solver + classpath 自动推断**，把声明级解析成功的边标为 `EXACT`（`resolver=symbol-solver`）：
  - `index --resolver fast|auto|solver`（默认 **auto**：Solver 优先 + 启发式兜底）、`--classpath <jars>`；classpath 来源含仓库内 `lib/libs`、`target/classes`、pom/gradle 直接依赖（本地仓 `DLC/m2-repository` 或 `CODEGRAPH_M2_REPOSITORY`）与 JDK 反射；`meta.resolver_mode` 变化时自动全量重建。
  - 实测：fixtures/shop **51/51 边全部 EXACT**（未解析 7 → 2）；自身工程（63 文件 / 1063 符号）带完整 classpath 时 **EXACT 2618/2625 = 99.7%**，未解析 5557 → 29（`fast` 模式仍保留可对照）。
  - record 隐藏成员（组件访问器 / 规范构造器）补齐符号；`auto` 不再生成 `NAME_ONLY` 兜底假边（改记 `SOLVER_UNRESOLVED`）；修正 `java.util.List` 与仓库内同名类型的撞名误连。
  - 测试 63 → **70 个全绿**；`stats`/`status`/`doctor` 增加 `edgesByResolver`、`coverage.exactRatio`、`resolverMode`；P1 基准 `benchmarks/results/2026-12-26-p1-*.{json,md}`；发布包 `dist/codegraph-mcp-0.3.0.zip`。
  详见 `word/06-自主执行日志.md`（P1 节）、`CHANGELOG.md` 0.3.0、`JAVA-MCP/README.md`。
- 2026-12-26：完成 **v0.4.0（P1-2 ~ P1-4 收尾 + 传递依赖 + watch）**，见 `word/06-自主执行日志.md`（第二阶段）与 `CHANGELOG.md` 0.4.0：
  - **P1-2 分发边**：新边 `DISPATCHES_TO`（接口/父类方法 → 实现/覆写方法，EXACT；Solver 覆写解析 + 结构级兜底），`callers/impact/affected-tests` 默认 `includeImplementations=true`（`--no-implementations`/MCP 参数可关）；fixtures/shop 53/53 EXACT。
  - **P1-3 构建模型 / 框架语义 / Lombok**：Maven/Gradle 模块与依赖入 `modules/module_deps`（report 出 Mermaid 图）；Spring 路由/组件注入、JPA 实体/仓库从注解表推导；Lombok 合成 getter/setter/构造器/Builder（`origin=lombok`，`auto` 与 `fast` 均 EXACT）。
  - **P1-4 图分析 + report + watch**：`cycles` / `dead-code` / `hotspots` / `coupling` / `complexity` / `overview`（新增第 8 个 MCP 工具）/ `report [--check]`（Markdown + 门禁退出码）/ `watch` 轮询同步。
  - **classpath 传递依赖**：`ClasspathInference` 读取本地仓 jar 的发布 pom（含 parent properties/dependencyManagement）BFS 展开 compile/runtime 依赖；自身工程仅 pom 推断未解析 **855 → 47**，EXACT 3503/3512（99.7%）。
  - Schema 升至 **v3**（自动迁移），测试 70 → **82 全绿**，基准 `benchmarks/results/2026-12-26-p2-*.{json,md}`，发布包 `dist/codegraph-mcp-0.4.0.zip`，MCP 探针 8 工具 PROBE OK。
- 2026-12-26：完成 **v0.5.0（P2 首批：`--resolver jdt|scip` 精确模式 + JaCoCo 覆盖率驱动测试选择）**，见 `word/06-自主执行日志.md`（第三阶段）、`word/08-更新说明-v0.5.md` 与 `CHANGELOG.md` 0.5.0：
  - **精确模式**：`--resolver jdt` 内嵌 `org.eclipse.jdt.core 3.40.0`（EPL-2.0，已补 `NOTICE`）用 `ASTParser` 绑定解析；`--resolver scip` 自带 protobuf wire 读取器导入 `index.scip`（`--scip` > `meta.scip_file` > `<repo>/index.scip`）；失败自动回退 `auto`/`fast` 并 warning；命中边标 `EXACT`、`resolver=jdt|scip`。
  - **JaCoCo 覆盖率（Schema v4）**：新表 `coverage_methods`；`coverage import|show|clear` 导入聚合或 per-test 报告（目录按文件名归因 / `标签=路径`）；`affected-tests --coverage [spec] --shadow` 与 MCP 同名参数输出 `reason=static|coverage|both`、`why`、`evidence`、数值 `confidence`、顶层 `confidence{level,score,basis}`、`runAllFallback`、`caveat`、`coverage`、`shadow`；`test-impact select|publish`。**聚合报告不归因到测试**（`runAllFallback` 保持 true），仅 per-test 报告才标 `both`/`coverage` 并可能关闭 `runAllFallback`；先 `--shadow` 再 gating。
  - 实测：fixtures/shop `jdt`/合成 `scip` 均 53/53 EXACT；自身工程 89 文件 / 1717 符号 / 4304 边：`auto` EXACT 4118（未解析 1834，9154 ms）→ `jdt` EXACT **4300（99.9%）**、未解析 1745、15658 ms；fat jar 25.8 → **40.4 MB**；覆盖率聚合场景 `medium/static+aggregate-coverage`、per-test 场景 2 条 `both`/`high`/`runAllFallback=false`/shadow 2/3。
  - 测试 82 → **98 全绿**；基准 `benchmarks/results/2026-12-26-p3-{shop,self,self-jdt}.*`；MCP 探针 `PROBE OK`（8 工具 + 覆盖率选测/shadow + 错误路径）；发布包 `dist/codegraph-mcp-0.5.0.zip`；`word/08-更新说明-v0.5.md`、`word/01/02/03/04/05/06`、README/教程/skill 同步。
  - 诚实披露：SCIP 用合成索引验证（无 scip-java 环境）；JDT 代价为体积与索引耗时；聚合覆盖率不可归因到测试；`word/04` §7.4 其余 P2 项（FTS5、文档节点、memory/ADR、多仓库/HTTP、HTML 图、CI Action、jlink）与真实仓库压测、LLM A/B 实验仍未做。
- 2026-12-26：完成 **v0.5.1（P2 收尾：真实 scip-java 验证 + JDT 批量解析优化 + 精确层未解析清零）**，见 `word/09-v0.5.1-优化与对比报告.md`、`word/06-自主执行日志.md`（第四阶段）与 `CHANGELOG.md` 0.5.1：
  - **真实 scip-java 0.12.3**：打通「内嵌 semanticdb 插件编译 → `ScipJava index-semanticdb` → `index.scip` → `--resolver scip`」链路；修复反引号转义（`` `#`<init>` ``）、重载消歧 `(+90)`、构造同行 owner 过滤、多行链式调用 `nameLine` 对齐、形参符号 `method().param.` 误判、同行同名调用游标；真实夹具 `src/test/resources/scip/shop-index.scip` 入库（得 53 边全 EXACT、未解析 0）。
  - **精度结果（带 `CODEGRAPH_M2_REPOSITORY`，89 文件 / 1743 符号 / 4408 边）**：`auto` 未解析 57 → 44；`--resolver jdt` 未解析 11 → **0**（EXACT 4408 = jdt 4092 + solver 316）；`--resolver scip`（真实 scip-java，79 文档 / 49,764 occurrence）0 未解析（EXACT 4408 = scip 4063 + solver 345）；`auto`/`jdt`/`scip` 边集合逐条一致；0.5.0 `scip` 跑同一真实索引仅 4358 边、20 未解析（shop 仅 47 边）。
  - **JDT 优化**：批量 `ASTParser.createASTs` + 行索引 + JDT 生效且仓库未用 Lombok 时跳过逐调用点 Solver 解析（Lombok 保留 Solver 回退）；`--full` 16.4–17.4 s → **14.9–15.8 s**（约 −10%，阶段分解：初始化 1.15 s / analyze 10.88 s / JDT prepare 2.91 s / 调用边 0.30 s；早期 7.5 s 单次观察不可复现，已如实披露）。
  - 测试 98 → **100 全绿**，`mcp_probe.py` PROBE OK（0.5.1），基准 `2026-12-26-p4-{shop,self,self-jdt,self-scip}.*`，jar 40,424,425 B，发布包 `dist/codegraph-mcp-0.5.1.zip`。
  - 诚实披露：`word/05` §9 的 p3 数据未设 `CODEGRAPH_M2_REPOSITORY`（未解析 1834/1745）不可与 v0.5.1 横比；SCIP 索引需与源码同步重新生成；JDT 进一步提速需让 JDT 接管类型/继承绑定（未做）。
- 2026-12-26：产品展示页 `web/index.html` 归档——写入根 README / `Start/使用教程.md` / `JAVA-MCP/README.md`，并纳入发布包（`release.sh`/`release.cmd` 复制 `web/index.html`），重新生成 `dist/codegraph-mcp-0.5.1.zip` 与 sha256。
- 2026-12-28：完成 **v0.8.0（M-10 完整接管：`--resolver jdt` 接管继承/调用/类型引用/覆写分发，无 Lombok 仓库不再启用 Symbol Solver；Sa-Token jdt 55.7 s → 22.3 s；143 测试全绿）**，见 `word/20-v0.8.0-JDT完整接管.md` 与 `CHANGELOG.md` 0.8.0。
- 2026-12-28：完成 **v0.8.2（缺陷修复：classpath 推断上限 64→400 与 `ClasspathInference` 对齐；全部解析失败的 0 符号图谱 `doctor` 改判 error / ok=false；147 测试全绿）**，见 `word/22-v0.8.2-classpath与doctor修复.md` 与 `CHANGELOG.md` 0.8.2。
- 2026-12-28：完成 **v0.8.3（检索与推断修复：Gradle 多模块 classpath 推断、长注释头源码根识别、中文 FTS/docs LIKE 兜底、`workspace status --deep/--depth`、`lib/` jar 总量上限 400；151 测试全绿）**，见 `word/23-v0.8.3-检索与推断修复.md` 与 `CHANGELOG.md` 0.8.3。
- 2026-12-29：完成 **v0.8.4（同步与 POM 解析修复：自动同步保留显式 `--classpath`、中文多词 LIKE 逐词 AND、pom 不截断且去 BOM、`explore` usage 补全；155 测试全绿）**，见 `word/24-v0.8.4-同步与POM修复.md` 与 `CHANGELOG.md` 0.8.4。
- 2026-12-29：完成 **v0.8.5（同步与检索修复续：显式 classpath 变化触发全量重建、FTS 空结果任意查询回退 LIKE 子串、Gradle map 写法依赖推断；158 测试全绿）**，见 `word/25-v0.8.5-同步与检索修复续.md` 与 `CHANGELOG.md` 0.8.5。
- 2026-12-29：完成 **v0.8.6（增量重建与自检健壮性修复：SCIP 索引路径/内容变化触发全量重建且 `--full` 沿用库中 SCIP 文件、LIKE 兜底片段大小写不敏感定位、`doctor` 对损坏 `repo_root` 元数据不再崩溃、`explore`/`workspace` 用法补全；162 测试全绿）**，见 `word/26-v0.8.6-增量重建与自检健壮性修复.md` 与 `CHANGELOG.md` 0.8.6。
- 2026-12-29：完成 **v0.8.7（参数解析与元数据健壮性修复：`--html`/`--ci`/`--launcher`/`--http` 布尔旗标不再吞位置参数、`--include-implementations` 可选值不吞符号；损坏 `repo_root` 元数据时 `explore`/`change-context`/`/api/doctor` 不再崩溃；165 测试全绿）**，见 `word/27-v0.8.7-参数解析与元数据健壮性修复.md` 与 `CHANGELOG.md` 0.8.7。
- 2026-12-29：完成 **v0.8.8（编号与删除文件修复：`memory add` ADR 编号按已有最大编号+1、删除中间 ADR 不再冲突；`change-context` git 差异含删除文件，删除的 `.java` 不再被忽略；167 测试全绿）**，见 `word/28-v0.8.8-编号与删除文件修复.md` 与 `CHANGELOG.md` 0.8.8。
- 2026-12-29：完成 **v0.8.9（死代码可见性与报告字节数修复：包级私有类里的死 public 方法进入默认候选；`report --html` 的 `bytes` 改为 UTF-8 字节数；169 测试全绿）**，见 `word/29-v0.8.9-死代码可见性与报告字节数修复.md` 与 `CHANGELOG.md` 0.8.9。
- 2026-12-29：完成 **v0.8.10（子进程超时与覆盖率会话修复：`Git.run` 与 `Installer` 版本探测改为并发读流 + 按超时强制终止；`JaCoCoXml` 解析 `<sessioninfo>` 填充 `Report.sessions` 并在导入摘要输出；172 测试全绿）**，见 `word/30-v0.8.10-子进程超时与覆盖率会话修复.md` 与 `CHANGELOG.md` 0.8.10。
- 2026-12-29：完成 **v0.8.11（静态托管与命令输出修复：静态文件路径不再二次解码（`+`/`%` 文件名 404）；`memory search` 无库兜底关闭目录流并跳过 `*.md` 目录；`change-context --markdown` 不再就地重排 `changedSymbols`；175 测试全绿）**，见 `word/31-v0.8.11-静态托管与命令输出修复.md` 与 `CHANGELOG.md` 0.8.11。
- 2026-12-29：完成 **v0.8.12（参数、workspace 路径与扫描口径修复：布尔旗标支持 `--flag=true/false`；`workspace add` 拒绝路径中段 `..`；`临时产物`/`.gradle` 等跳过目录在单仓索引与文档重建中统一；177 测试全绿）**，见 `word/32-v0.8.12-参数与扫描口径修复.md` 与 `CHANGELOG.md` 0.8.12。
- 2026-12-29：完成 **v0.8.13（记忆文件过滤与命令退出码修复：`memory list/show/findAdr/add` 跳过名为 `*.md` 的目录；`sync` 失败与 `install` 冲突返回非零退出码；179 测试全绿）**，见 `word/33-v0.8.13-记忆文件过滤与退出码修复.md` 与 `CHANGELOG.md` 0.8.13。
- 2026-12-29：完成 **v0.8.14（ADR 编码与 workspace 状态修复：`memory` 子命令按 UTF-8→GBK 回退读取 ADR；`workspace status` 的 `unlisted` 排除已 `exclude` 仓库；`Workspace.withoutRepo(null, ...)` 不再 NPE；181 测试全绿）**，见 `word/34-v0.8.14-ADR编码与workspace状态修复.md` 与 `CHANGELOG.md` 0.8.14。
- 2026-12-29：完成 **v0.8.15（MCP 参数容错与 ADR 规范化修复：MCP `ToolArgs` 布尔字面量按 `true/false/1/0/yes/no/on/off` 解析且非法值报错、字符串浮点 `"8.0"` 可转整数；`memory add` 标题换行折叠为空格、`--symbols` 去空白去空项并统一以 `", "` 连接；184 测试全绿）**，见 `word/35-v0.8.15-MCP参数与ADR规范化修复.md` 与 `CHANGELOG.md` 0.8.15。
- 2026-12-29：完成 **v0.8.16（CLI 参数口径与文档索引修复：`--include-implementations` 校验接受 `true/false/1/0/yes/no/on/off` 与 Args 口径统一；`memory` 未显式 `--db` 时默认库随 `--repo` 定位；`rebuildDocuments` 读取 Markdown/ADR 按 UTF-8→GBK 回退，GBK 文档不再被静默跳过；187 测试全绿）**，见 `word/36-v0.8.16-CLI参数口径与文档索引修复.md` 与 `CHANGELOG.md` 0.8.16。
- 2026-12-29：完成 **v0.8.17（MCP schema 与参数校验修复：MCP `change-context` schema（stdio+HTTP）补 `head`；`serve` 的 `PORT` 环境变量按 1..65535 中文校验；`Workspace.isExcluded` 的 `**/X` 可匹配根目录文件；189 测试全绿）**，见 `word/37-v0.8.17-MCP-schema与参数校验修复.md` 与 `CHANGELOG.md` 0.8.17。
- 2026-12-29：完成 **v0.8.18（MCP 参数校验与 workspace 深度修复：HTTP `tools/call` 补齐 inputSchema 校验；`ToolArgs.intValue` 拒绝小数/越界 Number；`workspace` 显式 `--depth` 优先于 `--deep`；191 测试全绿）**，见 `word/38-v0.8.18-MCP参数校验与workspace深度修复.md` 与 `CHANGELOG.md` 0.8.18。
- 2026-12-30：完成 **v0.8.19（CLI 参数规格与 HTTP 参数校验修复：缺值选项不再静默回退默认值；`test-impact select` 白名单补齐 `--depth/--limit/--max-tokens/--include-implementations/--no-implementations`；`workspace init` 已有清单先返回 `exists` 再扫描；HTTP `tools/call` 校验非对象 `arguments`、数组元素类型与可选参数 `null`；195 测试全绿）**，见 `word/39-v0.8.19-CLI参数规格与HTTP参数校验修复.md` 与 `CHANGELOG.md` 0.8.19。
- 2026-12-30：完成 **v0.8.20（基准任务参数与 HTTP 查询参数修复：`bench` 任务级 `compact`/`maxTokens` 覆盖全局默认且任务参数拒绝小数/越界与非法布尔；HTTP 布尔查询参数与 `format` 非法值返回 400；CLI `--db=`/`--out=` 空值报错；199 测试全绿）**，见 `word/40-v0.8.20-基准任务参数与HTTP查询参数修复.md` 与 `CHANGELOG.md` 0.8.20。
- 2026-12-30：完成 **v0.8.21（CLI 空值选项、HTTP 查询编码与 JSON 解析修复：`--repo=`/`--web=`/`--mode=` 等 13 类空值选项报「不能为空」；HTTP 查询参数非法 percent 编码返回 400；`change-context` 只拒绝 `..` 路径段；`MiniJson` 严格校验非法数字与控制字符；203 测试全绿）**，见 `word/41-v0.8.21-CLI空值选项与HTTP编码及JSON解析修复.md` 与 `CHANGELOG.md` 0.8.21。
- 2026-12-30：完成 **v0.8.22（CLI 空值与 MCP HTTP JSON-RPC 修复：`--coverage=`/`--test=`/`--min-exact-ratio=`/`--java=`/`--jar=` 空值报错；`index ""`/`coverage import ""`/`test-impact publish ""` 报用法；MCP HTTP 缺会话 400、`id:null` 回包、无会话通知 202；206 测试全绿）**，见 `word/42-v0.8.22-CLI空值与MCP-HTTP-JSON-RPC修复.md` 与 `CHANGELOG.md` 0.8.22。
- 2026-12-30：完成 **v0.8.23（CLI/HTTP 空值口径与覆盖率规格修复：数值空值报「不能为空」；HTTP `mode=`/`detail=`/`format=`/`coverage=` 空值 400，`@STORED` 大小写兼容；覆盖率规格 `label=` 空路径与仅分隔符报错；208 测试全绿）**，见 `word/43-v0.8.23-CLI与HTTP空值口径及覆盖率规格修复.md` 与 `CHANGELOG.md` 0.8.23。
- 2026-12-30：完成 **v0.8.24（增量索引解析失败清理旧符号修复：已索引文件变为语法错误后 `parse_ok=0` 会清理该文件旧符号/边/未解析引用/注解并剪除悬空边，不再保留过期符号；209 测试全绿）**，见 `word/44-v0.8.24-增量索引解析失败清理旧符号修复.md` 与 `CHANGELOG.md` 0.8.24。
- 2026-12-30：完成 **v0.8.25（CLI 空查询位置参数修复：`explore/callers/impact/affected-tests/test-impact select` 显式空/纯空白查询或符号报「用法」错误退出码 2，不再返回空查询结果或「未找到符号: 」；210 测试全绿）**，见 `word/45-v0.8.25-CLI空查询位置参数修复.md` 与 `CHANGELOG.md` 0.8.25。
- 2026-12-30：完成 **v0.8.26（workspace 空目录参数修复：`workspace init/list/status/add/remove/exclude/unexclude` 显式空/纯空白 workspace 目录报「workspace 目录不能为空」退出码 2，不再回退当前目录；211 测试全绿）**，见 `word/46-v0.8.26-workspace空目录参数修复.md` 与 `CHANGELOG.md` 0.8.26。
- 2026-12-30：完成 **v0.8.27（change 空文件列表修复：`change --files ","` 与 HTTP `files=`/`files=,` 报错，不再静默退回 git 模式；212 测试全绿）**，见 `word/47-v0.8.27-change空文件列表修复.md` 与 `CHANGELOG.md` 0.8.27。
- 2026-12-30：完成 **v0.8.28（serve 空 CORS 来源修复：`serve --cors=` 显式空值报「参数 --cors 不能为空」退出码 2，不再被当作 `*` 允许任意来源；213 测试全绿）**，见 `word/48-v0.8.28-serve空CORS来源修复.md` 与 `CHANGELOG.md` 0.8.28。
- 2026-12-30：完成 **v0.8.29（解析失败/恢复自动全量重建：正常→语法错误或 `parse_ok=0`→恢复时自动全量重建，坏文件清理旧符号并记录未解析引用、修复后调用边恢复；213 测试全绿）**，见 `word/49-v0.8.29-解析失败恢复自动全量重建.md` 与 `CHANGELOG.md` 0.8.29。
- 2026-12-30：完成 **v0.8.30（mcp 空 token 修复：`mcp --http --token=` 显式空值报「参数 --token 不能为空」退出码 2，不再静默回退 `CODEGRAPH_MCP_TOKEN`；214 测试全绿）**，见 `word/50-v0.8.30-mcp空token修复.md` 与 `CHANGELOG.md` 0.8.30。
- 2026-12-31：完成 **v0.8.31（change 空 ref 与 HTTP 空布尔参数修复：CLI/HTTP `base=`/`head=` 与 HTTP 空布尔查询参数报错；`watch --max-polls 0` 允许不限次数；215 测试全绿）**，见 `word/51-v0.8.31-change空ref与HTTP空布尔修复.md` 与 `CHANGELOG.md` 0.8.31。
- 2026-12-31：完成 **v0.8.32（排除通配与报告输出修复：`workspace exclude` 支持 `?`/`[...]`/`{...}` 与 `**/dir` 目录路径；`report --out` 目录给中文错误；217 测试全绿）**，见 `word/52-v0.8.32-排除通配与报告输出修复.md` 与 `CHANGELOG.md` 0.8.32。
- 2026-12-31：完成 **v0.8.33（源码与构建文件编码兼容修复：JDT 批量/单文件解析与 pom/Gradle 读取统一 UTF-8→GBK 回退并剥离 BOM；220 测试全绿）**，见 `word/53-v0.8.33-源码与构建文件编码兼容修复.md` 与 `CHANGELOG.md` 0.8.33。
- 2026-12-31：完成 **v0.8.34（配置编码与子图默认中心修复：Installer/Doctor 配置与规则读取统一编码回退；`/api/graph` 缺省中心动态选取；223 测试全绿）**，见 `word/54-v0.8.34-配置编码与子图默认中心修复.md` 与 `CHANGELOG.md` 0.8.34。
- 2027-01-01：完成 **v0.8.35（编码兼容补齐与索引 git 调用修复：`SolverContext.readPackage`/workspace 清单/bench 任务文件/JaCoCo XML 统一编码回退与 BOM 剥离；`Git` 输出解码回退；`ProjectIndexer` 写 git 元数据改用受控调用；MCP HTTP 请求体容忍 BOM；229 测试全绿）**，见 `word/55-v0.8.35-编码兼容补齐与索引git调用修复.md` 与 `CHANGELOG.md` 0.8.35。
- 2027-01-01：完成 **v0.8.36（MCP 空白参数与 cycles kind 校验统一：MCP 工具 `affected-tests.coverage`、`change-context.base/head/files` 显式空白/空数组不再静默退回 `@stored` 或 git 工作区模式；CLI `cycles --kind=` 与 HTTP `/api/analysis/cycles?kind=` 空值给出明确中文报错、非法值文案三端统一；234 测试全绿）**，见 `word/56-v0.8.36-MCP空白参数与cycles-kind校验统一.md` 与 `CHANGELOG.md` 0.8.36。
- 2027-01-01：完成 **v0.8.37（workspace 清单健壮性与 change 越界路径显式化：损坏清单不再被 `workspace add` 静默覆盖或忽略（add/list/remove/exclude/init/status/doctor 显式报「清单格式非法」）；同名叶目录 add 去重、remove 匹配多个时要求改用路径；exclude 拒绝非法 glob 与 `..` 段，add/exclude 在归一化前拦绝对路径；`change --files` 越界/非法路径输出 `rejectedFiles`；239 测试全绿）**，见 `word/57-v0.8.37-workspace清单健壮性与change越界路径.md` 与 `CHANGELOG.md` 0.8.37。
- 2027-01-01：完成 **v0.8.38（install 指向性校验与文件报错文案显式化：`install` 显式 `--jar` 指向不存在/非 `.jar` 文件、显式 `--java` 为路径写法但文件不存在、显式 `--db` 指向目录等非普通文件时直接报错，不再静默把坏配置写进客户端配置文件；`coverage import`/`bench --tasks`/`memory add --file` 对目录的报错统一「不存在或不是普通文件」；243 测试全绿）**，见 `word/58-v0.8.38-install指向性校验与文件文案显式化.md` 与 `CHANGELOG.md` 0.8.38。
- 2027-01-01：完成 **v0.8.39（memory 输入边界与目录型配置路径校验：`memory` 各子命令 `--repo` 必须是已存在目录（此前 `add` 静默创建目录树、`search` 抛裸 `NoSuchFileException`）；`memory add` 同时给 `--content` 与 `--file` 报「二选一」；`install` 客户端配置/规则文件路径已是目录时 fail fast；245 测试全绿）**，见 `word/59-v0.8.39-memory输入边界与目录型配置路径校验.md` 与 `CHANGELOG.md` 0.8.39。
- 2027-01-01：完成 **v0.8.40（watch 失败事件显式化与图谱库文案统一：`watch` 对 repo-missing/sync-failed/poll-failed 每轮回调失败事件（此前完全静默像挂死）；查询命令/bench/doctor/mcp 的 `--db` 目录报错统一「不存在或不是普通文件」；`install --ci` 工作流路径已是目录时 fail fast；247 测试全绿）**，见 `word/60-v0.8.40-watch失败事件与图谱库文案统一.md` 与 `CHANGELOG.md` 0.8.40。
- 2026-12-28：完成 **v0.8.1（v0.8.0 披露限制修复：JDT varargs 覆写参数口径、JDT 使用全部源码根、Lombok 全仓只扫描一次；145 测试全绿）**，见 `word/21-v0.8.1-JDT限制修复.md` 与 `CHANGELOG.md` 0.8.1。
- 2026-12-28：完成 **v0.7.4（workspace 收尾：`workspace init --deep/--depth` 递归发现嵌套仓库、`workspace add` 仓库类型与路径重叠校验、`workspace status` 未列入清单仓库 `unlisted` 提示；141 测试全绿）**，见 `word/19-v0.7.4-workspace收尾与嵌套发现.md` 与 `CHANGELOG.md` 0.7.4。
- 2026-12-28：完成 **v0.7.3（跨仓冲突符号命名空间隔离：同名 FQN 非首个仓库加 `<repo>::` 前缀、边/未解析/外部父类型/注解同步改写、隔离集合变化自动全量重建；139 测试全绿）**，见 `word/18-v0.7.3-冲突符号命名空间隔离.md` 与 `CHANGELOG.md` 0.7.3。
- 2026-12-28：完成 **v0.7.2（workspace 清单增强：清单范围索引、`workspace exclude/unexclude` 排除同名冲突文件、`add/remove` 嵌套仓库、逐仓 files/symbols/edges 统计；138 测试全绿）**，见 `word/17-v0.7.2-workspace清单增强.md` 与 `CHANGELOG.md` 0.7.2。\n- 2026-12-28：完成 **v0.7.1（M-10 部分：JDT 类型/继承绑定生成精确继承边与外部父类型 FQN；多仓 workspace 清单 `workspace init|list|status` 与跨仓同名 FQN 冲突检测；135 测试全绿）**，见 `word/16-v0.7.1-JDT类型绑定与workspace清单.md` 与 `CHANGELOG.md` 0.7.1。\n- 2026-12-27：完成 **v0.7.0（B4 批次：`report --html` 交互依赖图 + CI 门禁模板、jlink 精简运行时、MCP Streamable HTTP + 多仓/worktree、多轮 tool-use Agent A/B；130 测试全绿）**，见 `word/15-B4-生态与Agent评估报告.md` 与 `CHANGELOG.md` 0.7.0。\n- 2026-12-27：完成 **v0.6.0（B3 批次：Schema v5 + FTS5 全文检索、Javadoc/Markdown 文档节点、memory/ADR、外部父类型、bench 内存/GC 与 SCIP 真实模块验证；124 测试全绿）**，见 `word/14-B3-检索与精度增强报告.md` 与 `CHANGELOG.md` 0.6.0。
- 2026-12-27：完成 **v0.5.5（B2 批次：HTTP 与 MCP 能力对齐、Web depth/历史/导出与本地后端引导、Windows UTF-8、change --files 评分；120 测试全绿）**，见 `word/13-后续排期与路线图.md` 与 `CHANGELOG.md` 0.5.5。
- 2026-12-27：完成 **v0.5.5（B2 批次：HTTP 与 MCP 能力对齐、Web depth/历史/导出与本地后端引导、Windows UTF-8、change --files 评分；120 测试全绿）**，见 `word/13-后续排期与路线图.md` 与 `CHANGELOG.md` 0.5.5。
- 2026-12-27：完成 **v0.5.4（B1 批次：CLI/MCP/HTTP 三端校验与错误码一致性、doctor 覆盖率检查、watch 事件、start.cmd 修复；118 测试全绿）**，见 `word/13-后续排期与路线图.md` 与 `CHANGELOG.md` 0.5.4。
- 2026-12-27：完成 **v0.5.3（全量体验测试 P1-1~P1-4 修复 + 版本文案同步）**：修复 Web 在线解析器统计污染与动作按钮取错符号、MCP 未知工具错误名硬编码、`install` 绑死便携 JDK 绝对路径（新增 `--launcher`）；109 测试全绿，页面与技能资源文案同步至 0.5.3，发布包 `dist/codegraph-mcp-0.5.3.zip`；详见 `word/12-全量体验测试报告.md` 与 `CHANGELOG.md` 0.5.3。
- 2026-12-27：完成 **v0.5.2（真实多模块仓库压测 + 4 个修复 + LLM A/B 量化实验框架）**，见 [`word/10-真实仓库压测报告.md`](word/10-真实仓库压测报告.md)、[`word/11-LLM-AB量化实验报告.md`](word/11-LLM-AB量化实验报告.md)、`word/06-自主执行日志.md`（第五阶段）与 `CHANGELOG.md` 0.5.2：
  - **真实仓库**：Hutool 5.8.48（23 模块 / 2,277 文件 / 26,945 符号 / 42,235–42,346 边）与 Sa-Token（134 模块 / 1,034 文件 / 6,647 符号）；`mvn dependency:go-offline` 预取依赖后 Hutool 未解析 9,844 → 2,377（auto）/ 1,637（jdt），EXACT 97.2% / 99.7%；无 Lombok 仓库 JDT 比 auto 快约 **2.0×**（Sa-Token 55.8 s vs 110.3 s）。
  - **修复**：`LombokSupport.isSynthetic` 未 `containsData` 崩溃（Hutool 索引 ~60 s 处必崩）+ `@AllArgsConstructor` 被跳过；`PreciseTargets` 构造器重载按实参简单类型消歧（Hutool auto/jdt 边差 2,095/2,208 → 773/884）；`BuildModel`/`ClasspathInference` 扫描上限放宽（Sa-Token 模块 64 → 134、module_deps 0 → 260）；`Main` 增加 `-Dcodegraph.debug` 堆栈开关。
  - **LLM A/B 实验与首轮实测**：`benchmarks/llm_ab/`（8 题三臂：A 朴素 grep / C 类名限定轮转 grep / B 图谱上下文，支持 `--resume` 续跑）。匿名免费模型（非 GLM）下 24/24 成功：macro 平均召回 A **3.1%** / C **15.6%** / B **65.3%**，全对率 0% / 12.5% / **62.5%**，平均上下文 **756** vs ~3,000 字符、prompt tokens 省约 59%；B 上下文含答案率 100%（48/48），失分来自弱模型回显符号。详见 `word/11`。
  - 测试 100 → **102 全绿**，版本 0.5.2，`mcp_probe.py` PROBE OK，发布包 `dist/codegraph-mcp-0.5.2.zip`；诚实披露见 `word/10` §4/§6、`word/11`。
