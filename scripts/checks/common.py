"""Small helpers shared by the checks. A check is a module with check() -> list of (file, line, reason)."""
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def tracked(*folders):
    """Paths (relative, with /) of the files git tracks, all of them or under the given folders."""
    out = subprocess.run(["git", "ls-files", "-z", "--", *folders], cwd=ROOT, capture_output=True, check=True).stdout
    return [p for p in out.decode("utf-8").split("\0") if p and (ROOT / p).is_file()]


def text(path):
    """The text of a file, or None when it is binary."""
    data = (ROOT / path).read_bytes()
    return None if b"\0" in data else data.decode("utf-8", errors="replace")


def lines(path):
    return enumerate((text(path) or "").split("\n"), 1)


def line_of(source, pos):
    return source.count("\n", 0, pos) + 1


def code_only(source):
    """Kotlin source with comments and the insides of strings blanked; same length and line numbers."""
    pattern = r'//[^\n]*|/\*.*?\*/|""".*?"""|"(?:\\.|[^"\\\n])*"|' + r"'(?:\\.|[^'\\\n])+'"

    def blank(m):
        s = m.group()
        inner = re.sub(r"[^\n]", " " if s[0] == "/" else "_", s)
        return inner if s[0] == "/" else s[0] + inner[1:-1] + s[-1]

    return re.sub(pattern, blank, source, flags=re.S)
