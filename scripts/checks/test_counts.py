"""Test counts in the documents are produced by scripts/counts.py: a mark that says another number than the source fails.
Mend with: python3 scripts/counts.py --write"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import counts  # noqa: E402


def check():
    n = counts.count()
    found = [(rel, line, f"says {said} {kind} tests, the source has {n.get(kind)}: run python3 scripts/counts.py --write")
             for rel, line, kind, said in counts.marks() if n.get(kind) != said]
    if not any(True for _ in counts.marks()):
        found.append(("docs/TESTING_STRATEGY.md", 1, "no count mark anywhere: the counts would be typed by hand"))
    return found
