"""应用配置：pydantic-settings。

对应 Java：@ConfigurationProperties（Spring Boot）。
环境变量带前缀 TASKFLOW_，例如 TASKFLOW_DEBUG=true、TASKFLOW_PORT=9000。
"""
from functools import lru_cache
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

# settings.py 位于 src/taskflow/core/，项目根为向上 3 级（core → taskflow → src → 项目根）。
# 锚定到项目根，保证无论从哪个目录启动都能读到 .env；
# 相对写法 env_file=".env" 会随进程 CWD 漂移（从非根目录启动时读不到）。
_PROJECT_ROOT = Path(__file__).resolve().parents[3]


class Settings(BaseSettings):
    """应用配置。字段默认值 = 开发环境默认值，可被环境变量/.env 覆盖。"""

    model_config = SettingsConfigDict(
        env_file=str(_PROJECT_ROOT / ".env"),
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

    # ---- 外部「用户服务」（演示 httpx 调用外部 API）----
    user_service_url: str = "http://127.0.0.1:9999"
    user_service_timeout: float = 2.0
    user_service_enabled: bool = False   # 关闭时跳过校验（离线也能跑）

    # ---- 限流 ----
    rate_limit_max_requests: int = 100
    rate_limit_window_seconds: int = 60

    # ---- 批量导入 ----
    max_import_rows: int = 1000

    # ---- 数据库（MySQL持久化）----
    # 连接串。默认落本机 MySQL：异步驱动 aiomysql（依赖已在 pyproject.toml）。
    # 库要自己先建好：CREATE DATABASE taskflow CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
    # 不想装 MySQL 时改回本地 SQLite 文件：sqlite+aiosqlite:///./taskflow.db
    # 设为 "memory" 则退回纯内存仓储（重启即清空，原教学默认行为）。
    database_url: str = "mysql+aiomysql://root:root123@127.0.0.1:3306/taskflow"

    # ---- 数据库连接池（MySQL 专用）----
    # MySQL 默认 wait_timeout=28800（8 小时）会踢掉空闲连接，
    # pool_recycle 必须小于它，否则隔夜第一个请求会报 "MySQL server has gone away"。
    database_echo: bool = False            # True = 打印每条 SQL（调试用）
    database_pool_size: int = 5            # 常驻连接数
    database_max_overflow: int = 10        # 高峰期额外可建的连接数
    database_pool_recycle_seconds: int = 3600

    @property
    def use_database(self) -> bool:
        """是否使用数据库仓储（false 表示退回内存版）。"""
        return self.database_url != "memory"

    @property
    def is_production(self) -> bool:
        return self.app_env == "production"


@lru_cache
def get_settings() -> Settings:
    """配置单例。lru_cache 保证全进程只解析一次 .env。

    Java 类比：@Bean + 单例作用域。
    """
    return Settings()
