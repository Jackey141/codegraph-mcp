package com.codegraph.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add("git");
            for (String a : args) {
                cmd.add(a);
            }
            ProcessBuilder pb = new ProcessBuilder(cmd);
            if (dir != null) {
                pb.directory(dir.toFile());
            }
            pb.redirectErrorStream(true);
            Process p = pb.start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                return new Result(-1, "git 超时");
            }
            return new Result(p.exitValue(), out);
        } catch (IOException e) {
            return new Result(-1, "无法执行 git: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(-1, "git 被中断");
        }
    }

    public static boolean available() {
        return run(null, 3000, "--version").ok();
    }
}
