package com.codegraph.model;

import java.util.Map;

/** 一次索引（或增量同步）的结果摘要。 */
public record IndexResult(
        String repoRoot,
        String dbPath,
        int filesScanned,
        int filesIndexed,
        int filesUnchanged,
        int filesRemoved,
        int parseFailures,
        int symbols,
        int edges,
        int edgesWritten,
        int edgesPruned,
        int unresolvedRefs,
        long durationMs,
        String resolverMode,
        Map<String, Object> preciseInfo
) {
    public IndexResult {
        preciseInfo = preciseInfo == null ? Map.of() : Map.copyOf(preciseInfo);
    }

    /** 兼容旧调用（无精确解析层摘要）。 */
    public IndexResult(String repoRoot, String dbPath, int filesScanned, int filesIndexed, int filesUnchanged,
                       int filesRemoved, int parseFailures, int symbols, int edges, int edgesWritten,
                       int edgesPruned, int unresolvedRefs, long durationMs, String resolverMode) {
        this(repoRoot, dbPath, filesScanned, filesIndexed, filesUnchanged, filesRemoved, parseFailures,
                symbols, edges, edgesWritten, edgesPruned, unresolvedRefs, durationMs, resolverMode, Map.of());
    }

    /** 兼容旧调用（未统计 unresolvedRefs / resolverMode 时记 0 与 fast）。 */
    public IndexResult(String repoRoot, String dbPath, int filesScanned, int filesIndexed, int filesUnchanged,
                       int filesRemoved, int parseFailures, int symbols, int edges, int edgesWritten,
                       int edgesPruned, long durationMs) {
        this(repoRoot, dbPath, filesScanned, filesIndexed, filesUnchanged, filesRemoved, parseFailures,
                symbols, edges, edgesWritten, edgesPruned, 0, durationMs, "fast", Map.of());
    }
}
