package com.codegraph.watch;

import com.codegraph.graph.Database;
import com.codegraph.graph.FreshnessManager;
import com.codegraph.graph.GraphStore;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * P1-4 可选的 watch 模式：按固定间隔轮询仓库改动（复用 {@link FreshnessManager} 的 mtime+size 差异检测与
 * 增量索引），有变更就同步并回调监听器。适合开发时后台保持图谱新鲜；生产查询链路仍由 MCP 的查询前
 * 轻量 catch-up 保障（不依赖 watch 进程）。
 */
public final class Watcher {

    private final Path dbPath;
    private final long intervalMs;
    private final int maxConsecutiveFailures;
    private volatile boolean stopped;
    private volatile boolean abortedByFailures;
    private volatile int consecutiveFailures;

    public Watcher(Path dbPath, long intervalMs) {
        this(dbPath, intervalMs, 0);
    }

    /** v0.8.52：maxConsecutiveFailures > 0 时，连续确定性失败达到该次数后自动停止（默认 0 = 不限制，需手工中断）。 */
    public Watcher(Path dbPath, long intervalMs, int maxConsecutiveFailures) {
        this.dbPath = dbPath.toAbsolutePath().normalize();
        this.intervalMs = Math.max(20L, intervalMs);
        this.maxConsecutiveFailures = Math.max(0, maxConsecutiveFailures);
    }

    /** 是否因连续失败达到 --max-failures 上限而提前停止。 */
    public boolean abortedByFailures() {
        return abortedByFailures;
    }

    /** 停止时已累计的连续失败次数（成功或 up-to-date 会清零）。 */
    public int consecutiveFailures() {
        return consecutiveFailures;
    }

    /** 单次轮询：执行一次强制 catch-up（无改动时 synced=false, reason=up-to-date）。 */
    public Map<String, Object> pollOnce() {
        try (Database d = Database.open(dbPath)) {
            GraphStore store = new GraphStore(d);
            FreshnessManager fm = new FreshnessManager(store, dbPath);
            Map<String, Object> r = new LinkedHashMap<>(fm.catchUp(true));
            r.put("at", java.time.OffsetDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString());
            return r;
        } catch (RuntimeException e) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("synced", false);
            r.put("reason", "poll-failed: " + e.getMessage());
            return r;
        }
    }

    /**
     * 轮询循环。
     *
     * @param maxPolls 最多轮询次数；<=0 表示一直运行直到 {@link #stop()} 或线程被中断
     * @param onSync   每次「确实同步了变更」时回调（参数为 catchUp 结果）；可为 null
     * @return 实际轮询次数
     */
    public int run(int maxPolls, Consumer<Map<String, Object>> onSync) {
        int polls = 0;
        while (!stopped && (maxPolls <= 0 || polls < maxPolls)) {
            polls++;
            Map<String, Object> r = pollOnce();
            // v0.8.40：同步成功与确定性失败（repo-missing / sync-failed* / poll-failed*）都回调，
            // 此前 watch 对仓库被删/同步失败完全静默，轮询循环看起来像挂死；up-to-date / no-index 仍静默
            boolean failure = !Boolean.TRUE.equals(r.get("synced")) && reportable(r);
            if (reportable(r) && onSync != null) {
                onSync.accept(r);
            }
            // v0.8.52：连续失败计数；达到 maxConsecutiveFailures 后自动停止（0=不限）
            if (failure) {
                consecutiveFailures++;
                if (maxConsecutiveFailures > 0 && consecutiveFailures >= maxConsecutiveFailures) {
                    abortedByFailures = true;
                    break;
                }
            } else {
                consecutiveFailures = 0;
            }
            if (maxPolls > 0 && polls >= maxPolls) {
                break;
            }
            try {
                Thread.sleep(intervalMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return polls;
    }

    public void stop() {
        stopped = true;
    }

    /** v0.8.40：同步成功或确定性失败需要回调；正常无改动（up-to-date / no-index）保持静默。 */
    static boolean reportable(Map<String, Object> r) {
        if (Boolean.TRUE.equals(r.get("synced"))) {
            return true;
        }
        String reason = String.valueOf(r.getOrDefault("reason", ""));
        return reason.equals("repo-missing") || reason.startsWith("sync-failed") || reason.startsWith("poll-failed");
    }
}
