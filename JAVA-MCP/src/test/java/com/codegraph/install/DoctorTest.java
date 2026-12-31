package com.codegraph.install;

import com.codegraph.indexer.ProjectIndexer;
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
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** P0-6 doctor 自检测试：健康仓库通过、缺库报错、落后/未接入给 warn。 */
class DoctorTest {

    private static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();

    @TempDir
    Path tmp;

    @Test
    void healthyInstalledRepoPassesAllChecks() throws Exception {
        Path repo = tmp.resolve("repo");
        copyDir(FIXTURE, repo, ".codegraph");
        Path db = repo.resolve(".codegraph").resolve("graph.db");
        new ProjectIndexer().index(repo, db, true);

        // v0.8.38：install 显式 --jar 校验文件真实存在，夹具改为临时目录内真实 jar（--java 用裸命令名，按 PATH 查找不校验）
        Path jarFile = tmp.resolve("codegraph-mcp.jar");
        Files.writeString(jarFile, "jar-bytes", StandardCharsets.UTF_8);
        Installer.Options o = new Installer.Options();
        o.repo = repo;
        o.javaExe = "java";
        o.jar = jarFile.toString();
        o.writeRules = true;
        new Installer().install(o);

        Map<String, Object> res = new Doctor().check(repo, db);
        assertEquals(Boolean.TRUE, res.get("ok"), res.toString());
        assertEquals(0, ((Number) map(res.get("summary")).get("error")).intValue(), res.toString());
        assertEquals("ok", check(res, "java").get("level"));
        assertEquals("ok", check(res, "db").get("level"));
        assertEquals("ok", check(res, "graph").get("level"));
        assertEquals("ok", check(res, "freshness").get("level"));
        assertEquals("ok", check(res, "indexLock").get("level"));
        assertEquals("ok", check(res, "journalMode").get("level"));
        assertEquals("ok", check(res, "mcpConfig").get("level"));
        assertEquals("ok", check(res, "rules").get("level"));
        assertTrue(String.valueOf(check(res, "mcpConfig").get("message")).contains(".mcp.json"),
                String.valueOf(check(res, "mcpConfig").get("message")));
        assertTrue(String.valueOf(check(res, "rules").get("message")).contains("AGENTS.md"),
                String.valueOf(check(res, "rules").get("message")));
        assertNotNull(check(res, "graph").get("details"));
    }

    @Test
    void missingDbIsReportedAsErrorNotException() {
        Path repo = tmp.resolve("empty");
        Path db = repo.resolve(".codegraph").resolve("graph.db");
        Map<String, Object> res = new Doctor().check(repo, db);
        assertEquals(Boolean.FALSE, res.get("ok"));
        assertEquals("error", check(res, "db").get("level"));
        assertTrue(check(res, "db").get("details") == null, "缺库时不应继续图谱检查");
        assertEquals(1, ((Number) map(res.get("summary")).get("error")).intValue(), res.toString());
        assertTrue(String.valueOf(res.get("hint")).contains("error"), String.valueOf(res.get("hint")));
    }

    @Test
    void staleRepoAndMissingClientConfigProduceWarnings() throws Exception {
        Path repo = tmp.resolve("stale");
        copyDir(FIXTURE, repo, ".codegraph");
        Path db = repo.resolve(".codegraph").resolve("graph.db");
        new ProjectIndexer().index(repo, db, true);

        Path controller = repo.resolve("src/main/java/com/acme/shop/web/OrderController.java");
        String src = Files.readString(controller, StandardCharsets.UTF_8);
        Files.writeString(controller, src.replace("return service.placeOrder(customerId, amount);",
                "service.find(\"warmup\");\n        return service.placeOrder(customerId, amount);"), StandardCharsets.UTF_8);

        Map<String, Object> res = new Doctor().check(repo, db);
        assertEquals(Boolean.TRUE, res.get("ok"), "只有 warn 时 ok 仍应为 true: " + res);
        assertEquals("warn", check(res, "freshness").get("level"));
        assertEquals("warn", check(res, "mcpConfig").get("level"));
        assertEquals("warn", check(res, "rules").get("level"));
        assertTrue(String.valueOf(check(res, "freshness").get("message")).contains("sync"),
                String.valueOf(check(res, "freshness").get("message")));
        assertTrue(String.valueOf(check(res, "rules").get("message")).contains("--write-rules"),
                String.valueOf(check(res, "rules").get("message")));
        assertFalse(res.get("checks") == null);
    }

    @Test
    void emptyGraphFailsAndCoverageDataCheckExists() throws Exception {
        Path repo = tmp.resolve("empty-graph");
        Files.createDirectories(repo.resolve("src"));
        Path db = repo.resolve(".codegraph").resolve("graph.db");
        new ProjectIndexer().index(repo, db, true);

        Map<String, Object> res = new Doctor().check(repo, db);
        assertEquals(Boolean.FALSE, res.get("ok"), "空图谱应判失败: " + res);
        assertEquals("error", check(res, "graph").get("level"));
        assertEquals("warn", check(res, "coverageData").get("level"));
        assertTrue(String.valueOf(check(res, "coverageData").get("message")).contains("未导入覆盖率"));
    }

