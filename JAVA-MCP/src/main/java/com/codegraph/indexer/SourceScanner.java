package com.codegraph.indexer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** 扫描仓库中的 .java 文件，跳过构建产物与工具目录。 */
public final class SourceScanner {

    private static final Set<String> SKIP_DIRS = Set.of(
            "target", "build", "out", "bin", "dist",
            ".git", ".idea", ".gradle", ".mvn", ".codegraph", "node_modules",
            // v0.8.12：与 Workspace.SKIP_DIRS 对齐，单仓索引 workspace 根时不再扫入 临时产物 下的 scratch/基准仓库
            "临时产物");

    private static final int MAX_DEPTH = 40;

    private SourceScanner() {
    }

    public static List<Path> scan(Path repoRoot) throws IOException {
        try (Stream<Path> stream = Files.walk(repoRoot, MAX_DEPTH)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .filter(p -> !inSkippedDir(repoRoot.relativize(p)))
                    .sorted()
                    .collect(Collectors.toList());
        }
    }

    private static boolean inSkippedDir(Path relative) {
        int dirCount = relative.getNameCount() - 1;
        for (int i = 0; i < dirCount; i++) {
            if (SKIP_DIRS.contains(relative.getName(i).toString())) {
                return true;
            }
        }
        return false;
    }
}
