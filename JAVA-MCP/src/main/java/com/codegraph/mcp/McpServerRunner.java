package com.codegraph.mcp;

import com.codegraph.analysis.AnalysisService;
import com.codegraph.graph.ChangeContextService;
import com.codegraph.graph.Database;
import com.codegraph.graph.FreshnessManager;
import com.codegraph.graph.GraphQueryService;
import com.codegraph.graph.GraphStore;
import com.codegraph.util.Json;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ReadResourceResult;
import io.modelcontextprotocol.spec.McpSchema.Resource;
import io.modelcontextprotocol.spec.McpSchema.ServerCapabilities;
import io.modelcontextprotocol.spec.McpSchema.TextResourceContents;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * CodeGraph MCP Server（stdio 传输）。
 *
 * <p>薄封装：工具处理器只做参数读取 + 调用 {@link GraphQueryService} + 组装结果，
 * 业务逻辑全部在 service 层，方便 SDK 升级（2.2.x modern API 在 3.0 前仍可能变动）。
 *
 * <p>同时通过 MCP Resource 暴露使用技能（codegraph://skill），对应“Skills over MCP”的空白点：
 * 客户端可把资源内容注入上下文，让模型先学会工具用法再调用。
 *
 * <p>P0-2：所有工具默认输出预算 maxTokens=4000，超预算时返回 budget{truncated,omitted,next}。
 */
public final class McpServerRunner {

    private static final Logger log = LoggerFactory.getLogger(McpServerRunner.class);

    static final String VERSION = "0.8.52";
    private static final String SKILL_URI = "codegraph://skill";
    private static final String SKILL_CLASSPATH = "/skill/codegraph-skill.md";
    private static final int DEFAULT_MAX_TOKENS = 4000;
    /** 与下方 .tools(...) 注册的工具名保持一致（供 stdio 层未知工具拦截使用）。 */
    private static final java.util.Set<String> TOOL_NAMES = java.util.Set.of(
            "explore", "callers", "impact", "affected-tests",
            "change-context", "index-status", "sync", "overview");

    static final String INSTRUCTIONS = """
            CodeGraph 提供本地 Java 代码图谱（符号/调用/依赖/测试映射）。
            何时用：问「某功能在哪/谁调用 X/改 X 影响什么/该跑哪些测试/这次 git 改动看什么」；
            何时不用：非 Java 文件（配置/文档/前端）或纯文本搜索，以及图谱覆盖率不足时——先看 graph.coverage.unresolvedRefs，再退回 Read/Grep 核实；没查到不等于不存在。
            流程：先用 explore 定位并拿 symbol key（mode=auto 给源码+调用链+影响+测试，flow 看调用链，area 看包概览）；再用 callers / impact / affected-tests；
            看 git 改动用 change-context；不确定图谱是否过期先看 index-status，必要时 sync（查询前会自动轻量同步）。
            symbol 支持全限定名、Class#method、Class.method 或唯一简单名。callers/impact/affected-tests 默认沿 DISPATCHES_TO 分发边扩展接口/实现（includeImplementations=false 可关闭）；
            要仓库全景（规模/覆盖率/构建模块/包分布/Spring 路由与组件/JPA 实体/环与热点/文档与外部父类型摘要）用 overview 工具；文档/ADR 用 explore mode=docs，全文检索用 mode=fts。
            affected-tests 可选 coverage=JaCoCo XML/按测试拆分的报告目录/@stored（用已导入库的覆盖率）与 shadow=true（建议集 vs 全量测试差异）；注意 runAllFallback 与 confidence：证据不足时不要跳过全量测试。
            结果自带 graph 状态块（stale/coverage/edgesByTier）与 tier（EXACT/INFERRED/HEURISTIC/NAME_ONLY）；
            默认输出预算 maxTokens=4000，被裁剪时看 budget.truncated/budget.next 再取，或改用 compact/detail=brief。详细用法见资源 codegraph://skill。图谱数据来自本地 SQLite，不访问网络。""";

    private final Path dbPath;

    public McpServerRunner(Path dbPath) {
        this.dbPath = dbPath.toAbsolutePath().normalize();
    }

