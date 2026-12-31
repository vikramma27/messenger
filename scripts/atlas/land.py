"""Makes the land of the atlas: coasts, large lakes and rivers of Natural Earth (public domain), made simpler and packed small.

    python3 scripts/atlas/land.py FOLDER

FOLDER holds ne_50m_land.geojson, ne_50m_lakes.geojson and ne_50m_rivers_lake_centerlines.geojson from
https://github.com/nvkelso/natural-earth-vector (folder geojson). Writes android/app/src/main/assets/atlas/land.bin.

The file: "LAND", then for each line one byte (1 land, 2 lake, 3 river), the number of points (two bytes) and the points as
longitude and latitude times 180 (two bytes each, highest first). There are no borders of states in it, on purpose.
"""
import json
import struct
import sys
from pathlib import Path

OUT = Path(__file__).resolve().parents[2] / "android/app/src/main/assets/atlas/land.bin"
LAKES = {"Lake Victoria", "Lake Tanganyika", "Lake Malawi", "Lake Superior", "Lake Michigan", "Lake Huron", "Lake Erie", "Lake Ontario", "Lake Baikal",
         "Aral Sea", "North Aral Sea", "South Aral Sea", "Lago Titicaca", "Lake Titicaca", "Lake Chad", "Lake Ladoga", "Great Slave Lake", "Great Bear Lake", "Lake Winnipeg", "Lake Van", "Lake Urmia", "Lake Turkana", "Lake Balkhash", "Lake Onega"}


def near(p, a, b):
    (x, y), (ax, ay), (bx, by) = p, a, b
    dx, dy = bx - ax, by - ay
    n = dx * dx + dy * dy
    t = max(0, min(1, ((x - ax) * dx + (y - ay) * dy) / n)) if n else 0
    return ((x - ax - t * dx) ** 2 + (y - ay - t * dy) ** 2) ** 0.5


def least(p):
    """Finer where the atlas is richest: around India."""
    return 0.02 if 66 < p[0] < 92 and 4 < p[1] < 30 else 0.06


def simple(line):
    keep = {0, len(line) - 1}
    todo = [(0, len(line) - 1)]
    if line[0] == line[-1]:  # a ring: the point farthest from the start stays as well
        far = max(range(len(line)), key=lambda i: near(line[i], line[0], line[0]))
        keep.add(far)
        todo = [(0, far), (far, len(line) - 1)]
    while todo:
        a, b = todo.pop()
        if b - a < 2:
            continue
        i = max(range(a + 1, b), key=lambda k: near(line[k], line[a], line[b]))
        if near(line[i], line[a], line[b]) > least(line[i]):
            keep.add(i)
            todo += [(a, i), (i, b)]
    return [line[i] for i in sorted(keep)]


def area(r):
    return abs(sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(r, r[1:]))) / 2


def shapes(path):
    for f in json.loads(path.read_text(encoding="utf-8"))["features"]:
        g = f["geometry"]
        c = g["coordinates"]
        many = c if g["type"].startswith("Multi") else [c]
        yield f["properties"], [r for p in many for r in p] if "Polygon" in g["type"] else many


def main():
    base = Path(sys.argv[1])
    out, count = bytearray(b"LAND"), 0

    def put(kind, line):
        nonlocal count
        line = simple([(x, y) for x, y, *_ in line])
        if len(line) < (2 if kind == 3 else 4):
            return
        out.extend(struct.pack(">BH", kind, len(line)))
        for x, y in line:
            out.extend(struct.pack(">hh", round(x * 180), round(y * 180)))
        count += len(line)

    for _, rings in shapes(base / "ne_50m_land.geojson"):
        for r in rings:
            if area(r) > (0.004 if least(r[0]) < 0.05 else 0.02):
                put(1, r)
    for p, rings in shapes(base / "ne_50m_lakes.geojson"):
        if p.get("name") in LAKES or p.get("name_en") in LAKES:
            put(2, rings[0])
    for p, lines in shapes(base / "ne_50m_rivers_lake_centerlines.geojson"):
        south = any(68 < q[0] < 92 and 6 < q[1] < 32 for r in lines[:1] for q in r[:1])
        if p.get("scalerank", 9) <= (6 if south else 3) and "Canal" not in (p.get("featurecla") or ""):
            for r in lines:
                put(3, r)
    OUT.write_bytes(out)
    print(count, "points,", len(out), "bytes")


if __name__ == "__main__":
    main()
