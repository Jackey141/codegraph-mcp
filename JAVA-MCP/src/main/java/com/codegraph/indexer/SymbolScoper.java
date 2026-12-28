package com.codegraph.indexer;

import com.codegraph.graph.GraphStore;
import com.codegraph.graph.Workspace;
import com.codegraph.model.AnnotationRecord;
import com.codegraph.model.Edge;
import com.codegraph.model.Symbol;
import com.codegraph.model.UnresolvedRef;
import com.codegraph.util.Json;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * v0.7.3：多仓 workspace 下同名符号（相同 FQN 来自多个仓库）的命名空间隔离。
 *
 * <p>背景：{@code symbols} 表以 {@code symbol_key} 为主键，跨仓同名 FQN 会互相覆盖。隔离规则：
 * 冲突只存在于「同一 base key 由 ≥2 个清单仓库声明」时；按清单 {@code repos} 顺序第一个声明仓库保留原名
 * （canonical），其余仓库的声明加仓库前缀 {@code <repo>::<baseKey>}（含该类型的方法/字段/嵌套类型等派生符号）。
 *
 * <p>边与未解析引用的端点按「边所在文件所属仓库」改写：若该仓库对端点的 base key 有隔离名则用隔离名，
 * 否则用原名（canonical）；原符号表里不存在的孤立 base key（如只存在于非 canonical 仓库的成员）回退到唯一隔离名。
 *
 * <p>隔离决策只依赖「清单 + 全量文件符号 + 文件路径」，因此可比较前后两次决策签名以决定是否自动全量重建。
 */
public final class SymbolScoper {

    public static final String SEP = "::";

    /** 一个被隔离的符号：base key、所属仓库、隔离后的 key。 */
    public record Scoped(String key, String repo, String scopedKey) {
    }

    /** 一个跨仓冲突：base key、保留原名的仓库、声明文件列表、其余仓库的隔离名（repo → scopedKey）。 */
    public record Conflict(String key, String canonicalRepo, List<String> files, Map<String, String> scoped) {
    }

    private static final SymbolScoper NONE = new SymbolScoper(List.of(), Map.of(), Set.of(), Map.of(), List.of(), List.of());

    private final List<Workspace.Repo> repos;
    private final Map<String, Set<String>> seedsByRepo;
    private final Set<String> canonicalBases;
    private final Map<String, String> uniqueScopedByBase;
    private final List<Scoped> scopedEntries;
    private final List<Conflict> conflicts;

    private SymbolScoper(List<Workspace.Repo> repos, Map<String, Set<String>> seedsByRepo, Set<String> canonicalBases,
                         Map<String, String> uniqueScopedByBase, List<Scoped> scopedEntries, List<Conflict> conflicts) {
        this.repos = repos;
        this.seedsByRepo = seedsByRepo;
        this.canonicalBases = canonicalBases;
        this.uniqueScopedByBase = uniqueScopedByBase;
        this.scopedEntries = scopedEntries;
        this.conflicts = conflicts;
    }

    /** 无隔离（单仓库 / 无冲突 / 未配置清单）。 */
    public static SymbolScoper none() {
        return NONE;
    }

    /** 是否存在需要隔离的符号（为 false 时所有改写都是恒等操作）。 */
    public boolean active() {
        return !scopedEntries.isEmpty();
    }

    /** 去掉隔离前缀（{@code appb::demo.Util} → {@code demo.Util}）；无前缀原样返回。 */
    public static String stripScope(String key) {
        if (key == null) {
            return null;
        }
        int i = key.indexOf(SEP);
        return i > 0 ? key.substring(i + SEP.length()) : key;
    }

    /** 取隔离前缀的仓库名；无前缀返回 null。 */
    public static String scopePrefix(String key) {
        if (key == null) {
            return null;
        }
        int i = key.indexOf(SEP);
        return i > 0 ? key.substring(0, i) : null;
    }

    private record Inv(String base, String file, String repo) {
    }

