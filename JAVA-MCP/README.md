# CodeGraph-MCP：Java 代码图谱 + MCP Server（“Java 版 CodeGraph”）

用 JavaParser 解析 Java 仓库，生成 **符号 / 调用 / 依赖 / 测试映射** 图，落在本地 SQLite；
再通过 MCP（stdio）暴露 **8 个工具**（`explore`、`callers`、`impact`、`affected-tests`、`change-context`、`index-status`、`sync`、`overview`）与使用技能资源，
让 Claude Code / Codex / Cursor 之类的 Agent 直接查图谱，而不是反复 grep 找代码。

> 当前版本 **0.8.51（v0.8.51 = workspace 深层 `src/` 布局仓库识别：`Workspace.isRepoDir` 在构建标记（pom.xml/build.gradle/build.gradle.kts）、`src/main/java` 目录、浅层 ≤2 层 `.java` 之外，新增「直接 `src/` 目录下任意深度存在 `.java`」判据，覆盖无构建标记且非 `src/main/java` 标准层级的简单项目（如 `src/com/example/Foo.java`）；仅含子仓库的分组目录没有自己的 `src/` 仍不误判；`workspace init/status/add` 随之可发现这类仓库；**263 个测试全绿**）；v0.8.50（v0.8.50 = change --files 被拒路径原因细化：`change-context` 在 `--files` 模式对越界/非法路径除保留 `rejectedFiles` 字符串列表外，新增 `rejectedFileDetails` 数组（每项 `{input, reason, detail}`），reason 细分 `path-traversal`（含 `..` 段）/ `outside-repo`（绝对路径越界或不在仓库内）/ `repo-root`（指向仓库根目录本身）/ `invalid-path`（非法字符或无法解析）/ `empty-input`，detail 为中文原因说明；`--markdown` 报告同步列出被拒文件；CLI/MCP/HTTP 三端共用服务层透传；**262 个测试全绿**）；v0.8.49（v0.8.49 = install 推断参数校验补全：省略 `--jar` 自动推断（fat jar code source → 候选构建产物）全部找不到时 fail fast 并提示 `scripts/build.sh package` / `--jar`，不再把不存在的占位路径写入配置；显式 `--java` 裸命令名按 PATH 查找（Windows 兼容 PATHEXT、POSIX 要求可执行位），找不到报错、找到时写回仍保留裸命令名；`--db` 文件不存在仍允许（首次索引创建）但最近已存在祖先必须是目录；**261 个测试全绿**）；v0.8.48（v0.8.48 = 新增重载调用改绑的增量同步修复：增量索引在新增方法/构造器重载后，按同名方法调用边（`CALLS` 边 `dst_key LIKE '%#<方法名>(%'`）与构造器所属类型的构造器调用边（`dst_key LIKE '%<owner>#<init>(%'`）查出来源未变文件定向重解析，使此前已解析到旧重载（不在 `unresolved_refs` 中）的调用改绑到更具体的新重载，增量调用边与全量重建一致；纯方法体改动仍只重解析本文件；**260 个测试全绿**）；v0.8.47（v0.8.47 = uninstall 第三方同名配置归属保护：`install --uninstall` 卸载前用 `isCodeGraphServerEntry` 校验 `codegraph` 条目归属——只有指向 `codegraph-mcp*.jar` 的 `mcp` 启动、我们的 `start.cmd/start.sh mcp` 启动器，或带 `mcp --db` 的 `java -jar` 形态才视为自有条目正常删除；第三方同名 MCP 服务器（如 `node srv.js`）或非对象值默认不删除、不修改配置（原子跳过，`action=skipped-foreign`、`ok=false`、退出码 1），须显式 `--force` 才强制清理（`removed-forced-foreign`）；`install` 冲突 hint 不再诱导对第三方条目执行 `--uninstall`；**259 个测试全绿**）；v0.8.46（v0.8.46 = 符号删除/改名后增量漏记未解析引用修复：增量索引不仅覆盖新增符号的依赖重解析，还把「变更/删除文件中被移除的符号 key」指向入边的未变源文件与被移除名字命中的未解析引用文件纳入重解析，修复 B 删改/重命名方法后旧调用边被 `pruneDanglingEdges` 剪掉却不产生 `unresolved_refs`（增量 `unresolvedRefs` 比全量偏少、坏调用被静默隐藏）的问题；纯方法体修改仍只重解析本文件；**257 个测试全绿**）；v0.8.45（v0.8.45 = touch 文件新鲜度永久 stale 修复：修复文件仅 mtime 改变（内容哈希未变）时，增量索引跳过符号重写但未更新 `files.mtime`，导致 `FreshnessManager.pendingChanges()` 永久报 `modified`、每次 `sync` 都空跑全量哈希扫描且 `stale=true`、`index-status` 持续提示过期的问题；现增量跳过同时 `GraphStore.updateFileMtime` 同步 mtime，内容未变时 `catchUp` 返回 `synced=false, reason=up-to-date` 并恢复 `stale=false`；**256 个测试全绿**）；v0.8.44（v0.8.44 = MCP Streamable HTTP `GET /mcp` SSE 支持：`GET /mcp` 在 `Accept` 含 `text/event-stream`（或未显式排除）时返回 `200 text/event-stream`（chunked、no-cache），发送 `: connected` 初始注释、默认 15s `: keepalive` 心跳注释与 `event: message`/`data:` 会话通知队列消息；带 `Mcp-Session-Id` 校验会话（未知 404）并在 DELETE 后自动结束，无会话头支持独立 SSE 流；显式 `Accept: application/json` 返回 405；并发上限 64（超出 503）；HTTP 执行器改缓存守护线程池防 SSE 长连接饥饿 POST；`POST` 响应保持 JSON；**255 个测试全绿**）；v0.8.43（v0.8.43 = 增量同步跨文件新符号漏建边修复：修复增量 `index`/`sync`/`watch` 时，变更文件新增了方法/重载/类型符号，而哈希未变的调用方文件因引用之前未解析（记于 `unresolved_refs`）不会被重解析，导致指向新符号的调用边缺失、`callers`/`impact` 漏报调用方的问题——增量解析后按「新增符号 simple name ∩ 未变文件 `unresolved_refs.callee_name`」找出依赖文件追加本轮重解析，增量 callers 与未解析引用数与全量一致；纯方法体改动或仅删符号（由 `pruneDanglingEdges` 剪除）不触发额外重解析；**253 个测试全绿**）；v0.8.42（v0.8.42 = CLI 多余位置参数与子命令选项误用拦截：`CommandSpec.validate` 新增位置参数数量上限——无位置参数命令（stats/doctor/install/report 等）带位置参数即报错，`explore`/`index`/`callers` 等多余参数报错，含空格未加引号的参数明确提示加引号（`install /path/repo` 提示改用 `--repo`）；memory/workspace/coverage/test-impact 按子动词校验参数白名单，跨子命令误传参数（如 `memory list --content`、`workspace remove --force`、`test-impact publish --depth`）直接报错不再静默丢弃；**252 个测试全绿**）；v0.8.41（v0.8.41 = workspace 路径大小写不敏感匹配：Windows 等大小写不敏感文件系统上（`Workspace.isCaseInsensitiveFs` os.name 探测）`workspace add` 对仅大小写不同的路径判重为 exists（此前 `Shop`/`shop` 都会被写入清单，同一物理仓库重复索引两份 FQN 命名空间）；`add` 的嵌套重叠校验与 `remove` 的 name/path 匹配忽略大小写；Linux/WSL 等大小写敏感文件系统保持字符串精确比较原语义；**249 个测试全绿**）；v0.8.40（v0.8.40 = watch 失败事件显式化与图谱库文案统一：`Watcher.run` 对确定性失败（`repo-missing`/`sync-failed*`/`poll-failed*`）每轮回调失败事件（此前完全静默，轮询循环像挂死），`up-to-date`/`no-index` 仍静默；查询命令/bench/doctor/mcp 的 `--db` 目录报错统一「不存在或不是普通文件」；`install --ci` 工作流路径已是目录时 fail fast；**247 个测试全绿**）；v0.8.39（v0.8.39 = memory 输入边界与目录型配置路径校验：`memory` 各子命令 `--repo` 必须是已存在的目录（此前 `add` 静默创建目录树写入 ADR、`search`/`list` 对打错路径返回空或抛裸 `NoSuchFileException`）；`memory add` 同时给出 `--content` 与 `--file` 报「只能二选一」（此前非空白 `--content` 静默忽略 `--file`）；`install` 客户端配置/规则文件路径已存在但是目录时 fail fast 显式报错（此前写入阶段才抛 IOException）；**245 个测试全绿**）；v0.8.38（v0.8.38 = install 指向性校验与文件报错文案显式化：`install` 显式 `--jar` 指向不存在/非 `.jar` 文件、显式 `--java` 为路径写法（含 `/` 或 `\`）但文件不存在、显式 `--db` 指向目录等非普通文件时直接报错（`--dry-run` 同样先校验），不再静默把坏配置写进客户端配置文件；省略 `--jar` 的自动推断与裸命令名 `--java java`（PATH 查找）不校验；`coverage import`/`test-impact publish`/`bench --tasks`/`memory add --file` 对「存在但是目录」的路径报错统一「不存在或不是普通文件」；**243 个测试全绿**）；v0.8.37（v0.8.37 = workspace 清单健壮性与 change 越界路径显式化：清单存在但无法解析时 `workspace add` 不再静默覆盖（原仓库与 exclude 不丢），`list/remove/exclude/init/status/doctor` 显式报「清单格式非法」；同名叶目录 add 去重、remove 匹配多个时要求改用路径；exclude 拒绝非法 glob 与 `..` 段、add/exclude 归一化前拦绝对路径；`change --files` 越界/非法路径输出 `rejectedFiles`；**239 个测试全绿**）；v0.8.36（v0.8.36 = MCP 空白参数与 cycles kind 校验统一：MCP 工具 `affected-tests.coverage`、`change-context.base/head/files` 显式空白/空数组不再静默退回 `@stored` 或 git 工作区模式（`ToolArgs.nonBlankOr/nonBlankOrNull/nonEmptyListWhenPresent`）；CLI `cycles --kind=` 与 HTTP `/api/analysis/cycles?kind=` 空值给出明确中文报错、非法值文案三端统一；**234 个测试全绿**）；v0.8.35（v0.8.35 = 编码兼容补齐与索引 git 调用修复：`SolverContext.readPackage`、workspace 清单、bench 任务文件、JaCoCo XML 统一 UTF-8→GBK 回退并剥 BOM；`Git` 输出解码回退与 `ProjectIndexer` 写 git 元数据改用受控调用；MCP HTTP 请求体容忍 UTF-8 BOM；**229 个测试全绿**）；v0.8.34（v0.8.34 = 配置编码与子图默认中心修复：Installer/Doctor 配置与规则读取统一 UTF-8→GBK 回退；HTTP `/api/graph` 缺省 `q` 按图入度动态选中心；**223 个测试全绿**）；v0.8.33（v0.8.33 = 源码与构建文件编码兼容修复：JDT 批量/单文件解析与 pom/Gradle 读取统一 UTF-8→GBK 回退并剥离 UTF-8 BOM；**220 个测试全绿**）；v0.8.32（v0.8.32 = 排除通配与报告输出修复：`Workspace.isExcluded` 补齐 `?`/`[...]`/`{...}` 通配与 `**/dir` 目录路径匹配；`report --out` 指向目录给中文参数错误；**217 个测试全绿**）；v0.8.31（v0.8.31 = change 空 ref 与 HTTP 空布尔参数修复：CLI `--base=`/`--head=` 与 HTTP `base=`/`head=` 显式空值报错，HTTP 显式空布尔查询参数 400，`watch --max-polls 0` 允许不限次数；**215 个测试全绿**）；v0.8.30（v0.8.30 = mcp 空 token 修复：`mcp --http --token=` 显式空值报「参数 --token 不能为空」退出码 2，不再静默回退 `CODEGRAPH_MCP_TOKEN`；**214 个测试全绿**）；v0.8.29 = 解析失败/恢复自动全量重建：正常→语法错误或 `parse_ok=0`→恢复时自动全量重建，坏文件清理旧符号并记录未解析引用、修复后调用边恢复；**213 个测试全绿**）；v0.8.28 = serve 空 CORS 来源修复：`serve --cors=` 显式空值报「参数 --cors 不能为空」退出码 2，不再被当作 `*` 允许任意来源；**213 个测试全绿**）；v0.8.27 = change 空文件列表修复：`change --files ","` 与 HTTP `files=`/`files=,` 报错，不再静默退回 git 模式；**212 个测试全绿**）；v0.8.26 = workspace 空目录参数修复：`workspace init/list/status/add/remove/exclude/unexclude` 显式空/纯空白 workspace 目录报「workspace 目录不能为空」退出码 2，不再回退当前目录；**211 个测试全绿**）；v0.8.25 = CLI 空查询位置参数修复：`explore/callers/impact/affected-tests/test-impact select` 显式空/纯空白查询或符号报「用法」错误退出码 2；**210 个测试全绿**）；v0.8.24 = 增量索引解析失败清理旧符号修复：已索引文件变为语法错误后 `parse_ok=0` 先清理该文件旧符号/边/未解析引用/注解并剪除悬空边，不再保留过期符号；**209 个测试全绿**）；v0.8.23 = CLI/HTTP 空值口径与覆盖率规格修复：数值空值报「不能为空」；HTTP `mode=`/`detail=`/`format=`/`coverage=` 空值 400、`@STORED` 大小写兼容；覆盖率规格 `label=` 空路径与仅分隔符报错；**208 个测试全绿**）；v0.8.22 = CLI 空值与 MCP HTTP JSON-RPC 修复：`--coverage=`/`--test=`/`--min-exact-ratio=`/`--java=`/`--jar=` 空值报「不能为空」；`index ""`/`coverage import ""`/`test-impact publish ""` 报用法错误；MCP HTTP 缺 `Mcp-Session-Id` 请求返回 400、JSON-RPC `id:null` 视为请求回包、无会话通知 202 空体；**206 个测试全绿**；v0.8.21 = CLI 空值选项、HTTP 查询编码与 JSON 解析修复：`--repo=`/`--web=`/`--host=`/`--mode=`/`--detail=`/`--resolver=`/`--files=`/`--scip=`/`--file=`/`--path=`/`--client=`/`--rules-file=`/`--tasks=` 空值报「不能为空」（此前静默回退默认或落到当前目录，`serve --web=` 会把当前目录当静态根）；HTTP 查询参数非法 percent 编码返回 400；`change-context` 只拒绝 `..` 路径段，不再误伤 `Foo..bar.java`；`MiniJson` 拒绝非法 JSON 数字与未转义控制字符；**203 个测试全绿**）；v0.8.20 = 基准任务参数与 HTTP 查询参数修复：`bench` 任务级 `compact`/`maxTokens` 覆盖全局默认（此前任务集标了 `compact:true` 实际未精简），任务参数整数拒绝小数/越界、布尔按统一字面量口径；HTTP 只读接口布尔查询参数（`source/shadow/compact/markdown/check`）接受 `true/false/1/0/yes/no/on/off` 并拒绝非法值，`/api/report?format=` 仅接受 `json/html/markdown`；CLI `--db=`/`--out=` 空值报「不能为空」；**199 个测试全绿**）；v0.8.19 = CLI 参数规格与 HTTP 参数校验修复：CLI 缺值选项（如 `--limit` 后无值）报中文「缺少值」错误而非静默回退默认值（仅 `--coverage`/`--include-implementations` 允许裸旗标）；`test-impact select` 白名单补齐 `--depth/--limit/--max-tokens/--include-implementations/--no-implementations`；`workspace init` 已有清单先返回 `exists` 再扫描（嵌套仓库不再误报未发现）；HTTP `tools/call` 校验非对象 `arguments`、数组元素类型与可选参数 `null`；**195 个测试全绿**）；v0.8.18 = MCP 参数校验与 workspace 深度修复：HTTP `tools/call` 补齐 `inputSchema` 校验；`ToolArgs.intValue` 拒绝小数/越界 Number；`workspace` 显式 `--depth` 优先于 `--deep`；**191 个测试全绿**）；v0.8.17 = MCP schema 与参数校验修复：MCP `change-context` schema（stdio 与 HTTP 两处）补 `head` 属性（此前 `additionalProperties=false` 会拒绝 `head`，与 handler/CLI `--head` 不一致）；`serve` 的 `PORT` 环境变量与 `--port` 同口径校验 1..65535（中文错误）；`Workspace.isExcluded` 的 `**/X` 通配模式可匹配根目录文件；**189 个测试全绿**）；v0.8.16 = CLI 参数口径与文档索引修复：`CommandSpec` 对 `--include-implementations` 校验改用 `true/false/1/0/yes/no/on/off`（与 Args/MCP 口径一致）；`memory` 未显式 `--db` 时默认库随 `--repo` 定位 `<repo>/.codegraph/graph.db`；`rebuildDocuments` 读取 Markdown/ADR 按 UTF-8→GBK 回退（GBK 文档不再被静默跳过）；**187 个测试全绿**）；v0.8.15 = MCP 参数容错与 ADR 规范化修复：MCP `ToolArgs` 布尔字面量按 `true/false/1/0/yes/no/on/off` 解析（非法值报中文错误，此前静默 false）、`intValue` 接受整数值的字符串浮点（如 `"8.0"`，小数/非数字报错）；`memory add` 标题换行折叠为空格、`--symbols` 去空白去空项并统一以 `", "` 连接；**184 个测试全绿**）；v0.8.14 = ADR 编码与 workspace 状态修复：`memory add --file/show/search/list` 按 UTF-8→GBK 回退读取 ADR；`workspace status` 的 `unlisted` 排除已 `exclude` 仓库；`Workspace.withoutRepo(null, ...)` 不再 NPE；**181 个测试全绿**）；v0.8.13 = 记忆文件过滤与命令退出码修复：`memory list/show/findAdr/add` 跳过名为 `*.md` 的目录；`sync` 失败（no-index/repo-missing/sync-failed）与 `install` 冲突（ok=false）返回退出码 1；**179 个测试全绿**）；v0.8.12 = 参数、workspace 路径与扫描口径修复：布尔旗标支持 `--flag=true/false`；`workspace add` 拒绝路径中段 `..`；`SourceScanner`/`rebuildDocuments` 跳过目录补 `临时产物` 等，与 workspace 口径对齐；**177 个测试全绿**；v0.8.11 = 静态托管与命令输出修复：静态文件路径不再二次解码（文件名含 `+`/`%` 的页面不再 404）；`memory search` 无库兜底关闭目录流并跳过 `*.md` 目录；`change-context --markdown` 不再就地重排 `changedSymbols`；**175 个测试全绿**）；v0.8.10 = 子进程超时与覆盖率会话修复：`Git.run` 与 `install` 的 java 版本探测改为并发读流 + 按超时强制终止（此前先读输出再 waitFor，超时不生效）；`JaCoCoXml` 解析 `<sessioninfo>` 填充 `Report.sessions` 并在导入摘要输出；**172 个测试全绿**）；v0.8.9 = 死代码可见性与报告字节数修复：死代码有效可见性按最外层类型可见性降级（包级私有类里的 public 方法不再按 public 豁免）；`report --html` 的 `bytes` 改为 UTF-8 字节数；**169 个测试全绿**）；v0.8.8 = 编号与删除文件修复：`memory add` ADR 编号改为已有最大编号+1（删除中间 ADR 后不再冲突）；`change-context` git 差异含删除文件（`--diff-filter=ACMRD`），删除的 `.java` 不再被忽略；**167 个测试全绿**）；v0.8.7 = 参数解析与元数据健壮性修复：`--html`/`--ci`/`--launcher`/`--http` 布尔旗标不再吞位置参数、`--include-implementations` 可选值不吞符号；损坏 `repo_root` 元数据时 `explore`/`change-context`/`/api/doctor` 不再崩溃；**165 个测试全绿**）；v0.8.6 = 增量重建与自检健壮性修复：SCIP 索引路径/内容变化触发全量重建且 `--full` 沿用库中 SCIP 文件；LIKE 兜底片段大小写不敏感定位；`doctor` 对损坏 `repo_root` 元数据不再崩溃；`explore`/`workspace` 用法补全；**162 个测试全绿**）；v0.8.5 = 同步与检索修复续：显式 `--classpath` 变化（新增/替换/清空）触发全量重建；`explore mode=fts/docs` 在 FTS 无命中时对任意非空查询回退 LIKE 子串匹配（驼峰/英文子串可命中）；Gradle Groovy map 写法依赖（`group:`/`name|module:`/`version:`）纳入 classpath 推断；**158 个测试全绿**）；v0.8.4 = 同步与 POM 解析修复：显式 `--classpath` 写入元数据并在自动同步/增量索引中沿用（不再丢失外部依赖 jar）；中文多词查询 LIKE 兜底改为逐词 AND；pom 解析不再截断（>32MB 才跳过并告警）并剥离 UTF-8 BOM；`explore` usage 补全 `fts`/`docs`；**155 个测试全绿**）；v0.8.3 = 检索与推断修复：Gradle classpath 推断递归扫描子模块 `build.gradle(.kts)`（与 Maven 多模块对齐）；`SolverContext.readPackage` 流式扫描并剥离注释，长注释后的 `package` 不再误判源码根；`explore mode=fts` / `docs` 中文子串用 LIKE 兜底；`workspace status --deep/--depth N` 加深 `unlisted` 扫描；仓库 `lib/` jar 上限按总量 400 生效并告警；151 个测试全绿；v0.8.2 = 缺陷修复：`SolverContext` 自动 classpath 上限 64→400 与 `ClasspathInference.MAX_JARS` 对齐，不再截断推断出的依赖 jar；`doctor` 对 0 符号图谱（含全部解析失败）改判 `error` / `ok=false`；147 个测试全绿；v0.8.1 = v0.8.0 披露限制修复：JDT varargs 覆写参数按组件类型匹配、JDT 使用全部源码根（Solver 仍 128）、Lombok 判定不再全仓重复扫描；145 个测试全绿；v0.8.0 = M-10 完整接管：`--resolver jdt` 下无 Lombok 仓库不再初始化 Symbol Solver，继承 / 调用 / 类型引用 `REFERENCES_TYPE` / 覆写分发 `DISPATCHES_TO` 四类事实全部由一次 JDT 批量绑定解析给出（`precise.solver=skipped`）；Lombok 仓库保留 Solver（`solver=enabled`）；Sa-Token jdt 55.7 s → 22.3 s；基础为 v0.7.4 workspace 收尾、v0.7.3 跨仓冲突符号命名空间隔离、v0.7.2 workspace 清单增强、v0.7.1 M-10 部分（JDT 类型继承绑定）与多仓 workspace 清单、v0.7.0 B4 批次、v0.6.0 B3 检索/文档/外部父类型、v0.5.5 B2 Web/HTTP 对齐、v0.5.4 B1 校验与错误码、v0.5.3 P1 修复、v0.5.2 真实仓库压测与 LLM A/B、v0.5.1 精确模式/SCIP/JDT、v0.5 P2 覆盖率选测、v0.4 P1 深度分析、v0.3 Symbol Solver 与 v0.2 P0 全套）**：可编译、可打包、可索引任意 Java 仓库；8 个 MCP 工具 + 1 个资源端到端跑通；查询前自动增量同步；`install`/`doctor`/`change`/`bench` 等 CLI 齐备；fixtures/shop 53 条边全部 EXACT（`auto`/`--resolver jdt`/`--resolver scip` 真实 SCIP 均 53）；自身工程（104 文件 / 2,235 符号，带 `CODEGRAPH_M2_REPOSITORY`）`auto`/`jdt` 均 6,173 边一致，`jdt` 未解析 9；真实仓库压测：**Sa-Token（134 模块 / 1,034 文件 / 6,647 符号，无 Lombok）** `auto` 88.8 s / 11,983 边 / 2,527 未解析，`jdt`（完整接管、`solver=skipped`）**22.3 s** / 11,767 边 / 3,930 未解析（v0.7.1 基线 55.7 s / 11,782 / 3,934）；**Hutool 5.8.48（23 模块 / 2,277 文件 / 26,945 符号，Lombok）** 预取依赖后 `jdt` 42,335 边 / 1,627 未解析 / 169.1 s（`solver=enabled`，与 v0.7.1 基线 42,344 / 1,622 / 170.0 s 基本一致）；**181 个测试全绿**（含 Lombok `isSynthetic` 崩溃、JDT 构造器重载消歧、JDT 接管/ Lombok 保留 Solver 回归、MCP 未知工具名与 `install` 可移植性回归、真实 scip-java 夹具端到端与子进程 stdio MCP 测试）；基准与发布包已产出。详见根目录 `CHANGELOG.md`、`word/05-基准测试报告.md`、`word/06-自主执行日志.md`、`word/08-更新说明-v0.5.md`、`word/09-v0.5.1-优化与对比报告.md`、`word/10-真实仓库压测报告.md`、`word/11-LLM-AB量化实验报告.md`、`word/12-全量体验测试报告.md`、`word/18-v0.7.3-冲突符号命名空间隔离.md`、`word/19-v0.7.4-workspace收尾与嵌套发现.md`、`word/20-v0.8.0-JDT完整接管.md`、`word/21-v0.8.1-JDT限制修复.md`、`word/22-v0.8.2-classpath与doctor修复.md`、`word/23-v0.8.3-检索与推断修复.md` 与 `word/24-v0.8.4-同步与POM修复.md`、`word/30-v0.8.10-子进程超时与覆盖率会话修复.md`、`word/31-v0.8.11-静态托管与命令输出修复.md`、`word/32-v0.8.12-参数与扫描口径修复.md`、`word/33-v0.8.13-记忆文件过滤与退出码修复.md`、`word/34-v0.8.14-ADR编码与workspace状态修复.md`。
> 产品展示页：工作区 `web/index.html`（单文件静态页，无外部依赖，浏览器直接打开；已随发布包分发）。

## 目录结构

```
JAVA-MCP/
├─ pom.xml                     Maven 工程（Java 21；javaparser-core + javaparser-symbol-solver-core 3.29.0 / sqlite-jdbc / mcp 2.2.1 / org.eclipse.jdt.core 3.40.0）
├─ mcp.example.json            MCP 客户端接入配置示例（推荐用 codegraph install 自动生成）
├─ benchmarks/
│  ├─ run_bench.py             基准编排脚本（索引耗时/DB 大小/查询 P50/P95/token，写 JSON+Markdown）
│  ├─ tasks/                   shop.json、codegraph-self.json 任务集
│  ├─ llm_ab/                  LLM A/B 量化实验（v0.5.2）：prepare_tasks.py 生成 8 题 ground truth；run_ab.py 三臂对比（A=朴素 grep，C=类名限定轮转 grep，B=图谱上下文；--resume 续跑）；README.md 与 results/（首轮实测 macro 召回 3.1%/15.6%/65.3%）
│  └─ results/                 基线结果 2026-12-26-shop.*（v0.2）、p1-*（v0.3）、p2-*（v0.4）、p3-*（v0.5）、p4-*（v0.5.1：shop/self/self-jdt/self-scip）、2026-12-27-realrepo/（v0.5.2 真实仓库 6 份 json）
├─ scripts/
│  ├─ build.cmd / build.sh     构建包装脚本（自动找 临时产物/tools 下的 JDK 21 + Maven）
│  ├─ codegraph.cmd / .sh      CLI 启动脚本
│  ├─ release.cmd / release.sh 发布打包（生成 ../dist/codegraph-mcp-0.8.51.zip）
│  └─ mcp_probe.py             原始 JSON-RPC 冒烟探测（不依赖 MCP SDK，覆盖 8 工具 + 资源 + 覆盖率选测）
├─ src/main/java/com/codegraph/
│  ├─ Main.java                CLI 入口：index / mcp / explore / callers / impact / affected-tests / change / sync / status / install / doctor / bench / stats / coverage / test-impact / cycles / dead-code / hotspots / coupling / complexity / overview / report / watch
│  ├─ cli/                     参数解析与输出
│  ├─ model/                   Symbol / Edge / EdgeTier / EdgeKind / UnresolvedRef / IndexResult / CoverageRecord
│  ├─ indexer/                 SourceScanner、JavaFileAnalyzer（AST 抽取）、SymbolIndex（含隔离符号别名回退）、SymbolScoper（v0.7.3 跨仓冲突命名空间隔离）、CallResolver、ProjectIndexer、ResolverMode、SolverContext、ClasspathInference、SymbolKeys、JdtResolver、ScipResolver、LombokSupport、BuildModel
│  ├─ coverage/                JaCoCoXml（解析）、CoverageMapper（符号匹配）、CoverageLoader（导入/规格/标签解析）、LoadedCoverage
│  ├─ analysis/                AnalysisService（环/死代码/热点/耦合/复杂度/overview）、FrameworkAnalyzer
│  ├─ graph/                   Database + Schema（v4，含自动迁移；v4 新增 coverage_methods）、GraphStore、GraphQueryService、ChangeContextService、FreshnessManager、IndexLock
│  ├─ install/                 Installer（仓库内 MCP 配置 + 规则围栏）、Doctor（12 项只读自检）
│  ├─ bench/                   Bench（进程内基准：P50/P95、字节数、估算 token）
│  ├─ mcp/                     McpServerRunner（薄封装）、ToolArgs、EofInputStream
│  ├─ watch/                   Watcher（轮询同步）
│  └─ util/                    Json（序列化）、MiniJson（配置解析）、Text、TokenBudget（字节/3 估算）、Git
├─ src/main/resources/
│  ├─ skill/codegraph-skill.md           通过 MCP Resource codegraph://skill 暴露的使用技能
│  └─ rules/codegraph-rules.md           install --write-rules 写入 AGENTS.md/CLAUDE.md 的围栏规则模板
├─ src/test/java/...           索引器 / Solver 精度 / JDT+SCIP（含真实 scip-java 夹具）/ classpath 推断 / 查询语义 / 覆盖率 / change-context / 新鲜度 / install+doctor / bench / MCP stdio 测试（138 个）
└─ fixtures/shop/              样例 Java 仓库（10 文件：下单流程 + 2 个测试，用来演示与回归）
```

## 快速开始

```bat
rem 1) 构建（首次会下载依赖到 F:\WWProJect\DLC\m2-repository）
scripts\build.cmd package

