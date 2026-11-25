# M1 Prompt 工程与结构化输出

> 上一模块：[M0 环境搭建与密钥管理](M0-环境搭建与密钥管理.md) ｜ 返回：[教程目录](README.md) ｜ 下一模块：[M2 手写最小 Agent 循环](M2-手写最小Agent循环.md)

**模块目标**：学完你能独立完成以下事情——
1. 按场景正确装配 system/user/assistant 三角色，说出每个角色放错内容时的后果
2. 对同一任务分别施加角色设定、少样本、思维链、结构化输出四种技术，并用对照实验说清各自解决什么问题
3. 用 `response_format` 两种用法（json_schema 与 pydantic 直传）拿到稳定 JSON，并优雅处理校验失败
4. 用实验说明 temperature 对抽取类与创意类任务的不同影响
5. 实现 `trim_messages` 上下文裁剪与流式输出，并测量首 token 延迟

**前置依赖**：已完成 M0（`agent-lab` 环境与冒烟脚本可用）；额外安装 `langchain-core`（仅用于 `trim_messages`，不装整个 langchain）。
**预计用时**：阅读约 30 分钟 + 动手约 2.5 小时。

---

## 一、知识点详解

### 1.1 消息三角色：system / user / assistant

**是什么**：一次调用传入的消息列表由三种角色组成——`system`（人设与规则）、`user`（任务与数据）、`assistant`（示例的回答半边与历史对话）。

**解决什么问题**：模型本身没有"记忆"和"岗位"，三角色把"长期规则"与"单次任务"分层存放，让同一套规则复用于成千上万次调用。

**不这样做的后果**：规则写在 user 消息里——每次调用重复粘贴、token 浪费，且用户稍一诱导就可能覆盖；示例放在 user 消息里——模型分不清"这是示例还是新任务"。

**内部怎么运转**：模型看到的只是一串 token，角色只是消息包装；`system` 位于序列最前，对后续全部 token 有全局条件作用，位置越靠前影响越稳定。安全实践：`user` 内容永远当**数据**处理，不当指令执行——这是提示注入的防线，详见 [M2](M2-手写最小Agent循环.md) 与 [M12](M12-生产级部署与LLMOps.md)。

| 角色 | 放什么 | 不放什么 | 放错的后果 |
|------|--------|----------|-----------|
| system | 人设、规则、输出格式、少样本示例 | 易变的任务数据 | 规则被用户输入稀释或覆盖 |
| user | 本次任务、待处理数据 | 长期规则 | 每次调用重复付费，行为不稳定 |
| assistant | 少样本示例的回答半边、历史对话、预填充 | 新指令 | 模型把示例当历史事实，行为漂移 |

### 1.2 角色设定：用 system 消息锚定身份与规则

**是什么**：在 system 消息中定义模型的角色、语气、职责边界与输出约束。

**解决什么问题**：同一个基座模型，通过角色设定可以"分化"成面试官、抽取器、客服等不同工种，无需微调。

**不这样做的后果**：模型按训练集的"平均人格"回答——热情、啰嗦、模板化，且每次语气都可能不同；下游解析要靠运气。

**内部怎么运转**：角色设定生效的关键是**约束可检验**。"你是资深面试官"是形容词，模型自由度高；"每次不超过 2 个问题、只提问不回答"是可度量规则，执行稳定性天差地别。写 role 的口诀：身份一句 + 规则 3 条以内 + 输出格式一句。

### 1.3 少样本（Few-shot）：用示例代替形容词

**是什么**：在提示里放 2–8 个"输入 → 期望输出"的完整示例，让模型模仿模式，而不是猜测你的意图。

**解决什么问题**：分类任务的标签体系、输出的字段顺序、分隔符风格——这些用自然语言很难描述准确，一个示例胜过三行说明。

**不这样做的后果**：只写"请输出 JSON"，模型可能包一层 markdown 围栏、加一句"好的"、字段名用中文；下游 `if label == "bug"` 全部失配。注意：**temperature=0 压不住格式漂移**，格式问题靠示例和 schema 解决，不靠温度。

**内部怎么运转**：示例放在 system 消息（而不是 user），一是不会被用户输入覆盖，二是便于前缀缓存复用。示例之间必须格式严格一致——分隔符、换行、引号风格统一，只替换变量内容本身。边界 case 要进示例：普通例子教"是什么"，易错例子教"边界在哪"。

### 1.4 思维链（CoT）：把推理过程显式化

**是什么**：要求模型先输出逐步推理，再给结论。两种形态：zero-shot（"请一步步分析"）与 few-shot（示例里带完整推理过程）。

**解决什么问题**：多步规划、依赖判断、算术类任务，直接要结论容易跳步；显式推理把中间假设摊开，显著提高复杂任务正确率。

**不这样做的后果**：复杂任务漏掉依赖条件（比如"发报表给老板"漏掉"老板邮箱从哪来"）；反过来，简单分类任务上加 CoT 是纯浪费——输出变长、延迟变高、token 变多，还可能把简单问题想复杂。

**内部怎么运转**：CoT 的本质是给模型"草稿纸"，用生成长度换推理深度。两类注意：① 对推理模型（o 系列、deepseek-reasoner 等内置思维链的型号）不要再手写"一步步想"，以各厂商文档为准；② 不想把过程展示给最终用户时，用结构化输出把"推理"与"结论"拆成两个字段，或要求"推理用于内部、只输出结论"。

