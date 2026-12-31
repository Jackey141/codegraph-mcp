package com.codegraph.indexer;

import com.codegraph.indexer.ParsedFile.SolverCall;
import com.codegraph.util.Text;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ParserConfiguration.LanguageLevel;
import com.github.javaparser.ast.AccessSpecifier;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import com.github.javaparser.resolution.MethodUsage;
import com.github.javaparser.resolution.cache.Cache;
import com.github.javaparser.resolution.cache.CacheStats;
import com.github.javaparser.resolution.declarations.ResolvedConstructorDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.model.SymbolReference;
import com.github.javaparser.resolution.types.ResolvedReferenceType;
import com.github.javaparser.resolution.types.ResolvedType;
import com.github.javaparser.symbolsolver.JavaSymbolSolver;
import com.github.javaparser.symbolsolver.cache.InMemoryCache;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ClassLoaderTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.CombinedTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.JarTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.JavaParserTypeSolver;
import com.github.javaparser.symbolsolver.resolution.typesolvers.ReflectionTypeSolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Symbol Solver 上下文（P1 精度层）。
 *
 * <p>类型求解器组成（顺序即优先级）：
 * <ol>
 *   <li><b>源码根</b>：根据仓库里每个 .java 的 {@code package} 声明反推源码根（兼容 src/main/java、src/test/java、自定义布局），
 *       每个根一个 {@link JavaParserTypeSolver}；仓库内类型优先解析到源码声明。</li>
 *   <li><b>classpath 条目</b>：{@code --classpath} 显式传入的 jar/目录 + 仓库内自动发现的 lib/*.jar、target/classes 等。
 *       外部依赖只用于让链式调用/继承关系可解析，不产生内部边。</li>
 *   <li><b>JDK</b>：{@link ReflectionTypeSolver}(jreOnly) —— 只反射 JDK 类，不把本进程 classpath 上的工具类当仓库类型。</li>
 * </ol>
 *
 * <p>解析结果只做「对/错」判定与目标定位，不在此决定证据层级：由 {@link CallResolver} 按
 * 「目标符号是否在图谱内」决定 EXACT / 忽略（外部调用）/ 未解析。
 */
public final class SolverContext {

    private static final Logger log = LoggerFactory.getLogger(SolverContext.class);
    private static final Pattern PACKAGE = Pattern.compile(
            "^\\s*package\\s+([A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*)\\s*;");
    /** 顶层类型声明：读到它仍未发现 package 即视为默认包，避免无 package 的文件被整文件扫描。 */
    private static final Pattern TYPE_DECL = Pattern.compile(
            "^\\s*(?:(?:public|protected|private|abstract|final|static|sealed|non-sealed|strictfp)\\s+)*"
                    + "(?:class|interface|enum|record|@interface)\\b");
    /** 扫描 package 声明的字符预算（防异常超长文件）；正常文件读到 package/类型声明即停止。 */
    private static final int MAX_HEADER_CHARS = 1_000_000;
    /** 反推源码根的安全上限（JDT 完整接管会使用全部根，Solver 另受 {@link #MAX_SOLVER_ROOTS} 限制）。 */
    private static final int MAX_DETECTED_ROOTS = 1024;
    /** Symbol Solver 的源码根上限：每个根一个 JavaParserTypeSolver，过多会显著增加初始化与内存开销。 */
    private static final int MAX_SOLVER_ROOTS = 128;
    /** 自动发现的 classpath jar 上限（与 {@link ClasspathInference#MAX_JARS} 对齐，避免推断出 400 个却被截断到 64）。 */
    private static final int MAX_AUTO_CLASSPATH = 400;

    private final JavaSymbolSolver symbolSolver;
    private final List<Path> sourceRoots;
    private final List<String> classpathEntries;
    private final String summary;

    private SolverContext(JavaSymbolSolver symbolSolver, List<Path> sourceRoots, List<String> classpathEntries) {
        this.symbolSolver = symbolSolver;
        this.sourceRoots = List.copyOf(sourceRoots);
        this.classpathEntries = List.copyOf(classpathEntries);
        this.summary = "sourceRoots=" + this.sourceRoots.size() + ", classpath=" + this.classpathEntries.size();
    }

