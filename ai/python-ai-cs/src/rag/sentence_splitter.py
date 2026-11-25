"""句子级切分器。

**为什么需要它**：分块器的基本承诺是「**不切开原子块**」——
段落、列表项、表格各自完整。但这条承诺有一个现实约束：
**单个段落本身就超过分块预算**（OCR 出来的长段落、政策原文的长条款）。

此时只有三条路：

1. 硬切（按字符数）—— 产出「块首以半句话开头」的碎片，
   正是要根治的**句子脱离**形态；
2. 整段独占一块 —— 突破分块上限，嵌入模型截断后半段信息丢失；
3. **按句子边界拆分** —— 句子是比段落更细的语义单元，
   拆完仍保证「每块从完整句子开始」。本模块实现这一条。

切分规则：

- 中文/英文句末标点（``。！？!?；;…``）之后断句，标点归前句；
- 贪心装填：句子按顺序装入当前片段，装不下才换新片段；
- **单句超长**时只能硬切（无标点可依）——这是唯一会切在句子中间的例外，
  触发条件是「一句话就超过分块预算」，实践中只出现在无标点的 OCR 噪声或超长 URL。

本模块是纯函数，无状态，可独立单测。
"""

from __future__ import annotations

SENTENCE_ENDERS = "。！？!?；;…"


def split_sentences(text: str) -> list[str]:
    """断句：把文本切成句子列表（标点归前句）。"""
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
    """把长文本按句子边界切成若干片段，每片长度不超过 ``max_length``（尽力保证）。

    返回片段列表（顺序不变，拼接后与原文一致）。
    """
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
            # 单句超长：只能硬切（唯一会切在句子中间的例外）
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
