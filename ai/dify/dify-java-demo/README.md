# dify-java-demo

《Dify 实战教程》配套示例项目：**用 Spring Boot 调用 Dify API 的完整参考实现**。

- Spring Boot 3.5.15 · Java 17 · Maven
- 覆盖 Dify 三类接口：聊天（阻塞 + SSE 流式）、工作流、知识库
- 26 个单元测试全部通过（不依赖真实 Dify，内置 Dify API 模拟服务器）

## 快速开始

```bash
# 1. 配置（API Key 走环境变量，不进代码）
export DIFY_BASE_URL=http://localhost/v1      # 本地 Dify（nginx 入口 + /v1）
export DIFY_APP_API_KEY=app-xxxxxxxx          # Dify 控制台 → 应用 → 访问 API
export DIFY_KNOWLEDGE_API_KEY=kb-xxxxxxxx     # 可选：知识库 → Service API

# 2. 启动
mvn spring-boot:run

# 3. 验证
curl -s localhost:8080/api/dify/info         # 应返回 Dify 应用信息
# 浏览器打开 http://localhost:8080/ 体验流式聊天
```

> 前置条件：按 `../docs/01-getting-started.md` 部署好 Dify 并接入 Ollama，
> 创建任意聊天应用拿到 app- Key。没有 Dify 也能跑测试：`mvn test`。

## 对外 API

| 端点 | 方法 | 说明 |
|---|---|---|
| `/api/chat` | POST | 阻塞式聊天，返回完整回答 |
| `/api/chat/stream` | POST | SSE 流式聊天（打字机效果） |
| `/api/chat/conversation?user=` | DELETE | 重置该用户会话 |
| `/api/workflow/run` | POST | 运行工作流（阻塞） |
| `/api/kb/datasets` | POST | 创建知识库 |
| `/api/kb/retrieve` | POST | 知识库检索测试 |
| `/api/dify/info` | GET | Dify 连通性探测 |
| `/actuator/health` | GET | 自身健康检查 |

```bash
# 阻塞聊天
curl -s localhost:8080/api/chat -H 'Content-Type: application/json' \
  -d '{"user":"lucas","query":"什么是依赖注入？"}'

# 流式聊天
curl -N localhost:8080/api/chat/stream -H 'Content-Type: application/json' \
  -d '{"user":"lucas","query":"HashMap 和 ConcurrentHashMap 的区别？"}'

# 工作流
curl -s localhost:8080/api/workflow/run -H 'Content-Type: application/json' \
  -d '{"user":"lucas","inputs":{"code_diff":"+ public User get(Long id){ return repo.findById(id).get(); }"}}'

# 知识库检索
curl -s localhost:8080/api/kb/retrieve -H 'Content-Type: application/json' \
  -d '{"datasetId":"库id","query":"HashMap 线程安全吗","topK":4}'
```

## 代码结构

```
src/main/java/com/example/dify/
├── config/
│   ├── DifyProperties.java       dify.* 配置（baseUrl / 两把 Key / 超时）
│   └── DifyClientConfig.java     RestClient（阻塞）+ WebClient（SSE）Bean
├── dto/                          请求/响应 DTO，与 Dify 官方 API 一一对应
├── client/
│   ├── DifyChatClient.java       聊天（阻塞）+ 会话管理 + 应用信息
│   ├── DifyWorkflowClient.java   工作流运行/停止
│   ├── DifyKnowledgeClient.java  知识库增查
│   └── DifyStreamingClient.java  SSE 流式（聊天 + 工作流）
├── service/
│   ├── ChatService.java          会话记忆：user → conversation_id
│   ├── WorkflowService.java
│   └── KnowledgeService.java     建库 → 灌文档 → 等索引 → 检索
└── web/
    ├── ChatController.java       /api/**
    ├── KnowledgeController.java
    └── GlobalExceptionHandler.java
src/main/resources/static/index.html   流式聊天演示页
```

## 两个关键设计

**1. 阻塞用 RestClient，流式用 WebClient。**
`spring-webflux` 只作为库引入（WebClient + ServerSentEvent 解码器），不引入
`spring-boot-starter-webflux`，避免 Netty 服务器和 MVC 冲突。

**2. 会话记忆在 Service 层，生产换 Redis。**

```java
// user → conversation_id；带上它模型才有多轮记忆
.conversationId(conversationMemory.get(user))
```

## 测试

```bash
mvn test
```

| 测试类 | 覆盖 |
|---|---|
| `client/DifyChatClientTest` | 请求路径/头/体、响应解析、错误转 `DifyApiException` |
| `client/DifyWorkflowClientTest` | 工作流运行、停止 |
| `client/DifyKnowledgeClientTest` | 建库/灌文档/索引状态/检索 |
| `client/DifyStreamingClientTest` | 真实 SSE 格式解析、ping 过滤、错误冒泡 |
| `service/ChatServiceTest` | 会话记忆、重置、多用户隔离 |
| `web/ChatControllerTest` | HTTP 契约、参数校验、SSE 帧 |
| `DifyDemoApplicationTests` | Spring 上下文装配 |

测试替身 `support/MockDifyServer`：JDK 自带 `HttpServer` 模拟 Dify，零额外依赖。

## 已知坑（都已在代码里处理）

1. **`RestClient.onStatus` 处理器必须 `void` + `throw`**——写成 return 异常会被静默丢弃，错误响应被当成正常响应解析；
2. **SSE 的 produces 要带 `charset=UTF-8`**——否则部分容器按 ISO-8859-1 写响应体，中文变问号；
3. **两把 Key 不通用**——应用接口用应用 Key，`/datasets/**` 用知识库 Service Key；
4. **`/chat-messages` 的 `inputs` 即使是空 Map 也要发**——漏了在某些版本会报参数错误。

## 接入自己项目时

- [ ] Key 放配置中心/环境变量，禁止进 Git 和前端
- [ ] `user` 传真实用户 ID（Dify 靠它隔离会话和文件）
- [ ] 会话换 Redis（多实例部署内存 Map 不共享）
- [ ] 网关对 `/v1` 和你的流式接口关缓冲（`proxy_buffering off`）
- [ ] 调用加超时/熔断——本地 Ollama 推理慢，别拖垮自己
