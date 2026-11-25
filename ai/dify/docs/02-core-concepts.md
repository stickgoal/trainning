# 02 · 核心概念：用 Java 的方式理解 Dify

> 目标：不看文档也能跟同事聊懂 Dify 的零件。每个概念都给了 Java 类比。

## 1. 五种应用类型

Dify 里「应用」分五种，发布后每种都是一个独立 API。选错类型是新手最常见的返工。

| 类型 | 模式标识 | 会话 | API 端点 | 什么时候用 | Java 类比 |
|---|---|---|---|---|---|
| 聊天助手 | `chat` | ✅ 多轮 | `POST /v1/chat-messages` | 带上下文的对话 | 有 Session 的 Controller |
| 对话流 | `advanced-chat` | ✅ 多轮 | `POST /v1/chat-messages` | 对话里要嵌知识库/分支逻辑 | 聊天 + 过滤器链 |
| 工作流 | `workflow` | ❌ 单次 | `POST /v1/workflows/run` | 一次调用跑完整流程 | 无状态的 Service 方法 |
| Agent | `agent-chat` | ✅ 多轮 | `POST /v1/chat-messages` | 模型自主决定调哪些工具 | 策略模式 + 反射调用 |
| 文本生成 | `completion` | ❌ 单次 | `POST /v1/completion-messages` | 老接口，新项目别用 | 已废弃的 API |

**选型口诀**：要对话 → 聊天助手；要对话 + 知识库 → 对话流；一次性的多步处理 → 工作流；要模型自己决定步骤 → Agent。

## 2. Prompt：Dify 里的「模板 + 数据」

Dify 的 Prompt 分两块：

- **系统提示词（pre_prompt）**：角色和行为规则，相当于你写在代码里的 `static final String SYSTEM_PROMPT`；
- **用户消息模板**：把变量插进去发给模型。

变量语法（两种，按场景用）：

```
{#variable#}      ← 工作流/对话流节点里引用变量
{{variable}}      ← 提示词模板里的占位符
```

💡 Java 视角：就是 Freemarker/Velocity 模板——`"你好，{{name}}"` 渲染成 `你好，张三`。区别是 Dify 的模板改完立刻生效，不用发版。

**一个好 Prompt 的骨架**（可直接抄）：

```
# 角色
你是一位严谨的 Java 工程师导师，面向有 1-3 年经验的开发者。

# 规则
1. 先给结论，再给理由；理由不超过 3 条。
2. 涉及代码必须给出可运行的最小示例（Java 17）。
3. 不确定的内容明确说"不确定"，不要编造 API。
4. 用户问题超出 Java/工程领域时，礼貌拒绝并引导回主题。

# 输出格式
- 结论：……
- 理由：1. … 2. … 3. …
- 示例：```java …```
```

调参三件套（LLM 节点里）：

| 参数 | 作用 | 建议 |
|---|---|---|
| temperature | 随机性 | 事实问答 0.1–0.3；创意 0.7+ |
| top_p | 核采样 | 一般不动，和 temperature 二选一调 |
| max_tokens | 输出上限 | 按场景设，别让长回答被截断 |

## 3. 变量（inputs）：API 调用时传进去的参数

在应用里定义变量（名称、类型、默认值、是否必填），API 调用时用 `inputs` 传值：

```json
{
  "inputs": { "language": "Java", "level": "初级" },
  "query": "什么是依赖注入？",
  "response_mode": "blocking",
  "user": "abc-123"
}
```

💡 Java 视角：变量就是 Controller 方法的 `@RequestParam`——Dify 帮你做了「参数声明 → 校验 → 注入模板」全套。

> 想确认某个应用到底要哪些变量：`GET /v1/parameters`（返回 `user_input_form`），示例项目的 `/api/dify/info` 同类思路。

## 4. 会话（conversation_id）：模型记忆的实现方式

**重要认知：LLM 本身是无状态的。** 多轮对话是客户端把历史消息一起发给模型实现的。Dify 帮你托管了这件事：

- 第一次调用不带 `conversation_id` → Dify 新建会话，响应里带回 `conversation_id`；
- 后续调用带上它 → 模型就能看到之前的对话；
- 同一个 `user` 下的会话、消息、文件互相隔离。

💡 Java 视角：`conversation_id` ≈ `sessionId`，`user` ≈ 登录用户标识。

