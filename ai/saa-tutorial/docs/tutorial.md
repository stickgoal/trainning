# 实战 Spring AI Alibaba：售后工单智能处理系统

用 Spring AI Alibaba（SAA）1.1.2.0 搭建一个**售后工单智能处理系统**：用户用自然语言提出诉求，智能体自动查订单、查物流、发起退款；大额退款转人工审批。

## 案例背景

售后场景是企业里最典型的 Agent 落地场景之一，理由很直接：

- **工具天然存在**：查订单、查物流、退款本就是既有微服务的接口，不需要新建
- **规则明确**：退款金额超过阈值必须人工审批，这是天然的 HITL（Human-in-the-Loop）切入点
- **效果可验证**：查得到、查不到、退款成功、需要审批，四种结果都很清晰

整个教程按特性递进，每个章节都能独立跑通。当前进度：

| 章节 | 特性 | 状态 |
|---|---|---|
| 1 | MCP Server / Client（工具接入） | ✅ 已完成并验证 |
| 2 | Chat Memory（会话记忆） | 待写 |
| 3 | Prompt 管理 | 待写 |
| 4 | 多智能体编排（Routing / Supervisor） | 待写 |
| 5 | Agent Skills（渐进式披露） | 待写 |
| 6 | 人机协同 HITL（人工审批） | 待写 |
| 7 | 可观测性（埋点与追踪） | 待写 |
| 附录 | 未在示例中展开的特性 | 待写 |

> 教程约定：**先把示例跑通，再讲原理**。每章的代码都是最终可运行版本，不是伪代码。

---

## 环境要求

| 组件 | 版本 | 说明 |
|---|---|---|
| JDK | 17+ | Spring Boot 3.5 的最低要求 |
| Maven | 3.9+ | 3.9.11 已验证 |
| Spring Boot | 3.5.15 | 父 POM 版本 |
| Spring AI | 1.1.2 | 由 `spring-ai-bom` 管理 |
| Spring AI Alibaba | 1.1.2.0 | 本教程的主角 |
| MCP SDK | 0.17.0 | 由 `spring-ai-starter-mcp-*` 传递引入，无需关心 |

关于 LLM：第 1 章**完全不需要模型**，用 JSON-RPC 直接调用工具即可验证。等讲到智能体章节再接入模型（DashScope / OpenAI 兼容端点）。

---

## 项目结构

```
saa-tutorial
├── pom.xml
└── src/main
    ├── java/com/example/ticket
    │   ├── TicketApplication.java          # AI 应用（MCP 客户端），端口 8080
    │   ├── domain/                          # 领域模型
    │   │   ├── Order.java
    │   │   ├── Logistics.java
    │   │   └── RefundResult.java
    │   ├── service
    │   │   └── OrderService.java            # 业务逻辑，普通 Service
    │   ├── mcp
    │   │   ├── McpServerApp.java            # MCP Server，端口 8081
    │   │   └── OrderTools.java              # 业务方法 → MCP 工具的声明
    │   ├── config
    │   │   └── ToolProviderConfig.java      # 把 @Tool 注册为工具集合
    │   └── controller
    │       └── McpToolsController.java      # 查看客户端拿到了哪些工具
    └── resources
        ├── application.yml                  # AI 应用配置（MCP 客户端）
        └── application-mcp-server.yml      # MCP Server 配置
```

设计上刻意分成**两个进程**：`McpServerApp`（8081）代表"提供业务能力的微服务"，`TicketApplication`（8080）代表"使用这些能力的 AI 应用"。这与企业真实形态一致——业务服务不该知道 AI 的存在。

---

# 第 1 章 MCP：把业务接口变成智能体可用的工具

## 1.1 概念

**MCP（Model Context Protocol）** 是一个开放协议，解决的是"大模型如何安全、标准地调用外部能力"。它定义了三个角色：

- **Host**：承载大模型的应用（这里是我们的 AI 应用）
- **Client**：Host 内与某个 MCP Server 建立连接的组件
- **Server**：提供工具（Tool）的服务

一个 MCP Server 可以暴露三类能力：

