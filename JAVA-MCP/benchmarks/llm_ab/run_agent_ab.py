#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""M-14（v0.7.0）：多轮 tool-use Agent A/B —— 图谱工具 vs 朴素读文件工具。

两臂（同一 system 提示、同一问题、同一评分口径，来自 tasks.json 的冻结 ground truth）：
  read  ：Agent 只有 grep / read_file / list_files（真实读 Hutool 仓库文件）
  graph ：Agent 只有 codegraph CLI 工具（callers / explore / impact / affected-tests / overview，执行真实 CLI）

每臂最多 --max-turns 轮工具调用；最终回答按「期望项召回率」打分（与 run_ab.py 同一 score()）。
支持：
  - 智谱 GLM-4.7-Flash：设置 ZHIPUAI_API_KEY（可选 LLM_MODEL，默认 glm-4.7-flash）
  - 任意 OpenAI 兼容端点：LLM_BASE_URL / LLM_API_KEY / LLM_MODEL
  - 无 key 时回退匿名免费接口（openai-fast，弱模型，可能不支持 tools —— 会如实记为 0 次工具调用）
  - --mock：不联网，用确定性脚本策略（先调一次工具，再从工具输出里抽取 `类#方法` 候选）验证
    工具执行器 / 多轮循环 / 打分链路；结果明确标注为 mock，不代表任何模型能力。

用法：
  export ZHIPUAI_API_KEY=...            # 然后
  python benchmarks/llm_ab/run_agent_ab.py --arms read,graph --runs 3 --delay 1 \
    --out benchmarks/llm_ab/results/2026-12-27-agent-glm-4.7-flash.json \
    --md  benchmarks/llm_ab/results/2026-12-27-agent-glm-4.7-flash.md
  python benchmarks/llm_ab/run_agent_ab.py --mock --out ...json --md ...md   # 离线校验
