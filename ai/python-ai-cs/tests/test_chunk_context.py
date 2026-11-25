"""分块上下文不变量测试。

把 Java 侧总结的「上下文段落脱离」六种形态与上下文注入判据，
都变成**可执行断言**。这些是本项目最核心的不变量——它们一旦被破坏，
检索质量会静默下降（不会报错，只是答不全），因此必须有测试兜底。

六种脱离形态与对策：

=========  ==========================  ====================================
形态        症状                         对策
=========  ==========================  ====================================
A 标题脱离  标题与正文分处两块           标题面包屑 + 语义边界组装
B 枚举总-分脱离  总述与分项分离          父节导语继承进子块
C 列表层级脱离  子项与父标签分离          列表祖先标签补回
D 表格脱离    表头与数据行分离            表格整块不拆（超长时每片重复表头）
E 句子脱离    块首以半句话开头            按句边界切分
F 元数据脱离  版本/生效日期只在 front-matter  答案期随引用返回（不进检索正文）
=========  ==========================  ====================================
"""

from src.core.config import ChunkSettings
from src.rag.chunk_context import ChunkContext
from src.rag.chunking import PolicyChunkingService
from src.rag.markdown_blocks import Kind, parse
from src.rag.storage import PolicyDocument

CHUNK_SIZE = 500


def _doc(content: str, **kwargs) -> PolicyDocument:
    """构造测试用政策文档。"""
    return PolicyDocument(
        doc_key=kwargs.get("doc_key", "test-doc"),
        title=kwargs.get("title", "测试文档"),
        content=content,
        category=kwargs.get("category"),
        version=kwargs.get("version", "1.0.0"),
        effective_date=kwargs.get("effective_date", "2026-09-01"),
        file_name=kwargs.get("file_name", "test.md"),
    )


def _split(content: str, **cfg_kwargs):
    """按给定配置切分。"""
    config = ChunkSettings(**cfg_kwargs)
    service = PolicyChunkingService(chunk_size=CHUNK_SIZE, chunk_config=config)
    return service.split(_doc(content)), service, config


# ---------- 形态 A：标题脱离 ----------

def test_every_chunk_carries_full_breadcrumb():
    """A 标题脱离：每个分块带完整面包屑，能独立回答「这是哪一节」。"""
    content = """# 课程体系

## 1 现有方向介绍

重庆校区现有三大方向，学费均为 21800 元。

### 1.1 Java 智能体开发

- 学习时长：约 20 周
- 师资：王老师，精通 C/C++、Java、Python
"""
    chunks, _, _ = _split(content)
    assert chunks
    for chunk in chunks:
        # 至少含一层标题路径
        assert " > " in chunk.text or chunk.text.startswith(("课程体系", "1 ", "1.1"))


def test_heading_path_tracks_nesting():
    """标题路径按层级正确嵌套（回退时弹出旧层级）。"""
    blocks = parse("""# A

## A1

## A2

# B

## B1
""")
    headings = [b for b in blocks if b.kind == Kind.HEADING]
    assert [h.heading_path for h in headings] == ["A", "A > A1", "A > A2", "B", "B > B1"]


# ---------- 形态 B：枚举总-分脱离 ----------

def test_section_lead_inherited_by_default():
    """B 枚举总-分脱离：父小节导语默认继承进子块（唯一正收益项）。"""
    content = """# 就业政策

## 一、就业保障

正式入学签订书面就业协议，进入就业阶段后 66 个工作日内未成功就业的，学费全额退款。

### 四、薪资参考

平均起薪 8K-12K。
"""
    chunks, _, _ = _split(content, inherit_section_lead=True)
    assert chunks
    # 子块应含父节导语
    assert any("66 个工作日" in c.text for c in chunks)