```bash
# 第一轮：不传 conversation_id
curl -s http://localhost/v1/chat-messages -H "Authorization: Bearer $KEY" \
  -H 'Content-Type: application/json' \
  -d '{"inputs":{},"query":"我叫小明","response_mode":"blocking","user":"u1"}'
# 响应里拿 conversation_id

# 第二轮：带上它
curl -s http://localhost/v1/chat-messages -H "Authorization: Bearer $KEY" \
  -H 'Content-Type: application/json' \
  -d '{"inputs":{},"query":"我叫什么？","response_mode":"blocking","user":"u1","conversation_id":"上一步的id"}'
# 模型回答：小明
```

## 5. 知识库与 RAG：让模型「读懂你的文档」

RAG（检索增强生成）流水线：

```
上传文档 ──► 分段(chunk) ──► 向量化(embedding) ──► 存入向量库
                                                    │
用户提问 ──► 问题向量化 ──► 相似度检索 top_k ──► 把命中片段拼进 Prompt ──► 模型生成答案
```

关键概念：

| 概念 | 说明 | 类比 |
|---|---|---|
| 分段（chunk） | 文档切成小段，太短丢上下文、太长稀释语义 | 分页 |
| Embedding | 把文本变成向量，语义相近的向量距离近 | 特征工程 |
| top_k | 每次检索取前几段 | LIMIT |
| score_threshold | 相似度低于阈值的结果丢弃，防乱答 | WHERE 条件 |
| rerank | 对初筛结果再精排（可选，贵但准） | 二次排序 |
| 检索模式 | 向量 / 全文 / 混合（hybrid，中文推荐） | 模糊查 vs 精确查 |

💡 Java 视角：RAG ≈ 「给模型外挂一个带语义搜索的文档库」，相当于把 ES 的检索结果塞进 Prompt 模板。

**为什么需要 RAG**：模型不知道你公司上周发的制度；微调成本高且知识会过时；RAG 改文档即生效，还能给出引用来源。

## 6. 工具与 MCP：给模型「手和脚」

- **内置工具**：Google 搜索、维基百科、计算器等；
- **自定义 API 工具**：填一个 OpenAPI/Swagger 描述或手写接口签名，模型就能调你的业务系统；
- **MCP**：Model Context Protocol，1.17 起 Dify 作为 MCP **客户端**，可以挂任意 MCP Server（文件系统、GitHub、数据库……），在「设置 → 工具 → MCP」里加。

💡 Java 视角：工具 ≈ 给模型一张「接口清单 + 反射执行权」，模型决定什么时候调哪个、传什么参。

> 安全提醒：自定义工具能调你内网任何接口，注意 SSRF 代理配置（`.env` 里 `SSRF_PROXY_ALLOW_PRIVATE_IPS`，默认拒绝内网地址）。

## 7. Agent：让模型自己决定下一步

两种策略：

| 策略 | 原理 | 特点 |
|---|---|---|
| Function Calling | 模型按函数签名输出「调用哪个工具、参数是什么」，由程序执行后把结果喂回去 | 主流，稳定 |
| ReAct | 模型用「思考 → 行动 → 观察」文本循环自己推进 | 可解释性强，较慢 |

Agent 应用 = 模型 + 一组工具 + 循环上限（`max_iteration`，防无限调用烧钱）。

💡 Java 视角：ReAct 像一个带熔断的重试循环，Function Calling 像一个动态派发的门面模式。

## 8. LLMOps：发布之后的事

| 功能 | 位置 | 用途 |
|---|---|---|
| 日志 | 应用 → 日志 | 每次调用的输入/输出/token/耗时，排查 badcase |
| 标注 | 应用 → 标注 | 人工修正答案，命中时直接返回标注答案（省钱且可控） |
| 评测 | 知识库/应用 → 评测 | 用标注数据集批量跑，对比模型输出 |

💡 Java 视角：日志 ≈ ELK 里的调用链，标注 ≈ 运营后台的 FAQ 热更新，评测 ≈ 回归测试。

## 9. DSL：应用即配置

Dify 应用可以**导出为 YAML DSL**（`dify-apps/` 目录里给了两个），也能反向导入。等于把「应用」纳入 Git 管理：

```bash
# 控制台 → 应用 → 右上角「导出」→ 下载 DSL
# 新环境：控制台 → 导入 DSL → 选模型/知识库 → 发布
```

💡 Java 视角：DSL ≈ 把配置从数据库里搬进 Git，应用配置从此可 review、可 diff、可回滚。

---

下一篇：[03 · 第一个应用](03-first-app.md)，30 分钟做出「Java 学习导师」。
