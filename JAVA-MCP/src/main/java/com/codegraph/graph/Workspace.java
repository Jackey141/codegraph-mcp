package com.codegraph.graph;

import com.codegraph.util.Json;
import com.codegraph.util.MiniJson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * v0.7.1 / v0.7.2：多仓 workspace 清单（{@code <root>/.codegraph/workspace.json}）。
 *
 * <p>格式：{@code {"version":1,"repos":[{"name":"liba","path":"liba"}, ...],"exclude":["appb/src/.../Util.java"]}}。
 * 清单描述「同一父目录下有哪些仓库」以及需要排除的文件模式（glob，相对 workspace 根，例如 appb 下的全部文件或任意目录下的 Util.java）；
 * 索引对父目录执行一次（跨仓调用在同一个图谱内解析），存在清单时只索引清单内仓库。
 * 同时提供索引元数据（meta）读写与摘要：{@code workspace_manifest / workspace_repos / workspace_excludes /
 * workspace_conflict_count / workspace_conflicts}。
 */
public final class Workspace {

    private Workspace() {
    }

    public static final String MANIFEST_REL = ".codegraph/workspace.json";
    public static final String META_MANIFEST = "workspace_manifest";
    public static final String META_REPOS = "workspace_repos";
    public static final String META_EXCLUDES = "workspace_excludes";
    public static final String META_CONFLICTS = "workspace_conflicts";
    public static final String META_CONFLICT_COUNT = "workspace_conflict_count";
    /** v0.7.3：跨仓冲突符号的命名空间隔离结果（{@code {"count":N,"items":[{key,repo,scoped}]}}）。 */
    public static final String META_SCOPE = "workspace_scope";
    /** v0.7.3：隔离决策签名（全量隔离条目；用于增量索引时判断是否需要自动全量重建）。 */
    public static final String META_SCOPE_SIG = "workspace_scope_sig";

    private static final Set<String> SKIP_DIRS = Set.of(
            ".git", ".codegraph", ".idea", ".vscode", "target", "build", "out", "dist",
            "node_modules", "临时产物");

    /** 清单中的一个仓库：name 为展示名，path 为相对 workspace 根的路径（/ 分隔）。 */
    public record Repo(String name, String path) {
    }

    public record Manifest(List<Repo> repos, List<String> excludes) {
        public Manifest(List<Repo> repos) {
            this(repos, List.of());
        }
    }

    public static Path manifestPath(Path root) {
        return root.toAbsolutePath().normalize().resolve(".codegraph").resolve("workspace.json");
    }

    /** 清单文件是否存在（用于区分「未配置清单」与「清单存在但无法解析」，后者不得被静默当成无清单）。 */
    public static boolean manifestExists(Path root) {
        return root != null && Files.isRegularFile(manifestPath(root));
    }

    /**
     * 读取清单；文件不存在返回空。清单存在但无法解析（非法 JSON / 缺 repos 数组 / 编码损坏）时抛
     * {@link IllegalArgumentException}（v0.8.52）：此前返回空导致索引静默退化为全目录索引、绕过仓库范围与 exclude。
     */
    public static Optional<Manifest> read(Path root) {
        if (root == null) {
            return Optional.empty();
        }
        Path file = manifestPath(root);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        Object parsed;
        try {
            // v0.8.35：清单统一编码回退（UTF-8→GBK）并剥离 BOM
            parsed = MiniJson.parse(com.codegraph.util.Text.stripBom(com.codegraph.util.Text.read(file)));
        } catch (Exception e) {
            throw new IllegalArgumentException("workspace 清单格式非法，无法解析: " + file
                    + "（需为合法 JSON 且包含 repos 数组）: " + e.getMessage(), e);
        }
        if (!(parsed instanceof Map<?, ?> m) || !(m.get("repos") instanceof List<?> list)) {
            throw new IllegalArgumentException("workspace 清单格式非法，无法解析: " + file + "（需为合法 JSON 且包含 repos 数组）");
        }
        try {
            List<Repo> repos = new ArrayList<>();
            for (Object o : list) {
                if (o instanceof Map<?, ?> rm) {
                    String path = rm.get("path") == null ? "" : String.valueOf(rm.get("path")).trim();
                    String name = rm.get("name") == null ? path : String.valueOf(rm.get("name")).trim();
                    if (!path.isEmpty()) {
                        repos.add(new Repo(name.isEmpty() ? path : name, normPath(path)));
                    }
                } else if (o instanceof String s && !s.isBlank()) {
                    String p = normPath(s.trim());
                    repos.add(new Repo(p, p));
                }
            }
            List<String> excludes = new ArrayList<>();
            if (m.get("exclude") instanceof List<?> ex) {
                for (Object e : ex) {
                    if (e != null && !String.valueOf(e).isBlank()) {
                        excludes.add(normPath(String.valueOf(e).trim()));
                    }
                }
            }
            return Optional.of(new Manifest(List.copyOf(repos), List.copyOf(excludes)));
        } catch (Exception e) {
            throw new IllegalArgumentException("workspace 清单格式非法，无法解析: " + file + "（需为合法 JSON 且包含 repos 数组）", e);
        }
    }

