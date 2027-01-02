package com.codegraph.http;

import com.codegraph.analysis.AnalysisService;
import com.codegraph.analysis.DependencyGraphHtml;
import com.codegraph.coverage.CoverageLoader;
import com.codegraph.graph.ChangeContextService;
import com.codegraph.install.Doctor;
import com.codegraph.cli.CommandSpec;
import com.codegraph.graph.Database;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.Symbol;
import com.codegraph.util.Json;
import com.codegraph.util.Text;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 只读 HTTP 后端（用于免费云平台部署：Render / Hugging Face Spaces 等）。
 *
 * <p>基于 JDK 内置 {@link HttpServer}，零新增依赖：
 * <ul>
 *   <li>提供 REST 查询接口（/api/graph /api/explore /api/callers /api/impact /api/affected-tests /api/stats /api/overview 等）；</li>
 *   <li>开启 CORS，允许 Cloudflare Pages / Vercel 等独立前端域名调用；</li>
 *   <li>可选托管 --web 目录下的静态页面（默认找 web/index.html），实现单服务前后端 + SQLite 数据一起上线；</li>
 *   <li>只读公开接口：不暴露 sync/index 写操作、限制参数上限与每 IP 速率，所有 SQLite 查询串行执行保证单连接安全。</li>
 * </ul>
 */
