package com.codegraph.indexer;

import com.codegraph.graph.Database;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.model.IndexResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 索引器端到端测试：首次全量 → 增量跳过 → 单文件修改 → 文件删除 → 悬空边清理。 */
class ProjectIndexerTest {

    static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();

    @TempDir
    Path tmp;

    @Test
    void classpathChangeTriggersFullRebuild() throws Exception {
        // 回归：显式 classpath 变化后增量索引不会重算未变文件，旧解析边残留；应与解析模式变化一样触发全量重建
        Path repo = tmp.resolve("repo-cp-change");
        copyDir(FIXTURE, repo, ".codegraph");
        Path db = tmp.resolve("graph-cp-change.db");
        Path cpA = Files.createDirectories(tmp.resolve("cp-a"));
        Path cpB = Files.createDirectories(tmp.resolve("cp-b"));
        ProjectIndexer idx = new ProjectIndexer();
        idx.index(repo, db, false, ResolverMode.FAST, List.of(cpA), null);
        IndexResult same = idx.index(repo, db, false, ResolverMode.FAST, List.of(cpA), null);
        assertTrue(same.filesUnchanged() > 0, "classpath 未变应增量跳过未变文件: " + same);
        IndexResult changed = idx.index(repo, db, false, ResolverMode.FAST, List.of(cpB), null);
        assertEquals(0, changed.filesUnchanged(), "classpath 变化应触发全量重建: " + changed);
        assertTrue(changed.filesIndexed() > 0, changed.toString());
        IndexResult cleared = idx.index(repo, db, false, ResolverMode.FAST, List.of(), null);
        assertEquals(0, cleared.filesUnchanged(), "清空 classpath 应触发全量重建: " + cleared);
    }

