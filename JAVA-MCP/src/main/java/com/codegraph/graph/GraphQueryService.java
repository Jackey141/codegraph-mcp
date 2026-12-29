package com.codegraph.graph;

import com.codegraph.coverage.CoverageLoader;
import com.codegraph.coverage.LoadedCoverage;
import com.codegraph.model.CoverageRecord;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.Symbol;
import com.codegraph.model.SymbolKind;
import com.codegraph.util.Json;
import com.codegraph.util.Text;
import com.codegraph.util.TokenBudget;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 图谱查询服务：MCP 工具与 CLI 共用同一套实现。
 *
 * <p>每次调用都从 DB 现查，不依赖常驻会话状态（MCP 客户端重连 / 索引更新后立即生效）。
 *
 * <p>P0-1：每个查询结果附带 {@code graph} 状态块（indexedAt / stale / commit / coverage），
 * 每条边带 {@code tier}（证据层级），stats 输出 tier 分布与未解析引用统计。
 * <p>P0-2：所有查询支持输出预算（{@code maxTokens}，超预算按 源码 → 关系 → 尾部条目 顺序裁剪，
 * 返回 {@code budget{maxTokens,estimatedTokens,truncated,omitted,next}}）；{@code explore} 支持
 * {@code detail=brief|normal|full}；所有查询支持 {@code compact} 精简输出。
 */
public final class GraphQueryService {

    private static final Set<EdgeKind> IMPACT_KINDS = EnumSet.of(
            EdgeKind.CALLS, EdgeKind.EXTENDS, EdgeKind.IMPLEMENTS, EdgeKind.REFERENCES_TYPE, EdgeKind.DISPATCHES_TO);
    private static final Set<EdgeKind> CALL_KINDS = EnumSet.of(EdgeKind.CALLS);
    private static final Pattern SPLIT = Pattern.compile("[^A-Za-z0-9_]+");
    private static final Set<String> STOPWORDS = Set.of(
            "the", "a", "an", "how", "does", "do", "who", "what", "where", "which", "when", "why",
            "is", "are", "was", "were", "of", "in", "on", "to", "for", "and", "or", "not", "with",
            "from", "by", "this", "that", "it", "its", "code", "method", "methods", "class", "classes",
            "function", "functions", "java", "file", "files", "find", "show", "list", "all", "about",
            "into", "me", "please", "explain", "call", "calls", "caller", "callers", "impact", "test",
            "tests", "affected", "use", "used", "using", "work", "works", "search", "lookup", "get");
    private static final int MAX_SOURCE_LINES = 60;
    private static final int MAX_SOURCE_LINES_FULL = 120;
    /** context pack 里参与分组/源码/影响摘要计算的最高分符号数（其余匹配只在 matches 里列出）。 */
    private static final int PACK_MAX_SYMBOLS = 3;
    /** affected-tests / change-context / context pack 共用的口径提示。 */
    static final String CAVEAT_TESTS = "静态调用可达 ≠ 运行时覆盖率：动态调用、反射、框架回调、参数化测试可能漏报；高风险改动建议运行全部测试（run_all）。";
    /** P2：带覆盖率时的补充口径。 */
    static final String CAVEAT_COVERAGE = "覆盖率证据来自 JaCoCo 报告：聚合报告无法归因到具体测试（需按测试拆分的报告才能标 coverage/both）；覆盖率可能在改动后过期；CI 请保留 runAllFallback 或先用 --shadow 观察。";
    /** P2：未提供覆盖率时的补充口径。 */
    static final String CAVEAT_NO_COVERAGE = "未提供 JaCoCo 覆盖率（--coverage 可提升置信度）；runAllFallback=true：不要仅凭静态结果跳过其余测试。";
    private static final String META_REPO_ROOT = "repo_root";
    private static final String META_LAST_INDEXED_AT = "last_indexed_at";
    private static final String META_INDEXED_AT = "indexed_at";
    private static final String META_GIT_COMMIT = "git_commit";
    private static final String META_GIT_DIRTY = "git_dirty";
    private static final String META_RESOLVER_MODE = "resolver_mode";

    /** 过期检查缓存时长：避免 MCP 连续调用时每次都遍历仓库。 */
    private static final long STALE_CACHE_MS = 2000;
    private static final int STALE_WALK_LIMIT = 20000;

    private final GraphStore store;
    private final String dbPath;
    private volatile long staleCheckedAt;
    private volatile String staleCacheKey;
    private volatile boolean staleCacheValue;

    public GraphQueryService(GraphStore store, String dbPath) {
        this.store = store;
        this.dbPath = dbPath;
    }

    // ================================================================== explore

    /** 兼容旧签名：detail=normal，mode=auto，maxTokens 不限，compact=false。 */
    public Map<String, Object> explore(String query, int limit, boolean includeSource) {
        return explore(query, limit, includeSource, "normal", "auto", 0, false);
    }

    /** 兼容 v0.2 初版签名：mode=auto。 */
    public Map<String, Object> explore(String query, int limit, boolean includeSource, String detail, int maxTokens, boolean compact) {
        return explore(query, limit, includeSource, detail, "auto", maxTokens, compact);
    }

    /**
     * explore：按关键字/符号名检索符号，并按 mode 编排上下文包（P0-3）。
     *
     * <ul>
     *   <li>{@code symbol}：只返回符号匹配（定位、源码切片、一跳关系），与 v0.2 初版一致</li>
     *   <li>{@code auto}（默认）：符号匹配 + context pack（按文件分组源码、调用链 callPaths、影响摘要 impact、相关测试 tests、nextSteps）</li>
     *   <li>{@code flow}：以调用链为主（每条链最多 4 跳、2 分支），链上符号一并给出源码</li>
     *   <li>{@code area}：按包/类型看区域概览（匹配类型按包分组，给出包内类型清单与源码）</li>
     * </ul>
     *
     * @param detail    brief（无源码、关系最多 3）/ normal（默认，源码 60 行、关系最多 5）/ full（源码 120 行、关系最多 8、含 javadoc）
     * @param mode      auto | symbol | flow | area | fts | docs
     * @param maxTokens 输出预算；<=0 表示不限制
     * @param compact   精简输出：符号压成 {key,kind,name,file,line}，去掉源码/关系/签名
     */
    public Map<String, Object> explore(String query, int limit, boolean includeSource, String detail, String mode, int maxTokens, boolean compact) {
        String dt = normalizeDetail(detail);
        String md = normalizeMode(mode);
        int lim = clamp(limit, 1, 50);
        boolean wantSource = includeSource && !dt.equals("brief");
        int maxRel = switch (dt) {
            case "brief" -> 3;
            case "full" -> 8;
            default -> 5;
        };
        int maxSrcLines = dt.equals("full") ? MAX_SOURCE_LINES_FULL : MAX_SOURCE_LINES;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("query", query);
        out.put("mode", md);
        String repoRoot = store.getMeta(META_REPO_ROOT).orElse(null);
        if (repoRoot != null) {
            out.put("repo", repoRoot);
        }
        if (query == null || query.isBlank()) {
            out.put("error", "query 不能为空");
            return finish(out, maxTokens, compact, "matches", null, exploreTrimmer());
        }
        if ("docs".equals(md)) {
            return exploreDocs(query, lim, out, maxTokens, compact);
        }
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<String> tokens = tokens(query);
        List<String> terms = new ArrayList<>(tokens);
        terms.add(q);

        List<Object> params = new ArrayList<>();
        StringBuilder where = new StringBuilder();
        Set<String> seenTerms = new HashSet<>();
        int added = 0;
        for (String t : terms) {
            if (t.isBlank() || t.length() > 80 || t.contains(" ") || !seenTerms.add(t)) {
                continue;
            }
            if (added > 0) {
                where.append(" OR ");
            }
            where.append("lower(name) LIKE ? ESCAPE '\\' OR lower(qualified_name) LIKE ? ESCAPE '\\'");
            String p = "%" + escapeLike(t) + "%";
            params.add(p);
            params.add(p);
            if (++added >= 8) {
                break;
            }
        }
        List<Symbol> candidates = added == 0 ? List.of() : store.findSymbols(where.toString(), params, "LIMIT 3000");

        String qLast = q.contains(".") ? q.substring(q.lastIndexOf('.') + 1) : q;
        List<Scored> scored = new ArrayList<>();
        Map<String, String> ftsSnippets = null;
        if ("fts".equals(md)) {
            ftsSnippets = new LinkedHashMap<>();
            List<GraphStore.FtsHit> hits = store.searchSymbolFts(query, lim * 3 + 5);
            if (!hits.isEmpty()) {
                Map<String, Symbol> byKey = new HashMap<>();
                for (Symbol s : store.findByKeys(hits.stream().map(GraphStore.FtsHit::symbolKey).toList())) {
                    byKey.put(s.key(), s);
                }
                int rank = 0;
                for (GraphStore.FtsHit h : hits) {
                    Symbol s = byKey.get(h.symbolKey());
                    if (s != null) {
                        scored.add(new Scored(s, 1000.0 - rank));
                        ftsSnippets.put(s.key(), h.snippet() == null ? "" : h.snippet());
                        rank++;
                    }
                }
            }
        } else {
            for (Symbol s : candidates) {
                double score = score(q, qLast, tokens, s);
                if (score > 0) {
                    scored.add(new Scored(s, score));
                }
            }
        }
        scored.sort((a, b) -> {
            int c = Double.compare(b.score, a.score);
            if (c != 0) {
                return c;
            }
            c = Integer.compare(kindRank(a.symbol.kind()), kindRank(b.symbol.kind()));
            if (c != 0) {
                return c;
            }
            return a.symbol.key().compareTo(b.symbol.key());
        });

        out.put("candidateCount", scored.size());
        List<Object> matches = new ArrayList<>();
        List<Symbol> topSymbols = new ArrayList<>();
        for (int i = 0; i < scored.size() && i < lim; i++) {
            Symbol s = scored.get(i).symbol;
            if (topSymbols.size() < PACK_MAX_SYMBOLS) {
                topSymbols.add(s);
            }
            Map<String, Object> m = symbolMap(s);
            if (dt.equals("full")) {
                if (s.javadoc() != null && !s.javadoc().isBlank()) {
                    m.put("javadoc", s.javadoc());
                }
                if (s.modifiers() != null && !s.modifiers().isBlank()) {
                    m.put("modifiers", s.modifiers());
                }
                if (s.returnType() != null) {
                    m.put("returnType", s.returnType());
                }
            }
            m.put("score", round1(scored.get(i).score));
            if (ftsSnippets != null && !ftsSnippets.getOrDefault(s.key(), "").isEmpty()) {
                m.put("snippet", ftsSnippets.get(s.key()));
            }
            m.put("relations", relations(s.key(), maxRel));
            if (wantSource && repoRoot != null) {
                String src = readSource(repoRoot, s, maxSrcLines);
                if (src != null) {
                    m.put("source", src);
                }
            }
            matches.add(m);
        }
        out.put("matches", matches);
        if (matches.isEmpty()) {
            List<Symbol> sample = store.findSymbols(
                    "kind IN ('CLASS','INTERFACE','ENUM','RECORD')", List.of(), "ORDER BY symbol_key LIMIT 8");
            if (sample.isEmpty()) {
                out.put("hint", "图谱为空：请先执行 codegraph index <repo> 建立索引。");
            } else {
                List<String> names = sample.stream().map(Symbol::key).toList();
                out.put("hint", "没有匹配的符号。请尝试更精确的类名/方法名关键字；图谱中的类型示例: " + String.join(", ", names));
            }
            if (!md.equals("symbol")) {
                List<Object> steps = new ArrayList<>();
                if (sample.isEmpty()) {
                    String repoHint = store.getMeta("repo_root").orElse("<repo>");
                    steps.add("codegraph index " + repoHint + " --full");
                    steps.add("codegraph stats");
                } else {
                    steps.add("codegraph explore \"" + sanitizeForHint(sample.get(0).key()) + "\" --mode area --detail brief");
                    steps.add("codegraph stats");
                    steps.add("codegraph explore \"" + sanitizeForHint(query) + "\" --mode symbol --detail brief --max-tokens 8000");
                }
                out.put("nextSteps", steps);
            }
        } else if (!md.equals("symbol")) {
            if (md.equals("area")) {
                buildAreaPack(out, topSymbols, query, wantSource, maxSrcLines, repoRoot);
            } else {
                buildContextPack(out, topSymbols, md, query, wantSource, maxSrcLines, repoRoot);
            }
        }
        String next = "codegraph explore \"" + sanitizeForHint(query) + "\" --detail brief --limit " + Math.min(lim, 3)
                + " --max-tokens " + Math.max(maxTokens * 2, 8000);
        return finish(out, maxTokens, compact, "matches", next, exploreTrimmer());
    }

