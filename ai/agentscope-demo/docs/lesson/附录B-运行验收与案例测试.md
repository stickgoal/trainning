### 附录 B：运行验收与案例测试（逐条可勾选）

> 用途：结课验收。**在同一个终端会话里依次执行**，变量 `TOKEN` / `SID` 会一直沿用。
>
> 环境：JDK 17、Maven 3.9+、MySQL 8、Python 3.10+、外部 OpenAI 兼容模型 Key；应用端口 **8087**。
>
> Windows 用户请用 Git Bash 执行（本机 `bash` 可能解析到 WSL，必要时用 Git Bash 的绝对路径）。PowerShell 用户把 `python -c "..."` 换成 `(... | ConvertFrom-Json).token`。

#### 一、环境准备（一次性）

```bash
# 1) 素材就位（教案目录已在工程根下）
mkdir -p src/main/resources/{static,db,workspace/skills/bid-review,workspace/subagents,skills/csv-exporter/scripts}
cp -r docs/lesson/materials/static/. src/main/resources/static/
cp docs/lesson/materials/db/schema.sql src/main/resources/db/
cp -r docs/lesson/materials/workspace/. src/main/resources/workspace/
cp -r docs/lesson/materials/skills/. src/main/resources/skills/
cp docs/lesson/materials/SampleNotices.java src/main/java/me/maiz/prepare/agentscopedemo/domain/

# 2) 建库导数据（只做一次！schema.sql 里有 DROP TABLE）
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS agentscope_demo DEFAULT CHARSET utf8mb4 COLLATE utf8mb4_unicode_ci;"
mysql -u root -p agentscope_demo < src/main/resources/db/schema.sql
mysql -u root -p agentscope_demo -e "SELECT COUNT(*) AS notices FROM bidding_notice; SELECT username FROM sys_user;"

# 3) 设模型 Key（二选一）
export AGNES_API_KEY='你的 Key'
# 或按 03C §三.1 把 agensModel() 换成 DeepSeek 后：export DEEPSEEK_API_KEY='你的 Key'

# 4) 编译并启动
mvn -DskipTests compile
mvn spring-boot:run
```

**预期**：`BUILD SUCCESS`；库里 20 条公告、用户 `admin`；启动日志出现 5 条 `[workspace] 初始化 ...` 与 `Started AgentscopeDemoApplication`。

> **第二次启动不会看到 `[workspace] 初始化` 日志**。这不是错误——`WorkspaceInitializer` 只复制不存在的文件，已经存在的模板不会被覆盖。

#### 二、登录与多租户隔离

```bash
# 登录
TOKEN=$(curl -s -X POST http://localhost:8087/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin123"}' | python -c "import sys,json;print(json.load(sys.stdin)['token'])")
echo "$TOKEN"

# 未登录必须被拦
curl -s -i "http://localhost:8087/chat?question=hello&sessionId=s1"

# 注册第二个用户
curl -s -X POST http://localhost:8087/api/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"username":"zhang","password":"zhang123","nickname":"老张"}'
curl -s -X POST http://localhost:8087/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"zhang","password":"zhang123"}'
```

| 检查 | 预期 |
|---|---|
| 登录 | `{"token":"eyJ...","tokenType":"Bearer","expiresIn":86400000,"userId":1,"username":"admin","nickname":"管理员"}` |
| 未登录 `/chat` | `HTTP/1.1 401` + `{"error":"未登录或 token 无效"}` |
| 重复注册 | `400 {"error":"用户名已存在"}` |
| 第二个用户 | `userId=2` |

#### 三、ReAct 主链路

