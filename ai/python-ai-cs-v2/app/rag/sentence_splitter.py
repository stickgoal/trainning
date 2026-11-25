"""句子级切分器（纯函数，无状态）。

分块器承诺「不切开原子块」，但单个段落本身可能超过预算（OCR 长段、政策长条款）。
此时按句子边界拆分，保证每块从完整句子开始；只有单句超长（无标点可依）才硬切。
"""
from __future__ import annotations

SENTENCE_ENDERS = "。！？!?；;…"


def split_sentences(text: str) -> list[str]:
    """断句：把文本切成句子列表（句号等标点归前句）。"""
    if not text:
        return []
    sentences: list[str] = []
    current: list[str] = []
    for ch in text:
        current.append(ch)
        if ch in SENTENCE_ENDERS:
            sentences.append("".join(current))
            current = []
    if current:
        sentences.append("".join(current))
    return sentences


def split(text: str, max_length: int) -> list[str]:
    """把长文本按句子边界切成片段，每片长度尽量不超过 ``max_length``。"""
    if not text or not text.strip():
        return []
    if max_length <= 0 or len(text) <= max_length:
        return [text]

    result: list[str] = []
    current: list[str] = []

    def flush() -> None:
        if current:
            result.append("".join(current))
            current.clear()

    for sentence in split_sentences(text):
        if len(sentence) > max_length:
            flush()
            for i in range(0, len(sentence), max_length):
                result.append(sentence[i : i + max_length])
            continue
        if current and len("".join(current)) + len(sentence) > max_length:
            flush()
        current.append(sentence)
    flush()
    return result


__all__ = ["SENTENCE_ENDERS", "split", "split_sentences"]
