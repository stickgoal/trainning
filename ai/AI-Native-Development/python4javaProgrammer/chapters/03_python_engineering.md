# 第三章：Python 工程化

> **本章目标**：从"能写单文件脚本"跨到"能把代码组织成真实项目"。
>
> 覆盖：**代码怎么组织成模块**（3.7）、**项目入口**（3.1）、**依赖管理**（3.3–3.5）、**工程化工具**（3.8–3.12）。
>
> Java 类比：本章 ≈ Maven 工程结构 + `pom.xml` + JUnit + Checkstyle/Spotless + `application.yml` + 日志框架。

---

## 导读

第 2 章结束时你能写出一个 100 行内解决问题的脚本。但脚本长到 500 行、被第二个文件 import、需要别人接手时，就会遇到四个问题：

| 问题 | 本章对应 |
|---|---|
| 代码该拆几个文件？目录怎么摆？ | 3.1 项目入口 + 3.7 目录结构 |
| 依赖怎么钉住版本、别人怎么一键装起来？ | 3.3 venv + 3.4 pip/uv + 3.5 pyproject.toml |
| 密钥、数据库地址这些配置放哪？ | 3.6 环境变量与 .env |
| 怎么保证代码不出低级错误、能自动测？ | 3.8 日志 + 3.9 pytest + 3.10 ruff/mypy + 3.11 pre-commit |

> **阅读顺序建议**：急着跑起来就先看 3.3–3.5（装环境）；准备认真写项目了，再回头补 3.7 之后。

---

## 3.1 项目入口：从脚本到项目

第 2 章的脚本入口是这一行：

```python
if __name__ == "__main__":
    sys.exit(main())
```

真实项目的入口还要多回答三个问题：**代码放哪、怎么被调用、配置从哪来。**

### 3.1.1 三种入口形态

| 形态 | 启动方式 | 适用场景 |
|---|---|---|
| 单文件脚本 | `python tool.py` | 一次性任务、运维小工具（第 2 章） |
| 包 + 模块入口 | `python -m mypkg.main` | 多个文件复用逻辑，还没到"服务"的程度 |
| 应用 / 服务 | `uvicorn myapp.main:app` | 常驻服务，见第五章 FastAPI |

### 3.1.2 `python mypkg/main.py` 和 `python -m mypkg.main` 的区别

这个区别是新手最容易踩的坑，值得单独记：

| | `python mypkg/main.py` | `python -m mypkg.main` |
|---|---|---|
| 加入 `sys.path` 的目录 | `mypkg/` | 当前工作目录（包的**上一级**） |
| `mypkg` 本身能否被识别为包 | 否 | 是 |
| 包内相对导入 `from .utils import x` | **报错** ImportError | 正常工作 |

结论：**只要项目拆成了包，就用 `-m` 形式启动**。这也是为什么很多项目在文档里写 `python -m myapp` 而不是 `python myapp/__main__.py`。

### 3.1.3 为什么代码要放进 `src/`

两种摆法都常见：

```
# 扁平布局                          # src 布局（推荐）
myapp/                              src/
├── myapp/                          └── myapp/
│   ├── __init__.py                     ├── __init__.py
│   └── core.py                         └── core.py
└── tests/                          tests/
    └── test_core.py                    └── test_core.py
```

src 布局多一层目录，换来一个实实在在的好处：**在开发目录下 `import myapp` 时，Python 只能找到 `src/myapp`，绝不会误 import 到当前目录下的同名文件**。

扁平布局下，你在项目根目录跑 `pytest`，`import myapp` 可能导入的是源码目录（而不是安装后的版本）——测试通过但打包后失败，这类问题极难排查。`taskflow/` 用的就是 src 布局。

> 代价是运行时要多一步：`PYTHONPATH=src uvicorn ...`，或者先装成可编辑包 `pip install -e .`。这是值得付的成本。

### 3.1.4 一个标准项目的入口长相

把三种形态合起来看，一个 Python 项目通常长这样：

```
myapp/
├── pyproject.toml          # 元数据 + 依赖 + 工具配置（3.5）
├── .env.example            # 配置模板（3.6）
├── src/myapp/
│   ├── __init__.py
│   ├── main.py             # 入口：组装依赖、启动服务
│   ├── config.py           # 配置读取
│   ├── core/               # 基础设施：日志、异常
│   └── services/           # 业务逻辑
└── tests/                  # 测试（3.9）
```

