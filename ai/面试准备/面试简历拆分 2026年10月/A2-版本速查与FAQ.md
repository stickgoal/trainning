# A2 版本速查与 FAQ：锁版本的理由与面试反追问

> 返回：[教程目录](README.md) ｜ 上一部分：[A1 项目库与学习路线](A1-项目库与学习路线.md)

**本附录解决两个问题**：每个关键组件「为什么锁这个版本、升级最可能断在哪」；面试高频问题的标准答法与「反追问预备」——面试官顺着你的答案会继续追什么，提前备好。

---

## 一、版本与环境速查

| 组件 | 推荐版本 | 为什么锁这个版本 | 升级最可能断在哪 |
|------|----------|------------------|------------------|
| Python | 3.10 ~ 3.12 | 生态兼容性最稳；3.13 部分库（C 扩展、构建链）兼容性滞后，生产慎选 | C 扩展（faiss/numpy 等）在 3.13 上构建失败；typing/dataclass 边缘行为变化。升级前先在新解释器跑全量测试 |
| openai | 1.x | 0.x → 1.x 是 breaking 重构，1.x 统一了 client / 流式 / 异步接口，整个生态（含国产兼容层）都按它对齐 | 把 0.x 写法（`openai.ChatCompletion`）抄进 1.x 项目必报错；反之亦然。别在同一环境混装两代 |
| langchain | 0.3.x / 1.x | 1.x 起 `create_agent` 为统一入口；0.3 仍是大量存量项目的版本，两条线并存 | 0.3 → 1.0 清理了大量 deprecated API（旧链式写法、legacy agent 入口）。升级前先消除代码里的 deprecation warning，再读官方迁移指南 |
| langgraph | 0.2+ / 1.x | 0.2 引入了稳定的 checkpointer / interrupt / Command；1.x 在此之上演进，生产形态成熟 | checkpointer 与 StateGraph 的参数名、`interrupt`/`Command` 的导入路径都动过；升级先跑「interrupt → resume」链路回归 |
| pyautogen | 0.2.x | 经典 API，教程与第三方生态最全，出问题搜得到解法 | 0.2 与 0.4+ 是两套不兼容的 API，同项目混用必炸。选定一条线用到底 |
| autogen-agentchat | 0.4+ | 事件驱动重构版，新项目入口 | 从 pyautogen 0.2 迁移要重写对话管理与 agent 定义，成本高；按需迁移，不为追新而迁 |
| metagpt | 0.8+ | CLI 体验最快，SOP 流水线稳定可用 | 角色定义与配置结构随版本调整；升级后先跑官方示例，再跑自己的需求到代码用例 |
| mcp | 1.x | 官方 SDK 内置 FastMCP（`mcp.server.fastmcp`），装饰器写法是当前主流 | 1.x 内部 API 有过调整（lowlevel 更名、app 装配方式变化），且 `langchain-mcp-adapters` 必须与它版本配套，否则报 anyio cancel scope 错。锁 minor 版本，升级读 changelog |
| dify | Docker 社区版 | 自部署数据自主，无厂商锁定 | docker-compose 升级常伴随数据库迁移——升级前必须备份 volume；插件 API 版本变化会导致自建插件失效 |
| coze | coze.cn / Studio | 国内渠道分发优势（微信生态开箱即用） | 云端平台 UI/API 持续演进，调用以官网文档为准；SDK 锁版本，别裸跟 latest |
| ragas | 最新稳定版 | 评估指标库，指标实现随版本完善 | 指标实现与 LLM judge 的 prompt 随版本变化——同一份黄金集换版本分数可能不可比。评估结果必须记录 ragas 版本与 judge 模型 |
| langfuse | 最新稳定版 | 可观测，可自部署，v3 的 OpenTelemetry 路线成熟 | v2 → v3 集成路径变化（`langfuse.callback` → `langfuse.langchain`）；自部署升级涉及数据库 schema 变更，先备份再看官方 migration guide |
| langchain-mcp-adapters | 跟随 mcp 1.x 与 langchain 版本（以官网最新文档为准） | M11 的客户端桥梁，与 mcp 包强配套 | 与 mcp 版本不配套时报 `Attempted to exit cancel scope in a different task`；两包一起升，别只升一个 |
| fastapi / uvicorn | 最新稳定版（以官网为准） | M12 的服务底座，生态默认 | Starlette/FastAPI 大版本会动 Request API（如 `is_disconnected` 的可用性）；升级后把 SSE 链路完整跑一遍 |

