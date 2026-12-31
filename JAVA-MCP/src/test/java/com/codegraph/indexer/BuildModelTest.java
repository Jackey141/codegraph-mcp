package com.codegraph.indexer;

import com.codegraph.graph.Database;
import com.codegraph.graph.GraphStore;
import com.codegraph.model.BuildModule;
import com.codegraph.model.ModuleDep;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1-3 构建模型：Maven 多模块与 Gradle 多项目的模块清单/模块依赖，写入图谱库 modules / module_deps 表。
 */
class BuildModelTest {

    @TempDir
    Path tmp;

    @Test
    void mavenMultiModuleProducesModulesAndDeps() throws Exception {
        Path repo = tmp.resolve("maven-multi");
        write(repo, "pom.xml", """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>demo</groupId>
                  <artifactId>parent</artifactId>
                  <version>2.1.0</version>
                  <packaging>pom</packaging>
                  <modules>
                    <module>api</module>
                    <module>core</module>
                  </modules>
                </project>
                """);
        write(repo, "core/pom.xml", """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <parent><groupId>demo</groupId><artifactId>parent</artifactId><version>2.1.0</version></parent>
                  <artifactId>demo-core</artifactId>
                </project>
                """);
        write(repo, "api/pom.xml", """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <parent><groupId>demo</groupId><artifactId>parent</artifactId><version>2.1.0</version></parent>
                  <artifactId>demo-api</artifactId>
                  <dependencies>
                    <dependency>
                      <groupId>demo</groupId><artifactId>demo-core</artifactId>
                      <version>${project.version}</version>
                    </dependency>
                    <dependency>
                      <groupId>org.example</groupId><artifactId>external</artifactId><version>1.0</version>
                    </dependency>
                  </dependencies>
                </project>
                """);
        write(repo, "api/src/main/java/demo/api/Api.java", "package demo.api;\npublic class Api { }\n");

        Path db = tmp.resolve("maven.db");
        new ProjectIndexer().index(repo, db, false);
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            List<BuildModule> modules = store.allModules();
            Map<String, BuildModule> byId = new LinkedHashMap<>();
            for (BuildModule m : modules) {
                byId.put(m.id(), m);
            }
            assertEquals(3, modules.size(), modules.toString());
            assertNotNull(byId.get("."));
            assertEquals("parent", byId.get(".").name());
            assertEquals("pom", byId.get(".").packaging());
            assertEquals("maven", byId.get(".").kind());
            assertEquals("demo-api", byId.get("api").name());
            assertEquals("jar", byId.get("api").packaging());
            assertEquals("2.1.0", byId.get("api").version());
            assertEquals("demo-core", byId.get("core").name());

            List<ModuleDep> deps = store.allModuleDeps();
            assertEquals(1, deps.size(), deps.toString());
            assertEquals("api", deps.get(0).fromId());
            assertEquals("core", deps.get(0).toId());
            assertEquals("compile", deps.get(0).scope());
        }
    }

    @Test
    void gradleMultiProjectProducesModulesAndDeps() throws Exception {
        Path repo = tmp.resolve("gradle-multi");
        write(repo, "settings.gradle", """
                rootProject.name = 'gradle-demo'
                include 'app', 'lib'
                """);
        write(repo, "app/build.gradle", """
                dependencies {
                    implementation project(':lib')
                    implementation 'org.example:external:1.0'
                }
                """);
        write(repo, "lib/build.gradle", "dependencies { }\n");
        write(repo, "lib/src/main/java/demo/lib/Lib.java", "package demo.lib;\npublic class Lib { }\n");

        Path db = tmp.resolve("gradle.db");
        new ProjectIndexer().index(repo, db, false);
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            List<BuildModule> modules = store.allModules();
            Map<String, BuildModule> byId = new LinkedHashMap<>();
            for (BuildModule m : modules) {
                byId.put(m.id(), m);
            }
            assertTrue(byId.containsKey("app"), modules.toString());
            assertTrue(byId.containsKey("lib"), modules.toString());
            for (BuildModule m : modules) {
                assertEquals("gradle", m.kind(), m.toString());
            }
            List<ModuleDep> deps = store.allModuleDeps();
            assertEquals(1, deps.size(), deps.toString());
            assertEquals("app", deps.get(0).fromId());
            assertEquals("lib", deps.get(0).toId());
        }
    }

    @Test
    void repoWithoutBuildFilesHasNoModules() throws Exception {
        Path repo = tmp.resolve("plain");
        write(repo, "src/A.java", "package p;\npublic class A { }\n");
        Path db = tmp.resolve("plain.db");
        new ProjectIndexer().index(repo, db, false);
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            assertTrue(store.allModules().isEmpty(), store.allModules().toString());
            assertTrue(store.allModuleDeps().isEmpty(), store.allModuleDeps().toString());
        }
    }

    @Test
    void bomAndGbkPomsAreParsed() throws Exception {
        // 回归（v0.8.33）：BuildModel 此前固定 UTF-8 读 pom，UTF-8 BOM 使 XML 解析报 prolog 错、GBK pom 直接跳过
        Path repo = tmp.resolve("bom-gbk");
        String rootPom = "\uFEFF<project>\n  <modelVersion>4.0.0</modelVersion>\n  <groupId>demo</groupId>"
                + "<artifactId>parent</artifactId><version>1.0</version><packaging>pom</packaging>"
                + "<modules><module>core</module></modules>\n</project>\n";
        Path root = repo.resolve("pom.xml");
        Files.createDirectories(root.getParent());
        Files.writeString(root, rootPom, StandardCharsets.UTF_8);
        String corePom = "<project>\n  <parent><groupId>demo</groupId><artifactId>parent</artifactId><version>1.0</version></parent>"
                + "<artifactId>demo-core</artifactId>\n  <!-- 中文注释：GBK 编码 -->\n</project>\n";
        Path core = repo.resolve("core/pom.xml");
        Files.createDirectories(core.getParent());
        Files.write(core, corePom.getBytes(java.nio.charset.Charset.forName("GBK")));
        Path db = tmp.resolve("bom-gbk.db");
        new ProjectIndexer().index(repo, db, false);
        try (Database d = Database.open(db)) {
            List<BuildModule> modules = new GraphStore(d).allModules();
            assertTrue(modules.stream().anyMatch(m -> m.id().equals(".") && "parent".equals(m.name())), modules.toString());
            assertTrue(modules.stream().anyMatch(m -> m.id().equals("core") && "demo-core".equals(m.name())), modules.toString());
        }
    }

    private static void write(Path root, String rel, String content) throws IOException {
        Path f = root.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content, StandardCharsets.UTF_8);
    }
}
