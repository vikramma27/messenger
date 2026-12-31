"""The moving emoji of Google as Lottie: about a hundred for the app, all others as packs for our website.

    python scripts/stickers/moving.py FOLDER

FOLDER keeps what was loaded. Writes android/app/src/main/assets/stickers: noto/*.json, noto.txt (what the app knows of all of them, with size and fingerprint
of each pack), noto/looks/*.webp (six small pictures of each pack), and site/stickers/*.zip (what scripts/site.py lays onto the website). The name of a zip
holds the beginning of its fingerprint: a pack that is changed gets a new name, and an app of before still finds the one it knows. So never take an old one away.

Animated Noto Emoji: (c) Google, CC BY 4.0, https://googlefonts.github.io/noto-emoji-animation. Changed: numbers rounded, names of layers and formulas taken out.
The still pictures it is compared with are of googlefonts/noto-emoji; none of them goes anywhere. Needs Pillow.
"""
import hashlib
import io
import json
import os
import sys
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, "..", "..")
ASSETS = os.path.join(ROOT, "android", "app", "src", "main", "assets", "stickers")
SITE = os.path.join(ROOT, "site", "stickers")
FROM = "https://fonts.gstatic.com/s/e/notoemoji/latest/"
SHADES = {"1f3fb": "light", "1f3fc": "medium light", "1f3fd": "medium", "1f3fe": "medium dark", "1f3ff": "dark"}

# In the app: code | what it means | words to find it (core/Tongues.kt knows the same words in Tamil and Hindi, in both ways to write them)
HERE_ALREADY = """
1f602|laughs tears|laugh lol haha funny
1f923|laughs on the floor|laugh rofl lol
1f606|laughs with its eyes shut|laugh haha happy
1f604|laughs happily|happy smile laugh
1f605|laughs and sweats|laugh relief phew nervous
1f60a|smiles and blushes|happy smile shy thanks
1f642_200d_2195_fe0f|nods|yes ok agree
1f642_200d_2194_fe0f|shakes its head|no not never
1f60d|heart eyes|love super beautiful
1f970|hearts all around|love happy cute
1f618|blows a kiss|kiss love umma
1f61a|kisses|kiss love
1f929|star eyes|wow super awesome
1f973|celebrates|party birthday celebrate
1f60e|sunglasses|cool style mass gethu
1f60b|tasty|food tasty yummy
1f924|mouth waters|hungry food tasty
1f61c|winks with its tongue out|joke crazy tease
1f92a|zany|crazy joke
1f609|winks|joke wink
1f60f|smirks|sly smirk
1f914|thinks|think hmm doubt
1f928|raises an eyebrow|doubt really what
1f9d0|looks closely|doubt check look
1f644|rolls its eyes|whatever bored
1f612|not amused|bored angry seriously
1f610|says nothing|silent bored
1f62c|grimaces|nervous oops
1f910|zips its mouth|silent secret quiet
1f92b|says hush|silent quiet secret
1f92d|giggles behind its hand|laugh giggle shy
1fae3|peeks|shy fear look
1fae1|salutes|yes sir ok respect
1f917|hugs|hug love comfort
1f979|holds back its tears|cry touched happy proud
1f972|smiles with a tear|sad cry smile
1f622|a tear|sad cry
1f62d|cries loudly|cry sad
1f97a|pleads|please sorry
1f614|thoughtful and sad|sad sorry
1f494|breaking heart|sad heart breakup
1f621|furious|angry
1f624|snorts with anger|angry proud
1f92c|swears|angry
1f92f|mind blown|wow shock
1f631|screams|fear shock
1f633|flushed|shock shy
1f62e|mouth open|wow shock surprise
1f630|anxious and sweating|fear worried exam
1f629|cannot any more|tired
1f971|yawns|sleep tired bored
1f634|asleep|sleep night tired
1f975|too hot|hot heat summer
1f976|freezes|cold winter
1f912|has a fever|sick fever medicine
1f927|sneezes|sick cold sneeze
1f635_200d_1f4ab|dizzy|dizzy confused tired
1fae0|melts|hot tired shy
1f607|halo|good innocent
1f921|clown|joke clown
1f480|skull|dead laugh
1f47b|ghost|ghost fear
1f4a9|pile of poo|poo joke
1f648|monkey that covers its eyes|shy monkey
1f44d|thumb up|ok yes good
1f44e|thumb down|no bad
1f44f|claps|clap bravo congratulations super
1f64f|folded hands|thanks hello please pray namaste vanakkam
1f64c|raised hands|happy hurray congratulations
1f91d|handshake|deal agree friend
1f4aa|strong arm|strong power
1f44b|waves|hello bye
1f44c|perfect|ok super good
1f91e|crossed fingers|luck exam
270c_fe0f|two fingers|peace win
1faf6|hands that make a heart|love thanks
2764_fe0f|beating heart|love heart
1f495|two hearts|love heart
1f49b|yellow heart|love heart friend
1f499|blue heart|love heart
1f5a4|black heart|love heart
1f525|fire|fire super
2728|sparkles|nice shine
1f4af|hundred|super hundred right
1f389|party popper|party congratulations celebrate
1f38a|confetti ball|party congratulations celebrate
1f382|birthday cake|birthday cake sweet
1f381|present|gift birthday
1f388|balloon|birthday party
1f386|fireworks|diwali party newyear
1fa94|clay lamp|diwali lamp light pray
1f3cf|bat and ball|cricket play match
1f3c6|cup|win congratulations
2615|hot cup|tea coffee drink
1f375|cup of green tea|tea drink
1f37f|popcorn|film popcorn
1f35c|steaming bowl|food noodles hungry
1f366|ice cream|icecream sweet
1f96d|mango|mango fruit
1f339|rose|flower love
1f31e|sun with a face|morning sun
1f31b|moon with a face|night moon
1f327_fe0f|rain cloud|rain weather
1f680|rocket|fast start
23f0|alarm clock|time late wake
1f440|eyes|look see
2705|tick|done yes right
274c|cross|no wrong
2753|question mark|what question doubt
"""

