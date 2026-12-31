"""Makes the packs of people and doodles for the app, and sheets to look at.

    python scripts/stickers/folk_make.py --source FOLDER --fonts FOLDER [--sheet out.png] [--times 0,.4] [--only f-tamil,...] [--write]

FOLDER of the drawings: see folk.py. The fonts are the same heavy cuts as for make.py; with only the variable files there, they are cut first.
Writes android/app/src/main/assets/stickers/f-*.txt and folk.txt. Needs PySide6, numpy and Pillow; opens no window.
"""
import argparse
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import draw  # noqa: E402
import make  # noqa: E402


def cuts(folder):
    """The heavy cuts of the variable fonts Anek<Script>.ttf, in both widths."""
    for script in ("Tamil", "Devanagari"):
        for wide in (100, 82):
            to = os.path.join(folder, f"Anek{script}-{wide}.ttf")
            if not os.path.exists(to):
                from fontTools.ttLib import TTFont
                from fontTools.varLib.instancer import instantiateVariableFont
                f = instantiateVariableFont(TTFont(os.path.join(folder, f"Anek{script}.ttf")), {"wght": 800, "wdth": wide})
                for n in f["name"].names:  # each cut under a name of its own, or the painter takes them for one
                    if n.nameID in (1, 4, 16):
                        n.string = f"Anek{script}{wide}"
                f.save(to)


def main():
    a = argparse.ArgumentParser()
    for n in ("--source", "--fonts"):
        a.add_argument(n, required=True)
    a.add_argument("--sheet")
    a.add_argument("--times", default="0")
    a.add_argument("--only", default="")
    a.add_argument("--side", type=int, default=240)
    a.add_argument("--cols", type=int, default=8)
    a.add_argument("--on", default="9FC3BC")
    a.add_argument("--write", action="store_true")
    x = a.parse_args()
    cuts(x.fonts)
    draw.FOLDERS.append(x.fonts)
    draw.qt()
    import cast
    import folk
    folk.SOURCE.append(x.source)
    import folk_packs  # noqa: F401
    ids = [s.id for s in cast.ALL]
    assert len(ids) == len(set(ids)), "one number twice"
    only = [w for w in x.only.split(",") if w]
    all_ = [make.fitted(s) for s in cast.ALL if not only or s.pack in only or s.id in only]
    print("lowest letters at 120 dp:", " ".join(f"{s.id}:{s.high * 120 / 512:.1f}" for s in sorted((s for s in all_ if s.high), key=lambda s: s.high)[:8]))
    low = [s.id for s in all_ if s.high and s.high < cast.LEAST]
    print("too small:", low)
    leap = {s.id: j for s in all_ if (j := make.jump(s)) > 32}
    print("jump:", leap)
    if x.sheet:
        for n, t in enumerate(x.times.split(",")):
            make.sheet(all_, x.cols, x.side, x.sheet.replace(".png", f"-{n}.png"), float(t), x.on)
    if x.write:
        assert not low and not leap and not only
        total, index = 0, []
        for pack in dict.fromkeys(s.pack for s in all_):
            lines = []
            for s in (s for s in all_ if s.pack == pack):
                lines.append("S\t" + s.id)
                index.append("\t".join(["S", s.id, s.pack, s.means, s.text, " ".join(s.faces), " ".join(s.find), str(round(s.secs * 1000)), f"{s.high * 120 / 512:.1f}" if s.high else "-"]))
                draw.lines_of(s.root, lines)
            f = os.path.join(make.OUT, pack + ".txt")
            with open(f, "w", encoding="utf-8", newline="\n") as o:
                o.write("\n".join(lines) + "\n")
            total += os.path.getsize(f)
        with open(os.path.join(make.OUT, "folk.txt"), "w", encoding="utf-8", newline="\n") as o:
            o.write("\n".join(index) + "\n")
        print(len(all_), "stickers,", total, "bytes")


if __name__ == "__main__":
    main()