    @Test
    void allParseFailuresMakeDoctorFail() throws Exception {
        // 有文件但 0 符号（全部解析失败）时不应再报 ok=true
        Path repo = tmp.resolve("broken-src");
        Files.createDirectories(repo.resolve("src"));
        Files.writeString(repo.resolve("src").resolve("Bad.java"),
                "package demo;\npublic class Bad { public void f( }\n", StandardCharsets.UTF_8);
        Path db = repo.resolve(".codegraph").resolve("graph.db");
        new ProjectIndexer().index(repo, db, true);
        Map<String, Object> res = new Doctor().check(repo, db);
        assertEquals(Boolean.FALSE, res.get("ok"), "0 符号的图谱应判失败: " + res);
        assertEquals("error", check(res, "graph").get("level"), res.toString());
        assertTrue(String.valueOf(check(res, "graph").get("message")).contains("图谱为空"),
                String.valueOf(check(res, "graph").get("message")));
        assertTrue(String.valueOf(check(res, "graph").get("message")).contains("解析失败"),
                String.valueOf(check(res, "graph").get("message")));
    }

    @Test
    void coverageDataCheckReportsImportedRows() throws Exception {
        Path repo = tmp.resolve("with-cov");
        copyDir(FIXTURE, repo, ".codegraph");
        Path db = repo.resolve(".codegraph").resolve("graph.db");
        new ProjectIndexer().index(repo, db, true);
        try (com.codegraph.graph.Database d = com.codegraph.graph.Database.open(db)) {
            com.codegraph.coverage.CoverageLoader.importFile(new com.codegraph.graph.GraphStore(d),
                    Path.of("src/test/resources/jacoco/jacoco.xml").toAbsolutePath(), "", false);
        }

        Map<String, Object> res = new Doctor().check(repo, db);
        assertEquals("ok", check(res, "coverageData").get("level"), res.toString());
        assertTrue(((Number) map(check(res, "coverageData").get("details")).get("rows")).intValue() > 0);
    }

    @Test
    void malformedRepoRootMetaDoesNotCrashDoctor() throws Exception {
        // 回归（v0.8.6）：repo_root 元数据损坏（非法路径字符）时 doctor 不应抛异常，应按仓库目录不存在给出 error
        Path repo = tmp.resolve("corrupt-root");
        copyDir(FIXTURE, repo, ".codegraph");
        Path db = repo.resolve(".codegraph").resolve("graph.db");
        new ProjectIndexer().index(repo, db, true);
        try (com.codegraph.graph.Database d = com.codegraph.graph.Database.open(db)) {
            new com.codegraph.graph.GraphStore(d).setMeta("repo_root", "bad<path>");
        }
        Map<String, Object> res = new Doctor().check(null, db);
        assertEquals(Boolean.FALSE, res.get("ok"), res.toString());
        assertEquals("error", check(res, "graph").get("level"), res.toString());
        assertTrue(String.valueOf(check(res, "graph").get("message")).contains("仓库目录不存在"),
                String.valueOf(check(res, "graph").get("message")));
    }

    // ------------------------------------------------------------------ helpers

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return (Map<String, Object>) o;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> check(Map<String, Object> res, String name) {
        for (Object c : (List<Object>) res.get("checks")) {
            Map<String, Object> m = (Map<String, Object>) c;
            if (name.equals(m.get("name"))) {
                return m;
            }
        }
        throw new AssertionError("缺少检查项: " + name + " in " + res.get("checks"));
    }

    @Test
    void gbkRuleFileWithFenceIsDetected() throws Exception {
        // 回归（v0.8.34）：Doctor 此前严格 UTF-8 读 CLAUDE.md，GBK 规则文件被静默忽略
        Path repo = tmp.resolve("repo-gbk-rules");
        copyDir(FIXTURE, repo, ".codegraph");
        Path db = repo.resolve(".codegraph").resolve("graph.db");
        new ProjectIndexer().index(repo, db, true);
        String text = "# 项目说明（GBK）\n\n" + Installer.START_MARK + "\n规则段\n" + Installer.END_MARK + "\n";
        Files.write(repo.resolve("CLAUDE.md"), text.getBytes(java.nio.charset.Charset.forName("GBK")));
        Map<String, Object> res = new Doctor().check(repo, db);
        assertEquals("ok", check(res, "rules").get("level"), res.toString());
        assertTrue(String.valueOf(check(res, "rules").get("message")).contains("CLAUDE.md"), res.toString());
    }

    @Test
    void corruptWorkspaceManifestIsReportedAsWarning() throws Exception {
        // 回归（v0.8.37）：清单格式非法时 Doctor 完全静默（既不报 workspace 项，也未提示仓库范围/exclude 失效）
        Path repo = tmp.resolve("corrupt-workspace");
        copyDir(FIXTURE, repo, ".codegraph");
        Path db = repo.resolve(".codegraph").resolve("graph.db");
        new ProjectIndexer().index(repo, db, true);
        Files.createDirectories(repo.resolve(".codegraph"));
        Files.writeString(repo.resolve(".codegraph").resolve("workspace.json"),
                "{\"version\":1,\"repos\":[],}", StandardCharsets.UTF_8);
        Map<String, Object> res = new Doctor().check(repo, db);
        assertEquals("warn", check(res, "workspace").get("level"), res.toString());
        assertTrue(String.valueOf(check(res, "workspace").get("message")).contains("无法解析"),
                String.valueOf(check(res, "workspace").get("message")));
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
}
