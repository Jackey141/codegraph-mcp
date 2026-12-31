package com.codegraph.analysis;

import com.codegraph.graph.Database;
import com.codegraph.util.Json;
import com.codegraph.graph.GraphStore;
import com.codegraph.indexer.ProjectIndexer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1-4 图分析：cycles / dead-code / hotspots / coupling / complexity / overview / report --check。
 */
class AnalysisServiceTest {

    @TempDir
    Path tmp;

    private Path writeRepo() throws IOException {
        Path repo = tmp.resolve("analysis-mini");
        write(repo, "src/demo/Cycle.java", """
                package demo;

                public class Cycle {
                    private final Peer peer = new Peer();
                    public void a() { peer.b(); }
                    void unusedPrivate() { }
                    public void publicUnused() { }
                    public int busy(int x) {
                        int r = 0;
                        if (x > 0 && x < 10) { r += 1; }
                        if (x > 1) { r += 2; }
                        if (x > 2) { r += 3; }
                        if (x > 3) { r += 4; }
                        if (x > 4) { r += 5; }
                        return r;
                    }
                }
                """);
        write(repo, "src/demo/Peer.java", """
                package demo;

                public class Peer {
                    private final Cycle cycle = new Cycle();
                    public void b() { cycle.a(); }
                }
                """);
        write(repo, "src/demo/Util.java", """
                package demo;

                public final class Util {
                    private Util() { }
                    public static int twice(int x) { return x * 2; }
                }
                """);
        write(repo, "src/demo/Entry.java", """
                package demo;

                public class Entry {
                    public void start() { new Cycle().a(); }
                }
                """);
        write(repo, "src/test/java/demo/CycleTest.java", """
                package demo;

                public class CycleTest {
                    public void shouldLoop() {
                        Cycle c = new Cycle();
                        c.a();
                    }
                }
                """);
        return repo;
    }

    @Test
    void cyclesDeadCodeHotspotsCouplingComplexityOverviewAndReport() throws Exception {
        Path repo = writeRepo();
        Path db = tmp.resolve("analysis.db");
        new ProjectIndexer().index(repo, db, false);

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            AnalysisService svc = new AnalysisService(store, db.toString());

            // ---- cycles：Cycle#a ↔ Peer#b 互相调用形成一个环
            Map<String, Object> cyc = svc.cycles("calls", 2, 10);
            Map<?, ?> calls = (Map<?, ?>) cyc.get("calls");
            assertEquals(1, ((Number) calls.get("cycleCount")).intValue(), calls.toString());
            List<?> list = (List<?>) calls.get("cycles");
            @SuppressWarnings("unchecked")
            Map<String, Object> first = (Map<String, Object>) list.get(0);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> members = (List<Map<String, Object>>) first.get("members");
            List<String> memberKeys = members.stream().map(m -> String.valueOf(m.get("key"))).toList();
            assertTrue(memberKeys.contains("demo.Cycle#a()"), memberKeys.toString());
            assertTrue(memberKeys.contains("demo.Peer#b()"), memberKeys.toString());
            assertEquals(2, memberKeys.size(), memberKeys.toString());
            // all 同时含 types 节；Cycle 与 Peer 互为字段类型（REFERENCES_TYPE 双向）形成类型依赖环
            Map<String, Object> all = svc.cycles("all", 2, 10);
            Map<?, ?> typesSec = (Map<?, ?>) all.get("types");
            assertEquals(1, ((Number) typesSec.get("cycleCount")).intValue(), typesSec.toString());
            assertTrue(typesSec.toString().contains("demo.Cycle") && typesSec.toString().contains("demo.Peer"),
                    typesSec.toString());

            // ---- dead-code：private 未用方法进候选；public 默认只计数不展开；工具类私有构造器豁免；测试类豁免
            Map<String, Object> dead = svc.deadCode(50, false);
            List<String> candKeys = candidateKeys(dead);
            assertTrue(candKeys.contains("demo.Cycle#unusedPrivate()"), candKeys.toString());
            assertFalse(candKeys.contains("demo.Cycle#publicUnused()"), candKeys.toString());
            assertFalse(candKeys.contains("demo.Util#<init>()"), "工具类私有构造器不应报死代码: " + candKeys);
            assertFalse(candKeys.contains("demo.CycleTest#shouldLoop()"), candKeys.toString());
            assertFalse(candKeys.contains("demo.Cycle#a()"), candKeys.toString());
            Map<?, ?> deadCounts = (Map<?, ?>) dead.get("dead");
            assertTrue(((Number) deadCounts.get("public")).intValue() >= 1, dead.toString());

            Map<String, Object> deadPub = svc.deadCode(50, true);
            assertTrue(candidateKeys(deadPub).contains("demo.Cycle#publicUnused()"), candidateKeys(deadPub).toString());

            // ---- complexity：busy 有 5 个 if + 1 个 && → 1 + 5 + 1 = 7
            Map<String, Object> cx = svc.complexity(50);
            assertEquals(7, ((Number) cx.get("max")).intValue(), cx.toString());
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> cxItems = (List<Map<String, Object>>) cx.get("items");
            Map<String, Object> busy = cxItems.stream()
                    .filter(m -> m.get("symbol") instanceof Map<?, ?> s && "demo.Cycle#busy(int)".equals(s.get("key")))
                    .findFirst().orElse(null);
            assertNotNull(busy, cxItems.toString());
            assertEquals(7, ((Number) busy.get("complexity")).intValue());

            // ---- hotspots：fanIn × max(1, complexity)
            Map<String, Object> hs = svc.hotspots(10);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) hs.get("items");
            assertFalse(items.isEmpty(), hs.toString());
            Map<String, Object> top = items.get(0);
            double expected = ((Number) top.get("fanIn")).intValue() * Math.max(1, ((Number) top.get("complexity")).intValue());
            assertEquals(expected, ((Number) top.get("score")).doubleValue(), 1e-9, top.toString());