### 1.5 结构化输出：从"请输出 JSON"到 schema 约束

**是什么**：用 `response_format` 把输出约束为符合 JSON Schema 的 JSON，配 Pydantic 校验，替代脆弱的自然语言请求。

**解决什么问题**：自然语言是建议，schema 是约束。抽取、分类、工具参数这类"要给程序消费"的输出，必须保证形状永远合法。

**不这样做的后果**：靠"请输出 JSON"——围栏、解释文字、字段拼错、数组变字符串，每种失败形态都要写一套解析补丁；下游代码被 JSON 解析异常轰炸。

**内部怎么运转**：两种用法：

| 维度 | json_schema 字典 | pydantic 直传 |
|------|------------------|---------------|
| schema 定义 | 手写 dict，容易与代码脱节 | 复用模型类，一处定义两处受益 |
| 适用范围 | 任意 OpenAI 兼容厂商、任意 SDK 版本 | openai SDK ≥ 1.50（旧版用 `beta.chat.completions.parse`，见步骤 5 注释） |
| 额外能力 | strict 模式精确控制每个字段 | `Field` 描述自动进 schema，校验逻辑复用同一份类定义 |
| 推荐定位 | 跨厂商兜底 | 主力用法 |

strict 模式有硬性要求：`required` 列出全部字段、`additionalProperties: false`、嵌套对象同样遵守。校验失败的处理分三层：**本地层**（`try/except ValidationError`，`errors()` 给出 `loc/type/msg` 三要素定位问题字段）→ **清洗层**（剥代码围栏、去首尾杂文本）→ **模型层**（把坏输出与错误原因回喂，请求按 schema 重新输出，最多重试一次，仍失败则降级并落库人工分析）。注意：schema 约束保证的是**形状合法**，不保证**语义正确**——"五年"被填成 `years: 1` 完全能过校验，关键字段要加业务规则（如 `0 < years < 60`）。

### 1.6 参数语义：temperature / top_p / max_tokens

**是什么**：一组控制采样行为与输出预算的参数，与提示词共同决定"输出长什么样"。

**解决什么问题**：抽取任务要一字不差，创意任务要次次不同——同一套参数不可能两头讨好。

**不这样做的后果**：抽取任务用默认 0.7 产生随机幻觉；创意任务用 0 得到千篇一律的文案；`max_tokens` 给小了，JSON 输出到一半被截断。

**内部怎么运转**：`temperature` 在 softmax 前缩放 logits——越低分布越尖锐（趋于贪心解码），越高越平坦（随机性越大）；`top_p` 是另一种截断思路（只保留累计概率前 p 的候选）。经验法则：二者**选一个调**，同时调会互相打架。`temperature=0` 也不保证跨调用完全一致（批处理与硬件的非确定性），要可复现再加 `seed`（厂商支持情况以官网为准）。

| 参数 | 控制什么 | 经验值 | 备注 |
|------|----------|--------|------|
| temperature | 分布平滑度 | 抽取/分类/工具参数 0；创意 0.7–1.0 | 与 top_p 不叠加调 |
| top_p | 候选集截断 | 常设 1.0 不动 | 需要收窄候选时才调 |
| max_tokens | 输出长度上限 | 预估的 2 倍余量 | 太小会截断结构化输出 |
| seed | 采样种子 | 需要可复现时 | 支持情况以官网为准 |
| 频率/存在惩罚 | 抑制重复 | 默认 0 | 创意场景可小步试验 |

### 1.7 上下文工程：窗口是预算，不是仓库

**是什么**：对进入模型的历史消息做裁剪、摘要、分层，让每一轮调用都带着"最相关的上下文"而不是"全部记忆"。

**解决什么问题**：窗口大小是上限，不是免费仓库——历史每轮重发，token 平方增长；超长上下文还会稀释注意力，关键信息被淹没（lost in the middle）。

**不这样做的后果**：成本失控；第 20 轮时模型"忘了"第 2 轮说过的重要约束；延迟随上下文线性变长。

**内部怎么运转**：`trim_messages` 按策略删除消息直到低于 token 预算。核心参数：`max_tokens`（预算，建议设为窗口的 50–70%）、`strategy="last"`（从最新往旧删）、`include_system=True`（系统提示永远保留）、`start_on="human"`（保证裁剪后首条是用户消息，维护问答配对）、`allow_partial=False`（不允许截断单条内容，宁缺勿滥）、`token_counter`（生产传真实 token 计数器，演示可传近似函数）。更进一步的历史摘要压缩属于记忆分层，在 [M4](M4-记忆与会话状态.md) 展开。

### 1.8 关键取舍与版本差异

| 事项 | 说明 |
|------|------|
| openai SDK 版本 | ≥ 1.50 支持 `create(response_format=Pydantic类)`；更旧版本用 `client.beta.chat.completions.parse`，`pip show openai` 确认版本 |
| langchain-core | `trim_messages` 在 0.3.x 与 1.x 签名一致，均在 `langchain_core.messages`；只装 `langchain-core` 不装全量 langchain |
| 思维链与推理模型 | 推理模型内置思维链，不叠加手写 CoT；各厂商行为以官网文档为准 |
| 模型选择 | 本模块示例默认 `gpt-4o-mini`；国产替换（改 `base_url` + 模型名）见 [M0 步骤 5](M0-环境搭建与密钥管理.md)；零成本练习用本地 Ollama |

