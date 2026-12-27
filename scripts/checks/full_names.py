"""In a class with a property `app` or `android`, the full name app.relay.… or android.graphics.… of something is read as a part of that property and does not compile. An import does."""
import re

from common import lines, tracked

PACKAGES = "animation|app|content|database|graphics|hardware|location|media|net|os|provider|security|system|telecom|telephony|text|util|view|webkit|widget"
NAMES = {"app": re.compile(r"\bapp\.relay\.\w[\w.]*"), "android": re.compile(rf"\bandroid\.(?:{PACKAGES})\.\w[\w.]*")}
OWNS = {name: re.compile(rf"^(    (?:\w+ )*va[lr] {name}\b|(?:\w+ )*class \w+\(.*\bva[lr] {name}\b)") for name in NAMES}
TYPE = re.compile(r"(:|<|->|\b(is|as|as\?|import|package))\s*$")  # where only a type can stand, the name is read as it is meant


def check():
    found = []
    for path in tracked():
        if not path.endswith(".kt"):
            continue
        text = list(lines(path))
        for name, use in NAMES.items():
            if not any(OWNS[name].match(line) for _, line in text):
                continue
            for n, line in text:
                code = re.sub(r'"(?:[^"\\]|\\.)*"', lambda m: '"' + " " * (len(m[0]) - 2) + '"', line).split("//")[0]
                if code.lstrip().startswith(("*", "/*", "import ", "package ")):
                    continue
                for m in use.finditer(code):
                    before = code[: m.start()]
                    generic = before.count("<") > before.count(">") + before.count("->") and code[m.end() :].lstrip("?")[:1] in (">", ",")
                    if not TYPE.search(before) and not generic and not before.endswith("::") and code[m.start() - 1 : m.start()] not in (".",):
                        found.append((path, n, f"{m[0]} is read as a part of the property {name}: import it"))
    return found
