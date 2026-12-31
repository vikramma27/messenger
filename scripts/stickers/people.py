"""The folk of the sewing box: who they are, what faces they can make, what they do with their hands. All of them are our own.

A figure stands with the middle of its face at 0, 0 and is laid where it is needed by put(). Sizes: a face is about 200 points wide."""
import math

from draw import (G, INK, P, WHITE, arc, beat, curve, drop, ellipse, heart, moved, poly, rrect, smooth, star, swing)

RED, SUN, LEAF, SEA, SKY, NIGHT, PLUM, ROSE = "E2553D", "F2A93B", "7FA845", "2F9C8A", "3E8FCB", "6A69CF", "A35EAE", "E06A92"
SKIN, CREAM, WOOD, STEEL, CLOUD, TONGUE, MOUTH = "F6E3C5", "FBF3E2", "C98A4B", "B9C6D2", "E8EEF3", "EE7C86", "5A1F22"
TEAR = "6EC1F0"
W = 9  # how thick a line is


def put(n, x, y, k=1.0, turn=0):
    """[n], made around 0, 0, is laid at x, y. Its movements are kept."""
    if isinstance(n, (list, tuple)):
        return [put(q, x, y, k, turn) for q in n if q is not None]
    if n is None:
        return None
    if isinstance(n, P):
        return P(moved(n.d, x, y, k, turn), n.fill, n.line, n.w * max(k, 0.62) if k < 1 else n.w * (1 + (k - 1) * 0.5), [v * k for v in n.dash] if n.dash else None, n.rim,
                 [moved(q, x, y, k, turn) for q in n.more], n.morph, n.under, n.odd)
    g = G([put(q, x, y, k, turn) for q in n.kids])
    c, s = math.cos(math.radians(turn)), math.sin(math.radians(turn))
    g.at = (n.at[0] * k * c - n.at[1] * k * s + x, n.at[0] * k * s + n.at[1] * k * c + y)
    g.clip = moved(n.clip, x, y, k, turn) if n.clip else None
    g.move = {m: (([(q[0], q[1] * k, *q[2:]) for q in v] if isinstance(v, (list, tuple)) else v * k) if m in "xy" else v) for m, v in n.move.items()}
    return g


def tube(d, colour, wide, rim=True, more=(), morph=None):
    """A piece of thread: an edge in ink and its colour on it."""
    return [P(d, None, INK, wide + 2 * W - 2, rim=rim, more=more, morph=morph), P(d, None, colour, wide, more=more, morph=morph)]


# ---- faces
BLINK = [(0, 1), (.62, 1), (.66, .08), (.70, 1), (1, 1)]


def one_eye(x, y, r, kind, look, side, lid):
    lx, ly = look
    white = P(ellipse(x, y, r, r * 1.08), WHITE, INK, W * .8)
    if kind in ("open", "wide", "half", "tear", "sly"):
        q = r * (.36 if kind == "wide" else .8 if kind == "tear" else .56)
        px, py = x + lx * (r - q) * .92, y + ly * (r - q) * .92
        kids = [white, P(ellipse(px, py, q), INK), P(ellipse(px - q * .34, py - q * .38, q * (.3 if kind != "wide" else .25)), WHITE)]
        if kind == "tear":
            kids += [P(ellipse(px + q * .3, py + q * .38, q * .2), WHITE), P(arc(x, y, r * .78, r * .84, 25, 155), None, TEAR, 7)]
        if kind in ("half", "sly"):
            up = y - r * (.02 if kind == "half" else .1)
            t = 0 if kind == "half" else side * r * .25
            kids += [G(P([("M", x - r * 1.3, y - r * 1.5), ("L", x + r * 1.3, y - r * 1.5), ("L", x + r * 1.3, up + t), ("L", x - r * 1.3, up - t), ("Z",)], lid), clip=ellipse(x, y, r, r * 1.08)),
                     P(poly((x - r, up - t * .8), (x + r, up + t * .8), close=False), None, INK, W * .9)]
        return kids
    if kind == "happy":
        return [P(arc(x, y + r * .5, r * .85, r * .95, 200, 340), None, INK, W * 1.25)]
    if kind == "shut":
        return [P(arc(x, y - r * .2, r * .85, r * .7, 20, 160), None, INK, W * 1.25)]
    if kind == "x":
        q = r * .62
        return [P(poly((x - q, y - q), (x + q, y + q), close=False), None, INK, W * 1.4), P(poly((x + q, y - q), (x - q, y + q), close=False), None, INK, W * 1.4)]
    if kind == "squeeze":
        q = r * .7
        return [P(poly((x - q * side * -1, y - q), (x - q * side * .9, y), (x + q * side, y + q), close=False), None, INK, W * 1.3)]
    if kind == "heart":
        return [P(heart(x, y, r * 1.05), "E23B4E", INK, W * .7), P(ellipse(x - r * .42, y - r * .4, r * .16), WHITE)]
    if kind == "star":
        return [P(star(x, y, r * 1.2, inner=.5), "FFD34D", INK, W * .7)]
    if kind == "dizzy":
        pts = [(x + r * .12 * i / 2.2 * math.cos(i * .8), y + r * .12 * i / 2.2 * math.sin(i * .8)) for i in range(0, 18)]
        return [white, G(P(smooth(*pts), None, INK, W * .7), at=(x, y), turn=[(0, 0), (1, 360, "-")])]
    if kind == "dot":
        return [P(ellipse(x, y, r * .34), INK)]
    if kind == "rupee":
        return [white]
    if kind == "none":
        return []
    raise KeyError(kind)


