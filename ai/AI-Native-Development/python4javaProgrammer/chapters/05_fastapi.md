# 第五章：FastAPI —— 从一个空目录到一个可测试的任务 API

> 本章不讲"FastAPI 有这些功能"，而是**陪你从零把一个项目建起来**。
> 每一步都会回答三个问题：**为什么要有这一层** / **代码为什么这样写** / **换成 Java 你熟悉的东西是什么**。

---

## 本章导读

### 我们要做什么

构建一个叫 **TaskFlow** 的任务管理 API。它不复杂，但五脏俱全：

| 能力 | 涉及的 FastAPI 知识点 |
|------|----------------------|
| 创建 / 查询 / 更新 / 删除任务 | 路由、路径参数、请求体、状态码 |
| 分页 + 多条件筛选 + 排序 | `Query` 参数校验、查询对象 |
| 状态流转（待办 → 进行中 → 已完成） | 状态机、409 冲突 |
| CSV 批量导入 | 文件上传、`BackgroundTasks` |
| 流式导出 | `StreamingResponse`（SSE） |
| 统一错误格式、请求 ID、限流 | 异常处理器、中间件 |
| 85 个自动化测试 | `TestClient`、依赖覆写、夹具 |

### 为什么选"任务管理"而不是 todo 增删改查

因为纯 CRUD 暴露不出分层架构的价值——Service 层会退化成"直接调 Repository"的转发代码，你会觉得"多这一层干嘛"。加了**状态机**和**跨服务校验**之后，业务规则有了真正的家，分层才有意义。

### 本章怎么讲：跟着一次请求走

很多 FastAPI 教程按"知识点清单"讲：先讲模型、再讲路由、再讲依赖注入……于是你写完了模型，
却**看不到任何效果**——因为框架还没装配起来，连服务都起不了。这一章的排序不一样：

**先让服务跑起来，再沿着一次请求走过的路，把每一层依次长出来。**

一次请求的真实路径是这样的：

```
HTTP 请求
  → 中间件（记请求 ID、限流）
  → 路由匹配（哪个函数负责）
  → 依赖解析（这个函数需要什么：仓储？服务？配置？）
  → Service 执行（业务规则在这里）
  → Repository 取数（数据从哪来）
  → Model 校验 / 序列化（进出系统的闸门都在这里）
  → 异常处理（出错了怎么统一成一种格式）
  → HTTP 响应
```

本章就按这条链路推进。每一步都遵守同一个节奏：

> **讲一层 → 立刻写这一层的代码 → 跑一条命令验证它真的生效了 → 再往下走。**

于是每一节末尾都有 **「✅ 动手验证」**，里面是可以直接复制执行的命令和**真实运行输出**
（不是伪代码，也不是"应该会返回……"）。你随时可以停下来，把命令粘到终端里对照。

### 怎么验证：每加一层，就起服务测一下

你开头那个问题——"模型定义好了，怎么测？"——本章的回答贯穿始终：**别等全部写完，每加一层就把它跑起来。**

FastAPI 起服务极轻：一条 `uvicorn ... &` 加一行 `curl`，几秒就能看到接口真实返回。所以本教程的节奏是——

> 讲完一个知识域（骨架 → API 层 → 服务层 → 仓储层 → 中间件……）→ 起服务 → 用 `curl` 把这条路径走一遍 → 看到真实输出，再往下讲。

| 什么时候 | 怎么验证 | 反馈 |
|----------|----------|------|
| 每讲完一个知识域 | `uvicorn` + `curl` / 浏览器开 `/docs` | 秒级，看到的是真实 HTTP 响应 |
| 写完整个项目 | 5.11 全链路，逐个接口过一遍 | 一次看清所有接口的行为 |
| 想让"以后改了也不会坏" | `pytest`（5.12 集中讲） | 长期保障，不是即时反馈 |

模型层其实最省事：它只是普通 Python，不需要等框架。但这一章我们**始终用"跑起来"来验证**——模型层的"写完立刻能验证"已经在 5.3.2 的 ✅ 动手验证 5-4 里做过了（POST 一个非法 body，当场看到 422）。那才是你交付后会天天干的事。

教程配套两个**演示脚本**（不属于应用本体，只为方便"跑起来"看效果）：

```bash
# 本地假用户服务：验证"调用外部服务"那条链路用（见 5.4 节）
python scripts/fake_user_service.py    # 监听 127.0.0.1:9999

# 路由注册顺序实验：两个最小应用，亲眼看到"顺序错了会怎样"（见 5.2.3 节）
python scripts/demo_route_order.py
```

### 路线图

```
第 1 段：骨架
  5.1  先让服务跑起来   ：最小应用 → create_app() 工厂 → 项目骨架
                          ✅ 验证：uvicorn 起来，curl /health 返回 200

第 2 段：沿着调用链长出每一层（每一层都跑一条命令验证）
  5.2  路由层          ：请求的第一站（先跑通，再谈规范）
  5.3  模型层          ：进出的闸门 —— 写完立刻能验证
  5.4  服务层          ：业务规则的家
  5.5  仓储层          ：把"数据从哪来"隔离出去
  5.6  依赖注入        ：把上面几层接起来 + 生命周期

第 3 段：让工程可用
  5.7  错误处理        ：业务异常 → 统一 JSON
  5.8  中间件/日志      ：横切关注点
  5.9  配置管理        ：12-factor，环境变量优先

第 4 段：把接口做全并验证
  5.10 补全接口         ：分页筛选 / 统计 / 上传 / SSE / 后台任务 / 装配
  5.11 全链路验证       ：起服务，逐个 curl（真实输出）
  5.12 测试            ：单元测试 + 集成测试（真实覆盖率）

第 5 段：上线
  5.13 生产拓展        ：本章没做但上线必须做的事
  5.14 小结            ：14 个关键决策 + 自检清单
```

### 最终目录结构

```
taskflow/
├── pyproject.toml              # 项目元数据 + 依赖 + pytest/ruff/mypy 配置
├── README.md                   # 必须有：pyproject 里 readme 字段指向它
├── .env.example                # 配置模板（进版本库）
├── .env                        # 本地环境变量（不进版本库，需自己从模板复制）
├── .gitignore
├── scripts/                    # 演示脚本（不属于应用本体，只为方便"跑起来"看效果）
│   ├── fake_user_service.py    #   本地假用户服务（演示调用外部服务）
│   └── demo_route_order.py     #   路由注册顺序实验
├── src/taskflow/               # ← src 布局：包在 src/ 下，防止"没安装也能 import"的假象
    ├── __init__.py
    ├── main.py                 # 应用工厂 + lifespan（Spring Boot 启动类）
    ├── core/                   # 基础设施
    │   ├── settings.py         # 配置（@ConfigurationProperties）
    │   ├── logging.py          # 日志（logback 配置）
    │   └── exceptions.py       # 异常体系 + handler（@ControllerAdvice）
    ├── models/                 # 数据模型（DTO / Entity / VO）
    │   ├── base.py             # ApiResponse<T>、Page<T>
    │   └── task.py             # TaskCreate / TaskRecord / TaskRead ...
    ├── repositories/           # 数据访问（@Repository）
    │   └── task_repo.py        # TaskRepository 接口 + InMemoryTaskRepository
    ├── services/               # 业务逻辑（@Service）
    │   ├── task_service.py
    │   └── user_service.py     # 调用外部服务
    ├── api/                    # HTTP 层（@RestController）
    │   ├── deps.py             # 依赖注入声明（@Bean）
    │   ├── middleware.py       # 中间件（Filter / Interceptor）
    │   └── routes/
    │       ├── health.py
    │       └── tasks.py
    └── utils/
        └── http_client.py      # httpx 封装（OpenFeign + Resilience4j）
└── tests/
    ├── conftest.py             # 公共夹具
    ├── unit/                   # 不启 HTTP，直接调 Service
    └── integration/            # 走完整 HTTP 链路
```

**完整代码在 `python4javaProgrammer/taskflow/` 目录下**，本章所有代码块都是从中摘出来的，可以直接跑。

---

## 5.1 先让服务跑起来：最小应用与 `create_app()` 工厂

### 5.1.1 最小应用：8 行，但每一行都有讲究

在讲目录规范之前，先建立一个直观印象。**一个能用的 FastAPI 应用只需要 8 行**：

```python
# main.py
from fastapi import FastAPI

app = FastAPI()

@app.get("/")
async def root() -> dict[str, str]:
    return {"message": "Hello TaskFlow"}
```

启动它：

```bash
python -m uvicorn main:app --reload
```

打开 <http://127.0.0.1:8000/docs>，一个可交互的 Swagger 页面已经躺在那里了。

这段代码里有四个必须理解的点：

**① `app = FastAPI()` 创建的是 ASGI 应用**

`FastAPI` 类本身不监听端口、不处理 TCP。它只是实现了一个约定：

```python
async def app(scope, receive, send): ...
```

这就是 **ASGI**（Asynchronous Server Gateway Interface）协议。`uvicorn` 才是真正监听端口、解析 HTTP、调用这个函数的服务器。

> **Java 类比**：`FastAPI()` ≈ `Servlet 容器里的 DispatcherServlet`；`uvicorn` ≈ `Tomcat`。
> 你写的业务代码从不直接接触 Socket，容器负责把 HTTP 报文翻译成对象再交给你。
>
> 区别在于：Java 的 Servlet 规范是**同步阻塞**的（一个请求一个线程），ASGI 是**异步**的（一个线程用事件循环处理成千上万连接）。这就是 Python Web 框架用 `async def` 的原因——IO 等待期间线程可以去干别的。

**② `@app.get("/")` 是路由注册**

装饰器把函数登记到路由表：`GET /` → `root()`。函数返回值自动序列化成 JSON。

> **Java 类比**：`@GetMapping("/")` + `@ResponseBody`。

**③ 返回类型注解 `-> dict[str, str]` 不是摆设**

FastAPI 的核心机制就建立在这上面：它**读取函数签名**（参数的类型注解 + 返回类型注解），然后自动完成三件事：

1. 从 HTTP 请求里**提取**参数并**校验**类型；
2. 把返回值**序列化**成 JSON；
3. 生成 **OpenAPI 文档**（就是 `/docs` 那个页面）。

> **Java 类比**：Spring MVC 用 `@RequestParam`、`@Valid`、`@ResponseBody` 这些**注解**表达同样的信息。
> FastAPI 用的是 **Python 原生的类型提示**，没有额外发明一套注解体系。
> 这是 Python 生态的典型风格：能复用语言特性就不造轮子。
>
> 代价是：类型注解在 Python 里默认是"提示"，运行时不强制。但 FastAPI 会在运行时**真的按注解去校验**——错了就返回 422。

**④ `async def` 和 `def` 的区别（新手最容易踩）**

| 写法 | FastAPI 的行为 | 适用场景 |
|------|---------------|---------|
| `async def` | 在**事件循环**里直接执行 | 内部有 `await`（数据库查询、HTTP 调用） |
| `def` | 丢进**线程池**执行 | 内部是阻塞的同步代码（老库、CPU 密集） |

关键结论：**`async def` 里不能有阻塞调用**。比如你写了 `async def` 却在里面用 `requests.get()`，整个事件循环会被卡住——所有请求一起变慢。

> **Java 类比**：这就像在 Netty 的 EventLoop 线程里执行 `Thread.sleep()`。犯的是同一类错误，只是 Python 这边更隐蔽。

### 5.1.2 从模块级 `app` 到 `create_app()` 工厂

上面的 `main.py` 里有一行 `app = FastAPI()`。它能跑，但**不应该出现在真实项目里**。
本章从第一行代码起就用**应用工厂函数**：

```python
# src/taskflow/main.py —— 这一节的版本，刻意保持最小
from fastapi import FastAPI


def create_app() -> FastAPI:
    """应用工厂：调用一次，得到一个全新的应用实例。"""
    app = FastAPI(
        title="TaskFlow API",
        description="团队协作任务 API",
        docs_url="/docs",
        redoc_url="/redoc",
    )

    @app.get("/", tags=["根"])
    async def root() -> dict[str, str]:
        return {"name": "TaskFlow API", "docs": "/docs", "health": "/health"}

    @app.get("/health", tags=["健康检查"])
    async def health() -> dict[str, str]:
        return {"status": "ok"}

    return app


# uvicorn 入口：uvicorn taskflow.main:app —— 它需要模块里有一个名为 app 的变量
app = create_app()
```

注意最后一行：**`uvicorn` 只认"模块:变量名"这个路径**，它不认识工厂函数。
所以工厂函数要配一行 `app = create_app()` 当入口——这一行是纯粹的"适配器"，没有别的作用。

**为什么要多绕这一圈？** 三个理由，都是测试逼出来的：

| | 工厂函数 | 模块级 `app = FastAPI()` |
|---|---|---|
| 测试时创建不同配置实例 | ✅ `create_app()` 每次全新 | ❌ 全局单例互相污染 |
| 多次 import 的副作用 | ✅ 无 | ❌ 顶层代码执行多次 |
| 延迟初始化 | ✅ 调用时才初始化 | ❌ import 即初始化 |

具体点说：模块级代码在 `import` 时就执行。测试里 import 了 50 次，就等于初始化 50 次；
而且没有地方能挂"关闭时清理资源"的钩子。工厂函数把这些都变成"由调用方决定"。

后面 5.6 节你会看到它真正的价值：`create_app()` 里会挂 lifespan（启动/关闭钩子）、
中间件、异常处理器、路由，而测试可以拿一份全新的实例、换掉其中任意一个零件。

> **Java 类比**：工厂函数 ≈ `new SpringApplicationBuilder().profiles("test").run()`。
> Spring Boot 测试里 `@SpringBootTest` 会缓存 `ApplicationContext`，本质上也是在管理"应用实例的复用与隔离"。
> 区别在于 Java 用容器管，Python 用普通函数管。

---

### 5.1.3 项目骨架：用 uv 初始化（或纯 pip）

第二章讲过 `uv`，这里直接用：

```bash
# 创建项目骨架（uv 会生成 pyproject.toml / .gitignore / .python-version）
uv init taskflow --package
cd taskflow

# 加依赖
uv add fastapi uvicorn[standard] pydantic pydantic-settings httpx loguru python-multipart

# 加开发依赖（测试与静态检查，生产镜像不装）
uv add --dev pytest pytest-cov ruff mypy
```

没有 `uv` 也完全可以：

```bash
python -m venv .venv
.venv/Scripts/activate          # Windows
# source .venv/bin/activate     # macOS / Linux
pip install "fastapi>=0.115" "uvicorn[standard]>=0.30" "pydantic>=2.7" \
            "pydantic-settings>=2.3" "httpx>=0.27" "loguru>=0.7" "python-multipart>=0.0.9"
pip install pytest pytest-cov ruff mypy
```

> **uv 做了什么**：`uv add` 会解析依赖树、生成/更新 `uv.lock`（锁定每个包的精确版本，类似 `package-lock.json` 或 Maven 的 dependencyManagement），并把依赖写进 `pyproject.toml`。
> `uv.lock` **必须提交到版本库**——它是"在我机器上能跑"的唯一保证。

### 5.1.4 pyproject.toml 逐段解释

这是本项目的 `pyproject.toml`（`taskflow/pyproject.toml`），每一行都有存在的理由：

```toml
[project]
name = "taskflow"
version = "0.1.0"
description = "FastAPI 教学项目：团队协作任务 API"
readme = "README.md"
requires-python = ">=3.11"

# 运行时依赖：只列"直接用到的"，传递依赖交给 uv.lock / pip 解析
dependencies = [
    "fastapi>=0.115",
    "uvicorn[standard]>=0.30",
    "pydantic>=2.7",
    "pydantic-settings>=2.3",
    "httpx>=0.27",
    "loguru>=0.7",
    "python-multipart>=0.0.9",   # 文件上传（multipart/form-data）需要
]

# 开发依赖：测试与代码质量（生产镜像不装）
[project.optional-dependencies]
dev = [
    "pytest>=8.0",
    "pytest-cov>=5.0",
    "ruff>=0.6",
    "mypy>=1.11",
]
```

**为什么每个包都在：**

| 包 | 作用 | 没有它会怎样 |
|----|------|------------|
| `fastapi` | 框架本体 | — |
| `uvicorn[standard]` | ASGI 服务器；`[standard]` 额外装 uvloop、httptools 等加速组件 | 只有 `uvicorn` 也能跑，性能低一些 |
| `pydantic` | 数据校验与序列化 | FastAPI 强依赖，装 fastapi 会自动带上；显式声明是好习惯 |
| `pydantic-settings` | 从环境变量 / `.env` 读配置 | 得手写 `os.getenv()` + 类型转换 |
| `httpx` | 异步 HTTP 客户端 | 调用外部 API 要用；`requests` 是同步的，不能在 `async def` 里用 |
| `loguru` | 日志 | 用标准库 `logging` 也行，但要写二十行配置代码 |
| `python-multipart` | 解析 `multipart/form-data` | 文件上传接口直接报 `Form data requires python-multipart` |

继续看构建与工具配置：

```toml
[build-system]
requires = ["hatchling"]
build-backend = "hatchling.build"

# src 布局：告诉构建后端包在 src/ 下
[tool.hatch.build.targets.wheel]
packages = ["src/taskflow"]

[tool.pytest.ini_options]
# 关键：让 pytest 能直接 import taskflow，无需先 pip install -e .
pythonpath = ["src"]
testpaths = ["tests"]
python_files = "test_*.py"
python_functions = "test_*"
asyncio_mode = "auto"
asyncio_default_fixture_loop_scope = "function"
addopts = "-v --tb=short"
```

三个关键点：

**① `packages = ["src/taskflow"]`** —— 因为用了 src 布局，构建后端不知道包在哪，必须显式告诉它。忘了这行，打包出来的 wheel 是空的（能装，但 `import taskflow` 报错）。

**② `pythonpath = ["src"]`** —— pytest 的搜索路径。有了它，测试直接跑源码，**不用先 `pip install -e .`**。
> 不写这行就得先装：源码改一行，要么重装，要么靠 editable install 的软链。教学项目里 `pythonpath` 更省事。

**③ `asyncio_mode = "auto"`** —— 让 pytest 自动识别 `async def test_xxx()`。否则你得给每个异步测试打 `@pytest.mark.asyncio` 标记。

### 5.1.5 为什么用 src 布局

```
taskflow/
├── src/taskflow/    ← 包在这里
└── tests/
```

而不是：

```
taskflow/
├── taskflow/        ← 包在项目根
└── tests/
```

原因很实在：**根布局下，你在项目根目录跑 `python -c "import taskflow"` 会成功**——因为 Python 会把"当前目录"加进搜索路径。于是你的测试"在自己机器上通过"，但别人 `pip install` 之后跑不通（缺文件没打进包里）。

src 布局下，包不在根目录，**不安装就 import 不到**。问题会在开发阶段立刻暴露，而不是上线后。

> **Java 类比**：Maven 标准目录 `src/main/java` + `src/test/java`。把源码藏在 `src/` 下，正是同一个思路。

### 5.1.6 目录规划：为什么要分这么多层

这是本章最值得先想清楚的事。**分层的唯一目的，是让"变化"被隔离在某一层里。**

| 层 | 职责 | 不许做什么 | 典型变化来源 |
|----|------|-----------|------------|
| `api/` 路由 | 接参数、调 Service、组装响应 | 写业务 `if` | 接口风格改（加字段、改路径） |
| `services/` | 业务规则、状态机、校验 | 碰 HTTP 对象 | 需求改 |
| `repositories/` | 存取数据 | 做业务判断 | 换数据库 |
| `models/` | 数据契约 | — | 字段调整 |
| `core/` | 配置、日志、异常 | 写业务 | 基础设施升级 |

验证分层是否有效的**唯一标准**：换掉某一层的实现，其他层要不要改？

- 内存仓储 → PostgreSQL：只改 `repositories/`，Service 一行不动 ✅
- 加一个新接口：只改 `api/` + Service 加方法，仓储不动 ✅

> **Java 类比**：Controller / Service / Repository 三层，一模一样。
> 差别在 Python 里没有 `@Service` 注解和 IoC 容器——**依赖靠构造函数传进来**（见 5.6）。
> 这反而是好事：依赖关系写在代码里，一眼可见，不用猜容器给你注入了什么。

---

### 5.1.7 ✅ 动手验证 5-1：骨架真的活了

把上面的 `main.py` 放进 `src/taskflow/`（或者先在任意目录试跑），然后：

```bash
cd taskflow
PYTHONPATH=src python -m uvicorn taskflow.main:app --reload --port 8123
```

启动日志（真实输出）：

```
INFO:     Started server process [30652]
INFO:     Waiting for application startup.
INFO:     Application startup complete.
INFO:     Uvicorn running on http://127.0.0.1:8123 (Press CTRL+C to quit)
```

注意 `Waiting for application startup.` 和 `Application startup complete.` 这两行——
它们对应后面 5.6 节要讲的 `lifespan`：应用启动前后有钩子可以挂代码。

三个请求，全部真实输出：

```bash
$ curl -s http://127.0.0.1:8123/
{"name":"TaskFlow API","docs":"/docs","health":"/health"}

$ curl -s -i http://127.0.0.1:8123/health
HTTP/1.1 200 OK
date: Wed, 16 Sep 2026 03:15:56 GMT
server: uvicorn
content-length: 15
content-type: application/json

{"status":"ok"}

$ curl -s -o /dev/null -w "GET /docs -> HTTP %{http_code}\n" http://127.0.0.1:8123/docs
GET /docs -> HTTP 200
$ curl -s -o /dev/null -w "GET /openapi.json -> HTTP %{http_code}\n" http://127.0.0.1:8123/openapi.json
GET /openapi.json -> HTTP 200
```

浏览器打开 <http://127.0.0.1:8123/docs>，你会看到 Swagger 页面里已经有两个接口分组
（`根` 和 `健康检查`）——**这份文档是白送的**：你只写了类型注解和返回值，FastAPI 自己生成了
OpenAPI 规范（`/openapi.json` 就是它的原文，前端可以直接拿它生成 TS 类型）。

到这里，骨架完成。但 `/` 和 `/health` 都还没有业务含义——**第一个真正的接口下一节就写**。

---

## 5.2 请求的第一站：路由层

> 这一节回答一个问题：**一个 HTTP 请求进来，怎么落到你的某个函数上？**
> 我们会先把链路跑通（哪怕业务逻辑是假的），把“路由”这件事单独看明白，
> 再在下一节换上真正的模型。

