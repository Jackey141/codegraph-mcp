package com.codegraph.model;

/**
 * 构建模型中的一个模块（Maven module / Gradle project，或单模块仓库的根模块）。
 *
 * @param id         模块标识（相对仓库根的路径，根模块为 {@code .}）
 * @param kind       {@code maven} 或 {@code gradle}
 * @param name       模块名（artifactId / gradle project 名）
 * @param path       相对仓库根的目录（统一 / 分隔；根为 {@code .}）
 * @param groupId    组 id（可能为 null）
 * @param version    版本（可能为 null）
 * @param packaging  打包方式（jar/war/pom/...，可能为 null）
 */
public record BuildModule(String id, String kind, String name, String path, String groupId, String version,
                          String packaging) {
}
