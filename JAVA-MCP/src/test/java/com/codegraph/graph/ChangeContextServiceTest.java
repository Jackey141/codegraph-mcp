package com.codegraph.graph;

import com.codegraph.indexer.ProjectIndexer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** P0-4 change-context 测试：在 fixtures/shop 的临时 git 副本上验证 git diff / --files / 风险分级 / 预算裁剪。 */
class ChangeContextServiceTest {

    private static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();

    @TempDir
    Path tmp;

    private Path repo;
    private Path dbFile;
    private Database db;
    private GraphQueryService svc;
    private ChangeContextService ccs;

    @BeforeEach
    void setUp() throws Exception {
        assumeTrue(gitAvailable(), "git 不可用，跳过 change-context 测试");
        repo = tmp.resolve("repo");
        copyDir(FIXTURE, repo, ".codegraph");
        git("init", "-q");
        git("config", "user.email", "test@example.com");
        git("config", "user.name", "codegraph-test");
        git("config", "core.autocrlf", "false");
        git("add", "-A");
        git("commit", "-q", "-m", "init");
        dbFile = tmp.resolve("graph.db");
        new ProjectIndexer().index(repo, dbFile, false);
        db = Database.open(dbFile);
        GraphStore store = new GraphStore(db);
        svc = new GraphQueryService(store, dbFile.toString());
        ccs = new ChangeContextService(store, svc, dbFile.toString());
    }

    @AfterEach
    void tearDown() {
        if (db != null) {
            db.close();
        }
    }

    @Test
    void filesModeMapsChangedSymbolsToImpactTestsReadSetAndRisk() {
        Map<String, Object> r = ccs.changeContext("", "", List.of("src/main/java/com/acme/shop/service/PricingCalculator.java"),
                0, false, true);
        assertFalse(r.containsKey("error"), String.valueOf(r));
        assertEquals("files", r.get("mode"));
        List<Map<String, Object>> changedFiles = list(r.get("changedFiles"));
        assertEquals(1, changedFiles.size());
        assertEquals(Boolean.TRUE, changedFiles.get(0).get("wholeFile"));

        List<Map<String, Object>> changedSymbols = list(r.get("changedSymbols"));
        assertTrue(changedSymbols.stream().anyMatch(s -> String.valueOf(s.get("key")).contains("PricingCalculator#calculate")),
                changedSymbols.toString());

        List<Map<String, Object>> impacted = list(r.get("impacted"));
        Set<String> impactedKeys = impacted.stream().map(m -> String.valueOf(m.get("key"))).collect(Collectors.toSet());
        assertTrue(impactedKeys.contains("com.acme.shop.service.OrderService#placeOrder(String,double)"), impactedKeys.toString());
        // 测试符号不进 impacted（单独在 tests 里）
        assertTrue(impacted.stream().noneMatch(m -> m.get("key").toString().contains("Test#")), impactedKeys.toString());

        List<Map<String, Object>> tests = list(r.get("tests"));
        Set<String> testMethods = tests.stream().map(m -> String.valueOf(m.get("testMethod"))).collect(Collectors.toSet());
        assertTrue(testMethods.contains("shouldPlaceOrder"), tests.toString());
        assertTrue(testMethods.contains("shouldCreateOrder"), tests.toString());
        Map<String, Object> sp = tests.stream().filter(t -> "shouldPlaceOrder".equals(t.get("testMethod"))).findFirst().orElseThrow();
        assertEquals("MEDIUM", sp.get("risk"), "distance 2 → MEDIUM");
        assertNotNull(sp.get("reason"));
        List<?> via = (List<?>) sp.get("via");
        assertEquals("com.acme.shop.service.OrderServiceTest#shouldPlaceOrder()", via.get(0));
        assertEquals("com.acme.shop.service.PricingCalculator#calculate(Order)", via.get(via.size() - 1), via.toString());

        // 最小阅读集：改动文件优先，其次直接依赖，再是测试文件
        List<Map<String, Object>> readSet = list(r.get("minimalReadSet"));
        assertEquals("src/main/java/com/acme/shop/service/PricingCalculator.java", readSet.get(0).get("file"));
        assertEquals(1, ((Number) readSet.get(0).get("priority")).intValue());
        assertTrue(readSet.stream().anyMatch(m -> String.valueOf(m.get("file")).startsWith("src/test/java/")), readSet.toString());

        Map<String, Object> rs = map(r.get("riskSummary"));
        assertNotNull(rs.get("level"));
        assertTrue(((Number) rs.get("changedSymbols")).intValue() >= 1);
        assertEquals(2, ((Number) rs.get("affectedTests")).intValue(), rs.toString());
        assertNotNull(rs.get("caveat"));
        assertNotNull(r.get("caveat"));

        // markdown 报告
        String md = String.valueOf(r.get("markdown"));
        assertTrue(md.startsWith("# Change Context"), md);
        assertTrue(md.contains("## 最小阅读集"), md);
        assertTrue(md.contains("shouldPlaceOrder"), md);
    }

