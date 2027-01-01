"""The finds of the atlas: many thousands of small lights from Wikidata (CC0, public domain), made into one packed file.

    python scripts/atlas/finds.py RAW.json          asks Wikidata (about a minute) and keeps the answers in RAW.json, outside the repository
    python scripts/atlas/finds.py RAW.json --write  chooses from them and writes android/app/src/main/assets/atlas/finds.bin

A find has a name, a year and how exact it is, a place, a sort and a few words. Nobody living, nothing after 1949. The app says that they are not checked by us."""
import concurrent.futures as pool, json, pathlib, re, struct, sys, time, urllib.parse, urllib.request, zlib

OUT = pathlib.Path(__file__).resolve().parents[2] / "android/app/src/main/assets/atlas/finds.bin"
# sort in the app, class, property of the date, known in so many languages at least; in India and its neighbours fewer are enough
SORTS = [
    ("E", "Q178561", "P585", 9), ("E", "Q131569", "P585", 9), ("E", "Q7944", "P585", 7), ("E", "Q7692360", "P585", 7), ("E", "Q124734", "P585", 9), ("E", "Q273120", "P585", 9), ("E", "Q12184", "P580", 9), ("E", "Q188055", "P580", 11),
    ("B", "Q44539", "P571", 11), ("B", "Q839954", "P571", 7), ("B", "Q57821", "P571", 10), ("B", "Q16560", "P571", 13), ("B", "Q12280", "P571", 12), ("B", "Q39715", "P571", 9), ("B", "Q12518", "P571", 12), ("B", "Q4989906", "P571", 13), ("B", "Q12323", "P571", 11),
    ("W", "Q3918", "P571", 24), ("W", "Q7075", "P571", 12), ("W", "Q33506", "P571", 22), ("I", "Q62832", "P571", 11), ("B", "Q24354", "P571", 14), ("T", "Q44782", "P571", 8), ("T", "Q55488", "P571", 14), ("T", "Q852190", "P585", 6), ("R", "Q515", "P571", 45),
]
NEAR = "VALUES ?land { wd:Q668 wd:Q854 wd:Q843 wd:Q902 wd:Q837 } ?i wdt:P17 ?land."
HEAD = "SELECT DISTINCT ?i ?l ?d ?y ?p ?c ?n WHERE { "
TAIL = ' ?i wdt:P625 ?c; wikibase:sitelinks ?n; rdfs:label ?l. FILTER(LANG(?l)="en") OPTIONAL { ?i schema:description ?d. FILTER(LANG(?d)="en") } }'

def ask(job):
    name, text = job
    for turn in range(3):
        try:
            r = urllib.request.Request("https://query.wikidata.org/sparql?format=json&query=" + urllib.parse.quote(text), headers={"User-Agent": "history-atlas-builder/1.0 (offline data build)"})
            return name, json.load(urllib.request.urlopen(r, timeout=65))["results"]["bindings"]
        except Exception as x: why = repr(x)[:90]; time.sleep(4 * (turn + 1))
    print("   no answer:", name, why, flush=True); return name, []

def jobs():
    for s, cls, prop, n in SORTS:
        date = f"?i p:{prop}/psv:{prop} [ wikibase:timeValue ?y; wikibase:timePrecision ?p ]. "
        yield f"{s} {cls} world", HEAD + f"?i wdt:P31/wdt:P279* wd:{cls}. " + date + f"?i wikibase:sitelinks ?n. FILTER(?n>={n})" + TAIL
        yield f"{s} {cls} near", HEAD + NEAR + f" ?i wdt:P31/wdt:P279* wd:{cls}. " + date + "?i wikibase:sitelinks ?n. FILTER(?n>=1)" + TAIL
    # Persons lie where they were born; the year is that of their birth. Asked by their work, so that no answer grows too large.
    for work in ("Q901", "Q170790", "Q11063", "Q4964182", "Q36180", "Q49757", "Q36834", "Q1028181", "Q205375", "Q11900058", "Q116", "Q39631", "Q42973"):
        n = 90 if work == "Q36180" else 50
        yield f"P {work} person", (f"SELECT DISTINCT ?i ?l ?d ?y ?p ?c ?n ?e WHERE {{ ?i wdt:P106 wd:{work}; wikibase:sitelinks ?n. FILTER(?n>={n}) ?i wdt:P570 ?e; p:P569/psv:P569 [ wikibase:timeValue ?y; wikibase:timePrecision ?p ]; wdt:P19/wdt:P625 ?c; rdfs:label ?l. "
            'FILTER(LANG(?l)="en") FILTER(YEAR(?e)<=1949) OPTIONAL { ?i schema:description ?d. FILTER(LANG(?d)="en") } }')

