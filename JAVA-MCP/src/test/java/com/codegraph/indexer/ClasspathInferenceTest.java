package com.codegraph.indexer;

import com.codegraph.indexer.ClasspathInference.Coordinate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** P1：Maven/Gradle classpath 自动推断（pom 解析、属性替换、dependencyManagement、本地仓库定位、XXE 拒绝）。 */
class ClasspathInferenceTest {

    @TempDir
    Path tmp;

    @Test
    void parsesPomWithParentPropertiesManagementAndScopes() throws Exception {
        Path pom = tmp.resolve("pom.xml");
        Files.writeString(pom, """
                <project>
                  <parent>
                    <groupId>com.acme</groupId>
                    <artifactId>parent</artifactId>
                    <version>2.0.0</version>
                  </parent>
                  <artifactId>app</artifactId>
                  <properties>
                    <lib.version>3.29.0</lib.version>
                  </properties>
                  <dependencyManagement>
                    <dependencies>
                      <dependency>
                        <groupId>com.acme</groupId>
                        <artifactId>managed</artifactId>
                        <version>1.5.0</version>
                      </dependency>
                    </dependencies>
                  </dependencyManagement>
                  <dependencies>
                    <dependency>
                      <groupId>com.acme</groupId>
                      <artifactId>managed</artifactId>
                    </dependency>
                    <dependency>
                      <groupId>org.example</groupId>
                      <artifactId>lib</artifactId>
                      <version>${lib.version}</version>
                      <scope>test</scope>
                      <classifier>jdk8</classifier>
                    </dependency>
                    <dependency>
                      <groupId>com.acme</groupId>
                      <artifactId>self</artifactId>
                      <version>${project.version}</version>
                    </dependency>
                    <dependency>
                      <groupId>org.example</groupId>
                      <artifactId>opt</artifactId>
                      <version>1.0</version>
                      <optional>true</optional>
                    </dependency>
                    <dependency>
                      <groupId>org.example</groupId>
                      <artifactId>sys</artifactId>
                      <version>1.0</version>
                      <scope>system</scope>
                      <systemPath>/tmp/x.jar</systemPath>
                    </dependency>
                    <dependency>
                      <groupId>org.example</groupId>
                      <artifactId>missing-prop</artifactId>
                      <version>${undefined.version}</version>
                    </dependency>
                  </dependencies>
                </project>
                """, StandardCharsets.UTF_8);

        List<Coordinate> coords = ClasspathInference.parsePom(pom);
        Set<String> ids = coords.stream().map(ClasspathInferenceTest::id).collect(Collectors.toSet());
        assertTrue(ids.contains("com.acme:managed:1.5.0:null"), ids.toString());
        assertTrue(ids.contains("org.example:lib:3.29.0:jdk8"), ids.toString());
        assertTrue(ids.contains("com.acme:self:2.0.0:null"), "继承 parent.version 应可用: " + ids);
        assertEquals(3, coords.size(), "optional/system/未解析属性依赖不应入列: " + ids);
    }

    @Test
    void inferFindsJarsFromConfiguredLocalRepoForPomAndGradle() throws Exception {
        Path repoDir = tmp.resolve("proj");
        Files.createDirectories(repoDir);
        Files.writeString(repoDir.resolve("pom.xml"), """
                <project>
                  <groupId>com.demo</groupId>
                  <artifactId>app</artifactId>
                  <version>1.0.0</version>
                  <dependencies>
                    <dependency>
                      <groupId>com.thirdparty</groupId>
                      <artifactId>alpha</artifactId>
                      <version>1.2.3</version>
                    </dependency>
                  </dependencies>
                </project>
                """, StandardCharsets.UTF_8);
        Files.writeString(repoDir.resolve("build.gradle"), """
                dependencies {
                    implementation 'com.thirdparty:beta:0.9.1'
                    testImplementation("com.thirdparty:gamma:2.0.0")
                    implementation "com.thirdparty:unresolved:${betaVersion}"
                }
                """, StandardCharsets.UTF_8);

        Path m2 = tmp.resolve("m2");
        Path alpha = fakeJar(m2, "com.thirdparty", "alpha", "1.2.3", null);
        Path beta = fakeJar(m2, "com.thirdparty", "beta", "0.9.1", null);
        Path gamma = fakeJar(m2, "com.thirdparty", "gamma", "2.0.0", null);
        Path other = fakeJar(tmp.resolve("other-m2"), "com.thirdparty", "alpha", "1.2.3", null);

        String old = System.getProperty("codegraph.m2.repo");
        try {
            System.setProperty("codegraph.m2.repo", m2 + java.io.File.pathSeparator + tmp.resolve("other-m2"));
            List<Path> jars = ClasspathInference.infer(repoDir);
            assertTrue(jars.contains(alpha), jars.toString());
            assertTrue(jars.contains(beta), jars.toString());
            assertTrue(jars.contains(gamma), jars.toString());
            assertFalse(jars.contains(other), "首个命中的本地仓库应生效，不应重复列出");
            assertEquals(3, jars.size(), jars.toString());
        } finally {
            if (old == null) {
                System.clearProperty("codegraph.m2.repo");
            } else {
                System.setProperty("codegraph.m2.repo", old);
            }
        }
    }