            // ---- coupling：类型级 Ca/Ce/不稳定性
            Map<String, Object> cp = svc.coupling(50);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> cpItems = (List<Map<String, Object>>) cp.get("items");
            Map<String, Object> cycleRow = cpItems.stream().filter(m -> "demo.Cycle".equals(m.get("type")))
                    .findFirst().orElse(null);
            assertNotNull(cycleRow, cpItems.toString());
            double inst = ((Number) cycleRow.get("instability")).doubleValue();
            assertTrue(inst >= 0.0 && inst <= 1.0, cycleRow.toString());
            assertTrue(((Number) cycleRow.get("ca")).intValue() >= 1, cycleRow.toString());

            // ---- overview：各分段齐备
            Map<String, Object> ov = svc.overview(10);
            for (String section : List.of("scale", "coverage", "modules", "packages", "framework", "quality")) {
                assertTrue(ov.containsKey(section), "overview 缺少分段 " + section + ": " + ov.keySet());
            }
            Map<?, ?> scale = (Map<?, ?>) ov.get("scale");
            assertEquals(5, ((Number) scale.get("files")).intValue(), ov.toString());
            assertEquals(1, ((Number) scale.get("testFiles")).intValue(), ov.toString());

            // ---- report：通过/不通过两套阈值；Markdown 含检查表
            Map<String, Object> okReport = svc.report(10, true, 5, 0.1, 100, 20);
            assertEquals(Boolean.TRUE, okReport.get("ok"), okReport.get("checks").toString());
            String md = String.valueOf(okReport.get("markdown"));
            assertTrue(md.contains("# CodeGraph 架构与质量报告"), md);
            assertTrue(md.contains("## 7. 检查"), md);
            assertTrue(md.contains("总体：通过"), md);
            assertFalse(md.contains("✅"), "控制台 GBK 无法输出 emoji，检查表用文字");

            Map<String, Object> badReport = svc.report(10, true, 0, 0.99, 0, 2);
            assertEquals(Boolean.FALSE, badReport.get("ok"), badReport.get("checks").toString());
            assertTrue(String.valueOf(badReport.get("markdown")).contains("总体：未通过"));
            // check=false 时不返回 ok/checks（纯报告模式）
            Map<String, Object> plain = svc.report(10, false, 0, 0.1, 100, 20);
            assertFalse(plain.containsKey("ok"), plain.toString());
            assertFalse(plain.containsKey("checks"), plain.toString());

