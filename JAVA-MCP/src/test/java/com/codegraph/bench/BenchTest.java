package com.codegraph.bench;

import com.codegraph.indexer.ProjectIndexer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** P0-7 进程内基准测试：任务解析、各工具分发、P50/P95 统计与 token 估算。 */
class BenchTest {

    private static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();

    @TempDir
    Path tmp;

    private Path db;
    private Path tasks;

    @BeforeEach
    void setUp() throws Exception {
        db = tmp.resolve("graph.db");
        new ProjectIndexer().index(FIXTURE, db, true);
        tasks = tmp.resolve("tasks.json");
        Files.writeString(tasks, """
                {
                  "tasks": [
                    {"name": "explore placeOrder", "tool": "explore", "query": "placeOrder", "mode": "auto", "limit": 5},
                    {"name": "callers placeOrder", "tool": "callers", "symbol": "OrderService#placeOrder", "depth": 2},
                    {"name": "impact calculate", "tool": "impact", "symbol": "com.acme.shop.service.PricingCalculator#calculate", "depth": 3},
                    {"name": "tests calculate", "tool": "affected-tests", "symbol": "com.acme.shop.service.PricingCalculator#calculate"},
                    {"name": "change pricing", "tool": "change-context", "files": ["src/main/java/com/acme/shop/service/PricingCalculator.java"], "compact": true},
                    {"tool": "index-status"},
                    {"tool": "stats"}
                  ]
                }
                """, StandardCharsets.UTF_8);
    }

    @Test
    void runsAllToolsAndReportsLatencyBytesAndTokens() throws Exception {
        Map<String, Object> res = Bench.run(db, tasks, 3, 4000, false);
        assertEquals("0.8.42", res.get("version"));
        Map<String, Object> mem = (Map<String, Object>) res.get("memory");
        assertNotNull(mem, "应包含 memory 块");
        assertTrue(((Number) mem.get("peakHeapUsedBytes")).longValue() > 0);
        assertTrue(mem.containsKey("gcCount") && mem.containsKey("gcTimeMs"));
        assertEquals(Boolean.FALSE, res.get("compact"));
        assertEquals(3, ((Number) res.get("runs")).intValue());
        assertEquals(1, ((Number) res.get("warmup")).intValue());
        assertTrue(((Number) res.get("dbBytes")).longValue() > 0);
        assertEquals("wal", res.get("journalMode"));
        Map<String, Object> graph = map(res.get("graph"));
        assertEquals(10, ((Number) graph.get("files")).intValue());
        assertNotNull(res.get("tokenMethod"));

        List<Map<String, Object>> list = list(res.get("tasks"));
        assertEquals(7, list.size());
        long sumBytes = 0;
        double sumP50 = 0;
        for (Map<String, Object> t : list) {
            assertNotNull(t.get("name"), t.toString());
            assertNotNull(t.get("tool"));
            assertEquals(3, ((Number) t.get("runs")).intValue());
            assertTrue(((Number) t.get("p50Ms")).doubleValue() >= 0, t.toString());
            assertTrue(((Number) t.get("p95Ms")).doubleValue() >= ((Number) t.get("p50Ms")).doubleValue(), t.toString());
            assertTrue(((Number) t.get("minMs")).doubleValue() <= ((Number) t.get("avgMs")).doubleValue(), t.toString());
            assertTrue(((Number) t.get("bytes")).intValue() > 0, t.toString());
            assertEquals((((Number) t.get("bytes")).intValue() + 2) / 3, ((Number) t.get("estTokens")).intValue(),
                    "估算 token 必须与 bytes/3 口径一致: " + t);
            sumBytes += ((Number) t.get("bytes")).longValue();
            sumP50 += ((Number) t.get("p50Ms")).doubleValue();
        }
        assertEquals("explore", list.get(0).get("tool"));
        assertEquals("auto", list.get(0).get("mode"));
        assertEquals("index-status#6", list.get(5).get("name"), "未命名任务应回退为 tool#序号");
        assertEquals(4000, ((Number) res.get("maxTokens")).intValue());

        Map<String, Object> total = map(res.get("total"));
        assertEquals(7, ((Number) total.get("tasks")).intValue());
        assertEquals(sumBytes, ((Number) total.get("bytes")).longValue());
        assertEquals((sumBytes + 2) / 3, ((Number) total.get("estTokens")).longValue());
        assertTrue(((Number) total.get("sumP50Ms")).doubleValue() <= sumP50 + 0.1);

        // explore 结果在 4000 默认预算内不应被裁剪
        Map<String, Object> explore = list.get(0);
        assertEquals(Boolean.FALSE, explore.get("truncated"), explore.toString());
    }

