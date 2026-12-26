package com.codegraph.indexer;

import com.codegraph.model.Symbol;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 内存符号索引：为跨文件名称消歧提供一次性加载的字典。
 * 由 DB 中全部符号 + EXTENDS 边构建，索引过程中随新增边增量更新。
 */
public final class SymbolIndex {

    private final Map<String, Symbol> byKey = new HashMap<>();
    private final Map<String, List<Symbol>> typesBySimpleName = new HashMap<>();
    private final Map<String, List<Symbol>> methodsByOwnerName = new HashMap<>();
    private final Map<String, List<Symbol>> methodsByName = new HashMap<>();
    private final Map<String, Map<String, String>> fieldTypesByOwner = new HashMap<>();
    private final Map<String, String> superTypes = new HashMap<>();
    private final List<String> typeKeys = new ArrayList<>();

    public void add(Symbol s) {
        byKey.put(s.key(), s);
        switch (s.kind()) {
            case CLASS, INTERFACE, ENUM, RECORD, ANNOTATION -> {
                typesBySimpleName.computeIfAbsent(s.name(), k -> new ArrayList<>()).add(s);
                typeKeys.add(s.key());
            }
            case METHOD, CONSTRUCTOR -> {
                String owner = s.parentKey() == null ? "" : s.parentKey();
                methodsByOwnerName.computeIfAbsent(owner + "#" + s.name(), k -> new ArrayList<>()).add(s);
                methodsByName.computeIfAbsent(s.name(), k -> new ArrayList<>()).add(s);
            }
            case FIELD -> {
                String owner = s.parentKey() == null ? "" : s.parentKey();
                String simple = TypeNames.simpleFromTypeText(s.returnType());
                if (simple != null) {
                    fieldTypesByOwner.computeIfAbsent(owner, k -> new HashMap<>()).put(s.name(), simple);
                }
            }
        }
    }

    /** 记录继承关系（仅 EXTENDS；IMPLEMENTS 不参与方法查找链）。 */
    public void addSuper(String typeKey, String superKey) {
        if (typeKey != null && superKey != null && !typeKey.equals(superKey)) {
            superTypes.putIfAbsent(typeKey, superKey);
        }
    }

    public Symbol get(String key) {
        return byKey.get(key);
    }

    public List<Symbol> methodsOf(String ownerKey, String name) {
        return methodsByOwnerName.getOrDefault(ownerKey + "#" + name, List.of());
    }

    public List<Symbol> methodsByName(String name) {
        return methodsByName.getOrDefault(name, List.of());
    }

    public String superOf(String typeKey) {
        return superTypes.get(typeKey);
    }

    public String fieldType(String ownerKey, String fieldName) {
        Map<String, String> m = fieldTypesByOwner.get(ownerKey);
        return m == null ? null : m.get(fieldName);
    }

    /** 从 typeKey 出发沿 extends 向上（含自身），带环保护。 */
    public List<String> hierarchy(String typeKey) {
        List<String> chain = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String t = typeKey;
        while (t != null && seen.add(t)) {
            chain.add(t);
            t = superTypes.get(t);
        }
        return chain;
    }

    /**
     * 把源码中的类型名（简单名/嵌套名/全限定名）解析为图谱内的类型符号。
     * 顺序：全限定精确 → 显式 import → 通配 import → 同包 → 全局唯一简单名。
     * 无法唯一确定时返回空（宁缺毋滥，避免错边）。
     */
    public Optional<Symbol> resolveType(String rawName, String pkg, List<String> imports) {
        if (rawName == null) {
            return Optional.empty();
        }
        String name = rawName.trim();
        while (name.endsWith("[]")) {
            name = name.substring(0, name.length() - 2);
        }
        if (name.isEmpty()) {
            return Optional.empty();
        }
        if (name.contains(".")) {
            Symbol exact = byKey.get(name);
            if (exact != null && exact.isType()) {
                return Optional.of(exact);
            }
            List<Symbol> suffix = new ArrayList<>();
            for (String k : typeKeys) {
                if (k.endsWith("." + name)) {
                    suffix.add(byKey.get(k));
                }
            }
            if (suffix.size() == 1) {
                return Optional.of(suffix.get(0));
            }
            if (suffix.size() > 1 && pkg != null && !pkg.isEmpty()) {
                for (Symbol s : suffix) {
                    if (s.key().startsWith(pkg + ".")) {
                        return Optional.of(s);
                    }
                }
            }
            return Optional.empty();
        }
        if (imports != null) {
            // 显式 import
            for (String imp : imports) {
                if (imp.endsWith(".*")) {
                    continue;
                }
                int dot = imp.lastIndexOf('.');
                String simple = dot >= 0 ? imp.substring(dot + 1) : imp;
                if (simple.equals(name)) {
                    Symbol s = byKey.get(imp);
                    if (s != null && s.isType()) {
                        return Optional.of(s);
                    }
                }
            }
            // 通配 import
            for (String imp : imports) {
                if (!imp.endsWith(".*")) {
                    continue;
                }
                Symbol s = byKey.get(imp.substring(0, imp.length() - 2) + "." + name);
                if (s != null && s.isType()) {
                    return Optional.of(s);
                }
            }
        }
        if (pkg != null && !pkg.isEmpty()) {
            Symbol samePkg = byKey.get(pkg + "." + name);
            if (samePkg != null && samePkg.isType()) {
                return Optional.of(samePkg);
            }
        }
        List<Symbol> simple = typesBySimpleName.get(name);
        if (simple == null || simple.isEmpty()) {
            return Optional.empty();
        }
        if (simple.size() == 1) {
            return Optional.of(simple.get(0));
        }
        if (pkg != null && !pkg.isEmpty()) {
            for (Symbol s : simple) {
                if (s.key().startsWith(pkg + ".")) {
                    return Optional.of(s);
                }
            }
        }
        if (imports != null) {
            for (String imp : imports) {
                for (Symbol s : simple) {
                    if (s.key().equals(imp)) {
                        return Optional.of(s);
                    }
                }
            }
        }
        return Optional.empty();
    }
}
