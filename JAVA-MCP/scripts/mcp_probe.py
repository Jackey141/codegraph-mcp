"""CodeGraph MCP 冒烟探测（v0.5 / 8 工具 + JaCoCo 覆盖率选测）：不依赖 MCP SDK，直接以原始 JSON-RPC（换行分隔）与 fat jar 的 stdio server 对话。

用法:
    python scripts/mcp_probe.py [graph.db 路径]

默认探测 fixtures/shop 的样例图谱：
  initialize → tools/list（8 个工具）→
  explore(auto, limit 2) / explore(brief) / callers(depth 2) / impact(depth 3) /
  affected-tests（risk/reason/via/caveat/evidence）/ affected-tests(coverage=per-test 目录, shadow) /
  change-context(files, compact) / index-status / sync /
  overview / callers(includeImplementations) →
  resources/list → resources/read(codegraph://skill) → 关闭 stdin 确认进程正常退出。
"""
import json
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.dirname(HERE)
ROOT = os.path.dirname(PROJECT)

DEFAULT_TIMEOUT = 30.0


def find_java():
    for name in os.listdir(ROOT):
        cand = os.path.join(ROOT, name, "tools", "jdk-21.0.13.1+2", "bin", "java.exe")
        if os.path.isfile(cand):
            return cand
    return "java"


JAVA = find_java()
JAR = os.path.join(PROJECT, "target", "codegraph-mcp.jar")
DB = sys.argv[1] if len(sys.argv) > 1 else os.path.join(PROJECT, "fixtures", "shop", ".codegraph", "graph.db")
COOLDOWN_PROP = "-Dcodegraph.sync.cooldownMs=0"

p = subprocess.Popen(
    [JAVA, COOLDOWN_PROP, "-jar", JAR, "mcp", "--db", DB],
    stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
    text=True, encoding="utf-8", errors="replace")

_next_id = [0]
failures = []


def send(obj):
    p.stdin.write(json.dumps(obj, ensure_ascii=False) + "\n")
    p.stdin.flush()


def recv():
    line = p.stdout.readline()
    return json.loads(line) if line.strip() else None


def check(cond, message):
    if not cond:
        failures.append(message)
        print("  FAIL:", message)
    return cond


def call_tool(name, arguments, expect_error=False):
    _next_id[0] += 1
    send({"jsonrpc": "2.0", "id": 100 + _next_id[0], "method": "tools/call",
          "params": {"name": name, "arguments": arguments}})
    r = recv()
    if r is None:
        raise RuntimeError("server closed stdout unexpectedly while calling " + name)
    res = r.get("result", {})
    is_error = bool(res.get("isError"))
    text = ""
    content = res.get("content") or []
    if content:
        text = content[0].get("text", "")
    data = {}
    if text:
        try:
            data = json.loads(text)
        except json.JSONDecodeError:
            data = {"_raw": text[:200]}
    if expect_error:
        check(is_error, f"{name}: 期望 isError=true，实际 false")
    else:
        check(not is_error, f"{name}: 意外 isError=true -> {text[:200]}")
    return data, is_error


send({"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {
    "protocolVersion": "2025-06-18", "capabilities": {},
    "clientInfo": {"name": "mcp-probe", "version": "0.2"}}})
r = recv()
server_info = r.get("result", {}).get("serverInfo", {})
instructions = r.get("result", {}).get("instructions", "")
print("initialize ->", server_info, "| protocol:", r.get("result", {}).get("protocolVersion"))
check(server_info.get("version") == "0.8.48", f"server version 应为 0.8.48，实际 {server_info.get('version')}")
check("explore" in instructions and "change-context" in instructions, "instructions 应说明 explore 与 change-context")

send({"jsonrpc": "2.0", "method": "notifications/initialized"})
send({"jsonrpc": "2.0", "id": 2, "method": "tools/list"})
tools_resp = recv()
tool_names = [t["name"] for t in tools_resp["result"]["tools"]]
print("tools ->", tool_names)
for expected in ["explore", "callers", "impact", "affected-tests", "change-context", "index-status", "sync", "overview"]:
    check(expected in tool_names, f"tools/list 缺少 {expected}")
