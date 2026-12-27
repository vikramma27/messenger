"""What a photo weighs and what is lost of it, measured on the phone itself: STEPS="weigh:photos". Nobody signs up, nothing is sent.
Free photos (all CC0, known here only by their number at Wikimedia Commons) and pages of this phone go through the encoders of its Android, at the
sizes the app sends. This machine then compares every result with the plain picture: how alike it is (SSIM, on the whole and at its worst place) and
how it looks, side by side, dot for dot. Everything lands in OUT; no photo comes into the repository."""
import glob, json, os, shutil, subprocess, time, urllib.parse, urllib.request
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy.ndimage import uniform_filter
import emu
from emu import adb, sh

HERE = os.path.dirname(os.path.abspath(__file__))
WORK = os.environ.get('RUNNER_TEMP', '/tmp') + '/weigh'
PHOTOS = {'face-1': 105177021, 'face-2': 61825662, 'face-3': 157554035, 'face-4': 32506178, 'text-1': 150250376, 'text-2': 132188702, 'text-3': 153578765,
          'night-1': 190910824, 'night-2': 150823473, 'night-3': 95206526, 'leaves-1': 170760828, 'leaves-2': 177345269, 'leaves-3': 61769988,
          'market': 169458568, 'cat': 185872075, 'sky-1': 160933847, 'sky-2': 143635473}
WRITER = 'https://dl.google.com/dl/android/maven2/androidx/heifwriter/heifwriter/1.2.0/heifwriter-1.2.0.aar' # only for AVIF, only here

def get(url, to=None):
    for n in range(6):
        try:
            b = urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'photo-measure/1.0 (automated test)'}), timeout=90).read()
            if to: open(to, 'wb').write(b)
            return b
        except OSError as x: # a server that says how long to wait is obeyed
            wait = getattr(x, 'headers', None) and x.headers.get('Retry-After') or ''; print('  again:', x, wait, flush=True); time.sleep(min(int(wait) + 1 if wait.isdigit() else 0, 180) or 20 * (n + 1))
    raise AssertionError(f'not to be had: {url[:80]}')

def fetch(folder):
    """The photos, 3840 dots wide where they are larger: Commons asks programs to take its usual sizes and not the originals, slowly. The licence of each is asked for once more: only CC0 is used."""
    q = urllib.parse.urlencode({'action': 'query', 'format': 'json', 'pageids': '|'.join(map(str, PHOTOS.values())), 'prop': 'imageinfo', 'iiprop': 'url|size|extmetadata', 'iiurlwidth': 3840, 'iiextmetadatafilter': 'LicenseShortName'})
    pages = json.loads(get('https://commons.wikimedia.org/w/api.php?' + q))['query']['pages']; lines = []
    for name, page in PHOTOS.items():
        i = pages[str(page)]['imageinfo'][0]; licence = i['extmetadata']['LicenseShortName']['value']; assert licence == 'CC0', (name, licence)
        get(i.get('thumburl') or i['url'], os.path.join(folder, name + '.jpg')); time.sleep(6)
        lines.append(f"{name}: https://commons.wikimedia.org/?curid={page}, {licence}, {i['width']} x {i['height']}, taken {i.get('thumbwidth') or i['width']} wide")
    open(emu.OUT + 'photos-licences.txt', 'w').write('\n'.join(lines) + '\n'); print('\n'.join(lines), flush=True)

