"""Every edge case in docs/audits/EDGES-*.md is closed by something that triggers it, or it counts as open.

Closed: the row names a test that exists, or a step on the virtual phone (module:step, scripts/device), or says why it cannot be triggered here
("PHONE: reason" for what only a real phone shows, "CANNOT: reason" for the rest). "Read in the code" closes nothing.
Fails when a row names a test that is gone, and when the numbers in docs/audits/EDGES.md are not the true ones.

python3 scripts/checks/edge_cases.py --write      writes the numbers
python3 scripts/checks/edge_cases.py --open GAMES lists what is still open there
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
LISTS = ROOT / "docs" / "audits"
TOTAL = LISTS / "EDGES.md"
ROW = re.compile(r"^\| (EDGES-([A-Z]+)\.md) \| ([^|]*) \| (\d+) \| (\d+) \|$", re.M)


def known():
    """Names of all tests (method, and class.method) and of all steps on the virtual phone."""
    one, full = set(), set()
    for p in ROOT.glob("android/**/src/**/*.kt"):
        text = p.read_text(encoding="utf-8", errors="replace")
        if "@Test" not in text:
            continue
        for name in re.findall(r"@Test\b(?:\([^)]*\))?[^\n]*?\s*(?:@\w+(?:\([^)]*\))?\s*)*fun (\w+)", text):
            one.add(name)
            full.add(f"{p.stem}.{name}")
    for p in ROOT.glob("cloud/test/*.test.ts"):
        for _, name in re.findall(r"\b(?:it|test)\(\s*([\"'`])((?:(?!\1).)+)\1", p.read_text(encoding="utf-8")):
            full.add(f"{p.name}: {name}")
    steps = set()
    for p in ROOT.glob("scripts/device/*.py"):
        for name in re.findall(r"^def (\w+)\(", p.read_text(encoding="utf-8"), re.M):
            steps.add(f"{p.stem}:{name}")
    return one, full, steps


def rows(path):
    """(line, section, cells) of every case in a list."""
    section, table = "", 0
    for i, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        if line.startswith("## "):
            section = line[3:].strip()
        if not line.startswith("|"):
            table = 0
            continue
        table += 1
        if table > 2:  # after the head and the line under it
            yield i, section, line


def closed(line, names):
    one, full, steps = names
    if re.search(r"\b(?:PHONE|CANNOT): [^|]{12,}", line):
        return True
    if any(w in one for w in re.findall(r"\b[a-z]\w{7,}\b", line)):
        return True
    if any(w in steps for w in re.findall(r"\b[a-z]\w*:[a-z]\w*\b", line)):
        return True
    return any(name in line for name in full if ": " in name)


def look():
    names = known()
    found, wrong = {}, []
    for path in sorted(LISTS.glob("EDGES-*.md")):
        area = path.stem[len("EDGES-"):]
        every = list(rows(path))
        left = [(i, s, line) for i, s, line in every if not closed(line, names)]
        found[area] = (len(every), left)
        for i, _, line in every:
            for cls, name in re.findall(r"\b([A-Z]\w+Test)\.([a-z]\w+)", line):
                if f"{cls}.{name}" not in names[1]:
                    wrong.append((f"docs/audits/{path.name}", i, f"names the test {cls}.{name}, which does not exist"))
            for at in re.finditer(r"\w+\.test\.ts: ", line):
                if not any(line.startswith(name, at.start()) for name in names[1]):
                    wrong.append((f"docs/audits/{path.name}", i, f"names a test of the service that does not exist: {line[at.start():at.start() + 90]}"))
    return found, wrong


def check():
    found, wrong = look()
    text = TOTAL.read_text(encoding="utf-8") if TOTAL.exists() else ""
    said = {m[2]: (int(m[4]), int(m[5])) for m in ROW.finditer(text)}
    for area, (n, left) in found.items():
        if said.get(area) != (n, len(left)):
            wrong.append(("docs/audits/EDGES.md", 1, f"{area}: {n} cases, {len(left)} open; it says {said.get(area)}: run python3 scripts/checks/edge_cases.py --write"))
    return wrong


def write():
    found, _ = look()
    text = TOTAL.read_text(encoding="utf-8")
    text = ROW.sub(lambda m: f"| {m[1]} | {m[3]} | {found[m[2]][0]} | {len(found[m[2]][1])} |" if m[2] in found else m[0], text)
    n, left = sum(v[0] for v in found.values()), sum(len(v[1]) for v in found.values())
    text = re.sub(r"\*\*\d+ cases, \d+ of them open\.\*\*", f"**{n} cases, {left} of them open.**", text)
    TOTAL.write_text(text, encoding="utf-8", newline="\n")
    print(f"{n} cases, {left} open")


if __name__ == "__main__":
    if "--write" in sys.argv:
        write()
    elif "--open" in sys.argv:
        area = sys.argv[sys.argv.index("--open") + 1]
        sys.stdout.reconfigure(encoding="utf-8")
        for i, section, line in look()[0][area][1]:
            print(f"{i} [{section[:30]}] {line[2:230]}")
    else:
        bad = check()
        for b in bad:
            print("FAIL", *b)
        sys.exit(1 if bad else 0)