| 能力 | 含义 | 本项目是否用到 |
|---|---|---|
| **Tool** | 可被模型调用的函数，有参数有返回值 | ✅ 本章核心 |
| Resource | 可读取的数据（类似 GET 资源） | 后续可选 |
| Prompt | 可复用的提示词模板 | 第 3 章会用到 |

MCP 带来的直接好处：**业务服务完全不需要知道 AI 的存在**。业务团队照常写 Service，只是在 Service 上加几个 `@Tool` 注解；AI 团队通过协议发现和调用这些工具，双方只通过契约耦合。

## 1.2 依赖

```xml
<!-- MCP Server：把本地方法暴露成 MCP 服务 -->
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-mcp-server-webmvc</artifactId>
</dependency>

<!-- MCP Client：接入远程 MCP Server -->
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-mcp-client</artifactId>
</dependency>
```

两个 starter 的版本由 `spring-ai-bom` 统一管理，**不要自己写版本号**：

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.springframework.ai</groupId>
            <artifactId>spring-ai-bom</artifactId>
            <version>1.1.2</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

## 1.3 业务代码

先写普通业务，不掺任何 AI 概念。

**`domain/RefundResult.java`**

```java
public record RefundResult(
        String orderNo, BigDecimal amount, String result, String message) {

    public boolean needApproval() {
        return "NEED_APPROVAL".equals(result);
    }
}
```

**`service/OrderService.java`**（节选）

```java
@Service
public class OrderService {

    /** 退款审批阈值：超过此金额需人工审批。 */
    public static final BigDecimal APPROVAL_THRESHOLD = new BigDecimal("1000");

    public Order queryOrder(String orderNo) {
        return orders.get(orderNo);
    }

    public Logistics queryLogistics(String orderNo) {
        // ... 省略
    }

    /**
     * 申请退款。这里是「业务规则」所在：
     * 金额超过阈值时返回 NEED_APPROVAL，后续教程中该分支会接上人工审批节点。
     */
    public RefundResult applyRefund(String orderNo, BigDecimal amount, String reason) {
        Order order = orders.get(orderNo);
        if (order == null) {
            return new RefundResult(orderNo, amount, "FAILED", "订单不存在");
        }
        if (amount.compareTo(order.amount()) > 0) {
            return new RefundResult(orderNo, amount, "FAILED", "退款金额超过订单金额 " + order.amount());
        }
        if (amount.compareTo(APPROVAL_THRESHOLD) > 0) {
            return new RefundResult(orderNo, amount, "NEED_APPROVAL",
                    "退款金额 " + amount + " 超过审批阈值 " + APPROVAL_THRESHOLD + "，需人工审批。原因：" + reason);
        }
        return new RefundResult(orderNo, amount, "SUCCESS", "退款成功：" + amount);
    }
}
```

为了让示例自包含，这里用内存 `Map` 模拟数据库，存了两条演示数据：

| 订单号 | 金额 | 状态 | 用途 |
|---|---|---|---|
| `SO20241001001` | 99.00 | DELIVERED | 小额退款，可直接成功 |
| `SO20241001002` | 3000.00 | SHIPPED | 大额退款，触发人工审批 |

## 1.4 暴露为 MCP 工具

**`mcp/OrderTools.java`** —— MCP Server 与业务代码的边界就在这个类。

```java
@Component
public class OrderTools {

    private final OrderService orderService;

    public OrderTools(OrderService orderService) {
        this.orderService = orderService;
    }

    @Tool(description = "根据订单号查询订单详情，包括客户、金额和订单状态。当用户询问订单信息、订单金额或订单状态时使用。")
    public Order queryOrder(
            @ToolParam(description = "订单号，形如 SO20241001001") String orderNo) {
        return orderService.queryOrder(orderNo);
    }

    @Tool(description = "根据订单号查询物流轨迹和承运商。当用户询问快递、物流、发货、签收进度时使用。")
    public Logistics queryLogistics(
            @ToolParam(description = "订单号，形如 SO20241001001") String orderNo) {
        return orderService.queryLogistics(orderNo);
    }

    @Tool(description = "对指定订单申请退款。注意：退款金额超过 1000 元时不会直接成功，而是返回需要人工审批的结果。只有在用户明确要求退款，且已经查询过订单金额之后，才调用此工具。")
    public RefundResult applyRefund(
            @ToolParam(description = "要退款的订单号") String orderNo,
            @ToolParam(description = "退款金额，必须是数字，例如 99.00") BigDecimal amount,
            @ToolParam(description = "退款原因，例如「商品与描述不符」") String reason) {
        return orderService.applyRefund(orderNo, amount, reason);
    }
}
```

