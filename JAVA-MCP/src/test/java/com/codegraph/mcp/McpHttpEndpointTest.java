package com.codegraph.mcp;

import com.codegraph.indexer.ProjectIndexer;
import com.codegraph.util.Json;
import com.codegraph.util.MiniJson;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** v0.7.0（M-4）MCP Streamable HTTP 端点：会话、鉴权、工具/资源、错误语义。 */
class McpHttpEndpointTest {

    private static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();
    private static final String TOKEN = "s3cret-token";
    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private static McpHttpEndpoint endpoint;
    private static String base;
    private static String sessionId;
    private static Path dbFile;

    @BeforeAll
    static void setUp() throws Exception {
        Path tmp = Files.createTempDirectory("cg-mcp-http-test");
        dbFile = tmp.resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, dbFile, false);
        endpoint = new McpHttpEndpoint(dbFile, "127.0.0.1", 0, "/mcp", TOKEN);
        endpoint.start();
        base = "http://127.0.0.1:" + endpoint.boundPort() + "/mcp";
    }

    @AfterAll
    static void tearDown() {
        if (endpoint != null) {
            endpoint.stop();
        }
    }

    private HttpResponse<String> post(String body, String sid, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base))
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream");
        if (sid != null) {
            b.header("Mcp-Session-Id", sid);
        }
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        return CLIENT.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parse(String json) {
        return (Map<String, Object>) MiniJson.parse(json);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return (Map<String, Object>) o;
    }

    @Test
    void initializeAuthSessionAndLifecycle() throws Exception {
        // 无 token -> 401 + WWW-Authenticate
        HttpResponse<String> unauth = post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}", null, null);
        assertEquals(401, unauth.statusCode());
        assertTrue(unauth.headers().firstValue("WWW-Authenticate").orElse("").contains("Bearer"));
        // 错误 token -> 401
        assertEquals(401, post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}", null, "wrong").statusCode());

        // initialize -> 200 + Mcp-Session-Id + 能力/服务器信息
        HttpResponse<String> init = post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},\"clientInfo\":{\"name\":\"t\",\"version\":\"1\"}}}", null, TOKEN);
        assertEquals(200, init.statusCode());
        sessionId = init.headers().firstValue("Mcp-Session-Id").orElse(null);
        assertNotNull(sessionId, "initialize 应返回 Mcp-Session-Id");
        Map<String, Object> r = map(parse(init.body()).get("result"));
        assertEquals("2025-06-18", r.get("protocolVersion"));
        assertEquals("codegraph-mcp", map(r.get("serverInfo")).get("name"));
        assertTrue(map(r.get("capabilities")).containsKey("tools"));

        // notifications/initialized -> 202 空体
        HttpResponse<String> notif = post("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", sessionId, TOKEN);
        assertEquals(202, notif.statusCode());
        assertEquals("", notif.body());

        // 无会话调用 -> 400 + JSON-RPC error（v0.8.22：此前返回 200）
        HttpResponse<String> noSid = post("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}", null, TOKEN);
        assertEquals(400, noSid.statusCode());
        Map<String, Object> noSidBody = parse(noSid.body());
        assertTrue(noSidBody.containsKey("error"), noSid.body());
        // 未知会话 -> 404
        assertEquals(404, post("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/list\"}", "no-such-session", TOKEN).statusCode());

        // GET 显式只接受 JSON（不接受 text/event-stream）-> 405（规范允许）；OPTIONS -> 204 + CORS
        HttpRequest get = HttpRequest.newBuilder(URI.create(base)).header("Accept", "application/json")
                .header("Authorization", "Bearer " + TOKEN).GET().build();
        HttpResponse<String> getRes = CLIENT.send(get, HttpResponse.BodyHandlers.ofString());
        assertEquals(405, getRes.statusCode());
        assertTrue(getRes.headers().firstValue("Allow").orElse("").contains("GET"), "Allow 应包含 GET");
        HttpRequest opt = HttpRequest.newBuilder(URI.create(base)).method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build();
        HttpResponse<String> optRes = CLIENT.send(opt, HttpResponse.BodyHandlers.ofString());
        assertEquals(204, optRes.statusCode());
        assertEquals("*", optRes.headers().firstValue("Access-Control-Allow-Origin").orElse(null));
        assertTrue(optRes.headers().firstValue("Access-Control-Expose-Headers").orElse("").contains("Mcp-Session-Id"));
    }

    private static BlockingQueue<String> startLineReader(InputStream in) {
        BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        Thread t = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    lines.offer(line);
                }
            } catch (Exception ignored) {
                // 客户端主动关闭流时 readLine 抛 IOException，正常结束并投递 EOF 哨兵
            } finally {
                lines.offer("__EOF__");
            }
        }, "sse-test-reader");
        t.setDaemon(true);
        t.start();
        return lines;
    }

    private static String readUntil(BlockingQueue<String> lines, long timeoutMs, String prefix) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            String line = lines.poll(Math.max(20L, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
            if (line == null) {
                break;
            }
            if (line.startsWith(prefix)) {
                return line;
            }
        }
        throw new AssertionError("超时未收到 SSE 行前缀 " + prefix);
    }

    private static void awaitCondition(long timeoutMs, java.util.function.BooleanSupplier cond, String msg) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) {
                return;
            }
            Thread.sleep(40L);
        }
        assertTrue(cond.getAsBoolean(), msg);
    }

    /** v0.8.44：GET /mcp SSE 流返回 200 text/event-stream，含初始注释、心跳、会话推送帧，DELETE 会话自动关流。 */
    @Test
    @SuppressWarnings("unchecked")
    void getMcpSseStreamHeartbeatMessageAndSessionDelete() throws Exception {
        HttpResponse<String> init = post("{\"jsonrpc\":\"2.0\",\"id\":9201,\"method\":\"initialize\",\"params\":{}}", null, TOKEN);
        assertEquals(200, init.statusCode());
        String sid = init.headers().firstValue("Mcp-Session-Id").orElseThrow();

        endpoint.setSseKeepAliveMillis(200L);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(base))
                    .header("Accept", "text/event-stream")
                    .header("Authorization", "Bearer " + TOKEN)
                    .header("Mcp-Session-Id", sid)
                    .GET().build();
            HttpResponse<InputStream> resp = CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, resp.statusCode());
            assertTrue(resp.headers().firstValue("Content-Type").orElse("").contains("text/event-stream"), String.valueOf(resp.headers().map()));
            assertTrue(resp.headers().firstValue("Cache-Control").orElse("").contains("no-cache"));
            assertEquals(sid, resp.headers().firstValue("Mcp-Session-Id").orElse(null));
            InputStream in = resp.body();
            BlockingQueue<String> lines = startLineReader(in);

            readUntil(lines, 3000, ": connected");
            assertTrue(endpoint.activeSseCount() >= 1);

            // 向会话队列投递 JSON-RPC 通知 → SSE 收到 event: message + data: {...}
            assertTrue(endpoint.enqueueSessionMessage(sid, Json.obj(
                    "jsonrpc", "2.0", "method", "notifications/message",
                    "params", Json.obj("level", "info", "data", "sse-probe-消息"))));
            readUntil(lines, 3000, "event: message");
            String dataLine = readUntil(lines, 2000, "data: ");
            Map<String, Object> pushed = map(MiniJson.parse(dataLine.substring(6).trim()));
            assertEquals("notifications/message", pushed.get("method"), pushed.toString());
            assertEquals("sse-probe-消息", map(pushed.get("params")).get("data"));

            // 心跳注释
            readUntil(lines, 3000, ": keepalive");

            // SSE 长连接保持期间 POST 请求仍能正常处理（缓存线程池不饥饿）
            HttpResponse<String> ping = post("{\"jsonrpc\":\"2.0\",\"id\":9202,\"method\":\"ping\"}", sid, TOKEN);
            assertEquals(200, ping.statusCode(), ping.body());

            // DELETE 会话 → 服务端自动结束该会话上的 SSE 流
            HttpRequest del = HttpRequest.newBuilder(URI.create(base)).header("Authorization", "Bearer " + TOKEN)
                    .header("Mcp-Session-Id", sid).DELETE().build();
            assertEquals(204, CLIENT.send(del, HttpResponse.BodyHandlers.ofString()).statusCode());
            readUntil(lines, 3000, "__EOF__");
            try {
                in.close();
            } catch (Exception ignored) {
            }
        } finally {
            endpoint.setSseKeepAliveMillis(15_000L);
        }
    }

    /** v0.8.52：SSE 帧带递增 id；带 Last-Event-ID 重连时只重放缺失事件且不与队列重复，后续实时事件继续按新 id 推送。 */
    @Test
    @SuppressWarnings("unchecked")
    void getMcpSseReplaysEventsAfterLastEventId() throws Exception {
        HttpResponse<String> init = post("{\"jsonrpc\":\"2.0\",\"id\":9301,\"method\":\"initialize\",\"params\":{}}", null, TOKEN);
        assertEquals(200, init.statusCode());
        String sid = init.headers().firstValue("Mcp-Session-Id").orElseThrow();

        assertTrue(endpoint.enqueueSessionMessage(sid, Json.obj("jsonrpc", "2.0", "method", "notifications/message",
                "params", Json.obj("level", "info", "data", "msg-1"))));
        assertTrue(endpoint.enqueueSessionMessage(sid, Json.obj("jsonrpc", "2.0", "method", "notifications/message",
                "params", Json.obj("level", "info", "data", "msg-2"))));

        endpoint.setSseKeepAliveMillis(500L);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(base))
                    .header("Accept", "text/event-stream")
                    .header("Authorization", "Bearer " + TOKEN)
                    .header("Mcp-Session-Id", sid)
                    .header("Last-Event-ID", "1")
                    .GET().build();
            HttpResponse<InputStream> resp = CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, resp.statusCode());
            InputStream in = resp.body();
            BlockingQueue<String> lines = startLineReader(in);
            readUntil(lines, 3000, ": connected");
            String idLine = readUntil(lines, 3000, "id: ");
            assertEquals("id: 2", idLine, "Last-Event-ID=1 应只重放 id 2，不重复 id 1: " + idLine);
            String dataLine = readUntil(lines, 2000, "data: ");
            Map<String, Object> replayed = map(MiniJson.parse(dataLine.substring(6).trim()));
            assertEquals("msg-2", map(replayed.get("params")).get("data"), replayed.toString());

            // 重连后的实时事件继续按会话内递增 id 推送
            assertTrue(endpoint.enqueueSessionMessage(sid, Json.obj("jsonrpc", "2.0", "method", "notifications/message",
                    "params", Json.obj("level", "info", "data", "msg-3"))));
            assertEquals("id: 3", readUntil(lines, 3000, "id: "));
            Map<String, Object> live = map(MiniJson.parse(readUntil(lines, 2000, "data: ").substring(6).trim()));
            assertEquals("msg-3", map(live.get("params")).get("data"), live.toString());

            HttpRequest del = HttpRequest.newBuilder(URI.create(base)).header("Authorization", "Bearer " + TOKEN)
                    .header("Mcp-Session-Id", sid).DELETE().build();
            assertEquals(204, CLIENT.send(del, HttpResponse.BodyHandlers.ofString()).statusCode());
            readUntil(lines, 3000, "__EOF__");
            try {
                in.close();
            } catch (Exception ignored) {
            }
        } finally {
            endpoint.setSseKeepAliveMillis(15_000L);
        }
    }

    /** v0.8.53：Last-Event-ID 超前或非法时不清空会话队列，尚未消费的事件仍按原 id 推送。 */
    @Test
    void getMcpSseKeepsQueuedEventsWhenLastEventIdIsUnknown() throws Exception {
        HttpResponse<String> init = post("{\"jsonrpc\":\"2.0\",\"id\":9302,\"method\":\"initialize\",\"params\":{}}", null, TOKEN);
        assertEquals(200, init.statusCode());
        String sid = init.headers().firstValue("Mcp-Session-Id").orElseThrow();
        assertTrue(endpoint.enqueueSessionMessage(sid, Json.obj("jsonrpc", "2.0", "method", "notifications/message",
                "params", Json.obj("level", "info", "data", "queued-1"))));

        endpoint.setSseKeepAliveMillis(500L);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(base))
                    .header("Accept", "text/event-stream")
                    .header("Authorization", "Bearer " + TOKEN)
                    .header("Mcp-Session-Id", sid)
                    .header("Last-Event-ID", "999")
                    .GET().build();
            HttpResponse<InputStream> resp = CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, resp.statusCode());
            InputStream in = resp.body();
            BlockingQueue<String> lines = startLineReader(in);
            readUntil(lines, 3000, ": connected");
            assertEquals("id: 1", readUntil(lines, 3000, "id: "));
            Map<String, Object> data = map(MiniJson.parse(readUntil(lines, 2000, "data: ").substring(6).trim()));
            assertEquals("queued-1", map(data.get("params")).get("data"), data.toString());

            HttpRequest del = HttpRequest.newBuilder(URI.create(base)).header("Authorization", "Bearer " + TOKEN)
                    .header("Mcp-Session-Id", sid).DELETE().build();
            assertEquals(204, CLIENT.send(del, HttpResponse.BodyHandlers.ofString()).statusCode());
            readUntil(lines, 3000, "__EOF__");
            try {
                in.close();
            } catch (Exception ignored) {
            }
        } finally {
            endpoint.setSseKeepAliveMillis(15_000L);
        }
    }

    /** v0.8.52：SSE 并发上限可由系统属性配置，超限返回 503。 */
    @Test
    void getMcpSseMaxStreamsIsConfigurable() throws Exception {
        System.setProperty("codegraph.sse.maxStreams", "1");
        McpHttpEndpoint ep = new McpHttpEndpoint(dbFile, "127.0.0.1", 0, "/mcp", TOKEN);
        ep.start();
        try {
            String b = "http://127.0.0.1:" + ep.boundPort() + "/mcp";
            HttpRequest first = HttpRequest.newBuilder(URI.create(b)).header("Accept", "text/event-stream")
                    .header("Authorization", "Bearer " + TOKEN).GET().build();
            HttpResponse<InputStream> r1 = CLIENT.send(first, HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, r1.statusCode());
            BlockingQueue<String> lines = startLineReader(r1.body());
            readUntil(lines, 3000, ": connected");
            HttpRequest second = HttpRequest.newBuilder(URI.create(b)).header("Accept", "text/event-stream")
                    .header("Authorization", "Bearer " + TOKEN).GET().build();
            HttpResponse<String> r2 = CLIENT.send(second, HttpResponse.BodyHandlers.ofString());
            assertEquals(503, r2.statusCode(), r2.body());
            assertTrue(r2.body().contains("codegraph.sse.maxStreams"), r2.body());
            try {
                r1.body().close();
            } catch (Exception ignored) {
            }
        } finally {
            ep.stop();
            System.clearProperty("codegraph.sse.maxStreams");
        }
    }

    /** v0.8.44：SSE 鉴权/未知会话/Accept 校验；无会话头的独立 SSE 流在客户端断开时回收连接。 */
    @Test
    void getMcpSseAuthValidationAndStandaloneCleanup() throws Exception {
        // 无 token → 401
        HttpRequest noAuth = HttpRequest.newBuilder(URI.create(base)).header("Accept", "text/event-stream").GET().build();
        assertEquals(401, CLIENT.send(noAuth, HttpResponse.BodyHandlers.ofString()).statusCode());
        // 未知会话头 → 404
        HttpRequest badSid = HttpRequest.newBuilder(URI.create(base)).header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + TOKEN).header("Mcp-Session-Id", "no-such-sse-session").GET().build();
        assertEquals(404, CLIENT.send(badSid, HttpResponse.BodyHandlers.ofString()).statusCode());
        // Accept 不含 event-stream → 405
        HttpRequest jsonOnly = HttpRequest.newBuilder(URI.create(base)).header("Accept", "application/json")
                .header("Authorization", "Bearer " + TOKEN).GET().build();
        assertEquals(405, CLIENT.send(jsonOnly, HttpResponse.BodyHandlers.ofString()).statusCode());

        // 无会话头独立流：200 + 收到初始注释，客户端关闭后服务端回收 activeSseCount
        endpoint.setSseKeepAliveMillis(150L);
        try {
            HttpRequest standalone = HttpRequest.newBuilder(URI.create(base)).header("Accept", "text/event-stream, */*;q=0.8")
                    .header("Authorization", "Bearer " + TOKEN).GET().build();
            HttpResponse<InputStream> resp = CLIENT.send(standalone, HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, resp.statusCode());
            InputStream in = resp.body();
            BlockingQueue<String> lines = startLineReader(in);
            readUntil(lines, 3000, ": connected");
            assertTrue(endpoint.activeSseCount() >= 1);
            in.close();
            awaitCondition(3000, () -> endpoint.activeSseCount() == 0, "客户端断开后 SSE 连接应被回收");
        } finally {
            endpoint.setSseKeepAliveMillis(15_000L);
        }
    }

    @Test
    void jsonRpcNullIdAndNotificationWithoutSession() throws Exception {
        // 回归（v0.8.22）：id:null 是请求而非通知；无会话的通知不应回错误包（202 空体）；缺会话请求应 400
        HttpResponse<String> init = post("{\"jsonrpc\":\"2.0\",\"id\":100,\"method\":\"initialize\",\"params\":{}}", null, TOKEN);
        assertEquals(200, init.statusCode());
        String sid = init.headers().firstValue("Mcp-Session-Id").orElse(null);
        assertNotNull(sid);

        HttpResponse<String> nullId = post("{\"jsonrpc\":\"2.0\",\"id\":null,\"method\":\"ping\"}", sid, TOKEN);
        assertEquals(200, nullId.statusCode());
        Map<String, Object> body = parse(nullId.body());
        assertTrue(body.containsKey("result"), nullId.body());
        assertTrue(body.containsKey("id"), nullId.body());
        assertEquals(null, body.get("id"));

        HttpResponse<String> notif = post("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", null, TOKEN);
        assertEquals(202, notif.statusCode());
        assertEquals("", notif.body());

        HttpResponse<String> missing = post("{\"jsonrpc\":\"2.0\",\"id\":101,\"method\":\"ping\"}", null, TOKEN);
        assertEquals(400, missing.statusCode());
        assertTrue(parse(missing.body()).containsKey("error"), missing.body());
    }

    @Test
    void toolsListAndCallMatchStdioSemantics() throws Exception {
        HttpResponse<String> list = post("{\"jsonrpc\":\"2.0\",\"id\":10,\"method\":\"tools/list\"}", sessionId, TOKEN);
        assertEquals(200, list.statusCode());
        List<?> tools = (List<?>) map(parse(list.body()).get("result")).get("tools");
        List<String> names = tools.stream().map(t -> String.valueOf(map(t).get("name"))).sorted().toList();
        assertEquals(List.of("affected-tests", "callers", "change-context", "explore", "impact", "index-status", "overview", "sync"), names);
        // 回归（v0.8.17）：change-context schema 缺 head（与 CLI --head / handler 读取不一致）
        boolean hasHead = false;
        for (Object t : tools) {
            Map<String, Object> tm = map(t);
            if ("change-context".equals(tm.get("name")) && String.valueOf(tm.get("inputSchema")).contains("head={")) {
                hasHead = true;
            }
        }
        assertTrue(hasHead, "change-context schema 应包含 head: " + tools);

        // tools/call explore
        HttpResponse<String> call = post("{\"jsonrpc\":\"2.0\",\"id\":11,\"method\":\"tools/call\",\"params\":{\"name\":\"explore\",\"arguments\":{\"query\":\"placeOrder\",\"maxTokens\":2000}}}", sessionId, TOKEN);
        assertEquals(200, call.statusCode());
        Map<String, Object> callRes = map(parse(call.body()).get("result"));
        assertEquals(Boolean.FALSE, callRes.get("isError"));
        List<?> content = (List<?>) callRes.get("content");
        String text = String.valueOf(map(content.get(0)).get("text"));
        assertTrue(text.contains("placeOrder"), text.substring(0, Math.min(200, text.length())));

        // 未知工具 -> JSON-RPC -32602，消息带真实工具名
        HttpResponse<String> unknown = post("{\"jsonrpc\":\"2.0\",\"id\":12,\"method\":\"tools/call\",\"params\":{\"name\":\"unknown_tool\",\"arguments\":{}}}", sessionId, TOKEN);
        Map<String, Object> err = map(parse(unknown.body()).get("error"));
        assertEquals(-32602.0, ((Number) err.get("code")).doubleValue());
        assertTrue(String.valueOf(err.get("message")).contains("unknown_tool"), unknown.body());

        // 业务错误（符号不存在）-> 200 + result.isError=true（不是协议错误）
        HttpResponse<String> missing = post("{\"jsonrpc\":\"2.0\",\"id\":13,\"method\":\"tools/call\",\"params\":{\"name\":\"callers\",\"arguments\":{\"symbol\":\"nonexistent_xyz_999\"}}}", sessionId, TOKEN);
        assertEquals(200, missing.statusCode());
        Map<String, Object> missRes = map(parse(missing.body()).get("result"));
        // 与 stdio 版一致：业务错误以 payload.error 返回（isError=false），协议层错误才是 JSON-RPC error
        assertTrue(String.valueOf(map(((List<?>) missRes.get("content")).get(0)).get("text")).contains("未找到符号"), missing.body());

        // 资源：list + read(codegraph://skill) + 未知资源
        HttpResponse<String> rl = post("{\"jsonrpc\":\"2.0\",\"id\":14,\"method\":\"resources/list\"}", sessionId, TOKEN);
        List<?> resources = (List<?>) map(parse(rl.body()).get("result")).get("resources");
        assertEquals("codegraph://skill", map(resources.get(0)).get("uri"));
        HttpResponse<String> rr = post("{\"jsonrpc\":\"2.0\",\"id\":15,\"method\":\"resources/read\",\"params\":{\"uri\":\"codegraph://skill\"}}", sessionId, TOKEN);
        String skill = String.valueOf(map(((List<?>) map(parse(rr.body()).get("result")).get("contents")).get(0)).get("text"));
        assertTrue(skill.contains("explore") && skill.length() > 500);
        HttpResponse<String> badRes = post("{\"jsonrpc\":\"2.0\",\"id\":16,\"method\":\"resources/read\",\"params\":{\"uri\":\"codegraph://nope\"}}", sessionId, TOKEN);
        assertEquals(-32002.0, ((Number) map(parse(badRes.body()).get("error")).get("code")).doubleValue());

        // 未知方法 -> -32601；ping -> {}
        HttpResponse<String> nope = post("{\"jsonrpc\":\"2.0\",\"id\":17,\"method\":\"foo/bar\"}", sessionId, TOKEN);
        assertEquals(-32601.0, ((Number) map(parse(nope.body()).get("error")).get("code")).doubleValue());
        HttpResponse<String> ping = post("{\"jsonrpc\":\"2.0\",\"id\":18,\"method\":\"ping\"}", sessionId, TOKEN);
        assertTrue(parse(ping.body()).containsKey("result"));

        // 回归（v0.8.18）：HTTP tools/call 此前不按 inputSchema 校验，未知参数/越界/小数/非法枚举被静默接受
        String[][] invalidCalls = {
                {"{\"query\":\"placeOrder\",\"bogus\":1}", "未知参数"},
                {"{\"limit\":8}", "缺少必需参数"},
                {"{\"query\":\"placeOrder\",\"limit\":999}", "不能大于"},
                {"{\"query\":\"placeOrder\",\"limit\":8.5}", "需要是整数"},
                {"{\"query\":\"placeOrder\",\"mode\":\"bogus\"}", "仅接受"},
                {"{\"query\":\"placeOrder\",\"compact\":\"maybe\"}", "需要是布尔值"}
        };
        for (int i = 0; i < invalidCalls.length; i++) {
            HttpResponse<String> bad = post("{\"jsonrpc\":\"2.0\",\"id\":" + (30 + i)
                    + ",\"method\":\"tools/call\",\"params\":{\"name\":\"explore\",\"arguments\":"
                    + invalidCalls[i][0] + "}}", sessionId, TOKEN);
            assertEquals(200, bad.statusCode(), bad.body());
            Map<String, Object> br = map(parse(bad.body()).get("result"));
            assertEquals(Boolean.TRUE, br.get("isError"), "应触发 schema 校验错误: " + invalidCalls[i][0] + " -> " + bad.body());
            assertTrue(String.valueOf(map(((List<?>) br.get("content")).get(0)).get("text"))
                    .contains(invalidCalls[i][1]), bad.body());
        }
        // v0.8.15 容错仍保留：整数值字符串浮点与布尔字面量
        HttpResponse<String> coerced = post("{\"jsonrpc\":\"2.0\",\"id\":40,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"explore\",\"arguments\":{\"query\":\"placeOrder\",\"limit\":\"3.0\",\"compact\":\"yes\"}}}",
                sessionId, TOKEN);
        assertEquals(Boolean.FALSE, map(parse(coerced.body()).get("result")).get("isError"), coerced.body());

        // 回归（v0.8.19）：arguments 非对象、数组元素类型与可选参数 null 此前未校验
        HttpResponse<String> nonObject = post("{\"jsonrpc\":\"2.0\",\"id\":41,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"overview\",\"arguments\":\"oops\"}}", sessionId, TOKEN);
        Map<String, Object> nonObjRes = map(parse(nonObject.body()).get("result"));
        assertEquals(Boolean.TRUE, nonObjRes.get("isError"), nonObject.body());
        assertTrue(String.valueOf(map(((List<?>) nonObjRes.get("content")).get(0)).get("text")).contains("JSON 对象"), nonObject.body());

        HttpResponse<String> badItems = post("{\"jsonrpc\":\"2.0\",\"id\":42,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"change-context\",\"arguments\":{\"files\":[123]}}}", sessionId, TOKEN);
        Map<String, Object> badItemsRes = map(parse(badItems.body()).get("result"));
        assertEquals(Boolean.TRUE, badItemsRes.get("isError"), badItems.body());
        assertTrue(String.valueOf(map(((List<?>) badItemsRes.get("content")).get(0)).get("text")).contains("字符串数组"), badItems.body());

        HttpResponse<String> nullOptional = post("{\"jsonrpc\":\"2.0\",\"id\":43,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"explore\",\"arguments\":{\"query\":\"placeOrder\",\"mode\":null}}}", sessionId, TOKEN);
        Map<String, Object> nullRes = map(parse(nullOptional.body()).get("result"));
        assertEquals(Boolean.TRUE, nullRes.get("isError"), nullOptional.body());
        assertTrue(String.valueOf(map(((List<?>) nullRes.get("content")).get(0)).get("text")).contains("不能为 null"), nullOptional.body());

        // DELETE 结束会话后，再用同一会话应 404
        HttpRequest del = HttpRequest.newBuilder(URI.create(base)).header("Authorization", "Bearer " + TOKEN)
                .header("Mcp-Session-Id", sessionId).DELETE().build();
        assertEquals(204, CLIENT.send(del, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, post("{\"jsonrpc\":\"2.0\",\"id\":19,\"method\":\"tools/list\"}", sessionId, TOKEN).statusCode());
    }

    @Test
    void requestBodyWithUtf8BomIsAccepted() throws Exception {
        // 回归（v0.8.35）：请求体带 UTF-8 BOM 时 MiniJson 直接失败返回 400（部分客户端/代理会带 BOM）
        HttpResponse<String> init = post("\uFEFF{\"jsonrpc\":\"2.0\",\"id\":9001,\"method\":\"initialize\",\"params\":{}}", null, TOKEN);
        assertEquals(200, init.statusCode(), init.body());
        Map<String, Object> r = map(parse(init.body()).get("result"));
        assertEquals("codegraph-mcp", map(r.get("serverInfo")).get("name"), init.body());
    }

    @Test
    void blankToolArgumentsAreRejectedInsteadOfFallingBackToDefaults() throws Exception {
        // 回归（v0.8.36）：tools/call 显式空白/空数组此前被当作缺省：
        // coverage="" 静默变成 @stored；base/head="" 静默看工作区；files=[] 静默退回 git 工作区模式
        HttpResponse<String> init = post("{\"jsonrpc\":\"2.0\",\"id\":9100,\"method\":\"initialize\",\"params\":{}}", null, TOKEN);
        assertEquals(200, init.statusCode(), init.body());
        String sid = init.headers().firstValue("Mcp-Session-Id").orElse(null);
        assertNotNull(sid);

        String[][] cases = {
                {"affected-tests", "{\"symbol\":\"PricingCalculator#calculate\",\"coverage\":\"  \"}", "参数 coverage 不能为空"},
                {"change-context", "{\"base\":\"  \"}", "参数 base 不能为空"},
                {"change-context", "{\"head\":\"\"}", "参数 head 不能为空"},
                {"change-context", "{\"files\":[]}", "参数 files 不能为空"},
                {"change-context", "{\"files\":[\"\",\"  \"]}", "参数 files 不能为空"}
        };
        for (int i = 0; i < cases.length; i++) {
            HttpResponse<String> bad = post("{\"jsonrpc\":\"2.0\",\"id\":" + (9110 + i) + ",\"method\":\"tools/call\","
                    + "\"params\":{\"name\":\"" + cases[i][0] + "\",\"arguments\":" + cases[i][1] + "}}", sid, TOKEN);
            assertEquals(200, bad.statusCode(), bad.body());
            Map<String, Object> br = map(parse(bad.body()).get("result"));
            assertEquals(Boolean.TRUE, br.get("isError"), "应触发空值参数错误: " + cases[i][1] + " -> " + bad.body());
            String text = String.valueOf(map(((List<?>) br.get("content")).get(0)).get("text"));
            assertTrue(text.contains(cases[i][2]), cases[i][1] + " -> " + text);
        }
        // 省略 coverage / 合法 files 仍正常（缺省不被误伤）
        HttpResponse<String> okFiles = post("{\"jsonrpc\":\"2.0\",\"id\":9120,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"change-context\",\"arguments\":{\"files\":[\"src/main/java/com/acme/shop/service/PricingCalculator.java\"]}}}",
                sid, TOKEN);
        assertEquals(Boolean.FALSE, map(parse(okFiles.body()).get("result")).get("isError"), okFiles.body());
        HttpResponse<String> okStatic = post("{\"jsonrpc\":\"2.0\",\"id\":9121,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"affected-tests\",\"arguments\":{\"symbol\":\"PricingCalculator#calculate\"}}}",
                sid, TOKEN);
        assertEquals(Boolean.FALSE, map(parse(okStatic.body()).get("result")).get("isError"), okStatic.body());
    }

    /** v0.8.54：POST /mcp 在客户端显式优先 text/event-stream 时返回分块 SSE 流（含 id/event/data/: done）。 */
    @Test
    @SuppressWarnings("unchecked")
    void postInitializeReturnsSseStreamWhenAcceptPrefersEventStream() throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base))
                .header("Accept", "text/event-stream, application/json;q=0.5")
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + TOKEN)
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"jsonrpc\":\"2.0\",\"id\":9401,\"method\":\"initialize\",\"params\":{}}", StandardCharsets.UTF_8))
                .build();
        HttpResponse<InputStream> resp = CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
        assertEquals(200, resp.statusCode());
        assertTrue(resp.headers().firstValue("Content-Type").orElse("").contains("text/event-stream"),
                String.valueOf(resp.headers().map()));
        assertTrue(resp.headers().firstValue("Mcp-Session-Id").isPresent(), "SSE 模式也需返回会话 id");
        BlockingQueue<String> lines = startLineReader(resp.body());
        assertEquals("id: 1", readUntil(lines, 3000, "id: "));
        assertEquals("event: message", readUntil(lines, 2000, "event: message"));
        Map<String, Object> msg = map(MiniJson.parse(readUntil(lines, 2000, "data: ").substring(6).trim()));
        assertEquals("9401", String.valueOf(msg.get("id")));
        assertTrue(map(msg.get("result")).containsKey("serverInfo"), msg.toString());
        readUntil(lines, 3000, ": done");
        readUntil(lines, 3000, "__EOF__");
    }

    /** v0.8.54：批量 POST 的 SSE 模式逐条推送响应帧；并列等权 Accept 仍保持一次性 JSON。 */
    @Test
    @SuppressWarnings("unchecked")
    void postBatchSseStreamsSeparateFramesAndEqualAcceptKeepsJson() throws Exception {
        HttpResponse<String> init = post("{\"jsonrpc\":\"2.0\",\"id\":9410,\"method\":\"initialize\",\"params\":{}}", null, TOKEN);
        assertEquals(200, init.statusCode());
        String sid = init.headers().firstValue("Mcp-Session-Id").orElseThrow();

        String batch = "[{\"jsonrpc\":\"2.0\",\"id\":9411,\"method\":\"ping\"},"
                + "{\"jsonrpc\":\"2.0\",\"id\":9412,\"method\":\"tools/list\"}]";
        HttpRequest sseReq = HttpRequest.newBuilder(URI.create(base))
                .header("Accept", "application/json;q=0, text/event-stream")
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + TOKEN)
                .header("Mcp-Session-Id", sid)
                .POST(HttpRequest.BodyPublishers.ofString(batch, StandardCharsets.UTF_8))
                .build();
        HttpResponse<InputStream> resp = CLIENT.send(sseReq, HttpResponse.BodyHandlers.ofInputStream());
        assertEquals(200, resp.statusCode());
        assertTrue(resp.headers().firstValue("Content-Type").orElse("").contains("text/event-stream"));
        BlockingQueue<String> lines = startLineReader(resp.body());
        assertEquals("id: 1", readUntil(lines, 3000, "id: "));
        assertEquals("event: message", readUntil(lines, 2000, "event: message"));
        Map<String, Object> first = map(MiniJson.parse(readUntil(lines, 2000, "data: ").substring(6).trim()));
        assertEquals("9411", String.valueOf(first.get("id")), first.toString());
        assertEquals("id: 2", readUntil(lines, 2000, "id: "));
        assertEquals("event: message", readUntil(lines, 2000, "event: message"));
        Map<String, Object> second = map(MiniJson.parse(readUntil(lines, 2000, "data: ").substring(6).trim()));
        assertEquals("9412", String.valueOf(second.get("id")), second.toString());
        assertTrue(map(second.get("result")).containsKey("tools"), second.toString());
        readUntil(lines, 3000, ": done");
        readUntil(lines, 3000, "__EOF__");

        // 并列等权 Accept（现有 MCP 客户端常见写法）仍返回一次性 JSON 数组
        HttpResponse<String> jsonResp = post(batch, sid, TOKEN);
        assertEquals(200, jsonResp.statusCode());
        assertTrue(jsonResp.headers().firstValue("Content-Type").orElse("").contains("application/json"));
        assertTrue(jsonResp.body().startsWith("["), jsonResp.body());
    }
}
