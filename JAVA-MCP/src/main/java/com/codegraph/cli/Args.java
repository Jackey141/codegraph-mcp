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
            "check", "json", "include-public", "no-implementations", "shadow", "reset", "deep",
            "html", "launcher", "ci", "http");
    /** 可取 true/false 的选项值集合（用于 include-implementations 的可选值解析）。 */
    private static final Set<String> BOOL_VALUES = Set.of("true", "false", "1", "0", "yes", "no", "on", "off");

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
                    String v = name.substring(eq + 1);
                    if (BOOLEAN_FLAGS.contains(k)) {
                        // v0.8.12：布尔旗标也支持 --flag=true/false 写法（此前落入 options 被 CommandSpec 报「未知选项」）
                        String lv = v.trim().toLowerCase(java.util.Locale.ROOT);
                        if (!BOOL_VALUES.contains(lv)) {
                            throw new IllegalArgumentException("--" + k + " 是布尔旗标，只接受 true/false（或 1/0、yes/no、on/off），实际为: " + v);
                        }
                        if (Set.of("true", "1", "yes", "on").contains(lv)) {
                            a.flags.add(k);
                        }
                    } else {
                        a.options.put(k, v);
                    }
                } else if (BOOLEAN_FLAGS.contains(name)) {
                    a.flags.add(name);
                } else if (name.equals("include-implementations")
                        && !(i + 1 < argv.length && !argv[i + 1].startsWith("--")
                        && (BOOL_VALUES.contains(argv[i + 1].trim().toLowerCase()) || !a.positional.isEmpty()))) {
                    // 可选值选项：下一个参数是 true/false 等布尔值（或已有位置参数，需按非法值报错）时才作为选项值；
                    // 否则按裸旗标处理（默认 true），不吞掉紧随其后的符号参数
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
