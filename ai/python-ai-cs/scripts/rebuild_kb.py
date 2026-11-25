"""知识库重建脚本。

用法：

    python scripts/rebuild_kb.py               # 从文档存储全量重建
    python scripts/rebuild_kb.py --import DIR  # 先从目录批量导入，再重建

输出：文档数 / 分块数 / 各文档分块明细。
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from src.core.container import get_container  # noqa: E402
from src.db.engine import SessionLocal, init_db  # noqa: E402


def main() -> None:
    """命令行入口。"""
    parser = argparse.ArgumentParser(description="python-ai-cs 知识库重建")
    parser.add_argument(
        "--import", dest="import_dir", help="先从该目录批量导入文档（相对应用工作目录）"
    )
    args = parser.parse_args()

    init_db()
    container = get_container()

    if args.import_dir:
        from src.services.knowledge_document_service import KnowledgeDocumentService

        session = SessionLocal()
        try:
            service = KnowledgeDocumentService(
                storage=container.storage,
                session=session,
                ingest_service=container.build_ingest_service(session),
            )
            result = service.import_from_directory(args.import_dir)
            print(
                f"目录导入完成: 新增 {result['imported']} / 更新 {result['updated']} / "
                f"跳过 {result['skipped']} / 失败 {result['failed']}"
            )
            for item in result["items"]:
                print(f"  [{item['action']:8}] {item['fileName']}  {item['message']}")
        finally:
            session.close()

    container.start()
    session = SessionLocal()
    try:
        result = container.build_ingest_service(session).reload()
    finally:
        session.close()

    print()
    print("=" * 60)
    print("知识库重建完成 ✓")
    print(f"  文档数  : {result.document_count}")
    print(f"  分块数  : {result.chunk_count}")
    print(f"  跳过    : {result.skipped_count}")
    print(f"  耗时    : {result.duration_ms} ms")
    print("  明细:")
    for item in result.items:
        mark = "✓" if item.success else "✗"
        print(
            f"    [{mark}] {item.doc_key or '-':40} "
            f"{item.chunk_count:>4} 块  {item.message}"
        )
    print("=" * 60)


if __name__ == "__main__":
    main()
