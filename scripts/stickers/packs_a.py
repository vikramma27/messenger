"""Yes and no, laughing, wow."""
from cast import *
from draw import *
from people import *
from props import *

p = "yes"
S(p, "ok-button", "button with its thumb up", "OK", "👍 👌", "ok okay fine agreed sure done seri sari theek", 1.8,
  fig("button", F("open", "grin", left="happy"), a=dict(left="hip", right="up", rh="up", rm=swing(9, 2))), cap("OK", size=120, fill=GOLD, move="pop"))
S(p, "seri-thimble", "thimble that nods", "Seri seri", "👌 🙂", "ok okay yes alright fine seri sari agreed haan", 1.6,
  fig("thimble", F("happy", "small", k=.9), specs=True, a=dict(left="hip", right="out", rh="ok"), move=nod(2)), cap("Seri, seri"))
S(p, "sari-yarn", "ball of yarn that salutes", "சரி!", "🫡 👍", "ok yes sir seri sari agreed salute order", 1.8,
  fig("yarn", F("open", "smile", "up"), a=dict(left="down", right=((66, -30), (-34, -50)), rh="fist", rm=[(0, 0), (.1, -12), (.2, 0), (1, 0)]), move=dict(sy=[(0, 1), (.12, 1.06), (.25, 1), (1, 1)])), cap("சரி!", size=116, fill=GOLD, move="pop"))
S(p, "theek-spool", "spool with two thumbs up", "ठीक है", "👍", "ok fine theek hai okay seri good", 1.6,
  fig("spool", F("open", "grin", "up", k=.86), a=dict(left="out", right="out", lh="up", rh="up", lm=swing(8, 2), rm=swing(8, 2, first=-1)), move=nod(2)), cap("ठीक है", size=100))
S(p, "done-knot", "knot with a big tick", "Done!", "✅ 💪", "done finished complete ready mudinchadhu mudinjudhu ho gaya ok yes", 1.6,
  fig("knot", F("sly", "smirk"), y=212, k=1.08, sway=swing(7, 1)), G(put(tick(w=34), 360, 110, 1.05), at=(360, 110), k=[(0, 1), (.1, 1.25), (.3, 1), (1, 1)]), cap("Done!", size=100, fill=GOLD))
S(p, "no-scissors", "scissors that snip no", "No!", "❌ 🙅", "no never not nahi illa venam mudiyathu cut", 1.2,
  fig("scissors", F("open", "teeth", "angry", k=.8), y=236, k=1.0, a=dict(left="hip", right="hip"), move=dict(turn=swing(7, 2)), open_=34), cap("No!", y=452, size=120, fill="FF8F7A", move="shake"))
S(p, "venam-button", "button that pushes it away", "Venaam!", "🙅 ✋", "no dont want venam vendam nahi chahiye stop please not", 1.6,
  fig("button", F("squeeze", "wave", "sad"), x=270, a=dict(left=((40, 0), (76, -18)), right=((30, 20), (62, -22)), lh="palm", rh="palm", lm=swing(7, 2), rm=swing(7, 2, first=-1)), turn=8, move=rock(4)), cap("Venaam!"))
S(p, "nahi-needle", "needle that wags its finger", "नहीं!", "☝️ 🙅", "no nahi nahin never illa not wrong", 1.4,
  fig("needle", F("sly", "flat", "angry", k=.78, eye_y=-24, mouth_y=36), y=226, k=.98, a=dict(left="hip", right="up", rh="point", rm=swing(16, 2)), move=rock(3, 1, -1)), cap("नहीं!", size=104, fill="FF8F7A"))
S(p, "paakalaam", "ball of yarn that shrugs", "Paakalaam…", "🤷 🤔", "maybe see later perhaps lets see paapom dekhenge shrug", 2.0,
  fig("yarn", F("half", "skew", "one"), y=200, a=dict(left="wide", right="wide", lh="palm", rh="palm", lm=beat(0, 9), rm=beat(0, -9)), move=dict(y=beat(0, -9))), cap("Paakalaam…", size=80))
