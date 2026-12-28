# B4 生态与 Agent 评估报告（v0.7.0，2026-12-27）

> 对应 `word/13-后续排期与路线图.md` 的 B4 批次：M-5（HTML 交互依赖图 + CI 模板）、M-6（jlink 精简运行时）、M-4（多仓/worktree/MCP Streamable HTTP）、M-14（多轮 tool-use Agent A/B），以及伴随项 C-8。版本 **0.7.0**，Schema 仍 v5，**130 个测试全绿**。

## 1. M-5：交互式依赖图 + CI 门禁模板

### 1.1 `report --html`
- CLI：`codegraph report [--db <file>] --html [--max-nodes N] [--out file.html] [--check ...]`；不传 `--out` 默认写当前目录 `codegraph-report.html`；`--check` 同时生效并决定退出码（与 Markdown 模式一致）。
- HTTP：`/api/report?format=html[&maxNodes=N]`（沿用只读、CORS、参数校验；`maxNodes` 越界 400）。
- 数据：`AnalysisService.dependencyGraph(limit)` 把 `CALLS / EXTENDS / IMPLEMENTS / REFERENCES_TYPE / DISPATCHES_TO` 按 owner 类型聚合为类型级有向图（每边带 `weight` 与按类型计数的 `kinds`），按出入度排序取前 N 个类型（默认 80，范围 10–500），并报告 `totalTypes / truncated`。
- 页面（`analysis/DependencyGraphHtml.java`）：单文件、无外部资源、无网络请求；内嵌 JSON 对 `<` 转义（防 `</script>` 注入）；SVG + 简易力导向布局；滚轮缩放、拖拽平移、「适应窗口」「重新布局」、搜索高亮、按边类型过滤、点击节点看包/文件:行/复杂度/出依赖/入依赖并可跳转邻居；页头显示规模、EXACT 占比、解析器与门禁结果（`ok` + 各检查项 tooltip）。
- 实测（fixtures/shop）：10 类型 / 24 条聚合边 / HTML 29,292 字节；CDP 验证：零控制台错误，点选 `OrderService` 显示「5 出 · 3 入（11 / 10 边）」，搜索 `order` 命中 7 个节点，取消 CALLS 后可见边 24 → 23。

### 1.2 CI 模板与 `install --ci`
- 模板：`JAVA-MCP/src/main/resources/ci/codegraph.yml`（同时放在本仓库 `.github/workflows/codegraph.yml`，并随两个发布包分发到 `ci/codegraph.yml`）。
- 流程：`checkout` → `setup-java 21` → 准备 `codegraph-mcp.jar`（仓库变量 `CODEGRAPH_JAR_URL` 或仓库内 `JAVA-MCP/target/codegraph-mcp.jar`）→ `index . --db .codegraph/graph.db --full` → 生成 Markdown 报告与 HTML 依赖图 → **质量门禁** `report --check --max-cycles 3 --min-exact-ratio 0.8 --max-unresolved 100 --max-complexity 25` → 上传报告产物（`if: always()`）。
- `codegraph install --ci`：把模板写入目标仓库 `.github/workflows/codegraph.yml`（仅仓库内路径）；已存在且内容不同 → `action=exists` 不覆盖（`--force` 才 `updated`）；内容一致 → `unchanged`；`--dry-run` 不落盘。

### 1.3 伴随项 C-8
- 根目录新增 `.gitignore`（`target/`、`.codegraph/`、`dist/*.zip`、报告产物、`临时产物/`、IDE/OS 文件等）。
- `fix_github_dns.cmd`：新增 `--restore` / `restore` 与 `--help`：删除带 `# codegraph-github` 标记的 hosts 条目并刷新 DNS，保留首次备份 `hosts.codegraph-backup`；安装模式提示回滚命令（文件保持纯 ASCII）。
- `deploy-site/Dockerfile`：`mvn dependency:go-offline` 失败不再完全静默（打印原因，后续由 `package` 解析）；新增非 root 用户 `codegraph` 并 `USER codegraph`；新增 `HEALTHCHECK`（bash `/dev/tcp` 访问 `/api/health`，无需 curl）。
- `deploy-site/render.yaml`：补 `envVars`（`JAVA_TOOL_OPTIONS`、`PORT`）并保留 `healthCheckPath: /api/health`。

## 2. M-6：jlink 精简运行时

