### 《AgentScope 实战：从 ReActAgent 到 HarnessAgent》教案总入口

> 一句话定位：学员用 **AgentScope 2.0.4（Java）** 从空目录搭出一个能登录、能流式对话、能调工具、能人工把关、能落盘简报的 **政府采购投标助理**。
>
> 学员收获（可验证）：1. 说清 Agent 与 Chat / RAG / Function Calling / MCP 的边界；2. 独立写出 `ReActAgent` 全套装配；3. 独立写出 `HarnessAgent` 的 workspace / plan / 压缩 / 子 Agent；4. 能按案例测试清单逐项验收自己的工程。
>
> 建议时长：**15 课时（每课时 45 分钟）** ｜ 难度：进阶（要求会 Spring Boot，不要求会 AgentScope）
>
> 最终验收标准：**学员关掉参考工程，只拿这一套教案 + `materials/`，从空目录复现出同样的项目并跑通案例测试。**

#### 一、这套教案是什么、不是什么

| | 说明 |
|---|---|
| **是** | 一套按《教程大纲》组织的渐进式教案：概念 → 从零搭建 → 运行验收 → 扩展；每份文档一个主题，代码全部来自真实可运行工程 |
| **是** | 一份「可复现清单」：附录 A 按路径列出全部文件，附录 B 给出逐项勾选的验收命令与预期结果 |
| **不是** | 对现有工程的源码赏析。教案里的每个文件都要求学员**自己新建**，讲解放在现象之后 |
| **不是** | 独立演示脚本合集。所有技术点都长在同一条「采集公告 → 评估 → 提交 → 出简报」业务流上 |

**本套教案不修改任何现有代码。** 参考工程 `src/`、`pom.xml`、`readme.md` 保持原样；教案全部产物位于 `docs/lesson/`，为纯新增文档与素材副本。

#### 二、课程地图（按大纲对齐）

| 章节文档 | 对应大纲 | 课时 | 学完能做什么 |
|---|---|---|---|
| `01-需求与场景案例介绍.md` | 需求及场景案例介绍 | 1 | 说清 Agent 适用场景，能判断一个需求该用 Chat 还是 Agent |
| `02-概念与基础.md` | 概念与基础 | 3 | 讲透无状态/上下文/记忆、Tool、ReAct 循环、Harness 工程、AgentScope 与三个 Java 框架的对比 |
| `03-ReActAgent基本使用.md` | 基本使用（一）：骨架、登录、前端 | 2 | 从空目录写出 pom/配置/启动类，跑通 JWT 登录与静态页面 |
| `03B-领域模型与工具落地.md` | 基本使用（二）：领域模型与工具 | 1 | 写出实体、Mapper 与 6 个 `@Tool`，让 Agent 有真数据可查 |
| `03C-Agent装配与流式调用.md` | 基本使用（三）：核心装配与流式 | 2 | 写出 `AgentFactory`、`AppConfig`、`ChatController`，跑通 SSE 事件流；拆解 model/prompt/stateStore 与多租户隔离 |
| `03D-能力增强与验证.md` | 基本使用（四）：middleware / tool / skill / permission | 1 | 逐块验证四个增强点，跑通 HITL 确认与拒绝两条分支 |
| `04-HarnessAgent使用.md` | HarnessAgent 使用 + 运行案例测试 | 4 | 搭出 workspace 五件套、plan 模式、上下文压缩、子 Agent，并跑通投标简报案例 |
| `05-扩展内容.md` | 扩展内容 | 1 | 说清分布式部署改造点、RAG、中断任务、可观测性 |
| `business-background.md` | 业务背景（三件套之一） | 课前阅读 | 无领域经验也能读懂「为什么做这个项目」 |
| `agents.md` | 任务边界规则 | 助教/AI 协作者必读 | 明确「模糊之处反复确认」等纪律 |
| `附录A-完整源文件清单.md` | 复现索引 | 全程 | 逐项勾选，保证一个文件都不漏 |
| `附录B-运行验收与案例测试.md` | 运行案例测试 | 结课 | 逐条命令 + 预期结果 + 失败排查 |
| `附录C-API实证记录.md` | 备课依据 | 助教 | 每个框架 API 对着 2.0.4 jar 的核对结果 |

