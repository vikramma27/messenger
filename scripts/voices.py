"""Makes the voices of the app: for each one a sound for a message and a ringtone. Everything is computed here (own work, CC0).
Run: python scripts/voices.py [VOICE...]   The files go to android/app/src/main/res/raw as v_NAME.ogg (message) and r_NAME.ogg (call)."""
import os, re, subprocess, sys
import numpy as np

RATE = 48000
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "android", "app", "src", "main", "res", "raw")
rnd = np.random.default_rng(7)


def hz(note):
    """'A4' -> 440"""
    name, octave = re.match(r"([A-G]#?)(\d)", note).groups()
    return 440.0 * 2 ** (("C C# D D# E F F# G G# A A# B".split().index(name) - 9) / 12 + int(octave) - 4)


def t(sec):
    return np.arange(int(sec * RATE)) / RATE


def tone(freq, sec):
    """A sine whose pitch may change: freq is a number or one value for each sample."""
    return np.sin(2 * np.pi * np.cumsum(np.broadcast_to(freq, int(sec * RATE))) / RATE)


def fade(x, a=0.004, r=0.03):
    n, m = max(1, int(a * RATE)), max(1, int(r * RATE))
    x = x.copy(); x[:n] *= np.linspace(0, 1, n); x[-m:] *= np.linspace(1, 0, m)
    return x


def band(x, low, high):
    """Only what lies between two pitches, with soft edges."""
    f = np.fft.rfftfreq(len(x), 1 / RATE); s = np.fft.rfft(x)
    return np.fft.irfft(s / (1 + (low / np.maximum(f, 1)) ** 6) ** 0.5 / (1 + (f / high) ** 6) ** 0.5, len(x))


def mix(sec, *parts):
    out = np.zeros(int(sec * RATE))
    for at, x in parts:
        i = int(at * RATE); x = x[: max(0, len(out) - i)]; out[i:i + len(x)] += x
    return out


def room(x, sec, wet, loop=False, tone_hz=5000):
    """A small room around the sound. In a loop the end of the room falls onto the beginning, so that it goes round without a seam."""
    n = int(sec * RATE); tail = band(rnd.normal(size=n), 250, tone_hz) * np.exp(-np.arange(n) / RATE * 6.9 / sec); tail /= np.sqrt(np.sum(tail ** 2))
    m = len(x) + n; w = np.fft.irfft(np.fft.rfft(x, m) * np.fft.rfft(tail, m), m)
    if loop:
        w[:n] += w[len(x):len(x) + n]; w = w[: len(x)]; return x + wet * w
    return np.concatenate([x, np.zeros(n)]) + wet * w


# ---- instruments

def string(note, sec, level=1.0, bright=0.5):
    """A plucked string (Karplus-Strong) with a fractional delay, so that it is in tune."""
    f = hz(note); n = int(RATE / f - 0.5); frac = RATE / f - 0.5 - n; c = (1 - frac) / (1 + frac)
    b = band(rnd.uniform(-1, 1, n + 64), 60, 1500 + 7000 * bright)[:n]; b -= b.mean(); b /= np.abs(b).max()
    out = np.empty(int(sec * RATE)); buf = list(b); i = 0; last = ap = 0.0; damp = 0.5 ** (1 / (f * 0.45))
    for k in range(len(out)):
        x = buf[i]; out[k] = x; y = damp * 0.5 * (x + last); last = x
        a = c * (y - ap) + prev if k else y; prev = y; ap = a; buf[i] = a; i = (i + 1) % n
    return fade(out * level, 0.001, sec * 0.3)


def struck(note, sec, partials, level=1.0, click=0.0):
    """Something hard that is struck: partials are (ratio, strength, seconds until it is a thousandth)."""
    x = sum(a * tone(hz(note) * r, sec) * np.exp(-t(sec) * 6.9 / d) for r, a, d in partials if hz(note) * r < 16000)
    if click: x = x + click * band(rnd.normal(size=len(x)), 1500, 8000) * np.exp(-t(sec) * 500)
    return fade(x * level / sum(a for _, a, _ in partials), 0.0015)


GLASS = [(1, 1, 1.6), (2.0, 0.18, 0.9), (2.76, 0.42, 0.9), (5.4, 0.2, 0.45), (8.9, 0.07, 0.2)]
TINE = [(1, 1, 1.3), (2.0, 0.4, 0.8), (3.01, 0.22, 0.45), (6.27, 0.2, 0.22), (9.4, 0.06, 0.1)]
WOOD = [(1, 1, 0.32), (3.93, 0.4, 0.13), (9.2, 0.16, 0.06)]


