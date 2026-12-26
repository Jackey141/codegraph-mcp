package com.codegraph.http;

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
    void servesStaticIndexAndBlocksPost() throws Exception {
        HttpResponse<String> index = get("/");
        assertEquals(200, index.statusCode());
        assertTrue(index.body().contains("cg-ok"));

        HttpRequest post = HttpRequest.newBuilder(URI.create(base + "/api/stats"))
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        assertEquals(405, CLIENT.send(post, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(String json) {
        assertNotNull(json);
        return (Map<String, Object>) MiniJson.parse(json);
    }
}
