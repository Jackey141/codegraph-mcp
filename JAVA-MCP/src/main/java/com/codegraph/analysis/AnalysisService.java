package com.codegraph.analysis;

import com.codegraph.graph.GraphStore;
import com.codegraph.model.AnnotationRecord;
import com.codegraph.model.BuildModule;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.ModuleDep;
import com.codegraph.model.Symbol;
import com.codegraph.model.SymbolKind;
import com.codegraph.util.Json;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * P1-4 图分析：依赖环（cycles）、死代码候选（dead-code）、热点（hotspots）、耦合（coupling）、
 * 圈复杂度（complexity）、仓库概览（overview）与 Markdown 报告（report，带阈值检查）。
 *
 * <p>全部基于图谱库中的静态事实（符号/边/注解/复杂度/构建模型）计算，不读源码、不执行构建工具；
 * 结果是启发式线索，不是证明——死代码与热点会受反射/框架动态调用影响，报告中如实标注口径。
 */
public final class AnalysisService {

    private static final Set<String> ENTRY_ANNOTATIONS = Set.of(
            // 测试
            "Test", "ParameterizedTest", "RepeatedTest", "TestFactory", "BeforeEach", "AfterEach", "BeforeAll", "AfterAll",
            // Spring MVC / 消息 / 调度 / 生命周期
            "GetMapping", "PostMapping", "PutMapping", "DeleteMapping", "PatchMapping", "RequestMapping",
            "Bean", "PostConstruct", "PreDestroy", "Scheduled", "EventListener", "ApplicationRunner", "CommandLineRunner",
            "MessageMapping", "SubscribeMapping", "KafkaListener", "RabbitListener", "JmsListener", "StreamListener",
            "ExceptionHandler", "InitBinder", "ModelAttribute",
            // 常见入口/框架回调
            "Override", "TestOnly", "Provides", "Inject", "OnApplicationEvent");
    private static final Set<String> ENTRY_TYPE_ANNOTATIONS = Set.of(
            "SpringBootApplication", "RestController", "Controller", "ControllerAdvice", "RestControllerAdvice",
            "Configuration", "Component", "Service", "Repository", "Entity", "Embeddable", "MappedSuperclass",
            "Table", "ConfigurationProperties", "Mapper", "Aspect", "Application");
    private static final Set<String> DYNAMIC_METHODS = Set.of("toString", "equals", "hashCode", "compareTo", "run", "call");

    private final GraphStore store;
    private final String dbPath;

    public AnalysisService(GraphStore store, String dbPath) {
        this.store = store;
        this.dbPath = dbPath;
    }

    // ================================================================== cycles

    /** 依赖环：kind = calls（方法调用环）| types（类型依赖环）| all。 */
    public Map<String, Object> cycles(String kind, int minSize, int limit) {
        int min = Math.max(1, minSize);
        int lim = Math.max(1, limit);
        // v0.8.36：空白 kind（CLI --kind= / HTTP ?kind=）此前落到「--kind 仅支持...，实际为: 」空值文案；
        // 现单独报「不能为空」，并把非法值文案改为三端通用的「参数 kind」措辞（不再只写 CLI 的 --kind）
        if (kind != null && kind.isBlank()) {
            throw new IllegalArgumentException("参数 kind 不能为空（仅支持 calls | types | all）");
        }
        String k = kind == null ? "calls" : kind.trim().toLowerCase();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("kind", k);
        if (!k.equals("calls") && !k.equals("types") && !k.equals("all")) {
            throw new IllegalArgumentException("参数 kind 仅支持 calls | types | all，实际为: " + kind);
        }
        if (k.equals("calls") || k.equals("all")) {
            out.put("calls", cycleSection(Set.of(EdgeKind.CALLS), min, lim));
        }
        if (k.equals("types") || k.equals("all")) {
            out.put("types", cycleSection(EnumSet.of(EdgeKind.EXTENDS, EdgeKind.IMPLEMENTS, EdgeKind.REFERENCES_TYPE), min, lim));
        }
        return out;
    }

    private Map<String, Object> cycleSection(Set<EdgeKind> kinds, int minSize, int limit) {
        Map<String, List<String>> adj = new LinkedHashMap<>();
        Set<String> nodes = new LinkedHashSet<>();
        int edgeCount = 0;
        for (EdgeKind kind : kinds) {
            for (Edge e : store.edgesByKind(kind)) {
                String a = e.srcKey();
                String b = e.dstKey();
                if (a == null || b == null || a.equals(b)) {
                    continue;
                }
                adj.computeIfAbsent(a, x -> new ArrayList<>()).add(b);
                nodes.add(a);
                nodes.add(b);
                edgeCount++;
            }
        }
        List<List<String>> comps = stronglyConnected(new ArrayList<>(nodes), adj);
        List<List<String>> cycles = new ArrayList<>();
        for (List<String> c : comps) {
            if (c.size() >= Math.max(minSize, 2)) {
                cycles.add(c);
            }
        }
        cycles.sort((a, b) -> {
            int c = Integer.compare(b.size(), a.size());
            return c != 0 ? c : a.get(0).compareTo(b.get(0));
        });
        Map<String, Symbol> syms = symbolsByKey();
        List<Object> items = new ArrayList<>();
        for (int i = 0; i < cycles.size() && items.size() < limit; i++) {
            List<String> c = cycles.get(i);
            List<String> sample = sampleCycle(c, adj, c.get(0));
            List<Object> sampleNames = new ArrayList<>();
            for (String k : sample) {
                Symbol s = syms.get(k);
                sampleNames.add(s == null ? k : s.name() + "@" + shortFile(s.filePath()) + ":" + s.startLine());
            }
            items.add(Json.obj("size", c.size(), "members", sortedBrief(c, syms), "sample", sample, "sampleNames", sampleNames));
        }
        Map<String, Object> sec = new LinkedHashMap<>();
        sec.put("nodeCount", nodes.size());
        sec.put("edgeCount", edgeCount);
        sec.put("cycleCount", cycles.size());
        sec.put("returned", items.size());
        sec.put("cycles", items);
        if (cycles.size() > items.size()) {
            sec.put("truncated", true);
        }
        if (cycles.isEmpty()) {
            sec.put("note", "未发现长度 >= " + minSize + " 的环（静态调用/类型依赖口径；反射与动态代理不可见）。");
        }
        return sec;
    }

