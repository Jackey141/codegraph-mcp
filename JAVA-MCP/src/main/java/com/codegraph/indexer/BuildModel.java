package com.codegraph.indexer;

import com.codegraph.model.BuildModule;
import com.codegraph.model.ModuleDep;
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
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * P1-3 构建模型：扫描仓库的 Maven 多模块（{@code pom.xml} 的 {@code <modules>/<module>} 与模块间
 * {@code <dependency>}）与 Gradle（{@code settings.gradle(.kts)} 的 {@code include} 与
 * {@code project(':x')} 依赖），产出模块清单与模块依赖边（写入图谱库 modules / module_deps 表）。
 *
 * <p>只做静态解析、不执行构建工具；XML 解析禁用 DOCTYPE 与外部实体（防 XXE）；单模块仓库
 * （只有根 pom）也记一个根模块。无法解析的文件跳过，不影响索引。
 */
public final class BuildModel {

    private static final Logger log = LoggerFactory.getLogger(BuildModel.class);

    private static final int MAX_DEPTH = 8;
    private static final int MAX_FILES = 1024;
    private static final Pattern INCLUDE = Pattern.compile("(?m)^\\s*include\\s*\\(?\\s*(['\"])([^'\"]+)\\1");
    private static final Pattern PROJECT_DEP = Pattern.compile("project\\s*\\(\\s*(['\"])([^'\"]+)\\1\\s*\\)");
    private static final Pattern INCLUDE_MULTI = Pattern.compile("['\"]:?([\\w.:-]+)['\"]");

    private BuildModel() {
    }

    public record Model(List<BuildModule> modules, List<ModuleDep> deps) {
        public static final Model EMPTY = new Model(List.of(), List.of());
    }

    public static Model scan(Path repoRoot) {
        try {
            Path root = repoRoot.toAbsolutePath().normalize();
            List<Path> poms = findFiles(root, "pom.xml");
            List<Path> gradleSettings = new ArrayList<>();
            List<Path> gradleBuilds = new ArrayList<>();
            for (Path p : findFilesMatching(root, name -> name.equals("settings.gradle") || name.equals("settings.gradle.kts"))) {
                gradleSettings.add(p);
            }
            for (Path p : findFilesMatching(root, name -> name.equals("build.gradle") || name.equals("build.gradle.kts"))) {
                gradleBuilds.add(p);
            }
            if (poms.isEmpty() && gradleSettings.isEmpty() && gradleBuilds.isEmpty()) {
                return Model.EMPTY;
            }
            return new Builder(root).build(poms, gradleSettings, gradleBuilds);
        } catch (RuntimeException e) {
            log.debug("构建模型扫描失败: {}", e.toString());
            return Model.EMPTY;
        }
    }

    private static List<Path> findFiles(Path root, String fileName) {
        return findFilesMatching(root, name -> name.equals(fileName));
    }

