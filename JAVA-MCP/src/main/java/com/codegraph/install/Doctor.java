package com.codegraph.install;

import com.codegraph.graph.Database;
import com.codegraph.graph.FreshnessManager;
import com.codegraph.graph.GraphStore;
import com.codegraph.graph.Workspace;
import com.codegraph.util.Json;
import com.codegraph.util.MiniJson;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * P0-6：环境自检（doctor）。
 *
 * <p>只读检查，不修改任何文件：JDK 版本、自身 jar、图谱库存在与元数据、覆盖率、新鲜度、索引锁、
 * journal_mode、仓库内 MCP 配置（.mcp.json / .cursor/mcp.json / .vscode/mcp.json）与规则围栏。
 * 每条检查带 level=ok|warn|error；没有 error 时 ok=true。
 */
public final class Doctor {

    public static final String VERSION = "0.8.54";

    public Map<String, Object> check(Path repoOption, Path dbPath) {
        List<Map<String, Object>> checks = new ArrayList<>();
        Path db = dbPath.toAbsolutePath().normalize();

        // 1) Java
        String javaVer = System.getProperty("java.version", "");
        int feature = Runtime.version().feature();
        add(checks, "java", feature >= 21 ? "ok" : "error",
                "java " + javaVer + "（" + System.getProperty("java.home", "") + "）"
                        + (feature >= 21 ? "" : "：需要 JDK 21+"));
        add(checks, "os", "ok", System.getProperty("os.name", "") + " " + System.getProperty("os.arch", ""));

        // 2) 自身运行形态
        Path jar = Installer.resolveJar("");
        boolean runningFromJar = jar.getFileName().toString().endsWith(".jar") && Files.isRegularFile(jar);
        add(checks, "jar", runningFromJar ? "ok" : "warn",
                runningFromJar ? "fat jar: " + Installer.display(jar)
                        : "以 classes 目录运行（开发模式），install 的 command 将指向 " + Installer.display(jar));

        Path repo = repoOption == null ? null : repoOption.toAbsolutePath().normalize();

        // 3) 图谱库
        if (!Files.isRegularFile(db)) {
            add(checks, "db", "error", "图谱库不存在或不是普通文件: " + Installer.display(db)
                    + "；请先执行 codegraph index <repo> [--db <path>]");
            return finish(checks, repo, db);
        }
        long dbSize;
        try {
            dbSize = Files.size(db);
        } catch (Exception e) {
            dbSize = -1;
        }
        add(checks, "db", "ok", "图谱库: " + Installer.display(db) + (dbSize >= 0 ? "（" + dbSize + " 字节）" : ""));

        Database database = null;
        GraphStore store = null;
        FreshnessManager fm = null;
        try {
            database = Database.open(db);
            store = new GraphStore(database);
            fm = new FreshnessManager(store, db);
        } catch (Exception e) {
            add(checks, "db", "error", "无法打开图谱库: " + e.getMessage());
            if (database != null) {
                try {
                    database.close();
                } catch (Exception ignored) {
                    // ignore
                }
            }
            return finish(checks, repo, db);
        }

        try {
            String repoRootStr = store.getMeta("repo_root").orElse("");
            if (repo == null) {
                if (!repoRootStr.isBlank()) {
                    try {
                        Path p = Path.of(repoRootStr);
                        if (Files.isDirectory(p)) {
                            repo = p.toAbsolutePath().normalize();
                        }
                    } catch (RuntimeException ignored) {
                        // 保留 null
                    }
                }
                if (repo == null) {
                    repo = Path.of("").toAbsolutePath().normalize();
                }
            }
            GraphStore.Stats st = store.stats();
            boolean repoOk = false;
            if (!repoRootStr.isBlank()) {
                try {
                    repoOk = Files.isDirectory(Path.of(repoRootStr));
                } catch (RuntimeException ignored) {
                    // v0.8.6：repo_root 元数据损坏（非法路径）时按目录不存在处理，不中断自检
                    repoOk = false;
                }
            }
            Map<String, Object> graphInfo = new LinkedHashMap<>();
            graphInfo.put("repoRoot", repoRootStr);
            graphInfo.put("indexedAt", store.getMeta("indexed_at").orElse(""));
            graphInfo.put("files", st.files());
            graphInfo.put("symbols", st.symbols());
            graphInfo.put("edges", st.edges());
            graphInfo.put("parseFailures", st.parseFailures());
            graphInfo.put("unresolvedRefs", st.unresolvedRefs());
            graphInfo.put("edgesByTier", st.edgesByTier());
            graphInfo.put("edgesByResolver", st.edgesByResolver());
            graphInfo.put("resolverMode", store.getMeta("resolver_mode").orElse("fast"));
            graphInfo.put("schemaVersion", store.getMeta("schema_version").orElse("2"));

            if (!repoOk) {
                add(checks, "graph", "error", "图谱记录的仓库目录不存在: " + repoRootStr + "；请重新执行 codegraph index <repo> --full");
            } else if (st.files() == 0 || st.symbols() == 0) {
                add(checks, "graph", "error", "图谱为空（" + st.files() + " 文件 / " + st.symbols() + " 符号 / "
                        + st.edges() + " 边" + (st.parseFailures() > 0 ? "；有 " + st.parseFailures() + " 个文件解析失败" : "")
                        + "）；请修正源码或解析错误后重新执行 codegraph index <repo> --full", graphInfo);
            } else if (st.parseFailures() > 0) {
                add(checks, "graph", "warn", "已索引 " + st.files() + " 文件 / " + st.symbols() + " 符号 / "
                        + st.edges() + " 边；有 " + st.parseFailures() + " 个文件解析失败", graphInfo);
            } else {
                add(checks, "graph", "ok", "已索引 " + st.files() + " 文件 / " + st.symbols() + " 符号 / "
                        + st.edges() + " 边（schema v" + graphInfo.get("schemaVersion") + "）", graphInfo);
            }
            int totalEdges = st.edges();
            double exactRatio = 0;
            Object exactObj = st.edgesByTier().get("EXACT");
            if (exactObj instanceof Number n) {
                exactRatio = n.doubleValue();
            }
            int unresolved = st.unresolvedRefs();
            // 未解析引用与 tier 分布是图谱的固有精度特征（JDK/外部依赖必然解析不到），只做信息展示，不算 warn
            add(checks, "coverage", "ok", "未解析引用 " + unresolved + " 条（多为 JDK/外部依赖，属正常损耗）；边按 tier 分布 "
                            + st.edgesByTier() + "（EXACT 占比 " + String.format("%.0f%%", ratio(exactRatio, totalEdges))
                            + "，resolver " + st.edgesByResolver() + "）",
                    Json.obj("edgesByTier", st.edgesByTier(), "edgesByResolver", st.edgesByResolver(),
                            "resolverMode", store.getMeta("resolver_mode").orElse("fast"),
                            "unresolvedRefs", unresolved));

            // 覆盖率数据落库检查（M-8）
            List<com.codegraph.model.CoverageRecord> covRows = store.allCoverage();
            java.util.Set<String> labels = new java.util.TreeSet<>();
            for (com.codegraph.model.CoverageRecord cr : covRows) {
                labels.add(cr.testLabel() == null || cr.testLabel().isEmpty() ? "(aggregate)" : cr.testLabel());
            }
            int dangling = store.danglingCoverageCount();
            String covLevel;
            String covMsg;
            if (covRows.isEmpty()) {
                covLevel = "warn";
                covMsg = "库内未导入覆盖率数据；affected-tests --coverage @stored 不可用，可执行 codegraph coverage import <jacoco.xml>";
            } else if (dangling > 0) {
                covLevel = "warn";
                covMsg = "库内 " + covRows.size() + " 条覆盖率（" + labels.size() + " 个标签），其中 " + dangling
                        + " 条指向已不存在的符号，可能已过期；建议 coverage import --reset 重新导入";
            } else {
                covLevel = "ok";
                covMsg = "库内 " + covRows.size() + " 条覆盖率（" + labels.size() + " 个标签），与当前符号表一致";
            }
            add(checks, "coverageData", covLevel, covMsg,
                    Json.obj("rows", covRows.size(), "labels", new ArrayList<>(labels), "dangling", dangling));

            // 多仓 workspace 清单与跨仓同名（FQN）冲突（v0.7.2）；v0.8.52：坏清单 read 抛错改为显式 warn
            Workspace.Manifest wsManifest = null;
            try {
                wsManifest = Workspace.read(repo).orElse(null);
            } catch (IllegalArgumentException ignored) {
                wsManifest = null;
            }
            boolean wsIndexed = store.getMeta(Workspace.META_MANIFEST).isPresent();
            int wsConflicts = 0;
            try {
                wsConflicts = Integer.parseInt(store.getMeta(Workspace.META_CONFLICT_COUNT).orElse("0"));
            } catch (NumberFormatException ignored) {
                wsConflicts = 0;
            }
            if (wsManifest != null) {
                Map<String, Object> wd = new LinkedHashMap<>();
                wd.put("manifest", Workspace.MANIFEST_REL);
                wd.put("repos", wsManifest.repos().stream().map(Workspace.Repo::name).toList());
                wd.put("conflicts", wsConflicts);
                int n = wsManifest.repos().size();
                if (!wsIndexed) {
                    add(checks, "workspace", "warn", "发现 " + Workspace.MANIFEST_REL + "（" + n
                            + " 个仓库），但图谱未按 workspace 清单建立；请重新执行 codegraph index " + Installer.display(repo) + " --full", wd);
                } else if (wsConflicts > 0) {
                    wd.put("excludes", wsManifest.excludes().size());
                    int scoped = Workspace.isolatedCount(store);
                    wd.put("scoped", scoped);
                    add(checks, "workspace", "warn", "workspace 清单 " + n + " 个仓库，存在 " + wsConflicts
                            + " 个相同 FQN 的跨仓冲突（" + (scoped > 0
                            ? "已按仓库命名空间隔离：非首个仓库的符号加 <repo>:: 前缀，共 " + scoped + " 个隔离符号"
                            : "图谱以最后写入的声明为准")
                            + "）；详情见 codegraph stats 的 workspace.conflicts；"
                            + "如需消除冲突可用 codegraph workspace exclude <相对路径/glob> 排除重复声明后重新索引", wd);
                } else {
                    add(checks, "workspace", "ok", "workspace 清单 " + n + " 个仓库（" + String.join(", ", wsManifest.repos().stream().map(Workspace.Repo::name).toList())
                            + "），无相同 FQN 冲突", wd);
                }
            } else if (Workspace.manifestExists(repo)) {
                // v0.8.37：清单文件存在但无法解析（非法 JSON / 缺 repos 数组）此前完全静默；v0.8.52 起索引会失败终止
                add(checks, "workspace", "warn", "发现 " + Workspace.MANIFEST_REL + " 但无法解析（需为合法 JSON 且包含 repos 数组）；"
                        + "索引会失败终止，请修复该文件或重新执行 codegraph workspace init",
                        Json.obj("manifest", Workspace.MANIFEST_REL));
            } else if (wsIndexed) {
                add(checks, "workspace", "warn", "图谱按 workspace 清单建立，但 " + Installer.display(repo) + " 下找不到 "
                        + Workspace.MANIFEST_REL + "；请确认清单未被删除或重新执行 codegraph workspace init");
            }

            // 新鲜度
            Map<String, Object> status = fm.status();
            boolean stale = Boolean.TRUE.equals(status.get("stale"));
            Object pending = status.get("pending");
            add(checks, "freshness", stale ? "warn" : "ok",
                    stale ? "图谱落后于源码（待同步改动 " + ((pending instanceof Map<?, ?> m) ? m.get("added") + "/" + m.get("modified") + "/" + m.get("removed") : "?")
                            + "，added/modified/removed）；执行 codegraph sync 或调用 sync 工具"
                            : "图谱与源码一致",
                    Json.obj("stale", stale, "pending", pending));

            // 索引锁
            boolean lockHeld = Boolean.TRUE.equals(status.get("indexLockHeld"));
            add(checks, "indexLock", lockHeld ? "warn" : "ok",
                    lockHeld ? "另一个索引进程正在写入（索引锁被占用）" : "无并发写入（索引锁空闲）");

            // journal_mode
            String jm = store.journalMode();
            add(checks, "journalMode", "wal".equalsIgnoreCase(jm) ? "ok" : "warn",
                    "journal_mode=" + jm + ("wal".equalsIgnoreCase(jm) ? "" : "（预期 wal；WAL 允许读写并发）"));

            // git
            String commit = store.getMeta("git_commit").orElse("");
            boolean dirty = Boolean.parseBoolean(store.getMeta("git_dirty").orElse("false"));
            add(checks, "git", dirty ? "warn" : "ok",
                    commit.isBlank() ? "建立索引时未检测到 git 仓库（change-context 的 git 模式不可用）"
                            : "索引提交 " + commit + (dirty ? "（建立索引时工作区有未提交改动）" : "（干净）"));

            // MCP 客户端配置（仓库内）
            List<String> found = new ArrayList<>();
            boolean anyConflict = false;
            for (Installer.Client c : List.of(Installer.Client.PROJECT, Installer.Client.CURSOR, Installer.Client.VSCODE)) {
                Path cfg = repo.resolve(c.relPath).normalize();
                if (!Files.isRegularFile(cfg)) {
                    continue;
                }
                try {
                    Object parsed = MiniJson.parse(com.codegraph.util.Text.stripBom(com.codegraph.util.Text.read(cfg)));
                    if (parsed instanceof Map<?, ?> rm) {
                        Object servers = rm.get(c.serversKey);
                        if (servers instanceof Map<?, ?> sm && sm.get(Installer.SERVER_NAME) != null) {
                            found.add(Installer.display(cfg));
                        }
                    }
                } catch (Exception e) {
                    anyConflict = true;
                    found.add(Installer.display(cfg) + "（解析失败: " + e.getMessage() + "）");
                }
            }
            if (!found.isEmpty() && !anyConflict) {
                add(checks, "mcpConfig", "ok", "仓库内已配置 codegraph: " + String.join(", ", found));
            } else if (anyConflict) {
                add(checks, "mcpConfig", "warn", "检测到 MCP 配置文件但无法解析: " + String.join(", ", found));
            } else {
                add(checks, "mcpConfig", "warn", "未在仓库内发现 codegraph 的 MCP 配置（.mcp.json / .cursor/mcp.json / .vscode/mcp.json）；"
                        + "执行 codegraph install --repo " + Installer.display(repo));
            }

            // 规则围栏
            List<String> ruleFiles = new ArrayList<>();
            List<String> brokenRules = new ArrayList<>();
            for (String name : List.of("CLAUDE.md", "AGENTS.md")) {
                Path rf = repo.resolve(name);
                if (!Files.isRegularFile(rf)) {
                    continue;
                }
                try {
                    String text = com.codegraph.util.Text.stripBom(com.codegraph.util.Text.read(rf));
                    int a = text.indexOf(Installer.START_MARK);
                    int b = text.indexOf(Installer.END_MARK);
                    if (a >= 0 && b > a) {
                        ruleFiles.add(name);
                    } else if (a >= 0 || b >= 0) {
                        brokenRules.add(name);
                    }
                } catch (Exception ignored) {
                    // 读取失败忽略，由下面的 warn 提示
                }
            }
            if (!brokenRules.isEmpty()) {
                add(checks, "rules", "warn", "规则文件围栏标记不成对: " + String.join(", ", brokenRules));
            } else if (!ruleFiles.isEmpty()) {
                add(checks, "rules", "ok", "已写入 codegraph 规则段: " + String.join(", ", ruleFiles));
            } else {
                add(checks, "rules", "warn", "未发现 codegraph 规则段；可执行 codegraph install --write-rules 写入 AGENTS.md/CLAUDE.md");
            }
            return finish(checks, repo, db);
        } finally {
            try {
                database.close();
            } catch (Exception ignored) {
                // ignore
            }
        }
    }

