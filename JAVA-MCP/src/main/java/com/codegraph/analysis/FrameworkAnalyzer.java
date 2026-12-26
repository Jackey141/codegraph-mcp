package com.codegraph.analysis;

import com.codegraph.model.AnnotationRecord;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.Symbol;
import com.codegraph.graph.GraphStore;
import com.codegraph.util.Json;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * P1-3 框架语义：从注解 + 符号 + 边推导 Spring 路由/组件依赖与 JPA 实体/仓库。
 * 只基于静态注解事实（不做运行时 bean 装配推断），输出供 {@code overview} / {@code report} 与 MCP 使用。
 */
public final class FrameworkAnalyzer {

    private static final Pattern STR = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern NAMED = Pattern.compile("(\\w+)\\s*=\\s*(\\{[^}]*\\}|\"(?:[^\"\\\\]|\\\\.)*\"|[^,)]+)");
    private static final Pattern REQUEST_METHOD = Pattern.compile("RequestMethod\\.(GET|POST|PUT|DELETE|PATCH|HEAD|OPTIONS)");

    private static final Set<String> STEREOTYPES = Set.of(
            "RestController", "Controller", "Service", "Repository", "Component", "Configuration",
            "ControllerAdvice", "RestControllerAdvice", "SpringBootApplication");
    private static final Map<String, String> MAPPING_HTTP = Map.of(
            "GetMapping", "GET", "PostMapping", "POST", "PutMapping", "PUT",
            "DeleteMapping", "DELETE", "PatchMapping", "PATCH");
    private static final Set<String> INJECT_ANN = Set.of("Autowired", "Inject", "Resource");

    private FrameworkAnalyzer() {
    }

