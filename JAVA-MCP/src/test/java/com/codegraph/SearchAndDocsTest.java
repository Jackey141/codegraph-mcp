package com.codegraph;

import com.codegraph.analysis.AnalysisService;
import com.codegraph.graph.ChangeContextService;
import com.codegraph.graph.Database;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.indexer.ProjectIndexer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v0.6.0 B3 回归：Schema v5 FTS 检索（M-1）、Javadoc/Markdown 文档节点（M-2）、
 * memory/ADR（M-3）与外部父类型记录（M-9）。
 */
class SearchAndDocsTest {

    @TempDir
    Path tmp;

    private Path writeDemoRepo() throws Exception {
        Path repo = tmp.resolve("demo");
        Path src = Files.createDirectories(repo.resolve("src/main/java/demo"));
        Files.writeString(src.resolve("Pricing.java"), """
                package demo;

                /** Calculates the final price including tax and rounding rules. 支付订单计价：处理退款与税费计算。 */
                public class Pricing {
                    /** Applies the tax rate for a given amount. */
                    public double applyTax(double amount) {
                        return amount * 1.1;
                    }
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(src.resolve("MyJpaRepo.java"), """
                package demo;

                import org.springframework.data.jpa.repository.JpaRepository;

                public interface MyJpaRepo extends JpaRepository<Pricing, Long> {
                    Pricing applyTax(double amount);
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(repo.resolve("README.md"), """
                # Demo Architecture

                The pricing flow is handled by Pricing.applyTax; see architecture notes for details about rounding.
                """, StandardCharsets.UTF_8);
        return repo;
    }

    private Path index(Path repo) throws Exception {
        Path dbFile = tmp.resolve("graph-" + System.nanoTime() + ".db");
        new ProjectIndexer().index(repo, dbFile, false);
        return dbFile;
    }

    @Test
    @SuppressWarnings("unchecked")
    void ftsModeSearchesIdentifiersAndJavadoc() throws Exception {
        Path repo = writeDemoRepo();
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            GraphQueryService svc = new GraphQueryService(store, dbFile.toString());
            Map<String, Object> r = svc.explore("applyTax", 5, false, "brief", "fts", 0, false);
            List<Map<String, Object>> matches = (List<Map<String, Object>>) r.get("matches");
            assertFalse(matches.isEmpty(), r.toString());
            assertTrue(matches.stream().anyMatch(m -> String.valueOf(m.get("key")).contains("applyTax")), matches.toString());

            Map<String, Object> byDoc = svc.explore("calculates", 5, false, "brief", "fts", 0, false);
            List<Map<String, Object>> docMatches = (List<Map<String, Object>>) byDoc.get("matches");
            assertTrue(docMatches.stream().anyMatch(m -> String.valueOf(m.get("key")).contains("Pricing")),
                    "FTS 应能按 Javadoc 命中类: " + docMatches);
            assertEquals("fts", byDoc.get("mode"));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void ftsAndDocsFallBackToLikeForChineseSubstrings() throws Exception {
        // 回归：FTS5 unicode61 把连续汉字当单个 token，「支付」匹配不到「支付订单」；FTS 无命中时用 LIKE 兜底
        Path repo = writeDemoRepo();
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            GraphQueryService svc = new GraphQueryService(store, dbFile.toString());
            Map<String, Object> fts = svc.explore("支付", 5, false, "brief", "fts", 0, false);
            List<Map<String, Object>> matches = (List<Map<String, Object>>) fts.get("matches");
            assertTrue(matches.stream().anyMatch(m -> String.valueOf(m.get("key")).contains("Pricing")),
                    "中文子串应通过 LIKE 兜底命中 Javadoc: " + matches);
            Map<String, Object> docs = svc.explore("退款", 5, false, "brief", "docs", 0, false);
            List<Map<String, Object>> docList = (List<Map<String, Object>>) docs.get("documents");
            assertTrue(docList.stream().anyMatch(x -> String.valueOf(x.get("snippet")).contains("[退款]")),
                    "中文子串应命中文档并给出 [退款] 片段: " + docList);
            // ASCII 查询仍走 FTS 原路径
            Map<String, Object> ascii = svc.explore("applyTax", 5, false, "brief", "fts", 0, false);
            assertFalse(((List<Map<String, Object>>) ascii.get("matches")).isEmpty(), ascii.toString());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void ftsIndexSegmentsChineseAndCamelCaseAndMigratesOldLayout() throws Exception {
        // v0.8.52：索引端按汉字逐字/驼峰边界切分，FTS 直接命中中文子串与驼峰子词（不再只靠 LIKE 兜底）；
        // 旧布局库（meta.fts_layout 缺失）重新打开时自动重建为新布局。
        Path repo = writeDemoRepo();
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            List<GraphStore.FtsHit> cn = store.searchSymbolFts("支付", 5);
            assertTrue(cn.stream().anyMatch(h -> h.symbolKey().contains("Pricing")
                    && h.snippet() != null && h.snippet().contains("[支付]")), "FTS 应直接命中中文并给出原文片段: " + cn);
            // 直接验证 FTS 表内容已切分（而非 LIKE 兜底）
            try (var st = d.connection().createStatement();
                 var rs = st.executeQuery("SELECT COUNT(*) FROM symbols_fts WHERE symbols_fts MATCH '\"apply Tax\"*'")) {
                assertTrue(rs.next() && rs.getInt(1) >= 1, "symbols_fts 应按驼峰切分出 apply/Tax token");
            }
            List<GraphStore.FtsHit> camel = store.searchSymbolFts("tax", 5);
            assertTrue(camel.stream().anyMatch(h -> h.symbolKey().contains("applyTax")), "驼峰子词 tax 应命中原符号: " + camel);
            // 文档 FTS 表同样切分（中文）
            try (var st = d.connection().createStatement();
                 var rs = st.executeQuery("SELECT COUNT(*) FROM documents_fts WHERE documents_fts MATCH '\"支 付\"'")) {
                assertTrue(rs.next() && rs.getInt(1) >= 1, "documents_fts 应能按汉字逐字匹配");
            }
            // 模拟旧布局：清空布局标记并把未切分原文写回 FTS
            try (var st = d.connection().createStatement()) {
                st.executeUpdate("DELETE FROM meta WHERE key = 'fts_layout'");
                st.executeUpdate("DELETE FROM symbols_fts");
                st.executeUpdate("INSERT INTO symbols_fts(symbol_key, name, qualified_name, signature, javadoc) "
                        + "SELECT symbol_key, name, qualified_name, COALESCE(signature, ''), COALESCE(javadoc, '') FROM symbols");
            }
        }
        try (Database d2 = Database.open(dbFile)) {
            try (var st = d2.connection().createStatement();
                 var rs = st.executeQuery("SELECT COUNT(*) FROM symbols_fts WHERE symbols_fts MATCH '\"支 付\"'")) {
                assertTrue(rs.next() && rs.getInt(1) >= 1, "重新打开旧布局库应自动重建为切分后的 FTS 索引");
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void chineseMultiTermQueriesRequireAllTerms() throws Exception {
        // 回归：中文多词查询（空格分隔）走 FTS 的 AND 语义；LIKE 兜底需逐词 AND，不能拿整串当子串匹配
        Path repo = writeDemoRepo();
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            GraphQueryService svc = new GraphQueryService(store, dbFile.toString());
            Map<String, Object> both = svc.explore("支付 退款", 5, false, "brief", "fts", 0, false);
            List<Map<String, Object>> matches = (List<Map<String, Object>>) both.get("matches");
            assertTrue(matches.stream().anyMatch(m -> String.valueOf(m.get("key")).contains("Pricing")),
                    "两个中文词都在 Javadoc 中应命中: " + matches);
            Map<String, Object> missing = svc.explore("支付 不存在的词", 5, false, "brief", "fts", 0, false);
            List<Map<String, Object>> none = (List<Map<String, Object>>) missing.get("matches");
            assertTrue(none.isEmpty(), "任一词不匹配时不应命中（AND 语义）: " + none);
            Map<String, Object> docs = svc.explore("退款 税费", 5, false, "brief", "docs", 0, false);
            List<Map<String, Object>> docList = (List<Map<String, Object>>) docs.get("documents");
            assertTrue(docList.stream().anyMatch(x -> String.valueOf(x.get("docKey")).contains("Pricing")
                            && String.valueOf(x.get("snippet")).contains("[退款]")),
                    "文档多词中文查询应命中并带 [命中] 片段: " + docList);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void ftsFallsBackToSubstringForCamelCaseTokens() throws Exception {
        // 回归：unicode61 不拆驼峰，「pplyTax」这类子串 FTS 无命中；FTS 空结果时应回退 LIKE 子串匹配
        Path repo = writeDemoRepo();
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            GraphQueryService svc = new GraphQueryService(store, dbFile.toString());
            Map<String, Object> fts = svc.explore("pplyTax", 5, false, "brief", "fts", 0, false);
            List<Map<String, Object>> matches = (List<Map<String, Object>>) fts.get("matches");
            assertTrue(matches.stream().anyMatch(m -> String.valueOf(m.get("key")).contains("applyTax")),
                    "驼峰子串应通过 LIKE 兜底命中: " + matches);
            Map<String, Object> docs = svc.explore("undin", 5, false, "brief", "docs", 0, false);
            List<Map<String, Object>> docList = (List<Map<String, Object>>) docs.get("documents");
            assertTrue(docList.stream().anyMatch(x -> String.valueOf(x.get("snippet")).contains("[undin]")),
                    "文档子串应通过 LIKE 兜底命中并带 [命中] 片段: " + docList);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void likeFallbackSnippetIsCaseInsensitive() throws Exception {
        // 回归（v0.8.6）：SQLite LIKE 对 ASCII 大小写不敏感，片段定位曾区分大小写 → 大小写不一致时丢失 [命中] 标注
        Path repo = writeDemoRepo();
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            GraphQueryService svc = new GraphQueryService(store, dbFile.toString());
            Map<String, Object> docs = svc.explore("ALCULATES", 5, false, "brief", "docs", 0, false);
            List<Map<String, Object>> docList = (List<Map<String, Object>>) docs.get("documents");
            assertTrue(docList.stream().anyMatch(x -> String.valueOf(x.get("docKey")).contains("Pricing")
                            && String.valueOf(x.get("snippet")).contains("[alculates]")),
                    "大小写不一致的 LIKE 兜底片段应保留原文并标出命中: " + docList);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void corruptRepoRootDoesNotBreakQueriesAndChangeContext() throws Exception {
        // 回归（v0.8.7）：repo_root 元数据损坏时 explore 源码读取与 change-context 不应抛 InvalidPathException
        Path repo = writeDemoRepo();
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            store.setMeta("repo_root", "bad<path>");
            GraphQueryService svc = new GraphQueryService(store, dbFile.toString());
            Map<String, Object> r = svc.explore("applyTax", 5, true, "normal", "auto", 0, false);
            List<Map<String, Object>> matches = (List<Map<String, Object>>) r.get("matches");
            assertFalse(matches.isEmpty(), r.toString());

            Map<String, Object> cc = new ChangeContextService(store, svc, dbFile.toString())
                    .changeContext("", "", List.of("src/main/java/demo/Pricing.java"), 0, false, false);
            assertTrue(String.valueOf(cc.get("error")).contains("repo_root"),
                    "损坏的 repo_root 应返回结构化错误: " + cc);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void docsModeReturnsMarkdownAndJavadocWithSymbolLinks() throws Exception {
        Path repo = writeDemoRepo();
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            GraphQueryService svc = new GraphQueryService(store, dbFile.toString());
            Map<String, Object> md = svc.explore("architecture", 5, false, "brief", "docs", 0, false);
            List<Map<String, Object>> docs = (List<Map<String, Object>>) md.get("documents");
            assertFalse(docs.isEmpty(), md.toString());
            Map<String, Object> first = docs.get(0);
            assertEquals("markdown", first.get("kind"));
            assertTrue(String.valueOf(first.get("file")).endsWith("README.md"));
            assertNotNull(first.get("symbolKey"), "Markdown 应关联到内容中出现的仓库类型: " + first);

            Map<String, Object> jd = svc.explore("rounding", 5, false, "brief", "docs", 0, false);
            List<Map<String, Object>> jdocs = (List<Map<String, Object>>) jd.get("documents");
            assertTrue(jdocs.stream().anyMatch(x -> "javadoc".equals(x.get("kind"))), jdocs.toString());

            Map<String, Integer> counts = store.documentCounts();
            assertTrue(((Number) counts.getOrDefault("javadoc", 0)).intValue() >= 2, counts.toString());
            assertTrue(((Number) counts.getOrDefault("markdown", 0)).intValue() >= 1, counts.toString());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void externalParentsAreRecordedAndOverviewSummarizes() throws Exception {
        Path repo = writeDemoRepo();
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            GraphQueryService svc = new GraphQueryService(store, dbFile.toString());
            @SuppressWarnings("unchecked")
            Map<String, Object> ext = (Map<String, Object>) svc.stats().get("externalParents");
            assertTrue(((Number) ext.get("count")).intValue() >= 1, ext.toString());
            assertTrue(String.valueOf(ext.get("byParent")).contains("JpaRepository"), ext.toString());
            // v0.8.52：classpath 缺 Spring jar 时外部父类型用同文件 import 补全 FQN
            assertTrue(String.valueOf(ext.get("byParent")).contains("org.springframework.data.jpa.repository.JpaRepository"),
                    "外部父类型应补全为 import 的全限定名: " + ext);

            Map<String, Object> ov = new AnalysisService(store, dbFile.toString()).overview(10);
            assertTrue(ov.containsKey("documents"), "overview 应含 documents");
            assertTrue(ov.containsKey("externalParents"), "overview 应含 externalParents");
        }
    }

    @Test
    void memoryAdrCliCreatesIndexesAndSearches() throws Exception {
        Path repo = writeDemoRepo();
        Path dbFile = index(repo);
        String out = runMain("memory", "add", "Use tax rounding rule", "--content",
                "We decided to round tax to two decimals in pricing flows.", "--symbols", "demo.Pricing", "--repo", repo.toString(), "--db", dbFile.toString());
        assertTrue(out.contains("\"action\": \"created\""), out);
        Path adr = repo.resolve(".codegraph/adr/0001-use-tax-rounding-rule.md");
        assertTrue(Files.isRegularFile(adr), "ADR 文件应写入仓库内 .codegraph/adr: " + adr);

        String list = runMain("memory", "list", "--repo", repo.toString(), "--db", dbFile.toString());
        assertTrue(list.contains("Use tax rounding rule"), list);
        String show = runMain("memory", "show", "0001", "--repo", repo.toString(), "--db", dbFile.toString());
        assertTrue(show.contains("round tax"), show);
        String search = runMain("memory", "search", "rounding", "--repo", repo.toString(), "--db", dbFile.toString());
        assertTrue(search.contains("adr:") || search.contains("0001"), search);
        try (Database d = Database.open(dbFile)) {
            assertTrue(new GraphStore(d).documentCounts().getOrDefault("adr", 0) >= 1);
        }
    }

    @Test
    void memoryAdrIdsDoNotCollideAfterDeletion() throws Exception {
        // 回归（v0.8.8）：ADR 编号曾按现有 .md 数量+1 生成，删除中间文件后新 ADR 会与已有编号冲突
        Path repo = writeDemoRepo();
        Path dbFile = index(repo);
        runMain("memory", "add", "First decision", "--content", "first body", "--repo", repo.toString(), "--db", dbFile.toString());
        runMain("memory", "add", "Second decision", "--content", "second body", "--repo", repo.toString(), "--db", dbFile.toString());
        runMain("memory", "add", "Third decision", "--content", "third body", "--repo", repo.toString(), "--db", dbFile.toString());
        Path adrDir = repo.resolve(".codegraph/adr");
        Files.delete(adrDir.resolve("0001-first-decision.md"));
        String out = runMain("memory", "add", "Fourth decision", "--content", "fourth body", "--repo", repo.toString(), "--db", dbFile.toString());
        assertTrue(out.contains("\"id\": \"0004\""), "删除 0001 后新 ADR 应继续编号 0004: " + out);
        try (var s = Files.list(adrDir)) {
            long ids = s.filter(p -> p.getFileName().toString().startsWith("0004-")).count();
            assertEquals(1, ids, "不应出现重复编号 0004");
        }
        String show = runMain("memory", "show", "0004", "--repo", repo.toString(), "--db", dbFile.toString());
        assertTrue(show.contains("fourth body"), show);
    }

    @Test
    @SuppressWarnings("unchecked")
    void scratchDirectoryIsExcludedFromIndexAndDocuments() throws Exception {
        // 回归（v0.8.12）：临时产物 与 Workspace.SKIP_DIRS 口径不一致，曾被单仓索引/文档重建纳入
        Path repo = writeDemoRepo();
        Path scratch = Files.createDirectories(repo.resolve("临时产物/scratch/demo"));
        Files.writeString(scratch.resolve("Ghost.java"), "package demo;\npublic class Ghost { }\n", StandardCharsets.UTF_8);
        Files.writeString(scratch.resolve("OLD-NOTES.md"), "# Old\nLEGACYSENTINEL 旧笔记\n", StandardCharsets.UTF_8);
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            assertEquals(2, store.stats().files(), "临时产物 下的 .java 不应被索引（仅 demo 的 Pricing/MyJpaRepo 两个文件）");
            GraphQueryService svc = new GraphQueryService(store, dbFile.toString());
            Map<String, Object> docs = svc.explore("LEGACYSENTINEL", 5, false, "brief", "docs", 0, false);
            List<Map<String, Object>> docList = (List<Map<String, Object>>) docs.get("documents");
            assertTrue(docList.isEmpty(), "临时产物 下的 markdown 不应进入文档索引: " + docList);
        }
    }

    @Test
    void memoryAddNormalizesTitleAndSymbols() throws Exception {
        // 回归（v0.8.15）：标题含换行只给 frontmatter 替换了 \n（# 标题仍跨行）；--symbols 未去空白且保留空项
        Path repo = tmp.resolve("adr-norm-repo");
        Path adr = Files.createDirectories(repo.resolve(".codegraph/adr"));
        String out = runMain("memory", "add", "第一行\n第二行", "--content", "正文", "--symbols", " a , , b ",
                "--repo", repo.toString(), "--db", repo.resolve("none.db").toString());
        assertTrue(out.contains("\"title\": \"第一行 第二行\""), out);
        assertFalse(out.contains("\" a \""), out);
        String text = Files.readString(adr.resolve("0001-adr.md"));
        assertTrue(text.contains("title: 第一行 第二行"), text);
        assertTrue(text.contains("# 第一行 第二行"), text);
        assertTrue(text.contains("symbols: a, b"), text);
    }

    @Test
    void memoryReadsGbkEncodedAdrFiles() throws Exception {
        // 回归（v0.8.14）：memory add/show/search/list 曾只用 UTF-8 读取，GBK 编码的 ADR 会抛 MalformedInputException
        Path repo = tmp.resolve("adr-gbk-repo");
        Path adr = Files.createDirectories(repo.resolve(".codegraph/adr"));
        java.nio.charset.Charset gbk = java.nio.charset.Charset.forName("GBK");
        Files.write(adr.resolve("0001-gbk.md"), "# 中文标题ADR\n采用 图结构 方案\n".getBytes(gbk));
        String listOut = runMain("memory", "list", "--repo", repo.toString());
        assertTrue(listOut.contains("中文标题ADR"), listOut);
        String showOut = runMain("memory", "show", "0001", "--repo", repo.toString());
        assertTrue(showOut.contains("采用 图结构 方案"), showOut);
        String searchOut = runMain("memory", "search", "图结构", "--repo", repo.toString());
        assertTrue(searchOut.contains("0001-gbk.md"), searchOut);
        Path src = tmp.resolve("gbk-note.md");
        Files.write(src, "# 备注\nGBK 正文\n".getBytes(gbk));
        String addOut = runMain("memory", "add", "GBK 笔记", "--file", src.toString(),
                "--repo", repo.toString(), "--db", repo.resolve("none.db").toString());
        assertTrue(addOut.contains("0002"), addOut);
    }

    @Test
    void memoryListAndShowSkipDirectoriesNamedMd() throws Exception {
        // 回归（v0.8.13）：v0.8.11 只修了 search；list/show/findAdr/add 扫描仍把名为 *.md 的目录当文档（show 时 readString 抛 IOException）
        Path repo = tmp.resolve("adr-dirs-repo");
        Path adr = Files.createDirectories(repo.resolve(".codegraph/adr"));
        Files.createDirectories(adr.resolve("0001-notes.md"));
        Files.writeString(adr.resolve("0002-real.md"), "# Real ADR\nbody\n", StandardCharsets.UTF_8);
        String listOut = runMain("memory", "list", "--repo", repo.toString());
        assertTrue(listOut.contains("0002"), listOut);
        assertFalse(listOut.contains("0001-notes"), "目录不应出现在 memory list: " + listOut);
        IllegalArgumentException missing = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> runMain("memory", "show", "0001", "--repo", repo.toString()));
        assertTrue(missing.getMessage().contains("未找到 ADR"), missing.getMessage());
        String show = runMain("memory", "show", "0002", "--repo", repo.toString());
        assertTrue(show.contains("Real ADR"), show);
    }

    @Test
    void memoryRejectsMissingRepoAndConflictingContentFile() throws Exception {
        // v0.8.39：--repo 不存在时显式报错（此前 search 抛裸 NoSuchFileException、add 静默创建目录树写入 ADR）
        Path missing = tmp.resolve("no-such-repo");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> Main.run(new String[]{"memory", "list", "--repo", missing.toString()}));
        assertTrue(e.getMessage().contains("仓库目录不存在"), e.getMessage());
        e = assertThrows(IllegalArgumentException.class,
                () -> Main.run(new String[]{"memory", "add", "t", "--content", "c", "--repo", missing.toString()}));
        assertTrue(e.getMessage().contains("仓库目录不存在"), e.getMessage());

        Path repo = writeDemoRepo();
        // v0.8.39：--content 与 --file 同时给出时报错（此前非空白 --content 静默忽略 --file）
        e = assertThrows(IllegalArgumentException.class, () -> Main.run(new String[]{"memory", "add", "title",
                "--content", "body", "--file", repo.resolve("README.md").toString(), "--repo", repo.toString()}));
        assertTrue(e.getMessage().contains("二选一"), e.getMessage());
        assertFalse(Files.exists(repo.resolve(".codegraph").resolve("adr")), "报错时不应创建 .codegraph/adr");
    }

    @Test
    void memorySearchWithoutDbSkipsDirectoriesNamedMd() throws Exception {
        // 回归（v0.8.11）：无 db 时 memory search 遍历仓库根；遇到名为 *.md 的目录曾因 readString 抛异常失败
        Path repo = tmp.resolve("adr-fallback-repo");
        Files.createDirectories(repo.resolve("notes.md"));
        Files.writeString(repo.resolve("README.md"), "hello codegraph memory fallback", StandardCharsets.UTF_8);
        String out = runMain("memory", "search", "memory", "--repo", repo.toString(),
                "--db", repo.resolve("none.db").toString());
        assertTrue(out.contains("README.md"), out);
    }

    @Test
    void memoryCommandsDefaultDbToRepoDirectory() throws Exception {
        // 回归（v0.8.16）：memory 未显式 --db 时曾固定用当前目录 .codegraph/graph.db，--repo 指向的仓库库被忽略
        Path repo = writeDemoRepo();
        new ProjectIndexer().index(repo, repo.resolve(".codegraph/graph.db"), false);
        String addOut = runMain("memory", "add", "默认库决策", "--content", "ZZMEMDBSENTINEL 决策正文",
                "--repo", repo.toString());
        assertTrue(addOut.contains("\"indexed\": true"), addOut);
        String searchOut = runMain("memory", "search", "ZZMEMDBSENTINEL", "--repo", repo.toString());
        assertTrue(searchOut.contains("adr:.codegraph/adr/0001-adr.md"), searchOut);
    }

    @Test
    @SuppressWarnings("unchecked")
    void documentsIndexReadsGbkMarkdown() throws Exception {
        // 回归（v0.8.16）：rebuildDocuments 只用 UTF-8 读取 Markdown/ADR，GBK 文件抛异常被静默跳过
        Path repo = tmp.resolve("gbk-docs-repo");
        Path src = Files.createDirectories(repo.resolve("src/main/java/demo"));
        Files.writeString(src.resolve("Pricing.java"),
                "package demo;\npublic class Pricing { public double tax(double a) { return a; } }\n",
                StandardCharsets.UTF_8);
        Path docs = Files.createDirectories(repo.resolve("docs"));
        java.nio.charset.Charset gbk = java.nio.charset.Charset.forName("GBK");
        Files.write(docs.resolve("guide.md"), "# 退款说明\nZZGBKDOCSENTINEL 退款流程说明\n".getBytes(gbk));
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphQueryService svc = new GraphQueryService(new GraphStore(d), dbFile.toString());
            Map<String, Object> res = svc.explore("ZZGBKDOCSENTINEL", 5, false, "brief", "docs", 0, false);
            List<Map<String, Object>> docList = (List<Map<String, Object>>) res.get("documents");
            assertTrue(docList.stream().anyMatch(m -> "docs/guide.md".equals(m.get("file"))), res.toString());
        }
    }

    /** v0.8.53：FTS 命中来自符号名切分（Javadoc 不含查询词）时仍给出可读片段；clearAll 保留 fts_layout。 */
    @Test
    void ftsSnippetFallsBackToNameAndClearAllKeepsFtsLayout() throws Exception {
        Path repo = tmp.resolve("fts-snippet-repo");
        Path src = Files.createDirectories(repo.resolve("src/main/java/demo"));
        Files.writeString(src.resolve("Pay.java"),
                "package demo;\n/** 计算税额 */\npublic class Pay { public int applyTaxRate(int a) { return a / 10; } }\n",
                StandardCharsets.UTF_8);
        Path dbFile = index(repo);
        try (Database d = Database.open(dbFile)) {
            GraphStore store = new GraphStore(d);
            List<GraphStore.FtsHit> hits = store.searchSymbolFts("tax", 5);
            GraphStore.FtsHit hit = hits.stream()
                    .filter(h -> h.symbolKey().equals("demo.Pay#applyTaxRate(int)"))
                    .findFirst().orElseThrow(() -> new AssertionError("tax 应经驼峰切分命中 applyTaxRate: " + hits));
            assertNotNull(hit.snippet(), "命中来自符号名而非 Javadoc 时仍应有可读片段: " + hit);
            assertTrue(hit.snippet().toLowerCase(java.util.Locale.ROOT).contains("[tax]"), hit.snippet());
            assertEquals(com.codegraph.graph.FtsText.LAYOUT,
                    store.getMeta(com.codegraph.graph.FtsText.META_LAYOUT).orElse(null));
            store.clearAll();
            assertEquals(com.codegraph.graph.FtsText.LAYOUT,
                    store.getMeta(com.codegraph.graph.FtsText.META_LAYOUT).orElse(null),
                    "clearAll 应保留 fts_layout，避免下次打开库重复重建 FTS");
        }
        try (Database d = Database.open(dbFile)) {
            assertTrue(new GraphStore(d).searchSymbolFts("tax", 5).isEmpty(), "清库后 FTS 应为空");
            assertEquals(com.codegraph.graph.FtsText.LAYOUT,
                    new GraphStore(d).getMeta(com.codegraph.graph.FtsText.META_LAYOUT).orElse(null));
        }
    }

    private static String runMain(String... args) throws Exception {
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(buf, true, StandardCharsets.UTF_8));
            int rc = Main.run(args);
            assertEquals(0, rc, "command rc: " + String.join(" ", args));
        } finally {
            System.setOut(old);
        }
        return buf.toString(StandardCharsets.UTF_8);
    }
}
