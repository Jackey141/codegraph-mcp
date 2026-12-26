package com.codegraph.indexer;

import com.codegraph.graph.Database;
import com.codegraph.graph.GraphStore;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.EdgeTier;
import com.codegraph.model.IndexResult;
import com.codegraph.model.Symbol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1-3 Lombok 支持：@Data/@Builder/@NoArgsConstructor/@AllArgsConstructor 等合成成员进入符号表（origin=lombok），
 * 调用点解析到合成成员；未 import lombok 的同名注解不触发合成。
 */
class LombokSupportTest {

    @TempDir
    Path tmp;

    private Path writeRepo() throws IOException {
        Path repo = tmp.resolve("lombok-mini");
        write(repo, "src/demo/User.java", """
                package demo;

                import lombok.AllArgsConstructor;
                import lombok.Builder;
                import lombok.Data;
                import lombok.NoArgsConstructor;

                @Data
                @Builder
                @NoArgsConstructor
                @AllArgsConstructor
                public class User {
                    private String name;
                    private int age;
                }
                """);
        write(repo, "src/demo/UserService.java", """
                package demo;

                public class UserService {
                    public String hello() {
                        User u = User.builder().name("ada").age(30).build();
                        User v = new User();
                        v.setName("bob");
                        return u.getName() + v.getName() + u.getAge();
                    }
                }
                """);
        // 未 import lombok：自定义同名 @Data 注解不应触发合成
        write(repo, "src/nolombok/Plain.java", """
                package nolombok;

                @interface Data { }
                @Data
                class Plain {
                    private String value;
                }
                """);
        return repo;
    }

