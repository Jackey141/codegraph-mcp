# Changelog

本项目遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 的记录方式；v0.2 为 P0 全套，v0.3/v0.4 为 P1 精度与深度分析，v0.5 为 P2 精确模式（JDT/SCIP）与 JaCoCo 覆盖率驱动测试选择，v0.5.1 为 P2 精度/性能收尾（真实 scip-java 验证 + JDT 优化 + 未解析清零），v0.5.2 为真实多模块仓库压测（4 个修复）+ LLM A/B 量化实验框架，v0.5.3 为全量体验测试 P1 修复与版本文案同步，v0.5.4 为 B1 批次（校验/错误码/反馈一致性），v0.5.5 为 B2 批次（Web 闭环、HTTP 能力对齐与编码/体验修复），v0.6.0 为 B3 批次（Schema v5 + FTS5/文档节点/ADR/外部父类型/内存 GC 采集与 SCIP 真实模块验证），v0.7.0 为 B4 批次（交互依赖图 + CI 门禁模板、jlink 运行时、MCP Streamable HTTP + 多仓/worktree、多轮 tool-use Agent A/B），v0.7.1 为 M-10 部分（JDT 类型继承绑定）+ 多仓 workspace 清单与 FQN 冲突检测，v0.7.2 为 workspace 清单增强（范围索引、include/exclude 冲突排除、嵌套仓库增删、逐仓统计），v0.7.3 为跨仓冲突符号命名空间隔离（`<repo>::` 前缀 + 同仓调用正确归属 + 隔离变化自动全量重建），v0.7.4 为 workspace 收尾（嵌套仓库递归发现 `--deep/--depth`、`workspace add` 合法性/重叠校验、`workspace status` 未列入清单仓库提示），v0.8.0 为 M-10 完整接管（JDT 接管继承/调用/类型引用/覆写，无 Lombok 仓库不再启用 Symbol Solver），v0.8.1 修复 v0.8.0 披露的 JDT varargs 覆写参数口径、源码根上限与 Lombok 全仓重复扫描，v0.8.2 为缺陷修复（classpath 推断上限对齐 400、全解析失败图谱 doctor 判错），v0.8.3 为检索与推断修复（Gradle 多模块 classpath 推断、长注释头源码根识别、中文 FTS/docs LIKE 兜底、`workspace status --deep/--depth`、`lib/` jar 总量上限），v0.8.4 为同步与 POM 解析修复（显式 classpath 跨自动同步保留、中文多词 LIKE 逐词 AND、pom 不截断且去 BOM、`explore` usage 补全），v0.8.5 为同步与检索修复续（显式 classpath 变化触发全量重建、FTS 空结果任意查询回退 LIKE 子串、Gradle map 写法依赖推断），v0.8.6 为增量重建与自检健壮性修复（SCIP 索引变化触发全量重建且 `--full` 沿用库中 SCIP 文件、LIKE 兜底片段大小写不敏感定位、`doctor` 对损坏 `repo_root` 元数据不再崩溃、用法提示补全），v0.8.7 为参数解析与元数据健壮性修复（`--html`/`--ci`/`--launcher`/`--http` 布尔旗标不再吞位置参数、`--include-implementations` 可选值不吞符号；损坏 `repo_root` 元数据时 `explore`/`change-context`/`/api/doctor` 不再崩溃），v0.8.8 为编号与删除文件修复（`memory add` ADR 编号按已有最大编号+1、`change-context` git 差异含删除文件），v0.8.9 为死代码可见性与报告字节数修复（死代码有效可见性按最外层类型可见性降级、`report --html` 的 `bytes` 按 UTF-8 字节数），v0.8.10 为子进程超时与覆盖率会话修复（`Git.run` 与 `Installer` 版本探测先读输出再 waitFor 导致超时不生效，改为并发读流后按超时强制终止；`JaCoCoXml` 的 `<sessioninfo>` 此前被忽略导致 `Report.sessions` 恒空），v0.8.11 为静态托管与命令输出修复（静态文件路径二次解码导致文件名含 `+`/`%` 的页面 404；`memory search` 无库兜底遍历目录流未关闭且遇到 `*.md` 目录崩溃；`change-context --markdown` 就地重排 `changedSymbols` 改变 JSON 输出顺序），v0.8.12 为参数、workspace 路径与扫描口径修复（布尔旗标 `--flag=true/false` 被当成未知选项；`workspace add` 未拒绝路径中段的 `..`；`临时产物` 等目录在单仓索引/文档重建中未跳过），v0.8.13 为记忆文件过滤与命令退出码修复（`memory list/show/findAdr/add` 未过滤名为 `*.md` 的目录；`sync` 失败与 `install` 冲突仍返回退出码 0），v0.8.14 为 ADR 编码与 workspace 状态修复（GBK 编码 ADR 在 `memory` 子命令读取失败；`workspace status` 把已 `exclude` 的仓库仍列为 `unlisted`；`Workspace.withoutRepo(null, ...)` NPE），v0.8.15 为 MCP 参数容错与 ADR 规范化修复（MCP `ToolArgs` 把 `"yes"`/`"1"`/`"on"` 静默判为 false、字符串浮点 `"8.0"` 被当非法整数；`memory add` 标题换行只替换 frontmatter、`--symbols` 未去空白且保留空项），v0.8.16 为 CLI 参数口径与文档索引修复（`--include-implementations` 校验只认 true/false 与 Args 口径不一致；`memory` 未传 `--db` 时忽略 `--repo` 的默认库；`rebuildDocuments` 只按 UTF-8 读 Markdown/ADR 导致 GBK 文档被静默跳过），v0.8.17 为 MCP schema 与参数校验修复（`change-context` schema 缺 `head` 导致 stdio 拒绝该参数；`serve` 的 `PORT` 环境变量未校验；`**/X` 排除模式匹配不到根目录文件），v0.8.18 为 MCP 参数校验与 workspace 深度修复（HTTP `tools/call` 补齐 inputSchema 校验、`ToolArgs.intValue` 拒绝小数/越界 Number、`workspace` 显式 `--depth` 优先于 `--deep`），v0.8.19 为 CLI 参数规格与 HTTP 参数校验修复（缺值选项静默回退默认值、`test-impact select` 白名单漏选项、嵌套 workspace 重复 init 误报未发现、HTTP `arguments` 非对象/数组元素/null 未校验），v0.8.20 为基准任务参数与 HTTP 查询参数修复（bench 任务级 `compact`/`maxTokens` 被忽略、任务参数 Number 截断/布尔静默 false；HTTP 布尔与 `format` 查询参数非法值静默回退；CLI `--db=`/`--out=` 空值落到当前目录），v0.8.21 为 CLI 空值选项、HTTP 查询编码与 JSON 解析修复（`--repo=`/`--web=`/`--mode=` 等空值静默回退默认或落到当前目录；HTTP 查询参数非法 percent 编码被静默跳过；`change-context` 误伤含 `..` 的合法文件名；`MiniJson` 接受 `01/1./.5` 等非法 JSON 数字与未转义控制字符），v0.8.22 为 CLI 空值与 MCP HTTP JSON-RPC 修复（`--coverage=`/`--test=`/`--min-exact-ratio=`/`--java=`/`--jar=` 空值静默回退；`index ""` 索引当前目录；MCP HTTP 缺会话请求返回 200、`id:null` 被当通知、无会话通知回错误包），v0.8.31 为 change 空 ref 与 HTTP 空布尔参数修复（CLI `--base=`/`--head=` 与 HTTP `base=`/`head=` 空值报错、HTTP 显式空布尔查询参数报错、`watch --max-polls 0` 允许不限次数），v0.8.32 为排除通配与报告输出修复（`Workspace.isExcluded` 补齐 `?`/`[...]`/`{...}` 通配与 `**/dir` 目录路径匹配、`report --out` 指向目录时给中文参数错误），v0.8.33 为源码与构建文件编码兼容修复（JDT 批量/单文件解析与 pom/Gradle 读取统一 UTF-8→GBK 回退并剥离 BOM），v0.8.34 为配置编码与子图默认中心修复（Installer/Doctor 规则与 MCP 配置统一 UTF-8→GBK 回退；HTTP `/api/graph` 缺省 `q` 改为按当前图入度动态选中心，不再写死夹具符号 `placeOrder`），v0.8.35 为编码兼容补齐与索引 git 调用修复（`SolverContext.readPackage`、workspace 清单、bench 任务文件、JaCoCo XML 统一 UTF-8→GBK 回退并剥 BOM；`Git` 输出解码回退与 `ProjectIndexer` 写 git 元数据改用受控调用；MCP HTTP 请求体容忍 UTF-8 BOM），v0.8.36 为 MCP 空白参数与 cycles kind 校验统一（MCP 工具 `affected-tests.coverage`、`change-context.base/head/files` 显式空白/空数组不再静默退回 `@stored` 或 git 工作区模式；CLI `cycles --kind=` 与 HTTP `/api/analysis/cycles?kind=` 空值给出明确中文报错、非法值文案改为三端通用的「参数 kind」），v0.8.37 为 workspace 清单健壮性与 change 越界路径显式化（清单存在但无法解析时 add 不再静默覆盖（原仓库与 exclude 不再丢失），list/remove/exclude/init/status/doctor 显式报「清单格式非法」；同名叶目录 add 去重、remove 匹配多个时要求改用路径；exclude 拒绝非法 glob 与 .. 段，add/exclude 在归一化前拦绝对路径；change --files 越界/非法路径输出 rejectedFiles），v0.8.38 为 install 指向性校验与文件报错文案显式化（install 显式 --jar/--java/--db 指向不存在的文件或目录、非 .jar 文件时不再静默把坏配置写进客户端配置文件；覆盖率/任务/--file 报错文案统一「不存在或不是普通文件」），v0.8.39 为 memory 输入边界与目录型配置路径校验（memory 各子命令 --repo 必须是已存在目录；memory add 拒绝同时给出 --content 与 --file；install 客户端配置/规则文件路径已是目录时 fail fast），v0.8.40 为 watch 失败事件显式化与图谱库文案统一（Watcher.run 对确定性失败每轮回调；查询/bench/doctor/mcp 的 --db 目录报错统一「不存在或不是普通文件」；install --ci 目录冲突 fail fast），v0.8.41 为 workspace 路径大小写不敏感匹配（Windows 上 add 判重/重叠校验/remove 匹配忽略大小写，Linux 保持原语义），v0.8.42 为 CLI 多余位置参数与子命令选项误用拦截（CommandSpec 校验位置参数数量上限与 memory/workspace/coverage/test-impact 子动词级参数白名单，多余位置参数或不会生效的参数不再静默忽略），v0.8.43 为增量同步跨文件新符号漏建边修复（变更文件新增方法/重载/类型后，定向重解析对相关名字有未解析引用的未变文件，使增量 callers 与未解析引用计数与全量一致），v0.8.44 为 MCP Streamable HTTP `GET /mcp` SSE 支持（返回事件流、心跳、会话通知队列推送、会话删除自动关流；POST 响应保持 JSON），v0.8.45 为 touch 文件新鲜度永久 stale 修复（哈希未变同步 `files.mtime`，内容未变时 catch-up 以 `up-to-date` 收口并消除永久 stale），v0.8.46 为符号删除/改名后增量漏记未解析引用修复（对指向被删符号的入边源文件与被删名字命中的未解析文件定向重解析，增量 `unresolvedRefs` 与全量一致），v0.8.47 为 uninstall 第三方同名配置归属保护（非 codegraph-mcp 归属的同名 codegraph 条目默认不删除并报退出码 1，`--force` 才强制移除），v0.8.48 为新增重载调用改绑的增量同步修复（按同名方法/构造器调用边源文件定向重解析，使已解析到旧重载的调用改绑到更具体的新重载），v0.8.49 为 install 推断参数校验补全（省略 --jar 自动推断失败 fail fast、裸名 --java 按 PATH 查找校验、--db 祖先目录校验），v0.8.50 为 change --files 被拒路径原因细化（rejectedFileDetails 给出 path-traversal/outside-repo/repo-root/invalid-path 等原因与中文说明），v0.8.51 为 workspace 深层 src 布局仓库识别（直接 src/ 下任意深度有 .java 也判定为仓库，分组目录不误判），v0.8.52 为剩余 17 项清单收口（FTS 中文/驼峰切分、外部父类型 FQN 补全、Lombok JDT 接管、坏清单阻断与 exclude 恢复、SSE Last-Event-ID 重放与并发上限可配、watch --max-failures、子进程树清理等），v0.8.53 为注释对齐与检索/卸载/SSE 边界修复（FTS 片段回退、clearAll 保留 fts_layout、SSE 超前 id 不清队列、第三方运行时保护、exclude 大小写判等、MiniJson Unicode 转义严格化），v0.8.54 为 POST /mcp SSE 流式响应模式（按 Accept 协商，显式优先 text/event-stream 时分块返回带 id 的 event: message 帧与 : done，默认保持 JSON）。

## [0.8.54] - 2027-01-02

v0.8.54 = **POST /mcp SSE 流式响应模式**：按 `Accept` 协商响应模式，补齐 Streamable HTTP 的 SSE 响应分支。客户端显式优先 `text/event-stream`（如 `Accept: text/event-stream` 或 `text/event-stream, application/json;q=0.5`，或 `application/json;q=0, text/event-stream`）时，POST /mcp 返回 `200 text/event-stream; charset=utf-8`（chunked、`no-cache`、`X-Accel-Buffering: no`），每条 JSON-RPC 响应逐条 flush 为 `id: <n>` / `event: message` / `data: <json>` 帧，末尾 `: done` 结束；保留 `Mcp-Session-Id` / `MCP-Protocol-Version` 与 Bearer 鉴权；批量请求逐条成帧；默认与等权 `Accept: application/json, text/event-stream` 继续保持一次性 JSON（向后兼容现有客户端）；HTTP 层错误（400/404/413）与通知-only 请求（202）口径不变。**276 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5。

### 修复

- **POST /mcp 响应模式协商**（`mcp/McpHttpEndpoint.java`）：新增 `prefersPostSse(HttpExchange)`（解析 media type 与 q 值，仅 `sseQ > 0 && (jsonQ < 0 || sseQ > jsonQ)` 切 SSE）与 `sendPostSse`（逐帧写出并 flush，末尾 `: done`）；不改变 `handleRequest`、工具校验与错误码语义。
- **回归测试**（`mcp/McpHttpEndpointTest.java`）：新增 `postInitializeReturnsSseStreamWhenAcceptPrefersEventStream` 与 `postBatchSseStreamsSeparateFramesAndEqualAcceptKeepsJson`，覆盖单条/批量 SSE 帧、头部、`: done` 与等权 Accept 的 JSON 兼容。
- **保留的设计边界**：GET SSE 仍仅推送会话队列消息与心跳（无后台业务通知源）；POST 的 JSON-RPC 响应不复制到 GET SSE 队列，避免同一客户端重复消费；M-14 需 `ZHIPUAI_API_KEY`。

### 测试与构建发布校验（2027-01-02）

- 全量 **276 项测试（0 失败、0 错误、0 跳过，31 测试类）**；McpHttpEndpointTest 10 → 12。
- fat jar：40,624,285 B（md5 `847921fb59dd048b3a5716d618cbf291`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.54`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.54.zip.sha256`、`-jre.zip.sha256` 与包外 `word/74`；双包上传 GitHub Release `v0.8.54` 备份。

## [0.8.53] - 2027-01-02

v0.8.53 = **全项目体检后续修复**：修正 v0.8.52 体检发现的两处注释/帮助文本错位，并顺带修复 5 处边界缺陷。① `Main.java` 的 `watch` 用法补齐 `--max-failures N`、`status.unlisted` 默认深度更正为 3 层，`ProjectIndexer` 悬空 Javadoc 归位、`codegraph-skill.md` 默认层数同步；② `GraphStore.searchSymbolFts`/`likeSymbolHits` 命中来自符号名/限定名/签名而 Javadoc 不含查询词时不再返回 `null` 片段，改为按 Javadoc→签名→限定名→名称依次定位；③ `GraphStore.clearAll` 清库时保留 `meta.fts_layout`，避免下次打开图谱库重复全量重建 FTS；④ `McpHttpEndpoint` 在 `Last-Event-ID` 超前或非法时不再清空会话 SSE 队列（避免丢未消费的实时事件）；⑤ `Installer.isCodeGraphServerEntry` 对 node/python 等第三方脚本运行时不再仅凭参数含 codegraph 字样判自有；⑥ `Workspace.withExclude`/`withoutExclude` 在大小写不敏感文件系统上判等忽略大小写；⑦ `MiniJson` 的 Unicode 转义严格要求 4 位十六进制数字。**274 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5。

### 修复

- **帮助文本与注释对齐**（`Main.java`、`indexer/ProjectIndexer.java`、`skill/codegraph-skill.md`）：`watch` 两处用法补 `--max-failures N`；`workspace status` 用法默认 2 层→3 层；`jdtDispatchEdges` Javadoc 归位（此前挂在 `resolveExternalFqn` 上）；skill 两处默认层数同步。
- **FTS 片段与布局保留**（`graph/GraphStore.java`）：新增 `symbolSnippet` 按 Javadoc→signature→qualified_name→name 定位命中词，`searchSymbolFts` 与 `likeSymbolHits` 均改用它；`clearAll` 仅删非 `fts_layout` 的 meta 行。`SearchAndDocsTest.ftsSnippetFallsBackToNameAndClearAllKeepsFtsLayout` 覆盖。
- **SSE 超前 Last-Event-ID 保护**（`mcp/McpHttpEndpoint.java`）：`EventLog.latestId()` 判定客户端 id 是否属于已知历史，仅已知 id 才重放并清空队列；`McpHttpEndpointTest.getMcpSseKeepsQueuedEventsWhenLastEventIdIsUnknown` 覆盖。
- **uninstall 第三方运行时保护**（`install/Installer.java`）：`thirdPartyRuntime` 排除 node/npx/python/deno/bun/ruby/php/bash/sh/cmd/pwsh 等，仅凭 codegraph 字样不再判自有，仍认 codegraph jar 与 `.codegraph/graph.db` 标准布局；`InstallerTest.uninstallProtectsThirdPartyRuntimeWithCodegraphWordInArgs` 覆盖。
- **exclude 大小写判等与 JSON 转义严格化**（`graph/Workspace.java`、`util/MiniJson.java`）：`withExclude`/`withoutExclude` 改用 `sameRelPath`；`MiniJson` Unicode 转义分支校验 4 位十六进制。`WorkspaceTest.excludePatternsMatchCaseInsensitivelyOnWindows`、`MiniJsonTest.rejectsNonHexUnicodeEscapes` 覆盖。
- **保留的设计边界**：`POST /mcp` 保持一次性 JSON、GET SSE 无后台业务通知源（仅心跳与队列消息）；跨仓 FQN canonical 优先；M-14 需 `ZHIPUAI_API_KEY`。

### 测试与构建发布校验（2027-01-02）

- 全量 **274 项测试（0 失败、0 错误、0 跳过，31 测试类）**；新增 5 项测试。
- fat jar：40,623,155 B（md5 `0f48c16b41d77e96cb60c7b10e925c89`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.53`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.53.zip.sha256`、`-jre.zip.sha256` 与包外 `word/73`；双包上传 GitHub Release `v0.8.53` 备份。

## [0.8.52] - 2027-01-02

v0.8.52 = **剩余 17 项清单收口**：一次性处理 v0.8.51 清点的全部可修项（除外部 API Key 阻塞的 M-14）。① FTS5 索引不再依赖 unicode61 原样分词：`FtsText` 在索引/查询两端统一把汉字逐字、ASCII 驼峰与字母数字边界加空格，中文子串与驼峰子词由 FTS 直接命中（`meta.fts_layout` 标记，旧库打开自动重建；片段改由 symbols/documents 原文生成）；② 外部父类型在 classpath 缺依赖 jar（JDT 只给简单名）时用同文件显式 import 补全 FQN（如 `org.springframework.data.jpa.repository.JpaRepository`）；③ Lombok 仓库改由 JDT 完整接管：`JdtResolver` 生成临时镜像源码树，把 Lombok 合成成员以同行源码桩注入（行号不变），不再为 Lombok 仓库启用 Symbol Solver；④ `Workspace.read` 遇坏清单抛错：索引失败终止、`sync` 显式 `sync-failed`、`index-status` 暴露 `workspaceError` 且 `stale=true`，不再静默按全目录索引/伪装 up-to-date；`workspace init --force` 覆盖损坏清单时恢复可解析的旧 exclude；⑤ `workspace status` 默认 `unlisted` 扫描 2 层→3 层；`workspace remove` 新增 `--all` 显式删除多个同名条目；⑥ uninstall 归属识别放宽：保留 codegraph jar / `.codegraph/graph.db` / codegraph 启动路径等任一特征即判定自有，纯第三方同名仍受保护；⑦ MCP SSE 帧带递增 `id:`，`GET /mcp` 支持 `Last-Event-ID` 重放（每会话最近 256 条），并发上限可用 `codegraph.sse.maxStreams` / `CODEGRAPH_SSE_MAX_STREAMS` 配置；⑧ `watch --max-failures N` 连续确定性失败达到上限后自动停止并退出码 1；⑨ `Git.run` / install java 探测超时先结束全部后代进程再结束主进程，java 探测超时可用 `codegraph.javaProbeTimeoutMs` 调整。**269 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5（FTS 布局用 meta 标记，自动重建）。

### 修复

- **FTS5 中文/驼峰切分**（`graph/FtsText.java`、`graph/GraphStore.java`、`graph/Database.java`）：索引端对汉字逐字、驼峰与字母/数字边界加空格，查询端生成短语/前缀表达式；`symbols_fts`/`documents_fts` 在旧库打开或布局标记缺失时自动重建；片段改为从原文表取数并用既有 `excerpt` 生成，不出现切分空格。新增 `ftsIndexSegmentsChineseAndCamelCaseAndMigratesOldLayout` 覆盖直接 `MATCH`、中文/驼峰命中与旧布局迁移。
- **外部父类型 FQN 补全**（`indexer/ProjectIndexer.java`）：`resolveExternalFqn` 用同文件显式 import 将简单名补全为 FQN，JDT 父类型事实与非 JDT `TypeRef` 两侧均生效；`SearchAndDocsTest.externalParentsAreRecordedAndOverviewSummarizes` 断言 `org.springframework.data.jpa.repository.JpaRepository`。
- **Lombok 仓库 JDT 接管**（`indexer/LombokSupport.java`、`indexer/JdtResolver.java`、`indexer/ProjectIndexer.java`）：新增 `LombokSupport.injectSyntheticStubs`（解析→apply→按原类结束位置插入同行桩），JdtResolver 为 Lombok 仓库构建临时源码镜像并替换 sourcepath/classpath 源码根，使跨文件绑定也能看到合成成员；`JdtTypeBindingTest.lombokRepoIsTakenOverByJdtViaSyntheticStubs` 断言 `solver=skipped` 且 getter/setter 调用为 `EXACT/jdt`。
- **坏清单显式阻断与 exclude 恢复**（`graph/Workspace.java`、`Main.java`、`graph/FreshnessManager.java`、`install/Doctor.java`）：`Workspace.read` 坏清单抛 `IllegalArgumentException`；新增 `Workspace.recoverExcludes` 从损坏文本按括号配对+JSON/字符串字面量提取并校验旧 exclude；`FreshnessManager` 坏清单返回 `sync-failed`、status 带 `workspaceError` 且 `stale=true`、`isStale` 保守为 true；`workspace init --force` 输出 `excludesRecovered`；`workspace status` 默认扫描深度 2→3；`workspace remove --all`（`CommandSpec` 白名单同步）。测试 `corruptManifestThrowsAndBlocksIndexWithExplicitSyncFailure`、`corruptManifestIsReportedAndNotOverwritten` 扩展与 `statusDeepFindsNestedUnlistedRepos`/`addDeduplicatesLeafNamesAndRemoveRejectsAmbiguity` 更新。
- **uninstall 归属识别放宽**（`install/Installer.java`）：`isCodeGraphServerEntry` 新增 codegraph 参数/命令路径、`--db .../.codegraph/graph.db` 检测（仅纯 `.codegraph/graph.db` 约定，不误伤第三方 `codegraph.db`）；`InstallerTest.uninstallRecognizesEditedOwnEntryWithResidualMarkers` 覆盖手工改写条目与第三方保护。
- **SSE Last-Event-ID 与并发上限配置**（`mcp/McpHttpEndpoint.java`）：`sessionQueues` 改为带递增 id 的 `SseEvent`，新增每会话 `EventLog`（最近 256 条）；带 `Last-Event-ID` 重连时清空旧队列并重放缺失事件后继续实时流；上限字段 `maxSseStreams` 读系统属性/环境变量；`McpHttpEndpointTest` 新增 `getMcpSseReplaysEventsAfterLastEventId` 与 `getMcpSseMaxStreamsIsConfigurable`。
- **watch 连续失败上限**（`watch/Watcher.java`、`Main.java`、`cli/CommandSpec.java`）：`Watcher(db, interval, maxConsecutiveFailures)` 统计连续确定性失败，达到上限自动停止；`watch --max-failures N` 输出 `abortedByFailures`/`consecutiveFailures` 并返回退出码 1；`WatcherTest.runStopsAfterMaxConsecutiveFailures`。
- **子进程树清理与探测超时可配**（`util/Git.java`、`install/Installer.java`）：新增 `Git.killTree(Process)` 先 `descendants().destroyForcibly()` 再结束主进程，Git 超时/中断与 install java 版本探测均使用；Java 探测超时读 `codegraph.javaProbeTimeoutMs`（默认 5000 ms，最小 100 ms）。
- **保留的设计边界**：`POST /mcp` 保持一次性 JSON（Streamable HTTP 规范允许）；跨仓同名 FQN canonical 优先、单仓重复 FQN 最后写入；`memory --repo` 须已存在、`--content`/`--file` 二选一；install 配置/规则路径为目录 fail fast、`--db` 目录报错文案统一、默认命令 `java`；M-14 需 `ZHIPUAI_API_KEY` 仍阻塞。

### 测试与构建发布校验（2027-01-02）

- 全量 **269 项测试（0 失败、0 错误、0 跳过，31 测试类）**；新增/扩展：`SearchAndDocsTest` +2、`WorkspaceTest` +1、`InstallerTest` +1、`McpHttpEndpointTest` +2、`WatcherTest` +1、`JdtTypeBindingTest` 改写 1。
- fat jar：40,622,219 B（md5 `a86389a2811a1f5390989efdea3dc1ab`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.52`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.52.zip.sha256`、`-jre.zip.sha256` 与包外 `word/72`；双包上传 GitHub Release `v0.8.52` 备份。

## [0.8.51] - 2027-01-02

v0.8.51 = **workspace 深层 `src/` 布局仓库识别**：`Workspace.isRepoDir` 此前只认三种情况——直接构建标记（`pom.xml`/`build.gradle`/`build.gradle.kts`）、`src/main/java` 目录、或浅层 ≤2 层存在 `.java`。对于**无构建标记、源码又不在 `src/main/java` 标准层级**的简单项目（例如 `src/com/example/Foo.java`，`.java` 距仓库根 4 层），会被判为非仓库：`workspace init`/`status` 发现不到它（`status.unlisted` 漏报建议），`workspace add` 也会以「不像 Java 仓库」拒绝（需 `--force` 才可加入）。**263 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5。

### 修复

- **`Workspace.isRepoDir` 新增直接 `src/` 下任意深度 `.java` 判据**（`graph/Workspace.java`）：若 `dir` 的直接子目录 `src/` 存在且其下任意深度有 `.java` 文件（复用原排除规则 `SKIP_DIRS` 路径段过滤），判定为 Java 仓库；`src/` 必须是该目录自己的直接子目录，因此「仅包含子仓库（子目录自带 `src/main/java` 或构建标记）」的分组目录不会被误判。
- **公共辅助拆分**：`hasJavaUnder(root)`（递归查找 `.java`）与 `isJavaFileUnder(root, p)`（普通文件 + `.java` 后缀 + 排除 `SKIP_DIRS` 路径段），原有浅层 `Files.walk(dir, 2)` 检查复用同一判定函数；构建标记与 `src/main/java` 判据保持不变，`src/main/java` 项目仍走快速路径。
- **影响面**：`workspace init --deep/--depth` 发现、`workspace add` 目录合法性校验、`workspace status` 的 `unlisted` 建议与 `doctor` 的 workspace 检查均通过 `isRepoDir` 自动受益；不改清单格式与索引范围逻辑。

### 测试与构建发布校验（2027-01-02）