**锁版本三件套**（所有项目通用）：`requirements.txt` 锁死全部直接依赖（含间接依赖用 `pip freeze` 兜底）；每个项目独立 venv；每完成一个步骤 commit 一次。**升级流程**：读 changelog → 新 venv 试装 → 跑黄金集回归（M12 步骤 7）→ 通过才进主环境。跳过回归的升级等于闭眼合入。

### 按岗位方向的版本组合速查

| 方向 | 必锁组合 | 说明 |
|------|----------|------|
| RAG 应用 | openai 1.x + langchain + langgraph + ragas + langfuse | 评估与可观测是 RAG 岗位的差异化证据，ragas 与 langfuse 别省 |
| Agent / 工作流 | openai 1.x + langgraph（0.2+/1.x）+ langchain-mcp-adapters + mcp 1.x | checkpointer 与 MCP 是深挖高发区，版本要能讲清取舍 |
| 多智能体 | pyautogen 0.2.x **或** autogen-agentchat 0.4+（二选一）+ metagpt 0.8+ | 两套 AutoGen API 不兼容，选定一条线，简历上写清用的是哪套 |
| 平台提效 | dify Docker 社区版 + coze（cloud/Studio） | 平台重点是操作熟练度与 API 打通，版本跟官网稳定通道 |

**环境管理提醒**：本机多版本 Python 共存时，`python` 与 `pip` 可能不是一家——永远用 `python -m pip install` 装包，用 `python -V` 确认解释器；Windows 上 `python` 若指向微软商店 stub，去设置里关掉「应用执行别名」再建 venv（对应 M0 环境搭建）。

---

## 二、常见问题 FAQ（含反追问预备）

### Q1：六个框架先学哪个？

**答**：LangChain + LangGraph 打底（语法通用、面试深挖点集中），Dify 或 Coze 二选一提效（建议都会基础操作），AutoGen / MetaGPT 按目标岗位选修。全部「熟悉」不现实也不必——招聘方要的是能力迁移能力。

**反追问预备**：
- 「LangChain 1.0 之后还要单独学 LangGraph 吗？」→ 要。1.x 的 `create_agent` 是单 Agent 快捷入口；LangGraph 的状态图、checkpointer、interrupt、子图是编排复杂工作流的地基，两者解决不同层次的问题，详见 [M5](M5-LangChain实战.md) 与 [M6](M6-LangGraph实战.md)。
- 「你简历写熟悉 LangGraph，讲讲 checkpointer 有哪几种？」→ MemorySaver（开发调试）、SqliteSaver（单机持久化）、PostgresSaver（生产，水平扩展的前提）；选型看部署形态，我们生产用 PostgresSaver，详见 [M12](M12-生产级部署与LLMOps.md)。

### Q2：低代码平台（Dify / Coze）会被代码方案取代吗？

**答**：不会。平台解决「快」（验证想法、非研发团队可用、内置运维），代码解决「深」（复杂逻辑、性能、深度定制）。成熟团队是两者混用：平台做内部工具与验证，代码做核心链路。面试中能讲清这条边界是加分项。

**反追问预备**：
- 「Dify 的知识库检索是什么原理？能调什么参数？」→ 关键词 + 向量混合检索，TopK、相似度阈值、重排开关可调（具体以官网版本为准）；我们调参时观察过答非所问率的变化，参数不是默认就好。
- 「Dify 和 Coze 的知识库，底层 embedding 能换吗？」→ 可以换模型，但换了必须重建索引——新旧向量空间不兼容，混检等于污染检索；换之前先备份知识库，换完重跑测试集（以官网版本能力为准）。
- 「平台做的应用怎么迁移/导出？」→ 提示词与配置可导出，但工作流编排和平台特性强绑定——选平台时就要评估退出成本，核心链路别把鸡蛋放一个篮子。

### Q3：一定要学多智能体吗？

**答**：视岗位。多数生产场景单 Agent + 好工具 + 好工作流已够用；多智能体适合任务天然可并行拆分、或需要角色化视角碰撞的场景（代码评审、方案设计）。学习它的价值在于理解协作范式，而非到处套用。

**反追问预备**：
- 「supervisor 模式怎么实现路由？」→ 两种：LLM 决策下一步（灵活但难测）或规则路由（可测试）；生产常先规则后 LLM，演进路径和理由要能讲清。
- 「多智能体一定比单 Agent 好吗？举反例。」→ 不一定。角色间信息有损耗、成本翻倍、错误会传导放大；简单任务单 Agent 更稳更便宜——复杂度应该由问题决定，不是由简历决定。

### Q4：没有 OpenAI API 怎么办？

**答**：三条路：DashScope / DeepSeek / GLM 等国产接口（OpenAI 兼容协议，改 `base_url` 与模型名即可，代码几乎不动）；申请各平台免费额度；本地 Ollama 跑开源模型（qwen 等，适合开发期调试，生产需评估吞吐）。

