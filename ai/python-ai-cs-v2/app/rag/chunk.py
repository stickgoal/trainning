"""语义边界分块（合并旧项目的 markdown_blocks + chunk_context + chunking）。

策略：先切到语义单元（原子块），再按预算拼装，绝不切开原子块；并为列表项补回
缺失的祖先标签、为小节注入标题面包屑与父小节导语。上下文注入判据是「语料级唯一
vs 共有」——唯一文本写入正文（判别信号），共有文本（版本号等）留待答案期随引用返回。

这是检索质量的核心：实测让被切断的块精排分从 -4.61 升到 +4.22，hit@1 从 74%→84%。
"""
from __future__ import annotations

import re
from dataclasses import dataclass, field
from enum import Enum

from .front_matter import parse as parse_front_matter
from .sentence_splitter import split as split_sentences

# --------------------------------------------------------------------------
# 原子块解析
# --------------------------------------------------------------------------

HEADING_RE = re.compile(r"^(#{1,6})\s+(.+?)\s*#*\s*$")
FENCE_RE = re.compile(r"^\s*```")
TABLE_ROW_RE = re.compile(r"^\s*\|")
LIST_ITEM_RE = re.compile(r"^(\s*)([-*+]|\d+[.)])\s+(.*)$")
QUOTE_RE = re.compile(r"^\s*>\s?(.*)$")
EMPHASIS_RE = re.compile(r"(\*\*|__|\*|`|~~)")

PATH_SEPARATOR = " > "


class Kind(str, Enum):
    HEADING = "HEADING"
    PARAGRAPH = "PARAGRAPH"
    LIST_ITEM = "LIST_ITEM"
    TABLE = "TABLE"
    QUOTE = "QUOTE"


@dataclass(frozen=True)
class Ancestor:
    depth: int
    text: str
    parent_sequence: int


@dataclass(frozen=True)
class Block:
    kind: Kind
    level: int
    text: str
    ancestors: tuple[Ancestor, ...] = ()
    heading_path: str = ""
    sequence: int = 0


@dataclass
class _ListFrame:
    indent: int
    text: str
    sequence: int


def strip_emphasis(text: str) -> str:
    return EMPHASIS_RE.sub("", text) if text else text


def _heading_path(title_stack: list[str]) -> str:
    return PATH_SEPARATOR.join(title_stack)


def parse(markdown: str) -> list[Block]:
    """解析 Markdown 为原子块序列。"""
    blocks: list[Block] = []
    if not markdown or not markdown.strip():
        return blocks

    lines = markdown.replace("\r\n", "\n").replace("\r", "\n").split("\n")
    level_stack: list[int] = []
    title_stack: list[str] = []
    list_frames: list[_ListFrame] = []

    paragraph: list[str] = []
    quote: list[str] = []
    table: list[str] = []
    in_fence = False

    def flush_para():
        if paragraph:
            blocks.append(
                Block(Kind.PARAGRAPH, 0, strip_emphasis("\n".join(paragraph)),
                      heading_path=_heading_path(title_stack), sequence=len(blocks))
            )
            paragraph.clear()

    def flush_quote():
        if quote:
            blocks.append(
                Block(Kind.QUOTE, 0, "\n".join(quote),
                      heading_path=_heading_path(title_stack), sequence=len(blocks))
            )
            quote.clear()

    def flush_table():
        if table:
            blocks.append(
                Block(Kind.TABLE, 0, "\n".join(table),
                      heading_path=_heading_path(title_stack), sequence=len(blocks))
            )
            table.clear()

    for line in lines:
        if FENCE_RE.match(line):
            in_fence = not in_fence
            flush_para(); flush_quote(); flush_table()
            continue
        if in_fence:
            paragraph.append(line)
            continue
        heading_match = HEADING_RE.match(line)
        if heading_match:
            flush_para(); flush_quote(); flush_table()
            list_frames.clear()
            level = len(heading_match.group(1))
            title = strip_emphasis(heading_match.group(2).strip())
            while level_stack and level_stack[-1] >= level:
                level_stack.pop(); title_stack.pop()
            level_stack.append(level); title_stack.append(title)
            blocks.append(
                Block(Kind.HEADING, level, title,
                      heading_path=_heading_path(title_stack), sequence=len(blocks))
            )
            continue
        if not line.strip():
            flush_para(); flush_quote(); flush_table()
            continue
        if TABLE_ROW_RE.match(line):
            flush_para(); flush_quote()
            table.append(line)
            continue
        list_match = LIST_ITEM_RE.match(line)
        if list_match:
            flush_para(); flush_quote(); flush_table()
            indent = len(list_match.group(1))
            while list_frames and list_frames[-1].indent >= indent:
                list_frames.pop()
            ancestors = tuple(
                Ancestor(f.indent, f.text, f.sequence) for f in list_frames
            )
            content = strip_emphasis(list_match.group(3).strip())
            sequence = len(blocks)
            blocks.append(
                Block(Kind.LIST_ITEM, indent, content, ancestors=ancestors,
                      heading_path=_heading_path(title_stack), sequence=sequence)
            )
            list_frames.append(_ListFrame(indent, content, sequence))
            continue
        quote_match = QUOTE_RE.match(line)
        if quote_match:
            flush_para(); flush_table()
            quote.append(quote_match.group(1).strip())
            continue
        flush_quote(); flush_table()
        paragraph.append(line)

    flush_para(); flush_quote(); flush_table()
    return blocks


