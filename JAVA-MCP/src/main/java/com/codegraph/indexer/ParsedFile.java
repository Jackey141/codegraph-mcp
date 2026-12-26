package com.codegraph.indexer;

import com.codegraph.indexer.SolverContext.OverrideRef;
import com.codegraph.model.AnnotationRecord;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.Symbol;

import java.util.List;

/**
 * 一个 Java 源文件的解析产物（尚未做跨文件符号解析）。
 *
 * @param path      相对仓库根目录的路径（统一使用 /）
 * @param packageName 包名，默认包为空串
 * @param imports   非静态 import（显式 import 为全限定名，通配为 a.b.*）
 * @param testFile  是否测试文件（位于 src/test/java 或文件名匹配 *Test/*Tests/*IT/*Spec 等）
 * @param symbols   本文件声明的符号
 * @param calls     本文件方法体内的原始调用点（接收者类型为启发式推断）
 * @param typeRefs    类型级引用（继承/实现/依赖）
 * @param overrides   Symbol Solver 解析出的方法覆写事实（P1-2 分发边的输入；fast 模式为空）
 * @param annotations 类型/方法/构造器/字段上的注解（P1-3 框架语义）
 */
public record ParsedFile(
        String path,
        String packageName,
        List<String> imports,
        boolean testFile,
        List<Symbol> symbols,
        List<RawCall> calls,
        List<TypeRef> typeRefs,
        List<OverrideRef> overrides,
        List<AnnotationRecord> annotations
) {
    /** 兼容旧调用（无覆写/注解信息）。 */
    public ParsedFile(String path, String packageName, List<String> imports, boolean testFile, List<Symbol> symbols,
                      List<RawCall> calls, List<TypeRef> typeRefs) {
        this(path, packageName, imports, testFile, symbols, calls, typeRefs, List.of(), List.of());
    }

    /**
     * 原始调用点。
     *
     * @param ownerKey      发起调用的方法/构造器 key
     * @param receiverType  接收者类型简单名（如 {@code calculator} 变量推断为 {@code PricingCalculator}）；无法判定为 null
     * @param implicitThis  无接收者 / this. 调用
     * @param superCall     super. 调用
     * @param methodName    被调方法名；构造调用为 {@code <init>}
     * @param argCount      实参个数；方法引用（Foo::bar）为 -1 表示未知
     * @param argTypes      实参类型简单名（字面量/变量/new 能推断的才填，其余 null）
     * @param line          调用点表达式起始行
     * @param solver        Symbol Solver 解析结果（可空）
     * @param nameLine      方法名/构造类型名记号所在行（多行链式调用时与 {@code line} 不同；SCIP occurrence 按记号位置记行）
     */
    public record RawCall(
            String ownerKey,
            String receiverType,
            boolean implicitThis,
            boolean superCall,
            String methodName,
            int argCount,
            List<String> argTypes,
            int line,
            SolverCall solver,
            int nameLine
    ) {
        /** 兼容旧调用（名字行与表达式起始行相同）。 */
        public RawCall(String ownerKey, String receiverType, boolean implicitThis, boolean superCall,
                       String methodName, int argCount, List<String> argTypes, int line, SolverCall solver) {
            this(ownerKey, receiverType, implicitThis, superCall, methodName, argCount, argTypes, line, solver, line);
        }

        /** 无 Solver 信息（fast 模式）。 */
        public RawCall(String ownerKey, String receiverType, boolean implicitThis, boolean superCall,
                       String methodName, int argCount, List<String> argTypes, int line) {
            this(ownerKey, receiverType, implicitThis, superCall, methodName, argCount, argTypes, line, null, line);
        }
    }

    /**
     * Symbol Solver 对该调用点的声明级解析结果（{@code null} 表示未启用 Solver）。
     *
     * @param status           {@link Status#RESOLVED} 解析到具体声明；{@link Status#TYPE_ONLY} 只确认了构造目标类型；{@link Status#FAILED} 解析失败
     * @param targetKey        被调方法/构造器的符号 key（按 {@link SymbolKeys} 规则；外部类型按反射签名拼出）
     * @param declaringTypeKey 声明方类型 key（全限定名；外部类型如 {@code java.lang.String}）
     * @param detail           FAILED 时的简短原因（异常类型/消息）
     */
    public record SolverCall(Status status, String targetKey, String declaringTypeKey, String detail) {

        public enum Status {RESOLVED, TYPE_ONLY, FAILED}

        public static SolverCall resolved(String targetKey, String declaringTypeKey) {
            return new SolverCall(Status.RESOLVED, targetKey, declaringTypeKey, null);
        }

        /** 只确认了目标类型（如匿名类构造 / 构造器解析失败但类型可解析）。 */
        public static SolverCall typeOnly(String declaringTypeKey) {
            return new SolverCall(Status.TYPE_ONLY, null, declaringTypeKey, null);
        }

        public static SolverCall failed(String detail) {
            return new SolverCall(Status.FAILED, null, null, detail);
        }
    }

    /**
     * 类型级引用。
     *
     * @param ownerKey         引用方类型 key
     * @param targetSimpleName 目标类型原始名称（可能是简单名、嵌套名或全限定名）
     * @param kind             EXTENDS / IMPLEMENTS / REFERENCES_TYPE
     * @param line             出现行号
     * @param solverResolved   是否由 Symbol Solver 解析为全限定名（{@code targetSimpleName} 即为全限定名）；
     *                         解析到仓库外类型的 REFERENCES_TYPE 仍会交给 CallResolver 判定后静默丢弃
     */
    public record TypeRef(
            String ownerKey,
            String targetSimpleName,
            EdgeKind kind,
            int line,
            boolean solverResolved
    ) {
        /** 启发式类型引用（fast 模式或 Solver 解析失败时的回退）。 */
        public TypeRef(String ownerKey, String targetSimpleName, EdgeKind kind, int line) {
            this(ownerKey, targetSimpleName, kind, line, false);
        }
    }
}
