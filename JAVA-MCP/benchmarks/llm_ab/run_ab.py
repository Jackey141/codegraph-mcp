#!/usr/bin/env python3
"""LLM A/B 量化实验 runner（单文件、零第三方依赖）。

A 组（baseline）：问题 + 仓库内按关键词 grep 得到的片段（有相同字符预算）。
B 组（codegraph）：问题 + codegraph 图谱上下文（tasks.json 的 graph_context：callers/callees/继承/详情/模块/影响测试）。

两组的 system 提示、问题文本、输出上限完全一致；仅上下文来源不同。
默认走 OpenAI 兼容接口：
  - 若设置了 ZHIPUAI_API_KEY：使用智谱开放平台（LLM_MODEL 默认 glm-4.7-flash）
  - 否则：使用匿名 keyless 的 Pollinations 接口（LLM_MODEL 默认 openai-fast）
也可显式设置 LLM_BASE_URL / LLM_API_KEY / LLM_MODEL 指向任意 OpenAI 兼容服务。

用法：
  python run_ab.py --tasks tasks.json --runs 1 --out results/run.json [--md results/run.md]
"""
import argparse
import json
import os
import re
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone

SYSTEM = ("你是一个代码理解助手。请严格只依据用户提供的上下文回答问题；"
          "上下文不足以确定时，回答「无法确定」。回答简洁、直接，不要编造。")
MAX_CTX = 3200


def normalize(s: str) -> str:
    return re.sub(r"[\s`'\"，。；、,.;:：()（）\[\]{}]", "", (s or "").lower())


def _symbol_parts(sym: str):
    if "#" in sym:
        owner, member = sym.split("#", 1)
        name = member.split("(", 1)[0]
        cls = owner.rsplit(".", 1)[-1]
    else:
        name = sym.rsplit(".", 1)[-1]
        cls = name
    return cls, name


def build_naive_context(repo: str, task: dict, budget: int = MAX_CTX, smart: bool = False) -> str:
    """A 组上下文：仓库内按方法名 grep 出的命中行（file:line: 内容），拿满预算即止。

    smart=True（C 组）：文件名包含 owner 简单名的文件（类自身与同名测试）优先，
    且按文件轮转取样（每轮每文件最多 2 行），避免单个定义文件把 3200 字符预算占满；
    仍是单次静态片段，不做多轮检索/读取整文件。
    """
    cls, name = _symbol_parts(task["symbol"])
    pat = re.compile(r"\b" + re.escape(name) + r"\b")
    if not smart:
        lines, used, hits = [], 0, 0
        for dp, dns, fns in os.walk(repo):
            dns[:] = sorted(d for d in dns if d not in (".git", "target", "build", "node_modules"))
            for fn in sorted(fns):
                if not fn.endswith(".java"):
                    continue
                p = os.path.join(dp, fn)
                rel = os.path.relpath(p, repo).replace("\\", "/")
                try:
                    with open(p, "r", encoding="utf-8", errors="replace") as f:
                        for i, line in enumerate(f, 1):
                            if pat.search(line):
                                hits += 1
                                entry = f"{rel}:{i}: {line.strip()[:160]}"
                                if used + len(entry) + 1 > budget:
                                    break
                                lines.append(entry)
                                used += len(entry) + 1
                except OSError:
                    continue
                if used >= budget:
                    break
            if used >= budget:
                break
        if not lines:
            return f"（关键词 {name} 在仓库中没有命中）"
        return f"关键词={name}（按路径排序）；命中 {hits} 行，以下为前 {len(lines)} 行：\n" + "\n".join(lines)

    # smart: collect per-file hit lists, primary files (name contains cls) first, round-robin
    per_file, hits = [], 0
    for dp, dns, fns in os.walk(repo):
        dns[:] = sorted(d for d in dns if d not in (".git", "target", "build", "node_modules"))
        for fn in sorted(fns):
            if not fn.endswith(".java"):
                continue
            p = os.path.join(dp, fn)
            rel = os.path.relpath(p, repo).replace("\\", "/")
            fh = []
            try:
                with open(p, "r", encoding="utf-8", errors="replace") as f:
                    for i, line in enumerate(f, 1):
                        if pat.search(line):
                            fh.append(f"{rel}:{i}: {line.strip()[:160]}")
            except OSError:
                continue
            if fh:
                hits += len(fh)
                per_file.append((fn.lower(), fh))
    primary = [(fn, fh) for fn, fh in per_file if cls.lower() in fn]
    others = [(fn, fh) for fn, fh in per_file if cls.lower() not in fn]
    order = primary + others
    lines, used, idx = [], 0, [0] * len(order)
    while True:
        progressed = False
        for k, (_, fh) in enumerate(order):
            took = 0
            while idx[k] < len(fh) and took < 2:
                entry = fh[idx[k]]
                idx[k] += 1
                progressed = True
                took += 1
                if used + len(entry) + 1 > budget:
                    idx[k] = len(fh)
                    break
                lines.append(entry)
                used += len(entry) + 1
            if used >= budget:
                break
        if not progressed or used >= budget:
            break
    if not lines:
        return f"（关键词 {name} 在仓库中没有命中）"
    return f"关键词={name}（文件名含 {cls} 的文件优先，按文件轮转取样）；命中 {hits} 行，以下为 {len(lines)} 行：\n" + "\n".join(lines)