### 5.2.1 APIRouter 与模块化注册

```python
# api/routes/tasks.py
from fastapi import APIRouter

router = APIRouter()
```

然后在装配时统一注册（`main.py`）：

```python
app.include_router(health.router, tags=["健康检查"])
app.include_router(tasks.router, prefix="/api/v1/tasks", tags=["任务"])
```

三个参数的作用：

| 参数 | 效果 |
|------|------|
| `prefix="/api/v1/tasks"` | 路由里写 `""` 和 `"/{task_id}"`，实际是 `/api/v1/tasks` 和 `/api/v1/tasks/{task_id}` |
| `tags=["任务"]` | Swagger 文档里的**分组标题**，几十个接口时才不会是一锅粥 |
| 多个 `include_router` | 按业务域拆分文件，避免一个 3000 行的 `main.py` |

> **Java 类比**：`@RequestMapping("/api/v1/tasks")` + `@Tag(name="任务")`（Swagger 注解）。
> 区别：FastAPI 的路由表是**显式注册**的，没有组件扫描——你 `include_router` 了才生效。
> 这避免了 Spring 项目里"扫包路径配错导致 Controller 静默失效"的经典问题。

### 5.2.2 第一个业务接口：先跑通，再谈规范

现在写第一个真正的接口。**这一版刻意写得很粗糙**，目的是让你亲手看到"没有模型层会怎样"。

```python
# src/taskflow/api/routes/tasks.py —— 第一版
from fastapi import APIRouter
from fastapi.responses import JSONResponse

router = APIRouter()

# 临时存储：一个模块级字典充当"数据库"
_FAKE_DB: dict[str, dict] = {}


@router.post("", status_code=201, summary="创建任务（第一版：还没有模型）")
async def create_task(payload: dict) -> dict:
    task_id = f"tmp-{len(_FAKE_DB) + 1:03d}"
    _FAKE_DB[task_id] = {"id": task_id, **payload}
    return {"code": 0, "message": "创建成功", "data": _FAKE_DB[task_id]}


@router.get("/{task_id}", summary="任务详情（第一版）")
async def get_task(task_id: str) -> dict:
    task = _FAKE_DB.get(task_id)
    if task is None:
        return JSONResponse(
            status_code=404,
            content={"code": 404, "message": f"任务不存在: {task_id}", "details": None},
        )
    return {"code": 0, "message": "ok", "data": task}
```

挂到应用上（`main.py`）：

```python
def create_app() -> FastAPI:
    app = FastAPI(title="TaskFlow API")
    app.include_router(tasks_router, prefix="/api/v1/tasks", tags=["任务"])
    return app
```

**这一版能跑，而且已经有 201 / 404 的语义**。但它有四个致命问题，后面每一节解决一个：

| 问题 | 表现 | 谁来解决 |
|------|------|---------|
| 请求体是裸 `dict` | 传 `{"foo": 1}` 也能"创建成功" | 5.3 模型层 |
| 数据存在模块级变量 | 测试互相污染、进程重启即丢 | 5.5 仓储层 |
| 业务判断（404）写在路由里 | 路由越来越胖，没法单测 | 5.4 服务层 |
| 错误响应手工拼 | 每个接口的 `details` 结构都不一样 | 5.7 错误处理 |

#### ✅ 动手验证 5-2：接口真的通了

```bash
PYTHONPATH=src python -m uvicorn taskflow.main:app --reload --port 8123
```

```bash
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks \
       -H "Content-Type: application/json" \
       -d '{"title":"修复登录 500","priority":"urgent"}'
{"code":0,"message":"创建成功","data":{"id":"tmp-001","title":"修复登录 500","priority":"urgent"}}
HTTP 201
```

看起来没问题。但换个"垃圾请求"：

```bash
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks \
       -H "Content-Type: application/json" \
       -d '{"foo":1,"priority":"随便什么"}'
{"code":0,"message":"创建成功","data":{"id":"tmp-002","foo":1,"priority":"随便什么"}}
HTTP 201
```

**`priority` 是"随便什么"也照单全收，`title` 缺失也不报错。** 这就是裸 `dict` 的代价：
框架不知道你的契约，自然没法校验，`/docs` 里这个接口的请求体也只能显示成一个空对象。

顺带把另外两条也跑了：

```bash
$ curl -s http://127.0.0.1:8123/api/v1/tasks/tmp-001
{"code":0,"message":"ok","data":{"id":"tmp-001","title":"修复登录 500","priority":"urgent"}}

$ curl -s http://127.0.0.1:8123/api/v1/tasks/nope
{"code":404,"message":"任务不存在: nope","details":null}
```

> **感受一下第 4 个问题**：`details` 这里是我手工写死的 `null`。等接口多起来，
> 每个路由都手写一遍错误结构，格式必然会漂移——这是 5.7 节要消灭的东西。

下一节就解决最痛的那个：**让请求体有契约**。

---

### 5.2.3 路径参数与路由顺序（重要坑）

```python
@router.get("/stats", ...)                       # ① 固定路径
async def get_stats(service: TaskServiceDep): ...

@router.get("/export/stream", ...)               # ② 固定路径
async def export_tasks_stream(service: TaskServiceDep): ...

@router.get("/{task_id}", ...)                   # ③ 动态路径
async def get_task(task_id: str, service: TaskServiceDep): ...
```

**⚠️ 顺序不能反。** FastAPI **按注册顺序匹配**，如果把 `/{task_id}` 写在最前面：

```python
@router.get("/{task_id}")          # ← 写在前面
async def get_task(task_id: str): ...

@router.get("/stats")              # ← 永远不会被匹配到
async def get_stats(): ...
```

请求 `GET /api/v1/tasks/stats` 会被当成 `task_id="stats"` 命中详情接口，然后返回"任务 stats 不存在"。

> **Java 类比**：Spring MVC 也有同样问题，但它有"更具体的路径优先"的匹配策略（AntPathMatcher 排序），相对宽容。
> FastAPI/Starlette 是**严格按注册顺序**，所以必须自己排好。
>
> **规则**：先固定路径，后动态路径。

#### ✅ 动手验证 5-2b：亲眼看到"顺序错了会怎样"

`scripts/demo_route_order.py` 用两个最小应用做实验——**内容完全一样，只有注册顺序不同**：

```python
def build_app(*, dynamic_first: bool) -> FastAPI:
    app = FastAPI()

    def stats() -> dict[str, object]:
        return {"code": 0, "data": "这是 /stats 的统计结果"}

    def detail(task_id: str) -> dict[str, object]:
        return {"code": 0, "data": f"这是 /{task_id} 的详情"}

    if dynamic_first:
        app.get("/tasks/{task_id}")(detail)
        app.get("/tasks/stats")(stats)
    else:
        app.get("/tasks/stats")(stats)
        app.get("/tasks/{task_id}")(detail)
    return app
```

真实输出：

```bash
$ python scripts/demo_route_order.py
dynamic_first    GET /tasks/stats -> 200 {"code":0,"data":"这是 /stats 的详情"}
fixed_first      GET /tasks/stats -> 200 {"code":0,"data":"这是 /stats 的统计结果"}
```

注意那个**假成功**：`dynamic_first` 那行返回的是 `200`，不是报错。客户端拿到的是"任务 stats 的详情"，
字段对不上，前端只会看到一堆莫名其妙的数据——**这是最难排查的一类 bug**。

### 5.2.4 查询参数：`Query()` 声明校验规则

列表接口一般都要分页和排序。**不要用"裸默认值"接参数，要用 `Query()` 声明规则**：

```python
# src/taskflow/api/routes/tasks.py
from typing import Literal

from fastapi import APIRouter, Query

router = APIRouter()


@router.get("", summary="任务列表（第一版：分页参数已校验，数据是假的）")
async def list_tasks(
    page: int = Query(default=1, ge=1, description="页码，从 1 开始"),
    page_size: int = Query(default=20, ge=1, le=100, description="每页条数"),
    sort_by: Literal["created_at", "updated_at", "priority", "due_date"] = Query(
        default="created_at", description="排序字段"
    ),
    desc: bool = Query(default=True, description="是否倒序"),
) -> dict:
    # 先返回假数据，让参数校验能看到效果；真正的查询在 5.10 接上仓储后替换
    return {
        "code": 0,
        "message": "ok",
        "data": {"items": [], "total": 0, "page": page, "page_size": page_size,
                 "sort_by": sort_by, "desc": desc},
    }
```

写 `page: int = 1` 也能工作，那 `Query(ge=1)` 多出来的是什么？**是校验，而且是"在进入你的函数之前"完成的校验。**

#### ✅ 动手验证 5-3：五条命令看清参数校验

```bash
$ curl -s "http://127.0.0.1:8123/api/v1/tasks?page=2&page_size=5"
{"code":0,"message":"ok","data":{"items":[],"total":0,"page":2,"page_size":5,"sort_by":"created_at","desc":true}}

$ curl -s "http://127.0.0.1:8123/api/v1/tasks?page=0"
{"detail":[{"type":"greater_than_equal","loc":["query","page"],"msg":"Input should be greater than or equal to 1","input":"0","ctx":{"ge":1}}]}

$ curl -s "http://127.0.0.1:8123/api/v1/tasks?page_size=1000000"
{"detail":[{"type":"less_than_equal","loc":["query","page_size"],"msg":"Input should be less than or equal to 100","input":"1000000","ctx":{"le":100}}]}

$ curl -s "http://127.0.0.1:8123/api/v1/tasks?sort_by=title"
{"detail":[{"type":"literal_error","loc":["query","sort_by"],"msg":"Input should be 'created_at', 'updated_at', 'priority' or 'due_date'","input":"title","ctx":{"expected":"'created_at', 'updated_at', 'priority' or 'due_date'"}}]}

$ curl -s "http://127.0.0.1:8123/api/v1/tasks?desc=maybe"
{"detail":[{"type":"bool_parsing","loc":["query","desc"],"msg":"Input should be a valid boolean, unable to interpret input","input":"maybe"}]}
```

五个请求，全部 `HTTP 422`（除第一个 `200`）——**函数体一行都没执行**，参数在门口就被拦下了。

三个必须记住的点：

**① `page_size` 必须有上限**
不设 `le=100`，客户端一句 `?page_size=1000000` 就是一次 DoS——一次查询把内存打爆。
这类"看起来无害的默认值"是最容易被忽略的线上事故来源。

**② 用 `Literal` 收窄取值，而不是 `str` + 运行时 `if`**
`sort_by: Literal["created_at", ...]` 的效果：传 `title` 直接 422，而且 `/docs` 里这个参数会显示成**下拉框**。
写成 `sort_by: str = "created_at"` 的话，你得在函数里手写 `if sort_by not in (...): raise ...`，
还拿不到文档上的枚举提示。

**③ 类型注解负责转换**
`?desc=false` 会被转成 Python 的 `False`（布尔值），`?page=2` 会被转成 `int`。
传 `maybe` 这类无法转换的值就 422。这些转换逻辑你一行都没写。

> ⚠️ **注意这些 422 响应的格式**：`{"detail":[{...}]}` 是 FastAPI 的**默认**格式。
> 它对前端不友好（要解析 `loc` 嵌套数组），本章 5.7 节会把它统一成
> `{"code":422,"message":"参数校验失败","details":[{"field":"page",...}]}`。
> 现在先记住"校验发生了"，格式问题后面再解决。

> **Java 类比**：`@RequestParam(defaultValue = "1") @Min(1) @Max(100) Integer page`。
> FastAPI 用 `Query(default=1, ge=1, le=100)` 表达，而且 `Literal` 比 Java 的枚举参数更轻——
> 不需要为"排序字段"这种小集合专门定义一个 enum 类。

---

### 5.2.5 状态码：别一律返回 200

```python
@router.post("", response_model=ApiResponse[TaskRead], status_code=201, summary="创建任务")
async def create_task(...) -> ApiResponse[TaskRead]: ...

@router.delete("/{task_id}", status_code=204, summary="删除任务")
async def delete_task(task_id: str, service: TaskServiceDep) -> Response:
    """204 No Content：删除成功但没有响应体。

    注意：返回 Response 实例时 FastAPI 不再做 response_model 校验，
    这正是我们想要的 —— 204 本来就规定不能有 body。
    """
    await service.delete_task(task_id)
    return Response(status_code=204)
```

| 场景 | 状态码 | 理由 |
|------|-------|------|
| 创建成功 | **201** | 资源已创建，REST 惯例 |
| 删除成功 | **204** | No Content，无响应体 |
| 查询成功 | 200 | — |

**204 的特殊处理**：直接返回 `Response(status_code=204)` 而不用 `response_model`，因为 204 响应**不允许有 body**。如果路由声明了返回类型，FastAPI 会尝试序列化，导致协议错误。

> 上面两段代码里出现了两个"稍后才讲"的名字，先不用管它们：
> `service: TaskServiceDep` 是**依赖注入**（5.6 节），`ApiResponse[TaskRead]` / `response_model`
> 是**模型层与响应契约**（5.3.8 / 5.3.9 节）。这一节你只需要看 `status_code=201/204` 这两行。

---

## 5.3 进出的闸门：模型层（Pydantic）

> 上一节暴露了最大的问题：**裸 `dict` 没有契约**。这一节补上模型层。
> 顺序上是“先看它到底在干什么 → 换上去立刻验证 → 再回头讲细节”，
> 你会看到模型是本章**最快能拿到反馈**的一层。

### 5.3.1 先理解 Pydantic 到底在干什么

Pydantic 做一件事：**你用类型注解声明"数据应该长什么样"，它负责校验和转换。**

```python
from pydantic import BaseModel

class TaskCreate(BaseModel):
    title: str
    priority: str = "medium"

TaskCreate(title="修复登录 500")                 # ✅ priority 用默认值
TaskCreate(title="x", priority="urgent")         # ✅
TaskCreate()                                     # ❌ ValidationError: title 缺失
TaskCreate(title="x", priority=123)              # ❌ 类型不对
```

看最后一行——**赋值即校验**。这是 Pydantic 和"普通 class"的根本区别：

```python
class PlainTask:            # 普通类
    title: str

t = PlainTask()
t.title = 123               # 随便赋，没人管

class PydanticTask(BaseModel):
    title: str

p = PydanticTask(title="ok")
p.title = 123               # 默认也不校验！除非开 validate_assignment
```

第二个反直觉的点：**Pydantic 默认只在"构造时"校验，赋值时不校验**。要开启需要配置（本项目 `TaskRecord` 就开了，后面会讲为什么）。

> **Java 类比**：Pydantic 的 `BaseModel` ≈ Java 的 `record` + Bean Validation（`@NotNull @Size`）+ Jackson 反序列化，三合一。
>
> 差别：Java 的注解校验要显式调用 `validator.validate(obj)`；Pydantic 校验发生在**对象构造的那一行**。

### 5.3.2 把裸 `dict` 换成入参模型，改动只有三行

现在把 5.2.2 那一版改成"有契约"的版本。**改动量小得惊人**：

```python
# src/taskflow/models/task.py —— 新建，先只写一个模型
from enum import Enum

from pydantic import BaseModel, Field


class TaskPriority(str, Enum):
    LOW = "low"
    MEDIUM = "medium"
    HIGH = "high"
    URGENT = "urgent"


class TaskCreate(BaseModel):
    """创建任务的入参模型：这就是契约。"""
    title: str = Field(..., min_length=1, max_length=200, description="任务标题")
    priority: TaskPriority = Field(default=TaskPriority.MEDIUM, description="优先级")
    tags: list[str] = Field(default_factory=list, max_length=10, description="标签")
```

```python
# src/taskflow/api/routes/tasks.py —— 只改了这一处
from taskflow.models.task import TaskCreate


@router.post("", status_code=201, summary="创建任务（第二版：有模型了）")
async def create_task(payload: TaskCreate) -> dict:      # ← 原来是 payload: dict
    return {"code": 0, "message": "创建成功", "data": {"id": "tmp-001", **payload.model_dump()}}
```

**`payload: dict` → `payload: TaskCreate`**。就这一行，FastAPI 立刻获得了三样东西：

1. **校验**：字段缺失、类型不对、长度超限，全部 422，函数体不执行；
2. **文档**：`/docs` 里请求体结构、必填标记、枚举下拉框、字段描述全都有了；
3. **转换**：`"urgent"` 字符串自动变成 `TaskPriority.URGENT` 枚举对象。

**重启服务，立刻就能看到效果**——下面全是真实输出。

#### ✅ 动手验证 5-4：模型层立刻可验证

```bash
# 正常请求
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks \
       -H "Content-Type: application/json" \
       -d '{"title":"修复登录 500","priority":"urgent","tags":["backend"]}'
{"code":0,"message":"创建成功","data":{"id":"tmp-001","title":"修复登录 500","priority":"urgent","tags":["backend"]}}
HTTP 201
```

```bash
# ① title 缺失 + priority 非法：一次请求报两个字段
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks -H "Content-Type: application/json" \
       -d '{"foo":1,"priority":"随便什么"}'
{"detail":[{"type":"missing","loc":["body","title"],"msg":"Field required","input":{"foo":1,"priority":"随便什么"}},
           {"type":"enum","loc":["body","priority"],"msg":"Input should be 'low', 'medium', 'high' or 'urgent'","input":"随便什么"}]}
HTTP 422

# ② 只缺 title
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks -H "Content-Type: application/json" -d '{"priority":"high"}'
{"detail":[{"type":"missing","loc":["body","title"],"msg":"Field required","input":{"priority":"high"}}]}
HTTP 422

# ③ title 是空字符串（min_length=1 起作用）
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks -H "Content-Type: application/json" -d '{"title":""}'
{"detail":[{"type":"string_too_short","loc":["body","title"],"msg":"String should have at least 1 character","input":"","ctx":{"min_length":1}}]}
HTTP 422

# ④ tags 传了 11 个（max_length=10 起作用）
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks -H "Content-Type: application/json" \
       -d '{"title":"x","tags":["t1","t2","t3","t4","t5","t6","t7","t8","t9","t10","t11"]}'
{"detail":[{"type":"too_long","loc":["body","tags"],"msg":"List should have at most 10 items after validation, not 11","input":[...]}]}
HTTP 422

# ⑤ 连 body 都不传
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks
{"detail":[{"type":"missing","loc":["body"],"msg":"Field required","input":null}]}
HTTP 422
```

还有一个容易被忽略、但很重要的行为：

```bash
# ⑥ 多传的字段会被静默丢弃 —— 客户端伪造 id 是无效的
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks -H "Content-Type: application/json" \
       -d '{"title":"x","foo":"bar","id":"我伪造的ID"}'
{"code":0,"message":"创建成功","data":{"id":"tmp-001","title":"x","priority":"medium","tags":[]}}
HTTP 201
```

注意响应里的 `"id":"tmp-001"` —— 这是服务端给的。客户端传的 `"id":"我伪造的ID"` 和多余的 `foo`
**压根没进模型**。这就是"入参模型"作为**安全边界**的意义：它枚举了"客户端允许影响哪些字段"，
其余一律不可见。

> 想让它"多传字段就报错"也可以：`model_config = ConfigDict(extra="forbid")`。
> 对外 API 一般选"忽略"（容错、方便客户端升级），内部服务之间一般选"禁止"（早暴露契约漂移）。

**这一段是本节的转折点**：从此刻起，你的接口有了真正的契约。而且你会发现，
验证模型根本不需要等整个项目搭完——**改三行、重启、curl，十秒钟就能看到结果**。

---

### 5.3.3 写完模型，怎么"看到效果"

回到本章开头的问题：**模型定义好了，怎么测？** 答案你已经见过一半了——

在 5.3.2 的 ✅ 动手验证 5-4 里，我们直接 `uvicorn` 起服务、`curl` POST 了一个非法 body，
当场看到了 `422` 和 `Field required`。**那就是对模型的验证**，不需要任何额外脚本：
模型是路由的入参，POST 一发，框架就用它校验了。

> 想更快一点？一行命令也能单独验证模型（它不依赖 FastAPI，纯 Python 随时能跑）：
> ```bash
> $ PYTHONPATH=src python -c "from taskflow.models.task import TaskCreate; TaskCreate(title='x', priority='super')"
> pydantic_core._pydantic_core.ValidationError: 1 validation error for TaskCreate
> priority
>   Input should be 'low', 'medium', 'high' or 'urgent' [type=enum, input_value='super', input_type=str]
> ```
> 这是写模型时"改一行、看一眼"的顺手检查，看一眼 `ValidationError` 长什么样即可——
> **真正的验收永远靠起服务 + curl**，这一章每个知识域都这么做。

记牢这个错误类型 `ValidationError`：它是模型层的"错误类型"，后面 5.4 / 5.7 节里
Service 捕获、转成 422 的正是它。

> **本节想传达的是一条工作习惯**：不要"等全部写完再一起测"。
> 模型层是最容易单独看一眼的，养成这个节奏，等你接 Service、接路由时，
> 一次只面对一个错误，而不是十个一起炸。

---

### 5.3.4 三个模型：入参 / 实体 / 出参

这是 Pydantic 项目里**最重要的约定**。看 `src/taskflow/models/task.py`：

```python
class TaskBase(BaseModel):
    """任务公共字段。"""
    title: str = Field(
        ...,                                    # ... 表示必填
        min_length=1,
        max_length=200,
        description="任务标题",
        examples=["修复登录页 500 错误"],
    )
    description: str | None = Field(default=None, max_length=2000, description="任务描述")
    priority: TaskPriority = Field(default=TaskPriority.MEDIUM, description="优先级")
    assignee: str | None = Field(default=None, max_length=50, description="负责人用户名")
    tags: list[str] = Field(default_factory=list, max_length=10, description="标签")
    due_date: date | None = Field(default=None, description="截止日期 YYYY-MM-DD")


class TaskCreate(TaskBase):
    """创建任务的入参模型。"""


class TaskRecord(TaskBase):
    """存储层实体：内部使用，不直接返回给客户端。"""
    model_config = ConfigDict(validate_assignment=True)  # 赋值时也做校验

    id: str = Field(description="任务ID")
    status: TaskStatus = Field(default=TaskStatus.TODO, description="状态")
    created_at: datetime = Field(description="创建时间")
    updated_at: datetime = Field(description="更新时间")
    completed_at: datetime | None = Field(default=None, description="完成时间")


class TaskRead(TaskBase):
    """出参模型：只暴露客户端需要的字段，并补充派生字段。"""
    id: str
    status: TaskStatus
    created_at: datetime
    updated_at: datetime
    completed_at: datetime | None = None
    is_overdue: bool = Field(default=False, description="是否已逾期")
```

