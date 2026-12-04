### 附录 C：API 实证记录（备课依据）

> 用途：证明教案里出现的**每个框架类名、方法名、枚举值、配置项**都对着 `agentscope 2.0.4` 的实际依赖 jar / sources jar 核对过，不是凭文档或记忆写的。
>
> 助教若升级框架版本，请按本附录最后一节的命令重新核一遍，再改教案。

#### 一、实证环境

| 项 | 值 |
|---|---|
| 基线 | Spring Boot **3.5.3** + Java **17**（`java -version` = 17.0.16） |
| AgentScope | **2.0.4**（`agentscope-core` / `agentscope-harness` / `agentscope-extensions-model-openai`） |
| 其它 | MyBatis-Plus 3.5.7、jjwt 0.12.6、hutool 5.8.48 |
| 构建验证 | `mvn -q -DskipTests compile` → **EXIT=0** |
| 实证手段 | `javap -p -cp <三个 jar>` 核对签名；解压 `-sources.jar` 核对机制；`jar tf` 列出扩展模块类 |

#### 二、Builder 与方法签名核对（`javap -p`）

| 类 | 实证到的方法（本项目用到的加粗） |
|---|---|
| `ReActAgent$Builder` | **name / sysPrompt / model / toolkit / maxIters / middlewares / stateStore / permissionContext / skillRepository**；另有 `hook(s)`、`generateOptions`、`conflictPolicy`、`defaultSessionId`、`maxRetries`、`fallbackModel`、`stopOnReject`、`longTermMemory`、`knowledge(s)`、`ragMode`、`retrieveConfig`、`skillBox`、`dynamicSkillsEnabled`、`skillWorkDir`、`enableTaskList`、`build()` |
| `ReActAgent` | **call(String, RuntimeContext): Mono&lt;Msg&gt;**、**streamEvents(String, RuntimeContext): Flux&lt;AgentEvent&gt;**、**getAgentState(String, String)**、`interrupt(...)` 6 个重载、`getToolkit()`、`getMaxIters()`、`saveAgentState(...)`、`setPermissionMode(...)`、`replacePermissionContext(...)`、`getStateConflictCount()`、`clearContext(...)`、`getDelegate()` 不适用 |
| `HarnessAgent$Builder` | **sysPrompt / model / toolkit / middlewares / stateStore / permissionContext / maxIters / workspace(String) / enablePlanMode() / compaction(CompactionConfig)**；另有 `distributedStore(...)`、`subagent(s)`、`memory(MemoryConfig)`、`toolResultEviction(...)`、`disableCompaction()`、`additionalContextFile(...)`、`maxContextTokens(int)`、`skillsEnabled(boolean)`、`build()` |
| `HarnessAgent` | **streamEvents(...)**、`call(...)`、`interrupt(...)` 6 个重载、**getDelegate(): ReActAgent**、`getWorkspaceManager()`、`getCompactionHook()`、`enterPlanMode/ExitPlanMode/isPlanModeActive`、`getStateStore()`、`getDistributedStore()`、`runCuratorOnce()`、`promoteSkill(...)`、`queryAudit(...)`、`channel(...)`、`gateway()` |
| `OpenAIChatModel$Builder` | **apiKey(String) / modelName(String) / baseUrl(String) / build()**；另有 `stream(boolean)`、`endpointPath(String)`、`formatter(...)`、`httpTransport(...)`、`proxy(...)`、`contextWindowSize(int)`、`generateOptions(...)`、`nativeStructuredOutput(boolean)` |
| `RuntimeContext$Builder` | **userId(String) / sessionId(String) / build()**；另有 `agentState(...)`、`put(...)`、`from(...)`、`toolExecutionContext(...)`、`toolRequestConfig(...)` |
| `Msg$Builder` | **textContent(String) / metadata(Map) / build()**；另有 `id/name/role/content/timestamp/usage/generateReason` |
| `Toolkit` | **registerTool(Object)**、`getToolNames()`、`getToolSchemas()`、`callTool(...)`、`callTools(...)`、`registerMcpClient(McpClientWrapper): Mono&lt;Void&gt;`、`removeMcpClient(String)`、`createToolGroup(...)`、`copy()` |
| `JsonFileAgentStateStore` | **构造 `JsonFileAgentStateStore(Path)`**、`listSessionIds(String)`、`save/get/getList/exists/delete(...)`、`getRootDirectory()`、`clearAllSessions()` |
| `ClasspathSkillRepository` | **构造 `ClasspathSkillRepository(String)` throws IOException**、`getSkill/getAllSkillNames/getAllSkills/save/delete/skillExists/close` |
| `ShellCommandTool` | 构造 `ShellCommandTool(Set&lt;String&gt;, Function&lt;String,Boolean&gt;)` 等 6 个重载、`getAllowedCommands()`、`isCommandAllowed(...)`、`executeShellCommand(...)` |
| `MiddlewareBase` | `onAgent / onReasoning / onActing / onModelCall / onSystemPrompt`（后者返回 `Mono&lt;String&gt;`）、`order()` |
| `PermissionContextState$Builder` | **mode(PermissionMode) / addAllowRule(String, PermissionRule) / addAskRule(...) / addDenyRule(...) / build()** |
| `PermissionMode` | `DEFAULT / ACCEPT_EDITS / EXPLORE / BYPASS / DONT_ASK` |
| `PermissionBehavior` | `ALLOW / DENY / ASK / PASSTHROUGH` |
| `PermissionRule` | record，构造 `(String toolName, String ruleContent, PermissionBehavior behavior, String source)` |
| `CompactionConfig$Builder` | **triggerMessages(int) / triggerTokens(int) / keepMessages(int) / build()**；另有 `reserved`、`keepTokens*`、`summaryPrompt`、`flushBeforeCompact`、`offloadBeforeCompact`、`truncateArgs`、`prune`、`model(...)` |
| `CompactionConfig` | `FALLBACK_TRIGGER_TOKENS = 160_000`、`DEFAULT_SUMMARY_PROMPT`；默认 `triggerMessages=50`、`triggerTokens=0`、`reserved=20_000`、`keepMessages=20` |

