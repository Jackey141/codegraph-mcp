package com.codegraph.indexer;

import com.codegraph.model.Symbol;
import com.codegraph.model.SymbolKind;

import java.util.ArrayList;
import java.util.List;

/**
 * JDT / SCIP 共用的「声明级目标 → 图谱符号 key」映射（与 Solver 路径同一证据口径）。
 *
 * <p>规则：声明方类型必须在图谱内才可能产出边（{@code EXTERNAL} 表示解析到外部类型）；
 * 构造符优先匹配同参数个数的构造器，否则指向类型符号（默认构造器 / 重载不可消歧，与 Solver 一致）；
 * 方法按 owner + 方法名 + 参数个数过滤，重载再用参数简单类型消歧，仍有歧义时返回 {@code NONE} 交回 Solver。
 */
final class PreciseTargets {

    private PreciseTargets() {
    }

    static PreciseResolver.Outcome map(SymbolIndex index, String ownerFqn, String methodName, int argCount,
                                       boolean ctor, String[] paramSimple, String resolverId) {
        if (ownerFqn == null || ownerFqn.isEmpty()) {
            return PreciseResolver.Outcome.none();
        }
        if (ownerFqn.startsWith("<")) {
            // 匿名/局部类型（JDT 占位 owner）：已解析到局部声明，不在图谱内 → 不建边也不算缺口
            return PreciseResolver.Outcome.external();
        }
        Symbol owner = index.get(ownerFqn);
        if (owner == null || !owner.isType()) {
            // JDT/SCIP 已解析到声明方（JDK / 第三方 / 匿名局部类）——仓库内无对应类型声明，不建边、不算缺口
            return PreciseResolver.Outcome.external();
        }
        if (ctor) {
            List<Symbol> allCtors = index.methodsOf(ownerFqn, "<init>");
            List<Symbol> ctors = filterArity(allCtors, argCount);
            if (ctors.size() > 1 && paramSimple != null && paramSimple.length == argCount) {
                // 同参数个数的构造器重载：用精确层给出的声明参数类型消歧（与普通方法同一口径）
                List<Symbol> byType = new ArrayList<>();
                for (Symbol s : ctors) {
                    if (paramsCompatible(TypeNames.paramTypes(s.key()), paramSimple)) {
                        byType.add(s);
                    }
                }
                if (byType.size() == 1) {
                    return PreciseResolver.Outcome.target(byType.get(0).key());
                }
            }
            if (ctors.size() == 1) {
                return PreciseResolver.Outcome.target(ctors.get(0).key());
            }
            if (ctors.isEmpty()) {
                List<Symbol> vaCtors = filterVarargs(allCtors, argCount);
                if (vaCtors.size() == 1) {
                    return PreciseResolver.Outcome.target(vaCtors.get(0).key());
                }
            }
            // 默认构造器 / 重载仍无法消歧：构造该类型本身是确切事实 → 指向类型符号
            return PreciseResolver.Outcome.target(ownerFqn);
        }
        List<Symbol> methods = index.methodsOf(ownerFqn, methodName);
        if (methods.isEmpty()) {
            // 枚举编译器合成方法 values()/valueOf(String)：类型级事实，指向枚举类型（与 Solver 一致）
            if (owner.kind() == SymbolKind.ENUM && isEnumSynthetic(methodName, argCount)) {
                return PreciseResolver.Outcome.target(ownerFqn);
            }
            // record 内建方法（toString/equals/hashCode）：编译器合成但图谱不建符号 → 不建边也不算缺口
            if (owner.kind() == SymbolKind.RECORD && isRecordBuiltin(methodName, argCount)) {
                return PreciseResolver.Outcome.external();
            }
            // 声明方在仓库内，但方法不在图谱（继承认定差异 / 合成成员）：交回 Solver 决定
            return PreciseResolver.Outcome.none();
        }
        List<Symbol> byArity = filterArity(methods, argCount);
        if (byArity.isEmpty()) {
            // 变长参数：JDT/SCIP 的事实实参个数是调用处个数，而符号 key 记录的是声明形参个数
            List<Symbol> varargs = filterVarargs(methods, argCount);
            if (varargs.size() == 1) {
                return PreciseResolver.Outcome.target(varargs.get(0).key());
            }
            // 枚举合成方法可能被显式声明（非空 methods 路径）：同样按类型级事实处理
            if (owner.kind() == SymbolKind.ENUM && isEnumSynthetic(methodName, argCount)) {
                return PreciseResolver.Outcome.target(ownerFqn);
            }
            return PreciseResolver.Outcome.none();
        }
        if (byArity.size() == 1) {
            return PreciseResolver.Outcome.target(byArity.get(0).key());
        }
        if (paramSimple != null && paramSimple.length == argCount) {
            List<Symbol> byType = new ArrayList<>();
            for (Symbol s : byArity) {
                if (paramsCompatible(TypeNames.paramTypes(s.key()), paramSimple)) {
                    byType.add(s);
                }
            }
            if (byType.size() == 1) {
                return PreciseResolver.Outcome.target(byType.get(0).key());
            }
        }
        return PreciseResolver.Outcome.none();
    }