- 全量 **263 项测试（0 失败、0 错误、0 跳过，31 测试类）**；`WorkspaceTest` 21 → 22（新增 `isRepoDirRecognizesDeepSrcLayoutWithoutBuildMarkers`：`simple/src/com/example/Foo.java` 识别为仓库；仅含 `group/appb/src/main/java/...` 的分组目录不误判；`notes/readme.txt` 非仓库；端到端 `workspace init` 列入 `simple` 且不含 `group`；`workspace status` 的 unlisted 提示新加入的 `simple2`）。
- fat jar：40,605,745 B（md5 `9cfafd12adb08e83f81c86bc69b2ce0d`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.51`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.51.zip.sha256`、`-jre.zip.sha256` 与包外 `word/71`；双包上传 GitHub Release `v0.8.51` 备份。

## [0.8.50] - 2027-01-02

v0.8.50 = **`change --files` 被拒路径原因细化**：v0.8.37 起 `change --files` 遇到越界/非法路径不再静默丢弃，会列入 `rejectedFiles`，但那里只有原始字符串列表，消费方（尤其 MCP/HTTP 调用方与 `--markdown` 报告读者）无法区分「`..` 越界」「绝对路径在仓库外」「指向仓库根目录」「非法路径字符」等不同原因。本轮新增结构化原因明细，不改动既有 `rejectedFiles` 语义。**262 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5。

### 修复

- **`normalizeRelDetailed` 返回带原因结果**（`graph/ChangeContextService.java`）：`record RelCheck(String rel, String reason)`；`normalizeRel` 保持原签名并委托（既有 git diff 行解析与测试不变）。原因枚举：`path-traversal`（含 `..` 段）、`outside-repo`（绝对路径不在仓库目录内，或以 `/` 开头但无法归入仓库）、`repo-root`（归一化后为空——路径指向仓库根目录本身）、`invalid-path`（`Path.of` 抛异常，含非法字符）、`empty-input`（空/空白输入，`--files` 入口已拦截，仅内部调用可能命中）。
- **新增 `rejectedFileDetails` 输出字段**：与 `rejectedFiles` 同时出现（仅在存在被拒项时），数组顺序与 `rejectedFiles` 一致（同一原始输入去重保留首次），每项为 `{input, reason, detail}`；`detail` 由 `rejectedReasonDetail` 生成中文说明（`outside-repo` 附当前仓库路径）。原 `rejectedFiles` 字符串列表保持不变，兼容既有消费方。CLI `/ MCP stdio / MCP HTTP / REST` 共用服务层，自动透传新字段。
- **`--markdown` 同步**：`renderMarkdown` 在存在 `rejectedFileDetails` 时于摘要后输出「被拒文件（N）」小节，逐项列出 `input`、`reason` 与中文 `detail`；无被拒项时输出与此前完全一致。

### 测试与构建发布校验（2027-01-02）

- 全量 **262 项测试（0 失败、0 错误、0 跳过，31 测试类）**；`ChangeContextServiceTest` 13 → 14（新增 `rejectedFilesCarryReasonDetails`：同一 `--files` 输入覆盖 `../` 越界、仓库外绝对路径、仓库根目录、含 NUL 非法路径四类原因与中文 `detail` 非空，合法文件仍继续分析；全合法时 `rejectedFiles`/`rejectedFileDetails` 均不出现）。
- fat jar：40,605,238 B（md5 `65e9ae80c7f1b5041e91a1ab0bc06e9b`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.50`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.50.zip.sha256`、`-jre.zip.sha256` 与包外 `word/70`；双包上传 GitHub Release `v0.8.50` 备份。

## [0.8.49] - 2027-01-02

v0.8.49 = **install 推断参数校验补全**：v0.8.38 的指向性校验只覆盖「显式传参」——本轮补全三处推断/边界漏洞：① 省略 `--jar` 时的自动推断（fat jar code source → 候选构建路径）在全部候选都不存在时仍返回 `<cwd>/codegraph-mcp.jar` 占位路径并写入客户端配置，安装当时无任何报错、MCP 客户端启动必失败；② 显式 `--java` 的裸命令名（如 `java`）完全不校验就写入配置，命令不存在时客户端启动失败；③ 显式 `--db` 不存在的路径若其上级是普通文件（如把 db 指到 `some-file.txt/graph.db`），无法创建图谱库却照常写入安装。**261 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5。

### 修复

- **省略 `--jar` 自动推断 fail fast**（`install/Installer.java` 新增 `locateJar`/`isJarFile`，`resolveJar` 重构）：以 fat jar 运行（code source 为 `.jar` 普通文件）时采用自身；开发模式（code source 为 classes 目录）按序取第一个存在的候选 `JAVA-MCP/target/codegraph-mcp.jar`、`target/codegraph-mcp.jar`、`../target/codegraph-mcp.jar`；全部拿不到时抛中文错误并提示执行 `scripts/build.sh package` 或用 `--jar` 指定（附当前目录），不再返回不存在的占位路径。
- **裸命令名 `--java` 按 PATH 查找**（新增 `findOnPath`）：显式 `--java` 不含 `/`/`\` 且当前目录无同名普通文件时，遍历 PATH 查找（Windows 先原名再按 `PATHEXT`（缺省 `.EXE;.CMD;.BAT;.COM`）补扩展名；POSIX 要求 `Files.isExecutable`）；找不到报「--java 指定的命令在 PATH 中未找到」；找到时写回仍保留原裸命令名（保持可移植）。路径写法照旧只校验普通文件存在；单段相对路径若在当前目录存在文件也照旧通过。
- **`--db` 祖先目录校验**（`resolveDb`）：显式 `--db`（及默认 `<repo>/.codegraph/graph.db`）文件不存在仍允许（常规流程：install 早于首次 index，`dbExists=false` + hint），但向上找到的最近已存在祖先必须是目录，否则报「--db 的上级路径不是目录」；`--db` 已存在且非普通文件的报错（v0.8.38）不变。

### 构建与发布校验（2027-01-02）

- 全量 **261 项测试（0 失败、0 错误、0 跳过，31 测试类）**；`InstallerTest` 22 → 23（新增 `autoDetectedJarFailsFastWhenUnavailable`；`installRejectsPathLikeMissingJavaButAllowsBareCommand` 增加「不在 PATH 的裸命令报错且不写配置」「PATH 中存在的裸命令（Windows cmd / POSIX sh）照常写入」「坏祖先 `--db` 报错」断言）。
- fat jar：40,602,968 B（md5 `40e4e972c35078197aec0c811c669ef0`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.49`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.49.zip.sha256`、`-jre.zip.sha256` 与包外 `word/69`；双包上传 GitHub Release `v0.8.49` 备份。

## [0.8.48] - 2027-01-02

v0.8.48 = **新增重载调用改绑的增量同步修复**：延续增量图谱一致性体检（v0.8.43 修「新增符号漏建边」、v0.8.46 修「符号删除/改名漏记未解析」），本轮探针实测对称场景：`B.java` 起初只有 `foo(Object)` 与构造器 `B(Object)`，`A.java` 调用 `new B("x")`、`new B(new Object())` 与 `new B(new Object()).foo("x")`，这些调用都已成功解析到旧重载（`demo.B#foo(Object)`、`demo.B#<init>(Object)`，`unresolved_refs` 为 0）。随后只给 `B.java` 新增更具体的重载 `foo(String)` 与构造器 `B(String)` 并执行 `sync`：增量只重解析 B（`filesIndexed=1`），A 的调用边仍全部指向旧重载 `foo(Object)`／`B(Object)`；而全量重建后 `foo("x")` 改绑到 `B#foo(String)`（构造器同理改绑到 `B#<init>(String)`）——增量图谱与全量不一致。**260 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5。

### 修复

- **按同名方法调用边定向重解析**（`graph/GraphStore.edgeSourceFilesToMethodNames` + `indexer/ProjectIndexer`）：新增符号中 `kind == METHOD` 的 simple name 收集为 `addedMethodNames`，查 `edges` 中 `kind = 'CALLS'` 且 `dst_key LIKE '%#<方法名>(%'`（`ESCAPE '\'`，转义 `\`/`%`/`_`，每批 500 个模式 OR，SQLite LIKE 对 ASCII 大小写不敏感）的 `DISTINCT file_path`，把这些未变调用方文件追加进本轮定向重解析（复用统一的哈希/未解析/边写入与分发边第三遍）。覆盖任意 owner 的同名重载（含子类新增覆写/重载改变 `sub.foo(x)` 绑定）。
- **按构造器所属类型调用边定向重解析**（`graph/GraphStore.edgeSourceFilesToConstructorOwners` + `indexer/ProjectIndexer`）：新增符号中 `kind == CONSTRUCTOR` 取其 `parentKey`（类型 FQN）收集为 `addedCtorOwners`，查 `edges` 中 `kind = 'CALLS'` 且 `dst_key LIKE '%<owner>#<init>(%'`（前缀 `%` 兼容 workspace `<repo>::` 作用域隔离 key）的源文件并追加进定向重解析，覆盖新增构造器重载后 `new B(...)` 改绑。
- **保持精准增量开销**：未新增任何符号的纯方法体修改、仅新增调用已有方法（不新增方法/构造器符号）不触发额外重解析（既有 `filesIndexed == 1` 断言全部保持）；`addedMethodNames`/`addedCtorOwners` 仅来自「库中旧 key 集合里不存在的新符号」，与 v0.8.43/0.8.46 的增删双向逻辑共用同一个 `depRels` 集合（`TreeSet` 去重排序）。
- **已知边界**：方法按 simple name 匹配（不限于同一 owner），常见方法名（如 `get`/`set`）新增重载时可能多解析部分同名调用方文件（保守正确优先）；SQLite LIKE 对 ASCII 大小写不敏感，大小写不同的同名调用方文件也可能被多解析；新增重载使此前「未解析」调用应解析到旧重载的场景仍由 v0.8.43 的 `unresolved_refs` 路径覆盖。

### 构建与发布校验（2027-01-02）

- 全量 **260 项测试（0 失败、0 错误、0 跳过，31 测试类）**；`ProjectIndexerTest` 9 → 10（新增 `incrementalIndexReBindsResolvedCallsWhenOverloadAdded`：SQL 精确断言 `A#run() -> B#foo(String)`、`A#run() -> B#<init>(String)` 出现，`A#run() -> B#foo(Object)` 消失，`A#run() -> B#<init>(Object)` 保留，增量 `filesIndexed=2` 且与全量重建一致）。
- fat jar：40,601,320 B（md5 `998eb256aaab639d4bdbd2d402389d26`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.48`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.48.zip.sha256`、`-jre.zip.sha256` 与包外 `word/68`；双包上传 GitHub Release `v0.8.48` 备份。

## [0.8.47] - 2027-01-01

v0.8.47 = **uninstall 第三方同名配置归属保护**：探针实测发现一个「配置卸载越权删除」缺陷——用户 `.mcp.json` 中若已有其它工具的 `codegraph` 服务器（例如 `{"command":"node","args":["srv.js"]}`），`install` 遇到同名会正确报 `action=conflict, ok=false` 拒绝覆盖；但其冲突提示建议「先 `--uninstall` 再安装」，而执行 `install --uninstall` 时 `uninstall` 直接 `servers.remove("codegraph")`，**把不属于 codegraph-mcp 的第三方服务器配置删掉了**（非对象畸形值也一并删除）。**259 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5。

### 修复

- **卸载归属判定 `Installer.isCodeGraphServerEntry`**（`install/Installer.java`）：条目须为 JSON 对象且含 `args` 数组，满足以下任一自有形态才认定为 codegraph-mcp 的安装项：
  1. `args` 中 `-jar` 指向文件名以 `codegraph-mcp` 开头、以 `.jar` 结尾且参数含 `mcp`（覆盖标准 jar / 带版本 jar 名与路径分隔符差异）；
  2. `command` 文件名为 `start.cmd` 或 `start.sh` 且 `args` 含 `mcp`（`--launcher` 模式）；
  3. `args` 同时含 `-jar`、`mcp` 与 `--db`（覆盖用户 `--jar custom.jar` 自定义文件名时的标准启动参数形态）。
- **非归属条目保护性跳过**：`uninstall` 遇到非归属 `codegraph` 条目（第三方同名服务器、字符串/数组/数字等非对象值）且未加 `--force` 时，**不修改配置文件、不删除文件、不改规则围栏**，返回 `ok=false`、`conflict=true`、`skippedForeign=true`、`action="skipped-foreign"`、`rules.action="skipped"` 及明确中文提示（告知可用 `--force` 强制移除），CLI 按既有 `ok=false` 规则返回退出码 1；`--dry-run` 同样报告该跳过结果且不写盘。
- **`--force` 显式强制卸载**：用户明确加 `--force` 时允许移除无法自动识别的残留/损坏 `codegraph` 条目，`action` 标记为 `removed-forced-foreign`，其余 server 与顶层字段照常保留（若移除后只剩空 `mcpServers` 容器则与既有逻辑一致删除配置文件）。
- **自有条目卸载回归不变**：project/claude-code/cursor（`mcpServers`）与 vscode（`servers`）以及 `--launcher` 模式生成的自有条目均被归属判定识别，卸载行为与之前完全一致。
- **冲突提示修正**：`install` 冲突 `hint` 去掉「或先 --uninstall 再安装」的通用诱导，改为区分「codegraph-mcp 旧配置需替换可加 `--force` 覆盖」与「其它工具同名服务器建议换 `--client` 或手动另命名」。

### 构建与发布校验（2027-01-01）

- 全量 **259 项测试（0 失败、0 错误、0 跳过，31 测试类）**；`InstallerTest` 20 → 22（新增 `uninstallProtectsForeignCodegraphEntryUnlessForced` 与 `uninstallRecognizesAllOwnEntryFormsAndRemovesThem`）。
- fat jar：40,599,561 B（md5 `89f3e68d646172c9acf02ecc9e517211`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.47`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.47.zip.sha256`、`-jre.zip.sha256` 与包外 `word/67`；双包上传 GitHub Release `v0.8.47` 备份。

## [0.8.46] - 2027-01-01

v0.8.46 = **符号删除/改名后增量漏记未解析引用修复**：延续增量图谱一致性体检（v0.8.43 修了「新增符号漏建边」），本轮探针实测对称方向的缺陷：`B.java` 起初有 `foo()` 且 `A.java` 调用它（0 个未解析引用）；把 `B.java` 中的 `foo()` 改名为 `renamedFoo()` 后执行 `sync`（`A.java` 不动），旧调用边被 `pruneDanglingEdges` 删除，但增量库 `unresolved_refs` 仍为 **0**（A 没被重解析、不会补记未解析引用）；而全量重建后 `unresolved_refs` 为 **1（`callee_name=foo`）**。结果是增量图谱把「改坏了的调用」悄悄吞掉，导致 `graph.coverage.unresolvedRefs` 与 `index-status` 报告的未解析缺口被低估。**257 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5。

### 修复

- **定向依赖重解析扩展到「符号移除」方向**（`indexer/ProjectIndexer.java`，在 v0.8.43 块上扩展为增/删双向）：
  - 在删除文件之前快照库中符号（`symbolsBeforeRemoval`），收集被删除文件的符号库内 key（`removedFileDbKeys`）与合法标识符 simple name（`removedFileNames`）；
  - 对本轮变更文件比对旧/新 stripped key 集合，得到移除的符号 key（库内原始 key，含作用域前缀）与 simple name（`removedNames`）；
  - 三类依赖文件取并集（`TreeSet` 排序去重）追加重解析：① `addedNames` 命中的 `unresolved_refs` 文件（v0.8.43 已有）；② **入边 `dst_key` 命中 `removedDbKeys` 的源文件**（新增 `GraphStore.edgeSourceFilesToTargets`，分批 500 查 `SELECT DISTINCT file_path FROM edges`）——这些文件的旧边被剪后重解析能如实生成新边或 `unresolved_refs`；③ `removedNames` 命中的 `unresolved_refs` 文件（移除候选后消解 `AMBIGUOUS` 歧义等场景）。
  - 主循环守卫由 `!changed.isEmpty()` 放宽为 `!changed.isEmpty() || !removedFileRels.isEmpty()`，确保**纯文件删除**（无任何文件修改）时也会重解析调用方。
- **保留精准增量开销**：只有符号 key 真正消失/新增时才可能触发重解析；纯方法体修改（`removedNames`/`addedNames` 均为空）依旧只重解析本文件（回归断言 `filesIndexed == 1` 验证）。

### 测试调整与新增

- 既有测试写死的旧「删文件不重解析调用方」精确计数更新为新的正确行为：`ProjectIndexerTest` 删除被 `OrderService` 调用的 `Ids.java` 后 `fourth.filesIndexed()` 0 → **1**（仅定向重解析 1 个调用方），并新增增量与全量 `unresolvedRefs` 总数一致断言；`FreshnessManagerTest.deletedAndAddedFilesAreDetectedAndApplied` 同时新增 `NewUtil.java` 与删除 `Ids.java` 时 `filesIndexed` 1 → **2**（`filesUnchanged` 断言 8）。
- 新增 `ProjectIndexerTest.removedOrRenamedSymbolsReResolveUnchangedCallersLikeFullRebuild`（9 → 10）：验证纯方法体改动 `filesIndexed == 1` 不动调用方；改名后 `filesIndexed == 2`（B+A）、`callee_name=foo` 未解析数为 1、调用方 `keep()` 边仍在，且未解析总数与全量一致。全量 **257 项测试全绿（0 失败、0 错误、0 跳过，31 测试类）**。

### 构建与发布校验（2027-01-01）

- fat jar：40,598,313 B（md5 `bdd6864a286f74dc420029405c678af3`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.46`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.46.zip.sha256`、`-jre.zip.sha256` 与包外 `word/66`；复核 `sha256sum -c`、testzip、UTF-8、jar MD5 与 `mcp_probe.py` 全过，并上传 GitHub Release `v0.8.46` 备份。

## [0.8.45] - 2027-01-01

v0.8.45 = **touch 文件新鲜度永久 stale 修复**：本轮体检新鲜度/自动同步逻辑，探针实测确认「只改 mtime 不改内容」时新鲜度状态永久卡死：把已索引 Java 文件 mtime 往后拨 10 秒（`touch`、解压或复制覆盖同名文件均会出现），连续执行两次 `codegraph sync` 均返回 `synced=false, reason=changes-detected, filesIndexed=0, stale=true`，且 `index-status` 持续报 `stale=true`。根因：`FreshnessManager.pendingChanges()` 用轻量 `mtime + size` 判断修改，而 `ProjectIndexer` 遇到内容 SHA-256 与库中一致时直接跳过，既不更新 `files.mtime`；于是每次同步后磁盘 mtime 仍与 `files.mtime` 不一致，形成「永远待同步 → 每次空跑索引 → 仍 stale」的死循环（MCP 30 秒冷却自动同步、`watch` 轮询都会反复触发）。**256 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5。

### 修复

- **哈希未变分支同步 `files.mtime`**（`indexer/ProjectIndexer.java` + `graph/GraphStore.updateFileMtime(path, mtime)`）：增量扫描发现 `old.contentHash().equals(hash)` 但 `old.mtime() != mtime` 时执行 `UPDATE files SET mtime = ? WHERE path = ?`（不重写符号/边/哈希、不增加 `filesIndexed`），使轻量 mtime 比较与磁盘一致。与 v0.8.43 新增依赖文件重解析兼容（该路径构造 `Pending` 时本就取当前磁盘 mtime）。
- **`catchUp` 结果文案如实化**（`graph/FreshnessManager.java`）：跑完索引但 `filesIndexed==0 && filesRemoved==0`（轻量筛出的变化经哈希确认内容全未变）时，`reason` 由误导性的 `changes-detected` 改为 `up-to-date`（`synced=false` 保持「本轮未写入符号变更」语义，`watch` 不会误报同步事件）；真正同步了符号/文件删除时仍为 `changes-detected`。

### 构建与发布校验（2027-01-01）

- 全量 **256 项测试（0 失败、0 错误、0 跳过，31 测试类）**；新增 `FreshnessManagerTest.touchOnlyModificationSettlesToUpToDateAfterCatchUp`（6→7：mtime 前进 5 秒后 `isStale=true` → `catchUp(true)` 返回 `filesIndexed=0, synced=false, reason=up-to-date` 且 `isStale=false`、`pendingChanges` 清空、第二次 catchUp 走 `up-to-date` 快路径、`status().stale=false`）。
- fat jar：40,597,505 B（md5 `4f245ace09dda3fbad7adbbed682aef5`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.45`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.45.zip.sha256`、`-jre.zip.sha256` 与包外 `word/65`；双包同步上传 GitHub Release `v0.8.45` 备份（本地 `dist/` 仅保留当版双包）。

## [0.8.44] - 2027-01-01

v0.8.44 = **MCP Streamable HTTP `GET /mcp` SSE 支持**：此前 `mcp --http` 的 `GET /mcp` 固定返回 405，无法承载 Streamable HTTP 的服务端推送通道（`GET` SSE 是 MCP 2025-03-26 / 2025-06-18 Streamable HTTP 的可选服务端→客户端通道，部分客户端连接后会主动尝试打开）。本轮补齐 `GET /mcp` SSE 事件流，同时保持 `POST /mcp` 的 JSON 响应模式不变（规范允许服务端对 POST 返回 JSON 或对 GET 返回 405，二者可组合）。**255 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5。

### 新增与改进

- **`GET /mcp` SSE 事件流**（`mcp/McpHttpEndpoint.java` `handleGetSse`）：
  - **内容协商**：`Accept` 为空/含 `text/event-stream`/含 `*/*` 时返回 `200`，`Content-Type: text/event-stream; charset=utf-8`、`Cache-Control: no-cache, no-transform`、`Connection: keep-alive`、`X-Accel-Buffering: no`，采用 chunked 编码（`sendResponseHeaders(200, 0)`）持续写流；显式 `Accept: application/json`（不含 event-stream 或 `*/*`）返回 `405` + `Allow: POST, GET, DELETE, OPTIONS`。所有 `Allow`/`OPTIONS` 响应头同步纳入 `GET`。
  - **帧格式**：连接建立立即写 `: connected` SSE 注释并 flush；每 `sseKeepAliveMs`（默认 15000ms，测试可调至最小 50ms）写 `: keepalive` 注释；会话推送队列非空时输出标准 `event: message` + `data: <单行 JSON>` 帧（JSON 由 `Json.compact` 序列化并防御性去除裸 CR/LF），触发 `flush` 立即下发。不发送旧版 HTTP+SSE 的 `event: endpoint`（避免客户端误按旧传输协议解析）。
  - **会话绑定与生命周期**：携带 `Mcp-Session-Id` 时要求会话存在（不存在返回 `404`，响应回显 `Mcp-Session-Id`），流消费该会话的 `ArrayBlockingQueue`（容量 256）；`DELETE /mcp` 删除会话（或会话 TTL 过期淘汰）后 SSE 循环在 ≤500ms 内检测并关闭流。不带 `Mcp-Session-Id` 允许打开独立 SSE 监听流（接收心跳）。客户端断开（写异常）或服务端 `stop()` 均及时清理连接注册与底层输出流；并发 SSE 上限 `MAX_SSE_STREAMS = 64`（超出返回 `503`）。
  - **鉴权一致**：复用既有 `Authorization: Bearer <token>` 检查（无/错 token 返回 401 + `WWW-Authenticate`），CORS 原有 `Access-Control-Allow-Methods` 已含 GET。
- **线程池与资源**：HTTP 执行器由固定 8 线程改为缓存守护线程池（`Executors.newCachedThreadPool`），避免长驻 SSE 流占满固定池导致 `POST` 工具调用排队饥饿；会话队列与连接表在 initialize/DELETE/prune/stop 中同步维护。

### 测试与构建发布校验（2027-01-01）

- 全量 **255 项测试（0 失败、0 错误、0 跳过，31 测试类）**；`McpHttpEndpointTest` 5 → 7（原 GET 405 断言改为显式 `Accept: application/json` 场景；新增 `getMcpSseStreamHeartbeatMessageAndSessionDelete` 与 `getMcpSseAuthValidationAndStandaloneCleanup`，覆盖 200/SSE 头/初始注释/心跳/`event: message` 中文推送帧/SSE 期间 POST 正常/DELETE 后 EOF 自动关流/401/404/独立流断开后回收）。
- fat jar：40,596,806 B（md5 `9bacca630d209acd3b6262e2bc4e0651`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.44`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.44.zip.sha256`、`-jre.zip.sha256` 与包外 `word/64`；构建后复核 `sha256sum -c` 双包 OK、`testzip()` None、UTF-8 标志 OK、包内 jar MD5 一致、`mcp_probe.py` PROBE OK，并在打包后 JRE 运行时实测 `mcp --http` SSE 流。

## [0.8.43] - 2027-01-01

v0.8.43 = **增量同步跨文件新符号漏建边修复**：本轮体检图谱正确性而非参数层——探针实测确认增量 `index`/`sync` 在跨文件符号新增场景下产出与全量不一致的图谱：`B.java` 起初没有 `helper()`，`A.java` 调用 `new B().helper()`（记入未解析引用）；随后只给 `B.java` 加上 `public void helper()` 并执行 `sync`（`A.java` 哈希未变），`callers demo.B#helper()` 返回 **0**（增量库缺失 `A#run → B#helper` 调用边），全量重建后才出现 `demo.A#run()`。原因是增量只重解析哈希变化的文件，未变文件的调用边与未解析引用不重算。**253 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5。

### 修复

- **按新增符号定向重解析依赖未变文件**（`indexer/ProjectIndexer.java`）：初始哈希变更文件解析完成后（尚未覆盖写库），用库中旧符号 key 集合算出本次「新增」的符号 simple name 集合（新增方法/新重载/新类型/签名变更产生的新 key；仅合法 Java 标识符），经 `GraphStore.unresolvedFilePathsForNames` 查询 `unresolved_refs` 中 `callee_name` 命中这些名字的未变文件，把它们追加进本轮 `changed`/`parsed` 重解析（复用统一的哈希/未解析/边写入与结构分发第三遍）。
- **避免无谓全量/额外重解析**：纯方法体修改（符号 key 集合不变）、只新增调用已有方法的调用（如调用已存在的 `service.find`）不触发额外重解析；仅删除符号/文件的场景由既有 `pruneDanglingEdges` 剪除悬空边，也不扩大重解析范围（既有 `filesIndexed=1` 增量测试断言全部保持）。
- **`GraphStore.unresolvedFilePathsForNames`**（`graph/GraphStore.java`）：按 `callee_name IN (...)`（每批 500 参数）查 `SELECT DISTINCT file_path` 并按字典序返回，保证确定性。

### 构建与发布校验（2027-01-01）

- 全量 **253 项测试（0 失败、0 错误、0 跳过，31 测试类）**；新增 `ProjectIndexerTest.incrementalIndexReResolvesUnchangedCallersWhenSymbolsAdded`（8→9：B 新增方法与新重载后增量 callers 命中 A、未解析引用数与全量一致）；运行前将 PortableGit 的 `cmd` 目录加入 PATH。
- fat jar：40,593,509 B（md5 `aaa793f417d602487e59eefc8580a121`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.43`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.43.zip.sha256`、`-jre.zip.sha256` 与包外 `word/63`；构建后复核 `sha256sum -c` 双包 OK、`testzip()` None、中文条目 UTF-8 标志 OK、包内 jar MD5 一致、`mcp_probe.py` PROBE OK。

## [0.8.42] - 2027-01-01

v0.8.42 = **CLI 多余位置参数与子命令选项误用拦截**：继续「静默忽略」体检，本轮聚焦 CLI 参数层——`CommandSpec` 此前只校验选项白名单与数值范围，位置参数数量与跨子命令选项无人把关：`explore q1 q2` 只查 q1（q2 静默丢弃）、`coverage import a.xml b.xml` 只导入 a.xml、`memory add My Title` 标题只取 `My`（忘加引号的 Title 静默丢弃），最危险的是 `install /path/repo`（漏写 `--repo`）会把当前目录当作目标仓库静默安装配置；`memory list --content x`、`workspace remove liba --force`、`coverage show --test T`、`test-impact publish x.xml --depth 3` 等跨子命令参数也被接受后静默丢弃。**252 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **位置参数数量上限校验**（`cli/CommandSpec.java` `maxPositionals`）：无位置参数命令（`mcp`/`serve`/`change`/`sync`/`status`/`stats`/`install`/`doctor`/`bench`/`cycles`/`dead-code`/`hotspots`/`coupling`/`complexity`/`overview`/`report`/`watch`）出现任何位置参数即报错；`index`/`explore`/`callers`/`impact`/`affected-tests` 最多 1 个；带子动词的 `coverage`/`test-impact`/`memory`/`workspace` 按已知子动词限制个数（`install` 的位置参数错误额外提示「install 不接受位置参数，指定仓库目录请用 --repo <目录>」，其余附「含空格的值请用引号括起」提示与用法；退出码 2）。未知子动词仍由 Main 报原有「用法」错误，不改变原有错误路径。
- **子动词级选项/旗标白名单**（`validateSubcommandArguments`）：
  - `memory`：`add` 允许 `--content`/`--file`/`--symbols`；`list`/`show`/`search` 拒绝上述三项（`--repo`/`--db` 全子命令允许）。
  - `workspace`：`init` 允许 `--force`/`--deep`/`--depth`；`status` 允许 `--deep`/`--depth`；`add` 仅 `--force`；`list`/`remove`/`exclude`/`unexclude` 拒绝上述专用旗标（不再接受 `workspace remove --force` 这类无效参数）。
  - `coverage`：`import` 允许 `--test`/`--reset`；`show`/`status`/`clear` 拒绝二者。
  - `test-impact`：`select` 允许 `--coverage`/`--shadow`/`--depth`/`--limit`/`--max-tokens`/`--include-implementations`/`--no-implementations`/`--compact`；`publish` 仅允许 `--test`/`--reset`（`--depth`、`--coverage`、`--shadow` 等在 publish 下不再静默忽略）。