> **一句话**：入口文件只做"组装"（读配置、建对象、启动），不写业务逻辑。业务逻辑放 `services/`——这样测试时可以直接调业务函数，不必启动整个应用。

---

---
## 3.2 Python版本管理：pyenv

pyenv 用于在同一台机器上管理多个Python版本。

```bash
# 安装pyenv（Linux/macOS）
curl https://pyenv.run | bash

# Windows推荐用 pyenv-win
# PowerShell安装
Invoke-WebRequest -UseBasicParsing -Uri "https://raw.githubusercontent.com/pyenv-win/pyenv-win/master/pyenv-win/install-pyenv-win.ps1" -OutFile "./install-pyenv-win.ps1"; &"./install-pyenv-win.ps1"

# 常用命令
pyenv install 3.12.7          # 安装指定版本
pyenv versions                # 查看已安装版本
pyenv global 3.12.7           # 设置全局版本
pyenv local 3.12.7            # 为当前项目设置版本（生成.python-version文件）

# Java类比: pyenv ≈ SDKMAN! (管理JDK版本)
```
---
## 3.3 虚拟环境：venv

每个项目使用独立的依赖环境，避免全局污染。

```bash
# 创建虚拟环境
python -m venv .venv

# 激活
# Linux/macOS:
source .venv/bin/activate
# Windows PowerShell:
.venv\Scripts\Activate.ps1

# 退出
deactivate

# 查看已安装包
pip list
pip freeze > requirements.txt  # 导出依赖

# Java类比: venv ≈ Maven局部仓库隔离，但更轻量
```
---
## 3.4 包管理：pip 与 uv

### 3.4.1 pip 基础

```bash
pip install fastapi            # 安装包
pip install fastapi==0.115.0   # 指定版本
pip install "fastapi>=0.115.0" # 版本范围
pip install -r requirements.txt # 批量安装
pip uninstall fastapi          # 卸载
pip show fastapi               # 查看包信息
pip list --outdated            # 查看过时的包
```

### 3.4.2 uv：新一代包管理器（推荐）

uv 是 Rust 编写的极速包管理器，兼容 pip 命令，速度快 10-100 倍。

```bash
# 安装uv
# Linux/macOS:
curl -LsSf https://astral.sh/uv/install.sh | sh
# Windows PowerShell:
powershell -ExecutionPolicy ByPass -c "irm https://astral.sh/uv/install.ps1 | iex"

# 常用命令
uv venv                        # 创建虚拟环境（默认 .venv）
uv venv --python 3.12          # 指定Python版本
uv pip install fastapi         # 安装包（兼容pip语法）
uv pip install -r requirements.txt
uv pip list
uv pip freeze

# uv 独有功能
uv sync                        # 根据 pyproject.toml 同步依赖（类似 mvn install）
uv add fastapi                 # 添加依赖到 pyproject.toml
uv add --dev pytest ruff       # 添加开发依赖
uv remove fastapi              # 移除依赖
uv lock                        # 生成 lock 文件（uv.lock）
uv run python main.py          # 在项目环境中运行

# Java类比: uv ≈ Maven/Gradle，但速度极快，pyproject.toml ≈ pom.xml/build.gradle
```
---
## 3.5 项目配置：pyproject.toml

`pyproject.toml` 是 Python 项目的标准配置文件（PEP 518/621），取代 `setup.py`。

