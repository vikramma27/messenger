"""Makes the file of our own stickers and sheets to look at.

    python scripts/stickers/make.py --fonts FOLDER [--sheet out.png] [--times 0,.3] [--only word,word]

Writes android/app/src/main/assets/stickers/PACK.txt. FOLDER holds the heavy cuts Anek<Script>-100.ttf and -82.ttf of the open Anek
fonts (fontTools: instantiateVariableFont with wght 800 and wdth 100 or 82). Needs PySide6; opens no window.
"""
import argparse
import importlib
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import draw  # noqa: E402

PARTS = ("packs_a", "packs_b", "packs_c", "packs_d")
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "..", "android", "app", "src", "main", "assets", "stickers")


def reach(root, times=24, side=512):
    """How far a sticker goes, on all its way: left, top, right, bottom, in its own points."""
    import numpy
    out = [1e9, 1e9, -1e9, -1e9]
    far = draw.G(root, at=(256, 256), k=.5)  # half as large: twice the room around it
    for i in range(times):
        q = draw.picture(far, i / times, side)
        a = numpy.frombuffer(q.constBits(), numpy.uint8).reshape(side, side, 4)[:, :, 3] > 40
        ys, xs = numpy.nonzero(a)
        out = [min(out[0], xs.min()), min(out[1], ys.min()), max(out[2], xs.max() + 1), max(out[3], ys.max() + 1)]
    return [(v / side * 512 - 256) * 2 + 256 for v in out]


def fitted(s):
    """The word below, the figure above it, and neither over the other nor over the edge, at any moment."""
    import cast
    floor, s.high, word = 508, None, None
    if s.cap:
        path, wide, tall, s.high = cast.laid(s.cap)
        grow = {"pop": 1.1, "beat": 1.06, "shake": 1.05}.get(s.cap.move, 1)
        half = (tall / 2 + cast.EDGE) * grow
        word = cast.written(s.cap, path, 508 - half)
        floor = 508 - 2 * half - cast.FREE
    l, t, r, b = reach(s.root)
    s.k = k = min(1.25, 498 / (r - l), (floor - 7) / (b - t))
    down = floor - (b - 256) * k - 256 if word else (512 - (t + b - 512) * k) / 2 - 256  # it stands right above its word
    s.root = draw.G(draw.G(s.root, at=(256, 256), x=-((l + r) / 2 - 256) * k, y=down, k=k), word)
    s.word = None if word is None else 508 - 2 * half
    l, t, r, b = reach(s.root)  # and once more with the word, whose corners swing out when it shakes
    if min(l, t) < 5 or max(r, b) > 507:
        k = min(1, 500 / (r - l), 500 / (b - t))
        s.root = draw.G(s.root, at=(256, 256), x=-((l + r) / 2 - 256) * k, y=-((t + b) / 2 - 256) * k, k=k)
        s.k, s.high = s.k * k, s.high and s.high * k
        s.word = s.word and (s.word - (t + b) / 2) * k + 256
    return s


def load(only=()):
    import cast
    for q in PARTS:
        if os.path.exists(os.path.join(HERE, q + ".py")):
            importlib.import_module(q)
    ids = [s.id for s in cast.ALL]
    assert len(ids) == len(set(ids)), [i for i in ids if ids.count(i) > 1]
    return [fitted(s) for s in cast.ALL if not only or s.pack in only or s.id in only]


def jump(s, side=128):
    """How many dots of the end of its movement are seen to differ from the beginning, where it starts anew."""
    import numpy
    a, b = (numpy.frombuffer(q.constBits(), numpy.uint8).reshape(side, side, 4).astype(int) for q in (draw.picture(s.root, 0, side), draw.picture(s.root, 1, side)))
    return int((abs(a - b) > 48).any(axis=2).sum())