# id | name | who is on its label (six) | words that find all of it | the codes, or names of the source's groups
PACKS = """
faces|More faces|1f601 1f61d 1f632 1f920 1f913 1f911|face|=Smileys and emotions:1f600-1f64f 1f910-1f92f 1f970-1f97a 1fae0-1faef 263a 2639 1f636
creatures|Moon, cats and creatures|1f638 1f64a 1f916 1f47d 1f63b 2603_fe0f|face creature|1f479 1f47d 1f47e 1f47f 1f608 1f916 2603_fe0f 26c4 1f31a 1f31d 1f31c 1f638 1f639 1f63a 1f63b 1f63c 1f63d 1f63e 1f63f 1f640 1f649 1f64a 1fac8 2b50 1f31f
hearts|Hearts|1f496 1f498 2764_fe0f_200d_1f525 1f49c 1f48c 1f49e|love heart|1f48b 1f48c 1f493 1f496 1f497 1f498 1f49a 1f49c 1f49d 1f49e 1f49f 1f90d 1f90e 1f9e1 1fa75 1fa76 1fa77 2665_fe0f 2763_fe0f 2764_fe0f_200d_1f525 2764_fe0f_200d_1fa79 1fac0 1fac2
hands|Hands and body|1f919 1f91f 1f446 1f933 1f90c 1f485|hand|=rest:Smileys and emotions
animals|Animals|1f98a 1f43c 1f405 1f412 1f42e 1f407|animal|1f981 1f43a 1f43b 1f43c 1f98a 1f42e 1f984 1f98e 1f409 1f996 1f995 1f422 1f40a 1f40d 1f438 1f407 1f400 1f429 1f415 1f9ae 1f415_200d_1f9ba 1f416 1f40e 1facf 1f402 1f410 1f9a5 1f998 1f405 1f412 1f98d 1f9a7 1f43f_fe0f 1f99d 1f994 1f9a6 1f43e
birds|Birds, fish and small things|1f99a 1f427 1f42c 1f98b 1f41d 1f425|bird fish animal|1f987 1f426 1f426_200d_2b1b 1f413 1f423 1f424 1f425 1f985 1f989 1f54a_fe0f 1fabf 1f9a9 1f99a 1f426_200d_1f525 1f427 1f9ad 1f988 1facd 1f42c 1f433 1f41f 1f421 1f99e 1f980 1f419 1fabc 1fae7 1f982 1f577_fe0f 1f40c 1f41c 1f997 1f99f 1fab3 1fab0 1f41d 1f41e 1f98b 1f41b 1fab1
sky|Flowers and weather|1f490 1fab7 1f308 1f30a 26c5 1f340|nature flower weather|=rest:Animals and nature
food|Food and drink|1f355 1f34d 1f353 1f369 1f9cb 1f349|food|=rest:Food and drink
play|Games, sport and music|26bd 1f3b8 1f3f8 1f3af 1f941 1fa81|play game sport music|=rest:Activities and events
road|On the road|1f697 1f68c 1f6f5 1f682 1f6b2 1f3e0|travel|=rest:Travel and places
things|Things|1f393 1f4bb 1f451 1f4b8 1f4a1 1f48e|thing|=rest:Objects People Flags
signs|Signs|203c_fe0f 1f192 1f3b6 26a0_fe0f 1f198 1f4ac|sign|=rest:Symbols
"""
LEFT_OUT = {"1f595", "a9_fe0f", "ae_fe0f", "2122_fe0f"}  # a gesture that insults; three that have no picture or say nothing
NAMES = {"1f483": "dances", "1f525": "fire"}