    /** 迭代式 Kosaraju 强连通分量（避免大图递归栈溢出）。 */
    static List<List<String>> stronglyConnected(List<String> nodes, Map<String, List<String>> adj) {
        Map<String, List<String>> radj = new HashMap<>();
        for (Map.Entry<String, List<String>> e : adj.entrySet()) {
            for (String w : e.getValue()) {
                radj.computeIfAbsent(w, x -> new ArrayList<>()).add(e.getKey());
            }
        }
        Set<String> visited = new HashSet<>();
        List<String> order = new ArrayList<>();
        for (String start : nodes) {
            if (!visited.add(start)) {
                continue;
            }
            Deque<String> stack = new ArrayDeque<>();
            Deque<Integer> idx = new ArrayDeque<>();
            stack.push(start);
            idx.push(0);
            while (!stack.isEmpty()) {
                String v = stack.peek();
                int i = idx.pop();
                List<String> nb = adj.getOrDefault(v, List.of());
                if (i < nb.size()) {
                    idx.push(i + 1);
                    String w = nb.get(i);
                    if (visited.add(w)) {
                        stack.push(w);
                        idx.push(0);
                    }
                } else {
                    stack.pop();
                    order.add(v);
                }
            }
        }
        Set<String> assigned = new HashSet<>();
        List<List<String>> comps = new ArrayList<>();
        for (int k = order.size() - 1; k >= 0; k--) {
            String start = order.get(k);
            if (!assigned.add(start)) {
                continue;
            }
            List<String> comp = new ArrayList<>();
            Deque<String> st = new ArrayDeque<>();
            st.push(start);
            while (!st.isEmpty()) {
                String v = st.pop();
                comp.add(v);
                for (String w : radj.getOrDefault(v, List.of())) {
                    if (assigned.add(w)) {
                        st.push(w);
                    }
                }
            }
            comps.add(comp);
        }
        return comps;
    }

    /** 在 SCC 内找一条经过 start 的最短环（返回 key 列表，首尾都是 start）。 */
    private static List<String> sampleCycle(List<String> comp, Map<String, List<String>> adj, String start) {
        Set<String> in = new HashSet<>(comp);
        for (String nb : adj.getOrDefault(start, List.of())) {
            if (!in.contains(nb)) {
                continue;
            }
            Map<String, String> prev = new HashMap<>();
            Deque<String> q = new ArrayDeque<>();
            prev.put(nb, null);
            q.add(nb);
            while (!q.isEmpty()) {
                String v = q.poll();
                for (String w : adj.getOrDefault(v, List.of())) {
                    if (!in.contains(w)) {
                        continue;
                    }
                    if (w.equals(start)) {
                        LinkedList<String> rev = new LinkedList<>();
                        String cur = v;
                        while (cur != null) {
                            rev.addFirst(cur);
                            cur = prev.get(cur);
                        }
                        List<String> path = new ArrayList<>();
                        path.add(start);
                        path.addAll(rev);
                        path.add(start);
                        return path;
                    }
                    if (!prev.containsKey(w)) {
                        prev.put(w, v);
                        q.add(w);
                    }
                }
            }
        }
        return List.of(start, start);
    }

    // ================================================================== dead code