rem 2) 建索引（默认写到 <repo>\.codegraph\graph.db；重复执行只重解析改动文件）
rem    默认 --resolver auto（Symbol Solver + 启发式兜底）；可用 --resolver fast|auto|solver|jdt|scip 切换
scripts\codegraph.cmd index fixtures\shop
scripts\codegraph.cmd index fixtures\shop --resolver solver          rem 严格：Solver 失败只记未解析
scripts\codegraph.cmd index fixtures\shop --resolver jdt             rem P2：Eclipse JDT 绑定解析（失败自动回退 + warning）
scripts\codegraph.cmd index D:\work\my-repo --resolver scip --scip index.scip   rem P2：导入 scip-java 生成的索引（缺省找 <repo>\index.scip）
scripts\codegraph.cmd index D://work//my-repo --classpath "lib\a.jar;lib\b.jar"   rem 显式 classpath（jar/目录）

rem 3) 不接 MCP 也能直接查
scripts\codegraph.cmd explore "place order 下单"
scripts\codegraph.cmd callers "OrderService#placeOrder"
scripts\codegraph.cmd impact "PricingCalculator" --depth 3
scripts\codegraph.cmd affected-tests "PricingCalculator.calculate"
scripts\codegraph.cmd affected-tests "PricingCalculator.calculate" --coverage fixtures\shop\jacoco.xml --shadow   rem P2：覆盖率证据 + 灰度对比
scripts\codegraph.cmd stats

rem 4) 输出预算 / 精简 / 上下文包（P0-2 / P0-3）
scripts\codegraph.cmd explore "placeOrder" --detail brief          rem 不带源码，每方向关系 ≤3
scripts\codegraph.cmd explore "placeOrder" --compact               rem 只剩 key/kind/name/file/line
scripts\codegraph.cmd explore "placeOrder" --mode auto             rem 默认：源码分组+调用链+影响+测试
scripts\codegraph.cmd explore "com.acme.shop.service" --mode area  rem 按包概览
scripts\codegraph.cmd callers "OrderRepository#save" --depth 2 --max-tokens 500
rem    被裁剪时返回 budget{truncated,omitted,next}，estimatedTokens 为字节/3 估算

rem 5) 改动上下文 / 新鲜度（P0-4 / P0-5）
scripts\codegraph.cmd change --files src/main/java/com/acme/shop/service/PricingCalculator.java --markdown
scripts\codegraph.cmd change --base main --compact
scripts\codegraph.cmd status
scripts\codegraph.cmd sync

rem 6) 接入客户端 / 自检 / 基准（P0-6 / P0-7）
scripts\codegraph.cmd install --repo fixtures\shop --write-rules --dry-run
scripts\codegraph.cmd install --repo fixtures\shop --write-rules
scripts\codegraph.cmd doctor --repo fixtures\shop
scripts\codegraph.cmd bench --db fixtures\shop\.codegraph\graph.db --tasks benchmarks\tasks\shop.json --runs 7

