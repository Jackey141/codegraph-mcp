package com.codegraph.graph;

import com.codegraph.indexer.ProjectIndexer;
import com.codegraph.indexer.ResolverMode;
import com.codegraph.indexer.SourceScanner;
import com.codegraph.model.IndexResult;
import com.codegraph.util.Json;
import com.codegraph.util.MiniJson;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * P0-5 新鲜度管理：轻量 catch-up（mtime+size 先筛，内容哈希确认交给增量索引）+ 冷却 + 状态查询。
 *
 * <p>MCP 在每次查询前调用 {@link #catchUp(boolean)}（带 30 秒冷却，可用 {@code CODEGRAPH_SYNC_COOLDOWN_MS}
 * 或系统属性 {@code codegraph.sync.cooldownMs} 调整）；检测到新增/修改/删除的 .java 才真正触发增量索引。
 * 变更检测只用 mtime+size 这一廉价信号（touch 但内容没变的文件会被增量索引的内容哈希跳过，不会重写图谱）。
 * 同步失败不抛出，返回 {@code synced=false, reason="sync-failed: ..."}，查询继续使用现有图谱并在 graph.coverage 披露。
 */
public final class FreshnessManager {

    private static final String META_REPO_ROOT = "repo_root";
    private static final String META_INDEXED_AT = "indexed_at";
    private static final String META_GIT_COMMIT = "git_commit";
    private static final String META_GIT_DIRTY = "git_dirty";
    private static final long DEFAULT_COOLDOWN_MS = 30_000L;
    private static final int SAMPLE_LIMIT = 8;

    private final GraphStore store;
    private final Path dbPath;
    private long lastCheckAt;
    private volatile Map<String, Object> lastOutcome;

    public FreshnessManager(GraphStore store, Path dbPath) {
        this.store = store;
        this.dbPath = dbPath.toAbsolutePath().normalize();
    }

    public static long cooldownMs() {
        String v = System.getProperty("codegraph.sync.cooldownMs");
        if (v == null || v.isBlank()) {
            v = System.getenv("CODEGRAPH_SYNC_COOLDOWN_MS");
        }
        if (v != null && !v.isBlank()) {
            try {
                return Math.max(0L, Long.parseLong(v.trim()));
            } catch (NumberFormatException ignored) {
                // 非法配置按默认值
            }
        }
        return DEFAULT_COOLDOWN_MS;
    }

    /** 待同步差异（按文件相对路径）。 */
    public record Pending(List<String> added, List<String> modified, List<String> removed) {
        public boolean isEmpty() {
            return added.isEmpty() && modified.isEmpty() && removed.isEmpty();
        }

        public int total() {
            return added.size() + modified.size() + removed.size();
        }
    }

    /** 轻量差异：扫描仓库 .java 与 files 表按 mtime+size 比较（不做内容哈希；哈希确认在增量索引内部完成）。 */
    public Pending pendingChanges() {
        Pending empty = new Pending(List.of(), List.of(), List.of());
        String rootStr = store.getMeta(META_REPO_ROOT).orElse(null);
        if (rootStr == null || rootStr.isBlank()) {
            return empty;
        }
        Path root;
        try {
            root = Path.of(rootStr);
        } catch (RuntimeException e) {
            return empty;
        }
        if (!Files.isDirectory(root)) {
            return empty;
        }
        Map<String, FileRecord> existing;
        List<Path> files;
        try {
            existing = store.loadFiles();
            // 与索引器同一范围规则：清单存在时只统计清单内仓库、并跳过 excluded 文件
            // v0.8.52：坏清单（Workspace.read 抛错）不再被 catch 吞成「无变化」，向上传递由调用方显式报 sync-failed
            files = Workspace.filterScoped(root, SourceScanner.scan(root), Workspace.read(root).orElse(null));
        } catch (IOException e) {
            return empty;
        }
        List<String> added = new ArrayList<>();
        List<String> modified = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Path f : files) {
            String rel = root.relativize(f).toString().replace('\\', '/');
            seen.add(rel);
            FileRecord old = existing.get(rel);
            if (old == null) {
                added.add(rel);
                continue;
            }
            try {
                long mtime = Files.getLastModifiedTime(f).toMillis();
                long size = Files.size(f);
                if (mtime != old.mtime() || size != old.sizeBytes()) {
                    modified.add(rel);
                }
            } catch (IOException ignored) {
                // 单个文件元数据读取失败不影响其余判断
            }
        }
        for (String p : existing.keySet()) {
            if (!seen.contains(p)) {
                removed.add(p);
            }
        }
        Collections.sort(added);
        Collections.sort(modified);
        Collections.sort(removed);
        return new Pending(added, modified, removed);
    }

    public boolean isStale() {
        try {
            return !pendingChanges().isEmpty();
        } catch (IllegalArgumentException e) {
            // v0.8.52：清单损坏无法判断新鲜度时按 stale 处理（避免伪装成 up-to-date）
            return true;
        }
    }

    /**
     * 轻量 catch-up。
     *
     * @param force true 忽略冷却立即检查（sync 工具/命令）；false 冷却期内直接返回上次结果（带 skippedByCooldown=true）
     * @return {synced, reason, filesIndexed, filesUnchanged, filesRemoved, parseFailures, durationMs, skippedByCooldown?}
     */
    public synchronized Map<String, Object> catchUp(boolean force) {
        long now = System.currentTimeMillis();
        long cooldown = cooldownMs();
        if (!force && lastCheckAt > 0 && now - lastCheckAt < cooldown && lastOutcome != null) {
            Map<String, Object> copy = new LinkedHashMap<>(lastOutcome);
            copy.put("synced", Boolean.FALSE); // 本次调用没有执行同步（冷却跳过），只回放上次检查结果
            copy.put("skippedByCooldown", Boolean.TRUE);
            return copy;
        }
        lastCheckAt = now;
        String rootStr = store.getMeta(META_REPO_ROOT).orElse(null);
        if (rootStr == null || rootStr.isBlank()) {
            return remember(outcome("no-index"));
        }
        Path root;
        try {
            root = Path.of(rootStr);
        } catch (RuntimeException e) {
            return remember(outcome("repo-missing"));
        }
        if (!Files.isDirectory(root)) {
            return remember(outcome("repo-missing"));
        }
        Pending pending;
        try {
            pending = pendingChanges();
        } catch (IllegalArgumentException e) {
            // v0.8.52：清单损坏时显式报告 sync-failed（不再静默 up-to-date）
            return remember(outcome("sync-failed: " + e.getMessage()));
        }
        if (pending.isEmpty()) {
            return remember(outcome("up-to-date"));
        }
        try {
            // 同步沿用图谱库已记录的解析模式（避免 auto/fast 切换触发意外全量重建）与显式 --classpath
            ResolverMode storedMode = ResolverMode.fromId(
                    store.getMeta(ProjectIndexer.META_RESOLVER_MODE).orElse(null), ResolverMode.AUTO);
            IndexResult r = new ProjectIndexer().index(root, dbPath, false, storedMode, storedClasspath());
            Map<String, Object> o = new LinkedHashMap<>();
            boolean syncedAny = r.filesIndexed() > 0 || r.filesRemoved() > 0;
            o.put("synced", syncedAny);
            // v0.8.45：轻量 mtime 筛出的「变化」经内容哈希确认全未变（如 touch）时不谎报 changes-detected，按 up-to-date 收口
            o.put("reason", syncedAny ? "changes-detected" : "up-to-date");
            o.put("filesIndexed", r.filesIndexed());
            o.put("filesUnchanged", r.filesUnchanged());
            o.put("filesRemoved", r.filesRemoved());
            o.put("parseFailures", r.parseFailures());
            o.put("durationMs", r.durationMs());
            return remember(o);
        } catch (Exception e) {
            Map<String, Object> o = outcome("sync-failed: " + e.getMessage());
            return remember(o);
        }
    }

    /** 读取索引时记录下来的显式 --classpath（JSON 数组）；缺失或损坏时返回空列表。 */
    private List<Path> storedClasspath() {
        String raw = store.getMeta(ProjectIndexer.META_CLASSPATH).orElse(null);
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            Object parsed = MiniJson.parse(raw);
            if (parsed instanceof List<?> list) {
                List<Path> out = new ArrayList<>();
                for (Object o : list) {
                    String s = o == null ? "" : String.valueOf(o).trim();
                    if (!s.isEmpty()) {
                        out.add(Path.of(s));
                    }
                }
                return out;
            }
        } catch (RuntimeException ignored) {
            // 元数据损坏时按无额外 classpath 处理
        }
        return List.of();
    }

    private static Map<String, Object> outcome(String reason) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("synced", false);
        o.put("reason", reason);
        o.put("filesIndexed", 0);
        o.put("filesUnchanged", 0);
        o.put("filesRemoved", 0);
        o.put("parseFailures", 0);
        o.put("durationMs", 0L);
        return o;
    }

    private Map<String, Object> remember(Map<String, Object> o) {
        lastOutcome = o;
        return o;
    }

    /** index-status：新鲜度、待同步差异样本、git 状态、覆盖率、索引锁、journal_mode 与上次自动同步结果。 */
    public Map<String, Object> status() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("db", dbPath.toString().replace('\\', '/'));
        String rootStr = store.getMeta(META_REPO_ROOT).orElse("");
        out.put("repoRoot", rootStr);
        store.getMeta(META_INDEXED_AT).ifPresent(v -> out.put("indexedAt", v));
        store.getMeta(META_GIT_COMMIT).filter(v -> !v.isBlank()).ifPresent(v -> out.put("commit", v));
        store.getMeta(META_GIT_DIRTY).filter(v -> !v.isBlank()).ifPresent(v -> out.put("dirty", Boolean.parseBoolean(v)));
        boolean repoOk = false;
        try {
            repoOk = !rootStr.isBlank() && Files.isDirectory(Path.of(rootStr));
        } catch (RuntimeException ignored) {
            repoOk = false;
        }
        Pending p;
        String wsError = null;
        try {
            p = repoOk ? pendingChanges() : new Pending(List.of(), List.of(), List.of());
        } catch (IllegalArgumentException e) {
            p = new Pending(List.of(), List.of(), List.of());
            wsError = e.getMessage();
            out.put("workspaceError", wsError);
        }
        out.put("stale", wsError != null || !p.isEmpty());
        List<Object> sample = new ArrayList<>();
        addSample(sample, p.added(), "added");
        addSample(sample, p.modified(), "modified");
        addSample(sample, p.removed(), "removed");
        out.put("pending", Json.obj("added", p.added().size(), "modified", p.modified().size(), "removed", p.removed().size(), "sample", sample));
        out.put("cooldownMs", cooldownMs());
        out.put("indexLockHeld", IndexLock.isHeld(dbPath));
        out.put("journalMode", store.journalMode());
        store.getMeta("resolver_mode").ifPresent(v -> out.put("resolverMode", v));
        GraphStore.Stats st = store.stats();
        out.put("files", st.files());
        out.put("parseFailures", st.parseFailures());
        out.put("symbols", st.symbols());
        out.put("edges", st.edges());
        out.put("edgesByTier", st.edgesByTier());
        out.put("edgesByResolver", st.edgesByResolver());
        out.put("unresolvedRefs", st.unresolvedRefs());
        out.put("unresolvedByReason", st.unresolvedByReason());
        out.put("coverage", Json.obj("parsed", st.files() - st.parseFailures(), "failed", st.parseFailures(),
                "unresolvedRefs", st.unresolvedRefs(), "edgesByTier", st.edgesByTier(),
                "edgesByResolver", st.edgesByResolver()));
        if (lastOutcome != null) {
            out.put("lastAutoSync", lastOutcome);
        }
        String hint;
        if (rootStr.isBlank()) {
            hint = "图谱库为空：请先执行 codegraph index <repo>。";
        } else if (!repoOk) {
            hint = "仓库目录不存在: " + rootStr;
        } else if (p.isEmpty()) {
            hint = "图谱与源码一致，无需同步。";
        } else {
            hint = "检测到源码改动：调用 sync 工具（或执行 codegraph sync）进行增量同步，查询前也会自动尝试同步。";
        }
        out.put("hint", hint);
        return out;
    }

    private static void addSample(List<Object> sample, List<String> paths, String change) {
        for (String p : paths) {
            if (sample.size() >= SAMPLE_LIMIT) {
                return;
            }
            sample.add(Json.obj("path", p, "change", change));
        }
    }
}