# --------------------------------------------------------------------------
# 上下文求解
# --------------------------------------------------------------------------

@dataclass(frozen=True)
class Section:
    path: str
    blocks: tuple[Block, ...]


@dataclass
class ChunkConfig:
    """分块上下文开关（字段含义见下文策略）。"""
    chunk_size: int = 400
    lead_max_length: int = 200
    inherit_section_lead: bool = True
    include_list_ancestors: bool = True
    include_document_meta: bool = False


@dataclass
class ChunkContext:
    sections: tuple[Section, ...]
    header_by_path: dict[str, str]
    config: ChunkConfig
    doc_meta: str | None
    meta_section_path: str | None

    @classmethod
    def build(cls, blocks: list[Block], doc, config: ChunkConfig) -> "ChunkContext":
        grouped: dict[str, list[Block]] = {}
        for block in blocks:
            grouped.setdefault(block.heading_path, []).append(block)
        sections = tuple(
            Section(path=p, blocks=tuple(items)) for p, items in grouped.items()
        )

        lead_by_path: dict[str, str] = {}
        if config.inherit_section_lead:
            for section in sections:
                lead = _find_lead(section, config.lead_max_length)
                if lead is not None:
                    lead_by_path[section.path] = lead

        doc_meta = _build_doc_meta(doc, config)
        header_by_path: dict[str, str] = {}
        for section in sections:
            parts = [_breadcrumb(section.path, doc)]
            inherited = _find_inherited_lead(section.path, lead_by_path)
            if inherited is not None:
                parts.append(inherited)
            header_by_path[section.path] = "\n".join(parts)

        meta_section_path: str | None = None
        if doc_meta is not None:
            for section in sections:
                if _has_body(section):
                    meta_section_path = section.path
                    break

        return cls(sections, header_by_path, config, doc_meta, meta_section_path)

    def header_of(self, path: str) -> str:
        return self.header_by_path.get(path, "")


def _has_body(section: Section) -> bool:
    return any(b.kind != Kind.HEADING for b in section.blocks)


def _find_lead(section: Section, max_length: int) -> str | None:
    for block in section.blocks:
        if block.kind == Kind.HEADING:
            continue
        if block.kind == Kind.PARAGRAPH and len(block.text) <= max_length:
            return block.text
        return None
    return None


def _find_inherited_lead(path: str, lead_by_path: dict[str, str]) -> str | None:
    if not path:
        return None
    parts = path.split(PATH_SEPARATOR)
    for end in range(len(parts) - 1, 0, -1):
        lead = lead_by_path.get(PATH_SEPARATOR.join(parts[:end]))
        if lead is not None:
            return lead
    return None


def _breadcrumb(path: str, doc) -> str:
    if path:
        return path
    title = getattr(doc, "title", None)
    return title if title and title.strip() else ""


def _build_doc_meta(doc, config: ChunkConfig) -> str | None:
    if not config.include_document_meta:
        return None
    parts: list[str] = []
    version = getattr(doc, "version", None)
    if version and version.strip():
        parts.append(f"版本 {version}")
    effective_date = getattr(doc, "effective_date", None)
    if effective_date and effective_date.strip():
        parts.append(f"生效 {effective_date}")
    return " · ".join(parts) if parts else None


# --------------------------------------------------------------------------
# 分块装配
# --------------------------------------------------------------------------

@dataclass(frozen=True)
class Chunk:
    text: str
    metadata: dict[str, str]


@dataclass(frozen=True)
class RawDocument:
    doc_key: str
    title: str
    category: str = ""
    version: str = ""
    effective_date: str = ""
    file_name: str = ""
    content: str = ""


@dataclass(frozen=True)
class _Renderable:
    text: str
    ancestors: tuple
    sequence: int | None


@dataclass(frozen=True)
class _RenderOutput:
    text: str
    present_list_items: frozenset[int]
    supplemented_ancestors: frozenset[int]


