package com.codegraph.install;

import com.codegraph.util.Json;
import com.codegraph.util.MiniJson;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * P0-6：MCP 客户端接入套件（install / uninstall）。
 *
 * <p>安全口径：只写「仓库内」的配置文件（默认 {@code <repo>/.mcp.json}），绝不修改用户全局个人目录
 * （{@code ~/.claude*}、{@code ~/.cursor}、{@code %APPDATA%} 等）。{@code --client} 只是选择仓库内
 * 哪一种客户端路径：project/claude-code → {@code .mcp.json}，cursor → {@code .cursor/mcp.json}，
 * vscode → {@code .vscode/mcp.json}。
 *
 * <p>幂等合并：读取现有 JSON（{@link MiniJson}），只增删 {@code mcpServers.codegraph}（vscode 为
 * {@code servers.codegraph}），保留其余字段与其它 server；若已存在且内容不同，默认不覆盖（action=conflict），
 * 需显式 {@code --force}。
 *
 * <p>规则文件：{@code --write-rules} 把 classpath 中 {@code rules/codegraph-rules.md} 的
 * {@code <!-- codegraph:start -->...<!-- codegraph:end -->} 围栏段写入 {@code AGENTS.md}/{@code CLAUDE.md}，
 * 重复执行只替换围栏段；{@code --uninstall} 移除围栏段。
 */
public final class Installer {

    public static final String SERVER_NAME = "codegraph";
    public static final String START_MARK = "<!-- codegraph:start -->";
    public static final String END_MARK = "<!-- codegraph:end -->";
    private static final String RULES_RESOURCE = "/rules/codegraph-rules.md";

    /** 支持的接入目标（全部位于仓库内，不触碰全局目录）。 */
    public enum Client {
        PROJECT("project", ".mcp.json", "mcpServers", false),
        CLAUDE_CODE("claude-code", ".mcp.json", "mcpServers", false),
        CURSOR("cursor", ".cursor/mcp.json", "mcpServers", false),
        VSCODE("vscode", ".vscode/mcp.json", "servers", true);

        public final String id;
        public final String relPath;
        public final String serversKey;
        public final boolean typedEntry;

        Client(String id, String relPath, String serversKey, boolean typedEntry) {
            this.id = id;
            this.relPath = relPath;
            this.serversKey = serversKey;
            this.typedEntry = typedEntry;
        }

        public static Client parse(String s) {
            String v = s == null ? "" : s.trim().toLowerCase();
            if (v.isEmpty()) {
                return PROJECT;
            }
            for (Client c : values()) {
                if (c.id.equals(v)) {
                    return c;
                }
            }
            throw new IllegalArgumentException("不支持的 --client: " + s
                    + "（可选: project, claude-code, cursor, vscode；均写入仓库内配置，不修改全局个人目录）");
        }
    }

    /** 安装参数（由 CLI 填充）。 */
    public static final class Options {
        public Path repo;
        public Client client = Client.PROJECT;
        public String db = "";
        public String javaExe = "";
        public String jar = "";
        public boolean writeRules;
        public String rulesFile = "";
        public boolean ci;
        public boolean launcher;
        public boolean dryRun;
        public boolean uninstall;
        public boolean force;
    }

