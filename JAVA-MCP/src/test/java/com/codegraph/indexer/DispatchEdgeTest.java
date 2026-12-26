package com.codegraph.indexer;

import com.codegraph.graph.Database;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.EdgeTier;
import com.codegraph.model.IndexResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1-2 接口/父类方法 → 实现/覆写方法的分发边（DISPATCHES_TO）及其对 callers/impact 的扩展。
 */
class DispatchEdgeTest {

    static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();

    @TempDir
    Path tmp;

    @Test
    void shopHasSolverDispatchEdgesAndFastFallback() throws Exception {
        Path autoDb = tmp.resolve("auto.db");
        new ProjectIndexer().index(FIXTURE, autoDb, false);
        try (Database d = Database.open(autoDb)) {
            GraphStore store = new GraphStore(d);
            List<Edge> disp = store.edgesByKind(EdgeKind.DISPATCHES_TO);
            assertEquals(2, disp.size(), disp.toString());
            for (Edge e : disp) {
                assertEquals(EdgeTier.EXACT, e.tier(), e.toString());
                assertEquals("symbol-solver", e.resolver(), e.toString());
            }
            assertTrue(has(disp, "com.acme.shop.repo.OrderRepository#save(Order)",
                    "com.acme.shop.repo.InMemoryOrderRepository#save(Order)"), disp.toString());
            assertTrue(has(disp, "com.acme.shop.repo.OrderRepository#findById(String)",
                    "com.acme.shop.repo.InMemoryOrderRepository#findById(String)"), disp.toString());
        }

        // fast 模式下 Solver 关闭，结构级兜底（同签名 + 类型层级）仍产出两条 EXACT 分发边（resolver=java-ast）
        Path fastDb = tmp.resolve("fast.db");
        new ProjectIndexer().index(FIXTURE, fastDb, false, ResolverMode.FAST, List.of());
        try (Database d = Database.open(fastDb)) {
            GraphStore store = new GraphStore(d);
            List<Edge> disp = store.edgesByKind(EdgeKind.DISPATCHES_TO);
            assertEquals(2, disp.size(), disp.toString());
            for (Edge e : disp) {
                assertEquals(EdgeTier.EXACT, e.tier(), e.toString());
                assertEquals("java-ast", e.resolver(), e.toString());
            }
        }
    }

    @Test
    void multiLevelInheritanceAndGenericInterfaceDispatch() throws Exception {
        Path repo = tmp.resolve("dispatch-mini");
        write(repo, "src/demo/All.java", """
                package demo;

                interface Task { void run(); }
                abstract class BaseTask implements Task {
                    public void run() { helper(); }
                    protected void helper() { }
                }
                class SubTask extends BaseTask {
                    @Override
                    public void run() { super.run(); }
                }
                interface Repo<T> { void save(T item); T load(String id); }
                class MemRepo implements Repo<String> {
                    public void save(String item) { }
                    public String load(String id) { return id; }
                }
                class Runner {
                    void go(Task t, Repo<String> r) {
                        t.run();
                        r.save("x");
                    }
                }
                """);
        Path db = tmp.resolve("dispatch-mini.db");
        IndexResult r = new ProjectIndexer().index(repo, db, false);
        assertEquals(0, r.parseFailures());

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            List<Edge> disp = store.edgesByKind(EdgeKind.DISPATCHES_TO);
            assertTrue(has(disp, "demo.Task#run()", "demo.BaseTask#run()"), disp.toString());
            assertTrue(has(disp, "demo.Task#run()", "demo.SubTask#run()"), disp.toString());
            assertTrue(has(disp, "demo.BaseTask#run()", "demo.SubTask#run()"), disp.toString());
            // 泛型接口：Repo<T>#save(T) → Repo<String> 实现类 MemRepo#save(String)
            assertTrue(has(disp, "demo.Repo#save(T)", "demo.MemRepo#save(String)"), disp.toString());
            assertTrue(has(disp, "demo.Repo#load(String)", "demo.MemRepo#load(String)"), disp.toString());
            for (Edge e : disp) {
                assertEquals(EdgeTier.EXACT, e.tier(), e.toString());
                assertEquals("symbol-solver", e.resolver(), e.toString());
            }
            // super.run() 解析到父类实现
            List<Edge> sup = store.findEdgesFrom(List.of("demo.SubTask#run()"), EnumSet.of(EdgeKind.CALLS));
            assertTrue(sup.stream().anyMatch(e -> e.dstKey().equals("demo.BaseTask#run()")
                    && e.tier() == EdgeTier.EXACT), sup.toString());

            // 查询层：实现类方法反查调用方，includeImplementations=true 时沿接口分发找到 Runner#go
            GraphQueryService q = new GraphQueryService(store, db.toString());
            Map<String, Object> withImpl = q.callers("demo.MemRepo#save", 1, 10, 0, true, true);
            assertEquals(Boolean.TRUE, withImpl.get("includeImplementations"));
            List<String> callerKeys = callerKeys(withImpl);
            assertTrue(callerKeys.contains("demo.Runner#go(Task,Repo)"), withImpl.toString());

            Map<String, Object> withoutImpl = q.callers("demo.MemRepo#save", 1, 10, 0, true, false);
            assertEquals(Boolean.FALSE, withoutImpl.get("includeImplementations"));
            assertFalse(callerKeys(withoutImpl).contains("demo.Runner#go(Task,Repo)"), withoutImpl.toString());

            // impact 同样默认沿分发边扩展
            Map<String, Object> impact = q.impact("demo.SubTask#run", 2, 10, 0, true, true);
            assertTrue(impact.toString().contains("demo.Runner#go(Task,Repo)"), impact.toString());
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> callerKeys(Map<String, Object> result) {
        List<String> out = new ArrayList<>();
        Object callers = result.get("callers");
        if (callers instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    Object sym = m.get("symbol");
                    if (sym instanceof Map<?, ?> sm && sm.get("key") != null) {
                        out.add(String.valueOf(sm.get("key")));
                    }
                }
            }
        }
        return out;
    }

    private static boolean has(List<Edge> edges, String src, String dst) {
        return edges.stream().anyMatch(e -> e.srcKey().equals(src) && e.dstKey().equals(dst));
    }

    private static void write(Path root, String rel, String content) throws IOException {
        Path f = root.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content, StandardCharsets.UTF_8);
    }
}