def resolve_endpoint():
    zhipu = os.environ.get("ZHIPUAI_API_KEY")
    if zhipu:
        base = os.environ.get("LLM_BASE_URL", "https://open.bigmodel.cn/api/paas/v4")
        model = os.environ.get("LLM_MODEL", "glm-4.7-flash")
        return base.rstrip("/") + "/chat/completions", zhipu, model, "zhipu"
    if os.environ.get("LLM_BASE_URL"):
        base = os.environ["LLM_BASE_URL"]
        url = base if base.rstrip("/").endswith("/chat/completions") else base.rstrip("/") + "/chat/completions"
        return url, os.environ.get("LLM_API_KEY", ""), os.environ.get("LLM_MODEL", "gpt-4o-mini"), "custom"
    model = os.environ.get("LLM_MODEL", "openai-fast")
    return "https://text.pollinations.ai/openai", "", model, "pollinations-keyless"


def chat(url: str, key: str, model: str, system: str, user: str, max_tokens: int = 500):
    body = {
        "model": model,
        "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}],
        "temperature": 0,
        "max_tokens": max_tokens,
    }
    data = json.dumps(body, ensure_ascii=False).encode("utf-8")
    headers = {"Content-Type": "application/json"}
    if key:
        headers["Authorization"] = "Bearer " + key
    req = urllib.request.Request(url, data=data, headers=headers, method="POST")
    last = None
    for attempt in range(5):
        try:
            t0 = time.time()
            with urllib.request.urlopen(req, timeout=120) as resp:
                payload = json.loads(resp.read().decode("utf-8", errors="replace"))
            dt = time.time() - t0
            msg = (payload.get("choices") or [{}])[0].get("message", {}) or {}
            content = msg.get("content") or msg.get("reasoning_content") or ""
            usage = payload.get("usage") or {}
            return dict(answer=str(content).strip(), latencyMs=int(dt * 1000),
                        promptTokens=usage.get("prompt_tokens"), completionTokens=usage.get("completion_tokens"),
                        totalTokens=usage.get("total_tokens"), servedModel=payload.get("model"), error=None)
        except urllib.error.HTTPError as e:  # 402/429 等限流：退避重试
            last = e
            wait = 50 if e.code == 402 else (8 if e.code == 429 else 4)
            time.sleep(wait + attempt * 5)
        except Exception as e:  # noqa
            last = e
            time.sleep(2 + attempt * 3)
    return dict(answer="", latencyMs=0, promptTokens=None, completionTokens=None, totalTokens=None,
                servedModel=None, error=str(last))