S(p, "one-minute", "spool that says one minute while the clock runs", "1 minute!", "⏳ ☝️", "wait minute hold later oru nimisham iru ek minute time", 1.6,
  fig("spool", F("open", "teeth", look=(.9, -.3), k=.86, sweat=True), x=204, k=1.12, a=dict(left="hip", right="up", rh="point")), put([o(ellipse(0, 0, 66), RED), o(ellipse(0, 0, 50), WHITE, w=6, rim=False), G(P(poly((0, 0), (0, -38), close=False), None, INK, 8), at=(0, 0), turn=[(0, 0), (1, 1080, "-")]), G(P(poly((0, 0), (0, -24), close=False), None, INK, 10), at=(0, 0), turn=[(0, 90), (1, 450, "-")])], 414, 130, .98), cap("1 minute!", size=88))
S(p, "pakka-knot", "knot that is quite sure", "Pakka!", "💯 💪", "sure certain confirmed pakka kandippa definitely promise yes", 1.8,
  put(halo(172, SKY), 256, 190), fig("knot", F("open", "grin", "angry"), y=200, k=1.0, sway=swing(9, 2)), cap("Pakka!", size=108, fill=GOLD, move="beat"))
S(p, "theriyala", "button that does not know", "Theriyala", "🤷 ❓", "dont know no idea theriyala theriyathu pata nahi question", 2.0,
  fig("button", F("wide", "small", "up", look=(0, -.4)), y=208, k=1.12, a=dict(left="wide", right="wide", lh="palm", rh="palm"), move=dict(turn=swing(4))), [G(words("?", x, y, s, c), at=(x, y), turn=swing(14, 1, first=f), y=beat(0, -10)) for x, y, s, c, f in ((82, 92, 110, GOLD, 1), (430, 80, 130, "8FD0F5", -1))], cap("Theriyala"))
S(p, "puriyala", "ball of yarn that is tangled up and does not get it", "Puriyala…", "😵‍💫 🤯", "dont understand confused puriyala samajh nahi aaya tangled what", 2.0,
  fig("yarn", F("dizzy", "wave", "sad"), y=226, k=1.08, a=dict(left="head", right="head")), G(tube(smooth((210, 96), (180, 40), (260, 20), (330, 60), (250, 100), (170, 70), (240, 24), (340, 34), (300, 104), (220, 60), (290, 40), (350, 80)), SEA, 11), at=(262, 62), turn=swing(9, 1), sx=beat(1, 1.08)), cap("Puriyala…"))
S(p, "hmm-needle", "needle that thinks", "Hmm…", "🤔", "hmm thinking think yosikiren soch let me see", 2.4,
  fig("needle", F("sly", "skew", "one", k=.8, eye_y=-24, mouth_y=36, look=(.6, -.7)), y=214, a=dict(left="hip", right="chin", rh="point", rm=swing(4, 2)), move=rock(3)), cap("Hmm…", y=420, x=330, size=100))
S(p, "haan-patch", "patch of cloth that says yes, yes", "हाँ हाँ", "🙂 👍", "yes haan haa aama yeah ok nod", 1.2,
  fig("patch", F("happy", "smile"), k=1.12, a=dict(left="down", right="down"), move=nod(2)), cap("हाँ, हाँ", size=104))
S(p, "aama-button", "button that nods", "ஆமா ஆமா", "🙂 😌", "yes aama amam true correct haan right", 1.2,
  fig("button", F("shut", "smile"), colour=LEAF, a=dict(left="belly", right="chin", rh="point"), move=nod(2)), cap("ஆமா, ஆமா"))
S(p, "illa-spool", "spool that shakes its head", "இல்ல…", "🙁 🙅", "no illa illai not nahi sorry none", 1.4,
  fig("spool", F("half", "sad", "sad", k=.86), a=dict(left="down", right="wide", rh="palm"), move=dict(turn=swing(6, 2))), cap("இல்ல…", size=108))

p = "laugh"
S(p, "haha-button", "button that laughs until it cries", "HAHAHA", "😂 🤣", "laugh lol haha funny sirippu comedy hasi joke", 1.0,
  fig("button", F("squeeze", "laugh", eye_y=-26, mouth_y=26), y=186, a=dict(left="belly", right="belly"), over=spray(74, -10, .95), move=dict(turn=shiver(5, 6), sy=beat(1, .94, 3))), cap("HAHAHA", size=96, fill=GOLD, move="shake"))
