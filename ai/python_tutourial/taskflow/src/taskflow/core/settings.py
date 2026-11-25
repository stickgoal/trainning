"""
应用配置
读取本地.env文件, 并将其加载到配置中

"""
from functools import lru_cache
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict
_PROJECT_ROOT = Path(__file__).resolve().parents[3]

class Settings(BaseSettings):
    """
    应用配置类
    """
    model_config = SettingsConfigDict(
        env_file=str(_PROJECT_ROOT / ".env"),
        env_file_encoding="utf-8",
        env_prefix="TASKFLOW_",      # 避免和系统里其它项目的同名变量冲突
        case_sensitive=False,        # TASKFLOW_DEBUG 和 taskflow_debug 都认
        extra="ignore",              # .env 里有陌生变量时不要报错
    )
    # 下面是配置项
     # ---- 应用 ----
    app_name: str = "TaskFlow任务管理"
    app_env: str = "development"     # development | testing | production
    debug: bool = False
    host: str = "127.0.0.1"
    port: int = 8000

    # ---- 数据库 ----
    db_url: str = "mysql+aiomysql://root:root123@127.0.0.1:3306/taskflow"

    database_echo: bool = False            # True = 打印每条 SQL（调试用）
    database_pool_size: int = 5            # 常驻连接数
    database_max_overflow: int = 10        # 高峰期额外可建的连接数
    database_pool_recycle_seconds: int = 3600

    @property
    def use_database(self) -> bool:
        """是否使用数据库仓储（false 表示退回内存版）。"""
        return self.db_url != "memory"


@lru_cache
def get_settings() -> Settings:
    """配置单例。lru_cache 保证全进程只解析一次 .env。

    """
    return Settings()