> 结论：**工程里出现的每一个 builder 调用，在 2.0.4 的 jar 里都存在**，无「文档写了但 jar 里没有」的情况。

#### 三、源码机制核对（解压 `-sources.jar`）

| 机制 | 源文件 | 实证结论 |
|---|---|---|
| 工作区路径常量 | `WorkspaceConstants.java` | `AGENTS_MD="AGENTS.md"`、`MEMORY_MD="MEMORY.md"`、`TOOLS_JSON="tools.json"`、`MEMORY_DIR="memory"`、`SKILLS_DIR="skills"`、`KNOWLEDGE_DIR="knowledge"`、`AGENTS_DIR="agents"`、`SESSIONS_DIR`、`TASKS_DIR`、`DEFAULT_WORKSPACE_ROOT=".agentscope/workspace"` |
| 工作区上下文注入 | `WorkspaceContextMiddleware.java`（595 行） | 把 `AGENTS.md`、`MEMORY.md`、`knowledge/KNOWLEDGE.md` 及知识文件清单注入系统提示；明确引导用 `memory_search` / `memory_get`，禁止用 `write_file`/`edit_file` 改 `MEMORY.md` 与 `memory/` |
| 工具白名单 | `ToolsConfig.java` / `ToolsConfigLoader.java` | `allow` 非空时隐藏未列出的**产品目录工具**；`HarnessPlatformTools`（subagents/teams/tasks/plan/skills/memory helpers）始终豁免；`deny` 永远优先；支持 `${ENV_VAR}` 替换，未设置则空串 + WARN |
| 子 Agent 声明 | `AgentSpecLoader.java`（439 行） | 扫描 `subagents/*.md`，文件名即子 Agent 名；front matter `description` 必填，支持 `workspace.mode: isolated\|shared`、`tools`、`skills`；系统提示从 `<workspace>/AGENTS.md` 读取 |
| 计划模式 | `PlanModeMiddleware.java` | `planActive=true` 时只允许只读与 `plan_enter/plan_write/plan_exit/todo_write`，其余返回合成 `DENIED` |
| 压缩 | `CompactionMiddleware.java` | 挂在 `onReasoning`；先 `MemoryFlushManager` 刷长期事实，再 `ConversationCompactor` 生成摘要；压缩失败记日志继续，不阻断推理；动态阈值 = `model.getContextWindowSize() - reserved` |
| 长期记忆 | `MemoryConfig.java` | flush 写 `memory/YYYY-MM-DD.md`，consolidation 写 `MEMORY.md`；`FlushTrigger.never()` 只关每轮 flush |
| 技能 | `HarnessSkillMiddleware.java` | 渲染 `<available_skills>` 提示块；仓库按 compose order 叠加 |
| Harness 装配 | `HarnessAgent.java`（约 2900 行） | 持有 `ReActAgent getDelegate()`；build 阶段 `inner.middleware(...)` 装入 `CompactionMiddleware`、`SubagentsMiddleware`、`PlanModeMiddleware` 等；`ToolsConfigLoader.load(wsManager)` 读取 tools.json |
| classpath 技能初始化 | `ClasspathSkillRepository.java` | 构造时 `classLoader.getResource(resourcePath)`，为 null 抛 `IOException("Resource not found: " + resourcePath)` |
| DeepSeek 支持 | `DeepSeekModelProvider.java` | `DEFAULT_BASE_URL = "https://api.deepseek.com"`；从 `DEEPSEEK_API_KEY` 读 Key；用 `DeepSeekFormatter`；模型 id 形如 `deepseek:deepseek-chat` |
| RAG | `Knowledge.java` / `RAGMode.java` | `Knowledge` 接口：`addDocuments(List&lt;Document&gt;)`、`retrieve(String, RetrieveConfig)`；`RAGMode` = `GENERIC / AGENTIC / NONE` |
| 中断 | `InterruptSource.java` | 枚举 `USER / TOOL / SYSTEM`；`AgentState` 含 `shutdown_interrupted` |

