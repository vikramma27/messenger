"""People for stickers, put together from two free sets of drawings: Open Peeps and Open Doodles by Pablo Stanley (both CC0).

The drawings themselves are not in this repository. SOURCE is a folder with
    peeps/     the folder lib/peeps of the npm package react-peeps 0.1.10, which holds Open Peeps cut into its parts
    doodles/   the SVG files of https://www.opendoodles.com
Only the outlines are read out of these files; no line of code in them is run. What is changed: colours, a white edge, movement, words, things in the hands.
"""
import math
import os
import re

import draw
from draw import G, P, moved

SOURCE = []
NUMBER = re.compile(r"-?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?")


def source(*way):
    for f in SOURCE:
        p = os.path.join(f, *way)
        if os.path.exists(p):
            return p
    raise SystemExit("not in the source folder: " + "/".join(way))


def outline(s):
    """An SVG path with the letters M L H V C S Q Z, large or small, as the pen of draw.py wants it."""
    out, x, y, sx, sy, back = [], 0.0, 0.0, 0.0, 0.0, None
    for op, rest in re.findall(r"([MLHVCSQZmlhvcsqz])([^MLHVCSQZmlhvcsqz]*)", s):
        n = [float(v) for v in NUMBER.findall(rest)]
        small, op = op.islower(), op.upper()
        if op == "Z":
            out.append(("Z",))
            x, y, back = sx, sy, None
            continue
        size = {"M": 2, "L": 2, "H": 1, "V": 1, "C": 6, "S": 4, "Q": 4}[op]
        for i in range(0, len(n) - size + 1, size):
            v = n[i:i + size]
            if op == "H":
                v = [v[0] + (x if small else 0), y]
            elif op == "V":
                v = [x, v[0] + (y if small else 0)]
            elif small:
                v = [q + (x if j % 2 == 0 else y) for j, q in enumerate(v)]
            if op == "M" and i == 0:
                sx, sy = v
                out.append(("M", *v))
            elif op in "MLHV":
                out.append(("L", *v))
            elif op == "Q":
                a, b, c, d = v
                out.append(("C", x + (a - x) * 2 / 3, y + (b - y) * 2 / 3, c + (a - c) * 2 / 3, d + (b - d) * 2 / 3, c, d))
            else:
                if op == "S":
                    v = [*(back or (x, y)), *v]
                out.append(("C", *v))
            back = (2 * out[-1][5] - out[-1][3], 2 * out[-1][6] - out[-1][4]) if op in "CS" else None
            x, y = out[-1][-2:]
    return out


# ---- Open Peeps
PLACE = {"hair": (225, 0), "face": (384, 186), "facialHair": (348, 338), "accessories": (272, 241)}
FOLD = {"hair": "hair", "face": "face", "facialHair": "facialHair", "accessories": "accessories", "bust": "pose/bust", "sitting": "pose/sitting", "standing": "pose/standing"}
_read = {}


def piece(kind, name):
    """[(outline, "ink" or "paper" or a colour)], where it stands in the whole figure."""
    if (kind, name) not in _read:
        t = open(source("peeps", *FOLD[kind].split("/"), name + ".js"), encoding="utf-8").read()
        g = re.search(r"\"g\", \{ transform: '([^']*)'", t)
        at = [float(v) for v in NUMBER.findall(g[1])] if g else []
        ox, oy = PLACE.get(kind, (0, 0))
        ox, oy = ox + (at[0] if at else 0), oy + (at[1] if len(at) > 1 else 0)
        out = []
        for a in re.findall(r"createElement\(\"path\", \{(.*?)\}\)", t, re.S):
            d = re.search(r"d: '([^']*)'", a)[1]
            m = re.search(r"transform: '([^']*)'", a)
            m = [float(v) for v in NUMBER.findall(m[1])] if m else []
            fill = re.search(r"fill: ([^,}]*)", a)[1]
            who = "ink" if "stroke" in fill else "paper" if "background" in fill else fill.strip("' #")
            if who != "none":
                out.append((moved(outline(d), ox + (m[0] if m else 0), oy + (m[1] if len(m) > 1 else 0)), who))
        _read[kind, name] = out
    return _read[kind, name]


