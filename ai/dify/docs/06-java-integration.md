# 06 · Java 集成：把 Dify 接进 Spring Boot

> 目标：跑通配套示例项目 `dify-java-demo`，理解每一层在干什么，然后抄进自己的项目。

## 1. Dify API 一览（Service API）

所有请求：`Authorization: Bearer {API_KEY}` + `Content-Type: application/json`。本地部署 Base 为 `http://localhost/v1`。

| 方法/端点 | 用途 | 模式 |
|---|---|---|
| `POST /chat-messages` | 发消息（阻塞/流式） | chat / advanced-chat / agent-chat |
| `POST /workflows/run` | 跑工作流 | workflow |
| `POST /workflows/tasks/{task_id}/stop` | 停止工作流 | workflow |
| `GET /conversations?user=` | 会话列表 | chat |
| `POST /conversations/{id}/name` | 会话改名 | chat |
| `GET /info` | 应用信息（探活） | 全部 |
| `POST /datasets` | 建知识库 | 知识库 Key |
| `POST /datasets/{id}/document/create-by-text` | 灌文本文档 | 知识库 Key |
| `GET /datasets/{id}/documents/{batch}/indexing-status` | 索引状态 | 知识库 Key |
| `POST /datasets/{id}/retrieve` | 检索测试 | 知识库 Key |

> 两把 Key 别混用：**应用 Key**（app- 开头）调应用接口，**知识库 Key**（Knowledge → Service API 创建）调 `/datasets/**`。示例项目用两个 RestClient Bean 分别持有。

## 2. 示例项目结构

```
dify-java-demo/
├── pom.xml                          Spring Boot 3.5.15 / Java 17
├── src/main/resources/
│   ├── application.yml              dify.* 连接配置（Key 走环境变量）
│   └── static/index.html            流式聊天演示页（fetch + ReadableStream）
└── src/main/java/com/example/dify/
    ├── DifyDemoApplication.java     启动类
    ├── config/
    │   ├── DifyProperties.java      dify.* 配置绑定
    │   └── DifyClientConfig.java    RestClient（阻塞）+ WebClient（SSE）Bean
    ├── dto/                         请求/响应 DTO（与官方 API 一一对应）
    ├── exception/DifyApiException.java
    ├── client/
    │   ├── DifyChatClient.java      聊天（阻塞）+ 会话管理 + 应用信息
    │   ├── DifyWorkflowClient.java  工作流运行/停止
    │   ├── DifyKnowledgeClient.java 知识库增查
    │   └── DifyStreamingClient.java SSE 流式（聊天 + 工作流）
    ├── service/
    │   ├── ChatService.java         会话记忆（user → conversation_id）
    │   ├── WorkflowService.java
    │   └── KnowledgeService.java    建库→灌文档→等索引→检索
    └── web/
        ├── ChatController.java      /api/chat、/api/chat/stream、/api/workflow/run…
        ├── KnowledgeController.java /api/kb/**
        └── GlobalExceptionHandler.java
```

依赖只加了两样非常规的：`spring-webflux`（拿 WebClient 解析 SSE）和 `reactor-netty-http`（WebClient 的 HTTP 传输）。**没有引入 webflux starter**，避免和 MVC 抢服务器。

## 3. 跑起来

```bash
cd dify-java-demo

# 配置（Key 从环境变量进，不写死在代码里）
export DIFY_BASE_URL=http://localhost/v1
export DIFY_APP_API_KEY=app-xxxxxxxx        # 应用 Key
export DIFY_KNOWLEDGE_API_KEY=kb-xxxxxxxx   # 知识库 Key（可选）

mvn spring-boot:run
```

体验与验证：

```bash
# ① 探活：应返回你的应用信息
curl -s localhost:8080/api/dify/info

# ② 阻塞聊天
curl -s localhost:8080/api/chat -H 'Content-Type: application/json' \
  -d '{"user":"lucas","query":"什么是依赖注入？"}'

# ③ 流式聊天（打字机效果）
curl -N localhost:8080/api/chat/stream -H 'Content-Type: application/json' \
  -d '{"user":"lucas","query":"HashMap 和 ConcurrentHashMap 的区别？"}'

# ④ 跑工作流
curl -s localhost:8080/api/workflow/run -H 'Content-Type: application/json' \
  -d '{"user":"lucas","inputs":{"code_diff":"+ public User get(Long id){ return repo.findById(id).get(); }"}}'

# ⑤ 知识库检索
curl -s localhost:8080/api/kb/retrieve -H 'Content-Type: application/json' \
  -d '{"datasetId":"你的库id","query":"HashMap 线程安全吗","topK":4}'
```

浏览器打开 **http://localhost:8080/** 就是演示页：打字发送、逐字出答案、底部显示 token 用量和引用片段数。

## 4. 核心代码导读

### 4.1 阻塞调用：RestClient（`DifyChatClient`）

```java
public ChatMessageResponse sendMessage(ChatMessageRequest request) {
    return restClient.post()
            .uri("/chat-messages")
            .contentType(MediaType.APPLICATION_JSON)
            .body(request)                       // DTO 自动序列化
            .retrieve()
            .onStatus(HttpStatusCode::isError, this::handleError)
            .body(ChatMessageResponse.class);    // 响应自动反序列化
}
```

