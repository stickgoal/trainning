"""政策文档分块服务。

**分块策略：语义边界组装（semantic-boundary assembly）**

核心思想：**先切到语义单元，再按预算拼装**，而不是先按字符数切开再祈祷切点合理。
具体分三步：

1. :mod:`src.rag.markdown_blocks` 把 Markdown 拆成**原子块**（标题 / 段落 / 列表项 / 表格 / 引用）；
   表格整块不拆，列表项携带祖先链与父块编号；
2. :mod:`src.rag.chunk_context` 为每个小节求解**上下文头**（标题面包屑 + 文档元信息 + 章节导语）；
3. 本模块把原子块按预算拼成最终分块，**不切开原子块**，并为列表项补回缺失的祖先标签。

**为什么必须这样做**——一次事故暴露了一整类「上下文段落脱离」：

- **标题脱离**：原先按字符数切，「1.3 车载嵌入式开发」小节被拦腰切断，
  含标题不含正文的那块精排得分 ``-4.61`` 被阈值砍掉，答案只剩两个方向。
  改标题感知分块后同块得分 ``+4.22``，相差 8.8 分。
- **列表层级脱离**：递归切分会把 ``- 师资：`` 下的子项**拍平**并切断，
  子项与父标签分处两块，「王老师（资深车载测试）」失去「师资」这一归属信息。
- **表格脱离**：表格被拦腰切开时后半段失去表头，数据行读不出列名。
- **句子脱离**：段落被从中间截断，块首以半句话开头。
- **枚举总-分脱离**：总述（「现有三大方向」）与三个分项分处不同块，
  召回分项却不知共有几项。
- **元数据脱离**：版本与生效日期只存在于 front-matter，正文检索不到。

**上下文的注入方式**：上下文必须出现在**正文文本**里，而不是 metadata——
嵌入模型与 cross-encoder 看到的都是正文，写进 metadata 对它们不可见。

**组装是单趟（single-pass）的**：每个原子块在加入当前分块的瞬间就被渲染，
渲染所需的信息（父块是否在本块内、祖先标签是否已补齐）只依赖**已处理过的块**，
因此不存在「先按旧状态渲染、再发现超预算」的错位——这正是上一版
「``- 师资：`` 重复出现、且被插到子项中间」缺陷的根因。

**关于「分块重叠」参数**：字符级重叠（``chunk_overlap``）已随本次改造移除。
它的存在前提是「按字符数切开」，块边界必然切在内容中间，需要用重叠把上下文粘回去；
而语义边界组装**从不切开原子块**，上下文连续性由「上下文头 + 祖先标签补齐」结构性保证，
再叠加重叠只会引入重复内容。
"""

from __future__ import annotations

from dataclasses import dataclass

from src.core.config import ChunkSettings
from src.rag.chunk_context import ChunkContext
from src.rag.markdown_blocks import Block, Kind, parse as parse_blocks
from src.rag.sentence_splitter import split as split_sentences


@dataclass(frozen=True)
class Chunk:
    """一个分块（文本 + 元数据）。

    text：分块正文（上下文头 + 空行 + 正文）
    metadata：来源元数据（docKey / title / category / version / effectiveDate / fileName /
    chunkIndex / chunkTotal）
    """

    text: str
    metadata: dict[str, str]


@dataclass(frozen=True)
class _Renderable:
    """可渲染单元。

    text：单元文本（列表项已带缩进与标记符）
    ancestors：该单元的祖先链（仅列表项非空）
    sequence：该单元所属列表项的块编号（用于「父标签是否在块内」的判定）
    """

    text: str
    ancestors: tuple
    sequence: int | None


@dataclass(frozen=True)
class _RenderOutput:
    """渲染结果与其派生状态。

    text：渲染后的正文片段
    present_list_items：更新后的「本块内已出现的列表项编号」
    supplemented_ancestors：更新后的「本块内已补齐的祖先编号」
    """

    text: str
    present_list_items: frozenset[int]
    supplemented_ancestors: frozenset[int]


