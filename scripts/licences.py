"""Lists every open-source part of the app with its licence.

    python scripts/licences.py

Reads the exact list of parts (android/app/gradle.lockfile) and the .pom file of each: from what Gradle has downloaded, or else from
the places the parts come from. The job Lint runs it as well and fails when what is written here is not what it finds. Writes
android/app/src/main/assets/licences.txt (shown in the app) and docs/DEPENDENCY_LICENSES.md.
Stops with an error when a part has no known licence, so nothing slips through unseen.

The language models are not parts of the app: a person downloads them. Their licences stand apart from the engine's,
in the part "Models" of the document, made from the list in android/app/src/main/java/app/relay/ai/Brain.kt.
    python scripts/licences.py --models     only that part, without Gradle
Stops with an error when a model on the list is missing from scripts/licence-notes.txt (the text shown in the app).
"""
import os
import re
import sys
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from functools import cache
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parent.parent
CACHE = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"
PLACES = ("https://dl.google.com/dl/android/maven2/", "https://repo1.maven.org/maven2/", "https://build-artifacts.signal.org/libraries/maven/",
          "https://maven-central.storage-download.googleapis.com/maven2/")  # the last one: a copy of the second, which turns a busy test computer away at times
NAMES = [
    (r"general public licen[cs]e.*classpath", "GPL-2.0 with Classpath Exception"),
    (r"apache", "Apache-2.0"), (r"agpl|affero", "AGPL-3.0"), (r"\bmit\b", "MIT"), (r"bsd.*3|3.*clause|new bsd|revised bsd", "BSD-3-Clause"),
    (r"bsd", "BSD"), (r"ml kit", "ML Kit Terms of Service"), (r"android software development kit", "Android SDK licence"), (r"cc0|public domain", "Public domain"),
    (r"mozilla|mpl", "MPL-2.0"), (r"eclipse|epl", "EPL"),
]
# Licences that the .pom does not name, checked by hand on the project's own page.
KNOWN = {"net.zetetic:sqlcipher-android": ("BSD-3-Clause", "https://www.zetetic.net/sqlcipher/license/")}


# The stickers of others, for the document; the app shows the notices of scripts/licence-notes.txt.
PICTURES = """## Pictures of others

| Set | Where | Licence | Changed |
| --- | --- | --- | --- |
| Fluent Emoji, (c) Microsoft Corporation ([source](https://github.com/microsoft/fluentui-emoji)), 68 pictures | in the app, `assets/stickers/fluent` | MIT ([text](https://github.com/microsoft/fluentui-emoji/blob/main/LICENSE)) | smaller, as WebP |
| Animated Noto Emoji, (c) Google ([source](https://googlefonts.github.io/noto-emoji-animation)), 877 pictures | 109 in the app, `assets/stickers/noto`; the others as packs in `stickers/` of the website, when a person loads one | CC BY 4.0 ([text](https://creativecommons.org/licenses/by/4.0/)) | numbers rounded, names and formulas taken out; sent as a small WebP |
| Open Peeps by Pablo Stanley ([source](https://www.openpeeps.com)), the people of 96 stickers | in the app, `assets/stickers/f-*.txt` | CC0 1.0 ([text](https://creativecommons.org/publicdomain/zero/1.0/)); the outlines were read from react-peeps, (c) 2020-present Emre Çakır, MIT | put together anew, coloured, moving, with a white edge and words of our own |
| Open Doodles by Pablo Stanley ([source](https://www.opendoodles.com)), 32 stickers | in the app, `assets/stickers/f-go.txt`, `f-rest.txt` | CC0 1.0 ([text](https://creativecommons.org/publicdomain/zero/1.0/)) | colours, movement, a white edge and words of our own |

They are made by `free.py`, `moving.py` and `folk_make.py` in `scripts/stickers`. All licences allow commercial use and changes; the notices stand on the page "Licences" of the app. All other stickers are our own (`scripts/stickers`).

## The atlas of history

Coasts, lakes and rivers (`assets/atlas/land.bin`): Natural Earth ([source](https://www.naturalearthdata.com)), public domain, made simpler and smaller by `scripts/atlas/land.py`. Realms, ways of trade and the texts of the cards are our own; each card names the two works its facts were looked up in, and `scripts/checks/atlas_cards.py` checks the files.

"""


