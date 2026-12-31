"""The pen of our own stickers: shapes, movements, words, the file the app reads, and a painter that shows the same on a computer.

A sticker is a tree. A leaf is a path (filled, drawn round, or both), a branch moves, turns, grows or fades its leaves in a loop.
Everything is laid out on 512 x 512 points; the file keeps halves of them as whole numbers. ui/Yarnfolk.kt in the app reads and
draws the very same file, so what is seen here is what is seen there.

Words are turned into outlines here, with the letters already joined as their script asks for: the app needs no font for them, and they
look the same on every phone. Only this step needs PySide6; it opens no window.
"""
import math
import os

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")

INK = "2B2320"
WHITE = "FFFFFF"
RIM = 9  # the white edge a sticker is cut out with

# ---- shapes: a path is a list of ("M", x, y), ("L", x, y), ("C", x1, y1, x2, y2, x, y), ("Z",)
K = 0.5523


def ellipse(x, y, rx, ry=None):
    ry = rx if ry is None else ry
    a, b = rx * K, ry * K
    return [("M", x + rx, y), ("C", x + rx, y + b, x + a, y + ry, x, y + ry), ("C", x - a, y + ry, x - rx, y + b, x - rx, y),
            ("C", x - rx, y - b, x - a, y - ry, x, y - ry), ("C", x + a, y - ry, x + rx, y - b, x + rx, y), ("Z",)]


def rrect(x, y, w, h, r):
    r = min(r, w / 2, h / 2)
    k = r * (1 - K)
    return [("M", x + r, y), ("L", x + w - r, y), ("C", x + w - k, y, x + w, y + k, x + w, y + r), ("L", x + w, y + h - r),
            ("C", x + w, y + h - k, x + w - k, y + h, x + w - r, y + h), ("L", x + r, y + h), ("C", x + k, y + h, x, y + h - k, x, y + h - r),
            ("L", x, y + r), ("C", x, y + k, x + k, y, x + r, y), ("Z",)]


def poly(*p, close=True):
    d = [("M", *p[0])] + [("L", *q) for q in p[1:]]
    return d + [("Z",)] if close else d


def smooth(*p, close=False, pull=1.0):
    """A round line through all points."""
    n = len(p)
    if n == 2 and not close:
        return poly(*p, close=False)
    at = (lambda i: p[i % n]) if close else (lambda i: p[max(0, min(n - 1, i))])
    d = [("M", *p[0])]
    for i in range(n if close else n - 1):
        a, b, c, e = at(i - 1), at(i), at(i + 1), at(i + 2)
        s = pull / 6
        d.append(("C", b[0] + (c[0] - a[0]) * s, b[1] + (c[1] - a[1]) * s, c[0] - (e[0] - b[0]) * s, c[1] - (e[1] - b[1]) * s, *c))
    return d + [("Z",)] if close else d


def curve(*v):
    """x0, y0, then six numbers for each piece."""
    if len(v) % 6 != 2:
        raise ValueError(f"a curve of {len(v)} numbers")
    return [("M", v[0], v[1])] + [("C", *v[i:i + 6]) for i in range(2, len(v), 6)]


def arc(x, y, rx, ry, a0, a1):
    """A part of an ellipse, in degrees, clockwise from the right."""
    n = max(1, math.ceil(abs(a1 - a0) / 60))
    s = math.radians(a1 - a0) / n
    k = 4 / 3 * math.tan(s / 4)
    t = math.radians(a0)
    d = [("M", x + rx * math.cos(t), y + ry * math.sin(t))]
    for _ in range(n):
        u = t + s
        d.append(("C", x + rx * (math.cos(t) - k * math.sin(t)), y + ry * (math.sin(t) + k * math.cos(t)),
                  x + rx * (math.cos(u) + k * math.sin(u)), y + ry * (math.sin(u) - k * math.cos(u)), x + rx * math.cos(u), y + ry * math.sin(u)))
        t = u
    return d


def star(x, y, r, n=5, inner=0.45, turn=-90):
    return poly(*[(x + (r if i % 2 == 0 else r * inner) * math.cos(math.radians(turn + 180 * i / n)),
                   y + (r if i % 2 == 0 else r * inner) * math.sin(math.radians(turn + 180 * i / n))) for i in range(2 * n)])


