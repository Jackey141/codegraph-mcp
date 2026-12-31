package com.codegraph.http;

import com.codegraph.graph.Database;
import com.codegraph.graph.GraphStore;
import com.codegraph.indexer.ProjectIndexer;
import com.codegraph.util.MiniJson;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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

/** HTTP 只读服务测试：接口返回、CORS、静态托管、参数边界。 */
class HttpServerRunnerTest {

    private static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();
    private static HttpServerRunner runner;
    private static String base;
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    @BeforeAll
    static void setUp() throws Exception {
        Path tmp = Files.createTempDirectory("cg-http-test");
        Path dbFile = tmp.resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, dbFile, false);

        Path webDir = Files.createDirectories(tmp.resolve("web"));
        Files.writeString(webDir.resolve("index.html"), "<html><body>cg-ok</body></html>", StandardCharsets.UTF_8);
        Files.writeString(webDir.resolve("a+b.html"), "<p>plus-ok</p>", StandardCharsets.UTF_8);
        Files.writeString(webDir.resolve("pct%20name.html"), "<p>pct-ok</p>", StandardCharsets.UTF_8);

        runner = new HttpServerRunner(dbFile, webDir, "127.0.0.1", 0, "*");
        runner.start();
        base = "http://127.0.0.1:" + runner.boundPort();
    }

    @AfterAll
    static void tearDown() {
        if (runner != null) {
            runner.close();
        }
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + path)).GET().build();
        return CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @Test
    void doctorEndpointHandlesCorruptRepoRootMeta() throws Exception {
        // 回归（v0.8.7）：repo_root 元数据损坏时 /api/doctor 曾因 Path::of 抛错返回 400；应返回 200 且 ok=false
        Path tmp = Files.createTempDirectory("cg-http-badroot");
        Path dbFile = tmp.resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, dbFile, false);
        try (Database d = Database.open(dbFile)) {
            new GraphStore(d).setMeta("repo_root", "bad<path>");
        }
        HttpServerRunner bad = new HttpServerRunner(dbFile, null, "127.0.0.1", 0, "*");
        bad.start();
        try {
            HttpResponse<String> r = CLIENT.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + bad.boundPort() + "/api/doctor")).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(200, r.statusCode(), r.body());
            Map<String, Object> body = parse(r.body());
            assertEquals(Boolean.FALSE, body.get("ok"), r.body());
        } finally {
            bad.close();
        }
    }

    @Test
    void healthAndCorsHeaders() throws Exception {
        HttpResponse<String> r = get("/api/health");
        assertEquals(200, r.statusCode());
        assertEquals("*", r.headers().firstValue("Access-Control-Allow-Origin").orElse(null));
        Map<String, Object> body = parse(r.body());
        assertEquals("ok", body.get("status"));
    }

    @Test
    void graphReturnsLiveNodesEdgesAndSource() throws Exception {
        HttpResponse<String> r = get("/api/graph?q=placeOrder&depth=1&limit=30");
        assertEquals(200, r.statusCode());
        Map<String, Object> body = parse(r.body());
        List<?> nodes = (List<?>) body.get("nodes");
        List<?> edges = (List<?>) body.get("edges");
        assertFalse(nodes.isEmpty());
        assertFalse(edges.isEmpty());
        assertEquals("placeOrder", body.get("query"));
        assertTrue(body.get("hubKey").toString().contains("placeOrder"));
        boolean hasSource = nodes.stream().anyMatch(n -> ((Map<?, ?>) n).get("source") != null);
        assertTrue(hasSource, "索引仓库路径存在时子图节点应带真实源码片段");
    }

    @Test
    void queryEndpointsAndValidation() throws Exception {
        assertEquals(200, get("/api/stats").statusCode());
        assertEquals(200, get("/api/explore?q=OrderService").statusCode());
        assertEquals(200, get("/api/callers?symbol=placeOrder").statusCode());
        assertEquals(200, get("/api/impact?symbol=placeOrder").statusCode());
        assertEquals(200, get("/api/affected-tests?symbol=placeOrder").statusCode());

        assertEquals(400, get("/api/explore").statusCode(), "缺 q 参数应返回 400");
        assertEquals(404, get("/api/not-exist").statusCode());
        assertEquals(404, get("/pom.xml").statusCode());
    }

    @Test
    void staticServesPlusAndPercentFileNamesLiterally() throws Exception {
        // 回归（v0.8.11）：getPath() 已解码一次，再次 URLDecoder 会把 '+' 变空格、把 %20 二次解码导致 404
        HttpResponse<String> plus = get("/a+b.html");
        assertEquals(200, plus.statusCode(), plus.body());
        assertTrue(plus.body().contains("plus-ok"), plus.body());
        HttpResponse<String> pct = get("/pct%2520name.html");
        assertEquals(200, pct.statusCode(), pct.body());
        assertTrue(pct.body().contains("pct-ok"), pct.body());
    }

    @Test
    void servesStaticIndexAndBlocksPost() throws Exception {
        HttpResponse<String> index = get("/");
        assertEquals(200, index.statusCode());
        assertTrue(index.body().contains("cg-ok"));

        HttpRequest post = HttpRequest.newBuilder(URI.create(base + "/api/stats"))
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        assertEquals(405, CLIENT.send(post, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void corsHeadersOnPreflightAnd405AndHeadHealth() throws Exception {
        HttpRequest options = HttpRequest.newBuilder(URI.create(base + "/api/stats"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build();
        HttpResponse<String> pre = CLIENT.send(options, HttpResponse.BodyHandlers.ofString());
        assertEquals(204, pre.statusCode());
        assertEquals("*", pre.headers().firstValue("Access-Control-Allow-Origin").orElse(null));

        HttpRequest post = HttpRequest.newBuilder(URI.create(base + "/api/stats"))
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        HttpResponse<String> denied = CLIENT.send(post, HttpResponse.BodyHandlers.ofString());
        assertEquals(405, denied.statusCode());
        assertEquals("*", denied.headers().firstValue("Access-Control-Allow-Origin").orElse(null));

        HttpRequest head = HttpRequest.newBuilder(URI.create(base + "/api/health")).method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
        HttpResponse<String> h = CLIENT.send(head, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, h.statusCode());
        assertEquals("", h.body());
    }

    @Test
    void rejectsOutOfRangeParamsAndReturns404ForUnknownSymbol() throws Exception {
        assertEquals(400, get("/api/graph?q=placeOrder&depth=-1").statusCode());
        assertEquals(400, get("/api/graph?q=placeOrder&limit=999999").statusCode());
        assertEquals(400, get("/api/explore").statusCode());
        HttpResponse<String> unknown = get("/api/callers?symbol=nonexistent_xyz_999");
        assertEquals(404, unknown.statusCode());
        assertTrue(String.valueOf(parse(unknown.body()).get("error")).contains("未找到符号"));
        assertTrue(parse(unknown.body()).containsKey("hint"));
    }

    @Test
    void booleanAndEnumQueryParamsUseSharedLiteralRules() throws Exception {
        // 回归（v0.8.20）：布尔查询参数此前只认 "true"/"false" 且非法值静默回退（source=0 仍返回源码、shadow=1 仍 false），format 非法值静默按 markdown 返回
        assertEquals(200, get("/api/explore?q=OrderService&source=0").statusCode());
        assertEquals(200, get("/api/explore?q=OrderService&source=yes").statusCode());
        assertEquals(400, get("/api/explore?q=OrderService&source=maybe").statusCode());
        assertEquals(200, get("/api/affected-tests?symbol=placeOrder&shadow=1").statusCode());
        assertEquals(400, get("/api/affected-tests?symbol=placeOrder&shadow=maybe").statusCode());
        assertEquals(200, get("/api/change-context?files=src/main/java/com/acme/shop/service/OrderService.java&compact=yes&markdown=1").statusCode());
        assertEquals(400, get("/api/change-context?files=src/main/java/com/acme/shop/service/OrderService.java&compact=maybe").statusCode());
        assertEquals(400, get("/api/report?format=bogus").statusCode());
        assertEquals(200, get("/api/report?format=markdown&check=no").statusCode());
    }

    @Test
    void alignedRestEndpointsAreReadOnlyAndValidated() throws Exception {
        assertEquals(200, get("/api/coverage").statusCode());
        assertEquals(200, get("/api/doctor").statusCode());
        assertEquals(200, get("/api/analysis/coupling").statusCode());
        assertEquals(200, get("/api/report?format=json").statusCode());
        assertEquals(200, get("/api/report").statusCode());
        assertEquals(200, get("/api/change-context?files=src/main/java/com/acme/shop/service/OrderService.java").statusCode());
        assertEquals(200, get("/api/test-impact?symbol=placeOrder&coverage=@stored").statusCode());
        assertEquals(400, get("/api/test-impact?symbol=placeOrder&coverage=/etc/passwd").statusCode());

        Map<String, Object> health = parse(get("/api/health").body());
        assertEquals("ok", health.get("status"));
        Map<String, Object> report = parse(get("/api/report?format=json").body());
        assertTrue(report.containsKey("markdown"));

        HttpResponse<String> html = get("/api/report?format=html");
        assertEquals(200, html.statusCode());
        assertTrue(String.valueOf(html.headers().firstValue("Content-Type").orElse("")).contains("text/html"));
        assertTrue(html.body().contains("CodeGraph 依赖图") && html.body().contains("OrderService"));
        assertEquals(400, get("/api/report?format=html&maxNodes=99999").statusCode());
    }

    @Test
    void blankEnumNumericAndCoverageQueryParamsAreRejected() throws Exception {
        // 回归（v0.8.23）：?mode=/?detail=/?limit=/?format=/?coverage= 空值此前静默回退默认；coverage=@STORED 大小写与 CLI 不一致
        assertEquals(400, get("/api/explore?q=OrderService&mode=").statusCode());
        assertEquals(400, get("/api/explore?q=OrderService&detail=").statusCode());
        assertEquals(400, get("/api/explore?q=OrderService&limit=").statusCode());
        assertEquals(400, get("/api/report?format=").statusCode());
        assertEquals(400, get("/api/test-impact?symbol=placeOrder&coverage=").statusCode());
        assertEquals(200, get("/api/test-impact?symbol=placeOrder&coverage=@STORED").statusCode());
        // v0.8.27：files= 空值或 files=, 此前静默退回 git 工作区模式
        assertEquals(400, get("/api/change-context?files=").statusCode());
        assertEquals(400, get("/api/change-context?files=,").statusCode());
        // 回归（v0.8.31）：显式空布尔查询参数与 change-context 空 base/head 此前静默回退默认
        assertEquals(400, get("/api/explore?q=OrderService&source=").statusCode());
        assertEquals(400, get("/api/affected-tests?symbol=placeOrder&shadow=").statusCode());
        assertEquals(400, get("/api/change-context?files=src/main/java/com/acme/shop/service/OrderService.java&compact=").statusCode());
        assertEquals(400, get("/api/change-context?files=src/main/java/com/acme/shop/service/OrderService.java&markdown=").statusCode());
        assertEquals(400, get("/api/report?check=").statusCode());
        assertEquals(400, get("/api/change-context?files=src/main/java/com/acme/shop/service/OrderService.java&base=").statusCode());
        assertEquals(400, get("/api/change-context?files=src/main/java/com/acme/shop/service/OrderService.java&head=").statusCode());
    }

    @Test
    void cyclesBlankAndInvalidKindUseNeutralMessages() throws Exception {
        // 回归（v0.8.36）：/api/analysis/cycles?kind= 此前返回「--kind 仅支持...，实际为: 」空值文案（沿用 CLI 措辞）
        HttpResponse<String> blank = get("/api/analysis/cycles?kind=");
        assertEquals(400, blank.statusCode(), blank.body());
        Map<String, Object> blankBody = parse(blank.body());
        assertTrue(String.valueOf(blankBody.get("error")).contains("参数 kind 不能为空"), blank.body());
        HttpResponse<String> bad = get("/api/analysis/cycles?kind=bogus");
        assertEquals(400, bad.statusCode(), bad.body());
        String badMsg = String.valueOf(parse(bad.body()).get("error"));
        assertTrue(badMsg.contains("参数 kind 仅支持 calls | types | all"), bad.body());
        assertFalse(badMsg.contains("--kind"), "HTTP 错误消息不应沿用 CLI 的 --kind 措辞: " + badMsg);
        // 合法值（含大小写/空白）仍正常
        for (String kind : List.of("calls", "types", "all", "CALLS")) {
            HttpResponse<String> ok = get("/api/analysis/cycles?kind=" + kind);
            assertEquals(200, ok.statusCode(), kind + " -> " + ok.body());
            assertEquals(kind.toLowerCase(), parse(ok.body()).get("kind"), ok.body());
        }
    }

    @Test
    void malformedPercentEncodingInQueryIsRejected() {
        // 回归（v0.8.21）：非法 percent 编码此前被静默跳过（?mode=%ZZ 回退默认值）
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> HttpServerRunner.parseQuery("q=OrderService&mode=%ZZ"));
        assertTrue(e.getMessage().contains("编码非法"), e.getMessage());
        assertEquals("中文", HttpServerRunner.parseQuery("q=%E4%B8%AD%E6%96%87").get("q"));
        assertEquals("1", HttpServerRunner.parseQuery("limit=1").get("limit"));
    }

    @Test
    void graphDefaultHubUsesCurrentGraphNotFixtureSymbol() throws Exception {
        // 回归（v0.8.34）：/api/graph 缺省 q 此前写死夹具符号 placeOrder，对任意其他仓库得到空图
        Path repo = Files.createTempDirectory("cg-http-default-hub");
        Files.createDirectories(repo.resolve("src/demo"));
        Files.writeString(repo.resolve("src/demo/Alpha.java"),
                "package demo;\npublic class Alpha { public void run() {} }\n", StandardCharsets.UTF_8);
        Files.writeString(repo.resolve("src/demo/Beta.java"),
                "package demo;\npublic class Beta { public void go() { new Alpha().run(); } }\n", StandardCharsets.UTF_8);
        Path db = repo.resolve("graph.db");
        new ProjectIndexer().index(repo, db, false);
        HttpServerRunner other = new HttpServerRunner(db, null, "127.0.0.1", 0, "*");
        try {
            other.start();
            HttpResponse<String> r = CLIENT.send(HttpRequest.newBuilder(
                    URI.create("http://127.0.0.1:" + other.boundPort() + "/api/graph")).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(200, r.statusCode(), r.body());
            Map<String, Object> body = parse(r.body());
            assertTrue(((Number) body.get("nodeCount")).intValue() > 0, body.toString());
            assertFalse(body.toString().contains("placeOrder"), "不应写死夹具符号: " + body);
            assertTrue(body.toString().contains("demo.Alpha"), body.toString());
        } finally {
            other.close();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(String json) {
        assertNotNull(json);
        return (Map<String, Object>) MiniJson.parse(json);
    }
}