def sheet(items, cols, side, out, t=0.0, bg="EFECE5", names=False):
    from PySide6 import QtGui
    draw.qt()
    rows = -(-len(items) // cols)
    i = QtGui.QImage(cols * side, rows * side, QtGui.QImage.Format_RGB32)
    i.fill(draw.colour(bg))
    q = QtGui.QPainter(i)
    for n, s in enumerate(items):
        q.drawImage(n % cols * side + 4, n // cols * side + 4, draw.picture(s.root, t, side - 8))
    q.end()
    i.save(out)


def main():
    a = argparse.ArgumentParser()
    a.add_argument("--fonts", required=True)
    a.add_argument("--sheet")
    a.add_argument("--times", default="0")
    a.add_argument("--only", default="")
    a.add_argument("--side", type=int, default=240)
    a.add_argument("--cols", type=int, default=6)
    a.add_argument("--on", default="EFECE5")
    a.add_argument("--write", action="store_true")
    a.add_argument("--strip", default="", help="ids, each as five pictures of its movement")
    a.add_argument("--sheet-strip", default="strip.png")
    x = a.parse_args()
    draw.FOLDERS.append(x.fonts)
    all_ = pick = load([w for w in x.only.split(",") if w])
    print("small:", " ".join(f"{s.id}:{s.k:.2f}" for s in all_ if s.k < .7))
    print("lowest letters at 120 dp:", " ".join(f"{s.id}:{s.high * 120 / 512:.1f}" for s in sorted((s for s in all_ if s.high), key=lambda s: s.high)[:8]))
    import cast
    low = [s.id for s in all_ if s.high and s.high < cast.LEAST]
    assert not low, f"letters too small to read in a chat: {low}"
    moves = lambda n: isinstance(n, draw.G) and (any(isinstance(v, (list, tuple)) for v in n.move.values()) or any(map(moves, n.kids))) or bool(getattr(n, "morph", None))
    rest = [s.id for s in all_ if not moves(s.root)]
    assert not rest, f"these stand still: {rest}"
    leap = {s.id: jump(s) for s in all_}
    leap = {k: v for k, v in leap.items() if v > 32}
    assert not leap, f"these jump where they begin anew: {leap}"
    if x.sheet:
        for n, t in enumerate(x.times.split(",")):
            sheet(pick, x.cols, x.side, x.sheet if n == 0 else x.sheet.replace(".png", f"-{n}.png"), float(t), x.on)
    if x.strip:
        rows = [s for s in all_ if s.id in x.strip.split(",")]
        from PySide6 import QtGui
        i = QtGui.QImage(5 * x.side, len(rows) * x.side, QtGui.QImage.Format_RGB32)
        i.fill(draw.colour(x.on))
        q = QtGui.QPainter(i)
        for n, s in enumerate(rows):
            for f in range(5):
                q.drawImage(f * x.side + 4, n * x.side + 4, draw.picture(s.root, f / 5, x.side - 8))
        q.end()
        i.save(x.sheet_strip)
    if x.write and not x.only:
        os.makedirs(OUT, exist_ok=True)
        total, index = 0, []
        for pack in dict.fromkeys(s.pack for s in all_):  # a file for each pack: only the open one is read
            lines = []
            for s in (s for s in all_ if s.pack == pack):
                lines.append("S\t" + s.id)
                index.append("\t".join(["S", s.id, s.pack, s.means, s.text, " ".join(s.faces), " ".join(s.find), str(round(s.secs * 1000)), f"{s.high * 120 / 512:.1f}" if s.high else "-"]))
                draw.lines_of(s.root, lines)
            f = os.path.join(OUT, pack + ".txt")
            with open(f, "w", encoding="utf-8", newline="\n") as o:
                o.write("\n".join(lines) + "\n")
            total += os.path.getsize(f)
        with open(os.path.join(OUT, "own.txt"), "w", encoding="utf-8", newline="\n") as o:  # what the shelf has to know of all of them
            o.write("\n".join(index) + "\n")
        print(len(all_), "stickers,", total, "bytes")


if __name__ == "__main__":
    main()