---

## 二、动手实践

### 2.0 环境准备

M0 已装 `openai` 与 `python-dotenv`，本模块补一个轻依赖（`trim_messages` 在 langchain-core 里，不必装整个 langchain）：

```bash
pip install -i https://mirrors.aliyun.com/pypi/simple/ langchain-core
```

本模块新增文件：

```text
agent-lab/
├── smoke_test.py            # M0 遗留，继续可用
├── roles_demo.py            # 三角色与角色设定强度
├── fewshot_classifier.py    # 少样本分类器
├── cot_demo.py              # 思维链对照
├── structured_output.py     # 结构化输出全链路
├── temperature_lab.py       # temperature 实验
├── trim_demo.py             # 上下文裁剪
└── stream_demo.py           # 流式输出
```

每个脚本都自包含 `.env` 读取样板，可直接单独运行。

### 步骤 1：消息三角色与角色设定强度实验

**目标**：同一问题 × 三种 system 配置，亲眼看到"没有角色"和"角色写得好"的差距。

**操作**：新建 `roles_demo.py`。

```python
"""roles_demo.py —— 三角色分工与角色设定强度实验。

同一问题 × 三种 system 配置，观察输出差异。
"""
from openai import OpenAI
from dotenv import load_dotenv

QUESTION = "我装不上 Python，帮我看看"

NO_SYSTEM = None
WEAK_SYSTEM = "你是一个助手。"
STRONG_SYSTEM = (
    "你是 Python 安装排障助手。规则："
    "1) 先问操作系统再给步骤；"
    "2) 只回答安装相关问题，其余礼貌拒绝；"
    "3) 回复不超过 100 字。"
)


def ask(client: OpenAI, system: str | None, question: str) -> str:
    messages = []
    if system:
        messages.append({"role": "system", "content": system})
    messages.append({"role": "user", "content": question})
    resp = client.chat.completions.create(
        model="gpt-4o-mini",
        messages=messages,
    )
    return resp.choices[0].message.content


def main() -> None:
    load_dotenv()
    client = OpenAI()
    for label, system in [
        ("无 system", NO_SYSTEM),
        ("弱 system", WEAK_SYSTEM),
        ("强 system", STRONG_SYSTEM),
    ]:
        print(f"=== {label} ===")
        print(ask(client, system, QUESTION))
        print()


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
=== 无 system ===
当然可以帮你！电脑上装不上 Python 确实挺常见的。你能说说具体是什么情况吗？
比如报什么错、用的什么系统？这样我才能更好地帮你排查。

=== 弱 system ===
你好！请问你在安装 Python 时遇到了什么具体问题？我可以帮你一一排查。

=== 强 system ===
你用的是 Windows、macOS 还是 Linux？说一下报错信息，我给你对应步骤。
```

**输出解读**：三档输出的差异不在"知识"而在"行为"——无 system 时模型按平均人格热情寒暄；强 system 下"先问系统、只答安装、100 字以内"三条**可检验规则**全部被执行。角色设定的本质是把不可控的人格替换成可验收的规则。

**常见错误**：
- 规则写成"请专业一点"这类形容词——不可检验，等于没写。
- 规则超过 5 条——互相挤压，模型随机丢一半；控制在 3 条以内，其余下沉到示例。

### 步骤 2：少样本分类器

**目标**：用示例把分类输出稳定成"一个词"，并量化无示例时的格式漂移。

**操作**：新建 `fewshot_classifier.py`。

```python
"""fewshot_classifier.py —— 少样本反馈分类器：有/无示例的稳定性对照。"""
from openai import OpenAI
from dotenv import load_dotenv

# 4 个示例（2 bug + 2 建议），覆盖边界：语气词、功能请求
FEWSHOT_SYSTEM = """你是用户反馈分类器，把反馈分成 bug 或 建议，只输出类别本身。
示例：
输入：打开首页要等 8 秒 → 类别：bug
输入：希望支持深色模式 → 类别：建议
输入：点导出按钮直接闪退 → 类别：bug
输入：能不能加个批量删除 → 类别：建议"""

PLAIN_SYSTEM = "你是用户反馈分类器，把反馈分成 bug 或 建议，只输出类别本身。"

TEST_CASES = [
    "这页面在 IE 浏览器下样式全乱",
    "要能导出 PDF 就完美了",
    "刷新三次有两次白屏",
]


def classify(client: OpenAI, system: str, text: str) -> str:
    resp = client.chat.completions.create(
        model="gpt-4o-mini",
        temperature=0,
        messages=[
            {"role": "system", "content": system},
            {"role": "user", "content": text},
        ],
    )
    return resp.choices[0].message.content.strip()


def main() -> None:
    load_dotenv()
    client = OpenAI()
    for text in TEST_CASES:
        plain = classify(client, PLAIN_SYSTEM, text)
        fewshot = classify(client, FEWSHOT_SYSTEM, text)
        print(f"输入: {text}")
        print(f"  无示例 → {plain!r}")
        print(f"  有示例 → {fewshot!r}")


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
输入: 这页面在 IE 浏览器下样式全乱
  无示例 → '这属于 bug'
  有示例 → 'bug'
输入: 要能导出 PDF 就完美了
  无示例 → '建议'
  有示例 → '建议'
输入: 刷新三次有两次白屏
  无示例 → '这是一个bug反馈'
  有示例 → 'bug'
```

