"""统一日志模块。

职责：控制台 + 文件双输出；提供聊天日志专用记录器（question/tool_calls/耗时）。

设计依据：参考项目 ai-cs 的横切关注点约定，日志格式与本项目保持一致，
便于两个 Python 项目对照阅读。
"""

from __future__ import annotations

import logging
import sys
from logging.handlers import RotatingFileHandler

from src.core.config import ROOT, settings

_FORMAT = "%(asctime)s [%(levelname)s] %(name)s: %(message)s"
_DATEFMT = "%Y-%m-%d %H:%M:%S"

LOG_DIR = ROOT / "logs"
CHAT_LOG = LOG_DIR / "chat.log"


def _ensure_dirs() -> None:
    LOG_DIR.mkdir(parents=True, exist_ok=True)


def get_logger(name: str = "python-ai-cs") -> logging.Logger:
    """获取统一日志记录器：输出到控制台 + logs/python-ai-cs.log（滚动）。"""
    logger = logging.getLogger(name)
    if logger.handlers:  # 已初始化过则复用，避免重复 handler
        return logger

    _ensure_dirs()
    logger.setLevel(logging.INFO)

    fmt = logging.Formatter(_FORMAT, datefmt=_DATEFMT)

    console = logging.StreamHandler(sys.stdout)
    console.setFormatter(fmt)
    logger.addHandler(console)

    file_handler = RotatingFileHandler(
        LOG_DIR / "python-ai-cs.log",
        maxBytes=10 * 1024 * 1024,
        backupCount=3,
        encoding="utf-8",
    )
    file_handler.setFormatter(fmt)
    logger.addHandler(file_handler)

    return logger


def get_chat_logger() -> logging.Logger:
    """聊天日志专用：记录每轮 question/tool_calls/sources/耗时。

    与主日志分开落盘（logs/chat.log），便于事后分析对话质量。
    """
    logger = logging.getLogger("chat")
    if logger.handlers:
        return logger

    _ensure_dirs()
    logger.setLevel(logging.INFO)
    logger.propagate = False  # 不重复进主日志

    handler = RotatingFileHandler(
        CHAT_LOG,
        maxBytes=20 * 1024 * 1024,
        backupCount=5,
        encoding="utf-8",
    )
    handler.setFormatter(logging.Formatter("%(asctime)s | %(message)s", datefmt=_DATEFMT))
    logger.addHandler(handler)
    return logger


__all__ = ["get_logger", "get_chat_logger", "LOG_DIR", "CHAT_LOG", "settings"]