def mouth(kind, x=0, y=44, k=1.0, talk=None):
    def at(*p):
        return [(x + a * k, y + b * k) for a, b in p]

    def bowl(wide, deep, top=0.0, teeth=False, tongue=True):
        d = curve(x - wide, y - 4, x - wide * .5, y - 4 + top, x + wide * .5, y - 4 + top, x + wide, y - 4, x + wide, y + deep * 1.25, x - wide, y + deep * 1.25, x - wide, y - 4) + [("Z",)]
        kids = [P(d, MOUTH)]
        if tongue:
            kids.append(P(ellipse(x, y + deep * .92, wide * .62, deep * .42), TONGUE))
        if teeth:
            kids.append(P(rrect(x - wide, y - 16 + min(0, top), wide * 2, 12 + deep * .2 + 8, 4), WHITE))
        return [G(kids, clip=d), P(d, None, INK, W)]
    k_ = W * 1.2
    r = {
        "smile": lambda: [P(arc(x, y - 16 * k, 40 * k, 30 * k, 20, 160), None, INK, k_)],
        "small": lambda: [P(arc(x, y - 6 * k, 18 * k, 14 * k, 20, 160), None, INK, k_)],
        "smirk": lambda: [P(smooth(*at((-26, 4), (4, 8), (34, -12))), None, INK, k_), P(smooth(*at((28, -20), (38, -12), (38, -2))), None, INK, W)],
        "grin": lambda: bowl(46 * k, 34 * k, teeth=True),
        "laugh": lambda: bowl(54 * k, 56 * k, teeth=True),
        "open": lambda: bowl(34 * k, 34 * k),
        "flat": lambda: [P(poly(*at((-28, 4), (28, 4)), close=False), None, INK, k_)],
        "skew": lambda: [P(poly(*at((-26, 10), (28, -2)), close=False), None, INK, k_)],
        "sad": lambda: [P(arc(x, y + 22 * k, 34 * k, 26 * k, 205, 335), None, INK, k_)],
        "wave": lambda: [P(smooth(*at((-44, 4), (-28, -6), (-12, 8), (4, -6), (20, 8), (36, -4), (46, 4))), None, INK, k_)],
        "o": lambda: [P(ellipse(x, y + 4 * k, 15 * k, 18 * k), MOUTH, INK, W)],
        "shout": lambda: [G(P(ellipse(x, y + 14 * k, 34 * k, 44 * k), MOUTH), P(ellipse(x, y + 46 * k, 26 * k, 20 * k), TONGUE), clip=ellipse(x, y + 14 * k, 34 * k, 44 * k)), P(ellipse(x, y + 14 * k, 34 * k, 44 * k), None, INK, W)],
        "cry": lambda: (lambda d: [G(P(d, MOUTH), P(ellipse(x, y + 34 * k, 30 * k, 16 * k), TONGUE), clip=d), P(d, None, INK, W)])(smooth(*at((-46, 30), (-34, 0), (0, -12), (34, 0), (46, 30), (24, 26), (0, 32), (-24, 26)), close=True)),
        "teeth": lambda: [P(rrect(x - 42 * k, y - 12 * k, 84 * k, 32 * k, 14 * k), WHITE, INK, W)] + [P(poly((x + q * k, y - 12 * k), (x + q * k, y + 20 * k), close=False), None, INK, W * .55) for q in (-21, 0, 21)] + [P(poly((x - 42 * k, y + 4 * k), (x + 42 * k, y + 4 * k), close=False), None, INK, W * .55)],
        "tongue": lambda: [P(curve(x + 2 * k, y, x + 2 * k, y + 46 * k, x + 34 * k, y + 46 * k, x + 32 * k, y - 4 * k) + [("Z",)], TONGUE, INK, W * .8), P(arc(x, y - 18 * k, 42 * k, 28 * k, 15, 165), None, INK, k_)],
        "kiss": lambda: [P(smooth(*at((-6, -12), (12, -8), (0, 2), (12, 10), (-6, 16))), None, INK, k_)],
        "full": lambda: [P(ellipse(x, y + 4 * k, 24 * k, 12 * k), MOUTH, INK, W)],
        "none": lambda: [],
    }[kind]()
    if talk:
        return [G(r, at=(x, y), sy=talk)]
    return r


