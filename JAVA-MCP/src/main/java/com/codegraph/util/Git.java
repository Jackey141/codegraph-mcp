package com.codegraph.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** 轻量 git 命令封装：带超时、合并 stderr、失败不抛异常（调用方决定降级策略）。 */
public final class Git {

    private Git() {
    }

    /** 命令结果；output 为 stdout+stderr 合并文本（已 trim）。 */
    public record Result(int exitCode, String output) {
        public boolean ok() {
            return exitCode == 0;
        }
    }

    public static Result run(Path dir, long timeoutMs, String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add("git");
        for (String a : args) {
            cmd.add(a);
        }
        return runCommand(cmd, dir, timeoutMs);
    }

    /**
     * 执行任意命令并等待至多 timeoutMs。
     *
     * <p>v0.8.10：输出由独立读线程收集，主线程先 waitFor 超时再回收输出——此前先 readAllBytes 再 waitFor，
     * 进程挂起（如 git 等待凭据/锁）时读取永远阻塞，超时形同虚设；读线程同时避免大输出写满管道导致死锁。
     */
    static Result runCommand(List<String> cmd, Path dir, long timeoutMs) {
        Process p = null;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            if (dir != null) {
                pb.directory(dir.toFile());
            }
            pb.redirectErrorStream(true);
            p = pb.start();
            final Process proc = p;
            Thread reader = new Thread(() -> drain(proc, buf), "codegraph-git-reader");
            reader.setDaemon(true);
            reader.start();
            boolean finished = p.waitFor(Math.max(1L, timeoutMs), TimeUnit.MILLISECONDS);
            if (!finished) {
                killTree(p);
                p.waitFor(2, TimeUnit.SECONDS);
                return new Result(-1, "git 超时");
            }
            reader.join(2000);
            // v0.8.35：与其它文本读取同口径（UTF-8→GBK 回退）。中文 Windows 下 git 的本地化报错
            // （如 fatal: 不是 git 仓库）常为 GBK 字节，固定 UTF-8 解码会变成一串替换符
            return new Result(p.exitValue(), Text.decode(buf.toByteArray()).trim());
        } catch (IOException e) {
            return new Result(-1, "无法执行 git: " + e.getMessage());
        } catch (InterruptedException e) {
            killTree(p);
            Thread.currentThread().interrupt();
            return new Result(-1, "git 被中断");
        }
    }

    /**
     * v0.8.52：超时/中断时先结束所有后代进程再结束主进程（Windows 上 git 启动的 credential helper / sh 等
     * 孙进程此前只杀直接子进程会残留并持有管道/文件句柄）。
     */
    public static void killTree(Process p) {
        if (p == null) {
            return;
        }
        try {
            p.toHandle().descendants().forEach(h -> {
                try {
                    h.destroyForcibly();
                } catch (RuntimeException ignored) {
                    // 进程已退出
                }
            });
        } catch (RuntimeException ignored) {
            // 获取后代失败时仍继续杀主进程
        }
        p.destroyForcibly();
    }

    private static void drain(Process proc, ByteArrayOutputStream buf) {
        try (InputStream in = proc.getInputStream()) {
            in.transferTo(buf);
        } catch (IOException ignored) {
            // 进程被强制结束时流会关闭，忽略
        }
    }

    public static boolean available() {
        return run(null, 3000, "--version").ok();
    }
}
