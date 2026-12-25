"""Turns docs/design/v2/tokens.json into Kotlin, so the drawings and the app share one list of colours.

Run after every change of the token file:  python scripts/tokens.py
"""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
TOKENS = json.loads((ROOT / "docs/design/v2/tokens.json").read_text(encoding="utf-8"))
OUT = ROOT / "android/app/src/main/java/app/relay/ui/Tokens.kt"
CHROME = ["bg", "surface", "surface2", "surface3", "line", "lineStrong", "text", "text2", "text3", "ink", "onInk",
          "bubbleOut", "onBubbleOut", "bubbleOutMeta", "danger", "onDanger", "success", "warn", "scrim", "vault"]
DYE = ["solid", "onSolid", "tint", "ground", "cloth", "onCloth"]


def kotlin(value: str) -> str:
    return f"Color(0xFF{value.lstrip('#').upper()})"


def palette(theme: str) -> str:
    chrome, dyes = TOKENS["chrome"][theme], TOKENS["dyes"][theme]
    rows = [f'        Dye("{name.capitalize()}", {", ".join(kotlin(dye[k]) for k in DYE)}),' for name, dye in dyes.items()]
    values = ",\n    ".join(f"{k} = {kotlin(chrome[k])}" for k in CHROME)
    return f"Palette(\n    dark = {str(theme == 'dark').lower()},\n    {values},\n    dyes = listOf(\n" + "\n".join(rows) + "\n    ),\n)"


def made() -> str:
    return (
        "package app.relay.ui\n\nimport androidx.compose.ui.graphics.Color\n\n"
        "// Written by scripts/tokens.py from docs/design/v2/tokens.json. Change the colours there.\n\n"
        f"internal val Day = {palette('light')}\n\ninternal val Night = {palette('dark')}\n"
    )


def main() -> None:
    OUT.write_text(made(), encoding="utf-8", newline="\n")
    print("wrote", OUT.relative_to(ROOT))


if __name__ == "__main__":
    main()
