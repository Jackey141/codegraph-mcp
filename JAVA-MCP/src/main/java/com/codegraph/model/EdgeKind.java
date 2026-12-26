package com.codegraph.model;

/**
 * 图谱中的关系类型。
 * <ul>
 *   <li>CALLS：方法/构造器调用（method → method/constructor，或隐式构造指向类）</li>
 *   <li>EXTENDS / IMPLEMENTS：类型继承关系</li>
 *   <li>REFERENCES_TYPE：类型级依赖（字段/参数/返回值/局部变量/泛型参数/实例化等）</li>
 *   <li>DISPATCHES_TO（P1-2）：接口/父类方法 → 实现/覆写方法（声明级覆写事实，运行时多态分发目标）</li>
 * </ul>
 */
public enum EdgeKind {
    CALLS,
    EXTENDS,
    IMPLEMENTS,
    REFERENCES_TYPE,
    DISPATCHES_TO
}