    public Map<String, Object> install(Options o) {
        Path repo = (o.repo == null ? Paths.get("").toAbsolutePath() : o.repo).toAbsolutePath().normalize();
        if (!Files.isDirectory(repo)) {
            throw new IllegalArgumentException("仓库目录不存在: " + repo);
        }
        Client client = o.client == null ? Client.PROJECT : o.client;
        Path configFile = repo.resolve(client.relPath).normalize();
        ensureInside(repo, configFile, "客户端配置");
        // v0.8.39：配置路径已存在但是目录（如手工误建 .mcp.json/ 目录）时 fail fast（此前写入阶段才抛 IOException）
        if (Files.exists(configFile) && !Files.isRegularFile(configFile)) {
            throw new IllegalArgumentException("客户端配置路径已是目录，无法写入: " + display(configFile)
                    + "；请删除或改名该目录后重试 install");
        }

        Path dbPath = resolveDb(repo, o.db);
        String displayDb = display(dbPath);
        Path jarPath = resolveJar(o.jar);
        String javaExe = resolveJava(o.javaExe);
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> commandSpec = resolveCommand(o, jarPath, javaExe, displayDb, out);
        Map<String, Object> desired = desiredEntry(client, commandSpec);

        out.put("ok", true);
        out.put("client", client.id);
        out.put("repo", display(repo));
        out.put("configFile", display(configFile));
        out.put("serversKey", client.serversKey);
        out.put("serverName", SERVER_NAME);
        out.put("db", displayDb);
        out.put("dbExists", Files.isRegularFile(dbPath));
        out.put("dryRun", o.dryRun);

        // ---------- 读取现有配置 ----------
        Map<String, Object> root = readExisting(configFile);

        if (o.uninstall) {
            return uninstall(o, repo, client, configFile, root, out);
        }

        // ---------- 计划写入的 server 条目 ----------
        Map<String, Object> servers = childMap(root, client.serversKey);
        Object existing = servers.get(SERVER_NAME);
        String action;
        boolean written = false;
        boolean conflict = false;
        if (existing == null) {
            action = "created";
        } else if (existing.equals(desired)) {
            action = "unchanged";
        } else if (o.force) {
            action = "updated";
        } else {
            action = "conflict";
            conflict = true;
        }

        out.put("action", action);
        out.put("desiredEntry", desired);
        if (conflict) {
            out.put("ok", false);
            out.put("conflict", true);
            out.put("written", false);
            out.put("existingEntry", existing);
            out.put("rules", Json.obj("action", "skipped", "written", false));
            out.put("hint", "现有 codegraph 配置与生成结果不同，未覆盖。若为 codegraph-mcp 旧配置需替换可加 --force 覆盖；若为其它工具的同名 MCP 服务器，建议换 --client 目标或手动另命名。");
            return out;
        }

        if (!action.equals("unchanged")) {
            servers.put(SERVER_NAME, desired);
            root.put(client.serversKey, servers);
            if (!o.dryRun) {
                writeConfig(configFile, root, repo);
                written = true;
            }
            out.put("written", written);
        } else {
            out.put("written", false);
        }

        // ---------- 规则文件 ----------
        Map<String, Object> rules = new LinkedHashMap<>();
        if (o.writeRules) {
            Path target = resolveRulesTarget(repo, o.rulesFile);
            // v0.8.39：规则文件路径已存在但是目录时显式报错（此前写入阶段才抛 IOException）
            if (Files.exists(target) && !Files.isRegularFile(target)) {
                throw new IllegalArgumentException("规则文件路径已是目录，无法写入: " + display(target)
                        + "；请用 --rules-file 指定文件路径，或删除该目录后重试");
            }
            rules.put("target", display(target));
            if (o.dryRun) {
                String current = readText(target);
                String next = mergeFence(current, rulesTemplate(), target);
                boolean changed = !next.equals(current == null ? "" : current);
                rules.put("action", changed ? (current == null ? "created" : "written") : "unchanged");
                rules.put("written", false);
            } else {
                String current = readText(target);
                String next = mergeFence(current, rulesTemplate(), target);
                if (next.equals(current == null ? "" : current)) {
                    rules.put("action", "unchanged");
                    rules.put("written", false);
                } else {
                    writeText(target, next);
                    rules.put("action", current == null ? "created" : "written");
                    rules.put("written", true);
                }
            }
        } else {
            rules.put("action", "skipped");
            rules.put("written", false);
        }
        out.put("rules", rules);

        // ---------- CI 门禁模板（M-5，v0.7.0） ----------
        Map<String, Object> ci = new LinkedHashMap<>();
        if (o.ci) {
            Path target = repo.resolve(".github").resolve("workflows").resolve("codegraph.yml").normalize();
            ensureInside(repo, target, "CI 工作流");
            // v0.8.40：CI 工作流路径已存在但是目录时显式报错（此前按 created 写入阶段才抛 IOException）
            if (Files.exists(target) && !Files.isRegularFile(target)) {
                throw new IllegalArgumentException("CI 工作流路径已是目录，无法写入: " + display(target)
                        + "；请删除或改名该目录后重试 install --ci");
            }
            ci.put("target", display(target));
            String template = ciTemplate();
            String current = readText(target);
            if (current != null && current.equals(template)) {
                ci.put("action", "unchanged");
                ci.put("written", false);
            } else if (current != null && !o.force) {
                ci.put("action", "exists");
                ci.put("written", false);
            } else {
                if (!o.dryRun) {
                    writeText(target, template);
                }
                ci.put("action", current == null ? "created" : "updated");
                ci.put("written", !o.dryRun);
            }
            ci.put("hint", "阈值在 .github/workflows/codegraph.yml 的「质量门禁」步骤调整；首次接入建议先去掉 --check 看基线。");
        } else {
            ci.put("action", "skipped");
            ci.put("written", false);
        }
        out.put("ci", ci);

        String hint;
        if (action.equals("unchanged") && !Boolean.TRUE.equals(rules.get("written"))
                && !Boolean.TRUE.equals(ci.get("written"))) {
            hint = "配置已是最新，无需修改。";
        } else if (Boolean.TRUE.equals(out.get("dbExists"))) {
            hint = "重启 MCP 客户端生效；若客户端询问是否信任项目配置，请确认。";
        } else {
            hint = "尚未建立图谱：请先执行 codegraph index " + display(repo) + " --db " + displayDb;
        }
        if (out.containsKey("javaWarning")) {
            hint += "；" + out.get("javaWarning");
        }
        out.put("hint", hint);
        return out;
    }

