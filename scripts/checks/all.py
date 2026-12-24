"""Runs every check of the rules. Exit code 1 when one fails.  python3 scripts/checks/all.py"""
import importlib
import sys
import traceback
from pathlib import Path

CHECKS = sorted(p.stem for p in Path(__file__).parent.glob("*.py") if p.stem not in ("all", "common"))


def main():
    failed = False
    for name in CHECKS:
        try:
            found = importlib.import_module(name).check()
        except Exception:  # a broken check must not stop the others
            traceback.print_exc()
            found = [(f"scripts/checks/{name}.py", 1, "the check itself broke")]
        label = name.replace("_", "-")
        for path, line, reason in found:
            print(f"FAIL {label}: {path}:{line} {reason}")
        if not found:
            print(f"ok {label}")
        failed |= bool(found)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
