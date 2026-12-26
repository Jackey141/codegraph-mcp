package com.codegraph.indexer;

import com.codegraph.indexer.ParsedFile.RawCall;
import com.codegraph.model.Edge;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.ConstructorInvocation;
import org.eclipse.jdt.core.dom.CreationReference;
import org.eclipse.jdt.core.dom.ExpressionMethodReference;
import org.eclipse.jdt.core.dom.FileASTRequestor;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.SuperConstructorInvocation;
import org.eclipse.jdt.core.dom.SuperMethodInvocation;
import org.eclipse.jdt.core.dom.SuperMethodReference;
import org.eclipse.jdt.core.dom.TypeMethodReference;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Eclipse JDT 绑定解析器（P2 {@code --resolver jdt}）。
 *
 * <p>用 JDT {@link ASTParser} 在内存里对 .java 做绑定解析（{@code resolveBindings=true}），
 * 抽取调用点（方法调用 / super 调用 / 构造调用 / 显式 this·super 构造 / 方法引用）的 {@link IMethodBinding}，
 * 得到声明方类型的全限定名、方法名、参数个数与参数简单类型；再经 {@link PreciseTargets} 映射到图谱符号。
 *
 * <p>classpath / sourcepath 与 Symbol Solver 共用同一套发现结果（{@link SolverContext#sourceRoots()} /
 * {@link SolverContext#classpathEntries()}），JDK 由运行中的 VM 引导类路径提供。
 * 绑定失败（编译单元有错误 / 绑定恢复不了）的调用点不产生事实，交回 Solver 决定（不伪造）。
 *
 * <p>性能（v0.5.1）：索引器先调 {@link #prepare(Collection)} 用 {@link ASTParser#createASTs} 批量建 AST
 * （单次环境/classpath 初始化，实测比逐文件新建 parser 快约 2×）；未 prepare 的路径仍可按文件懒解析兜底。
 * 事实按「行号 → 事实列表」建索引，{@link #resolveCall} 不再线性扫描整文件事实。
 */
public final class JdtResolver implements PreciseResolver {

    /** 匿名/局部类型的占位声明方：PreciseTargets 视作外部（已解析但不在图谱，不建边也不算缺口）。 */
    static final String LOCAL_OWNER = "<local>";

    /** 一条调用点的 JDT 绑定事实。 */
    record Fact(int line, String name, int argCount, String ownerFqn, boolean ctor, String[] paramSimple) {
    }

    private final Path repoRoot;
    private final List<Path> sourceRoots;
    private final String[] envClasspath;
    private final String[] envSourcepath;
    private final Map<String, String> compilerOptions;
    /** relPath（/ 分隔）→（行号 → 该行事实）；空 Map 表示该文件已处理但无事实。 */
    private final Map<String, Map<Integer, List<Fact>>> cache = new HashMap<>();
    /** 同一行同名同参个数的事实游标（嵌套构造如 new A(new B(), new C()) 按出现顺序一一配对）。 */
    private final Map<String, Integer> cursors = new HashMap<>();
    private final int sourceRootCount;
    private final int classpathCount;
    private int parsedFiles;
    private int totalFacts;
    private boolean batchAttempted;

    private JdtResolver(Path repoRoot, List<Path> sourceRoots, String[] envClasspath, String[] envSourcepath,
                        Map<String, String> compilerOptions) {
        this.repoRoot = repoRoot;
        this.sourceRoots = List.copyOf(sourceRoots);
        this.sourceRootCount = sourceRoots.size();
        this.envClasspath = envClasspath;
        this.envSourcepath = envSourcepath;
        this.compilerOptions = compilerOptions;
        this.classpathCount = envClasspath.length;
    }

    public static JdtResolver create(Path repoRoot, List<Path> sourceRoots, List<String> classpathEntries) {
        Path root = repoRoot.toAbsolutePath().normalize();
        List<Path> roots = new ArrayList<>(sourceRoots == null ? List.of() : sourceRoots);
        if (roots.isEmpty()) {
            roots.add(root);
        }
        List<String> cp = new ArrayList<>();
        if (classpathEntries != null) {
            cp.addAll(classpathEntries);
        }
        // 源码根同时放进 classpath：JDT 对源码根内的类型既可当 source 也能当 classpath 解析（原型验证通过）
        for (Path r : roots) {
            String p = r.toAbsolutePath().normalize().toString();
            if (!cp.contains(p)) {
                cp.add(p);
            }
        }
        String[] sp = roots.stream().map(p -> p.toAbsolutePath().normalize().toString()).toArray(String[]::new);

        Map<String, String> options = JavaCore.getOptions();
        JavaCore.setComplianceOptions(JavaCore.VERSION_21, options);
        return new JdtResolver(root, roots, cp.toArray(String[]::new), sp, options);
    }

    /**
     * 每次（批量或单文件）都新建 ASTParser：JDT 的 ASTParser 复用同一实例连续 createAST 时，
     * 第二个文件起绑定解析会静默失败（实测 facts 归零），所以不能共享实例；批量路径靠 createASTs 一次建多单元。
     */
    private ASTParser newParser() {
        ASTParser parser = ASTParser.newParser(AST.getJLSLatest());
        parser.setKind(ASTParser.K_COMPILATION_UNIT);
        parser.setCompilerOptions(compilerOptions);
        parser.setResolveBindings(true);
        parser.setBindingsRecovery(true);
        parser.setStatementsRecovery(true);
        parser.setEnvironment(envClasspath, envSourcepath, null, true);
        return parser;
    }

    @Override
    public String id() {
        return Edge.RESOLVER_JDT;
    }

    @Override
    public Map<String, Object> summary() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tool", "eclipse-jdt");
        m.put("parsedFiles", parsedFiles);
        m.put("callFacts", totalFacts);
        m.put("sourceRoots", sourceRootCount);
        m.put("classpathEntries", classpathCount);
        m.put("batchParse", batchAttempted);
        return m;
    }

    /**
     * 批量预解析：一次 {@link ASTParser#createASTs} 处理本次要解析的全部文件（只构造一次 classpath/环境）。
     * 批处理整体失败时静默退回逐文件解析（{@link #resolveCall} 内仍会懒解析兜底）。
     */
    @Override
    public void prepare(Collection<String> relPaths) {
        if (relPaths == null || relPaths.isEmpty()) {
            return;
        }
        boolean any = false;
        for (String rp : relPaths) {
            if (norm(rp) != null) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }
        List<String> todo = new ArrayList<>();
        Map<String, Path> absByKey = new LinkedHashMap<>();
        for (String rp : relPaths) {
            String key = norm(rp);
            if (key == null || cache.containsKey(key) || absByKey.containsKey(key)) {
                continue;
            }
            Path file = repoRoot.resolve(key).toAbsolutePath().normalize();
            if (!Files.isRegularFile(file)) {
                cache.put(key, Map.of());
                continue;
            }
            todo.add(key);
            absByKey.put(key, file);
        }
        if (todo.isEmpty()) {
            return;
        }
        batchAttempted = true;
        try {
            String[] paths = new String[todo.size()];
            String[] encodings = new String[todo.size()];
            String[] units = new String[todo.size()];
            Map<String, String> keyByAbs = new HashMap<>();
            for (int i = 0; i < todo.size(); i++) {
                String key = todo.get(i);
                Path abs = absByKey.get(key);
                paths[i] = abs.toString();
                encodings[i] = "UTF-8";
                units[i] = unitName(abs);
                keyByAbs.put(abs.toString(), key);
            }
            ASTParser parser = newParser();
            parser.createASTs(paths, encodings, units, new FileASTRequestor() {
                @Override
                public void acceptAST(String sourceFilePath, CompilationUnit ast) {
                    String key = keyByAbs.get(sourceFilePath);
                    if (key == null && sourceFilePath != null) {
                        try {
                            key = keyByAbs.get(Paths.get(sourceFilePath).toAbsolutePath().normalize().toString());
                        } catch (RuntimeException ignored) {
                            key = null;
                        }
                    }
                    if (key == null) {
                        return;
                    }
                    List<Fact> facts = new ArrayList<>();
                    if (ast != null) {
                        ast.accept(new Collector(ast, facts));
                        parsedFiles++;
                        totalFacts += facts.size();
                    }
                    cache.put(key, byLine(facts));
                }
            }, null);
        } catch (RuntimeException | LinkageError e) {
            // 批处理失败：未命中缓存的文件留给 factsFor 逐文件解析（那里会吞掉异常并返回空事实）
        }
    }

    @Override
    public Outcome resolveCall(String relPath, RawCall call, SymbolIndex index) {
        Map<Integer, List<Fact>> byLine = byLineFacts(relPath);
        if (byLine.isEmpty()) {
            return Outcome.none();
        }
        List<Fact> atLine = byLine.get(call.line());
        if (atLine == null || atLine.isEmpty()) {
            return Outcome.none();
        }
        boolean ctorCall = "<init>".equals(call.methodName());
        List<Fact> hits = new ArrayList<>();
        for (Fact f : atLine) {
            boolean nameMatch = ctorCall
                    ? (f.ctor() || "<init>".equals(f.name()))
                    : call.methodName().equals(f.name());
            if (!nameMatch) {
                continue;
            }
            if (call.argCount() >= 0 && f.argCount() >= 0 && f.argCount() != call.argCount()) {
                continue;
            }
            hits.add(f);
        }
        if (hits.isEmpty()) {
            return Outcome.none();
        }
        // 同一行可能有多个同名同参数个数的调用（如 new A(new B(), new C())）：按源码出现顺序配对
        int idx;
        if (hits.size() > 1) {
            String ck = norm(relPath) + "#" + call.line() + "|" + call.methodName() + "|" + call.argCount();
            idx = cursors.merge(ck, 1, Integer::sum) - 1;
        } else {
            idx = 0;
        }
        if (idx < hits.size()) {
            return mapFact(hits.get(idx), call, index, ctorCall);
        }
        Outcome external = null;
        for (Fact f : hits) {
            Outcome o = mapFact(f, call, index, ctorCall);
            if (o.kind() == Kind.TARGET) {
                return o;
            }
            if (o.kind() == Kind.EXTERNAL) {
                external = o;
            }
        }
        return external != null ? external : Outcome.none();
    }

    private Outcome mapFact(Fact f, RawCall call, SymbolIndex index, boolean ctorCall) {
        return PreciseTargets.map(index, f.ownerFqn(), f.name(), call.argCount() >= 0 ? call.argCount() : f.argCount(),
                ctorCall || f.ctor(), f.paramSimple(), id());
    }

    private static String norm(String relPath) {
        if (relPath == null) {
            return null;
        }
        String k = relPath.replace('\\', '/');
        while (k.startsWith("./")) {
            k = k.substring(2);
        }
        return k.isEmpty() ? null : k;
    }

    private static Map<Integer, List<Fact>> byLine(List<Fact> facts) {
        if (facts.isEmpty()) {
            return Map.of();
        }
        Map<Integer, List<Fact>> out = new HashMap<>();
        for (Fact f : facts) {
            out.computeIfAbsent(f.line(), k -> new ArrayList<>()).add(f);
        }
        return out;
    }

    private Map<Integer, List<Fact>> byLineFacts(String relPath) {
        String key = norm(relPath);
        if (key == null) {
            return Map.of();
        }
        Map<Integer, List<Fact>> cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        List<Fact> facts = new ArrayList<>();
        Path file = repoRoot.resolve(key);
        try {
            if (Files.isRegularFile(file)) {
                String source = Files.readString(file, StandardCharsets.UTF_8);
                if (!source.isEmpty() && source.charAt(0) == '\uFEFF') {
                    source = source.substring(1);
                }
                ASTParser parser = newParser();
                parser.setUnitName(unitName(file.toAbsolutePath().normalize()));
                parser.setSource(source.toCharArray());
                CompilationUnit cu = (CompilationUnit) parser.createAST(null);
                if (cu != null) {
                    cu.accept(new Collector(cu, facts));
                    parsedFiles++;
                    totalFacts += facts.size();
                }
            }
        } catch (IOException | RuntimeException | LinkageError e) {
            // JDT 不可用 / 单文件绑定失败：该文件无事实 → 全部交回 Solver 路径
            facts.clear();
        }
        Map<Integer, List<Fact>> byLine = byLine(facts);
        cache.put(key, byLine);
        return byLine;
    }

    /** 单元名 = 文件相对所属源码根的路径（/ 分隔）；找不到源码根时退回相对仓库根。 */
    private String unitName(Path file) {
        Path abs = file.toAbsolutePath().normalize();
        for (Path root : sourceRoots) {
            if (abs.startsWith(root)) {
                return root.relativize(abs).toString().replace('\\', '/');
            }
        }
        return repoRoot.relativize(abs).toString().replace('\\', '/');
    }

    /** 单文件 AST 遍历：为每个调用点记录 JDT 绑定事实。 */
    private static final class Collector extends ASTVisitor {
        private final CompilationUnit cu;
        private final List<Fact> out;

        Collector(CompilationUnit cu, List<Fact> out) {
            this.cu = cu;
            this.out = out;
        }

        private int line(int position) {
            return cu.getLineNumber(position);
        }

        private void add(IMethodBinding b, int line, String name, int argCount, boolean ctor) {
            if (b == null) {
                return; // 绑定恢复不了：不产生事实，交回 Solver
            }
            IMethodBinding decl = b.getMethodDeclaration();
            ITypeBinding dc = decl.getDeclaringClass();
            if (dc == null) {
                return;
            }
            boolean isCtor = ctor || decl.isConstructor();
            String memberName = isCtor ? "<init>" : name;
            ITypeBinding[] params = decl.getParameterTypes();
            String[] simple = new String[params.length];
            for (int i = 0; i < params.length; i++) {
                simple[i] = simpleTypeName(params[i]);
            }
            if (dc.isAnonymous() || dc.isLocal()) {
                // 匿名/局部类型不在图谱里：仍记一条事实，告诉精确层「已解析到局部声明」→ 不建边也不算未解析
                out.add(new Fact(line, memberName, argCount, LOCAL_OWNER, isCtor, simple));
                return;
            }
            ITypeBinding erasure = dc.getErasure();
            String owner = erasure.getQualifiedName();
            if (owner == null || owner.isEmpty()) {
                return;
            }
            out.add(new Fact(line, memberName, argCount, owner, isCtor, simple));
        }

        private static String simpleTypeName(ITypeBinding t) {
            if (t == null) {
                return null;
            }
            if (t.isArray()) {
                String comp = simpleTypeName(t.getElementType());
                return comp == null ? null : comp + "[]";
            }
            ITypeBinding e = t.getErasure();
            String n = e.getName();
            if (n == null || n.isEmpty()) {
                return null;
            }
            if (n.startsWith("?") || n.equals("Object") && t.isTypeVariable()) {
                // 无界类型变量（T extends Object）的名称在 key 里通常还是 T；保留原名
                return t.getName();
            }
            return n;
        }

        @Override
        public boolean visit(MethodInvocation node) {
            add(node.resolveMethodBinding(), line(node.getStartPosition()), node.getName().getIdentifier(),
                    node.arguments().size(), false);
            return true;
        }

        @Override
        public boolean visit(SuperMethodInvocation node) {
            add(node.resolveMethodBinding(), line(node.getStartPosition()), node.getName().getIdentifier(),
                    node.arguments().size(), false);
            return true;
        }

        @Override
        public boolean visit(ClassInstanceCreation node) {
            add(node.resolveConstructorBinding(), line(node.getStartPosition()), "<init>",
                    node.arguments().size(), true);
            return true;
        }

        @Override
        public boolean visit(ConstructorInvocation node) {
            add(node.resolveConstructorBinding(), line(node.getStartPosition()), "<init>",
                    node.arguments().size(), true);
            return true;
        }

        @Override
        public boolean visit(SuperConstructorInvocation node) {
            add(node.resolveConstructorBinding(), line(node.getStartPosition()), "<init>",
                    node.arguments().size(), true);
            return true;
        }

        @Override
        public boolean visit(ExpressionMethodReference node) {
            add(node.resolveMethodBinding(), line(node.getStartPosition()), node.getName().getIdentifier(), -1, false);
            return true;
        }

        @Override
        public boolean visit(TypeMethodReference node) {
            add(node.resolveMethodBinding(), line(node.getStartPosition()), node.getName().getIdentifier(), -1, false);
            return true;
        }

        @Override
        public boolean visit(SuperMethodReference node) {
            add(node.resolveMethodBinding(), line(node.getStartPosition()), node.getName().getIdentifier(), -1, false);
            return true;
        }

        @Override
        public boolean visit(CreationReference node) {
            add(node.resolveMethodBinding(), line(node.getStartPosition()), "<init>", -1, true);
            return true;
        }
    }
}