def heart(x, y, r):
    return curve(x, y + r, x - r * 0.5, y + r * 0.6, x - r * 1.15, y + r * 0.1, x - r * 1.05, y - r * 0.4, x - r * 0.95, y - r * 0.95,
                 x - r * 0.25, y - r * 1.05, x, y - r * 0.45, x + r * 0.25, y - r * 1.05, x + r * 0.95, y - r * 0.95, x + r * 1.05, y - r * 0.4,
                 x + r * 1.15, y + r * 0.1, x + r * 0.5, y + r * 0.6, x, y + r) + [("Z",)]


def drop(x, y, r):
    return curve(x, y - r * 1.7, x + r * 0.5, y - r * 0.8, x + r, y - r * 0.4, x + r, y + r * 0.15, x + r, y + r * 0.75, x + r * 0.55, y + r, x, y + r,
                 x - r * 0.55, y + r, x - r, y + r * 0.75, x - r, y + r * 0.15, x - r, y - r * 0.4, x - r * 0.5, y - r * 0.8, x, y - r * 1.7) + [("Z",)]


def moved(d, dx=0, dy=0, k=1.0, turn=0, ky=None):
    c, s = math.cos(math.radians(turn)), math.sin(math.radians(turn))
    ky = k if ky is None else ky
    out = []
    for q in d:
        v = [q[0]]
        for i in range(1, len(q), 2):
            x, y = q[i] * k, q[i + 1] * ky
            v += [x * c - y * s + dx, x * s + y * c + dy]
        out.append(tuple(v))
    return out


# ---- the tree
class P:
    """A path. With [more] shapes of the same build and a movement [morph] over their numbers it changes its form."""

    def __init__(self, d, fill=None, line=None, w=0, dash=None, rim=False, more=(), morph=None, under=False, odd=False):
        self.under = under  # its line lies below what is filled: for letters
        self.odd = odd  # filled where an odd number of outlines lies around: for drawings of others, whose holes run the same way round
        self.d, self.fill, self.line, self.w, self.dash, self.rim, self.more, self.morph = d, fill, line, w, dash, rim, list(more), morph


class G:
    """Moves its leaves: [x], [y] (points), [turn] (degrees), [sx], [sy], [k] (both), [a] (0 to 1). Each is a number or a list of steps
    (time 0..1, value[, way]), the way being how the value is reached: "~" softly, "-" evenly, "|" at once, "^" with a swing, "<" faster and faster, ">" slowing."""

    def __init__(self, *kids, at=(256, 256), x=None, y=None, turn=None, sx=None, sy=None, k=None, a=None, clip=None):
        self.kids = [q for q in flat(kids) if q is not None]
        self.at, self.clip = at, clip
        self.move = {n: v for n, v in (("x", x), ("y", y), ("r", turn), ("u", sx if sx is not None else k), ("v", sy if sy is not None else k), ("a", a)) if v is not None}


def flat(a):
    for q in a:
        if isinstance(q, (list, tuple)):
            yield from flat(q)
        else:
            yield q


def ease(way, u):
    if way == "~":
        return (1 - math.cos(math.pi * u)) / 2
    if way == "|":
        return 0.0 if u < 1 else 1.0
    if way == "^":
        return 1 + 2.70158 * (u - 1) ** 3 + 1.70158 * (u - 1) ** 2
    if way == "<":
        return u * u
    if way == ">":
        return 1 - (1 - u) ** 2
    return u


def value(v, t):
    if not isinstance(v, (list, tuple)):
        return v
    if t <= v[0][0]:
        return v[0][1]
    for a, b in zip(v, v[1:]):
        if t < b[0]:
            return a[1] + (b[1] - a[1]) * ease(b[2] if len(b) > 2 else "~", (t - a[0]) / (b[0] - a[0]))
    return v[-1][1]


# ---- movements
def swing(size, times=1, base=0, first=1):
    """To and fro around [base], ending where it began."""
    n = times * 2
    v = [(0, base)]
    for i in range(n):
        v.append(((i + 0.5) / n, base + first * size * (1 if i % 2 == 0 else -1)))
    return v + [(1, base)]


def beat(low, high, times=1):
    v = [(0, low)]
    for i in range(times):
        v += [((i + 0.5) / times, high), ((i + 1) / times, low)]
    return v


def hops(h, times=1, rest=0.0):
    v = [(0, 0)]
    for i in range(times):
        a, b = i / times, (i + 1 - rest) / times
        v += [((a + b) / 2, -h, ">"), (b, 0, "<")]
        if rest and i + 1 < times:
            v.append(((i + 1) / times, 0, "-"))
    return v + ([(1, 0, "-")] if rest else [])


