package com.codegraph.coverage;

import com.codegraph.model.CoverageRecord;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 已加载的覆盖率视图（P2）：聚合覆盖（{@code aggregate}）与按测试归因的覆盖（{@code perTest}）。
 *
 * <p>如实区分两种证据强度：
 * <ul>
 *   <li>聚合报告（普通 {@code jacoco.xml}）：知道「哪些方法被测试套件执行过」，但无法归因到具体测试；</li>
 *   <li>per-test 报告（按测试拆分的 XML 或显式标签 {@code label=path}）：知道「某个测试覆盖了哪些方法」，
 *       才能把测试标为 {@code coverage}/{@code both} 并用于缩减运行集。</li>
 * </ul>
 */
public final class LoadedCoverage {

    /** 聚合覆盖：symbolKey → 覆盖记录（空标签）。 */
    private final Map<String, CoverageRecord> aggregate = new LinkedHashMap<>();
    /** per-test 覆盖：标签 key（解析后的测试符号 key 或原始标签）→ symbolKey → 覆盖记录。 */
    private final Map<String, Map<String, CoverageRecord>> perTest = new LinkedHashMap<>();
    private final List<Map<String, Object>> sources = new ArrayList<>();
    private boolean hasAggregate;
    private int totalMethods;
    private int matchedMethods;
    private int unmatchedMethods;

    public Map<String, CoverageRecord> aggregate() {
        return aggregate;
    }

    public Map<String, Map<String, CoverageRecord>> perTest() {
        return perTest;
    }

    public List<Map<String, Object>> sources() {
        return sources;
    }

    public boolean hasAggregate() {
        return hasAggregate;
    }

    public boolean hasPerTest() {
        return !perTest.isEmpty();
    }

    public int totalMethods() {
        return totalMethods;
    }

    public int matchedMethods() {
        return matchedMethods;
    }

    public int unmatchedMethods() {
        return unmatchedMethods;
    }

    void addSource(Map<String, Object> source) {
        sources.add(source);
    }

    void addAggregate(List<CoverageRecord> rows) {
        hasAggregate = true;
        for (CoverageRecord r : rows) {
            aggregate.put(r.symbolKey(), r);
        }
    }

    void addPerTest(String labelKey, List<CoverageRecord> rows) {
        Map<String, CoverageRecord> m = perTest.computeIfAbsent(labelKey, k -> new LinkedHashMap<>());
        for (CoverageRecord r : rows) {
            m.put(r.symbolKey(), r.withLabel(labelKey));
        }
    }

    void count(int methods, int matched, int unmatched) {
        totalMethods += methods;
        matchedMethods += matched;
        unmatchedMethods += unmatched;
    }

    /** 某符号的合并覆盖记录：先聚合，再任意 per-test（同符号取 covered 优先）。 */
    public CoverageRecord recordFor(String symbolKey) {
        CoverageRecord agg = aggregate.get(symbolKey);
        if (agg != null && agg.covered()) {
            return agg;
        }
        for (Map<String, CoverageRecord> m : perTest.values()) {
            CoverageRecord r = m.get(symbolKey);
            if (r != null && r.covered()) {
                return r;
            }
        }
        return agg;
    }

    /** 该符号是否被（任意来源）证明执行过。 */
    public boolean covered(String symbolKey) {
        CoverageRecord r = recordFor(symbolKey);
        return r != null && r.covered();
    }

    /** 某符号是否在指定的 per-test 覆盖映射中执行过。 */
    public static boolean coversAny(Map<String, CoverageRecord> perTestRows, Set<String> relevantSymbols) {
        if (perTestRows == null || perTestRows.isEmpty() || relevantSymbols.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, CoverageRecord> e : perTestRows.entrySet()) {
            if (relevantSymbols.contains(e.getKey()) && e.getValue().covered()) {
                return true;
            }
        }
        return false;
    }

    /** 合并某测试的类级与方法级 per-test 覆盖（键均为符号 key）。 */
    public Map<String, CoverageRecord> perTestFor(String testKey, String testClassKey) {
        if (perTest.isEmpty()) {
            return Map.of();
        }
        Map<String, CoverageRecord> classRows = testClassKey == null ? null : perTest.get(testClassKey);
        Map<String, CoverageRecord> methodRows = testKey == null ? null : perTest.get(testKey);
        if (classRows == null && methodRows == null) {
            return Map.of();
        }
        if (classRows == null) {
            return methodRows;
        }
        if (methodRows == null) {
            return classRows;
        }
        Map<String, CoverageRecord> merged = new LinkedHashMap<>(classRows);
        merged.putAll(methodRows);
        return merged;
    }

    /** 所有 per-test 标签 key（去重保序）。 */
    public Set<String> labels() {
        return new LinkedHashSet<>(perTest.keySet());
    }
}
