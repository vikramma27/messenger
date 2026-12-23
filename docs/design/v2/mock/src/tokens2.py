# Loom v2 tokens: chrome (ink) + eight dyes generated in OKLCH and checked for contrast.
# python tokens2.py  -> ../../tokens.json and C:/Temp/msg2/contrast.md
import json, math, os
HERE = os.path.dirname(os.path.abspath(__file__)); OUT = os.path.join(HERE, "..", "..", "tokens.json")

def srgb_to_lin(c): return c/12.92 if c <= 0.04045 else ((c+0.055)/1.055)**2.4
def lin_to_srgb(c): return 12.92*c if c <= 0.0031308 else 1.055*c**(1/2.4)-0.055
def hex2rgb(h): return [int(h[i:i+2], 16)/255 for i in (1, 3, 5)]
def rgb2hex(r): return "#" + "".join(f"{round(max(0,min(1,x))*255):02X}" for x in r)
def lum(h): r = [srgb_to_lin(x) for x in hex2rgb(h)]; return 0.2126*r[0]+0.7152*r[1]+0.0722*r[2]
def cr(a, b): x, y = sorted([lum(a), lum(b)]); return (y+0.05)/(x+0.05)
def oklch2hex(L, C, H):
    a, b = C*math.cos(math.radians(H)), C*math.sin(math.radians(H))
    l_ = L+0.3963377774*a+0.2158037573*b; m_ = L-0.1055613458*a-0.0638541728*b; s_ = L-0.0894841775*a-1.2914855480*b
    l, m, s = l_**3, m_**3, s_**3
    r = [4.0767416621*l-3.3077115913*m+0.2309699292*s, -1.2684380046*l+2.6097574011*m-0.3413193965*s, -0.0041960863*l-0.7034186147*m+1.7076147010*s]
    return r
def in_gamut(r): return all(-1e-4 <= x <= 1+1e-4 for x in r)
def ok(L, C, H):
    while C > 0 and not in_gamut(oklch2hex(L, C, H)): C -= 0.002
    return rgb2hex([lin_to_srgb(max(0, min(1, x))) for x in oklch2hex(L, C, H)])
def mix(a, b, t): A, B = hex2rgb(a), hex2rgb(b); return rgb2hex([A[i]*(1-t)+B[i]*t for i in range(3)])

CHROME = {
 "light": {"bg": "#F8F6F1", "surface": "#FFFFFF", "surface2": "#EFECE5", "surface3": "#E4E0D7", "line": "#E2DED5", "lineStrong": "#7C776D",
   "text": "#17150F", "text2": "#55514A", "text3": "#6B665D", "ink": "#17150F", "onInk": "#F8F6F1",
   "bubbleOut": "#1E1C17", "onBubbleOut": "#F8F6F1", "bubbleOutMeta": "#C9C4B9",
   "danger": "#B3261E", "onDanger": "#FFFFFF", "success": "#1F6B3A", "warn": "#8A5600", "scrim": "#17150F", "vault": "#0E0D0C"},
 "dark": {"bg": "#121110", "surface": "#1B1A18", "surface2": "#242220", "surface3": "#2E2C29", "line": "#2F2C29", "lineStrong": "#8A847A",
   "text": "#F1EEE7", "text2": "#BAB4A9", "text3": "#A29C91", "ink": "#F1EEE7", "onInk": "#121110",
   "bubbleOut": "#EAE6DD", "onBubbleOut": "#17150F", "bubbleOutMeta": "#5A564E",
   "danger": "#FF8A7A", "onDanger": "#3A0A05", "success": "#7BD69C", "warn": "#E8B858", "scrim": "#000000", "vault": "#0B0A09"}}

# Eight dyes: (name, OKLCH hue, chroma). Lightness is solved so every role meets its contrast floor.
DYES = [("madder", 33, 0.17), ("marigold", 68, 0.15), ("moss", 132, 0.13), ("spruce", 178, 0.10),
        ("woad", 245, 0.13), ("indigo", 280, 0.16), ("plum", 322, 0.14), ("rose", 2, 0.16)]

def solve(H, C, cond, lo, hi, darker_first):
    # walk L; return the most saturated-looking (closest to the boundary) colour meeting cond
    steps = [lo + (hi-lo)*i/200 for i in range(201)]
    if not darker_first: steps = steps[::-1]
    best = None
    for L in steps:
        h = ok(L, C, H)
        if cond(h): best = h
        else: break
    return best

