"""把教案里的占位符替换为源文件全文或差异（fenced code block）。

用法：
  python inject_v2.py          # 注入
  python inject_v2.py --check  # 校验：教案里的代码块与它的来源是否仍然一致

三种占位符（路径相对工程根目录）：
  @@FILE:<路径>@@   注入「当前工程」的文件全文。用于最终状态的代码。
  @@SNAP:<路径>@@   注入「step5 快照」的文件全文。用于 01~05 篇、MCP 改造之前的中间状态。
  @@DIFF:<路径>@@   注入「快照 → 当前工程」的 unified diff。用于展示某一篇改了什么。

为什么需要快照：06 篇（接入 MCP）改造了 AgentFactory / AppConfig / SubmitBidTools。
02、03 篇要教的是改造前的写法（先本地工具，再搬出去），所以它们不能读当前工程，
只能读 materials/step5-snapshot/——这是工程在 MCP 改造前的状态（提交 fcb96a6）。

注入是幂等的（占位符被替换后不会重复处理）。
"""
import difflib
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(r"D:\code\trainning\ai\agentscope-demo")
V2 = ROOT / "docs" / "lesson-v2"
SNAP = V2 / "materials" / "step5-snapshot"
SNAP_COMMIT = "fcb96a6"
# 快照文件在 git 仓库里的路径前缀（仓库根是 D:/code/trainning）
GIT_PREFIX = "ai/agentscope-demo/"

LANG = {
    ".java": "java", ".xml": "xml", ".yml": "yaml", ".yaml": "yaml",
    ".json": "json", ".md": "markdown", ".html": "html",
    ".py": "python", ".sql": "sql", ".txt": "text",
}
PAT = re.compile(r"@@(FILE|SNAP|DIFF):([^@\s]+)@@")


def text_of(path: pathlib.Path) -> str:
    # read_text 默认把 CRLF 归一成 LF，避免行尾差异污染比对
    return path.read_text(encoding="utf-8").rstrip("\n")


def fence_for(body: str, lang: str) -> str:
    fence = "````" if "```" in body else "```"
    return f"{fence}{lang}\n{body}\n{fence}"


def block_for(kind: str, rel: str):
    """返回 (代码块文本, 语言)。源文件缺失时返回 None 并打印原因。"""
    if kind == "FILE":
        src = ROOT / rel
        if not src.exists():
            return None
        return fence_for(text_of(src), LANG.get(src.suffix, "text")), LANG.get(src.suffix, "text")
    if kind == "SNAP":
        src = SNAP / rel
        if not src.exists():
            return None
        return fence_for(text_of(src), LANG.get(src.suffix, "text")), LANG.get(src.suffix, "text")
    if kind == "DIFF":
        a, b = SNAP / rel, ROOT / rel
        if not a.exists() or not b.exists():
            return None
        body = "".join(difflib.unified_diff(
            a.read_text(encoding="utf-8").splitlines(keepends=True),
            b.read_text(encoding="utf-8").splitlines(keepends=True),
            fromfile=f"a/{rel}", tofile=f"b/{rel}", n=2)).rstrip("\n")
        return fence_for(body, "diff"), "diff"
    return None


def inject():
    total = 0
    for md in sorted(V2.glob("*.md")):
        text = md.read_text(encoding="utf-8")
        hits = PAT.findall(text)
        if not hits:
            continue
        for kind, rel in hits:
            if block_for(kind, rel) is None:
                print("  缺少源文件:", kind, rel, "in", md.name)
                sys.exit(1)
        text = PAT.sub(lambda m: block_for(m.group(1), m.group(2))[0], text)
        md.write_text(text, encoding="utf-8")
        print(f"  {md.name}: 注入 {len(hits)} 个")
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

# 除 Java 外必须逐字出现在教案里的完整文件
EXACT_FILES = [
    "bidding-service/pom.xml",
    "bidding-service/src/main/resources/application.yml",
]

# Java 源码的搜索范围（类名 → 文件）
JAVA_ROOTS = {
    "当前工程": [ROOT / "src"],
    "bidding-service": [ROOT / "bidding-service" / "src"],
    "step5 快照": [SNAP],
}


def candidates(name: str):
    """按类名在三个来源里找同名 .java 文件，返回 [(来源, path)]。"""
    out = []
    for label, roots in JAVA_ROOTS.items():
        for r in roots:
            for p in r.rglob(name + ".java"):
                out.append((label, p))
    return out


