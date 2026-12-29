package com.codegraph.coverage;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JaCoCo XML 报告解析器（P2）。
 *
 * <p>只读取方法级覆盖（{@code report/package/class/method} 及其 {@code counter}）与类级合计；
 * 不解析源码行明细（{@code sourcefile/line}）——方法级已足够做测试选择。DTD 与外部实体一律禁用，
 * 离线安全（JaCoCo XML 自带 {@code <!DOCTYPE report ...>} 声明，必须阻止解析器去取 report.dtd）。
 */
public final class JaCoCoXml {

    private JaCoCoXml() {
    }

    /** 方法级覆盖（className 已归一为点号形式；嵌套类 {@code $} 归一为 {@code .}）。 */
    public record MethodCoverage(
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
            boolean methodCovered
    ) {
        public boolean covered() {
            return methodCovered || lineCovered > 0 || instrCovered > 0;
        }
    }

    /** 解析结果。 */
    public record Report(
            String name,
            List<String> sessions,
            int classes,
            int methods,
            int coveredMethods,
            int lineCovered,
            int lineMissed,
            int instrCovered,
            int instrMissed,
            int branchCovered,
            int branchMissed,
            List<MethodCoverage> methodCoverages
    ) {
    }

    /** 解析 XML 文件；文件不存在或格式非法抛 {@link IllegalArgumentException}（带可读原因）。 */
    public static Report parse(Path xml) {
        try {
            byte[] raw = Files.readAllBytes(xml);
            String text = new String(raw, java.nio.charset.StandardCharsets.UTF_8);
            if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
                text = text.substring(1);
            }
            return parseString(text);
        } catch (IOException e) {
            throw new IllegalArgumentException("读取 JaCoCo XML 失败: " + xml + " (" + e.getMessage() + ")");
        }
    }

    /** 解析 XML 文本（测试用）。 */
    public static Report parseString(String xml) {
        Document doc;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setValidating(false);
            f.setNamespaceAware(false);
            f.setExpandEntityReferences(false);
            setFeatureQuietly(f, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            setFeatureQuietly(f, "http://xml.org/sax/features/external-general-entities", false);
            setFeatureQuietly(f, "http://xml.org/sax/features/external-parameter-entities", false);
            setFeatureQuietly(f, "http://apache.org/xml/features/disallow-doctype-decl", false);
            DocumentBuilder b = f.newDocumentBuilder();
            // JaCoCo XML 带 <!DOCTYPE report PUBLIC ...>：禁止联网/读盘取 DTD，直接返回空实体
            b.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
            b.setErrorHandler(new ErrorHandler() {
                @Override
                public void warning(SAXParseException e) {
                    // 忽略告警
                }

                @Override
                public void error(SAXParseException e) throws SAXParseException {
                    throw e;
                }

                @Override
                public void fatalError(SAXParseException e) throws SAXParseException {
                    throw e;
                }
            });
            doc = b.parse(new InputSource(new StringReader(xml)));
        } catch (Exception e) {
            throw new IllegalArgumentException("解析 JaCoCo XML 失败: " + e.getMessage());
        }
        Element root = doc.getDocumentElement();
        if (root == null || !"report".equals(root.getTagName())) {
            throw new IllegalArgumentException("不是 JaCoCo XML 报告（根元素应为 <report>，实际为 <"
                    + (root == null ? "null" : root.getTagName()) + ">）");
        }
        String reportName = root.getAttribute("name");
        List<String> sessions = new ArrayList<>();
        // v0.8.10：<sessioninfo id=...> 此前被忽略导致 Report.sessions 永远为空
        for (Element si : children(root, "sessioninfo")) {
            String id = si.getAttribute("id");
            if (id != null && !id.isBlank()) {
                sessions.add(id.trim());
            }
        }
        List<MethodCoverage> methods = new ArrayList<>();
        int classes = 0;
        int lineCovered = 0;
        int lineMissed = 0;
        int instrCovered = 0;
        int instrMissed = 0;
        int branchCovered = 0;
        int branchMissed = 0;
        int coveredMethods = 0;

        for (Element pkg : children(root, "package")) {
            for (Element cls : children(pkg, "class")) {
                classes++;
                String className = normalizeClassName(cls.getAttribute("name"));
                Map<String, int[]> classCounters = counters(cls);
                lineCovered += counter(classCounters, "LINE", 0);
                lineMissed += counter(classCounters, "LINE", 1);
                instrCovered += counter(classCounters, "INSTRUCTION", 0);
                instrMissed += counter(classCounters, "INSTRUCTION", 1);
                branchCovered += counter(classCounters, "BRANCH", 0);
                branchMissed += counter(classCounters, "BRANCH", 1);
                for (Element m : children(cls, "method")) {
                    String name = m.getAttribute("name");
                    String desc = m.getAttribute("desc");
                    int line = parseInt(m.getAttribute("line"), -1);
                    Map<String, int[]> mc = counters(m);
                    int lc = counter(mc, "LINE", 0);
                    int lm = counter(mc, "LINE", 1);
                    int ic = counter(mc, "INSTRUCTION", 0);
                    int im = counter(mc, "INSTRUCTION", 1);
                    int bc = counter(mc, "BRANCH", 0);
                    int bm = counter(mc, "BRANCH", 1);
                    boolean covered;
                    if (mc.containsKey("METHOD")) {
                        covered = counter(mc, "METHOD", 0) > 0;
                    } else {
                        covered = ic > 0 || lc > 0;
                    }
                    if (covered) {
                        coveredMethods++;
                    }
                    methods.add(new MethodCoverage(className, name, desc, line, lc, lm, ic, im, bc, bm, covered));
                }
            }
        }
        return new Report(reportName, sessions, classes, methods.size(), coveredMethods,
                lineCovered, lineMissed, instrCovered, instrMissed, branchCovered, branchMissed, methods);
    }

    /** {@code com/acme/shop/Outer$Inner} → {@code com.acme.shop.Outer.Inner}（与图谱的嵌套类型 key 一致）。 */
    static String normalizeClassName(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replace('/', '.').replace('$', '.');
    }

    private static void setFeatureQuietly(DocumentBuilderFactory f, String feature, boolean value) {
        try {
            f.setFeature(feature, value);
        } catch (Exception ignored) {
            // 不同 JDK 的 XML 解析器支持的特性不同，忽略不支持的
        }
    }

    private static List<Element> children(Element parent, String tag) {
        List<Element> out = new ArrayList<>();
        NodeList nl = parent.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            Node n = nl.item(i);
            if (n instanceof Element e && tag.equals(e.getTagName())) {
                out.add(e);
            }
        }
        return out;
    }

    /** 读取元素下直接子元素 {@code <counter type=... missed=... covered=...>}：type → {covered, missed}。 */
    private static Map<String, int[]> counters(Element el) {
        Map<String, int[]> out = new LinkedHashMap<>();
        for (Element c : children(el, "counter")) {
            String type = c.getAttribute("type");
            int covered = parseInt(c.getAttribute("covered"), 0);
            int missed = parseInt(c.getAttribute("missed"), 0);
            out.put(type, new int[]{covered, missed});
        }
        return out;
    }

    private static int counter(Map<String, int[]> counters, String type, int idx) {
        int[] v = counters.get(type);
        return v == null ? 0 : v[idx];
    }

    private static int parseInt(String s, int def) {
        if (s == null || s.isBlank()) {
            return def;
        }
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** 用于报告摘要：XML 里的 method 覆盖列表按类分组（保持出现顺序）。 */
    public static Map<String, List<MethodCoverage>> byClass(Report r) {
        Map<String, List<MethodCoverage>> out = new LinkedHashMap<>();
        for (MethodCoverage m : r.methodCoverages()) {
            out.computeIfAbsent(m.className(), k -> new ArrayList<>()).add(m);
        }
        return out;
    }
}