- 脚本：`JAVA-MCP/scripts/runtime.sh`（Git Bash / WSL / Linux）与 `scripts/runtime.cmd`（Windows，纯 ASCII，PowerShell 压缩）。
- 模块集合：`jdeps --multi-release 21 --ignore-missing-deps --print-module-deps` 的结果（`java.base,java.compiler,java.desktop,java.instrument,java.management,java.net.http,java.sql,jdk.attach,jdk.httpserver,jdk.jdi,jdk.unsupported`）加运行期补充（`java.logging,java.naming,java.security.jgss,java.xml,jdk.crypto.ec,jdk.zipfs`）；可用 `CODEGRAPH_JLINK_MODULES` 覆盖。
- jlink 参数：`--strip-debug --no-header-files --no-man-pages --compress=zip-6`。
- 产物：`dist/codegraph-mcp-0.7.0-jre.zip`（**74,929,851 字节**，219 个文件），内含 `runtime/`（**52,921,517 字节**）、fat jar（40,507,726 字节）、Start 脚本、教程、LICENSE/NOTICE、规则模板、CI 模板、`web/index.html`。同时写 `dist/codegraph-mcp-0.7.0-jre.metrics.txt`（runtimeDirBytes/zipBytes/startupMs/modules）。
- 启动：包内运行时 `java -jar … version` **429 ms**（v0.7.0 实测）；此前 0.6.0 运行时上 `stats` 410 ms、fixtures/shop `--full --resolver jdt` 53 边正常（JDT 绑定解析依赖的模块齐全）。
- Start 脚本：`start.cmd` / `start.sh` 优先使用包内 `runtime/bin/java(.exe)`，其次 `CODEGRAPH_JAVA_HOME`… 实际顺序为 `CODEGRAPH_JAVA_HOME` → 包内 `runtime/` → 仓库便携 JDK → PATH；解包 `codegraph-mcp-0.7.0-jre.zip` 后 `Start/start.sh env` 显示 `JAVA_BIN=…/runtime/bin/java (21.0.13.1)`，无外部 JDK 也能跑 `cli stats`。
- 体积权衡：标准发布包 0.7.0 为 **38,401,357 字节**；jre 包多出约 36.5 MB（压缩后），换来零外部 JDK 依赖。
- 许可：jlink 运行时来自 OpenJDK（GPLv2 + Classpath Exception），可随产品再分发；`runtime/legal/` 下的第三方声明与 `LICENSE`/`NOTICE` 必须保留（脚本原样复制，不删 `legal/`）。

## 3. M-4：MCP Streamable HTTP + 多仓 / worktree

### 3.1 MCP Streamable HTTP（`codegraph mcp --http`）
- 启动：`codegraph mcp --db <graph.db> --http [--host 127.0.0.1] [--port 8765] [--path /mcp] [--token <token>]`；token 也可来自环境变量 `CODEGRAPH_MCP_TOKEN`；默认只监听 `127.0.0.1`，未配置 token 时日志会提示「仅建议绑定 127.0.0.1」。
- 协议（MCP 2025-03-26 / 2025-06-18 Streamable HTTP，JSON 响应模式，不提供 SSE 推送流）：
  - `POST /mcp`：单条 JSON-RPC 对象或批量数组。`initialize` → 200 + 响应头 `Mcp-Session-Id`、`MCP-Protocol-Version`，返回 `protocolVersion`（协商 2025-06-18 / 2025-03-26 / 2024-11-05，未知版本回落到 2025-06-18）、`capabilities{tools,resources}`、`serverInfo{name:codegraph-mcp,version}` 与 `instructions`；`notifications/*` → 202 空体；请求 → 200 `application/json` 的 JSON-RPC 响应。
  - 会话：除 `initialize` 外的请求必须带 `Mcp-Session-Id`（缺失 → JSON-RPC `-32600` 提示先 initialize；未知/过期 → HTTP 404）；`DELETE /mcp` 结束会话（204，未知 404）；`GET /mcp` 返回 405（规范允许服务器不提供 SSE 流）；`OPTIONS` → 204 并带 CORS 头（含 `Access-Control-Expose-Headers: Mcp-Session-Id, MCP-Protocol-Version`）。
  - 鉴权：配置 token 后校验 `Authorization: Bearer <token>`，不通过返回 401 + `WWW-Authenticate: Bearer`。
  - 方法：`tools/list`（与 stdio 相同的 8 个工具与 schema）、`tools/call`（同一批 service 调用与参数默认值；业务错误与 stdio 一样放在 payload.error / `isError`，未知工具为 JSON-RPC `-32602` 且消息含真实工具名）、`resources/list`、`resources/read`（`codegraph://skill`）、`ping`；未知方法 `-32601`、未知资源 `-32002`；请求体上限 1 MB（413）。
  - 并发：工具调用与 HTTP 只读服务一样用单锁串行访问 SQLite；会话表 `ConcurrentHashMap`，超过 256 个会话时清理 24 小时未活动会话。
