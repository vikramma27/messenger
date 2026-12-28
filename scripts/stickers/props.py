"""What the folk of the sewing box have in their hands and around them. Each thing is made around 0, 0 and laid with put()."""
import math

from draw import G, INK, P, WHITE, arc, beat, curve, drop, ellipse, heart, hops, moved, poly, rrect, smooth, star, swing
from people import CREAM, LEAF, NIGHT, PLUM, RED, ROSE, SEA, SKY, STEEL, SUN, TEAR, W, WOOD, tone, tube

GOLD = "FFD34D"


def o(d, fill, line=INK, w=W, rim=True, **k):
    return P(d, fill, line, w, rim=rim, **k)


def rays(n, r0, r1, colour=GOLD, w=12, turn=0, move=None, a0=0, a1=360):
    kids = []
    for i in range(n):
        a = math.radians(a0 + turn + (a1 - a0) * i / (n if a1 - a0 == 360 else n - 1))
        kids.append(P(poly((r0 * math.cos(a), r0 * math.sin(a)), (r1 * math.cos(a), r1 * math.sin(a)), close=False), None, colour, w, rim=True))
    return G(kids, at=(0, 0), k=move or beat(.92, 1.08, 2))


def burst(r=200, colour=GOLD, n=16, inner=.72, spin=True):
    """A jagged plate behind somebody who is loud."""
    return G(P(star(0, 0, r, n, inner), colour, INK, W, rim=True), at=(0, 0), k=beat(.96, 1.04, 2), turn=swing(4, 1) if spin else None)


def halo(r, colour, n=12):
    """Beams that turn slowly behind a proud one."""
    kids = [P(poly((0, 0), (r * math.cos(math.radians(360 / n * i - 90 / n)), r * math.sin(math.radians(360 / n * i - 90 / n))), (r * math.cos(math.radians(360 / n * i + 90 / n)), r * math.sin(math.radians(360 / n * i + 90 / n)))), tone(colour, 1.25)) for i in range(n)]
    d = ellipse(0, 0, r)
    return [P(d, colour, INK, W, rim=True), G(G(kids, at=(0, 0), turn=[(0, 0), (1, 720 / n, "-")]), clip=d), P(d, None, INK, W)]


def sparkle(x, y, r, colour=GOLD, late=0.0):
    d = curve(0, -r, r * .15, -r * .3, r * .3, -r * .15, r, 0, r * .3, r * .15, r * .15, r * .3, 0, r, -r * .15, r * .3, -r * .3, r * .15, -r, 0, -r * .3, -r * .15, -r * .15, -r * .3, 0, -r) + [("Z",)]
    a, b = (.25 + late) % 1, (.75 + late) % 1
    v = [(0, 1), (.5, .35), (1, 1)] if late == 0 else [(0, .5), (late, 1), (min(.95, late + .45), .35), (1, .5)]
    return G(P(moved(d, x, y), colour, INK, W * .7, rim=True), at=(x, y), k=v)


def confetti(n=18, w=440, h=420, seed=3):
    """Snips of cloth that fall."""
    c = [RED, SUN, LEAF, SEA, SKY, NIGHT, PLUM, ROSE]
    kids = []
    for i in range(n):
        x = -w / 2 + (i * 97 + seed * 31) % w
        late = (i * 37 % 100) / 100
        s = P(moved(rrect(-8, -5, 16, 10, 2) if i % 3 else ellipse(0, 0, 7), x, 0, 1, i * 40), c[i % 8], INK, 4)
        y0, y1 = -h / 2, h / 2
        u = late
        kids.append(G(s, at=(x, 0), y=[(0, y0 + (y1 - y0) * u, "-"), (1 - u, y1, "-"), (min(1, 1 - u + .001), y0, "|"), (1, y0 + (y1 - y0) * u, "-")], turn=[(0, 0), (1, 360 if i % 2 else -360, "-")]))
    return kids


def zzz(x, y, colour=SKY):
    out = []
    for i in range(3):
        s = 15 + i * 8
        z = [P(moved(poly((-s, -s), (s, -s), (-s, s), (s, s), close=False), x + i * 34, y - i * 44), None, INK, 20, rim=True), P(moved(poly((-s, -s), (s, -s), (-s, s), (s, s), close=False), x + i * 34, y - i * 44), None, colour, 9)]
        out.append(G(z, at=(x + i * 34, y - i * 44), a=[(0, 1 if i < 3 else 0), (.7, 1), (.8, 0), (.82 + i * .05, 0), (.88 + i * .05, 1), (1, 1)], y=[(0, 0), (.8, -14, "-"), (.81, 6, "|"), (1, 0)], turn=swing(6, 1, first=1 if i % 2 else -1)))
    return out


def dash_lines(x, y, n=3, long=60, gap=26, way=-1):
    """Speed."""
    return G([P(poly((x, y + i * gap), (x + way * (long - (i % 2) * 20), y + i * gap), close=False), None, INK, 9, rim=True) for i in range(n)], x=[(0, 0), (.5, way * 18), (1, 0)])


def bubble(w, h, tail=(-30, 40), fill=WHITE):
    x0, y0 = -w / 2, -h / 2
    tx, ty = tail
    d = rrect(x0, y0, w, h, 40)
    t = poly((tx * .3 - 20, h / 2 - 8), (tx, h / 2 + ty), (tx * .3 + 22, h / 2 - 8))
    return [P(t, fill, INK, W, rim=True), P(d, fill, INK, W, rim=True), P(poly((tx * .3 - 14, h / 2 - 9), (tx * .3 + 16, h / 2 - 9), (tx * .3, h / 2 + 2)), fill)]


