# M8 MetaGPT 实战：SOP 驱动的多智能体团队

> 上一模块：[M7 AutoGen 实战](M7-AutoGen实战.md) ｜ 返回：[教程目录](README.md) ｜ 下一模块：[M9 Dify 实战](M9-Dify实战.md)

**模块目标**：学完你能独立完成以下事情——

1. 讲清 MetaGPT 的 SOP 编码范式，并说清它与 M7 中 AutoGen 自由群聊的本质差异
2. 描述 Environment 消息总线、角色订阅/发布、Action 输出 schema 三者的协作机制
3. 用 CLI 一行命令跑通「需求 → PRD → 系统设计 → 代码」全流程，并逐目录解读 workspace 产物
4. 用 `Team.hire(...)` 定制最小团队（ProductManager + Architect，n_round=1）并控制成本
5. 设计并完成一次「哪个角色产出最可用」的人工评审实验，得出可写进简历的结论

**前置依赖**：已完成 M2（理解最小 Agent 循环与消息流转）；环境与密钥管理见 M0。强烈建议先读 M7 AutoGen 实战——本模块与它互为镜像：一个开放对话，一个结构化流水线。
**预计用时**：阅读约 35 分钟 + 动手约 3 小时。

## 一、知识点详解

### 1.1 MetaGPT 是什么：把「公司怎么干活」编码进多智能体

MetaGPT（开源框架，论文《MetaGPT: Meta Programming for a Multi-Agent Collaborative Framework》，ICLR 2024）的核心命题只有一句话：**人类软件公司能高效协作，靠的不是人多，而是 SOP（标准作业程序）；多智能体系统要高效协作，也必须把 SOP 显式编码进去。**

软件公司的 SOP 长这样：产品经理先写 PRD，架构师依据 PRD 出系统设计，项目经理把设计拆成任务清单，工程师按清单写代码，测试按需求验收。每一步的输入都是上一步的**标准化文档**，而不是「口头传话」。

MetaGPT 把这条 SOP 固化成代码：每个角色是一个 Agent，每个环节是一个 Action，每份中间产物是一份落盘的结构化文档。用户给一句自然语言需求（idea），流水线自动跑出 PRD → 系统设计 → 任务拆解 → 代码 + 测试。论文中的关键结论是：相比「无 SOP 的多智能体自由协作」，SOP 驱动的多智能体产出代码的可执行率显著更高——约束流程本身就是质量手段。

用四个问题把它钉牢：

- **是什么**：一个把软件工程 SOP 编码为固定流水线的多智能体框架。
- **解决什么问题**：多智能体协作「各说各话、产物不可消费、过程不可控」的问题。
- **不这样做的后果**：回到 AutoGen 式自由群聊（见 1.2），同一需求两次运行结果差异巨大，产物散落在对话里无法被下游程序消费。
- **内部怎么运转**：Environment 做消息总线，角色订阅/发布，Action 定义带输出 schema 的动作，详见 1.3。

### 1.2 SOP 编码 vs 自由群聊：与 AutoGen 的本质差异

M7 的 AutoGen 是「开会」：几个 Agent 围坐一圈，动态决定谁发言、下一步干什么。MetaGPT 是「流水线」：角色按固定顺序接力，上游产物不齐，下游不开工。这不是风格差异，是范式差异：

| 维度 | M7 AutoGen 自由群聊 | M8 MetaGPT SOP 编码 |
|------|---------------------|---------------------|
| 协作范式 | 开放对话，动态决定发言顺序与下一步 | 固定流程，角色按 SOP 接力 |
| 中间产物 | 以对话消息为主，非结构化，散落在消息历史里 | 结构化文档（PRD、system_design.md、代码文件）落盘到 workspace |
| 上下文传递 | 靠全量消息历史或 summarizer 压缩 | 下游角色只消费上游的标准化产物文件 |
| 输出可控性 | 低，同一需求跑两次结果可能完全不同 | 较高，流程骨架固定，产物格式固定 |
| 质量保障 | 依赖 prompt 约束和人工 review 对话 | Action 输出 schema 硬约束格式，模板化产出 |
| 典型适用 | 探索性任务、开放式问题、快速原型验证 | 需求明确、流程标准化的软件生产 |
| 主要风险 | 跑偏、死循环、话痨烧 token | 流程僵化，单点产物出错会沿流水线传导放大 |

