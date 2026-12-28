package com.codegraph.mcp;

import com.codegraph.util.Json;
import com.codegraph.util.MiniJson;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

/**
 * P1-3：拦截未知的 {@code tools/call}，返回带真实工具名的 JSON-RPC 错误。
 *
 * <p>MCP SDK 2.2.1 的 {@code McpAsyncServer} 对未知工具硬编码了
 * {@code "Unknown tool: invalid_tool_name"}（{@code data} 里才是真实工具名），
 * 会误导调用方排错。这里在 stdio 输入层按行检查：未知工具请求直接回写正确错误响应
 * 并从输入流中吞掉，不交给 SDK；其余请求逐字节原样透传，不改变既有协议行为。
 */
public final class UnknownToolGuardInputStream extends InputStream {

    private final BufferedReader reader;
    private final Set<String> knownTools;
    private final PrintStream out;
    private byte[] pending = new byte[0];
    private int pos = 0;

    public UnknownToolGuardInputStream(InputStream in, Set<String> knownTools, PrintStream out) {
        this.reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        this.knownTools = Set.copyOf(knownTools);
        this.out = out;
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        int n = read(one, 0, 1);
        return n < 0 ? -1 : (one[0] & 0xFF);
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (len == 0) {
            return 0;
        }
        if (pos >= pending.length) {
            String line = nextAllowedLine();
            if (line == null) {
                return -1;
            }
            pending = (line + "\n").getBytes(StandardCharsets.UTF_8);
            pos = 0;
        }
        int n = Math.min(len, pending.length - pos);
        System.arraycopy(pending, pos, b, off, n);
        pos += n;
        return n;
    }

    private String nextAllowedLine() throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            Object parsed;
            try {
                parsed = MiniJson.parse(line);
            } catch (Exception e) {
                return line; // 非 JSON 行原样透传，由 SDK 处理
            }
            if (!(parsed instanceof Map<?, ?> req) || !"tools/call".equals(req.get("method"))) {
                return line;
            }
            if (!(req.get("params") instanceof Map<?, ?> params)) {
                return line;
            }
            Object name = params.get("name");
            if (name instanceof String && !knownTools.contains(name)) {
                Object id = req.get("id");
                if (id != null) {
                    Map<String, Object> err = Json.obj(
                            "jsonrpc", "2.0",
                            "id", id,
                            "error", Json.obj(
                                    "code", -32602,
                                    "message", "Unknown tool: " + name,
                                    "data", "Tool not found: " + name));
                    synchronized (out) {
                        out.println(Json.compact(err));
                        out.flush();
                    }
                }
                continue; // 拦截：不让 SDK 生成硬编码 invalid_tool_name
            }
            return line;
        }
        return null;
    }

    @Override
    public void close() throws IOException {
        reader.close();
    }
}