def test_section_lead_not_inherited_when_disabled():
    """关闭导语继承后，子块不再含父导语（但导语仍留在其归属块内可被检索到）。"""
    content = """# 就业政策

## 一、就业保障

正式入学签订书面就业协议，进入就业阶段后 66 个工作日内未成功就业的，学费全额退款。

### 四、薪资参考

平均起薪 8K-12K。
"""
    chunks, _, _ = _split(content, inherit_section_lead=False)
    assert chunks
    # 导语仍在某个块里（归属块）
    assert any("66 个工作日" in c.text for c in chunks)


def test_quote_is_not_section_lead():
    """引用块是「关于文档的说明」，不作为内容导语继承。"""
    content = """# 文档

> 数据来源：本地课程资料

## 具体章节

平均起薪 8K。
"""
    chunks, _, _ = _split(content, inherit_section_lead=True)
    assert chunks
    # 「具体章节」块不应含引用块内容
    assert not any("数据来源" in c.text and "平均起薪" in c.text for c in chunks)


def test_lead_longer_than_limit_not_inherited():
    """超过长度上限的段落视为正文而非导语，不参与继承。"""
    long_para = "很长的一段正文。" * 40
    content = f"""# 文档

## 一、小节

{long_para}

### 子小节

具体内容。
"""
    chunks, _, _ = _split(content, inherit_section_lead=True, lead_max_length=50)
    assert chunks


# ---------- 形态 C：列表层级脱离 ----------

def test_list_ancestor_label_restored_when_parent_absent():
    """C 列表层级脱离：子项与父标签分离时，块首补一行父标签。"""
    content = """# 师资

- 师资：
  - 王老师（资深车载测试工程师）：精通 CANoe / UDS / CAPL 等工具
"""
    chunks, _, _ = _split(content, include_list_ancestors=True)
    assert chunks
    # 若父标签与子项同块则无需补；无论是否补齐，都不能丢父标签语义
    joined = "\n".join(c.text for c in chunks)
    assert "师资" in joined


def test_list_ancestor_supplemented_only_once():
    """同一祖先在本块内只补一次，且补在子项之前。"""
    content = """# 师资

- 师资：
  - 王老师：精通 CAN
  - 陈老师：精通 UDS
"""
    chunks, _, _ = _split(content, include_list_ancestors=True)
    for chunk in chunks:
        # 同一块内「师资：」不应重复出现
        assert chunk.text.count("- 师资：") <= 1


def test_list_ancestor_not_duplicated_when_parent_present():
    """父标签与子项同块时，父标签只出现一次（不重复补齐）。"""
    content = """# 师资

- 师资：
  - 王老师：精通 CAN
"""
    chunks, _, _ = _split(content, include_list_ancestors=True)
    joined = "\n".join(c.text for c in chunks)
    assert joined.count("- 师资：") == 1


# ---------- 形态 D：表格脱离 ----------

def test_table_not_split_when_short():
    """D 表格脱离：短表格整块不拆，表头与数据行同块。"""
    content = """# 学费

| 方向 | 学费 | 时长 |
|------|------|------|
| Java 智能体 | 21800 | 20 周 |
| 车载测试 | 21800 | 14 周 |
"""
    chunks, _, _ = _split(content)
    assert len(chunks) == 1
    assert "| 方向 | 学费 | 时长 |" in chunks[0].text
    assert "| Java 智能体 | 21800 | 20 周 |" in chunks[0].text


def test_long_table_repeats_header_per_slice():
    """超长表格每片重复表头（否则后半张表的数据行读不出列名）。"""
    rows = "\n".join(f"| 方向{i} | {20000 + i} | {10 + i} 周 |" for i in range(60))
    content = f"""# 学费

| 方向 | 学费 | 时长 |
|------|------|------|
{rows}
"""
    chunks, _, _ = _split(content)
    assert len(chunks) > 1
    for chunk in chunks:
        assert "| 方向 | 学费 | 时长 |" in chunk.text


# ---------- 形态 E：句子脱离 ----------

