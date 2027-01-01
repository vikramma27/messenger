"""Are the website's pictures still pictures of today's app?

    python scripts/shots.py            lists every picture whose page was changed after the picture was taken; ends with 1 if there is one
    python scripts/shots.py --write COMMIT    after new pictures were put into site/shots: remembers what the pages looked like in the version they were taken from

An old picture shows people something the app no longer is. That happened once: the website kept a round race board for a day after the app had a square one.
A release that also renews the website asks here first.
"""
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SHOTS = ROOT / "site" / "shots"
MADE = ROOT / "scripts" / "shots.json"
APP = "android/app/src/main/java/app/relay/"
# What each picture shows. The colours and the small parts belong to all of them.
ALL = ["ui/Tokens.kt", "ui/Theme.kt"]
PAGES = {
    "chats": ["ui/ChatList.kt", "ui/Home.kt", "ui/Yarn.kt"],
    "talk": ["ui/Conversation.kt", "ui/Bubble.kt", "ui/Composer.kt", "ui/Strand.kt"],
    "call": ["calls/CallScreen.kt", "calls/Cords.kt"],
    "table": ["calls/TableRoom.kt", "calls/TableCall.kt", "games/Homeward.kt"],
    "homeward": ["games/Homeward.kt", "games/Stage.kt"],
    "beadfall": ["games/Beadfall.kt", "games/Stage.kt"],
    "shades": ["games/Shades.kt", "games/Stage.kt"],
    "hushword": ["games/FourWords.kt", "games/Stage.kt"],
    "rosewood": ["games/Rosewood.kt", "games/RosewoodArt.kt", "games/Stage.kt"],
    "hemline": ["games/Hemline.kt", "games/Stage.kt"],
    "twofold": ["games/Twofold.kt", "games/Cloths.kt", "games/Stage.kt"],
    "found": ["ui/Conversation.kt", "ui/Bubble.kt", "ui/Seek.kt"],
    "assistant": ["ui/AssistantTab.kt"],
    "later": ["ui/Waiting.kt"],
    "morning": ["ui/MorningPage.kt"],
    "invite": ["ui/People.kt", "ui/Codes.kt"],
    "countdown": ["worlds/Thread.kt", "worlds/ThreadForm.kt"],
    "sky": ["worlds/Gravity.kt", "worlds/GravityStage.kt"],
    "atlas": ["worlds/Atlas.kt", "worlds/AtlasWheel.kt"],
    "earth": ["worlds/AtlasGlobe.kt", "worlds/AtlasWheel.kt"],
}


def looks(path, commit=None):
    """The code of a page without its comments and spaces: a new remark does not make a picture old."""
    if commit:
        text = subprocess.run(["git", "show", f"{commit}:{APP}{path}"], cwd=ROOT, capture_output=True, check=True).stdout.decode("utf-8")
    else:
        text = (ROOT / APP / path).read_text(encoding="utf-8")
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    text = re.sub(r"(?m)(^|\s)//.*$", "", text)
    return hashlib.sha256(re.sub(r"\s+", "", text).encode()).hexdigest()[:16]


def picture(name):
    return hashlib.sha256((SHOTS / name).read_bytes()).hexdigest()[:16]


def now(commit=None):
    out = {}
    for name, pages in PAGES.items():
        files = [f"{name}.webp", f"{name}-dark.webp"]
        if (SHOTS / files[0]).exists():
            out[name] = {"pictures": {f: picture(f) for f in files}, "pages": {p: looks(p, commit) for p in ALL + pages}}
    return out


def main():
    here = now()
    used = set(re.findall(r"shots/([a-z]+)(?:-dark)?\.webp", (ROOT / "site/index.html").read_text(encoding="utf-8")))
    bad = [f"{n}: the website shows it, but it is not in the list of scripts/shots.py or not in site/shots" for n in sorted(used - set(here))]
    if "--write" in sys.argv:
        before = json.loads(MADE.read_text(encoding="utf-8")) if MADE.exists() else {}
        taken = now(sys.argv[sys.argv.index("--write") + 1])
        for name in taken:  # only a new picture is taken as new
            if name in before and before[name]["pictures"] == taken[name]["pictures"]:
                taken[name] = before[name]
        MADE.write_text(json.dumps(taken, indent=1, sort_keys=True) + "\n", encoding="utf-8", newline="\n")
    made = json.loads(MADE.read_text(encoding="utf-8")) if MADE.exists() else {}
    for name in sorted(used & set(here)):
        old = made.get(name)
        if not old or old["pictures"] != here[name]["pictures"]:
            bad.append(f"{name}: new pictures, not yet remembered (python scripts/shots.py --write COMMIT)")
            continue
        changed = [p for p, h in here[name]["pages"].items() if old["pages"].get(p) != h]
        if changed:
            bad.append(f"{name}: taken before {', '.join(changed)} changed")
    print("\n".join(bad) if bad else f"{len(used)} pictures show today's app")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
