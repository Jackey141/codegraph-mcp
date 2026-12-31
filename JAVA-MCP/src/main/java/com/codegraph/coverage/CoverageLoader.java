package com.codegraph.coverage;

import com.codegraph.graph.GraphStore;
import com.codegraph.model.CoverageRecord;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 覆盖率加载与导入（P2）。
 *
 * <p>输入 spec 语义：
 * <ul>
 *   <li>{@code null}：不启用覆盖率；</li>
 *   <li>{@code ""} 或 {@code @stored}：读取图谱库中已导入的覆盖率（{@code coverage import} 写入）；</li>
 *   <li>其它：路径列表（分号/逗号/系统路径分隔符分隔）。
 *     文件默认为聚合报告；目录则把其中每个 {@code *.xml} 当作一个按测试归因的报告，
 *     文件名（去 {@code .xml} 与 {@code TEST-} 前缀）解析为测试类/方法标签，{@code jacoco.xml}/{@code report.xml}/{@code aggregate.xml} 视为聚合；
 *     也可写 {@code label=path} 显式归因。</li>
 * </ul>
 */
public final class CoverageLoader {

    public static final String STORED_ALIAS = "@stored";

    private CoverageLoader() {
    }

    // ------------------------------------------------------------------ 加载

    public static LoadedCoverage load(String spec, GraphStore store) {
        LoadedCoverage cov = new LoadedCoverage();
        if (spec == null) {
            return cov;
        }
        String s = spec.trim();
        if (s.isEmpty() || STORED_ALIAS.equalsIgnoreCase(s)) {
            loadStored(store, cov);
            return cov;
        }
        String repoRoot = store.getMeta("repo_root").orElse(null);
        List<String> items = splitSpec(s);
        if (items.isEmpty()) {
            throw new IllegalArgumentException("覆盖率规格不能为空或仅包含分隔符: " + spec);
        }
        for (String item : items) {
            String label = null;
            String pathPart = item;
            int eq = item.indexOf('=');
            if (eq == 0) {
                throw new IllegalArgumentException("覆盖率标签不能为空: " + item + "（格式 label=path 或直接 path）");
            }
            if (eq > 0 && !looksLikePath(item.substring(0, eq))) {
                label = item.substring(0, eq).trim();
                pathPart = item.substring(eq + 1).trim();
            }
            if (pathPart.isEmpty()) {
                throw new IllegalArgumentException("覆盖率路径不能为空: " + item + "（格式 label=path 或直接 path）");
            }
            Path p = resolvePath(pathPart, repoRoot);
            if (!Files.exists(p)) {
                throw new IllegalArgumentException("覆盖率文件/目录不存在: " + pathPart + "（解析为 " + p + "）");
            }
            if (Files.isDirectory(p)) {
                List<Path> xmls = listXml(p);
                if (xmls.isEmpty()) {
                    throw new IllegalArgumentException("覆盖率目录中没有 *.xml: " + p);
                }
                for (Path x : xmls) {
                    String derived = deriveLabel(x);
                    if (derived == null) {
                        addFile(cov, store, x, "", null);
                    } else {
                        addFile(cov, store, x, resolveLabel(store, derived), derived);
                    }
                }
            } else {
                if (label == null) {
                    addFile(cov, store, p, "", null);
                } else {
                    addFile(cov, store, p, resolveLabel(store, label), label);
                }
            }
        }
        return cov;
    }

    private static void addFile(LoadedCoverage cov, GraphStore store, Path xml, String labelKey, String rawLabel) {
        JaCoCoXml.Report report = JaCoCoXml.parse(xml);
        CoverageMapper.Mapped mapped = CoverageMapper.map(store, report.methodCoverages(), labelKey);
        boolean aggregate = labelKey == null || labelKey.isEmpty();
        if (aggregate) {
            cov.addAggregate(mapped.records());
        } else {
            cov.addPerTest(labelKey, mapped.records());
        }
        cov.count(report.methods(), mapped.records().size(), mapped.unmatched().size());
        Map<String, Object> src = new LinkedHashMap<>();
        src.put("path", xml.toAbsolutePath().normalize().toString().replace('\\', '/'));
        src.put("aggregate", aggregate);
        if (!aggregate) {
            src.put("label", rawLabel == null ? labelKey : rawLabel);
            src.put("labelKey", labelKey);
        }
        src.put("classes", report.classes());
        src.put("methods", report.methods());
        src.put("matched", mapped.records().size());
        src.put("unmatched", mapped.unmatched().size());
        cov.addSource(src);
    }

