package com.codegraph.indexer;

import com.codegraph.graph.Database;
import com.codegraph.graph.GraphStore;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.EdgeTier;
import com.codegraph.model.IndexResult;
import com.codegraph.model.Symbol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1 精度层（Symbol Solver）测试：EXACT 覆盖率、重载/继承/链式/接口/record 解析、外部类型撞名与假边抑制、
 * 三种解析模式（fast / auto / solver）的口径差异与模式切换重建。
 */
class SolverResolutionTest {

    static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();

    @TempDir
    Path tmp;

    // ------------------------------------------------------------------ 夹具仓库（auto 默认）

    @Test
    void autoModeMakesAllInternalShopEdgesExact() throws Exception {
        Path db = tmp.resolve("auto.db");
        IndexResult r = new ProjectIndexer().index(FIXTURE, db, false);

        assertEquals("auto", r.resolverMode());
        assertEquals(10, r.filesIndexed());
        assertEquals(0, r.parseFailures());

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            GraphStore.Stats st = store.stats();
            assertEquals(53, st.edges(), st.edgesByTier().toString());
            assertEquals(53, st.edgesByTier().get("EXACT"), st.edgesByTier().toString());
            assertEquals(53, st.edgesByResolver().get("symbol-solver"), st.edgesByResolver().toString());
            assertEquals(2, st.edgesByKind().get("DISPATCHES_TO"), st.edgesByKind().toString());
            assertEquals(0, st.danglingEdges());

            // 继承/实现边带 solver 来源
            List<Edge> impl = store.findEdgesTo(List.of("com.acme.shop.repo.OrderRepository"),
                    EnumSet.of(EdgeKind.IMPLEMENTS));
            assertEquals(1, impl.size());
            assertExact(impl.get(0), "symbol-solver");

            // 下单主链路：构造 / 静态调用 / 字段接收者 / 接口调用全部 EXACT
            List<Edge> calls = store.findEdgesFrom(
                    List.of("com.acme.shop.service.OrderService#placeOrder(String,double)"),
                    EnumSet.of(EdgeKind.CALLS));
            Map<String, Edge> byDst = new LinkedHashMap<>();
            for (Edge e : calls) {
                byDst.put(e.dstKey(), e);
                assertExact(e, "symbol-solver");
            }
            assertEquals(6, calls.size(), calls.toString());
            assertTrue(byDst.containsKey("com.acme.shop.model.Order#<init>(String,String,double)"), byDst.toString());
            assertTrue(byDst.containsKey("com.acme.shop.service.PricingCalculator#calculate(Order)"), byDst.toString());
            assertTrue(byDst.containsKey("com.acme.shop.util.Ids#nextId()"), byDst.toString());
            assertTrue(byDst.containsKey("com.acme.shop.model.Order#setAmount(double)"), byDst.toString());
            assertTrue(byDst.containsKey("com.acme.shop.repo.OrderRepository#save(Order)"), byDst.toString());
            assertTrue(byDst.containsKey("com.acme.shop.service.NotificationSender#notifyCreated(Order)"), byDst.toString());

            // 测试类里的 new InMemoryOrderRepository()（无显式构造器）→ 指向类型符号的 EXACT 边
            List<Edge> testCalls = store.findEdgesFrom(
                    List.of("com.acme.shop.service.OrderServiceTest#shouldPlaceOrder()"),
                    EnumSet.of(EdgeKind.CALLS));
            Map<String, Edge> testByDst = new LinkedHashMap<>();
            for (Edge e : testCalls) {
                testByDst.put(e.dstKey(), e);
            }
            assertNotNull(testByDst.get("com.acme.shop.repo.InMemoryOrderRepository"), testByDst.toString());
            assertExact(testByDst.get("com.acme.shop.repo.InMemoryOrderRepository"), "symbol-solver");
            assertExact(testByDst.get("com.acme.shop.service.OrderService#<init>(OrderRepository,PricingCalculator,NotificationSender)"),
                    "symbol-solver");
            assertExact(testByDst.get("com.acme.shop.service.OrderService#placeOrder(String,double)"), "symbol-solver");

            // 所有边的目标都必须落在图谱内（没有把 System.out / UUID 之类外部调用误建成内部边）
            for (Edge e : allEdges(store)) {
                assertFalse(store.findByKeys(List.of(e.dstKey())).isEmpty(), "悬空边: " + e);
            }
        }
    }

    @Test
    void solverModeIsStrictWhileFastModeKeepsHeuristics() throws Exception {
        Path fastDb = tmp.resolve("fast.db");
        IndexResult fastR = new ProjectIndexer().index(FIXTURE, fastDb, false, ResolverMode.FAST, List.of());
        assertEquals("fast", fastR.resolverMode());
        try (Database d = Database.open(fastDb)) {
            GraphStore store = new GraphStore(d);
            GraphStore.Stats st = store.stats();
            assertEquals(53, st.edges());
            assertEquals(53, st.edgesByResolver().get("java-ast"), st.edgesByResolver().toString());
            assertEquals(3, st.edgesByTier().get("EXACT"), "fast 模式：1 条实现边 + 2 条结构级分发边是声明级 EXACT");
            assertTrue(st.edgesByTier().getOrDefault("INFERRED", 0) > 0, st.edgesByTier().toString());
            assertTrue(st.unresolvedByReason().containsKey("TYPE_NOT_IN_GRAPH"), st.unresolvedByReason().toString());
            assertEquals("fast", store.getMeta(ProjectIndexer.META_RESOLVER_MODE).orElse(""));
        }

        Path solverDb = tmp.resolve("solver.db");
        IndexResult solverR = new ProjectIndexer().index(FIXTURE, solverDb, false, ResolverMode.SOLVER, List.of());
        assertEquals("solver", solverR.resolverMode());
        try (Database d = Database.open(solverDb)) {
            GraphStore store = new GraphStore(d);
            GraphStore.Stats st = store.stats();
            assertEquals(53, st.edgesByTier().get("EXACT"), st.edgesByTier().toString());
            assertEquals(53, st.edgesByResolver().get("symbol-solver"), st.edgesByResolver().toString());
            // 严格模式：JUnit 调用因不在 classpath 无法解析 → SOLVER_UNRESOLVED，不回退启发式
            assertTrue(st.unresolvedByReason().getOrDefault("SOLVER_UNRESOLVED", 0) >= 1, st.unresolvedByReason().toString());
        }
        try (Database d = Database.open(fastDb)) {
            GraphStore.Stats fastStats = new GraphStore(d).stats();
            assertEquals(0, fastStats.unresolvedByReason().getOrDefault("SOLVER_UNRESOLVED", 0),
                    "fast 模式不应出现 SOLVER_UNRESOLVED");
        }
    }

    @Test
    void changingResolverModeTriggersFullRebuild() throws Exception {
        Path db = tmp.resolve("switch.db");
        ProjectIndexer indexer = new ProjectIndexer();
        IndexResult fast = indexer.index(FIXTURE, db, false, ResolverMode.FAST, List.of());
        assertEquals(10, fast.filesIndexed());

        // 同模式重复索引：增量跳过
        IndexResult same = indexer.index(FIXTURE, db, false, ResolverMode.FAST, List.of());
        assertEquals(0, same.filesIndexed());
        assertEquals(10, same.filesUnchanged());

        // 切换到 auto：库中记录为 fast → 自动全量重建，避免新旧边口径混杂
        IndexResult auto = indexer.index(FIXTURE, db, false);
        assertEquals("auto", auto.resolverMode());
        assertEquals(10, auto.filesIndexed());
        assertEquals(0, auto.filesUnchanged());
        try (Database d = Database.open(db)) {
            GraphStore.Stats st = new GraphStore(d).stats();
            assertEquals(53, st.edgesByTier().get("EXACT"), st.edgesByTier().toString());
            assertEquals("auto", new GraphStore(d).getMeta(ProjectIndexer.META_RESOLVER_MODE).orElse(""));
        }

        // 已是 auto 再索引：恢复增量
        IndexResult again = indexer.index(FIXTURE, db, false);
        assertEquals(0, again.filesIndexed());
        assertEquals(10, again.filesUnchanged());
    }

    // ------------------------------------------------------------------ 自建小仓库：解析语义与假边

    @Test
    void resolvesOverloadsInheritanceChainsInterfacesAndRecords() throws Exception {
        Path repo = writeMiniRepo();
        Path db = tmp.resolve("mini-auto.db");
        IndexResult r = new ProjectIndexer().index(repo, db, false);
        assertEquals("auto", r.resolverMode());

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);

            // 1) 继承来的隐式 this 调用：目标解析到 Base 的声明
            Map<String, List<Edge>> runCalls = callsByDst(store, "demo.Service#run()");
            assertExactDst(runCalls, "demo.Base#inherited()");
            assertExactDst(runCalls, "demo.Base#handle()");
            // 2) 字段接收者（接口类型）→ 接口方法
            assertExactDst(runCalls, "demo.Repo#save(String)");
            // 3) 链式 new 的接收者 → 具体实现类的方法
            assertExactDst(runCalls, "demo.MemoryRepo#save(String)");
            // 4) 重载消歧：按实参类型/个数选中准确重载
            assertExactDst(runCalls, "demo.Overload#log(String)");
            assertExactDst(runCalls, "demo.Overload#log(String,int)");
            assertExactDst(runCalls, "demo.Overload#log(Object)");
            // 5) 静态工厂 + 链式调用
            assertExactDst(runCalls, "demo.Overload#create()");
            // 6) 外部 JDK 调用（List.add / ArrayList.<init>）不产生任何内部边
            for (String dst : runCalls.keySet()) {
                assertFalse(dst.contains("demo.List"), "JDK List 调用不应连到同名仓库类型: " + dst);
                assertFalse(dst.contains("ArrayList"), "外部类型不应入图: " + dst);
            }

            // 7) record：显式 canonical / 二次构造器 / 访问器 / 组件字段
            Map<String, List<Edge>> usePoint = callsByDst(store, "demo.UsePoint#use()");
            assertExactDst(usePoint, "demo.Point#<init>(int,int)");
            assertExactDst(usePoint, "demo.Point#<init>(int)");
            assertExactDst(usePoint, "demo.Point#x()");
            assertExactDst(usePoint, "demo.Point#y()");
            assertExactDst(usePoint, "demo.Point#sum()");
            // record 二次构造器里的 this(x, 0) → 隐式 canonical 构造器（由索引补齐符号；AUTO 允许 fast 兜底解析）
            List<Edge> thisCall = store.findEdgesFrom(List.of("demo.Point#<init>(int)"), EnumSet.of(EdgeKind.CALLS));
            assertTrue(thisCall.stream().anyMatch(e -> e.dstKey().equals("demo.Point#<init>(int,int)")),
                    thisCall.toString());
            // 隐式 canonical 构造器与访问器已作为符号入库
            assertSymbol(store, "demo.Point#<init>(int,int)", "CONSTRUCTOR");
            assertSymbol(store, "demo.Point#x()", "METHOD");
            assertSymbol(store, "demo.Point#x", "FIELD");

            // 8) 外部类型与仓库类型撞名（java.util.List vs demo.List）：Solver 解析到外部 → 不建假边
            assertFalse(hasEdgeTo(store, "demo.UsesJdkList#count()", "demo.List#size()"),
                    "items.size() 是 java.util.List，不应连到 demo.List#size()");
            List<Edge> refs = store.findEdgesFrom(List.of("demo.UsesJdkList"),
                    EnumSet.of(EdgeKind.REFERENCES_TYPE));
            assertTrue(refs.stream().noneMatch(e -> e.dstKey().equals("demo.List")),
                    "字段 List<String> 是 java.util.List，不应建 demo.UsesJdkList → demo.List 的引用边: " + refs);
            // demo.List 自身仍是图谱里的类型符号
            assertSymbol(store, "demo.List", "CLASS");

            // 9) Solver 失败兜底时不再采纳「全局唯一同名方法」的 NAME_ONLY 猜测
            assertFalse(hasEdgeTo(store, "demo.Collector#run(Map)", "demo.Collector#add(String)"),
                    "computeIfAbsent(...).add(\"v\") 是外部 List.add，不应连到 Collector#add");
        }

        // 对照：fast 模式在同名撞车 / 链式调用上确实会产出这些假边（说明 auto 的精度提升是真实的）
        Path fastDb = tmp.resolve("mini-fast.db");
        new ProjectIndexer().index(repo, fastDb, false, ResolverMode.FAST, List.of());
        try (Database d = Database.open(fastDb)) {
            GraphStore store = new GraphStore(d);
            List<Edge> refs = store.findEdgesFrom(List.of("demo.UsesJdkList"),
                    EnumSet.of(EdgeKind.REFERENCES_TYPE));
            assertTrue(refs.stream().anyMatch(e -> e.dstKey().equals("demo.List") && e.tier() == EdgeTier.INFERRED),
                    "fast 模式应把 java.util.List 误连到同名的 demo.List（对照组）: " + refs);
            List<Edge> falseNameOnly = store.findEdgesFrom(List.of("demo.Collector#run(Map)"),
                    EnumSet.of(EdgeKind.CALLS));
            assertTrue(falseNameOnly.stream().anyMatch(e -> e.dstKey().equals("demo.Collector#add(String)")
                            && e.tier() == EdgeTier.NAME_ONLY),
                    "fast 模式应产出 NAME_ONLY 假边（对照组）: " + falseNameOnly);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static void assertExact(Edge e, String resolver) {
        assertNotNull(e);
        assertEquals(EdgeTier.EXACT, e.tier(), "边应为 EXACT: " + e);
        assertEquals(1.0, e.confidence(), 1e-9, "EXACT 边置信度应为 1.0: " + e);
        assertEquals(resolver, e.resolver(), "resolver 不符: " + e);
    }

    private static void assertExactDst(Map<String, List<Edge>> calls, String dst) {
        List<Edge> edges = calls.get(dst);
        assertNotNull(edges, "缺少调用边 → " + dst + "；实际: " + calls.keySet());
        for (Edge e : edges) {
            assertExact(e, "symbol-solver");
        }
    }

    private static void assertSymbol(GraphStore store, String key, String kind) {
        List<Symbol> found = store.findByKeys(List.of(key));
        assertFalse(found.isEmpty(), "缺少符号: " + key);
        assertEquals(kind, found.get(0).kind().name(), "符号类型不符: " + key);
    }

    private static Map<String, List<Edge>> callsByDst(GraphStore store, String srcKey) {
        Map<String, List<Edge>> out = new LinkedHashMap<>();
        for (Edge e : store.findEdgesFrom(List.of(srcKey), EnumSet.of(EdgeKind.CALLS))) {
            out.computeIfAbsent(e.dstKey(), k -> new ArrayList<>()).add(e);
        }
        return out;
    }

    private static boolean hasEdgeTo(GraphStore store, String srcKey, String dstKey) {
        for (EdgeKind k : EdgeKind.values()) {
            for (Edge e : store.findEdgesFrom(List.of(srcKey), EnumSet.of(k))) {
                if (e.dstKey().equals(dstKey)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<Edge> allEdges(GraphStore store) {
        List<Edge> out = new ArrayList<>();
        for (EdgeKind k : EdgeKind.values()) {
            out.addAll(store.edgesByKind(k));
        }
        return out;
    }

    private Path writeMiniRepo() throws IOException {
        Path root = tmp.resolve("mini-repo");
        write(root, "demo/Base.java", """
                package demo;
                public class Base {
                    public void handle() { }
                    public void inherited() { }
                }
                """);
        write(root, "demo/Repo.java", """
                package demo;
                public interface Repo {
                    void save(String s);
                }
                """);
        write(root, "demo/MemoryRepo.java", """
                package demo;
                public class MemoryRepo implements Repo {
                    @Override
                    public void save(String s) { }
                }
                """);
        write(root, "demo/Overload.java", """
                package demo;
                public class Overload {
                    public void log(String s) { }
                    public void log(String s, int n) { }
                    public void log(Object o) { }
                    public static Overload create() {
                        return new Overload();
                    }
                }
                """);
        write(root, "demo/Service.java", """
                package demo;
                import java.util.ArrayList;
                import java.util.List;

                public class Service extends Base {
                    private final Repo repo;

                    public Service(Repo repo) {
                        this.repo = repo;
                    }

                    public void run() {
                        inherited();
                        handle();
                        repo.save("x");
                        new MemoryRepo().save("y");
                        Overload o = new Overload();
                        o.log("a");
                        o.log("a", 1);
                        o.log((Object) "a");
                        Overload.create().log("z");
                        List<String> xs = new ArrayList<>();
                        xs.add("q");
                    }
                }
                """);
        write(root, "demo/Point.java", """
                package demo;
                public record Point(int x, int y) {
                    public Point(int x) {
                        this(x, 0);
                    }

                    public int sum() {
                        return x + y;
                    }
                }
                """);
        write(root, "demo/UsePoint.java", """
                package demo;
                public class UsePoint {
                    public int use() {
                        Point p = new Point(1, 2);
                        Point q = new Point(3);
                        return p.x() + p.y() + q.sum();
                    }
                }
                """);
        write(root, "demo/List.java", """
                package demo;
                public class List {
                    public int size() {
                        return 0;
                    }
                }
                """);
        write(root, "demo/UsesJdkList.java", """
                package demo;
                import java.util.List;
                public class UsesJdkList {
                    private List<String> items;

                    public int count() {
                        return items.size();
                    }
                }
                """);
        write(root, "demo/Collector.java", """
                package demo;
                import java.util.ArrayList;
                import java.util.List;
                import java.util.Map;

                public class Collector {
                    public void add(String s) { }

                    public void run(Map<String, List<String>> m) {
                        m.computeIfAbsent("k", k -> new ArrayList<>()).add("v");
                    }
                }
                """);
        return root;
    }

    private static void write(Path root, String rel, String content) throws IOException {
        Path p = root.resolve("src/main/java").resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content, StandardCharsets.UTF_8);
    }
}
