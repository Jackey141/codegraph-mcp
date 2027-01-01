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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** P0-5 新鲜度测试：轻量差异、自动 catch-up、冷却、status、索引单写者锁。 */
class FreshnessManagerTest {

    private static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();

    @TempDir
    Path tmp;

    private Path repo;
    private Path dbFile;
    private Database db;
    private GraphStore store;
    private FreshnessManager fm;

    @BeforeEach
    void setUp() throws Exception {
        System.setProperty("codegraph.sync.cooldownMs", "60000");
        System.setProperty("codegraph.index.lockWaitMs", "150");
        repo = tmp.resolve("repo");
        copyDir(FIXTURE, repo, ".codegraph");
        dbFile = tmp.resolve("graph.db");
        new ProjectIndexer().index(repo, dbFile, false);
        db = Database.open(dbFile);
        store = new GraphStore(db);
        fm = new FreshnessManager(store, dbFile);
    }

    @AfterEach
    void tearDown() {
        if (db != null) {
            db.close();
        }
        System.clearProperty("codegraph.sync.cooldownMs");
        System.clearProperty("codegraph.index.lockWaitMs");
    }

    /** v0.8.45：仅 mtime 变化（touch，内容哈希未变）的文件在 catch-up 后必须清除 stale，不能永久卡在 changes-detected。 */
    @Test
    void touchOnlyModificationSettlesToUpToDateAfterCatchUp() throws Exception {
        Path f = repo.resolve("src/main/java/com/acme/shop/service/OrderService.java");
        assertTrue(Files.isRegularFile(f), "夹具文件应存在: " + f);
        assertFalse(fm.isStale(), "初始应为最新");

        // 只把 mtime 往后拨 5 秒，内容一字不改（模拟 touch / 解压 / 复制覆盖同名文件）
        long newMtime = Files.getLastModifiedTime(f).toMillis() + 5_000L;
        Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(newMtime));
        assertTrue(fm.isStale(), "touch 后轻量 mtime 检查应判为待同步");
        assertEquals(List.of("src/main/java/com/acme/shop/service/OrderService.java"), fm.pendingChanges().modified());

        Map<String, Object> r = fm.catchUp(true);
        assertEquals(0, ((Number) r.get("filesIndexed")).intValue(), r.toString());
        assertEquals(Boolean.FALSE, r.get("synced"), r.toString());
        assertEquals("up-to-date", r.get("reason"), "内容未变时应以 up-to-date 收口: " + r);
        assertFalse(fm.isStale(), "touch 同步后不应继续报 stale（此前 files.mtime 未更新导致永远 stale）");
        assertTrue(fm.pendingChanges().isEmpty(), "pendingChanges 应为空: " + fm.pendingChanges());

