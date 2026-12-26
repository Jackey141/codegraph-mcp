package com.codegraph.indexer;

/** 单文件 Java 解析失败（不中断整个仓库索引）。 */
public final class ParseFailureException extends Exception {

    private final String path;

    public ParseFailureException(String path, String message) {
        super(message == null || message.isBlank() ? "unknown parse error" : message);
        this.path = path;
    }

    public String path() {
        return path;
    }
}
