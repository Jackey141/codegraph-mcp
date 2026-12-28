# LLM 多轮 tool-use Agent A/B 结果（M-14）

- 生成时间：2026-12-27T22:58:10+08:00
- 端点：`https://text.pollinations.ai/openai`；模型：`openai-fast`；provider=`pollinations-keyless`；runs=1；mock=False
- 服务端回显模型：`accounts/fireworks/models/nemotron-lightning-3p5-30b-a3b`
- 任务：1 道（benchmarks/llm_ab/tasks.json）

## 汇总（均值 ± 标准差）

| 臂 | 有效/总数 | 平均召回 | 召回标准差 | 全对率 | 平均轮数 | 平均工具调用 | 平均工具输出字符 | 平均输入 tokens | 平均输出 tokens | 平均耗时 ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| read（grep/read_file） | 1/1 | 0.0% | 0.0% | 0.0% | 5.00 | 4.00 | 2877 | 6482 | 425 | 25492 |
| graph（codegraph 工具） | 1/1 | 88.9% | 0.0% | 0.0% | 2.00 | 1.00 | 4017 | 3246 | 309 | 10595 |

## 逐题结果（run 1）

| 题 | 臂 | 命中/总数 | 召回 | 轮数 | 工具调用 | 工具字符 | 输入 tokens | 错误 |
|---|---|---:|---:|---:|---:|---:|---:|---|
| callers-caesar | read | 0/9 | 0% | 5 | 4 | 2877 | 6482 | - |
| callers-caesar | graph | 8/9 | 89% | 2 | 1 | 4017 | 3246 | - |

## 口径与限制

- 两臂使用同一 system 提示、同一问题、同一冻结 ground truth 与评分函数（`run_ab.score`）；唯一变量是可用工具集合。
- 每臂最多 `--max-turns` 轮；工具输出截断到 `--max-tool-output` 字符；工具调用次数、轮数、token 与耗时逐条记录。
- ground truth 由图谱生成；graph 臂工具与图谱同源，属于方法学上的对照（衡量 Agent 能否把图谱信息提取出来），不等同于图谱相对真实世界零漏边。
- 匿名免费端点（Pollinations `openai-fast`）为弱模型且实测不支持 `tools`（不返回 tool_calls），因此无 key 时结果不能代表 GLM-4.7-Flash；配置 `ZHIPUAI_API_KEY` 后重跑即可。
