"""How well, how fast and with how much memory the app's small recogniser hears, with free recordings of people reading aloud.

  prepare OUT            fetches the recordings (FLEURS, CC BY 4.0) and makes the harder ones: noise, small voice messages, both languages in one
  small LIB MODELS IN    the small recogniser, live as in a call and as a whole recording; writes small-*.json and prints a table
  large IN HEARD.json    the same marks for what the large model wrote down (the task :minds:run -Pmodel=hear)

The ways of the app are done again here step for step: `follow` (ai/Follow.kt), `Hearsay` (ai/TinyEars.kt) and `Pieces` (ai/Written.kt).
"""
import csv, ctypes, io, json, os, re, resource, subprocess, sys, tarfile, time, unicodedata, urllib.request, wave
from pathlib import Path
import numpy as np

RATE = 16000
PLACE = "https://huggingface.co/datasets/google/fleurs/resolve/70bb2e84b976b7e960aa89f1c648e09c59f894dd/data/"
LANGS = {"en": "en_us", "ta": "ta_in"}


def read(p):
    with wave.open(str(p)) as w:
        assert w.getframerate() == RATE and w.getnchannels() == 1 and w.getsampwidth() == 2, p
        return np.frombuffer(w.readframes(w.getnframes()), "<i2").astype(np.float32) / 32768


