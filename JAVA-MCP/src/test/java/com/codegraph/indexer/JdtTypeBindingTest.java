package com.codegraph.indexer;

import com.codegraph.graph.Database;
import com.codegraph.graph.GraphStore;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.EdgeTier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v0.7.1（M-10）：JDT 类型绑定接管类型声明的父类/父接口 —— 仓库内继承边（EXACT / resolver=jdt）
 * 与仓库外父类型升级为全限定名（external_types）。
 */
class JdtTypeBindingTest {

    @TempDir
    Path tmp;

    private Path writeRepo() throws Exception {
        Path repo = tmp.resolve("jdt-types");
        write(repo, "src/demo/Base.java", "package demo;\npublic class Base {\n    public void base() { }\n}\n");
        write(repo, "src/demo/Itf.java", "package demo;\npublic interface Itf {\n    void run();\n}\n");
        write(repo, "src/demo/Child.java", """
                package demo;
                import java.io.Serializable;
                public class Child extends Base implements Itf, Serializable {
                    public void run() { }
                }
                """);
        write(repo, "src/demo/SubItf.java", "package demo;\npublic interface SubItf extends Itf {\n}\n");
        write(repo, "src/demo/Rec.java", "package demo;\npublic record Rec(int x) implements Itf {\n    public void run() { }\n}\n");
        return repo;
    }

    @Test
    void jdtHandlesGbkEncodedSourceInLazyAndBatchPaths() throws Exception {
        // 回归（v0.8.33）：JDT 此前固定按 UTF-8 读取源码，单文件懒解析对 GBK 源码抛 MalformedInputException
        // 导致事实全空，批量 createASTs 也把 GBK 当 UTF-8 解码；现与 Text.read 统一按 UTF-8→GBK 回退
        Path repo = tmp.resolve("jdt-gbk");
        Path file = repo.resolve("src/demo/Gbk.java");
        Files.createDirectories(file.getParent());
        String src = "package demo;\n/** 中文注释：GBK 编码 */\npublic class Gbk extends Base {\n"
                + "    private String s = \"中文字符串\";\n}\n";
        Files.write(file, src.getBytes(java.nio.charset.Charset.forName("GBK")));

        JdtResolver lazy = JdtResolver.create(repo, List.of(repo.resolve("src")), List.of());
        List<JdtResolver.TypeFact> lazyFacts = lazy.typeFacts("src/demo/Gbk.java");
        assertEquals(1, lazyFacts.size(), "GBK 源码单文件懒解析应得到 extends Base 事实: " + lazyFacts);
        assertEquals("demo.Gbk", lazyFacts.get(0).ownerFqn(), lazyFacts.toString());
        assertTrue(lazyFacts.get(0).parents().stream().anyMatch(p -> "demo.Base".equals(p.fqn())), lazyFacts.toString());

        JdtResolver batch = JdtResolver.create(repo, List.of(repo.resolve("src")), List.of());
        batch.prepare(List.of("src/demo/Gbk.java"));
        List<JdtResolver.TypeFact> batchFacts = batch.typeFacts("src/demo/Gbk.java");
        assertEquals(1, batchFacts.size(), "GBK 源码批量解析应得到 extends Base 事实: " + batchFacts);
        assertTrue(batchFacts.get(0).parents().stream().anyMatch(p -> "demo.Base".equals(p.fqn())), batchFacts.toString());
    }

