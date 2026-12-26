package com.codegraph.indexer;

import java.util.Locale;

/**
 * 解析模式（本项目的精度层）。
 *
 * <ul>
 *   <li>{@code fast}：纯 AST 启发式（v0.2 行为，零额外依赖成本）。</li>
 *   <li>{@code auto}（默认）：启用 Symbol Solver；解析失败的调用点回退 fast 启发式（仍标 INFERRED/HEURISTIC/NAME_ONLY）。</li>
 *   <li>{@code solver}：只信任 Symbol Solver；解析失败的调用点记入 unresolved_refs（reason=SOLVER_UNRESOLVED），
 *       不再用启发式补边（最干净、EXACT 口径最严）。</li>
 *   <li>{@code jdt}（P2 precise）：调用解析优先用 Eclipse JDT（ASTParser 绑定解析，{@code resolver=jdt}），
 *       缺失/歧义处回退 Symbol Solver → fast；JDT 不可用时自动回退 {@code auto} 并 warning。</li>
 *   <li>{@code scip}（P2 precise）：调用解析优先导入 {@code index.scip}（scip-java 输出，{@code resolver=scip}），
 *       缺失处回退 Symbol Solver（严格，不回退启发式）；SCIP 文件缺失/损坏时自动回退 {@code auto} 并 warning。</li>
 * </ul>
 *
 * <p>证据口径：只有声明级解析命中「仓库内声明」的调用/构造/类型引用才标 {@code EXACT}，
 * 边上的 {@code resolver} 记 {@code jdt} / {@code scip} / {@code symbol-solver}；启发式边仍记 {@code java-ast}，层级不变。
 */
public enum ResolverMode {
    FAST("fast"),
    AUTO("auto"),
    SOLVER("solver"),
    JDT("jdt"),
    SCIP("scip");

    private final String id;

    ResolverMode(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    /** 是否为外部精确解析工具提供的模式（jdt / scip）。 */
    public boolean isPrecise() {
        return this == JDT || this == SCIP;
    }

    /** 解析 CLI 取值；空/空白返回 null（表示未指定，由调用方决定默认值）。 */
    public static ResolverMode parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String t = text.trim().toLowerCase(Locale.ROOT);
        return switch (t) {
            case "fast" -> FAST;
            case "auto" -> AUTO;
            case "solver", "strict" -> SOLVER;
            case "jdt" -> JDT;
            case "scip" -> SCIP;
            default -> throw new IllegalArgumentException("未知 --resolver 取值: " + text + "（可选 fast|auto|solver|jdt|scip）");
        };
    }

    public static ResolverMode fromId(String id, ResolverMode fallback) {
        if (id == null || id.isBlank()) {
            return fallback;
        }
        for (ResolverMode m : values()) {
            if (m.id.equalsIgnoreCase(id.trim())) {
                return m;
            }
        }
        return fallback;
    }
}