S(p, "rofl-yarn", "ball of yarn that rolls on the floor laughing", "", "🤣", "rofl laugh rolling lol haha vizhundhu sirippu", 1.8,
  G(tube(smooth((20, 408), (120, 430), (220, 414), (330, 430), (420, 416), (492, 428)), SEA, 14)), G(fig("yarn", F("squeeze", "laugh", eye_y=-26, mouth_y=26), y=246, k=1.32, a=dict(left="belly", right="up"), l=False, loose=False, foot=0, move=dict(turn=[(0, -28), (.5, 38), (1, -28)])), x=[(0, -34), (.5, 34), (1, -34)]), [G(words("HA", x, y, 62, GOLD), at=(x, y), k=beat(.8, 1.15, 2)) for x, y in ((86, 92), (430, 110))])
S(p, "pfff-thimble", "thimble that tries not to laugh", "Pfffff…", "🤭 😆", "laugh hold giggle sirippu trying not", 1.6,
  fig("thimble", F("squeeze", "none", "up", k=.9, blush=True), specs=True, a=dict(left=((40, 36), (-54, 34)), right=((40, 36), (-54, 34))), move=dict(x=shiver(4, 12), sx=beat(1, 1.05, 2))), cap("Pfffff…", size=92))
S(p, "lol-knot", "knot that laughs", "LOL", "😆 😂", "lol laugh haha funny sirippu", 1.0,
  fig("knot", F("happy", "laugh", eye_y=-30, mouth_y=20), y=206, k=1.1, sway=swing(16, 2), move=dict(sy=beat(1, .94, 2))), cap("LOL", size=126, fill="8FE3D2", move="beat"))
S(p, "hehe-needle", "needle that grins to itself", "Hehe…", "😏 😼", "hehe sly plan naughty smirk kedi", 1.8,
  fig("needle", F("sly", "smirk", "angry", k=.84, eye_y=-24, mouth_y=38), y=216, a=dict(left=((44, 62), (-46, 82)), right=((44, 62), (-46, 82)), lm=swing(3, 3), rm=swing(3, 3, first=-1)), move=dict(sy=beat(1, .97, 3))), cap("Hehe…", x=350, y=420, size=88))
S(p, "mudiyala", "button that cannot take any more", "முடியல!", "🤣 😩", "mudiyala cant laugh stop enough too much unable", 1.4,
  G(put([button(F("squeeze", "laugh", eye_y=-26, mouth_y=26), RED), arms(102, 12, RED, "belly", "up", rm=swing(14, 4))], 256, 214, 1.24, -78), at=(256, 330), turn=shiver(3, 6), sy=beat(1, .95, 3)), put(spray(0, 0, 1.2), 150, 120), cap("முடியல!", size=104, fill=GOLD, move="shake"))
S(p, "popcorn-spool", "spool that watches with popcorn", "Continue…", "🍿 😎", "popcorn drama watching gossip fight entertainment continue", 1.6,
  fig("spool", F("open", "full", k=.86, eye_y=-20), a=dict(left="hip", right=((56, 40), (-34, 26)), rm=[(0, 0), (.4, -16), (.6, -16), (1, 0)]), over=[put(shades(.92), 0, -8)]), put(popcorn(), 178, 330, 1.05), cap("Continue…", y=458, size=80))
S(p, "muahaha", "scissors with an evil laugh", "Muahaha!", "😈", "evil laugh villain revenge plan muahaha", 1.2,
  put(burst(210, NIGHT, 18, .8), 256, 206), fig("scissors", F("sly", "laugh", "angry", k=.8, mouth_y=34), y=224, k=.96, a=dict(left="up", right="up", lh="palm", rh="palm"), open_=30, move=dict(sy=beat(1, .95, 3))), cap("Muahaha!", size=88, fill="C9C8FF", move="shake"))
