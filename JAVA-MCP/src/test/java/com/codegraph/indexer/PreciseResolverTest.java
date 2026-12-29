package com.codegraph.indexer;

import com.codegraph.graph.Database;
import com.codegraph.graph.GraphStore;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.IndexResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P2 精确解析模式测试：{@code --resolver jdt}（Eclipse JDT 绑定解析）与 {@code --resolver scip}
 * （导入 scip-java 产出的 index.scip），以及 SCIP 文件缺失/损坏时的自动回退。
 *
 * <p>说明：{@code scipResolverUsesIndexFile} 用基线图谱的 CALLS 边按 scip.proto 合成 index.scip，便于精确断言格式；
 * {@code realScipJavaIndexProducesExactGraph} 用真实 scip-java 0.12.3（内嵌 semanticdb-javac 插件编译 + index-semanticdb）
 * 对 fixtures/shop 生成的 {@code src/test/resources/scip/shop-index.scip}（含反引号转义构造器符号 `` `<init>` ``、
 * 多类型引用点、JUnit 外部符号），覆盖与真实工具产物的兼容性。
 */
class PreciseResolverTest {

    private static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();

    @Test
    void jdtResolverProducesExactEdges() throws Exception {
        Path db = Files.createTempDirectory("cg-jdt-test").resolve("graph.db");
        IndexResult r = new ProjectIndexer().index(FIXTURE, db, true, ResolverMode.JDT, List.of(), null);
        assertEquals("jdt", r.resolverMode());
        assertEquals(53, r.edges(), "样例仓库应为 53 条边（含 2 条分发边）");
        assertEquals("eclipse-jdt", r.preciseInfo().get("tool"), r.preciseInfo().toString());
        assertTrue(((Number) r.preciseInfo().get("callFacts")).intValue() > 0, r.preciseInfo().toString());
        assertTrue(((Number) r.preciseInfo().get("parsedFiles")).intValue() > 0, r.preciseInfo().toString());

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            GraphStore.Stats st = store.stats();
            assertEquals(53, st.edges());
            assertEquals(53, st.edgesByTier().get("EXACT"), st.edgesByTier().toString());
            int jdtEdges = st.edgesByResolver().getOrDefault(Edge.RESOLVER_JDT, 0);
            int solverEdges = st.edgesByResolver().getOrDefault(Edge.RESOLVER_SYMBOL_SOLVER, 0);
            assertTrue(jdtEdges > 0, "应有 jdt 解析的边: " + st.edgesByResolver());
            assertEquals(53, jdtEdges + solverEdges, st.edgesByResolver().toString());
            assertEquals("jdt", store.getMeta("resolver_mode").orElse(""));
            assertTrue(st.unresolvedRefs() <= 3, "JDT 模式下未解析引用应很少，实际 " + st.unresolvedRefs());
        }
    }

    @Test
    void jdtDisambiguatesOverloadedConstructorsByParamTypes() throws Exception {
        Path tmp = Files.createTempDirectory("cg-jdt-ctor");
        Path repo = tmp.resolve("overload");
        Files.createDirectories(repo.resolve("src/demo"));
        Files.writeString(repo.resolve("src/demo/Overload.java"), """
                package demo;

                public class Overload {
                    public Overload(int x) { }
                    public Overload(String s) { }
                    public Overload(long x) { }
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(repo.resolve("src/demo/Use.java"), """
                package demo;

                public class Use {
                    public String m() {
                        Overload a = new Overload("s");
                        Overload b = new Overload(1);
                        return a + "" + b;
                    }
                }
                """, StandardCharsets.UTF_8);
        Path db = tmp.resolve("graph.db");
        IndexResult r = new ProjectIndexer().index(repo, db, false, ResolverMode.JDT, List.of(), null);
        assertEquals("jdt", r.resolverMode());
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            List<String> dst = new ArrayList<>();
            for (Edge e : store.findEdgesFrom(List.of("demo.Use#m()"), java.util.EnumSet.of(EdgeKind.CALLS))) {
                dst.add(e.dstKey());
                assertEquals(1.0, e.confidence(), 1e-9, e.toString());
            }
            assertTrue(dst.contains("demo.Overload#<init>(String)"), dst.toString());
            assertTrue(dst.contains("demo.Overload#<init>(int)"), dst.toString());
            assertFalse(dst.contains("demo.Overload"), "构造器重载应消歧到具体 <init>，不应回退到类型节点: " + dst);
        }
    }

    @Test
    void scipResolverUsesIndexFile() throws Exception {
        Path tmp = Files.createTempDirectory("cg-scip-test");
        Path baseDb = tmp.resolve("base.db");
        // 1) 先跑基线 auto 图谱，用其 CALLS 边合成 index.scip（文档/occurrence 与真实 scip-java 同一 protobuf 结构）
        new ProjectIndexer().index(FIXTURE, baseDb, true, ResolverMode.AUTO, List.of(), null);
        byte[] scip;
        int callEdges;
        try (Database d = Database.open(baseDb)) {
            GraphStore store = new GraphStore(d);
            List<Edge> calls = store.edgesByKind(EdgeKind.CALLS);
            callEdges = calls.size();
            scip = buildScip(calls);
        }
        Path scipFile = tmp.resolve("index.scip");
        Files.write(scipFile, scip);

        // 2) 用 scip 模式重建图谱（显式 --scip 路径）
        Path db2 = tmp.resolve("scip.db");
        IndexResult r = new ProjectIndexer().index(FIXTURE, db2, true, ResolverMode.SCIP, List.of(), scipFile);
        assertEquals("scip", r.resolverMode());
        assertEquals(53, r.edges());
        assertEquals("scip", r.preciseInfo().get("tool"), r.preciseInfo().toString());
        assertTrue(((Number) r.preciseInfo().get("documents")).intValue() > 0, r.preciseInfo().toString());
        assertTrue(((Number) r.preciseInfo().get("callFacts")).intValue() > 0, r.preciseInfo().toString());
        try (Database d = Database.open(db2)) {
            GraphStore store = new GraphStore(d);
            GraphStore.Stats st = store.stats();
            assertEquals(53, st.edges());
            assertEquals(53, st.edgesByTier().get("EXACT"), st.edgesByTier().toString());
            int scipEdges = st.edgesByResolver().getOrDefault(Edge.RESOLVER_SCIP, 0);
            int solverEdges = st.edgesByResolver().getOrDefault(Edge.RESOLVER_SYMBOL_SOLVER, 0);
            assertTrue(scipEdges > 0, "应有 scip 解析的边: " + st.edgesByResolver());
            assertEquals(53, scipEdges + solverEdges, st.edgesByResolver().toString());
            assertEquals("scip", store.getMeta("resolver_mode").orElse(""));
            assertEquals(scipFile.toAbsolutePath().normalize().toString().replace('\\', '/'),
                    store.getMeta(ProjectIndexer.META_SCIP_FILE).orElse(""));
            assertTrue(callEdges > 0);
        }
    }

    @Test
    void scipIndexChangeTriggersFullRebuildAndFullKeepsStoredFile() throws Exception {
        // 回归（v0.8.6）：SCIP 索引路径/内容变化后未变文件保留旧 SCIP 边；--full 未传 --scip 时忽略库中记录回退 auto
        Path tmp = Files.createTempDirectory("cg-scip-change");
        Path baseDb = tmp.resolve("base.db");
        new ProjectIndexer().index(FIXTURE, baseDb, true, ResolverMode.AUTO, List.of(), null);
        byte[] scip;
        try (Database d = Database.open(baseDb)) {
            GraphStore store = new GraphStore(d);
            scip = buildScip(store.edgesByKind(EdgeKind.CALLS));
        }
        Path scipA = tmp.resolve("a.scip");
        Files.write(scipA, scip);
        Path db = tmp.resolve("graph.db");
        ProjectIndexer indexer = new ProjectIndexer();
        IndexResult first = indexer.index(FIXTURE, db, true, ResolverMode.SCIP, List.of(), scipA);
        assertEquals("scip", first.resolverMode(), first.preciseInfo().toString());

        // 同一 SCIP 文件再次增量索引：文件未变，不重建
        IndexResult same = indexer.index(FIXTURE, db, false, ResolverMode.SCIP, List.of(), scipA);
        assertEquals(0, same.filesIndexed(), same.toString());
        assertEquals(10, same.filesUnchanged(), same.toString());
        assertEquals("scip", same.resolverMode(), same.preciseInfo().toString());

        // 切换 --scip 文件：路径变化应触发全量重建，未变文件也要用新索引重算边
        Path scipB = tmp.resolve("b.scip");
        Files.copy(scipA, scipB);
        IndexResult switched = indexer.index(FIXTURE, db, false, ResolverMode.SCIP, List.of(), scipB);
        assertEquals(0, switched.filesUnchanged(), "SCIP 路径变化应触发全量重建: " + switched);
        assertEquals(10, switched.filesIndexed(), switched.toString());
        assertEquals("scip", switched.resolverMode(), switched.preciseInfo().toString());
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            assertEquals(scipB.toAbsolutePath().normalize().toString().replace('\\', '/'),
                    store.getMeta(ProjectIndexer.META_SCIP_FILE).orElse(""));
            assertTrue(store.getMeta(ProjectIndexer.META_SCIP_SIG).isPresent());
        }

        // --full 且未传 --scip：沿用库中记录的 SCIP 文件，不应回退 <repo>/index.scip → auto
        IndexResult fullNoArg = indexer.index(FIXTURE, db, true, ResolverMode.SCIP, List.of(), null);
        assertEquals("scip", fullNoArg.resolverMode(), "全量重建应沿用库中 SCIP 文件: " + fullNoArg.preciseInfo());

        // 同一路径 SCIP 内容更新（mtime 变化）：增量也应触发全量重建
        Files.setLastModifiedTime(scipB, FileTime.fromMillis(Files.getLastModifiedTime(scipB).toMillis() + 2000));
        IndexResult regen = indexer.index(FIXTURE, db, false, ResolverMode.SCIP, List.of(), null);
        assertEquals(0, regen.filesUnchanged(), "SCIP 内容更新应触发全量重建: " + regen);
        assertEquals(10, regen.filesIndexed(), regen.toString());
        assertEquals("scip", regen.resolverMode(), regen.preciseInfo().toString());
    }

    @Test
    void realScipJavaIndexProducesExactGraph() throws Exception {
        Path scip = Path.of("src", "test", "resources", "scip", "shop-index.scip").toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(scip), "缺少真实 scip-java 夹具: " + scip);
        Path db = Files.createTempDirectory("cg-scip-real").resolve("graph.db");
        IndexResult r = new ProjectIndexer().index(FIXTURE, db, true, ResolverMode.SCIP, List.of(), scip);
        assertEquals("scip", r.resolverMode(), r.preciseInfo().toString());
        assertEquals(53, r.edges(), "真实 SCIP 索引下样例仓库仍应为 53 条边");
        assertEquals("scip", r.preciseInfo().get("tool"), r.preciseInfo().toString());
        assertEquals(10, ((Number) r.preciseInfo().get("documents")).intValue(), r.preciseInfo().toString());
        assertTrue(((Number) r.preciseInfo().get("callFacts")).intValue() >= 50, r.preciseInfo().toString());
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            GraphStore.Stats st = store.stats();
            assertEquals(53, st.edges());
            assertEquals(53, st.edgesByTier().get("EXACT"), st.edgesByTier().toString());
            // 真实 scip-java 对 JUnit 断言也产出外部符号 occurrence → EXTERNAL 忽略；未解析应为 0
            assertEquals(0, st.unresolvedRefs(), "未解析: " + st.unresolvedByReason());
            int scipEdges = st.edgesByResolver().getOrDefault(Edge.RESOLVER_SCIP, 0);
            assertEquals(29, scipEdges, "样例仓库 29 条调用边应全部来自 SCIP: " + st.edgesByResolver());
            // 断言关键调用边（含构造器 `` `<init>` `` 符号与多行/同行嵌套构造）
            List<Edge> calls = store.findEdgesFrom(
                    List.of("com.acme.shop.service.OrderServiceTest#shouldPlaceOrder()"),
                    java.util.EnumSet.of(EdgeKind.CALLS));
            assertTrue(calls.stream().anyMatch(e -> e.dstKey().equals("com.acme.shop.service.OrderService#placeOrder(String,double)")
                    && e.resolver().equals(Edge.RESOLVER_SCIP)), calls.toString());
            assertTrue(calls.stream().anyMatch(e -> e.dstKey().equals("com.acme.shop.service.NotificationSender")
                    && e.resolver().equals(Edge.RESOLVER_SCIP)), calls.toString());
            assertTrue(calls.stream().anyMatch(e -> e.dstKey().equals("com.acme.shop.service.OrderService#<init>(OrderRepository,PricingCalculator,NotificationSender)")
                    && e.resolver().equals(Edge.RESOLVER_SCIP)), calls.toString());
        }
    }

    @Test
    void scipFallbackWhenFileMissingOrCorrupt() throws Exception {
        Path tmp = Files.createTempDirectory("cg-scip-fallback");
        // 缺失文件 → 回退 auto 并在 precise 里记 fallback
        Path db1 = tmp.resolve("missing.db");
        IndexResult missing = new ProjectIndexer().index(FIXTURE, db1, true, ResolverMode.SCIP, List.of(),
                tmp.resolve("no-such-index.scip"));
        assertEquals("auto", missing.resolverMode(), "SCIP 缺失应回退 auto");
        assertEquals(53, missing.edges());
        String fb = String.valueOf(missing.preciseInfo().get("fallback"));
        assertTrue(fb.startsWith("scip-unavailable"), fb);
        try (Database d = Database.open(db1)) {
            GraphStore store = new GraphStore(d);
            assertEquals("auto", store.getMeta("resolver_mode").orElse(""));
            assertEquals(53, store.stats().edgesByTier().get("EXACT").intValue());
        }

        // 损坏文件 → 回退 auto
        Path corrupt = tmp.resolve("corrupt.scip");
        Files.writeString(corrupt, "this-is-not-protobuf-wire-format", StandardCharsets.UTF_8);
        Path db2 = tmp.resolve("corrupt.db");
        IndexResult bad = new ProjectIndexer().index(FIXTURE, db2, true, ResolverMode.SCIP, List.of(), corrupt);
        assertEquals("auto", bad.resolverMode());
        assertTrue(String.valueOf(bad.preciseInfo().get("fallback")).startsWith("scip-unavailable"), bad.preciseInfo().toString());
    }

    @Test
    void resolverModeParsesPreciseValues() {
        assertEquals(ResolverMode.JDT, ResolverMode.parse("jdt"));
        assertEquals(ResolverMode.SCIP, ResolverMode.parse("SCIP"));
        assertTrue(ResolverMode.JDT.isPrecise());
        assertTrue(ResolverMode.SCIP.isPrecise());
        assertFalse(ResolverMode.AUTO.isPrecise());
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> ResolverMode.parse("jdtx"));
        assertTrue(ex.getMessage().contains("jdt|scip"), ex.getMessage());
    }

    @Test
    void scipSymbolDescriptorParsing() {
        ScipResolver.Sym method = ScipResolver.parseSymbol("semanticdb maven . . com/acme/shop/service/OrderService#placeOrder().");
        assertNotNull(method);
        assertEquals("com.acme.shop.service.OrderService", method.ownerFqn());
        assertEquals("placeOrder", method.name());
        assertFalse(method.type());
        assertFalse(method.ctor());

        ScipResolver.Sym ctor = ScipResolver.parseSymbol("semanticdb maven . . com/acme/shop/service/OrderService#<init>().");
        assertNotNull(ctor);
        assertEquals("<init>", ctor.name());
        assertTrue(ctor.ctor());

        ScipResolver.Sym type = ScipResolver.parseSymbol("semanticdb maven . . com/acme/shop/model/Order#");
        assertNotNull(type);
        assertEquals("com.acme.shop.model.Order", type.ownerFqn());
        assertTrue(type.type());

        // 真实 scip-java 0.12.3 的写法：构造器反引号转义、重载消歧符 (+N)、字段反引号
        ScipResolver.Sym realCtor = ScipResolver.parseSymbol(
                "semanticdb maven . . com/acme/shop/service/OrderService#`<init>`().");
        assertNotNull(realCtor);
        assertEquals("com.acme.shop.service.OrderService", realCtor.ownerFqn());
        assertEquals("<init>", realCtor.name());
        assertTrue(realCtor.ctor());

        ScipResolver.Sym overloaded = ScipResolver.parseSymbol(
                "semanticdb maven . . org/junit/jupiter/api/Assertions#assertEquals(+90).");
        assertNotNull(overloaded);
        assertEquals("org.junit.jupiter.api.Assertions", overloaded.ownerFqn());
        assertEquals("assertEquals", overloaded.name());
        assertFalse(overloaded.ctor());

        ScipResolver.Sym realField = ScipResolver.parseSymbol(
                "semanticdb maven . . com/acme/shop/model/Order#`status`.");
        assertNotNull(realField);
        assertEquals("status", realField.name());
        assertTrue(realField.field());

        ScipResolver.Sym nested = ScipResolver.parseSymbol("semanticdb maven . . com/acme/Outer$Inner#m().");
        assertNotNull(nested);
        assertEquals("com.acme.Outer$Inner", nested.ownerFqn());
        assertEquals("m", nested.name());

        assertEquals(null, ScipResolver.parseSymbol("local 42"));
        assertEquals(null, ScipResolver.parseSymbol("bad"));
    }

    // ------------------------------------------------------------------ 合成 SCIP（仅测试用）

    private static String descriptor(String key) {
        int hash = key.indexOf('#');
        if (hash < 0) {
            return key.replace('.', '/') + "#";
        }
        String owner = key.substring(0, hash).replace('.', '/');
        String member = key.substring(hash + 1);
        int paren = member.indexOf('(');
        String name = paren >= 0 ? member.substring(0, paren) : member;
        if ("<init>".equals(name)) {
            return owner + "#<init>().";
        }
        return owner + "#" + name + "().";
    }

    private static byte[] buildScip(List<Edge> calls) {
        Map<String, List<Edge>> byFile = new LinkedHashMap<>();
        for (Edge e : calls) {
            byFile.computeIfAbsent(e.filePath(), k -> new ArrayList<>()).add(e);
        }
        ByteArrayOutputStream index = new ByteArrayOutputStream();
        for (Map.Entry<String, List<Edge>> en : byFile.entrySet()) {
            List<Edge> es = new ArrayList<>(en.getValue());
            es.sort(Comparator.comparingInt(Edge::line)); // 稳定排序：同一行保持插入（源码）顺序
            ByteArrayOutputStream doc = new ByteArrayOutputStream();
            Pb.str(doc, 1, en.getKey());
            Pb.str(doc, 4, "java");
            for (Edge e : es) {
                ByteArrayOutputStream occ = new ByteArrayOutputStream();
                ByteArrayOutputStream range = new ByteArrayOutputStream();
                Pb.varint(range, e.line() - 1);
                Pb.varint(range, 0);
                Pb.varint(range, 1);
                Pb.bytes(occ, 1, range.toByteArray());
                Pb.str(occ, 2, "semanticdb maven . . " + descriptor(e.dstKey()));
                Pb.varintField(occ, 3, 0);
                Pb.bytes(doc, 2, occ.toByteArray());
            }
            Pb.bytes(index, 2, doc.toByteArray());
        }
        return index.toByteArray();
    }

    /** 最小 protobuf 编码器（测试用）。 */
    private static final class Pb {
        static void varint(ByteArrayOutputStream out, long v) {
            while ((v & ~0x7FL) != 0) {
                out.write((int) ((v & 0x7F) | 0x80));
                v >>>= 7;
            }
            out.write((int) v);
        }

        static void bytes(ByteArrayOutputStream out, int field, byte[] data) {
            varint(out, (long) ((field << 3) | 2));
            varint(out, data.length);
            out.writeBytes(data);
        }

        static void str(ByteArrayOutputStream out, int field, String s) {
            bytes(out, field, s.getBytes(StandardCharsets.UTF_8));
        }

        static void varintField(ByteArrayOutputStream out, int field, long v) {
            varint(out, field << 3);
            varint(out, v);
        }
    }
}
