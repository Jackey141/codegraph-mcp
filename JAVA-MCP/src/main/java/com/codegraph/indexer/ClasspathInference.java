package com.codegraph.indexer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * classpath 自动推断（P1 精度层的辅助）：让 Symbol Solver 能解析仓库依赖的外部类型，
 * 从而把「接收者是外部库但返回值/参数回到仓库内」的链式调用也解析到声明级。
 *
 * <p>支持的来源（都是「尽力而为、只读、失败静默跳过」）：
 * <ul>
 *   <li>Maven：仓库内（深度 ≤ 3、跳过 target/）的 {@code pom.xml} 直接依赖
 *       （读取 parent 继承的 groupId/version、{@code <properties>} 占位符、{@code <dependencyManagement>} 版本），
 *       到本地 Maven 仓库找 {@code <g>/<a>/<v>/<a>-<v>[-classifier].jar}；</li>
 *   <li>Gradle：仓库内（深度 ≤ 8、跳过 build/target/node_modules/.git/.gradle）所有子模块的
 *       {@code build.gradle} / {@code build.gradle.kts} 里的 {@code implementation/api/testImplementation/... 'g:a:v'} 字符串坐标；</li>
 *   <li>本地仓库：系统属性 {@code codegraph.m2.repo} / 环境变量 {@code CODEGRAPH_M2_REPOSITORY}
 *       （可多个，按系统路径分隔符或 ';' 分隔）→ {@code ~/.m2/repository}。</li>
 * </ul>
 *
 * <p>传递依赖：对每个已定位到的 jar，读取本地仓库中同目录的 {@code <a>-<v>.pom}
 * （附带解析其 parent 链上的 properties 与 dependencyManagement），把 compile/runtime 且非 optional 的
 * 依赖加入队列做广度优先展开（深度 ≤ 8、坐标数上限 1500）；读不到 pom 的直接依赖仍保留。
 * 不执行 Maven/Gradle；缺的 jar 静默跳过。
 * 显式 {@code --classpath} 仍然有效并优先于自动推断的结果（合并加入）。
 */
public final class ClasspathInference {

    private static final Logger log = LoggerFactory.getLogger(ClasspathInference.class);

    private static final int MAX_POMS = 1024;
    private static final int MAX_JARS = 400;
    /** 单个 pom 读取上限：超过视为异常文件跳过（不再截断——截断后的 XML 非法，会静默丢掉整个 pom 的依赖）。 */
    private static final int MAX_POM_BYTES = 32 * 1024 * 1024;
    private static final int MAX_DEPTH = 8;
    private static final int MAX_COORDS = 1500;

    private static final Pattern GRADLE_DEP = Pattern.compile(
            "(?m)^\\s*(?:implementation|api|compileOnly|runtimeOnly|testImplementation|testCompileOnly|testRuntimeOnly|annotationProcessor|kapt)"
                    + "\\s*\\(?\\s*['\"]([^'\"\\s:]+):([^'\"\\s:]+):([^'\"\\s]+)['\"]");
    /** Gradle Groovy map 写法：{@code implementation group: 'g', name: 'a', version: 'v'}（name 也可写 module）。 */
    private static final Pattern GRADLE_MAP_DEP = Pattern.compile(
            "(?m)^\\s*(?:implementation|api|compileOnly|runtimeOnly|testImplementation|testCompileOnly|testRuntimeOnly|annotationProcessor|kapt)"
                    + "\\s*\\(?\\s*group\\s*:\\s*['\"]([^'\"]+)['\"]\\s*,\\s*(?:name|module)\\s*:\\s*['\"]([^'\"]+)['\"]"
                    + "\\s*,\\s*version\\s*:\\s*['\"]([^'\"]+)['\"]");

    private ClasspathInference() {
    }