再给一张快速决策表，方便面试和选型时直接引用：

| 你的场景 | 选谁 |
|----------|------|
| 需求明确、流程标准的软件生产流水线 | MetaGPT |
| 探索性研究、开放式问题、快速试错 | AutoGen（M7） |
| 需要人工随时审批、中断的生产工作流 | LangGraph（M6，interrupt 机制） |
| 非技术同学搭建知识库/工作流 | Dify（M9） |

一句话收尾：**AutoGen 把协作交给模型自由发挥，MetaGPT 把协作固化成工程流程。** 前者的上限高、下限低；后者的上限受流程限制、下限有保证。

### 1.3 运行机制：Environment 消息总线 + 角色订阅发布 + Action 输出 schema

MetaGPT 只有三个核心抽象，全部围绕「结构化产物怎么流动」设计：

**Environment（环境）= 消息总线 + 共享记忆池。** 所有角色之间不直接互相调用，只与 Environment 交互：角色把产出 publish 到环境，从环境订阅自己关心的消息。Environment 维护一份共享 memory（消息池），相当于一个带 topic 的 MQ。这样做的好处是解耦：新增一个角色不用改老角色，只要约定好消息类型。

**Role（角色）= 订阅者 + 执行器。** 每个角色声明四件事：profile（我是谁）、goal（我要达成什么）、actions（我能执行哪些动作）、watch（我关注哪些消息/动作的完成事件）。例如 Architect 的 watch 列表里包含「PRD 已发布」，所以 PRD 一落盘，Architect 就被唤醒开始写设计。

**Action（动作）= 带输出 schema 的最小执行单元。** Action 是真正干活的人：声明输入上下文、prompt 模板、输出格式（Pydantic schema 或固定文档模板）。LLM 的原始输出被约束进 schema，再序列化为结构化文档。schema 约束是「SOP 物化」的最后一环——它保证下游拿到的永远是同样形状的输入。

链路示意：

```
用户 idea
    │
    ▼
┌─────────────────── Environment（消息总线 + 共享 memory）───────────────────┐
│                                                                          │
│  ProductManager ──publish PRD──▶ docs/prd/{idea}.md                       │
│                                        │ subscribe                        │
│  Architect ◀───────────────────────────┘                                  │
│     └──publish system_design.md──▶ resources/{idea}/system_design.md      │
│                                        │ subscribe                        │
│  ProjectManager ◀──────────────────────┘                                  │
│     └──publish tasks.md──▶ resources/{idea}/tasks.md                      │
│                                        │ subscribe                        │
│  Engineer ◀─────────────────────────────┘                                 │
│     └──publish code──▶ codes/{idea}/*.py + tests                          │
│                                                                          │
└──────────────────────────────────────────────────────────────────────────┘
```

Action 输出 schema 的示意定义（真实实现见源码 `metagpt/actions/write_prd.py`，不同版本 API 有差异，以官网最新文档为准）：

```python
from pydantic import BaseModel

class PRDOutput(BaseModel):
    """PRD 的结构化 schema：下游只认这个形状"""
    goals: list[str]
    user_stories: list[str]
    requirement_pool: list[str]

class WritePRD(Action):
    name: str = "WritePRD"

    async def run(self, requirement: str) -> PRDOutput:
        prompt = f"基于需求「{requirement}」输出 PRD，严格遵循 schema"
        # 真实框架中由 LLM 层完成 schema 约束与解析，解析失败会重试
        return await self._aask(prompt, PRDOutput)
```

记住这条主线：**Environment 管流动，Role 管分工，Action 管格式。** 三者合起来就是把 SOP 编码进了框架。

### 1.4 四个核心内置角色：职责与产物文档

