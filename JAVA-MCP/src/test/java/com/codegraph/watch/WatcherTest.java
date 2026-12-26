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

    private static void write(Path root, String rel, String content) throws IOException {
        Path f = root.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content, StandardCharsets.UTF_8);
    }
}