### 构建与发布校验（2027-01-01）

- 全量 **252 项测试（0 失败、0 错误、0 跳过，31 测试类）**；`CommandSpecTest` 15→17、`CliCoverageTest` 11→12（并修正两处既有用例把 `Args.parse` 的 `from` 写成 0 导致命令名被当作位置参数的问题）；运行前将 PortableGit 的 `cmd` 目录加入 PATH。
- fat jar：40,591,721 B（md5 `deaedefdeca444c972425c682deaa217`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.42`。
- 发布包 sha256 与精确大小见 `dist/codegraph-mcp-0.8.42.zip.sha256`、`-jre.zip.sha256` 与包外 `word/62`；构建后复核 `sha256sum -c` 双包 OK、`testzip()` None、中文条目 UTF-8 标志 OK、包内 jar MD5 一致、`mcp_probe.py` PROBE OK；`Start/clean_dist.sh` 收尾自动清理旧版双包。

## [0.8.41] - 2027-01-01

v0.8.41 = **workspace 路径大小写不敏感匹配**：继续「静默降级/隐性二义」体检，本轮聚焦 Windows（大小写不敏感文件系统）上的 workspace 清单路径匹配——`withRepo`/`withoutRepo`/add 的判重与重叠校验全部按规范化字符串**精确比较**，`workspace add Shop` 之后 `add shop` 会绕过 `exists` 判重与嵌套重叠校验，把**同一物理仓库**写入清单两条目（索引时产生 `<Shop>::` 与 `<shop>::` 两套 FQN 命名空间、文件重复索引）；`workspace remove shop` 也匹配不到 `Shop` 条目。**249 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **新增 `Workspace.isCaseInsensitiveFs` / `sameRelPath` / `overlapsRel` / `sameRepoName`**（`graph/Workspace.java`）：路径/展示名等价与重叠判定统一入口——字符串相等；在 os.name 探测为 Windows 的大小写不敏感文件系统上再按忽略大小写比较；Linux/macOS/WSL 等大小写敏感文件系统保持字符串精确比较（`Shop`/`shop` 仍是两个目录）。
- **`withRepo` 判重忽略大小写**：Windows 上 `add Shop` 后 `add shop` 判重为已存在，不再写入第二个条目。
- **`withoutRepo` 匹配忽略大小写**：`remove shop` / `remove SHOP` 可匹配 `Shop` 条目（v0.8.37 的多匹配歧义保护不变，匹配到多个仍报错要求改用路径）。
- **`Main.workspace add` 判重与嵌套重叠校验忽略大小写**：`existed` 检查与 `rel/p` 嵌套前缀判断改用 `sameRelPath`/`overlapsRel`（`Group/liba` 与 `group/liba` 不再漏判嵌套重叠）。

### 构建与发布校验（2027-01-01）

- 全量 **249 项测试（0 失败、0 错误、0 跳过，31 测试类）**；`WorkspaceTest` 19→21（Windows 大小写不敏感用例 + 精确字符串语义用例，后者在所有平台实跑）。
- fat jar：40,589,519 B（md5 `cde20d9629f37626fa695470eabf14d8`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.41`。
- 发布包 sha256 见 `dist/codegraph-mcp-0.8.41.zip.sha256` 与 `-jre.zip.sha256`（构建后复核：`sha256sum -c` 双包 OK、`testzip()` None、中文条目 UTF-8 标志 OK、包内 jar MD5 一致、`mcp_probe.py` PROBE OK）。
- 本次发布为 `Start/clean_dist.sh`（工作区私有）挂入 release/runtime 收尾后的首次实跑：发布结束后 dist/ 自动只保留 0.8.41 双包。
- 推送恢复前手动复跑 `release.sh 0.8.41` 与 `runtime.sh 0.8.41` 验证（2027-01-01 20:24~20:25）：重新生成双包并复核全过（`sha256sum -c` 双包 OK、`testzip()` None、中文条目 UTF-8 标志 OK、包内 jar MD5 与磁盘一致 `cde20d96…14d8`、包内 `CHANGELOG` 含 0.8.41、`mcp_probe.py` PROBE OK、包内运行时 `version` 输出 `codegraph-mcp 0.8.41`、启动 326 ms）；重打因 zip 时间戳使体积各 +24 B（38,592,775 B / 75,121,879 B），具体 sha256 以 `dist/codegraph-mcp-0.8.41*.zip.sha256` 为准；`clean_dist.sh` 两次均输出「无历史发布包需要清理（保留 codegraph-mcp-0.8.41*）」。

## [0.8.40] - 2027-01-01

v0.8.40 = **watch 失败事件显式化与图谱库文案统一**：继续「显式化」体检，本轮聚焦 watch 后台循环与 `--db` 存在性文案——`Watcher.run` 只在 `synced=true` 时回调监听器，仓库被删除/同步失败/轮询异常时**完全静默**，`watch` 输出看起来像挂死；查询命令、`bench`、`doctor`、`mcp --http` 对 `--db` 指向目录等非普通文件统一误报「图谱库不存在」；`install --ci` 的工作流路径已存在但是目录时按 `created` 写入并在写文件阶段抛 IOException。**247 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **`watch` 确定性失败不再静默**（`watch/Watcher.java`）：`run` 循环对 `repo-missing` / `sync-failed*` / `poll-failed*` 每轮回调失败事件（事件仍带 `synced=false` 与 `reason`），`up-to-date` / `no-index` 保持静默；输出契约新增失败事件（连续失败会在每个 `--interval` 输出一条）。
- **`--db` 目录报错文案统一「不存在或不是普通文件」**（`cli/CliSupport.requireDbExists`、`bench/Bench.run`、`install/Doctor`、`Main` mcp）：`--db` 指向目录等非普通文件时不再误报「图谱库不存在」（行为不变，仍是参数错误/error 检查项）。
- **`install --ci` 目录型冲突路径 fail fast**（`install/Installer.java`）：`.github/workflows/codegraph.yml` 已存在但是目录时抛「CI 工作流路径已是目录，无法写入: …」，不再按 `created` 写入并在写文件阶段抛 IOException。

### 构建与发布校验（2027-01-01）

- 全量 **247 项测试（0 失败、0 错误、0 跳过，31 测试类）**；运行前将 PortableGit 的 `cmd` 目录加入 PATH。
- fat jar：40,588,583 B（md5 `af69cffba452b1e281d9146ca840a08a`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.40`。
- 发布包 sha256 与条目数见 `dist/codegraph-mcp-0.8.40.zip.sha256` 与 `-jre.zip.sha256`（构建后复核：`sha256sum -c` 双包 OK、`testzip()` None、中文条目 UTF-8 标志 OK、包内 jar MD5 一致、`mcp_probe.py` PROBE OK）。

## [0.8.39] - 2027-01-01

v0.8.39 = **memory 输入边界与目录型配置路径校验**：继续「显式化」体检，本轮聚焦 memory 命令的输入边界与 install 的目录型冲突路径——`memory` 子命令完全不校验 `--repo`：`add` 对打错的路径静默创建目录树写入 ADR（typo 路径产生孤儿文件），`search` 对不存在目录抛裸 `NoSuchFileException`（英文堆栈）、`list` 静默返回空；`memory add --content X --file Y` 同时给出时非空白 `--content` 静默忽略 `--file`；`install` 的客户端配置/规则文件路径已存在但是目录时到写入阶段才抛 IOException。**245 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **`memory` 各子命令校验 `--repo` 必须是已存在的目录**（`Main.java` `memory`）：目录不存在时统一抛「仓库目录不存在: …（memory 读写仓库内 .codegraph/adr；请传已存在的仓库目录）」；`add` 不再静默创建目录树，`list/show/search` 不再对打错路径返回空或抛英文异常。
- **`memory add` 的 `--content` 与 `--file` 二选一**（`Main.java`）：同时给出时抛「参数 --content 与 --file 只能二选一（ADR 正文来源唯一）」，不再静默忽略其一。
- **`install` 目录型冲突路径 fail fast**（`install/Installer.java`）：客户端配置路径（`.mcp.json`/`.cursor/mcp.json`/`.vscode/mcp.json`）与规则文件目标（`AGENTS.md`/`CLAUDE.md`/`--rules-file`）已存在但是目录时，分别抛「客户端配置路径已是目录，无法写入: …」/「规则文件路径已是目录，无法写入: …」，不再到写入阶段才失败。

### 构建与发布校验（2027-01-01）

- 全量 **245 项测试（0 失败、0 错误、0 跳过，31 测试类）**；运行前将 PortableGit 的 `cmd` 目录加入 PATH。
- fat jar：40,588,037 B（md5 `d2e626236cbd40acda9a467c4d11a602`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.39`。
- 发布包 sha256 与条目数见 `dist/codegraph-mcp-0.8.39.zip.sha256` 与 `-jre.zip.sha256`（构建后复核：`sha256sum -c` 双包 OK、`testzip()` None、中文条目 UTF-8 标志 OK、包内 jar MD5 一致、`mcp_probe.py` PROBE OK）。

## [0.8.38] - 2027-01-01