    /** 推断仓库依赖的 jar（已去重、已排序、只含存在的文件）。任何异常都吞掉并返回已找到的部分。 */
    public static List<Path> infer(Path repoRoot) {
        Set<Path> out = new LinkedHashSet<>();
        try {
            List<Path> repos = localRepos();
            if (repos.isEmpty()) {
                return List.of();
            }
            List<Coordinate> direct = new ArrayList<>();
            direct.addAll(parsePoms(repoRoot));
            direct.addAll(parseGradles(repoRoot));
            // 广度优先展开传递依赖：直接依赖 depth=0；每个已定位到 jar 的依赖读取其发布 pom 再展开一层
            java.util.ArrayDeque<Pending> queue = new java.util.ArrayDeque<>();
            Set<Coordinate> seen = new LinkedHashSet<>();
            for (Coordinate c : direct) {
                if (seen.add(c)) {
                    queue.add(new Pending(c, 0));
                }
            }
            while (!queue.isEmpty() && out.size() < MAX_JARS) {
                Pending p = queue.poll();
                Coordinate c = p.coord();
                Path jar = locateJar(c, repos);
                if (jar == null) {
                    continue;
                }
                out.add(jar);
                if (p.depth() >= MAX_DEPTH || seen.size() >= MAX_COORDS) {
                    continue;
                }
                Path pom = locatePom(c, repos);
                if (pom == null) {
                    continue;
                }
                List<Coordinate> next;
                try {
                    next = parsePomDocument(pom, repos, true);
                } catch (Exception e) {
                    log.debug("解析传递依赖 pom {} 失败（忽略）: {}", pom, e.toString());
                    continue;
                }
                for (Coordinate d : next) {
                    if (seen.size() >= MAX_COORDS) {
                        break;
                    }
                    if (seen.add(d)) {
                        queue.add(new Pending(d, p.depth() + 1));
                    }
                }
            }
            if (!queue.isEmpty()) {
                log.warn("自动推断的 classpath jar 超过 {} 个，仅取前 {} 个；其余请用 --classpath 显式指定", MAX_JARS, MAX_JARS);
            }
        } catch (Exception e) {
            log.debug("classpath 自动推断失败（忽略）: {}", e.toString());
        }
        List<Path> list = new ArrayList<>(out);
        list.sort(Path::compareTo);
        return list;
    }

    // ------------------------------------------------------------------ Maven