    @Test
    void rejectsDoctypeAndSkipsBrokenPomWithoutThrowing() throws Exception {
        Path repoDir = tmp.resolve("xxe");
        Files.createDirectories(repoDir);
        Path pom = repoDir.resolve("pom.xml");
        Files.writeString(pom, """
                <?xml version="1.0"?>
                <!DOCTYPE project [ <!ENTITY xxe SYSTEM "file:///c:/windows/win.ini"> ]>
                <project>
                  <groupId>com.x</groupId><artifactId>y</artifactId><version>1.0</version>
                  <dependencies>
                    <dependency>
                      <groupId>com.x</groupId><artifactId>z</artifactId><version>1.0</version>
                    </dependency>
                  </dependencies>
                </project>
                """, StandardCharsets.UTF_8);
        assertThrows(Exception.class, () -> ClasspathInference.parsePom(pom), "DOCTYPE 必须被拒绝（防 XXE）");

        String old = System.getProperty("codegraph.m2.repo");
        try {
            System.setProperty("codegraph.m2.repo", tmp.resolve("empty-m2").toString());
            Files.createDirectories(tmp.resolve("empty-m2"));
            // infer 吞掉坏 pom，不抛异常
            assertNotNull(ClasspathInference.infer(repoDir));
            assertTrue(ClasspathInference.infer(repoDir).isEmpty());
        } finally {
            if (old == null) {
                System.clearProperty("codegraph.m2.repo");
            } else {
                System.setProperty("codegraph.m2.repo", old);
            }
        }
    }

    @Test
    void resolvesTransitiveDependenciesThroughParentAndScopes() throws Exception {
        Path repoDir = tmp.resolve("transitive-proj");
        Files.createDirectories(repoDir);
        Files.writeString(repoDir.resolve("pom.xml"), """
                <project>
                  <groupId>com.demo</groupId><artifactId>app</artifactId><version>1.0.0</version>
                  <dependencies>
                    <dependency><groupId>com.tp</groupId><artifactId>a</artifactId><version>1.0</version></dependency>
                  </dependencies>
                </project>
                """, StandardCharsets.UTF_8);

        Path m2 = tmp.resolve("m2");
        // parent：properties + dependencyManagement 给子 pom 的 b 提供版本
        fakePom(m2, "com.tp", "tp-parent", "1.0", """
                <project>
                  <groupId>com.tp</groupId><artifactId>tp-parent</artifactId><version>1.0</version>
                  <packaging>pom</packaging>
                  <properties><b.version>2.0</b.version></properties>
                  <dependencyManagement>
                    <dependencies>
                      <dependency><groupId>com.tp</groupId><artifactId>b</artifactId><version>${b.version}</version></dependency>
                    </dependencies>
                  </dependencyManagement>
                </project>
                """);
        // a：compile 依赖 b（版本来自 parent 的 dependencyManagement）；test/provided/optional 不应传递
        Path aJar = fakeJar(m2, "com.tp", "a", "1.0", null);
        fakePom(m2, "com.tp", "a", "1.0", """
                <project>
                  <parent><groupId>com.tp</groupId><artifactId>tp-parent</artifactId><version>1.0</version></parent>
                  <artifactId>a</artifactId>
                  <dependencies>
                    <dependency><groupId>com.tp</groupId><artifactId>b</artifactId></dependency>
                    <dependency><groupId>com.tp</groupId><artifactId>c</artifactId><version>1.0</version><scope>test</scope></dependency>
                    <dependency><groupId>com.tp</groupId><artifactId>d</artifactId><version>1.0</version><scope>provided</scope></dependency>
                    <dependency><groupId>com.tp</groupId><artifactId>e</artifactId><version>1.0</version><optional>true</optional></dependency>
                  </dependencies>
                </project>
                """);
        // b → runtime 依赖 f
        Path bJar = fakeJar(m2, "com.tp", "b", "2.0", null);
        fakePom(m2, "com.tp", "b", "2.0", """
                <project>
                  <groupId>com.tp</groupId><artifactId>b</artifactId><version>2.0</version>
                  <dependencies>
                    <dependency><groupId>com.tp</groupId><artifactId>f</artifactId><version>3.0</version><scope>runtime</scope></dependency>
                  </dependencies>
                </project>
                """);
        Path fJar = fakeJar(m2, "com.tp", "f", "3.0", null);
        fakePom(m2, "com.tp", "f", "3.0", """
                <project><groupId>com.tp</groupId><artifactId>f</artifactId><version>3.0</version></project>
                """);
        // c/d/e 也有 jar，若被误传递会出现在结果里
        fakeJar(m2, "com.tp", "c", "1.0", null);
        fakeJar(m2, "com.tp", "d", "1.0", null);
        fakeJar(m2, "com.tp", "e", "1.0", null);

        String old = System.getProperty("codegraph.m2.repo");
        try {
            System.setProperty("codegraph.m2.repo", m2.toString());
            List<Path> jars = ClasspathInference.infer(repoDir);
            assertTrue(jars.contains(aJar), jars.toString());
            assertTrue(jars.contains(bJar), jars.toString());
            assertTrue(jars.contains(fJar), jars.toString());
            assertEquals(3, jars.size(), "只应包含 compile/runtime 非 optional 的传递依赖: " + jars);
        } finally {
            if (old == null) {
                System.clearProperty("codegraph.m2.repo");
            } else {
                System.setProperty("codegraph.m2.repo", old);
            }
        }
    }

