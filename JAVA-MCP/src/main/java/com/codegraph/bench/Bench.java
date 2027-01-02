package com.codegraph.bench;

import com.codegraph.graph.ChangeContextService;
import com.codegraph.graph.Database;
import com.codegraph.graph.FreshnessManager;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.util.Json;
import com.codegraph.util.MiniJson;
import com.codegraph.util.Text;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * P0-7 进程内基准测试：对固定任务集重复执行 MCP 背后的同一 service 调用，
 * 输出每次查询的 P50/P95 延迟、紧凑 JSON 字节数与估算 token（bytes/3，与 TokenBudget 同口径）。
 *
 * <p>只测查询（不发 JSON-RPC，不含 JVM 启动），任务来自 JSON 任务文件：
 * <pre>
 * {"tasks":[
 *   {"name":"explore placeOrder","tool":"explore","query":"placeOrder","mode":"auto","limit":5},
 *   {"name":"callers","tool":"callers","symbol":"OrderService#placeOrder","depth":2},
 *   {"name":"change","tool":"change-context","files":["src/.../X.java"],"compact":true}
 * ]}
 * </pre>
 * 支持 tool：explore / callers / impact / affected-tests / change-context / index-status / stats。
 */
public final class Bench {

    public static final String VERSION = "0.8.49";
    private static final int MIN_RUNS = 1;
    private static final int MAX_RUNS = 200;

    private Bench() {
    }

    public static Map<String, Object> run(Path dbPath, Path tasksFile, int runs, int maxTokens, boolean compact) throws Exception {
        int n = Math.max(MIN_RUNS, Math.min(MAX_RUNS, runs));
        List<Task> tasks = loadTasks(tasksFile);
        Path db = dbPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(db)) {
            throw new IllegalArgumentException("图谱库不存在或不是普通文件: " + db);
        }
        long gcCount0 = totalGcCount();
        long gcTime0 = totalGcTime();
        long peakHeap = heapUsed();
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            String dbDisplay = db.toString().replace('\\', '/');
            GraphQueryService svc = new GraphQueryService(store, dbDisplay);
            ChangeContextService ccs = new ChangeContextService(store, svc, dbDisplay);
            FreshnessManager fm = new FreshnessManager(store, db);

            Map<String, Object> stats = svc.stats();
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("version", VERSION);
            out.put("db", dbDisplay);
            out.put("dbBytes", Files.size(db));
            out.put("repoRoot", store.getMeta("repo_root").orElse(""));
            out.put("journalMode", store.journalMode());
            out.put("graph", Json.obj("files", stats.get("files"), "symbols", stats.get("symbols"), "edges", stats.get("edges"),
                    "edgesByTier", stats.get("edgesByTier"), "edgesByResolver", stats.get("edgesByResolver"),
                    "resolverMode", stats.get("resolverMode"), "unresolvedRefs", stats.get("unresolvedRefs")));
            out.put("runs", n);
            out.put("warmup", 1);
            out.put("tokenMethod", "bytes/3 (与 TokenBudget 同口径的估算，非精确 tokenizer)");
            out.put("maxTokens", maxTokens);
            out.put("compact", compact);
            out.put("tasksFile", tasksFile.toAbsolutePath().normalize().toString().replace('\\', '/'));

