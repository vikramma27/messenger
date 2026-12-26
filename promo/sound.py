"""The sound of a film, computed: python sound.py CUES.json VOICES_FOLDER OUT.wav. No recording and no library of sounds is in it: every effect
is a few lines of sums below. CUES.json (from record.mjs --cues) says when which effect or line of speech begins; gain, pan (-1 to 1), pitch
and long (seconds) are up to the film. There is no music in any film."""
import json, os, sys
import numpy as np
R = 48000; rng = np.random.default_rng(5); TAU = 2 * np.pi

def T(s): return np.arange(int(s * R)) / R
def sweep(f): return np.sin(TAU * np.cumsum(f) / R)                      # a tone whose height changes
def noise(n): return rng.standard_normal(n)
def fade(a, i=.004, o=.02):
    a = a.copy(); i, o = max(1, int(i * R)), max(1, int(o * R)); i, o = min(i, len(a)), min(o, len(a)); a[:i] *= np.linspace(0, 1, i); a[-o:] *= np.linspace(1, 0, o); return a
def band(a, lo, hi):                                                      # only what lies between two heights
    F = np.fft.rfft(a); f = np.fft.rfftfreq(len(a), 1 / R); F *= 1 / (1 + (lo / np.maximum(f, 1)) ** 6) * 1 / (1 + (f / hi) ** 6); return np.fft.irfft(F, len(a))