| 角色 | 职责 | 订阅什么 | 发布什么产物 |
|------|------|----------|--------------|
| ProductManager | 需求分析：目标、用户故事、竞品分析、需求池 | 用户 idea | `docs/prd/{idea}.md`（PRD） |
| Architect | 系统设计：架构选型、模块划分、API 设计、数据设计 | PRD 发布事件 | `resources/{idea}/system_design.md` |
| ProjectManager | 任务拆解：把设计拆成文件级有序任务清单 | system_design 发布事件 | `resources/{idea}/tasks.md` |
| Engineer | 编码实现：按任务清单写代码和测试 | tasks 发布事件 | `codes/{idea}/**.py`、测试文件 |

框架里还有一个 QA Engineer 角色（按需求写测试用例、跑测试），默认主流程不一定 hire，需要时手动加入。常说的「四个核心角色」指前四者。

这份角色表的妙处在于：**每个角色的输入输出都是文件，人和程序可以随时插入流水线任何一环。** 你可以只保留 ProductManager 做「需求生成器」，也可以把 Architect 换成自己的内部架构师 Agent——这就是 SOP 的可定制性。

### 1.5 定位与生产局限：为什么不建议直接上生产

必须把丑话说在前面，四条硬伤：

- **耗时**：一条全流程跑下来通常 20 分钟到 1 小时以上（取决于模型速度和需求复杂度），CLI 长时间无输出是常态。
- **token 成本高**：每个角色都要携带上游产物作为上下文，多轮 Action 反复消耗，一个流程下来费用可观（具体以官网计费为准）。
- **质量不稳定**：强模型（如 gpt-4o 系列）的 PRD/设计基本可用；弱模型容易格式漂移、内容编造，Engineer 产出的代码不保证能运行，同一需求两次运行结果不同。
- **错误传导且无纠偏**：PRD 里一个错，会顺着设计、任务、代码一路放大；流水线上没有人工 interrupt 节点（可对比 M6 的人工审批），错了往往只能整条重跑，且很难定位是哪一环的哪次输出坏的事。

所以结论明确：**生产主力场景不建议直接上 MetaGPT 全自动流水线。** 但它在这些场景依然值得用：

- **学习范式**：它是「SOP 如何落地为多智能体系统」的最佳教材，比任何示意图都直观。
- **SOP 设计参考**：把你们公司真实的软件流程（需求模板、设计评审清单、任务拆解规范）对照它的产物 schema 模板化，价值远超跑通 demo。
- **内部 Demo / 教学演示**：向团队或客户演示「多智能体软件团队」概念，一行命令即可，成本极低。

## 二、动手实践

### 2.0 环境准备

MetaGPT 依赖庞大，务必用独立虚拟环境，别污染 M0 里建好的全局环境。

```bash
# Windows（Git Bash 或 PowerShell）
python -m venv .venv
.venv\Scripts\activate

# macOS / Linux
python3 -m venv .venv
source .venv/bin/activate
```

安装（Python 建议 3.10–3.11；3.12 部分依赖编译易失败，以官网最新说明为准）：

```bash
pip install -i https://mirrors.aliyun.com/pypi/simple/ metagpt python-dotenv
```

项目目录结构：

```
m8_metagpt_demo/
├── .venv/                 # 独立虚拟环境
├── .env                   # 保管密钥，绝不提交（见 M0）
├── .gitignore             # 忽略 .env 与 workspace/
└── team_min.py            # 定制小团队入口（步骤 3 创建）
```

`.env` 样板：

```
# .env —— 只放密钥，不放代码
OPENAI_API_KEY=sk-...
```

`.gitignore` 样板：

```
.env
workspace/
```

注意：MetaGPT 的配置文件是 `~/.metagpt/config2.yaml`（Windows 即 `C:\Users\<你>\.metagpt\config2.yaml`），**它等同于 .env 的地位，同样不要提交到 git**；本项目的 `.env` 用于保管密钥副本和供你自己其他脚本读取。

### 步骤 1：CLI 快速体验全流程

**目标**：不写一行代码，跑通「需求 → PRD → 设计 → 任务 → 代码」全流程，建立对 SOP 流水线的直观体感。

**操作**：先安装并初始化配置。

```bash
pip install -i https://mirrors.aliyun.com/pypi/simple/ metagpt
metagpt --init
```

**预期输出**（示意，实际文案以版本为准）：