"""
import argparse
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from statistics import mean, pstdev

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from run_ab import score  # noqa: E402  同一评分口径

SYSTEM = (
    "你是一个代码理解助手，可以调用工具查询本地 Java 代码图谱或搜索仓库文件。"
    "请多轮调用工具收集证据，最后用简洁中文回答；必须逐项列出完整符号名"
    "（类#方法(参数) 或 类名/文件/行号/数字），不要编造。"
)
SKIP_DIRS = {".git", "target", "build", "node_modules", "out", "dist"}

GRAPH_TOOLS = [
    {"type": "function", "function": {
        "name": "codegraph_callers",
        "description": "查询调用某符号的调用方（反向调用，含调用点与 tier）。",
        "parameters": {"type": "object", "properties": {
            "symbol": {"type": "string", "description": "全限定名 或 Class#method(params)"},
            "depth": {"type": "integer", "default": 1, "description": "调用链深度，默认 1"}},
            "required": ["symbol"]}}},
    {"type": "function", "function": {
        "name": "codegraph_explore",
        "description": "按关键字/符号检索图谱：符号、文件、签名、调用关系与上下文。",
        "parameters": {"type": "object", "properties": {
            "query": {"type": "string"},
            "mode": {"type": "string", "enum": ["auto", "symbol", "flow", "area"], "default": "symbol"}},
            "required": ["query"]}}},
    {"type": "function", "function": {
        "name": "codegraph_impact",
        "description": "改动影响面：沿调用/继承/类型依赖反向遍历。",
        "parameters": {"type": "object", "properties": {
            "symbol": {"type": "string"},
            "depth": {"type": "integer", "default": 2}},
            "required": ["symbol"]}}},
    {"type": "function", "function": {
        "name": "codegraph_affected_tests",
        "description": "静态分析认为受某符号影响的测试方法列表。",
        "parameters": {"type": "object", "properties": {"symbol": {"type": "string"}}, "required": ["symbol"]}}},
    {"type": "function", "function": {
        "name": "codegraph_overview",
        "description": "仓库全景：规模、构建模块、包分布、热点、文档摘要。",
        "parameters": {"type": "object", "properties": {}}}},
]

READ_TOOLS = [
    {"type": "function", "function": {
        "name": "grep",
        "description": "在仓库 .java 文件中按正则搜索，返回 文件:行号: 内容（默认最多 30 条）。",
        "parameters": {"type": "object", "properties": {
            "pattern": {"type": "string"},
            "max_results": {"type": "integer", "default": 30}},
            "required": ["pattern"]}}},
    {"type": "function", "function": {
        "name": "read_file",
        "description": "读取仓库内文件指定行区间（1-based，最多 120 行）。",
        "parameters": {"type": "object", "properties": {
            "path": {"type": "string"},
            "start_line": {"type": "integer", "default": 1},
            "end_line": {"type": "integer", "default": 80}},
            "required": ["path"]}}},
    {"type": "function", "function": {
        "name": "list_files",
        "description": "列出仓库内 .java 文件相对路径（可按文件名子串过滤，最多 60 个）。",
        "parameters": {"type": "object", "properties": {"name_contains": {"type": "string", "default": ""}}}}},
]


def _clip(s: str, budget: int) -> str:
    if len(s) <= budget:
        return s
    return s[:budget] + "\n…（已截断，共 %d 字符）" % len(s)


class ToolBox:
    """执行两臂的真实工具（graph 调 codegraph CLI；read 在本地仓库上 grep/read）。"""

    def __init__(self, repo: str, db: str, java: str, jar: str, budget: int):
        self.repo = repo
        self.db = db
        self.java = java
        self.jar = jar
        self.budget = budget
        self._files = None

    # ---------- graph arm ----------
    def graph(self, name: str, args: dict) -> str:
        symbol = str(args.get("symbol") or "").strip()
        if name == "codegraph_callers":
            cli = ["callers", symbol, "--depth", str(int(args.get("depth") or 1)), "--limit", "30", "--compact"]
        elif name == "codegraph_impact":
            cli = ["impact", symbol, "--depth", str(int(args.get("depth") or 2)), "--limit", "40", "--compact"]
        elif name == "codegraph_affected_tests":
            cli = ["affected-tests", symbol, "--limit", "40", "--compact"]
        elif name == "codegraph_explore":
            query = str(args.get("query") or "").strip()
            mode = str(args.get("mode") or "symbol")
            if mode not in ("auto", "symbol", "flow", "area"):
                mode = "symbol"
            cli = ["explore", query, "--mode", mode, "--detail", "brief", "--limit", "8", "--compact"]
        elif name == "codegraph_overview":
            cli = ["overview", "--limit", "10"]
        else:
            return "未知工具: " + name
        if not cli[-1].startswith("--") and cli[0] in ("callers", "impact", "affected-tests", "explore") and not (
                len(cli) > 1 and cli[1].strip()):
            return "缺少必需参数: symbol/query"
        try:
            p = subprocess.run([self.java, "-jar", self.jar, *cli, "--db", self.db],
                               capture_output=True, timeout=120)
            out = p.stdout.decode("utf-8", "replace") or p.stderr.decode("utf-8", "replace")
        except Exception as e:  # noqa
            return "工具执行失败: %s" % e
        try:
            j = json.loads(out)
            if isinstance(j, dict) and j.get("error"):
                return _clip(json.dumps(j, ensure_ascii=False), self.budget)
            return _clip(json.dumps(j, ensure_ascii=False, indent=1), self.budget)
        except Exception:
            return _clip(out.strip(), self.budget)

    # ---------- read arm ----------
    def _java_files(self):
        if self._files is None:
            files = []
            for dp, dns, fns in os.walk(self.repo):
                dns[:] = sorted(d for d in dns if d not in SKIP_DIRS)
                for fn in sorted(fns):
                    if fn.endswith(".java"):
                        files.append(os.path.join(dp, fn))
            self._files = files
        return self._files

    def read(self, name: str, args: dict) -> str:
        if name == "grep":
            pat = str(args.get("pattern") or "")
            if not pat:
                return "缺少必需参数: pattern"
            try:
                rx = re.compile(pat)
            except re.error as e:
                return "非法正则: %s" % e
            limit = max(1, min(60, int(args.get("max_results") or 30)))
            lines = []
            for path in self._java_files():
                rel = os.path.relpath(path, self.repo).replace("\\", "/")
                try:
                    with open(path, "r", encoding="utf-8", errors="replace") as f:
                        for i, line in enumerate(f, 1):
                            if rx.search(line):
                                lines.append("%s:%d: %s" % (rel, i, line.strip()[:180]))
                                if len(lines) >= limit:
                                    break
                except OSError:
                    continue
                if len(lines) >= limit:
                    break
            return _clip("命中 %d 行：\n" % len(lines) + "\n".join(lines), self.budget) if lines else "没有命中"
        if name == "read_file":
            rel = str(args.get("path") or "").replace("\\", "/").lstrip("/")
            path = os.path.normpath(os.path.join(self.repo, rel))
            if not path.startswith(os.path.normpath(self.repo)):
                return "路径越界: " + rel
            if not os.path.isfile(path):
                return "文件不存在: " + rel
            try:
                with open(path, "r", encoding="utf-8", errors="replace") as f:
                    all_lines = f.readlines()
            except OSError as e:
                return "读取失败: %s" % e
            start = max(1, int(args.get("start_line") or 1))
            end = min(len(all_lines), max(start, int(args.get("end_line") or 80)), start + 119)
            chunk = ["%d: %s" % (i, all_lines[i - 1].rstrip()[:200]) for i in range(start, end + 1)]
            return _clip("\n".join(chunk), self.budget)
        if name == "list_files":
            sub = str(args.get("name_contains") or "").lower()
            files = [os.path.relpath(p, self.repo).replace("\\", "/") for p in self._java_files()
                     if not sub or sub in os.path.basename(p).lower()]
            return _clip("共 %d 个（显示前 60）：\n" % len(files) + "\n".join(files[:60]), self.budget)
        return "未知工具: " + name


def chat_tools(url: str, key: str, model: str, messages: list, tools: list,
               max_tokens: int = 600, timeout: int = 120):
    body = {"model": model, "messages": messages, "tools": tools, "tool_choice": "auto",
            "temperature": 0, "max_tokens": max_tokens}
    data = json.dumps(body, ensure_ascii=False).encode("utf-8")
    headers = {"Content-Type": "application/json"}
    if key:
        headers["Authorization"] = "Bearer " + key
    last = None
    for attempt in range(4):
        try:
            t0 = time.time()
            req = urllib.request.Request(url, data=data, headers=headers, method="POST")
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                payload = json.loads(resp.read().decode("utf-8", "replace"))
            dt = int((time.time() - t0) * 1000)
            choice = (payload.get("choices") or [{}])[0]
            msg = choice.get("message") or {}
            usage = payload.get("usage") or {}
            return dict(message=msg, finishReason=choice.get("finish_reason"), latencyMs=dt,
                        promptTokens=usage.get("prompt_tokens"), completionTokens=usage.get("completion_tokens"),
                        servedModel=payload.get("model"), error=None)
        except urllib.error.HTTPError as e:  # noqa
            last = "HTTP %s: %s" % (e.code, e.read()[:200].decode("utf-8", "replace"))
            time.sleep(50 if e.code == 402 else (10 if e.code == 429 else 5))
        except Exception as e:  # noqa
            last = "%s: %s" % (type(e).__name__, e)
            time.sleep(3 + 2 * attempt)
    return dict(message={}, finishReason=None, latencyMs=0, promptTokens=None, completionTokens=None,
                servedModel=None, error=str(last))


TOKEN_RX = re.compile(r"[A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)*#[<\w>]+\([^)\s]*\)|[A-Za-z_$][\w$]*#[\w$]+")


def mock_candidates(text: str) -> str:
    """确定性「抄写」策略：从工具输出里抽取 `类#方法(参数)` 形式的候选并去重。"""
    seen = []
    for m in TOKEN_RX.findall(text):
        if m not in seen:
            seen.append(m)
    return "候选：" + "、".join(seen[:60]) if seen else "无候选"


def run_one(task: dict, arm: str, toolbox: ToolBox, args, url, key, model):
    """执行一个 (task, arm) 单元格；返回统一结果字典。"""
    tools = GRAPH_TOOLS if arm == "graph" else READ_TOOLS
    dispatch = toolbox.graph if arm == "graph" else toolbox.read
    if args.mock:
        sym = task.get("symbol") or ""
        if arm == "graph":
            kind = task.get("kind")
            if kind in ("callers",):
                name, targs = "codegraph_callers", {"symbol": sym, "depth": 1}
            elif kind in ("affected-tests",):
                name, targs = "codegraph_affected_tests", {"symbol": sym, "depth": 3}
            else:
                name, targs = "codegraph_explore", {"query": sym, "mode": "auto"}
        else:
            method = sym.split("#", 1)[1].split("(", 1)[0] if "#" in sym else sym.rsplit(".", 1)[-1]
            name, targs = "grep", {"pattern": r"\b" + re.escape(method) + r"\b", "max_results": 30}
        out = dispatch(name, targs)
        answer = mock_candidates(out)
        sc = score(task, answer)
        return dict(task=task["id"], arm=arm, run=args._run, mock=True, answer=answer[:400],
                    error=None, score=sc, turns=2, toolCalls=1, toolChars=len(out),
                    promptTokens=0, completionTokens=0, latencyMs=0, servedModel="mock",
                    transcript=[{"tool": name, "args": targs, "chars": len(out)}])

    messages = [{"role": "system", "content": SYSTEM}, {"role": "user", "content": task["question"]}]
    turns = tool_calls = tool_chars = pt = ct = latency = 0
    answer = ""
    error = None
    served = set()
    transcript = []
    for _ in range(args.max_turns):
        r = chat_tools(url, key, model, messages, tools, args.max_tokens)
        if r["servedModel"]:
            served.add(str(r["servedModel"]))
        if r["error"]:
            error = r["error"]
            break
        turns += 1
        latency += r["latencyMs"]
        pt += r["promptTokens"] or 0
        ct += r["completionTokens"] or 0
        msg = r["message"]
        calls = msg.get("tool_calls") or []
        if not calls:
            answer = str(msg.get("content") or msg.get("reasoning_content") or "").strip()
            break
        # 回传 assistant tool_calls（保留服务端原始字段）
        replay = {"role": "assistant", "content": msg.get("content") or "", "tool_calls": calls}
        if msg.get("reasoning_content"):
            replay["reasoning_content"] = msg.get("reasoning_content")
        messages.append(replay)
        for c in calls:
            fn = c.get("function") or {}
            name = fn.get("name") or ""
            raw = fn.get("arguments")
            try:
                targs = json.loads(raw) if isinstance(raw, str) and raw.strip() else (raw or {})
                if not isinstance(targs, dict):
                    targs = {}
            except Exception:
                targs = {}
            out = dispatch(name, targs)
            tool_calls += 1
            tool_chars += len(out)
            transcript.append({"tool": name, "args": targs, "chars": len(out)})
            messages.append({"role": "tool", "tool_call_id": c.get("id") or ("call_%d" % tool_calls),
                             "content": out})
    else:
        if not answer and not error:
            error = "max_turns (%d) 内未给出最终回答" % args.max_turns
    if error and not answer:
        sc = dict(matched=0, total=len(task.get("expected") or []), recall=0.0, exact=False,
                  missing=list(task.get("expected") or []))
    else:
        sc = score(task, answer)
    return dict(task=task["id"], arm=arm, run=args._run, mock=False, answer=answer[:600], error=error,
                score=sc, turns=turns, toolCalls=tool_calls, toolChars=tool_chars,
                promptTokens=pt, completionTokens=ct, latencyMs=latency,
                servedModel=",".join(sorted(served)) if served else None, transcript=transcript)


def agg(rows: list):
    ok = [r for r in rows if not r.get("error")]
    n = len(rows)
    if not ok:
        return dict(n=n, ok=0, errorCount=n)
    recalls = [r["score"]["recall"] for r in ok]
    return dict(
        n=n, ok=len(ok), errorCount=n - len(ok),
        meanRecall=round(mean(recalls), 4),
        stdRecall=round(pstdev(recalls), 4) if len(recalls) > 1 else 0.0,
        minRecall=round(min(recalls), 4), maxRecall=round(max(recalls), 4),
        exactRate=round(sum(1 for r in ok if r["score"]["exact"]) / len(ok), 4),
        meanTurns=round(mean(r["turns"] for r in ok), 2),
        meanToolCalls=round(mean(r["toolCalls"] for r in ok), 2),
        meanToolChars=round(mean(r["toolChars"] for r in ok), 1),
        meanInputTokens=round(mean(r["promptTokens"] or 0 for r in ok), 1),
        meanOutputTokens=round(mean(r["completionTokens"] or 0 for r in ok), 1),
        meanLatencyMs=round(mean(r["latencyMs"] for r in ok)),
    )


def write_md(path: str, summary: dict, arms: list):
    lines = []
    lines.append("# LLM 多轮 tool-use Agent A/B 结果（M-14）\n")
    lines.append("- 生成时间：%s" % summary["generatedAt"])
    lines.append("- 端点：`%s`；模型：`%s`；provider=`%s`；runs=%d；mock=%s" % (
        summary["endpoint"], summary["model"], summary["provider"], summary["runs"], summary["mock"]))
    lines.append("- 服务端回显模型：%s" % (", ".join("`%s`" % m for m in summary["servedModels"]) or "（无）"))
    lines.append("- 任务：%d 道（%s）" % (summary["tasks"], summary["tasksFile"]))
    lines.append("")
    if summary["mock"]:
        lines.append("> **注意**：本次为 `--mock` 离线校验（确定性脚本策略，不调用 LLM），仅验证工具执行器、"
                     "多轮循环与打分链路；分数不代表任何模型能力。\n")
    lines.append("## 汇总（均值 ± 标准差）\n")
    lines.append("| 臂 | 有效/总数 | 平均召回 | 召回标准差 | 全对率 | 平均轮数 | 平均工具调用 | 平均工具输出字符 | 平均输入 tokens | 平均输出 tokens | 平均耗时 ms |")
    lines.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|")
    names = {"read": "read（grep/read_file）", "graph": "graph（codegraph 工具）"}
    for a in arms:
        s = summary["armSummary"][a]
        if not s.get("ok"):
            lines.append("| %s | 0/%d | - | - | - | - | - | - | - | - | - |" % (names.get(a, a), s["n"]))
            continue
        lines.append("| %s | %d/%d | %.1f%% | %.1f%% | %.1f%% | %.2f | %.2f | %.0f | %.0f | %.0f | %d |" % (
            names.get(a, a), s["ok"], s["n"], s["meanRecall"] * 100, s["stdRecall"] * 100,
            s["exactRate"] * 100, s["meanTurns"], s["meanToolCalls"], s["meanToolChars"],
            s["meanInputTokens"], s["meanOutputTokens"], s["meanLatencyMs"]))
    lines.append("")
    lines.append("## 逐题结果（run 1）\n")
    lines.append("| 题 | 臂 | 命中/总数 | 召回 | 轮数 | 工具调用 | 工具字符 | 输入 tokens | 错误 |")
    lines.append("|---|---|---:|---:|---:|---:|---:|---:|---|")
    for r in summary["results"]:
        if r["run"] != 1:
            continue
        lines.append("| %s | %s | %d/%d | %.0f%% | %d | %d | %d | %s | %s |" % (
            r["task"], r["arm"], r["score"]["matched"], r["score"]["total"], r["score"]["recall"] * 100,
            r["turns"], r["toolCalls"], r["toolChars"], r["promptTokens"] if r["promptTokens"] is not None else "-",
            (r.get("error") or "").replace("|", "\\|")[:80] or "-"))
    lines.append("")
    lines.append("## 口径与限制\n")
    lines.append("- 两臂使用同一 system 提示、同一问题、同一冻结 ground truth 与评分函数（`run_ab.score`）；唯一变量是可用工具集合。")
    lines.append("- 每臂最多 `--max-turns` 轮；工具输出截断到 `--max-tool-output` 字符；工具调用次数、轮数、token 与耗时逐条记录。")
    lines.append("- ground truth 由图谱生成；graph 臂工具与图谱同源，属于方法学上的对照（衡量 Agent 能否把图谱信息提取出来），不等同于图谱相对真实世界零漏边。")
    lines.append("- 匿名免费端点（Pollinations `openai-fast`）为弱模型且实测不支持 `tools`（不返回 tool_calls），因此无 key 时结果不能代表 GLM-4.7-Flash；配置 `ZHIPUAI_API_KEY` 后重跑即可。")
    with open(path, "w", encoding="utf-8", newline="") as f:
        f.write("\n".join(lines) + "\n")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--tasks", default=os.path.join(HERE, "tasks.json"))
    ap.add_argument("--repo", default="", help="默认取 tasks.json 的 repo")
    ap.add_argument("--db", default="", help="默认取 tasks.json 的 db")
    ap.add_argument("--java", default=os.environ.get("CODEGRAPH_JAVA", "java"))
    ap.add_argument("--jar", default=os.path.join(HERE, "..", "..", "target", "codegraph-mcp.jar"))
    ap.add_argument("--arms", default="read,graph")
    ap.add_argument("--runs", type=int, default=1)
    ap.add_argument("--max-turns", type=int, default=6)
    ap.add_argument("--max-tokens", type=int, default=600)
    ap.add_argument("--max-tool-output", type=int, default=4000)
    ap.add_argument("--delay", type=float, default=0.0, help="每次 LLM 调用后等待秒数（免费接口可设 46）")
    ap.add_argument("--keys", default="", help="逗号分隔的 task id 过滤")
    ap.add_argument("--mock", action="store_true", help="离线校验：确定性脚本策略，不联网")
    ap.add_argument("--out", default="")
    ap.add_argument("--md", default="")
    args = ap.parse_args()

    with open(args.tasks, encoding="utf-8") as f:
        spec = json.load(f)
    repo = args.repo or spec["repo"]
    db = args.db or spec.get("db", "")
    tasks = spec["tasks"]
    if args.keys:
        keep = set(args.keys.split(","))
        tasks = [t for t in tasks if t["id"] in keep]
    arms = [a.strip() for a in args.arms.split(",") if a.strip()]
    for a in arms:
        if a not in ("read", "graph"):
            raise SystemExit("未知臂: %s（可选 read, graph）" % a)

    # 端点解析（resolve_endpoint 在 run_ab 中；mock 不联网）
    if args.mock:
        url, key, model, provider = "", "", "mock", "mock"
    else:
        try:
            from run_ab import resolve_endpoint
            url, key, model, provider = resolve_endpoint()
        except Exception as e:  # noqa
            url, key, model, provider = "", "", "", "custom"
            print("endpoint resolve failed: %s" % e)
        print("endpoint=%s model=%s provider=%s" % (url, model, provider))

    toolbox = ToolBox(repo, db, args.java, os.path.abspath(args.jar), args.max_tool_output)
    results = []
    for run_i in range(1, args.runs + 1):
        args._run = run_i
        for t in tasks:
            for arm in arms:
                r = run_one(t, arm, toolbox, args, url, key, model)
                results.append(r)
                print("[run %d] %-10s %-32s matched=%d/%d turns=%d tools=%d%s" % (
                    run_i, arm, t["id"], r["score"]["matched"], r["score"]["total"], r["turns"], r["toolCalls"],
                    ("  ERR=" + str(r["error"])[:60]) if r.get("error") else ""))
                if args.delay and not args.mock:
                    time.sleep(args.delay)

    out_arms = [a for a in ("read", "graph") if any(r["arm"] == a for r in results)]
    summary = dict(
        generatedAt=datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds"),
        endpoint=url, model=model, provider=provider, mock=bool(args.mock),
        servedModels=sorted({r["servedModel"] for r in results if r.get("servedModel")}),
        runs=args.runs, maxTurns=args.max_turns, tasks=len(tasks),
        tasksFile=os.path.relpath(args.tasks, os.getcwd()).replace("\\", "/"),
        arms=out_arms, armSummary={a: agg([r for r in results if r["arm"] == a]) for a in out_arms},
        results=results)
    if args.out:
        os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
        with open(args.out, "w", encoding="utf-8") as f:
            json.dump(summary, f, ensure_ascii=False, indent=1)
        print("written", args.out)
    if args.md:
        os.makedirs(os.path.dirname(os.path.abspath(args.md)), exist_ok=True)
        write_md(args.md, summary, out_arms)
        print("written", args.md)
    for a in out_arms:
        print(a, summary["armSummary"][a])
    return 0


if __name__ == "__main__":
    sys.exit(main())
