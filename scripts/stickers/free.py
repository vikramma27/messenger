"""Chooses pictures of the still free set and makes them small.

    python scripts/stickers/free.py FOLDER      writes android/app/src/main/assets/stickers/fluent and fluent.txt

FOLDER keeps what was loaded. Needs Pillow. Fluent Emoji: (c) Microsoft Corporation, MIT licence, https://github.com/microsoft/fluentui-emoji.
The moving ones are made by moving.py. Up to version 1.9.2 they were one zip, stickers/noto.zip on our website: it stays there for whoever has such a version.
"""
import os
import sys
import urllib.parse
import urllib.request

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


if __name__ == "__main__":
    fluent(sys.argv[1])
