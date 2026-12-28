package com.codegraph.graph;

import com.codegraph.indexer.ProjectIndexer;
import com.codegraph.util.Json;
import com.codegraph.util.TokenBudget;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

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

/** 图谱查询语义测试（基于 fixtures/shop 样例仓库）。 */
class GraphQueryServiceTest {

    private static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();

    private static Database db;
    private static GraphQueryService svc;

    @BeforeAll
    static void setUp() throws Exception {
        Path dbFile = Files.createTempDirectory("cg-query-test").resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, dbFile, false);
        db = Database.open(dbFile);
        svc = new GraphQueryService(new GraphStore(db), dbFile.toString());
    }

    @AfterAll
    static void tearDown() {
        if (db != null) {
            db.close();
        }
    }

    @Test
    void emptyGraphSuggestsIndexInNextSteps() throws Exception {
        Path empty = Files.createTempDirectory("cg-empty-graph");
        Path dbFile = empty.resolve("graph.db");
        new ProjectIndexer().index(empty, dbFile, false);
        try (Database d = Database.open(dbFile)) {
            Map<String, Object> r = new GraphQueryService(new GraphStore(d), dbFile.toString())
                    .explore("anything", 8, true);
            assertTrue(String.valueOf(r.get("hint")).contains("图谱为空"), String.valueOf(r.get("hint")));
            List<?> steps = (List<?>) r.get("nextSteps");
            assertFalse(steps.isEmpty());
            assertTrue(String.valueOf(steps.get(0)).contains("codegraph index"), String.valueOf(steps));
        }
    }

    @Test
    void exploreFindsMethodWithSourceAndRelations() {
        Map<String, Object> r = svc.explore("placeOrder", 5, true);
        List<Map<String, Object>> matches = list(r.get("matches"));
        assertFalse(matches.isEmpty());
        Map<String, Object> top = matches.get(0);
        assertEquals("com.acme.shop.service.OrderService#placeOrder(String,double)", top.get("key"));
        assertEquals("METHOD", top.get("kind"));
        String source = String.valueOf(top.get("source"));
        assertTrue(source.contains("public Order placeOrder"), source);
        assertTrue(source.contains("repository.save(order)"), source);

        List<Map<String, Object>> relations = list(top.get("relations"));
        assertTrue(relations.stream().anyMatch(m -> "in".equals(m.get("direction"))
                && String.valueOf(m.get("key")).contains("OrderController#createOrder")), relations.toString());
        assertTrue(relations.stream().anyMatch(m -> "out".equals(m.get("direction"))
                && String.valueOf(m.get("key")).contains("OrderRepository#save")), relations.toString());
        // 每条关系都带证据层级 tier
        assertTrue(relations.stream().allMatch(m -> m.get("tier") != null), relations.toString());

        // 图谱状态块：索引时间 / 新鲜度 / 覆盖率
        Map<String, Object> graph = map(r.get("graph"));
        assertNotNull(graph.get("indexedAt"));
        assertEquals(Boolean.FALSE, graph.get("stale"));
        Map<String, Object> coverage = map(graph.get("coverage"));
        assertEquals(10, ((Number) coverage.get("parsed")).intValue());
        assertEquals(0, ((Number) coverage.get("failed")).intValue());
        assertTrue(((Number) coverage.get("unresolvedRefs")).intValue() > 0, coverage.toString());
        assertNotNull(map(coverage.get("edgesByTier")).get("EXACT"));
    }

    @Test
    void exploreNaturalLanguageKeepsEnglishIdentifierWinning() {
        Map<String, Object> r = svc.explore("下单 place order", 5, false);
        List<Map<String, Object>> matches = list(r.get("matches"));
        assertFalse(matches.isEmpty());
        assertEquals("placeOrder", matches.get(0).get("name"), "matches=" + matches.stream().map(m -> m.get("name")).toList());
    }

    @Test
    void exploreUnknownQueryReturnsHintWithSampleTypes() {
        Map<String, Object> r = svc.explore("zzz_not_exist_token", 5, false);
        assertTrue(list(r.get("matches")).isEmpty());
        String hint = String.valueOf(r.get("hint"));
        assertTrue(hint.contains("com.acme.shop."), hint);
    }

    @Test
    void callersOfServiceMethodIncludesControllerAndTest() {
        Map<String, Object> r = svc.callers("OrderService#placeOrder", 1, 50);
        assertFalse(r.containsKey("error"), String.valueOf(r));
        Set<String> keys = callerKeys(r);
        assertTrue(keys.contains("com.acme.shop.web.OrderController#createOrder(String,double)"), keys.toString());
        assertTrue(keys.contains("com.acme.shop.service.OrderServiceTest#shouldPlaceOrder()"), keys.toString());

        Map<String, Object> call = list(r.get("callers")).stream()
                .filter(m -> String.valueOf(map(m.get("symbol")).get("key")).contains("createOrder"))
                .findFirst().orElseThrow();
        assertEquals("src/main/java/com/acme/shop/web/OrderController.java", map(call.get("callSite")).get("file"));
        assertEquals(15, map(call.get("callSite")).get("line"));
        assertNotNull(call.get("tier"), "调用边应带 tier");
        // 需要 graph 状态块的覆盖信息
        assertNotNull(map(map(r.get("graph")).get("coverage")).get("edgesByTier"));
        // 未显式给 maxTokens 时不应有 budget 块
        assertFalse(r.containsKey("budget"));
    }

    @Test
    void callersWalksMultipleDepths() {
        Map<String, Object> r = svc.callers("OrderRepository#save", 2, 50);
        List<Map<String, Object>> callers = list(r.get("callers"));
        assertTrue(callers.stream().anyMatch(m -> ((Number) m.get("distance")).intValue() == 1
                && String.valueOf(map(m.get("symbol")).get("key")).contains("OrderService#placeOrder")));
        assertTrue(callers.stream().anyMatch(m -> ((Number) m.get("distance")).intValue() == 2
                && String.valueOf(map(m.get("symbol")).get("key")).contains("OrderController#createOrder")), callers.toString());
    }

    @Test
    void impactOfCalculatorReachesServiceAndController() {
        Map<String, Object> r = svc.impact("PricingCalculator", 3, 100);
        List<Map<String, Object>> impacted = list(r.get("impacted"));
        Set<String> keys = impacted.stream().map(m -> String.valueOf(map(m.get("symbol")).get("key"))).collect(Collectors.toSet());
        assertTrue(keys.contains("com.acme.shop.service.OrderService#placeOrder(String,double)"), keys.toString());
        assertTrue(keys.contains("com.acme.shop.web.OrderController#createOrder(String,double)"), keys.toString());
        // 类型级依赖：OrderService 持有 PricingCalculator 字段
        assertTrue(impacted.stream().anyMatch(m -> "REFERENCES_TYPE".equals(String.valueOf(m.get("edgeKind")))
                && "com.acme.shop.service.OrderService".equals(map(m.get("symbol")).get("key"))), keys.toString());
    }

    @Test
    void impactOnTypeExpandsItsMethods() {
        Map<String, Object> r = svc.impact("com.acme.shop.model.Order", 3, 200);
        Set<String> keys = list(r.get("impacted")).stream()
                .map(m -> String.valueOf(map(m.get("symbol")).get("key"))).collect(Collectors.toSet());
        // 调用 Order 方法的类、持有 Order 类型字段的类
        assertTrue(keys.contains("com.acme.shop.service.OrderService"), keys.toString());
        assertTrue(keys.contains("com.acme.shop.repo.OrderRepository"), keys.toString());
    }

    @Test
    void affectedTestsOfCalculatorIncludesBothTests() {
        Map<String, Object> r = svc.affectedTests("PricingCalculator.calculate", 4, 100);
        List<Map<String, Object>> tests = list(r.get("tests"));
        Set<String> methods = tests.stream().map(m -> String.valueOf(m.get("testMethod"))).collect(Collectors.toSet());
        assertTrue(methods.contains("shouldPlaceOrder"), tests.toString());
        assertTrue(methods.contains("shouldCreateOrder"), tests.toString());
        // 直接调用者距离 2（calculate ← placeOrder ← shouldPlaceOrder）
        assertTrue(tests.stream().anyMatch(m -> "shouldPlaceOrder".equals(m.get("testMethod"))
                && ((Number) m.get("distance")).intValue() == 2), tests.toString());
        assertTrue(tests.stream().allMatch(m -> String.valueOf(m.get("file")).startsWith("src/test/java/")), tests.toString());
    }

    @Test
    void affectedTestsEmptyWhenSymbolUnrelated() {
        // getCustomerId 在样例仓库里没有任何调用方 → 影响面到不了测试
        Map<String, Object> r = svc.affectedTests("com.acme.shop.model.Order#getCustomerId", 4, 100);
        assertTrue(list(r.get("tests")).isEmpty(), String.valueOf(r.get("tests")));
        assertNotNull(r.get("note"));
    }

    @Test
    void affectedTestsCarryRiskReasonViaAndCaveat() {
        Map<String, Object> r = svc.affectedTests("PricingCalculator.calculate", 4, 100);
        assertNotNull(r.get("caveat"), "affected-tests 应带口径提示 caveat");
        List<Map<String, Object>> tests = list(r.get("tests"));
        Map<String, Object> sp = tests.stream().filter(t -> "shouldPlaceOrder".equals(t.get("testMethod"))).findFirst().orElseThrow();
        assertEquals("MEDIUM", sp.get("risk"), "distance 2 → MEDIUM");
        assertNotNull(sp.get("reason"));
        @SuppressWarnings("unchecked")
        List<String> via = (List<String>) sp.get("via");
        assertEquals("com.acme.shop.service.OrderServiceTest#shouldPlaceOrder()", via.get(0));
        assertEquals("com.acme.shop.service.PricingCalculator#calculate(Order)", via.get(via.size() - 1), via.toString());
        Map<String, Object> sc = tests.stream().filter(t -> "shouldCreateOrder".equals(t.get("testMethod"))).findFirst().orElseThrow();
        assertEquals("LOW", sc.get("risk"), "distance 3 → LOW");
    }

    @Test
    void resolveAcceptsMultipleNotations() {
        assertEquals("com.acme.shop.service.PricingCalculator#calculate(Order)", single(svc.resolve("com.acme.shop.service.PricingCalculator#calculate(Order)")));
        assertEquals("com.acme.shop.service.PricingCalculator#calculate(Order)", single(svc.resolve("PricingCalculator#calculate")));
        assertEquals("com.acme.shop.service.PricingCalculator#calculate(Order)", single(svc.resolve("PricingCalculator.calculate")));
        assertEquals("com.acme.shop.service.PricingCalculator#calculate(Order)", single(svc.resolve("com.acme.shop.service.PricingCalculator.calculate")));
        assertEquals("com.acme.shop.service.PricingCalculator", single(svc.resolve("PricingCalculator")));
        assertEquals("com.acme.shop.model.Order", single(svc.resolve("com.acme.shop.model.Order")));
    }

    @Test
    void notFoundGivesHint() {
        Map<String, Object> r = svc.callers("NoSuchSymbol#nope", 1, 10);
        assertTrue(String.valueOf(r.get("error")).contains("未找到符号"));
        assertNotNull(r.get("hint"));
    }

    @Test
    void statsReportsCountsAndMeta() {
        Map<String, Object> s = svc.stats();
        assertEquals(10, s.get("files"));
        assertEquals(2, s.get("testFiles"));
        assertEquals(0, s.get("danglingEdges"));
        assertEquals("5", s.get("schemaVersion"));
        assertNotNull(s.get("repoRoot"));
        // P0-1/P1：tier 分布 / resolver / 未解析引用 / 解析失败 / 覆盖率
        assertEquals(0, s.get("parseFailures"));
        assertNotNull(s.get("indexedAt"));
        assertEquals("auto", s.get("resolverMode"));
        Map<String, Object> tiers = map(s.get("edgesByTier"));
        Map<String, Object> resolvers = map(s.get("edgesByResolver"));
        assertEquals(53, map(s.get("edgesByKind")).values().stream().mapToInt(v -> ((Number) v).intValue()).sum());
        assertEquals(2, ((Number) map(s.get("edgesByKind")).get("DISPATCHES_TO")).intValue(),
                "P1-2：样例仓库 2 条接口→实现分发边");
        assertEquals(53, tiers.values().stream().mapToInt(v -> ((Number) v).intValue()).sum(), tiers.toString());
        // P1 默认 auto（Symbol Solver）：样例仓库 53 条内部边（51 + 2 条分发边）全部为声明级 EXACT
        assertEquals(53, ((Number) tiers.get("EXACT")).intValue(), tiers.toString());
        assertEquals(53, ((Number) resolvers.get("symbol-solver")).intValue(), resolvers.toString());
        assertEquals(1.0, (Double) map(s.get("coverage")).get("exactRatio"), 1e-9);
        assertNotNull(map(s.get("coverage")).get("unresolvedRefs"));
        assertNotNull(map(s.get("coverage")).get("edgesByResolver"));
    }

    @Test
    void callersUnderBudgetTruncatesWithNextHint() {
        Map<String, Object> full = svc.callers("OrderRepository#save", 2, 50);
        int fullCount = list(full.get("callers")).size();
        assertEquals(3, fullCount);

        Map<String, Object> small = svc.callers("OrderRepository#save", 2, 50, 500, false);
        Map<String, Object> budget = map(small.get("budget"));
        assertEquals(Boolean.TRUE, budget.get("truncated"), budget.toString());
        assertTrue(((Number) budget.get("estimatedTokens")).intValue() <= 500, budget.toString());
        assertNotNull(budget.get("next"));
        Map<String, Object> omitted = map(budget.get("omitted"));
        assertTrue(((Number) omitted.get("itemsDropped")).intValue() > 0, budget.toString());
        List<Map<String, Object>> kept = list(small.get("callers"));
        assertTrue(kept.size() < fullCount, kept.toString());
        assertEquals(fullCount, ((Number) small.get("callerCount")).intValue(), "callerCount 应保持裁剪前总数");
        assertEquals(kept.size(), ((Number) small.get("returnedCount")).intValue());
        // 裁剪后仍是合法 JSON，且 graph 状态块没有丢
        assertNotNull(Json.compact(small));
        assertNotNull(small.get("graph"));
    }

    @Test
    void exploreUnderBudgetDropsSourcesBeforeItems() {
        Map<String, Object> r = svc.explore("placeOrder", 3, true, "normal", 700, false);
        Map<String, Object> budget = map(r.get("budget"));
        assertEquals(Boolean.TRUE, budget.get("truncated"), budget.toString());
        Map<String, Object> omitted = map(budget.get("omitted"));
        assertTrue(((Number) omitted.get("sourceDropped")).intValue() >= 1, budget.toString());
        assertTrue(((Number) budget.get("estimatedTokens")).intValue() <= 700, budget.toString());
        assertNotNull(budget.get("next"));
        assertFalse(list(r.get("matches")).isEmpty(), "应先丢源码/关系，而不是把匹配项全删光");
        // 剩余仍带 key 等定位信息
        assertNotNull(list(r.get("matches")).get(0).get("key"));
    }

    @Test
    void exploreDetailBriefAndCompactShrinkOutput() {
        Map<String, Object> normal = svc.explore("placeOrder", 3, true, "normal", 0, false);
        Map<String, Object> brief = svc.explore("placeOrder", 3, true, "brief", 0, false);
        Map<String, Object> compact = svc.explore("placeOrder", 3, true, "normal", 0, true);
        Map<String, Object> full = svc.explore("placeOrder", 3, true, "full", 0, false);

        Map<String, Object> mNormal = list(normal.get("matches")).get(0);
        Map<String, Object> mBrief = list(brief.get("matches")).get(0);
        Map<String, Object> mCompact = list(compact.get("matches")).get(0);
        assertNotNull(mNormal.get("source"));
        assertFalse(mBrief.containsKey("source"), "brief 不应返回源码");
        assertFalse(mCompact.containsKey("source"), "compact 不应返回源码");
        assertFalse(mCompact.containsKey("relations"), "compact 不应返回关系列表");
        assertFalse(mCompact.containsKey("signature"), "compact 应压掉 signature");
        assertTrue(mCompact.containsKey("key") && mCompact.containsKey("line"), mCompact.toString());
        assertFalse(list(full.get("matches")).isEmpty());

        int tNormal = TokenBudget.estimateTokens(normal);
        int tBrief = TokenBudget.estimateTokens(brief);
        int tCompact = TokenBudget.estimateTokens(compact);
        assertTrue(tCompact < tBrief && tBrief < tNormal, "compact=" + tCompact + " brief=" + tBrief + " normal=" + tNormal);
        // brief 每方向最多 3 条关系（双向最多 6）
        assertTrue(list(mBrief.get("relations")).size() <= 6, String.valueOf(mBrief.get("relations")));
    }

    @Test
    void compactCallersSimplifySymbolMaps() {
        Map<String, Object> normal = svc.callers("OrderService#placeOrder", 1, 50);
        Map<String, Object> compact = svc.callers("OrderService#placeOrder", 1, 50, 0, true);
        Map<String, Object> first = list(compact.get("callers")).get(0);
        Map<String, Object> sym = map(first.get("symbol"));
        assertFalse(sym.containsKey("signature"));
        assertFalse(sym.containsKey("qualifiedName"));
        assertTrue(sym.containsKey("key") && sym.containsKey("name") && sym.containsKey("line"), sym.toString());
        assertTrue(TokenBudget.estimateTokens(compact) < TokenBudget.estimateTokens(normal),
                TokenBudget.estimateTokens(compact) + " vs " + TokenBudget.estimateTokens(normal));
    }

    @Test
    void impactAndAffectedTestsRespectBudget() {
        Map<String, Object> imp = svc.impact("PricingCalculator", 3, 100, 700, false);
        Map<String, Object> ib = map(imp.get("budget"));
        assertEquals(Boolean.TRUE, ib.get("truncated"), ib.toString());
        assertTrue(((Number) ib.get("estimatedTokens")).intValue() <= 700, ib.toString());
        assertTrue(((Number) map(ib.get("omitted")).get("itemsDropped")).intValue() > 0, ib.toString());
        assertTrue(list(imp.get("impacted")).size() < ((Number) imp.get("impactCount")).intValue());
        assertNotNull(ib.get("next"));

        Map<String, Object> at = svc.affectedTests("PricingCalculator.calculate", 4, 100, 420, false);
        Map<String, Object> ab = map(at.get("budget"));
        assertEquals(Boolean.TRUE, ab.get("truncated"), ab.toString());
        assertTrue(((Number) ab.get("estimatedTokens")).intValue() <= 420, ab.toString());
        assertTrue(((Number) map(ab.get("omitted")).get("itemsDropped")).intValue() > 0, ab.toString());
        assertEquals(2, ((Number) at.get("testCount")).intValue(), "testCount 应保持裁剪前总数");
    }

    @Test
    void invalidDetailIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> svc.explore("x", 3, true, "verbose", 0, false));
    }

    // ------------------------------------------------------------------ P0-3 context pack

    @Test
    void exploreAutoPackBuildsFilesCallPathsImpactTestsAndNextSteps() {
        Map<String, Object> r = svc.explore("placeOrder", 5, true);
        assertEquals("auto", r.get("mode"));
        // files：按文件分组并带源码（合并区间）
        List<Map<String, Object>> files = list(r.get("files"));
        assertFalse(files.isEmpty());
        Map<String, Object> serviceFile = files.stream()
                .filter(f -> String.valueOf(f.get("file")).endsWith("OrderService.java")).findFirst().orElseThrow();
        assertTrue(String.valueOf(serviceFile.get("source")).contains("public Order placeOrder"), String.valueOf(serviceFile.get("source")));
        assertTrue(((List<?>) serviceFile.get("symbols")).stream().anyMatch(k -> String.valueOf(k).contains("placeOrder")));
        // callPaths：placeOrder 的出向调用链
        List<Object> paths = (List<Object>) r.get("callPaths");
        assertFalse(paths.isEmpty(), String.valueOf(r.get("nextSteps")));
        List<String> flat = paths.stream().flatMap(p -> ((List<?>) p).stream()).map(String::valueOf).toList();
        assertTrue(flat.stream().anyMatch(k -> k.contains("OrderRepository#save")), flat.toString());
        // impact 摘要
        Map<String, Object> impact = map(r.get("impact"));
        assertTrue(((Number) impact.get("count")).intValue() >= 1, impact.toString());
        assertFalse(list(impact.get("top")).isEmpty());
        // 相关测试（带 risk 分级）
        List<Map<String, Object>> tests = list(r.get("tests"));
        assertTrue(tests.stream().anyMatch(t -> "shouldPlaceOrder".equals(t.get("testMethod"))), tests.toString());
        assertTrue(tests.stream().allMatch(t -> t.get("risk") != null), tests.toString());
        // nextSteps
        assertFalse(((List<?>) r.get("nextSteps")).isEmpty());
        // 任何情况下 graph 状态块都在
        assertNotNull(r.get("graph"));
    }

    @Test
    void exploreFlowModeFollowsLongerChainsAndAddsChainSources() {
        Map<String, Object> flow = svc.explore("placeOrder", 5, true, "normal", "flow", 0, false);
        assertEquals("flow", flow.get("mode"));
        List<Object> paths = (List<Object>) flow.get("callPaths");
        assertTrue(paths.stream().anyMatch(p -> ((List<?>) p).size() >= 3), "应能跟到 placeOrder→calculate→getAmount 这类多跳链: " + paths);
        boolean chainHasMoreThanOneFile = paths.stream().flatMap(p -> ((List<?>) p).stream()).map(String::valueOf)
                .anyMatch(k -> k.contains("PricingCalculator"));
        assertTrue(chainHasMoreThanOneFile, paths.toString());
        List<Map<String, Object>> files = list(flow.get("files"));
        assertTrue(files.stream().anyMatch(f -> String.valueOf(f.get("file")).endsWith("PricingCalculator.java")),
                "flow 模式应把链上符号所在文件也纳入 files 分组: " + files.stream().map(f -> f.get("file")).toList());
    }

    @Test
    void exploreAreaModeGroupsTypesByPackage() {
        Map<String, Object> r = svc.explore("com.acme.shop.service", 5, false, "brief", "area", 0, false);
        assertEquals("area", r.get("mode"));
        Map<String, Object> area = map(r.get("area"));
        List<Map<String, Object>> pkgs = list(area.get("packages"));
        Map<String, Object> svcPkg = pkgs.stream()
                .filter(p -> "com.acme.shop.service".equals(p.get("package"))).findFirst().orElseThrow(() -> new AssertionError(pkgs.toString()));
        assertTrue(((Number) svcPkg.get("typeCount")).intValue() >= 3, svcPkg.toString());
        assertTrue(list(svcPkg.get("types")).stream().anyMatch(t -> "OrderService".equals(t.get("name"))), svcPkg.toString());
        // brief 不带源码
        assertFalse(pkgs.stream().anyMatch(p -> list(p.get("types")).stream().anyMatch(t -> t.containsKey("source"))));
    }

    @Test
    void exploreSymbolModeKeepsLegacyShapeWithoutPack() {
        Map<String, Object> r = svc.explore("placeOrder", 3, true, "normal", "symbol", 0, false);
        assertEquals("symbol", r.get("mode"));
        assertFalse(list(r.get("matches")).isEmpty());
        for (String k : List.of("files", "callPaths", "impact", "tests", "nextSteps")) {
            assertFalse(r.containsKey(k), "symbol 模式不应有 " + k);
        }
        assertThrows(IllegalArgumentException.class, () -> svc.explore("x", 3, true, "normal", "map", 0, false));
    }

    @Test
    void exploreAutoPackRespectsTightBudget() {
        Map<String, Object> r = svc.explore("placeOrder", 5, true, "normal", "auto", 900, false);
        Map<String, Object> budget = map(r.get("budget"));
        assertEquals(Boolean.TRUE, budget.get("truncated"), budget.toString());
        assertTrue(((Number) budget.get("estimatedTokens")).intValue() <= 900, budget.toString());
        assertTrue(((Number) map(budget.get("omitted")).get("sourceDropped")).intValue() >= 1, budget.toString());
        assertFalse(list(r.get("matches")).isEmpty(), "应优先丢源码而不是把匹配删光");
        assertNotNull(r.get("graph"));
    }

    // ------------------------------------------------------------------ helpers

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object o) {
        return (List<Map<String, Object>>) o;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return (Map<String, Object>) o;
    }

    private static Set<String> callerKeys(Map<String, Object> result) {
        return list(result.get("callers")).stream()
                .map(m -> String.valueOf(map(m.get("symbol")).get("key")))
                .collect(Collectors.toSet());
    }

    private static String single(List<com.codegraph.model.Symbol> symbols) {
        assertEquals(1, symbols.size(), "resolved=" + symbols);
        return symbols.get(0).key();
    }
}