check(len(tool_names) == 8, f"工具数应为 8，实际 {len(tool_names)}")
schema_bytes = len(json.dumps(tools_resp["result"], ensure_ascii=False, separators=(",", ":")).encode("utf-8"))
print("tools/list compact bytes ->", schema_bytes)
check(schema_bytes < 14000, f"tools/list 过大（{schema_bytes} 字节）")

# 1) explore auto context pack
d, _ = call_tool("explore", {"query": "placeOrder", "limit": 3, "mode": "auto"})
print("explore(auto) -> mode:", d.get("mode"),
      "| matches:", len(d.get("matches", [])),
      "| files:", len(d.get("files", [])),
      "| callPaths:", len(d.get("callPaths", [])),
      "| impact:", (d.get("impact") or {}).get("count"),
      "| tests:", len(d.get("tests", [])),
      "| nextSteps:", len(d.get("nextSteps", [])),
      "| budget:", (d.get("budget") or {}).get("truncated"))
check(d.get("mode") == "auto", "explore(auto) 应返回 mode=auto")
check(len(d.get("files", [])) > 0, "explore(auto) 应返回 files 上下文包")
check(len(d.get("callPaths", [])) > 0, "explore(auto) 应返回 callPaths")
check(len(d.get("tests", [])) > 0, "explore(auto) 应返回 tests")
check((d.get("budget") or {}).get("truncated") is False, "explore(auto) limit 3 在 4000 预算内不应被裁剪")

# 2) explore brief（无源码）
d, _ = call_tool("explore", {"query": "placeOrder", "limit": 3, "detail": "brief"})
print("explore(brief) -> has source:", any("source" in m for m in d.get("matches", [])),
      "| budget:", d.get("budget"))
check(not any("source" in m for m in d.get("matches", [])), "explore(brief) 不应带 source")

# 3) explore area
d, _ = call_tool("explore", {"query": "com.acme.shop.service", "mode": "area", "limit": 10})
print("explore(area) -> mode:", d.get("mode"), "| area groups:", len(d.get("area", [])))
check(d.get("mode") == "area" and len(d.get("area", [])) > 0, "explore(area) 应返回按包分组")

# 4) callers
d, _ = call_tool("callers", {"symbol": "OrderService#placeOrder", "depth": 2})
print("callers -> callerCount:", d.get("callerCount"), "| tiers:", sorted({c.get("tier") for c in d.get("callers", [])}))
check(d.get("callerCount") == 3, f"callers 期望 3，实际 {d.get('callerCount')}")

# 5) impact
d, _ = call_tool("impact", {"symbol": "PricingCalculator", "depth": 3})
print("impact -> impactCount:", d.get("impactCount"))
check(d.get("impactCount", 0) >= 8, f"impact 期望 ≥8，实际 {d.get('impactCount')}")

# 6) affected-tests（风险 / via / caveat）
d, _ = call_tool("affected-tests", {"symbol": "PricingCalculator#calculate"})
tests = d.get("tests", [])
print("affected-tests -> testCount:", d.get("testCount"),
      "| risk:", [(t.get("testMethod"), t.get("risk")) for t in tests],
      "| has via:", all(bool(t.get("via")) for t in tests),
      "| caveat:", "静态" in (d.get("caveat") or ""))
check(d.get("testCount") == 2, f"affected-tests 期望 2，实际 {d.get('testCount')}")
check(all(t.get("risk") and t.get("reason") and t.get("via") for t in tests), "每条测试应带 risk/reason/via")
check(bool(d.get("caveat")), "顶层应有 caveat")
check(d.get("runAllFallback") is True, "无覆盖率时 runAllFallback 应为 true")
check((d.get("confidence") or {}).get("level") == "low", "无覆盖率时 confidence.level 应为 low")
check(all(t.get("reason") == "static" for t in tests), "无覆盖率时每条 reason 应为 static")