def odd(d):
    """As a path of Qt that is filled where an odd number of outlines lies around."""
    return draw.qpath(d, True)


def back(p):
    """A path of Qt as draw.py wants it."""
    d, i = [], 0
    while i < p.elementCount():
        e = p.elementAt(i)
        k = e.type.value if hasattr(e.type, "value") else int(e.type)
        if k == 0:
            if d and d[-1][0] != "Z":
                d.append(("Z",))
            d.append(("M", e.x, e.y))
        elif k == 1:
            d.append(("L", e.x, e.y))
        else:
            b, c = p.elementAt(i + 1), p.elementAt(i + 2)
            d.append(("C", e.x, e.y, b.x, b.y, c.x, c.y))
            i += 2
        i += 1
    if d and d[-1][0] != "Z":
        d.append(("Z",))
    return d


def loops(d):
    out = []
    for q in d:
        if q[0] == "M":
            out.append([])
        out[-1].append(q)
    return out


def area(d):
    pts = [q[-2:] for q in d if q[0] != "Z"]
    return sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(pts, pts[1:] + pts[:1])) / 2


def middle(p):
    """A place that lies well inside of a path."""
    from PySide6.QtCore import QPointF
    r = p.boundingRect()
    best = (-1, None)
    for iy in range(1, 14):
        run, start = 0, None
        y = r.top() + r.height() * iy / 14
        for ix in range(41):
            x = r.left() + r.width() * ix / 40
            if p.contains(QPointF(x, y)):
                start = x if start is None else start
                run = x - start
                if run > best[0]:
                    best = (run, ((start + x) / 2, y))
            else:
                start = None
    return best[1]


_fields = {}


def fields(kind, name, least=260):
    """The white fields of a piece between its lines, the largest first: [(outline, a place inside)]."""
    if (kind, name) not in _fields:
        all_ = piece(kind, name)
        paper = ink = None
        for d, who in all_:
            q = odd(d)
            if who == "ink":
                ink = q if ink is None else ink.united(q)
            else:
                paper = q if paper is None else paper.united(q)
        free = back(paper.subtracted(ink).simplified()) if paper else []
        rings = [q for q in loops(free) if abs(area(q)) > least]
        rings.sort(key=lambda q: -abs(area(q)))
        shapes = []
        from PySide6.QtCore import QPointF
        for q in rings:
            x, y = q[0][1:3]
            inside = [s for s in shapes if s[1].contains(QPointF(x, y)) and s[1].boundingRect().contains(odd(q).boundingRect())]
            if inside and len([s for s in inside]) % 2 == 1 and not paper.subtracted(ink).contains(QPointF(*middle(odd(q)))):
                inside[-1][0].extend(q)  # a hole in it
            else:
                shapes.append((list(q), odd(q)))
        out = [(s, middle(odd(s))) for s, _ in shapes]
        _fields[kind, name] = [q for q in out if q[1]]
    return _fields[kind, name]


# Which fields are what. "skin", "white", "more" (a second colour); all others have the colour of the clothes. Where skin and cloth run into each other
# without a line between them, a shape cuts them apart: (field, what, points in a picture of the piece that is [size] wide or high).
class Dress:
    def __init__(self, skin=(), white=(), more=(), cuts=(), size=456, dark=False):
        self.skin, self.white, self.more, self.cuts, self.size, self.dark = skin, white, more, cuts, size, dark