**输出解读**：无示例时分类**结论**大多正确，但输出**格式**漂移（"这属于 bug"、"这是一个bug反馈"），下游 `if label == "bug"` 直接失配；有示例时三次都稳定成单个词。注意这里 temperature 已经是 0——温度压不住格式漂移，示例才是格式约束。生产上如果连"一个词"都不放心，下一步就是 schema 约束（步骤 5）。

**常见错误**：
- 示例分隔符风格不统一（有的用 `→`，有的用 `:`）——模型模仿的是整体模式，风格漂移会被学进去。
- 只给简单例子、不给边界例子——模型在边界 case 上自行发挥；挑示例的原则是"把上周错得最狠的 case 加进来"。

### 步骤 3：思维链对照实验

**目标**：在多步规划任务上，对比"直接要步骤"与"先分析再汇总"的差异。

**操作**：新建 `cot_demo.py`。

```python
"""cot_demo.py —— 思维链实验：多步规划任务，有/无推理过程的差异。"""
from openai import OpenAI
from dotenv import load_dotenv

TASK = "用户想让 Agent 完成：'把上周的销售报表发给我老板'。列出执行步骤。"

DIRECT = "你是任务规划助手，直接列出步骤，不要解释。"
COT = (
    "你是任务规划助手。先分析完成这个任务需要哪些信息与工具、"
    "步骤之间有什么依赖，再列出最终步骤。最后一行以'步骤：'开头汇总。"
)


def plan(client: OpenAI, system: str) -> str:
    resp = client.chat.completions.create(
        model="gpt-4o-mini",
        temperature=0,
        messages=[
            {"role": "system", "content": system},
            {"role": "user", "content": TASK},
        ],
    )
    return resp.choices[0].message.content


def main() -> None:
    load_dotenv()
    client = OpenAI()
    print("=== 直接要步骤 ===")
    print(plan(client, DIRECT))
    print()
    print("=== 先分析再汇总（思维链） ===")
    print(plan(client, COT))


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
=== 直接要步骤 ===
1. 查询上周销售数据
2. 生成销售报表
3. 发送给老板

=== 先分析再汇总（思维链） ===
先分析：需要先确定"上周"的时间范围和销售数据源；报表可能需要先导出文件；
发送前要知道老板的邮箱，这个信息任务里没有，需要查通讯录或向用户确认。
1. 查询上周销售数据
2. 汇总生成报表文件
3. 获取老板邮箱（缺失时向用户询问）
4. 发送邮件并回报结果
步骤：查询数据 → 生成报表 → 确认收件人 → 发送 → 回报
```

**输出解读**：CoT 的价值不是"步骤更多"，而是把**依赖与缺失条件**显式检查出来——直接要步骤时模型默认"老板邮箱"这个未知量不存在，推理后才暴露出它需要额外一步。代价同样可见：输出长了一倍多（token 与延迟同比上升）。结论：按任务复杂度决定是否加 CoT，不默认加。

**常见错误**：
- 在简单分类任务上加"一步步想"——token 翻倍、准确率不变甚至更差（想复杂了）。
- 对内置思维链的推理模型再手写 CoT 指令——重复且可能干扰内部推理，以各厂商文档为准。

### 步骤 4：结构化输出全链路

**目标**：掌握 `response_format` 两种用法，并建立"校验失败三层处理"的完整防线。

**操作**：新建 `structured_output.py`。

```python
"""structured_output.py —— 结构化输出全链路。

覆盖：
1. response_format 用法 A：json_schema 字典（显式、跨厂商）
2. response_format 用法 B：pydantic 模型直传（SDK 自动生成 schema）
3. 校验失败处理：捕获 → 本地清洗 → 错误回喂模型修正
"""
from dotenv import load_dotenv
from openai import OpenAI
from pydantic import BaseModel, Field, ValidationError

MODEL = "gpt-4o-mini"
SYSTEM = "你是简历信息抽取器。把用户文本抽取为结构化数据，只输出 JSON。"


# ---------- 一处定义，两种用法共用 ----------
class Resume(BaseModel):
    name: str = Field(description="姓名")
    years: int = Field(ge=0, le=60, description="工作年限")
    skills: list[str] = Field(description="技能列表")


# 用法 A 的等价 json_schema 字典。
# strict 模式的硬性要求：required 列全部字段、additionalProperties 为 False。
RESUME_SCHEMA = {
    "type": "json_schema",
    "json_schema": {
        "name": "resume_info",
        "strict": True,
        "schema": {
            "type": "object",
            "properties": {
                "name": {"type": "string", "description": "姓名"},
                "years": {"type": "integer", "description": "工作年限"},
                "skills": {
                    "type": "array",
                    "items": {"type": "string"},
                    "description": "技能列表",
                },
            },
            "required": ["name", "years", "skills"],
            "additionalProperties": False,
        },
    },
}


def strip_code_fence(raw: str) -> str:
    """第二层防线：剥掉模型爱加的 markdown 代码围栏。"""
    text = raw.strip()
    for prefix in ("```json", "```JSON", "```"):
        if text.startswith(prefix):
            text = text[len(prefix):]
            break
    if text.endswith("```"):
        text = text[:-3]
    return text.strip()


