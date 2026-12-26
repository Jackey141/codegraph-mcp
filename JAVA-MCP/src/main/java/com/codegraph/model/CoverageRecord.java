package com.codegraph.model;

/**
 * JaCoCo 方法级覆盖记录（P2）：一条记录对应「图谱符号 + 覆盖来源标签」。
 *
 * <p>{@code testLabel} 为空串表示整体聚合报告（无法归因到具体测试）；非空表示按测试标签导入的
 * 单测覆盖（标签解析到测试符号 key 或原始标签字符串）。
 */
public record CoverageRecord(
        String symbolKey,
        String className,
        String methodName,
        String descriptor,
        int line,
        int lineCovered,
        int lineMissed,
        int instrCovered,
        int instrMissed,
        int branchCovered,
        int branchMissed,
        boolean methodCovered,
        String testLabel,
        String matchedBy
) {

    /** 该方法是否被至少执行过一次（任一覆盖信号 > 0）。 */
    public boolean covered() {
        return methodCovered || lineCovered > 0 || instrCovered > 0;
    }

    /** 行覆盖率（0..1）；无行数据时返回 0。 */
    public double lineRatio() {
        int total = lineCovered + lineMissed;
        return total <= 0 ? 0.0 : Math.round(lineCovered * 1000.0 / total) / 1000.0;
    }

    public CoverageRecord withLabel(String label) {
        return new CoverageRecord(symbolKey, className, methodName, descriptor, line, lineCovered, lineMissed,
                instrCovered, instrMissed, branchCovered, branchMissed, methodCovered, label, matchedBy);
    }
}