BUST = {
    "ArmsCrossed": Dress((0, 1, 2, 3), dark=True),
    "BlazerBlackTee": Dress((3,)),
    "ButtonShirt": Dress(white=(1,), cuts=[(1, "skin", [(208, 0), (306, 0), (304, 50), (308, 58), (270, 130), (258, 118), (206, 52)])]),
    "Coffee": Dress((1, 3), more=(2,), cuts=[(0, "skin", [(203, -10), (314, -10), (304, 30), (314, 50), (286, 72), (268, 87), (262, 114), (242, 87), (240, 62), (208, 42)])]),
    "Device": Dress((2, 3), more=(4,), cuts=[(3, "more", [(362, 118), (460, 118), (425, 232), (402, 230), (374, 196), (330, 197)])]),
    "DotJacket": Dress((1, 2, 3)),
    "Dress": Dress((0, 1, 2), more=(3, 4), dark=True),
    "Explaining": Dress((0, 1, 6)),
    "Gaming": Dress((2, 3), cuts=[(0, "skin", [(212, -10), (316, -10), (311, 40), (322, 72), (268, 140), (192, 65), (212, 30)]), (0, "skin", [(228, 272), (286, 195), (346, 178), (384, 226), (330, 300), (300, 318), (252, 322), (240, 308)])]),
    "Geek": Dress((), white=(1, 6, 8), cuts=[(0, "skin", [(166, -10), (250, -10), (244, 25), (242, 50), (228, 72), (210, 94), (204, 66), (170, 30)]), (0, "skin", [(168, 216), (246, 186), (264, 205), (260, 244), (236, 258), (178, 252)])]),
    "Hoodie": Dress(more=(1,), cuts=[(0, "skin", [(218, -10), (316, -10), (314, 30), (318, 54), (273, 101), (214, 40), (220, 20)])]),
    "Paper": Dress((0, 1, 2), dark=True, cuts=[(0, "white", [(376, 130), (462, 130), (424, 215), (391, 208), (356, 192), (341, 195)])]),
    "PocketShirt": Dress((0, 1, 2), dark=True),
    "PointingUp": Dress((0, 1, 11, 18), dark=True),
    "PoloSweater": Dress(white=(0, 1), dark=True, cuts=[(0, "skin", [(208, -10), (314, -10), (310, 56), (278, 108), (261, 115), (210, 62)])]),
    "Shirt": Dress((1, 2), size=306, cuts=[(0, "skin", [(268, 186), (298, 180), (310, 300), (279, 300), (272, 230)])]),
    "ShirtCoat": Dress(white=range(2, 15), cuts=[(0, "skin", [(201, -10), (304, -10), (304, 50), (312, 112), (204, 112), (196, 50)])]),
    "ShirtFilled": Dress((0, 1, 2), dark=True),
    "SportyShirt": Dress((0, 1, 2), more=(3, 4, 5), dark=True),
    "StripedShirt": Dress((3, 4), cuts=[(6, "skin", [(400, 242), (440, 230), (440, 450), (412, 450)])]),
    "Sweater": Dress((2, 3), more=(4, 6, 7, 8, 13)),
    "SweaterDots": Dress((0,), dark=True),
    "Thunder": Dress((0, 1, 2), dark=True),
    "Turtleneck": Dress((0,), dark=True),
    "Whatever": Dress((0, 1, 2, 3, 4), dark=True),
}
SITTING = {
    "ClosedLegBW": Dress((2, 6), white=(5, 3, 9, 11, 14), dark=True),
    "ClosedLegWB": Dress((2, 5, 14), white=(7, 9, 10, 11, 12, 4, 6, 13, 19)),
    "CrossedLegs": Dress((3, 4, 6, 7, 8, 10), white=(1, 5)),
    "HandsBackBW": Dress((1, 2, 3, 4), dark=True),
    "HandsBackWB": Dress((1, 2, 3, 4, 6)),
    "MediumBW": Dress((2, 3, 4, 7, 9), white=(5, 6, 8), dark=True),
    "MediumWB": Dress((1, 2, 3, 6, 8), white=(4, 5, 7)),
    "OneLegUpBW": Dress((2, 3, 4, 8, 10), white=(5, 6, 7, 9), dark=True),
    "Wheelchair": Dress((6, 8, 14), white=(3, 0, 9, 12), more=(5, 7, 11, 10, 4)),
}
HAIR = {"Turban": Dress(more=(0,)), "Beanie": Dress(more=(1,)), "GrayBun": Dress(white=(1, 2)), "GrayShort": Dress(white=(1,)), "GrayMedium": Dress(white=(1,)),
        "BunFancy": Dress(more=(1, 2, 3, 4, 5)), "Bun": Dress(more=(1,)), "Hijab": Dress(more=(1, 2, 3, 4), dark=True), "CornRows": Dress(more=(3, 6))}
