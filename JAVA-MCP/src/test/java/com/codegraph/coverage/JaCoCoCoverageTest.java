package com.codegraph.coverage;

import com.codegraph.graph.Database;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.indexer.ProjectIndexer;
import com.codegraph.model.CoverageRecord;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** P2：JaCoCo XML 解析、符号映射、覆盖率驱动 affected-tests / shadow / 落库（基于 fixtures/shop）。 */
class JaCoCoCoverageTest {

    private static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();
    private static final Path COV_DIR = Path.of("src", "test", "resources", "jacoco").toAbsolutePath().normalize();
    private static final Path AGGREGATE_XML = COV_DIR.resolve("jacoco.xml");
    private static final Path PER_TEST_DIR = COV_DIR.resolve("per-test");

    private static Database db;
    private static GraphQueryService svc;
    private static GraphStore store;

    @BeforeAll
    static void setUp() throws Exception {
        Path dbFile = Files.createTempDirectory("cg-cov-test").resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, dbFile, false);
        db = Database.open(dbFile);
        store = new GraphStore(db);
        svc = new GraphQueryService(store, dbFile.toString());
    }

    @AfterAll
    static void tearDown() {
        if (db != null) {
            db.close();
        }
    }

    // ------------------------------------------------------------------ 解析与映射

    @Test
    void parsesJacocoXmlWithDoctypeAndCounters() {
        JaCoCoXml.Report r = JaCoCoXml.parse(AGGREGATE_XML);
        assertEquals("shop", r.name());
        assertEquals(List.of("cli"), r.sessions(), "<sessioninfo id> 应被解析进 Report.sessions");
        assertEquals(9, r.classes(), "9 个类（含 1 个图谱外类）");
        assertEquals(19, r.methods());
        assertEquals(17, r.coveredMethods());
        assertTrue(r.lineCovered() > 0 && r.lineMissed() > 0, r.lineCovered() + "/" + r.lineMissed());
        assertThrows(IllegalArgumentException.class, () -> JaCoCoXml.parseString("<not-a-report/>"));
        assertThrows(IllegalArgumentException.class, () -> JaCoCoXml.parseString("not xml at all"));
    }

    @Test
    void gbkAndBomJacocoXmlAreDecoded() throws Exception {
        // 回归（v0.8.35）：JaCoCoXml.parse 此前只按 UTF-8 解码（手工剥离 BOM），GBK 编码的 XML 报告名/会话 id 变成替换符
        String xml = """
                <?xml version="1.0" encoding="GBK" standalone="yes"?>
                <report name="中文报告">
                  <sessioninfo id="会话一"/>
                  <package name="com/acme/shop/model">
                    <class name="com/acme/shop/model/Order" sourcefilename="Order.java">
                      <method name="getCustomerId" desc="()Ljava/lang/String;" line="21">
                        <counter type="INSTRUCTION" missed="0" covered="2"/>
                        <counter type="LINE" missed="0" covered="1"/>
                        <counter type="METHOD" missed="0" covered="1"/>
                      </method>
                    </class>
                  </package>
                </report>
                """;
        Path dir = Files.createTempDirectory("cg-jacoco-enc");
        Path gbk = dir.resolve("gbk.xml");
        Files.write(gbk, xml.getBytes(java.nio.charset.Charset.forName("GBK")));
        JaCoCoXml.Report r = JaCoCoXml.parse(gbk);
        assertEquals("中文报告", r.name(), "GBK 编码的 report name 应正确解码");
        assertEquals(List.of("会话一"), r.sessions(), "GBK 编码的 sessioninfo id 应正确解码");
        assertEquals(1, r.methods(), "方法数应正常解析");

        Path bom = dir.resolve("bom.xml");
        byte[] utf8 = xml.getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[utf8.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(utf8, 0, withBom, 3, utf8.length);
        Files.write(bom, withBom);
        assertEquals("中文报告", JaCoCoXml.parse(bom).name(), "带 UTF-8 BOM 的 XML 应正常解析");
    }

    @Test
    void mapsMethodsToSymbolsByLineAndArity() {
        JaCoCoXml.Report r = JaCoCoXml.parse(AGGREGATE_XML);
        CoverageMapper.Mapped m = CoverageMapper.map(store, r.methodCoverages(), "");
        assertEquals(18, m.records().size(), "19 个方法中 18 个在图谱内");
        assertEquals(1, m.unmatched().size());
        assertEquals("com.acme.external.ExternalUtil", m.unmatched().get(0).className());
        assertEquals(18, m.records().stream().map(CoverageRecord::symbolKey).distinct().count());

        CoverageRecord placeOrder = m.records().stream()
                .filter(x -> x.symbolKey().equals("com.acme.shop.service.OrderService#placeOrder(String,double)"))
                .findFirst().orElseThrow();
        assertTrue(placeOrder.covered());
        assertTrue(placeOrder.methodCovered());
        assertEquals(7, placeOrder.lineCovered());
        assertEquals("line", placeOrder.matchedBy());
        assertTrue(placeOrder.lineRatio() > 0);

        // 构造器 <init> 映射到 CONSTRUCTOR 符号
        CoverageRecord ctor = m.records().stream()
                .filter(x -> x.symbolKey().equals("com.acme.shop.service.OrderService#<init>(OrderRepository,PricingCalculator,NotificationSender)"))
                .findFirst().orElseThrow();
        assertEquals("line", ctor.matchedBy());

        // 未覆盖方法（getCustomerId）也被记录，covered=false
        CoverageRecord missed = m.records().stream()
                .filter(x -> x.symbolKey().equals("com.acme.shop.model.Order#getCustomerId()"))
                .findFirst().orElseThrow();
        assertFalse(missed.covered());
        assertEquals(1, missed.lineMissed());

        // 行号对不上时退回「名字+参数个数」匹配
        JaCoCoXml.MethodCoverage wrongLine = new JaCoCoXml.MethodCoverage(
                "com.acme.shop.service.OrderService", "find", "(Ljava/lang/String;)Lcom/acme/shop/model/Order;",
                999, 1, 1, 5, 0, 0, 0, true);
        CoverageMapper.Mapped fallback = CoverageMapper.map(store, List.of(wrongLine), "");
        assertEquals(1, fallback.records().size());
        assertEquals("com.acme.shop.service.OrderService#find(String)", fallback.records().get(0).symbolKey());
        assertEquals("name+arity", fallback.records().get(0).matchedBy());
    }

    // ------------------------------------------------------------------ affected-tests 无覆盖率

    @Test
    void affectedTestsWithoutCoverageReportsLowConfidenceAndRunAllFallback() {
        Map<String, Object> r = svc.affectedTests("PricingCalculator.calculate", 4, 100, 0, false, true, null, false);
        assertEquals(Boolean.TRUE, r.get("runAllFallback"));
        Map<String, Object> conf = map(r.get("confidence"));
        assertEquals("low", conf.get("level"));
        assertEquals("static-only", conf.get("basis"));
        assertFalse(r.containsKey("coverage"), "无覆盖率输入时不输出 coverage 块");
        List<Map<String, Object>> tests = list(r.get("tests"));
        assertTrue(tests.size() == 2, tests.toString());
        for (Map<String, Object> t : tests) {
            assertEquals("static", t.get("reason"));
            assertNotNull(t.get("why"));
            assertEquals(0.5, ((Number) t.get("confidence")).doubleValue(), 1e-9);
            Map<String, Object> ev = map(t.get("evidence"));
            assertEquals(Boolean.TRUE, ev.get("static"));
            assertEquals(Boolean.FALSE, ev.get("coverage"));
        }
        assertFalse(r.containsKey("shadow"));
        String caveat = String.valueOf(r.get("caveat"));
        assertTrue(caveat.contains("run_all") || caveat.contains("runAllFallback"), caveat);
    }

    // ------------------------------------------------------------------ 聚合覆盖率

    @Test
    void aggregateCoverageMarksTargetCoveredButKeepsTestsStatic() {
        Map<String, Object> r = svc.affectedTests("PricingCalculator.calculate", 4, 100, 0, false, true,
                AGGREGATE_XML.toString(), false);
        Map<String, Object> cov = map(r.get("coverage"));
        assertEquals(Boolean.TRUE, cov.get("provided"));
        assertEquals(Boolean.TRUE, cov.get("aggregate"));
        assertEquals(Boolean.FALSE, cov.get("perTestAttribution"));
        assertEquals(19, ((Number) cov.get("totalMethods")).intValue());
        assertEquals(18, ((Number) cov.get("matchedMethods")).intValue());
        assertEquals(1, ((Number) cov.get("unmatchedMethods")).intValue());
        Map<String, Object> target = map(cov.get("target"));
        assertEquals(Boolean.TRUE, target.get("covered"));
        List<Map<String, Object>> targetMethods = list(target.get("methods"));
        assertTrue(targetMethods.stream().anyMatch(m -> String.valueOf(m.get("symbol")).contains("PricingCalculator#calculate")
                && Boolean.TRUE.equals(m.get("covered"))), targetMethods.toString());
        assertTrue(((Number) cov.get("impactedCoveredCount")).intValue() > 0, cov.toString());
        List<Map<String, Object>> sources = list(cov.get("sources"));
        assertEquals(1, sources.size());
        assertEquals(Boolean.TRUE, sources.get(0).get("aggregate"));

        // 聚合报告无法归因到具体测试：测试仍是 static，但整体置信度提升到 medium，仍保留 runAllFallback
        assertEquals(Boolean.TRUE, r.get("runAllFallback"));
        Map<String, Object> conf = map(r.get("confidence"));
        assertEquals("medium", conf.get("level"));
        assertEquals("static+aggregate-coverage", conf.get("basis"));
        for (Map<String, Object> t : list(r.get("tests"))) {
            assertEquals("static", t.get("reason"));
            assertEquals(Boolean.FALSE, map(t.get("evidence")).get("coverage"));
        }
    }

    // ------------------------------------------------------------------ per-test 覆盖率

    @Test
    void perTestCoverageMarksTestsBothAndClearsRunAllFallback() {
        Map<String, Object> r = svc.affectedTests("PricingCalculator.calculate", 4, 100, 0, false, true,
                PER_TEST_DIR.toString(), true);
        Map<String, Object> cov = map(r.get("coverage"));
        assertEquals(Boolean.TRUE, cov.get("perTestAttribution"));
        assertEquals(3, list(cov.get("sources")).size());
        assertEquals(Boolean.TRUE, map(cov.get("target")).get("covered"));

        List<Map<String, Object>> tests = list(r.get("tests"));
        assertEquals(2, tests.size(), tests.toString());
        Set<String> byReason = tests.stream().map(t -> String.valueOf(t.get("reason")) + ":" + t.get("testMethod"))
                .collect(Collectors.toSet());
        assertEquals(Set.of("both:shouldPlaceOrder", "both:shouldCreateOrder"), byReason);
        for (Map<String, Object> t : tests) {
            Map<String, Object> ev = map(t.get("evidence"));
            assertEquals(Boolean.TRUE, ev.get("static"));
            assertEquals(Boolean.TRUE, ev.get("coverage"));
            assertEquals(0.9, ((Number) t.get("confidence")).doubleValue(), 1e-9);
            assertTrue(String.valueOf(t.get("why")).contains("per-test"), String.valueOf(t.get("why")));
        }
        assertEquals(Boolean.FALSE, r.get("runAllFallback"), "所有建议测试均有 per-test 覆盖率证据 → 可关闭 run_all 回退");
        Map<String, Object> conf = map(r.get("confidence"));
        assertEquals("high", conf.get("level"));
        assertEquals("static+per-test-coverage", conf.get("basis"));

        // shadow：建议集 vs 全量测试（3 个测试方法）差异
        Map<String, Object> shadow = map(r.get("shadow"));
        assertEquals(Boolean.TRUE, shadow.get("enabled"));
        assertEquals(2, ((Number) shadow.get("suggestedCount")).intValue());
        assertEquals(3, ((Number) shadow.get("allCount")).intValue());
        assertEquals(1, ((Number) shadow.get("notSuggestedCount")).intValue());
        List<String> notSuggested = (List<String>) shadow.get("notSuggested");
        assertTrue(notSuggested.get(0).contains("shouldFindOrder"), notSuggested.toString());
        List<Map<String, Object>> allTests = list(shadow.get("allTests"));
        assertEquals(3, allTests.size());
        assertTrue(allTests.stream().anyMatch(m -> Boolean.FALSE.equals(m.get("inSuggested"))
                && String.valueOf(m.get("key")).contains("shouldFindOrder")), allTests.toString());
        assertTrue(list(shadow.get("extraInSuggested")).isEmpty());
    }

    @Test
    void perTestCoverageLeafTargetMarksOnlyRelevantTests() {
        Map<String, Object> r = svc.affectedTests("OrderService.find", 4, 100, 0, false, true,
                PER_TEST_DIR.toString(), false);
        List<Map<String, Object>> tests = list(r.get("tests"));
        assertEquals(1, tests.size(), tests.toString());
        assertEquals("shouldFindOrder", tests.get(0).get("testMethod"));
        assertEquals("both", tests.get(0).get("reason"));
        assertEquals(Boolean.FALSE, r.get("runAllFallback"));
    }

    @Test
    void perTestCoverageDiscoversTestNotStaticallyReachable(@TempDir Path tmp) throws Exception {
        // 目标 getCustomerId 静态无任何调用方；per-test 报告显示 shouldPlaceOrder 覆盖了它（反射/动态调用场景）
        String xml = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <report name="cov-only">
                  <package name="com/acme/shop/model">
                    <class name="com/acme/shop/model/Order" sourcefilename="Order.java">
                      <method name="getCustomerId" desc="()Ljava/lang/String;" line="21">
                        <counter type="INSTRUCTION" missed="0" covered="2"/>
                        <counter type="LINE" missed="0" covered="1"/>
                        <counter type="METHOD" missed="0" covered="1"/>
                      </method>
                    </class>
                  </package>
                </report>
                """;
        Path xmlFile = tmp.resolve("shouldPlaceOrder-cov.xml");
        Files.writeString(xmlFile, xml, StandardCharsets.UTF_8);
        String spec = "OrderServiceTest.shouldPlaceOrder=" + xmlFile;

        // 先确认没有覆盖率时为空（回归）
        Map<String, Object> none = svc.affectedTests("com.acme.shop.model.Order#getCustomerId", 4, 100, 0, false, true, null, false);
        assertTrue(list(none.get("tests")).isEmpty());

        Map<String, Object> r = svc.affectedTests("com.acme.shop.model.Order#getCustomerId", 4, 100, 0, false, true, spec, false);
        List<Map<String, Object>> tests = list(r.get("tests"));
        assertEquals(1, tests.size(), tests.toString());
        Map<String, Object> t = tests.get(0);
        assertEquals("shouldPlaceOrder", t.get("testMethod"));
        assertEquals("coverage", t.get("reason"));
        assertEquals("COVERAGE", t.get("edgeKind"));
        assertEquals(1, ((Number) t.get("distance")).intValue());
        assertEquals("com.acme.shop.model.Order#getCustomerId()", t.get("reachedThrough"));
        Map<String, Object> ev = map(t.get("evidence"));
        assertEquals(Boolean.FALSE, ev.get("static"));
        assertEquals(Boolean.TRUE, ev.get("coverage"));
        assertEquals(0.75, ((Number) t.get("confidence")).doubleValue(), 1e-9);
        @SuppressWarnings("unchecked")
        List<String> via = (List<String>) t.get("via");
        assertEquals("com.acme.shop.service.OrderServiceTest#shouldPlaceOrder()", via.get(0));
        assertEquals("com.acme.shop.model.Order#getCustomerId()", via.get(via.size() - 1));
        assertEquals(Boolean.TRUE, map(r.get("coverage")).get("perTestAttribution"));
        assertEquals(Boolean.FALSE, r.get("runAllFallback"), "唯一测试有 coverage 证据且目标被覆盖");
        assertNotNull(r.get("caveat"));
    }

    @Test
    void importFileRejectsDirectoryWithExplicitMessage(@TempDir Path tmp) throws Exception {
        // v0.8.38：目录（存在但非普通文件）此前报「覆盖率文件不存在」，文案误导；改为显式说明
        Path dir = tmp.resolve("jacoco-dir");
        try {
            java.nio.file.Files.createDirectories(dir);
        } catch (Exception e2) {
            throw new RuntimeException(e2);
        }
        Path dbFile = tmp.resolve("dir.db");
        new ProjectIndexer().index(FIXTURE, dbFile, false);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> {
                    try (Database dd = Database.open(dbFile)) {
                        CoverageLoader.importFile(new GraphStore(dd), dir, "", false);
                    }
                });
        assertTrue(e.getMessage().contains("不存在或不是普通文件"), e.getMessage());
    }

    @Test
    void invalidCoverageSpecFailsFast() {
        assertThrows(IllegalArgumentException.class, () -> svc.affectedTests("PricingCalculator.calculate", 4, 100,
                0, false, true, COV_DIR.resolve("no-such.xml").toString(), false));
    }

    @Test
    void emptyCoverageSpecItemsFailFast() {
        // 回归（v0.8.23）：label= 曾把空路径解析为仓库根目录；"," 仅分隔符曾静默得到空覆盖率
        for (String spec : new String[]{"label=", "label= ", ",", " ; ", "=jacoco.xml"}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> svc.affectedTests("PricingCalculator.calculate", 4, 100, 0, false, true, spec, false), spec);
            assertTrue(e.getMessage().contains("不能为空"), e.getMessage());
        }
    }

    // ------------------------------------------------------------------ 落库 / stored / stats

    @Test
    void coverageImportPersistsAndStoredSpecIsUsable(@TempDir Path tmp) throws Exception {
        Path dbFile = tmp.resolve("cov-import.db");
        new ProjectIndexer().index(FIXTURE, dbFile, false);
        try (Database d = Database.open(dbFile)) {
            GraphStore s = new GraphStore(d);
            GraphQueryService qsvc = new GraphQueryService(s, dbFile.toString());

            Map<String, Object> agg = CoverageLoader.importFile(s, AGGREGATE_XML, "", false);
            assertEquals(Boolean.TRUE, agg.get("aggregate"));
            assertEquals(List.of("cli"), agg.get("sessions"), "导入摘要应披露会话 id");
            assertEquals(18, ((Number) agg.get("matched")).intValue());
            assertEquals(1, ((Number) agg.get("unmatched")).intValue());
            assertEquals(18, ((Number) agg.get("storedRows")).intValue());
            assertEquals(1, list(agg.get("unmatchedSample")).size());

            // 按测试标签导入 per-test：label 解析到测试方法符号 key
            Map<String, Object> pt = CoverageLoader.importFile(s, PER_TEST_DIR.resolve("OrderServiceTest.shouldPlaceOrder.xml"),
                    "OrderServiceTest.shouldPlaceOrder", false);
            assertEquals(Boolean.FALSE, pt.get("aggregate"));
            assertEquals("com.acme.shop.service.OrderServiceTest#shouldPlaceOrder()", pt.get("labelKey"));
            assertEquals(13, ((Number) pt.get("matched")).intValue());
            assertEquals(31, ((Number) pt.get("storedRows")).intValue());

            Map<String, Object> summary = CoverageLoader.storedSummary(s);
            assertEquals(31, ((Number) summary.get("rows")).intValue());
            assertEquals(18, ((Number) summary.get("aggregateRows")).intValue());
            assertEquals(1, ((Number) summary.get("labelCount")).intValue());
            assertEquals(Boolean.TRUE, summary.get("hasAggregate"));

            // stats 披露 testCoverage 块
            Map<String, Object> st = qsvc.stats();
            Map<String, Object> tc = map(st.get("testCoverage"));
            assertEquals(31, ((Number) tc.get("rows")).intValue());
            assertEquals(18, ((Number) tc.get("aggregateRows")).intValue());
            assertEquals(1, ((Number) tc.get("labelCount")).intValue());
            assertTrue(((Number) tc.get("coveredRows")).intValue() > 0);

            // 使用库内覆盖率（spec=""）：shouldPlaceOrder both；shouldCreateOrder 无 per-test 证据仍是 static → 证据不完整 → runAllFallback=true
            Map<String, Object> r = qsvc.affectedTests("PricingCalculator.calculate", 4, 100, 0, false, true, "", false);
            Map<String, String> reasons = list(r.get("tests")).stream()
                    .collect(Collectors.toMap(t -> String.valueOf(t.get("testMethod")), t -> String.valueOf(t.get("reason"))));
            assertEquals("both", reasons.get("shouldPlaceOrder"), reasons.toString());
            assertEquals("static", reasons.get("shouldCreateOrder"), reasons.toString());
            assertEquals(Boolean.TRUE, r.get("runAllFallback"), "存在无 per-test 证据的建议测试 → 证据不完整，回退 run_all");

            // 再导入剩余两个 per-test → 覆盖率完整后可关闭 runAllFallback
            CoverageLoader.importFile(s, PER_TEST_DIR.resolve("OrderControllerTest.shouldCreateOrder.xml"),
                    "OrderControllerTest.shouldCreateOrder", false);
            Map<String, Object> r2 = qsvc.affectedTests("PricingCalculator.calculate", 4, 100, 0, false, true, "@stored", false);
            assertEquals(Boolean.FALSE, r2.get("runAllFallback"));
            assertEquals("high", map(r2.get("confidence")).get("level"));

            // --reset 清空后只剩本次导入
            Map<String, Object> reset = CoverageLoader.importFile(s, AGGREGATE_XML, "", true);
            assertEquals(18, ((Number) reset.get("storedRows")).intValue());
            assertTrue(((Number) CoverageLoader.storedSummary(s).get("labelCount")).intValue() == 0);
            assertEquals(18, s.allCoverage().size());
        }
    }

    @Test
    void pruneDanglingCoverageRemovesRowsForMissingSymbols(@TempDir Path tmp) throws Exception {
        Path dbFile = tmp.resolve("prune.db");
        new ProjectIndexer().index(FIXTURE, dbFile, false);
        try (Database dd = Database.open(dbFile)) {
            GraphStore s = new GraphStore(dd);
            CoverageLoader.importFile(s, AGGREGATE_XML, "", false);
            assertEquals(18, s.allCoverage().size());
            s.replaceCoverage("", List.of(new CoverageRecord("com.acme.gone#x()", "com.acme.gone", "x", "()V", 1,
                    1, 0, 1, 0, 0, 0, true, "", "line")));
            assertEquals(1, s.allCoverage().size());
            assertEquals(1, s.pruneDanglingCoverage());
            assertTrue(s.allCoverage().isEmpty());
        }
    }

    // ------------------------------------------------------------------ helpers

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object o) {
        return (List<Map<String, Object>>) o;
    }
}
