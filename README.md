---
title: CodeGraph MCP
emoji: 🕸️
colorFrom: blue
colorTo: indigo
sdk: docker
app_port: 7860
pinned: false
license: apache-2.0
short_description: Java code graph REST API, live graph explorer and SQLite snapshot
---

# CodeGraph MCP — Live Demo（前后端 + SQLite 数据）

- **前端**：`web/index.html`（单文件静态页，优先调用同源 `/api/*` 在线接口；未连接 API 时自动回退内置演示数据）。
- **后端**：Java 21 `codegraph serve`（JDK 内置 `HttpServer`，零额外框架，只读 REST API + CORS + 限流 + 静态托管）。
- **数据**：SQLite 图谱快照 `shop.db` 在 Docker 构建阶段由 `fixtures/shop` 全量索引生成，内嵌进镜像，**无需外部数据库、不会过期、不需要持久卷**。

## REST API 一览

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/health` | 健康检查与图谱概要 |
| GET | `/api/stats` | 文件/符号/边/EXACT 覆盖率统计 |
| GET | `/api/graph?q=placeOrder&depth=1` | 前端图谱可视化子图（节点、边、布局坐标、源码片段） |
| GET | `/api/explore?q=...` | 符号检索与上下文包 |
| GET | `/api/callers?symbol=...` | 调用方分析 |
| GET | `/api/impact?symbol=...` | 影响面分析 |
| GET | `/api/affected-tests?symbol=...` | 受影响测试选择 |
| GET | `/api/overview` | 仓库全景（模块/路由/环/热点） |
| GET | `/api/analysis/cycles\|dead-code\|hotspots\|complexity` | 静态结构分析 |

本地运行：

```bash
cd JAVA-MCP
mvn package -DskipTests
java -jar target/codegraph-mcp.jar index fixtures/shop --db /tmp/shop.db --full
java -jar target/codegraph-mcp.jar serve --db /tmp/shop.db --web ../web --port 7860
# 打开 http://localhost:7860/
```

## 免费部署方式

### 方案 A：Hugging Face Spaces（推荐，16GB 内存、48 小时才休眠）

1. 注册 <https://huggingface.co/join>（无需信用卡），在 <https://huggingface.co/new-space> 创建 Space：
   - Space SDK 选 **Docker**（镜像内已带 `README.md` YAML frontmatter，`app_port: 7860`）
   - Hardware 选 **CPU basic (FREE)**（2 vCPU / 16 GB RAM）
2. 在 <https://huggingface.co/settings/tokens> 创建 **Write** 权限 token。
3. 在本目录执行：

```bash
git remote add hf https://huggingface.co/spaces/<你的用户名>/<space名称>
git push hf main
# 用户名密码提示：用户名填 HF 用户名，密码粘贴 Write token
```

推送后 HF 自动构建 Docker 镜像并上线，公网地址形如 `https://<用户名>-<space名>.hf.space`。

### 方案 B：Render 免费 Web Service（前后端合一）

1. 把本目录推到一个 GitHub 仓库（Render 部署需要关联 GitHub/GitLab 仓库）。
2. 在 <https://dashboard.render.com/blueprint> 选择 **New Blueprint Instance**，选中该仓库（仓库已带 `render.yaml`，默认 `plan: free`）。
3. 部署完成后得到 `https://codegraph-mcp.onrender.com`。
   - 免费额度：750 小时/月、512MB 内存、无需信用卡；15 分钟无访问休眠，唤醒约 1 分钟。
   - 说明：Render 免费 Postgres 30 天会过期，因此本项目采用镜像内嵌 SQLite 快照规避这一限制。

### 方案 C：前后端分开（前端 Cloudflare Pages / Vercel + 后端 Render 或 HF Spaces）

1. 先按方案 A 或 B 部署后端，拿到 HTTPS 后端地址 `https://<backend-url>`。
2. 前端静态托管配置：
   - **Cloudflare Pages**：Framework preset = None，Build command = 留空，Output directory = `web`
   - **Vercel**：Framework Preset = Other，Output Directory = `web`
3. 让独立前端找到后端 API（二选一）：
   - 编辑 `web/index.html` 的 `<meta name="codegraph-api" content="https://<backend-url>">`；或
   - 访问前端时带参数 `https://<frontend-url>/?api=https://<backend-url>`。
   后端已开启 CORS（默认 `*`），跨域直接可用。