    @Test
    void firstIndexBuildsGraphForAllFiles() throws Exception {
        Path db = tmp.resolve("graph.db");
        IndexResult r = new ProjectIndexer().index(FIXTURE, db, false);

        assertEquals(10, r.filesScanned());
        assertEquals(10, r.filesIndexed());
        assertEquals(0, r.filesUnchanged());
        assertEquals(0, r.filesRemoved());
        assertEquals(0, r.parseFailures());
        assertTrue(r.symbols() >= 40, "symbols=" + r.symbols());
        assertTrue(r.edges() >= 40, "edges=" + r.edges());

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            assertEquals(10, store.loadFiles().size());
            assertEquals(2, store.stats().testFiles());
            assertEquals("5", store.getMeta(ProjectIndexer.META_SCHEMA_VERSION).orElse(""));
            assertTrue(store.getMeta(ProjectIndexer.META_REPO_ROOT).isPresent());

            // 关键语义：跨文件、经字段接收者解析出的调用边 Controller -> Service
            GraphQueryService svc = new GraphQueryService(store, db.toString());
            Set<String> callers = callerKeys(svc.callers("OrderService#placeOrder", 1, 50));
            assertTrue(callers.contains("com.acme.shop.web.OrderController#createOrder(String,double)"),
                    "callers=" + callers);
        }
    }

    /** v0.8.46：B 改名/删除方法后，未变调用方被依赖重解析，坏调用如实记入 unresolved_refs（与全量一致）；纯方法体改动仍不重解析调用方。 */
    @Test
    void removedOrRenamedSymbolsReResolveUnchangedCallersLikeFullRebuild() throws Exception {
        Path repo = tmp.resolve("repo-inc-rem");
        Path srcDir = repo.resolve("src/demo");
        Files.createDirectories(srcDir);
        Path bFile = srcDir.resolve("B.java");
        Files.writeString(bFile, "package demo;\npublic class B { public void foo() { } public void keep() { } }\n", StandardCharsets.UTF_8);
        Path aFile = srcDir.resolve("A.java");
        Files.writeString(aFile, "package demo;\npublic class A { public void call() { new B().foo(); new B().keep(); } }\n", StandardCharsets.UTF_8);
        Path db = tmp.resolve("inc-rem.db");
        ProjectIndexer indexer = new ProjectIndexer();
        indexer.index(repo, db, false);

        // 纯方法体改动：不新增/删除符号 key，只重解析 B，A 不动
        Files.writeString(bFile, "package demo;\npublic class B { public void foo() { int x = 1; } public void keep() { } }\n", StandardCharsets.UTF_8);
        IndexResult bodyOnly = indexer.index(repo, db, false);
        assertEquals(1, bodyOnly.filesIndexed(), "纯方法体改动不应重解析调用方 A: " + bodyOnly);

        // B 把 foo 改名为 renamedFoo：旧边被剪除后，A 的 foo 调用必须如实出现在 unresolved_refs（而不是静默消失）
        Files.writeString(bFile, "package demo;\npublic class B { public void renamedFoo() { } public void keep() { } }\n", StandardCharsets.UTF_8);
        IndexResult renamed = indexer.index(repo, db, false);
        assertEquals(2, renamed.filesIndexed(), "B 变更 + A 入边依赖重解析: " + renamed);
        long incUnresolved;
        long incFooUnresolved;
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            incUnresolved = store.stats().unresolvedRefs();
            incFooUnresolved = countUnresolvedByName(d, "foo");
            GraphQueryService svc = new GraphQueryService(store, db.toString());
            assertTrue(callerKeys(svc.callers("demo.B#renamedFoo()", 1, 50)).isEmpty(), "改名后的方法无调用方");
            assertEquals(1, callerKeys(svc.callers("demo.B#keep()", 1, 50)).size(), "未改动的 keep 调用方仍在");
        }
        assertEquals(1, incFooUnresolved, "A 对已删除 foo 的调用应记入未解析引用，不能静默丢失");

        indexer.index(repo, db, true);
        try (Database d = Database.open(db)) {
            assertEquals(new GraphStore(d).stats().unresolvedRefs(), incUnresolved, "增量未解析引用总数应与全量一致");
            assertEquals(incFooUnresolved, countUnresolvedByName(d, "foo"), "增量与全量的 foo 未解析数一致");
        }
    }

    private static long countUnresolvedByName(Database d, String name) throws Exception {
        try (java.sql.PreparedStatement ps = d.connection().prepareStatement(
                "SELECT COUNT(*) FROM unresolved_refs WHERE callee_name = ?")) {
            ps.setString(1, name);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    /** v0.8.43：B 新增方法/类型后，哈希未变但此前调用未解析的 A 会被定向重解析，增量 callers 与全量一致。 */
    @Test
    void incrementalIndexReResolvesUnchangedCallersWhenSymbolsAdded() throws Exception {
        Path repo = tmp.resolve("repo-inc-dep");
        Path srcDir = repo.resolve("src/demo");
        Files.createDirectories(srcDir);
        Path bFile = srcDir.resolve("B.java");
        Files.writeString(bFile, "package demo;\npublic class B { }\n", StandardCharsets.UTF_8);
        Path aFile = srcDir.resolve("A.java");
        Files.writeString(aFile, "package demo;\npublic class A { public void run() { new B().helper(); new B().help(2); } }\n",
                StandardCharsets.UTF_8);
        Path db = tmp.resolve("inc-dep.db");
        ProjectIndexer indexer = new ProjectIndexer();
        indexer.index(repo, db, false);

        // B 新增 helper() 与重载 help(int)；A 的内容完全不动
        Files.writeString(bFile, "package demo;\npublic class B { public void helper() { } public void help(int x) { } }\n",
                StandardCharsets.UTF_8);
        IndexResult inc = indexer.index(repo, db, false);
        assertEquals(2, inc.filesIndexed(), "B 变更 + A 依赖重解析: " + inc);
        assertEquals(0, inc.filesUnchanged(), inc.toString());
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), db.toString());
            Set<String> helperCallers = callerKeys(svc.callers("demo.B#helper()", 1, 50));
            assertTrue(helperCallers.contains("demo.A#run()"), "增量后应找到 A 对新增方法的调用: " + helperCallers);
            Set<String> overloadCallers = callerKeys(svc.callers("demo.B#help(int)", 1, 50));
            assertTrue(overloadCallers.contains("demo.A#run()"), "新增重载后增量解析应与全量一致: " + overloadCallers);
        }

        // 对照全量重建：未解析缺口与调用边一致
        long unresolvedInc;
        try (Database d = Database.open(db)) {
            unresolvedInc = new GraphStore(d).stats().unresolvedRefs();
        }
        indexer.index(repo, db, true);
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            assertEquals(store.stats().unresolvedRefs(), unresolvedInc, "增量后未解析引用数应与全量一致");
        }
    }

    /**
     * v0.8.48：新增重载（方法/构造器）后，此前已解析到旧重载的未变调用方（不在 unresolved_refs 中）需被定向重解析并改绑到更具体的新重载；
     * 纯新增无重载冲突符号时仍不扩大重解析范围。
     */
    @Test
    void incrementalIndexReBindsResolvedCallsWhenOverloadAdded() throws Exception {
        Path repo = tmp.resolve("repo-inc-overload");
        Path srcDir = repo.resolve("src/demo");
        Files.createDirectories(srcDir);
        Path bFile = srcDir.resolve("B.java");
        Files.writeString(bFile, "package demo;\npublic class B { public B(Object o) { } public String foo(Object o) { return \"obj\"; } }\n",
                StandardCharsets.UTF_8);
        Path aFile = srcDir.resolve("A.java");
        Files.writeString(aFile,
                "package demo;\npublic class A { public String run() { new B(\"x\"); new B(new Object()); return new B(new Object()).foo(\"x\"); } }\n",
                StandardCharsets.UTF_8);
        Path db = tmp.resolve("inc-overload.db");
        ProjectIndexer indexer = new ProjectIndexer();
        indexer.index(repo, db, false);
        try (Database d = Database.open(db)) {
            assertTrue(hasCallEdge(d, "demo.A#run()", "demo.B#foo(Object)"), "初始调用应绑定旧重载 foo(Object)");
            assertTrue(hasCallEdge(d, "demo.A#run()", "demo.B#<init>(Object)"), "初始 new B(...) 应绑定旧构造器 B(Object)");
            assertFalse(hasCallEdge(d, "demo.A#run()", "demo.B#foo(String)"), "新增前不存在 foo(String)");
        }

        // B 新增更具体的重载 foo(String) 与构造器 B(String)；A 内容完全不变
        Files.writeString(bFile,
                "package demo;\npublic class B { public B(Object o) { } public B(String s) { } "
                        + "public String foo(Object o) { return \"obj\"; } public String foo(String s) { return \"str\"; } }\n",
                StandardCharsets.UTF_8);
        IndexResult inc = indexer.index(repo, db, false);
        assertEquals(2, inc.filesIndexed(), "B 变更 + A 改绑定向重解析: " + inc);
        try (Database d = Database.open(db)) {
            assertTrue(hasCallEdge(d, "demo.A#run()", "demo.B#foo(String)"), "新增更具体重载后未变调用方应改绑到 foo(String)");
            assertTrue(hasCallEdge(d, "demo.A#run()", "demo.B#<init>(String)"), "新增构造器重载后 new B(\"x\") 应改绑到 B#<init>(String)");
            assertFalse(hasCallEdge(d, "demo.A#run()", "demo.B#foo(Object)"), "foo(Object) 不再被调用");
            assertTrue(hasCallEdge(d, "demo.A#run()", "demo.B#<init>(Object)"),
                    "new B(new Object()) 仍应绑定 B(Object)");
        }

        // 对照全量重建：改绑结果与增量一致
        indexer.index(repo, db, true);
        try (Database d = Database.open(db)) {
            assertTrue(hasCallEdge(d, "demo.A#run()", "demo.B#foo(String)"), "全量：foo(String) 被调用");
            assertTrue(hasCallEdge(d, "demo.A#run()", "demo.B#<init>(String)"), "全量：B(<init>String) 被调用");
            assertFalse(hasCallEdge(d, "demo.A#run()", "demo.B#foo(Object)"), "全量：foo(Object) 不被调用");
        }
    }

    private static boolean hasCallEdge(Database d, String srcKey, String dstKey) throws Exception {
        try (java.sql.PreparedStatement ps = d.connection().prepareStatement(
                "SELECT COUNT(*) FROM edges WHERE src_key = ? AND dst_key = ? AND kind = 'CALLS'")) {
            ps.setString(1, srcKey);
            ps.setString(2, dstKey);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) > 0;
            }
        }
    }

    @Test
    void incrementalIndexSkipsUnchangedThenHandlesModifyAndDelete() throws Exception {
        Path repo = tmp.resolve("repo");
        copyDir(FIXTURE, repo, ".codegraph");
        Path db = tmp.resolve("graph.db");
        ProjectIndexer indexer = new ProjectIndexer();

        IndexResult first = indexer.index(repo, db, false);
        assertEquals(10, first.filesIndexed());

        IndexResult second = indexer.index(repo, db, false);
        assertEquals(0, second.filesIndexed());
        assertEquals(10, second.filesUnchanged());
        assertEquals(0, second.filesRemoved());
        assertEquals(second.symbols(), first.symbols());
        assertEquals(second.edges(), first.edges());

        // 只改 OrderController：新增对 service.find 的调用
        Path controller = repo.resolve("src/main/java/com/acme/shop/web/OrderController.java");
        String src = Files.readString(controller, StandardCharsets.UTF_8);
        String changed = src.replace(
                "return service.placeOrder(customerId, amount);",
                "service.find(\"warmup\");\n        return service.placeOrder(customerId, amount);");
        assertFalse(changed.equals(src), "测试夹具替换失败");
        Files.writeString(controller, changed, StandardCharsets.UTF_8);

        IndexResult third = indexer.index(repo, db, false);
        assertEquals(1, third.filesIndexed());
        assertEquals(9, third.filesUnchanged());
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), db.toString());
            Set<String> keys = callerKeys(svc.callers("OrderService#find", 1, 50));
            assertTrue(keys.contains("com.acme.shop.web.OrderController#createOrder(String,double)"), "keys=" + keys);
        }

        // 删除 util/Ids.java：文件与符号移除，v0.8.46 起定向重解析其未变调用方 OrderService（1 个文件）使未解析引用同步入册
        Files.delete(repo.resolve("src/main/java/com/acme/shop/util/Ids.java"));
        IndexResult fourth = indexer.index(repo, db, false);
        assertEquals(1, fourth.filesRemoved());
        assertEquals(1, fourth.filesIndexed(), "调用方 OrderService 被定向重解析，其余未变文件仍跳过: " + fourth);
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            assertEquals(9, store.stats().files());
            assertEquals(0, store.stats().danglingEdges());
            assertTrue(store.findByKeys(List.of("com.acme.shop.util.Ids")).isEmpty());
        }

        long incUnresolvedAfterDelete;
        try (Database d = Database.open(db)) {
            incUnresolvedAfterDelete = new GraphStore(d).stats().unresolvedRefs();
        }
        // 全量重建：忽略哈希，全部重解析
        IndexResult full = indexer.index(repo, db, true);
        try (Database d = Database.open(db)) {
            assertEquals(incUnresolvedAfterDelete, new GraphStore(d).stats().unresolvedRefs(),
                    "删除符号后的增量未解析引用总数必须与全量重建一致（v0.8.46）");
        }
        assertEquals(9, full.filesIndexed());
        assertEquals(0, full.filesUnchanged());
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            assertEquals(0, store.stats().danglingEdges());
            assertEquals(full.symbols(), store.stats().symbols());
        }
    }

    @Test
    void parseFailureIsRecordedAndDoesNotAbortIndexing() throws Exception {
        Path repo = tmp.resolve("broken");
        copyDir(FIXTURE, repo, ".codegraph");
        Files.writeString(repo.resolve("src/main/java/com/acme/shop/Broken.java"),
                "package com.acme.shop; public class Broken { void oops( { }", StandardCharsets.UTF_8);
        Path db = tmp.resolve("graph.db");
        IndexResult r = new ProjectIndexer().index(repo, db, false);
        assertEquals(1, r.parseFailures());
        assertEquals(10, r.filesIndexed());
        assertTrue(r.filesScanned() == 11);

        // 第二次不再重试同一坏文件
        IndexResult again = new ProjectIndexer().index(repo, db, false);
        assertEquals(0, again.parseFailures());
        assertEquals(11, again.filesUnchanged());
    }

    @Test
    void parseFailureRemovesStaleSymbolsOfPreviouslyIndexedFile() throws Exception {
        Path repo = tmp.resolve("broken-after-ok");
        copyDir(FIXTURE, repo, ".codegraph");
        Path db = tmp.resolve("graph-broken.db");
        ProjectIndexer indexer = new ProjectIndexer();
        IndexResult first = indexer.index(repo, db, false);
        assertEquals(0, first.parseFailures());

        Path service = repo.resolve("src/main/java/com/acme/shop/service/OrderService.java");
        String original = Files.readString(service, StandardCharsets.UTF_8);
        Files.writeString(service, "package com.acme.shop.service; public class OrderService { void oops( { }", StandardCharsets.UTF_8);
        IndexResult broken = indexer.index(repo, db, false);
        // v0.8.29：正常→失败会触发一次全量重建，保证未变文件重新解析（旧边被清理并记录未解析引用）
        assertEquals(1, broken.parseFailures());
        assertEquals(9, broken.filesIndexed());
        assertEquals(0, broken.filesUnchanged());
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            assertTrue(store.findByKeys(List.of("com.acme.shop.service.OrderService")).isEmpty(),
                    "解析失败文件的旧符号应被清理");
            assertEquals(0, store.stats().danglingEdges());
        }
        // 修复语法错误：失败→恢复同样触发全量重建，未变调用方到 OrderService 的边应恢复
        Files.writeString(service, original, StandardCharsets.UTF_8);
        IndexResult fixed = indexer.index(repo, db, false);
        assertEquals(0, fixed.parseFailures());
        assertEquals(10, fixed.filesIndexed());
        assertEquals(0, fixed.filesUnchanged());
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), db.toString());
            Set<String> callers = callerKeys(svc.callers("OrderService#placeOrder", 1, 50));
            assertTrue(callers.contains("com.acme.shop.web.OrderController#createOrder(String,double)"),
                    "恢复后调用边应重建: callers=" + callers);
        }
        IndexResult again = indexer.index(repo, db, false);
        assertEquals(0, again.parseFailures());
        assertEquals(10, again.filesUnchanged());
    }

    @Test
    void edgesCarryTierResolverAndUnresolvedRefsAreRecorded() throws Exception {
        Path db = tmp.resolve("tier.db");
        // fast 模式：保留 P0-1 的启发式口径（EXACT 仅继承/实现；调用多为 INFERRED/HEURISTIC/NAME_ONLY）
        IndexResult r = new ProjectIndexer().index(FIXTURE, db, false, ResolverMode.FAST, List.of());
        assertTrue(r.unresolvedRefs() > 0, "unresolvedRefs=" + r.unresolvedRefs());

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            GraphStore.Stats st = store.stats();
            // 每个边都有 tier，且各 tier 数量之和等于边总数
            assertEquals(st.edges(), st.edgesByTier().values().stream().mapToInt(Integer::intValue).sum(),
                    st.edgesByTier().toString());
            assertTrue(st.edgesByTier().getOrDefault("EXACT", 0) >= 1, st.edgesByTier().toString());
            assertTrue(st.edgesByTier().getOrDefault("INFERRED", 0) >= 1, st.edgesByTier().toString());

            // 未解析引用按原因分类入库
            assertTrue(st.unresolvedRefs() > 0, "unresolvedRefs=" + st.unresolvedRefs());
            assertTrue(st.unresolvedByReason().containsKey("TYPE_NOT_IN_GRAPH"), st.unresolvedByReason().toString());

            // 调用边带 resolver=java-ast 且 tier 非空
            List<com.codegraph.model.Edge> out = store.findEdgesFrom(
                    List.of("com.acme.shop.service.PricingCalculator#calculate(Order)"),
                    java.util.EnumSet.allOf(com.codegraph.model.EdgeKind.class));
            assertFalse(out.isEmpty());
            for (com.codegraph.model.Edge e : out) {
                assertEquals("java-ast", e.resolver());
                assertTrue(e.tier() != null);
            }

            // 继承/实现边（声明级事实）→ EXACT
            List<com.codegraph.model.Edge> impl = store.findEdgesTo(
                    List.of("com.acme.shop.repo.OrderRepository"),
                    java.util.EnumSet.of(com.codegraph.model.EdgeKind.IMPLEMENTS));
            assertFalse(impl.isEmpty());
            assertTrue(impl.stream().allMatch(e -> e.tier() == com.codegraph.model.EdgeTier.EXACT), impl.toString());

            // meta：indexed_at（ISO-8601）、resolver_mode、schema_version
            assertTrue(store.getMeta(ProjectIndexer.META_INDEXED_AT).orElse("").contains("T"),
                    store.getMeta(ProjectIndexer.META_INDEXED_AT).orElse(""));
            assertEquals("fast", store.getMeta(ProjectIndexer.META_RESOLVER_MODE).orElse(""));
            // files.mtime 已记录
            assertTrue(store.loadFiles().values().stream().allMatch(f -> f.mtime() > 0));
        }
    }

    @Test
    void oldSchemaV1DatabaseMigratesAutomatically() throws Exception {
        Path dbFile = tmp.resolve("v1.db");
        // 手工建一个 v1 结构（没有 tier/resolver/mtime/parse_ok/unresolved_refs）
        try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
             var st = c.createStatement()) {
            st.execute("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
            st.execute("CREATE TABLE files (id INTEGER PRIMARY KEY AUTOINCREMENT, path TEXT NOT NULL UNIQUE, package_name TEXT, "
                    + "content_hash TEXT NOT NULL, size_bytes INTEGER NOT NULL DEFAULT 0, line_count INTEGER NOT NULL DEFAULT 0, "
                    + "is_test INTEGER NOT NULL DEFAULT 0, indexed_at INTEGER NOT NULL DEFAULT 0)");
            st.execute("CREATE TABLE symbols (id INTEGER PRIMARY KEY AUTOINCREMENT, symbol_key TEXT NOT NULL UNIQUE, kind TEXT NOT NULL, "
                    + "name TEXT NOT NULL, qualified_name TEXT NOT NULL, parent_key TEXT, file_path TEXT NOT NULL, start_line INTEGER NOT NULL, "
                    + "end_line INTEGER NOT NULL, signature TEXT, return_type TEXT, is_test INTEGER NOT NULL DEFAULT 0, modifiers TEXT, javadoc TEXT)");
            st.execute("CREATE TABLE edges (id INTEGER PRIMARY KEY AUTOINCREMENT, src_key TEXT NOT NULL, dst_key TEXT NOT NULL, "
                    + "kind TEXT NOT NULL, line INTEGER NOT NULL DEFAULT 0, confidence REAL NOT NULL DEFAULT 1.0, file_path TEXT NOT NULL DEFAULT '')");
            st.execute("CREATE UNIQUE INDEX ux_edges ON edges(src_key, dst_key, kind, line)");
            st.execute("INSERT INTO meta(key, value) VALUES('schema_version', '1')");
            st.execute("INSERT INTO edges(src_key, dst_key, kind, line, confidence, file_path) VALUES('A', 'B', 'EXTENDS', 1, 1.0, 'A.java')");
            st.execute("INSERT INTO edges(src_key, dst_key, kind, line, confidence, file_path) VALUES('A#m()', 'B#n()', 'CALLS', 2, 0.8, 'A.java')");
            st.execute("INSERT INTO edges(src_key, dst_key, kind, line, confidence, file_path) VALUES('A#x()', 'C#y()', 'CALLS', 3, 0.3, 'A.java')");
            st.execute("INSERT INTO files(path, package_name, content_hash) VALUES('A.java', '', 'h1')");
        }
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            assertEquals("5", store.getMeta("schema_version").orElse(""));
            assertTrue(store.allCoverage().isEmpty(), "v4 迁移后应存在 coverage_methods 表");
            GraphStore.Stats st = store.stats();
            assertEquals(3, st.edges());
            assertEquals(1, st.edgesByTier().get("EXACT"), st.edgesByTier().toString());
            assertEquals(1, st.edgesByTier().get("INFERRED"), st.edgesByTier().toString());
            assertEquals(1, st.edgesByTier().get("NAME_ONLY"), st.edgesByTier().toString());
            assertEquals(0, st.unresolvedRefs());
            assertEquals(0, st.parseFailures());
            List<com.codegraph.model.Edge> fromA = store.findEdgesFrom(List.of("A"),
                    java.util.EnumSet.of(com.codegraph.model.EdgeKind.EXTENDS));
            assertEquals(1, fromA.size());
            assertEquals(com.codegraph.model.EdgeTier.EXACT, fromA.get(0).tier());
            assertEquals("java-ast", fromA.get(0).resolver());
            // 迁移后 loadFiles 能读到新列默认值
            assertTrue(store.loadFiles().get("A.java").mtime() == 0);
        }
    }

    @Test
    void gitMetadataIsRecordedWhenRepoIsGit() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(gitAvailable(), "git 不可用，跳过 git 元数据测试");
        Path repo = tmp.resolve("gitrepo");
        copyDir(FIXTURE, repo, ".codegraph");
        runGit(repo, "init", "-q");
        runGit(repo, "config", "user.email", "test@example.com");
        runGit(repo, "config", "user.name", "codegraph-test");
        runGit(repo, "add", "-A");
        runGit(repo, "commit", "-q", "-m", "init");

        Path db = tmp.resolve("git.db");
        ProjectIndexer indexer = new ProjectIndexer();
        indexer.index(repo, db, false);
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            String commit = store.getMeta(ProjectIndexer.META_GIT_COMMIT).orElse("");
            assertTrue(commit.matches("[0-9a-fA-F]{7,40}"), "commit=" + commit);
            assertEquals("false", store.getMeta(ProjectIndexer.META_GIT_DIRTY).orElse(""));
            // 未跟踪文件（例如 .codegraph 之外的产物）不把工作区标脏
            Files.writeString(repo.resolve("notes.tmp"), "untracked", StandardCharsets.UTF_8);
            indexer.index(repo, db, false);
            assertEquals("false", store.getMeta(ProjectIndexer.META_GIT_DIRTY).orElse(""));
        }
        // 修改已跟踪文件（未提交）→ 重新索引后 dirty=true
        Path target = repo.resolve("src/main/java/com/acme/shop/util/Ids.java");
        Files.writeString(target, Files.readString(target, StandardCharsets.UTF_8) + "\n// changed\n", StandardCharsets.UTF_8);
        indexer.index(repo, db, false);
        try (Database d = Database.open(db)) {
            assertEquals("true", new GraphStore(d).getMeta(ProjectIndexer.META_GIT_DIRTY).orElse(""));
        }
    }

    // ------------------------------------------------------------------ helpers

    private static boolean gitAvailable() {
        try {
            Process p = new ProcessBuilder("git", "--version").redirectErrorStream(true).start();
            return p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static void runGit(Path dir, String... args) throws Exception {
        java.util.List<String> cmd = new java.util.ArrayList<>();
        cmd.add("git");
        cmd.addAll(java.util.Arrays.asList(args));
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS), "git 超时");
        assertEquals(0, p.exitValue(), "git " + String.join(" ", args) + " 失败: " + out);
    }

    @SuppressWarnings("unchecked")
    static Set<String> callerKeys(Map<String, Object> result) {
        List<Map<String, Object>> callers = (List<Map<String, Object>>) result.get("callers");
        return callers.stream()
                .map(m -> String.valueOf(((Map<String, Object>) m.get("symbol")).get("key")))
                .collect(Collectors.toSet());
    }

    static void copyDir(Path from, Path to, String... skipNames) throws IOException {
        Set<String> skip = Set.of(skipNames);
        try (Stream<Path> walk = Files.walk(from)) {
            for (Path p : walk.toList()) {
                Path rel = from.relativize(p);
                boolean skipped = false;
                for (int i = 0; i < rel.getNameCount(); i++) {
                    if (skip.contains(rel.getName(i).toString())) {
                        skipped = true;
                        break;
                    }
                }
                if (skipped) {
                    continue;
                }
                Path target = to.resolve(rel.toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }
}