```toml
# python4javaProgrammer/pyproject.toml
#
# 本仓库是"教程 + 配套代码"的集合，不以包的形式对外发布，
# 因此只声明【依赖】与【工具配置】——没有 build-system 段。

[project]
name = "ai-native-dev"
version = "0.1.0"
description = "Python+AI开发实战教程项目"
readme = "README.md"
requires-python = ">=3.11"
authors = [
    { name = "Your Name", email = "you@example.com" }
]
license = { text = "MIT" }

# 运行时依赖
dependencies = [
    # Web框架
    "fastapi>=0.115.0",
    "uvicorn[standard]>=0.30.0",
    # HTTP客户端
    "httpx>=0.27.0",
    # 数据校验
    "pydantic>=2.0",
    "pydantic-settings>=2.0",
    # AI框架
    "langchain>=0.3.0",
    "langchain-openai>=0.2.0",
    "langchain-community>=0.3.0",
    "langgraph>=0.2.0",
    "llama-index>=0.12.0",
    "chromadb>=0.5.0",
    # 工具库
    "python-dotenv>=1.0",
    "loguru>=0.7.0",
]

# 可选依赖（按功能分组）
[project.optional-dependencies]
dev = [
    "pytest>=8.0",
    "pytest-asyncio>=0.24",
    "pytest-cov>=5.0",
    "httpx>=0.27.0",  # 测试客户端
]
lint = [
    "ruff>=0.6.0",
    "mypy>=1.11",
]
docs = [
    "mkdocs-material>=9.0",
]

# Ruff配置
[tool.ruff]
target-version = "py311"
line-length = 100

[tool.ruff.lint]
select = [
    "E",    # pycodestyle errors
    "W",    # pycodestyle warnings
    "F",    # pyflakes
    "I",    # isort
    "B",    # flake8-bugbear
    "C4",   # flake8-comprehensions
    "UP",   # pyupgrade
    "N",    # pep8-naming
    "SIM",  # flake8-simplify
]
ignore = ["E501"]  # 行长度由formatter处理

[tool.ruff.format]
quote-style = "double"
indent-style = "space"

# pytest配置
[tool.pytest.ini_options]
testpaths = ["tests"]
python_files = "test_*.py"
python_functions = "test_*"
asyncio_mode = "auto"
addopts = "-v --tb=short --strict-markers"

# mypy配置
[tool.mypy]
python_version = "3.11"
warn_return_any = true
warn_unused_configs = true
disallow_untyped_defs = false  # 渐进式类型检查
ignore_missing_imports = true
```

> **本仓库的实际配置**：上面是一份通用模板。本教程仓库根目录的 `pyproject.toml` 与此基本一致，两处差异是：① 不做打包，因此没有 build-system / hatch 配置；② `testpaths` 指向 `taskflow/tests`。装依赖统一用根目录的 `requirements.txt`。

### 3.5.1 完整项目初始化流程

```bash
# 1. 创建项目目录
mkdir ai-native-dev && cd ai-native-dev

# 2. 用uv初始化
uv init --python 3.12

# 3. 添加依赖
uv add fastapi uvicorn[standard] httpx pydantic pydantic-settings
uv add langchain langchain-openai langchain-community langgraph
uv add llama-index chromadb python-dotenv loguru
uv add --dev pytest pytest-asyncio pytest-cov ruff mypy

# 4. 生成lock文件
uv lock

# 5. 同步安装
uv sync

# Java类比: 整个流程 ≈ mvn archetype:generate + 修改pom.xml + mvn install
```
---
## 3.6 环境变量管理：.env

```python
# python4javaProgrammer/env_config_example.py

# --- 方式1: python-dotenv（简单直接） ---
# .env 文件
"""
OPENAI_API_KEY=sk-xxxx
DATABASE_URL=postgresql://localhost:5432/mydb
DEBUG=true
APP_ENV=development
"""
from dotenv import load_dotenv
import os

load_dotenv()  # 加载 .env 文件
api_key = os.getenv("OPENAI_API_KEY")
debug = os.getenv("DEBUG", "false").lower() == "true"

# --- 方式2: pydantic-settings（推荐，类型安全） ---
from pydantic_settings import BaseSettings, SettingsConfigDict

class Settings(BaseSettings):
    """应用配置，自动从环境变量/.env文件加载"""
    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        case_sensitive=False,
    )

    # 应用配置
    app_name: str = "AI Native Dev"
    debug: bool = False
    app_env: str = "development"

    # OpenAI
    openai_api_key: str
    openai_model: str = "gpt-4o-mini"

    # 数据库
    database_url: str = "postgresql://localhost:5432/mydb"

    # Redis
    redis_url: str = "redis://localhost:6379/0"

    # ChromaDB
    chroma_persist_dir: str = "./data/chroma"

settings = Settings()
print(f"App: {settings.app_name}")
print(f"Model: {settings.openai_model}")
print(f"Debug: {settings.debug}")

# 方式2优势: 类型校验 + 默认值 + IDE自动补全 + 环境隔离
# Java类比: pydantic-settings ≈ @ConfigurationProperties (Spring Boot)
```
---------
## 3.7 PEP 8 标准目录结构