def rows(t):
    return [line.split("|") for line in t.strip().splitlines()]


def load(url, path):
    if not os.path.exists(path):
        b = urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "sticker-maker"}), timeout=60).read()
        with open(path, "wb") as f:
            f.write(b)
    return path


def lean(v, key=""):
    """The same movement in fewer letters: a tenth of a dot on 1024 is not seen in a sticker, and nobody reads the names of its layers."""
    if isinstance(v, float):
        r = round(v, 1 if abs(v) >= 20 else 2 if abs(v) >= 2 else 3)
        return int(r) if r == int(r) else r
    if isinstance(v, list):
        return [lean(q, key) for q in v]
    if isinstance(v, dict):
        return {k: lean(q, k) for k, q in v.items() if not (k == "x" and isinstance(q, str)) and k not in ("mn", "cix", "np", "cl", "markers") and not (k == "bm" and not q) and not (k == "nm" and key != "ef" and "ef" not in v)}
    return v


def small(folder, code):
    b = json.dumps(lean(json.load(open(os.path.join(folder, "lottie", code + ".json"), encoding="utf-8"))), separators=(",", ":"), ensure_ascii=False).encode()
    json.loads(b)
    return b


def look(folder, code):
    return load(f"{FROM}{code}/512.webp", os.path.join(folder, "look", code + ".webp"))


