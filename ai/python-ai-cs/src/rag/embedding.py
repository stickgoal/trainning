"""嵌入模型客户端（DashScope text-embedding-v3，OpenAI 兼容）。

**为什么单独封装**：嵌入 API 是外网调用，单次往返数百毫秒，是混合检索的主要延迟来源之一。
因此接口上刻意提供 :meth:`embed_all`（批量），让多个检索式共享**一次** API 往返。

**批量上限**：text-embedding-v3 单批上限 10，与 ``rag.embedding_batch_size`` 一致。
"""

from __future__ import annotations

from dataclasses import dataclass

import httpx

from src.core.config import ModelSettings
from src.core.logging import get_logger

logger = get_logger("rag.embedding")


class EmbeddingError(RuntimeError):
    """嵌入调用失败。"""


@dataclass(frozen=True)
class EmbeddingClient:
    """嵌入模型客户端。"""

    settings: ModelSettings

    def embed_all(self, texts: list[str]) -> list[list[float]]:
        """一次性嵌入全部文本（内部按单批上限分批）。

        ⚠️ 务必用批量接口而非循环单条调用：混合检索有多个检索式，
        循环调用会把 N 次外网往返变成 N 次，而批量只需 1~N/10 次。
        """
        if not texts:
            return []
        if not self.settings.embedding_api_key:
            raise EmbeddingError("嵌入模型未配置：DASHSCOPE_API_KEY 缺失")

        batch_size = max(1, self.settings.embedding_batch_size)
        vectors: list[list[float]] = []
        for i in range(0, len(texts), batch_size):
            batch = texts[i : i + batch_size]
            vectors.extend(self._embed_batch(batch))
        return vectors

    def _embed_batch(self, batch: list[str]) -> list[list[float]]:
        """调用一次嵌入 API。"""
        url = self.settings.embedding_base_url.rstrip("/") + "/embeddings"
        payload = {
            "model": self.settings.embedding_model,
            "input": batch,
            "dimensions": self.settings.embedding_dimensions,
        }
        try:
            with httpx.Client(timeout=self.settings.request_timeout) as client:
                response = client.post(
                    url,
                    headers={"Authorization": f"Bearer {self.settings.embedding_api_key}"},
                    json=payload,
                )
                response.raise_for_status()
                data = response.json()
        except httpx.HTTPError as exc:
            raise EmbeddingError(f"嵌入 API 调用失败: {exc}") from exc

        items = data.get("data") or []
        if len(items) != len(batch):
            raise EmbeddingError(
                f"嵌入数量与请求数量不一致：期望 {len(batch)}，实得 {len(items)}"
            )
        # 按 index 排序，保证与输入顺序一一对应
        items = sorted(items, key=lambda x: x.get("index", 0))
        return [item["embedding"] for item in items]


__all__ = ["EmbeddingClient", "EmbeddingError"]