def pages(folder):
    """Pages of this phone as somebody would share them: small letters on plain ground, day and night, on a usual and on a very fine screen, and one with a picture behind."""
    for size, dpi, tag in (('1080x2340', 450, 'a'), ('1440x3120', 600, 'b')):
        sh(f'wm size {size}; wm density {dpi}')
        for night in ('no', 'yes'):
            sh(f'cmd uimode night {night}'); time.sleep(2)
            for what, start in (('settings', 'am start -W -a android.settings.SETTINGS'), ('home', 'input keyevent 3')):
                if what == 'home' and night == 'yes': continue
                sh(start, t=60); time.sleep(4); shutil.move(emu.shot('one'), os.path.join(folder, f"screen-{what}-{tag}{'-night' if night == 'yes' else ''}.png"))
    parts = [Image.open(p).convert('RGB') for p in sorted(glob.glob(folder + '/screen-settings-a*.png'))] * 3 # a very long one, as phones make them by scrolling
    long = Image.new('RGB', (1080, sum(p.height for p in parts))); y = 0
    for p in parts: long.paste(p, (0, y)); y += p.height
    long.save(os.path.join(folder, 'screen-long.png'))

def weigh(folder):
    """Builds the small program and runs it on the phone. Gives back what it printed."""
    t = sorted(glob.glob(emu.SDK + 'build-tools/*/d8'))[-1]; jar = sorted(glob.glob(emu.SDK + 'platforms/android-3[4-9]*/android.jar'))[-1]
    get(WRITER, WORK + '/writer.aar'); subprocess.run(['unzip', '-qo', WORK + '/writer.aar', 'classes.jar', '-d', WORK], check=True)
    subprocess.run(['javac', '--release', '11', '-cp', jar, '-d', WORK + '/made', HERE + '/weigh/Weigh.java'], check=True)
    subprocess.run([t, '--min-api', '30', '--lib', jar, '--output', WORK + '/weigh.jar', *glob.glob(WORK + '/made/*.class'), WORK + '/classes.jar'], check=True)
    far = '/data/local/tmp/weigh'; sh(f'rm -rf {far}; mkdir -p {far}/out'); adb('push', WORK + '/weigh.jar', far + '/weigh.jar', t=120); adb('push', folder, far + '/in', t=600)
    said = adb('shell', f'CLASSPATH={far}/weigh.jar app_process /system/bin Weigh {far}/in {far}/out 2>&1', t=1500, ok=False)
    open(emu.OUT + 'photos-phone.txt', 'w').write(said); assert said.rstrip().endswith('END'), said[-1500:]
    adb('pull', far + '/out', WORK + '/out', t=900); return [l.split('|') for l in said.splitlines() if l[:2] in ('W|', 'N|', 'P|')]

def picture(path):
    if path.endswith('.avif'):
        png = path[:-5] + '.png'
        if not os.path.exists(png): subprocess.run(['avifdec', path, png], check=True, stdout=subprocess.DEVNULL)
        path = png
    return Image.open(path).convert('RGB')

