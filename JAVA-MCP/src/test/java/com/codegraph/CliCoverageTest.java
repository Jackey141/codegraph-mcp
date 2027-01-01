package com.codegraph;

import com.codegraph.indexer.ProjectIndexer;
import com.codegraph.util.MiniJson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** CLI 端到端（P2）：coverage import/show、affected-tests --coverage/--shadow、test-impact select/publish。 */
class CliCoverageTest {

    private static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();
    private static final Path COV_DIR = Path.of("src", "test", "resources", "jacoco").toAbsolutePath().normalize();
    private static final Path AGG = COV_DIR.resolve("jacoco.xml");
    private static final Path PER_DIR = COV_DIR.resolve("per-test");

    @Test
    void coverageCliFlow(@TempDir Path tmp) throws Exception {
        Path db = tmp.resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, db, false);
        String dbArg = db.toString();

        // coverage import（聚合）
        Map<String, Object> imp = runJson("coverage", "import", AGG.toString(), "--db", dbArg);
        assertEquals(Boolean.TRUE, imp.get("aggregate"));
        assertEquals(18, ((Number) imp.get("matched")).intValue());
        assertEquals(1, ((Number) imp.get("unmatched")).intValue());

        // coverage import --test（per-test 单测归因）
        Path placeXml = PER_DIR.resolve("OrderServiceTest.shouldPlaceOrder.xml");
        Map<String, Object> pt = runJson("coverage", "import", placeXml.toString(), "--test",
                "OrderServiceTest.shouldPlaceOrder", "--db", dbArg);
        assertEquals(Boolean.FALSE, pt.get("aggregate"));
        assertEquals("com.acme.shop.service.OrderServiceTest#shouldPlaceOrder()", pt.get("labelKey"));
        assertEquals(31, ((Number) pt.get("storedRows")).intValue());

        // coverage show
        Map<String, Object> show = runJson("coverage", "show", "--db", dbArg);
        assertEquals(31, ((Number) show.get("rows")).intValue());
        assertEquals(1, ((Number) show.get("labelCount")).intValue());
        assertEquals(Boolean.TRUE, show.get("hasAggregate"));

        // affected-tests --coverage <xml> --shadow（聚合报告：测试仍 static，附 shadow 对照）
        Map<String, Object> at = runJson("affected-tests", "PricingCalculator.calculate", "--db", dbArg,
                "--coverage", AGG.toString(), "--shadow");
        assertEquals(Boolean.TRUE, at.get("runAllFallback"));
        assertEquals("medium", map(at.get("confidence")).get("level"));
        Map<String, Object> cov = map(at.get("coverage"));
        assertEquals(Boolean.TRUE, cov.get("provided"));
        assertEquals(Boolean.FALSE, cov.get("perTestAttribution"));
        assertNotNull(at.get("shadow"), "shadow 块应存在");
        assertEquals(Boolean.TRUE, map(at.get("shadow")).get("enabled"));
        assertEquals(3, ((Number) map(at.get("shadow")).get("allCount")).intValue());

        // affected-tests 裸 --coverage → 读取库内已导入覆盖率
        Map<String, Object> stored = runJson("affected-tests", "PricingCalculator.calculate", "--db", dbArg, "--coverage");
        Map<String, Object> scov = map(stored.get("coverage"));
        assertEquals(Boolean.TRUE, scov.get("provided"));
        assertEquals(Boolean.TRUE, scov.get("perTestAttribution"));
        List<Map<String, Object>> tests = list(stored.get("tests"));
        assertEquals("both", tests.stream().filter(t -> "shouldPlaceOrder".equals(t.get("testMethod")))
                .findFirst().orElseThrow().get("reason"));
        assertEquals("static", tests.stream().filter(t -> "shouldCreateOrder".equals(t.get("testMethod")))
                .findFirst().orElseThrow().get("reason"));

        // test-impact select（per-test 目录，--shadow）
        Map<String, Object> sel = runJson("test-impact", "select", "PricingCalculator.calculate", "--db", dbArg,
                "--coverage", PER_DIR.toString(), "--shadow", "--compact");
        assertEquals(2, ((Number) sel.get("testCount")).intValue());
        assertEquals(Boolean.FALSE, sel.get("runAllFallback"));
        assertEquals(1, ((Number) map(sel.get("shadow")).get("notSuggestedCount")).intValue());

        // test-impact publish（per-test 归因落库）
        Path createXml = PER_DIR.resolve("OrderControllerTest.shouldCreateOrder.xml");
        Map<String, Object> pub = runJson("test-impact", "publish", createXml.toString(), "--test",
                "OrderControllerTest.shouldCreateOrder", "--db", dbArg);
        assertEquals(Boolean.TRUE, pub.get("published"));
        assertEquals("com.acme.shop.web.OrderControllerTest#shouldCreateOrder()", pub.get("labelKey"));

