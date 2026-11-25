"""政策文档领域模型 + 本地文件系统文档存储。

**存储抽象**（MinIO 迁移的替换点）：

- :class:`DocumentStorage` 接口：save / read / list / delete / exists。
  上层（加载、上传、删除、导入）只依赖它。
- :class:`LocalFileSystemDocumentStorage` 本地实现，根目录取 ``rag.storage.dir``
  （默认 ``../rag-data/documents``，即部署目录同级）。

迁移 MinIO 时的改动面：新增 ``MinioDocumentStorage implements DocumentStorage``，
把 ``rag.storage.*`` 配置换成 MinIO 连接参数即可——
**上传接口、加载器、删除逻辑零改动**。

安全约束（本地实现，测试覆盖）：

===========================  ==========================================
约束                          说明
===========================  ==========================================
文件名净化                    拒绝路径分隔符 / ``.`` / ``..`` / 控制字符
存储标识双校验                 解析 key 后校验必须位于存储根之内
原子写入                      临时文件 + move，避免留下半个文件
格式白名单                    仅 ``.md``
README 拒绝                   目录说明不作为知识文档上传
===========================  ==========================================
"""

from __future__ import annotations

import os
import shutil
import uuid
from dataclasses import dataclass
from pathlib import Path

from src.rag.document_formats import (
    SUPPORTED_EXTENSIONS,
    is_readme,
    is_supported,
    sanitize_file_name,
    sha256,
)


@dataclass(frozen=True)
class StoredDocument:
    """存储中的一份文档。"""

    file_name: str
    """原始文件名（如 ``01-course-system.md``）。"""

    storage_key: str
    """存储标识（本地文件系统为相对存储根的文件名；MinIO 为 object key）。"""

    size: int
    """字节数。"""

    modified_at: int
    """最后修改时间（毫秒时间戳）。"""


@dataclass(frozen=True)
class PolicyDocument:
    """政策文档领域模型。

    一份政策文档 = front-matter 元数据 + 正文内容。

    元数据中的 doc_key 是全系统的业务主键：向量库中每条向量的来源标识、
    知识文档登记表 knowledge_document 的唯一键、
    测评数据集 expected_doc_keys 的比对依据。
    """

    doc_key: str
    title: str
    content: str
    category: str | None = None
    version: str | None = None
    effective_date: str | None = None
    file_name: str | None = None
    source_path: str | None = None
    file_hash: str | None = None
    chunk_count: int = 0


class DocumentStorage:
    """文档存储接口。"""

    def save(self, file_name: str, content: bytes) -> StoredDocument:
        """保存文档。"""
        raise NotImplementedError

    def read(self, storage_key: str) -> bytes:
        """读取文档内容。"""
        raise NotImplementedError

    def list(self) -> list[StoredDocument]:
        """列出全部文档。"""
        raise NotImplementedError

    def delete(self, storage_key: str) -> bool:
        """删除文档。"""
        raise NotImplementedError

    def exists(self, storage_key: str) -> bool:
        """文档是否存在。"""
        raise NotImplementedError

    def root(self) -> str:
        """存储根目录（健康检查 / 运维排障用）。"""
        raise NotImplementedError


