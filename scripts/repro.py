"""Compares two builds of the app: the same source must give the same contents.

python3 scripts/repro.py FOLDER_A FOLDER_B
Each folder holds the .apk files of one build. Per app it compares every entry of the zip by SHA-256,
leaving out only the signature (META-INF/*.SF, *.RSA, *.EC, *.DSA, MANIFEST.MF, and the signing block,
which is not a zip entry). Prints each difference and exits 1 if there is one.
"""
import hashlib
import sys
import zipfile
from pathlib import Path

SIGNATURE = (".SF", ".RSA", ".EC", ".DSA")


def entries(apk: Path) -> dict:
    out = {}
    with zipfile.ZipFile(apk) as z:
        for i in z.infolist():
            n = i.filename
            if n.startswith("META-INF/") and (n.endswith(SIGNATURE) or n == "META-INF/MANIFEST.MF"):
                continue
            out[n] = hashlib.sha256(z.read(n)).hexdigest()
    return out


def main(a: str, b: str) -> int:
    apps_a = {p.name: p for p in Path(a).glob("*.apk")}
    apps_b = {p.name: p for p in Path(b).glob("*.apk")}
    if not apps_a or set(apps_a) != set(apps_b):
        print(f"FAIL the two builds have different apps: {sorted(apps_a)} and {sorted(apps_b)}")
        return 1
    bad = 0
    for name in sorted(apps_a):
        ea, eb = entries(apps_a[name]), entries(apps_b[name])
        diff = sorted(n for n in set(ea) | set(eb) if ea.get(n) != eb.get(n))
        for n in diff:
            what = "only in the first" if n not in eb else "only in the second" if n not in ea else "different"
            print(f"{name}: {n} {what}")
        print(f"{'same' if not diff else 'DIFFERENT'} {name}: {len(ea)} entries, {len(diff)} differ")
        bad += len(diff)
    return 1 if bad else 0


if __name__ == "__main__":
    if len(sys.argv) != 3:
        print(__doc__)
        sys.exit(2)
    sys.exit(main(sys.argv[1], sys.argv[2]))