# 6.5) affected-tests + JaCoCo per-test 覆盖率（P2）：reason=both、可关闭 runAllFallback、shadow 对照
cov_dir = os.path.join(PROJECT, "src", "test", "resources", "jacoco", "per-test")
d, _ = call_tool("affected-tests", {"symbol": "PricingCalculator#calculate", "coverage": cov_dir, "shadow": True})
print("affected-tests(coverage) -> reasons:", [(t.get("testMethod"), t.get("reason")) for t in d.get("tests", [])],
      "| confidence:", (d.get("confidence") or {}).get("level"),
      "| runAllFallback:", d.get("runAllFallback"),
      "| perTest:", (d.get("coverage") or {}).get("perTestAttribution"),
      "| shadow all:", (d.get("shadow") or {}).get("allCount"),
      "| notSuggested:", (d.get("shadow") or {}).get("notSuggestedCount"))
check(d.get("testCount") == 2, f"覆盖率选测期望 2，实际 {d.get('testCount')}")
check(all(t.get("reason") == "both" for t in d.get("tests", [])), "per-test 覆盖率下两条测试都应为 both")
check(d.get("runAllFallback") is False, "per-test 证据完整时 runAllFallback 应为 false")
check((d.get("confidence") or {}).get("level") == "high", "per-test 证据完整时 confidence 应为 high")
check((d.get("coverage") or {}).get("perTestAttribution") is True, "coverage.perTestAttribution 应为 true")
check((d.get("shadow") or {}).get("allCount") == 3 and (d.get("shadow") or {}).get("notSuggestedCount") == 1,
      "shadow 应为 3 个测试、1 个未建议")
_, is_err = call_tool("affected-tests", {"symbol": "PricingCalculator#calculate", "coverage": "no-such-jacoco.xml"},
                      expect_error=True)
check(is_err, "不存在的覆盖率路径应返回 isError=true")

# 7) change-context（files 模式）
d, _ = call_tool("change-context", {
    "files": ["src/main/java/com/acme/shop/service/PricingCalculator.java"], "compact": True})
print("change-context -> mode:", d.get("mode"),
      "| changedSymbols:", [s.get("name") for s in d.get("changedSymbols", [])],
      "| risk:", (d.get("riskSummary") or {}).get("level"),
      "| minimalReadSet:", len(d.get("minimalReadSet", [])))
check(d.get("mode") == "files", "change-context 应返回 mode=files")
check(len(d.get("changedSymbols", [])) >= 1, "change-context 应定位到变更符号")
check((d.get("riskSummary") or {}).get("level") in ("LOW", "MEDIUM", "HIGH"), "riskSummary.level 合法")
check(len(d.get("minimalReadSet", [])) >= 1, "应有 minimalReadSet")

# 8) index-status（健康度）
d, _ = call_tool("index-status", {})
print("index-status -> stale:", d.get("stale"), "| journalMode:", d.get("journalMode"),
      "| indexLockHeld:", d.get("indexLockHeld"), "| files:", d.get("files"))
check(d.get("journalMode") == "wal", f"journalMode 应为 wal，实际 {d.get('journalMode')}")
check(d.get("indexLockHeld") is False, "无索引进程时 indexLockHeld 应为 false")
check(d.get("stale") is False, "刚重建的 fixtures/shop 图谱应 stale=false")

# 9) sync（强制同步，无改动时 synced=false / up-to-date）
d, _ = call_tool("sync", {"force": True})
print("sync -> synced:", d.get("synced"), "| reason:", d.get("reason"), "| stale:", d.get("stale"))
check(d.get("stale") is False, "sync 后应仍为一致（stale=false）")

# 10) callers 预算截断
d, _ = call_tool("callers", {"symbol": "OrderRepository#save", "depth": 2, "maxTokens": 500})
print("callers(budget 500) -> truncated:", (d.get("budget") or {}).get("truncated"),
      "returned", d.get("returnedCount"), "of", d.get("callerCount"),
      "| estimatedTokens:", (d.get("budget") or {}).get("estimatedTokens"))
check((d.get("budget") or {}).get("truncated") is True, "预算 500 时 callers 应被裁剪")
check((d.get("budget") or {}).get("next") is not None, "裁剪时应返回 budget.next")