#### 三、基础前提

- **已掌握**：Java 17、Spring Boot 3.x 的 Controller/Bean 配置、Maven、基本 SQL、会用浏览器开发者工具看网络请求。
- **只需了解**：SSE、Reactor `Flux`/`Mono`、JWT、MyBatis-Plus——教案里用到时现场讲，不要求预习。
- **不需要提前掌握**：AgentScope、ReAct 论文、MCP 协议细节、Python（只有一个 40 行的 CSV 脚本，直接拷贝）。

#### 四、环境配置

| 项 | 版本要求 | 验证命令 |
|---|---|---|
| JDK | 17（Spring Boot 3.5.3 基线） | `java -version` |
| Maven | 3.9+ | `mvn -v` |
| MySQL | 8.0+ | `mysql --version` |
| Python | 3.10+（仅 CSV 导出技能） | `python --version` |
| IDE | IntelliJ IDEA / VS Code（任选） | — |

> 版本不符先处理环境再上课。**全课程不使用 `./mvnw`**，一律用系统 `mvn`，避免 wrapper 下载与 HOME 路径问题。

#### 五、外部工具依赖

| 工具/服务 | 用途 | 获取方式 |
|---|---|---|
| OpenAI 兼容大模型 | 驱动 Agent | 工程默认接 Agnes：设环境变量 `AGNES_API_KEY`；教案 §3.4 给出 **DeepSeek 官方 API 替换方案**（`DEEPSEEK_API_KEY` + `https://api.deepseek.com`） |
| MySQL 8 | 用户表 + 20 条招标公告 | 本地安装或用 Docker：`docker run -d --name lesson-mysql -e MYSQL_ROOT_PASSWORD=root -p 3306:3306 mysql:8.0` |
| 浏览器 | 登录页与聊天页 | Chrome / Edge |

> **无离线兜底**：本工程必须能访问模型网关。若课堂在内网，把 `baseUrl` 改成内网网关地址即可，其余代码不动。

#### 六、三步跑起来（讲师课前自检）

（1）**准备教案包**：把 `docs/lesson/` 整个目录放到你的**空工程根目录**下（与将来的 `pom.xml` 同级）。目录结构应如下：

```text
<你的空目录>/
├── docs/lesson/            ← 教案包（本目录）
│   ├── README.md
│   ├── 01..05-*.md
│   ├── 附录A/B/C-*.md
│   └── materials/          ← 素材副本
├── pom.xml                 ← 学员在第 3 章新建
└── src/                    ← 学员在第 3 章新建
```

（2）**一次性复制素材**（Git Bash / macOS / Linux）：

```bash
mkdir -p src/main/resources/{static,db,workspace/skills/bid-review,workspace/subagents,skills/csv-exporter/scripts}
cp -r docs/lesson/materials/static/. src/main/resources/static/
cp docs/lesson/materials/db/schema.sql src/main/resources/db/
cp -r docs/lesson/materials/workspace/. src/main/resources/workspace/
cp -r docs/lesson/materials/skills/. src/main/resources/skills/
```

Windows PowerShell 版：

```powershell
New-Item -ItemType Directory -Force -Path src/main/resources/static,src/main/resources/db,src/main/resources/workspace/skills/bid-review,src/main/resources/workspace/subagents,src/main/resources/skills/csv-exporter/scripts | Out-Null
Copy-Item -Recurse -Force docs/lesson/materials/static/* src/main/resources/static/
Copy-Item -Force docs/lesson/materials/db/schema.sql src/main/resources/db/
Copy-Item -Recurse -Force docs/lesson/materials/workspace/* src/main/resources/workspace/
Copy-Item -Recurse -Force docs/lesson/materials/skills/* src/main/resources/skills/
```

