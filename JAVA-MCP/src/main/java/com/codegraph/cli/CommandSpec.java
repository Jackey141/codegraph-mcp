package com.codegraph.cli;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * B1 / M-13：CLI 子命令参数规格（白名单 + 数值范围 + 子命令级帮助）。
 *
 * <p>与 MCP 工具的 schema 约束保持一致，避免拼错参数或非法数值被静默忽略；
 * 数值范围方法同时供 HTTP 只读接口复用，保证三端校验口径统一。
 */
public final class CommandSpec {

    private static final Set<String> COMMON_OPTIONS = Set.of("db");
    private static final Set<String> COMMON_FLAGS = Set.of("help", "h");
    /** 布尔字面量集合（与 Args.BOOL_VALUES / Main.boolOption / MCP ToolArgs.boolValue 同口径）。 */
    private static final Set<String> BOOL_VALUES = Set.of("true", "false", "1", "0", "yes", "no", "on", "off");
    /** 既作选项又允许裸旗标形式的选项（--coverage 裸用=库内覆盖率；--include-implementations 裸用=true）。 */
    private static final Set<String> OPTIONAL_VALUE_FLAGS = Set.of("coverage", "include-implementations");
    /** v0.8.21：显式空值会静默回退默认或落到当前目录的选项（此前 --mode=/--repo=/--web= 等被静默接受）。 */
    private static final Set<String> NON_BLANK_OPTIONS = Set.of(
            "repo", "web", "host", "mode", "detail", "resolver", "files", "scip", "file", "path",
            "client", "rules-file", "tasks", "coverage", "test", "min-exact-ratio", "java", "jar",
            "cors", "token", "base", "head", "kind");

    private record Spec(String usage, Set<String> options, Set<String> flags) {
    }

    private static Map<String, Spec> specs() {
        Map<String, Spec> m = new LinkedHashMap<>();
        m.put("index", new Spec("index <repo> [--db <file>] [--full] [--resolver fast|auto|solver|jdt|scip] [--classpath <p1;p2>] [--scip <index.scip>]",
                Set.of("resolver", "classpath", "scip"), Set.of("full")));
        m.put("mcp", new Spec("mcp [--db <file>] [--repo <dir>] [--http] [--host ip] [--port N] [--path /mcp] [--token <token>]",
                Set.of("repo", "host", "port", "path", "token"), Set.of("http")));
        m.put("serve", new Spec("serve [--db <file>] [--port N] [--host ip] [--web <dir>] [--cors <origin>]",
                Set.of("port", "host", "web", "cors"), Set.of()));
        m.put("explore", new Spec("explore <query> [--db <file>] [--limit N] [--no-source] [--detail brief|normal|full] [--mode auto|symbol|flow|area|fts|docs] [--compact] [--max-tokens N]",
                Set.of("limit", "detail", "mode", "max-tokens"), Set.of("no-source", "compact")));
        for (String cmd : List.of("callers", "impact", "affected-tests")) {
            Set<String> opts = new java.util.HashSet<>(Set.of("depth", "limit", "max-tokens", "include-implementations"));
            Set<String> flags = new java.util.HashSet<>(Set.of("compact", "no-implementations"));
            if (cmd.equals("affected-tests")) {
                opts.add("coverage");
                flags.add("coverage");
                flags.add("shadow");
            }
            m.put(cmd, new Spec(cmd + " <symbol> [--db <file>] [--depth N] [--limit N] [--compact] [--max-tokens N]"
                    + (cmd.equals("affected-tests") ? " [--coverage <jacoco.xml|dir|@stored>] [--shadow]" : ""), opts, flags));
        }
        m.put("coverage", new Spec("coverage import <jacoco.xml> | show | clear [--db <file>] [--test <label>] [--reset]",
                Set.of("test"), Set.of("reset")));
        m.put("test-impact", new Spec("test-impact select <symbol> | publish <jacoco.xml> [--db <file>] [--depth N] [--limit N] [--coverage <path>] [--shadow] [--test <label>] [--reset] [--compact] [--max-tokens N]",
                Set.of("coverage", "test", "depth", "limit", "max-tokens", "include-implementations"),
                Set.of("coverage", "shadow", "reset", "compact", "no-implementations")));
        m.put("change", new Spec("change [--db <file>] [--base <ref>] [--head <ref>] [--files a,b] [--markdown] [--compact] [--max-tokens N]",
                Set.of("base", "head", "files", "max-tokens"), Set.of("markdown", "compact")));
        for (String cmd : List.of("sync", "status", "stats")) {
            m.put(cmd, new Spec(cmd + " [--db <file>]", Set.of(), Set.of()));
        }
        m.put("install", new Spec("install [--client project|claude-code|cursor|vscode] [--repo <dir>] [--db <file>] [--write-rules] [--rules-file NAME] [--ci] [--dry-run] [--uninstall] [--force] [--launcher]",
                Set.of("client", "repo", "java", "jar", "rules-file"),
                Set.of("write-rules", "ci", "dry-run", "uninstall", "force", "launcher")));
        m.put("doctor", new Spec("doctor [--repo <dir>] [--db <file>]", Set.of("repo"), Set.of()));
        m.put("bench", new Spec("bench --tasks <file.json> [--db <file>] [--runs N] [--max-tokens N] [--compact]",
                Set.of("tasks", "runs", "max-tokens"), Set.of("compact")));
        m.put("cycles", new Spec("cycles [--db <file>] [--kind calls|types|all] [--min-size N] [--limit N]",
                Set.of("kind", "min-size", "limit"), Set.of()));
        m.put("dead-code", new Spec("dead-code [--db <file>] [--limit N] [--include-public]",
                Set.of("limit"), Set.of("include-public")));
        for (String cmd : List.of("hotspots", "coupling", "complexity", "overview")) {
            m.put(cmd, new Spec(cmd + " [--db <file>] [--limit N]", Set.of("limit"), Set.of()));
        }
        m.put("report", new Spec("report [--db <file>] [--out file.md|file.html] [--html] [--max-nodes N] [--check] [--json] [--limit N] [--max-cycles N] [--min-exact-ratio R] [--max-unresolved N] [--max-complexity N]",
                Set.of("out", "limit", "max-cycles", "min-exact-ratio", "max-unresolved", "max-complexity", "max-nodes"),
                Set.of("check", "json", "html")));
        m.put("watch", new Spec("watch [--db <file>] [--interval ms] [--max-polls N] [--max-failures N]",
                Set.of("interval", "max-polls", "max-failures"), Set.of()));
        m.put("memory", new Spec("memory add <title> (--content <text> | --file <md>) [--symbols k1,k2] | list | show <id> | search <query> [--repo <dir>] [--db <file>]",
                Set.of("content", "file", "symbols", "repo"), Set.of()));
        m.put("workspace", new Spec("workspace init [dir] [--force] [--deep] [--depth 1..5] | list [dir] | status [dir] [--deep] [--depth 1..5] | add <repo-path> [dir] [--force] | remove <name|path> [dir] [--all] | exclude <pattern> [dir] | unexclude <pattern> [dir]",
                Set.of("depth"), Set.of("force", "deep", "all")));
        return m;
    }

