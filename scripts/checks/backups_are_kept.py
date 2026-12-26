"""The tidying of the kept backups (scripts/keep_backup.py) deletes files, so every case is played in a folder of its own."""
import json
import sys
import tempfile
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from keep_backup import keep  # noqa: E402

NOW = datetime(2027, 4, 1, 2, 17, tzinfo=timezone.utc)


def box(made, size=5000, **more):
    return json.dumps({"kind": "relay-backup", "v": 1, "made": made, "key": "k", "iv": "i", "data": "x" * size, **more})


def played(new, there):
    with tempfile.TemporaryDirectory() as d:
        folder = Path(d, "kept")
        folder.mkdir()
        (folder / "README.md").write_text("words", encoding="utf-8")
        for name, size in there.items():
            (folder / name).write_text("y" * size, encoding="utf-8")
        f = Path(d, "new.json")
        f.write_text(new, encoding="utf-8")
        code, _ = keep(f, folder, NOW)
        names = sorted(p.name for p in folder.iterdir())
        return code, [n for n in names if n != "README.md"], "README.md" in names


TODAY, NEW = "2027-04-01T02:17:09.123Z", "backup-2027-04-01T0217Z.json"
YOUNG, EDGE, OLD = "backup-2027-03-31T0217Z.json", "backup-2027-01-01T0217Z.json", "backup-2027-01-01T0216Z.json"
CASES = [
    ("the first one", box(TODAY), {}, 0, [NEW]),
    ("one of exactly 90 days stays, one a minute older goes", box(TODAY), {OLD: 5000, EDGE: 5000, YOUNG: 5000}, 0, [EDGE, YOUNG, NEW]),
    ("after a long pause the new one stays", box(TODAY), {OLD: 5000}, 0, [NEW]),
    ("the same minute twice", box(TODAY), {NEW: 5000}, 0, [NEW]),
    ("much smaller: kept, nothing deleted, told", box(TODAY, 1000), {OLD: 5000, YOUNG: 5000}, 3, [OLD, YOUNG, NEW]),
    ("a little smaller is ordinary", box(TODAY, 3000), {YOUNG: 5000}, 0, [YOUNG, NEW]),
    ("not a backup", '{"error":"unauthorized"}', {OLD: 5000}, 1, [OLD]),
    ("cut off", box(TODAY)[:300], {OLD: 5000}, 1, [OLD]),
    ("something readable in it", box(TODAY, accounts=[]), {OLD: 5000}, 1, [OLD]),
    ("empty data", box(TODAY, 0), {OLD: 5000}, 1, [OLD]),
    ("another file is never touched", box(TODAY), {"backup-old.json": 10, "notes.txt": 10}, 0, [NEW, "backup-old.json", "notes.txt"]),
]


def check():
    found = []
    for name, new, there, code, left in CASES:
        got = played(new, there)
        if got != (code, sorted(left), True):
            found.append(("scripts/keep_backup.py", 1, f"{name}: {got} instead of {(code, sorted(left), True)}"))
    return found
