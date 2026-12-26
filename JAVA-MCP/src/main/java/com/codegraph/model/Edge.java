package com.codegraph.model;

/**
 * 关系边。srcKey/dstKey 为符号 key；filePath + line 记录边在源码里的位置（调用点/引用点）。
 *
 * <p>tier/resolver 记录这条边是怎么来的：{@link EdgeTier} 表示证据层级，resolver 表示解析器来源
 * （当前快速层固定为 {@code java-ast}；后续 symbol-solver / jdt / scip 会写不同值）。
 */
public record Edge(
        String srcKey,
        String dstKey,
        EdgeKind kind,
        int line,
        double confidence,
        String filePath,
        EdgeTier tier,
        String resolver
) {

    public static final String RESOLVER_JAVA_AST = "java-ast";
    /** P1：JavaParser Symbol Solver 解析到声明级事实的边。 */
    public static final String RESOLVER_SYMBOL_SOLVER = "symbol-solver";
    /** P1-3：命中 Lombok 注解合成成员（getter/setter/构造器/builder/log）的调用边。 */
    public static final String RESOLVER_LOMBOK = "lombok";
    /** P2：Eclipse JDT（ASTParser 绑定解析）给出的声明级调用边。 */
    public static final String RESOLVER_JDT = "jdt";
    /** P2：导入 scip-java 产出的 SCIP 索引（index.scip）给出的声明级调用边。 */
    public static final String RESOLVER_SCIP = "scip";

    /** 兼容旧调用点：默认 HEURISTIC + java-ast（新代码应显式给出 tier）。 */
    public Edge(String srcKey, String dstKey, EdgeKind kind, int line, double confidence, String filePath) {
        this(srcKey, dstKey, kind, line, confidence, filePath, EdgeTier.HEURISTIC, RESOLVER_JAVA_AST);
    }
}