def swept(a, centre, q=.5):                                               # noise through a filter that wanders: blocks with an overlap
    n = 2048; w = np.hanning(n); o = np.zeros(len(a) + n)
    for i in range(0, len(a), n // 2): b = np.pad(a[i:i + n], (0, max(0, n - len(a[i:i + n])))); c = centre(min(1, i / len(a))); o[i:i + n] += band(b * w, c * (1 - q), c * (1 + q))
    return o[:len(a)]
def room(a, s=.9, wet=.25):                                               # the walls answer
    n = int(s * R); h = noise(n) * np.exp(-5 * np.arange(n) / n); h = band(h, 150, 5200); m = len(a) + n; k = 1 << (m - 1).bit_length(); r = np.fft.irfft(np.fft.rfft(a, k) * np.fft.rfft(h, k), k)[:m]; r *= wet * np.abs(a).max() / (np.abs(r).max() + 1e-9); r[:len(a)] += a; return r
def string(f, s=1.6, soft=.5):                                            # a plucked string (Karplus and Strong)
    n = int(R / f); b = noise(n) * .5; o = np.empty(int(s * R)); p = 0.0
    for i in range(0, len(o), n):
        o[i:i + n] = b[:len(o) - i]; b = (1 - soft) * b + soft * np.concatenate(([p], b[:-1])); p = b[-1]; b *= .996
    return fade(o, .001, .1)
def bell(f, s=1.4, parts=((1, 1), (2.76, .5), (5.4, .25), (8.9, .12))): t = T(s); return sum(g * np.sin(TAU * f * k * t) * np.exp(-t * (3 + k * 1.3)) for k, g in parts)
def square(f, s, duty=.5): t = np.cumsum(np.broadcast_to(f, int(s * R))) / R; return np.where(t % 1 < duty, 1., -1.) * .5

FX = {}
def fx(f): FX[f.__name__] = f; return f
@fx
def drone(p, l): t = T(l or 6); a = sum(np.sin(TAU * f * p * t + 2 * np.sin(TAU * v * t)) / k for f, v, k in ((41, .11, 1), (61.7, .07, 1.6), (82.3, .13, 2.2), (123, .09, 4))); return fade(a * (.75 + .25 * np.sin(TAU * .17 * t)) * .42, 1.2, 1.0)
@fx
def braam(p, l):
    t = T(l or 3.2); f = 55 * p * (1 - .03 * np.exp(-6 * t)); a = sum(np.sign(np.sin(TAU * np.cumsum(f * d) / R)) * .22 for d in (.5, .996, 1, 1.004, 1.5, 2.003)); return room(fade(band(a, 40, 900) * np.minimum(1, t * 14) * np.exp(-t * .95), .01, .5), 1.8, .5)
@fx
def slam(p, l): t = T(1.3); a = sweep(38 * p + 95 * p * np.exp(-t * 26)) * np.exp(-t * 5.2) + band(noise(len(t)), 60, 1500) * np.exp(-t * 34) * .8 + sum(np.sin(TAU * f * p * t) * np.exp(-t * 15) * .13 for f in (317, 521, 878)); return room(np.tanh(a * 1.5), 1.6, .35)
@fx
def boom(p, l): t = T(1.6); return room(np.tanh(1.6 * sweep(30 * p + 80 * p * np.exp(-t * 14)) * np.exp(-t * 3.4)), 1.5, .3)
@fx
def thud(p, l): t = T(.35); return sweep(58 * p + 70 * p * np.exp(-t * 40)) * np.exp(-t * 17) + band(noise(len(t)), 80, 900) * np.exp(-t * 70) * .35
@fx
def whoosh(p, l): n = int((l or .7) * R); u = np.arange(n) / n; return swept(noise(n), lambda v: p * (300 + 2600 * np.sin(np.pi * v) ** 2), .55) * np.sin(np.pi * u) ** 2 * .55
@fx
def crash(p, l):
    o = np.zeros(int(2.2 * R))
    for _ in range(46): i = int(abs(rng.normal(0, .34)) * R); f = rng.uniform(140, 900) * p; t = T(rng.uniform(.05, .3)); b = (np.sin(TAU * f * t) + .7 * band(noise(len(t)), 100, 3500)) * np.exp(-t * 30) * rng.uniform(.15, .6); o[i:i + len(b)] += b[:len(o) - i]
    return room(np.tanh(o), 1.2, .3)
@fx
def shimmer(p, l):
    o = np.zeros(int(2.4 * R))
    for k in range(16): b = bell(p * 880 * 2 ** (rng.choice([0, 2, 4, 7, 9, 12, 14, 16]) / 12), .9) * .12; i = int(k * .09 * R); o[i:i + len(b)] += b[:len(o) - i]
    return o
@fx
def key(p, l): t = T(.07); v = rng.uniform(.85, 1.15); return band(noise(len(t)), 900 * v * p, 6500) * np.exp(-t * 130) * .6 + np.sin(TAU * 190 * v * p * t) * np.exp(-t * 80) * .4
@fx
def tick(p, l): t = T(.05); return np.sin(TAU * 2100 * p * t) * np.exp(-t * 170) * .5 + band(noise(len(t)), 2000, 9000) * np.exp(-t * 400) * .3
@fx
def pluck(p, l): return string(196 * p, 1.8) * 1.1
@fx
def pop(p, l): t = T(.12); return sweep(p * (320 + 900 * np.minimum(1, t * 16))) * np.exp(-t * 34) * .7
@fx
def bubble(p, l): t = T(.16); return sweep(p * (260 + 1500 * t * 5)) * np.sin(np.pi * np.minimum(1, t / .16)) * .5
@fx
def ding(p, l): return bell(1046 * p) * .4
@fx
def gong(p, l): return room(bell(98 * p, 4, ((1, 1), (1.48, .7), (2.1, .6), (2.9, .4), (4.2, .2))) * .5, 1.8, .3)
@fx
def boing(p, l): t = T(.75); return sweep(p * (150 + 120 * np.exp(-t * 3) * np.sin(TAU * (15 - 8 * t) * t) + 90 * t)) * np.exp(-t * 4.2) * .6
@fx
def wood(p, l): t = T(.16); return (np.sin(TAU * 1180 * p * t) * np.exp(-t * 60) + .5 * np.sin(TAU * 2710 * p * t) * np.exp(-t * 95) + band(noise(len(t)), 800, 6000) * np.exp(-t * 230) * .5) * .7
@fx
def slide(p, l): n = int((l or .5) * R); u = np.arange(n) / n; return band(noise(n), 500 * p, 2600 * p) * (1 - u) ** 1.6 * np.minimum(1, u * 30) * .22
@fx
def pocket(p, l): a = np.concatenate([wood(p * .55, 0) * .8, np.zeros(int(.05 * R)), wood(p * .42, 0) * .5, np.zeros(int(.04 * R)), wood(p * .36, 0) * .3]); return room(a, .4, .3)
@fx
def pen(p, l): n = int((l or .5) * R); t = np.arange(n) / R; return fade(band(noise(n), 1800 * p, 7500) * (.45 + .55 * np.abs(np.sin(TAU * 4.3 * t + np.sin(3 * t)))) * .17, .02, .05)
@fx
def paper(p, l): n = int((l or .35) * R); u = np.arange(n) / n; g = np.repeat(rng.uniform(.2, 1, n // 600 + 1), 600)[:n]; return fade(band(noise(n), 1500 * p, 9000) * g * np.sin(np.pi * u) * .35)
@fx
def tear(p, l): n = int((l or .45) * R); u = np.arange(n) / n; g = np.repeat(rng.uniform(.1, 1, n // 260 + 1), 260)[:n]; return fade(band(noise(n), 900 * p, 8000) * g * (.4 + .6 * u) * .5, .003, .03)
@fx
def printer(p, l): n = int((l or .3) * R); t = np.arange(n) / R; return fade((np.sign(np.sin(TAU * 118 * p * t)) * .14 + band(noise(n), 1200, 5200) * .24) * (np.sin(TAU * 23 * t) > -.2), .003, .01)
@fx
def zip(p, l): n = int((l or .4) * R); u = np.arange(n) / n; f = p * (45 + 130 * u); g = (np.cumsum(f) / R % 1) < .3; return fade(band(noise(n), 1600, 8000) * g * .5)
@fx
def stitch(p, l): t = T(.13); return band(noise(len(t)), 2200 * p, 9000) * np.exp(-((t - .03) * 60) ** 2) * .32 + np.sin(TAU * 300 * p * t) * np.exp(-t * 60) * .25
@fx
def needles(p, l): a = np.zeros(int(.22 * R)); [a.__setitem__(slice(i, i + len(b)), a[i:i + len(b)] + b) for i, b in ((0, bell(2300 * p, .09) * .25), (int(.085 * R), bell(2750 * p, .09) * .2))]; return a
@fx
def scissors(p, l): t = T(.2); return swept(noise(len(t)), lambda v: p * (2500 + 4500 * v), .4) * np.sin(np.pi * t / .2) * .5 + np.pad(bell(3900 * p, .1) * .12, (len(t) - int(.1 * R), 0))
@fx
def blip(p, l): return fade(square(660 * p, l or .06), .001, .01) * .4
@fx
def jump(p, l): t = T(.18); return fade(square(p * (240 + 2600 * t), .18), .001, .02) * .4
@fx
def coin(p, l): return fade(np.concatenate([square(988 * p, .07), square(1319 * p, .3) * np.exp(-T(.3) * 9)]), .001, .02) * .38
@fx
def hurt(p, l): t = T(.3); return fade((square(p * (300 - 700 * t), .3) * .5 + noise(len(t)) * .2) * np.exp(-t * 7), .001, .03) * .55
@fx
def power(p, l): return np.concatenate([fade(square(f * p, .07), .001, .005) for f in (392, 494, 587, 784, 988, 1175)]) * .36
@fx
def lose(p, l): return np.concatenate([fade(square(f * p, .16), .001, .02) for f in (392, 370, 349, 330)]) * .36
@fx
def buzz(p, l): n = int((l or .5) * R); t = np.arange(n) / R; return fade(band(np.sign(np.sin(TAU * 152 * p * t)), 90, 1100) * .3, .01, .03)
@fx
def wrong(p, l): a = fade(band(np.sign(np.sin(TAU * 110 * p * T(.18))), 80, 1500) * .35, .004, .02); return np.concatenate([a, np.zeros(int(.05 * R)), a])
@fx
def crowd(p, l): n = int((l or 4) * R); g = np.interp(np.arange(n), np.linspace(0, n, 40), rng.uniform(.5, 1, 40)); return fade(sum(band(noise(n), c * .8 * p, c * 1.25 * p) for c in (260, 520, 1100, 1900)) * g * .3, .5, .7)
@fx
def cheer(p, l): n = int((l or 2.4) * R); u = np.arange(n) / n; return fade(sum(band(noise(n), c * .8 * p, c * 1.3 * p) for c in (600, 1100, 1900, 3000)) * np.minimum(1, u * 9) * (1 - u) ** .8 * .42, .02, .4)
@fx
def clap(p, l):
    o = np.zeros(int((l or 1.6) * R))
    for _ in range(int(70 * (l or 1.6))): i = int(rng.beta(1.2, 2) * (len(o) - 2500)); t = T(.03); o[i:i + len(t)] += band(noise(len(t)), 700 * p, 4000) * np.exp(-t * 160) * rng.uniform(.1, .5)
    return room(o, .5, .3)
@fx
def birds(p, l):
    o = np.zeros(int((l or 5) * R))
    for _ in range(int(2.2 * (l or 5))):
        i = int(rng.uniform(0, max(1, len(o) - .5 * R))); f = rng.uniform(2600, 4600) * p
        for k in range(rng.integers(2, 5)): t = T(.07); j = i + int(k * .1 * R); b = sweep(f * (1 + .16 * np.sin(np.pi * t / .07))) * np.sin(np.pi * t / .07) * .13; e = o[j:j + len(b)]; e += b[:len(e)]
    return room(o, 1, .4)
@fx
def wind(p, l): n = int((l or 5) * R); g = np.interp(np.arange(n), np.linspace(0, n, 14), rng.uniform(.3, 1, 14)); return fade(band(noise(n), 160 * p, 700 * p) * g * .3, .6, .8)
@fx
def crickets(p, l): n = int((l or 5) * R); t = np.arange(n) / R; return fade(np.sin(TAU * 4300 * p * t) * (np.sin(TAU * 31 * t) > .2) * (np.sin(TAU * 1.15 * t) > .35) * .06, .3, .4)
@fx
def clock(p, l): n = int((l or 4) * R); o = np.zeros(n); [o.__setitem__(slice(i, i + 1600), o[i:i + 1600] + wood(p * (1.5 if k % 2 else 1.3), 0)[:1600][:n - i] * .3) for k, i in enumerate(range(0, n - 1600, R // 2))]; return o
@fx
def heart(p, l): return np.concatenate([thud(.8 * p, 0) * .9, thud(.7 * p, 0) * .7])
@fx
def projector(p, l): n = int((l or 4) * R); t = np.arange(n) / R; return fade(band(noise(n), 700 * p, 5200) * (.25 + .75 * np.exp(-((t * 16 * p) % 1) * 7)) * .15, .1, .2)
@fx
def spring(p, l): t = T(.5); return sweep(p * 420 * (1 + .5 * np.sin(TAU * 22 * t) * np.exp(-t * 5))) * np.exp(-t * 7) * .5
@fx
def roll(p, l): n = int((l or 1) * R); t = np.arange(n) / R; return fade(band(noise(n), 120 * p, 900 * p) * (.6 + .4 * np.sin(TAU * 11 * t)) * .32, .05, .12)
@fx
def drop(p, l): t = T(.3); return sweep(p * (1500 - 1000 * np.minimum(1, t * 8) + 1800 * np.maximum(0, t - .06))) * np.exp(-t * 16) * .5
@fx
def creak(p, l): n = int((l or .6) * R); t = np.arange(n) / R; f = p * (90 + 50 * np.sin(TAU * 1.3 * t)); return fade(band(((np.cumsum(f) / R) % 1 < .12) * 1. - .12, 300, 2600) * .7, .03, .08)
@fx
def shutter(p, l): return np.concatenate([tick(p * .6, 0), np.zeros(int(.05 * R)), tick(p * .45, 0)])
@fx
def riser(p, l): n = int((l or 1.5) * R); u = np.arange(n) / n; return fade((swept(noise(n), lambda v: p * (300 + 5000 * v * v), .4) * .5 + sweep(p * (110 + 500 * u ** 2)) * .16) * u ** 1.8, .01, .02)

def main(cues, voices, target):
    c = json.load(open(cues, encoding='utf-8')); n = int((c['seconds']) * R); mix, talk = np.zeros((n + 6 * R, 2)), np.zeros(n + 6 * R)
    for q in c['cues']:
        i = max(0, int(q['at'] * R)); g = q.get('gain', 1)
        if 'voice' in q:
            import soundfile as sf
            a, r = sf.read(os.path.join(voices, q['voice'] + '.wav')); a = np.interp(np.arange(int(len(a) * R / r)) * r / R, np.arange(len(a)), a)
            a = band(a, 75, 13000); a *= .19 / (np.sqrt(np.mean(a[np.abs(a) > .02] ** 2)) + 1e-9) * g; a = np.tanh(a * 1.2) / 1.2; e = talk[i:i + len(a)]; e += a[:len(e)]; continue
        a = FX[q['fx']](q.get('pitch', 1), q.get('long')) * g * .5; p = (q.get('pan', 0) + 1) * np.pi / 4; e = mix[i:i + len(a)]; e += np.outer(a[:len(e)], (np.cos(p), np.sin(p))) * 1.2
    # While somebody speaks, everything else steps back.
    env = np.abs(talk); k = int(.12 * R); env = np.convolve(env, np.ones(k) / k, 'same') if env.any() else env; mix *= (1 - .55 * np.minimum(1, env / .06))[:, None]
    a = (mix + talk[:, None])[:n]; a[-int(.4 * R):] *= np.linspace(1, 0, int(.4 * R))[:, None]
    loud = np.sqrt(np.mean(a[np.abs(a).max(1) > .01] ** 2)) if (np.abs(a) > .01).any() else 1; a *= min(6, .16 / (loud + 1e-9)); a = np.tanh(a * 1.05) * .82 # the AAC coder adds a little on top
    import wave
    with wave.open(target, 'wb') as w: w.setnchannels(2); w.setsampwidth(2); w.setframerate(R); w.writeframes((np.clip(a, -1, 1) * 32767).astype('<i2').tobytes())
    print(f"{target}: {n / R:.1f} s, {len(c['cues'])} cues, loudest {np.abs(a).max():.2f}")
if __name__ == '__main__': main(*sys.argv[1:4])
