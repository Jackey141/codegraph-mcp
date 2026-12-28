# CodeGraph 架构与质量报告

- 仓库：`F:/WWProJect/临时产物/scratch/qa-cli`
- 图谱库：`F:/WWProJect/临时产物/scratch/qa-cli/.codegraph/graph.db`
- 索引时间：2026-12-27T21:40:20+08:00；解析模式：auto；schema v4
- 报告生成：2026-12-27T21:40:33+08:00（CodeGraph 静态分析，启发式口径，非运行时证明）

## 1. 规模与覆盖率

| 指标 | 数值 |
|---|---:|
| 文件 | 10（测试 2）|
| 符号 | 44 |
| 边 | 53 |
| EXACT 占比 | 1.0 |
| 未解析引用 | 2 |
| 边分布（tier） | {EXACT=53} |
| 边分布（resolver） | {symbol-solver=53} |

## 2. 构建模块

（未发现 pom.xml / build.gradle 构建文件）

## 3. 包分布（Top）

| 包 | 类型数 |
|---|---:|
| `com.acme.shop.service` | 4 |
| `com.acme.shop.repo` | 2 |
| `com.acme.shop.web` | 2 |
| `com.acme.shop.model` | 1 |
| `com.acme.shop.util` | 1 |

## 4. 框架语义（Spring / JPA 注解）

### 4.1 HTTP 路由（0）

（未发现 @RestController/@Controller + 映射注解）

### 4.2 组件与注入（0）

（未发现 Spring 组件注解）

### 4.3 JPA 实体（0）

（未发现 @Entity/@Embeddable/@MappedSuperclass）

## 5. 依赖环与死代码

- 调用环（SCC）：0 个；类型依赖环：0 个
- 死代码候选：非 public 0 个；public 3 个（public 默认不展开；启发式口径，见 dead-code 说明）

## 6. 热点与复杂度

| 热点方法 | fanIn | fanOut | 复杂度 | 行数 | 分数 |
|---|---:|---:|---:|---:|---:|
| `com.acme.shop.service.OrderService#<init>(OrderRepository,PricingCalculator,NotificationSender)` | 3 | 0 | 1 | 5 | 3.0 |
| `com.acme.shop.model.Order#getId()` | 2 | 0 | 1 | 3 | 2.0 |
| `com.acme.shop.service.OrderService#find(String)` | 2 | 1 | 1 | 3 | 2.0 |
| `com.acme.shop.service.OrderService#placeOrder(String,double)` | 2 | 6 | 1 | 8 | 2.0 |
| `com.acme.shop.model.Order#<init>(String,String,double)` | 1 | 0 | 1 | 6 | 1.0 |
| `com.acme.shop.model.Order#getAmount()` | 1 | 0 | 1 | 3 | 1.0 |
| `com.acme.shop.model.Order#getStatus()` | 1 | 0 | 1 | 3 | 1.0 |
| `com.acme.shop.model.Order#setAmount(double)` | 1 | 0 | 1 | 3 | 1.0 |
| `com.acme.shop.repo.OrderRepository#findById(String)` | 1 | 0 | 0 | 1 | 1.0 |
| `com.acme.shop.repo.OrderRepository#save(Order)` | 1 | 0 | 0 | 1 | 1.0 |
| `com.acme.shop.service.NotificationSender#notifyCreated(Order)` | 1 | 1 | 1 | 3 | 1.0 |
| `com.acme.shop.service.PricingCalculator#calculate(Order)` | 1 | 1 | 1 | 3 | 1.0 |
| `com.acme.shop.util.Ids#nextId()` | 1 | 0 | 1 | 3 | 1.0 |
| `com.acme.shop.web.OrderController#<init>(OrderService)` | 1 | 0 | 1 | 3 | 1.0 |
| `com.acme.shop.web.OrderController#createOrder(String,double)` | 1 | 1 | 1 | 3 | 1.0 |
| `com.acme.shop.model.Order#getCustomerId()` | 0 | 0 | 1 | 3 | 0.0 |
| `com.acme.shop.model.Order#setStatus(String)` | 0 | 0 | 1 | 3 | 0.0 |
| `com.acme.shop.repo.InMemoryOrderRepository#findById(String)` | 0 | 0 | 1 | 4 | 0.0 |
| `com.acme.shop.repo.InMemoryOrderRepository#save(Order)` | 0 | 1 | 1 | 4 | 0.0 |
| `com.acme.shop.service.OrderServiceTest#shouldFindOrder()` | 0 | 5 | 1 | 5 | 0.0 |

复杂度摘要：方法数 22，均值 1.0，最大 1，>10 的 0 个，>20 的 0 个

| 最复杂方法 | 复杂度 | 行数 | 位置 |
|---|---:|---:|---|
| `com.acme.shop.model.Order#<init>(String,String,double)` | 1 | 6 | src/main/java/com/acme/shop/model/Order.java:10 |
| `com.acme.shop.model.Order#getAmount()` | 1 | 3 | src/main/java/com/acme/shop/model/Order.java:25 |
| `com.acme.shop.model.Order#getCustomerId()` | 1 | 3 | src/main/java/com/acme/shop/model/Order.java:21 |
| `com.acme.shop.model.Order#getId()` | 1 | 3 | src/main/java/com/acme/shop/model/Order.java:17 |
| `com.acme.shop.model.Order#getStatus()` | 1 | 3 | src/main/java/com/acme/shop/model/Order.java:33 |
| `com.acme.shop.model.Order#setAmount(double)` | 1 | 3 | src/main/java/com/acme/shop/model/Order.java:29 |
| `com.acme.shop.model.Order#setStatus(String)` | 1 | 3 | src/main/java/com/acme/shop/model/Order.java:37 |
| `com.acme.shop.repo.InMemoryOrderRepository#findById(String)` | 1 | 4 | src/main/java/com/acme/shop/repo/InMemoryOrderRepository.java:17 |
| `com.acme.shop.repo.InMemoryOrderRepository#save(Order)` | 1 | 4 | src/main/java/com/acme/shop/repo/InMemoryOrderRepository.java:12 |
| `com.acme.shop.service.NotificationSender#notifyCreated(Order)` | 1 | 3 | src/main/java/com/acme/shop/service/NotificationSender.java:7 |

## 7. 检查

| 检查项 | 实际值 | 要求 | 结果 |
|---|---:|---|---|
| callsCycles | 0 | <= 3 | 通过 |
| typeCycles | 0 | <= 3 | 通过 |
| exactRatio | 1.0 | >= 0.8 | 通过 |
| unresolvedRefs | 2 | <= 100 | 通过 |
| maxComplexity | 1 | <= 25 | 通过 |

总体：通过