```bash
SID=$(curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8087/session/new)
echo "SID=$SID"

# 3.1 流式输出 + 工具调用
curl -sN -G -H "Authorization: Bearer $TOKEN" \
  --data-urlencode "sessionId=$SID" \
  --data-urlencode "question=列出安徽的招标公告" \
  http://localhost:8087/chat/stream

# 3.2 确定性评估
curl -sN -G -H "Authorization: Bearer $TOKEN" \
  --data-urlencode "sessionId=$SID" \
  --data-urlencode "question=评估 JXX-CG-CS-2026076 值不值得投" \
  http://localhost:8087/chat/stream

# 3.3 Middleware（当前时间注入）
curl -sN -G -H "Authorization: Bearer $TOKEN" \
  --data-urlencode "sessionId=$SID" \
  --data-urlencode "question=GC-GCG261058Y 距投标截止还有几天？" \
  http://localhost:8087/chat/stream

# 3.4 Skill（CSV 导出，Windows 上务必给工作区内的相对路径）
curl -sN -G -H "Authorization: Bearer $TOKEN" \
  --data-urlencode "sessionId=$SID" \
  --data-urlencode "question=把安徽的招标公告导出成 CSV，保存到 reports/安徽公告.csv" \
  http://localhost:8087/chat/stream
```

| 检查 | 预期 |
|---|---|
| `/session/new` | 一串 nanoId 纯文本 |
| 事件序列 | `agent_start` → `model_call_start` → `tool_call_start` → `tool_result_end(state=SUCCESS)` → `text_block_delta` → `agent_result` → `agent_end` |
| 工具名 | `fetch_BiddingNotice_list` / `evaluate_bid_worthiness` / `company_profile` 出现过 |
| 评估结论 | 返回 JSON 含 `level`（`RECOMMENDED`/`RISKY`/`BLOCKED`）、`score`、`reasons`、`risks` |
| 天数 | 与系统当前日期一致（**别断言具体数字**） |
| CSV | 生成 `reports/安徽公告.csv`，UTF-8 BOM，Excel 打开不乱码 |
| 落盘状态 | `.agentscope/sessions/1/$SID/agent_state.json` 存在 |

> **模型措辞每次都不同**。检查的是事件类型、工具名、状态与文件存在，不是回答的字面文本；`score` 会随「今天」变化，只断言 `level` 与「资质完全匹配」这类不变量。

#### 四、HITL：确认、拒绝、重启恢复

```bash
# 4.1 触发 ASK 规则（SSE 流会在这里结束）
curl -sN -G -H "Authorization: Bearer $TOKEN" \
  --data-urlencode "sessionId=$SID" \
  --data-urlencode "question=把 JXX-CG-CS-2026076 的投标意向提交了，备注：拟派项目经理张三" \
  http://localhost:8087/chat/stream
```

从 `require_user_confirm` 事件里记下 `payload.replyId` 与 `payload.toolCalls[0].id`，替换下面两个占位符：

```bash
REPLY_ID='<上一步的 replyId>'
CALL_ID='<上一步的 toolCalls[0].id>'

# 4.2 批准
curl -sN -X POST http://localhost:8087/chat/confirm \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"sessionId\":\"$SID\",\"replyId\":\"$REPLY_ID\",\"decisions\":[{\"toolCallId\":\"$CALL_ID\",\"confirmed\":true}]}"

# 4.3 再触发一次，改成拒绝
curl -sN -X POST http://localhost:8087/chat/confirm \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"sessionId\":\"$SID\",\"replyId\":\"$REPLY_ID\",\"decisions\":[{\"toolCallId\":\"$CALL_ID\",\"confirmed\":false}]}"
```

| 检查 | 预期 |
|---|---|
| 触发 | `tool_result_end` 的 `state=ASKING` → `require_user_confirm`，payload 含 `toolCalls`（id/name/input） |
| 批准 | `user_confirm_result(confirmed=true)` → `tool_result_end(state=SUCCESS)`；后端日志 `[bid] 已提交投标意向 tender=JXX-CG-CS-2026076` |
| 拒绝 | `user_confirm_result(confirmed=false, reason="Permission denied by user")` → `state=DENIED`；**没有**提交日志 |
| 页面 | `chatStream.html` 弹橙色确认卡，点击后变绿色/红色结果卡 |

**重启恢复验证**（关键兜底路径）：

```bash
# 触发一次确认后重启应用，pendingConfirms 内存表清空；
# 再次调用 /chat/confirm 时，后端应走 findPendingConfirm() 从 AgentState 恢复
# 预期：仍能出现 user_confirm_result，而不是 "paused for HITL ... supplied no confirmation"
```