def write(p, x):
    with wave.open(str(p), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes((np.clip(x, -1, 1) * 32767).astype("<i2").tobytes())


def rushes(n, seed):
    """Noise as of a street: deep tones louder than high ones."""
    r = np.random.default_rng(seed); s = np.fft.rfft(r.standard_normal(n)); f = np.fft.rfftfreq(n, 1 / RATE)
    x = np.fft.irfft(s / np.sqrt(np.maximum(f, 40)), n); return (x / np.sqrt(np.mean(x ** 2))).astype(np.float32)


def prepare(out):
    out.mkdir(parents=True, exist_ok=True); raw = out / "raw"; raw.mkdir(exist_ok=True)
    said = {}
    for code, name in LANGS.items():
        with urllib.request.urlopen(PLACE + name + "/test.tsv") as r: rows = list(csv.reader(io.TextIOWrapper(r, "utf-8"), delimiter="\t", quoting=csv.QUOTE_NONE))
        words = {r[1]: r[3] for r in rows}
        with urllib.request.urlopen(PLACE + name + "/audio/test.tar.gz") as r, tarfile.open(fileobj=r, mode="r|gz") as t:
            for m in t:
                base = os.path.basename(m.name)
                if m.isfile() and base in words: (raw / "x.wav").write_bytes(t.extractfile(m).read()); subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", raw / "x.wav", "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", out / f"{code}-clean-{base}"], check=True); said[f"{code}-clean-{base}"] = words[base]
        mine = sorted(k for k in said if k.startswith(code + "-clean-"))[::4]
        for i, k in enumerate(mine):
            x = read(out / k); loud = np.sqrt(np.mean(x ** 2))
            n = k.replace("clean", "noise"); write(out / n, x + rushes(len(x), i) * loud * 10 ** (-10 / 20)); said[n] = said[k]
            n = k.replace("clean", "voice"); o = raw / "x.ogg" # as small as a voice message goes
            subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", out / k, "-c:a", "libopus", "-b:a", "24k", o], check=True)
            subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", o, "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", out / n], check=True); said[n] = said[k]
    en = sorted(k for k in said if k.startswith("en-clean-")); ta = sorted(k for k in said if k.startswith("ta-clean-")); gap = np.zeros(RATE * 6 // 10, np.float32)
    for i in range(40):
        a, b, c = ta[i * 3], en[i * 3], ta[i * 3 + 1]
        n = f"mix-both-{i:03}.wav"; write(out / n, np.concatenate([read(out / a), gap, read(out / b), gap, read(out / c)])); said[n] = " ".join([said[a], said[b], said[c]])
    for code, all_ in (("en", en), ("ta", ta)):
        write(out / f"{code}-long-0.wav", np.concatenate([y for k in all_[:120] for y in (read(out / k), gap)])); said[f"{code}-long-0.wav"] = " ".join(said[k] for k in all_[:120])
    n = RATE * 30; t = np.arange(n) / RATE
    quiet = {"silence": np.zeros(n), "hiss-low": rushes(n, 7) * 0.003, "hiss-loud": rushes(n, 8) * 0.1, "hum": 0.05 * np.sin(2 * np.pi * 50 * t) + 0.02 * np.sin(2 * np.pi * 150 * t),
             "knocks": np.random.default_rng(3).standard_normal(n) * np.exp(-((t * 1.7) % 1) * 40) * 0.4}
    for f in sorted(Path("android/app/src/main/res/raw").glob("r_*.ogg")): # tunes and rain, from the app itself
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-stream_loop", "9", "-i", f, "-t", "30", "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", raw / "x.wav"], check=True); quiet["tune-" + f.stem[2:]] = read(raw / "x.wav")
    for k, x in quiet.items(): write(out / f"none-{k}.wav", x.astype(np.float32)); said[f"none-{k}.wav"] = ""
    for f in raw.iterdir(): f.unlink()
    raw.rmdir(); (out / "said.json").write_text(json.dumps(said, ensure_ascii=False, indent=0), "utf-8"); print(len(said), "recordings")


# ---- marks

def plain(s):
    s = unicodedata.normalize("NFC", s).lower().replace("\u200c", "").replace("\u200d", "").replace("’", "'")
    return " ".join("".join(c if c == "'" or unicodedata.category(c)[0] in "LMN" else " " for c in s).split())


def far(a, b):
    """How many have to be put in, taken out or changed."""
    row = np.arange(len(b) + 1); ids = {}; bb = np.array([ids.setdefault(x, len(ids)) for x in b], int); k = np.arange(len(b) + 1)
    for i, x in enumerate(a, 1):
        new = np.empty_like(row); new[0] = i; new[1:] = np.minimum(row[1:] + 1, row[:-1] + (bb != ids.get(x, -1))); row = np.minimum.accumulate(new - k) + k
    return int(row[-1])


def marks(pairs):
    w = n = c = m = 0
    for want, got in pairs: a, b = plain(want), plain(got); w += far(a.split(), b.split()); n += len(a.split()); c += far(a.replace(" ", ""), b.replace(" ", "")); m += len(a.replace(" ", ""))
    return round(100 * w / max(n, 1), 1), round(100 * c / max(m, 1), 1)


# ---- the small recogniser, as the app uses it

class Ears:
    def __init__(self, lib, models):
        self.l = l = ctypes.CDLL(str(lib)); P, S, Z = ctypes.c_void_p, ctypes.c_char_p, ctypes.c_size_t
        for name, res, args in [("load_file", P, [S, S, S, Z]), ("session_new", P, [P, S, P, ctypes.c_uint32, ctypes.c_int, S, Z]), ("session_push", S, [P, P, Z]), ("session_finish", S, [P]), ("session_free", None, [P]),
                                ("file_new", P, [P, S, ctypes.c_uint32, S, Z]), ("file_push", None, [P, P, Z]), ("file_finish", None, [P]), ("file_next", S, [P]), ("file_free", None, [P]), ("free", None, [P])]:
            f = getattr(l, "tinyasr_" + name); f.restype = res; f.argtypes = args
        l.tinylid_load.restype = P; l.tinylid_load.argtypes = [S, Z]; l.tinylid_set_vad.argtypes = [P, S, Z]; l.tinylid_detect.argtypes = [P, P, Z, S, S, Z, P]
        self.dir = Path(models); self.vad = self.dir / "silero_vad.onnx"; self.m = {}; self.err = ctypes.create_string_buffer(400)
    FILES = {"en": "en-ru-uk.tzf", "ta": "ta-te-kn-ml.tzf"}
    def model(self, code):
        if code not in self.m:
            self.m[code] = self.l.tinyasr_load_file(str(self.dir / self.FILES[code]).encode(), str(self.vad).encode(), self.err, 400); assert self.m[code], self.err.value
        return self.m[code]
    def live(self, x, code):
        """ai/Follow.kt, sentence after sentence."""
        l = self.l; at = 0; out = []; x = np.ascontiguousarray(x, np.float32)
        while at < len(x):
            s = l.tinyasr_session_new(self.model(code), code.encode(), None, 0, 0, self.err, 400); said = Hearsay(); millis = 0
            while at < len(x):
                n = min(1600, len(x) - at); said.take(l.tinyasr_session_push(s, x[at:].ctypes.data, n)); at += n; millis += 100
                if said.ended or millis >= (25_000 if said.text else 60_000): break
            said.take(l.tinyasr_session_finish(s)); l.tinyasr_session_free(s)
            if said.text: out.append(said.text)
        return " ".join(out)
    def whole(self, x, code):
        l = self.l; x = np.ascontiguousarray(x, np.float32); f = l.tinyasr_file_new(self.model(code), code.encode(), 0, self.err, 400); assert f, self.err.value; out = []
        def drain():
            while (p := l.tinyasr_file_next(f)) is not None: out.extend(w["text"] for w in json.loads(p))
        for at in range(0, len(x), 1600): n = min(1600, len(x) - at); l.tinyasr_file_push(f, x[at:].ctypes.data, n); drain()
        l.tinyasr_file_finish(f); drain(); l.tinyasr_file_free(f); return " ".join(out)
    def judge(self, x):
        """How likely it is Tamil and not English; -1: nobody speaks."""
        if not hasattr(self, "lid"):
            b = (self.dir / "tinylid.bin").read_bytes(); v = self.vad.read_bytes(); self.lid = self.l.tinylid_load(b, len(b)); assert self.lid and self.l.tinylid_set_vad(self.lid, v, len(v)) == 0
        g = ctypes.create_string_buffer(32); p = ctypes.c_float(); x = np.ascontiguousarray(x, np.float32)
        ok = self.l.tinylid_detect(self.lid, x.ctypes.data, len(x), b"ta,en", g, 32, ctypes.byref(p)); return -1 if ok != 1 else p.value if g.value == b"ta" else 1 - p.value
    def both(self, x):
        """Both languages in one recording: cut in the pauses, each stretch judged, neighbours of one language heard together."""
        runs = []; was = None
        for a, b in pieces(x):
            p = self.judge(x[a:b]); code = was if p < 0 or was and 0.35 < p < 0.65 else "ta" if p >= 0.5 else "en"
            if code is None: continue # nobody has spoken yet
            if runs and code == runs[-1][0]: runs[-1][2] = b
            else: runs.append([code, a, b])
            was = code
        return " ".join(filter(None, (self.whole(x[a:b], c) for c, a, b in runs)))


class Hearsay:
    def __init__(self): self.sure = []; self.open = []; self.ended = False
    @property
    def text(self): return " ".join(self.sure + self.open).strip()
    def take(self, answer):
        got = json.loads(answer or b"[]"); commit = False
        for t in got:
            k = t["type"]
            if k == "commit": self.sure += [w["text"] for w in t["words"]]; self.open = []; commit = True
            elif k == "replace": self.sure = [w["text"] for w in t["words"]]; self.open = []
            elif k == "partial": self.open = [w["text"] for w in t.get("open", []) + t.get("tail", [])]
            elif k == "eou" and t["p"] > 0.5 and self.text: self.ended = True
        if commit and not self.open and self.text: self.ended = True


LEAST, MOST, PART = 2.0, 20.0, RATE // 10
def pieces(x):
    """ai/Scribe.kt, Pieces: a stretch ends in a pause of 0.4 s once it is two seconds long, and at the latest after twenty."""
    out = []; a = 0; loud = []; k = len(x) // PART
    for i in range(k):
        loud.append(float(np.sqrt(np.mean(x[i * PART:(i + 1) * PART] ** 2)))); n = len(loud)
        if n * 0.1 >= LEAST and n > 4 and max(loud[-4:]) < 0.25 * np.mean(sorted(loud)[n // 2:]) or n * 0.1 >= MOST: out.append((a, (i + 1) * PART)); a = (i + 1) * PART; loud = []
    if a < len(x): out.append((a, len(x)))
    return out


def one(lib, models, folder, code, kind, way, most):
    """In a process of its own, so that the memory is its own."""
    said = json.loads((folder / "said.json").read_text("utf-8")); e = Ears(lib, models); names = sorted(k for k in said if k.startswith(f"{kind if kind in ('none', 'mix') else code + '-' + kind}-"))[:most]
    before = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss // 1024; t = time.perf_counter(); e.model(code if code in Ears.FILES else "en"); opened = time.perf_counter() - t
    got = []; sound = spent = 0.0; first = 0
    for i, k in enumerate(names):
        x = read(folder / k); t = time.perf_counter(); g = e.live(x, code) if way == "live" else e.both(x) if way == "both" else e.whole(x, code); d = time.perf_counter() - t; spent += d; sound += len(x) / RATE; got.append(dict(file=k, said=said[k], written=g, seconds=round(d, 3)))
        if not i: first = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss // 1024
    w, c = marks([(g["said"], g["written"]) for g in got]); words = sum(len(plain(g["written"]).split()) for g in got)
    print(json.dumps(dict(code=code, kind=kind, way=way, files=len(got), sound=round(sound), wer=w, cer=c, words=words, times=round(sound / max(spent, 1e-6), 1), opened=round(opened, 2), memory=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss // 1024, before=before, first=first, got=got), ensure_ascii=False))


def small(lib, models, folder, only=""):
    rows = []; # Tamil is heard many times slower, above all live: fewer recordings of it, the same every time.
    much = lambda c, k, w: 9999 if c == "en" or k == "none" else 40 if w == "live" else 240
    jobs = [(c, k, w, much(c, k, w)) for c in ("en", "ta") for k in ("clean", "voice", "noise", "none", "long") for w in ("whole", "live") if (c, k, w) != ("ta", "long", "live")] + [(c, "mix", "whole", 99) for c in ("ta", "en")] + [("ta", "mix", "both", 99)]
    if only: jobs = [x for x in jobs if x[0] == only]
    print("code kind way files seconds WER CER words times-faster-than-speech opened memory(before,first,most)")
    for c, k, w, n in jobs:
        r = subprocess.run([sys.executable, __file__, "one", lib, models, folder, c, k, w, str(n)], capture_output=True, text=True, encoding="utf-8")
        if r.returncode: print(c, k, w, "FAILED", r.returncode, r.stderr[-500:]); continue
        d = json.loads(r.stdout); rows.append(d); print(c, k, w, d["files"], d["sound"], d["wer"], d["cer"], d["words"], d["times"], d["opened"], (d["before"], d["first"], d["memory"]), flush=True)
        if k == "none":
            for g in d["got"]:
                if g["written"]: print("   INVENTED", g["file"], "|", g["written"][:200])
    # Which language is it? By the whole sentence, and by its first three seconds.
    e = Ears(lib, models); said = json.loads((Path(folder) / "said.json").read_text("utf-8"))
    for long in (99, 5, 3):
        for c in ("en", "ta"):
            ps = [e.judge(read(Path(folder) / k)[RATE:RATE + int(long * RATE)]) for k in sorted(said) if k.startswith(f"{c}-clean-")][::3]
            print("language", c, long, "s:", "right", sum(p >= 0 and (p >= 0.5) == (c == "ta") for p in ps), "unsure", sum(0.35 < p < 0.65 for p in ps), "nobody", sum(p < 0 for p in ps), "of", len(ps))
    print("nobody speaks:", {k: round(e.judge(read(Path(folder) / k)), 2) for k in said if k.startswith("none-")})
    Path("small.json").write_text(json.dumps(rows, ensure_ascii=False, indent=1), "utf-8")


# ---- Tanglish: English words inside a Tamil sentence

SOFT = "aeiou"
LETTERS = dict(x.split("=") for x in "க=k ங=n ச=s ஞ=n ட=t ண=n த=t ந=n ப=p ம=m ய=y ர=r ல=l வ=v ழ=l ள=l ற=r ன=n ஜ=s ஷ=s ஸ=s ஹ=h".split())
SIGNS = {"\u0bbe": "a", "\u0bbf": "i", "\u0bc0": "i", "\u0bc1": "u", "\u0bc2": "u", "\u0bc6": "e", "\u0bc7": "e", "\u0bc8": "e", "\u0bca": "o", "\u0bcb": "o", "\u0bcc": "o"}
VOWELS = dict(x.split("=") for x in "அ=a ஆ=a இ=i ஈ=i உ=u ஊ=u எ=e ஏ=e ஐ=e ஒ=o ஓ=o ஔ=o".split())
def sound(w):
    """How a word sounds, in whatever letters: ai/Sayings.kt, key."""
    if re.search("[\u0b80-\u0bff]", w):
        if w.endswith("ங்"): w += "க்"
        o = ""
        for i, c in enumerate(w):
            if c in LETTERS: o += LETTERS[c] + ("" if w[i + 1:i + 2] in SIGNS or w[i + 1:i + 2] == "\u0bcd" else "a")
            else: o += SIGNS.get(c, VOWELS.get(c, ""))
        w = o
    b = ""; i = 0; two = {"zh": "l", "th": "t", "dh": "t", "ch": "s", "sh": "s", "kh": "k", "gh": "k", "ck": "k", "ph": "p", "bh": "p", "aa": "a", "ee": "i", "ii": "i", "ie": "i", "oo": "u", "uu": "u", "ae": "e", "ai": "e", "ei": "e", "ea": "e", "oa": "o", "ou": "o", "au": "o"}
    one = dict(d="t", g="k", q="k", c="k", b="p", f="p", w="v", j="s", z="s", x="s", h="", y="")
    while i < len(w):
        k = 2 if w[i:i + 2] in two else 1; o = two[w[i:i + 2]] if k == 2 else one.get(w[i], w[i]); i += k
        if o and b[-1:] != o: b += o
    at = [n for n, c in enumerate(b) if c in SOFT]; return "".join(c for n, c in enumerate(b) if c not in SOFT or n in (at[0], at[-1]))


def words(e, x, code):
    l = e.l; x = np.ascontiguousarray(x, np.float32); f = l.tinyasr_file_new(e.model(code), code.encode(), 0, e.err, 400); l.tinyasr_file_push(f, x.ctypes.data, len(x)); l.tinyasr_file_finish(f); out = []
    while (p := l.tinyasr_file_next(f)) is not None: out += json.loads(p)
    l.tinyasr_file_free(f); return out


def inside(lib, models, folder, n=60):
    """One to three English words of one person, between two words of a Tamil sentence of another. Only recordings of which every word has its place in time can be cut, so these are the clearer ones."""
    said = json.loads((folder / "said.json").read_text("utf-8")); e = Ears(lib, models); bits = []; made = []
    for k in sorted(x for x in said if x.startswith("en-clean-")):
        if len(bits) >= n: break
        x = read(folder / k); w = words(e, x, "en"); ref = plain(said[k]).split()
        if len(w) != len(ref): continue
        for i in range(1, len(w) - 2):
            m = 1 + len(bits) % 3; run = w[i:i + m]
            if len(run) == m and [plain(v["text"]) for v in run] == ref[i:i + m] and all(len(r) > 3 for r in ref[i:i + m]) and run[0]["start"] - w[i - 1]["end"] > 0.03: bits.append((" ".join(ref[i:i + m]), x[int((run[0]["start"] - 0.03) * RATE):int((run[-1]["end"] + 0.06) * RATE)])); break
    for k in sorted(x for x in said if x.startswith("ta-clean-")):
        if len(made) >= len(bits): break
        x = read(folder / k); w = words(e, x, "ta"); ref = plain(said[k]).split()
        if len(w) != len(ref) or len(w) < 5: continue
        i = max(range(2, len(w) - 1), key=lambda j: w[j]["start"] - w[j - 1]["end"]); at = int((w[i]["start"] + w[i - 1]["end"]) / 2 * RATE); what, y = bits[len(made)]
        y = y * float(np.sqrt(np.mean(x ** 2)) / max(np.sqrt(np.mean(y ** 2)), 1e-6)); f = np.linspace(0, 1, 160, dtype=np.float32); y[:160] *= f; y[-160:] *= f[::-1]; gap = np.zeros(RATE // 12, np.float32)
        name = f"in-{len(made):03}.wav"; write(folder / name, np.concatenate([x[:at], gap, y, gap, x[at:]])); made.append(dict(file=name, words=ref[:i] + what.split() + ref[i:], english=what.split()))
    (folder / "inside.json").write_text(json.dumps(made, ensure_ascii=False, indent=0), "utf-8"); print(len(made), "Tamil sentences with English words in them; errors are counted by sound, as the letters differ")
    ways = {"Tamil pack": lambda x: e.whole(x, "ta"), "English pack": lambda x: e.whole(x, "en"), "both, cut in pauses": e.both}
    for way, hear in ways.items():
        wrong = many = right = eng = letters = 0; t = time.perf_counter()
        for m in made:
            got = plain(hear(read(folder / m["file"]))).split(); a = [sound(w) for w in m["words"]]; b = [sound(w) for w in got]; wrong += far(a, b); many += len(a); m[way] = " ".join(got)
            for w in m["english"]: eng += 1; right += sound(w) in b; letters += w in got
        print("Tanglish |", way, "| words wrong by sound", round(100 * wrong / many, 1), "% | English words right by sound", round(100 * right / eng, 1), "% | in English letters", round(100 * letters / eng, 1), "% |", round(time.perf_counter() - t), "s", flush=True)
    for m in made[:12]: print(json.dumps(m, ensure_ascii=False))


def filled(e, x, least=0.35, sure=None, out=None):
    """The Tamil pack leaves English words out, and there is a hole in time where they were: the English pack listens into the holes."""
    w = [v for v in words(e, x, "ta") if plain(v["text"])]; ends = [0.0] + [v["end"] for v in w]; starts = [v["start"] for v in w] + [len(x) / RATE]; text = []; quiet = np.zeros(RATE * 3 // 10, np.float32)
    for i, (a, b) in enumerate(zip(ends, starts)):
        if b - a >= least:
            y = x[int(max(a - 0.05, 0) * RATE):int((b + 0.05) * RATE)]
            if sure is None or 0 <= e.judge(y) < sure:
                got = [v["text"] for v in words(e, np.concatenate([quiet, y, quiet]), "en") if plain(v["text"])]; text += got
                if out is not None: out.append((round(b - a, 2), " ".join(got)))
        if i < len(w): text.append(w[i]["text"])
    return " ".join(text)


def app(e, x, sure=0.2, together=12):
    """ai/Scribe.kt, Writing: surely English runs on in one file; neighbouring pieces of everything else are heard together as Tamil with holes from 0.6 s, once they are twelve seconds long, never more than twenty."""
    out = []; en = None; ta = None; was = None
    def close():
        nonlocal en, ta
        if en: out.append(e.whole(x[en[0]:en[1]], "en"))
        if ta: out.append(filled(e, x[ta[0]:ta[1]], 0.6))
        en = ta = None
    for a, b in pieces(x):
        p = e.judge(x[a:b]); c = was if p < 0 else "en" if p < sure else "ta"
        if c is None: continue
        if c != was: close()
        was = c
        if c == "en": en = [en[0] if en else a, b]; continue
        if ta and b - ta[0] > 20 * RATE: close()
        ta = [ta[0] if ta else a, b]
        if ta[1] - ta[0] >= together * RATE: close()
    close(); return " ".join(filter(None, out))


def judged(e, x, fill, sure=0.2):
    """First each stretch between pauses: surely English is heard by the English pack alone, everything else as Tamil with holes."""
    runs = []
    for a, b in pieces(x):
        p = e.judge(x[a:b]); c = runs[-1][0] if p < 0 and runs else None if p < 0 else "en" if p < sure else "ta"
        if c is None: continue
        if runs and runs[-1][0] == c: runs[-1][2] = b
        else: runs.append([c, a, b])
    return " ".join(filter(None, (e.whole(x[a:b], "en") if c == "en" else fill(x[a:b]) for c, a, b in runs)))


def ways(lib, models, folder):
    e = Ears(lib, models); said = json.loads((folder / "said.json").read_text("utf-8")); made = json.loads((folder / "inside.json").read_text("utf-8"))
    sets = {"English words in Tamil": [(m["file"], m["words"], m["english"]) for m in made], **{n: [(k, plain(said[k]).split(), []) for k in sorted(said) if k.startswith(s)][:40] for n, s in (("sentences of both", "mix-both-"), ("only Tamil", "ta-clean-"), ("only English", "en-clean-"))}}
    hear = {"Tamil pack": lambda x: e.whole(x, "ta"), "as the app": lambda x: app(e, x), "as the app, 0.1": lambda x: app(e, x, 0.1), "as the app, 0.03": lambda x: app(e, x, 0.03)}
    for s, rows in sets.items():
        for way, f in hear.items():
            wrong = many = right = eng = 0; t = time.perf_counter(); shown = []
            for k, want, english in rows:
                got = plain(f(read(folder / k))).split(); a = [sound(w) for w in want]; b = [sound(w) for w in got]; wrong += far(a, b); many += len(a); eng += len(english); right += sum(w in got for w in english); shown.append(" ".join(got))
            print("Way |", s, "|", way, "| wrong", round(100 * wrong / many, 1), "%", f"| English words right {right} of {eng}" if eng else "", "|", round(time.perf_counter() - t), "s", flush=True)


# Asked by a computer's voice: only to see that the whole way works with questions, not how well people are understood.
ASKED = [("en", "en-us", "When is the wedding?"), ("en", "en-us", "What is the wifi password?"), ("en", "en-us", "How much is the rent?"), ("ta", "ta", "கல்யாணம் எப்போது?"), ("ta", "ta", "வாடகை எவ்வளவு?"), ("ta", "ta", "பிறந்த நாள் எப்போது?"), ("both", "ta", "meeting எப்போது?"), ("both", "ta", "office எங்கே?"), ("both", "ta", "wedding எங்கே?")]
def ask(folder):
    rows = []
    for i, (c, v, t) in enumerate(ASKED): subprocess.run(["espeak-ng", "-v", v, "-s", "140", "-w", folder / "x.wav", t], check=True); subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", folder / "x.wav", "-af", "adelay=300,apad=pad_dur=1", "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", folder / f"ask-{i}.wav"], check=True); rows.append(dict(file=f"ask-{i}.wav", code=c, text=t))
    (folder / "ask.json").write_text(json.dumps(rows, ensure_ascii=False), "utf-8")


def pick(folder, to, n):
    """The recordings that the large model is given: it is slow, so fewer, the same every time."""
    said = json.loads((folder / "said.json").read_text("utf-8")); to.mkdir(parents=True, exist_ok=True)
    for k in [k for c in ("en", "ta") for k in sorted(x for x in said if x.startswith(c + "-clean-"))[::4][:n]] + [k for k in said if k.startswith("none-")] + [f"mix-both-{i:03}.wav" for i in range(8)]:
        name = k if not k.startswith(("none", "mix")) else ("en-" if k.startswith("none") else "ta-") + k
        (to / name).write_bytes((folder / k).read_bytes()); (to / (name[:-4] + ".txt")).write_text(said[k], "utf-8")


def large(heard, small_):
    h = json.loads(Path(heard).read_text("utf-8")); rows = json.loads(Path(small_).read_text("utf-8")) if small_ else []
    for c in ("en", "ta"):
        mine = [x for x in h if x["file"].startswith(c + "-clean-")]; names = {x["file"] for x in mine}
        print("large", c, len(mine), marks([(x["said"], x["written"]) for x in mine]), "seconds each", round(sum(x["seconds"] for x in mine) / max(len(mine), 1), 1))
        for r in rows:
            if r["code"] == c and r["kind"] == "clean": g = [x for x in r["got"] if x["file"] in names]; print("small", r["way"], c, len(g), marks([(x["said"], x["written"]) for x in g]), "seconds each", round(sum(x["seconds"] for x in g) / max(len(g), 1), 2))
    mix = [x for x in h if "-mix-" in x["file"]]; print("large mix", len(mix), marks([(x["said"], x["written"]) for x in mix]))
    for r in rows:
        if r["kind"] == "mix": g = r["got"][:len(mix)]; print("small mix", r["code"], r["way"], marks([(x["said"], x["written"]) for x in g]))
    for x in h:
        if "-none-" in x["file"] and x["written"]: print("   INVENTED", x["file"], "|", x["written"][:200])


if __name__ == "__main__":
    a = sys.argv[1:]
    if a[0] == "prepare": prepare(Path(a[1]))
    elif a[0] == "small": small(*a[1:5])
    elif a[0] == "one": one(a[1], a[2], Path(a[3]), a[4], a[5], a[6], int(a[7]))
    elif a[0] == "inside": inside(a[1], a[2], Path(a[3]))
    elif a[0] == "ways": ways(a[1], a[2], Path(a[3]))
    elif a[0] == "ask": ask(Path(a[1]))
    elif a[0] == "pick": pick(Path(a[1]), Path(a[2]), int(a[3]))
    elif a[0] == "large": large(a[1], a[2] if len(a) > 2 else None)
