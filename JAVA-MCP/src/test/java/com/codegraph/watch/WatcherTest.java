package com.codegraph.watch;

import com.codegraph.graph.Database;
import com.codegraph.graph.GraphStore;
import com.codegraph.indexer.ProjectIndexer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1-4 watch 模式：轮询 mtime/size 变化触发增量同步，无改动时 synced=false。
 */
class WatcherTest {

    @TempDir
    Path tmp;

    @Test
    void pollOnceSyncsOnChangeAndSkipsWhenClean() throws Exception {
        Path repo = tmp.resolve("watch-mini");
        write(repo, "src/demo/A.java", """
                package demo;
                public class A {
                    public int one() { return 1; }
                }
                """);
        Path db = tmp.resolve("watch.db");
        new ProjectIndexer().index(repo, db, false);

        Watcher watcher = new Watcher(db, 50);
        Map<String, Object> clean = watcher.pollOnce();
        assertEquals(Boolean.FALSE, clean.get("synced"), clean.toString());

        // 修改源码 → 下一轮轮询自动增量同步
        write(repo, "src/demo/A.java", """
                package demo;
                public class A {
                    public int one() { return 1; }
                    public int two() { return 2; }
                }
                """);
        Map<String, Object> changed = watcher.pollOnce();
        assertEquals(Boolean.TRUE, changed.get("synced"), changed.toString());
        assertEquals(1, ((Number) changed.get("filesIndexed")).intValue(), changed.toString());

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            assertFalse(store.findByKeys(List.of("demo.A#two()")).isEmpty(), "新增方法应已入库");
        }

        Map<String, Object> again = watcher.pollOnce();
        assertEquals(Boolean.FALSE, again.get("synced"), again.toString());
    }

    @Test
    void runPollsMaxTimesAndStopsCleanly() throws Exception {
        Path repo = tmp.resolve("watch-run");
        write(repo, "src/demo/B.java", "package demo;\npublic class B { public void go() { } }\n");
        Path db = tmp.resolve("watch-run.db");
        new ProjectIndexer().index(repo, db, false);

        Watcher watcher = new Watcher(db, 20);
        List<Map<String, Object>> events = new ArrayList<>();
        int polls = watcher.run(2, events::add);
        assertEquals(2, polls);
        assertTrue(events.isEmpty(), "无改动时不应回调 onSync: " + events);

        // 有新改动时回调
        write(repo, "src/demo/B.java", "package demo;\npublic class B { public void go() { helper(); } void helper() { } }\n");
        List<Map<String, Object>> events2 = new ArrayList<>();
        Watcher w2 = new Watcher(db, 20);
        assertEquals(1, w2.run(1, events2::add));
        assertEquals(1, events2.size(), "有改动时应回调一次 onSync");
        assertEquals(Boolean.TRUE, events2.get(0).get("synced"));
    }

    /** v0.8.40：仓库被删等确定性失败不再静默，run 循环回调失败事件；up-to-date 仍静默。 */
    @Test
    void runReportsFailuresInsteadOfSilentLoop() throws Exception {
        Path repo = tmp.resolve("watch-gone");
        write(repo, "src/demo/C.java", "package demo;\npublic class C { public void go() { } }\n");
        Path db = tmp.resolve("watch-gone.db");
        new ProjectIndexer().index(repo, db, false);

        // 仓库完好时 up-to-date 保持静默
        Watcher quiet = new Watcher(db, 20);
        List<Map<String, Object>> none = new ArrayList<>();
        assertEquals(1, quiet.run(1, none::add));
        assertTrue(none.isEmpty(), "无失败时不应回调: " + none);

        // 仓库被删后 repo-missing 每轮回调失败事件
        try (java.util.stream.Stream<Path> s = java.nio.file.Files.walk(repo)) {
            s.sorted(java.util.Comparator.reverseOrder()).forEach(pp -> {
                try { java.nio.file.Files.deleteIfExists(pp); } catch (IOException ignored) { }
            });
        }
        Watcher watcher = new Watcher(db, 20);
        List<Map<String, Object>> events = new ArrayList<>();
        int polls = watcher.run(2, events::add);
        assertEquals(2, polls);
        assertEquals(2, events.size(), "repo-missing 应每轮回调: " + events);
        for (Map<String, Object> ev : events) {
            assertEquals(Boolean.FALSE, ev.get("synced"));
            assertEquals("repo-missing", ev.get("reason"));
        }
    }

    /** v0.8.52：--max-failures 连续确定性失败达到上限后自动停止，避免后台 watch 无限刷失败事件。 */
    @Test
    void runStopsAfterMaxConsecutiveFailures() throws Exception {
        Path repo = tmp.resolve("watch-abort");
        write(repo, "src/demo/D.java", "package demo;\npublic class D { public void go() { } }\n");
        Path db = tmp.resolve("watch-abort.db");
        new ProjectIndexer().index(repo, db, false);
        try (java.util.stream.Stream<Path> s = Files.walk(repo)) {
            s.sorted(java.util.Comparator.reverseOrder()).forEach(pp -> {
                try { Files.deleteIfExists(pp); } catch (IOException ignored) { }
            });
        }
        Watcher watcher = new Watcher(db, 20, 2);
        List<Map<String, Object>> events = new ArrayList<>();
        int polls = watcher.run(10, events::add);
        assertEquals(2, polls, "连续 2 次失败后应自动停止（无需等到 max-polls）");
        assertTrue(watcher.abortedByFailures());
        assertEquals(2, watcher.consecutiveFailures());
        assertEquals(2, events.size(), events.toString());
        assertEquals("repo-missing", events.get(0).get("reason"));
    }

    private static void write(Path root, String rel, String content) throws IOException {
        Path f = root.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content, StandardCharsets.UTF_8);
    }
}