def more():
    """The Tamil land, whatever it is that has a year and a place there."""
    yield "B any tamil", HEAD + "?i wdt:P131+ wd:Q1445. ?i p:P571/psv:P571 [ wikibase:timeValue ?y; wikibase:timePrecision ?p ]." + TAIL
    yield "P any tamil", ("SELECT DISTINCT ?i ?l ?d ?y ?p ?c ?n ?e WHERE { ?b wdt:P131* wd:Q1445. ?i wdt:P19 ?b; wdt:P31 wd:Q5; wdt:P570 ?e; p:P569/psv:P569 [ wikibase:timeValue ?y; wikibase:timePrecision ?p ]; wikibase:sitelinks ?n. ?b wdt:P625 ?c. ?i rdfs:label ?l. "
        'FILTER(?n>=3) FILTER(LANG(?l)="en") FILTER(YEAR(?e)<=1949) OPTIONAL { ?i schema:description ?d. FILTER(LANG(?d)="en") } }')

def year(s):
    m = re.match(r"(-?)(\d+)-", s)
    if not m: return None
    y = int(m[2]) * (-1 if m[1] else 1)
    return y if y > 0 else y - 1 # the collection counts a year 0, people do not

def choose(raw):
    best = {}; why = {}
    def no(x): why[x] = why.get(x, 0) + 1
    for name, rows in raw.items():
        for r in rows:
            i = r["i"]["value"].rsplit("/", 1)[1]; y = year(r["y"]["value"]); p = int(r["p"]["value"]); words = r["l"]["value"].strip(); n = int(r["n"]["value"])
            m = re.match(r"Point\((-?[\d.eE-]+) (-?[\d.eE-]+)\)", r["c"]["value"])
            if not m or y is None: no("no place or year"); continue
            if y > 1949 or y < -3000: no("outside the years"); continue
            if p < 7: no("date too rough"); continue
            lon, lat = float(m[1]), float(m[2])
            if not (-58 <= lat <= 83 and -180 <= lon <= 180): no("outside the map"); continue
            if re.fullmatch(r"Q\d+", words) or not 2 < len(words) <= 60: no("name"); continue
            about = re.sub(r"\s+", " ", r.get("d", {}).get("value", "")).strip()
            if re.search(r"Wikimedia|disambiguation|fictional|murder|massacre victim|serial killer|pornograph", about + words, re.I): no("sort of thing"); continue
            if len(about) > 110: about = about[:107].rsplit(" ", 1)[0] + "..."
            sort = name[0]; end = year(r["e"]["value"]) if "e" in r else 0
            if sort == "P" and (not end or not 5 < end - y < 115): no("life"); continue
            sure = 0 if p >= 9 else 1 if p == 8 else 2 # a year, ten years, a hundred years
            old = best.get(i)
            if old is None or (sure, abs(y)) < (old[3], abs(old[2])): best[i] = (i, sort if old is None else old[1], y, sure, lat, lon, words, about, n, end or 0)
    print("left out:", why); return sorted(best.values(), key=lambda x: (x[2], int(x[0][1:])))

def pack(all):
    """Columns, one after the other, and zlib over it: numbers that are alike lie together. See AtlasFinds in the app."""
    body = bytearray(struct.pack(">i", len(all)))
    for x in all: body += struct.pack(">h", x[2])
    for x in all: body += struct.pack(">B", ord(x[1]))
    for x in all: body += struct.pack(">B", x[3])
    for x in all: body += struct.pack(">h", round(x[4] * 300))
    for x in all: body += struct.pack(">h", round(x[5] * 180))
    for x in all: body += struct.pack(">h", x[9])
    for x in all: body += struct.pack(">B", min(255, x[8]))
    for x in all: body += struct.pack(">i", int(x[0][1:]))
    body += "\n".join(x[6].replace("\n", " ") + "\t" + x[7].replace("\n", " ").replace("\t", " ") for x in all).encode()
    return b"FND1" + struct.pack(">i", len(body)) + zlib.compress(bytes(body), 9)

if __name__ == "__main__":
    kept = pathlib.Path(sys.argv[1]); raw = json.loads(kept.read_text(encoding="utf-8")) if kept.exists() else {}
    left = [j for j in [*jobs(), *more()] if not raw.get(j[0])]
    if left and "--write" not in sys.argv:
        t = time.time()
        with pool.ThreadPoolExecutor(4) as p:
            for name, rows in p.map(ask, left): raw[name] = rows; print(f"{len(rows):6} {name}", flush=True); kept.write_text(json.dumps(raw), encoding="utf-8")
        print(round(time.time() - t), "seconds")
    all = choose(raw); data = pack(all); near = sum(6 <= x[4] <= 36 and 67 <= x[5] <= 97 for x in all); south = sum(8 <= x[4] <= 13.6 and 76 <= x[5] <= 80.4 for x in all)
    print(len(all), "finds,", near, "in and around India,", south, "in the Tamil land;", len(data) // 1024, "KB;", {k: sum(x[1] == k for x in all) for k in "EPIBWRT"})
    if "--write" in sys.argv: OUT.write_bytes(data)