v0.8.38 = **install 指向性校验与文件报错文案显式化**：继续体检「静默降级」路径，本轮聚焦 install 写配置前的指向性校验——`install` 的 `--jar`/`--java`/`--db` 显式值会原样写进客户端配置（`.mcp.json`/`.cursor/mcp.json`/`.vscode/mcp.json`）的 `java -jar` 命令，指向不存在的文件或目录时 MCP client 启动必失败，但 install 仍输出 `ok=true`；`doctor` 只检查自身 code source 的 jar，不会发现配置里写死的坏路径。**243 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **显式 `--jar` 指向不存在/非 .jar 文件时报错**（`install/Installer.java` `resolveJar`）：显式 `--jar` 会写进客户端配置的 `java -jar` 命令，现校验必须是存在的普通 `.jar` 文件，否则抛「--jar 指定的文件不存在或不是普通文件: …（install 会把它写进客户端配置的 java -jar 命令；请传 fat jar 的实际路径，或省略 --jar 自动推断）」或「--jar 需要指向 .jar 文件（客户端以 java -jar 启动），实际为: …」；省略 `--jar` 的自动推断不校验（开发模式仍由 `doctor` 给 warn），`--dry-run` 同样先校验（fail fast）。
- **显式 `--java` 为路径写法但文件不存在时报错**（`resolveJava`）：值含 `/` 或 `\`（绝对/相对路径）但对应文件不存在时抛「--java 指定的可执行文件不存在或不是普通文件: …（请传 java 可执行文件的实际路径；裸命令名如 java 将按 PATH 查找，不校验）」；裸命令名（`java`）保留 PATH 查找语义不校验，`--launcher` 模式不受影响。
- **显式 `--db` 指向目录等非普通文件时报错**（`resolveDb`）：已存在但不是普通文件（如目录）时抛「--db 需要指向图谱库文件（SQLite graph.db），实际为目录或特殊文件: …」；不存在仍允许（`dbExists=false` + hint 提示先执行 `codegraph index`）。
- **文件报错文案显式化**（`coverage/CoverageLoader.java`、`bench/Bench.java`、`Main.java` memory）：`coverage import`/`test-impact publish` 对存在但是目录的路径、`bench --tasks`、`memory add --file` 的报错文案统一为「不存在或不是普通文件」，不再把目录误报成「不存在」。

### 构建与发布校验（2027-01-01）

- 全量 **243 项测试（0 失败、0 错误、0 跳过，31 测试类）**；运行前将 PortableGit 的 `cmd` 目录加入 PATH，git 相关用例实跑。
- fat jar：40,587,453 B（md5 `f66b6398f202fd4036bd990884ef2f20`），`codegraph-mcp.jar version` → `codegraph-mcp 0.8.38`。
- `dist/codegraph-mcp-0.8.38.zip`：38,584,899 B，sha256 `0856add5073fbb600eece81522a099b0ac3af98542c781f1621fb00ce6fc642d`（20 条目）；`dist/codegraph-mcp-0.8.38-jre.zip`：75,114,003 B，sha256 `84b8560a2a23cf5699e5ec958c4da04decb60cca6f56a619d5d2e85556971db4`（260 条目，jlink runtime 52,921,605 B / 240 文件，包内启动 426 ms）。
- 校验：`sha256sum -c` 双包 OK；`testzip()` None；中文条目 UTF-8 标志 OK；包内 jar MD5 与磁盘一致；CHANGELOG/skill 含 0.8.38；`mcp_probe.py` PROBE OK。
- 注：本轮 JRE 包由 `scripts/runtime.sh` 现场重新 jlink 生成（含完整 runtime 240 文件，条目数较此前复用既有 runtime 的 219 多），runtime 体积 52,921,605 B 与上版一致。

## [0.8.37] - 2027-01-01

v0.8.37 = **workspace 清单健壮性与 change 越界路径显式化**：v0.8.36 把三端显式空值口径补齐后，继续体检参数校验中的「静默降级」路径，发现多仓清单与 change-context 仍有四处会把用户的输入/配置无声丢掉：`workspace add` 在 `.codegraph/workspace.json` 存在但无法解析（非法 JSON / 缺 `repos` 数组）时用 `Workspace.read(root).orElse(new Manifest(List.of()))` 以空清单**覆盖写回**——原有仓库列表与 exclude 全部丢失，`list/remove/exclude/unexclude` 报「未找到清单」、`status` 伪装成未配置、`init --force` 丢掉旧 exclude、`doctor` 完全不提示；`workspace add group/liba` 与 `add other/liba` 都把展示名记为 `liba`（`discover` 会退化用相对路径，`withRepo` 不会），随后 `workspace remove liba` 一次删掉两个仓库；`workspace exclude "[abc"` 等非法 glob 被静默写入清单且永远匹配不到任何文件，`workspace add /abs/...` 的绝对路径检查写在 `normPath` 之后（前导 `/` 被剥掉，POSIX 绝对路径当成相对路径）；`change --files ../outside.java` 等越界/非法路径被 `normalizeRel` 返回 null 后直接 `continue`，输出与「确实没有改动」完全一致。**239 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **损坏的 workspace 清单不再被静默覆盖或忽略**（`graph/Workspace.java` 新增 `manifestExists`；`Main.java` 新增 `readManifestOrFail`/`requireManifestOrEmpty`；`install/Doctor.java`）：
  - `workspace add`：清单文件存在但无法解析时抛「workspace 清单格式非法，无法解析: …；请修复该文件或重新执行 codegraph workspace init」，不再覆盖写回；清单不存在时仍允许从空清单开始。
  - `workspace list/remove/exclude/unexclude`（`requireManifest`）区分「不存在」与「存在但格式非法」，后者不再报「未找到 workspace.json」。
  - `workspace init`：无 `--force` 时遇到非法清单报错且不修改文件并提示 `--force`；`--force` 仍为显式覆盖重建。
  - `workspace status`：清单存在但解析失败时输出 `manifestError` 与对应 `hint`（不再提示「未找到清单」），且不给出误导性的 `unlisted` 列表。
  - `doctor`：新增 `workspace` 警告项「发现 .codegraph/workspace.json 但无法解析（需为合法 JSON 且包含 repos 数组）；索引会忽略仓库范围与 exclude」。
- **同名叶目录仓库去重与 remove 歧义保护**（`graph/Workspace.java` `withRepo`、`Main.java` `workspace remove`）：`withRepo` 在叶目录名已被其它路径占用时改用相对路径作展示名（与 `discover` 一致，`other/liba` 不再与 `group/liba` 同名）；`workspace remove` 匹配到多个仓库时（旧清单里已有同名条目）报错并列出候选路径，要求改用 `remove <path>`，不再一次删掉多个。
- **exclude/unexclude/add 的路径与 glob 校验**（`graph/Workspace.java` `validateExcludePattern`/`withExclude`、`Main.java`）：`exclude` 校验模式可被 JDK glob 编译（模式本身与 `模式/**`）且不含 `..` 路径段，非法模式抛「排除模式不是合法 glob: …」或「排除模式不能包含 .. 路径段」，不再写入清单；`workspace add/exclude/unexclude` 在 `normPath` 之前拦截绝对路径（POSIX 前导 `/`、`\`、Windows 盘符），不再被剥掉前导 `/` 后当成相对路径。
- **change-context 越界/非法路径显式列出**（`graph/ChangeContextService.java`）：`--files` 模式下 `normalizeRel` 返回 null 的输入不再静默丢弃，而是按原始写法去重后输出 `rejectedFiles`（例如 `["../outside/A.java", "/abs/outside/B.java"]`）；非 `.java` 路径仍列在 `ignoredFiles`，全部合法时不出现 `rejectedFiles`。CLI `change --files`、MCP `change-context`、REST `/api/change-context?files=` 三端共用。

### 测试

- 新增 `WorkspaceTest.corruptManifestIsReportedAndNotOverwritten`（16→17）：非法清单下 `add/list/remove/exclude` 与 `init` 均报「格式非法」且文件字节不变；`status` 输出 `manifestError` 且 hint 不含「未找到」；`init --force` 覆盖重建后清单可解析。
- 新增 `WorkspaceTest.excludeRejectsInvalidGlobsAndAbsolutePatterns`（17→18）：`[abc`、`{a,b`、`../outside/**`、`/abs/legacy` 均被拒绝且清单未改动；合法 `liba/**` 仍可写入；`add /abs/liba` 与 `add C:/abs/liba` 报「需要相对 workspace 根的仓库路径」。
- 新增 `WorkspaceTest.addDeduplicatesLeafNamesAndRemoveRejectsAmbiguity`（18→19）：`add group/liba` + `add other/liba` 得到 `liba` 与 `other/liba` 两个不同展示名；`remove other/liba` 只删第二个；旧清单两个同名条目下 `remove liba` 报错要求改用路径，`remove other/liba` 正常删除。
- 新增 `ChangeContextServiceTest.outOfRepoFilesAreReportedAsRejected`（12→13）：`../outside/A.java`、`/abs/outside/B.java` 进入 `rejectedFiles`，`README.md` 进入 `ignoredFiles`，合法路径仍分析且无 `error`；全合法时不出现 `rejectedFiles`。
- 新增 `DoctorTest.corruptWorkspaceManifestIsReportedAsWarning`（8→9）：非法清单时 `workspace` 检查项为 `warn` 且消息含「无法解析」。
- 全量 **239 项，0 失败、0 错误、0 跳过**；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.37。

### 构建与发布校验

- `mvn test`：**239 项全绿**（0 失败、0 错误、0 跳过，31 个测试类）；`mvn -DskipTests package`：jar 40,586,888 B（md5 `f15e0ce60d826eb4f2521f6b75f034b0`，`version` 输出 `codegraph-mcp 0.8.37`）。
- 标准包 `dist/codegraph-mcp-0.8.37.zip`：38,581,556 B，sha256 `e564ef53974925703fcf6d1dd2be4e9fd27d1ced6f3ba1bb9cec5bcdb5aaa3d2`（20 条目，`testzip()` None，中文文件名 UTF-8 标志 OK，包内 jar MD5 与磁盘一致）。
- 运行时包 `dist/codegraph-mcp-0.8.37-jre.zip`：75,100,152 B，sha256 `3c3682829fd4e5149d2115b2b46981579f094448c493be7d9e82af37680bc77e`（219 条目，含 jlink runtime 52,921,605 B / 206 文件，启动 190 ms，包内 jar MD5 一致）。
- `sha256sum -c` 两包均 OK；`scripts/mcp_probe.py` **PROBE OK**（0.8.37，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露

- `Workspace.read` 仍对无法解析的清单返回 empty：索引（`ProjectIndexer`）与新鲜度（`FreshnessManager`）扫描路径沿用「无清单」处理（一份坏清单不会阻断整个索引），本轮只在 `workspace` 子命令与 `doctor` 显式暴露；`workspace init --force` 遇到损坏清单时仍按显式覆盖重建，旧 exclude 无法保留。
- `change-context` 的 `rejectedFiles` 保留用户输入的原始写法（不做归一化），且不细分原因（`..` 段 / 仓库外绝对路径 / 非法路径统一列出）；仅 `--files` 模式（及三端等价入口）会出现。
- `workspace remove` 的语义收紧：旧清单中同名仓库匹配到多个时现在报错要求改用路径，此前是一次删掉所有同名条目。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓冲突类型按 FQN 引用时 canonical 优先；单仓重复 FQN 最后写入为准；Lombok 仓库保留 Solver；UTF-16 等非 UTF-8/GBK 编码不支持；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.36] - 2027-01-01

v0.8.36 = **MCP 空白参数与 cycles kind 校验统一**：v0.8.21~v0.8.31 已把 CLI/HTTP 的显式空值口径补齐，但 MCP 工具（stdio 与 Streamable HTTP 两端）仍有三类空白参数被 `ToolArgs.stringValue`/`stringList` 当成缺省而静默改变语义：`affected-tests.coverage` 传空白串后变成 `""`，而 `CoverageLoader.load("")` 的语义是「读取库内已导入覆盖率（`@stored`）」；`change-context.base`/`head` 传空白串被当成缺省，静默退回 git 工作区/HEAD 模式；`change-context.files` 传 `[]` 或仅空白项被清洗成空列表，`ChangeContextService` 视同未传而退回 git 工作区模式。另外 CLI `cycles --kind=` 不在非空选项白名单里，落到 `AnalysisService.cycles("")` 报出「--kind 仅支持...，实际为: 」空值文案；HTTP `/api/analysis/cycles?kind=` 也沿用 CLI 的 `--kind` 措辞。**234 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **MCP `affected-tests` 空白 `coverage`**（`mcp/McpServerRunner.java`、`mcp/McpHttpEndpoint.java`）：`ToolArgs` 新增 `nonBlankOrNull(key, hint)`——键缺省返回 null、显式空白抛「参数 coverage 不能为空（不传=纯静态；可传 @stored 或报告路径/目录）」，与 CLI `--coverage=`、REST `/api/test-impact?coverage=` 空值报错口径一致（此前空白串静默按 `@stored` 使用库内覆盖率）。
- **MCP `change-context` 空白 `base`/`head`**（同上两处）：`ToolArgs` 新增 `nonBlankOr(key, def)`，显式空白抛「参数 base/head 不能为空」，不再静默退回 git 工作区/HEAD 模式（与 CLI `--base=/--head=`、REST `?base=/?head=` 一致）。
- **MCP `change-context` 空 `files`**（同上两处）：`ToolArgs` 新增 `nonEmptyListWhenPresent(key)`，`files: []`、`files: [""]`、`files: [" "]` 抛「参数 files 不能为空或仅包含空白项（字符串数组或逗号分隔路径）」，不再静默退回 git 工作区模式（与 CLI `--files ,`、REST `?files=`/`?files=,` 一致）；`files` 缺省仍返回空列表；混合空项与有效路径时丢弃空项（与 `--files ,A.java` 一致）。
- **CLI `cycles --kind=` 空值**（`cli/CommandSpec.java`）：`NON_BLANK_OPTIONS` 补 `kind`，显式空值报「参数 --kind 不能为空」。
- **`AnalysisService.cycles` 空白/非法 kind 文案**（`analysis/AnalysisService.java`）：空白 kind 报「参数 kind 不能为空（仅支持 calls | types | all）」；非空非法值文案由 `--kind 仅支持...` 改为三端通用的「参数 kind 仅支持 calls | types | all，实际为: 」；kind 统一 `trim().toLowerCase()`（`" TYPES "` 也可用）。

### 测试

- 新增 `ToolArgsTest.blankOptionalArgumentsAreRejectedOnlyWhenPresent`（3→4）：`nonBlankOr`/`nonBlankOrNull`/`nonEmptyListWhenPresent` 的缺省、正常值与显式空白/空数组/仅空白项行为。
- 新增 `McpHttpEndpointTest.blankToolArgumentsAreRejectedInsteadOfFallingBackToDefaults`（4→5）：MCP HTTP `tools/call` 覆盖 `coverage:"  "`、`base:"  "`、`head:""`、`files:[]`、`files:["","  "]` 均 `isError=true` 且带参数名；省略 coverage 与合法 files 仍成功。
- `McpServerStdioTest.servesToolsAndSkillResourceOverStdio` 增补断言：stdio 端 `affected-tests` 空白 coverage、`change-context` 空白 base/空 head/空 files 均工具级错误并带参数名。
- 新增 `HttpServerRunnerTest.cyclesBlankAndInvalidKindUseNeutralMessages`（13→14）：`/api/analysis/cycles?kind=` 400「参数 kind 不能为空」、`?kind=bogus` 400 且不含 `--kind`、`calls/types/all/CALLS` 正常。
- 新增 `AnalysisServiceTest.cyclesBlankKindIsRejectedWithNeutralMessage`（2→3）：空白 kind 报「参数 kind 不能为空」、非法值不含 `--kind`、缺省 calls、`" TYPES "` 归一为 types。
- 新增 `CommandSpecTest.blankCyclesKindIsRejected`（14→15）：`cycles --kind=`/`--kind "  "`/重复 `--kind` 空值均报「--kind ... 不能为空」，合法/非空非法值不被 CommandSpec 拦截。
- 全量 **234 项，0 失败、0 跳过**；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.36。

### 构建与发布校验

- `mvn test`：**234 项全绿**（0 失败、0 错误、0 跳过）；`mvn -DskipTests package`：jar 40,584,588 B（md5 `3f7fbb66a12e3fe56095ad39f795b913`，`version` 输出 `codegraph-mcp 0.8.36`）。
- 标准包 `dist/codegraph-mcp-0.8.36.zip`：38,574,739 B，sha256 `50ee8a8bb11445e79bb0094419c7cebf57f8c915b85fd12352ce2faf2ff68fe3`（20 条目，`testzip()` None，中文文件名 UTF-8 标志 OK，包内 jar MD5 与磁盘一致）。
- 运行时包 `dist/codegraph-mcp-0.8.36-jre.zip`：75,093,335 B，sha256 `3121f836ecdb034e7e002466690fb1b241a6fbecbea437edaec32964c68d0751`（219 条目，含 jlink runtime 52,921,605 B / 206 文件，启动 169 ms，包内 jar MD5 一致）。
- `sha256sum -c` 两包均 OK；`scripts/mcp_probe.py` **PROBE OK**（0.8.36，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。
- 打包说明：先更新 skill 等包内文档，再 `-q package -DskipTests` 重建 fat jar 并复核 `version=0.8.36`，随后 `scripts/release.sh 0.8.36` 与 Python 复用既有 `JAVA-MCP/target/runtime`（同 JDK 21.0.13.1+2、同 17 模块集，52,921,605 B / 206 文件）组装 JRE 包。

### 披露

- MCP 参数显式空白现在只在**本版本新增校验的可选字符串/列表参数**（`coverage`、`base`、`head`、`files`）报错；`explore.mode/detail` 与 `change-context.format` 等枚举参数原本就由工具 inputSchema 枚举校验拦截空白（HTTP 端 `validateArgValue`，stdio 端 SDK 校验），未改其行为。
- `cycles` 的非法非空 `kind` 错误文案由 `--kind 仅支持...` 改为「参数 kind 仅支持...」，属于提示文案统一（CLI 与 HTTP 共用同一消息），行为不变。
- `affected-tests` 的 MCP `coverage` 仍只接受字符串；数字/布尔/数组在 HTTP 端由 schema 校验拒绝、stdio 端由 SDK 校验拒绝；逗号分隔多路径（`a.xml,b.xml`）语义不变，空白项仍被忽略，仅当整体为空时报错。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓冲突类型按 FQN 引用时 canonical 优先；单仓重复 FQN 最后写入为准；Lombok 仓库保留 Solver；UTF-16 等非 UTF-8/GBK 编码不支持；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.35] - 2027-01-01

v0.8.35 = **编码兼容补齐与索引 git 调用修复**：v0.8.33/v0.8.34 已统一源码、构建文件、安装/自检配置的 UTF-8→GBK 回退与 BOM 剥离，但仍有几处读取固定按 UTF-8：`SolverContext.readPackage` 用 `BufferedReader(UTF_8)` 读 package 声明（GBK 源码中文注释即抛 `MalformedInputException` 被吞成空串，源码根退化为包目录）、`Workspace.read` 读 `.codegraph/workspace.json`（GBK/BOM 清单解析失败被静默当成「无清单」，仓库范围与 exclude 失效）、`Bench.loadTasks` 读任务文件、`JaCoCoXml.parse` 读覆盖率 XML；`Git.runCommand` 固定 UTF-8 解码输出，中文 Windows 下 git 本地化报错变替换符；另 `ProjectIndexer.writeGitMeta` 的 git 调用先 `readAllBytes` 再 `waitFor`（v0.8.10 已在 `Git` 修过同一问题），git 挂起时索引被卡死、3 秒超时形同虚设。**229 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **源码根反推编码兼容**（`indexer/SolverContext.java`）：`readPackage` 改用 `Text.stripBom(Text.read(file))` 并逐行扫描（保持原注释剥离/首类型截止/`MAX_HEADER_CHARS` 口径），GBK/BOM 源码的 package 声明不再丢失，源码根识别恢复正确。
- **workspace 清单编码兼容**（`graph/Workspace.java`）：`Workspace.read` 改用 `Text.stripBom(Text.read(file))`，GBK/BOM 的 `workspace.json` 不再被静默忽略。
- **bench 任务文件编码兼容**（`bench/Bench.java`）：`loadTasks` 改用 `Text.stripBom(Text.read(tasksFile))`。
- **JaCoCo XML 编码兼容**（`coverage/JaCoCoXml.java`）：`parse` 改用 `Text.stripBom(Text.read(xml))`（原手写 BOM 判断移除），GBK 报告名/会话 id 不再乱码。
- **git 输出解码回退**（`util/Git.java`）：`runCommand` 输出改用 `Text.decode(...)`（UTF-8 严格→GBK 回退），中文 Windows 下本地化报错不再是一串替换符。
- **索引写 git 元数据改用受控调用**（`indexer/ProjectIndexer.java`）：`git()` 委托 `Git.run(root, 3000, ...)`（独立读线程 + 先 `waitFor` 超时），消除 git 挂起时 `readAllBytes` 永久阻塞的卡死风险。
- **MCP HTTP 请求体 BOM 容忍**（`mcp/McpHttpEndpoint.java`）：`POST /mcp` 请求体先 `Text.stripBom` 再 `MiniJson.parse`，带 UTF-8 BOM 的请求不再 400。

### 测试

- 新增 `SourceRootEncodingTest.gbkAndBomSourcesStillYieldPackageAndSourceRoot`（新类 1）：GBK 中文注释源码与 BOM 源码均读出 `package demo`，源码根识别为 `src/main/java`。
- 新增 `WorkspaceTest.gbkAndBomWorkspaceManifestAreStillRead`（15→16）：GBK/BOM 清单均能读出仓库名、路径与 exclude。
- 新增 `BenchTest.gbkAndBomTaskFilesAreParsed`（6→7）：GBK/BOM 任务文件解析出中文任务名。
- 新增 `JaCoCoCoverageTest.gbkAndBomJacocoXmlAreDecoded`（11→12）：GBK/BOM XML 的报告名与会话 id 正确解码。
- 新增 `GitTest.decodesGbkOutputWithFallback`（2→3）：子进程输出 GBK 字节解码为「中文输出」（`TestProcess` 新增 `gbk` 模式）。
- 新增 `McpHttpEndpointTest.requestBodyWithUtf8BomIsAccepted`（3→4）：带 BOM 的 `initialize` 请求返回 200。
- 全量 **229 项，0 失败、0 跳过**；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.35。

### 构建与发布校验

- `mvn test`：**229 项全绿**；`mvn -DskipTests package`：jar 见发布包校验。
- 发布 `dist/codegraph-mcp-0.8.35.zip` 与 `dist/codegraph-mcp-0.8.35-jre.zip`（sha256 见同目录 `.sha256` 与 `word/55`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.35）。

### 披露

- 文本读取现统一为「UTF-8 严格解码失败回退 GBK」并剥离 BOM：`Git` 输出、workspace 清单、bench 任务文件、JaCoCo XML、MCP HTTP 请求体均纳入；写回仍为 UTF-8。若输出同时混有合法 UTF-8 段与非法字节（例如 UTF-8 正文夹 GBK 文件名），整体回退 GBK 可能影响原 UTF-8 段显示——此为本项目统一的 `Text.decode` 取舍。
- `ProjectIndexer` 写 git 元数据现与 `Git` 共用 3 秒超时与并发读流：git 超时/失败返回 null，`git_commit`/`git_dirty` 记空串，不影响索引（与原先非 git 仓库口径一致）。
- `/api/analysis/cycles?kind=` 等 HTTP 参数错误消息仍沿用 CLI 措辞（如 `--kind`），仅提示文案，未改行为。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；单仓重复 FQN 最后写入为准；Lombok 仓库保留 Solver；UTF-16 等非 UTF-8/GBK 编码不支持；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.34] - 2026-12-31

v0.8.34 = **配置编码与子图默认中心修复**：v0.8.33 统一了源码与构建文件编码，但 `Installer.readText`/`readExisting` 与 `Doctor` 的规则段/MCP 配置读取仍固定 UTF-8，GBK 编码的 `CLAUDE.md`/`AGENTS.md`/客户端配置会让 `install --write-rules` 失败、`doctor` 静默忽略规则段；另 HTTP `/api/graph` 不传 `q` 时写死夹具符号 `placeOrder`，对任意其它仓库返回空图。**223 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **安装与自检配置读取统一编码**（`install/Installer.java`、`install/Doctor.java`）：`Installer.readText`/`readExisting` 与 `Doctor` 的 MCP 配置/规则段读取统一 `Text.stripBom(Text.read(...))`，GBK 规则文件可正常合并/移除、规则围栏可被自检识别。
- **`/api/graph` 缺省中心动态选取**（`http/HttpServerRunner.java`）：新增 `defaultGraphQuery`，按当前图中 `CALLS` 入度最高且确有符号定义的节点作为默认中心（无调用边时退回首个符号），不再写死 `placeOrder`；显式 `?q=` 仍按原口径校验并解析。

### 测试

- 新增 `HttpServerRunnerTest.graphDefaultHubUsesCurrentGraphNotFixtureSymbol`（12→13）：新仓库 `/api/graph` 无 `q` 返回 200 与实际符号子图，不含 `placeOrder`。
- 新增 `InstallerTest.gbkRulesFileCanBeMergedAndRemoved`（14→15）：GBK `CLAUDE.md` 的 `install --write-rules` 与 `--uninstall` 均成功且保留原文。
- 新增 `DoctorTest.gbkRuleFileWithFenceIsDetected`（6→7）：GBK `CLAUDE.md` 的规则围栏被 `doctor` 判为 `ok`。
- 全量 **223 项，0 失败、0 跳过**；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.34。

### 构建与发布校验

- `mvn test`：**223 项全绿**；`mvn -DskipTests package`：jar 见发布包校验。
- 发布 `dist/codegraph-mcp-0.8.34.zip` 与 `dist/codegraph-mcp-0.8.34-jre.zip`（sha256 见同目录 `.sha256` 与 `word/54`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.34）。

### 披露

- `/api/graph` 省略 `q` 时的默认中心由写死的 `placeOrder` 改为当前图入度最高节点；前端仍显式传 `q`，不受影响；空图省略 `q` 返回 400「查询词不能为空」。
- `install`/`uninstall`/`doctor` 现可按 UTF-8→GBK 回退读取规则与 MCP 配置文件并剥离 BOM；写回仍为 UTF-8。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；M-14 GLM-4.7-Flash 多轮 A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.33] - 2026-12-31

v0.8.33 = **源码与构建文件编码兼容修复**：`JavaFileAnalyzer` 与文档索引早已通过 `Text.read` 支持 UTF-8 优先、GBK 回退，但 JDT 事实解析（`JdtResolver` 批量 `createASTs` 固定 `"UTF-8"`、单文件懒解析 `Files.readString(..., UTF_8)`）与构建模型/classpath 推断（`BuildModel`、`ClasspathInference.readPomText` 固定 `Files.readString(..., UTF_8)`）仍按严格 UTF-8：GBK 源码单文件懒解析抛 `MalformedInputException` 致事实全空、批量解析按 UTF-8 误解码；带 UTF-8 BOM 的 `pom.xml` 在 `BuildModel` 中触发 XML prolog 错误被静默跳过，GBK pom/Gradle 文件同样解析失败。**220 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **`Text.encodingOf` / `Text.stripBom`**（`util/Text.java`）：新增与 `Text.decode` 同口径的编码探测（`"UTF-8"` / `"GBK"`）和 BOM 剥离工具。
- **JDT 解析统一编码口径**（`indexer/JdtResolver.java`）：批量 `createASTs` 的 `encodings[i]` 按逐文件字节探测；单文件懒解析改用 `Text.read`，GBK 源码不再抛 `MalformedInputException`。
- **构建文件统一编码与 BOM 剥离**（`indexer/BuildModel.java`、`indexer/ClasspathInference.java`）：pom / `settings.gradle` / `build.gradle` 统一 `Text.stripBom(Text.read(...))`，UTF-8 BOM 与 GBK 构建文件不再被跳过。

### 测试

- 新增 `JdtTypeBindingTest.jdtHandlesGbkEncodedSourceInLazyAndBatchPaths`（6→7）：GBK 源码在单文件懒解析与批量路径均产出 `extends Base` 事实。
- 新增 `BuildModelTest.bomAndGbkPomsAreParsed`（3→4）：UTF-8 BOM 根 pom + GBK 子模块 pom 均能解析出模块。
- 新增 `ClasspathInferenceTest.bomAndGbkPomsResolveDependencies`（9→10）：UTF-8 BOM pom 与 GBK 子 pom 的依赖均纳入推断。
- 全量 **220 项，0 失败、0 跳过**；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.33。

### 构建与发布校验

- `mvn test`：**220 项全绿**；`mvn -DskipTests package`：jar 见发布包校验。
- 发布 `dist/codegraph-mcp-0.8.33.zip` 与 `dist/codegraph-mcp-0.8.33-jre.zip`（sha256 见同目录 `.sha256` 与 `word/53`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.33）。

### 披露

- JDT 精确模式与构建模型/classpath 推断现与 `JavaFileAnalyzer` 同口径支持 UTF-8→GBK 回退和 UTF-8 BOM；非 UTF-8/GBK 的其它编码（如 UTF-16）仍不支持。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；M-14 GLM-4.7-Flash 多轮 A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.32] - 2026-12-31

v0.8.32 = **排除通配与报告输出修复**：`Workspace.matchPattern` 此前只按 `*` 是否出现判断是否走 JDK glob，非 `*` 模式一律追加 `/**`，导致 `src/Test?.java`、`src/[AB].java`、`src/{Foo,Bar}.java` 等合法 glob 排除模式永不命中；同时 `**/legacy` 这类目录通配只按 `**/legacy/**` 匹配文件，匹配不到目录路径本身，使 `workspace status.unlisted` 仍把已排除的嵌套仓库列出来。另 `report --out <目录>` 此前直接抛英文 `AccessDeniedException`（退出码 1），与三端中文参数错误口径不一致。**217 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **`Workspace.matchPattern` 补齐 JDK glob 全元字符与目录子树匹配**（`graph/Workspace.java`）：先按 `glob:<pat>` 本身匹配，再对未以 `/**` 结尾的模式补一次 `glob:<pat>/**` 覆盖目录子树；`?`/`[...]`/`{...}` 均生效，`**/dir` 同时命中目录路径与子树，v0.8.17 的 `**/X` 根目录匹配逻辑保留。
- **`report --out` 输出路径校验与中文写入错误**（`Main.java`）：抽出 `reportOutput`/`writeReport`，`--out` 指向目录时报「输出路径是目录，请指定文件名（--out <file>）」（退出码 2），写入 IO 异常包装为中文「写入报告失败: ...」，Markdown 与 `--html` 两路径一致。

### 测试

- 新增 `WorkspaceTest.globQuestionMarkBraceAndBracketPatternsAreHonored`（13→14）：`?`/`[...]`/`{...}` 通配与 `**/legacy` 命中目录路径及子树、不误伤其它路径。
- 新增 `CliCoverageTest.reportOutDirectoryIsRejectedWithChineseMessage`（10→11）：`report --out <dir>` 与 `report --html --out <dir>` 均报「输出路径是目录」。
- 全量 **217 项，0 失败、0 跳过**；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.32。

### 构建与发布校验

- `mvn test`：**217 项全绿**；`mvn -DskipTests package`：jar 见发布包校验。
- 发布 `dist/codegraph-mcp-0.8.32.zip` 与 `dist/codegraph-mcp-0.8.32-jre.zip`（sha256 见同目录 `.sha256` 与 `word/52`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.32）。

### 披露

- `workspace exclude` / `unexclude` 现支持 JDK glob 的 `?`、`[...]`、`{...}` 元字符，`**/dir` 也匹配目录路径本身（影响索引范围与 `workspace status.unlisted`）；非法 glob 模式仍静默忽略。
- `report --out` 指向目录或不可写位置改为中文参数错误（退出码 2，此前为英文 `AccessDeniedException`、退出码 1）。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；M-14 GLM-4.7-Flash 多轮 A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.31] - 2026-12-31

v0.8.31 = **change 空 ref 与 HTTP 空布尔参数修复**：沿着 v0.8.20~v0.8.30 的显式空值口径审计，发现三类剩余不一致：（1）`change --base=` / `--head=` 与 HTTP `/api/change-context?base=` / `?head=` 显式空值静默回退 `HEAD` / `working-tree`（与 v0.8.27 `files=` 空值报错不一致）；（2）HTTP 布尔查询参数 `?source=` / `?compact=` / `?shadow=` / `?check=` / `?markdown=` 显式空值静默回退默认（与 v0.8.23 `?mode=` / `?detail=` / `?format=` 空值报错不一致）；（3）`watch --max-polls 0` 被 `CommandSpec` 下界 1 拒绝，而 `Main.watch` 默认 0 且 `Watcher.run(0)` 明确表示不限轮询次数。**215 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- **CLI/HTTP `change` 空 ref 报「不能为空」**（`cli/CommandSpec.java`、`http/HttpServerRunner.java`）：`NON_BLANK_OPTIONS` 加入 `base`、`head`（CLI 退出码 2）；`/api/change-context` 对显式 `base=`/`head=` 返回 400，省略时仍按默认工作区/HEAD 处理。
- **HTTP 显式空布尔查询参数返回 400**（`http/HttpServerRunner.java`）：`boolQuery` 区分「参数缺失」与「显式空值」，非法/空布尔统一报中文参数错误，与 `mode/detail/format/coverage/files` 口径一致。
- **`watch --max-polls 0` 允许不限次数**（`cli/CommandSpec.java`）：范围 1..100000 → 0..100000，子命令帮助同步为 `0..100000（0=不限次数）`，与 `Main.watch` 默认及 `Watcher.run` 实现一致。

### 测试

- 新增 `CommandSpecTest.blankChangeRefsAreRejectedAndWatchZeroPollsAllowed`（13→14）：`change --base=`/`--head=` 与空白值报「不能为空」；`watch --max-polls 0`/`100000` 通过，`-1`/`100001` 报错。
- 增强 `HttpServerRunnerTest.blankEnumNumericAndCoverageQueryParamsAreRejected`（12 项）：`?source=`/`?shadow=`/`?compact=`/`?markdown=`/`?check=` 与 `/api/change-context?base=`/`?head=` 均返回 400；省略参数仍 200。
- 全量 **215 项，0 失败、0 跳过**；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.31。

### 构建与发布校验

- `mvn test`：**215 项全绿**；`mvn -DskipTests package`：jar 见同版发布包校验。
- 发布 `dist/codegraph-mcp-0.8.31.zip` 与 `dist/codegraph-mcp-0.8.31-jre.zip`（sha256 见同目录 `.sha256` 与 `word/51`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.31）。

### 披露

- `change --base=`/`--head=` 与 `/api/change-context?base=`/`?head=` 显式空值改为报错；省略仍按默认工作区/HEAD（CLI 退出码 2 / HTTP 400）。
- HTTP 显式空布尔查询参数改为 400（省略仍取默认值）；`watch --max-polls 0` 现可无限轮询（需 Ctrl+C 或外部停止）。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；M-14 GLM-4.7-Flash 多轮 A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.30] - 2026-12-30

v0.8.30 = **mcp 空 token 修复**：`mcp --http --token=` / `--token ""` 显式空值此前通过校验，`Main.mcp` 把空串视为「未指定」并回退读取 `CODEGRAPH_MCP_TOKEN` 环境变量；若环境里设置了 token，用户显式传空想关闭鉴权时仍会强制 Bearer 鉴权（与 `--cors=` 同类的显式空值语义缺陷）。现报「参数 --token 不能为空」（退出码 2）；省略 `--token` 仍读取环境变量。**214 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- `CommandSpec.NON_BLANK_OPTIONS` 加入 `token`：`mcp --http --token=` / `--token ""` / 纯空白统一报「参数 --token 不能为空」（退出码 2）。
- 省略 `--token` 时仍按 `CODEGRAPH_MCP_TOKEN` 环境变量决定是否启用鉴权。

### 测试

- 新增 `CommandSpecTest.blankMcpHttpTokenIsRejected`：`mcp --http --token=` 与 `--token "   "` 均抛含 `--token` 与「不能为空」的异常。
- 全量 **214 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.30。

### 构建

- `mvn test`：**214 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,582,220 B（md5 `5d80d48086dea09966a5989e3f253aed`）。
- 发布 `dist/codegraph-mcp-0.8.30.zip` 与 `dist/codegraph-mcp-0.8.30-jre.zip`（sha256 见同目录 `.sha256` 与 `word/50`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.30）。

### 披露

- 省略 `--token` 仍读取 `CODEGRAPH_MCP_TOKEN`；显式 `--token=`/纯空白报错（需要无鉴权请移除环境变量或不传该选项且不设置环境变量）。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；M-14 GLM-4.7-Flash 多轮 A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.29] - 2026-12-30

v0.8.29 = **解析失败/恢复自动全量重建**：v0.8.24 清理解析失败文件旧符号后，若已正常索引的文件变为语法错误，未变调用方指向该文件的边被剪除且不会重新解析；修复语法错误后也因调用方未变而无法重建边。现增量索引检测到「正常→失败」或「`parse_ok=0`→恢复解析」时自动触发一次全量重建，保证所有文件重新解析：坏文件期间未变文件记录未解析引用，修复后调用边恢复。**213 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- `GraphStore.parseFailedPaths()`：查询 `parse_ok=0` 的文件路径集合。
- `ProjectIndexer`：解析循环中检测到「此前正常解析的文件变为语法错误」或「此前解析失败的文件恢复解析」时返回 `Attempt(null, true)`，由外层自动全量重建（日志改为「workspace 冲突隔离范围或解析失败状态发生变化，自动全量重建图谱」）。
- 未修正的坏文件再次索引仍按哈希跳过；首次索引的新坏文件仍只记录 `parse_ok=0` 不触发重建。

### 测试

- 增强 `ProjectIndexerTest.parseFailureRemovesStaleSymbolsOfPreviouslyIndexedFile`：破坏 `OrderService.java` 触发全量重建（`parseFailures=1`、`filesIndexed=9`、旧符号清理、无悬空边）→ 恢复源码再次触发全量重建（`parseFailures=0`、`filesIndexed=10`、`OrderController#createOrder` 调用边恢复）→ 第四次索引 10 文件未变。
- 全量 **213 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.29。

### 构建

- `mvn test`：**213 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,582,094 B（md5 `3554e5aa4bcd366ca05d77c3d43b3c2b`）。
- 发布 `dist/codegraph-mcp-0.8.29.zip` 与 `dist/codegraph-mcp-0.8.29-jre.zip`（sha256 见同目录 `.sha256` 与 `word/49`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.29）。

### 披露

- 正常→语法错误、`parse_ok=0`→恢复会各触发一次全量重建（大仓耗时接近 `--full`）；新增/删除文件仍走增量路径，未变文件的未解析引用不会因新增文件自动重解析（已知限制）。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；M-14 GLM-4.7-Flash 多轮 A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.28] - 2026-12-30

v0.8.28 = **serve 空 CORS 来源修复**：`serve --cors=` / `--cors ""` 显式空值此前通过校验，传入 `HttpServerRunner` 后被当作空串并回退为 `*`（允许任意来源），与用户显式限制来源的意图相反；现报「参数 --cors 不能为空」（退出码 2），省略 `--cors` 仍默认 `*`。**213 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- `CommandSpec.NON_BLANK_OPTIONS` 加入 `cors`：`serve --cors=` / `--cors ""` / 纯空白统一报「参数 --cors 不能为空」（退出码 2）。
- `HttpServerRunner` 的构造默认值保持不变（仅用于省略参数/环境变量为空时的 `*` 默认）。

### 测试

- 新增 `CommandSpecTest.blankCorsOptionIsRejected`：`serve --cors=` 抛含 `--cors` 与「不能为空」的异常。
- 全量 **213 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.28。

### 构建

- `mvn test`：**213 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,581,447 B（md5 `2a363cdb06360aac39e3873e0ffb3971`）。
- 发布 `dist/codegraph-mcp-0.8.28.zip` 与 `dist/codegraph-mcp-0.8.28-jre.zip`（sha256 见同目录 `.sha256` 与 `word/48`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.28）。

### 披露

- 省略 `--cors` 或 `CODEGRAPH_CORS_ORIGIN` 为空时仍默认 `*`；显式 `--cors=`/纯空白报错。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；M-14 GLM-4.7-Flash 多轮 A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.27] - 2026-12-30

v0.8.27 = **change 空文件列表修复**：`change --files ","` / `" , , "` 此前切分为空列表后静默退回 git 工作区/提交区间模式；HTTP `/api/change-context?files=` 与 `?files=,` 同样静默退回 git 模式。现 CLI 报「参数 --files 不能为空或仅包含分隔符（逗号分隔文件路径）」（退出码 2），HTTP 报「参数 files 不能为空」/「不能为空或仅包含分隔符」（400）；完全省略 `--files`/不带 `files` 参数仍为 git 模式。**212 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- `Main.change`：仅在 `--files` 出现时校验；切分后无有效文件路径即抛参数错误。
- `HttpServerRunner` 的 `/api/change-context`：`files` 参数出现但为空/纯空白或切分后无有效项时返回 400。

### 测试

- 新增 `CliCoverageTest.blankChangeFilesListIsRejected`（`","`/`" , , "`/`" , "` 抛含「仅包含分隔符」的异常）；`HttpServerRunnerTest` 既有空值用例补充 `?files=` 与 `?files=,` 返回 400。
- 全量 **212 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.27。

### 构建

- `mvn test`：**212 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,581,311 B（md5 `f8ccb4d65f55df72e765e54baa4ec160`）。
- 发布 `dist/codegraph-mcp-0.8.27.zip` 与 `dist/codegraph-mcp-0.8.27-jre.zip`（sha256 见同目录 `.sha256` 与 `word/47`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.27）。

### 披露

- `--files` 只支持逗号分隔（分号不是分隔符，会被当作文件名）；完全省略 `--files` 仍为 git 工作区模式。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；M-14 GLM-4.7-Flash 多轮 A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.26] - 2026-12-30

v0.8.26 = **workspace 空目录参数修复**：`workspace init/list/status/add/remove/exclude/unexclude` 显式传空/纯空白 workspace 目录（如 `workspace init ""`、`workspace remove repo ""`）此前回退当前目录，可能误初始化或修改当前目录清单；现报「workspace 目录不能为空」（退出码 2），省略目录参数仍默认当前目录。**211 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- `Main.workspaceDir`：显式空/纯空白目录参数抛 `IllegalArgumentException("workspace 目录不能为空")`；仅 `null`（省略参数）回退当前目录。

### 测试

- 新增 `CliCoverageTest.blankWorkspaceDirArgsAreRejected`：`workspace init ""`、`workspace list ""`、`workspace remove repo ""` 均抛含「不能为空」的异常。
- 全量 **211 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.26。

### 构建

- `mvn test`：**211 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,580,963 B（md5 `57f211eaba9cf785cda954f7b76f7823`）。
- 发布 `dist/codegraph-mcp-0.8.26.zip` 与 `dist/codegraph-mcp-0.8.26-jre.zip`（sha256 见同目录 `.sha256` 与 `word/46`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.26）。

### 披露

- 省略 workspace 目录参数仍默认当前目录；显式传 `""` / 纯空白才报错。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；M-14 GLM-4.7-Flash 多轮 A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.25] - 2026-12-30

v0.8.25 = **CLI 空查询位置参数修复**：`explore ""`、`callers ""`、`impact ""`、`affected-tests ""`、`test-impact select ""` 显式空/纯空白查询或符号参数此前未报用法错误——`explore ""` 输出 error JSON 但退出码 0，其余返回「未找到符号: 」；现统一报中文「用法」错误（退出码 2）。**210 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- `Main.explore/callers/impact/affectedTests`：位置参数为空或纯空白时抛出带「用法」的 `IllegalArgumentException`（退出码 2）。
- `Main.testImpact`：`select` 子命令的符号位置参数为空或纯空白时同样报用法错误。

### 测试

- 新增 `CliCoverageTest.blankQueryPositionalArgsAreRejected`：对 `explore/callers/impact/affected-tests/test-impact select` 传 `""` 均抛含「用法」的异常。
- 全量 **210 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.25。

### 构建

- `mvn test`：**210 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,580,816 B（md5 `b2ff3072367271bbe366eea3a3cc21c4`）。
- 发布 `dist/codegraph-mcp-0.8.25.zip` 与 `dist/codegraph-mcp-0.8.25-jre.zip`（sha256 见同目录 `.sha256` 与 `word/45`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.25）。

### 披露

- 查询/符号位置参数为纯空白（含空格/Tab）也按空值报用法；含空白但非空（如 `" A "`）仍原样传入查询层。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；M-14 GLM-4.7-Flash 多轮 A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.24] - 2026-12-30

v0.8.24 = **增量索引解析失败清理旧符号修复**：已成功索引的 Java 文件改为语法错误后，增量索引解析失败并记录 `parse_ok=0` 时，先删除该文件旧的符号、边、未解析引用与注解，再剪除其他文件中指向它的悬空边（此前 `upsertFileOnly` 只更新文件行，旧符号与边继续留在图谱中，`stats`/查询会返回过期符号）；未修正的坏文件再次索引仍按哈希跳过不重试，修正后哈希变化会重新解析。**209 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复

- `graph/GraphStore.upsertFileOnly`：记录解析失败文件前调用 `deleteFileRows` 清理旧符号、FTS、边、未解析引用与注解。
- 增量索引在解析失败后重建符号索引与悬空边清理流程，自动移除其他文件指向已清理符号的悬空边。

### 测试

- 新增 `ProjectIndexerTest.parseFailureRemovesStaleSymbolsOfPreviouslyIndexedFile`：首次索引 → 破坏 `Ids.java` 语法 → 再次索引 `parseFailures=1`、旧符号 `com.acme.shop.util.Ids` 已移除、`danglingEdges=0` → 第三次索引 `parseFailures=0` 且 10 文件未变。
- 全量 **209 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.24。

### 构建

- `mvn test`：**209 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,580,647 B（md5 `5ec3cc73a1bb5dc65eb54ce6edbf208b`）。
- 发布 `dist/codegraph-mcp-0.8.24.zip` 与 `dist/codegraph-mcp-0.8.24-jre.zip`（sha256 见同目录 `.sha256` 与 `word/44`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.24）。

### 披露

- 坏文件旧符号会被清理；修正后需重新索引（哈希变化自动触发）才会恢复符号与边。
- 未修限制沿用：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓按 FQN 冲突类型 canonical 优先；M-14 GLM-4.7-Flash 多轮 A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.23] - 2026-12-30

