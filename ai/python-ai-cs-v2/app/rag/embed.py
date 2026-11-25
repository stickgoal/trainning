"""嵌入客户端（DashScope text-embedding-v3，OpenAI 兼容，异步）。

刻意提供 :meth:`embed_all` 批量接口：混合检索有多个检索式，批量只需 1~N/10 次
外网往返，而不是循环单条调用的 N 次。单批上限 10。
"""
from __future__ import annotations

from dataclasses import dataclass

from openai import AsyncOpenAI


class EmbeddingError(RuntimeError):
    """嵌入调用失败。"""


@dataclass
class EmbeddingClient:
    api_key: str
    base_url: str
    model: str = "text-embedding-v3"
    dimensions: int = 1024
    batch_size: int = 10

    def __post_init__(self) -> None:
        self.client = AsyncOpenAI(api_key=self.api_key, base_url=self.base_url)

    async def embed_all(self, texts: list[str]) -> list[list[float]]:
        if not texts:
            return []
        if not self.api_key:
            raise EmbeddingError("嵌入模型未配置：DASHSCOPE_API_KEY 缺失")

        vectors: list[list[float]] = []
        batch_size = max(1, self.batch_size)
        for i in range(0, len(texts), batch_size):
            vectors.extend(await self._embed_batch(texts[i : i + batch_size]))
        return vectors

    async def _embed_batch(self, batch: list[str]) -> list[list[float]]:
        try:
            resp = await self.client.embeddings.create(
                model=self.model, input=batch, dimensions=self.dimensions
            )
        except Exception as exc:  # noqa: BLE001
            raise EmbeddingError(f"嵌入 API 调用失败: {exc}") from exc

        items = sorted(resp.data, key=lambda x: x.index)
        if len(items) != len(batch):
            raise EmbeddingError(
                f"嵌入数量与请求数量不一致：期望 {len(batch)}，实得 {len(items)}"
            )
        return [item.embedding for item in items]


__all__ = ["EmbeddingClient", "EmbeddingError"]