    public JavaSymbolSolver symbolSolver() {
        return symbolSolver;
    }

    public List<Path> sourceRoots() {
        return sourceRoots;
    }

    public List<String> classpathEntries() {
        return classpathEntries;
    }

    public String summary() {
        return summary;
    }

    // ------------------------------------------------------------------ 构建

    /**
     * v0.8.0：索引输入（源码根 + classpath 条目），不构建 JavaSymbolSolver。
     * JDT 完整接管（无 Lombok 的 {@code --resolver jdt}）只需这些输入即可初始化 {@link JdtResolver}，
     * 不必承担 JavaParser Symbol Solver 的初始化成本。
     */
    public record Inputs(List<Path> sourceRoots, List<Path> jars, List<Path> classDirs, List<String> classpathEntries) {
    }

    /**
     * 为仓库准备输入：源码根、classpath jar / 目录与展示用条目列表。
     * 与 {@link #create} 共用同一套发现逻辑（{@code --classpath} + 仓库内 lib/target + pom/gradle 推断）。
     */
    public static Inputs prepareInputs(Path repoRoot, List<Path> javaFiles, List<Path> extraClasspath) {
        Path root = repoRoot.toAbsolutePath().normalize();
        List<Path> roots = detectSourceRoots(javaFiles);
        LinkedHashSet<Path> jars = new LinkedHashSet<>();
        LinkedHashSet<Path> classDirs = new LinkedHashSet<>();
        if (extraClasspath != null) {
            for (Path p : extraClasspath) {
                addClasspathEntry(p, jars, classDirs);
            }
        }
        detectRepoClasspath(root, jars, classDirs);
        // Maven/Gradle 直接依赖 → 本地仓库 jar（尽力而为；--classpath 仍可追加）
        List<Path> inferred = ClasspathInference.infer(root);
        int inferredAdded = 0;
        for (Path jar : inferred) {
            if (jars.size() >= MAX_AUTO_CLASSPATH) {
                log.warn("classpath 条目已达上限 {}，忽略剩余 {} 个推断 jar；其余请用 --classpath 显式指定",
                        MAX_AUTO_CLASSPATH, inferred.size() - inferredAdded);
                break;
            }
            if (jars.add(jar)) {
                inferredAdded++;
            }
        }
        List<String> entries = new ArrayList<>();
        for (Path j : jars) {
            entries.add(display(j));
        }
        for (Path d : classDirs) {
            entries.add(display(d));
        }
        return new Inputs(List.copyOf(roots), List.copyOf(jars), List.copyOf(classDirs), List.copyOf(entries));
    }

