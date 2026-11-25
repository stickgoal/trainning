# saa-tutorial

Spring AI Alibaba 实战项目：**售后工单智能处理系统**。

- 教程：[`docs/tutorial.md`](docs/tutorial.md)
- 当前进度：第 1 章「MCP 工具接入」已完成并端到端验证

## 快速开始

```bash
# 1. 编译
mvn clean compile

# 2. 终端 A：启动 MCP Server（端口 8081）
mvn spring-boot:run \
  -Dspring-boot.run.main-class=com.example.ticket.mcp.McpServerApp \
  -Dspring-boot.run.profiles=mcp-server

# 3. 终端 B：启动 AI 应用（端口 8080）
mvn spring-boot:run

# 4. 验证客户端已发现远程工具
curl --noproxy '*' http://localhost:8080/mcp/tools
```

预期返回 3 个工具：`queryOrder`、`queryLogistics`、`applyRefund`。

> 若 `server.port` 未生效或端口被占用，用显式参数启动：
> `--server.port=8081` / `--server.port=8080`
>
> 若 curl 返回 502，是本机代理拦截回环请求，加 `--noproxy '*'` 即可。