为什么是三个，不是一个？

| 模型 | 谁用它 | 关键差异 |
|------|--------|---------|
| `TaskCreate` | 请求体 | **没有 `id` 和 `status`** —— 这些由服务端生成 |
| `TaskRecord` | 内部存储 | 有 `id`、时间戳、`status` |
| `TaskRead` | 响应体 | 比 `TaskRecord` 多一个**派生字段** `is_overdue` |

**如果只用一个模型会怎样？**

```python
# ❌ 反例：一个模型打天下
class Task(BaseModel):
    id: str | None = None          # 创建时没有 → 只能 Optional
    status: TaskStatus | None = None
    title: str
    ...

# 后果：
# 1. 客户端可以在创建时传 id 和 status —— 越权字段全开
# 2. OpenAPI 文档里所有字段都是"可选"，前端不知道哪些必填
# 3. 内部字段（created_at）会被当成入参，Swagger 上显示得填
```

> **Java 类比**：`TaskCreate` = DTO（入参）/ `TaskRecord` = Entity（实体）/ `TaskRead` = VO（出参）。
> Java 项目里这三者也是分开的，只是很多人嫌麻烦合并了——然后就开始踩坑。

**`Field(...)` 里的 `...` 是什么？**

Python 的 `Ellipsis` 字面量，在这里表示"必填，无默认值"。等价于 `Field(required=True)`，但更短。`Field()` 的其他常用参数：

| 参数 | 作用 |
|------|------|
| `default` / `default_factory` | 默认值；**可变对象（list/dict）必须用 `default_factory`** |
| `min_length` / `max_length` | 字符串长度、列表长度 |
| `ge` / `le` / `gt` / `lt` | 数值范围（≥ ≤ > <） |
| `description` | 显示在 OpenAPI 文档 |
| `examples` | Swagger 里的示例值 |

> ⚠️ **最常见的坑**：`tags: list[str] = []`。
> Python 的可变默认参数是**共享的**——所有实例共用同一个 list，改一个影响全部。必须用 `default_factory=list`。
> 这个坑和 Pydantic 无关，是 Python 本身的特性（第一章讲过）。

### 5.3.5 枚举：用 `str, Enum`

```python
class TaskStatus(str, Enum):
    """任务状态。str 枚举：既能当枚举用，又能直接 JSON 序列化。"""
    TODO = "todo"
    IN_PROGRESS = "in_progress"
    DONE = "done"
    CANCELLED = "cancelled"
```

继承 `str, Enum`（而不是只继承 `Enum`）的效果：

```python
TaskStatus.TODO == "todo"      # True
TaskStatus.TODO.value          # "todo"
json.dumps({"s": TaskStatus.TODO})   # 正常工作（纯 Enum 会报错）
```

`priority` 字段声明成 `TaskPriority` 类型后，客户端传 `"super"` 会自动返回 422：

```bash
$ curl -X POST http://127.0.0.1:8123/api/v1/tasks -d '{"title":"x","priority":"super"}'
{"code":422,"message":"参数校验失败","details":[{"field":"priority","message":"Input should be 'low', 'medium', 'high' or 'urgent'","type":"enum"}]}
```

> **Java 类比**：`@EnumXXX` 校验 + Jackson 的 `@JsonValue`。Python 一个 `str, Enum` 搞定。

### 5.3.6 `TaskRecord` 为什么开 `validate_assignment`

```python
model_config = ConfigDict(validate_assignment=True)
```

因为 Service 层的更新逻辑是这样写的：

```python
for field_name, value in changes.items():
    setattr(record, field_name, value)   # ← 赋值触发校验
```

开了这个配置，**每次 `setattr` 都会跑校验**。客户端传 `priority: null` 时，`setattr` 会抛 `ValidationError`，Service 捕获后转成 422：

```python
try:
    for field_name, value in changes.items():
        setattr(record, field_name, value)
except ValidationError as exc:
    # 这是"入参非法"，应该报 422 而不是 500
    raise ValidationException("字段值非法", {"errors": exc.errors()}) from exc
```

不开的话，`null` 会被静默写进去，等后面 `TaskRead.from_record()` 才炸——那时已经分不清是"客户端传错"还是"服务 bug"了。

### 5.3.7 派生字段：出参模型的价值所在

`is_overdue`（是否逾期）**不在数据库里**，是算出来的：

```python
@classmethod
def from_record(cls, record: TaskRecord, *, today: date | None = None) -> "TaskRead":
    """实体 → 出参模型的转换。"""
    today = today or datetime.now().date()
    overdue = (
        record.due_date is not None
        and record.due_date < today
        and record.status not in TERMINAL_STATUSES   # 已完成/已取消不算逾期
    )
    return cls(
        **{
            **record.model_dump(exclude={"completed_at"}),
            "completed_at": record.completed_at,
            "is_overdue": overdue,
        }
    )
```

三处值得学：

**① `model_dump()` 而不是手写字段拷贝**
给 `TaskRecord` 加字段时，只要 `TaskRead` 有同名字段就自动带上，不用改转换代码。

**② `today` 作为参数传入，而不是内部调 `datetime.now()`**
这是**可测试性设计**。测试里传固定日期：

```python
# 测试：2026-01-15 这天，截止 2026-01-10 且未完成 → 逾期
task = TaskRead.from_record(record, today=date(2026, 1, 15))
assert task.is_overdue is True
```

如果写在内部调 `now()`，这个测试**明年就会挂**——典型的"测试随时间失效"。

**③ 用 `@classmethod` 而不是普通函数**
`TaskRead.from_record(record)` 读起来就是"从 record 构造 TaskRead"，语义清楚。

> **Java 类比**：静态工厂方法 `TaskRead.from(record)`。Java 里叫"值对象转换"。

### 5.3.8 统一响应包装：`ApiResponse<T>` 和 `Page<T>`

看 `src/taskflow/models/base.py`：

```python
from typing import Generic, TypeVar

# TypeVar 让 ApiResponse 变成"泛型模型"：ApiResponse[TaskRead]、ApiResponse[Page[TaskRead]]
T = TypeVar("T")


class ApiResponse(BaseModel, Generic[T]):
    """统一响应包装。code=0 表示成功，非 0 表示业务失败。"""

    code: int = Field(default=0, description="业务码，0 表示成功")
    message: str = Field(default="ok", description="提示信息")
    data: T | None = Field(default=None, description="业务数据")

    @classmethod
    def ok(cls, data: T | None = None, message: str = "ok") -> "ApiResponse[T]":
        return cls(code=0, message=message, data=data)


class Page(BaseModel, Generic[T]):
    """分页结果。"""
    items: list[T] = Field(default_factory=list)
    total: int = Field(default=0)
    page: int = Field(default=1, ge=1)
    page_size: int = Field(default=20, ge=1, le=100)
    total_pages: int = Field(default=0)

    @classmethod
    def of(cls, items: list[T], total: int, page: int, page_size: int) -> "Page[T]":
        total_pages = (total + page_size - 1) // page_size if total > 0 else 0
        return cls(items=items, total=total, page=page, page_size=page_size,
                   total_pages=total_pages)
```

**Pydantic 支持泛型**，写法是 `BaseModel` + `Generic[T]`。路由里这样用：

```python
@router.get("", response_model=ApiResponse[Page[TaskRead]])
async def list_tasks(...) -> ApiResponse[Page[TaskRead]]: ...
```

于是 Swagger 文档里能看到完整的嵌套结构，前端生成代码时类型也是准的。

> **Java 类比**：`class ApiResponse<T> { ... }` / `class Page<T> { ... }`——几乎逐字对应。

**为什么要有 `ApiResponse` 这层包装？**

坦白说，**这是国内后端的普遍习惯，不是 REST 的强制要求**。两种流派：

| 流派 | 响应 | 优点 | 缺点 |
|------|------|------|------|
| 包装派（本项目） | `{"code":0,"message":"ok","data":{...}}` | 错误信息有统一位置；业务码和 HTTP 码分离 | HTTP 状态码的语义被弱化 |
| 裸数据派（GitHub API 等） | 直接返回资源 JSON，错误靠 HTTP 状态码 | 符合 HTTP 语义，缓存/代理友好 | 错误信息格式不统一 |

本项目的**折中做法**：

- 成功：HTTP 200/201/204 + `{"code":0,"data":...}`
- 失败：HTTP 4xx/5xx + `{"code":<业务码>,"message":...,"details":...}`

**HTTP 状态码照常使用**（不一律 200），这样网关、监控、CDN 都能正常工作——这一点很重要，见过太多"所有请求都返回 200，错误藏在 body 里"的 API，导致 Nginx 日志完全没法用于可用性统计。

### 5.3.9 `response_model` 的双重作用

```python
@router.get("/{task_id}", response_model=ApiResponse[TaskRead], summary="任务详情")
async def get_task(task_id: str, service: TaskServiceDep) -> ApiResponse[TaskRead]:
    return ApiResponse.ok(await service.get_task(task_id))
```

`response_model` 做两件事：

1. **过滤字段**——返回值里多余的字段会被剔除。比如 Service 不小心返回了含 `internal_flag` 的对象，只要 `TaskRead` 里没有这个字段，就不会出现在响应里。**这是一道安全防线**（防止内部字段泄露）。
2. **生成文档**——Swagger 里显示准确的响应结构。

> **建议**：始终显式写 `response_model`，不要依赖"自动推断返回类型注解"。显式声明是文档准确性的保证。

### 5.3.10 PATCH 的坑：`exclude_unset=True`

`TaskUpdate` 所有字段都是 `Optional`：

```python
class TaskUpdate(BaseModel):
    """更新任务的入参模型（PATCH 语义：给什么改什么）。"""
    title: str | None = Field(default=None, min_length=1, max_length=200)
    priority: TaskPriority | None = None
    tags: list[str] | None = Field(default=None, max_length=10)
    ...
```

问题来了：**"没传这个字段"和"传了 null"怎么区分？**

```python
payload.model_dump()                    # {"title": None, "priority": None, ...}  ← 全都有！
payload.model_dump(exclude_unset=True)  # {"priority": "high"}  ← 只有客户端真正传的
```

**这就是 `exclude_unset=True` 的意义。** 用错了会怎样？

```python
# ❌ 错误写法
changes = payload.model_dump()          # 用户只想改优先级，但 title 也变成 None 了
for k, v in changes.items():
    setattr(record, k, v)               # 标题被清空 → 数据丢失

# ✅ 正确写法（本项目 services/task_service.py）
changes = payload.model_dump(exclude_unset=True)
if not changes:
    raise ValidationException("请求体中没有可更新的字段")
```

这是 Pydantic + PATCH 组合时**排名第一的踩坑点**。

配套的还有一条业务约定（写在代码注释里）：

```python
# 约定：tags 传 null 表示"清空标签"，而不是"赋值为 null"
if "tags" in changes and changes["tags"] is None:
    changes["tags"] = []
```

**"传 null 表示清空"是一个产品决策**，必须在文档里写清楚，否则客户端调 `PATCH {"tags": null}` 期待清空，服务端却返回 422（因为 `list[str] | None` 允许 null，但你没定义语义）。

### 5.3.11 本节小结：模型层的三条铁律

1. **入参、实体、出参分开**——安全边界和文档准确性都靠它；
2. **可变默认值用 `default_factory`**——`[]` 和 `{}` 是共享的；
3. **涉及"现在/今天"的计算，把时间作为参数传入**——否则测试会随时间失效。

---

## 5.4 业务规则的家：服务层

> 现在接口有契约了，但**业务判断还堆在路由里**。这一节把规则搬进 Service。
> 服务层是整个项目最值钱的部分：它不 import 任何 FastAPI 的东西，
> 只依赖仓储接口和外部服务接口——所以它能被单独测试，也能在 CLI、定时任务里复用。

### 5.4.1 先认识它的合作方

`TaskService` 需要两样东西才能干活，**都是"接口"而不是"实现"**：

```python
# 仓储接口：6 个方法，负责"数据从哪来"（5.5 节展开）
class TaskRepository(Protocol):
    async def add(self, task: TaskRecord) -> TaskRecord: ...
    async def get(self, task_id: str) -> TaskRecord | None: ...
    async def update(self, task: TaskRecord) -> TaskRecord: ...
    async def delete(self, task_id: str) -> bool: ...
    async def search(self, query: TaskQuery) -> tuple[list[TaskRecord], int]: ...
    async def list_all(self) -> list[TaskRecord]: ...


# 外部服务接口：只需要一个 exists()
class UserServiceLike(Protocol):
    async def exists(self, username: str) -> bool: ...
```

服务层**只依赖这两个签名**，不知道数据存在内存还是 PostgreSQL，不知道用户服务是 HTTP 还是 gRPC。
这是它能被单独测试的前提——下一节（5.5）会给出仓储的具体实现，这里先建立"接口在服务层手里"的印象。

一句话总结服务层的边界：

| 属于 Service | 不属于 Service |
|---|---|
| 状态机校验、字段合法性、降级策略 | HTTP 状态码、`Request` / `Response` 对象 |
| 组装 `TaskRecord`、生成 ID 与时间戳 | 数据库驱动、SQL |
| 决定"查不到"意味着什么（抛哪个异常） | 决定"查不到"返回什么 JSON |

### 5.4.2 把 `if` 从路由里搬出去

回看 5.2.2 那一版路由里的 404 分支，还有 5.3 之后新增的校验逻辑——它们**都不该待在路由里**。
把 5.4.1 那张表里的右列全部清出路由，就得到本项目的服务层：

```python
# src/taskflow/services/task_service.py
class TaskService:
    def __init__(
        self,
        repository: TaskRepository,
        user_service: UserServiceLike | None = None,
        *,
        now: Callable[[], datetime] = datetime.now,
        id_factory: Callable[[], str] = lambda: uuid.uuid4().hex[:12],
    ) -> None:
        self._repo = repository
        self._user_service = user_service
        self._now = now
        self._id_factory = id_factory

    async def get_task(self, task_id: str) -> TaskRead:
        """查单个任务，不存在抛 404（由全局 handler 转成 JSON 响应）。"""
        record = await self._repo.get(task_id)
        if record is None:
            raise NotFoundException("任务", task_id)
        return TaskRead.from_record(record, today=self._now().date())
```

注意 `raise NotFoundException` —— **Service 不返回错误 dict，只抛异常**。
异常处理器在 5.7 节才装上，这里先把异常类定义出来：

```python
# src/taskflow/core/exceptions.py
class AppException(Exception):
    """应用异常基类。"""
    def __init__(self, message: str, *, code: int = 500, status_code: int = 500,
                 details: dict[str, Any] | None = None) -> None:
        self.message = message
        self.code = code                  # 业务码（响应体里的 code）
        self.status_code = status_code    # HTTP 状态码
        self.details: dict[str, Any] = details or {}
        super().__init__(message)


class NotFoundException(AppException):
    def __init__(self, resource: str, resource_id: str) -> None:
        super().__init__(f"{resource}不存在: {resource_id}", code=404, status_code=404,
                         details={"resource": resource, "id": resource_id})
```

于是路由瘦下来了：

```python
# 5.2.2 那一版：路由里干三件事
@router.get("/{task_id}")
async def get_task(task_id: str) -> dict:
    task = _FAKE_DB.get(task_id)
    if task is None:                                    # ← 业务判断
        return JSONResponse(status_code=404, ...)       # ← 手写错误格式
    return {"code": 0, "message": "ok", "data": task}    # ← 手工包装响应

# 现在：路由只剩"翻译"
@router.get("/{task_id}", response_model=ApiResponse[TaskRead], summary="任务详情")
async def get_task(task_id: str, service: TaskServiceDep) -> ApiResponse[TaskRead]:
    return ApiResponse.ok(await service.get_task(task_id))
```

**这个替换带来的是可测试性**：一条"查不到任务应该报什么错"的规则，
从"必须起 HTTP 才能验证"变成了"直接调一个 Python 方法就能验证"，
而且是毫秒级。5.4.8 会跑给你看。

---

### 5.4.3 构造函数注入：把“不确定性”全部外置

```python
class TaskService:
    def __init__(
        self,
        repository: TaskRepository,
        user_service: UserServiceLike | None = None,
        *,
        now: Callable[[], datetime] = datetime.now,
        id_factory: Callable[[], str] = lambda: uuid.uuid4().hex[:12],
    ) -> None:
        self._repo = repository
        self._user_service = user_service
        self._now = now
        self._id_factory = id_factory
```

四个参数，各有教学意义：

| 参数 | 为什么是构造参数 | 不这样做会怎样 |
|------|----------------|---------------|
| `repository` | 换存储/测试替身 | 内部 `new` 死实现，测试只能打真实数据库 |
| `user_service` | 外部依赖，可传 `None` 表示"不校验" | 单元测试被迫联网 |
| `now` | **固定时间，让测试可复现** | 涉及日期的断言明年就挂 |
| `id_factory` | **让 ID 可预测** | 断言只能写正则匹配 uuid |

> **Java 类比**：这就是 Spring 的**构造器注入**，也是 Spring 官方推荐的方式（优于字段 `@Autowired`）。
> 区别是 Python 没有容器，谁调用谁负责传——依赖图在代码里显式可见。

**"注入时间和 ID 生成器"是本项目最值得借鉴的一点。** 看测试里的效果：

```python
# tests/unit/test_task_service.py
counter = itertools.count(1)
service = TaskService(
    repository,
    user_service,
    now=lambda: FIXED_NOW,                        # 时间永远是 2026-01-15 10:00
    id_factory=lambda: f"task-{next(counter):03d}", # ID 是 task-001, task-002...
)

task = await service.create_task(TaskCreate(title="修复登录 500"))
assert task.id == "task-001"          # 可精确断言
assert task.created_at == FIXED_NOW   # 可精确断言
```

不注入的话，测试得写成：

```python
assert re.match(r"[0-9a-f]{12}", task.id)      # 只能验格式
assert (datetime.now() - task.created_at).seconds < 5   # 只能验"差不多"
```

### 5.4.4 业务方法：读起来应该像需求文档

```python
async def get_task(self, task_id: str) -> TaskRead:
    """查单个任务，不存在抛 404（由全局 handler 转成 JSON 响应）。"""
    record = await self._repo.get(task_id)
    if record is None:
        raise NotFoundException("任务", task_id)
    return TaskRead.from_record(record, today=self._now().date())
```

注意 `raise NotFoundException` —— **Service 不返回错误 dict，只抛异常**。由 5.7 节的全局 handler 统一转成 JSON。好处：

- 业务代码里没有 HTTP 概念；
- 错误响应格式**全局统一**；
- 任何一层抛异常都能被捕获处理。

### 5.4.5 状态机：业务约束集中表达

```python
# models/task.py
TERMINAL_STATUSES = frozenset({TaskStatus.DONE, TaskStatus.CANCELLED})

# 状态机：key 是当前状态，value 是允许流转到的状态
ALLOWED_TRANSITIONS: dict[TaskStatus, frozenset[TaskStatus]] = {
    TaskStatus.TODO:         frozenset({TaskStatus.IN_PROGRESS, TaskStatus.CANCELLED}),
    TaskStatus.IN_PROGRESS:  frozenset({TaskStatus.TODO, TaskStatus.DONE, TaskStatus.CANCELLED}),
    TaskStatus.DONE:         frozenset(),          # 已完成：终态
    TaskStatus.CANCELLED:    frozenset(),          # 已取消：终态
}
```

Service 里的流转逻辑：

```python
async def transition_status(self, task_id: str, target: TaskStatus) -> TaskRead:
    """状态流转：按状态机校验，非法流转返回 409。"""
    record = await self._require_task(task_id)
    allowed = ALLOWED_TRANSITIONS.get(record.status, frozenset())

    if target not in allowed:
        raise ConflictException(
            f"不允许的状态流转: {record.status.value} → {target.value}",
            {
                "current": record.status.value,
                "target": target.value,
                "allowed": sorted(s.value for s in allowed),   # 告诉客户端"你能改成什么"
            },
        )

    now = self._now()
    record.status = target
    record.updated_at = now
    record.completed_at = now if target == TaskStatus.DONE else None
    await self._repo.update(record)
    return TaskRead.from_record(record, today=now.date())
```

**用字典表达状态机的三个好处：**

1. **规则一目了然**——产品评审时可以把这张表贴出来逐行确认；
2. **错误信息能自解释**——`allowed` 字段告诉客户端当前能流转到哪些状态；
3. **加状态只改一处**——不用在代码里到处找 `if status == ...`。

实际调用效果（真实输出）：

```bash
$ curl -X POST http://127.0.0.1:8123/api/v1/tasks/demo-004/transition \
       -H "Content-Type: application/json" -d '{"target":"in_progress"}'

{"code":409,"message":"不允许的状态流转: done → in_progress",
 "details":{"current":"done","target":"in_progress","allowed":[]}}
```

**为什么状态变更要单独开一个接口？** 代码注释里写了原因：

```python
class TaskTransitionRequest(BaseModel):
    """为什么状态变更要单独开一个接口，而不是塞进 PATCH /{task_id}？
    因为状态是"受控字段"：它有状态机约束、要留痕、可能触发通知。
    把"改标题"和"标记完成"混在一个 PATCH 里，业务规则会越来越难维护。
    """
```

这是 REST 设计里的常见选择：**行为（action）独立成子资源**，而不是伪装成字段更新。

### 5.4.6 外部服务调用与降级

`services/user_service.py` 演示"调用别人的 HTTP API"：

```python
class UserService:
    def __init__(self, http: HttpClient, *, enabled: bool = True, fail_open: bool = True):
        self._http = http
        self._enabled = enabled
        self._fail_open = fail_open  # 外部服务挂了是"放行"还是"拒绝"

    async def exists(self, username: str) -> bool:
        """降级策略（fail_open=True）：查不动就当用户存在，保证主流程可用。
        金融/风控类场景应设成 False —— 宁可拒绝，也不能放过脏数据。
        """
        if not self._enabled:
            return True

        try:
            data = await self._http.get(f"/users/{username}")
        except HttpClientError as exc:
            logger.warning(f"用户服务不可用（{exc.status_code}）: {exc}")
            if self._fail_open:
                return True
            raise ExternalServiceException("user-service", str(exc)) from exc

        if not isinstance(data, dict):
            return True
        return bool(data.get("exists", True))
```