dyes = {"light": {}, "dark": {}}
for name, H, C in DYES:
    lb, db = CHROME["light"]["bg"], CHROME["dark"]["bg"]
    # light: 'solid' carries white text (>=4.5) and reads as text on bg (>=4.5): highest L that passes
    solid_l = solve(H, C, lambda h: cr(h, "#FFFFFF") >= 4.6 and cr(h, lb) >= 4.95, 0.30, 0.75, True)
    tint_l = mix(lb, solid_l, 0.10); ground_l = mix(lb, solid_l, 0.035)
    # dark: 'solid' is light, carries dark text and reads as text on the dark bg: lowest L that passes
    solid_d = solve(H, C*0.85, lambda h: cr(h, db) >= 6.0 and cr(h, "#121110") >= 6.0, 0.95, 0.55, True)
    tint_d = mix(db, solid_d, 0.16); ground_d = mix(db, solid_d, 0.05)
    # cloth: the full-bleed dyed field of a moment (welcome, incoming call). Light: the solid. Dark: a deep dye under light text.
    cloth_d = solve(H, C*0.9, lambda h: cr(h, "#F1EEE7") >= 7.0, 0.20, 0.60, True)
    dyes["light"][name] = {"solid": solid_l, "onSolid": "#FFFFFF", "tint": tint_l, "ground": ground_l, "cloth": solid_l, "onCloth": "#FFFFFF"}
    dyes["dark"][name] = {"solid": solid_d, "onSolid": "#121110", "tint": tint_d, "ground": ground_d, "cloth": cloth_d, "onCloth": "#F1EEE7"}

rows = []
def chk(th, a, b, A, B, floor):
    r = cr(A, B); rows.append((th, a, b, A, B, round(r, 2), floor, "ok" if r >= floor else "FAIL"))
for th, t in CHROME.items():
    for a, b, f in [("text", "bg", 4.5), ("text", "surface", 4.5), ("text", "surface2", 4.5), ("text2", "bg", 4.5), ("text2", "surface", 4.5),
                    ("text3", "bg", 4.5), ("text3", "surface", 4.5), ("text3", "surface2", 4.5), ("onInk", "ink", 4.5),
                    ("onBubbleOut", "bubbleOut", 4.5), ("bubbleOutMeta", "bubbleOut", 4.5), ("lineStrong", "bg", 3), ("lineStrong", "surface", 3),
                    ("danger", "bg", 4.5), ("onDanger", "danger", 4.5), ("success", "bg", 4.5), ("warn", "bg", 4.5)]:
        chk(th, a, b, t[a], t[b], f)
    for n, d in dyes[th].items():
        chk(th, f"{n}.solid", "bg", d["solid"], t["bg"], 4.5)
        chk(th, f"{n}.solid", "ground", d["solid"], d["ground"], 4.5)
        chk(th, f"{n}.onSolid", f"{n}.solid", d["onSolid"], d["solid"], 4.5)
        chk(th, "text", f"{n}.tint", t["text"], d["tint"], 4.5)
        chk(th, "text2", f"{n}.tint", t["text2"], d["tint"], 4.5)
        chk(th, "text", f"{n}.ground", t["text"], d["ground"], 4.5)
        chk(th, "text2", f"{n}.ground", t["text2"], d["ground"], 4.5)
        chk(th, "bubbleOut", f"{n}.ground", t["bubbleOut"], d["ground"], 3)
        chk(th, f"{n}.onCloth", f"{n}.cloth", d["onCloth"], d["cloth"], 4.5)
