"""ONNX cross-encoder 精排模型。

**为什么需要精排**：向量召回是「双塔」模型——问题与文档各自编码后比余弦相似度，
文档在编码时**看不到问题**。这导致「语义相近但并非答案」的片段容易混进 top-5。
cross-encoder 则把问题与文档拼在一起送进模型做交互式编码，
能判断「这段是否真的回答了这个问题」，排序质量显著更高。

**模型选择**：``bge-reranker-base``（BAAI 出品，中文训练），
量化 ONNX 版本约 266MB，进程内推理，**数据不出内网**。

**分数语义**：模型输出的是 **logit**（未过 sigmoid 的分类器原始输出），
可正可负，logit=0 对应「50% 概率」的决策边界。负数只表示「模型认为这段不像答案」，
**不代表分数无效**。logit 只在**同一问题内**具有相对可比性。

**降级**：模型不可用（文件缺失 / 加载失败 / 推理异常）时不报错、不阻断启动，
精排步骤整体跳过，检索退化为「双路召回 + RRF」。

---

## Python 侧的实现要点

Java 版用 ``langchain4j-onnx-scoring``（基于 core 1.0.0 的 beta 构件）。
Python 侧直接用 ``onnxruntime`` + ``tokenizers`` 手写推理，理由：

- 避免为一个 beta 构件引入版本耦合；
- 本项目实测该 ONNX 模型的签名是
  ``input_ids`` / ``attention_mask`` → ``logits(batch, 1)``，推理逻辑很简单；
- **分数与 Java 侧同量级**（实测相关片段 +7.48、无关片段 -10.18），
  因此 Java 侧标定的阈值（no_answer_threshold=-1.5、gap=3.0）可直接复用。

⚠️ **tokenizer 的 padding 必须显式配置**：``tokenizer.json`` 里的 padding 配置为 null，
只调 ``enable_padding()`` 不带参数不会生效，导致批量推理时张量长度不齐而报错。
必须显式传 ``pad_id=0``（该模型 ``<pad>`` 的 id 就是 0）与 ``length``。
"""

from __future__ import annotations

import threading
from dataclasses import dataclass
from pathlib import Path

import numpy as np

from src.core.config import RerankSettings
from src.core.logging import get_logger

logger = get_logger("rag.rerank")


class ScoringModel:
    """打分模型接口（便于测试时注入假模型）。"""

    def score_all(self, texts: list[str], query: str) -> list[float]:
        """对多个候选打分（与 query 配对）。"""
        raise NotImplementedError


@dataclass
class OnnxScoringModel(ScoringModel):
    """ONNX cross-encoder 精排模型适配器。"""

    model_path: str
    tokenizer_path: str
    max_sequence_length: int = 512

    def __post_init__(self) -> None:
        import onnxruntime as ort
        from tokenizers import Tokenizer

        self._session = ort.InferenceSession(
            self.model_path, providers=["CPUExecutionProvider"]
        )
        self._tokenizer = Tokenizer.from_file(self.tokenizer_path)
        # 截断：分块文本在 400 字以内，加上问题一般远小于此值；
        # 设上限可避免异常长文本拖慢 CPU 推理。
        self._tokenizer.enable_truncation(max_length=self.max_sequence_length)
        # ⚠️ padding 必须显式配置：该 tokenizer.json 的 padding 配置为 null，
        # 不带参数的 enable_padding() 不会生效，批量推理时张量长度不齐会报错。
        #
        # ⚠️ 但**不能固定 length**：固定长度会把短文本截断补齐到该长度，
        # 而 enable_truncation(max_length=512) 与固定 padding 会相互作用，
        # 导致不同批次长度不一致时报 inhomogeneous shape。
        # 故这里不设固定 length，改由 encode_batch 后的手动补齐保证等长
        # （见 _encode_pairs）。
        self._tokenizer.enable_padding(pad_id=0, pad_token="<pad>")

    def _encode_pairs(self, query: str, texts: list[str]):
        """编码 (query, text) 对，返回等长的 input_ids / attention_mask。

        tokenizer 的 ``enable_padding()``（无 length 参数）只保证**单条**编码内
        多序列等长；批量编码时各序列长度仍可能不同。
        故此处显式按批次最大长度补齐，保证张量是规整的二维矩阵。
        """
        encodings = self._tokenizer.encode_batch([(query, t) for t in texts])
        max_len = max((len(e.ids) for e in encodings), default=0)
        input_ids = np.zeros((len(encodings), max_len), dtype=np.int64)
        attention_mask = np.zeros((len(encodings), max_len), dtype=np.int64)
        for i, enc in enumerate(encodings):
            length = len(enc.ids)
            input_ids[i, :length] = enc.ids
            attention_mask[i, :length] = enc.attention_mask
        return input_ids, attention_mask

    def score_all(self, texts: list[str], query: str) -> list[float]:
        """批量打分。

        ⚠️ 精排是纯 CPU 推理，耗时随候选数线性增长（本机约 175ms/条），
        故调用方应先截断候选数再送进来。
        """
        if not texts:
            return []

        input_ids, attention_mask = self._encode_pairs(query, texts)

        outputs = self._session.run(
            None, {"input_ids": input_ids, "attention_mask": attention_mask}
        )
        logits = outputs[0].reshape(-1)
        return [float(v) for v in logits]