public final class HttpServerRunner implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(HttpServerRunner.class);
    private static final String VERSION = "0.8.48";
    private static final Set<EdgeKind> ALL_KINDS = Set.of(EdgeKind.values());
    private static final int MAX_API_PER_MINUTE = 120;
    private static final int MAX_QUERY_LEN = 200;
    private static final String[] INDEX_HTML_NAMES = {"index.html"};

    private final Path dbPath;
    private final Path webDir;
    private final String host;
    private final int port;
    private final String corsOrigin;
    private final long startedAt = System.currentTimeMillis();

    private final Object queryLock = new Object();
    private final Map<String, RateWindow> rateLimits = new ConcurrentHashMap<>();

    private Database database;
    private GraphStore store;
    private GraphQueryService service;
    private AnalysisService analysis;
    private ChangeContextService changeService;
    private final Doctor doctor = new Doctor();
    private HttpServer server;
    private ExecutorService executor;

    /** 简易固定窗口限流计数器。 */
    private static final class RateWindow {
        volatile long windowStart = System.currentTimeMillis();
        final AtomicInteger count = new AtomicInteger(0);
    }

    public HttpServerRunner(Path dbPath, Path webDir, String host, int port, String corsOrigin) {
        this.dbPath = dbPath.toAbsolutePath().normalize();
        this.webDir = webDir == null ? null : webDir.toAbsolutePath().normalize();
        this.host = host == null || host.isBlank() ? "0.0.0.0" : host;
        this.port = port;
        this.corsOrigin = corsOrigin == null || corsOrigin.isBlank() ? "*" : corsOrigin.trim();
    }

    /** 启动并阻塞直到进程结束。 */
    public void runBlocking() throws Exception {
        start();
        Runtime.getRuntime().addShutdownHook(new Thread(this::closeQuietly, "codegraph-http-shutdown"));
        log.info("CodeGraph HTTP 服务已启动: http://{}:{} db={} web={}", host, boundPort(), dbPath, webDir);
        new CountDownLatch(1).await();
    }

    /** 非阻塞启动（测试或嵌入使用）。 */
    public void start() {
        database = Database.open(dbPath);
        store = new GraphStore(database);
        String dbDisplay = dbPath.toString().replace('\\', '/');
        service = new GraphQueryService(store, dbDisplay);
        analysis = new AnalysisService(store, dbDisplay);
        changeService = new ChangeContextService(store, service, dbDisplay);

        try {
            server = HttpServer.create(new InetSocketAddress(host, port), 0);
        } catch (IOException e) {
            throw new IllegalStateException("无法绑定 HTTP 端口 " + host + ":" + port + " - " + e.getMessage(), e);
        }
        executor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "codegraph-http-worker");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(executor);
        server.createContext("/", this::handle);
        server.start();
    }

    public int boundPort() {
        return server == null ? port : server.getAddress().getPort();
    }

    @Override
    public void close() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
        if (database != null) {
            database.close();
        }
    }

    private void closeQuietly() {
        try {
            close();
        } catch (Exception ignored) {
            // 关闭钩子忽略异常
        }
    }

    // ================================================================== 路由与通用处理

    private void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();

            // CORS 头对所有响应（含 OPTIONS 预检、405、404、静态文件）统一生效
            ex.getResponseHeaders().set("Access-Control-Allow-Origin", corsOrigin);
            ex.getResponseHeaders().set("Vary", "Origin");
            ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS");
            ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Accept");
            ex.getResponseHeaders().set("Access-Control-Max-Age", "86400");
            if ("OPTIONS".equalsIgnoreCase(method)) {
                sendBytes(ex, 204, "text/plain; charset=utf-8", new byte[0]);
                return;
            }
            if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
                sendJson(ex, 405, Json.obj("error", "仅支持 GET / HEAD / OPTIONS 只读请求"));
                return;
            }

            if (path.startsWith("/api/")) {
                if (!path.equals("/api/health") && !allowRequest(clientIp(ex))) {
                    sendJson(ex, 429, Json.obj("error", "请求过于频繁，请稍后再试（每分钟上限 " + MAX_API_PER_MINUTE + " 次）"));
                    return;
                }
                handleApi(ex, path, parseQuery(ex.getRequestURI().getRawQuery()));
                return;
            }
            handleStatic(ex, path);
        } catch (IllegalArgumentException e) {
            sendJson(ex, 400, Json.obj("error", e.getMessage()));
        } catch (Exception e) {
            log.error("HTTP 请求处理失败 {}: {}", ex.getRequestURI(), e.toString());
            sendJson(ex, 500, Json.obj("error", "服务内部错误: " + safeMessage(e)));
        } finally {
            ex.close();
        }
    }

    private void handleApi(HttpExchange ex, String path, Map<String, String> q) throws IOException {
        long t0 = System.nanoTime();
        switch (path) {
            case "/api/health" -> {
                Map<String, Object> st;
                synchronized (queryLock) {
                    GraphStore.Stats gs = store.stats();
                    st = Json.obj(
                            "files", gs.files(),
                            "symbols", gs.symbols(),
                            "edges", gs.edges(),
                            "unresolvedRefs", gs.unresolvedRefs(),
                            "repoRoot", store.getMeta("repo_root").orElse(null),
                            "resolverMode", store.getMeta("resolver_mode").orElse(null),
                            "indexedAt", store.getMeta("indexed_at").orElse(null));
                }
                Map<String, Object> out = Json.obj(
                        "status", "ok",
                        "version", VERSION,
                        "uptimeMs", System.currentTimeMillis() - startedAt,
                        "graph", st);
                sendJson(ex, 200, out);
            }
            case "/api/graph" -> {
                // v0.8.34：此前缺省 q 写死夹具符号 "placeOrder"，对任意其他仓库得到空图；改为按图入度动态选默认中心
                String query = q.containsKey("q") ? limitQuery(q.get("q")) : defaultGraphQuery();
                int depth = CommandSpec.checkedInt("depth", q.get("depth"), 1, 1, 3);
                int limit = CommandSpec.checkedInt("limit", q.get("limit"), 36, 5, 60);
                Map<String, Object> out;
                synchronized (queryLock) {
                    out = buildSubgraph(query, depth, limit);
                }
                out.put("elapsedMs", (System.nanoTime() - t0) / 1_000_000L);
                sendJson(ex, 200, out);
            }
            case "/api/stats" -> {
                Object out;
                synchronized (queryLock) {
                    out = service.stats();
                }
                sendJson(ex, 200, out);
            }
            case "/api/overview" -> {
                Object out;
                synchronized (queryLock) {
                    out = analysis.overview(CommandSpec.checkedInt("limit", q.get("limit"), 10, 1, 50));
                }
                sendJson(ex, 200, out);
            }
            case "/api/explore" -> {
                String query = limitQuery(required(q, "q"));
                int limit = CommandSpec.checkedInt("limit", q.get("limit"), 8, 1, 30);
                boolean source = boolQuery(q, "source", true);
                // v0.8.23：显式空值（?mode= / ?detail=）此前静默回退默认，与 CLI 空值口径不一致
                String detail = q.containsKey("detail") ? q.get("detail") : "normal";
                if (detail.isBlank()) {
                    throw new IllegalArgumentException("参数 detail 不能为空");
                }
                String mode = q.containsKey("mode") ? q.get("mode") : "auto";
                if (mode.isBlank()) {
                    throw new IllegalArgumentException("参数 mode 不能为空");
                }
                Object out;
                synchronized (queryLock) {
                    out = service.explore(query, limit, source, detail, mode, 8000, false);
                }
                sendJson(ex, 200, out);
            }
            case "/api/callers" -> {
                String symbol = limitQuery(required(q, "symbol"));
                int depth = CommandSpec.checkedInt("depth", q.get("depth"), 2, 1, 3);
                int limit = CommandSpec.checkedInt("limit", q.get("limit"), 30, 1, 100);
                Object out;
                synchronized (queryLock) {
                    out = service.callers(symbol, depth, limit, 8000, false, true);
                }
                sendQueryResult(ex, out);
            }
            case "/api/impact" -> {
                String symbol = limitQuery(required(q, "symbol"));
                int depth = CommandSpec.checkedInt("depth", q.get("depth"), 2, 1, 4);
                int limit = CommandSpec.checkedInt("limit", q.get("limit"), 30, 1, 100);
                Object out;
                synchronized (queryLock) {
                    out = service.impact(symbol, depth, limit, 8000, false, true);
                }
                sendQueryResult(ex, out);
            }
            case "/api/affected-tests" -> {
                String symbol = limitQuery(required(q, "symbol"));
                int depth = CommandSpec.checkedInt("depth", q.get("depth"), 3, 1, 5);
                int limit = CommandSpec.checkedInt("limit", q.get("limit"), 30, 1, 100);
                boolean shadow = boolQuery(q, "shadow", false);
                Object out;
                synchronized (queryLock) {
                    out = service.affectedTests(symbol, depth, limit, 8000, false, true, null, shadow);
                }
                sendQueryResult(ex, out);
            }
            case "/api/coverage" -> sendJson(ex, 200, syncCall(() -> CoverageLoader.storedSummary(store)));
            case "/api/test-impact" -> {
                String symbol = limitQuery(required(q, "symbol"));
                int depth = CommandSpec.checkedInt("depth", q.get("depth"), 4, 1, 5);
                int limit = CommandSpec.checkedInt("limit", q.get("limit"), 30, 1, 100);
                boolean shadow = boolQuery(q, "shadow", false);
                String cov = q.get("coverage");
                if (cov != null) {
                    cov = cov.trim();
                    if (cov.isEmpty()) {
                        // v0.8.23：?coverage= 空值此前被当成 @stored 静默使用库内覆盖率
                        throw new IllegalArgumentException("参数 coverage 不能为空（仅支持 @stored）");
                    }
                    if (!"@stored".equalsIgnoreCase(cov)) {
                        throw new IllegalArgumentException("HTTP 只读接口仅支持 coverage=@stored（库内已导入的覆盖率）");
                    }
                }
                Object out;
                synchronized (queryLock) {
                    out = service.affectedTests(symbol, depth, limit, 8000, false, true,
                            cov == null ? null : "", shadow);
                }
                sendQueryResult(ex, out);
            }
            case "/api/change-context" -> {
                List<String> files = new ArrayList<>();
                String fs = q.get("files");
                if (fs != null) {
                    // v0.8.30：?files= 空值或 ?files=, 此前静默退回 git 工作区模式
                    if (fs.isBlank()) {
                        throw new IllegalArgumentException("参数 files 不能为空");
                    }
                    for (String part : fs.split(",")) {
                        if (!part.isBlank()) {
                            files.add(part.trim());
                        }
                    }
                    if (files.isEmpty()) {
                        throw new IllegalArgumentException("参数 files 不能为空或仅包含分隔符（逗号分隔文件路径）");
                    }
                }
                // v0.8.31：显式空 base/head 此前静默退回默认 ref（HEAD / working-tree），与 ?files= 空值口径不一致
                String base = q.containsKey("base") ? q.get("base") : "";
                if (q.containsKey("base") && (base == null || base.isBlank())) {
                    throw new IllegalArgumentException("参数 base 不能为空");
                }
                String head = q.containsKey("head") ? q.get("head") : "";
                if (q.containsKey("head") && (head == null || head.isBlank())) {
                    throw new IllegalArgumentException("参数 head 不能为空");
                }
                boolean compact = boolQuery(q, "compact", false);
                boolean markdown = boolQuery(q, "markdown", false);
                java.util.Map<String, Object> res = syncCall(() -> changeService.changeContext(
                        base == null ? "" : base.trim(), head == null ? "" : head.trim(), files, 8000, compact, markdown));
                sendQueryResult(ex, res);
            }
            case "/api/report" -> {
                java.util.Map<String, Object> res = syncCall(() -> analysis.report(
                        CommandSpec.checkedInt("limit", q.get("limit"), 10, 1, 100),
                        boolQuery(q, "check", false),
                        CommandSpec.checkedInt("maxCycles", q.get("maxCycles"), 3, 0, 100),
                        CommandSpec.checkedDouble("minExactRatio", q.get("minExactRatio"), 0.8, 0, 1),
                        CommandSpec.checkedInt("maxUnresolved", q.get("maxUnresolved"), 100, 0, 100000),
                        CommandSpec.checkedInt("maxComplexity", q.get("maxComplexity"), 25, 0, 1000)));
                String fmt = q.get("format");
                if (fmt != null) {
                    fmt = fmt.trim();
                    // v0.8.23：?format= 空值此前静默按 markdown 返回
                    if (fmt.isEmpty() || (!"json".equalsIgnoreCase(fmt) && !"html".equalsIgnoreCase(fmt)
                            && !"markdown".equalsIgnoreCase(fmt))) {
                        throw new IllegalArgumentException("参数 format 仅支持 json | html | markdown，实际为: " + fmt);
                    }
                }
                if ("json".equalsIgnoreCase(fmt)) {
                    sendJson(ex, 200, res);
                } else if ("html".equalsIgnoreCase(fmt)) {
                    int maxNodes = CommandSpec.checkedInt("maxNodes", q.get("maxNodes"), 80, 10, 500);
                    String html = syncCall(() -> {
                        java.util.Map<String, Object> graph = analysis.dependencyGraph(maxNodes);
                        java.util.Map<String, Object> ov = analysis.overview(10);
                        List<Object> checks = res.get("checks") instanceof List<?> l ? new ArrayList<>(l) : List.of();
                        return DependencyGraphHtml.render(graph, ov, checks, !Boolean.FALSE.equals(res.get("ok")),
                                java.time.OffsetDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString());
                    });
                    sendBytes(ex, 200, "text/html; charset=utf-8", html.getBytes(StandardCharsets.UTF_8));
                } else {
                    sendBytes(ex, 200, "text/markdown; charset=utf-8",
                            String.valueOf(res.get("markdown")).getBytes(StandardCharsets.UTF_8));
                }
            }
            case "/api/doctor" -> sendJson(ex, 200, syncCall(() -> doctor.check(safeRepoRoot(), dbPath)));
            case "/api/analysis/coupling" -> sendJson(ex, 200, syncCall(() ->
                    analysis.coupling(CommandSpec.checkedInt("limit", q.get("limit"), 20, 1, 100))));
            case "/api/analysis/cycles" -> sendJson(ex, 200, syncCall(() ->
                    analysis.cycles(q.getOrDefault("kind", "all"),
                            CommandSpec.checkedInt("minSize", q.get("minSize"), 2, 2, 20),
                            CommandSpec.checkedInt("limit", q.get("limit"), 20, 1, 100))));
            case "/api/analysis/dead-code" -> sendJson(ex, 200, syncCall(() ->
                    analysis.deadCode(CommandSpec.checkedInt("limit", q.get("limit"), 30, 1, 100), false)));
            case "/api/analysis/hotspots" -> sendJson(ex, 200, syncCall(() ->
                    analysis.hotspots(CommandSpec.checkedInt("limit", q.get("limit"), 20, 1, 100))));
            case "/api/analysis/complexity" -> sendJson(ex, 200, syncCall(() ->
                    analysis.complexity(CommandSpec.checkedInt("limit", q.get("limit"), 20, 1, 100))));
            default -> sendJson(ex, 404, Json.obj("error", "未知 API 路径: " + path));
        }
    }

    /** 读取库中 repo_root；元数据缺失或含非法路径字符时返回 null（交给 Doctor 判 graph error，避免 400）。 */
    private Path safeRepoRoot() {
        String raw = store.getMeta("repo_root").orElse(null);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Path.of(raw);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private <T> T syncCall(java.util.function.Supplier<T> supplier) {
        synchronized (queryLock) {
            return supplier.get();
        }
    }

    // ================================================================== 子图构建（供前端图谱可视化直接消费）

    /** 缺省子图中心：取图中 CALLS 入度最高且确实有符号定义的节点；空图返回空串（由 limitQuery 报 400）。 */
    private String defaultGraphQuery() {
        Map<String, Integer> incoming = new HashMap<>();
        for (Edge e : store.edgesByKind(EdgeKind.CALLS)) {
            incoming.merge(e.dstKey(), 1, Integer::sum);
        }
        List<Map.Entry<String, Integer>> ranked = new ArrayList<>(incoming.entrySet());
        ranked.sort((a, b) -> {
            int c = Integer.compare(b.getValue(), a.getValue());
            return c != 0 ? c : a.getKey().compareTo(b.getKey());
        });
        for (Map.Entry<String, Integer> e : ranked) {
            if (!store.findByKeys(List.of(e.getKey())).isEmpty()) {
                return e.getKey();
            }
        }
        List<Symbol> syms = store.allSymbols();
        return syms.isEmpty() ? "" : syms.get(0).key();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildSubgraph(String query, int depth, int limit) {
        List<Symbol> roots = new ArrayList<>(service.resolve(query));
        if (roots.isEmpty()) {
            Map<String, Object> exp = service.explore(query, 5, false, "brief", "symbol", 4000, true);
            Object matchesObj = exp.get("matches");
            List<String> keys = new ArrayList<>();
            if (matchesObj instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> m && m.get("key") != null) {
                        keys.add(String.valueOf(m.get("key")));
                    }
                }
            }
            if (!keys.isEmpty()) {
                Map<String, Symbol> byKey = new HashMap<>();
                for (Symbol s : store.findByKeys(keys)) {
                    byKey.put(s.key(), s);
                }
                for (String k : keys) {
                    Symbol s = byKey.get(k);
                    if (s != null) {
                        roots.add(s);
                    }
                }
            }
        }

        String hubKey = roots.isEmpty() ? null : roots.get(0).key();
        Map<String, Integer> distance = new LinkedHashMap<>();
        Set<String> rootKeys = new LinkedHashSet<>();
        for (Symbol r : roots) {
            if (rootKeys.add(r.key())) {
                distance.put(r.key(), 0);
            }
        }
        Map<String, Symbol> nodeMap = new LinkedHashMap<>();
        for (Symbol r : roots) {
            nodeMap.putIfAbsent(r.key(), r);
        }
        Map<String, Edge> edgeMap = new LinkedHashMap<>();

        Set<String> frontier = new LinkedHashSet<>(rootKeys);
        for (int d = 1; d <= depth && !frontier.isEmpty(); d++) {
            List<Edge> outgoing = store.findEdgesFrom(frontier, ALL_KINDS);
            List<Edge> incoming = store.findEdgesTo(frontier, ALL_KINDS);
            List<Edge> combined = new ArrayList<>(outgoing.size() + incoming.size());
            combined.addAll(outgoing);
            combined.addAll(incoming);
            Set<String> nextFrontier = new LinkedHashSet<>();
            for (Edge e : combined) {
                String s = e.srcKey();
                String t = e.dstKey();
                boolean touchesKnown = nodeMap.containsKey(s) || nodeMap.containsKey(t);
                if (!touchesKnown || (nodeMap.size() >= limit && (!nodeMap.containsKey(s) || !nodeMap.containsKey(t)))) {
                    continue;
                }
                String edgeKey = s + '|' + t + '|' + e.kind().name();
                edgeMap.putIfAbsent(edgeKey, e);
                for (String key : List.of(s, t)) {
                    if (!nodeMap.containsKey(key)) {
                        if (nodeMap.size() >= limit) {
                            continue;
                        }
                        List<Symbol> found = store.findByKeys(List.of(key));
                        if (!found.isEmpty()) {
                            nodeMap.put(key, found.get(0));
                        }
                    }
                    if (nodeMap.containsKey(key) && !distance.containsKey(key)) {
                        distance.put(key, d);
                        nextFrontier.add(key);
                    }
                }
            }
            frontier = nextFrontier;
        }
        // 过滤掉端点未进入节点集合的边（limit 截断时可能产生悬空边）
        edgeMap.entrySet().removeIf(en ->
                !nodeMap.containsKey(en.getValue().srcKey()) || !nodeMap.containsKey(en.getValue().dstKey()));

        // 计算同心环布局（viewBox 820x500）
        Map<Integer, List<Symbol>> byRing = new HashMap<>();
        for (Map.Entry<String, Symbol> en : nodeMap.entrySet()) {
            int ring = distance.getOrDefault(en.getKey(), 1);
            byRing.computeIfAbsent(ring, k -> new ArrayList<>()).add(en.getValue());
        }
        List<Map<String, Object>> nodes = new ArrayList<>();
        String repoRoot = store.getMeta("repo_root").orElse(null);
        int sourceBudget = 30;
        for (Map.Entry<Integer, List<Symbol>> entry : byRing.entrySet()) {
            List<Symbol> ringNodes = entry.getValue();
            int n = ringNodes.size();
            for (int i = 0; i < n; i++) {
                Symbol s = ringNodes.get(i);
                boolean hub = s.key().equals(hubKey);
                double sx;
                double sy;
                if (hub) {
                    sx = 0.5;
                    sy = 0.5;
                } else {
                    double angle = -Math.PI / 2 + (2 * Math.PI * i) / Math.max(1, n) + entry.getKey() * 0.37;
                    double rxPx = entry.getKey() == 1 ? 215 : 335;
                    double ryPx = entry.getKey() == 1 ? 165 : 210;
                    sx = clampDouble(0.5 + rxPx * Math.cos(angle) / 820.0, 0.08, 0.92);
                    sy = clampDouble(0.52 + ryPx * Math.sin(angle) / 500.0, 0.10, 0.88);
                }
                Map<String, Object> m = nodeMapJson(s, hub, sx, sy, repoRoot, sourceBudget > 0);
                if (m.get("source") != null) {
                    sourceBudget--;
                }
                nodes.add(m);
            }
        }
        nodes.sort((a, b) -> Boolean.compare(Boolean.TRUE.equals(b.get("hub")), Boolean.TRUE.equals(a.get("hub"))));

        List<Map<String, Object>> edges = new ArrayList<>();
        for (Edge e : edgeMap.values()) {
            edges.add(Json.obj(
                    "s", e.srcKey(),
                    "t", e.dstKey(),
                    "kind", e.kind().name(),
                    "line", e.line(),
                    "tier", e.tier() == null ? "EXACT" : e.tier().name(),
                    "resolver", e.resolver() == null ? "" : e.resolver(),
                    "confidence", e.confidence()));
        }

        GraphStore.Stats st = store.stats();
        Map<String, Object> statsSummary = Json.obj(
                "files", st.files(),
                "symbols", st.symbols(),
                "edges", st.edges(),
                "edgesByTier", st.edgesByTier(),
                "unresolvedRefs", st.unresolvedRefs(),
                "resolverMode", store.getMeta("resolver_mode").orElse("auto"),
                "indexedAt", store.getMeta("indexed_at").orElse(null));

        return Json.obj(
                "query", query,
                "hubKey", hubKey,
                "nodeCount", nodes.size(),
                "edgeCount", edges.size(),
                "nodes", nodes,
                "edges", edges,
                "stats", statsSummary);
    }

    private Map<String, Object> nodeMapJson(Symbol s, boolean hub, double sx, double sy, String repoRoot, boolean wantSource) {
        String ownerKey = s.ownerTypeKey();
        String owner = ownerKey == null ? "" : ownerKey.substring(ownerKey.lastIndexOf('.') + 1);
        String kind = s.test() ? "test" : switch (s.kind()) {
            case METHOD -> "method";
            case CONSTRUCTOR -> "constructor";
            case INTERFACE -> "interface";
            default -> "class";
        };
        Map<String, Object> m = Json.obj(
                "id", s.key(),
                "key", s.key(),
                "name", s.name(),
                "owner", owner,
                "kind", kind,
                "symbolKind", s.kind().name(),
                "file", s.filePath(),
                "line", s.startLine(),
                "endLine", s.endLine(),
                "signature", s.signature() == null ? "" : s.signature(),
                "hub", hub,
                "sx", Math.round(sx * 1000.0) / 1000.0,
                "sy", Math.round(sy * 1000.0) / 1000.0);
        if (wantSource && repoRoot != null) {
            m.put("source", readSourceSnippet(repoRoot, s, 42));
        }
        return m;
    }

    private static String readSourceSnippet(String repoRoot, Symbol s, int maxLines) {
        try {
            Path p = Path.of(repoRoot).resolve(s.filePath()).normalize().toAbsolutePath();
            if (!p.startsWith(Path.of(repoRoot).toAbsolutePath().normalize()) || !Files.isRegularFile(p)) {
                return null;
            }
            String[] lines = Text.read(p).split("\\r?\\n", -1);
            int from = Math.max(1, s.startLine());
            int to = Math.min(lines.length, s.endLine());
            if (to < from) {
                return null;
            }
            int last = Math.min(to, from + maxLines - 1);
            StringBuilder sb = new StringBuilder();
            for (int i = from; i <= last; i++) {
                sb.append(lines[i - 1]).append('\n');
            }
            return sb.toString().stripTrailing();
        } catch (Exception e) {
            return null;
        }
    }

    // ================================================================== 静态文件

    private void handleStatic(HttpExchange ex, String path) throws IOException {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", corsOrigin);
        if (webDir == null || !Files.isDirectory(webDir)) {
            sendBytes(ex, 200, "text/plain; charset=utf-8",
                    "CodeGraph HTTP API 运行中。接口见 /api/health /api/graph /api/stats /api/explore（未配置 --web 静态目录）。\n"
                            .getBytes(StandardCharsets.UTF_8));
            return;
        }
        // v0.8.11：getRequestURI().getPath() 已完成一次 percent 解码，再 URLDecoder 会二次解码并把文件名里的 '+' 变成空格
        String rel = path == null || path.equals("/") ? INDEX_HTML_NAMES[0] : path;
        while (rel.startsWith("/")) {
            rel = rel.substring(1);
        }
        Path target = webDir.resolve(rel).normalize();
        if (!target.startsWith(webDir) || !Files.isRegularFile(target)) {
            sendJson(ex, 404, Json.obj("error", "文件不存在: " + path));
            return;
        }
        byte[] bytes = Files.readAllBytes(target);
        ex.getResponseHeaders().set("Cache-Control", "public, max-age=60");
        sendBytes(ex, 200, contentType(target), bytes);
    }

    private static String contentType(Path p) {
        String name = p.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        if (name.endsWith(".html")) return "text/html; charset=utf-8";
        if (name.endsWith(".js")) return "application/javascript; charset=utf-8";
        if (name.endsWith(".css")) return "text/css; charset=utf-8";
        if (name.endsWith(".json")) return "application/json; charset=utf-8";
        if (name.endsWith(".svg")) return "image/svg+xml";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }

    // ================================================================== 工具方法

    private boolean allowRequest(String ip) {
        long now = System.currentTimeMillis();
        RateWindow w = rateLimits.computeIfAbsent(ip, k -> new RateWindow());
        synchronized (w) {
            if (now - w.windowStart >= 60_000L) {
                w.windowStart = now;
                w.count.set(0);
            }
            return w.count.incrementAndGet() <= MAX_API_PER_MINUTE;
        }
    }

    private static String clientIp(HttpExchange ex) {
        String xff = ex.getRequestHeaders().getFirst("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return ex.getRemoteAddress() == null || ex.getRemoteAddress().getAddress() == null
                ? "unknown" : ex.getRemoteAddress().getAddress().getHostAddress();
    }

    static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> out = new HashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return out;
        }
        for (String part : rawQuery.split("&")) {
            int eq = part.indexOf('=');
            try {
                if (eq > 0) {
                    out.put(URLDecoder.decode(part.substring(0, eq), StandardCharsets.UTF_8),
                            URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8));
                } else if (!part.isEmpty()) {
                    out.put(URLDecoder.decode(part, StandardCharsets.UTF_8), "");
                }
            } catch (IllegalArgumentException e) {
                // v0.8.21：非法 percent 编码此前被静默跳过（?mode=%ZZ 会回退默认值），改为 400
                throw new IllegalArgumentException("查询参数编码非法: " + part);
            }
        }
        return out;
    }

    /** v0.8.31：显式空布尔查询参数报「不能为空」，与 ?mode= / ?detail= / ?format= 空值口径一致。 */
    private static boolean boolQuery(Map<String, String> q, String key, boolean def) {
        String raw = q.get(key);
        if (raw == null) {
            return def;
        }
        if (raw.isBlank()) {
            throw new IllegalArgumentException("参数 " + key + " 不能为空");
        }
        // v0.8.20：布尔查询参数与 CLI/MCP 同口径（true/false/1/0/yes/no/on/off），非法值 400 而非静默回退
        return switch (raw.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "true", "1", "yes", "on" -> true;
            case "false", "0", "no", "off" -> false;
            default -> throw new IllegalArgumentException("参数 " + key + " 需要是布尔值，实际为: " + raw);
        };
    }

    private static String required(Map<String, String> q, String key) {
        String v = q.get(key);
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException("缺少必需参数: " + key);
        }
        return v.trim();
    }

    private static String limitQuery(String q) {
        String s = q.trim();
        if (s.isEmpty()) {
            throw new IllegalArgumentException("查询词不能为空");
        }
        if (s.length() > MAX_QUERY_LEN) {
            throw new IllegalArgumentException("查询词过长（上限 " + MAX_QUERY_LEN + " 字符）");
        }
        return s;
    }

    /** 业务查询结果含 error 字段时返回 404（与 CLI 非零退出码一致）。 */
    private void sendQueryResult(HttpExchange ex, Object out) throws IOException {
        boolean err = out instanceof Map<?, ?> m && m.containsKey("error");
        sendJson(ex, err ? 404 : 200, out);
    }

    private static double clampDouble(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static String safeMessage(Throwable t) {
        String m = t.getMessage();
        return m == null ? t.getClass().getSimpleName() : m;
    }

    private void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        sendBytes(ex, status, "application/json; charset=utf-8", Json.compact(body).getBytes(StandardCharsets.UTF_8));
    }

    private void sendBytes(HttpExchange ex, int status, String contentType, byte[] bytes) throws IOException {
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        if (status == 204 || "HEAD".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(status, -1);
            return;
        }
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
