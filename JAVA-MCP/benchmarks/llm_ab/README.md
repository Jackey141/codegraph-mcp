# LLM A/B 量化实验（benchmarks/llm_ab）

用真实仓库（默认 Hutool）上由**图谱得出 ground truth** 的 8 个问题，比较三种上下文对 LLM 回答质量的影响：

- **A 组（朴素 grep）**：问题 + 在仓库源码里按方法名 grep 出的命中行（`文件:行: 代码`，按路径排序，截断到 3200 字符预算）。
- **C 组（类名限定 grep，后补的更强基线）**：同样预算与格式，但先扫「文件名包含 owner 简单名」的文件（类自身与同名测试，如 `Caesar.java`/`CaesarTest.java`），再扫其余文件。
- **B 组（codegraph）**：问题 + codegraph 图谱上下文（callers / callees / 继承实现 / 文件行号与复杂度 / 模块及模块依赖 / affected-tests）。

三组的 system 提示、问题文本、输出上限一致，唯一变量是上下文来源；评分按「必须命中的期望项召回率」（期望项来自图谱/CLI 的确定性结果）。三组都只做**单轮上下文注入**（不是多轮 tool-use Agent）。

## 文件

| 文件 | 作用 |
|---|---|
| `prepare_tasks.py` | 从图谱库生成 `tasks.json`（含 ground truth、B 组上下文；affected-tests 调 CLI） |
| `tasks.json` | 8 道题冻结结果（repo/db 路径、期望项、期望短形式、B 上下文） |
| `run_ab.py` | 调 OpenAI 兼容接口跑 A/B（含 C）、打分、输出 JSON + Markdown；`--resume` 续跑缺失单元格；`--delay` 控制调用间隔 |
| `results/` | 运行结果（如 `2026-12-27-pollinations-openai-fast.{json,md}`） |

## 题目（tasks.json）

| id | 类型 | 期望项数 | 考察 |
|---|---|---:|---|
| callers-caesar | callers | 9 | `Caesar#encode(String,int)` 的直接调用者 |
| callers-urlbuilder-addpath | callers | 9 | `UrlBuilder#addPath(CharSequence)` 的直接调用者 |
| callers-dateutil-between | callers | 9 | `DateUtil#between(Date,Date,DateUnit)` 的直接调用者 |
| callees-strjoiner-append | callees | 2 | `StrJoiner#append(CharSequence)` 调用的仓库内方法 |
| inheritance-generic-annotation | inheritance | 2 | 类的直接父类/接口 |
| detail-annotationutil | detail | 4 | 文件、起止行、圈复杂度 |
| module-json-util | module | 2 | 所属 Maven 模块与直接模块依赖 |
| affected-tests-filetype | affected-tests | 11 | 修改 `FileTypeUtil#getType(File)` 受影响的测试 |

## 运行

```bash
# 1) 生成任务（依赖已建好的图谱 DB；在 JAVA-MCP 目录下）
python benchmarks/llm_ab/prepare_tasks.py \
  --repo ../临时产物/bench-repos/hutool-v5-master \
  --db   ../临时产物/scratch/bench-real/hutool-ab.db \
  --java "../临时产物/tools/jdk-21.0.13.1+2/bin/java" \
  --classpath "target/classes;target/codegraph-mcp.jar" \
  --out benchmarks/llm_ab/tasks.json

# 2) 跑 A/B（默认：无 key 时走匿名免费接口，1 次/45 秒限流 → 用 --delay 46）
python benchmarks/llm_ab/run_ab.py --delay 46 \
  --out benchmarks/llm_ab/results/2026-12-27-pollinations-openai-fast.json \
  --md  benchmarks/llm_ab/results/2026-12-27-pollinations-openai-fast.md

# 续跑（跳过已有成功结果的 (run, task, arm) 单元格；补 C 臂/补失败单元格）
python benchmarks/llm_ab/run_ab.py --arms C --delay 46 --resume results/xxx.json --out results/xxx.json --md results/xxx.md

# 用 GLM-4.7-Flash（智谱开放平台免费档）或任意 OpenAI 兼容接口：
ZHIPUAI_API_KEY=sk-... python benchmarks/llm_ab/run_ab.py --delay 1 --out results/glm.json
# 或：LLM_BASE_URL=https://.../v1 LLM_API_KEY=... LLM_MODEL=... python ...
```

环境变量：`ZHIPUAI_API_KEY` 存在时默认用智谱（`https://open.bigmodel.cn/api/paas/v4/chat/completions`，`LLM_MODEL` 默认 `glm-4.7-flash`）；否则走 `https://text.pollinations.ai/openai`（匿名限流 1 次/45 秒）；显式 `LLM_BASE_URL` 优先。

## 口径与限制（如实披露）