**`fail_open`（失败放行）是一个架构决策，不是技术细节。** 选型依据：

| 场景 | `fail_open` | 理由 |
|------|------------|------|
| 用户名校验（本项目） | `True` | 校验挂了不该阻断用户创建任务 |
| 权限/风控/支付校验 | **`False`** | 校验挂了必须拒绝，否则越权 |

> **Java 类比**：Resilience4j 的 `CircuitBreaker` + fallback 方法。这里手写了一个简化版。

Service 里的调用点：

```python
async def _ensure_assignee_valid(self, assignee: str | None) -> None:
    """校验负责人。"""
    if not assignee or self._user_service is None:
        return
    if not await self._user_service.exists(assignee):
        raise ValidationException(f"负责人不存在: {assignee}", {"assignee": assignee})
```

`user_service` 可以是 `None`——**"不校验"是一个合法的运行时状态**（离线环境、测试环境）。真实输出：

```bash
$ curl -X POST http://127.0.0.1:8123/api/v1/tasks \
       -H "Content-Type: application/json" -d '{"title":"x","assignee":"nobody"}'

{"code":422,"message":"负责人不存在: nobody","details":{"assignee":"nobody"}}
```

#### ✅ 动手验证 5-5：把"调用外部服务"这条链路跑真

这段代码写完之后，很多人会卡在这里：**打开校验开关，请求还是 201，看不到 422。**

```bash
$ TASKFLOW_USER_SERVICE_ENABLED=true PYTHONPATH=src uvicorn taskflow.main:app --port 8123
$ curl -X POST localhost:8123/api/v1/tasks -H "Content-Type: application/json" \
       -d '{"title":"x","assignee":"nobody"}'
{"code":0,"message":"创建成功", ...}      # ← 居然成功了？
```

原因是 **`UserService` 的降级策略是 `fail_open=True`（失败放行）**：
用户服务在 `http://127.0.0.1:9999` 上根本不存在，HTTP 调用直接连不上，
异常被捕获后按"就当他存在"处理了。

这不是 bug，正是 5.4.4 讲的架构决策。但要**验证**校验逻辑，你就得让外部依赖真的存在。
所以本项目带了一个 20 行的假用户服务：

```bash
# 终端 1：起假用户服务（已知用户 alice / bob / carol）
$ python scripts/fake_user_service.py
已知用户: ['alice', 'bob', 'carol']
```

```bash
# 终端 2：起 taskflow，并打开负责人校验
$ TASKFLOW_USER_SERVICE_ENABLED=true PYTHONPATH=src uvicorn taskflow.main:app --port 8123
```

```bash
# 终端 3：先直连看看假服务本身
$ curl -s http://127.0.0.1:9999/users/alice
{"username":"alice","exists":true}
$ curl -s http://127.0.0.1:9999/users/nobody
{"username":"nobody","exists":false}
```

现在校验链路是真的了：

```bash
# 负责人存在 → 201
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks -H "Content-Type: application/json" \
       -d '{"title":"x","assignee":"alice"}'
{"code":0,"message":"创建成功","data":{...,"assignee":"alice",...}}
HTTP 201

# 负责人不存在 → 422（业务校验，不是框架校验）
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks -H "Content-Type: application/json" \
       -d '{"title":"x","assignee":"nobody"}'
{"code":422,"message":"负责人不存在: nobody","details":{"assignee":"nobody"}}
HTTP 422
```

**三种验证"外部依赖"的手段，按成本从低到高：**

| 手段 | 需要什么 | 适合 |
|------|---------|------|
| 注入假对象 | 一行 `FakeUserService()` | 单元测试（见 5.4.8） |
| 本地假服务 | `scripts/fake_user_service.py` | 手工联调、演示降级与超时 |
| 真服务 / Mock Server | 完整环境 | 集成测试、契约测试 |

> 三种手段都在"改代码以外"完成，不需要为了测试而给业务代码加 `if DEBUG`。
> 这是 5.4.1 那个"只依赖接口"的设计带来的直接好处。

---

### 5.4.7 httpx 客户端：连接池与重试

`utils/http_client.py` 的核心：

```python
RETRYABLE_STATUS = frozenset({429, 500, 502, 503, 504})


class HttpClient:
    """异步 HTTP 客户端：连接池 + 超时 + 指数退避重试 + 结构化日志。

    用法：
        client = HttpClient("https://api.example.com")
        await client.get("/users/1")
        await client.aclose()          # 应用关闭时必须调用
    """

    def __init__(self, base_url: str = "", *, timeout: float = 10.0,
                 connect_timeout: float = 5.0, max_retries: int = 3,
                 backoff_base: float = 0.2,
                 transport: httpx.AsyncBaseTransport | None = None) -> None:
        # transport 参数专门为测试留的后门：可以注入 MockTransport，不真发网络请求
        self._client = httpx.AsyncClient(
            base_url=base_url,
            timeout=httpx.Timeout(timeout, connect=connect_timeout),
            limits=httpx.Limits(max_connections=100, max_keepalive_connections=20),
            headers=headers or {},
            transport=transport,
        )
```

**四个必须讲清的设计点：**

**① 连接池必须全局共享**

```python
# ❌ 错误：每个请求新建客户端
async def get_user():
    async with httpx.AsyncClient() as client:     # 每次 TCP 握手 + TLS 握手
        return await client.get("...")

# ✅ 正确：一个实例活在整个应用生命周期（本项目放在 app.state，见 5.6.4）
```

> **Java 类比**：Apache HttpClient 的 `PoolingHttpClientConnectionManager`。同一个道理。

**② 超时必须显式设置**

`httpx.Timeout(timeout, connect=connect_timeout)` —— 总超时 10s，连接超时 5s。

不设超时的后果：外部服务挂了 → 你的所有请求线程全部卡住 → 整个服务不可用（**级联故障**）。超时是熔断降级的前提。

**③ 只重试"值得重试"的错误**

```python
if response.status_code in RETRYABLE_STATUS:      # 429/5xx：可能是临时的，重试
    last_error = HttpClientError(...)
elif response.status_code >= 400:                 # 4xx：我请求有问题，重试也没用
    raise HttpClientError(...)
```

**重试 4xx 是常见错误**——客户端传错参数，重试 3 次还是错，白白放大流量（还可能把对方打挂）。

**④ 指数退避而不是固定间隔**

```python
wait = self._backoff_base * (2 ** (attempt - 1))   # 0.2s → 0.4s → 0.8s
```

固定间隔重试会造成**重试风暴**：服务恢复瞬间，所有客户端同时重试，再次打挂。指数退避 + 随机抖动（jitter）是标准做法。

> 本项目没加 jitter，生产环境建议加：`wait * (0.5 + random.random())`。

**⑤ `transport` 参数是为测试留的后门**

```python
# 测试里注入 MockTransport，不发真实网络请求
transport = httpx.MockTransport(handler)
client = HttpClient("http://fake", transport=transport)
```

"为测试留一个注入点"是低成本高回报的设计——不需要 mock 框架打补丁。

---

### 5.4.8 ✅ 动手验证 5-6：服务层的业务规则，跑起来看

服务层是规则最密的一层。我们不另写测试脚本，直接起服务、用 `curl` 把规则走一遍。
（演示"调用外部服务"需要假用户服务在跑：`python scripts/fake_user_service.py --users alice,bob,carol`）

```bash
# A1 创建合法任务（负责人 alice 在名单里）→ 201
curl -s -X POST http://127.0.0.1:8123/api/v1/tasks \
     -H "Content-Type: application/json" \
     -d '{"title":"修复登录页 500","priority":"urgent","assignee":"alice","tags":["backend","bug"]}'
{"code":0,"message":"创建成功","data":{"title":"修复登录页 500","description":null,"priority":"urgent",
 "assignee":"alice","tags":["backend","bug"],"due_date":null,"id":"78263bb895d3","status":"todo",
 "created_at":"2026-09-16T11:45:57.822400","updated_at":"2026-09-16T11:45:57.822400",
 "completed_at":null,"is_overdue":false}}
HTTP 201

# A2 负责人不存在（nobody 不在名单）→ 业务校验 422
curl -s -X POST http://127.0.0.1:8123/api/v1/tasks -H "Content-Type: application/json" \
     -d '{"title":"无人认领的任务","assignee":"nobody"}'
{"code":422,"message":"负责人不存在: nobody","details":{"assignee":"nobody"}}
HTTP 422

# A3 状态机：刚建的任务是 todo，直接流转到 done 非法 → 409
TID=$(curl -s -X POST http://127.0.0.1:8123/api/v1/tasks \
      -H "Content-Type: application/json" -d '{"title":"状态机实验","assignee":"bob"}' \
      | python -c "import sys,json;print(json.load(sys.stdin)['data']['id'])")
curl -s -X POST http://127.0.0.1:8123/api/v1/tasks/$TID/transition \
     -H "Content-Type: application/json" -d '{"target":"done"}'
{"code":409,"message":"不允许的状态流转: todo → done",
 "details":{"current":"todo","target":"done","allowed":["cancelled","in_progress"]}}
HTTP 409

# A4 部分更新：只改 title，其余字段保持原值（PATCH 语义）
curl -s -X PATCH http://127.0.0.1:8123/api/v1/tasks/$TID \
     -H "Content-Type: application/json" -d '{"title":"状态机实验（已改名）"}'
{"code":0,"message":"更新成功","data":{"title":"状态机实验（已改名）","description":null,
 "priority":"medium","assignee":"bob","tags":[],"due_date":null,"id":"3a55bccb4f47",
 "status":"todo","created_at":"2026-09-16T11:45:57.935812","updated_at":"2026-09-16T11:45:58.115835",
 "completed_at":null,"is_overdue":false}}
HTTP 200
```

四条规则逐一坐实：

- **外部依赖校验**：`assignee` 不在名单 → 422，且错误信息指向具体字段（`details.assignee`）。
  链路真相是：路由收到 `TaskCreate` → Service 调 `UserService.exists()` → 假用户服务返回 `{"exists":false}` → 抛 `ValidationException` → 异常处理器转 422。
- **状态机**：`todo → done` 不在允许表里 → 409，响应里还把"允许转到哪"（`allowed`）告诉你，前端能直接拿去做按钮置灰。
- **PATCH 语义**：只传 `title`，`priority`/`assignee`/`tags` 都维持原值——`exclude_unset=True` 起作用了。

> **和单元测试的关系**：上面这些规则，5.12 节会用 `pytest` 钉成长期保障（57 个单测 0.32 秒）。
> 但**第一次确认"规则对不对"，靠的是现在这样跑起来看一眼**——更快、更贴近真实调用。
> 判断标准就一句：**能用单元测试覆盖的规则，最终都交给 pytest；但验证当下对不对，先跑起来。**

仓储层怎么"跑起来看"，下一节结尾见。

---

## 5.5 把“数据从哪来”隔离出去：仓储层

> 5.4.1 留了个尾巴：`TaskRepository` 到底是什么。这一节把它补全。
> 分层的唯一目的是**让“变化”被隔离在某一层里**，而“换数据库”是最典型的变化。

### 5.5.1 用 Protocol 定义接口

`src/taskflow/repositories/task_repo.py` 开头：

```python
from typing import Protocol


class TaskRepository(Protocol):
    """仓储接口。

    用 Protocol 而不是 ABC：
    实现类不需要显式继承它，只要"长得像"就算实现了（结构化子类型）。
    对应 Java 的 interface —— 但鸭子类型，耦合更低。
    """

    async def add(self, task: TaskRecord) -> TaskRecord:
        """新增任务；id 已存在时抛出 ValueError。"""
        ...

    async def get(self, task_id: str) -> TaskRecord | None:
        """按 id 查询，不存在返回 None（不要抛异常，让 Service 决定语义）。"""
        ...

    async def update(self, task: TaskRecord) -> TaskRecord: ...
    async def delete(self, task_id: str) -> bool: ...
    async def search(self, query: TaskQuery) -> tuple[list[TaskRecord], int]: ...
    async def list_all(self) -> list[TaskRecord]: ...
```

**`Protocol` 是什么？**

Python 3.8+ 引入的**结构化子类型**（Structural Subtyping），通俗叫"静态鸭子类型"。

```python
class Flyable(Protocol):
    def fly(self) -> None: ...

class Bird:
    def fly(self) -> None:      # 没有写 class Bird(Flyable)
        print("扇翅膀")

def take_off(thing: Flyable) -> None:
    thing.fly()

take_off(Bird())     # ✅ 类型检查器认可：Bird 有 fly()，就"是" Flyable
```

对比两种方式：

| 方式 | 写法 | 特点 |
|------|------|------|
| `Protocol`（本项目） | `class InMemoryTaskRepository:` | 不用继承，实现类和接口**零耦合** |
| `ABC`（抽象基类） | `class InMemoryTaskRepository(TaskRepository):` | 必须显式继承，不实现抽象方法就报错 |

> **Java 类比**：`Protocol` ≈ Java 的 `interface`，但**不需要 `implements` 关键字**。
> Java 是"名义子类型"（必须声明实现关系），Python Protocol 是"结构子类型"（有这个方法就算）。
>
> 实用价值：给第三方类做适配时，你不用改它的源码去继承你的接口。

**`...` 是什么？** 方法体里的 `...` 是 `Ellipsis`，表示"这里没有实现"。在 Protocol 里这就是标准写法——只声明签名。

### 5.5.2 内存实现

```python
class InMemoryTaskRepository:
    """内存实现：用一个 dict 存数据。"""

    def __init__(self) -> None:
        self._tasks: dict[str, TaskRecord] = {}
        self._lock = threading.Lock()

    async def add(self, task: TaskRecord) -> TaskRecord:
        with self._lock:
            if task.id in self._tasks:
                raise ValueError(f"任务已存在: {task.id}")
            self._tasks[task.id] = task
            return task

    async def get(self, task_id: str) -> TaskRecord | None:
        return self._tasks.get(task_id)

    async def delete(self, task_id: str) -> bool:
        with self._lock:
            return self._tasks.pop(task_id, None) is not None
```

**问题一：都是 `async`，但里面一个 `await` 都没有，为什么要这样写？**

因为**接口形状必须提前对齐**。假如现在写成同步的 `def add()`，将来换成 PostgreSQL 实现时：

```python
# 换成数据库后
async def add(self, task):        # 必须是 async（数据库 IO 要 await）
    await self._session.execute(...)
```

调用方 Service 里所有 `await repo.add(...)` 全部要改成 `repo.add(...)`——**改的是几十处业务代码**。

提前统一成 `async`，换存储时只改仓储实现，Service 一行不动。这就是**面向接口编程**的实际收益。

**问题二：既然是 async（单线程事件循环），为什么还要加锁？**

因为 FastAPI 的线程池：`def`（非 async）路由会被丢进线程池并发执行。即便你全用 `async def`，也可能有同步代码路径。更现实的原因是——**这把锁是为将来准备的**：换成真数据库时，并发由数据库事务保证；内存实现下，`threading.Lock` 是最低成本的正确性保障。

> 一句话：内存仓储是"教学用的替身"，但它的接口和并发语义都按真实实现来设计。

**问题三：`get()` 为什么返回 `None` 而不抛异常？**

这是**分层职责**问题。"查不到"在 HTTP 语义里是 404，但**仓储层不该知道 HTTP**。它的职责是"返回数据或没有数据"，由 Service 决定"没有数据"意味着 404、400 还是别的。

```python
# ❌ 仓储里抛 NotFoundException（这是 Service 的活）
async def get(self, task_id: str) -> TaskRecord:
    task = self._tasks.get(task_id)
    if task is None:
        raise NotFoundException("任务", task_id)   # 仓储层不该 import HTTP 异常
    return task

# ✅ 仓储返回 None，Service 决定语义
async def get(self, task_id: str) -> TaskRecord | None:
    return self._tasks.get(task_id)
```

### 5.5.3 过滤 → 排序 → 分页

```python
async def search(self, query: TaskQuery) -> tuple[list[TaskRecord], int]:
    """过滤 → 排序 → 分页。

    真实项目里这三步应该下推到数据库（WHERE / ORDER BY / LIMIT OFFSET）；
    内存实现只是把逻辑照抄一遍，方便本地跑通。
    """
    records = [r for r in self._tasks.values() if self._matches(r, query)]

    records.sort(key=lambda r: self._sort_key(r, query.sort_by), reverse=query.desc)

    total = len(records)
    start = (query.page - 1) * query.page_size
    end = start + query.page_size
    return records[start:end], total
```

**为什么要返回 `(当前页数据, 总数)` 这个元组？**

因为前端分页组件需要"总共多少条"才能算出有几页。这两步必须是一次查询的两个产出——**先算 total 再切片**。

> ⚠️ **生产提示**：内存里 `len()` 是 O(1)，数据库里 `COUNT(*)` 在大表上可能很慢（几秒）。
> 数据量过百万后，常见做法是：
> - 不返回精确 total，只返回"是否还有下一页"（游标分页）；
> - 或缓存/近似计数（如 PostgreSQL 的 `reltuples` 估算）。

**排序的坑：None 和具体值不能直接比较**

```python
@staticmethod
def _sort_key(record: TaskRecord, sort_by: str) -> tuple[int, object]:
    """返回 (是否为None, 值) 的元组：None 永远排在有值后面。"""
    if sort_by == "priority":
        return (0, _PRIORITY_ORDER[record.priority])
    raw = getattr(record, sort_by, None)
    if raw is None:
        return (1, "")
    return (0, raw)
```

按 `due_date` 排序时，有些任务没有截止日期（`None`）。直接 `sorted(..., key=lambda r: r.due_date)` 会抛：

```
TypeError: '<' not supported between instances of 'NoneType' and 'datetime.date'
```

解法：**把排序键改成元组 `(是否为空, 值)`**。比较元组时先比第一个元素——有值的（0）永远排在没有值的（1）前面，且不会拿 `None` 和 `date` 比较。

这是 Python 排序的常用技巧。

**优先级排序为什么要用映射表？**

因为 `TaskPriority` 是字符串枚举，`"urgent" < "low"` 按字母序比较，结果毫无业务意义。所以定义权重：

```python
_PRIORITY_ORDER = {
    TaskPriority.LOW: 0,
    TaskPriority.MEDIUM: 1,
    TaskPriority.HIGH: 2,
    TaskPriority.URGENT: 3,
}
```

配合默认的 `desc=True`（倒序），URGENT 排最前——符合"先处理最紧急的"直觉。

### 5.5.4 查询对象 `TaskQuery`：为什么用 dataclass

```python
@dataclass(slots=True)
class TaskQuery:
    """查询条件对象（不是 HTTP 入参模型，而是传给仓储层的查询对象）。

    用 dataclass 而不是 Pydantic 模型：它只在内部流转，不需要校验和序列化。
    """
    status: TaskStatus | None = None
    priority: TaskPriority | None = None
    assignee: str | None = None
    tag: str | None = None
    keyword: str | None = None
    page: int = 1
    page_size: int = 20
    sort_by: str = "created_at"
    desc: bool = True
    only_overdue: bool = False
    # "逾期"是相对概念，必须由调用方给定"今天"是哪天，
    # 仓储层自己调 datetime.now() 会让测试不可复现。
    overdue_before: date | None = None
    extra: dict[str, object] = field(default_factory=dict)
```

**为什么不直接把 10 个参数传给 `search()`？**

```python
# ❌ 参数地狱
async def search(status, priority, assignee, tag, keyword,
                 page, page_size, sort_by, desc, only_overdue): ...

# ✅ 一个对象
async def search(query: TaskQuery): ...
```

对象方式的好处：加筛选条件时**不用改方法签名**，所有调用方不受影响。

**为什么是 `dataclass` 不是 `BaseModel`？**

| | Pydantic `BaseModel` | `dataclass` |
|---|---|---|
| 校验 | 有（构造即校验） | 无 |
| 序列化 | 有 | 简单支持 |
| 性能 | 慢一些（校验开销） | 快约 10 倍 |
| 用途 | 系统边界（HTTP 入参/出参、配置） | 内部数据结构 |

`TaskQuery` 由 Service 从**已校验过**的路由参数构造，不需要二次校验——用 dataclass 更快更轻。

`slots=True` 是 Python 3.10+ 特性：禁止动态加属性，**省内存 + 防拼写错误**（写错字段名会报错而不是默默创建）。

---

### 5.5.5 ✅ 动手验证 5-7：换存储实现，Service 一行不动

分层到底有没有用，只有一个检验标准：**换掉一层的实现，其他层要不要改？**
下面这段脚本往 `TaskService` 里塞了两个完全不同的仓储实现——一个基于 `dict`，一个基于 `list`
（假装它是数据库实现）——然后跑同一段业务代码：

```python
import asyncio
from datetime import datetime

from taskflow.models.task import TaskCreate, TaskQuery, TaskRecord
from taskflow.repositories.task_repo import InMemoryTaskRepository
from taskflow.services.task_service import TaskService

NOW = datetime(2026, 1, 15, 10, 0, 0)


class PostgresLikeRepository:
    """假装这是数据库实现：内部结构完全不同（list + 线性扫描），但方法签名一模一样。"""

    def __init__(self) -> None:
        self._rows: list[TaskRecord] = []

    async def add(self, task):
        self._rows.append(task)
        return task

    async def get(self, task_id):
        return next((r for r in self._rows if r.id == task_id), None)

    async def update(self, task):
        return task

    async def delete(self, task_id):
        before = len(self._rows)
        self._rows = [r for r in self._rows if r.id != task_id]
        return len(self._rows) < before

    async def search(self, query: TaskQuery):
        return self._rows[: query.page_size], len(self._rows)

    async def list_all(self):
        return list(self._rows)


async def demo(repo, label: str) -> None:
    service = TaskService(repo, now=lambda: NOW)          # ← 唯一的差别在这一行
    created = await service.create_task(TaskCreate(title="换实现实验"))
    loaded = await service.get_task(created.id)
    print(f"{label:28s} create→{created.id}  get→{loaded.title!r}")


asyncio.run(demo(InMemoryTaskRepository(), "InMemoryTaskRepository"))
asyncio.run(demo(PostgresLikeRepository(), "PostgresLikeRepository"))
```

真实输出：

```
InMemoryTaskRepository       create→1b89c7e63d83  get→'换实现实验'
PostgresLikeRepository       create→94bab3891c54  get→'换实现实验'
```

再确认一件事——`TaskService` 的源码里有没有出现过具体实现的名字：

