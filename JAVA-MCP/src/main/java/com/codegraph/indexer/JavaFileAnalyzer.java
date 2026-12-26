package com.codegraph.indexer;

import com.codegraph.indexer.ParsedFile.RawCall;
import com.codegraph.indexer.ParsedFile.SolverCall;
import com.codegraph.indexer.ParsedFile.TypeRef;
import com.codegraph.indexer.SolverContext.OverrideRef;
import com.codegraph.model.AnnotationRecord;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.Symbol;
import com.codegraph.model.SymbolKind;
import com.codegraph.util.Text;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ParserConfiguration.LanguageLevel;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.CompactConstructorDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.CharLiteralExpr;
import com.github.javaparser.ast.expr.DoubleLiteralExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LongLiteralExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.NullLiteralExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.github.javaparser.ast.expr.TypePatternExpr;
import com.github.javaparser.ast.expr.SuperExpr;
import com.github.javaparser.ast.expr.TextBlockLiteralExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.expr.TypeExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithAnnotations;
import com.github.javaparser.ast.nodeTypes.NodeWithJavadoc;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.ast.stmt.WhileStmt;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.ast.type.UnknownType;
import com.github.javaparser.javadoc.Javadoc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 单文件 Java 源码分析：抽取类型/字段/构造器/方法符号、调用点、继承与类型依赖。
 *
 * <p>不做全量类型求解（不依赖 classpath）；接收者类型、实参类型用 AST 局部信息做启发式推断，
 * 跨文件消歧由 {@link CallResolver} + {@link SymbolIndex} 完成。这样零配置即可索引任意仓库。
 *
 * <p>P1 起可注入 {@link SolverContext}（Symbol Solver）：每个调用点额外记录声明级解析结果
 * （{@link SolverCall}），类型引用解析到全限定名；是否采用由 {@link CallResolver} 按证据层级决定。
 */
public final class JavaFileAnalyzer {

    private static final Pattern TEST_FILE_NAME = Pattern.compile("(Test|Tests|TestCase|IT|Spec)\\.java$");

    private final JavaParser parser;
    private final SolverContext solver;
    /**
     * 是否在解析阶段对每个调用点跑 Symbol Solver 绑定解析。
     * JDT 模式关闭：调用关系由 JDT 绑定事实给出，Solver 仅保留类型引用/覆写解析（省去重复且最耗时的一遍调用解析）。
     */
    private final boolean resolveCallsWithSolver;

    public JavaFileAnalyzer() {
        this(null);
    }

    /** @param solver Symbol Solver 上下文；为 {@code null} 表示 fast 模式（纯 AST 启发式） */
    public JavaFileAnalyzer(SolverContext solver) {
        this(solver, true);
    }

    /**
     * @param solver                  Symbol Solver 上下文（可空）
     * @param resolveCallsWithSolver  false 时跳过逐调用点的 Solver 解析（RawCall.solver 为 null，交精确层/启发式）
     */
    public JavaFileAnalyzer(SolverContext solver, boolean resolveCallsWithSolver) {
        ParserConfiguration cfg = new ParserConfiguration()
                .setLanguageLevel(LanguageLevel.JAVA_21)
                .setAttributeComments(true);
        if (solver != null) {
            cfg.setSymbolResolver(solver.symbolSolver());
        }
        this.parser = new JavaParser(cfg);
        this.solver = solver;
        this.resolveCallsWithSolver = solver != null && resolveCallsWithSolver;
    }

    public ParsedFile analyze(Path repoRoot, Path file) throws IOException, ParseFailureException {
        String rel = repoRoot.relativize(file).toString().replace('\\', '/');
        String source = Text.read(file);
        if (source.startsWith("\uFEFF")) {
            source = source.substring(1);
        }
        ParseResult<CompilationUnit> result = parser.parse(source);
        if (result.getResult().isEmpty() || !result.isSuccessful()) {
            String msg = result.getProblems().stream()
                    .map(p -> p.getVerboseMessage())
                    .limit(3)
                    .collect(Collectors.joining("; "));
            throw new ParseFailureException(rel, msg);
        }
        CompilationUnit cu = result.getResult().get();
        // P1-3：Lombok 注解合成的成员先注入 AST，后续符号抽取与 Solver 解析都基于同一份（含合成成员的）语法树
        LombokSupport.apply(cu);
        String pkg = cu.getPackageDeclaration().map(pd -> pd.getNameAsString()).orElse("");
        List<String> imports = new ArrayList<>();
        for (ImportDeclaration imp : cu.getImports()) {
            if (imp.isStatic()) {
                continue; // 静态导入只影响静态成员可见性，基础版不解析
            }
            imports.add(imp.getNameAsString() + (imp.isAsterisk() ? ".*" : ""));
        }
        boolean testFile = rel.contains("src/test/java/") || TEST_FILE_NAME.matcher(file.getFileName().toString()).matches();
        Ctx ctx = new Ctx(rel, pkg, imports, testFile);
        for (TypeDeclaration<?> td : cu.getTypes()) {
            processType(td, pkg, null, ctx);
        }
        return new ParsedFile(rel, pkg, List.copyOf(imports), testFile, ctx.symbols, ctx.calls, ctx.typeRefs,
                ctx.overrides, ctx.annotations);
    }

