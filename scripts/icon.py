"""Draws the app's sign: one thread that two people hold, looped once so that it makes a speech bubble.

Writes the launcher icon, its one-colour form, the start screen's sign and the small sign for notifications.
Run: python scripts/icon.py
"""
import math
import os

RES = os.environ.get("ICON_OUT") or os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "android", "app", "src", "main", "res", "drawable")
RED, DEEP, WHITE, GOLD = "#CC4A30", "#A8341E", "#F8F6F1", "#F4B93F"

# In a square of 108: from the left edge under the loop, up its right side, over the top, down the left side and out to the right.
CURVE = [
    ((-40, 79), (10, 79), (30, 79), (43, 70)), ((43, 70), (56, 69), (83, 68), (83, 46)), ((83, 46), (83, 27), (70, 21), (54, 21)),
    ((54, 21), (38, 21), (25, 29), (25, 46)), ((25, 46), (25, 62), (42, 70), (58, 75)), ((58, 75), (70, 79), (84, 79), (148, 79)),
]


FINE = 160  # points per piece of the curve


def thread(scale, dx, dy):
    """The two halves of the thread, joined at the top of the loop."""
    halves = []
    for part in (CURVE[:3], CURVE[3:]):
        p = []
        for a, b, c, d in part:
            for i in range(FINE + 1):
                t = i / FINE
                u = 1 - t
                q = tuple((u**3 * a[j] + 3 * u * u * t * b[j] + 3 * u * t * t * c[j] + t**3 * d[j] - 54) * scale + o for j, o in ((0, dx), (1, dy)))
                if not p or math.dist(p[-1], q) > 1e-6:
                    p.append(q)
        halves.append(p)
    return halves


def edges(p, w):
    """Both sides of a thread of width [w] along the points [p]."""
    left, right = [], []
    for i, (x, y) in enumerate(p):
        (x0, y0), (x1, y1) = p[max(i - 1, 0)], p[min(i + 1, len(p) - 1)]
        k = w / 2 / math.dist((x0, y0), (x1, y1))
        left.append((x - (y1 - y0) * k, y + (x1 - x0) * k))
        right.append((x + (y1 - y0) * k, y - (x1 - x0) * k))
    return left, right


def cap(c, a, w):
    """Half a circle around [c], beginning at the edge point [a], going outwards."""
    start = math.atan2(a[1] - c[1], a[0] - c[0])
    return [(c[0] + w / 2 * math.cos(start + math.pi * i / 16), c[1] + w / 2 * math.sin(start + math.pi * i / 16)) for i in range(1, 16)]


def shapes(scale, dx, dy, w, gap, x0, x1, rounded=False):
    """Outlines of both halves between [x0] and [x1]; the one below is interrupted where the other passes over it."""
    under, over = thread(scale, dx, dy)
    while under[0][0] < x0:
        under.pop(0)
    while over[-1][0] > x1:
        over.pop()
    top = over[FINE:]  # only the crossing is cut free, not the join at the top of the loop
    hit = lambda q: min(math.dist(q, t) for t in top) < w / 2 + gap
    left, right = edges(under, w)
    first, second = [], []
    for side in (left, right):
        blocked = [i for i, q in enumerate(side) if hit(q)]
        first.append(side[: blocked[0]])
        second.append(side[blocked[-1] + 1:])
    a = first[0] + first[1][::-1]
    if rounded:
        a += cap(under[0], left[0], w)[::-1]
    l, r = edges(over, w)
    b = l + (cap(over[-1], r[-1], w)[::-1] if rounded else []) + r[::-1]
    # The part over the top of the loop also comes on its own: there one colour turns into the other.
    turn = next(i for i, q in enumerate(over) if q[0] < dx - 15 * scale)
    return [a, second[0] + second[1][::-1]], [b], [l[: turn + 1] + r[: turn + 1][::-1]]


def data(rings, fine=1.0):
    n = lambda v: f"{v:.2f}".rstrip("0").rstrip(".")
    out = ""
    for ring in rings:
        thin = [ring[0]]
        for i in range(1, len(ring) - 1):  # points that lie on a straight line between their neighbours say nothing
            (ax, ay), (bx, by), (cx, cy) = thin[-1], ring[i], ring[i + 1]
            if math.dist((ax, ay), (bx, by)) > 1.2 * fine or abs((bx - ax) * (cy - by) - (by - ay) * (cx - bx)) > 0.02 * fine * fine:
                thin.append(ring[i])
        out += "M" + "L".join(f"{n(x)} {n(y)}" for x, y in thin + [ring[-1]]) + "z"
    return out


def fill(rings, color, blend=None, fine=1.0):
    if not blend:
        return f'  <path android:pathData="{data(rings, fine)}" android:fillColor="{color}"/>\n'
    x0, x1 = blend
    return (f'  <path android:pathData="{data(rings, fine)}">\n    <aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="{x0}" android:startY="0" android:endX="{x1}" android:endY="0" '
            f'android:startColor="{GOLD}" android:endColor="{color}"/></aapt:attr>\n  </path>\n')


def vector(name, side, body):
    head = ('<!-- Made by scripts/icon.py -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"\n'
            f'    android:width="{side}dp" android:height="{side}dp" android:viewportWidth="{side}" android:viewportHeight="{side}">\n')
    with open(os.path.join(RES, name + ".xml"), "w", encoding="utf-8", newline="\n") as f:
        f.write(head + body + "</vector>\n")
    print(name)


if __name__ == "__main__":
    cloth = (f'  <path android:pathData="M0 0h108v108H0z">\n    <aapt:attr name="android:fillColor"><gradient android:type="radial" android:centerX="32" android:centerY="27" android:gradientRadius="103" '
             f'android:startColor="{RED}" android:endColor="{DEEP}"/></aapt:attr>\n  </path>\n')
    weft = "".join(f"M0 {y}h108" for y in range(3, 108, 3))
    warp = "".join(f"M{x} 0v108" for x in range(3, 108, 3))
    cloth += f'  <path android:pathData="{weft}" android:strokeColor="#14000000" android:strokeWidth="0.7"/>\n  <path android:pathData="{warp}" android:strokeColor="#10FFFFFF" android:strokeWidth="0.7"/>\n'
    vector("launcher_background", 108, cloth)
    low, high, over = shapes(0.86, 54, 57, 7.5, 2.4, -2, 110)
    # Gold turns into white over the top of the loop: one thread, two people.
    vector("launcher_foreground", 108, fill(low, WHITE) + fill(high, GOLD) + fill(over, WHITE, (41.1, 54.5)))
    vector("launcher_monochrome", 108, fill(low, "#FFFFFF") + fill(high, "#FFFFFF"))
    # Android's start screen cuts a circle, so the ends of the thread stay inside it.
    low, high, _ = shapes(0.62, 54, 55, 5.6, 1.9, 27, 81, True)
    vector("launcher_foreground_start", 108, fill(low, "@color/mark") + fill(high, "@color/mark"))
    low, high, _ = shapes(0.29, 12, 12.4, 2.2, 0.8, 2, 22, True)
    vector("mark", 24, fill(low, "#FFFFFFFF", fine=0.25) + fill(high, "#FFFFFFFF", fine=0.25))
