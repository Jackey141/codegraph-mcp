package com.codegraph;

import com.codegraph.analysis.AnalysisService;
import com.codegraph.analysis.DependencyGraphHtml;
import com.codegraph.bench.Bench;
import com.codegraph.cli.Args;
import com.codegraph.cli.CommandSpec;
import com.codegraph.util.Json;
import com.codegraph.util.Text;
import com.codegraph.cli.CliSupport;
import com.codegraph.coverage.CoverageLoader;
import com.codegraph.graph.ChangeContextService;
import com.codegraph.graph.Database;
import com.codegraph.graph.FreshnessManager;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.graph.Workspace;
import com.codegraph.install.Doctor;
import com.codegraph.install.Installer;
import com.codegraph.mcp.McpHttpEndpoint;
import com.codegraph.mcp.McpServerRunner;
import com.codegraph.model.IndexResult;
import com.codegraph.watch.Watcher;
import com.codegraph.indexer.ProjectIndexer;
import com.codegraph.indexer.ResolverMode;
import com.codegraph.http.HttpServerRunner;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CodeGraph CLI 入口。
 *
 * <pre>
 *   codegraph index &lt;repo&gt; [--db &lt;file&gt;] [--full] [--resolver fast|auto|solver|jdt|scip] [--classpath &lt;p1;p2&gt;] [--scip &lt;index.scip&gt;]
 *   codegraph mcp   [--db &lt;file&gt;] [--repo &lt;dir&gt;]
 *   codegraph explore &lt;query&gt; [--db &lt;file&gt;] [--limit N] [--no-source] [--detail brief|normal|full] [--mode auto|symbol|flow|area|fts|docs] [--compact] [--max-tokens N]
 *   codegraph callers &lt;symbol&gt; [--db &lt;file&gt;] [--depth N] [--limit N] [--compact] [--max-tokens N]
 *   codegraph impact &lt;symbol&gt; [--db &lt;file&gt;] [--depth N] [--limit N] [--compact] [--max-tokens N]
 *   codegraph affected-tests &lt;symbol&gt; [--db &lt;file&gt;] [--depth N] [--limit N] [--compact] [--max-tokens N]
 *                    [--coverage &lt;jacoco.xml|dir|@stored&gt;] [--shadow]
 *   codegraph coverage &lt;import &lt;jacoco.xml&gt;|show|clear&gt; [--db &lt;file&gt;] [--test &lt;label&gt;] [--reset]
 *   codegraph test-impact &lt;select &lt;symbol&gt;|publish &lt;jacoco.xml&gt;&gt; [--coverage &lt;path&gt;] [--shadow] [--test &lt;label&gt;] [--db &lt;file&gt;]
 *   codegraph change [--base &lt;ref&gt;] [--head &lt;ref&gt;] [--files a,b] [--markdown] [--compact] [--max-tokens N]
 *   codegraph sync
 *   codegraph status
 *   codegraph install [--client project|claude-code|cursor|vscode] [--repo &lt;dir&gt;] [--db &lt;file&gt;] [--write-rules] [--dry-run] [--uninstall] [--force [--launcher]
 *   codegraph doctor [--repo &lt;dir&gt;] [--db &lt;file&gt;]
 *   codegraph bench --tasks &lt;file.json&gt; [--db &lt;file&gt;] [--runs N] [--max-tokens N] [--compact]
 *   codegraph stats [--db &lt;file&gt;]
 *   codegraph cycles [--db &lt;file&gt;] [--kind calls|types|all] [--min-size N] [--limit N]
 *   codegraph dead-code [--db &lt;file&gt;] [--limit N] [--include-public]
 *   codegraph hotspots [--db &lt;file&gt;] [--limit N]
 *   codegraph coupling [--db &lt;file&gt;] [--limit N]
 *   codegraph complexity [--db &lt;file&gt;] [--limit N]
 *   codegraph overview [--db &lt;file&gt;] [--limit N]
 *   codegraph report [--db &lt;file&gt;] [--out &lt;file.md|file.html&gt;] [--check] [--json] [--html] [--max-nodes N] [--limit N]
 *                    [--max-cycles N] [--min-exact-ratio R] [--max-unresolved N] [--max-complexity N]
 *   codegraph watch [--db &lt;file&gt;] [--interval ms] [--max-polls N] [--max-failures N]
 * </pre>
 */
public final class Main {

    private static final String VERSION = "0.8.54";

    private Main() {
    }

    public static void main(String[] args) {
        initStdioUtf8();
        int code;
        try {
            code = run(args);
        } catch (IllegalArgumentException e) {
            System.err.println("[codegraph] " + e.getMessage());
            code = 2;
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.toString() : e.getMessage();
            if (msg.contains("无法打开图谱库") || msg.contains("SQLITE_NOTADB") || msg.contains("file is not a database")) {
                String clean = msg.split(" \\(\\[SQLITE_", 2)[0].split(" \\(file is not", 2)[0];
                System.err.println("[codegraph] 图谱库损坏或不是 SQLite 数据库: " + clean);
                System.err.println("[codegraph] 请删除该 .codegraph/graph.db（及 -wal/-shm 文件）后重新执行 codegraph index <repo>。");
                code = 2;
            } else {
                System.err.println("[codegraph] 执行失败: " + e);
                if (Boolean.getBoolean("codegraph.debug")) {
                    e.printStackTrace();
                }
                code = 1;
            }
        }
        if (code != 0) {
            System.exit(code);
        }
    }

    /** Windows 下默认控制台编码为 GBK：强制 stdout/stderr UTF-8，避免中文报错与 MCP 日志乱码。 */
    private static void initStdioUtf8() {
        try {
            System.setOut(new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8));
            System.setErr(new PrintStream(new FileOutputStream(FileDescriptor.err), true, StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            // 无法替换时为重定向流，保持原样
        }
    }

    static int run(String[] argv) throws Exception {
        if (argv.length == 0) {
            printUsage();
            return 1;
        }
        String cmd = argv[0];
        if (cmd.equals("help") || cmd.equals("--help") || cmd.equals("-h")) {
            printUsage();
            return 0;
        }
        if (cmd.equals("version") || cmd.equals("--version")) {
            System.out.println("codegraph-mcp " + VERSION);
            return 0;
        }
        Args a = Args.parse(argv, 1);
        if (a.flag("help")) {
            if (!CommandSpec.printCommandHelp(cmd)) {
                printUsage();
            }
            return 0;
        }
        CommandSpec.validate(cmd, a);
        return switch (cmd) {
            case "index" -> index(a);
            case "mcp" -> mcp(a);
            case "serve" -> serve(a);
            case "explore" -> explore(a);
            case "callers" -> callers(a);
            case "impact" -> impact(a);
            case "affected-tests" -> affectedTests(a);
            case "coverage" -> coverage(a);
            case "test-impact" -> testImpact(a);
            case "change" -> change(a);
            case "sync" -> sync(a);
            case "status" -> status(a);
            case "install" -> install(a);
            case "doctor" -> doctor(a);
            case "bench" -> bench(a);
            case "stats" -> stats(a);
            case "cycles" -> cycles(a);
            case "dead-code" -> deadCode(a);
            case "hotspots" -> hotspots(a);
            case "coupling" -> coupling(a);
            case "complexity" -> complexity(a);
            case "overview" -> overview(a);
            case "report" -> report(a);
            case "watch" -> watch(a);
            case "memory" -> memory(a);
            case "workspace" -> workspace(a);
            default -> {
                System.err.println("[codegraph] 未知命令: " + cmd);
                printUsage();
                yield 2;
            }
        };
    }

    /** 输出 JSON 结果；若结果含业务 error 字段则返回非零退出码（脚本/CI 可感知）。 */
    private static int printOutcome(Map<String, Object> res) {
        CliSupport.printJson(res);
        return res.containsKey("error") ? 1 : 0;
    }

    // ------------------------------------------------------------------ 命令实现

    private static int index(Args a) throws Exception {
        String repo = a.positional(0, null);
        if (repo == null || repo.isBlank()) {
            throw new IllegalArgumentException("用法: codegraph index <repo> [--db <file>] [--full] [--resolver fast|auto|solver|jdt|scip] [--classpath <p1;p2>] [--scip <index.scip>]");
        }
        Path repoRoot = Paths.get(repo).toAbsolutePath().normalize();
        Path db = a.option("db")
                .map(p -> Paths.get(p).toAbsolutePath().normalize())
                .orElseGet(() -> repoRoot.resolve(".codegraph").resolve("graph.db"));
        boolean full = a.flag("full");
        ResolverMode mode = ResolverMode.parse(a.option("resolver").orElse(null));
        List<Path> classpath = parseClasspath(a.option("classpath").orElse(null));
        Path scip = a.option("scip").map(p -> Paths.get(p).toAbsolutePath().normalize()).orElse(null);
        IndexResult r = new ProjectIndexer().index(repoRoot, db, full, mode, classpath, scip);
        Map<String, Object> out = CliSupport.resultMap(
                r.repoRoot(), r.dbPath(), r.filesScanned(), r.filesIndexed(), r.filesUnchanged(), r.filesRemoved(),
                r.parseFailures(), r.symbols(), r.edges(), r.edgesWritten(), r.edgesPruned(), r.unresolvedRefs(), r.durationMs());
        out.put("resolverMode", r.resolverMode());
        if (!r.preciseInfo().isEmpty()) {
            out.put("precise", r.preciseInfo());
        }
        // v0.7.2：workspace 清单与跨仓 FQN 冲突（仅在配置了清单或存在冲突时输出）
        try (Database d = Database.open(db)) {
            Map<String, Object> ws = Workspace.summary(new GraphStore(d));
            boolean configured = Boolean.TRUE.equals(ws.get("configured"));
            int conflictCount = ws.get("conflictCount") instanceof Number n ? n.intValue() : 0;
            if (configured || conflictCount > 0) {
                out.put("workspace", ws);
            }
        }
        CliSupport.printJson(out);
        return 0;
    }

    /** 解析 --classpath：按系统路径分隔符与 ';' 拆分（Windows 盘符的 ':' 不拆），忽略空项。 */
    private static List<Path> parseClasspath(String raw) {
        List<Path> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String part : raw.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator) + "|;")) {
            String p = part.trim();
            if (!p.isEmpty()) {
                out.add(Paths.get(p).toAbsolutePath().normalize());
            }
        }
        return out;
    }

    /** 只读 HTTP 服务：REST 查询 API + 可选静态前端托管，面向免费云部署。 */
    private static int serve(Args a) throws Exception {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        int port;
        if (a.option("port").isPresent()) {
            port = a.intOption("port", 7860);
        } else {
            // v0.8.17：PORT 环境变量与 --port 同口径校验（此前非数字/越界直接抛 NumberFormatException/英文端口错误）
            port = servePortFromEnv(System.getenv("PORT"));
        }
        String host = a.option("host").orElse(System.getenv().getOrDefault("HOST", "0.0.0.0"));
        Path web = a.option("web").map(p -> Paths.get(p).toAbsolutePath().normalize())
                .orElseGet(() -> {
                    String envWeb = System.getenv("CODEGRAPH_WEB_DIR");
                    if (envWeb != null && !envWeb.isBlank()) {
                        return Paths.get(envWeb).toAbsolutePath().normalize();
                    }
                    Path localWeb = Paths.get("web").toAbsolutePath().normalize();
                    return Files.isRegularFile(localWeb.resolve("index.html")) ? localWeb : null;
                });
        String cors = a.option("cors").orElse(System.getenv().getOrDefault("CODEGRAPH_CORS_ORIGIN", "*"));
        new HttpServerRunner(db, web, host, port, cors).runBlocking();
        return 0;
    }

    /** serve 未传 --port 时解析 PORT 环境变量（1..65535；非法值给中文参数错误）。 */
    static int servePortFromEnv(String envPort) {
        if (envPort == null || envPort.isBlank()) {
            return 7860;
        }
        return CommandSpec.checkedInt("PORT", envPort, 7860, 1, 65535);
    }

    private static int mcp(Args a) throws Exception {
        Path db;
        if (a.option("db").isPresent()) {
            db = Paths.get(a.option("db").get()).toAbsolutePath().normalize();
        } else if (a.option("repo").isPresent()) {
            db = Paths.get(a.option("repo").get()).toAbsolutePath().normalize().resolve(".codegraph").resolve("graph.db");
        } else {
            db = CliSupport.dbFromOption(a);
        }
        if (a.flag("http")) {
            // M-4：MCP Streamable HTTP（POST /mcp；可选 Bearer 鉴权与会话管理）
            String host = a.stringOption("host", "127.0.0.1");
            int port = a.intOption("port", 8765);
            String path = a.stringOption("path", "/mcp");
            String token = a.stringOption("token", "");
            if (token.isBlank()) {
                token = System.getenv().getOrDefault("CODEGRAPH_MCP_TOKEN", "");
            }
            if (!Files.isRegularFile(db)) {
                throw new IllegalArgumentException("图谱库不存在或不是普通文件: " + db + "；请先执行 codegraph index <repo>");
            }
            new McpHttpEndpoint(db, host, port, path, token).run();
            return 0;
        }
        new McpServerRunner(db).run();
        return 0;
    }

    private static int explore(Args a) {
        String query = a.positional(0, null);
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("用法: codegraph explore <query> [--db <file>] [--limit N] [--no-source] [--detail brief|normal|full] [--mode auto|symbol|flow|area|fts|docs] [--compact] [--max-tokens N]");
        }
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), CliSupport.dbDisplay(db));
            CliSupport.printJson(svc.explore(query, a.intOption("limit", 8), !a.flag("no-source"),
                    a.stringOption("detail", "normal"), a.stringOption("mode", "auto"),
                    a.intOption("max-tokens", 0), a.flag("compact")));
        }
        return 0;
    }

    private static int callers(Args a) {
        String symbol = a.positional(0, null);
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("用法: codegraph callers <symbol> [--db <file>] [--depth N] [--limit N] [--compact] [--max-tokens N]");
        }
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), CliSupport.dbDisplay(db));
            return printOutcome(svc.callers(symbol, a.intOption("depth", 1), a.intOption("limit", 50),
                    a.intOption("max-tokens", 0), a.flag("compact"), includeImplementations(a)));
        }
    }

    private static int impact(Args a) {
        String symbol = a.positional(0, null);
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("用法: codegraph impact <symbol> [--db <file>] [--depth N] [--limit N] [--compact] [--max-tokens N]");
        }
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), CliSupport.dbDisplay(db));
            return printOutcome(svc.impact(symbol, a.intOption("depth", 3), a.intOption("limit", 100),
                    a.intOption("max-tokens", 0), a.flag("compact"), includeImplementations(a)));
        }
    }

    private static int affectedTests(Args a) {
        String symbol = a.positional(0, null);
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("用法: codegraph affected-tests <symbol> [--db <file>] [--depth N] [--limit N] [--compact] [--max-tokens N] [--coverage <jacoco.xml|dir|@stored>] [--shadow]");
        }
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), CliSupport.dbDisplay(db));
            return printOutcome(svc.affectedTests(symbol, a.intOption("depth", 4), a.intOption("limit", 100),
                    a.intOption("max-tokens", 0), a.flag("compact"), includeImplementations(a),
                    coverageSpec(a), a.flag("shadow")));
        }
    }

    /** --coverage：带值=指定报告/目录/label=path；裸 --coverage 或 @stored=库内已导入覆盖率；未出现=null。 */
    private static String coverageSpec(Args a) {
        if (a.option("coverage").isPresent()) {
            return a.option("coverage").get();
        }
        return a.flag("coverage") ? "" : null;
    }

    /** coverage 子命令：import（落库）/ show（库内摘要）/ clear（清空）。 */
    private static int coverage(Args a) {
        String sub = a.positional(0, "show");
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            switch (sub) {
                case "import" -> {
                    String file = a.positional(1, null);
                    if (file == null || file.isBlank()) {
                        throw new IllegalArgumentException("用法: codegraph coverage import <jacoco.xml> [--db <file>] [--test <TestClass|Class#method>] [--reset]");
                    }
                    Path xml = Paths.get(file).toAbsolutePath().normalize();
                    CliSupport.printJson(CoverageLoader.importFile(store, xml, a.option("test").orElse(""), a.flag("reset")));
                }
                case "show", "status" -> CliSupport.printJson(CoverageLoader.storedSummary(store));
                case "clear" -> CliSupport.printJson(Map.of("cleared", store.clearCoverage()));
                default -> throw new IllegalArgumentException(
                        "用法: codegraph coverage <import <jacoco.xml> | show | clear> [--db <file>] [--test <label>] [--reset]");
            }
        }
        return 0;
    }

    /** test-impact：select（=affected-tests + 覆盖率/--shadow）/ publish（导入 per-test 或聚合覆盖率，落库）。 */
    private static int testImpact(Args a) {
        String sub = a.positional(0, "select");
        if (sub.equals("publish")) {
            String file = a.positional(1, null);
            if (file == null || file.isBlank()) {
                throw new IllegalArgumentException("用法: codegraph test-impact publish <jacoco.xml> [--test <TestClass|Class#method>] [--db <file>] [--reset]");
            }
            Path db = CliSupport.dbFromOption(a);
            CliSupport.requireDbExists(db);
            try (Database d = Database.open(db)) {
                GraphStore store = new GraphStore(d);
                Map<String, Object> res = new java.util.LinkedHashMap<>(CoverageLoader.importFile(store,
                        Paths.get(file).toAbsolutePath().normalize(), a.option("test").orElse(""), a.flag("reset")));
                res.put("published", true);
                CliSupport.printJson(res);
            }
            return 0;
        }
        if (!sub.equals("select")) {
            throw new IllegalArgumentException(
                    "用法: codegraph test-impact select <symbol> [--coverage <path>] [--shadow] | test-impact publish <jacoco.xml> [--test <label>]");
        }
        String symbol = a.positional(1, null);
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("用法: codegraph test-impact select <symbol> [--db <file>] [--depth N] [--limit N] [--coverage <path>] [--shadow] [--compact] [--max-tokens N]");
        }
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), CliSupport.dbDisplay(db));
            return printOutcome(svc.affectedTests(symbol, a.intOption("depth", 4), a.intOption("limit", 100),
                    a.intOption("max-tokens", 0), a.flag("compact"), includeImplementations(a),
                    coverageSpec(a), a.flag("shadow")));
        }
    }

    private static int change(Args a) {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        List<String> files = new ArrayList<>();
        if (a.option("files").isPresent()) {
            for (String s : a.stringOption("files", "").split(",")) {
                if (!s.isBlank()) {
                    files.add(s.trim());
                }
            }
            // v0.8.27：--files "," 此前得到空列表并静默退回 git 工作区模式
            if (files.isEmpty()) {
                throw new IllegalArgumentException("参数 --files 不能为空或仅包含分隔符（逗号分隔文件路径）");
            }
        }
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            GraphQueryService svc = new GraphQueryService(store, CliSupport.dbDisplay(db));
            ChangeContextService ccs = new ChangeContextService(store, svc, CliSupport.dbDisplay(db));
            Map<String, Object> res = ccs.changeContext(a.stringOption("base", ""), a.stringOption("head", ""), files,
                    a.intOption("max-tokens", 0), a.flag("compact"), a.flag("markdown"));
            if (a.flag("markdown") && res.get("markdown") instanceof String md) {
                System.out.println(md);
                return res.containsKey("error") ? 1 : 0;
            }
            return printOutcome(res);
        }
    }

    private static int sync(Args a) {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            FreshnessManager fm = new FreshnessManager(store, db);
            Map<String, Object> res = new java.util.LinkedHashMap<>(fm.catchUp(true));
            res.put("repoRoot", store.getMeta("repo_root").orElse(""));
            res.put("indexedAt", store.getMeta("indexed_at").orElse(""));
            res.put("stale", fm.isStale());
            res.put("journalMode", store.journalMode());
            CliSupport.printJson(res);
            // v0.8.13：同步失败（sync-failed / repo-missing / no-index）返回非零退出码，便于脚本/CI 感知
            String reason = String.valueOf(res.get("reason"));
            boolean failed = reason.startsWith("sync-failed") || "repo-missing".equals(reason) || "no-index".equals(reason);
            return failed ? 1 : 0;
        }
    }

    private static int status(Args a) {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            FreshnessManager fm = new FreshnessManager(store, db);
            CliSupport.printJson(fm.status());
        }
        return 0;
    }

    private static int install(Args a) {
        Installer.Options o = new Installer.Options();
        String repo = a.stringOption("repo", "");
        o.repo = repo.isBlank() ? Paths.get("").toAbsolutePath().normalize() : Paths.get(repo).toAbsolutePath().normalize();
        o.client = Installer.Client.parse(a.stringOption("client", "project"));
        o.db = a.stringOption("db", "");
        o.javaExe = a.stringOption("java", "");
        o.jar = a.stringOption("jar", "");
        o.writeRules = a.flag("write-rules");
        o.rulesFile = a.stringOption("rules-file", "");
        o.dryRun = a.flag("dry-run");
        o.uninstall = a.flag("uninstall");
        o.force = a.flag("force");
        o.launcher = a.flag("launcher");
        o.ci = a.flag("ci");
        Map<String, Object> res = new Installer().install(o);
        CliSupport.printJson(res);
        // v0.8.13：install 冲突（ok=false）返回非零退出码（与 doctor 一致）
        return Boolean.FALSE.equals(res.get("ok")) ? 1 : 0;
    }

    private static int doctor(Args a) {
        Path repo = a.option("repo").map(p -> Paths.get(p).toAbsolutePath().normalize()).orElse(null);
        Path db = a.option("db")
                .map(p -> Paths.get(p).toAbsolutePath().normalize())
                .orElseGet(() -> (repo != null ? repo : Paths.get("").toAbsolutePath()).resolve(".codegraph").resolve("graph.db").normalize());
        Map<String, Object> res = new Doctor().check(repo, db);
        CliSupport.printJson(res);
        return Boolean.TRUE.equals(res.get("ok")) ? 0 : 1;
    }

    private static int bench(Args a) throws Exception {
        String tasks = a.stringOption("tasks", "");
        if (tasks.isBlank()) {
            throw new IllegalArgumentException("用法: codegraph bench --tasks <file.json> [--db <file>] [--runs N] [--max-tokens N] [--compact]");
        }
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        Map<String, Object> res = Bench.run(db, Paths.get(tasks), a.intOption("runs", 7),
                a.intOption("max-tokens", 4000), a.flag("compact"));
        CliSupport.printJson(res);
        return 0;
    }

    private static int stats(Args a) {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), CliSupport.dbDisplay(db));
            CliSupport.printJson(svc.stats());
        }
        return 0;
    }

    // ------------------------------------------------------------------ P1-4 图分析命令

    private static boolean includeImplementations(Args a) {
        if (a.flag("no-implementations")) {
            return false;
        }
        return boolOption(a, "include-implementations", true);
    }

    private static boolean boolOption(Args a, String name, boolean def) {
        String v = a.stringOption(name, "");
        if (v.isEmpty()) {
            return def;
        }
        return switch (v.trim().toLowerCase()) {
            case "true", "1", "yes", "on" -> true;
            case "false", "0", "no", "off" -> false;
            default -> throw new IllegalArgumentException("--" + name + " 需要 true|false，实际为: " + v);
        };
    }

    private static AnalysisService analysis(Args a, Database d) {
        return new AnalysisService(new GraphStore(d), CliSupport.dbDisplay(CliSupport.dbFromOption(a)));
    }

    private static int cycles(Args a) {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            CliSupport.printJson(analysis(a, d).cycles(a.stringOption("kind", "calls"),
                    a.intOption("min-size", 2), a.intOption("limit", 20)));
        }
        return 0;
    }

    private static int deadCode(Args a) {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            CliSupport.printJson(analysis(a, d).deadCode(a.intOption("limit", 30), a.flag("include-public")));
        }
        return 0;
    }

    private static int hotspots(Args a) {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            CliSupport.printJson(analysis(a, d).hotspots(a.intOption("limit", 20)));
        }
        return 0;
    }

    private static int coupling(Args a) {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            CliSupport.printJson(analysis(a, d).coupling(a.intOption("limit", 20)));
        }
        return 0;
    }

    private static int complexity(Args a) {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            CliSupport.printJson(analysis(a, d).complexity(a.intOption("limit", 20)));
        }
        return 0;
    }

    private static int overview(Args a) {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            CliSupport.printJson(analysis(a, d).overview(a.intOption("limit", 10)));
        }
        return 0;
    }

    private static int report(Args a) throws Exception {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        boolean check = a.flag("check");
        try (Database d = Database.open(db)) {
            AnalysisService svc = analysis(a, d);
            Map<String, Object> res = svc.report(
                    a.intOption("limit", 10), check,
                    a.intOption("max-cycles", 3),
                    doubleOption(a, "min-exact-ratio", 0.8),
                    a.intOption("max-unresolved", 100),
                    a.intOption("max-complexity", 25));
            boolean ok = !Boolean.FALSE.equals(res.get("ok"));
            if (a.flag("html")) {
                // M-5：交互式依赖图（单文件 HTML，内嵌数据，无外部请求）
                Map<String, Object> graph = svc.dependencyGraph(a.intOption("max-nodes", 80));
                Map<String, Object> ov = svc.overview(10);
                @SuppressWarnings("unchecked")
                List<Object> checks = res.get("checks") instanceof List<?> l ? (List<Object>) l : List.of();
                String html = DependencyGraphHtml.render(graph, ov, checks, ok,
                        java.time.OffsetDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString());
                Path out = reportOutput(a, true);
                byte[] htmlBytes = html.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                writeReport(out, htmlBytes);
                CliSupport.printJson(Json.obj("file", out.toString().replace('\\', '/'), "bytes", htmlBytes.length,
                        "nodes", graph.get("nodeCount"), "edges", graph.get("edgeCount"),
                        "totalTypes", graph.get("totalTypes"), "truncated", graph.get("truncated"),
                        "ok", res.get("ok"), "checks", res.get("checks")));
                return check && !ok ? 1 : 0;
            }
            String md = String.valueOf(res.get("markdown"));
            if (a.option("out").isPresent()) {
                writeReport(reportOutput(a, false), md.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            if (a.flag("json")) {
                CliSupport.printJson(res);
            } else {
                System.out.println(md);
            }
            return check && !ok ? 1 : 0;
        }
    }

    /** v0.8.32：--out 指向目录或不可写位置时给中文参数错误（此前抛英文 AccessDeniedException）。 */
    private static Path reportOutput(Args a, boolean htmlMode) {
        Path out = a.option("out").map(p -> Paths.get(p).toAbsolutePath().normalize())
                .orElseGet(() -> htmlMode ? Paths.get("codegraph-report.html").toAbsolutePath().normalize() : null);
        if (out == null) {
            return null;
        }
        if (Files.isDirectory(out)) {
            throw new IllegalArgumentException("输出路径是目录，请指定文件名（--out <file>）: " + CliSupport.dbDisplay(out));
        }
        return out;
    }

    private static void writeReport(Path out, byte[] bytes) {
        try {
            if (out.getParent() != null) {
                Files.createDirectories(out.getParent());
            }
            Files.write(out, bytes);
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("写入报告失败: " + CliSupport.dbDisplay(out) + "（" + e.getMessage() + "）", e);
        }
    }

    private static double doubleOption(Args a, String name, double def) {
        String v = a.stringOption(name, "");
        if (v.isEmpty()) {
            return def;
        }
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--" + name + " 需要是数字，实际为: " + v);
        }
    }

    private static int watch(Args a) throws Exception {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        long interval = a.intOption("interval", 1000);
        int maxPolls = a.intOption("max-polls", 0);
        int maxFailures = a.intOption("max-failures", 0);
        Watcher w = new Watcher(db, interval, maxFailures);
        Map<String, Object> started = new java.util.LinkedHashMap<>();
        started.put("event", "watch-start");
        started.put("db", CliSupport.dbDisplay(db));
        started.put("intervalMs", interval);
        started.put("maxPolls", maxPolls);
        started.put("maxFailures", maxFailures);
        CliSupport.printJson(started);
        System.out.flush();
        int polls = w.run(maxPolls, ev -> {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("event", "sync");
            m.putAll(ev);
            CliSupport.printJson(m);
            System.out.flush();
        });
        Map<String, Object> stopped = new java.util.LinkedHashMap<>();
        stopped.put("event", "watch-stop");
        stopped.put("polls", polls);
        stopped.put("abortedByFailures", w.abortedByFailures());
        stopped.put("consecutiveFailures", w.consecutiveFailures());
        CliSupport.printJson(stopped);
        return w.abortedByFailures() ? 1 : 0;
    }

    /** v0.7.2 M-3：memory/ADR —— 读写仓库内 .codegraph/adr/*.md 并纳入 documents 检索。 */
    private static int memory(Args a) throws Exception {
        String sub = a.positional(0, "list");
        Path repo = a.option("repo").map(p -> Paths.get(p).toAbsolutePath().normalize())
                .orElseGet(() -> Paths.get("").toAbsolutePath().normalize());
        // v0.8.39：--repo 必须是已存在的目录（此前 add 会静默创建目录树写入 ADR，list/show/search 对打错的路径返回空或裸 NoSuchFileException）
        if (!Files.isDirectory(repo)) {
            throw new IllegalArgumentException("仓库目录不存在: " + repo
                    + "（memory 读写仓库内 .codegraph/adr；请传已存在的仓库目录）");
        }
        Path adrDir = repo.resolve(".codegraph").resolve("adr");
        // v0.8.16：未显式 --db 时默认库随 --repo 定位（与 doctor 一致；此前固定当前目录 .codegraph/graph.db）
        Path db = a.option("db")
                .map(p -> Paths.get(p).toAbsolutePath().normalize())
                .orElseGet(() -> repo.resolve(".codegraph").resolve("graph.db"));
        switch (sub) {
            case "add" -> {
                String title = a.positional(1, null);
                if (title != null) {
                    // v0.8.15：标题换行折叠为空格，避免破坏 frontmatter 与 # 标题（此前只给 frontmatter 替换了 \n）
                    title = title.replaceAll("\\s*\\r?\\n\\s*", " ").trim();
                }
                // v0.8.39：--content 与 --file 同时给出时报错（此前非空白 --content 会静默忽略 --file）
                if (a.option("content").isPresent() && a.option("file").isPresent()) {
                    throw new IllegalArgumentException("参数 --content 与 --file 只能二选一（ADR 正文来源唯一）");
                }
                String content = a.stringOption("content", "");
                if (content.isBlank() && a.option("file").isPresent()) {
                    Path src = Paths.get(a.option("file").get()).toAbsolutePath().normalize();
                    if (!Files.isRegularFile(src)) {
                        throw new IllegalArgumentException("--file 不存在或不是普通文件: " + src);
                    }
                    // v0.8.14：ADR/笔记与源码一样按 UTF-8→GBK 回退读取，避免 GBK 文件抛 MalformedInputException
                    content = Text.read(src);
                }
                if (title == null || title.isBlank() || content.isBlank()) {
                    throw new IllegalArgumentException("用法: codegraph memory add <title> (--content <text> | --file <md>) [--symbols k1,k2] [--repo <dir>]");
                }
                Files.createDirectories(adrDir);
                String slug = title.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
                if (slug.isBlank()) {
                    slug = "adr";
                }
                // v0.8.8：按已有最大编号 +1 生成，避免删除中间 ADR 后按文件数计数导致编号冲突
                int maxId = 0;
                try (java.util.stream.Stream<Path> list = Files.list(adrDir)) {
                    for (Path x : list.filter(p -> p.getFileName().toString().endsWith(".md") && Files.isRegularFile(p)).toList()) {
                        String name = x.getFileName().toString();
                        int dash = name.indexOf('-');
                        String prefix = dash > 0 ? name.substring(0, dash) : "";
                        if (prefix.length() == 4 && prefix.chars().allMatch(Character::isDigit)) {
                            maxId = Math.max(maxId, Integer.parseInt(prefix));
                        }
                    }
                }
                String id = String.format("%04d", maxId + 1);
                Path file = adrDir.resolve(id + "-" + slug + ".md");
                // v0.8.15：--symbols 逐项去空白并丢弃空项（" a , , b " → "a, b"；此前原样写进 frontmatter 与 JSON）
                List<String> symbolList = new ArrayList<>();
                for (String s : a.stringOption("symbols", "").split(",")) {
                    if (!s.isBlank()) {
                        symbolList.add(s.trim());
                    }
                }
                String symbols = String.join(", ", symbolList);
                String md = "---\ntitle: " + title + "\ndate: " + java.time.LocalDate.now() + "\n"
                        + (symbols.isBlank() ? "" : "symbols: " + symbols + "\n") + "---\n\n# " + title + "\n\n" + content + "\n";
                Files.writeString(file, md);
                boolean indexed = false;
                if (Files.isRegularFile(db)) {
                    try (Database d = Database.open(db)) {
                        new GraphStore(d).rebuildDocuments(repo);
                        indexed = true;
                    }
                }
                Map<String, Object> out = new java.util.LinkedHashMap<>();
                out.put("action", "created");
                out.put("id", id);
                out.put("file", file.toString().replace('\\', '/'));
                out.put("title", title);
                out.put("symbols", symbolList);
                out.put("indexed", indexed);
                out.put("hint", indexed
                        ? "已写入 .codegraph/adr 并纳入 documents（explore --mode docs 可检索）"
                        : "已写入 .codegraph/adr；图谱库不在默认位置，下次 codegraph index 会自动纳入");
                CliSupport.printJson(out);
                return 0;
            }
            case "list" -> {
                List<Object> items = new ArrayList<>();
                if (Files.isDirectory(adrDir)) {
                    try (java.util.stream.Stream<Path> list = Files.list(adrDir)) {
                        for (Path f : list.filter(x -> x.getFileName().toString().endsWith(".md") && Files.isRegularFile(x)).sorted().toList()) {
                            String name = f.getFileName().toString();
                            String title = readAdrTitle(f, name);
                            String fileId = name.length() > 4 && name.substring(0, 4).matches("\\d{4}") ? name.substring(0, 4) : name;
                            items.add(Json.obj("id", fileId, "title", title,
                                    "file", repo.relativize(f).toString().replace('\\', '/')));
                        }
                    }
                }
                CliSupport.printJson(Json.obj("repo", repo.toString().replace('\\', '/'), "count", items.size(), "items", items));
                return 0;
            }
            case "show" -> {
                String id = a.positional(1, null);
                if (id == null || id.isBlank()) {
                    throw new IllegalArgumentException("用法: codegraph memory show <id|file> [--repo <dir>]");
                }
                Path file = findAdr(adrDir, id);
                if (file == null) {
                    throw new IllegalArgumentException("未找到 ADR: " + id + "（在 " + adrDir + " 下）");
                }
                CliSupport.printJson(Json.obj("id", file.getFileName().toString(),
                        "file", repo.relativize(file).toString().replace('\\', '/'),
                        "content", Text.read(file)));
                return 0;
            }
            case "search" -> {
                String query = a.positional(1, null);
                if (query == null || query.isBlank()) {
                    throw new IllegalArgumentException("用法: codegraph memory search <query> [--repo <dir>] [--db <file>]");
                }
                if (Files.isRegularFile(db)) {
                    try (Database d = Database.open(db)) {
                        CliSupport.printJson(Json.obj("query", query,
                                "documents", new GraphStore(d).searchDocuments(query, 10)));
                        return 0;
                    }
                }
                List<Object> hits = new ArrayList<>();
                // v0.8.11：目录流用 try-with-resources 关闭；跳过名为 *.md 的目录等非普通文件，避免 readString 抛异常
                Path searchDir = Files.isDirectory(adrDir) ? adrDir : repo;
                try (java.util.stream.Stream<Path> list = Files.list(searchDir)) {
                    for (Path f : list.filter(Files::isRegularFile)
                            .filter(p -> p.getFileName().toString().endsWith(".md")).sorted().toList()) {
                        String text = Text.read(f);
                        if (text.toLowerCase(java.util.Locale.ROOT).contains(query.toLowerCase(java.util.Locale.ROOT))) {
                            hits.add(Json.obj("file", f.toString().replace('\\', '/'), "title", readAdrTitle(f, f.getFileName().toString())));
                        }
                    }
                }
                CliSupport.printJson(Json.obj("query", query, "documents", hits));
                return 0;
            }
            default -> throw new IllegalArgumentException("用法: codegraph memory <add <title> --content|--file | list | show <id> | search <query>> [--repo <dir>] [--db <file>]");
        }
    }

    private static String readAdrTitle(Path f, String fallback) {
        try {
            for (String line : Text.read(f).split("\\R")) {
                String t = line.trim();
                if (t.startsWith("# ")) {
                    return t.substring(2).trim();
                }
            }
        } catch (Exception ignored) {
            // 忽略
        }
        return fallback;
    }

    private static Path findAdr(Path adrDir, String id) {
        if (!Files.isDirectory(adrDir)) {
            return null;
        }
        try (java.util.stream.Stream<Path> list = Files.list(adrDir)) {
            return list.filter(x -> x.getFileName().toString().endsWith(".md") && Files.isRegularFile(x))
                    .filter(x -> x.getFileName().toString().equals(id) || x.getFileName().toString().startsWith(id + "-"))
                    .sorted().findFirst().orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    /** v0.7.2/v0.7.2：多仓 workspace 清单（init / list / status / add / remove / exclude / unexclude）。 */
    private static int workspace(Args a) throws Exception {
        String sub = a.positional(0, "list");
        String arg1 = a.positional(1, null);
        String arg2 = a.positional(2, null);
        switch (sub) {
            case "init" -> {
                Path root = workspaceDir(arg1);
                // v0.8.18：显式 --depth 优先于 --deep（此前 --deep 无条件覆盖 --depth N）
                int depth = workspaceDepth(a, 1);
                boolean existed = Workspace.manifestExists(root);
                // v0.8.52：清单存在但无法解析时：无 --force 报错未修改；--force 覆盖前尽量恢复旧 exclude（避免重配排除规则）
                Workspace.Manifest old = null;
                List<String> excludes = List.of();
                boolean excludesRecovered = false;
                if (existed) {
                    try {
                        old = Workspace.read(root).orElse(null);
                        excludes = old == null ? List.of() : old.excludes();
                    } catch (IllegalArgumentException ex) {
                        if (!a.flag("force")) {
                            throw new IllegalArgumentException("workspace 清单格式非法，未修改: " + CliSupport.dbDisplay(Workspace.manifestPath(root))
                                    + "（需为合法 JSON 且包含 repos 数组）；请修复该文件，或加 --force 覆盖重建清单");
                        }
                        excludes = Workspace.recoverExcludes(root);
                        excludesRecovered = !excludes.isEmpty();
                    }
                }
                if (existed && !a.flag("force")) {
                    CliSupport.printJson(Json.obj("action", "exists", "root", CliSupport.dbDisplay(root),
                            "manifest", CliSupport.dbDisplay(Workspace.manifestPath(root)), "repos", repoList(old.repos()),
                            "excludes", old.excludes(), "hint", "清单已存在，未修改；需要重新扫描（--deep/--depth 生效）请加 --force"));
                    return 0;
                }
                // v0.8.19：先判断清单是否存在再扫描；此前嵌套仓库清单用默认深度重复 init 会报「未发现 Java 子仓库」而非 exists
                List<Workspace.Repo> repos = Workspace.discover(root, depth);
                if (repos.isEmpty()) {
                    throw new IllegalArgumentException("未在 " + root + " 下发现 Java 子仓库（需要 pom.xml / build.gradle / src/main/java 或浅层 .java 文件）；"
                            + "嵌套目录可用 codegraph workspace init " + root + " --deep（或 --depth N）或 codegraph workspace add <相对路径> " + root);
                }
                Workspace.write(root, repos, excludes);
                CliSupport.printJson(Json.obj("action", existed ? "updated" : "created", "root", CliSupport.dbDisplay(root),
                        "manifest", CliSupport.dbDisplay(Workspace.manifestPath(root)), "depth", depth, "repos", repoList(repos),
                        "excludes", excludes, "excludesRecovered", excludesRecovered,
                        "hint", "下一步：codegraph index " + root + " --full（只索引清单内仓库，跨仓引用在同一图谱内解析）；"
                                + "随后 codegraph workspace status " + root));
                return 0;
            }
            case "list" -> {
                Path root = workspaceDir(arg1);
                Workspace.Manifest m = requireManifest(root, "workspace list");
                CliSupport.printJson(Json.obj("root", CliSupport.dbDisplay(root),
                        "manifest", CliSupport.dbDisplay(Workspace.manifestPath(root)),
                        "repos", repoList(m.repos()), "excludes", m.excludes()));
                return 0;
            }
            case "status" -> {
                Path root = workspaceDir(arg1);
                boolean manifestFile = Workspace.manifestExists(root);
                Workspace.Manifest m = null;
                String manifestReadError = null;
                if (manifestFile) {
                    try {
                        m = Workspace.read(root).orElse(null);
                    } catch (IllegalArgumentException ex) {
                        manifestReadError = ex.getMessage();
                    }
                }
                Path db = a.option("db").map(p -> Paths.get(p).toAbsolutePath().normalize())
                        .orElseGet(() -> root.resolve(".codegraph").resolve("graph.db"));
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("root", CliSupport.dbDisplay(root));
                out.put("manifest", m == null ? null : CliSupport.dbDisplay(Workspace.manifestPath(root)));
                out.put("repos", m == null ? List.of() : repoList(m.repos()));
                out.put("excludes", m == null ? List.of() : m.excludes());
                if (m == null && manifestFile) {
                    // v0.8.52：清单文件存在但解析失败时明确报错（索引会失败终止，不再静默按全目录索引）
                    out.put("manifest", CliSupport.dbDisplay(Workspace.manifestPath(root)));
                    out.put("manifestError", (manifestReadError != null ? manifestReadError
                            : "workspace 清单格式非法，无法解析: " + CliSupport.dbDisplay(Workspace.manifestPath(root))
                            + "（需为合法 JSON 且包含 repos 数组）")
                            + "；索引会失败终止，请修复该文件或重新执行 workspace init");
                }
                if (Files.isRegularFile(db)) {
                    try (Database d = Database.open(db)) {
                        GraphStore store = new GraphStore(d);
                        out.put("db", CliSupport.dbDisplay(db));
                        store.getMeta("repo_root").ifPresent(v -> out.put("indexedRoot", v));
                        store.getMeta("indexed_at").ifPresent(v -> out.put("indexedAt", v));
                        out.put("index", Workspace.summary(store));
                    }
                } else {
                    out.put("db", CliSupport.dbDisplay(db));
                    out.put("index", null);
                    out.put("hint", "尚未建立图谱：执行 codegraph index " + root + " --full");
                }
                // v0.8.3：检测未列入清单的 Java 仓库；v0.8.52 起默认最多 3 层（此前 2 层），--depth 1..5 可调
                int scanDepth = workspaceDepth(a, 3);
                List<Object> unlisted = new ArrayList<>();
                Set<String> listed = new LinkedHashSet<>();
                if (m != null) {
                    for (Workspace.Repo r : m.repos()) {
                        listed.add(Workspace.normPath(r.path()));
                    }
                }
                if (!(m == null && manifestFile)) {
                    for (Workspace.Repo r : Workspace.discover(root, scanDepth)) {
                        // v0.8.14：已被 excludes 明确排除的仓库不算「未列入清单」（否则 status 会建议把故意排除的仓库 add 回来）
                        if (!listed.contains(Workspace.normPath(r.path()))
                                && !Workspace.isExcluded(r.path(), m == null ? List.of() : m.excludes())) {
                            unlisted.add(Json.obj("name", r.name(), "path", r.path()));
                        }
                    }
                }
                if (!unlisted.isEmpty()) {
                    out.put("unlisted", unlisted);
                }
                if (m == null && manifestFile) {
                    out.put("hint", "workspace 清单格式非法: 见 manifestError；请修复 " + Workspace.MANIFEST_REL + " 或重新执行 codegraph workspace init " + root);
                } else if (m == null) {
                    out.put("hint", "未找到 " + Workspace.MANIFEST_REL + "；可先执行 codegraph workspace init " + root
                            + "（嵌套目录用 --deep）或 workspace add <相对路径> " + root);
                } else if (!unlisted.isEmpty()) {
                    out.put("hint", "检测到未列入清单的 Java 仓库（unlisted）；可执行 workspace add <path> " + root
                            + " 或 workspace init " + root + " --deep --force 重新扫描（嵌套更深时用 workspace status " + root + " --deep/--depth N 复查）");
                }
                CliSupport.printJson(out);
                return 0;
            }
            case "add" -> {
                if (arg1 == null || arg1.isBlank()) {
                    throw new IllegalArgumentException("用法: codegraph workspace add <相对路径> [workspace-dir] [--force]");
                }
                Path root = workspaceDir(arg2);
                String rawAdd = arg1.trim();
                // v0.8.37：绝对路径检查必须在 normPath 之前（normPath 会剥掉前导 /，POSIX 绝对路径曾被当成相对路径）
                if (looksAbsolutePath(rawAdd)) {
                    throw new IllegalArgumentException("workspace add 需要相对 workspace 根的仓库路径（不支持绝对路径或 ..）: " + arg1);
                }
                String rel = Workspace.normPath(arg1);
                // v0.8.12：检查任意路径段是否为 ..（此前只挡开头的 ..，group/../liba 会写入永远匹配不到范围的清单条目）
                boolean dotDot = false;
                for (String seg : rel.split("/")) {
                    if ("..".equals(seg)) {
                        dotDot = true;
                        break;
                    }
                }
                if (Path.of(rel).isAbsolute() || dotDot || rel.startsWith("/")) {
                    throw new IllegalArgumentException("workspace add 需要相对 workspace 根的仓库路径（不支持绝对路径或 ..）: " + arg1);
                }
                if (rel.isEmpty() || ".".equals(rel)) {
                    throw new IllegalArgumentException("workspace add 不支持把 workspace 根目录本身添加为仓库；请指定子目录（如 group/liba）");
                }
                Path target = root.resolve(rel);
                if (!Files.isDirectory(target)) {
                    throw new IllegalArgumentException("仓库目录不存在: " + target);
                }
                // v0.7.4：校验目录像 Java 仓库（--force 可跳过）；拒绝与已有仓库路径重叠（嵌套包含/被包含）
                if (!Workspace.isRepoDir(target) && !a.flag("force")) {
                    throw new IllegalArgumentException("目录不像 Java 仓库（需要 pom.xml / build.gradle / src/main/java 或浅层 .java 文件）: "
                            + rel + "；确认要加入可加 --force");
                }
                // v0.8.37：清单存在但无法解析时报错，不再静默覆盖（此前 orElse(空清单) 会丢掉原有仓库与 exclude）
                Workspace.Manifest base = requireManifestOrEmpty(root, "workspace add");
                // v0.8.41：大小写不敏感文件系统（Windows）上按忽略大小写判重（此前 Shop/shop 会被当成两个仓库）
                boolean existed = base.repos().stream().anyMatch(r -> Workspace.sameRelPath(r.path(), rel));
                if (existed) {
                    CliSupport.printJson(Json.obj("action", "exists", "root", CliSupport.dbDisplay(root),
                            "repos", repoList(base.repos()), "excludes", base.excludes(), "hint", "仓库已在清单中"));
                    return 0;
                }
                for (Workspace.Repo r : base.repos()) {
                    String p = Workspace.normPath(r.path());
                    if (p.isEmpty() || ".".equals(p)) {
                        continue;
                    }
                    // v0.8.41：重叠校验在大小写不敏感文件系统上忽略大小写（Group/liba 与 group/liba 不再漏判）
                    if (Workspace.overlapsRel(rel, p)) {
                        throw new IllegalArgumentException("与清单中已有仓库 " + r.name() + "（" + p + "）路径重叠；"
                                + "若确需拆分请先 codegraph workspace remove " + r.name() + " " + root);
                    }
                }
                Workspace.Manifest next = Workspace.withRepo(base, rel);
                Workspace.write(root, next.repos(), next.excludes());
                CliSupport.printJson(Json.obj("action", "added", "root", CliSupport.dbDisplay(root),
                        "repos", repoList(next.repos()), "excludes", next.excludes(),
                        "hint", "已加入清单；执行 codegraph index " + root + " --full 或 sync 使其生效"));
                return 0;
            }
            case "remove" -> {
                if (arg1 == null || arg1.isBlank()) {
                    throw new IllegalArgumentException("用法: codegraph workspace remove <name|path> [workspace-dir]");
                }
                Path root = workspaceDir(arg2);
                Workspace.Manifest base = requireManifest(root, "workspace remove");
                // v0.8.37：旧清单里可能有同名仓库；v0.8.52：默认要求改用路径，显式 --all 才一次删除全部同名条目
                String key = Workspace.normPath(arg1);
                List<Workspace.Repo> matches = new ArrayList<>();
                // v0.8.41：name/path 匹配在大小写不敏感文件系统上忽略大小写（remove shop 能匹配 Shop）
                for (Workspace.Repo r : base.repos()) {
                    if (Workspace.sameRepoName(r.name(), arg1) || Workspace.sameRelPath(r.path(), key)) {
                        matches.add(r);
                    }
                }
                if (matches.size() > 1 && !a.flag("all")) {
                    throw new IllegalArgumentException("匹配到多个仓库（" + matches.stream().map(Workspace.Repo::path).toList()
                            + "）；请改用仓库路径指定: codegraph workspace remove <path> " + root
                            + "，或加 --all 删除全部同名条目");
                }
                Workspace.Manifest next = Workspace.withoutRepo(base, arg1);
                if (next.repos().size() == base.repos().size()) {
                    throw new IllegalArgumentException("清单中没有仓库: " + arg1 + "（可选: "
                            + base.repos().stream().map(Workspace.Repo::name).toList() + "）");
                }
                Workspace.write(root, next.repos(), next.excludes());
                CliSupport.printJson(Json.obj("action", "removed", "removed", arg1, "removedCount", matches.size(),
                        "root", CliSupport.dbDisplay(root),
                        "repos", repoList(next.repos()), "excludes", next.excludes(),
                        "hint", "已从清单移除；执行 codegraph index " + root + " --full（或 sync）后其文件与符号会从图谱移除"));
                return 0;
            }
            case "exclude", "unexclude" -> {
                if (arg1 == null || arg1.isBlank()) {
                    throw new IllegalArgumentException("用法: codegraph workspace " + sub + " <相对路径|glob> [workspace-dir]"
                            + "（例: appb/src/main/java/demo/Util.java、appb/**、**/Util.java）");
                }
                Path root = workspaceDir(arg2);
                // v0.8.37：排除模式必须是相对 workspace 根的路径/glob（normPath 会剥掉前导 /，绝对路径需在归一化前拦掉）
                if (looksAbsolutePath(arg1.trim())) {
                    throw new IllegalArgumentException("workspace " + sub + " 需要相对 workspace 根的路径或 glob（不支持绝对路径）: " + arg1);
                }
                Workspace.Manifest base = requireManifest(root, "workspace " + sub);
                String pat = Workspace.normPath(arg1);
                Workspace.Manifest next = "exclude".equals(sub) ? Workspace.withExclude(base, pat) : Workspace.withoutExclude(base, pat);
                boolean changed = !next.excludes().equals(base.excludes());
                if ("unexclude".equals(sub) && !changed) {
                    throw new IllegalArgumentException("排除列表中没有: " + pat + "（当前: " + base.excludes() + "）");
                }
                if (changed) {
                    Workspace.write(root, next.repos(), next.excludes());
                }
                CliSupport.printJson(Json.obj("action", changed ? ("exclude".equals(sub) ? "added" : "removed") : "unchanged",
                        "pattern", pat, "root", CliSupport.dbDisplay(root), "excludes", next.excludes(),
                        "hint", changed ? "重新执行 codegraph index " + root + " --full（或 sync）使排除生效；被排除文件不再索引、不再计入冲突"
                                : "该模式已在排除列表中"));
                return 0;
            }
            default -> throw new IllegalArgumentException(
                    "用法: codegraph workspace init [dir] [--force] [--deep] [--depth 1..5] | list [dir] | status [dir] [--deep] [--depth 1..5] | add <repo-path> [dir] [--force] | remove <name|path> [dir] [--all] | exclude <pattern> [dir] | unexclude <pattern> [dir]");
        }
    }

    /** v0.8.18：workspace 扫描深度——显式 --depth 优先于 --deep；--deep 仅在未指定 --depth 时等价 3。 */
    static int workspaceDepth(Args a, int def) {
        int v = a.option("depth").isPresent() ? a.intOption("depth", def) : (a.flag("deep") ? 3 : def);
        if (v < 1 || v > 5) {
            throw new IllegalArgumentException("--depth 需要 1..5（" + (def == 1 ? "1=仅直接子目录，" : "默认 " + def + "，")
                    + "--deep 等价 3），当前: " + v);
        }
        return v;
    }

    private static Path workspaceDir(String arg) {
        // v0.8.30：显式空 workspace 目录此前回退当前目录，可能误初始化/修改当前目录清单；省略参数才默认当前目录
        if (arg != null && arg.isBlank()) {
            throw new IllegalArgumentException("workspace 目录不能为空");
        }
        Path root = (arg == null ? Paths.get("") : Paths.get(arg)).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IllegalArgumentException("workspace 目录不存在: " + root);
        }
        return root;
    }

    private static Workspace.Manifest requireManifest(Path root, String cmd) {
        Workspace.Manifest m = readManifestOrFail(root, cmd);
        if (m == null) {
            throw new IllegalArgumentException(
                    "未找到 " + Workspace.MANIFEST_REL + "（" + CliSupport.dbDisplay(root) + "）；先执行 codegraph workspace init " + root
                            + " 或 workspace add <相对路径> " + root + "（" + cmd + "）");
        }
        return m;
    }

    /** v0.8.37：workspace add 在清单不存在时允许从空清单开始，但清单存在却无法解析时必须报错（避免覆盖丢失）。 */
    private static Workspace.Manifest requireManifestOrEmpty(Path root, String cmd) {
        Workspace.Manifest m = readManifestOrFail(root, cmd);
        return m != null ? m : new Workspace.Manifest(List.of());
    }

    /** 读取清单：不存在返回 null；文件存在但无法解析（非法 JSON / 缺 repos 数组）抛中文错误。 */
    private static Workspace.Manifest readManifestOrFail(Path root, String cmd) {
        try {
            return Workspace.read(root).orElse(null);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(e.getMessage() + "；请修复该文件或重新执行 codegraph workspace init（" + cmd + "）", e);
        }
    }

    /** 是否绝对路径（含 POSIX 前导 / 与 Windows 盘符写法；在 normPath 之前判断）。 */
    static boolean looksAbsolutePath(String raw) {
        if (raw == null || raw.isEmpty()) {
            return false;
        }
        if (raw.startsWith("/") || raw.startsWith("\\")) {
            return true;
        }
        if (raw.length() >= 2 && raw.charAt(1) == ':' && Character.isLetter(raw.charAt(0))) {
            return true;
        }
        try {
            return Path.of(raw).isAbsolute();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static List<Object> repoList(List<Workspace.Repo> repos) {
        List<Object> items = new ArrayList<>();
        for (Workspace.Repo r : repos) {
            items.add(Json.obj("name", r.name(), "path", r.path()));
        }
        return items;
    }

    private static void printUsage() {
        System.out.println("""
                CodeGraph MCP - Java 代码图谱与 MCP Server

                用法:
                  codegraph index <repo> [--db <file>] [--full] [--resolver fast|auto|solver|jdt|scip] [--classpath <p1;p2>] [--scip <index.scip>]
                                                                       建立/增量同步代码图谱（默认 <repo>/.codegraph/graph.db）；
                                                                       默认 auto=Symbol Solver（EXACT）+ fast 兜底；fast=纯 AST 启发式；
                                                                       jdt=Eclipse JDT 绑定解析（批量 createASTs；完整接管继承/调用/类型引用/覆写，无 Lombok 时不再启用 Symbol Solver）；scip=导入 scip-java 的 index.scip（失败自动回退 auto 并记 fallback）
                                                                       --classpath 指定额外 jar/classes（也可自动发现 lib/*.jar、target/classes）
                  codegraph mcp [--db <file>] [--repo <dir>] [--http [--host ip] [--port N] [--path /mcp] [--token T]]
                                                                       启动 MCP server：默认 stdio；--http 为 Streamable HTTP 端点（POST /mcp，可选 Bearer 鉴权）
                  codegraph serve [--db <file>] [--port N] [--host ip]  启动只读 HTTP 服务（REST API + CORS + 可选静态前端）
                                 [--web <dir>] [--cors <origin>]       端口优先级：--port > 环境变量 PORT > 7860；适合 Render / HF Spaces
                  codegraph explore <query> [--limit N] [--no-source] [--detail brief|normal|full] [--mode auto|symbol|flow|area|fts|docs] [--compact] [--max-tokens N]
                  codegraph callers <symbol> [--depth N] [--limit N] [--compact] [--max-tokens N]
                  codegraph impact <symbol> [--depth N] [--limit N] [--compact] [--max-tokens N]
                  codegraph affected-tests <symbol> [--depth N] [--limit N] [--compact] [--max-tokens N]
                                           [--coverage <jacoco.xml|dir|@stored>] [--shadow]
                                                                       受影响测试（静态可达 + JaCoCo 覆盖率证据）：tests[].reason=static|coverage|both，
                                                                       输出 confidence / runAllFallback / caveat；--shadow 附建议集 vs 全量集差异
                  codegraph coverage import <jacoco.xml> [--test <TestClass|Class#method>] [--reset]
                                                                       导入 JaCoCo XML 到图谱库（方法级覆盖→符号 key）；--test 表示按该测试归因（per-test）
                  codegraph coverage show | clear                      查看库内覆盖率摘要 / 清空
                  codegraph test-impact select <symbol> [--coverage <path>] [--shadow]
                  codegraph test-impact publish <jacoco.xml> [--test <label>] [--reset]
                                                                       select=受影响测试选择（同 affected-tests）；publish=导入覆盖率（落库）
                  codegraph change [--base <ref>] [--head <ref>] [--files a,b] [--markdown] [--compact] [--max-tokens N]
                                                                       git 改动上下文：变更符号→影响→测试→最小阅读集→风险分级
                  codegraph stats                                      查看图谱统计（含 edgesByTier / unresolvedRefs / coverage）
                  codegraph sync                                       增量同步图谱（按图谱库记录的 repo_root 定位仓库，带单写者锁）
                  codegraph status                                     查看图谱新鲜度 / 待同步改动 / 索引锁 / journal_mode
                  codegraph install [--client project|claude-code|cursor|vscode] [--repo <dir>] [--db <file>]
                                    [--write-rules] [--rules-file NAME] [--dry-run] [--uninstall] [--force] [--launcher]
                                                                       写入仓库内 MCP 配置（默认 <repo>/.mcp.json，不触碰全局个人目录）；
                                                                       幂等合并，冲突默认不覆盖；--write-rules 写入 AGENTS.md/CLAUDE.md 围栏段
                                                                       --launcher 写入 Start 启动器（自动定位 JDK 21，避免绑死便携 JDK 路径）
                  codegraph doctor [--repo <dir>] [--db <file>]         只读自检：JDK / 图谱库 / 覆盖率 / 新鲜度 / 配置与规则
                  codegraph bench --tasks <file.json> [--db <file>] [--runs N] [--max-tokens N] [--compact]
                                                                       进程内基准：按任务集重复查询，输出 P50/P95 延迟、字节数与估算 token
                  codegraph cycles [--kind calls|types|all] [--min-size N] [--limit N]
                                                                       环检测（SCC）：调用环 / 类型继承环
                  codegraph dead-code [--limit N] [--include-public] 死代码候选（无入边且非入口/注解/测试/框架/public）
                  codegraph hotspots [--limit N]                           热点：fanIn × 复杂度
                  codegraph coupling [--limit N]                           包级耦合：Ca/Ce/不稳定性
                  codegraph complexity [--limit N]                         圈复杂度排行
                  codegraph overview [--limit N]                           仓库全景：规模/覆盖率/模块/包/框架/质量
                  codegraph report [--out file.md|file.html] [--check] [--json] [--html] [--max-nodes N] [--limit N]
                                   [--max-cycles N] [--min-exact-ratio R] [--max-unresolved N] [--max-complexity N]
                                                                       Markdown 报告（含 Mermaid 模块图）；--check 按阈值门禁，不通过返回 1
                  codegraph watch [--interval ms] [--max-polls N] [--max-failures N] [--db <file>]
                  codegraph workspace init [dir] [--force] [--deep] [--depth 1..5] | list [dir] | status [dir] [--db <file>] [--deep] [--depth 1..5]
                                   | add <repo-path> [dir] [--force] | remove <name|path> [dir] [--all] | exclude <pattern> [dir] | unexclude <pattern> [dir]
                                                                       多仓 workspace 清单（.codegraph/workspace.json）：init 扫描直接子目录中的 Java 仓库
                                                                       （--deep 等价 --depth 3 递归发现嵌套仓库；遇到仓库目录即停止深入）；
                                                                       add/remove 增删（含嵌套路径；add 校验目录像 Java 仓库且不与已有仓库路径重叠，--force 跳过类型校验）；
                                                                       exclude/unexclude 排除冲突文件（glob）；
                                                                       status 查看索引状态、逐仓计数、跨仓同名（FQN）冲突/隔离与未列入清单的仓库（unlisted；默认扫 3 层，--deep/--depth N 可加深）；有清单时只索引清单内仓库
                  codegraph memory add <title> (--content <text> | --file <md>) [--symbols k1,k2] | list | show <id> | search <query> [--repo <dir>]
                                                                       .codegraph/adr/*.md 决策记录读写与检索（仅写仓库内目录；index 时纳入 documents）
                                                                       轮询仓库改动并自动增量同步（Ctrl-C 退出）

                说明:
                  symbol 支持 全限定名(com.acme.Foo) / Class#method / Class.method / 唯一简单名
                  查询类命令默认读取当前目录 .codegraph/graph.db，可用 --db 指定
                  --max-tokens N: 输出预算（字节/3 估算）；超预算按 源码 → 关系 → 尾部条目 裁剪并附 budget 块
                  --compact: 精简输出（符号压成 key/kind/name/file/line，去源码/关系/签名）
                  --detail: explore 专用；brief 无源码、full 含 javadoc 与更长源码
                  --include-implementations true|false（或 --no-implementations）: callers/impact/affected-tests
                    是否把接口/父类方法经 DISPATCHES_TO 分发的实现方法纳入结果（默认 true）
                """);
    }
}
