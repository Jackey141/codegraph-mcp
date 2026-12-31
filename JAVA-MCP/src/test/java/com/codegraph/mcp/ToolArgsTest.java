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

    @Test
    void numberIntValueRejectsFractionalAndOverflow() {
        // 回归（v0.8.18）：Number 此前直接 intValue() 会把 8.5 截断为 8、把越界 long 环绕
        ToolArgs a = new ToolArgs(Map.of(
                "fracDouble", 8.5d, "fracFloat", 8.5f,
                "wholeDouble", 8.0d, "nan", Double.NaN, "inf", Double.POSITIVE_INFINITY,
                "overflowLong", 2147483648L, "overflowDouble", 2.147483648e9d, "okLong", 42L));
        assertEquals(8, a.intValue("wholeDouble", 1));
        assertEquals(42, a.intValue("okLong", 1));
        for (String k : new String[]{"fracDouble", "fracFloat", "nan", "inf", "overflowLong", "overflowDouble"}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> a.intValue(k, 1), k + " 应被拒绝");
            assertTrue(e.getMessage().contains("需要是整数"), e.getMessage());
        }
    }

    @Test
    void blankOptionalArgumentsAreRejectedOnlyWhenPresent() {
        // 回归（v0.8.36）：base/head 显式空白与 coverage 显式空白/空白串、files 显式空数组，
        // 此前被 stringValue/stringList 当成缺省，分别静默退回 git 工作区模式与 @stored 覆盖率
        ToolArgs a = new ToolArgs(Map.of(
                "base", "  ", "head", "", "coverage", " \t ", "files", java.util.List.of(" "),
                "okBase", "main", "okCoverage", " @stored ", "okFiles", java.util.List.of("", " A.java ")));
        // 缺省：返回默认值 / null / 空列表
        assertEquals("def", a.nonBlankOr("missing", "def"));
        assertEquals(null, a.nonBlankOrNull("missing", "hint"));
        assertEquals(java.util.List.of(), a.nonEmptyListWhenPresent("missing"));
        // 正常值：trim 后返回
        assertEquals("main", a.nonBlankOr("okBase", ""));
        assertEquals("@stored", a.nonBlankOrNull("okCoverage", ""));
        assertEquals(java.util.List.of("A.java"), a.nonEmptyListWhenPresent("okFiles"));
        // 显式空白 / 仅空白项：抛参数错误并带参数名
        for (String k : new String[]{"base", "head"}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> a.nonBlankOr(k, ""));
            assertTrue(e.getMessage().contains("参数 " + k + " 不能为空"), e.getMessage());
        }
        IllegalArgumentException cov = assertThrows(IllegalArgumentException.class,
                () -> a.nonBlankOrNull("coverage", "不传=纯静态"));
        assertTrue(cov.getMessage().contains("参数 coverage 不能为空") && cov.getMessage().contains("不传=纯静态"), cov.getMessage());
        IllegalArgumentException files = assertThrows(IllegalArgumentException.class,
                () -> a.nonEmptyListWhenPresent("files"));
        assertTrue(files.getMessage().contains("参数 files 不能为空"), files.getMessage());
        // 空数组同样报错
        ToolArgs empty = new ToolArgs(Map.of("files", java.util.List.of()));
        assertThrows(IllegalArgumentException.class, () -> empty.nonEmptyListWhenPresent("files"));
    }
}