**反追问预备**：
- 「DeepSeek 兼容层踩过什么坑？」→ `base_url` 要带 `/v1`；模型名写全（如 `deepseek-chat`）；function calling 的支持度与字段细节和官方有差异，联调时逐个验；并发有限流，生产必须配退避重试（[M12](M12-生产级部署与LLMOps.md) 四件套）。
- 「GLM / Qwen 的兼容层和 DeepSeek 有区别吗？」→ 协议层面都是 OpenAI 兼容，差异在模型名规则、上下文长度、function calling 的字段细节和限流策略；联调用同一份测试提示词逐个验，别假设「兼容」等于「行为一致」。
- 「本地 Ollama 生产能用吗？」→ 可以，但要对齐 SLA：吞吐、并发、显存占用、量化掉点都要评估；适合内部工具与开发调试，对外高并发建议 API 或 vLLM 自部署。

### Q5：Agent 和 Workflow 到底有什么区别？

**答**：Workflow 的路径由人预先定义（确定性、可测试、成本可控）；Agent 的路径由模型动态决定（灵活、难测试、成本浮动）。经验法则：流程能画成固定流程图就用 Workflow；只有当「下一步依赖上一步的未知结果」时才需要 Agent。滥用 Agent 是新手最常见误区。

**反追问预备**：
- 「你们线上哪个场景用了 Agent、哪个用了 Workflow？」→ 工单分类 + FAQ 回复是 Workflow（M12 的图节点固定）；开放式调研用 Agent。按确定性分级，别一刀切。
- 「Agent 不可测试的问题怎么解？」→ 黄金集回归 + 评估指标 + trace 观测（M12 步骤 7）——把「不可测」变成「概率可度量」，这也是敢改提示词的前提。

### Q6：RAG 效果不好，按什么顺序排查？

**答**：先看检索（拿问题直接查向量库，人工看 top-k 里有没有正确答案片段）→ 再看生成（把正确片段手动塞进提示词，看模型能否答对）→ 最后定位是切分问题、检索问题还是提示词问题。多数「RAG 不准」实际是「检索就没召回到」，盲目调提示词是白费功夫。

**反追问预备**：
- 「怎么量化检索质量？」→ 召回率@k、MRR；RAGAS 的 context_precision / context_recall；用离线黄金集保证可复现，详见 [M3](M3-RAG全链路与评估.md) 与 [M12](M12-生产级部署与LLMOps.md)。
- 「重排模型怎么选？」→ 看延迟预算与准确率增益的交换：bge-reranker 类开源模型可自部署，API 类省心；上不上用 A/B 数据决定，别凭感觉。
- 「检索没问题但生成跑偏，还能查什么？」→ 查上下文拼装环节：top-k 顺序、片段去重、超长截断、消息结构是否把资料放在了模型看得见的位置；用 Langfuse 调出当次请求的完整输入，肉眼对一遍比猜快得多。

---

## 三、版本与环境常见坑与排查

| 现象 | 根因 | 解法 |
|------|------|------|
| `pip install` 成功但 import 失败 | 包装进了系统 Python 而非 venv；或多版本 Python 共存，pip 与 python 不是一家 | 先激活 venv 再装；用 `python -m pip install` 确保装进当前解释器 |
| 代码昨天能跑今天崩 | 依赖没锁版本，被间接升级 | requirements.txt 锁死；升级走「changelog → 新 venv 试装 → 跑回归」流程 |
| langchain 0.3 的代码在 1.x 报 AttributeError | 1.0 清理了大量 deprecated API | 按版本分支维护；迁移前先消除全部 deprecation warning，参考官方迁移指南 |
| RAGAS 同一份集两次跑分不一样 | 评估器换版本 / 换 judge 模型；LLM judge 本身有随机性 | 记录 ragas 版本 + judge 模型 + temperature；固定 judge 配置后再比分数 |
| Langfuse 升级后 CallbackHandler import 失败 | v2 → v3 集成路径变化 | 双路径 try/except import（M12 `observability.py` 的写法）；自部署先备份数据库 |
| Dify 升级后知识库检索结果变了 | 版本更新改了检索默认参数或 embedding 模型 | 升级前备份 volume；升级后重跑黄金集对比指标，达标再切流 |
| MCP Server 在别人机器上跑不起来 | 传输/端口/依赖差异，或 npx / Node 版本太老 | 锁定 Server 版本与 Node ≥ 18；随项目提供 requirements 与一键启动脚本 |
| Coze/Dify API 调用报 429 | 超出平台速率配额，硬重试会更糟 | 指数退避 + 抖动；调用侧队列削峰；按平台规则申请提额（配额与计费以官网为准） |