    /**
     * 构建隔离决策。
     *
     * @param manifest   workspace 清单（null / 空仓库列表 → 返回 none）
     * @param unchanged  库中未变更文件已有的符号（可能已带隔离前缀，会自动归一为 base key）
     * @param parsed     本次解析的全部文件（含符号）
     */
    public static SymbolScoper build(Workspace.Manifest manifest, List<Symbol> unchanged, List<ParsedFile> parsed) {
        if (manifest == null || manifest.repos() == null || manifest.repos().isEmpty()) {
            return NONE;
        }
        List<Workspace.Repo> repos = manifest.repos();
        Map<String, Integer> order = new HashMap<>();
        for (int i = 0; i < repos.size(); i++) {
            order.put(repos.get(i).name(), i);
        }
        List<Inv> inv = new ArrayList<>();
        for (Symbol s : unchanged) {
            String key = s.key();
            String repo = repoOf(repos, s.filePath());
            if (repo == null) {
                repo = scopePrefix(key);
            }
            inv.add(new Inv(stripScope(key), s.filePath(), repo));
        }
        for (ParsedFile pf : parsed) {
            String repo = repoOf(repos, pf.path());
            for (Symbol s : pf.symbols()) {
                inv.add(new Inv(stripScope(s.key()), pf.path(), repo));
            }
        }
        Map<String, Set<String>> owners = new LinkedHashMap<>();
        Map<String, Set<String>> filesByBase = new LinkedHashMap<>();
        for (Inv e : inv) {
            filesByBase.computeIfAbsent(e.base, k -> new LinkedHashSet<>()).add(e.file);
            if (e.repo != null) {
                owners.computeIfAbsent(e.base, k -> new LinkedHashSet<>()).add(e.repo);
            }
        }
        Map<String, Set<String>> seedsByRepo = new LinkedHashMap<>();
        List<Conflict> conflicts = new ArrayList<>();
        for (Map.Entry<String, Set<String>> en : owners.entrySet()) {
            if (en.getValue().size() < 2) {
                continue;
            }
            String base = en.getKey();
            String canonical = en.getValue().stream()
                    .min(Comparator.comparingInt(r -> order.getOrDefault(r, Integer.MAX_VALUE)))
                    .orElse(null);
            Map<String, String> scoped = new LinkedHashMap<>();
            for (String r : en.getValue()) {
                if (r.equals(canonical)) {
                    continue;
                }
                seedsByRepo.computeIfAbsent(r, k -> new LinkedHashSet<>()).add(base);
                scoped.put(r, r + SEP + base);
            }
            conflicts.add(new Conflict(base, canonical,
                    new ArrayList<>(filesByBase.getOrDefault(base, Set.of())), scoped));
        }
        Set<String> canonicalBases = new HashSet<>();
        Map<String, Set<String>> scopedByBase = new LinkedHashMap<>();
        List<Scoped> entries = new ArrayList<>();
        Set<String> seenScoped = new HashSet<>();
        for (Inv e : inv) {
            String fk = scopedFor(seedsByRepo, e.repo, e.base);
            if (fk == null) {
                canonicalBases.add(e.base);
            } else {
                scopedByBase.computeIfAbsent(e.base, k -> new LinkedHashSet<>()).add(fk);
                if (seenScoped.add(fk)) {
                    entries.add(new Scoped(e.base, e.repo, fk));
                }
            }
        }
        Map<String, String> uniqueScopedByBase = new HashMap<>();
        for (Map.Entry<String, Set<String>> en : scopedByBase.entrySet()) {
            if (!canonicalBases.contains(en.getKey()) && en.getValue().size() == 1) {
                uniqueScopedByBase.put(en.getKey(), en.getValue().iterator().next());
            }
        }
        entries.sort(Comparator.comparing(Scoped::scopedKey));
        conflicts.sort(Comparator.comparing(Conflict::key));
        return new SymbolScoper(List.copyOf(repos), seedsByRepo, canonicalBases, uniqueScopedByBase,
                List.copyOf(entries), List.copyOf(conflicts));
    }

