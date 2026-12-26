package com.codegraph.mcp;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * 包装 stdin：检测到客户端关闭输入流（EOF）时触发回调。
 * MCP stdio 服务端依赖 stdin 存活；客户端断开后如果主线程仍阻塞，进程会变成孤儿，因此用 EOF 触发退出。
 */
final class EofInputStream extends FilterInputStream {

    private final Runnable onEof;
    private boolean eofSeen;

    EofInputStream(InputStream in, Runnable onEof) {
        super(in);
        this.onEof = onEof;
    }

    @Override
    public int read() throws IOException {
        int r = super.read();
        if (r == -1) {
            eof();
        }
        return r;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        int r = super.read(b, off, len);
        if (r == -1) {
            eof();
        }
        return r;
    }

    private void eof() {
        if (!eofSeen) {
            eofSeen = true;
            onEof.run();
        }
    }
}
