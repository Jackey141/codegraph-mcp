package com.codegraph.indexer;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.DataKey;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * P1-3 Lombok 轻量支持：在 AST 上合成 Lombok 常见注解生成的成员（getter/setter/构造器/builder/log 字段），
 * 让符号表与调用解析能看到它们（合成成员带 {@link Symbol#ORIGIN_LOMBOK} 来源标记）。
 *
 * <p>支持：{@code @Data @Value @Getter @Setter @NoArgsConstructor @AllArgsConstructor @RequiredArgsConstructor
 * @Builder @Slf4j @Log @Log4j2 @CommonsLog}（类级与字段级 Getter/Setter）。只在文件 import 了 {@code lombok.*}
 * 或注解全名包含 {@code lombok.} 时生效，避免误伤同名的非 Lombok 注解。
 *
 * <p>合成节点用 {@link #SYNTHETIC} 数据键标记，分析器据此推断符号 origin；{@link #apply} 幂等（已存在的成员不重复添加）。
 */
public final class LombokSupport {

    /** 合成节点标记（DataKey 挂在 AST 节点上，不进入源码文本）。 */
    public static final DataKey<Boolean> SYNTHETIC = new DataKey<>() {
    };

    /**
     * v0.8.52：JDT 源文本桩注入采集器（仅 {@link #injectSyntheticStubs(String)} 调用期间非空）。
     * 键为类声明（与 JDT 解析的源文本中同一 AST 节点），值为该类上生成的成员源码片段。
     */
    private static final ThreadLocal<Map<ClassOrInterfaceDeclaration, List<String>>> STUB_COLLECTOR =
            new ThreadLocal<>();

    private static final Set<String> LOG_ANNOTATIONS = Set.of("Slf4j", "Log", "Log4j2", "CommonsLog");

    private static final JavaParser SNIPPET_PARSER = new JavaParser(
            new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21));

    private LombokSupport() {
    }

    /**
     * 仓库内是否有文件使用了 Lombok（含 {@code lombok.} 引用即可）。
     * JDT 模式用它决定是否保留 Solver 的逐调用点兜底：JDT 不做注解处理、看不到 Lombok 合成成员
     * （如 builder 链式调用），有 Lombok 时必须让 Solver 兜底才能保住精度。
     */
    public static boolean usesLombok(java.nio.file.Path repoRoot, List<java.nio.file.Path> files) {
        if (files == null) {
            return false;
        }
        java.util.regex.Pattern importLombok = java.util.regex.Pattern.compile(
                "(?m)^\\s*import\\s+(?:static\\s+)?lombok\\.");
        for (java.nio.file.Path f : files) {
            try {
                String text = com.codegraph.util.Text.read(f);
                if (importLombok.matcher(text).find() || text.contains("@lombok.")) {
                    return true;
                }
            } catch (java.io.IOException | RuntimeException ignored) {
                // 读取失败的文件不影响判断
            }
        }
        return false;
    }

    /**
     * v0.8.52：把 Lombok 合成成员以「同一行内源码桩」形式注入 JDT 解析用的源文本，使 JDT 也能解析到
     * getter/setter/构造器/builder 等合成成员（JDT 不执行注解处理）。注入不新增换行，原始行号保持不变；
     * 仅在文本含 lombok 且确有合成成员时改写，否则原样返回。
     */
    public static String injectSyntheticStubs(String source) {
        if (source == null || source.isEmpty() || !source.contains("lombok")) {
            return source;
        }
        com.github.javaparser.ast.CompilationUnit cu;
        try {
            ParseResult<com.github.javaparser.ast.CompilationUnit> pr = new JavaParser(
                    new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21)).parse(source);
            if (pr.getResult().isEmpty()) {
                return source;
            }
            cu = pr.getResult().get();
        } catch (RuntimeException e) {
            return source;
        }
        if (!lombokInvolved(cu)) {
            return source;
        }
        // apply 之前记录各类的结束位置（closing brace），并建立行首偏移表
        int[] lineStarts = new int[Math.max(2, source.length() + 1)];
        int lineCount = 1;
        lineStarts[0] = 0;
        for (int i = 0; i < source.length(); i++) {
            if (source.charAt(i) == '\n') {
                if (lineCount < lineStarts.length) {
                    lineStarts[lineCount++] = i + 1;
                }
            }
        }
        final int totalLines = lineCount;
        Map<ClassOrInterfaceDeclaration, Integer> braceOffsets = new java.util.IdentityHashMap<>();
        for (com.github.javaparser.ast.body.TypeDeclaration<?> td : cu.findAll(com.github.javaparser.ast.body.TypeDeclaration.class)) {
            if (!(td instanceof ClassOrInterfaceDeclaration cid) || cid.isInterface()) {
                continue;
            }
            td.getEnd().ifPresent(pos -> {
                if (pos.line >= 1 && pos.line <= totalLines) {
                    int off = lineStarts[pos.line - 1] + Math.max(0, pos.column - 1);
                    if (off >= source.length()) {
                        off = source.length() - 1;
                    }
                    while (off > 0 && source.charAt(off) != '}') {
                        off--;
                    }
                    if (off >= 0 && source.charAt(off) == '}') {
                        braceOffsets.put(cid, off);
                    }
                }
            });
        }
        Map<ClassOrInterfaceDeclaration, List<String>> collected = new java.util.IdentityHashMap<>();
        STUB_COLLECTOR.set(collected);
        boolean changed;
        try {
            changed = apply(cu);
        } finally {
            STUB_COLLECTOR.remove();
        }
        if (!changed || collected.isEmpty()) {
            return source;
        }
        List<int[]> offs = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        for (Map.Entry<ClassOrInterfaceDeclaration, List<String>> e : collected.entrySet()) {
            Integer off = braceOffsets.get(e.getKey());
            if (off == null || off < 0 || off > source.length()) {
                continue;
            }
            String stubs = String.join(" ", e.getValue()).replaceAll("\\s+", " ").trim();
            if (!stubs.isEmpty()) {
                offs.add(new int[]{off, texts.size()});
                texts.add(stubs);
            }
        }
        if (offs.isEmpty()) {
            return source;
        }
        offs.sort((a, b) -> Integer.compare(b[0], a[0]));
        StringBuilder sb = new StringBuilder(source);
        for (int[] pair : offs) {
            sb.insert(pair[0], " " + texts.get(pair[1]) + " ");
        }
        return sb.toString();
    }

    /** 对整棵语法树应用 Lombok 合成；返回是否有改动。 */
    public static boolean apply(CompilationUnit cu) {
        if (cu == null || !lombokInvolved(cu)) {
            return false;
        }
        boolean changed = false;
        for (TypeDeclaration<?> td : cu.findAll(TypeDeclaration.class)) {
            if (!(td instanceof ClassOrInterfaceDeclaration cid) || cid.isInterface()) {
                continue;
            }
            changed |= processClass(cid);
        }
        return changed;
    }

    private static boolean lombokInvolved(CompilationUnit cu) {
        for (var imp : cu.getImports()) {
            String n = imp.getNameAsString();
            if (n.equals("lombok") || n.startsWith("lombok.")) {
                return true;
            }
        }
        for (AnnotationExpr a : cu.findAll(AnnotationExpr.class)) {
            if (a.getNameAsString().startsWith("lombok.")) {
                return true;
            }
        }
        return false;
    }

    private static boolean processClass(ClassOrInterfaceDeclaration cid) {
        boolean changed = false;
        Set<String> cls = annNames(cid.getAnnotations());
        String name = cid.getNameAsString();
        List<FieldDeclaration> fields = cid.getFields();
        List<FieldDeclaration> instanceFields = new ArrayList<>();
        for (FieldDeclaration f : fields) {
            if (f.isStatic()) {
                continue;
            }
            instanceFields.add(f);
        }
        boolean data = cls.contains("Data");
        boolean value = cls.contains("Value");
        boolean classGetter = data || value || cls.contains("Getter");
        boolean classSetter = data || cls.contains("Setter");

        // 字段级 / 类级 getter、setter
        for (FieldDeclaration f : instanceFields) {
            Set<String> fa = annNames(f.getAnnotations());
            // Lombok：@Data / @Value 为字段生成 getter（@Getter(AccessLevel.NONE) 除外）
            boolean getter = classGetter || fa.contains("Getter");
            if (fa.contains("Getter") && accessNone(f.getAnnotations())) {
                getter = false;
            }
            boolean setter = classSetter || fa.contains("Setter");
            if (fa.contains("Setter") && accessNone(f.getAnnotations())) {
                setter = false;
            }
            for (VariableDeclarator v : f.getVariables()) {
                String type = v.getType().asString();
                String fname = v.getNameAsString();
                boolean isFinal = f.isFinal();
                if (getter) {
                    changed |= addMethod(cid, getterName(fname, type), type + " " + getterName(fname, type) + "()",
                            "public", "return this." + fname + ";");
                }
                if (setter && !isFinal) {
                    String setterName = setterName(fname, type);
                    changed |= addMethod(cid, setterName, "void " + setterName + "(" + type + " " + fname + ")",
                            "public", "this." + fname + " = " + fname + ";");
                }
            }
        }

        // 构造器
        boolean allArgs = cls.contains("AllArgsConstructor");
        boolean noArgs = cls.contains("NoArgsConstructor");
        boolean required = cls.contains("RequiredArgsConstructor") || data || value;
        boolean hasExplicitCtor = !cid.getConstructors().isEmpty();
        boolean builder = cls.contains("Builder") || cls.contains("SuperBuilder");

        if (allArgs || builder) {
            List<String> params = new ArrayList<>();
            List<String> body = new ArrayList<>();
            for (FieldDeclaration f : instanceFields) {
                for (VariableDeclarator v : f.getVariables()) {
                    if (f.isFinal() && v.getInitializer().isPresent()) {
                        continue; // Lombok 同样忽略带初始值的 final 字段
                    }
                    params.add(v.getType().asString() + " " + v.getNameAsString());
                    body.add("this." + v.getNameAsString() + " = " + v.getNameAsString() + ";");
                }
            }
            if (!params.isEmpty() || allArgs) {
                // @AllArgsConstructor 是显式注解：即使类里已有其它构造（如单参构造）也应生成全参构造，
                // 冲突由 addConstructor 的 hasAnyCtor 防重；仅 @Builder 时已有同参数个数构造就不再补全参构造。
                boolean skip = !allArgs && hasAnyCtor(cid, params.size());
                changed |= addConstructor(cid, name, params, body, skip);
            }
        }
        if (noArgs && !hasAnyCtor(cid, 0)) {
            changed |= addConstructor(cid, name, List.of(), List.of(), false);
        }
        if (required && !hasExplicitCtor) {
            List<String> params = new ArrayList<>();
            List<String> body = new ArrayList<>();
            for (FieldDeclaration f : instanceFields) {
                for (VariableDeclarator v : f.getVariables()) {
                    boolean needed = (f.isFinal() && v.getInitializer().isEmpty())
                            || annNames(f.getAnnotations()).contains("NonNull");
                    if (needed) {
                        params.add(v.getType().asString() + " " + v.getNameAsString());
                        body.add("this." + v.getNameAsString() + " = " + v.getNameAsString() + ";");
                    }
                }
            }
            if (!params.isEmpty()) {
                changed |= addConstructor(cid, name, params, body, false);
            }
        }

        // @Builder：静态 builder() + 嵌套 XBuilder
        if (builder && !hasMethod(cid, "builder", 0)) {
            changed |= addBuilder(cid, instanceFields);
        }

        // 日志字段
        for (AnnotationExpr a : cid.getAnnotations()) {
            String an = simpleName(a);
            if (LOG_ANNOTATIONS.contains(an)) {
                String type = switch (an) {
                    case "Log" -> "java.util.logging.Logger";
                    case "Log4j2" -> "org.apache.logging.log4j.Logger";
                    case "CommonsLog" -> "org.apache.commons.logging.Log";
                    default -> "org.slf4j.Logger";
                };
                if (cid.getFields().stream().noneMatch(f -> f.getVariables().stream().anyMatch(v -> v.getNameAsString().equals("log")))) {
                    changed |= addMember(cid, "private static final " + type + " log = null;");
                }
            }
        }
        return changed;
    }

    private static boolean addBuilder(ClassOrInterfaceDeclaration cid, List<FieldDeclaration> fields) {
        String name = cid.getNameAsString();
        String typeParams = cid.getTypeParameters().isEmpty() ? ""
                : "<" + cid.getTypeParameters().stream().map(tp -> tp.getNameAsString()).collect(Collectors.joining(", ")) + ">";
        String builderName = name + "Builder";
        StringBuilder sb = new StringBuilder();
        sb.append("public static ").append(typeParams.isEmpty() ? "" : typeParams + " ").append(builderName).append(typeParams)
                .append(" builder() { return new ").append(builderName).append(typeParams.isEmpty() ? "" : "<>" + typeParams.substring(1))
                .append("(); }");
        // 上面的泛型写法容易出错：无泛型时最简单；泛型时生成 new XBuilder<>()
        if (!typeParams.isEmpty()) {
            sb = new StringBuilder();
            sb.append("public static ").append(typeParams).append(" ").append(builderName).append(typeParams)
                    .append(" builder() { return new ").append(builderName).append("<>(); }");
        }
        boolean changed = addMember(cid, sb.toString());
        StringBuilder b = new StringBuilder();
        b.append("public static class ").append(builderName).append(typeParams).append(" {\n");
        List<String> names = new ArrayList<>();
        for (FieldDeclaration f : fields) {
            for (VariableDeclarator v : f.getVariables()) {
                if (f.isFinal() && v.getInitializer().isPresent()) {
                    continue;
                }
                String t = v.getType().asString();
                String fn = v.getNameAsString();
                names.add(fn);
                b.append("  private ").append(t).append(" ").append(fn).append(";\n");
                b.append("  public ").append(builderName).append(typeParams).append(" ").append(fn)
                        .append("(").append(t).append(" ").append(fn).append(") { this.").append(fn).append(" = ").append(fn)
                        .append("; return this; }\n");
            }
        }
        String retType = name + typeParams;
        b.append("  public ").append(retType).append(" build() { return new ").append(name).append("(")
                .append(String.join(", ", names)).append("); }\n}");
        changed |= addMember(cid, b.toString());
        return changed;
    }

    // ------------------------------------------------------------------ AST 工具

    private static boolean addMethod(ClassOrInterfaceDeclaration cid, String mname, String decl, String mods, String body) {
        if (hasMethod(cid, mname, decl.contains("(") ? countParams(decl) : 0)) {
            return false;
        }
        return addMember(cid, mods + " " + decl + " { " + body + " }");
    }

    private static int countParams(String decl) {
        int l = decl.indexOf('(');
        int r = decl.indexOf(')');
        if (l < 0 || r < 0 || r <= l + 1) {
            return 0;
        }
        int depth = 0;
        int n = 1;
        for (int i = l + 1; i < r; i++) {
            char c = decl.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (c == ',' && depth == 0) {
                n++;
            }
        }
        return n;
    }

    private static boolean addConstructor(ClassOrInterfaceDeclaration cid, String name, List<String> params,
                                          List<String> body, boolean skip) {
        if (skip || hasAnyCtor(cid, params.size())) {
            return false;
        }
        StringBuilder sb = new StringBuilder("public ").append(name).append('(').append(String.join(", ", params)).append(") {");
        for (String b : body) {
            sb.append(' ').append(b);
        }
        sb.append(" }");
        return addMember(cid, sb.toString());
    }

    private static boolean hasAnyCtor(ClassOrInterfaceDeclaration cid, int arity) {
        for (ConstructorDeclaration c : cid.getConstructors()) {
            if (c.getParameters().size() == arity && !isSynthetic(c)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasMethod(ClassOrInterfaceDeclaration cid, String name, int arity) {
        for (MethodDeclaration m : cid.getMethods()) {
            if (m.getNameAsString().equals(name) && m.getParameters().size() == arity && isSynthetic(m)) {
                return true;
            }
        }
        // 源码里已有的同名方法（同参数个数）同样视为已存在，不重复合成
        for (MethodDeclaration m : cid.getMethods()) {
            if (m.getNameAsString().equals(name) && m.getParameters().size() == arity) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSynthetic(Node n) {
        return n.containsData(SYNTHETIC) && Boolean.TRUE.equals(n.getData(SYNTHETIC));
    }

    /** 解析一段成员声明并加入类型；解析失败时静默跳过（不破坏索引）。 */
    private static boolean addMember(ClassOrInterfaceDeclaration cid, String snippet) {
        try {
            ParseResult<BodyDeclaration<?>> pr = SNIPPET_PARSER.parseBodyDeclaration(snippet);
            if (pr.getResult().isEmpty()) {
                return false;
            }
            BodyDeclaration<?> bd = pr.getResult().get();
            bd.walk(n -> n.setData(SYNTHETIC, true));
            cid.addMember(bd);
            Map<ClassOrInterfaceDeclaration, List<String>> collector = STUB_COLLECTOR.get();
            if (collector != null) {
                collector.computeIfAbsent(cid, k -> new ArrayList<>()).add(snippet);
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Set<String> annNames(List<AnnotationExpr> anns) {
        return anns.stream().map(LombokSupport::simpleName).collect(Collectors.toSet());
    }

    private static boolean accessNone(List<AnnotationExpr> anns) {
        for (AnnotationExpr a : anns) {
            String t = a.toString().replaceAll("\\s+", "");
            if (t.contains("AccessLevel.NONE")) {
                return true;
            }
        }
        return false;
    }

    private static String simpleName(AnnotationExpr a) {
        String n = a.getNameAsString();
        int dot = n.lastIndexOf('.');
        return dot >= 0 ? n.substring(dot + 1) : n;
    }

    private static String getterName(String field, String type) {
        boolean isBool = "boolean".equals(type) || "Boolean".equals(type);
        if (isBool && field.matches("is[A-Z].*")) {
            return field;
        }
        return "get" + capitalize(field);
    }

    private static String setterName(String field, String type) {
        if ("boolean".equals(type) && field.matches("is[A-Z].*")) {
            return "set" + field.substring(2);
        }
        return "set" + capitalize(field);
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** 字段名 → 类型文本（供无 AST 上下文处使用）。 */
    public static Map<String, String> fieldTypes(TypeDeclaration<?> td) {
        Map<String, String> out = new LinkedHashMap<>();
        for (FieldDeclaration f : td.getFields()) {
            for (VariableDeclarator v : f.getVariables()) {
                out.put(v.getNameAsString(), v.getType().asString());
            }
        }
        return out;
    }
}
