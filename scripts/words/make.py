"""Makes the words of Hushword. The same input gives the same words: nothing here is left to chance, and no program guesses what a word means.

    python scripts/words/make.py            writes cloud/src/games/wordlist.ts, the list of the app, scripts/words/stock.txt and the table in docs/WORDS.md
    python scripts/words/make.py --check    only says whether they are what this file would write (run in every build)
    python scripts/words/make.py --list F   also writes the words into F, as plain text to read

Input: counts.tsv (what the free lists say about each word, made by collect.py), read.txt (what was read by eye and approved) and stock.txt
(which number each word has: a number is for ever, new words come at the end). The whole way is told in docs/WORDS.md.
"""
import csv
import hashlib
import math
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
LIST = ROOT / "cloud/src/games/wordlist.ts"
DOC = ROOT / "docs/WORDS.md"
APP = ROOT / "android/app/src/main/assets/words.txt"  # what the app itself knows, for the word chain
FAMILY = 6  # so many words at most may differ in the same one letter (bake, cake, lake ...): with more of them a game is luck


def counts():
    with (HERE / "counts.tsv").open(encoding="utf-8", newline="") as f:
        rows = {r["word"]: r for r in csv.DictReader(f, delimiter="\t")}
    for r in rows.values():
        for k in ("level", "spoken", "capital", "books", "fiction"):
            r[k] = int(r[k] or 0)  # nothing written: never seen there
        r["rude"] = int(r["rude"] or -1)
    return rows


def approved():
    parts, now = {}, None
    for line in (HERE / "read.txt").read_text(encoding="utf-8").splitlines():
        head = re.match(r"\[(\w+)(?: \d)?\]$", line)
        if head:
            now = parts.setdefault(head[1], set())
        elif now is not None and not line.startswith("#"):
            now.update(line.split())
    return parts


def stems(word, rows):
    """The words this one is only another form of: plurals, and forms with -ed, -er, -est, -ing."""
    out = [word[:-1]] if word.endswith("s") and not word.endswith("ss") else []
    out += [word[:-2]] if word.endswith("es") else []
    out += [word[:-3] + "y"] if word.endswith("ies") else []
    for end in ("ed", "er", "est", "ing"):
        if word.endswith(end):
            b = word[:-len(end)]
            out += [b, b + "e"] + ([b[:-1] + "y"] if b.endswith("i") else []) + ([b[:-1]] if len(b) > 2 and b[-1] == b[-2] else [])
    return [b for b in out if b in rows and rows[b]["level"] <= 50]


def evidence(r):
    """How many independent sources call a word common: spoken and simple sentences, printed books, a list for learners, a middling dictionary."""
    return (r["spoken"] >= 4) + (r["books"] >= 500 or r["fiction"] > 0) + (r["learn"] in ("A1", "A2", "B1", "B2")) + (r["level"] <= 50)


def ease(r):
    """How usual a word is, in one number: the more, the better known."""
    school = {"A1": 4, "A2": 3, "B1": 2, "B2": 1}.get(r["learn"], 0)
    return math.log(1 + r["spoken"]) + math.log(1 + max(r["books"] / 25, r["fiction"])) / 2 + school


def sort(rows, read):
    """Every word through every test. -> word -> "open" or "waiting", and the table of what fell where."""
    eye = {w: k for k in ("waiting", "open") for w in read[k]}
    tests = [
        ("Written the same way everywhere", "a word that only Americans or only the British write like this, or that has a second spelling", lambda w, r: "e" in r["kinds"]),
        ("Not a name", "it stands more often with a capital inside a sentence than without", lambda w, r: r["capital"] <= r["spoken"] or w in read["checked"]),
        ("Not an insult", "it stands on one of two lists of insults; a word they name only for a second meaning may pass when it was approved by eye",
         lambda w, r: r["rude"] < 0 or (r["rude"] < 2 and w in eye)),
        ("Common in at least two independent sources", "fewer than two of: simple sentences, printed books, a list for learners, a middling dictionary", lambda w, r: evidence(r) >= 2),
        ("Not a trick form", "only the plural, or a form with -ed, -er, -est, -ing, of a shorter word", lambda w, r: bool(r["learn"]) or w in read["checked"] or not stems(w, rows)),
        ("Read by eye and approved", "old, technical, poetic, unknown to many for whom English is the second language, rude, sad or cruel, or simply not sure", lambda w, r: w in eye),
    ]
    left = [w for w in rows if len(w) > 3]
    table = [("Words of four to six letters in the dictionary", "", len(left), 0, [])]
    fell_though_read = []
    for name, why, test in tests:
        out = [w for w in left if not test(w, rows[w])]
        fell_though_read += [(w, name) for w in out if w in eye]
        gone = set(out)
        left = [w for w in left if w not in gone]
        table.append((name, why, len(left), len(out), out))
    # Look-alikes: of each family only the best known stay
    out = []
    for n in 4, 5, 6:
        for at in range(n):
            family = {}
            for w in left:
                if len(w) == n:
                    family.setdefault(w[:at] + "." + w[at + 1:], []).append(w)
            for words in family.values():
                out += sorted(words, key=lambda w: (eye[w] != "open", -ease(rows[w]), w))[FAMILY:]
    gone = set(out)
    left = [w for w in left if w not in gone]
    table.append(("No large family of look-alikes", f"more than {FAMILY} words that differ in the same one letter: the least known of them go", len(left), len(gone), sorted(gone)))
    state = {w: "open" if eye[w] == "open" and evidence(rows[w]) + (w in read["second"]) >= 3 else "waiting" for w in left}
    return state, table, fell_though_read