S(p, "gethu-button", "button with sunglasses", "Gethu!", "😎 🔥", "cool swag style gethu mass sunglasses boss", 2.2,
  fig("button", F("open", "smirk", blink=False), a=dict(left="hip", right="out", rh="point"), over=[G(put(shades(1.06), 0, -10), y=[(0, 0), (.55, 0), (.62, -150, "|"), (.9, 0, "<"), (1, 0)])], move=rock(3)), sparkle(404, 92, 30), cap("Gethu!", size=108, fill=GOLD))
S(p, "awkward-patch", "patch of cloth that laughs awkwardly", "Heh… heh…", "😅 😬", "awkward sorry oops embarrassed heh samalikka", 1.8,
  fig("patch", F("open", "teeth", "sad", look=(.8, -.2), sweat=True), k=1.1, a=dict(left="down", right="head"), move=dict(sx=beat(1, 1.02, 2))), cap("Heh… heh…", size=80))
S(p, "aiyo-palm", "button with its hand over its face", "Aiyo…", "🤦", "facepalm aiyo aiyyo oh no stupid silly god", 2.2,
  fig("button", F("shut", "flat", "sad"), a=dict(left="down", right=((74, 34), (-84, -30)), rh="palm", rm=[(0, 0), (.2, 4), (.4, 0), (1, 0)]), move=dict(turn=swing(5, 2))), cap("Aiyo…", size=108))
S(p, "dead-yarn", "ball of yarn that died of laughter", "I'm dead", "💀 👻", "dead died laughing ghost rip lol", 2.4,
  fig("yarn", F("x", "tongue"), y=280, k=.98, colour=SEA, l=False, a=dict(left="wide", right="wide"), move=dict(sy=beat(1, .97))), G(P(curve(200, 176, 190, 60, 322, 60, 312, 176, 300, 158, 288, 190, 274, 172, 262, 160, 250, 190, 236, 174, 226, 160, 214, 186, 200, 176) + [("Z",)], "FFFFFFE8", INK, W, rim=True), put(face("happy", "grin", k=.62), 256, 122), put([o(ellipse(0, 0, 36, 10), None, GOLD, 8)], 256, 48), y=beat(6, -14), x=swing(8, 1), at=(256, 120)), cap("I'm dead", y=452, size=88))
S(p, "summa", "needle that was only joking", "Summa!", "😜 😝", "joke kidding summa just mazaak fun tease", 1.6,
  fig("needle", F("open", "tongue", "up", left="happy", k=.84, eye_y=-24, mouth_y=34), y=214, a=dict(left="ear", right="ear", lh="palm", rh="palm", lm=swing(8, 3), rm=swing(8, 3, first=-1)), move=rock(6, 1)), cap("Summa!", y=424, size=100, fill=GOLD, x=300))

p = "wow"
S(p, "ennadhu", "button that cannot believe it", "Ennadhu?!", "😱 😳", "what shock ennadhu enna kya shocked surprise omg", 1.4,
  put(burst(214, SUN, 18, .82), 256, 196), fig("button", F("wide", "shout", "up", mouth_y=42), y=196, k=1.02, a=dict(left="ear", right="ear", lh="palm", rh="palm"), move=dict(sy=[(0, 1), (.1, 1.12), (.25, 1), (1, 1)], x=shiver(4, 8, .2, .9))), cap("Ennadhu?!", size=92, move="shake"))
S(p, "faint-needle", "needle that faints", "Aiyayo!", "😵 😱", "faint aiyayo aiyaiyo shock oh no mayakkam", 2.6,
  G(put([needle(F("x", "o", "sad", k=.86, eye_y=-22, mouth_y=38)), arms(56, 26, STEEL, left=((40, -30), (20, -84)), right="wide", lh="palm", rh="palm")], 306, 206, .98), at=(306, 456), turn=[(0, 0), (.1, 5), (.22, -7), (.34, 6), (.62, -44, "<"), (.68, -39), (.74, -44), (.9, -44), (1, 0)]), cap("Aiyayo!", y=440, size=92, x=300, fill=GOLD), put([G(P(star(x, y, 15), GOLD, INK, 5, rim=True), at=(x, y), turn=[(0, 0), (1, 360, "-")]) for x, y in ((-60, 0), (0, -22), (60, 0))], 356, 70))