    private static final Map<String, Spec> SPECS = specs();

    private CommandSpec() {
    }

    /** 校验给定子命令的选项与数值范围；不认识的命令交由 Main 处理。 */
    public static void validate(String cmd, Args a) {
        Spec s = SPECS.get(cmd);
        if (s == null) {
            return;
        }
        Set<String> allowedOptions = new TreeSet<>(s.options);
        allowedOptions.addAll(COMMON_OPTIONS);
        Set<String> allowedFlags = new TreeSet<>(s.flags);
        allowedFlags.addAll(COMMON_FLAGS);
        // v0.8.19：仅 --coverage / --include-implementations 允许裸旗标形式；此前把所有选项都加入 allowedFlags，
        // 导致 --limit/--depth/--port 等缺值时被 Args 当成旗标并静默回退默认值
        for (String opt : s.options) {
            if (OPTIONAL_VALUE_FLAGS.contains(opt)) {
                allowedFlags.add(opt);
            }
        }

        for (String k : a.optionNames()) {
            if (!allowedOptions.contains(k)) {
                throw new IllegalArgumentException("未知选项 --" + k + "（" + cmd + " 可用选项: " + allowedOptions + "）");
            }
        }
        for (String f : a.flagNames()) {
            if (!allowedFlags.contains(f)) {
                if (allowedOptions.contains(f)) {
                    throw new IllegalArgumentException("选项 --" + f + " 缺少值（" + cmd + " 用法: " + s.usage + "）");
                }
                throw new IllegalArgumentException("未知选项 --" + f + "（" + cmd + " 可用选项: " + allowedOptions + "）");
            }
        }
        // v0.8.20：空值选项（--db= / --out=）此前落到当前目录，分别报「图谱库不存在: <目录>」或写目录失败
        a.option("db").ifPresent(v -> {
            if (v.isBlank()) {
                throw new IllegalArgumentException("参数 --db 不能为空");
            }
        });
        a.option("out").ifPresent(v -> {
            if (v.isBlank()) {
                throw new IllegalArgumentException("参数 --out 不能为空");
            }
        });
        for (String k : NON_BLANK_OPTIONS) {
            a.option(k).ifPresent(v -> {
                if (v.isBlank()) {
                    throw new IllegalArgumentException("参数 --" + k + " 不能为空");
                }
            });
        }
        checkedInt(a, "max-tokens", 100, 100000);
        checkedInt(a, "depth", 0, 10);
        checkedInt(a, "limit", 1, 1000);
        checkedInt(a, "runs", 1, 100);
        checkedInt(a, "interval", 50, 3600000);
        // v0.8.31：Main.watch 默认 0 且 Watcher.run(0) 表示不限轮询次数，此前下界 1 导致 --max-polls 0 被拒
        checkedInt(a, "max-polls", 0, 100000);
        checkedInt(a, "max-failures", 0, 100000);
        checkedInt(a, "min-size", 2, 100);
        checkedInt(a, "max-cycles", 0, 100);
        checkedInt(a, "max-unresolved", 0, 100000);
        checkedInt(a, "max-complexity", 0, 1000);
        checkedInt(a, "port", 1, 65535);
        checkedInt(a, "max-nodes", 10, 500);
        checkedDouble(a, "min-exact-ratio", 0, 1);
        a.option("include-implementations").ifPresent(v -> {
            // v0.8.16：与 Args/Main.boolOption/ToolArgs 同口径，接受 true/false/1/0/yes/no/on/off（此前只认 true/false）
            if (!BOOL_VALUES.contains(v.trim().toLowerCase(java.util.Locale.ROOT))) {
                throw new IllegalArgumentException("--include-implementations 需要 true 或 false（或 1/0、yes/no、on/off），实际为: " + v);
            }
        });
        validateSubcommandArguments(cmd, s, a);
    }