- 测试：`McpHttpEndpointTest`（2 个用例）覆盖 401/200/202/400/404/405/204/413 语义、会话生命周期、8 工具名与 stdio 一致、explore 真实查询、未知工具、业务错误、资源读取、未知方法、DELETE 后失效。

### 3.2 多仓库（同一父目录工作区）
- 用法：把多个仓库放在同一父目录下，对父目录执行一次 `codegraph index <workspace> --full`——索引器会扫描整棵树的 `.java`，Symbol Solver / JDT 的 sourceRoots 按各仓库的 `src/main/java` 分别识别，跨仓引用可在同一图谱内解析。
- 实测（`MultiRepoAndWorktreeTest`）：`liba`（`com.acme.lib.Greeter`）+ `appb`（`com.acme.app.Main` 调用 `Greeter#greet`）→ 2 文件 / 3 边 / **3 条全部 EXACT** / 0 未解析；`callers Greeter#greet` 返回 `Main#main(String[])`（EXACT）。
- 限制（如实披露）：
  1. 没有「workspace 清单」概念，`repo_root` 记录的是父目录；
  2. 符号 key 仍是 `pkg.Cls#m`，**两个仓库存在完全相同 FQN 时会冲突**（后写入覆盖）；
  3. `change-context` 的 git diff 只在 `repo_root` 本身是 git 仓库时生效（父目录工作区通常不是，需用 `--files` 指定改动文件）；
  4. 跨仓调用解析依赖符号 key 与源码根发现，不解析二进制依赖/远程仓库。

### 3.3 git worktree
- 实测：主仓库与 `git worktree add` 出来的工作树各自持有 `.codegraph/graph.db`（各 10 文件 / 53 边，互不共享）；`.git` 文件指针对 git CLI 透明（`status`/`change`/`change --markdown` 均可用）；只在 worktree 修改文件后 worktree 图谱 `stale=true`、主仓库不受影响；worktree 内 `doctor` 13 项检查通过。
- 约定：每个 worktree 需要独立执行 `codegraph index`（或由查询前自动 catch-up 触发），图谱库不随 git 共享；`install` 写入当前 worktree 的 `.mcp.json`。
- 测试：`gitWorktreeHasIsolatedGraphAndChangeDetection`（无 git 时自动跳过）。

## 4. M-14：多轮 tool-use Agent A/B

### 4.1 实验脚本
- 位置：`benchmarks/llm_ab/run_agent_ab.py`（复用 `run_ab.py` 的 `score()` 与端点解析）。
- 两臂（同一 system 提示、同一 8 题冻结 ground truth，唯一变量是可用工具集合）：
  - `read`：`grep(pattern, max_results≤60)`、`read_file(path, start_line, end_line≤120 行)`、`list_files(name_contains≤60)`，真实读取 Hutool 仓库文件；
  - `graph`：`codegraph_callers`、`codegraph_explore`、`codegraph_impact`、`codegraph_affected_tests`、`codegraph_overview`，真实调用 `codegraph-mcp.jar` CLI。
- 循环：OpenAI 兼容 `/chat/completions` + `tools` + `tool_choice=auto`、`temperature=0`、`max_tokens=600`，最多 `--max-turns`（默认 6）轮；工具输出截断到 `--max-tool-output`（默认 4000 字符）；逐条记录轮数、工具调用次数、工具输出字符、输入/输出 token、耗时、服务端回显模型与错误。
- 端点：设置 `ZHIPUAI_API_KEY` → 智谱 `glm-4.7-flash`（可用 `LLM_MODEL` 覆盖）；`LLM_BASE_URL/LLM_API_KEY/LLM_MODEL` 任意兼容端点；无 key 回退 Pollinations 匿名 `openai-fast`（弱模型）。
- `--mock`：不联网，用确定性脚本策略（先调一次实际工具，再从工具输出里按正则抽取 `类#方法(参数)` 候选）验证工具执行器、多轮循环和打分链路；结果在 JSON/Markdown 中明确标注 `mock: true`。

### 4.2 本次结果

**(a) `--mock` 链路校验（非 LLM 结果）**：`results/2026-12-27-agent-mock.{json,md}`

| 臂 | 平均召回 | 全对率 | 平均轮数 | 平均工具调用 | 平均工具输出字符 |
|---|---:|---:|---:|---:|---:|
| read（grep/read_file） | 0.0% | 0% | 2 | 1 | 3,542 |
| graph（codegraph 工具） | 41.3% | 0% | 2 | 1 | 4,017 |

