"""The words of Hushword are what scripts/words/make.py makes of its sources, and every test in it holds for each of them: nobody has
written one in by hand. Mend with: python3 scripts/words/make.py"""
import sys

from common import ROOT

sys.path.insert(0, str(ROOT / "scripts/words"))
import make  # noqa: E402


def check():
    files, *_ = make.everything()
    return [(p.relative_to(ROOT).as_posix(), 1, "is not what scripts/words/make.py writes: run it") for p, text in files.items() if not p.exists() or p.read_text(encoding="utf-8") != text]
