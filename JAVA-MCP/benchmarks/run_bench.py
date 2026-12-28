#!/usr/bin/env python3
"""CodeGraph 基准测试编排脚本（P0-7）。

做三件事（全部通过子进程调用 fat jar，结果可复现）：
  1) 可选 --reindex：对目标仓库执行一次 `index --full`，记录索引耗时与图谱规模；
  2) 调用 `bench --tasks <tasks.json> --runs N`：进程内重复执行固定查询任务，拿 P50/P95/字节数/估算 token；
  3) 汇总环境信息写入 results/<date>-<name>.json 与同名 .md（Markdown 表格，可直接粘进报告）。

用法（在 JAVA-MCP 目录下）：
  python benchmarks/run_bench.py --name shop --repo fixtures/shop \
      --tasks benchmarks/tasks/shop.json --db <db 路径> --reindex --runs 7 \
      --out benchmarks/results/2026-12-26-shop.json

说明：
  - 只依赖 Python 标准库；Java 默认按 Start 脚本同一规则查找便携 JDK（或 CODEGRAPH_JAVA_HOME / --java）。
  - 口径限制：延迟是 service 层调用耗时（不含 JSON-RPC 与 MCP 客户端/模型开销）；token 为“紧凑 JSON UTF-8 字节数 / 3”
    的估算（与项目内 TokenBudget 同口径，不是精确 tokenizer）；每次任务先预热 1 次不计入统计。
"""
from __future__ import annotations

import argparse
import datetime as _dt
import glob
import json
import os
import platform
import shutil
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
APP_DIR = HERE.parent                      # JAVA-MCP
ROOT_DIR = APP_DIR.parent                  # 工作区根
DEFAULT_JAR = APP_DIR / "target" / "codegraph-mcp.jar"
DEFAULT_REPO = APP_DIR / "fixtures" / "shop"


def display(path: Path | str) -> str:
    return str(path).replace("\\", "/")


def decode(data: bytes) -> str:
    """Windows 重定向下 CLI 输出可能是 GBK；优先 UTF-8，失败退回 GBK。"""
    if not data:
        return ""
    try:
        return data.decode("utf-8")
    except UnicodeDecodeError:
        try:
            return data.decode("gbk")
        except UnicodeDecodeError:
            return data.decode("utf-8", errors="replace")


def find_java(explicit: str | None) -> str:
    if explicit:
        return explicit
    env_home = os.environ.get("CODEGRAPH_JAVA_HOME", "").strip()
    if env_home:
        cand = Path(env_home) / "bin" / ("java.exe" if os.name == "nt" else "java")
        if cand.is_file():
            return str(cand)
    patterns = [
        str(ROOT_DIR / "*" / "tools" / "jdk-21.0.13.1+2" / "bin" / "java.exe"),
        str(ROOT_DIR / "*" / "tools" / "jdk-21.0.13.1+2" / "bin" / "java"),
    ]
    for pat in patterns:
        hits = sorted(glob.glob(pat))
        if hits:
            return hits[0]
    which = shutil.which("java")
    if which:
        return which
    raise SystemExit("[bench] 找不到 Java 21+：请用 --java 或设置 CODEGRAPH_JAVA_HOME")


def find_jar(explicit: str | None) -> Path:
    if explicit:
        return Path(explicit).resolve()
    env_jar = os.environ.get("CODEGRAPH_JAR", "").strip()
    if env_jar:
        return Path(env_jar).resolve()
    if not DEFAULT_JAR.is_file():
        raise SystemExit(f"[bench] 找不到 {DEFAULT_JAR}，请先执行 scripts/build.sh package -DskipTests 或 --jar 指定")
    return DEFAULT_JAR


def run_cmd(cmd: list[str], timeout: int = 600) -> tuple[int, bytes, bytes, float]:
    t0 = time.perf_counter()
    p = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=timeout)
    wall_ms = round((time.perf_counter() - t0) * 1000.0, 1)
    return p.returncode, p.stdout, p.stderr, wall_ms


def parse_json_stdout(out: bytes, err: bytes, rc: int, what: str) -> dict:
    text = decode(out).strip()
    if rc != 0:
        raise SystemExit(f"[bench] {what} 失败（退出码 {rc}）:\n{decode(err).strip()}\n{text[:2000]}")
    start = text.find("{")
    if start < 0:
        raise SystemExit(f"[bench] {what} 没有输出 JSON:\n{text[:2000]}")
    try:
        return json.loads(text[start:])
    except json.JSONDecodeError as e:
        raise SystemExit(f"[bench] {what} 输出不是合法 JSON: {e}\n{text[:2000]}")