rem 7) JaCoCo 覆盖率导入与测试影响选择（P2 / v0.5）
scripts\codegraph.cmd coverage import fixtures\shop\jacoco.xml --db fixtures\shop\.codegraph\graph.db
scripts\codegraph.cmd coverage import .\target\jacoco\test\com.acme.OrderServiceTest.shouldPlaceOrder.xml --test OrderServiceTest.shouldPlaceOrder --db fixtures\shop\.codegraph\graph.db
scripts\codegraph.cmd coverage show --db fixtures\shop\.codegraph\graph.db
scripts\codegraph.cmd affected-tests "PricingCalculator.calculate" --coverage        rem 裸旗标 = 读取库内已导入覆盖率
scripts\codegraph.cmd test-impact select "PricingCalculator.calculate" --coverage .\jacoco-per-test --shadow
scripts\codegraph.cmd test-impact publish .\target\jacoco\test\OrderControllerTest.shouldCreateOrder.xml --test OrderControllerTest.shouldCreateOrder --db fixtures\shop\.codegraph\graph.db
```

Git Bash 用 `scripts/build.sh`、`scripts/codegraph.sh`，参数相同。没有便携工具链时，脚本退回系统 `java`（需 21+）与 `mvn`。

## MCP 接入

推荐一条命令写入仓库内配置（幂等合并、不覆盖冲突、不修改全局个人目录）：

```bat
scripts\codegraph.cmd install --repo D:\work\my-java-repo --write-rules
```

- 默认只写 `<repo>\.mcp.json`（`mcpServers.codegraph`）；`--client cursor` 写 `<repo>\.cursor\mcp.json`、`--client vscode` 写 `<repo>\.vscode\mcp.json`；`--client claude-code` 等价于 project；
- `--write-rules` 把规则围栏段写入仓库内 `CLAUDE.md`（若已存在）或 `AGENTS.md`（否则新建），`--rules-file NAME` 可指定；`--uninstall` 移除配置与围栏；
- 已有 `codegraph` 条目内容不同时默认 `conflict` 不覆盖，确认后加 `--force`；现有 JSON 非法时直接拒绝；`--dry-run` 只预览不落盘；
- 也可以手动把 `mcp.example.json` 的 `mcpServers.codegraph` 合并进客户端配置（`--db` 换成你已索引的图谱库）。

server 会通过 `instructions` + 资源 `codegraph://skill` 告诉模型怎么用工具。

### 暴露的 MCP 能力

| 名称 | 类型 | 参数 | 何时用 |
|---|---|---|---|
| `explore` | tool | `query`, `mode`(auto), `limit`(8), `includeSource`(true), `detail`(normal), `compact`(false), `maxTokens`(4000) | 入口工具：按关键字/符号检索，拿 symbol key；`mode=auto` 返回源码分组+调用链+影响摘要+相关测试+nextSteps，`flow` 看调用链，`area` 看包概览，`symbol` 仅匹配 |
| `callers` | tool | `symbol`, `depth`(1,≤3), `limit`(50), `includeImplementations`(true), `compact`(false), `maxTokens`(4000) | 谁调用了它（含调用点、tier）；默认沿接口/父类分发边（`DISPATCHES_TO`）扩展，查实现方法也能找回经接口调用的调用方 |
| `impact` | tool | `symbol`, `depth`(3,≤6), `limit`(100), `includeImplementations`(true), `compact`(false), `maxTokens`(4000) | 改动影响面：反向遍历 CALLS/EXTENDS/IMPLEMENTS/REFERENCES_TYPE/DISPATCHES_TO，按距离分层；比 callers 更宽 |
| `affected-tests` | tool | `symbol`, `depth`(4,≤8), `limit`(100), `includeImplementations`(true), `coverage`(可选：裸旗标/`@stored`/文件或目录/`标签=路径`), `shadow`(false), `compact`(false), `maxTokens`(4000) | 受影响测试选择：静态可达（`reason=static`）+ 覆盖率证据（`reason=coverage|both`，`evidence{static,coverage}`）；带 `confidence`/`runAllFallback`/`caveat`；传覆盖率时附 `coverage` 块，`shadow=true` 时附与全量测试的对比；聚合报告不归因到测试 |
| `change-context` | tool | `base`, `head`, `files`(数组或逗号串), `format`(json\|markdown), `compact`(false), `maxTokens`(4000) | git 改动（或指定文件）→ 变更符号 → 影响 → 测试 → 最小阅读集 → 风险分级；`base` 缺省看工作区 |
| `index-status` | tool | `sync`(false) | 图谱新鲜度与健康：stale、待同步改动、git 状态、覆盖率、索引锁、journal_mode；怀疑图谱过期时先看它 |
| `sync` | tool | `force`(true) | 立即增量同步（只重解析变化文件）；切分支/拉取/批量改动后用 |
| `overview` | tool | `limit`(10) | 仓库全景：规模/覆盖率、构建模块与依赖、包分布、Spring 路由/组件/JPA 实体/仓库、质量摘要（环/死代码/热点/复杂度） |
| `codegraph://skill` | resource | — | 使用技能 Markdown（Skills over MCP 的 MCP Resources 实现） |

5 个查询工具（explore/callers/impact/affected-tests/change-context）与 overview在每次调用前会做一次轻量自动 catch-up（30 秒冷却，可用 `CODEGRAPH_SYNC_COOLDOWN_MS` 或 `-Dcodegraph.sync.cooldownMs` 调整）；`index-status`/`sync` 不自动触发（`sync=true`/`sync` 工具显式触发）。

`symbol` 写法：全限定名 `com.acme.Foo`、`Class#method`、`Class.method`、`com.acme.Class.method`、唯一简单名、重载 `Class#m(String,int)`。

**输出预算（v0.2，v0.5 扩展）**：MCP 默认 `maxTokens=4000`（CLI 默认不限，`--max-tokens N` 打开）。超预算时 `explore` 按 `files 源码 → matches 源码 → matches 关系 → callPaths → tests → impact.top → area → files 条目 → nextSteps → matches 尾部`，其他工具按尾部条目裁剪（`affected-tests` 先裁 `shadow.allTests` 尾部再裁 `tests` 尾部），绝不从字符串中间截断；结果带 `budget{maxTokens,estimatedTokens,truncated,omitted,next}`。`compact=true` 把符号压成 `{key,kind,name,file,line}` 并去掉 `source/relations/signature`。8 个工具的 `tools/list` 紧凑 JSON 约 6.0 KB（v0.5 实测 5956 字节），`instructions` 约 1.4 KB（每会话注入一次）。

## 变更上下文（P0-4）

`change-context` / `codegraph change` 输入三种模式：`files`（显式文件清单，整文件算改动，不依赖 git）、`git-working-tree`（工作区 vs HEAD，含未跟踪 .java）、`git-diff-base`（`base...head`，默认 head=HEAD）。输出：

- `changedFiles`（行区间 / `wholeFile` / 符号数；未索引文件进 `unindexedFiles`）→ `changedSymbols`（`risk/score/impactCount/testCount/reasons`，最多分析 25 个符号）→ `impacted` → `tests`（带 `risk/reason/via/changedSymbol`）→ `minimalReadSet`（按优先级排序的阅读清单）→ `riskSummary{level,high,medium,low,untestedChanges,topRisks,caveat}`；`--markdown`/`format=markdown` 附完整报告。
- 风险口径（可复核）：影响面 ≥10 → +3、≥3 → +2、≥1 → +1；无静态可达测试且（有依赖或可调用）→ +1；声明首行/签名行被改 → +1；总分 ≥4 HIGH、2–3 MEDIUM、≤1 LOW；测试符号改动固定 LOW。**静态可达 ≠ 覆盖率**。
- `affected-tests` 每条测试新增 `risk`（1 跳 HIGH / 2 跳 MEDIUM / 更远 LOW）、`reason`、`via` 路径，顶层附 `caveat`。

## 新鲜度与并发（P0-5）

- `FreshnessManager`：`pendingChanges()` 扫仓库 `.java` 与 `files` 表按 `mtime+size` 轻量比较；`catchUp(force)` 有改动才跑增量索引，默认 30 秒冷却；冷却跳过时返回 `synced=false, skippedByCooldown=true`；同步失败不抛异常（`reason="sync-failed: ..."`），查询继续用现有图谱并在 `graph.coverage` 披露。
- `IndexLock`：`<db>.lock` 的 OS 文件锁，默认最多等 5 秒（`CODEGRAPH_INDEX_LOCK_WAIT_MS` / `-Dcodegraph.index.lockWaitMs`），超时抛「另一个索引进程正在写入图谱（锁文件: …）」；进程崩溃由 OS 释放。
- `codegraph status` / `index-status` 输出 `stale`、`pending{added,modified,removed,sample}`、`coverage`、`journalMode`、`indexLockHeld`、`lastAutoSync`、`hint`。

## 安装、自检与基准（P0-6 / P0-7）

- `codegraph install`：见上文「MCP 接入」；返回 `ok/action(created|updated|unchanged|conflict|removed|not-found)/written/dryRun/configFile/serversKey/db/dbExists/desiredEntry/rules/hint`。
- `codegraph doctor [--repo <dir>] [--db <file>]`：12 项只读检查（java/os/jar/db/graph/coverage/freshness/indexLock/journalMode/git/mcpConfig/rules），每条 `level=ok|warn|error`；无 error 时 `ok=true` 且退出码 0，否则退出码 1；缺库不抛异常而是给 error 报告。
- `codegraph bench --tasks <file.json> [--db <file>] [--runs N] [--max-tokens N] [--compact]`：进程内按任务集重复执行（预热 1 次 + N 次计时），输出 `p50Ms/p95Ms/minMs/maxMs/avgMs/bytes/estTokens`；`benchmarks/run_bench.py` 在外层串起 `index --full`、DB 大小、环境与 git 信息，生成 JSON 与 Markdown。基线与限制见 `word/05-基准测试报告.md`。

## 图谱模型

- **符号 key**：类型 `com.acme.Foo`（嵌套 `com.acme.Foo.Inner`）；方法 `com.acme.Foo#bar(String,int)`；构造器 `com.acme.Foo#<init>(...)`；字段 `com.acme.Foo#field`。
- **边**：
  - `CALLS`：方法/构造器调用；`new Foo()` 找不到显式构造器时连到 `Foo` 类型（置信度 0.6）。
  - `EXTENDS` / `IMPLEMENTS`：类型继承关系。
  - `REFERENCES_TYPE`：类型级依赖（字段/参数/返回值/局部变量/泛型参数/实例化），置信度 0.8。
  - `DISPATCHES_TO`（v0.4 / P1-2）：接口/父类方法 → 实现/覆写方法（如 `OrderRepository#save(Order)` → `InMemoryOrderRepository#save(Order)`）；`EXACT`，resolver 优先 `symbol-solver`（覆写解析，支持多层继承与泛型接口），`fast` 模式下由结构级兜底（同签名 + 类型层级传递闭包）产 `java-ast`。
  - Lombok 合成成员（v0.4 / P1-3）：`symbols.origin=lombok`；命中调用在 `auto` 为 `EXACT/symbol-solver`，在 `fast` 为 `EXACT/lombok`。
- **证据层级 `tier` + `resolver`（v0.2）**：每条边记录怎么来的，绝不把启发式边冒充精确边：
  - `EXACT`：**声明级解析成功**——v0.3 起默认由 Symbol Solver 解析到仓库内声明的 CALLS / 构造 / REFERENCES_TYPE，以及声明的 EXTENDS/IMPLEMENTS（`resolver=symbol-solver`，置信度 1.0）；
  - `INFERRED`：启发式层（`resolver=java-ast`）：接收者类型可判定 + 参数个数唯一匹配的方法调用、隐式构造指向类（0.6）、REFERENCES_TYPE（0.8）；`auto` 下 Solver 失败后的快速层兜底也落在这里；
  - `HEURISTIC`：多个重载候选取最优或参数类型不一致；
  - `NAME_ONLY`：仅凭全局唯一方法名兜底（0.3）；`fast` 模式会落边，`auto` 模式**不落边**（改记未解析 `SOLVER_UNRESOLVED`，避免跨类型假边）。
  - `resolver`：`symbol-solver`（JavaParser Symbol Solver 声明级解析）、`java-ast`（快速启发式）、`jdt`（Eclipse JDT 绑定解析，`--resolver jdt`）、`scip`（SCIP 索引导入，`--resolver scip`）、`lombok`（Lombok 合成成员在 `fast` 下的命中）；`stats`/`graph.coverage.edgesByResolver` 按来源计数。
- **未解析引用 `unresolved_refs`（v0.2，v0.3 增补原因）**：没解析成边的调用点（`TYPE_NOT_IN_GRAPH / METHOD_NOT_FOUND / AMBIGUOUS / RECEIVER_UNKNOWN / SUPER_NOT_IN_GRAPH / CONSTRUCTOR_NOT_FOUND`，以及 Symbol Solver 相关：`SOLVER_UNRESOLVED`＝Solver 无法解析（含 `auto` 下原本只会产出 `NAME_ONLY` 假边的情形）；声明方在仓库内但成员未命中记 `MEMBER_NOT_IN_GRAPH`）与未解析的继承/实现链。只披露、不建边；`REFERENCES_TYPE` 的未解析不入库（多为 JDK/外部库类型，避免噪声）。解析到**外部类型**（JDK/第三方库）的调用与类型引用被静默忽略：既不建边也不记未解析。
- **置信度**：1.0 声明级类型关系；0.8 类型依赖；0.6 隐式默认构造；0.3 全局唯一方法名兜底；0.5 super 构造兜底；方法调用按参数类型命中率（0.4–1.0）。
- **测试识别**：位于 `src/test/java`，或类名 `*Test/*Tests/*TestCase/*IT`，或方法带 `@Test` 等注解；测试类内所有方法/字段继承 `test=true`。
- **增量同步**：文件内容 SHA-256 存 `files.content_hash`；未变文件不重解析；变更文件整体替换符号、边与未解析引用；删除文件后清理悬空边与悬空未解析引用；解析失败的文件记哈希、`parse_ok=0`，不中断索引（下次哈希变化再试）。

**数据表（Schema v4，自动迁移旧 v1/v2/v3 库）**：`files`（含 `mtime`、`parse_ok`）、`symbols`（含 `complexity`、`origin`）、`edges`（含 `tier`、`resolver`）、`unresolved_refs`、`annotations`（`symbol_key,name,arguments,line`）、`modules` / `module_deps`（构建模型）、`coverage_methods`（v0.5：`symbol_key, class_name, method_name, descriptor, line, line_covered, line_missed, instr_covered, instr_missed, branch_covered, branch_missed, method_covered, test_label, matched_by`，唯一键 `(symbol_key, test_label)`；`test_label=''` 表示聚合覆盖，非空为按测试归因），`meta`（`repo_root` / `last_indexed_at` / `indexed_at` / `schema_version` / `resolver_mode` / `git_commit` / `git_dirty` / `scip_file`），DDL 见 `graph/Schema.java`。旧库打开时自动 `ALTER TABLE` 补列并按 `kind/confidence` 回填 tier（v3 加列、v4 `CREATE TABLE IF NOT EXISTS coverage_methods`），再下一次 `index` 用新规则重算。

**查询结果里的 `graph` 状态块（v0.2，v0.3 增补）**：每个查询结果附 `graph{indexedAt, stale, commit?, dirty?, resolver, coverage{parsed, failed, unresolvedRefs, edgesByTier, edgesByResolver, exactRatio}}`（`resolver` 为解析模式 `fast|auto|solver|jdt|scip`）；P0-5 起 `stale` 由 `FreshnessManager` 按 `mtime+size` 轻量比较得出（MCP 查询前会自动 catch-up，所以正常路径下 stale 很快被消除）。`callers` 结果在存在同名未解析调用点时附 `unresolvedCalls` 并在 `note` 里提示。

## 解析模式与 classpath（v0.3 / P1-1）

- `--resolver fast|auto|solver`（默认 **`auto`**）：
  - `fast`：v0.2 纯 AST 启发式（`java-ast`），最快，但会有跨类型同名假边（`NAME_ONLY`）与撞名误连（如 `java.util.List` 连到仓库内 `List`）；
  - `auto`：Symbol Solver 优先，失败回退 `fast`；兜底结果若只是 `NAME_ONLY` 则不落边、记 `SOLVER_UNRESOLVED`；
  - `solver`：严格模式，Solver 失败只记未解析不兜底（适合 CI 校验精度）。
- Classpath 来源（按优先级）：`--classpath <p1;p2>` 显式给 → 源码根（由 `.java` 的 `package` 反推）→ 仓库内 `lib/`、`libs/`、`local-lib/` 的 jar、`target/classes`、`build/classes/java/{main,test}` → `ClasspathInference` 从 `pom.xml`（parent 继承 / `<properties>` / `dependencyManagement` / 跳过 optional 与 system）/ `build.gradle(.kts)` 解析依赖并在本地仓定位 jar，再读取每个 jar 同目录的 `<a>-<v>.pom` 递归展开**传递依赖**（compile/runtime 非 optional，深度 ≤ 4、坐标 ≤ 600、jar ≤ 200）（`-Dcodegraph.m2.repo` → 环境变量 `CODEGRAPH_M2_REPOSITORY` → `~/.m2/repository`，多仓用路径分隔符或 `;`）→ JDK 反射（`ReflectionTypeSolver`）。
- 解析规则：解析到仓库内声明 → `EXACT`（1.0，`symbol-solver`）；解析到外部类型 → 静默忽略；声明方在仓库内但 key 未命中 → 构造器按参数个数匹配唯一构造函数 / 回退类型符号，方法按参数匹配唯一候选，枚举 `values()`/`valueOf(String)` 指向枚举类型，否则记 `MEMBER_NOT_IN_GRAPH`。
- `meta.resolver_mode` 与请求模式不一致时**自动全量重建**（v0.2 的 `fast` 旧库首次用 v0.3 索引会自动重建）；`sync`/自动 catch-up 沿用库中记录的模式。
- `fast` / `auto` 在 `record` 缺省成员上的行为：索引层补齐组件访问器 `fqn#name()` 与规范构造器 `fqn#<init>(...)`；旧式调用 `new Point(1)`（逐参）由 `fast` 层按参数个数匹配到规范构造器 → `INFERRED`（`resolver=java-ast`）。