S(p, "kya-yarn", "ball of yarn that comes undone from shock", "क्या?!", "😲 ❓", "kya what shock enna ennadhu surprise", 1.4,
  G(P(smooth((60, 330), (30, 270), (80, 230), (40, 170), (90, 120), (60, 70)), None, INK, 28, rim=True), P(smooth((60, 330), (30, 270), (80, 230), (40, 170), (90, 120), (60, 70)), None, SEA, 12, more=[smooth((60, 330), (90, 270), (30, 230), (90, 170), (40, 120), (90, 70))], morph=beat(0, 0, 1)), at=(60, 330), turn=swing(4, 2)), fig("yarn", F("wide", "shout", "up", mouth_y=42), x=276, a=dict(left="up", right="up", lh="palm", rh="palm"), loose=False, move=jump(26, 1)), cap("क्या?!", size=112, fill=GOLD))
S(p, "wow-knot", "knot with stars in its eyes", "Wow!", "🤩 😍", "wow amazing great super star", 1.6,
  fig("knot", F("star", "laugh", mouth_y=36), y=210, k=1.1, sway=swing(10, 2), move=jump(24)), sparkle(80, 80, 28), sparkle(432, 70, 34, late=.4), cap("Wow!", size=124, fill=GOLD, move="beat"))
S(p, "semma-button", "button on fire", "Semma!", "🔥 🤩", "semma super awesome fire great mass lit", 1.2,
  [put(fire(1.35), x, 210, k) for x, k in ((110, 1), (402, 1), (256, 1.55))], fig("button", F("star", "grin", "angry"), y=214, k=1.06, a=dict(left="flex", right="up", rh="up")), cap("Semma!", size=112, fill=GOLD, move="beat"))
S(p, "vera-level", "knot with a crown in the light", "Vera level", "👑 🔥", "vera level next level super best king awesome mass", 2.4,
  put(halo(196, NIGHT), 256, 200), fig("knot", F("shut", "smirk"), y=222, k=.98, sway=swing(6, 1), over=[G(put(crown(), 0, -112, 1.05), at=(0, -80), turn=swing(4, 1))]), sparkle(96, 96, 28), sparkle(420, 110, 24, late=.5), cap("Vera level", size=96, fill=GOLD, move="pop"))
S(p, "super-spool", "spool with two thumbs up in the light", "சூப்பர்!", "👏 👍", "super great nice good nalla excellent badhiya", 1.8,
  put(halo(186, ROSE), 256, 192), fig("spool", F("happy", "laugh", k=.86, mouth_y=34), y=192, k=1.02, a=dict(left="wide", right="wide", lh="up", rh="up", lm=swing(10, 2), rm=swing(10, 2, first=-1))), cap("சூப்பர்!", size=106, fill=GOLD, move="pop"))
S(p, "omg-thimble", "thimble whose glasses jump off", "OMG!", "😱 👓", "omg shock god glasses surprise kadavule", 1.6,
  fig("thimble", F("wide", "o", "up", k=.9), a=dict(left="ear", right="ear", lh="palm", rh="palm"), over=[G([P(ellipse(s * 42, -10, 39, 37), "FFFFFF50", INK, W, rim=True) for s in (-1, 1)], P(arc(0, -10, 9, 7, 180, 360), None, INK, W), y=[(0, -86), (.4, -100), (.7, -4, "<"), (.8, -4), (.95, -96, ">"), (1, -86)], turn=swing(10, 1), at=(0, -10))]), cap("OMG!", size=120, fill="FF8F7A", move="shake"))
S(p, "appadiya", "ball of yarn whose jaw drops", "அப்படியா?!", "😮 😯", "really is it appadiya oh nijama sach surprise", 2.0,
  fig("yarn", F("wide", "none", "up", eye_y=-34), a=dict(left="down", right="down"), over=[G(mouth("shout", 0, 24, 1.15), at=(0, 0), sy=[(0, 1.0), (.3, 1.25, "^"), (.8, 1.25), (1, 1)])]), cap("அப்படியா?!", size=92, fill=GOLD))