class LocalFileSystemDocumentStorage(DocumentStorage):
    """本地文件系统文档存储。

    知识文档落盘在 ``rag.storage.dir``（默认 ``../rag-data/documents``，
    相对应用工作目录解析，即部署目录的同级——刻意放在部署目录之外：
    部署目录随发版 / 容器重建，知识文档必须独立保留）。
    """

    def __init__(self, configured_dir: str) -> None:
        self._root = self._resolve_root(configured_dir)
        self._root.mkdir(parents=True, exist_ok=True)

    def root(self) -> str:
        """存储根目录绝对路径。"""
        return str(self._root)

    def save(self, file_name: str, content: bytes) -> StoredDocument:
        """保存文档：净化 → 校验 → 临时文件 + move 原子写入。"""
        try:
            safe_name = sanitize_file_name(file_name)
        except ValueError as exc:
            raise ValueError(str(exc)) from exc

        if is_readme(safe_name):
            raise ValueError(f"README 为目录说明，不作为知识文档上传: {safe_name}")
        if not is_supported(safe_name):
            raise ValueError(
                f"不支持的文档格式: {safe_name}（支持: {', '.join(sorted(SUPPORTED_EXTENSIONS))}）"
            )
        if not content:
            raise ValueError(f"文档内容为空: {safe_name}")

        target = self._resolve_key(safe_name)
        tmp = self._root / f"{safe_name}.tmp-{uuid.uuid4().hex}"
        try:
            tmp.write_bytes(content)
            try:
                os.replace(tmp, target)
            except OSError:
                # 部分文件系统不支持原子移动，降级为普通移动
                shutil.move(str(tmp), str(target))
        except OSError as exc:
            tmp.unlink(missing_ok=True)
            raise RuntimeError(f"文档保存失败: {safe_name}") from exc
        return self._stat_of(target, safe_name)

    def read(self, storage_key: str) -> bytes:
        """读取文档内容。"""
        path = self._resolve_key(storage_key)
        if not path.is_file():
            raise ValueError(f"文档不存在: {storage_key}")
        try:
            return path.read_bytes()
        except OSError as exc:
            raise RuntimeError(f"文档读取失败: {storage_key}") from exc

    def list(self) -> list[StoredDocument]:
        """列出全部文档（跳过 README 与写入中断的 .tmp- 残留）。"""
        try:
            names = sorted(p.name for p in self._root.iterdir() if p.is_file())
        except OSError as exc:
            raise RuntimeError(f"扫描文档存储目录失败: {self._root}") from exc

        result: list[StoredDocument] = []
        for name in names:
            if not is_supported(name):
                continue
            if is_readme(name) or ".tmp-" in name:
                continue
            result.append(self._stat_of(self._root / name, name))
        return result

    def delete(self, storage_key: str) -> bool:
        """删除文档。"""
        path = self._resolve_key(storage_key)
        try:
            if path.is_file():
                path.unlink()
                return True
            return False
        except OSError as exc:
            raise RuntimeError(f"文档删除失败: {storage_key}") from exc

    def exists(self, storage_key: str) -> bool:
        """文档是否存在。"""
        return self._resolve_key(storage_key).is_file()

    # ---------- 内部方法 ----------

    def _resolve_root(self, configured: str) -> Path:
        """解析存储根目录：相对路径相对应用工作目录解析。"""
        if not configured or not configured.strip():
            raise RuntimeError("rag.storage.dir 未配置")
        path = Path(configured.strip())
        if not path.is_absolute():
            path = (Path.cwd() / path).resolve()
        return path

    def _resolve_key(self, storage_key: str) -> Path:
        """存储标识 → 存储根内的真实路径。

        sanitize 之后再做一次包含校验：即使未来出现绕过净化的调用，
        也无法通过 storage_key 读写存储根之外的文件。
        """
        safe_name = sanitize_file_name(storage_key)
        path = (self._root / safe_name).resolve()
        if not str(path).startswith(str(self._root)):
            raise ValueError(f"非法存储标识: {storage_key}")
        return path

    @staticmethod
    def _stat_of(path: Path, file_name: str) -> StoredDocument:
        """读取文档属性。"""
        try:
            stat = path.stat()
        except OSError as exc:
            raise RuntimeError(f"读取文档属性失败: {file_name}") from exc
        return StoredDocument(
            file_name=file_name,
            storage_key=file_name,
            size=stat.st_size,
            modified_at=int(stat.st_mtime * 1000),
        )


__all__ = [
    "DocumentStorage",
    "LocalFileSystemDocumentStorage",
    "PolicyDocument",
    "StoredDocument",
    "sha256",
]