    private static List<Coordinate> parsePoms(Path repoRoot) {
        List<Coordinate> out = new ArrayList<>();
        List<Path> poms = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(repoRoot, MAX_DEPTH)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().equals("pom.xml"))
                    .filter(p -> {
                        Path rel = repoRoot.relativize(p);
                        for (int i = 0; i < rel.getNameCount(); i++) {
                            String seg = rel.getName(i).toString();
                            if (seg.equals("target") || seg.equals("node_modules") || seg.equals(".git")) {
                                return false;
                            }
                        }
                        return true;
                    })
                    .sorted()
                    .limit(MAX_POMS)
                    .forEach(poms::add);
        } catch (IOException | RuntimeException e) {
            log.debug("扫描 pom.xml 失败: {}", e.toString());
        }
        for (Path pom : poms) {
            try {
                out.addAll(parsePomDocument(pom, localRepos(), false));
            } catch (Exception e) {
                log.debug("解析 {} 失败（忽略该 pom）: {}", pom, e.toString());
            }
        }
        return out;
    }

    /** 解析单个 pom 的直接依赖（解析 parent 继承、properties 占位符与 dependencyManagement 版本）。 */
    static List<Coordinate> parsePom(Path pomFile) throws Exception {
        return parsePomDocument(pomFile, List.of(), false);
    }

    /**
     * 解析 pom 的依赖；transitive=true 时只取 compile/runtime（跳过 test/provided/system 与 optional），
     * 并解析 parent 链上的 properties / dependencyManagement（parent 需在本地仓库中可读）。
     */
    static List<Coordinate> parsePomDocument(Path pomFile, List<Path> repos, boolean transitive) throws Exception {
        String xml = readPomText(pomFile);
        if (xml.length() > MAX_POM_BYTES) {
            log.warn("pom 超过 {} 字节上限，跳过解析: {}", MAX_POM_BYTES, pomFile);
            return List.of();
        }
        Element project = parseXmlSafely(xml);
        if (project == null) {
            return List.of();
        }
        PomCtx ctx = loadPomCtx(pomFile, xml, repos, 0);
        Map<String, String> props = ctx.props();
        Map<String, String> managed = ctx.managed();

        List<Coordinate> out = new ArrayList<>();
        Element depsEl = child(project, "dependencies");
        if (depsEl == null) {
            return out;
        }
        for (Element d : children(depsEl, "dependency")) {
            String scope = firstNonBlank(text(d, "scope"), "compile");
            if ("system".equals(scope)) {
                continue; // system 依赖用 systemPath，不走仓库坐标
            }
            if ("true".equalsIgnoreCase(firstNonBlank(text(d, "optional"), "false"))) {
                continue;
            }
            if (transitive && ("test".equals(scope) || "provided".equals(scope))) {
                continue;
            }
            String g = resolveProps(text(d, "groupId"), props);
            String a = resolveProps(text(d, "artifactId"), props);
            String v = resolveProps(text(d, "version"), props);
            if (v == null && g != null && a != null) {
                String mv = managed.get(g + ":" + a);
                v = mv == null ? null : resolveProps(mv, props);
            }
            String classifier = resolveProps(text(d, "classifier"), props);
            if (g == null || a == null || v == null
                    || g.contains("${") || a.contains("${") || v.contains("${")) {
                continue;
            }
            out.add(new Coordinate(g, a, v, classifier, scope));
        }
        return out;
    }

    private record PomCtx(Map<String, String> props, Map<String, String> managed) {
    }

    /** 读取 pom 的 properties / dependencyManagement，并沿 parent 链向上合并（子级优先）。 */
    private static PomCtx loadPomCtx(Path pomFile, String xml, List<Path> repos, int depth) throws Exception {
        Element project = parseXmlSafely(xml);
        if (project == null) {
            return new PomCtx(Map.of(), Map.of());
        }
        Map<String, String> props = new LinkedHashMap<>();
        Element parent = child(project, "parent");
        String parentGroup = parent == null ? null : text(parent, "groupId");
        String parentArtifact = parent == null ? null : text(parent, "artifactId");
        String parentVersion = parent == null ? null : text(parent, "version");
        Element propsEl = child(project, "properties");
        if (propsEl != null) {
            NodeList nl = propsEl.getChildNodes();
            for (int i = 0; i < nl.getLength(); i++) {
                Node n = nl.item(i);
                if (n instanceof Element e) {
                    props.put(e.getTagName().trim(), e.getTextContent().trim());
                }
            }
        }
        String group = firstNonBlank(text(project, "groupId"), parentGroup, "");
        String version = firstNonBlank(text(project, "version"), parentVersion, "");
        if (parentGroup != null) {
            props.putIfAbsent("project.parent.groupId", parentGroup);
        }
        if (parentVersion != null) {
            props.putIfAbsent("project.parent.version", parentVersion);
        }
        props.put("project.groupId", group);
        props.put("project.version", version);
        props.put("pom.groupId", group);
        props.put("pom.version", version);
        props.putIfAbsent("project.basedir", pomFile.getParent() == null ? "" : pomFile.getParent().toString());

        Map<String, String> managed = new LinkedHashMap<>();
        // parent 链：先拿父级（子级后写覆盖，前面的 putIfAbsent 保证子级优先）
        if (parentGroup != null && parentArtifact != null && parentVersion != null
                && depth < 5 && !repos.isEmpty()
                && !parentGroup.contains("${") && !parentArtifact.contains("${") && !parentVersion.contains("${")) {
            Path parentPom = locatePom(new Coordinate(parentGroup.trim(), parentArtifact.trim(), parentVersion.trim(), null, "compile"), repos);
            if (parentPom != null) {
                try {
                    String pxml = readPomText(parentPom);
                    if (pxml.length() > MAX_POM_BYTES) {
                        log.warn("parent pom 超过 {} 字节上限，跳过解析: {}", MAX_POM_BYTES, parentPom);
                    } else {
                        PomCtx pc = loadPomCtx(parentPom, pxml, repos, depth + 1);
                        for (Map.Entry<String, String> e : pc.props().entrySet()) {
                            props.putIfAbsent(e.getKey(), e.getValue());
                        }
                        for (Map.Entry<String, String> e : pc.managed().entrySet()) {
                            managed.putIfAbsent(e.getKey(), e.getValue());
                        }
                    }
                } catch (Exception e) {
                    log.debug("解析 parent pom {} 失败（忽略）: {}", parentPom, e.toString());
                }
            }
        }
        // dependencyManagement 版本表（子级自身声明优先）
        Element dm = child(project, "dependencyManagement");
        if (dm != null) {
            Element dmDeps = child(dm, "dependencies");
            if (dmDeps != null) {
                for (Element d : children(dmDeps, "dependency")) {
                    String g = resolveProps(text(d, "groupId"), props);
                    String a = resolveProps(text(d, "artifactId"), props);
                    String v = resolveProps(text(d, "version"), props);
                    if (g != null && a != null && v != null) {
                        managed.put(g + ":" + a, v);
                    }
                }
            }
        }
        return new PomCtx(props, managed);
    }

    private record Pending(Coordinate coord, int depth) {
    }

    /** 读取构建文件文本并去掉 UTF-8 BOM（带 BOM 的 pom 会让 XML 解析报「Content is not allowed in prolog」）。 */
    private static String readPomText(Path file) throws IOException {
        String xml = Files.readString(file, StandardCharsets.UTF_8);
        if (!xml.isEmpty() && xml.charAt(0) == '\uFEFF') {
            xml = xml.substring(1);
        }
        return xml;
    }

    private static Element parseXmlSafely(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        // 防 XXE / 外部实体：不解析 DOCTYPE、不加载外部 DTD/实体
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setFeature("http://xml.org/sax/features/external-general-entities", false);
        f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        f.setXIncludeAware(false);
        f.setExpandEntityReferences(false);
        f.setNamespaceAware(false);
        DocumentBuilder b = f.newDocumentBuilder();
        b.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
        Document doc = b.parse(new InputSource(new StringReader(xml)));
        return doc.getDocumentElement();
    }

    private static String resolveProps(String value, Map<String, String> props) {
        if (value == null) {
            return null;
        }
        String v = value.trim();
        if (v.isEmpty()) {
            return null;
        }
        for (int round = 0; round < 10 && v.contains("${"); round++) {
            int s = v.indexOf("${");
            int e = v.indexOf('}', s + 2);
            if (e < 0) {
                break;
            }
            String key = v.substring(s + 2, e).trim();
            String rep = props.get(key);
            if (rep == null && key.startsWith("env.")) {
                rep = System.getenv(key.substring(4));
            }
            if (rep == null) {
                break; // 留待调用方识别为未解析
            }
            v = v.substring(0, s) + rep + v.substring(e + 1);
        }
        return v.trim();
    }

    // ------------------------------------------------------------------ Gradle

    private static List<Coordinate> parseGradles(Path repoRoot) {
        List<Coordinate> out = new ArrayList<>();
        // 与 Maven 的 parsePoms 对齐：递归扫描仓库内（深度 ≤ MAX_DEPTH、跳过构建产物目录）所有子模块的 build.gradle(.kts)，
        // 不能只读根目录的 build.gradle，否则多模块 Gradle 仓库的子模块依赖全部丢失
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(repoRoot, MAX_DEPTH)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> {
                        String n = p.getFileName().toString();
                        return n.equals("build.gradle") || n.equals("build.gradle.kts");
                    })
                    .filter(p -> {
                        Path rel = repoRoot.relativize(p);
                        for (int i = 0; i < rel.getNameCount(); i++) {
                            String seg = rel.getName(i).toString();
                            if (seg.equals("build") || seg.equals("target") || seg.equals("node_modules")
                                    || seg.equals(".git") || seg.equals(".gradle")) {
                                return false;
                            }
                        }
                        return true;
                    })
                    .sorted()
                    .limit(MAX_POMS)
                    .forEach(files::add);
        } catch (IOException | RuntimeException e) {
            log.debug("扫描 gradle 构建文件失败: {}", e.toString());
        }
        for (Path f : files) {
            try {
                String text = readPomText(f);
                for (Pattern pat : List.of(GRADLE_DEP, GRADLE_MAP_DEP)) {
                    Matcher m = pat.matcher(text);
                    while (m.find()) {
                        String g = resolveProps(m.group(1), Map.of());
                        String a = resolveProps(m.group(2), Map.of());
                        String v = resolveProps(m.group(3), Map.of());
                        if (g == null || a == null || v == null
                                || g.contains("$") || a.contains("$") || v.contains("$")) {
                            continue;
                        }
                        out.add(new Coordinate(g, a, v, null, "gradle"));
                    }
                }
            } catch (IOException | RuntimeException e) {
                log.debug("解析 {} 失败（忽略）: {}", f, e.toString());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ 本地仓库与定位

    /** 本地 Maven 仓库候选：系统属性 codegraph.m2.repo → 环境变量 CODEGRAPH_M2_REPOSITORY → ~/.m2/repository。 */
    static List<Path> localRepos() {
        LinkedHashSet<Path> repos = new LinkedHashSet<>();
        addRepoList(repos, System.getProperty("codegraph.m2.repo"));
        addRepoList(repos, System.getenv("CODEGRAPH_M2_REPOSITORY"));
        String home = System.getProperty("user.home");
        if (home != null && !home.isBlank()) {
            Path def = Path.of(home, ".m2", "repository");
            if (Files.isDirectory(def)) {
                repos.add(def.toAbsolutePath().normalize());
            }
        }
        List<Path> out = new ArrayList<>();
        for (Path p : repos) {
            if (Files.isDirectory(p)) {
                out.add(p);
            }
        }
        return out;
    }

    private static void addRepoList(Set<Path> repos, String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        for (String part : raw.split(Pattern.quote(java.io.File.pathSeparator) + "|;")) {
            String s = part.trim();
            if (!s.isEmpty()) {
                repos.add(Path.of(s).toAbsolutePath().normalize());
            }
        }
    }

    static Path locateJar(Coordinate c, List<Path> repos) {
        return locateArtifact(c, repos, ".jar");
    }

    static Path locatePom(Coordinate c, List<Path> repos) {
        return locateArtifact(c, repos, ".pom");
    }

    private static Path locateArtifact(Coordinate c, List<Path> repos, String ext) {
        String artifact = c.artifactId() + "-" + c.version() + (c.classifier() == null ? "" : "-" + c.classifier()) + ext;
        String groupPath = c.groupId().replace('.', '/');
        for (Path repo : repos) {
            Path file = repo.resolve(groupPath).resolve(c.artifactId()).resolve(c.version()).resolve(artifact);
            if (Files.isRegularFile(file)) {
                return file.toAbsolutePath().normalize();
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ DOM 小工具

    private static Element child(Element parent, String name) {
        if (parent == null) {
            return null;
        }
        NodeList nl = parent.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            Node n = nl.item(i);
            if (n instanceof Element e && e.getTagName().equals(name)) {
                return e;
            }
        }
        return null;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> out = new ArrayList<>();
        if (parent == null) {
            return out;
        }
        NodeList nl = parent.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            Node n = nl.item(i);
            if (n instanceof Element e && e.getTagName().equals(name)) {
                out.add(e);
            }
        }
        return out;
    }

    private static String text(Element parent, String name) {
        Element e = child(parent, name);
        if (e == null) {
            return null;
        }
        String t = e.getTextContent();
        return t == null ? null : t.trim();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    /** 依赖坐标（Maven/Gradle 通用）。 */
    public record Coordinate(String groupId, String artifactId, String version, String classifier, String scope) {
        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Coordinate c)) {
                return false;
            }
            return groupId.equals(c.groupId) && artifactId.equals(c.artifactId) && version.equals(c.version)
                    && (classifier == null ? c.classifier == null : classifier.equals(c.classifier));
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(groupId, artifactId, version, classifier);
        }
    }
}