```
ai-native-dev/
├── pyproject.toml          # 项目配置（依赖、工具配置）
├── uv.lock                 # 依赖锁定文件
├── .env                    # 环境变量（不提交到git）
├── .env.example            # 环境变量模板
├── .gitignore
├── README.md
├── Dockerfile
├── docker-compose.yml
├── Makefile                # 常用命令快捷方式
│
├── src/                    # 源代码根目录
│   └── myapp/      # Python包
│       ├── __init__.py
│       ├── main.py         # 应用入口
│       ├── config.py       # 配置管理
│       │
│       ├── api/            # API层（路由、中间件）
│       │   ├── __init__.py
│       │   ├── deps.py     # 依赖注入
│       │   ├── middleware.py
│       │   └── routes/
│       │       ├── __init__.py
│       │       ├── chat.py
│       │       ├── documents.py
│       │       └── health.py
│       │
│       ├── core/           # 核心基础设施
│       │   ├── __init__.py
│       │   ├── exceptions.py
│       │   ├── logging.py
│       │   └── settings.py
│       │
│       ├── models/         # 数据模型（Pydantic / SQLAlchemy）
│       │   ├── __init__.py
│       │   ├── base.py
│       │   ├── chat.py
│       │   └── document.py
│       │
│       ├── services/       # 业务逻辑层
│       │   ├── __init__.py
│       │   ├── rag_service.py
│       │   ├── agent_service.py
│       │   └── document_service.py
│       │
│       ├── ai/             # AI组件
│       │   ├── __init__.py
│       │   ├── chains/     # LangChain链
│       │   ├── graphs/     # LangGraph图
│       │   ├── indexes/    # LlamaIndex索引
│       │   └── tools/      # 自定义工具
│       │
│       └── utils/          # 工具函数
│           ├── __init__.py
│           └── http_client.py
│
├── tests/                  # 测试目录
│   ├── __init__.py
│   ├── conftest.py         # pytest fixtures
│   ├── unit/
│   │   ├── test_models.py
│   │   └── test_services.py
│   ├── integration/
│   │   ├── test_api.py
│   │   └── test_ai.py
│   └── fixtures/           # 测试数据
│       └── sample.pdf
│
├── data/                   # 数据目录
│   ├── uploads/            # 上传文件
│   └── chroma/             # ChromaDB持久化
│
├── scripts/                # 脚本
│   ├── start.sh
│   └── start.ps1
│
└── docs/                   # 文档
    └── architecture.md
```

> **Java类比**：`src/myapp/` ≈ `src/main/java/com/company/project/`，`tests/` ≈ `src/test/java/`
---
## 3.8 日志管理：loguru

```python
# src/myapp/core/logging.py
import sys
from loguru import logger
from ..core.settings import settings

def setup_logging() -> None:
    """配置日志系统"""
    # 移除默认handler
    logger.remove()

    # 控制台输出（开发环境彩色）
    logger.add(
        sys.stdout,
        level="DEBUG" if settings.debug else "INFO",
        format=(
            "<green>{time:YYYY-MM-DD HH:mm:ss.SSS}</green> | "
            "<level>{level: <8}</level> | "
            "<cyan>{name}</cyan>:<cyan>{function}</cyan>:<cyan>{line}</cyan> | "
            "<level>{message}</level>"
        ),
        colorize=True,
    )

    # 文件输出（按天轮转，保留7天）
    logger.add(
        "logs/app_{time:YYYY-MM-DD}.log",
        level="INFO",
        rotation="00:00",       # 每天轮转
        retention="7 days",     # 保留7天
        compression="zip",      # 压缩旧日志
        format="{time:YYYY-MM-DD HH:mm:ss.SSS} | {level: <8} | {name}:{function}:{line} | {message}",
        encoding="utf-8",
    )

    # 错误日志单独文件
    logger.add(
        "logs/error_{time:YYYY-MM-DD}.log",
        level="ERROR",
        rotation="00:00",
        retention="30 days",
        compression="zip",
        encoding="utf-8",
    )

# 使用示例
# from loguru import logger
# logger.info("用户登录: user_id={}", user_id)
# logger.error("数据库连接失败", exc_info=True)
# logger.debug("请求参数: {}", payload)
```

```python
# src/myapp/core/settings.py
from pydantic_settings import BaseSettings, SettingsConfigDict

class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8")

    # 应用
    app_name: str = "AI Native Dev"
    debug: bool = False
    app_env: str = "development"

    # OpenAI
    openai_api_key: str = ""
    openai_base_url: str = "https://api.openai.com/v1"
    openai_model: str = "gpt-4o-mini"
    embedding_model: str = "text-embedding-3-small"

    # 数据库
    database_url: str = "postgresql://localhost:5432/mydb"

    # ChromaDB
    chroma_persist_dir: str = "./data/chroma"

    # 上传
    upload_dir: str = "./data/uploads"
    max_upload_size: int = 10_485_760  # 10MB

settings = Settings()
```
------
## 3.9 pytest 单元测试

