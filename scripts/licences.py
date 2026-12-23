"""Lists every open-source part of the app and the server with its licence.

    gradle -p android -q :app:dependencies --configuration releaseRuntimeClasspath > deps.txt
    python scripts/licences.py deps.txt

Reads the .pom files Gradle has downloaded and the LICENSE files in Go's module cache. Writes
android/app/src/main/assets/licences.txt (shown in the app) and docs/DEPENDENCY_LICENSES.md.
Stops with an error when a part has no known licence, so nothing slips through unseen.
"""
import os
import re
import subprocess
import sys
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parent.parent
CACHE = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"
NAMES = [
    (r"apache", "Apache-2.0"), (r"agpl|affero", "AGPL-3.0"), (r"\bmit\b", "MIT"), (r"bsd.*3|3.*clause|new bsd|revised bsd", "BSD-3-Clause"),
    (r"bsd", "BSD"), (r"ml kit", "ML Kit Terms of Service"), (r"android software development kit", "Android SDK licence"), (r"cc0|public domain", "Public domain"),
    (r"mozilla|mpl", "MPL-2.0"), (r"eclipse|epl", "EPL"),
]
# Licences that the .pom does not name, checked by hand on the project's own page.
KNOWN = {"net.zetetic:sqlcipher-android": ("BSD-3-Clause", "https://www.zetetic.net/sqlcipher/license/")}


def text(node, tag):
    found = node.find("{*}" + tag)
    return found.text.strip() if found is not None and found.text else ""


def licence(group, name, version, depth=0):
    if f"{group}:{name}" in KNOWN:
        return KNOWN[f"{group}:{name}"]
    pom = next((CACHE / group / name / version).glob("*/*.pom"), None)
    if pom is None or depth > 5:
        return None
    root = ElementTree.parse(pom).getroot()
    for one in root.findall("{*}licenses/{*}license"):
        said = text(one, "name") + " " + text(one, "url")
        for pattern, short in NAMES:
            if re.search(pattern, said, re.I):
                return short, text(one, "url")
        return said, text(one, "url")
    up = root.find("{*}parent")
    return licence(text(up, "groupId"), text(up, "artifactId"), text(up, "version"), depth + 1) if up is not None else None


def app(listing):
    parts = set()
    for line in Path(listing).read_text(encoding="utf-8").splitlines():
        m = re.search(r"--- ([\w.\-]+):([\w.\-]+)(?::([\w.\-]+))?(?: -> ([\w.\-]+))?(?: \([*c]\))?$", line)
        if m and (m[4] or m[3]) and not line.rstrip().endswith("(c)"):
            parts.add((m[1], m[2], m[4] or m[3]))
    return sorted(parts)


def server():
    out = subprocess.run(["go", "list", "-deps", "-f", "{{with .Module}}{{.Path}} {{.Version}} {{.Dir}}{{end}}", "."], cwd=ROOT / "server", capture_output=True, text=True, encoding="utf-8", check=True).stdout
    rows = []
    for line in sorted(set(out.splitlines())):
        path, version, folder = line.split(" ", 2)
        if path == "relay" or not version:
            continue
        file = next((f for f in sorted(Path(folder).iterdir()) if re.match(r"(licen[sc]e|copying)", f.name, re.I)), None)
        body = file.read_text(encoding="utf-8", errors="replace") if file else ""
        short = "Apache-2.0" if "Apache License" in body else "MIT" if "Permission is hereby granted" in body else "ISC" if "Permission to use, copy" in body else "BSD-3-Clause" if "Redistribution and use" in body else None
        rows.append((path, version, short, body.strip()))
    return rows


def main():
    parts, missing = [], []
    for group, name, version in app(sys.argv[1]):
        found = licence(group, name, version)
        if found is None:
            missing.append(f"{group}:{name}:{version}")
        else:
            parts.append((group, name, version, *found))
    go = server()
    missing += [r[0] for r in go if not r[2]]
    if missing:
        sys.exit("No licence found for:\n" + "\n".join(missing))

    groups = {}
    for group, name, _, short, _ in parts:
        groups.setdefault(short, {}).setdefault(group, []).append(name)
    notes = (ROOT / "scripts/licence-notes.txt").read_text(encoding="utf-8").strip()
    lines = ["This app is free software under the GNU Affero General Public License, version 3. Whoever has the app may ask for its source code.", ""]
    for short in sorted(groups):
        lines += [short.upper(), ""] + [f"{g}: {', '.join(sorted(n))}" for g, n in sorted(groups[short].items())] + [""]
    out = ROOT / "android/app/src/main/assets/licences.txt"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text("\n".join(lines) + "\n" + notes + "\n", encoding="utf-8", newline="\n")

    def table(rows):
        return "\n".join("| " + " | ".join(r) + " |" for r in rows)
    counts = {}
    for *_, short, _ in parts:
        counts[short] = counts.get(short, 0) + 1
    doc = (ROOT / "docs/DEPENDENCY_LICENSES.md")
    head = doc.read_text(encoding="utf-8").split("<!-- generated -->")[0] if doc.exists() else "# Dependency licences\n\n"
    doc.write_text(head + "<!-- generated -->\n## App: parts by licence\n\n" + table([("Licence", "Parts"), ("---", "---")] + [(k, str(v)) for k, v in sorted(counts.items())])
                   + "\n\n## App: every part in the release build\n\n" + table([("Part", "Version", "Licence"), ("---", "---", "---")] + [(f"{g}:{n}", v, s) for g, n, v, s, _ in parts])
                   + "\n\n## Server: every module in the program\n\n" + table([("Module", "Version", "Licence"), ("---", "---", "---")] + [r[:3] for r in go]) + "\n", encoding="utf-8", newline="\n")
    (ROOT / "server/licences.txt").write_text("\n\n".join(f"==== {p} {v} ====\n\n{b}" for p, v, _, b in go) + "\n", encoding="utf-8", newline="\n")
    print(f"{len(parts)} parts in the app, {len(go)} in the server: " + ", ".join(f"{k} {v}" for k, v in sorted(counts.items())))


main()