def text(node, tag):
    found = node.find("{*}" + tag)
    return found.text.strip() if found is not None and found.text else ""


@cache
def pom(group, name, version):
    """The description a part comes with, or None. Gradle clears away what it has read once, so it is often asked for again."""
    here = next((CACHE / group / name / version).glob("*/*.pom"), None)
    if here is not None:
        return here.read_bytes()
    for place in PLACES if group.startswith(("androidx", "com.google", "com.android")) else PLACES[1:] + PLACES[:1]:
        for go in range(3):
            try:
                with urllib.request.urlopen(f"{place}{group.replace('.', '/')}/{name}/{version}/{name}-{version}.pom", timeout=20) as r:
                    return r.read()
            except urllib.error.HTTPError as x:
                if x.code in (403, 404):
                    break
            except OSError:
                pass
            time.sleep(1 + go)
    return None


def licence(group, name, version, depth=0):
    if f"{group}:{name}" in KNOWN:
        return KNOWN[f"{group}:{name}"]
    said = pom(group, name, version) if depth <= 5 else None
    if said is None:
        return None
    root = ElementTree.fromstring(said)
    for one in root.findall("{*}licenses/{*}license"):
        said = text(one, "name") + " " + text(one, "url")
        for pattern, short in NAMES:
            if re.search(pattern, said, re.I):
                return short, text(one, "url")
        return said, text(one, "url")
    up = root.find("{*}parent")
    return licence(text(up, "groupId"), text(up, "artifactId"), text(up, "version"), depth + 1) if up is not None else None


BRAIN = ROOT / "android/app/src/main/java/app/relay/ai/Brain.kt"
MODEL = re.compile(r'Model\("([^"]+)", "([^"]+)", (?:"[^"]*"|[A-Z_]+), "(https://huggingface\.co/([^/]+)/([^/]+)/[^"]+)",\s*([\d_]+), "[0-9a-f]{64}", (\d+), [\d_]+(?:, (?:licence = )?"([^"]+)")?(?:, [^)]*)?\)')
MAKERS = {"Qwen": "Alibaba Cloud (Qwen team)", "Gemma": "Google DeepMind", "Whisper": "OpenAI"}
LICENCES = {"apache-2.0": ("Apache-2.0", "https://www.apache.org/licenses/LICENSE-2.0"), "mit": ("MIT", "https://opensource.org/license/mit")}


def models():
    """The models the app offers by name, with maker, size and licence."""
    found = []
    for m in MODEL.finditer(BRAIN.read_text(encoding="utf-8")):
        name, url, house, repo, size, lic = m[2], m[3], m[4], m[5], int(m[6].replace("_", "")), (m[8] or "apache-2.0")
        short, link = LICENCES.get(lic.lower(), (lic, ""))
        maker = next((v for k, v in MAKERS.items() if name.startswith(k)), "")
        found.append((name, maker, f"{size / 1e9:.2f} GB", f"[{house}/{repo}](https://huggingface.co/{house}/{repo})", f"[{short}]({link})" if link else short))
    if len(found) != len(re.findall(r'Model\("[^"]+", "', BRAIN.read_text(encoding="utf-8"))):
        sys.exit("A model in " + str(BRAIN) + " is written in a way this script does not read")
    if not found:
        sys.exit("No model found in " + str(BRAIN))
    notes = (ROOT / "scripts/licence-notes.txt").read_text(encoding="utf-8")
    lost = [f[0] for f in found if f[0] not in notes]
    if lost:
        sys.exit("The text in the app does not name: " + ", ".join(lost) + " (scripts/licence-notes.txt, LANGUAGE MODELS)")
    return found


