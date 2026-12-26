package com.codegraph;

import com.codegraph.analysis.AnalysisService;
import com.codegraph.bench.Bench;
import com.codegraph.cli.Args;
import com.codegraph.cli.CliSupport;
import com.codegraph.coverage.CoverageLoader;
import com.codegraph.graph.ChangeContextService;
import com.codegraph.graph.Database;
import com.codegraph.graph.FreshnessManager;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.install.Doctor;
import com.codegraph.install.Installer;
import com.codegraph.mcp.McpServerRunner;
import com.codegraph.model.IndexResult;
import com.codegraph.watch.Watcher;
import com.codegraph.indexer.ProjectIndexer;
import com.codegraph.indexer.ResolverMode;
import com.codegraph.http.HttpServerRunner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * CodeGraph CLI 入口。
 *
 * <pre>
 *   codegraph index &lt;repo&gt; [--db &lt;file&gt;] [--full] [--resolver fast|auto|solver|jdt|scip] [--classpath &lt;p1;p2&gt;] [--scip &lt;index.scip&gt;]
 *   codegraph mcp   [--db &lt;file&gt;] [--repo &lt;dir&gt;]
 *   codegraph explore &lt;query&gt; [--db &lt;file&gt;] [--limit N] [--no-source] [--detail brief|normal|full] [--compact] [--max-tokens N]
 *   codegraph callers &lt;symbol&gt; [--db &lt;file&gt;] [--depth N] [--limit N] [--compact] [--max-tokens N]
 *   codegraph impact &lt;symbol&gt; [--db &lt;file&gt;] [--depth N] [--limit N] [--compact] [--max-tokens N]
 *   codegraph affected-tests &lt;symbol&gt; [--db &lt;file&gt;] [--depth N] [--limit N] [--compact] [--max-tokens N]
 *                    [--coverage &lt;jacoco.xml|dir|@stored&gt;] [--shadow]
 *   codegraph coverage &lt;import &lt;jacoco.xml&gt;|show|clear&gt; [--db &lt;file&gt;] [--test &lt;label&gt;] [--reset]
 *   codegraph test-impact &lt;select &lt;symbol&gt;|publish &lt;jacoco.xml&gt;&gt; [--coverage &lt;path&gt;] [--shadow] [--test &lt;label&gt;] [--db &lt;file&gt;]
 *   codegraph change [--base &lt;ref&gt;] [--head &lt;ref&gt;] [--files a,b] [--markdown] [--compact] [--max-tokens N]
 *   codegraph sync
 *   codegraph status
 *   codegraph install [--client project|claude-code|cursor|vscode] [--repo &lt;dir&gt;] [--db &lt;file&gt;] [--write-rules] [--dry-run] [--uninstall] [--force]
 *   codegraph doctor [--repo &lt;dir&gt;] [--db &lt;file&gt;]
 *   codegraph bench --tasks &lt;file.json&gt; [--db &lt;file&gt;] [--runs N] [--max-tokens N] [--compact]
 *   codegraph stats [--db &lt;file&gt;]
 *   codegraph cycles [--db &lt;file&gt;] [--kind calls|types|all] [--min-size N] [--limit N]
 *   codegraph dead-code [--db &lt;file&gt;] [--limit N] [--include-public]
 *   codegraph hotspots [--db &lt;file&gt;] [--limit N]
 *   codegraph coupling [--db &lt;file&gt;] [--limit N]
 *   codegraph complexity [--db &lt;file&gt;] [--limit N]
 *   codegraph overview [--db &lt;file&gt;] [--limit N]
 *   codegraph report [--db &lt;file&gt;] [--out &lt;file.md&gt;] [--check] [--json] [--limit N]
 *                    [--max-cycles N] [--min-exact-ratio R] [--max-unresolved N] [--max-complexity N]
 *   codegraph watch [--db &lt;file&gt;] [--interval ms] [--max-polls N]
 * </pre>
 */
public final class Main {

