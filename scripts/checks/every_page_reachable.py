"""Every declared page can be reached.

Pages are the members of "sealed interface Page" in ui/Nav.kt. A page counts as reached when Page.Name
is written somewhere in the app's code other than "entry<Page.Name>" (which only draws it) and
"is Page.Name" (which only asks about it): that is a call such as nav.go(Page.Name(...)). Each page
must also have its entry<Page.Name>, or going there would fail. This does not follow the calls further:
a page opened only from another unreachable page still counts.
"""
import re

from common import code_only, line_of, text, tracked

NAV = "android/app/src/main/java/app/relay/ui/Nav.kt"


def check():
    nav = code_only(text(NAV))
    body = re.search(r"sealed interface Page\b[^{]*\{(.*?)\n\}", nav, re.S)
    if not body:
        return [(NAV, 1, "sealed interface Page was not found")]
    pages = {m[1]: line_of(nav, body.start(1) + m.start())
             for m in re.finditer(r"\b(?:data )?(?:object|class) (\w+)", body[1])}
    code = "\n".join(code_only(text(p)) for p in tracked("android/app/src/main") if p.endswith(".kt"))
    found = []
    for name, line in pages.items():
        if not re.search(rf"(?<!entry<)(?<!is )\bPage\.{name}\b", code):
            found.append((NAV, line, f"Page.{name} is never opened"))
        if f"entry<Page.{name}>" not in code:
            found.append((NAV, line, f"Page.{name} has no entry<> that draws it"))
    return found
