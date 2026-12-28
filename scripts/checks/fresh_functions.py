"""A page never hands a reference to a function of its own (::done) to a part of the page.

Kotlin holds two references to one local function for equal, also when they were made at different moments with different
values inside, so Compose keeps the first one, and a tap does what was right a while ago. A lambda, { done() }, is made anew.
Allowed is what is used up on the spot: .map(::part), .forEach(::drop), ?.let(::of).
"""
import re

from common import code_only, line_of, text, tracked

TOP = re.compile(r"^(?:@Composable\b[^\n]*\n(?:[^\S\n]*\n|//[^\n]*\n|@[^\n]*\n)*)?(?:(?:private|internal|public|inline) )*fun [^\n]*", re.M)
LOCAL = re.compile(r"^[^\S\n]+(?:suspend )?fun (?:<[^>]*> )?(\w+)\(|\{ fun (\w+)\(", re.M)


def check(folder="android/app/src/main"):
    found = []
    for path in tracked(folder):
        if not path.endswith(".kt"):
            continue
        src = code_only(text(path))
        tops = [m for m in TOP.finditer(src)]
        for i, m in enumerate(tops):
            if "@Composable" not in m.group(0):
                continue
            body = src[m.start():tops[i + 1].start() if i + 1 < len(tops) else len(src)]
            own = {a or b for a, b in LOCAL.findall(body)}
            for r in re.finditer(r"(?<![\w)\]?])::(\w+)\b(?!\.)", body):
                if r.group(1) in own and not re.search(r"\.\w+\($", body[:r.start()]):
                    found.append((path, line_of(src, m.start() + r.start()), f"::{r.group(1)} may stay as it was at first; write {{ {r.group(1)}(...) }}"))
    return found
