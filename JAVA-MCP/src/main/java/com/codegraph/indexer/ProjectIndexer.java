package com.codegraph.indexer;

import com.codegraph.graph.Database;
import com.codegraph.graph.FileRecord;
import com.codegraph.graph.GraphStore;
import com.codegraph.graph.IndexLock;
import com.codegraph.graph.Schema;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.IndexResult;
import com.codegraph.model.Symbol;
import com.codegraph.model.UnresolvedRef;
import com.codegraph.util.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 项目索引器：扫描 → 哈希比对（增量）→ 解析变更文件 → 写入符号 → 解析类型/调用边与未解析引用 → 清理悬空边 → 写元数据。
 *
 * <p>增量语义：内容哈希未变的文件不重新解析，其符号、边与未解析引用保留；变更文件整体替换其符号、边与未解析引用；
 * 已删除的文件连同其符号、边、未解析引用一并移除，最后全局清理悬空边。
 *
 * <p>元数据（meta）：repo_root、last_indexed_at（epoch ms）、indexed_at（ISO-8601）、schema_version、
 * resolver_mode（fast|auto|solver，见 {@link ResolverMode}）、git_commit、git_dirty（非 git 仓库记空串）。
 *
 * <p>解析模式：默认 {@code auto}（Symbol Solver + 失败回退 fast）；显式传入 {@link ResolverMode#FAST} 走纯 AST 启发式。
 * 若本次请求的解析模式与库中已记录的不一致，自动按全量重建（否则新旧边口径混杂）。
 */
public final class ProjectIndexer {

    private static final Logger log = LoggerFactory.getLogger(ProjectIndexer.class);

    public static final String META_REPO_ROOT = "repo_root";
    public static final String META_LAST_INDEXED_AT = "last_indexed_at";
    public static final String META_INDEXED_AT = "indexed_at";
    public static final String META_SCHEMA_VERSION = "schema_version";
    public static final String META_RESOLVER_MODE = "resolver_mode";
    public static final String META_GIT_COMMIT = "git_commit";
    public static final String META_GIT_DIRTY = "git_dirty";
    /** SCIP 精确模式使用的索引文件路径（绝对路径，便于增量同步时复用）。 */
    public static final String META_SCIP_FILE = "scip_file";

    public static final String RESOLVER_MODE_FAST = "fast";

    /** 默认行为：不指定模式时按 auto（Symbol Solver + fast 兜底）索引。 */
    public IndexResult index(Path repoRoot, Path dbPath, boolean full) throws IOException {
        return index(repoRoot, dbPath, full, null, List.of(), null);
    }

    /**
     * @param requestedMode 解析模式；{@code null} 表示 auto
     * @param classpath     额外 classpath 条目（jar 或 classes 目录；可为空）
     */
    public IndexResult index(Path repoRoot, Path dbPath, boolean full, ResolverMode requestedMode,
                             List<Path> classpath) throws IOException {
        return index(repoRoot, dbPath, full, requestedMode, classpath, null);
    }

    /**
     * @param scipFile SCIP 精确模式（{@code --resolver scip}）的索引文件；null 时取库中记录或 {@code <repo>/index.scip}
     */
    public IndexResult index(Path repoRoot, Path dbPath, boolean full, ResolverMode requestedMode,
                             List<Path> classpath, Path scipFile) throws IOException {
        long t0 = System.currentTimeMillis();
        Path root = repoRoot.toAbsolutePath().normalize();
        Path dbFile = dbPath.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IllegalArgumentException("仓库目录不存在: " + root);
        }
        // 单写者锁：同一图谱库同一时间只允许一个索引写入者（等待默认 5 秒，超时礼貌拒绝）；进程崩溃由 OS 释放
        try (IndexLock ignoredLock = IndexLock.acquire(dbFile, IndexLock.defaultWaitMs());
             Database db = Database.open(dbFile)) {
            GraphStore store = new GraphStore(db);
            ResolverMode mode = requestedMode != null ? requestedMode : ResolverMode.AUTO;
            String storedMode = store.getMeta(META_RESOLVER_MODE).orElse(null);
            if (!full && storedMode != null && !storedMode.equals(mode.id())) {
                log.info("解析模式变化 {} -> {}，自动全量重建图谱", storedMode, mode.id());
                full = true;
            }
            // SCIP 精确模式的索引文件：显式 --scip > 库中记录（增量/同步）> <repo>/index.scip
            Path scipPath = null;
            if (mode == ResolverMode.SCIP) {
                if (scipFile != null) {
                    scipPath = scipFile.toAbsolutePath().normalize();
                } else {
                    String stored = full ? null : store.getMeta(META_SCIP_FILE).orElse(null);
                    scipPath = stored != null && !stored.isBlank()
                            ? Paths.get(stored).toAbsolutePath().normalize()
                            : root.resolve("index.scip");
                }
            }
            if (full) {
                store.clearAll();
            }
            Map<String, FileRecord> existing = full ? Map.of() : store.loadFiles();
            List<Path> files = SourceScanner.scan(root);

            Set<String> seen = new HashSet<>();
            List<Pending> changed = new ArrayList<>();
            int unchanged = 0;
            for (Path f : files) {
                String rel = root.relativize(f).toString().replace('\\', '/');
                seen.add(rel);
                byte[] bytes = Files.readAllBytes(f);
                String hash = Text.sha256Hex(bytes);
                long mtime = Files.getLastModifiedTime(f).toMillis();
                FileRecord old = existing.get(rel);
                if (old != null && old.contentHash().equals(hash)) {
                    unchanged++;
                    continue;
                }
                changed.add(new Pending(rel, f, hash, bytes.length, mtime));
            }

            int removed = 0;
            for (String p : existing.keySet()) {
                if (!seen.contains(p)) {
                    store.deleteFile(p);
                    removed++;
                }
            }

            JavaFileAnalyzer analyzer = new JavaFileAnalyzer();
            ResolverMode effectiveMode = mode;
            SolverContext solver = null;
            PreciseResolver precise = null;
            Map<String, Object> preciseInfo = new LinkedHashMap<>();
            if (mode != ResolverMode.FAST) {
                try {
                    solver = SolverContext.create(root, files, classpath);
                    log.info("Symbol Solver 已启用（{}）", solver.summary());
                } catch (Throwable t) {
                    // 缺少 symbol-solver 依赖 / 初始化异常：solver（严格模式）直接失败；其余模式回退
                    if (mode == ResolverMode.SOLVER) {
                        throw new IllegalStateException("无法启用 Symbol Solver（--resolver=solver）: " + t, t);
                    }
                    log.warn("Symbol Solver 初始化失败，回退解析: {}", t.toString());
                    effectiveMode = mode == ResolverMode.AUTO ? ResolverMode.FAST : ResolverMode.AUTO;
                }
            }
            // JDT 初始化先于分析器创建：JDT 生效时分析阶段跳过逐调用点的 Solver 解析（调用关系由 JDT 绑定事实给出）
            if (mode == ResolverMode.JDT) {
                if (solver == null) {
                    // Solver 上下文不可用（拿不到源码根 / classpath）→ 回退 auto/fast
                    effectiveMode = ResolverMode.FAST;
                    preciseInfo.put("fallback", "jdt-unavailable: solver context missing");
                    log.warn("JDT 模式缺少 Solver 上下文，回退 fast 解析");
                } else {
                    try {
                        precise = JdtResolver.create(root, solver.sourceRoots(), solver.classpathEntries());
                        effectiveMode = ResolverMode.JDT;
                        log.info("JDT 绑定解析已启用（sourceRoots={}, classpath={}）",
                                solver.sourceRoots().size(), solver.classpathEntries().size());
                    } catch (Throwable t) {
                        log.warn("JDT 初始化失败，回退 auto 解析: {}", t.toString());
                        effectiveMode = ResolverMode.AUTO;
                        preciseInfo.put("fallback", "jdt-unavailable: " + t);
                    }
                }
            }
            if (mode != ResolverMode.FAST) {
                boolean jdtActive = precise != null && effectiveMode == ResolverMode.JDT;
                // JDT 生效且仓库不用 Lombok 时跳过逐调用点的 Solver 解析（JDT 绑定事实覆盖调用关系，省一半耗时）；
                // 用 Lombok 的仓库保留 Solver 兜底：JDT 没有注解处理，看不到 builder/getter 等合成成员
                boolean resolveCallsWithSolver = !jdtActive || LombokSupport.usesLombok(root, files);
                analyzer = new JavaFileAnalyzer(solver, resolveCallsWithSolver);
            }
            List<ParsedFile> parsed = new ArrayList<>();
            int parseFailures = 0;
            for (Pending p : changed) {
                try {
                    ParsedFile pf = analyzer.analyze(root, p.path);
                    int lines = Text.countLines(Text.read(p.path));
                    store.replaceFileAndSymbols(
                            new FileRecord(p.rel, pf.packageName(), p.hash, p.size, lines, pf.testFile(), p.mtime),
                            pf.symbols());
                    store.replaceAnnotations(p.rel, pf.annotations());
                    parsed.add(pf);
                } catch (ParseFailureException e) {
                    parseFailures++;
                    log.warn("解析失败 {}: {}", p.rel, e.getMessage());
                    // 记录哈希避免每次重试；后续文件修正后哈希变化会重新解析
                    store.upsertFileOnly(new FileRecord(p.rel, "", p.hash, p.size, 0, false, p.mtime));
                }
            }

            // 全量符号索引（DB 中全部 + 新增），以及已有 EXTENDS 关系
            SymbolIndex index = new SymbolIndex();
            for (Symbol s : store.allSymbols()) {
                index.add(s);
            }
            for (Edge e : store.edgesByKind(EdgeKind.EXTENDS)) {
                index.addSuper(e.srcKey(), e.dstKey());
            }

            // P2 SCIP 精确模式：导入 index.scip（文件缺失/损坏 → warning + 回退 auto/fast，不失败）
            if (mode == ResolverMode.SCIP) {
                try {
                    precise = ScipResolver.parse(scipPath);
                    effectiveMode = ResolverMode.SCIP;
                    store.setMeta(META_SCIP_FILE, scipPath.toString().replace('\\', '/'));
                    log.info("SCIP 索引已导入 {}（{}）", scipPath, precise.summary());
                } catch (Throwable t) {
                    log.warn("SCIP 文件不可用（{}），回退解析: {}", scipPath, t.toString());
                    effectiveMode = solver != null ? ResolverMode.AUTO : ResolverMode.FAST;
                    precise = null;
                    preciseInfo.put("fallback", "scip-unavailable: " + t);
                }
            }
            // 精确层存在时：jdt 允许 Solver→fast 兜底（auto 语义），scip 在缺事实处只回退 Solver（严格，避免启发式边）
            ResolverMode callMode = precise == null ? effectiveMode
                    : (effectiveMode == ResolverMode.SCIP ? ResolverMode.SOLVER : ResolverMode.AUTO);

            // 第一遍：类型级边（继承关系要先进入索引，后续调用才能沿父类链解析）
            Map<ParsedFile, List<Edge>> typeEdgesByFile = new LinkedHashMap<>();
            Map<ParsedFile, List<UnresolvedRef>> unresolvedByFile = new LinkedHashMap<>();
            for (ParsedFile pf : parsed) {
                List<UnresolvedRef> unresolved = new ArrayList<>();
                List<Edge> typeEdges = CallResolver.resolveTypeEdges(pf, index, unresolved);
                for (Edge e : typeEdges) {
                    if (e.kind() == EdgeKind.EXTENDS) {
                        index.addSuper(e.srcKey(), e.dstKey());
                    }
                }
                typeEdgesByFile.put(pf, typeEdges);
                unresolvedByFile.put(pf, unresolved);
            }

            // 精确层批量预解析（JDT 用 createASTs 一次建环境，比逐文件新建 parser 省去重复的 classpath 初始化）
            if (precise != null) {
                List<String> rels = new ArrayList<>(parsed.size());
                for (ParsedFile pf : parsed) {
                    rels.add(pf.path());
                }
                precise.prepare(rels);
            }

            // 第二遍：调用边 + 分发边（P1-2）+ 未解析引用
            int edgesWritten = 0;
            for (ParsedFile pf : parsed) {
                List<Edge> all = new ArrayList<>(typeEdgesByFile.getOrDefault(pf, List.of()));
                List<UnresolvedRef> unresolved = unresolvedByFile.computeIfAbsent(pf, k -> new ArrayList<>());
                all.addAll(CallResolver.resolveCalls(pf, index, unresolved, callMode, precise));
                all.addAll(CallResolver.resolveDispatchEdges(pf, index));
                store.insertEdges(all);
                store.replaceUnresolvedRefs(pf.path(), unresolved);
                edgesWritten += all.size();
            }

            // 第三遍（P1-2 兜底）：结构级分发边（同签名 + 类型层级；Solver 缺失或 fast 模式下也覆盖，已存在的边由唯一索引去重）
            edgesWritten += writeStructuralDispatchEdges(store);

            // P1-3 构建模型（Maven/Gradle 模块与模块依赖；每次索引重算，规模小）
            BuildModel.Model buildModel = BuildModel.scan(root);
            store.replaceModules(buildModel.modules(), buildModel.deps());

            int pruned = store.pruneDanglingEdges();
            store.pruneDanglingUnresolved();
            store.pruneDanglingCoverage();
            store.setMeta(META_REPO_ROOT, root.toString().replace('\\', '/'));
            store.setMeta(META_INDEXED_AT, OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS)
                    .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            store.setMeta(META_LAST_INDEXED_AT, String.valueOf(System.currentTimeMillis()));
            store.setMeta(META_SCHEMA_VERSION, Schema.SCHEMA_VERSION);
            store.setMeta(META_RESOLVER_MODE, effectiveMode.id());
            writeGitMeta(store, root);

            GraphStore.Stats stats = store.stats();
            if (precise != null) {
                try {
                    preciseInfo.putAll(precise.summary());
                    precise.close();
                } catch (Exception e) {
                    log.debug("精确解析器关闭异常（忽略）: {}", e.toString());
                }
            }
            return new IndexResult(
                    root.toString().replace('\\', '/'),
                    dbFile.toString().replace('\\', '/'),
                    files.size(),
                    changed.size() - parseFailures,
                    unchanged,
                    removed,
                    parseFailures,
                    stats.symbols(),
                    stats.edges(),
                    edgesWritten,
                    pruned,
                    stats.unresolvedRefs(),
                    System.currentTimeMillis() - t0,
                    effectiveMode.id(),
                    preciseInfo);
        }
    }

    /** 结构级分发边：同方法名 + 同参数签名 key + 类型层级（EXTENDS/IMPLEMENTS 的传递闭包）。 */
    private static int writeStructuralDispatchEdges(GraphStore store) {
        List<Symbol> all = store.allSymbols();
        Map<String, Set<String>> parents = new LinkedHashMap<>();
        for (EdgeKind k : List.of(EdgeKind.EXTENDS, EdgeKind.IMPLEMENTS)) {
            for (Edge e : store.edgesByKind(k)) {
                parents.computeIfAbsent(e.srcKey(), x -> new LinkedHashSet<>()).add(e.dstKey());
            }
        }
        if (parents.isEmpty()) {
            return 0;
        }
        List<String[]> pairs = CallResolver.structuralDispatchPairs(all, parents);
        if (pairs.isEmpty()) {
            return 0;
        }
        Map<String, Symbol> byKey = new LinkedHashMap<>();
        for (Symbol s : all) {
            byKey.put(s.key(), s);
        }
        List<Edge> edges = new ArrayList<>();
        for (String[] p : pairs) {
            Symbol impl = byKey.get(p[1]);
            if (impl == null) {
                continue;
            }
            int line = impl.startLine();
            edges.add(new Edge(p[0], p[1], EdgeKind.DISPATCHES_TO, line, 1.0, impl.filePath(),
                    com.codegraph.model.EdgeTier.EXACT, Edge.RESOLVER_JAVA_AST));
        }
        store.insertEdges(edges);
        return edges.size();
    }

    /** 记录 git 提交与工作区脏状态；非 git 仓库（或未安装 git）记空串，不影响索引。 */
    private static void writeGitMeta(GraphStore store, Path root) {
        String commit = git(root, "rev-parse", "HEAD");
        if (commit != null && commit.matches("[0-9a-fA-F]{7,40}")) {
            store.setMeta(META_GIT_COMMIT, commit);
            // 只统计已跟踪文件的改动（排除未跟踪文件），避免 .codegraph/graph.db 之类把工作区永远标脏
            String status = git(root, "status", "--porcelain", "--untracked-files=no");
            store.setMeta(META_GIT_DIRTY, String.valueOf(status != null && !status.isBlank()));
        } else {
            store.setMeta(META_GIT_COMMIT, "");
            store.setMeta(META_GIT_DIRTY, "");
        }
    }

    private static String git(Path root, String... args) {
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add("git");
            for (String a : args) {
                cmd.add(a);
            }
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(root.toFile());
            pb.redirectErrorStream(true);
            Process p = pb.start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!p.waitFor(3, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return p.exitValue() == 0 ? out : null;
        } catch (Exception e) {
            return null;
        }
    }

    private record Pending(String rel, Path path, String hash, long size, long mtime) {
    }
}