    @Test
    void markdownRenderingDoesNotReorderChangedSymbols() {
        // 回归（v0.8.11）：renderMarkdown 曾就地按 score 排序 changedSymbols，导致 --markdown 改变 JSON 输出顺序
        List<String> files = List.of("src/main/java/com/acme/shop/service/OrderService.java");
        Map<String, Object> plain = ccs.changeContext("", "", files, 0, false, false);
        Map<String, Object> withMd = ccs.changeContext("", "", files, 0, false, true);
        List<String> plainKeys = list(plain.get("changedSymbols")).stream().map(m -> String.valueOf(m.get("key"))).toList();
        List<String> mdKeys = list(withMd.get("changedSymbols")).stream().map(m -> String.valueOf(m.get("key"))).toList();
        assertTrue(plainKeys.size() >= 3, plainKeys.toString());
        assertEquals(plainKeys, mdKeys, "markdown 渲染不应改变 changedSymbols 顺序");
        assertTrue(String.valueOf(withMd.get("markdown")).contains("## 变更符号"));
    }

    @Test
    void gitWorkingTreeChangeAttributesOnlyTouchedMethod() throws Exception {
        Path file = repo.resolve("src/main/java/com/acme/shop/service/OrderService.java");
        String src = Files.readString(file, StandardCharsets.UTF_8);
        String changed = src.replace("double total = calculator.calculate(order);",
                "double total = calculator.calculate(order); // audit: price frozen");
        assertFalse(changed.equals(src), "夹具替换失败");
        Files.writeString(file, changed, StandardCharsets.UTF_8);

        Map<String, Object> r = ccs.changeContext("", "", null, 0, false, false);
        assertEquals("git-working-tree", r.get("mode"));
        List<Map<String, Object>> changedFiles = list(r.get("changedFiles"));
        assertEquals(1, changedFiles.size(), changedFiles.toString());
        assertEquals("src/main/java/com/acme/shop/service/OrderService.java", changedFiles.get(0).get("file"));
        assertFalse(((List<?>) changedFiles.get(0).get("changedLines")).isEmpty(), changedFiles.toString());

        List<Map<String, Object>> changedSymbols = list(r.get("changedSymbols"));
        Set<String> keys = changedSymbols.stream().map(m -> String.valueOf(m.get("key"))).collect(Collectors.toSet());
        assertTrue(keys.contains("com.acme.shop.service.OrderService#placeOrder(String,double)"), keys.toString());
        assertFalse(keys.contains("com.acme.shop.service.OrderService"), "只在方法体内插行，不应把整个类型算作变更符号: " + keys);
        Map<String, Object> po = changedSymbols.stream().filter(s -> String.valueOf(s.get("key")).contains("#placeOrder")).findFirst().orElseThrow();
        assertTrue(((Number) po.get("testCount")).intValue() >= 1, po.toString());
        assertTrue(((Number) po.get("impactCount")).intValue() >= 1, po.toString());
        assertNotNull(po.get("reasons"));
        assertFalse(String.valueOf(po.get("reasons")).contains("声明首行"), "方法体内部插行不应触发签名行风险: " + po.get("reasons"));
    }