### P2 精确模式 `--resolver jdt|scip`（v0.5 / v0.5.1）

- `jdt`（Eclipse JDT 绑定解析）：新增依赖 `org.eclipse.jdt:org.eclipse.jdt.core:3.40.0`（EPL-2.0，见 `NOTICE`）。`indexer/JdtResolver` 对每个源文件新建 `ASTParser`（`setResolveBindings(true)`、`setEnvironment(classpath, sourcepath, null, true)`、`JavaCore.setComplianceOptions(VERSION_21, ...)`），遍历调用点用 `IMethodBinding.getMethodDeclaration()` / `getErasure().getQualifiedName()` 及 `CreationReference.resolveMethodBinding()` 取声明级绑定；同一行多个调用按游标（`相对路径#line|方法名|参数个数`）配对；跳过匿名/局部类型声明（`<local>` owner → 外部）。命中仓库内声明的 `CALLS`/`EXTENDS`/`IMPLEMENTS`/`REFERENCES_TYPE` 标 `EXACT`、`resolver=jdt`；未命中的调用交给 `auto` 的 Solver/启发式兜底。
  - **v0.5.1 性能**：`PreciseResolver.prepare(relPaths)` → `JdtResolver.prepare` 用 `ASTParser.createASTs` 批量建 AST（一次 classpath/环境初始化，失败静默退回逐文件懒解析；`precise.batchParse=true`、`parsedFiles` 全量）；事实按「行号 → 事实」索引，`resolveCall` O(1)。`JavaFileAnalyzer(solver, resolveCallsWithSolver)`：JDT 生效且仓库未用 Lombok（`LombokSupport.usesLombok`）时跳过逐调用点 Solver 解析；使用 Lombok 的仓库保留 Solver 解析调用点（JDT 无注解处理，看不到 builder/getter 合成成员）。
- `scip`（导入 scip-java 索引）：`indexer/ScipResolver` 内置最小 protobuf wire 读取器（不引 protobuf 依赖），解析 `index.scip`：`Index` 的 field 2 为 `Document`（1=相对路径，2=Occurrence），`Occurrence` 取 range 首行、symbol、roles（跳过 Definition/字段/`local ` 符号）。SCIP symbol `<scheme> <manager> <package> <version> <descriptors>` 映射为图谱 key：`#<init>().` 为构造器、`#m().` 为方法、`#` 结尾为类型；调用按 `(文件, 行, 方法/构造器名, 参数个数)` 游标匹配。索引文件查找：`--scip <file>` > 库中 `meta.scip_file` > `<repo>/index.scip`。命中边标 `EXACT`、`resolver=scip`。
  - **v0.5.1 真实 scip-java 0.12.3 兼容**：反引号转义（`` `#`<init>` ``、`` `status` ``）去反引号；重载消歧后缀 `(+90)` 截断；构造调用只取与源码 `new` 类型简单名一致的 owner 事实（`<init>` 与类型符号合并去重）；形参/局部变量符号 `Owner#method().param.` 不再被当作方法事实（`parseSymbol` 忽略）；`RawCall` 增 `nameLine`（方法名记号行），`resolveCall` 优先按 `nameLine` 收集、空则退回表达式起始行，游标按命中行分组（多行链式调用 `.stream()\n.map(...)` 对齐到记号行）。
  - **真实 SCIP 生成（开发期手工流程，scip-java 不随产品分发）**：① 从 `scip-java_2.13-0.12.3.jar` 解出内嵌 `semanticdb-plugin.jar`；② `javac -cp <deps> -processorpath semanticdb-plugin.jar "-Xplugin:semanticdb -sourceroot:<repo> -targetroot:<out>" -d <classes> <sources>`；③ `java -cp "lib\scip-java_2.13-0.12.3.jar;lib\*" com.sourcegraph.scip_java.ScipJava index-semanticdb --output index.scip <targetroot...>`；④ `codegraph index <repo> --resolver scip --scip index.scip`。实测：自身 79 文档 / 49,764 occurrence / 23,136 调用事实 → 4408 边（scip 4063 + solver 345）、未解析 0，与 JDT 边集合逐条一致；fixtures/shop 真实夹具（`src/test/resources/scip/shop-index.scip`，10 文档 / 373 occurrence）→ 53 边全 EXACT、未解析 0。
- 回退与记录：`jdt`/`scip` 不可用（缺文件/损坏/初始化异常）不中断索引，回退到 `auto`（有 `symbol-solver` 时）或 `fast`，`index` 输出 `preciseInfo{fallback: "scip-unavailable: ..."}` 并打 stderr 警告；`meta.resolver_mode` 记为实际生效模式，`sync` 沿用。
- 许可：JDT 及传递依赖（`org.eclipse.*` EPL-2.0、`org.osgi.*` EDL-1.0、JNA LGPL-2.1+/Apache-2.0）随 fat jar 分发；`--resolver jdt` 才会加载，其余模式不加载这些类。scip-java 仅开发期下载用于生成验证夹具，不内嵌、不随产品分发（`NOTICE` 已注明）。

## JaCoCo 覆盖率驱动测试选择（v0.5）

- **导入**：
  - `coverage import <jacoco.xml> [--test <label>] [--reset] [--db <file>]`：聚合报告（无 `--test`）写入 `test_label=''`；按测试报告用 `--test` 归因到测试标签（`CoverageLoader.resolveLabel` 解析为图谱测试符号 key：先精确 symbol key，再 `Class.method` → `Class#method`，再类名展开为其测试方法，最后保留原串；多重载优先 `test=true`）。
  - `coverage show|status`、`coverage clear`；`stats` 输出 `testCoverage{rows, coveredRows, aggregateRows, labels, labelCount}`。
  - `test-impact publish <xml> [--test <label>] [--reset]` 等价于 `coverage import` 并返回 `published=true`；`test-impact select <symbol> [...]` 等价于 `affected-tests`。
- **规格串 `--coverage [spec]`**（CLI 位置参数 / MCP `coverage` 字符串）：
  - 不传（MCP 缺省 null）= 不启用；
  - 裸旗标（CLI `--coverage` 无值）或 `@stored` = 读取库内已导入覆盖率；
  - 否则按 `;`/`,`/平台路径分隔符切分，每项可为单个 XML、目录（目录内每个 `*.xml`：文件名去 `TEST-` 前缀后为 `jacoco|report|report-aggregate|aggregate|jacoco-report` 视为聚合，否则视为测试标签）或 `标签=路径` 显式归因。文件不存在或解析失败快速失败（CLI 退出码 2 / MCP `isError`）。
- **映射到图谱符号**（`CoverageMapper`）：对 `report/package/class/method` 的 `parent_key=类key` 的 METHOD/CONSTRUCTOR 符号四级匹配：① 方法行号 == 报告 `line` ② 方法名 + 参数个数（JVM 描述符参数计数 vs key 括号内逗号计数）③ 同名唯一 ④ 隐式默认构造器（图谱无任何 CONSTRUCTOR 符号时）回退到类型符号 `type-fallback`。`covered = METHOD 计数器覆盖>0 || 行覆盖>0 || 指令覆盖>0`；未匹配方法不入库，计入 `unmatched` 并在导入结果给出 `unmatchedSample`（≤10）。
- **`affected-tests` 输出**（v0.5 起每条测试项）：
  - `reason`：`static`（仅静态可达）| `coverage`（静态不可达但 per-test 覆盖率显示覆盖了相关符号，新增条目 `edgeKind=COVERAGE`）| `both`；旧的文字理由在 `why`；
  - `confidence`（数值 0.9/0.75/0.5）与 `evidence{static, coverage}`，`via` 链（COVERAGE 条目从测试符号链到被覆盖符号），`distance/reachedThrough/risk` 照旧；
  - 顶层 `confidence{level, score, basis}`：`static-only→low/0.3`、`coverage-empty→low/0.2`、`coverage-target-not-covered→low/0.25`、`static+aggregate-coverage→medium/0.55`、`static+per-test-coverage→high/0.85`（证据不完整 `medium/0.6`）；
  - `runAllFallback = !（per-test 覆盖率可用 && 目标被覆盖 && 所有建议测试都有覆盖证据）`；
  - 传覆盖率时输出 `coverage{provided, aggregate, perTestAttribution, sources[], totalMethods, matchedMethods, unmatchedMethods, target{covered, methods[]}, impactedCoveredCount, impactedTotal}`；`shadow=true` 输出 `shadow{enabled, suggestedCount, allCount, suggested[], notSuggestedCount, notSuggested[], extraInSuggested[], allTests[]}`；
  - **口径**：聚合报告不归因到测试——建议的测试仍是 `static`，只有整体置信度升到 `medium`、`runAllFallback` 仍为 `true`；只有按测试拆分的报告才产生 `coverage`/`both` 并可能关闭 `runAllFallback`。覆盖率可能过期，gating 前需重新导入；先 `--shadow` 观察建议集与全量差异再启用跳过。

## 分发边 / Lombok / 框架语义 / 构建模型（v0.4 / P1-2、P1-3）

- **分发边（P1-2）**：Solver 路径用 `resolveOverrides()`（`declaringType().getAllAncestors()` 的方法签名比对，泛型接口按 `describe()` 归一）生成 `DISPATCHES_TO`；`fast` 模式或无 Solver 时由结构级兜底生成（同 `#name(ParamKey)` 签名 + 类型层级闭包，两端非 static/private）。`callers`/`impact`/`affected-tests` 的 `expandRoots` / `withDispatch` 沿分发边双向扩展（最多 16 跳），可用 `includeImplementations=false` / `--no-implementations` 关闭；结果带 `includeImplementations` 字段。
- **Lombok（P1-3）**：`indexer/LombokSupport` 仅在文件 `import lombok.*` 或注解名为 `lombok.*` 时生效；支持 `@Data @Value @Getter @Setter @NoArgsConstructor @AllArgsConstructor @RequiredArgsConstructor @Builder @Slf4j @Log @Log4j2 @CommonsLog`，合成 getter/setter/构造器/静态 `builder()` + 嵌套 `XBuilder`（链式 `name(x)` 返回 builder、`build()` 返回外层类型）/日志字段 `log`；合成节点带 `origin=lombok`。Solver 侧通过 Lombok 感知的编译单元缓存（`LombokCuCache`/`LombokCuListCache`）让 `JavaParserTypeSolver` 看到同一批合成成员。
- **构建模型（P1-3）**：`indexer/BuildModel.scan()` 扫描 Maven `pom.xml`（`<modules>/<module>` + 模块间 `<dependency>`，解析 parent 与 `${project.version}`，XML 禁 DOCTYPE/外部实体）与 Gradle `settings.gradle(.kts)` 的 `include` + `build.gradle` 的 `project(':x')`，写 `modules`/`module_deps`；单模块仓库记根模块。不执行 mvn/gradle。
- **框架语义（P1-3）**：`analysis/FrameworkAnalyzer` 基于 `annotations` 表推导：
  - Spring MVC 路由：`@RestController/@Controller` 类级 `@RequestMapping` 前缀 + 方法级 `@GetMapping/@PostMapping/@PutMapping/@DeleteMapping/@PatchMapping/@RequestMapping`（`value`/`path`/位置参数，无参映射使用类级前缀，`RequestMethod.X` 解析 HTTP 方法）；
  - 组件与注入：`@RestController/@Controller/@Service/@Repository/@Component/@Configuration/@ControllerAdvice/...` + 字段 `@Autowired/@Inject/@Resource` 依赖；
  - JPA 实体：`@Entity/@Embeddable/@MappedSuperclass`、`@Table(name=...)` 或默认蛇形表名、`@Id/@EmbeddedId` 字段；
  - Spring Data 仓库：`@Repository` 或继承仓库内 `*Repository`/`JpaRepository`/`CrudRepository` 类型的接口/类。
- CLI：`cycles [--kind calls|types|all]`、`dead-code [--include-public]`、`hotspots`、`coupling`、`complexity`、`overview`、`report [--out file.md] [--check] [--json]`、`watch [--interval ms] [--max-polls N]`。

## 已知限制（v0.8.51，另见 word/12 / word/13 全量体验测试与排期）

- **JDT 完整接管的边界**：无 Lombok 仓库不再启用 Solver（`precise.solver=skipped`），绑定失败的文件退回 AST 简单名解析（`INFERRED`、不记 `TYPE_NOT_IN_GRAPH`）；Lombok 仓库保留 Solver（`solver=enabled`，JDT 无注解处理）；源码根发现上限 1024，JDT 完整接管使用全部根（Symbol Solver 仍只取前 128 个以控制内存/初始化成本）；varargs 覆写已按组件类型与符号 key 对齐（v0.8.1）；SCIP 模式仍以 Solver 为回退。
- **workspace 发现与校验的边界**：`workspace init` 默认只扫直接子目录（`--deep` 等价 `--depth 3` / `--depth 1..5` 递归，遇到仓库目录停止深入）；`Workspace.isRepoDir` 还识别「直接 `src/` 目录下任意深度存在 `.java`」的布局（v0.8.51，如 `src/com/example/Foo.java`），但无构建标记、无直接 `src/` 目录且浅层 ≤2 层无 `.java` 的布局仍识别不到（避免把仅含子仓库的分组目录误判为仓库）；`workspace add --force` 只跳过目录类型校验、不跳过路径重叠校验；`workspace status.unlisted` 默认扫描 2 层（`--deep` 等价 3、`--depth 1..5` 可加深）。
- **跨仓冲突隔离的边界**：隔离只在配置了 workspace 清单且同名 FQN 由 ≥2 个清单仓库声明时生效（首个仓库保留原名，其余 `<repo>::<key>`）；跨仓按 FQN 引用冲突类型时无法区分意图，canonical 优先（未声明该类型的第三仓库引用也归 canonical）；单仓库内重复 FQN 仍以最后写入者为准；隔离决策变化会触发一次全量重建（`workspace_scope_sig` 比较）；`workspace init` 只扫描直接子目录、`workspace add` 只校验目录存在；需要严格排除重复声明仍用 `workspace exclude`。
- **真实仓库首选依赖预取**：classpath 推断只读本地仓；接入真实 Maven 项目前建议 `mvn dependency:go-offline` 并把 `CODEGRAPH_M2_REPOSITORY` 指向依赖所在本地仓（或 `--classpath`）。Hutool 5.8.48 缺依赖时 `auto` 未解析 9,844、`jdt` 9,192；预取（557 MB 独立仓）后降到 **2,377 / 1,637**（EXACT 97.2% / 99.7%）。未解析大头 `TYPE_NOT_IN_GRAPH` 是「指向 JDK/第三方外部类型的引用」口径，不是仓库内错误（详见 `word/10`）。
- **真实仓库规模与速度**：Hutool（2,277 文件 / 26,945 符号）`--full` 约 172.5 s（auto）/ 179.5 s（jdt，含 Lombok 保留 Solver，≈1.04×）；Sa-Token（1,034 文件 / 6,647 符号，无 Lombok、依赖未预装）`auto` 110.3 s vs `jdt` **55.8 s（快 2.0×）**；SCIP 未在真实大仓跑（仍需外部 `index.scip`）；未采集峰值内存/GC；`auto` 在复杂重载/链式表达式仍有少量误配（Hutool only-auto 773 条中含 `Assert.isTrue`/`MapUtil.join` 等样例），精度要求高时用 `jdt`。
- **`--resolver jdt` 效果因仓库而异**：无 Lombok 仓库明显提速（跳过逐调用点 Solver 解析）；使用 Lombok 的仓库保留 Solver 兜底（JDT 无注解处理），与 `auto` 接近。
- **SCIP 依赖外部索引**：`--resolver scip` 只消费 `scip-java`（0.12.3 实测）生成的 `index.scip`；索引须与源码版本同步重新生成，否则按行错配；同一行同名同参调用的配对依赖 occurrence 顺序（当前自身工程与 fixtures 样本与 JDT 边集合逐条一致）；scip-java 仅开发期验证使用，不随产品分发。
- **JDT 的代价**：fat jar 25.8 MB → **40.4 MB**（Eclipse JDT 及传递依赖）；自身工程 `--full` 略慢于 `auto`（v0.5.1 自身工程 14.9–15.8 s vs 12.3–13.2 s，0.5.0 为 16.4–17.4 s，约提速 10%）；真实仓库上无 Lombok 时 **jdt 比 auto 快 2.0×**（Sa-Token 55.8 s vs 110.3 s），有 Lombok 时 ≈1.04×（Hutool）；主要耗时为 JavaParser/Solver 的逐文件分析（~10.6 s），JDT 批量解析 2.9 s；使用 Lombok 的仓库保留 Solver 逐调用点解析（无提速）；classpath/测试依赖（JUnit 等）缺失时相关调用仍留未解析或回退 `symbol-solver`。
- **`CODEGRAPH_M2_REPOSITORY` 口径**：classpath 推断默认只看 `~/.m2/repository`；本项目依赖位于 `DLC/m2-repository`，不带该变量（也不传 `--classpath`）时自身工程 `auto` 未解析会从 44 膨胀到 1834、`jdt` 从 0 膨胀到 1745（`word/05` §9 的 p3 数据即无该变量口径，不能与 p4/v0.5.1 数据横比）。
- **覆盖率口径**：聚合 JaCoCo 报告不能归因到具体测试 → 不产生 `coverage`/`both`、不关闭 `runAllFallback`；per-test 报告需按测试拆分（或 `标签=路径` 显式归因）；覆盖率可能随改动过期，需重新导入；测试标签解析不到图谱测试符号时保留原串、不产生覆盖证据；动态代理/反射调用静态不可达时由覆盖率补条目的前提是测试标签能映射到图谱测试符号。

