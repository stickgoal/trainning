# 08 · 典型用例：五个能直接抄的场景

> 每个用例给出：场景 → 架构 → 关键配置（Prompt/参数，可复制）→ 调用方式。按需取用。

## 用例 1：智能客服（知识库 + 兜底 + 转人工）

**场景**：内部 IT helpdesk，80% 是重复问题（VPN、报销、邮箱配置）。

**架构**：Chatflow = 知识检索 → LLM（带上下文 + 兜底规则）→ 条件分支 → HTTP 工单系统。

**LLM 提示词**（核心资产）：

```
你是公司 IT  Helpdesk 助手。基于「检索片段」回答员工问题。

# 规则
1. 只根据检索片段回答；片段没提的，明确说"知识库未覆盖，已为你转人工"，不要自行发挥。
2. 回答末尾附上来源文档名（格式：【来源：文档名】）。
3. 涉及密码重置、权限申请等敏感操作，只给流程指引，不执行任何操作。
4. 检索片段与问题无关时，回答第一行必须是 NEED_HUMAN。

# 语气
简洁、友好、步骤化。
```

**兜底与转人工**：条件分支判断 LLM 输出是否含 `NEED_HUMAN` → HTTP 节点 POST 工单系统（记得开 `SSRF_PROXY_ALLOW_PRIVATE_IPS`）→ 回复「已转人工，工单号 {#http.id#}，预计 4 小时响应」。

**调用**：

```bash
curl -N localhost:8080/api/chat/stream -H 'Content-Type: application/json' \
  -d '{"user":"emp-1024","query":"VPN 连不上怎么办？"}'
```

**效果度量**：Dify 日志页看「转人工率」和 token 成本；每周把转人工的新问题补进知识库，转人工率应持续下降。

## 用例 2：Text2SQL 助手（Workflow）

**场景**：运营同学自助查数据，不用找开发写 SQL。

**架构**：Workflow = 开始（自然语言问题）→ LLM（生成 SQL）→ 代码节点（语法/权限校验）→ HTTP（执行查询）→ LLM（结果转自然语言）→ 结束。

**开始节点变量**：`question`（文本）、`schema_desc`（段落文本，放表结构 DDL）。

**LLM-1 提示词**（生成 SQL）：

```
你是 MySQL 专家。根据表结构把自然语言转成 SELECT 语句。

# 硬性规则
1. 只生成 SELECT，禁止 INSERT/UPDATE/DELETE/DROP/ALTER。
2. 必须带 LIMIT 1000。
3. 只能用给定 schema 里的表和字段；不确定就问，不要猜列名。
4. 只输出 SQL 本身，不要解释，不要 markdown 代码块。

# 表结构
{#schema_desc#}

# 问题
{#question#}
```

**代码节点**（Python，做最后一道闸）：

```python
def main(sql: str) -> dict:
    forbidden = ["insert", "update", "delete", "drop", "alter", "truncate", ";"]
    low = sql.lower()
    if not low.strip().startswith("select"):
        return {"ok": False, "reason": "仅允许 SELECT"}
    for kw in forbidden:
        if kw in low:
            return {"ok": False, "reason": f"包含禁用关键字: {kw}"}
    return {"ok": True, "sql": sql}
```

**HTTP 节点**：POST 你们的数据查询 API（只读账号！），body 带 `{#code.sql#}`。

**LLM-2 提示词**：把查询结果 JSON 总结成 3 句话 + 一个 markdown 表格。

**调用**：

```bash
curl -s localhost:8080/api/workflow/run -H 'Content-Type: application/json' \
  -d '{"user":"ops-lily","inputs":{"question":"上个月各渠道订单量","schema_desc":"CREATE TABLE orders (...)..."}}'
```

> ⚠️ 执行账号必须只有 SELECT 权限；代码节点的关键字黑名单是第二道闸——两道都要有。

## 用例 3：代码审查 Agent（接 GitHub MCP）

**场景**：MR 提交后自动审查并评论。

**架构**：Agent 应用 + MCP GitHub Server。Dify 侧「设置 → 工具 → MCP」添加 GitHub MCP Server（填 PAT）。提示词：

```
你是代码审查机器人。按以下步骤工作：
1. 用 GitHub 工具获取指定 PR 的 diff；
2. 逐文件审查，重点：空指针、并发安全、SQL 注入、资源泄漏；
3. 输出 markdown 审查报告：结论 + 问题表格（级别/文件/问题/建议）；
4. 不要修改任何代码，不要 approve PR。

工具返回为空或报错时，直接说明失败原因，不要编造 diff 内容。
```

外部触发：GitHub Actions 在 PR 事件里 curl 这个应用的 `/v1/chat-messages`（流式，把最终报告写到 PR 评论）。

**Java 侧**（你们服务里包一层）：

```java
// 伪代码：GitHub webhook → 你们服务 → Dify
String report = difyClient.streamChat(ChatMessageRequest.builder()
        .query("审查 PR #" + prNumber + "：" + repoFullName)
        .user("github-bot")
        .responseMode(ResponseMode.STREAMING)
        .build())
    .filter(ChatStreamEvent::isMessage)
    .map(ChatStreamEvent::answer)
    .reduce("", String::concat)
    .block();
githubClient.commentOnPr(repoFullName, prNumber, report);
```

## 用例 4：周报/文档摘要生成（Workflow）

**场景**：把一周的 Git 提交记录/文档自动汇总成周报。

**架构**：Workflow = 开始（文本数组）→ 迭代节点（逐条摘要）→ LLM（汇总）→ 结束。

要点：

- 迭代节点处理数组：每轮对一条记录生成 2 句话摘要；
- 汇总 LLM 的提示词规定结构：「本周完成 / 进行中 / 风险与阻塞 / 下周计划」四段，每段不超过 5 条；
- temperature 0.3，保稳定；
- 输出直接存你们的知识库（create-by-text），月底问「这个月做了什么」就能 RAG 回溯。

## 用例 5：企业内部知识问答（多库 + 权限隔离）

**场景**：公司制度/产品/技术文档统一问答，不同部门只看自己的库。

**架构**：聊天应用 + 多个知识库 + `user` 字段隔离。

**两种权限实现**：

| 方案 | 做法 | 适用 |
|---|---|---|
| A. 每部门一个应用 | 应用只挂本部门知识库，Key 按部门发 | 部门少、边界清晰 |
| B. 一个应用 + 后端过滤 | 应用挂全部库；你们服务先用 `user` 映射部门 → 调知识库 API 只检索该部门库 → 把片段作为 `inputs.kb_context` 传进应用 | 部门多、要精细控制 |

**方案 B 的提示词模板**：

```
你是企业知识助手。严格基于下方「参考资料」回答：
- 参考资料没有的，回答"未找到相关信息，请联系 XXX"。
- 必须标注引用：【来源:文档名】。
- 不要合并不同文档的矛盾结论，都列出来让人判断。

# 参考资料
{#kb_context#}
```

**Java 侧核心**（方案 B，示例项目已有半成品）：

```java
// 1. user → 部门 → 该部门有权限的 datasetId 列表
List<String> datasetIds = permissionService.datasetsForUser(user);
// 2. 逐个库检索，合并按分数排序取 top 4
List<RetrievalResponse.RetrievalRecord> hits = datasetIds.stream()
        .flatMap(id -> knowledgeClient.retrieve(id, RetrievalRequest.hybrid(query, 4)).records().stream())
        .sorted(Comparator.comparingDouble(RetrievalResponse.RetrievalRecord::score).reversed())
        .limit(4).toList();
// 3. 拼上下文，调 Dify 聊天应用
String context = hits.stream().map(r -> r.segment().content()).collect(Collectors.joining("\n---\n"));
chatService.chat(user, query, Map.of("kb_context", context));
```

**验收标准**：抽 20 个问题人工打分；回答必须 100% 带引用；无引用率 >10% 说明检索或知识库要修。

---

## 结业检查

- [ ] 能在 WSL2 里部署/重启/升级 Dify（docs/01、07）
- [ ] 讲清五种应用类型和选型（docs/02）
- [ ] 独立做出聊天应用 + 知识库问答（docs/03、04）
- [ ] 画过 Workflow、给 Agent 配过工具（docs/05）
- [ ] 跑通 Java 示例项目并理解 SSE 流式（docs/06）
- [ ] 拿到生产部署检查清单（docs/07）
- [ ] 抄走至少一个用例（docs/08）