def extract_by_schema(client: OpenAI, text: str) -> str:
    """用法 A：显式 json_schema 字典，返回原始 JSON 字符串。"""
    resp = client.chat.completions.create(
        model=MODEL,
        temperature=0,
        response_format=RESUME_SCHEMA,
        messages=[
            {"role": "system", "content": SYSTEM},
            {"role": "user", "content": text},
        ],
    )
    return resp.choices[0].message.content


def extract_by_pydantic(client: OpenAI, text: str) -> Resume:
    """用法 B：pydantic 直传，SDK 依据模型字段自动生成 schema。"""
    # 版本说明：openai SDK >= 1.50 支持在 create() 中直接传 pydantic 类；
    # 若你的版本更旧，改用等价的老接口：
    #   resp = client.beta.chat.completions.parse(
    #       model=MODEL, messages=[...], response_format=Resume)
    #   data = resp.choices[0].message.parsed
    resp = client.chat.completions.create(
        model=MODEL,
        temperature=0,
        response_format=Resume,
        messages=[
            {"role": "system", "content": SYSTEM},
            {"role": "user", "content": text},
        ],
    )
    return Resume.model_validate_json(resp.choices[0].message.content)


def repair_with_retry(client: OpenAI, text: str, bad_raw: str) -> Resume:
    """第三层防线：把坏输出与错误原因回喂模型，请求按 schema 重新输出。"""
    messages = [
        {"role": "system", "content": SYSTEM},
        {"role": "user", "content": text},
        {"role": "assistant", "content": bad_raw},
        {
            "role": "user",
            "content": "上一条输出不合法：years 必须是整数、skills 必须是字符串数组。"
            "请只输出修正后的 JSON。",
        },
    ]
    resp = client.chat.completions.create(
        model=MODEL,
        temperature=0,
        response_format=Resume,
        messages=messages,
    )
    return Resume.model_validate_json(resp.choices[0].message.content)


def main() -> None:
    load_dotenv()
    client = OpenAI()

    text = "张三，5 年 Python 后端经验，熟悉 Django 与 PostgreSQL。"

    # 用法 A 与用法 B 应得到等价结果
    raw_a = extract_by_schema(client, text)
    print("用法 A 原始 JSON:", raw_a)
    print("用法 A 解析结果:", Resume.model_validate_json(raw_a))

    data_b = extract_by_pydantic(client, text)
    print("用法 B 直接得到对象:", data_b.model_dump())

    # 校验失败处理：模拟老链路（无结构化输出）拿到的脏数据
    bad_raw = '```json\n{"name": "李四", "years": "五年", "skills": "Python"}\n```'
    print("\n=== 校验失败三层处理 ===")
    try:
        Resume.model_validate_json(bad_raw)
    except ValidationError as e:
        print("第一层·直接解析失败:")
        for err in e.errors():
            print(f"  - loc={err['loc']} type={err['type']} msg={err['msg']}")

    cleaned = strip_code_fence(bad_raw)
    print("第二层·剥离代码围栏后:", cleaned)
    try:
        Resume.model_validate_json(cleaned)
    except ValidationError:
        print("第二层·类型仍不符（years=五年），进入第三层·回喂模型修正")
        fixed = repair_with_retry(client, "李四，五年 Python 后端经验，技能 Python。", cleaned)
        print("第三层·修正结果:", fixed.model_dump())


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
用法 A 原始 JSON: {"name":"张三","years":5,"skills":["Django","PostgreSQL"]}
用法 A 解析结果: name='张三' years=5 skills=['Django', 'PostgreSQL']
用法 B 直接得到对象: {'name': '张三', 'years': 5, 'skills': ['Django', 'PostgreSQL']}

=== 校验失败三层处理 ===
第一层·直接解析失败:
  - loc=('years',) type=int_parsing msg=Input should be a valid integer, unable to parse...
  - loc=('skills',) type=list_type msg=Input should be a valid list
第二层·剥离代码围栏后: {"name": "李四", "years": "五年", "skills": "Python"}
第二层·类型仍不符（years=五年），进入第三层·回喂模型修正
第三层·修正结果: {'name': '李四', 'years': 5, 'skills': ['Python']}
```

**输出解读**：① 两种用法结果等价，差别只在代码组织——pydantic 直传把 schema 定义、约束（`ge/le`）、校验复用收敛到一个类，是主力写法；json_schema 字典留给跨厂商/老 SDK 兜底。② 三层防线各有分工：本地捕获最便宜、清洗能救一半case、模型回喂成本最高放最后；且每层失败都要**落库**，这些 case 是下周优化 prompt 的素材。③ 最重要的一句：schema 保证形状合法，不保证语义正确——`years: 5` 是不是真的 5 年，需要抽样审计与业务规则（`0 < years < 60`）双保险。

**常见错误**：
- strict 模式 400 报错：`required` 漏字段或没写 `additionalProperties: False`，按报错信息补齐即可。
- 把 `response_format` 当"正确性保证"：幻觉填值照样过校验，关键字段必须加业务规则。
- 重试无限循环：最多重试一次，仍失败就降级（默认值/人工队列），别让 Agent 死循环烧钱。

### 步骤 5：temperature 实验

**目标**：用实验数据建立"抽取用低温、创意用高温"的体感，并看清温度不保证确定性。

**操作**：新建 `temperature_lab.py`。

```python
"""temperature_lab.py —— temperature 实验：抽取类 vs 创意类任务。"""
from openai import OpenAI
from dotenv import load_dotenv

