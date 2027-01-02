package com.codegraph.indexer;

import com.codegraph.indexer.ParsedFile.RawCall;
import com.codegraph.model.Edge;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.ASTVisitor;
import org.eclipse.jdt.core.dom.ArrayCreation;
import org.eclipse.jdt.core.dom.CastExpression;
import org.eclipse.jdt.core.dom.ClassInstanceCreation;
import org.eclipse.jdt.core.dom.CompilationUnit;
import org.eclipse.jdt.core.dom.ConstructorInvocation;
import org.eclipse.jdt.core.dom.EnumDeclaration;
import org.eclipse.jdt.core.dom.FieldDeclaration;
import org.eclipse.jdt.core.dom.InstanceofExpression;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.RecordDeclaration;
import org.eclipse.jdt.core.dom.SingleVariableDeclaration;
import org.eclipse.jdt.core.dom.Type;
import org.eclipse.jdt.core.dom.TypeDeclaration;
import org.eclipse.jdt.core.dom.TypeLiteral;
import org.eclipse.jdt.core.dom.TypeParameter;
import org.eclipse.jdt.core.dom.VariableDeclarationExpression;
import org.eclipse.jdt.core.dom.VariableDeclarationStatement;
import org.eclipse.jdt.core.dom.CreationReference;
import org.eclipse.jdt.core.dom.ExpressionMethodReference;
import org.eclipse.jdt.core.dom.FileASTRequestor;
import org.eclipse.jdt.core.dom.IMethodBinding;
import org.eclipse.jdt.core.dom.ITypeBinding;
import org.eclipse.jdt.core.dom.MethodInvocation;
import org.eclipse.jdt.core.dom.Modifier;
import org.eclipse.jdt.core.dom.SuperConstructorInvocation;
import org.eclipse.jdt.core.dom.SuperMethodInvocation;
import org.eclipse.jdt.core.dom.SuperMethodReference;
import org.eclipse.jdt.core.dom.TypeMethodReference;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Eclipse JDT 绑定解析器（P2 {@code --resolver jdt}）。
 *
 * <p>用 JDT {@link ASTParser} 在内存里对 .java 做绑定解析（{@code resolveBindings=true}），
 * 抽取调用点（方法调用 / super 调用 / 构造调用 / 显式 this·super 构造 / 方法引用）的 {@link IMethodBinding}，
 * 得到声明方类型的全限定名、方法名、参数个数与参数简单类型；再经 {@link PreciseTargets} 映射到图谱符号。
 *
 * <p>classpath / sourcepath 与 Symbol Solver 共用同一套发现结果（{@link SolverContext.Inputs#sourceRoots()} /
 * {@link SolverContext.Inputs#classpathEntries()}），但 JDT 使用全部源码根（Solver 才受 128 上限约束），
 * JDK 由运行中的 VM 引导类路径提供。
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

    /** 类型声明的一个父类型（父类/父接口）FQN；kind 为 EXTENDS 或 IMPLEMENTS。 */
    public record ParentRef(String fqn, String kind) {
    }

    /** 一个类型声明的继承事实（M-10）：ownerFqn 为类型擦除后的全限定名。 */
    public record TypeFact(String ownerFqn, int line, List<ParentRef> parents) {
    }

    /**
     * v0.8.0 完整接管：类型引用事实（REFERENCES_TYPE 边）。ownerFqn 为引用方类型（擦除后的全限定名），
     * targetFqn 为被引用类型（擦除后的全限定名；泛型实参、数组元素、通配符边界会递归展开为独立事实）。
     */
    public record RefFact(String ownerFqn, String targetFqn, int line) {
    }

    /**
     * v0.8.0 完整接管：方法覆写/实现事实（DISPATCHES_TO 边的精确层）。
     * 两端以「owner 类型 FQN + 方法名 + 声明参数简单类型列表」给出（与符号 key 的参数口径一致）。
     */
    public record OverrideFact(String ownerFqn, String name, List<String> paramSimple,
                               String ancestorOwnerFqn, String ancestorName, List<String> ancestorParamSimple,
                               int line) {
    }

    private final Path repoRoot;
    private final List<Path> sourceRoots;
    private String[] envClasspath;
    private String[] envSourcepath;
    private final Map<String, String> compilerOptions;
    /** relPath（/ 分隔）→（行号 → 该行事实）；空 Map 表示该文件已处理但无事实。 */
    private final Map<String, Map<Integer, List<Fact>>> cache = new HashMap<>();
    /** relPath（/ 分隔）→ 类型声明继承事实（M-10，与调用事实同一次绑定解析得到）。 */
    private final Map<String, List<TypeFact>> typeCache = new HashMap<>();
    /** relPath（/ 分隔）→ 类型引用事实（v0.8.0 完整接管，与调用/继承事实同一次绑定解析得到）。 */
    private final Map<String, List<RefFact>> refCache = new HashMap<>();
    /** relPath（/ 分隔）→ 方法覆写事实（v0.8.0 完整接管，分发边的精确层口径）。 */
    private final Map<String, List<OverrideFact>> overrideCache = new HashMap<>();
    /** 同一行同名同参个数的事实游标（嵌套构造如 new A(new B(), new C()) 按出现顺序一一配对）。 */
    private final Map<String, Integer> cursors = new HashMap<>();
    private final int sourceRootCount;
    private final int classpathCount;
    /** 是否额外收集类型引用 / 覆写事实（v0.8.0 完整接管需要；JDT+Lombok 保留 Solver 时不需要，省去一次绑定遍历）。 */
    private final boolean extraFacts;
    /** v0.8.52：Lombok 仓库——解析前向源文本注入同一行内的合成成员桩，让 JDT 绑定能看到 Lombok 生成方法。 */
    private final boolean lombokStubs;
    private int parsedFiles;
    private int totalFacts;
    private int totalTypeFacts;
    private int totalRefFacts;
    private int totalOverrideFacts;
    private boolean batchAttempted;

    private JdtResolver(Path repoRoot, List<Path> sourceRoots, String[] envClasspath, String[] envSourcepath,
                        Map<String, String> compilerOptions, boolean extraFacts, boolean lombokStubs) {
        this.repoRoot = repoRoot;
        this.extraFacts = extraFacts;
        this.lombokStubs = lombokStubs;
        this.sourceRoots = List.copyOf(sourceRoots);
        this.sourceRootCount = sourceRoots.size();
        this.envClasspath = envClasspath;
        this.envSourcepath = envSourcepath;
        this.compilerOptions = compilerOptions;
        this.classpathCount = envClasspath.length;
    }

    public static JdtResolver create(Path repoRoot, List<Path> sourceRoots, List<String> classpathEntries) {
        return create(repoRoot, sourceRoots, classpathEntries, true);
    }

    /**
     * @param extraFacts 是否收集类型引用（REFERENCE_TYPE）与覆写（DISPATCHES_TO）事实；
     *                   JDT 完整接管时为 true，JDT+Lombok 保留 Solver 时为 false（Solver 已负责这两类边）
     */
    public static JdtResolver create(Path repoRoot, List<Path> sourceRoots, List<String> classpathEntries,
                                     boolean extraFacts) {
        return create(repoRoot, sourceRoots, classpathEntries, extraFacts, false);
    }

    /**
     * @param lombokStubs v0.8.52：Lombok 仓库为 true——解析前按同一行内桩注入合成成员，使 JDT 完整接管
     *                    getter/setter/构造器/builder 调用与类型引用（不再依赖 Symbol Solver）
     */
    public static JdtResolver create(Path repoRoot, List<Path> sourceRoots, List<String> classpathEntries,
                                     boolean extraFacts, boolean lombokStubs) {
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
        return new JdtResolver(root, roots, cp.toArray(String[]::new), sp, options, extraFacts, lombokStubs);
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
        m.put("typeFacts", totalTypeFacts);
        m.put("refFacts", totalRefFacts);
        m.put("overrideFacts", totalOverrideFacts);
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
                typeCache.put(key, List.of());
                refCache.put(key, List.of());
                overrideCache.put(key, List.of());
                continue;
            }
            todo.add(key);
            absByKey.put(key, file);
        }
        if (todo.isEmpty()) {
            return;
        }
        batchAttempted = true;
        String[] savedClasspath = envClasspath;
        String[] savedSourcepath = envSourcepath;
        Path mirrorDir = null;
        try {
            String[] paths = new String[todo.size()];
            String[] encodings = new String[todo.size()];
            String[] units = new String[todo.size()];
            Map<String, String> keyByAbs = new HashMap<>();
            Map<String, Path> mirrorByKey = new HashMap<>();
            if (lombokStubs) {
                // v0.8.52：Lombok 仓库——在临时镜像目录写一份注入合成成员桩（同行，行号不变）的源码树，
                // 并把 sourcepath/classpath 的源码根指向镜像，使 JDT 跨文件绑定也能看到 Lombok 合成成员。
                try {
                    mirrorDir = buildLombokMirror(todo, absByKey, mirrorByKey);
                } catch (IOException e) {
                    // 镜像准备工作失败：退回原始源文件（单文件路径仍会注入桩）
                    mirrorDir = null;
                    mirrorByKey.clear();
                }
            }
            for (int i = 0; i < todo.size(); i++) {
                String key = todo.get(i);
                Path abs = absByKey.get(key);
                Path srcFile = lombokStubs && mirrorByKey.containsKey(key) ? mirrorByKey.get(key) : abs;
                paths[i] = srcFile.toString();
                // v0.8.33：与 JavaFileAnalyzer/Text.read 同口径按文件探测 UTF-8→GBK，
                // 避免 GBK 源码在 JDT 批量 createASTs 中按 UTF-8 解码产生乱码/绑定失败；
                // v0.8.52：Lombok 镜像统一为 UTF-8
                if (lombokStubs && mirrorByKey.containsKey(key)) {
                    encodings[i] = "UTF-8";
                } else {
                    try {
                        encodings[i] = com.codegraph.util.Text.encodingOf(Files.readAllBytes(abs));
                    } catch (IOException e) {
                        encodings[i] = "UTF-8";
                    }
                }
                units[i] = unitName(abs);
                keyByAbs.put(srcFile.toString(), key);
            }
            ASTParser parser = newParser();
            FileASTRequestor requestor = new FileASTRequestor() {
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
                    List<TypeFact> tfs = new ArrayList<>();
                    List<RefFact> rfs = new ArrayList<>();
                    List<OverrideFact> ofs = new ArrayList<>();
                    if (ast != null) {
                        try {
                            ast.accept(new Collector(ast, facts, tfs, rfs, ofs, extraFacts));
                            parsedFiles++;
                            totalFacts += facts.size();
                            totalTypeFacts += tfs.size();
                            totalRefFacts += rfs.size();
                            totalOverrideFacts += ofs.size();
                        } catch (RuntimeException | LinkageError e) {
                            // 单文件遍历异常（绑定恢复不完整等）：该文件事实置空，其他文件不受影响
                            facts.clear();
                            tfs.clear();
                            rfs.clear();
                            ofs.clear();
                        }
                    }
                    cache.put(key, byLine(facts));
                    typeCache.put(key, tfs);
                    refCache.put(key, rfs);
                    overrideCache.put(key, ofs);
                }
            };
            parser.createASTs(paths, encodings, units, requestor, null);
        } catch (RuntimeException | LinkageError e) {
            // 批处理失败：未命中缓存的文件留给 factsFor 逐文件解析（那里会吞掉异常并返回空事实）
        } finally {
            envClasspath = savedClasspath;
            envSourcepath = savedSourcepath;
            if (mirrorDir != null) {
                deleteTree(mirrorDir);
            }
        }
    }

    /**
     * v0.8.52：为 Lombok 仓库生成临时源码镜像——每个源码根下所有 .java 按同一相对路径写入临时目录，
     * 文本经 {@link LombokSupport#injectSyntheticStubs(String)} 注入同行合成成员桩；同时把 JDT 的
     * sourcepath/classpath 源码根指向镜像（原源码根替换为镜像根，jar 等其它 classpath 项保留）。
     */
    private Path buildLombokMirror(List<String> todo, Map<String, Path> absByKey,
                                   Map<String, Path> mirrorByKey) throws IOException {
        Path mirrorDir = Files.createTempDirectory("codegraph-jdt-lombok-");
        List<Path> roots = sourceRoots.isEmpty() ? List.of(repoRoot) : sourceRoots;
        Map<String, String> rootMap = new HashMap<>();
        List<String> mirrorRoots = new ArrayList<>();
        int idx = 0;
        for (Path r : roots) {
            Path absRoot = r.toAbsolutePath().normalize();
            Path mirrorRoot = mirrorDir.resolve("r" + (idx++)).toAbsolutePath().normalize();
            rootMap.put(absRoot.toString(), mirrorRoot.toString());
            mirrorRoots.add(mirrorRoot.toString());
            if (!Files.isDirectory(absRoot)) {
                continue;
            }
            try (java.util.stream.Stream<Path> walk = Files.walk(absRoot)) {
                for (Path f : walk.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".java")).toList()) {
                    String text = "";
                    try {
                        text = com.codegraph.util.Text.read(f);
                    } catch (IOException | RuntimeException ignored) {
                        // 读取失败写空源，避免整批失败
                    }
                    String injected = LombokSupport.injectSyntheticStubs(text);
                    Path target = mirrorRoot.resolve(absRoot.relativize(f).toString());
                    if (target.getParent() != null) {
                        Files.createDirectories(target.getParent());
                    }
                    Files.writeString(target, injected, java.nio.charset.StandardCharsets.UTF_8);
                }
            }
        }
        // 把原始 sourceRoots 映射为镜像（优先最长匹配）
        for (String key : todo) {
            Path abs = absByKey.get(key).toAbsolutePath().normalize();
            Path bestRoot = null;
            for (Path r : roots) {
                Path absRoot = r.toAbsolutePath().normalize();
                if (abs.startsWith(absRoot) && (bestRoot == null || absRoot.getNameCount() > bestRoot.getNameCount())) {
                    bestRoot = absRoot;
                }
            }
            if (bestRoot != null) {
                String mirrorRoot = rootMap.get(bestRoot.toString());
                if (mirrorRoot != null) {
                    Path target = Path.of(mirrorRoot).resolve(bestRoot.relativize(abs).toString());
                    if (Files.isRegularFile(target)) {
                        mirrorByKey.put(key, target);
                    }
                }
            }
        }
        // 替换 JDT 环境：sourcepath = 镜像根；classpath 中原源码根项替换为镜像根
        envSourcepath = mirrorRoots.toArray(String[]::new);
        List<String> cp = new ArrayList<>();
        for (String entry : savedClasspathForSwap()) {
            String norm = entry;
            try {
                norm = Path.of(entry).toAbsolutePath().normalize().toString();
            } catch (RuntimeException ignored) {
                // keep raw
            }
            cp.add(rootMap.getOrDefault(norm, entry));
        }
        for (String mr : mirrorRoots) {
            if (!cp.contains(mr)) {
                cp.add(mr);
            }
        }
        envClasspath = cp.toArray(String[]::new);
        return mirrorDir;
    }

    private String[] savedClasspathForSwap() {
        // envClasspath 在进入 buildLombokMirror 前尚未替换（持原始值）
        return envClasspath == null ? new String[0] : envClasspath;
    }

    private static void deleteTree(Path dir) {
        try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 临时目录清理失败不影响主流程
                }
            });
        } catch (IOException | RuntimeException ignored) {
            // ignore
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
        List<TypeFact> tfs = new ArrayList<>();
        List<RefFact> rfs = new ArrayList<>();
        List<OverrideFact> ofs = new ArrayList<>();
        Path file = repoRoot.resolve(key);
        try {
            if (Files.isRegularFile(file)) {
                // v0.8.33：单文件懒解析此前固定 UTF-8，GBK 源码抛 MalformedInputException 导致该文件事实全空
                String source = com.codegraph.util.Text.read(file);
                if (!source.isEmpty() && source.charAt(0) == '\uFEFF') {
                    source = source.substring(1);
                }
                if (lombokStubs) {
                    source = LombokSupport.injectSyntheticStubs(source);
                }
                ASTParser parser = newParser();
                parser.setUnitName(unitName(file.toAbsolutePath().normalize()));
                parser.setSource(source.toCharArray());
                CompilationUnit cu = (CompilationUnit) parser.createAST(null);
                if (cu != null) {
                    cu.accept(new Collector(cu, facts, tfs, rfs, ofs, extraFacts));
                    parsedFiles++;
                    totalFacts += facts.size();
                    totalTypeFacts += tfs.size();
                    totalRefFacts += rfs.size();
                    totalOverrideFacts += ofs.size();
                }
            }
        } catch (IOException | RuntimeException | LinkageError e) {
            // JDT 不可用 / 单文件绑定失败：该文件无事实 → 全部交回 Solver 路径
            facts.clear();
            tfs.clear();
            rfs.clear();
            ofs.clear();
        }
        Map<Integer, List<Fact>> byLine = byLine(facts);
        cache.put(key, byLine);
        typeCache.put(key, tfs);
        refCache.put(key, rfs);
        overrideCache.put(key, ofs);
        return byLine;
    }

    /**
     * M-10：某个文件的类型声明继承事实（父类/父接口 FQN）。未预解析过时触发单文件懒解析；
     * 绑定失败或无类型声明时返回空列表（调用方回退 Solver 结果）。
     */
    public List<TypeFact> typeFacts(String relPath) {
        String key = norm(relPath);
        if (key == null) {
            return List.of();
        }
        if (!cache.containsKey(key)) {
            byLineFacts(key);
        }
        return typeCache.getOrDefault(key, List.of());
    }

    /**
     * v0.8.0：某个文件的类型引用事实（REFERENCES_TYPE 边的精确层口径）。未预解析过时触发单文件懒解析；
     * 绑定失败或无引用时返回空列表。
     */
    public List<RefFact> refFacts(String relPath) {
        String key = norm(relPath);
        if (key == null) {
            return List.of();
        }
        if (!cache.containsKey(key)) {
            byLineFacts(key);
        }
        return refCache.getOrDefault(key, List.of());
    }

    /**
     * v0.8.0：某个文件的方法覆写事实（DISPATCHES_TO 边的精确层口径）。未预解析过时触发单文件懒解析；
     * 绑定失败或无覆写时返回空列表。
     */
    public List<OverrideFact> overrideFacts(String relPath) {
        String key = norm(relPath);
        if (key == null) {
            return List.of();
        }
        if (!cache.containsKey(key)) {
            byLineFacts(key);
        }
        return overrideCache.getOrDefault(key, List.of());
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

    /** 单文件 AST 遍历：为每个调用点 / 类型声明 / 类型引用记录 JDT 绑定事实。 */
    private static final class Collector extends ASTVisitor {
        private final CompilationUnit cu;
        private final List<Fact> out;
        private final List<TypeFact> typeOut;
        private final List<RefFact> refOut;
        private final List<OverrideFact> overrideOut;
        private final boolean extraFacts;
        /** 当前所在的类型声明 owner（嵌套类型逐层压栈；匿名/局部类压 null，引用归属外层类型）。 */
        private final LinkedList<String> owners = new LinkedList<>();

        Collector(CompilationUnit cu, List<Fact> out, List<TypeFact> typeOut, List<RefFact> refOut,
                  List<OverrideFact> overrideOut, boolean extraFacts) {
            this.cu = cu;
            this.out = out;
            this.typeOut = typeOut;
            this.refOut = refOut;
            this.overrideOut = overrideOut;
            this.extraFacts = extraFacts;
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

        // ---------- M-10：类型声明的父类/父接口绑定（继承边与外部父类型 FQN） ----------

        private static String erasureName(ITypeBinding t) {
            if (t == null || t.isTypeVariable() || t.isNullType()) {
                return null;
            }
            ITypeBinding e = t.getErasure();
            String q = e == null ? null : e.getQualifiedName();
            return q == null || q.isEmpty() ? null : q;
        }

        private void recordType(ITypeBinding b, int line, boolean isInterface) {
            if (b == null) {
                return;
            }
            ITypeBinding decl = b.getTypeDeclaration();
            if (decl == null) {
                decl = b;
            }
            if (decl.isAnonymous() || decl.isLocal()) {
                return;
            }
            String owner = erasureName(decl);
            if (owner == null) {
                return;
            }
            List<ParentRef> parents = new ArrayList<>();
            ITypeBinding supB = decl.getSuperclass();
            String sc = erasureName(supB);
            if (sc != null && !sc.equals("java.lang.Object") && !sc.equals("java.lang.Enum") && !sc.equals("java.lang.Record")) {
                parents.add(new ParentRef(sc, "EXTENDS"));
                recordParentTypeArgs(owner, supB, line);
            }
            ITypeBinding[] itfs = decl.getInterfaces();
            if (itfs != null) {
                for (ITypeBinding itf : itfs) {
                    String q = erasureName(itf);
                    if (q == null || q.equals("java.lang.annotation.Annotation")) {
                        continue;
                    }
                    parents.add(new ParentRef(q, isInterface ? "EXTENDS" : "IMPLEMENTS"));
                    recordParentTypeArgs(owner, itf, line);
                }
            }
            typeOut.add(new TypeFact(owner, line, List.copyOf(parents)));
        }

        /** 父类型（extends/implements）的泛型实参也属于 REFERENCES_TYPE（与 AST 路径口径一致，父类型本身只建继承边）。 */
        private void recordParentTypeArgs(String owner, ITypeBinding parent, int line) {
            if (!extraFacts || parent == null) {
                return;
            }
            ITypeBinding[] args = parent.getTypeArguments();
            if (args != null) {
                for (ITypeBinding a : args) {
                    recordRef(owner, a, line);
                }
            }
        }

        // ---------- v0.8.0：类型引用事实（REFERENCES_TYPE 边的精确层） ----------

        private void pushOwner(ITypeBinding b) {
            String owner = null;
            if (b != null) {
                ITypeBinding decl = b.getTypeDeclaration() == null ? b : b.getTypeDeclaration();
                if (!decl.isAnonymous() && !decl.isLocal()) {
                    owner = erasureName(decl);
                }
            }
            owners.push(owner);
        }

        private String currentOwner() {
            for (String o : owners) {
                if (o != null) {
                    return o;
                }
            }
            return null;
        }

        private void ref(ITypeBinding b, int line) {
            if (!extraFacts) {
                return;
            }
            String owner = currentOwner();
            if (owner == null || b == null) {
                return;
            }
            recordRef(owner, b, line);
        }

        private void refType(Type t, int line) {
            if (extraFacts && t != null) {
                ref(t.resolveBinding(), line);
            }
        }

        /** 递归展开数组元素、通配符边界、捕获类型与泛型实参；记录擦除后的目标类型 FQN。 */
        private void recordRef(String owner, ITypeBinding t, int line) {
            if (!extraFacts || owner == null || t == null || t.isNullType() || t.isPrimitive() || t.isTypeVariable()) {
                return;
            }
            if (t.isArray()) {
                recordRef(owner, t.getElementType(), line);
                return;
            }
            if (t.isWildcardType()) {
                ITypeBinding bound = t.getBound();
                if (bound != null) {
                    recordRef(owner, bound, line);
                }
                return;
            }
            if (t.isCapture()) {
                ITypeBinding w = t.getWildcard();
                if (w != null) {
                    recordRef(owner, w, line);
                }
                return;
            }
            ITypeBinding[] args = t.getTypeArguments();
            if (args != null) {
                for (ITypeBinding a : args) {
                    recordRef(owner, a, line);
                }
            }
            ITypeBinding er = t.getErasure();
            if (er == null || !er.isFromSource()) {
                // 外部类型（JDK / 三方库）不会成为图谱符号：不记事实（泛型实参仍会递归记录）
                return;
            }
            String q = erasureName(t);
            if (q != null && !q.startsWith("<") && !q.equals(owner)) {
                refOut.add(new RefFact(owner, q, line));
            }
        }

        private void refs(List<?> types, int line) {
            if (!extraFacts || types == null) {
                return;
            }
            for (Object o : types) {
                if (o instanceof Type t) {
                    ref(t.resolveBinding(), line);
                }
            }
        }

        @Override
        public boolean visit(FieldDeclaration node) {
            refType(node.getType(), line(node.getStartPosition()));
            return true;
        }

        // ---------- v0.8.0：方法覆写事实（DISPATCHES_TO 边的精确层） ----------

        /** 参数简单类型列表（与符号 key 的参数口径一致：数组带 []、可变参数按组件类型）。 */
        private static List<String> paramSimples(IMethodBinding mb) {
            IMethodBinding d = mb.getMethodDeclaration() == null ? mb : mb.getMethodDeclaration();
            ITypeBinding[] ps = d.getParameterTypes();
            List<String> out = new ArrayList<>();
            if (ps == null) {
                return out;
            }
            boolean varargs = d.isVarargs();
            for (int i = 0; i < ps.length; i++) {
                ITypeBinding p = ps[i];
                // 符号 key 里可变参数记组件类型（如 run(String...) → run(String)），绑定给的是数组 String[]
                if (varargs && i == ps.length - 1 && p != null && p.isArray()) {
                    p = p.getElementType();
                }
                String s = simpleTypeName(p);
                out.add(s == null ? "" : s);
            }
            return out;
        }

        private final Map<String, List<ITypeBinding>> superCache = new HashMap<>();
        private final Map<String, Map<String, List<IMethodBinding>>> ancMethodCache = new HashMap<>();

        private void collectSupers(ITypeBinding t, Set<String> visited, List<ITypeBinding> out) {
            if (t == null) {
                return;
            }
            ITypeBinding[] parents = new ITypeBinding[1 + (t.getInterfaces() == null ? 0 : t.getInterfaces().length)];
            parents[0] = t.getSuperclass();
            if (t.getInterfaces() != null) {
                System.arraycopy(t.getInterfaces(), 0, parents, 1, t.getInterfaces().length);
            }
            for (ITypeBinding p : parents) {
                if (p == null) {
                    continue;
                }
                ITypeBinding pd = p.getTypeDeclaration() == null ? p : p.getTypeDeclaration();
                if (!pd.isFromSource()) {
                    // 只遍历仓库内父类型：外部祖先（JDK / 三方库）不可能是图谱符号，也避免昂贵的类文件绑定解析
                    continue;
                }
                String q = erasureName(pd);
                if (q == null || !visited.add(q)) {
                    continue;
                }
                out.add(pd);
                collectSupers(pd, visited, out);
            }
        }

        /** 某个祖先类型按方法名建索引的声明方法（按祖先缓存，避免同一文件内每个方法重复解析）。 */
        private List<IMethodBinding> ancestorMethods(ITypeBinding sup, String supQ, String name) {
            Map<String, List<IMethodBinding>> byName = ancMethodCache.computeIfAbsent(supQ, k -> {
                Map<String, List<IMethodBinding>> m = new HashMap<>();
                IMethodBinding[] ms = sup.getDeclaredMethods();
                if (ms != null) {
                    for (IMethodBinding am : ms) {
                        if (am == null || am.isConstructor()) {
                            continue;
                        }
                        m.computeIfAbsent(am.getName(), x -> new ArrayList<>()).add(am);
                    }
                }
                return m;
            });
            return byName.getOrDefault(name, List.of());
        }

        private void collectOverrides(IMethodBinding mb, int line) {
            IMethodBinding decl = mb == null ? null : mb.getMethodDeclaration();
            if (decl == null || decl.isConstructor()) {
                return;
            }
            int mods = decl.getModifiers();
            if (Modifier.isStatic(mods) || Modifier.isPrivate(mods)) {
                return;
            }
            ITypeBinding ownerB = decl.getDeclaringClass();
            if (ownerB == null) {
                return;
            }
            ITypeBinding ownerDecl = ownerB.getTypeDeclaration() == null ? ownerB : ownerB.getTypeDeclaration();
            if (ownerDecl.isAnonymous() || ownerDecl.isLocal()) {
                return;
            }
            String ownerQ = erasureName(ownerDecl);
            if (ownerQ == null) {
                return;
            }
            List<ITypeBinding> supers = superCache.get(ownerQ);
            if (supers == null) {
                supers = new ArrayList<>();
                collectSupers(ownerDecl, new HashSet<>(), supers);
                superCache.put(ownerQ, supers);
            }
            if (supers.isEmpty()) {
                return;
            }
            List<String> implParams = paramSimples(decl);
            for (ITypeBinding sup : supers) {
                if (sup.isAnonymous() || sup.isLocal()) {
                    continue;
                }
                String supQ = erasureName(sup);
                if (supQ == null) {
                    continue;
                }
                for (IMethodBinding am : ancestorMethods(sup, supQ, decl.getName())) {
                    int amods = am.getModifiers();
                    if (Modifier.isStatic(amods) || Modifier.isPrivate(amods)) {
                        continue;
                    }
                    boolean overrides = false;
                    try {
                        overrides = decl.overrides(am) || decl.isSubsignature(am);
                    } catch (RuntimeException ignored) {
                        overrides = false;
                    }
                    if (!overrides) {
                        continue;
                    }
                    overrideOut.add(new OverrideFact(ownerQ, decl.getName(), implParams, supQ, am.getName(),
                            paramSimples(am), line));
                }
            }
        }

        @Override
        public boolean visit(MethodDeclaration node) {
            int ln = line(node.getStartPosition());
            if (extraFacts) {
                collectOverrides(node.resolveBinding(), ln);
            }
            if (node.getReturnType2() != null) {
                refType(node.getReturnType2(), ln);
            }
            refs(node.thrownExceptionTypes(), ln);
            if (node.typeParameters() != null) {
                for (Object tp : node.typeParameters()) {
                    if (tp instanceof TypeParameter t) {
                        refs(t.typeBounds(), ln);
                    }
                }
            }
            return true;
        }

        @Override
        public boolean visit(SingleVariableDeclaration node) {
            refType(node.getType(), line(node.getStartPosition()));
            return true;
        }

        @Override
        public boolean visit(VariableDeclarationStatement node) {
            refType(node.getType(), line(node.getStartPosition()));
            return true;
        }

        @Override
        public boolean visit(VariableDeclarationExpression node) {
            refType(node.getType(), line(node.getStartPosition()));
            return true;
        }

        @Override
        public boolean visit(CastExpression node) {
            refType(node.getType(), line(node.getStartPosition()));
            return true;
        }

        @Override
        public boolean visit(InstanceofExpression node) {
            refType(node.getRightOperand(), line(node.getStartPosition()));
            return true;
        }

        @Override
        public boolean visit(TypeLiteral node) {
            refType(node.getType(), line(node.getStartPosition()));
            return true;
        }

        @Override
        public boolean visit(ArrayCreation node) {
            refType(node.getType(), line(node.getStartPosition()));
            return true;
        }

        @Override
        public void postVisit(ASTNode node) {
            if (node instanceof TypeDeclaration || node instanceof EnumDeclaration || node instanceof RecordDeclaration) {
                owners.poll();
            }
        }

        @Override
        public boolean visit(TypeDeclaration node) {
            recordType(node.resolveBinding(), line(node.getStartPosition()), node.isInterface());
            pushOwner(node.resolveBinding());
            return true;
        }

        @Override
        public boolean visit(EnumDeclaration node) {
            recordType(node.resolveBinding(), line(node.getStartPosition()), false);
            pushOwner(node.resolveBinding());
            return true;
        }

        @Override
        public boolean visit(RecordDeclaration node) {
            recordType(node.resolveBinding(), line(node.getStartPosition()), false);
            pushOwner(node.resolveBinding());
            return true;
        }

        @Override
        public boolean visit(MethodInvocation node) {
            add(node.resolveMethodBinding(), line(node.getStartPosition()), node.getName().getIdentifier(),
                    node.arguments().size(), false);
            refs(node.typeArguments(), line(node.getStartPosition()));
            return true;
        }

        @Override
        public boolean visit(SuperMethodInvocation node) {
            add(node.resolveMethodBinding(), line(node.getStartPosition()), node.getName().getIdentifier(),
                    node.arguments().size(), false);
            refs(node.typeArguments(), line(node.getStartPosition()));
            return true;
        }

        @Override
        public boolean visit(ClassInstanceCreation node) {
            int ln = line(node.getStartPosition());
            add(node.resolveConstructorBinding(), ln, "<init>", node.arguments().size(), true);
            refType(node.getType(), ln);
            refs(node.typeArguments(), ln);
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