#### 四、扩展模块类清单（`jar tf`）

| 模块 | 实证到的类 |
|---|---|
| `agentscope-extensions-redis 2.0.4` | `RedisDistributedStore`、`RedisAgentStateStore`（+Builder）、`RedissonAgentStateStore`（+Builder）、`JedisAgentStateStore`（+Builder）、`RedisSandboxExecutionGuard`、`RedisStore`、`RedisSnapshotSpec` 等 |
| `agentscope-extensions-mysql 2.0.4` | `MysqlDistributedStore`、`MysqlAgentStateStore`、`JdbcStore`（+Builder）、`JdbcSandboxExecutionGuard`、`JdbcStoreDialect` 系列（MySQL/Postgres/H2/Sqlite） |
| harness 协调 | `SessionTurnGate` / `LocalSessionTurnGate` / `StoreBackedPeriodicGate` / `StoreBackedSubagentRegistry` / `TurnBusyException` / `TurnLease` |
| 文件系统 | `LocalFilesystemSpec` / `RemoteFilesystemSpec` / `SandboxFilesystemSpec` / `OverlayFilesystem` / `ProjectAwareOverlay` |

`DistributedStore` 接口实证方法：`agentStateStore()`、`baseStore()`、`sandboxSnapshotSpec()`、`sandboxExecutionGuard()`、`messageBus()`、`asyncToolRegistry()`、`taskRepository()`、`sessionTurnGate()`、`teamClient()`、`builder()`。

#### 五、差异与坑记录（写教案时按实测修正）

