"""The colours and the icon in the app are the ones their scripts make: changed by hand, they would be lost at the next run and
differ from the design documents."""
import importlib.util
import os
import subprocess
import sys
import tempfile
from pathlib import Path

from common import ROOT, text

DRAWABLE = "android/app/src/main/res/drawable/"


def check():
    found = []
    spec = importlib.util.spec_from_file_location("tokens_script", ROOT / "scripts/tokens.py")
    tokens = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(tokens)
    for path, made in tokens.files().items():
        name = path.relative_to(ROOT).as_posix()
        if (text(name) or "").replace("\r", "") != made:
            found.append((name, 1, "differs from what scripts/tokens.py makes of docs/design/v2/tokens.json"))
    with tempfile.TemporaryDirectory() as folder:
        subprocess.run([sys.executable, str(ROOT / "scripts/icon.py")], env={**os.environ, "ICON_OUT": folder}, check=True, capture_output=True)
        made = sorted(Path(folder).glob("*.xml"))
        if not made:
            found.append(("scripts/icon.py", 1, "made nothing"))
        for p in made:
            if text(DRAWABLE + p.name).replace("\r", "") != p.read_text(encoding="utf-8"):
                found.append((DRAWABLE + p.name, 1, "differs from what scripts/icon.py makes"))
    return found