def score(task: dict, answer: str):
    na = normalize(answer)
    expected = task.get("expected") or []
    shorts = task.get("expected_short") or []
    matched = 0
    missing = []
    for full, short in zip(expected, shorts):
        if normalize(full) in na or normalize(short) in na:
            matched += 1
        else:
            missing.append(full)
    total = len(expected) or 1
    return dict(matched=matched, total=len(expected), recall=round(matched / total, 4),
                exact=(matched == len(expected)), missing=missing)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--tasks", default=os.path.join(os.path.dirname(__file__), "tasks.json"))
    ap.add_argument("--out", default="")
    ap.add_argument("--md", default="")
    ap.add_argument("--runs", type=int, default=1)
    ap.add_argument("--delay", type=float, default=1.0, help="每次调用后等待秒数（免费接口限流时可设 46）")
    ap.add_argument("--arms", default="A,B")
    ap.add_argument("--keys", default="", help="逗号分隔的 task id 过滤（默认全部）")
    ap.add_argument("--resume", default="", help="从已有结果 JSON 续跑：跳过已成功的 (run, task, arm) 单元格")
    args = ap.parse_args()

    with open(args.tasks, encoding="utf-8") as f:
        spec = json.load(f)
    repo = spec["repo"]
    tasks = spec["tasks"]
    if args.keys:
        keep = set(args.keys.split(","))
        tasks = [t for t in tasks if t["id"] in keep]
    arms = [x.strip() for x in args.arms.split(",") if x.strip()]
    url, key, model, mode = resolve_endpoint()
    print(f"endpoint={url} model={model} mode={mode} tasks={len(tasks)} arms={arms} runs={args.runs}")

    results = []
    if args.resume and os.path.exists(args.resume):
        with open(args.resume, encoding="utf-8") as f:
            prev = json.load(f)
        results = prev.get("results", [])
    done = {(r["run"], r["task"], r["arm"]) for r in results if not r.get("error")}
    naive_cache = {}
    for run_i in range(1, args.runs + 1):
        for t in tasks:
            for arm in arms:
                if (run_i, t["id"], arm) in done:
                    continue
                if arm in ("A", "C"):
                    if (t["id"], arm) not in naive_cache:
                        naive_cache[(t["id"], arm)] = build_naive_context(repo, t, smart=(arm == "C"))
                    ctx = naive_cache[(t["id"], arm)]
                else:
                    ctx = t["graph_context"]
                label = "关键词检索结果（仓库内 grep 命中行，按方法名）" if arm == "A" else (
                    "关键词检索结果（仓库内 grep 命中行，文件名含类名的文件优先）" if arm == "C" else "codegraph 图谱上下文")
                user = f"问题：{t['question']}\n\n上下文（{label}，共 {len(ctx)} 字符）：\n{ctx}\n\n请直接回答。"
                r = chat(url, key, model, SYSTEM, user)
                sc = score(t, r["answer"]) if not r["error"] else dict(matched=0, total=len(t["expected"]),
                                                                      recall=0.0, exact=False, missing=t["expected"])
                rec = dict(run=run_i, task=t["id"], kind=t["kind"], arm=arm, contextChars=len(ctx),
                           promptChars=len(user), **r, score=sc)
                results.append(rec)
                print(f"run{run_i} {t['id']:28s} {arm} recall={sc['recall']:.2f} "
                      f"lat={r['latencyMs']}ms pt={r['promptTokens']} ct={r['completionTokens']} err={r['error']}")
                time.sleep(args.delay)

    def agg(arm):
        rs = [x for x in results if x["arm"] == arm]
        ok = [x for x in rs if not x["error"]]
        n = len(ok) or 1
        return dict(calls=len(rs), ok=len(ok),
                    meanRecall=round(sum(x["score"]["recall"] for x in ok) / n, 4),
                    exactRate=round(sum(1 for x in ok if x["score"]["exact"]) / n, 4),
                    avgContextChars=int(sum(x["contextChars"] for x in ok) / n) if ok else 0,
                    avgPromptTokens=round(sum((x["promptTokens"] or 0) for x in ok) / n, 1) if ok else 0,
                    avgLatencyMs=int(sum(x["latencyMs"] for x in ok) / n) if ok else 0)

    out_arms = [a for a in ("A", "C", "B") if any(x["arm"] == a for x in results)]
    summary = dict(generatedAt=datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds"),
                   endpoint=url, model=model, servedModels=sorted({x["servedModel"] for x in results if x["servedModel"]}),
                   mode=mode, runs=args.runs, arms=out_arms, tasks=len(tasks),
                   armSummary={a: agg(a) for a in out_arms}, results=results)
    if args.out:
        os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
        with open(args.out, "w", encoding="utf-8") as f:
            json.dump(summary, f, ensure_ascii=False, indent=1)
    print(json.dumps(summary["armSummary"], ensure_ascii=False, indent=1))
    if args.md:
        lines = ["# LLM A/B 量化实验结果", "",
                 f"- 生成时间：{summary['generatedAt']}",
                 f"- 接口：{url}；请求模型：{model}；服务端回显模型：{summary['servedModels']}",
                 f"- 每组每题重复次数：{args.runs}；题数：{len(tasks)}",
                 "", "## 汇总", "", "| 组 | 调用数 | 平均召回 | 全对率 | 平均上下文字符 | 平均 prompt tokens | 平均耗时 ms |",
                 "|---|---:|---:|---:|---:|---:|---:|"]
        for a in out_arms:
            s = summary["armSummary"][a]
            name = {"A": "A 朴素 grep 上下文（按方法名）", "C": "C 类名限定 grep 上下文（同名文件优先）",
                    "B": "B codegraph 图谱上下文"}.get(a, a)
            lines.append(f"| {name} | {s['calls']} | {s['meanRecall']} | {s['exactRate']} | {s['avgContextChars']} | "
                         f"{s['avgPromptTokens']} | {s['avgLatencyMs']} |")
        lines += ["", "## 分题结果（run 1）", "", "| 题 | 组 | 召回 | 耗时 ms | 答案摘要 |", "|---|---|---:|---:|---|"]
        for x in sorted([r for r in results if r["run"] == 1], key=lambda r: (r["task"], "ACB".index(r["arm"]) if r["arm"] in "ACB" else 9)):
            ans = (x["answer"] or x.get("error") or "").replace("\n", " ").replace("|", "\\|")[:160]
            lines.append(f"| {x['task']} | {x['arm']} | {x['score']['matched']}/{x['score']['total']} | {x['latencyMs']} | {ans} |")
        os.makedirs(os.path.dirname(os.path.abspath(args.md)), exist_ok=True)
        with open(args.md, "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
