"""front-matter 解析器。

支持的文档头部格式（Markdown 约定）：

    ---
    docKey: course-system
    title: 课程体系与班型介绍
    version: "1.0"
    ---
    正文从这里开始

解析规则：

1. 内容必须以 ``---`` 开头，否则视为无 front-matter（attributes 为空，body 为全文）
2. 属性区以第二个 ``---`` 行结束
3. 每行格式 ``key: value``，忽略空行与以 ``#`` 开头的注释行
4. value 两侧的成对单引号 / 双引号会被去除
"""

from __future__ import annotations

from dataclasses import dataclass, field

DELIMITER = "---"


@dataclass(frozen=True)
class FrontMatter:
    """解析结果：属性字典 + 正文。"""

    attributes: dict[str, str] = field(default_factory=dict)
    body: str = ""

    def get(self, key: str) -> str | None:
        """按 key 取属性值。"""
        return self.attributes.get(key)


def parse(content: str) -> FrontMatter:
    """解析 front-matter。"""
    if not content or not content.strip():
        return FrontMatter({}, "")

    normalized = content.replace("\r\n", "\n").replace("\r", "\n")
    if not normalized.startswith(DELIMITER):
        return FrontMatter({}, normalized)

    # 定位 front-matter 结束位置：第二个独立的 --- 行
    cursor = len(DELIMITER) + 1 if len(normalized) > len(DELIMITER) else len(normalized)
    end = -1
    while cursor < len(normalized):
        line_end = normalized.find("\n", cursor)
        if line_end < 0:
            line_end = len(normalized)
        line = normalized[cursor:line_end].strip()
        if line == DELIMITER:
            end = line_end
            break
        cursor = line_end + 1

    if end < 0:
        # 没有闭合的 ---，视为无 front-matter，避免吞掉正文
        return FrontMatter({}, normalized)

    header = normalized[len(DELIMITER) + 1 : end]
    body = normalized[end + 1 :] if end + 1 <= len(normalized) else ""

    attributes: dict[str, str] = {}
    for line in header.split("\n"):
        trimmed = line.strip()
        if not trimmed or trimmed.startswith("#"):
            continue
        colon = trimmed.find(":")
        if colon <= 0:
            continue
        key = trimmed[:colon].strip()
        value = _strip_quotes(trimmed[colon + 1 :].strip())
        if key:
            attributes[key] = value
    return FrontMatter(attributes, body)


def _strip_quotes(value: str) -> str:
    """去除成对引号包裹。"""
    if len(value) >= 2:
        first, last = value[0], value[-1]
        if (first == '"' and last == '"') or (first == "'" and last == "'"):
            return value[1:-1]
    return value


__all__ = ["DELIMITER", "FrontMatter", "parse"]