EXTRACT_Q = "从这句话抽取金额：'本项目预算 12000 元，周期 3 个月'。只输出数字。"
CREATE_Q = "给一个帮团队自动写周报的 SaaS 起个名字，只要名字。"

TEMPS = [0.0, 0.7, 1.0]
REPEAT = 3


def ask(client: OpenAI, prompt: str, temperature: float) -> str:
    resp = client.chat.completions.create(
        model="gpt-4o-mini",
        temperature=temperature,
        messages=[{"role": "user", "content": prompt}],
    )
    return resp.choices[0].message.content.strip()


def main() -> None:
    load_dotenv()
    client = OpenAI()
    for temp in TEMPS:
        extract = [ask(client, EXTRACT_Q, temp) for _ in range(REPEAT)]
        create = [ask(client, CREATE_Q, temp) for _ in range(REPEAT)]
        print(f"temperature={temp}")
        print("  抽取任务 3 次:", extract)
        print("  创意任务 3 次:", create)


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
temperature=0.0
  抽取任务 3 次: ['12000', '12000', '12000']
  创意任务 3 次: ['周报通', '周报通', '周报通']
temperature=0.7
  抽取任务 3 次: ['12000', '12000', '12000']
  创意任务 3 次: ['周报精灵', '周报侠', '周报小助手']
temperature=1.0
  抽取任务 3 次: ['12000', '12000', '12000']
  创意任务 3 次: ['周报精灵', 'WeeklyPilot', '周报快手']
```

**输出解读**：两个反直觉点——① 抽取任务在 1.0 下三次仍然一致，因为答案空间太小、温度无从发挥；真正难抽取的歧义 case 靠低温只能"少错"，要"不错"得上 schema（步骤 4）。② 创意任务在 0.0 下三次同一个名字，多样性是 0。温度调的是**随机性**，不是正确性；两类任务的推荐值由此而来：抽取/分类/工具参数 0，创意 0.7–1.0。

**常见错误**：
- 同时调 temperature 和 top_p——两个旋钮互相打架，一次只调一个。
- 期待 temperature=0 绝对可复现——服务端批处理与硬件仍有非确定性，要复现加 `seed`（以官网支持为准）。

### 步骤 6：上下文裁剪 trim_messages

**目标**：把一段 12 条历史压回 token 预算内，且系统提示与问答配对不破。

**操作**：新建 `trim_demo.py`。

```python
"""trim_demo.py —— 上下文裁剪：trim_messages 把多轮历史压回预算内。"""
from dotenv import load_dotenv
from langchain_core.messages import AIMessage, HumanMessage, SystemMessage, trim_messages
from openai import OpenAI

SYSTEM = "你是客服助手，基于对话历史回答用户问题。"
MAX_TOKENS = 200  # 裁剪预算（粗略按字符数估算）

ROLE_MAP = {"system": "system", "human": "user", "ai": "assistant"}


def rough_count(messages) -> int:
    """粗略 token 估算：中文约 1 字 1 token，混合文本取字符数近似。"""
    return sum(len(m.content) for m in messages)


def to_openai_messages(messages) -> list[dict]:
    """langchain 消息对象转 OpenAI 字典格式。"""
    return [{"role": ROLE_MAP[m.type], "content": m.content} for m in messages]


def main() -> None:
    load_dotenv()
    client = OpenAI()

    # 构造 6 轮问答的模拟历史
    history = []
    for i in range(1, 7):
        history.append(HumanMessage(content=f"第 {i} 个问题：我的订单 {1000 + i} 为什么还没发货？"))
        history.append(AIMessage(content=f"第 {i} 个回答：订单 {1000 + i} 正在拣货，预计明天发出。"))

    user_input = HumanMessage(content="汇总一下我刚才都问了什么？")
    all_messages = [SystemMessage(content=SYSTEM)] + history + [user_input]

    print(f"裁剪前：{len(all_messages)} 条，估算 {rough_count(all_messages)} token")

    trimmed = trim_messages(
        all_messages,
        max_tokens=MAX_TOKENS,
        token_counter=rough_count,
        strategy="last",      # 从最新往旧删，直到低于预算
        include_system=True,  # 系统提示永远保留
        allow_partial=False,  # 不允许截断单条消息，宁缺勿滥
        start_on="human",     # 裁剪后首条（系统提示之后）必须是 human，维护问答配对
    )

    print(f"裁剪后：{len(trimmed)} 条，估算 {rough_count(trimmed)} token")
    print("保留的消息：")
    for m in trimmed:
        print(f"  [{m.type}] {m.content}")

    # 把裁剪后的消息交给模型，验证链路仍可用
    resp = client.chat.completions.create(
        model="gpt-4o-mini",
        messages=to_openai_messages(trimmed),
    )
    print("模型回答:", resp.choices[0].message.content)


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
裁剪前：14 条，估算 351 token
裁剪后：8 条，估算 192 token
保留的消息：
  [system] 你是客服助手，基于对话历史回答用户问题。
  [human] 第 4 个问题：我的订单 1004 为什么还没发货？
  [ai] 第 4 个回答：订单 1004 正在拣货，预计明天发出。
  [human] 第 5 个问题：我的订单 1005 为什么还没发货？
  [ai] 第 5 个回答：订单 1005 正在拣货，预计明天发出。
  [human] 第 6 个问题：我的订单 1006 为什么还没发货？
  [ai] 第 6 个回答：订单 1006 正在拣货，预计明天发出。
  [human] 汇总一下我刚才都问了什么？