fails = [r for r in rows if r[-1] == "FAIL"]
md = ["| theme | foreground | background | fg | bg | ratio | floor | result |", "|---|---|---|---|---|---|---|---|"]
md += [f"| {r[0]} | {r[1]} | {r[2]} | `{r[3]}` | `{r[4]}` | {r[5]} | {r[6]} | {r[7]} |" for r in rows]
os.makedirs("C:/Temp/msg2", exist_ok=True)
open("C:/Temp/msg2/contrast.md", "w", encoding="utf-8").write("\n".join(md))
tok = {"name": "Loom", "version": 2, "font": {"family": "Anek Tamil", "file": "AnekTamil[wdth,wght].ttf", "axes": {"wght": [100, 800], "wdth": [75, 125]}},
       "chrome": CHROME, "dyes": dyes, "appDye": "madder",
       "players": {"p1": ["indigo", "circle"], "p2": ["marigold", "square"], "p3": ["moss", "triangle"], "p4": ["rose", "diamond"]},
       "type": {
         "display":  {"size": 40, "line": 44, "wght": 620, "wdth": 122, "track": -0.5},
         "headline": {"size": 28, "line": 34, "wght": 600, "wdth": 112, "track": -0.25},
         "title":    {"size": 21, "line": 27, "wght": 600, "wdth": 104, "track": 0},
         "titleS":   {"size": 17, "line": 23, "wght": 600, "wdth": 100, "track": 0},
         "body":     {"size": 17, "line": 25, "wght": 420, "wdth": 100, "track": 0, "tamilLine": 28},
         "bodyS":    {"size": 15, "line": 21, "wght": 420, "wdth": 100, "track": 0, "tamilLine": 24},
         "label":    {"size": 15, "line": 20, "wght": 560, "wdth": 100, "track": 0.1},
         "caption":  {"size": 14, "line": 19, "wght": 460, "wdth": 100, "track": 0.1},
         "micro":    {"size": 12, "line": 16, "wght": 520, "wdth": 96, "track": 0.2, "features": "tnum"},
         "numeral":  {"size": 56, "line": 56, "wght": 300, "wdth": 125, "track": -1, "features": "tnum"}},
       "space": [2, 4, 8, 12, 16, 20, 24, 32, 40, 56],
       "radius": {"tie": 6, "bubble": 20, "card": 24, "sheet": 32, "key": 999, "chip": 12, "field": 16, "button": 18},
       "stroke": {"thread": 4.0, "threadRow": 3.5, "hairline": 1.0, "knot": 12, "future": [3, 6], "cordPly": {"lightCord": "#0000001F", "darkCord": "#FFFFFF38", "dash": [0.16, 0.46], "width": 0.8}, "cordShadow": {"dx": 0.35, "dy": 0.6, "alpha": 0.16}},
       "motion": {
         "pluck":  {"type": "damped-sine", "freqHz": 7.5, "decay": 7.0, "ampDp": 6, "durationMs": 620},
         "springTie":   {"dampingRatio": 0.62, "stiffness": 520},
         "springSettle":{"dampingRatio": 0.85, "stiffness": 380},
         "springSag":   {"dampingRatio": 0.48, "stiffness": 300},
         "springPage":  {"dampingRatio": 1.0, "stiffness": 420},
         "fadeShortMs": 120, "fadeMs": 200, "enterMs": 280, "exitMs": 180},
       "haptics": {
         "_note": "API 30+: VibrationEffect.Composition primitives with scale; below: the HapticFeedbackConstants fallback. All optional (Settings > Notifications and sounds > Haptics).",
         "messageInOpenChat": {"primitive": "LOW_TICK", "scale": 0.4, "fallback": "CLOCK_TICK"},
         "send": {"primitive": "TICK", "scale": 0.6, "fallback": "CONFIRM"},
         "scheduleSet": {"primitives": [["TICK", 0.5, 0], ["QUICK_RISE", 0.35, 40]], "fallback": "CONFIRM"},
         "reelDetent": {"primitive": "LOW_TICK", "scale": 0.3, "fallback": "CLOCK_TICK", "every": "15 min"},
         "barSwitch": {"primitive": "TICK", "scale": 0.3, "fallback": "CLOCK_TICK"},
         "vaultDigit": {"primitive": "LOW_TICK", "scale": 0.5, "fallback": "KEYBOARD_TAP"},
         "vaultOpen": {"primitives": [["QUICK_RISE", 0.5, 0], ["THUD", 0.4, 120]], "fallback": "CONFIRM"},
         "vaultWrong": {"primitives": [["THUD", 0.6, 0], ["THUD", 0.4, 90]], "fallback": "REJECT"},
         "markStroke": {"primitive": "LOW_TICK", "scale": 0.25, "fallback": "none", "every": "24 dp of drawn length, max 12 per stroke"},
         "diceRoll": {"primitives": [["TICK", 0.4, 0], ["TICK", 0.35, 70], ["TICK", 0.3, 150], ["CLICK", 0.6, 260]], "fallback": "CONFIRM"}},
       "sound": {
         "_note": "Plucked-string family made offline by a deterministic Karplus-Strong script (48 kHz mono, Ogg Vorbis q3); pitch per dye; -18 dBFS peak; off when the ringer is silent.",
         "pitch": {"madder": "C4", "marigold": "D4", "moss": "E4", "spruce": "G4", "woad": "A4", "indigo": "C5", "plum": "D5", "rose": "E5"},
         "messageInOpenChat": {"notes": ["dye"], "ms": 180, "gain_db": -24},
         "notification": {"notes": ["dye", "dye+7"], "gapMs": 90, "ms": 420},
         "send": {"kind": "filtered-noise swish", "ms": 110, "gain_db": -28},
         "scheduled": {"notes": ["dye", "dye+5"], "gapMs": 140, "ms": 360, "gain_db": -24},
         "ringtone": {"notes": ["caller", "you", "caller+7", "you+5"], "gapMs": 160, "loopGapMs": 1200, "maxSeconds": 45},
         "turn": {"notes": ["dye", "dye+4", "dye+7"], "gapMs": 110},
         "vaultOpen": {"notes": ["C4", "G4"], "gapMs": 60, "gain_db": -26}},
       "layout": {"statusBar": 36, "topBar": 64, "bottomBar": 80, "gestureArea": 24, "composer": 72, "row": 78, "rowAvatar": 52,
                  "threadX": 10, "threadWidth": 4, "tieLength": 16, "knot": 12, "bubbleMax": 300, "fab": 60, "sheetTopRadius": 32,
                  "listPane": 380, "rail": 88, "detailMax": 720},
       "contrastFails": len(fails)}
json.dump(tok, open(OUT, "w", encoding="utf-8"), indent=1)
print("fails", len(fails)); [print(f) for f in fails]
for th in dyes: print(th, {k: v["solid"] for k, v in dyes[th].items()})
