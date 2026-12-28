#!/usr/bin/env python3
"""从已建好的 codegraph 图谱库生成 LLM A/B 任务集（tasks.json）。

每个任务的 ground truth 直接由图谱/CLI 得出：
  callers / callees / inheritance / detail / module / affected-tests。
题目与期望值冻结在 tasks.json 中，run_ab.py 不再依赖数据库（只读 tasks.json 里的上下文生成提示，
A 组需要用 repo 路径做 grep，B 组直接使用 tasks.json 里预先由图谱查询得到的 graph_context 片段）。

用法示例（在 JAVA-MCP 目录下）：
  python benchmarks/llm_ab/prepare_tasks.py \
      --repo ../临时产物/bench-repos/hutool-v5-master \
      --db ../临时产物/scratch/bench-real/hutool-ab.db \
      --java ../临时产物/tools/jdk-21.0.13.1+2/bin/java \
      --classpath "target/classes;target/codegraph-mcp.jar" \
      --out benchmarks/llm_ab/tasks.json
"""
import argparse
import json
import os
import sqlite3
import subprocess
import sys

TASKS = [
    dict(id="callers-caesar", kind="callers",
         symbol="cn.hutool.core.codec.Caesar#encode(String,int)",
         question="在 Hutool 仓库中，直接调用 cn.hutool.core.codec.Caesar#encode(String,int) 的符号有哪些？请列出完整符号 key（或至少 类名#方法名）。"),
    dict(id="callers-urlbuilder-addpath", kind="callers",
         symbol="cn.hutool.core.net.url.UrlBuilder#addPath(CharSequence)",
         question="在 Hutool 仓库中，直接调用 cn.hutool.core.net.url.UrlBuilder#addPath(CharSequence) 的符号有哪些？请列出完整符号 key（或至少 类名#方法名）。"),
    dict(id="callers-dateutil-between", kind="callers",
         symbol="cn.hutool.core.date.DateUtil#between(Date,Date,DateUnit)",
         question="在 Hutool 仓库中，直接调用 cn.hutool.core.date.DateUtil#between(Date,Date,DateUnit) 的符号有哪些？请列出完整符号 key（或至少 类名#方法名）。"),
    dict(id="callees-strjoiner-append", kind="callees",
         symbol="cn.hutool.core.text.StrJoiner#append(CharSequence)",
         question="在 Hutool 仓库中，cn.hutool.core.text.StrJoiner#append(CharSequence) 方法体直接调用了哪些仓库内声明的方法（callee）？请列出符号 key。"),
    dict(id="inheritance-generic-annotation", kind="inheritance",
         symbol="cn.hutool.core.annotation.GenericSynthesizedAggregateAnnotation",
         question="类 cn.hutool.core.annotation.GenericSynthesizedAggregateAnnotation 直接继承/实现了哪些仓库内类型（父类与接口）？请列出完整类名。"),
    dict(id="detail-annotationutil", kind="detail",
         symbol="cn.hutool.core.annotation.AnnotationUtil#getSynthesizedAnnotation(AnnotatedElement,Class)",
         question="方法 cn.hutool.core.annotation.AnnotationUtil#getSynthesizedAnnotation(AnnotatedElement,Class) 定义在哪个文件（相对路径）、起始行、结束行分别是多少？它的圈复杂度（complexity）是多少？"),
    dict(id="module-json-util", kind="module",
         symbol="cn.hutool.json.JSONUtil",
         question="类 cn.hutool.json.JSONUtil 位于哪个 Maven 模块？该模块直接依赖哪些仓库内模块（给出模块目录名）？"),
    dict(id="affected-tests-filetype", kind="affected-tests",
         symbol="cn.hutool.core.io.FileTypeUtil#getType(File)",
         question="在 Hutool 仓库中，静态分析认为修改 cn.hutool.core.io.FileTypeUtil#getType(File) 可能影响哪些测试方法？请列出测试符号 key（类名#方法名）。"),
]


def short_key(k: str) -> str:
    """完整符号 key 的短形式（去掉包名前缀）。"""
    if "#" in k:
        owner, member = k.split("#", 1)
        owner = owner.rsplit(".", 1)[-1]
        return owner + "#" + member
    return k.rsplit(".", 1)[-1]


