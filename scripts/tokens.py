"""Turns docs/design/v2/tokens.json into Kotlin, and into the colours of the notifications, so the drawings and the app share one list of colours.

Run after every change of the token file:  python scripts/tokens.py
"""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
TOKENS = json.loads((ROOT / "docs/design/v2/tokens.json").read_text(encoding="utf-8"))
OUT = ROOT / "android/app/src/main/java/app/relay/ui/Tokens.kt"
CHROME = ["bg", "surface", "surface2", "surface3", "line", "lineStrong", "text", "text2", "text3", "ink", "onInk",
          "bubbleOut", "onBubbleOut", "bubbleOutMeta", "danger", "onDanger", "success", "warn", "scrim", "vault"]
CARDS = ["red", "yellow", "green", "blue", "black", "on", "onYellow", "edge", "back", "table", "onTable"]  # the cards of Shades and the table they lie on
DYE = ["solid", "onSolid", "tint", "ground", "cloth", "onCloth"]
# Notifications are drawn by Android, which picks the colours by day and night itself: they must be resources. Before Android 10 its panel is always light.
RES = ROOT / "android/app/src/main/res"
NOTES = {"light": RES / "values/cloth.xml", "dark": RES / "values-night-v29/cloth.xml"}
SHOWN = {"cloth_paper": "bg", "cloth_quiet": "surface2", "cloth_line": "lineStrong", "cloth_text": "text", "cloth_text2": "text2", "cloth_ink": "ink", "cloth_on_ink": "onInk", "cloth_danger": "danger", "cloth_on_danger": "onDanger", "cloth_success": "success"}


def kotlin(value: str) -> str:
    return f"Color(0xFF{value.lstrip('#').upper()})"


def palette(theme: str) -> str:
    chrome, dyes = TOKENS["chrome"][theme], TOKENS["dyes"][theme]
    rows = [f'        Dye("{name.capitalize()}", {", ".join(kotlin(dye[k]) for k in DYE)}),' for name, dye in dyes.items()]
    values = ",\n    ".join(f"{k} = {kotlin(chrome[k])}" for k in CHROME)
    cards = ", ".join(f"{k} = {kotlin(TOKENS['cards'][theme][k])}" for k in CARDS)
    return f"Palette(\n    dark = {str(theme == 'dark').lower()},\n    {values},\n    dyes = listOf(\n" + "\n".join(rows) + f"\n    ),\n    cards = CardDye({cards}),\n)"


def made() -> str:
    return (
        "package app.relay.ui\n\nimport androidx.compose.ui.graphics.Color\n\n"
        "// Written by scripts/tokens.py from docs/design/v2/tokens.json. Change the colours there.\n\n"
        f"internal val Day = {palette('light')}\n\ninternal val Night = {palette('dark')}\n"
    )


def shown(theme: str) -> str:
    chrome, dyes = TOKENS["chrome"][theme], TOKENS["dyes"][theme]
    rows = {name: chrome[key] for name, key in SHOWN.items()}
    rows["cloth_on_success"] = "#FFFFFF" if theme == "light" else chrome["bg"]  # as Palette.onSuccess
    rows["cloth_on"] = next(iter(dyes.values()))["onCloth"]
    for name, dye in dyes.items():
        rows |= {f"dye_{name}": dye["solid"], f"dye_{name}_cloth": dye["cloth"]}
    lines = "".join(f'    <color name="{name}">#{value.lstrip("#").upper()}</color>\n' for name, value in rows.items())
    return ('<?xml version="1.0" encoding="utf-8"?>\n<!-- Written by scripts/tokens.py from docs/design/v2/tokens.json: the colours of the notifications. Change them there. -->\n'
            f"<resources>\n{lines}</resources>\n")


def files() -> dict:
    return {OUT: made(), **{path: shown(theme) for theme, path in NOTES.items()}}


def main() -> None:
    for path, words in files().items():
        path.parent.mkdir(exist_ok=True)
        path.write_text(words, encoding="utf-8", newline="\n")
        print("wrote", path.relative_to(ROOT))


if __name__ == "__main__":
    main()
