"""No function of the packed app needs more than 256 registers.  python3 scripts/packed.py DEXDUMP APK...
Above that the packing tool (R8 of AGP 9.5.3) once wrote a wrong instruction, Android refused the whole page of a game, and the app was gone as soon as it was opened. The tests
could not see it: they run before the packing. Whether Android takes every part, whatever the reason, is what the visit "examined:app" asks a phone."""
import hashlib
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

MOST = 256


def functions(text):
    """(registers, class, function) of everything dexdump lists."""
    kind = name = ""
    for line in text:
        if "Class descriptor" in line:
            kind = line.split("'")[1]
        elif line.startswith("      name          : "):
            name = line.split("'")[1]
        elif line.startswith("      registers     : "):
            yield int(re.search(r"\d+", line).group()), kind, name


def main(tool, apks):
    seen, all_of_them = set(), []
    with tempfile.TemporaryDirectory() as folder:
        for apk in apks:
            with zipfile.ZipFile(apk) as z:
                for n in (n for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n)):
                    code = z.read(n)
                    mark = hashlib.sha256(code).digest()
                    if mark in seen: # the same for every kind of processor
                        continue
                    seen.add(mark)
                    path = Path(folder, f"{len(seen)}.dex")
                    path.write_bytes(code)
                    with subprocess.Popen([tool, str(path)], stdout=subprocess.PIPE, text=True, encoding="utf-8", errors="replace") as p:
                        all_of_them += functions(p.stdout)
                    if p.returncode:
                        sys.exit(f"{tool} could not read {n} of {apk}")
    if not all_of_them:
        sys.exit("no function was found: is this a packed app?")
    all_of_them.sort(reverse=True)
    print(f"{len(all_of_them)} functions; the largest need " + ", ".join(f"{r} registers ({k}{n})" for r, k, n in all_of_them[:3]))
    large = [x for x in all_of_them if x[0] > MOST]
    for r, k, n in large:
        print(f"FAIL {k}{n} needs {r} registers, more than {MOST}: split it")
    return 1 if large else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1], sys.argv[2:]))