def resolve_owners(conn, symbol: str) -> list:
    """与 CLI `resolved` 类似的简单目标集合：精确存在 + 接口实现者（affected-tests 用）。"""
    if conn.execute("select 1 from symbols where symbol_key=?", (symbol,)).fetchone():
        return [symbol]
    return []


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--repo", required=True)
    ap.add_argument("--db", required=True)
    ap.add_argument("--java", default="java")
    ap.add_argument("--classpath", required=True)
    ap.add_argument("--out", default=os.path.join(os.path.dirname(__file__), "tasks.json"))
    args = ap.parse_args()

    conn = sqlite3.connect(args.db)
    repo = os.path.abspath(args.repo)
    tasks_out = []

    for t in TASKS:
        sym = t["symbol"]
        kind = t["kind"]
        expected = []
        context_lines = []
        if kind == "callers":
            rows = conn.execute(
                "select distinct src_key, line from edges where dst_key=? and kind='CALLS' and src_key<>dst_key order by src_key",
                (sym,)).fetchall()
            expected = list(dict.fromkeys(r[0] for r in rows))
            context_lines.append(f"callers(直接调用, {len(expected)} 个):")
            for r in rows:
                context_lines.append(f"- {r[0]}  (调用点 line {r[1]})")
        elif kind == "callees":
            rows = conn.execute(
                "select distinct dst_key, kind from edges where src_key=? and kind in ('CALLS','DISPATCHES_TO') order by kind, dst_key",
                (sym,)).fetchall()
            expected = list(dict.fromkeys(r[0] for r in rows))
            context_lines.append(f"callees(直接调用, {len(expected)} 个):")
            for r in rows:
                context_lines.append(f"- {r[0]}  [{r[1]}]")
        elif kind == "inheritance":
            rows = conn.execute(
                "select dst_key, kind from edges where src_key=? and kind in ('EXTENDS','IMPLEMENTS') order by kind, dst_key",
                (sym,)).fetchall()
            expected = list(dict.fromkeys(r[0] for r in rows))
            context_lines.append(f"inheritance(直接继承/实现, {len(expected)} 个):")
            for r in rows:
                context_lines.append(f"- {r[0]}  [{r[1]}]")
        elif kind == "detail":
            row = conn.execute(
                "select file_path, start_line, end_line, complexity, signature from symbols where symbol_key=?",
                (sym,)).fetchone()
            if not row:
                print("missing symbol", sym, file=sys.stderr)
                return 2
            fpath, sline, eline, cx, sig = row
            expected = [os.path.basename(fpath), str(sline), str(eline), str(cx)]
            context_lines += [
                f"symbol: {sym}",
                f"file: {fpath}",
                f"start_line: {sline}",
                f"end_line: {eline}",
                f"complexity(圈复杂度): {cx}",
                f"signature: {sig}",
                "定位字段: 文件相对路径 + 起始/结束行 + complexity",
            ]
        elif kind == "module":
            row = conn.execute("select file_path from symbols where symbol_key=?", (sym,)).fetchone()
            if not row:
                print("missing symbol", sym, file=sys.stderr)
                return 2
            fpath = row[0]
            module_id = fpath.split("/")[0] if "/" in fpath else "."
            deps = [r[0] for r in conn.execute(
                "select to_id from module_deps where from_id=? order by to_id", (module_id,))]
            expected = [module_id] + deps
            mod = conn.execute("select kind, name, path, group_id, version from modules where id=?", (module_id,)).fetchone()
            context_lines.append(f"symbol {sym} file: {fpath}")
            context_lines.append(f"module: {module_id} (kind={mod[0] if mod else '?'}, name={mod[1] if mod else '?'})")
            context_lines.append("module dependencies (仓库内直接依赖):")
            for d in deps:
                context_lines.append(f"- {module_id} -> {d}")
        elif kind == "affected-tests":
            ctx = [args.java, "-cp", args.classpath, "com.codegraph.Main", "affected-tests", sym,
                   "--db", args.db, "--compact"]
            p = subprocess.run(ctx, capture_output=True, timeout=120)
            raw = p.stdout
            text = None
            for enc in ("utf-8", "gbk"):
                try:
                    text = raw.decode(enc)
                    break
                except UnicodeDecodeError:
                    continue
            if not text:
                print("affected-tests failed", file=sys.stderr)
                return 3
            d = json.loads(text[text.find("{"):text.rfind("}") + 1])
            tests = d.get("tests") or []
            expected = [x["key"] for x in tests]
            context_lines.append(f"affected-tests: {len(tests)} test methods (runAllFallback={d.get('runAllFallback')})")
            for x in tests:
                context_lines.append(f"- {x['key']}  (distance={x.get('distance')}, via {x.get('reachedThrough')})")
            context_lines.append(f"caveat: {d.get('caveat')}")
        else:
            raise ValueError(kind)

        graph_context = "\n".join(context_lines)
        if len(graph_context) > 3200:
            graph_context = graph_context[:3200] + "\n...（截断）"
        if kind in ("callers", "callees", "inheritance", "affected-tests"):
            shorts = [short_key(e) for e in expected]
        else:
            shorts = list(expected)
        tasks_out.append(dict(
            id=t["id"], kind=kind, symbol=sym, question=t["question"],
            expected=expected, expected_short=shorts,
            graph_context=graph_context,
        ))

    out = dict(repo=repo, db=os.path.abspath(args.db), generated_from="codegraph graph (db) + CLI affected-tests",
               tasks=tasks_out)
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, indent=1)
    print(f"wrote {args.out}: {len(tasks_out)} tasks; expected counts:",
          {x["id"]: len(x["expected"]) for x in tasks_out})
    return 0


if __name__ == "__main__":
    sys.exit(main())