    /**
     * 分析结果（JSON 友好）：
     * {@code routes[]} / {@code components[]} / {@code entities[]} / {@code repositories[]} 以及各自总数。
     */
    public static Map<String, Object> analyze(GraphStore store, int limit) {
        int lim = Math.max(1, limit);
        Map<String, List<AnnotationRecord>> anns = new LinkedHashMap<>();
        for (AnnotationRecord a : store.allAnnotations()) {
            anns.computeIfAbsent(a.symbolKey(), k -> new ArrayList<>()).add(a);
        }
        List<Symbol> all = store.allSymbols();
        Map<String, Symbol> byKey = new LinkedHashMap<>();
        Map<String, List<Symbol>> children = new LinkedHashMap<>();
        for (Symbol s : all) {
            byKey.put(s.key(), s);
            if (s.parentKey() != null) {
                children.computeIfAbsent(s.parentKey(), k -> new ArrayList<>()).add(s);
            }
        }

        List<Object> routes = new ArrayList<>();
        List<Object> components = new ArrayList<>();
        List<Object> entities = new ArrayList<>();
        int entityCount = 0;
        for (Symbol s : all) {
            if (!s.isType()) {
                continue;
            }
            List<AnnotationRecord> ta = anns.getOrDefault(s.key(), List.of());
            Set<String> tnames = names(ta);

            // ---- Spring 组件与注入
            String stereotype = null;
            for (String n : tnames) {
                if (STEREOTYPES.contains(n)) {
                    stereotype = n;
                    break;
                }
            }
            if (stereotype != null && components.size() < lim) {
                List<Object> deps = new ArrayList<>();
                for (Symbol c : children.getOrDefault(s.key(), List.of())) {
                    if (c.kind() != com.codegraph.model.SymbolKind.FIELD) {
                        continue;
                    }
                    Set<String> fa = names(anns.getOrDefault(c.key(), List.of()));
                    boolean injected = fa.stream().anyMatch(INJECT_ANN::contains);
                    if (injected) {
                        deps.add(Json.obj("field", c.name(), "type", c.returnType(), "via", "field"));
                    }
                }
                components.add(Json.obj("key", s.key(), "name", s.name(), "stereotype", stereotype,
                        "file", s.filePath(), "line", s.startLine(), "dependencies", deps));
            }

            // ---- Spring MVC 路由（@RestController/@Controller + 方法映射注解）
            if ("RestController".equals(stereotype) || "Controller".equals(stereotype)) {
                String prefix = firstPath(ta, "RequestMapping").orElse("");
                for (Symbol m : children.getOrDefault(s.key(), List.of())) {
                    if (m.kind() != com.codegraph.model.SymbolKind.METHOD) {
                        continue;
                    }
                    List<AnnotationRecord> ma = anns.getOrDefault(m.key(), List.of());
                    for (AnnotationRecord a : ma) {
                        String http = MAPPING_HTTP.get(a.name());
                        if (http == null && !a.name().equals("RequestMapping")) {
                            continue;
                        }
                        if (http == null) {
                            http = requestMethod(a.arguments());
                        }
                        for (String p : pathsOrRoot(a.arguments())) {
                            if (routes.size() < lim) {
                                routes.add(Json.obj("httpMethod", http, "path", joinPath(prefix, p),
                                        "handler", m.key(), "name", m.name(), "handlerType", s.name(),
                                        "file", m.filePath(), "line", m.startLine()));
                            }
                        }
                    }
                }
            }

            // ---- JPA 实体
            if (tnames.contains("Entity") || tnames.contains("Embeddable") || tnames.contains("MappedSuperclass")) {
                entityCount++;
                if (entities.size() < lim) {
                    String table = tableName(ta, snake(s.name()));
                    List<Object> ids = new ArrayList<>();
                    for (Symbol c : children.getOrDefault(s.key(), List.of())) {
                        if (c.kind() != com.codegraph.model.SymbolKind.FIELD) {
                            continue;
                        }
                        Set<String> fa = names(anns.getOrDefault(c.key(), List.of()));
                        if (fa.contains("Id") || fa.contains("EmbeddedId")) {
                            ids.add(c.name());
                        }
                    }
                    entities.add(Json.obj("key", s.key(), "name", s.name(), "table", table,
                            "idFields", ids, "embeddable", tnames.contains("Embeddable"),
                            "file", s.filePath(), "line", s.startLine()));
                }
            }
        }

        // ---- Spring Data 仓库（@Repository 或继承 *Repository* 接口）
        List<Object> repositories = new ArrayList<>();
        Map<String, List<String>> implementsByType = new LinkedHashMap<>();
        for (Edge e : store.edgesByKind(EdgeKind.IMPLEMENTS)) {
            implementsByType.computeIfAbsent(e.srcKey(), k -> new ArrayList<>()).add(e.dstKey());
        }
        for (Edge e : store.edgesByKind(EdgeKind.EXTENDS)) {
            implementsByType.computeIfAbsent(e.srcKey(), k -> new ArrayList<>()).add(e.dstKey());
        }
        for (Symbol s : all) {
            if (s.kind() != com.codegraph.model.SymbolKind.INTERFACE && s.kind() != com.codegraph.model.SymbolKind.CLASS) {
                continue;
            }
            Set<String> tnames = names(anns.getOrDefault(s.key(), List.of()));
            List<String> parents = implementsByType.getOrDefault(s.key(), List.of());
            boolean repoIface = parents.stream().anyMatch(p -> {
                String simple = p.contains(".") ? p.substring(p.lastIndexOf('.') + 1) : p;
                return simple.endsWith("Repository") || simple.equals("JpaRepository") || simple.equals("CrudRepository");
            });
            if ((tnames.contains("Repository") || repoIface) && repositories.size() < lim) {
                repositories.add(Json.obj("key", s.key(), "name", s.name(),
                        "kind", s.kind() == com.codegraph.model.SymbolKind.INTERFACE ? "interface" : "class",
                        "extends", parents, "file", s.filePath(), "line", s.startLine()));
            }
        }

        return Json.obj(
                "routes", routes,
                "components", components,
                "entities", entities,
                "repositories", repositories,
                "counts", Json.obj("routes", routes.size(), "components", components.size(),
                        "entities", entityCount, "repositories", repositories.size()));
    }

    // ------------------------------------------------------------------ 工具

    private static Set<String> names(List<AnnotationRecord> anns) {
        Set<String> out = new LinkedHashSet<>();
        for (AnnotationRecord a : anns) {
            out.add(a.name());
        }
        return out;
    }

    /** 注解里的路径列表；没有任何路径（如无参 @PostMapping）时视为空前缀（由类级前缀决定）。 */
    static List<String> pathsOrRoot(String args) {
        List<String> ps = paths(args);
        return ps.isEmpty() ? List.of("") : ps;
    }