    @Test
    void gitBaseDiffFindsCommittedChangesBetweenRefs() throws Exception {
        Path file = repo.resolve("src/main/java/com/acme/shop/web/OrderController.java");
        String src = Files.readString(file, StandardCharsets.UTF_8);
        String changed = src.replace("return service.placeOrder(customerId, amount);",
                "service.find(\"warmup\");\n        return service.placeOrder(customerId, amount);");
        Files.writeString(file, changed, StandardCharsets.UTF_8);
        git("add", "-A");
        git("commit", "-q", "-m", "controller warmup");
        // 再做一个工作区改动：base 模式只看 base...head 的提交，不含未提交内容
        Path util = repo.resolve("src/main/java/com/acme/shop/util/Ids.java");
        Files.writeString(util, Files.readString(util, StandardCharsets.UTF_8) + "\n// wip\n", StandardCharsets.UTF_8);

        Map<String, Object> r = ccs.changeContext("HEAD~1", "HEAD", null, 0, false, false);
        assertEquals("git-diff-base", r.get("mode"));
        List<Map<String, Object>> changedFiles = list(r.get("changedFiles"));
        assertEquals(1, changedFiles.size(), changedFiles.toString());
        assertEquals("src/main/java/com/acme/shop/web/OrderController.java", changedFiles.get(0).get("file"));
        List<Map<String, Object>> changedSymbols = list(r.get("changedSymbols"));
        assertTrue(changedSymbols.stream().anyMatch(s -> String.valueOf(s.get("key")).contains("OrderController#createOrder")),
                changedSymbols.toString());
    }

    @Test
    void budgetAndCompactTrimChangeContext() {
        List<String> files = List.of("src/main/java/com/acme/shop/service/PricingCalculator.java",
                "src/main/java/com/acme/shop/service/OrderService.java");
        Map<String, Object> r = ccs.changeContext("", "", files, 900, true, true);
        Map<String, Object> budget = map(r.get("budget"));
        assertEquals(Boolean.TRUE, budget.get("truncated"), budget.toString());
        assertTrue(((Number) budget.get("estimatedTokens")).intValue() <= 900, budget.toString());
        assertFalse(r.containsKey("markdown"), "预算紧张时应先丢 markdown");
        assertNotNull(budget.get("next"));
        assertFalse(list(r.get("changedSymbols")).isEmpty(), "不应把变更符号删光");
        assertNotNull(r.get("graph"));
        // compact：符号压成 key/kind/name/file/line
        Map<String, Object> first = list(r.get("changedSymbols")).get(0);
        assertTrue(first.containsKey("key") && first.containsKey("line"), first.toString());
        assertFalse(first.containsKey("signature"), first.toString());
    }

    @Test
    void unindexedFilesAreReportedNotFatal() {
        Map<String, Object> r = ccs.changeContext("", "", List.of("src/main/java/com/acme/shop/NewThing.java"), 0, false, false);
        assertFalse(r.containsKey("error"));
        assertTrue(list(r.get("changedSymbols")).isEmpty());
        List<?> unindexed = (List<?>) r.get("unindexedFiles");
        assertEquals(List.of("src/main/java/com/acme/shop/NewThing.java"), unindexed);
        Map<String, Object> rs = map(r.get("riskSummary"));
        assertEquals("LOW", rs.get("level"));
    }

    @Test
    void parseAddedRangesHandlesAddModifyAndDelete() {
        String diff = "@@ -1,2 +10,3 @@ class A {\n context\n+added\n"
                + "@@ -5 +20 @@\n"
                + "@@ -9,2 +30,0 @@\n";
        List<int[]> ranges = ChangeContextService.parseAddedRanges(diff);
        assertEquals(3, ranges.size(), ranges.size() + "");
        assertArrayEquals(new int[]{10, 12}, ranges.get(0));
        assertArrayEquals(new int[]{20, 20}, ranges.get(1));
        assertArrayEquals(new int[]{30, 30}, ranges.get(2));
        // 新文件：整段都是新增行
        assertArrayEquals(new int[]{1, 25}, ChangeContextService.parseAddedRanges("@@ -0,0 +1,25 @@").get(0));
    }

