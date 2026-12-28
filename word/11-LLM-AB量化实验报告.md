# LLM A/B 量化实验报告（v0.5.2，2026-12-27）

> 目录：`JAVA-MCP/benchmarks/llm_ab/`；原始结果：`results/2026-12-27-pollinations-openai-fast.{json,md}`；任务集：`tasks.json`（由 `prepare_tasks.py` 从 Hutool 图谱库生成）。

## 1. 目的与设计

验证「把 codegraph 图谱上下文直接塞进 prompt」相比「开发者临时 grep 代码片段塞进 prompt」，对 LLM 回答代码结构问题的帮助有多大。

- **仓库**：Hutool 5.8.48（`临时产物/bench-repos/hutool-v5-master/`，2,277 文件）；图谱为 `--resolver jdt` 预取依赖后的库（EXACT 99.7%）。
- **三组臂**（同一 system 提示、`temperature=0`、`max_tokens=500`、单轮上下文注入，**非多轮 tool-use Agent**）：
  - **A（朴素 grep）**：按方法名在仓库内 grep 命中行（`file:line: 代码`，按路径排序），≤3200 字符预算。
  - **C（类名限定 grep，强基线）**：同样预算与格式，但优先取「文件名包含 owner 简单名」的文件（类自身与同名测试），并按文件轮转取样（每轮每文件最多 2 行），避免单个定义文件占满预算。C 臂是本实验跑完 A/B 后、发现 B 上下文明显更聚焦而补加的公平性强基线。
  - **B（codegraph）**：图谱上下文（callers / callees / 继承实现 / 文件行号与圈复杂度 / 模块与模块依赖 / affected-tests），长度按内容自然产生（158–1,528 字符，平均 756）。
- **题目（8 题，48 个期望项）**与 ground truth（来自图谱查询与 CLI `affected-tests` 的确定性输出）：

| 题 id | 类型 | 目标 | 期望项数 |
|---|---|---|---:|
| callers-caesar | callers | `cn.hutool.core.codec.Caesar#encode` | 9 |
| callers-urlbuilder-addpath | callers | `cn.hutool.core.net.url.UrlBuilder#addPath` | 9 |
| callers-dateutil-between | callers | `cn.hutool.core.date.DateUtil#between` | 9 |
| callees-strjoiner-append | callees | `StrJoiner#append(CharSequence)` 内部调用 | 2 |
| inheritance-generic-annotation | inheritance | 注解合成相关实现/子类 | 2 |
| detail-annotationutil | detail | `AnnotationUtil` 方法文件/起止行/圈复杂度（623 / 655 / 7） | 4 |
| module-json-util | module | 所属模块 `hutool-json` + 直接依赖 `hutool-core` | 2 |
| affected-tests-filetype | affected-tests | `FileTypeUtil#getType(File)` 影响的测试 | 11 |

- **评分**：规范化答案文本中匹配期望项（或其短形式 `expected_short`）的比例 = 单题召回；全部命中 = exact（全对）。汇总给 macro（8 题平均）与 micro（命中总数 / 48）。
- **上下文含答案率（oracle 上限）**：另算「期望项/短形式是否出现在该组上下文文本里」，用来把「上下文里有没有答案」与「模型有没有抄出来」分开。

## 2. 运行环境与过程（诚实记录）

- 本机**没有 `ZHIPUAI_API_KEY`**，也没有 Ollama。实际使用 Pollinations 匿名免费 OpenAI 兼容端点 `https://text.pollinations.ai/openai`，请求模型 `openai-fast`，**服务端回显模型为 `accounts/fireworks/models/nemotron-lightning-3p5-30b-a3b`**（已写入结果 JSON 的 `servedModels`）。**这不是原计划的 GLM-4.7-Flash**，属于能力较弱的 30B-A3B 级别模型。
- 该端点限流严格（约 1 次/45 秒，超额返回 402/429），偶发 502。过程共 3 轮：
  1. 首轮 A/B 出现多次 402，结果作废仅作参考；
  2. 第二轮 `--delay 46` 跑 A/B，仍有 3 个 502（已备份）；
  3. 给 `run_ab.py` 增加 `--resume`（按 `(run, task, arm)` 跳过已成功单元格）后续跑补齐失败的 A/B 单元格，再补 C 臂（C 臂首版未轮转取样、被定义文件占满预算，改为轮转后去掉旧 C 重跑，旧文件留存 `临时产物/scratch/bench-real/`）。
