package com.codegraph.mcp;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** MCP 工具调用参数读取（带类型容错：模型可能把整数传成字符串/浮点）。 */
final class ToolArgs {

    private final Map<String, Object> args;

    ToolArgs(Map<String, Object> args) {
        this.args = args == null ? Map.of() : args;
    }

    String requireString(String key) {
        Object v = args.get(key);
        if (v == null) {
            throw new IllegalArgumentException("缺少必需参数: " + key);
        }
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) {
            throw new IllegalArgumentException("参数不能为空: " + key);
        }
        return s;
    }

    String stringValue(String key, String def) {
        Object v = args.get(key);
        if (v == null) {
            return def;
        }
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? def : s;
    }

    /** 字符串列表参数：接受数组或逗号分隔字符串。 */
    List<String> stringList(String key) {
        Object v = args.get(key);
        if (v == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        if (v instanceof Collection<?> c) {
            for (Object o : c) {
                if (o != null) {
                    String s = String.valueOf(o).trim();
                    if (!s.isEmpty()) {
                        out.add(s);
                    }
                }
            }
        } else {
            for (String s : String.valueOf(v).split(",")) {
                if (!s.isBlank()) {
                    out.add(s.trim());
                }
            }
        }
        return out;
    }

    int intValue(String key, int def) {
        Object v = args.get(key);
        if (v == null) {
            return def;
        }
        // v0.8.18：Number 与字符串统一按「整数或整数值浮点」口径解析。
        // 此前 Number 直接 intValue() 会把 8.5 静默截断为 8、把 2147483648L 环绕为负数，
        // 而字符串 "8.5" 会报错（v0.8.15 容错只覆盖了字符串）。
        String s = String.valueOf(v).trim();
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            try {
                double d = Double.parseDouble(s);
                if (Double.isFinite(d) && d == Math.rint(d) && d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE) {
                    return (int) d;
                }
            } catch (NumberFormatException ignored) {
                // 落到统一报错
            }
            throw new IllegalArgumentException("参数 " + key + " 需要是整数，实际为: " + v);
        }
    }

    boolean boolValue(String key, boolean def) {
        Object v = args.get(key);
        if (v == null) {
            return def;
        }
        if (v instanceof Boolean b) {
            return b;
        }
        // v0.8.15：与 CLI Args 同口径解析布尔字面量；此前 "yes"/"1"/"on" 被 Boolean.parseBoolean 静默判为 false（覆盖默认值）
        String s = String.valueOf(v).trim().toLowerCase(java.util.Locale.ROOT);
        return switch (s) {
            case "true", "1", "yes", "on" -> true;
            case "false", "0", "no", "off" -> false;
            default -> throw new IllegalArgumentException("参数 " + key + " 需要是布尔值，实际为: " + v);
        };
    }
}
