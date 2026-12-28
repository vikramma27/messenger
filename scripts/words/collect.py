"""First step of the words of Hushword: reads the free lists and keeps what they say about each word of four to six letters.

    python -I scripts/words/collect.py FOLDER        the folder holds the files named in SOURCES, as they come from there

Writes scripts/words/counts.tsv. That file is kept, for the lists themselves are large and some are renewed every week: make.py needs
nothing else, so the same counts give the same words. The whole way from here to the game: docs/WORDS.md.
"""
import bz2
import csv
import hashlib
import re
import sys
import tarfile
from collections import Counter
from pathlib import Path

GITHUB = "https://raw.githubusercontent.com/"
# name of the file -> (where it is, the start of its SHA-256; Tatoeba is made anew each week, so another one is only told, not refused)
SOURCES = {
    "tatoeba.tsv.bz2": ("https://downloads.tatoeba.org/exports/per_language/eng/eng_sentences.tsv.bz2", "97eeb4cdb9ea60c4"),
    "books.txt": (GITHUB + "hackerb9/gwordlist/5e9902468ab09802474884c3df00d77463e5cb24/frequency-alpha-alldicts.txt", "4ba1c1e1fe8eb29e"),
    "fiction.csv": (GITHUB + "orgtre/google-books-ngram-frequency/e20471c15a758be3362b16d07870b34df4f7ccc3/ngrams/1grams_english-fiction.csv", "deaf1b8513840aee"),
    "cefrj.csv": (GITHUB + "openlanguageprofiles/olp-en-cefrj/d4e45b75b38f27b30dfc5c44d8c571aec7e7092f/cefrj-vocabulary-profile-1.5.csv", "b0dd3c635f1c9a4f"),
    "scowl.tar.gz": ("https://downloads.sourceforge.net/wordlist/scowl-2020.12.07.tar.gz", "5587667caa20c489"),
    "rude-ldnoobw.txt": (GITHUB + "LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words/5faf2ba42d7b1c0977169ec3611df25a3c08eb13/en", "af851ecef1d5f212"),
    "rude-cuss.js": (GITHUB + "words/cuss/6bab3fef250481e34ba55bc400fac5c6d25f1429/index.js", "1d18ada207c65515"),
    "cmudict.dict": (GITHUB + "cmusphinx/cmudict/74790861f652b15e4ac49015a90074ad62a27690/cmudict.dict", "81917843c7f44ce2"),
}
MOST = 80  # the size of SCOWL above which a word is not even wanted as a guess
FORM = re.compile(r"[a-z]{3,6}")  # those of three only to know what a longer one is made of
HERE = Path(__file__).resolve().parent


def scowl(path):
    """Word -> its level (10 is known to everybody, 95 to nobody), and the kinds of spelling it stands under: e, a, b (everywhere, American, British), v (a variant), n (a name)."""
    level, kinds = {}, {}
    with tarfile.open(path) as t:
        for m in t:
            f = re.search(r"/final/([a-z]+)(_variant_\d|-variant_\d|_\d)?-([a-z-]+)\.(\d\d)$", m.name)
            if not f:
                continue
            where, variant, what, size = f[1], f[2], f[3], int(f[4])
            for w in t.extractfile(m).read().decode("latin-1").split():
                if what == "words":
                    w = w if FORM.fullmatch(w) else ""
                    kind = "v" if variant or where == "variant" else {"english": "e", "american": "a", "british": "b"}.get(where, "o")
                elif what in ("upper", "proper-names", "abbreviations"):
                    w, kind, size = w.lower(), "n", 99
                else:
                    continue
                if FORM.fullmatch(w):
                    level[w] = min(level.get(w, 99), size)
                    if size <= 60 or kind != "n":
                        kinds.setdefault(w, set()).add(kind)
    return level, kinds


def spoken(path):
    """Sentences that people wrote down to learn from: how often a word is there, and how often it begins with a capital inside a sentence."""
    small, large = Counter(), Counter()
    with bz2.open(path, "rt", encoding="utf-8") as f:
        for line in f:
            text = line.rstrip("\n").split("\t", 2)[2]
            for i, w in enumerate(re.findall(r"[A-Za-z]+(?:['’][a-z]+)?", text)):
                if FORM.fullmatch(w):
                    small[w] += 1
                elif i and FORM.fullmatch(w.lower()):
                    large[w.lower()] += 1
    return small, large


def rhymes(path):
    """Word -> its sounds from the last stressed vowel on: words with the same ones rhyme."""
    out = {}
    for line in path.read_text(encoding="latin-1").splitlines():
        w, *sounds = line.split("#")[0].split()
        if FORM.fullmatch(w):
            at = max((i for i, s in enumerate(sounds) if s[-1] in "12"), default=0)
            out[w] = "".join(re.sub(r"\d", "", s) + "." for s in sounds[at:])
    return out


def main(folder):
    for name, (_, sha) in SOURCES.items():
        now = hashlib.sha256((folder / name).read_bytes()).hexdigest()
        if not now.startswith(sha):
            print(f"{name}: not the one the words were made from ({now[:16]})")
            if name != "tatoeba.tsv.bz2":
                sys.exit(1)
    level, kinds = scowl(folder / "scowl.tar.gz")
    small, large = spoken(folder / "tatoeba.tsv.bz2")
    books = {f[1]: int(f[2].replace(",", "")) for f in (x.split() for x in (folder / "books.txt").open(encoding="utf-8")) if len(f) > 2 and FORM.fullmatch(f[1])}
    with (folder / "fiction.csv").open(encoding="utf-8", newline="") as f:
        fiction = {r["ngram"]: int(r["freq"]) for r in csv.DictReader(f) if FORM.fullmatch(r["ngram"])}
    learn = {}
    with (folder / "cefrj.csv").open(encoding="utf-8", newline="") as f:
        for r in csv.DictReader(f):
            for w in r["headword"].split("/"):
                if FORM.fullmatch(w):
                    learn[w] = min(learn.get(w, "C2"), r["CEFR"])
    # How surely a word is an insult: 0 to 2 by the one list, 3 when it stands on the other
    rude = {w: int(n) for w, n in re.findall(r"^  '?([a-z]+)'?: (\d)", (folder / "rude-cuss.js").read_text(encoding="utf-8"), re.M)}
    rude.update({w: 3 for w in (folder / "rude-ldnoobw.txt").read_text(encoding="utf-8").split("\n")})
    sound = rhymes(folder / "cmudict.dict")
    rows = ["word\tlevel\tkinds\tspoken\tcapital\tbooks\tfiction\tlearn\trude\trhyme"]
    for w in sorted(level):
        k = "".join(sorted(kinds.get(w, "")))
        if k in ("", "n") or level[w] > MOST:
            continue  # only a name, or a word that nobody would miss
        rows.append("\t".join(str(x) for x in (w, level[w], k, small[w] or "", large[w] or "", books.get(w, 0) // 1000 or "", fiction.get(w, 0) // 1000 or "", learn.get(w, ""), rude.get(w, ""), sound.get(w, ""))))
    (HERE / "counts.tsv").write_text("\n".join(rows) + "\n", encoding="utf-8", newline="\n")
    print(len(rows) - 1, "words")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
