package com.codegraph.model;

/**
 * 符号上的注解（P1-3 框架语义的基础数据）。{@code arguments} 为注解参数的源码文本（不含注解名），
 * 例如 {@code ("/orders")} 或 {@code (name = "orders", schema = "shop")}；无参数为 {@code null}。
 */
public record AnnotationRecord(String symbolKey, String filePath, String name, String arguments, int line) {
}