```
Config file has been initialized at ~/.metagpt/config2.yaml
```

**操作**：编辑 `~/.metagpt/config2.yaml`，把 `.env` 里的 key 填进去：

```yaml
llm:
  api_type: openai                 # OpenAI 官方或 OpenAI 兼容服务都填 openai
  model: gpt-4o-mini               # 控成本首选；复杂需求可升档 gpt-4o
  base_url: https://api.openai.com/v1
  api_key: sk-...                  # 从 .env 复制，别提交到 git
```

国产模型替换（均为 OpenAI 兼容协议，`api_type` 保持 `openai`，只换 `base_url` 和 `model`）：

| 服务商 | base_url | model 示例 |
|--------|----------|------------|
| DeepSeek | https://api.deepseek.com/v1 | deepseek-chat |
| GLM（智谱） | https://open.bigmodel.cn/api/paas/v4 | glm-4-plus |
| Qwen（阿里百炼） | https://dashscope.aliyuncs.com/compatible-mode/v1 | qwen-plus |

零成本备选：本机 Ollama（读者本机有 qwen3 系列），`base_url: http://localhost:11434/v1`、`model: qwen3` 系列、`api_type: openai`。但本地小模型对 schema 的遵循弱，产物漂移明显，仅适合验证链路，不适合评估质量。

**操作**：一行命令跑全流程：

```bash
metagpt "Create a command-line 2048 game in Python"
```

**预期输出**（示意，关键看角色名依次出现、产物逐个保存）：

```
2026-10-13 10:00:00.000 | INFO | metagpt.team | Team started
2026-10-13 10:00:05.100 | INFO | metagpt.roles.role | ProductManager(to=All): ...
2026-10-13 10:00:11.200 | INFO | metagpt.actions.write_prd | docs/prd/create-a-command-line-2048-game-in-python.md saved
2026-10-13 10:01:30.300 | INFO | metagpt.roles.role | Architect(to=All): ...
2026-10-13 10:01:52.400 | INFO | metagpt.actions.write_design | resources/create-a-command-line-2048-game-in-python/system_design.md saved
2026-10-13 10:02:40.500 | INFO | metagpt.actions.write_tasks | resources/create-a-command-line-2048-game-in-python/tasks.md saved
2026-10-13 10:02:41.000 | INFO | metagpt.roles.role | Engineer(to=All): ...
2026-10-13 10:06:15.600 | INFO | metagpt.actions.write_code | codes/create-a-command-line-2048-game-in-python/game.py saved
2026-10-13 10:06:15.700 | INFO | metagpt.team | Team finished
```

**输出解读**：日志顺序就是 SOP 的执行顺序——ProductManager 的 WritePRD 先落盘，Architect 才被唤醒；每一条 "saved" 都是一个 Action 按 schema 产出的结构化产物。如果中途看不到某个角色名，说明上一环产物没落地，流水线不会往下走。

**常见错误**：Windows 下 `metagpt: command not found`，是 venv 的 `Scripts` 目录没进 PATH，重新激活环境即可；或用 `python -m metagpt "..."` 等价启动。

### 步骤 2：解读 workspace 产物结构——理解 SOP 的钥匙

**目标**：流水线跑完后，能逐目录说清每个产物是哪个角色、按什么 schema 产出的。

**操作**：查看运行目录下生成的 `workspace/`：

```bash
# Windows / macOS / Linux 通用
find workspace -type f | sort
```

**预期输出**（目录名由 idea 生成，做了文件名安全化处理）：

```
workspace/
├── docs/
│   └── prd/
│       └── create-a-command-line-2048-game-in-python.md     # ProductManager 产物：PRD
├── resources/
│   └── create-a-command-line-2048-game-in-python/
│       ├── system_design.md                                 # Architect 产物：系统设计 + API
│       └── tasks.md                                         # ProjectManager 产物：任务拆解
└── codes/
    └── create-a-command-line-2048-game-in-python/
        ├── game.py                                          # Engineer 产物：实现代码
        ├── test_game.py                                     # 测试代码
        └── requirements.txt                                 # 依赖清单
```

逐目录讲解：

