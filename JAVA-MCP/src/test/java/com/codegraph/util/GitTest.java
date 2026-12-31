package com.codegraph.util;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 命令封装测试：并发读输出（大输出不死锁）与超时强制终止（v0.8.10）。 */
class GitTest {

    private static String javaExe() {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static List<String> helper(String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(javaExe());
        cmd.add("-cp");
        cmd.add(Path.of("target", "test-classes").toAbsolutePath().toString());
        cmd.add("com.codegraph.util.TestProcess");
        cmd.addAll(List.of(args));
        return cmd;
    }

    @Test
    void collectsLargeOutputWithoutDeadlock() {
        Git.Result r = Git.runCommand(helper("flood", "200000"), null, 15000);
        assertEquals(0, r.exitCode(), r.output());
        // trim 会去掉末尾换行，断言至少收到绝大部分输出
        assertTrue(r.output().length() >= 199000, "实际长度 " + r.output().length());
        assertTrue(r.output().startsWith("0123456789abcdef"), r.output().substring(0, Math.min(20, r.output().length())));
    }

    @Test
    void decodesGbkOutputWithFallback() {
        // 回归（v0.8.35）：runCommand 固定按 UTF-8 解码（无效字节变替换符），中文 Windows 下 git 的本地化报错会乱码
        Git.Result r = Git.runCommand(helper("gbk"), null, 15000);
        assertEquals(0, r.exitCode(), r.output());
        assertEquals("中文输出", r.output());
    }

    @Test
    void timeoutKillsHungProcessAndReturnsPromptly() {
        long t0 = System.nanoTime();
        Git.Result r = Git.runCommand(helper("sleep", "30000"), null, 500L);
        long ms = (System.nanoTime() - t0) / 1_000_000L;
        assertEquals(-1, r.exitCode());
        assertTrue(r.output().contains("超时"), r.output());
        assertTrue(ms < 8000, "超时应及时返回，实际 " + ms + " ms");
    }
}