def java_version(java: str) -> str:
    try:
        rc, out, err, _ = run_cmd([java, "-version"], timeout=30)
        first = (decode(err) or decode(out)).strip().splitlines()
        return first[0].strip() if first else ""
    except Exception as e:  # noqa: BLE001
        return f"unknown ({e})"


def git_info(repo: Path) -> dict:
    info = {"gitCommit": None, "gitDirty": None}
    if not shutil.which("git"):
        return info
    try:
        rc, out, _, _ = run_cmd(["git", "-C", str(repo), "rev-parse", "--short", "HEAD"], timeout=15)
        if rc == 0:
            info["gitCommit"] = decode(out).strip()
            rc2, out2, _, _ = run_cmd(["git", "-C", str(repo), "status", "--porcelain"], timeout=15)
            if rc2 == 0:
                info["gitDirty"] = decode(out2).strip() != ""
    except Exception:  # noqa: BLE001
        pass
    return info


def render_md(result: dict) -> str:
    bench = result["bench"]
    graph = bench.get("graph", {})
    index = result.get("index") or {}
    lines = []
    title = f"### {result['name']}"
    lines.append(title)
    lines.append("")
    lines.append(
        f"- 图谱规模：{graph.get('files')} 文件 / {graph.get('symbols')} 符号 / {graph.get('edges')} 边"
        f"（tier: {graph.get('edgesByTier')}，未解析引用 {graph.get('unresolvedRefs')}）"
    )
    db_kb = bench.get("dbBytes", 0) / 1024.0
    idx_part = ""
    if index:
        idx_part = f"；重建索引（--full）耗时 {index.get('durationMs')} ms（子进程墙钟 {index.get('wallMs')} ms）"
    lines.append(f"- 图谱库：{db_kb:.1f} KB{idx_part}")
    if graph.get("edgesByResolver"):
        lines.append(f"- 解析来源：{graph.get('edgesByResolver')}")
    lines.append(f"- 查询：{bench.get('runs')} 次统计（另有 1 次预热不计入）；环境：{result['environment'].get('os')} / {result['environment'].get('java')}")
    lines.append("")
    lines.append("| 任务 | 工具 | P50 (ms) | P95 (ms) | 最小 (ms) | 最大 (ms) | 输出字节 | 估算 token |")
    lines.append("|---|---|---:|---:|---:|---:|---:|---:|")
    for t in bench.get("tasks", []):
        lines.append(
            f"| {t['name']} | {t['tool']} | {t['p50Ms']} | {t['p95Ms']} | {t['minMs']} | {t['maxMs']} "
            f"| {t['bytes']} | {t['estTokens']} |"
        )
    total = bench.get("total", {})
    lines.append(
        f"| **合计（{total.get('tasks')} 个任务）** | | Σ {total.get('sumP50Ms')} | | | "
        f"| **{total.get('bytes')}** | **{total.get('estTokens')}** |"
    )
    lines.append("")
    lines.append("> 口径：P50/P95 为进程内 service 调用耗时（不含 JSON-RPC、JVM 启动与模型推理）；"
                 "token = 紧凑 JSON 字节数 / 3 的估算，非精确 tokenizer。")
    return "\n".join(lines)