def chirp(points, sec, level=1.0, buzz=0.0):
    """A bird: the pitch runs through points of (share of the time, pitch in Hz), with a little roughness."""
    n = int(sec * RATE); u = np.linspace(0, 1, n); f = np.interp(u, *zip(*points))
    if buzz: f = f * (1 + buzz * np.sin(2 * np.pi * 95 * t(sec)[:n]))
    x = np.sin(2 * np.pi * np.cumsum(f) / RATE); x = x + 0.12 * np.sin(4 * np.pi * np.cumsum(f) / RATE)
    return x * np.sin(np.pi * np.clip(u, 0, 1)) ** 0.7 * level


def drop(f, level=1.0, sec=0.22):
    """A drop of water: the bubble rings higher as it closes."""
    s = t(sec)
    return fade(tone(f * (1 + 0.9 * (1 - np.exp(-s * 16))), sec) * np.exp(-s * 26) * level, 0.002)


def reed(note, sec, level=1.0, start=None):
    """A flute of cane: breath, a bend into the note, a slow tremble."""
    s = t(sec); f0 = hz(start or note); f = hz(note) + (f0 - hz(note)) * np.exp(-s * 22)
    f = f * (1 + 0.006 * np.sin(2 * np.pi * 5.1 * s) * np.clip((s - 0.18) * 4, 0, 1)); p = 2 * np.pi * np.cumsum(f) / RATE
    x = np.sin(p) + 0.32 * np.sin(2 * p) + 0.14 * np.sin(3 * p) + 0.05 * np.sin(4 * p)
    breath = band(rnd.normal(size=len(s)), hz(note) * 0.9, hz(note) * 4) * (0.12 + 0.5 * np.exp(-s * 40))
    return fade((x + breath) * level, 0.035, min(0.16, sec * 0.4))


def clay(kind, level=1.0):
    """A clay pot under the hand: b the belly, r the rim, s a slap."""
    if kind == "b": s = t(0.5); return fade((tone(78 + 40 * np.exp(-s * 38), 0.5) * np.exp(-s * 9) + 0.35 * tone(196, 0.5) * np.exp(-s * 20)) * level, 0.002)
    if kind == "r": s = t(0.3); return fade(sum(a * tone(f, 0.3) * np.exp(-s * d) for f, a, d in ((640, 0.7, 26), (1510, 0.45, 40), (2730, 0.2, 60))) * level, 0.001)
    s = t(0.16); return fade((band(rnd.normal(size=len(s)), 500, 3200) * np.exp(-s * 60) * 0.9 + 0.5 * tone(330, 0.16) * np.exp(-s * 38)) * level, 0.001)


def soft(note, sec, level=1.0):
    """Two warm voices a hair apart, for places where people sit together."""
    s = t(sec); f = hz(note); x = tone(f * 1.0025, sec) + tone(f * 0.9975, sec) + 0.25 * tone(2 * f, sec) + 0.5 * tone(f / 2, sec)
    return x * np.sin(np.pi * np.linspace(0, 1, len(s))) ** 1.4 * level / 2.5


def line(play, beat, notes):
    """'A4 . C5 E5' -> parts for mix; a dot is a rest, a star before a note plays it louder, | is only for the eye."""
    out = []
    for k, n in enumerate(n for n in notes.split() if n != "|"):
        if n != ".": out.append((k * beat, play(n.lstrip("*")) * (1.0 if n[0] == "*" else 0.74)))
    return out


# ---- voices: (message, ringtone as a loop)

def loom():
    p = lambda sec, lv=0.8, br=0.5: lambda n: string(n, sec, lv, br)
    m = mix(1.1, (0, string("A4", 1.0, 0.9)), (0.105, string("E5", 1.0, 0.8)), (0.21, string("B5", 0.85, 0.45, 0.8)))
    b = 0.155; r = mix(32 * b, *line(p(1.5), b, "*A4 E5 . B4 *E5 . A5 . | *F#4 D5 . A4 *D5 . F#5 . | *G4 D5 . B4 *D5 . G5 . | *E4 B4 . E5 *G#5 . B5 ."),
               *line(p(2.0, 0.55, 0.2), b * 8, "A2 D3 G2 E2"))
    return room(m, 0.5, 0.16), room(r, 0.7, 0.16, True)


