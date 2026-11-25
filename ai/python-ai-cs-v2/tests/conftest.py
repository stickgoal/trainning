"""Pytest fixtures.

Forces a temp ``data_dir`` BEFORE ``app.db`` is imported so the test database
is isolated from any local ``data/app.db``. Async DB fixtures rely on
``asyncio_mode = "auto"`` from pyproject.toml.
"""
import os
import tempfile

_TMP = tempfile.mkdtemp(prefix="pyaiacs-v2-")
os.environ["RAG_DATA_DIR"] = _TMP
os.environ["RAG_SEED_DEMO"] = "false"

import pytest  # noqa: E402

from app.db import async_session, init_db  # noqa: E402


@pytest.fixture(autouse=True)
async def _ensure_tables():
    await init_db()
    yield


@pytest.fixture
async def session():
    async with async_session() as s:
        yield s
