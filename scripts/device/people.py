"""Draws two invented people as short films for the emulators' cameras: python3 people.py OUTDIR. No photo of anybody is used."""
import math, os, subprocess, sys
from PIL import Image, ImageDraw
W, H, N = 640, 480, 96  # eight seconds, twelve pictures a second
MIDDLE = 270  # of 1280: an upright phone's pretended camera hands over only the left 540 of the film, so the person sits in their middle
WHO = {
    'one': dict(wall=(214, 226, 219), lamp=(246, 214, 150), skin=(198, 144, 108), hair=(48, 34, 30), shirt=(62, 92, 168), long=False, glasses=True),
    'two': dict(wall=(236, 219, 208), lamp=(168, 196, 214), skin=(226, 178, 142), hair=(94, 48, 32), shirt=(196, 82, 62), long=True, glasses=False),
}
def frame(p, k):
    t = 2 * math.pi * k / N
    im = Image.new('RGB', (W * 2, H * 2), p['wall']); d = ImageDraw.Draw(im)
    d.rectangle((20, 40, 150, 210), fill=(250, 250, 246)); d.rectangle((32, 52, 138, 198), fill=p['lamp'])  # a window
    d.rectangle((410, 190, 1280, 212), fill=(150, 112, 84)); d.ellipse((425, 90, 505, 190), fill=(96, 142, 98))  # a shelf with a plant
    x, y = MIDDLE + 26 * math.sin(t), 430 + 10 * math.sin(2 * t); tilt = 14 * math.sin(t)
    if p['long']: d.rounded_rectangle((x - 205, y - 190, x + 205, y + 330), 170, fill=p['hair'])
    d.rounded_rectangle((x - 300, y + 270, x + 300, y + 760), 150, fill=p['shirt']); d.rounded_rectangle((x - 62, y + 150, x + 62, y + 330), 50, fill=tuple(c - 18 for c in p['skin']))
    d.ellipse((x - 160 + tilt / 2, y - 200, x + 160 + tilt / 2, y + 220), fill=p['skin'])
    d.pieslice((x - 172 + tilt / 2, y - 226, x + 172 + tilt / 2, y + 130), 180, 360, fill=p['hair'])
    d.ellipse((x - 150 + tilt / 2, y - 96, x + 150 + tilt / 2, y + 60), fill=p['skin'])
    shut = k % 40 in (0, 1)
    for s in (-1, 1):
        ex = x + s * 66 + tilt
        d.arc((ex - 38, y - 78, ex + 38, y - 30), 200, 340, fill=p['hair'], width=9)
        if shut: d.line((ex - 24, y, ex + 24, y), fill=(40, 30, 28), width=8)
        else: d.ellipse((ex - 24, y - 20, ex + 24, y + 20), fill=(255, 255, 255)); d.ellipse((ex - 12 + tilt / 3, y - 13, ex + 14 + tilt / 3, y + 13), fill=(40, 30, 28))
        if p['glasses']: d.ellipse((ex - 46, y - 42, ex + 46, y + 42), outline=(30, 30, 34), width=7)
    if p['glasses']: d.line((x - 20 + tilt, y, x + 20 + tilt, y), fill=(30, 30, 34), width=7)
    d.arc((x - 14 + tilt, y + 20, x + 18 + tilt, y + 66), 20, 160, fill=tuple(c - 50 for c in p['skin']), width=7)
    o = 16 + 26 * abs(math.sin(3 * t))  # talks and smiles
    d.chord((x - 66 + tilt, y + 78 - o / 2, x + 66 + tilt, y + 118 + o), 0, 180, fill=(140, 46, 48)); d.rectangle((x - 48 + tilt, y + 98, x + 48 + tilt, y + 108), fill=(255, 255, 255))
    return im.resize((W, H), Image.LANCZOS)
if __name__ == '__main__':
    out = sys.argv[1]; os.makedirs(out, exist_ok=True)
    for name, p in WHO.items():
        f = subprocess.Popen(['ffmpeg', '-y', '-loglevel', 'error', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f'{W}x{H}', '-r', '12', '-i', '-', '-c:v', 'libx264', '-pix_fmt', 'yuv420p', f'{out}/{name}.mp4'], stdin=subprocess.PIPE)
        for k in range(N): f.stdin.write(frame(p, k).tobytes())
        f.stdin.close(); assert f.wait() == 0
        frame(p, 10).save(f'{out}/{name}.png')