    @Test
    void rejectsMissingOrInvalidTaskFiles() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> Bench.run(db, tmp.resolve("absent.json"), 1, 4000, false));

        Path noTasks = tmp.resolve("empty.json");
        Files.writeString(noTasks, "{\"tasks\": []}", StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> Bench.run(db, noTasks, 1, 4000, false));

        Path badTool = tmp.resolve("bad-tool.json");
        Files.writeString(badTool, "{\"tasks\": [{\"tool\": \"nope\"}]}", StandardCharsets.UTF_8);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> Bench.run(db, badTool, 1, 4000, false));
        assertTrue(ex.getMessage().contains("不支持的工具"), ex.getMessage());

        Path missingArg = tmp.resolve("missing-arg.json");
        Files.writeString(missingArg, "{\"tasks\": [{\"tool\": \"explore\"}]}", StandardCharsets.UTF_8);
        IllegalArgumentException ex2 = assertThrows(IllegalArgumentException.class, () -> Bench.run(db, missingArg, 1, 4000, false));
        assertTrue(ex2.getMessage().contains("query"), ex2.getMessage());

        assertThrows(IllegalArgumentException.class, () -> Bench.run(tmp.resolve("nope.db"), tasks, 1, 4000, false));
    }

    @Test
    void taskLevelCompactOverrideIsHonored() throws Exception {
        // 回归（v0.8.20）：Bench.dispatch 始终用全局 compact，任务集里标了 compact:true 的 change-context 实际未精简
        Path t = tmp.resolve("compact.json");
        Files.writeString(t, """
                {
                  "tasks": [
                    {"name": "change full", "tool": "change-context", "files": ["src/main/java/com/acme/shop/service/PricingCalculator.java"], "compact": false},
                    {"name": "change compact", "tool": "change-context", "files": ["src/main/java/com/acme/shop/service/PricingCalculator.java"], "compact": true}
                  ]
                }
                """, StandardCharsets.UTF_8);
        Map<String, Object> res = Bench.run(db, t, 1, 4000, false);
        List<Map<String, Object>> list = list(res.get("tasks"));
        int fullBytes = ((Number) list.get(0).get("bytes")).intValue();
        int compactBytes = ((Number) list.get(1).get("bytes")).intValue();
        assertTrue(compactBytes < fullBytes, "任务级 compact:true 应生效: full=" + fullBytes + " compact=" + compactBytes);
    }

    @Test
    void rejectsFractionalOrInvalidTaskArgumentTypes() throws Exception {
        // 回归（v0.8.20）：任务参数 Number 此前直接 intValue() 截断/环绕，布尔字符串非法值静默 false
        Path frac = tmp.resolve("frac.json");
        Files.writeString(frac, "{\"tasks\": [{\"tool\": \"explore\", \"query\": \"placeOrder\", \"limit\": 8.5}]}", StandardCharsets.UTF_8);
        IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class, () -> Bench.run(db, frac, 1, 4000, false));
        assertTrue(e1.getMessage().contains("需要是整数"), e1.getMessage());

        Path overflow = tmp.resolve("overflow.json");
        Files.writeString(overflow, "{\"tasks\": [{\"tool\": \"explore\", \"query\": \"placeOrder\", \"limit\": 2147483648}]}", StandardCharsets.UTF_8);
        IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class, () -> Bench.run(db, overflow, 1, 4000, false));
        assertTrue(e2.getMessage().contains("需要是整数"), e2.getMessage());

        Path badBool = tmp.resolve("badbool.json");
        Files.writeString(badBool, "{\"tasks\": [{\"tool\": \"explore\", \"query\": \"placeOrder\", \"compact\": \"maybe\"}]}", StandardCharsets.UTF_8);
        IllegalArgumentException e3 = assertThrows(IllegalArgumentException.class, () -> Bench.run(db, badBool, 1, 4000, false));
        assertTrue(e3.getMessage().contains("需要是布尔值"), e3.getMessage());
    }

    @Test
    void percentileUsesNearestRank() {
        long[] s = {10, 20, 30, 40, 50, 60, 70, 80, 90, 100};
        assertEquals(50, Bench.percentile(s, 50));
        assertEquals(100, Bench.percentile(s, 95));
        assertEquals(10, Bench.percentile(s, 1));
        assertEquals(100, Bench.percentile(s, 100));
        assertEquals(0, Bench.percentile(new long[0], 50));
    }

    @Test
    void repoTaskFilesAreWellFormed() throws Exception {
        // 仓库自带的任务文件必须能被解析且非空
        Path shop = Path.of("benchmarks", "tasks", "shop.json");
        List<Bench.Task> shopTasks = Bench.loadTasks(shop);
        assertTrue(shopTasks.size() >= 6, "shop 任务集过少");
        Path self = Path.of("benchmarks", "tasks", "codegraph-self.json");
        List<Bench.Task> selfTasks = Bench.loadTasks(self);
        assertTrue(selfTasks.size() >= 6, "self 任务集过少");
    }

    @Test
    void gbkAndBomTaskFilesAreParsed() throws Exception {
        // 回归（v0.8.35）：Bench.loadTasks 固定按 UTF-8 读取且不剥 BOM，中文 Windows 下以 GBK/BOM 保存的任务文件直接解析失败
        String json = "{\"tasks\":[{\"name\":\"中文任务\",\"tool\":\"explore\",\"query\":\"placeOrder\",\"limit\":5}]}\n";
        Path gbk = tmp.resolve("tasks-gbk.json");
        Files.write(gbk, json.getBytes(java.nio.charset.Charset.forName("GBK")));
        List<Bench.Task> g = Bench.loadTasks(gbk);
        assertEquals(1, g.size(), g.toString());
        assertEquals("中文任务", g.get(0).name(), g.toString());
        assertEquals("explore", g.get(0).tool(), g.toString());

        Path bom = tmp.resolve("tasks-bom.json");
        byte[] utf8 = json.getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[utf8.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(utf8, 0, withBom, 3, utf8.length);
        Files.write(bom, withBom);
        List<Bench.Task> b = Bench.loadTasks(bom);
        assertEquals(1, b.size(), b.toString());
        assertEquals("中文任务", b.get(0).name(), b.toString());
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
