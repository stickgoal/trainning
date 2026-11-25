# Python + AI 开发实战教程

> **面向对象：** 有 3 年以上 Java 经验的程序员
> **核心定位：** 以 Python 技术体系为主体，Java 仅作为类比参考（只在关键概念处用一句话点出）
> **最终交付：** 一个完整可运行的企业智能客服项目（`ai_cs/`）

---

## 目录

| 章 | 标题 | 解决什么 | 产出 |
|---|---|---|---|
| 一 | [Python 安装及配置](chapters/01_install_and_setup.md) | Python 与 VSCode 安装、国内镜像、LLM API 配置 | 能跑起课程全部代码 |
| 二 | [Python 语法基础速览](chapters/02_python_basics.md) | 基本语法 + 标准库脚本套路 | **能写单文件脚本处理问题** |
| 三 | [Python 工程化](chapters/03_python_engineering.md) | 模块组织、项目入口、依赖管理、测试与质量工具 | 能把脚本组织成项目 |
| 四 | [Python AI 开发技术栈速览](chapters/04_ai_stack_overview.md) | 五层技术栈、八个基础术语、一次请求的调用链路 | **建立全局认知** |
| 五 | [FastAPI](chapters/05_fastapi.md) | 沿着一次请求的调用链，从 `create_app()` 骨架到一个可测试的任务 API；**每一层讲完就动手验证** | 能开发简单 Web 项目（`taskflow`） |
| 六 | [LangChain 与高阶 RAG](chapters/06_langchain.md) | LCEL、Agent、LangGraph、**多路召回 / Rerank / 评估** | 能做生产级 RAG |
| 七 | [实战项目 ai_cs](chapters/07_project_ai_cs.md) | 企业智能客服：五层串起来 | 可运行、有测试、有门禁的项目 |

> 附：[Java 程序员 Python 常见困惑 FAQ](chapters/07_project_ai_cs.md#附录--java-程序员-python-常见困惑-faq)（第七章末尾）

**推荐路径**：第一 ~ 三章打基础（能写脚本、能组织项目）→ 第四章建认知 → 第五、六章学核心能力 → 第七章综合实战。

---

## 配套代码

| 章节 | 目录 | 说明 |
|---|---|---|
| 第二章 | `python_basics_demo.py` | 纯标准库可运行，覆盖语法章全部语法点 |
| 第二章 | [`scripts_demo/`](scripts_demo/) | **三个可运行的真实脚本**（词频统计 / CSV 报表 / 日志分析）+ 样例数据 |
| 第三、五、六、七章 | [`examples/`](examples/) | 17 个参考示例（LLM 调用 / LangChain / LangGraph / RAG / 多路召回+Rerank / MCP / A2A / Harness / Skill） |
| 第五、六章 | [`ai_demo/`](ai_demo/) | 教学示例，**零 API Key 可跑**（离线假模型）；`05_rag_advanced.py` 用标准库复现多路召回/RRF/Rerank/评估 |
| 第五章 | [`taskflow/`](taskflow/) | FastAPI 工程化骨架：分层架构 + DI + 中间件 + 85 个测试（覆盖率 97%） |
| 第五章 | [`taskflow/scripts/`](taskflow/scripts/) | **演示脚本**：本地假用户服务（验证外部依赖链路）、路由注册顺序实验 |
| 第七章 | [`ai_cs/`](ai_cs/) | **实战项目**：企业智能客服（LangChain + RAG + 多路召回 + Rerank + 评估门禁） |

### 怎么跑

**第二章的脚本（零依赖，可直接跑）**：

```bash
python python_basics_demo.py
cd scripts_demo && python 01_wordcount.py ../README.md -n 5 --ignore-case
```

**第五、六章的教学示例（复用仓库根目录 `.venv`）**：

```bash
cd ai_demo
../.venv/Scripts/python.exe 01_langchain_basics.py      # 逐个跑 01~05
```

**第五章的项目**：

```bash
cd taskflow
PYTHONPATH=src uvicorn taskflow.main:app --reload       # 启动
pytest -q                                               # 跑测试（85 passed）

# 跟着第五章逐层写代码时，每写完一层就起服务、curl 测一下：
PYTHONPATH=src uvicorn taskflow.main:app --reload      # 起服务，浏览器开 /docs 自己点
python scripts/fake_user_service.py                     # 本地假用户服务（验证外部依赖链路）
python scripts/demo_route_order.py                      # 路由注册顺序实验
```

**第七章的实战项目**（需 `DEEPSEEK_API_KEY` 与 `HF_ENDPOINT`）：

```bash
cd ai_cs
python scripts/ingest.py                                # 建库
python -m pytest tests/test_rag_offline.py -s           # 离线检索测试（不耗 Key）
uvicorn src.api.app:app --port 8100                     # 起服务
python scripts/evaluate.py --verbose                    # 评估 + 门禁
```

---

## 仓库自包含说明

本仓库可独立发布，**不依赖任何外部目录**：

| 内容 | 位置 |
|---|---|
| 教程正文（第一 ~ 七章） | `chapters/` |
| 语法演示（零依赖） | `python_basics_demo.py` |
| 脚本实战三例（零依赖） | `scripts_demo/` |
| 参考示例 17 个 | `examples/` |
| 教学示例（免 Key） | `ai_demo/` |
| FastAPI 教学项目 | `taskflow/` |
| 实战项目 | `ai_cs/` |
| 依赖声明 | `requirements.txt`（`pyproject.toml` 为工具配置） |

第一次使用请先按[第一章](chapters/01_install_and_setup.md)建好虚拟环境并安装 `requirements.txt`。
