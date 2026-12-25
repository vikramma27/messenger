"""Every button does something.

The button parts are the functions of ui/Parts.kt that take an action (a parameter named on...), plus
clickable, combinedClickable and the Material buttons. In every call of one in android/app/src/main it
reports an action given as an empty lambda (nothing, or only a comment): as on... = {}, as a bare {}
argument, or as the lambda after the brackets when the last parameter is an action.
An action that is left out (a default of the part) is not reported, nor an empty tap on something
that has a long press (onLongClick).
"""
import re

from common import code_only, line_of, text, tracked

PARTS = "android/app/src/main/java/app/relay/ui/Parts.kt"
MATERIAL = ("clickable", "combinedClickable", "IconButton", "TextButton", "FloatingActionButton", "DropdownMenuItem")
EMPTY = re.compile(r"\{\s*(\w+(\s*,\s*\w+)*\s*->)?\s*\}")


def closing(src, start):
    """Position of the bracket that closes the one at start."""
    depth = 0
    for i in range(start, len(src)):
        depth += src[i] in "([{"
        depth -= src[i] in ")]}"
        if depth == 0:
            return i
    return len(src) - 1


def arguments(inside):
    depth, last, out = 0, 0, []
    for i, c in enumerate(inside):
        depth += c in "([{"
        depth -= c in ")]}"
        if c == "," and depth == 0:
            out.append(inside[last:i])
            last = i + 1
    return [a.strip() for a in out + [inside[last:]] if a.strip()]


def button_parts():
    """name -> True when the lambda after the brackets is its action."""
    parts = {name: True for name in MATERIAL}
    src = code_only(text(PARTS))
    for m in re.finditer(r"\b(?:fun|class)\s+(\w+)\s*\(", src):
        params = arguments(src[m.end():closing(src, m.end() - 1)])
        names = [re.search(r"(\w+)\s*:", p) for p in params]
        names = [n[1] for n in names if n]
        if any(re.match(r"on[A-Z]", n) for n in names):
            parts[m[1]] = bool(re.match(r"on[A-Z]", names[-1]))
    return parts


# Parts inside a picture that only shows what comes next; the picture takes no touch and is hidden from screen readers.
DRAWN = {("android/app/src/main/java/app/relay/ui/OnboardingStage.kt", "Chip"): "private fun Landing("}


def check():
    parts = button_parts()
    call = re.compile(r"(?<!fun )(?<!class )\b(" + "|".join(parts) + r")\b\s*(?=[({])")
    found = []
    for path in tracked("android/app/src/main"):
        if not path.endswith(".kt"):
            continue
        src = code_only(text(path))
        for m in call.finditer(src):
            pos, empty = m.end(), False
            if src[pos] == "(":
                end = closing(src, pos)
                for a in arguments(src[pos + 1:end]):
                    named = re.match(r"(on[A-Z]\w*)\s*=\s*", a)
                    empty |= bool(EMPTY.fullmatch(a[named.end():] if named else a))
                pos = end + 1
            after = re.compile(r"\s*(?=\{)").match(src, pos)
            if after and parts[m[1]] and EMPTY.match(src, after.end()):
                empty = True
            if m[1] == "combinedClickable" and "onLongClick" in src[m.end():pos]:
                empty = False  # the long press is its action
            if empty and (path, m[1]) in DRAWN and DRAWN[(path, m[1])] in src[max(0, m.start() - 4000):m.start()]:
                empty = False
            if empty:
                found.append((path, line_of(src, m.start()), f"{m[1]} with an empty action"))
    return found
