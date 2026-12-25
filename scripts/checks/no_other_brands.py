"""No text that people see names another messenger or a game that somebody owns. Research in docs/ may name them."""
import re

from common import line_of, text, tracked

NAMES = re.compile(r"\b(whatsapp|telegram|instagram|facebook|discord|wordle|uno|snapchat|viber|skype|tiktok|connect four|ludo king|wechat|imessage)\b", re.I)


def check():
    found = []
    for path in tracked("android/app/src/main", "site"):
        source = text(path)
        if source is None or not path.endswith((".kt", ".xml", ".html", ".js")):
            continue
        for m in re.finditer(r'"((?:\\.|[^"\\\n])*)"', source) if path.endswith(".kt") else re.finditer(r"(?s)(.+)", source):
            for w in NAMES.finditer(m.group(1)):
                found.append((path, line_of(source, m.start(1) + w.start()), f"names '{w.group()}'"))
    return found