#### 五、Harness 案例：投标简报

```bash
HSID="harness_$(curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8087/session/new)"
echo "HSID=$HSID"

curl -sN -G -H "Authorization: Bearer $TOKEN" \
  --data-urlencode "sessionId=$HSID" \
  --data-urlencode "question=帮我出一份本周投标简报：从公告库里筛出能投的项目，逐条核对资质，给出四段式简报，并保存到工作区。" \
  http://localhost:8087/chat/stream/harness
```

页面路径（课堂主线）：打开 `http://localhost:8087/chatStream.html?mode=harness`，输入同一句话。若出现 `plan_exit` 的确认卡，页面提交时会带 `agentType:"harness"`；用 curl 验证时同样要带：

```bash
curl -sN -X POST http://localhost:8087/chat/confirm \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"sessionId\":\"$HSID\",\"replyId\":\"$REPLY_ID\",\"decisions\":[{\"toolCallId\":\"$CALL_ID\",\"confirmed\":true}],\"agentType\":\"harness\"}"
```

**检查结果**：

```bash
# 1) 产物
ls -la .agentscope/workspace/reports/
grep -nE "结论摘要|推荐清单|风险与缺口|下一步动作" .agentscope/workspace/reports/*.md

# 2) 会话与子 Agent
find .agentscope/sessions/1 -maxdepth 1 -type d | sort
find .agentscope/sessions/1 -maxdepth 1 -type d -name "sub-*" | head

# 3) 压缩证据
python -c "
import json,glob
f=sorted(glob.glob('.agentscope/sessions/1/harness_*/agent_state.json'))[-1]
d=json.load(open(f,encoding='utf-8'))
print('session:', d.get('session_id'))
print('summary:', str(d.get('summary'))[:200])
print('context messages:', len(d.get('context',[])))
print('cur_iter:', d.get('cur_iter'))
print('plan_mode_context:', str(d.get('plan_mode_context'))[:120])
"
```

| # | 检查项 | 预期 | 勾选 |
|---|---|---|---|
| 1 | SSE 事件流 | 有 `agent_start` / `tool_call_start` / `text_block_delta` / `agent_result` | ☐ |
| 2 | 计划模式 | 复杂任务出现 `plan_enter` / `plan_write`；`plan_exit` 触发确认卡 | ☐ |
| 3 | 子 Agent | 出现 `agent_spawn` 类事件或 `sub-*` 会话目录 | ☐ |
| 4 | 工具调用 | 4 个只读工具都出现过 | ☐ |
| 5 | 落盘 | `reports/*.md` 新增文件 | ☐ |
| 6 | 四段结构 | 文件含「结论摘要 / 推荐清单 / 风险与缺口 / 下一步动作」 | ☐ |
| 7 | 可回查 | 推荐项带公告编号，如 `JXX-CG-CS-2026076` | ☐ |
| 8 | 状态持久化 | `.agentscope/sessions/1/$HSID/agent_state.json` 存在且含 `context` | ☐ |
| 9 | 压缩 | 多轮后 `summary` 非空、`context` 不再线性增长 | ☐ |
| 10 | 会话隔离 | `/session/list` 里 Harness 会话带 `harness_` 前缀，与 ReAct 会话分开 | ☐ |

> 参考工程真实产物（`.agentscope/workspace/reports/投标推荐简报-2026-12-03.md`）含四段标题、4 项推荐、每个项目带编号与得分、风险单独成段、动作带角色与时限。**推荐数量与得分每次都可能不同，不要断言具体数字。**

#### 六、重启不丢

```bash
# 1) 停止应用（Ctrl+C），再启动
mvn spring-boot:run

# 2) 用同一个 TOKEN 查会话列表与历史
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8087/session/list
curl -s -H "Authorization: Bearer $TOKEN" "http://localhost:8087/session/$SID"

# 3) 产物仍在
ls .agentscope/workspace/reports/
```

