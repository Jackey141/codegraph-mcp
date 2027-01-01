package com.codegraph.cli;

import com.codegraph.graph.DbPaths;
import com.codegraph.util.Json;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/** CLI 子命令公用的小工具。 */
public final class CliSupport {

    private CliSupport() {
    }

    /** 解析 --db；缺省为当前目录下的 .codegraph/graph.db。 */
    public static Path dbFromOption(Args a) {
        return a.option("db")
                .map(p -> Paths.get(p).toAbsolutePath().normalize())
                .orElseGet(() -> DbPaths.defaultDb(Paths.get("").toAbsolutePath()));
    }

    public static void requireDbExists(Path db) {
        if (!Files.isRegularFile(db)) {
            throw new IllegalArgumentException("图谱库不存在或不是普通文件: " + db
                    + "\n请先建立索引: codegraph index <repo> [--db <path>]");
        }
    }

    public static String dbDisplay(Path db) {
        return db.toString().replace('\\', '/');
    }

    public static Map<String, Object> resultMap(String repo, String db, int filesScanned, int filesIndexed,
                                         int filesUnchanged, int filesRemoved, int parseFailures,
                                         int symbols, int edges, int edgesWritten, int edgesPruned,
                                         int unresolvedRefs, long durationMs) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("repoRoot", repo);
        m.put("dbPath", db);
        m.put("filesScanned", filesScanned);
        m.put("filesIndexed", filesIndexed);
        m.put("filesUnchanged", filesUnchanged);
        m.put("filesRemoved", filesRemoved);
        m.put("parseFailures", parseFailures);
        m.put("symbols", symbols);
        m.put("edges", edges);
        m.put("edgesWritten", edgesWritten);
        m.put("edgesPruned", edgesPruned);
        m.put("unresolvedRefs", unresolvedRefs);
        m.put("durationMs", durationMs);
        return m;
    }

    public static void printJson(Object value) {
        System.out.println(Json.pretty(value));
    }
}
