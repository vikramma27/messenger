"""The data of the History Atlas (android/app/src/main/assets/atlas) is whole and small.

Every card: an id of its own, a year in range (none after today, never 0), a known kind and place, words of a length that fits on the card, a place on
the map and not far out at sea, and two different works it was looked up in. Every realm and way: tied to a card that exists, years in order,
corners on the map. No realm is drawn after 1949. All files together stay below two megabytes.
"""
import datetime
import re
import struct

from common import ROOT, lines

HOME = "android/app/src/main/assets/atlas/"
FIRST = -3000
KINDS, REGIONS = "EPIBWRT", {"ta", "in", "cn", "se", "me", "af", "eu", "am", "oc"}
WORKS = {"wp": r".+", "ow1": r"[a-z0-9-]+", "ow2": r"[a-z0-9-]+", "ou": r"[a-z0-9-]+", "tn": r"(7|7b|8|9|10|11|12)\.\d+", "nc": r"[a-z]{4}\d{3}\.\d+",
         "ug": r"\d+", "br": r"\d+", "mt": r"[\w-]+", "nb": r"[a-z0-9/-]+"}
NEAR = 0.6  # degrees
SMALL_ISLANDS = {"columbus", "nan-madol", "pacific-tests", "taputapuatea", "sweet-potato", "moai", "rai-stones", "stick-charts", "kon-tiki", "banda"}  # too small for the land of the map
MOST = 2_000_000


def rows(name):
    for n, line in lines(HOME + name):
        if line and line[0] != "#":
            yield n, line.split("|")


def coasts():
    """The rings of the land, see scripts/atlas/land.py for how they are written."""
    data, at, out = (ROOT / HOME / "land.bin").read_bytes(), 4, []
    while at < len(data):
        kind, n = struct.unpack_from(">BH", data, at)
        v = struct.unpack_from(f">{2 * n}h", data, at + 3)
        at += 3 + 4 * n
        if kind == 1:
            out.append([(v[i] / 180, v[i + 1] / 180) for i in range(0, 2 * n, 2)])
    return out


def ashore(x, y, land):
    """On land, or so near to a coast that a harbour or a small island is meant."""
    for ring in land:
        inside = False
        for (ax, ay), (bx, by) in zip(ring, ring[1:]):
            if (ay > y) != (by > y) and x < (bx - ax) * (y - ay) / (by - ay) + ax:
                inside = not inside
            if abs(ax - x) < NEAR and abs(ay - y) < NEAR:
                return True
        if inside:
            return True
    return False


def told(ids):
    """Journeys: a head, then at least three halts with a card each. Lives: a card, two years in their order, no longer than a long life."""
    found, heads, halts, at = [], set(), {}, None
    for n, p in rows("journeys.txt"):
        if p[0].startswith("@"):
            at = p[0]
            if len(p) != 4 or at in heads or not re.fullmatch("[0-7]", p[-1]) or not re.fullmatch(r"@[a-z0-9-]{1,24}", at):
                found.append((HOME + "journeys.txt", n, f"{at}: a head that cannot be read, or stands twice"))
            heads.add(at)
            halts[at] = []
        elif at is None or len(p) != 2 or p[0] not in ids or p[0] in halts[at] or not 40 <= len(p[1]) <= 320 or p[1][-1] not in ".?!”":
            found.append((HOME + "journeys.txt", n, f"{p[0]}: no such card, twice on one journey, or words of a wrong length"))
        else:
            halts[at].append(p[0])
    found += [(HOME + "journeys.txt", 1, f"{j} has only {len(h)} halts") for j, h in halts.items() if len(h) < 3]
    seen = set()
    for n, p in rows("lives.txt"):
        if len(p) != 3 or p[0] not in ids or p[0] in seen or not 5 < int(p[2]) - int(p[1]) < 115:
            found.append((HOME + "lives.txt", n, f"{p[0]}: no such card, stands twice, or years that cannot be"))
        seen.add(p[0])
    return found


def check():
    found, ids = [], {}
    land = coasts()
    year_now = datetime.date.today().year
    file = HOME + "cards.txt"
    for n, p in rows("cards.txt"):
        def bad(why):
            found.append((file, n, f"{p[0]}: {why}"))
        if len(p) != 12:
            bad(f"{len(p)} fields, not 12")
            continue
        i, year, sure, kind, region, place, lat, lon, title, words = p[:10]
        if not re.fullmatch(r"[a-z0-9-]{1,32}", i):
            bad("not an id")
        if i in ids:
            bad(f"stands twice, also in line {ids[i]}")
        ids[i] = n
        if not re.fullmatch(r"-?\d+", year) or not FIRST <= int(year) <= year_now or int(year) == 0:
            bad(f"the year {year} is out of range")
        if sure not in ("0", "1", "2"):
            bad("sure must be 0, 1 or 2")
        if len(kind) != 1 or kind not in KINDS or region not in REGIONS:
            bad(f"kind {kind} or region {region} is not known")
        try:
            on = -90 <= float(lat) <= 84 and -180 <= float(lon) <= 180
        except ValueError:
            on = False
        if not on:
            bad(f"{lat}, {lon} is not on the map")
        elif i not in SMALL_ISLANDS and not ashore(float(lon), float(lat), land):
            bad(f"{lat}, {lon} lies out at sea")
        for what, s, least, most in (("title", title, 4, 60), ("place", place, 2, 40), ("text", words, 40, 260)):
            if not least <= len(s) <= most or s != s.strip() or "  " in s:
                bad(f"the {what} has {len(s)} letters, or loose spaces")
        if words[-1:] not in ".?!”":
            bad("the text does not end like a sentence")
        for s in p[10:]:
            code, _, rest = s.partition(":")
            if not (re.fullmatch(r"[^~|]{3,60}~https?://[^\s|]+", s) or code in WORKS and re.fullmatch(WORKS[code], rest)):
                bad(f"the work {s} cannot be read")
        host = [s.split("~")[1].split("/")[2] if "~" in s else s.split(":")[0] for s in p[10:]]
        if host[0] == host[1] or any("wikipedia" in h for h in host[1:]):
            bad("the two works are not independent of each other")
    if len(ids) < 400:
        found.append((file, 1, f"only {len(ids)} cards"))
    for name, fields in (("realms.txt", 6), ("routes.txt", 5)):
        for n, p in rows(name):
            why = None
            if len(p) != fields:
                why = f"{len(p)} fields, not {fields}"
            elif p[0] not in ids:
                why = f"there is no card {p[0]}"
            elif not FIRST <= int(p[2]) < int(p[3]) <= (1949 if name == "realms.txt" else year_now):
                why = f"from {p[2]} to {p[3]}"
            elif name == "realms.txt" and not re.fullmatch("[0-7]", p[4]):
                why = f"no dye {p[4]}"
            else:
                pts = [tuple(map(float, q.split(","))) for q in p[-1].split()]
                if len(pts) < (3 if name == "realms.txt" else 2) or any(not (-180 <= x <= 180 and -60 <= y <= 84) for x, y in pts):
                    why = "corners that are not on the map"
            if why:
                found.append((HOME + name, n, f"{p[1] if len(p) > 1 else p[0]}: {why}"))
    found += told(ids)
    size = sum(f.stat().st_size for f in (ROOT / HOME).iterdir())
    if size > MOST:
        found.append((HOME, 1, f"{size} bytes, more than {MOST}"))
    return found


if __name__ == "__main__":
    for f in check():
        print(*f)