    private static List<Path> findFilesMatching(Path root, java.util.function.Predicate<String> nameMatch) {
        List<Path> out = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root, MAX_DEPTH)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> nameMatch.test(p.getFileName().toString()))
                    .filter(p -> {
                        String rel = root.relativize(p).toString().replace('\\', '/');
                        return !rel.contains("/target/") && !rel.contains("/build/") && !rel.contains("node_modules/")
                                && !rel.startsWith("target/") && !rel.startsWith("build/");
                    })
                    .sorted()
                    .limit(MAX_FILES)
                    .forEach(out::add);
        } catch (Exception e) {
            log.debug("扫描构建文件失败: {}", e.toString());
        }
        return out;
    }

    private static final class Builder {
        final Path root;
        final Map<String, BuildModule> modules = new LinkedHashMap<>();
        final Map<String, String> artifactToId = new LinkedHashMap<>();
        final List<ModuleDep> deps = new ArrayList<>();

        Builder(Path root) {
            this.root = root;
        }

        Model build(List<Path> poms, List<Path> gradleSettings, List<Path> gradleBuilds) {
            // ---- Maven
            Map<Path, Element> pomDocs = new LinkedHashMap<>();
            for (Path pom : poms) {
                try {
                    Element el = parseXmlSafely(com.codegraph.util.Text.stripBom(com.codegraph.util.Text.read(pom))).getDocumentElement();
                    pomDocs.put(pom, el);
                    String dir = relDir(pom.getParent());
                    String artifactId = firstNonBlank(childText(el, "artifactId"), dir.equals(".") ? "root" : dir.substring(dir.lastIndexOf('/') + 1));
                    String groupId = firstNonBlank(childText(el, "groupId"), parentText(el, "groupId"));
                    String version = firstNonBlank(childText(el, "version"), parentText(el, "version"));
                    String packaging = firstNonBlank(childText(el, "packaging"), "jar");
                    String id = dir;
                    modules.put(id, new BuildModule(id, "maven", artifactId, dir, groupId, version, packaging));
                    artifactToId.put(artifactId, id);
                    // 模块声明（<modules><module>child</module>）
                    Element mods = child(el, "modules");
                    if (mods != null) {
                        for (Element m : children(mods, "module")) {
                            String modPath = normalize(root.resolve(dir.equals(".") ? "." : dir).resolve(m.getTextContent().trim()));
                            if (!modules.containsKey(modPath)) {
                                // 预先占位，真实 pom 解析后覆盖
                                String n = modPath.contains("/") ? modPath.substring(modPath.lastIndexOf('/') + 1) : modPath;
                                modules.put(modPath, new BuildModule(modPath, "maven", n, modPath, groupId, version, "jar"));
                            }
                        }
                    }
                } catch (Exception e) {
                    log.debug("忽略无法解析的 pom {}: {}", pom, e.toString());
                }
            }
            for (Map.Entry<Path, Element> e : pomDocs.entrySet()) {
                String from = relDir(e.getKey().getParent());
                Element depsEl = child(e.getValue(), "dependencies");
                if (depsEl == null) {
                    continue;
                }
                for (Element d : children(depsEl, "dependency")) {
                    String aid = childText(d, "artifactId");
                    String scope = firstNonBlank(childText(d, "scope"), "compile");
                    String to = artifactToId.get(aid);
                    if (to != null && !to.equals(from)) {
                        addDep(from, to, scope);
                    }
                }
            }
            // pom 中声明但没找到 pom 文件的模块：移除占位（避免假模块）
            for (String id : new ArrayList<>(modules.keySet())) {
                boolean declared = modules.get(id).kind().equals("maven");
                if (declared) {
                    boolean hasPom = pomDocs.keySet().stream().anyMatch(p -> relDir(p.getParent()).equals(id));
                    if (!hasPom) {
                        modules.remove(id);
                        artifactToId.values().removeIf(id::equals);
                    }
                }
            }

            // ---- Gradle
            for (Path settings : gradleSettings) {
                Path base = settings.getParent();
                String text;
                try {
                    text = com.codegraph.util.Text.stripBom(com.codegraph.util.Text.read(settings));
                } catch (Exception ex) {
                    continue;
                }
                // include ':app', ':core' 可能单行多个 include
                for (String line : text.split("\\R")) {
                    String trimmed = line.trim();
                    if (!trimmed.startsWith("include")) {
                        continue;
                    }
                    Matcher mm = INCLUDE_MULTI.matcher(trimmed);
                    while (mm.find()) {
                        String proj = mm.group(1);
                        if (proj.isBlank() || proj.equals("include")) {
                            continue;
                        }
                        String rel = normalize(base.resolve(proj.replace(':', '/').replaceFirst("^/", "")));
                        if (!modules.containsKey(rel)) {
                            String n = proj.startsWith(":") ? proj : ":" + proj;
                            modules.put(rel, new BuildModule(rel, "gradle", n, rel, null, null, "jar"));
                        }
                    }
                }
            }
            Map<String, String> gradleNameToId = new LinkedHashMap<>();
            for (BuildModule m : modules.values()) {
                if (m.kind().equals("gradle")) {
                    gradleNameToId.put(m.name().replaceFirst("^:", "").replace(':', '/'), m.id());
                    gradleNameToId.put(m.name(), m.id());
                }
            }
            for (Path b : gradleBuilds) {
                String from = relDir(b.getParent());
                if (!modules.containsKey(from)) {
                    // 没有 settings 声明时也把有 build.gradle 的目录记为模块
                    String n = ":" + from.replace('/', ':');
                    modules.put(from, new BuildModule(from, "gradle", n, from, null, null, "jar"));
                }
                String text;
                try {
                    text = com.codegraph.util.Text.stripBom(com.codegraph.util.Text.read(b));
                } catch (Exception ex) {
                    continue;
                }
                Matcher pm = PROJECT_DEP.matcher(text);
                while (pm.find()) {
                    String target = pm.group(2);
                    String to = gradleNameToId.get(target);
                    if (to == null) {
                        to = gradleNameToId.get(target.replaceFirst("^:", "").replace(':', '/'));
                    }
                    if (to != null && !to.equals(from)) {
                        addDep(from, to, "implementation");
                    }
                }
            }
            // 去重并排序，保证输出稳定
            List<BuildModule> mods = new ArrayList<>(modules.values());
            mods.sort((a, b) -> a.id().compareTo(b.id()));
            List<ModuleDep> uniq = new ArrayList<>(new java.util.LinkedHashSet<>(deps));
            uniq.sort((a, b) -> {
                int c = a.fromId().compareTo(b.fromId());
                return c != 0 ? c : a.toId().compareTo(b.toId());
            });
            return new Model(mods, uniq);
        }

        void addDep(String from, String to, String scope) {
            deps.add(new ModuleDep(from, to, scope));
        }

        String relDir(Path dir) {
            String rel = root.relativize(dir.toAbsolutePath().normalize()).toString().replace('\\', '/');
            return rel.isEmpty() ? "." : rel;
        }

        String normalize(Path p) {
            Path abs = p.toAbsolutePath().normalize();
            if (!abs.startsWith(root)) {
                return abs.toString().replace('\\', '/');
            }
            String rel = root.relativize(abs).toString().replace('\\', '/');
            return rel.isEmpty() ? "." : rel;
        }
    }

    // ------------------------------------------------------------------ XML 工具

    static Document parseXmlSafely(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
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
        return b.parse(new InputSource(new StringReader(xml)));
    }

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

    private static String childText(Element parent, String name) {
        Element c = child(parent, name);
        return c == null ? null : c.getTextContent().trim();
    }

    private static String parentText(Element el, String name) {
        return childText(child(el, "parent"), name);
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }
}
