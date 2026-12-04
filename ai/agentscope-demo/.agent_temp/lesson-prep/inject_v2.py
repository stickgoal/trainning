"""把教案里的 @@FILE:<路径>@@ 占位符替换为源文件全文（fenced code block）。

用法：
  python inject_v2.py          # 注入
  python inject_v2.py --check  # 校验：注入后的代码块与源文件是否仍一致

路径相对工程根目录。注入是幂等的（占位符被替换后不会重复处理）。
"""
import re
import sys
import pathlib

ROOT = pathlib.Path(r"D:\code\trainning\ai\agentscope-demo")
V2 = ROOT / "docs" / "lesson-v2"

LANG = {
    ".java": "java", ".xml": "xml", ".yml": "yaml", ".yaml": "yaml",
    ".json": "json", ".md": "markdown", ".html": "html",
    ".py": "python", ".sql": "sql", ".txt": "text",
}
PAT = re.compile(r"@@FILE:([^@\s]+)@@")


def block_for(rel: str) -> str:
    src = ROOT / rel
    text = src.read_text(encoding="utf-8").rstrip("\n")
    lang = LANG.get(src.suffix, "text")
    fence = "````" if "```" in text else "```"
    return f"{fence}{lang}\n{text}\n{fence}"


def inject():
    total = 0
    for md in sorted(V2.glob("*.md")):
        text = md.read_text(encoding="utf-8")
        hits = PAT.findall(text)
        if not hits:
            continue
        for rel in hits:
            if not (ROOT / rel).exists():
                print("  缺少源文件:", rel)
                sys.exit(1)
        text = PAT.sub(lambda m: block_for(m.group(1)), text)
        md.write_text(text, encoding="utf-8")
        print(f"  {md.name}: 注入 {len(hits)} 个文件")
        total += len(hits)
    print(f"注入完成，共 {total} 个代码块")


def norm(s: str) -> str:
    s = re.sub(r"/\*.*?\*/", "", s, flags=re.S)
    s = re.sub(r"//[^\n]*", "", s)
    return re.sub(r"\s+", "", s)


# 教案中手写、但与源码功能等价的精简版：源码仅多出这些未使用 import / 注释调用
EQUIV = {
    "AgentscopeDemoApplication": ["importme.maiz.prepare.agentscopedemo.agent.AgentFactory;"],
}


def check():
    """把注入的代码块与源文件比对（按语言与首个有效行定位）。"""
    bad = 0
    checked = 0
    equiv = []
    for md in sorted(V2.glob("*.md")):
        text = md.read_text(encoding="utf-8")
        for m in re.finditer(r"`{3,4}(\w+)\n(.*?)\n`{3,4}", text, re.S):
            body = m.group(2)
            if "package me.maiz.prepare.agentscopedemo" not in body:
                continue
            cn = re.search(r"(?:class|interface|record|enum)\s+(\w+)", body)
            if not cn:
                continue
            name = cn.group(1)
            found = list((ROOT / "src").rglob(name + ".java"))
            if not found:
                print("  找不到源文件:", name, "in", md.name)
                bad += 1
                continue
            src = found[0].read_text(encoding="utf-8").strip()
            checked += 1
            if src == body.strip():
                continue
            a, b = norm(body), norm(src)
            if a == b:
                continue
            if name in EQUIV:
                reduced = b
                for extra in EQUIV[name]:
                    reduced = reduced.replace(extra, "", 1)
                if reduced == a:
                    equiv.append(name)
                    continue
            print("  与源文件不一致:", name, "in", md.name)
            bad += 1
    print(f"校验 {checked} 个完整 Java 代码块，预期等价 {len(equiv)} 个 {equiv}，不一致 {bad} 个")
    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    if "--check" in sys.argv:
        check()
    else:
        inject()
