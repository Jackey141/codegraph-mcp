package com.codegraph.model;

/** 模块间依赖（Maven {@code <dependency>} / Gradle {@code project(':x')}）。 */
public record ModuleDep(String fromId, String toId, String scope) {
}
