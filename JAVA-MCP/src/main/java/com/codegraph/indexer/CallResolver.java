package com.codegraph.indexer;

import com.codegraph.indexer.ParsedFile.RawCall;
import com.codegraph.indexer.ParsedFile.SolverCall;
import com.codegraph.indexer.ParsedFile.TypeRef;
import com.codegraph.indexer.SolverContext.OverrideRef;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.EdgeTier;
import com.codegraph.model.Symbol;
import com.codegraph.model.SymbolKind;
import com.codegraph.model.UnresolvedRef;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 把单文件原始引用解析成图谱边，并记录未能解析的引用（只披露，不伪造边）。
 *
 * <p>两条解析路径：
 * <ol>
 *   <li><b>Symbol Solver 路径（P1，{@code --resolver=auto|solver}）</b>：调用点已被解析到具体声明
 *       （{@link SolverCall}）。目标符号在图谱内 → {@link EdgeTier#EXACT}（resolver=symbol-solver，置信度 1.0）；
 *       声明方是外部类型（JDK/三方库）→ 静默忽略（不是缺口也不建内部边）；声明方在图谱内但符号缺失
 *       → 记为 {@code MEMBER_NOT_IN_GRAPH}。</li>
 *   <li><b>fast 路径（AST 启发式，{@code --resolver=fast} 或 auto 下 Solver 失败的兜底）</b>：
 *       接收者类型可解析到仓库内类型 → 在该类型及父类链上按 方法名 + 参数个数 + 参数类型 选最优匹配
 *       （{@link EdgeTier#INFERRED}/{@link EdgeTier#HEURISTIC}）；接收者无法判定时仅在全局唯一同名方法且参数个数
 *       匹配时以 0.3 连接（{@link EdgeTier#NAME_ONLY}）；{@code new Foo(...)} 找不到显式构造器时连到 Foo 类型
 *       （0.6，INFERRED）。</li>
 * </ol>
 *
 * <p>类型级边：EXTENDS/IMPLEMENTS 为声明级事实（EXACT）；REFERENCES_TYPE 在 Solver 解析到仓库内类型时也是 EXACT，
 * 否则保守记为 INFERRED（0.8）。Solver 解析到仓库外类型的 REFERENCES_TYPE 会被丢弃而非按简单名误连。
 */
public final class CallResolver {

    private static final String RESOLVER = Edge.RESOLVER_JAVA_AST;
    private static final String SOLVER = Edge.RESOLVER_SYMBOL_SOLVER;

    private CallResolver() {
    }

    public record Resolved(String dstKey, double confidence, EdgeTier tier, String resolver) {
        /** fast 路径默认 resolver=java-ast。 */
        public Resolved(String dstKey, double confidence, EdgeTier tier) {
            this(dstKey, confidence, tier, RESOLVER);
        }
    }

    private record Resolution(String dstKey, double confidence, EdgeTier tier, String resolver, String hint, String reason) {
        boolean ok() {
            return dstKey != null;
        }

        static Resolution ok(Resolved r) {
            return new Resolution(r.dstKey(), r.confidence(), r.tier(), r.resolver(), null, null);
        }

        static Resolution ok(String dstKey, double confidence, EdgeTier tier, String resolver) {
            return new Resolution(dstKey, confidence, tier, resolver, null, null);
        }

        static Resolution fail(String hint, String reason) {
            return new Resolution(null, 0, null, null, hint, reason);
        }

        /** 已知无需入图（如解析到外部库方法）：不建边，也不记未解析。 */
        static Resolution ignore() {
            return new Resolution(null, 0, null, null, null, null);
        }
    }

    // ------------------------------------------------------------------ 类型级边

    public static List<Edge> resolveTypeEdges(ParsedFile file, SymbolIndex index) {
        return resolveTypeEdges(file, index, null);
    }

    public static List<Edge> resolveTypeEdges(ParsedFile file, SymbolIndex index, List<UnresolvedRef> unresolvedOut) {
        return resolveTypeEdges(file, index, unresolvedOut, null);
    }

    /**
     * @param skipInheritanceOwners 已由精确层（JDT 类型绑定）接管继承关系的 owner 类型 key：
     *                              跳过它们的 EXTENDS/IMPLEMENTS，避免重复边与把外部父类型记成未解析；
     *                              REFERENCES_TYPE 仍照常处理。
     */
    public static List<Edge> resolveTypeEdges(ParsedFile file, SymbolIndex index, List<UnresolvedRef> unresolvedOut,
                                              Set<String> skipInheritanceOwners) {
        List<Edge> out = new ArrayList<>();
        for (TypeRef tr : file.typeRefs()) {
            if (skipInheritanceOwners != null && tr.kind() != EdgeKind.REFERENCES_TYPE
                    && skipInheritanceOwners.contains(tr.ownerKey())) {
                continue;
            }
            Optional<Symbol> target = index.resolveType(tr.targetSimpleName(), file.packageName(), file.imports());
            if (target.isEmpty()) {
                // Solver 已解析为全限定名但不在图谱内 → 外部类型（JDK/三方库），与调用路径的 EXTERNAL 口径一致：不记缺口
                if (tr.solverResolved() && tr.targetSimpleName() != null && tr.targetSimpleName().indexOf('.') > 0) {
                    continue;
                }
                // 只披露继承/实现链未解析（REFERENCES_TYPE 未解析通常是 JDK/外部库类型，不逐条入库以免噪声）
                if (unresolvedOut != null && tr.kind() != EdgeKind.REFERENCES_TYPE) {
                    unresolvedOut.add(new UnresolvedRef(file.path(), tr.line(), tr.ownerKey(),
                            tr.targetSimpleName(), null, "TYPE_NOT_IN_GRAPH"));
                }
                continue;
            }
            String dst = target.get().key();
            if (dst.equals(tr.ownerKey())) {
                continue;
            }
            // 自身嵌套类型的互相引用不算外部依赖
            if (dst.startsWith(tr.ownerKey() + ".") || tr.ownerKey().startsWith(dst + ".")) {
                continue;
            }
            boolean exact = tr.kind() != EdgeKind.REFERENCES_TYPE || tr.solverResolved();
            double conf = exact ? 1.0 : 0.8;
            EdgeTier tier = exact ? EdgeTier.EXACT : EdgeTier.INFERRED;
            String resolver = tr.solverResolved() ? SOLVER : RESOLVER;
            out.add(new Edge(tr.ownerKey(), dst, tr.kind(), tr.line(), conf, file.path(), tier, resolver));
        }
        return out;
    }

    // ------------------------------------------------------------------ P1-2 分发边

    /**
     * 接口/父类方法 → 实现/覆写方法 的分发边（{@link EdgeKind#DISPATCHES_TO}）。
     * 输入是 Symbol Solver 解析出的声明级覆写事实（{@link OverrideRef}）；两端符号都在图谱内才建边，
     * 证据层级为 {@link EdgeTier#EXACT}（声明级事实），resolver={@code symbol-solver}。
     */
    public static List<Edge> resolveDispatchEdges(ParsedFile file, SymbolIndex index) {
        List<Edge> out = new ArrayList<>();
        if (file.overrides() == null || file.overrides().isEmpty()) {
            return out;
        }
        for (OverrideRef o : file.overrides()) {
            Symbol impl = index.get(o.implKey());
            Symbol anc = index.get(o.overriddenKey());
            if (impl == null || anc == null || impl.kind() != SymbolKind.METHOD || anc.kind() != SymbolKind.METHOD) {
                continue;
            }
            if (impl.key().equals(anc.key())) {
                continue;
            }
            out.add(new Edge(anc.key(), impl.key(), EdgeKind.DISPATCHES_TO, o.line(), 1.0, file.path(),
                    EdgeTier.EXACT, SOLVER));
        }
        return out;
    }

    /**
     * 结构级分发边（fast 模式 / Solver 缺失时的兜底）：同一类型层级中方法名 + 参数个数 + 参数 key 类型完全一致。
     * 仅用于无泛型替换的覆写；两端签名 key 相同即声明级事实（{@link EdgeTier#EXACT}，resolver={@code java-ast}）。
     * 返回 {@code [sourceKey, targetKey]} 对，供索引器批量写入。
     */
    public static List<String[]> structuralDispatchPairs(List<Symbol> allSymbols,
                                                         java.util.Map<String, java.util.Set<String>> parents) {
        List<String[]> out = new ArrayList<>();
        java.util.Map<String, List<Symbol>> methodsByOwnerName = new java.util.HashMap<>();
        for (Symbol s : allSymbols) {
            if (s.kind() == SymbolKind.METHOD && s.parentKey() != null) {
                methodsByOwnerName.computeIfAbsent(s.parentKey() + "#" + s.name(), k -> new ArrayList<>()).add(s);
            }
        }
        for (Symbol impl : allSymbols) {
            if (impl.kind() != SymbolKind.METHOD || impl.parentKey() == null) {
                continue;
            }
            String mods = impl.modifiers() == null ? "" : impl.modifiers();
            if (mods.contains("static") || mods.contains("private")) {
                continue;
            }
            String sig = signatureSuffix(impl.key());
            if (sig == null) {
                continue;
            }
            java.util.Set<String> visited = new java.util.HashSet<>();
            java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
            java.util.Set<String> direct = parents.get(impl.parentKey());
            if (direct != null) {
                queue.addAll(direct);
            }
            while (!queue.isEmpty()) {
                String anc = queue.poll();
                if (anc == null || !visited.add(anc)) {
                    continue;
                }
                for (Symbol am : methodsByOwnerName.getOrDefault(anc + "#" + impl.name(), List.of())) {
                    if (am.key().equals(impl.key())) {
                        continue;
                    }
                    String amods = am.modifiers() == null ? "" : am.modifiers();
                    if (amods.contains("static") || amods.contains("private")) {
                        continue;
                    }
                    if (sig.equals(signatureSuffix(am.key()))) {
                        out.add(new String[]{am.key(), impl.key(), String.valueOf(impl.startLine())});
                    }
                }
                java.util.Set<String> up = parents.get(anc);
                if (up != null) {
                    queue.addAll(up);
                }
            }
        }
        return out;
    }

    /** key 的签名部分：{@code pkg.Cls#m(String,int)} → {@code m(String,int)}；非方法 key 返回 null。 */
    private static String signatureSuffix(String key) {
        int hash = key.indexOf('#');
        return hash < 0 ? null : key.substring(hash + 1);
    }

    // ------------------------------------------------------------------ 调用边

    /** 兼容旧调用：按 fast 语义解析。 */
    public static List<Edge> resolveCalls(ParsedFile file, SymbolIndex index) {
        return resolveCalls(file, index, null, ResolverMode.FAST);
    }

    public static List<Edge> resolveCalls(ParsedFile file, SymbolIndex index, List<UnresolvedRef> unresolvedOut) {
        return resolveCalls(file, index, unresolvedOut, ResolverMode.FAST);
    }

    public static List<Edge> resolveCalls(ParsedFile file, SymbolIndex index, List<UnresolvedRef> unresolvedOut,
                                          ResolverMode mode) {
        return resolveCalls(file, index, unresolvedOut, mode, null);
    }

    /**
     * 调用边解析（P2 起支持精确解析层）。
     *
     * @param precise 精确事实来源（JDT / SCIP；可为 null）。命中仓库内声明 → EXACT、resolver 为 {@code jdt}/{@code scip}；
     *                已确认外部声明 → 忽略；无事实 → 回退 Solver / fast（由 {@code mode} 决定是否允许启发式兜底）
     */
    public static List<Edge> resolveCalls(ParsedFile file, SymbolIndex index, List<UnresolvedRef> unresolvedOut,
                                          ResolverMode mode, PreciseResolver precise) {
        List<Edge> out = new ArrayList<>();
        ResolverMode m = mode == null ? ResolverMode.FAST : mode;
        for (RawCall c : file.calls()) {
            Resolution r = resolveCall(c, file, index, m, precise);
            if (!r.ok()) {
                if (unresolvedOut != null && r.reason() != null) {
                    unresolvedOut.add(new UnresolvedRef(file.path(), c.line(), c.ownerKey(),
                            c.methodName(), r.hint(), r.reason()));
                }
                continue;
            }
            if (r.dstKey().equals(c.ownerKey())) {
                continue; // 自递归调用不建边，也不算未解析
            }
            out.add(new Edge(c.ownerKey(), r.dstKey(), EdgeKind.CALLS, c.line(), round2(r.confidence()),
                    file.path(), r.tier() == null ? EdgeTier.HEURISTIC : r.tier(),
                    r.resolver() == null ? RESOLVER : r.resolver()));
        }
        return out;
    }

    private static Resolution resolveCall(RawCall c, ParsedFile file, SymbolIndex index, ResolverMode mode,
                                          PreciseResolver precise) {
        // 数组类型（new String[]::new / arr.clone() 等）：数组永远不是图谱内类型声明，解析不到不算缺口
        if (c.receiverType() != null && c.receiverType().trim().endsWith("[]")) {
            return Resolution.ignore();
        }
        if (precise != null) {
            PreciseResolver.Outcome o;
            try {
                o = precise.resolveCall(file.path(), c, index);
            } catch (RuntimeException e) {
                o = PreciseResolver.Outcome.none();
            }
            if (o != null) {
                if (o.kind() == PreciseResolver.Kind.TARGET && o.dstKey() != null) {
                    return Resolution.ok(new Resolved(o.dstKey(), 1.0, EdgeTier.EXACT, precise.id()));
                }
                if (o.kind() == PreciseResolver.Kind.EXTERNAL) {
                    return Resolution.ignore();
                }
            }
        }
        SolverCall sc = c.solver();
        if (sc != null) {
            Resolution solved = resolveWithSolver(c, index);
            if (solved != null) {
                return solved;
            }
            // Solver 解析失败（缺少依赖 / lambda·泛型推断边界）：
            if (mode == ResolverMode.SOLVER) {
                String hint = c.receiverType() != null ? c.receiverType() : TypeNames.typeKeyOf(c.ownerKey());
                return Resolution.fail(hint, "SOLVER_UNRESOLVED");
            }
            // auto 模式：回退 fast 启发式（边仍标 INFERRED/HEURISTIC/NAME_ONLY，resolver=java-ast）
            Resolution fr = resolveFast(c, file, index);
            if (fr.ok() && fr.tier() == EdgeTier.NAME_ONLY) {
                // Solver 已经失败、fast 又只能靠「全局唯一同名方法」猜时宁可不连：
                // 典型误报 out.computeIfAbsent(...).add(s) 被连到仓库里唯一的 add 方法
                String hint = c.receiverType() != null ? c.receiverType() : TypeNames.typeKeyOf(c.ownerKey());
                return Resolution.fail(hint, "SOLVER_UNRESOLVED");
            }
            return fr;
        }
        return resolveFast(c, file, index);
    }

    /**
     * Solver 路径。返回 {@code null} 表示 Solver 解析失败、需要调用方决定回退还是记未解析。
     */
    private static Resolution resolveWithSolver(RawCall c, SymbolIndex index) {
        SolverCall s = c.solver();
        if (s.status() == SolverCall.Status.FAILED) {
            return null;
        }
        String owner = s.declaringTypeKey();
        if (owner == null || owner.isEmpty()) {
            return Resolution.ignore();
        }
        // 1) 解析到仓库内具体声明 → 声明级事实，EXACT
        if (s.targetKey() != null) {
            Symbol exact = index.get(s.targetKey());
            if (exact != null) {
                return Resolution.ok(new Resolved(s.targetKey(), 1.0, EdgeTier.EXACT, SOLVER));
            }
        }
        Symbol ownerSym = index.get(owner);
        if (ownerSym == null || !ownerSym.isType()) {
            // 声明方是外部类型（JDK / 三方库）：调用已解析到外部，不建内部边，也不算解析缺口
            return Resolution.ignore();
        }
        // 2) 声明方在仓库内但符号 key 没命中（默认构造器 / 匿名类 / 可变参数 key / 合成成员）
        if ("<init>".equals(c.methodName())) {
            List<Symbol> ctors = matchArity(index.methodsOf(owner, "<init>"), c.argCount());
            if (ctors.size() == 1) {
                return Resolution.ok(new Resolved(ctors.get(0).key(), 1.0, EdgeTier.EXACT, SOLVER));
            }
            // 无显式构造器（默认构造）或重载无法消歧：构造该类型本身是确切事实 → 指向类型符号（与既有约定一致）
            return Resolution.ok(new Resolved(owner, 1.0, EdgeTier.EXACT, SOLVER));
        }
        List<Symbol> cands = matchArity(index.methodsOf(owner, c.methodName()), c.argCount());
        if (cands.size() == 1) {
            return Resolution.ok(new Resolved(cands.get(0).key(), 1.0, EdgeTier.EXACT, SOLVER));
        }
        if (ownerSym.kind() == SymbolKind.ENUM && c.argCount() >= 0 && isEnumSynthetic(c.methodName(), c.argCount())) {
            // 枚举编译器合成方法 values()/valueOf(String)：类型级事实，指向枚举类型符号
            return Resolution.ok(new Resolved(owner, 1.0, EdgeTier.EXACT, SOLVER));
        }
        return Resolution.fail(owner + "#" + c.methodName(), "MEMBER_NOT_IN_GRAPH");
    }

    private static boolean isEnumSynthetic(String name, int argCount) {
        return ("values".equals(name) && argCount == 0) || ("valueOf".equals(name) && argCount == 1);
    }

    private static List<Symbol> matchArity(List<Symbol> candidates, int argCount) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        if (argCount < 0) {
            return candidates;
        }
        List<Symbol> out = new ArrayList<>();
        for (Symbol s : candidates) {
            if (TypeNames.paramCount(s.key()) == argCount) {
                out.add(s);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ fast 路径（v0.2 启发式，保持不变）

    private static Resolution resolveFast(RawCall c, ParsedFile file, SymbolIndex index) {
        String ownerType = TypeNames.typeKeyOf(c.ownerKey());
        String hint = c.receiverType() != null ? c.receiverType() : ownerType;

        if ("<init>".equals(c.methodName())) {
            if (c.superCall()) {
                String sup = index.superOf(ownerType);
                if (sup == null) {
                    return Resolution.fail("super", "SUPER_NOT_IN_GRAPH");
                }
                Resolved r = pick(c, index.methodsOf(sup, "<init>"));
                return r != null ? Resolution.ok(r) : new Resolution(sup, 0.5, EdgeTier.INFERRED, RESOLVER, "super", null);
            }
            if (c.implicitThis()) {
                Resolved r = pick(c, index.methodsOf(ownerType, "<init>")); // this(...)
                return r != null ? Resolution.ok(r) : Resolution.fail(ownerType, "CONSTRUCTOR_NOT_FOUND");
            }
            if (c.receiverType() != null) {
                Optional<Symbol> t = index.resolveType(c.receiverType(), file.packageName(), file.imports());
                if (t.isPresent()) {
                    Resolved r = pick(c, index.methodsOf(t.get().key(), "<init>"));
                    // 隐式默认构造 → 指向类
                    return r != null ? Resolution.ok(r)
                            : new Resolution(t.get().key(), 0.6, EdgeTier.INFERRED, RESOLVER, c.receiverType(), null);
                }
                return Resolution.fail(c.receiverType(), "TYPE_NOT_IN_GRAPH");
            }
            return Resolution.fail(null, "RECEIVER_UNKNOWN");
        }

        if (c.implicitThis() || c.superCall()) {
            String start = c.superCall() ? index.superOf(ownerType) : ownerType;
            if (start == null) {
                return Resolution.fail("super", "SUPER_NOT_IN_GRAPH");
            }
            for (String t : index.hierarchy(start)) {
                Resolved r = pick(c, index.methodsOf(t, c.methodName()));
                if (r != null) {
                    return Resolution.ok(r);
                }
            }
            return Resolution.fail(hint, "METHOD_NOT_FOUND");
        }

        if (c.receiverType() != null) {
            Optional<Symbol> t = index.resolveType(c.receiverType(), file.packageName(), file.imports());
            if (t.isEmpty()) {
                return Resolution.fail(c.receiverType(), "TYPE_NOT_IN_GRAPH"); // 接收者是外部类型或无法判定，不猜测
            }
            for (String k : index.hierarchy(t.get().key())) {
                Resolved r = pick(c, index.methodsOf(k, c.methodName()));
                if (r != null) {
                    return Resolution.ok(r);
                }
            }
            return Resolution.fail(c.receiverType(), "METHOD_NOT_FOUND");
        }

        return fallbackGlobal(c, index);
    }

    private static Resolution fallbackGlobal(RawCall c, SymbolIndex index) {
        List<Symbol> candidates = new ArrayList<>();
        for (Symbol s : index.methodsByName(c.methodName())) {
            if (c.argCount() < 0 || TypeNames.paramCount(s.key()) == c.argCount()) {
                candidates.add(s);
            }
        }
        if (candidates.size() == 1) {
            return new Resolution(candidates.get(0).key(), 0.3, EdgeTier.NAME_ONLY, RESOLVER, null, null);
        }
        if (candidates.size() > 1) {
            return Resolution.fail(null, "AMBIGUOUS");
        }
        return Resolution.fail(null, "METHOD_NOT_FOUND");
    }

    /** 按参数个数过滤 + 参数类型打分，选最优候选。 */
    private static Resolved pick(RawCall c, List<Symbol> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        List<Symbol> arityMatched = new ArrayList<>();
        for (Symbol s : candidates) {
            if (c.argCount() < 0 || TypeNames.paramCount(s.key()) == c.argCount()) {
                arityMatched.add(s);
            }
        }
        if (arityMatched.isEmpty()) {
            return null;
        }
        Symbol best = null;
        double bestScore = -1;
        int bestKnown = 0;
        int bestMatched = 0;
        for (Symbol s : arityMatched) {
            List<String> params = TypeNames.paramTypes(s.key());
            int known = 0;
            int matched = 0;
            for (int i = 0; i < params.size() && i < c.argTypes().size(); i++) {
                String at = c.argTypes().get(i);
                String pt = params.get(i);
                if (at == null || pt == null) {
                    continue;
                }
                known++;
                if (at.equals(pt) || "Object".equals(pt)) {
                    matched++;
                }
            }
            double score = known == 0 ? 0.6 : 0.4 + 0.6 * (matched / (double) known);
            if (score > bestScore) {
                bestScore = score;
                best = s;
                bestKnown = known;
                bestMatched = matched;
            }
        }
        if (best == null) {
            return null;
        }
        // 参数个数唯一匹配且参数类型一致（或无参数可比对）→ INFERRED；存在多个重载候选或类型不一致 → HEURISTIC
        EdgeTier tier = arityMatched.size() == 1 && (bestKnown == 0 || bestMatched == bestKnown)
                ? EdgeTier.INFERRED : EdgeTier.HEURISTIC;
        if (best.isLombok()) {
            // Lombok 注解合成成员（getter/setter/构造器/builder）：注解语义即声明级事实，命中即 EXACT
            return new Resolved(best.key(), 1.0, EdgeTier.EXACT, Edge.RESOLVER_LOMBOK);
        }
        return new Resolved(best.key(), bestScore, tier);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
