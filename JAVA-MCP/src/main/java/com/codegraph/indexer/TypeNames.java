package com.codegraph.indexer;

import com.github.javaparser.ast.type.Type;

import java.util.ArrayList;
import java.util.List;

/** 类型名与符号 key 的解析小工具。 */
public final class TypeNames {

    private TypeNames() {
    }

    /** AST Type → 简单类型名（含数组后缀），无法识别返回 null。 */
    public static String simpleTypeName(Type t) {
        if (t == null) {
            return null;
        }
        if (t.isArrayType()) {
            String comp = simpleTypeName(t.asArrayType().getComponentType());
            return comp == null ? null : comp + "[]";
        }
        if (t.isPrimitiveType()) {
            return t.asPrimitiveType().asString();
        }
        if (t.isVoidType()) {
            return "void";
        }
        if (t.isVarType()) {
            return "var";
        }
        if (t.isClassOrInterfaceType()) {
            return t.asClassOrInterfaceType().getNameAsString();
        }
        return null;
    }

    /**
     * 从源码文本形式的类型（如 {@code com.acme.Order}、{@code List<Order>}、{@code Order[]}）取简单名。
     * 泛型容器只取外层类型名（List），因为成员调用的接收者实际是容器。
     */
    public static String simpleFromTypeText(String text) {
        if (text == null) {
            return null;
        }
        String s = text.trim();
        if (s.isEmpty()) {
            return null;
        }
        int lt = s.indexOf('<');
        if (lt >= 0) {
            s = s.substring(0, lt).trim();
        }
        while (s.endsWith("[]")) {
            s = s.substring(0, s.length() - 2).trim();
        }
        int dot = s.lastIndexOf('.');
        if (dot >= 0) {
            s = s.substring(dot + 1);
        }
        return s.isEmpty() ? null : s;
    }

    /** 符号 key 中的所属类型 key：{@code com.acme.Foo#bar(int)} → {@code com.acme.Foo}。 */
    public static String typeKeyOf(String symbolKey) {
        int hash = symbolKey.indexOf('#');
        return hash > 0 ? symbolKey.substring(0, hash) : symbolKey;
    }

    /** 方法 key 的参数个数：{@code Foo#bar(String,int)} → 2。 */
    public static int paramCount(String methodKey) {
        return paramTypes(methodKey).size();
    }

    /** 方法 key 的参数简单类型列表。 */
    public static List<String> paramTypes(String methodKey) {
        List<String> out = new ArrayList<>();
        int open = methodKey.indexOf('(');
        int close = methodKey.lastIndexOf(')');
        if (open < 0 || close <= open) {
            return out;
        }
        String inside = methodKey.substring(open + 1, close).trim();
        if (inside.isEmpty()) {
            return out;
        }
        for (String part : inside.split(",")) {
            out.add(part.trim());
        }
        return out;
    }
}