            // v0.7.0 M-5：类型级依赖图 + 单文件交互 HTML（内嵌数据、无外部请求）
            Map<String, Object> graph = svc.dependencyGraph(20);
            List<?> gnodes = (List<?>) graph.get("nodes");
            List<?> gedges = (List<?>) graph.get("edges");
            assertFalse(gnodes.isEmpty(), graph.toString());
            assertFalse(gedges.isEmpty(), graph.toString());
            assertTrue(gnodes.stream().anyMatch(n -> String.valueOf(((Map<?, ?>) n).get("id")).contains("demo.Cycle")), graph.toString());
            String html = DependencyGraphHtml.render(graph, svc.overview(10), List.of(), true, "2026-12-27T00:00:00+08:00");
            assertTrue(html.contains("<!DOCTYPE html>") && html.contains("CodeGraph 依赖图"), "应输出 HTML 模板");
            assertTrue(html.contains("demo.Cycle"), "HTML 应内嵌图数据");
            assertFalse(html.contains("src=\"http"), "不应引用外部脚本");
            assertFalse(html.contains("<script src"), "不应引用外部脚本");
            // JSON 中的 < 必须转义，防止名字里带 </script> 的类型破坏页面
            Map<String, Object> evilGraph = Json.obj("totalTypes", 1, "nodeCount", 1, "edgeCount", 0, "truncated", false,
                    "nodes", List.of(Json.obj("id", "a<b>", "name", "X<script>x</script>", "pkg", "p", "kind", "CLASS",
                            "file", "f", "line", 1, "complexity", 0, "in", 0, "out", 0)),
                    "edges", List.of());
            String evil = DependencyGraphHtml.render(evilGraph, Map.of(), List.of(), true, "t");
            assertFalse(evil.contains("X<script>"), "内嵌数据应转义 <");
            assertTrue(evil.contains("X\\u003cscript"), "应转义为 \\u003c");
        }
    }

    @Test
    void deadCodeUsesEnclosingTypeVisibilityForPublicMembers() throws Exception {
        // 回归（v0.8.9）：包级私有类里的 public 方法不可被外部包调用，曾按 public 只计数不进入默认候选
        Path repo = tmp.resolve("dead-vis");
        write(repo, "src/demo/Hidden.java", """
                package demo;
                class Hidden {
                    public void unusedPub() { }
                    public void used() { }
                }
                class Helper {
                    void run() { }
                }
                """);
        write(repo, "src/demo/Entry2.java", """
                package demo;
                public class Entry2 {
                    public void go() { new Hidden().used(); new Helper().run(); }
                }
                """);
        Path db = tmp.resolve("dead-vis.db");
        new ProjectIndexer().index(repo, db, false);
        try (Database d = Database.open(db)) {
            AnalysisService svc = new AnalysisService(new GraphStore(d), db.toString());
            Map<String, Object> dead = svc.deadCode(50, false);
            List<String> keys = candidateKeys(dead);
            assertTrue(keys.contains("demo.Hidden#unusedPub()"), "包级私有类的死 public 方法应进入默认候选: " + keys);
            assertFalse(keys.contains("demo.Hidden#used()"), keys.toString());
            assertFalse(keys.contains("demo.Helper#run()"), keys.toString());
        }
    }

    @Test
    void cyclesBlankKindIsRejectedWithNeutralMessage() throws Exception {
        // 回归（v0.8.36）：空白 kind 此前报「--kind 仅支持...，实际为: 」空值文案；非法值文案只写 CLI 的 --kind
        Path repo = writeRepo();
        Path db = tmp.resolve("cycles-kind.db");
        new ProjectIndexer().index(repo, db, false);
        try (Database d = Database.open(db)) {
            AnalysisService svc = new AnalysisService(new GraphStore(d), db.toString());
            IllegalArgumentException blank = assertThrows(IllegalArgumentException.class, () -> svc.cycles("  ", 2, 10));
            assertTrue(blank.getMessage().contains("参数 kind 不能为空"), blank.getMessage());
            IllegalArgumentException bad = assertThrows(IllegalArgumentException.class, () -> svc.cycles("bogus", 2, 10));
            assertTrue(bad.getMessage().contains("参数 kind 仅支持 calls | types | all"), bad.getMessage());
            assertFalse(bad.getMessage().contains("--kind"), bad.getMessage());
            assertEquals("calls", svc.cycles(null, 2, 10).get("kind"), "缺省 kind 应为 calls");
            assertEquals("types", svc.cycles(" TYPES ", 2, 10).get("kind"), "kind 应去空白并小写归一");
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> candidateKeys(Map<String, Object> dead) {
        List<?> cands = (List<?>) dead.get("candidates");
        return cands.stream().map(o -> String.valueOf(((Map<String, Object>) ((Map<String, Object>) o).get("symbol")).get("key")))
                .toList();
    }

    private static void write(Path root, String rel, String content) throws IOException {
        Path f = root.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content, StandardCharsets.UTF_8);
    }
}
