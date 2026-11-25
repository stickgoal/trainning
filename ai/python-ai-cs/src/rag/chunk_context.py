"""分块上下文求解器。

**它解决什么问题**：一次事故暴露出的不是单点缺陷，而是一整类
**「上下文段落脱离」**——切分点落在语义中间，段落失去了它本该携带的上下文。
本模块把「一个分块应该带哪些上下文」显式化、可配置化，使同类缺陷一次解决。

**上下文的注入判据（体系化原则）**

上下文不是越多越好。每一段注入正文的文本都必须回答一个问题：
**它在这个语料里，是「唯一的」还是「共有的」？**

==================  ==========================  ==========================
性质                 含义                        承载方式
==================  ==========================  ==========================
**语料级唯一**       只在这一份文档里出现        **写入本分块正文**
                                                ——它是检索与精排需要的判别信号
                                                （父小节导语、标题面包屑）
**语料级共有**       在多份文档里完全相同        **不写进正文**；需要时在
                                                **答案期**随引用一起返回
                                                （版本号、生效日期）
==================  ==========================  ==========================

**为什么判据是「语料级唯一」而不是「对本分块是否有用」**——
这是本模块最核心的一条实测结论。判断一次注入是增益还是噪声，不能看
「这段文字读起来是否 helpful」，要看**它是否携带区分信息**：

- 父小节导语在**每份文档里各不相同**（各文档导语内容不同），广播进组内每个分块
  都是判别信号 → 实测 hit@1 **+3.23pp**、MRR 0.9409 → 0.9543，hit@5 保持 100%；
- 版本号在语料的 6 份政策文档里**完全相同**，无论广播还是挂首块都不携带区分信息
  → 实测 hit@5 **100% → 93.55%**、MRR 0.9409 → 0.9113。

**「共享上下文不广播」曾被误解为一条普适原则**。它其实只是
「语料级共有」的推论：一旦被复制的文本在语料里唯一（如各文档的导语），
复制就不是广播，而是把判别信号送到它该去的地方。

**本模块的四条上下文策略**：

1. **标题面包屑**（语料级唯一，始终开启）：治「标题脱离」——标题与正文分处两块。
   面包屑是每个分块独有的定位信息，写进正文正是精排需要的信号。
2. **父小节导语**（语料级唯一，默认开启）：治「枚举总-分脱离」——总述与分项分离。
   对「四、薪资参考」这类**没有自有导语**的小节尤其关键：
   补上后「平均起薪」才与「就业/薪资」语境绑定（实测名次第 4 → 第 2）。
3. **列表祖先标签**（语料级唯一，默认开启）：治「列表层级脱离」。
   只在父标签**确实不在本分块内**时补一行，是「缺失信息回填」而非「信息复制」。
4. **文档元信息**（语料级共有，默认关闭）：治「元数据脱离」。
   它无法承载在正文里（广播则判别力归零，挂首块则与具体问题语义错位、
   最高精排分掉到 -1.53/-1.60 跌破无答案阈值 -1.5），
   正确的位置是**答案期随引用返回**。

**导语只从「段落型」小节继承**：引用块（``>``）在本项目里是
「关于文档的说明」（编制说明、免责、数据来源），而段落才是「关于内容的导语」。
这个区分让文档级引言不会被复制进每个分块。
"""

from __future__ import annotations

from dataclasses import dataclass

from src.core.config import ChunkSettings
from src.rag.markdown_blocks import Block, Kind

PATH_SEPARATOR = " > "


@dataclass(frozen=True)
class Section:
    """一个小节（按标题路径归组）。"""

    path: str
    blocks: tuple[Block, ...]


@dataclass
class ChunkContext:
    """上下文求解结果。"""

    sections: tuple[Section, ...]
    header_by_path: dict[str, str]
    config: ChunkSettings
    doc_meta: str | None
    meta_section_path: str | None

    @classmethod
    def build(cls, blocks: list[Block], doc, config: ChunkSettings) -> "ChunkContext":
        """求解上下文。

        blocks：原子块序列
        doc：文档（提供标题与元信息）
        config：分块上下文配置
        """
        # ① 按标题路径归组（保持文档顺序）
        grouped: dict[str, list[Block]] = {}
        for block in blocks:
            grouped.setdefault(block.heading_path, []).append(block)
        sections = tuple(
            Section(path=path, blocks=tuple(items)) for path, items in grouped.items()
        )

        # ② 找出每个小节的导语（仅段落型，且长度受限）
        lead_by_path: dict[str, str] = {}
        if config.inherit_section_lead:
            for section in sections:
                lead = _find_lead(section, config.lead_max_length)
                if lead is not None:
                    lead_by_path[section.path] = lead

        # ③ 组装每个小节的头部
        doc_meta = _build_doc_meta(doc, config)
        header_by_path: dict[str, str] = {}
        for section in sections:
            header_parts = [_breadcrumb(section.path, doc)]
            inherited = _find_inherited_lead(section.path, lead_by_path)
            if inherited is not None:
                header_parts.append(inherited)
            header_by_path[section.path] = "\n".join(header_parts)

        # ④ 文档元信息由「文档首块」承载——它是这段元信息语义上的归属块
        meta_section_path: str | None = None
        if doc_meta is not None:
            for section in sections:
                if _has_body(section):
                    meta_section_path = section.path
                    break

        return cls(
            sections=sections,
            header_by_path=header_by_path,
            config=config,
            doc_meta=doc_meta,
            meta_section_path=meta_section_path,
        )

    def header_of(self, path: str) -> str:
        """小节的上下文头（不含正文）。"""
        return self.header_by_path.get(path, "")


def _has_body(section: Section) -> bool:
    """小节是否有正文（标题不计入）。"""
    return any(b.kind != Kind.HEADING for b in section.blocks)


def _find_lead(section: Section, max_length: int) -> str | None:
    """找出小节的导语：首个块必须是段落，且长度在上限内。

    引用块不算导语——它是「关于文档的说明」，不是「关于内容的导语」。
    """
    for block in section.blocks:
        if block.kind == Kind.HEADING:
            continue
        if block.kind == Kind.PARAGRAPH and len(block.text) <= max_length:
            return block.text
        return None
    return None


def _find_inherited_lead(path: str, lead_by_path: dict[str, str]) -> str | None:
    """找出应被本小节继承的导语：取最近的、有导语的祖先小节。

    祖先路径按 ``" > "`` 逐级回退，例如 ``A > B > C`` 依次尝试 ``A > B``、``A``。
    """
    if not path:
        return None
    parts = path.split(PATH_SEPARATOR)
    # 从「祖父」开始向上找（parts[-1] 是自身，不含自身导语）
    for end in range(len(parts) - 1, 0, -1):
        candidate = PATH_SEPARATOR.join(parts[:end])
        lead = lead_by_path.get(candidate)
        if lead is not None:
            return lead
    return None


def _breadcrumb(path: str, doc) -> str:
    """面包屑：路径本身即为面包屑；无标题的文档用文档标题兜底。"""
    if path:
        return path
    title = getattr(doc, "title", None)
    return title if title and title.strip() else ""


def _build_doc_meta(doc, config: ChunkSettings) -> str | None:
    """文档元信息行：版本与生效日期。"""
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


__all__ = ["ChunkContext", "PATH_SEPARATOR", "Section"]
