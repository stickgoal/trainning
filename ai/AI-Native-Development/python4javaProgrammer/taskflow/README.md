# TaskFlow

第五章《FastAPI —— 从一个空目录到一个可测试的任务 API》的配套项目。

一个精简但结构完整的团队协作任务 API：内存存储、分层架构、85 个测试全通过。
目的是**演示 FastAPI 工程化骨架**，不是做一个能上线的产品。

## 目录含义

| 目录 | 职责 | Java 类比 |
|------|------|-----------|
| `core/` | 配置、日志、异常体系 | `@ConfigurationProperties` / logback / `@ControllerAdvice` |
| `db/` | 数据库：引擎/会话（`session.py`）+ 表模型（`tables/`） | `DataSource` / `EntityManagerFactory` / `entity/` 包 |
| `models/` | Pydantic 模型（入参 / 实体 / 出参） | DTO / Entity / VO |
| `repositories/` | 数据访问接口与实现（仓储） | `@Repository` |
| `services/` | 业务规则 | `@Service` |
| `api/` | 路由、依赖注入、中间件 | `@RestController` / `@Bean` / Filter |
| `main.py` | 应用工厂与生命周期 | Spring Boot 启动类 |
| `scripts/` | 演示脚本（不属于应用本体，只为方便"跑起来"看效果） | — |

## 跟着教程写代码时，怎么知道每层写对了

本项目的验证方式是**每写完一层就起服务、用 curl 走一遍**——真实输出都在
`chapters/05_fastapi.md` 各节的「✅ 动手验证」里。不需要任何额外测试脚本。

配套两个演示脚本：

```bash
python scripts/demo_route_order.py                     # 演示"固定路径必须先注册"
python scripts/fake_user_service.py                    # 本地假用户服务 :9999
```

`fake_user_service.py` 是给「调用外部服务」那节用的：打开负责人校验
（`TASKFLOW_USER_SERVICE_ENABLED=true`）后，如果没有这个假服务在跑，
请求会因连不上而走"失败放行"，你就看不到 422。跑起它，校验链路才是真的。

```bash
# 终端 1
python scripts/fake_user_service.py
# 终端 2
TASKFLOW_USER_SERVICE_ENABLED=true PYTHONPATH=src uvicorn taskflow.main:app --port 8123
# 终端 3
curl -X POST localhost:8123/api/v1/tasks -H "Content-Type: application/json" \
     -d '{"title":"x","assignee":"nobody"}'
# {"code":422,"message":"负责人不存在: nobody","details":{"assignee":"nobody"}}
```

## 跑起来

```bash
# 方式一：不安装，直接跑（src 布局需要指定 PYTHONPATH）
PYTHONPATH=src uvicorn taskflow.main:app --reload

# 方式二：先装成可编辑包
uv sync            # 或：pip install -e ".[dev]"
uvicorn taskflow.main:app --reload
```

打开 http://127.0.0.1:8000/docs 查看自动生成的交互式文档。

## 跑测试

```bash
pytest                                   # 85 passed
pytest tests/unit -q                     # 57 passed，毫秒级
pytest tests/integration -q              # 28 passed
pytest --cov=taskflow --cov-report=term-missing   # 覆盖率 97%
```

## 数据持久化（MySQL + SQLModel）

任务默认落 **MySQL**（异步驱动 `aiomysql`），重启不丢。

新增了这几块代码，Service 层一行没动（这正是"仓储接口 + 实现可替换"的价值）：

- `db/session.py` —— 引擎 / 会话工厂 / `init_db()` / `close_db()`（**全局数据库的唯一入口**）
- `db/tables/task.py` —— `TaskTable`（SQLModel 表模型，字段与 `TaskRecord` 一一对应）
- `db/tables/__init__.py` —— 所有表的**聚合点**（多表场景关键，见下）
- `repositories/sqlmodel_repo.py` —— `SQLModelTaskRepository`，实现 `TaskRepository` 接口

### 怎么"全局"用数据库

引擎和会话工厂是**模块级单例**（整个进程一套连接池），只从 `taskflow.db` 拿：