    /** @Table 的表名：name = "x" / value = "x" / 位置参数；都没有时退回默认蛇形命名。 */
    static String tableName(List<AnnotationRecord> anns, String fallback) {
        for (AnnotationRecord a : anns) {
            if (!a.name().equals("Table")) {
                continue;
            }
            String args = a.arguments();
            if (args == null || args.isBlank()) {
                return fallback;
            }
            Matcher nm = NAMED.matcher(args.trim());
            while (nm.find()) {
                if (nm.group(1).equals("name") || nm.group(1).equals("value")) {
                    Matcher sm = STR.matcher(nm.group(2));
                    if (sm.find()) {
                        return sm.group(1);
                    }
                }
            }
            List<String> ps = pathsOrRoot(args);
            if (!ps.isEmpty() && !ps.get(0).isEmpty()) {
                return ps.get(0);
            }
            return fallback;
        }
        return fallback;
    }

    /** 注解第一个路径字符串（value/path 或位置参数）。 */
    static java.util.Optional<String> firstPath(List<AnnotationRecord> anns, String annName) {
        for (AnnotationRecord a : anns) {
            if (a.name().equals(annName)) {
                List<String> ps = paths(a.arguments());
                if (!ps.isEmpty()) {
                    return java.util.Optional.of(ps.get(0));
                }
                return java.util.Optional.of("");
            }
        }
        return java.util.Optional.empty();
    }

    /** 从一个注解参数文本里取路径字符串列表（支持 value/path = "x" 或 {"a","b"} 或位置参数）。 */
    static List<String> paths(String args) {
        List<String> out = new ArrayList<>();
        if (args == null || args.isBlank()) {
            return out;
        }
        String a = args.trim();
        // 命名参数 value / path
        Matcher nm = NAMED.matcher(a);
        boolean foundNamed = false;
        while (nm.find()) {
            String k = nm.group(1);
            if (k.equals("value") || k.equals("path")) {
                foundNamed = true;
                Matcher sm = STR.matcher(nm.group(2));
                while (sm.find()) {
                    out.add(sm.group(1));
                }
            }
        }
        if (foundNamed) {
            return out;
        }
        // 位置参数：以字符串或 {..} 开头
        if (a.startsWith("\"") || a.startsWith("{")) {
            String head = a;
            int comma = firstTopLevelComma(a);
            if (comma > 0 && !a.startsWith("{")) {
                head = a.substring(0, comma);
            } else if (a.startsWith("{")) {
                int close = a.indexOf('}');
                head = close > 0 ? a.substring(0, close + 1) : a;
            }
            Matcher sm = STR.matcher(head);
            while (sm.find()) {
                out.add(sm.group(1));
            }
        }
        return out;
    }

    private static int firstTopLevelComma(String s) {
        int depth = 0;
        boolean inStr = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) {
                inStr = !inStr;
            } else if (!inStr) {
                if (c == '{' || c == '(') {
                    depth++;
                } else if (c == '}' || c == ')') {
                    depth--;
                } else if (c == ',' && depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    static String requestMethod(String args) {
        if (args == null) {
            return "ALL";
        }
        Matcher m = REQUEST_METHOD.matcher(args);
        List<String> methods = new ArrayList<>();
        while (m.find()) {
            methods.add(m.group(1));
        }
        return methods.isEmpty() ? "ALL" : String.join("|", methods);
    }

    static String joinPath(String prefix, String path) {
        String p = prefix == null ? "" : prefix.trim();
        String q = path == null ? "" : path.trim();
        if (p.isEmpty() && q.isEmpty()) {
            return "/";
        }
        String joined = (p.startsWith("/") || p.isEmpty() ? p : "/" + p) + (q.isEmpty() ? "" : (q.startsWith("/") ? q : "/" + q));
        return joined.isEmpty() ? "/" : joined.replaceAll("/{2,}", "/");
    }

    /** 类名的蛇形表名（默认表名启发式：UserProfile → user_profile）。 */
    static String snake(String name) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isUpperCase(c) && i > 0 && Character.isLowerCase(name.charAt(i - 1))) {
                sb.append('_');
            }
            sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }
}