def matches(body: str, src: str, name: str):
    """返回 None（不匹配）或 'exact' / 'norm' / 'equiv'。"""
    if body.strip() == src.strip():
        return "exact"
    if norm(body) == norm(src):
        return "norm"
    if name in EQUIV:
        reduced = norm(src)
        for extra in EQUIV[name]:
            reduced = reduced.replace(norm(extra), "", 1)
        if reduced == norm(body):
            return "equiv"
    return None


FENCE = re.compile(r"(`{3,4})(\w+)\n(.*?)\n\1", re.S)


def check():
    bad = 0
    checked = 0
    stat = {}
    docs = {md.name: md.read_text(encoding="utf-8") for md in sorted(V2.glob("*.md"))}

    # 1) 残留占位符
    for name, text in docs.items():
        if PAT.search(text):
            print("  残留未注入的占位符:", name)
            bad += 1

    # 2) Java 完整文件
    for name, text in docs.items():
        for m in FENCE.finditer(text):
            if m.group(2) != "java":
                continue
            body = m.group(3)
            if not re.search(r"^\s*package\s+[\w.]+\s*;", body, re.M):
                continue
            cn = re.search(r"(?:class|interface|record|enum)\s+(\w+)", body)
            if not cn:
                continue
            cls = cn.group(1)
            checked += 1
            hit = None
            for label, p in candidates(cls):
                how = matches(body, text_of(p), cls)
                if how:
                    hit = (label, p, how)
                    break
            if hit:
                key = f"{hit[0]}/{hit[2]}"
                stat[key] = stat.get(key, 0) + 1
            else:
                print(f"  与任何来源都不一致: {cls} in {name}")
                bad += 1

    # 3) 非 Java 的完整文件
    for rel in EXACT_FILES:
        want = text_of(ROOT / rel)
        lang = LANG.get(pathlib.Path(rel).suffix, "text")
        found = False
        for name, text in docs.items():
            for m in FENCE.finditer(text):
                if m.group(2) == lang and m.group(3).strip() == want.strip():
                    found = True
                    break
            if found:
                break
        if found:
            stat["完整文件/exact"] = stat.get("完整文件/exact", 0) + 1
            checked += 1
        else:
            print(f"  教案里找不到与工程一致的完整文件: {rel}")
            bad += 1

    # 4) DIFF 块：必须等于「快照 → 当前工程」重新算出来的结果
    diff_expected = {}
    for p in sorted(SNAP.rglob("*.java")):
        rel = p.relative_to(SNAP).as_posix()
        blk, _ = block_for("DIFF", rel)
        diff_expected[blk] = rel
    diff_seen = set()
    for name, text in docs.items():
        for m in FENCE.finditer(text):
            if m.group(2) != "diff":
                continue
            blk = fence_for(m.group(3).rstrip("\n"), "diff")
            if blk in diff_expected:
                diff_seen.add(diff_expected[blk])
                checked += 1
            else:
                print(f"  diff 块与「快照 → 当前工程」不一致: {name} L{text[:m.start()].count(chr(10)) + 1}")
                bad += 1
    for blk, rel in diff_expected.items():
        if rel not in diff_seen:
            print(f"  快照文件没有被任何 diff 块覆盖: {rel}")
            bad += 1

    print(f"校验 {checked} 个代码块，不一致 {bad} 个")
    print("  来源分布:", dict(sorted(stat.items())))
    print(f"  diff 覆盖: {sorted(diff_seen)}")

    # 5) 快照来源留痕：快照应等于提交 SNAP_COMMIT 里的同名文件
    try:
        for p in sorted(SNAP.rglob("*.java")):
            rel = p.relative_to(SNAP).as_posix()
            blob = subprocess.run(
                ["git", "show", f"{SNAP_COMMIT}:{GIT_PREFIX}{rel}"],
                cwd=ROOT, capture_output=True, check=True).stdout
            same = blob.decode("utf-8").replace("\r\n", "\n").rstrip("\n") == text_of(p)
            print(f"  快照 == 提交 {SNAP_COMMIT}: {rel} -> {same}")
            if not same:
                bad += 1
    except Exception as e:  # git 不可用时只提示，不算失败
        print("  跳过快照来源核对（git 不可用）:", e)

    sys.exit(1 if bad else 0)


if __name__ == "__main__":
    if "--check" in sys.argv:
        check()
    else:
        inject()
