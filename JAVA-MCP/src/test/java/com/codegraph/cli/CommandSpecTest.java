package com.codegraph.cli;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** B1 / M-13：CLI 参数白名单、数值范围与子命令帮助。 */
class CommandSpecTest {

    @Test
    void rejectsUnknownOptionsAndOutOfRangeNumbers() {
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
                () -> CommandSpec.validate("stats", Args.parse(new String[]{"stats", "--bogus"}, 0)));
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
    void acceptsValidOptionsAndChecksSharedRanges() {
        CommandSpec.validate("explore", Args.parse(new String[]{"explore", "a", "--max-tokens", "100", "--limit", "5"}, 0));
        CommandSpec.validate("callers", Args.parse(new String[]{"callers", "a", "--depth", "0", "--include-implementations", "false"}, 0));
        assertEquals(2, CommandSpec.checkedInt("depth", "2", 1, 1, 3));
        assertThrows(IllegalArgumentException.class, () -> CommandSpec.checkedInt("depth", "-1", 1, 1, 3));
        assertThrows(IllegalArgumentException.class, () -> CommandSpec.checkedInt("depth", "abc", 1, 1, 3));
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