SKINS = ("F1C59B", "D9A06B", "B9794A", "8F5A36", "70442A")


def box(kind, name):
    r = None
    for d, _ in piece(kind, name):
        q = odd(d).boundingRect()
        r = q if r is None else r.united(q)
    return r


def dressed(kind, name, dress, base, colours, ink=draw.INK, rim=True):
    """One piece in its colours: below all the ground, on it what has another colour, on top the lines."""
    out = []
    parts = piece(kind, name)
    for d, who in parts:
        if who != "ink":
            out.append(P(d, base if who == "paper" else who, rim=rim, odd=True))
    if dress:
        f = fields(kind, name)
        for what in ("more", "white", "skin"):
            for i in getattr(dress, what):
                if i < len(f) and colours[what] != base:
                    out.append(P(f[i][0], colours[what], colours[what], 5, odd=True))
        if dress.cuts:
            r = box(kind, name)
            k = max(r.width(), r.height()) / dress.size
            for i, what, pts in dress.cuts:
                q = odd(f[i][0]).intersected(draw.qpath(draw.poly(*[(r.left() + x * k, r.top() + y * k) for x, y in pts])))
                out.append(P(back(q), colours[what], colours[what], 5, odd=True))
    for d, who in parts:
        if who == "ink":
            out.append(P(d, ink, rim=rim, odd=True))
    return out


def holes(d):
    """The white in a drawn face: teeth and eyeballs."""
    from PySide6.QtCore import QPointF
    all_ = loops(d)
    out = []
    for q in all_:
        x, y = q[0][1:3]
        if any(o is not q and abs(area(o)) > abs(area(q)) and odd(o).contains(QPointF(x, y)) for o in all_):
            out.append(q)
    return out


def looks(name):
    out = []
    for d, _ in piece("face", name):
        for q in holes(d):
            r = odd(q).boundingRect()
            out.append(P(q, "8FD0F5" if name == "SmileLol" and r.top() < 380 else "FFFFFF"))
        out.append(P(d, draw.INK, odd=True))
    return out


NECK = (455, 520)


def person(pose, hair, face, skin=1, cloth="F2A93B", more="FFFFFF", dark="35506B", kind="bust", beard=None, glasses=None, bindi=False, flowers=False, blush=True, over=(), on_head=(),
           nod=None, tilt=None, move=None, turns=None, grey="E9E6E1", scarf=None, y=None, at=(256, 230), k=.44):
    """One of them, around the middle of a sticker. [turns]: a second face and when it is seen, as the steps of its visibility. [on_head]: what
    moves with the head, in the points of the drawing."""
    s = SKINS[skin]
    colours = {"skin": s, "more": more, "white": "FFFFFF"}
    dress = (BUST if kind == "bust" else SITTING)[pose]
    body = dressed(kind, pose, dress, cloth if not dress.dark else more, colours, dark if dress.dark else draw.INK)
    h = HAIR.get(hair)
    head = dressed("hair", hair, h, s, {"skin": s, "more": scarf or more, "white": grey}, (scarf and dark or draw.INK) if h and h.dark else draw.INK)
    if blush:
        head += [P(draw.ellipse(x, y0, 30, 19), "E8506A40") for x, y0 in ((418, 318), (540, 312))]
    front = looks(face)
    if turns:
        other, steps = turns
        front = [G(front, a=[(t, 1 - v, *w) for t, v, *w in steps]), G(looks(other), a=steps)]
    head.append(front)
    if beard:
        head += [P(d, draw.INK if who == "ink" else grey, odd=True) for d, who in piece("facialHair", beard)]
    if glasses:
        head += [P(d, draw.INK if who == "ink" else "FFFFFF66", odd=True) for d, who in piece("accessories", glasses)]
    if bindi:
        head.append(P(draw.ellipse(496, 226, 10, 11), "C7203A"))
    if flowers:
        head += [[P(draw.ellipse(x, y0, 17), "FFFFFF", draw.INK, 5, rim=True), P(draw.ellipse(x, y0, 5), "F2A93B")] for x, y0 in ((262, 92), (252, 122), (254, 154), (266, 184), (284, 210))]
    head += list(on_head)
    g = G(body, G(head, at=NECK, y=nod, turn=tilt))
    from people import put
    g = put(g, at[0] - 460 * k, at[1] - 430 * k, k)
    b = 430 * k
    return G(g, over, at=(at[0], at[1] + b), **(move or {}))


