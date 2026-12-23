"""Makes the app's sounds from sine waves (own work, CC0). Run: python scripts/sounds.py"""
import math, os, struct, wave

RATE = 24000
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "android", "app", "src", "main", "res", "raw")


def drop(freq, seconds, level=0.5, decay=0.14, attack=0.004):
    """One drop on still water: a tone, a quieter fifth above it, and a quick fade."""
    n = int(seconds * RATE)
    return [level * min(1, i / (attack * RATE)) * math.exp(-i / (decay * RATE)) * (math.sin(2 * math.pi * freq * i / RATE) + 0.35 * math.sin(2 * math.pi * freq * 1.5 * i / RATE)) / 1.35 for i in range(n)]


def note(freq, seconds, level=0.45, soft=0.02):
    n = int(seconds * RATE)
    return [level * min(1, i / (soft * RATE), (n - i) / (soft * RATE)) * (math.sin(2 * math.pi * freq * i / RATE) + 0.2 * math.sin(4 * math.pi * freq * i / RATE)) / 1.2 for i in range(n)]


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
    "arrival": mix((0, drop(880, 0.6)), (0.12, drop(1320, 0.6, 0.4))),
    "sent": drop(660, 0.12, 0.13, 0.04),
    "turn": mix((0, drop(523.25, 0.3, decay=0.05)), (0.09, drop(659.25, 0.3, decay=0.05)), (0.18, drop(783.99, 0.4, decay=0.08))),
    "ring": note(587.33, 0.18) + quiet(0.04) + note(783.99, 0.26) + quiet(0.3) + note(587.33, 0.18) + quiet(0.04) + note(783.99, 0.26) + quiet(1.14),
    "dialing": note(440, 0.9, 0.12, 0.05) + quiet(2.6),
    "ended": note(493.88, 0.12, 0.2) + quiet(0.05) + note(392, 0.18, 0.2),
}

os.makedirs(OUT, exist_ok=True)
for name, samples in SOUNDS.items():
    with wave.open(os.path.join(OUT, name + ".wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, x)) * 32000)) for x in samples))
    print(name, len(samples) / RATE, "s")