- `docs/prd/`：上游唯一的信息源。下游角色不读你的原始需求，只读这个文件——这就是「文档驱动」与 M7「对话驱动」的分水岭。
- `resources/`：设计资产。`system_design.md` 含架构说明与 API 定义；`tasks.md` 把设计拆成文件级任务，是 Engineer 的施工图。
- `codes/`：最终工程。Engineer 按 `tasks.md` 逐个实现并附测试，构成可运行的最小项目。

PRD 片段示例（真实格式，节选自 2048 需求的 PRD）：

```markdown
## 1. Goals
- Build a fully functional command-line 2048 game in Python.
- Provide a simple and intuitive terminal interface with real-time score display.

## 2. User Stories
- As a player, I want to move tiles with arrow keys so that I can play 2048 in the terminal.
- As a player, I want to see my score update in real time so that I can track my progress.

## 3. Competitive Analysis
- Python terminal games: basic implementations exist, mostly lacking animations and score persistence.
- 2048 web versions: rich UI but require a browser.

## 4. Requirement Analysis
The 2048 game should support:
1. Game initialization with two random tiles placed on a 4x4 grid.
2. Tile movement and merging logic in four directions.
3. Win/lose detection and game over handling.
```

**输出解读**：注意这份 PRD 的结构（Goals / User Stories / Competitive Analysis / Requirement Analysis）是**固定的**——换任何需求都是这个骨架。这就是「SOP 的物化」：格式不变，内容随需求填充，所以下游角色才能以固定方式解析它。

### 步骤 3：Team.hire 定制小团队

**目标**：用代码方式只 hire ProductManager + Architect、`n_round=1`，只跑需求与设计两环，把成本和耗时压到最低。

**操作**：创建 `team_min.py`：

```python
import asyncio

from dotenv import load_dotenv
from metagpt.roles import ProductManager, Architect
from metagpt.team import Team

load_dotenv()

IDEA = (
    "Create a JSON-to-CSV command-line converter in Python, "
    "supporting nested JSON flattening"
)


async def main() -> None:
    # Team 默认读取 ~/.metagpt/config2.yaml 里的 llm 配置
    team = Team()
    # 只 hire 两个角色：需求 + 设计；后两环（任务拆解/编码）本次不跑
    team.hire([ProductManager(), Architect()])
    # 预算熔断：费用超过 3 美元直接抛异常，防止失控（具体计费以官网为准）
    team.invest(investment=3.0)
    await team.run(idea=IDEA, n_round=1)
    # 回看消息历史，确认两环都完成
    for msg in team.env.history:
        print(f"[{msg.role}] {msg.content[:120]}")


if __name__ == "__main__":
    asyncio.run(main())
```

运行：

```bash
python team_min.py
```

**预期输出**（示意，目录名由 idea 安全化生成）：

```
[ProductManager] WritePRD 完成，产物：workspace/docs/prd/create-a-json-to-csv-command-line-converter-in-python-supporting-nested-json-flattening.md
[Architect] WriteDesign 完成，产物：workspace/resources/create-a-json-to-csv-command-line-converter-in-python-supporting-nested-json-flattening/system_design.md
```

**输出解读**：因为没 hire Engineer，`codes/` 目录不会出现——这是控成本的两种手段：**hire 列表砍环节**（少雇角色），**n_round 砍轮数**（每环只跑一轮，不让角色反复自我修正）。日常做 SOP 前段实验（验证需求/设计质量）这样跑最省钱。

**常见错误**：`team.run` 的签名在不同版本间可能有出入（0.8.x 支持 `idea=` 关键字参数），报参数错时先查 `metagpt.team.Team.run` 的实际签名，以官网最新文档为准。

### 步骤 4：人工评审实验——哪个角色的产出最可用

**目标**：跑一次全流程，然后回答源稿提出的关键问题：**哪个角色的产出最可用、哪个最需要人工兜底。** 这个结论比跑通流程本身更有价值。

**操作**：用步骤 1 的全流程产物（或重跑一次），按下表逐产物评审，把记录存为 `review_log.md` 放进自己仓库（面试可直接讲）。

评审记录表模板：

