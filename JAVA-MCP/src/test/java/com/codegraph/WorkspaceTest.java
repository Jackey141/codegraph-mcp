package com.codegraph;

import com.codegraph.graph.Database;
import com.codegraph.graph.FreshnessManager;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.graph.Workspace;
import com.codegraph.install.Doctor;
import com.codegraph.util.MiniJson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v0.7.1：多仓 workspace 清单（init / list / status）与跨仓同名 FQN 冲突检测。
 */
class WorkspaceTest {

    @TempDir
    Path tmp;

    private static void write(Path root, String rel, String content) throws Exception {
        Path f = root.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content, StandardCharsets.UTF_8);
    }

    private static String runMain(String... args) throws Exception {
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(buf, true, StandardCharsets.UTF_8));
            int rc = Main.run(args);
            assertEquals(0, rc, "command rc: " + String.join(" ", args));
        } finally {
            System.setOut(old);
        }
        return buf.toString(StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> json(String s) {
        return (Map<String, Object>) MiniJson.parse(s);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> check(Map<String, Object> doctorRes, String name) {
        List<Object> checks = (List<Object>) doctorRes.get("checks");
        for (Object o : checks) {
            Map<String, Object> c = (Map<String, Object>) o;
            if (name.equals(c.get("name"))) {
                return c;
            }
        }
        return null;
    }

    @Test
    void initListIndexAndReportCrossRepoFqnConflicts() throws Exception {
        Path ws = tmp.resolve("ws");
        write(ws, "liba/src/main/java/demo/Util.java",
                "package demo;\npublic class Util {\n    public static String hi() { return \"a\"; }\n}\n");
        write(ws, "appb/src/main/java/demo/Util.java",
                "package demo;\npublic class Util {\n    public static String hi() { return \"b\"; }\n}\n");

        // init 扫描直接子目录
        Map<String, Object> init = json(runMain("workspace", "init", ws.toString()));
        assertEquals("created", init.get("action"), init.toString());
        assertTrue(Files.isRegularFile(ws.resolve(".codegraph/workspace.json")));
        assertEquals(2, ((List<?>) init.get("repos")).size(), init.toString());
        // 重复 init 不覆盖（exists），--force 才 updated
        assertEquals("exists", json(runMain("workspace", "init", ws.toString())).get("action"));
        assertEquals("updated", json(runMain("workspace", "init", ws.toString(), "--force")).get("action"));

        Map<String, Object> list = json(runMain("workspace", "list", ws.toString()));
        assertEquals(2, ((List<?>) list.get("repos")).size());
        assertTrue(list.get("repos").toString().contains("liba") && list.get("repos").toString().contains("appb"));

        // 索引父目录：输出含 workspace 摘要与冲突计数
        Map<String, Object> idx = json(runMain("index", ws.toString(), "--full"));
        @SuppressWarnings("unchecked")
        Map<String, Object> wsInfo = (Map<String, Object>) idx.get("workspace");
        assertNotNull(wsInfo, "index 输出应含 workspace: " + idx.keySet());
        assertEquals(Boolean.TRUE, wsInfo.get("configured"), wsInfo.toString());
        assertTrue(((Number) wsInfo.get("conflictCount")).intValue() >= 1, wsInfo.toString());
        assertTrue(String.valueOf(wsInfo.get("conflicts")).contains("demo.Util"), wsInfo.toString());

        // workspace status 汇总清单 + 索引状态 + 冲突
        Map<String, Object> status = json(runMain("workspace", "status", ws.toString()));
        assertEquals(2, ((List<?>) status.get("repos")).size());
        @SuppressWarnings("unchecked")
        Map<String, Object> idxInfo = (Map<String, Object>) status.get("index");
        assertEquals(Boolean.TRUE, idxInfo.get("configured"));
        assertTrue(((Number) idxInfo.get("conflictCount")).intValue() >= 1);
        assertTrue(String.valueOf(idxInfo.get("conflicts")).contains("demo.Util"), status.toString());

        // stats / overview 含 workspace 块
        Path db = ws.resolve(".codegraph").resolve("graph.db");
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            @SuppressWarnings("unchecked")
            Map<String, Object> statsWs = (Map<String, Object>) new GraphQueryService(store, db.toString()).stats().get("workspace");
            assertEquals(Boolean.TRUE, statsWs.get("configured"));
            assertTrue(((Number) statsWs.get("conflictCount")).intValue() >= 1);
            assertTrue(store.getMeta(Workspace.META_MANIFEST).isPresent());

            // doctor：workspace 检查为 warn，提示冲突
            Map<String, Object> doctor = new Doctor().check(ws, db);
            Map<String, Object> wsCheck = check(doctor, "workspace");
            assertNotNull(wsCheck, "doctor 应含 workspace 检查项: " + doctor.get("checks"));
            assertEquals("warn", wsCheck.get("level"), wsCheck.toString());
            assertTrue(String.valueOf(wsCheck.get("message")).contains("冲突"), wsCheck.toString());
        }
    }

    @Test
    void cleanWorkspaceHasNoConflictsAndDoctorOk() throws Exception {
        Path ws = tmp.resolve("ws-clean");
        write(ws, "liba/src/main/java/com/acme/lib/Greeter.java",
                "package com.acme.lib;\npublic class Greeter {\n    public String greet(String n) { return \"hi \" + n; }\n}\n");
        write(ws, "appb/src/main/java/com/acme/app/Main.java",
                "package com.acme.app;\nimport com.acme.lib.Greeter;\npublic class Main {\n    public static void main(String[] a) { System.out.println(new Greeter().greet(\"x\")); }\n}\n");
        assertEquals("created", json(runMain("workspace", "init", ws.toString())).get("action"));
        Map<String, Object> idx = json(runMain("index", ws.toString(), "--full"));
        @SuppressWarnings("unchecked")
        Map<String, Object> wsInfo = (Map<String, Object>) idx.get("workspace");
        assertNotNull(wsInfo);
        assertEquals(0, ((Number) wsInfo.get("conflictCount")).intValue(), wsInfo.toString());
        assertFalse(wsInfo.containsKey("conflicts"), "无冲突时不应输出 conflicts 列表");

        Path db = ws.resolve(".codegraph").resolve("graph.db");
        // 跨仓调用解析仍为 EXACT
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            @SuppressWarnings("unchecked")
            var callers = new GraphQueryService(store, db.toString()).callers("com.acme.lib.Greeter#greet", 1, 10, 4000, false, true);
            assertEquals("EXACT", String.valueOf(((Map<?, ?>) ((List<?>) callers.get("callers")).get(0)).get("tier")));
            Map<String, Object> doctor = new Doctor().check(ws, db);
            Map<String, Object> wsCheck = check(doctor, "workspace");
            assertNotNull(wsCheck, doctor.get("checks").toString());
            assertEquals("ok", wsCheck.get("level"), wsCheck.toString());
            assertTrue(String.valueOf(wsCheck.get("message")).contains("无相同 FQN 冲突"), wsCheck.toString());
        }
    }

    @Test
    void workspaceCommandsValidateInputs() {
        Path empty = tmp.resolve("empty-ws");
        try {
            Files.createDirectories(empty);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        Exception initEx = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "init", empty.toString()));
        assertTrue(initEx.getMessage().contains("未在") || initEx.getMessage().contains("未发现"), initEx.getMessage());
        Exception listEx = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "list", empty.toString()));
        assertTrue(listEx.getMessage().contains("workspace init"), listEx.getMessage());
    }

    @Test
    void manifestScopesIndexingAndExcludeResolvesConflicts() throws Exception {
        Path ws = tmp.resolve("ws-scope");
        write(ws, "liba/src/main/java/demo/Util.java",
                "package demo;\npublic class Util {\n    public static String hi() { return \"a\"; }\n}\n");
        write(ws, "appb/src/main/java/demo/Util.java",
                "package demo;\npublic class Util {\n    public static String hi() { return \"b\"; }\n}\n");
        write(ws, "appb/src/main/java/demo/App.java",
                "package demo;\npublic class App {\n    public static void main(String[] a) { Util.hi(); }\n}\n");
        assertEquals("created", json(runMain("workspace", "init", ws.toString())).get("action"));
        // 清单之外的目录（init 之后新增）不在索引范围内
        write(ws, "stray/src/main/java/x/Stray.java", "package x;\npublic class Stray { public void go() { } }\n");

        Map<String, Object> idx = json(runMain("index", ws.toString(), "--full"));
        assertEquals(3, ((Number) idx.get("filesIndexed")).intValue(), "只应索引清单内仓库文件: " + idx);
        @SuppressWarnings("unchecked")
        Map<String, Object> wsInfo = (Map<String, Object>) idx.get("workspace");
        assertTrue(((Number) wsInfo.get("conflictCount")).intValue() >= 1, wsInfo.toString());
        List<?> repos = (List<?>) wsInfo.get("repos");
        assertEquals(2, repos.size());
        Map<?, ?> liba = repos.stream().map(o -> (Map<?, ?>) o)
                .filter(m -> "liba".equals(m.get("name"))).findFirst().orElseThrow();
        assertEquals(1, ((Number) liba.get("files")).intValue(), "逐仓 files 计数: " + liba);

        Path db = ws.resolve(".codegraph").resolve("graph.db");
        // 排除文件前：清单外 stray 不应让图谱一直 stale
        try (Database d = Database.open(db)) {
            FreshnessManager fm = new FreshnessManager(new GraphStore(d), db);
            assertFalse(fm.isStale(), "清单外的 stray 文件不应被当作待同步改动: " + fm.status());
        }

        // exclude 冲突文件后重建：冲突消失，且被排除文件已从图谱移除
        Map<String, Object> ex = json(runMain("workspace", "exclude", "appb/src/main/java/demo/Util.java", ws.toString()));
        assertEquals("added", ex.get("action"), ex.toString());
        assertTrue(String.valueOf(ex.get("excludes")).contains("Util.java"), ex.toString());
        Map<String, Object> idx2 = json(runMain("index", ws.toString(), "--full"));
        assertEquals(2, ((Number) idx2.get("filesIndexed")).intValue(), "排除后应只剩 liba/Util.java 与 appb/App.java: " + idx2);
        @SuppressWarnings("unchecked")
        Map<String, Object> ws2 = (Map<String, Object>) idx2.get("workspace");
        assertEquals(0, ((Number) ws2.get("conflictCount")).intValue(), ws2.toString());
        assertTrue(String.valueOf(ws2.get("excludes")).contains("Util.java"));
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            assertFalse(store.loadFiles().containsKey("appb/src/main/java/demo/Util.java"), "被排除文件应从图谱移除");
            assertFalse(new FreshnessManager(store, db).isStale(), "排除文件/清单外文件不应导致 stale");
        }

        // unexclude 后恢复冲突
        assertEquals("removed", json(runMain("workspace", "unexclude", "appb/src/main/java/demo/Util.java", ws.toString())).get("action"));
        Map<String, Object> idx3 = json(runMain("index", ws.toString(), "--full"));
        @SuppressWarnings("unchecked")
        Map<String, Object> ws3 = (Map<String, Object>) idx3.get("workspace");
        assertTrue(((Number) ws3.get("conflictCount")).intValue() >= 1, "取消排除后冲突应再次出现");
    }

    @Test
    void nestedReposCanBeAddedRemovedAndAreScoped() throws Exception {
        Path ws = tmp.resolve("ws-nested");
        write(ws, "group/liba/src/main/java/com/acme/lib/Greeter.java",
                "package com.acme.lib;\npublic class Greeter {\n    public String greet(String n) { return \"hi \" + n; }\n}\n");
        write(ws, "group/appb/src/main/java/com/acme/app/Main.java",
                "package com.acme.app;\nimport com.acme.lib.Greeter;\npublic class Main {\n    public static void main(String[] a) { System.out.println(new Greeter().greet(\"x\")); }\n}\n");

        // 嵌套目录（group/liba）不会被 init 自动发现（group 不是仓库，也无直接 pom/src/main/java）
        Exception initEx = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "init", ws.toString()));
        assertTrue(initEx.getMessage().contains("下发现"), initEx.getMessage());
        // 清单之外散落的源码目录（之后新增，不属于任何清单仓库）
        write(ws, "loose/Other.java", "package loose;\npublic class Other { }\n");

        // 用 workspace add 显式加入嵌套仓库
        assertEquals("added", json(runMain("workspace", "add", "group/liba", ws.toString())).get("action"));
        assertEquals("added", json(runMain("workspace", "add", "group/appb", ws.toString())).get("action"));
        assertEquals("exists", json(runMain("workspace", "add", "group/liba", ws.toString())).get("action"));
        Map<String, Object> list = json(runMain("workspace", "list", ws.toString()));
        assertEquals(2, ((List<?>) list.get("repos")).size());
        assertTrue(String.valueOf(list.get("repos")).contains("group/liba"), list.toString());

        Map<String, Object> idx = json(runMain("index", ws.toString(), "--full"));
        assertEquals(2, ((Number) idx.get("filesIndexed")).intValue(), "只应索引清单中的两个嵌套仓库（loose/ 被忽略）: " + idx);
        assertEquals(3, ((Number) idx.get("edges")).intValue(), idx.toString());
        assertEquals(0, ((Number) idx.get("unresolvedRefs")).intValue(), idx.toString());
        @SuppressWarnings("unchecked")
        Map<String, Object> wsInfo = (Map<String, Object>) idx.get("workspace");
        List<?> repos = (List<?>) wsInfo.get("repos");
        for (Object o : repos) {
            assertEquals(1, ((Number) ((Map<?, ?>) o).get("files")).intValue(), "逐仓 files 计数: " + o);
        }

        Path db = ws.resolve(".codegraph").resolve("graph.db");
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            @SuppressWarnings("unchecked")
            var callers = new GraphQueryService(store, db.toString()).callers("com.acme.lib.Greeter#greet", 1, 10, 4000, false, true);
            assertEquals("EXACT", String.valueOf(((Map<?, ?>) ((List<?>) callers.get("callers")).get(0)).get("tier")));
        }

        // remove 后重建：只剩一个仓库的文件
        Map<String, Object> rm = json(runMain("workspace", "remove", "liba", ws.toString()));
        assertEquals("removed", rm.get("action"), rm.toString());
        Map<String, Object> idx2 = json(runMain("index", ws.toString(), "--full"));
        assertEquals(1, ((Number) idx2.get("filesIndexed")).intValue(), idx2.toString());
        Exception rmEx = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "remove", "nope", ws.toString()));
        assertTrue(rmEx.getMessage().contains("清单中没有仓库"), rmEx.getMessage());
    }

    @Test
    void excludePatternsSupportPathsDirsAndGlobs() {
        assertTrue(Workspace.isExcluded("appb/src/main/java/demo/Util.java", List.of("appb/src/main/java/demo/Util.java")));
        assertTrue(Workspace.isExcluded("appb/src/main/java/demo/Util.java", List.of("appb/**")));
        assertTrue(Workspace.isExcluded("appb/src/main/java/demo/Util.java", List.of("appb/")));
        assertTrue(Workspace.isExcluded("appb/src/main/java/demo/Util.java", List.of("appb/src/main/java/demo")));
        assertTrue(Workspace.isExcluded("appb/src/main/java/demo/Util.java", List.of("**/Util.java")));
        assertFalse(Workspace.isExcluded("liba/src/main/java/demo/Util.java", List.of("appb/**")));
        assertFalse(Workspace.isExcluded("appb/src/main/java/demo/App.java", List.of("appb/src/main/java/demo/Util.java")));
        assertFalse(Workspace.isExcluded("liba/src/main/java/demo/App.java", List.of()));
    }

    @Test
    void conflictingSymbolsAreIsolatedPerRepoNamespace() throws Exception {
        // 清单按目录名排序发现：pa 在 pb 之前 → pa 保留原名（canonical），pb 的冲突符号加 pb:: 前缀
        Path ws = tmp.resolve("ws-isolate");
        write(ws, "pa/src/main/java/demo/Util.java",
                "package demo;\npublic class Util {\n    public static String hi() { return \"a\"; }\n}\n");
        write(ws, "pa/src/main/java/demo/UseA.java",
                "package demo;\npublic class UseA {\n    public static void main(String[] a) { Util.hi(); }\n}\n");
        write(ws, "pb/src/main/java/demo/Util.java",
                "package demo;\npublic class Util {\n    public static String hi() { return \"b\"; }\n    public static String onlyB() { return \"only\"; }\n}\n");
        write(ws, "pb/src/main/java/demo/UseB.java",
                "package demo;\npublic class UseB {\n    public static void main(String[] a) { Util.hi(); Util.onlyB(); }\n}\n");
        Map<String, Object> init = json(runMain("workspace", "init", ws.toString()));
        assertEquals("created", init.get("action"), init.toString());

        Map<String, Object> idx = json(runMain("index", ws.toString(), "--full"));
        @SuppressWarnings("unchecked")
        Map<String, Object> wsInfo = (Map<String, Object>) idx.get("workspace");
        assertNotNull(wsInfo, idx.toString());
        assertEquals(Boolean.TRUE, wsInfo.get("isolated"), wsInfo.toString());
        assertTrue(((Number) wsInfo.get("scopedCount")).intValue() >= 2, wsInfo.toString());
        assertTrue(((Number) wsInfo.get("conflictCount")).intValue() >= 1, wsInfo.toString());
        String conflictsText = String.valueOf(wsInfo.get("conflicts"));
        assertTrue(conflictsText.contains("demo.Util"), conflictsText);
        assertTrue(conflictsText.contains("pb::demo.Util"), conflictsText);
        assertTrue(conflictsText.contains("canonicalRepo"), conflictsText);

        Path db = ws.resolve(".codegraph").resolve("graph.db");
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            List<com.codegraph.model.Symbol> syms = store.allSymbols();
            java.util.Set<String> keys = syms.stream().map(com.codegraph.model.Symbol::key)
                    .collect(java.util.stream.Collectors.toSet());
            assertTrue(keys.contains("demo.Util"), keys.toString());
            assertTrue(keys.contains("pb::demo.Util"), keys.toString());
            assertTrue(keys.contains("pb::demo.Util#hi()"), keys.toString());
            assertTrue(keys.contains("pb::demo.Util#onlyB()"), "仅 pb 声明的成员也应跟随所属类型隔离: " + keys);
            assertFalse(keys.contains("demo.Util#onlyB()"), "非 canonical 仓库的成员不应占用原名: " + keys);
            Map<String, com.codegraph.model.Symbol> byKey = new java.util.HashMap<>();
            for (com.codegraph.model.Symbol s : syms) {
                byKey.put(s.key(), s);
            }
            assertEquals("pa/src/main/java/demo/Util.java", byKey.get("demo.Util").filePath());
            assertEquals("pb/src/main/java/demo/Util.java", byKey.get("pb::demo.Util").filePath());

            GraphQueryService q = new GraphQueryService(store, db.toString());
            String callersCanonical = String.valueOf(q.callers("demo.Util#hi()", 1, 10, 4000, false, true).get("callers"));
            assertTrue(callersCanonical.contains("demo.UseA#main(String[])"), callersCanonical);
            assertFalse(callersCanonical.contains("demo.UseB"), "pb 的调用不应归到 canonical 符号: " + callersCanonical);
            String callersScoped = String.valueOf(q.callers("pb::demo.Util#hi()", 1, 10, 4000, false, true).get("callers"));
            assertTrue(callersScoped.contains("demo.UseB#main(String[])"), callersScoped);
            assertFalse(callersScoped.contains("demo.UseA"), "pa 的调用不应归到 pb 的隔离符号: " + callersScoped);
            String callersOnly = String.valueOf(q.callers("pb::demo.Util#onlyB()", 1, 10, 4000, false, true).get("callers"));
            assertTrue(callersOnly.contains("demo.UseB#main(String[])"), callersOnly);

            // doctor 提示冲突已隔离（仍为 warn，可供人工决定是否 exclude）
            Map<String, Object> wsCheck = check(new Doctor().check(ws, db), "workspace");
            assertNotNull(wsCheck, "doctor 应含 workspace 检查项");
            assertEquals("warn", wsCheck.get("level"), wsCheck.toString());
            assertTrue(String.valueOf(wsCheck.get("message")).contains("隔离"), wsCheck.toString());
        }

        // 增量索引：清单移除 pb 后（隔离集合变化）应自动全量重建，隔离消失且 pb 符号被清掉
        assertEquals("removed", json(runMain("workspace", "remove", "pb", ws.toString())).get("action"));
        Map<String, Object> idx2 = json(runMain("index", ws.toString()));
        @SuppressWarnings("unchecked")
        Map<String, Object> ws2 = (Map<String, Object>) idx2.get("workspace");
        assertEquals(0, ((Number) ws2.get("conflictCount")).intValue(), ws2.toString());
        assertEquals(Boolean.FALSE, ws2.get("isolated"), ws2.toString());
        assertEquals(2, ((Number) idx2.get("filesIndexed")).intValue(), idx2.toString());
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            boolean hasScoped = store.allSymbols().stream().anyMatch(s -> s.key().contains("::"));
            assertFalse(hasScoped, "消除冲突后应恢复未隔离的符号 key");
            assertFalse(store.loadFiles().containsKey("pb/src/main/java/demo/Util.java"), "被移除仓库的文件应从图谱移除");
        }
    }

    @Test
    void deepDiscoveryFindsNestedReposAndAddValidates() throws Exception {
        Path ws = tmp.resolve("ws-deep");
        write(ws, "group/liba/src/main/java/com/acme/lib/Greeter.java",
                "package com.acme.lib;\npublic class Greeter {\n    public String greet(String n) { return \"hi \" + n; }\n}\n");
        write(ws, "group/appb/src/main/java/com/acme/app/Main.java",
                "package com.acme.app;\nimport com.acme.lib.Greeter;\npublic class Main {\n    public static void main(String[] a) { System.out.println(new Greeter().greet(\"x\")); }\n}\n");
        write(ws, "deep/a/b/src/main/java/p/C.java", "package p;\npublic class C { }\n");
        write(ws, "notes/readme.txt", "hello");

        // 默认只扫描直接子目录：group/deep 都不是仓库 → 报错并提示 --deep
        Exception plain = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "init", ws.toString()));
        assertTrue(plain.getMessage().contains("--deep"), plain.getMessage());

        // --deep（等价 --depth 3）发现 group/liba、group/appb 与 deep/a/b（遇到仓库目录停止深入）
        Map<String, Object> init = json(runMain("workspace", "init", ws.toString(), "--deep"));
        assertEquals("created", init.get("action"), init.toString());
        assertEquals(3, ((List<?>) init.get("repos")).size(), init.toString());
        assertEquals(3, ((Number) init.get("depth")).intValue(), init.toString());
        String reposText = String.valueOf(init.get("repos"));
        assertTrue(reposText.contains("group/liba") && reposText.contains("group/appb") && reposText.contains("deep/a/b"), reposText);

        // --depth 2 只到第二层：不含 deep/a/b
        Map<String, Object> init2 = json(runMain("workspace", "init", ws.toString(), "--depth", "2", "--force"));
        assertEquals("updated", init2.get("action"), init2.toString());
        assertEquals(2, ((List<?>) init2.get("repos")).size(), init2.toString());
        assertFalse(String.valueOf(init2.get("repos")).contains("deep/a/b"), init2.toString());

        // 深度越界
        Exception badDepth = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "init", ws.toString(), "--depth", "9"));
        assertTrue(badDepth.getMessage().contains("--depth"), badDepth.getMessage());

        // add 校验：非 Java 目录被拒（--force 可跳过）、根目录被拒、与已有仓库路径重叠被拒
        Exception nonJava = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "add", "notes", ws.toString()));
        assertTrue(nonJava.getMessage().contains("不像 Java 仓库"), nonJava.getMessage());
        Exception dot = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "add", ".", ws.toString()));
        assertTrue(dot.getMessage().contains("根目录"), dot.getMessage());
        write(ws, "group/liba/sub/src/main/java/p/Sub.java", "package p;\npublic class Sub { }\n");
        Exception overlap = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "add", "group/liba/sub", ws.toString()));
        assertTrue(overlap.getMessage().contains("重叠"), overlap.getMessage());
        // 已在清单中的仓库仍返回 exists（不误报重叠）
        assertEquals("exists", json(runMain("workspace", "add", "group/liba", ws.toString())).get("action"));
        // v0.8.12：路径中段的 .. 也必须拒绝（此前只挡开头的 ..，group/../group/liba 会写入匹配不到范围的清单条目）
        Exception midDotDot = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "add", "group/../group/liba", ws.toString()));
        assertTrue(midDotDot.getMessage().contains(".."), midDotDot.getMessage());
        // --force 允许加入非 Java 目录
        Map<String, Object> forced = json(runMain("workspace", "add", "notes", ws.toString(), "--force"));
        assertEquals("added", forced.get("action"), forced.toString());
        assertTrue(String.valueOf(forced.get("repos")).contains("notes"), forced.toString());
    }

    /** v0.8.51：无构建标记且浅层 ≤2 层无 .java、但直接 src/ 下深层有 .java 的布局也应识别为仓库；分组目录不误判。 */
    @Test
    void isRepoDirRecognizesDeepSrcLayoutWithoutBuildMarkers() throws Exception {
        Path ws = tmp.resolve("ws-src-layout");
        // 简单 Java 项目：无 pom/gradle、无 src/main/java，.java 位于 src/com/example/Foo.java（距仓库 4 层）
        write(ws, "simple/src/com/example/Foo.java", "package com.example;\npublic class Foo { }\n");
        // 分组目录：仅包含子仓库（子仓库自身有 src/main/java），分组目录本身无源码
        write(ws, "group/appb/src/main/java/demo/App.java", "package demo;\npublic class App { }\n");
        // 非 Java 目录
        write(ws, "notes/readme.txt", "hello");

        assertTrue(Workspace.isRepoDir(ws.resolve("simple")), "src/com/example/Foo.java 应被识别为仓库");
        assertFalse(Workspace.isRepoDir(ws.resolve("group")), "仅含子仓库的分组目录不应被误判为仓库");
        assertTrue(Workspace.isRepoDir(ws.resolve("group").resolve("appb")), "标准 src/main/java 仓库仍识别");
        assertFalse(Workspace.isRepoDir(ws.resolve("notes")), "无 Java 源码目录不是仓库");

        // 端到端：workspace init 能发现 simple（浅层 ≤2 无 .java 且无标记时此前会漏掉），分组目录不写入清单
        Map<String, Object> init = json(runMain("workspace", "init", ws.toString()));
        String reposText = String.valueOf(init.get("repos"));
        assertTrue(reposText.contains("simple"), "init 应发现 simple 仓库: " + reposText);
        assertFalse(reposText.contains("group"), "分组目录不应写入清单: " + reposText);

        // status 的未列入仓库建议同样能发现新的深层 src 布局仓库
        write(ws, "simple2/src/com/example/Bar.java", "package com.example;\npublic class Bar { }\n");
        Map<String, Object> st = json(runMain("workspace", "status", ws.toString()));
        assertTrue(String.valueOf(st).contains("simple2"), "status.unlisted 应提示 simple2: " + st);
    }

    @Test
    void statusReportsUnlistedReposAndSuggestsAdd() throws Exception {
        Path ws = tmp.resolve("ws-unlisted");
        write(ws, "liba/src/main/java/com/acme/lib/Greeter.java",
                "package com.acme.lib;\npublic class Greeter {\n    public String greet(String n) { return \"hi \" + n; }\n}\n");
        assertEquals("created", json(runMain("workspace", "init", ws.toString())).get("action"));
        // init 之后新增的仓库不在清单中 → status 的 unlisted 提示
        write(ws, "appb/src/main/java/com/acme/app/Main.java",
                "package com.acme.app;\npublic class Main {\n    public static void main(String[] a) { }\n}\n");
        Map<String, Object> status = json(runMain("workspace", "status", ws.toString()));
        assertTrue(String.valueOf(status.get("unlisted")).contains("appb"), status.toString());
        assertTrue(String.valueOf(status.get("hint")).contains("unlisted"), status.toString());
        // v0.8.14：已被 exclude 的仓库不算 unlisted（此前 status 会建议把故意排除的仓库 add 回来）
        assertEquals("added", json(runMain("workspace", "exclude", "appb", ws.toString())).get("action"));
        assertFalse(json(runMain("workspace", "status", ws.toString())).containsKey("unlisted"),
                "被 exclude 的仓库不应出现在 unlisted");
        assertEquals("removed", json(runMain("workspace", "unexclude", "appb", ws.toString())).get("action"));
        assertTrue(String.valueOf(json(runMain("workspace", "status", ws.toString())).get("unlisted")).contains("appb"),
                "unexclude 后应重新出现在 unlisted");
        // add 之后 unlisted 消失
        assertEquals("added", json(runMain("workspace", "add", "appb", ws.toString())).get("action"));
        Map<String, Object> status2 = json(runMain("workspace", "status", ws.toString()));
        assertFalse(status2.containsKey("unlisted"), status2.toString());
    }

    @Test
    void manifestHelpersTolerateNullBase() {
        // 回归（v0.8.14）：withoutRepo 曾直接解引用 base，与 withRepo/withExclude/withoutExclude 不一致
        assertTrue(Workspace.withoutRepo(null, "appb").repos().isEmpty());
        assertTrue(Workspace.withoutRepo(null, "appb").excludes().isEmpty());
    }

    @Test
    void statusDeepFindsNestedUnlistedRepos() throws Exception {
        Path ws = tmp.resolve("ws-unlisted-deep");
        write(ws, "liba/src/main/java/com/acme/lib/Greeter.java",
                "package com.acme.lib;\npublic class Greeter {\n    public String greet(String n) { return \"hi \" + n; }\n}\n");
        assertEquals("created", json(runMain("workspace", "init", ws.toString())).get("action"));
        // v0.8.52：status 默认扫描深度由 2 提升到 3，3 层嵌套（group/sub/appb）默认即可发现
        write(ws, "group/sub/appb/src/main/java/com/acme/app/Main.java",
                "package com.acme.app;\npublic class Main {\n    public static void main(String[] a) { }\n}\n");
        Map<String, Object> status = json(runMain("workspace", "status", ws.toString()));
        assertTrue(String.valueOf(status.get("unlisted")).contains("appb"), "默认 3 层应发现 3 层仓库: " + status);
        // 4 层嵌套（deep/a/b/appb2）仍超出默认 3 层，需 --depth 4/5 或 --deep（=3）配合 --depth
        write(ws, "deep/a/b/appb2/src/main/java/com/acme/deep/D.java",
                "package com.acme.deep;\npublic class D { }\n");
        Map<String, Object> status3 = json(runMain("workspace", "status", ws.toString()));
        assertFalse(String.valueOf(status3.get("unlisted")).contains("appb2"), "默认 3 层不应发现 4 层仓库: " + status3);
        Map<String, Object> deep = json(runMain("workspace", "status", ws.toString(), "--depth", "4"));
        assertTrue(String.valueOf(deep.get("unlisted")).contains("appb2"), "status --depth 4 应发现 4 层仓库: " + deep);
        Exception bad = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "status", ws.toString(), "--depth", "9"));
        assertTrue(bad.getMessage().contains("--depth"), bad.getMessage());
    }

    @Test
    void wildcardExclusionMatchesRootLevelFiles() {
        // 回归（v0.8.17）：Java glob 的 **/X 要求 ** 后必须有 /，根目录下的 X 匹配不到
        assertTrue(Workspace.isExcluded("Util.java", List.of("**/Util.java")));
        assertTrue(Workspace.isExcluded("demo/Util.java", List.of("**/Util.java")));
        assertTrue(Workspace.isExcluded("Util.java", List.of("**/*.java")));
        assertFalse(Workspace.isExcluded("Util.java", List.of("**/Other.java")));
    }

    @Test
    void reinitNestedWorkspaceWithoutForceReportsExists() throws Exception {
        // 回归（v0.8.19）：嵌套仓库清单重复 init 时先按默认深度扫描，会报「未发现 Java 子仓库」而非 exists
        Path ws = tmp.resolve("ws-nested-reinit");
        write(ws, "group/app/src/main/java/com/acme/app/Main.java",
                "package com.acme.app;\npublic class Main { public static void main(String[] a) { } }\n");
        Map<String, Object> created = json(runMain("workspace", "init", ws.toString(), "--deep"));
        assertEquals("created", created.get("action"), created.toString());
        assertEquals(1, ((List<?>) created.get("repos")).size(), created.toString());
        Map<String, Object> exists = json(runMain("workspace", "init", ws.toString()));
        assertEquals("exists", exists.get("action"), exists.toString());
        assertEquals(1, ((List<?>) exists.get("repos")).size(), exists.toString());
        assertTrue(String.valueOf(exists.get("hint")).contains("--force"), exists.toString());
        Map<String, Object> updated = json(runMain("workspace", "init", ws.toString(), "--deep", "--force"));
        assertEquals("updated", updated.get("action"), updated.toString());
    }

    @Test
    void globQuestionMarkBraceAndBracketPatternsAreHonored() {
        // 回归（v0.8.32）：matchPattern 此前只按 '*' 识别 glob，? / [...] / {...} 模式被一律追加 "/**" 而永不命中；
        // 同时 **/dir 此前匹配不到目录路径本身，导致 workspace status.unlisted 仍把排除目录列出来
        assertTrue(Workspace.isExcluded("src/TestA.java", List.of("src/Test?.java")));
        assertFalse(Workspace.isExcluded("src/TestAB.java", List.of("src/Test?.java")));
        assertTrue(Workspace.isExcluded("src/A.java", List.of("src/[AB].java")));
        assertTrue(Workspace.isExcluded("src/B.java", List.of("src/[AB].java")));
        assertFalse(Workspace.isExcluded("src/C.java", List.of("src/[AB].java")));
        assertTrue(Workspace.isExcluded("src/Foo.java", List.of("src/{Foo,Bar}.java")));
        assertTrue(Workspace.isExcluded("appb/legacy", List.of("**/legacy")));
        assertTrue(Workspace.isExcluded("appb/legacy/Util.java", List.of("**/legacy")));
        assertFalse(Workspace.isExcluded("appb/other/Util.java", List.of("**/legacy")));
    }

    @Test
    void explicitDepthOverridesDeepFlag() {
        // 回归（v0.8.18）：--deep 此前无条件覆盖显式 --depth N（如 --depth 5 --deep 被静默降为 3）
        assertEquals(5, Main.workspaceDepth(
                com.codegraph.cli.Args.parse(new String[]{"workspace", "init", "--depth", "5", "--deep"}, 1), 1));
        assertEquals(3, Main.workspaceDepth(
                com.codegraph.cli.Args.parse(new String[]{"workspace", "init", "--deep"}, 1), 1));
        assertEquals(1, Main.workspaceDepth(
                com.codegraph.cli.Args.parse(new String[]{"workspace", "init"}, 1), 1));
        assertEquals(1, Main.workspaceDepth(
                com.codegraph.cli.Args.parse(new String[]{"workspace", "status", "--deep", "--depth", "1"}, 1), 2));
        assertEquals(3, Main.workspaceDepth(
                com.codegraph.cli.Args.parse(new String[]{"workspace", "status", "--deep"}, 1), 2));
        Exception bad = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> Main.workspaceDepth(
                        com.codegraph.cli.Args.parse(new String[]{"workspace", "init", "--depth", "9", "--deep"}, 1), 1));
        assertTrue(bad.getMessage().contains("--depth"), bad.getMessage());
    }

    @Test
    void gbkAndBomWorkspaceManifestAreStillRead() throws Exception {
        // 回归（v0.8.35）：Workspace.read 固定按 UTF-8 读取且不剥 BOM，手工编辑的 GBK/BOM 清单解析失败被静默当成「无清单」
        // 导致仓库范围与 exclude 全部失效（索引整个父目录 / 排除规则不生效）
        String json = "{\"version\":1,\"repos\":[{\"name\":\"中文库\",\"path\":\"liba\"}],\"exclude\":[\"**/legacy\"]}\n";
        Path gbkWs = tmp.resolve("ws-gbk-manifest");
        Files.createDirectories(gbkWs.resolve(".codegraph"));
        Files.write(gbkWs.resolve(".codegraph").resolve("workspace.json"),
                json.getBytes(java.nio.charset.Charset.forName("GBK")));
        Workspace.Manifest gbk = Workspace.read(gbkWs).orElseThrow(() -> new AssertionError("GBK 清单应被读取"));
        assertEquals(1, gbk.repos().size(), gbk.toString());
        assertEquals("中文库", gbk.repos().get(0).name(), gbk.toString());
        assertEquals("liba", gbk.repos().get(0).path(), gbk.toString());
        assertEquals(List.of("**/legacy"), gbk.excludes(), gbk.toString());

        Path bomWs = tmp.resolve("ws-bom-manifest");
        Files.createDirectories(bomWs.resolve(".codegraph"));
        byte[] utf8 = json.getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[utf8.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(utf8, 0, withBom, 3, utf8.length);
        Files.write(bomWs.resolve(".codegraph").resolve("workspace.json"), withBom);
        Workspace.Manifest bom = Workspace.read(bomWs).orElseThrow(() -> new AssertionError("带 BOM 的清单应被读取"));
        assertEquals("中文库", bom.repos().get(0).name(), bom.toString());
    }

    /** v0.8.41：Windows 等大小写不敏感文件系统上，仅大小写不同的仓库路径视为同一仓库（add 判重/remove 匹配均忽略大小写）。 */
    @Test
    void caseInsensitiveWorkspacePathsOnWindowsFs() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Workspace.isCaseInsensitiveFs(),
                "仅对大小写不敏感文件系统生效");
        Path ws = tmp.resolve("ws-case-insensitive");
        write(ws, "Shop/src/main/java/com/acme/Greeter.java",
                "package com.acme;\npublic class Greeter { }\n");
        assertEquals("added", json(runMain("workspace", "add", "Shop", ws.toString())).get("action"));
        // 仅大小写不同 → 判重为已存在，不再写入第二个条目（此前 Shop/shop 会被当成两个仓库重复索引）
        assertEquals("exists", json(runMain("workspace", "add", "shop", ws.toString())).get("action"));
        assertEquals(1, Workspace.read(ws).orElseThrow().repos().size());
        // remove 用小写路径/名字也能匹配删除
        assertEquals("removed", json(runMain("workspace", "remove", "shop", ws.toString())).get("action"));
        assertEquals(0, Workspace.read(ws).orElseThrow().repos().size());
        assertTrue(Workspace.sameRelPath("shop", "Shop"));
        assertTrue(Workspace.sameRepoName("shop", "Shop"));
        assertTrue(Workspace.overlapsRel("Group/liba", "group/liba"));
        assertTrue(Workspace.overlapsRel("group", "Group/liba"));
        // 不同路径仍不判等
        assertFalse(Workspace.sameRelPath("shop", "store"));
        assertFalse(Workspace.overlapsRel("group/liba", "group2/liba"));
    }

    /** v0.8.41：等价/重叠判定在所有文件系统上对精确字符串语义一致（Linux/WSL 保持原语义不变）。 */
    @Test
    void relPathEquivalenceAndOverlapExactSemantics() throws Exception {
        assertTrue(Workspace.sameRelPath("group/liba", "group/liba"));
        assertTrue(Workspace.sameRelPath("./group/liba", "group/liba"));
        assertTrue(Workspace.overlapsRel("group", "group/liba"));
        assertTrue(Workspace.overlapsRel("group/liba", "group"));
        assertFalse(Workspace.sameRelPath("", "group"));
        assertFalse(Workspace.overlapsRel("", "group"));
        assertFalse(Workspace.overlapsRel("group", "groupX/liba"));
        assertFalse(Workspace.overlapsRel("groupX/liba", "group"));
        Workspace.Manifest base = new Workspace.Manifest(List.of(new Workspace.Repo("Shop", "Shop")), List.of());
        Workspace.Manifest removed = Workspace.withoutRepo(base, "Shop");
        assertEquals(0, removed.repos().size(), removed.toString());
    }

    @Test
    void corruptManifestIsReportedAndNotOverwritten() throws Exception {
        // 回归（v0.8.37）：清单存在但无法解析时 workspace add 曾静默用空清单覆盖（原有仓库与 exclude 全部丢失）；
        // list/remove/exclude/init 报「未找到清单」，status 也伪装成未配置
        Path ws = tmp.resolve("ws-corrupt-manifest");
        write(ws, "a/src/main/java/x/A.java", "package x;\npublic class A { }\n");
        write(ws, "b/src/main/java/y/B.java", "package y;\npublic class B { }\n");
        Path mf = ws.resolve(".codegraph").resolve("workspace.json");
        Files.createDirectories(mf.getParent());
        String corrupt = "{\"version\":1,\"repos\":[{\"name\":\"a\",\"path\":\"a\"}],\"exclude\":[\"**/legacy\"],}";
        Files.writeString(mf, corrupt, StandardCharsets.UTF_8);

        for (String[] cmd : new String[][]{
                {"workspace", "add", "b", ws.toString()},
                {"workspace", "list", ws.toString()},
                {"workspace", "remove", "a", ws.toString()},
                {"workspace", "exclude", "**/x", ws.toString()},
        }) {
            Exception ex = assertThrows(IllegalArgumentException.class, () -> runMain(cmd));
            assertTrue(ex.getMessage().contains("格式非法"), String.join(" ", cmd) + " -> " + ex.getMessage());
        }
        assertEquals(corrupt, Files.readString(mf, StandardCharsets.UTF_8), "解析失败时不得改写清单");

        Exception initEx = assertThrows(IllegalArgumentException.class, () -> runMain("workspace", "init", ws.toString()));
        assertTrue(initEx.getMessage().contains("格式非法"), initEx.getMessage());
        assertTrue(initEx.getMessage().contains("--force"), initEx.getMessage());

        Map<String, Object> status = json(runMain("workspace", "status", ws.toString()));
        assertTrue(String.valueOf(status.get("manifestError")).contains("格式非法"), status.toString());
        assertFalse(String.valueOf(status.get("hint")).contains("未找到"), status.toString());

        // --force 显式覆盖：重建清单后恢复正常，并恢复损坏清单中可解析的 exclude（v0.8.52）
        Map<String, Object> forced = json(runMain("workspace", "init", ws.toString(), "--force"));
        assertEquals("updated", forced.get("action"), forced.toString());
        assertEquals(2, ((List<?>) forced.get("repos")).size(), forced.toString());
        assertTrue(((List<?>) forced.get("excludes")).contains("**/legacy"), "覆盖损坏清单应保留可恢复的旧 exclude: " + forced);
        assertEquals(Boolean.TRUE, forced.get("excludesRecovered"), forced.toString());
        assertTrue(Workspace.read(ws).isPresent(), "覆盖后清单应可解析");
    }

    @Test
    void corruptManifestThrowsAndBlocksIndexWithExplicitSyncFailure() throws Exception {
        // v0.8.52：Workspace.read 对坏清单不再返回 empty（此前索引静默按全目录、sync 静默 up-to-date）
        Path ws = tmp.resolve("ws-corrupt-index");
        write(ws, "a/src/main/java/x/A.java", "package x;\npublic class A { }\n");
        Path mf = ws.resolve(".codegraph").resolve("workspace.json");
        Files.createDirectories(mf.getParent());
        String corrupt = "{\"version\":1,\"repos\":[{\"name\":\"a\",\"path\":\"a\"}],\"exclude\":[\"**/legacy\",\"bad[p\"],}";
        Files.writeString(mf, corrupt, StandardCharsets.UTF_8);
        Path db = tmp.resolve("corrupt-ws.db");

        IllegalArgumentException readErr = assertThrows(IllegalArgumentException.class, () -> Workspace.read(ws));
        assertTrue(readErr.getMessage().contains("格式非法"), readErr.getMessage());
        // 索引不再静默忽略坏清单（此前用全目录索引）
        assertThrows(IllegalArgumentException.class,
                () -> Main.run(new String[]{"index", ws.toString(), "--db", db.toString(), "--resolver", "fast"}));

        // 先修复清单建立图谱，再破坏清单：sync 应显式 sync-failed，status 暴露 workspaceError，兼容 exclude 恢复跳过非法模式
        assertEquals("updated", json(runMain("workspace", "init", ws.toString(), "--force")).get("action"));
        assertTrue(Workspace.read(ws).orElseThrow().excludes().contains("**/legacy"));
        assertFalse(Workspace.read(ws).orElseThrow().excludes().contains("bad[p"), "非法 glob 不恢复");
        runMain("index", ws.toString(), "--db", db.toString(), "--resolver", "fast");
        Files.writeString(mf, corrupt, StandardCharsets.UTF_8);
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            FreshnessManager fm = new FreshnessManager(store, db);
            Map<String, Object> res = fm.catchUp(true);
            assertTrue(String.valueOf(res.get("reason")).startsWith("sync-failed"), res.toString());
            assertTrue(String.valueOf(res.get("reason")).contains("格式非法"), res.toString());
            assertTrue(fm.isStale(), "坏清单应视为 stale");
            Map<String, Object> st = fm.status();
            assertEquals(Boolean.TRUE, st.get("stale"), st.toString());
            assertTrue(String.valueOf(st.get("workspaceError")).contains("格式非法"), st.toString());
        }
    }

    @Test
    void excludeRejectsInvalidGlobsAndAbsolutePatterns() throws Exception {
        // 回归（v0.8.37）：非法 glob（如 "[abc"）曾被静默写入清单且永远匹配不到任何文件；绝对路径未被拦截
        Path ws = tmp.resolve("ws-bad-globs");
        write(ws, "liba/src/main/java/x/A.java", "package x;\npublic class A { }\n");
        assertEquals("created", json(runMain("workspace", "init", ws.toString())).get("action"));
        for (String bad : List.of("[abc", "{a,b", "../outside/**", "/abs/legacy")) {
            Exception ex = assertThrows(IllegalArgumentException.class, () -> runMain("workspace", "exclude", bad, ws.toString()));
            String msg = ex.getMessage();
            assertTrue(msg.contains("glob") || msg.contains("..") || msg.contains("绝对路径"), bad + " -> " + msg);
        }
        Object excludes = json(runMain("workspace", "list", ws.toString())).get("excludes");
        assertTrue(excludes instanceof List<?> l && l.isEmpty(), "非法模式不应写入清单: " + excludes);
        // 合法 glob 仍可写入
        assertEquals("added", json(runMain("workspace", "exclude", "liba/**", ws.toString())).get("action"));

        Exception absAdd = assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "add", "/abs/liba", ws.toString()));
        assertTrue(absAdd.getMessage().contains("相对 workspace 根"), absAdd.getMessage());
        Exception absAddWin = assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "add", "C:/abs/liba", ws.toString()));
        assertTrue(absAddWin.getMessage().contains("相对 workspace 根"), absAddWin.getMessage());
    }

    @Test
    void addDeduplicatesLeafNamesAndRemoveRejectsAmbiguity() throws Exception {
        // 回归（v0.8.37）：group/liba 与 other/liba 经 workspace add 都命名为 liba，remove liba 一次删掉两个仓库
        Path ws = tmp.resolve("ws-dup-names");
        write(ws, "group/liba/src/main/java/com/acme/lib/Greeter.java",
                "package com.acme.lib;\npublic class Greeter { }\n");
        write(ws, "other/liba/src/main/java/com/acme/lib/Other.java",
                "package com.acme.lib;\npublic class Other { }\n");
        assertEquals("added", json(runMain("workspace", "add", "group/liba", ws.toString())).get("action"));
        assertEquals("added", json(runMain("workspace", "add", "other/liba", ws.toString())).get("action"));
        Workspace.Manifest m = Workspace.read(ws).orElseThrow();
        assertEquals(List.of("liba", "other/liba"), m.repos().stream().map(Workspace.Repo::name).toList(), m.toString());

        assertEquals("removed", json(runMain("workspace", "remove", "other/liba", ws.toString())).get("action"));
        Workspace.Manifest after = Workspace.read(ws).orElseThrow();
        assertEquals(List.of("group/liba"), after.repos().stream().map(Workspace.Repo::path).toList(), after.toString());

        // 旧清单里已有同名仓库时，按 name 删除会匹配多个 → 要求改用路径
        Workspace.write(ws, List.of(new Workspace.Repo("liba", "group/liba"), new Workspace.Repo("liba", "other/liba")), List.of());
        Exception ex = assertThrows(IllegalArgumentException.class,
                () -> runMain("workspace", "remove", "liba", ws.toString()));
        assertTrue(ex.getMessage().contains("多个") && ex.getMessage().contains("路径"), ex.getMessage());
        assertEquals("removed", json(runMain("workspace", "remove", "other/liba", ws.toString())).get("action"));
        assertEquals(1, Workspace.read(ws).orElseThrow().repos().size());

        // v0.8.52：显式 --all 才允许按 name 一次删除多个同名条目
        Workspace.write(ws, List.of(new Workspace.Repo("liba", "group/liba"), new Workspace.Repo("liba", "other/liba")), List.of());
        Map<String, Object> all = json(runMain("workspace", "remove", "liba", ws.toString(), "--all"));
        assertEquals("removed", all.get("action"), all.toString());
        assertEquals(2, ((Number) all.get("removedCount")).intValue(), all.toString());
        assertEquals(0, Workspace.read(ws).orElseThrow().repos().size());
    }

    /** v0.8.53：大小写不敏感文件系统上 exclude/unexclude 判等忽略大小写，避免重复规则或移除失败。 */
    @Test
    void excludePatternsMatchCaseInsensitivelyOnWindows() throws Exception {
        if (!Workspace.isCaseInsensitiveFs()) {
            return;
        }
        Path ws = tmp.resolve("ws-exclude-case");
        write(ws, "app/src/main/java/demo/A.java", "package demo;\npublic class A { }\n");
        assertEquals("created", json(runMain("workspace", "init", ws.toString())).get("action"));
        Map<String, Object> added = json(runMain("workspace", "exclude", "**/TARGET/**", ws.toString()));
        assertEquals(List.of("**/TARGET/**"), added.get("excludes"), added.toString());
        Map<String, Object> dup = json(runMain("workspace", "exclude", "**/target/**", ws.toString()));
        assertEquals(List.of("**/target/**"), dup.get("excludes"),
                "大小写不同但同义的模式应去重并以最新写法为准: " + dup);
        Map<String, Object> removed = json(runMain("workspace", "unexclude", "**/target/**", ws.toString()));
        assertTrue(((List<?>) removed.get("excludes")).isEmpty(), "大小写不同的同名模式应能移除: " + removed);
    }
}
