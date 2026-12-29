package com.codegraph.mcp;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** MCP 工具参数读取的容错（v0.8.15 回归：布尔字面量与字符串浮点）。 */
class ToolArgsTest {

    @Test
    void boolValueAcceptsCommonLiteralForms() {
        // 回归（v0.8.15）："yes"/"1"/"on" 曾被 Boolean.parseBoolean 静默判为 false（覆盖默认值）
        ToolArgs a = new ToolArgs(Map.of(
                "yes", "yes", "one", "1", "on", "ON",
                "off", "off", "zero", "0", "no", "No",
                "real", true, "maybe", "maybe"));
        assertTrue(a.boolValue("yes", false));
        assertTrue(a.boolValue("one", false));
        assertTrue(a.boolValue("on", false));
        assertFalse(a.boolValue("off", true));
        assertFalse(a.boolValue("zero", true));
        assertFalse(a.boolValue("no", true));
        assertTrue(a.boolValue("real", false));
        assertTrue(a.boolValue("missing", true), "缺省返回默认值");
        IllegalArgumentException bad = assertThrows(IllegalArgumentException.class, () -> a.boolValue("maybe", true));
        assertTrue(bad.getMessage().contains("布尔"), bad.getMessage());
    }

    @Test
    void intValueAcceptsStringFloatAndRejectsFractional() {
        // 回归（v0.8.15）：字符串 "8.0" 曾被当作非法整数报错（注释声称容错浮点）
        ToolArgs a = new ToolArgs(Map.of(
                "int", 8, "dbl", 8.0, "str", " 7 ", "floatStr", "8.0", "frac", "8.5", "bad", "x"));
        assertEquals(8, a.intValue("int", 1));
        assertEquals(8, a.intValue("dbl", 1));
        assertEquals(7, a.intValue("str", 1));
        assertEquals(8, a.intValue("floatStr", 1));
        assertEquals(1, a.intValue("missing", 1));
        assertThrows(IllegalArgumentException.class, () -> a.intValue("frac", 1));
        assertThrows(IllegalArgumentException.class, () -> a.intValue("bad", 1));
    }
}
