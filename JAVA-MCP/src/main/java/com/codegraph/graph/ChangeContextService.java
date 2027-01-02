package com.codegraph.graph;

import com.codegraph.model.EdgeKind;
import com.codegraph.model.Symbol;
import com.codegraph.util.Git;
import com.codegraph.util.Json;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * P0-4 change-context：把一次 git 改动（或显式文件清单）翻译成「该关注什么」。
 *
 * <p>流程：changedFiles → changedSymbols（按 diff 新增行区间归属到符号）→ impacted（反向影响面，排除测试）
 * → tests（静态可达测试，带 risk/reason/via）→ minimalReadSet（最小阅读集）→ riskSummary（风险分级 + 口径 caveat）。
 *
 * <p>风险分级口径（透明、可复核，不是精确模型）：
 * <ul>
 *   <li>影响面：depth≤3 内生产符号依赖数 ≥10 → +3；≥3 → +2；≥1 → +1</li>
 *   <li>改动符号（非测试）没有静态可达测试且（有依赖 或 是可调用符号）→ +1</li>
 *   <li>改动区间命中符号声明首行（签名/注解可能变化）→ +1</li>
 *   <li>总分 ≥4 → HIGH；2–3 → MEDIUM；≤1 → LOW</li>
 * </ul>
 * 静态可达 ≠ 覆盖率；结论需结合 graph.coverage / unresolvedRefs 人工核实。
 */
public final class ChangeContextService {

    private static final Set<EdgeKind> IMPACT_KINDS = EnumSet.of(
            EdgeKind.CALLS, EdgeKind.EXTENDS, EdgeKind.IMPLEMENTS, EdgeKind.REFERENCES_TYPE);
    private static final int MAX_ANALYZED_SYMBOLS = 25;
    private static final int MAX_CHANGED_FILES = 60;
    private static final String META_REPO_ROOT = "repo_root";
    private static final Pattern HUNK = Pattern.compile("^@@ -\\d+(?:,\\d+)? \\+(\\d+)(?:,(\\d+))? @@");

    private final GraphStore store;
    private final GraphQueryService svc;
    private final String dbPath;

    public ChangeContextService(GraphStore store, GraphQueryService svc, String dbPath) {
        this.store = store;
        this.svc = svc;
        this.dbPath = dbPath;
    }

    private record ChangedSym(Symbol sym, boolean wholeFile) {
    }

