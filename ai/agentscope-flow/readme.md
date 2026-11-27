# agentscope-flow

多子代理（subagent）版招标机会分析流程，由 `agentscope-demo` 改造而来。

原项目把"检索抓取"和"资质判断"塞在同一个 ReActAgent 的提示词里，工具一多、规则一细，
提示词就开始互相干扰。本项目按职责拆成三个代理：

```
                 ┌────────────────────────────┐
 用户问题 ──────▶ │  BiddingFlowAgent（编排）   │  只负责流程：先找、再评、最后汇总
                 └──────┬──────────────┬──────┘
              工具调用   │              │  工具调用
                 ┌──────▼───────┐  ┌───▼────────────────┐
                 │ 检索子代理    │  │ 评估子代理          │
                 │ SearchSubAgent│  │ EvaluatorSubAgent  │
                 └──────┬───────┘  └────────────────────┘
                 两个抓取工具            无工具，只做判断
```

## 三个代理

| 代理 | 角色 | 工具 | 输出 |
| --- | --- | --- | --- |
| `NoticeSearchAgent` | 检索与获取 | `fetch_BiddingNotice_list`、`fetch_BiddingNotice_detail` | 公告 JSON 数组（含资格要求原文） |
| `BidFitEvaluatorAgent` | 评估是否合适 | 无 | 单条公告的 `verdict` / `score` / `gaps` / `risks` |
| `BiddingFlowAgent` | 流程编排 | 上面两个子代理 | Markdown 分析报告 |

职责边界是这套设计的核心：

- 检索子代理**不做判断**，只负责把公告原文抓回来；
- 评估子代理**不查资料**，只对照公司资质画像判断"能不能投"；
- 编排代理**不做判断也不抓数据**，只决定"下一步该谁干"。

## 关键实现

子代理不是 `new` 出来直接调用的，而是注册成**工具**，由编排代理在 ReAct 循环里自行调用：

```java
toolkit.registration()
        .subAgent(searchSubAgent,
                SubAgentConfig.builder()
                        .toolName("search_bidding_notices")
                        .description("检索政府采购招标公告并抓取公告原文……")
                        .forwardEvents(false)
                        .build())
        .apply();
```

几个容易踩的点：

1. **必须实现 `SubAgentProvider`**：`ReActAgent` 带会话状态、不是线程安全的，
   框架每次调用工具都会通过 `provide()` 要一个全新实例。返回单例会在并发下串话。
2. **工具名和 description 决定父代理会不会调它**。父代理只看到这两个字段，
   写清楚"入参要传什么、返回什么"比写代码更重要。
3. **`forwardEvents(false)`**：关掉子代理事件转发，SSE 里只保留编排代理的正文和阶段提示，
   不会把子代理内部的每个事件都序列化成 JSON 灌进流里。
4. **评估依据在配置里**：`application.yml` 的 `app.company` 是公司资质画像，
   换公司只改配置，三个提示词都不用动。

## 运行

```bash
export AGNES_API_KEY=你的key
# 可选：export AGNES_MODEL=agnes-2.5-flash
# 可选：export AGNES_BASE_URL=https://apihub.agnes-ai.com/v1
mvn spring-boot:run
```

端口 `10087`（原项目是 10086，两个项目可以同时跑）。
浏览器打开 <http://localhost:10087/chatStream.html>，登录后提问，例如：

> 找找北京和安徽的工程类招标，看看哪些我们能投

流式接口 `/chat/stream` 会推两类事件：

- 默认事件：编排代理的正文增量（最终报告）；
- `step` 事件：`{"stage":"search|evaluate","text":"..."}`，前端据此显示"现在轮到哪个子代理"。

## 换成真实数据源

`BiddingNoticeTools` 里的 `buildSamples()` 是三条离线示例公告。
接真实站点时，把 `fetchBiddingNoticeList` / `fetchBiddingNoticeDetail` 换成 HTTP 抓取即可，
两个子代理和提示词都不用改——这也是把"取数"和"判断"分开的好处。