def wagtail():
    """Its call is two syllables, 'chis-sick', and its walk is a wag of the tail."""
    chis = chirp([(0, 3300), (0.25, 4900), (0.6, 4200), (1, 2900)], 0.075, 0.9, 0.05); sick = chirp([(0, 3000), (0.35, 5400), (1, 3600)], 0.105, 1.0, 0.03)
    trill = mix(0.42, *[(k * 0.052, chirp([(0, 3400 + 110 * k), (0.5, 4500 + 110 * k), (1, 3300 + 110 * k)], 0.045, 0.55 + 0.05 * k)) for k in range(8)])
    tick = struck("C6", 0.12, WOOD, 0.32); tock = struck("G5", 0.14, WOOD, 0.36)
    m = mix(0.34, (0, chis), (0.115, sick))
    b = 0.19; steps = [(k * b, tick if k % 2 else tock) for k in range(24)]
    r = mix(24 * b, *steps, *[(at * b + d, x) for at in (0, 2.5, 8, 10.5, 16) for d, x in ((0, chis), (0.115, sick))], (5 * b, trill), (13 * b, trill), (18.5 * b, trill), (21 * b, chis), (21 * b + 0.115, sick))
    return room(m, 0.45, 0.2, tone_hz=9000), room(r, 0.8, 0.2, True, 9000)


def bamboo():
    m = mix(0.75, (0, reed("D5", 0.2, 0.8, "C5")), (0.17, reed("A5", 0.5, 0.9, "G5")))
    a = [("D5", 0, 1.6, "C5"), ("F5", 1.5, 0.6, "E5"), ("G5", 2, 1.1, None), ("A5", 3, 2.0, "G5"), ("C6", 5, 0.6, "A5"), ("A5", 5.5, 0.6, None), ("G5", 6, 1.7, "A5"),
         ("F5", 8, 1.1, "G5"), ("G5", 9, 0.6, None), ("F5", 9.5, 0.6, None), ("D5", 10, 1.1, "F5"), ("C5", 11, 0.7, None), ("D5", 11.6, 2.6, "C5")]
    b = 0.36; r = mix(15 * b, *[(at * b, reed(n, d * b + 0.06, 0.8, s)) for n, at, d, s in a], *[(k * 3 * b, soft(n, 3.4 * b, 0.42)) for k, n in enumerate(("D3", "D3", "A2", "D3"))])
    return room(m, 0.8, 0.24), room(r, 1.2, 0.28, True)


def rain():
    m = mix(0.42, (0, drop(900, 0.9)), (0.09, drop(1350, 0.75)), (0.2, drop(1130, 0.45)))
    b = 0.125; f = {k: hz(k) * 1.0 for k in "A4 C5 D5 E5 G5 A5 C6 D6 E6".split()}
    r = mix(40 * b, *[(k * b, drop(f[n.lstrip("*")] * 1.0, 0.95 if n[0] == "*" else 0.6, 0.26)) for k, n in enumerate(
        "*A5 . E5 . *G5 . . D5 | *E5 . A4 . C5 . D5 . | *A5 . E5 C6 . G5 . . | *D6 . A5 . E5 . G5 A5 | *C6 . . G5 . E5 . .".replace("| ", "").split()) if n != "."],
        *[(k * 5 * b, struck(n, 1.6, GLASS, 0.22)) for k, n in enumerate("A3 E4 C4 G4 D4 A3 E4 G4".split())])
    return room(m, 0.9, 0.3, tone_hz=7000), room(r, 1.3, 0.32, True, 7000)


def pot():
    m = mix(0.62, (0, clay("b", 0.95)), (0.13, clay("r", 0.55)), (0.215, clay("r", 0.8)))
    b = 0.118; pat = "b.rrs.r b.rs.rr b.b.s.r rrb.s.s".replace(" ", "")  # seven beats, four times
    r = mix(28 * b, *[(k * b, clay(c, 0.95 if k % 7 == 0 else 0.62)) for k, c in enumerate(pat) if c != "."], *[(at * b, struck(n, 0.5, WOOD, 0.5, 0.05)) for at, n in ((0, "D5"), (4, "A5"), (7, "F5"), (11, "C6"), (14, "D5"), (18, "G5"), (21, "A5"), (23, "C6"), (25, "D6"))])
    return room(m, 0.35, 0.16), room(r, 0.5, 0.16, True)


def tines():
    p = lambda n: struck(n, 1.5, TINE, 1.0, 0.04)
    m = mix(1.3, *[(k * 0.085, p(n) * v) for k, (n, v) in enumerate((("G5", 0.8), ("B5", 0.7), ("D6", 0.8), ("G6", 0.6)))])
    b = 0.17; r = mix(36 * b, *line(p, b, "*D6 . B5 *G5 . B5 *D6 . . *E6 . C6 | *A5 . C6 *E6 . . *D6 . A5 *F#5 . A5 | *D6 . C6 *B5 . G5 *A5 . . *G5 . ."),
                          *line(lambda n: struck(n, 1.8, TINE, 0.62), b * 3, "G4 D5 C5 E4 A4 E5 D4 A4 F#4 G4 D4 G4"))
    return room(m, 0.7, 0.2, tone_hz=8000), room(r, 1.0, 0.22, True, 8000)


