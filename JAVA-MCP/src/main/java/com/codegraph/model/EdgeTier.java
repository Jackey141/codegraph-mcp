package com.codegraph.model;

/**
 * 边的证据层级（省思：解析器绝不把启发式边冒充精确边）。
 *
 * <ul>
 *   <li>{@code EXACT}：语法/声明级事实（EXTENDS/IMPLEMENTS 且目标类型在仓库内唯一解析）。</li>
 *   <li>{@code INFERRED}：接收者类型可判定、方法在类型/父类链上唯一匹配（按参数个数），或类型级引用解析。</li>
 *   <li>{@code HEURISTIC}：存在多个重载候选取最优、或参数类型未知时的推断。</li>
 *   <li>{@code NAME_ONLY}：接收者无法判定，仅凭全局唯一方法名 + 参数个数兜底（低置信度）。</li>
 * </ul>
 */
public enum EdgeTier {
    EXACT,
    INFERRED,
    HEURISTIC,
    NAME_ONLY
}