    /** 死代码候选：无入边（调用/继承/引用/经接口分发可达）且非入口/框架/测试的方法、构造器与类型。 */
    public Map<String, Object> deadCode(int limit, boolean includePublic) {
        int lim = Math.max(1, limit);
        List<Symbol> all = store.allSymbols();
        Map<String, Symbol> byKey = new LinkedHashMap<>();
        for (Symbol s : all) {
            byKey.put(s.key(), s);
        }
        Map<String, List<AnnotationRecord>> anns = annotationsBySymbol();
        Map<String, List<Symbol>> children = new HashMap<>();
        for (Symbol s : all) {
            if (s.parentKey() != null) {
                children.computeIfAbsent(s.parentKey(), x -> new ArrayList<>()).add(s);
            }
        }
        Set<String> incomingCalls = new HashSet<>();
        Map<String, List<String>> dispatchSources = new HashMap<>();
        Set<String> anyIncoming = new HashSet<>();
        for (Edge e : store.edgesByKind(EdgeKind.CALLS)) {
            incomingCalls.add(e.dstKey());
            anyIncoming.add(e.dstKey());
        }
        for (EdgeKind k : List.of(EdgeKind.EXTENDS, EdgeKind.IMPLEMENTS, EdgeKind.REFERENCES_TYPE, EdgeKind.DISPATCHES_TO)) {
            for (Edge e : store.edgesByKind(k)) {
                anyIncoming.add(e.dstKey());
                if (k == EdgeKind.DISPATCHES_TO) {
                    dispatchSources.computeIfAbsent(e.dstKey(), x -> new ArrayList<>()).add(e.srcKey());
                }
            }
        }
        // 方法「被使用」：有人直接调用它，或它覆写的接口/父类方法被调用（沿 DISPATCHES_TO 反向）
        Map<String, Boolean> usedMemo = new HashMap<>();
        List<Object> candidates = new ArrayList<>();
        int nonPublicDead = 0;
        int publicDead = 0;
        int exempt = 0;
        int deadTypes = 0;
        for (Symbol s : all) {
            if (s.kind() == SymbolKind.FIELD) {
                continue;
            }
            if (s.kind().isType()) {
                if (s.test()) {
                    exempt++;
                    continue;
                }
                Set<String> an = annNames(anns.get(s.key()));
                if (an.stream().anyMatch(ENTRY_TYPE_ANNOTATIONS::contains)) {
                    exempt++;
                    continue;
                }
                boolean childUsed = false;
                for (Symbol c : children.getOrDefault(s.key(), List.of())) {
                    if (anyIncoming.contains(c.key()) || callableUsed(c.key(), incomingCalls, dispatchSources, usedMemo, 0)) {
                        childUsed = true;
                        break;
                    }
                }
                if (anyIncoming.contains(s.key()) || childUsed) {
                    continue;
                }
                deadTypes++;
                String typeVis = effectiveVisibility(s, byKey);
                if ("public".equals(typeVis) && !includePublic) {
                    publicDead++;
                    continue;
                }
                candidates.add(candidate(s, typeVis, "类/接口未被任何内部符号引用、继承或实例化"));
                if ("public".equals(typeVis)) {
                    publicDead++;
                } else {
                    nonPublicDead++;
                }
                continue;
            }
            // 方法 / 构造器
            String key = s.key();
            if (s.test() || exemptCallable(s, anns)) {
                exempt++;
                continue;
            }
            if (s.kind() == SymbolKind.CONSTRUCTOR && "private".equals(visibility(s))
                    && isUtilityCtor(s, byKey, children)) {
                exempt++; // 工具类的私有构造器（其余成员全为 static）是常规写法，不计入死代码
                continue;
            }
            if (callableUsed(key, incomingCalls, dispatchSources, usedMemo, 0)) {
                continue;
            }
            if (s.kind() == SymbolKind.CONSTRUCTOR) {
                // 构造器只在「所属类型本身也是死类型候选」时报告（类型仍被引用但构造器没被调，多半是反射/工厂/DI）
                Symbol owner = byKey.get(s.parentKey());
                if (owner != null && anyIncoming.contains(owner.key())) {
                    exempt++;
                    continue;
                }
            }
            String vis = effectiveVisibility(s, byKey);
            if ("public".equals(vis)) {
                publicDead++;
                if (!includePublic) {
                    continue;
                }
            } else {
                nonPublicDead++;
            }
            if (candidates.size() < lim) {
                candidates.add(candidate(s, vis, s.kind() == SymbolKind.CONSTRUCTOR
                        ? "构造器从未被内部 new/this/super 调用，且所属类型无引用" : "没有内部调用方（直接或经接口分发）"));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("symbolsScanned", all.size());
        out.put("exempt", exempt);
        out.put("deadTypes", deadTypes);
        out.put("dead", Json.obj("nonPublic", nonPublicDead, "public", publicDead));
        out.put("includePublic", includePublic);
        out.put("returned", candidates.size());
        out.put("candidates", candidates);
        out.put("note", "静态启发式：反射、动态代理、框架回调、外部模块调用的 public 方法可能被误报；"
                + "public 候选默认不计入 candidates（加 --include-public 查看）。");
        return out;
    }

    /**
     * v0.8.9：有效可见性——public 成员/嵌套类型若所属（外层）类型不是 public，则按最外层非 public 类型的可见性降级；
     * 例如包级私有类里的 public 方法不能被外部包调用，默认死代码统计不应按 public 豁免。
     */
    private static String effectiveVisibility(Symbol s, Map<String, Symbol> byKey) {
        String vis = visibility(s);
        if (!"public".equals(vis)) {
            return vis;
        }
        Symbol owner = s.parentKey() == null ? null : byKey.get(s.parentKey());
        while (owner != null) {
            String ov = visibility(owner);
            if (!"public".equals(ov)) {
                return ov;
            }
            owner = owner.parentKey() == null ? null : byKey.get(owner.parentKey());
        }
        return vis;
    }

    /** 私有构造器且所属类除构造器外全部成员为 static（无非静态字段/方法）→ 工具类构造器。 */
    private static boolean isUtilityCtor(Symbol ctor, Map<String, Symbol> byKey, Map<String, List<Symbol>> children) {
        Symbol owner = byKey.get(ctor.parentKey());
        if (owner == null || owner.kind() != SymbolKind.CLASS) {
            return false;
        }
        boolean anyMember = false;
        for (Symbol c : children.getOrDefault(owner.key(), List.of())) {
            if (c.kind() == SymbolKind.CONSTRUCTOR) {
                continue;
            }
            anyMember = true;
            String mods = c.modifiers() == null ? "" : c.modifiers();
            if (!mods.contains("static")) {
                return false;
            }
        }
        return anyMember;
    }

    private static boolean callableUsed(String key, Set<String> incomingCalls, Map<String, List<String>> dispatchSources,
                                        Map<String, Boolean> memo, int depth) {
        Boolean m = memo.get(key);
        if (m != null) {
            return m;
        }
        if (incomingCalls.contains(key)) {
            memo.put(key, true);
            return true;
        }
        if (depth > 16) {
            return false;
        }
        for (String src : dispatchSources.getOrDefault(key, List.of())) {
            if (callableUsed(src, incomingCalls, dispatchSources, memo, depth + 1)) {
                memo.put(key, true);
                return true;
            }
        }
        memo.put(key, false);
        return false;
    }

    private static boolean exemptCallable(Symbol s, Map<String, List<AnnotationRecord>> anns) {
        if (s.test()) {
            return true;
        }
        Set<String> an = annNames(anns.get(s.key()));
        if (an.stream().anyMatch(ENTRY_ANNOTATIONS::contains)) {
            return true;
        }
        String mods = s.modifiers() == null ? "" : s.modifiers();
        if (s.kind() == SymbolKind.METHOD && s.name().equals("main") && mods.contains("static")) {
            return true;
        }
        return s.kind() == SymbolKind.METHOD && DYNAMIC_METHODS.contains(s.name());
    }

    private static Map<String, Object> candidate(Symbol s, String visibility, String reason) {
        return Json.obj("symbol", Json.obj("key", s.key(), "kind", s.kind().name(), "name", s.name(),
                        "signature", s.signature(), "file", s.filePath(), "startLine", s.startLine()),
                "visibility", visibility, "reason", reason);
    }

    // ================================================================== hotspots

    /** 热点：按「被调次数(fanIn) × 圈复杂度」排序的方法（改动风险高、影响面大）。 */
    public Map<String, Object> hotspots(int limit) {
        int lim = Math.max(1, limit);
        Map<String, Integer> fanIn = new HashMap<>();
        Map<String, Integer> fanOut = new HashMap<>();
        for (Edge e : store.edgesByKind(EdgeKind.CALLS)) {
            fanOut.merge(e.srcKey(), 1, Integer::sum);
            fanIn.merge(e.dstKey(), 1, Integer::sum);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Symbol s : store.allSymbols()) {
            if (!s.kind().isCallable()) {
                continue;
            }
            int in = fanIn.getOrDefault(s.key(), 0);
            int out = fanOut.getOrDefault(s.key(), 0);
            int cx = Math.max(1, s.complexity());
            int loc = Math.max(1, s.endLine() - s.startLine() + 1);
            double score = in * (double) cx;
            rows.add(Json.obj("symbol", Json.obj("key", s.key(), "kind", s.kind().name(), "name", s.name(),
                            "file", s.filePath(), "startLine", s.startLine()),
                    "fanIn", in, "fanOut", out, "complexity", s.complexity(), "lines", loc,
                    "_score", score));
        }
        rows.sort((a, b) -> {
            int c = Double.compare(num(b.get("_score")), num(a.get("_score")));
            if (c != 0) {
                return c;
            }
            c = Integer.compare(((Number) b.get("fanIn")).intValue(), ((Number) a.get("fanIn")).intValue());
            return c != 0 ? c : String.valueOf(a.get("symbol")).compareTo(String.valueOf(b.get("symbol")));
        });
        List<Object> items = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            if (items.size() >= lim) {
                break;
            }
            Object score = r.remove("_score");
            r.put("score", score);
            items.add(r);
        }
        return Json.obj("scanned", rows.size(), "scoreFormula", "fanIn * max(1, complexity)",
                "returned", items.size(), "items", items);
    }

    // ================================================================== coupling

    /** 类型耦合：Ca（被多少类型依赖）/ Ce（依赖多少类型）/ instability = Ce/(Ca+Ce)。 */
    public Map<String, Object> coupling(int limit) {
        int lim = Math.max(1, limit);
        Map<String, Symbol> syms = symbolsByKey();
        Map<String, Set<String>> refs = new HashMap<>();
        Map<String, Set<String>> refBy = new HashMap<>();
        for (EdgeKind k : EnumSet.of(EdgeKind.CALLS, EdgeKind.EXTENDS, EdgeKind.IMPLEMENTS, EdgeKind.REFERENCES_TYPE)) {
            for (Edge e : store.edgesByKind(k)) {
                String a = ownerType(e.srcKey(), syms);
                String b = ownerType(e.dstKey(), syms);
                if (a == null || b == null || a.equals(b)) {
                    continue;
                }
                refs.computeIfAbsent(a, x -> new HashSet<>()).add(b);
                refBy.computeIfAbsent(b, x -> new HashSet<>()).add(a);
            }
        }
        Set<String> types = new LinkedHashSet<>();
        types.addAll(refs.keySet());
        types.addAll(refBy.keySet());
        record Row(String key, String name, int ca, int ce, double instability) {
        }
        List<Row> rows = new ArrayList<>();
        for (String t : types) {
            int ce = refs.getOrDefault(t, Set.of()).size();
            int ca = refBy.getOrDefault(t, Set.of()).size();
            double inst = (ca + ce) == 0 ? 0 : Math.round(ce * 100.0 / (ca + ce)) / 100.0;
            Symbol s = syms.get(t);
            rows.add(new Row(t, s == null ? t : s.name(), ca, ce, inst));
        }
        rows.sort((a, b) -> {
            int c = Integer.compare(b.ca() + b.ce(), a.ca() + a.ce());
            return c != 0 ? c : a.key().compareTo(b.key());
        });
        List<Object> items = new ArrayList<>();
        for (Row r : rows) {
            if (items.size() >= lim) {
                break;
            }
            items.add(Json.obj("type", r.key(), "name", r.name(), "ca", r.ca(), "ce", r.ce(), "instability", r.instability()));
        }
        return Json.obj("types", rows.size(), "returned", items.size(), "items", items);
    }

    // ================================================================== complexity

    /** 圈复杂度：分析期从图谱库 symbols.complexity 读取（索引期 AST 计算）。 */
    public Map<String, Object> complexity(int limit) {
        int lim = Math.max(1, limit);
        List<Symbol> callables = new ArrayList<>();
        for (Symbol s : store.allSymbols()) {
            if (s.kind().isCallable()) {
                callables.add(s);
            }
        }
        int measured = 0;
        long sum = 0;
        int max = 0;
        int over10 = 0;
        int over20 = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Symbol s : callables) {
            int c = s.complexity();
            if (c <= 0) {
                continue;
            }
            measured++;
            sum += c;
            max = Math.max(max, c);
            if (c > 10) {
                over10++;
            }
            if (c > 20) {
                over20++;
            }
            rows.add(Json.obj("symbol", Json.obj("key", s.key(), "kind", s.kind().name(), "name", s.name(),
                            "file", s.filePath(), "startLine", s.startLine()),
                    "complexity", c, "lines", Math.max(1, s.endLine() - s.startLine() + 1), "_c", c));
        }
        rows.sort((a, b) -> {
            int c = Integer.compare(((Number) b.get("_c")).intValue(), ((Number) a.get("_c")).intValue());
            return c != 0 ? c : String.valueOf(a.get("symbol")).compareTo(String.valueOf(b.get("symbol")));
        });
        List<Object> items = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            if (items.size() >= lim) {
                break;
            }
            r.remove("_c");
            items.add(r);
        }
        double avg = measured == 0 ? 0 : Math.round(sum * 10.0 / measured) / 10.0;
        return Json.obj("measured", measured, "callables", callables.size(), "average", avg, "max", max,
                "over10", over10, "over20", over20, "returned", items.size(), "items", items);
    }

    // ================================================================== overview

    /** 仓库概览：规模/覆盖率、构建模块、包分布、框架语义、质量摘要。 */
    public Map<String, Object> overview(int limit) {
        int lim = Math.max(1, limit);
        GraphStore.Stats st = store.stats();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("db", dbPath);
        store.getMeta("repo_root").ifPresent(v -> out.put("repoRoot", v));
        store.getMeta("indexed_at").ifPresent(v -> out.put("indexedAt", v));
        store.getMeta("resolver_mode").ifPresent(v -> out.put("resolverMode", v));
        store.getMeta("schema_version").ifPresent(v -> out.put("schemaVersion", v));
        out.put("scale", Json.obj("files", st.files(), "testFiles", st.testFiles(), "symbols", st.symbols(),
                "edges", st.edges(), "edgesByKind", st.edgesByKind(), "unresolvedRefs", st.unresolvedRefs()));
        out.put("coverage", Json.obj("exactRatio", exactRatio(st), "edgesByTier", st.edgesByTier(),
                "edgesByResolver", st.edgesByResolver(), "unresolvedByReason", st.unresolvedByReason()));

        List<BuildModule> modules = store.allModules();
        List<ModuleDep> deps = store.allModuleDeps();
        List<Object> mods = new ArrayList<>();
        for (BuildModule m : modules) {
            List<String> to = new ArrayList<>();
            for (ModuleDep d : deps) {
                if (d.fromId().equals(m.id())) {
                    to.add(d.toId());
                }
            }
            mods.add(Json.obj("id", m.id(), "kind", m.kind(), "name", m.name(), "version", m.version(),
                    "packaging", m.packaging(), "dependsOn", to));
        }
        out.put("modules", mods);
        out.put("moduleDeps", deps.size());

        Map<String, Integer> pkgs = packageCounts();
        List<Map.Entry<String, Integer>> pl = new ArrayList<>(pkgs.entrySet());
        pl.sort((a, b) -> b.getValue().equals(a.getValue()) ? a.getKey().compareTo(b.getKey()) : b.getValue().compareTo(a.getValue()));
        List<Object> topPkgs = new ArrayList<>();
        for (int i = 0; i < pl.size() && i < lim; i++) {
            topPkgs.add(Json.obj("package", pl.get(i).getKey(), "types", pl.get(i).getValue()));
        }
        out.put("packages", topPkgs);
        out.put("framework", FrameworkAnalyzer.analyze(store, lim));

        // 质量摘要
        Map<String, Object> cyclesCalls = cycleSection(Set.of(EdgeKind.CALLS), 2, 1);
        Map<String, Object> cyclesTypes = cycleSection(EnumSet.of(EdgeKind.EXTENDS, EdgeKind.IMPLEMENTS, EdgeKind.REFERENCES_TYPE), 2, 1);
        Map<String, Object> dead = deadCode(1, false);
        Map<String, Object> cx = complexity(1);
        Map<String, Object> hs = hotspots(Math.min(lim, 5));
        Map<String, Object> quality = new LinkedHashMap<>();
        quality.put("callsCycles", cyclesCalls.get("cycleCount"));
        quality.put("typeCycles", cyclesTypes.get("cycleCount"));
        quality.put("deadCode", dead.get("dead"));
        quality.put("complexity", Json.obj("measured", cx.get("measured"), "average", cx.get("average"),
                "max", cx.get("max"), "over10", cx.get("over10"), "over20", cx.get("over20")));
        quality.put("hotspots", hs.get("items"));
        out.put("quality", quality);
        out.put("documents", store.documentCounts());
        out.put("externalParents", store.externalTypeSummary(8));
        out.put("workspace", com.codegraph.graph.Workspace.summary(store));
        return out;
    }

    // ================================================================== dependency graph (v0.7.0 M-5)

    /**
     * 类型级依赖图（供 report --html 交互图使用）：节点为仓库内类型，边按 owner 类型聚合
     * CALLS / EXTENDS / IMPLEMENTS / REFERENCES_TYPE / DISPATCHES_TO，保留 kinds 计数。
     */
    public Map<String, Object> dependencyGraph(int limit) {
        int lim = Math.max(10, limit);
        Map<String, Symbol> syms = symbolsByKey();
        EdgeKind[] tracked = {EdgeKind.CALLS, EdgeKind.EXTENDS, EdgeKind.IMPLEMENTS, EdgeKind.REFERENCES_TYPE, EdgeKind.DISPATCHES_TO};
        Map<EdgeKind, Integer> kindIdx = new EnumMap<>(EdgeKind.class);
        for (int i = 0; i < tracked.length; i++) {
            kindIdx.put(tracked[i], i);
        }
        Map<String, int[]> agg = new LinkedHashMap<>();
        Map<String, Integer> degree = new HashMap<>();
        for (EdgeKind k : tracked) {
            for (Edge e : store.edgesByKind(k)) {
                String a = ownerType(e.srcKey(), syms);
                String b = ownerType(e.dstKey(), syms);
                if (a == null || b == null || a.equals(b)) {
                    continue;
                }
                Symbol sa = syms.get(a);
                Symbol sb = syms.get(b);
                if (sa == null || sb == null || !sa.isType() || !sb.isType()) {
                    continue;
                }
                int[] c = agg.computeIfAbsent(a + "\u0000" + b, x -> new int[tracked.length]);
                c[kindIdx.get(k)]++;
                degree.merge(a, 1, Integer::sum);
                degree.merge(b, 1, Integer::sum);
            }
        }
        List<String> ranked = new ArrayList<>(degree.keySet());
        ranked.sort((x, y) -> {
            int c = Integer.compare(degree.get(y), degree.get(x));
            return c != 0 ? c : x.compareTo(y);
        });
        boolean truncated = ranked.size() > lim;
        Set<String> keep = new LinkedHashSet<>(ranked.subList(0, Math.min(lim, ranked.size())));
        Map<String, Integer> in = new HashMap<>();
        Map<String, Integer> out = new HashMap<>();
        List<Object> edges = new ArrayList<>();
        for (Map.Entry<String, int[]> en : agg.entrySet()) {
            String[] parts = en.getKey().split("\u0000", 2);
            if (!keep.contains(parts[0]) || !keep.contains(parts[1])) {
                continue;
            }
            int[] c = en.getValue();
            int total = 0;
            Map<String, Object> kinds = new LinkedHashMap<>();
            for (int i = 0; i < tracked.length; i++) {
                if (c[i] > 0) {
                    total += c[i];
                    kinds.put(tracked[i].name(), c[i]);
                }
            }
            out.merge(parts[0], total, Integer::sum);
            in.merge(parts[1], total, Integer::sum);
            edges.add(Json.obj("from", parts[0], "to", parts[1], "weight", total, "kinds", kinds));
        }
        List<Object> nodes = new ArrayList<>();
        for (String key : ranked) {
            if (!keep.contains(key)) {
                continue;
            }
            Symbol s = syms.get(key);
            if (s == null) {
                continue;
            }
            String pkg = s.qualifiedName() != null && s.qualifiedName().contains(".")
                    ? s.qualifiedName().substring(0, s.qualifiedName().lastIndexOf('.')) : "(default)";
            nodes.add(Json.obj("id", key, "name", s.name(), "pkg", pkg, "kind", s.kind().name(),
                    "file", s.filePath(), "line", s.startLine(), "complexity", s.complexity(),
                    "in", in.getOrDefault(key, 0), "out", out.getOrDefault(key, 0)));
        }
        long totalTypes = syms.values().stream().filter(Symbol::isType).count();
        return Json.obj("totalTypes", (int) totalTypes, "nodeCount", nodes.size(), "edgeCount", edges.size(),
                "truncated", truncated, "nodes", nodes, "edges", edges);
    }

    // ================================================================== report

    /**
     * Markdown 报告 + 阈值检查。
     *
     * @param check true 时输出 checks（每个指标对照阈值），调用方据 {@code ok} 决定退出码
     */
    public Map<String, Object> report(int limit, boolean check, int maxCycles, double minExactRatio,
                                      int maxUnresolved, int maxComplexity) {
        int lim = Math.max(1, limit);
        Map<String, Object> ov = overview(lim);
        Map<String, Object> cyc = cycles("all", 2, lim);
        @SuppressWarnings("unchecked")
        Map<String, Object> callsSec = (Map<String, Object>) cyc.get("calls");
        @SuppressWarnings("unchecked")
        Map<String, Object> typesSec = (Map<String, Object>) cyc.get("types");
        Map<String, Object> dead = deadCode(lim, false);
        Map<String, Object> hs = hotspots(lim);
        Map<String, Object> cx = complexity(lim);
        @SuppressWarnings("unchecked")
        Map<String, Object> cov = (Map<String, Object>) ov.get("coverage");
        double exactRatio = num(cov.get("exactRatio"));
        @SuppressWarnings("unchecked")
        Map<String, Object> scale = (Map<String, Object>) ov.get("scale");
        int unresolved = ((Number) scale.get("unresolvedRefs")).intValue();
        int callCycles = ((Number) callsSec.get("cycleCount")).intValue();
        int typeCycles = ((Number) typesSec.get("cycleCount")).intValue();
        int maxCx = ((Number) cx.get("max")).intValue();

        List<Object> checks = new ArrayList<>();
        checks.add(checkItem("callsCycles", callCycles, "<=", maxCycles, callCycles <= maxCycles));
        checks.add(checkItem("typeCycles", typeCycles, "<=", maxCycles, typeCycles <= maxCycles));
        checks.add(checkItem("exactRatio", exactRatio, ">=", minExactRatio, exactRatio >= minExactRatio));
        checks.add(checkItem("unresolvedRefs", unresolved, "<=", maxUnresolved, unresolved <= maxUnresolved));
        checks.add(checkItem("maxComplexity", maxCx, "<=", maxComplexity, maxCx <= maxComplexity));
        boolean ok = checks.stream().allMatch(c -> Boolean.TRUE.equals(((Map<?, ?>) c).get("ok")));

        String md = renderMarkdown(ov, callsSec, typesSec, dead, hs, cx, checks, ok);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", ok);
        out.put("checks", checks);
        out.put("markdown", md);
        if (!check) {
            out.remove("ok");
            out.remove("checks");
        }
        return out;
    }

    private static Map<String, Object> checkItem(String name, Object actual, String op, Object threshold, boolean ok) {
        return Json.obj("name", name, "actual", actual, "op", op, "threshold", threshold, "ok", ok);
    }

    private String renderMarkdown(Map<String, Object> ov, Map<String, Object> callsSec, Map<String, Object> typesSec,
                                  Map<String, Object> dead, Map<String, Object> hs, Map<String, Object> cx,
                                  List<Object> checks, boolean ok) {
        StringBuilder sb = new StringBuilder();
        sb.append("# CodeGraph 架构与质量报告\n\n");
        sb.append("- 仓库：`").append(str(ov.get("repoRoot"))).append("`\n");
        sb.append("- 图谱库：`").append(str(ov.get("db"))).append("`\n");
        sb.append("- 索引时间：").append(str(ov.get("indexedAt"))).append("；解析模式：")
                .append(str(ov.get("resolverMode"))).append("；schema v").append(str(ov.get("schemaVersion"))).append("\n");
        sb.append("- 报告生成：").append(java.time.OffsetDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS))
                .append("（CodeGraph 静态分析，启发式口径，非运行时证明）\n\n");

        @SuppressWarnings("unchecked")
        Map<String, Object> scale = (Map<String, Object>) ov.get("scale");
        @SuppressWarnings("unchecked")
        Map<String, Object> cov = (Map<String, Object>) ov.get("coverage");
        sb.append("## 1. 规模与覆盖率\n\n");
        sb.append("| 指标 | 数值 |\n|---|---:|\n");
        sb.append("| 文件 | ").append(scale.get("files")).append("（测试 ").append(scale.get("testFiles")).append("）|\n");
        sb.append("| 符号 | ").append(scale.get("symbols")).append(" |\n");
        sb.append("| 边 | ").append(scale.get("edges")).append(" |\n");
        sb.append("| EXACT 占比 | ").append(cov.get("exactRatio")).append(" |\n");
        sb.append("| 未解析引用 | ").append(scale.get("unresolvedRefs")).append(" |\n");
        sb.append("| 边分布（tier） | ").append(cov.get("edgesByTier")).append(" |\n");
        sb.append("| 边分布（resolver） | ").append(cov.get("edgesByResolver")).append(" |\n\n");

        // 模块
        @SuppressWarnings("unchecked")
        List<Object> modules = (List<Object>) ov.get("modules");
        sb.append("## 2. 构建模块\n\n");
        if (modules.isEmpty()) {
            sb.append("（未发现 pom.xml / build.gradle 构建文件）\n\n");
        } else {
            sb.append("```mermaid\nflowchart LR\n");
            int i = 0;
            for (Object o : modules) {
                Map<?, ?> m = (Map<?, ?>) o;
                sb.append("  M").append(i).append("[\"").append(esc(str(m.get("name")))).append("\"]\n");
                i++;
            }
            i = 0;
            for (Object o : modules) {
                Map<?, ?> m = (Map<?, ?>) o;
                Object deps = m.get("dependsOn");
                if (deps instanceof List<?> list) {
                    for (Object d : list) {
                        int j = indexOfModule(modules, str(d));
                        if (j >= 0) {
                            sb.append("  M").append(i).append(" --> M").append(j).append("\n");
                        }
                    }
                }
                i++;
            }
            sb.append("```\n\n");
            sb.append("| 模块 | 类型 | 版本 | 依赖 |\n|---|---|---|---|\n");
            for (Object o : modules) {
                Map<?, ?> m = (Map<?, ?>) o;
                sb.append("| ").append(str(m.get("name"))).append("（`").append(str(m.get("id"))).append("`）| ")
                        .append(str(m.get("kind"))).append(" | ").append(str(m.get("version"))).append(" | ")
                        .append(str(m.get("dependsOn"))).append(" |\n");
            }
            sb.append("\n");
        }

        // 包
        @SuppressWarnings("unchecked")
        List<Object> packages = (List<Object>) ov.get("packages");
        sb.append("## 3. 包分布（Top）\n\n");
        sb.append("| 包 | 类型数 |\n|---|---:|\n");
        for (Object o : packages) {
            Map<?, ?> p = (Map<?, ?>) o;
            sb.append("| `").append(str(p.get("package"))).append("` | ").append(p.get("types")).append(" |\n");
        }
        sb.append("\n");

        // 框架语义
        @SuppressWarnings("unchecked")
        Map<String, Object> fw = (Map<String, Object>) ov.get("framework");
        sb.append("## 4. 框架语义（Spring / JPA 注解）\n\n");
        @SuppressWarnings("unchecked")
        List<Object> routes = (List<Object>) fw.get("routes");
        sb.append("### 4.1 HTTP 路由（").append(routes.size()).append("）\n\n");
        if (routes.isEmpty()) {
            sb.append("（未发现 @RestController/@Controller + 映射注解）\n\n");
        } else {
            sb.append("| 方法 | 路径 | 处理函数 | 位置 |\n|---|---|---|---|\n");
            for (Object o : routes) {
                Map<?, ?> r = (Map<?, ?>) o;
                sb.append("| ").append(str(r.get("httpMethod"))).append(" | `").append(str(r.get("path"))).append("` | `")
                        .append(str(r.get("handler"))).append("` | ").append(str(r.get("file"))).append(":")
                        .append(r.get("line")).append(" |\n");
            }
            sb.append("\n");
        }
        @SuppressWarnings("unchecked")
        List<Object> comps = (List<Object>) fw.get("components");
        sb.append("### 4.2 组件与注入（").append(comps.size()).append("）\n\n");
        if (comps.isEmpty()) {
            sb.append("（未发现 Spring 组件注解）\n\n");
        } else {
            for (Object o : comps) {
                Map<?, ?> c = (Map<?, ?>) o;
                sb.append("- `").append(str(c.get("key"))).append("`（").append(str(c.get("stereotype"))).append("）");
                Object deps = c.get("dependencies");
                if (deps instanceof List<?> dl && !dl.isEmpty()) {
                    sb.append("；注入：").append(dl);
                }
                sb.append("\n");
            }
            sb.append("\n");
        }
        @SuppressWarnings("unchecked")
        List<Object> ents = (List<Object>) fw.get("entities");
        sb.append("### 4.3 JPA 实体（").append(fw.get("counts") instanceof Map<?, ?> cm ? cm.get("entities") : ents.size())
                .append("）\n\n");
        if (ents.isEmpty()) {
            sb.append("（未发现 @Entity/@Embeddable/@MappedSuperclass）\n\n");
        } else {
            sb.append("| 实体 | 表 | 主键字段 | 位置 |\n|---|---|---|---|\n");
            for (Object o : ents) {
                Map<?, ?> e = (Map<?, ?>) o;
                sb.append("| `").append(str(e.get("name"))).append("` | `").append(str(e.get("table"))).append("` | ")
                        .append(str(e.get("idFields"))).append(" | ").append(str(e.get("file"))).append(":")
                        .append(e.get("line")).append(" |\n");
            }
            sb.append("\n");
        }

        // 质量
        sb.append("## 5. 依赖环与死代码\n\n");
        sb.append("- 调用环（SCC）：").append(callsSec.get("cycleCount")).append(" 个；类型依赖环：")
                .append(typesSec.get("cycleCount")).append(" 个\n");
        List<Object> callCycles = castList(callsSec.get("cycles"));
        for (Object o : callCycles) {
            Map<?, ?> c = (Map<?, ?>) o;
            sb.append("  - 调用环（").append(c.get("size")).append(" 个方法）：").append(c.get("sampleNames")).append("\n");
        }
        List<Object> typeCycles = castList(typesSec.get("cycles"));
        for (Object o : typeCycles) {
            Map<?, ?> c = (Map<?, ?>) o;
            sb.append("  - 类型环（").append(c.get("size")).append(" 个类型）：").append(c.get("sample")).append("\n");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> deadCounts = (Map<String, Object>) dead.get("dead");
        sb.append("- 死代码候选：非 public ").append(deadCounts.get("nonPublic")).append(" 个；public ")
                .append(deadCounts.get("public")).append(" 个（public 默认不展开；启发式口径，见 dead-code 说明）\n\n");

        sb.append("## 6. 热点与复杂度\n\n");
        List<Object> hsItems = castList(hs.get("items"));
        sb.append("| 热点方法 | fanIn | fanOut | 复杂度 | 行数 | 分数 |\n|---|---:|---:|---:|---:|---:|\n");
        for (Object o : hsItems) {
            Map<?, ?> h = (Map<?, ?>) o;
            Map<?, ?> s = (Map<?, ?>) h.get("symbol");
            sb.append("| `").append(str(s.get("key"))).append("` | ").append(h.get("fanIn")).append(" | ")
                    .append(h.get("fanOut")).append(" | ").append(h.get("complexity")).append(" | ")
                    .append(h.get("lines")).append(" | ").append(h.get("score")).append(" |\n");
        }
        sb.append("\n复杂度摘要：方法数 ").append(cx.get("measured")).append("，均值 ").append(cx.get("average"))
                .append("，最大 ").append(cx.get("max")).append("，>10 的 ").append(cx.get("over10"))
                .append(" 个，>20 的 ").append(cx.get("over20")).append(" 个\n\n");
        List<Object> cxItems = castList(cx.get("items"));
        if (!cxItems.isEmpty()) {
            sb.append("| 最复杂方法 | 复杂度 | 行数 | 位置 |\n|---|---:|---:|---|\n");
            int n = 0;
            for (Object o : cxItems) {
                if (n++ >= 10) {
                    break;
                }
                Map<?, ?> c = (Map<?, ?>) o;
                Map<?, ?> s = (Map<?, ?>) c.get("symbol");
                sb.append("| `").append(str(s.get("key"))).append("` | ").append(c.get("complexity")).append(" | ")
                        .append(c.get("lines")).append(" | ").append(str(s.get("file"))).append(":")
                        .append(s.get("startLine")).append(" |\n");
            }
            sb.append("\n");
        }

        sb.append("## 7. 检查\n\n");
        sb.append("| 检查项 | 实际值 | 要求 | 结果 |\n|---|---:|---|---|\n");
        for (Object o : checks) {
            Map<?, ?> c = (Map<?, ?>) o;
            sb.append("| ").append(str(c.get("name"))).append(" | ").append(c.get("actual")).append(" | ")
                    .append(str(c.get("op"))).append(" ").append(c.get("threshold")).append(" | ")
                    .append(Boolean.TRUE.equals(c.get("ok")) ? "通过" : "未通过").append(" |\n");
        }
        sb.append("\n总体：").append(ok ? "通过" : "未通过").append("\n");
        return sb.toString();
    }

    private static int indexOfModule(List<Object> modules, String id) {
        for (int i = 0; i < modules.size(); i++) {
            Map<?, ?> m = (Map<?, ?>) modules.get(i);
            if (id.equals(str(m.get("id")))) {
                return i;
            }
        }
        return -1;
    }

    // ================================================================== 公共工具

    private Map<String, Symbol> symbolsByKey() {
        Map<String, Symbol> out = new LinkedHashMap<>();
        for (Symbol s : store.allSymbols()) {
            out.put(s.key(), s);
        }
        return out;
    }

    private Map<String, List<AnnotationRecord>> annotationsBySymbol() {
        Map<String, List<AnnotationRecord>> out = new HashMap<>();
        for (AnnotationRecord a : store.allAnnotations()) {
            out.computeIfAbsent(a.symbolKey(), k -> new ArrayList<>()).add(a);
        }
        return out;
    }

    private Map<String, Integer> packageCounts() {
        Map<String, Symbol> byKey = symbolsByKey();
        Map<String, Integer> counts = new HashMap<>();
        for (Symbol s : byKey.values()) {
            if (!s.isType()) {
                continue;
            }
            counts.merge(packageOf(s, byKey), 1, Integer::sum);
        }
        return counts;
    }

    private static String packageOf(Symbol s, Map<String, Symbol> byKey) {
        Symbol t = s;
        int guard = 0;
        while (t.parentKey() != null && byKey.containsKey(t.parentKey()) && guard++ < 16) {
            t = byKey.get(t.parentKey());
        }
        String k = t.key();
        int dot = k.lastIndexOf('.');
        return dot > 0 ? k.substring(0, dot) : "(default)";
    }

    private static String ownerType(String key, Map<String, Symbol> syms) {
        Symbol s = syms.get(key);
        if (s == null) {
            return null;
        }
        if (s.isType()) {
            return s.key();
        }
        return s.parentKey();
    }

    private static List<Object> sortedBrief(List<String> keys, Map<String, Symbol> syms) {
        List<String> sorted = new ArrayList<>(keys);
        sorted.sort(String::compareTo);
        List<Object> out = new ArrayList<>();
        for (int i = 0; i < sorted.size() && i < 12; i++) {
            Symbol s = syms.get(sorted.get(i));
            out.add(s == null ? sorted.get(i) : Json.obj("key", s.key(), "name", s.name(), "file", s.filePath(), "line", s.startLine()));
        }
        return out;
    }

    private static Set<String> annNames(List<AnnotationRecord> anns) {
        Set<String> out = new HashSet<>();
        if (anns != null) {
            for (AnnotationRecord a : anns) {
                out.add(a.name());
            }
        }
        return out;
    }

    private static String visibility(Symbol s) {
        String m = s.modifiers() == null ? "" : s.modifiers();
        if (m.contains("public")) {
            return "public";
        }
        if (m.contains("protected")) {
            return "protected";
        }
        if (m.contains("private")) {
            return "private";
        }
        return "package";
    }

    static double exactRatio(GraphStore.Stats st) {
        int total = st.edges();
        if (total <= 0) {
            return 0.0;
        }
        int exact = st.edgesByTier().getOrDefault("EXACT", 0);
        return Math.round(exact * 1000.0 / total) / 1000.0;
    }

    private static double num(Object o) {
        return o instanceof Number n ? n.doubleValue() : 0.0;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String shortFile(String p) {
        if (p == null) {
            return "";
        }
        int i = p.lastIndexOf('/');
        return i >= 0 ? p.substring(i + 1) : p;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\"", "'");
    }

    @SuppressWarnings("unchecked")
    private static List<Object> castList(Object o) {
        return o instanceof List<?> l ? (List<Object>) l : List.of();
    }
}
