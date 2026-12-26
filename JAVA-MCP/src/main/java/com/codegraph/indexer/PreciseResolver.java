package com.codegraph.indexer;

import com.codegraph.indexer.ParsedFile.RawCall;

/**
 * 精确解析层的调用点解析器（P2）：JDT（进程内 Eclipse JDT 绑定）或 SCIP（导入 scip-java 产出的 index.scip）。
 *
 * <p>语义是三态：{@link Kind#TARGET} 命中仓库内符号（边标 EXACT、resolver 为 {@link #id()}）；
 * {@link Kind#EXTERNAL} 已确认解析到外部声明（JDK / 第三方库，不建内部边、不算未解析）；
 * {@link Kind#NONE} 本层没有该调用点的事实（交回 Symbol Solver / 兜底逻辑，不伪造结论）。
 */
public interface PreciseResolver extends AutoCloseable {

    enum Kind { TARGET, EXTERNAL, NONE }

    /** 一次调用点的精确解析结果。 */
    record Outcome(Kind kind, String dstKey) {
        private static final Outcome NONE = new Outcome(Kind.NONE, null);
        private static final Outcome EXTERNAL = new Outcome(Kind.EXTERNAL, null);

        public static Outcome none() {
            return NONE;
        }

        public static Outcome external() {
            return EXTERNAL;
        }

        public static Outcome target(String dstKey) {
            return new Outcome(Kind.TARGET, dstKey);
        }
    }

    /** 写进 Edge.resolver 的标识（{@code jdt} / {@code scip}）。 */
    String id();

    /**
     * 解析单个调用点。
     *
     * @param relPath 相对仓库根的文件路径（/ 分隔）
     * @param call    解析器已抽取的调用点（含行号、方法名、参数个数）
     * @param index   当前符号索引
     */
    Outcome resolveCall(String relPath, RawCall call, SymbolIndex index);

    /**
     * 可选：索引器在解析调用前批量预解析这些文件（JDT 用 {@code createASTs} 一次建环境；SCIP 无操作）。
     * 默认空实现；未预解析的文件仍由 {@link #resolveCall} 自行兜底。
     */
    default void prepare(java.util.Collection<String> relPaths) {
    }

    /** 本次索引的摘要（写进 index 输出，便于诊断）。 */
    default java.util.Map<String, Object> summary() {
        return java.util.Map.of();
    }

    @Override
    default void close() {
    }
}