    /**
     * v0.8.42：位置参数数量上限与子命令级参数作用域校验。
     *
     * <p>此前 CommandSpec 只校验「选项白名单」，多余的位置参数一律静默忽略（explore q1 q2 只查 q1、
     * coverage import a.xml b.xml 只导入 a.xml、install /path/repo 忘了 --repo 会静默装进当前目录）；
     * 带子命令的 memory/workspace/coverage/test-impact 也只按命令级白名单放行选项，
     * 导致 memory list --content x、workspace remove a --force、test-impact publish x.xml --depth 3 等
     * 参数被接受后静默丢弃。
     */
    private static void validateSubcommandArguments(String cmd, Spec s, Args a) {
        List<String> pos = a.positional();
        int maxPos = maxPositionals(cmd, pos);
        if (maxPos >= 0 && pos.size() > maxPos) {
            List<String> extra = new ArrayList<>(pos.subList(maxPos, pos.size()));
            String hint = "install".equals(cmd)
                    ? "install 不接受位置参数，指定仓库目录请用 --repo <目录>"
                    : "含空格的值请用引号括起";
            throw new IllegalArgumentException("多余的位置参数: " + extra + "（" + hint + "；用法: codegraph " + s.usage + "）");
        }

        // 子命令级参数作用域（仅对已知子动词收紧；未知子动词仍由 Main 报「用法」错误）
        String sub = pos.isEmpty() ? defaultSub(cmd) : pos.get(0);
        Set<String> subOpts = null;
        Set<String> subFlags = null;
        switch (cmd) {
            case "memory" -> {
                if (sub.equals("add")) {
                    subOpts = Set.of("content", "file", "symbols", "repo");
                    subFlags = Set.of();
                } else if (Set.of("list", "show", "search").contains(sub)) {
                    subOpts = Set.of("repo");
                    subFlags = Set.of();
                }
            }
            case "workspace" -> {
                if (sub.equals("init")) {
                    subOpts = Set.of("depth");
                    subFlags = Set.of("force", "deep");
                } else if (sub.equals("list")) {
                    subOpts = Set.of();
                    subFlags = Set.of();
                } else if (sub.equals("status")) {
                    subOpts = Set.of("depth");
                    subFlags = Set.of("deep");
                } else if (sub.equals("add")) {
                    subOpts = Set.of();
                    subFlags = Set.of("force");
                } else if (sub.equals("remove")) {
                    subOpts = Set.of();
                    subFlags = Set.of("all");
                } else if (Set.of("exclude", "unexclude").contains(sub)) {
                    subOpts = Set.of();
                    subFlags = Set.of();
                }
            }
            case "coverage" -> {
                if (sub.equals("import")) {
                    subOpts = Set.of("test");
                    subFlags = Set.of("reset");
                } else if (Set.of("show", "status", "clear").contains(sub)) {
                    subOpts = Set.of();
                    subFlags = Set.of();
                }
            }
            case "test-impact" -> {
                if (sub.equals("select")) {
                    subOpts = Set.of("coverage", "depth", "limit", "max-tokens", "include-implementations");
                    subFlags = Set.of("coverage", "shadow", "compact", "no-implementations", "include-implementations");
                } else if (sub.equals("publish")) {
                    subOpts = Set.of("test");
                    subFlags = Set.of("reset");
                }
            }
            default -> { }
        }
        if (subOpts != null) {
            for (String k : a.optionNames()) {
                if (!subOpts.contains(k) && !COMMON_OPTIONS.contains(k)) {
                    throw new IllegalArgumentException(cmd + " " + sub + " 不支持参数 --" + k
                            + "（该参数在此子命令下不会生效；用法: codegraph " + s.usage + "）");
                }
            }
            for (String f : a.flagNames()) {
                if (!subFlags.contains(f) && !COMMON_FLAGS.contains(f)) {
                    // OPTIONAL_VALUE_FLAGS（--coverage）作为裸旗标同样需在此子命令允许
                    throw new IllegalArgumentException(cmd + " " + sub + " 不支持参数 --" + f
                            + "（该参数在此子命令下不会生效；用法: codegraph " + s.usage + "）");
                }
            }
        }
    }