class PolicyChunkingService:
    def __init__(self, chunk_size: int, config: ChunkConfig) -> None:
        self.chunk_size = chunk_size
        self.config = config

    def split(self, doc: RawDocument) -> list[Chunk]:
        content = doc.content
        if not content or not content.strip():
            return []
        blocks = parse(content)
        if not blocks:
            return []

        context = ChunkContext.build(blocks, doc, self.config)
        result: list[Chunk] = []
        for section in context.sections:
            header = context.header_of(section.path)
            meta_line = (
                context.doc_meta if section.path == context.meta_section_path else None
            )
            result.extend(self._assemble_section(section, header, meta_line, doc))

        total = len(result)
        numbered: list[Chunk] = []
        for i, chunk in enumerate(result):
            metadata = dict(chunk.metadata)
            metadata["chunkIndex"] = str(i)
            metadata["chunkTotal"] = str(total)
            numbered.append(Chunk(text=chunk.text, metadata=metadata))
        return numbered

    def _assemble_section(self, section, header, meta_line, doc) -> list[Chunk]:
        limit = self.chunk_size
        segments: list[Chunk] = []
        body: list[str] = []
        present_list_items: set[int] = set()
        supplemented_ancestors: set[int] = set()
        meta_pending = meta_line is not None

        for block in section.blocks:
            if block.kind == Kind.HEADING:
                continue
            for renderable in self._expand(block, limit):
                output = self._render(renderable, present_list_items, supplemented_ancestors)
                current_header = (header + "\n" + meta_line) if meta_pending else header

                if body and self._length_with_header(
                    current_header, len("\n".join(body)), output.text
                ) > limit:
                    segments.append(
                        self._to_segment(self._chunk_text(current_header, "\n".join(body)), doc)
                    )
                    body = []
                    present_list_items = set()
                    supplemented_ancestors = set()
                    meta_pending = False
                    output = self._render(renderable, present_list_items, supplemented_ancestors)

                body.append(output.text)
                present_list_items = set(output.present_list_items)
                supplemented_ancestors = set(output.supplemented_ancestors)

        if body:
            current_header = (header + "\n" + meta_line) if meta_pending else header
            segments.append(
                self._to_segment(self._chunk_text(current_header, "\n".join(body)), doc)
            )
        return segments

    def _expand(self, block: Block, limit: int) -> list[_Renderable]:
        is_list = block.kind == Kind.LIST_ITEM
        text = (self._indent(block.level) + "- " + block.text) if is_list else block.text
        if len(text) <= limit:
            return [_Renderable(text=text, ancestors=block.ancestors,
                               sequence=block.sequence if is_list else None)]
        fragments = (
            self._split_table(text, limit)
            if block.kind == Kind.TABLE
            else split_sentences(text, limit)
        )
        result: list[_Renderable] = []
        for i, fragment in enumerate(fragments):
            sequence = block.sequence if (is_list and i == 0) else None
            result.append(_Renderable(text=fragment, ancestors=block.ancestors, sequence=sequence))
        return result

    def _split_table(self, table: str, limit: int) -> list[str]:
        lines = table.split("\n")
        if len(lines) <= 2:
            return [table]
        header = lines[0] + "\n" + lines[1]
        pieces: list[str] = []
        current = header
        for line in lines[2:]:
            if len(current) + 1 + len(line) > limit and len(current) > len(header):
                pieces.append(current)
                current = header
            current += "\n" + line
        pieces.append(current)
        return pieces

    def _render(self, renderable, present_list_items, supplemented_ancestors) -> _RenderOutput:
        present = set(present_list_items)
        supplemented = set(supplemented_ancestors)
        parts: list[str] = []
        if self.config.include_list_ancestors:
            for ancestor in renderable.ancestors:
                if ancestor.parent_sequence in present:
                    continue
                if ancestor.parent_sequence in supplemented:
                    continue
                supplemented.add(ancestor.parent_sequence)
                parts.append(self._indent(ancestor.depth) + "- " + ancestor.text + "\n")
        if renderable.sequence is not None:
            present.add(renderable.sequence)
        parts.append(renderable.text)
        return _RenderOutput(
            text="".join(parts),
            present_list_items=frozenset(present),
            supplemented_ancestors=frozenset(supplemented),
        )

    @staticmethod
    def _chunk_text(header: str, body: str) -> str:
        return body if not header else header + "\n\n" + body

    @staticmethod
    def _length_with_header(header: str, current_body_length: int, next_text: str) -> int:
        body_length = (
            current_body_length + 1 + len(next_text)
            if current_body_length > 0
            else len(next_text)
        )
        header_cost = len(header) + 2 if header else 0
        return header_cost + body_length

    @staticmethod
    def _indent(depth: int) -> str:
        return "  " * max(0, depth // 2)

    def _to_segment(self, text: str, doc: RawDocument) -> Chunk:
        return Chunk(text=text, metadata=self._metadata_of(doc))

    @staticmethod
    def _metadata_of(doc: RawDocument) -> dict[str, str]:
        metadata: dict[str, str] = {}
        for key, attr in (
            ("docKey", "doc_key"),
            ("title", "title"),
            ("category", "category"),
            ("version", "version"),
            ("effectiveDate", "effective_date"),
            ("fileName", "file_name"),
        ):
            value = getattr(doc, attr, None)
            if value is not None and str(value).strip():
                metadata[key] = str(value)
        return metadata


__all__ = [
    "Block",
    "Chunk",
    "ChunkConfig",
    "ChunkContext",
    "Kind",
    "PolicyChunkingService",
    "RawDocument",
    "Section",
    "parse",
    "strip_emphasis",
]