v0.8.23 = **CLI/HTTP 空值口径与覆盖率规格修复**：`CommandSpec.checkedInt/checkedDouble` 对显式空值（`--limit=`/`--depth=`/`--max-tokens=`/`?limit=` 等）返回「参数 x 不能为空」而非静默回退默认；HTTP `/api/explore` 的 `?mode=`/`?detail=`、`/api/report` 的 `?format=`、`/api/test-impact` 的 `?coverage=` 显式空值返回 400（此前分别静默 auto/normal/markdown/库内覆盖率）；`coverage=@stored` 忽略大小写；覆盖率规格 `label=` 空路径不再把仓库根当报告目录扫描、仅分隔符（`,`/`;`）不再静默得到空覆盖率、`=path` 空标签报错。**208 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复
- **CLI/HTTP 数值空值**（`cli/CommandSpec.java`）：`checkedInt`/`checkedDouble` 对非 null 空值抛「参数 x 不能为空」；CLI 数值选项与 HTTP 数值查询参数（`limit/depth/maxCycles/minExactRatio/maxUnresolved/maxComplexity/maxNodes/minSize` 等）口径统一。
- **HTTP 枚举/格式空值**（`http/HttpServerRunner.java`）：`/api/explore?mode=`、`?detail=`、`/api/report?format=` 显式空值返回 400；`format` 先 trim 再校验。
- **HTTP coverage 空值与大小写**（`http/HttpServerRunner.java`）：`/api/test-impact?coverage=` 返回 400「参数 coverage 不能为空（仅支持 @stored）」；`coverage=@STORED` 与 CLI 一样忽略大小写。
- **覆盖率规格空路径/空项**（`coverage/CoverageLoader.java`）：`label=` 报「覆盖率路径不能为空」；`=jacoco.xml` 报「覆盖率标签不能为空」；仅 `,`/`;`/空白分隔符报「覆盖率规格不能为空或仅包含分隔符」。

### 测试
- `CommandSpecTest.blankCoverageTestAndReportOptionsAreRejected` 增补 `--limit=`/`--max-tokens=`/`--max-cycles=` 空值（11 项不变）。
- 新增 `JaCoCoCoverageTest.emptyCoverageSpecItemsFailFast`（10→11）：`label=`、`label= `、`,`、` ; `、`=jacoco.xml` 均报「不能为空」。
- 新增 `HttpServerRunnerTest.blankEnumNumericAndCoverageQueryParamsAreRejected`（11→12）：`mode=`/`detail=`/`limit=`/`format=`/`coverage=` 返回 400，`coverage=@STORED` 返回 200。
- 全量 **208 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.23。

### 构建与发布校验
- `mvn test`：**208 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,580,416 B（md5 `addd860b984557da70e58f47525dbe7d`）。
- 发布 `dist/codegraph-mcp-0.8.23.zip` 与 `dist/codegraph-mcp-0.8.23-jre.zip`（sha256 见同目录 `.sha256` 与 `word/43`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`version` = 0.8.23；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`；`doctor` 示例仓库 `ok=true`；`explore AX --limit=` 报「参数 limit 不能为空」；`affected-tests ... --coverage label=` 报「覆盖率路径不能为空」；`--coverage ','` 报「覆盖率规格不能为空或仅包含分隔符」。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.23）。

### 披露
- CLI 数值选项显式空值错误信息由「需要是整数，实际为: 」改为「参数 x 不能为空」（退出码仍 2）；HTTP 数值/枚举/格式/覆盖率空值查询参数由默认值改为 400。
- 覆盖率规格 `label=` 不再扫描仓库根目录；`,`/`;` 等仅分隔符不再静默返回空覆盖率。
- 仍未修限制：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.22] - 2026-12-30

v0.8.22 = **CLI 空值与 MCP HTTP JSON-RPC 修复**：CLI 另有 `--coverage=`、`--test=`、`--min-exact-ratio=`、`--java=`、`--jar=` 显式空值此前静默回退默认（`--test=` 会按聚合覆盖率导入、`--min-exact-ratio=` 按 0.8、`--java=/--jar=` 自动探测）；`index ""` 会把当前目录当仓库索引、`coverage import ""` / `test-impact publish ""` 报空路径；MCP HTTP 缺 `Mcp-Session-Id` 的请求此前返回 HTTP 200（测试注释已写 400）、JSON-RPC `id:null` 被当作通知不回包、无会话通知会返回错误对象而不是 202 空体。**206 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复
- **CLI 空值选项扩展**（`cli/CommandSpec.java`）：`NON_BLANK_OPTIONS` 补 `coverage/test/min-exact-ratio/java/jar`，显式空值报「参数 --x 不能为空」（退出码 2）；`--coverage` 裸旗标仍表示库内覆盖率。
- **CLI 空位置参数拒绝**（`Main.java`）：`index ""`、`coverage import ""`、`test-impact publish ""` 报用法错误（此前 `index ""` 索引当前目录）。
- **MCP HTTP 缺会话返回 400**（`mcp/McpHttpEndpoint.java`）：缺 `Mcp-Session-Id` 的请求返回 HTTP 400 + JSON-RPC error（此前 200）；初始化与通知除外。
- **MCP HTTP JSON-RPC 通知语义**（`mcp/McpHttpEndpoint.java`）：以是否含 `id` 成员区分请求/通知，`id:null` 视为请求并回 `id:null`；无会话通知静默忽略，纯通知请求返回 202 空体。

### 测试
- 新增 `CommandSpecTest.blankCoverageTestAndReportOptionsAreRejected`（10→11）：`--coverage=`/`--test=`/`--min-exact-ratio=`/`--java=`/`--jar=` 共 6 组空值报「不能为空」。
- 新增 `CliCoverageTest.blankPositionalRepoAndFileArgsAreRejected`（6→7）：`index ""`、`coverage import ""`、`test-impact publish ""` 报用法错误。
- 新增 `McpHttpEndpointTest.jsonRpcNullIdAndNotificationWithoutSession`（2→3）：`id:null` 的 `ping` 返回 200 且 `id` 为 null；无会话通知 202 空体；缺会话请求 400 + error；并断言 `noSid` 状态码 400。
- 全量 **206 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.22。

### 构建与发布校验
- `mvn test`：**206 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,579,761 B（md5 `d93063b9a54c47ea4832c5fa0beccdfd`）。
- 发布 `dist/codegraph-mcp-0.8.22.zip` 与 `dist/codegraph-mcp-0.8.22-jre.zip`（sha256 见同目录 `.sha256` 与 `word/42`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.22；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.22`）；`affected-tests ... --coverage=` 报「不能为空」退出码 2；`index ""` 报用法错误。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.22，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- CLI `--coverage=`/`--test=`/`--min-exact-ratio=`/`--java=`/`--jar=` 空值由静默默认改为中文参数错误；裸 `--coverage` 用法不变。
- `index ""` 不再把当前目录当仓库（需显式 `index .`）；空覆盖率文件参数报用法错误。
- MCP HTTP 缺 `Mcp-Session-Id` 的请求状态码由 200 改为 400（JSON-RPC error 体保留）；依赖 200 的客户端需先 `initialize` 或改读 400。
- JSON-RPC `id:null` 请求现在会收到 `id:null` 的响应；无会话通知不再返回错误体（202 空体）。
- 仍未修限制：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.21] - 2026-12-30

v0.8.21 = **CLI 空值选项、HTTP 查询编码与 JSON 解析修复**：CLI 显式空值（`--repo=`、`--web=`、`--host=`、`--mode=`、`--detail=`、`--resolver=`、`--files=`、`--scip=`、`--file=`、`--path=`、`--client=`、`--rules-file=`、`--tasks=`）此前静默回退默认或落到当前目录——`doctor --repo=` 检查当前目录、`memory add --repo=` 可写当前目录、`serve --web=` 把当前目录当静态根、`explore --mode=` 静默按 `auto`、`change --files=` 回退 git diff；HTTP 查询参数非法 percent 编码（如 `mode=%ZZ`）此前被静默跳过并回退默认值；`change-context` 用 `contains("..")` 判越界，误伤 `Foo..bar.java` 等合法文件名；`MiniJson` 接受前导零/缺小数位/缺指数等非法 JSON 数字，字符串允许未转义控制字符。**203 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复
- **CLI 空值选项统一拒绝**（`cli/CommandSpec.java`）：新增 `NON_BLANK_OPTIONS`，显式空值（`--x=` 或 `--x ""`）报「参数 --x 不能为空」（退出码 2）；`--base=`/`--head=`/`--coverage=`/`--symbols=`/`--content=` 保留空值语义。
- **HTTP 查询参数编码错误返回 400**（`http/HttpServerRunner.java`）：`parseQuery` 不再静默跳过非法 percent 编码，抛「查询参数编码非法: ...」，由统一异常处理返回 400（此前 `?mode=%ZZ` 会回退默认值）。
- **change-context 路径越界只按 `..` 段判断**（`graph/ChangeContextService.java`）：`normalizeRel` 改为逐段检查 `..`，合法文件名 `Foo..bar.java` 不再被静默忽略。
- **MiniJson 严格 JSON 语法**（`util/MiniJson.java`）：数字按 JSON 语法校验（拒绝前导零、`1.`、`.5`、`+1`、缺指数数字等），字符串拒绝未转义控制字符（< 0x20）。

### 测试
- 新增 `CommandSpecTest.blankEnumPathAndFileOptionsAreRejected`（9→10）：13 组空值选项均报「不能为空」。
- 新增 `HttpServerRunnerTest.malformedPercentEncodingInQueryIsRejected`（10→11）：`parseQuery("q=OrderService&mode=%ZZ")` 抛「编码非法」，中文 percent 编码与普通参数正常解码。
- 新增 `ChangeContextServiceTest.normalizeRelRejectsDotDotSegmentsOnly`（11→12）：`Foo..bar.java` 保留，`src/../secret.java`、`../outside.java`、`src\..\secret.java` 拒绝。
- 新增 `MiniJsonTest.rejectsInvalidJsonNumbersAndRawControlChars`（3→4）：9 种非法数字与未转义控制字符被拒绝，`0`/`-12` 正常解析。
- 全量 **203 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.21。

### 构建与发布校验
- `mvn test`：**203 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,579,393 B（md5 `7027240e634100ea0c8de33e389dda49`）。
- 发布 `dist/codegraph-mcp-0.8.21.zip` 与 `dist/codegraph-mcp-0.8.21-jre.zip`（sha256 见同目录 `.sha256` 与 `word/41`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.21；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.21`）；`explore 'AX' --mode=` 与 `doctor --repo=` 报「不能为空」退出码 2。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.21，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- CLI 显式空值选项由「静默回退默认/落到当前目录」改为中文参数错误；依赖空字符串触发默认行为的脚本请删除该选项或传入有效值。
- `serve --web=` 不再把当前目录当静态根；需要托管当前目录请显式传 `--web .`。
- HTTP 查询参数非法 percent 编码由「静默跳过该参数」改为 400；客户端应正确 percent-encode 参数值。
- `change-context` 现在接受文件名中含连续点（如 `Foo..bar.java`）的路径；路径段为 `..` 仍拒绝。
- `MiniJson` 对非法 JSON 更严格：`01/1./.5/+1` 与字符串内未转义控制字符会被拒绝（HTTP MCP 请求体返回 400；install/workspace 读取损坏配置时按空/报错处理）。
- 仍未修限制：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.20] - 2026-12-30

v0.8.20 = **基准任务参数与 HTTP 查询参数修复**：`Bench.dispatch` 始终使用 CLI 全局 `compact`/`maxTokens`，导致仓库自带任务集 `shop.json`/`codegraph-self.json` 中标注 `(compact)` 的 `change-context` 任务实际未精简，基准字节数/token 失真；`Bench.intArg`/`boolArg` 对 JSON Number 直接 `intValue()` 截断/环绕、布尔字符串非法值静默 false（与 v0.8.15/v0.8.18 已修的 MCP `ToolArgs` 不一致）；HTTP 只读接口布尔查询参数只认 `"true"`/`"false"` 且非法值静默回退（`/api/explore?source=0` 仍返回源码、`shadow=1` 仍 false、`compact=yes` 仍 false），`/api/report?format=bogus` 静默按 markdown 返回；CLI `--db=`/`--out=` 空值此前落到当前目录，分别报「图谱库不存在: <目录>」或写目录失败。**199 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复
- **Bench 任务级 `compact`/`maxTokens` 覆盖全局默认**（`bench/Bench.java`）：`dispatch` 读取任务参数 `compact`/`maxTokens` 覆盖 CLI 全局值，所有工具分发统一使用；仓库任务集中 `(compact)` 的 `change-context` 任务输出显著变小。
- **Bench 任务参数类型校验同 MCP 口径**（`bench/Bench.java`）：`intArg` 对 Number 不再截断/环绕，小数/NaN/Infinity/越界报「bench 任务参数 X 需要是整数」（整数值浮点仍接受）；`boolArg` 接受 `true/false/1/0/yes/no/on/off`，非法值报「需要是布尔值」。
- **HTTP 布尔查询参数统一字面量口径**（`http/HttpServerRunner.java`）：新增 `boolQuery`，`source/shadow/compact/markdown/check` 接受 `true/false/1/0/yes/no/on/off`，非法值返回 400 中文错误（此前非法值静默回退默认）。
- **HTTP `/api/report?format=` 枚举校验**（`http/HttpServerRunner.java`）：仅接受 `json/html/markdown`（空值默认 markdown），非法值返回 400（此前静默按 markdown 返回）。
- **CLI 空值 `--db=`/`--out=` 校验**（`cli/CommandSpec.java`）：空值报「参数 --db/--out 不能为空」，不再落到当前目录。

### 测试
- 新增 `BenchTest.taskLevelCompactOverrideIsHonored`（4→6 中的 1 项）：同文件 `change-context` 任务 `compact:true` 的字节数小于 `compact:false`。
- 新增 `BenchTest.rejectsFractionalOrInvalidTaskArgumentTypes`：`limit:8.5`、`limit:2147483648` 报「需要是整数」，`compact:"maybe"` 报「需要是布尔值」。
- 新增 `HttpServerRunnerTest.booleanAndEnumQueryParamsUseSharedLiteralRules`（9→10）：`source=0/yes` 200、`source=maybe` 400、`shadow=1` 200、`shadow=maybe` 400、`compact=yes&markdown=1` 200、`compact=maybe` 400、`format=bogus` 400、`format=markdown&check=no` 200。
- 新增 `CommandSpecTest.blankDbAndOutOptionsAreRejected`（8→9）：`--db=`、`--db ""`、`--out=` 报「不能为空」。
- 全量 **199 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.20。

### 构建与发布校验
- `mvn test`：**199 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,578,326 B（md5 `9ef2e1a9e351f35a93f1cb6dc88bee4f`）。
- 发布 `dist/codegraph-mcp-0.8.20.zip` 与 `dist/codegraph-mcp-0.8.20-jre.zip`（sha256 见同目录 `.sha256` 与 `word/40`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.20；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.20`，10 ok）。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.20，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- `bench` 任务参数 `compact`/`maxTokens` 现在生效，历史基准结果中带 `compact:true` 的任务字节数/token 会低于此前（口径修正，不代表性能变化）。
- `bench` 任务参数小数/越界整数或非法布尔值由「静默截断/false」改为中文错误（任务文件需按整数/布尔字面量书写）。
- HTTP 只读接口非法布尔查询参数与非法 `format` 由「静默回退默认」改为 400；`source=0/no/off/false` 现在正确关闭源码返回。
- CLI `--db=`/`--out=` 空值由「落到当前目录」改为中文参数错误（退出码 2）。
- 仍未修限制：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.19] - 2026-12-30

v0.8.19 = **CLI 参数规格与 HTTP 参数校验修复**：`Args.parse` 把无值的 `--limit`/`--depth`/`--port` 等当作旗标，而 `CommandSpec` 又把所有选项名都加入允许的旗标集合，导致缺值选项被静默忽略并回退默认值（如 `explore 'AX' --mode fts --limit` 正常返回）；`test-impact` 的 CLI 白名单只有 `coverage/test`，但 `test-impact select` 实际支持并写入用法提示的 `--depth/--limit/--max-tokens/--include-implementations/--no-implementations` 全被拒（`未知选项`）；`workspace init` 在判断清单是否存在之前就按默认深度扫描，嵌套仓库清单再次 `init` 时报「未发现 Java 子仓库」而非 `exists`；HTTP `tools/call` 对非对象 `arguments` 静默当作空参数、数组元素未按 `items.type=string` 校验、schema 声明 `type` 的可选参数接受 `null`（与 stdio SDK 不一致）。**195 项测试全绿（0 失败、0 跳过，git 可用）**，Schema 仍 v5，无新命令/表结构变更。

### 修复
- **CLI 缺值选项不再静默回退默认值**（`cli/CommandSpec.java`）：仅 `--coverage`/`--include-implementations` 允许裸旗标形式；其余选项名出现在旗标集合时抛中文「选项 --X 缺少值（... 用法: ...）」（退出码 2），不再被 `allowedFlags.addAll(s.options)` 放行。
- **`test-impact` 白名单补齐自身支持的选项**（`cli/CommandSpec.java`）：选项加入 `depth/limit/max-tokens/include-implementations`，旗标加入 `coverage/no-implementations`，用法提示与 `Main.testImpact` 对齐。
- **`workspace init` 已有清单先返回 `exists` 再扫描**（`Main.java`）：嵌套仓库清单用默认深度重复 `init` 不再误报「未发现 Java 子仓库」；`--force` 仍按 `--depth/--deep` 重新扫描。
- **HTTP `tools/call` 补齐参数边界校验**（`mcp/McpHttpEndpoint.java`）：`arguments` 非 JSON 对象返回 `isError=true` 中文错误；schema 声明 `type` 的可选参数拒绝 `null`；`items.type=string` 的数组拒绝数字/布尔/null 元素（字符串与逗号分隔字符串容错保留）。

### 测试
- 新增 `CommandSpecTest.missingOptionValueIsRejectedInsteadOfSilentlyIgnored`（6→8 中的 1 项）与 `testImpactSelectAcceptsAdvertisedOptions`。
- 新增 `WorkspaceTest.reinitNestedWorkspaceWithoutForceReportsExists`（13→14）。
- 新增 `CliCoverageTest.testImpactSelectAcceptsDepthLimitAndImplementationFlags`（5→6）：真实 CLI 运行 `test-impact select` 带 `--depth/--limit/--max-tokens/--include-implementations/--no-implementations` 成功，且 `explore ... --limit` 缺值报「缺少值」。
- 增强 `McpHttpEndpointTest`（3 组新断言：非对象 `arguments`、`files:[123]`、`mode:null` 均返回 `isError=true`）。
- 全量 **195 项，0 失败，0 跳过**（`PATH` 含 PortableGit 时 git 相关用例实际执行）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.19。

### 构建与发布校验
- `mvn test`：**195 项，0 失败，0 跳过**；`mvn -DskipTests package`：jar 40,576,695 B（md5 `e8c197944b2db69f7355240407156788`）。
- 发布 `dist/codegraph-mcp-0.8.19.zip` 与 `dist/codegraph-mcp-0.8.19-jre.zip`（sha256 见同目录 `.sha256` 与 `word/39`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.19；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.19`，10 ok）；缺值选项 `explore ... --limit` 报「选项 --limit 缺少值」退出码 2。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.19，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- CLI 缺值选项由「静默使用默认值」改为中文参数错误（退出码 2）；脚本如曾依赖 `--limit` 裸用需补值（`--coverage` 与 `--include-implementations` 的裸用保持不变）。
- `test-impact select` 现接受其用法提示中的全部选项；此前被白名单误拒的脚本可直接使用。
- `workspace init` 对已有清单且未传 `--force` 直接返回 `exists`（不再因默认深度不足报错）；重新扫描仍用 `--force`。
- HTTP `tools/call` 的 `arguments` 必须是 JSON 对象；可选参数显式传 `null` 或数组元素非字符串现在返回 `isError=true`（此前被静默容忍）。
- 仍未修限制：`GET /mcp` 无 SSE；FTS5 unicode61 无中文分词（靠 LIKE 兜底）；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.18] - 2026-12-29

v0.8.18 = **MCP 参数校验与 workspace 深度修复**：MCP Streamable HTTP 端 `tools/call` 此前不按 `inputSchema` 校验，未知参数、越界数值、非法枚举与小数整数被静默接受（而 stdio 由 MCP SDK 强制 `additionalProperties=false` / `required` / `enum` / `minimum` / `maximum`），两传输端口径不一致；`ToolArgs.intValue` 对 JSON `Number` 直接 `intValue()`，把 `8.5` 静默截断为 `8`、`2147483648` 环绕为负数（而字符串 `"8.5"` 在 v0.8.15 已正确拒绝）；`workspace init/status` 的 `--deep` 无条件覆盖显式 `--depth N`（如 `--depth 5 --deep` 被静默降为 3）。**191 项测试全绿（0 失败、0 跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复
- **HTTP `tools/call` 补齐 inputSchema 校验**（`mcp/McpHttpEndpoint.java`）：新增 `validateToolArguments`/`validateArgValue`，校验 `required`、`additionalProperties=false`、`enum`、整数范围（`minimum`/`maximum`）与基础类型（`integer`/`boolean`/`string`/`array`）；违规返回工具级 `isError=true` 与中文消息，与 stdio SDK 校验一致；保留 v0.8.15 的整数值字符串浮点与布尔字面量容错。
- **`ToolArgs.intValue` 统一 Number 与字符串口径**（`mcp/ToolArgs.java`）：`Number` 不再直接 `intValue()` 截断/环绕，改为与字符串同一条「整数或整数值浮点且在 int 范围内」路径；`8.5`、`NaN`、`Infinity`、`2147483648L` 均报中文参数错误，`8.0` 仍接受。
- **`workspace` 显式 `--depth` 优先于 `--deep`**（`Main.java`）：抽出 `workspaceDepth(a, def)` 供 `init`/`status` 共用；`--deep` 仅在未指定 `--depth` 时等价 3，显式 `--depth` 仍校验 1..5。

### 测试
- 新增 `ToolArgsTest.numberIntValueRejectsFractionalAndOverflow`（2→3）、`WorkspaceTest.explicitDepthOverridesDeepFlag`（12→13）；增强 `McpHttpEndpointTest.toolsListAndCallMatchStdioSemantics`（6 组非法参数 + 容错回归）→ 全量 **191 项，0 失败、0 跳过**（本机 git 可用，依赖 git 的用例均实跑）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.18。

### 构建与发布校验
- `mvn test`：**191 项全绿**；`mvn -DskipTests package`：jar 40,575,721 B（md5 `6d47ae2562452af9d6b0ca39b6320486`）。
- 发布 `dist/codegraph-mcp-0.8.18.zip` 与 `dist/codegraph-mcp-0.8.18-jre.zip`（sha256 见同目录 `.sha256` 与 `word/38`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.18；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`；`doctor` 示例仓库 `ok=true`。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.18，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- HTTP `tools/call` 参数不合规现在返回 `isError=true` + 中文错误（此前按 handler 容错静默接受或截断）；调用方需按 `tools/list` 的 `inputSchema` 传参。
- `ToolArgs.intValue` 对 JSON 小数整数（如 `8.5`）和越界数字改为报错（此前截断/环绕）；整数值浮点（如 `8.0`、`"8.0"`）仍接受。
- `workspace init/status` 同时传 `--deep` 与 `--depth N` 时以 `--depth N` 为准（此前 `--deep` 恒为 3）。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.17] - 2026-12-29

v0.8.17 = **MCP schema 与参数校验修复**：MCP `change-context` 工具 schema（stdio 与 Streamable HTTP 两处）缺少 `head` 属性，而 handler 会读取 `head`、CLI 也有 `--head`；stdio 端 `additionalProperties: false` 会直接拒绝带 `head` 的调用（HTTP 端可传但 schema 未声明）。`serve` 未传 `--port` 时 `PORT` 环境变量直接 `Integer.parseInt`，非数字/越界抛英文异常（与 `--port` 的中文范围校验不一致）。`Workspace.isExcluded` 对 `**/X` 模式依赖 JDK glob，而 Java glob 的 `**/` 要求后接 `/`，根目录下的 `X`（如根级 `Util.java`）匹配不到。**189 项测试全绿**（新增 2 项；14 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **MCP `change-context` schema 补 `head`**（`mcp/McpServerRunner.java`、`mcp/McpHttpEndpoint.java`）：两处工具定义均加入 `head`（string，默认 HEAD，仅 `base` 非空时生效），与 handler/CLI `--head` 对齐；stdio 端不再因 `additionalProperties=false` 拒绝 `head`。
- **`serve` 的 `PORT` 环境变量同口径校验**（`Main.java`）：新增 `servePortFromEnv`，空白缺省 7860，非空走 `CommandSpec.checkedInt("PORT", ..., 1, 65535)`，非整数/越界给中文参数错误（CLI 退出码 2）。
- **`**/X` 排除模式匹配根目录文件**（`graph/Workspace.java`）：`isExcluded` 抽出 `matchPattern`，对以 `**/` 开头的模式额外按去掉前导 `**/` 后的模式匹配一次，使 `**/Util.java`、`**/*.java` 同时覆盖根目录与任意子目录。

### 测试
- 新增 `WorkspaceTest.wildcardExclusionMatchesRootLevelFiles`（11→12）：`**/Util.java` 命中 `Util.java` 与 `demo/Util.java`，`**/*.java` 命中 `Util.java`，`**/Other.java` 不误伤。
- 新增 `CliCoverageTest.servePortFromEnvValidatesIntegersAndRange`（4→5）：空/空白→7860、`" 8080 "`→8080、`abc`/`99999`/`0` 抛含 `PORT` 的中文错误。
- 增强 `McpServerStdioTest`（schema 含 `head`；`change-context` 调用带 `head` 成功）与 `McpHttpEndpointTest`（tools/list 的 `change-context` schema 含 `head`）。
- 全量 **189 项，0 失败**（14 项按环境跳过：`ChangeContextServiceTest` 11 需 git、`MultiRepoAndWorktreeTest` 2、`ProjectIndexerTest` 1）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.17。

### 构建与发布校验
- `mvn test`：**189 项，0 失败**（14 项按环境跳过）；`mvn -DskipTests package`：jar 40,573,933 B（md5 `8ab5c60ddacced7957d9850e49dd4efd`）。
- 发布 `dist/codegraph-mcp-0.8.17.zip` 与 `dist/codegraph-mcp-0.8.17-jre.zip`（sha256 见同目录 `.sha256` 与 `word/37`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.17；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.17`，10 ok）。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.17，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- MCP `change-context` 现正式接受 `head` 参数（此前仅 CLI `--head` 可用；stdio 端传 `head` 会被 schema 校验拒绝）。
- `serve` 的 `PORT` 环境变量非法值由「原始英文异常/退出码 1」改为中文参数错误（退出码 2）；`--port` 显式传参仍优先。
- `**/X` 通配排除模式现在也匹配根目录下的 `X`（此前仅匹配子目录）；如需只排除子目录请写 `*/X` 或显式路径。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.16] - 2026-12-29

v0.8.16 = **CLI 参数口径与文档索引修复**：`CommandSpec` 对 `--include-implementations` 只认 `true`/`false`，与 `Args`/`Main.boolOption`/MCP `ToolArgs` 接受的 `1/0/yes/no/on/off` 不一致，`--include-implementations yes` 被 Args 收下却在校验阶段报错；`memory` 子命令未显式 `--db` 时固定用当前目录 `.codegraph/graph.db`，`--repo` 指向的仓库库被忽略（`memory add` 返回 `indexed=false`、`memory search` 退化为目录扫描）；`GraphStore.rebuildDocuments` 只用 UTF-8 读取 Markdown/ADR，GBK 编码文档抛 `MalformedInputException` 被静默跳过（`explore --mode docs` 检索不到）。**187 项测试全绿**（新增 3 项；14 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **`--include-implementations` 布尔字面量口径统一**（`cli/CommandSpec.java`）：校验改用 `true/false/1/0/yes/no/on/off`（trim+小写），与 `Args.BOOL_VALUES`、`Main.boolOption`、MCP `ToolArgs.boolValue` 一致；非法值仍报中文错误。
- **`memory` 默认库随 `--repo` 定位**（`Main.java`）：未显式 `--db` 时使用 `<repo>/.codegraph/graph.db`（未传 `--repo` 时仍为当前目录），与 `doctor` 口径一致；`memory add` 能正确重建仓库文档索引，`memory search` 直接走库内 documents。
- **文档索引读取回退 GBK**（`graph/GraphStore.java`）：`rebuildDocuments` 读取 Markdown/ADR 改用 `util/Text.read`（UTF-8 严格解码失败回退 GBK），GBK 编码的 README/docs/ADR 不再被静默跳过。

### 测试
- 新增 `CommandSpecTest.includeImplementationsAcceptsAllBooleanLiterals`（5→6）：`yes/YES/1/on/no/0/off/true/false` 与 `--include-implementations=on` 均通过校验，`maybe` 仍报错。
- 新增 `SearchAndDocsTest.memoryCommandsDefaultDbToRepoDirectory`（15→16）：索引到 `<repo>/.codegraph/graph.db` 后，`memory add --repo <repo>`（不传 `--db`）返回 `indexed=true`，`memory search` 命中 `adr:.codegraph/adr/0001-adr.md`。
- 新增 `SearchAndDocsTest.documentsIndexReadsGbkMarkdown`（16→17）：GBK 编码 `docs/guide.md` 在 `explore --mode docs` 中可检索到。
- 全量 **187 项，0 失败**（14 项按环境跳过：`ChangeContextServiceTest` 11 需 git、`MultiRepoAndWorktreeTest` 2、`ProjectIndexerTest` 1）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.16。

### 构建与发布校验
- `mvn test`：**187 项，0 失败**（14 项按环境跳过）；`mvn -DskipTests package`：jar 40,573,394 B（md5 `e0b364fc1857d9c28d2f7bdd485d3d0c`）。
- 发布 `dist/codegraph-mcp-0.8.16.zip` 与 `dist/codegraph-mcp-0.8.16-jre.zip`（sha256 见同目录 `.sha256` 与 `word/36`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.16；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.16`，10 ok）。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.16，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- `--include-implementations` 此前仅 `true/false` 通过校验，现接受 `1/0/yes/no/on/off`（与 `Args`/MCP 参数口径一致）；非法值仍报错。
- `memory` 未传 `--repo` 且未传 `--db` 时仍用当前目录 `.codegraph/graph.db`；显式 `--db` 始终优先。
- `rebuildDocuments` 的 GBK 回退只影响 Markdown/ADR 读取（写入仍为 UTF-8）；单文件仍限 256KB、正文截断 20000 字符、深度上限 8 层。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.15] - 2026-12-29