    @Test
    void normalizeRelRejectsEscapesAndNormalizesSeparators() {
        assertEquals("src/main/java/A.java", ChangeContextService.normalizeRel(repo, ".\\src\\main\\java\\A.java"));
        assertEquals("src/main/java/A.java", ChangeContextService.normalizeRel(repo, repo.resolve("src/main/java/A.java").toString()));
        assertEquals(null, ChangeContextService.normalizeRel(repo, "../outside/A.java"));
    }

    @Test
    void markdownFormatsChangedLinesReadably() throws Exception {
        Path target = repo.resolve("src/main/java/com/acme/shop/service/OrderService.java");
        Files.writeString(target, Files.readString(target, StandardCharsets.UTF_8) + "\n// b1 line format\n", StandardCharsets.UTF_8);
        Map<String, Object> res = ccs.changeContext("", "", List.of(), 0, false, true);
        String md = String.valueOf(res.get("markdown"));
        assertFalse(md.contains("[["), "改动行不应输出嵌套数组: " + md);
        assertTrue(md.matches("(?s).*改动行 L\\d+.*"), "应格式化为 L<行> 或 L<起>–<止>: " + md);
    }

    @Test
    void filesModeScoresChangedSymbolsWithDiffOrHeuristic() throws Exception {
        Path target = repo.resolve("src/main/java/com/acme/shop/service/OrderService.java");
        Files.writeString(target, Files.readString(target, StandardCharsets.UTF_8) + "\n// b2 diff line\n", StandardCharsets.UTF_8);
        Map<String, Object> res = ccs.changeContext("", "", List.of("src/main/java/com/acme/shop/service/OrderService.java"), 0, false, false);
        List<Map<String, Object>> syms = (List<Map<String, Object>>) res.get("changedSymbols");
        assertFalse(syms.isEmpty(), res.toString());
        assertTrue(syms.stream().anyMatch(m -> ((Number) m.get("score")).intValue() > 0),
                "--files 模式不应所有 changedSymbols score=0: " + syms);
        assertTrue(syms.stream().anyMatch(m -> String.valueOf(m.get("reasons")).contains("整文件模式")
                        || String.valueOf(m.get("reasons")).contains("git diff")),
                "应说明评分口径: " + syms);
    }

    @Test
    void gitWorkingTreeReportsDeletedJavaFile() throws Exception {
        // 回归（v0.8.8）：--diff-filter 曾为 ACMR 排除删除文件，删除的 .java 在 change-context 中完全不可见
        Path target = repo.resolve("src/main/java/com/acme/shop/util/Ids.java");
        Files.delete(target);
        Map<String, Object> r = ccs.changeContext("", "", null, 0, false, false);
        List<Map<String, Object>> changedFiles = list(r.get("changedFiles"));
        assertTrue(changedFiles.stream().anyMatch(cf -> "src/main/java/com/acme/shop/util/Ids.java".equals(cf.get("file"))),
                "删除的 .java 文件应出现在 changedFiles: " + changedFiles);
        List<Map<String, Object>> changedSymbols = list(r.get("changedSymbols"));
        assertTrue(changedSymbols.stream().anyMatch(s -> String.valueOf(s.get("key")).contains("com.acme.shop.util.Ids")),
                "未重新索引时被删文件的旧符号应作为整文件变更提示: " + changedSymbols);
    }

    @Test
    void outOfRepoFilesAreReportedAsRejected() {
        // 回归（v0.8.37）：--files 里 ../ 或仓库外绝对路径曾静默丢弃，输出与「确实没有改动」完全一致
        Map<String, Object> r = ccs.changeContext("", "",
                List.of("../outside/A.java", "/abs/outside/B.java", "README.md",
                        "src/main/java/com/acme/shop/service/PricingCalculator.java"), 0, false, false);
        assertEquals(List.of("../outside/A.java", "/abs/outside/B.java"), r.get("rejectedFiles"), r.toString());
        assertEquals(List.of("README.md"), r.get("ignoredFiles"), r.toString());
        assertFalse(list(r.get("changedFiles")).isEmpty(), "合法路径仍应分析: " + r);
        assertFalse(r.containsKey("error"), r.toString());
        // 全部合法时不出现 rejectedFiles
        Map<String, Object> clean = ccs.changeContext("", "",
                List.of("src/main/java/com/acme/shop/service/OrderService.java"), 0, false, false);
        assertFalse(clean.containsKey("rejectedFiles"), clean.toString());
    }