| 产物 | 角色 | 完整性(1-5) | 正确性(1-5) | 可直接复用？ | 返工量 | 备注 |
|------|------|------------|------------|--------------|--------|------|
| docs/prd/*.md | ProductManager | | | | | |
| resources/*/system_design.md | Architect | | | | | |
| resources/*/tasks.md | ProjectManager | | | | | |
| codes/*.py + 测试 | Engineer | | | | | |

结论示例（2048 需求的真实体感，你的结论可能不同，以你的表为准）：

| 产物 | 角色 | 完整性 | 正确性 | 可直接复用？ | 返工量 | 备注 |
|------|------|--------|--------|--------------|--------|------|
| docs/prd/*.md | ProductManager | 5 | 4 | 能直接进 Jira | 低 | 结构完整，需求池覆盖全 |
| resources/*/system_design.md | Architect | 4 | 3 | 架构描述可用，API 偏理想化 | 中 | 没定义边界情况 |
| resources/*/tasks.md | ProjectManager | 4 | 4 | 任务拆解可直接用 | 低 | 文件级拆分清晰 |
| codes/*.py + 测试 | Engineer | 3 | 2 | 必须人工读一遍再合 | 高 | 存在导入/边界 bug |

**输出解读**：规律很稳定——**越靠近流程前段（需求/设计）的产物越可用，越靠近后段（编码）越需要人工兜底。** 原因回到 1.3：PRD 只受「模板 schema」约束，格式对就可用；代码要受「编译器和运行时」检验，schema 保证不了正确性。给团队的落地建议：SOP 前段可信任度高，后段（编码）必须保留人工 review 门禁——这和 M12 的评估回归思路一致。

## 三、常见坑与排查

| 现象 | 根因 | 解法 |
|------|------|------|
| Docker 容器内跑 CLI 长时间无任何日志输出 | Python stdout 缓冲 + 容器无 tty，日志全被缓冲住 | 加 `PYTHONUNBUFFERED=1` 或用 `python -u -m metagpt "..."`；本地验证优先，别在容器里 debug |
| 填了 config2.yaml 仍报 401 / api_key 错误 | key 写错层级（平铺在文件顶层而非 `llm:` 子节点下），或 `api_type` 与服务商不匹配 | 确认结构是 `llm: {api_type: openai, api_key: ...}`；国产模型只改 `base_url` + `model`，`api_type` 仍为 `openai` |
| 代码方式配了 LLM_CONFIG / Config 却不生效 | 配置来源分裂：CLI 走 `~/.metagpt/config2.yaml`，代码里另传一份，实际生效的不是你改的那份 | 统一以 `config2.yaml` 为准；代码方式需覆盖时显式构造 Config 传给 Team（API 以官网为准），别两处各改一半 |
| `pip install metagpt` 装几十分钟或编译失败 | 依赖数百个，tree-sitter 等包需本地编译，Python 3.12 兼容性差 | 用阿里云镜像源；固定 Python 3.10/3.11；单个编译失败的包单独装预编译 wheel |
| CLI 跑到一半像卡住不动 | 全流程本身 20 分钟以上，长需求更久；网络慢时单次 LLM 调用可能分钟级 | 先用 2048 小需求验证链路；开 debug 日志看当前停在哪个 Action；确认不是网络问题再怀疑框架 |
| Windows 下 `metagpt: command not found` | venv 的 Scripts 目录没进 PATH | 先 `.venv\Scripts\activate`；或 `python -m metagpt "..."` |
| 只想跑需求+设计，却生成 codes/ 或报缺 PRD | 默认 Team 会 hire 全部角色；或 hire 了 Engineer 但上游产物缺失导致链路断裂 | 显式 `team.hire([ProductManager(), Architect()])`；配合 `n_round=1` |
| 两次运行产物结构差异大 | LLM 采样随机性 + 弱模型不遵守 schema | 固定较强模型（gpt-4o-mini 起步，复杂需求升档）；把解析失败的日志留档复盘 |
| 费用远超预期 | 多角色多轮全量携带上游产物，上下文反复消耗 | `team.invest(3.0)` 设预算熔断；验证阶段一律 n_round=1 |

## 四、自检清单

- [ ] 不看资料，在白纸上画出 MetaGPT 运行链路：idea → Environment → 各角色 Action → 产物文件，并标注每一对 publish/subscribe
- [ ] 用 CLI 跑通一次 2048 全流程，确认 workspace 下 `docs/prd`、`resources`、`codes` 三个目录都有产物
- [ ] 打开生成的 PRD，指出 Goals、User Stories、Requirement Analysis 三节，并说明它们为什么固定是这个结构
- [ ] 运行 `team_min.py`，确认只生成 PRD 和 `system_design.md`，`codes/` 目录不存在
- [ ] 把 `config2.yaml` 的 `base_url` 改成 DeepSeek 或 Qwen 兼容端点，跑通 `team_min.py`，并记录与 OpenAI 的产物差异
- [ ] 完成一次四产物评审，填完评审记录表，写下一句结论：「最可用的是 ___，最需要人工兜底的是 ___」
- [ ] 能脱口而出三条「为什么不建议把 MetaGPT 直接上生产」的理由，并说出三个仍值得用的场景

## 五、延伸练习

1. **需求升档对比实验**：把 idea 从「2048」换成「带单元测试和 README 的 Flask 待办 API」，对比两份 PRD 的完整度差异，记录 gpt-4o-mini 在哪里开始力不从心（需求池变薄？API 设计变粗？）。
2. **自定义 Action 插入 SOP**：参考 `metagpt.actions` 中 WriteCode / WriteTests 的 schema 定义方式，给团队加一个「先写测试再写实现」的环节，观察插入新 SOP 节点后产物结构怎么变。思考：这对应真实公司里的什么流程？
3. **文档驱动混合架构**：把 MetaGPT 产出的 PRD + `system_design.md` 作为上下文，喂给 M2 手写的最小 Agent 循环（或做成 M3 的 RAG 知识库），对比「对话驱动」与「文档驱动」两条路的质量与 token 成本差异——这就是「用 MetaGPT 做设计、用轻量 Agent 做执行」的折中架构。

## 六、面试考点

**Q1：MetaGPT 和 AutoGen 的核心区别是什么？**
30 秒骨架：先定性——「AutoGen 是开放对话协作，MetaGPT 是把软件公司 SOP 编码成固定流水线」。展开两点差异：中间产物不同（非结构化消息 vs 落盘的结构化文档）、可控性不同（动态发言 vs 固定骨架 + 输出 schema）。收尾：所以 MetaGPT 适合需求明确的标准化生产，AutoGen 适合探索性任务。

**Q2：MetaGPT 靠什么保证多智能体协作不跑偏？**
30 秒骨架：三个机制——SOP 固定流程顺序、结构化中间产物（下游只消费上游文档，上下文不无限膨胀）、Action 输出 schema 约束格式。补一句局限显水平：SOP 保证的是流程和格式，保证不了内容正确，所以生产上仍要保留人工评审门禁。

**Q3：Environment 在 MetaGPT 里扮演什么角色？**
30 秒骨架：消息总线 + 共享记忆池；所有角色只与 Environment 交互，不直接互相调用，通过订阅/发布解耦。类比 MQ 的 topic 机制——新增角色不用改老角色，只要约定消息类型。再点一句：这和黑板架构（blackboard architecture）是同一种思想。

**Q4：为什么 MetaGPT 不适合直接上生产？**
30 秒骨架：三条硬伤——耗时与 token 成本高（多角色全量上下文）、质量不稳定（依赖模型能力，弱模型格式漂移、代码不可运行）、错误沿流水线传导且无自动纠偏机制。收尾补适用边界：作为 SOP 设计参考、内部 Demo、教学范式仍有价值。

**Q5：如果让你设计一个多智能体软件团队，你会从 MetaGPT 借鉴什么、避开什么？**
30 秒骨架：借鉴三点——SOP 显式化、结构化中间产物、Action 输出 schema；避开一点——全自动无人审、单链无重试。改进方向：在关键环节插入人工审批（结合 M6 的 interrupt），后段编码接入 M12 的评估回归，用 Dify（M9）这类平台替代自建流水线做非技术场景。