```python
# tests/conftest.py
"""pytest全局fixtures"""
import pytest
from httpx import AsyncClient
from myapp.main import app

@pytest.fixture
async def client():
    """异步测试客户端"""
    async with AsyncClient(app=app, base_url="http://test") as ac:
        yield ac

@pytest.fixture
def sample_document():
    """测试文档"""
    return {
        "title": "Python教程",
        "content": "Python是一种解释型、高级编程语言。",
        "metadata": {"source": "test", "author": "tester"},
    }

@pytest.fixture
def mock_openai_response():
    """模拟OpenAI响应"""
    return {
        "id": "chatcmpl-test123",
        "choices": [{
            "message": {
                "role": "assistant",
                "content": "这是一个测试回复。",
            },
            "finish_reason": "stop",
        }],
    }
```

```python
# tests/unit/test_models.py
"""数据模型测试"""
import pytest
from pydantic import ValidationError
from myapp.models.chat import ChatRequest, ChatResponse

class TestChatRequest:
    def test_valid_request(self):
        req = ChatRequest(
            message="你好",
            session_id="test-001",
        )
        assert req.message == "你好"
        assert req.session_id == "test-001"
        assert req.temperature == 0.7  # 默认值

    def test_empty_message_raises(self):
        with pytest.raises(ValidationError) as exc_info:
            ChatRequest(message="", session_id="test-001")
        assert "message" in str(exc_info.value)

    def test_temperature_range(self):
        with pytest.raises(ValidationError):
            ChatRequest(message="test", session_id="s1", temperature=2.5)
        with pytest.raises(ValidationError):
            ChatRequest(message="test", session_id="s1", temperature=-0.5)

    def test_optional_fields(self):
        req = ChatRequest(message="test", session_id="s1")
        assert req.history == []  # 默认空列表
        assert req.stream is False
```

```python
# tests/unit/test_services.py
"""业务逻辑测试"""
import pytest
from unittest.mock import AsyncMock, MagicMock, patch
from myapp.services.rag_service import RagService

class TestRagService:
    @pytest.fixture
    def rag_service(self):
        return RagService()

    @patch("myapp.services.rag_service.get_llm")
    async def test_query_returns_response(self, mock_get_llm, rag_service):
        mock_llm = AsyncMock()
        mock_llm.ainvoke.return_value = MagicMock(content="测试答案")
        mock_get_llm.return_value = mock_llm

        result = await rag_service.query("什么是Python?")
        assert "测试答案" in result.answer
        assert result.sources is not None

    async def test_query_empty_raises(self, rag_service):
        with pytest.raises(ValueError, match="查询不能为空"):
            await rag_service.query("")
```

```python
# tests/integration/test_api.py
"""API集成测试"""
import pytest

class TestHealthEndpoint:
    async def test_health_check(self, client):
        response = await client.get("/health")
        assert response.status_code == 200
        data = response.json()
        assert data["status"] == "healthy"

class TestChatEndpoint:
    async def test_chat_success(self, client):
        response = await client.post(
            "/api/v1/chat",
            json={"message": "你好", "session_id": "test-001"},
        )
        assert response.status_code == 200
        data = response.json()
        assert "answer" in data
        assert "session_id" in data

    async def test_chat_empty_message(self, client):
        response = await client.post(
            "/api/v1/chat",
            json={"message": "", "session_id": "test-001"},
        )
        assert response.status_code == 422  # Pydantic校验失败
```

运行测试：

```bash
# 运行所有测试
uv run pytest

# 运行指定目录
uv run pytest tests/unit/

# 带覆盖率
uv run pytest --cov=src --cov-report=html

# 只运行失败的测试
uv run pytest --lf

# 并行运行（安装pytest-xdist）
uv run pytest -n auto

# 显示打印输出
uv run pytest -s

# 详细模式
uv run pytest -vv
```
---
## 3.10 代码质量：ruff + mypy

### 3.5.1 ruff：极速Linter + Formatter

