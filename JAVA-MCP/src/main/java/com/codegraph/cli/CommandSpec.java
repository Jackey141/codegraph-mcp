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
        m.put("watch", new Spec("watch [--db <file>] [--interval ms] [--max-polls N]",
                Set.of("interval", "max-polls"), Set.of()));
        m.put("memory", new Spec("memory add <title> (--content <text> | --file <md>) [--symbols k1,k2] | list | show <id> | search <query> [--repo <dir>] [--db <file>]",
                Set.of("content", "file", "symbols", "repo"), Set.of()));
        m.put("workspace", new Spec("workspace init [dir] [--force] [--deep] [--depth 1..5] | list [dir] | status [dir] [--deep] [--depth 1..5] | add <repo-path> [dir] [--force] | remove <name|path> [dir] | exclude <pattern> [dir] | unexclude <pattern> [dir]",
                Set.of("depth"), Set.of("force", "deep")));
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