    // ------------------------------------------------------------------ 类型

    private void processType(TypeDeclaration<?> td, String pkg, String parentFqn, Ctx ctx) {
        String simple = td.getNameAsString();
        String fqn = parentFqn == null ? (pkg.isEmpty() ? simple : pkg + "." + simple) : parentFqn + "." + simple;
        SymbolKind kind = typeKind(td);
        int start = line(td, true);
        int end = line(td, false);
        String mods = modifiers(td.getModifiers());
        boolean hasTestMethods = td.getMethods().stream().anyMatch(JavaFileAnalyzer::isTestMethod);
        boolean testType = ctx.testFile || hasTestMethods
                || simple.endsWith("Test") || simple.endsWith("Tests") || simple.endsWith("IT") || simple.endsWith("TestCase");
        NodeList<com.github.javaparser.ast.type.TypeParameter> typeParamsNode = typeParametersOf(td);
        String typeParams = typeParamsNode.isEmpty() ? ""
                : "<" + typeParamsNode.stream().map(tp -> tp.getNameAsString()).collect(Collectors.joining(", ")) + ">";
        String typeSig = (mods.isEmpty() ? "" : mods + " ") + kindKeyword(kind) + " " + simple + typeParams;
        String javadoc = javadocOf(td);
        ctx.symbols.add(new Symbol(fqn, kind, simple, fqn, parentFqn, ctx.rel, start, end, typeSig, null, testType, mods, javadoc,
                0, originOf(td)));
        ctx.annotations.addAll(annotationsOf(td, fqn, ctx, start));

        // 继承 / 实现
        if (td instanceof ClassOrInterfaceDeclaration cid) {
            for (ClassOrInterfaceType t : cid.getExtendedTypes()) {
                addTypeRef(ctx, fqn, t, EdgeKind.EXTENDS);
            }
            for (ClassOrInterfaceType t : cid.getImplementedTypes()) {
                addTypeRef(ctx, fqn, t, EdgeKind.IMPLEMENTS);
            }
        } else if (td instanceof RecordDeclaration rd) {
            for (ClassOrInterfaceType t : rd.getImplementedTypes()) {
                addTypeRef(ctx, fqn, t, EdgeKind.IMPLEMENTS);
            }
        } else if (td instanceof EnumDeclaration ed) {
            for (ClassOrInterfaceType t : ed.getImplementedTypes()) {
                addTypeRef(ctx, fqn, t, EdgeKind.IMPLEMENTS);
            }
        }

        // 字段
        Map<String, String> fieldTypes = new HashMap<>();
        for (FieldDeclaration fd : td.getFields()) {
            String fmods = modifiers(fd.getModifiers());
            String jd = javadocOf(fd);
            for (VariableDeclarator v : fd.getVariables()) {
                String vType = v.getType().asString();
                String simpleT = TypeNames.simpleTypeName(v.getType());
                if (simpleT != null && !simpleT.equals("var")) {
                    fieldTypes.put(v.getNameAsString(), simpleT);
                }
                String name = v.getNameAsString();
                String sig = (fmods.isEmpty() ? "" : fmods + " ") + vType + " " + name;
                String fOrigin = originOf(fd);
                int fl = lineOf(v, start, fOrigin != null);
                ctx.symbols.add(new Symbol(fqn + "#" + name, SymbolKind.FIELD, name, fqn + "#" + name, fqn,
                        ctx.rel, fl, lineOf(v, start, fOrigin != null, false), sig, vType, testType, fmods, jd, 0, fOrigin));
                ctx.annotations.addAll(annotationsOf(fd, fqn + "#" + name, ctx, fl));
            }
        }
        // record 组件等价于字段（+ 隐式访问器方法，供调用解析命中）
        if (td instanceof RecordDeclaration rd) {
            for (Parameter p : rd.getParameters()) {
                String pType = p.getType().asString();
                String simpleT = TypeNames.simpleTypeName(p.getType());
                String name = p.getNameAsString();
                if (simpleT != null) {
                    fieldTypes.put(name, simpleT);
                }
                ctx.symbols.add(new Symbol(fqn + "#" + name, SymbolKind.FIELD, name, fqn + "#" + name, fqn,
                        ctx.rel, line(p, true), line(p, false), pType + " " + name, pType, testType, "private final", null));
                boolean explicitAccessor = td.getMethods().stream()
                        .anyMatch(m -> m.getNameAsString().equals(name) && m.getParameters().isEmpty());
                if (!explicitAccessor) {
                    ctx.symbols.add(new Symbol(fqn + "#" + name + "()", SymbolKind.METHOD, name, fqn + "#" + name, fqn,
                            ctx.rel, line(p, true), line(p, false), "public " + pType + " " + name + "()", pType,
                            testType, "public", null, 1, Symbol.ORIGIN_RECORD));
                }
            }
            // 紧凑构造器（显式 canonical）与隐式 canonical 构造器
            List<String> compTypes = paramKeyTypes(rd.getParameters());
            String canonicalKey = fqn + "#<init>(" + String.join(",", compTypes) + ")";
            boolean compactSeen = false;
            for (CompactConstructorDeclaration cc : rd.getCompactConstructors()) {
                compactSeen = true;
                String cmods = modifiers(cc.getModifiers());
                String sig = (cmods.isEmpty() ? "" : cmods + " ") + simple + "(" + paramSig(rd.getParameters()) + ")";
                ctx.symbols.add(new Symbol(canonicalKey, SymbolKind.CONSTRUCTOR, "<init>", fqn + "#<init>", fqn,
                        ctx.rel, line(cc, true), line(cc, false), sig, null, testType, cmods, javadocOf(cc),
                        complexity(cc.getBody()), null));
                Map<String, String> vars = new HashMap<>(fieldTypes);
                analyzeBody(cc.getBody(), canonicalKey, vars, ctx);
            }
            boolean explicitCanonical = compactSeen || rd.getConstructors().stream()
                    .anyMatch(cd -> paramKeyTypes(cd.getParameters()).equals(compTypes));
            if (!explicitCanonical) {
                String sig = "public " + simple + "(" + paramSig(rd.getParameters()) + ")";
                ctx.symbols.add(new Symbol(canonicalKey, SymbolKind.CONSTRUCTOR, "<init>", fqn + "#<init>", fqn,
                        ctx.rel, line(rd, true), line(rd, true), sig, null, testType, "public", null, 1, Symbol.ORIGIN_RECORD));
            }
        }

        // 构造器
        for (ConstructorDeclaration cd : td.getConstructors()) {
            String cmods = modifiers(cd.getModifiers());
            List<String> ptypes = paramKeyTypes(cd.getParameters());
            String key = fqn + "#<init>(" + String.join(",", ptypes) + ")";
            String sig = (cmods.isEmpty() ? "" : cmods + " ") + simple + "(" + paramSig(cd.getParameters()) + ")";
            String cOrigin = originOf(cd);
            int cl = lineOf(cd, start, cOrigin != null);
            ctx.symbols.add(new Symbol(key, SymbolKind.CONSTRUCTOR, "<init>", fqn + "#<init>", fqn, ctx.rel,
                    cl, lineOf(cd, start, cOrigin != null, false), sig, null, testType, cmods, javadocOf(cd),
                    complexity(cd.getBody()), cOrigin));
            ctx.annotations.addAll(annotationsOf(cd, key, ctx, cl));
            Map<String, String> vars = new HashMap<>(fieldTypes);
            addParams(vars, cd.getParameters());
            analyzeBody(cd.getBody(), key, vars, ctx);
        }

        // 方法
        for (MethodDeclaration md : td.getMethods()) {
            String mmods = modifiers(md.getModifiers());
            List<String> ptypes = paramKeyTypes(md.getParameters());
            String mname = md.getNameAsString();
            String key = fqn + "#" + mname + "(" + String.join(",", ptypes) + ")";
            String ret = md.getType().asString();
            StringBuilder sig = new StringBuilder();
            if (!mmods.isEmpty()) {
                sig.append(mmods).append(' ');
            }
            if (!md.getTypeParameters().isEmpty()) {
                sig.append('<').append(md.getTypeParameters().stream().map(tp -> tp.getNameAsString()).collect(Collectors.joining(", "))).append("> ");
            }
            sig.append(ret).append(' ').append(mname).append('(').append(paramSig(md.getParameters())).append(')');
            boolean mtest = testType || isTestMethod(md);
            String mOrigin = originOf(md);
            int ml = lineOf(md, start, mOrigin != null);
            ctx.symbols.add(new Symbol(key, SymbolKind.METHOD, mname, fqn + "#" + mname, fqn, ctx.rel,
                    ml, lineOf(md, start, mOrigin != null, false), sig.toString(), ret, mtest, mmods, javadocOf(md),
                    md.getBody().map(JavaFileAnalyzer::complexity).orElse(0), mOrigin));
            ctx.annotations.addAll(annotationsOf(md, key, ctx, ml));
            if (solver != null && mOrigin == null) {
                // P1-2：声明级覆写关系（接口/父类方法 → 该实现方法），用于生成分发边
                ctx.overrides.addAll(solver.resolveOverrides(md, key, ml));
            }
            md.getBody().ifPresent(body -> {
                Map<String, String> vars = new HashMap<>(fieldTypes);
                addParams(vars, md.getParameters());
                analyzeBody(body, key, vars, ctx);
            });
        }

        // 类级类型依赖（字段/参数/返回值/局部变量/泛型/new 等）
        Set<String> seenRefs = new HashSet<>();
        for (ClassOrInterfaceType t : td.findAll(ClassOrInterfaceType.class)) {
            if (isNestedTypeOf(t, td)) {
                continue;            // 嵌套类自己的引用由嵌套类负责
            }
            if (t.getParentNode().filter(p -> p instanceof ClassOrInterfaceDeclaration).isPresent()) {
                continue;            // extends / implements 已单独建边
            }
            if (solver != null) {
                SolverContext.ResolvedTypeName rn = solver.resolveTypeName(t);
                if (rn.resolved()) {
                    // 解析到仓库外类型（JDK/三方库）也先记下全限定名，由 CallResolver 判定是否在图谱内：
                    // 不在图谱内且是 REFERENCES_TYPE 时静默丢弃，避免简单名撞车造成的假边
                    if (rn.qualifiedName().equals(fqn) || !seenRefs.add(rn.qualifiedName())) {
                        continue;
                    }
                    ctx.typeRefs.add(new TypeRef(fqn, rn.qualifiedName(), EdgeKind.REFERENCES_TYPE, line(t, true), true));
                    continue;
                }
            }
            String n = t.getNameAsString();
            if (n.equals(simple) || !seenRefs.add(n)) {
                continue;
            }
            ctx.typeRefs.add(new TypeRef(fqn, n, EdgeKind.REFERENCES_TYPE, line(t, true)));
        }

        // 嵌套类型
        for (BodyDeclaration<?> member : td.getMembers()) {
            if (member instanceof TypeDeclaration<?> nested) {
                processType(nested, pkg, fqn, ctx);
            }
        }
    }

