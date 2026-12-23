# python sheet.py -> ../png/sheet-light.png, sheet-dark.png (<=1800 px wide)
import os, glob
from PIL import Image, ImageDraw, ImageFont
HERE = os.path.dirname(os.path.abspath(__file__)); PNG = os.path.join(HERE, "..", "png")
FONT = os.path.join(HERE, "..", "..", "..", "fonts", "AnekTamil[wdth,wght].ttf")
for th, bg, fg in (("light", (226, 222, 213), (23, 21, 15)), ("dark", (10, 10, 9), (241, 238, 231))):
    fs = sorted(glob.glob(os.path.join(PNG, f"[0-9][0-9]-*-{th}.png")))
    cols, tw, gap, lab = 6, 280, 16, 34
    th_ = int(tw * 1784 / 824); rows = (len(fs) + cols - 1) // cols
    W = cols * tw + (cols + 1) * gap; H = rows * (th_ + lab + gap) + gap + 56
    sh = Image.new("RGB", (W, H), bg); d = ImageDraw.Draw(sh)
    f1 = ImageFont.truetype(FONT, 26); f2 = ImageFont.truetype(FONT, 17)
    d.text((gap, 14), f"Messenger v2 \u00b7 Loom \u00b7 {'Day' if th == 'light' else 'Night'}", font=f1, fill=fg)
    for i, f in enumerate(fs):
        im = Image.open(f).convert("RGB").resize((tw, th_), Image.LANCZOS)
        x = gap + (i % cols) * (tw + gap); y = 56 + (i // cols) * (th_ + lab + gap)
        sh.paste(im, (x, y)); d.text((x + 2, y + th_ + 6), os.path.basename(f).replace(f"-{th}.png", ""), font=f2, fill=fg)
    sh.save(os.path.join(PNG, f"sheet-{th}.png"), optimize=True); print(th, sh.size)
