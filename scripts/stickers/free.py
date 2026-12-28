"""Chooses pictures of the two free sets and makes them small.

    python scripts/stickers/free.py fluent FOLDER   the still ones that lie in the app: android/app/src/main/assets/stickers/fluent
    python scripts/stickers/free.py noto FOLDER     the moving ones for our website: FOLDER/noto.zip, and what the app has to know of it

The zip is too heavy for this repository: it is laid onto the website as stickers/noto.zip, exactly as it was made, for the app knows its fingerprint.

FOLDER keeps what was loaded. Needs Pillow. Fluent Emoji: (c) Microsoft Corporation, MIT licence, https://github.com/microsoft/fluentui-emoji.
Animated Noto Emoji: (c) Google, CC BY 4.0, https://googlefonts.github.io/noto-emoji-animation. Changed: made smaller, fewer pictures a second.
"""
import hashlib
import io
import os
import sys
import urllib.parse
import urllib.request
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, "..", "..")
ASSETS = os.path.join(ROOT, "android", "app", "src", "main", "assets", "stickers")

# name in the set | emoji | what it means, and words to find it (English, Tamil and Hindi as they are written in Latin letters)
FLUENT = """
Face with tears of joy|😂|face with tears of joy|laugh sirippu hasi lol haha
Rolling on the floor laughing|🤣|laughing on the floor|laugh rofl sirippu lol
Smiling face with heart-eyes|😍|heart eyes|love super kadhal pyaar
Smiling face with hearts|🥰|face with hearts|love anbu pyaar
Star-struck|🤩|star eyes|wow super semma
Winking face|😉|wink|wink joke
Zany face|🤪|crazy face|crazy loosu pagal
Smiling face with sunglasses|😎|sunglasses|cool gethu mass
Thinking face|🤔|thinking|hmm think yosikiren soch
Face with raised eyebrow|🤨|raised eyebrow|doubt really shak
Unamused face|😒|not amused|bored seriously
Face with rolling eyes|🙄|rolling eyes|kadavule whatever
Pensive face|😔|thoughtful and sad|sad sogam dukhi
Crying face|😢|a tear|sad cry azhugai
Loudly crying face|😭|crying loudly|cry azhugai rona
Pleading face|🥺|pleading|please sorry
Pouting face|😡|furious|angry kovam kobam gussa
Exploding head|🤯|mind blown|boom shock wow
Flushed face|😳|flushed|shock vekkam
Face screaming in fear|😱|screaming in fear|shock bayam dar aiyo
Hot face|🥵|too hot|hot veyil garmi
Cold face|🥶|freezing|cold kulir thand
Sleeping face|😴|asleep|sleep thookkam neend good night
Yawning face|🥱|yawning|sleepy tired bored
Face savoring food|😋|tasty|yummy saapadu tasty khana
Drooling face|🤤|mouth waters|hungry pasi bhookh
Partying face|🥳|partying|party birthday celebrate
Zipper-mouth face|🤐|zipped mouth|silent quiet
Face with thermometer|🤒|ill|sick fever kaaichal bukhar
Nauseated face|🤢|sick to the stomach|sick
Upside-down face|🙃|upside down|irony
Melting face|🫠|melting|melting tired
Saluting face|🫡|salute|yes sir ok
Shushing face|🤫|hush|quiet secret
Clown face|🤡|clown|clown joke
Skull|💀|skull|dead
Ghost|👻|ghost|ghost pei bhoot
Robot|🤖|robot|robot machine
Pile of poo|💩|pile of poo|poo
See-no-evil monkey|🙈|monkey that covers its eyes|shy vekkam monkey kurangu
Red heart|❤️|red heart|love heart kadhal
Broken heart|💔|broken heart|sad breakup
Two hearts|💕|two hearts|love
Hundred points|💯|hundred points|full marks super
Collision|💥|bang|boom
Fire|🔥|fire|fire semma mass neruppu
Sparkles|✨|sparkles|nice shine
Party popper|🎉|party popper|party congratulations vaazhthukkal
Birthday cake|🎂|birthday cake|birthday cake
Wrapped gift|🎁|present|gift present parisu
Balloon|🎈|balloon|birthday party
Diya lamp|🪔|clay lamp|diwali deepavali lamp vilakku
Fireworks|🎆|fireworks|diwali new year pattasu
Rocket|🚀|rocket|fast start
Trophy|🏆|cup|win won jeyichom
Cricket game|🏏|cricket|cricket match bat
Hot beverage|☕|hot cup|coffee tea kaapi chai
Pot of food|🍲|pot of food|food saapadu khana
Curry rice|🍛|rice and curry|food saapadu biryani lunch
Mango|🥭|mango|mango maambazham aam
Rose|🌹|rose|love flower
Sunflower|🌻|sunflower|good morning flower
Sun with face|🌞|sun with a face|good morning kaalai
First quarter moon face|🌛|moon with a face|good night iravu
Umbrella with rain drops|☔|umbrella in the rain|rain mazhai baarish
Hourglass not done|⏳|sand is running|wait late
Alarm clock|⏰|alarm clock|time late wake up
Auto rickshaw|🛺|three-wheeler|auto rickshaw travel
"""

