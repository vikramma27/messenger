"""Parts of the app's own page kit that a file of another package uses must be imported there: a missing import is only seen by the compiler,
twenty minutes later on GitHub. The same goes for two classes of one name in one package, also when both are private to their files."""
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TYPE = re.compile(r"^(?:(?:private|internal|public|data|sealed|abstract|open|enum|annotation|value|fun) )*(?:class|object|interface) ([A-Z]\w*)", re.M)
PART = re.compile(r"^(?:@\w+(?:\([^)]*\))? )*(?:internal )?fun (?:<[^>]*> )?([A-Z]\w+)\(", re.M)


def package(text):
    found = re.search(r"^package (\S+)", text, re.M)
    return found.group(1) if found else ""


def bare(text):
    """The code without its words and remarks, with every line kept in its place."""
    text = re.sub(r'"(?:\\.|[^"\\\n])*"', '""', text.replace("'\"'", "' '"))  # words first: "image/*" begins no remark
    text = re.sub(r"/\*.*?\*/", lambda m: "\n" * m.group(0).count("\n"), text, flags=re.S)
    return re.sub(r"//.*", "", text)


def check(root=ROOT):
    files = {f: f.read_text(encoding="utf-8") for f in sorted((root / "android/app/src").rglob("*.kt"))}
    kit, bad, types = {}, [], {}
    for f, text in files.items():
        for m in TYPE.finditer(bare(text)):
            side = f.relative_to(root / "android/app/src").parts[0]
            for other, first in types.setdefault((package(text), m.group(1)), []):
                if first != f and (side == other or "main" in (side, other) and "test" not in (side, other)):  # two makes of the app never meet
                    bad.append((str(f.relative_to(root)).replace("\\", "/"), bare(text).count("\n", 0, m.start()) + 1, f"{m.group(1)} is already a class in {first.name}"))
            types[package(text), m.group(1)].append((side, f))
        if "main" in f.parts:
            for m in PART.finditer(text):
                kit.setdefault(m.group(1), set()).add(package(text))
    for f, text in files.items():
        here = package(text)
        names = set(re.findall(r"^import \S+?\.(\w+)$", text, re.M)) | set(re.findall(r"^import \S+ as (\w+)$", text, re.M))
        wide = set(re.findall(r"^import (\S+)\.\*$", text, re.M))
        code = bare(text)
        own = set(re.findall(r"\b(?:fun|class|object|val)\s+(?:<[^>]*>\s*)?(?:\w+\.)?([A-Z]\w+)", code))
        told = set()
        for m in re.finditer(r"(?<![\w.@])([A-Z]\w+)\(", code):
            name, packs = m.group(1), kit.get(m.group(1), set())
            if packs and here not in packs and name not in names | own | told and not packs & wide:
                told.add(name)
                bad.append((str(f.relative_to(root)).replace("\\", "/"), code.count("\n", 0, m.start()) + 1, f"{name} of {', '.join(sorted(packs))} is used but not imported"))
    return bad