- **单轮上下文注入**，不是多轮 tool-use Agent 循环：衡量的是「上下文包质量」，不是「模型会不会调用工具」。
- 评价指标为期望项**召回率**（全命中=exact）与 prompt/completion token、耗时；未惩罚多余输出（两组的提示词同样要求简洁，限制输出 500 tokens）。
- 匿名免费模型（Pollinations 的 `openai-fast`）与 GLM-4.7-Flash 结果可能不同；本机未配置 `ZHIPUAI_API_KEY`，结果文件里的模型名/服务端回显模型与日期已如实记录，复现 GLM 只需按其免费档配置 key 重跑。
- A/C 组 grep 预算与 B 组上下文字符预算相同（≤3200 字符）；A/C 组只给命中行、不给整文件，避免上下文过大导致不公平（更接近「临时 grep 一下」的做法）。
- 匿名免费模型是弱模型（回显模型 `nemotron-lightning-3p5-30b-a3b`）：实测会只回显被问符号、或只复述上下文列表的前两项（上下文里明明有全部 9 项），属于模型能力上限，报告需与上下文质量分开披露。
- 免费接口限流严格（1 次/45 秒/网络）时整轮 16 次调用约需 13–15 分钟；`--delay 46` + 402 退避重试（50 秒起）已内置。

## 本轮已跑结果（2026-12-27，匿名免费模型，非 GLM）

完整分析见 `../../../word/11-LLM-AB量化实验报告.md`；结果文件 `results/2026-12-27-pollinations-openai-fast.{json,md}`（24/24 调用成功，跨轮 `--resume` 补齐）。

| 组 | macro 平均召回 | micro 召回（/48） | 全对率 | 上下文含答案率（micro） | 平均上下文字符 | 平均 prompt tokens |
|---|---:|---:|---:|---:|---:|---:|
| A 朴素 grep | 3.1% | 2.1% | 0% | 6.3% | 2,979 | 1,053.2 |
| C 类名限定轮转 grep | 15.6% | 6.3% | 12.5% | 8.3% | 2,996 | 1,079.4 |
| B 图谱上下文 | **65.3%** | 47.9% | **62.5%** | **100%** | **756** | **436.6** |

注意：服务端实际模型为 `nemotron-lightning-3p5-30b-a3b`（弱模型），B 组 3 道 9 项 callers 题模型只回显被问符号或只列前 2 项（上下文里 9/9 全在）；ground truth 与 B 上下文同源、单轮非 Agent、runs=1。换 GLM 只需 `export ZHIPUAI_API_KEY=...` 后 `--arms A,C,B --runs 3`。

## v0.7.0（M-14）：多轮 tool-use Agent A/B（`run_agent_ab.py`）

在单轮注入实验之外，新增**多轮工具调用**对照：`read` 臂（`grep` / `read_file` / `list_files`，真实读仓库文件）vs `graph` 臂（`codegraph_callers` / `codegraph_explore` / `codegraph_impact` / `codegraph_affected_tests` / `codegraph_overview`，真实调用 CLI），同一 system 提示、同一 8 题 ground truth、同一 `score()`；逐条记录轮数、工具调用次数、工具输出字符、输入/输出 token、耗时与回显模型。

```bash
# GLM-4.7-Flash（推荐：需要 ZHIPUAI_API_KEY）
export ZHIPUAI_API_KEY=...
python benchmarks/llm_ab/run_agent_ab.py --arms read,graph --runs 3 --max-turns 6 --delay 1 \
  --java "<JDK21>/bin/java" \
  --out benchmarks/llm_ab/results/agent-glm.json --md benchmarks/llm_ab/results/agent-glm.md

# 任意 OpenAI 兼容端点
export LLM_BASE_URL=https://.../v1 LLM_API_KEY=... LLM_MODEL=...   # 同上运行

# 离线校验（不联网，确定性脚本策略，仅验证工具执行器/多轮循环/打分；结果标注 mock）
python benchmarks/llm_ab/run_agent_ab.py --mock --java "<JDK21>/bin/java" \
  --out benchmarks/llm_ab/results/2026-12-27-agent-mock.json --md benchmarks/llm_ab/results/2026-12-27-agent-mock.md
```

本轮（无 `ZHIPUAI_API_KEY`）：
- `results/2026-12-27-agent-mock.{json,md}`：链路校验，read 平均召回 0% / graph 41.3%（非 LLM 结果）。
- `results/2026-12-27-agent-pollinations-openai-fast.{json,md}`：匿名弱模型（`nemotron-lightning-3p5-30b-a3b`）单题 `callers-caesar` 实测：graph 8/9（2 轮 1 次工具，输入 3,246 tokens）vs read 0/9（5 轮 4 次工具，输入 6,482 tokens）。
- 8 题全量匿名多轮因免费端点限流（约 1 次/45 秒）未在本轮跑完；GLM 复测用上面的命令。
- 口径与限制、完整结论见 `../../../word/15-B4-生态与Agent评估报告.md` §4。
