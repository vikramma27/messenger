"""Every sentence about encryption that people see was checked: it stands in encryption_claims.txt with what makes it true.

Looked at: the texts in the app's Kotlin code (not in comments) and the website. A sentence that nobody checked, and one in the
list that is shown nowhere any more, are both reported.
"""
import re
from pathlib import Path

from common import line_of, text, tracked

WORDS = re.compile(r"encrypt|end[- ]to[- ]end", re.I)
LIST = "scripts/checks/encryption_claims.txt"


def shown():
    for path in tracked("android/app/src/main/java"):
        if path.endswith(".kt"):
            source = re.sub(r"(?m)^\s*(//|\*|/\*).*$", "", text(path))
            for m in re.finditer(r'"((?:\\.|[^"\\\n])*)"', source):
                if WORDS.search(m.group(1)):
                    yield path, line_of(source, m.start()), m.group(1)
    for path in tracked("site"):
        if path.endswith(".html"):
            source = text(path)
            for m in re.finditer(r'content="([^"]*)"|>([^<>]+)<', source):
                s = (m.group(1) or m.group(2) or "").strip()
                if WORDS.search(s):
                    yield path, line_of(source, m.start()), s


def check():
    known = {}
    for n, line in enumerate(text(LIST).replace("\r", "").split("\n"), 1):
        if line and not line.startswith("#"):
            known[line.split(" | ")[0]] = n
    found, seen = [], set()
    for path, n, s in shown():
        seen.add(s)
        if s not in known:
            found.append((path, n, f"a sentence about encryption that is not in {Path(LIST).name}: {s[:90]}"))
    return found + [(LIST, n, "shown nowhere any more") for s, n in known.items() if s not in seen]