    private static List<Symbol> filterArity(List<Symbol> cands, int argCount) {
        if (argCount < 0) {
            return cands;
        }
        List<Symbol> out = new ArrayList<>();
        for (Symbol s : cands) {
            if (TypeNames.paramCount(s.key()) == argCount) {
                out.add(s);
            }
        }
        return out;
    }

    /**
     * 变长参数候选：签名最后一个形参带 {@code ...}，且实参个数 ≥ 形参个数 - 1
     * （key 里可变参数记组件类型一个形参，如 {@code obj(Object)} 对应 {@code obj(Object... kv)}）。
     */
    private static List<Symbol> filterVarargs(List<Symbol> cands, int argCount) {
        if (argCount < 0) {
            return List.of();
        }
        List<Symbol> out = new ArrayList<>();
        for (Symbol s : cands) {
            if (isVarargs(s) && argCount >= Math.max(0, TypeNames.paramCount(s.key()) - 1)) {
                out.add(s);
            }
        }
        return out;
    }

    private static boolean isVarargs(Symbol s) {
        String sig = s.signature();
        if (sig == null || sig.indexOf("...") < 0) {
            return false;
        }
        int close = sig.lastIndexOf(')');
        String params = close < 0 ? sig : sig.substring(0, close);
        int open = params.lastIndexOf('(');
        if (open >= 0) {
            params = params.substring(open + 1);
        }
        String last = params.contains(",") ? params.substring(params.lastIndexOf(',') + 1) : params;
        return last.contains("...");
    }

    private static boolean isEnumSynthetic(String methodName, int argCount) {
        return ("values".equals(methodName) && argCount == 0) || ("valueOf".equals(methodName) && argCount == 1);
    }

    private static boolean isRecordBuiltin(String methodName, int argCount) {
        if ("toString".equals(methodName) || "hashCode".equals(methodName)) {
            return argCount == 0;
        }
        return "equals".equals(methodName) && argCount == 1;
    }

    /** key 参数简单类型与绑定参数简单类型比对（变长参数：绑定为数组、key 为组件类型时也视为匹配）。 */
    private static boolean paramsCompatible(List<String> keyParams, String[] bound) {
        if (keyParams.size() != bound.length) {
            return false;
        }
        for (int i = 0; i < bound.length; i++) {
            if (!oneCompatible(keyParams.get(i), bound[i])) {
                return false;
            }
        }
        return true;
    }

    private static boolean oneCompatible(String keyParam, String boundParam) {
        if (boundParam == null) {
            return false;
        }
        String b = boundParam.trim();
        int lt = b.indexOf('<');
        if (lt >= 0) {
            b = b.substring(0, lt);
        }
        // 嵌套类型的绑定名可能带包路径：只取最后一个 '.'
        int dot = b.lastIndexOf('.');
        if (dot >= 0 && !b.endsWith("[]")) {
            b = b.substring(dot + 1);
        }
        if (keyParam.equals(b)) {
            return true;
        }
        // 变长参数：key 记组件类型（String），绑定记数组（String[]）
        return b.endsWith("[]") && keyParam.equals(b.substring(0, b.length() - 2));
    }
}