def rests(folder, code):
    """(how far into the movement, in thousandths; the picture there): the moment most like Google's still picture of the same emoji. Many begin with a face
    that says nothing yet, or with an empty sky."""
    from PIL import Image, ImageChops, ImageStat
    name = "_".join(q for q in code.split("_") if q != "fe0f")
    try:
        want = Image.open(load("https://raw.githubusercontent.com/googlefonts/noto-emoji/v2.047/png/72/emoji_u" + name + ".png", os.path.join(folder, "still", name + ".png"))).convert("RGBA")
    except OSError:
        want = None
    i = Image.open(look(folder, code))
    flat = lambda p, on: Image.alpha_composite(Image.new("RGBA", (48, 48), on), p.resize((48, 48), Image.BILINEAR)).convert("RGB")
    cut = lambda p: p.crop(p.getbbox()) if p.getbbox() else p  # the still ones have another margin
    if want:
        want = [flat(cut(want), on) for on in ("white", "black")]
    all_, t = [], 0
    for f in range(i.n_frames):
        i.seek(f)
        p = i.convert("RGBA").resize((96, 96), Image.LANCZOS)
        if want:
            far = sum(sum(ImageStat.Stat(ImageChops.difference(flat(cut(p), on), w)).rms) for on, w in zip(("white", "black"), want))
        else:  # no such picture: where most of it is seen
            far = 1
        all_.append((far, t, p, sum(p.getchannel("A").histogram()[128:])))
        t += i.info.get("duration", 33) or 33
    most = max(v[3] for v in all_)  # not while it is seen from its edge, or has flown away
    all_ = [v for v in all_ if v[3] >= most * .7]
    best = min(all_, key=lambda v: v[0]) if want else max(all_, key=lambda v: v[3])
    if all_[0][1] == 0 and all_[0][0] <= best[0] * 1.08 and want:
        best = all_[0]
    return round(best[1] / t * 1000), best[2]


def emoji(code):
    return "".join(chr(int(q, 16)) for q in code.split("_"))


def file(code):
    return code.replace("_", "-")