def board(w, h, fill=CREAM, stick=70):
    return [tube(poly((0, h / 2), (0, h / 2 + stick), close=False), WOOD, 14), o(rrect(-w / 2, -h / 2, w, h, 16), fill), P(rrect(-w / 2 + 13, -h / 2 + 13, w - 26, h - 26, 8), None, tone(fill, .7), 5, dash=(12, 11))]


# ---- eating
def steam(x, y, n=3, gap=26):
    return [G(P(smooth((x + (i - (n - 1) / 2) * gap, y), (x + (i - (n - 1) / 2) * gap - 8, y - 16), (x + (i - (n - 1) / 2) * gap + 8, y - 34), (x + (i - (n - 1) / 2) * gap, y - 50)), None, "FFFFFFE0", 9, rim=False), P(smooth((x + (i - (n - 1) / 2) * gap, y), (x + (i - (n - 1) / 2) * gap - 8, y - 16), (x + (i - (n - 1) / 2) * gap + 8, y - 34), (x + (i - (n - 1) / 2) * gap, y - 50)), None, "9AA6AF", 6),
              y=[(0, 0), (.7, -14, "-"), (.71, 10, "|"), (1, 0)], a=[(0, 1), (.4, 1), (.7, 0), (.75, 0), (1, 1)] if i % 2 else [(0, .8), (.2, 1), (.68, 0), (.8, 0), (1, .8)]) for i in range(n)]


def leaf(w=360, h=130):
    """A banana leaf, laid as a plate."""
    d = curve(-w / 2, 0, -w * .42, -h * .55, w * .3, -h * .62, w / 2, 0, w * .3, h * .62, -w * .42, h * .55, -w / 2, 0) + [("Z",)]
    return [o(d, "5FA653"), G([P(smooth((-w * .4 + i * w * .1, 0), (-w * .37 + i * w * .1, s * h * .55)), None, "4B8B42", 4) for i in range(9) for s in (-1, 1)], clip=d), P(poly((-w / 2 + 6, 0), (w / 2 - 12, 0), close=False), None, "8CCB78", 7)]


def rice(r=46):
    return [o(curve(-r, 12, -r, -r * .9, r, -r * .9, r, 12, r * .6, 26, -r * .6, 26, -r, 12) + [("Z",)], WHITE), [P(ellipse(x, y, 5, 2.6), "D9D5CA") for x, y in ((-20, -4), (6, -16), (20, 2), (-4, 10), (-26, 12), (30, 12), (12, 14))]]


def vada(r=26):
    return [o(ellipse(0, 0, r, r * .82), "C67A2E"), o(ellipse(0, -1, r * .3, r * .24), "7A4318", w=5, rim=False)]


def idli(x=0, y=0):
    return [o(ellipse(0, 6, 40, 22), "E9E4D8"), P(ellipse(0, 0, 38, 17), WHITE), P(ellipse(-10, -4, 12, 4), "F1EDE3")]


def bowl(colour=STEEL, inside="C8431F", w=60):
    return [o(curve(-w, -8, -w * .9, 34, w * .9, 34, w, -8) + [("Z",)], colour), o(ellipse(0, -8, w, 15), inside), P(arc(0, -8, w * .8, 9, 190, 300), None, "FFFFFF66", 5)]


def tumbler(drink="7A4A2B"):
    """Coffee in a steel tumbler, standing in its dish."""
    return [o(curve(-52, 26, -44, 58, 44, 58, 52, 26) + [("Z",)], STEEL), o(ellipse(0, 26, 52, 12), tone(STEEL, .82)), o(poly((-34, -54), (34, -54), (27, 34), (-27, 34)), "D4DEE6"), P(poly((-22, -40), (-18, 26), close=False), None, WHITE, 7), o(ellipse(0, -54, 38, 11), tone(STEEL, 1.1)), P(ellipse(0, -53, 28, 7), drink)]


def glass_tea():
    return [o(poly((-28, -44), (28, -44), (21, 40), (-21, 40)), "E9F2F4"), P(poly((-23, -24), (23, -24), (18, 34), (-18, 34)), "C47A3A"), P(poly((-16, -34), (-12, 28), close=False), None, "FFFFFFB0", 6), P(poly((-28, -44), (28, -44), (21, 40), (-21, 40)), None, INK, W)]


def pot(colour="B9652F", top="F7E7B0"):
    """A pot of biryani with its lid a hand high."""
    return [o(curve(-80, -10, -96, 70, -50, 84, 0, 84, 50, 84, 96, 70, 80, -10) + [("Z",)], colour), P(arc(-14, 24, 58, 44, 130, 200), None, tone(colour, 1.3), 9), o(ellipse(0, -10, 84, 22), top), [P(ellipse(x, y, 7, 3.4), c) for x, y, c in ((-46, -12, "E58B2A"), (-16, -18, "7FA845"), (16, -8, "E58B2A"), (44, -14, "C8431F"), (0, -2, "D9B45B"))]]


def spoon():
    return [tube(poly((0, 0), (0, 80), close=False), STEEL, 10), o(ellipse(0, -18, 19, 26), STEEL)]