    private void addTypeRef(Ctx ctx, String ownerFqn, ClassOrInterfaceType t, EdgeKind kind) {
        int line = line(t, true);
        if (solver != null) {
            SolverContext.ResolvedTypeName rn = solver.resolveTypeName(t);
            if (rn.resolved()) {
                ctx.typeRefs.add(new TypeRef(ownerFqn, rn.qualifiedName(), kind, line, true));
                return;
            }
        }
        ctx.typeRefs.add(new TypeRef(ownerFqn, TypeNames.simpleTypeName(t), kind, line));
    }

    // ------------------------------------------------------------------ 方法体

    private void analyzeBody(BlockStmt body, String methodKey, Map<String, String> baseVars, Ctx ctx) {
        Map<String, String> vars = new HashMap<>(baseVars);
        // catch 参数 / 带类型的 lambda 参数
        for (Parameter p : body.findAll(Parameter.class)) {
            if (p.getType() instanceof UnknownType) {
                continue;
            }
            String s = TypeNames.simpleTypeName(p.getType());
            if (s != null && !s.equals("var")) {
                vars.put(p.getNameAsString(), s);
            }
        }
        // 局部变量；var 用初始化表达式推断
        for (VariableDeclarator v : body.findAll(VariableDeclarator.class)) {
            String s = TypeNames.simpleTypeName(v.getType());
            if (s == null || s.equals("var")) {
                s = v.getInitializer().map(init -> inferType(init, vars)).orElse(null);
            }
            if (s != null && !s.equals("var")) {
                vars.put(v.getNameAsString(), s);
            }
        }
        // instanceof 模式变量（TypePatternExpr 覆盖 Java 16+ 的 instanceof Foo f）
        for (TypePatternExpr pe : body.findAll(TypePatternExpr.class)) {
            String s = TypeNames.simpleTypeName(pe.getType());
            if (s != null) {
                vars.put(pe.getNameAsString(), s);
            }
        }

        // 方法调用
        for (MethodCallExpr call : body.findAll(MethodCallExpr.class)) {
            List<String> argTypes = new ArrayList<>();
            for (Expression a : call.getArguments()) {
                argTypes.add(inferType(a, vars));
            }
            boolean implicit = false;
            boolean sup = false;
            String receiver = null;
            Optional<Expression> scope = call.getScope();
            if (scope.isEmpty() || scope.get() instanceof ThisExpr) {
                implicit = true;
            } else if (scope.get() instanceof SuperExpr) {
                sup = true;
            } else {
                receiver = resolveReceiver(scope.get(), vars);
            }
            SolverCall sc = resolveCallsWithSolver ? solver.resolveCall(call) : null;
            ctx.calls.add(new RawCall(methodKey, receiver, implicit, sup, call.getNameAsString(),
                    call.getArguments().size(), argTypes, line(call, true), sc, line(call.getName(), true)));
        }

        // 构造调用 new Foo(...)
        for (ObjectCreationExpr oc : body.findAll(ObjectCreationExpr.class)) {
            String typeName = TypeNames.simpleTypeName(oc.getType());
            if (typeName == null) {
                continue;
            }
            List<String> argTypes = new ArrayList<>();
            for (Expression a : oc.getArguments()) {
                argTypes.add(inferType(a, vars));
            }
            SolverCall sc = resolveCallsWithSolver ? solver.resolveCreation(oc) : null;
            ctx.calls.add(new RawCall(methodKey, typeName, false, false, "<init>",
                    oc.getArguments().size(), argTypes, line(oc, true), sc, line(oc.getType(), true)));
        }

        // 方法引用 Foo::bar / obj::bar
        for (MethodReferenceExpr mr : body.findAll(MethodReferenceExpr.class)) {
            String identifier = mr.getIdentifier();
            boolean ctor = "new".equals(identifier);
            String receiver = null;
            Expression sc = mr.getScope();
            if (sc instanceof TypeExpr te) {
                receiver = TypeNames.simpleTypeName(te.getType());
            } else if (sc instanceof NameExpr ne) {
                receiver = vars.getOrDefault(ne.getNameAsString(), ne.getNameAsString());
            }
            SolverCall solverCall = resolveCallsWithSolver ? solver.resolveMethodReference(mr) : null;
            ctx.calls.add(new RawCall(methodKey, receiver, sc instanceof ThisExpr, false,
                    ctor ? "<init>" : identifier, -1, List.of(), line(mr, true), solverCall, line(mr, true)));
        }

        // this(...) / super(...)
        for (ExplicitConstructorInvocationStmt ec : body.findAll(ExplicitConstructorInvocationStmt.class)) {
            List<String> argTypes = new ArrayList<>();
            for (Expression a : ec.getArguments()) {
                argTypes.add(inferType(a, vars));
            }
            SolverCall solverCall = resolveCallsWithSolver ? solver.resolveExplicitConstructor(ec) : null;
            ctx.calls.add(new RawCall(methodKey, null, ec.isThis(), !ec.isThis(), "<init>",
                    ec.getArguments().size(), argTypes, line(ec, true), solverCall, line(ec, true)));
        }
    }