- **classpath 不完整时精度会退回启发式层**：`ClasspathInference` 已递归解析本地仓库中 jar 的发布 pom 传递依赖（自身工程纯 pom 推断未解析 855 → 47），但父 pom/BOM import/profile、无法下载的 jar 与动态版本（`LATEST`/`RELEASE`/范围）仍可能缺失；必要时用 `--classpath` 显式给完整依赖（`mvn dependency:build-classpath`）或设置 `CODEGRAPH_M2_REPOSITORY`。
- 复杂链式泛型流式调用（`u.stream().map(...).toList()`、`Comparator.comparingInt(...).thenComparing(...)`）Solver 仍可能失败（v0.5.1 `auto` 44 条未解析：SOLVER_UNRESOLVED 24 / TYPE_NOT_IN_GRAPH 10 / METHOD_NOT_FOUND 8 / AMBIGUOUS 2；`--resolver jdt` 与真实 `--resolver scip` 均为 0）；Lambda 形参推断、反射与框架回调（注解驱动、SPI）不做。
- **分发边**只覆盖仓库内类型：通过 Lambda、匿名类实现的方法，或实现外部接口（如直接 `extends JpaRepository`）的类型不建 `DISPATCHES_TO`；外部接口本身不落边。`cycles(types)` 包含字段引用 `REFERENCES_TYPE`，字段互引会成环；`coupling` 未计 `DISPATCHES_TO`；`dead-code` 为启发式（public 默认只计数，反射/框架回调不可见；工具类私有构造器已豁免）。
- **框架语义**只读注解：不解析 XML 配置、自定义组合注解或运行时 Bean 装配；缺少 `@Repository` 且仅继承外部 `JpaRepository` 的接口不会被识别为仓库。
- **Lombok** 不生成 `@EqualsAndHashCode`/`@ToString` 之外的成员；`@Slf4j` 等只补日志字段，不补日志库方法；未 import `lombok.*` 的同名注解不触发。
- **构建模型** 静态解析：Gradle 只支持 `project(':x')` 与 `settings` 的 `include` 静态字符串，不支持 Kotlin DSL 变量/version catalog；Maven 不展开 profile 与 import BOM。
- 索引变慢：`auto` 约是 `fast` 的 1.3×（fixtures/shop 518 → 约 650 ms）到 3.2×（自身 1655 → 5222–6201 ms），查询延迟基本不变。
- 重载消歧：Solver 路径按声明级解析；`fast` 兜底路径仍靠参数个数 + 可推断的实参简单类型，参数类型完全未知且同参数个数重载并存时取首个候选（`tier=HEURISTIC`）。
- 方法 key 对 varargs 记组件类型（如 `run(String...)` → `run(String)`）；调用与覆写匹配已按变长参数兼容（v0.8.1）。
- `explore` 是 token 打分检索，不做语义向量检索；中文查询请保留英文标识符。`mode=fts`/`docs` 在 FTS 无命中且查询非空时用 LIKE 做逐词 AND 子串兜底（不改变 unicode61 索引本身；v0.8.3 中文兜底、v0.8.4 多词逐词 AND、v0.8.5 起任意查询含驼峰/英文子串均回退；无命中时大库有全表扫描成本）。显式 `--classpath` 记录在元数据 `classpath` 中，自动同步沿用（v0.8.4）；显式 classpath 变化会触发一次全量重建（v0.8.5）。Gradle 依赖推断支持 `'g:a:v'` 与 `group:/name|module:/version:` map 写法（v0.8.5；不支持变量/version catalog）。SCIP 索引路径/内容（大小/mtime）变化会触发一次全量重建（v0.8.6，`--full` 未传 `--scip` 时沿用库中记录）；LIKE 兜底片段大小写不敏感定位（v0.8.6）；损坏 `repo_root` 元数据在查询/`change-context`/`/api/doctor` 中按降级处理（v0.8.7）；CLI 布尔旗标 `--html`/`--ci`/`--launcher`/`--http` 与可选值选项 `--include-implementations` 解析修正（v0.8.7）；ADR 编号按已有最大编号+1（v0.8.8）；`change-context` git 差异含删除文件（v0.8.8）；死代码有效可见性按最外层类型可见性降级（v0.8.9）；`report --html` 的 `bytes` 按 UTF-8 字节数（v0.8.9）。`Git.run` 与 `install` 的 java 版本探测改为并发读流 + 按超时强制终止（v0.8.10；被终止的子进程可能留下其自身派生的孙进程）；`JaCoCoXml` 解析根下 `<sessioninfo id>` 填充 `Report.sessions`，`coverage import` / `test-impact publish` 输出 `sessions`（v0.8.10；不解析 start/dump 时间戳，`coverage show` 不存会话）。静态托管直接使用 `getRequestURI().getPath()`（已解码一次），不再二次 `URLDecoder`（v0.8.11；文件名含 `#`/`?` 仍需客户端正常 percent-encode）；`memory search` 无库兜底关闭目录流并跳过 `*.md` 目录（v0.8.11；仍只扫仓库根或 `.codegraph/adr` 一层）；`change-context --markdown` 排序副本，不改变 JSON 中 `changedSymbols` 顺序（v0.8.11；markdown 表格仍按分数降序）。布尔旗标 `--flag=value` 仅接受布尔字面量（v0.8.12）；`workspace add` 拒绝任意路径段为 `..` 的相对路径（v0.8.12；不折叠中间 `.` 段）；`SourceScanner` 与 `rebuildDocuments` 跳过 `临时产物`（与 `Workspace.SKIP_DIRS` 一致，v0.8.12；`SourceScanner` 仍不跳过 `.vscode`，`rebuildDocuments` 深度上限仍 8 层）。`memory` 各子命令只认 `.codegraph/adr` 下普通 `.md` 文件（v0.8.13）；`sync` 在 `no-index`/`repo-missing`/`sync-failed` 返回退出码 1，`install` 冲突（`ok=false`）返回 1（v0.8.13；此前依赖 0 的脚本需改读 JSON 的 `reason`/`synced`）。`memory` 读取 ADR 按 UTF-8→GBK 回退（v0.8.14；写入仍为 UTF-8）；`workspace status` 的 `unlisted` 排除 `excludes` 命中的仓库（v0.8.14）；`Workspace.withoutRepo(null, ...)` 防御性容忍 null（v0.8.14；CLI 仍要求清单存在）。MCP `ToolArgs.boolValue` 对非法布尔字符串抛参数错误（v0.8.15；此前静默 false）；`intValue` 仅接受整数值的浮点（`"8.5"` 报错；Number 类型此前按 `intValue()` 截断，v0.8.18 起 Number 与字符串统一拒绝小数/越界）；`memory add` 标题换行折叠为空格、`--symbols` 去空白去空项并统一以 `", "` 连接（v0.8.15）。`--include-implementations` 校验与 Args 口径统一，接受 `true/false/1/0/yes/no/on/off`（v0.8.16；此前只认 true/false）；`memory` 未显式 `--db` 时默认库随 `--repo` 定位 `<repo>/.codegraph/graph.db`（v0.8.16；未传 `--repo` 时仍为当前目录）；`rebuildDocuments` 读取 Markdown/ADR 按 UTF-8→GBK 回退（v0.8.16；写入仍为 UTF-8）。MCP `change-context` schema 补 `head`（v0.8.17；stdio 端此前因 `additionalProperties=false` 拒绝 `head`）；`serve` 未传 `--port` 时 `PORT` 环境变量按 1..65535 中文校验（v0.8.17）；`Workspace.isExcluded` 的 `**/X` 同时匹配根目录与子目录下的 `X`（v0.8.17）。MCP HTTP `tools/call` 补齐 `inputSchema` 校验（`required`/`additionalProperties=false`/`enum`/范围/类型，与 stdio 一致，保留整数值字符串浮点与布尔字面量容错，v0.8.18）；`workspace init/status` 显式 `--depth` 优先于 `--deep`（v0.8.18）；CLI 缺值选项（如 `--limit` 后无值）报「缺少值」错误而非回退默认值（v0.8.19，仅 `--coverage`/`--include-implementations` 允许裸旗标）；`test-impact select` 接受其用法提示中的全部选项（v0.8.19）；`workspace init` 已有清单且未传 `--force` 直接返回 `exists`（v0.8.19）；HTTP `tools/call` 的 `arguments` 必须是 JSON 对象，schema 声明 `type` 的可选参数不接受 `null`，`items.type=string` 的数组只接受字符串元素（v0.8.19）；`bench` 任务级 `compact`/`maxTokens` 优先于 CLI 全局值，任务参数整数拒绝小数/越界、布尔按统一字面量口径（v0.8.20）；HTTP 只读接口布尔查询参数非法值 400，`/api/report` 的 `format` 仅接受 `json/html/markdown`（v0.8.20）；CLI `--db=`/`--out=` 空值报「不能为空」（v0.8.20）；CLI `--repo/--web/--host/--mode/--detail/--resolver/--files/--scip/--file/--path/--client/--rules-file/--tasks` 显式空值报「不能为空」，`--base/--head` 自 v0.8.31 起也拒绝显式空值（`--coverage/--symbols/--content` 仍允许空值，v0.8.21）；HTTP 查询参数非法 percent 编码返回 400（v0.8.21）；`change-context` 只拒绝 `..` 路径段（v0.8.21）；`MiniJson` 严格校验 JSON 数字与控制字符（v0.8.21）；CLI `--coverage/--test/--min-exact-ratio/--java/--jar` 空值报「不能为空」，`index ""`/`coverage import ""`/`test-impact publish ""` 报用法（v0.8.22）；MCP HTTP 缺 `Mcp-Session-Id` 的请求返回 400，`id:null` 视为请求并回 `id:null`，无会话通知 202 空体（v0.8.22）；CLI/HTTP 数值空值与 HTTP `mode/detail/format/coverage` 空值报「不能为空」/400，覆盖率规格 `label=` 空路径与仅分隔符报错（v0.8.23）；已索引文件变为语法错误后解析失败会清理该文件旧符号/边/未解析引用/注解并剪除悬空边，不再保留过期符号（v0.8.24）；`explore/callers/impact/affected-tests/test-impact select` 的查询/符号位置参数为空或纯空白时报「用法」错误（退出码 2，v0.8.25）；workspace 子命令显式传空/纯空白 workspace 目录时报「workspace 目录不能为空」（退出码 2，v0.8.26；省略目录参数仍默认当前目录）；`change --files` 仅逗号分隔，显式仅分隔符（`","`）或 HTTP `files=`/`files=,` 报错（v0.8.27；省略 `--files` 仍为 git 模式）；`serve --cors=`/纯空白报「参数 --cors 不能为空」（退出码 2，v0.8.28；省略 `--cors` 仍默认 `*`）；正常→语法错误或 `parse_ok=0`→恢复解析会各触发一次全量重建，保证未变调用方的边/未解析引用一致（v0.8.29；新增/删除文件仍增量）；`mcp --http --token=`/纯空白报「参数 --token 不能为空」（退出码 2，v0.8.30；省略 `--token` 仍读取 `CODEGRAPH_MCP_TOKEN`）。`change --base=`/`--head=` 与 HTTP `/api/change-context?base=`/`?head=` 显式空值报「不能为空」（CLI 退出码 2 / HTTP 400，v0.8.31）；HTTP 显式空布尔查询参数（`source/compact/shadow/check/markdown`）400（v0.8.31）；`watch --max-polls 0` 允许不限轮询次数（v0.8.31，范围 0..100000）。`workspace exclude` 现按 JDK glob 完整支持 `?`/`[...]`/`{...}` 并让 `**/dir` 命中目录路径（v0.8.32；非法 glob 仍静默忽略）；`report --out` 指向目录或不可写位置报中文参数错误（v0.8.32，退出码 2）。JDT 解析与 pom/Gradle 读取现与 `JavaFileAnalyzer` 同口径支持 UTF-8→GBK 回退和 UTF-8 BOM（v0.8.33；其它编码如 UTF-16 仍不支持）。Installer/Doctor 的规则段与 MCP 配置读取亦统一 UTF-8→GBK 与 BOM 剥离（v0.8.34；写回仍为 UTF-8）；HTTP `/api/graph` 省略 `q` 时改为当前图入度最高节点作为中心，不再写死夹具符号 `placeOrder`（v0.8.34）。源码根反推的 `SolverContext.readPackage`、workspace 清单、bench 任务文件与 JaCoCo XML 亦统一 UTF-8→GBK 回退并剥离 BOM（v0.8.35）；`Git` 输出解码对 GBK 报错回退，`ProjectIndexer` 写 git 元数据改用带超时/并发读流的受控调用（v0.8.35）；MCP HTTP 请求体容忍 UTF-8 BOM（v0.8.35）。MCP 工具 `affected-tests.coverage`、`change-context.base/head/files` 显式空白/空数组在 stdio 与 Streamable HTTP 两端均报参数错误，不再静默退回 `@stored` 或 git 工作区模式（v0.8.36）；CLI `cycles --kind=` 与 HTTP `/api/analysis/cycles?kind=` 空值报「参数 kind 不能为空（仅支持 calls | types | all）」，非法值文案改为三端通用的「参数 kind 仅支持…」（v0.8.36）。workspace 清单存在但无法解析时 `workspace add` 不再静默覆盖、`list/remove/exclude/init` 报「清单格式非法」、`status` 输出 `manifestError`、`doctor` 给 `workspace` warn（v0.8.37；索引与 freshness 扫描路径仍把坏清单当「无清单」，不阻断索引）；同名叶目录 `workspace add` 退化为相对路径作展示名，`workspace remove` 匹配多个时要求改用路径（v0.8.37）；`workspace exclude` 拒绝非法 glob 与 `..` 段，`add/exclude/unexclude` 在 `normPath` 前拦绝对路径（v0.8.37）；`change --files` 越界/非法路径输出 `rejectedFiles`（CLI/MCP/REST 三端共用，v0.8.37）；v0.8.50 起同时输出 `rejectedFileDetails`（`{input, reason, detail}`，reason 为 `path-traversal`/`outside-repo`/`repo-root`/`invalid-path`/`empty-input`，`detail` 为中文说明；`--markdown` 报告同步列出；`rejectedFiles` 字符串列表保留兼容）。install 显式 `--jar` 指向不存在/非 `.jar` 文件、显式 `--java` 为路径写法但文件不存在、显式 `--db` 指向目录等非普通文件时报错并拒绝写入（v0.8.38）；v0.8.49 起省略 `--jar` 的自动推断也校验（找不到 fat jar 时 fail fast 并提示 `--jar`/构建命令）、显式 `--java` 裸命令名须能在 PATH 中找到（Windows 兼容 PATHEXT；不校验版本，`doctor` 仍检查 JDK 21+）、`--db` 不存在仍允许但其最近已存在祖先必须是目录；`coverage import`/`test-impact publish`/`bench --tasks`/`memory add --file` 对目录报「不存在或不是普通文件」（v0.8.38）。`memory` 各子命令要求 `--repo` 是已存在目录；`memory add` 拒绝同时给出 `--content` 与 `--file`；`install` 客户端配置/规则文件路径已是目录时 fail fast（v0.8.39）。`watch` 只对确定性失败回调事件（`--interval` 内连续失败会每轮输出，需自行中断）；`--db` 目录报错文案统一但不改变行为（v0.8.40）。workspace 路径大小写不敏感匹配只在 Windows（os.name 探测）生效，Linux 上 `Shop`/`shop` 仍是两个目录（v0.8.41）。增量同步按「新增符号名 ∩ 未变文件未解析引用」定向重解析依赖文件（v0.8.43）SSE 边界：POST 响应仍是 application/json（不在 POST 内分块流式返回工具输出）；GET SSE 仅推送会话队列消息与心跳（无后台业务通知源时只有心跳），并发上限 64（v0.8.44）。`install --uninstall` 对非 codegraph-mcp 归属的同名条目默认跳过报错（退出码 1），需用户确认 `--force` 才移除（v0.8.47）。；增量解析在新增方法/构造器重载时还会按同名方法/构造器调用边源文件定向重解析，使已解析到旧重载的调用改绑到更具体的新重载（v0.8.48；按方法 simple name 与构造器 owner 匹配，常见方法名新增重载可能多解析部分同名调用方文件，属保守正确优先）。CLI 多余位置参数与跨子命令选项统一报错（退出码 2），含子动词位置参数的写法（`explore "a b"`）必须加引号（v0.8.42）。
- 接口方法到实现方法之间没有额外的分发边（调用边指向声明类型），实现类通过 `IMPLEMENTS` 边体现。
- 预算估算用「紧凑 JSON 字节 / 3」的保守口径，不是精确 tokenizer；极小预算（graph+budget 骨架本身约 200–300 tokens）下会返回骨架并在 `estimatedTokens` 诚实标出仍超预算；内部预算估算比外部 `bytes/3` 略保守（约 5%–10% 差异）。
- 自动 catch-up 只比较 `mtime+size`（内容哈希由增量索引内部确认，touch 不改内容不会重写图谱）；`index-status`/`status` 的待同步检查会扫全仓 `.java`，大仓库（数万文件）耗时会线性上升；未做文件系统 watcher 守护进程。
- `change-context` 依赖 `git` 命令行（仅 `--base`/工作区模式；`--files` 模式不依赖 git）；无 git 或仓库非 git 时用 `--files`；只分析到静态可达的测试（`caveat` 已注明 ≠ 覆盖率）。
- `install` 只写**仓库内**配置（`.mcp.json` / `.cursor/mcp.json` / `.vscode/mcp.json`）与仓库内规则文件，**不写全局个人目录**（`~/.claude*`、`~/.cursor`、`%APPDATA%` 等），全局接入请手动参考 `mcp.example.json`；`install` 默认 `--client project`。
- 基准测量为单机、每任务 7 次采样（另有 1 次预热），毫秒级差异不宜过度解读；延迟不含 MCP JSON-RPC 与模型推理。