def main(folder):
    from PIL import Image
    for d in ("lottie", "look", "still"):
        os.makedirs(os.path.join(folder, d), exist_ok=True)
    icons = json.load(open(load("https://googlefonts.github.io/noto-emoji-animation/data/api.json", os.path.join(folder, "api.json")), encoding="utf-8"))["icons"]
    group = {i["codepoint"]: i["categories"][0] for i in icons if i["codepoint"] not in LEFT_OUT}
    tags = {i["codepoint"]: [t.strip(":").replace("-", " ").lower() for t in i["tags"]] for i in icons}
    with ThreadPoolExecutor(8) as x:
        list(x.map(lambda c: load(f"{FROM}{c}/lottie.json", os.path.join(folder, "lottie", c + ".json")), group))
    shade = lambda c: next((s for s in SHADES if s in c.split("_")), None)
    plain = [c for c in group if not shade(c)]
    app = rows(HERE_ALREADY)
    with ThreadPoolExecutor(8) as x:
        list(x.map(lambda c: look(folder, c), plain))
    rest = {c: rests(folder, c) for c in plain}
    bare = {"_".join(q for q in c.split("_") if q != "fe0f"): c for c in plain}

    def base_of(c):  # a hand in another shade rests like the yellow one
        return bare.get("_".join(q for q in c.split("_") if q not in SHADES and q != "fe0f"))
    used = {c for c, *_ in app}
    assert len(used) == len(app) and used <= set(plain), used - set(plain)
    packs = []
    for id, name, label, find, what in rows(PACKS):
        if what.startswith("=rest:"):
            what, ways = what[6:], None
            groups = [g for g in ("Smileys and emotions", "Animals and nature", "Food and drink", "Activities and events", "Travel and places", "Objects", "People", "Flags", "Symbols") if g in what]
            named = {c for r in rows(PACKS) if not r[4].startswith("=") for c in r[4].split()}
            codes = [c for c in plain if group[c] in groups and c not in used and c not in named]
        elif what.startswith("="):
            ways = [tuple(int(q, 16) for q in (w.split("-") * 2)[:2]) for w in what.split(":")[1].split()]
            named = {c for r in rows(PACKS) if not r[4].startswith("=") for c in r[4].split()}
            hand = {"1f90c", "1f90f", "1f918", "1f919", "1f91a", "1f91b", "1f91c", "1f91f", "1faf0", "1f64a", "1f649", "1f933"}
            codes = [c for c in plain if any(a <= int(c.split("_")[0], 16) <= b for a, b in ways) and c not in used | named | hand and group[c] == "Smileys and emotions"]
        else:
            codes = [c for c in what.split() if c not in used]
            assert set(codes) <= set(plain), set(codes) - set(plain)
        used |= set(codes)
        packs.append((id, name, [c for c in label.split() if c in codes], find, codes))
    left = [c for c in plain if c not in used]
    assert not left, left
    for s, word in SHADES.items():
        codes = [c for c in group if shade(c) == s]
        packs.append(("hands-" + s[-1], f"Hands, {word} skin", [c for c in codes if c.split("_")[0] in ("1f44d", "1f64f", "1f44f", "1f44b", "1f4aa", "270c")], "hand", codes))

    known = {c: (means, find) for c, means, find in app}
    lines = []

    def told(c, pack):
        base = "_".join(q for q in c.split("_") if q not in SHADES)
        base = base if base in tags else base + "_fe0f"
        if base in known:
            means, find = known[base]
        else:
            t = tags.get(base) or tags[c]
            means = NAMES.get(base, t[0])
            find = " ".join(dict.fromkeys(" ".join(t).replace(",", " ").split()))
        if shade(c):
            means += f", {SHADES[shade(c)]} skin"
        o = json.load(open(os.path.join(folder, "lottie", c + ".json"), encoding="utf-8"))
        return "\t".join(["F", pack, file(c), means, emoji(c), find, str(round((o["op"] - o["ip"]) / o["fr"] * 1000)), str(rest[base_of(c)][0] if base_of(c) else 0)])

    os.makedirs(os.path.join(ASSETS, "noto", "looks"), exist_ok=True)
    os.makedirs(SITE, exist_ok=True)
    keep = set()
    for c, *_ in app:
        with open(os.path.join(ASSETS, "noto", file(c) + ".json"), "wb") as f:
            f.write(small(folder, c))
        keep.add(file(c) + ".json")
        lines.append(told(c, "noto"))
    for n in os.listdir(os.path.join(ASSETS, "noto")):
        if n.endswith(".json") and n not in keep:
            os.remove(os.path.join(ASSETS, "noto", n))
    heads, all_ = [], 0
    for id, name, label, find, codes in packs:
        b = io.BytesIO()
        with zipfile.ZipFile(b, "w") as z:
            for c in codes:  # always the same bytes: the app knows their fingerprint
                i = zipfile.ZipInfo(file(c) + ".json", (2026, 1, 1, 0, 0, 0))
                i.compress_type, i.create_system = zipfile.ZIP_DEFLATED, 3
                z.writestr(i, small(folder, c), compresslevel=9)
                lines.append(told(c, id))
        b = b.getvalue()
        sha = hashlib.sha256(b).hexdigest()
        with open(os.path.join(SITE, f"{id}-{sha[:12]}.zip"), "wb") as f:
            f.write(b)
        all_ += len(b)
        label = (label + [c for c in codes if c not in label])[:6]
        strip = Image.new("RGBA", (6 * 96, 96))
        for n, c in enumerate(label):
            if c in rest:
                p = rest[c][1]
            else:
                i, at = Image.open(look(folder, c)), rest[base_of(c)][0] if base_of(c) else 0
                i.seek(min(i.n_frames - 1, round(at / 1000 * i.n_frames)))
                p = i.convert("RGBA").resize((96, 96), Image.LANCZOS)
            strip.paste(p, (n * 96, 0))
        strip.save(os.path.join(ASSETS, "noto", "looks", id + ".webp"), quality=80, alpha_quality=85, method=6)
        heads.append("\t".join(["P", id, name, find, str(len(b)), sha, str(len(codes))]))
        print(f"{id}: {len(codes)} in {len(b)} bytes")
    with open(os.path.join(ASSETS, "noto.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(heads + lines) + "\n")
    print(len(app), "in the app,", len(lines) - len(app), "in", len(heads), "packs of", all_, "bytes")


if __name__ == "__main__":
    main(sys.argv[1])