        // 再次同步直接走 up-to-date 分支，不再进入索引重跑
        Map<String, Object> second = fm.catchUp(true);
        assertEquals("up-to-date", second.get("reason"), second.toString());
        assertEquals(Boolean.FALSE, second.get("synced"));
        assertFalse(fm.status().get("stale").equals(Boolean.TRUE), "index-status stale 也应为 false: " + fm.status().get("stale"));
    }

    @Test
    void autoCatchUpIndexesModifiedFileAndQueriesSeeNewEdges() throws Exception {
        assertFalse(fm.isStale(), "初始状态应与源码一致");
        Path controller = repo.resolve("src/main/java/com/acme/shop/web/OrderController.java");
        String src = Files.readString(controller, StandardCharsets.UTF_8);
        String changed = src.replace("return service.placeOrder(customerId, amount);",
                "service.find(\"warmup\");\n        return service.placeOrder(customerId, amount);");
        assertFalse(changed.equals(src), "夹具替换失败");
        Files.writeString(controller, changed, StandardCharsets.UTF_8);

        FreshnessManager.Pending p = fm.pendingChanges();
        assertTrue(p.modified().contains("src/main/java/com/acme/shop/web/OrderController.java"), p.toString());
        assertTrue(fm.isStale());

        Map<String, Object> r = fm.catchUp(false);
        assertEquals(Boolean.TRUE, r.get("synced"), r.toString());
        assertEquals(1, ((Number) r.get("filesIndexed")).intValue(), r.toString());
        assertFalse(fm.isStale(), "同步后应不再落后");

        GraphQueryService svc = new GraphQueryService(store, dbFile.toString());
        Set<String> keys = list(svc.callers("OrderService#find", 1, 50).get("callers")).stream()
                .map(m -> String.valueOf(map(m.get("symbol")).get("key"))).collect(Collectors.toSet());
        assertTrue(keys.contains("com.acme.shop.web.OrderController#createOrder(String,double)"), keys.toString());
    }

    @Test
    void cooldownSkipsSecondCheckUnlessForced() throws Exception {
        modify(controllerFile(), "return service.placeOrder(customerId, amount);",
                "service.find(\"warmup\");\n        return service.placeOrder(customerId, amount);");
        Map<String, Object> first = fm.catchUp(false);
        assertEquals(Boolean.TRUE, first.get("synced"), first.toString());

        // 冷却期内：再改一个文件，普通 catchUp 跳过检查
        modify(repo.resolve("src/main/java/com/acme/shop/util/Ids.java"), "return UUID.randomUUID().toString();",
                "return UUID.randomUUID().toString() + \"\";");
        Map<String, Object> second = fm.catchUp(false);
        assertEquals(Boolean.TRUE, second.get("skippedByCooldown"), second.toString());
        assertEquals(Boolean.FALSE, second.get("synced"));
        assertTrue(fm.isStale(), "冷却跳过时应仍能看到待同步差异");

        // 强制同步绕过冷却
        Map<String, Object> third = fm.catchUp(true);
        assertEquals(Boolean.TRUE, third.get("synced"), third.toString());
        assertEquals(Boolean.FALSE, third.containsKey("skippedByCooldown"));
        assertFalse(fm.isStale(), "仍待同步: " + fm.pendingChanges());
    }

    @Test
    void deletedAndAddedFilesAreDetectedAndApplied() throws Exception {
        Files.delete(repo.resolve("src/main/java/com/acme/shop/util/Ids.java"));
        Path added = repo.resolve("src/main/java/com/acme/shop/util/NewUtil.java");
        Files.writeString(added, "package com.acme.shop.util;\npublic class NewUtil {\n    public static String hi() { return \"hi\"; }\n}\n",
                StandardCharsets.UTF_8);

        FreshnessManager.Pending p = fm.pendingChanges();
        assertTrue(p.removed().contains("src/main/java/com/acme/shop/util/Ids.java"), p.toString());
        assertTrue(p.added().contains("src/main/java/com/acme/shop/util/NewUtil.java"), p.toString());

        Map<String, Object> r = fm.catchUp(true);
        assertEquals(Boolean.TRUE, r.get("synced"), r.toString());
        // v0.8.46：新增 NewUtil（1 文件）+ 被删 Ids 的调用方 OrderService 依赖重解析（1 文件），其余 8 文件保持未变
        assertEquals(2, ((Number) r.get("filesIndexed")).intValue(), r.toString());
        assertEquals(8, ((Number) r.get("filesUnchanged")).intValue(), r.toString());
        assertEquals(1, ((Number) r.get("filesRemoved")).intValue(), r.toString());
        assertFalse(store.findByKeys(List.of("com.acme.shop.util.NewUtil")).isEmpty());
        assertTrue(store.findByKeys(List.of("com.acme.shop.util.Ids")).isEmpty());
        assertEquals(0, store.stats().danglingEdges());
    }

    @Test
    void autoSyncKeepsExplicitClasspath() throws Exception {
        // 回归：自动同步曾固定传空 classpath，导致索引时显式 --classpath 的外部依赖在首次增量同步后丢失
        Path repo2 = tmp.resolve("repo-cp");
        copyDir(FIXTURE, repo2, ".codegraph");
        Path db2 = tmp.resolve("graph-cp.db");
        Path extraJar = tmp.resolve("libs/extra.jar");
        Files.createDirectories(extraJar.getParent());
        Files.write(extraJar, new byte[]{'P', 'K', 5, 6, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        new ProjectIndexer().index(repo2, db2, false, com.codegraph.indexer.ResolverMode.FAST, List.of(extraJar), null);
        try (Database d = Database.open(db2)) {
            GraphStore s = new GraphStore(d);
            String before = s.getMeta(ProjectIndexer.META_CLASSPATH).orElse(null);
            assertNotNull(before, "index 应把显式 classpath 写入元数据");
            assertTrue(before.contains("extra.jar"), before);
            Path f = repo2.resolve("src/main/java/com/acme/shop/util/Ids.java");
            String src = Files.readString(f, StandardCharsets.UTF_8);
            Files.writeString(f, src.replace("return UUID.randomUUID().toString();",
                    "return UUID.randomUUID().toString() + \"\";"), StandardCharsets.UTF_8);
            Map<String, Object> r = new FreshnessManager(s, db2).catchUp(true);
            assertEquals(Boolean.TRUE, r.get("synced"), r.toString());
            String after = s.getMeta(ProjectIndexer.META_CLASSPATH).orElse(null);
            assertNotNull(after, "自动同步后显式 classpath 不应丢失");
            assertTrue(after.contains("extra.jar"), after);
        }
    }

    @Test
    void statusReportsFreshnessCoverageJournalAndLock() throws Exception {
        Map<String, Object> st = fm.status();
        assertEquals("wal", st.get("journalMode"), st.toString());
        assertEquals(Boolean.FALSE, st.get("indexLockHeld"));
        assertEquals(Boolean.FALSE, st.get("stale"));
        assertEquals(10, ((Number) st.get("files")).intValue());
        assertNotNull(map(st.get("coverage")).get("unresolvedRefs"));
        assertTrue(String.valueOf(st.get("hint")).contains("一致"), String.valueOf(st.get("hint")));

        modify(controllerFile(), "return service.placeOrder(customerId, amount);",
                "return service.placeOrder(customerId, amount); // touched");
        Map<String, Object> st2 = fm.status();
        assertEquals(Boolean.TRUE, st2.get("stale"));
        assertEquals(1, ((Number) map(st2.get("pending")).get("modified")).intValue(), String.valueOf(st2.get("pending")));
        assertTrue(String.valueOf(st2.get("hint")).contains("sync"), String.valueOf(st2.get("hint")));
    }

    @Test
    void indexLockRejectsConcurrentWriterAndReleasesAfterwards() throws Exception {
        try (IndexLock held = IndexLock.acquire(dbFile, 0)) {
            assertTrue(IndexLock.isHeld(dbFile), "持锁期间 isHeld 应为 true");
            long t0 = System.currentTimeMillis();
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> new ProjectIndexer().index(repo, dbFile, false));
            assertTrue(ex.getMessage().contains("另一个索引进程"), ex.getMessage());
            assertTrue(System.currentTimeMillis() - t0 >= 100, "应按 lockWaitMs 等待后再拒绝");
        }
        assertFalse(IndexLock.isHeld(dbFile), "释放后 isHeld 应为 false");
        // 释放后可正常索引（无变化 → 全部跳过）
        assertEquals(0, new ProjectIndexer().index(repo, dbFile, false).filesIndexed());
    }

    // ------------------------------------------------------------------ helpers

    private Path controllerFile() {
        return repo.resolve("src/main/java/com/acme/shop/web/OrderController.java");
    }

    private void modify(Path file, String from, String to) throws IOException {
        String src = Files.readString(file, StandardCharsets.UTF_8);
        String changed = src.replace(from, to);
        assertFalse(changed.equals(src), "夹具替换失败: " + file);
        Files.writeString(file, changed, StandardCharsets.UTF_8);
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
