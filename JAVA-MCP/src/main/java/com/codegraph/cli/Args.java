package com.codegraph.cli;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** 极简命令行参数解析：位置参数 + --key value / --key=value / 布尔 --flag。 */
public final class Args {

    private static final Set<String> BOOLEAN_FLAGS = Set.of("full", "no-source", "compact", "help", "h", "version",
            "markdown", "write-rules", "dry-run", "uninstall", "force", "sync",
            "check", "json", "include-public", "no-implementations", "shadow", "reset", "deep");

    private final List<String> positional = new ArrayList<>();
    private final Map<String, String> options = new LinkedHashMap<>();
    private final Set<String> flags = new LinkedHashSet<>();

    public static Args parse(String[] argv, int from) {
        Args a = new Args();
        for (int i = from; i < argv.length; i++) {
            String tok = argv[i];
            if (tok.equals("-h")) {
                a.flags.add("help");
                continue;
            }
            if (tok.startsWith("--")) {
                String name = tok.substring(2);
                int eq = name.indexOf('=');
                if (eq > 0) {
                    String k = name.substring(0, eq);
                    a.options.put(k, name.substring(eq + 1));
                } else if (BOOLEAN_FLAGS.contains(name)) {
                    a.flags.add(name);
                } else if (i + 1 < argv.length && !argv[i + 1].startsWith("--")) {
                    a.options.put(name, argv[++i]);
                } else {
                    a.flags.add(name);
                }
            } else {
                a.positional.add(tok);
            }
        }
        return a;
    }

    public Set<String> optionNames() {
        return options.keySet();
    }

    public Set<String> flagNames() {
        return flags;
    }

    public List<String> positional() {
        return positional;
    }

    public String positional(int index, String def) {
        return index < positional.size() ? positional.get(index) : def;
    }

    public Optional<String> option(String name) {
        return Optional.ofNullable(options.get(name));
    }

    public String stringOption(String name, String def) {
        String v = options.get(name);
        return v == null ? def : v.trim();
    }

    public boolean flag(String name) {
        return flags.contains(name);
    }

    public int intOption(String name, int def) {
        String v = options.get(name);
        if (v == null) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--" + name + " 需要是整数，实际为: " + v);
        }
    }
}