def order(state):
    """Numbers for ever: what stock.txt says stays; new words follow, in an order that means nothing."""
    path = HERE / "stock.txt"
    old = path.read_text(encoding="utf-8").split() if path.exists() else []
    known = set(old)
    return old + sorted((w for w in state if w not in known), key=lambda w: hashlib.sha256(w.encode()).hexdigest())


def digits(n):
    d = "0123456789abcdefghijklmnopqrstuvwxyz"
    return d[n // 36] + d[n % 36]


def allowed(rows, read, state, stock):
    sounds = {}
    for w in stock:
        sounds.setdefault(rows[w]["rhyme"] if w in rows else "", []).append(w)
    signs = {s: digits(i) for i, s in enumerate(sorted(s for s, ws in sounds.items() if s and len(ws) > 1))}
    never = {w for w, r in rows.items() if r["rude"] >= 2} | read["never"]
    def guess(w):
        if w in read["guess"]:
            return w not in state
        return w not in state and w not in never and not any(b in never and b not in read["guess"] for b in stems(w, rows))
    return never, guess, signs


def typescript(rows, read, state, stock):
    never, guess, signs = allowed(rows, read, state, stock)
    out = ["// The words of Hushword, made by scripts/words/make.py: do not change them here. docs/WORDS.md tells how, and from which free lists.",
           "// For each length: [words] by their number, without a gap; [state] of each: o open, w waiting, - struck; [ease] 0 (everybody says it) to 9;",
           "// [rhyme] two signs each, the same for words that rhyme; [more] what may be guessed besides.",
           "export const STOCK = {"]
    for n in 4, 5, 6:
        words = [w for w in stock if len(w) == n]
        by_ease = sorted((w for w in words if w in state), key=lambda w: (-ease(rows[w]), w))
        place = {w: i * 10 // len(by_ease) for i, w in enumerate(by_ease)}
        more = sorted({w for w in rows if len(w) == n and guess(w)} | {w for w in read["guess"] if len(w) == n and w not in rows})
        out += [f"  {n}: {{", f'    words: "{"".join(words)}",', f'    state: "{"".join({"open": "o", "waiting": "w"}.get(state.get(w), "-") for w in words)}",',
                f'    ease: "{"".join(str(place.get(w, 9)) for w in words)}",',
                f'    rhyme: "{"".join(signs.get(rows[w]["rhyme"] if w in rows else "", "--") for w in words)}",',
                f'    more: "{"".join(more + [w for w in words if w not in state])}",', "  },"]
    return "\n".join(out + ["};", ""])


def plain(rows, read, state, stock):
    """For the app: every word that may be written, a line each. A star: known to everybody, so it may be a hint."""
    never, guess, _ = allowed(rows, read, state, stock)
    words = set(state) | {w for w in rows if 4 <= len(w) <= 6 and guess(w)} | {w for w in read["guess"] if 4 <= len(w) <= 6}
    return "\n".join(w + ("*" if state.get(w) == "open" else "") for w in sorted(words - (never - read["guess"]))) + "\n"


def told(table, state):
    count = lambda s, n: sum(1 for w, x in state.items() if x == s and len(w) == n)
    out = ["| Step | What falls | Fell | Left | Examples |", "| --- | --- | ---: | ---: | --- |"]
    for name, why, left, fell, words in table:
        some = [w for w in sorted(words, key=lambda w: hashlib.sha256(w.encode()).hexdigest()) if name != "Not an insult"][:7]
        out.append(f"| {name} | {why} | {fell or ''} | {left} | {'(not shown)' if name == 'Not an insult' else ', '.join(some)} |")
    out += ["", "| Letters | Open | Waiting |", "| ---: | ---: | ---: |"] + [f"| {n} | {count('open', n)} | {count('waiting', n)} |" for n in (4, 5, 6)]
    return "\n".join(out)


def everything():
    rows, read = counts(), approved()
    state, table, though = sort(rows, read)
    stock = order(state)
    text = DOC.read_text(encoding="utf-8") if DOC.exists() else "<!-- table -->\n<!-- end of table -->\n"
    doc = re.sub(r"(<!-- table -->\n).*?(<!-- end of table -->)", lambda m: m[1] + told(table, state) + "\n" + m[2], text, flags=re.S)
    return {LIST: typescript(rows, read, state, stock), APP: plain(rows, read, state, stock), HERE / "stock.txt": "\n".join(stock) + "\n", DOC: doc}, state, though, rows


def main():
    files, state, though, rows = everything()
    if "--check" in sys.argv:
        wrong = [p for p, text in files.items() if not p.exists() or p.read_text(encoding="utf-8") != text]
        print("\n".join(f"{p.relative_to(ROOT)} is not what scripts/words/make.py writes" for p in wrong) or "the words are what make.py writes")
        sys.exit(1 if wrong else 0)
    for p, text in files.items():
        p.write_text(text, encoding="utf-8", newline="\n")
    for w, name in though:
        print(f"approved by eye, but refused: {w} ({name})")
    if "--list" in sys.argv:
        out = []
        for s in "open", "waiting":
            for n in 4, 5, 6:
                words = sorted(w for w, x in state.items() if x == s and len(w) == n)
                out.append(f"{s.upper()}, {n} letters: {len(words)} words\n" + "\n".join(" ".join(words[i:i + 15]) for i in range(0, len(words), 15)) + "\n")
        Path(sys.argv[sys.argv.index("--list") + 1]).write_text("\n".join(out), encoding="utf-8", newline="\n")
    print({(s, n): sum(1 for w, x in state.items() if x == s and len(w) == n) for s in ("open", "waiting") for n in (4, 5, 6)})


if __name__ == "__main__":
    main()