    private static void loadStored(GraphStore store, LoadedCoverage cov) {
        List<CoverageRecord> rows = store.allCoverage();
        Set<String> labels = new LinkedHashSet<>();
        for (CoverageRecord r : rows) {
            String label = r.testLabel() == null ? "" : r.testLabel();
            if (label.isEmpty()) {
                cov.addAggregate(List.of(r));
            } else {
                labels.add(label);
                cov.addPerTest(label, List.of(r));
            }
        }
        cov.count(rows.size(), rows.size(), 0);
        Map<String, Object> src = new LinkedHashMap<>();
        src.put("stored", true);
        src.put("rows", rows.size());
        src.put("labels", new ArrayList<>(labels));
        cov.addSource(src);
    }

    // ------------------------------------------------------------------ 导入（落库）

    /**
     * 解析一份 JaCoCo XML 并写入图谱库的 {@code coverage_methods} 表。
     *
     * @param testLabel 为空表示聚合覆盖（替换旧聚合行）；非空表示按该测试标签归因（替换该标签的旧行）
     * @param reset     true 时先清空全部已有覆盖率再写入
     */
    public static Map<String, Object> importFile(GraphStore store, Path xml, String testLabel, boolean reset) {
        Path file = xml.toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException("覆盖率文件不存在或不是普通文件: " + xml);
        }
        JaCoCoXml.Report report;
        try {
            report = JaCoCoXml.parse(file);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("覆盖率文件无效: " + file.toString().replace('\\', '/') + "（" + e.getMessage()
                    + "）；请确认文件完整且为标准 JaCoCo <report> XML，可用 mvn jacoco:report 重新生成", e);
        }
        String rawLabel = testLabel == null ? "" : testLabel.trim();
        String labelKey = rawLabel.isEmpty() ? "" : resolveLabel(store, rawLabel);
        CoverageMapper.Mapped mapped = CoverageMapper.map(store, report.methodCoverages(), labelKey);
        if (reset) {
            store.clearCoverage();
        }
        store.replaceCoverage(labelKey, mapped.records());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("path", file.toString().replace('\\', '/'));
        out.put("aggregate", labelKey.isEmpty());
        out.put("label", rawLabel);
        out.put("labelKey", labelKey);
        out.put("sessions", report.sessions());
        out.put("classes", report.classes());
        out.put("methods", report.methods());
        out.put("coveredMethods", report.coveredMethods());
        out.put("matched", mapped.records().size());
        out.put("unmatched", mapped.unmatched().size());
        out.put("lineCovered", report.lineCovered());
        out.put("lineMissed", report.lineMissed());
        out.put("instructionCovered", report.instrCovered());
        out.put("instructionMissed", report.instrMissed());
        out.put("branchCovered", report.branchCovered());
        out.put("branchMissed", report.branchMissed());
        List<String> unmatchedSample = new ArrayList<>();
        for (JaCoCoXml.MethodCoverage m : mapped.unmatched()) {
            if (unmatchedSample.size() >= 10) {
                break;
            }
            unmatchedSample.add(m.className() + "#" + m.methodName() + (m.line() > 0 ? ":" + m.line() : ""));
        }
        out.put("unmatchedSample", unmatchedSample);
        out.put("storedRows", store.allCoverage().size());
        return out;
    }

    /** 库内覆盖率摘要（{@code coverage show} 用）。 */
    public static Map<String, Object> storedSummary(GraphStore store) {
        List<CoverageRecord> rows = store.allCoverage();
        Set<String> labels = new LinkedHashSet<>();
        int aggregateRows = 0;
        int coveredRows = 0;
        int matchedRows = 0;
        for (CoverageRecord r : rows) {
            String label = r.testLabel() == null ? "" : r.testLabel();
            if (label.isEmpty()) {
                aggregateRows++;
            } else {
                labels.add(label);
            }
            if (r.covered()) {
                coveredRows++;
            }
            if (r.matchedBy() != null) {
                matchedRows++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rows", rows.size());
        out.put("coveredRows", coveredRows);
        out.put("aggregateRows", aggregateRows);
        out.put("labels", new ArrayList<>(labels));
        out.put("labelCount", labels.size());
        out.put("hasAggregate", aggregateRows > 0);
        return out;
    }

    // ------------------------------------------------------------------ 标签解析

    /** 把测试标签（{@code Class#method}、{@code Class.method}、全限定名、唯一简单名）解析到图谱符号 key；解析不到返回原串。 */
    public static String resolveLabel(GraphStore store, String raw) {
        if (raw == null) {
            return "";
        }
        String label = raw.trim();
        if (label.isEmpty()) {
            return "";
        }
        if (!store.findSymbols("symbol_key = ?", List.of(label), "LIMIT 1").isEmpty()) {
            return label;
        }
        List<String> candidates = new ArrayList<>();
        candidates.add(label);
        if (!label.contains("#")) {
            int dot = label.lastIndexOf('.');
            if (dot > 0) {
                candidates.add(label.substring(0, dot) + "#" + label.substring(dot + 1));
            }
        }
        for (String c : candidates) {
            List<com.codegraph.model.Symbol> hits = store.findSymbols(
                    "qualified_name = ?", List.of(c), "LIMIT 2");
            if (hits.size() == 1) {
                return hits.get(0).key();
            }
            if (hits.size() > 1) {
                // 同名重载：优先无参/测试方法
                for (com.codegraph.model.Symbol s : hits) {
                    if (s.test()) {
                        return s.key();
                    }
                }
                return hits.get(0).key();
            }
            String like = escapeLike(c) + "(%";
            hits = store.findSymbols("symbol_key LIKE ? ESCAPE '\\'", List.of(like), "LIMIT 2");
            if (hits.isEmpty()) {
                hits = store.findSymbols("symbol_key LIKE ? ESCAPE '\\'", List.of("%." + like), "LIMIT 2");
            }
            if (hits.size() == 1) {
                return hits.get(0).key();
            }
            if (hits.size() > 1) {
                for (com.codegraph.model.Symbol s : hits) {
                    if (s.test()) {
                        return s.key();
                    }
                }
                return hits.get(0).key();
            }
        }
        // 简单类名 / 简单方法名
        List<com.codegraph.model.Symbol> byName = store.findSymbols(
                "name = ? AND kind IN ('CLASS','INTERFACE','ENUM','RECORD')", List.of(label), "ORDER BY symbol_key LIMIT 2");
        if (byName.size() == 1) {
            return byName.get(0).key();
        }
        return label;
    }

    /** 从文件名推导测试标签：去掉 .xml 与 TEST- 前缀；jacoco/report/aggregate 等返回 null（聚合）。 */
    static String deriveLabel(Path xml) {
        String name = xml.getFileName().toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".xml")) {
            name = name.substring(0, name.length() - 4);
        }
        if (name.startsWith("TEST-")) {
            name = name.substring(5);
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.equals("jacoco") || lower.equals("report") || lower.equals("report-aggregate")
                || lower.equals("aggregate") || lower.equals("jacoco-report")) {
            return null;
        }
        return name;
    }

    private static List<Path> listXml(Path dir) {
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            throw new IllegalArgumentException("读取覆盖率目录失败: " + dir + " (" + e.getMessage() + ")");
        }
    }

    private static List<String> splitSpec(String spec) {
        List<String> out = new ArrayList<>();
        String sep = java.util.regex.Pattern.quote(java.io.File.pathSeparator);
        for (String part : spec.split(sep + "|;|,")) {
            String p = part.trim();
            if (!p.isEmpty()) {
                out.add(p);
            }
        }
        return out;
    }

    private static boolean looksLikePath(String s) {
        return s.contains("/") || s.contains("\\") || s.contains(":");
    }

    private static Path resolvePath(String raw, String repoRoot) {
        Path p = Paths.get(raw);
        if (p.isAbsolute()) {
            return p.normalize();
        }
        if (repoRoot != null && !repoRoot.isBlank()) {
            Path rel = Paths.get(repoRoot).resolve(raw).normalize();
            if (Files.exists(rel)) {
                return rel;
            }
        }
        return p.toAbsolutePath().normalize();
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