**`description` 是本节最重要的东西。** 模型判断"要不要调这个工具""参数怎么填"，唯一依据就是这段文字。写不好，工具就调不对——这是接入 LLM 后最常见的返工点。写法上建议包含三要素：做什么 + 什么时候用 + 注意事项（见上面 `applyRefund` 的描述）。

另外注意方法体只有一行转发：**工具类只做"声明"，不含业务逻辑**。业务逻辑永远留在 `OrderService` 里。

**`config/ToolProviderConfig.java`** —— 把工具注册进容器。

```java
@Configuration(proxyBeanMethods = false)
public class ToolProviderConfig {

    @Bean
    public ToolCallbackProvider orderToolCallbackProvider(OrderTools orderTools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(orderTools)
                .build();
    }
}
```

`ToolCallbackProvider` 是 Spring AI 的"工具集合"抽象。有了这个 Bean：

- 在 **MCP Server** 进程里 → 工具被注册进 MCP Server，供远程客户端发现
- 在 **MCP Client** 进程里 → 注入它就能拿到远程 MCP Server 暴露的工具

## 1.5 MCP Server 配置

**`resources/application-mcp-server.yml`**

```yaml
spring:
  application:
    name: ticket-mcp-server
  ai:
    mcp:
      client:
        enabled: false          # 见下方「踩坑 1」
      server:
        enabled: true           # 见下方「踩坑 2」
        protocol: STREAMABLE    # Spring AI 1.1+ 推荐的 HTTP 传输方式
        type: SYNC              # 同步 API
        name: ticket-mcp-server
        version: 1.0.0
        instructions: 售后工单系统的业务能力：查订单、查物流、申请退款。
        streamable-http:
          mcp-endpoint: /mcp

server:
  port: 8081
```

几个关键项：

- **`protocol: STREAMABLE`**：Spring AI 1.1 起推荐的新传输方式，旧的 SSE 已标记 deprecated
- **`instructions`**：服务端自述，会随 MCP 初始化响应返回给客户端，模型能据此了解这个服务能干什么
- **`type: SYNC`**：决定注册同步还是异步的 `@Tool` 方法，本项目全是同步方法

**`mcp/McpServerApp.java`**

```java
@SpringBootApplication
@ComponentScan(basePackages = {
        "com.example.ticket.mcp",
        "com.example.ticket.service",
        "com.example.ticket.config"      // 必须包含 config，否则扫不到 ToolCallbackProvider
})
public class McpServerApp {
    public static void main(String[] args) {
        SpringApplication.run(McpServerApp.class, args);
    }
}
```

## 1.6 MCP Client 配置

**`resources/application.yml`**

```yaml
spring:
  application:
    name: saa-tutorial
  ai:
    mcp:
      client:
        enabled: true
        name: ticket-agent-client
        version: 1.0.0
        type: SYNC
        request-timeout: 30s
        streamable-http:
          connections:
            ticket:                     # 连接名，可自定义，用于区分多个 MCP Server
              url: http://localhost:8081
              endpoint: /mcp
      server:
        enabled: false                 # 主应用不是 MCP Server

server:
  port: 8080
```

`connections` 是**具名连接集合**，可以同时配多个 MCP Server：

```yaml
streamable-http:
  connections:
    order-service:
      url: http://order-service
      endpoint: /mcp
    logistics-service:
      url: http://logistics-service
      endpoint: /mcp
```

**`controller/McpToolsController.java`** —— 用来验证"客户端到底拿到了哪些工具"：

