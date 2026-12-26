"""Photos between the newest app and the one before it: STEPS="older:RUN e2e:connect photos:toold". A keeps the older app, B has the newest one (see
older.py). B sends a photo, a page of a screen and a very long page; A has to show each of them in the chat and in large, and to save it so that
other apps know what it is. The pictures are compared with what was sent, and lie in OUT to be looked at."""
import os, random, re, time
try: from PIL import Image, ImageDraw, ImageFilter, ImageFont
except ImportError: Image = None # the workflow brings it only for these steps; every other step goes without
import emu, e2e, album
from emu import adb, sh, tap, see, find, shot, nodes, words
from e2e import A, B, home

def _photo():
    r = random.Random(5); im = Image.new('RGB', (3000, 2000)); d = ImageDraw.Draw(im)
    for y in range(2000): d.line([(0, y), (3000, y)], fill=(230 - y // 14, 150 + y // 40, 90 + y // 18))
    for _ in range(260):
        x, y = r.randrange(3000), 900 + r.randrange(1100); s = r.randrange(30, 220); d.ellipse([x, y, x + s, y + s], fill=(r.randrange(20, 90), r.randrange(70, 150), r.randrange(30, 90)))
    d.ellipse([2100, 260, 2500, 660], fill=(255, 240, 200)); im = im.filter(ImageFilter.GaussianBlur(2))
    return Image.blend(im, Image.effect_noise(im.size, 40).convert('RGB'), 0.08)
def _page(high):
    im = Image.new('RGB', (1080, high), (250, 247, 240)); d = ImageDraw.Draw(im); f = ImageFont.load_default(size=34)
    for i, y in enumerate(range(50, high - 60, 60)): d.text((50, y), f'{i + 1}. The boat leaves at half past seven, bring a coat', fill=(30, 30, 30), font=f)
    d.rectangle([0, 0, 1080, 30], fill=(60, 90, 70)); d.rectangle([0, high - 30, 1080, high], fill=(150, 60, 40)); return im
MADE = {'Photo one.jpg': _photo, 'Page two.png': lambda: _page(2340), 'Long three.png': lambda: _page(9000)}

def put(name):
    """Into the phone's pictures, as a camera or a screenshot would lie there."""
    os.makedirs(album.MADE, exist_ok=True); local = os.path.join(album.MADE, name); MADE[name]().save(local, quality=95); far = '/sdcard/Pictures/' + name
    sh('mkdir -p /sdcard/Pictures'); adb('push', local, far, t=120); sh(f"touch '{far}'; content call --uri content://media --method scan_volume --arg external_primary", ok=False)
    sh(f"am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d 'file://{far.replace(' ', '%20')}'", ok=False); time.sleep(3); return Image.open(local).convert('RGB')

def pick(name):
    """In Android's window: the newest one, or on phones without that window the file by its name."""
    end = time.time() + 25
    while time.time() < end:
        if any(re.match(r'(Photo|Media) taken', n[2] or '') for n in nodes()): return album.chosen()
        if find(name): tap(name); time.sleep(1); return e2e.maybe('Open', 2) or e2e.maybe('OPEN', 1) or e2e.maybe('Select', 1)
        time.sleep(1)
    shot('FAIL-pick'); raise AssertionError(f'{name}: not offered. There is: {words()}')

def like(path, plain):
    """How far the large picture on the screen is from what was sent, in shades out of 255."""
    s = Image.open(path).convert('RGB'); k = min(s.width / plain.width, s.height / plain.height); w, h = int(plain.width * k), int(plain.height * k); x, y = (s.width - w) // 2, (s.height - h) // 2
    small = lambda im: list(im.resize((16, 16), Image.BOX).crop((2, 3, 14, 13)).tobytes()) # without the edges, where the app has its own words
    a, b = small(s.crop((x, y, x + w, y + h))), small(plain); return sum(abs(p - q) for p, q in zip(a, b)) / len(a)

def kept():
    """What the phone knows about its pictures: name, type and bytes."""
    return set(re.findall(r'_display_name=(.*?), mime_type=(.*?), _size=(\d+)', sh('content query --uri content://media/external/images/media --projection _display_name:mime_type:_size', ok=False)))

def toold():
    print('A is', re.findall(r'versionName=(\S+)', sh(f'dumpsys package {A}'))[:1], 'and B', re.findall(r'versionName=(\S+)', sh(f'dumpsys package {B}'))[:1], 'on Android', sh('getprop ro.build.version.sdk').strip()); bad = []
    for n, name in enumerate(MADE):
        plain = put(name); home(B); tap('Local User', exact=True); time.sleep(1.5); tap('Attach', exact=True); time.sleep(1.2); album.press('Gallery'); time.sleep(2); pick(name)
        see('Add words', 40); time.sleep(4); shot(f'old-{n}-0-before-it-goes'); print('  ', name, 'the button says:', [w for w in words() if w.startswith(('Standard', 'HD'))]); tap('Send', exact=True); time.sleep(6)
        home(A); tap('Contact', exact=True); time.sleep(12); shot(f'old-{n}-1-in-the-chat'); see('Photo', 40); tap('Photo'); time.sleep(5); far = like(shot(f'old-{n}-2-large'), plain)
        print('  ', name, 'in the older app, away from what was sent:', round(far, 1)); far < 16 or bad.append(f'{name}: {far:.1f} shades away')
        was = kept(); tap('More', exact=True); time.sleep(1); tap('Save to this phone'); time.sleep(4); shot(f'old-{n}-3-saving'); e2e.maybe('Save', 6) or e2e.maybe('SAVE', 3); time.sleep(5); new = kept() - was; files = sh('ls -la /sdcard/Download /sdcard/Documents', ok=False)
        print('  ', name, 'saved by the older app as', new, '|', [l for l in files.splitlines() if 'photo-' in l]); new or 'photo-' in files or bad.append(f'{name}: not saved')
        if '.bin' in files: bad.append(f'{name}: saved under a name no other app knows'); sh('rm -f /sdcard/Download/photo-*.bin')
    assert not bad, bad
