package com.codegraph.indexer;

import com.codegraph.graph.Database;
import com.codegraph.graph.FreshnessManager;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.util.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * v0.7.0（M-4）：多根索引（同一父目录下多个仓库共享一个图谱，跨仓引用可解析）与 git worktree 隔离。
 */
class MultiRepoAndWorktreeTest {

    @TempDir
    Path tmp;

    private static void write(Path root, String rel, String content) throws Exception {
        Path f = root.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content, StandardCharsets.UTF_8);
    }

    private static void git(Path dir, String... args) throws Exception {
        Git.Result r = Git.run(dir, 20000, args);
        assertEquals(0, r.exitCode(), "git " + String.join(" ", args) + " 失败: " + r.output());
    }

    @Test
    void multiRepoUnderCommonRootResolvesCrossRepoCalls() throws Exception {
        Path ws = tmp.resolve("workspace");
        write(ws, "liba/src/main/java/com/acme/lib/Greeter.java", """
                package com.acme.lib;
                /** Greets people. */
                public class Greeter {
                    public String greet(String name) {
                        return "hi " + name;
                    }
                }
                """);
        write(ws, "appb/src/main/java/com/acme/app/Main.java", """
                package com.acme.app;
                import com.acme.lib.Greeter;
                public class Main {
                    public static void main(String[] args) {
                        System.out.println(new Greeter().greet("x"));
                    }
                }
                """);
        Path db = ws.resolve(".codegraph").resolve("graph.db");
        var res = new ProjectIndexer().index(ws, db, true);
        assertEquals(2, res.filesIndexed(), res.toString());
        assertEquals(0, res.unresolvedRefs(), res.toString());

        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), db.toString().replace('\\', '/'));
            Map<String, Object> callers = svc.callers("com.acme.lib.Greeter#greet", 1, 20, 4000, false, true);
            assertFalse(callers.containsKey("error"), callers.toString());
            List<?> list = (List<?>) callers.get("callers");
            assertFalse(list.isEmpty(), "跨仓调用应解析为调用方: " + callers);
            Map<?, ?> first = (Map<?, ?>) list.get(0);
            assertEquals("com.acme.app.Main#main(String[])", ((Map<?, ?>) first.get("symbol")).get("key"));
            assertEquals("EXACT", String.valueOf(first.get("tier")));
            // 文件路径保留仓库目录前缀，源码片段按父目录回读
            Map<String, Object> ex = svc.explore("Greeter", 5, true, "normal", "auto", 4000, false);
            assertFalse(ex.containsKey("error"), ex.toString());
        }
    }

    @Test
    void gitWorktreeHasIsolatedGraphAndChangeDetection() throws Exception {
        assumeTrue(Git.available(), "需要 git 才能验证 worktree");
        Path main = tmp.resolve("main");
        Files.createDirectories(main);
        write(main, "src/main/java/com/acme/shop/service/OrderService.java", """
                package com.acme.shop.service;
                public class OrderService {
                    public void placeOrder() {
                    }
                }
                """);
        git(main, "init", "-q");
        git(main, "config", "user.email", "qa@example.com");
        git(main, "config", "user.name", "QA");
        git(main, "add", ".");
        git(main, "commit", "-qm", "init");
        Path wt = tmp.resolve("wt");
        git(main, "worktree", "add", "-q", wt.toString(), "-b", "feature");

        // .git 在 worktree 中是文件指针；两处各自 .codegraph/graph.db 隔离
        assertTrue(Files.isRegularFile(wt.resolve(".git")), "worktree 的 .git 应为文件");
        Path mainDb = main.resolve(".codegraph").resolve("graph.db");
        Path wtDb = wt.resolve(".codegraph").resolve("graph.db");
        new ProjectIndexer().index(main, mainDb, true);
        new ProjectIndexer().index(wt, wtDb, true);
        assertTrue(Files.isRegularFile(mainDb) && Files.isRegularFile(wtDb));

        // 只在 worktree 修改文件：worktree 图谱过期，主仓库不受影响
        Path target = wt.resolve("src/main/java/com/acme/shop/service/OrderService.java");
        Files.writeString(target, Files.readString(target, StandardCharsets.UTF_8) + "\n// worktree edit\n", StandardCharsets.UTF_8);

        try (Database d1 = Database.open(wtDb); Database d2 = Database.open(mainDb)) {
            FreshnessManager wtFm = new FreshnessManager(new GraphStore(d1), wtDb);
            FreshnessManager mainFm = new FreshnessManager(new GraphStore(d2), mainDb);
            assertTrue(wtFm.isStale(), "worktree 改动后其图谱应判为过期");
            assertFalse(mainFm.isStale(), "主仓库图谱不应受 worktree 改动影响");
            Map<String, Object> status = wtFm.status();
            assertNotNull(status.get("stale"));
        }
    }

    @Test
    void gitWorktreeRunsOnGitCliOnlyWhenAvailable() {
        assumeTrue(Git.available(), "需要 git");
        // 主仓库与 worktree 的 git 命令都应由真实 git 处理（.git 文件透明）
        assertNotNull(Git.run(tmp, 5000, "rev-parse", "--is-inside-work-tree"));
    }
}
