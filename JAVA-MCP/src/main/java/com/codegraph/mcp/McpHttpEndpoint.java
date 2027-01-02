package com.codegraph.mcp;

import com.codegraph.analysis.AnalysisService;
import com.codegraph.graph.ChangeContextService;
import com.codegraph.graph.Database;
import com.codegraph.graph.FreshnessManager;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.util.Json;
import com.codegraph.util.MiniJson;
import com.codegraph.util.Text;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * v0.7.0（M-4）：MCP Streamable HTTP 传输端点（POST /mcp，单条 JSON-RPC 或批量数组；JSON 响应模式）。
 *
 * <p>对应 MCP 2025-03-26 / 2025-06-18 的 Streamable HTTP 传输：
 * <ul>
 *   <li>{@code POST /mcp}：JSON-RPC 请求/通知；{@code initialize} 返回 {@code Mcp-Session-Id} 响应头，
 *       后续请求必须携带该头（缺失 400、未知 404）；纯通知返回 202；请求返回 200 + {@code application/json}。</li>
 *   <li>{@code GET /mcp}：SSE 推送流（Accept 含 text/event-stream 时返回 200 {@code text/event-stream}，
 *       含初始注释与周期心跳、会话通知队列消息；会话删除/失效时自动结束；显式只接受 JSON 的 Accept 返回 405）。</li>
 *   <li>{@code DELETE /mcp}：结束会话（204；未知会话 404）。</li>
 *   <li>可选鉴权：配置 token 后要求 {@code Authorization: Bearer <token>}，否则 401。</li>
 * </ul>
 *
 * <p>工具语义与 stdio 版一致（同一批 service 调用与参数默认值）；POST 响应保持 application/json，GET 提供 SSE 推送通道。
 */
public final class McpHttpEndpoint {

    private static final Logger log = LoggerFactory.getLogger(McpHttpEndpoint.class);

    private static final int DEFAULT_MAX_TOKENS = 4000;
    private static final int MAX_BODY_BYTES = 1 << 20;
    private static final Set<String> SUPPORTED_PROTOCOLS = Set.of("2025-06-18", "2025-03-26", "2024-11-05");
    private static final String LATEST_PROTOCOL = "2025-06-18";
    private static final String SKILL_URI = "codegraph://skill";
    private static final int DEFAULT_MAX_SSE_STREAMS = 64;
    private static final int MAX_SSE_EVENT_HISTORY = 256;
    private static final long DEFAULT_SSE_KEEPALIVE_MS = 15_000L;

    private final Path dbPath;
    private final String path;
    private final String host;
    private final int port;
    private final String token;
    private final String dbDisplay;
    private final int maxSseStreams;

    private Database db;
    private GraphQueryService service;
    private ChangeContextService changeService;
    private FreshnessManager freshness;
    private AnalysisService analysis;
    private final Object queryLock = new Object();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    /** 各会话的服务端推送消息队列（SSE 事件，带单调递增 id 供 Last-Event-ID 重放），由 GET SSE 流消费。 */
    private final Map<String, BlockingQueue<SseEvent>> sessionQueues = new ConcurrentHashMap<>();
    /** 各会话最近 SSE 事件历史（最多 {@link #MAX_SSE_EVENT_HISTORY} 条），用于 Last-Event-ID 断线重放。 */
    private final Map<String, EventLog> sessionLogs = new ConcurrentHashMap<>();
    private final Map<String, SseConnection> sseConnections = new ConcurrentHashMap<>();
    private volatile boolean running = true;
    private volatile long sseKeepAliveMs = DEFAULT_SSE_KEEPALIVE_MS;
    private HttpServer server;
    private ExecutorService executor;

    private record SseEvent(long id, String data) {
    }

    /** 会话级 SSE 事件日志：追加时分配会话内递增 id，仅保留最近若干条供 Last-Event-ID 重放。 */
    private static final class EventLog {
        private final java.util.ArrayDeque<SseEvent> events = new java.util.ArrayDeque<>();
        private long nextId = 1;

        synchronized SseEvent append(String data) {
            SseEvent e = new SseEvent(nextId++, data);
            events.addLast(e);
            while (events.size() > MAX_SSE_EVENT_HISTORY) {
                events.removeFirst();
            }
            return e;
        }

        synchronized long latestId() {
            return nextId - 1;
        }

        synchronized List<SseEvent> after(String lastEventId) {
            long since;
            try {
                since = Long.parseLong(lastEventId.trim());
            } catch (RuntimeException e) {
                return List.of();
            }
            List<SseEvent> out = new ArrayList<>();
            for (SseEvent e : events) {
                if (e.id() > since) {
                    out.add(e);
                }
            }
            return out;
        }
    }

    private static final class SseConnection {
        final String sessionId;
        volatile OutputStream out;
        volatile boolean closed = false;

        SseConnection(String sessionId) {
            this.sessionId = sessionId;
        }
    }

    private record Session(String id, String protocolVersion, long createdAt, long lastSeen) {
    }