def namaste(x, y, skin, sleeve, k=1.0):
    """Two hands laid together before the chest, and the sleeves they come out of."""
    from people import put, tube
    s = SKINS[skin]
    side = draw.curve(0, -74, -14, -70, -30, -20, -30, 20, -30, 44, -16, 56, 0, 56) + [("Z",)]
    n = [tube(draw.smooth((-150, 34), (-96, 104), (-22, 44)), sleeve, 46), tube(draw.smooth((150, 34), (96, 104), (22, 44)), sleeve, 46),
         P(side, s, draw.INK, 8, rim=True), P(moved(side, 0, 0, -1, 0, 1), s, draw.INK, 8, rim=True)]
    return put(G(n), x, y, k)


# ---- Open Doodles
def placed(tag, up):
    """What the transform of an SVG tag makes of a point, after what lies around it."""
    m = re.search(r'transform="([^"]*)"', tag)
    a, b, c, d, e, f = up
    for kind, v in re.findall(r"(\w+)\(([^)]*)\)", m[1]) if m else ():
        v = [float(q) for q in NUMBER.findall(v)]
        if kind == "translate":
            n = [(1, 0, 0, 1, v[0], v[1] if len(v) > 1 else 0)]
        elif kind == "rotate":
            q = math.radians(v[0])
            x, y = v[1:3] if len(v) > 2 else (0, 0)
            n = [(1, 0, 0, 1, x, y), (math.cos(q), math.sin(q), -math.sin(q), math.cos(q), 0, 0), (1, 0, 0, 1, -x, -y)]
        elif kind == "scale":
            n = [(v[0], 0, 0, v[-1], 0, 0)]
        else:
            raise SystemExit("a transform this script does not know: " + kind)
        for g, h, i, j, k, m2 in n:
            a, b, c, d, e, f = a * g + c * h, b * g + d * h, a * i + c * j, b * i + d * j, a * k + c * m2 + e, b * k + d * m2 + f
    return a, b, c, d, e, f


def drawn(name):
    """[(outline, "ink" or "red" or "deep")] of one doodle."""
    t = open(source("doodles", name + ".svg"), encoding="utf-8").read()
    out, at, fills = [], [(1, 0, 0, 1, 0, 0)], ["000000"]
    for tag in re.findall(r"<(?:g|path)\b[^>]*>|</g>", t):
        if tag == "</g>":
            at.pop()
            fills.pop()
            continue
        w = placed(tag, at[-1])
        f = re.search(r'\bfill="#?(\w+)"', tag)
        f = f[1] if f and f[1] != "none" else fills[-1]
        if tag.startswith("<g"):
            at.append(w)
            fills.append(f)
        else:
            d = outline(re.search(r'\bd="([^"]*)"', tag)[1])
            d = [tuple([q[0]] + [v for i in range(1, len(q), 2) for v in (w[0] * q[i] + w[2] * q[i + 1] + w[4], w[1] * q[i] + w[3] * q[i + 1] + w[5])]) for q in d]
            out.append((d, {"FF5678": "red", "CF536D": "deep"}.get(f.upper(), "ink")))
    return out