def cake():
    return [o(rrect(-96, 0, 192, 76, 12), "F4C7D0"), o(rrect(-70, -56, 140, 62, 12), "FBE9C8"), P(curve(-96, 14, -80, 44, -64, 44, -48, 18, -32, 48, -16, 48, 0, 18, 16, 46, 32, 46, 48, 18, 64, 48, 80, 42, 96, 14, 96, 4, -96, 4, -96, 14) + [("Z",)], WHITE), P(rrect(-96, 0, 192, 76, 12), None, INK, W),
            [[o(rrect(x - 6, -100, 12, 46, 4), c), G(o(drop(x, -114, 11), GOLD, w=6), at=(x, -104), k=beat(1, 1.2, 4), turn=swing(8, 3))] for x, c in ((-40, SKY), (0, RED), (40, LEAF))]]


def ladle():
    return [tube(poly((0, 0), (0, -90), close=False), STEEL, 11), o(curve(-26, 0, -26, 34, 26, 34, 26, 0) + [("Z",)], STEEL)]


# ---- the house, work, the road
def phone(w=84, h=150, screen="3E8FCB"):
    return [o(rrect(-w / 2, -h / 2, w, h, 16), "39332F"), P(rrect(-w / 2 + 10, -h / 2 + 12, w - 20, h - 26, 7), screen)]


def pillow(w=220, h=96, colour="DCE8F2"):
    d = curve(-w / 2, -h / 2, -w * .2, -h * .38, w * .2, -h * .38, w / 2, -h / 2, w * .44, -h * .1, w * .44, h * .1, w / 2, h / 2, w * .2, h * .4, -w * .2, h * .4, -w / 2, h / 2, -w * .44, h * .1, -w * .44, -h * .1, -w / 2, -h / 2) + [("Z",)]
    return [o(d, colour), P(moved(d, 0, 0, .82), None, tone(colour, .8), 5, dash=(11, 10))]


