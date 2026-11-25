"""知识库管理服务：上传 / 删除 / 目录导入。

**上传与嵌入分离**是刻意的：上传只做「安全落盘 + 登记」，
嵌入仍由 reload 全量完成——运营上传一批文档后统一 rebuild，
比每传一份全量嵌入一次更省调用。

**删除要三处都清**（存储文件 + 已入库向量 + 登记记录），
避免「文件删了向量还在」的幽灵召回。
"""

from __future__ import annotations

from pathlib import Path

from sqlalchemy import select
from sqlalchemy.orm import Session

from src.core.logging import get_logger
from src.db.engine import KnowledgeDocument
from src.rag.document_formats import (
    doc_key_of,
    is_readme,
    is_supported,
    sanitize_file_name,
    sha256,
    title_of,
)
from src.rag.front_matter import parse as parse_front_matter
from src.rag.ingest import KnowledgeIngestService
from src.rag.storage import DocumentStorage

logger = get_logger("service.knowledge")


class KnowledgeDocumentService:
    """知识文档管理服务。"""

    def __init__(
        self,
        storage: DocumentStorage,
        session: Session,
        ingest_service: KnowledgeIngestService,
    ) -> None:
        self.storage = storage
        self.session = session
        self.ingest_service = ingest_service

    # ---------- 上传 ----------

    def upload(self, file_name: str, content: bytes) -> dict:
        """上传知识文档：落存储并登记（PENDING，需再调 reload 生效）。"""
        safe_name = sanitize_file_name(file_name)

        if is_readme(safe_name):
            raise ValueError(f"README 为目录说明，不作为知识文档上传: {safe_name}")
        if not is_supported(safe_name):
            raise ValueError(
                f"不支持的文档格式: {safe_name}（仅支持 .md；"
                "PDF / Word / 扫描件请先经 OCR 转成 Markdown 再上传）"
            )
        if not content:
            raise ValueError(f"文档内容为空: {safe_name}")

        file_hash = sha256(content)
        front_matter = parse_front_matter(content.decode("utf-8", errors="replace"))
        doc_key = doc_key_of(front_matter, safe_name)
        title = title_of(front_matter, safe_name)

        # docKey 冲突保护：不同文件同一 docKey 会被拒绝（否则向量互相覆盖）
        existing = self._find(doc_key)
        if existing is not None and existing.file_hash != file_hash:
            raise ValueError(
                f"docKey 冲突：已存在内容不同的文档「{doc_key}」，"
                "请先删除它或改用不同的 docKey"
            )

        self.storage.save(safe_name, content)

        action = "UPDATED" if existing is not None else "CREATED"
        record = existing or KnowledgeDocument(doc_key=doc_key)
        record.title = title
        record.category = front_matter.get("category")
        record.version = front_matter.get("version")
        record.source_path = safe_name
        record.file_hash = file_hash
        record.status = "PENDING"
        if existing is None:
            self.session.add(record)
        self.session.commit()

        logger.info("知识文档已上传: docKey=%s, action=%s", doc_key, action)
        return {
            "docKey": doc_key,
            "fileName": safe_name,
            "storageKey": safe_name,
            "size": len(content),
            "fileHash": file_hash,
            "action": action,
        }

    # ---------- 删除 ----------

    def delete(self, doc_key: str) -> None:
        """删除知识文档：删存储文件 + 删向量 + 删登记记录。"""
        record = self._find(doc_key)
        if record is None:
            raise ValueError(f"知识文档不存在: {doc_key}")

        storage_key = record.source_path
        # ① 删向量
        self.ingest_service.remove_document_vectors(doc_key)
        # ② 删存储文件
        try:
            self.storage.delete(storage_key)
        except ValueError:
            logger.warning("存储文件不存在，跳过删除: %s", storage_key)
        # ③ 删登记记录
        self.session.delete(record)
        self.session.commit()
        logger.info("知识文档已删除: docKey=%s", doc_key)

    # ---------- 目录导入 ----------

    def import_from_directory(self, source_dir: str) -> dict:
        """从服务器目录批量导入（一次性迁移 / OCR 产物入库）。

        源目录为服务器文件系统路径（相对路径相对应用工作目录解析），
        仅导入目录顶层的受支持文件。内容一致的文件自动跳过。
        """
        root = Path(source_dir.strip())
        if not root.is_absolute():
            root = (Path.cwd() / root).resolve()
        if not root.is_dir():
            raise ValueError(f"源目录不存在或不是目录: {source_dir}")

        items: list[dict] = []
        imported = updated = skipped = failed = 0

        for path in sorted(root.iterdir()):
            if not path.is_file():
                continue
            name = path.name
            if not is_supported(name) or is_readme(name):
                continue
            try:
                data = path.read_bytes()
                file_hash = sha256(data)
                front_matter = parse_front_matter(data.decode("utf-8", errors="replace"))
                doc_key = doc_key_of(front_matter, name)

                existing = self._find(doc_key)
                if existing is not None and existing.file_hash == file_hash:
                    skipped += 1
                    items.append(
                        {"fileName": name, "docKey": doc_key, "action": "SKIPPED", "message": "内容一致，已跳过"}
                    )
                    continue

                result = self.upload(name, data)
                if result["action"] == "UPDATED":
                    updated += 1
                    items.append(
                        {"fileName": name, "docKey": doc_key, "action": "UPDATED", "message": "内容有变化，已更新"}
                    )
                else:
                    imported += 1
                    items.append(
                        {"fileName": name, "docKey": doc_key, "action": "IMPORTED", "message": "已导入"}
                    )
            except Exception as exc:
                failed += 1
                items.append(
                    {"fileName": name, "docKey": None, "action": "FAILED", "message": str(exc)}
                )

        logger.info(
            "目录导入完成: 新增 %d / 更新 %d / 跳过 %d / 失败 %d",
            imported,
            updated,
            skipped,
            failed,
        )
        return {
            "imported": imported,
            "updated": updated,
            "skipped": skipped,
            "failed": failed,
            "items": items,
        }

    # ---------- 查询 ----------

    def list_documents(self) -> list[KnowledgeDocument]:
        """列出已登记的知识文档。"""
        stmt = select(KnowledgeDocument).order_by(KnowledgeDocument.id.desc())
        return list(self.session.scalars(stmt))

    def _find(self, doc_key: str) -> KnowledgeDocument | None:
        """按 docKey 查登记记录。"""
        stmt = select(KnowledgeDocument).where(
            KnowledgeDocument.doc_key == doc_key
        ).limit(1)
        return self.session.scalars(stmt).first()


__all__ = ["KnowledgeDocumentService"]