            List<Object> results = new ArrayList<>();
            long totalBytes = 0;
            double totalP50 = 0;
            long taskPeak = 0;
            for (Task t : tasks) {
                Map<String, Object> r = runTask(t, svc, ccs, fm, n, maxTokens, compact);
                results.add(r);
                totalBytes += ((Number) r.get("bytes")).longValue();
                totalP50 += ((Number) r.get("p50Ms")).doubleValue();
                if (r.get("peakHeapUsedBytes") instanceof Number p) {
                    taskPeak = Math.max(taskPeak, p.longValue());
                }
            }
            out.put("tasks", results);
            out.put("total", Json.obj("tasks", tasks.size(), "bytes", totalBytes, "estTokens", (totalBytes + 2) / 3,
                    "sumP50Ms", round2(totalP50)));
            out.put("memory", Json.obj(
                    "peakHeapUsedBytes", Math.max(peakHeap, taskPeak),
                    "maxHeapBytes", Runtime.getRuntime().maxMemory(),
                    "gcCount", totalGcCount() - gcCount0,
                    "gcTimeMs", totalGcTime() - gcTime0,
                    "note", "JVM 进程内采样：峰值堆为每次查询后 used 堆最大值（非 OS RSS）；gcCount/gcTimeMs 为全部 GarbageCollectorMXBean 的增量"));
            return out;
        }
    }

    private static Map<String, Object> runTask(Task t, GraphQueryService svc, ChangeContextService ccs,
                                               FreshnessManager fm, int runs, int maxTokens, boolean compact) {
        // 预热一次（不计入统计），触发 JIT 与 SQLite 页缓存
        Supplier<Map<String, Object>> call = () -> dispatch(t, svc, ccs, fm, maxTokens, compact);
        Map<String, Object> warm = call.get();
        byte[] warmBytes = Json.compact(warm).getBytes(StandardCharsets.UTF_8);

        long[] samples = new long[runs];
        int bytes = warmBytes.length;
        long peakHeap = heapUsed();
        for (int i = 0; i < runs; i++) {
            long t0 = System.nanoTime();
            Map<String, Object> res = call.get();
            long t1 = System.nanoTime();
            samples[i] = (t1 - t0) / 1000L; // 微秒，避免毫秒取整为 0
            bytes = Json.compact(res).getBytes(StandardCharsets.UTF_8).length;
            peakHeap = Math.max(peakHeap, heapUsed());
        }
        Arrays.sort(samples);
        double avgUs = 0;
        for (long s : samples) {
            avgUs += s;
        }
        avgUs /= runs;
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("name", t.name);
        r.put("tool", t.tool);
        r.put("runs", runs);
        r.put("p50Ms", round2(percentile(samples, 50) / 1000.0));
        r.put("p95Ms", round2(percentile(samples, 95) / 1000.0));
        r.put("minMs", round2(samples[0] / 1000.0));
        r.put("maxMs", round2(samples[runs - 1] / 1000.0));
        r.put("avgMs", round2(avgUs / 1000.0));
        r.put("bytes", bytes);
        r.put("estTokens", (bytes + 2) / 3);
        r.put("peakHeapUsedBytes", peakHeap);
        Object budget = warm.get("budget");
        if (budget instanceof Map<?, ?> bm && bm.get("truncated") != null) {
            r.put("truncated", bm.get("truncated"));
        }
        Object mode = warm.get("mode");
        if (mode != null) {
            r.put("mode", mode);
        }
        return r;
    }

    static Map<String, Object> dispatch(Task t, GraphQueryService svc, ChangeContextService ccs,
                                        FreshnessManager fm, int maxTokens, boolean compact) {
        // v0.8.20：任务级 maxTokens/compact 覆盖全局默认（此前始终使用全局值，任务集里标了 compact:true 的 change-context 实际未精简）
        int taskMaxTokens = intArg(t.args, "maxTokens", maxTokens);
        boolean taskCompact = boolArg(t.args, "compact", compact);
        return switch (t.tool) {
            case "explore" -> svc.explore(str(t.args, "query"), intArg(t.args, "limit", 8),
                    boolArg(t.args, "includeSource", true), strOr(t.args, "detail", "normal"),
                    strOr(t.args, "mode", "auto"), taskMaxTokens, taskCompact);
            case "callers" -> svc.callers(str(t.args, "symbol"), intArg(t.args, "depth", 1),
                    intArg(t.args, "limit", 50), taskMaxTokens, taskCompact);
            case "impact" -> svc.impact(str(t.args, "symbol"), intArg(t.args, "depth", 3),
                    intArg(t.args, "limit", 100), taskMaxTokens, taskCompact);
            case "affected-tests" -> svc.affectedTests(str(t.args, "symbol"), intArg(t.args, "depth", 4),
                    intArg(t.args, "limit", 100), taskMaxTokens, taskCompact);
            case "change-context" -> ccs.changeContext(strOr(t.args, "base", ""), strOr(t.args, "head", ""),
                    strList(t.args.get("files")), taskMaxTokens, taskCompact, "markdown".equalsIgnoreCase(strOr(t.args, "format", "json")));
            case "index-status" -> fm.status();
            case "stats" -> svc.stats();
            default -> throw new IllegalArgumentException("bench 不支持的工具: " + t.tool
                    + "（支持 explore/callers/impact/affected-tests/change-context/index-status/stats）");
        };
    }

    // ------------------------------------------------------------------ 任务解析

    record Task(String name, String tool, Map<String, Object> args) {
    }

    @SuppressWarnings("unchecked")
    static List<Task> loadTasks(Path tasksFile) throws Exception {
        if (tasksFile == null || !Files.isRegularFile(tasksFile)) {
            throw new IllegalArgumentException("任务文件不存在或不是普通文件: " + tasksFile
                    + "（示例见 JAVA-MCP/benchmarks/tasks/shop.json）");
        }
        // v0.8.35：任务文件统一编码回退（UTF-8→GBK）并剥离 BOM，与 workspace/install 配置同口径
        Object parsed = MiniJson.parse(Text.stripBom(Text.read(tasksFile)));
        if (!(parsed instanceof Map<?, ?> root)) {
            throw new IllegalArgumentException("任务文件顶层必须是 JSON 对象: " + tasksFile);
        }
        Object listObj = root.get("tasks");
        if (!(listObj instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("任务文件缺少非空的 tasks 数组: " + tasksFile);
        }
        List<Task> tasks = new ArrayList<>();
        int idx = 0;
        for (Object o : list) {
            idx++;
            if (!(o instanceof Map<?, ?> m)) {
                throw new IllegalArgumentException("tasks[" + idx + "] 不是对象");
            }
            Map<String, Object> args = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                args.put(String.valueOf(e.getKey()), e.getValue());
            }
            Object toolObj = args.remove("tool");
            if (toolObj == null) {
                throw new IllegalArgumentException("tasks[" + idx + "] 缺少 tool");
            }
            String tool = String.valueOf(toolObj);
            Object nameObj = args.remove("name");
            String name = nameObj == null ? tool + "#" + idx : String.valueOf(nameObj);
            tasks.add(new Task(name, tool, args));
        }
        return tasks;
    }

    // ------------------------------------------------------------------ 参数读取

    private static String str(Map<String, Object> a, String key) {
        Object v = a.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            throw new IllegalArgumentException("bench 任务缺少参数: " + key);
        }
        return String.valueOf(v);
    }

    private static String strOr(Map<String, Object> a, String key, String def) {
        Object v = a.get(key);
        return v == null || String.valueOf(v).isBlank() ? def : String.valueOf(v);
    }

    private static int intArg(Map<String, Object> a, String key, int def) {
        Object v = a.get(key);
        if (v == null) {
            return def;
        }
        // v0.8.20：与 MCP ToolArgs 同口径——Number 不再直接 intValue() 截断/环绕，小数/越界报中文错误
        String s = String.valueOf(v).trim();
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            try {
                double d = Double.parseDouble(s);
                if (Double.isFinite(d) && d == Math.rint(d) && d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE) {
                    return (int) d;
                }
            } catch (NumberFormatException ignored) {
                // 落到统一报错
            }
            throw new IllegalArgumentException("bench 任务参数 " + key + " 需要是整数，实际为: " + v);
        }
    }

    private static boolean boolArg(Map<String, Object> a, String key, boolean def) {
        Object v = a.get(key);
        if (v == null) {
            return def;
        }
        if (v instanceof Boolean b) {
            return b;
        }
        // v0.8.20：布尔字面量口径与 CLI/MCP 一致（此前 "yes"/"1"/"on" 被 Boolean.parseBoolean 静默判 false）
        String s = String.valueOf(v).trim().toLowerCase(Locale.ROOT);
        return switch (s) {
            case "true", "1", "yes", "on" -> true;
            case "false", "0", "no", "off" -> false;
            default -> throw new IllegalArgumentException("bench 任务参数 " + key + " 需要是布尔值，实际为: " + v);
        };
    }

    private static List<String> strList(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) {
            for (Object x : l) {
                if (x != null && !String.valueOf(x).isBlank()) {
                    out.add(String.valueOf(x).trim());
                }
            }
        } else if (o != null) {
            for (String s : String.valueOf(o).split(",")) {
                if (!s.isBlank()) {
                    out.add(s.trim());
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ 统计

    /** 最近秩百分位（微秒）。samples 已升序。 */
    static long percentile(long[] sorted, int p) {
        if (sorted.length == 0) {
            return 0;
        }
        int rank = (int) Math.ceil(p / 100.0 * sorted.length);
        int idx = Math.max(0, Math.min(sorted.length - 1, rank - 1));
        return sorted[idx];
    }

    private static long heapUsed() {
        MemoryMXBean m = ManagementFactory.getMemoryMXBean();
        return m.getHeapMemoryUsage().getUsed();
    }

    private static long totalGcCount() {
        long n = 0;
        for (GarbageCollectorMXBean g : ManagementFactory.getGarbageCollectorMXBeans()) {
            if (g.getCollectionCount() > 0) {
                n += g.getCollectionCount();
            }
        }
        return n;
    }

    private static long totalGcTime() {
        long n = 0;
        for (GarbageCollectorMXBean g : ManagementFactory.getGarbageCollectorMXBeans()) {
            if (g.getCollectionTime() > 0) {
                n += g.getCollectionTime();
            }
        }
        return n;
    }

    static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
