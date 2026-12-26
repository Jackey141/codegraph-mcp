package com.codegraph.graph;

/** files 表的一行（用于增量同步比对内容哈希）。mtime 为源文件最后修改时间（毫秒），供后续轻量新鲜度检查。 */
public record FileRecord(
        String path,
        String packageName,
        String contentHash,
        long sizeBytes,
        int lineCount,
        boolean test,
        long mtime
) {
    /** 兼容旧调用：未知 mtime 记 0。 */
    public FileRecord(String path, String packageName, String contentHash, long sizeBytes, int lineCount, boolean test) {
        this(path, packageName, contentHash, sizeBytes, lineCount, test, 0L);
    }
}