（3）**建库并导数据**，然后按 `03` → `03B` → `03C` → `03D` → `04` 的顺序逐份写代码，最后按 `附录B` 跑案例测试：

```bash
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS agentscope_demo DEFAULT CHARSET utf8mb4 COLLATE utf8mb4_unicode_ci;"
mysql -u root -p agentscope_demo < src/main/resources/db/schema.sql
mvn -DskipTests compile
```

> `schema.sql` 里 `DROP TABLE IF EXISTS` 只在导入时执行一次，**不要**配 `spring.sql.init.mode=always`，否则每次重启都会清掉学员注册的用户与会话数据。教案里的 `application.yml` 明确写 `mode: never`。

#### 七、验收标准与主线任务

**主线任务**：以 `admin / admin123` 登录，完成一次「采集 → 评估 → 提交意向（人工确认）→ 出四段式投标简报并落盘」的完整业务闭环。

**结课验收（必须全绿）**：

| # | 检查项 | 判定方式 |
|---|---|---|
| 1 | 工程可编译 | `mvn -DskipTests compile` 退出码 0 |
| 2 | 未登录被拦、登录后放行 | `/chat` 返回 401；带 Bearer token 返回 200 |
| 3 | 流式输出 | `/chat/stream` 出现 `text_block_delta` 事件 |
| 4 | 工具真被调用 | 事件流出现 `tool_call_start` / `tool_result_end`，工具名是 `fetch_BiddingNotice_list` 等 |
| 5 | 写操作被拦 | 说「提交投标意向」出现 `require_user_confirm`，点确认后才恢复 |
| 6 | 状态持久化且按用户隔离 | `.agentscope/sessions/<userId>/<sessionId>/agent_state.json` 存在，换账号看不到别人的会话 |
| 7 | 工作区产物落盘 | `.agentscope/workspace/reports/*.md` 存在且含四段标题 |
| 8 | 计划模式与压缩 | 复杂任务出现 `plan_enter`；多轮后 `agent_state.json` 出现 `summary` |
| 9 | 重启不丢 | 重启服务后 `/session/list` 仍能列出原会话、历史消息仍在 |

逐条命令与预期输出见 **附录 B**。

#### 八、如何回滚

教案是纯文档，回滚不影响任何运行中的代码：

- 想回到某个板块：按 `03-...md` 的步骤编号，删除该步及其后新建的文件即可；
- 想丢弃整套教案：删除 `docs/lesson/` 目录；
- 想重来一次工程：删除 `src/`、`pom.xml`、`.agentscope/`，从第 3 章第 1 步重新敲。

#### 九、常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| 启动即报 `AGNES_API_KEY` 相关空指针/401 | 环境变量没设或模型名不对 | 检查 `echo $AGNES_API_KEY`；或按 §3.4 换 DeepSeek |
| `Communications link failure` | MySQL 没起 / 库名密码不对 | `mysql -u root -p -e "show databases;"`，核对 `application.yml` |
| `Unknown column 'requirements'` | 没导 schema.sql | 重新执行导入命令 |
| 页面打开是空白/404 | 素材没复制到 `static/` | 重跑 §六（2）的复制命令 |
| `mvn` 能用但 `./mvnw` 卡住 | wrapper 下载与 HOME 路径问题 | 一律用系统 `mvn` |
| 工具调用有卡片但没数据 | 公告表为空 | 重新导入 schema.sql，或用 `fetch_BiddingNotice_list` 直接验证 |

#### 十、延伸阅读

- 参考工程入口：`AgentscopeDemoApplication.java` → `AppConfig.java` → `AgentFactory.java` → `ChatController.java`。
- AgentScope 2.0.4 源码实证记录：附录 C。
- 业务背景（课前阅读）：`business-background.md`。