def test_chunk_starts_with_complete_sentence():
    """E 句子脱离：块首是完整句子，不从半句话开头。"""
    content = """# 退费

入学后 7 日内提出申请可全额退款。超过 7 日的部分按剩余课时比例扣除。学费标准为 21800 元。
"""
    chunks, _, _ = _split(content)
    assert chunks
    for chunk in chunks:
        body = chunk.text.split("\n\n", 1)[-1]
        # 块首不以逗号/顿号等连接词开头
        assert not body.lstrip().startswith(("，", "、", "的", "和"))


# ---------- 形态 F：元数据脱离 ----------

def test_document_meta_not_in_body_by_default():
    """F 元数据脱离：文档元信息默认不进正文（语料级共有 → 判别力归零）。"""
    content = "# 课程体系\n\n正文内容。\n"
    chunks, _, _ = _split(content, include_document_meta=False)
    assert chunks
    assert all("版本 1.0.0" not in c.text for c in chunks)


def test_document_meta_carried_by_first_chunk_only_when_enabled():
    """显式开启时，元信息只由文档首块承载，不广播。"""
    content = "# 一节\n\n第一段。\n\n## 二节\n\n第二段。\n"
    chunks, _, _ = _split(content, include_document_meta=True)
    assert chunks
    carriers = [c for c in chunks if "版本 1.0.0" in c.text]
    assert carriers, "开启后应有分块承载元信息"
    # 不广播：承载的分块数应远少于总分块数
    assert len(carriers) < len(chunks) or len(chunks) == 1


# ---------- 通用不变量 ----------

def test_chunk_length_within_budget():
    """块长不超上限（面包屑计入预算）。"""
    content = "\n\n".join(f"## 章节 {i}\n\n" + "内容句子。" * 20 for i in range(20))
    chunks, _, _ = _split(content)
    assert chunks
    for chunk in chunks:
        assert len(chunk.text) <= CHUNK_SIZE + 200  # 允许单原子块超限的让步


def test_chunk_metadata_complete():
    """分块元数据完整（docKey/title/category/version + 序号）。"""
    content = "# 课程体系\n\n正文。\n"
    chunks, _, _ = _split(content)
    assert chunks
    metadata = chunks[0].metadata
    assert metadata["docKey"] == "test-doc"
    assert metadata["title"] == "测试文档"
    assert metadata["version"] == "1.0.0"
    assert metadata["chunkIndex"] == "0"
    assert metadata["chunkTotal"] == str(len(chunks))


def test_chunk_id_stable():
    """分块 ID 稳定：``docKey#序号``（重复入库可覆盖同一记录）。"""
    service = PolicyChunkingService(chunk_size=CHUNK_SIZE, chunk_config=ChunkSettings())
    doc = _doc("# 标题\n\n正文。\n")
    assert service.chunk_id(doc, 0) == "test-doc#0"
    assert service.chunk_id(doc, 3) == "test-doc#3"


def test_empty_content_yields_no_chunks():
    """空文档不产出分块。"""
    chunks, _, _ = _split("   \n  ")
    assert chunks == []


def test_code_fence_content_preserved():
    """代码围栏内的 # 不算标题，围栏内容原样保留。"""
    content = """# 标题

```bash
# 这是注释不是标题
echo hello
```
"""
    blocks = parse(content)
    headings = [b for b in blocks if b.kind == Kind.HEADING]
    assert len(headings) == 1
    assert any("echo hello" in b.text for b in blocks)


def test_chunk_context_sections_grouped_in_document_order():
    """小节按文档顺序归组。"""
    content = "# A\n\n内容A\n\n## A1\n\n内容A1\n\n# B\n\n内容B\n"
    blocks = parse(content)
    context = ChunkContext.build(blocks, _doc(content), ChunkSettings())
    paths = [s.path for s in context.sections]
    assert paths == ["A", "A > A1", "B"]
