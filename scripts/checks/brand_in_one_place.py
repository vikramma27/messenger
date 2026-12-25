"""The product name, application id and link scheme are written only in brand.properties.

The values are read from brand.properties, then searched (any letter case) in every tracked file of
android/, cloud/, site/ and scripts/. The builds need no literal copy: android/app/build.gradle.kts and
cloud/deploy.mjs read brand.properties, and scripts/site.py fills {{name}} and {{scheme}} into site/.
The Kotlin package app.relay is a neutral internal name and is none of these values.
"""
import re

from common import ROOT, lines, tracked

# Places that may hold a literal copy, each with the reason.
ALLOWED = {
    r"android/[^/]+/src/(test|androidTest)/": "tests pass their own sample values; nothing of them ships",
    r"cloud/test/": "tests give the service its NAME and SCHEME as sample values; nothing of them ships",
}


def check():
    brand = dict(l.split("=", 1) for _, l in lines("brand.properties") if "=" in l and not l.startswith("#"))
    values = {brand[k].strip().lower(): k for k in ("name", "id", "scheme")}
    wanted = re.compile("|".join(re.escape(v) for v in sorted(values, key=len, reverse=True)), re.I)
    found = []
    for path in tracked("android", "cloud", "site", "scripts"):
        if any(re.match(a, path) for a in ALLOWED):
            continue
        for n, line in lines(path):
            m = wanted.search(line)
            if m:
                found.append((path, n, f"literal '{m.group()}' (brand.properties {values[m.group().lower()]})"))
    return found
