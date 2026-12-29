package com.codegraph.util;

/**
 * 测试用子进程：sleep &lt;ms&gt; 模拟挂起，flood &lt;bytes&gt; 输出大段文本（验证并发读流不丢输出/不死锁）。
 */
public final class TestProcess {

    private TestProcess() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length >= 2 && "sleep".equals(args[0])) {
            Thread.sleep(Long.parseLong(args[1]));
            return;
        }
        if (args.length >= 2 && "flood".equals(args[0])) {
            int n = Integer.parseInt(args[1]);
            StringBuilder sb = new StringBuilder();
            while (sb.length() < n) {
                sb.append("0123456789abcdef\n");
            }
            System.out.print(sb.substring(0, n));
            System.out.flush();
        }
    }
}