    public McpHttpEndpoint(Path dbPath, String host, int port, String path, String token) {
        this.dbPath = dbPath.toAbsolutePath().normalize();
        this.dbDisplay = this.dbPath.toString().replace('\\', '/');
        this.host = host == null || host.isBlank() ? "127.0.0.1" : host;
        this.port = port;
        this.path = path == null || path.isBlank() ? "/mcp" : (path.startsWith("/") ? path : "/" + path);
        this.token = token == null || token.isBlank() ? null : token;
        // v0.8.52：SSE 并发上限可配置（系统属性 codegraph.sse.maxStreams 或环境变量 CODEGRAPH_SSE_MAX_STREAMS，1..4096）
        int maxStreams = DEFAULT_MAX_SSE_STREAMS;
        String cfg = System.getProperty("codegraph.sse.maxStreams");
        if (cfg == null || cfg.isBlank()) {
            cfg = System.getenv("CODEGRAPH_SSE_MAX_STREAMS");
        }
        if (cfg != null && !cfg.isBlank()) {
            try {
                maxStreams = Math.max(1, Math.min(4096, Integer.parseInt(cfg.trim())));
            } catch (NumberFormatException ignored) {
                maxStreams = DEFAULT_MAX_SSE_STREAMS;
            }
        }
        this.maxSseStreams = maxStreams;
    }

    /** 打开图谱库并构造服务（幂等；{@link #start()} 会自动调用）。 */
    public synchronized void init() {
        if (db != null) {
            return;
        }
        db = Database.open(dbPath);
        GraphStore store = new GraphStore(db);
        service = new GraphQueryService(store, dbDisplay);
        changeService = new ChangeContextService(store, service, dbDisplay);
        freshness = new FreshnessManager(store, dbPath);
        analysis = new AnalysisService(store, dbDisplay);
    }

    /** 启动端点（阻塞直到 {@link #stop()}）。 */
    public void run() throws IOException {
        init();
        start();
        log.info("CodeGraph MCP Streamable HTTP 已启动: http://{}:{}{}（db={}，鉴权={}）",
                host, port, path, dbPath, token == null ? "未启用（仅建议绑定 127.0.0.1）" : "Bearer token");
        Runtime.getRuntime().addShutdownHook(new Thread(this::stop, "codegraph-http-mcp-shutdown"));
    }