v0.8.15 = **MCP 参数容错与 ADR 规范化修复**：MCP `ToolArgs.boolValue` 用 `Boolean.parseBoolean` 解析字符串，`"yes"`/`"1"`/`"on"` 被静默判为 false（覆盖默认值）且非法值不报错；`ToolArgs.intValue` 注释声称容错浮点，但字符串 `"8.0"` 直接抛 `NumberFormatException`；`memory add` 标题含换行时只给 frontmatter 替换了 `\n`（正文 `# 标题` 仍跨行），`--symbols` 未去空白、保留空项。**184 项测试全绿**（新增 3 项；14 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **MCP `ToolArgs.boolValue` 按布尔字面量解析**（`mcp/ToolArgs.java`）：Boolean 直接返回；字符串 trim+小写后 `true/1/yes/on` → true、`false/0/no/off` → false，其它值抛中文 `IllegalArgumentException`（与 CLI `Args` 布尔旗标同口径）；缺省仍返回默认值。
- **MCP `ToolArgs.intValue` 接受整数值的字符串浮点**（`mcp/ToolArgs.java`）：`Integer.parseInt` 失败后尝试 `Double.parseDouble`，仅当有限、等于整数且落在 int 范围时返回 `(int) d`；`"8.5"`、`"x"` 抛中文参数错误。
- **`memory add` 标题与 `--symbols` 规范化**（`Main.java`）：标题先 `replaceAll("\\s*\\r?\\n\\s*", " ").trim()` 折叠换行（frontmatter 与 `# 标题` 一致）；`--symbols` 拆分后去空白、去空项，以 `", "` 连接写入 frontmatter，返回 JSON 的 `symbols` 数组使用同一规范化列表。

### 测试
- 新增 `ToolArgsTest`（2 项，`com.codegraph.mcp`）：`boolValueAcceptsCommonLiteralForms`（`yes`/`1`/`ON` → true，`off`/`0`/`No` → false，Boolean true、缺省默认值、`maybe` 抛错且消息含「布尔」）；`intValueAcceptsStringFloatAndRejectsFractional`（int/8.0/`" 7 "`/`"8.0"` → 8、缺省默认值，`"8.5"`/`"x"` 抛错）。
- 新增 `SearchAndDocsTest.memoryAddNormalizesTitleAndSymbols`（14→15）：标题含换行 + `--symbols " a , , b "`，输出 JSON 标题为「第一行 第二行」、无 `" a "`，ADR 文件含 `title: 第一行 第二行`、`# 第一行 第二行`、`symbols: a, b`。
- 全量 **184 项，0 失败**（14 项按环境跳过：`ChangeContextServiceTest` 11 需 git、`MultiRepoAndWorktreeTest` 2、`ProjectIndexerTest` 1）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.15。

### 构建与发布校验
- `mvn test`：**184 项，0 失败**（14 项按环境跳过）；`mvn -DskipTests package`：jar 40,572,993 B（md5 `5ddc75709d70b05324281d5a6b7b274c`）。
- 发布 `dist/codegraph-mcp-0.8.15.zip` 与 `dist/codegraph-mcp-0.8.15-jre.zip`（sha256 见同目录 `.sha256` 与 `word/35`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.15；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.15`，10 ok）。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.15，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- MCP `ToolArgs.boolValue` 对非法布尔字符串由「静默 false」改为抛参数错误（MCP 客户端会收到 `isError` 响应）；若模型习惯传 `"maybe"` 之类非布尔值需改为标准字面量。
- `ToolArgs.intValue` 只接受整数值的浮点（`"8.0"` → 8），小数 `"8.5"` 仍报错；Number 类型（如 8.9）仍按 `intValue()` 截断（沿用原行为）。
- `memory add` 标题换行折叠为单个空格；`--symbols` 去空白、去空项并统一以 `", "` 连接（frontmatter 与返回 JSON 一致）。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.14] - 2026-12-29

v0.8.14 = **ADR 编码与 workspace 状态修复**：`memory add --file`/`show`/`search`/`readAdrTitle` 只用 UTF-8 读取，GBK 编码的 ADR/笔记（Windows 常见）会抛 `MalformedInputException`；`workspace status` 的 `unlisted` 未排除 `excludes` 命中的仓库，会建议把故意排除的仓库 `add` 回来；`Workspace.withoutRepo(null, ...)` 与其它 helper 不一致会 NPE。**181 项测试全绿**（新增 2 项；14 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **`memory` 读取回退 GBK**（`Main.java`）：`add --file`、`show`、`search`（无库兜底）、`readAdrTitle` 改用 `util/Text.read`（UTF-8 严格解码失败回退 GBK，与源码读取同一口径）。
- **`workspace status` 排除已 `exclude` 仓库**（`Main.java`）：`unlisted` 循环加 `!Workspace.isExcluded(r.path(), excludes)`，被排除仓库不再出现在 `unlisted` 也不再提示 `add`。
- **`Workspace.withoutRepo` 容忍 null base**（`graph/Workspace.java`）：与 `withRepo`/`withExclude`/`withoutExclude` 一致，`base == null` 时返回空清单而非 NPE。

### 测试
- 新增 `SearchAndDocsTest.memoryReadsGbkEncodedAdrFiles`（13→14）：GBK 编码 `0001-gbk.md` 下 `memory list` 标题正确、`show` 内容正确、`search` 命中；`memory add --file <gbk.md>` 正常写入 `0002`。
- `WorkspaceTest.statusReportsUnlistedReposAndSuggestsAdd` 断言增强：`exclude appb` 后 `status` 不再有 `unlisted`，`unexclude` 后恢复；新增 `manifestHelpersTolerateNullBase`（10→11）。
- 全量 **181 项，0 失败**（14 项按环境跳过：`ChangeContextServiceTest` 11 需 git、`MultiRepoAndWorktreeTest` 2、`ProjectIndexerTest` 1）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.14。

### 构建与发布校验
- `mvn test`：**181 项，0 失败**（14 项按环境跳过）；`mvn -DskipTests package`：jar 40,572,047 B（md5 `b7578f50366089f5a0934d4f26e779c8`）。
- 发布 `dist/codegraph-mcp-0.8.14.zip` 与 `dist/codegraph-mcp-0.8.14-jre.zip`（sha256 见同目录 `.sha256` 与 `word/34`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.14；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.14`，10 ok）。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.14，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- GBK 回退仅用于 `memory` 的 ADR/markdown 读取；写入仍为 UTF-8；`documents` 表检索（有库）仍依赖索引时的文本。
- `workspace status` 的 `unlisted` 仍按 `--deep/--depth`（默认 2 层）扫描，只是不再把 `excludes` 命中的仓库算作未列入。
- `Workspace.withoutRepo(null, ...)` 为防御性修复，CLI 的 `workspace remove` 仍要求清单存在。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.13] - 2026-12-29

v0.8.13 = **记忆文件过滤与命令退出码修复**：`memory list`/`show`/`findAdr`/`add` 的 `.md` 过滤未要求普通文件（v0.8.11 只修了 `search`），名为 `*.md` 的目录会让 `memory show` 读目录抛 `IOException` 且参与 ADR 编号；`codegraph sync` 在 `reason=no-index/repo-missing/sync-failed` 时、`codegraph install` 在冲突 `ok=false` 时仍返回退出码 0，脚本/CI 无法感知失败。**179 项测试全绿**（新增 2 项；14 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **`memory` 子命令跳过非普通文件**（`Main.java`）：`add` 扫描最大编号、`list` 列举、`findAdr` 定位统一加 `Files.isRegularFile` 过滤（与 v0.8.11 的 `search` 一致）；目录不再出现在 `memory list`、不再占用 ADR 编号，`memory show <id>` 对目录返回「未找到 ADR」而非读取异常。
- **`sync` 失败退出码**（`Main.java`）：`reason` 以 `sync-failed` 开头或等于 `repo-missing`/`no-index` 时返回 1（此前恒为 0），与其它命令「业务失败返回非零」的口径一致。
- **`install` 冲突退出码**（`Main.java`）：结果 `ok=false`（如 `.mcp.json` 已有不同 codegraph 条目）时返回 1（与 `doctor` 的 `ok=false → 1` 一致）。

### 测试
- 新增 `SearchAndDocsTest.memoryListAndShowSkipDirectoriesNamedMd`（12→13）：`.codegraph/adr/0001-notes.md` 为目录、`0002-real.md` 为文件时，`memory list` 只含 0002、`memory show 0001` 抛「未找到 ADR」、`memory show 0002` 正常。
- 新增 `CliCoverageTest.syncFailureAndInstallConflictReturnNonZeroExitCode`（3→4）：空库 `sync` 返回 1；已有冲突 `.mcp.json` 的 `install` 返回 1。
- 全量 **179 项，0 失败**（14 项按环境跳过：`ChangeContextServiceTest` 11 需 git、`MultiRepoAndWorktreeTest` 2、`ProjectIndexerTest` 1）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.13。

### 构建与发布校验
- `mvn test`：**179 项，0 失败**（14 项按环境跳过）；`mvn -DskipTests package`：jar 40,571,786 B（md5 `e4c2e758eac5fb5cf38012f5f8b4942b`）。
- 发布 `dist/codegraph-mcp-0.8.13.zip` 与 `dist/codegraph-mcp-0.8.13-jre.zip`（sha256 见同目录 `.sha256` 与 `word/33`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.13；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.13`，10 ok）；空库 `sync` → `reason: no-index`、退出码 1。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.13，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- `memory` 无库兜底（`search`）仍只扫仓库根或 `.codegraph/adr` 一层；`memory list`/`show` 只认 `.codegraph/adr` 下普通 `.md` 文件。
- `sync` 的 `no-index`/`repo-missing` 返回 1 属口径收紧：此前依赖退出码 0 的脚本需改为读取 JSON 的 `reason`/`synced`。
- `install` 的 `ok=false` 仅冲突场景；`--dry-run` 不写文件仍返回 0（`ok=true`）。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.12] - 2026-12-29

v0.8.12 = **参数、workspace 路径与扫描口径修复**：`Args` 对布尔旗标 `--flag=true/false` 写法曾落入 options 被 `CommandSpec` 报「未知选项」；`workspace add` 只挡开头的 `..`，`group/../liba` 会写入永远匹配不到范围的清单条目；`SourceScanner` 与 `rebuildDocuments` 的跳过目录缺 `临时产物`（及 `.gradle/.vscode/.mvn`），在 workspace 根上单仓索引时会把 `临时产物` 下 scratch/基准仓库的 `.java`/`.md` 纳入图谱与文档。**177 项测试全绿**（新增 2 项 + 1 项断言增强；14 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **布尔旗标 `=value` 写法**（`cli/Args.java`）：`--compact=true`、`--html=false` 等此前按 `--key=value` 落入 options，随后 `CommandSpec.validate` 报「未知选项 --compact」；现对 `BOOLEAN_FLAGS` 解析布尔字面量（`true/false/1/0/yes/no/on/off`），真值加入 flags、假值忽略，其它值抛中文 `IllegalArgumentException`。
- **`workspace add` 中段 `..` 路径**（`Main.java`）：此前仅 `rel.startsWith("..")` 拦截开头的 `..`，`group/../group/liba` 可通过校验并写入含 `..` 的清单路径（`inScope` 前缀匹配永远不命中，仓库实际为空）；现检查任意路径段是否为 `..`。
- **跳过目录口径统一**（`indexer/SourceScanner.java`、`graph/GraphStore.java`）：`SourceScanner.SKIP_DIRS` 补 `临时产物`（与 `Workspace.SKIP_DIRS` 对齐）；`rebuildDocuments` 的 skip 集合补 `临时产物`、`.gradle`、`.vscode`、`.mvn`，避免单仓索引 workspace 根时把 `临时产物` 下 scratch/基准仓库的 `.java` 与 `.md` 计入图谱和文档。

### 测试
- 新增 `CommandSpecTest.booleanFlagsAcceptExplicitEqualsValues`（4→5）：`--compact=true`/`--no-source=1` 生效、`--html=false`/`--check=off` 不生效、`--compact=maybe` 报错。
- `WorkspaceTest.deepDiscoveryFindsNestedReposAndAddValidates` 断言增强：`workspace add group/../group/liba` 必须被拒且提示含 `..`（不新增测试方法）。
- 新增 `SearchAndDocsTest.scratchDirectoryIsExcludedFromIndexAndDocuments`（11→12）：`临时产物/scratch/demo` 下的 `Ghost.java` 与 `OLD-NOTES.md` 不被索引，`docs` 模式不命中 `LEGACYSENTINEL`。
- 全量 **177 项，0 失败**（14 项按环境跳过：`ChangeContextServiceTest` 11 需 git、`MultiRepoAndWorktreeTest` 2、`ProjectIndexerTest` 1）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.12。

### 构建与发布校验
- `mvn test`：**177 项，0 失败**（14 项按环境跳过）；`mvn -DskipTests package`：jar 40,571,417 B（md5 `a213ac990f8b6e590909c6889caa799a`）。
- 发布 `dist/codegraph-mcp-0.8.12.zip` 与 `dist/codegraph-mcp-0.8.12-jre.zip`（sha256 见同目录 `.sha256` 与 `word/32`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.12；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.12`，10 ok）。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.12，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- 布尔旗标 `--flag=value` 只接受布尔字面量；`--coverage` 等既作 flag 又作 option 的参数仍按原规则走 options（`--coverage=@stored` 有效）。
- `workspace add` 仍不折叠中间 `.` 段（`group/./liba` 由 `Path` 规范化后校验，但清单写入规范化前的 `rel`）；`exclude` 模式里的 `..` 不做拦截（仅用于前缀/glob 匹配，不产生路径解析）。
- `临时产物` 为项目约定目录名（与 `Workspace.SKIP_DIRS` 一致）；`SourceScanner` 仍不跳过 `.vscode`（`rebuildDocuments` 已跳过）；`rebuildDocuments` 深度上限仍为 8 层。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.11] - 2026-12-29

v0.8.11 = **静态托管与命令输出修复**：`handleStatic` 对 `getRequestURI().getPath()` 再次 `URLDecoder.decode`，把文件名里的 `+` 变成空格、把 `%2520` 二次解码导致 404；`memory search` 无库兜底用 `Files.list` 未关闭且对名为 `*.md` 的目录调用 `readString` 抛异常；`change-context --markdown` 的 `renderMarkdown` 就地按分数排序 `changedSymbols`，改变 JSON 输出顺序。**175 项测试全绿**（新增 3 项；14 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **静态托管路径二次解码**（`http/HttpServerRunner.java`）：`ex.getRequestURI().getPath()` 已完成一次 percent 解码，原实现再 `URLDecoder.decode(path, UTF_8)`，导致 `/a+b.html` 被解成 `a b.html`、`/pct%2520name.html` 被解成 `pct name.html` 而 404；现直接使用已解码的 `path`（`URLDecoder` 仅保留在 query 解析）。
- **`memory search` 无库兜底**（`Main.java`）：原 `for (Path f : (Files.isDirectory(adrDir) ? adrDir : repo))` 隐式打开的目录流从不关闭，且遍历到名为 `*.md` 的目录时 `Files.readString` 抛 `IOException` 使命令失败；现用 try-with-resources 关闭目录流并过滤 `Files::isRegularFile`，按文件名排序后读取。
- **`change-context --markdown` 改变 JSON 顺序**（`graph/ChangeContextService.java`）：`renderMarkdown` 曾对 `out` 里的 `changedSymbols` 列表就地 `sort`（按 score 降序），使带 `--markdown` 时 JSON 的 `changedSymbols` 顺序与非 markdown 调用不一致；现排序副本，JSON 顺序保持按文件/行号稳定，markdown 表格仍按分数优先。

### 测试
- 新增 `HttpServerRunnerTest.staticServesPlusAndPercentFileNamesLiterally`（7→8）：静态目录含 `a+b.html` 与 `pct%20name.html`，请求 `/a+b.html` 与 `/pct%2520name.html` 均 200。
- 新增 `SearchAndDocsTest.memorySearchWithoutDbSkipsDirectoriesNamedMd`（10→11）：仓库根含名为 `notes.md` 的目录与 `README.md`，无库 `memory search` 不崩溃并命中 `README.md`。
- 新增 `ChangeContextServiceTest.markdownRenderingDoesNotReorderChangedSymbols`（10→11）：同一 `--files` 调用 markdown 开关两种模式下 `changedSymbols` 的 key 序列一致。
- 全量 **175 项，0 失败**（14 项按环境跳过：`ChangeContextServiceTest` 11 需 git、`MultiRepoAndWorktreeTest` 2 与 `ProjectIndexerTest` 1 依赖可选环境；git 可用时 `ChangeContextServiceTest` 11/11 实跑通过）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.11。

### 构建与发布校验
- `mvn test`：**175 项，0 失败**（14 项按环境跳过）；`mvn -DskipTests package`：jar 40,570,693 B（md5 `d039808406af9a1137737f93dcce0631`）。
- 发布 `dist/codegraph-mcp-0.8.11.zip` 与 `dist/codegraph-mcp-0.8.11-jre.zip`（sha256 见同目录 `.sha256` 与 `word/31`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.11；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.11`，10 ok）。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.11，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- 静态托管仍只做 `normalize + startsWith(webDir)` 防穿越，不支持目录列表与自定义 MIME（未知后缀回退 `application/octet-stream`）；文件名含 `#`/`?` 需由客户端正常 percent-encode。
- `memory search` 无库兜底仍只扫仓库根（或 `.codegraph/adr`）一层，不递归子目录；有库时走 `documents` FTS/LIKE。
- `--markdown` 只影响 markdown 表格排序，不再改变 JSON；markdown 表格仍按分数降序展示（与 JSON 行号顺序可能不同）。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.10] - 2026-12-29

v0.8.10 = **子进程超时与覆盖率会话修复**：`Git.run` 与 `install` 的 java 版本探测此前先 `readAllBytes()` 再 `waitFor(timeout)`，读取阻塞导致超时形同虚设（git 等待凭据/锁、java 卡住时会永久挂起）；现改为独立读线程收集输出、主线程按超时等待并强制终止（同时避免大输出写满管道死锁）；`JaCoCoXml` 现在解析 `<sessioninfo id=...>` 填入 `Report.sessions`，`coverage import` / `test-impact publish` 输出新增 `sessions`。**172 项测试全绿**（新增 3 项：`GitTest` 2 + `InstallerTest` 1；13 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **子进程超时失效**（`util/Git.java`、`install/Installer.java`）：原实现 `p.getInputStream().readAllBytes()` 在 `waitFor(timeout)` 之前，`readAllBytes` 阻塞到进程退出/关闭流，超时分支永远不会命中；若 git 卡在凭据/索引锁或 `java -version` 挂起，`change-context`、`Git.available()` 与 `install` 都会无限等待。现抽出 `Git.runCommand(cmd, dir, timeoutMs)`（`run` 委托）与 `Installer.isVersionAtLeast21(cmd, timeoutMs)`（`isJavaVersionAtLeast21` 委托）：读线程 `transferTo` 到缓冲区，主线程 `waitFor(timeout)` 失败即 `destroyForcibly` 并返回超时/`false`，成功后再 `join` 读线程取输出。
- **JaCoCo `<sessioninfo>` 被忽略**（`coverage/JaCoCoXml.java`、`coverage/CoverageLoader.java`）：`Report.sessions` 字段此前声明但从未填充，解析结果恒为空；现读取根下 `<sessioninfo id=...>` 的非空 id，并在 `importFile` 摘要输出 `sessions`。

### 测试
- 新增 `GitTest`（2）：`collectsLargeOutputWithoutDeadlock`（20 万字节输出完整回收，验证并发读流）、`timeoutKillsHungProcessAndReturnsPromptly`（500ms 超时终止 30s 睡眠进程并返回「git 超时」）。
- `InstallerTest` 13 → **14**：`versionProbeHonorsTimeoutOnHungCommand`（挂起命令 500ms 超时返回 false，真实 `java -version` 判 21+ 为 true）。
- `JaCoCoCoverageTest` 断言增强：`Report.sessions()` 为 `["cli"]`、`coverage import` 摘要 `sessions` 为 `["cli"]`。
- 新增测试辅助子进程 `util/TestProcess`（`sleep`/`flood`）；全量 **172 项，0 失败**（13 项按环境跳过）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.10。

### 构建与发布校验
- `mvn test`：**172 项，0 失败**（13 项按环境跳过）；`mvn -DskipTests package`：jar 40,570,151 B（md5 `bc5cd3154280b617845ef3e10593fa7a`）。
- 发布 `dist/codegraph-mcp-0.8.10.zip` 与 `dist/codegraph-mcp-0.8.10-jre.zip`（sha256 见同目录 `.sha256` 与 `word/30`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.10；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（candidateCount 1）；`doctor` 示例仓库 `ok=true`（`version: 0.8.10`，10 ok）。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.10，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- `Git.run` 超时后返回 exitCode=-1、output 含「git 超时」，不包含被终止进程已输出的部分内容；被强制终止的子进程可能留下其自身派生的孙进程（Windows 上 `destroyForcibly` 只结束直接子进程）。
- 版本探测超时上限仍为 5 秒（与之前常量一致），只影响 `install` 判断是否回退当前 JVM 路径；超时按「不可用」处理并回退，可能给出 `javaWarning`。
- `sessions` 仅收集根下 `<sessioninfo>` 的非空 `id`，不解析 start/dump 时间戳；`coverage show`（库内摘要）不存会话信息。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.9] - 2026-12-29

v0.8.9 = **死代码可见性与报告字节数修复**：`dead-code` 对 public 成员/嵌套类型改为按最外层所属类型的可见性计算有效可见性（包级私有类里的 public 方法不再按 public 豁免，默认进入候选）；`report --html` 输出 JSON 的 `bytes` 字段改为 UTF-8 字节数（此前用 `String.length()` 字符数，中文页面明显偏小）。**169 项测试全绿**（新增 2 项回归；13 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **死代码漏报非 public 外部类中的 public 成员**（`analysis/AnalysisService.java`）：`deadCode` 原按符号自身修饰符判断 public（默认只计数不列候选，理由是被框架/外部模块调用）；但包级私有/私有外层类型里的 public 方法外部不可见，属于误豁免。现新增 `effectiveVisibility(s, byKey)`：沿 `parentKey` 向上取最外层非 public 类型可见性降级，类型与成员分支统一使用；被调用的成员（`incomingCalls`/`dispatch`/`anyIncoming`）仍正常豁免。
- **`report --html` 的 `bytes` 用字符数**（`Main.report`）：`Files.writeString` 写 UTF-8 但返回 `html.length()`，中文报告页字节数被低估；现按 `html.getBytes(StandardCharsets.UTF_8)` 一次写出并返回 `htmlBytes.length`，与实际文件大小一致。

### 测试
- `AnalysisServiceTest` 1 → **2**：`deadCodeUsesEnclosingTypeVisibilityForPublicMembers`（包级私有类 `Hidden` 的死 `public void unusedPub()` 进入默认候选；被调用的 `used()` 与 `Helper#run()` 不误报）。
- `CliCoverageTest` 2 → **3**：`reportHtmlBytesMatchUtf8FileSize`（`report --html --out` 的 `bytes` 等于文件实际 UTF-8 字节数）。
- 全量 **169 项，0 失败**（13 项按环境跳过）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.9。

### 构建与发布校验
- `mvn test`：**169 项，0 失败**（13 项按环境跳过）；`mvn -DskipTests package`：jar 40,568,015 B（md5 `f4c7df425780b8ca9fd2f1cb14e04386`）。
- 发布 `dist/codegraph-mcp-0.8.9.zip` 与 `dist/codegraph-mcp-0.8.9-jre.zip`（sha256 见同目录 `.sha256` 与 `word/29`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.9；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`；`doctor` 示例仓库 `ok=true`（`version: 0.8.9`）；`report --html --out` 的 `bytes`=22446 与文件大小一致。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.9，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- 有效可见性只看源码修饰符与外层类型，不感知运行期反射/框架注入；对于包级私有类中被框架反射调用的 public 方法，默认 `dead-code` 可能误报，可用 `--include-public` 对照或人工确认。
- 嵌套类型链上任一层非 public 即按最外层非 public 可见性计（例如 public 内部类位于包级私有外部类中按 package 处理）。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.8] - 2026-12-29

v0.8.8 = **编号与删除文件修复**：`memory add` 生成 ADR 编号改为已有最大编号 + 1，删除中间 ADR 后不再出现重复编号；`change-context` 的 git 差异 `--diff-filter` 补入 `D`，删除的 `.java` 文件不再被忽略（进入 `changedFiles`，未重新索引时旧符号作为整文件变更提示受影响面）。**167 项测试全绿**（新增 2 项回归；13 项按环境跳过，其中 git 相关 10 项在 git 可用时全部通过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **ADR 编号冲突**（`Main.memory`）：此前 `n = 现有 .md 文件数 + 1`，删除中间 ADR（如删 0001 后剩 0002、0003）再新增会生成 `0003-*.md` 与已有 0003 冲突，`memory show 0003` 结果不确定；现扫描目录取 4 位数字前缀最大值 + 1，并忽略非数字前缀文件。
- **`change-context` 忽略已删除的 `.java` 文件**（`graph/ChangeContextService.java`）：`git diff --name-only --diff-filter=ACMR` 排除 `D`，而代码里 `deleted` 标记与 markdown「文件已删除/未索引」渲染成为死代码；现改为 `ACMRD`（工作区与 `base...head` 两处），删除文件进入 `changedFiles`：未重新索引时旧符号按整文件变更参与影响面/测试分析，重新索引后无符号则标 `deleted=true`。

### 测试
- `SearchAndDocsTest` 9 → **10**：`memoryAdrIdsDoNotCollideAfterDeletion`（0001/0002/0003 后删除 0001，新 ADR 编号 0004 且唯一，`memory show 0004` 可读）。
- `ChangeContextServiceTest` 9 → **10**：`gitWorkingTreeReportsDeletedJavaFile`（删除 `util/Ids.java` 后工作区模式 `changedFiles` 含该文件、旧 `Ids` 符号进入 `changedSymbols`；已用 PortableGit 加入 PATH 实跑 10/10 通过）。
- 全量 **167 项，0 失败**（13 项按环境跳过）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.8。

### 构建与发布校验
- `mvn test`：**167 项，0 失败**（13 项按环境跳过）；`mvn -DskipTests package`：jar 40,567,636 B（md5 `3566b8f1b23e33c59b725a9c3196f034`）。
- 发布 `dist/codegraph-mcp-0.8.8.zip` 与 `dist/codegraph-mcp-0.8.8-jre.zip`（sha256 见同目录 `.sha256` 与 `word/28`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.8；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`；`doctor` 示例仓库 `ok=true`（`version: 0.8.8`，10 ok）。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.8，8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）。

### 披露
- `memory add` 仅识别 4 位数字前缀的 ADR 文件；手工改名的非 4 位前缀 `.md` 不参与编号（从 0001 起可能与其重名，建议保持默认命名）。超过 9999 条时 `%04d` 变 5 位，`memory list` 的 4 位截断显示会不准确（极端场景未处理）。
- `change-context` 含删除文件后，未重新索引时删除文件的旧符号会按「整文件变更」列出，可能高估影响面；建议删除后先 `codegraph index` 再跑 change-context（此时文件进入 `unindexedFiles` 并带 `deleted=true`）。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.7] - 2026-12-29