⚠️ **踩坑警告（本项目实测踩到）**：`onStatus` 的处理器是 `void handle(HttpRequest, ClientHttpResponse) throws IOException`——**必须自己 throw 异常**。如果你写成「return 一个 RuntimeException」的方法引用，Java 允许把带返回值的方法适配成 void 函数式接口，异常会被**静默丢弃**，错误响应被当成正常响应解析（表现是：接口不报错但返回一堆 null）。正确写法：

```java
private void handleError(HttpRequest request, ClientHttpResponse response) throws IOException {
    int status = response.getStatusCode().value();
    String body = new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8);
    throw new DifyApiException(status, body);   // 必须是 throw
}
```

### 4.2 流式调用：WebClient + SSE（`DifyStreamingClient`）

Dify 的流式响应是 `text/event-stream`，每条事件一个 `data: {json}`。Spring 的 `ServerSentEvent` 消息转换器负责拆帧：

```java
public Flux<ChatStreamEvent> streamChat(ChatMessageRequest request) {
    ChatMessageRequest streaming = /* 同上，responseMode 换 STREAMING */;
    return webClient.post()
            .uri("/chat-messages")
            .bodyValue(streaming)
            .retrieve()
            .onStatus(HttpStatusCode::isError, this::handleError)  // 返回 Mono<? extends Throwable>
            .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {})
            .mapNotNull(sse -> parse(sse.data(), ChatStreamEvent.class))  // JSON → 事件对象
            .filter(event -> !"ping".equals(event.event()));             // 丢掉心跳
}
```

Controller 把事件流直接转成 SSE 返回（MVC 方法返回 `Flux<ServerSentEvent<String>>` 即可，类路径有 spring-webflux 时由 ReactiveTypeHandler 处理）：

```java
@PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE + ";charset=UTF-8")
public Flux<ServerSentEvent<String>> stream(@Valid @RequestBody ChatRequest req) {
    return chatService.chatStream(req.user(), req.query(), req.inputs())
            .map(event -> ServerSentEvent.<String>builder()
                    .event(event.event())          // message / message_end / error
                    .data(objectMapper.writeValueAsString(event))
                    .build());
}
```

> 为什么 produces 要带 `charset=UTF-8`：不声明时部分容器按 ISO-8859-1 写响应体，中文变问号（浏览器按 SSE 规范一律用 UTF-8，所以只在测试/特殊客户端暴露）。

### 4.3 会话记忆（`ChatService`）

```java
private final Map<String, String> conversationMemory = new ConcurrentHashMap<>();

public ChatService.ChatReply chat(String user, String query, Map<String, Object> inputs) {
    ChatMessageResponse resp = chatClient.sendMessage(ChatMessageRequest.builder()
            .query(query).user(user)
            .conversationId(conversationMemory.get(user))   // 带上次的会话 id
            .build());
    rememberConversation(user, resp.conversationId());      // 记住新 id
    return new ChatService.ChatReply(resp.answer(), resp.conversationId(), ...);
}
```

💡 生产环境把 Map 换 Redis（key=`dify:conv:{user}`，TTL 24h）：多实例部署时内存 Map 不共享，重启还丢会话。

### 4.4 前端怎么消费 SSE（`static/index.html`）

`EventSource` 只支持 GET，所以用 `fetch` + `ReadableStream` 手动拆帧：

```js
const resp = await fetch('/api/chat/stream', {method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify({user, query})});
const reader = resp.body.getReader();
const decoder = new TextDecoder();
let buffer = '';
while (true) {
  const {done, value} = await reader.read();
  if (done) break;
  buffer += decoder.decode(value, {stream: true});
  let idx;
  while ((idx = buffer.indexOf('\n\n')) >= 0) {     // SSE 帧以空行分隔
    const frame = buffer.slice(0, idx);
    buffer = buffer.slice(idx + 2);
    const data = JSON.parse((frame.match(/^data:\s*(.+)$/m) || [])[1]);
    if (data.event === 'message') answerEl.textContent += data.answer;   // 增量拼接
    if (data.event === 'message_end') showUsage(data.metadata.usage);
  }
}
```

## 5. 测试

```bash
mvn test
```

26 个用例，不依赖真实 Dify（用 JDK 自带 HttpServer 模拟 Dify API，见 `support/MockDifyServer`）：

| 测试类 | 覆盖 |
|---|---|
| `DifyChatClientTest` | 请求路径/头/体、响应解析、错误转异常 |
| `DifyWorkflowClientTest` | 工作流运行、停止 |
| `DifyKnowledgeClientTest` | 建库/灌文档/索引状态/检索 |
| `DifyStreamingClientTest` | **真实 SSE 格式解析**、ping 过滤、错误冒泡 |
| `ChatServiceTest` | 会话记忆、重置、多用户隔离 |
| `ChatControllerTest` | HTTP 契约、参数校验、SSE 帧 |
| `DifyDemoApplicationTests` | Spring 上下文装配 |

## 6. 接进自己项目的清单

- [ ] Key 放配置中心/环境变量，禁止进 Git 和前端代码
- [ ] `user` 用你们系统的真实用户 ID（Dify 靠它隔离数据）
- [ ] 会话存 Redis，不要用内存 Map
- [ ] 流式接口的网关/反代关掉缓冲（nginx: `proxy_buffering off`）
- [ ] 给 Dify 调用加超时和熔断（本地模型慢，别拖垮自己线程池）
- [ ] 需要文件上传时：先 `POST /v1/files/upload` 拿 id，再随消息带上

---

下一篇：[07 · 生产级部署](07-production.md)，从「能跑」到「敢上生产」。