def light(im): return np.asarray(im.convert('YCbCr'), dtype=np.float32)
def alike(a, b):
    """SSIM of brightness in windows of 8 x 8, the whole and the worst of its places of 64 x 64; and that of the two colour parts together."""
    out = []; x, y = light(a), light(b)
    for k in range(3):
        p, q = x[..., k], y[..., k]; m, n = uniform_filter(p, 8), uniform_filter(q, 8)
        s = ((2 * m * n + 6.5025) * (2 * (uniform_filter(p * q, 8) - m * n) + 58.5225)) / ((m * m + n * n + 6.5025) * (uniform_filter(p * p, 8) - m * m + uniform_filter(q * q, 8) - n * n + 58.5225))
        out.append(s)
    l = out[0]; h, w = (l.shape[0] // 64) * 64, (l.shape[1] // 64) * 64
    tiles = l[:h, :w].reshape(h // 64, 64, w // 64, 64).mean((1, 3)); at = np.unravel_index(tiles.argmin(), tiles.shape)
    return float(l.mean()), float(np.percentile(tiles, 1)), float((out[1].mean() + out[2].mean()) / 2), (int(at[1]) * 64 + 32, int(at[0]) * 64 + 32)

def other(plain, result):
    """A second judge made for eyes, where this machine has it (100: the same; 90: not to be told apart; 70: good)."""
    try:
        r = subprocess.run(['ssimulacra2', plain, result], capture_output=True, text=True, timeout=120); return float(r.stdout.split()[-1])
    except (OSError, ValueError, IndexError, subprocess.TimeoutExpired): return None

FONT = ImageFont.load_default(size=22)
def sheet(name, side, at, results, zoom, to):
    """The same place out of every result, side by side: dot for dot, or each dot [zoom] times as large."""
    n = 500 // zoom; cells = [('plain', picture(f'{WORK}/out/{name}-{side}-plain.png'), 0)] + results; first = cells[0][1]
    x = min(max(0, at[0] - n // 2), max(0, first.width - n)); y = min(max(0, at[1] - n // 2), max(0, first.height - n)); rows = (len(cells) + 2) // 3
    o = Image.new('RGB', (3 * 500 + 20, rows * 536), (24, 24, 26)); d = ImageDraw.Draw(o)
    for k, (how, im, size) in enumerate(cells):
        cx, cy = (k % 3) * 510, (k // 3) * 536
        d.text((cx + 6, cy + 4), how + (f'  {size / 1000:.0f} kB' if size else ''), fill=(240, 240, 235), font=FONT); part = im.crop((x, y, x + n, y + n)); o.paste(part.resize((n * zoom, n * zoom), Image.NEAREST), (cx, cy + 32))
    o.save(to)

def measure():
    pages(WORK + '/in'); lines = weigh(WORK + '/in'); rows = []
    for f in sorted(glob.glob(WORK + '/out/*-2048-plain.png')): # AVIF as good as it gets, made on this machine: what the phone's own writer may leave on the table
        for q in (60, 70, 80):
            to = f.replace('plain.png', f'AVIF best {q}.avif'); subprocess.run(['avifenc', '-q', str(q), '-s', '6', f, to], check=True, stdout=subprocess.DEVNULL); w, h = Image.open(f).size
            lines.append(['W', os.path.basename(f)[:-len('-2048-plain.png')], '2048', f'AVIF best {q}', os.path.getsize(to), w, h, 0, 0, 0])
    for l in lines:
        if l[0] != 'W': print(' | '.join(l), flush=True); continue
        _, name, side, how, size, w, h, made, read, small = l; end = {'J': 'jpg', 'W': 'webp', 'A': 'avif'}[how[0]]
        path = f'{WORK}/out/{name}-{side}-{how}.{end}'; plain = f'{WORK}/out/{name}-{side}-plain.png'
        try: picture(path)
        except (subprocess.CalledProcessError, OSError): print('unreadable, as the phone wrote it |', name, '|', side, '|', how, '|', size, 'bytes', flush=True); continue # AVIF of a phone without a real encoder: said, and the rest goes on
        whole, worst, colour, at = alike(picture(plain), picture(path)); png = path + '.png'; picture(path).save(png, compress_level=1)
        rows.append({'name': name, 'side': int(side), 'how': how, 'bytes': int(size), 'w': int(w), 'h': int(h), 'made': float(made), 'read': float(read), 'small': float(small), 'ssim': whole, 'worst': worst, 'colour': colour, 'eye': other(plain, png), 'at': at}); os.remove(png)
    json.dump(rows, open(emu.OUT + 'photos.json', 'w'), indent=0); table(rows)
    for name in sorted({r['name'] for r in rows}):
        mine = [r for r in rows if r['name'] == name and r['side'] == 2048 and r['how'] in ('JPEG 82', 'WebP 75', 'WebP 80', 'WebP 85', 'AVIF best 70', 'WebP exact')]
        cells = [(r['how'], picture(f"{WORK}/out/{name}-2048-{r['how']}.{ {'J': 'jpg', 'W': 'webp', 'A': 'avif'}[r['how'][0]]}"), r['bytes']) for r in mine]
        at = next(r['at'] for r in mine if r['how'] == 'WebP 80'); first = Image.open(f'{WORK}/out/{name}-2048-plain.png'); middle = (first.width // 2, int(first.height * .42))
        sheet(name, 2048, at, cells, 1, f'{emu.OUT}side-{name}-worst.png'); sheet(name, 2048, at, cells, 3, f'{emu.OUT}side-{name}-worst-3x.png'); sheet(name, 2048, middle, cells, 1, f'{emu.OUT}side-{name}-middle.png')
    for name in sorted({r['name'] for r in rows}): # HD: the page before it is sent promises more, so it is looked at as well
        mine = [r for r in rows if r['name'] == name and r['side'] == 4096]; cells = [(r['how'], picture(f"{WORK}/out/{name}-4096-{r['how']}.{ {'J': 'jpg', 'W': 'webp'}[r['how'][0]]}"), r['bytes']) for r in mine]
        at = next(r['at'] for r in mine if r['how'] == 'WebP 90'); sheet(name, 4096, at, cells, 1, f'{emu.OUT}hd-{name}-worst.png'); sheet(name, 4096, at, cells, 3, f'{emu.OUT}hd-{name}-worst-3x.png')
    small = [(n, Image.open(f'{WORK}/out/{n}-2048-plain.png').convert('RGB')) for n in sorted({r['name'] for r in rows})]; o = Image.new('RGB', (6 * 250, 280 * ((len(small) + 5) // 6)), (24, 24, 26)); d = ImageDraw.Draw(o)
    for k, (n, im) in enumerate(small): im.thumbnail((240, 240)); o.paste(im, ((k % 6) * 250, (k // 6) * 280 + 30)); d.text(((k % 6) * 250 + 4, (k // 6) * 280 + 2), n, fill=(240, 240, 235), font=FONT)
    o.save(emu.OUT + 'photos-all.jpg', quality=85)

def table(rows):
    """One line for each kind of picture and each way: how much it weighs against JPEG as it is today, and how alike it stays."""
    kinds = sorted({r['name'].split('-')[0] for r in rows}); text = ['| size | kind | way | kB (middle) | against today | SSIM | worst place | colour | eye | made ms | opened ms | small ms |', '|---|---|---|---|---|---|---|---|---|---|---|---|']
    mid = lambda l: float(np.median(l))
    for side in (2048, 4096):
        for kind in kinds + ['all photos']:
            part = [r for r in rows if r['side'] == side and (r['name'].split('-')[0] == kind or kind == 'all photos' and not r['name'].startswith('screen'))]
            old = {r['name']: r['bytes'] for r in part if r['how'].startswith('JPEG')}
            for how in dict.fromkeys(r['how'] for r in part):
                p = [r for r in part if r['how'] == how]; eye = [r['eye'] for r in p if r['eye'] is not None]
                text.append(f"| {side} | {kind} | {how} | {mid([r['bytes'] for r in p]) / 1000:.0f} | {sum(r['bytes'] for r in p) / sum(old[r['name']] for r in p) * 100:.0f} % | {mid([r['ssim'] for r in p]):.4f} | {min(r['worst'] for r in p):.4f} | {mid([r['colour'] for r in p]):.4f} | {mid(eye) if eye else float('nan'):.1f} | {mid([r['made'] for r in p]):.0f} | {mid([r['read'] for r in p]):.0f} | {mid([r['small'] for r in p]):.0f} |")
    if all(r['eye'] is None for r in rows): text = ['| ' + ' | '.join(c for i, c in enumerate(l.strip('| ').split(' | ')) if i != 8) + ' |' if not l.startswith('|---') else l[4:] for l in text] # nobody measured it here: no empty column
    open(emu.OUT + 'photos.md', 'w').write('\n'.join(text) + '\n'); print('\n'.join(text), flush=True)

if __name__ == '__main__':
    os.makedirs(WORK + '/in', exist_ok=True); os.makedirs(emu.OUT, exist_ok=True); fetch(WORK + '/in') # before the phone is started: what cannot be had ends the run at once
    emu.start(memory=4096); sh('svc power stayon true; settings put system accelerometer_rotation 0; settings put global hide_error_dialogs 1; input keyevent 82'); emu.calm()
    try: measure()
    finally: emu.stop()
