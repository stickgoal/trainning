# 05 · Workflow 与 Agent：把流程画成图

> 目标：掌握 Workflow 编排和 Agent 工具调用，做出「代码审查」和「客服转人工」两个流程。

## 1. Workflow vs Chatflow vs Agent

| | 会话 | 输入 | 执行 | 端点 |
|---|---|---|---|---|
| Workflow | ❌ 无 | 应用变量 | 一次跑完，返回结果 | `/v1/workflows/run` |
| Chatflow | ✅ 有 | 用户消息 | 图里可嵌知识库/条件分支 | `/v1/chat-messages` |
| Agent | ✅ 有 | 用户消息 | 模型自主循环调工具 | `/v1/chat-messages` |

**什么时候用 Workflow**：输入输出确定的处理链（审查、抽取、翻译、报告生成）；要重试、要日志、要给人审——Workflow 是最合适的形态。

💡 Java 视角：Workflow ≈ 一张 DAG 流程图，每个节点是一个函数，Dify 负责拓扑排序、重试和把中间结果存成变量。你画图，它生成执行引擎。

## 2. 常用节点清单

| 节点 | 作用 | 要点 |
|---|---|---|
| 开始 | 定义输入变量 | 变量名就是 API `inputs` 的 key |
| LLM | 调模型 | 选模型、写提示词、可挂上下文（知识库/上游变量） |
| 知识检索 | 查知识库 | 输出命中片段数组 |
| 代码 | 执行 Python/JS | 沙箱里跑，输入输出都是 JSON 变量 |
| 条件分支 | if/else | 按变量值路由 |
| HTTP 请求 | 调外部 API | 注意 SSRF：默认拒绝内网地址 |
| 工具 | 调内置/自定义/MCP 工具 | Agent 节点也可用 |
| 直接回复 | 输出文本给用户 | Chatflow 用 |
|  Answer/结束 | 声明工作流输出 | Workflow 用，`outputs` 从这里出 |
| 人工介入（Human Input） | 暂停等人审 | 1.17 新增，审批流神器 |
| 迭代/并行 | 循环/并发处理数组 | 大数据量注意并发上限 |

## 3. 实战一：代码审查工作流（Workflow）

**场景**：贴一段 git diff 进去，输出结构化审查意见（问题分级 + 修改建议）。

图：`开始 → LLM(审查) → 结束`

### 节点配置

**开始**：变量 `code_diff`，类型「段落文本」，必填。

**LLM 节点**：

- 模型：`qwen3:4b`，temperature `0.2`
- 上下文：不开（diff 从变量来）
- 系统提示词：

```
你是一位有 10 年经验的 Java 代码审查专家。只基于用户提供的 diff 审查，不臆测未提供的代码。

# 审查维度（按优先级）
1. 正确性：空指针、并发安全、事务边界、资源未关闭
2. 安全：SQL 注入、敏感信息硬编码、越权
3. 性能：N+1 查询、不必要的对象创建、大循环里的远程调用
4. 规范：命名、魔法数、缺失的注释（公共 API）

# 输出格式（严格遵守）
## 结论
通过 / 需修改 / 严重问题

## 问题列表
| 级别 | 位置 | 问题 | 建议 |
|---|---|---|---|
| P0/P1/P2 | 文件:行 | 一句话描述 | 一句话修复建议 |

## 亮点
值得肯定的点（没有就写"无"）

diff 里没有问题就输出"通过"，不要为了凑数编造问题。
```

- 用户消息模板：

```
请审查以下代码 diff：

{#code_diff#}
```

**结束**：输出变量 `result` = `{#llm.text#}`（引用 LLM 节点的输出）。

### 调用

```bash
curl -s http://localhost/v1/workflows/run \
  -H "Authorization: Bearer $DIFY_KEY" -H 'Content-Type: application/json' \
  -d '{
    "inputs": {"code_diff": "diff --git a/UserService.java b/UserService.java\n+ public User get(Long id){ return repo.findById(id).get(); }"},
    "response_mode": "blocking",
    "user": "lucas-001"
  }'
```

响应：

```json
{
  "workflow_run_id": "fb47b2e6-...",
  "task_id": "c3800678-...",
  "data": {
    "status": "succeeded",
    "outputs": {"result": "## 结论\n需修改\n…"},
    "total_tokens": 150,
    "elapsed_time": 1.23
  }
}
```

> DSL 一键导入版见 `dify-apps/code-review-workflow.yml`。

## 4. 实战二：客服转人工（Chatflow + 条件分支 + HTTP）

**场景**：知识库答不了的客户问题，识别意图后转人工工单。

图：`开始 → 知识检索 → LLM(带上下文回答) → 条件分支 → [是] HTTP(建工单) → 直接回复 / [否] 直接回复`

要点：

1. **LLM 节点**挂知识库上下文，提示词里加规则：「检索片段与问题无关时，在回答第一行输出 `NEED_HUMAN`」；
2. **条件分支**：判断 LLM 输出是否包含 `NEED_HUMAN`；
3. **HTTP 请求节点**：POST 你们工单系统 API（请求体用变量拼）；
4. **直接回复**节点：分别给「已转人工，工单号 {#http.id#}」和正常回答。

> 调内网工单系统会遇到 SSRF 拦截：在 `docker/.env` 加 `SSRF_PROXY_ALLOW_PRIVATE_IPS=10.0.0.0/8,172.16.0.0/12` 后重启。

流式调这个 Chatflow 时，事件里会混入 `node_started`/`node_finished`（节点进度），前端可做个「正在查询知识库…」的进度提示。

## 5. Agent：模型自己决定调什么

创建 **Agent 应用**，编排页配置：

| 项 | 值 |
|---|---|
| 策略 | Function Calling |
| 最大迭代 | `5`（防失控烧钱） |
| 工具 | 按需勾选（如 Google 搜索、计算器） |
| MCP | 设置 → 工具 → MCP → 添加 Server（如 filesystem） |

Agent 提示词重点是**工具使用边界**：

```
你可以使用以下工具辅助回答。规则：
1. 涉及"最新""今天""股价"等时效信息，必须先调搜索工具。
2. 工具返回内容与用户问题无关时，不要强行使用。
3. 不确定的事实不要调用工具编造参数；直接说明不知道。
```

> 1.17 起还有实验性的 **Dify Agent**（沙箱内跑代码/管理文件的通用智能体），控制台里有独立入口，生产慎用。

## 6. 调试技巧

| 技巧 | 操作 |
|---|---|
| 单节点调试 | 点节点右上角「运行此步」，只看这一步的输入输出 |
| 看中间变量 | 「运行」面板底部「详情」展开每步的输入/输出/token |
| 流式看进度 | 用流式模式调用，`node_started/node_finished` 事件就是进度条 |
| 保存快照 | 「版本管理」每次发布存快照，可回滚 |

---

下一篇：[06 · Java 集成](06-java-integration.md)，用 Spring Boot 把 Dify 接进你的系统。
