package com.codegraph.graph;

import java.nio.file.Path;

/** 图谱库默认路径约定：<repo>/.codegraph/graph.db。 */
public final class DbPaths {

    public static final String DIR_NAME = ".codegraph";
    public static final String FILE_NAME = "graph.db";

    private DbPaths() {
    }

    public static Path defaultDb(Path repoRoot) {
        return repoRoot.toAbsolutePath().normalize().resolve(DIR_NAME).resolve(FILE_NAME);
    }
}
