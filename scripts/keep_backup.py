"""Puts a new locked backup of the service among the kept ones and lets go of those that are too old.

    python3 scripts/keep_backup.py NEW.json FOLDER

Used by the workflow Backup; FOLDER is the working copy of the private repository with the backups.
Exit code 0: kept. 3: kept, but the new one is much smaller than the last ones, so the service may have lost something:
then nothing old is deleted, and the workflow turns red after it has saved the new one. 1: not a locked backup, nothing changed.
Python standard library only.
"""
import json
import re
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

DAYS = 90
NAME = re.compile(r"backup-(\d{4}-\d{2}-\d{2}T\d{4})Z\.json")


def when(name):
    m = NAME.fullmatch(name)
    return datetime.strptime(m[1], "%Y-%m-%dT%H%M").replace(tzinfo=timezone.utc) if m else None


def keep(new, folder, now=None):
    """Returns (exit code, what was done, in words)."""
    now = now or datetime.now(timezone.utc)
    try:
        text = Path(new).read_text(encoding="utf-8")
        box = json.loads(text)
        made = datetime.fromisoformat(box["made"].replace("Z", "+00:00"))
        whole = sorted(box) == ["data", "iv", "key", "kind", "made", "v"] and box["kind"] == "relay-backup" and len(box["data"]) > 100
    except (OSError, ValueError, KeyError, TypeError, AttributeError):
        whole = False
    if not whole:
        return 1, "That is not a locked backup. Nothing was changed."
    folder = Path(folder)
    old = sorted((p for p in folder.iterdir() if when(p.name)), key=lambda p: when(p.name))
    last = max((p.stat().st_size for p in old[-7:]), default=0)
    (folder / f"backup-{made.astimezone(timezone.utc):%Y-%m-%dT%H%M}Z.json").write_text(text, encoding="utf-8", newline="\n")
    if len(text) * 2 < last:
        return 3, f"Kept, but it has {len(text)} bytes and one of the last seven had {last}. Has the service lost something? Nothing old was deleted."
    gone = [p for p in old if when(p.name) < now - timedelta(days=DAYS)]
    for p in gone:
        p.unlink()
    return 0, f"Kept, {len(text)} bytes. Older than {DAYS} days and deleted: {len(gone)}. There are {sum(1 for p in folder.iterdir() if when(p.name))} now."


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    code, said = keep(sys.argv[1], sys.argv[2])
    print(said)
    sys.exit(code)