```pycon
>>> import inspect
>>> from taskflow.services.task_service import TaskService
>>> src = inspect.getsource(TaskService)
>>> [n for n in ("InMemoryTaskRepository", "PostgresLikeRepository") if n in src]
[]
```

**空列表。** 服务层只认识 `TaskRepository` 这个 `Protocol`，
所以 5.13.1 节里"从内存换成 PostgreSQL"才敢说"Service 一行不用改"——这不是设计口号，是可执行的结论。

#### ✅ 动手验证 5-8：仓储层，跑起来看"真的存进去了"

分层有没有用，前面 5-7 已经用"换实现"证明过。这里再用**跑起来**的方式确认另一件事：
数据跨请求仍然可见 = 真的落进了仓储，不是每次请求重新 new 的空对象。
（应用沿用 5.4 节的起法：`PYTHONPATH=src uvicorn taskflow.main:app --port 8123`，跑在 `:8123`）

```bash
# B1 连续创建 3 个任务（都返回 201）
curl -s -o /dev/null -w "%{http_code}\n" -X POST http://127.0.0.1:8123/api/v1/tasks \
     -H "Content-Type: application/json" -d '{"title":"写接口文档"}'        # 201
curl -s -o /dev/null -w "%{http_code}\n" -X POST http://127.0.0.1:8123/api/v1/tasks \
     -H "Content-Type: application/json" -d '{"title":"修分页 bug"}'         # 201
curl -s -o /dev/null -w "%{http_code}\n" -X POST http://127.0.0.1:8123/api/v1/tasks \
     -H "Content-Type: application/json" -d '{"title":"对需求评审"}'         # 201

# B2 列表：total 不为 0，且跨请求仍可见 → 真的持久化了
curl -s "http://127.0.0.1:8123/api/v1/tasks" | python -c "import sys,json;d=json.load(sys.stdin)['data'];print('total =',d['total'],'本页 =',len(d['items']))"
# total = 10  本页条数 = 10

# B3 过滤：只看 priority=urgent
curl -s "http://127.0.0.1:8123/api/v1/tasks?priority=urgent" | python -c "import sys,json;d=json.load(sys.stdin)['data'];print('total =',d['total'],'titles =',[i['title'] for i in d['items']])"
# total = 2  titles = ['修复登录页 500', '修复登录页 500 错误']

# B4 分页：page=1&page_size=2，看分页元数据
curl -s "http://127.0.0.1:8123/api/v1/tasks?page=1&page_size=2" | python -c "import sys,json;d=json.load(sys.stdin)['data'];print('page=%s page_size=%s total=%s 本页=%s'%(d['page'],d['page_size'],d['total'],len(d['items'])))"
# page=1 page_size=2 total=10 本页=2

# B5 排序：按 created_at 升序（desc=false），最早建的排第一
curl -s "http://127.0.0.1:8123/api/v1/tasks?sort_by=created_at&desc=false&page_size=3" | python -c "import sys,json;d=json.load(sys.stdin)['data'];print('顺序 =',[i['title'] for i in d['items']])"
# 顺序 = ['清理废弃的 feature flag', '升级 FastAPI 到 0.115', '整理季度技术分享材料']
```

注意 `search` 的三步（**过滤 → 排序 → 分页**）缺一不可，而且顺序不能换——
先分页再排序就错了，先排序再过滤就白算了。仓储层的接口设计已经把正确的顺序"焊死"在实现里，
调用方（Service）不需要知道这件事。

---

## 5.6 把线接起来：依赖注入与生命周期

> 四层都有了，但它们还是“散装”的：路由怎么拿到 Service？Service 怎么拿到仓储？
> 这一节把线接起来——而且你会看到，**接线方式的改变应该是“行为不变”的**。

### 5.6.1 FastAPI 的 DI 与 Spring 的本质区别

`src/taskflow/api/deps.py` 的完整结构：

```python
from typing import Annotated
from fastapi import Depends, Request


def get_repository(request: Request) -> TaskRepository:
    """取仓储实例。测试时通过 app.dependency_overrides 换成假实现。"""
    return request.app.state.repository


def get_user_service(request: Request) -> UserService:
    return request.app.state.user_service


def get_task_service(
    repository: Annotated[TaskRepository, Depends(get_repository)],
    user_service: Annotated[UserService, Depends(get_user_service)],
) -> TaskService:
    """构造业务服务。"""
    return TaskService(repository, user_service)
```

**FastAPI 的 DI 有三个特点，Java 程序员需要适应：**

| 维度 | Spring | FastAPI |
|------|--------|---------|
| 实现方式 | IoC 容器 + 注解扫描 | **函数参数声明** |
| 配置文件 | XML / `@Configuration` 类 | 无——`Depends(get_xxx)` 就是配置 |
| 作用域 | singleton / prototype / request / session | 默认**请求级缓存**（同一请求内只解析一次） |

**核心机制**：路由函数**声明一个带 `Depends` 的参数**，框架在调用路由前先解析依赖：

```python
@router.get("/tasks")
async def list_tasks(service: TaskServiceDep):   # ← 框架先执行 get_task_service()
    ...                                          #   它又依赖 get_repository()
                                                 #   递归解析完整依赖图，再调用本函数
```

**依赖可以层层嵌套**，框架按依赖图自动解析。`get_task_service` 依赖 `get_repository` 和 `get_user_service`，框架会先解析后者。

### 5.6.2 `Annotated[X, Depends(fn)]` 写法

```python
# 老写法（不推荐）
def list_tasks(service: TaskService = Depends(get_task_service)): ...

# 新写法（FastAPI 0.95+ 推荐）
TaskServiceDep = Annotated[TaskService, Depends(get_task_service)]

def list_tasks(service: TaskServiceDep): ...
```

**为什么推荐 `Annotated`？**

`Annotated[T, metadata]` 是 Python 3.9+ 的标准语法，意思是"类型 T，附带元数据"。好处：

1. **类型信息保留完整**——IDE 和类型检查器知道 `service` 是 `TaskService`，有完整补全；
2. **依赖声明可复用**——定义一次 `TaskServiceDep`，所有路由直接用，不用重复写 `Depends(...)`；
3. **不污染默认值**——老写法把依赖塞进参数默认值，容易和真正的默认值冲突。

本项目的类型别名集中定义：

```python
SettingsDep     = Annotated[Settings, Depends(get_settings)]
RepositoryDep   = Annotated[TaskRepository, Depends(get_repository)]
TaskServiceDep  = Annotated[TaskService, Depends(get_task_service)]
UserServiceDep  = Annotated[UserService, Depends(get_user_service)]
AuditDep        = Annotated[RequestAudit, Depends(get_audit)]
```

### 5.6.3 yield 型依赖：带“释放逻辑”的依赖

```python
@dataclass(slots=True)
class RequestAudit:
    """一次请求的审计上下文。"""
    path: str
    started_at: datetime


async def get_audit(request: Request) -> AsyncIterator[RequestAudit]:
    """yield 型依赖：yield 之前 = 获取资源，yield 之后 = 释放资源。

    对应 Java：try-with-resources，或 Spring 的 @Transactional 环绕通知。
    """
    audit = RequestAudit(path=request.url.path, started_at=datetime.now())
    logger.debug(f"审计开始: {audit.path}")
    try:
        yield audit                    # ← 路由函数在这里执行
    finally:
        elapsed_ms = (datetime.now() - audit.started_at).total_seconds() * 1000
        logger.debug(f"审计结束: {audit.path} 耗时 {elapsed_ms:.1f}ms")
```

**执行顺序**（这是理解异步依赖的关键）：

```
1. 执行 yield 之前的代码（准备资源）
2. yield 值给路由函数
3. 路由函数执行完毕（哪怕抛异常）
4. 回到 yield 之后，执行清理代码
```

**最常见的实战用法是数据库会话**（代码注释里有范例）：

```python
async def get_db():
    session = SessionLocal()
    try:
        yield session                 # 路由函数执行
        await session.commit()        # 正常结束 → 提交
    except Exception:
        await session.rollback()      # 异常 → 回滚
        raise
    finally:
        await session.close()         # 一定会执行
```

> **Java 类比**：`try-with-resources`（自动关闭）+ `@Transactional`（自动提交/回滚）的组合。
> Python 用 `yield` + `try/finally` 实现，更底层但更灵活。

### 5.6.4 `app.state` 与 `lifespan`：单例放在哪、什么时候创建

**依赖函数从哪里取对象？** 答案是"不能每次请求都新建"。像仓储、HTTP 连接池这类东西，
必须活在整个进程周期里、跨请求共享。FastAPI 给的位置是 `app.state` + `lifespan`：

```python
@asynccontextmanager
async def lifespan(app: FastAPI) -> AsyncIterator[None]:
    """应用生命周期：yield 之前是启动，yield 之后是关闭。

    对应 Java：@PostConstruct / @PreDestroy。
    """
    # ===== 启动 =====
    app.state.repository = InMemoryTaskRepository()
    await seed_demo_data(app.state.repository)

    app.state.http_client = HttpClient(
        base_url=settings.user_service_url,
        timeout=settings.user_service_timeout,
    )
    app.state.user_service = UserService(
        app.state.http_client, enabled=settings.user_service_enabled
    )
    logger.info(f"{settings.app_name} 启动完成 (env={settings.app_env}, debug={settings.debug})")

    yield   # ← 应用在这里对外提供服务

    # ===== 关闭 =====
    await app.state.http_client.aclose()
    logger.info("应用已关闭，资源已释放")
```

**`yield` 之后的代码会在应用关闭时执行**——这是释放资源的正确位置：

- 关闭数据库连接池
- 关闭 HTTP 客户端（`aclose()`）
- 等待后台任务完成
- 刷盘、上报指标

> 上面代码里的 `settings` 是"一份配置对象"，5.9 节展开。现在只需要知道：
> 需要"进程级唯一、启动时创建、关闭时释放"的东西，都放这里。

**为什么必须放在 lifespan 而不是模块顶层？**

模块顶层代码在 `import` 时执行。如果测试 import 了 50 次，就会创建 50 个连接池——而且没有任何地方能关闭它们。

**`app.state` 是什么？**

FastAPI 提供的**应用级共享存储**，类型是任意对象。本项目把"活在整个进程生命周期"的单例放在这里：

```python
app.state.repository     # 仓储（数据在内存里，必须跨请求共享）
app.state.http_client    # HTTP 连接池（复用连接）
app.state.user_service   # 外部服务客户端
```

然后依赖函数从这里取（见 5.6.1 的依赖函数）：

```python
def get_repository(request: Request) -> TaskRepository:
    return request.app.state.repository
```

**为什么不用全局变量？**

因为全局变量和测试冲突：测试 A 往全局仓储塞了数据，测试 B 读到了——用例互相污染。用 `app.state` + `dependency_overrides`，每个测试用新的 app 实例，数据天然隔离。

> **Java 类比**：`app.state` ≈ ApplicationContext 里的单例 Bean。

### 5.6.5 `dependency_overrides`：测试替换的官方机制

```python
app = create_app()
app.dependency_overrides[get_repository] = lambda: fake_repository
```

**不改一行业务代码，就能把真实依赖换成测试替身。**

> **Java 类比**：`@MockBean` / `@TestConfiguration` 替换 Bean。

本项目的 `tests/conftest.py` 里这样用：

```python
def build_test_client(repository, user_service):
    counter = itertools.count(1)

    def fake_task_service() -> TaskService:
        return TaskService(
            repository,
            user_service,
            now=lambda: FIXED_NOW,                       # 固定时间
            id_factory=lambda: f"gen-{next(counter):03d}",  # 可预测 ID
        )

    app = create_app()
    app.dependency_overrides[get_repository] = lambda: repository
    app.dependency_overrides[get_user_service] = lambda: user_service
    app.dependency_overrides[get_task_service] = fake_task_service   # ← 连时间都固定了

    with TestClient(app) as test_client:
        yield test_client

    app.dependency_overrides.clear()      # 用完清理，避免污染其他用例
```

**为什么还要覆写 `get_task_service`（而不只是仓储）？**

因为 `get_task_service` 里 `new TaskService(...)` 时用的是**默认的时间函数和 ID 生成器**。测试需要"确定性"，所以整个 Service 的构造过程都要接管。

这一点说明：**"时间和 ID 做成构造参数"这个决定，在测试阶段得到了回报。**

> ⚠️ **注意 `dependency_overrides.clear()`**
> 如果不清理，覆写会残留在 app 实例上。由于 `create_app()` 每个用例新建 app，本项目影响不大；但如果你用模块级单例 app，漏掉这行会导致测试互相污染。

### 5.6.6 ✅ 动手验证 5-9：接好线之后，行为必须一模一样

依赖注入是**结构性改动**，不是功能改动。所以验证方法很直接：
**把 5.2 / 5.3 那几条 curl 原样再跑一遍，输出应该完全一致。**

```bash
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks -H "Content-Type: application/json" \
       -d '{"title":"修复登录页 500","priority":"urgent","assignee":"alice","tags":["backend","bug"]}'
{"code":0,"message":"创建成功","data":{"title":"修复登录页 500","description":null,"priority":"urgent",
 "assignee":"alice","tags":["backend","bug"],"due_date":null,"id":"4549a31cf5f1","status":"todo",
 "created_at":"2026-09-16T11:11:22.002337","updated_at":"2026-09-16T11:11:22.002337",
 "completed_at":null,"is_overdue":false}}
HTTP 201

$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks -H "Content-Type: application/json" -d '{"priority":"high"}'
{"code":422,"message":"参数校验失败","details":[{"field":"title","message":"Field required","type":"missing"}]}
HTTP 422
```

> **如果输出变了，说明你在重构时改了行为**——这种情况要停下来查，不要"顺手修一下"。
> 重构和改需求是两件事，混在一起做，出问题时就分不清是谁引起的。

那 DI 换来了什么？**测试可以不碰业务代码就替换整条依赖链**——这是 5.12 集成测试里
`app.dependency_overrides` 的用法，届时你会看到：构造 Service 时把时间、ID 生成器都接管了，
测出来的结果才能精确断言。

> **为什么是"行为不变"的验证？** 依赖注入是结构性改动，不是功能改动。
> 所以验证方法很直接：把 5.2 / 5.3 那几条 `curl` 原样再跑一遍（见上面的输出），
> 和接线前输出完全一致，就说明你只是"换了接线方式"，没动行为。
> 如果输出变了，说明你在重构时顺手改了需求——这种情况要停下来查，别"顺手修一下"。

> **Java 类比**：`@SpringBootTest(webEnvironment = MOCK)` + `MockMvc` —— TestClient 在进程内直接调 ASGI 应用，
> 中间件、依赖注入、异常处理器、路由全部真实执行，只是不监听端口。

### 5.6.7 本节小结：DI 的四条规律

1. **路由声明参数 = 声明依赖**，没有容器，依赖图在代码里显式可见；
2. **`Annotated[X, Depends(fn)]` 是官方推荐写法**，类型信息完整、可复用；
3. **需要清理资源就用 `yield` 依赖**，`finally` 一定执行；
4. 补充一条：**"活在整个进程周期"的东西放 `app.state`，在 `lifespan` 里创建和释放**，
   不要用模块级全局变量——否则测试之间会互相污染。

到这里，一条完整的调用链已经通了：

```
路由（5.2）→ 依赖注入（5.6）→ 服务层（5.4）→ 仓储层（5.5）
                    ↑
              模型层（5.3）在两端把关：进来的入参、出去的出参
```

**但错误还是一条"野路子"**：现在 `NotFoundException` 抛出去了，谁来接？
如果没有处理器，FastAPI 会返回一个 500 + 一堆堆栈。下一节解决这件事。

---

## 5.7 出口的统一：业务异常如何变成 HTTP 响应

### 5.7.1 异常体系设计

`src/taskflow/core/exceptions.py`：

```python
class AppException(Exception):
    """应用异常基类。"""
    def __init__(self, message: str, *, code: int = 500, status_code: int = 500,
                 details: dict[str, Any] | None = None) -> None:
        self.message = message
        self.code = code                  # 业务码（响应体里的 code）
        self.status_code = status_code    # HTTP 状态码
        self.details: dict[str, Any] = details or {}
        super().__init__(message)


class NotFoundException(AppException):
    """资源不存在 → 404。"""
    def __init__(self, resource: str, resource_id: str) -> None:
        super().__init__(f"{resource}不存在: {resource_id}", code=404, status_code=404,
                         details={"resource": resource, "id": resource_id})


class ValidationException(AppException):
    """业务校验失败 → 422。"""
    def __init__(self, message: str, details: dict[str, Any] | None = None) -> None:
        super().__init__(message, code=422, status_code=422, details=details)


class ConflictException(AppException):
    """状态冲突 → 409。"""
    def __init__(self, message: str, details: dict[str, Any] | None = None) -> None:
        super().__init__(message, code=409, status_code=409, details=details)


class ExternalServiceException(AppException):
    """调用外部服务失败 → 503。"""
    def __init__(self, service: str, message: str) -> None:
        super().__init__(f"外部服务异常({service}): {message}", code=503, status_code=503,
                         details={"service": service})
```

**为什么要区分 `code`（业务码）和 `status_code`（HTTP 码）？**

- HTTP 状态码**种类有限**（40 多个常用），表达不了细分业务错误；
- 业务码是给**前端程序**看的（用于分支处理），HTTP 码是给**基础设施**看的（网关、监控、CDN）。

比如"任务不存在"和"用户不存在"都是 404，但业务码可以不同，前端据此显示不同提示。

> **Java 类比**：自定义 `RuntimeException` 体系 + `@ControllerAdvice` / `@ExceptionHandler`。

### 5.7.2 四个异常处理器

```python
async def app_exception_handler(request: Request, exc: AppException) -> JSONResponse:
    """处理所有 AppException 子类。"""
    logger.warning(f"业务异常 [{exc.code}] {exc.message} | path={request.url.path}")
    return JSONResponse(
        status_code=exc.status_code,
        content={"code": exc.code, "message": exc.message, "details": exc.details or None},
    )


async def validation_exception_handler(request: Request, exc: RequestValidationError) -> JSONResponse:
    """把 FastAPI 默认的 422 错误改成和 AppException 一致的结构。"""
    errors = [
        {
            "field": ".".join(str(part) for part in err["loc"][1:]) or "body",
            "message": err["msg"],
            "type": err["type"],
        }
        for err in exc.errors()
    ]
    return JSONResponse(status_code=422,
                        content={"code": 422, "message": "参数校验失败", "details": errors})


async def http_exception_handler(request: Request, exc: StarletteHTTPException) -> JSONResponse:
    """统一 HTTPException（404/405 等框架抛出的）的响应体。"""
    return JSONResponse(status_code=exc.status_code,
                        content={"code": exc.status_code, "message": exc.detail, "details": None})


async def unhandled_exception_handler(request: Request, exc: Exception) -> JSONResponse:
    """兜底处理器：避免把堆栈抛给客户端。"""
    logger.exception(f"未捕获异常 | path={request.url.path} | {exc}")
    return JSONResponse(status_code=500,
                        content={"code": 500, "message": "服务器内部错误", "details": None})
```

**为什么要改 FastAPI 默认的 422 格式？**

默认长这样（对前端极不友好）：

```json
{"detail":[{"loc":["body","title"],"msg":"field required","type":"value_error.missing"}]}
```

统一后：

```json
{"code":422,"message":"参数校验失败",
 "details":[{"field":"title","message":"Field required","type":"missing"}]}
```

前端可以统一从 `details[].field` 取字段做表单高亮，不用解析 `loc` 数组的嵌套结构。

**`err["loc"][1:]` 是什么？**

`loc` 形如 `("body", "title")` 或 `("query", "page")`——第一个元素是**参数来源**，后面是字段路径。去掉第一段只留字段路径，正好是前端表单需要的字段名。

**兜底处理器为什么必须有？**

不注册的话，未捕获异常会：

1. 把**完整 traceback 返回给客户端**（泄露文件路径、代码片段——安全事故）；
2. 响应格式和你的 `ApiResponse` 完全不一致（前端解析崩溃）。

`logger.exception()` 会把堆栈写进日志（排查用），但响应里只有一句人话。

### 5.7.3 注册顺序与匹配规则

```python
app.add_exception_handler(AppException, app_exception_handler)
app.add_exception_handler(RequestValidationError, validation_exception_handler)
app.add_exception_handler(StarletteHTTPException, http_exception_handler)
app.add_exception_handler(Exception, unhandled_exception_handler)
```

**匹配规则**：先找**精确匹配**（异常类本身），找不到就沿 MRO 找**父类中最近的注册项**，最后才落到 `Exception`。

所以 `NotFoundException`（继承自 `AppException`）会走 `app_exception_handler` —— **子类自动命中父类的 handler**，不用给每个异常类都注册一遍。

> ⚠️ **注意 `RequestValidationError` 的位置**：它继承自 `Exception`，但因为先精确匹配到了自己的 handler，不会被兜底拦截。
> 注册顺序在 Starlette 里不影响匹配优先级（按类型查找，不是按注册顺序遍历），**但为了可读性建议按"具体到宽泛"排列**。

---

### 5.7.4 ✅ 动手验证 5-10：装处理器之前 vs 之后

先看**不装处理器**会发生什么。`NotFoundException` 是业务异常，语义是 404，
但没有处理器时框架不认识它：

```pycon
>>> from fastapi import FastAPI
>>> from fastapi.testclient import TestClient
>>> from taskflow.core.exceptions import NotFoundException
>>>
>>> app = FastAPI()
>>> @app.get("/tasks/{task_id}")
... async def get_task(task_id: str):
...     raise NotFoundException("任务", task_id)
...
>>> c = TestClient(app, raise_server_exceptions=False)
>>> r = c.get("/tasks/nope")
>>> print(r.status_code, r.text)
500 Internal Server Error          # ← 业务上明明是 404，出去变成 500
```

**两个后果**：业务码丢了（404 → 500），响应体也不是 JSON（前端解析必崩）。
装上处理器之后：