v0.8.7 = **参数解析与元数据健壮性修复**：`--html`/`--ci`/`--launcher`/`--http` 补入布尔旗标表，后接位置参数时不再被误当成选项值；`--include-implementations` 仅在下一参数是 true/false 等布尔值（或已有位置参数）时才消费，`callers --include-implementations com.acme.Foo#bar` 不再吞掉符号；损坏的 `repo_root` 元数据在 `explore` 源码读取、`change-context` 与 HTTP `/api/doctor` 中降级处理不再抛 `InvalidPathException` / 返回 400。**165 项测试全绿**（新增 3 项回归；12 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **布尔旗标漏表与可选值吞位置参数**（`cli/Args.java`）：`--html`、`--launcher`、`--ci`、`--http` 未在 `BOOLEAN_FLAGS` 中，当它们后面紧跟位置参数（如 `report --html out.md`）时被解析成选项值，`flag("html")` 为 false 或校验报未知选项；`--include-implementations` 作为可选值选项，在 `callers --include-implementations com.acme.Foo#bar` 中把符号吞成选项值导致校验失败。现 4 个旗标加入 `BOOLEAN_FLAGS`；`include-implementations` 仅当下一参数属于 `true/false/1/0/yes/no/on/off` 或已有位置参数时才作为选项值，否则按裸旗标（默认 true）处理，非法值（如 `callers a --include-implementations maybe`）仍被校验拒绝。
- **损坏 `repo_root` 元数据导致查询/变更上下文崩溃**（`graph/GraphQueryService.java`、`graph/ChangeContextService.java`）：`readSource`/`readMergedSource` 只捕获 `IOException`，`Path.of(repoRoot)` 抛出的 `InvalidPathException`（unchecked）会让 `explore`/`callers`/`impact` 等带源码切片直接失败；`changeContext` 的 `Path.of` 同样未保护。现源码读取捕获 `IOException | RuntimeException` 按无源码降级；`changeContext` 返回结构化 `error`（提示重新 `index --full`）。
- **HTTP `/api/doctor` 对损坏 `repo_root` 返回 400**（`http/HttpServerRunner.java`）：`store.getMeta("repo_root").map(Path::of)` 在元数据含非法路径字符时抛 `InvalidPathException`，被外层按 `IllegalArgumentException` 映射为 400；现新增 `safeRepoRoot()`（缺失/非法返回 null），交给 `Doctor.check` 返回 200 + `ok=false` + graph error，与 CLI `doctor` 口径一致。

### 测试
- `CommandSpecTest` 3 → **4**：`booleanFlagsAndOptionalValueDoNotSwallowPositionalArgs`（`report --html out.md`、`install --ci --launcher --repo demo`、`mcp --http --port 8765`、`callers --include-implementations com.acme.Foo#bar`、显式 `false` 与非法值拒绝）。
- `SearchAndDocsTest` 8 → **9**：`corruptRepoRootDoesNotBreakQueriesAndChangeContext`（损坏 `repo_root` 时 `explore` 仍返回匹配、`changeContext` 返回含 `repo_root` 的结构化错误）。
- `HttpServerRunnerTest` 7 → **8**：`doctorEndpointHandlesCorruptRepoRootMeta`（损坏 `repo_root` 时 `/api/doctor` 返回 200 且 `ok=false`）。
- 全量 **165 项，0 失败**（12 项按环境跳过）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.7。

### 构建与发布校验
- `mvn test`：**165 项，0 失败**（12 项按环境跳过）；`mvn -DskipTests package`：jar 40,567,201 B（md5 `ceabaaada7ccbaf71274f853ab8aef28`）。
- 发布 `dist/codegraph-mcp-0.8.7.zip` 与 `dist/codegraph-mcp-0.8.7-jre.zip`（sha256 见同目录 `.sha256` 与 `word/27`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.7；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`；`doctor` 示例仓库 `ok=true`（`version: 0.8.7`）。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.7，8 工具 + 技能资源 + 预算裁剪 + 参数校验）。

### 披露
- `--include-implementations` 的可选值语义：仅识别布尔字面量；无位置参数时 `callers --include-implementations maybe` 会把 `maybe` 当作符号参数（不再报非法值），有位置参数时（`callers a --include-implementations maybe`）仍报错；需要显式值请用 `--include-implementations=false` 或把符号放前面。
- 损坏 `repo_root` 的降级仅覆盖 `explore`/`change-context`/`/api/doctor`/CLI `doctor`；`watch`/`sync` 仍会按非法路径报错（需要重新索引修复元数据）。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.6] - 2026-12-29

v0.8.6 = **增量重建与自检健壮性修复**：SCIP 索引文件路径或内容（大小/mtime）变化时增量索引自动全量重建，`--full` 未传 `--scip` 时沿用库中记录不再回退 auto；LIKE 兜底片段定位与 SQLite LIKE 同口径（ASCII 大小写不敏感）；`doctor` 遇到损坏的 `repo_root` 元数据不再抛异常；`explore` 缺参用法补全 `--mode ...|fts|docs`，`workspace status` 用法/帮助补全 `--deep/--depth`。**162 项测试全绿**（新增 4 项回归；12 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **SCIP 索引变化未触发全量重建 / `--full` 丢失库中 SCIP 路径**（`indexer/ProjectIndexer.java`）：增量 SCIP 索引只对变更文件重算边，未变文件保留旧 SCIP 边；切换 `--scip` 文件或同一路径重新生成 `index.scip` 后旧边残留。新增元数据 `scip_sig`（规范绝对路径|大小|mtime），增量时与本次解析到的 `scipPath` 比较，不一致即升级全量重建并记日志；`scip_file` 解析改为显式 `--scip` > 库中记录 > `<repo>/index.scip`（不再区分是否 `--full`），`--full --resolver scip` 未传 `--scip` 时不再忽略库中路径回退 auto。
- **LIKE 兜底片段大小写不一致丢失 `[命中]` 标注**（`graph/GraphStore.java`）：SQLite LIKE 对 ASCII 大小写不敏感，但 `firstContained`/`excerpt` 用区分大小写的 `contains`/`indexOf`；查询 `ALCULATES` 命中 Javadoc `Calculates` 时片段退化为无标注头部。现新增 `indexOfIgnoreCase` 供两者使用（保留原文大小写高亮）。
- **`doctor` 对损坏 `repo_root` 元数据崩溃**（`install/Doctor.java`）：`repo_root` 含非法路径字符（如 Windows `<`）时 `Path.of` 抛 `InvalidPathException` 中断自检（仓库推断分支有 try/catch，`repoOk` 判断漏了）；现按目录不存在处理并给出 graph error。
- **用法提示遗漏**（`Main.java`）：`explore` 缺参错误用法补上 `--mode auto|symbol|flow|area|fts|docs`；`workspace` 错误用法与总帮助的 `status` 补上 `--deep`/`--depth 1..5`。

### 测试
- `PreciseResolverTest` 7 → **8**：`scipIndexChangeTriggersFullRebuildAndFullKeepsStoredFile`（同 SCIP 增量跳过；换路径全量重建并更新 `scip_file`/`scip_sig`；`--full` 无 `--scip` 沿用库中 SCIP；同路径 mtime 变化触发全量重建）。
- `SearchAndDocsTest` 7 → **8**：`likeFallbackSnippetIsCaseInsensitive`（`explore("ALCULATES", mode=docs)` 命中文档并给出 `[alculates]` 片段）。
- `DoctorTest` 6 → **7**：`malformedRepoRootMetaDoesNotCrashDoctor`（`repo_root` 非法路径 → 不抛异常、`ok=false`、`graph=error`）。
- `CliCoverageTest` 1 → **2**：`exploreUsageListsFtsDocsModes`（`Main.run("explore")` 报错含 `--mode auto|symbol|flow|area|fts|docs`）。
- 全量 **162 项，0 失败**（12 项按环境跳过）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.6。

### 构建与发布校验
- `mvn test`：**162 项，0 失败**（12 项按环境跳过）；`mvn -DskipTests package`：jar 40,566,544 B（md5 `2d85a3f419a60bfbe47d166acb3b95e7`）。
- 发布 `dist/codegraph-mcp-0.8.6.zip` 与 `dist/codegraph-mcp-0.8.6-jre.zip`（sha256 见同目录 `.sha256` 与 `word/26`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`codegraph version` = 0.8.6；`explore 'AX' --mode fts` 命中 `demo.Pay#tax(double)`（LIKE 大小写不敏感）；`explore '退款' --mode docs` 返回 `javadoc:demo.Pay` 与 `md:README.md` 并带 `[退款]` 片段；`doctor` 对示例仓库 `ok=true`（10 ok / 3 warn / 0 error）。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.6）。

### 披露
- SCIP 签名用路径+大小+mtime 判断（与新鲜度同口径），不读内容哈希；同一 mtime 与大小的原地改写不会被发现（scip-java 重新生成通常 mtime 变化）；SCIP 变化会触发一次全量重建（耗时等同 `--full`）。
- LIKE 兜底片段大小写不敏感定位（`regionMatches(true, ...)`）比 SQLite LIKE 的 ASCII-only 略宽（Unicode 大小写也能定位），不影响命中集合本身（仍由 SQL 决定）。
- `doctor` 仅修复 `repo_root` 非法路径；其他元数据损坏（如非数字计数）仍可能按默认值或报错。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.5] - 2026-12-29

v0.8.5 = **同步与检索修复（续）**：显式 `--classpath` 变化（新增/替换/清空）在增量索引时自动触发全量重建，未变文件不再保留旧解析边；`explore --mode fts` / `docs` 的 LIKE 兜底不再限于含汉字查询，FTS 无命中时任何非空查询都回退 LIKE 子串匹配（驼峰/英文子串如 `pplyTax`、`undin` 可命中）；Gradle Groovy map 写法依赖（`group:`/`name|module:`/`version:`）纳入 classpath 推断。**158 项测试全绿**（新增 3 项回归；12 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **classpath 变化未触发全量重建**（`indexer/ProjectIndexer.java`）：v0.8.4 把显式 `--classpath` 写入元数据 `classpath`，但增量 `indexOnce` 只比较 `resolver_mode`，未比较 `classpath`；显式 `--classpath` 新增/替换/清空后，未变文件沿用旧 classpath 解析出的旧边（新 jar 未参与解析）。现增量路径比较已存 `meta.classpath` 与本次 `classpathMetaValue(classpath)`，不一致即升级全量重建并记日志；抽出 `classpathMetaValue` 供写入与比较共用。
- **FTS 空结果兜底仅限汉字**（`graph/GraphStore.java`）：v0.8.3/v0.8.4 的 LIKE 兜底只在查询含汉字时触发；`unicode61` 不拆驼峰，`pplyTax`（`applyTax` 子串）、`undin`（`rounding` 子串）等 ASCII 子串在 `mode=fts` / `docs` 下 FTS 无命中却也不回退，直接返回空。现 `searchSymbolFts` / `searchDocuments` 在 FTS 命中为空且查询非空时一律回退到既有的逐词 AND LIKE 匹配（`likeSymbolHits` / `likeDocumentHits`），删除不再使用的 `containsHan`。
- **Gradle map 写法依赖未推断**（`indexer/ClasspathInference.java`）：`parseGradles` 只匹配 `'g:a:v'` 字符串坐标，Groovy 的 `implementation group: 'com.thirdparty', name: 'delta', version: '1.0.0'`（`module:` 亦可）被忽略。现新增 `GRADLE_MAP_DEP` 正则（支持 `implementation`/`api`/`compileOnly`/`runtimeOnly`/`testImplementation`/`testCompileOnly`/`testRuntimeOnly`/`annotationProcessor`/`kapt`），与 `GRADLE_DEP` 一同匹配。

### 测试
- `ProjectIndexerTest` 6 → **7**：`classpathChangeTriggersFullRebuild`（同 classpath 再索引 `filesUnchanged()>0`；换 classpath 后 `filesUnchanged()==0` 且 `filesIndexed()>0`；清空 classpath 同样触发全量重建）。
- `SearchAndDocsTest` 6 → **7**：`ftsFallsBackToSubstringForCamelCaseTokens`（`explore("pplyTax", mode=fts)` 命中 `applyTax`；`explore("undin", mode=docs)` 命中文档并给出 `[undin]` 片段）。
- `ClasspathInferenceTest` 9 → **10**：`gradleMapNotationDependenciesAreInferred`（`group/name/version` 与 `group/module/version` 两种 map 写法均被推断）。
- 全量 **158 项，0 失败**（12 项按环境跳过）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.5。

### 构建与发布校验
- `mvn test`：**158 项，0 失败**（12 项按环境跳过）；`mvn -DskipTests package`：jar 40,565,670 B（md5 `fb7abba91147466aca32cbffffba6535`）。
- 发布 `dist/codegraph-mcp-0.8.5.zip` 与 `dist/codegraph-mcp-0.8.5-jre.zip`（sha256 见同目录 `.sha256` 与 `word/25`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`explore 'ax' --mode fts` 命中 `demo.Pay#tax(double)`（FTS 空结果回退 LIKE 子串）；`explore '退款' --mode docs` 返回 `javadoc:demo.Pay` 与 `md:README.md` 并带 `[退款]` 片段；`codegraph version` = 0.8.5。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.5）。

### 披露
- FTS 空结果回退 LIKE 现在适用于任意非空查询（含英文/驼峰子串），无命中时对大库有全表 LIKE 扫描成本；FTS5 `unicode61` 分词本身未改，中文分词/trigram 仍需 Schema 变更评估。
- 显式 `--classpath` 变化会触发一次全量重建（耗时等同 `--full`），仅在元数据与本次传入不一致时发生。
- Gradle map 写法只支持 `group` + `name|module` + `version` 的顺序与字面量字符串，不支持变量/version catalog；`parseGradles` 仍只覆盖上述配置名。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.4] - 2026-12-29

v0.8.4 = **同步与 POM 解析修复**：显式 `--classpath` 写入图谱元数据并在自动同步/增量索引中沿用（不再在首次增量同步后丢失外部依赖 jar）；中文多词查询的 LIKE 兜底改为逐词 AND；pom 解析不再截断（超 32MB 才跳过并告警）并剥离 UTF-8 BOM；`explore` 的 usage 补全 `fts`/`docs`。**155 项测试全绿**（新增 4 项回归；12 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **自动同步丢失显式 classpath**（`indexer/ProjectIndexer.java`、`graph/FreshnessManager.java`）：`FreshnessManager.catchUp` 此前固定传 `List.of()` 作为 classpath，索引时通过 `--classpath` 指定的外部依赖 jar 在首次增量同步（`sync` / `watch` / MCP 自动同步）后即被丢弃，Solver/JDT 解析精度回退。现 `indexOnce` 把显式 classpath 写入元数据 `classpath`（绝对路径、`/` 分隔的 JSON 数组；为空则删除），`catchUp` 读取并原样传入；SCIP 文件路径沿用既有 `scip_file` 元数据逻辑不变。
- **中文多词查询兜底语义错误**（`graph/GraphStore.java`）：v0.8.3 的 LIKE 兜底把整个查询串当作单个子串匹配，`支付 退款` 这类空格分隔的多词查询（FTS 语义为逐词 AND）在中文子串场景下永远匹配不到。现 `likeSymbolHits` / `likeDocumentHits` 按与 `ftsQuery` 相同的词法拆分（ASCII 标识符 / 数字 / 连续汉字，最多 8 个、去重），逐词 AND（每个词需命中任一搜索列），片段定位到第一个命中的词。
- **pom 截断导致依赖静默丢失**（`indexer/ClasspathInference.java`）：超过旧 `MAX_POM_BYTES=512KB` 的 pom 被 `substring` 截断，截断后的 XML 非法、解析失败，整个 pom 的依赖（含 parent 的 properties/dependencyManagement）静默丢失。现不再截断：上限提升到 32MB，超过上限的 pom 明确告警并跳过（parent pom 同理）；读取时自动剥离 UTF-8 BOM（此前带 BOM 的 pom 会报 `Content is not allowed in prolog`，依赖全部丢失），Gradle 构建文件同样去 BOM。
- **`explore` usage 未列出 fts/docs**（`cli/CommandSpec.java`、`Main.java`、`GraphQueryService.java`）：帮助与命令规格只写 `--mode auto|flow|area|symbol`，而实际支持 `fts` / `docs`；现同步补全。

### 测试
- `FreshnessManagerTest` 5 → **6**：`autoSyncKeepsExplicitClasspath`（带 `--classpath extra.jar` 索引后改文件触发 `catchUp`，元数据 `classpath` 仍保留 `extra.jar`）。
- `SearchAndDocsTest` 5 → **6**：`chineseMultiTermQueriesRequireAllTerms`（`支付 退款` 命中 Javadoc 中的类、`支付 不存在的词` 无命中（AND 语义）、`退款 税费` 命中文档并带 `[退款]` 片段）。
- `ClasspathInferenceTest` 7 → **9**：`largePomIsParsedInsteadOfTruncated`（>1.8MB 注释填充的 pom 仍解析出依赖）、`pomWithUtf8BomIsParsed`（带 BOM 的 pom 正常解析）。
- 全量 **155 项，0 失败**（12 项按环境跳过）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.4。

### 构建与发布校验
- `mvn test`：**155 项，0 失败**（12 项按环境跳过）；`mvn -DskipTests package`：jar 40,565,259 B（md5 `727f615fdbdb9fdaf466c949f41f4319`）。
- 发布 `dist/codegraph-mcp-0.8.4.zip` 与 `dist/codegraph-mcp-0.8.4-jre.zip`（sha256 见同目录 `.sha256` 与 `word/24`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致。
- CLI 冒烟：`explore '支付 退款' --mode fts` → `demo.Pay` + `[支付]` 片段；`explore '支付 不存在的词' --mode fts` → `candidateCount: 0`、`matches: []`。
- `scripts/mcp_probe.py`：**PROBE OK**（server version 0.8.4）。

### 披露
- 元数据 `classpath` 只记录显式 `--classpath`；自动推断（pom/gradle/lib）每次索引/同步重新计算，不落库。
- 若用户改用手动 `index` 且不再传 `--classpath`，元数据会被清空（视为显式重置）。
- 中文多词 LIKE 兜底仍只在 FTS 无命中且查询含汉字时触发，逐词 AND 最多取 8 个词。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.3] - 2026-12-29

v0.8.3 = **检索与推断修复**：Gradle 多模块仓库的 classpath 推断补全子模块 `build.gradle(.kts)`；`readPackage` 不再受 4KB 头部限制（长注释后的 `package` 正确识别源码根）；`explore mode=fts` / `docs` 中文子串无 FTS 命中时用 LIKE 兜底；`workspace status` 的 `unlisted` 支持 `--deep` / `--depth 1..5`；仓库 `lib/` jar 上限按总量 400 生效并告警。**151 项测试全绿**（新增 4 项回归；12 项按环境跳过），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **Gradle 多模块 classpath 推断**（`indexer/ClasspathInference.java`）：`parseGradles` 此前只读仓库根目录的 `build.gradle` / `build.gradle.kts`，多模块 Gradle 仓库子模块声明的依赖全部丢失（Maven 侧 `parsePoms` 一直递归 ≤8 层）。现改为递归扫描仓库内所有 `build.gradle(.kts)`（深度 ≤ 8，跳过 `build/`、`target/`、`node_modules/`、`.git/`、`.gradle/`，上限 1024 个文件），与 Maven 口径对齐。
- **长注释头导致源码根误判**（`indexer/SolverContext.java`）：`readPackage` 此前只读取文件前 4KB；版权头/生成注释超过 4KB 时读不到 `package`，`detectSourceRoots` 退化为把文件所在包目录当源码根（如 `src/main/java/demo`），导致 Solver/JDT 按错误 sourcepath 解析失败。现按行流式扫描并剥离 `//` 与 `/* */` 注释，直到读到 `package` 或顶层类型声明（默认包）为止，不再受头部长度限制。
- **中文子串 FTS 检索兜底**（`graph/GraphStore.java`）：FTS5 `unicode61` 把连续汉字当作单个 token（`支付` 匹配不到 `支付订单`），`explore --mode fts` 与 `--mode docs` 返回空。现当 FTS 无命中且查询含汉字时，对符号（name/qualified_name/signature/javadoc）与文档（title/content）用 LIKE 做子串兜底，并生成带 `[命中]` 标记的 `snippet`；ASCII 查询仍走原 FTS 路径。
- **`workspace status --deep/--depth`**（`Main.java`、`cli/CommandSpec.java`）：`unlisted` 此前固定只扫 2 层，3 层及以上嵌套仓库永远检测不到。现默认仍为 2 层，新增 `--deep`（等价 3）与 `--depth 1..5`（越界报错），与 `workspace init` 参数口径一致。
- **`lib/` jar 总量上限一致**（`indexer/SolverContext.java`）：`collectJars` 此前按「每个目录各取 400」限流，`detectRepoClasspath` 却只告警「仅取前 400 个」而未真正截断；现上限按 `jars` 总集合大小生效并仅在确实截断时告警，显式 `--classpath` 目录不受自动上限约束，推断 jar 被上限跳过时也会告警。

### 测试
- `ClasspathInferenceTest` 5 → **7**：`gradleSubprojectDependenciesAreInferred`（`app/build.gradle` 的依赖被推断，`build/tmp/build.gradle` 被忽略）、`longHeaderDoesNotMisdetectSourceRoot`（>4KB 注释头后 `package demo;` 仍得到 `src/main/java` 源码根）。
- `SearchAndDocsTest` 4 → **5**：`ftsAndDocsFallBackToLikeForChineseSubstrings`（`支付` 经 FTS 兜底命中 Javadoc 所在类、`退款` 命中文档并给出 `[退款]` 片段、ASCII `applyTax` 仍走 FTS）。
- `WorkspaceTest` 9 → **10**：`statusDeepFindsNestedUnlistedRepos`（默认 2 层不报 3 层仓库、`--deep` 发现、`--depth 9` 报错）。
- 全量 **151 项，0 失败**（12 项按环境跳过）；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.3。

### 实测
- CLI 冒烟（`临时产物/scratch/v083-smoke/`）：含中文 Javadoc「支付订单计价：处理退款与税费计算。」与中文 README 的仓库 `--resolver jdt` 索引后，`explore 支付 --mode fts` 返回 `demo.Pay`、snippet `[支付]订单计价：处理退款与税费计算。`；`explore 退款 --mode docs` 返回 `javadoc:demo.Pay` 与 `md:README.md` 两条并带 `[退款]` 片段；`fixtures/shop --resolver jdt` 仍 53 边 / 2 未解析。
- `codegraph version` = 0.8.3；jar 40,563,222 B（md5 `a395188487b547de4a68e521d277b2a6`）。

### 构建与发布校验
- `mvn test`：**151 项，0 失败**（12 项按环境跳过）；`mvn -DskipTests package`：jar 40,563,222 B。
- 发布 `dist/codegraph-mcp-0.8.3.zip` 与 `dist/codegraph-mcp-0.8.3-jre.zip`（sha256 见同目录 `.sha256` 与 `word/23`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致；jre 包 runtime 52,921,605 B、自带 runtime 启动 `version` 199 ms。
- `scripts/mcp_probe.py`：**PROBE OK**（8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow；server version 0.8.3）。

### 披露
- 中文 FTS 兜底只在 FTS 无命中时触发（LIKE 全表扫描，大库下比 FTS 慢）；FTS5 `unicode61` 分词本身未改，中文分词/trigram 仍需 Schema 变更评估。
- `workspace status.unlisted` 默认仍只扫 2 层（保持既有行为），更深嵌套需显式 `--deep`/`--depth N`。
- 仍未修限制：`GET /mcp` 无 SSE；跨仓冲突类型按 FQN 引用时 canonical 优先；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.2] - 2026-12-28

v0.8.2 = **缺陷修复**：`SolverContext` 自动 classpath 上限由 64 对齐到 `ClasspathInference` 的 400（不再静默截断推断出的依赖 jar）；`doctor` 对「有文件但 0 符号（全部解析失败）」的图谱改判 `error` / `ok=false`（与空图谱口径一致）。**147 项测试全绿**（新增 2 项回归），Schema 仍 v5，无新命令/表结构变更。

### 修复
- **`SolverContext.MAX_AUTO_CLASSPATH` 64 → 400**（`indexer/SolverContext.java`）：`ClasspathInference.MAX_JARS=400` 推断出的 jar 此前在 `prepareInputs` 循环里只保留前 64 个（且 `collectJars` 仓库 `lib/` 扫描也限 64），依赖较多的仓库（如预取依赖的 Hutool 恰好命中 64）被静默截断导致不必要的 `METHOD_NOT_FOUND` / `TYPE_NOT_IN_GRAPH`。上限与 `MAX_JARS` 对齐后不再截断（显式 `--classpath` 仍可继续追加）；实测 Hutool 预取 `jdt` 的 `classpathEntries` 106 → 144、未解析 **1,627 → 1,557（−70）**、边数 42,335 不变；Sa-Token（推断未触及 64）口径不变。
- **`Doctor` 空图谱判定**（`install/Doctor.java`）：此前仅 `st.files()==0` 判 `error`，「有 `.java` 但全部解析失败、0 符号 / 0 边」只给 `warn` 且顶层 `ok=true`；现 `st.files()==0 || st.symbols()==0` 一律 `graph=error`（消息含文件数/符号数/边数与解析失败数）+ `ok=false`，自动化可据此拦住坏图谱。

### 测试
- `ClasspathInferenceTest.solverInputsKeepMoreThan64InferredJars`：伪造本地 Maven 仓 80 个 jar + 80 条依赖的 pom，断言 `SolverContext.prepareInputs(...).jars()` 为 80（修复前为 64）。
- `DoctorTest.allParseFailuresMakeDoctorFail`：1 个语法错误的 `.java` 建索引后断言 `ok=false`、`graph=error` 且消息含「图谱为空」与「解析失败」。
- **147 项测试全绿**；页面文案 0.8.2 / 147 项测试；发布包 `dist/codegraph-mcp-0.8.2.zip` 与 `-jre.zip`。

### 披露
- classpath 上限放宽到 400 后，超多依赖仓库的 JDT/Solver 初始化与索引耗时可能相应增加；如只需限定依赖请用 `--classpath`。
- 仍未修的限制：FTS5 unicode61 无中文分词（需 Schema 变更评估 trigram）；`GET /mcp` 无 SSE；M-14 的 GLM-4.7-Flash 多轮 Agent A/B 待 `ZHIPUAI_API_KEY`。

## [0.8.1] - 2026-12-28

v0.8.1 = **v0.8.0 披露限制修复**：JDT varargs 覆写参数按组件类型与符号 key 对齐、JDT 使用全部源码根（Symbol Solver 仍限 128）、Lombok 判定结果复用不再全仓重复扫描。**145 项测试（0 失败；12 项按环境跳过）**，Schema 仍 v5，无新命令/表结构变更。

### 修复
- **varargs 覆写口径**：`JdtResolver.paramSimples` 对 `IMethodBinding.isVarargs()` 方法的最后一个形参取数组元素类型（`String[]` → `String`），实现方法与祖先方法两端一致；同名重载（`run(String...)` + `run(int)`）下 `findMethodByParams` 不再因 `String[]` 无法匹配而丢失 `DISPATCHES_TO`（修复前该边退化为结构级兜底）。
- **源码根上限**：`SolverContext` 拆分 `MAX_DETECTED_ROOTS=1024` 与 `MAX_SOLVER_ROOTS=128`；`prepareInputs` 保留全部源码根，`fromInputs` 构建 Solver 时仍只取前 128 个并告警；`--resolver jdt` 完整接管使用全部根（Sa-Token 128 → 131）。
- **Lombok 重复扫描**：`ProjectIndexer` 的 `resolveCallsWithSolver` 复用已计算的 `jdtTakeover`（Lombok 仓库为 false），不再对全仓源码执行第二次 `usesLombok`（Hutool 2,277 文件少一遍读取）。

### 测试
- `JdtTypeBindingTest` 4 → **6**：`jdtVarargsOverrideMatchesComponentTypeKeys`（`Runner#run(String...)` 与 `run(int)` 两条覆写均 EXACT/jdt）、`jdtUsesAllSourceRootsBeyondSolverCap`（131 个源码根全部进入 JDT，跨 128 根后的 `REFERENCES_TYPE` 仍 EXACT/jdt）。
- 全量 **145 项（0 失败；12 项按环境跳过）**；`BenchTest` 版本断言与 `mcp_probe.py` 同步 0.8.1。

