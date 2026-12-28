"""Puts a figure on its feet: body, arms, legs, and how it moves as a whole."""
from draw import G, INK, P, WHITE, beat, flat, hops, shiver, swing
from people import (F, LEAF, NIGHT, PLUM, RED, ROSE, SEA, SKY, STEEL, SUN, W, arms, button, knot, legs, needle, patch, put, scissors, spool, thimble, yarn)

# body, own colour, shoulder, where the legs begin, how far down the feet are
WHO = {
    "button": (button, RED, (102, 12), (40, 98), 150), "yarn": (yarn, SEA, (106, 12), (40, 102), 152), "needle": (needle, STEEL, (56, 26), None, 262),
    "knot": (knot, SUN, (84, 34), None, 172), "scissors": (scissors, RED, (84, 28), None, 190), "spool": (spool, SKY, (84, 18), (50, 112), 164),
    "thimble": (thimble, "D9B45B", (94, 14), (50, 104), 156), "patch": (patch, PLUM, (100, 16), (50, 100), 152),
}


SIZE = {"needle": .98, "scissors": 1.0, "knot": 1.1}


def fig(who, f, x=256, y=None, k=None, a=None, l=True, colour=None, turn=0, move=None, over=None, under=None, foot=None, skin=None, lift=(0, 0), **body):
    """[f]: the face; [a]: words for arms(), or None for none; [over], [under]: things that move along, made around the middle of the face."""
    make, own, (sx, sy), leg, down = WHO[who]
    c = colour or own
    k = k or SIZE.get(who, 1.22)
    y = y or {"needle": 216, "scissors": 230, "knot": 208}.get(who, 196)
    feet = legs(leg[0], leg[1], c, lift=lift) if leg and l else []
    n = [under or [], feet, make(f, c, **body), arms(sx, sy, skin or c, **a) if a else [], over or []]
    g = put(G(*n), x, y, k, turn)
    return G(g, at=(x, y + (down if foot is None else foot) * k), **(move or {}))


# how one moves; every one ends where it began
def breathe(d=.025):
    return dict(sy=beat(1, 1 + d), sx=beat(1, 1 - d * .6))


def jump(h=34, n=1):
    v = [(0, 1)]
    w = [(0, 1)]
    for i in range(n):
        a, s = i / n, 1 / n
        v += [(a + .12 * s, .88), (a + .35 * s, 1.07), (a + .62 * s, 1.03), (a + .74 * s, .9), (a + s, 1)]
        w += [(a + .12 * s, 1.09), (a + .35 * s, .95), (a + .62 * s, .98), (a + .74 * s, 1.08), (a + s, 1)]
    y = [(0, 0)]
    for i in range(n):
        a, s = i / n, 1 / n
        y += [(a + .14 * s, 0), (a + .42 * s, -h, ">"), (a + .68 * s, 0, "<"), (a + s, 0)]
    return dict(sy=v, sx=w, y=y)


def rock(d=5, n=1, first=1):
    return dict(turn=swing(d, n, first=first))


def shake(d=6, n=8, a=0.0, b=1.0):
    return dict(x=shiver(d, n, a, b))


def nod(n=2):
    return dict(sy=beat(1, .93, n), sx=beat(1, 1.035, n))


def droop():
    return dict(sy=[(0, 1), (.5, .94), (1, 1)], sx=[(0, 1), (.5, 1.03), (1, 1)])


class Cap:
    """The word of a sticker. Where it stands and how large it is, is decided when all of the sticker is known: see laid()."""

    def __init__(self, text, size, fill, move):
        self.text, self.size, self.fill, self.move = text, size, fill, move


def cap(text, y=446, size=88, fill=WHITE, move=None, x=256, room=470):
    return Cap(text, max(size, 84), fill, move)


# The smallest letters of a word, in the points of a sticker (512 wide). In a chat it is 120 dp or more wide: these are 8 dp there, higher than the
# small letters of a message of 15 sp (7.6 dp).
LEAST = 34.2
WISH = 40  # 9.4 dp: from here on the letters need not be larger, and one line is better than two
EDGE = 22  # what the dark and the white line add around the letters
FREE = 6  # between the figure and its word
SMALL = {"Tamil": "\u0baa", "Devanagari": "\u092a", "Bangla": "\u09aa", "Telugu": "\u0c30", "Kannada": "\u0cb0", "Malayalam": "\u0d2a", "Gujarati": "\u0aaa", "Gurmukhi": "\u0a2a"}


def low(text, wide):
    """How high the small letters of these words are at size 100: the x of Latin ones, a capital where all are capitals, the letter pa of an Indian script."""
    from draw import outline, script_of
    n = script_of(text)
    q = SMALL[n] if n != "Tamil" or any("\u0b80" <= c <= "\u0bff" for c in text) else "x" if any(c.islower() for c in text) else "H"
    key = (n, q, wide)
    if key not in HIGH:
        _, _, t, _, b = outline(q, 100, wide=wide)
        HIGH[key] = b - t
    return HIGH[key]


HIGH = {}


def laid(c):
    """The word in one line or two, each as large as it can be: the path around 0, 0, its width and height without lines, and how high its small letters are."""
    from draw import moved, outline
    room = (512 - 8 - 2 * EDGE) / {"pop": 1.1, "beat": 1.06, "shake": 1.03}.get(c.move, 1)
    parts = c.text.split(" ")
    ways = [[c.text]] + [[" ".join(parts[:i]), " ".join(parts[i:])] for i in range(1, len(parts))]
    best = None
    for lines in ways:
        for wide in (100, 82):
            o = [outline(q, 100, wide=wide) for q in lines]
            size = min(c.size, *(100 * room / (r - l) for _, l, _, r, _ in o))
            high = low(c.text, wide) * size / 100
            tall = sum((b - t) * size / 100 for _, _, t, _, b in o) + 16 * (len(o) - 1)
            # As few lines and as wide letters as will do for letters that are read at a glance; when nothing does, the highest letters.
            rank = (high >= WISH, high if high < WISH else 99 - len(lines), wide)
            if best is None or rank > best[0] or rank == best[0] and high > best[1]:
                best = (rank, high, lines, o, size, tall)
    _, high, lines, o, size, tall = best
    path, y = [], -tall / 2
    for d, l, t, r, b in o:
        k = size / 100
        path += moved(d, -(l + r) / 2 * k, y - t * k, k)
        y += (b - t) * k + 16
    return path, max((r - l) * size / 100 for _, l, _, r, _ in o), tall, high


def written(c, path, y):
    w = [P([tuple([q[0]] + [v + (0 if i % 2 == 0 else y) + (256 if i % 2 == 0 else 0) for i, v in enumerate(q[1:])]) for q in path], c.fill, INK, 26, rim=True, under=True)]
    if c.move == "pop":
        return G(w, at=(256, y), k=[(0, 1), (.12, 1.1), (.3, 1), (1, 1)])
    if c.move == "shake":
        return G(w, at=(256, y), turn=shiver(2, 10))
    if c.move == "beat":
        return G(w, at=(256, y), k=beat(1, 1.06, 2))
    return G(w)


ALL = []


class Sticker:
    def __init__(self, pack, id, means, text, faces, find, secs, art):
        self.pack, self.id, self.means, self.text, self.faces, self.find, self.secs, self.root = pack, id, means, text, faces.split(), find.split(), secs, G(*[q for q in flat(art) if not isinstance(q, Cap)])
        self.cap = next((q for q in flat(art) if isinstance(q, Cap)), None)


def S(pack, id, means, text, faces, find, secs, *art):
    ALL.append(Sticker(pack, id, means, text, faces, find, secs, art))
