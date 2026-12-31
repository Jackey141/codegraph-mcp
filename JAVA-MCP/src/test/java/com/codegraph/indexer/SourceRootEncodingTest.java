package com.codegraph.indexer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** v0.8.35：源码根反推（package 声明读取）的编码兼容——GBK/BOM 源码不应因读取异常丢失 package。 */
class SourceRootEncodingTest {

    @TempDir
    Path tmp;

    @Test
    void gbkAndBomSourcesStillYieldPackageAndSourceRoot() throws Exception {
        // 回归（v0.8.35）：SolverContext.readPackage 固定用 UTF-8 BufferedReader 读取，
        // GBK 源码里注释/字符串含中文即抛 MalformedInputException 被吞成空串 → 源码根退化为包目录
        Path repo = tmp.resolve("repo");
        Path mainJava = repo.resolve("src/main/java");
        Path gbk = mainJava.resolve("demo/Gbk.java");
        Files.createDirectories(gbk.getParent());
        String src = "/* 版权说明：中文注释在 package 之前 */\npackage demo;\n"
                + "public class Gbk { String s = \"中文字符串\"; }\n";
        Files.write(gbk, src.getBytes(Charset.forName("GBK")));

        assertEquals("demo", SolverContext.readPackage(gbk), "GBK 源码应读出 package 声明");
        List<Path> roots = SolverContext.detectSourceRoots(List.of(gbk));
        assertTrue(roots.stream().anyMatch(p -> p.toAbsolutePath().normalize()
                        .equals(mainJava.toAbsolutePath().normalize())),
                "源码根应识别为 src/main/java，实际: " + roots);

        Path bom = mainJava.resolve("demo/Bom.java");
        byte[] utf8 = "package demo;\npublic class Bom {}\n".getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[utf8.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(utf8, 0, withBom, 3, utf8.length);
        Files.write(bom, withBom);
        assertEquals("demo", SolverContext.readPackage(bom), "带 UTF-8 BOM 的源码应读出 package 声明");
    }
}