    private static String resolveReceiver(Expression sc, Map<String, String> vars) {
        if (sc instanceof NameExpr ne) {
            return vars.getOrDefault(ne.getNameAsString(), ne.getNameAsString());
        }
        if (sc instanceof FieldAccessExpr fa) {
            if (fa.getScope() instanceof ThisExpr) {
                return vars.get(fa.getNameAsString());
            }
            String text = fa.toString();
            // 全限定/嵌套类型名上的静态调用：com.acme.Foo.bar() / Foo.Bar.baz()
            if (text.matches("[A-Za-z_$][\\w$]*(\\.[A-Za-z_$][\\w$]*)+")) {
                char first = text.charAt(0);
                if (Character.isUpperCase(first)) {
                    return text;
                }
            }
            return null;
        }
        if (sc instanceof ObjectCreationExpr oc) {
            return TypeNames.simpleTypeName(oc.getType());
        }
        if (sc instanceof EnclosedExpr ee) {
            return resolveReceiver(ee.getInner(), vars);
        }
        return null;
    }

    private static String inferType(Expression e, Map<String, String> vars) {
        if (e instanceof StringLiteralExpr || e instanceof TextBlockLiteralExpr) {
            return "String";
        }
        if (e instanceof IntegerLiteralExpr) {
            return "int";
        }
        if (e instanceof LongLiteralExpr) {
            return "long";
        }
        if (e instanceof DoubleLiteralExpr) {
            return "double";
        }
        if (e instanceof BooleanLiteralExpr) {
            return "boolean";
        }
        if (e instanceof CharLiteralExpr) {
            return "char";
        }
        if (e instanceof NullLiteralExpr) {
            return null;
        }
        if (e instanceof NameExpr ne) {
            return vars.get(ne.getNameAsString());
        }
        if (e instanceof ObjectCreationExpr oc) {
            return TypeNames.simpleTypeName(oc.getType());
        }
        if (e instanceof EnclosedExpr ee) {
            return inferType(ee.getInner(), vars);
        }
        if (e instanceof CastExpr ce) {
            return TypeNames.simpleTypeName(ce.getType());
        }
        if (e instanceof UnaryExpr ue) {
            return inferType(ue.getExpression(), vars);
        }
        return null;
    }