def model_part():
    rows = [("Model", "Made by", "File", "Comes from", "Licence of the model"), ("---",) * 5] + models()
    return ("<!-- models -->\n## Models (apart from the engine)\n\nThe app contains no model. A person downloads one when they choose it, straight from Hugging Face, without an account. "
            "Each model stands under its own licence, which the list in the app names beside its size. The engine that runs them, LiteRT-LM "
            "(`com.google.ai.edge.litertlm:litertlm-android`), is a part of the app under the Apache License 2.0 and is listed below with the other parts. "
            "Gemini Nano is not downloaded by the app: on phones that have it, it belongs to Android (AICore) and is used through ML Kit "
            "(`com.google.mlkit:genai-prompt`) under the ML Kit Terms of Service.\n\n"
            + "\n".join("| " + " | ".join(r) + " |" for r in rows) + "\n\nFurther models that the app finds on the site's list show their licence "
            "as the site gives it; the list keeps only those that need no account.\n<!-- /models -->\n")


def with_models(head):
    part = model_part()
    if "<!-- models -->" in head:
        return re.sub(r"<!-- models -->.*?<!-- /models -->\n", lambda _: part, head, flags=re.S)
    return head.rstrip("\n") + "\n\n" + part + "\n"


def app():
    parts = set()
    for line in (ROOT / "android/app/gradle.lockfile").read_text(encoding="utf-8").splitlines():
        m = re.match(r"([\w.\-]+):([\w.\-]+):([\w.\-]+)=(.*)$", line)
        if m and "releaseRuntimeClasspath" in m[4].split(","):
            parts.add((m[1], m[2], m[3]))
    return sorted(parts | java_parts())


def java_parts():
    """The newer Java classes that the build puts into the app for older phones. The lock file does not name them."""
    names = (ROOT / "android/gradle/libs.versions.toml").read_text(encoding="utf-8")
    found = set()
    for key in re.findall(r"coreLibraryDesugaring\(libs\.([\w.]+)\)", (ROOT / "android/app/build.gradle.kts").read_text(encoding="utf-8")):
        m = re.search(r'^' + re.escape(key.replace(".", "-")) + r'\s*=\s*\{\s*module\s*=\s*"([^":]+):([^"]+)",\s*version\.ref\s*=\s*"([^"]+)"', names, re.M)
        v = m and re.search(r'^' + re.escape(m[3]) + r'\s*=\s*"([^"]+)"', names, re.M)
        if not v:
            sys.exit(f"libs.{key} goes into the app, and its version is not found in libs.versions.toml")
        found.add((m[1], m[2], v[1]))
    return found


def main():
    doc = ROOT / "docs/DEPENDENCY_LICENSES.md"
    if sys.argv[1:] == ["--models"]:
        head, _, rest = doc.read_text(encoding="utf-8").partition("<!-- generated -->")
        doc.write_text(with_models(head) + "<!-- generated -->" + rest, encoding="utf-8", newline="\n")
        print(f"{len(models())} models")
        return
    parts, missing, all_ = [], [], app()
    with ThreadPoolExecutor(12) as many:
        answers = list(many.map(lambda x: licence(*x), all_))
    for (group, name, version), found in zip(all_, answers):
        if found is None:
            missing.append(f"{group}:{name}:{version}")
        else:
            parts.append((group, name, version, *found))
    if missing:
        sys.exit("No licence found for:\n" + "\n".join(missing))

    groups = {}
    for group, name, _, short, _ in parts:
        groups.setdefault(short, {}).setdefault(group, []).append(name)
    notes = (ROOT / "scripts/licence-notes.txt").read_text(encoding="utf-8").split("== For the website only")[0].strip()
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
    head = with_models(doc.read_text(encoding="utf-8").split("<!-- generated -->")[0] if doc.exists() else "# Dependency licences\n\n")
    doc.write_text(head + "<!-- generated -->\n## App: parts by licence\n\n" + table([("Licence", "Parts"), ("---", "---")] + [(k, str(v)) for k, v in sorted(counts.items())])
                   + "\n\n## App: every part in the release build\n\n" + table([("Part", "Version", "Licence"), ("---", "---", "---")] + [(f"{g}:{n}", v, s) for g, n, v, s, _ in parts])
                   + "\n\n" + PICTURES + "## Service\n\nThe program on Cloudflare has no outside parts of its own; the packages in `cloud/package.json` are for building and testing only. " + (ROOT / "scripts/words/sources.md").read_text(encoding="utf-8"), encoding="utf-8", newline="\n")
    print(f"{len(parts)} parts in the app: " + ", ".join(f"{k} {v}" for k, v in sorted(counts.items())))


main()
