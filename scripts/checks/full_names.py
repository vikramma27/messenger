"""In a class with a property `app`, the full name app.relay.… of something is read as a part of that property and does not compile. An import does."""
import re

from common import lines, tracked

OWNS = re.compile(r"^(    (?:\w+ )*va[lr] app\b|(?:\w+ )*class \w+\(.*\bva[lr] app\b)")
USE = re.compile(r"\bapp\.relay\.\w[\w.]*")
TYPE = re.compile(r"(:|<|->|\b(is|as|as\?|import|package))\s*$")  # where only a type can stand, the name is read as it is meant


def check():
    found = []
    for path in tracked():
        if not path.endswith(".kt"):
            continue
        text = list(lines(path))
        first = next((n for n, line in text if OWNS.match(line)), None)
        if first is None:
            continue
        for n, line in text:
            code = re.sub(r'"(?:[^"\\]|\\.)*"', lambda m: '"' + " " * (len(m[0]) - 2) + '"', line).split("//")[0]
            if code.lstrip().startswith(("*", "/*", "import ", "package ")):
                continue
            for m in USE.finditer(code):
                before = code[: m.start()]
                generic = before.count("<") > before.count(">") + before.count("->") and code[m.end() :].lstrip("?")[:1] in (">", ",")
                if not TYPE.search(before) and not generic and not before.endswith("::") and code[m.start() - 1 : m.start()] not in (".",):
                    found.append((path, n, f"{m[0]} is read as a part of the property app: import it"))
    return found
