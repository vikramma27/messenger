"""Each version of the phone's database has its description in the project (android/core/schemas). Without it two steps of the build write the
same file at the same moment, and now and then one of them reads it while it is empty; and no test could walk the way from that version."""
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CORE = ROOT / "android/core"


def check():
    found = []
    for path in sorted((CORE / "src/main/java").rglob("*.kt")):
        text = path.read_text(encoding="utf-8")
        for m in re.finditer(r"@Database\((.*?)\)\s*(?:@\w+[^\n]*\s*)*abstract class (\w+)", text, re.S):
            version = re.search(r"\bversion\s*=\s*(\d+)", m.group(1))
            line = text[: m.start()].count("\n") + 1
            for n in range(1, int(version.group(1)) + 1 if version else 1):
                file = next(iter((CORE / "schemas").glob(f"*.{m.group(2)}/{n}.json")), None)
                try:
                    good = file is not None and json.loads(file.read_text(encoding="utf-8"))["database"]["version"] == n
                except (ValueError, KeyError):
                    good = False
                if not good:
                    found.append((path.relative_to(ROOT).as_posix(), line, f"version {n} of {m.group(2)} has no description in android/core/schemas: take it from the artifact evidence-core of a run"))
    return found