- **最终结果 24/24 全部成功**（每单元格保留 1 条成功记录，`runs=1`，无 error）。因跨轮合并，各单元格的日期相同但批次不同，延迟含网络波动，仅供参考。

## 3. 总体结果

| 组 | 成功调用 | macro 平均召回 | micro 召回（/48 项） | 全对率 | **上下文含答案率（micro）** | 平均上下文字符 | 平均 prompt tokens | 平均耗时 ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| A 朴素 grep（按方法名） | 8/8 | **3.1%** | 2.1%（1/48） | 0% | 6.3%（3/48） | 2,979 | 1,053.2 | 4,526 |
| C 类名限定 grep（轮转） | 8/8 | **15.6%** | 6.3%（3/48） | 12.5% | 8.3%（4/48） | 2,996 | 1,079.4 | 6,218 |
| B codegraph 图谱上下文 | 8/8 | **65.3%** | 47.9%（23/48） | **62.5%** | **100%（48/48）** | **756** | **436.6** | 4,612 |

要点：

1. **B 相比朴素 grep（A）平均召回高 21 倍（65.3% vs 3.1%）、全对率 62.5% vs 0%；相比强基线（C）也是 4.2 倍（65.3% vs 15.6%）。** 同时上下文平均只有 **756 字符**，不到 A/C 的三分之一；平均 prompt tokens **437 vs 1,053/1,079（省约 59%）**。
2. **A/C 失败的主因在上下文，不在模型**：3200 字符预算内，A 的 grep 片段平均只覆盖 6.3% 的期望项（8 题里没有一题覆盖全部答案，callers 三题覆盖 0/9）。原因是方法名（如 `addPath`、`encode`、`between`）在仓库里命中极多，按路径排序的前 3200 字符很快就被无关文件/同名方法占满。C 通过「类名文件优先 + 轮转」把覆盖从 3.1% 提到 15.6%，但 9 个调用方分散在多个测试类、每个测试类又有多处同名/辅助调用，3200 字符依然装不下。
3. **B 的 34.7% 未召回全部来自模型提取，而非图谱缺边**：B 的上下文里 **48/48 期望项全部存在（100%）**，但模型只抄出 23 项（micro 47.9%）。详见下一节。

## 4. 逐题结果与失败模式

| 题 | A（grep） | C（类名 grep） | B（图谱） | B 上下文含答案 | 备注 |
|---|---:|---:|---:|---:|---|
| callers-caesar（9） | 0/9 | 0/9 | **0/9** | 9/9 | B 只回了被问符号本身 `cn.hutool.core.codec.Caesar#encode` |
| callers-urlbuilder-addpath（9） | 0/9 | 0/9 | **0/9** | 9/9 | 同上，B 只回 `UrlBuilder#addPath(CharSequence)` |
| callers-dateutil-between（9） | 0/9 | 0/9 | **2/9** | 9/9 | B 只列出 `betweenDay` 等 2 项就停止 |
| callees-strjoiner-append（2） | 0/2 | 0/2 | **2/2 全对** | 2/2 | B 精确给出 `CharSequenceUtil#length`、`StrJoiner#append(CharSequence,int,int)` |
| inheritance-generic-annotation（2） | 0/2 | 0/2 | **2/2 全对** | 2/2 | A 答「无法确定」 |
| detail-annotationutil（4） | 1/4 | 1/4 | **4/4 全对** | 4/4 | A/C 把起始行猜成 624、复杂度猜成 3（真实 623、7）；B 全对 |
| module-json-util（2） | 0/2 | 2/2 全对 | **2/2 全对** | 2/2 | C 唯一全对的题：命中行里恰好带模块路径与依赖字样 |
| affected-tests-filetype（11） | 0/11 | 0/11 | **11/11 全对** | 11/11 | A 答「无法确定」；B 一次列出全部 11 个测试方法 |

