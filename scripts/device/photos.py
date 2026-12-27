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

def known(far):
    """Waits until the phone has the picture [far] in its list: a window that is opened before stays empty."""
    name = far.split('/')[-1]; t = time.time(); there = lambda: name in sh('content query --uri content://media/external/images/media --projection _display_name', ok=False, t=120)
    while time.time() - t < 60:
        if api() >= 30: scan()
        else:
            for to in ('', ' -n com.android.providers.media/.MediaScannerReceiver'): sh(f"am broadcast{to} -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d 'file://{far.replace(' ', '%20')}'", ok=False)
        for _ in range(5):
            time.sleep(1)
            if there(): print('  ', name, 'is in the list of the phone after', round(time.time() - t), 's'); return
    raise AssertionError(f'the phone does not take {far} into its list')

def put(name):
    """Into the phone's pictures, as a camera or a screenshot would lie there."""
    os.makedirs(album.MADE, exist_ok=True); local = os.path.join(album.MADE, name); MADE[name]().save(local, quality=95); far = '/sdcard/Pictures/' + name
    sh('mkdir -p /sdcard/Pictures'); adb('push', local, far, t=120); sh(f"touch '{far}'", ok=False); known(far); time.sleep(1); return Image.open(local).convert('RGB')

def pick(name):
    """The newest one in the app's own gallery, or in Android's window (the versions before the gallery); there on old phones the file by its name."""
    end = time.time() + 25
    while time.time() < end:
        if find('Show my photos') or any(re.match(r'Photo, |(Photo|Media) taken', n[2] or '') for n in nodes()): return album.chosen()
        if find(name): tap(name); time.sleep(1); return e2e.maybe('Open', 2) or e2e.maybe('OPEN', 1) or e2e.maybe('Select', 1)
        time.sleep(1)
    shot('FAIL-pick'); raise AssertionError(f'{name}: not offered. There is: {words()}')

def like(path, plain):
    """How far the large picture on the screen is from what was sent, in shades out of 255."""
    s = Image.open(path).convert('RGB'); k = min(s.width / plain.width, s.height / plain.height); w, h = int(plain.width * k), int(plain.height * k); x, y = (s.width - w) // 2, (s.height - h) // 2
    small = lambda im: list(im.resize((16, 16), Image.BOX).crop((2, 3, 14, 13)).tobytes()) # without the edges, where the app has its own words
    a, b = small(s.crop((x, y, x + w, y + h))), small(plain); return sum(abs(p - q) for p, q in zip(a, b)) / len(a)

def drawn(path):
    """How uneven the middle of the large look is, in shades: next to nothing where the page stays blank."""
    s = Image.open(path).convert('L'); w, h = s.size; p = list(s.crop((int(w * .46), int(h * .35), int(w * .54), int(h * .65))).tobytes()); m = sum(p) / len(p); return (sum((x - m) ** 2 for x in p) / len(p)) ** .5

def apart(a, b):
    """How far two pictures are from each other, in shades out of 255, looked at in 24 x 48 places."""
    p, q = (list(im.resize((24, 48), Image.BOX).tobytes()) for im in (a, b)); return sum(abs(x - y) for x, y in zip(p, q)) / len(p)

def kept():
    """What the phone knows about its pictures: name, type and bytes."""
    return set(re.findall(r'_display_name=(.*?), mime_type=(.*?), _size=(\d+)', sh('content query --uri content://media/external/images/media --projection _display_name:mime_type:_size', ok=False)))

def newest():
    """Opens the newest picture of a chat: the lowest one. The list of the screen's parts does not go from top to bottom."""
    album.at(max((x for x in nodes() if x[2] == 'Photo'), key=lambda x: x[3][3]))

def same(pkg, file):
    """Whether what is installed as [pkg] is this very file. The number of a version does not tell: the newest build bears the number of the last release."""
    import hashlib
    at = next(l for l in sh(f'pm path {pkg}').splitlines() if l.endswith('base.apk')).removeprefix('package:').strip(); return sh(f"sha256sum '{at}'").split()[0] == hashlib.sha256(open(file, 'rb').read()).hexdigest()