    /** v0.8.50：rejectedFiles 保留字符串列表兼容旧消费方，新增 rejectedFileDetails 给出每项拒绝原因与说明。 */
    @Test
    void rejectedFilesCarryReasonDetails() {
        String repoRootInput = repo.toAbsolutePath().normalize().toString();
        String invalid = "bad" + (char) 0 + "name/A.java";
        Map<String, Object> r = ccs.changeContext("", "",
                List.of("../outside/A.java", "/abs/outside/B.java", repoRootInput, invalid,
                        "src/main/java/com/acme/shop/service/OrderService.java"), 0, false, false);
        assertEquals(List.of("../outside/A.java", "/abs/outside/B.java", repoRootInput, invalid),
                r.get("rejectedFiles"), r.toString());
        List<Map<String, Object>> details = list(r.get("rejectedFileDetails"));
        assertEquals(4, details.size(), r.toString());
        Map<String, String> reasons = new java.util.LinkedHashMap<>();
        for (Map<String, Object> d : details) {
            reasons.put(String.valueOf(d.get("input")), String.valueOf(d.get("reason")));
            assertNotNull(d.get("detail"), d.toString());
            assertFalse(String.valueOf(d.get("detail")).isBlank(), d.toString());
        }
        assertEquals("path-traversal", reasons.get("../outside/A.java"));
        assertEquals("outside-repo", reasons.get("/abs/outside/B.java"));
        assertEquals("repo-root", reasons.get(repoRootInput));
        assertEquals("invalid-path", reasons.get(invalid));
        assertFalse(list(r.get("changedFiles")).isEmpty(), "合法路径仍应分析: " + r);
        // 全部合法时不出现 rejectedFiles / rejectedFileDetails
        Map<String, Object> clean = ccs.changeContext("", "",
                List.of("src/main/java/com/acme/shop/service/OrderService.java"), 0, false, false);
        assertFalse(clean.containsKey("rejectedFiles"), clean.toString());
        assertFalse(clean.containsKey("rejectedFileDetails"), clean.toString());
    }

    // ------------------------------------------------------------------ helpers

    private static void assertArrayEquals(int[] expected, int[] actual) {
        org.junit.jupiter.api.Assertions.assertArrayEquals(Arrays.stream(expected).boxed().toArray(Integer[]::new),
                Arrays.stream(actual).boxed().toArray(Integer[]::new));
    }

    @Test
    void normalizeRelRejectsDotDotSegmentsOnly() {
        // 回归（v0.8.21）：此前 contains("..") 会把 Foo..bar.java 这类合法文件名也判为越界而静默忽略
        Path repo = Path.of(".").toAbsolutePath().normalize();
        assertEquals("src/main/java/demo/Foo..bar.java",
                ChangeContextService.normalizeRel(repo, "src/main/java/demo/Foo..bar.java"));
        assertNull(ChangeContextService.normalizeRel(repo, "src/../secret.java"));
        assertNull(ChangeContextService.normalizeRel(repo, "../outside.java"));
        assertNull(ChangeContextService.normalizeRel(repo, "src\\..\\secret.java"));
    }

    private void git(String... args) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add("git");
        cmd.addAll(Arrays.asList(args));
        Process p = new ProcessBuilder(cmd).directory(repo.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(p.waitFor(20, TimeUnit.SECONDS), "git 超时");
        assertEquals(0, p.exitValue(), "git " + String.join(" ", args) + " 失败: " + out);
    }

    private static boolean gitAvailable() {
        try {
            Process p = new ProcessBuilder("git", "--version").redirectErrorStream(true).start();
            return p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static void copyDir(Path from, Path to, String... skipNames) throws IOException {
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

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object o) {
        return (List<Map<String, Object>>) o;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return (Map<String, Object>) o;
    }
}
