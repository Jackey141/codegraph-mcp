package com.codegraph.mcp;

import com.codegraph.util.MiniJson;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** P1-3：未知工具返回真实工具名（绕开 MCP SDK 2.2.1 硬编码 invalid_tool_name）。 */
class UnknownToolGuardTest {

    @Test
    @SuppressWarnings("unchecked")
    void unknownToolUsesActualNameAndKnownLinesPassThrough() throws Exception {
        String init = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}";
        String unknown = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"my_missing_tool\",\"arguments\":{}}}";
        String known = "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"explore\",\"arguments\":{\"query\":\"a\"}}}";
        String input = init + "\n" + unknown + "\n" + known + "\n";

        ByteArrayOutputStream reply = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(reply, true, StandardCharsets.UTF_8);
        try (InputStream guard = new UnknownToolGuardInputStream(
                new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)), Set.of("explore"), ps)) {
            String passed = new String(guard.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(passed.contains(init), "initialize 应原样透传");
            assertTrue(passed.contains(known), "已知工具调用应原样透传");
            assertFalse(passed.contains("my_missing_tool"), "未知工具请求不应交给 SDK");

            String[] lines = reply.toString(StandardCharsets.UTF_8).strip().split("\n");
            assertEquals(1, lines.length, "只应回写一条错误响应");
            Map<String, Object> resp = (Map<String, Object>) MiniJson.parse(lines[0]);
            Map<String, Object> err = (Map<String, Object>) resp.get("error");
            assertEquals(-32602.0, ((Number) err.get("code")).doubleValue());
            assertEquals("Unknown tool: my_missing_tool", err.get("message"));
            assertEquals("Tool not found: my_missing_tool", err.get("data"));
            assertEquals("2", String.valueOf(((Number) resp.get("id")).longValue()));
        }
    }
}
