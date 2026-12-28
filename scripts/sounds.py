"""Makes the app's sounds: plucked strings, computed (Karplus-Strong; own work, CC0). Run: python scripts/sounds.py [NAME...]"""
import math, os, random, struct, subprocess, sys

RATE = 24000
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "android", "app", "src", "main", "res", "raw")
C4, D4, E4, G4, A4, C5, D5, E5, G5 = 261.63, 293.66, 329.63, 392.0, 440.0, 523.25, 587.33, 659.25, 783.99


def pluck(freq, seconds, level=0.5, decay=0.996, soft=2):
    """A burst of noise runs around a loop as long as one swing of the string and is smoothed a little each time."""
    rnd = random.Random(int(freq))
    n = RATE / freq - 0.5
    size = int(n)
    share = (1 - (n - size)) / (1 + (n - size))  # an all-pass filter gives the rest of the pitch
    loop = [rnd.uniform(-1, 1) for _ in range(size)]
    for _ in range(soft):  # a finger, not a plectrum
        loop = [(loop[i - 1] + loop[i]) / 2 for i in range(size)]
    top = max(map(abs, loop))
    loop = [x / top for x in loop]
    out, last, low_in, low_out = [], 0.0, 0.0, 0.0
    total = int(seconds * RATE)
    for i in range(total):
        x = loop[i % size]
        y = decay * (x + last) / 2
        last = x
        z = share * y + low_in - share * low_out
        low_in, low_out = y, z
        loop[i % size] = z
        out.append(level * x * min(1, i / 48) * min(1, (total - i) / (0.06 * RATE)))
    return out


def swish(seconds, level):
    """Thread through cloth: soft noise that rises and falls."""
    rnd = random.Random(7)
    n, a, b, out = int(seconds * RATE), 0.0, 0.0, []
    for i in range(n):
        x = rnd.uniform(-1, 1)
        k = 0.10 + 0.25 * i / n
        a += k * (x - a)
        b += 0.05 * (a - b)
        out.append(level * 3 * (a - b) * math.sin(math.pi * i / n) ** 2)
    return out


def knock(freq, seconds=0.16, level=0.5):
    """Wood on wood: three overtones of a small bar that die away at once, and the touch itself."""
    rnd = random.Random(int(freq))
    out = []
    for i in range(int(seconds * RATE)):
        t = i / RATE
        x = sum(a * math.sin(2 * math.pi * freq * k * t) * math.exp(-t * d) for k, a, d in ((1, 1, 38), (2.76, 0.5, 70), (5.4, 0.22, 130)))
        out.append(level * 0.6 * (x + rnd.uniform(-1, 1) * 0.5 * math.exp(-t * 700)) * min(1, i / 12))
    return out


def flap(seconds, level, low, beats):
    """Cloth in the air: noise through a filter that closes, in a few soft beats, each weaker than the one before."""
    rnd = random.Random(11)
    n, a, b, d, out = int(seconds * RATE), 0.0, 0.0, 0.0, []
    for i in range(n):
        t = i / RATE
        x = rnd.uniform(-1, 1)
        k = low + (0.34 - low) * math.exp(-t * 14)
        a += k * (x - a)
        b += k * (a - b)
        d += 0.02 * (b - d)
        env = sum(g * math.exp(-((t - at) / w) ** 2) for at, w, g in beats)
        out.append(level * 5 * (b - d) * env * min(1, i / 60) * min(1, (n - i) / (0.04 * RATE)))
    return out


def drum(freq, seconds, level, tick=0.25):
    """Cloth stretched in a hoop, touched once: a soft low tone that sinks a little, and the touch itself."""
    rnd = random.Random(int(freq))
    out, turn, a = [], 0.0, 0.0
    for i in range(int(seconds * RATE)):
        t = i / RATE
        turn += 2 * math.pi * freq * (1 + 0.35 * math.exp(-t * 45)) / RATE
        a += 0.35 * (rnd.uniform(-1, 1) - a)
        x = math.sin(turn) * math.exp(-t * 26) + 0.4 * math.sin(1.59 * turn) * math.exp(-t * 44)
        out.append(level * (x + tick * 4 * a * math.exp(-t * 260)) * min(1, i / 10))
    return out


