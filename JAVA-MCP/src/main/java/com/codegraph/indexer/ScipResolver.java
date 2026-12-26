package com.codegraph.indexer;

import com.codegraph.indexer.ParsedFile.RawCall;
import com.codegraph.model.Edge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SCIP 导入（P2 {@code --resolver scip}）：读取 scip-java 产出的 {@code index.scip}（protobuf，无第三方依赖的手写
 * wire-format 读取器），把文档里的引用出现点（occurrence）转成「调用点 → 声明级目标」事实。
 *
 * <p>SCIP 符号 {@code scheme manager package version descriptors} 的 descriptors 段带全限定类型与方法名
 * （如 {@code com/acme/OrderService#placeOrder().}），因此目标类型/方法可直接映射回图谱符号 key（经
 * {@link PreciseTargets}，与 JDT 同一口径）。只处理引用角色出现点；定义（{@code Definition} 位）跳过。
 * 外部符号（JDK / 第三方，文档里没有定义）→ {@code EXTERNAL}（不建边、不算缺口）；非方法（字段/类型）出现点不进调用事实。
 */
public final class ScipResolver implements PreciseResolver {

    /** 调用事实：某文件某行上对 ownerFqn 的类型/方法/构造器引用。 */
    record Fact(int line, String ownerFqn, String name, boolean type, boolean ctor) {
    }

    private final Map<String, List<Fact>> factsByFile;
    private final Map<String, Integer> cursors = new HashMap<>();
    private final int documentCount;
    private final int occurrenceCount;
    private final int factCount;
    private final String fileName;

    private ScipResolver(Map<String, List<Fact>> factsByFile, int documentCount, int occurrenceCount, int factCount,
                         String fileName) {
        this.factsByFile = factsByFile;
        this.documentCount = documentCount;
        this.occurrenceCount = occurrenceCount;
        this.factCount = factCount;
        this.fileName = fileName;
    }

    @Override
    public String id() {
        return Edge.RESOLVER_SCIP;
    }

    @Override
    public Map<String, Object> summary() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tool", "scip");
        m.put("file", fileName);
        m.put("documents", documentCount);
        m.put("occurrences", occurrenceCount);
        m.put("callFacts", factCount);
        return m;
    }

    @Override
    public Outcome resolveCall(String relPath, RawCall call, SymbolIndex index) {
        List<Fact> facts = factsByFile.get(relPath.replace('\\', '/'));
        if (facts == null || facts.isEmpty()) {
            return Outcome.none();
        }
        boolean ctorCall = "<init>".equals(call.methodName());
        // SCIP occurrence 按方法名记号位置记行（nameLine）；多行链式调用时与表达式起始行不同。
        // 先按 nameLine 匹配；没有事实时再退回表达式起始行（兼容只按表达式行编码的索引）。
        int matchedLine = call.nameLine();
        Candidates cs = collect(facts, call, ctorCall, matchedLine);
        if (cs.empty() && call.nameLine() != call.line()) {
            matchedLine = call.line();
            cs = collect(facts, call, ctorCall, matchedLine);
        }
        List<Fact> cands = cs.cands();
        if (cands.isEmpty()) {
            return Outcome.none();
        }
        // 同一行多个构造/同名调用：按源码出现顺序配对（游标按命中的记号行分组）
        String ck = relPath.replace('\\', '/') + "#" + matchedLine + "|"
                + (ctorCall ? "<init>" : call.methodName() + "|" + call.argCount());
        int idx = cursors.merge(ck, 1, Integer::sum) - 1;
        if (idx < cands.size()) {
            Fact f = cands.get(idx);
            Outcome o = PreciseTargets.map(index, f.ownerFqn(), ctorCall ? "<init>" : f.name(), call.argCount(),
                    ctorCall || f.ctor(), null, id());
            if (o.kind() != Kind.NONE) {
                return o;
            }
        }
        Outcome external = null;
        for (Fact f : cands) {
            Outcome o = PreciseTargets.map(index, f.ownerFqn(), ctorCall ? "<init>" : f.name(), call.argCount(),
                    ctorCall || f.ctor(), null, id());
            if (o.kind() == Kind.TARGET) {
                return o;
            }
            if (o.kind() == Kind.EXTERNAL) {
                external = o;
            }
        }
        return external != null ? external : Outcome.none();
    }

    private record Candidates(List<Fact> cands) {
        boolean empty() {
            return cands.isEmpty();
        }
    }

    /** 收集某一行上与调用点匹配的 SCIP 事实（非构造按方法名；构造合并 ctor 事实与类型事实）。 */
    private static Candidates collect(List<Fact> facts, RawCall call, boolean ctorCall, int line) {
        List<Fact> cands = new ArrayList<>();
        List<Fact> ctorCands = new ArrayList<>();
        List<Fact> typeCands = new ArrayList<>();
        // 构造调用带接收者类型（源码 new Foo(...)）：只取同名类型的事实，避免被同行其它类型引用点错配
        String wantOwner = ctorCall ? simpleName(call.receiverType()) : null;
        for (Fact f : facts) {
            if (f.line() != line) {
                continue;
            }
            if (ctorCall) {
                if (wantOwner != null && !wantOwner.equals(simpleName(f.ownerFqn()))) {
                    continue;
                }
                if (f.ctor()) {
                    ctorCands.add(f);
                } else if (f.type()) {
                    typeCands.add(f);
                }
            } else if (!f.type() && call.methodName().equals(f.name())) {
                cands.add(f);
            }
        }
        if (ctorCall) {
            // 构造调用：<init> 事实与类型事实（SCIP 对默认构造器常只记类型符号）合并；同一 owner 去重
            Set<String> seenOwners = new HashSet<>();
            for (Fact f : ctorCands) {
                if (seenOwners.add(f.ownerFqn())) {
                    cands.add(f);
                }
            }
            for (Fact f : typeCands) {
                if (seenOwners.add(f.ownerFqn())) {
                    cands.add(f);
                }
            }
        }
        return new Candidates(cands);
    }

    /** 类型名去掉泛型/数组后的简单名（用于把 new Foo(...) 与 SCIP 事实的声明方对齐）。 */
    private static String simpleName(String typeName) {
        if (typeName == null) {
            return null;
        }
        String s = typeName.trim();
        int lt = s.indexOf('<');
        if (lt >= 0) {
            s = s.substring(0, lt);
        }
        while (s.endsWith("[]")) {
            s = s.substring(0, s.length() - 2);
        }
        int dot = s.lastIndexOf('.');
        if (dot >= 0) {
            s = s.substring(dot + 1);
        }
        return s.isEmpty() ? null : s;
    }

    // ------------------------------------------------------------------ 解析入口

    /**
     * 读取并解析 SCIP 文件。
     *
     * @throws IOException 文件不可读或不是合法的 protobuf wire 数据
     */
    public static ScipResolver parse(Path scipFile) throws IOException {
        byte[] bytes = Files.readAllBytes(scipFile);
        Map<String, List<Fact>> factsByFile = new LinkedHashMap<>();
        int[] counts = new int[2]; // documents, occurrences
        Proto r = new Proto(bytes, 0, bytes.length);
        while (!r.eof()) {
            long tag = r.varint();
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            if (field == 2 && wire == 2) {
                byte[] docBytes = r.bytes();
                parseDocument(docBytes, factsByFile, counts);
            } else {
                r.skip(wire);
            }
        }
        int factCount = 0;
        for (List<Fact> l : factsByFile.values()) {
            factCount += l.size();
        }
        return new ScipResolver(factsByFile, counts[0], counts[1], factCount, scipFile.getFileName().toString());
    }

    private static void parseDocument(byte[] docBytes, Map<String, List<Fact>> factsByFile, int[] counts) {
        counts[0]++;
        Proto r = new Proto(docBytes, 0, docBytes.length);
        String path = null;
        List<byte[]> occBytes = new ArrayList<>();
        while (!r.eof()) {
            long tag = r.varint();
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            if (field == 1 && wire == 2) {
                path = r.str();
            } else if (field == 2 && wire == 2) {
                occBytes.add(r.bytes());
            } else {
                r.skip(wire);
            }
        }
        if (path == null || path.isEmpty()) {
            return;
        }
        path = path.replace('\\', '/');
        while (path.startsWith("./")) {
            path = path.substring(2);
        }
        List<Fact> facts = factsByFile.computeIfAbsent(path, k -> new ArrayList<>());
        Set<String> seen = new HashSet<>();
        for (byte[] ob : occBytes) {
            counts[1]++;
            Occurrence occ = parseOccurrence(ob);
            if (occ == null || occ.symbol() == null || occ.definition()) {
                continue;
            }
            Sym sym = parseSymbol(occ.symbol());
            if (sym == null || sym.field()) {
                continue;
            }
            // 本地变量出现点（local）已由 parseSymbol 过滤；重复出现点去重
            String key = occ.line() + "|" + sym.ownerFqn() + "|" + sym.name() + "|" + sym.type() + "|" + sym.ctor();
            if (seen.add(key)) {
                facts.add(new Fact(occ.line(), sym.ownerFqn(), sym.name(), sym.type(), sym.ctor()));
            }
        }
    }

    private record Occurrence(int line, String symbol, boolean definition) {
    }

    private static Occurrence parseOccurrence(byte[] bytes) {
        Proto r = new Proto(bytes, 0, bytes.length);
        String symbol = null;
        long roles = 0;
        int startLine = -1;
        int typedLine = -1;
        while (!r.eof()) {
            long tag = r.varint();
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            switch (field) {
                case 1 -> { // range: packed repeated int32（或单个 varint）
                    if (wire == 2) {
                        Proto sub = new Proto(r.bytes());
                        if (!sub.eof()) {
                            startLine = (int) sub.varint();
                        }
                    } else if (wire == 0) {
                        long v = r.varint();
                        if (startLine < 0) {
                            startLine = (int) v;
                        }
                    } else {
                        r.skip(wire);
                    }
                }
                case 2 -> {
                    if (wire == 2) {
                        symbol = r.str();
                    } else {
                        r.skip(wire);
                    }
                }
                case 3 -> {
                    if (wire == 0) {
                        roles = r.varint();
                    } else {
                        r.skip(wire);
                    }
                }
                case 8 -> { // SingleLineRange { line = 1, start_character = 2, end_character = 3 }
                    if (wire == 2) {
                        Proto sub = new Proto(r.bytes());
                        while (!sub.eof()) {
                            long st = sub.varint();
                            if ((st >>> 3) == 1 && (st & 7) == 0) {
                                typedLine = (int) sub.varint();
                            } else {
                                sub.skip((int) (st & 7));
                            }
                        }
                    } else {
                        r.skip(wire);
                    }
                }
                case 9 -> { // MultiLineRange { start_line = 1, start_character = 2, end_line = 3, end_character = 4 }
                    if (wire == 2) {
                        Proto sub = new Proto(r.bytes());
                        while (!sub.eof()) {
                            long st = sub.varint();
                            if ((st >>> 3) == 1 && (st & 7) == 0) {
                                typedLine = (int) sub.varint();
                            } else {
                                sub.skip((int) (st & 7));
                            }
                        }
                    } else {
                        r.skip(wire);
                    }
                }
                default -> r.skip(wire);
            }
        }
        int line0 = typedLine >= 0 ? typedLine : startLine;
        if (line0 < 0) {
            return null;
        }
        return new Occurrence(line0 + 1, symbol, (roles & 1L) != 0);
    }

    /** 解析出的 SCIP 符号信息：ownerFqn（全限定类型）+ member（方法名 / 类型为 null）。 */
    record Sym(String ownerFqn, String name, boolean type, boolean ctor, boolean field) {
    }

    /**
     * 解析 SCIP 符号。格式：{@code <scheme> <manager> <package> <version> <descriptors>}，
     * descriptors 例：{@code com/acme/OrderService#placeOrder().}、{@code com/acme/Order#}、{@code com/acme/Order#id.}。
     * 解析不了的（包符号 / local / 反引号转义等）返回 null（忽略）。
     */
    static Sym parseSymbol(String symbol) {
        if (symbol == null || symbol.isEmpty()) {
            return null;
        }
        String s = symbol.trim();
        if (s.startsWith("local ")) {
            return null;
        }
        String[] parts = s.split(" ", 5);
        if (parts.length < 5) {
            return null;
        }
        String desc = parts[4].trim();
        if (desc.isEmpty() || desc.endsWith("/")) {
            return null; // 包
        }
        int hash = desc.lastIndexOf('#');
        if (hash <= 0) {
            return null;
        }
        String typePart = unquote(desc.substring(0, hash));
        String member = unquote(desc.substring(hash + 1));
        String owner = typePart.replace('#', '.').replace('/', '.');
        if (owner.isEmpty()) {
            return null;
        }
        String simple = owner.contains(".") ? owner.substring(owner.lastIndexOf('.') + 1) : owner;
        if (member.isEmpty()) {
            return new Sym(owner, null, true, false, false);
        }
        if (member.contains("(")) {
            // 形参/方法内变量符号形如 `method().param.`：括号后还有非点内容，不是方法本身，忽略
            int close = member.lastIndexOf(')');
            if (close >= 0 && !member.substring(close + 1).replace(".", "").isEmpty()) {
                return null;
            }
            // 方法/构造器：name(disambiguator/params).；真实 scip-java 的构造器写作 `<init>`（反引号转义）
            String name = member.substring(0, member.indexOf('('));
            int dis = name.indexOf('#');
            if (dis >= 0) {
                name = name.substring(0, dis);
            }
            if (name.isEmpty()) {
                return null;
            }
            boolean ctor = "<init>".equals(name) || name.equals(simple);
            return new Sym(owner, ctor ? "<init>" : name, false, ctor, false);
        }
        String name = member;
        while (name.endsWith(".")) {
            name = name.substring(0, name.length() - 1);
        }
        int dis = name.indexOf('#');
        if (dis > 0) {
            name = name.substring(0, dis);
        }
        if (name.isEmpty()) {
            return null;
        }
        boolean ctor = name.equals(simple);
        return new Sym(owner, ctor ? "<init>" : name, false, ctor, true);
    }

    /** 去掉 SCIP 符号里的反引号转义（如 {@code `<init>`}、含特殊字符的标识符）。 */
    private static String unquote(String s) {
        if (s == null || s.indexOf('`') < 0) {
            return s;
        }
        return s.replace("`", "");
    }

    // ------------------------------------------------------------------ 最小 protobuf wire-format 读取器

    /** protobuf wire-format 的最小读取器（varint / length-delimited / 跳过 fixed 字段）。 */
    static final class Proto {
        private final byte[] buf;
        private int pos;
        private final int end;

        Proto(byte[] buf) {
            this(buf, 0, buf.length);
        }

        Proto(byte[] buf, int pos, int end) {
            this.buf = buf;
            this.pos = pos;
            this.end = end;
        }

        boolean eof() {
            return pos >= end;
        }

        long varint() {
            long result = 0;
            int shift = 0;
            while (shift < 64) {
                if (pos >= end) {
                    throw new IllegalArgumentException("protobuf varint 截断");
                }
                int b = buf[pos++] & 0xFF;
                result |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) {
                    return result;
                }
                shift += 7;
            }
            throw new IllegalArgumentException("protobuf varint 过长");
        }

        int length() {
            long len = varint();
            if (len < 0 || len > end - pos) {
                throw new IllegalArgumentException("protobuf 长度字段越界: " + len);
            }
            return (int) len;
        }

        byte[] bytes() {
            int len = length();
            byte[] out = new byte[len];
            System.arraycopy(buf, pos, out, 0, len);
            pos += len;
            return out;
        }

        String str() {
            int len = length();
            String s = new String(buf, pos, len, StandardCharsets.UTF_8);
            pos += len;
            return s;
        }

        void skip(int wire) {
            switch (wire) {
                case 0 -> varint();
                case 1 -> {
                    if (end - pos < 8) {
                        throw new IllegalArgumentException("protobuf fixed64 截断");
                    }
                    pos += 8;
                }
                case 2 -> {
                    int len = length();
                    pos += len;
                }
                case 5 -> {
                    if (end - pos < 4) {
                        throw new IllegalArgumentException("protobuf fixed32 截断");
                    }
                    pos += 4;
                }
                default -> throw new IllegalArgumentException("不支持的 protobuf wire type: " + wire);
            }
        }
    }
}