```java
@RestController
@RequestMapping("/mcp")
public class McpToolsController {

    private final ToolCallbackProvider mcpToolCallbacks;

    public McpToolsController(ToolCallbackProvider mcpToolCallbacks) {
        this.mcpToolCallbacks = mcpToolCallbacks;
    }

    @GetMapping("/tools")
    public Map<String, Object> tools() {
        ToolCallback[] callbacks = mcpToolCallbacks.getToolCallbacks();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", callbacks.length);
        for (ToolCallback cb : callbacks) {
            ToolDefinition def = cb.getToolDefinition();
            result.put(def.name(), def.description());
        }
        return result;
    }
}
```

这里的 `ToolCallbackProvider` 由 Spring AI 自动配置注入（实际类型是 `SyncMcpToolCallbackProvider`），里面装的就是从远程 MCP Server 发现的工具。**没有任何一行代码指定"要连哪个 Server"**——全靠 `application.yml`，这就是配置与代码解耦。

## 1.7 运行与验证

### 编译

```bash
mvn clean compile
```

### 启动 MCP Server（终端 1）

```bash
mvn spring-boot:run \
  -Dspring-boot.run.main-class=com.example.ticket.mcp.McpServerApp \
  -Dspring-boot.run.profiles=mcp-server
```

看到 `Started McpServerApp` 即成功。

> **本机端口被其他程序占用时**，显式指定端口更稳妥：
> `java -jar target/saa-tutorial-1.0.0-SNAPSHOT.jar --spring.profiles.active=mcp-server --server.port=8081`

### 启动 AI 应用（终端 2）

```bash
mvn spring-boot:run
```

### 验证方式一：查看客户端拿到的工具

```bash
curl http://localhost:8080/mcp/tools
```

预期输出：

```json
{
  "count": 3,
  "applyRefund": "对指定订单申请退款。注意：退款金额超过 1000 元时不会直接成功……",
  "queryOrder": "根据订单号查询订单详情，包括客户、金额和订单状态……",
  "queryLogistics": "根据订单号查询物流轨迹和承运商……"
}
```

### 验证方式二：用 JSON-RPC 直接调用 MCP Server

这一步不需要任何模型，能证明"工具真的可用"。

**① 初始化握手**

```bash
curl -X POST http://localhost:8081/mcp \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{
        "protocolVersion":"2024-11-05","capabilities":{},
        "clientInfo":{"name":"probe","version":"1.0"}}}'
```

响应头里有 `Mcp-Session-Id`，**后续请求必须带上它**：

```
HTTP/1.1 200
Mcp-Session-Id: 56554758-a8c4-47e9-9d4e-6fdd491db5ca
```

响应体确认服务端身份与能力：

```json
{"result":{"protocolVersion":"2024-11-05",
  "capabilities":{"tools":{"listChanged":true},...},
  "serverInfo":{"name":"ticket-mcp-server","version":"1.0.0"},
  "instructions":"售后工单系统的业务能力：查订单、查物流、申请退款。"}}
```

**② 列出工具**

```bash
curl -X POST http://localhost:8081/mcp \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -H "Mcp-Session-Id: <上一步拿到的ID>" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list"}'
```

能看到 `queryOrder`、`queryLogistics`、`applyRefund` 三个工具及其 `description`。

**③ 调用工具**

```bash
# 查订单
curl -X POST http://localhost:8081/mcp \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -H "Mcp-Session-Id: <ID>" \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{
        "name":"queryOrder","arguments":{"orderNo":"SO20241001001"}}}'
```

响应（实际包在 SSE 的 `data:` 行里）：

```json
{"result":{"content":[{"type":"text","text":
  "{\"orderNo\":\"SO20241001001\",\"customerId\":\"C001\",\"amount\":99.00,
    \"status\":\"DELIVERED\",\"createTime\":[2024,10,1,10,30]}"}],
  "isError":false}}
```

**④ 验证业务规则（为大额退款触发人工审批）**

```bash
curl -X POST http://localhost:8081/mcp \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -H "Mcp-Session-Id: <ID>" \
  -d '{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{
        "name":"applyRefund","arguments":{
          "orderNo":"SO20241001002","amount":3000.00,"reason":"商品损坏"}}}'
```

```json
{"result":{"content":[{"type":"text","text":
  "{\"orderNo\":\"SO20241001002\",\"amount\":3000.0,\"result\":\"NEED_APPROVAL\",
    \"message\":\"退款金额 3000.0 超过审批阈值 1000，需人工审批。原因：商品损坏\"}"}]}}
```