def blanket(w=330, h=120, colour=NIGHT):
    d = curve(-w / 2, -h / 2 + 16, -w * .25, -h * .72, w * .25, -h * .4, w / 2, -h / 2 + 10, w / 2 + 8, 0, w / 2 + 4, h / 2, w / 2, h / 2, w * .2, h * .56, -w * .2, h * .46, -w / 2, h / 2, -w / 2 - 6, h / 2, -w / 2 - 8, 0, -w / 2, -h / 2 + 16) + [("Z",)]
    return [o(d, colour), G([P(poly((x, -h), (x + 30, h), close=False), None, tone(colour, 1.25), 14) for x in range(-w // 2, w // 2, 62)], [P(poly((-w, y), (w, y + 10), close=False), None, tone(colour, 1.25), 14) for y in (-20, 34)], clip=d), P(d, None, INK, W)]


def clock(r=62, colour=RED, ring=True, hour=300, minute=30):
    a, b = math.radians(hour - 90), math.radians(minute - 90)
    return [[o(ellipse(s * r * .62, -r * .92, 21, 17), colour) for s in (-1, 1)] if ring else [], [o(poly((s * r * .5, r * .75), (s * r * .75, r * 1.15), close=False), None, w=14) for s in (-1, 1)] if ring else [],
            o(ellipse(0, 0, r), colour), o(ellipse(0, 0, r * .76), WHITE, w=6, rim=False), P(poly((0, 0), (r * .38 * math.cos(a), r * .38 * math.sin(a)), close=False), None, INK, 9), P(poly((0, 0), (r * .58 * math.cos(b), r * .58 * math.sin(b)), close=False), None, INK, 7), P(ellipse(0, 0, 5), INK)]


def moon(r=60):
    return [o(curve(r * .3, -r, -r * .5, -r * 1.0, -r, -r * .4, -r, r * .1, -r, r * .8, -r * .1, r * 1.2, r * .75, r * .72, r * .1, r * .7, -r * .35, r * .3, -r * .3, -r * .15, -r * .27, -r * .55, 0, -r * .85, r * .3, -r) + [("Z",)], GOLD)]


def sun(r=54, f=None):
    return [rays(12, r + 16, r + 42, SUN, 14), o(ellipse(0, 0, r), GOLD), f("FFD34D") if f else None]


def laptop(w=190, h=120, screen="DCE8F2"):
    return [o(rrect(-w / 2, -h, w, h, 12), "59636C"), P(rrect(-w / 2 + 12, -h + 12, w - 24, h - 24, 6), screen), o(poly((-w / 2 - 6, 0), (w / 2 + 6, 0), (w / 2 + 26, 22), (-w / 2 - 26, 22)), "A9B6C1")]


def lap_back(w=200, h=126):
    """A laptop seen from behind: somebody sits at it."""
    return [o(rrect(-w / 2, -h, w, h, 14), "A9B6C1"), o(ellipse(0, -h / 2, 13), "DCE8F2", w=6, rim=False), o(rrect(-w / 2 - 18, -6, w + 36, 18, 8), "8796A3")]


def books(n=4, w=150):
    c = [RED, SEA, SUN, NIGHT, ROSE, LEAF]
    return [[o(rrect(-w / 2 + (9 if i % 2 else -5), -i * 32 - 30, w, 30, 6), c[i % 6]), P(rrect(-w / 2 + (9 if i % 2 else -5) + w - 34, -i * 32 - 24, 30, 18, 3), CREAM)] for i in range(n)]


def paper(w=120, h=150, marks=4, red=None):
    out = [o(rrect(-w / 2, -h / 2, w, h, 8), WHITE), [P(poly((-w / 2 + 18, -h / 2 + 34 + i * 24), (w / 2 - 18 - (i % 2) * 20, -h / 2 + 34 + i * 24), close=False), None, "B9C6D2", 7) for i in range(marks)]]
    return out


def bag(colour=SKY):
    return [o(arc(0, -44, 34, 34, 180, 360), None, w=16), P(arc(0, -44, 34, 34, 180, 360), None, "59636C", 7), o(rrect(-78, -44, 156, 112, 18), colour), P(rrect(-60, -26, 120, 76, 8), None, tone(colour, .75), 6, dash=(12, 11)), o(rrect(-16, -8, 32, 24, 6), GOLD, w=6, rim=False)]


def suitcase(colour=SEA):
    return [o(rrect(-26, -96, 52, 40, 12), None, w=17), P(rrect(-26, -96, 52, 40, 12), None, "59636C", 8), o(rrect(-62, -64, 124, 140, 20), colour), [P(poly((x, -46), (x, 58), close=False), None, tone(colour, .75), 7) for x in (-28, 0, 28)], [o(ellipse(x, 80, 11), "39332F", w=5) for x in (-38, 38)]]


def auto():
    """A three-wheeler."""
    return [o(curve(-120, 60, -126, -10, -110, -84, -70, -92, 60, -92, 86, -88, 112, -20, 128, 0, 134, 30, 130, 60) + [("Z",)], GOLD), o(curve(-112, -40, -106, -92, -70, -102, 62, -102, 84, -100, 92, -74, 98, -46) + [("Z",)], "39332F"),
            o(poly((40, -44), (92, -44), (112, -2), (40, -2)), "CFE6F2"), o(rrect(-84, -34, 98, 64, 10), "4A3B32"), P(poly((-122, 34), (130, 34), close=False), None, "3F9A4B", 12), [[o(ellipse(x, 64, 27), "39332F"), G(P(ellipse(x, 64, 11), STEEL), P(poly((x - 10, 64), (x + 10, 64), close=False), None, INK, 4), at=(x, 64), turn=[(0, 0), (1, 720, "-")])] for x in (-74, 92)], o(ellipse(124, 14, 9), WHITE, w=5)]


def bus(colour=RED):
    return [o(rrect(-170, -92, 340, 160, 24), colour), [o(rrect(-146 + i * 62, -66, 48, 48, 8), "CFE6F2", w=7, rim=False) for i in range(4)], o(rrect(106, -66, 48, 100, 8), "CFE6F2", w=7, rim=False), P(poly((-164, 8), (100, 8), close=False), None, CREAM, 12), [[o(ellipse(x, 70, 30), "39332F"), G(P(ellipse(x, 70, 12), STEEL), P(poly((x - 11, 70), (x + 11, 70), close=False), None, INK, 4), at=(x, 70), turn=[(0, 0), (1, 720, "-")])] for x in (-98, 98)]]


def train(colour=SKY):
    return [o([("M", -190, 66), ("L", -190, -62), ("C", -190, -76, -180, -84, -166, -84), ("L", 60, -84), ("C", 130, -84, 188, -10, 192, 40), ("L", 192, 66), ("Z",)], colour), P(poly((-184, 26), (188, 26), close=False), None, CREAM, 13), [o(rrect(-166 + i * 66, -58, 48, 46, 8), "FFF2C4", w=7, rim=False) for i in range(3)], o(poly((62, -58), (104, -58), (142, -12), (62, -12)), "CFE6F2", w=7, rim=False), P(poly((-200, 84), (200, 84), close=False), None, INK, 10, rim=True), [o(ellipse(x, 70, 15), "39332F", w=6) for x in (-140, -90, 90, 140)]]


def pin(colour=RED):
    return [o(curve(0, 70, -14, 34, -52, 6, -52, -34, -52, -100, 52, -100, 52, -34, 52, 6, 14, 34, 0, 70) + [("Z",)], colour), o(ellipse(0, -36, 20), WHITE, w=7, rim=False)]


def umbrella(colour=PLUM):
    d = curve(-120, 0, -116, -104, 116, -104, 120, 0, 100, -20, 60, -20, 40, 0, 20, -20, -20, -20, -40, 0, -60, -20, -100, -20, -120, 0) + [("Z",)]
    return [tube(smooth((0, -76), (0, 60), (0, 96), (18, 110), (32, 94)), WOOD, 9), o(d, colour), P(smooth((-40, -2), (-26, -50), (0, -78)), None, tone(colour, .75), 6), P(smooth((40, -2), (26, -50), (0, -78)), None, tone(colour, .75), 6)]


def rain(w=440, h=300, n=14):
    kids = []
    for i in range(n):
        x = -w / 2 + (i * 83) % w
        u = (i * 29 % 100) / 100
        kids.append(G(P(poly((x, 0), (x - 8, 26), close=False), None, TEAR, 8), y=[(0, -h / 2 + h * u, "-"), (1 - u, h / 2, "-"), (min(1, 1.001 - u), -h / 2, "|"), (1, -h / 2 + h * u, "-")]))
    return kids


def cloud(k=1.0, colour="E8EEF3"):
    d = curve(-90, 34, -130, 30, -124, -24, -84, -20, -84, -66, -20, -76, -4, -40, 20, -70, 74, -54, 70, -16, 116, -22, 124, 32, 86, 34) + [("Z",)]
    return [o(moved(d, 0, 0, k), colour)]


def signpost(colour=SUN):
    return [tube(poly((0, 0), (0, 150), close=False), WOOD, 16), o(poly((-100, -40), (84, -40), (124, 0), (84, 40), (-100, 40)), colour)]


def fire(k=1.0):
    a = curve(0, -96, 16, -50, 62, -30, 58, 24, 56, 66, 24, 78, 0, 78, -24, 78, -58, 64, -58, 20, -58, -10, -34, -20, -30, -46, -14, -34, -6, -60, 0, -96) + [("Z",)]
    b = curve(0, -96, 26, -58, 54, -20, 58, 20, 60, 66, 24, 78, 0, 78, -24, 78, -54, 62, -58, 24, -62, -20, -24, -30, -36, -60, -10, -44, -14, -70, 0, -96) + [("Z",)]
    v = [(0, 0), (.25, 1), (.5, 0), (.75, 1), (1, 0)]
    return [P(moved(a, 0, 0, k), "F2742B", INK, W, rim=True, more=[moved(b, 0, 0, k)], morph=v), P(moved(a, 0, 26 * k, .55 * k), GOLD, more=[moved(b, 0, 26 * k, .58 * k)], morph=v)]


def flower(c=ROSE, r=22, middle=GOLD, n=6):
    return [[o(ellipse(r * math.cos(6.283 * i / n), r * math.sin(6.283 * i / n), r * .62), c, w=6) for i in range(n)], o(ellipse(0, 0, r * .52), middle, w=5, rim=False)]


def garland(w, sag, n=11, c=("F2A93B", "E2553D")):
    pts = [(-w / 2 + w * i / (n - 1), sag * (1 - (2 * i / (n - 1) - 1) ** 2)) for i in range(n)]
    return [P(smooth(*pts), None, "4B8B42", 8), [o(ellipse(x, y, w / n * .52), c[i % len(c)], w=6) for i, (x, y) in enumerate(pts)]]


def crown():
    return [o(poly((-58, 26), (-66, -36), (-30, -8), (0, -50), (30, -8), (66, -36), (58, 26)), GOLD), [o(ellipse(x, y, 7), RED, w=4, rim=False) for x, y in ((-36, 12), (0, 8), (36, 12))]]


def shades(k=1.0):
    return [P(moved(poly((-88, -34), (88, -34), close=False), 0, 0, k), None, INK, 13 * k), [P(moved(curve(s * 8, -34, s * 8, 14, s * 30, 22, s * 46, 22, s * 74, 22, s * 80, -4, s * 80, -34) + [("Z",)], 0, 0, k), "1D1A18", INK, W) for s in (-1, 1)], [P(moved(poly((s * 44 - 16, -20), (s * 44 - 26, 4), close=False), 0, 0, k), None, "FFFFFF88", 8 * k) for s in (-1, 1)]]


def gift(c=SKY, r=RED):
    return [o(rrect(-60, -30, 120, 96, 8), c), o(rrect(-70, -52, 140, 34, 8), tone(c, 1.2)), o(rrect(-12, -52, 24, 118, 2), r, w=6, rim=False), [o(curve(0, -54, s * 14, -100, s * 58, -96, s * 50, -66, s * 40, -52, s * 16, -50, 0, -54) + [("Z",)], r) for s in (-1, 1)]]


def balloon(c, string=110, k=1.0):
    return [P(smooth((0, 58 * k), (8, 58 * k + string * .4), (-6, 58 * k + string)), None, INK, 5, rim=True), o(poly((-9, 60 * k), (9, 60 * k), (0, 46 * k)), c), o(ellipse(0, 0, 42 * k, 52 * k), c), P(arc(0, 0, 28 * k, 36 * k, 190, 250), None, "FFFFFFB0", 8)]


def trophy():
    return [[o(arc(s * 56, -40, 28, 30, -90, 90) if s > 0 else arc(-56, -40, 28, 30, 90, 270), None, w=20) for s in (-1, 1)], [P(arc(s * 56, -40, 28, 30, -90, 90) if s > 0 else arc(-56, -40, 28, 30, 90, 270), None, GOLD, 9) for s in (-1, 1)], o(poly((-12, 30), (12, 30), (20, 66), (-20, 66)), SUN), o(curve(-62, -84, -60, 10, -30, 40, 0, 40, 30, 40, 60, 10, 62, -84) + [("Z",)], GOLD), P(poly((-40, -66), (-32, -10), close=False), None, "FFFFFFB0", 9), o(rrect(-48, 64, 96, 26, 6), WOOD)]


def bat(k=1.0):
    return [tube(poly((0, -150 * k), (0, -84 * k), close=False), "39332F", 16), o(moved(curve(-26, -84, -30, 80, -26, 100, 0, 100, 26, 100, 30, 80, 26, -84) + [("Z",)], 0, 0, k), "E3B878"), P(moved(poly((0, -70), (0, 84), close=False), 0, 0, k), None, "C9954F", 6)]


def ball(r=24, c="C7203A"):
    return [o(ellipse(0, 0, r), c), P(arc(0, 0, r * .4, r * .9, -80, 80), None, WHITE, 3.5, dash=(4, 5)), P(arc(0, 0, r * .4, r * .9, 100, 260), None, WHITE, 3.5, dash=(4, 5))]


def stumps(broken=False):
    return [[G(tube(poly((x, -70), (x, 70), close=False), "E3B878", 13), at=(x, 70), turn=t if broken else 0) for x, t in ((-30, -24), (0, 4), (30, 28))], [] if broken else [tube(poly((-32, -78), (-2, -78), close=False), "E3B878", 8), tube(poly((2, -78), (32, -78), close=False), "E3B878", 8)]]


def helmet(c=SKY):
    return [o(curve(-92, 6, -96, -110, 96, -110, 92, 6, 60, -8, -60, -8, -92, 6) + [("Z",)], c), o(poly((-70, -8), (112, -2), (108, 14), (-70, 6)), tone(c, .8))]


def lamp(k=1.0):
    """A clay lamp with its flame."""
    return [G(o(moved(drop(0, 0, 16), 58 * k, -46 * k, k * 1.2), GOLD), P(moved(drop(0, 3, 8), 58 * k, -44 * k, k), "F2742B"), at=(58 * k, -26 * k), k=beat(.95, 1.15, 3), turn=swing(6, 2)), o(moved(curve(-76, -10, -60, 56, 40, 56, 58, 16, 72, -14, 40, -14, -76, -10) + [("Z",)], 0, 0, k), "C4622D"), P(moved(curve(-60, -10, -30, 8, 30, 4, 54, -14) + [("Z",)], 0, 0, k), "7A3514"), P(moved(poly((-46, 18), (30, 18), close=False), 0, 0, k), None, GOLD, 7, dash=(1, 14))]


def rocket(c=RED):
    return [tube(poly((0, 30), (0, 120), close=False), WOOD, 7), o(rrect(-20, -40, 40, 80, 6), c), o(poly((-26, -38), (26, -38), (0, -84)), GOLD), P(poly((-18, -14), (18, -2), close=False), None, CREAM, 9), P(poly((-18, 12), (18, 24), close=False), None, CREAM, 9)]


def bang(r=90, c=(GOLD, RED, SKY), late=0.0):
    """Fireworks."""
    kids = []
    for i in range(12):
        a = 6.283 * i / 12
        kids.append(P(poly((r * .35 * math.cos(a), r * .35 * math.sin(a)), (r * math.cos(a), r * math.sin(a)), close=False), None, c[i % len(c)], 10, rim=True))
        kids.append(P(ellipse(r * 1.2 * math.cos(a), r * 1.2 * math.sin(a), 6), c[(i + 1) % len(c)], rim=True))
    v = [(0, 1), (.35, 1.08), (.5, 1.12), (.52, .05, "|"), (.8, 1, ">"), (1, 1)] if not late else [(0, 1), (.15, 1.1), (.17, .05, "|"), (.5, 1, ">"), (1, 1)]
    a_ = [(0, 1), (.35, 1), (.5, 0), (.54, 0), (.6, 1), (1, 1)] if not late else [(0, 1), (.15, 0), (.18, 0), (.26, 1), (1, 1)]
    return G(kids, at=(0, 0), k=v, a=a_)


def pongal_pot():
    d = curve(-70, -50, -120, -10, -112, 90, 0, 92, 112, 90, 120, -10, 70, -50) + [("Z",)]
    foam = curve(-78, -50, -100, -92, -50, -104, -34, -84, -20, -120, 26, -116, 32, -86, 54, -106, 98, -84, 78, -50, 84, -20, 56, -14, 50, -38, 20, -30, -20, -26, -40, -40, -52, 6, -86, 0, -78, -50) + [("Z",)]
    foam2 = curve(-78, -50, -104, -104, -50, -116, -34, -94, -20, -134, 26, -130, 32, -96, 54, -118, 102, -96, 78, -50, 88, 6, 56, 10, 50, -34, 20, -22, -20, -20, -40, -34, -54, 30, -88, 24, -78, -50) + [("Z",)]
    return [o(d, "C4622D"), P(arc(-20, 20, 66, 50, 120, 190), None, "E08A52", 10), [P(smooth((-104 + i * 23, 34), (-93 + i * 23, 46), (-81 + i * 23, 34)), None, WHITE, 6) for i in range(9)], o(rrect(-82, -64, 164, 24, 12), "D9763C"), P(foam, WHITE, INK, W, rim=True, more=[foam2], morph=beat(0, 1, 1))]


def cane(h=300, turn=0):
    """Sugar cane."""
    return G([tube(poly((0, 0), (0, -h), close=False), "8E5A93", 20), [P(poly((-10, -h * i / 6), (10, -h * i / 6), close=False), None, INK, 6) for i in range(1, 6)], [o(curve(0, -h, s * 30, -h - 60, s * 70, -h - 60, s * 96, -h - 10, s * 60, -h - 36, s * 30, -h - 30, 0, -h) + [("Z",)], LEAF) for s in (-1, 1)], o(curve(0, -h, -14, -h - 60, 0, -h - 90, 8, -h - 104, 18, -h - 60, 14, -h - 30, 0, -h) + [("Z",)], LEAF)], at=(0, 0), turn=turn)


def crescent_lantern(c=SUN):
    return [P(poly((0, -120), (0, -78), close=False), None, INK, 6, rim=True), o(poly((-26, -78), (26, -78), (0, -98)), WOOD), o(poly((-34, -72), (34, -72), (46, 10), (26, 40), (-26, 40), (-46, 10)), c), G(P(ellipse(0, -14, 24, 34), "FFF2C4"), at=(0, -14), k=beat(.8, 1.1, 2)), P(poly((0, -72), (0, 40), close=False), None, INK, 5), P(poly((-40, -30), (40, -30), close=False), None, INK, 5), P(poly((-34, -72), (34, -72), (46, 10), (26, 40), (-26, 40), (-46, 10)), None, INK, W), o(rrect(-20, 40, 40, 14, 5), WOOD)]


def tree():
    return [o(rrect(-18, 110, 36, 44, 5), WOOD), [o(poly((0, y - 90), (w, y + 20), (-w, y + 20)), "2F8F57") for w, y in ((110, 96), (88, 36), (62, -22))], [G(o(ellipse(x, y, 11), c, w=5, rim=False), at=(x, y), k=[(0, 1), (.5, .7 if i % 2 else 1.2), (1, 1)]) for i, (x, y, c) in enumerate(((-54, 92, RED), (10, 98, GOLD), (62, 90, SKY), (-34, 36, GOLD), (30, 40, RED), (0, -10, SKY)))], o(star(0, -120, 34), GOLD)]


def santa_hat():
    return [o(curve(-74, 10, -60, -80, 0, -110, 70, -84, 100, -60, 96, -30, 92, -10, 70, -40, 60, -30, 72, 10) + [("Z",)], "D7263D"), o(rrect(-86, 0, 172, 34, 17), WHITE), o(ellipse(92, -4, 19), WHITE)]


def splash(c, r=60, seed=1):
    pts = []
    for i in range(18):
        q = r * (1.0 + (.35 if i % 2 else -.12) * (1 + ((i * 7 + seed * 5) % 5) / 6))
        pts.append((q * math.cos(6.283 * i / 18), q * math.sin(6.283 * i / 18)))
    return [o(smooth(*pts, close=True), c), P(ellipse(-r * .3, -r * .35, r * .18, r * .12), "FFFFFF99")]


def rangoli(r=120):
    out = []
    for i, (q, n, c) in enumerate(((1, 12, "F2A93B"), (.76, 12, "E2553D"), (.54, 8, "FFFFFF"), (.34, 6, "A35EAE"))):
        out.append([o(ellipse(r * q * math.cos(6.283 * j / n), r * q * math.sin(6.283 * j / n), r * .2, r * .2), c, w=5, rim=i == 0) for j in range(n)])
    return [o(ellipse(0, 0, r * 1.05), "4B8B42")] + out + [o(ellipse(0, 0, r * .18), GOLD, w=5, rim=False)]


def popcorn():
    return [[o(ellipse(x, y, 19, 17), "FFF6D9", w=6) for x, y in ((-34, -44), (-8, -58), (22, -54), (40, -40), (6, -42))], o(poly((-54, -34), (54, -34), (40, 60), (-40, 60)), WHITE), G([P(poly((x, -34), (x + 16, -34), (x * .74 + 12, 60), (x * .74, 60)), RED) for x in (-50, -14, 22)], clip=poly((-54, -34), (54, -34), (40, 60), (-40, 60))), P(poly((-54, -34), (54, -34), (40, 60), (-40, 60)), None, INK, W)]


def megaphone(c=RED):
    return [tube(smooth((-10, 20), (-6, 54), (16, 54), (18, 18)), WOOD, 10), o(poly((-46, -18), (60, -62), (60, 62), (-46, 18)), c), o(ellipse(60, 0, 18, 62), CREAM), o(rrect(-66, -20, 26, 40, 8), WOOD)]


def white_flag():
    f1 = [("M", 0, -150), ("C", 40, -170, 80, -126, 130, -150), ("L", 130, -62), ("C", 80, -40, 40, -84, 0, -64), ("Z",)]
    f2 = [("M", 0, -150), ("C", 40, -126, 80, -170, 130, -146), ("L", 130, -58), ("C", 80, -84, 40, -40, 0, -64), ("Z",)]
    return [tube(poly((0, 0), (0, -156), close=False), WOOD, 10), P(f1, WHITE, INK, W, rim=True, more=[f2], morph=beat(0, 1, 2))]


def glass():
    """A magnifying glass."""
    return [tube(poly((34, 34), (82, 82), close=False), WOOD, 18), o(ellipse(0, 0, 48), "DDF0F7AA", w=14), P(ellipse(0, 0, 44), None, STEEL, 8), P(arc(0, 0, 28, 28, 190, 260), None, WHITE, 8)]


def broken_heart(k=1.0):
    l = curve(0, -36, -22, -84, -84, -80, -88, -28, -90, 20, -36, 50, 0, 84, 12, 60, -16, 40, 6, 20, -18, 0, 10, -14, 0, -36) + [("Z",)]
    r = curve(0, -36, 22, -84, 84, -80, 88, -28, 90, 20, 36, 50, 0, 84, 12, 60, -16, 40, 6, 20, -18, 0, 10, -14, 0, -36) + [("Z",)]
    return [G(o(moved(l, 0, 0, k), "E23B4E"), at=(0, 84 * k), turn=beat(-6, -14, 1)), G(o(moved(r, 0, 0, k), "E23B4E"), at=(0, 84 * k), turn=beat(6, 14, 1))]


def bandage():
    return [o(moved(rrect(-34, -12, 68, 24, 12), 0, 0, 1, -30), "F3D3A6", w=6), P(moved(rrect(-12, -10, 24, 20, 3), 0, 0, 1, -30), "E6BE88")]


def cheer(c=SUN):
    """A tuft of cut wool to shake."""
    return [[tube(poly((0, 0), (36 * math.cos(a / 10 * 6.283), 36 * math.sin(a / 10 * 6.283)), close=False), c, 10) for a in range(10)], o(ellipse(0, 0, 14), c, w=6, rim=False)]


def tick(c=LEAF, w=30):
    p = poly((-60, 4), (-16, 48), (66, -50), close=False)
    return [P(p, None, INK, w + 18, rim=True), P(p, None, c, w)]


def cross(c=RED, r=50, w=30):
    a, b = poly((-r, -r), (r, r), close=False), poly((r, -r), (-r, r), close=False)
    return [P(a, None, INK, w + 18, rim=True), P(b, None, INK, w + 18, rim=True), P(a, None, c, w), P(b, None, c, w)]


def dosa(w=300):
    d = curve(-w / 2, 22, -w * .3, -60, w * .3, -60, w / 2, 22, w * .3, 44, -w * .3, 44, -w / 2, 22) + [("Z",)]
    return [o(d, "E0A145"), G([P(ellipse(-w * .34 + i * w * .1, -14 + (i * 13) % 34, 12, 6), "C27F2B") for i in range(8)], P(smooth((-w * .4, 14), (0, -22), (w * .4, 14)), None, "F3C77A", 8), clip=d), P(d, None, INK, W)]


def house(c=CREAM, r=RED):
    return [o(rrect(-86, -30, 172, 126, 8), c), o(poly((-112, -22), (0, -112), (112, -22)), r), o(rrect(-24, 24, 48, 72, 6), WOOD, w=7, rim=False), [o(rrect(x, -8, 38, 34, 5), "CFE6F2", w=6, rim=False) for x in (-72, 34)]]


def nightcap(c=SKY):
    return [o(curve(-70, 14, -60, -64, 0, -96, 62, -76, 110, -60, 116, -20, 124, 10, 92, -16, 60, -24, 70, 14) + [("Z",)], c), o(rrect(-80, 2, 160, 28, 14), WHITE), o(ellipse(124, 16, 16), WHITE)]


def party_hat(c=PLUM):
    return [o(poly((-48, 30), (48, 30), (0, -86)), c), P(poly((-32, 0), (26, -22), close=False), None, GOLD, 9), P(poly((-40, 24), (38, 0), close=False), None, WHITE, 9), o(ellipse(0, -90, 15), GOLD)]


def tie(c=RED):
    return [o(poly((-12, 0), (12, 0), (8, 18), (18, 66), (0, 86), (-18, 66), (-8, 18)), c, w=7)]


def money(c="8CC79A"):
    return [o(rrect(-42, -24, 84, 48, 6), c, w=7), P(ellipse(0, 0, 13), tone(c, .75)), P(rrect(-34, -16, 68, 32, 3), None, tone(c, .75), 4)]


def web(r=70):
    a = [(-90 + 30 * i) for i in range(4)]
    return [[P(poly((0, 0), (r * math.cos(math.radians(q)), -r * math.sin(math.radians(q))), close=False), None, "8A94A0", 5) for q in (0, 30, 60, 90)], [P(smooth(*[(r * u * math.cos(math.radians(q)), -r * u * math.sin(math.radians(q))) for q in (0, 30, 60, 90)]), None, "8A94A0", 5) for u in (.35, .65, .95)]]


def plane(c=WHITE):
    return [o(curve(-150, -10, -120, -34, 90, -40, 130, -34, 176, -26, 176, 12, 130, 20, 80, 26, -110, 30, -150, -10) + [("Z",)], c), o(poly((-150, -10), (-176, -76), (-138, -76), (-96, -26)), RED), o(poly((20, -4), (-46, 74), (-8, 74), (72, -4)), tone(SKY, 1.1)), [P(ellipse(-80 + i * 34, -10, 8), "6FA9CC") for i in range(6)], o(curve(118, -30, 140, -30, 160, -24, 168, -8, 150, -8, 130, -10, 118, -12, 116, -18, 116, -24, 118, -30) + [("Z",)], "6FA9CC", w=6, rim=False)]


def map_sheet():
    return [o(poly((-96, -50), (-32, -66), (32, -50), (96, -66), (96, 50), (32, 66), (-32, 50), (-96, 66)), "F3E9C8"), P(poly((-32, -66), (-32, 50), close=False), None, tone("F3E9C8", .8), 6), P(poly((32, -50), (32, 66), close=False), None, tone("F3E9C8", .8), 6), P(smooth((-76, 34), (-40, -6), (0, 24), (40, -20)), None, RED, 7, dash=(12, 11)), P(poly((52, -42), (74, -20), close=False), None, RED, 8), P(poly((74, -42), (52, -20), close=False), None, RED, 8)]


def television(screen="8CC79A"):
    return [o(poly((-40, 70), (40, 70), (54, 92), (-54, 92)), "59636C"), o(rrect(-110, -70, 220, 142, 14), "39332F"), P(rrect(-96, -56, 192, 114, 6), screen)]


def duck():
    return [o(curve(-70, 10, -60, 60, 60, 66, 74, 10, 84, -6, 40, -4, 34, 0, 60, -30, 40, -84, 0, -74, -34, -64, -28, -24, -14, -4, -40, 6, -60, -10, -84, -20, -80, 0, -74, 4, -70, 10) + [("Z",)], GOLD), o(curve(-28, -44, -60, -50, -62, -30, -50, -24, -44, -20, -34, -22, -26, -28) + [("Z",)], "F2742B", w=7), P(ellipse(-4, -48, 7), INK), P(smooth((-20, 30), (14, 44), (44, 22)), None, tone(GOLD, .75), 7)]