class PolicyChunkingService:
    """政策文档分块服务。"""

    def __init__(self, chunk_size: int, chunk_config: ChunkSettings) -> None:
        self.chunk_size = chunk_size
        self.config = chunk_config

    def split(self, policy_document) -> list[Chunk]:
        """将文档切分为带来源元数据的分块。"""
        content = policy_document.content
        if not content or not content.strip():
            return []

        blocks = parse_blocks(content)
        if not blocks:
            return []

        context = ChunkContext.build(blocks, policy_document, self.config)
        result: list[Chunk] = []

        for section in context.sections:
            header = context.header_of(section.path)
            # 文档元信息是「共享上下文」，只由文档首块承载，不广播到每个分块
            meta_line = (
                context.doc_meta
                if section.path == context.meta_section_path
                else None
            )
            result.extend(
                self._assemble_section(section, header, meta_line, policy_document)
            )

        # 回填分块序号与总数
        total = len(result)
        numbered: list[Chunk] = []
        for i, chunk in enumerate(result):
            metadata = dict(chunk.metadata)
            metadata["chunkIndex"] = str(i)
            metadata["chunkTotal"] = str(total)
            numbered.append(Chunk(text=chunk.text, metadata=metadata))
        return numbered

    def chunk_id(self, policy_document, index: int) -> str:
        """生成稳定的分块 ID：``docKey#序号``。

        稳定 ID 让重复入库可以覆盖同一记录，避免向量库中残留旧版本。
        """
        return f"{policy_document.doc_key}#{index}"

    # ---------- 内部方法 ----------

    def _assemble_section(
        self,
        section,
        header: str,
        meta_line: str | None,
        policy_document,
    ) -> list[Chunk]:
        """组装一个小节内的分块。

        逐个原子块尝试加入当前分块；加入后超预算则收束当前分块、另起一块。
        **原子块本身不被切开**——表格、列表项、段落各自完整；
        唯一例外是**单块本身超过预算**，此时按句子边界再切。

        header：该小节所有分块共用的上下文头（面包屑）
        meta_line：文档元信息行；非空时只写入**本小节的第一个分块**
        """
        limit = self.chunk_size
        segments: list[Chunk] = []

        # 当前分块的正文与状态
        body: list[str] = []
        # 本块内已出现的列表项块编号（判断父标签是否「已在块内」）
        present_list_items: set[int] = set()
        # 本块内已补齐过的祖先块编号（同一祖先只补一次）
        supplemented_ancestors: set[int] = set()
        # 文档元信息是否还未写入（只写进本小节产出的第一个分块）
        meta_pending = meta_line is not None

        for block in section.blocks:
            if block.kind == Kind.HEADING:
                # 标题本身不单独成块：它已作为面包屑进入上下文头
                continue
            for renderable in self._expand(block, limit):
                output = self._render(
                    renderable, present_list_items, supplemented_ancestors
                )

                # 当前分块实际使用的上下文头：首个分块额外承载文档元信息
                current_header = header + "\n" + meta_line if meta_pending else header

                if body and self._length_with_header(
                    current_header, len("\n".join(body)), output.text
                ) > limit:
                    # 超预算：收束当前分块，另起一块
                    segments.append(
                        self._to_segment(
                            self._chunk_text(current_header, "\n".join(body)),
                            policy_document,
                        )
                    )
                    body = []
                    present_list_items = set()
                    supplemented_ancestors = set()
                    # 元信息只属于本小节的首个分块，后续分块不再携带
                    meta_pending = False
                    # 换块后祖先补齐状态改变，需按新状态重新渲染
                    output = self._render(
                        renderable, present_list_items, supplemented_ancestors
                    )

                body.append(output.text)
                present_list_items = set(output.present_list_items)
                supplemented_ancestors = set(output.supplemented_ancestors)

        if body:
            current_header = header + "\n" + meta_line if meta_pending else header
            segments.append(
                self._to_segment(
                    self._chunk_text(current_header, "\n".join(body)), policy_document
                )
            )
        return segments

    def _expand(self, block: Block, limit: int) -> list[_Renderable]:
        """把原子块展开为一个或多个可渲染单元。

        绝大多数原子块只产出**一个**渲染单元（表格、列表项、普通段落）。
        只有当单元本身**超过分块预算**时，才进一步拆分——
        这是「不切开原子块」原则与「分块长度上限」之间的唯一让步点，
        且不同块型的拆法不同：

        - **表格**：按数据行切，每片**重复表头行**（否则后半张表读不出列名）；
        - **段落 / 列表项**：按句子边界切，块首仍是完整句子。
        """
        is_list_item = block.kind == Kind.LIST_ITEM
        text = (
            self._indent(block.level) + "- " + block.text
            if is_list_item
            else block.text
        )

        if len(text) <= limit:
            return [
                _Renderable(
                    text=text,
                    ancestors=block.ancestors,
                    sequence=block.sequence if is_list_item else None,
                )
            ]

        fragments = (
            self._split_table(text, limit)
            if block.kind == Kind.TABLE
            else split_sentences(text, limit)
        )
        result: list[_Renderable] = []
        for i, fragment in enumerate(fragments):
            # 只有首片携带列表项编号：它代表「父标签本身在块内」
            sequence = block.sequence if (is_list_item and i == 0) else None
            result.append(
                _Renderable(text=fragment, ancestors=block.ancestors, sequence=sequence)
            )
        return result

    def _split_table(self, table: str, limit: int) -> list[str]:
        """按数据行切分超长表格，每片重复表头。

        **为什么表头必须重复**：表格脱离的核心症状是「后半张表失去列名，
        数据行读不出含义」。若只是把表切开而不重复表头，等于没修——
        第二片的数据行仍然是无主的数字。

        表格前两行是表头与分隔行（``|---|``），它们构成「列名定义」，
        必须随每片一起出现。
        """
        lines = table.split("\n")
        if len(lines) <= 2:
            # 只有表头与分隔行，没有数据行可切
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

    def _render(
        self,
        renderable: _Renderable,
        present_list_items: set[int],
        supplemented_ancestors: set[int],
    ) -> _RenderOutput:
        """渲染一个单元为分块正文。

        列表项会补回**缺失的祖先标签**（如「师资：」）：
        当子项与父标签被切到不同块时，块首补一行父标签，
        读者仍能知道这些条目属于哪个维度。

        判定依据是**父块的编号**而非文本——父块在本分块内则不补（它会自己渲染），
        父块不在本分块内才补。同一个祖先在本块内只补一次。

        本方法**不修改传入的状态**，返回新状态，由调用方决定是否采纳——
        这样「超预算需要换块重渲染」才不会留下半途修改过的状态。
        """
        present = set(present_list_items)
        supplemented = set(supplemented_ancestors)
        parts: list[str] = []

        if self.config.include_list_ancestors:
            for ancestor in renderable.ancestors:
                # 父块就在本分块内 → 父标签会自行渲染，无需补
                if ancestor.parent_sequence in present:
                    continue
                # 父块不在本分块内 → 补一行父标签；同一祖先只补一次
                if ancestor.parent_sequence in supplemented:
                    continue
                supplemented.add(ancestor.parent_sequence)
                parts.append(
                    self._indent(ancestor.depth) + "- " + ancestor.text + "\n"
                )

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
        """分块正文：上下文头 + 空行 + 正文。"""
        if not header:
            return body
        return header + "\n\n" + body

    @staticmethod
    def _length_with_header(header: str, current_body_length: int, next_text: str) -> int:
        """估算加入下一单元后的分块长度（含上下文头）。"""
        body_length = (
            current_body_length + 1 + len(next_text)
            if current_body_length > 0
            else len(next_text)
        )
        header_cost = len(header) + 2 if header else 0
        return header_cost + body_length

    @staticmethod
    def _indent(depth: int) -> str:
        """按缩进宽度生成缩进（每 2 空格一级）。"""
        return "  " * max(0, depth // 2)

    def _to_segment(self, text: str, policy_document) -> Chunk:
        """构造分块（含来源元数据）。"""
        return Chunk(text=text, metadata=self._metadata_of(policy_document))

    @staticmethod
    def _metadata_of(policy_document) -> dict[str, str]:
        """生成分块元数据（可选字段做空值保护，不写入 None）。

        ⚠️ 键名用**驼峰**（docKey / effectiveDate / fileName），
        与 Java 侧及 Redis 中的 JSON 文档字段名保持一致——
        这样 Python 版与 Java 版写入的向量库结构完全兼容，可共享同一份知识库。
        """
        metadata: dict[str, str] = {}
        # (元数据键名, 文档属性名)
        field_pairs = (
            ("docKey", "doc_key"),
            ("title", "title"),
            ("category", "category"),
            ("version", "version"),
            ("effectiveDate", "effective_date"),
            ("fileName", "file_name"),
        )
        for key, attr in field_pairs:
            value = getattr(policy_document, attr, None)
            if value is not None and str(value).strip():
                metadata[key] = str(value)
        return metadata


__all__ = ["Chunk", "PolicyChunkingService"]