```bash
$ curl -s -w "\nHTTP %{http_code}\n" http://127.0.0.1:8123/api/v1/tasks/nope
{"code":404,"message":"任务不存在: nope","details":{"resource":"任务","id":"nope"}}
HTTP 404

$ curl -s -w "\nHTTP %{http_code}\n" -X POST http://127.0.0.1:8123/api/v1/tasks/demo-004/transition \
       -H "Content-Type: application/json" -d '{"target":"in_progress"}'
{"code":409,"message":"不允许的状态流转: done → in_progress","details":{"current":"done","target":"in_progress","allowed":[]}}
HTTP 409

$ curl -s -w "\nHTTP %{http_code}\n" -X POST http://127.0.0.1:8123/api/v1/tasks \
       -H "Content-Type: application/json" -d '{"priority":"high"}'
{"code":422,"message":"参数校验失败","details":[{"field":"title","message":"Field required","type":"missing"}]}
HTTP 422
```

三种错误，三种状态码，**同一个响应结构** `{code, message, details}`。前端只需要写一套错误处理。

现在回看 5.2.4 遗留的问题——FastAPI 默认的 422 是：

```json
{"detail":[{"type":"greater_than_equal","loc":["query","page"],"msg":"...","input":"0","ctx":{"ge":1}}]}
```

统一之后是：

```json
{"code":422,"message":"参数校验失败",
 "details":[{"field":"page","message":"Input should be greater than or equal to 1","type":"greater_than_equal"}]}
```

前端可以直接用 `details[].field` 定位到表单字段做高亮，**不用解析 `loc` 数组的嵌套结构**。
这就是 `validation_exception_handler` 存在的全部理由。

> **一个容易混淆的点**：同样是 422，"参数校验失败"和"负责人不存在"含义完全不同。
> 区分方法：`message == "参数校验失败"` 是**框架层**校验（字段级，看 `details[].field`）；
> 其他 message 是**业务层**校验（看 `message` 本身）。这条约定要写进前端对接文档。

---

## 5.8 横切关注点：中间件与日志

### 5.8.1 中间件的执行顺序（最容易搞反）

```python
app.add_middleware(RateLimitMiddleware, ...)
app.add_middleware(RequestContextMiddleware)
app.add_middleware(CORSMiddleware, ...)
```

**后添加的更靠外层**。上面这段的实际执行顺序：

```
请求 → CORS → RequestContext → RateLimit → 路由 → RateLimit → RequestContext → CORS → 响应
```

**洋葱模型**：请求从外往里穿，响应从里往外穿。

> 记忆方法：`add_middleware` 相当于"往已有中间件外面再包一层"。

### 5.8.2 纯 ASGI 中间件 vs `BaseHTTPMiddleware`

本项目同时用了两种写法，**这是有意为之的对比教学**：

```python
# ① 纯 ASGI 中间件（直接实现 __call__）
class RequestContextMiddleware:
    def __init__(self, app: ASGIApp) -> None:
        self.app = app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http":
            await self.app(scope, receive, send)     # websocket / lifespan 直接放行
            return

        request_id = uuid4().hex[:12]
        started = time.perf_counter()
        status_holder: dict[str, int] = {"status": 500}

        async def send_wrapper(message: MutableMapping[str, Any]) -> None:
            # 抓住 http.response.start 这一帧，就能拿到状态码并往响应头里塞东西
            if message["type"] == "http.response.start":
                status_holder["status"] = message["status"]
                headers = MutableHeaders(scope=message)
                headers.append("X-Request-ID", request_id)
            await send(message)

        try:
            await self.app(scope, receive, send_wrapper)
        finally:
            elapsed_ms = (time.perf_counter() - started) * 1000
            logger.info(f"{scope['method']} {scope['path']} → {status_holder['status']} "
                        f"({elapsed_ms:.1f}ms) rid={request_id}")


# ② BaseHTTPMiddleware（继承 + 实现 dispatch）
class RateLimitMiddleware(BaseHTTPMiddleware):
    async def dispatch(self, request: Request, call_next) -> Response:
        ...
        return await call_next(request)
```

**为什么 `RequestContextMiddleware` 必须写成纯 ASGI？**

因为 `BaseHTTPMiddleware` 会把响应体**全部收进内存**再转发。对普通 JSON 响应无所谓，但会让 `StreamingResponse` / SSE **流不起来**——客户端会等到响应结束才收到数据，5.10.4 节的 SSE 导出就废了。

| 中间件类型 | 写法 | 优点 | 缺点 |
|-----------|------|------|------|
| 纯 ASGI | 实现 `__call__(scope, receive, send)` | 性能最好，**支持流式** | 要理解 ASGI 协议细节 |
| `BaseHTTPMiddleware` | 继承 + `dispatch(request, call_next)` | 简单，拿到 `Request`/`Response` 对象 | **破坏流式响应**，有额外开销 |

**选择规则**：中间件要碰响应体 → 必须用纯 ASGI；只做请求侧处理（限流、鉴权）→ `BaseHTTPMiddleware` 够用。

**`send_wrapper` 的技巧**：ASGI 的响应是通过 `send()` 发送的一串消息。抓住 `http.response.start` 这一帧，就能拿到状态码并**往响应头里插入内容**：

```python
if message["type"] == "http.response.start":
    headers = MutableHeaders(scope=message)
    headers.append("X-Request-ID", request_id)   # 加响应头
```

效果（真实输出）：

```bash
$ curl -i http://127.0.0.1:8123/health
HTTP/1.1 200 OK
x-request-id: 5451cb13e99e          # ← 中间件注入
```

**`X-Request-ID` 的价值**：一次请求经过网关、应用、数据库，日志散落各处。有了统一的 request_id，就能把所有相关日志串起来——**分布式追踪的最小实现**。生产环境会升级成 OpenTelemetry TraceId（见 5.13.3）。

### 5.8.3 限流中间件

```python
class RateLimitMiddleware(BaseHTTPMiddleware):
    """滑动窗口限流（内存版）。"""
    def __init__(self, app: ASGIApp, max_requests: int = 100, window_seconds: int = 60):
        super().__init__(app)
        self.max_requests = max_requests
        self.window_seconds = window_seconds
        self._hits: dict[str, list[float]] = defaultdict(list)

    async def dispatch(self, request: Request, call_next) -> Response:
        client_ip = request.client.host if request.client else "unknown"
        now = time.time()

        # 只保留时间窗内的记录
        self._hits[client_ip] = [t for t in self._hits[client_ip] if now - t < self.window_seconds]

        if len(self._hits[client_ip]) >= self.max_requests:
            return Response(
                content='{"code":429,"message":"请求过于频繁，请稍后再试","details":null}',
                status_code=429,
                media_type="application/json",
                headers={"Retry-After": str(self.window_seconds)},
            )

        self._hits[client_ip].append(now)
        return await call_next(request)
```

**局限（代码注释里已标明）**：内存字典**只对本进程有效**。多副本部署时，每个副本独立计数——实际限流阈值变成 `N × max_requests`。生产环境必须用 Redis + Lua 脚本（原子操作）。

> 另外：`request.client.host` 在有反向代理时拿到的是**代理的 IP**。要用真实客户端 IP 得解析 `X-Forwarded-For`（并配置 `--forwarded-allow-ips`），否则所有请求都显示同一个 IP，限流直接把所有人挡在外面。

### 5.8.4 日志：loguru

```python
def setup_logging(level: str = "DEBUG", json_logs: bool = False) -> None:
    """配置全局日志。

    loguru 默认就有一个输出到 stderr 的 sink，
    所以第一步必须先 remove()，否则日志会打印两遍。
    """
    logger.remove()

    if json_logs:
        # 生产环境：输出 JSON，方便 ELK / Loki 采集
        logger.add(sys.stdout, level=level, serialize=True)
    else:
        # 开发环境：彩色、单行、带时间
        logger.add(
            sys.stdout,
            level=level,
            colorize=True,
            format=("<green>{time:HH:mm:ss.SSS}</green> | "
                    "<level>{level: <8}</level> | "
                    "<cyan>{name}</cyan>:<cyan>{function}</cyan> - "
                    "<level>{message}</level>"),
        )
```

**为什么用 loguru 而不是标准库 `logging`？**

标准库 `logging` 要配 Handler、Formatter、Filter、Logger 层级，二十行起步，且 `getLogger(__name__)` 到处传。loguru 的核心优势：

- **零配置可用**：`from loguru import logger; logger.info("x")`
- **`logger.remove()` 一键重置**（避免重复输出）
- **`logger.exception()` 自动带堆栈**
- **`serialize=True` 一行切换到 JSON 输出**

> **Java 类比**：loguru ≈ SLF4J + Logback，但省掉了 logback.xml。
>
> **标准库日志的第一大坑**：`logging` 的 root logger 会传播，配置不当就出现"每条日志打两遍"。loguru 的 `remove()` 从设计上解决了这个。

**使用要点**：

```python
logger.debug("详细调试信息")            # 开发用
logger.info("创建任务 {}: {}", id, title)   # 关键业务动作
logger.warning("限流触发: {}", ip)         # 可恢复的异常
logger.error("调用失败")                   # 需要处理
logger.exception("未捕获异常")             # 自动附加完整堆栈（只在 except 块里用）
```

**用 `{}` 占位而不是 f-string**：

```python
logger.info(f"创建任务 {task_id}")     # ❌ 不管什么日志级别，字符串都会先拼接
logger.info("创建任务 {}", task_id)     # ✅ 级别不够时跳过格式化，省性能
```

---

### 5.8.5 ✅ 动手验证 5-11：中间件真的生效了吗

**① `X-Request-ID` 注入**

```bash
$ curl -s -i http://127.0.0.1:8123/health | head -8
HTTP/1.1 200 OK
date: Wed, 16 Sep 2026 03:20:13 GMT
server: uvicorn
content-length: 68
content-type: application/json
x-request-id: 0d454131c670          # ← 中间件注入的，你的路由代码里没有这一行
```

**② 限流：把阈值调小，四次就能触发**

```bash
$ TASKFLOW_RATE_LIMIT_MAX_REQUESTS=3 \
  PYTHONPATH=src uvicorn taskflow.main:app --port 8123

$ for i in 1 2 3 4; do curl -s -o /dev/null -w "第 $i 次: HTTP %{http_code}\n" http://127.0.0.1:8123/health; done
第 1 次: HTTP 200
第 2 次: HTTP 200
第 3 次: HTTP 200
第 4 次: HTTP 429
```

被拦下时的完整响应：

```bash
$ curl -s -i http://127.0.0.1:8123/health | head -7
HTTP/1.1 429 Too Many Requests
date: Wed, 16 Sep 2026 03:20:44 GMT
server: uvicorn
retry-after: 60                      # ← 告诉客户端 60 秒后再试
content-length: 76
content-type: application/json
x-request-id: b7226c9113e7           # ← 注意：429 响应也带上了 request_id
```

**最后一行值得多想一下**：429 是限流中间件直接返回的，它并没有走到路由，
但它依然带着 `X-Request-ID`。这说明 `RequestContextMiddleware` 在**更外层**——
和本节开头那个"洋葱模型"的结论完全吻合：

```
CORS → RequestContext → RateLimit → 路由
        ↑ 请求先经过这里打上 ID，所以内层无论怎么返回（200 还是 429）都带着它
```

**③ 日志长什么样**

同一个请求会在日志里留下两行，`rid` 可以把它们串起来：

```
11:10:46.978 | DEBUG    | taskflow.api.deps:get_audit - 审计开始: /api/v1/tasks
11:10:46.979 | INFO     | taskflow.api.middleware:__call__ - POST /api/v1/tasks → 422 (1.9ms) rid=c417c85b60d1
11:10:49.105 | WARNING  | taskflow.core.exceptions:app_exception_handler - 业务异常 [404] 任务不存在: nope | path=/api/v1/tasks/nope
11:10:49.105 | INFO     | taskflow.api.middleware:__call__ - GET /api/v1/tasks/nope → 404 (1.9ms) rid=241e8789dc35
```

一次请求经过网关、应用、数据库，日志散落各处。有了统一的 `request_id`，
就能把所有相关日志串起来——**这是分布式追踪的最小实现**。生产环境会升级成
OpenTelemetry 的 TraceId（见 5.13.3）。

---

## 5.9 配置管理：12-factor，环境变量优先

### 5.9.1 pydantic-settings

```python
from functools import lru_cache
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """应用配置。字段默认值 = 开发环境默认值，可被环境变量/.env 覆盖。"""

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        env_prefix="TASKFLOW_",      # 避免和系统里其它项目的同名变量冲突
        case_sensitive=False,        # TASKFLOW_DEBUG 和 taskflow_debug 都认
        extra="ignore",              # .env 里有陌生变量时不要报错
    )

    # ---- 应用 ----
    app_name: str = "TaskFlow API"
    app_env: str = "development"     # development | testing | production
    debug: bool = False
    host: str = "127.0.0.1"
    port: int = 8000

    # ---- 外部「用户服务」----
    user_service_url: str = "http://127.0.0.1:9999"
    user_service_timeout: float = 2.0
    user_service_enabled: bool = False   # 关闭时跳过校验（离线也能跑）

    # ---- 限流 ----
    rate_limit_max_requests: int = 100
    rate_limit_window_seconds: int = 60

    # ---- 批量导入 ----
    max_import_rows: int = 1000

    @property
    def is_production(self) -> bool:
        return self.app_env == "production"


@lru_cache
def get_settings() -> Settings:
    """配置单例。lru_cache 保证全进程只解析一次 .env。"""
    return Settings()
```

**配置优先级**（从高到低）：

```
环境变量  >  .env 文件  >  字段默认值
```

也就是说，`TASKFLOW_DEBUG=true python -m uvicorn ...` 会覆盖 `.env` 里的 `TASKFLOW_DEBUG=false`。

**四个关键配置：**

| 配置 | 为什么需要 |
|------|-----------|
| `env_prefix="TASKFLOW_"` | 系统里可能有其它项目也用 `DEBUG` 变量。加前缀避免"我改了 A 项目的配置，B 项目跟着变" |
| `case_sensitive=False` | Windows 环境变量不区分大小写，Linux 区分。关掉能避免跨平台差异 |
| `extra="ignore"` | `.env` 里有拼写错的变量时**静默忽略**，而不是启动失败。生产环境可改成 `"forbid"` 严格模式 |
| `@lru_cache` | 每次 `get_settings()` 都重新读文件很浪费；缓存后全进程只解析一次 |

> **Java 类比**：`@ConfigurationProperties(prefix = "taskflow")` + `@Bean` 单例。
> 差别：Spring Boot 有 `application-{profile}.yml` 多套配置；Python 生态更倾向**环境变量优先**（12-factor），`.env` 只用于本地开发。

**类型自动转换**是 pydantic-settings 的核心价值：

```python
# .env
TASKFLOW_PORT=9000
TASKFLOW_DEBUG=true
TASKFLOW_RATE_LIMIT_WINDOW_SECONDS=120

# Python 里拿到的是
settings.port                        # 9000 (int，不是 "9000")
settings.debug                       # True (bool，不是 "true")
settings.rate_limit_window_seconds   # 120 (int)
```

手写 `os.getenv()` 你得自己 `int()` / 处理 `"true"` / `"1"` / `"yes"` 各种写法，还有转换失败的异常处理。

### 5.9.2 12-factor 与密钥管理

**铁律：`.env` 绝不进版本库。**

```gitignore
.env
.env.*
!.env.example
```

提交一个 `.env.example`（只含键名和假值）作为模板：

```bash
# .env.example
TASKFLOW_APP_ENV=development
TASKFLOW_DEBUG=true
TASKFLOW_USER_SERVICE_URL=http://127.0.0.1:9999
TASKFLOW_USER_SERVICE_ENABLED=false
```

**生产环境的密钥**（数据库密码、API Key）**不要放在 `.env` 文件里**——用：

- Kubernetes Secret / ConfigMap
- 云厂商的密钥管理服务（阿里云 KMS、AWS Secrets Manager）
- Vault

原因：`.env` 文件会被打进镜像层、写进日志、被 `docker inspect` 看到。

---

### 5.9.3 ✅ 动手验证 5-12：环境变量真的覆盖了配置

先看默认值：

```bash
$ PYTHONPATH=src python -c "
from taskflow.core.settings import Settings
s = Settings(_env_file=None)
print('app_env      =', repr(s.app_env), type(s.app_env).__name__)
print('port         =', repr(s.port), type(s.port).__name__)
print('debug        =', repr(s.debug), type(s.debug).__name__)
print('rate_limit   =', s.rate_limit_max_requests, '/', s.rate_limit_window_seconds, 's')
print('is_production=', s.is_production)
"
app_env      = 'development' str
port         = 8000 int
debug        = False bool
rate_limit   = 100 / 60 s
is_production= False
```

> `Settings(_env_file=None)` 是为了**只看环境变量、忽略 `.env` 文件**，方便做实验。
> 正常启动时不要传这个参数。

再覆盖它：

```bash
$ PYTHONPATH=src TASKFLOW_APP_ENV=production TASKFLOW_PORT=9000 TASKFLOW_DEBUG=true \
  TASKFLOW_RATE_LIMIT_WINDOW_SECONDS=120 python -c "..."      # 同上那几行
app_env      = 'production' str
port         = 9000 int
debug        = True bool
rate_limit   = 100 / 120 s
is_production= True
```

注意**类型**：`port` 是 `int` 不是字符串 `"9000"`，`debug` 是 `bool` 不是字符串 `"true"`。
这就是 pydantic-settings 帮你做掉的转换——手写 `os.getenv()` 的话，你得自己处理
`int()`、`"true"/"1"/"yes"` 的多种写法，以及转换失败时的异常。

`is_production` 也跟着变了，它决定了几件事：

| 配置 | 影响 |
|------|------|
| `app_env=production` | 日志切 JSON 输出（`setup_logging(json_logs=True)`） |
| `debug=true` | CORS 放开为 `["*"]`；**生产环境必须关掉并写具体域名** |
| `rate_limit_*` | 限流阈值，改了不用重启代码 |

**这类"运维策略"必须做成配置，而不是硬编码。** 一条判断标准：
**这个值会不会因为"换个环境/换个客户/换个机器"而变化？** 会——就放进 `Settings`。

---

## 5.10 把接口做全，并完成最终装配

> 前面每一节都只盯着“一层”。这一节把散在各处的接口补全，
> 并回到 `create_app()` —— 现在它要装配的东西已经全部就位了。

### 5.10.1 分页 + 多条件筛选：把 5.2 的参数接到 5.5 的仓储

5.2.4 里那些 `Query` 参数当时只能返回假数据，因为 Service 和仓储还没建好。
现在把最后一环接上——**改动只发生在路由函数体的两行**：

```python
@router.get("", response_model=ApiResponse[Page[TaskRead]], summary="任务列表（分页 + 多条件筛选）")
async def list_tasks(
    service: TaskServiceDep,                                    # ← 5.6 接进来的
    status: TaskStatus | None = Query(default=None, description="按状态筛选"),
    priority: TaskPriority | None = Query(default=None, description="按优先级筛选"),
    assignee: str | None = Query(default=None, max_length=50, description="按负责人筛选"),
    tag: str | None = Query(default=None, description="按标签筛选"),
    keyword: str | None = Query(default=None, description="标题/描述模糊匹配"),
    only_overdue: bool = Query(default=False, description="只看逾期"),
    page: int = Query(default=1, ge=1, description="页码，从 1 开始"),
    page_size: int = Query(default=20, ge=1, le=100, description="每页条数"),
    sort_by: Literal["created_at", "updated_at", "priority", "due_date"] = Query(
        default="created_at", description="排序字段"
    ),
    desc: bool = Query(default=True, description="是否倒序"),
) -> ApiResponse[Page[TaskRead]]:
    """所有查询参数都通过 Query() 声明校验规则，超范围直接 422。"""
    query = TaskQuery(                                          # ← 5.5 定义的对象
        status=status, priority=priority, assignee=assignee, tag=tag, keyword=keyword,
        only_overdue=only_overdue, page=page, page_size=page_size, sort_by=sort_by, desc=desc,
    )
    result = await service.list_tasks(query)
    return ApiResponse.ok(result)
```

数据流现在是这样一条直线，每一段都是前面某节建立的：

```
?status=todo&page=2&sort_by=priority   （HTTP 世界）
   ↓  Query() 校验 + 类型转换            5.2.4
TaskQuery(status=TaskStatus.TODO, ...)  （内部查询对象，dataclass）  5.5.4
   ↓  Service.list_tasks()              5.4
repo.search(query)                      （仓储层：过滤→排序→分页）  5.5.3
   ↓
Page[TaskRead]                          （出参模型：泛型分页包装）    5.3.8
   ↓  response_model 序列化
{"code":0,"data":{"items":[...],"total":6,"total_pages":3}}
```

真实输出：

```bash
$ curl -s "http://127.0.0.1:8123/api/v1/tasks?page=1&page_size=2&sort_by=priority"

{"code":0,"message":"ok",
 "data":{"items":[
     {"title":"修复登录页 500 错误","priority":"urgent","id":"demo-001","status":"todo",...},
     {"title":"修复登录页 500","priority":"urgent","id":"76a5b968907c","status":"todo",...}],
   "total":6,"page":1,"page_size":2,"total_pages":3}}
```

`total=6`（符合条件的总数），`total_pages=3` —— 前端据此渲染分页器。
注意 `items` 里两条的 `priority` 都是 `urgent`：**`sort_by=priority` + `desc=true` 时
URGENT 排最前**，这正是 5.5.3 那张优先级权重表的效果。

再加几个筛选条件：

```bash
$ curl -s "http://127.0.0.1:8123/api/v1/tasks?only_overdue=true"
$ curl -s "http://127.0.0.1:8123/api/v1/tasks?keyword=登录&assignee=alice"
$ curl -s "http://127.0.0.1:8123/api/v1/tasks?tag=backend&status=todo"
```

**为什么"过滤 / 排序 / 分页"这三步要放在仓储层，而不是 Service 层？**
因为它们最终要下推成数据库的 `WHERE / ORDER BY / LIMIT OFFSET`。
写在 Service 里等于"把 SQL 拆成 Python 循环"，换成真数据库时又得搬回去。
内存实现只是把这三步照抄了一遍，让本地能跑通——**接口形状才是要保留下来的东西**。

### 5.10.2 统计接口：派生数据的典型用法

```python
@router.get("/stats", response_model=ApiResponse[TaskStats], summary="任务统计")
async def get_stats(service: TaskServiceDep) -> ApiResponse[TaskStats]:
    return ApiResponse.ok(await service.get_stats())
```

**注意它注册在 `/{task_id}` 之前**——这就是 5.2.3 强调的路由顺序。真实输出：