---

## 四、升级演练记录模板

每次真实升级都按这个模板留档——它既是团队交接文档，也是面试「讲一次你排查依赖问题」的现成素材（见第七节面试考点 Q5）：

```markdown
# 升级演练：<组件> <旧版本> → <新版本>  日期：<YYYY-MM-DD>
## 动机
<为什么要升：安全补丁 / 新功能 / 上游要求>
## 变更范围
- 直接升级：<包名@版本 → 包名@版本>
- 连带影响：<哪些包被间接带上，是否有 breaking>
## 验证
- [ ] 新 venv 安装成功（pip check 无冲突）
- [ ] 单元/冒烟脚本通过：<脚本名>
- [ ] 黄金集回归通过率：<旧 x/y → 新 x/y>（M12 regression.py）
- [ ] 关键链路手测：<如 SSE 流式、interrupt/resume、MCP tools/list>
## 断点记录
<现象 → 根因 → 修法，逐条列；没有就写「无」>
## 回滚方案
<旧 requirements.txt 存档路径；数据库/volume 备份位置>
## 结论
<建议合入 / 暂缓，理由一句话>
```

---

## 五、自检清单

- [ ] 主项目有锁版本的 `requirements.txt`，在干净 venv 里 `pip install -r` 能完整复现
- [ ] 能说出项目三个关键库「为什么锁这个版本、升级最可能断在哪」
- [ ] 评估/回归结果里记录了 ragas、langchain、judge 模型的版本号
- [ ] 升级任何依赖前，先在独立 venv 试装并跑通黄金集回归，通过才进主环境
- [ ] `.env` 已进 `.gitignore`，且用 `git log -p` 搜过 key/token/secret，历史里无密钥
- [ ] 面试前把本章版本表过一遍，能讲清 langchain / langgraph 两条版本线的取舍与迁移成本
- [ ] 最近一次升级按第四节的模板留了档，断点与回滚方案可追溯

---

## 六、延伸练习

1. 给主项目写一份 `upgrade_check.md`：列出全部直接依赖 + 锁版本理由 + 升级检查点，直接当团队交接文档用。
2. 做一次真实升级演练：在新 venv 装最新版依赖，跑黄金集回归，记录断点与修复过程——这份记录本身就是面试素材。
3. 把 FAQ 的六个反追问各写一段 30 秒答案，录音自测；卡壳的回到对应模块补，再讲一轮。

---

## 七、面试考点

**Q1：你的项目为什么锁这些版本？升级怎么保证不崩？**
30 秒骨架：锁版本是为了可复现和可回滚；升级安全靠流程不靠运气——读 changelog、隔离环境试装、黄金集回归（M12 步骤 7）三道闸；举一个自己项目里的真实例子更有说服力。

**Q2：RAGAS 分数受哪些因素影响？怎么保证可比？**
30 秒骨架：三个变量——ragas 版本、judge 模型与其 temperature、测试集本身；控制变量再比分数，报告里必须记录这三项。被问住反而是展示严谨度的机会。

**Q3：langchain 0.3 和 1.x 你怎么选？**
30 秒骨架：新项目上 1.x（create_agent 统一入口、生态向前）；存量 0.3 项目不硬迁，先消 deprecation warning，按迁移指南渐进；核心标准是「团队维护成本」，不是版本号新旧。

**Q4：评估集指标很好，线上效果差，可能是什么原因？**
30 秒骨架：三个高频原因——测试集过拟合（同一份题调提示词）、测试集与真实分布不一致（缺边界与脏数据）、线上链路多出评估没覆盖的环节（检索参数变了、历史拼接方式不同）。对策：补充真实 badcase、评估前移到链路每一层、线上抽检闭环。

**Q5：讲一次你排查依赖问题的完整过程。**
30 秒骨架：按「现象 → 定位 → 根因 → 修复 → 预防」五步讲：现象（什么报错）、定位（隔离变量：新 venv 复现）、根因（哪个包被间接升级/版本不配套）、修复（锁版本或对齐配套）、预防（锁版本 + 回归流程）。有条理比速度快重要。

---

## 结语

这份大纲与教程的主线只有一句话：**框架是工具，能力是地图**。Dify、Coze、LangChain、LangGraph、AutoGen、MetaGPT 六个名字背后，是「上下文工程、Agent 架构、工作流编排、工具调用、多智能体协作、RAG 与记忆、生产化」这一套不变的能力栈。按四周路线走完 13 个模块，做出三个级别的项目，你就拥有了把招聘要求翻译成简历与面试语言的完整证据链。