BROWS = {"none": None, "up": (-16, 0, 0), "flat": (0, 0, 0), "angry": (4, -16, 0), "sad": (-4, 16, 0), "one": (0, 0, -20)}


def F(eyes="open", mouth_="smile", brows="none", **kw):
    """A face that is finished when it is known on whom it sits: the lids have the colour of the body."""
    return lambda colour: face(eyes, mouth_, brows, **{"lid": tone(colour, .86), **kw})


def face(eyes="open", mouth_="smile", brows="none", look=(0, 0), k=1.0, lid="E0C79F", apart=42, r=30, blush=False, blink=True, talk=None, eye_y=-14, mouth_y=46, mk=None, sweat=False, tears=False, vein=False, left=None, dy=0):
    """[left]: another kind for the left eye, for a wink."""
    out = []
    if blush:
        out += [P(ellipse(s * (apart + 30) * k, (eye_y + 40) * k, 17 * k, 11 * k), "FF7F8E99") for s in (-1, 1)]
    for s in (-1, 1):
        kind = left if left and s < 0 else eyes
        e = one_eye(s * apart * k, eye_y * k, r * k * (1.18 if kind in ("wide", "tear") else 1), kind, look, s, lid)
        out.append(G(e, at=(s * apart * k, eye_y * k), sy=BLINK) if blink and kind in ("open", "tear") else e)
        b = BROWS[brows]
        if b:
            lift, tilt, second = b
            y = (eye_y - r - 17 + lift + (second if s > 0 else 8 if second else 0)) * k
            x = s * apart * k
            out.append(P(poly((x - 24 * k, y - s * tilt * k * .9), (x + 24 * k, y + s * tilt * k * .9), close=False), None, INK, W * 1.45))
    out += mouth(mouth_, 0, mouth_y * k, mk or k, talk)
    if tears:
        out += [streams(apart * k, (eye_y + r * .8) * k, k)]
    if sweat:
        x, y = (apart + r + 16) * k, (eye_y - 34) * k
        out.append(G(P(drop(x, y, 14 * k), TEAR, INK, W * .7, rim=True), at=(x, y), y=[(0, 0), (.6, 46 * k, "<"), (.62, -14 * k, "|"), (1, 0)], a=[(0, 1), (.45, 1), (.6, 0), (.68, 0), (.9, 1), (1, 1)]))
    if vein:
        x, y = (apart + 26) * k, (eye_y - 52) * k
        v = [P(smooth((x + a * 7 * k, y + b * 20 * k), (x + a * 8 * k, y + b * 8 * k), (x + a * 20 * k, y + b * 7 * k)), None, "C7203A", W * .9) for a in (-1, 1) for b in (-1, 1)]
        out.append(G(v, at=(x, y), k=beat(1, 1.35, 2)))
    return G(out, y=dy) if dy else out


