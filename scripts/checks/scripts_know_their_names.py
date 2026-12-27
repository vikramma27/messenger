"""Every name a phone script uses is defined or imported there: a typing mistake would otherwise show only after minutes on a phone."""
import ast
import builtins
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
FOLDER = ROOT / "scripts" / "device"


def names(tree):
    """Everything the file gives a name to, wherever it does so."""
    out = set()
    for n in ast.walk(tree):
        if isinstance(n, (ast.FunctionDef, ast.ClassDef)):
            out.add(n.name)
        elif isinstance(n, ast.Name) and isinstance(n.ctx, ast.Store):
            out.add(n.id)
        elif isinstance(n, (ast.Import, ast.ImportFrom)):
            out |= {(a.asname or a.name).split(".")[0] for a in n.names}
        elif isinstance(n, ast.arg):
            out.add(n.arg)
        elif isinstance(n, ast.ExceptHandler) and n.name:
            out.add(n.name)
        elif isinstance(n, ast.Global):
            out |= set(n.names)
    return out


def check():
    trees = {p.stem: ast.parse(p.read_text(encoding="utf-8")) for p in sorted(FOLDER.glob("*.py"))}
    known = {k: names(t) for k, t in trees.items()}
    given = set(dir(builtins)) | {"__file__", "__name__", "__doc__"}
    found = []
    for name, tree in trees.items():
        rel = f"scripts/device/{name}.py"
        own = known[name] | given
        first = {}
        for n in tree.body:
            if isinstance(n, ast.FunctionDef):
                if n.name in first:
                    found.append((rel, n.lineno, f"{n.name} is already defined in line {first[n.name]}: the later one silently replaces it"))
                first.setdefault(n.name, n.lineno)
        for n in ast.walk(tree):
            if isinstance(n, ast.ImportFrom) and n.module in known:
                lost = [a.name for a in n.names if a.name != "*" and a.name not in known[n.module]]
                found += [(rel, n.lineno, f"imports {x}, which {n.module}.py does not have") for x in lost]
                if n.names[0].name == "*":
                    own |= known[n.module]
        for n in ast.walk(tree):
            if isinstance(n, ast.Name) and isinstance(n.ctx, ast.Load) and n.id not in own:
                found.append((rel, n.lineno, f"uses {n.id}, which is neither defined nor imported"))
            # e2e.name and emu.name: a part of another script
            elif isinstance(n, ast.Attribute) and isinstance(n.value, ast.Name) and n.value.id in known and n.value.id not in {a.arg for f in ast.walk(tree) if isinstance(f, ast.FunctionDef) for a in f.args.args}:
                if n.attr not in known[n.value.id] and not n.attr.startswith("__"):
                    found.append((rel, n.lineno, f"uses {n.value.id}.{n.attr}, which {n.value.id}.py does not have"))
    return found