    // ------------------------------------------------------------------ 辅助

    // ------------------------------------------------------------------ P1-3 注解 / 复杂度 / 合成来源

    /** 节点是否由 Lombok 合成（DataKey 标记）。 */
    private static String originOf(Node n) {
        try {
            if (n.containsData(LombokSupport.SYNTHETIC) && Boolean.TRUE.equals(n.getData(LombokSupport.SYNTHETIC))) {
                return Symbol.ORIGIN_LOMBOK;
            }
        } catch (RuntimeException ignored) {
            // 无标记视为源码声明
        }
        return null;
    }

    private static int lineOf(Node n, int fallback, boolean synthetic) {
        return lineOf(n, fallback, synthetic, true);
    }

    /** 合成节点没有源码位置：起点/终点回退到所属类型的起始行。 */
    private static int lineOf(Node n, int fallback, boolean synthetic, boolean start) {
        if (!synthetic) {
            return line(n, start);
        }
        return fallback;
    }

    private static List<AnnotationRecord> annotationsOf(NodeWithAnnotations<?> node, String symbolKey, Ctx ctx, int fallbackLine) {
        List<AnnotationRecord> out = new ArrayList<>();
        for (AnnotationExpr a : node.getAnnotations()) {
            String raw = a.getNameAsString();
            int dot = raw.lastIndexOf('.');
            String name = dot >= 0 ? raw.substring(dot + 1) : raw;
            String args = annotationArguments(a);
            int line = a.getBegin().map(p -> p.line).orElse(fallbackLine);
            out.add(new AnnotationRecord(symbolKey, ctx.rel, name, args, line));
        }
        return out;
    }