def streams(x, y, k=1.0, long=90):
    """Two rivers of tears that run without end."""
    out = []
    for s in (-1, 1):
        cx = s * x
        d = rrect(cx - 11 * k, y, 22 * k, long * k, 10 * k)
        out.append(P(d, TEAR, INK, W * .7))
        out.append(G(G([P(ellipse(cx, y + (i * 44 - 40) * k, 4.5 * k, 12 * k), "FFFFFFC8") for i in range(4)], y=[(0, 0), (1, 44 * k, "-")]), clip=d))
    return out


def spray(x, y, k=1.0, n=3, out_=True):
    """Drops that fly off to both sides."""
    kids = []
    for s in (-1, 1):
        for i in range(n):
            a = math.radians(-20 - 32 * i)
            dx, dy = s * math.cos(a) * 54 * k, math.sin(a) * 54 * k
            h = i / n * .5
            kids.append(G(P(moved(drop(0, 0, 11 * k), x + s * 18 * k, y, 1, s * (110 - i * 32)), TEAR, INK, W * .6, rim=True), at=(x, y), x=[(0, 0), (h, 0), (h + .5, dx, ">"), (1, dx)], y=[(0, 0), (h, 0), (h + .5, dy, ">"), (1, dy)], a=[(0, 0), (h, 0), (h + .06, 1), (h + .4, 1), (h + .5, 0), (1, 0)]))
    return kids


# ---- hands: around 0, 0, the arm comes from below
def hand(kind, colour, s=1):
    c = colour
    f = P(ellipse(0, 0, 23, 22), c, INK, W, rim=True)
    def finger(x0, y0, x1, y1, w=17):
        d = poly((x0, y0), (x1, y1), close=False)
        return [P(d, None, INK, w + 2 * W - 4, rim=True), P(d, None, c, w - 2)]
    if kind == "fist":
        return [f, P(arc(2 * s, 2, 11, 9, 200, 330), None, INK, W * .6)]
    if kind == "up":
        return [finger(-3 * s, -10, -5 * s, -38, 21), f, [P(arc(12 * s, -6 + 10 * i, 9, 5, 100, 260) if s > 0 else arc(-12, -6 + 10 * i, 9, 5, -80, 80), None, INK, W * .55) for i in range(3)]]
    if kind == "down":
        return [finger(-3 * s, 10, -5 * s, 38, 21), f, [P(arc(12 * s, -10 + 10 * i, 9, 5, 100, 260) if s > 0 else arc(-12, -10 + 10 * i, 9, 5, -80, 80), None, INK, W * .55) for i in range(3)]]
    if kind == "point":
        return [finger(4, -8, 6, -44, 18), f]
    if kind == "two":
        return [finger(-7, -10, -16, -44, 16), finger(7, -10, 14, -44, 16), f]
    if kind == "palm":
        return [finger(-14, -8, -19, -32, 15), finger(0, -10, 0, -40, 15), finger(14, -8, 19, -32, 15), finger(-16 * s, 6, -32 * s, -4, 15), P(ellipse(0, 0, 24, 23), c, INK, W, rim=True), P(ellipse(0, -7, 19, 14), c)]
    if kind == "ok":
        return [finger(2, -8, 0, -42, 15), finger(14, -6, 20, -36, 15), f, P(ellipse(-15 * s, -16, 13), None, INK, W + 9, rim=True), P(ellipse(-15 * s, -16, 13), None, c, 9)]
    if kind == "none":
        return []
    raise KeyError(kind)


def arm(sx, sy, bend, end, colour, kind="fist", move=None, wide=15, turn=0, skin=None, in_front=()):
    """From the shoulder over [bend] to [end], a hand at its end. [move]: how far it turns around the shoulder."""
    s = 1 if end[0] >= sx else -1
    g = [tube(smooth((sx, sy), bend, end), colour, wide), put(hand(kind, skin or colour, s), end[0], end[1], 1, turn), list(in_front)]
    return G(g, at=(sx, sy), turn=move) if move else G(g)


