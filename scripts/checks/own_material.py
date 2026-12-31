"""Every sound, font and picture in the app and on the site has a known origin.

Looked at: tracked files of android/*/src/main/res and assets (not .xml) and the pictures and fonts of
site/. A file is accounted for when a script that makes such files names it, when
scripts/licence-notes.txt or docs/licences names the file, or through COVERED below.
"""
import re

from common import ROOT, text, tracked

# script -> (folder it writes to, how a file name is made from a name written in the script)
MADE_BY = {
    "scripts/sounds.py": ("android/app/src/main/res/raw/", r'^\s*"(\w+)":', ("{}.ogg",)),
    "scripts/voices.py": ("android/app/src/main/res/raw/", r'"(\w+)": \w+[,}]', ("v_{}.ogg", "r_{}.ogg")),
    "scripts/words/make.py": ("android/app/src/main/assets/", r"assets/(words)\.txt", ("{}.txt",)),
    "scripts/licences.py": ("android/app/src/main/assets/", r"(licences)\.txt", ("{}.txt",)),
}
# file -> words that must stand in scripts/licence-notes.txt for it
COVERED = {
    "android/app/src/main/res/font/anek_tamil.ttf": "The Anek Project Authors",
    "site/anek.woff2": "The Anek Project Authors",
    "site/icon.svg": "App icon",
    "site/card.png": "Screen pictures of the app",
}
# Stickers: the packs of our own are written by a script, the pictures of the free set have their notice.
STICKERS = {"fluent/": "Fluent Emoji: Copyright (c) Microsoft Corporation", "fluent.txt": "Fluent Emoji: Copyright (c) Microsoft Corporation", "noto": "Animated Noto Emoji: (c) Google"}
SITE_MEDIA = (".png", ".jpg", ".jpeg", ".webp", ".gif", ".avif", ".svg", ".ico", ".woff", ".woff2", ".ttf", ".otf",
              ".mp3", ".ogg", ".mp4", ".webm")


def check():
    made = set()
    for script, (folder, pattern, shapes) in MADE_BY.items():
        for name in re.findall(pattern, text(script), re.M):
            made.update(folder + shape.format(name) for shape in shapes)
    notes = text("scripts/licence-notes.txt")
    packs = "".join(text(p) or "" for p in tracked("scripts/stickers") if p.endswith(".py"))
    listed = notes + "".join(text(p) or "" for p in tracked("docs/licences"))
    found = []
    for path in tracked("android", "site"):
        app = re.match(r"android/[^/]+/src/main/(res|assets)/", path) and not path.endswith(".xml")
        if not app and not (path.startswith("site/") and path.lower().endswith(SITE_MEDIA)):
            continue
        shot = path.startswith("site/shots/") and "Screen pictures of the app" in notes  # pictures of our own screens
        if path.startswith("android/app/src/main/assets/stickers/"):
            name = path.split("/stickers/", 1)[1]
            words = next((w for start, w in STICKERS.items() if name.startswith(start)), None)
            if words in notes if words else name.endswith(".txt") and (name in ("own.txt", "folk.txt") or f'"{name[:-4]}"' in packs):
                continue
        if path in made or shot or path.rsplit("/", 1)[1] in listed or (path in COVERED and COVERED[path] in notes):
            continue
        found.append((path, 1, "no script makes it and no licence note names it"))
    return found
