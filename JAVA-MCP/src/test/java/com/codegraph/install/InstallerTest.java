package com.codegraph.install;

import com.codegraph.util.MiniJson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** P0-6 安装套件测试：幂等合并、冲突不覆盖、dry-run、卸载、规则围栏写入/移除。 */
class InstallerTest {

    // v0.8.38：install 显式 --jar/--java（含路径分隔符）要求文件真实存在，夹具改为临时目录内真实文件
    private String fakeJava;
    private String fakeJar;

    @TempDir
    Path tmp;

    private Path repo;
    private Path configFile;

    @BeforeEach
    void setUp() throws Exception {
        repo = tmp.resolve("repo");
        Files.createDirectories(repo);
        configFile = repo.resolve(".mcp.json");
        Path jar = tmp.resolve("codegraph-mcp.jar");
        Files.writeString(jar, "jar-bytes", StandardCharsets.UTF_8);
        Path javaExe = tmp.resolve("jdk").resolve("bin").resolve("java.exe");
        Files.createDirectories(javaExe.getParent());
        Files.writeString(javaExe, "exe-bytes", StandardCharsets.UTF_8);
        // 断言与配置文件内容比较：Installer 输出统一用 / 分隔
        fakeJava = javaExe.toString().replace('\\', '/');
        fakeJar = jar.toString().replace('\\', '/');
    }

    private Installer.Options options() {
        Installer.Options o = new Installer.Options();
        o.repo = repo;
        o.javaExe = fakeJava;
        o.jar = fakeJar;
        return o;
    }

    @Test
    void installCreatesProjectConfigAndIsIdempotent() throws Exception {
        Map<String, Object> first = new Installer().install(options());
        assertEquals("created", first.get("action"), first.toString());
        assertEquals(Boolean.TRUE, first.get("written"));
        assertEquals(Boolean.TRUE, first.get("ok"));
        assertEquals(Boolean.FALSE, first.get("dbExists"));
        assertTrue(String.valueOf(first.get("configFile")).endsWith("/.mcp.json"), String.valueOf(first.get("configFile")));
        assertTrue(Files.isRegularFile(configFile), "应写入仓库内 .mcp.json");
        assertTrue(String.valueOf(first.get("hint")).contains("codegraph index"), String.valueOf(first.get("hint")));

        Map<String, Object> root = map(MiniJson.parse(Files.readString(configFile, StandardCharsets.UTF_8)));
        Map<String, Object> entry = map(map(root.get("mcpServers")).get("codegraph"));
        assertEquals(fakeJava, entry.get("command"));
        String dbDisplay = repo.resolve(".codegraph").resolve("graph.db").toString().replace('\\', '/');
        assertEquals(List.of("-jar", fakeJar, "mcp", "--db", dbDisplay), entry.get("args"));
        assertNull(root.get("_comment"), "不应凭空添加额外字段");

        String before = Files.readString(configFile, StandardCharsets.UTF_8);
        Map<String, Object> second = new Installer().install(options());
        assertEquals("unchanged", second.get("action"), second.toString());
        assertEquals(Boolean.FALSE, second.get("written"));
        assertEquals(before, Files.readString(configFile, StandardCharsets.UTF_8), "幂等：文件内容不变");
    }

    @Test
    void mergesExistingConfigAndKeepsOtherServers() throws Exception {
        Files.writeString(configFile, """
                {
                  "_comment": "keep me",
                  "mcpServers": {
                    "other": {
                      "command": "node",
                      "args": ["server.js"]
                    }
                  }
                }
                """, StandardCharsets.UTF_8);
        Map<String, Object> res = new Installer().install(options());
        assertEquals("created", res.get("action"), res.toString());
        assertEquals(Boolean.TRUE, res.get("written"));

        Map<String, Object> root = map(MiniJson.parse(Files.readString(configFile, StandardCharsets.UTF_8)));
        assertEquals("keep me", root.get("_comment"));
        Map<String, Object> servers = map(root.get("mcpServers"));
        assertTrue(servers.containsKey("other"), "其它 server 必须保留");
        assertEquals("node", map(servers.get("other")).get("command"));
        assertTrue(servers.containsKey("codegraph"));
    }