    private static String defaultSub(String cmd) {
        return switch (cmd) {
            case "coverage" -> "show";
            case "test-impact" -> "select";
            case "memory", "workspace" -> "list";
            default -> "";
        };
    }

    /** 各命令允许的最大位置参数个数（不含子动词本身；含子动词的命令把子动词计入）。 */
    private static int maxPositionals(String cmd, List<String> pos) {
        switch (cmd) {
            case "index", "explore", "callers", "impact", "affected-tests" -> { return 1; }
            case "mcp", "serve", "change", "sync", "status", "stats", "install", "doctor", "bench", "cycles",
                 "dead-code", "hotspots", "coupling", "complexity", "overview", "report", "watch" -> { return 0; }
            case "coverage" -> {
                String sub = pos.isEmpty() ? "show" : pos.get(0);
                if (sub.equals("import")) return 2;
                if (Set.of("show", "status", "clear").contains(sub)) return 1;
                return -1;
            }
            case "test-impact" -> {
                String sub = pos.isEmpty() ? "select" : pos.get(0);
                return (sub.equals("select") || sub.equals("publish")) ? 2 : -1;
            }
            case "memory" -> {
                String sub = pos.isEmpty() ? "list" : pos.get(0);
                if (sub.equals("list")) return 1;
                if (Set.of("add", "show", "search").contains(sub)) return 2;
                return -1;
            }
            case "workspace" -> {
                if (pos.isEmpty()) return 0;
                String sub = pos.get(0);
                if (Set.of("init", "list", "status").contains(sub)) return 2;
                if (Set.of("add", "remove", "exclude", "unexclude").contains(sub)) return 3;
                return -1;
            }
            default -> { return -1; }
        }
    }

    /** 打印子命令级帮助；返回 true 表示已处理。 */
    public static boolean printCommandHelp(String cmd) {
        Spec s = SPECS.get(cmd);
        if (s == null) {
            return false;
        }
        System.out.println("用法: codegraph " + s.usage);
        System.out.println("通用: --db <file> 指定图谱库（默认当前目录 .codegraph/graph.db）；--help 查看本命令帮助");
        System.out.println("数值范围: --max-tokens 100..100000  --depth 0..10  --limit 1..1000  --interval 50..3600000  --max-polls 0..100000（0=不限次数）");
        return true;
    }

    private static void checkedInt(Args a, String name, int min, int max) {
        a.option(name).ifPresent(v -> checkedInt(name, v, 0, min, max));
    }

    private static void checkedDouble(Args a, String name, double min, double max) {
        a.option(name).ifPresent(v -> checkedDouble(name, v, 0, min, max));
    }

    /** HTTP/CLI 共用的整数范围校验：非整数、空值或越界均抛 IllegalArgumentException（CLI rc=2 / HTTP 400）。 */
    public static int checkedInt(String name, String raw, int def, int min, int max) {
        if (raw == null) {
            return def;
        }
        if (raw.isBlank()) {
            throw new IllegalArgumentException("参数 " + name + " 不能为空");
        }
        int v;
        try {
            v = Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("参数 " + name + " 需要是整数，实际为: " + raw);
        }
        if (v < min || v > max) {
            throw new IllegalArgumentException("参数 " + name + " 范围为 " + min + ".." + max + "，实际为: " + v);
        }
        return v;
    }

    /** 双精度范围校验（用于 report --min-exact-ratio）。 */
    public static double checkedDouble(String name, String raw, double def, double min, double max) {
        if (raw == null) {
            return def;
        }
        if (raw.isBlank()) {
            throw new IllegalArgumentException("参数 " + name + " 不能为空");
        }
        double v;
        try {
            v = Double.parseDouble(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("参数 " + name + " 需要是数字，实际为: " + raw);
        }
        if (v < min || v > max || Double.isNaN(v)) {
            throw new IllegalArgumentException("参数 " + name + " 范围为 " + min + ".." + max + "，实际为: " + v);
        }
        return v;
    }

    /** 供错误消息展示全部可用命令。 */
    public static List<String> commands() {
        return new ArrayList<>(SPECS.keySet());
    }
}