def shiver(size, times=8, a=0.0, b=1.0):
    v = [(0, 0)] + ([(a, 0)] if a > 0 else [])
    for i in range(times):
        v.append((a + (b - a) * (i + 0.5) / times, size * (1 if i % 2 == 0 else -1), "-"))
    return v + [(b, 0, "-")] + ([(1, 0)] if b < 1 else [])


# ---- words
FONTS = {}
RANGES = [(0x0900, 0x097F, "Devanagari"), (0x0980, 0x09FF, "Bangla"), (0x0A00, 0x0A7F, "Gurmukhi"), (0x0C00, 0x0C7F, "Telugu"), (0x0C80, 0x0CFF, "Kannada"),
          (0x0D00, 0x0D7F, "Malayalam"), (0x0A80, 0x0AFF, "Gujarati"), (0x0B00, 0x0B7F, "Odia")]
FOLDERS = []
_app = None


def qt():
    global _app
    from PySide6 import QtGui
    if _app is None:
        _app = QtGui.QGuiApplication.instance() or QtGui.QGuiApplication(["stickers"])
    return QtGui


def script_of(text):
    for c in text:
        for a, b, n in RANGES:
            if a <= ord(c) <= b:
                return n
    return "Tamil"


def outline(text, size, wide=100):
    """The outlines of a line of words, its left end and its baseline at 0, 0, and how wide it is. The fonts are heavy cuts of the Anek family
    (weight 800, width 100 and 82), made from the variable files with fontTools; see make.py."""
    g = qt()
    s = (script_of(text), wide)
    if s not in FONTS:
        name = f"Anek{s[0]}-{wide}.ttf"
        path = next((os.path.join(f, name) for f in FOLDERS if os.path.exists(os.path.join(f, name))), None)
        if path is None:
            raise SystemExit(f"no font {name} for '{text}'")
        FONTS[s] = g.QFontDatabase.applicationFontFamilies(g.QFontDatabase.addApplicationFont(path))[0]
    f = g.QFont(FONTS[s])
    f.setPixelSize(200)
    f.setHintingPreference(g.QFont.PreferNoHinting)
    p = g.QPainterPath()
    p.addText(0, 0, f, text)
    k = size / 200
    d, i = [], 0
    while i < p.elementCount():
        e = p.elementAt(i)
        if e.type == g.QPainterPath.MoveToElement:
            if d:
                d.append(("Z",))
            d.append(("M", e.x * k, e.y * k))
        elif e.type == g.QPainterPath.LineToElement:
            d.append(("L", e.x * k, e.y * k))
        else:
            b, c = p.elementAt(i + 1), p.elementAt(i + 2)
            d.append(("C", e.x * k, e.y * k, b.x * k, b.y * k, c.x * k, c.y * k))
            i += 2
        i += 1
    if d:
        d.append(("Z",))
    r = p.boundingRect()
    return d, r.left() * k, r.top() * k, r.right() * k, r.bottom() * k


def words(text, x=256, y=440, size=92, fill=WHITE, line=INK, w=13, bend=0, room=470, turn=0, wide=100):
    """Words around the middle ([x], [y]), never wider than [room]; [bend] lifts their middle."""
    d, l, t, r, b = outline(text, size, wide=wide)
    if r - l > room and wide > 82:
        d, l, t, r, b = outline(text, size, wide=82)
    k = min(1.0, room / (r - l))
    mx, my = (l + r) / 2, (t + b) / 2
    d = moved(d, -mx * k, -my * k, k)
    if bend:
        half = max(1, (r - l) * k / 2)
        d = [tuple([q[0]] + [c for i in range(1, len(q), 2) for c in (q[i], q[i + 1] - bend * (1 - (q[i] / half) ** 2))]) for q in d]
    d = moved(d, x, y, 1, turn)
    return [P(d, fill, line, w * 2, rim=True, under=True)]


# ---- the file
def num(v):
    s = f"{round(v * 2)}"
    return "0" if s == "-0" else s


def short(v):
    s = f"{v:.3f}".rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s.replace("0.", ".", 1) if s.startswith("0.") else s.replace("-0.", "-.", 1)


def path_words(d):
    """Letters with whole numbers behind them, each point counted from the one before it: that packs better."""
    out, x, y = [], 0, 0
    for q in d:
        if q[0] == "Z":
            out.append("z")
            continue
        v = [round(c * 2) for c in q[1:]]
        out.append(q[0].lower() + " ".join(str(c - (x if i % 2 == 0 else y)) for i, c in enumerate(v)))
        x, y = v[-2], v[-1]
    return "".join(out)