```bash
$ curl -s http://127.0.0.1:8123/api/v1/tasks/stats

{"code":0,"message":"ok",
 "data":{"total":6,"by_status":{"todo":4,"in_progress":1,"done":1},
         "by_priority":{"urgent":2,"high":1,"medium":2,"low":1},
         "overdue":1,"completion_rate":0.1667}}
```

如果 `/{task_id}` 注册在 `/stats` 前面，这个请求会被当成 `task_id="stats"`，
返回"任务 stats 不存在"。可以自己跑一下 `scripts/demo_route_order.py` 看这个对比：

```bash
$ python scripts/demo_route_order.py
dynamic_first    GET /tasks/stats -> 200 {"code":0,"data":"这是 /stats 的详情"}
fixed_first      GET /tasks/stats -> 200 {"code":0,"data":"这是 /stats 的统计结果"}
```

两个应用内容完全一样，只有注册顺序不同，结果就换了个接口——
**FastAPI 不帮你排序，顺序错了就是静默地命中错误的处理函数。**

> `TaskStats.from_records()` 里的 `overdue` 和 `completion_rate` 都是**算出来的**，
> 和 5.3.7 的 `is_overdue` 同一个思路：统计类字段不落库，出参时现算，避免数据不一致。

---

### 5.10.3 文件上传：CSV 批量导入

```python
@router.post("/import", response_model=ApiResponse[TaskImportResult], summary="CSV 批量导入")
async def import_tasks(
    service: TaskServiceDep,
    settings: SettingsDep,
    file: UploadFile = File(..., description="CSV 文件，列：title,description,priority,assignee,tags,due_date"),
) -> ApiResponse[TaskImportResult]:
    filename = (file.filename or "").lower()
    if not filename.endswith((".csv", ".txt")):
        raise ValidationException("只支持 .csv / .txt 文件", {"filename": file.filename})

    # utf-8-sig：Excel 导出的 CSV 常带 BOM，直接用 utf-8 解码会在首列出现 \ufeff
    content = (await file.read()).decode("utf-8-sig")

    result = await service.import_from_csv(content, max_rows=settings.max_import_rows)
    return ApiResponse.ok(result, message=f"导入完成，成功 {result.created} 条")
```

三个实战要点：

**① 需要 `python-multipart`**
没装会报 `Form data requires python-multipart to be installed`。这是 FastAPI 新手最常遇到的报错之一。

**② `utf-8-sig` 而不是 `utf-8`**
Excel 导出的 CSV 带 BOM（字节序标记 `\xef\xbb\xbf`）。用 `utf-8` 解码，第一列名会变成 `\ufefftitle`，然后"标题字段找不到"。`utf-8-sig` 会自动吃掉 BOM。

**③ `max_rows` 从配置读，不硬编码**
`settings.max_import_rows` —— 上传大小限制是**运维策略**，应该能不重启改不了就改配置。

真实调用（tasks.csv 里有 2 条合法、1 条空标题、1 条非法优先级）：

```bash
$ curl -X POST http://127.0.0.1:8123/api/v1/tasks/import -F "file=@tasks.csv"

{"code":0,"message":"导入完成，成功 2 条",
 "data":{"created":2,"skipped":2,
         "errors":["第4行: 标题为空","第5行: 非法优先级 'super'"],
         "task_ids":["8ec5dfd2e39e","4687219515ab"]}}
```

注意设计：**部分失败不整体回滚**，而是逐行记录错误。批量导入场景下这比"一行错全部失败"友好得多。

Service 里的实现要点：

```python
for line_no, row in enumerate(reader, start=2):     # 第 1 行是表头
    if line_no - 1 > max_rows:
        result.errors.append(f"第{line_no}行: 超出单次导入上限 {max_rows}")
        break

    title = (row.get("title") or "").strip()
    if not title:
        result.skipped += 1
        result.errors.append(f"第{line_no}行: 标题为空")
        continue        # 跳过这行，继续处理下一行
```

> ⚠️ **生产注意**：`await file.read()` 会把整个文件读进内存。真实项目应该用 `file.file` 流式读取，或者先传对象存储（S3/OSS）拿到 key 再异步处理。直接读大文件会 OOM。

### 5.10.4 流式响应：SSE 导出

```python
@router.get("/export/stream", summary="流式导出（SSE）")
async def export_tasks_stream(service: TaskServiceDep) -> StreamingResponse:
    """以 Server-Sent Events 逐条推送任务。

    为什么不用一次性返回 JSON？数据量大时，流式可以：
    - 边查边推，首字节时间（TTFB）极短；
    - 服务端内存占用恒定。
    """
    async def event_stream() -> AsyncIterator[bytes]:
        count = 0
        yield b'event: start\ndata: {"status":"start"}\n\n'
        async for record in service.iter_all():
            payload = TaskRead.from_record(record).model_dump(mode="json")
            line = f"event: task\ndata: {json.dumps(payload, ensure_ascii=False)}\n\n"
            yield line.encode("utf-8")
            count += 1
            await asyncio.sleep(0.05)   # 故意慢一点，方便肉眼看到"流"的效果
        yield f'event: done\ndata: {{"count":{count}}}\n\n'.encode("utf-8")

    return StreamingResponse(
        event_stream(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",   # 告诉 Nginx 不要缓冲
        },
    )
```

**SSE 格式**：每条消息是 `event: <类型>\ndata: <内容>\n\n`（**两个换行结尾**）。前端用 `EventSource` 接收：

```javascript
const es = new EventSource("/api/v1/tasks/export/stream");
es.addEventListener("task", (e) => console.log(JSON.parse(e.data)));
es.addEventListener("done", (e) => es.close());
```

真实输出（`curl -N` 禁用缓冲）：

```
event: start
data: {"status":"start"}

event: task
data: {"title": "修复登录页 500 错误", "description": null, "priority": "urgent", "id": "demo-001", ...}

event: task
data: {"title": "补充单元测试覆盖率到 80%", "priority": "high", "id": "demo-002", ...}
```

**三个坑：**

1. **`X-Accel-Buffering: no`** —— Nginx 默认缓冲响应，不设这个 header，SSE 会被攒到最后一次性发出，"流"就变"批"了。
2. **中间件不能缓冲响应体** —— 见 5.8.2 节，`BaseHTTPMiddleware` 会破坏流式。
3. **客户端也要禁用缓冲** —— curl 加 `-N`，浏览器 `EventSource` 自动处理。

> **对比 WebSocket**：SSE 是**单向**（服务端→客户端），基于 HTTP，自动重连；WebSocket 是双向，协议更重。
> 只需推送（通知、进度、AI 流式输出）用 SSE 更简单。

### 5.10.5 BackgroundTasks：轻量后台任务

```python
@router.post("", response_model=ApiResponse[TaskRead], status_code=201)
async def create_task(
    payload: TaskCreate,
    service: TaskServiceDep,
    audit: AuditDep,
    background_tasks: BackgroundTasks,
) -> ApiResponse[TaskRead]:
    task = await service.create_task(payload)
    # 后台任务：响应先返回，之后再执行
    background_tasks.add_task(_write_audit_log, "create_task", task.id, audit.path)
    return ApiResponse.ok(task, message="创建成功")
```

`BackgroundTasks` 是 FastAPI 提供的参数（框架自动注入），`add_task` 注册的函数会在**响应发送之后**执行。

**适用边界**（代码注释里强调了）：

```python
def _write_audit_log(action: str, task_id: str, path: str) -> None:
    """BackgroundTasks 只适合"轻量、允许失败"的操作：
    它没有重试、没有持久化，进程一挂任务就没了。
    关键业务请用 Celery / ARQ 这类真正的任务队列。
    """
```

| 场景 | 用 `BackgroundTasks`？ |
|------|----------------------|
| 写审计日志、发站内通知 | ✅ 可以 |
| 发邮件、生成报表、调第三方 | ❌ 用 Celery / ARQ / Dramatiq |

> **Java 类比**：Spring 的 `@Async`，同样是"在 Spring 里够用，上生产要考虑线程池隔离和持久化"。

---

### 5.10.6 健康检查：两个探针为什么要分开

```python
@router.get("/health", response_model=ApiResponse[dict], summary="存活探针")
async def health(settings: SettingsDep) -> ApiResponse[dict]:
    """只返回进程本身的状态。

    千万别在这里查数据库 —— 数据库抖一下就返回 500，
    K8s 会以为容器挂了并反复重启，把小故障放大成雪崩。
    """
    return ApiResponse.ok({"status": "ok", "env": settings.app_env})


@router.get("/health/ready", response_model=ApiResponse[dict], summary="就绪探针")
async def readiness(repository: RepositoryDep) -> ApiResponse[dict]:
    """检查依赖是否可用。这里用仓储读一次数据来验证。"""
    tasks = await repository.list_all()
    return ApiResponse.ok({"status": "ready", "tasks": len(tasks)})
```

| 探针 | K8s 用途 | 失败后果 | 应该检查什么 |
|------|---------|---------|------------|
| `/health`（liveness） | 容器是否活着 | **重启容器** | 只查进程本身 |
| `/health/ready`（readiness） | 能否接收流量 | **摘除出 Service** | 检查依赖（DB、缓存） |

**这是 Kubernetes 部署的经典踩坑点**：把依赖检查写进 liveness，数据库一抖动 → 所有 Pod 同时重启 → 重启后数据库压力更大 → 雪崩。

---

### 5.10.7 完整的装配顺序

```python
app = FastAPI(
    title=settings.app_name,
    description="本章贯穿案例：团队协作任务 API",
    version=__version__,
    lifespan=lifespan,
    docs_url="/docs",
    redoc_url="/redoc",
    # openapi_url=None  # 生产环境可以关掉文档
)

# ===== 中间件 =====（后添加的更外层）
app.add_middleware(RateLimitMiddleware, max_requests=..., window_seconds=...)
app.add_middleware(RequestContextMiddleware)
app.add_middleware(CORSMiddleware,
                   allow_origins=["*"] if settings.debug else [],  # 生产必须写具体域名
                   allow_credentials=True, allow_methods=["*"], allow_headers=["*"])

# ===== 异常处理器 =====
app.add_exception_handler(AppException, app_exception_handler)
app.add_exception_handler(RequestValidationError, validation_exception_handler)
app.add_exception_handler(StarletteHTTPException, http_exception_handler)
app.add_exception_handler(Exception, unhandled_exception_handler)

# ===== 路由 =====
app.include_router(health.router, tags=["健康检查"])
app.include_router(tasks.router, prefix="/api/v1/tasks", tags=["任务"])

@app.get("/", tags=["根"])
async def root() -> dict[str, str]:
    return {"name": settings.app_name, "docs": "/docs", "health": "/health"}
```

**CORS 的生产配置**：

```python
allow_origins=["*"] if settings.debug else []   # ← 开发环境放开，生产环境收紧
```

`allow_origins=["*"]` + `allow_credentials=True` 是**危险组合**（浏览器会拒绝，且语义上等于对所有站点开放凭证）。生产环境必须写具体域名：

```python
allow_origins=["https://app.example.com", "https://admin.example.com"]
```

---

## 5.11 全链路验证：起服务，逐个接口过一遍

### 5.11.1 启动

```bash
cd taskflow

# 方式一：直接跑（PYTHONPATH 指向 src，因为用了 src 布局）
PYTHONPATH=src python -m uvicorn taskflow.main:app --reload --port 8123

# 方式二：如果先装了包（uv sync / pip install -e .），不需要 PYTHONPATH
uvicorn taskflow.main:app --reload --port 8123
```

参数说明：

| 参数 | 作用 |
|------|------|
| `taskflow.main:app` | 模块路径:变量名（`main.py` 里的 `app = create_app()`） |
| `--reload` | 代码改动自动重启（**仅开发用**，生产千万别开） |
| `--port 8123` | 端口，默认 8000 |
| `--host 0.0.0.0` | 监听所有网卡（容器部署必须；默认只监听 127.0.0.1） |
| `--workers 4` | 多进程（**生产用**，数量通常 = CPU 核数） |

启动后你可以立刻打开三个页面：

- <http://127.0.0.1:8123/docs> — Swagger UI，可直接点按钮发请求
- <http://127.0.0.1:8123/redoc> — ReDoc，更适合阅读
- <http://127.0.0.1:8123/openapi.json> — OpenAPI 规范原文（前端可据此生成 TS 类型）

**这些文档是免费的**——因为你写了类型注解和 `response_model`，FastAPI 自动生成。Java 里要达到同样效果需要 `springdoc-openapi` + 一堆 `@Operation` 注解。

### 5.11.2 逐个接口验证（真实输出）

以下是实际运行本项目后的结果，可以直接对照学习。

**① 根路径与健康检查**

```bash
$ curl -s http://127.0.0.1:8123/
{"name":"TaskFlow API","docs":"/docs","health":"/health"}

$ curl -i http://127.0.0.1:8123/health
HTTP/1.1 200 OK
content-type: application/json
x-request-id: 5451cb13e99e          # ← 中间件注入的 request_id

{"code":0,"message":"ok","data":{"status":"ok","env":"development"}}
```

**② 创建任务（201）**

```bash
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks \
    -H "Content-Type: application/json" \
    -d '{"title":"修复登录页 500","priority":"urgent","assignee":"alice","tags":["backend","bug"]}'

{"code":0,"message":"创建成功",
 "data":{"title":"修复登录页 500","description":null,"priority":"urgent","assignee":"alice",
         "tags":["backend","bug"],"due_date":null,"id":"bcab92d2677e","status":"todo",
         "created_at":"2026-09-02T17:24:27.553802","updated_at":"2026-09-02T17:24:27.553802",
         "completed_at":null,"is_overdue":false}}
```

注意：`id`、`status`、`created_at` **都是服务端生成的**——因为入参模型 `TaskCreate` 里没有这些字段，客户端传了也会被忽略。

**③ 分页查询 + 排序**

```bash
$ curl -s "http://127.0.0.1:8123/api/v1/tasks?page=1&page_size=2&sort_by=priority"

{"code":0,"message":"ok",
 "data":{"items":[ {...urgent...}, {...urgent...} ],
         "total":6,"page":1,"page_size":2,"total_pages":3}}
```

`total=6`（符合条件的总数），`total_pages=3` —— 前端据此渲染分页器。

**④ 统计（注意路由顺序）**

```bash
$ curl -s http://127.0.0.1:8123/api/v1/tasks/stats

{"code":0,"message":"ok",
 "data":{"total":6,"by_status":{"todo":4,"in_progress":1,"done":1},
         "by_priority":{"urgent":2,"high":1,"medium":2,"low":1},
         "overdue":1,"completion_rate":0.1667}}
```

如果 `/{task_id}` 注册在 `/stats` 之前，这个请求会返回"任务 stats 不存在"。

**⑤ 参数校验失败（422）**

```bash
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks \
    -H "Content-Type: application/json" -d '{"priority":"high"}'

{"code":422,"message":"参数校验失败",
 "details":[{"field":"title","message":"Field required","type":"missing"}]}
```

注意 `message` 是"参数校验失败" —— 这是**框架层面**的校验（字段缺失）。

**⑥ 业务校验失败（也是 422，但原因不同）**

> ⚠️ **这条需要先满足两个前提**，否则你会看到 201（原因见 5.4.6 的"失败放行"）：
> ① 启动假用户服务：`python scripts/fake_user_service.py`；
> ② 启动 taskflow 时打开校验：`TASKFLOW_USER_SERVICE_ENABLED=true`。

```bash
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks \
    -H "Content-Type: application/json" -d '{"title":"x","assignee":"nobody"}'

{"code":422,"message":"负责人不存在: nobody","details":{"assignee":"nobody"}}
```

同样是 422，但 `message` 说的是**业务原因**。区分方式：`message == "参数校验失败"` 是框架校验（看 `details[].field`），否则是业务校验（看 `message`）。

**⑦ 资源不存在（404）**

```bash
$ curl -s http://127.0.0.1:8123/api/v1/tasks/nope

{"code":404,"message":"任务不存在: nope","details":{"resource":"任务","id":"nope"}}
```

**⑧ 状态机拒绝（409）**

```bash
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks/demo-004/transition \
    -H "Content-Type: application/json" -d '{"target":"in_progress"}'

{"code":409,"message":"不允许的状态流转: done → in_progress",
 "details":{"current":"done","target":"in_progress","allowed":[]}}
```

`allowed: []` 明确告诉客户端：已完成是终态，没有任何可流转的目标。

**⑨ CSV 批量导入（部分成功）**

tasks.csv（4 行数据，2 合法 2 非法）：

```csv
title,description,priority,assignee,tags,due_date
接入支付回调,,high,alice,backend;payment,2026-10-01
修复导出乱码,Excel 打开乱码,medium,bob,bug,2026-09-10
,空标题,low,carol,,
第六行,优先级非法,super,dave,,2026-13-45
```

```bash
$ curl -s -X POST http://127.0.0.1:8123/api/v1/tasks/import -F "file=@tasks.csv"

{"code":0,"message":"导入完成，成功 2 条",
 "data":{"created":2,"skipped":2,
         "errors":["第4行: 标题为空","第5行: 非法优先级 'super'"],
         "task_ids":["8ec5dfd2e39e","4687219515ab"]}}
```

行号从 2 开始计（表头是第 1 行），和 Excel 里看到的行号一致——**这个细节决定用户能不能快速定位问题**。

**⑩ 流式导出（SSE）**

```bash
$ curl -s -N http://127.0.0.1:8123/api/v1/tasks/export/stream

event: start
data: {"status":"start"}

event: task
data: {"title": "修复登录页 500 错误", "id": "demo-001", "priority": "urgent", ...}

event: task
data: {"title": "补充单元测试覆盖率到 80%", "id": "demo-002", "priority": "high", ...}
```

`curl -N` 是禁用缓冲的意思。不加的话 curl 会攒着，你看不到"一条条蹦出来"的效果。

### 5.11.3 用 `/docs` 调试

打开 Swagger 页面，你会看到：

- 每个接口的**请求体示例**（来自 `Field(examples=...)`）
- **每个字段的校验规则**（来自 `Field(min_length=..., ge=...)`）
- **枚举字段的下拉框**（来自 `Literal` 和 `str, Enum`）
- **完整的响应结构**（来自 `response_model`）

这些全部是从类型注解推导出来的，没有一行额外文档代码。

---

## 5.12 测试：让代码敢改

### 5.12.1 测试策略

本项目 85 个测试分两层，实际分布如下：

```
tests/
├── unit/
│   ├── test_models.py        23 个  → 纯 Pydantic 校验（含参数化）
│   ├── test_task_service.py  22 个  → 直接调 Service，不启 HTTP（毫秒级）
│   └── test_http_client.py   12 个  → httpx MockTransport，不发真实网络请求
└── integration/
    └── test_api.py           28 个  → 走完整 HTTP 链路（含中间件、DI、异常处理）
──────────────────────────────────────
单元 57 + 集成 28 = 85
```

跑一遍看分层耗时：

```bash
$ pytest tests/unit -q
57 passed in 0.32s          # 毫秒级：没有 HTTP、没有 IO

$ pytest tests/integration -q
28 passed in 2.01s          # 慢约 6 倍：每个用例都要走完整 ASGI 栈
```

> **注意这个数量级差距**（在更慢的机器上会拉大到几十倍——这份记录第一次跑出来时是 0.37s vs 17.40s）。它决定了测试策略：能下沉到单元测试的规则，绝不放进集成测试。
> `test_api.py` 之所以还要 28 个，是因为状态码映射、中间件、`dependency_overrides`
> 这些"装配层"的东西，只有走 HTTP 才测得出来。

**为什么这样分？** 经典测试金字塔：

| 层级 | 速度 | 覆盖范围 | 数量占比 |
|------|------|---------|---------|
| 单元测试（Service/Model） | 毫秒 | 单个类 | 最多 |
| 集成测试（HTTP 链路） | 几十毫秒 | 完整请求 | 中等 |
| 端到端（真实部署） | 秒级 | 全系统 | 最少 |

**核心原则：业务规则尽量在单元测试覆盖。** Service 层的状态机有 20 多种流转组合，用 HTTP 测试要发 20 个请求；直接调 Service 方法，几毫秒一个。

### 5.12.2 conftest.py：夹具设计

```python
# 固定"当前时间"，让涉及日期的断言可复现（例如逾期判断）
FIXED_NOW = datetime(2026, 1, 15, 10, 0, 0)


class FakeUserService:
    """用户服务的测试替身：不联网，只认一份固定名单。

    对应 Java：@MockBean UserService。
    """
    def __init__(self, known: set[str] | None = None, *, enabled: bool = True) -> None:
        self.known = known or {"alice", "bob", "carol"}
        self.enabled = enabled
        self.calls: list[str] = []

    async def exists(self, username: str) -> bool:
        self.calls.append(username)          # 记录调用，可断言"是否真的校验了"
        if not self.enabled:
            return True
        return username in self.known


SEED_ROWS = [
    ("task-001", "修复登录 500", TaskPriority.URGENT, TaskStatus.TODO,
     "alice", ["backend"], FIXED_NOW.date() - timedelta(days=5), 5),   # 逾期
    ("task-002", "补充单元测试", TaskPriority.HIGH, TaskStatus.IN_PROGRESS,
     "bob", ["test"], FIXED_NOW.date() + timedelta(days=10), 4),
    ("task-003", "升级依赖", TaskPriority.MEDIUM, TaskStatus.DONE,
     "alice", ["ops"], FIXED_NOW.date() + timedelta(days=10), 3),
    ("task-004", "下线旧接口", TaskPriority.LOW, TaskStatus.CANCELLED,
     None, [], None, 2),
    ("task-005", "写技术周报", TaskPriority.MEDIUM, TaskStatus.TODO,
     "carol", ["docs"], None, 1),
]


def seed_tasks(repository: InMemoryTaskRepository) -> InMemoryTaskRepository:
    """往仓储里塞 5 条固定数据。

    仓储的 add 是 async 方法，这里在同步上下文里用 asyncio.run 跑一次。
    """
    async def _fill() -> None:
        for task_id, title, priority, status, assignee, tags, due_date, hours_ago in SEED_ROWS:
            created = FIXED_NOW - timedelta(hours=hours_ago)
            await repository.add(TaskRecord(...))

    asyncio.run(_fill())
    return repository
```

**为什么用普通函数 `seed_tasks()` 而不是 fixture 套 fixture？**

这是本项目踩过的一个坑，注释里写了：

```python
"""注意：填充数据用的是普通函数 seed_tasks()，不是 fixture 套 fixture。
fixture 之间互相依赖层级一多，很容易出现"拿到的是 fixture 定义对象而不是值"的坑。
"""
```