def toold():
    import older
    old = os.path.join(older.FOLDER, 'app', 'app-x86_64.apk'); assert same(A, old), 'the first person does not have the older app'; assert not same(A, older.NEW), 'the older app is the newest one'; assert same(B, os.environ.get('SECOND', 'second/app-x86_64-debug.apk')), 'the second person does not have the newest app'
    print('   installed, compared by their content: A is the app of the older build, B the newest one')
    print('A is', re.findall(r'versionName=(\S+)', sh(f'dumpsys package {A}'))[:1], 'and B', re.findall(r'versionName=(\S+)', sh(f'dumpsys package {B}'))[:1], 'on Android', sh('getprop ro.build.version.sdk').strip()); bad = []
    for n, name in enumerate(MADE):
        plain = put(name); home(B); tap('Local User', exact=True); time.sleep(1.5); tap('Attach', exact=True); time.sleep(1.2); album.press('Gallery'); time.sleep(2); pick(name)
        see('Add words', 40); time.sleep(4); shot(f'old-{n}-0-before-it-goes'); print('  ', name, 'the button says:', [w for w in words() if w.startswith(('Standard', 'HD'))]); tap('Send', exact=True); time.sleep(6)
        home(A); tap('Contact', exact=True); time.sleep(12); shot(f'old-{n}-1-in-the-chat'); see('Photo', 40)
        newest(); time.sleep(5); far = like(large := shot(f'old-{n}-2-large'), plain); there = drawn(large)
        print('  ', name, 'in the older app, away from what was sent:', round(far, 1), '; unevenness in its middle:', round(there, 1)); far < 16 and there > 5 or bad.append(f'{name}: in the older app {far:.1f} shades away, unevenness {there:.1f}')
        lay = lambda: set(sh('find /sdcard/Download /sdcard/Documents /sdcard/Pictures /sdcard/DCIM -type f', ok=False).splitlines()); was, there = kept(), lay(); tap('More', exact=True); time.sleep(1); tap('Save to this phone'); time.sleep(4); shot(f'old-{n}-3-saving'); e2e.maybe('Save', 6) or e2e.maybe('SAVE', 3); time.sleep(5)
        new = sorted(lay() - there); print('  ', name, 'saved by the older app as', new, kept() - was)
        if len(new) != 1: bad.append(f'{name}: saved as {new}'); continue
        local = os.path.join(album.MADE, 'saved'); adb('pull', new[0], local); im = Image.open(local); k = min(1, max(2048 / max(plain.size), min(1080 / min(plain.size), 8192 / max(plain.size)))); want = tuple(int(x * k) for x in plain.size)
        print('  ', 'the saved file is', im.format, im.size, os.path.getsize(local), 'bytes; it should have', want, 'dots; away from what was sent:', off := round(apart(im.convert('RGB'), plain), 1))
        if new[0].endswith('.bin') or not new[0].endswith('.webp'): bad.append(f'{name}: saved under a name no other app knows: {new[0]}')
        if im.format != 'WEBP' or any(abs(x - y) > 2 for x, y in zip(im.size, want)) or off > 4: bad.append(f'{name}: the saved file is {im.format} {im.size}, {off} shades away')
        home(B); tap('Local User', exact=True); time.sleep(4); newest(); time.sleep(5); there = drawn(shot(f'old-{n}-4-in-the-new-app')); print('  ', name, 'in the newest app, unevenness in its middle:', round(there, 1)); there > 5 or bad.append(f'{name}: the newest app shows an empty page')
    assert not bad, bad

# ---- the app's own gallery and address book: STEPS="e2e:connect photos:gallery,people,copies"