| # | 直觉 / 文档容易写错 | jar / 源码实际 | 教案里的处理 |
|---|---|---|---|
| 1 | 方法名应是 `agnesModel()` | 工程里是 `agensModel()`（拼写如此） | 原样保留，并提醒别「顺手改对」 |
| 2 | `ClasspathSkillRepository("skills")` 目录不存在时给空仓库 | 构造器直接抛 `IOException("Resource not found: skills")` → Bean 创建失败 | `03B` 要求**先复制素材再启动** |
| 3 | `triggerTokens(10_0000)` 是一万 | Java 下划线数字，等于 **100000** | `02`、`04` 都显式说明 |
| 4 | `selectPage(...)` 天然物理分页 | 未配 `PaginationInnerInterceptor` 时退化为全量查询，`limit` 不生效但**不报错** | `03B` 列为已知边界，可选增强 |
| 5 | `HarnessAgent` 是另一种 Agent 引擎 | 内部持有 `ReActAgent getDelegate()`，靠 middleware 扩展 | `02`、`04` 明确「同一循环 + 一圈治理」 |
| 6 | `enablePlanMode()` / `compaction(...)` 也能配在 `ReActAgent` 上 | 只在 `HarnessAgent$Builder` 里 | `04` 提醒别写错 builder |
| 7 | `tools.json` 的 `allow` 会把 plan / subagent 工具也过滤掉 | 平台工具始终豁免；`deny` 永远优先 | `04` 单列语义表 |
| 8 | HITL 确认状态存内存就够了 | `pendingConfirms` 重启即丢，必须从 `AgentState` 倒序恢复 ASKING 消息 | `03D`、`04` 强调两条恢复路径 |
| 9 | `/tmp/export.csv` 在 Windows 上就是临时目录 | Windows 原生 Python 解析成 `C:\tmp\...`，易 FileNotFoundError | `03D` 要求指定工作区内相对路径 |
| 10 | `ChatResponse` 只要有 `answer` 就够 | 缺 `blocks` → 历史消息空白；缺 `metadata` → 刷新后确认卡消失 | `03C` 七个字段一个不少 |
| 11 | `schema.sql` 可以交给 `spring.sql.init.mode=always` | 文件含 `DROP TABLE IF EXISTS`，每次重启清库 | `application.yml` 明确 `mode: never` |
| 12 | `` 可以统一写 `${agentscope.version}` | 不同模块发行版本号可能不同（本工程三个属性各自独立） | `03` 步骤 0 提醒别强行统一 |

#### 六、自己重新实证（升级版本时必做）

```bash
# 1) 生成 classpath 文件
mvn -q dependency:build-classpath -Dmdep.outputFile=cp.txt

# 2) 核对关键 Builder（Windows 用 Git Bash；类名含 $ 时用单引号）
CP=$(cat cp.txt)
javap -p -cp "$CP" 'io.agentscope.core.ReActAgent$Builder'
javap -p -cp "$CP" 'io.agentscope.harness.agent.HarnessAgent$Builder' | grep -i "plan\|compaction\|workspace\|distributedStore"
javap -p -cp "$CP" 'io.agentscope.extensions.model.openai.OpenAIChatModel$Builder'
javap -p -cp "$CP" io.agentscope.core.permission.PermissionMode
javap -p -cp "$CP" 'io.agentscope.harness.agent.memory.compaction.CompactionConfig$Builder'

# 3) 核对注解与工具注册
javap -p -cp "$CP" io.agentscope.core.tool.Tool
javap -p -cp "$CP" io.agentscope.core.tool.ToolParam
javap -p -cp "$CP" io.agentscope.core.tool.Toolkit | grep registerTool

# 4) 编译验证
mvn -DskipTests compile
```

> 若 `javap` 输出里某个方法消失，说明版本升级带来了破坏性变更：**先改教案，再改代码**，不要反过来。