**预期**：`/session/list` 仍列出 `$SID`、`$HSID`；历史接口返回之前的消息（含 `blocks` 与 `metadata`）；简报文件仍在磁盘上。

> 换第二个用户的 token 调 `/session/list`，**不应看到 `1/` 下的会话**——因为 `listSessionIds(userId)` 按用户取目录。

#### 七、失败排查决策树

```text
启动失败？
├─ WeakKeyException → jwt.secret 少于 32 字节
├─ Resource not found: skills → 没复制 skills/csv-exporter 素材
├─ Bean 创建失败 → AppConfig 两个 Agent Bean 少一个，或 workspace 路径不可写
└─ Communications link failure → MySQL 没起 / 库名密码不对

能启动但对话失败？
├─ event: error 含 401 / authentication → Key 没设、模型名错、网关不可达
├─ 只有 text_block_delta，没有 tool_call_start → 工具没注册 / 问题不需要查库，换「列出安徽的招标公告」
├─ 工具事件有但结果为空 → 没导 schema.sql 或库里没数据
├─ 确认卡不出现 → ASK 规则的工具名拼写错，或 submit_bid 没被模型调用
├─ 确认后报 "paused for HITL ... supplied no confirmation" → pending 为空，检查 findPendingConfirm 与 ChatResponse.metadata
└─ 刷新页面历史空白 → ChatResponse 少了 blocks / metadata 字段

Harness 结果不对？
├─ reports/ 没有文件 → 检查 HARNESS_PROMPT 是否要求 save_report、workspace 是否可写
├─ 简报不是四段 → workspace/skills/bid-review/SKILL.md 没复制到运行目录
├─ 会话串台 → HSID 没加 harness_ 前缀
└─ 计划模式不触发 → 任务太简单（换「筛 20 条公告出简报」）或没开 enablePlanMode()
```

#### 八、结课验收总表

| # | 检查项 | 判定方式 | 勾选 |
|---|---|---|---|
| 1 | 工程可编译 | `mvn -DskipTests compile` 退出码 0 | ☐ |
| 2 | 文件齐全 | 附录 A 的 46 个 `src` 文件 | ☐ |
| 3 | 未登录被拦 | `/chat` → 401 | ☐ |
| 4 | 登录与会话分配 | token + nanoId | ☐ |
| 5 | 流式输出 | `text_block_delta` | ☐ |
| 6 | 工具真调用 | `tool_call_start` + `state=SUCCESS` | ☐ |
| 7 | 确定性评估 | 返回 `level` | ☐ |
| 8 | Middleware | 天数与当前日期一致 | ☐ |
| 9 | Skill | CSV 文件生成 | ☐ |
| 10 | 写操作被拦 | `require_user_confirm` + 确认卡 | ☐ |
| 11 | 确认 / 拒绝 | SUCCESS / DENIED 两条分支 | ☐ |
| 12 | 重启恢复确认 | 不报 "supplied no confirmation" | ☐ |
| 13 | 多租户隔离 | 第二个用户看不到第一个的会话 | ☐ |
| 14 | 工作区产物 | `reports/*.md` 四段齐全 | ☐ |
| 15 | 计划 + 压缩 | `plan_*` 事件、`summary` 非空 | ☐ |
| 16 | 重启不丢 | 会话列表与产物仍在 | ☐ |

#### 九、关于「预期结果」的说明（诚实边界）

| 类型 | 来源 |
|---|---|
| 编译结果、启动日志、401/400 状态码、文件路径 | 真实可复现，与模型无关 |
| SSE 事件类型与顺序、工具名、state 值 | 由 `ChatController` 与框架决定，确定性强 |
| 简报四段标题、公告编号、文件落盘 | 来自参考工程真实运行产物（`.agentscope/workspace/reports/*.md`） |
| 回答的具体措辞、推荐数量、得分、剩余天数 | **依赖模型与当天日期，只检查结构不变量** |

> 教案里凡涉及 LLM 输出的地方，都按「检查结构与不变量」写，不写死字面文本。这不是含糊，是**测试反漂移纪律**：硬编码数量的断言，明天就会因为数据或模型变化而假失败。