### 基准（同机旧/新 jar 对照）
| 仓库 / 模式 | 0.8.0 旧 jar | 0.8.1 新 jar | 文件 | 符号 | 边 | 未解析 | `precise.sourceRoots` |
|---|---:|---:|---:|---:|---:|---:|---:|
| Sa-Token `jdt` | 18.3 s | **17.8 s** | 1,034 | 6,647 | 11,767 | 3,930 | 128 → **131** |
| Hutool `jdt`（Lombok，m2-hutool） | 273.0 s | 272.3 s | 2,277 | 26,945 | 42,335 | 1,627 | 42 |

- Sa-Token 的 `edgesByTier` / `edgesByResolver` 与旧 jar 完全一致（EXACT 10,528 / HEURISTIC 99 / INFERRED 1,115 / NAME_ONLY 25；jdt 10,496 / java-ast 1,271），修复只解除人为截断，不改变边口径；耗时差在机器波动范围内。
- Hutool 为 Lombok 仓库，仍 `solver=enabled`（`refFacts/overrideFacts=0`），旧/新 jar 边数与未解析完全一致（42,335 / 1,627），耗时 273.0 s vs 272.3 s；本机本轮明显慢于 v0.8.0 记录的 169.1 s（磁盘缓存/负载），但旧/新 jar 同条件对照一致，说明无性能回退。详见 `word/21`。

### 构建与发布校验
- `mvn test`：**145 项，0 失败**（12 项按环境跳过）；`mvn -DskipTests package`：jar 40,560,078 B，`codegraph version` = 0.8.1。
- 发布 `dist/codegraph-mcp-0.8.1.zip` 与 `dist/codegraph-mcp-0.8.1-jre.zip`（sha256 见同目录 `.sha256` 与 `word/21`）；`testzip()` None、中文文件名 UTF-8 标志 OK、包内 jar MD5 与磁盘一致；jre 包用自带 runtime 启动 342 ms。
- `scripts/mcp_probe.py`：**PROBE OK**（8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow；server version 0.8.1）。

### 披露
- Sa-Token 源码根实际为 131 个，仍有约 286 个文件因外部依赖缺失无 JDT 事实，退回 AST 简单名解析（INFERRED）；补齐 classpath 可改善。
- classpath 自动推断仍受 64 jar 上限约束（Hutool 预取仓命中上限），本版未调整。
- Hutool 等 Lombok 仓库仍保留 Solver（JDT 无注解处理），本版只省去一次全仓扫描，不改变 `solver=enabled` 路径的主要耗时与精度。
- 保留项：M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.8.0] - 2026-12-28

v0.8.0 = **M-10 完整接管**：`--resolver jdt` 下无 Lombok 的仓库不再初始化 Symbol Solver——继承 / 调用 / 类型引用（`REFERENCES_TYPE`）/ 覆写分发（`DISPATCHES_TO`）四类事实全部由一次 JDT 批量绑定解析给出；使用 Lombok 的仓库保留 Solver 兜底。**143 个测试全绿**，Schema 仍 v5，无新增表/命令。

### 新增 / 变更
- **输入发现与 Solver 初始化解耦**：`SolverContext` 拆分出 `Inputs`（源码根 + classpath jar/目录 + 条目）与 `prepareInputs/fromInputs`；`create` 保持原语义。`ProjectIndexer` 先准备输入，JDT 模式直接用它初始化 `JdtResolver`，不再构建 `JavaSymbolSolver` 与各类 TypeSolver。
- **JDT 类型引用事实（`JdtResolver.RefFact` / `refFacts`）**：Collector 在 `FieldDeclaration`、`MethodDeclaration`（返回/throws/类型参数上界）、`SingleVariableDeclaration`、局部变量/for 初始化、`CastExpression`、`InstanceofExpression`、`TypeLiteral`、`ArrayCreation`、`ClassInstanceCreation` 等处记录引用类型（递归展开数组元素、通配符边界、捕获类型、泛型实参；父类型的泛型实参也计入）；仅保留 `isFromSource()` 的仓库内类型（外部类型静默）；project 索引器改为按 owner/target 去重后生成 `REFERENCES_TYPE`（EXACT/jdt）。无事实文件退回 AST 简单名解析（INFERRED、不记 `TYPE_NOT_IN_GRAPH`）。
- **JDT 覆写事实（`JdtResolver.OverrideFact` / `overrideFacts`）**：对每个非 static/private 方法，沿**仓库内**祖先类型（`isFromSource()` 剪枝）用 `IMethodBinding.overrides/isSubsignature` 判定覆写/实现，产出 `DISPATCHES_TO`（EXACT/jdt，line 取实现方法声明行以便与结构级兜底边按唯一索引去重）；祖先方法按类型缓存、祖先列表按 owner 缓存，避免重复绑定解析。
- **Lombok 路径保留 Solver**：`LombokSupport.usesLombok` 为真时 `precise.solver="enabled"`（Solver 负责合成成员调用、类型引用与覆写），JDT 仅收集调用/继承事实（`create(..., extraFacts=false)` 跳过 ref/override 收集）；非 Lombok 时 `precise.solver="skipped"`。JDT 初始化失败回退 `auto`（需 Solver）或 `fast` 并写 `precise.fallback`。
- **`precise` 输出**：`tool/parsedFiles/callFacts/typeFacts/refFacts/overrideFacts/solver/batchParse/sourceRoots/classpathEntries`；`--help` 与技能资源同步。
- 修复：JDT Collector owner 栈改用 `LinkedList`（允许压入 null 归属外层类型；`ArrayDeque` 不允许 null 导致大量文件 NPE）；单文件遍历异常改为只清空该文件事实，不再中止整批 `createASTs`（此前异常会让未入缓存的文件逐一懒解析，单文件环境初始化约 6.7 s）。

### 基准与实测（本机，`CODEGRAPH_M2_REPOSITORY` 已设）

| 仓库 / 模式 | 文件 | 符号 | 边 | 未解析 | 耗时 | 备注 |
|---|---:|---:|---:|---:|---:|---|
| Sa-Token `auto` | 1,034 | 6,647 | 11,983 | 2,527 | 88.8 s | 与 v0.5.2 基线一致（11,983 / 2,527） |
| Sa-Token `jdt`（v0.8.0 接管） | 1,034 | 6,647 | 11,767 | 3,930 | **22.3 s** | `solver=skipped`；v0.7.1 基线 11,782 / 3,934 / 55.7 s（**约 2.5×**；auto 对比约 **4.0×**） |
| Hutool `jdt`（缺依赖口径） | 2,277 | 26,945 | 42,344 | 9,182 | 163.6 s | Lombok → `solver=enabled`；v0.5.2 缺依赖基线 42,357 / 9,192 / 158.2 s |
| Hutool `jdt`（预取 m2-hutool） | 2,277 | 26,945 | 42,335 | 1,627 | 169.1 s | `solver=enabled`；v0.7.1 基线 42,344 / 1,622 / 170.0 s（−9 边 / +5 未解析，约 −0.02%） |
| 自身工程 `auto` | 104 | 2,235 | 6,173 | 57 | 13.2 s | 含新增测试后规模增长（v0.7.1 为 89 文件/5,565 边） |
| 自身工程 `jdt` | 104 | 2,235 | 6,173 | 9 | 23.3 s | 与 auto 边数一致；因测试源码含 Lombok 样例被判定 `solver=enabled`（未触发接管） |
| fixtures/shop `auto` / `jdt` | 10 | 44 | 53 / 53 | 一致 | — | 全部 EXACT；jdt 53 边全为 `resolver=jdt` |

### 测试
- `JdtTypeBindingTest` 2 → **4**：`jdtTakeoverCoversTypeRefsAndDispatchWithoutSolver`（无 Lombok → `solver=skipped`、`refFacts/overrideFacts>0`、全部边 EXACT 且 `resolver=jdt` 无 symbol-solver；`Worker→Helper`/`App→Runner` 的 `REFERENCES_TYPE`、`Runner#run()→Worker#run()` 的 `DISPATCHES_TO`、`Worker#run()→Helper#help()` 与 `App#go()→Runner#run()` 的 `CALLS` 均为 `EXACT/jdt`）；`lombokRepoKeepsSolverUnderJdt`（Lombok 仓库 `solver=enabled`，`User#setName(String)` 合成 setter 调用为 EXACT）。
- **143 个测试全绿**（原 141 + 2）；`PreciseResolverTest.jdtResolverProducesExactEdges` 在无 Solver 下仍为 53 边全 EXACT（jdt+solver=53）；页面文案 0.8.0 / 143 项测试；发布包 `dist/codegraph-mcp-0.8.0.zip` 与 `-jre.zip`。

### 披露
- Sa-Token 与 v0.7.1 基线相比：边数 −15（11,767 vs 11,782，约 −0.13%）、未解析 −4（3,930 vs 3,934），来自 JDT 与 Solver 在少量类型引用/泛型覆写上的口径差异；`exactRatio` 89.5%（与 JDT 模式下调用事实缺失时的启发式兜底口径一致）。
- Hutool 使用 Lombok，仍走 `solver=enabled`（JDT 无注解处理），本版未提速（预取口径 42,335 边 / 1,627 未解析 / 169.1 s，与 v0.7.1 基线基本一致，见 `word/20` §4）。
- 仍保留的限制：`sourceRoots` 上限 128（Sa-Token 134 模块仅前 128 个源码根进入 sourcepath，其中 286 个绑定失败文件退回简单名解析）；varargs 覆写可能依赖结构级兜底；SCIP 模式仍以 Solver 为回退。
- 保留项：M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`。

## [0.7.4] - 2026-12-28

v0.7.4 = **workspace 收尾**：`workspace init` 支持递归发现嵌套仓库（`--deep` / `--depth 1..5`），`workspace add` 增加仓库合法性与路径重叠校验（`--force` 跳过类型校验），`workspace status` 报告未列入清单的 Java 仓库（`unlisted`）。**141 个测试全绿**，Schema 仍 v5，无解析器变更。

### 新增 / 变更
- **嵌套仓库自动发现**：`Workspace.discover(root, depth)` 按相对层级递归扫描（`depth=1` 等价原行为，只扫直接子目录；`--deep` 等价 `--depth 3`；上限 5）：遇到「像 Java 仓库」的目录（`pom.xml`/`build.gradle(.kts)`/`src/main/java`/浅层 `.java`）即记录为仓库并**停止向下深入**（其子目录视为该仓库内部，如 Maven 模块），不像仓库的分组目录继续下探；跳过隐藏目录与 `target/build/out/dist/node_modules/.git/.codegraph/临时产物`；展示名取末段目录名，重名时退化为相对路径。`workspace init` 输出新增 `depth`；空发现报错提示 `--deep/--depth`。
- **`workspace add` 校验**：目录必须像 Java 仓库（`Workspace.isRepoDir`，`--force` 可跳过）；拒绝 `.`（workspace 根，提示改指定子目录）、绝对路径与 `..`（原有）；拒绝与清单已有仓库路径重叠（`rel` 在已有仓库内或包含已有仓库，提示先 `workspace remove`）；已在清单中的仓库仍返回 `exists`。
- **`workspace status` 的 `unlisted`**：浅层（2 层）扫描发现但未列入清单的 Java 仓库，输出 `unlisted:[{name,path}]` 与 `hint`（建议 `workspace add <path>` 或 `workspace init --deep --force`）；无未列入仓库时不输出该字段。
- CLI：`Args.BOOLEAN_FLAGS` 增加 `deep`；`CommandSpec.workspace` 允许 `--depth`/`--deep`/`--force`；`Main` 用法/`--help` 同步。

### 测试
- `WorkspaceTest` 7 → **9**：`deepDiscoveryFindsNestedReposAndAddValidates`（默认 init 报错含 `--deep`；`--deep` 发现 `group/liba`、`group/appb`、`deep/a/b` 共 3 个并输出 `depth=3`；`--depth 2 --force` 只发现 2 个；`--depth 9` 报错；add 拒绝非 Java 目录/`.`/与 `group/liba` 重叠的 `group/liba/sub`、已存在返回 `exists`、`--force` 允许加入 `notes`）；`statusReportsUnlistedReposAndSuggestsAdd`（init 后新增 `appb` → `unlisted` 含 appb 且 `hint` 提示；`add` 后无 `unlisted`）。
- **141 个测试全绿**（原 139 + 2）；页面文案 0.7.4 / 141 项测试；发布包 `dist/codegraph-mcp-0.7.4.zip` 与 `dist/codegraph-mcp-0.7.4-jre.zip`。

### 披露
- `Workspace.isRepoDir` 对「无构建标记且浅层 ≤2 层无 `.java`」的仓库布局（如 `java/demo/Foo.java`）仍识别不到；深层扫描遇到不可读目录会跳过该子树；`--deep` 深度上限 5。
- `workspace add --force` 仅跳过 Java 仓库类型校验，不跳过路径重叠校验；`status` 的 `unlisted` 只扫描 2 层（更深嵌套需 `workspace init --deep --depth N --force` 或 `add`）。
- 保留项：M-14 的 GLM-4.7-Flash 多轮 Agent A/B（需 `ZHIPUAI_API_KEY`）、M-10 完整接管（JDT 取代 Solver 主线）。

## [0.7.3] - 2026-12-28

v0.7.3 = **跨仓冲突符号命名空间隔离**：同一 FQN 被多个清单仓库声明时，按清单顺序首个声明仓库保留原名（canonical），其余仓库的该类型及其成员/嵌套类型改写为 `<repo>::<key>`；边、未解析引用、外部父类型、注解与 `qualified_name` 按文件所属仓库同步改写；隔离集合变化时增量索引自动升级为全量重建。**139 个测试全绿**，Schema 仍 v5。

### 新增 / 变更
- **隔离规则（`SymbolScoper`，新）**：`SymbolScoper.build(manifest, unchanged, parsed)` 汇总全图符号（未变更文件已有符号 + 本次解析符号，已带前缀的自动归一为 base key）；同一 base key 的声明仓库数 ≥2 即冲突：清单 `repos` 顺序最早的仓库为 `canonical`（保留原名），其余仓库写入 seeds；隔离键为 `<repo>::<baseKey>`，并沿 `#`/`.` 派生规则覆盖该类型的成员（方法/构造器/字段）与嵌套类型（仅非 canonical 仓库声明、但属于冲突类型的成员也一并隔离，如 `pb::demo.Util#onlyB()`）。
- **落库前统一改写**：`ProjectIndexer` 改为「先解析全部变更文件 → 计算隔离决策 → 再写符号」：符号 `key/parent_key/qualified_name`、类型边/调用边/分发边两端、`unresolved_refs.src_key`、`external_types.child_key`、`annotations.symbol_key` 均按「边所在文件所属仓库」改写；跨仓引用冲突类型时同名引用落在 canonical 仓库的原名上，同仓调用落在本仓隔离名上；原符号表不存在的孤立 base key（只存在于非 canonical 仓库的成员）回退到唯一隔离名。
- **增量安全**：隔离决策签名写入 `meta.workspace_scope_sig`（全量隔离条目 JSON），`meta.workspace_scope` 存展示用 `{count, items≤200}`；增量索引若发现签名变化（新增/消除冲突、清单增删仓库、删除清单等）自动升级为全量重建（外层 `Attempt.retryFull`，释放锁后重新进入），避免新旧 key 口径混杂。
- **查询侧别名（`SymbolIndex`）**：隔离符号按 base key 建别名回退（`get` 原名优先命中 canonical，缺失时回退隔离符号；`methodsOf/fieldType/superOf` 仅在 canonical 未声明同名成员时回退到隔离成员），保证 Solver/JDT 解析不因隔离而丢边；`resolve("appb::demo.Util#hi()")` 可直接查询隔离符号，`resolve("demo.Util#hi()")` 只返回 canonical。
- **workspace 摘要扩展**：`stats.workspace` / `index.workspace` / `workspace status` 新增 `isolated`（布尔）、`scopedCount` 与 `scoped[]`（`{key, repo, scoped}`，最多 50 条）；`workspace.conflicts[]` 每项新增 `canonicalRepo`、`isolated` 与 `scoped:[{repo, key}]`；`doctor` 的 `workspace` 检查在有冲突时说明「已按仓库命名空间隔离，共 N 个隔离符号」，仍建议 `workspace exclude` 消除冲突。

### 测试
- `WorkspaceTest` 6 → **7**：新增 `conflictingSymbolsAreIsolatedPerRepoNamespace`（pa/pb 同名 `demo.Util`：`demo.Util` 属 pa、`pb::demo.Util` 属 pb、`pb::demo.Util#onlyB()` 跟随隔离；`callers("demo.Util#hi()")` 仅 UseA、`callers("pb::demo.Util#hi()")` 仅 UseB、`onlyB` 调用归属正确；`workspace` 块 `isolated/scopedCount/conflicts[canonicalRepo/scoped]`；`doctor` 提示隔离；`workspace remove pb` 后不带 `--full` 的增量 `index` 自动全量重建、隔离消失、pb 文件移出图谱）。
- **139 个测试全绿**（原 138 + 1）；页面文案 0.7.3 / 139 项测试；发布包 `dist/codegraph-mcp-0.7.3.zip` 与 `dist/codegraph-mcp-0.7.3-jre.zip`。

### 披露
- 跨仓按 FQN 引用冲突类型时无法区分调用方意图：canonical 仓库文件名下的引用归 canonical，非 canonical 仓库内的引用归本仓隔离符号；第三方仓库（未声明该类型）的引用归 canonical。需要严格排除时仍用 `workspace exclude`。
- 隔离只在配置了 workspace 清单（`repos` 非空）且存在跨仓同名 FQN 时生效；单仓库内重复 FQN 仍沿用「最后写入者为准 + 冲突告警」。
- `workspace init` 仍只扫描直接子目录、`workspace add` 仍只校验目录存在；`signature()` 比较基于全量符号，超大冲突集（数万符号）会多一次全量重建与元数据读写开销。
- M-14 的 GLM-4.7-Flash 多轮 Agent A/B 仍待 `ZHIPUAI_API_KEY`；M-10 完整接管（去掉 Solver 主线）未做。

## [0.7.2] - 2026-12-28

v0.7.2 = **workspace 清单增强**：清单范围索引、`exclude/unexclude` 排除冲突文件、`add/remove` 增删（含嵌套路径）、逐仓 `files/symbols/edges` 统计；`FreshnessManager` 与索引器共用同一范围规则。**138 个测试全绿**，Schema 仍 v5。

### 新增 / 变更
- **清单范围索引**：存在 `.codegraph/workspace.json` 时只索引清单 `repos` 路径下的文件，并跳过命中 `exclude` 的文件；`FreshnessManager.pendingChanges` 用同一 `Workspace.inScope/filterScoped` 规则，清单外或被排除文件不会让图谱长期 `stale`；被排除的已索引文件在重新索引时从图谱移除（`removed` 路径）。
- **`workspace exclude <相对路径|glob> [dir]` / `unexclude <pattern> [dir]`**：排除模式存入清单 `exclude`（精确路径、目录前缀、`*`/`**` glob；`init --force` 保留已有 excludes）；冲突的处置路径从「只告警」变为「排除重复声明后重建」；`doctor` 冲突提示补充该用法。
- **`workspace add <repo-path> [dir]` / `remove <name|path> [dir]`**：支持嵌套目录（如 `group/liba`）；`discover` 收紧为直接构建标记（`pom.xml`/`build.gradle(.kts)`/`src/main/java`）或浅层（≤2）`.java`，避免把分组目录误判为仓库；无清单时 `add` 可直接创建。
- **逐仓统计**：`Workspace.summary` 为每个仓库补 `files/symbols/edges`（按 `file_path` 前缀 `substr` 计数，`GraphStore.countFilesUnder/countSymbolsUnder/countEdgesUnder`）；清单 `excludes` 写入 meta（`workspace_excludes`）并在 `stats.workspace` / `index` / `workspace status` 输出。
- `stats.workspace` / `index.workspace` 增加 `excludes` 字段；`CommandSpec` / `--help` / 教程同步。

### 测试
- `WorkspaceTest` 3 → **6**：`manifestScopesIndexingAndExcludeResolvesConflicts`（清单外 `stray` 不索引、不导致 stale；exclude 后冲突 0、被排除文件移出图谱；unexclude 后冲突恢复）、`nestedReposCanBeAddedRemovedAndAreScoped`（嵌套 `group/liba` 经 `add` 加入、跨仓调用 EXACT、`remove` 后重建、逐仓计数）、`excludePatternsSupportPathsDirsAndGlobs`。
- **138 个测试全绿**；页面文案 0.7.2 / 138 项测试；发布包 `dist/codegraph-mcp-0.7.2.zip` 与 `dist/codegraph-mcp-0.7.2-jre.zip`。

### 披露
- 冲突符号仍未做命名空间隔离（相同 FQN 仍以最后写入者为准）；`exclude` 是显式排除手段，需要用户自行决定保留哪个声明。
- `workspace add` 不做仓库合法性校验（只要求目录存在）；`workspace init` 仍只扫描直接子目录。
- 清单 `repos` 变更后需重新 `index`（或 `sync`）才反映到图谱。

## [0.7.1] - 2026-12-28

v0.7.1 = **M-10（部分）JDT 类型/继承绑定 + 多仓 workspace 清单与同名 FQN 冲突检测**。Schema 仍 v5，**135 个测试全绿**。

### 新增
- **JDT 类型继承事实（M-10）**：`JdtResolver` 在同一次绑定解析中收集类型声明（class/interface/enum/record）的父类与父接口 FQN（`TypeFact`/`ParentRef`，`precise.typeFacts` 计数）；`--resolver jdt` 下由索引器生成仓库内 `EXTENDS`/`IMPLEMENTS` 精确边（`EXACT`、`resolver=jdt`），并把仓库外父类型以 **FQN**（如 `java.io.Serializable`、`org.springframework.data.jpa.repository.JpaRepository`）写入 `external_types`；`REFERENCES_TYPE` 与未被 JDT 接管的 owner 仍走 Solver 原路径（不重复建边、不把外部父类型记成未解析）。
- **workspace 清单**：`codegraph workspace init [dir] [--force]` 扫描直接子目录中的 Java 仓库并写入 `.codegraph/workspace.json`；`workspace list [dir]`、`workspace status [dir]`（清单 + 索引状态 + 冲突）；`index` 读取清单写入 meta（`workspace_manifest/workspace_repos`），输出、`stats`、`overview` 新增 `workspace{configured,repos,conflictCount,conflicts}` 块。
- **跨仓同名 FQN 冲突检测**：解析期记录「symbol_key → 声明文件」，发现相同 key 来自不同文件时写入 `workspace_conflicts`（最多 50 条）并 `log.warn`；`doctor` 新增 `workspace` 检查（清单存在但未按清单索引 → warn；有冲突 → warn；干净 → ok）。
- `Workspace` 工具类（`com.codegraph.graph.Workspace`）：清单读写、子仓库发现（pom.xml/build.gradle/src/main/java/浅层 .java，跳过 `.git/.codegraph/target/.../临时产物`）与摘要。

### 测试
- 新增 `JdtTypeBindingTest`（2）：仓库内父类/父接口/接口继承/record 实现均为 `EXACT/jdt` 边、外部父类型以 FQN 入 `external_types`、增量重建幂等；fixtures/shop 上 `auto` 与 `jdt` 均为 53 边且未解析数一致。
- 新增 `WorkspaceTest`（3）：`init/list/status`、`--force`、跨仓 `demo.Util` 冲突在 index/stats/doctor 暴露、无冲突 workspace `doctor` 为 ok 且跨仓调用仍 EXACT、空目录报错提示。
- **135 个测试全绿**；页面文案 0.7.1 / 135 项测试；发布包 `dist/codegraph-mcp-0.7.1.zip` 与 `dist/codegraph-mcp-0.7.1-jre.zip`。

### 披露
- M-10 为**部分实现**：JDT 只接管类型声明的继承关系，Symbol Solver 仍负责类型引用、分发边、调用兜底与 Lombok 路径，未去掉 Solver 初始化；提速幅度有限（实测数字见 `word/16-v0.7.1-JDT类型绑定与workspace清单.md`）。
- 多仓相同 FQN 冲突目前为**检测与告警**（图谱仍以最后写入的声明为准），未做符号 key 去冲突/命名空间隔离。
- `workspace discover` 仅扫描直接子目录（非递归嵌套 workspace）。

## [0.7.0] - 2026-12-27

v0.7.0 = **B4 批次：分发生态与 Agent 评估**（`word/13` B4 的 M-4/M-5/M-6/M-14 + 伴随 C-8；详见 `word/15-B4-生态与Agent评估报告.md`）。Schema 仍 v5，**130 个测试全绿**。

### 新增
- **交互依赖图 `report --html`（M-5）**：`codegraph report --html [--max-nodes N] [--out file.html]` 产出单文件 HTML（内嵌数据、无外部请求）：类型级依赖图（CALLS/EXTENDS/IMPLEMENTS/REFERENCES_TYPE/DISPATCHES_TO 按 owner 聚合）、力导向 SVG、缩放/平移、搜索高亮、边类型过滤、节点详情与门禁徽标；HTTP 新增 `/api/report?format=html`。
- **CI 门禁模板 + `install --ci`（M-5）**：`ci/codegraph.yml`（`.github/workflows/codegraph.yml`）：索引 → Markdown/HTML 报告 → `report --check` 阈值（`--max-cycles` / `--min-exact-ratio` / `--max-unresolved` / `--max-complexity`）→ 上传产物；`install --ci` 幂等写入、已存在不覆盖（`--force` 才更新）；随发布包分发。
- **jlink 精简运行时（M-6）**：`scripts/runtime.sh` / `scripts/runtime.cmd` 生成 `dist/codegraph-mcp-<ver>-jre.zip`（内置 `runtime/`，约 52.9 MB；zip 74.9 MB；启动 429 ms）与 `.metrics.txt`；`start.cmd` / `start.sh` 自动优先使用包内运行时；OpenJDK GPLv2+CE 许可声明（`runtime/legal/`）保留。
- **MCP Streamable HTTP（M-4）**：`codegraph mcp --http [--host] [--port 8765] [--path /mcp] [--token T]`（或环境变量 `CODEGRAPH_MCP_TOKEN`）：`POST /mcp` JSON-RPC（单条/批量）、`initialize` 返回 `Mcp-Session-Id`、缺会话 400 / 未知会话 404、`DELETE` 结束会话 204、`GET` 405（无 SSE 推送流）、`OPTIONS` 204 + CORS、Bearer 鉴权 401、1 MB 请求体上限 413；工具/资源与 stdio 版同名同语义（未知工具 `-32602` 带真实名）。
- **多仓与 worktree（M-4）**：同一父目录下的多个仓库共享一个图谱（跨仓调用解析 EXACT，`MultiRepoAndWorktreeTest` 验证）；git worktree 各自 `.codegraph/graph.db` 隔离、状态/改动/自检均可用（测试验证 stale 互不影响）。
- **多轮 tool-use Agent A/B（M-14）**：`benchmarks/llm_ab/run_agent_ab.py`：`read`（grep/read_file/list_files）vs `graph`（codegraph 工具）两臂，最多 `--max-turns` 轮，支持 `ZHIPUAI_API_KEY`（GLM-4.7-Flash）/ 任意 OpenAI 兼容端点 / 匿名回退 / `--mock` 离线校验；结果写 JSON+Markdown（均值±标准差、轮数、工具调用、token、耗时）。

### 修复（C-8）
- 根目录新增 `.gitignore`（构建产物、`.codegraph/`、dist zip、报告产物、`临时产物/` 等）。
- `fix_github_dns.cmd`：新增 `--restore` 回滚与 `--help`（删除带 `codegraph-github` 标记的 hosts 条目并刷新 DNS）。
- `deploy-site/Dockerfile`：非 root 用户运行 + `HEALTHCHECK`（`/api/health`）+ `dependency:go-offline` 失败时打印原因；`deploy-site/render.yaml` 补 `envVars`。

### 测试与验证
- 新增 `McpHttpEndpointTest`（2）、`MultiRepoAndWorktreeTest`（3）、`InstallerTest#ciFlagWritesWorkflowTemplateAndDoesNotClobberExisting`；`AnalysisServiceTest`/`HttpServerRunnerTest` 扩展 HTML 图断言；**130 个测试全绿**。
- 发布包：`dist/codegraph-mcp-0.7.0.zip`（约 38.4 MB，13 文件）与 `dist/codegraph-mcp-0.7.0-jre.zip`（约 74.9 MB，219 文件）；`mcp_probe.py` PROBE OK；页面文案同步 0.7.0 / 130 项测试。
- 披露：本机无 `ZHIPUAI_API_KEY`，**M-14 的 GLM-4.7-Flash 复测未执行**；匿名弱模型仅完成 1 题 × 1 次真实多轮工具调用（graph 8/9、read 0/9）与 8 题 `--mock` 链路校验；多仓无 workspace 清单且相同 FQN 符号会冲突；worktree 需各自索引；`GET /mcp` 不提供 SSE 推送流。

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
