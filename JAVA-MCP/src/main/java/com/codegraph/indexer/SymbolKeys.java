package com.codegraph.indexer;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.NodeList;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 符号 key 的统一构造规则（索引器与 Symbol Solver 结果共用，保证键完全一致）。
 *
 * <p>类型：{@code pkg.Outer.Inner}（默认包省略前缀）；方法：{@code pkg.Cls#m(SimpleType1,SimpleType2)}；
 * 构造器：{@code pkg.Cls#<init>(...)}；字段：{@code pkg.Cls#name}。参数类型取 AST 简单名（泛型只留外层名、数组带 {@code []}）。
 */
final class SymbolKeys {

    private SymbolKeys() {
    }

    /** 类型的全限定 key（含嵌套类型的父级链）。 */
    static String typeKey(TypeDeclaration<?> td) {
        Deque<String> names = new ArrayDeque<>();
        Node cur = td;
        while (cur != null) {
            if (cur instanceof TypeDeclaration<?> t) {
                names.addFirst(t.getNameAsString());
            }
            cur = cur.getParentNode().orElse(null);
        }
        String pkg = td.findCompilationUnit()
                .flatMap(CompilationUnit::getPackageDeclaration)
                .map(pd -> pd.getNameAsString())
                .orElse("");
        String joined = String.join(".", names);
        return pkg.isEmpty() ? joined : pkg + "." + joined;
    }

    /** 成员（方法/构造器/字段）所属类型的 key；找不到命名类型（如匿名类内部）返回空串。 */
    static String ownerTypeKey(Node member) {
        Node cur = member.getParentNode().orElse(null);
        while (cur != null) {
            if (cur instanceof TypeDeclaration<?> t) {
                return typeKey(t);
            }
            cur = cur.getParentNode().orElse(null);
        }
        return "";
    }

    static String methodKey(MethodDeclaration md) {
        return ownerTypeKey(md) + "#" + md.getNameAsString() + "(" + String.join(",", paramKeyTypes(md.getParameters())) + ")";
    }

    static String constructorKey(ConstructorDeclaration cd) {
        return ownerTypeKey(cd) + "#<init>(" + String.join(",", paramKeyTypes(cd.getParameters())) + ")";
    }

    /** 参数 key 类型列表：识别不了（如未知类型）时退回去空格的源码文本。 */
    static List<String> paramKeyTypes(NodeList<Parameter> params) {
        List<String> out = new ArrayList<>();
        for (Parameter p : params) {
            String s = TypeNames.simpleTypeName(p.getType());
            out.add(s == null ? p.getType().asString().replace(" ", "") : s);
        }
        return out;
    }

    /** 从解析器返回的类型文本（可能带包名/泛型/数组/变长）归一成与 key 一致的简单参数类型。 */
    static String normalizeResolvedTypeText(String text) {
        return TypeNames.simpleFromTypeText(text);
    }
}
