package com.codegraph.util;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 零依赖 JSON 解析器（install 合并现有配置时使用）的基础测试。 */
class MiniJsonTest {

    @Test
    void parsesObjectsArraysAndEscapes() {
        Object v = MiniJson.parse("""
                {
                  "a": "x\\"y\\\\z\\n\\u4e2d",
                  "n": -12,
                  "d": 1.5e2,
                  "b": true,
                  "f": false,
                  "nil": null,
                  "arr": [1, "two", {"k": []}]
                }
                """);
        Map<?, ?> m = assertInstanceOf(Map.class, v);
        assertEquals("x\"y\\z\n中", m.get("a"));
        assertEquals(-12L, m.get("n"));
        assertEquals(150.0, ((Number) m.get("d")).doubleValue());
        assertEquals(Boolean.TRUE, m.get("b"));
        assertEquals(Boolean.FALSE, m.get("f"));
        assertNull(m.get("nil"));
        List<?> arr = assertInstanceOf(List.class, m.get("arr"));
        assertEquals(3, arr.size());
        assertEquals("two", arr.get(1));
        assertTrue(((List<?>) ((Map<?, ?>) arr.get(2)).get("k")).isEmpty());
    }

    @Test
    void parsesEmptyContainersAndKeepsKeyOrder() {
        Map<?, ?> m = assertInstanceOf(Map.class, MiniJson.parse("{}"));
        assertTrue(m.isEmpty());
        List<?> l = assertInstanceOf(List.class, MiniJson.parse("[]"));
        assertTrue(l.isEmpty());
        Map<?, ?> ordered = assertInstanceOf(Map.class, MiniJson.parse("{\"z\":1,\"a\":2}"));
        assertEquals(List.of("z", "a"), List.copyOf(ordered.keySet()));
    }

    @Test
    void rejectsInvalidJsonNumbersAndRawControlChars() {
        // 回归（v0.8.21）：此前 01/1./.5/+1 等非法 JSON 数字被接受，字符串可直接含未转义控制字符
        for (String bad : List.of("01", "1.", ".5", "+1", "-", "1e", "[01]", "{\"a\":1.}", "{\"a\":.5}")) {
            assertThrows(IllegalArgumentException.class, () -> MiniJson.parse(bad), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parse("\"a\nb\""));
        assertEquals(0L, ((Number) MiniJson.parse("0")).longValue());
        assertEquals(-12L, ((Number) MiniJson.parse("-12")).longValue());
    }

    @Test
    void rejectsMalformedInput() {
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parse("{\"a\":}"));
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parse("{\"a\":1} trailing"));
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parse("[1, 2"));
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parse("\"unterminated"));
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parse("nope"));
        assertThrows(IllegalArgumentException.class, () -> MiniJson.parse(null));
    }

    @Test
    void rejectsNonHexUnicodeEscapes() {
        // 回归（v0.8.53）：Integer.parseInt 会接受 "+123"/"-12f" 等非 4 位十六进制写法
        for (String bad : List.of("\"\\u+123\"", "\"\\u-12f\"", "\"\\u12g4\"", "\"\\u12\"", "\"\\u 123\"")) {
            assertThrows(IllegalArgumentException.class, () -> MiniJson.parse(bad), bad);
        }
        assertEquals("中", ((Map<?, ?>) MiniJson.parse("{\"a\":\"\\u4e2d\"}")).get("a"));
    }
}