    private Map<String, Object> uninstall(Options o, Path repo, Client client, Path configFile,
                                          Map<String, Object> root, Map<String, Object> out) {
        Map<String, Object> servers = childMap(root, client.serversKey);
        // v0.8.47：卸载只做归属删除——非 codegraph-mcp 的同名 codegraph 条目（如第三方 Node 版 codegraph 服务器、
        // 非对象损坏值）默认拒绝删除并原子跳过（此前 install 冲突提示引导 --uninstall，会误删别人的服务器配置）
        Object existingEntry = servers.get(SERVER_NAME);
        if (servers.containsKey(SERVER_NAME) && !isCodeGraphServerEntry(existingEntry) && !o.force) {
            out.put("ok", false);
            out.put("conflict", true);
            out.put("skippedForeign", true);
            out.put("action", "skipped-foreign");
            out.put("written", false);
            out.put("fileDeleted", false);
            out.put("existingEntry", existingEntry);
            out.put("rules", Json.obj("action", "skipped", "written", false));
            out.put("hint", "配置中的 " + SERVER_NAME + " 条目不属于 codegraph-mcp（可能是第三方同名 MCP 服务器或非标准配置），未删除任何内容；"
                    + "如确认要强制移除该条目，请加 --force 重试（install --uninstall --force）。");
            return out;
        }
        boolean removedForeign = servers.containsKey(SERVER_NAME) && !isCodeGraphServerEntry(existingEntry) && o.force;
        boolean hadEntry = servers.remove(SERVER_NAME) != null || (removedForeign && o.force);
        boolean fileDeleted = false;
        boolean written = false;
        String action = hadEntry ? "removed" : "not-found";
        if (hadEntry) {
            root.put(client.serversKey, servers);
            if (!o.dryRun) {
                // 如果整个文件只剩空的 servers 容器，直接删除该文件（还原为未安装状态）
                if (root.size() == 1 && servers.isEmpty()) {
                    try {
                        Files.deleteIfExists(configFile);
                        fileDeleted = true;
                    } catch (IOException e) {
                        throw new IllegalStateException("删除配置文件失败: " + configFile + " (" + e.getMessage() + ")", e);
                    }
                } else {
                    writeConfig(configFile, root, repo);
                }
                written = true;
            }
        }
        out.put("action", removedForeign ? "removed-forced-foreign" : action);
        out.put("written", written);
        out.put("fileDeleted", fileDeleted);

        // 移除规则围栏（对仓库里所有可能写入过的规则文件都尝试一遍）
        List<Map<String, Object>> removedRules = new ArrayList<>();
        for (Path rf : candidateRuleFiles(repo, o.rulesFile, false)) {
            if (!Files.isRegularFile(rf)) {
                continue;
            }
            String current = readText(rf);
            if (current == null || current.indexOf(START_MARK) < 0) {
                continue;
            }
            String next = removeFence(current, rf);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("target", display(rf));
            if (o.dryRun) {
                r.put("action", next == null ? "would-remove-file" : "would-remove");
                r.put("written", false);
            } else if (next == null || next.isBlank()) {
                try {
                    Files.deleteIfExists(rf);
                } catch (IOException e) {
                    throw new IllegalStateException("删除规则文件失败: " + rf + " (" + e.getMessage() + ")", e);
                }
                r.put("action", "removed-file");
                r.put("written", true);
            } else {
                try {
                    Files.writeString(rf, next, StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new IllegalStateException("写入规则文件失败: " + rf + " (" + e.getMessage() + ")", e);
                }
                r.put("action", "removed");
                r.put("written", true);
            }
            removedRules.add(r);
        }
        out.put("rules", removedRules);
        out.put("hint", removedForeign
                ? "已按 --force 强制移除配置中非标准归属的 codegraph 条目，重启 MCP 客户端生效。图谱库未删除。"
                : hadEntry
                ? "已移除项目内 codegraph 配置，重启 MCP 客户端生效。尚未索引的图谱库未删除。"
                : "未发现已安装的 codegraph 配置（无需卸载）。");
        return out;
    }

    /**
     * 判断 mcpServers/servers 下名为 codegraph 的条目是否属于 codegraph-mcp（供卸载归属保护）。
     *
     * <p>识别 Installer 生成的三种形态：① {@code -jar codegraph-mcp*.jar ... mcp}；② 启动器 {@code start.cmd|start.sh mcp ...}；
     * ③ 自定义 jar 名的 {@code java -jar <任意.jar> mcp --db <path>} 参数形态。非 Map、无 args 或纯第三方命令（node/python 等）视为非归属。
     */
    static boolean isCodeGraphServerEntry(Object entry) {
        if (!(entry instanceof Map<?, ?> m)) {
            return false;
        }
        if (!(m.get("args") instanceof List<?> rawArgs)) {
            return false;
        }
        List<String> args = new ArrayList<>();
        for (Object o : rawArgs) {
            if (o != null) {
                args.add(String.valueOf(o));
            }
        }
        String command = m.get("command") instanceof String cs ? cs : "";
        boolean hasMcp = args.contains("mcp");
        boolean hasDbFlag = args.contains("--db");
        boolean codegraphJar = false;
        boolean codegraphDb = false;
        boolean codegraphArg = false;
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i) == null ? "" : args.get(i).toLowerCase(java.util.Locale.ROOT).replace('\\', '/');
            if (a.contains("codegraph-mcp") || a.contains("codegraph-mcp.jar")) {
                codegraphArg = true;
            }
            if (i + 1 < args.size()) {
                if ("-jar".equals(args.get(i))) {
                    String jarArg = args.get(i + 1).toLowerCase(java.util.Locale.ROOT).replace('\\', '/');
                    String fileName = jarArg.substring(jarArg.lastIndexOf('/') + 1);
                    if (fileName.contains("codegraph") && fileName.endsWith(".jar")) {
                        codegraphJar = true;
                    }
                }
                if ("--db".equals(args.get(i))) {
                    String dbArg = args.get(i + 1).toLowerCase(java.util.Locale.ROOT).replace('\\', '/');
                    // 只认 codegraph 的标准库布局 .codegraph/graph.db，避免误伤第三方同名工具自己的 *.db 参数
                    if (dbArg.contains("/.codegraph/graph.db") || dbArg.startsWith(".codegraph/graph.db")) {
                        codegraphDb = true;
                    }
                }
            }
        }
        String cmdLower = command.toLowerCase(java.util.Locale.ROOT).replace('\\', '/');
        if (cmdLower.contains("codegraph")) {
            codegraphArg = true;
        }
        String cmdBase = cmdLower.substring(cmdLower.lastIndexOf('/') + 1);
        boolean launcherCmd = ("start.cmd".equals(cmdBase) || "start.sh".equals(cmdBase)) && (hasMcp || hasDbFlag || codegraphArg);
        // v0.8.53：node/python 等第三方脚本运行时不凭 args/路径中的 "codegraph" 字样判自有，
        // 只认 codegraph jar 或标准库布局 .codegraph/graph.db，避免误删第三方同名工具（如 node codegraph-bridge.js mcp）
        boolean thirdPartyRuntime = java.util.Set.of("node", "node.exe", "npx", "npx.cmd", "python", "python.exe", "python3",
                "deno", "bun", "ruby", "php", "bash", "sh", "zsh", "cmd", "cmd.exe", "pwsh", "powershell")
                .contains(cmdBase);
        // v0.8.52：放宽手工改写后的归属识别——保留 codegraph jar / .codegraph/graph.db / codegraph 启动路径/命令之一，
        // 即使去掉了 mcp 子命令或 -jar 写法也仍判定为自有条目。
        return launcherCmd
                || (hasMcp && (codegraphJar || codegraphDb))
                || (codegraphJar && (hasMcp || hasDbFlag))
                || (codegraphDb && (hasMcp || hasDbFlag))
                || (!thirdPartyRuntime && ((hasMcp && codegraphArg) || (args.contains("-jar") && hasMcp && hasDbFlag)));
    }

    // ------------------------------------------------------------------ 规则围栏

    /** 合并规则围栏：block 已含起止标记；current 为 null 表示文件不存在。返回应写入的完整文本（不含追加换行策略以外的改动）。 */
    static String mergeFence(String current, String block, Path file) {
        String normalizedBlock = block.strip();
        if (current == null || current.isEmpty()) {
            return normalizedBlock + "\n";
        }
        int a = current.indexOf(START_MARK);
        int b = current.indexOf(END_MARK);
        if (a >= 0 && b > a) {
            return current.substring(0, a) + normalizedBlock + current.substring(b + END_MARK.length());
        }
        if (a >= 0 || b >= 0) {
            throw new IllegalArgumentException("规则文件中的 codegraph 围栏标记不成对，请手动修复: " + display(file));
        }
        String sep = current.endsWith("\n") ? "\n" : "\n\n";
        if (current.endsWith("\n\n")) {
            sep = "";
        }
        return current + sep + normalizedBlock + "\n";
    }

    /** 移除围栏段；返回 null 表示移除后文件为空（可删除）。 */
    static String removeFence(String current, Path file) {
        int a = current.indexOf(START_MARK);
        int b = current.indexOf(END_MARK);
        if (a < 0) {
            return current;
        }
        if (b <= a) {
            throw new IllegalArgumentException("规则文件中的 codegraph 围栏标记不成对，请手动修复: " + display(file));
        }
        String before = current.substring(0, a).stripTrailing();
        String after = current.substring(b + END_MARK.length()).stripLeading();
        String merged;
        if (before.isEmpty()) {
            merged = after;
        } else if (after.isEmpty()) {
            merged = before;
        } else {
            merged = before + "\n\n" + after;
        }
        return merged.isBlank() ? null : merged.stripTrailing() + "\n";
    }

    private static final String CI_RESOURCE = "/ci/codegraph.yml";

    private static String ciTemplate() {
        try (InputStream in = Installer.class.getResourceAsStream(CI_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("CI 模板缺失: classpath 中未找到 " + CI_RESOURCE);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new IllegalStateException("读取 CI 模板失败: " + e.getMessage(), e);
        }
    }

    private static String rulesTemplate() {
        try (InputStream in = Installer.class.getResourceAsStream(RULES_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("规则模板缺失: classpath 中未找到 " + RULES_RESOURCE);
            }
            String t = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n").strip();
            if (!t.contains(START_MARK) || !t.contains(END_MARK)) {
                throw new IllegalStateException("规则模板缺少 codegraph 围栏标记: " + RULES_RESOURCE);
            }
            return t;
        } catch (IOException e) {
            throw new IllegalStateException("读取规则模板失败: " + e.getMessage(), e);
        }
    }

    private static List<Path> candidateRuleFiles(Path repo, String rulesFile, boolean forWrite) {
        List<Path> list = new ArrayList<>();
        if (rulesFile != null && !rulesFile.isBlank()) {
            Path p = repo.resolve(rulesFile).normalize();
            ensureInside(repo, p, "规则文件");
            list.add(p);
            return list;
        }
        Path claude = repo.resolve("CLAUDE.md");
        Path agents = repo.resolve("AGENTS.md");
        if (forWrite) {
            if (Files.isRegularFile(claude)) {
                list.add(claude);
            } else if (Files.isRegularFile(agents)) {
                list.add(agents);
            } else {
                list.add(agents);
            }
            return list;
        }
        list.add(claude);
        list.add(agents);
        return list;
    }

    static Path resolveRulesTarget(Path repo, String rulesFile) {
        return candidateRuleFiles(repo, rulesFile, true).get(0);
    }

    // ------------------------------------------------------------------ 配置读写

    private static Map<String, Object> readExisting(Path configFile) {
        if (!Files.isRegularFile(configFile)) {
            return new LinkedHashMap<>();
        }
        try {
            String text = com.codegraph.util.Text.stripBom(com.codegraph.util.Text.read(configFile));
            if (text.isBlank()) {
                return new LinkedHashMap<>();
            }
            Object parsed = MiniJson.parse(text);
            if (!(parsed instanceof Map)) {
                throw new IllegalArgumentException("现有配置不是 JSON 对象，拒绝覆盖: " + display(configFile));
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) parsed;
            return m;
        } catch (IOException e) {
            throw new IllegalStateException("读取现有配置失败: " + display(configFile) + " (" + e.getMessage() + ")", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> childMap(Map<String, Object> root, String key) {
        Object v = root.get(key);
        if (v == null) {
            return new LinkedHashMap<>();
        }
        if (!(v instanceof Map)) {
            throw new IllegalArgumentException("现有配置中的 \"" + key + "\" 不是 JSON 对象，拒绝覆盖（请手动检查）");
        }
        return (Map<String, Object>) v;
    }

    private static void writeConfig(Path configFile, Map<String, Object> root, Path repo) {
        try {
            Files.createDirectories(configFile.getParent());
            Path tmp = configFile.resolveSibling(configFile.getFileName() + ".tmp");
            Files.writeString(tmp, Json.pretty(root) + "\n", StandardCharsets.UTF_8);
            try {
                Files.move(tmp, configFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmp, configFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("写入配置文件失败: " + display(configFile) + " (" + e.getMessage() + ")", e);
        }
    }

    private static String readText(Path file) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            // v0.8.34：与源码/文档同口径按 UTF-8→GBK 回退并剥离 BOM，避免 GBK 规则文件导致 install/uninstall 失败
            return com.codegraph.util.Text.stripBom(com.codegraph.util.Text.read(file));
        } catch (IOException e) {
            throw new IllegalStateException("读取文件失败: " + display(file) + " (" + e.getMessage() + ")", e);
        }
    }

    private static void writeText(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("写入文件失败: " + display(file) + " (" + e.getMessage() + ")", e);
        }
    }

    // ------------------------------------------------------------------ 路径与命令解析

    private Map<String, Object> desiredEntry(Client client, Map<String, Object> commandSpec) {
        Map<String, Object> entry = new LinkedHashMap<>();
        if (client.typedEntry) {
            entry.put("type", "stdio");
        }
        entry.put("command", commandSpec.get("command"));
        entry.put("args", commandSpec.get("args"));
        return entry;
    }

    /**
     * P1-4：默认不把当前便携 JDK 的绝对路径写进客户端配置——优先写 "java"（由客户端 PATH
     * 中的 JDK 21+ 解析）；PATH 非 21+ 时才回退当前 JVM 并给出明确告警。
     * --launcher 则写入发布包内的 Start 启动器（由启动器自行定位 JDK 21）。
     */
    private Map<String, Object> resolveCommand(Options o, Path jarPath, String javaExe,
                                               String displayDb, Map<String, Object> out) {
        if (o.launcher) {
            Path start = findLauncher(jarPath);
            if (start == null) {
                throw new IllegalArgumentException("未找到 Start/start.cmd 或 Start/start.sh（从 jar 向上最多 3 级），无法使用 --launcher");
            }
            out.put("mode", "launcher");
            out.put("portability", "启动器自动定位 JDK 21；发布包整体迁移后需重新 install 以更新启动器路径");
            return Json.obj("command", display(start), "args", List.of("mcp", "--db", displayDb));
        }
        if (o.javaExe != null && !o.javaExe.isBlank()) {
            out.put("mode", "custom-java");
            out.put("portability", "使用显式 --java 路径；移动 JDK 或发布包后需重新 install");
            return Json.obj("command", javaExe, "args", List.of("-jar", display(jarPath), "mcp", "--db", displayDb));
        }
        if (isJavaVersionAtLeast21("java")) {
            out.put("mode", "portable-java");
            out.put("portability", "可移植：command 使用 PATH 中的 java（需 JDK 21+）；jar 与图谱库为绝对路径，移动发布包后请重新 install");
            return Json.obj("command", "java", "args", List.of("-jar", display(jarPath), "mcp", "--db", displayDb));
        }
        out.put("mode", "current-jvm");
        out.put("javaWarning", "PATH 中的 java 不可用或低于 21，已回退当前 JVM 绝对路径 " + javaExe
                + "；把 JDK 21+ 加入 PATH 后重新 install，或使用 --launcher");
        out.put("portability", "本机绑定：JDK 路径绝对；建议将 JDK 21+ 加入 PATH 或使用 --launcher 提高可移植性");
        return Json.obj("command", javaExe, "args", List.of("-jar", display(jarPath), "mcp", "--db", displayDb));
    }

    private static Path findLauncher(Path jarPath) {
        String preferred = System.getProperty("os.name", "").toLowerCase().contains("win")
                ? "Start/start.cmd" : "Start/start.sh";
        String fallback = preferred.endsWith(".cmd") ? "Start/start.sh" : "Start/start.cmd";
        Path dir = jarPath.toAbsolutePath().getParent();
        for (int up = 0; up <= 3 && dir != null; up++, dir = dir.getParent()) {
            for (String rel : List.of(preferred, fallback)) {
                Path candidate = dir.resolve(rel).normalize();
                if (Files.isRegularFile(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    /** 检测 PATH 中的 java 是否为 21+（只解析 ASCII 版本号，输出编码不影响）。超时可用系统属性 codegraph.javaProbeTimeoutMs 调整（毫秒，最小 100）。 */
    static boolean isJavaVersionAtLeast21(String cmd) {
        long timeoutMs = 5000L;
        String cfg = System.getProperty("codegraph.javaProbeTimeoutMs");
        if (cfg != null && !cfg.isBlank()) {
            try {
                timeoutMs = Math.max(100L, Long.parseLong(cfg.trim()));
            } catch (NumberFormatException ignored) {
                timeoutMs = 5000L;
            }
        }
        return isVersionAtLeast21(List.of(cmd, "-version"), timeoutMs);
    }

    /**
     * 执行版本探测命令并判断是否 21+。
     *
     * <p>v0.8.10：输出由独立读线程收集、主线程 waitFor 超时——此前先 readAllBytes 再 waitFor，命令挂起时超时不生效。
     */
    static boolean isVersionAtLeast21(List<String> command, long timeoutMs) {
        Process p = null;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try {
            p = new ProcessBuilder(command).redirectErrorStream(true).start();
            final Process proc = p;
            Thread reader = new Thread(() -> {
                try (InputStream in = proc.getInputStream()) {
                    in.transferTo(buf);
                } catch (IOException ignored) {
                    // 进程被强制结束时流会关闭，忽略
                }
            }, "codegraph-java-version");
            reader.setDaemon(true);
            reader.start();
            if (!p.waitFor(Math.max(1L, timeoutMs), TimeUnit.MILLISECONDS)) {
                com.codegraph.util.Git.killTree(p);
                p.waitFor(2, TimeUnit.SECONDS);
                return false;
            }
            reader.join(2000);
            if (p.exitValue() != 0) {
                return false;
            }
            String text = buf.toString(StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("version \"(\\d+)(?:\\.(\\d+))?").matcher(text);
            if (m.find()) {
                int major = Integer.parseInt(m.group(1));
                if (major == 1) {
                    major = Integer.parseInt(m.group(2));
                }
                return major >= 21;
            }
            return false;
        } catch (InterruptedException e) {
            com.codegraph.util.Git.killTree(p);
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception ignored) {
            com.codegraph.util.Git.killTree(p);
            return false;
        }
    }

    private static Path resolveDb(Path repo, String dbOption) {
        Path p = (dbOption != null && !dbOption.isBlank())
                ? Paths.get(dbOption).toAbsolutePath().normalize()
                : repo.resolve(".codegraph").resolve("graph.db").toAbsolutePath().normalize();
        // v0.8.38：--db 显式指向目录等非普通文件时直接报错（不存在仍允许，dbExists=false + hint 提示先索引）
        if (Files.exists(p) && !Files.isRegularFile(p)) {
            throw new IllegalArgumentException("--db 需要指向图谱库文件（SQLite graph.db），实际为目录或特殊文件: "
                    + display(p) + "；请传 .codegraph/graph.db 的实际路径，或省略 --db 用 <repo>/.codegraph/graph.db");
        }
        // v0.8.49：不存在的 db 文件允许（首次索引/mcp 启动时创建），但其最近已存在的祖先必须是目录，
        // 否则文件无法创建（如 --db 指向某个普通文件之下）——此前会静默写入坏路径
        Path ancestor = p.getParent();
        while (ancestor != null && !Files.exists(ancestor)) {
            ancestor = ancestor.getParent();
        }
        if (ancestor != null && !Files.isDirectory(ancestor)) {
            throw new IllegalArgumentException("--db 的上级路径不是目录: " + display(ancestor)
                    + "（无法在其下创建图谱库文件 " + display(p) + "；请检查 --db 路径）");
        }
        return p;
    }

    /** --java 优先；否则当前 JVM 可执行文件；都拿不到时退回 "java"。
     *  v0.8.38：显式 --java 为路径写法（含 / 或 \ 且非裸命令名）但文件不存在时报错。
     *  v0.8.49：显式 --java 为裸命令名（如 java）时按 PATH 查找（Windows 兼容 PATHEXT），找不到时报错，
     *  避免把客户端必然无法启动的命令写进配置。 */
    static String resolveJava(String javaOption) {
        if (javaOption != null && !javaOption.isBlank()) {
            String trimmed = javaOption.trim();
            if (trimmed.contains("/") || trimmed.contains("\\")) {
                if (!Files.isRegularFile(Paths.get(trimmed))) {
                    throw new IllegalArgumentException("--java 指定的可执行文件不存在或不是普通文件: "
                            + trimmed + "（请传 java 可执行文件的实际路径；裸命令名如 java 将按 PATH 查找）");
                }
            } else if (!Files.isRegularFile(Paths.get(trimmed)) && findOnPath(trimmed).isEmpty()) {
                throw new IllegalArgumentException("--java 指定的命令在 PATH 中未找到: " + trimmed
                        + "（请传 java 可执行文件的实际路径，或把 JDK 21+ 的 bin 目录加入 PATH 后重试）");
            }
            return normalizeCommand(trimmed);
        }
        Optional<String> cmd = ProcessHandle.current().info().command();
        if (cmd.isPresent() && !cmd.get().isBlank()) {
            return display(Paths.get(cmd.get()).toAbsolutePath().normalize());
        }
        return "java";
    }

    /** 在 PATH 中查找裸命令（v0.8.49）：Windows 按 PATHEXT 补扩展名，POSIX 要求可执行位；找不到返回 empty。 */
    static Optional<Path> findOnPath(String command) {
        if (command == null || command.isBlank()) {
            return Optional.empty();
        }
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isBlank()) {
            return Optional.empty();
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
        List<String> names = new ArrayList<>();
        if (windows) {
            names.add(command);
            String exts = System.getenv("PATHEXT");
            if (exts == null || exts.isBlank()) {
                exts = ".EXE;.CMD;.BAT;.COM";
            }
            for (String ext : exts.split(";")) {
                String e = ext.trim();
                if (!e.isEmpty()) {
                    names.add(command + (e.startsWith(".") ? e : "." + e));
                }
            }
        } else {
            names.add(command);
        }
        for (String dir : pathEnv.split(Pattern.quote(java.io.File.pathSeparator))) {
            if (dir.isBlank()) {
                continue;
            }
            Path base;
            try {
                base = Paths.get(dir);
            } catch (Exception ignored) {
                continue;
            }
            for (String n : names) {
                try {
                    Path cand = base.resolve(n);
                    if (Files.isRegularFile(cand) && (windows || Files.isExecutable(cand))) {
                        return Optional.of(cand.toAbsolutePath().normalize());
                    }
                } catch (Exception ignored) {
                    // 含非法字符的 PATH 项跳过
                }
            }
        }
        return Optional.empty();
    }

    /** --jar 优先；否则从自身 code source 推断（以 fat jar 运行时就是该 jar）；再退回常见构建路径。
     *  v0.8.38：显式 --jar 会原样写进客户端配置的 java -jar 命令，指向不存在的文件或非 .jar 文件时
     *  直接报错（此前静默写入，MCP client 启动必失败）。
     *  v0.8.49：省略 --jar 的自动推断改为 fail fast（{@link #locateJar}）——此前全部候选都不存在时仍返回
     *  {@code <cwd>/codegraph-mcp.jar} 占位路径并写入配置，安装当时无任何报错、客户端启动必失败。 */
    static Path resolveJar(String jarOption) {
        if (jarOption != null && !jarOption.isBlank()) {
            Path p = Paths.get(jarOption).toAbsolutePath().normalize();
            if (!Files.isRegularFile(p)) {
                throw new IllegalArgumentException("--jar 指定的文件不存在或不是普通文件: "
                        + display(p) + "（install 会把它写进客户端配置的 java -jar 命令；请传 fat jar 的实际路径，或省略 --jar 自动推断）");
            }
            if (!p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar")) {
                throw new IllegalArgumentException("--jar 需要指向 .jar 文件（客户端以 java -jar 启动），实际为: " + display(p));
            }
            return p;
        }
        Path codeSourceJar = null;
        try {
            Path loc = Paths.get(Installer.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .toAbsolutePath().normalize();
            if (isJarFile(loc)) {
                codeSourceJar = loc;
            }
        } catch (Exception ignored) {
            // 开发模式（classes 目录）时继续走候选路径
        }
        Path cwd = Paths.get("").toAbsolutePath().normalize();
        List<Path> candidates = List.of(
                cwd.resolve("JAVA-MCP").resolve("target").resolve("codegraph-mcp.jar"),
                cwd.resolve("target").resolve("codegraph-mcp.jar"),
                cwd.resolve("..").resolve("target").resolve("codegraph-mcp.jar").normalize());
        return locateJar(codeSourceJar, candidates, cwd);
    }

    /**
     * v0.8.49：自动推断 fat jar 路径——以 fat jar 运行时采用 code source；否则取第一个存在的候选构建产物；
     * 全部拿不到时抛中文错误并提示 --jar，不再返回不存在的占位路径。
     */
    static Path locateJar(Path codeSourceJar, List<Path> candidates, Path cwdForHint) {
        if (isJarFile(codeSourceJar)) {
            return codeSourceJar.toAbsolutePath().normalize();
        }
        if (candidates != null) {
            for (Path c : candidates) {
                if (isJarFile(c)) {
                    return c.toAbsolutePath().normalize();
                }
            }
        }
        throw new IllegalArgumentException("无法自动推断 codegraph-mcp 的 fat jar 路径（未找到 codegraph-mcp.jar 构建产物）；"
                + "请先执行 scripts/build.sh package（或 scripts/build.cmd package），或显式用 --jar <jar 路径> 指定"
                + (cwdForHint == null ? "" : "（当前目录: " + display(cwdForHint) + "）"));
    }

    private static boolean isJarFile(Path p) {
        return p != null && Files.isRegularFile(p)
                && p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar");
    }

    private static String normalizeCommand(String raw) {
        Path p = Paths.get(raw);
        if (Files.exists(p)) {
            return display(p.toAbsolutePath().normalize());
        }
        return raw.replace('\\', '/');
    }

    private static void ensureInside(Path repo, Path target, String what) {
        Path r = repo.toAbsolutePath().normalize();
        Path t = target.toAbsolutePath().normalize();
        if (!t.startsWith(r)) {
            throw new IllegalArgumentException(what + "必须位于仓库目录内: " + display(t));
        }
    }

    public static String display(Path p) {
        return p.toString().replace('\\', '/');
    }

    /** 从 jar manifest 读取版本（用于输出/doctor）；失败返回空串。 */
    static String selfVersion() {
        try (InputStream in = Installer.class.getResourceAsStream("/META-INF/MANIFEST.MF")) {
            if (in == null) {
                return "";
            }
            Manifest mf = new Manifest(in);
            String v = mf.getMainAttributes().getValue("Implementation-Version");
            return v == null ? "" : v;
        } catch (IOException e) {
            return "";
        }
    }
}