    /** 注解参数文本（不含括号）：{@code "x"} 或 {@code name = "x", schema = "y"}；无参数为 null。 */
    private static String annotationArguments(AnnotationExpr a) {
        String text = a.toString().trim();
        int l = text.indexOf('(');
        int r = text.lastIndexOf(')');
        if (l < 0 || r <= l) {
            return null;
        }
        String inner = text.substring(l + 1, r).trim();
        return inner.isEmpty() ? null : inner;
    }

    /** 圈复杂度：1 + if/for/while/do/catch/case/&&/||/?: 的分支数；无方法体为 0。 */
    static int complexity(BlockStmt body) {
        if (body == null) {
            return 0;
        }
        int c = 1;
        for (Node n : body.findAll(Node.class)) {
            if (n instanceof IfStmt || n instanceof ForStmt || n instanceof ForEachStmt || n instanceof WhileStmt
                    || n instanceof DoStmt || n instanceof CatchClause || n instanceof ConditionalExpr) {
                c++;
            } else if (n instanceof SwitchEntry se && !se.getLabels().isEmpty()) {
                c++;
            } else if (n instanceof BinaryExpr be && (be.getOperator() == BinaryExpr.Operator.AND || be.getOperator() == BinaryExpr.Operator.OR)) {
                c++;
            }
        }
        return c;
    }