- **B 的 5 道非 callers 题全部 2/2 或 4/4 或 11/11 满分**；失分集中在 3 道「9 个调用方列表」题：弱模型把问题理解成「解释/复述这个方法」，直接回显了被问符号，或只抄列表前两项。这属于**模型指令遵循/信息抽取能力上限**，不是上下文缺数据。
- 由此可预期：换成 GLM-4.7-Flash 或更强的指令遵循模型，B 组 callers 题的 0/9、2/9 大概率会显著改善；本报告不预设具体数值，需用 key 实测。

## 5. 已知限制（重要）

1. **不是原计划的模型**：无 `ZHIPUAI_API_KEY`，用的是匿名免费模型（回显 `nemotron-lightning-3p5-30b-a3b`）。结论方向（图谱上下文 ≫ 单次 grep）在弱模型上已很明显，但**绝对数值不可外推到 GLM/GPT/Claude**。
2. **单轮、非 Agent**：三组都是「一次性把上下文放进 prompt」。真实编码助手里 grep 工具可以多轮检索、按文件 read 全文、逐步缩小范围（多轮 Agent 下 A/C 的上限会高得多）。本实验衡量的是**「首屏/单轮上下文包」质量**，不是「图谱 vs 多轮 grep Agent」的总对决。
3. **Ground truth 与 B 上下文同源（自证偏差）**：期望项由 codegraph 图谱/CLI 生成，B 上下文也由同一图谱生成 → B 的「上下文含答案率 100%」在方法学上是必然的，不能当作「图谱相对真实世界 100% 完备」的证明（图谱自身的漏边/多算不在本实验内验证）。A/C 是独立文本检索，不受此偏差保护，但这也提醒我们：**本实验严格证明的是「图谱上下文包对答题的帮助」，不证明图谱相对真实调用关系的绝对正确率**（正确率证据见 `word/10` 的 auto/jdt/SCIP 交叉对比与 102 个测试）。
4. **评分是字符串包含匹配**：短形式可能误命中（例如方法名出现在别的全限定名里），也可能漏掉模型用了等价改写（如省略包名但分隔符不同）的正确答案；未做语义级判分，无人工盲评。
5. **每题只跑 1 次（runs=1）**：`temperature=0` 不保证完全确定，尤其本实验还跨批次合并、模型服务方可能变化，未统计方差/置信区间。
6. **题目集只有 8 题且全部在 Hutool**：题型集中在符号关系/元数据，未覆盖「写一段修复代码」「跨模块数据流」「架构设计」类开放任务；未测错误答案率（幻觉条目只没计分，未单独惩罚）。

## 6. 用 GLM-4.7-Flash（或任意兼容端点）复现

```bash
cd JAVA-MCP
# 任务已冻结在 benchmarks/llm_ab/tasks.json（如换仓库/重建图谱，用 prepare_tasks.py 重新生成，见 README）

# 方式一：智谱 GLM-4.7-Flash（推荐，免费档即可；默认 model=glm-4.7-flash，可用 LLM_MODEL 改）
export ZHIPUAI_API_KEY="你的key"
python benchmarks/llm_ab/run_ab.py --arms A,C,B --runs 3 \
  --out benchmarks/llm_ab/results/glm-4.7-flash.json \
  --md  benchmarks/llm_ab/results/glm-4.7-flash.md

# 方式二：任意 OpenAI 兼容端点
export LLM_BASE_URL="https://open.bigmodel.cn/api/paas/v4/chat/completions"
export LLM_API_KEY="..."
export LLM_MODEL="glm-4.7-flash"
python benchmarks/llm_ab/run_ab.py --arms A,C,B --runs 3 --out ... --md ...

# 失败续跑（跳过已成功单元格）：
python benchmarks/llm_ab/run_ab.py --resume benchmarks/llm_ab/results/glm-4.7-flash.json --out ... --md ...
```

改进实验的建议（留给下一轮）：多轮 tool-use Agent 对照（给 A 组 grep/read 工具循环，与给 B 组 codegraph MCP 工具循环对比，才是真实使用场景）；人工确认或编译验证的独立 ground truth；`--runs 5` 统计均值±标准差；把「幻觉调用方数」也纳入评分；换更强模型验证 B 组 callers 题是否如预期满分。