    /** 启动 HTTP 监听（测试用；port=0 时由系统分配，随后用 {@link #boundPort()} 获取）。 */
    public void start() throws IOException {
        init();
        server = HttpServer.create(new InetSocketAddress(host, port), 0);
        running = true;
        // 缓存守护线程池：长驻的 GET SSE 连接每条占用一个线程，不能让它们耗尽固定池导致 POST 请求饥饿
        executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "codegraph-mcp-http");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(executor);
        server.createContext(path, this::handle);
        server.start();
    }

    public int boundPort() {
        return server == null ? port : server.getAddress().getPort();
    }

    public String path() {
        return path;
    }

    public void stop() {
        running = false;
        for (SseConnection c : sseConnections.values()) {
            c.closed = true;
            if (c.out != null) {
                try {
                    c.out.close();
                } catch (IOException ignored) {
                    // ignore
                }
            }
        }
        sseConnections.clear();
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        if (db != null) {
            try {
                db.close();
            } catch (Exception ignored) {
                // ignore
            }
            db = null;
        }
    }

    // ------------------------------------------------------------------ HTTP 分发

    private void handle(HttpExchange ex) throws IOException {
        try {
            cors(ex);
            String method = ex.getRequestMethod().toUpperCase();
            String reqPath = ex.getRequestURI().getPath();
            if ("OPTIONS".equals(method)) {
                ex.getResponseHeaders().set("Allow", "POST, GET, DELETE, OPTIONS");
                send(ex, 204, "text/plain; charset=utf-8", new byte[0]);
                return;
            }
            if (!reqPath.equals(path) && !reqPath.equals(path + "/")) {
                sendJson(ex, 404, Json.obj("error", "未知路径，MCP 端点为 " + path));
                return;
            }
            if (!authorized(ex)) {
                ex.getResponseHeaders().set("WWW-Authenticate", "Bearer realm=\"codegraph-mcp\"");
                sendJson(ex, 401, Json.obj("error", "unauthorized", "hint", "需要 Authorization: Bearer <token>"));
                return;
            }
            switch (method) {
                case "POST" -> handlePost(ex);
                case "DELETE" -> handleDelete(ex);
                case "GET" -> handleGetSse(ex);
                default -> {
                    ex.getResponseHeaders().set("Allow", "POST, GET, DELETE, OPTIONS");
                    sendJson(ex, 405, Json.obj("error", "仅支持 POST / GET / DELETE / OPTIONS"));
                }
            }
        } catch (Exception e) {
            log.error("MCP HTTP 处理失败", e);
            try {
                sendJson(ex, 500, Json.obj("error", "内部错误: " + e.getMessage()));
            } catch (IOException ignored) {
                // ignore
            }
        } finally {
            ex.close();
        }
    }

    private boolean authorized(HttpExchange ex) {
        if (token == null) {
            return true;
        }
        String h = ex.getRequestHeaders().getFirst("Authorization");
        return h != null && h.trim().equals("Bearer " + token);
    }

    @SuppressWarnings("unchecked")
    private void handlePost(HttpExchange ex) throws IOException {
        byte[] body = readBody(ex);
        if (body == null) {
            sendJson(ex, 413, Json.obj("error", "请求体过大（上限 1 MB）"));
            return;
        }
        Object parsed;
        try {
            // v0.8.35：容忍请求体开头的 UTF-8 BOM（此前 MiniJson 直接报「意外结束/键必须是字符串」→ 400）
            parsed = MiniJson.parse(Text.stripBom(new String(body, StandardCharsets.UTF_8)));
        } catch (Exception e) {
            sendJson(ex, 400, Json.obj("error", "请求体不是合法 JSON: " + e.getMessage()));
            return;
        }
        String sid = ex.getRequestHeaders().getFirst("Mcp-Session-Id");
        boolean isBatch = parsed instanceof List<?>;
        List<Object> messages = new ArrayList<>();
        if (parsed instanceof List<?> list) {
            for (Object o : list) {
                messages.add(o);
            }
        } else {
            messages.add(parsed);
        }
        if (messages.isEmpty()) {
            sendJson(ex, 400, Json.obj("error", "空的 JSON-RPC 批量请求"));
            return;
        }
        List<Object> responses = new ArrayList<>();
        boolean initialized = false;
        boolean missingSession = false;
        for (Object m : messages) {
            if (!(m instanceof Map<?, ?> mm)) {
                responses.add(error(null, -32600, "Invalid Request: 需要 JSON 对象"));
                continue;
            }
            Map<String, Object> msg = (Map<String, Object>) mm;
            Object idPresent = msg.get("id");
            // v0.8.22：JSON-RPC 以是否含 id 成员区分请求/通知；此前 id:null 被当成通知不回包
            boolean isRequest = msg.containsKey("id");
            String method = msg.get("method") == null ? null : String.valueOf(msg.get("method"));
            if (method == null) {
                responses.add(error(isRequest ? idPresent : null, -32600, "Invalid Request: 缺少 method"));
                continue;
            }
            Map<String, Object> params = msg.get("params") instanceof Map<?, ?> p ? (Map<String, Object>) p : Map.of();
            if ("initialize".equals(method)) {
                if (!isRequest) {
                    continue;
                }
                String pv = params.get("protocolVersion") == null ? LATEST_PROTOCOL : String.valueOf(params.get("protocolVersion"));
                String chosen = SUPPORTED_PROTOCOLS.contains(pv) ? pv : LATEST_PROTOCOL;
                String newId = UUID.randomUUID().toString();
                long now = System.currentTimeMillis();
                pruneSessions(now);
                sessions.put(newId, new Session(newId, chosen, now, now));
                sessionQueues.put(newId, new ArrayBlockingQueue<>(256));
                sessionLogs.put(newId, new EventLog());
                ex.getResponseHeaders().set("Mcp-Session-Id", newId);
                ex.getResponseHeaders().set("MCP-Protocol-Version", chosen);
                initialized = true;
                responses.add(result(idPresent, Json.obj(
                        "protocolVersion", chosen,
                        "capabilities", Json.obj(
                                "tools", Json.obj("listChanged", false),
                                "resources", Json.obj("subscribe", false, "listChanged", false)),
                        "serverInfo", Json.obj("name", "codegraph-mcp", "version", McpServerRunner.VERSION),
                        "instructions", McpServerRunner.INSTRUCTIONS)));
                continue;
            }
            if (sid == null || sid.isBlank()) {
                if (!isRequest) {
                    // 通知不需要响应体；无会话时同样静默忽略，由后续 202 响应收口
                    continue;
                }
                responses.add(error(idPresent, -32600, "缺少 Mcp-Session-Id：请先调用 initialize"));
                missingSession = true;
                continue;
            }
            Session session = sessions.get(sid);
            if (session == null) {
                sendJson(ex, 404, Json.obj("error", "会话不存在或已过期，请重新 initialize"));
                return;
            }
            sessions.put(sid, new Session(session.id(), session.protocolVersion(), session.createdAt(), System.currentTimeMillis()));
            if (!isRequest) {
                // 通知（notifications/initialized 等）不需要响应体
                continue;
            }
            responses.add(handleRequest(idPresent, method, params));
        }
        if (responses.isEmpty()) {
            // 只有通知：Streamable HTTP 规范要求 202 Accepted
            send(ex, 202, "application/json; charset=utf-8", new byte[0]);
            return;
        }
        if (missingSession && !initialized) {
            // v0.8.22：缺少会话的请求按 HTTP 400 返回 JSON-RPC 错误（此前返回 200）
            Object out = isBatch ? responses : responses.get(0);
            sendJson(ex, 400, out);
            return;
        }
        if (prefersPostSse(ex)) {
            // v0.8.54：客户端显式优先 text/event-stream 时，POST /mcp 以分块 SSE 流逐条返回 JSON-RPC 响应
            sendPostSse(ex, responses);
        } else {
            Object out = isBatch ? responses : responses.get(0);
            byte[] bytes = Json.compact(out).getBytes(StandardCharsets.UTF_8);
            send(ex, 200, "application/json; charset=utf-8", bytes);
        }
    }

    /**
     * v0.8.54：POST /mcp 响应模式协商（MCP Streamable HTTP 允许服务端在 application/json 与 text/event-stream 之间选择）。
     * 仅当客户端显式优先 {@code text/event-stream}（其 q 值大于 {@code application/json}，或只声明 SSE）时切到 SSE；
     * 默认仍返回一次性 JSON，保证同时声明两种类型且等权（如 {@code Accept: application/json, text/event-stream}）的现有客户端不变。
     */
    private static boolean prefersPostSse(HttpExchange ex) {
        String accept = ex.getRequestHeaders().getFirst("Accept");
        if (accept == null || accept.isBlank()) {
            return false;
        }
        double sse = -1.0;
        double json = -1.0;
        for (String part : accept.split(",")) {
            String p = part.trim().toLowerCase(java.util.Locale.ROOT);
            int semi = p.indexOf(';');
            String media = semi >= 0 ? p.substring(0, semi).trim() : p;
            double q = 1.0;
            if (semi >= 0) {
                for (String param : p.substring(semi + 1).split(";")) {
                    String[] kv = param.trim().split("=", 2);
                    if (kv.length == 2 && "q".equals(kv[0].trim())) {
                        try {
                            q = Double.parseDouble(kv[1].trim());
                        } catch (NumberFormatException ignored) {
                            q = 0.0;
                        }
                    }
                }
            }
            if ("text/event-stream".equals(media)) {
                sse = Math.max(sse, q);
            } else if ("application/json".equals(media)) {
                json = Math.max(json, q);
            }
        }
        return sse > 0.0 && (json < 0.0 || sse > json);
    }

    /** v0.8.54：POST /mcp 的 SSE 流式响应——每条 JSON-RPC 响应一个带递增 id 的 event: message 帧，末尾 : done 结束。 */
    private void sendPostSse(HttpExchange ex, List<Object> responses) throws IOException {
        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-cache, no-transform");
        ex.getResponseHeaders().set("X-Accel-Buffering", "no");
        ex.sendResponseHeaders(200, 0);
        try (OutputStream out = ex.getResponseBody()) {
            long id = 1;
            for (Object r : responses) {
                String data = Json.compact(r).replace("\r", "").replace("\n", "");
                writeSse(out, "id: " + (id++) + "\nevent: message\ndata: " + data + "\n\n");
            }
            writeSse(out, ": done\n\n");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> handleRequest(Object id, String method, Map<String, Object> params) {
        switch (method) {
            case "ping":
                return result(id, Map.of());
            case "tools/list":
                return result(id, Json.obj("tools", toolDefinitions()));
            case "tools/call": {
                String name = params.get("name") == null ? "" : String.valueOf(params.get("name"));
                Object rawArguments = params.get("arguments");
                Map<String, Object> tool = toolDefinitions().stream()
                        .filter(t -> name.equals(t.get("name"))).findFirst().orElse(null);
                if (tool == null) {
                    return error(id, -32602, "Unknown tool: " + name + "（可用: " + toolNames() + "）");
                }
                // v0.8.19：arguments 必须是 JSON 对象；此前非对象（字符串/数组/数字）被静默当作空参数继续执行
                if (rawArguments != null && !(rawArguments instanceof Map<?, ?>)) {
                    return result(id, Json.obj(
                            "content", List.of(Json.obj("type", "text",
                                    "text", Json.pretty(Json.obj("error", "参数 arguments 需要是 JSON 对象，实际为: " + rawArguments)))),
                            "isError", true));
                }
                Map<String, Object> args = rawArguments instanceof Map<?, ?> am
                        ? (Map<String, Object>) am : Map.of();
                // v0.8.18：stdio 由 MCP SDK 按 inputSchema 校验（additionalProperties=false / required / enum / 范围），
                // HTTP 端此前直接 dispatch，未知参数、越界数值、非法枚举被静默接受；此处补齐同口径校验
                @SuppressWarnings("unchecked")
                Map<String, Object> schema = tool.get("inputSchema") instanceof Map<?, ?> sm
                        ? (Map<String, Object>) sm : Map.of();
                String invalid = validateToolArguments(schema, args);
                if (invalid != null) {
                    return result(id, Json.obj(
                            "content", List.of(Json.obj("type", "text", "text", Json.pretty(Json.obj("error", invalid)))),
                            "isError", true));
                }
                try {
                    Map<String, Object> payload = dispatchTool(name, args);
                    return result(id, Json.obj(
                            "content", List.of(Json.obj("type", "text", "text", Json.pretty(payload))),
                            "isError", false));
                } catch (IllegalArgumentException e) {
                    return result(id, Json.obj(
                            "content", List.of(Json.obj("type", "text", "text", Json.pretty(Json.obj("error", e.getMessage())))),
                            "isError", true));
                } catch (Exception e) {
                    log.error("MCP HTTP 工具 {} 执行失败", name, e);
                    return result(id, Json.obj(
                            "content", List.of(Json.obj("type", "text",
                                    "text", Json.pretty(Json.obj("error", name + " 执行失败: " + e.getMessage())))),
                            "isError", true));
                }
            }
            case "resources/list":
                return result(id, Json.obj("resources", List.of(Json.obj(
                        "uri", SKILL_URI, "name", "codegraph-skill",
                        "description", "CodeGraph 使用技能（Markdown）：工具选择、symbol 写法、预算/精简参数、tier 与覆盖率读法。",
                        "mimeType", "text/markdown"))));
            case "resources/read": {
                String uri = params.get("uri") == null ? "" : String.valueOf(params.get("uri"));
                if (!SKILL_URI.equals(uri)) {
                    return error(id, -32002, "Resource not found: " + uri);
                }
                return result(id, Json.obj("contents", List.of(Json.obj(
                        "uri", SKILL_URI, "mimeType", "text/markdown", "text", McpServerRunner.loadSkill()))));
            }
            default:
                return error(id, -32601, "Method not found: " + method);
        }
    }

    /** v0.8.18：HTTP tools/call 按工具 inputSchema 校验参数（与 stdio SDK 校验口径对齐）。 */
    @SuppressWarnings("unchecked")
    private static String validateToolArguments(Map<String, Object> schema, Map<String, Object> args) {
        if (!Boolean.FALSE.equals(schema.get("additionalProperties"))) {
            return null;
        }
        Map<String, Object> props = schema.get("properties") instanceof Map<?, ?> pm
                ? (Map<String, Object>) pm : Map.of();
        if (schema.get("required") instanceof List<?> rl) {
            for (Object o : rl) {
                String k = String.valueOf(o);
                Object v = args.get(k);
                if (v == null || (v instanceof String s && s.isBlank())) {
                    return "缺少必需参数: " + k;
                }
            }
        }
        for (Map.Entry<String, Object> entry : args.entrySet()) {
            String k = entry.getKey();
            Object v = entry.getValue();
            if (!props.containsKey(k)) {
                return "未知参数: " + k + "（可用参数: " + props.keySet() + "）";
            }
            Map<String, Object> ps = props.get(k) instanceof Map<?, ?> pm
                    ? (Map<String, Object>) pm : Map.of();
            // v0.8.19：schema 声明了 type 的可选参数不接受 null（stdio SDK 同样按 schema 拒绝）
            if (v == null) {
                if (ps.get("type") != null) {
                    return "参数 " + k + " 不能为 null（需要类型 " + ps.get("type") + "）";
                }
                continue;
            }
            String err = validateArgValue(k, v, ps);
            if (err != null) {
                return err;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static String validateArgValue(String k, Object v, Map<String, Object> ps) {
        if (ps.get("enum") instanceof List<?> en && !en.isEmpty()) {
            String sv = String.valueOf(v);
            for (Object e : en) {
                if (sv.equals(String.valueOf(e))) {
                    return null;
                }
            }
            return "参数 " + k + " 仅接受 " + en + "，实际为: " + v;
        }
        String type = String.valueOf(ps.getOrDefault("type", ""));
        switch (type) {
            case "integer" -> {
                int iv;
                try {
                    iv = new ToolArgs(Map.of(k, v)).intValue(k, 0);
                } catch (IllegalArgumentException e) {
                    return e.getMessage();
                }
                if (ps.get("minimum") instanceof Number min && iv < min.intValue()) {
                    return "参数 " + k + " 不能小于 " + min.intValue() + "，实际为: " + v;
                }
                if (ps.get("maximum") instanceof Number max && iv > max.intValue()) {
                    return "参数 " + k + " 不能大于 " + max.intValue() + "，实际为: " + v;
                }
            }
            case "boolean" -> {
                try {
                    new ToolArgs(Map.of(k, v)).boolValue(k, false);
                } catch (IllegalArgumentException e) {
                    return e.getMessage();
                }
            }
            case "string" -> {
                if (v instanceof Map<?, ?> || v instanceof Collection<?> || v instanceof Boolean || v instanceof Number) {
                    return "参数 " + k + " 需要是字符串，实际为: " + v;
                }
            }
            case "array" -> {
                boolean stringItems = ps.get("items") instanceof Map<?, ?> im && "string".equals(String.valueOf(im.get("type")));
                if (v instanceof Collection<?> c) {
                    for (Object o : c) {
                        if (o instanceof Map<?, ?> || o instanceof Collection<?> || (stringItems && !(o instanceof String))) {
                            return "参数 " + k + " 需要是字符串数组，实际为: " + v;
                        }
                    }
                } else if (!(v instanceof String)) {
                    return "参数 " + k + " 需要是数组，实际为: " + v;
                }
            }
            default -> {
                // 其它类型按 handler 自身容错处理
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ GET SSE（Streamable HTTP）

    private void handleGetSse(HttpExchange ex) throws IOException {
        String accept = ex.getRequestHeaders().getFirst("Accept");
        if (accept != null && !accept.isBlank()) {
            String la = accept.toLowerCase(java.util.Locale.ROOT);
            if (!la.contains("text/event-stream") && !la.contains("*/*")) {
                // 规范允许：客户端不接受 text/event-stream 时返回 405，由 POST JSON 模式完成交互
                ex.getResponseHeaders().set("Allow", "POST, GET, DELETE, OPTIONS");
                sendJson(ex, 405, Json.obj("error", "GET SSE 流需要 Accept: text/event-stream（当前仅接受 " + accept
                        + "）；查询/工具调用请用 POST " + path));
                return;
            }
        }
        String sid = ex.getRequestHeaders().getFirst("Mcp-Session-Id");
        if (sid != null && !sid.isBlank()) {
            sid = sid.trim();
            if (!sessions.containsKey(sid)) {
                sendJson(ex, 404, Json.obj("error", "会话不存在或已过期，请重新 initialize"));
                return;
            }
            ex.getResponseHeaders().set("Mcp-Session-Id", sid);
        } else {
            sid = null; // 无会话头的独立 SSE 监听流（接收 keepalive 与后续扩展的全局推送）
        }
        if (sseConnections.size() >= maxSseStreams) {
            sendJson(ex, 503, Json.obj("error", "SSE 并发连接数已达上限（" + maxSseStreams
                    + "），请稍后重试（可用系统属性 codegraph.sse.maxStreams 或环境变量 CODEGRAPH_SSE_MAX_STREAMS 调整）"));
            return;
        }

        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-cache, no-transform");
        ex.getResponseHeaders().set("Connection", "keep-alive");
        ex.getResponseHeaders().set("X-Accel-Buffering", "no");
        // responseLength=0 在 JDK HttpServer 中表示 chunked 传输，长流可持续写出
        ex.sendResponseHeaders(200, 0);
        OutputStream out = ex.getResponseBody();
        SseConnection conn = new SseConnection(sid);
        conn.out = out;
        String connId = UUID.randomUUID().toString();
        sseConnections.put(connId, conn);
        String lastEventId = ex.getRequestHeaders().getFirst("Last-Event-ID");
        try {
            writeSse(out, ": connected\n\n");
            // v0.8.52：Last-Event-ID 断线重放——仅当该 id 属于会话已知历史时清空旧队列并重放缺失事件；
            // v0.8.53：若客户端传了超前或非法 id，不再清空队列（此前会丢掉尚未消费的实时事件）
            if (sid != null && lastEventId != null && !lastEventId.isBlank()) {
                EventLog log = sessionLogs.get(sid);
                BlockingQueue<SseEvent> q = sessionQueues.get(sid);
                List<SseEvent> replay = List.of();
                long since;
                try {
                    since = Long.parseLong(lastEventId.trim());
                } catch (NumberFormatException e) {
                    since = -1L;
                }
                if (log != null && since >= 0) {
                    synchronized (log) {
                        if (since <= log.latestId()) {
                            replay = log.after(lastEventId);
                            if (q != null) {
                                q.clear();
                            }
                        }
                    }
                }
                for (SseEvent ev : replay) {
                    writeSse(out, sseFrame(ev));
                }
            }
            long lastWriteAt = System.currentTimeMillis();
            while (running && !conn.closed) {
                // 会话被 DELETE 或过期淘汰时自动关闭对应 SSE 流
                if (sid != null && !sessions.containsKey(sid)) {
                    break;
                }
                long now = System.currentTimeMillis();
                long remainHeartbeat = Math.max(0L, sseKeepAliveMs - (now - lastWriteAt));
                long waitMs = Math.min(Math.max(remainHeartbeat, 10L), 500L);
                SseEvent ev = null;
                BlockingQueue<SseEvent> q = sid == null ? null : sessionQueues.get(sid);
                if (q != null) {
                    try {
                        ev = q.poll(waitMs, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                } else {
                    try {
                        Thread.sleep(waitMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                if (ev != null) {
                    writeSse(out, sseFrame(ev));
                    lastWriteAt = System.currentTimeMillis();
                } else if (System.currentTimeMillis() - lastWriteAt >= sseKeepAliveMs) {
                    writeSse(out, ": keepalive\n\n");
                    lastWriteAt = System.currentTimeMillis();
                }
            }
        } catch (IOException e) {
            log.debug("MCP SSE 连接断开（客户端关闭或网络中断）: {}", e.toString());
        } finally {
            sseConnections.remove(connId);
            conn.closed = true;
            try {
                out.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    private static void writeSse(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /** 把单条 SSE 事件序列化为帧：带 id 供客户端断线后通过 Last-Event-ID 续传。JSON 由 Json.compact 生成，内部换行已转义；仍防御性去掉裸 CR/LF。 */
    private static String sseFrame(SseEvent ev) {
        String clean = ev.data().replace("\r", "").replace("\n", "");
        return "id: " + ev.id() + "\nevent: message\ndata: " + clean + "\n\n";
    }

    /** 向指定会话的 SSE 推送队列投递 JSON-RPC 消息（测试或后续服务端通知使用）；返回 false 表示会话不存在或队列满。 */
    boolean enqueueSessionMessage(String sessionId, Map<String, Object> message) {
        if (sessionId == null || message == null || !sessions.containsKey(sessionId)) {
            return false;
        }
        BlockingQueue<SseEvent> q = sessionQueues.get(sessionId);
        EventLog log = sessionLogs.get(sessionId);
        if (q == null || log == null) {
            return false;
        }
        String data = Json.compact(message);
        synchronized (log) {
            SseEvent ev = log.append(data);
            return q.offer(ev);
        }
    }

    /** 测试辅助：调整 SSE 心跳间隔（最小 50ms）。 */
    void setSseKeepAliveMillis(long ms) {
        this.sseKeepAliveMs = Math.max(50L, ms);
    }

    /** 当前活跃 SSE 连接数。 */
    int activeSseCount() {
        return sseConnections.size();
    }

    private void handleDelete(HttpExchange ex) throws IOException {
        String sid = ex.getRequestHeaders().getFirst("Mcp-Session-Id");
        if (sid == null || sid.isBlank() || sessions.remove(sid) == null) {
            sendJson(ex, 404, Json.obj("error", "会话不存在或已过期"));
            return;
        }
        sessionQueues.remove(sid);
        sessionLogs.remove(sid);
        // 该会话上的 SSE 循环会在下一轮（≤500ms）检测到会话已移除并结束流
        send(ex, 204, "text/plain; charset=utf-8", new byte[0]);
    }

    // ------------------------------------------------------------------ 工具分发（与 stdio 版语义一致）

    private Map<String, Object> dispatchTool(String name, Map<String, Object> arguments) {
        ToolArgs a = new ToolArgs(arguments);
        switch (name) {
            case "explore":
                autoCatchUp();
                return service.explore(a.requireString("query"), a.intValue("limit", 8), a.boolValue("includeSource", true),
                        a.stringValue("detail", "normal"), a.stringValue("mode", "auto"),
                        a.intValue("maxTokens", DEFAULT_MAX_TOKENS), a.boolValue("compact", false));
            case "callers":
                autoCatchUp();
                return service.callers(a.requireString("symbol"), a.intValue("depth", 1), a.intValue("limit", 50),
                        a.intValue("maxTokens", DEFAULT_MAX_TOKENS), a.boolValue("compact", false),
                        a.boolValue("includeImplementations", true));
            case "impact":
                autoCatchUp();
                return service.impact(a.requireString("symbol"), a.intValue("depth", 3), a.intValue("limit", 100),
                        a.intValue("maxTokens", DEFAULT_MAX_TOKENS), a.boolValue("compact", false),
                        a.boolValue("includeImplementations", true));
            case "affected-tests": {
                autoCatchUp();
                // v0.8.36：显式空白 coverage 此前静默变成 @stored（与 CLI --coverage=/REST ?coverage= 空值报错口径不一致）
                String coverage = a.nonBlankOrNull("coverage", "不传=纯静态；可传 @stored 或报告路径/目录");
                return service.affectedTests(a.requireString("symbol"), a.intValue("depth", 4), a.intValue("limit", 100),
                        a.intValue("maxTokens", DEFAULT_MAX_TOKENS), a.boolValue("compact", false),
                        a.boolValue("includeImplementations", true), coverage, a.boolValue("shadow", false));
            }
            case "change-context":
                autoCatchUp();
                // v0.8.36：base/head 显式空白与 files 显式空数组此前静默退回缺省（git 工作区模式）
                return changeService.changeContext(a.nonBlankOr("base", ""), a.nonBlankOr("head", ""),
                        a.nonEmptyListWhenPresent("files"),
                        a.intValue("maxTokens", DEFAULT_MAX_TOKENS), a.boolValue("compact", false),
                        "markdown".equalsIgnoreCase(a.stringValue("format", "json")));
            case "index-status": {
                if (a.boolValue("sync", false)) {
                    freshness.catchUp(true);
                }
                return freshness.status();
            }
            case "sync": {
                Map<String, Object> res = new LinkedHashMap<>(freshness.catchUp(a.boolValue("force", true)));
                res.put("stale", freshness.isStale());
                return res;
            }
            case "overview":
                autoCatchUp();
                return analysis.overview(a.intValue("limit", 10));
            default:
                throw new IllegalArgumentException("Unknown tool: " + name);
        }
    }

    private void autoCatchUp() {
        try {
            Map<String, Object> r = freshness.catchUp(false);
            if (Boolean.TRUE.equals(r.get("synced"))) {
                log.info("查询前自动同步完成: filesIndexed={} filesRemoved={} durationMs={}",
                        r.get("filesIndexed"), r.get("filesRemoved"), r.get("durationMs"));
            }
        } catch (Exception e) {
            log.warn("查询前自动同步失败（继续使用现有图谱）: {}", e.getMessage());
        }
    }

    /** 与 stdio 版一致的工具清单与 JSON Schema（两处需保持同步；有测试校验工具名集合）。 */
    static List<Map<String, Object>> toolDefinitions() {
        List<Map<String, Object>> tools = new ArrayList<>();
        tools.add(tool("explore", "入口工具：按关键字/符号检索，mode=auto 返回源码+调用链+影响+测试，mode=fts 用 FTS5 全文检索（含 Javadoc），mode=docs 检索 Javadoc/Markdown/ADR 文档；先拿 symbol key 再用其他工具。",
                Json.obj(
                        "type", "object",
                        "properties", Json.obj(
                                "query", Json.obj("type", "string", "description", "关键字/符号名（带英文标识符）"),
                                "mode", Json.obj("type", "string", "enum", List.of("auto", "symbol", "flow", "area", "fts", "docs"), "default", "auto",
                                        "description", "auto=符号+上下文包/symbol=仅匹配/flow=调用链/area=包概览"),
                                "limit", Json.obj("type", "integer", "minimum", 1, "maximum", 50, "default", 8, "description", "上限，默认 8"),
                                "includeSource", Json.obj("type", "boolean", "default", true, "description", "返回源码"),
                                "detail", Json.obj("type", "string", "enum", List.of("brief", "normal", "full"), "default", "normal",
                                        "description", "brief 无源码/full 含 javadoc"),
                                "compact", Json.obj("type", "boolean", "default", false, "description", "精简输出"),
                                "maxTokens", Json.obj("type", "integer", "minimum", 100, "maximum", 100000, "default", DEFAULT_MAX_TOKENS,
                                        "description", "token 预算，默认 4000")),
                        "required", List.of("query"),
                        "additionalProperties", false)));
        tools.add(tool("callers", "反向调用：谁调用了它（含调用点与 tier）；问「谁在用 X / 改动波及哪些调用方」时用。",
                symbolSchema(3, 1, 50, "调用链深度，默认 1")));
        tools.add(tool("impact", "改动影响面：沿调用/继承/类型依赖反向遍历；评估改 X 的风险与波及面时用（比 callers 更宽）。",
                symbolSchema(6, 3, 100, "影响面深度，默认 3")));
        tools.add(tool("affected-tests", "静态可达+可选 JaCoCo 覆盖率的受影响测试（每条带 risk/reason=static|coverage|both/why/via/evidence），含 confidence/runAllFallback/caveat；选回归测试时用，shadow=true 对照全量。",
                Json.obj(
                        "type", "object",
                        "properties", Json.obj(
                                "symbol", Json.obj("type", "string", "description", "Class#m / Class.m / 全限定名 / 唯一简单名"),
                                "depth", Json.obj("type", "integer", "minimum", 1, "maximum", 8, "default", 4, "description", "影响面深度，默认 4"),
                                "limit", Json.obj("type", "integer", "minimum", 1, "maximum", 300, "default", 100, "description", "上限，默认 100"),
                                "includeImplementations", Json.obj("type", "boolean", "default", true,
                                        "description", "沿接口→实现分发边扩展（默认 true）"),
                                "coverage", Json.obj("type", "string",
                                        "description", "JaCoCo XML/per-test 报告目录/@stored；不传=纯静态"),
                                "shadow", Json.obj("type", "boolean", "default", false, "description", "建议集 vs 全量测试差异（shadow=true 启用）"),
                                "compact", Json.obj("type", "boolean", "default", false, "description", "精简输出"),
                                "maxTokens", Json.obj("type", "integer", "minimum", 100, "maximum", 100000, "default", DEFAULT_MAX_TOKENS,
                                        "description", "token 预算，默认 4000")),
                        "required", List.of("symbol"),
                        "additionalProperties", false)));
        tools.add(tool("change-context", "git 改动上下文：改动文件→变更符号→影响→测试→最小阅读集→风险分级；base 缺省看工作区，files 指定文件。",
                Json.obj(
                        "type", "object",
                        "properties", Json.obj(
                                "base", Json.obj("type", "string", "description", "git 基准 ref；缺省对比工作区与 HEAD"),
                                "head", Json.obj("type", "string", "description", "git 目标 ref；默认 HEAD，仅 base 非空时生效"),
                                "files", Json.obj("type", "array", "items", Json.obj("type", "string"),
                                        "description", "改动文件（相对仓库根；给出时忽略 git diff）"),
                                "format", Json.obj("type", "string", "enum", List.of("json", "markdown"), "default", "json",
                                        "description", "markdown 时附带报告文本"),
                                "compact", Json.obj("type", "boolean", "default", false, "description", "精简输出"),
                                "maxTokens", Json.obj("type", "integer", "minimum", 100, "maximum", 100000, "default", DEFAULT_MAX_TOKENS,
                                        "description", "token 预算，默认 4000")),
                        "additionalProperties", false)));
        tools.add(tool("index-status", "图谱新鲜度与健康：stale、待同步改动、git 状态、覆盖率、索引锁与 journal_mode；不确定图谱是否过期时先看它。",
                Json.obj("type", "object", "properties", Json.obj(
                        "sync", Json.obj("type", "boolean", "default", false, "description", "true 时先增量同步再返回状态")),
                        "additionalProperties", false)));
        tools.add(tool("sync", "立即增量同步图谱（只重解析变化文件）；切分支/拉取/批量改动后用，查询前也会自动轻量同步。",
                Json.obj("type", "object", "properties", Json.obj(
                        "force", Json.obj("type", "boolean", "default", true, "description", "忽略冷却立即检查（默认 true）")),
                        "additionalProperties", false)));
        tools.add(tool("overview", "仓库全景：规模/覆盖率/构建模块/包分布/Spring 路由与组件/JPA 实体/依赖环/死代码/热点复杂度；首次接触仓库或做架构评估时先用它。",
                Json.obj("type", "object", "properties", Json.obj(
                        "limit", Json.obj("type", "integer", "minimum", 1, "maximum", 50, "default", 10,
                                "description", "各列表（包/路由/组件/实体/环/热点）上限，默认 10")),
                        "additionalProperties", false)));
        return tools;
    }

    private static Map<String, Object> tool(String name, String description, Map<String, Object> schema) {
        return Json.obj("name", name, "description", description, "inputSchema", schema);
    }

    private static Map<String, Object> symbolSchema(int maxDepth, int defaultDepth, int defaultLimit, String depthDesc) {
        return Json.obj(
                "type", "object",
                "properties", Json.obj(
                        "symbol", Json.obj("type", "string", "description", "Class#m / Class.m / 全限定名 / 唯一简单名"),
                        "depth", Json.obj("type", "integer", "minimum", 1, "maximum", maxDepth, "default", defaultDepth, "description", depthDesc),
                        "limit", Json.obj("type", "integer", "minimum", 1, "maximum", 300, "default", defaultLimit, "description", "上限，默认 " + defaultLimit),
                        "includeImplementations", Json.obj("type", "boolean", "default", true,
                                "description", "沿接口→实现分发边扩展（默认 true；false 只看直接关系）"),
                        "compact", Json.obj("type", "boolean", "default", false, "description", "精简输出"),
                        "maxTokens", Json.obj("type", "integer", "minimum", 100, "maximum", 100000, "default", DEFAULT_MAX_TOKENS,
                                "description", "token 预算，默认 4000")),
                "required", List.of("symbol"),
                "additionalProperties", false);
    }

    private static String toolNames() {
        return String.join(", ", toolDefinitions().stream().map(t -> String.valueOf(t.get("name"))).toList());
    }

    // ------------------------------------------------------------------ JSON-RPC / HTTP 工具

    private static Map<String, Object> result(Object id, Object result) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        m.put("result", result);
        return m;
    }

    private static Map<String, Object> error(Object id, int code, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        m.put("error", Json.obj("code", code, "message", message));
        return m;
    }

    private void pruneSessions(long now) {
        if (sessions.size() < 256) {
            return;
        }
        long ttl = 24L * 3600 * 1000;
        sessions.entrySet().removeIf(e -> now - e.getValue().lastSeen() > ttl);
        sessionQueues.keySet().removeIf(id -> !sessions.containsKey(id));
        sessionLogs.keySet().removeIf(id -> !sessions.containsKey(id));
    }

    private byte[] readBody(HttpExchange ex) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            byte[] data = in.readNBytes(MAX_BODY_BYTES + 1);
            if (data.length > MAX_BODY_BYTES) {
                return null;
            }
            return data;
        }
    }

    private void cors(HttpExchange ex) {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Vary", "Origin");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "POST, GET, DELETE, OPTIONS");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Authorization, Mcp-Session-Id, MCP-Protocol-Version, Accept");
        ex.getResponseHeaders().set("Access-Control-Expose-Headers", "Mcp-Session-Id, MCP-Protocol-Version");
        ex.getResponseHeaders().set("Access-Control-Max-Age", "86400");
    }

    private void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        send(ex, status, "application/json; charset=utf-8", Json.compact(body).getBytes(StandardCharsets.UTF_8));
    }

    private void send(HttpExchange ex, int status, String contentType, byte[] bytes) throws IOException {
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        if (status == 204 || "HEAD".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(status, -1);
            return;
        }
        ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(bytes);
            }
        }
    }
}
