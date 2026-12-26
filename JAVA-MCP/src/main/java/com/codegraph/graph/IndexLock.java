package com.codegraph.graph;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * 索引单写者锁：基于 {@code <db>.lock} 的 OS 文件锁（进程崩溃由操作系统自动释放，不会留下死锁）。
 *
 * <p>等待策略：默认最多等 5 秒（每 100ms 重试），可用系统属性 {@code codegraph.index.lockWaitMs}
 * 或环境变量 {@code CODEGRAPH_INDEX_LOCK_WAIT_MS} 调整；超时抛出带锁文件路径的中文提示，由 CLI 以退出码 2 礼貌拒绝。
 * 锁文件本身保留（0 字节/信息行），判断是否被占用一律用 {@link #isHeld(Path)} 实际探测。
 */
public final class IndexLock implements AutoCloseable {

    public static final String LOCK_SUFFIX = ".lock";

    private final Path lockFile;
    private final FileChannel channel;
    private final FileLock lock;

    private IndexLock(Path lockFile, FileChannel channel, FileLock lock) {
        this.lockFile = lockFile;
        this.channel = channel;
        this.lock = lock;
    }

    public static Path lockFileFor(Path dbFile) {
        Path abs = dbFile.toAbsolutePath().normalize();
        String name = abs.getFileName().toString() + LOCK_SUFFIX;
        return abs.resolveSibling(name);
    }

    public static long defaultWaitMs() {
        String v = System.getProperty("codegraph.index.lockWaitMs");
        if (v == null || v.isBlank()) {
            v = System.getenv("CODEGRAPH_INDEX_LOCK_WAIT_MS");
        }
        if (v != null && !v.isBlank()) {
            try {
                return Math.max(0L, Long.parseLong(v.trim()));
            } catch (NumberFormatException ignored) {
                // 非法配置按默认值
            }
        }
        return 5000L;
    }

    /** 获取索引锁；被占用时等待至多 waitMs，超时抛出 IllegalStateException（不破坏图谱库）。 */
    public static IndexLock acquire(Path dbFile, long waitMs) {
        Path lf = lockFileFor(dbFile);
        FileChannel ch = null;
        try {
            if (lf.getParent() != null) {
                Files.createDirectories(lf.getParent());
            }
            ch = FileChannel.open(lf, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.READ);
            long deadline = System.currentTimeMillis() + Math.max(0L, waitMs);
            while (true) {
                FileLock fl;
                try {
                    fl = ch.tryLock();
                } catch (OverlappingFileLockException e) {
                    fl = null; // 同 JVM 的其他线程/连接持有
                }
                if (fl != null) {
                    String info = "pid=" + ProcessHandle.current().pid() + " since=" + System.currentTimeMillis() + "\n";
                    ch.truncate(0);
                    ch.position(0);
                    ch.write(ByteBuffer.wrap(info.getBytes(StandardCharsets.UTF_8)));
                    return new IndexLock(lf, ch, fl);
                }
                if (System.currentTimeMillis() >= deadline) {
                    closeQuietly(ch);
                    throw new IllegalStateException("另一个索引进程正在写入图谱（锁文件: " + lf + "），请等待其完成后重试");
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    closeQuietly(ch);
                    throw new IllegalStateException("等待索引锁时被中断（锁文件: " + lf + "）", ie);
                }
            }
        } catch (IOException e) {
            closeQuietly(ch);
            throw new IllegalStateException("无法获取索引锁: " + lf + " (" + e.getMessage() + ")", e);
        }
    }

    /** 探测该图谱库当前是否被某个进程/线程持有索引锁。 */
    public static boolean isHeld(Path dbFile) {
        Path lf = lockFileFor(dbFile);
        if (!Files.isRegularFile(lf)) {
            return false;
        }
        try (FileChannel ch = FileChannel.open(lf, StandardOpenOption.WRITE)) {
            FileLock fl = ch.tryLock();
            if (fl == null) {
                return true;
            }
            fl.release();
            return false;
        } catch (OverlappingFileLockException e) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public Path lockFile() {
        return lockFile;
    }

    @Override
    public void close() {
        try {
            if (lock != null && lock.isValid()) {
                lock.release();
            }
        } catch (IOException ignored) {
            // 释放失败由进程退出兜底
        }
        closeQuietly(channel);
    }

    private static void closeQuietly(FileChannel ch) {
        if (ch != null) {
            try {
                ch.close();
            } catch (IOException ignored) {
                // 忽略关闭异常
            }
        }
    }
}
