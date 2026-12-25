"""The documents that belong to the project exist, their links lead somewhere, and the parts nobody may drop are in them."""
import re

from common import ROOT, lines, text, tracked

NEEDED = ["PRODUCT_SPECIFICATION", "ARCHITECTURE", "TECHNOLOGY_SELECTION", "DECISIONS", "COST_AND_MAINTENANCE", "INFRASTRUCTURE", "SECURITY_ARCHITECTURE",
          "THREAT_MODEL", "DATABASE_SCHEMA", "API_CONTRACTS", "DEPENDENCY_LICENSES", "IMPLEMENTATION_ROADMAP", "DEVELOPMENT_SETUP", "TESTING_STRATEGY",
          "DEPLOYMENT_GUIDE", "CHECKLIST", "CHANGELOG"]
# document -> words that must stand in it
PARTS = {
    "docs/THREAT_MODEL.md": ["Not covered"],
    "docs/CHECKLIST.md": ["## Limits that stay", "## Known faults", "## Outside parts", "## To be set up by hand"],
    "docs/COST_AND_MAINTENANCE.md": ["Electricity", "Firebase Cloud Messaging", "## What there is to do"],
    "docs/INFRASTRUCTURE.md": ["Backups"],
    "docs/TECHNOLOGY_SELECTION.md": ["Quantisation", "processor"],
}


def anchor(title):
    s = re.sub(r"[`*]", "", title.strip().lower())
    s = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", s)
    return re.sub(r"[^\w\- ]", "", s).replace(" ", "-")


def tables():
    """Every table and column of the app and of the service stands in the document about the databases."""
    document = "docs/DATABASE_SCHEMA.md"
    service, _, app = text(document).partition("\n## App")
    source = text("android/core/src/main/java/app/relay/core/Db.kt")
    for m in re.finditer(r"@Entity\b.*?data class (\w+)\(", source, re.S):
        depth, end = 1, m.end()
        while depth:
            depth += {"(": 1, ")": -1}.get(source[end], 0)
            end += 1
        yield document, app, m.group(1), re.findall(r"\bva[lr] (\w+):", source[m.end():end])
    for name, columns in re.findall(r"CREATE TABLE (\w+) \((.*?)\)\s*WITHOUT ROWID", text("cloud/src/schema.ts"), re.S):
        yield document, service, name, re.findall(r"(?:^|,)\s*(?!PRIMARY|UNIQUE)(\w+) (?:TEXT|INTEGER|BLOB|REAL)", columns)


def undescribed():
    for document, part, name, columns in tables():
        row = re.search(rf"^- \*\*{name}\*\*.*", part, re.M)
        missing = [c for c in columns if f"`{c}`" not in row.group()] if row else []
        if not row or missing:
            yield document, 1, f"{name}: " + ("the table is missing" if not row else "missing " + ", ".join(missing))


def check():
    found = [(f"docs/{n}.md", 1, "is missing") for n in NEEDED if not (ROOT / f"docs/{n}.md").is_file()]
    for path, words in PARTS.items():
        for w in words:
            if w not in (text(path) or ""):
                found.append((path, 1, f"'{w}' is missing"))
    for n, line in lines("docs/TECHNOLOGY_SELECTION.md"):  # each choice names what else was looked at, and why
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if line.startswith("| Need ") or line.startswith("|---"):
            continue
        if line.startswith("|") and len(cells) == 4 and not all(cells):
            found.append(("docs/TECHNOLOGY_SELECTION.md", n, "a choice without its alternatives or its reason"))
    for path in tracked("docs", "README.md", "cloud/README.md"):
        if not path.endswith(".md"):
            continue
        for n, line in lines(path):
            for target in re.findall(r"\]\(([^)\s]+)\)", re.sub(r"`[^`]*`", "", line)):
                if re.match(r"[a-z]+:", target):
                    continue
                file, _, place = target.partition("#")
                there = (ROOT / path).parent / file if file else ROOT / path
                if not there.exists():
                    found.append((path, n, f"leads nowhere: {target}"))
                elif place and there.suffix == ".md":
                    titles = [anchor(m.group(1)) for m in re.finditer(r"(?m)^#+\s+(.+?)\s*$", there.read_text(encoding="utf-8"))]
                    if place not in titles:
                        found.append((path, n, f"no such heading: {target}"))
    return found + list(undescribed())