    /**
     * @param base     git 基准 ref（空/null → 对比工作区与 HEAD）
     * @param head     git 目标 ref（默认 HEAD，仅 base 非空时生效）
     * @param files    显式文件清单（非空时忽略 git diff，整文件视为改动）
     * @param maxTokens 输出预算（<=0 不限）
     * @param compact  精简输出
     * @param markdown 是否附带 markdown 报告字段（预算裁剪时会最先丢弃）
     */
    public Map<String, Object> changeContext(String base, String head, List<String> files, int maxTokens, boolean compact, boolean markdown) {
        Map<String, Object> out = new LinkedHashMap<>();
        String repoRootStr = store.getMeta(META_REPO_ROOT).orElse(null);
        if (repoRootStr == null || repoRootStr.isBlank()) {
            out.put("error", "图谱缺少 repo_root 元数据：请先执行 codegraph index <repo>");
            return svc.finish(out, maxTokens, compact, "changedSymbols", null);
        }
        Path repo;
        try {
            repo = Path.of(repoRootStr);
        } catch (RuntimeException e) {
            // v0.8.7：repo_root 元数据损坏（非法路径）时给出结构化错误，不抛 InvalidPathException
            out.put("error", "图谱记录的 repo_root 路径无效: " + repoRootStr + "；请重新执行 codegraph index <repo> --full");
            return svc.finish(out, maxTokens, compact, "changedSymbols", null);
        }
        out.put("repoRoot", repoRootStr.replace('\\', '/'));
        out.put("db", dbPath);

        boolean fromFiles = files != null && !files.isEmpty();
        List<String> changedPaths = new ArrayList<>();
        List<String> ignored = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        List<Map<String, Object>> rejectedDetails = new ArrayList<>();
        String mode;
        String baseRef = base == null ? "" : base.trim();
        String headRef = head == null || head.isBlank() ? "HEAD" : head.trim();

        if (fromFiles) {
            mode = "files";
            for (String f : files) {
                String rawInput = f == null ? "" : f.trim();
                RelCheck check = normalizeRelDetailed(repo, f);
                String rel = check.rel();
                if (rel == null || rel.isEmpty()) {
                    // v0.8.37：--files 里越界/非法路径此前静默丢弃（输出与「确实没有改动」完全一样），改为显式列出
                    // v0.8.50：rejectedFileDetails 给出每项拒绝原因（path-traversal / outside-repo / repo-root / invalid-path）
                    if (!rawInput.isEmpty() && !rejected.contains(rawInput)) {
                        rejected.add(rawInput);
                        Map<String, Object> detail = new LinkedHashMap<>();
                        detail.put("input", rawInput);
                        detail.put("reason", check.reason() == null ? "invalid-path" : check.reason());
                        detail.put("detail", rejectedReasonDetail(check.reason(), repo));
                        rejectedDetails.add(detail);
                    }
                    continue;
                }
                if (!rel.endsWith(".java")) {
                    ignored.add(rel);
                    continue;
                }
                if (!changedPaths.contains(rel)) {
                    changedPaths.add(rel);
                }
            }
            out.put("base", "");
            out.put("head", "");
        } else {
            if (!Git.available()) {
                out.put("error", "未找到 git：无法计算工作区差异；可改用 --files a,b 指定改动文件");
                return svc.finish(out, maxTokens, compact, "changedSymbols", null);
            }
            mode = baseRef.isEmpty() ? "git-working-tree" : "git-diff-base";
            out.put("base", baseRef.isEmpty() ? "HEAD" : baseRef);
            out.put("head", baseRef.isEmpty() ? "working-tree" : headRef);
            // v0.8.8：含 D（删除）——此前 ACMR 把删除的 .java 排除在变更之外，deleted 标记成为死代码
            Git.Result r = baseRef.isEmpty()
                    ? Git.run(repo, 8000, "-c", "core.quotepath=false", "diff", "--name-only", "--diff-filter=ACMRD", "HEAD")
                    : Git.run(repo, 8000, "-c", "core.quotepath=false", "diff", "--name-only", "--diff-filter=ACMRD", baseRef + "..." + headRef);
            if (!r.ok()) {
                out.put("error", "git diff 失败: " + firstLine(r.output()));
                out.put("hint", "确认仓库是 git 仓库且 ref 有效；或改用 --files a,b 手动指定改动文件。");
                return svc.finish(out, maxTokens, compact, "changedSymbols", null);
            }
            for (String line : r.output().split("\\R")) {
                String rel = normalizeRel(repo, line);
                if (rel != null && rel.endsWith(".java") && !changedPaths.contains(rel)) {
                    changedPaths.add(rel);
                }
            }
            if (baseRef.isEmpty()) {
                // 工作区未跟踪的新 .java 文件不会出现在 git diff HEAD 里，单独补上
                Git.Result u = Git.run(repo, 8000, "-c", "core.quotepath=false", "ls-files", "--others", "--exclude-standard");
                if (u.ok()) {
                    for (String line : u.output().split("\\R")) {
                        String rel = normalizeRel(repo, line);
                        if (rel != null && rel.endsWith(".java") && !changedPaths.contains(rel)) {
                            changedPaths.add(rel);
                        }
                    }
                }
            }
            if (changedPaths.size() > MAX_CHANGED_FILES) {
                out.put("note", "改动文件超过 " + MAX_CHANGED_FILES + " 个，仅分析前 " + MAX_CHANGED_FILES + " 个。");
                changedPaths = new ArrayList<>(changedPaths.subList(0, MAX_CHANGED_FILES));
            }
        }
        out.put("mode", mode);
        if (!ignored.isEmpty()) {
            out.put("ignoredFiles", ignored);
        }
        if (!rejected.isEmpty()) {
            out.put("rejectedFiles", rejected);
            out.put("rejectedFileDetails", rejectedDetails);
        }

        // 每个文件的新增/修改行区间（仅 git 模式且能拿到 hunk 时）
        Map<String, List<int[]>> addedByFile = new LinkedHashMap<>();
        Map<String, Boolean> wholeFileByPath = new LinkedHashMap<>();
        if (!fromFiles) {
            String rangeArg = baseRef.isEmpty() ? "HEAD" : baseRef + "..." + headRef;
            for (String rel : changedPaths) {
                Git.Result dr = Git.run(repo, 8000, "-c", "core.quotepath=false", "diff", "-U0", rangeArg, "--", rel);
                List<int[]> ranges = dr.ok() ? parseAddedRanges(dr.output()) : List.of();
                addedByFile.put(rel, ranges);
                wholeFileByPath.put(rel, ranges.isEmpty());
            }
        } else {
            // --files 模式：先尝试 git diff -U0 获取行级命中，拿不到再按整文件启发式
            if (Git.available()) {
                for (String rel : changedPaths) {
                    Git.Result dr = Git.run(repo, 8000, "-c", "core.quotepath=false", "diff", "-U0", "HEAD", "--", rel);
                    List<int[]> ranges = dr.ok() ? parseAddedRanges(dr.output()) : List.of();
                    addedByFile.put(rel, ranges);
                    wholeFileByPath.put(rel, true); // --files 明确指定整文件，行级 diff 仅用于评分
                }
            } else {
                for (String rel : changedPaths) {
                    wholeFileByPath.put(rel, true);
                }
            }
        }

        Map<String, List<Symbol>> byFile = symbolsByFile(changedPaths);
        List<ChangedSym> changed = new ArrayList<>();
        List<Object> changedFilesOut = new ArrayList<>();
        List<String> unindexed = new ArrayList<>();
        int skipped = 0;
        int totalChangedSymbols = 0;
        for (String rel : changedPaths) {
            List<Symbol> syms = byFile.getOrDefault(rel, List.of());
            boolean wholeFile = Boolean.TRUE.equals(wholeFileByPath.get(rel));
            List<int[]> ranges = addedByFile.getOrDefault(rel, List.of());
            if (syms.isEmpty()) {
                unindexed.add(rel);
                Map<String, Object> cf = new LinkedHashMap<>();
                cf.put("file", rel);
                cf.put("changedLines", List.of());
                cf.put("wholeFile", wholeFile);
                cf.put("changedSymbolCount", 0);
                if (!Files.exists(repo.resolve(rel))) {
                    cf.put("deleted", true);
                }
                changedFilesOut.add(cf);
                continue;
            }
            List<Symbol> fileChanged = new ArrayList<>();
            if (wholeFile) {
                // 整文件视为改动：只列成员（方法/构造器/字段），类型本身不重复列出；无成员的类型文件才列类型
                List<Symbol> members = syms.stream().filter(s -> !s.isType()).toList();
                if (members.isEmpty()) {
                    fileChanged.addAll(syms);
                } else {
                    fileChanged.addAll(members);
                }
            } else {
                for (Symbol s : syms) {
                    int[] decl = declRange(s, syms);
                    if (intersects(decl[0], decl[1], ranges)) {
                        fileChanged.add(s);
                    }
                }
            }
            fileChanged.sort(Comparator.comparingInt(Symbol::startLine).thenComparing(Symbol::key));
            totalChangedSymbols += fileChanged.size();
            Map<String, Object> cf = new LinkedHashMap<>();
            cf.put("file", rel);
            cf.put("changedLines", wholeFile ? List.of() : rangesJson(ranges));
            cf.put("wholeFile", wholeFile);
            cf.put("changedSymbolCount", fileChanged.size());
            changedFilesOut.add(cf);
            for (Symbol s : fileChanged) {
                if (changed.size() < MAX_ANALYZED_SYMBOLS) {
                    changed.add(new ChangedSym(s, wholeFile));
                } else {
                    skipped++;
                }
            }
        }
        if (skipped > 0) {
            out.put("truncatedSymbols", skipped);
        }
        if (!unindexed.isEmpty()) {
            out.put("unindexedFiles", unindexed);
        }

        // 逐符号分析
        LinkedHashMap<String, Map<String, Object>> impactedAgg = new LinkedHashMap<>();
        LinkedHashMap<String, Map<String, Object>> testsAgg = new LinkedHashMap<>();
        List<Object> changedSymbolsOut = new ArrayList<>();
        int high = 0;
        int medium = 0;
        int low = 0;
        for (ChangedSym c : changed) {
            Symbol s = c.sym;
            int impactCount = 0;
            int testCount = 0;
            int score = 0;
            List<String> reasons = new ArrayList<>();
            if (s.test()) {
                reasons.add("测试代码改动（不直接影响生产代码）");
            } else {
                List<String> roots = svc.expandRoots(List.of(s));
                List<GraphQueryService.Hit> hits = svc.reverseBfs(roots, 3, 100, IMPACT_KINDS);
                Map<String, Symbol> hitSyms = svc.byKeys(hits.stream().map(h -> h.edge().srcKey()).distinct().toList());
                for (GraphQueryService.Hit h : hits) {
                    Symbol src = hitSyms.get(h.edge().srcKey());
                    if (src == null || src.test()) {
                        continue;
                    }
                    impactCount++;
                    Map<String, Object> e = impactedAgg.get(src.key());
                    if (e == null) {
                        e = new LinkedHashMap<>();
                        e.put("key", src.key());
                        e.put("kind", src.kind().name());
                        e.put("name", src.name());
                        e.put("file", src.filePath());
                        e.put("line", src.startLine());
                        e.put("distance", h.distance());
                        e.put("edgeKind", h.edge().kind().name());
                        e.put("tier", h.edge().tier().name());
                        e.put("changedSymbol", s.key());
                        impactedAgg.put(src.key(), e);
                    } else {
                        int cur = ((Number) e.get("distance")).intValue();
                        if (h.distance() < cur) {
                            e.put("distance", h.distance());
                            e.put("edgeKind", h.edge().kind().name());
                            e.put("tier", h.edge().tier().name());
                            e.put("changedSymbol", s.key());
                        }
                    }
                }

                List<GraphQueryService.Hit> testHits = svc.reverseBfs(roots, 6, 200, IMPACT_KINDS);
                Map<String, Symbol> tSyms = svc.byKeys(testHits.stream().map(h -> h.edge().srcKey()).distinct().toList());
                Map<String, GraphQueryService.Hit> tHitsBySrc = new LinkedHashMap<>();
                for (GraphQueryService.Hit h : testHits) {
                    tHitsBySrc.putIfAbsent(h.edge().srcKey(), h);
                }
                LinkedHashSet<String> testKeysHere = new LinkedHashSet<>();
                for (GraphQueryService.Hit h : testHits) {
                    Symbol ts = tSyms.get(h.edge().srcKey());
                    if (ts == null || !ts.test() || !(ts.kind().isCallable() || ts.isType())) {
                        continue;
                    }
                    testKeysHere.add(ts.key());
                    Map<String, Object> e = testsAgg.get(ts.key());
                    if (e == null) {
                        e = new LinkedHashMap<>();
                        e.put("distance", h.distance());
                        e.put("testClass", ts.isType() ? ts.key() : ts.parentKey());
                        if (!ts.isType()) {
                            e.put("testMethod", ts.name());
                            e.put("signature", ts.signature());
                        }
                        e.put("key", ts.key());
                        e.put("file", ts.filePath());
                        e.put("line", ts.startLine());
                        e.put("reachedThrough", h.edge().dstKey());
                        e.put("edgeKind", h.edge().kind().name());
                        e.put("risk", GraphQueryService.testRisk(h.distance()));
                        e.put("reason", GraphQueryService.testReason(h.distance(), h.edge().dstKey()));
                        e.put("via", GraphQueryService.chainKeys(ts.key(), tHitsBySrc));
                        e.put("changedSymbol", s.key());
                        testsAgg.put(ts.key(), e);
                    } else if (h.distance() < ((Number) e.get("distance")).intValue()) {
                        e.put("distance", h.distance());
                        e.put("reachedThrough", h.edge().dstKey());
                        e.put("edgeKind", h.edge().kind().name());
                        e.put("risk", GraphQueryService.testRisk(h.distance()));
                        e.put("reason", GraphQueryService.testReason(h.distance(), h.edge().dstKey()));
                        e.put("via", GraphQueryService.chainKeys(ts.key(), tHitsBySrc));
                        e.put("changedSymbol", s.key());
                    }
                }
                testCount = testKeysHere.size();

                // 风险打分（口径见类注释）
                if (impactCount >= 10) {
                    score += 3;
                    reasons.add("影响面大：depth≤3 内有 " + impactCount + " 个生产符号依赖它");
                } else if (impactCount >= 3) {
                    score += 2;
                    reasons.add("中等影响面：" + impactCount + " 个生产符号依赖它");
                } else if (impactCount >= 1) {
                    score += 1;
                    reasons.add("有 " + impactCount + " 个生产符号依赖它");
                }
                if (testCount == 0 && (impactCount >= 1 || s.kind().isCallable())) {
                    score += 1;
                    reasons.add("没有静态可达测试");
                }
                List<int[]> lineRanges = addedByFile.getOrDefault(s.filePath(), List.of());
                if (containsLine(lineRanges, s.startLine())) {
                    score += 2;
                    reasons.add("声明首行/签名所在行被修改");
                } else if (intersects(s.startLine(), s.endLine(), lineRanges)) {
                    score += 1;
                    reasons.add("git diff 命中声明区间 L" + s.startLine() + "–L" + s.endLine());
                } else if (c.wholeFile) {
                    if (lineRanges.isEmpty() && s.kind().isCallable()) {
                        score += 1;
                    }
                    reasons.add(lineRanges.isEmpty()
                            ? "整文件模式启发式优先级（无行级 diff）"
                            : "整文件模式：声明区间未命中本次 diff，按影响面评估");
                }
                if (reasons.isEmpty()) {
                    reasons.add("未见明显风险信号（影响面 0、无测试可达、声明区间未命中 diff）");
                }
            }
            String level = score >= 4 ? "HIGH" : score >= 2 ? "MEDIUM" : "LOW";
            if (level.equals("HIGH")) {
                high++;
            } else if (level.equals("MEDIUM")) {
                medium++;
            } else {
                low++;
            }
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("key", s.key());
            e.put("kind", s.kind().name());
            e.put("name", s.name());
            e.put("file", s.filePath());
            e.put("startLine", s.startLine());
            e.put("endLine", s.endLine());
            e.put("signature", s.signature());
            e.put("test", s.test());
            e.put("risk", level);
            e.put("score", score);
            e.put("impactCount", impactCount);
            e.put("testCount", testCount);
            e.put("reasons", reasons);
            changedSymbolsOut.add(e);
        }

        List<Map<String, Object>> impactedList = new ArrayList<>(impactedAgg.values());
        impactedList.sort(Comparator.comparingInt((Map<String, Object> m) -> ((Number) m.get("distance")).intValue())
                .thenComparing(m -> String.valueOf(m.get("key"))));
        List<Map<String, Object>> testsList = new ArrayList<>(testsAgg.values());
        testsList.sort(Comparator.comparingInt((Map<String, Object> m) -> ((Number) m.get("distance")).intValue())
                .thenComparing(m -> String.valueOf(m.get("key"))));

        // 最小阅读集：改动文件 → 直接依赖(d1) → 受影响测试 → 间接依赖(d2)
        LinkedHashMap<String, Map<String, Object>> readSet = new LinkedHashMap<>();
        for (Object cfObj : changedFilesOut) {
            Map<?, ?> cf = (Map<?, ?>) cfObj;
            String f = String.valueOf(cf.get("file"));
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("file", f);
            r.put("priority", 1);
            r.put("why", "改动文件（" + cf.get("changedSymbolCount") + " 个变更符号）");
            readSet.putIfAbsent(f, r);
        }
        for (Map<String, Object> im : impactedList) {
            if (((Number) im.get("distance")).intValue() == 1 && readSet.size() < 14) {
                String f = String.valueOf(im.get("file"));
                if (!readSet.containsKey(f)) {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("file", f);
                    r.put("priority", 2);
                    r.put("why", "直接依赖改动符号 " + im.get("changedSymbol"));
                    readSet.putIfAbsent(f, r);
                }
            }
        }
        for (Map<String, Object> tt : testsList) {
            if (readSet.size() < 16) {
                String f = String.valueOf(tt.get("file"));
                if (!readSet.containsKey(f)) {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("file", f);
                    r.put("priority", 3);
                    r.put("why", "受影响测试（risk " + tt.get("risk") + "）");
                    readSet.putIfAbsent(f, r);
                }
            }
        }
        for (Map<String, Object> im : impactedList) {
            if (((Number) im.get("distance")).intValue() == 2 && readSet.size() < 18) {
                String f = String.valueOf(im.get("file"));
                if (!readSet.containsKey(f)) {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("file", f);
                    r.put("priority", 4);
                    r.put("why", "间接依赖（距离 2）");
                    readSet.putIfAbsent(f, r);
                }
            }
        }
        List<Map<String, Object>> readSetList = new ArrayList<>(readSet.values());
        readSetList.sort(Comparator.comparingInt((Map<String, Object> m) -> ((Number) m.get("priority")).intValue())
                .thenComparing(m -> String.valueOf(m.get("file"))));

        // 风险摘要
        String overall = high > 0 ? "HIGH" : medium > 0 ? "MEDIUM" : "LOW";
        List<Map<String, Object>> topRisks = new ArrayList<>();
        List<Map<String, Object>> sortedSyms = new ArrayList<>();
        for (Object o : changedSymbolsOut) {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) o;
            sortedSyms.add(m);
        }
        sortedSyms.sort((a, b) -> Integer.compare(((Number) b.get("score")).intValue(), ((Number) a.get("score")).intValue()));
        for (Map<String, Object> m : sortedSyms) {
            if (topRisks.size() >= 5) {
                break;
            }
            if (((Number) m.get("score")).intValue() > 0) {
                topRisks.add(Json.obj("key", m.get("key"), "risk", m.get("risk"), "score", m.get("score"), "reasons", m.get("reasons")));
            }
        }
        List<Object> untested = new ArrayList<>();
        for (Map<String, Object> m : sortedSyms) {
            if (!Boolean.TRUE.equals(m.get("test"))
                    && ((Number) m.get("impactCount")).intValue() >= 1
                    && ((Number) m.get("testCount")).intValue() == 0) {
                untested.add(m.get("key"));
                if (untested.size() >= 8) {
                    break;
                }
            }
        }
        Map<String, Object> riskSummary = new LinkedHashMap<>();
        riskSummary.put("level", overall);
        riskSummary.put("changedFiles", changedFilesOut.size());
        riskSummary.put("changedSymbols", totalChangedSymbols);
        riskSummary.put("high", high);
        riskSummary.put("medium", medium);
        riskSummary.put("low", low);
        riskSummary.put("impactedSymbols", impactedList.size());
        riskSummary.put("affectedTests", testsList.size());
        if (!untested.isEmpty()) {
            riskSummary.put("untestedChanges", untested);
        }
        riskSummary.put("topRisks", topRisks);
        riskSummary.put("caveat", GraphQueryService.CAVEAT_TESTS);

