# Spring WebFlux 项目实战

##### 一、请求怎样变成响应

Spring WebFlux 接收 HTTP 请求，调用 Controller，再订阅其返回的 Mono/Flux，将信号编码写入响应。业务代码只组装 Publisher，框架管理订阅。WebFlux 默认不意味着项目中每个依赖都非阻塞。

##### 二、启动并验证项目

进入 `code`：执行 `mvn spring-boot:run`。访问 `GET /orders/1001`，应看到用户、商品和总价；访问 `GET /orders/missing`，应得到 404。停止服务使用 Ctrl+C。

##### 三、分层实现讲解

`api/OrderController` 把路径变量交给 service 并返回 Mono；`service/OrderService` 先查订单，再 zip 用户与商品；`infra/DemoRepositories` 用内存值模拟仓储，真实应用可替换为 R2DBC Repository 或 WebClient 调用。Controller 内不调用 block，service 内不手工 subscribe。

生产 API 还应有输入校验、统一错误响应、请求超时、认证授权、指标和日志。对下游设置连接/响应超时；对于聚合中的可选数据，定义清楚是整体失败还是降级。`collectList` 前评估最大元素数。

##### 四、面试题

WebFlux 和 Spring MVC 的执行模型区别？仅把 MVC Controller 返回 Mono 就够不够？不够，数据库和 HTTP 客户端也要非阻塞。什么时候可以选择 MVC？团队与依赖全是同步阻塞、负载模型不需要高并发连接时，MVC 可能更简单。

##### 五、作业

增加 `/orders/{id}/items` 接口；添加统一 JSON 错误结构；给服务仓储加超时模拟并验证超时响应。记录端到端每个环节是否阻塞。'
