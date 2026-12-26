package com.codegraph.coverage;

import com.codegraph.graph.GraphStore;
import com.codegraph.model.CoverageRecord;
import com.codegraph.model.Symbol;
import com.codegraph.model.SymbolKind;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把 JaCoCo 方法覆盖映射到图谱符号（P2）。
 *
 * <p>匹配口径（按优先级，全部要求类名一致 + 名字一致，构造器名统一为 {@code <init>}）：
 * <ol>
 *   <li>{@code line}：XML 方法起始行 == 符号 start_line（最可靠）；</li>
 *   <li>{@code name+arity}：JVM 描述符参数个数 == 符号 key 的参数个数；</li>
 *   <li>{@code name}：类内唯一同名方法；</li>
 *   <li>{@code type-fallback}：{@code <init>} 在图谱中无构造器符号（隐式默认构造器）时落到类型符号。</li>
 * </ol>
 * 映射不到的记录不落库，只在导入摘要里计入 unmatched（诚实披露，不硬凑）。
 */
public final class CoverageMapper {

    private CoverageMapper() {
    }

    /** 映射结果：已归位记录 + 未匹配的 XML 方法。 */
    public record Mapped(List<CoverageRecord> records, List<JaCoCoXml.MethodCoverage> unmatched) {
    }

    public static Mapped map(GraphStore store, List<JaCoCoXml.MethodCoverage> methods, String testLabel) {
        String label = testLabel == null ? "" : testLabel;
        Map<String, List<Symbol>> classCache = new HashMap<>();
        Map<String, Symbol> typeCache = new HashMap<>();
        List<CoverageRecord> records = new ArrayList<>();
        List<JaCoCoXml.MethodCoverage> unmatched = new ArrayList<>();
        for (JaCoCoXml.MethodCoverage m : methods) {
            String classKey = m.className();
            if (classKey == null || classKey.isBlank() || "<clinit>".equals(m.methodName())) {
                unmatched.add(m);
                continue;
            }
            List<Symbol> callables = classCache.computeIfAbsent(classKey, k -> callablesOf(store, k));
            Symbol hit = null;
            String matchedBy = null;
            if (!callables.isEmpty()) {
                String wantName = "<init>".equals(m.methodName()) ? "<init>" : m.methodName();
                List<Symbol> sameName = new ArrayList<>();
                for (Symbol s : callables) {
                    if (wantName.equals(s.name())) {
                        sameName.add(s);
                    }
                }
                if (!sameName.isEmpty()) {
                    // 1) 行号精确
                    if (m.line() > 0) {
                        for (Symbol s : sameName) {
                            if (s.startLine() == m.line()) {
                                hit = s;
                                matchedBy = "line";
                                break;
                            }
                        }
                    }
                    // 2) 名字 + 参数个数
                    if (hit == null) {
                        int arity = paramCount(m.descriptor());
                        List<Symbol> arityHits = new ArrayList<>();
                        for (Symbol s : sameName) {
                            if (keyParamCount(s.key()) == arity) {
                                arityHits.add(s);
                            }
                        }
                        if (arityHits.size() == 1) {
                            hit = arityHits.get(0);
                            matchedBy = "name+arity";
                        } else if (arityHits.size() > 1) {
                            arityHits.sort((a, b) -> Integer.compare(a.startLine(), b.startLine()));
                            hit = arityHits.get(0);
                            matchedBy = "name+arity";
                        }
                    }
                    // 3) 同名唯一
                    if (hit == null && sameName.size() == 1) {
                        hit = sameName.get(0);
                        matchedBy = "name";
                    }
                }
                // 4) 隐式默认构造器 → 落到类型符号（仅当图谱里确实没有构造器符号，避免误映射）
                boolean hasCtorSymbol = callables.stream().anyMatch(s -> s.kind() == SymbolKind.CONSTRUCTOR);
                if (hit == null && !hasCtorSymbol && "<init>".equals(m.methodName()) && m.line() > 0) {
                    Symbol type = typeCache.computeIfAbsent(classKey, k -> store.findSymbols(
                            "symbol_key = ? AND kind IN ('CLASS','ENUM','RECORD')", List.of(k), "LIMIT 1")
                            .stream().findFirst().orElse(null));
                    if (type != null && type.startLine() == m.line()) {
                        hit = type;
                        matchedBy = "type-fallback";
                    }
                }
            }
            if (hit == null) {
                unmatched.add(m);
                continue;
            }
            records.add(new CoverageRecord(
                    hit.key(), m.className(), m.methodName(), m.descriptor(), m.line(),
                    m.lineCovered(), m.lineMissed(), m.instrCovered(), m.instrMissed(),
                    m.branchCovered(), m.branchMissed(), m.methodCovered(), label, matchedBy));
        }
        return new Mapped(records, unmatched);
    }

    private static List<Symbol> callablesOf(GraphStore store, String classKey) {
        List<Symbol> out = new ArrayList<>();
        for (Symbol s : store.findSymbols("parent_key = ?", List.of(classKey), null)) {
            if (s.kind() == SymbolKind.METHOD || s.kind() == SymbolKind.CONSTRUCTOR) {
                out.add(s);
            }
        }
        return out;
    }

    /** JVM 描述符参数个数：{@code (Ljava/lang/String;D)...} → 2。 */
    static int paramCount(String desc) {
        if (desc == null) {
            return 0;
        }
        int open = desc.indexOf('(');
        int close = desc.indexOf(')');
        if (open < 0 || close < 0 || close <= open) {
            return 0;
        }
        int count = 0;
        int i = open + 1;
        while (i < close) {
            char c = desc.charAt(i);
            if (c == '[') {
                i++;
                continue;
            }
            if (c == 'L') {
                int semi = desc.indexOf(';', i);
                i = semi < 0 ? close : semi + 1;
                count++;
            } else {
                i++;
                count++;
            }
        }
        return count;
    }

    /** 图谱 key 的参数个数：{@code pkg.Cls#m(String,int[])} → 2。 */
    static int keyParamCount(String key) {
        if (key == null) {
            return 0;
        }
        int hash = key.indexOf('#');
        int open = key.indexOf('(', hash + 1);
        int close = key.lastIndexOf(')');
        if (open < 0 || close < 0 || close <= open + 1) {
            return 0;
        }
        String inner = key.substring(open + 1, close);
        if (inner.isEmpty()) {
            return 0;
        }
        int count = 1;
        for (int i = 0; i < inner.length(); i++) {
            if (inner.charAt(i) == ',') {
                count++;
            }
        }
        return count;
    }

    /** 统计映射结果：matched / unmatched 计数摘要（用于导入输出）。 */
    public static Map<String, Object> summary(Map<String, Integer> byMatchedBy, int unmatchedCount) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("matched", byMatchedBy.values().stream().mapToInt(Integer::intValue).sum());
        out.put("unmatched", unmatchedCount);
        out.put("matchedBy", byMatchedBy);
        return out;
    }
}