    /** 按已准备的输入构建 Solver 上下文（构建 JavaSymbolSolver 与各类 TypeSolver）。 */
    public static SolverContext fromInputs(Inputs inputs) {
        List<Path> allRoots = inputs.sourceRoots();
        List<Path> roots = allRoots;
        if (allRoots.size() > MAX_SOLVER_ROOTS) {
            roots = allRoots.subList(0, MAX_SOLVER_ROOTS);
            log.warn("源码根共 {} 个，Symbol Solver 仅使用前 {} 个（--resolver jdt 完整接管不受此上限限制）",
                    allRoots.size(), MAX_SOLVER_ROOTS);
        }
        List<Path> jarList = inputs.jars();
        List<Path> classDirList = inputs.classDirs();
        List<String> entries = inputs.classpathEntries();
        ParserConfiguration sourceCfg = new ParserConfiguration().setLanguageLevel(LanguageLevel.JAVA_21);
        JavaParser sourceParser = new JavaParser(sourceCfg);
        CombinedTypeSolver combined = new CombinedTypeSolver();
        for (Path r : roots) {
            try {
                // Lombok 感知缓存：类型求解器解析源码后立即合成 Lombok 成员（getter/setter/构造器/builder/log），
                // 这样 Solver 也能解析对 Lombok 生成成员的调用
                combined.add(new JavaParserTypeSolver(r, sourceParser,
                        new LombokCuCache(), new LombokCuListCache(),
                        InMemoryCache.<String, SymbolReference<ResolvedReferenceTypeDeclaration>>create()));
            } catch (RuntimeException e) {
                log.warn("忽略无法作为源码根的目录: {} ({})", r, e.toString());
            }
        }
        for (Path jar : jarList) {
            try {
                combined.add(new JarTypeSolver(jar));
            } catch (IOException | RuntimeException e) {
                log.warn("忽略无法读取的 classpath jar: {} ({})", jar, e.toString());
            }
        }
        if (!classDirList.isEmpty()) {
            List<URL> urls = new ArrayList<>();
            for (Path d : classDirList) {
                try {
                    urls.add(d.toUri().toURL());
                } catch (Exception e) {
                    log.warn("忽略无法作为 classpath 的目录: {} ({})", d, e.toString());
                }
            }
            if (!urls.isEmpty()) {
                URLClassLoader cl = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
                combined.add(new ClassLoaderTypeSolver(cl));
            }
        }
        combined.add(new ReflectionTypeSolver(true)); // 仅 JDK
        return new SolverContext(new JavaSymbolSolver(combined), roots, entries);
    }

    /**
     * 为仓库构建 Solver 上下文。
     *
     * @param repoRoot      仓库根（绝对路径）
     * @param javaFiles     仓库内待索引的 .java 文件（用于反推源码根）
     * @param extraClasspath 额外 classpath 条目（jar 或目录，可为空）
     */
    public static SolverContext create(Path repoRoot, List<Path> javaFiles, List<Path> extraClasspath) {
        return fromInputs(prepareInputs(repoRoot, javaFiles, extraClasspath));
    }

    private static void addClasspathEntry(Path p, LinkedHashSet<Path> jars, LinkedHashSet<Path> classDirs) {
        if (p == null) {
            return;
        }
        Path abs = p.toAbsolutePath().normalize();
        if (Files.isDirectory(abs)) {
            classDirs.add(abs);
            // 目录下若直接放 jar（常见于 lib 目录被当作 classpath 传入），一并加入；显式 --classpath 不受自动推断上限约束
            collectJars(abs, 1, jars, Integer.MAX_VALUE);
        } else if (Files.isRegularFile(abs) && abs.getFileName().toString().toLowerCase().endsWith(".jar")) {
            jars.add(abs);
        } else if (Files.isRegularFile(abs)) {
            log.warn("忽略非 jar 文件的 classpath 条目: {}", abs);
        } else {
            log.warn("忽略不存在的 classpath 条目: {}", abs);
        }
    }

    /** 自动发现仓库自带依赖：lib/、libs/ 下的 jar；target/classes、build/classes/java/* 等编译产物目录。 */
    private static void detectRepoClasspath(Path root, LinkedHashSet<Path> jars, LinkedHashSet<Path> classDirs) {
        boolean truncated = false;
        for (String lib : List.of("lib", "libs", "local-lib")) {
            Path dir = root.resolve(lib);
            if (Files.isDirectory(dir)) {
                truncated |= collectJars(dir, 3, jars, MAX_AUTO_CLASSPATH);
            }
        }
        for (String rel : List.of("target/classes", "build/classes/java/main", "build/classes/java/test")) {
            Path dir = root.resolve(rel);
            if (Files.isDirectory(dir)) {
                classDirs.add(dir);
            }
        }
        if (truncated) {
            log.warn("仓库 lib 下 jar 超过上限 {}，仅取前 {} 个；其余请用 --classpath 显式指定",
                    MAX_AUTO_CLASSPATH, MAX_AUTO_CLASSPATH);
        }
    }