def many(n=10_000):
    """[n] small pictures from three years, as a full phone has them: made here in forty kinds (one of them with 12 megapixels, the others small, or they would not fit), and unpacked there with their days."""
    import io, tarfile
    kinds = []
    for k in range(40):
        im = Image.new('RGB', (480, 360), ((k * 53) % 200 + 30, (k * 97) % 180 + 40, (k * 31) % 190 + 30)); d = ImageDraw.Draw(im); r = random.Random(k)
        for _ in range(14): x, y, s = r.randrange(480), r.randrange(360), r.randrange(30, 160); d.ellipse([x, y, x + s, y + s], fill=(r.randrange(256), r.randrange(256), r.randrange(256)))
        im = im.resize((4000, 3000)) if k == 0 else im; b = io.BytesIO(); im.save(b, 'JPEG', quality=60); kinds.append(b.getvalue())
    os.makedirs(album.MADE, exist_ok=True); pack = os.path.join(album.MADE, 'many.tar'); now = int(time.time())
    with tarfile.open(pack, 'w') as t:
        for i in range(n):
            x = tarfile.TarInfo(f'{"Camera" if i % 5 else "Holiday"}/P{i:05}.jpg'); x.size = len(kinds[i % 40]); x.mtime = now - 3600 - i * 9400; t.addfile(x, io.BytesIO(kinds[i % 40]))
    print('  ', n, 'pictures,', os.path.getsize(pack) // 1_000_000, 'MB'); adb('push', pack, '/data/local/tmp/many.tar', t=300); t0 = time.time()
    sh('mkdir -p /sdcard/DCIM && cd /sdcard/DCIM && tar -xf /data/local/tmp/many.tar; rm /data/local/tmp/many.tar', t=900); scan() if api() >= 30 else sh('for f in /sdcard/DCIM/*/P*.jpg; do am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://$f > /dev/null; done', t=900); end = time.time() + (900 if api() >= 30 else 120)
    while time.time() < end and (there := len(kept_names())) < n: print('  ', there, 'known to the phone', flush=True); time.sleep(10)
    print('  ', len(kept_names()), 'pictures lie there after', round(time.time() - t0), 's')
def api(): return int(sh('getprop ro.build.version.sdk'))
def kept_names(): return re.findall(r'_display_name=([^,\s]+)', sh('content query --uri content://media/external/images/media --projection _display_name', ok=False, t=120))
def scan(): sh('content call --uri content://media --method scan_volume --arg external_primary', ok=False, t=900)

def tiles():
    """The small pictures as they are read: row by row. The list of the screen's parts keeps no such order."""
    return sorted((n for n in nodes() if re.match(r'(Photo|Video, [\d:]+), ', n[2] or '')), key=lambda n: (n[3][1], n[3][0]))
def way(pkg, who):
    home(pkg); tap(who, exact=True); time.sleep(1.5); tap('Attach', exact=True); time.sleep(1.2); album.press('Gallery'); time.sleep(1.5)

def gallery():
    """Ten thousand pictures in the app people get (A): asked in our own words, there at once, smooth under the finger, and sent in the order they were touched. What is wrong is told at the end: one
    fault does not hide the ways behind it."""
    bad = []; level = api(); many(10_000 if level >= 30 else 150); way(A, 'Contact'); see('Show your photos here?'); shot('own-1-our-words'); tap('Show my photos', exact=True); time.sleep(2); shot('own-2-androids-question')
    assert e2e.maybe('Allow all', 6) or e2e.maybe('Allow', 3) or e2e.maybe('ALLOW', 3), words(); t = time.time()
    while not tiles(): assert time.time() - t < 20, words()
    print('   pictures are there after', round(time.time() - t, 1), 's (each look at the screen takes about one of them)'); time.sleep(3); shot('own-3-pictures')
    def missed(pkg, act):
        sh(f'dumpsys gfxinfo {pkg} reset'); t = time.time()
        for _ in range(6): # a slow virtual phone draws few frames: until there are enough of them
            act(); g = sh(f'dumpsys gfxinfo {pkg}'); n = int(re.search(r'Total frames rendered: (\d+)', g).group(1))
            if n >= 200: break
        n >= 100 or bad.append(f'only {n} frames in {pkg}'); print('  ', pkg, n, 'frames in', round(time.time() - t), 's;', '; '.join(re.findall(r'((?:Janky frames|50th percentile|90th percentile|Number Missed Vsync|Number Slow UI thread|Number Slow bitmap uploads|Number Slow issue draw commands): .*)', g)[:9]))
        return 100 * int(re.search(r'Janky frames: (\d+)', g).group(1)) / max(n, 1), n, re.search(r'50th percentile: (\S+)', g).group(1), re.search(r'95th percentile: (\S+)', g).group(1)
    def flung(): # not shorter: where a frame takes longer than the whole way, Android's tool lifts the finger without having moved it, and that is a touch
        for _ in range(8): emu.swipe(540, 1900, 540, 700, 280); time.sleep(.5)
        for _ in range(5): emu.swipe(540, 700, 540, 1900, 280); time.sleep(.5) # fewer than down: pulled at its top the page would close
    flung(); here = missed(A, flung); shot('own-4-after-flinging'); chosen = [w for w in words() if re.fullmatch(r'\d+ of 20', w)]; sh('am start -W -a android.settings.SETTINGS', t=60); time.sleep(3); flung(); own = missed('com.android.settings', flung)
    print('   chosen by flinging:', chosen); chosen and bad.append(f'flinging has chosen a picture: {chosen}'); print('   frames missed in the gallery', here, 'in the settings of Android', own); emu.back(); e2e.front(A); time.sleep(2)
    if not tiles(): way(A, 'Contact')
    way(A, 'Contact'); time.sleep(2); was, top = tiles()[0][2:4]; w, h = map(int, sh('wm size').split()[-1].split('x')); dp = int(sh('wm density').split()[-1]) / 160
    # The knot goes 1.4 seconds after the pictures stand still, and whoever reads the screen waits for that: it is taken where it is drawn, 22 from the edge and 40 below the upper end of the pictures.
    x, y = int(w - 22 * dp), int(top[1] - 6 * dp + 40 * dp); sh(f'input swipe {w // 2} {int(h * .8)} {w // 2} {int(h * .5)} 150; input swipe {x} {y} {x} {int(h * .8)} 2500 & sleep 2.2; screencap -p /data/local/tmp/knot.png; wait'); adb('pull', '/data/local/tmp/knot.png', emu.OUT + 'own-5-the-knot.png'); time.sleep(2); shot('own-6-far-down'); far = tiles()[0][2]; print('   the knot was drawn from', was, 'to', far); (re.search(r'\b20\d\d\b', far) if level >= 30 else far != was) or bad.append(f'the knot was drawn down, and it stands at {far}: not in another year') # ten thousand reach back three years
    way(A, 'Contact'); time.sleep(2); tap('All photos and videos'); time.sleep(2); shot('own-7-albums'); tap('Holiday'); time.sleep(3); shot('own-8-one-album')
    for k in (4, 0, 2): t = tiles()[k]; print('   touched:', t[2:4]); album.at(t)
    see('3 of 20'); time.sleep(1); shot('own-9-chosen'); b = tiles()[1][3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2; sh(f'input swipe {x} {y} {x} {y} 900'); time.sleep(3); shot('own-10-large'); see('Choose this one'); emu.back(); time.sleep(1)
    see('3 of 20'); tap('Next', exact=True); see('1 of 3', 20); time.sleep(4); shot('own-11-send-page'); tap('Send', exact=True); time.sleep(8); shot('own-12-sent')
    way(A, 'Contact'); time.sleep(2); new = '/sdcard/DCIM/Camera/new.png'; local = os.path.join(album.MADE, 'new.png'); Image.new('RGB', (900, 900), (250, 0, 250)).save(local); adb('push', local, new); known(new); time.sleep(3); p = Image.open(shot('own-13-a-new-one')).convert('RGB')
    any(p.getpixel(((n[3][0] + n[3][2]) // 2, (n[3][1] + n[3][3]) // 2))[1] < 60 for n in tiles()[:3]) or bad.append('the picture taken a moment ago is not among the first three')
    if level >= 34:
        for r in ('READ_MEDIA_IMAGES', 'READ_MEDIA_VIDEO'): sh(f'pm revoke {A} android.permission.{r}')
        sh(f'pm grant {A} android.permission.READ_MEDIA_VISUAL_USER_SELECTED'); time.sleep(1); way(A, 'Contact'); see('You let the app see some photos only.'); shot('own-14-only-some'); tap('Choose more', exact=True); time.sleep(3); shot('own-15-androids-choice')
        if e2e.maybe('Allow limited access', 5): # two of ten thousand
            end = time.time() + 30
            while len(theirs := sorted((n for n in nodes() if re.match(r'(Photo|Media) taken', n[2] or '')), key=lambda n: (n[3][1], n[3][0]))) < 3 and time.time() < end: time.sleep(1)
            for n in theirs[:2]: album.at(n)
            time.sleep(1); shot('own-15-two-of-them'); done = [n for n in nodes() if (n[1] or '').startswith(('Allow', 'Add', 'Done'))]; print('   Android offers', [n[1] for n in done]); done and album.at(done[-1]); time.sleep(4); shot('own-15-only-these-two')
            len(tiles()) == 2 or bad.append(f'two pictures were allowed, and {len(tiles())} are seen')
        else: bad.append('Android offers no choice of some pictures'); emu.back()
    way(B, 'Local User'); see('Show your photos here?'); tap('Show my photos', exact=True); time.sleep(2); assert e2e.maybe('Don’t allow', 5) or e2e.maybe('Deny', 2) or e2e.maybe('DENY', 2), words(); time.sleep(3); shot('own-16-refused-androids-window')
    if level < 30 and find('No items'): # the window for documents, which older phones have in place of one for pictures: are they in its places?
        e2e.maybe('Show roots', 3); time.sleep(2); shot('own-17-its-places'); print('   its places:', words()[:20]); e2e.maybe('Images', 4); time.sleep(4); shot('own-18-its-pictures'); print('   in them:', words()[:12])
    assert not find('Show your photos here?') and not tiles(), words(); emu.back(); time.sleep(1); worst = max(0, here[0] - own[0]); worst <= 10 or bad.append(f'{worst:.1f} points more frames missed than in a list of Android itself'); assert not bad, bad

def people():
    """A number from the phone's address book, chosen in the app."""
    for i, (name, numbers) in enumerate({'Guest': ['+1 555 0100', '+1 555 0102'], 'Host': ['+1 555 0144'], 'Player': ['+1 555 0177']}.items()):
        sh('content insert --uri content://com.android.contacts/raw_contacts ' + ('--bind account_type:n: --bind account_name:n:' if api() >= 30 else '--bind starred:i:0')); own = max(map(int, re.findall(r' _id=(\d+)', sh('content query --uri content://com.android.contacts/raw_contacts --projection _id'))))
        sh(f"content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:{own} --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:'{name}'")
        for x in numbers: sh(f"content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:{own} --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:'{x}' --bind data2:i:2")
    home(A); tap('Contact', exact=True); time.sleep(1.5); tap('Attach', exact=True); time.sleep(1.2); album.press('Contact'); time.sleep(1.5); tap('From your address book'); see('Show your address book here?'); shot('book-1-our-words')
    tap('Show my address book', exact=True); time.sleep(2); shot('book-2-androids-question'); assert e2e.maybe('Allow', 5) or e2e.maybe('ALLOW', 3), words(); see('Your address book'); see('Player'); shot('book-3-list')
    tap('Guest', exact=True); time.sleep(1); shot('book-4-two-numbers'); tap('+1 555 0102'); see('Check before sending'); see('+1 555 0102'); shot('book-5-check'); tap('Send'); time.sleep(4); shot('book-6-sent')

def copies():
    """What arrives is laid into the phone's gallery, once it is switched on."""
    e2e.myself(A); album.press('Settings'); time.sleep(1); album.press('Storage and data'); time.sleep(1.2); album.reach("Save to the phone's gallery"); shot('copies-1-off'); tap("Save to the phone's gallery", exact=True); time.sleep(1.5); e2e.maybe('Allow', 3) or e2e.maybe('ALLOW', 2); time.sleep(1); shot('copies-2-on')
    was = kept(); put('Photo one.jpg'); mine = kept() - was; way(B, 'Local User'); pick('Photo one.jpg'); see('Add words', 40); time.sleep(2); tap('Send', exact=True); time.sleep(5); home(A); end = time.time() + 60
    while time.time() < end and not (new := kept() - was - mine): time.sleep(2)
    print('   laid there:', new, '|', sh("ls -l /sdcard/Pictures/*/", ok=False).splitlines()[-3:]); assert len(new) == 1 and 'webp' in next(iter(new))[1].lower(), new
    home(A); tap('Contact', exact=True); time.sleep(4); newest(); time.sleep(3); tap('More', exact=True); time.sleep(1); shot('copies-3-large-menu'); tap('Reply', exact=True); time.sleep(3); shot('copies-4-reply')

def huge():
    """A picture of 100 megapixels, as the newest phones take them: it goes, and nothing runs out of memory."""
    im = _photo().resize((12240, 8160)); os.makedirs(album.MADE, exist_ok=True); local = os.path.join(album.MADE, 'huge.jpg'); im.save(local, quality=88); print('  ', os.path.getsize(local) // 1_000_000, 'MB'); adb('push', local, '/sdcard/Pictures/huge.jpg', t=300); known('/sdcard/Pictures/huge.jpg')
    # The step before this one leaves the app two pictures only, and the newest of those went instead of this one, unnoticed: now it may see all, and its sun is looked for.
    if api() >= 33: [sh(f'pm grant {A} android.permission.{r}', ok=False) for r in ('READ_MEDIA_IMAGES', 'READ_MEDIA_VIDEO')]; time.sleep(1)
    def sun(p, box=None): n = sum(c for c, q in Image.open(p).convert('RGB').crop(box or (0, 0, 9999, 9999)).getcolors(1 << 24) if all(abs(u - v) < 16 for u, v in zip(q, (245, 231, 194)))); print('   dots of its sun:', n); assert n > 800, 'another picture went'
    way(A, 'Contact'); album.chosen(); see('Add words', 60); time.sleep(5); sun(shot('huge-1-before-it-goes')); print('   the button says', [w for w in words() if w.startswith(('Standard', 'HD'))]); t = time.time(); tap('Send', exact=True); time.sleep(3)
    home(B); tap('Local User', exact=True); see('Photo', 90); print('   it has arrived', round(time.time() - t), 's after the touch'); time.sleep(4); last = max((n[3] for n in nodes() if n[2] == 'Photo' and n[3][3] - n[3][1] > 150), key=lambda b: b[3]); sun(shot('huge-2-arrived'), last)
