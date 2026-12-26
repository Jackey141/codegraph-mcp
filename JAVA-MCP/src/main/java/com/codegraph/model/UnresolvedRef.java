package com.codegraph.model;

/**
 * 未能解析成边的引用（只披露，不伪造边）。
 *
 * @param filePath     出现位置的文件（相对仓库根，/ 分隔）
 * @param line         行号
 * @param srcKey       发起调用的方法/构造器 key，或发起继承/引用的类型 key
 * @param calleeName   被调方法名（构造调用为 {@code <init>}）；类型引用为类型名
 * @param receiverHint 接收者类型/名称（能推断时给出）；无法推断为 null
 * @param reason       原因分类：TYPE_NOT_IN_GRAPH / METHOD_NOT_FOUND / AMBIGUOUS / RECEIVER_UNKNOWN / SUPER_NOT_IN_GRAPH / CONSTRUCTOR_NOT_FOUND
 */
public record UnresolvedRef(
        String filePath,
        int line,
        String srcKey,
        String calleeName,
        String receiverHint,
        String reason
) {
}
