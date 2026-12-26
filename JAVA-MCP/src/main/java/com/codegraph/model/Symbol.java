package com.codegraph.model;

/**
 * 符号（类/接口/枚举/记录/方法/构造器/字段）。
 *
 * <p>key 规则：
 * <ul>
 *   <li>类型：{@code com.acme.Foo}（嵌套类型为 {@code com.acme.Foo.Inner}）</li>
 *   <li>方法：{@code com.acme.Foo#bar(String,int)}（参数用简单类型名）</li>
 *   <li>构造器：{@code com.acme.Foo#<init>(String)}</li>
 *   <li>字段：{@code com.acme.Foo#fieldName}</li>
 * </ul>
 */
public record Symbol(
        String key,
        SymbolKind kind,
        String name,
        String qualifiedName,
        String parentKey,
        String filePath,
        int startLine,
        int endLine,
        String signature,
        String returnType,
        boolean test,
        String modifiers,
        String javadoc,
        int complexity,
        String origin
) {

    public static final String ORIGIN_LOMBOK = "lombok";
    public static final String ORIGIN_RECORD = "record";

    /** 兼容旧调用：无复杂度/来源信息。 */
    public Symbol(String key, SymbolKind kind, String name, String qualifiedName, String parentKey, String filePath,
                  int startLine, int endLine, String signature, String returnType, boolean test, String modifiers,
                  String javadoc) {
        this(key, kind, name, qualifiedName, parentKey, filePath, startLine, endLine, signature, returnType,
                test, modifiers, javadoc, 0, null);
    }

    public boolean isType() {
        return kind.isType();
    }

    /** 是否由 Lombok 注解合成。 */
    public boolean isLombok() {
        return ORIGIN_LOMBOK.equals(origin);
    }

    /** 所属类型 key（方法/字段为其 parentKey；类型为自身）。 */
    public String ownerTypeKey() {
        if (kind.isType()) {
            return key;
        }
        if (parentKey != null) {
            return parentKey;
        }
        int i = key.indexOf('#');
        return i > 0 ? key.substring(0, i) : key;
    }
}