    @Test
    void conflictIsNotOverwrittenUnlessForced() throws Exception {
        String original = """
                {
                  "mcpServers": {
                    "codegraph": {
                      "command": "java",
                      "args": ["-jar", "old.jar", "mcp"]
                    }
                  }
                }
                """;
        Files.writeString(configFile, original, StandardCharsets.UTF_8);

        Map<String, Object> res = new Installer().install(options());
        assertEquals("conflict", res.get("action"), res.toString());
        assertEquals(Boolean.TRUE, res.get("conflict"));
        assertEquals(Boolean.FALSE, res.get("written"));
        assertEquals(Boolean.FALSE, res.get("ok"));
        assertTrue(String.valueOf(res.get("hint")).contains("--force"));
        assertEquals(original, Files.readString(configFile, StandardCharsets.UTF_8), "冲突时不得改动文件");

        Installer.Options forced = options();
        forced.force = true;
        Map<String, Object> res2 = new Installer().install(forced);
        assertEquals("updated", res2.get("action"), res2.toString());
        assertEquals(Boolean.TRUE, res2.get("written"));
        Map<String, Object> root = map(MiniJson.parse(Files.readString(configFile, StandardCharsets.UTF_8)));
        assertEquals(fakeJava, map(map(root.get("mcpServers")).get("codegraph")).get("command"));
    }

    @Test
    void uninstallRemovesOnlyCodegraphAndDeletesFileWhenEmpty() throws Exception {
        Files.writeString(configFile, "{\"mcpServers\":{\"other\":{\"command\":\"node\"}}}", StandardCharsets.UTF_8);
        new Installer().install(options());

        Installer.Options un = options();
        un.uninstall = true;
        Map<String, Object> res = new Installer().install(un);
        assertEquals("removed", res.get("action"), res.toString());
        assertEquals(Boolean.FALSE, res.get("fileDeleted"));
        Map<String, Object> root = map(MiniJson.parse(Files.readString(configFile, StandardCharsets.UTF_8)));
        Map<String, Object> servers = map(root.get("mcpServers"));
        assertFalse(servers.containsKey("codegraph"));
        assertTrue(servers.containsKey("other"));
        assertEquals("node", map(servers.get("other")).get("command"));

        // 再次卸载：not-found，文件不动
        Map<String, Object> res2 = new Installer().install(un);
        assertEquals("not-found", res2.get("action"), res2.toString());
        assertEquals(Boolean.FALSE, res2.get("written"));

        // 独占的 .mcp.json：卸载后整个文件删除
        Path repo2 = tmp.resolve("repo2");
        Files.createDirectories(repo2);
        Installer.Options o2 = options();
        o2.repo = repo2;
        new Installer().install(o2);
        assertTrue(Files.isRegularFile(repo2.resolve(".mcp.json")));
        Installer.Options un2 = options();
        un2.repo = repo2;
        un2.uninstall = true;
        Map<String, Object> res3 = new Installer().install(un2);
        assertEquals("removed", res3.get("action"), res3.toString());
        assertEquals(Boolean.TRUE, res3.get("fileDeleted"));
        assertFalse(Files.exists(repo2.resolve(".mcp.json")));
    }

    @Test
    void rejectsInvalidExistingConfigInsteadOfOverwriting() throws Exception {
        Files.writeString(configFile, "{ not valid json", StandardCharsets.UTF_8);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> new Installer().install(options()));
        assertTrue(ex.getMessage().contains("JSON"), ex.getMessage());
        assertEquals("{ not valid json", Files.readString(configFile, StandardCharsets.UTF_8));

        Files.writeString(configFile, "[1,2,3]", StandardCharsets.UTF_8);
        IllegalArgumentException ex2 = assertThrows(IllegalArgumentException.class, () -> new Installer().install(options()));
        assertTrue(ex2.getMessage().contains("不是 JSON 对象"), ex2.getMessage());