返回 `NEED_APPROVAL` —— 业务规则生效。**记住这个分支，第 6 章的人工审批就接在这里。**

> 若 curl 返回 `502 Bad Gateway`，说明本机代理拦截了回环请求，加 `--noproxy '*'`：
> `curl --noproxy '*' http://localhost:8080/mcp/tools`

## 1.8 本章踩的坑

这四个坑都是实跑才暴露出来的，教程不写清楚，读者大概率会卡住。

### 坑 1：profile 配置是"叠加"而非"替换"

`application-mcp-server.yml` 里**必须显式关闭 MCP Client**：

```yaml
client:
  enabled: false
```

否则 Server 进程会读到基础 `application.yml` 里的客户端配置，去连 `localhost:8081`——也就是连自己，启动直接失败：

```
Caused by: java.net.ConnectException
  at io.modelcontextprotocol.client.McpSyncClient.initialize(McpSyncClient.java:189)
```

原因：Spring Boot 的 profile 配置与基础配置是**逐键合并**，profile 只覆盖自己声明过的键，不会替换整个节点。

### 坑 2：反向也成立——`enabled` 必须显式打开

基础 `application.yml` 里写了 `spring.ai.mcp.server.enabled: false`（因为主应用不是 Server）。按坑 1 的合并规则，这个 `false` 会**一直生效**，导致 MCP 端点根本不注册，访问 `/mcp` 得到 404，且日志里看不到任何报错。

所以 `application-mcp-server.yml` 里必须写：

```yaml
server:
  enabled: true
```

**结论：跨进程部署时，MCP Server 与 Client 各自的 `enabled` 都要显式声明，不要依赖继承。**

### 坑 3：`@Tool` 和 `@McpTool` 是两套体系

本项目用 `@Tool`（来自 `spring-ai-model`），它需要通过 `ToolCallbackProvider` Bean 生效。而 `spring.ai.mcp.server.annotation-scanner.enabled=true` 开启的注解扫描**只认 `@McpTool`**，对 `@Tool` 完全无效。

症状很有迷惑性：启动日志出现

```
WARN o.s.m.provider.tool.SyncMcpToolProvider : No tool methods found in the provided tool objects: []
```

应用正常启动，握手也正常，但 `tools/list` 返回空数组。

两种暴露方式，任选其一：

| 方式 | 写法 | 启用条件 |
|---|---|---|
| `@Tool` + Provider Bean（本项目采用） | `@Tool` + `MethodToolCallbackProvider` | 无需额外配置 |
| `@McpTool` + 注解扫描 | `@McpTool` | `annotation-scanner.enabled=true` |

另外，**`@ComponentScan` 必须包含 `config` 包**，否则 `ToolProviderConfig` 扫不到，工具同样为空。

### 坑 4：`@Bean` 方法名不要和工具类同名

```java
@Bean
public ToolCallbackProvider orderTools(OrderTools orderTools) { ... }  // ❌
```

`orderTools` 既是 `@Component` 的默认 Bean 名，又是这个 `@Bean` 方法名，会直接冲突：

```
BeanDefinitionOverrideException: Invalid bean definition with name 'orderTools' ...
since there is already [Generic bean: class=com.example.ticket.mcp.OrderTools]
```

改个名字即可：

```java
@Bean
public ToolCallbackProvider orderToolCallbackProvider(OrderTools orderTools) { ... }  // ✅
```

## 1.9 小结

本章建立了整个项目的地基：

- ✅ 用 `@Tool` + `@ToolParam` 把既有业务方法零改造暴露为 MCP 工具
- ✅ MCP Server / Client 双进程部署，双方只通过协议契约耦合
- ✅ 客户端**零代码**发现远程工具，为后续接入智能体做好准备

现在工具已经"能被调用"，但还不会"决定何时调用"——因为还没有大模型。下一章接入 Chat Memory 会先解决一个前置问题：**模型从哪来，以及多轮对话如何记住上下文**。

---

**待续**：Chat Memory（会话记忆）→ Prompt 管理 → 多智能体编排 → Agent Skills → 人机协同 HITL → 可观测性 → 未展开特性附录