    private static String scopedFor(Map<String, Set<String>> seedsByRepo, String repo, String base) {
        if (repo == null || base == null) {
            return null;
        }
        Set<String> seeds = seedsByRepo.get(repo);
        if (seeds == null || seeds.isEmpty()) {
            return null;
        }
        for (String seed : seeds) {
            if (base.equals(seed) || base.startsWith(seed + "#") || base.startsWith(seed + ".")) {
                return repo + SEP + base;
            }
        }
        return null;
    }

    /** 相对路径所属清单仓库名（最长路径前缀匹配）；不在任何仓库下返回 null。 */
    public static String repoOf(List<Workspace.Repo> repos, String relPath) {
        if (repos == null || repos.isEmpty() || relPath == null) {
            return null;
        }
        String rel = Workspace.normPath(relPath);
        String bestName = null;
        int bestLen = -1;
        for (Workspace.Repo r : repos) {
            String p = Workspace.normPath(r.path());
            if (p.isEmpty() || ".".equals(p)) {
                if (bestLen < 0) {
                    bestName = r.name();
                    bestLen = 0;
                }
                continue;
            }
            if ((rel.equals(p) || rel.startsWith(p + "/")) && p.length() > bestLen) {
                bestName = r.name();
                bestLen = p.length();
            }
        }
        return bestName;
    }

    public String repoOfFile(String relPath) {
        return repoOf(repos, relPath);
    }

    /** 把符号 key（原名或已隔离名）按文件所属仓库改写为最终 key。 */
    public String scopeKey(String repo, String key) {
        if (key == null) {
            return null;
        }
        String base = stripScope(key);
        String scoped = scopedFor(seedsByRepo, repo, base);
        if (scoped != null) {
            return scoped;
        }
        if (canonicalBases.contains(base)) {
            return base;
        }
        String u = uniqueScopedByBase.get(base);
        return u != null ? u : base;
    }

    public Symbol scopeSymbol(Symbol s, String repo) {
        if (s == null) {
            return null;
        }
        String nk = scopeKey(repo, s.key());
        String np = s.parentKey() == null ? null : scopeKey(repo, s.parentKey());
        // qualified_name 与隔离后的 key 保持同一命名空间（否则 GraphQueryService.resolve 按 qualified_name
        // 会把隔离符号与 canonical 符号混在一起返回，破坏隔离）
        String nq = s.qualifiedName();
        String keyPrefix = scopePrefix(nk);
        if (keyPrefix != null) {
            if (nq != null && scopePrefix(nq) == null) {
                nq = keyPrefix + SEP + nq;
            }
        } else if (nq != null && scopePrefix(nq) != null) {
            nq = stripScope(nq);
        }
        if (nk.equals(s.key()) && Objects.equals(np, s.parentKey()) && Objects.equals(nq, s.qualifiedName())) {
            return s;
        }
        return new Symbol(nk, s.kind(), s.name(), nq, np, s.filePath(), s.startLine(), s.endLine(),
                s.signature(), s.returnType(), s.test(), s.modifiers(), s.javadoc(), s.complexity(), s.origin());
    }

    public List<Symbol> scopeSymbols(List<Symbol> symbols, String repo) {
        if (symbols == null || symbols.isEmpty()) {
            return symbols == null ? List.of() : symbols;
        }
        List<Symbol> out = new ArrayList<>(symbols.size());
        for (Symbol s : symbols) {
            out.add(scopeSymbol(s, repo));
        }
        return out;
    }

    public Edge scopeEdge(Edge e, String repo) {
        if (e == null) {
            return null;
        }
        String s = scopeKey(repo, e.srcKey());
        String d = scopeKey(repo, e.dstKey());
        if (s.equals(e.srcKey()) && d.equals(e.dstKey())) {
            return e;
        }
        return new Edge(s, d, e.kind(), e.line(), e.confidence(), e.filePath(), e.tier(), e.resolver());
    }

