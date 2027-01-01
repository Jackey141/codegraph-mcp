package com.codegraph.cli;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** B1 / M-13：CLI 参数白名单、数值范围与子命令帮助。 */
class CommandSpecTest {

    @Test
    void rejectsUnknownOptionsAndOutOfRangeNumbers() {
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
                () -> CommandSpec.validate("stats", Args.parse(new String[]{"stats", "--bogus"}, 1)));
        assertTrue(unknown.getMessage().contains("未知选项 --bogus"), unknown.getMessage());

        for (String[] argv : new String[][]{
                {"explore", "a", "--max-tokens", "0"},
                {"explore", "a", "--max-tokens", "-5"},
                {"explore", "a", "--max-tokens", "100000001"},
                {"callers", "a", "--depth", "-1"},
                {"impact", "a", "--limit", "999999"},
                {"callers", "a", "--include-implementations", "maybe"},
                {"report", "--min-exact-ratio", "2.0"},
        }) {
            assertThrows(IllegalArgumentException.class,
                    () -> CommandSpec.validate(argv[0], Args.parse(argv, 1)), String.join(" ", argv));
        }
    }

    @Test
    void booleanFlagsAndOptionalValueDoNotSwallowPositionalArgs() {
        // 回归（v0.8.7）：--html/--ci/--launcher/--http 漏在布尔旗标表外，后接位置参数时被当成选项值；
        // --include-implementations 是可选值选项，后接符号名时不应吞掉符号
        Args report = Args.parse(new String[]{"report", "--html", "out.md"}, 1);
        assertTrue(report.flag("html"), report.toString());
        assertEquals("out.md", report.positional(0, null));

        Args install = Args.parse(new String[]{"install", "--ci", "--launcher", "--repo", "demo"}, 1);
        assertTrue(install.flag("ci"), install.toString());
        assertTrue(install.flag("launcher"), install.toString());
        assertEquals("demo", install.option("repo").orElse(""));

        Args mcp = Args.parse(new String[]{"mcp", "--http", "--port", "8765"}, 1);
        assertTrue(mcp.flag("http"), mcp.toString());
        assertEquals("8765", mcp.option("port").orElse(""));

        Args callers = Args.parse(new String[]{"callers", "--include-implementations", "com.acme.Foo#bar"}, 1);
        assertEquals("com.acme.Foo#bar", callers.positional(0, null));
        assertTrue(callers.flag("include-implementations"), callers.toString());
        CommandSpec.validate("callers", callers);

        Args explicitFalse = Args.parse(new String[]{"callers", "sym", "--include-implementations", "false"}, 1);
        assertEquals("false", explicitFalse.option("include-implementations").orElse(""));
        assertFalse(explicitFalse.flag("include-implementations"), explicitFalse.toString());
        CommandSpec.validate("callers", explicitFalse);
    }

    @Test
    void booleanFlagsAcceptExplicitEqualsValues() {
        // 回归（v0.8.12）：--flag=true/false 曾被当成普通选项，被 CommandSpec 报「未知选项」
        Args on = Args.parse(new String[]{"explore", "q", "--compact=true", "--no-source=1"}, 1);
        assertTrue(on.flag("compact"), on.toString());
        assertTrue(on.flag("no-source"), on.toString());
        assertTrue(on.optionNames().isEmpty(), on.optionNames().toString());
        CommandSpec.validate("explore", on);

        Args off = Args.parse(new String[]{"report", "--html=false", "--check=off"}, 1);
        assertFalse(off.flag("html"), off.toString());
        assertFalse(off.flag("check"), off.toString());
        CommandSpec.validate("report", off);

        IllegalArgumentException bad = assertThrows(IllegalArgumentException.class,
                () -> Args.parse(new String[]{"explore", "q", "--compact=maybe"}, 1));
        assertTrue(bad.getMessage().contains("布尔"), bad.getMessage());
    }

    @Test
    void includeImplementationsAcceptsAllBooleanLiterals() {
        // 回归（v0.8.16）：Args/Main.boolOption/ToolArgs 都接受 1/0/yes/no/on/off，但 CommandSpec 只认 true/false
        for (String v : new String[]{"yes", "YES", "1", "on", "no", "0", "off", "true", "false"}) {
            Args a = Args.parse(new String[]{"callers", "sym", "--include-implementations", v}, 1);
            CommandSpec.validate("callers", a);
            assertEquals("sym", a.positional(0, null), v);
        }
        Args eq = Args.parse(new String[]{"impact", "sym", "--include-implementations=on"}, 1);
        CommandSpec.validate("impact", eq);
        assertThrows(IllegalArgumentException.class, () ->
                CommandSpec.validate("callers", Args.parse(new String[]{"callers", "sym", "--include-implementations", "maybe"}, 1)));
    }

    @Test
    void acceptsValidOptionsAndChecksSharedRanges() {
        CommandSpec.validate("explore", Args.parse(new String[]{"explore", "a", "--max-tokens", "100", "--limit", "5"}, 1));
        CommandSpec.validate("callers", Args.parse(new String[]{"callers", "a", "--depth", "0", "--include-implementations", "false"}, 1));
        assertEquals(2, CommandSpec.checkedInt("depth", "2", 1, 1, 3));
        assertThrows(IllegalArgumentException.class, () -> CommandSpec.checkedInt("depth", "-1", 1, 1, 3));
        assertThrows(IllegalArgumentException.class, () -> CommandSpec.checkedInt("depth", "abc", 1, 1, 3));
    }

    @Test
    void missingOptionValueIsRejectedInsteadOfSilentlyIgnored() {
        // 回归（v0.8.19）：选项缺值曾被 Args 当成旗标，CommandSpec 又放行所有选项名 → --limit/--depth 静默回退默认值
        for (String[] argv : new String[][]{
                {"explore", "q", "--limit"},
                {"workspace", "status", "--depth"},
                {"serve", "--port"},
                {"explore", "q", "--db"},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CommandSpec.validate(argv[0], Args.parse(argv, 1)), String.join(" ", argv));
            assertTrue(e.getMessage().contains("缺少值"), e.getMessage());
        }
        // 仅 --coverage / --include-implementations 保留裸旗标形式
        CommandSpec.validate("affected-tests", Args.parse(new String[]{"affected-tests", "sym", "--coverage"}, 1));
        CommandSpec.validate("test-impact", Args.parse(new String[]{"test-impact", "select", "sym", "--coverage"}, 1));
        CommandSpec.validate("callers", Args.parse(new String[]{"callers", "--include-implementations", "sym"}, 1));
        IllegalArgumentException notAllowed = assertThrows(IllegalArgumentException.class,
                () -> CommandSpec.validate("explore", Args.parse(new String[]{"explore", "q", "--coverage"}, 1)));
        assertTrue(notAllowed.getMessage().contains("未知选项 --coverage"), notAllowed.getMessage());
    }

    /** v0.8.42：多余的位置参数不再被静默忽略。 */
    @Test
    void extraPositionalArgumentsAreRejected() {
        for (String[] argv : new String[][]{
                {"explore", "q1", "q2"},
                {"index", "repoA", "repoB"},
                {"callers", "symA", "symB"},
                {"impact", "symA", "extra"},
                {"affected-tests", "symA", "extra"},
                {"stats", "extra"},
                {"doctor", "somewhere"},
                {"change", "src/A.java"},
                {"install", "/tmp/some-repo"},
                {"coverage", "import", "a.xml", "b.xml"},
                {"coverage", "show", "extra"},
                {"test-impact", "publish", "a.xml", "b.xml"},
                {"test-impact", "select", "sym", "extra"},
                {"memory", "add", "My", "Title", "--content", "x"},
                {"memory", "list", "extra"},
                {"workspace", "add", "liba", "/ws", "extra"},
                {"workspace", "remove", "liba", "/ws", "extra"},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CommandSpec.validate(argv[0], Args.parse(argv, 1)), String.join(" ", argv));
            assertTrue(e.getMessage().contains("多余的位置参数"), e.getMessage());
        }
        // install 忘加 --repo 时明确提示 --repo
        IllegalArgumentException inst = assertThrows(IllegalArgumentException.class,
                () -> CommandSpec.validate("install", Args.parse(new String[]{"install", "/tmp/r"}, 1)));
        assertTrue(inst.getMessage().contains("--repo"), inst.getMessage());

        // 合法组合不受影响（含带空格引号参数与边界位置参数）
        for (String[] argv : new String[][]{
                {"explore", "a b"},
                {"index", "repoA"},
                {"install", "--repo", "/tmp/r"},
                {"coverage", "import", "a.xml"},
                {"coverage"},
                {"memory"},
                {"memory", "add", "My Title", "--content", "x"},
                {"workspace", "add", "liba", "/ws"},
                {"workspace", "exclude", "appb/**", "/ws"},
        }) {
            CommandSpec.validate(argv[0], Args.parse(argv, 1));
        }
    }

    /** v0.8.42：跨子命令误传的选项/旗标不再被接受后静默丢弃。 */
    @Test
    void subcommandInapplicableOptionsAreRejected() {
        for (String[] argv : new String[][]{
                {"memory", "list", "--content", "x"},
                {"memory", "list", "--file", "a.md"},
                {"memory", "search", "q", "--symbols", "a"},
                {"memory", "show", "0001", "--symbols", "a"},
                {"workspace", "remove", "liba", "--force"},
                {"workspace", "list", "--deep"},
                {"workspace", "status", "--force"},
                {"workspace", "exclude", "a/**", "--depth", "3"},
                {"workspace", "add", "liba", "--deep"},
                {"coverage", "show", "--test", "T"},
                {"coverage", "clear", "--reset"},
                {"test-impact", "select", "sym", "--test", "T"},
                {"test-impact", "select", "sym", "--reset"},
                {"test-impact", "publish", "a.xml", "--depth", "3"},
                {"test-impact", "publish", "a.xml", "--coverage", "a.xml"},
                {"test-impact", "publish", "a.xml", "--shadow"},
                {"test-impact", "publish", "a.xml", "--no-implementations"},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CommandSpec.validate(argv[0], Args.parse(argv, 1)), String.join(" ", argv));
            assertTrue(e.getMessage().contains("不支持参数 --"), e.getMessage());
        }

        // 各子命令自身的合法参数组合保持可用
        for (String[] argv : new String[][]{
                {"memory", "add", "t", "--content", "c", "--symbols", "a,b", "--db", "g.db"},
                {"memory", "search", "q", "--repo", "/r"},
                {"workspace", "init", "/ws", "--force", "--deep", "--depth", "3"},
                {"workspace", "status", "/ws", "--depth", "3"},
                {"workspace", "add", "liba", "/ws", "--force"},
                {"coverage", "import", "a.xml", "--test", "T", "--reset"},
                {"test-impact", "select", "sym", "--depth", "3", "--coverage", "--shadow", "--compact"},
                {"test-impact", "publish", "a.xml", "--test", "T", "--reset"},
        }) {
            CommandSpec.validate(argv[0], Args.parse(argv, 1));
        }

    }

    @Test
    void testImpactSelectAcceptsAdvertisedOptions() {
        // 回归（v0.8.19）：test-impact 白名单漏了自身支持的 --depth/--limit/--max-tokens/--include-implementations/--no-implementations
        Args a = Args.parse(new String[]{"test-impact", "select", "sym", "--depth", "2", "--limit", "10",
                "--max-tokens", "2000", "--include-implementations", "false", "--no-implementations",
                "--coverage", "--shadow", "--compact"}, 1);
        CommandSpec.validate("test-impact", a);
        assertEquals("sym", a.positional(1, null));
        assertTrue(a.flag("coverage") && a.flag("no-implementations") && a.flag("shadow"), a.toString());
        assertEquals("false", a.option("include-implementations").orElse(""));
    }

    @Test
    void blankDbAndOutOptionsAreRejected() {
        // 回归（v0.8.20）：--db= / --out= 空值此前落到当前目录，分别报「图谱库不存在: <目录>」或写目录失败
        for (String[] argv : new String[][]{
                {"explore", "q", "--db="},
                {"stats", "--db", ""},
                {"report", "--out="},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CommandSpec.validate(argv[0], Args.parse(argv, 1)), String.join(" ", argv));
            assertTrue(e.getMessage().contains("不能为空"), e.getMessage());
        }
    }

    @Test
    void blankEnumPathAndFileOptionsAreRejected() {
        // 回归（v0.8.21）：--mode=/--detail=/--repo=/--web=/--files=/--resolver=/--scip=/--file=/--path= 空值此前静默回退默认或落到当前目录
        for (String[] argv : new String[][]{
                {"explore", "q", "--mode="},
                {"explore", "q", "--detail="},
                {"doctor", "--repo="},
                {"serve", "--web="},
                {"change", "--files="},
                {"index", "repo", "--resolver="},
                {"index", "repo", "--scip="},
                {"memory", "add", "t", "--file="},
                {"mcp", "--http", "--path="},
                {"install", "--client="},
                {"bench", "--tasks="},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CommandSpec.validate(argv[0], Args.parse(argv, 1)), String.join(" ", argv));
            assertTrue(e.getMessage().contains("不能为空"), e.getMessage());
        }
    }

    @Test
    void blankCoverageTestAndReportOptionsAreRejected() {
        // 回归（v0.8.22）：--coverage=/--test=/--min-exact-ratio=/--java=/--jar= 空值此前静默回退默认（聚合覆盖/0.8/自动探测）
        for (String[] argv : new String[][]{
                {"affected-tests", "sym", "--coverage="},
                {"coverage", "import", "x.xml", "--test="},
                {"test-impact", "publish", "x.xml", "--test="},
                {"report", "--min-exact-ratio="},
                {"install", "--java="},
                {"install", "--jar="},
                {"explore", "x", "--limit="},
                {"explore", "x", "--max-tokens="},
                {"report", "--max-cycles="},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CommandSpec.validate(argv[0], Args.parse(argv, 1)), String.join(" ", argv));
            assertTrue(e.getMessage().contains("不能为空"), e.getMessage());
        }
    }

    @Test
    void blankCorsOptionIsRejected() {
        // 回归（v0.8.28）：serve --cors= 显式空值此前被 HttpServerRunner 当成 "*"（允许任意来源）
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> CommandSpec.validate("serve", Args.parse(new String[]{"serve", "--cors="}, 1)));
        assertTrue(e.getMessage().contains("--cors") && e.getMessage().contains("不能为空"), e.getMessage());
    }

    @Test
    void blankMcpHttpTokenIsRejected() {
        // 回归（v0.8.30）：mcp --http --token= 显式空值此前静默回退 CODEGRAPH_MCP_TOKEN（若环境有值则仍要求鉴权）
        for (String[] argv : new String[][]{
                {"mcp", "--http", "--token="},
                {"mcp", "--http", "--token", "   "},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CommandSpec.validate("mcp", Args.parse(argv, 1)), String.join(" ", argv));
            assertTrue(e.getMessage().contains("--token") && e.getMessage().contains("不能为空"), e.getMessage());
        }
    }

    @Test
    void blankChangeRefsAreRejectedAndWatchZeroPollsAllowed() {
        // 回归（v0.8.31）：change --base=/--head= 此前静默回退 HEAD / working-tree；watch --max-polls 0 表示不限次数却被拒
        for (String[] argv : new String[][]{
                {"change", "--base="},
                {"change", "--base", "  "},
                {"change", "--head="},
                {"change", "--base=HEAD", "--head="},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CommandSpec.validate("change", Args.parse(argv, 1)), String.join(" ", argv));
            assertTrue(e.getMessage().contains("不能为空"), e.getMessage());
        }
        CommandSpec.validate("watch", Args.parse(new String[]{"watch", "--max-polls", "0"}, 1));
        CommandSpec.validate("watch", Args.parse(new String[]{"watch", "--max-polls", "100000"}, 1));
        for (String bad : new String[]{"-1", "100001"}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CommandSpec.validate("watch", Args.parse(new String[]{"watch", "--max-polls", bad}, 1)));
            assertTrue(e.getMessage().contains("max-polls"), e.getMessage());
        }
    }

    @Test
    void blankCyclesKindIsRejected() {
        // 回归（v0.8.36）：cycles --kind= 此前通过白名单落到 AnalysisService 报「--kind 仅支持...，实际为: 」空值文案
        for (String[] argv : new String[][]{
                {"cycles", "--kind="},
                {"cycles", "--kind", "  "},
                {"cycles", "--kind=all", "--kind="},
        }) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> CommandSpec.validate("cycles", Args.parse(argv, 1)), String.join(" ", argv));
            assertTrue(e.getMessage().contains("--kind") && e.getMessage().contains("不能为空"), e.getMessage());
        }
        // 合法值与非空非法值仍由 AnalysisService 校验（CommandSpec 不拦截枚举值）
        CommandSpec.validate("cycles", Args.parse(new String[]{"cycles", "--kind", "types"}, 1));
        CommandSpec.validate("cycles", Args.parse(new String[]{"cycles", "--kind=bogus"}, 1));
    }

    @Test
    void commandHelpPrintsUsageForKnownCommand() throws Exception {
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(buf, true, StandardCharsets.UTF_8));
            assertTrue(CommandSpec.printCommandHelp("explore"));
            assertTrue(CommandSpec.printCommandHelp("install"));
            assertTrue(!CommandSpec.printCommandHelp("not-a-command"));
        } finally {
            System.setOut(old);
        }
        String text = buf.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("explore <query>"), text);
        assertTrue(text.contains("--launcher"), text);
        assertTrue(text.contains("数值范围"), text);
    }
}