    private static void write(Path root, String rel, String content) throws Exception {
        Path f = root.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content, StandardCharsets.UTF_8);
    }

    private static String find(List<Edge> edges, EdgeKind kind, String src, String dst) {
        return edges.stream()
                .filter(e -> e.kind() == kind && e.srcKey().equals(src) && e.dstKey().equals(dst))
                .map(e -> e.tier() + "/" + e.resolver())
                .findFirst().orElse(null);
    }

    @Test
    void jdtResolvesInheritanceEdgesAndExternalParentsAsFqn() throws Exception {
        Path repo = writeRepo();
        Path db = tmp.resolve("graph.db");
        var r = new ProjectIndexer().index(repo, db, true, ResolverMode.JDT, List.of(), null);
        assertEquals("jdt", r.resolverMode(), r.toString());
        assertTrue(((Number) r.preciseInfo().get("typeFacts")).intValue() == 0
                || ((Number) r.preciseInfo().get("typeFacts")).intValue() >= 4, r.preciseInfo().toString());

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            List<Edge> extendsEdges = store.edgesByKind(EdgeKind.EXTENDS);
            List<Edge> implEdges = store.edgesByKind(EdgeKind.IMPLEMENTS);

            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(extendsEdges, EdgeKind.EXTENDS, "demo.Child", "demo.Base"), extendsEdges.toString());
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(extendsEdges, EdgeKind.EXTENDS, "demo.SubItf", "demo.Itf"), extendsEdges.toString());
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(implEdges, EdgeKind.IMPLEMENTS, "demo.Child", "demo.Itf"), implEdges.toString());
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(implEdges, EdgeKind.IMPLEMENTS, "demo.Rec", "demo.Itf"), implEdges.toString());

            // 继承边不指向仓库外类型（Serializable 不是图谱符号）
            assertTrue(extendsEdges.stream().allMatch(e -> !e.dstKey().contains("Serializable")), extendsEdges.toString());
            assertTrue(implEdges.stream().allMatch(e -> !e.dstKey().contains("Serializable")), implEdges.toString());
            // 外部父类型以 FQN 记入 external_types；仓库内父类型不应出现在 external_types
            @SuppressWarnings("unchecked")
            Map<String, Object> ext = (Map<String, Object>) store.externalTypeSummary(20);
            String byParent = String.valueOf(ext.get("byParent"));
            assertTrue(byParent.contains("java.io.Serializable"), "外部父类型应为 FQN: " + byParent);
            assertFalse(byParent.contains("demo.Base"), "仓库内父类不应记为 external: " + byParent);
            assertFalse(byParent.contains("demo.Itf"), "仓库内接口不应记为 external: " + byParent);

            // 增量重建保持幂等（不产生重复边/重复 external 行）
            int edgesBefore = store.stats().edges();
            int extBefore = ((Number) ext.get("count")).intValue();
            new ProjectIndexer().index(repo, db, false, ResolverMode.JDT, List.of(), null);
            assertEquals(edgesBefore, store.stats().edges(), "增量索引后边数应保持不变");
            @SuppressWarnings("unchecked")
            Map<String, Object> ext2 = (Map<String, Object>) store.externalTypeSummary(20);
            assertEquals(extBefore, ((Number) ext2.get("count")).intValue(), "增量索引后外部父类型数应保持不变");
        }
    }

    @Test
    void autoAndJdtEdgeSetsRemainConsistentOnFixture() throws Exception {
        Path fixture = Path.of("fixtures", "shop").toAbsolutePath().normalize();
        Path autoDb = tmp.resolve("auto.db");
        Path jdtDb = tmp.resolve("jdt.db");
        var auto = new ProjectIndexer().index(fixture, autoDb, true);
        var jdt = new ProjectIndexer().index(fixture, jdtDb, true, ResolverMode.JDT, List.of(), null);
        assertEquals(53, auto.edges(), auto.toString());
        assertEquals(53, jdt.edges(), jdt.toString());
        assertEquals(auto.unresolvedRefs(), jdt.unresolvedRefs(), "auto 与 jdt 的未解析数应一致");
    }

    @Test
    void jdtTakeoverCoversTypeRefsAndDispatchWithoutSolver() throws Exception {
        // v0.8.0：无 Lombok 仓库中 --resolver jdt 不再初始化 Symbol Solver，
        // 继承/调用/类型引用（REFERENCES_TYPE）/覆写分发（DISPATCHES_TO）全部由 JDT 绑定事实给出
        Path repo = tmp.resolve("jdt-takeover");
        write(repo, "src/demo/Helper.java", "package demo;\npublic class Helper {\n    public void help() { }\n}\n");
        write(repo, "src/demo/Runner.java", "package demo;\npublic interface Runner {\n    void run();\n}\n");
        write(repo, "src/demo/Worker.java", """
                package demo;
                public class Worker implements Runner {
                    private Helper helper;
                    public void run() { Helper h = new Helper(); h.help(); }
                }
                """);
        write(repo, "src/demo/App.java", """
                package demo;
                public class App {
                    public void go() {
                        Runner r = new Worker();
                        r.run();
                    }
                }
                """);
        Path db = tmp.resolve("takeover.db");
        var r = new ProjectIndexer().index(repo, db, true, ResolverMode.JDT, List.of(), null);
        assertEquals("jdt", r.resolverMode(), r.toString());
        assertEquals("skipped", r.preciseInfo().get("solver"), "无 Lombok 的 JDT 模式应跳过 Solver: " + r.preciseInfo());
        assertTrue(((Number) r.preciseInfo().get("refFacts")).intValue() > 0, r.preciseInfo().toString());
        assertTrue(((Number) r.preciseInfo().get("overrideFacts")).intValue() > 0, r.preciseInfo().toString());

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            GraphStore.Stats st = store.stats();
            assertEquals(st.edges(), st.edgesByTier().getOrDefault("EXACT", 0), "接管后全部边应为 EXACT: " + st.edgesByTier());
            assertEquals(st.edges(), st.edgesByResolver().getOrDefault(Edge.RESOLVER_JDT, 0),
                    "接管后边应由 JDT 给出（无 symbol-solver）: " + st.edgesByResolver());
            List<Edge> refs = store.edgesByKind(EdgeKind.REFERENCES_TYPE);
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(refs, EdgeKind.REFERENCES_TYPE, "demo.Worker", "demo.Helper"), refs.toString());
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(refs, EdgeKind.REFERENCES_TYPE, "demo.App", "demo.Runner"), refs.toString());
            List<Edge> disp = store.edgesByKind(EdgeKind.DISPATCHES_TO);
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(disp, EdgeKind.DISPATCHES_TO, "demo.Runner#run()", "demo.Worker#run()"), disp.toString());
            List<Edge> calls = store.edgesByKind(EdgeKind.CALLS);
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(calls, EdgeKind.CALLS, "demo.Worker#run()", "demo.Helper#help()"), calls.toString());
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(calls, EdgeKind.CALLS, "demo.App#go()", "demo.Runner#run()"), calls.toString());
        }
    }

    @Test
    void jdtVarargsOverrideMatchesComponentTypeKeys() throws Exception {
        // v0.8.1：符号 key 里可变参数记组件类型（run(String)），JDT 绑定给的是数组（String[]）；
        // 存在同名重载时必须精确匹配，否则 findMethodByParams 无法消歧而丢失覆写边
        Path repo = tmp.resolve("jdt-varargs");
        write(repo, "src/demo/Runner.java", """
                package demo;
                public interface Runner {
                    void run(String... args);
                    void run(int n);
                }
                """);
        write(repo, "src/demo/Worker.java", """
                package demo;
                public class Worker implements Runner {
                    public void run(String... args) { }
                    public void run(int n) { }
                }
                """);
        Path db = tmp.resolve("varargs.db");
        var r = new ProjectIndexer().index(repo, db, true, ResolverMode.JDT, List.of(), null);
        assertEquals("jdt", r.resolverMode(), r.toString());
        assertEquals("skipped", r.preciseInfo().get("solver"), r.preciseInfo().toString());
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            List<Edge> disp = store.edgesByKind(EdgeKind.DISPATCHES_TO);
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(disp, EdgeKind.DISPATCHES_TO, "demo.Runner#run(String)", "demo.Worker#run(String)"),
                    disp.toString());
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(disp, EdgeKind.DISPATCHES_TO, "demo.Runner#run(int)", "demo.Worker#run(int)"),
                    disp.toString());
        }
    }

    @Test
    void jdtUsesAllSourceRootsBeyondSolverCap() throws Exception {
        // v0.8.1：JDT 完整接管使用全部源码根（Solver 仍限 128），跨模块引用在 128 个根之后也能 EXACT 绑定
        Path repo = tmp.resolve("jdt-many-roots");
        write(repo, "m000/src/demo/Center.java", """
                package demo;
                import p129.C129;
                import p130.C130;
                public class Center {
                    private C129 a;
                    private C130 b;
                }
                """);
        for (int i = 1; i <= 130; i++) {
            String pkg = String.format("p%03d", i);
            String cls = String.format("C%03d", i);
            write(repo, String.format("m%03d/src/%s/%s.java", i, pkg, cls),
                    "package " + pkg + ";\npublic class " + cls + " { }\n");
        }
        Path db = tmp.resolve("many-roots.db");
        var r = new ProjectIndexer().index(repo, db, true, ResolverMode.JDT, List.of(), null);
        assertEquals("jdt", r.resolverMode(), r.toString());
        assertEquals("skipped", r.preciseInfo().get("solver"), r.preciseInfo().toString());
        assertTrue(((Number) r.preciseInfo().get("sourceRoots")).intValue() > 128,
                "JDT 应使用全部源码根: " + r.preciseInfo());
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            List<Edge> refs = store.edgesByKind(EdgeKind.REFERENCES_TYPE);
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(refs, EdgeKind.REFERENCES_TYPE, "demo.Center", "p129.C129"), refs.toString());
            assertEquals(EdgeTier.EXACT + "/" + Edge.RESOLVER_JDT,
                    find(refs, EdgeKind.REFERENCES_TYPE, "demo.Center", "p130.C130"), refs.toString());
        }
    }

    @Test
    void lombokRepoIsTakenOverByJdtViaSyntheticStubs() throws Exception {
        // v0.8.52：Lombok 仓库也由 JDT 完整接管（解析源注入同行合成成员桩），不再保留 Solver；
        // 合成 getter/setter/builder 调用仍解析为 EXACT/jdt
        Path repo = tmp.resolve("jdt-lombok");
        write(repo, "src/demo/User.java", "package demo;\nimport lombok.Data;\n@Data\npublic class User {\n    private String name;\n}\n");
        write(repo, "src/demo/Main.java", """
                package demo;
                public class Main {
                    public static void main(String[] a) {
                        User u = new User();
                        u.setName("x");
                        System.out.println(u.getName());
                    }
                }
                """);
        Path db = tmp.resolve("lombok.db");
        var r = new ProjectIndexer().index(repo, db, true, ResolverMode.JDT, List.of(), null);
        assertEquals("jdt", r.resolverMode(), r.toString());
        assertEquals("skipped", r.preciseInfo().get("solver"), "Lombok 仓库 JDT 完整接管后不应再启用 Solver: " + r.preciseInfo());
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            List<Edge> calls = store.edgesByKind(EdgeKind.CALLS);
            String hit = find(calls, EdgeKind.CALLS, "demo.Main#main(String[])", "demo.User#setName(String)");
            assertTrue(hit != null && hit.startsWith("EXACT/") && hit.endsWith("/jdt"),
                    "Lombok 合成 setter 调用应由 JDT 解析为 EXACT/jdt: " + calls);
            String getHit = find(calls, EdgeKind.CALLS, "demo.Main#main(String[])", "demo.User#getName()");
            assertTrue(getHit != null && getHit.startsWith("EXACT/") && getHit.endsWith("/jdt"),
                    "Lombok 合成 getter 调用应由 JDT 解析为 EXACT/jdt: " + calls);
        }
    }
}