def quiet(seconds):
    return [0.0] * int(seconds * RATE)


def mix(*parts):
    """parts: (start in seconds, samples)"""
    out = [0.0] * max(int(s * RATE) + len(p) for s, p in parts)
    for s, p in parts:
        for i, x in enumerate(p):
            out[int(s * RATE) + i] += x
    return out


SOUNDS = {
    "pluck": pluck(C5, 0.5, 0.3, 0.990),  # an open chat: played faster or slower for each colour
    "sent": swish(0.13, 0.35),
    "later": mix((0, pluck(G4, 0.6, 0.3)), (0.12, pluck(C5, 0.8, 0.3))),
    "turn": mix((0, pluck(C5, 0.6, 0.4)), (0.12, pluck(E5, 0.6, 0.4)), (0.24, pluck(G5, 0.9, 0.4))),
    "dialing": pluck(D4, 1.4, 0.22) + quiet(2.0),
    "bead": knock(620),  # played higher or lower for the place where the bead lands
    "dice": mix((0, knock(700, level=0.3)), (0.09, knock(880, level=0.38)), (0.17, knock(640, level=0.34)), (0.29, knock(800, level=0.42)), (0.43, knock(560, level=0.5))),
    # Rosewood: the thread lets go, button on button, button on the edge of the board, and the fall into the net
    "flick": mix((0, pluck(D5, 0.22, 0.34, 0.975)), (0.012, knock(330, 0.09, 0.5))),
    "click": knock(1750, 0.06, 0.62),
    "cushion": knock(235, 0.13, 0.6),
    "pocket": mix((0, knock(410, 0.12, 0.42)), (0.05, swish(0.26, 0.5)), (0.17, knock(300, 0.12, 0.2))),
    # Hemline: a pin into the cloth, a thread drawn through and pulled tight, a patch falling open, the cloth out of its hoop
    "pin": mix((0, drum(310, 0.12, 0.34, 0.5)), (0, knock(1900, 0.05, 0.16))),
    "stitch": mix((0, swish(0.12, 0.5)), (0.085, pluck(G4, 0.34, 0.34, 0.972)), (0.085, drum(196, 0.2, 0.3))),
    "patch": mix((0, swish(0.09, 0.42)), (0.07, swish(0.11, 0.5)), (0.13, drum(165, 0.24, 0.26)), (0.14, pluck(C5, 0.5, 0.24, 0.988)), (0.16, pluck(G5, 0.45, 0.16, 0.986))),
    "hoop": mix((0, knock(380, 0.2, 0.42)), (0.09, knock(300, 0.2, 0.3)), (0.16, swish(0.62, 0.55)), (0.62, drum(120, 0.3, 0.3))),
    # the last seconds: the room beats like a heart, a numeral of cloth strikes the board, the thread snaps and "Time!" is stamped
    "heart": mix((0, drum(112, 0.24, 0.6, 0.12)), (0, drum(224, 0.12, 0.16, 0.05)), (0.23, drum(98, 0.26, 0.4, 0.1))),
    "strike": [x * 0.72 for x in mix((0, drum(104, 0.5, 0.6, 0.5)), (0, knock(208, 0.22, 0.34)), (0.004, pluck(C4, 0.6, 0.24, 0.985)), (0.03, swish(0.2, 0.22)))],
    "snap": [x * 0.74 for x in mix((0, knock(2300, 0.05, 0.5)), (0, pluck(G5, 0.3, 0.42, 0.95)), (0.02, swish(0.2, 0.6)), (0.23, drum(86, 0.6, 0.62, 0.6)), (0.23, knock(160, 0.3, 0.34)))],
    # a game begins: threads are drawn in from both sides, faster and higher, and tied with a strike of the hoop; three rising notes of wood and string; the cloth opens on a full chord
    "gather": mix(*((0.9 * (1 - (1 - i / 9) ** 1.6), pluck(f, 0.4, 0.10 + 0.02 * i, 0.985, 4)) for i, f in enumerate((C4, D4, E4, G4, A4, C5, D5, E5, G5))), (0, [x * i / (0.9 * RATE) for i, x in enumerate(swish(0.9, 0.45))])),
    "meet": [x * 0.8 for x in mix((0, drum(131, 0.4, 0.5, 0.3)), (0, pluck(C4, 1.0, 0.3)), (0.006, pluck(G4, 1.0, 0.26)), (0.012, pluck(C5, 1.1, 0.26)), (0.03, swish(0.35, 0.4)))],
    "count": mix((0, knock(1047, 0.1, 0.3)), (0, pluck(C5, 0.55, 0.42, 0.99))),
    "begin": [x * 0.72 for x in mix((0, flap(0.42, 0.2, 0.16, ((0.05, 0.035, 0.8), (0.16, 0.05, 1.0)))), *((0.035 * i, pluck(f, 1.5, 0.28)) for i, f in enumerate((C4, G4, C5, E5, G5, C5 * 2))))],
    "won": mix((0, pluck(C5, 1.3, 0.34)), (0.1, pluck(E5, 1.3, 0.34)), (0.2, pluck(G5, 1.3, 0.34)), (0.32, pluck(C5 * 2, 1.6, 0.36))),
    "ended": mix((0, pluck(E4, 0.5, 0.3)), (0.15, pluck(C4, 0.7, 0.3))),
    # what a letter of Hushword is: tied in its place (thread pulled tight, wood, a clear string), laid in a loop (two soft strings, the second open), or its thread runs out
    "tie": mix((0, swish(0.09, 0.5)), (0.06, knock(980, 0.1, 0.22)), (0.07, pluck(G5, 0.7, 0.4))),
    "loop": mix((0, pluck(D5, 0.45, 0.24, 0.992, 4)), (0.07, pluck(A4, 0.55, 0.26, 0.992, 4))),
    "slack": mix((0, pluck(C4 / 2, 0.22, 0.42, 0.93, 6)), (0.01, swish(0.12, 0.22))),
    # the whole word: the cord runs through five letters and is tied off
    "woven": mix((0, swish(0.42, 0.4)), *((0.08 * i, pluck(f, 1.1, 0.26)) for i, f in enumerate((C5, D5, E5, G5, A4 * 2))), (0.46, knock(740, 0.12, 0.25)), (0.48, pluck(C5 * 2, 1.7, 0.38)), (0.48, pluck(E5, 1.7, 0.24))),
    # Twofold: a cloth is unfolded (two flaps, one a little after the other), and folds back with a sigh.
    "fold": flap(0.42, 0.2, 0.16, ((0.05, 0.035, 0.7), (0.15, 0.05, 1.0), (0.27, 0.06, 0.45))),
    "sigh": flap(0.75, 0.16, 0.07, ((0.12, 0.07, 0.8), (0.30, 0.16, 1.0))),
}

if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    for name in sys.argv[1:] or SOUNDS:  # names on the command line: only these
        samples = SOUNDS[name]
        raw = b"".join(struct.pack("<h", int(max(-1, min(1, x)) * 32000)) for x in samples)
        path = os.path.join(OUT, name + ".ogg")
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", "-", "-map_metadata", "-1", "-fflags", "+bitexact", "-flags:a", "+bitexact",
                        "-c:a", "libvorbis", "-q:a", "5", path], input=raw, check=True)
        print(name, round(len(samples) / RATE, 2), "s, peak", round(max(map(abs, samples)), 2), os.path.getsize(path) // 1024, "KB")