模型回答: 你刚才问了订单 1004、1005、1006 的发货情况，它们都在拣货中，预计明天发出。
```

**输出解读**：裁剪保留了 system + 最近 3 轮 + 最新问题，从 351 压到 192，且边界落在 human 上（问答配对完整）。三个参数各司其职：`include_system` 保护规则不丢、`start_on` 防止出现"孤立的 ai 消息"、`allow_partial=False` 保证不会半句话被切。生产环境把 `token_counter` 换成真实 token 计数（如模型自带的计数接口），预算设为窗口的 50–70%。

**常见错误**：
- 裁掉了 system 提示——`include_system` 没开，模型从此"忘记"自己的人设。
- 边界剩一条孤立 ai 消息——没设 `start_on="human"`，部分模型对以 assistant 开头的序列行为异常。
- 用 `max_tokens` 当精确值——真实 token 与字符数差异很大（中文约 1 字 1 token，英文约 4 字符 1 token），演示可用近似函数，生产必须换真实计数。

### 步骤 7：流式输出

**目标**：把"感知延迟"从总时长压缩到首 token 时间。

**操作**：新建 `stream_demo.py`。

```python
"""stream_demo.py —— 流式输出：测量首 token 延迟，对比非流式总时长。"""
import time

from dotenv import load_dotenv
from openai import OpenAI

PROMPT = "用 200 字介绍 prompt engineering 为什么重要。"


def run_stream(client: OpenAI) -> None:
    t0 = time.perf_counter()
    stream = client.chat.completions.create(
        model="gpt-4o-mini",
        messages=[{"role": "user", "content": PROMPT}],
        stream=True,
    )
    first_token_at = None
    chunks = 0
    for chunk in stream:
        delta = chunk.choices[0].delta.content
        if delta:  # 首个 chunk 可能只含 role，content 为 None
            if first_token_at is None:
                first_token_at = time.perf_counter() - t0
            chunks += 1
    total = time.perf_counter() - t0
    print(f"流式：首 token {first_token_at:.2f}s，总时长 {total:.2f}s，共 {chunks} 个内容 chunk")


def run_blocking(client: OpenAI) -> None:
    t0 = time.perf_counter()
    resp = client.chat.completions.create(
        model="gpt-4o-mini",
        messages=[{"role": "user", "content": PROMPT}],
    )
    total = time.perf_counter() - t0
    print(f"非流式：等待 {total:.2f}s 才看到内容，共 {resp.usage.completion_tokens} 个输出 token")


def main() -> None:
    load_dotenv()
    client = OpenAI()
    run_stream(client)
    run_blocking(client)


if __name__ == "__main__":
    main()