具体来说，如果写成：

```python
@pytest.fixture
def seeded_client(seeded_repository, user_service):     # ← seeded_repository 也是 fixture
    return build_test_client(seeded_repository, user_service)
```

在某些 pytest 版本下，`seeded_repository` 参数拿到的**不是仓储实例，而是 fixture 定义对象**。普通函数则完全没有这个问题——拿到什么就是什么。

**教训**：fixture 继承链超过两层就考虑用普通函数。

**夹具一览：**

| 夹具 | 内容 | 用途 |
|------|------|------|
| `repository` | 空仓储 | 每个用例全新，零耦合 |
| `seeded_repository` | 5 条固定数据 | Service 单测 |
| `client` | 空数据 TestClient | 创建/删除类测试 |
| `seeded_client` | 5 条数据 TestClient | 查询/统计类测试 |
| `fixed_now` | 固定的"现在" | 时间相关断言 |

### 5.12.3 单元测试：不启 HTTP

```python
def build_service(repository, user_service=None) -> TaskService:
    """构造一个"确定性"的 TaskService：时间固定、ID 可预测。"""
    counter = itertools.count(1)
    return TaskService(
        repository,
        user_service,
        now=lambda: FIXED_NOW,
        id_factory=lambda: f"task-{next(counter):03d}",
    )


async def test_create_task_sets_defaults():
    service = build_service(InMemoryTaskRepository())
    task = await service.create_task(TaskCreate(title="修复登录 500"))

    assert task.id == "task-001"              # ID 可预测
    assert task.status == TaskStatus.TODO
    assert task.priority == TaskPriority.MEDIUM
    assert task.created_at == FIXED_NOW       # 时间固定
    assert task.is_overdue is False


async def test_create_task_validates_assignee():
    service = build_service(InMemoryTaskRepository(), FakeUserService({"alice"}))

    ok = await service.create_task(TaskCreate(title="x", assignee="alice"))
    assert ok.assignee == "alice"

    with pytest.raises(ValidationException) as exc:      # 断言异常
        await service.create_task(TaskCreate(title="x", assignee="nobody"))
    assert "负责人不存在" in str(exc.value)
```

**注意 `async def test_xxx()`** —— 因为 `pyproject.toml` 里配了 `asyncio_mode = "auto"`，pytest 自动处理异步测试，不用加 `@pytest.mark.asyncio`。

**`pytest.raises` 的用法**：

```python
with pytest.raises(ValidationException) as exc:
    await service.create_task(...)

assert exc.value.code == 422                 # 可以检查异常对象的属性
```

### 5.12.4 集成测试：完整 HTTP 链路

```python
def test_create_task_returns_201(client: TestClient):
    response = client.post(
        "/api/v1/tasks",
        json={"title": "修复登录 500", "priority": "urgent", "assignee": "alice",
              "tags": ["backend", "bug"]},
    )
    assert response.status_code == 201, response.text    # ← 失败时打印响应体，好排查
    body = response.json()
    assert body["code"] == 0
    assert body["data"]["status"] == "todo"


def test_create_task_rejects_missing_title(client: TestClient):
    """参数校验失败：统一的 422 结构。"""
    response = client.post("/api/v1/tasks", json={"priority": "high"})
    assert response.status_code == 422
    body = response.json()
    assert body["message"] == "参数校验失败"
    assert body["details"][0]["field"] == "title"


def test_request_id_header_is_injected(client: TestClient):
    """中间件给每个响应都加上 X-Request-ID。"""
    response = client.get("/health")
    request_id = response.headers.get("x-request-id")
    assert request_id is not None
    assert len(request_id) == 12
```

**`TestClient` 是什么？**

它在进程内**直接调用 ASGI 应用**，不监听端口、不启 uvicorn。但中间件、依赖注入、异常处理器、路由**全部真实执行**。

> **Java 类比**：`@SpringBootTest(webEnvironment = MOCK)` + `MockMvc`。

**为什么断言里加 `response.text`？**

```python
assert response.status_code == 201, response.text
```

断言失败时，pytest 会把 `response.text`（实际响应体）打印出来。否则你只能看到"期望 201 实际 422"，还得手动复现才能知道为什么。**这是个小习惯，能省很多时间。**

### 5.12.5 运行结果

```bash
$ pytest -q --cov=taskflow --cov-report=term-missing

Name                                     Stmts   Miss  Cover   Missing
----------------------------------------------------------------------
src\taskflow\api\deps.py                    35      4    89%   33, 38, 43, 60
src\taskflow\api\middleware.py              45      2    96%   95-96
src\taskflow\api\routes\health.py           11      0   100%
src\taskflow\api\routes\tasks.py            62      0   100%
src\taskflow\core\exceptions.py             37      2    95%   137-138
src\taskflow\core\logging.py                 7      1    86%   21
src\taskflow\core\settings.py               21      0   100%
src\taskflow\main.py                        52      0   100%
src\taskflow\models\base.py                 20      0   100%
src\taskflow\models\task.py                 86      0   100%
src\taskflow\repositories\task_repo.py      70      4    94%   76, 83, 146, 149
src\taskflow\services\task_service.py      123      1    99%   132
src\taskflow\services\user_service.py       21      4    81%   33, 43-45
src\taskflow\utils\http_client.py           53      1    98%   79
----------------------------------------------------------------------
TOTAL                                      644     19    97%

======================= 85 passed, 2 warnings in 4.00s ========================
```

**怎么看覆盖率报告：**

- **`Missing` 列**告诉你哪些行没测到。比如 `middleware.py` 的 95-96 行是限流触发的分支——说明"限流"这个场景没被测。
- **不要追求 100%**。有意义的目标是：**业务层（models/services）接近 100%，基础设施层（logging/deps）80%+**。
  `logging.py` 的 86% 是因为生产 JSON 日志分支没测——这类代码测了也没多大价值。

- **覆盖率不等于测试质量**。一个只调函数不断言的测试也能刷满覆盖率。覆盖率的作用是**找出"完全没被碰过"的代码**，而不是证明测试有效。

**关于那 2 个 warning：一次真实的排查**

先看它是什么：

```bash
$ pytest -W error::DeprecationWarning        # 把警告升级成错误，暴露完整来源

============================== warnings summary ===============================
..\.venv\Lib\site-packages\fastapi\testclient.py:1
  StarletteDeprecationWarning: Using `httpx` with `starlette.testclient`
  is deprecated; install `httpx2` instead.
    from starlette.testclient import TestClient as TestClient  # noqa

..\.venv\Lib\site-packages\starlette\testclient.py:53
  DeprecationWarning: The anyio.abc.BlockingPortal alias is deprecated,
  use anyio.from_thread.BlockingPortal instead.
```

两条的来源链条都在**上游**，都不在你的项目目录里：

- 第一条：`你的测试` → `from fastapi.testclient import TestClient` → 转发到
  `starlette.testclient` → 该模块内部 `import httpx2` 失败、回退到 `httpx` 并发出弃用预告。
- 第二条：`starlette.testclient` 自己还在用 `anyio` 的旧别名 `anyio.abc.BlockingPortal`。

**所以它们不是你代码的问题**，而是上游正在做迁移（`httpx` → `httpx2`、`anyio` 别名收敛）
的过渡期产物。

接下来是重点——**我想把它忽略掉，但没有成功**。实测了三种方式：

| 方式 | 命令 / 配置 | 结果 |
|------|------------|------|
| pytest ini 配置 | `filterwarnings = ["ignore::DeprecationWarning:starlette.testclient"]` | 无效，仍 2 warnings |
| 命令行 `-W` | `pytest -W "ignore::DeprecationWarning"` | 无效，仍 2 warnings |
| 环境变量 | `PYTHONWARNINGS="ignore::DeprecationWarning" pytest` | 无效，仍 2 warnings |

**原因**：这条警告发生在 **import 阶段**（collection 时导入 `fastapi.testclient`），
而 pytest 在收集阶段对警告强制使用 `simplefilter("always")` 记录，用户配置的过滤器在这个阶段不生效。
过滤器只作用于**测试用例执行期间**产生的警告。

> 这正是排查类问题的真实形态：**不是每个警告都能被优雅地消掉。**
> 处理这类警告的正确姿势是：
>
> 1. **先确认它来自上游**（读 traceback 最后几帧，看文件路径是否在你的项目目录里）；
> 2. **不要为了消掉它而降版本或改写法**——那是用新问题掩盖旧问题；
> 3. **在 CI 里把它列入白名单**，或接受它存在，等上游完成迁移后自然消失。
>
> 反过来，**来自你自己代码的警告必须立刻修**。区分这两者的能力，比会写 `filterwarnings` 重要得多。

### 5.12.6 测试常见坑

| 坑 | 症状 | 解法 |
|----|------|------|
| 测试互相污染 | 单独跑通过，一起跑失败 | 每个用例用全新 fixture；`dependency_overrides.clear()` |
| 时间相关测试随时间失效 | 某天突然挂 | 注入 `now`，用固定时间 |
| 断言 uuid | 只能写正则 | 注入 `id_factory` |
| SSE 测试卡住 | 一直等响应结束 | 用 `client.stream()` 上下文，读几行就 `break` |
| 异步测试不执行 | 测试"通过"但没跑 | 配 `asyncio_mode = "auto"` 或加 `@pytest.mark.asyncio` |

---

## 5.13 生产级拓展：本章没做但上线必须做的事

> 本节是**提示清单**，不展开实现。每项给出"为什么需要"和"怎么选"。
> 顺序大致按重要性排列。

### 5.13.1 数据持久化（最高优先级）

本项目的 `InMemoryTaskRepository` 重启即丢数据。换成数据库：

```python
# 换实现，Service 一行不用改 —— 这就是 5.5 节分层的价值
class SqlAlchemyTaskRepository:
    def __init__(self, session_factory) -> None:
        self._session_factory = session_factory

    async def get(self, task_id: str) -> TaskRecord | None:
        async with self._session_factory() as session:
            row = await session.get(TaskRow, task_id)
            return TaskRecord.model_validate(row) if row else None
```

| 方案 | 适用场景 | 关键库 |
|------|---------|--------|
| **SQLAlchemy 2.0**（async） | 关系型数据，需要复杂查询 | `sqlalchemy[asyncio]` + `asyncpg` |
| **SQLModel** | 简单 CRUD，想让 Model 和 Schema 合一 | FastAPI 作者的作品 |
| **Tortoise ORM** | 喜欢 Django ORM 风格 | `tortoise-orm` |
| 直接用 `asyncpg` | 性能敏感，愿意写 SQL | `asyncpg` |

**必须配套做的事：**

1. **连接池配置** —— `pool_size`、`max_overflow`、`pool_recycle`（MySQL 8 小时断连问题）
2. **会话管理** —— 用 `yield` 依赖（5.6.3 节），每个请求一个会话
3. **迁移工具** —— Alembic，**不要手工改表结构**

```bash
alembic revision --autogenerate -m "add tasks table"
alembic upgrade head
```

4. **防止 N+1 查询** —— SQLAlchemy 用 `selectinload()` 预加载关联

### 5.13.2 认证与授权

本项目没有任何鉴权——所有接口裸奔。生产必须加：

```python
from fastapi.security import HTTPBearer, HTTPAuthorizationCredentials

security = HTTPBearer()

async def get_current_user(
    credentials: Annotated[HTTPAuthorizationCredentials, Depends(security)],
) -> User:
    """解析 JWT，拿不到就 401。"""
    try:
        payload = jwt.decode(credentials.credentials, SECRET_KEY, algorithms=["HS256"])
    except JWTError:
        raise HTTPException(status_code=401, detail="token 无效")
    return User(**payload)

CurrentUser = Annotated[User, Depends(get_current_user)]

@router.delete("/{task_id}")
async def delete_task(task_id: str, user: CurrentUser, ...): ...
```

| 需求 | 方案 |
|------|------|
| 密码存储 | `passlib` + bcrypt / argon2（**绝不能 MD5**） |
| Token | `python-jose` 或 `pyjwt`，JWT + 刷新令牌 |
| OAuth2 密码流 | `fastapi.security.OAuth2PasswordBearer` |
| 权限模型 | RBAC：`casbin`；简单场景自己写依赖 |
| API Key | 自定义 Header 依赖 |

**注意**：鉴权必须做成**依赖**，而不是在每个路由里手写 if——漏一个就是漏洞。

### 5.13.3 可观测性

三件套：日志、指标、链路追踪。

**链路追踪**（把 5.8.2 节的 `X-Request-ID` 升级成标准实现）：

```python
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor

FastAPIInstrumentor.instrument_app(app)     # 一行接入，自动产生 trace
```

配套：Jaeger / Zipkin 展示，或直接用阿里云 ARMS、Datadog。

**指标**（Prometheus）：

```python
from prometheus_fastapi_instrumentator import Instrumentator

Instrumentator().instrument(app).expose(app)    # 自动暴露 /metrics
```

**关键**：日志里要带上 `trace_id`，否则日志和链路对不上，排查时仍然要靠猜。

### 5.13.4 部署与运行

**多进程与进程管理：**

```bash
# 方式一：uvicorn 自己管多进程（简单）
uvicorn taskflow.main:app --workers 4 --host 0.0.0.0

# 方式二：Gunicorn 管进程 + uvicorn worker（生产推荐，支持优雅重启）
gunicorn taskflow.main:app \
    -w 4 -k uvicorn.workers.UvicornWorker \
    --bind 0.0.0.0:8000 \
    --timeout 60 --graceful-timeout 30
```

**Docker 镜像要点：**

```dockerfile
FROM python:3.12-slim

# 关键 1：先装依赖再拷代码，利用 Docker 层缓存
COPY pyproject.toml uv.lock ./
RUN pip install --no-cache-dir -r pyproject.toml

# 关键 2：不装 dev 依赖
# 关键 3：不要用 root 运行
RUN useradd -m appuser
USER appuser

COPY src/ ./src/
CMD ["gunicorn", "taskflow.main:app", "-k", "uvicorn.workers.UvicornWorker", "-w", "4"]
```

**必须的部署配置：**

| 项目 | 做法 |
|------|------|
| 优雅关闭 | `--graceful-timeout`，让 lifespan 的清理代码跑完 |
| 健康检查 | K8s 配 liveness/readiness（5.10.6 节） |
| 反向代理 | Nginx 要配 `proxy_buffering off`（SSE 才能流） |
| 静态资源 | 交给 CDN 或 Nginx，不要让 Python 处理 |

### 5.13.5 安全加固

| 风险 | 措施 |
|------|------|
| CORS 全开 | 生产写具体域名（5.10.7 节） |
| 文档泄露 | 生产 `openapi_url=None` 或加 Basic Auth |
| SQL 注入 | 用 ORM 参数化查询，**绝不字符串拼 SQL** |
| 请求体过大 | Nginx 配 `client_max_body_size`，应用层也要限制 |
| 依赖漏洞 | `pip-audit` / `safety check` 进 CI |
| 敏感信息泄露 | 兜底异常处理器（5.7.2 节）必须有 |
| 频率攻击 | 限流换 Redis 实现（5.8.3 节） |
| HTTPS | 强制 HSTS，代理层终止 TLS |

### 5.13.6 任务队列

`BackgroundTasks` 不够用时的选择：

| 方案 | 依赖 | 适用 |
|------|------|------|
| **Celery** | Redis / RabbitMQ | 功能最全，生态成熟，但配置复杂 |
| **ARQ** | Redis only | 纯 asyncio，轻量，和 FastAPI 气质相符 |
| **Dramatiq** | Redis / RabbitMQ | 简洁，性能好 |
| **Taskiq** | Redis / NATS | 原生 async，类型友好 |

```python
# ARQ 示例
async def send_email(ctx, user_id: str, subject: str): ...

await redis.enqueue_job("send_email", user_id, "任务已分配")
```

**选型关键**：任务要不要**持久化**和**重试**？要 → 用队列；不要 → `BackgroundTasks`。

### 5.13.7 其他生产关注点

**API 版本管理** —— 本项目用 `/api/v1/` 前缀，是最简单的做法。演进策略：

- URL 前缀（`/v1`、`/v2`）—— 最直观，推荐
- Header 版本（`Accept: application/vnd.api.v2+json`）—— RESTful 但难调试
- 破坏性变更必须有**废弃期公告**和双版本并存期

**分页改进** —— 深分页（`page=10000`）性能差。游标分页：

```python
@router.get("")
async def list_tasks(cursor: str | None = None, limit: int = 20): ...
# 用 created_at + id 做游标，避免 OFFSET 大偏移扫描
```

**缓存** —— 用 `fastapi-cache2`，或 Redis 手动缓存：

```python
@cache(expire=60)
async def get_stats(): ...
```

**并发安全** —— 状态流转这类操作有竞态（两个人同时改状态）：

```sql
UPDATE tasks SET status='done'
WHERE id = $1 AND status = 'in_progress'   -- 乐观锁：条件不满足则 0 行受影响
```

**配置校验** —— 生产环境启动前校验必填配置：

```python
class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="forbid")

    database_url: str          # 没有默认值 → 缺失时启动即失败
    secret_key: str

    @model_validator(mode="after")
    def check_production(self):
        if self.is_production and self.secret_key == "changeme":
            raise ValueError("生产环境必须修改 secret_key")
        return self
```

**早失败原则**：配置错误应该在**启动时**暴露，而不是运行到某个分支才发现。

---

## 5.14 小结

### 本章做了什么

从一个空目录开始，搭出了一个 **644 行源码、97% 覆盖率、85 个测试全部通过**的 API 项目，涵盖：

推进顺序本身就跟着一次请求的路径走：

```
骨架       → create_app() 工厂 / pyproject.toml / src 布局
路由层     → APIRouter / 路径与 Query 参数 / 注册顺序 / 状态码
模型层     → Pydantic 三模型分离 / 泛型响应包装 / PATCH 陷阱 / 写完立刻能验证（跑起来 POST 一个非法 body 看 422）
服务层     → 构造器注入 / 状态机 / 外部服务降级 / 固定时间与 ID
仓储层     → Protocol 接口 / 过滤排序分页 / 查询对象
依赖注入   → Depends / Annotated / yield 依赖 / app.state / lifespan / 测试覆写
错误处理   → 异常体系 / 4 个 handler / 统一 422 格式
中间件日志 → 洋葱模型 / 纯 ASGI vs BaseHTTPMiddleware / request_id / 限流
配置管理   → pydantic-settings / 环境变量优先 / 密钥不入代码
接口补全   → 分页筛选 / 统计 / 文件上传 / SSE / BackgroundTasks / 装配
验证与测试 → 逐个 curl 全链路 / 单元测试 + TestClient 集成测试
```

每一层都通过"起服务 + curl"验证过了，真实输出分散在本章各节的 ✅ 动手验证里。
演示用的两个脚本在 `taskflow/scripts/` 下（不属于应用本体）：

```bash
python scripts/fake_user_service.py    # 本地假用户服务，验证外部依赖那条链路
python scripts/demo_route_order.py     # 路由注册顺序实验
```

### 十四个关键决策（值得记住的"为什么"）

| # | 决策 | 原因 |
|---|------|------|
| 1 | 入参/实体/出参三个模型 | 安全边界 + 文档准确性 |
| 2 | 仓储返回 `None` 而非抛异常 | 404 是 HTTP 语义，不该污染数据层 |
| 3 | 时间和 ID 做成构造参数 | 让测试可复现、可精确断言 |
| 4 | `Protocol` 而非 `ABC` | 实现类零耦合 |
| 5 | 内存仓储也用 `async` | 接口形状提前对齐，换存储不改调用方 |
| 6 | 派生字段在出参模型算 | 实体保持纯粹 |
| 7 | `exclude_unset=True` | PATCH 语义的正确实现 |
| 8 | 状态机用字典表达 | 规则集中、错误自解释 |
| 9 | 固定路径路由注册在动态路径之前 | FastAPI 严格按注册顺序匹配 |
| 10 | 兜底异常处理器 | 防止 traceback 泄露 |
| 11 | 流式接口必须用纯 ASGI 中间件 | `BaseHTTPMiddleware` 会缓冲响应体 |
| 12 | `create_app()` 工厂而非模块级 app | 测试隔离、延迟初始化 |
| 13 | `app.state` 存单例而非全局变量 | 避免测试互相污染 |
| 14 | liveness 不查依赖 | 防止小故障放大成雪崩 |

### 验收清单：你的 FastAPI 项目合格了吗

- [ ] 有没有**入参模型和出参模型分离**？（防止客户端伪造 `id`/`status`）
- [ ] 涉及**日期/时间**的逻辑，时间是不是作为参数传入的？
- [ ] 所有外部调用（DB、HTTP）有没有**超时设置**？
- [ ] 有没有**兜底异常处理器**？（别把 traceback 返回给客户端）
- [ ] `page_size` 有没有**上限**？
- [ ] 配置里的**密钥**是不是在环境变量里，而不是代码/`.env` 里？
- [ ] 健康检查的 **liveness 探针**是不是没有查数据库？
- [ ] 路由注册顺序：**固定路径在动态路径之前**？
- [ ] 中间件如果要碰流式响应，是不是**纯 ASGI 实现**？
- [ ] 有没有**至少一个**不启 HTTP 的 Service 单元测试？

### 下一步

本章讲的是"怎么搭一个能用的 Web 服务骨架"。第六章进入 AI 部分——你会发现本章建立的分层结构
（Service 不依赖框架、依赖靠注入、时间可固定）在接 LLM 时**价值翻倍**：

- **LLM 调用慢**（几秒到几十秒）→ 5.4.7 的连接池与超时、5.10.4 的 SSE 流式输出直接派上用场；
- **LLM 调用贵** → 5.11 那种"照实记录真实输出"的习惯，会变成成本可观测性的基础；
- **LLM 结果不确定** → 5.4 的"把时间和 ID 注入进来"会升级成"把模型调用也注入进来"，
  否则你的测试要么花钱，要么不稳定。

一句话：本章花在"可测试性"上的每一分力气，到第六章都会连本带利还回来。

---

> **配套代码**：`python4javaProgrammer/taskflow/`（完整可运行）
>
> ```bash
> cd python4javaProgrammer/taskflow
> pip install -e ".[dev]"
> pytest                                          # 85 passed
> PYTHONPATH=src uvicorn taskflow.main:app --reload   # 起服务，浏览器开 /docs 自己点
> ```