    /**
     * 收集目录下的 jar（按路径排序，受 {@code limit} 总量约束）；返回是否因达到上限而截断。
     * 上限按「总集合大小」而不是每个目录各取 limit，避免多个 lib 目录/显式条目叠加后超出上限却只告警不截断。
     */
    private static boolean collectJars(Path dir, int maxDepth, LinkedHashSet<Path> out, int limit) {
        if (out.size() >= limit) {
            return true;
        }
        boolean[] truncated = {false};
        try (Stream<Path> s = Files.walk(dir, maxDepth)) {
            s.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".jar"))
                    .sorted()
                    .forEach(p -> {
                        if (out.size() >= limit) {
                            truncated[0] = true;
                        } else {
                            out.add(p.toAbsolutePath().normalize());
                        }
                    });
        } catch (IOException | RuntimeException e) {
            log.debug("扫描 classpath jar 失败 {}: {}", dir, e.toString());
        }
        return truncated[0];
    }

    /** 由 .java 文件的 package 声明反推源码根（去掉包路径后的目录）。 */
    static List<Path> detectSourceRoots(List<Path> javaFiles) {
        LinkedHashSet<Path> roots = new LinkedHashSet<>();
        if (javaFiles == null) {
            return List.of();
        }
        for (Path f : javaFiles) {
            String pkg = readPackage(f);
            int depth = pkg.isEmpty() ? 0 : pkg.split("\\.").length;
            Path p = f.toAbsolutePath().normalize().getParent();
            for (int i = 0; i < depth && p != null; i++) {
                p = p.getParent();
            }
            if (p != null && Files.isDirectory(p)) {
                roots.add(p);
                if (roots.size() >= MAX_DETECTED_ROOTS) {
                    log.warn("源码根超过 {} 个，仅使用前 {} 个", MAX_DETECTED_ROOTS, MAX_DETECTED_ROOTS);
                    break;
                }
            }
        }
        return new ArrayList<>(roots);
    }

    /**
     * 读取 .java 文件的 package 声明：按行流式扫描并剥离注释，不设 4KB 头部上限
     * （长版权/生成注释后的 package 曾读不到 → 源码根误判为包目录，导致 Solver/JDT 类型解析失败）。
     *
     * <p>v0.8.35：改用 {@link Text#read} 统一编码回退（UTF-8→GBK）并剥离 BOM——此前固定 UTF-8 读取，
     * GBK 源码里只要注释/字符串含中文就会抛 MalformedInputException 被吞成空串，package 丢失导致源码根误判。
     */
    static String readPackage(Path file) {
        try {
            String text = Text.stripBom(Text.read(file));
            boolean inBlock = false;
            int scanned = 0;
            int pos = 0;
            while (pos <= text.length() && scanned < MAX_HEADER_CHARS) {
                int nl = text.indexOf('\n', pos);
                String line;
                if (nl < 0) {
                    line = text.substring(pos);
                    pos = text.length() + 1;
                } else {
                    line = text.substring(pos, nl);
                    pos = nl + 1;
                }
                if (line.endsWith("\r")) {
                    line = line.substring(0, line.length() - 1);
                }
                scanned += line.length() + 1;
                StringBuilder clean = new StringBuilder(line.length());
                int i = 0;
                while (i < line.length()) {
                    if (inBlock) {
                        int end = line.indexOf("*/", i);
                        if (end < 0) {
                            i = line.length();
                        } else {
                            inBlock = false;
                            i = end + 2;
                        }
                    } else {
                        int b = line.indexOf("/*", i);
                        int c = line.indexOf("//", i);
                        if (c >= 0 && (b < 0 || c < b)) {
                            clean.append(line, i, c);
                            break;
                        }
                        if (b >= 0) {
                            clean.append(line, i, b);
                            inBlock = true;
                            i = b + 2;
                        } else {
                            clean.append(line, i, line.length());
                            break;
                        }
                    }
                }
                String s = clean.toString();
                Matcher m = PACKAGE.matcher(s);
                if (m.find()) {
                    return m.group(1);
                }
                if (TYPE_DECL.matcher(s).find()) {
                    return "";
                }
            }
        } catch (IOException | RuntimeException e) {
            return "";
        }
        return "";
    }

    private static String display(Path p) {
        return p.toString().replace('\\', '/');
    }

    // ------------------------------------------------------------------ 调用点解析

    /** 方法调用 {@code recv.m(args)} 的声明级解析。 */
    public SolverCall resolveCall(MethodCallExpr call) {
        try {
            ResolvedMethodDeclaration decl = call.resolve();
            return SolverCall.resolved(methodKeyOf(decl), typeKeyOf(decl.declaringType()));
        } catch (Throwable t) {
            return SolverCall.failed(brief(t));
        }
    }

    /** 构造调用 {@code new Foo(args)}（含匿名类）。 */
    public SolverCall resolveCreation(ObjectCreationExpr oc) {
        try {
            ResolvedConstructorDeclaration decl = oc.resolve();
            return SolverCall.resolved(constructorKeyOf(decl), typeKeyOf(decl.declaringType()));
        } catch (Throwable t) {
            // 匿名类 / 构造器解析失败但类型可解析：至少确认构造目标类型
            try {
                ResolvedTypeName tn = resolveTypeName(oc.getType());
                if (tn.resolved()) {
                    return SolverCall.typeOnly(tn.qualifiedName());
                }
            } catch (Throwable ignored) {
                // fall through
            }
            return SolverCall.failed(brief(t));
        }
    }

    /** 方法引用 {@code Foo::bar} 或 {@code Foo::new}。 */
    public SolverCall resolveMethodReference(MethodReferenceExpr mr) {
        try {
            if ("new".equals(mr.getIdentifier())) {
                ResolvedConstructorDeclaration cd = mr.resolveInvokedConstructor();
                return SolverCall.resolved(constructorKeyOf(cd), typeKeyOf(cd.declaringType()));
            }
            ResolvedMethodDeclaration md = mr.resolve();
            return SolverCall.resolved(methodKeyOf(md), typeKeyOf(md.declaringType()));
        } catch (Throwable t) {
            return SolverCall.failed(brief(t));
        }
    }

    /** 显式 {@code this(...)} / {@code super(...)} 构造器调用。 */
    public SolverCall resolveExplicitConstructor(ExplicitConstructorInvocationStmt ec) {
        try {
            ResolvedConstructorDeclaration cd = ec.resolve();
            return SolverCall.resolved(constructorKeyOf(cd), typeKeyOf(cd.declaringType()));
        } catch (Throwable t) {
            return SolverCall.failed(brief(t));
        }
    }

    /** 类型引用（extends/implements/字段/参数/返回值/局部变量/泛型实参等）。 */
    public ResolvedTypeName resolveTypeName(Type type) {
        try {
            ResolvedType rt = type.resolve();
            if (rt.isReferenceType()) {
                Optional<ResolvedReferenceTypeDeclaration> d = rt.asReferenceType().getTypeDeclaration();
                if (d.isPresent()) {
                    return new ResolvedTypeName(true, typeKeyOf(d.get()));
                }
            }
        } catch (Throwable ignored) {
            // 无法解析（外部依赖缺失、类型变量、语法边界）→ 由调用方决定回退
        }
        return ResolvedTypeName.UNRESOLVED;
    }

    public record ResolvedTypeName(boolean resolved, String qualifiedName) {
        static final ResolvedTypeName UNRESOLVED = new ResolvedTypeName(false, null);
    }

    // ------------------------------------------------------------------ 覆写关系（P1-2 分发边）

    /** 方法覆写事实：{@code implKey}（当前类型的方法）覆写了 {@code overriddenKey}（祖先类型 {@code ancestorTypeKey} 中的方法）。 */
    public record OverrideRef(String implKey, String overriddenKey, String ancestorTypeKey, int line) {
    }

    /**
     * 解析一个方法覆写/实现了哪些祖先方法（含接口与父类，经泛型类型参数替换）。
     * 无法解析时返回空列表（调用方按「没有声明级覆写事实」处理，不伪造边）。
     */
    public List<OverrideRef> resolveOverrides(MethodDeclaration md, String implKey, int line) {
        if (md == null || md.isStatic() || md.isPrivate()) {
            return List.of();
        }
        List<OverrideRef> out = new ArrayList<>();
        try {
            ResolvedMethodDeclaration rmd = md.resolve();
            ResolvedReferenceTypeDeclaration rtd = rmd.declaringType();
            if (rtd == null) {
                return List.of();
            }
            int n = rmd.getNumberOfParams();
            for (ResolvedReferenceType anc : rtd.getAllAncestors()) {
                try {
                    Optional<ResolvedReferenceTypeDeclaration> ad = anc.getTypeDeclaration();
                    if (ad.isEmpty()) {
                        continue;
                    }
                    String ancKey = typeKeyOf(ad.get());
                    for (MethodUsage mu : anc.getDeclaredMethods()) {
                        try {
                            if (!mu.getName().equals(rmd.getName()) || mu.getNoParams() != n) {
                                continue;
                            }
                            ResolvedMethodDeclaration mdecl = mu.getDeclaration();
                            if (mdecl.isStatic() || mdecl.accessSpecifier() == AccessSpecifier.PRIVATE) {
                                continue;
                            }
                            if (paramsMatch(rmd, mu, n)) {
                                out.add(new OverrideRef(implKey, methodKeyOf(mdecl), ancKey, line));
                            }
                        } catch (Throwable ignored) {
                            // 单个候选方法解析失败不影响其他祖先
                        }
                    }
                } catch (Throwable ignored) {
                    // 单个祖先（缺少依赖/损坏源码）解析失败时跳过
                }
            }
        } catch (Throwable ignored) {
            // 方法本身无法解析（缺少依赖等）→ 无声明级覆写事实
        }
        return out;
    }

    private static boolean paramsMatch(ResolvedMethodDeclaration impl, MethodUsage ancestor, int n) {
        for (int i = 0; i < n; i++) {
            String a;
            String b;
            try {
                a = ancestor.getParamType(i).describe();
                b = impl.getParam(i).getType().describe();
            } catch (Throwable t) {
                return false;
            }
            String na = normalizeType(a);
            String nb = normalizeType(b);
            if (!na.equals(nb)) {
                return false;
            }
        }
        return true;
    }

    /** 类型文本归一：去空白、数组统一、基本类型不变（describe 的 FQN 两侧一致，无需拆分）。 */
    private static String normalizeType(String t) {
        if (t == null) {
            return "";
        }
        return t.replaceAll("\\s+", "").replace("$", ".");
    }

    // ------------------------------------------------------------------ key 计算

    /** 解析出的类型声明的 key：源码声明走 AST 规则（与索引器一致），反射/JAR 用全限定名。 */
    String typeKeyOf(ResolvedReferenceTypeDeclaration decl) {
        if (decl == null) {
            return null;
        }
        try {
            Optional<TypeDeclaration> td = decl.toAst(TypeDeclaration.class);
            if (td.isPresent()) {
                return SymbolKeys.typeKey(td.get());
            }
        } catch (Throwable ignored) {
            // 反射声明没有 AST
        }
        return decl.getQualifiedName();
    }

    String methodKeyOf(ResolvedMethodDeclaration decl) {
        try {
            Optional<MethodDeclaration> md = decl.toAst(MethodDeclaration.class);
            if (md.isPresent()) {
                return SymbolKeys.methodKey(md.get());
            }
        } catch (Throwable ignored) {
            // 反射/合成方法没有 AST
        }
        return synthKey(decl.declaringType(), decl.getName(), decl);
    }

    String constructorKeyOf(ResolvedConstructorDeclaration decl) {
        try {
            Optional<ConstructorDeclaration> cd = decl.toAst(ConstructorDeclaration.class);
            if (cd.isPresent()) {
                return SymbolKeys.constructorKey(cd.get());
            }
        } catch (Throwable ignored) {
            // 反射/合成构造器没有 AST
        }
        return synthKey(decl.declaringType(), "<init>", decl);
    }

    /** 反射声明没有 AST 时的合成 key：{@code owner#name(SimpleParam,...)}。 */
    private String synthKey(ResolvedReferenceTypeDeclaration owner, String name,
                            com.github.javaparser.resolution.declarations.ResolvedMethodLikeDeclaration decl) {
        String ownerKey = owner == null ? "" : owner.getQualifiedName();
        StringBuilder sb = new StringBuilder(ownerKey).append('#').append(name).append('(');
        int n = decl.getNumberOfParams();
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                sb.append(',');
            }
            String typeText;
            try {
                typeText = decl.getParam(i).getType().describe();
            } catch (Throwable t) {
                typeText = "Object";
            }
            sb.append(SymbolKeys.normalizeResolvedTypeText(typeText));
        }
        sb.append(')');
        return sb.toString();
    }

    private static String brief(Throwable t) {
        String msg = t.getMessage();
        String head = msg == null ? "" : msg.replaceAll("\\s+", " ").trim();
        if (head.length() > 140) {
            head = head.substring(0, 140) + "…";
        }
        return head.isEmpty() ? t.getClass().getSimpleName() : t.getClass().getSimpleName() + ": " + head;
    }

    @Override
    public String toString() {
        return "SolverContext(" + summary + ")";
    }

    /** Cache<Path, Optional<CompilationUnit>> 包装：解析出的 CompilationUnit 先做 Lombok 成员合成再缓存。 */
    private static final class LombokCuCache implements Cache<Path, Optional<CompilationUnit>> {
        private final InMemoryCache<Path, Optional<CompilationUnit>> inner = InMemoryCache.create();

        private static Optional<CompilationUnit> transform(Optional<CompilationUnit> cu) {
            cu.ifPresent(LombokSupport::apply);
            return cu;
        }

        @Override
        public void put(Path key, Optional<CompilationUnit> value) {
            inner.put(key, transform(value));
        }

        @Override
        public Optional<Optional<CompilationUnit>> get(Path key) {
            Optional<Optional<CompilationUnit>> v = inner.get(key);
            v.ifPresent(LombokCuCache::transform);
            return v;
        }

        @Override
        public void remove(Path key) {
            inner.remove(key);
        }

        @Override
        public void removeAll() {
            inner.removeAll();
        }

        @Override
        public boolean contains(Path key) {
            return inner.contains(key);
        }

        @Override
        public long size() {
            return inner.size();
        }

        @Override
        public boolean isEmpty() {
            return inner.isEmpty();
        }

        @Override
        public CacheStats stats() {
            return inner.stats();
        }
    }

    /** Cache<Path, List<CompilationUnit>> 包装（package-info 等一次多 CU 的缓存路径）。 */
    private static final class LombokCuListCache implements Cache<Path, List<CompilationUnit>> {
        private final InMemoryCache<Path, List<CompilationUnit>> inner = InMemoryCache.create();

        private static List<CompilationUnit> transform(List<CompilationUnit> cus) {
            if (cus != null) {
                for (CompilationUnit cu : cus) {
                    LombokSupport.apply(cu);
                }
            }
            return cus;
        }

        @Override
        public void put(Path key, List<CompilationUnit> value) {
            inner.put(key, transform(value));
        }

        @Override
        public Optional<List<CompilationUnit>> get(Path key) {
            Optional<List<CompilationUnit>> v = inner.get(key);
            v.ifPresent(LombokCuListCache::transform);
            return v;
        }

        @Override
        public void remove(Path key) {
            inner.remove(key);
        }

        @Override
        public void removeAll() {
            inner.removeAll();
        }

        @Override
        public boolean contains(Path key) {
            return inner.contains(key);
        }

        @Override
        public long size() {
            return inner.size();
        }

        @Override
        public boolean isEmpty() {
            return inner.isEmpty();
        }

        @Override
        public CacheStats stats() {
            return inner.stats();
        }
    }
}