def main() -> int:
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")  # type: ignore[attr-defined]
    except Exception:  # noqa: BLE001
        pass
    ap = argparse.ArgumentParser(description="CodeGraph 基准测试编排（P0-7）")
    ap.add_argument("--name", default=None, help="基准名称（默认取仓库目录名）")
    ap.add_argument("--repo", default=str(DEFAULT_REPO), help="被基准的 Java 仓库（默认 fixtures/shop）")
    ap.add_argument("--tasks", default=None, help="任务集 JSON（默认 benchmarks/tasks/<name>.json）")
    ap.add_argument("--db", default=None, help="图谱库路径（默认 <repo>/.codegraph/graph.db）")
    ap.add_argument("--jar", default=None)
    ap.add_argument("--java", default=None)
    ap.add_argument("--runs", type=int, default=7, help="每个任务的计时次数（默认 7，另有 1 次预热）")
    ap.add_argument("--max-tokens", type=int, default=4000, help="查询输出预算（默认 4000，与 MCP 默认一致）")
    ap.add_argument("--compact", action="store_true", help="所有任务使用 compact 输出")
    ap.add_argument("--reindex", action="store_true", help="先执行 index --full 重建图谱并记录索引耗时")
    ap.add_argument("--resolver", default=None, help="索引解析模式 fast|auto|solver|jdt|scip（默认 auto）")
    ap.add_argument("--scip", default=None, help="SCIP 索引文件（仅 --resolver scip 时传入）")
    ap.add_argument("--classpath", default=None, help="显式 classpath（jar/目录，用 ; 或路径分隔符分隔）")
    ap.add_argument("--out", default=None, help="结果 JSON 路径（默认 benchmarks/results/<date>-<name>.json）")
    ap.add_argument("--md", default=None, help="Markdown 输出路径（默认与 --out 同名 .md）")
    args = ap.parse_args()

    repo = Path(args.repo)
    if not repo.is_absolute():
        cand = (Path.cwd() / repo).resolve()
        repo = cand if cand.is_dir() else (APP_DIR / repo).resolve()
    if not repo.is_dir():
        raise SystemExit(f"[bench] 仓库不存在: {repo}")
    name = args.name or repo.name
    tasks = Path(args.tasks) if args.tasks else HERE / "tasks" / f"{name}.json"
    if not tasks.is_absolute():
        cand = (Path.cwd() / tasks).resolve()
        tasks = cand if cand.is_file() else (APP_DIR / tasks).resolve()
    if not tasks.is_file():
        raise SystemExit(f"[bench] 任务文件不存在: {tasks}")
    db = Path(args.db) if args.db else repo / ".codegraph" / "graph.db"
    if not db.is_absolute():
        db = (Path.cwd() / db).resolve()
    java = find_java(args.java)
    jar = find_jar(args.jar)

    index_info = None
    if args.reindex:
        db.parent.mkdir(parents=True, exist_ok=True)
        idx_cmd = [java, "-jar", str(jar), "index", str(repo), "--db", str(db), "--full"]
        if args.resolver:
            idx_cmd += ["--resolver", args.resolver]
        if args.classpath:
            idx_cmd += ["--classpath", args.classpath]
        if args.scip:
            idx_cmd += ["--scip", args.scip]
        rc, out, err, wall_ms = run_cmd(idx_cmd)
        idx = parse_json_stdout(out, err, rc, "index --full")
        index_info = {
            "rebuilt": True,
            "resolverMode": idx.get("resolverMode"),
            "durationMs": idx.get("durationMs"),
            "wallMs": wall_ms,
            "filesScanned": idx.get("filesScanned"),
            "filesIndexed": idx.get("filesIndexed"),
            "parseFailures": idx.get("parseFailures"),
            "symbols": idx.get("symbols"),
            "edges": idx.get("edges"),
            "unresolvedRefs": idx.get("unresolvedRefs"),
        }
    elif not db.is_file():
        raise SystemExit(f"[bench] 图谱库不存在: {db}（首次请加 --reindex 或先执行 index）")

    bench_cmd = [java, "-jar", str(jar), "bench", "--db", str(db), "--tasks", str(tasks),
                 "--runs", str(args.runs), "--max-tokens", str(args.max_tokens)]
    if args.compact:
        bench_cmd.append("--compact")
    rc, out, err, wall_ms = run_cmd(bench_cmd)
    bench = parse_json_stdout(out, err, rc, "bench")

    now = _dt.datetime.now(_dt.timezone.utc)
    out_path = Path(args.out) if args.out else HERE / "results" / f"{now.strftime('%Y-%m-%d')}-{name}.json"
    md_path = Path(args.md) if args.md else out_path.with_suffix(".md")

    result = {
        "schema": "codegraph-bench/1",
        "generatedAt": now.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "name": name,
        "tool": {"version": bench.get("version"), "jar": display(jar)},
        "environment": {
            "os": platform.platform(),
            "python": sys.version.split()[0],
            "java": java_version(java),
            "cpuCount": os.cpu_count(),
        },
        "repo": {"name": name, "path": display(repo), **git_info(repo)},
        "index": index_info,
        "db": {"path": display(db), "bytes": db.stat().st_size},
        "tasksFile": display(tasks),
        "benchWallMs": wall_ms,
        "bench": bench,
        "notes": [
            "延迟为进程内 service 调用耗时（不含 MCP JSON-RPC、JVM 启动与模型推理）",
            "token 为紧凑 JSON UTF-8 字节数/3 的估算口径，与 TokenBudget 一致，非精确 tokenizer",
            "每个任务先预热 1 次不计入统计，再执行 runs 次；P50/P95 用最近秩法",
            "索引耗时为单独一次 index --full 子进程（含 JVM 启动），JSON 内 durationMs 为索引内部耗时",
        ],
    }

    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    md = render_md(result)
    md_path.write_text(md + "\n", encoding="utf-8")

    print(md)
    print()
    print(f"[bench] 已写入 {display(out_path)} 与 {display(md_path)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
