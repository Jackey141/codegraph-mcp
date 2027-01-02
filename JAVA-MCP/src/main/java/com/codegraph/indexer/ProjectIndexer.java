package com.codegraph.indexer;

import com.codegraph.graph.Database;
import com.codegraph.graph.FileRecord;
import com.codegraph.graph.GraphStore;
import com.codegraph.graph.IndexLock;
import com.codegraph.graph.Schema;
import com.codegraph.graph.Workspace;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.EdgeTier;
import com.codegraph.model.IndexResult;
import com.codegraph.model.Symbol;
import com.codegraph.model.SymbolKind;
import com.codegraph.model.UnresolvedRef;
import com.codegraph.util.Git;
import com.codegraph.util.Json;
import com.codegraph.util.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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
    /** v0.8.6：SCIP 索引文件签名（路径|大小|mtime），变化时触发全量重建，避免未变文件保留旧 SCIP 边。 */
    public static final String META_SCIP_SIG = "scip_sig";
    /** v0.8.4：显式 --classpath 条目（JSON 数组），供自动同步/增量索引沿用，避免丢失外部依赖 jar。 */
    public static final String META_CLASSPATH = "classpath";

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
        Attempt attempt = indexOnce(repoRoot, dbPath, full, requestedMode, classpath, scipFile);
        if (attempt.retryFull()) {
            // v0.7.3：workspace 冲突隔离范围变化（新增/消除跨仓冲突或清单变更），需要全量重建以统一符号 key 口径；
            // 上一次尝试的锁与数据库连接已在 indexOnce 内关闭，这里重新进入不会自锁
            log.info("workspace 冲突隔离范围或解析失败状态发生变化，自动全量重建图谱");
            attempt = indexOnce(repoRoot, dbPath, true, requestedMode, classpath, scipFile);
        }
        return attempt.result();
    }

    private record Attempt(IndexResult result, boolean retryFull) {
    }

    private Attempt indexOnce(Path repoRoot, Path dbPath, boolean full, ResolverMode requestedMode,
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
            // v0.8.5：显式 classpath 变化（新增/替换/清空）会让既有文件的解析结果失效，必须全量重建，否则未变文件保留旧边
            String storedClasspathMeta = store.getMeta(META_CLASSPATH).orElse(null);
            String newClasspathMeta = classpathMetaValue(classpath);
            if (!full && !Objects.equals(storedClasspathMeta, newClasspathMeta)) {
                log.info("classpath 变化（{} -> {}），自动全量重建图谱",
                        storedClasspathMeta == null ? "无" : storedClasspathMeta,
                        newClasspathMeta == null ? "无" : newClasspathMeta);
                full = true;
            }
            // SCIP 精确模式的索引文件：显式 --scip > 库中记录 > <repo>/index.scip
            Path scipPath = null;
            if (mode == ResolverMode.SCIP) {
                String stored = store.getMeta(META_SCIP_FILE).orElse(null);
                if (scipFile != null) {
                    scipPath = scipFile.toAbsolutePath().normalize();
                } else if (stored != null && !stored.isBlank()) {
                    scipPath = Paths.get(stored).toAbsolutePath().normalize();
                } else {
                    scipPath = root.resolve("index.scip");
                }
                // v0.8.6：SCIP 索引路径或内容（大小/mtime）变化后，未变文件的旧 SCIP 边已过期，必须全量重建
                if (!full) {
                    String storedSig = store.getMeta(META_SCIP_SIG).orElse(null);
                    String newSig = scipSignature(scipPath);
                    if (!Objects.equals(storedSig, newSig)) {
                        log.info("SCIP 索引变化（{} -> {}），自动全量重建图谱",
                                storedSig == null ? "无" : storedSig, newSig == null ? "无" : newSig);
                        full = true;
                    }
                }
            }
            if (full) {
                store.clearAll();
            }
            Map<String, FileRecord> existing = full ? Map.of() : store.loadFiles();
            // v0.8.29：上次解析失败的文件集合（用于检测「正常→失败」或「失败→恢复」需要全量重建）
            Set<String> previouslyFailed = full ? Set.of() : store.parseFailedPaths();
            // v0.7.2：存在 workspace 清单时只索引清单内仓库（并应用 exclude 模式）
            Workspace.Manifest wsManifest = Workspace.read(root).orElse(null);
            List<Path> files = Workspace.filterScoped(root, SourceScanner.scan(root), wsManifest);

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
                    // v0.8.45：文件被 touch（mtime 变、内容哈希未变）时同步 files.mtime；否则 FreshnessManager
                    // 的 mtime+size 轻量检查会永远把它列为 modified，sync 跑完仍 stale=true 并反复空跑索引
                    if (old.mtime() != mtime) {
                        store.updateFileMtime(rel, mtime);
                    }
                    unchanged++;
                    continue;
                }
                changed.add(new Pending(rel, f, hash, bytes.length, mtime));
            }

            Set<String> removedFileRels = new HashSet<>();
            for (String p : existing.keySet()) {
                if (!seen.contains(p)) {
                    removedFileRels.add(p);
                }
            }
            // 删除前先取旧符号快照，供删除/改名后定向重解析未变调用方（pruneDanglingEdges 只删边不会补 unresolved_refs）
            List<Symbol> symbolsBeforeRemoval = store.allSymbols();
            Set<String> removedFileDbKeys = new HashSet<>();
            Set<String> removedFileNames = new HashSet<>();
            for (Symbol s : symbolsBeforeRemoval) {
                if (removedFileRels.contains(s.filePath())) {
                    removedFileDbKeys.add(s.key());
                    if (s.name() != null && s.name().matches("[A-Za-z_$][A-Za-z0-9_$]*")) {
                        removedFileNames.add(s.name());
                    }
                }
            }

            int removed = 0;
            for (String p : removedFileRels) {
                store.deleteFile(p);
                removed++;
            }

            JavaFileAnalyzer analyzer = new JavaFileAnalyzer();
            ResolverMode effectiveMode = mode;
            SolverContext solver = null;
            PreciseResolver precise = null;
            boolean jdtTakeover = false;
            Map<String, Object> preciseInfo = new LinkedHashMap<>();
            SolverContext.Inputs inputs = null;
            if (mode != ResolverMode.FAST) {
                try {
                    // v0.8.0：源码根 + classpath 发现独立于 JavaSymbolSolver；JDT 完整接管时不需要初始化 Solver
                    inputs = SolverContext.prepareInputs(root, files, classpath);
                } catch (Throwable t) {
                    if (mode == ResolverMode.SOLVER) {
                        throw new IllegalStateException("无法启用 Symbol Solver（--resolver=solver）: " + t, t);
                    }
                    log.warn("源码根/classpath 准备失败，回退解析: {}", t.toString());
                    effectiveMode = (mode == ResolverMode.AUTO || mode == ResolverMode.JDT)
                            ? ResolverMode.FAST : ResolverMode.AUTO;
                    if (mode == ResolverMode.JDT) {
                        preciseInfo.put("fallback", "jdt-unavailable: solver context missing");
                    }
                }
            }
            if (inputs != null && mode == ResolverMode.JDT) {
                // v0.8.52：Lombok 仓库也由 JDT 完整接管——JdtResolver 解析前把 Lombok 合成成员（getter/setter/构造器/builder）
                // 以同行内源码桩注入源文本，JDT 绑定即可解析到它们；不再为 Lombok 仓库启用 Symbol Solver。
                boolean lombok = LombokSupport.usesLombok(root, files);
                try {
                    precise = JdtResolver.create(root, inputs.sourceRoots(), inputs.classpathEntries(), true, lombok);
                    effectiveMode = ResolverMode.JDT;
                    jdtTakeover = true;
                    log.info("JDT 绑定解析已启用（sourceRoots={}, classpath={}, lombokStubs={}, solver=skipped）",
                            inputs.sourceRoots().size(), inputs.classpathEntries().size(), lombok);
                } catch (Throwable t) {
                    log.warn("JDT 初始化失败，回退 auto 解析: {}", t.toString());
                    effectiveMode = ResolverMode.AUTO;
                    precise = null;
                    preciseInfo.put("fallback", "jdt-unavailable: " + t);
                }
                if (precise == null) {
                    // JDT 不可用 → 回退 auto 需要 Solver；Solver 也不可用则回退 fast
                    try {
                        solver = SolverContext.fromInputs(inputs);
                        log.info("Symbol Solver 已启用（{}；JDT 回退）", solver.summary());
                    } catch (Throwable t) {
                        log.warn("Symbol Solver 初始化失败，回退 fast 解析: {}", t.toString());
                        effectiveMode = ResolverMode.FAST;
                    }
                }
            } else if (inputs != null) {
                try {
                    solver = SolverContext.fromInputs(inputs);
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
            if (solver != null || precise != null) {
                boolean jdtActive = precise != null && effectiveMode == ResolverMode.JDT;
                // JDT 生效时跳过逐调用点的 Solver 解析（JDT 绑定事实覆盖调用关系，含 v0.8.52 Lombok 合成成员）；
                // 仅在 JDT 不可用回退时走 Solver。
                boolean resolveCallsWithSolver = solver != null && (!jdtActive || !jdtTakeover);
                analyzer = new JavaFileAnalyzer(solver, resolveCallsWithSolver);
            }
            if (effectiveMode == ResolverMode.JDT && precise != null) {
                preciseInfo.put("solver", jdtTakeover ? "skipped" : "enabled");
            }
            List<ParsedFile> parsed = new ArrayList<>();
            Map<String, Pending> pendingByRel = new LinkedHashMap<>();
            int parseFailures = 0;
            for (Pending p : changed) {
                try {
                    ParsedFile pf = analyzer.analyze(root, p.path);
                    if (!full && previouslyFailed.contains(p.rel)) {
                        // v0.8.29：此前解析失败的文件恢复解析，失败时已清理旧符号并剪除其他文件的边，需全量重建恢复引用
                        return new Attempt(null, true);
                    }
                    parsed.add(pf);
                    pendingByRel.put(pf.path(), p);
                } catch (ParseFailureException e) {
                    if (!full && existing.containsKey(p.rel) && !previouslyFailed.contains(p.rel)) {
                        // v0.8.29：此前正常解析的文件变为语法错误，清理旧符号会影响未变文件的边/未解析引用，需全量重建保持一致
                        return new Attempt(null, true);
                    }
                    parseFailures++;
                    log.warn("解析失败 {}: {}", p.rel, e.getMessage());
                    // 记录哈希避免每次重试；后续文件修正后哈希变化会重新解析
                    store.upsertFileOnly(new FileRecord(p.rel, "", p.hash, p.size, 0, false, p.mtime));
                }
            }

            // v0.8.43 / v0.8.46：增量同步的跨文件依赖定向重解析。
            // (a) 新增符号（新方法/重载/类型/签名新 key）：此前对这些名字未解析（unresolved_refs）的未变调用方需重解析才能补上新边；
            // (b) 移除/改名符号（变更文件中旧 key 消失或被删文件的符号）：未变调用方原有的边会被 pruneDanglingEdges 剪掉，
            //     若只剪边不重解析，原本有效的调用既无新边也无 unresolved_refs，增量库静默掩盖坏调用（探针实测 B 改名后 sync
            //     unresolved=0，而全量为 1）。这里对「入边指向被删 key 的文件」与「对这些名字有未解析引用的文件」一并重解析。
            if (!full && (!changed.isEmpty() || !removedFileRels.isEmpty())) {
                Set<String> initialChangedRels = new HashSet<>();
                for (Pending p : changed) {
                    initialChangedRels.add(p.rel);
                }
                Map<String, Set<String>> oldKeysByRel = new HashMap<>();
                for (Symbol s : symbolsBeforeRemoval) {
                    if (initialChangedRels.contains(s.filePath())) {
                        oldKeysByRel.computeIfAbsent(s.filePath(), k -> new HashSet<>())
                                .add(SymbolScoper.stripScope(s.key()));
                    }
                }
                Set<String> addedNames = new HashSet<>();
                Set<String> addedMethodNames = new HashSet<>();
                Set<String> addedCtorOwners = new HashSet<>();
                for (ParsedFile pf : parsed) {
                    Set<String> oldKeys = oldKeysByRel.getOrDefault(pf.path(), Set.of());
                    for (Symbol s : pf.symbols()) {
                        if (oldKeys.contains(SymbolScoper.stripScope(s.key()))) {
                            continue;
                        }
                        String simple = s.name();
                        if (simple != null && simple.matches("[A-Za-z_$][A-Za-z0-9_$]*")) {
                            addedNames.add(simple);
                            if (s.kind() == SymbolKind.METHOD) {
                                addedMethodNames.add(simple);
                            }
                        }
                        if (s.kind() == SymbolKind.CONSTRUCTOR) {
                            String owner = s.parentKey() != null ? s.parentKey() : s.ownerTypeKey();
                            if (owner != null && !owner.isBlank()) {
                                addedCtorOwners.add(owner);
                            }
                        }
                    }
                }
                Set<String> newStrippedKeys = new HashSet<>();
                for (ParsedFile pf : parsed) {
                    for (Symbol s : pf.symbols()) {
                        newStrippedKeys.add(SymbolScoper.stripScope(s.key()));
                    }
                }
                Set<String> removedDbKeys = new HashSet<>(removedFileDbKeys);
                Set<String> removedNames = new HashSet<>(removedFileNames);
                for (Symbol s : symbolsBeforeRemoval) {
                    if (initialChangedRels.contains(s.filePath())
                            && !newStrippedKeys.contains(SymbolScoper.stripScope(s.key()))) {
                        removedDbKeys.add(s.key());
                        if (s.name() != null && s.name().matches("[A-Za-z_$][A-Za-z0-9_$]*")) {
                            removedNames.add(s.name());
                        }
                    }
                }

                Set<String> depRels = new java.util.TreeSet<>();
                if (!addedNames.isEmpty()) {
                    depRels.addAll(store.unresolvedFilePathsForNames(addedNames));
                }
                if (!addedMethodNames.isEmpty()) {
                    // v0.8.48：新增重载可能让此前已解析到旧重载的调用改绑（旧边存在、不在 unresolved_refs，仅查未解析无法命中）
                    depRels.addAll(store.edgeSourceFilesToMethodNames(addedMethodNames));
                }
                if (!addedCtorOwners.isEmpty()) {
                    depRels.addAll(store.edgeSourceFilesToConstructorOwners(addedCtorOwners));
                }
                if (!removedDbKeys.isEmpty()) {
                    depRels.addAll(store.edgeSourceFilesToTargets(removedDbKeys));
                }
                if (!removedNames.isEmpty()) {
                    depRels.addAll(store.unresolvedFilePathsForNames(removedNames));
                }
                for (String rel : depRels) {
                    if (!seen.contains(rel) || initialChangedRels.contains(rel)) {
                        continue;
                    }
                    FileRecord old = existing.get(rel);
                    if (old == null) {
                        continue;
                    }
                    Path fp = root.resolve(rel);
                    long mtime = Files.getLastModifiedTime(fp).toMillis();
                    Pending extra = new Pending(rel, fp, old.contentHash(), old.sizeBytes(), mtime);
                    initialChangedRels.add(rel); // 防重
                    changed.add(extra);
                    unchanged--;
                    try {
                        ParsedFile pf = analyzer.analyze(root, fp);
                        if (previouslyFailed.contains(rel)) {
                            // 与主解析循环同口径：失败文件恢复需全量重建
                            return new Attempt(null, true);
                        }
                        parsed.add(pf);
                        pendingByRel.put(pf.path(), extra);
                    } catch (ParseFailureException e) {
                        // 哈希未变的文件此前在库中正常存在，重解析失败说明内容异常；安全起见全量重建
                        log.warn("依赖文件重解析失败 {}（回退全量重建）: {}", rel, e.getMessage());
                        return new Attempt(null, true);
                    }
                }
                if (!depRels.isEmpty()) {
                    log.debug("跨文件符号变化触发 {} 个未变依赖文件定向重解析", depRels.size());
                }
            }

            // v0.7.1：同名符号（相同 symbol_key 来自不同文件）检测（单仓库 / 无清单时沿用）。
            // v0.7.3：配置了 workspace 清单时改用 SymbolScoper 的跨仓冲突（同时做命名空间隔离）。
            Map<String, String> symbolOwner = new HashMap<>();
            for (Symbol dbSym : store.allSymbols()) {
                symbolOwner.putIfAbsent(SymbolScoper.stripScope(dbSym.key()), dbSym.filePath());
            }
            Map<String, java.util.Set<String>> legacyConflictFiles = new LinkedHashMap<>();
            for (ParsedFile pf : parsed) {
                for (Symbol sym : pf.symbols()) {
                    String base = SymbolScoper.stripScope(sym.key());
                    String prev = symbolOwner.putIfAbsent(base, pf.path());
                    if (prev != null && !prev.equals(pf.path())) {
                        java.util.Set<String> owners = legacyConflictFiles.computeIfAbsent(base, k -> new LinkedHashSet<>());
                        owners.add(prev);
                        owners.add(pf.path());
                    }
                }
            }

            // v0.7.3：跨仓冲突隔离决策（必须在写符号前确定：隔离后的 key 决定 symbols 主键与边端点）
            Set<String> changedRels = new HashSet<>();
            for (Pending p : changed) {
                changedRels.add(p.rel);
            }
            List<Symbol> unchangedSymbols = new ArrayList<>();
            for (Symbol s : store.allSymbols()) {
                if (!changedRels.contains(s.filePath())) {
                    unchangedSymbols.add(s);
                }
            }
            SymbolScoper scoper = SymbolScoper.build(wsManifest, unchangedSymbols, parsed);
            String newScopeSig = scoper.signature();
            String storedScopeSig = store.getMeta(Workspace.META_SCOPE_SIG).orElse(null);
            if (!full && !java.util.Objects.equals(storedScopeSig, newScopeSig)) {
                // 冲突集合 / 隔离分配变化（新增或消除冲突、清单增删仓库等）：增量无法安全重写已有符号 key，交给外层全量重建
                return new Attempt(null, true);
            }

            // 写入文件与符号（隔离后的符号 key）；注解 symbol_key 同步改写
            for (ParsedFile pf : parsed) {
                Pending p = pendingByRel.get(pf.path());
                String repo = scoper.active() ? scoper.repoOfFile(pf.path()) : null;
                int lines = Text.countLines(Text.read(p.path));
                List<Symbol> syms = scoper.active() ? scoper.scopeSymbols(pf.symbols(), repo) : pf.symbols();
                store.replaceFileAndSymbols(
                        new FileRecord(p.rel, pf.packageName(), p.hash, p.size, lines, pf.testFile(), p.mtime), syms);
                List<com.codegraph.model.AnnotationRecord> anns = scoper.active()
                        ? scoper.scopeAnnotations(pf.annotations(), repo) : pf.annotations();
                store.replaceAnnotations(p.rel, anns);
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
                    String sig = scipSignature(scipPath);
                    if (sig == null) {
                        store.deleteMeta(META_SCIP_SIG);
                    } else {
                        store.setMeta(META_SCIP_SIG, sig);
                    }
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

            // 精确层批量预解析（JDT 用 createASTs 一次建环境，比逐文件新建 parser 省去重复的 classpath 初始化）；
            // 必须在第一遍类型边之前：M-10 需要 JDT 的类型继承事实来生成 EXTENDS/IMPLEMENTS 精确边
            if (precise != null) {
                List<String> rels = new ArrayList<>(parsed.size());
                for (ParsedFile pf : parsed) {
                    rels.add(pf.path());
                }
                precise.prepare(rels);
            }

            // 第一遍：类型级边（继承关系要先进入索引，后续调用才能沿父类链解析）
            Map<ParsedFile, List<Edge>> typeEdgesByFile = new LinkedHashMap<>();
            Map<ParsedFile, List<UnresolvedRef>> unresolvedByFile = new LinkedHashMap<>();
            List<GraphStore.ExternalRef> externalRefs = new ArrayList<>();
            JdtResolver jdtTypeResolver = precise instanceof JdtResolver jdt ? jdt : null;
            for (ParsedFile pf : parsed) {
                store.deleteExternalTypesForFile(pf.path());
                String repo = scoper.active() ? scoper.repoOfFile(pf.path()) : null;
                List<Edge> typeEdges = new ArrayList<>();
                List<GraphStore.ExternalRef> fileExternals = new ArrayList<>();
                Set<String> jdtOwners = new HashSet<>();
                if (jdtTypeResolver != null) {
                    // M-10：JDT 类型绑定接管类型声明的父类/父接口（仓库内→EXACT 边；仓库外→external_types 记 FQN）
                    for (JdtResolver.TypeFact tf : jdtTypeResolver.typeFacts(pf.path())) {
                        Symbol ownerSym = index.get(tf.ownerFqn());
                        if (ownerSym == null || !ownerSym.isType()) {
                            continue;
                        }
                        jdtOwners.add(tf.ownerFqn());
                        for (JdtResolver.ParentRef pr : tf.parents()) {
                            EdgeKind ek = "EXTENDS".equals(pr.kind()) ? EdgeKind.EXTENDS : EdgeKind.IMPLEMENTS;
                            Symbol tgt = index.get(pr.fqn());
                            if (tgt != null && tgt.isType()) {
                                if (tgt.key().equals(tf.ownerFqn())
                                        || tgt.key().startsWith(tf.ownerFqn() + ".")
                                        || tf.ownerFqn().startsWith(tgt.key() + ".")) {
                                    continue;
                                }
                                typeEdges.add(new Edge(tf.ownerFqn(), tgt.key(), ek, tf.line(), 1.0, pf.path(),
                                        EdgeTier.EXACT, Edge.RESOLVER_JDT));
                            } else {
                                // v0.8.52：classpath 缺依赖时 JDT 只解析出简单名，用同文件显式 import 补全外部父类型 FQN
                                fileExternals.add(new GraphStore.ExternalRef(tf.ownerFqn(),
                                        resolveExternalFqn(pr.fqn(), pf), ek.name(), pf.path(), tf.line()));
                            }
                        }
                    }
                }
                // v0.8.0：JDT 完整接管（无 Solver）时，继承/类型引用都由 JDT 绑定事实给出
                boolean jdtTakesTypeRefs = jdtTypeResolver != null && jdtTakeover;
                if (!jdtTakesTypeRefs) {
                    // 未被 JDT 接管的 owner：沿用 TypeRef 外部父类型记录（简单名/FQN 原样）
                    for (ParsedFile.TypeRef tr : pf.typeRefs()) {
                        if (tr.kind() == EdgeKind.REFERENCES_TYPE || jdtOwners.contains(tr.ownerKey())) {
                            continue;
                        }
                        if (index.resolveType(tr.targetSimpleName(), pf.packageName(), pf.imports()).isEmpty()) {
                            String fqn = resolveExternalFqn(tr.targetSimpleName(), pf);
                            if (fqn != null && !fqn.isBlank()) {
                                fileExternals.add(new GraphStore.ExternalRef(tr.ownerKey(), fqn, tr.kind().name(), pf.path(), tr.line()));
                            }
                        }
                    }
                }
                List<UnresolvedRef> unresolved = new ArrayList<>();
                if (jdtTakesTypeRefs) {
                    List<JdtResolver.RefFact> refFacts = jdtTypeResolver.refFacts(pf.path());
                    boolean hasFacts = !jdtTypeResolver.typeFacts(pf.path()).isEmpty() || !refFacts.isEmpty();
                    if (hasFacts) {
                        Set<String> seenRef = new HashSet<>();
                        for (JdtResolver.RefFact rf : refFacts) {
                            Symbol ownerSym = index.get(rf.ownerFqn());
                            if (ownerSym == null || !ownerSym.isType()) {
                                continue;
                            }
                            if (!seenRef.add(rf.ownerFqn() + "->" + rf.targetFqn())) {
                                continue;
                            }
                            Symbol tgt = index.get(rf.targetFqn());
                            if (tgt == null || !tgt.isType()) {
                                // 外部类型（JDK / 三方库）：不建边、不记缺口（与 Solver 口径一致）
                                continue;
                            }
                            if (tgt.key().equals(rf.ownerFqn())
                                    || tgt.key().startsWith(rf.ownerFqn() + ".")
                                    || rf.ownerFqn().startsWith(tgt.key() + ".")) {
                                continue;
                            }
                            typeEdges.add(new Edge(rf.ownerFqn(), tgt.key(), EdgeKind.REFERENCES_TYPE, rf.line(), 1.0,
                                    pf.path(), EdgeTier.EXACT, Edge.RESOLVER_JDT));
                        }
                    } else {
                        // JDT 对该文件无事实（绑定/解析失败，常见于外部依赖缺失的演示模块）：退回 AST 简单名解析（INFERRED），
                        // 不记 TYPE_NOT_IN_GRAPH（避免简单名噪声；与旧版精确层对外部类型静默的口径一致）
                        typeEdges.addAll(CallResolver.resolveTypeEdges(pf, index, null, null));
                    }
                } else {
                    typeEdges.addAll(CallResolver.resolveTypeEdges(pf, index, unresolved, jdtOwners.isEmpty() ? null : jdtOwners));
                }
                for (Edge e : typeEdges) {
                    if (e.kind() == EdgeKind.EXTENDS) {
                        index.addSuper(e.srcKey(), e.dstKey());
                    }
                }
                // v0.7.3：边/外部父类型/未解析引用按文件所属仓库做隔离改写（raw 解析 → 落库前统一改写）
                if (scoper.active()) {
                    typeEdges = scoper.scopeEdges(typeEdges, repo);
                    unresolved = scoper.scopeUnresolved(unresolved, repo);
                    fileExternals = scoper.scopeExternals(fileExternals, repo);
                }
                externalRefs.addAll(fileExternals);
                typeEdgesByFile.put(pf, typeEdges);
                unresolvedByFile.put(pf, unresolved);
            }

            // 第二遍：调用边 + 分发边（P1-2）+ 未解析引用
            int edgesWritten = 0;
            for (ParsedFile pf : parsed) {
                String repo = scoper.active() ? scoper.repoOfFile(pf.path()) : null;
                List<Edge> all = new ArrayList<>(typeEdgesByFile.getOrDefault(pf, List.of()));
                List<UnresolvedRef> unresolved = unresolvedByFile.computeIfAbsent(pf, k -> new ArrayList<>());
                List<Edge> callEdges = new ArrayList<>(CallResolver.resolveCalls(pf, index, unresolved, callMode, precise));
                callEdges.addAll(CallResolver.resolveDispatchEdges(pf, index));
                if (jdtTakeover && jdtTypeResolver != null) {
                    // v0.8.0：无 Solver 时由 JDT 覆写事实生成 DISPATCHES_TO（EXACT/jdt）；结构级兜底稍后按唯一索引去重
                    callEdges.addAll(jdtDispatchEdges(jdtTypeResolver.overrideFacts(pf.path()), pf.path(), index));
                }
                if (scoper.active()) {
                    callEdges = scoper.scopeEdges(callEdges, repo);
                    unresolved = scoper.scopeUnresolved(unresolved, repo);
                }
                all.addAll(callEdges);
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
            store.pruneDanglingExternalTypes();
            store.insertExternalTypes(externalRefs);
            store.setMeta(META_REPO_ROOT, root.toString().replace('\\', '/'));
            store.setMeta(META_INDEXED_AT, OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS)
                    .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
            store.setMeta(META_LAST_INDEXED_AT, String.valueOf(System.currentTimeMillis()));
            store.setMeta(META_SCHEMA_VERSION, Schema.SCHEMA_VERSION);
            store.setMeta(META_RESOLVER_MODE, effectiveMode.id());
            writeClasspathMeta(store, classpath);
            writeGitMeta(store, root);
            // v0.6.0：刷新检索产物（FTS5 符号索引 + Javadoc/Markdown/ADR 文档节点）
            store.rebuildSymbolFts();
            store.rebuildDocuments(root);

            // v0.7.1/v0.7.2：多仓 workspace 清单（仓库/排除模式）与同名符号（跨仓 FQN）冲突检测
            if (wsManifest != null) {
                store.setMeta(Workspace.META_MANIFEST, "true");
                store.setMeta(Workspace.META_REPOS, Workspace.reposJson(wsManifest.repos()));
                if (!wsManifest.excludes().isEmpty()) {
                    store.setMeta(Workspace.META_EXCLUDES, Workspace.excludesJson(wsManifest.excludes()));
                } else {
                    store.deleteMeta(Workspace.META_EXCLUDES);
                }
            } else {
                store.deleteMeta(Workspace.META_MANIFEST);
                store.deleteMeta(Workspace.META_REPOS);
                store.deleteMeta(Workspace.META_EXCLUDES);
            }
            // v0.7.3：隔离决策元数据（供 stats / workspace status / doctor 展示）
            if (scoper.active()) {
                store.setMeta(Workspace.META_SCOPE, scoper.entriesJson());
                store.setMeta(Workspace.META_SCOPE_SIG, scoper.signature());
            } else {
                store.deleteMeta(Workspace.META_SCOPE);
                store.deleteMeta(Workspace.META_SCOPE_SIG);
            }
            // 冲突元数据：清单模式下用 scoper 的跨仓冲突（附 canonical/scoped 分配），否则沿用同名文件检测
            List<Object> conflictList = new ArrayList<>();
            int conflicts;
            if (wsManifest != null && !wsManifest.repos().isEmpty()) {
                List<SymbolScoper.Conflict> cs = scoper.conflicts();
                conflicts = cs.size();
                for (SymbolScoper.Conflict c : cs) {
                    if (conflictList.size() >= 50) {
                        break;
                    }
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("key", c.key());
                    item.put("files", c.files());
                    item.put("canonicalRepo", c.canonicalRepo());
                    item.put("isolated", !c.scoped().isEmpty());
                    List<Object> scopedItems = new ArrayList<>();
                    for (Map.Entry<String, String> se : c.scoped().entrySet()) {
                        scopedItems.add(Json.obj("repo", se.getKey(), "key", se.getValue()));
                    }
                    item.put("scoped", scopedItems);
                    conflictList.add(item);
                }
            } else {
                conflicts = legacyConflictFiles.size();
                for (Map.Entry<String, java.util.Set<String>> en : legacyConflictFiles.entrySet()) {
                    if (conflictList.size() >= 50) {
                        break;
                    }
                    conflictList.add(Json.obj("key", en.getKey(), "files", new ArrayList<>(en.getValue())));
                }
            }
            if (conflicts > 0) {
                store.setMeta(Workspace.META_CONFLICT_COUNT, String.valueOf(conflicts));
                store.setMeta(Workspace.META_CONFLICTS, Json.compact(conflictList));
                if (scoper.active()) {
                    log.warn("检测到 {} 个跨仓同名符号（相同 FQN 来自多个仓库）；已按仓库命名空间隔离（非首个仓库加 <repo>:: 前缀，共 {} 个隔离符号），详见 stats.workspace",
                            conflicts, scoper.scopedEntries().size());
                } else {
                    log.warn("检测到 {} 个同名符号（相同 FQN 来自多个文件，多仓场景为跨仓冲突）；图谱以最后写入的声明为准，详见 stats.workspace.conflicts", conflicts);
                }
            } else {
                store.deleteMeta(Workspace.META_CONFLICT_COUNT);
                store.deleteMeta(Workspace.META_CONFLICTS);
            }

            GraphStore.Stats stats = store.stats();
            if (precise != null) {
                try {
                    preciseInfo.putAll(precise.summary());
                    precise.close();
                } catch (Exception e) {
                    log.debug("精确解析器关闭异常（忽略）: {}", e.toString());
                }
            }
            return new Attempt(new IndexResult(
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
                    preciseInfo), false);
        }
    }

    /**
     * v0.8.52：外部父类型 FQN 补全。JDT 在 classpath 缺依赖 jar（或降级 TypeRef）时只给简单名
     * （如 {@code JpaRepository}）；同文件若有 {@code import org.springframework...JpaRepository;} 则补成全限定名，
     * 让 external_types 与框架识别拿到完整 FQN；无显式 import（通配/同包/无 import）时保留原名。
     */
    static String resolveExternalFqn(String raw, ParsedFile pf) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty() || s.contains(".")) {
            return s;
        }
        if (pf != null && pf.imports() != null) {
            for (String imp : pf.imports()) {
                if (imp != null && imp.endsWith("." + s)) {
                    return imp;
                }
            }
        }
        return s;
    }

    /**
     * v0.8.0：把 JDT 覆写事实映射为 DISPATCHES_TO 边（EXACT/jdt）。两端符号必须都在图谱内；
     * line 取实现方法声明的起始行（与结构级兜底边一致，便于唯一索引去重）。
     */
    private static List<Edge> jdtDispatchEdges(List<JdtResolver.OverrideFact> facts, String file, SymbolIndex index) {
        if (facts == null || facts.isEmpty()) {
            return List.of();
        }
        List<Edge> out = new ArrayList<>();
        for (JdtResolver.OverrideFact f : facts) {
            Symbol implType = index.get(f.ownerFqn());
            Symbol ancType = index.get(f.ancestorOwnerFqn());
            if (implType == null || !implType.isType() || ancType == null || !ancType.isType()) {
                continue;
            }
            Symbol impl = findMethodByParams(index, f.ownerFqn(), f.name(), f.paramSimple());
            Symbol anc = findMethodByParams(index, f.ancestorOwnerFqn(), f.ancestorName(), f.ancestorParamSimple());
            if (impl == null || anc == null || impl.key().equals(anc.key())) {
                continue;
            }
            out.add(new Edge(anc.key(), impl.key(), EdgeKind.DISPATCHES_TO, impl.startLine(), 1.0, file,
                    EdgeTier.EXACT, Edge.RESOLVER_JDT));
        }
        return out;
    }

    private static Symbol findMethodByParams(SymbolIndex index, String owner, String name, List<String> params) {
        List<Symbol> cands = index.methodsOf(owner, name);
        if (cands == null || cands.isEmpty()) {
            return null;
        }
        for (Symbol s : cands) {
            if (TypeNames.paramTypes(s.key()).equals(params)) {
                return s;
            }
        }
        return cands.size() == 1 ? cands.get(0) : null;
    }

    /** 结构级分发边：同方法名 + 同参数签名 key + 类型层级（EXTENDS/IMPLEMENTS 的传递闭包）。 */
    private static int writeStructuralDispatchEdges(GraphStore store) {        List<Symbol> all = store.allSymbols();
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

    /** 显式 --classpath 的规范元数据值（绝对路径、/ 分隔的 JSON 数组）；为空返回 null。 */
    private static String classpathMetaValue(List<Path> classpath) {
        if (classpath == null || classpath.isEmpty()) {
            return null;
        }
        List<Object> items = new ArrayList<>();
        for (Path p : classpath) {
            if (p != null) {
                items.add(p.toAbsolutePath().normalize().toString().replace('\\', '/'));
            }
        }
        return items.isEmpty() ? null : Json.compact(items);
    }

    /** 记录显式 --classpath；为空则删除元数据，供自动同步/增量索引沿用。 */
    private static void writeClasspathMeta(GraphStore store, List<Path> classpath) {
        String value = classpathMetaValue(classpath);
        if (value == null) {
            store.deleteMeta(META_CLASSPATH);
        } else {
            store.setMeta(META_CLASSPATH, value);
        }
    }

    /** SCIP 索引签名：规范绝对路径|文件大小|mtime(ms)；文件不存在或不可读时返回 null。 */
    private static String scipSignature(Path scipPath) {
        if (scipPath == null) {
            return null;
        }
        try {
            if (!Files.isRegularFile(scipPath)) {
                return null;
            }
            return scipPath.toAbsolutePath().normalize().toString().replace('\\', '/')
                    + "|" + Files.size(scipPath) + "|" + Files.getLastModifiedTime(scipPath).toMillis();
        } catch (IOException e) {
            return null;
        }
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

    /**
     * v0.8.35：改用 {@link Git#run}（独立读线程 + 先 waitFor 超时）——此前先 readAllBytes 再 waitFor，
     * git 挂起（锁/凭据/慢盘）时读取永远阻塞，3 秒超时形同虚设，整轮索引被卡死。
     */
    private static String git(Path root, String... args) {
        Git.Result r = Git.run(root, 3000, args);
        return r.ok() ? r.output() : null;
    }

    private record Pending(String rel, Path path, String hash, long size, long mtime) {
    }
}