说明：mock 策略只是把工具输出里的 `类#方法` 原样抄出来（graph 的 callers 输出被 4000 字符截断，所以 9 项漏 1 项）；read 的 grep 输出是行文本、不含 `类#方法()` 形式，所以 0 分。该结果只证明链路可用。

**(b) 匿名端点单题试跑（真实多轮 tool-use；非 GLM）**：`results/2026-12-27-agent-pollinations-openai-fast.{json,md}`，任务 `callers-caesar`（9 个期望调用方），runs=1：

| 臂 | 命中 | 轮数 | 工具调用 | 工具输出字符 | 输入 tokens | 输出 tokens | 耗时 |
|---|---:|---:|---:|---:|---:|---:|---:|
| read | 0/9 | 5 | 4 | 2,877 | 6,482 | 425 | 25.5 s |
| graph | **8/9** | 2 | 1 | 4,017 | 3,246 | 309 | 10.6 s |

- 服务端回显模型 `accounts/fireworks/models/nemotron-lightning-3p5-30b-a3b`（弱模型，**不是 GLM-4.7-Flash**）。
- graph 臂 1 次 `codegraph_callers` 就拿到全部 9 个调用方，但工具输出按统一预算截断在 4000 字符，第 9 项被截掉，最终 8/9；read 臂 4 次 grep/read 仍没有拼出任何 `类#方法()` 形式的完整符号。

**(c) 8 题全量真实跑（未完成，已停止）**：尝试对 8 题 × 2 臂跑匿名端点全量多轮（`--max-turns 4 --delay 20`），因免费端点限流（约 1 次/45 秒，402/429 重试等待长）单个多轮任务需数分钟，会话内约 4 分钟后停止，未产出完整结果文件。因此 M-14 的真实数据目前只有上面的单题试跑；完整对照请在配置 `ZHIPUAI_API_KEY` 后用 §4.3 命令运行。

### 4.3 GLM-4.7-Flash 复现命令（待用户提供 key）

```bash
export ZHIPUAI_API_KEY=...            # 智谱开放平台 key；模型默认 glm-4.7-flash
python JAVA-MCP/benchmarks/llm_ab/run_agent_ab.py \
  --arms read,graph --runs 3 --max-turns 6 --delay 1 \
  --java "<JDK21>/bin/java" \
  --out JAVA-MCP/benchmarks/llm_ab/results/2026-12-27-agent-glm-4.7-flash.json \
  --md  JAVA-MCP/benchmarks/llm_ab/results/2026-12-27-agent-glm-4.7-flash.md
```

或任意兼容端点：`export LLM_BASE_URL=https://.../v1 LLM_API_KEY=... LLM_MODEL=glm-4.7-flash`。

### 4.4 口径与限制
- 本机无 `ZHIPUAI_API_KEY`，**M-14 的 GLM-4.7-Flash 部分未执行**；现有真实数据仅来自匿名弱模型（1 题 × 1 次），不能代表 GLM 表现，也不构成统计显著的 A/B（无 runs≥3 的均值±方差）。
- ground truth 由图谱生成，graph 臂工具与图谱同源（同 `word/11` 的同源口径）；两臂工具输出预算、轮数上限一致。
- 匿名免费端点限流严格（402/429 重试），多轮 read 臂轮数多时耗时明显更长。

## 5. 验证与产物（v0.7.0）

| 项 | 结果 |
|---|---|
| 测试 | **130 全绿**（新增 `McpHttpEndpointTest` 2、`MultiRepoAndWorktreeTest` 3、`InstallerTest` CI 1、`AnalysisServiceTest`/`HttpServerRunnerTest` 扩展断言） |
| 标准发布包 | `dist/codegraph-mcp-0.7.0.zip`（38,401,357 B，13 文件，含 `ci/codegraph.yml`、页面 0.7.0/130 项测试，`testzip` OK） |
| jlink 运行时包 | `dist/codegraph-mcp-0.7.0-jre.zip`（74,929,851 B，219 文件；runtime 52,921,517 B；启动 429 ms） |
| CLI 版本 / MCP 探针 | `codegraph-mcp 0.7.0`；`mcp_probe.py` → `PROBE OK`（8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow） |
| 后续 | B4 已收尾；M-14 的 GLM 复测需 `ZHIPUAI_API_KEY`；多仓 workspace 清单、符号 key 去冲突、M-10（JDT 类型/继承绑定）留待后续 |