POSE = {  # shoulder at 0, 0 on the right side; the left one is its mirror
    "down": ((26, 30), (22, 66)), "hip": ((56, 26), (8, 62)), "up": ((44, -14), (52, -78)), "wide": ((44, 8), (92, -8)), "out": ((40, 20), (80, 30)),
    "wave": ((50, -4), (72, -66)), "face": ((40, 36), (-14, 2)), "chin": ((44, 60), (-34, 48)), "front": ((38, 50), (-22, 46)), "belly": ((44, 52), (-40, 62)), "head": ((66, -30), (4, -92)),
    "low": ((34, 44), (56, 82)), "flex": ((64, 26), (58, -46)), "join": ((44, 66), (-58, 40)), "ear": ((62, -8), (6, -44)),
}


def arms(x, y, colour, left="down", right="down", lh="fist", rh="fist", lm=None, rm=None, wide=15, lt=0, rt=0, lo=(), ro=()):
    """Both arms: the left and the right one of the picture."""
    out = []
    for s, pose, h, m, t, o in ((-1, left, lh, lm, lt, lo), (1, right, rh, rm, rt, ro)):
        if pose is None:
            continue
        b, e = POSE[pose] if isinstance(pose, str) else pose
        out.append(arm(s * x, y, (s * (x + b[0]), y + b[1]), (s * (x + e[0]), y + e[1]), colour, h, m, wide, t, in_front=o))
    return out


def legs(x, y, colour, long=44, shoe=None, wide=15, spread=8, lift=(0, 0)):
    out = []
    for s, u in ((-1, lift[0]), (1, lift[1])):
        fx, fy = s * (x + spread), y + long - u
        out.append(tube(smooth((s * x, y), (s * (x + spread * .7), y + long * .5), (fx, fy)), colour, wide))
        out.append(P(curve(fx - 16 + s * 6, fy + 12, fx - 22 + s * 6, fy - 14, fx + 22 + s * 6, fy - 14, fx + 18 + s * 12, fy + 12) + [("Z",)], shoe or INK, INK, W, rim=True))
    return out


def shade(d, inner, dark="00000022", clip=None):
    return G(P(inner, dark), clip=clip or d)


# ---- who they are. Each gives (what is behind the arms, face middle at 0, 0)
def button(f, colour=RED, r=112, holes=True):
    """A coat button: a rim, a plate, four holes; thread is sewn through the lower two."""
    d = ellipse(0, 0, r)
    dark = tone(colour, .78)
    return [P(d, colour, INK, W + 1, rim=True), G(P(ellipse(-10, -12, r * 1.02), tone(colour, 1.12)), P(ellipse(0, 0, r * .8), colour), clip=d), P(ellipse(0, 0, r * .82), None, dark, 6),
            [P(ellipse(s * r * .3, -r * .62, 6.5), dark) for s in (-1, 1)] if holes else [], P(arc(0, 0, r * .92, r * .92, 200, 250), None, "FFFFFFB0", 7), f(colour)]


def yarn(f, colour=SEA, r=116, loose=True, tail=None):
    """A ball of yarn, and its loose end."""
    d = ellipse(0, 0, r)
    dark, light = tone(colour, .74), tone(colour, 1.18)
    t = tail if tail is not None else smooth((r * .5, r * .82), (r * .9, r * 1.02), (r * 1.25, r * .9), (r * 1.4, r * 1.02))
    strands = [P(arc(-r * .5, -r * .9, r * (.55 + .28 * i), r * (.5 + .26 * i), 10, 120), None, dark, 6) for i in range(1, 6)] + [P(arc(r * 1.0, r * .9, r * (.4 + .25 * i), r * (.42 + .24 * i), 175, 285), None, light, 6) for i in range(0, 4)]
    return [tube(t, colour, 13) if loose else [], P(d, colour, INK, W + 1, rim=True), G(strands, clip=d), P(d, None, INK, W + 1), G(P(ellipse(0, 10, r * .74, r * .62), colour), clip=d), f(colour)]