def glass():
    p = lambda n: struck(n, 2.0, GLASS, 1.0)
    m = mix(1.6, (0, p("E5") * 0.8), (0.14, p("C#6") * 0.75))
    b = 0.46; r = mix(12 * b, *[(k * b + j * 0.055, p(n) * 0.62) for k, c in ((0, "A4 E5 C#6"), (1.5, "B5"), (2, "E6"), (3, "F#4 D5 A5"), (4.5, "C#6"), (5, "D6"), (6, "D4 A4 F#5"), (7.5, "A5"), (8, "B5"), (9, "E4 B4 G#5"), (10.5, "B5"), (11, "E6")) for j, n in enumerate(c.split())])
    return room(m, 1.1, 0.25, tone_hz=9000), room(r, 1.6, 0.3, True, 9000)


def hush():
    m = mix(0.95, (0, soft("D4", 0.5, 0.9)), (0.24, soft("A4", 0.7, 0.9)))
    r = mix(6.0, *[(at, soft(n, 1.3, 0.8)) for at, c in ((0, "D4 F#4"), (0.75, "A4"), (1.5, "D5"), (3.0, "B3 D4"), (3.75, "F#4"), (4.5, "A4")) for n in c.split()])
    return room(m, 0.9, 0.2, tone_hz=2500), room(r, 1.4, 0.25, True, 2500)


VOICES = {"loom": loom, "wagtail": wagtail, "bamboo": bamboo, "rain": rain, "pot": pot, "tines": tines, "glass": glass, "hush": hush}


def write(name, x, loud):
    """Same loudness for all (EBU R128 is made for longer sounds, so: the loudest 0.4 seconds as the ear weighs them)."""
    w = band(x, 400, 9000); n = min(len(w), int(0.4 * RATE)); s = np.concatenate([[0], np.cumsum(w ** 2)]); e = (s[n:] - s[:-n]) / n
    x = x * 10 ** (loud / 20) / np.sqrt(e.max()); top = np.abs(x).max()
    if top > 0.89: x = np.tanh(x / 0.89 * 1.0) * 0.89 / np.tanh(max(1.0, top / 0.89)) if top < 1.6 else x * 0.89 / top
    raw = (np.clip(x, -1, 1) * 32000).astype("<i2").tobytes(); path = os.path.join(OUT, name + ".ogg")
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", "-", "-map_metadata", "-1", "-fflags", "+bitexact", "-flags:a", "+bitexact",
                    "-c:a", "libopus", "-b:a", "40k", "-application", "audio", path], input=raw, check=True)
    print(f"{name:10} {len(x) / RATE:5.2f} s  peak {np.abs(x).max():.2f}  {os.path.getsize(path) / 1024:5.1f} KB")


def beats(path):
    """How strong the sound is, 25 times a second, as one hexadecimal digit each: the pictures in the app move with it."""
    raw = subprocess.run(["ffmpeg", "-v", "error", "-i", path, "-f", "s16le", "-ac", "1", "-ar", str(RATE), "-"], capture_output=True, check=True).stdout
    x = np.frombuffer(raw, "<i2") / 32768; n = RATE // 25; e = np.array([np.sqrt((x[i:i + n] ** 2).mean()) for i in range(0, len(x) - n // 2, n)])
    return "".join("0123456789abcdef"[int(round(15 * min(1, v / e.max()) ** 0.7))] for v in e)


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    for name in sys.argv[1:] or VOICES:
        message, ring = VOICES[name]()
        quiet = 6 if name == "hush" else 0  # this one is for places where nobody shall turn round
        write("v_" + name, message, -15 - quiet); write("r_" + name, ring, -14 - quiet)
    with open(os.path.join(OUT, "..", "..", "java", "app", "relay", "work", "Beats.kt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("package app.relay.work\n\n/** Made by scripts/voices.py: how strong each sound is, 25 times a second. */\ninternal val BEATS = mapOf(\n")
        for name in VOICES:
            for k in "vr": f.write(f'    "{k}_{name}" to "{beats(os.path.join(OUT, f"{k}_{name}.ogg"))}",\n')
        f.write(")\n")