# 11) 参数校验（缺 query → isError）
_, is_err = call_tool("explore", {}, expect_error=True)
check(is_err, "explore 缺 query 应返回 isError=true")

# 11.5) callers(includeImplementations)：实现类方法默认沿接口分发找回调用方，关闭后为空
d, _ = call_tool("callers", {"symbol": "InMemoryOrderRepository#save", "compact": True})
print("callers(impl, default) -> includeImplementations:", d.get("includeImplementations"),
      "| callers:", [c.get("symbol", {}).get("key") for c in d.get("callers", [])])
check(d.get("includeImplementations") is True, "callers 默认 includeImplementations 应为 true")
check(any("OrderService#placeOrder" in (c.get("symbol", {}).get("key") or "") for c in d.get("callers", [])),
      "默认应沿 DISPATCHES_TO 找到 OrderService#placeOrder")
d2, _ = call_tool("callers", {"symbol": "InMemoryOrderRepository#save", "compact": True, "includeImplementations": False})
check(d2.get("callerCount") == 0, f"includeImplementations=false 时不应有调用方，实际 {d2.get('callerCount')}")
d3, _ = call_tool("impact", {"symbol": "OrderRepository#save", "compact": True})
check(d3.get("includeImplementations") is True and d3.get("impactCount", 0) >= 1, "impact 默认含分发扩展")

# 11.6) overview（P1-4 仓库全景）
d, _ = call_tool("overview", {"limit": 5})
print("overview -> symbols:", (d.get("scale") or {}).get("symbols"),
      "| exactRatio:", (d.get("coverage") or {}).get("exactRatio"),
      "| packages:", len(d.get("packages", [])),
      "| framework counts:", (d.get("framework") or {}).get("counts"),
      "| quality:", d.get("quality"))
check((d.get("scale") or {}).get("edges") == 53, f"overview edges 期望 53，实际 {(d.get('scale') or {}).get('edges')}")
check((d.get("coverage") or {}).get("exactRatio") == 1.0, "overview exactRatio 应为 1.0")
check("quality" in d and "framework" in d, "overview 应含 framework 与 quality 分段")

# 12) 资源
send({"jsonrpc": "2.0", "id": 30, "method": "resources/list"})
res = recv()
print("resources ->", [x["uri"] for x in res["result"]["resources"]])
send({"jsonrpc": "2.0", "id": 31, "method": "resources/read", "params": {"uri": "codegraph://skill"}})
skill = recv()["result"]["contents"][0]["text"]
print("skill bytes ->", len(skill.encode("utf-8")),
      "| covers 8 tools:", all(n in skill for n in ["explore", "callers", "impact", "affected-tests",
                                                     "change-context", "index-status", "sync", "overview"]),
      "| covers v0.6 (fts/docs/memory):", all(k in skill for k in ["fts", "docs", "memory"]),
      "| covers mode:", "mode" in skill)
check(all(n in skill for n in ["change-context", "index-status", "sync", "overview"]), "skill 资源应覆盖全部 8 个工具")
check(all(k in skill for k in ["fts", "docs", "memory"]), "skill 资源应覆盖 v0.6 的 fts/docs/memory 说明")

p.stdin.close()
try:
    p.wait(timeout=8)
    print("server exit code:", p.returncode)
    check(p.returncode == 0, f"stdin EOF 后退出码应为 0，实际 {p.returncode}")
except subprocess.TimeoutExpired:
    p.kill()
    failures.append("server did NOT exit after stdin EOF")
    print("server did NOT exit after stdin EOF")
err = [line for line in p.stderr.read().splitlines() if line.strip()]
print("stderr tail:", err[-1:] if err else "(empty)")

if failures:
    print("\nPROBE FAILED:", len(failures), "项")
    for f in failures:
        print(" -", f)
    sys.exit(1)
print("\nPROBE OK（8 工具 + 技能资源 + 预算裁剪 + 参数校验 + 分发边/全景 + 覆盖率选测/shadow）")