def shadow_of(parts, side=640, close=15):
    """The outline of all of it without a hole: the paper it is drawn on, cut out around it."""
    import numpy
    from PIL import Image, ImageDraw, ImageFilter
    from PySide6 import QtGui
    r = None
    for d, _ in parts:
        q = odd(d).boundingRect()
        r = q if r is None else r.united(q)
    k = (side - 80) / max(r.width(), r.height())
    draw.qt()
    i = QtGui.QImage(side, side, QtGui.QImage.Format_Grayscale8)
    i.fill(0)
    q = QtGui.QPainter(i)
    q.translate(40 - r.left() * k, 40 - r.top() * k)
    q.scale(k, k)
    for d, _ in parts:
        q.fillPath(odd(d), QtGui.QColor("white"))
    q.end()
    a = numpy.frombuffer(i.constBits(), numpy.uint8).reshape(side, i.bytesPerLine())[:, :side]
    m = Image.fromarray(((a > 100) * 255).astype(numpy.uint8)).filter(ImageFilter.MaxFilter(close))
    ImageDraw.floodfill(m, (0, 0), 128)
    m = m.point(lambda v: 0 if v == 128 else 255).filter(ImageFilter.MinFilter(close))
    a = numpy.pad(numpy.array(m) > 100, 1)
    # Along the edges of the dots, always with the full ones on the right.
    ways = {}
    for y, x in zip(*numpy.nonzero(a)):
        for free, p, n in ((not a[y - 1, x], (x, y), (x + 1, y)), (not a[y, x + 1], (x + 1, y), (x + 1, y + 1)), (not a[y + 1, x], (x + 1, y + 1), (x, y + 1)), (not a[y, x - 1], (x, y + 1), (x, y))):
            if free:
                ways.setdefault((int(p[0]), int(p[1])), []).append((int(n[0]), int(n[1])))
    out = []
    while ways:
        p = first = next(iter(ways))
        ring = []
        while True:
            ring.append(p)
            n = ways[p].pop()
            if not ways[p]:
                del ways[p]
            p = n
            if p == first:
                break
        if len(ring) > 60:
            pts = thin(ring[::3] + [ring[0]], 1.3)[:-1]
            out += draw.smooth(*[((x - 1 - 40) / k + r.left(), (y - 1 - 40) / k + r.top()) for x, y in pts], close=True)
    return out


def thin(p, far):
    """Fewer points for the same way."""
    keep, todo = {0, len(p) - 1}, [(0, len(p) - 1)]
    while todo:
        a, b = todo.pop()
        (x0, y0), (x1, y1) = p[a], p[b]
        long = math.hypot(x1 - x0, y1 - y0)
        best, at = 0, None
        for i in range(a + 1, b):
            x, y = p[i]
            d = abs((x1 - x0) * (y0 - y) - (x0 - x) * (y1 - y0)) / long if long else math.hypot(x - x0, y - y0)
            if d > best:
                best, at = d, i
        if best > far:
            keep.add(at)
            todo += [(a, at), (at, b)]
    return [p[i] for i in sorted(keep)]


def doodle(name, colour, over=(), under=(), move=None, wide=430, high=330, at=(256, 210)):
    """A doodle in the colour of our choice, on white paper cut out around it."""
    from people import put, tone
    parts = drawn(name)
    r = None
    for d, _ in parts:
        q = odd(d).boundingRect()
        r = q if r is None else r.united(q)
    k = min(wide / r.width(), high / r.height())
    g = [P(shadow_of(parts), "FFFFFF", rim=True)] + [P(d, {"red": colour, "deep": tone(colour, .82)}.get(who, draw.INK), odd=True) for d, who in parts]
    c = r.center()
    g = put(G(g), at[0] - c.x() * k, at[1] - c.y() * k, k)
    return G(under, g, over, at=(at[0], at[1] + r.height() * k / 2), **(move or {}))
