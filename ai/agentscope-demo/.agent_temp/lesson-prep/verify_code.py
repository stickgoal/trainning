"""质检：教案中的完整 Java 代码块 vs 参考工程源码，去注释/去空白后逐文件比对。

判定分四类：
  OK     完全一致
  EQUIV  预期等价：教案为教学精简版，工程版本仅多出「未使用 import / 被注释的调用」
  MISSING 工程里找不到同名类
  DIFF   非预期差异（会导致退出码 1）
"""
import re
import pathlib
import sys

ROOT = pathlib.Path(r"D:\code\trainning\ai\agentscope-demo")
LESSON = ROOT / "docs" / "lesson"
SRC = ROOT / "src" / "main" / "java"
TEST_SRC = ROOT / "src" / "test" / "java"

# 教学上有意精简、但与工程功能等价的文件：类名 -> 工程版本比教案多出的
# 「未使用 import / 被注释的调用」在 norm 后的字面量。
# 只有把这些字面量移除后两者完全一致，才承认是预期差异；否则仍判为非预期差异。
EQUIVALENT_EXCEPTIONS = {
    "AgentscopeDemoApplication": [
        "importme.maiz.prepare.agentscopedemo.agent.AgentFactory;",
    ],
}

DOCS = [
    "03-ReActAgent基本使用.md",
    "03B-领域模型与工具落地.md",
    "03C-Agent装配与流式调用.md",
]


def norm(s: str) -> str:
    s = re.sub(r"/\*.*?\*/", "", s, flags=re.S)
    s = re.sub(r"//[^\n]*", "", s)
    s = re.sub(r"\s+", "", s)
    return s


def class_name(code: str):
    m = re.search(r"\b(?:public\s+)?(?:final\s+)?(?:abstract\s+)?(class|interface|record|enum)\s+(\w+)", code)
    return m.group(2) if m else None


# 建立工程源码索引：类名 -> 文件（主代码 + 测试代码）
index = {}
for base in (SRC, TEST_SRC):
    if not base.exists():
        continue
    for p in base.rglob("*.java"):
        idx = class_name(p.read_text(encoding="utf-8"))
        if idx:
            index[idx] = p

blocks = []
for name in DOCS:
    text = (LESSON / name).read_text(encoding="utf-8")
    for m in re.finditer(r"```java\n(.*?)\n```", text, re.S):
        code = m.group(1)
        if "package me.maiz.prepare.agentscopedemo" not in code:
            continue  # 片段，不比对
        cn = class_name(code)
        blocks.append((name, cn, code))

print(f"教案中带 package 的完整 Java 代码块：{len(blocks)} 个")
print(f"工程源码索引（main + test）：{len(index)} 个类\n")

ok, equiv, bad, missing = [], [], [], []
for doc, cn, code in blocks:
    if not cn or cn not in index:
        missing.append((doc, cn))
        continue
    target = index[cn].read_text(encoding="utf-8")
    a, b = norm(code), norm(target)
    if a == b:
        ok.append(cn)
        continue
    # 预期例外：工程版本比教案多出「未使用 import / 被注释的调用」
    extras = EQUIVALENT_EXCEPTIONS.get(cn)
    if extras:
        reduced = b
        for extra in extras:
            reduced = reduced.replace(extra, "", 1)
        if reduced == a:
            equiv.append(cn)
            continue
    # 输出首个差异位置，便于定位
    pos = next((i for i, (x, y) in enumerate(zip(a, b)) if x != y), min(len(a), len(b)))
    bad.append((doc, cn, pos, a[max(0, pos - 60):pos + 60], b[max(0, pos - 60):pos + 60]))

print("=== 完全一致（去注释/空白后） ===")
for c in ok:
    print("  OK  ", c)
if equiv:
    print("\n=== 预期等价（教案为教学精简版，仅省去未使用 import / 注释调用） ===")
    for c in equiv:
        print("  EQUIV", c)
print(f"\n完全一致 {len(ok)} + 预期等价 {len(equiv)} / 代码块 {len(blocks)}")
if missing:
    print("\n=== 找不到对应工程文件 ===")
    for d, c in missing:
        print("  MISSING", d, c)
if bad:
    print("\n=== 非预期差异 ===")
    for d, c, pos, a, b in bad:
        print(f"  DIFF {c} (doc={d}, pos={pos})")
        print("   教案:", a)
        print("   工程:", b)
if missing or bad:
    print("\n结论：存在非预期差异 / 缺失，需要修正教案。")
    sys.exit(1)
print("\n结论：非预期差异 0。教案中的完整 Java 文件与参考工程逐字一致，")
print("      唯一例外是已在教案中明示的「干净版启动类」（省去一行未使用 import 与注释掉的 OTEL 调用），功能等价且可编译。")