S(p, "oho-side-eye", "button that looks from the side", "Oho…", "👀 😏", "oho side eye suspicious doubt really hmm look", 2.4,
  fig("button", lambda c: [G(one_eye(s * 42, -14, 31, "open", (0, .1), s, tone(c, .86))[0]) for s in (-1, 1)] + [G([P(ellipse(s * 42, -12, 17), INK), P(ellipse(s * 42 - 6, -18, 5), WHITE)], x=[(0, 12), (.35, 12), (.5, -12), (.85, -12), (1, 12)]) for s in (-1, 1)] + [P(poly((s * 42 - 32, -30 + s * 2), (s * 42 + 32, -30 - s * 2), close=False), None, INK, W * 1.4) for s in (-1, 1)] + mouth("skew", 0, 46), a=dict(left="hip", right="chin")), cap("Oho…", size=112))
S(p, "doubt-needle", "needle that looks through a magnifying glass", "Doubt…", "🔍 🧐", "doubt suspicious sandhegam check search magnifier shak", 2.0,
  fig("needle", F("half", "skew", "one", k=.84, eye_y=-24, mouth_y=42), x=228, y=212, a=dict(left="hip")), G(put(glass(), 300, 182, 1.35), P(ellipse(300, 182, 30), INK), P(ellipse(290, 172, 9), WHITE), P(poly((248, 158), (352, 158), close=False), None, INK, 12), at=(300, 182), x=swing(12, 1), y=beat(0, -8)), cap("Doubt…", y=424, x=320, size=94))
S(p, "boom-button", "button whose top blows off", "BOOM!", "🤯 💥", "mind blown boom shock wow crazy", 1.8,
  put(bang(110), 256, 92), G(put([G(button(lambda c: [], RED), clip=rrect(-130, -4, 260, 130, 0)), P(ellipse(0, -4, 111, 16), "7A2A1E", INK, W)], 256, 250, 1.2)), put([arms(102, 12, RED, "out", "out", "palm", "palm"), legs(40, 98, RED)], 256, 250, 1.0 * 1.2), put([mouth("shout", 0, 54, .9), P(ellipse(-42, 22, 24), WHITE, INK, 8), P(ellipse(42, 22, 24), WHITE, INK, 8), P(ellipse(-42, 22, 8), INK), P(ellipse(42, 22, 8), INK)], 256, 250, 1.2),
  G(put([G(button(lambda c: [], RED), clip=rrect(-130, -130, 260, 126, 0)), P(ellipse(0, -4, 111, 16), None, INK, W)], 256, 250, 1.2), at=(256, 150), y=[(0, -34), (.4, -66, ">"), (.75, -24, "<"), (1, -34)], turn=[(0, 8), (.4, 14), (1, 8)]), cap("BOOM!", y=462, size=88, fill=GOLD))
S(p, "shabash", "thimble that claps", "शाबाश!", "👏", "bravo well done shabash good claps super vaazhthukkal", 1.0,
  fig("thimble", F("happy", "laugh", k=.9, mouth_y=36), specs=True, a=dict(left=((40, 58), (-64, 60)), right=((40, 58), (-64, 60)), lh="palm", rh="palm", lm=[(0, 0), (.25, 14), (.5, 0), (.75, 14), (1, 0)], rm=[(0, 0), (.25, -14), (.5, 0), (.75, -14), (1, 0)])), cap("शाबाश!", size=106, fill=GOLD, move="beat"))
S(p, "kya-baat", "ball of yarn that is full of admiration", "Kya baat hai!", "👏 🤩", "great kya baat hai wow super admire nice", 1.6,
  fig("yarn", F("star", "grin", blush=True), a=dict(left="chin", right="up", rh="ok", rm=swing(8, 2)), colour=PLUM, move=nod(1)), sparkle(96, 84, 26), cap("Kya baat hai!", size=80, fill=GOLD))
S(p, "mass-scissors", "pair of scissors that walks away from a fire", "Mass!", "🔥 😎", "mass style hero entry gethu cool", 1.6,
  [put(fire(1.5), x, 196, k) for x, k in ((96, 1.1), (416, 1.1), (180, 1.3), (336, 1.3))], fig("scissors", F("open", "smirk", k=.8), y=228, k=.98, a=dict(left="hip", right="hip"), open_=24, over=[put(shades(.78), 0, -10)], move=dict(turn=swing(3, 2))), cap("Mass!", size=118, fill=GOLD, move="pop"))