        out.put("changedFiles", changedFilesOut);
        out.put("changedSymbols", changedSymbolsOut);
        out.put("changedSymbolCount", totalChangedSymbols);
        out.put("impacted", impactedList);
        out.put("impactedCount", impactedList.size());
        out.put("tests", testsList);
        out.put("testCount", testsList.size());
        out.put("minimalReadSet", readSetList);
        out.put("riskSummary", riskSummary);
        out.put("caveat", GraphQueryService.CAVEAT_TESTS);
        if (markdown) {
            out.put("markdown", renderMarkdown(out));
        }

        String hintFiles = fromFiles
                ? "--files " + String.join(",", changedPaths)
                : (baseRef.isEmpty() ? "" : " --base " + baseRef);
        String next = "codegraph change" + hintFiles + " --compact --max-tokens " + Math.max(maxTokens * 2, 8000);
        return svc.finish(out, maxTokens, compact, "changedSymbols", next, changeTrimmer());
    }

    // ------------------------------------------------------------------ 裁剪

    private static GraphQueryService.BudgetTrimmer changeTrimmer() {
        return (out, c) -> {
            if (out.remove("markdown") != null) {
                c[2]++;
                return true;
            }
            if (GraphQueryService.dropTail(out, "tests", c)) {
                return true;
            }
            if (GraphQueryService.dropTail(out, "impacted", c)) {
                return true;
            }
            if (GraphQueryService.dropTail(out, "minimalReadSet", c)) {
                return true;
            }
            if (GraphQueryService.dropTail(out, "changedSymbols", c)) {
                return true;
            }
            return GraphQueryService.dropTail(out, "changedFiles", c);
        };
    }

    // ------------------------------------------------------------------ markdown

    @SuppressWarnings("unchecked")
    private static String renderMarkdown(Map<String, Object> out) {
        StringBuilder sb = new StringBuilder();
        Map<String, Object> rs = (Map<String, Object>) out.get("riskSummary");
        sb.append("# Change Context\n\n");
        sb.append("- mode: `").append(out.get("mode")).append("`");
        if (out.get("base") != null && !String.valueOf(out.get("base")).isBlank()) {
            sb.append("  base: `").append(out.get("base")).append("`");
        }
        if (out.get("head") != null && !String.valueOf(out.get("head")).isBlank()) {
            sb.append("  head: `").append(out.get("head")).append("`");
        }
        sb.append('\n');
        if (rs != null) {
            sb.append("- 风险等级: **").append(rs.get("level")).append("**")
                    .append("（改动文件 ").append(rs.get("changedFiles"))
                    .append(" / 变更符号 ").append(rs.get("changedSymbols"))
                    .append(" / 受影响符号 ").append(rs.get("impactedSymbols"))
                    .append(" / 受影响测试 ").append(rs.get("affectedTests")).append("）\n");
            if (rs.get("untestedChanges") instanceof List<?> u && !u.isEmpty()) {
                sb.append("- 无静态可达测试的变更（" ).append(u.size()).append("）: ");
                sb.append(String.join(", ", u.stream().map(x -> "`" + x + "`").toList())).append('\n');
            }
        }
        // v0.8.50：markdown 报告同样列出被拒路径及原因（仅 --files 存在被拒项时）
        if (out.get("rejectedFileDetails") instanceof List<?> rj && !rj.isEmpty()) {
            sb.append("- 被拒文件（").append(rj.size()).append("）:\n");
            for (Object o : rj) {
                if (o instanceof Map<?, ?> m) {
                    sb.append("  - `").append(m.get("input")).append("` — ")
                            .append(m.get("reason")).append("：").append(m.get("detail")).append('\n');
                }
            }
        }
        sb.append('\n');

        List<Map<String, Object>> changedFiles = (List<Map<String, Object>>) out.get("changedFiles");
        sb.append("## 改动文件\n\n");
        if (changedFiles == null || changedFiles.isEmpty()) {
            sb.append("（无 .java 改动）\n");
        } else {
            for (Map<String, Object> cf : changedFiles) {
                sb.append("- `").append(cf.get("file")).append("` — ")
                        .append(cf.get("changedSymbolCount")).append(" 个变更符号");
                if (Boolean.TRUE.equals(cf.get("wholeFile"))) {
                    sb.append("（整文件）");
                } else if (cf.get("changedLines") instanceof List<?> lines && !lines.isEmpty()) {
                    List<String> parts = new ArrayList<>();
                    for (Object o : lines) {
                        if (o instanceof List<?> rg && rg.size() == 2) {
                            parts.add(rg.get(0).equals(rg.get(1))
                                    ? "L" + rg.get(0) : "L" + rg.get(0) + "–" + rg.get(1));
                        } else if (o instanceof Number n) {
                            parts.add("L" + n);
                        }
                    }
                    if (!parts.isEmpty()) {
                        sb.append("，改动行 ").append(String.join(", ", parts));
                    }
                }
                if (Boolean.TRUE.equals(cf.get("deleted"))) {
                    sb.append("（文件已删除/未索引）");
                }
                sb.append('\n');
            }
        }
        sb.append('\n');

        List<Map<String, Object>> changedSymbols = (List<Map<String, Object>>) out.get("changedSymbols");
        // v0.8.11：排序副本，避免 markdown 渲染就地重排 JSON 里的 changedSymbols（此前 --markdown 会改变输出顺序）
        List<Map<String, Object>> sortedSymbols = changedSymbols == null ? List.of() : new ArrayList<>(changedSymbols);
        sortedSymbols.sort(Comparator.comparingInt((Map<String, Object> m) -> -((Number) m.get("score")).intValue())
                .thenComparingInt(m -> ((Number) m.get("startLine")).intValue()));
        sb.append("## 变更符号\n\n");
        if (sortedSymbols.isEmpty()) {
            sb.append("（没有符号级变更）\n");
        } else {
            sb.append("| 符号 | 风险 | 影响 | 测试 | 理由 |\n|---|---|---|---|---|\n");
            for (Map<String, Object> s : sortedSymbols) {
                sb.append("| `").append(s.get("key")).append("` | ").append(s.get("risk"))
                        .append(" | ").append(s.get("impactCount")).append(" | ").append(s.get("testCount"))
                        .append(" | ").append(String.join("；", (List<String>) s.get("reasons"))).append(" |\n");
            }
        }
        sb.append('\n');

        List<Map<String, Object>> impacted = (List<Map<String, Object>>) out.get("impacted");
        sb.append("## 受影响符号（前 15）\n\n");
        if (impacted == null || impacted.isEmpty()) {
            sb.append("（无生产符号受静态影响）\n");
        } else {
            int n = 0;
            for (Map<String, Object> im : impacted) {
                if (n++ >= 15) {
                    break;
                }
                sb.append("- [d").append(im.get("distance")).append("] `").append(im.get("key")).append("` — ")
                        .append(im.get("file")).append(':').append(im.get("line"))
                        .append("（").append(im.get("edgeKind")).append("，因 `").append(im.get("changedSymbol")).append("`）\n");
            }
        }
        sb.append('\n');

        List<Map<String, Object>> tests = (List<Map<String, Object>>) out.get("tests");
        sb.append("## 受影响测试\n\n");
        if (tests == null || tests.isEmpty()) {
            sb.append("（没有静态可达测试 —— 不代表不需要测试，请人工判断）\n");
        } else {
            for (Map<String, Object> t : tests) {
                sb.append("- **").append(t.get("risk")).append("** `").append(t.get("key")).append("` (")
                        .append(t.get("file")).append(':').append(t.get("line")).append(") — ")
                        .append(t.get("reason")).append('\n');
            }
        }
        sb.append('\n');

        List<Map<String, Object>> readSet = (List<Map<String, Object>>) out.get("minimalReadSet");
        sb.append("## 最小阅读集\n\n");
        if (readSet != null) {
            int i = 1;
            for (Map<String, Object> r : readSet) {
                sb.append(i++).append(". `").append(r.get("file")).append("` — ").append(r.get("why")).append('\n');
            }
        }
        sb.append('\n');
        sb.append("> ").append(GraphQueryService.CAVEAT_TESTS).append('\n');
        return sb.toString();
    }

    // ------------------------------------------------------------------ git / 文件工具

    private static String firstLine(String s) {
        if (s == null) {
            return "";
        }
        int i = s.indexOf('\n');
        return (i >= 0 ? s.substring(0, i) : s).trim();
    }

    /** 把用户给的文件路径归一化为相对仓库根的 '/' 分隔路径。 */
    /** v0.8.50：normalizeRel 的带原因版本——--files 被拒路径细分原因（rel 非空时 reason 为 null）。 */
    record RelCheck(String rel, String reason) {
    }

    static RelCheck normalizeRelDetailed(Path repo, String raw) {
        if (raw == null || raw.trim().replace("\"", "").isEmpty()) {
            return new RelCheck(null, "empty-input");
        }
        String s = raw.trim().replace("\"", "");
        s = s.replace('\\', '/');
        while (s.startsWith("./")) {
            s = s.substring(2);
        }
        try {
            Path p = Path.of(s);
            if (p.isAbsolute()) {
                Path root = repo.toAbsolutePath().normalize();
                Path abs = p.toAbsolutePath().normalize();
                if (abs.startsWith(root)) {
                    s = root.relativize(abs).toString().replace('\\', '/');
                } else {
                    return new RelCheck(null, "outside-repo");
                }
            }
        } catch (RuntimeException e) {
            return new RelCheck(null, "invalid-path");
        }
        // v0.8.21：只拒绝 .. 路径段；此前 contains("..") 会误伤 Foo..bar.java 这类合法文件名
        if (s.startsWith("/")) {
            return new RelCheck(null, "outside-repo");
        }
        if (hasDotDotSegment(s)) {
            return new RelCheck(null, "path-traversal");
        }
        if (s.isEmpty()) {
            return new RelCheck(null, "repo-root");
        }
        return new RelCheck(s, null);
    }

    static String normalizeRel(Path repo, String raw) {
        return normalizeRelDetailed(repo, raw).rel();
    }

    /** v0.8.50：被拒路径原因的中文说明（rejectedFileDetails[].detail）。 */
    static String rejectedReasonDetail(String reason, Path repo) {
        String root = repo == null ? "" : repo.toAbsolutePath().normalize().toString().replace('\\', '/');
        return switch (reason == null ? "" : reason) {
            case "outside-repo" -> "路径越界：必须是仓库内的相对路径，或位于仓库目录内的绝对路径（当前仓库: " + root + "）";
            case "path-traversal" -> "路径包含 .. 段：不允许通过 .. 跳出仓库目录";
            case "repo-root" -> "路径指向仓库根目录本身，不是文件";
            case "empty-input" -> "路径为空";
            case "invalid-path" -> "路径无法解析（含非法字符或格式错误）";
            default -> "路径非法";
        };
    }

    private static boolean hasDotDotSegment(String s) {
        for (String seg : s.split("/", -1)) {
            if ("..".equals(seg)) {
                return true;
            }
        }
        return false;
    }

    private Map<String, List<Symbol>> symbolsByFile(List<String> relPaths) {
        Map<String, List<Symbol>> out = new LinkedHashMap<>();
        for (int i = 0; i < relPaths.size(); i += 150) {
            List<String> chunk = relPaths.subList(i, Math.min(relPaths.size(), i + 150));
            String ph = String.join(",", Collections.nCopies(chunk.size(), "?"));
            List<Object> params = new ArrayList<>(chunk);
            for (Symbol s : store.findSymbols("file_path IN (" + ph + ")", params, "ORDER BY file_path, start_line, symbol_key")) {
                out.computeIfAbsent(s.filePath(), k -> new ArrayList<>()).add(s);
            }
        }
        return out;
    }

    /** 解析 git diff -U0 的新侧行区间：@@ -a,b +c,d @@ → [c, c+d-1]；d=0（纯删除）记为 [c,c] 归到删除位置所在符号。 */
    static List<int[]> parseAddedRanges(String diff) {
        List<int[]> ranges = new ArrayList<>();
        if (diff == null) {
            return ranges;
        }
        for (String line : diff.split("\\R")) {
            Matcher m = HUNK.matcher(line);
            if (!m.find()) {
                continue;
            }
            int start = Integer.parseInt(m.group(1));
            int count = m.group(2) == null ? 1 : Integer.parseInt(m.group(2));
            if (start <= 0) {
                continue;
            }
            if (count <= 0) {
                ranges.add(new int[]{start, start});
            } else {
                ranges.add(new int[]{start, start + count - 1});
            }
        }
        return ranges;
    }

    private static List<Object> rangesJson(List<int[]> ranges) {
        List<Object> out = new ArrayList<>();
        for (int[] r : ranges) {
            out.add(Json.arr(r[0], r[1]));
        }
        return out;
    }

    private static boolean intersects(int from, int to, List<int[]> ranges) {
        for (int[] r : ranges) {
            if (r[0] <= to && r[1] >= from) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsLine(List<int[]> ranges, int line) {
        for (int[] r : ranges) {
            if (line >= r[0] && line <= r[1]) {
                return true;
            }
        }
        return false;
    }

    /** 符号的"声明区间"：类型只算头部（声明 + 注解 + 字段，到第一个成员之前），方法/字段算整段。 */
    private static int[] declRange(Symbol s, List<Symbol> fileSyms) {
        if (s.isType()) {
            int firstChild = Integer.MAX_VALUE;
            for (Symbol c : fileSyms) {
                if (!c.key().equals(s.key()) && s.key().equals(c.parentKey()) && c.startLine() < firstChild) {
                    firstChild = c.startLine();
                }
            }
            if (firstChild != Integer.MAX_VALUE) {
                return new int[]{s.startLine(), Math.max(s.startLine(), firstChild - 1)};
            }
            return new int[]{s.startLine(), s.endLine()};
        }
        return new int[]{s.startLine(), s.endLine()};
    }
}