        Files.writeString(configFile, "{\"mcpServers\": []}", StandardCharsets.UTF_8);
        IllegalArgumentException ex3 = assertThrows(IllegalArgumentException.class, () -> new Installer().install(options()));
        assertTrue(ex3.getMessage().contains("不是 JSON 对象"), ex3.getMessage());
    }

    @Test
    void writeRulesCreatesFenceIsIdempotentAndUninstallRemovesIt() throws Exception {
        Installer.Options o = options();
        o.writeRules = true;
        Map<String, Object> res = new Installer().install(o);
        Map<String, Object> rules = map(res.get("rules"));
        assertTrue(String.valueOf(rules.get("target")).endsWith("/AGENTS.md"), rules.toString());
        assertEquals("created", rules.get("action"), rules.toString());
        assertEquals(Boolean.TRUE, rules.get("written"));

        Path agents = repo.resolve("AGENTS.md");
        String text = Files.readString(agents, StandardCharsets.UTF_8);
        assertTrue(text.startsWith(Installer.START_MARK), "围栏段应在文件开头");
        assertTrue(text.strip().endsWith(Installer.END_MARK), "围栏段应正确闭合");
        assertTrue(text.contains("explore"), "应包含使用约定");
        int endIdx = text.indexOf(Installer.END_MARK);
        assertTrue(text.indexOf(Installer.START_MARK, endIdx) < 0, "只有一个围栏段");

        Map<String, Object> res2 = new Installer().install(o);
        assertEquals("unchanged", map(res2.get("rules")).get("action"), res2.toString());
        assertEquals("unchanged", res2.get("action"));

        Installer.Options un = options();
        un.uninstall = true;
        Map<String, Object> res3 = new Installer().install(un);
        List<Map<String, Object>> removed = list(res3.get("rules"));
        assertEquals(1, removed.size(), res3.toString());
        assertEquals("removed-file", removed.get(0).get("action"));
        assertFalse(Files.exists(agents), "围栏段是唯一内容时删除文件");
    }

    @Test
    void writeRulesAppendsToExistingClaudeMdAndReplacesBlockInPlace() throws Exception {
        Path claude = repo.resolve("CLAUDE.md");
        Files.writeString(claude, "# 项目约定\n\n- 用中文注释\n", StandardCharsets.UTF_8);

        Installer.Options o = options();
        o.writeRules = true;
        Map<String, Object> res = new Installer().install(o);
        assertTrue(String.valueOf(map(res.get("rules")).get("target")).endsWith("/CLAUDE.md"), res.toString());
        assertEquals("written", map(res.get("rules")).get("action"));
        String text = Files.readString(claude, StandardCharsets.UTF_8);
        assertTrue(text.startsWith("# 项目约定\n\n- 用中文注释\n"), "原有内容必须保留");
        assertTrue(text.contains(Installer.START_MARK) && text.contains(Installer.END_MARK));

        // 手动改动围栏内文本，再安装应原位替换
        String mangled = text.replace("explore", "OLD_MARKER");
        assertFalse(mangled.equals(text));
        Files.writeString(claude, mangled, StandardCharsets.UTF_8);
        Map<String, Object> res2 = new Installer().install(o);
        assertEquals("written", map(res2.get("rules")).get("action"));
        String text2 = Files.readString(claude, StandardCharsets.UTF_8);
        assertFalse(text2.contains("OLD_MARKER"), "围栏段应被整体替换");
        assertTrue(text2.startsWith("# 项目约定"), "围栏外内容不受影响");
        assertEquals(1, text2.split(java.util.regex.Pattern.quote(Installer.START_MARK), -1).length - 1, "不能重复追加");

        // 卸载后恢复原有内容
        Installer.Options un = options();
        un.uninstall = true;
        Map<String, Object> res3 = new Installer().install(un);
        List<Map<String, Object>> removed = list(res3.get("rules"));
        assertEquals(1, removed.size(), res3.toString());
        assertEquals("removed", removed.get(0).get("action"));
        String restored = Files.readString(claude, StandardCharsets.UTF_8);
        assertFalse(restored.contains(Installer.START_MARK));
        assertTrue(restored.startsWith("# 项目约定\n\n- 用中文注释"), restored);

        // 围栏标记不成对时报错，不破坏文件
        Files.writeString(claude, "# x\n" + Installer.START_MARK + "\nonly start\n", StandardCharsets.UTF_8);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> new Installer().install(o));
        assertTrue(ex.getMessage().contains("不成对"), ex.getMessage());
    }

    @Test
    void dryRunDoesNotWriteConfigOrRules() {
        Installer.Options o = options();
        o.writeRules = true;
        o.dryRun = true;
        Map<String, Object> res = new Installer().install(o);
        assertEquals(Boolean.TRUE, res.get("dryRun"));
        assertEquals("created", res.get("action"));
        assertEquals(Boolean.FALSE, res.get("written"));
        assertEquals("created", map(res.get("rules")).get("action"));
        assertEquals(Boolean.FALSE, map(res.get("rules")).get("written"));
        assertFalse(Files.exists(configFile));
        assertFalse(Files.exists(repo.resolve("AGENTS.md")));
    }

    @Test
    void cursorAndVscodeClientsUseTheirOwnPathAndKey() throws Exception {
        Installer.Options cursor = options();
        cursor.client = Installer.Client.CURSOR;
        Map<String, Object> res = new Installer().install(cursor);
        assertEquals(Boolean.TRUE, res.get("ok"), res.toString());
        Path c = repo.resolve(".cursor").resolve("mcp.json");
        assertTrue(Files.isRegularFile(c), "cursor 配置应写到仓库内 .cursor/mcp.json");
        Map<String, Object> cr = map(MiniJson.parse(Files.readString(c, StandardCharsets.UTF_8)));
        assertTrue(map(cr.get("mcpServers")).containsKey("codegraph"));

        Installer.Options vscode = options();
        vscode.client = Installer.Client.VSCODE;
        Map<String, Object> res2 = new Installer().install(vscode);
        assertEquals(Boolean.TRUE, res2.get("ok"), res2.toString());
        Path v = repo.resolve(".vscode").resolve("mcp.json");
        Map<String, Object> vr = map(MiniJson.parse(Files.readString(v, StandardCharsets.UTF_8)));
        Map<String, Object> entry = map(map(vr.get("servers")).get("codegraph"));
        assertEquals("stdio", entry.get("type"));
        assertEquals(fakeJava, entry.get("command"));
        assertFalse(vr.containsKey("mcpServers"), "vscode 用 servers 容器");

        // 非仓库内规则文件路径被拒绝
        Installer.Options escape = options();
        escape.writeRules = true;
        escape.rulesFile = "../outside.md";
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> new Installer().install(escape));
        assertTrue(ex.getMessage().contains("仓库目录内"), ex.getMessage());
        assertFalse(Files.exists(tmp.resolve("outside.md")));

        // 未知 client
        assertThrows(IllegalArgumentException.class, () -> Installer.Client.parse("claude-desktop"));
    }

    /** v0.8.38：显式 --jar 指向不存在的文件 / 非 .jar 文件时报错，不再静默写入坏配置。 */
    @Test
    void installRejectsMissingOrNonJarExplicitJarPath() throws Exception {
        Installer.Options o = options();
        o.jar = tmp.resolve("missing.jar").toString();
        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class, () -> new Installer().install(o));
        assertTrue(missing.getMessage().contains("--jar") && missing.getMessage().contains("不存在"), missing.getMessage());

        Path notJar = tmp.resolve("not-a-jar.txt");
        Files.writeString(notJar, "text", StandardCharsets.UTF_8);
        o.jar = notJar.toString();
        IllegalArgumentException badSuffix = assertThrows(IllegalArgumentException.class, () -> new Installer().install(o));
        assertTrue(badSuffix.getMessage().contains(".jar"), badSuffix.getMessage());

        Path dir = tmp.resolve("jar-dir");
        Files.createDirectories(dir);
        o.jar = dir.toString();
        assertThrows(IllegalArgumentException.class, () -> new Installer().install(o));

        assertFalse(Files.exists(configFile), "报错时不应写入任何配置");
    }

    /** v0.8.38：显式 --java 为路径写法但文件不存在时报错；v0.8.49：裸命令名按 PATH 查找，找不到时报错。 */
    @Test
    void installRejectsPathLikeMissingJavaButAllowsBareCommand() throws Exception {
        Installer.Options o = options();
        o.javaExe = tmp.resolve("jdk").resolve("bin").resolve("missing-java.exe").toString();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> new Installer().install(o));
        assertTrue(e.getMessage().contains("--java") && e.getMessage().contains("不存在"), e.getMessage());
        assertFalse(Files.exists(configFile), "报错时不应写入任何配置");

        // v0.8.49：裸命令名不在 PATH 中 fail fast，不再把必然启动失败的 command 写进配置
        o.javaExe = "codegraph-no-such-cmd-xyz";
        IllegalArgumentException badBare = assertThrows(IllegalArgumentException.class, () -> new Installer().install(o));
        assertTrue(badBare.getMessage().contains("--java") && badBare.getMessage().contains("PATH"), badBare.getMessage());
        assertFalse(Files.exists(configFile), "报错时不应写入任何配置");

        // 裸命令名在 PATH 中：照常写入裸命令（保持可移植；用各平台必然存在的命令验证）
        String onPath = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win") ? "cmd" : "sh";
        o.javaExe = onPath;
        Map<String, Object> res = new Installer().install(o);
        assertEquals(Boolean.TRUE, res.get("ok"), res.toString());
        assertTrue(Files.isRegularFile(configFile));
        Map<String, Object> root = map(MiniJson.parse(Files.readString(configFile, StandardCharsets.UTF_8)));
        assertEquals(onPath, map(map(root.get("mcpServers")).get("codegraph")).get("command"));
    }

    /** v0.8.49：省略 --jar 自动推断 fat jar 失败时 fail fast（此前返回不存在的占位路径写入配置）。 */
    @Test
    void autoDetectedJarFailsFastWhenUnavailable() throws Exception {
        Path realJar = Path.of(fakeJar);
        // 以 fat jar 运行：直接采用 code source（即使候选路径不存在）
        assertEquals(realJar.toAbsolutePath().normalize(),
                Installer.locateJar(realJar, List.of(tmp.resolve("missing.jar")), tmp));
        // 开发模式（code source 为目录/classes）：使用存在的候选构建产物
        Path classesDir = Files.createDirectories(tmp.resolve("classes"));
        assertEquals(realJar.toAbsolutePath().normalize(),
                Installer.locateJar(classesDir, List.of(tmp.resolve("missing.jar"), realJar), tmp));
        // 全部推断失败：报错并提示 --jar，而不是返回不存在的占位路径
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> Installer.locateJar(classesDir, List.of(tmp.resolve("missing.jar")), tmp));
        assertTrue(e.getMessage().contains("--jar"), e.getMessage());
        // code source 不是 .jar（如 classes 目录/文本文件）且候选缺失：同样报错
        Path notJar = tmp.resolve("not-a-jar.txt");
        Files.writeString(notJar, "x", StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> Installer.locateJar(notJar, List.of(), tmp));
        assertThrows(IllegalArgumentException.class, () -> Installer.locateJar(classesDir, List.of(), null));
    }

    /** v0.8.47：卸载归属保护——第三方同名 codegraph 或非标准 codegraph 条目默认不删除，显式 --force 才强制移除。 */
    @Test
    void uninstallProtectsForeignCodegraphEntryUnlessForced() throws Exception {
        String foreignCfg = new String[]{
                "{\"mcpServers\":{\"codegraph\":{\"command\":\"node\",\"args\":[\"srv.js\"]},\"other\":{\"command\":\"py\"}}}"
        }[0];
        java.nio.file.Files.writeString(configFile, foreignCfg, StandardCharsets.UTF_8);

        Installer.Options o = options();
        o.uninstall = true;
        Map<String, Object> skipped = new Installer().install(o);
        assertEquals(Boolean.FALSE, skipped.get("ok"), skipped.toString());
        assertEquals("skipped-foreign", skipped.get("action"), skipped.toString());
        assertEquals(Boolean.TRUE, skipped.get("skippedForeign"), skipped.toString());
        assertEquals(Boolean.FALSE, skipped.get("written"), skipped.toString());
        assertEquals(foreignCfg, java.nio.file.Files.readString(configFile, StandardCharsets.UTF_8),
                "未确认时第三方同名服务器配置必须原封不动");

        // dry-run 同样不删并给出相同提示
        o.dryRun = true;
        Map<String, Object> dry = new Installer().install(o);
        assertEquals("skipped-foreign", dry.get("action"), dry.toString());
        assertEquals(foreignCfg, java.nio.file.Files.readString(configFile, StandardCharsets.UTF_8));
        o.dryRun = false;

        // --force 显式确认后才删除该条目，其它 server 保留
        o.force = true;
        Map<String, Object> forced = new Installer().install(o);
        assertEquals(Boolean.TRUE, forced.get("ok"), forced.toString());
        assertEquals("removed-forced-foreign", forced.get("action"), forced.toString());
        String afterForce = java.nio.file.Files.readString(configFile, StandardCharsets.UTF_8);
        assertFalse(afterForce.contains("srv.js"), afterForce);
        assertTrue(afterForce.contains("other"), afterForce);

        // 非对象畸形值默认也不盲删，--force 才清掉
        java.nio.file.Files.writeString(configFile, "{\"mcpServers\":{\"codegraph\":\"bad-value\"}}", StandardCharsets.UTF_8);
        Installer.Options o2 = options();
        o2.uninstall = true;
        Map<String, Object> skippedBad = new Installer().install(o2);
        assertEquals(Boolean.FALSE, skippedBad.get("ok"), skippedBad.toString());
        assertTrue(java.nio.file.Files.readString(configFile, StandardCharsets.UTF_8).contains("bad-value"));
    }

    /** v0.8.52：手工改写的自有条目（去掉 mcp/-jar，仅保留 .codegraph/graph.db 或 codegraph 命令路径）仍可归属卸载；第三方同名仍受保护。 */
    @Test
    void uninstallRecognizesEditedOwnEntryWithResidualMarkers() throws Exception {
        String ownDbCfg = "{\"mcpServers\":{\"codegraph\":{\"command\":\"java\",\"args\":[\"-cp\",\"/opt/custom\",\"demo.Main\",\"--db\",\"/work/proj/.codegraph/graph.db\"]}}}";
        Files.writeString(configFile, ownDbCfg, StandardCharsets.UTF_8);
        Installer.Options o = options();
        o.uninstall = true;
        Map<String, Object> res = new Installer().install(o);
        assertEquals("removed", res.get("action"), res.toString());
        assertFalse(Files.exists(configFile), "仅剩该条目时卸载后配置文件应被删除");

        String ownCmdCfg = "{\"mcpServers\":{\"codegraph\":{\"command\":\"/opt/codegraph/start.sh\",\"args\":[\"mcp\"]}}}";
        Files.writeString(configFile, ownCmdCfg, StandardCharsets.UTF_8);
        Installer.Options o2 = options();
        o2.uninstall = true;
        Map<String, Object> res2 = new Installer().install(o2);
        assertEquals("removed", res2.get("action"), res2.toString());
        assertFalse(Files.exists(configFile));

        String foreignDb = "{\"mcpServers\":{\"codegraph\":{\"command\":\"node\",\"args\":[\"srv.js\",\"--db\",\"codegraph.db\"]}}}";
        Files.writeString(configFile, foreignDb, StandardCharsets.UTF_8);
        Installer.Options o3 = options();
        o3.uninstall = true;
        Map<String, Object> foreign = new Installer().install(o3);
        assertEquals("skipped-foreign", foreign.get("action"), foreign.toString());
        assertEquals(foreignDb, Files.readString(configFile, StandardCharsets.UTF_8));
    }

    /** v0.8.47：归属判定覆盖项目/cursor/vscode 配置与 launcher/custom-jar 模式，正常安装后 --uninstall 都能干净卸载。 */
    @Test
    void uninstallRecognizesAllOwnEntryFormsAndRemovesThem() throws Exception {
        for (Installer.Client c : new Installer.Client[]{Installer.Client.PROJECT, Installer.Client.CURSOR, Installer.Client.VSCODE}) {
            Path cfg = repo.resolve(c.relPath);
            if (java.nio.file.Files.exists(cfg)) java.nio.file.Files.delete(cfg);
            Installer.Options o = options();
            o.client = c;
            Map<String, Object> inst = new Installer().install(o);
            assertEquals(Boolean.TRUE, inst.get("ok"), inst.toString());
            assertTrue(java.nio.file.Files.exists(cfg), "配置应已写入: " + cfg);

            Installer.Options u = options();
            u.client = c;
            u.uninstall = true;
            Map<String, Object> un = new Installer().install(u);
            assertEquals("removed", un.get("action"), c.id + " 正常自装条目必须能卸载: " + un);
            assertEquals(Boolean.TRUE, un.get("written"));
        }

        // launcher 模式归属识别（Start/start.cmd 在 jar 上级 1..3 级内）
        Path jarDir = java.nio.file.Files.createDirectories(tmp.resolve("pkg").resolve("JAVA-MCP").resolve("target"));
        Path jarInPkg = jarDir.resolve("codegraph-mcp.jar");
        java.nio.file.Files.writeString(jarInPkg, "jar", StandardCharsets.UTF_8);
        Path startCmd = tmp.resolve("pkg").resolve("Start").resolve("start.cmd");
        java.nio.file.Files.createDirectories(startCmd.getParent());
        java.nio.file.Files.writeString(startCmd, "@echo off", StandardCharsets.UTF_8);
        Path rootCfg = repo.resolve(".mcp.json");
        if (java.nio.file.Files.exists(rootCfg)) java.nio.file.Files.delete(rootCfg);
        Installer.Options lo = options();
        lo.jar = jarInPkg.toString();
        lo.launcher = true;
        assertEquals(Boolean.TRUE, new Installer().install(lo).get("ok"));
        Installer.Options lu = options();
        lu.uninstall = true;
        assertEquals("removed", new Installer().install(lu).get("action"), "launcher 模式条目应被识别为自有并卸载");
    }

    /** v0.8.39：客户端配置/规则文件路径已存在但是目录时 fail fast。 */
    @Test
    void installRejectsDirectoryConfigOrRulesTarget() throws Exception {
        Path configDir = repo.resolve(".mcp.json");
        java.nio.file.Files.createDirectories(configDir);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> new Installer().install(options()));
        assertTrue(e.getMessage().contains("客户端配置路径已是目录"), e.getMessage());

        java.nio.file.Files.deleteIfExists(configDir);
        Path rulesDir = repo.resolve("AGENTS.md");
        java.nio.file.Files.createDirectories(rulesDir);
        Installer.Options o = options();
        o.writeRules = true;
        e = assertThrows(IllegalArgumentException.class, () -> new Installer().install(o));
        assertTrue(e.getMessage().contains("规则文件路径已是目录"), e.getMessage());
    }

    /** v0.8.40：CI 工作流路径已是目录时 fail fast。 */
    @Test
    void installRejectsDirectoryCiTarget() throws Exception {
        Path ciDir = repo.resolve(".github").resolve("workflows").resolve("codegraph.yml");
        java.nio.file.Files.createDirectories(ciDir);
        Installer.Options o = options();
        o.ci = true;
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> new Installer().install(o));
        assertTrue(e.getMessage().contains("CI 工作流路径已是目录"), e.getMessage());
    }

    /** v0.8.38：--db 显式指向目录（存在但非普通文件）时报错；不存在仍允许（dbExists=false + hint）。 */
    @Test
    void installRejectsDirectoryDbButAllowsMissingDb() throws Exception {
        Installer.Options o = options();
        Path dbDir = tmp.resolve("db-dir");
        Files.createDirectories(dbDir);
        o.db = dbDir.toString();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> new Installer().install(o));
        assertTrue(e.getMessage().contains("--db") && e.getMessage().contains("目录"), e.getMessage());

        o.db = tmp.resolve("fresh").resolve("graph.db").toString();
        Map<String, Object> res = new Installer().install(o);
        assertEquals(Boolean.FALSE, res.get("dbExists"));
        assertTrue(Files.exists(configFile));
        assertTrue(String.valueOf(res.get("hint")).contains("codegraph index"), String.valueOf(res.get("hint")));

        // v0.8.49：--db 不存在且其上级是普通文件（无法创建图谱库）时报错
        Path blocker = tmp.resolve("db-blocker.txt");
        Files.writeString(blocker, "x", StandardCharsets.UTF_8);
        o.db = blocker.resolve("graph.db").toString();
        IllegalArgumentException notDir = assertThrows(IllegalArgumentException.class, () -> new Installer().install(o));
        assertTrue(notDir.getMessage().contains("--db") && notDir.getMessage().contains("目录"), notDir.getMessage());
    }

    @Test
    void customRulesFileOptionWritesToThatFile() throws Exception {
        Installer.Options o = options();
        o.writeRules = true;
        o.rulesFile = "docs/RULES.md";
        Map<String, Object> res = new Installer().install(o);
        assertEquals("created", map(res.get("rules")).get("action"), res.toString());
        Path target = repo.resolve("docs").resolve("RULES.md");
        assertTrue(Files.isRegularFile(target));
        assertTrue(Files.readString(target, StandardCharsets.UTF_8).contains(Installer.START_MARK));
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

    @Test
    void defaultInstallAvoidsHardcodingPortableJdkPath() throws Exception {
        Installer.Options o = options();
        o.javaExe = "";
        Map<String, Object> res = new Installer().install(o);
        Map<String, Object> entry = map(map(MiniJson.parse(Files.readString(configFile, StandardCharsets.UTF_8)))
                .get("mcpServers"));
        String cmd = String.valueOf(map(entry.get("codegraph")).get("command"));
        assertFalse(cmd.contains("tools/jdk"), "不应把便携 JDK 绝对路径写死在默认配置中: " + cmd);
        assertTrue(res.containsKey("portability"), "应给出可移植性说明");
        if (!"java".equals(cmd)) {
            assertTrue(res.containsKey("javaWarning"), "回退当前 JVM 时应给出告警");
        }
    }

    @Test
    void launcherOptionWritesStartScriptInsteadOfJdkPath() throws Exception {
        Path pkg = tmp.resolve("dist");
        Path start = pkg.resolve("Start").resolve("start.cmd");
        Path jar = pkg.resolve("target").resolve("codegraph-mcp.jar");
        Files.createDirectories(start.getParent());
        Files.createDirectories(jar.getParent());
        Files.writeString(start, "@echo off\n", StandardCharsets.UTF_8);
        Files.writeString(jar, "jar", StandardCharsets.UTF_8);

        Installer.Options o = options();
        o.javaExe = "";
        o.jar = jar.toString();
        o.launcher = true;
        Map<String, Object> res = new Installer().install(o);
        assertEquals("launcher", res.get("mode"));
        Map<String, Object> entry = map(map(MiniJson.parse(Files.readString(configFile, StandardCharsets.UTF_8)))
                .get("mcpServers"));
        Map<String, Object> codegraph = map(entry.get("codegraph"));
        assertEquals(start.toString().replace('\\', '/'), codegraph.get("command"));
        String dbDisplay = repo.resolve(".codegraph").resolve("graph.db").toString().replace('\\', '/');
        assertEquals(List.of("mcp", "--db", dbDisplay), codegraph.get("args"));
    }

    @Test
    void versionProbeHonorsTimeoutOnHungCommand() {
        String javaExe = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        List<String> hung = List.of(javaExe, "-cp",
                Path.of("target", "test-classes").toAbsolutePath().toString(),
                "com.codegraph.util.TestProcess", "sleep", "30000");
        long t0 = System.nanoTime();
        assertFalse(Installer.isVersionAtLeast21(hung, 500L));
        long ms = (System.nanoTime() - t0) / 1_000_000L;
        assertTrue(ms < 8000, "版本探测超时应及时返回，实际 " + ms + " ms");
        assertTrue(Installer.isVersionAtLeast21(List.of(javaExe, "-version"), 15000L));
    }

    @Test
    void gbkRulesFileCanBeMergedAndRemoved() throws Exception {
        // 回归（v0.8.34）：GBK 编码的 CLAUDE.md 此前 readText 抛 MalformedInputException，install/uninstall 失败
        Path rules = repo.resolve("CLAUDE.md");
        Files.write(rules, "# 项目说明（GBK）\n".getBytes(java.nio.charset.Charset.forName("GBK")));
        Installer.Options o = options();
        o.writeRules = true;
        Map<String, Object> res = new Installer().install(o);
        assertEquals("written", map(res.get("rules")).get("action"), res.toString());
        String merged = com.codegraph.util.Text.read(rules);
        assertTrue(merged.contains("项目说明（GBK）") && merged.contains(Installer.START_MARK), merged);

        o.uninstall = true;
        Map<String, Object> un = new Installer().install(o);
        @SuppressWarnings("unchecked")
        Map<String, Object> rule = (Map<String, Object>) ((List<?>) un.get("rules")).get(0);
        assertEquals("removed", rule.get("action"), un.toString());
        String after = com.codegraph.util.Text.read(rules);
        assertTrue(after.contains("项目说明（GBK）") && !after.contains(Installer.START_MARK), after);
    }

    @Test
    void ciFlagWritesWorkflowTemplateAndDoesNotClobberExisting() throws Exception {
        Installer.Options o = options();
        o.ci = true;
        Map<String, Object> res = new Installer().install(o);
        Map<String, Object> ci = map(res.get("ci"));
        assertEquals("created", ci.get("action"));
        Path wf = repo.resolve(".github").resolve("workflows").resolve("codegraph.yml");
        assertTrue(Files.isRegularFile(wf), "应写入 CI 工作流模板");
        String text = Files.readString(wf, StandardCharsets.UTF_8);
        assertTrue(text.contains("codegraph-mcp.jar report") && text.contains("--check"), "模板应含 report --check 门禁");
        assertTrue(text.contains("index . --db .codegraph/graph.db"), "模板应含索引步骤");

        Map<String, Object> again = map(new Installer().install(o).get("ci"));
        assertEquals("unchanged", again.get("action"), "重复安装应幂等");

        Files.writeString(wf, "# custom workflow\n", StandardCharsets.UTF_8);
        Map<String, Object> conflict = map(new Installer().install(o).get("ci"));
        assertEquals("exists", conflict.get("action"), "已有工作流不应被默认覆盖");
        assertEquals("# custom workflow\n", Files.readString(wf, StandardCharsets.UTF_8));
        o.force = true;
        Map<String, Object> forced = map(new Installer().install(o).get("ci"));
        assertEquals("updated", forced.get("action"), "--force 才覆盖已有工作流");
    }

    /** v0.8.53：node/python 等第三方脚本运行时的同名条目，即使参数含 codegraph 与 mcp 也受保护。 */
    @Test
    void uninstallProtectsThirdPartyRuntimeWithCodegraphWordInArgs() throws Exception {
        for (String cfg : new String[]{
                "{\"mcpServers\":{\"codegraph\":{\"command\":\"node\",\"args\":[\"codegraph-bridge.js\",\"mcp\"]}}}",
                "{\"mcpServers\":{\"codegraph\":{\"command\":\"python3\",\"args\":[\"codegraph_tool.py\",\"mcp\",\"--db\",\"x.db\"]}}}"}) {
            Files.writeString(configFile, cfg, StandardCharsets.UTF_8);
            Installer.Options o = options();
            o.uninstall = true;
            Map<String, Object> res = new Installer().install(o);
            assertEquals("skipped-foreign", res.get("action"), cfg + " -> " + res);
            assertEquals(cfg, Files.readString(configFile, StandardCharsets.UTF_8), "第三方配置不得被修改");
        }
    }
}
