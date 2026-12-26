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
        if (v instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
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
        return Boolean.parseBoolean(String.valueOf(v).trim());
    }
}
