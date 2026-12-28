# 我的项目规则
请勿删除本行

<!-- codegraph:start -->
## CodeGraph（Java 代码图谱 MCP）

本项目已建立 Java 代码图谱。涉及**代码结构**的问题，先用图谱工具，不要先 grep 或派读文件的子 Agent：

- 想知道「某功能/流程怎么实现」→ `explore`（query 带英文类名/方法名/关键字；`mode=auto` 给源码+调用链+影响+测试，`mode=flow` 看调用链，`mode=area` 看包概览）
- 想知道「谁调用了 X」→ `callers`（depth 1–2）
- 想知道「改 X 会影响什么」→ `impact`（depth 3）
- 想知道「该跑哪些测试」→ `affected-tests`（结果带 risk/reason=static|coverage|both/why/via/evidence、confidence、runAllFallback；静态可达 ≠ 覆盖率；有 JaCoCo 报告可传 `coverage`，想对照全量传 `shadow=true`）
- 想知道「这次 git 改动要关注什么」→ `change-context`（`base=main` 或 `files=[...]`；看 riskSummary 与 minimalReadSet）
- 想知道「图谱是否新鲜 / 刚切了分支」→ `index-status`，必要时 `sync`（查询前也会自动做轻量 catch-up）

约定：
- 先把 `explore` 返回的 `key` 原样传给其他工具，这是最稳的符号写法。
- 返回里有 `budget.truncated: true` 时，按 `budget.next` 再取，或改用 `compact: true` / `detail: "brief"`。
- 工具返回为空或提示 coverage/unresolved 时，再退回 Read/Grep 核实；不要把「没查到」当作「不存在」。
- 不要在已用图谱工具得到答案后，再重复读整文件铺上下文。
- 修改代码后直接查询即可（MCP 会自动增量同步）；需要手动同步时执行 `Start\start.cmd sync --db <db>`。
<!-- codegraph:end -->