def needle(f, colour=STEEL, thread=RED, long=262, hair=None):
    """A sewing needle; the thread through its eye is its hair."""
    w = 50
    top = -160
    d = curve(-w * .55, top + 22, -w * .5, top - 22, w * .5, top - 22, w * .55, top + 22, w * 1.25, -60, w * 1.3, 40, w * .8, long * .45, w * .5, long * .7, w * .16, long * .92, 0, long, -w * .16, long * .92, -w * .5, long * .7, -w * .8, long * .45, -w * 1.3, 40, -w * 1.25, -60, -w * .55, top + 22) + [("Z",)]
    h = hair if hair is not None else smooth((0, top + 26), (50, top - 26), (110, top + 6), (120, top + 60), (150, top + 84))
    eye = ellipse(0, top + 30, 13, 22)
    return [P(d, colour, INK, W + 1, rim=True), G(P(curve(-w * 1.3, top, -w * .4, top, -w * .8, 60, 0, long, -w * 1.6, long, -w * 1.6, 0, -w * 1.3, top) + [("Z",)], tone(colour, 1.18)), clip=d), P(d, None, INK, W + 1),
            P(eye, "3A3F46", INK, W * .8), tube(h, thread, 13), f(colour)]


def knot(f, colour=SUN, flex=1.0, tails=True, sway=None):
    """A knot tied into a bow: the loops are its shoulders, the ends its legs."""
    out = []
    dark, deep = tone(colour, .8), tone(colour, .62)
    if tails:
        for s in (-1, 1):
            t = curve(s * 10, 50, s * 30, 90, s * 34, 130, s * 44, 168, s * 60, 156, s * 74, 160, s * 92, 172, s * 84, 120, s * 70, 80, s * 50, 40) + [("Z",)]
            out += [P(t, dark, INK, W + 1, rim=True)]
    for s in (-1, 1):
        a, b = 186 * flex, 84 * flex
        d = curve(s * 40, 0, s * (a * .55), -b * .7, s * (a * .8), -b * 1.45, s * a, -b * 1.1, s * (a + 14), -b * .5, s * (a + 14), b * .5, s * a, b * 1.1, s * (a * .8), b * 1.35, s * (a * .55), b * .7, s * 40, 0) + [("Z",)]
        out.append(G([P(d, colour, INK, W + 1, rim=True), P(curve(s * (a * .66), -b * .62, s * (a * .8), -b * .3, s * (a * .8), b * .3, s * (a * .66), b * .62, s * (a * .9), b * 1.0, s * (a * .97), b * .6, s * (a * .97), 0, s * (a * .97), -b * .6, s * (a * .9), -b * 1.0, s * (a * .66), -b * .62) + [("Z",)], deep),
                      P(smooth((s * 92, -22), (s * a * .62, -b * .4)), None, dark, 6), P(smooth((s * 92, 24), (s * a * .62, b * .42)), None, dark, 6), P(d, None, INK, W + 1)], at=(s * 60, 0), turn=[(q[0], s * q[1], *q[2:]) for q in sway] if sway else None))
    d = rrect(-86, -80, 172, 160, 62)
    return out + [P(d, colour, INK, W + 1, rim=True), G(P(ellipse(-10, -16, 90, 82), tone(colour, 1.14)), P(ellipse(6, 8, 84, 76), colour), clip=d), f(colour)]


def scissors(f, colour=RED, open_=26, blade=STEEL, move=None):
    """A pair of scissors, points up: the rings are its feet, the screw its nose... and a bad temper."""
    out = []
    for s in (-1, 1):
        b = [P(moved(curve(-22, 30, -26, -60, -14, -170, 4, -214, 20, -150, 26, -60, 22, 30) + [("Z",)], 0, 0, 1, 0), blade, INK, W + 1, rim=True), P(poly((4, -200), (8, 10), close=False), None, "FFFFFF90", 6)]
        ring = [P(ellipse(s * 62, 128, 36, 42), None, INK, 24 + 2 * W, rim=True), P(poly((0, 20), (s * 40, 88), close=False), None, INK, 30 + 2 * W, rim=True), P(ellipse(s * 62, 128, 36, 42), None, colour, 24), P(poly((0, 20), (s * 40, 88), close=False), None, colour, 30)]
        m = [(q[0], s * q[1], *q[2:]) for q in move] if move else s * open_ / 2
        out.append(G(b, ring, at=(0, 20), turn=m))
    plate = ellipse(0, 10, 92, 84)
    return out + [P(plate, colour, INK, W + 1, rim=True), G(P(ellipse(-8, 0, 94, 86), tone(colour, 1.12)), P(ellipse(6, 20, 88, 80), colour), clip=plate), f(colour)]


