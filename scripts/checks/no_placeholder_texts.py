"""No unfinished-work marks (Shared.TODO, the kind of a list, is none) or stand-in texts in what ships: android/*/src/main, cloud/src and site/.

"placeholder" as the name of a parameter, attribute or property (placeholder = ..., placeholder: ...,
.placeholder, ::placeholder) is a real part of a text field and is not reported.
"""
import re

from common import lines, tracked

MARKS = re.compile(
    r"(?<!Shared\.)\bTODO\b(?! = \d)|\bFIXME\b|\bXXX\b|NotImplementedError"
    r"|(?i:lorem ipsum|coming soon|not implemented|(?<![.:\-_])\bplaceholder\b(?!\s*[=:(.\-]))")


def check():
    return [(path, n, f"'{m.group()}'")
            for path in tracked("android", "cloud/src", "site")
            if re.match(r"android/[^/]+/src/main/|cloud/src/|site/", path)
            for n, line in lines(path)
            for m in [MARKS.search(line)] if m]
