package com.codegraph.mcp;

import com.codegraph.indexer.ProjectIndexer;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ReadResourceRequest;
import io.modelcontextprotocol.spec.McpSchema.ReadResourceResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.TextResourceContents;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MCP 端到端测试：用 SDK 自带客户端以真实子进程 + stdio 拉起 server，
 * 验证 initialize / tools/list / tools/call（7 个工具）/ resources/list / resources/read / 查询前自动同步。
 */
class McpServerStdioTest {

    private static final Path FIXTURE = Path.of("fixtures", "shop").toAbsolutePath().normalize();

    @Test
    void servesToolsAndSkillResourceOverStdio() throws Exception {
        // 不用 @TempDir：服务端子进程在 EOF 后需要短暂时间退出并释放 graph.db，JUnit 的立即清理会失败
        Path tmp = Files.createTempDirectory("cg-mcp-test");
        Path repo = tmp.resolve("repo");
        copyDir(FIXTURE, repo, ".codegraph");
        Path db = tmp.resolve("graph.db");
        new ProjectIndexer().index(repo, db, false);

        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        String javaExe = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        ServerParameters params = ServerParameters.builder(javaExe)
                // 测试里把自动同步冷却设为 0，保证每次查询前都做轻量检查
                .args("-Dcodegraph.sync.cooldownMs=0", "-cp", classpath, "com.codegraph.Main", "mcp", "--db", db.toString())
                .build();

        StdioClientTransport transport = new StdioClientTransport(params, McpJsonDefaults.getMapper());
        StringBuilder stderr = new StringBuilder();
        transport.setStdErrorHandler(line -> stderr.append(line).append('\n'));

        try (McpSyncClient client = McpClient.sync(transport)
                .requestTimeout(Duration.ofSeconds(60))
                .initializationTimeout(Duration.ofSeconds(60))
                .build()) {
            if (!client.isInitialized()) {
                client.initialize();
            }
            assertNotNullWithStderr(client.getServerInfo(), stderr);

            // tools/list：8 个工具（4 查询 + change-context + index-status + sync + overview）
            Set<String> toolNames = client.listTools().tools().stream()
                    .map(t -> t.name()).collect(Collectors.toSet());
            assertTrue(toolNames.containsAll(Set.of("explore", "callers", "impact", "affected-tests",
                            "change-context", "index-status", "sync", "overview")),
                    "tools=" + toolNames + "\nstderr=" + stderr);

            // tools/call: callers
            CallToolResult callers = client.callTool(new CallToolRequest("callers", Map.of("symbol", "OrderService#placeOrder")));
            assertEquals(Boolean.FALSE, callers.isError(), "stderr=" + stderr);
            String callersText = ((TextContent) callers.content().get(0)).text();
            assertTrue(callersText.contains("com.acme.shop.web.OrderController#createOrder(String,double)"), callersText);

            // tools/call: callers 默认含接口分发扩展（查实现方法 → 经接口调用的调用方），关闭后不再扩展
            CallToolResult implCallers = client.callTool(new CallToolRequest("callers",
                    Map.of("symbol", "InMemoryOrderRepository#save", "compact", true)));
            assertEquals(Boolean.FALSE, implCallers.isError(), "stderr=" + stderr);
            String implCallersText = ((TextContent) implCallers.content().get(0)).text();
            assertTrue(implCallersText.contains("OrderService#placeOrder"), implCallersText);
            assertTrue(implCallersText.contains("\"includeImplementations\": true"), implCallersText);
            CallToolResult noImplCallers = client.callTool(new CallToolRequest("callers",
                    Map.of("symbol", "InMemoryOrderRepository#save", "compact", true, "includeImplementations", false)));
            assertEquals(Boolean.FALSE, noImplCallers.isError(), "stderr=" + stderr);
            String noImplText = ((TextContent) noImplCallers.content().get(0)).text();
            assertFalse(noImplText.contains("OrderService#placeOrder"), noImplText);
            assertTrue(noImplText.contains("\"includeImplementations\": false"), noImplText);

            // tools/call: overview（P1-4 仓库全景）
            CallToolResult overview = client.callTool(new CallToolRequest("overview", Map.of("limit", 5)));
            assertEquals(Boolean.FALSE, overview.isError(), "stderr=" + stderr);
            String overviewText = ((TextContent) overview.content().get(0)).text();
            assertTrue(overviewText.contains("\"scale\""), overviewText);
            assertTrue(overviewText.contains("\"framework\""), overviewText);
            assertTrue(overviewText.contains("\"quality\""), overviewText);

            // tools/call: impact
            CallToolResult impact = client.callTool(new CallToolRequest("impact", Map.of("symbol", "PricingCalculator", "depth", 2)));
            assertEquals(Boolean.FALSE, impact.isError());
            String impactText = ((TextContent) impact.content().get(0)).text();
            assertTrue(impactText.contains("com.acme.shop.service.OrderService#placeOrder(String,double)"), impactText);

            // tools/call: affected-tests（P0-4 增 risk/reason/via/caveat）
            CallToolResult affected = client.callTool(new CallToolRequest("affected-tests", Map.of("symbol", "PricingCalculator#calculate")));
            assertEquals(Boolean.FALSE, affected.isError());
            String affectedText = ((TextContent) affected.content().get(0)).text();
            assertTrue(affectedText.contains("shouldPlaceOrder"), affectedText);
            assertTrue(affectedText.contains("shouldCreateOrder"), affectedText);
            assertTrue(affectedText.contains("\"risk\""), affectedText);
            assertTrue(affectedText.contains("\"via\""), affectedText);
            assertTrue(affectedText.contains("\"caveat\""), affectedText);

            // tools/call: affected-tests + JaCoCo 覆盖率（聚合报告）+ shadow（P2）
            String covXml = Path.of("src", "test", "resources", "jacoco", "jacoco.xml").toAbsolutePath().normalize().toString();
            CallToolResult affectedCov = client.callTool(new CallToolRequest("affected-tests",
                    Map.of("symbol", "PricingCalculator#calculate", "coverage", covXml, "shadow", true)));
            assertEquals(Boolean.FALSE, affectedCov.isError(), "stderr=" + stderr);
            String covText = ((TextContent) affectedCov.content().get(0)).text();
            assertTrue(covText.contains("\"runAllFallback\": true"), covText);
            assertTrue(covText.contains("\"perTestAttribution\": false"), covText);
            assertTrue(covText.contains("\"basis\": \"static+aggregate-coverage\""), covText);
            assertTrue(covText.contains("\"shadow\""), covText);
            assertTrue(covText.contains("\"reason\": \"static\""), covText);
            assertTrue(covText.contains("\"evidence\""), covText);
            // 覆盖率路径不存在 → 工具级错误（可读信息）
            CallToolResult affectedBadCov = client.callTool(new CallToolRequest("affected-tests",
                    Map.of("symbol", "PricingCalculator#calculate", "coverage", "no-such-jacoco.xml")));
            assertEquals(Boolean.TRUE, affectedBadCov.isError(), "不存在的覆盖率文件应返回工具级错误");
            // 回归（v0.8.36）：显式空白 coverage 此前被当成 "" → 静默使用库内已导入覆盖率（@stored），与 CLI/REST 空值口径不一致
            CallToolResult affectedBlankCov = client.callTool(new CallToolRequest("affected-tests",
                    Map.of("symbol", "PricingCalculator#calculate", "coverage", "  ")));
            assertEquals(Boolean.TRUE, affectedBlankCov.isError(), "空白 coverage 应返回工具级错误");
            assertTrue(((TextContent) affectedBlankCov.content().get(0)).text().contains("参数 coverage 不能为空"),
                    ((TextContent) affectedBlankCov.content().get(0)).text());

            // tools/call: explore
            CallToolResult explore = client.callTool(new CallToolRequest("explore", Map.of("query", "placeOrder", "limit", 3, "includeSource", false)));
            assertEquals(Boolean.FALSE, explore.isError());
            String exploreText = ((TextContent) explore.content().get(0)).text();
            assertTrue(exploreText.contains("com.acme.shop.service.OrderService#placeOrder(String,double)"), exploreText);
            assertFalse(exploreText.contains("\"source\""), "includeSource=false 时不应返回源码");
            assertTrue(exploreText.contains("\"budget\""), "MCP 默认 4000 token 预算，应带 budget 块: " + exploreText);
            // P0-3：默认 auto 模式带 context pack 分段
            assertTrue(exploreText.contains("\"mode\": \"auto\""), exploreText);
            assertTrue(exploreText.contains("\"callPaths\""), exploreText);
            assertTrue(exploreText.contains("\"nextSteps\""), exploreText);

            // tools/list: 新参数已进入 schema（否则 additionalProperties=false 会拒绝调用）
            var exploreTool = client.listTools().tools().stream().filter(t -> t.name().equals("explore")).findFirst().orElseThrow();
            assertTrue(String.valueOf(exploreTool.inputSchema()).contains("mode"), String.valueOf(exploreTool.inputSchema()));
            var callersTool = client.listTools().tools().stream().filter(t -> t.name().equals("callers")).findFirst().orElseThrow();
            assertTrue(String.valueOf(callersTool.inputSchema()).contains("maxTokens"), String.valueOf(callersTool.inputSchema()));
            assertTrue(String.valueOf(callersTool.inputSchema()).contains("compact"), String.valueOf(callersTool.inputSchema()));
            assertTrue(String.valueOf(callersTool.inputSchema()).contains("includeImplementations"), String.valueOf(callersTool.inputSchema()));
            var changeTool = client.listTools().tools().stream().filter(t -> t.name().equals("change-context")).findFirst().orElseThrow();
            assertTrue(String.valueOf(changeTool.inputSchema()).contains("head"), String.valueOf(changeTool.inputSchema()));

            // tools/call: explore detail=brief（即使 includeSource=true 也不返回源码）
            CallToolResult brief = client.callTool(new CallToolRequest("explore", Map.of("query", "placeOrder", "limit", 3, "detail", "brief")));
            assertEquals(Boolean.FALSE, brief.isError());
            String briefText = ((TextContent) brief.content().get(0)).text();
            assertFalse(briefText.contains("\"source\""), "brief 不应返回源码");
            assertTrue(briefText.contains("\"graph\""), "结果应带 graph 状态块: " + briefText);

            // tools/call: explore mode=area / flow 可用
            CallToolResult area = client.callTool(new CallToolRequest("explore", Map.of("query", "com.acme.shop.service",
                    "mode", "area", "detail", "brief")));
            assertEquals(Boolean.FALSE, area.isError());
            String areaText = ((TextContent) area.content().get(0)).text();
            assertTrue(areaText.contains("\"area\""), areaText);
            assertTrue(areaText.contains("com.acme.shop.service"), areaText);

            // tools/call: 小预算 → 裁剪并给出 budget.truncated / omitted / next / returnedCount
            CallToolResult budgeted = client.callTool(new CallToolRequest("callers",
                    Map.of("symbol", "OrderRepository#save", "depth", 2, "maxTokens", 500)));
            assertEquals(Boolean.FALSE, budgeted.isError());
            String budgetText = ((TextContent) budgeted.content().get(0)).text();
            assertTrue(budgetText.contains("\"truncated\": true"), budgetText);
            assertTrue(budgetText.contains("\"returnedCount\""), budgetText);
            assertTrue(budgetText.contains("\"next\""), budgetText);
            assertTrue(budgetText.contains("\"omitted\""), budgetText);

            // tools/call: change-context（P0-4，files 模式）
            CallToolResult change = client.callTool(new CallToolRequest("change-context",
                    Map.of("files", List.of("src/main/java/com/acme/shop/service/PricingCalculator.java"), "head", "HEAD")));
            assertEquals(Boolean.FALSE, change.isError(), "stderr=" + stderr);
            String changeText = ((TextContent) change.content().get(0)).text();
            assertTrue(changeText.contains("PricingCalculator#calculate"), changeText);
            assertTrue(changeText.contains("\"minimalReadSet\""), changeText);
            assertTrue(changeText.contains("\"riskSummary\""), changeText);
            // 回归（v0.8.36）：base/head 显式空白与 files 显式空数组此前静默退回缺省（git 工作区模式）
            CallToolResult blankBase = client.callTool(new CallToolRequest("change-context", Map.of("base", "  ")));
            assertEquals(Boolean.TRUE, blankBase.isError(), "空白 base 应返回工具级错误");
            assertTrue(((TextContent) blankBase.content().get(0)).text().contains("参数 base 不能为空"),
                    ((TextContent) blankBase.content().get(0)).text());
            CallToolResult blankHead = client.callTool(new CallToolRequest("change-context", Map.of("head", "")));
            assertEquals(Boolean.TRUE, blankHead.isError(), "空 head 应返回工具级错误");
            assertTrue(((TextContent) blankHead.content().get(0)).text().contains("参数 head 不能为空"),
                    ((TextContent) blankHead.content().get(0)).text());
            CallToolResult blankFiles = client.callTool(new CallToolRequest("change-context", Map.of("files", List.of())));
            assertEquals(Boolean.TRUE, blankFiles.isError(), "空 files 数组应返回工具级错误");
            assertTrue(((TextContent) blankFiles.content().get(0)).text().contains("参数 files 不能为空"),
                    ((TextContent) blankFiles.content().get(0)).text());

            // tools/call: index-status（P0-5）
            CallToolResult status = client.callTool(new CallToolRequest("index-status", Map.of()));
            assertEquals(Boolean.FALSE, status.isError(), "stderr=" + stderr);
            String statusText = ((TextContent) status.content().get(0)).text();
            assertTrue(statusText.contains("\"journalMode\": \"wal\""), statusText);
            assertTrue(statusText.contains("\"stale\": false"), statusText);

            // P0-5：修改源码后不手动 index，第一次查询前自动增量同步并返回更新后的结果
            Path controller = repo.resolve("src/main/java/com/acme/shop/web/OrderController.java");
            String src = Files.readString(controller, StandardCharsets.UTF_8);
            String changed = src.replace("return service.placeOrder(customerId, amount);",
                    "service.find(\"warmup\");\n        return service.placeOrder(customerId, amount);");
            assertFalse(changed.equals(src), "夹具替换失败");
            Files.writeString(controller, changed, StandardCharsets.UTF_8);
            CallToolResult warm = client.callTool(new CallToolRequest("callers", Map.of("symbol", "OrderService#find")));
            assertEquals(Boolean.FALSE, warm.isError(), "stderr=" + stderr);
            String warmText = ((TextContent) warm.content().get(0)).text();
            assertTrue(warmText.contains("com.acme.shop.web.OrderController#createOrder(String,double)"),
                    "修改文件后应自动同步并包含新调用边: " + warmText);

            // tools/call: sync（显式增量同步）
            CallToolResult sync = client.callTool(new CallToolRequest("sync", Map.of()));
            assertEquals(Boolean.FALSE, sync.isError(), "stderr=" + stderr);
            String syncText = ((TextContent) sync.content().get(0)).text();
            assertTrue(syncText.contains("\"synced\""), syncText);
            assertTrue(syncText.contains("\"stale\": false"), syncText);

            // tools/call: 找不到符号 → 正常结果体里带 error/hint（非协议错误）
            CallToolResult missing = client.callTool(new CallToolRequest("callers", Map.of("symbol", "NoSuch#nope")));
            assertEquals(Boolean.FALSE, missing.isError());
            assertTrue(((TextContent) missing.content().get(0)).text().contains("未找到符号"));

            // tools/call: 缺少必需参数 → 输入 schema 校验失败，工具级错误
            CallToolResult invalid = client.callTool(new CallToolRequest("callers", Map.of()));
            assertEquals(Boolean.TRUE, invalid.isError(), "缺少 symbol 应触发参数校验错误");

            // resources：Skills over MCP
            Set<String> uris = client.listResources().resources().stream().map(r -> r.uri()).collect(Collectors.toSet());
            assertTrue(uris.contains("codegraph://skill"), "resources=" + uris);
            ReadResourceResult rr = client.readResource(new ReadResourceRequest("codegraph://skill"));
            String skill = ((TextResourceContents) rr.contents().get(0)).text();
            assertTrue(skill.contains("affected-tests") && skill.contains("explore"), skill.substring(0, Math.min(200, skill.length())));
            assertTrue(skill.contains("change-context"), "技能文档应覆盖 change-context: " + skill.substring(0, Math.min(300, skill.length())));
        }
        String err = stderr.toString();
        assertFalse(err.contains("Exception"), "server stderr:\n" + err);
        // 自动同步日志应出现在 stderr（stdout 只留给 JSON-RPC）
        assertTrue(err.contains("自动同步") || err.contains("CodeGraph MCP"), err);

        // 等服务端子进程收到 EOF 后自行退出并释放文件句柄，再做尽力清理
        Thread.sleep(2000);
        try (var walk = Files.walk(tmp)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (Exception ignored) {
                    // 临时目录，清理失败可忽略
                }
            });
        }
    }

    private static void copyDir(Path from, Path to, String... skipNames) throws IOException {
        Set<String> skip = Set.of(skipNames);
        try (Stream<Path> walk = Files.walk(from)) {
            for (Path p : walk.toList()) {
                Path rel = from.relativize(p);
                boolean skipped = false;
                for (int i = 0; i < rel.getNameCount(); i++) {
                    if (skip.contains(rel.getName(i).toString())) {
                        skipped = true;
                        break;
                    }
                }
                if (skipped) {
                    continue;
                }
                Path target = to.resolve(rel.toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void assertNotNullWithStderr(Object o, StringBuilder stderr) {
        assertTrue(o != null, "server 未完成初始化，stderr:\n" + stderr);
    }
}