    public List<Edge> scopeEdges(List<Edge> edges, String repo) {
        if (edges == null || edges.isEmpty()) {
            return edges == null ? List.of() : edges;
        }
        List<Edge> out = new ArrayList<>(edges.size());
        for (Edge e : edges) {
            out.add(scopeEdge(e, repo));
        }
        return out;
    }

    public UnresolvedRef scopeUnresolved(UnresolvedRef u, String repo) {
        if (u == null) {
            return null;
        }
        String src = scopeKey(repo, u.srcKey());
        if (src.equals(u.srcKey())) {
            return u;
        }
        return new UnresolvedRef(u.filePath(), u.line(), src, u.calleeName(), u.receiverHint(), u.reason());
    }

    public List<UnresolvedRef> scopeUnresolved(List<UnresolvedRef> refs, String repo) {
        if (refs == null || refs.isEmpty()) {
            return refs == null ? List.of() : refs;
        }
        List<UnresolvedRef> out = new ArrayList<>(refs.size());
        for (UnresolvedRef u : refs) {
            out.add(scopeUnresolved(u, repo));
        }
        return out;
    }

    public AnnotationRecord scopeAnnotation(AnnotationRecord a, String repo) {
        if (a == null) {
            return null;
        }
        String sk = scopeKey(repo, a.symbolKey());
        if (Objects.equals(sk, a.symbolKey())) {
            return a;
        }
        return new AnnotationRecord(sk, a.filePath(), a.name(), a.arguments(), a.line());
    }

    public List<AnnotationRecord> scopeAnnotations(List<AnnotationRecord> annotations, String repo) {
        if (annotations == null || annotations.isEmpty()) {
            return annotations == null ? List.of() : annotations;
        }
        List<AnnotationRecord> out = new ArrayList<>(annotations.size());
        for (AnnotationRecord a : annotations) {
            out.add(scopeAnnotation(a, repo));
        }
        return out;
    }

    /** 外部父类型记录（child_key 为发起继承的符号 key，需跟随隔离改写；父类型 FQN 为外部名保持原样）。 */
    public GraphStore.ExternalRef scopeExternal(GraphStore.ExternalRef ref, String repo) {
        if (ref == null) {
            return null;
        }
        String ck = scopeKey(repo, ref.childKey());
        if (ck.equals(ref.childKey())) {
            return ref;
        }
        return new GraphStore.ExternalRef(ck, ref.parentFqn(), ref.edgeKind(), ref.filePath(), ref.line());
    }

    public List<GraphStore.ExternalRef> scopeExternals(List<GraphStore.ExternalRef> refs, String repo) {
        if (refs == null || refs.isEmpty()) {
            return refs == null ? List.of() : refs;
        }
        List<GraphStore.ExternalRef> out = new ArrayList<>(refs.size());
        for (GraphStore.ExternalRef r : refs) {
            out.add(scopeExternal(r, repo));
        }
        return out;
    }

    public List<Scoped> scopedEntries() {
        return scopedEntries;
    }

    public List<Conflict> conflicts() {
        return conflicts;
    }

    /** 隔离决策签名（用于与库中记录比较，判断是否需要全量重建）；无隔离返回 null。 */
    public String signature() {
        if (scopedEntries.isEmpty()) {
            return null;
        }
        List<Object> items = new ArrayList<>(scopedEntries.size());
        for (Scoped s : scopedEntries) {
            items.add(Json.obj("key", s.key(), "repo", s.repo(), "scoped", s.scopedKey()));
        }
        return Json.compact(items);
    }

    /** 供 meta 展示的条目 JSON（最多 200 条，含总数）。 */
    public String entriesJson() {
        List<Object> items = new ArrayList<>();
        for (Scoped s : scopedEntries) {
            if (items.size() >= 200) {
                break;
            }
            items.add(Json.obj("key", s.key(), "repo", s.repo(), "scoped", s.scopedKey()));
        }
        return Json.compact(Json.obj("count", scopedEntries.size(), "items", items));
    }
}