```bash
# 检查代码
uv run ruff check .

# 自动修复
uv run ruff check . --fix

# 格式化代码
uv run ruff format .

# 检查特定规则
uv run ruff check . --select E,W,F,I,B

# 排除目录
# 在 pyproject.toml 中配置:
# [tool.ruff]
# exclude = ["data", "scripts", ".venv"]
```

### 3.5.2 mypy：静态类型检查

```bash
# 类型检查
uv run mypy src/

# 严格模式
uv run mypy --strict src/

# 忽略缺失导入
uv run mypy --ignore-missing-imports src/
```

### 3.5.3 pre-commit 钩子

```yaml
# .pre-commit-config.yaml
repos:
  - repo: https://github.com/astral-sh/ruff-pre-commit
    rev: v0.6.0
    hooks:
      - id: ruff
        args: [--fix]
      - id: ruff-format
  - repo: https://github.com/pre-commit/mirrors-mypy
    rev: v1.11.0
    hooks:
      - id: mypy
        additional_dependencies: [pydantic, pydantic-settings]
```

```bash
# 安装pre-commit
uv run pre-commit install

# 手动运行
uv run pre-commit run --all-files
```
---
## 3.11 Makefile：常用命令

```makefile
# Makefile
.PHONY: install dev test lint format type-check clean run

install:
	uv sync

dev:
	uv sync --extra dev

run:
	uv run uvicorn myapp.main:app --reload --host 0.0.0.0 --port 8000

test:
	uv run pytest -v

test-cov:
	uv run pytest --cov=src --cov-report=html

lint:
	uv run ruff check .

format:
	uv run ruff format .

type-check:
	uv run mypy src/

clean:
	rm -rf .pytest_cache .ruff_cache .mypy_cache htmlcov logs/*.log
	find . -type d -name __pycache__ -exec rm -rf {} +
```

```bash
make install    # 安装依赖
make dev        # 安装开发依赖
make run        # 启动服务
make test       # 运行测试
make lint       # 代码检查
make format     # 格式化
make type-check # 类型检查
make clean      # 清理缓存
```
---
## 3.12 多版本Python与CI环境

```yaml
# .github/workflows/ci.yml 示例（仅供参考）
name: CI

on: [push, pull_request]

jobs:
  test:
    runs-on: ubuntu-latest
    strategy:
      matrix:
        python-version: ["3.11", "3.12"]
    steps:
      - uses: actions/checkout@v4
      - name: Install uv
        uses: astral-sh/setup-uv@v3
      - name: Set up Python
        run: uv python install ${{ matrix.python-version }}
      - name: Install dependencies
        run: uv sync --extra dev
      - name: Lint
        run: uv run ruff check .
      - name: Type check
        run: uv run mypy src/
      - name: Test
        run: uv run pytest --cov=src
```

---

## 本章小结

**工具箱速查**：

| 工具 | 用途 | Java 类比 |
|------|------|---------|
| pyenv | Python 版本管理 | SDKMAN! |
| venv | 虚拟环境隔离 | Maven 本地仓库（但隔离更彻底） |
| pip | 包安装（标准工具） | — |
| uv | 极速包管理 + 依赖锁定 | Maven / Gradle |
| pyproject.toml | 项目元数据、依赖与工具配置 | pom.xml |
| .env + pydantic-settings | 配置与环境变量 | application.yml + @ConfigurationProperties |
| loguru | 日志 | Logback + SLF4J |
| pytest | 测试 | JUnit 5 |
| ruff | lint + 格式化 | Checkstyle + Spotless |
| mypy | 静态类型检查 | javac 类型检查 |
| pre-commit | 提交前自动检查 | Git hooks / CI 前置检查 |
| Makefile | 常用命令统一入口 | Maven 生命周期别名 |

**三条最小实践**（哪怕只做这三件，项目质量就上一个台阶）：

1. **每个项目一个 `.venv`**，依赖写进 `pyproject.toml` / `requirements.txt`——不要用全局环境。
2. **密钥和地址走 `.env`**，配置集中到一个 `settings` 对象——代码里不出现硬编码。
3. **装 `ruff` + `pytest`**，提交前跑一遍——格式和基础错误不用人盯。

**下一步**：

| 你的目标 | 去看 |
|---|---|
| 建立 AI 应用的整体认知（技术栈、术语、调用链路） | 第四章 |
| 写 HTTP 服务、做工程分层 | 第五章 FastAPI |
| 用 LangChain / RAG 做 AI 应用 | 第六章 |
| 完整走一遍真实项目 | 第七章 |

---