    /** v0.6.0：文档检索（Javadoc / Markdown / ADR），返回文档片段与关联符号。 */
    private Map<String, Object> exploreDocs(String query, int lim, Map<String, Object> out, int maxTokens, boolean compact) {
        List<Map<String, Object>> docs = store.searchDocuments(query, lim);
        out.put("documents", docs);
        out.put("documentCount", docs.size());
        List<Object> matches = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Map<String, Object> d : docs) {
            Object sk = d.get("symbolKey");
            if (sk instanceof String key && !key.isBlank() && seen.add(key)) {
                List<Symbol> found = store.findByKeys(List.of(key));
                if (!found.isEmpty()) {
                    Map<String, Object> m = symbolMap(found.get(0));
                    m.put("document", d.get("docKey"));
                    matches.add(m);
                }
            }
        }
        out.put("matches", matches);
        if (docs.isEmpty()) {
            out.put("hint", "没有匹配的文档（Javadoc / Markdown / ADR 在 index 时写入 documents 表）；可先执行 codegraph index <repo> --full，或用 --mode auto 检索符号。");
        }
        return finish(out, maxTokens, compact, "documents", null);
    }

    // ------------------------------------------------------------------ P0-3 context pack

    /**
     * 组装 context pack（auto / flow）：
     * files（按文件分组源码）+ callPaths（调用链）+ impact（影响摘要）+ tests（相关测试）+ nextSteps。
     * 只使用图谱里已有的边，不猜测；数量都有上限，超出由预算裁剪兜底。
     */
    private void buildContextPack(Map<String, Object> out, List<Symbol> top, String mode, String query,
                                  boolean wantSource, int maxSrcLines, String repoRoot) {
        boolean flow = "flow".equals(mode);
        List<Symbol> roots = chainRoots(top);
        List<List<String>> chains = callChains(roots, flow ? 3 : 1, flow ? 4 : 3, flow ? 8 : 6, flow ? 3 : 4);

        // flow 模式把链上的其他符号也纳入 files 分组（限制数量，避免大图把预算吃光）
        LinkedHashMap<String, Symbol> chainSymbols = new LinkedHashMap<>();
        if (flow) {
            for (List<String> chain : chains) {
                for (String k : chain) {
                    if (chainSymbols.size() >= 10) {
                        break;
                    }
                    chainSymbols.putIfAbsent(k, null);
                }
            }
            Map<String, Symbol> resolved = byKeys(chainSymbols.keySet());
            for (String k : new ArrayList<>(chainSymbols.keySet())) {
                chainSymbols.put(k, resolved.get(k));
            }
        }

        LinkedHashMap<String, List<Symbol>> byFile = new LinkedHashMap<>();
        for (Symbol s : top) {
            byFile.computeIfAbsent(s.filePath(), k -> new ArrayList<>()).add(s);
        }
        for (Symbol s : chainSymbols.values()) {
            if (s == null) {
                continue;
            }
            List<Symbol> list = byFile.get(s.filePath());
            if (list == null) {
                if (byFile.size() >= 10) {
                    continue;
                }
                list = new ArrayList<>();
                byFile.put(s.filePath(), list);
            }
            if (!list.contains(s)) {
                list.add(s);
            }
        }
        out.put("files", filesSection(byFile, wantSource, maxSrcLines * 2, repoRoot));
        if (!chains.isEmpty()) {
            out.put("callPaths", new ArrayList<Object>(chains));
        }

        // 影响摘要与相关测试（与 impact / affected-tests 同一套图遍历口径）；排除测试根，避免测试自身挡住同名调用方
        List<Symbol> topProd = top.stream().filter(s -> !s.test()).toList();
        List<String> impactRoots = expandRoots(topProd.isEmpty() ? top : topProd);
        List<Hit> impactHits = reverseBfs(impactRoots, 3, 40, IMPACT_KINDS);
        Map<String, Symbol> impSyms = byKeys(impactHits.stream().map(h -> h.edge().srcKey()).distinct().toList());
        List<Object> impactTop = new ArrayList<>();
        for (Hit h : impactHits) {
            if (impactTop.size() >= 6) {
                break;
            }
            Symbol s = impSyms.get(h.edge().srcKey());
            if (s == null) {
                continue;
            }
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("key", s.key());
            e.put("kind", s.kind().name());
            e.put("name", s.name());
            e.put("file", s.filePath());
            e.put("line", s.startLine());
            e.put("distance", h.distance());
            e.put("edgeKind", h.edge().kind());
            impactTop.add(e);
        }
        out.put("impact", Json.obj("count", impactHits.size(), "top", impactTop));

        List<Hit> testHits = reverseBfs(impactRoots, 6, 120, IMPACT_KINDS);
        Map<String, Symbol> testSyms = byKeys(testHits.stream().map(h -> h.edge().srcKey()).distinct().toList());
        LinkedHashMap<String, Map<String, Object>> tests = new LinkedHashMap<>();
        for (Hit h : testHits) {
            if (tests.size() >= 6) {
                break;
            }
            Symbol s = testSyms.get(h.edge().srcKey());
            if (s == null || !s.test() || !(s.kind().isCallable() || s.isType()) || tests.containsKey(s.key())) {
                continue;
            }
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("testClass", s.isType() ? s.key() : s.parentKey());
            if (!s.isType()) {
                e.put("testMethod", s.name());
            }
            e.put("file", s.filePath());
            e.put("line", s.startLine());
            e.put("distance", h.distance());
            e.put("reachedThrough", h.edge().dstKey());
            e.put("risk", testRisk(h.distance()));
            tests.put(s.key(), e);
        }
        out.put("tests", new ArrayList<>(tests.values()));

        List<Object> steps = new ArrayList<>();
        Symbol first = top.get(0);
        String k = sanitizeForHint(first.key());
        steps.add("codegraph callers \"" + k + "\" --depth 2 --compact");
        steps.add("codegraph impact \"" + k + "\" --depth 3 --compact");
        steps.add("codegraph affected-tests \"" + k + "\" --depth 4");
        steps.add("codegraph explore \"" + sanitizeForHint(query) + "\" --mode " + (flow ? "area" : "flow") + " --detail brief");
        out.put("nextSteps", steps);
    }

    /**
     * 区域概览（area）：把匹配到的类型按包分组并补全同包类型，给出包内类型清单与源码。
     */
    private void buildAreaPack(Map<String, Object> out, List<Symbol> top, String query,
                               boolean wantSource, int maxSrcLines, String repoRoot) {
        List<Symbol> matchedTypes = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Symbol s : top) {
            if (s.isType() && seen.add(s.key())) {
                matchedTypes.add(s);
            }
        }
        if (matchedTypes.isEmpty()) {
            // 查询可能直接是包名或纯关键字：按 qualified_name 模糊找类型
            List<String> toks = tokens(query);
            List<Object> params = new ArrayList<>();
            StringBuilder where = new StringBuilder("kind IN ('CLASS','INTERFACE','ENUM','RECORD','ANNOTATION') AND (");
            for (int i = 0; i < toks.size(); i++) {
                if (i > 0) {
                    where.append(" OR ");
                }
                where.append("lower(qualified_name) LIKE ? ESCAPE '\\'");
                params.add("%" + escapeLike(toks.get(i)) + "%");
            }
            where.append(")");
            if (!toks.isEmpty()) {
                for (Symbol s : store.findSymbols(where.toString(), params, "ORDER BY qualified_name LIMIT 40")) {
                    if (seen.add(s.key())) {
                        matchedTypes.add(s);
                    }
                }
            }
        }

        LinkedHashMap<String, List<Symbol>> byPkg = new LinkedHashMap<>();
        for (Symbol t : matchedTypes) {
            byPkg.computeIfAbsent(packageOf(t), k -> new ArrayList<>()).add(t);
        }
        List<Object> packages = new ArrayList<>();
        List<Symbol> fileSymbols = new ArrayList<>();
        int totalTypes = 0;
        int pkgCount = 0;
        for (Map.Entry<String, List<Symbol>> e : byPkg.entrySet()) {
            if (pkgCount >= 8) {
                break;
            }
            pkgCount++;
            List<Symbol> pkgTypes = new ArrayList<>(e.getValue());
            // 补全同包其他类型（每包最多 10 个）
            if (pkgTypes.size() < 10) {
                for (Symbol s : store.findSymbols(
                        "kind IN ('CLASS','INTERFACE','ENUM','RECORD','ANNOTATION') AND qualified_name LIKE ? ESCAPE '\\'",
                        List.of(escapeLike(e.getKey()) + ".%"), "ORDER BY symbol_key LIMIT 30")) {
                    if (pkgTypes.size() >= 10) {
                        break;
                    }
                    if (packageOf(s).equals(e.getKey()) && !pkgTypes.contains(s)) {
                        pkgTypes.add(s);
                    }
                }
            }
            pkgTypes.sort(Comparator.comparing(Symbol::key));
            List<Object> types = new ArrayList<>();
            int n = 0;
            for (Symbol t : pkgTypes) {
                if (n >= 10) {
                    break;
                }
                n++;
                types.add(Json.obj("key", t.key(), "kind", t.kind().name(), "name", t.name(),
                        "file", t.filePath(), "line", t.startLine(), "test", t.test()));
                if (fileSymbols.size() < 6 && !t.test() && top.contains(t)) {
                    fileSymbols.add(t);
                }
            }
            totalTypes += pkgTypes.size();
            packages.add(Json.obj("package", e.getKey(), "typeCount", pkgTypes.size(), "types", types));
        }
        out.put("area", Json.obj("packages", packages, "packageCount", packages.size(), "typeCount", totalTypes));

        if (!fileSymbols.isEmpty()) {
            LinkedHashMap<String, List<Symbol>> byFile = new LinkedHashMap<>();
            for (Symbol s : fileSymbols) {
                byFile.computeIfAbsent(s.filePath(), k -> new ArrayList<>()).add(s);
            }
            out.put("files", filesSection(byFile, wantSource, maxSrcLines * 2, repoRoot));
        }
        List<Object> steps = new ArrayList<>();
        if (!top.isEmpty()) {
            String k = sanitizeForHint(top.get(0).key());
            steps.add("codegraph explore \"" + k + "\" --mode flow --detail brief");
            steps.add("codegraph impact \"" + k + "\" --depth 3 --compact");
        }
        steps.add("codegraph stats");
        out.put("nextSteps", steps);
    }

    /** 调用链起点：优先非测试的可调用符号；类型则展开其方法/构造器；若只有测试则退回全部。 */
    private List<Symbol> chainRoots(List<Symbol> top) {
        List<Symbol> out = new ArrayList<>();
        List<Symbol> tests = new ArrayList<>();
        for (Symbol s : top) {
            if (s.kind().isCallable()) {
                (s.test() ? tests : out).add(s);
            } else if (s.isType()) {
                for (Symbol c : store.childrenOf(s.key())) {
                    if (c.kind().isCallable() && out.size() < 6) {
                        (c.test() ? tests : out).add(c);
                    }
                }
            }
        }
        if (out.isEmpty()) {
            out.addAll(tests);
        }
        return out;
    }

    /**
     * 沿出向 CALLS 边做有界 BFS，产出从根到每个可达节点的调用链（短链在前，便于在有限预算内先看到主要调用）。
     * 每层最多 maxBranch 个目标（构造器排在最后，减少 new 语句噪声），总链数不超过 maxChains。
     */
    private List<List<String>> callChains(List<Symbol> roots, int maxRoots, int maxDepth, int maxChains, int maxBranch) {
        List<List<String>> out = new ArrayList<>();
        Set<String> emitted = new HashSet<>();
        for (int r = 0; r < roots.size() && r < maxRoots && out.size() < maxChains; r++) {
            Symbol root = roots.get(r);
            Map<String, String> parent = new LinkedHashMap<>();
            Map<String, Integer> depth = new LinkedHashMap<>();
            Set<String> visited = new HashSet<>();
            java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
            visited.add(root.key());
            depth.put(root.key(), 0);
            queue.add(root.key());
            while (!queue.isEmpty() && out.size() < maxChains) {
                String cur = queue.poll();
                int d = depth.getOrDefault(cur, 0);
                if (d >= maxDepth) {
                    continue;
                }
                List<Edge> edges = store.findEdgesFrom(List.of(cur), CALL_KINDS);
                if (edges.isEmpty()) {
                    continue;
                }
                Map<String, Symbol> dsts = byKeys(edges.stream().map(Edge::dstKey).distinct().toList());
                edges.sort(Comparator.comparingInt((Edge e) -> {
                            Symbol s = dsts.get(e.dstKey());
                            return s != null && s.kind() == SymbolKind.CONSTRUCTOR ? 1 : 0;
                        }).thenComparingInt(Edge::line).thenComparing(Edge::dstKey));
                int taken = 0;
                for (Edge e : edges) {
                    if (taken >= maxBranch || out.size() >= maxChains) {
                        break;
                    }
                    Symbol dst = dsts.get(e.dstKey());
                    if (dst == null || dst.test() || !visited.add(e.dstKey())) {
                        continue;
                    }
                    taken++;
                    parent.put(e.dstKey(), cur);
                    depth.put(e.dstKey(), d + 1);
                    List<String> chain = new ArrayList<>();
                    String node = e.dstKey();
                    while (node != null) {
                        chain.add(0, node);
                        node = parent.get(node);
                    }
                    if (emitted.add(String.join(">", chain))) {
                        out.add(chain);
                    }
                    queue.add(e.dstKey());
                }
            }
        }
        return out;
    }

    /** 按文件分组的源码段：每项 {file, symbols:[key...], source?}（合并重叠/相邻区间，总行数有上限）。 */
    private List<Object> filesSection(LinkedHashMap<String, List<Symbol>> byFile, boolean wantSource, int maxLinesTotal, String repoRoot) {
        List<Object> files = new ArrayList<>();
        for (Map.Entry<String, List<Symbol>> e : byFile.entrySet()) {
            List<Symbol> syms = new ArrayList<>(e.getValue());
            syms.sort(Comparator.comparingInt(Symbol::startLine));
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("file", e.getKey());
            List<Object> keys = new ArrayList<>();
            List<Object> ranges = new ArrayList<>();
            for (Symbol s : syms) {
                keys.add(s.key());
                ranges.add(Json.arr(s.startLine(), s.endLine()));
            }
            f.put("symbols", keys);
            f.put("ranges", ranges);
            if (wantSource && repoRoot != null) {
                String src = readMergedSource(repoRoot, e.getKey(), syms, maxLinesTotal);
                if (src != null) {
                    f.put("source", src);
                }
            }
            files.add(f);
        }
        return files;
    }

    /** 读取同一文件中多个符号的源码并合并重叠/相邻区间；超出总行数上限时截断并标注。 */
    private static String readMergedSource(String repoRoot, String relFile, List<Symbol> syms, int maxLinesTotal) {
        try {
            Path p = Path.of(repoRoot).resolve(relFile);
            if (!Files.isRegularFile(p)) {
                return null;
            }
            String[] lines = Text.read(p).split("\\r?\\n", -1);
            List<int[]> ranges = new ArrayList<>();
            for (Symbol s : syms) {
                int from = Math.max(1, s.startLine());
                int to = Math.min(lines.length, s.endLine());
                if (to < from) {
                    continue;
                }
                if (!ranges.isEmpty() && from <= ranges.get(ranges.size() - 1)[1] + 1) {
                    ranges.get(ranges.size() - 1)[1] = Math.max(ranges.get(ranges.size() - 1)[1], to);
                } else {
                    ranges.add(new int[]{from, to});
                }
            }
            if (ranges.isEmpty()) {
                return null;
            }
            StringBuilder sb = new StringBuilder();
            int used = 0;
            for (int[] r : ranges) {
                if (used >= maxLinesTotal) {
                    sb.append("... (更多片段被省略)\n");
                    break;
                }
                int last = Math.min(r[1], r[0] + (maxLinesTotal - used) - 1);
                for (int i = r[0]; i <= last; i++) {
                    sb.append(lines[i - 1]).append('\n');
                }
                used += last - r[0] + 1;
                if (last < r[1]) {
                    sb.append("... (truncated, 完整范围 ").append(r[0]).append('-').append(r[1]).append(" 行)\n");
                }
            }
            return sb.length() == 0 ? null : sb.toString().stripTrailing();
        } catch (IOException | RuntimeException e) {
            // repo_root 元数据损坏（非法路径）时按无源码处理，不中断查询
            return null;
        }
    }

    private static String packageOf(Symbol s) {
        String qn = s.qualifiedName();
        int i = qn.lastIndexOf('.');
        return i > 0 ? qn.substring(0, i) : "";
    }

    /** 静态可达测试的风险分级：1 跳 HIGH / 2 跳 MEDIUM / 更远 LOW（口径：距离越近越可能真正覆盖）。 */
    static String testRisk(int distance) {
        if (distance <= 1) {
            return "HIGH";
        }
        return distance == 2 ? "MEDIUM" : "LOW";
    }

    static String testReason(int distance, String reachedThrough) {
        if (distance <= 1) {
            return "测试直接调用目标符号";
        }
        return "经 " + (distance - 1) + " 跳调用到达（" + reachedThrough + "）";
    }

    /** 测试到目标的到达路径（key 链，最多 12 个节点）。 */
    static List<String> chainKeys(String startKey, Map<String, Hit> hitsBySrc) {
        List<String> chain = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String cur = startKey;
        chain.add(cur);
        seen.add(cur);
        while (chain.size() < 12) {
            Hit h = hitsBySrc.get(cur);
            if (h == null) {
                break;
            }
            String next = h.edge().dstKey();
            chain.add(next);
            if (!seen.add(next)) {
                break;
            }
            cur = next;
        }
        return chain;
    }

    /** explore 专用裁剪顺序：files 源码 → matches 源码 → matches 关系 → callPaths → tests → impact.top → area → files → nextSteps → matches 尾部。 */
    private static BudgetTrimmer exploreTrimmer() {
        return (out, c) -> {
            if (dropMapField(out.get("files"), "source", c)) {
                return true;
            }
            if (dropMapField(out.get("matches"), "source", c)) {
                return true;
            }
            if (dropRelations(out.get("matches"), c)) {
                return true;
            }
            if (dropTail(out, "callPaths", c)) {
                return true;
            }
            if (dropTail(out, "tests", c)) {
                return true;
            }
            if (dropImpactTop(out, c)) {
                return true;
            }
            if (dropArea(out, c)) {
                return true;
            }
            if (dropTail(out, "files", c)) {
                return true;
            }
            if (dropTail(out, "nextSteps", c)) {
                return true;
            }
            return dropTail(out, "matches", c);
        };
    }

    @SuppressWarnings("unchecked")
    private static boolean dropMapField(Object listObj, String field, int[] c) {
        if (!(listObj instanceof List<?> l)) {
            return false;
        }
        List<Object> list = (List<Object>) l;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i) instanceof Map<?, ?> m0) {
                Map<String, Object> m = (Map<String, Object>) m0;
                if (m.containsKey(field)) {
                    m.remove(field);
                    c[0]++;
                    return true;
                }
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static boolean dropRelations(Object listObj, int[] c) {
        if (!(listObj instanceof List<?> l)) {
            return false;
        }
        List<Object> list = (List<Object>) l;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i) instanceof Map<?, ?> m0) {
                Map<String, Object> m = (Map<String, Object>) m0;
                if (m.get("relations") instanceof List<?> rel && !rel.isEmpty()) {
                    c[1] += rel.size();
                    m.remove("relations");
                    return true;
                }
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    static boolean dropTail(Map<String, Object> out, String key, int[] c) {
        if (!(out.get(key) instanceof List<?> l)) {
            return false;
        }
        List<Object> list = (List<Object>) l;
        if (list.isEmpty()) {
            return false;
        }
        list.remove(list.size() - 1);
        c[2]++;
        return true;
    }

    @SuppressWarnings("unchecked")
    private static boolean dropImpactTop(Map<String, Object> out, int[] c) {
        if (!(out.get("impact") instanceof Map<?, ?> im0)) {
            return false;
        }
        Map<String, Object> im = (Map<String, Object>) im0;
        if (im.get("top") instanceof List<?> tl0 && !((List<?>) tl0).isEmpty()) {
            List<Object> top = (List<Object>) tl0;
            top.remove(top.size() - 1);
            c[2]++;
            if (top.isEmpty()) {
                im.remove("top");
            }
            return true;
        }
        out.remove("impact");
        c[2]++;
        return true;
    }

    @SuppressWarnings("unchecked")
    private static boolean dropArea(Map<String, Object> out, int[] c) {
        if (!(out.get("area") instanceof Map<?, ?> am0)) {
            return false;
        }
        Map<String, Object> am = (Map<String, Object>) am0;
        if (!(am.get("packages") instanceof List<?> pl0)) {
            return false;
        }
        List<Object> pkgs = (List<Object>) pl0;
        if (pkgs.isEmpty()) {
            out.remove("area");
            c[2]++;
            return true;
        }
        if (pkgs.get(pkgs.size() - 1) instanceof Map<?, ?> last0 && last0.get("types") instanceof List<?> tl0) {
            List<Object> tl = (List<Object>) tl0;
            if (tl.size() > 1) {
                tl.remove(tl.size() - 1);
                c[2]++;
                return true;
            }
        }
        pkgs.remove(pkgs.size() - 1);
        c[2]++;
        return true;
    }

    // ================================================================== callers

    /** 兼容旧签名：maxTokens 不限，compact=false。 */
    public Map<String, Object> callers(String symbol, int depth, int limit) {
        return callers(symbol, depth, limit, 0, false);
    }

    /** 反向调用链：谁（直接/间接）调用了该符号（默认含接口/父类方法→实现方法的分发扩展）。 */
    public Map<String, Object> callers(String symbol, int depth, int limit, int maxTokens, boolean compact) {
        return callers(symbol, depth, limit, maxTokens, compact, true);
    }

    /**
     * @param includeImplementations 为 true（默认）时把调用关系沿 DISPATCHES_TO 双向扩展：
     *                               查实现方法会连同「通过接口/父类方法的调用」一起返回，查接口方法也包含直接调实现方法的调用。
     */
    public Map<String, Object> callers(String symbol, int depth, int limit, int maxTokens, boolean compact,
                                       boolean includeImplementations) {
        int d = clamp(depth, 1, 3);
        int lim = clamp(limit, 1, 200);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("symbol", symbol);
        List<Symbol> targets = resolve(symbol == null ? "" : symbol);
        if (targets.isEmpty()) {
            return finish(notFound(out, symbol), maxTokens, compact, "callers", null);
        }
        out.put("resolved", targets.stream().map(GraphQueryService::brief).toList());
        List<String> roots = new ArrayList<>(targets.stream().map(Symbol::key).toList());
        if (includeImplementations) {
            roots = withDispatch(roots);
        }
        List<Hit> hits = reverseBfs(roots, d, lim, CALL_KINDS);
        Map<String, Symbol> syms = byKeys(hits.stream().map(h -> h.edge().srcKey()).distinct().toList());
        List<Object> callers = new ArrayList<>();
        for (Hit h : hits) {
            Symbol s = syms.get(h.edge().srcKey());
            if (s == null) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("distance", h.distance());
            m.put("symbol", symbolMap(s));
            m.put("callSite", Json.obj("file", h.edge().filePath(), "line", h.edge().line()));
            m.put("callsInto", h.edge().dstKey());
            m.put("confidence", h.edge().confidence());
            m.put("tier", h.edge().tier());
            callers.add(m);
        }
        out.put("depth", d);
        out.put("includeImplementations", includeImplementations);
        out.put("callerCount", callers.size());
        out.put("callers", callers);
        int unresolved = unresolvedForTargets(targets);
        if (unresolved > 0) {
            out.put("unresolvedCalls", unresolved);
        }
        if (callers.isEmpty()) {
            String note = "没有发现内部调用方：可能是入口方法、测试方法、通过反射/框架回调调用，或调用点接收者类型未能解析。";
            if (unresolved > 0) {
                note += "图谱中另有 " + unresolved + " 个同名未解析调用点（见 stats.unresolvedByReason），可能实际调用了它。";
            }
            out.put("note", note);
        }
        String next = "codegraph callers \"" + sanitizeForHint(symbol) + "\" --depth " + d + " --compact --limit "
                + Math.max(1, Math.min(lim, 20)) + " --max-tokens " + Math.max(maxTokens * 2, 8000);
        return finish(out, maxTokens, compact, "callers", next);
    }

    // ================================================================== impact

    /** 兼容旧签名：maxTokens 不限，compact=false。 */
    public Map<String, Object> impact(String symbol, int depth, int limit) {
        return impact(symbol, depth, limit, 0, false);
    }

    /** 改动影响面：反向遍历 CALLS / EXTENDS / IMPLEMENTS / REFERENCES_TYPE / DISPATCHES_TO，按距离分层列出受影响符号。 */
    public Map<String, Object> impact(String symbol, int depth, int limit, int maxTokens, boolean compact) {
        return impact(symbol, depth, limit, maxTokens, compact, true);
    }

    public Map<String, Object> impact(String symbol, int depth, int limit, int maxTokens, boolean compact,
                                      boolean includeImplementations) {
        int d = clamp(depth, 1, 6);
        int lim = clamp(limit, 1, 300);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("symbol", symbol);
        List<Symbol> targets = resolve(symbol == null ? "" : symbol);
        if (targets.isEmpty()) {
            return finish(notFound(out, symbol), maxTokens, compact, "impacted", null);
        }
        out.put("resolved", targets.stream().map(GraphQueryService::brief).toList());
        List<String> roots = expandRoots(targets, includeImplementations);
        List<Hit> hits = reverseBfs(roots, d, lim, IMPACT_KINDS);
        Map<String, Symbol> syms = byKeys(hits.stream().map(h -> h.edge().srcKey()).distinct().toList());
        List<Object> impacted = new ArrayList<>();
        Map<String, Integer> byDistance = new LinkedHashMap<>();
        for (Hit h : hits) {
            Symbol s = syms.get(h.edge().srcKey());
            if (s == null) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("distance", h.distance());
            m.put("edgeKind", h.edge().kind());
            m.put("symbol", symbolMap(s));
            m.put("dependsOn", h.edge().dstKey());
            m.put("callSite", Json.obj("file", h.edge().filePath(), "line", h.edge().line()));
            m.put("tier", h.edge().tier());
            impacted.add(m);
            byDistance.merge(String.valueOf(h.distance()), 1, Integer::sum);
        }
        out.put("depth", d);
        out.put("includeImplementations", includeImplementations);
        out.put("impactCount", impacted.size());
        out.put("countByDistance", byDistance);
        out.put("impacted", impacted);
        if (impacted.isEmpty()) {
            out.put("note", "没有发现依赖该符号的内部代码（可能是入口类、未被引用的方法，或依赖在外部库/动态调用中）。");
        }
        String next = "codegraph impact \"" + sanitizeForHint(symbol) + "\" --depth " + d + " --compact --limit "
                + Math.max(1, Math.min(lim, 20)) + " --max-tokens " + Math.max(maxTokens * 2, 8000);
        return finish(out, maxTokens, compact, "impacted", next);
    }

    // ================================================================== affected-tests

    /** 兼容旧签名：maxTokens 不限，compact=false。 */
    public Map<String, Object> affectedTests(String symbol, int depth, int limit) {
        return affectedTests(symbol, depth, limit, 0, false);
    }

    /** 受影响测试：影响面中标记为测试（test=true）的类/方法。 */
    public Map<String, Object> affectedTests(String symbol, int depth, int limit, int maxTokens, boolean compact) {
        return affectedTests(symbol, depth, limit, maxTokens, compact, true);
    }

    public Map<String, Object> affectedTests(String symbol, int depth, int limit, int maxTokens, boolean compact,
                                             boolean includeImplementations) {
        return affectedTests(symbol, depth, limit, maxTokens, compact, includeImplementations, null, false);
    }

    /**
     * 受影响测试（P2 覆盖率驱动）：静态反向可达 + 可选 JaCoCo 覆盖率证据。
     *
     * @param coverageSpec null=不使用覆盖率；""/@stored=使用库内已导入覆盖率；否则为 jacoco.xml/目录/label=path 列表
     * @param shadow       true 时附 shadow 块：建议运行集 vs 图中全部测试的差异（先观察再 gating）
     *
     * <p>每条测试的 {@code reason}：{@code static}（仅静态可达）、{@code coverage}（per-test 覆盖率证明执行过受影响符号，
     * 静态不可达）、{@code both}（两者皆有）；旧的可读理由在 {@code why}；{@code evidence{static,coverage}} 给出依据。
     * 聚合报告无法归因到单个测试，此时测试仍为 static，仅提升整体 confidence 并在 {@code coverage.target} 披露目标覆盖。
     */
    public Map<String, Object> affectedTests(String symbol, int depth, int limit, int maxTokens, boolean compact,
                                             boolean includeImplementations, String coverageSpec, boolean shadow) {
        int d = clamp(depth, 1, 8);
        int lim = clamp(limit, 1, 200);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("symbol", symbol);
        List<Symbol> targets = resolve(symbol == null ? "" : symbol);
        if (targets.isEmpty()) {
            return finish(notFound(out, symbol), maxTokens, compact, "tests", null);
        }
        out.put("resolved", targets.stream().map(GraphQueryService::brief).toList());
        LoadedCoverage cov = coverageSpec == null ? null : CoverageLoader.load(coverageSpec, store);
        List<String> roots = expandRoots(targets, includeImplementations);
        List<Hit> hits = reverseBfs(roots, d, lim * 4, IMPACT_KINDS);
        Map<String, Symbol> syms = byKeys(hits.stream().map(h -> h.edge().srcKey()).distinct().toList());
        Map<String, Hit> hitsBySrc = new LinkedHashMap<>();
        for (Hit h : hits) {
            hitsBySrc.putIfAbsent(h.edge().srcKey(), h);
        }
        // 受影响符号集合：目标根 + 反向可达符号（含边的两端），用于覆盖率证据判定
        LinkedHashSet<String> relevant = new LinkedHashSet<>(roots);
        Map<String, Integer> distFromRoot = new LinkedHashMap<>();
        for (String r : roots) {
            distFromRoot.putIfAbsent(r, 0);
        }
        for (Hit h : hits) {
            relevant.add(h.edge().srcKey());
            relevant.add(h.edge().dstKey());
            distFromRoot.putIfAbsent(h.edge().srcKey(), h.distance());
        }
        LinkedHashMap<String, Map<String, Object>> tests = new LinkedHashMap<>();
        for (Hit h : hits) {
            Symbol s = syms.get(h.edge().srcKey());
            if (s == null || !s.test() || !(s.kind().isCallable() || s.isType()) || tests.containsKey(s.key())) {
                continue;
            }
            boolean covHit = cov != null && LoadedCoverage.coversAny(cov.perTestFor(s.key(), s.parentKey()), relevant);
            tests.put(s.key(), testEntry(s, h.distance(), h.edge().dstKey(), h.edge().kind().name(),
                    chainKeys(s.key(), hitsBySrc), true, covHit));
            if (tests.size() >= lim) {
                break;
            }
        }
        // per-test 覆盖率额外发现的测试（静态不可达但覆盖了受影响符号；如反射/动态调用/框架回调）
        if (cov != null && cov.hasPerTest()) {
            outer:
            for (Map.Entry<String, Map<String, CoverageRecord>> e : cov.perTest().entrySet()) {
                List<Symbol> testSyms = testSymbolsForLabel(e.getKey());
                if (testSyms.isEmpty()) {
                    continue;
                }
                for (Symbol ts : testSyms) {
                    if (tests.containsKey(ts.key())) {
                        continue;
                    }
                    String bestSym = null;
                    int bestDist = Integer.MAX_VALUE;
                    for (CoverageRecord r : e.getValue().values()) {
                        if (r.covered() && relevant.contains(r.symbolKey())) {
                            int dist = distFromRoot.getOrDefault(r.symbolKey(), 1);
                            if (dist < bestDist) {
                                bestDist = dist;
                                bestSym = r.symbolKey();
                            }
                        }
                    }
                    if (bestSym == null) {
                        continue;
                    }
                    int dist = Math.max(1, bestDist + 1);
                    List<String> via = new ArrayList<>();
                    via.add(ts.key());
                    via.addAll(chainKeys(bestSym, hitsBySrc));
                    tests.put(ts.key(), testEntry(ts, dist, bestSym, "COVERAGE", via, false, true));
                    if (tests.size() >= lim) {
                        break outer;
                    }
                }
            }
        }
        out.put("depth", d);
        out.put("includeImplementations", includeImplementations);
        out.put("testCount", tests.size());
        out.put("tests", new ArrayList<>(tests.values()));

        // 覆盖率证据块 / 置信度 / run_all 回退
        boolean targetCovered = false;
        Map<String, Object> coverageOut = new LinkedHashMap<>();
        if (cov != null) {
            List<Object> targetMethods = new ArrayList<>();
            for (String rk : roots) {
                CoverageRecord r = cov.recordFor(rk);
                if (r == null) {
                    continue;
                }
                if (r.covered()) {
                    targetCovered = true;
                }
                targetMethods.add(Json.obj("symbol", rk, "covered", r.covered(), "methodCovered", r.methodCovered(),
                        "lineCovered", r.lineCovered(), "lineMissed", r.lineMissed(), "lineRatio", r.lineRatio()));
            }
            int coveredCount = 0;
            for (String rk : relevant) {
                if (cov.covered(rk)) {
                    coveredCount++;
                }
            }
            coverageOut.put("provided", true);
            coverageOut.put("aggregate", cov.hasAggregate());
            coverageOut.put("perTestAttribution", cov.hasPerTest());
            coverageOut.put("sources", cov.sources());
            coverageOut.put("totalMethods", cov.totalMethods());
            coverageOut.put("matchedMethods", cov.matchedMethods());
            coverageOut.put("unmatchedMethods", cov.unmatchedMethods());
            coverageOut.put("target", Json.obj("covered", targetCovered, "methods", targetMethods));
            coverageOut.put("impactedCoveredCount", coveredCount);
            coverageOut.put("impactedTotal", relevant.size());
            out.put("coverage", coverageOut);
        }
        // 无覆盖率时不输出 coverage 块（避免空块占用预算；是否提供覆盖率可看 runAllFallback 与 confidence.basis）

        // 证据充分：所有建议测试都有 per-test 覆盖率证据（静态测试若未出现在 per-test 报告中，说明证据不完整 → 仍回退 run_all）
        boolean coverageComplete = !tests.isEmpty();
        for (Map<String, Object> t : tests.values()) {
            if (!(t.get("evidence") instanceof Map<?, ?> ev) || !Boolean.TRUE.equals(ev.get("coverage"))) {
                coverageComplete = false;
                break;
            }
        }
        boolean strong = cov != null && cov.hasPerTest() && targetCovered && coverageComplete;
        out.put("runAllFallback", !strong);
        out.put("confidence", confidenceBlock(cov, targetCovered, strong));
        out.put("caveat", cov == null ? CAVEAT_TESTS + CAVEAT_NO_COVERAGE : CAVEAT_TESTS + CAVEAT_COVERAGE);
        if (shadow) {
            out.put("shadow", buildShadow(tests.keySet()));
        }
        if (tests.isEmpty()) {
            boolean anyTest = !store.findSymbols("is_test = 1 AND kind IN ('METHOD','CLASS')", List.of(), "LIMIT 1").isEmpty();
            out.put("note", anyTest
                    ? "图谱中有测试，但这些测试没有在给定深度内到达该符号；可增大 depth 重试。"
                    : "图谱中没有测试符号（未发现 src/test/java 或命名形如 *Test/*Tests/*IT 的测试类）。");
        }
        String next = "codegraph affected-tests \"" + sanitizeForHint(symbol) + "\" --depth " + d
                + (cov != null ? " --coverage " + (coverageSpec.isBlank() ? "@stored" : "<jacoco.xml>") : "")
                + " --max-tokens " + Math.max(maxTokens * 2, 8000);
        return finish(out, maxTokens, compact, "tests", next, affectedTestsTrimmer());
    }

    /** 构造单条受影响测试条目（静态与覆盖率两种来源共用）。 */
    private static Map<String, Object> testEntry(Symbol s, int distance, String reachedThrough, String edgeKind,
                                                 List<String> via, boolean staticEvidence, boolean covEvidence) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("distance", distance);
        e.put("testClass", s.isType() ? s.key() : s.parentKey());
        if (!s.isType()) {
            e.put("testMethod", s.name());
            e.put("signature", s.signature());
        }
        e.put("key", s.key());
        e.put("file", s.filePath());
        e.put("line", s.startLine());
        e.put("reachedThrough", reachedThrough);
        e.put("edgeKind", edgeKind);
        e.put("risk", testRisk(distance));
        e.put("reason", staticEvidence ? (covEvidence ? "both" : "static") : "coverage");
        String why;
        if (staticEvidence) {
            why = testReason(distance, reachedThrough) + (covEvidence ? "；per-test 覆盖率亦覆盖受影响符号" : "");
        } else {
            why = "per-test 覆盖率显示该测试覆盖了受影响符号 " + reachedThrough;
        }
        e.put("why", why);
        e.put("confidence", covEvidence ? (staticEvidence ? 0.9 : 0.75) : 0.5);
        e.put("evidence", Json.obj("static", staticEvidence, "coverage", covEvidence));
        e.put("via", via);
        return e;
    }

    /** 覆盖率标签（符号 key / 测试类 key / 原始标签）→ 测试符号（方法级；类级标签展开为其测试方法）。 */
    private List<Symbol> testSymbolsForLabel(String labelKey) {
        List<Symbol> direct = store.findSymbols("symbol_key = ?", List.of(labelKey), "LIMIT 1");
        if (!direct.isEmpty()) {
            Symbol s = direct.get(0);
            if (!s.test()) {
                return List.of();
            }
            if (s.kind().isCallable()) {
                return List.of(s);
            }
            if (s.isType()) {
                List<Symbol> methods = store.findSymbols(
                        "parent_key = ? AND is_test = 1 AND kind IN ('METHOD','CONSTRUCTOR')", List.of(s.key()),
                        "ORDER BY start_line");
                return methods.isEmpty() ? List.of(s) : methods;
            }
            return List.of();
        }
        return store.findSymbols("is_test = 1 AND name = ? AND kind IN ('METHOD','CLASS')", List.of(labelKey), "LIMIT 5");
    }

    private static Map<String, Object> confidenceBlock(LoadedCoverage cov, boolean targetCovered, boolean strong) {
        Map<String, Object> c = new LinkedHashMap<>();
        if (cov == null) {
            c.put("level", "low");
            c.put("score", 0.3);
            c.put("basis", "static-only");
            return c;
        }
        if (!cov.hasAggregate() && !cov.hasPerTest()) {
            c.put("level", "low");
            c.put("score", 0.2);
            c.put("basis", "coverage-empty");
            return c;
        }
        if (!targetCovered) {
            c.put("level", "low");
            c.put("score", 0.25);
            c.put("basis", "coverage-target-not-covered");
            return c;
        }
        if (cov.hasPerTest()) {
            c.put("level", strong ? "high" : "medium");
            c.put("score", strong ? 0.85 : 0.6);
            c.put("basis", "static+per-test-coverage");
            return c;
        }
        c.put("level", "medium");
        c.put("score", 0.55);
        c.put("basis", "static+aggregate-coverage");
        return c;
    }

    /** shadow 对照：建议运行集（tests 的 key）vs 图中全部测试方法（含 inSuggested 标记与差集）。 */
    private Map<String, Object> buildShadow(Collection<String> suggestedKeys) {
        List<Symbol> allTestSyms = store.findSymbols("is_test = 1 AND kind = 'METHOD'", List.of(),
                "ORDER BY file_path, start_line, symbol_key");
        if (allTestSyms.isEmpty()) {
            allTestSyms = store.findSymbols("is_test = 1 AND kind IN ('CLASS','INTERFACE','ENUM','RECORD')", List.of(),
                    "ORDER BY file_path, start_line, symbol_key");
        }
        Set<String> suggested = new LinkedHashSet<>(suggestedKeys);
        List<Object> allTests = new ArrayList<>();
        List<Object> notSuggested = new ArrayList<>();
        Set<String> seenAll = new HashSet<>();
        for (Symbol s : allTestSyms) {
            if (!seenAll.add(s.key())) {
                continue;
            }
            boolean in = suggested.contains(s.key());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", s.key());
            m.put("testClass", s.isType() ? s.key() : s.parentKey());
            if (!s.isType()) {
                m.put("testMethod", s.name());
            }
            m.put("file", s.filePath());
            m.put("line", s.startLine());
            m.put("inSuggested", in);
            allTests.add(m);
            if (!in) {
                notSuggested.add(s.key());
            }
        }
        List<String> extra = new ArrayList<>();
        for (String k : suggested) {
            if (!seenAll.contains(k)) {
                extra.add(k);
            }
        }
        Map<String, Object> sh = new LinkedHashMap<>();
        sh.put("enabled", true);
        sh.put("suggestedCount", suggested.size());
        sh.put("allCount", allTests.size());
        sh.put("suggested", new ArrayList<>(suggested));
        sh.put("notSuggestedCount", notSuggested.size());
        sh.put("notSuggested", notSuggested);
        sh.put("extraInSuggested", extra);
        sh.put("allTests", allTests);
        return sh;
    }

    /** affected-tests 预算裁剪：先裁 shadow.allTests 尾部，再裁 tests 尾部。 */
    private static BudgetTrimmer affectedTestsTrimmer() {
        return (out, c) -> {
            if (out.get("shadow") instanceof Map<?, ?> sh0) {
                @SuppressWarnings("unchecked")
                Map<String, Object> sh = (Map<String, Object>) sh0;
                if (sh.get("allTests") instanceof List<?> l && !l.isEmpty()) {
                    ((List<?>) l).remove(l.size() - 1);
                    c[2]++;
                    return true;
                }
            }
            return dropTail(out, "tests", c);
        };
    }

    // ================================================================== stats

    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        GraphStore.Stats st = store.stats();
        out.put("db", dbPath);
        out.put("journalMode", store.journalMode());
        store.getMeta(META_REPO_ROOT).ifPresent(v -> out.put("repoRoot", v));
        store.getMeta("schema_version").ifPresent(v -> out.put("schemaVersion", v));
        store.getMeta(META_RESOLVER_MODE).ifPresent(v -> out.put("resolverMode", v));
        store.getMeta(META_INDEXED_AT).ifPresent(v -> out.put("indexedAt", v));
        store.getMeta(META_LAST_INDEXED_AT).ifPresent(v -> {
            try {
                out.put("lastIndexedAtEpochMs", Long.parseLong(v));
            } catch (NumberFormatException ignored) {
                out.put("lastIndexedAtEpochMs", v);
            }
        });
        store.getMeta(META_GIT_COMMIT).filter(v -> !v.isBlank()).ifPresent(v -> out.put("gitCommit", v));
        store.getMeta(META_GIT_DIRTY).filter(v -> !v.isBlank()).ifPresent(v -> out.put("gitDirty", Boolean.parseBoolean(v)));
        out.put("files", st.files());
        out.put("testFiles", st.testFiles());
        out.put("parseFailures", st.parseFailures());
        out.put("symbols", st.symbols());
        out.put("symbolsByKind", st.symbolsByKind());
        out.put("edges", st.edges());
        out.put("edgesByKind", st.edgesByKind());
        out.put("edgesByTier", st.edgesByTier());
        out.put("edgesByResolver", st.edgesByResolver());
        out.put("unresolvedRefs", st.unresolvedRefs());
        out.put("unresolvedByReason", st.unresolvedByReason());
        out.put("danglingEdges", st.danglingEdges());
        out.put("documents", store.documentCounts());
        out.put("externalParents", store.externalTypeSummary(8));
        out.put("workspace", Workspace.summary(store));
        out.put("coverage", Json.obj(
                "parsed", st.files() - st.parseFailures(),
                "failed", st.parseFailures(),
                "unresolvedRefs", st.unresolvedRefs(),
                "edgesByTier", st.edgesByTier(),
                "edgesByResolver", st.edgesByResolver(),
                "exactRatio", exactRatio(st)));
        // P2：库内 JaCoCo 覆盖率摘要（仅当导入过覆盖率时出现，避免无覆盖率时膨胀输出）
        List<CoverageRecord> covRows = store.allCoverage();
        if (!covRows.isEmpty()) {
            int covered = 0;
            int aggregateRows = 0;
            Set<String> labels = new LinkedHashSet<>();
            for (CoverageRecord r : covRows) {
                if (r.covered()) {
                    covered++;
                }
                String label = r.testLabel() == null ? "" : r.testLabel();
                if (label.isEmpty()) {
                    aggregateRows++;
                } else {
                    labels.add(label);
                }
            }
            out.put("testCoverage", Json.obj(
                    "rows", covRows.size(),
                    "coveredRows", covered,
                    "aggregateRows", aggregateRows,
                    "labels", new ArrayList<>(labels),
                    "labelCount", labels.size()));
        }
        return out;
    }

    /** EXACT 边占比（0..1，保留 3 位小数）。 */
    private static double exactRatio(GraphStore.Stats st) {
        int total = st.edges();
        if (total <= 0) {
            return 0.0;
        }
        int exact = st.edgesByTier().getOrDefault("EXACT", 0);
        return Math.round(exact * 1000.0 / total) / 1000.0;
    }

    // ================================================================== 输出装配（compact / graph / budget）

    /** 输出预算裁剪器：对结果做一步裁剪，返回 false 表示已无可裁。c = {sourceDropped, relationsTrimmed, itemsDropped}。 */
    @FunctionalInterface
    interface BudgetTrimmer {
        boolean trim(Map<String, Object> out, int[] c);
    }

    /** 通用尾裁剪器：从 listKey 对应列表的尾部逐条省略。 */
    private static BudgetTrimmer listTrimmer(String listKey) {
        return (out, c) -> {
            List<Object> items = null;
            if (listKey != null && out.get(listKey) instanceof List<?> l) {
                @SuppressWarnings("unchecked")
                List<Object> cast = (List<Object>) l;
                items = cast;
            }
            return trimOne(items, listKey, c);
        };
    }

    Map<String, Object> finish(Map<String, Object> raw, int maxTokens, boolean compact, String listKey, String nextHint) {
        return finish(raw, maxTokens, compact, listKey, nextHint, listTrimmer(listKey));
    }

    Map<String, Object> finish(Map<String, Object> raw, int maxTokens, boolean compact, String listKey, String nextHint,
                               BudgetTrimmer trimmer) {
        Map<String, Object> out = raw;
        if (compact) {
            @SuppressWarnings("unchecked")
            Map<String, Object> c = (Map<String, Object>) compactify(raw);
            out = c;
        }
        attachGraph(out);
        if (maxTokens > 0) {
            applyBudget(out, maxTokens, listKey, nextHint, trimmer);
        }
        return out;
    }

    /** 递归精简：符号对象 → {key,kind,name,file,line}；去掉 source / relations / signature / javadoc。 */
    static Object compactify(Object v) {
        if (v instanceof Map<?, ?> m) {
            boolean symbolLike = m.containsKey("key") && m.containsKey("kind") && m.containsKey("name")
                    && m.containsKey("file") && m.containsKey("startLine");
            Map<String, Object> out = new LinkedHashMap<>();
            if (symbolLike) {
                out.put("key", m.get("key"));
                out.put("kind", m.get("kind"));
                out.put("name", m.get("name"));
                out.put("file", m.get("file"));
                out.put("line", m.get("startLine"));
                if (m.containsKey("score")) {
                    out.put("score", m.get("score"));
                }
                return out;
            }
            for (Map.Entry<?, ?> e : m.entrySet()) {
                String k = String.valueOf(e.getKey());
                if (k.equals("source") || k.equals("relations") || k.equals("signature") || k.equals("javadoc")) {
                    continue;
                }
                out.put(k, compactify(e.getValue()));
            }
            return out;
        }
        if (v instanceof List<?> l) {
            List<Object> out = new ArrayList<>(l.size());
            for (Object o : l) {
                out.add(compactify(o));
            }
            return out;
        }
        return v;
    }

    /** 把图谱状态块（新鲜度 + 覆盖率）附到结果上；只披露事实，不承诺完整。 */
    void attachGraph(Map<String, Object> out) {
        Map<String, Object> g = new LinkedHashMap<>();
        long indexedAtMs = 0;
        String iso = store.getMeta(META_INDEXED_AT).orElse("");
        String last = store.getMeta(META_LAST_INDEXED_AT).orElse("");
        if (!last.isBlank()) {
            try {
                indexedAtMs = Long.parseLong(last.trim());
            } catch (NumberFormatException ignored) {
                indexedAtMs = 0;
            }
        }
        if (!iso.isBlank()) {
            g.put("indexedAt", iso);
        } else if (indexedAtMs > 0) {
            g.put("indexedAtEpochMs", indexedAtMs);
        }
        String repoRoot = store.getMeta(META_REPO_ROOT).orElse(null);
        if (indexedAtMs > 0 && repoRoot != null) {
            g.put("stale", isStale(repoRoot, indexedAtMs));
        }
        String commit = store.getMeta(META_GIT_COMMIT).orElse("");
        if (!commit.isBlank()) {
            g.put("commit", commit);
        }
        String dirty = store.getMeta(META_GIT_DIRTY).orElse("");
        if (!dirty.isBlank()) {
            g.put("dirty", Boolean.parseBoolean(dirty));
        }
        g.put("resolver", store.getMeta(META_RESOLVER_MODE).orElse("fast"));
        GraphStore.Stats st = store.stats();
        g.put("coverage", Json.obj(
                "parsed", st.files() - st.parseFailures(),
                "failed", st.parseFailures(),
                "unresolvedRefs", st.unresolvedRefs(),
                "edgesByTier", st.edgesByTier()));
        out.put("graph", g);
    }

    /** 仓库里是否存在修改时间晚于上次索引时间的 .java 文件（轻量判断，缓存 2 秒）。 */
    private boolean isStale(String repoRoot, long indexedAtMs) {
        long now = System.currentTimeMillis();
        String key = repoRoot + "|" + indexedAtMs;
        if (key.equals(staleCacheKey) && now - staleCheckedAt < STALE_CACHE_MS) {
            return staleCacheValue;
        }
        boolean stale = computeStale(repoRoot, indexedAtMs);
        staleCacheKey = key;
        staleCheckedAt = now;
        staleCacheValue = stale;
        return stale;
    }

    private static boolean computeStale(String repoRoot, long indexedAtMs) {
        Path root;
        try {
            root = Path.of(repoRoot);
        } catch (RuntimeException e) {
            return true;
        }
        if (!Files.isDirectory(root)) {
            return true;
        }
        int visited = 0;
        try (Stream<Path> walk = Files.walk(root)) {
            Iterator<Path> it = walk.iterator();
            while (it.hasNext()) {
                Path p = it.next();
                if (++visited > STALE_WALK_LIMIT) {
                    return false; // 仓库过大，放弃精确判断（不误报 stale）
                }
                if (!Files.isRegularFile(p)) {
                    continue;
                }
                if (!p.getFileName().toString().endsWith(".java")) {
                    continue;
                }
                String rel = root.relativize(p).toString().replace('\\', '/');
                if (rel.startsWith(".codegraph/") || rel.contains("/target/") || rel.contains("/build/")
                        || rel.startsWith("target/") || rel.startsWith("build/") || rel.contains("/.")) {
                    continue;
                }
                try {
                    if (Files.getLastModifiedTime(p).toMillis() > indexedAtMs) {
                        return true;
                    }
                } catch (IOException ignored) {
                    // 单个文件元数据读取失败不影响其余判断
                }
            }
        } catch (IOException | RuntimeException e) {
            return false;
        }
        return false;
    }

    /**
     * 输出预算裁剪：超预算时按优先级逐步裁剪，绝不从字符串中间截断：
     * explore = 源码 → 关系列表 → 尾部（低分）匹配；其他列表 = 尾部条目。
     * 结果追加 budget{maxTokens, estimatedTokens, truncated, omitted, next}。
     */
    private void applyBudget(Map<String, Object> out, int maxTokens, String listKey, String nextHint, BudgetTrimmer trimmer) {
        List<Object> items = null;
        if (listKey != null && out.get(listKey) instanceof List<?> l) {
            @SuppressWarnings("unchecked")
            List<Object> cast = (List<Object>) l;
            items = cast;
        }
        Map<String, Object> budget = new LinkedHashMap<>();
        budget.put("maxTokens", maxTokens);
        budget.put("estimatedTokens", 999999); // 占位最大值：让循环估算偏保守，最终值只会更小
        budget.put("truncated", false);
        budget.put("omitted", Json.obj("sourceDropped", 0, "relationsTrimmed", 0, "itemsDropped", 0));
        if (nextHint != null) {
            budget.put("next", nextHint);
        }
        out.put("budget", budget);
        // returnedCount 在裁剪时才会保留：循环前就占位，避免循环结束时因新增字段把估算顶出预算
        if (items != null) {
            out.put("returnedCount", items.size());
        }

        int[] c = new int[3]; // sourceDropped, relationsTrimmed, itemsDropped
        while (TokenBudget.estimateTokens(out) > maxTokens) {
            if (!trimmer.trim(out, c)) {
                break;
            }
        }
        boolean truncated = c[0] + c[1] + c[2] > 0;
        if (truncated) {
            budget.put("truncated", true);
            budget.put("omitted", Json.obj("sourceDropped", c[0], "relationsTrimmed", c[1], "itemsDropped", c[2]));
            if (items != null) {
                out.put("returnedCount", items.size());
            }
        } else {
            budget.remove("omitted");
            budget.remove("next");
            out.remove("returnedCount");
        }
        budget.put("estimatedTokens", TokenBudget.estimateTokens(out));
    }

    @SuppressWarnings("unchecked")
    private static boolean trimOne(List<Object> items, String listKey, int[] c) {
        if (items == null) {
            return false;
        }
        if ("matches".equals(listKey)) {
            // 1) 先丢源码体（从最后一条开始）
            for (int i = items.size() - 1; i >= 0; i--) {
                if (items.get(i) instanceof Map<?, ?> m0) {
                    Map<String, Object> m = (Map<String, Object>) m0;
                    if (m.containsKey("source")) {
                        m.remove("source");
                        c[0]++;
                        return true;
                    }
                }
            }
            // 2) 再去掉关系列表（从最后一条开始）
            for (int i = items.size() - 1; i >= 0; i--) {
                if (items.get(i) instanceof Map<?, ?> m0) {
                    Map<String, Object> m = (Map<String, Object>) m0;
                    if (m.get("relations") instanceof List<?> l && !l.isEmpty()) {
                        c[1] += l.size();
                        m.remove("relations");
                        return true;
                    }
                }
            }
        }
        // 3) 整体省略尾部（低分/远距离）条目
        if (!items.isEmpty()) {
            items.remove(items.size() - 1);
            c[2]++;
            return true;
        }
        return false;
    }

    // ================================================================== 符号解析

    /**
     * 把用户/模型给的符号标识解析为图谱符号。
     * 支持：完整 key、全限定名、Class#method、Class.method、com.acme.Class.method、唯一简单名。
     */
    public List<Symbol> resolve(String identifier) {
        if (identifier == null) {
            return List.of();
        }
        String id = identifier.trim();
        if (id.isEmpty()) {
            return List.of();
        }
        LinkedHashMap<String, Symbol> found = new LinkedHashMap<>();
        collect(found, store.findSymbols("symbol_key = ?", List.of(id), "LIMIT 1"));
        collect(found, store.findSymbols("qualified_name = ?", List.of(id), "LIMIT 5"));

        if (id.contains("#")) {
            String keyPrefix = id + "(";
            collect(found, store.findSymbols("symbol_key LIKE ? ESCAPE '\\'", List.of(escapeLike(keyPrefix) + "%"), "LIMIT 5"));
            int paren = id.indexOf('(');
            if (paren > 0) {
                collect(found, store.findSymbols("qualified_name = ?", List.of(id.substring(0, paren)), "LIMIT 5"));
            }
        } else if (id.contains(".")) {
            int lastDot = id.lastIndexOf('.');
            String asHash = id.substring(0, lastDot) + "#" + id.substring(lastDot + 1);
            collect(found, store.findSymbols("qualified_name = ?", List.of(asHash), "LIMIT 5"));
            collect(found, store.findSymbols("qualified_name LIKE ? ESCAPE '\\'", List.of("%." + escapeLike(asHash)), "LIMIT 5"));
            // 类字段访问写法：Class.field
            collect(found, store.findSymbols("symbol_key LIKE ? ESCAPE '\\'", List.of("%." + escapeLike(asHash)), "LIMIT 3"));
        }
        if (found.isEmpty()) {
            collect(found, store.findSymbols("name = ?", List.of(id), "ORDER BY CASE WHEN kind IN ('CLASS','INTERFACE','ENUM','RECORD') THEN 0 WHEN kind IN ('METHOD','CONSTRUCTOR') THEN 1 ELSE 2 END, symbol_key LIMIT 5"));
        }
        if (found.isEmpty()) {
            // 嵌套类型/内部类的后缀匹配，如 Outer.Inner
            collect(found, store.findSymbols("symbol_key LIKE ? ESCAPE '\\'", List.of("%." + escapeLike(id) + "(%"), "LIMIT 3"));
            collect(found, store.findSymbols("symbol_key LIKE ? ESCAPE '\\'", List.of("%." + escapeLike(id)), "LIMIT 3"));
        }
        return new ArrayList<>(found.values());
    }

    private static void collect(Map<String, Symbol> into, List<Symbol> symbols) {
        for (Symbol s : symbols) {
            into.putIfAbsent(s.key(), s);
        }
    }

    // ================================================================== 图遍历

    record Hit(int distance, Edge edge, String viaKey) {
    }

    /** 反向 BFS：从 roots 出发沿入边逐层扩展，返回每层新发现的依赖方。viaKey 记录该命中从哪个下游节点到达。 */
    List<Hit> reverseBfs(List<String> roots, int depth, int limit, Set<EdgeKind> kinds) {
        List<Hit> hits = new ArrayList<>();
        Set<String> visited = new HashSet<>(roots);
        List<String> frontier = new ArrayList<>(roots);
        for (int d = 1; d <= depth && !frontier.isEmpty() && hits.size() < limit; d++) {
            List<Edge> edges = store.findEdgesTo(frontier, kinds);
            List<String> next = new ArrayList<>();
            for (Edge e : edges) {
                if (hits.size() >= limit) {
                    break;
                }
                if (!visited.add(e.srcKey())) {
                    continue;
                }
                hits.add(new Hit(d, e, e.dstKey()));
                next.add(e.srcKey());
            }
            frontier = next;
        }
        return hits;
    }

    /** 起点集合：符号本身；若为类型，则连带其全部子符号（方法/构造器/字段/嵌套类型），因为调用边指向方法而非类。 */
    List<String> expandRoots(List<Symbol> targets) {
        return expandRoots(targets, true);
    }

    /**
     * @param includeImplementations 为 true 时沿 DISPATCHES_TO 正向追加实现/覆写方法作为起点
     *                               （改接口方法会波及实现；改实现也会通过反向边回到接口方法再找调用方）。
     */
    List<String> expandRoots(List<Symbol> targets, boolean includeImplementations) {
        LinkedHashSet<String> roots = new LinkedHashSet<>();
        for (Symbol t : targets) {
            roots.add(t.key());
            if (t.isType()) {
                addTypeRoots(t.key(), roots);
            }
        }
        if (includeImplementations) {
            roots.addAll(dispatchTargets(roots));
        }
        return new ArrayList<>(roots);
    }

    /** 沿 DISPATCHES_TO 正向（声明方法 → 实现方法）做传递闭包。 */
    List<String> dispatchTargets(Collection<String> roots) {
        return dispatchClosure(roots, true);
    }

    /** 沿 DISPATCHES_TO 反向（实现方法 → 它覆写的接口/父类方法）做传递闭包。 */
    List<String> dispatchSources(Collection<String> roots) {
        return dispatchClosure(roots, false);
    }

    private List<String> dispatchClosure(Collection<String> roots, boolean forward) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        List<String> frontier = new ArrayList<>(roots);
        Set<EdgeKind> kinds = Set.of(EdgeKind.DISPATCHES_TO);
        for (int hop = 0; hop < 16 && !frontier.isEmpty(); hop++) {
            List<Edge> edges = forward ? store.findEdgesFrom(frontier, kinds) : store.findEdgesTo(frontier, kinds);
            List<String> next = new ArrayList<>();
            for (Edge e : edges) {
                String other = forward ? e.dstKey() : e.srcKey();
                if (seen.add(other)) {
                    next.add(other);
                }
            }
            frontier = next;
        }
        return new ArrayList<>(seen);
    }

    /** callers 的起点扩展：向前（实现）+ 向后（它覆写的接口/父类方法）都走一遍。 */
    private List<String> withDispatch(List<String> roots) {
        LinkedHashSet<String> all = new LinkedHashSet<>(roots);
        all.addAll(dispatchTargets(roots));
        all.addAll(dispatchSources(new ArrayList<>(all)));
        return new ArrayList<>(all);
    }

    private void addTypeRoots(String typeKey, Set<String> roots) {
        for (Symbol c : store.childrenOf(typeKey)) {
            if (!roots.add(c.key())) {
                continue;
            }
            if (c.isType()) {
                addTypeRoots(c.key(), roots);
            }
        }
    }

    /** 目标符号相关的未解析调用点数（同名方法/该类型下方法名匹配的记录），用于诚实提示召回缺口。 */
    private int unresolvedForTargets(List<Symbol> targets) {
        int total = 0;
        for (Symbol t : targets) {
            if (t.kind().isCallable()) {
                total += store.countUnresolvedByCallee(t.name());
            } else if (t.isType()) {
                for (Symbol child : store.childrenOf(t.key())) {
                    if (child.kind().isCallable()) {
                        total += store.countUnresolvedByCallee(child.name());
                    }
                }
            }
        }
        return total;
    }

    // ================================================================== 输出构造

    private Map<String, Object> notFound(Map<String, Object> out, String symbol) {
        out.put("error", "未找到符号: " + symbol);
        out.put("hint", "symbol 支持: 全限定名(com.acme.Foo)、Class#method、Class.method 或唯一简单名；可先用 explore 定位。");
        return out;
    }

    static Map<String, Object> brief(Symbol s) {
        return Json.obj(
                "key", s.key(),
                "kind", s.kind().name(),
                "name", s.name(),
                "qualifiedName", s.qualifiedName(),
                "signature", s.signature(),
                "file", s.filePath(),
                "startLine", s.startLine());
    }

    static Map<String, Object> symbolMap(Symbol s) {
        Map<String, Object> m = brief(s);
        m.put("endLine", s.endLine());
        m.put("test", s.test());
        if (s.parentKey() != null) {
            m.put("parentKey", s.parentKey());
        }
        return m;
    }

    /** 与某符号直接相关的一跳关系：入边（调用方/子类/引用方）与出边（它调用了谁），带 tier。 */
    private List<Object> relations(String key, int max) {
        List<Object> rels = new ArrayList<>();
        List<Edge> incoming = store.findEdgesTo(List.of(key), IMPACT_KINDS);
        incoming.sort(Comparator.comparingInt((Edge e) -> e.kind() == EdgeKind.CALLS ? 0 : 1)
                .thenComparing(Edge::srcKey).thenComparingInt(Edge::line));
        Map<String, Symbol> inSyms = byKeys(incoming.stream().map(Edge::srcKey).distinct().toList());
        Set<String> shown = new HashSet<>();
        int n = 0;
        for (Edge e : incoming) {
            if (n >= max) {
                break;
            }
            if (!shown.add(e.srcKey())) {
                continue;
            }
            Symbol src = inSyms.get(e.srcKey());
            if (src == null) {
                continue;
            }
            rels.add(Json.obj(
                    "direction", "in",
                    "kind", e.kind(),
                    "key", src.key(),
                    "name", src.name(),
                    "qualifiedName", src.qualifiedName(),
                    "file", e.filePath() == null || e.filePath().isEmpty() ? src.filePath() : e.filePath(),
                    "line", e.line(),
                    "tier", e.tier()));
            n++;
        }
        List<Edge> outgoing = store.findEdgesFrom(List.of(key), EnumSet.of(EdgeKind.CALLS, EdgeKind.DISPATCHES_TO));
        outgoing.sort(Comparator.comparing(Edge::dstKey).thenComparingInt(Edge::line));
        Map<String, Symbol> outSyms = byKeys(outgoing.stream().map(Edge::dstKey).distinct().toList());
        int m = 0;
        for (Edge e : outgoing) {
            if (m >= max) {
                break;
            }
            if (!shown.add("out:" + e.dstKey())) {
                continue;
            }
            Symbol dst = outSyms.get(e.dstKey());
            if (dst == null) {
                continue;
            }
            rels.add(Json.obj(
                    "direction", "out",
                    "kind", e.kind(),
                    "key", dst.key(),
                    "name", dst.name(),
                    "qualifiedName", dst.qualifiedName(),
                    "file", dst.filePath(),
                    "line", e.line(),
                    "tier", e.tier()));
            m++;
        }
        return rels;
    }

    private static String readSource(String repoRoot, Symbol s, int maxLines) {
        try {
            Path p = Path.of(repoRoot).resolve(s.filePath());
            if (!Files.isRegularFile(p)) {
                return null;
            }
            String[] lines = Text.read(p).split("\\r?\\n", -1);
            int from = Math.max(1, s.startLine());
            int to = Math.min(lines.length, s.endLine());
            if (to < from) {
                return null;
            }
            int last = Math.min(to, from + maxLines - 1);
            StringBuilder sb = new StringBuilder();
            for (int i = from; i <= last; i++) {
                sb.append(lines[i - 1]).append('\n');
            }
            if (last < to) {
                sb.append("... (truncated, 完整范围 ").append(from).append('-').append(to).append(" 行)");
            }
            return sb.toString().stripTrailing();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ================================================================== 打分/工具

    private static String normalizeMode(String mode) {
        String m = mode == null ? "auto" : mode.trim().toLowerCase(Locale.ROOT);
        if (m.isEmpty()) {
            return "auto";
        }
        if (!m.equals("auto") && !m.equals("symbol") && !m.equals("flow") && !m.equals("area")
                && !m.equals("fts") && !m.equals("docs")) {
            throw new IllegalArgumentException("mode 必须是 auto / symbol / flow / area / fts / docs，实际为: " + mode);
        }
        return m;
    }

    private static String normalizeDetail(String detail) {
        String d = detail == null ? "normal" : detail.trim().toLowerCase(Locale.ROOT);
        if (d.isEmpty()) {
            return "normal";
        }
        if (!d.equals("brief") && !d.equals("normal") && !d.equals("full")) {
            throw new IllegalArgumentException("detail 必须是 brief / normal / full，实际为: " + detail);
        }
        return d;
    }

    private static String sanitizeForHint(String s) {
        return s == null ? "" : s.replace("\"", "'");
    }

    private static List<String> tokens(String query) {
        List<String> out = new ArrayList<>();
        for (String raw : SPLIT.split(query)) {
            String t = raw.toLowerCase(Locale.ROOT);
            if (t.length() < 2 || STOPWORDS.contains(t) || out.contains(t)) {
                continue;
            }
            out.add(t);
            if (out.size() >= 8) {
                break;
            }
        }
        return out;
    }

    private static double score(String q, String qLast, List<String> tokens, Symbol s) {
        String name = s.name().toLowerCase(Locale.ROOT);
        String qual = s.qualifiedName().toLowerCase(Locale.ROOT);
        String sig = s.signature() == null ? "" : s.signature().toLowerCase(Locale.ROOT);
        double score = 0;
        if (name.equals(q)) {
            score += 120;
        }
        if (qual.equals(q)) {
            score += 100;
        }
        for (String tok : tokens) {
            if (name.equals(tok)) {
                score += 50;
            } else if (name.startsWith(tok)) {
                score += 32;
            } else if (name.contains(tok)) {
                score += 22;
            }
            if (qual.contains(tok)) {
                score += 6;
            }
            if (sig.contains(tok)) {
                score += 3;
            }
        }
        if (score <= 0) {
            return 0;
        }
        if (s.kind().isType() && name.equals(qLast)) {
            score += 15;
        }
        if (s.kind() == SymbolKind.FIELD) {
            score *= 0.5;
        }
        if (s.kind().isCallable() || s.kind().isType()) {
            score += 2;
        }
        return score;
    }

    private static int kindRank(SymbolKind kind) {
        if (kind.isType()) {
            return 0;
        }
        if (kind.isCallable()) {
            return 1;
        }
        return 2;
    }

    Map<String, Symbol> byKeys(java.util.Collection<String> keys) {
        Map<String, Symbol> out = new LinkedHashMap<>();
        for (Symbol s : store.findByKeys(keys)) {
            out.put(s.key(), s);
        }
        return out;
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private record Scored(Symbol symbol, double score) {
    }
}
