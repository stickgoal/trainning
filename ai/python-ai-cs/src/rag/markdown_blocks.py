"""Markdown 原子块解析器。

**它解决什么问题**：把 Markdown 拆成**语义上不可再分**的最小单元，
让分块器不再按字符数硬切。

按字符数切分产生了一类系统性缺陷——**上下文段落脱离**：
- 列表子项与父级标签分离（「师资：」在一块，「王老师…」在另一块）；
- 表格的表头与数据行分离（后半张表失去列名，无法读懂）；
- 段落被拦腰截断（块首以半句话开头）；
- 枚举型小节的「总述句」与各分项分离（召回分项却不知共有几项）。

**本模块产出的原子块类型**：
- HEADING —— 标题（携带层级与标题路径）
- PARAGRAPH —— 段落（连续非空普通行）
- LIST_ITEM —— 列表项（**携带缩进层级与祖先链**）
- TABLE —— 表格（**整块不拆**，表头与数据行同块）
- QUOTE —— 引用块

**列表祖先链**是解决「列表层级脱离」的关键。原文

    - 师资：
      - 王老师（资深车载测试工程师）：精通 CANoe / UDS / CAPL 等工具

中「王老师」这一项的祖先链为 ``[师资：]``。分块器据此在块首补回父级标签，
即使「师资：」本身被切在上一块，下一块仍读得出这些条目属于哪个维度。

**为什么要给块编号（sequence）**：祖先链只带「深度 + 文本」不足以判断
「父标签是否就在当前分块里」——同一深度可能出现多个同名标签。
祖先链改为携带**父块的编号**后，分块器可以精确判断：
父块在本块内 → 不重复渲染；父块在别的块 → 在块首补回。

解析规则：
- 标题需 ``#`` 后紧跟空格（避免把正文里的 ``#1`` 误判为标题）；
- 代码围栏（```）内的 ``#`` 不算标题，围栏内容原样保留；
- 表格 = 连续的管道行（含 ``|---|`` 分隔行），整块不可拆；
- 列表项的祖先链按缩进深度维护栈，缩进回退时栈同步回退；
- 强调标记（``**`` / ``__`` / ``*`` / `` ` `` / ``~~``）在文本中剥离，内容保留。
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from enum import Enum

HEADING_RE = re.compile(r"^(#{1,6})\s+(.+?)\s*#*\s*$")
FENCE_RE = re.compile(r"^\s*```")
TABLE_ROW_RE = re.compile(r"^\s*\|")
LIST_ITEM_RE = re.compile(r"^(\s*)([-*+]|\d+[.)])\s+(.*)$")
QUOTE_RE = re.compile(r"^\s*>\s?(.*)$")
EMPHASIS_RE = re.compile(r"(\*\*|__|\*|`|~~)")


class Kind(str, Enum):
    """原子块类型。"""

    HEADING = "HEADING"
    PARAGRAPH = "PARAGRAPH"
    LIST_ITEM = "LIST_ITEM"
    TABLE = "TABLE"
    QUOTE = "QUOTE"


@dataclass(frozen=True)
class Ancestor:
    """列表项的祖先标签。

    depth：祖先项的缩进宽度（用于还原层级）
    text：祖先项的标签文本（如「师资：」）
    parent_sequence：祖先项自身的块编号（用于判断祖先是否在本分块内）
    """

    depth: int
    text: str
    parent_sequence: int


@dataclass(frozen=True)
class Block:
    """一个原子块。

    kind：块类型
    level：HEADING 为标题层级(1-6)；LIST_ITEM 为缩进宽度；其余为 0
    text：块文本（已剥离强调标记，列表项不含行首标记符）
    ancestors：LIST_ITEM 的祖先链（由外到内）；其余为空
    heading_path：所属标题路径（如 ``1 现有方向介绍 > 1.3 车载嵌入式开发``）
    sequence：块在文档中的序号（从 0 开始，全文档唯一）
    """

    kind: Kind
    level: int
    text: str
    ancestors: tuple[Ancestor, ...] = ()
    heading_path: str = ""
    sequence: int = 0


@dataclass
class _ListFrame:
    """列表栈中的一帧：一个列表项及其身份。"""

    indent: int
    text: str
    sequence: int


def strip_emphasis(text: str) -> str:
    """剥离强调标记但保留内容。"""
    if not text:
        return text
    return EMPHASIS_RE.sub("", text)


def _heading_path(title_stack: list[str]) -> str:
    """标题栈拼成路径：``A > B > C``（由外到内）。

    ⚠️ 本实现用 list 模拟栈，**栈顶在尾部**（``append`` 压入、``pop`` 弹出），
    故直接 join 即为由外到内，无需反转。
    """
    return " > ".join(title_stack)


def _append_line(buffer: list[str], line: str) -> None:
    """向缓冲区追加一行（保留原始换行结构）。"""
    buffer.append(line)


def parse(markdown: str) -> list[Block]:
    """解析 Markdown 为原子块序列。"""
    blocks: list[Block] = []
    if not markdown or not markdown.strip():
        return blocks

    normalized = markdown.replace("\r\n", "\n").replace("\r", "\n")
    lines = normalized.split("\n")

    # 标题栈：level_stack[i] 对应路径的第 i 级
    level_stack: list[int] = []
    title_stack: list[str] = []
    # 列表栈：缩进宽度 -> 该项的标签文本与编号（作为后代的祖先）
    list_frames: list[_ListFrame] = []

    paragraph: list[str] = []
    quote: list[str] = []
    table: list[str] = []
    in_fence = False

    for line in lines:
        if FENCE_RE.match(line):
            # 代码围栏切换：先结算已积累的块
            in_fence = not in_fence
            _flush_paragraph(blocks, paragraph, _heading_path(title_stack))
            _flush_quote(blocks, quote, _heading_path(title_stack))
            _flush_table(blocks, table, _heading_path(title_stack))
            continue

        if in_fence:
            # 围栏内原样保留（当普通段落处理）
            _append_line(paragraph, line)
            continue

        heading_match = HEADING_RE.match(line)
        if heading_match:
            _flush_paragraph(blocks, paragraph, _heading_path(title_stack))
            _flush_quote(blocks, quote, _heading_path(title_stack))
            _flush_table(blocks, table, _heading_path(title_stack))
            list_frames.clear()

            level = len(heading_match.group(1))
            title = strip_emphasis(heading_match.group(2).strip())
            # 层级回退：弹出所有 >= 当前层级的标题
            while level_stack and level_stack[-1] >= level:
                level_stack.pop()
                title_stack.pop()
            level_stack.append(level)
            title_stack.append(title)
            blocks.append(
                Block(
                    kind=Kind.HEADING,
                    level=level,
                    text=title,
                    heading_path=_heading_path(title_stack),
                    sequence=len(blocks),
                )
            )
            continue

        if not line.strip():
            _flush_paragraph(blocks, paragraph, _heading_path(title_stack))
            _flush_quote(blocks, quote, _heading_path(title_stack))
            _flush_table(blocks, table, _heading_path(title_stack))
            continue

        if TABLE_ROW_RE.match(line):
            _flush_paragraph(blocks, paragraph, _heading_path(title_stack))
            _flush_quote(blocks, quote, _heading_path(title_stack))
            _append_line(table, line)
            continue

        list_match = LIST_ITEM_RE.match(line)
        if list_match:
            _flush_paragraph(blocks, paragraph, _heading_path(title_stack))
            _flush_quote(blocks, quote, _heading_path(title_stack))
            _flush_table(blocks, table, _heading_path(title_stack))

            indent = len(list_match.group(1))
            # 缩进回退：弹出所有 >= 当前缩进的列表项
            while list_frames and list_frames[-1].indent >= indent:
                list_frames.pop()
            ancestors = tuple(
                Ancestor(f.indent, f.text, f.sequence) for f in list_frames
            )
            content = strip_emphasis(list_match.group(3).strip())
            sequence = len(blocks)
            blocks.append(
                Block(
                    kind=Kind.LIST_ITEM,
                    level=indent,
                    text=content,
                    ancestors=ancestors,
                    heading_path=_heading_path(title_stack),
                    sequence=sequence,
                )
            )
            list_frames.append(_ListFrame(indent, content, sequence))
            continue

        quote_match = QUOTE_RE.match(line)
        if quote_match:
            _flush_paragraph(blocks, paragraph, _heading_path(title_stack))
            _flush_table(blocks, table, _heading_path(title_stack))
            _append_line(quote, quote_match.group(1).strip())
            continue

        _flush_quote(blocks, quote, _heading_path(title_stack))
        _flush_table(blocks, table, _heading_path(title_stack))
        _append_line(paragraph, line)

    _flush_paragraph(blocks, paragraph, _heading_path(title_stack))
    _flush_quote(blocks, quote, _heading_path(title_stack))
    _flush_table(blocks, table, _heading_path(title_stack))
    return blocks


def _flush_paragraph(blocks: list[Block], buffer: list[str], path: str) -> None:
    """结算段落缓冲。"""
    if not buffer:
        return
    blocks.append(
        Block(
            kind=Kind.PARAGRAPH,
            level=0,
            text=strip_emphasis("\n".join(buffer)),
            heading_path=path,
            sequence=len(blocks),
        )
    )
    buffer.clear()


def _flush_quote(blocks: list[Block], buffer: list[str], path: str) -> None:
    """结算引用块缓冲。"""
    if not buffer:
        return
    blocks.append(
        Block(
            kind=Kind.QUOTE,
            level=0,
            text="\n".join(buffer),
            heading_path=path,
            sequence=len(blocks),
        )
    )
    buffer.clear()


def _flush_table(blocks: list[Block], buffer: list[str], path: str) -> None:
    """结算表格缓冲（整块不拆）。"""
    if not buffer:
        return
    blocks.append(
        Block(
            kind=Kind.TABLE,
            level=0,
            text="\n".join(buffer),
            heading_path=path,
            sequence=len(blocks),
        )
    )
    buffer.clear()


__all__ = ["Ancestor", "Block", "Kind", "parse", "strip_emphasis"]
