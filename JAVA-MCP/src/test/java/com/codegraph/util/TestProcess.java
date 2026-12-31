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
            return;
        }
        if (args.length >= 1 && "gbk".equals(args[0])) {
            // 模拟中文 Windows 下本地化命令的 GBK 输出（v0.8.35：解码应回退 GBK 而非产生替换符）
            System.out.write("中文输出".getBytes(java.nio.charset.Charset.forName("GBK")));
            System.out.flush();
        }
    }
}