    @Test
    void autoModeSynthesizesLombokMembersAndResolvesCalls() throws Exception {
        Path repo = writeRepo();
        Path db = tmp.resolve("lombok-auto.db");
        IndexResult r = new ProjectIndexer().index(repo, db, false);
        assertEquals(0, r.parseFailures());
        assertEquals(0, r.unresolvedRefs());

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            Map<String, Symbol> byKey = new LinkedHashMap<>();
            for (Symbol s : store.allSymbols()) {
                byKey.put(s.key(), s);
            }
            // 合成符号存在且 origin=lombok
            for (String key : List.of("demo.User#getName()", "demo.User#getAge()", "demo.User#setName(String)",
                    "demo.User#setAge(int)", "demo.User#<init>()", "demo.User#<init>(String,int)",
                    "demo.User#builder()", "demo.User.UserBuilder#build()",
                    "demo.User.UserBuilder#name(String)", "demo.User.UserBuilder#age(int)")) {
                Symbol s = byKey.get(key);
                assertNotNull(s, "缺少 Lombok 合成符号: " + key + "；实际: " + byKey.keySet());
                assertEquals(Symbol.ORIGIN_LOMBOK, s.origin(), key);
                assertTrue(s.isLombok(), key);
            }
            assertEquals(1, byKey.get("demo.User#getName()").complexity());
            // 字段仍是源码显式成员
            assertEquals(null, byKey.get("demo.User#name").origin());

            // 调用点 → 合成成员，全部 EXACT
            List<Edge> calls = store.findEdgesFrom(List.of("demo.UserService#hello()"), EnumSet.of(EdgeKind.CALLS));
            Map<String, Edge> byDst = new LinkedHashMap<>();
            for (Edge e : calls) {
                byDst.put(e.dstKey(), e);
                assertEquals(EdgeTier.EXACT, e.tier(), e.toString());
            }
            for (String dst : List.of("demo.User#builder()", "demo.User.UserBuilder#name(String)",
                    "demo.User.UserBuilder#age(int)", "demo.User.UserBuilder#build()",
                    "demo.User#<init>()", "demo.User#setName(String)", "demo.User#getName()",
                    "demo.User#getAge()")) {
                assertTrue(byDst.containsKey(dst), "缺少调用边 → " + dst + "；实际: " + byDst.keySet());
            }

            // 未 import lombok 的自定义 @Data：不得合成 getter / 构造器
            assertFalse(byKey.containsKey("nolombok.Plain#getValue()"), "非 lombok 注解不应触发合成: " + byKey.keySet());
            assertTrue(byKey.containsKey("nolombok.Plain#value"));
        }
    }

    @Test
    void fastModeMarksLombokResolvedEdgesAsExactLombokResolver() throws Exception {
        Path repo = writeRepo();
        Path db = tmp.resolve("lombok-fast.db");
        new ProjectIndexer().index(repo, db, false, ResolverMode.FAST, List.of());
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            List<Edge> calls = store.findEdgesFrom(List.of("demo.UserService#hello()"), EnumSet.of(EdgeKind.CALLS));
            for (String dst : List.of("demo.User#setName(String)", "demo.User#getName()",
                    "demo.User#getAge()", "demo.User#builder()", "demo.User#<init>()")) {
                Edge e = calls.stream().filter(x -> x.dstKey().equals(dst)).findFirst().orElse(null);
                assertNotNull(e, "缺少调用边 → " + dst + "；实际: " + calls);
                assertEquals(EdgeTier.EXACT, e.tier(), e.toString());
                assertEquals(Edge.RESOLVER_LOMBOK, e.resolver(), e.toString());
                assertEquals(1.0, e.confidence(), 1e-9);
            }
        }
    }

    @Test
    void jdtModeKeepsSolverFallbackWhenLombokIsUsed() throws Exception {
        Path repo = writeRepo();
        Path db = tmp.resolve("lombok-jdt.db");
        IndexResult r = new ProjectIndexer().index(repo, db, false, ResolverMode.JDT, List.of(), null);
        assertEquals("jdt", r.resolverMode(), r.preciseInfo().toString());
        assertEquals(0, r.unresolvedRefs(), "JDT + Lombok 不应有未解析引用");
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            List<Edge> calls = store.findEdgesFrom(List.of("demo.UserService#hello()"), EnumSet.of(EdgeKind.CALLS));
            Map<String, Edge> byDst = new LinkedHashMap<>();
            for (Edge e : calls) {
                byDst.put(e.dstKey(), e);
                assertEquals(EdgeTier.EXACT, e.tier(), e.toString());
                assertEquals(1.0, e.confidence(), 1e-9, e.toString());
            }
            // builder 链式调用（JDT 看不到 Lombok 合成方法）仍应通过 Solver 兜底解析到合成成员
            for (String dst : List.of("demo.User#builder()", "demo.User.UserBuilder#name(String)",
                    "demo.User.UserBuilder#age(int)", "demo.User.UserBuilder#build()",
                    "demo.User#<init>()", "demo.User#setName(String)", "demo.User#getName()",
                    "demo.User#getAge()")) {
                assertTrue(byDst.containsKey(dst), "缺少调用边 → " + dst + "；实际: " + byDst.keySet());
            }
        }
    }

    @Test
    void existingMembersDoNotCrashLombokSynthesis() throws Exception {
        Path repo = tmp.resolve("lombok-conflict");
        write(repo, "src/demo/Point.java", """
                package demo;

                import lombok.AllArgsConstructor;
                import lombok.Data;

                @Data
                @AllArgsConstructor
                public class Point {
                    private int x;
                    private int y;

                    public Point(int x) {
                        this.x = x;
                    }

                    public int getX() {
                        return x;
                    }
                }
                """);
        Path db = tmp.resolve("lombok-conflict.db");
        IndexResult r = new ProjectIndexer().index(repo, db, false);
        assertEquals(0, r.parseFailures());
        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (Symbol s : store.allSymbols()) {
                counts.merge(s.key(), 1, Integer::sum);
            }
            // 已有显式成员不重复合成：getX() 与 <init>(int) 各 1 个；缺的 <init>(int,int) 由 Lombok 合成
            assertEquals(1, counts.get("demo.Point#getX()"));
            assertEquals(1, counts.get("demo.Point#<init>(int)"));
            assertEquals(1, counts.get("demo.Point#<init>(int,int)"));
            assertEquals(1, counts.get("demo.Point#getY()"));
        }
    }

    private static void write(Path root, String rel, String content) throws IOException {
        Path f = root.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content, StandardCharsets.UTF_8);
    }
}