```

**预期输出**：

```text
流式：首 token 0.61s，总时长 2.35s，共 87 个内容 chunk
非流式：等待 2.28s 才看到内容，共 118 个输出 token
```

**输出解读**：非流式下用户盯着白屏 2.28 秒；流式下 0.61 秒就开始出字，主观体验接近"即时响应"。总时长基本不变——流式优化的是**感知延迟**，不是吞吐。若需要流式场景的 token 用量，加 `stream_options={"include_usage": True}`，最后一个 chunk 会带上 `usage`。

**常见错误**：
- `chunk.choices[0].delta.content` 直接拼接报 `AttributeError: NoneType`——首 chunk 常只含 role、工具调用 chunk 也没有 content，必须判空。
- 前端按固定行高渲染——流式内容高度不定，要用流式布局（ markdown 容器自适应）。
- 忘了 `flush=True`——终端里看起来"卡住"其实在缓冲，长任务必须即时刷新。

---

## 三、常见坑与排查

| 现象 | 根因 | 解法 |
|------|------|------|
| "请输出 JSON"仍返回 markdown 围栏或带解释文字 | 自然语言是建议不是约束，模型按聊天习惯输出 | 上 `response_format`；无则 `strip_code_fence` 清洗 + 错误回喂重试 |
| strict json_schema 报 400：要求 `additionalProperties: false` 且全部字段必填 | OpenAI strict 模式的硬性规则 | `required` 列全部字段、补 `additionalProperties: False`，嵌套对象同样遵守 |
| `ValidationError: years 输入应为整数` | 模型把"五年"填进 int 字段——schema 保形状不保语义 | `Field` 描述里写清格式；失败走回喂重试；关键字段加业务规则（如 `0 < years < 60`） |
| temperature=0 两次结果仍不同 | 服务端批处理/硬件的非确定性；且温度不保证正确性 | 要可复现加 `seed`（以官网支持为准）；要确定性靠 schema + 抽取类任务设计 |
| 模型把思维链过程也输出给最终用户 | CoT 指令要求"展示推理" | 结构化输出拆 `reasoning`/`answer` 两字段，或要求"只输出结论"；推理模型则不要手写 CoT |
| 流式 `delta.content` 为 None 报错 | 首 chunk 只含 role；工具调用 chunk 无 content | 每 chunk 判空：`delta.content or ""` |
| `max_tokens` 给小了，JSON 输出一半被截断 | 生成长度预算不足 | 按预估输出长度的 2 倍设；识别截断特征（花括号不闭合）并重试 |
| `trim_messages` 把 system 提示删了或留下孤立 ai 消息 | 没开 `include_system`；没设 `start_on` | `include_system=True` + `start_on="human"`，裁剪后打印首条消息角色验证 |
| 少样本示例分隔符风格不统一 | 示例用 `→`、真实输入没有，模型模仿了错误模式 | 示例与真实输入共用同一模板，只替换变量内容本身 |

---

## 四、自检清单

- [ ] 跑 `roles_demo.py`，diff 三种 system 配置的输出，用一句话说清"强 system 改变了什么"
- [ ] 给 `fewshot_classifier.py` 加一条测试用例"加载太慢了"，确认无示例时格式漂移、有示例时稳定为单个词
- [ ] 删掉 `RESUME_SCHEMA` 里 `required` 的 `years`，复现 strict 模式 400 报错；再把 `years` 的 `type` 改成 `string`，复现类型校验失败
- [ ] 用 temperature 1.0 对创意任务跑 5 次，记录 5 个不同结果；对抽取任务跑 5 次，记录是否仍一致
- [ ] 把 `trim_demo.py` 的 `MAX_TOKENS` 改成 5000，确认一条不删；改成 50，确认只剩 system + 最新 human
- [ ] 跑 `stream_demo.py`，记录首 token 延迟与非流式总时长，向同事解释两者的差距说明了什么
- [ ] 构造 30 条历史（15 轮）喂给 `trim_messages`，验证裁剪后首条非系统消息一定是 human

---

## 五、延伸练习

1. **简历解析器 v1**：把 `structured_output.py` 的 `Resume` 扩展出 `companies: list[str]` 与 `education: str`，喂 5 份不同格式的简历文本，对比 json_schema 与 pydantic 直传两种写法的代码量差异；统计 50 次调用的校验失败率，写下失败 case 的共性。
2. **少样本升级**：给 `fewshot_classifier.py` 的示例从 4 条加到 8 条，重点补 2 条"既是 bug 又像建议"的边界反馈（如"希望能有导出功能，现在只能看不能存"），观察边界 case 的分类变化，总结你的示例挑选原则。
3. **流式 + 裁剪联合作业**：把 `trim_demo.py` 裁剪后的消息交给流式调用，并实现"正在生成"的打点动画效果。思路：chunk 到达时在**同一行**刷新 `正在生成.` / `..` / `...`；注意 Windows Git Bash 的 `\r` 刷新与判空。

---

## 六、面试考点

**Q1：temperature 和 top_p 分别控制什么？什么任务各设多少？**
30 秒骨架：第一句"temperature 在 softmax 前缩放 logits 改变分布形状，top_p 截断候选集，二者选一个调"；中间：抽取/分类/工具参数设 0，创意 0.7–1.0，`max_tokens` 留 2 倍余量防截断；收尾"温度调随机性，schema 才保证确定性，两者解决不同问题"。

**Q2：为什么"请输出 JSON"不可靠？你的生产方案是什么？**
30 秒骨架：第一句"自然语言是建议、schema 是约束，围栏和解释文字靠提示词压不住"；中间：`response_format` 两种用法（pydantic 直传主力、json_schema 跨厂商兜底）+ 校验失败三层处理（本地捕获、剥围栏、错误回喂重试一次）+ 语义校验兜底；收尾"形状合法不等于语义正确，关键字段要加业务规则"。

**Q3：思维链什么时候有用、什么时候有害？**
30 秒骨架：第一句"多步规划与依赖推理有用，简单分类有害"；中间：CoT 把中间假设摊开，能暴露缺失条件（如老板邮箱从哪来），代价是 token 与延迟翻倍；推理模型已内置不要重复要求；收尾"按任务复杂度决定是否加，不默认加"。

**Q4：上下文窗口那么大，为什么还要裁剪？**
30 秒骨架：第一句"窗口是上限、预算是成本，历史每轮重发导致 token 平方增长"；中间：裁剪保留 system + 最近 N 轮，用 `trim_messages` 的 `include_system`/`start_on` 保护规则与配对；超长上下文还有注意力稀释问题；收尾"更进一步的历史摘要在 M4 记忆分层展开"。

**Q5：system / user / assistant 三个角色分别放什么？放错了会怎样？**
30 秒骨架：第一句"system 放规则与人设、user 放任务与数据、assistant 放示例与历史"；中间：示例放 system 防用户覆盖，assistant 预填充可锚定输出格式；用户输入永远当数据不当指令，这是提示注入的防线；收尾"角色即权限边界，三角色分层是 Agent 所有模块的地基"。
