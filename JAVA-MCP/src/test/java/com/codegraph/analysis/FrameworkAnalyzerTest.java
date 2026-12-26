package com.codegraph.analysis;

import com.codegraph.graph.Database;
import com.codegraph.graph.GraphStore;
import com.codegraph.indexer.ProjectIndexer;
import com.codegraph.model.IndexResult;
import com.codegraph.model.Symbol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1-3 框架语义：Spring 路由/组件注入、JPA 实体/仓库（纯注解静态事实，不依赖真实框架 jar）。
 */
class FrameworkAnalyzerTest {

    @TempDir
    Path tmp;

    private Path writeRepo() throws IOException {
        Path repo = tmp.resolve("framework-mini");
        write(repo, "src/demo/core/Order.java", """
                package demo.core;

                import jakarta.persistence.Entity;
                import jakarta.persistence.Id;
                import jakarta.persistence.Table;

                @Entity
                @Table(name = "orders")
                public class Order {
                    @Id
                    private Long id;
                    private String status;

                    public Long getId() { return id; }
                }
                """);
        write(repo, "src/demo/core/ProductCategory.java", """
                package demo.core;

                import jakarta.persistence.Entity;
                import jakarta.persistence.Id;

                @Entity
                public class ProductCategory {
                    @Id
                    private Long id;
                }
                """);
        write(repo, "src/demo/core/OrderRepository.java", """
                package demo.core;

                import org.springframework.stereotype.Repository;

                @Repository
                public interface OrderRepository {
                    Order findOne(Long id);
                }
                """);
        write(repo, "src/demo/core/OrderService.java", """
                package demo.core;

                import org.springframework.beans.factory.annotation.Autowired;
                import org.springframework.stereotype.Service;

                @Service
                public class OrderService {
                    @Autowired
                    private OrderRepository repository;

                    public Order load(Long id) {
                        return repository.findOne(id);
                    }
                }
                """);
        write(repo, "src/demo/api/OrderController.java", """
                package demo.api;

                import demo.core.Order;
                import demo.core.OrderService;
                import org.springframework.beans.factory.annotation.Autowired;
                import org.springframework.web.bind.annotation.*;

                @RestController
                @RequestMapping("/api/orders")
                public class OrderController {
                    @Autowired
                    private OrderService service;

                    @GetMapping("/{id}")
                    public Order get(@PathVariable Long id) {
                        return service.load(id);
                    }

                    @PostMapping
                    public Order create(@RequestBody Order o) {
                        return o;
                    }

                    @RequestMapping(value = "/health", method = RequestMethod.GET)
                    public String health() {
                        return "ok";
                    }
                }
                """);
        return repo;
    }

    @Test
    void extractsRoutesComponentsEntitiesAndRepositories() throws Exception {
        Path repo = writeRepo();
        Path db = tmp.resolve("framework.db");
        IndexResult r = new ProjectIndexer().index(repo, db, false);
        assertEquals(0, r.parseFailures());

        try (Database d = Database.open(db)) {
            GraphStore store = new GraphStore(d);

            // 注解已落表
            List<Symbol> entities = store.findSymbolsByAnnotation("Entity");
            assertEquals(2, entities.size(), entities.toString());

            Map<String, Object> fw = FrameworkAnalyzer.analyze(store, 50);
            Map<?, ?> counts = (Map<?, ?>) fw.get("counts");
            assertEquals(3, counts.get("routes"), fw.toString());
            assertEquals(3, counts.get("components"), fw.toString());
            assertEquals(2, counts.get("entities"), fw.toString());
            assertEquals(1, counts.get("repositories"), fw.toString());

            // 路由：类前缀 + 方法路径；无参 @PostMapping 用类前缀；@RequestMapping(method=GET) 解析 HTTP 方法
            List<?> routes = (List<?>) fw.get("routes");
            assertRoute(routes, "GET", "/api/orders/{id}", "demo.api.OrderController#get(Long)");
            assertRoute(routes, "POST", "/api/orders", "demo.api.OrderController#create(Order)");
            assertRoute(routes, "GET", "/api/orders/health", "demo.api.OrderController#health()");

            // 组件与 @Autowired 字段依赖
            List<?> comps = (List<?>) fw.get("components");
            Map<?, ?> controller = find(comps, "key", "demo.api.OrderController");
            assertEquals("RestController", controller.get("stereotype"));
            List<?> deps = (List<?>) controller.get("dependencies");
            assertEquals(1, deps.size(), deps.toString());
            assertEquals("service", ((Map<?, ?>) deps.get(0)).get("field"));
            assertEquals("OrderService", ((Map<?, ?>) deps.get(0)).get("type"));
            Map<?, ?> service = find(comps, "key", "demo.core.OrderService");
            assertEquals("Service", service.get("stereotype"));
            assertEquals("OrderRepository", ((Map<?, ?>) ((List<?>) service.get("dependencies")).get(0)).get("type"));

            // JPA 实体：@Table(name=...) 与默认蛇形表名、@Id 字段
            List<?> ents = (List<?>) fw.get("entities");
            Map<?, ?> order = find(ents, "key", "demo.core.Order");
            assertEquals("orders", order.get("table"));
            assertEquals(List.of("id"), order.get("idFields"));
            Map<?, ?> category = find(ents, "key", "demo.core.ProductCategory");
            assertEquals("product_category", category.get("table"));

            // Spring Data 仓库：@Repository 接口
            List<?> repos = (List<?>) fw.get("repositories");
            Map<?, ?> repoRow = find(repos, "key", "demo.core.OrderRepository");
            assertEquals("interface", repoRow.get("kind"));

            // overview / report 中带框架段与路由计数
            AnalysisService analysis = new AnalysisService(store, db.toString());
            Map<String, Object> ov = analysis.overview(10);
            assertTrue(ov.containsKey("framework"), ov.toString());
            @SuppressWarnings("unchecked")
            Map<String, Object> ovFw = (Map<String, Object>) ov.get("framework");
            assertEquals(3, ((Map<?, ?>) ovFw.get("counts")).get("routes"));
        }
    }

    private static void assertRoute(List<?> routes, String method, String path, String handler) {
        Map<?, ?> row = routes.stream().map(o -> (Map<?, ?>) o)
                .filter(m -> method.equals(m.get("httpMethod")) && path.equals(m.get("path")))
                .findFirst().orElse(null);
        assertNotNull(row, "缺少路由 " + method + " " + path + "；实际: " + routes);
        assertEquals(handler, row.get("handler"));
    }

    private static Map<?, ?> find(List<?> rows, String key, String value) {
        Map<?, ?> row = rows.stream().map(o -> (Map<?, ?>) o)
                .filter(m -> value.equals(m.get(key))).findFirst().orElse(null);
        assertNotNull(row, "未找到 " + key + "=" + value + "；实际: " + rows);
        return row;
    }

    private static void write(Path root, String rel, String content) throws IOException {
        Path f = root.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content, StandardCharsets.UTF_8);
    }
}