    private static boolean isNestedTypeOf(Node node, TypeDeclaration<?> outer) {
        Optional<Node> p = node.getParentNode();
        while (p.isPresent() && p.get() != outer) {
            if (p.get() instanceof TypeDeclaration<?>) {
                return true;
            }
            p = p.get().getParentNode();
        }
        return false;
    }

    private static boolean isTestMethod(MethodDeclaration md) {
        for (com.github.javaparser.ast.expr.AnnotationExpr a : md.getAnnotations()) {
            String n = a.getNameAsString();
            if (n.endsWith("Test") || n.equals("TestFactory")
                    || n.equals("BeforeEach") || n.equals("AfterEach")
                    || n.equals("BeforeAll") || n.equals("AfterAll")) {
                return true;
            }
        }
        return false;
    }

    private static NodeList<com.github.javaparser.ast.type.TypeParameter> typeParametersOf(TypeDeclaration<?> td) {
        if (td instanceof ClassOrInterfaceDeclaration cid) {
            return cid.getTypeParameters();
        }
        if (td instanceof RecordDeclaration rd) {
            return rd.getTypeParameters();
        }
        return new NodeList<>();
    }

    private static SymbolKind typeKind(TypeDeclaration<?> td) {
        if (td instanceof ClassOrInterfaceDeclaration cid) {
            return cid.isInterface() ? SymbolKind.INTERFACE : SymbolKind.CLASS;
        }
        if (td instanceof EnumDeclaration) {
            return SymbolKind.ENUM;
        }
        if (td instanceof RecordDeclaration) {
            return SymbolKind.RECORD;
        }
        if (td instanceof AnnotationDeclaration) {
            return SymbolKind.ANNOTATION;
        }
        return SymbolKind.CLASS;
    }

    private static String kindKeyword(SymbolKind kind) {
        return switch (kind) {
            case INTERFACE -> "interface";
            case ENUM -> "enum";
            case RECORD -> "record";
            case ANNOTATION -> "@interface";
            default -> "class";
        };
    }

    private static String modifiers(NodeList<com.github.javaparser.ast.Modifier> mods) {
        return mods.stream().map(m -> m.getKeyword().asString()).collect(Collectors.joining(" "));
    }

    private static String javadocOf(NodeWithJavadoc<?> node) {
        return node.getJavadoc().map(Javadoc::toText).map(String::trim).filter(s -> !s.isEmpty()).orElse(null);
    }

    private static int line(Node node, boolean start) {
        Optional<com.github.javaparser.Position> pos = start ? node.getBegin() : node.getEnd();
        if (pos.isPresent()) {
            return pos.get().line;
        }
        Optional<com.github.javaparser.Position> other = start ? node.getEnd() : node.getBegin();
        return other.map(p -> p.line).orElse(1);
    }

    private static List<String> paramKeyTypes(NodeList<Parameter> params) {
        return SymbolKeys.paramKeyTypes(params);
    }

    private static String paramSig(NodeList<Parameter> params) {
        return params.stream()
                .map(p -> p.getType().asString() + (p.isVarArgs() ? "..." : "") + " " + p.getNameAsString())
                .collect(Collectors.joining(", "));
    }

    private static void addParams(Map<String, String> vars, NodeList<Parameter> params) {
        for (Parameter p : params) {
            String s = TypeNames.simpleTypeName(p.getType());
            if (s != null && !s.equals("var")) {
                vars.put(p.getNameAsString(), s);
            }
        }
    }

    private static final class Ctx {
        final String rel;
        final String pkg;
        final List<String> imports;
        final boolean testFile;
        final List<Symbol> symbols = new ArrayList<>();
        final List<RawCall> calls = new ArrayList<>();
        final List<TypeRef> typeRefs = new ArrayList<>();
        final List<OverrideRef> overrides = new ArrayList<>();
        final List<AnnotationRecord> annotations = new ArrayList<>();

        Ctx(String rel, String pkg, List<String> imports, boolean testFile) {
            this.rel = rel;
            this.pkg = pkg;
            this.imports = imports;
            this.testFile = testFile;
        }
    }
}