def steps(v):
    if not isinstance(v, (list, tuple)):
        return short(v)
    return ",".join(f"{short(q[0])}:{short(q[1])}{q[2] if len(q) > 2 and q[2] != '~' else ''}" for q in v)


def lines_of(n, out):
    if isinstance(n, P):
        out.append("\t".join(["P", n.fill or "-", n.line or "-", num(n.w), ("r" if n.rim else "") + ("u" if n.under else "") + ("o" if n.odd else "") + ("d" + ",".join(num(q) for q in n.dash) if n.dash else ""),
                              "|".join(path_words(q) for q in [n.d] + n.more), steps(n.morph) if n.morph is not None else ""]))
    elif n.move or n.clip:
        out.append("\t".join(["G", num(n.at[0]), num(n.at[1]), path_words(n.clip) if n.clip else ""] + [f"{k}{steps([(q[0], q[1] * 2, *q[2:]) for q in v] if k in 'xy' and isinstance(v, (list, tuple)) else v * 2 if k in 'xy' else v)}" for k, v in n.move.items()]))
        for q in n.kids:
            lines_of(q, out)
        out.append("E")
    else:
        for q in n.kids:
            lines_of(q, out)


# ---- the painter
def qpath(d, odd=False):
    g = qt()
    p = g.QPainterPath()
    rule = __import__("PySide6.QtCore").QtCore.Qt
    p.setFillRule(rule.OddEvenFill if odd else rule.WindingFill)
    for q in d:
        if q[0] == "M":
            p.moveTo(*q[1:])
        elif q[0] == "L":
            p.lineTo(*q[1:])
        elif q[0] == "C":
            p.cubicTo(*q[1:])
        else:
            p.closeSubpath()
    return p


def shape(n, t):
    if n.morph is None:
        return n.d
    all_ = [n.d] + n.more
    v = max(0.0, min(len(all_) - 1.0, value(n.morph, t)))
    i = min(int(v), len(all_) - 2)
    f = v - i
    return [tuple([a[0]] + [p + (q - p) * f for p, q in zip(a[1:], b[1:])]) for a, b in zip(all_[i], all_[i + 1])]


def paint(q, n, t, rim, alpha=1.0):
    from PySide6 import QtCore, QtGui
    if isinstance(n, P):
        if rim and not n.rim:
            return
        d = qpath(shape(n, t), n.odd)
        q.setOpacity(alpha)
        if rim:
            q.strokePath(d, QtGui.QPen(QtGui.QColor("white"), n.w + 2 * RIM, QtCore.Qt.SolidLine, QtCore.Qt.RoundCap, QtCore.Qt.RoundJoin))
            if n.fill:
                q.fillPath(d, QtGui.QColor("white"))
            return
        if n.fill and not n.under:
            q.fillPath(d, colour(n.fill))
        if n.line and n.w:
            pen = QtGui.QPen(colour(n.line), n.w, QtCore.Qt.SolidLine, QtCore.Qt.RoundCap, QtCore.Qt.RoundJoin)
            if n.dash:
                pen.setDashPattern([max(0.01, v / n.w) for v in n.dash])
            q.strokePath(d, pen)
        if n.under:
            q.fillPath(d, colour(n.fill))
        return
    m = n.move
    a = alpha * value(m.get("a", 1), t)
    if a <= 0.004:
        return
    q.save()
    px, py = n.at
    q.translate(value(m.get("x", 0), t) + px, value(m.get("y", 0), t) + py)
    q.rotate(value(m.get("r", 0), t))
    q.scale(value(m.get("u", 1), t), value(m.get("v", 1), t))
    q.translate(-px, -py)
    if n.clip:
        q.setClipPath(qpath(n.clip), QtCore.Qt.IntersectClip)
    for c in n.kids:
        paint(q, c, t, rim, a)
    q.restore()


def colour(h):
    from PySide6 import QtGui
    return QtGui.QColor(int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), int(h[6:8], 16) if len(h) == 8 else 255)


def picture(root, t, side, on=None):
    from PySide6 import QtGui
    qt()
    i = QtGui.QImage(side, side, QtGui.QImage.Format_ARGB32_Premultiplied)
    i.fill(colour(on) if on else QtGui.QColor(0, 0, 0, 0))
    q = QtGui.QPainter(i)
    q.setRenderHint(QtGui.QPainter.Antialiasing)
    q.scale(side / 512, side / 512)
    paint(q, root, t, True)
    paint(q, root, t, False)
    q.end()
    return i