    private static final String VERSION = "0.5.2";

    private Main() {
    }

    public static void main(String[] args) {
        int code;
        try {
            code = run(args);
        } catch (IllegalArgumentException e) {
            System.err.println("[codegraph] " + e.getMessage());
            code = 2;
        } catch (Exception e) {
            System.err.println("[codegraph] 执行失败: " + e);
            if (Boolean.getBoolean("codegraph.debug")) {
                e.printStackTrace();
            }
            code = 1;
        }
        if (code != 0) {
            System.exit(code);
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
            default -> {
                System.err.println("[codegraph] 未知命令: " + cmd);
                printUsage();
                yield 2;
            }
        };
    }

    // ------------------------------------------------------------------ 命令实现

    private static int index(Args a) throws Exception {
        String repo = a.positional(0, null);
        if (repo == null) {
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
            String envPort = System.getenv("PORT");
            port = envPort != null && !envPort.isBlank() ? Integer.parseInt(envPort.trim()) : 7860;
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

    private static int mcp(Args a) throws Exception {
        Path db;
        if (a.option("db").isPresent()) {
            db = Paths.get(a.option("db").get()).toAbsolutePath().normalize();
        } else if (a.option("repo").isPresent()) {
            db = Paths.get(a.option("repo").get()).toAbsolutePath().normalize().resolve(".codegraph").resolve("graph.db");
        } else {
            db = CliSupport.dbFromOption(a);
        }
        new McpServerRunner(db).run();
        return 0;
    }

    private static int explore(Args a) {
        String query = a.positional(0, null);
        if (query == null) {
            throw new IllegalArgumentException("用法: codegraph explore <query> [--db <file>] [--limit N] [--no-source] [--detail brief|normal|full] [--compact] [--max-tokens N]");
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
        if (symbol == null) {
            throw new IllegalArgumentException("用法: codegraph callers <symbol> [--db <file>] [--depth N] [--limit N] [--compact] [--max-tokens N]");
        }
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), CliSupport.dbDisplay(db));
            CliSupport.printJson(svc.callers(symbol, a.intOption("depth", 1), a.intOption("limit", 50),
                    a.intOption("max-tokens", 0), a.flag("compact"), includeImplementations(a)));
        }
        return 0;
    }