    /**
     * v0.8.52：从损坏的清单文本中尽量恢复 exclude 数组（workspace init --force 覆盖损坏清单时保留旧排除规则）。
     * 按 {@code "exclude"} 后的方括号配对截取数组；能按 JSON 解析则整体解析，否则逐个匹配字符串字面量；
     * 恢复出的模式逐条校验 glob，非法项跳过；无 exclude 或文本不可读时返回空列表。
     */
    public static List<String> recoverExcludes(Path root) {
        if (root == null) {
            return List.of();
        }
        Path file = manifestPath(root);
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            String text = com.codegraph.util.Text.stripBom(com.codegraph.util.Text.read(file));
            int key = text.indexOf("\"exclude\"");
            if (key < 0) {
                return List.of();
            }
            int open = text.indexOf('[', key + 9);
            if (open < 0) {
                return List.of();
            }
            int depth = 0;
            int end = -1;
            boolean inStr = false;
            boolean esc = false;
            for (int i = open; i < text.length(); i++) {
                char c = text.charAt(i);
                if (inStr) {
                    if (esc) {
                        esc = false;
                    } else if (c == '\\') {
                        esc = true;
                    } else if (c == '"') {
                        inStr = false;
                    }
                    continue;
                }
                if (c == '"') {
                    inStr = true;
                } else if (c == '[') {
                    depth++;
                } else if (c == ']') {
                    depth--;
                    if (depth == 0) {
                        end = i;
                        break;
                    }
                }
            }
            if (end < 0) {
                return List.of();
            }
            String arr = text.substring(open, end + 1);
            List<String> raw = new ArrayList<>();
            try {
                Object parsed = MiniJson.parse(arr);
                if (parsed instanceof List<?> list) {
                    for (Object o : list) {
                        if (o != null) {
                            raw.add(String.valueOf(o));
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // 数组整体 JSON 非法（如尾随逗号/截断）：逐个提取字符串字面量
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(arr.substring(1, arr.length() - 1));
                while (m.find()) {
                    try {
                        Object parsed = MiniJson.parse("\"" + m.group(1) + "\"");
                        if (parsed instanceof String s) {
                            raw.add(s);
                        }
                    } catch (RuntimeException ignored2) {
                        raw.add(m.group(1));
                    }
                }
            }
            LinkedHashSet<String> out = new LinkedHashSet<>();
            for (String s : raw) {
                String p = normPath(s);
                if (p.isEmpty() || out.contains(p)) {
                    continue;
                }
                try {
                    validateExcludePattern(p);
                    out.add(p);
                } catch (IllegalArgumentException ignored) {
                    // 损坏清单里的非法模式不恢复
                }
            }
            return List.copyOf(out);
        } catch (Exception e) {
            return List.of();
        }
    }

    /** 写入清单（覆盖）。 */
    public static void write(Path root, List<Repo> repos, List<String> excludes) throws IOException {
        Path file = manifestPath(root);
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        List<Object> items = new ArrayList<>();
        for (Repo r : repos) {
            items.add(Json.obj("name", r.name(), "path", r.path()));
        }
        List<Object> ex = new ArrayList<>();
        if (excludes != null) {
            ex.addAll(excludes);
        }
        String json = Json.pretty(Json.obj("version", 1, "repos", items, "exclude", ex));
        Files.writeString(file, json + "\n", StandardCharsets.UTF_8);
    }

    /** 扫描 root 的直接子目录，挑出「像 Java 仓库」的目录（pom/build.gradle/src/main/java/浅层有 .java）。 */
    public static List<Repo> discover(Path root) {
        return discover(root, 1);
    }

    /**
     * v0.7.4：按最大相对层级深度递归发现仓库（depth=1 等价于只扫描直接子目录）。
     *
     * <p>遇到「像 Java 仓库」的目录即记录为仓库并停止向下深入（其子目录视为该仓库内部结构，如 Maven 模块）；
     * 不像仓库的分组目录继续向下扫描，直到 depth 层。跳过隐藏目录与 {@code SKIP_DIRS}。
     * 仓库展示名取最后一段目录名，重名时退化为相对路径。
     */
    public static List<Repo> discover(Path root, int depth) {
        List<Repo> out = new ArrayList<>();
        Path dir = root.toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        int maxDepth = Math.max(1, Math.min(depth, 5));
        Set<String> usedNames = new LinkedHashSet<>();
        scanRepos(dir, dir, 1, maxDepth, out, usedNames);
        return out;
    }

    private static void scanRepos(Path root, Path dir, int childLevel, int maxDepth, List<Repo> out,
                                  Set<String> usedNames) {
        if (childLevel > maxDepth) {
            return;
        }
        try (Stream<Path> children = Files.list(dir)) {
            for (Path child : children.filter(Files::isDirectory).sorted().toList()) {
                String name = child.getFileName().toString();
                if (name.startsWith(".") || SKIP_DIRS.contains(name)) {
                    continue;
                }
                String rel = root.relativize(child).toString().replace('\\', '/');
                if (isRepoDir(child)) {
                    String display = name;
                    if (!usedNames.add(display)) {
                        display = rel;
                        usedNames.add(display);
                    }
                    out.add(new Repo(display, rel));
                } else {
                    scanRepos(root, child, childLevel + 1, maxDepth, out, usedNames);
                }
            }
        } catch (IOException | RuntimeException e) {
            // 单个目录不可读时跳过该子树
        }
    }

    /**
     * 直接构建标记（pom/build.gradle/src/main/java）或浅层（≤2）有 .java；避免把嵌套分组目录误当仓库。
     * v0.8.51：新增「直接 src/ 目录下任意深度存在 .java」——覆盖无构建标记、无 src/main/java、且浅层 ≤2 层
     * 没有 .java 的简单项目布局（如 src/com/example/Foo.java）；只含子仓库的分组目录没有自己的 src/，仍不误判。
     */
    public static boolean isRepoDir(Path dir) {
        for (String marker : List.of("pom.xml", "build.gradle", "build.gradle.kts")) {
            if (Files.isRegularFile(dir.resolve(marker))) {
                return true;
            }
        }
        if (Files.isDirectory(dir.resolve("src").resolve("main").resolve("java"))) {
            return true;
        }
        // v0.8.51：直接 src/ 下（任意深度）存在 .java
        Path srcDir = dir.resolve("src");
        if (Files.isDirectory(srcDir) && hasJavaUnder(srcDir)) {
            return true;
        }
        try (Stream<Path> walk = Files.walk(dir, 2)) {
            return walk.anyMatch(p -> isJavaFileUnder(dir, p));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static boolean hasJavaUnder(Path root) {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.anyMatch(p -> isJavaFileUnder(root, p));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static boolean isJavaFileUnder(Path root, Path p) {
        if (!Files.isRegularFile(p) || !p.getFileName().toString().endsWith(".java")) {
            return false;
        }
        for (Path part : root.relativize(p)) {
            if (SKIP_DIRS.contains(part.toString())) {
                return false;
            }
        }
        return true;
    }

    /** 规范化相对路径：反斜杠转 /、去掉 ./ 与前导 /、折叠尾部 /（保留通配符原样）。 */
    public static String normPath(String p) {
        String s = p == null ? "" : p.trim().replace('\\', '/');
        while (s.startsWith("./")) {
            s = s.substring(2);
        }
        while (s.startsWith("/")) {
            s = s.substring(1);
        }
        while (s.length() > 1 && s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    /**
     * 判断相对路径是否命中排除模式。支持：
     * <ul>
     *   <li>精确相对路径（{@code appb/src/main/java/demo/Util.java}）；</li>
     *   <li>目录前缀（{@code appb/legacy} 或 {@code appb/legacy/} 排除整棵子树）；</li>
     *   <li>glob（如 {@code *.java} 或带 ** 的通配模式，走 JDK PathMatcher）。</li>
     * </ul>
     */
    public static boolean isExcluded(String relPath, List<String> patterns) {
        if (patterns == null || patterns.isEmpty()) {
            return false;
        }
        String rel = normPath(relPath);
        Path relP = Path.of(rel);
        for (String raw : patterns) {
            String pat = normPath(raw);
            if (pat.isEmpty()) {
                continue;
            }
            if (matchPattern(rel, relP, pat)) {
                return true;
            }
            // v0.8.17：Java glob 的 **/X 要求 ** 后必须有 /，匹配不到根目录下的 X；补一次去掉前导 **/ 的匹配
            if (pat.startsWith("**/") && matchPattern(rel, relP, pat.substring(3))) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchPattern(String rel, Path relP, String pat) {
        if (pat.isEmpty()) {
            return false;
        }
        String base = pat.endsWith("/**") ? pat.substring(0, pat.length() - 3) : pat;
        if (!base.isEmpty() && (rel.equals(base) || rel.startsWith(base + "/"))) {
            return true;
        }
        try {
            // v0.8.32：JDK glob 支持 ? / [...] / {...} 等元字符，此前只按 '*' 判断并把非 '*' 模式一律追加 "/**"，
            // 导致 src/Test?.java 之类模式永远匹配不到文件；改为先按模式本身匹配，再补一次 pat+"/**" 覆盖目录子树
            // （同时使 **/legacy 这类目录通配能命中 workspace status.unlisted 中的目录路径）。
            java.nio.file.PathMatcher m = FileSystems.getDefault().getPathMatcher("glob:" + pat);
            if (m.matches(relP)) {
                return true;
            }
            return !pat.endsWith("/**")
                    && FileSystems.getDefault().getPathMatcher("glob:" + pat + "/**").matches(relP);
        } catch (RuntimeException ignored) {
            // 非法 glob：忽略该模式
            return false;
        }
    }

    /** 相对路径是否落在清单内某个仓库下（repos 为空视为不限制范围）。 */
    private static boolean underRepos(String rel, List<Repo> repos) {
        if (repos == null || repos.isEmpty()) {
            return true;
        }
        for (Repo r : repos) {
            String p = normPath(r.path());
            if (p.isEmpty() || ".".equals(p)) {
                return true;
            }
            if (rel.equals(p) || rel.startsWith(p + "/")) {
                return true;
            }
        }
        return false;
    }

    /**
     * 该相对路径是否属于索引范围：清单为空（单仓库模式）→ 仅受 excludes 约束；
     * 有清单 → 必须在清单列出的仓库路径下且未被 excludes 命中。
     */
    public static boolean inScope(String relPath, Manifest manifest) {
        if (manifest == null) {
            return true;
        }
        String rel = normPath(relPath);
        if (isExcluded(rel, manifest.excludes())) {
            return false;
        }
        return underRepos(rel, manifest.repos());
    }

    /** 按清单范围过滤扫描结果（manifest 为 null 时原样返回）。 */
    public static List<Path> filterScoped(Path root, List<Path> files, Manifest manifest) {
        if (manifest == null || files == null || files.isEmpty()) {
            return files;
        }
        return files.stream()
                .filter(p -> inScope(root.relativize(p).toString().replace('\\', '/'), manifest))
                .toList();
    }

    public static String reposJson(List<Repo> repos) {
        List<Object> items = new ArrayList<>();
        for (Repo r : repos) {
            items.add(Json.obj("name", r.name(), "path", r.path()));
        }
        return Json.compact(items);
    }

    public static String excludesJson(List<String> excludes) {
        return Json.compact(excludes == null ? List.of() : new ArrayList<Object>(excludes));
    }

    /**
     * 图谱库中的 workspace 摘要（{@code stats.workspace} / {@code index} / {@code workspace status} 输出）：
     * {@code {configured, repos:[{name,path,files,symbols,edges}], excludes:[...], conflictCount, conflicts:[...]}}。
     * 冲突最多列 50 条；逐仓计数按 file_path 前缀统计（只统计当前索引内的文件）。
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> summary(GraphStore store) {
        boolean configured = store.getMeta(META_MANIFEST).isPresent();
        List<Object> repos = new ArrayList<>();
        store.getMeta(META_REPOS).ifPresent(json -> {
            try {
                Object parsed = MiniJson.parse(json);
                if (parsed instanceof List<?> list) {
                    for (Object o : list) {
                        if (o instanceof Map<?, ?> rm) {
                            Map<String, Object> item = new LinkedHashMap<>();
                            String name = rm.get("name") == null ? "" : String.valueOf(rm.get("name"));
                            String path = rm.get("path") == null ? "" : normPath(String.valueOf(rm.get("path")));
                            item.put("name", name);
                            item.put("path", path);
                            String prefix = path.isEmpty() ? "" : (path.endsWith("/") ? path : path + "/");
                            item.put("files", store.countFilesUnder(prefix));
                            item.put("symbols", store.countSymbolsUnder(prefix));
                            item.put("edges", store.countEdgesUnder(prefix));
                            repos.add(item);
                        } else {
                            repos.add(o);
                        }
                    }
                }
            } catch (Exception ignored) {
                // 元数据损坏时按空清单展示
            }
        });
        List<Object> excludes = new ArrayList<>();
        store.getMeta(META_EXCLUDES).ifPresent(json -> {
            try {
                Object parsed = MiniJson.parse(json);
                if (parsed instanceof List<?> list) {
                    excludes.addAll(list);
                }
            } catch (Exception ignored) {
                // ignore
            }
        });
        int conflictCount = 0;
        try {
            conflictCount = Integer.parseInt(store.getMeta(META_CONFLICT_COUNT).orElse("0"));
        } catch (NumberFormatException ignored) {
            conflictCount = 0;
        }
        List<Object> conflicts = new ArrayList<>();
        if (conflictCount > 0) {
            store.getMeta(META_CONFLICTS).ifPresent(json -> {
                try {
                    Object parsed = MiniJson.parse(json);
                    if (parsed instanceof List<?> list) {
                        conflicts.addAll(list);
                    }
                } catch (Exception ignored) {
                    // ignore
                }
            });
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("configured", configured);
        out.put("repos", repos);
        if (!excludes.isEmpty()) {
            out.put("excludes", excludes);
        }
        out.put("conflictCount", conflictCount);
        if (!conflicts.isEmpty()) {
            out.put("conflicts", conflicts);
        }
        // v0.7.3：跨仓冲突符号命名空间隔离结果
        int[] scopedCount = {0};
        List<Object> scoped = new ArrayList<>();
        store.getMeta(META_SCOPE).ifPresent(json -> {
            try {
                Object parsed = MiniJson.parse(json);
                if (parsed instanceof Map<?, ?> m) {
                    if (m.get("count") instanceof Number n) {
                        scopedCount[0] = n.intValue();
                    }
                    if (m.get("items") instanceof List<?> items) {
                        for (Object item : items) {
                            if (scoped.size() >= 50) {
                                break;
                            }
                            scoped.add(item);
                        }
                    }
                }
            } catch (Exception ignored) {
                // ignore
            }
        });
        out.put("isolated", scopedCount[0] > 0);
        if (scopedCount[0] > 0) {
            out.put("scopedCount", scopedCount[0]);
            out.put("scoped", scoped);
        }
        return out;
    }

    /** v0.7.3：图谱中已隔离的符号数量（供 doctor 等只读展示）。 */
    public static int isolatedCount(GraphStore store) {
        String json = store.getMeta(META_SCOPE).orElse(null);
        if (json == null) {
            return 0;
        }
        try {
            Object parsed = MiniJson.parse(json);
            if (parsed instanceof Map<?, ?> m && m.get("count") instanceof Number n) {
                return n.intValue();
            }
        } catch (Exception ignored) {
            // ignore
        }
        return 0;
    }

    /** 当前文件系统是否大小写不敏感（os.name 探测；Windows 是，Linux/macOS 否）。 */
    public static boolean isCaseInsensitiveFs() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    }

    /** 仓库相对路径等价比较：字符串相等；在大小写不敏感文件系统（Windows）上再按忽略大小写比较。 */
    public static boolean sameRelPath(String a, String b) {
        String x = normPath(a), y = normPath(b);
        if (x.equals(y)) {
            return true;
        }
        return isCaseInsensitiveFs() && !x.isEmpty() && !y.isEmpty() && x.equalsIgnoreCase(y);
    }

    /** 两个仓库相对路径是否重叠（相同或互为路径前缀段）；大小写不敏感文件系统上忽略大小写。 */
    public static boolean overlapsRel(String a, String b) {
        String x = normPath(a), y = normPath(b);
        if (x.isEmpty() || y.isEmpty()) {
            return false;
        }
        boolean ci = isCaseInsensitiveFs();
        String lx = ci ? x.toLowerCase(java.util.Locale.ROOT) : x;
        String ly = ci ? y.toLowerCase(java.util.Locale.ROOT) : y;
        return lx.equals(ly) || lx.startsWith(ly + "/") || ly.startsWith(lx + "/");
    }

    /** 仓库展示名匹配：字符串相等；在大小写不敏感文件系统（Windows）上再按忽略大小写比较。 */
    public static boolean sameRepoName(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return a.equals(b) || (isCaseInsensitiveFs() && a.equalsIgnoreCase(b));
    }

    /** 合并去重后追加一个仓库（按规范化 path 判重，大小写不敏感文件系统上忽略大小写；返回新 Manifest）。 */
    public static Manifest withRepo(Manifest base, String relPath) {
        List<Repo> repos = new ArrayList<>(base == null ? List.of() : base.repos());
        List<String> excludes = base == null ? List.of() : base.excludes();
        String p = normPath(relPath);
        String name = p.contains("/") ? p.substring(p.lastIndexOf('/') + 1) : p;
        if (!p.isEmpty() && repos.stream().noneMatch(r -> sameRelPath(r.path(), p))) {
            // v0.8.37：叶目录重名时退化为相对路径作展示名（与 discover 一致）；此前 group/liba 与 other/liba
            // 都会被命名成 liba，workspace remove liba 会一次删掉多个仓库
            String leaf = name;
            boolean taken = repos.stream().anyMatch(r -> r.name().equals(leaf) && !normPath(r.path()).equals(p));
            if (taken) {
                name = p;
            }
            repos.add(new Repo(name, p));
        }
        return new Manifest(List.copyOf(repos), excludes);
    }

    /** 移除仓库（按 name 或 path 匹配；大小写不敏感文件系统上忽略大小写）。 */
    public static Manifest withoutRepo(Manifest base, String nameOrPath) {
        // v0.8.14：与 withRepo/withExclude/withoutExclude 一致，容忍 base 为 null（此前直接 NPE）
        List<Repo> repos = new ArrayList<>();
        String key = normPath(nameOrPath);
        for (Repo r : base == null ? List.<Repo>of() : base.repos()) {
            if (sameRepoName(r.name(), nameOrPath) || sameRelPath(r.path(), key)) {
                continue;
            }
            repos.add(r);
        }
        return new Manifest(List.copyOf(repos), base == null ? List.of() : base.excludes());
    }

    /** 追加排除模式（去重）；非法 glob 或含 .. 段直接报错（此前被静默写入清单且永远匹配不到任何文件）。 */
    public static Manifest withExclude(Manifest base, String pattern) {
        String p = normPath(pattern);
        if (!p.isEmpty()) {
            validateExcludePattern(p);
        }
        // v0.8.53：与 v0.8.41 路径口径一致——大小写不敏感文件系统上判重忽略大小写（此前 Windows 上 **/TARGET/** 与 **/target/** 会重复写入）
        List<String> out = new ArrayList<>();
        for (String e : base == null ? List.<String>of() : base.excludes()) {
            if (p.isEmpty() || !sameRelPath(e, p)) {
                out.add(e);
            }
        }
        if (!p.isEmpty()) {
            out.add(p);
        }
        return new Manifest(base == null ? List.of() : base.repos(), List.copyOf(out));
    }

    /**
     * v0.8.37：校验排除模式——不能包含 {@code ..} 路径段，且必须是 JDK glob 可编译的模式
     * （与 {@link #isExcluded} 的匹配口径一致：模式本身与 {@code 模式/**} 都需可编译）。
     */
    public static void validateExcludePattern(String pattern) {
        String p = normPath(pattern);
        if (p.isEmpty()) {
            throw new IllegalArgumentException("排除模式不能为空（例: appb/**、**/Util.java、src/Test?.java）");
        }
        for (String seg : p.split("/")) {
            if ("..".equals(seg)) {
                throw new IllegalArgumentException("排除模式不能包含 .. 路径段（需相对 workspace 根）: " + pattern);
            }
        }
        try {
            FileSystems.getDefault().getPathMatcher("glob:" + p);
            if (!p.endsWith("/**")) {
                FileSystems.getDefault().getPathMatcher("glob:" + p + "/**");
            }
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("排除模式不是合法 glob: " + pattern
                    + "（例: appb/**、**/Util.java、src/Test?.java；" + e.getMessage() + "）");
        }
    }

    /** 移除排除模式（v0.8.53：大小写不敏感文件系统上忽略大小写匹配，与 withExclude 一致）。 */
    public static Manifest withoutExclude(Manifest base, String pattern) {
        String p = normPath(pattern);
        List<String> out = new ArrayList<>();
        for (String e : base == null ? List.<String>of() : base.excludes()) {
            if (!sameRelPath(e, p)) {
                out.add(e);
            }
        }
        return new Manifest(base == null ? List.of() : base.repos(), List.copyOf(out));
    }
}