## 测试

```bat
scripts\build.cmd test
```

共 **263 个**测试（v0.1 为 16 个；P0-1/2 后 25 个；P0-3/4/5 后 43 个；P0-6 后 59 个；P0-7 后 63 个；P1-1 后 70 个；P1-2~P1-4 后 82 个；v0.5 P2 后 98 个；v0.5.1 后 100 个；v0.5.2 后 102 个；v0.5.3 后 109 个；v0.5.4 后 118 个；v0.5.5 后 120 个；v0.6.0 后 124 个；v0.7.0 后 130 个；v0.7.1 后 135 个；v0.7.2 后 138 个；v0.7.3 后 139 个；v0.7.4 后 141 个；v0.8.0 后 143 个；v0.8.1 后 145 个；v0.8.2 后 147 个；v0.8.3 后 151 个；v0.8.4 后 155 个；v0.8.5 后 158 个；v0.8.6 后 162 个；v0.8.7 后 165 个；v0.8.8 后 167 个；v0.8.9 后 169 个；v0.8.10 后 172 个；v0.8.11 后 175 个；v0.8.12 后 177 个；v0.8.13 后 179 个；v0.8.14 后 181 个；v0.8.15 后 184 个；v0.8.16 后 187 个；v0.8.17 后 189 个；v0.8.18 后 191 个；v0.8.19 后 195 个；v0.8.20 后 199 个；v0.8.21 后 203 个；v0.8.22 后 206 个；v0.8.23 后 208 个；v0.8.24 后 209 个；v0.8.25 后 210 个；v0.8.26 后 211 个；v0.8.27 后 212 个；v0.8.28 后 213 个；v0.8.29 后 213 个；v0.8.30 后 214 个；v0.8.31 后 215 个；v0.8.32 后 217 个；v0.8.33 后 220 个；v0.8.34 后 223 个；v0.8.35 后 229 个；v0.8.36 后 234 个；v0.8.37 后 239 个；v0.8.38 后 243 个；v0.8.39 后 245 个；v0.8.40 后 247 个；v0.8.41 后 249 个；v0.8.42 后 252 个；v0.8.43 后 253 个；v0.8.44 后 255 个；v0.8.45 后 256 个；v0.8.46 后 257 个；v0.8.47 后 259 个；v0.8.48 后 260 个；v0.8.49 后 261 个；v0.8.50 后 262 个；v0.8.51 后 263 个）：

- `ProjectIndexerTest`（8）：全量索引、增量跳过、单文件修改、文件删除与悬空边清理、坏文件容错、全量重建；含旧 v1 库自动迁移、tier/resolver/unresolved_refs 记录、git 元数据；v0.8.5 `classpathChangeTriggersFullRebuild`（同 classpath 增量跳过；换/清空 classpath 触发全量重建）；v0.8.24/v0.8.29 `parseFailureRemovesStaleSymbolsOfPreviouslyIndexedFile`（正常→语法错误触发全量重建并清理旧符号/悬空边；恢复源码触发全量重建并恢复 `OrderController` 调用边；再次索引 10 文件未变）。
- `GraphQueryServiceTest`（24）：explore 源码切片/关系、callers 多层、impact 类型展开、affected-tests、符号解析、未找到提示、stats 的 tier/unresolved/coverage；含 graph 状态块、预算裁剪与 budget.next、detail=brief/full、compact、impact/affected-tests 预算、非法 detail 拒绝；v0.2 新增 **explore auto pack（files/callPaths/impact/tests/nextSteps）**、**flow 多跳链+链上文件**、**area 按包分组**、**symbol 旧结构**、**auto pack 紧预算裁剪**、**affected-tests risk/reason/via/caveat**。
- `ChangeContextServiceTest`（11，git 不可用时跳过）：files 模式全链路、git 工作区单方法定位、`base...head` 提交区间、预算+compact、未索引文件、hunk 解析、路径归一化（拒绝 `..`/仓外路径）、markdown 行号格式、`--files` 评分口径；v0.8.8 `gitWorkingTreeReportsDeletedJavaFile`（删除 `.java` 应出现在 `changedFiles` 且旧符号作为整文件变更提示）；v0.8.11 `markdownRenderingDoesNotReorderChangedSymbols`（markdown 开关两种模式下 `changedSymbols` 顺序一致）。
- `FreshnessManagerTest`（6）：修改文件后自动同步且查询看到新边、冷却跳过/force 绕过、新增+删除文件与悬空边清理、status 输出、索引锁并发拒绝+释放后可索引；v0.8.4 `autoSyncKeepsExplicitClasspath`（带 `--classpath` 索引后触发自动同步，元数据 `classpath` 仍保留该 jar）。
- `InstallerTest`（14）：创建+幂等、合并保留其它 server、冲突不覆盖与 `--force`、卸载与空文件删除、非法现有配置拒绝、规则围栏创建/幂等/卸载、追加已有 `CLAUDE.md` 并原位替换、围栏不成对报错、dry-run、cursor/vscode 路径与 key、自定义 `--rules-file` 与越界拒绝；v0.8.10 `versionProbeHonorsTimeoutOnHungCommand`（挂起命令 500ms 超时返回 false，真实 `java -version` 判 21+ 为 true）。
- `GitTest`（2，v0.8.10）：`collectsLargeOutputWithoutDeadlock`（20 万字节输出完整回收）、`timeoutKillsHungProcessAndReturnsPromptly`（500ms 超时终止 30s 睡眠进程并返回「git 超时」）。
- `ClasspathInferenceTest`（10）：pom/gradle 解析、属性替换与传递依赖、多本地仓、非法 XML 拒绝；v0.8.2 `solverInputsKeepMoreThan64InferredJars`（80 个伪造 jar 全部进入 `SolverContext.prepareInputs`，不再被旧上限 64 截断）；v0.8.3 `gradleSubprojectDependenciesAreInferred`（多模块 Gradle 子模块 `build.gradle` 依赖被推断，`build/` 下构建产物中的 build.gradle 被忽略）、`longHeaderDoesNotMisdetectSourceRoot`（超过旧 4KB 的注释头后 `package demo;` 仍识别为 `src/main/java` 源码根）；v0.8.4 `largePomIsParsedInsteadOfTruncated`（>1.8MB 注释填充的 pom 仍解析出依赖）、`pomWithUtf8BomIsParsed`（带 UTF-8 BOM 的 pom 正常解析）；v0.8.5 `gradleMapNotationDependenciesAreInferred`（`group/name|module/version` map 写法依赖被推断）。
- `DoctorTest`（7）：健康仓库全 ok、缺库报错、落后+未接入仅 warn、空图谱与覆盖率数据检查、覆盖率导入行数；v0.8.2 `allParseFailuresMakeDoctorFail`（1 个坏 `.java` → 0 符号图谱 `ok=false` / `graph=error`）；v0.8.6 `malformedRepoRootMetaDoesNotCrashDoctor`（`repo_root` 非法路径 → 不抛异常、`ok=false`、`graph=error`）。
- `MiniJsonTest`（4）：嵌套/转义/数字/空容器/键顺序、非法输入拒绝；v0.8.21 `rejectsInvalidJsonNumbersAndRawControlChars`（`01/1./.5/+1` 等非法数字与未转义控制字符被拒绝）。
- `SolverResolutionTest`（4）：fixtures/shop `auto` 全部 53 边 EXACT（0 悬空；含 2 条 DISPATCHES_TO）、`solver` 严格 vs `fast` 启发式、切换解析模式自动全量重建（再索引回到增量）、自建迷你仓库验证隐式 `this` 继承调用/接口与链式 `new`/三种重载/静态工厂/record（构造器·访问器·`this(x,0)`）/`demo.List` 与 `java.util.List` 撞名不产生假边/`computeIfAbsent(...).add(v)` 不再生成 NAME_ONLY 假边（含 FAST 对照组）。
- `SearchAndDocsTest`（17）：`mode=fts`/`docs` 标识符与 Javadoc/Markdown 检索、中文子串 LIKE 兜底（v0.8.3）、中文多词逐词 AND（v0.8.4）、v0.8.5 `ftsFallsBackToSubstringForCamelCaseTokens`（`pplyTax` 命中 `applyTax`、`undin` 命中文档并带 `[undin]` 片段）、v0.8.6 `likeFallbackSnippetIsCaseInsensitive`（`ALCULATES` 命中文档并给出 `[alculates]` 片段）、v0.8.7 `corruptRepoRootDoesNotBreakQueriesAndChangeContext`（损坏 `repo_root` 时 explore 与 change-context 不抛异常）、v0.8.8 `memoryAdrIdsDoNotCollideAfterDeletion`（删除 0001 后新 ADR 编号 0004 不冲突）、v0.8.11 `memorySearchWithoutDbSkipsDirectoriesNamedMd`（无库搜索跳过 `*.md` 目录并命中 `README.md`）、v0.8.12 `scratchDirectoryIsExcludedFromIndexAndDocuments`（`临时产物` 下 `.java`/`.md` 不进入图谱与文档）、v0.8.13 `memoryListAndShowSkipDirectoriesNamedMd`（`memory list/show` 跳过名为 `*.md` 的目录）、v0.8.14 `memoryReadsGbkEncodedAdrFiles`（GBK ADR 在 list/show/search/add 正常读取）、v0.8.15 `memoryAddNormalizesTitleAndSymbols`（标题换行折叠为空格、`--symbols` 去空白去空项并统一以 `", "` 连接）、v0.8.16 `memoryCommandsDefaultDbToRepoDirectory`（`memory` 未传 `--db` 时默认库随 `--repo` 定位，`memory add` 返回 `indexed=true`、`memory search` 命中库内 ADR）、v0.8.16 `documentsIndexReadsGbkMarkdown`（GBK 编码 `docs/guide.md` 在 `explore --mode docs` 可检索）、外部父类型与 overview 摘要。
- `ToolArgsTest`（2，v0.8.15）：`boolValueAcceptsCommonLiteralForms`（`yes`/`1`/`ON` → true，`off`/`0`/`No` → false，Boolean true、缺省默认值、`maybe` 抛错且消息含「布尔」）；`intValueAcceptsStringFloatAndRejectsFractional`（int/8.0/`" 7 "`/`"8.0"` → 8、缺省默认值，`"8.5"`/`"x"` 抛错）。
- `ClasspathInferenceTest`（10）：pom 的 parent 版本继承+`<properties>`+`dependencyManagement`+classifier+optional/system 跳过；从配置的两处本地仓为 pom 与 gradle 坐标定位 jar 去重；拒绝 DOCTYPE XML、坏 pom 不抛异常；**传递依赖**（parent dependencyManagement 提供版本、compile/runtime 传递、test/provided/optional 不传递）；v0.8.2/v0.8.3/v0.8.4/v0.8.5 回归见上一条。
- `DispatchEdgeTest`（2）：fixtures/shop DISPATCHES_TO=2（auto 为 EXACT/symbol-solver；fast 结构级兜底为 EXACT/java-ast）；迷你仓库多层继承 + 泛型接口覆写 + `super.run()` 调用 + `callers`/`impact` 的 `includeImplementations` 开关。
- `CommandSpecTest`（14）：参数白名单、越界数值与子命令帮助；v0.8.16 `includeImplementationsAcceptsAllBooleanLiterals`（`--include-implementations` 接受 `yes/YES/1/on/no/0/off/true/false` 与 `=on`，`maybe` 仍报错）；v0.8.7 `booleanFlagsAndOptionalValueDoNotSwallowPositionalArgs`（`--html`/`--ci`/`--launcher`/`--http` 布尔旗标后接位置参数不被当选项值；`--include-implementations` 后接符号不吞符号且非法值仍拒绝；v0.8.12 `booleanFlagsAcceptExplicitEqualsValues`：`--compact=true`/`--html=false` 生效、非法布尔值报错）；`HttpServerRunnerTest`（12；v0.8.23 增 `blankEnumNumericAndCoverageQueryParamsAreRejected` 校验 `mode=`/`detail=`/`limit=`/`format=`/`coverage=` 空值 400 与 `coverage=@STORED` 200）：HTTP 回归（CORS 预检与 HEAD、400/404 错误码、`coverageData` 检查、`L33–34` 行号、空图谱 `index` 引导；v0.8.7 `doctorEndpointHandlesCorruptRepoRootMeta`：损坏 `repo_root` 时 `/api/doctor` 返回 200 且 `ok=false`；v0.8.11 `staticServesPlusAndPercentFileNamesLiterally`：`/a+b.html` 与 `/pct%2520name.html` 均 200；v0.8.20 `booleanAndEnumQueryParamsUseSharedLiteralRules`；v0.8.21 `malformedPercentEncodingInQueryIsRejected`：`parseQuery("q=OrderService&mode=%ZZ")` 报「编码非法」；v0.8.31 `blankChangeRefsAreRejectedAndWatchZeroPollsAllowed`（`change --base=`/`--head=` 报「不能为空」、`watch --max-polls 0` 允许）与 `blankEnumNumericAndCoverageQueryParamsAreRejected` 增补空布尔/空 base/head 400 断言）。
- `UnknownToolGuardTest`（1）：未知 `tools/call` 回写真实工具名（`-32602`），已知请求原样透传；防止 MCP SDK 2.2.1 硬编码 `invalid_tool_name`。
- `LombokSupportTest`（4）：`@Data @Builder @NoArgsConstructor @AllArgsConstructor` 合成 10 个成员（origin=lombok）且调用全部 EXACT；未 import lombok 的同名 `@Data` 不合成；fast 模式命中合成成员的边为 `EXACT/lombok`；**v0.5.1**：Lombok 仓库 `--resolver jdt` 仍保留 Solver 调用解析（8 条调用边全 EXACT 1.0、未解析 0）；**v0.5.2**：`existingMembersDoNotCrashLombokSynthesis`（已有显式构造/同名 getter 时不触发 `getData` 的 `IllegalStateException`，`@AllArgsConstructor` 仍补 `<init>(int,int)`、每 key 恰 1 符号）。
- `BuildModelTest`（4）：Maven 多模块（root/api/core + `${project.version}` 模块依赖）、Gradle 多项目（`include` + `project(':lib')`）、无构建文件仓库为空。
- `FrameworkAnalyzerTest`（1）：Spring 3 条路由（含无参 `@PostMapping`、`@RequestMapping(method=GET)`）、组件与 `@Autowired` 依赖、JPA 实体 `@Table(name)`/蛇形默认表名/`@Id`、`@Repository` 仓库、注解落表与 overview 集成。
- `AnalysisServiceTest`（2）：调用环与类型环（SCC）、死代码（private 候选/public 只计数/工具类私有构造器豁免/测试豁免）、复杂度（5 个 if + 1 个 `&&` = 7）、热点分数公式、Ca/Ce/instability、overview 分段、report 通过与未通过门禁；v0.8.9 `deadCodeUsesEnclosingTypeVisibilityForPublicMembers`（包级私有类里的死 public 方法进入默认候选，被调用的不误报）。
- `WatcherTest`（2）：`pollOnce` 有改动同步 / 无改动跳过、`run(maxPolls)` 轮询次数与 `onSync` 回调。
- `BenchTest`（6）：全工具分发+延迟/字节/token 口径断言、缺/坏任务文件拒绝、最近秩百分位、仓库内两份任务集可解析；v0.8.20 `taskLevelCompactOverrideIsHonored`（任务级 `compact:true` 字节数更小）与 `rejectsFractionalOrInvalidTaskArgumentTypes`（`limit:8.5`/`2147483648` 与 `compact:"maybe"` 报错）。
- `PreciseResolverTest`（8）：`--resolver jdt` 对 fixtures/shop 产出 53 边全 EXACT（`resolver=jdt`、`preciseInfo.tool=eclipse-jdt`、`batchParse=true`）；`--resolver scip` 用合成 `index.scip` 产出 53 边全 EXACT（`resolver=scip`、写入 `meta.scip_file`）；**v0.5.1**：真实 scip-java 夹具 `src/test/resources/scip/shop-index.scip` → 53 边全 EXACT、`documents=10`、`callFacts≥50`、`unresolvedRefs=0`、`scip` 贡献 29 边（含 `shouldPlaceOrder → placeOrder / NotificationSender / OrderService#<init>`）；缺失/损坏 SCIP 回退 `auto` 并带 `fallback=scip-unavailable…`；`ResolverMode` 解析 `jdt|scip` 与拒绝非法值；SCIP symbol 描述符解析（方法/构造器/类型/嵌套类/invalid + 转义构造器 ``#`#`<init>`().``、重载消歧 `assertEquals(+90).`、字段 ``#`status`.``）；**v0.5.2**：`jdtDisambiguatesOverloadedConstructorsByParamTypes`（`new Overload("s")`/`new Overload(1)` 按实参简单类型连到 `<init>(String)`/`<init>(int)`，不得指向 `demo.Overload` 类型）；**v0.8.6**：`scipIndexChangeTriggersFullRebuildAndFullKeepsStoredFile`（同 SCIP 增量跳过；换路径全量重建并更新 `scip_file`/`scip_sig`；`--full` 无 `--scip` 沿用库中 SCIP；同路径 mtime 变化触发全量重建）。
- `JaCoCoCoverageTest`（11；v0.8.23 增 `emptyCoverageSpecItemsFailFast` 校验 `label=`/`=path`/`,`/` ; ` 报错）：解析含 DOCTYPE 的 JaCoCo XML（9 类/19 方法/17 覆盖，非法根元素与非 XML 拒绝）；方法到符号映射（行号匹配、构造器、`name+arity` 回退、错误行号、未匹配的外部类）；无覆盖率时 `confidence=low/static-only` + `runAllFallback=true` 且无 `coverage` 块；聚合覆盖不归因测试（`medium/static+aggregate-coverage`、`runAllFallback` 仍 true）；per-test 覆盖产生 `both`（0.9）、关闭 `runAllFallback`、`shadow` 给出未建议测试；薄目标只标相关测试；覆盖率发现静态不可达测试（`reason=coverage`、`edgeKind=COVERAGE`）；非法覆盖率规格快速失败；`coverage import` 持久化 + 库内规格 + `stats.testCoverage`；`pruneDanglingCoverage` 清理悬空行；v0.8.10 断言 `Report.sessions()` 与导入摘要 `sessions` 为 `["cli"]`。
- `CliCoverageTest`（11；v0.8.22 增 `blankPositionalRepoAndFileArgsAreRejected` 校验 `index ""`/`coverage import ""`/`test-impact publish ""` 报用法）：`Main.run` 端到端跑 `coverage import/show`、`affected-tests --coverage/--shadow`（外部路径、裸旗标读库、目录规格）、`test-impact select/publish` 与缺失文件错误；v0.8.6 `exploreUsageListsFtsDocsModes`（`explore` 缺参报错含 `--mode auto|symbol|flow|area|fts|docs`）；v0.8.9 `reportHtmlBytesMatchUtf8FileSize`（`report --html` 的 `bytes` 等于文件 UTF-8 字节数）；v0.8.13 `syncFailureAndInstallConflictReturnNonZeroExitCode`（空库 `sync` 与冲突 `install` 返回 1）；v0.8.17 `servePortFromEnvValidatesIntegersAndRange`（`PORT` 环境变量空白缺省 7860、合法整数通过、非数字/越界/0 抛含 `PORT` 的中文错误）；v0.8.19 `testImpactSelectAcceptsDepthLimitAndImplementationFlags`（真实 CLI 运行 `test-impact select` 带 `--depth/--limit/--max-tokens/--include-implementations/--no-implementations` 成功，且 `explore ... --limit` 缺值报「缺少值」）；v0.8.20 `blankDbAndOutOptionsAreRejected`（`--db=`、`--db ""`、`--out=` 报「不能为空」）；v0.8.21 `blankEnumPathAndFileOptionsAreRejected`（`--mode=/--detail=/--repo=/--web=/--files=/--resolver=/--scip=/--file=/--path=/--client=/--tasks=` 等报「不能为空」）；v0.8.22 `blankCoverageTestAndReportOptionsAreRejected`（`--coverage=/--test=/--min-exact-ratio=/--java=/--jar=` 报「不能为空」）；v0.8.28 `blankCorsOptionIsRejected`（`serve --cors=` 报「参数 --cors 不能为空」）；v0.8.30 `blankMcpHttpTokenIsRejected`（`mcp --http --token=`/`"   "` 报「参数 --token 不能为空」）；v0.8.32 `reportOutDirectoryIsRejectedWithChineseMessage`（`report --out <dir>` 与 `--html --out <dir>` 报「输出路径是目录」）；v0.8.25 `blankQueryPositionalArgsAreRejected`（`explore/callers/impact/affected-tests/test-impact select` 传 `""` 报「用法」）；v0.8.26 `blankWorkspaceDirArgsAreRejected`（`workspace init ""`/`list ""`/`remove repo ""` 报「不能为空」）；v0.8.27 `blankChangeFilesListIsRejected`（`change --files ","`/`" , , "`/`" , "` 报「仅包含分隔符」）。
- `McpServerStdioTest`（1）：真实子进程 + stdio 端到端（v0.8.17 增强：`change-context` schema 含 `head` 且带 `head` 调用成功），验证 8 工具、`overview` 调用、`callers.includeImplementations` 开关、explore 三模式、affected-tests risk/via/caveat 与覆盖率（聚合→`runAllFallback=true`/`static+aggregate-coverage`；非法覆盖率路径 `isError`）、change-context、index-status（journalMode=wal/stale=false）、**改文件后不手动 index 直接 callers 能看到新边**、sync 工具、`codegraph://skill` 资源含 change-context。
- `WorkspaceTest`（14）：`init/list/status`、`--force`、跨仓 `demo.Util` 冲突在 index/stats/doctor 暴露、无冲突 workspace `doctor` 为 ok 且跨仓调用仍 EXACT、空目录报错提示；v0.7.2 清单范围索引与 exclude/unexclude、嵌套 `add/remove` 与逐仓计数、排除模式（路径/目录/glob）；v0.7.3 `conflictingSymbolsAreIsolatedPerRepoNamespace`（canonical/隔离 key 与成员归属、callers 互不串、doctor 提示隔离、移除仓库后增量索引自动全量重建）；v0.7.4 `deepDiscoveryFindsNestedReposAndAddValidates`（`--deep`/`--depth 2` 递归发现、深度越界、add 非 Java 目录/`.`/路径重叠校验与 `--force`）、`statusReportsUnlistedReposAndSuggestsAdd`（`unlisted` 与 hint、add 后消失）；v0.8.3 `statusDeepFindsNestedUnlistedRepos`（默认 2 层不报 3 层仓库，`status --deep` 发现，`--depth 9` 报错）；v0.8.14 `statusReportsUnlistedReposAndSuggestsAdd` 加 exclude/unexclude 断言与 `manifestHelpersTolerateNullBase`（`withoutRepo(null, ...)` 不 NPE）；v0.8.17 `wildcardExclusionMatchesRootLevelFiles`（`**/Util.java`、`**/*.java` 命中根目录 `Util.java`，`**/Other.java` 不误伤）；v0.8.32 `globQuestionMarkBraceAndBracketPatternsAreHonored`（`?`/`[...]`/`{...}` 通配与 `**/legacy` 命中目录路径及子树）；v0.8.18 `explicitDepthOverridesDeepFlag`（显式 `--depth` 优先于 `--deep`、深度越界仍报错）；v0.8.19 `reinitNestedWorkspaceWithoutForceReportsExists`（嵌套仓库清单重复 `init` 返回 `exists` 而非误报未发现，`--deep --force` 仍更新）。
- `ToolArgsTest`（3）：v0.8.15 `boolValueAcceptsCommonLiteralForms` 与 `intValueAcceptsStringFloatAndRejectsFractional`；v0.8.18 `numberIntValueRejectsFractionalAndOverflow`（`8.5`/`NaN`/`Infinity`/`2147483648L` 拒绝，`8.0`/`42L` 通过）。
- `McpHttpEndpointTest`（3；v0.8.22 增 `jsonRpcNullIdAndNotificationWithoutSession` 校验 `id:null` 回包、无会话通知 202 空体、缺会话请求 400）：会话/鉴权/工具与资源清单；v0.8.18 增强 `toolsListAndCallMatchStdioSemantics`（未知参数、缺 `required`、越界、小数整数、非法枚举、非法布尔均返回 `isError=true`；字符串浮点与布尔字面量容错通过）；v0.8.19 补充非对象 `arguments`、`files:[123]` 数组元素与 `mode:null` 的 `isError=true` 断言。
- `JdtTypeBindingTest`（7）：JDT 接管继承边（EXACT/jdt）与外部父类型 FQN、auto/jdt 在 fixtures 上 53 边且未解析一致；v0.8.0 `jdtTakeoverCoversTypeRefsAndDispatchWithoutSolver`（`solver=skipped`、`refFacts/overrideFacts>0`、全部边 EXACT 且 `resolver=jdt`；`REFERENCES_TYPE`/`DISPATCHES_TO`/`CALLS` 断言）、`lombokRepoKeepsSolverUnderJdt`（Lombok 仓库 `solver=enabled`、合成 setter 调用 EXACT）；v0.8.1 `jdtVarargsOverrideMatchesComponentTypeKeys`（`run(String...)` 与 `run(int)` 重载下两条 `DISPATCHES_TO` 均 EXACT/jdt）、`jdtUsesAllSourceRootsBeyondSolverCap`（131 个源码根全部进入 JDT，跨 128 根后的引用仍 EXACT/jdt）。

