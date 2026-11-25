"""政策文档格式、文件名与内容哈希工具。

上传校验、存储落盘、加载解析三处共用同一套格式规则，
避免「上传时放过、入库时解析失败」的不一致。

格式刻意只支持 Markdown：政策文档以条目化文本为主，md 的 front-matter
承载元数据、正文人机可读；PDF / Word 等二进制格式（含扫描件）统一由
预处理流水线转成 md 后再入库，应用侧不背解析器依赖。
"""

from __future__ import annotations

import hashlib
from pathlib import Path

SUPPORTED_EXTENSIONS: set[str] = {"md"}
"""受支持的文档扩展名（当前仅 Markdown）。"""


def sha256(content: bytes) -> str:
    """计算内容 SHA-256（十六进制小写）。

    上传登记与入库加载都记录文件哈希：内容未变化时无需重复嵌入，
    也为「导入时跳过重复文件」提供判据。
    """
    return hashlib.sha256(content).hexdigest()


def extension_of(file_name: str | None) -> str:
    """取小写扩展名（不含点），无扩展名时返回空串。"""
    if not file_name:
        return ""
    name = file_name.strip()
    dot = name.rfind(".")
    if dot < 0 or dot == len(name) - 1:
        return ""
    return name[dot + 1 :].lower()


def is_supported(file_name: str | None) -> bool:
    """是否为受支持的文档格式。"""
    return extension_of(file_name) in SUPPORTED_EXTENSIONS


def sanitize_file_name(file_name: str | None) -> str:
    """文件名净化：拒绝路径分隔符与特殊文件名，只允许「纯文件名」。

    上传文件名由客户端提供，若直接拼接路径，``../`` 可穿越到存储根之外，
    或覆盖同目录其他文件。这里不做「取 basename」式的静默拍平——
    带路径的名字说明客户端泄漏了目录结构，应直接拒绝而非猜测其意图。

    Raises:
        ValueError: 文件名为空 / 含路径分隔符 / 为 . 或 .. / 含控制字符
    """
    if not file_name or not file_name.strip():
        raise ValueError("文件名为空")
    name = file_name.strip()
    if "/" in name or "\\" in name:
        raise ValueError(f"文件名不允许包含路径分隔符: {file_name}")
    if name in (".", ".."):
        raise ValueError(f"非法文件名: {file_name}")
    if any(ord(c) < 0x20 or ord(c) == 0x7F for c in name):
        raise ValueError(f"文件名包含控制字符: {file_name}")
    return name


def is_readme(file_name: str | None) -> bool:
    """是否为「目录说明」文件名（README 等）。

    README 是目录说明而非政策文档，上传与列举都跳过。
    """
    return bool(file_name) and file_name.strip().lower().startswith("readme")


def doc_key_of(front_matter, file_name: str) -> str:
    """解析 docKey：优先 front-matter 的 docKey，兜底用文件名。

    兜底时去扩展名与数字前缀，如 ``01-course-system.md`` → ``course-system``。

    上传登记与入库加载两处都需要从「front-matter + 文件名」推导文档标识，
    抽取为同一函数保证两边结果一致——否则上传时登记的 docKey 与入库时的不匹配，
    会出现同一份文档两条登记记录、向量互相覆盖的问题。
    """
    if front_matter is not None:
        key = front_matter.get("docKey")
        if key and key.strip():
            return key
    stem = Path(file_name).stem
    # 去数字前缀（01- / 01_）
    prefix = 0
    while prefix < len(stem) and stem[prefix].isdigit():
        prefix += 1
    if prefix > 0 and prefix < len(stem) and stem[prefix] in "-_":
        return stem[prefix + 1 :]
    return stem


def title_of(front_matter, file_name: str) -> str:
    """解析标题：优先 front-matter 的 title，兜底用文件名（去扩展名）。"""
    if front_matter is not None:
        title = front_matter.get("title")
        if title and title.strip():
            return title
    return Path(file_name).stem


__all__ = [
    "SUPPORTED_EXTENSIONS",
    "doc_key_of",
    "extension_of",
    "is_readme",
    "is_supported",
    "sanitize_file_name",
    "sha256",
    "title_of",
]
