package com.codegraph.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 极简 JSON 解析器（零依赖，仅用于 install 合并客户端配置时读取现有 JSON）。
 * 产物：LinkedHashMap / ArrayList / String / Long / Double / Boolean / null；非法输入抛 IllegalArgumentException。
 */
public final class MiniJson {

    private final String s;
    private int i;

    private MiniJson(String s) {
        this.s = s;
    }

    public static Object parse(String text) {
        if (text == null) {
            throw new IllegalArgumentException("JSON 为空");
        }
        MiniJson p = new MiniJson(text);
        p.skipWs();
        Object v = p.value();
        p.skipWs();
        if (p.i != p.s.length()) {
            throw new IllegalArgumentException("JSON 末尾有多余内容，位置 " + p.i);
        }
        return v;
    }

    private Object value() {
        if (i >= s.length()) {
            throw err("意外结束");
        }
        char c = s.charAt(i);
        return switch (c) {
            case '{' -> object();
            case '[' -> array();
            case '"' -> string();
            case 't', 'f', 'n' -> literal();
            default -> number();
        };
    }

    private Map<String, Object> object() {
        Map<String, Object> m = new LinkedHashMap<>();
        i++; // {
        skipWs();
        if (peek() == '}') {
            i++;
            return m;
        }
        while (true) {
            skipWs();
            if (peek() != '"') {
                throw err("对象的键必须是字符串");
            }
            String key = string();
            skipWs();
            expect(':');
            skipWs();
            m.put(key, value());
            skipWs();
            char c = peek();
            if (c == ',') {
                i++;
            } else if (c == '}') {
                i++;
                return m;
            } else {
                throw err("对象中期待 , 或 }");
            }
        }
    }

    private List<Object> array() {
        List<Object> l = new ArrayList<>();
        i++; // [
        skipWs();
        if (peek() == ']') {
            i++;
            return l;
        }
        while (true) {
            skipWs();
            l.add(value());
            skipWs();
            char c = peek();
            if (c == ',') {
                i++;
            } else if (c == ']') {
                i++;
                return l;
            } else {
                throw err("数组中期待 , 或 ]");
            }
        }
    }

    private String string() {
        i++; // opening quote
        StringBuilder sb = new StringBuilder();
        while (i < s.length()) {
            char c = s.charAt(i++);
            if (c == '"') {
                return sb.toString();
            }
            if (c < 0x20) {
                throw err("字符串中不能直接包含控制字符");
            }
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (i >= s.length()) {
                throw err("字符串转义不完整");
            }
            char e = s.charAt(i++);
            switch (e) {
                case '"' -> sb.append('"');
                case '\\' -> sb.append('\\');
                case '/' -> sb.append('/');
                case 'b' -> sb.append('\b');
                case 'f' -> sb.append('\f');
                case 'n' -> sb.append('\n');
                case 'r' -> sb.append('\r');
                case 't' -> sb.append('\t');
                case 'u' -> {
                    if (i + 4 > s.length()) {
                        throw err("\\u 转义不完整");
                    }
                    // v0.8.53：JSON 要求 Unicode 转义后恰好 4 位十六进制数字；Integer.parseInt 会接受 "+123"/"-12" 等非法写法
                    for (int k = 0; k < 4; k++) {
                        if (Character.digit(s.charAt(i + k), 16) < 0) {
                            throw err("\\u 转义非法（需要 4 位十六进制数字）");
                        }
                    }
                    sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                    i += 4;
                }
                default -> throw err("未知转义 \\" + e);
            }
        }
        throw err("字符串未闭合");
    }

    private Object literal() {
        if (s.startsWith("true", i)) {
            i += 4;
            return Boolean.TRUE;
        }
        if (s.startsWith("false", i)) {
            i += 5;
            return Boolean.FALSE;
        }
        if (s.startsWith("null", i)) {
            i += 4;
            return null;
        }
        throw err("未知字面量");
    }

    private Object number() {
        int start = i;
        if (peek() == '-') {
            i++;
        }
        if (i >= s.length()) {
            throw err("非法数字");
        }
        char first = s.charAt(i);
        if (first == '0') {
            i++;
            if (i < s.length() && Character.isDigit(s.charAt(i))) {
                throw err("非法数字：前导零");
            }
        } else if (first >= '1' && first <= '9') {
            while (i < s.length() && Character.isDigit(s.charAt(i))) {
                i++;
            }
        } else {
            throw err("非法数字");
        }
        boolean frac = false;
        if (i < s.length() && s.charAt(i) == '.') {
            frac = true;
            i++;
            if (i >= s.length() || !Character.isDigit(s.charAt(i))) {
                throw err("非法数字：小数点后缺少数字");
            }
            while (i < s.length() && Character.isDigit(s.charAt(i))) {
                i++;
            }
        }
        if (i < s.length() && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
            frac = true;
            i++;
            if (i < s.length() && (s.charAt(i) == '+' || s.charAt(i) == '-')) {
                i++;
            }
            if (i >= s.length() || !Character.isDigit(s.charAt(i))) {
                throw err("非法数字：指数缺少数字");
            }
            while (i < s.length() && Character.isDigit(s.charAt(i))) {
                i++;
            }
        }
        String num = s.substring(start, i);
        try {
            return frac ? (Object) Double.parseDouble(num) : (Object) Long.parseLong(num);
        } catch (NumberFormatException e) {
            if (frac) {
                throw err("非法数字 " + num);
            }
            // 超出 long 范围时退回 double
            try {
                return Double.parseDouble(num);
            } catch (NumberFormatException e2) {
                throw err("非法数字 " + num);
            }
        }
    }

    private char peek() {
        if (i >= s.length()) {
            throw err("意外结束");
        }
        return s.charAt(i);
    }

    private void expect(char c) {
        if (i >= s.length() || s.charAt(i) != c) {
            throw err("期待 " + c);
        }
        i++;
    }

    private void skipWs() {
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '\uFEFF') {
                i++;
            } else {
                break;
            }
        }
    }

    private IllegalArgumentException err(String msg) {
        return new IllegalArgumentException("JSON 解析失败（位置 " + i + "）: " + msg);
    }
}