    private static double ratio(double part, int total) {
        if (total <= 0) {
            return 0;
        }
        return part * 100.0 / total;
    }

    private Map<String, Object> finish(List<Map<String, Object>> checks, Path repo, Path db) {
        int ok = 0;
        int warn = 0;
        int error = 0;
        for (Map<String, Object> c : checks) {
            Object lv = c.get("level");
            if ("error".equals(lv)) {
                error++;
            } else if ("warn".equals(lv)) {
                warn++;
            } else {
                ok++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", error == 0);
        out.put("version", VERSION);
        out.put("repoRoot", repo == null ? "" : Installer.display(repo));
        out.put("db", Installer.display(db));
        out.put("summary", Json.obj("ok", ok, "warn", warn, "error", error));
        out.put("checks", checks);
        if (error > 0) {
            out.put("hint", "存在 error 级问题，先按 checks 中 error 条目的提示处理。");
        } else if (warn > 0) {
            out.put("hint", "没有阻塞性问题；warn 条目建议逐项处理（多数可通过 codegraph install / sync 解决）。");
        } else {
            out.put("hint", "全部检查通过。");
        }
        return out;
    }

    private static void add(List<Map<String, Object>> checks, String name, String level, String message) {
        add(checks, name, level, message, null);
    }

    private static void add(List<Map<String, Object>> checks, String name, String level, String message, Map<String, Object> details) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("name", name);
        c.put("level", level);
        c.put("message", message);
        if (details != null && !details.isEmpty()) {
            c.put("details", details);
        }
        checks.add(c);
    }
}
