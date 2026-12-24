"""The numbers of tests that the documents give, counted from the source and never typed by hand.

python3 scripts/counts.py          prints the counts
python3 scripts/counts.py --write  puts them into every <!--n:KIND-->N<!--/n--> mark in docs/, README.md and cloud/README.md
The check scripts/checks/test_counts.py fails when a mark says another number than the source.
Counted: written tests, that is it(...)/test(...) in cloud/test/*.test.ts and @Test in the Android test folders.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MARK = re.compile(r"<!--n:(\w+)-->(\d+)<!--/n-->")
PLACES = ["README.md", "cloud/README.md", *[str(p.relative_to(ROOT)) for p in (ROOT / "docs").rglob("*.md")]]


def count() -> dict:
    def grep(globs, pattern):
        rx = re.compile(pattern, re.M)
        return sum(len(rx.findall(p.read_text(encoding="utf-8", errors="replace"))) for g in globs for p in ROOT.glob(g))
    service = grep(["cloud/test/*.test.ts"], r"^\s*(?:it|test)\(\s*[\"'`]")
    engine = grep(["android/core/src/test/**/*.kt"], r"@Test\b")
    app = grep(["android/app/src/test/**/*.kt"], r"@Test\b")
    return {"service": service, "engine": engine, "app": app, "all": service + engine + app}


def marks():
    for rel in PLACES:
        p = ROOT / rel
        if p.exists():
            text = p.read_text(encoding="utf-8")
            for m in MARK.finditer(text):
                yield rel, text.count("\n", 0, m.start()) + 1, m.group(1), int(m.group(2))


def write(n: dict) -> None:
    for rel in PLACES:
        p = ROOT / rel
        if not p.exists():
            continue
        text = p.read_text(encoding="utf-8")
        new = MARK.sub(lambda m: f"<!--n:{m.group(1)}-->{n.get(m.group(1), m.group(2))}<!--/n-->", text)
        if new != text:
            p.write_text(new, encoding="utf-8", newline="")
            print("wrote", rel)


if __name__ == "__main__":
    n = count()
    print(n)
    if "--write" in sys.argv:
        write(n)
