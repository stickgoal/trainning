"""front-matter 解析器（Markdown 约定 ``---`` 包裹的 ``key: value`` 头部）。"""
from __future__ import annotations

from dataclasses import dataclass, field

DELIMITER = "---"


@dataclass(frozen=True)
class FrontMatter:
    attributes: dict[str, str] = field(default_factory=dict)
    body: str = ""

    def get(self, key: str) -> str | None:
        return self.attributes.get(key)


def _strip_quotes(value: str) -> str:
    if len(value) >= 2:
        first, last = value[0], value[-1]
        if (first == '"' and last == '"') or (first == "'" and last == "'"):
            return value[1:-1]
    return value


def parse(content: str) -> FrontMatter:
    if not content or not content.strip():
        return FrontMatter({}, "")

    normalized = content.replace("\r\n", "\n").replace("\r", "\n")
    if not normalized.startswith(DELIMITER):
        return FrontMatter({}, normalized)

    cursor = len(DELIMITER) + 1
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
        return FrontMatter({}, normalized)

    header = normalized[len(DELIMITER) + 1 : end]
    body = normalized[end + 1 :]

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


__all__ = ["DELIMITER", "FrontMatter", "parse"]
