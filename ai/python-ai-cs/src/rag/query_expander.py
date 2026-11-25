"""查询扩展组件。

**要解决什么问题**：学员提问高度口语化（「7天内能退钱吗」「学费多少」），
与政策文档的书面表述（「入学后 7 日内提出申请可全额退款」）用词不同。
纯向量检索对这类「同义不同词」召回不稳——嵌入模型可能把两句话映射到相近但不够近的位置，
排在 top-5 之外。

**做法**：用 LLM 把原问题改写成若干个「政策检索式」的同义问法，
每个改写分别去召回，命中结果合并后交给精排排序。

**为什么不用框架自带的 ExpandingQueryTransformer**：
其默认提示词是英文的，且输出解析按行切分、对模型偶尔加序号/编号的输出不鲁棒。
本模块自带中文提示词与容错解析，行为可控可测。

---

## ⚠️ 消融实验必须关掉扩展

查询扩展要调 LLM 改写检索式，**每次采样不同**——实测**同一配置连跑两次，
hit@1 相差 2 条用例**（96.77% vs 90.32%）。在这种噪声上比较分块策略没有意义。

因此消融用 ``query_expansion_count=1`` 关掉扩展（不调 LLM，检索完全可复现），
把**分块策略**隔离成唯一变量。
"""

from __future__ import annotations

import re

import httpx

from src.core.config import HybridSettings, ModelSettings
from src.core.logging import get_logger

logger = get_logger("rag.queryexpander")

PROMPT_TEMPLATE = """你是政策检索助手。用户会提出关于培训机构的咨询问题，
你需要把它改写成 {n} 个不同表述的检索式，用于在政策文档中检索。

要求：
1. 改写后的检索式必须与原问题语义一致，只是换成政策文件里可能出现的书面表述；
2. 覆盖同义词、简称与口语表达（例如「退钱」→「退费退款」、「多少钱」→「学费标准 费用」）；
3. 每行一个检索式，不要编号、不要引号、不要任何解释性文字；
4. 不要回答问题本身，只输出检索式。

用户问题：{query}
"""

SYSTEM_PROMPT = "你是一个精准的检索改写器，只输出检索式，不做解释。"

# 行首编号：数字 + 点/顿号/右括号/斜杠，或项目符号
_LEADING_NUMBER_RE = re.compile(r"^(?:\d+\s*[.、,，)）:：/]\s*[、,，]?\s*|[-•*]\s*)")
# 成对引号包裹
_QUOTE_WRAP_RE = re.compile(r"^[“”\"'‘]+|[“”\"'‘]+$")
# 中文序号 ①-⑳
_CIRCLED_NUMBER_RE = re.compile(r"^[①-⑳]\s*")
# 模型有时附加「检索式1:」这类前缀
_PREFIX_RE = re.compile(r"^(?:检索式|查询|问题)\s*\d*\s*[:：]\s*")


class QueryExpander:
    """查询扩展组件。"""

    def __init__(self, chat_settings: ModelSettings, hybrid_config: HybridSettings) -> None:
        self.chat_settings = chat_settings
        self.config = hybrid_config

    def expand(self, query: str) -> list[str]:
        """生成改写后的检索式集合（含原问题，去重且保持顺序）。"""
        queries: list[str] = []
        if self.config.include_original_query and query and query.strip():
            queries.append(query.strip())

        expand_count = self.config.query_expansion_count
        if expand_count <= 1:
            return queries
        if not query or not query.strip():
            return queries

        try:
            import time

            start = time.time()
            prompt = PROMPT_TEMPLATE.format(n=expand_count - 1, query=query)
            raw = self._chat(prompt)
            cost = int((time.time() - start) * 1000)
            parsed = self.parse(raw)
            # 原问题在前，改写式在后：原问题召回失败时仍有兜底
            merged = list(dict.fromkeys(queries + parsed))
            logger.info("查询扩展: 耗时 %d ms / 改写 %d 条 / 合并后 %d 条", cost, len(parsed), len(merged))
            return merged
        except Exception as exc:
            # 扩展失败不应影响问答：退回只用原问题
            logger.warning("查询扩展失败，仅使用原问题检索: %s", exc)
            return queries

    def parse(self, raw: str) -> list[str]:
        """解析模型输出。

        容错处理：剔除空行、编号前缀（``1. `` / ``1、`` / ``- ``）、
        引号包裹与序号标记（``①``），避免模型偶尔不守格式时把噪声当检索式。
        """
        if not raw or not raw.strip():
            return []
        result: list[str] = []
        for line in raw.splitlines():
            cleaned = self._clean_line(line)
            if cleaned.strip():
                result.append(cleaned)
        return result

    def _clean_line(self, line: str) -> str:
        """清洗单行：去编号、去引号、去中文序号、去前缀。"""
        cleaned = line.strip()
        cleaned = _LEADING_NUMBER_RE.sub("", cleaned).strip()
        cleaned = _QUOTE_WRAP_RE.sub("", cleaned).strip()
        cleaned = _CIRCLED_NUMBER_RE.sub("", cleaned).strip()
        cleaned = _PREFIX_RE.sub("", cleaned).strip()
        return cleaned

    def _chat(self, prompt: str) -> str:
        """调用对话模型（一次性，非流式）。"""
        url = self.chat_settings.chat_base_url.rstrip("/") + "/chat/completions"
        payload = {
            "model": self.chat_settings.chat_model,
            "messages": [
                {"role": "system", "content": SYSTEM_PROMPT},
                {"role": "user", "content": prompt},
            ],
            "temperature": self.chat_settings.chat_temperature,
            "max_tokens": 512,
        }
        with httpx.Client(timeout=self.chat_settings.request_timeout) as client:
            response = client.post(
                url,
                headers={"Authorization": f"Bearer {self.chat_settings.chat_api_key}"},
                json=payload,
            )
            response.raise_for_status()
            data = response.json()

        choices = data.get("choices") or []
        if not choices:
            return ""
        message = choices[0].get("message") or {}
        # 部分推理模型会把内容放在 reasoning_content，content 为空
        return message.get("content") or message.get("reasoning_content") or ""


__all__ = ["PROMPT_TEMPLATE", "QueryExpander"]