    private static int impact(Args a) {
        String symbol = a.positional(0, null);
        if (symbol == null) {
            throw new IllegalArgumentException("用法: codegraph impact <symbol> [--db <file>] [--depth N] [--limit N] [--compact] [--max-tokens N]");
        }
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), CliSupport.dbDisplay(db));
            CliSupport.printJson(svc.impact(symbol, a.intOption("depth", 3), a.intOption("limit", 100),
                    a.intOption("max-tokens", 0), a.flag("compact"), includeImplementations(a)));
        }
        return 0;
    }

    private static int affectedTests(Args a) {
        String symbol = a.positional(0, null);
        if (symbol == null) {
            throw new IllegalArgumentException("用法: codegraph affected-tests <symbol> [--db <file>] [--depth N] [--limit N] [--compact] [--max-tokens N] [--coverage <jacoco.xml|dir|@stored>] [--shadow]");
        }
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), CliSupport.dbDisplay(db));
            CliSupport.printJson(svc.affectedTests(symbol, a.intOption("depth", 4), a.intOption("limit", 100),
                    a.intOption("max-tokens", 0), a.flag("compact"), includeImplementations(a),
                    coverageSpec(a), a.flag("shadow")));
        }
        return 0;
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
                    if (file == null) {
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
            if (file == null) {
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
        if (symbol == null) {
            throw new IllegalArgumentException("用法: codegraph test-impact select <symbol> [--db <file>] [--depth N] [--limit N] [--coverage <path>] [--shadow] [--compact] [--max-tokens N]");
        }
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        try (Database d = Database.open(db)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), CliSupport.dbDisplay(db));
            CliSupport.printJson(svc.affectedTests(symbol, a.intOption("depth", 4), a.intOption("limit", 100),
                    a.intOption("max-tokens", 0), a.flag("compact"), includeImplementations(a),
                    coverageSpec(a), a.flag("shadow")));
        }
        return 0;
    }

    private static int change(Args a) {
        Path db = CliSupport.dbFromOption(a);
        CliSupport.requireDbExists(db);
        List<String> files = new ArrayList<>();
        for (String s : a.stringOption("files", "").split(",")) {
            if (!s.isBlank()) {
                files.add(s.trim());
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
            } else {
                CliSupport.printJson(res);
            }
        }
        return 0;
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
        }
        return 0;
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
        Map<String, Object> res = new Installer().install(o);
        CliSupport.printJson(res);
        return 0;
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
            Map<String, Object> res = analysis(a, d).report(
                    a.intOption("limit", 10), check,
                    a.intOption("max-cycles", 3),
                    doubleOption(a, "min-exact-ratio", 0.8),
                    a.intOption("max-unresolved", 100),
                    a.intOption("max-complexity", 25));
            String md = String.valueOf(res.get("markdown"));
            if (a.option("out").isPresent()) {
                Path out = Paths.get(a.option("out").get()).toAbsolutePath().normalize();
                if (out.getParent() != null) {
                    Files.createDirectories(out.getParent());
                }
                Files.writeString(out, md);
            }
            if (a.flag("json")) {
                CliSupport.printJson(res);
            } else {
                System.out.println(md);
            }
            boolean ok = !Boolean.FALSE.equals(res.get("ok"));
            return check && !ok ? 1 : 0;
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
        Watcher w = new Watcher(db, interval);
        w.run(maxPolls, ev -> {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("event", "sync");
            m.putAll(ev);
            CliSupport.printJson(m);
            System.out.flush();
        });
        return 0;
    }

    private static void printUsage() {
        System.out.println("""
                CodeGraph MCP - Java 代码图谱与 MCP Server

                用法:
                  codegraph index <repo> [--db <file>] [--full] [--resolver fast|auto|solver|jdt|scip] [--classpath <p1;p2>] [--scip <index.scip>]
                                                                       建立/增量同步代码图谱（默认 <repo>/.codegraph/graph.db）；
                                                                       默认 auto=Symbol Solver（EXACT）+ fast 兜底；fast=纯 AST 启发式；
                                                                       jdt=Eclipse JDT 绑定解析（每文件，慢但精确）；scip=导入 scip-java 的 index.scip（失败自动回退 auto 并记 fallback）
                                                                       --classpath 指定额外 jar/classes（也可自动发现 lib/*.jar、target/classes）
                  codegraph mcp [--db <file>] [--repo <dir>]           启动 MCP stdio server（供 Claude Code / Codex / Cursor 接入）
                  codegraph serve [--db <file>] [--port N] [--host ip]  启动只读 HTTP 服务（REST API + CORS + 可选静态前端）
                                 [--web <dir>] [--cors <origin>]       端口优先级：--port > 环境变量 PORT > 7860；适合 Render / HF Spaces
                  codegraph explore <query> [--limit N] [--no-source] [--detail brief|normal|full] [--compact] [--max-tokens N]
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
                                    [--write-rules] [--rules-file NAME] [--dry-run] [--uninstall] [--force]
                                                                       写入仓库内 MCP 配置（默认 <repo>/.mcp.json，不触碰全局个人目录）；
                                                                       幂等合并，冲突默认不覆盖；--write-rules 写入 AGENTS.md/CLAUDE.md 围栏段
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
                  codegraph report [--out file.md] [--check] [--json] [--limit N]
                                   [--max-cycles N] [--min-exact-ratio R] [--max-unresolved N] [--max-complexity N]
                                                                       Markdown 报告（含 Mermaid 模块图）；--check 按阈值门禁，不通过返回 1
                  codegraph watch [--interval ms] [--max-polls N] [--db <file>]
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
