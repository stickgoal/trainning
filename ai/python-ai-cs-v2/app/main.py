"""FastAPI application entrypoint (async).

Thin on purpose: routing for chat / admin / docs is added in later phases
under ``app/api``. The lifespan just ensures tables exist (and optionally
seeds demo data).
"""
from __future__ import annotations

from contextlib import asynccontextmanager

from fastapi import FastAPI

from .config import settings
from .db import init_db, seed_demo_data


@asynccontextmanager
async def lifespan(app: FastAPI):
    await init_db()
    if settings.seed_demo:
        await seed_demo_data()
    yield


app = FastAPI(title="python-ai-cs-v2", version="0.1.0", lifespan=lifespan)


@app.get("/health")
async def health() -> dict[str, str]:
    return {"status": "ok"}
