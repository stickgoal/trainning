# 高级 Java 开发：Project Reactor 生产级课程

这套课程以“订单详情聚合 API”为贯穿项目，教学目标是让学员能够读写 Reactor 链、判断阻塞边界、设计背压与错误策略、测试 Publisher，并把 WebFlux 服务交付到可观测、可维护的状态。全套不依赖 AI 或外部 LLM。

## 课程目录

1. [从同步编程到响应式编程的心智切换](01-心智切换.md)
2. [Reactor 与 Reactive Streams 协议](02-响应式流基础.md)
3. [Flux、Mono 与操作符选择](03-Flux-Mono与操作符.md)
4. [订阅、背压与调度器](04-订阅背压与调度器.md)
5. [错误语义、超时与重试](05-错误处理与重试.md)
6. [异步组合与 Reactor Context](06-组合与上下文.md)
7. [冷热流、缓存与取消](07-冷热流与生命周期.md)
8. [Spring WebFlux 项目实战](08-WebFlux项目实战.md)
9. [StepVerifier、调试与生产运行手册](09-测试调试与生产实践.md)

## 技术基线

- JDK 21、Maven 3.9+
- Spring Boot 3.4.1 BOM 管理 Spring WebFlux、Reactor Core、Reactor Test 版本
- Reactor Netty 由 WebFlux starter 引入；课程不手动覆盖 BOM 管理的版本
- `mvn spring-boot:run` 启动，`GET http://localhost:8080/orders/1001` 返回示例聚合结果
- `GET http://localhost:8080/orders/missing` 返回 404；`mvn test` 运行测试

## 项目结构

`code/src/main/java/com/example/reactor/api` 放 HTTP 边界；`service` 放响应式编排；`domain` 放不可变业务模型；`infra` 当前是内存仓储适配器。真实生产替换 infra 为 R2DBC/WebClient 实现，保持返回 Mono/Flux 的端口契约。控制器不手工 subscribe，service 不调用 block。

## 教学闭环

每章按概念与场景、最小实验、订单项目主线、故障/面试讨论、作业推进。建议每章 60–90 分钟：讲解 15 分钟、现场编码 25 分钟、故障注入与讨论 20 分钟、练习回顾 10 分钟。章节代码片段用于教学讲解，完整工程以 `code/` 为准。