```python
# 1) 路由里（推荐）：依赖注入，会话随请求自动开关
from taskflow.api.deps import SessionDep
async def route(session: SessionDep): ...

# 2) 请求之外（脚本 / 后台任务）：开一个会话块
from taskflow.db import open_session
async with open_session() as session:
    ...

# 3) 需要把"会话工厂"注入给别人（例如仓储构造函数）
from taskflow.db import session_maker
repo = SQLModelTaskRepository(session_maker())
```

### 以后加新表

一张表一个模块，两步到位：

1. 在 `db/tables/` 下新建 `<表名>.py`，定义 `class XxxTable(SQLModel, table=True)`；
2. 在该目录的 `__init__.py` 里 import 并加进 `__all__`。

第 2 步不能省：SQLModel 靠 `metadata` 收集表定义，而收集发生在**表模块被 import 的那一刻**，
漏了 import，`create_all()` 就会漏建表。`db/session.py` 会 import 这个聚合点，保证建表前全部注册。

### 第一次跑

MySQL 不会自动建库（只会自动建表），所以先建一次库：

```sql
CREATE DATABASE taskflow CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

```bash
PYTHONPATH=src uvicorn taskflow.main:app --port 8123
```

首次启动自动建表（`init_db()` 里的 `create_all`）；**只有库为空时才预置 5 条演示数据**。

### 换存储

靠一个环境变量 `TASKFLOW_DATABASE_URL`：

```bash
# 1) MySQL（默认）：mysql+aiomysql://用户:密码@127.0.0.1:3306/taskflow
export TASKFLOW_DATABASE_URL=mysql+aiomysql://root:root123@127.0.0.1:3306/taskflow

# 2) 不想装 MySQL？用本地 SQLite 文件（同一套代码，换连接串即可）
export TASKFLOW_DATABASE_URL=sqlite+aiosqlite:///./taskflow.db

# 3) 退回纯内存版（重启清空，原教学默认行为）
export TASKFLOW_DATABASE_URL=memory
```

### MySQL 专属的几个坑（SQLite 上都不会暴露）

1. **字符集**：连接必须声明 `utf8mb4`（`db/session.py` 自动补，URL 里写了 `?charset=` 就不重复传），
   建表语句也带 `CHARSET=utf8mb4`，否则中文/emoji 会报 1366。
2. **连接池**：MySQL 默认 `wait_timeout=28800`（8 小时）会踢掉空闲连接。
   `db/session.py` 开了 `pool_pre_ping`（取连接前探活）+ `pool_recycle=3600`（定期回收），
   否则隔夜第一个请求就是 "MySQL server has gone away"。
3. **关闭时 `dispose()`**：异步连接绑定在"创建它的那个事件循环"上，
   不释放的话，下一次启动（或 pytest 里每建一个 `TestClient` 换一个 loop）会报
   `AttributeError: 'NoneType' object has no attribute 'send'`。
4. **字符串列必须有长度**：不给 `max_length` 的 str 字段，SQLModel 会兜底成 `VARCHAR(255)`，
   而 `description` 在 Pydantic 里允许 2000 字 → 长描述会被 MySQL 拒绝（1406）。
5. `tags` 用 **JSON 列**；`priority` / `status` 是 MySQL **ENUM**，存的是枚举名
   （`TODO` / `URGENT`），写裸 SQL 时要用大写：
   `SELECT * FROM tasks WHERE status = 'TODO';`

> 如果你之前已经建过表（旧版 `description` 是 `varchar(255)`），`create_all` 不会改已有表，
> 手动对齐一次即可：
> ```sql
> ALTER TABLE tasks MODIFY description VARCHAR(2000)
>   CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL;
> ```

生产环境别用 `create_all`，请用 Alembic 做迁移。

> **测试不碰数据库**：`tests/conftest.py` 在 import 应用之前把 `TASKFLOW_DATABASE_URL`
> 覆盖成 `memory`，所以 `pytest` 离线即可跑（不需要 MySQL 在跑）。

## 环境变量

复制 `.env.example` 为 `.env` 后按需修改。所有配置项都有默认值，不配也能跑。

## 关于 readme 字段

`pyproject.toml` 里 `readme = "README.md"` 是必需的——构建后端（hatchling）读它生成包元数据。
删掉这个文件，`pip install .` 会直接报 `FileNotFoundError`。