## 路线图

> 调研了 GitHub 上 20+ 个同类/相邻项目（`colbymchenry/codegraph`、`Graphify`、`codebase-memory-mcp`、`code-review-graph`、`JavaLens`、`scip-java` 等）后的修订路线见 `word/04-同类项目调研与借鉴.md` 第 7 节，摘要如下：

**v0.4（P1 收尾，Java 精度 + 深度分析）— ✅ 全部完成**
- ✅ **P1-1 Symbol Solver + classpath**：`--resolver fast|auto|solver`（默认 auto）、`--classpath`、`ClasspathInference`（pom/gradle 直接依赖 + 本地仓）、record 隐藏成员补全、`edgesByResolver`/`exactRatio`/`resolverMode` 观测字段；fixtures/shop 51/51 EXACT（未解析 2）、自身 EXACT 99.7%（2618/2625，未解析 29）。
- ✅ P1-2 分发边：`DISPATCHES_TO`（Solver 覆写解析 + 结构级兜底），`callers/impact/affected-tests` 默认 `includeImplementations=true`；fixtures 53/53 EXACT。
- ✅ P1-3 构建模型（Maven/Gradle 模块与依赖）+ 框架语义（Spring 路由/组件注入、JPA 实体/仓库）+ Lombok 成员合成。
- ✅ P1-4 图分析：`cycles` / `dead-code` / `hotspots` / `coupling` / `complexity`；`overview` 工具与 `report [--check]`（Markdown/Mermaid）；`watch` 轮询模式；classpath 传递依赖解析。

**v0.2（P0，Agent 可用性 + 变更上下文）— ✅ 全部完成**
- ✅ P0-1 边溯源与覆盖率：Schema v2（`edges.tier/resolver`、`unresolved_refs`、`files.mtime/parse_ok`、`meta` git/indexed_at/resolver_mode）+ 旧库自动迁移；查询结果附 `graph{indexedAt,stale,commit,coverage}`；`stats` 输出 `edgesByTier/unresolvedByReason/parseFailures/coverage`。
- ✅ P0-2 输出预算 + compact + detail：`TokenBudget`（字节/3）；四工具 `maxTokens`（MCP 默认 4000）、`compact`；`explore.detail=brief/normal/full`；预算裁剪与 `budget{truncated,omitted,next}`。
- ✅ P0-3 `explore` context pack：`mode=auto|symbol|flow|area`，auto 给源码分组 + 调用链 + 影响摘要 + 相关测试 + nextSteps。
- ✅ P0-4 `change-context`（git diff / files → 符号 → 影响 → 测试 → 风险分级 → 最小阅读集，Markdown 报告）与 `affected-tests` 风险/理由/caveat。
- ✅ P0-5 新鲜度：MCP 查询前自动 catch-up（30s 冷却）、`index-status`/`sync` 工具与 CLI、`index.lock` 单写者锁、journal_mode=wal。
- ✅ P0-6 Agent 采用套件：`install`（仓库内配置幂等合并/冲突不覆盖/dry-run/uninstall）+ `doctor`（12 项只读自检）+ 规则围栏模板 + 7 工具描述「何时用/何时不用」。
- ✅ P0-7 Benchmark harness：`codegraph bench` + `benchmarks/run_bench.py` + 任务集 + 基线结果 + `word/05-基准测试报告.md`（含精度现状的诚实披露）。
- ✅ P0-8 文档/发布：`CHANGELOG.md`、README/教程/word 同步、`mcp_probe.py` 覆盖 7 工具、`scripts/release.*` 生成 `dist/codegraph-mcp-0.2.0.zip`、LICENSE/NOTICE 随包分发。