NOTO = """
1f602|😂|laughs tears|laugh sirippu hasi lol
1f923|🤣|laughs on the floor|laugh rofl sirippu
1f60d|😍|heart eyes|love kadhal pyaar
1f970|🥰|hearts all around|love anbu pyaar
1f618|😘|blows a kiss|kiss umma
1f929|🤩|star eyes|wow super semma
1f60e|😎|sunglasses|cool gethu mass
1f914|🤔|thinks|hmm think yosikiren
1f644|🙄|rolls its eyes|kadavule whatever
1f62d|😭|cries loudly|cry azhugai rona
1f97a|🥺|pleads|please sorry
1f621|😡|furious|angry kovam kobam gussa
1f92f|🤯|mind blown|boom shock
1f631|😱|screams|shock bayam aiyo
1f633|😳|flushed|shock vekkam
1f634|😴|asleep|sleep thookkam neend
1f971|🥱|yawns|sleepy tired
1f924|🤤|mouth waters|hungry pasi bhookh
1f973|🥳|celebrates|party birthday
1f910|🤐|zips its mouth|silent quiet
1f975|🥵|too hot|hot veyil garmi
1f976|🥶|freezes|cold kulir
1fae0|🫠|melts|melting tired
1fae1|🫡|salutes|yes sir ok
1f44d|👍|thumb up|ok yes seri
1f44f|👏|claps|bravo super shabash
1f64f|🙏|folded hands|thanks nandri namaste vanakkam please
1f4aa|💪|strong arm|strong
2764_fe0f|❤️|beating heart|love heart
1f494|💔|breaking heart|sad breakup
1f525|🔥|fire|fire semma mass
2728|✨|sparkles|nice
1f389|🎉|party popper|party congratulations vaazhthukkal
1f382|🎂|birthday cake|birthday cake
1f680|🚀|rocket|fast start
1f4af|💯|hundred|full marks super
"""


def rows(t):
    for line in t.strip().splitlines():
        name, emoji, means, find = line.split("|")
        yield name, emoji, means, find


def load(url, path):
    if not os.path.exists(path):
        r = urllib.request.Request(url, headers={"User-Agent": "sticker-maker"})
        b = urllib.request.urlopen(r, timeout=60).read()
        with open(path, "wb") as f:
            f.write(b)
    return path


def fluent(folder):
    from PIL import Image
    out = os.path.join(ASSETS, "fluent")
    os.makedirs(out, exist_ok=True)
    lines, total = [], 0
    for name, emoji, means, find in rows(FLUENT):
        file = name.lower().replace(" ", "_") + "_3d.png"
        i = Image.open(load("https://raw.githubusercontent.com/microsoft/fluentui-emoji/main/assets/" + urllib.parse.quote(f"{name}/3D/{file}"), os.path.join(folder, file))).convert("RGBA")
        id = name.lower().replace(" ", "-")
        i.save(os.path.join(out, id + ".webp"), quality=82, alpha_quality=90, method=6)
        total += os.path.getsize(os.path.join(out, id + ".webp"))
        lines.append("\t".join(["F", id, means, emoji, find]))
    with open(os.path.join(ASSETS, "fluent.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")
    print(len(lines), "pictures,", total, "bytes")


def noto(folder, side=256, most=26):
    from PIL import Image
    lines, files = [], []
    for code, emoji, means, find in rows(NOTO):
        i = Image.open(load(f"https://fonts.gstatic.com/s/e/notoemoji/latest/{code}/512.webp", os.path.join(folder, code + ".webp")))
        n, times, pics = i.n_frames, [], []
        for f in range(n):
            i.seek(f)
            i.load()
            times.append(i.info.get("duration", 33) or 33)
            pics.append(i.convert("RGBA"))
        step = max(80, sum(times) / most)
        got, d, at, due = [], [], 0, 0
        for p, t in zip(pics, times):  # about twelve pictures a second are enough for so small a one
            if at >= due:
                got.append(p.resize((side, side), Image.LANCZOS))
                d.append(0)
                due += step
            d[-1] += t
            at += t
        b = io.BytesIO()
        got[0].save(b, "WEBP", save_all=True, append_images=got[1:], duration=[int(v) for v in d], loop=3, quality=62, alpha_quality=80, method=6)
        files.append((code.replace("_", "-") + ".webp", b.getvalue()))
        lines.append("\t".join(["F", code.replace("_", "-"), means, emoji, find]))
        print(code, n, "->", len(got), len(b.getvalue()))
    path = os.path.join(folder, "noto.zip")
    with zipfile.ZipFile(path, "w", zipfile.ZIP_STORED) as z:  # always the same bytes: the app knows their fingerprint
        for name, b in files:
            z.writestr(zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)), b)
    b = open(path, "rb").read()
    head = "\t".join(["Z", str(len(b)), hashlib.sha256(b).hexdigest()])
    with open(os.path.join(ASSETS, "noto.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join([head] + lines) + "\n")
    print(len(lines), "moving pictures,", head)


if __name__ == "__main__":
    {"fluent": fluent, "noto": noto}[sys.argv[1]](sys.argv[2])