    public void run() throws Exception {
        Database db = Database.open(dbPath);
        GraphStore store = new GraphStore(db);
        String dbDisplay = dbPath.toString().replace('\\', '/');
        GraphQueryService service = new GraphQueryService(store, dbDisplay);
        ChangeContextService changeService = new ChangeContextService(store, service, dbDisplay);
        FreshnessManager freshness = new FreshnessManager(store, dbPath);
        AnalysisService analysis = new AnalysisService(store, dbDisplay);

        if (store.getMeta("repo_root").isEmpty()) {
            log.warn("图谱库为空或尚未索引: {}。请先运行: codegraph index <repo> --db {}", dbPath, dbPath);
        } else {
            log.info("CodeGraph MCP 已加载图谱: repo={} db={}", store.getMeta("repo_root").orElse("?"), dbPath);
        }

        // 客户端关闭 stdin 后延迟退出，给在途响应留出刷出时间
        EofInputStream stdin = new EofInputStream(System.in, () -> {
            Thread t = new Thread(() -> {
                try {
                    Thread.sleep(700);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                System.exit(0);
            }, "codegraph-eof-exit");
            t.setDaemon(true);
            t.start();
        });

        InputStream guarded = new UnknownToolGuardInputStream(stdin, TOOL_NAMES, System.out);
        StdioServerTransportProvider transport = new StdioServerTransportProvider(McpJsonDefaults.getMapper(), guarded, System.out);

        McpSyncServer server = McpServer.sync(transport)
                .serverInfo("codegraph-mcp", VERSION)
                .instructions(INSTRUCTIONS)
                .capabilities(ServerCapabilities.builder()
                        .tools(false)
                        .resources(false, false)
                        .build())
                .tools(List.of(
                        exploreTool(service, freshness),
                        callersTool(service, freshness),
                        impactTool(service, freshness),
                        affectedTestsTool(service, freshness),
                        changeContextTool(changeService, freshness),
                        indexStatusTool(freshness),
                        syncTool(freshness),
                        overviewTool(analysis, freshness)))
                .resources(List.of(skillResource()))
                .build();

        log.info("CodeGraph MCP server {} 已启动（stdio），db={}", VERSION, dbPath);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                db.close();
            } catch (Exception ignored) {
                // 进程退出阶段，忽略关闭异常
            }
        }, "codegraph-shutdown"));
        new CountDownLatch(1).await();
    }

    // ------------------------------------------------------------------ 工具定义

    private SyncToolSpecification exploreTool(GraphQueryService service, FreshnessManager freshness) {
        Map<String, Object> schema = Json.obj(
                "type", "object",
                "properties", Json.obj(
                        "query", Json.obj("type", "string", "description", "关键字/符号名（带英文标识符）"),
                        "mode", Json.obj("type", "string", "enum", List.of("auto", "symbol", "flow", "area", "fts", "docs"), "default", "auto",
                                "description", "auto=符号+上下文包/symbol=仅匹配/flow=调用链/area=包概览"),
                        "limit", Json.obj("type", "integer", "minimum", 1, "maximum", 50, "default", 8, "description", "上限，默认 8"),
                        "includeSource", Json.obj("type", "boolean", "default", true, "description", "返回源码"),
                        "detail", Json.obj("type", "string", "enum", List.of("brief", "normal", "full"), "default", "normal",
                                "description", "brief 无源码/full 含 javadoc"),
                        "compact", Json.obj("type", "boolean", "default", false, "description", "精简输出"),
                        "maxTokens", Json.obj("type", "integer", "minimum", 100, "maximum", 100000, "default", DEFAULT_MAX_TOKENS,
                                "description", "token 预算，默认 4000")),
                "required", List.of("query"),
                "additionalProperties", false);
        Tool tool = Tool.builder("explore", schema)
                .description("入口工具：按关键字/符号检索，mode=auto 返回源码+调用链+影响+测试，mode=fts 用 FTS5 全文检索（含 Javadoc），mode=docs 检索 Javadoc/Markdown/ADR 文档；先拿 symbol key 再用其他工具。")
                .build();
        return SyncToolSpecification.builder().tool(tool).callHandler((exchange, request) -> {
            try {
                autoCatchUp(freshness);
                ToolArgs a = new ToolArgs(request.arguments());
                return ok(service.explore(a.requireString("query"), a.intValue("limit", 8), a.boolValue("includeSource", true),
                        a.stringValue("detail", "normal"), a.stringValue("mode", "auto"),
                        a.intValue("maxTokens", DEFAULT_MAX_TOKENS), a.boolValue("compact", false)));
            } catch (IllegalArgumentException e) {
                return error(e.getMessage());
            } catch (Exception e) {
                log.error("explore 执行失败", e);
                return error("explore 执行失败: " + e.getMessage());
            }
        }).build();
    }

    private SyncToolSpecification callersTool(GraphQueryService service, FreshnessManager freshness) {
        Map<String, Object> schema = symbolSchema(3, 1, 50, "调用链深度，默认 1");
        Tool tool = Tool.builder("callers", schema)
                .description("反向调用：谁调用了它（含调用点与 tier）；问「谁在用 X / 改动波及哪些调用方」时用。")
                .build();
        return SyncToolSpecification.builder().tool(tool).callHandler((exchange, request) -> {
            try {
                autoCatchUp(freshness);
                ToolArgs a = new ToolArgs(request.arguments());
                return ok(service.callers(a.requireString("symbol"), a.intValue("depth", 1), a.intValue("limit", 50),
                        a.intValue("maxTokens", DEFAULT_MAX_TOKENS), a.boolValue("compact", false),
                        a.boolValue("includeImplementations", true)));
            } catch (IllegalArgumentException e) {
                return error(e.getMessage());
            } catch (Exception e) {
                log.error("callers 执行失败", e);
                return error("callers 执行失败: " + e.getMessage());
            }
        }).build();
    }

    private SyncToolSpecification impactTool(GraphQueryService service, FreshnessManager freshness) {
        Map<String, Object> schema = symbolSchema(6, 3, 100, "影响面深度，默认 3");
        Tool tool = Tool.builder("impact", schema)
                .description("改动影响面：沿调用/继承/类型依赖反向遍历；评估改 X 的风险与波及面时用（比 callers 更宽）。")
                .build();
        return SyncToolSpecification.builder().tool(tool).callHandler((exchange, request) -> {
            try {
                autoCatchUp(freshness);
                ToolArgs a = new ToolArgs(request.arguments());
                return ok(service.impact(a.requireString("symbol"), a.intValue("depth", 3), a.intValue("limit", 100),
                        a.intValue("maxTokens", DEFAULT_MAX_TOKENS), a.boolValue("compact", false),
                        a.boolValue("includeImplementations", true)));
            } catch (IllegalArgumentException e) {
                return error(e.getMessage());
            } catch (Exception e) {
                log.error("impact 执行失败", e);
                return error("impact 执行失败: " + e.getMessage());
            }
        }).build();
    }

    private SyncToolSpecification affectedTestsTool(GraphQueryService service, FreshnessManager freshness) {
        Map<String, Object> schema = Json.obj(
                "type", "object",
                "properties", Json.obj(
                        "symbol", Json.obj("type", "string", "description", "Class#m / Class.m / 全限定名 / 唯一简单名"),
                        "depth", Json.obj("type", "integer", "minimum", 1, "maximum", 8, "default", 4, "description", "影响面深度，默认 4"),
                        "limit", Json.obj("type", "integer", "minimum", 1, "maximum", 300, "default", 100, "description", "上限，默认 100"),
                        "includeImplementations", Json.obj("type", "boolean", "default", true,
                                "description", "沿接口→实现分发边扩展（默认 true）"),
                        "coverage", Json.obj("type", "string",
                                "description", "JaCoCo XML/per-test 报告目录/@stored；不传=纯静态"),
                        "shadow", Json.obj("type", "boolean", "default", false, "description", "附建议集 vs 全量测试差异"),
                        "compact", Json.obj("type", "boolean", "default", false, "description", "精简输出"),
                        "maxTokens", Json.obj("type", "integer", "minimum", 100, "maximum", 100000, "default", DEFAULT_MAX_TOKENS,
                                "description", "token 预算，默认 4000")),
                "required", List.of("symbol"),
                "additionalProperties", false);
        Tool tool = Tool.builder("affected-tests", schema)
                .description("静态可达+可选 JaCoCo 覆盖率的受影响测试（每条带 risk/reason=static|coverage|both/why/via/evidence），含 confidence/runAllFallback/caveat；选回归测试时用，shadow=true 对照全量。")
                .build();
        return SyncToolSpecification.builder().tool(tool).callHandler((exchange, request) -> {
            try {
                autoCatchUp(freshness);
                ToolArgs a = new ToolArgs(request.arguments());
                // v0.8.36：显式空白 coverage 此前被 String.valueOf().trim() 变成 ""，而 "" 在 CoverageLoader 里
                // 表示「读取库内已导入覆盖率（@stored）」，静默改变语义；CLI --coverage=/REST ?coverage= 均已报空值错误
                String coverage = a.nonBlankOrNull("coverage", "不传=纯静态；可传 @stored 或报告路径/目录");
                return ok(service.affectedTests(a.requireString("symbol"), a.intValue("depth", 4), a.intValue("limit", 100),
                        a.intValue("maxTokens", DEFAULT_MAX_TOKENS), a.boolValue("compact", false),
                        a.boolValue("includeImplementations", true), coverage, a.boolValue("shadow", false)));
            } catch (IllegalArgumentException e) {
                return error(e.getMessage());
            } catch (Exception e) {
                log.error("affected-tests 执行失败", e);
                return error("affected-tests 执行失败: " + e.getMessage());
            }
        }).build();
    }

    private SyncToolSpecification changeContextTool(ChangeContextService changeService, FreshnessManager freshness) {
        Map<String, Object> schema = Json.obj(
                "type", "object",
                "properties", Json.obj(
                        "base", Json.obj("type", "string", "description", "git 基准 ref；缺省对比工作区与 HEAD"),
                        "head", Json.obj("type", "string", "description", "git 目标 ref；默认 HEAD，仅 base 非空时生效"),
                        "files", Json.obj("type", "array", "items", Json.obj("type", "string"),
                                "description", "改动文件（相对仓库根；给出时忽略 git diff）"),
                        "format", Json.obj("type", "string", "enum", List.of("json", "markdown"), "default", "json",
                                "description", "markdown 时附带报告文本"),
                        "compact", Json.obj("type", "boolean", "default", false, "description", "精简输出"),
                        "maxTokens", Json.obj("type", "integer", "minimum", 100, "maximum", 100000, "default", DEFAULT_MAX_TOKENS,
                                "description", "token 预算，默认 4000")),
                "additionalProperties", false);
        Tool tool = Tool.builder("change-context", schema)
                .description("git 改动上下文：改动文件→变更符号→影响→测试→最小阅读集→风险分级；base 缺省看工作区，files 指定文件。")
                .build();
        return SyncToolSpecification.builder().tool(tool).callHandler((exchange, request) -> {
            try {
                autoCatchUp(freshness);
                ToolArgs a = new ToolArgs(request.arguments());
                String format = a.stringValue("format", "json");
                // v0.8.36：base/head 显式空白与 files 显式空数组此前静默退回缺省（git 工作区模式），与 CLI/REST 空值口径不一致
                return ok(changeService.changeContext(a.nonBlankOr("base", ""), a.nonBlankOr("head", ""),
                        a.nonEmptyListWhenPresent("files"),
                        a.intValue("maxTokens", DEFAULT_MAX_TOKENS), a.boolValue("compact", false), "markdown".equalsIgnoreCase(format)));
            } catch (IllegalArgumentException e) {
                return error(e.getMessage());
            } catch (Exception e) {
                log.error("change-context 执行失败", e);
                return error("change-context 执行失败: " + e.getMessage());
            }
        }).build();
    }


    /** 查询前轻量 catch-up（P0-5）：冷却期外才检查；失败只记日志，继续用现有图谱回答。 */
    private static void autoCatchUp(FreshnessManager freshness) {
        try {
            Map<String, Object> r = freshness.catchUp(false);
            if (Boolean.TRUE.equals(r.get("synced"))) {
                log.info("查询前自动同步完成: filesIndexed={} filesRemoved={} durationMs={}",
                        r.get("filesIndexed"), r.get("filesRemoved"), r.get("durationMs"));
            }
        } catch (Exception e) {
            log.warn("查询前自动同步失败（继续使用现有图谱）: {}", e.getMessage());
        }
    }

    private SyncToolSpecification overviewTool(AnalysisService analysis, FreshnessManager freshness) {
        Map<String, Object> schema = Json.obj(
                "type", "object",
                "properties", Json.obj(
                        "limit", Json.obj("type", "integer", "minimum", 1, "maximum", 50, "default", 10,
                                "description", "各列表（包/路由/组件/实体/环/热点）上限，默认 10")),
                "additionalProperties", false);
        Tool tool = Tool.builder("overview", schema)
                .description("仓库全景：规模/覆盖率/构建模块/包分布/Spring 路由与组件/JPA 实体/依赖环/死代码/热点复杂度；首次接触仓库或做架构评估时先用它。")
                .build();
        return SyncToolSpecification.builder().tool(tool).callHandler((exchange, request) -> {
            try {
                autoCatchUp(freshness);
                ToolArgs a = new ToolArgs(request.arguments());
                return ok(analysis.overview(a.intValue("limit", 10)));
            } catch (IllegalArgumentException e) {
                return error(e.getMessage());
            } catch (Exception e) {
                log.error("overview 执行失败", e);
                return error("overview 执行失败: " + e.getMessage());
            }
        }).build();
    }

    private SyncToolSpecification indexStatusTool(FreshnessManager freshness) {
        Map<String, Object> schema = Json.obj(
                "type", "object",
                "properties", Json.obj(
                        "sync", Json.obj("type", "boolean", "default", false, "description", "true 时先增量同步再返回状态")),
                "additionalProperties", false);
        Tool tool = Tool.builder("index-status", schema)
                .description("图谱新鲜度与健康：stale、待同步改动、git 状态、覆盖率、索引锁与 journal_mode；不确定图谱是否过期时先看它。")
                .build();
        return SyncToolSpecification.builder().tool(tool).callHandler((exchange, request) -> {
            try {
                ToolArgs a = new ToolArgs(request.arguments());
                if (a.boolValue("sync", false)) {
                    freshness.catchUp(true);
                }
                return ok(freshness.status());
            } catch (Exception e) {
                log.error("index-status 执行失败", e);
                return error("index-status 执行失败: " + e.getMessage());
            }
        }).build();
    }

    private SyncToolSpecification syncTool(FreshnessManager freshness) {
        Map<String, Object> schema = Json.obj(
                "type", "object",
                "properties", Json.obj(
                        "force", Json.obj("type", "boolean", "default", true, "description", "忽略冷却立即检查（默认 true）")),
                "additionalProperties", false);
        Tool tool = Tool.builder("sync", schema)
                .description("立即增量同步图谱（只重解析变化文件）；切分支/拉取/批量改动后用，查询前也会自动轻量同步。")
                .build();
        return SyncToolSpecification.builder().tool(tool).callHandler((exchange, request) -> {
            try {
                ToolArgs a = new ToolArgs(request.arguments());
                Map<String, Object> res = new java.util.LinkedHashMap<>(freshness.catchUp(a.boolValue("force", true)));
                res.put("stale", freshness.isStale());
                return ok(res);
            } catch (Exception e) {
                log.error("sync 执行失败", e);
                return error("sync 执行失败: " + e.getMessage());
            }
        }).build();
    }

    private static Map<String, Object> symbolSchema(int maxDepth, int defaultDepth, int defaultLimit, String depthDesc) {
        return Json.obj(
                "type", "object",
                "properties", Json.obj(
                        "symbol", Json.obj("type", "string", "description", "Class#m / Class.m / 全限定名 / 唯一简单名"),
                        "depth", Json.obj("type", "integer", "minimum", 1, "maximum", maxDepth, "default", defaultDepth, "description", depthDesc),
                        "limit", Json.obj("type", "integer", "minimum", 1, "maximum", 300, "default", defaultLimit, "description", "上限，默认 " + defaultLimit),
                        "includeImplementations", Json.obj("type", "boolean", "default", true,
                                "description", "沿接口→实现分发边扩展（默认 true；false 只看直接关系）"),
                        "compact", Json.obj("type", "boolean", "default", false, "description", "精简输出"),
                        "maxTokens", Json.obj("type", "integer", "minimum", 100, "maximum", 100000, "default", DEFAULT_MAX_TOKENS,
                                "description", "token 预算，默认 4000")),
                "required", List.of("symbol"),
                "additionalProperties", false);
    }

    // ------------------------------------------------------------------ 资源（Skills over MCP）

    private SyncResourceSpecification skillResource() {
        Resource resource = Resource.builder(SKILL_URI, "codegraph-skill")
                .description("CodeGraph 使用技能（Markdown）：工具选择、symbol 写法、预算/精简参数、tier 与覆盖率读法。")
                .mimeType("text/markdown")
                .build();
        return new SyncResourceSpecification(resource, (exchange, request) -> {
            String text = loadSkill();
            return new ReadResourceResult(List.of(new TextResourceContents(SKILL_URI, "text/markdown", text)));
        });
    }

    static String loadSkill() {
        try (InputStream in = McpServerRunner.class.getResourceAsStream(SKILL_CLASSPATH)) {
            if (in == null) {
                return "# CodeGraph 使用技能\n\n（技能文件缺失：classpath 中未找到 " + SKILL_CLASSPATH + "）\n";
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "# CodeGraph 使用技能\n\n（读取失败：" + e.getMessage() + "）\n";
        }
    }

    // ------------------------------------------------------------------ 结果封装

    private static CallToolResult ok(Map<String, Object> payload) {
        return CallToolResult.builder()
                .addTextContent(Json.pretty(payload))
                .isError(false)
                .build();
    }

    private static CallToolResult error(String message) {
        return CallToolResult.builder()
                .addTextContent(Json.pretty(Json.obj("error", message == null ? "unknown error" : message)))
                .isError(true)
                .build();
    }
}