def spool(f, colour=SKY, h=170, w=150):
    """A spool of thread between two discs of wood."""
    body = rrect(-w / 2, -h / 2, w, h, 16)
    dark = tone(colour, .8)
    disc = lambda y: [P(rrect(-w / 2 - 26, y - 17, w + 52, 34, 14), WOOD, INK, W + 1, rim=True), P(poly((-w / 2 - 6, y - 5), (w / 2 - 30, y - 5), close=False), None, "FFFFFF70", 6)]
    return [P(body, colour, INK, W + 1, rim=True), G([P(poly((-w / 2, -h / 2 + 14 + 19 * i), (w / 2, -h / 2 + 20 + 19 * i), close=False), None, dark, 5) for i in range(9)], P(ellipse(0, 6, w * .47, h * .36), colour), clip=body), P(body, None, INK, W + 1), disc(-h / 2 - 12), disc(h / 2 + 12), f(colour)]


def thimble(f, colour="D9B45B", specs=False):
    """A thimble: small, old, knows everything better, and always asks whether one has eaten."""
    d = curve(-104, 92, -96, 20, -92, -30, -78, -70, -62, -118, 62, -118, 78, -70, 92, -30, 96, 20, 104, 92, 60, 112, -60, 112, -104, 92) + [("Z",)]
    dots = [P(ellipse(-60 + 30 * i + (15 if j % 2 else 0), -92 + 17 * j, 4.6), tone(colour, .72)) for j in range(3) for i in range(5) if abs(-60 + 30 * i + (15 if j % 2 else 0)) < 62 + 9 * j]
    out = [P(d, colour, INK, W + 1, rim=True), G(P(curve(-110, 120, -110, -140, -60, -140, -64, 0, -70, 120, -90, 120, -110, 120) + [("Z",)], tone(colour, 1.2)), dots, clip=d), P(curve(-104, 92, -60, 114, 60, 114, 104, 92), None, INK, W + 1),
           P(curve(-100, 72, -60, 94, 60, 94, 100, 72), None, tone(colour, .72), 7), f(colour)]
    if specs:
        out += [P(ellipse(s * 42, -10, 39, 37), "FFFFFF30", INK, W) for s in (-1, 1)] + [P(arc(0, -10, 9, 7, 180, 360), None, INK, W)]
    return out


def patch(f, colour=PLUM, w=210, h=196, seam=CREAM):
    """A patch of cloth with its seam."""
    n = 11
    pts = []
    for (x0, y0), (x1, y1) in (((-w / 2, -h / 2), (w / 2, -h / 2)), ((w / 2, -h / 2), (w / 2, h / 2)), ((w / 2, h / 2), (-w / 2, h / 2)), ((-w / 2, h / 2), (-w / 2, -h / 2))):
        for i in range(n):
            u = i / n
            nx, ny = (y1 - y0), -(x1 - x0)
            q = math.hypot(nx, ny)
            o = 7 if i % 2 else 0
            pts.append((x0 + (x1 - x0) * u + nx / q * o, y0 + (y1 - y0) * u + ny / q * o))
    d = poly(*pts)
    return [P(d, colour, INK, W + 1, rim=True), P(rrect(-w / 2 + 16, -h / 2 + 16, w - 32, h - 32, 8), None, seam, 6, dash=(15, 13)), f(colour)]


def tone(c, k):
    v = [int(c[i:i + 2], 16) for i in (0, 2, 4)]
    if k > 1:
        v = [round(q + (255 - q) * (k - 1) * 1.6) for q in v]
    else:
        v = [round(q * k) for q in v]
    return "".join(f"{max(0, min(255, q)):02X}" for q in v)