class ScoringModelProvider:
    """精排模型提供者（生产实现）。

    **延迟加载**：ONNX Runtime 初始化 + 权重载入约需 2-3s。
    若等到首个请求才加载，这段耗时会直接砸在第一个用户的响应里
    （Java 侧实测首问检索耗时 7s+，其中 2-3s 是模型加载）。

    **失败降级**：模型文件不存在（开发机/测试环境无需准备 266MB 文件）或加载失败时，
    返回 ``None`` 且**只尝试一次**（``load_failed`` 标记），不阻断应用启动。
    """

    def __init__(self, config: RerankSettings) -> None:
        self.config = config
        self._model: ScoringModel | None = None
        self._load_failed = False
        self._lock = threading.Lock()

    def warm_up(self) -> None:
        """启动时后台预热精排模型（守护线程，不阻塞应用启动）。"""
        thread = threading.Thread(target=self._warm_up_worker, name="reranker-warmup", daemon=True)
        thread.start()

    def _warm_up_worker(self) -> None:
        try:
            self.get()
        except Exception as exc:
            logger.debug("精排模型预热失败（不影响启动）: %s", exc)

    def get(self) -> ScoringModel | None:
        """取精排模型；不可用时返回 None（调用方负责降级）。"""
        if self._model is not None:
            return self._model
        if self._load_failed:
            return None
        with self._lock:
            if self._model is not None:
                return self._model
            if self._load_failed:
                return None

            model_path = Path(self.config.model_path)
            tokenizer_path = Path(self.config.tokenizer_path)
            if not model_path.exists() or not tokenizer_path.exists():
                self._load_failed = True
                logger.warning(
                    "精排模型文件不存在，精排已降级为「双路召回 + RRF」。"
                    "模型路径: %s，分词器路径: %s。"
                    "可用环境变量 RAG_RERANK_MODEL_PATH / RAG_RERANK_TOKENIZER_PATH 指定。",
                    model_path,
                    tokenizer_path,
                )
                return None
            try:
                import time

                start = time.time()
                self._model = OnnxScoringModel(
                    model_path=str(model_path),
                    tokenizer_path=str(tokenizer_path),
                    max_sequence_length=self.config.max_sequence_length,
                )
                logger.info(
                    "精排模型加载完成: %s（耗时 %d ms）",
                    model_path,
                    int((time.time() - start) * 1000),
                )
                return self._model
            except Exception as exc:
                self._load_failed = True
                logger.warning("精排模型加载失败，精排已降级为「双路召回 + RRF」: %s", exc)
                return None


__all__ = ["OnnxScoringModel", "ScoringModel", "ScoringModelProvider"]