        // 缺文件 → IllegalArgumentException（main() 捕获后退出码 2），消息可读
        IllegalArgumentException ex = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> Main.run(new String[]{"coverage", "import", tmp.resolve("nope.xml").toString(), "--db", dbArg}));
        assertTrue(ex.getMessage().contains("不存在"), ex.getMessage());
    }

    @Test
    void reportHtmlBytesMatchUtf8FileSize(@TempDir Path tmp) throws Exception {
        // 回归（v0.8.9）：report --html 的 bytes 曾用 html.length()（字符数），中文页面明显小于实际 UTF-8 字节数
        Path db = tmp.resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, db, false);
        Path out = tmp.resolve("report.html");
        Map<String, Object> res = runJson("report", "--db", db.toString(), "--html", "--out", out.toString());
        assertTrue(Files.isRegularFile(out), "应生成 HTML 报告: " + out);
        long actual = Files.size(out);
        assertEquals(actual, ((Number) res.get("bytes")).longValue(), "bytes 应等于文件 UTF-8 字节数: " + res);
        assertTrue(actual > 0);
    }

    @Test
    void syncFailureAndInstallConflictReturnNonZeroExitCode(@TempDir Path tmp) throws Exception {
        // 回归（v0.8.13）：sync 失败（reason=no-index/repo-missing/sync-failed）与 install 冲突（ok=false）此前仍返回 0
        Path emptyDb = tmp.resolve("empty.db");
        try (com.codegraph.graph.Database d = com.codegraph.graph.Database.open(emptyDb)) {
            // 仅建表，不写 repo_root 元数据
        }
        assertEquals(1, runQuiet("sync", "--db", emptyDb.toString()), "无 repo_root 的库 sync 应返回非零退出码");

        Path repo = tmp.resolve("conflict-repo");
        Files.createDirectories(repo.resolve(".codegraph"));
        Files.writeString(repo.resolve(".mcp.json"),
                "{\"mcpServers\":{\"codegraph\":{\"command\":\"other\"}}}", java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(1, runQuiet("install", "--repo", repo.toString(),
                "--db", repo.resolve(".codegraph/graph.db").toString()), "install 冲突应返回非零退出码");
    }

    private static int runQuiet(String... args) throws Exception {
        PrintStream old = System.out;
        try {
            System.setOut(new PrintStream(new ByteArrayOutputStream(), true, Charset.defaultCharset()));
            return Main.run(args);
        } finally {
            System.setOut(old);
        }
    }

    @Test
    void exploreUsageListsFtsDocsModes() {
        // 回归（v0.8.6）：explore 缺参报错用法应列出 --mode 及其全部取值（含 fts/docs）
        IllegalArgumentException ex = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> Main.run(new String[]{"explore"}));
        assertTrue(ex.getMessage().contains("--mode auto|symbol|flow|area|fts|docs"), ex.getMessage());
    }

    @Test
    void testImpactSelectAcceptsDepthLimitAndImplementationFlags(@TempDir Path tmp) throws Exception {
        // 回归（v0.8.19）：test-impact select 支持 --depth/--limit/--max-tokens/--include-implementations/--no-implementations，但 CLI 白名单曾拒绝
        Path db = tmp.resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, db, false);
        Map<String, Object> res = runJson("test-impact", "select", "PricingCalculator.calculate", "--db", db.toString(),
                "--depth", "2", "--limit", "10", "--max-tokens", "4000",
                "--include-implementations", "false", "--no-implementations", "--compact");
        assertTrue(res.containsKey("tests"), res.toString());
        // 缺值选项应报中文参数错误，而不是静默使用默认值
        IllegalArgumentException missing = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> Main.run(new String[]{"explore", "AX", "--db", db.toString(), "--limit"}));
        assertTrue(missing.getMessage().contains("缺少值"), missing.getMessage());
    }

    @Test
    void servePortFromEnvValidatesIntegersAndRange() {
        // 回归（v0.8.17）：PORT 环境变量曾直接 Integer.parseInt，非数字/越界抛英文异常而非中文参数错误
        assertEquals(7860, Main.servePortFromEnv(null));
        assertEquals(7860, Main.servePortFromEnv("  "));
        assertEquals(8080, Main.servePortFromEnv(" 8080 "));
        IllegalArgumentException notInt = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> Main.servePortFromEnv("abc"));
        assertTrue(notInt.getMessage().contains("PORT"), notInt.getMessage());
        IllegalArgumentException outOfRange = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> Main.servePortFromEnv("99999"));
        assertTrue(outOfRange.getMessage().contains("PORT") && outOfRange.getMessage().contains("1..65535"), outOfRange.getMessage());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> Main.servePortFromEnv("0"));
    }

    @Test
    void mainRunRejectsExtraPositionalsAndMisplacedSubcommandOptions() {
        // v0.8.42：经 Main.run 入口验证多余位置参数与跨子命令选项在执行前即抛参数异常
        for (String[] argv : new String[][]{
                {"stats", "unexpected-arg"},
                {"install", tmpDir().resolve("repo").toString()},
                {"explore", "q1", "q2"},
                {"workspace", "remove", "liba", "--force"},
                {"memory", "list", "--content", "x"},
                {"coverage", "show", "--test", "T"},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> Main.run(argv), String.join(" ", argv));
            assertTrue(e.getMessage().contains("多余的位置参数") || e.getMessage().contains("不支持参数 --"),
                    e.getMessage());
        }
    }

    private static Path tmpDir() {
        try {
            return java.nio.file.Files.createTempDirectory("cg-cli-misuse");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static Map<String, Object> runJson(String... args) throws Exception {
        PrintStream oldOut = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int code;
        try {
            System.setOut(new PrintStream(buf, true, Charset.defaultCharset()));
            code = Main.run(args);
        } finally {
            System.setOut(oldOut);
        }
        String out = buf.toString(Charset.defaultCharset());
        assertEquals(0, code, "CLI 退出码非 0，输出=" + out);
        Object parsed = MiniJson.parse(out);
        assertTrue(parsed instanceof Map, "输出应为 JSON 对象: " + out);
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) parsed;
        return m;
    }

    @SuppressWarnings("unchecked")
    @Test
    void blankPositionalRepoAndFileArgsAreRejected(@TempDir Path tmp) throws Exception {
        // 回归（v0.8.22）：index "" 此前索引当前目录、coverage import "" / test-impact publish "" 报空路径
        Path db = tmp.resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, db, false);
        String dbArg = db.toString();
        for (String[] argv : new String[][]{
                {"index", "", "--db", dbArg},
                {"coverage", "import", "", "--db", dbArg},
                {"test-impact", "publish", "", "--db", dbArg},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> Main.run(argv), String.join(" ", argv));
            assertTrue(e.getMessage().contains("用法"), e.getMessage());
        }
    }

    @Test
    void blankQueryPositionalArgsAreRejected(@TempDir Path tmp) throws Exception {
        // 回归（v0.8.25）：explore/callers/impact/affected-tests/test-impact select 显式空查询此前未报用法
        Path db = tmp.resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, db, false);
        String dbArg = db.toString();
        for (String[] argv : new String[][]{
                {"explore", "", "--db", dbArg},
                {"callers", "", "--db", dbArg},
                {"impact", "", "--db", dbArg},
                {"affected-tests", "", "--db", dbArg},
                {"test-impact", "select", "", "--db", dbArg},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> Main.run(argv), String.join(" ", argv));
            assertTrue(e.getMessage().contains("用法"), e.getMessage());
        }
    }

    @Test
    void blankWorkspaceDirArgsAreRejected() {
        // 回归（v0.8.26）：显式空 workspace 目录此前回退当前目录，可能误初始化/修改当前目录清单
        for (String[] argv : new String[][]{
                {"workspace", "init", ""},
                {"workspace", "list", ""},
                {"workspace", "remove", "repo", ""},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> Main.run(argv), String.join(" ", argv));
            assertTrue(e.getMessage().contains("不能为空"), e.getMessage());
        }
    }

    @Test
    void blankChangeFilesListIsRejected(@TempDir Path tmp) throws Exception {
        // 回归（v0.8.27）：change --files "," / " , , " 此前得到空列表并静默退回 git 工作区模式
        Path db = tmp.resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, db, false);
        for (String files : new String[]{",", " , , ", " , "}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> Main.run(new String[]{"change", "--files", files, "--db", db.toString()}));
            assertTrue(e.getMessage().contains("仅包含分隔符"), e.getMessage());
        }
    }

    @Test
    void reportOutDirectoryIsRejectedWithChineseMessage(@TempDir Path tmp) throws Exception {
        // 回归（v0.8.32）：--out 指向目录此前抛英文 AccessDeniedException，现给中文参数错误（退出码 2）
        Path db = tmp.resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, db, false);
        for (String[] argv : new String[][]{
                {"report", "--out", tmp.toString(), "--db", db.toString()},
                {"report", "--html", "--out", tmp.toString(), "--db", db.toString()},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> Main.run(argv), String.join(" ", argv));
            assertTrue(e.getMessage().contains("输出路径是目录"), e.getMessage());
        }
    }

    private static Map<String, Object> map(Object o) {
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Object o) {
        return (List<Map<String, Object>>) o;
    }
}