**v0.5（P2 精确模式 + 覆盖率选测）— ✅ 全部完成（v0.5.0）**
- ✅ `--resolver jdt|scip` 精确模式（失败自动回退 + warning）；fixtures/shop 53/53 EXACT；v0.5.1 真实 scip-java 0.12.3 验证通过（自身 4408 边 / 0 未解析，与 jdt 逐条一致）。
- ✅ JaCoCo 覆盖率导入（Schema v4 `coverage_methods`）+ `affected-tests --coverage/--shadow`（`reason/evidence/confidence/runAllFallback/caveat`、聚合不归因、`shadow` 灰度）+ CLI `coverage`/`test-impact` + MCP `coverage`/`shadow` 参数。
- ✅ **v0.5.1 收尾**：JDT 批量 `createASTs` + 行索引 + 跳过 Solver 调用解析（Lombok 保留回退）；精确层/类型边未解析清零（自身 `jdt`/`scip` 0，`auto` 57 → 44）；真实 SCIP 兼容修复（反引号、重载消歧、`nameLine`、形参符号过滤、构造 owner 过滤）；100 测试全绿。
- ✅ **v0.8.2**：classpath 上限对齐（64→400，与 `ClasspathInference.MAX_JARS` 一致）+ `doctor` 对 0 符号图谱（含全解析失败）判 error / `ok=false`；147 测试全绿；见 `word/22`。
- ✅ **v0.8.3**：检索与推断修复（Gradle 多模块 classpath 推断、长注释头源码根识别、中文 FTS/docs LIKE 兜底、`workspace status --deep/--depth`、`lib/` jar 总量上限 400）；151 测试全绿；见 `word/23`。
- ✅ **v0.8.4**：同步与 POM 解析修复（自动同步保留显式 `--classpath`、中文多词 LIKE 逐词 AND、pom 不截断且去 BOM、`explore` usage 补全）；155 测试全绿；见 `word/24`。
- ✅ **v0.8.5**：同步与检索修复续（显式 classpath 变化触发全量重建、FTS 空结果任意查询回退 LIKE 子串、Gradle map 写法依赖推断）；158 测试全绿；见 `word/25`。
- ✅ **v0.8.6**：增量重建与自检健壮性修复（SCIP 索引路径/内容变化触发全量重建且 `--full` 沿用库中 SCIP 文件、LIKE 兜底片段大小写不敏感定位、`doctor` 对损坏 `repo_root` 元数据不再崩溃、用法提示补全）；162 测试全绿；见 `word/26`。
- ✅ **v0.8.7**：参数解析与元数据健壮性修复（`--html`/`--ci`/`--launcher`/`--http` 布尔旗标不再吞位置参数、`--include-implementations` 可选值不吞符号；损坏 `repo_root` 元数据时 `explore`/`change-context`/`/api/doctor` 不再崩溃）；165 测试全绿；见 `word/27`。
- ✅ **v0.8.8**：编号与删除文件修复（`memory add` ADR 编号按已有最大编号+1，删除中间 ADR 后不再冲突；`change-context` git 差异含删除文件，删除的 `.java` 不再被忽略）；167 测试全绿；见 `word/28`。
- ✅ **v0.8.9**：死代码可见性与报告字节数修复（死代码有效可见性按最外层类型可见性降级，包级私有类的死 public 方法进入默认候选；`report --html` 的 `bytes` 改为 UTF-8 字节数）；169 测试全绿；见 `word/29`。
- ✅ **v0.8.10**：子进程超时与覆盖率会话修复（`Git.run` 与 `Installer` 版本探测改为并发读流 + 按超时强制终止；`JaCoCoXml` 解析 `<sessioninfo>` 填充 `Report.sessions` 并在导入摘要输出）；172 测试全绿；见 `word/30`。
- ✅ **v0.8.11**：静态托管与命令输出修复（静态文件路径不再二次解码，`+`/`%` 文件名可访问；`memory search` 无库兜底关闭目录流并跳过 `*.md` 目录；`change-context --markdown` 不再就地重排 `changedSymbols`）；175 测试全绿；见 `word/31`。
- ✅ **v0.8.12**：参数、workspace 路径与扫描口径修复（布尔旗标支持 `--flag=true/false`；`workspace add` 拒绝路径中段 `..`；`临时产物`/`.gradle` 等跳过目录在单仓索引与文档重建中统一）；177 测试全绿；见 `word/32`。
- ✅ **v0.8.13**：记忆文件过滤与命令退出码修复（`memory list/show/findAdr/add` 跳过名为 `*.md` 的目录；`sync` 失败与 `install` 冲突返回非零退出码）；179 测试全绿；见 `word/33`。
- ✅ **v0.8.14**：ADR 编码与 workspace 状态修复（`memory` 按 UTF-8→GBK 回退读取 ADR；`workspace status` 的 `unlisted` 排除已 `exclude` 仓库；`Workspace.withoutRepo(null, ...)` 不再 NPE）；181 测试全绿；见 `word/34`。
- ✅ **v0.8.15**：MCP 参数容错与 ADR 规范化修复（`ToolArgs.boolValue` 按布尔字面量解析且非法值报错；`intValue` 接受整数值字符串浮点；`memory add` 标题换行折叠、`--symbols` 去空白去空项并统一连接）；184 测试全绿；见 `word/35`。
- ✅ **v0.8.16**：CLI 参数口径与文档索引修复（`--include-implementations` 校验接受 `true/false/1/0/yes/no/on/off`；`memory` 未显式 `--db` 时默认库随 `--repo` 定位；`rebuildDocuments` 读取 Markdown/ADR 按 UTF-8→GBK 回退）；187 测试全绿；见 `word/36`。
- ✅ **v0.8.17**：MCP schema 与参数校验修复（MCP `change-context` schema 补 `head`；`serve` 的 `PORT` 环境变量按 1..65535 中文校验；`Workspace.isExcluded` 的 `**/X` 可匹配根目录文件）；189 测试全绿；见 `word/37`。
- ✅ **v0.8.18**：MCP 参数校验与 workspace 深度修复（HTTP `tools/call` 补齐 inputSchema 校验；`ToolArgs.intValue` 拒绝小数/越界 Number；`workspace` 显式 `--depth` 优先于 `--deep`）；191 测试全绿；见 `word/38`。
- ✅ **v0.8.19**：CLI 参数规格与 HTTP 参数校验修复（缺值选项不再静默回退默认值；`test-impact select` 白名单补齐 `--depth/--limit/--max-tokens/--include-implementations/--no-implementations`；`workspace init` 已有清单先返回 `exists` 再扫描；HTTP `tools/call` 校验非对象 `arguments`、数组元素类型与可选参数 `null`）；195 测试全绿；见 `word/39`。
- ✅ **v0.8.20**：基准任务参数与 HTTP 查询参数修复（`bench` 任务级 `compact`/`maxTokens` 覆盖全局默认、任务参数拒绝小数/越界与非法布尔；HTTP 布尔查询参数与 `format` 非法值返回 400；CLI `--db=`/`--out=` 空值报错）；199 测试全绿；见 `word/40`。
- ✅ **v0.8.21**：CLI 空值选项、HTTP 查询编码与 JSON 解析修复（`--repo/--web/--host/--mode/--detail/--resolver/--files/--scip/--file/--path/--client/--rules-file/--tasks` 空值报错；HTTP 查询参数非法 percent 编码返回 400；`change-context` 只拒绝 `..` 路径段；`MiniJson` 严格 JSON 数字与控制字符）；203 测试全绿；见 `word/41`。
- ✅ **v0.8.22**：CLI 空值与 MCP HTTP JSON-RPC 修复（`--coverage/--test/--min-exact-ratio/--java/--jar` 空值报错；`index ""`/`coverage import ""`/`test-impact publish ""` 报用法；MCP HTTP 缺会话 400、`id:null` 回包、无会话通知 202）；206 测试全绿；见 `word/42`。
- ✅ **v0.8.23**：CLI/HTTP 空值口径与覆盖率规格修复（数值空值报「不能为空」；HTTP `mode/detail/format/coverage` 空值 400、`@STORED` 兼容；覆盖率规格 `label=` 空路径与仅分隔符报错）；208 测试全绿；见 `word/43`。
- ✅ **v0.8.24**：增量索引解析失败清理旧符号修复（`parse_ok=0` 清理该文件旧符号/边/未解析引用/注解并剪除悬空边）；209 测试全绿；见 `word/44`。
- ✅ **v0.8.25**：CLI 空查询位置参数修复（`explore/callers/impact/affected-tests/test-impact select` 显式空/纯空白查询或符号报「用法」错误退出码 2）；210 测试全绿；见 `word/45`。
- ✅ **v0.8.26**：workspace 空目录参数修复（显式空/纯空白 workspace 目录报「workspace 目录不能为空」退出码 2，不再回退当前目录）；211 测试全绿；见 `word/46`。
- ✅ **v0.8.27**：change 空文件列表修复（`--files` 仅分隔符与 HTTP `files=`/`files=,` 报错，不再静默退回 git 模式）；212 测试全绿；见 `word/47`。
- ✅ **v0.8.28**：serve 空 CORS 来源修复（`--cors=`/纯空白报「参数 --cors 不能为空」退出码 2，不再落入 `*`）；213 测试全绿；见 `word/48`。
- ✅ **v0.8.29**：解析失败/恢复自动全量重建（正常→语法错误或 `parse_ok=0`→恢复时自动全量重建，修复后调用边恢复）；213 测试全绿；见 `word/49`。
- ✅ **v0.8.30**：mcp 空 token 修复（`--token=`/纯空白报「参数 --token 不能为空」退出码 2，不再静默回退环境变量）；214 测试全绿；见 `word/50`。
- ✅ **v0.8.31**：change 空 ref 与 HTTP 空布尔参数修复（CLI/HTTP `base=`/`head=` 与 HTTP 空布尔查询参数报错；`watch --max-polls 0` 允许不限次数）；215 测试全绿；见 `word/51`。
- ✅ **v0.8.32**：排除通配与报告输出修复（`workspace exclude` 支持 `?`/`[...]`/`{...}` 与 `**/dir` 目录路径；`report --out` 目录给中文错误）；217 测试全绿；见 `word/52`。
- ✅ **v0.8.33**：源码与构建文件编码兼容修复（JDT 批量/单文件解析与 pom/Gradle 读取统一 UTF-8→GBK 回退并剥离 BOM）；220 测试全绿；见 `word/53`。
- ✅ **v0.8.34**：配置编码与子图默认中心修复（Installer/Doctor 配置与规则读取统一编码回退；`/api/graph` 缺省中心动态选取）；223 测试全绿；见 `word/54`。
- ✅ **v0.8.35**：编码兼容补齐与索引 git 调用修复（源码根反推/workspace 清单/bench 任务文件/JaCoCo XML 编码回退与 BOM 剥离；`Git` 输出解码回退、索引 git 调用受控化；MCP HTTP 请求体容忍 BOM）；229 测试全绿；见 `word/55`。
- ✅ **v0.8.36**：MCP 空白参数与 cycles kind 校验统一（`affected-tests.coverage`、`change-context.base/head/files` 显式空白/空数组报错；`cycles --kind=` 与 `/api/analysis/cycles?kind=` 空值与非法值文案统一）；234 测试全绿；见 `word/56`。
- ✅ **v0.8.37**：workspace 清单健壮性与 change 越界路径显式化（损坏清单不再被 `workspace add` 静默覆盖或忽略；同名叶目录 add 去重、remove 匹配多个报歧义；exclude 校验 glob/`..`/绝对路径；`change --files` 输出 `rejectedFiles`）；239 测试全绿；见 `word/57`。
- ✅ **v0.8.38**：install 指向性校验与文件报错文案显式化（显式 `--jar`/`--java`/`--db` 指向不存在文件、目录或非 `.jar` 文件时报错，不再静默写入坏配置；覆盖率/任务/`--file` 目录报错统一「不存在或不是普通文件」）；243 测试全绿；见 `word/58`。
- ✅ **v0.8.39**：memory 输入边界与目录型配置路径校验（`memory` 各子命令 `--repo` 必须是已存在目录；`memory add` 拒绝同时给 `--content` 与 `--file`；`install` 配置/规则路径已是目录时 fail fast）；245 测试全绿；见 `word/59`。
- ✅ **v0.8.40**：watch 失败事件显式化与图谱库文案统一（`Watcher.run` 回调确定性失败事件；`--db` 目录报错统一「不存在或不是普通文件」；`install --ci` 目录冲突 fail fast）；247 测试全绿；见 `word/60`。
- ✅ **v0.8.41**：workspace 路径大小写不敏感匹配（Windows 上 add 判重/重叠校验/remove 匹配忽略大小写；Linux 保持原语义）；249 测试全绿；见 `word/61`。
- ✅ **v0.8.42**：CLI 多余位置参数与子命令选项误用拦截（CommandSpec 位置参数上限 + 子动词参数白名单）；252 测试全绿；见 `word/62`。
- ✅ **v0.8.43**：增量同步跨文件新符号漏建边修复（按新增符号名定向重解析有相关未解析引用的未变文件，增量 callers 与全量一致）；253 测试全绿；见 `word/63`。
- ✅ **v0.8.44**：MCP Streamable HTTP `GET /mcp` SSE 支持（事件流、心跳、会话通知队列、DELETE 自动关流、并发上限与缓存线程池）；255 测试全绿；见 `word/64`。
- ✅ **v0.8.45**：touch 文件新鲜度永久 stale 修复（增量哈希未变同步 `files.mtime`，内容未变 `catchUp` 以 `up-to-date` 收口）；256 测试全绿；见 `word/65`。
- ✅ **v0.8.46**：符号删除/改名后增量漏记未解析引用修复（入边源文件与被删名未解析引用双向依赖重解析，增量 `unresolvedRefs` 与全量一致）；257 测试全绿；见 `word/66`。
- ✅ **v0.8.47**：uninstall 第三方同名配置归属保护（`isCodeGraphServerEntry` 识别自有条目；非归属默认 `skipped-foreign` 退出码 1 原子不改，`--force` 强制移除）；259 测试全绿；见 `word/67`。
- ✅ **v0.8.48**：新增重载调用改绑的增量同步修复（`edgeSourceFilesToMethodNames` / `edgeSourceFilesToConstructorOwners` 按调用边源文件定向重解析，增量改绑与全量一致）；260 测试全绿；见 `word/68`。
- ✅ **v0.8.49**：install 推断参数校验补全（省略 `--jar` 自动推断 fail fast；裸命令名 `--java` 按 PATH 查找校验；`--db` 祖先目录校验）；261 测试全绿；见 `word/69`。
- ✅ **v0.8.50**：change --files 被拒路径原因细化（`rejectedFileDetails` 给出 `{input, reason, detail}`，`rejectedFiles` 保留兼容；markdown 同步）；262 测试全绿；见 `word/70`。
- ✅ **v0.8.51**：workspace 深层 `src/` 布局仓库识别（`isRepoDir` 新增直接 `src/` 任意深度 `.java` 判据，分组目录不误判）；263 测试全绿；见 `word/71`。
- ✅ **v0.8.1**：v0.8.0 限制修复（varargs 覆写参数按组件类型匹配、JDT 使用全部源码根而 Solver 仍限 128、Lombok 判定复用不再全仓扫描）；145 测试全绿；见 `word/21-v0.8.1-JDT限制修复.md`。
- ✅ **v0.8.0**：M-10 完整接管（`SolverContext.Inputs` 解耦输入发现；`JdtResolver` 新增 `refFacts` 类型引用与 `overrideFacts` 覆写事实；无 Lombok 仓库 `solver=skipped` 不启用 Symbol Solver，Lombok 仓库保留 Solver；修复 owner 栈 NPE 与批处理中止；Sa-Token jdt 22.3 s / 11,767 边 / 3,930 未解析）；143 测试全绿；见 `word/20`。
- ✅ **v0.7.4**：workspace 收尾（`workspace init --deep/--depth 1..5` 递归发现嵌套仓库；`workspace add` 校验目录像 Java 仓库、拒绝根目录与已有仓库路径重叠，`--force` 跳过类型校验；`workspace status` 增加 `unlisted` 与 hint）；141 测试全绿；见 `word/19`。
- ✅ **v0.7.3**：跨仓冲突符号命名空间隔离（`SymbolScoper`：canonical 保留原名、其余仓库 `<repo>::` 前缀；符号/边/未解析/外部父类型/注解/qualified_name 按文件所属仓库改写；`SymbolIndex` 别名回退；`workspace.isolated/scopedCount/scoped`；隔离变化自动全量重建）；139 测试全绿；见 `word/18`。
- ✅ **v0.7.2**：workspace 清单增强（清单范围索引、`workspace exclude/unexclude` 排除冲突文件、`workspace add/remove` 嵌套仓库、逐仓 files/symbols/edges 计数、Freshness 同规则过滤）；138 测试全绿；见 `word/17`。\n- ✅ **v0.7.1**：JDT 类型继承绑定（仓库内继承边 EXACT/jdt、外部父类型 FQN）+ 多仓 `workspace init|list|status` 清单与跨仓同名 FQN 冲突检测（index/stats/doctor 告警）；135 测试全绿；见 `word/16`。\n- ✅ **v0.7.0 B4 批次**：`report --html` 交互依赖图 + `/api/report?format=html`、CI 模板与 `install --ci`、`scripts/runtime.sh|.cmd` jlink 运行时包、`mcp --http` Streamable HTTP（会话/鉴权/资源）、多仓（同父目录）与 git worktree 隔离、`run_agent_ab.py` 多轮 Agent A/B（GLM 待 key）；130 测试全绿；见 `word/15`。\n- ✅ **v0.6.0 B3 批次**：Schema v5（symbols_fts/documents/documents_fts/external_types）、`explore --mode fts|docs`、`memory` CLI、外部父类型、bench 内存/GC、SCIP 真实模块 100% EXACT；124 测试全绿；见 `word/14`。
- ✅ **v0.5.5 B2 批次**：HTTP 18 端点与 MCP 对齐、Web depth/历史/导出与离线引导、UTF-8、change --files 评分、窄屏提示与 liveBack；120 测试全绿；见 `word/13` B2。
- ✅ **v0.5.4 B1 批次**：三端参数校验与业务错误码统一、损坏 DB/XML 修复建议、HTTP CORS/HEAD/边界、`doctor` 覆盖率检查、`watch` 事件、`start.cmd` 任意参数与直通修复；118 测试全绿；见 `word/13` B1。
- 📅 **后续排期**：`word/13-后续排期与路线图.md` 的 B1~B4 已全部完成（v0.5.4 / v0.5.5 / v0.6.0 / v0.7.0），workspace 相关项已由 v0.7.1~v0.7.4 全部收尾，M-10 完整接管已由 v0.8.0 完成（JDT 接管继承/调用/类型引用/覆写，无 Lombok 仓库不启用 Solver）；仅余 M-14 GLM-4.7-Flash 复测（需 `ZHIPUAI_API_KEY`）。
- ✅ **v0.5.3 全量体验测试 P1 修复**：修复在线页解析器统计污染/动作按钮取错符号、MCP 未知工具错误名、`install` 绑死便携 JDK（新增 `--launcher`）；同步页面与技能资源文案；109 测试全绿；见 `word/12`。
- ✅ **v0.5.2 真实仓库压测与 LLM A/B**：Hutool 5.8.48 / Sa-Token 真实多模块仓库压测；修复 Lombok `isSynthetic` 崩溃、JDT 构造器重载消歧、模块/classpath 扫描上限、`-Dcodegraph.debug`；`benchmarks/llm_ab/` 8 题三臂首轮实测完成（匿名免费弱模型：macro 召回 A 3.1% / C 15.6% / B 65.3%，B 全对率 62.5%、上下文约 1/4、prompt tokens 省 59%）；102 测试全绿；见 `word/10`、`word/11`。
- ⬜ 后续（不在 v0.5）：FTS5 检索（可选本地 embedding）；Javadoc/Markdown 文档节点；memory/ADR；多仓库/worktree/HTTP Streamable；HTML 图 + GitHub Action；JDT 接管类型/继承绑定以进一步降耗时；真实仓库峰值内存/GC 采集；`Doctor` 覆盖率检查项；外部 `JpaRepository` 继承识别。

## 许可证

本项目采用 **Apache License 2.0**（2026-12-26 确定）：

- 根目录 [`LICENSE`](../LICENSE)：Apache License 2.0 完整原文
- 根目录 [`NOTICE`](../NOTICE)：版权行与随 fat jar 分发的第三方依赖许可清单（v0.3 补全 21 个内嵌 artifact；v0.5 追加 Eclipse JDT 及传递依赖：`org.eclipse.*` EPL-2.0、`org.osgi.*` EDL-1.0、JNA LGPL-2.1+/Apache-2.0）
- `pom.xml`：`<licenses>` 已声明 Apache-2.0

对外分发：执行 `scripts/release.sh`（Windows 用 `scripts\release.cmd`）生成 `dist/codegraph-mcp-0.8.51.zip`；发布/运行时打包结束会自动调用工作区 `Start/clean_dist.sh` 清理 dist/ 历史版本发布包（只保留当版，可 `--dry-run` 预览；找不到当版文件时拒绝清理；该脚本为工作区私有，不随仓库/发布包分发），包内已包含 fat jar、`LICENSE`、`NOTICE`、Start 脚本、教程、产品展示页 `web/index.html`、规则模板与配置示例；单独分发 `target/codegraph-mcp.jar` 时请一并附带 `LICENSE` 与 `NOTICE`。若需改用 MIT：替换根 `LICENSE`、`pom.xml` `<licenses>`、`NOTICE` 三处即可。