    @Test
    void solverInputsKeepMoreThan64InferredJars() throws Exception {
        // 回归：ClasspathInference 可推断到 400 个 jar，但 SolverContext 曾截断到 64，导致依赖多的仓库缺 classpath
        Path m2 = tmp.resolve("m2-many");
        Path repo = tmp.resolve("many-deps");
        Path src = Files.createDirectories(repo.resolve("src/main/java/demo"));
        Path app = src.resolve("App.java");
        Files.writeString(app, "package demo;\npublic class App { }\n", StandardCharsets.UTF_8);
        StringBuilder deps = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            fakeJar(m2, "org.example", "lib" + i, "1.0", null);
            deps.append("  <dependency><groupId>org.example</groupId><artifactId>lib").append(i)
                    .append("</artifactId><version>1.0</version></dependency>\n");
        }
        Files.writeString(repo.resolve("pom.xml"),
                "<project><modelVersion>4.0.0</modelVersion><groupId>demo</groupId><artifactId>app</artifactId>"
                        + "<version>1.0</version><dependencies>\n" + deps + "</dependencies></project>",
                StandardCharsets.UTF_8);
        String old = System.getProperty("codegraph.m2.repo");
        try {
            System.setProperty("codegraph.m2.repo", m2.toString());
            SolverContext.Inputs in = SolverContext.prepareInputs(repo, List.of(app), List.of());
            assertEquals(80, in.jars().size(), "Solver 输入不应把推断出的 jar 截断到旧上限 64: " + in.jars().size());
            assertEquals(80, in.classpathEntries().size(), in.toString());
        } finally {
            if (old == null) {
                System.clearProperty("codegraph.m2.repo");
            } else {
                System.setProperty("codegraph.m2.repo", old);
            }
        }
    }

    @Test
    void gradleSubprojectDependenciesAreInferred() throws Exception {
        // 回归：parseGradles 曾只读根目录 build.gradle，多模块 Gradle 仓库子模块的依赖全部丢失
        Path repoDir = tmp.resolve("gradle-multi");
        Files.createDirectories(repoDir.resolve("app"));
        Files.createDirectories(repoDir.resolve("build/tmp"));
        Files.writeString(repoDir.resolve("settings.gradle"), "include 'app'\n", StandardCharsets.UTF_8);
        Files.writeString(repoDir.resolve("app/build.gradle"), """
                dependencies {
                    implementation 'com.thirdparty:delta:1.0.0'
                }
                """, StandardCharsets.UTF_8);
        // 构建产物目录里的 build.gradle 不应被当成模块依赖
        Files.writeString(repoDir.resolve("build/tmp/build.gradle"), """
                dependencies {
                    implementation 'com.thirdparty:ghost:9.9.9'
                }
                """, StandardCharsets.UTF_8);

        Path m2 = tmp.resolve("m2-gradle");
        Path delta = fakeJar(m2, "com.thirdparty", "delta", "1.0.0", null);
        Path ghost = fakeJar(m2, "com.thirdparty", "ghost", "9.9.9", null);

        String old = System.getProperty("codegraph.m2.repo");
        try {
            System.setProperty("codegraph.m2.repo", m2.toString());
            List<Path> jars = ClasspathInference.infer(repoDir);
            assertTrue(jars.contains(delta), "应推断出子模块 build.gradle 的依赖: " + jars);
            assertFalse(jars.contains(ghost), "build/ 下的 build.gradle 不应被扫描: " + jars);
        } finally {
            if (old == null) {
                System.clearProperty("codegraph.m2.repo");
            } else {
                System.setProperty("codegraph.m2.repo", old);
            }
        }
    }

    @Test
    void gradleMapNotationDependenciesAreInferred() throws Exception {
        // 回归：Gradle Groovy map 写法（group/name|module/version）此前不被 GRADLE_DEP 识别
        Path repoDir = tmp.resolve("gradle-map");
        Files.createDirectories(repoDir);
        Files.writeString(repoDir.resolve("build.gradle"), """
                dependencies {
                    implementation group: 'com.thirdparty', name: 'delta', version: '1.0.0'
                    testImplementation group: 'com.thirdparty', module: 'gamma', version: '1.0.0'
                }
                """, StandardCharsets.UTF_8);
        Path m2 = tmp.resolve("m2-gradle-map");
        Path delta = fakeJar(m2, "com.thirdparty", "delta", "1.0.0", null);
        Path gamma = fakeJar(m2, "com.thirdparty", "gamma", "1.0.0", null);
        String old = System.getProperty("codegraph.m2.repo");
        try {
            System.setProperty("codegraph.m2.repo", m2.toString());
            List<Path> jars = ClasspathInference.infer(repoDir);
            assertTrue(jars.contains(delta), "应识别 group/name/version 写法: " + jars);
            assertTrue(jars.contains(gamma), "应识别 group/module/version 写法: " + jars);
        } finally {
            if (old == null) {
                System.clearProperty("codegraph.m2.repo");
            } else {
                System.setProperty("codegraph.m2.repo", old);
            }
        }
    }

    @Test
    void longHeaderDoesNotMisdetectSourceRoot() throws Exception {
        // 回归：readPackage 曾只读前 4KB，长版权/生成注释后的 package 读不到 → 源码根被误判为包目录
        Path repo = tmp.resolve("long-header");
        Path pkgDir = Files.createDirectories(repo.resolve("src/main/java/demo"));
        Path f = pkgDir.resolve("Big.java");
        String header = "/*\n" + " * license line\n".repeat(400) + " */\n";
        assertTrue(header.length() > 4096, "测试前置：注释头需超过旧 4KB 上限");
        Files.writeString(f, header + "package demo;\npublic class Big { }\n", StandardCharsets.UTF_8);

        SolverContext.Inputs in = SolverContext.prepareInputs(repo, List.of(f), List.of());
        Path expected = repo.resolve("src/main/java").toAbsolutePath().normalize();
        assertEquals(List.of(expected), in.sourceRoots(), "源码根应为 src/main/java，而不是包目录: " + in.sourceRoots());
    }

    @Test
    void largePomIsParsedInsteadOfTruncated() throws Exception {
        // 回归：pom 超过旧 512KB 上限时被 substring 截断 → XML 非法 → 整个 pom 的依赖静默丢失
        Path repo = tmp.resolve("big-pom");
        Files.createDirectories(repo);
        String pad = "<!-- " + "x".repeat(600_000) + " -->\n";
        String pom = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<project>\n"
                + "<modelVersion>4.0.0</modelVersion>\n<groupId>com.demo</groupId><artifactId>app</artifactId><version>1.0</version>\n"
                + pad + pad + pad
                + "<dependencies><dependency><groupId>com.thirdparty</groupId><artifactId>delta</artifactId>"
                + "<version>1.0.0</version></dependency></dependencies>\n</project>\n";
        assertTrue(pom.length() > 512 * 1024, "测试前置：pom 需超过旧 512KB 上限");
        Files.writeString(repo.resolve("pom.xml"), pom, StandardCharsets.UTF_8);
        Path m2 = tmp.resolve("m2-big-pom");
        Path delta = fakeJar(m2, "com.thirdparty", "delta", "1.0.0", null);
        String old = System.getProperty("codegraph.m2.repo");
        try {
            System.setProperty("codegraph.m2.repo", m2.toString());
            List<Path> jars = ClasspathInference.infer(repo);
            assertTrue(jars.contains(delta), "大 pom 不应被截断后静默丢依赖: " + jars);
        } finally {
            if (old == null) {
                System.clearProperty("codegraph.m2.repo");
            } else {
                System.setProperty("codegraph.m2.repo", old);
            }
        }
    }

    @Test
    void pomWithUtf8BomIsParsed() throws Exception {
        // 回归：带 UTF-8 BOM 的 pom 曾让 XML 解析报 Content is not allowed in prolog，依赖全部丢失
        Path pom = tmp.resolve("bom-pom.xml");
        String xml = "\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<project>\n"
                + "<modelVersion>4.0.0</modelVersion>\n<groupId>com.demo</groupId><artifactId>bom</artifactId><version>1.0</version>\n"
                + "<dependencies><dependency><groupId>com.thirdparty</groupId><artifactId>delta</artifactId>"
                + "<version>1.0.0</version></dependency></dependencies>\n</project>\n";
        Files.writeString(pom, xml, StandardCharsets.UTF_8);
        List<Coordinate> deps = ClasspathInference.parsePom(pom);
        assertEquals(List.of("com.thirdparty:delta:1.0.0:null"),
                deps.stream().map(ClasspathInferenceTest::id).toList(), deps.toString());
    }

    private static Path fakePom(Path m2, String group, String artifact, String version, String xml) throws IOException {
        Path pom = m2.resolve(group.replace('.', '/')).resolve(artifact).resolve(version)
                .resolve(artifact + "-" + version + ".pom");
        Files.createDirectories(pom.getParent());
        Files.writeString(pom, xml, StandardCharsets.UTF_8);
        return pom;
    }

    private static String id(Coordinate c) {
        return c.groupId() + ":" + c.artifactId() + ":" + c.version() + ":" + c.classifier();
    }

    @Test
    void bomAndGbkPomsResolveDependencies() throws Exception {
        // 回归（v0.8.33）：readPomText 此前固定 UTF-8 读 pom，UTF-8 BOM 虽剥离但 GBK pom 抛 MalformedInputException
        Path repoDir = tmp.resolve("bom-gbk-pom");
        Files.createDirectories(repoDir);
        Path m2 = tmp.resolve("bom-gbk-m2");
        Path alpha = fakeJar(m2, "com.tp", "alpha", "1.0", null);
        Path beta = fakeJar(m2, "com.tp", "beta", "2.0", null);
        Files.writeString(repoDir.resolve("pom.xml"), "\uFEFF<project>\n  <modelVersion>4.0.0</modelVersion>\n"
                + "  <groupId>demo</groupId><artifactId>app</artifactId><version>1.0</version>\n"
                + "  <dependencies><dependency><groupId>com.tp</groupId><artifactId>alpha</artifactId>"
                + "<version>1.0</version></dependency></dependencies>\n</project>\n", StandardCharsets.UTF_8);
        Path sub = repoDir.resolve("sub/pom.xml");
        Files.createDirectories(sub.getParent());
        Files.write(sub, ("<project>\n  <modelVersion>4.0.0</modelVersion>\n"
                + "  <groupId>demo</groupId><artifactId>sub</artifactId><version>1.0</version>\n"
                + "  <!-- 中文注释：GBK 编码 -->\n"
                + "  <dependencies><dependency><groupId>com.tp</groupId><artifactId>beta</artifactId>"
                + "<version>2.0</version></dependency></dependencies>\n</project>\n")
                .getBytes(java.nio.charset.Charset.forName("GBK")));
        String old = System.getProperty("codegraph.m2.repo");
        try {
            System.setProperty("codegraph.m2.repo", m2.toString());
            List<Path> jars = ClasspathInference.infer(repoDir);
            assertTrue(jars.contains(alpha) && jars.contains(beta), jars.toString());
        } finally {
            if (old == null) {
                System.clearProperty("codegraph.m2.repo");
            } else {
                System.setProperty("codegraph.m2.repo", old);
            }
        }
    }

    private static Path fakeJar(Path m2, String group, String artifact, String version, String classifier) throws IOException {
        Path jar = m2.resolve(group.replace('.', '/')).resolve(artifact).resolve(version)
                .resolve(artifact + "-" + version + (classifier == null ? "" : "-" + classifier) + ".jar");
        Files.createDirectories(jar.getParent());
        Files.writeString(jar, "not-a-real-jar-for-path-resolution-test", StandardCharsets.UTF_8);
        return jar.toAbsolutePath().normalize();
    }
}
