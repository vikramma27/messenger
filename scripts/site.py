"""Builds the landing page for GitHub Pages.

    python scripts/site.py --repo owner/name [--url https://example.org/path/]

Reads brand.properties, copies site/ to dist/site/ and fills the placeholders in every text file:

    {{name}}     product name (brand.properties `name`)
    {{version}}  app version (brand.properties `version`)
    {{scheme}}   URL scheme of the app (brand.properties `scheme`)
    {{repo}}     owner/name of the GitHub repository (--repo, or brand.properties `repo`)
    {{pages}}    absolute address of the site, ending in "/" (from --url, else https://owner.github.io/name/)
    {{base}}     the site's path, ending in "/" (used only by 404.html, which GitHub serves at any depth)

Stops with an error if a placeholder is left unfilled. Python standard library only.
"""
import argparse
import html
import re
import shutil
import sys
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "site"
OUT = ROOT / "dist" / "site"
TEXT = {".html", ".css", ".js", ".svg", ".txt", ".json", ".xml", ".webmanifest"}
TOKEN = re.compile(r"\{\{(\w+)\}\}")


def read_properties(path):
    values = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith(("#", "!")) or "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip()
    return values


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--repo", help="GitHub repository as owner/name")
    ap.add_argument("--url", help="absolute address of the published site, if not owner.github.io/name")
    ap.add_argument("--brand", default=str(ROOT / "brand.properties"))
    args = ap.parse_args()

    brand = read_properties(Path(args.brand))
    repo = args.repo or brand.get("repo", "")
    if not re.fullmatch(r"[\w.-]+/[\w.-]+", repo):
        sys.exit("site.py: give --repo owner/name (or repo= in brand.properties)")
    for key in ("name", "version", "scheme", "download", "source"):
        if not brand.get(key):
            sys.exit(f"site.py: brand.properties has no {key}=")
    name = brand["name"]
    letters = sum(ch.isalpha() for ch in name)
    if not 5 <= letters <= 12:
        print(f"site.py: warning: the wordmark is laid out for names of 5 to 12 letters; '{name}' has {letters}", file=sys.stderr)

    owner, project = repo.split("/")
    if args.url:
        pages = args.url if args.url.endswith("/") else args.url + "/"
    elif project.lower() == f"{owner.lower()}.github.io":
        pages = f"https://{owner.lower()}.github.io/"
    else:
        pages = f"https://{owner.lower()}.github.io/{project}/"
    base = urlsplit(pages).path or "/"

    values = {"name": name, "version": brand["version"], "scheme": brand["scheme"], "repo": repo, "pages": pages, "base": base,
              "download": brand["download"], "source": brand["source"]}

    def fill(text, path):
        def one(m):
            key = m.group(1)
            if key not in values:
                sys.exit(f"site.py: unknown placeholder {{{{{key}}}}} in {path.relative_to(SRC)}")
            value = values[key]
            return html.escape(value, quote=True) if path.suffix in (".html", ".svg") else value
        return TOKEN.sub(one, text)

    if not SRC.is_dir():
        sys.exit(f"site.py: {SRC} not found")
    if OUT.exists():
        shutil.rmtree(OUT)
    count = 0
    for src in sorted(SRC.rglob("*")):
        if src.is_dir():
            continue
        dst = OUT / src.relative_to(SRC)
        dst.parent.mkdir(parents=True, exist_ok=True)
        if src.suffix.lower() in TEXT:
            out = fill(src.read_text(encoding="utf-8"), src)
            left = TOKEN.search(out)
            if left:
                sys.exit(f"site.py: {left.group(0)} left in {src.relative_to(SRC)}")
            dst.write_text(out, encoding="utf-8", newline="\n")
        else:
            shutil.copyfile(src, dst)
        count += 1
    shutil.copyfile(ROOT / "docs" / "design" / "fonts" / "OFL.txt", OUT / "OFL.txt")  # the font on the page asks for its licence to go along
    (OUT / ".nojekyll").write_text("", encoding="utf-8")
    size = sum(p.stat().st_size for p in OUT.rglob("*") if p.is_file() and "shots" not in p.parts and "stickers" not in p.parts and p.name != "card.png")
    print(f"site.py: {count} files to {OUT} for {repo} ({pages}); page weight without screenshots, card and sticker packs: {size / 1024:.0f} KB")


if __name__ == "__main__":
    main()
