"""Stickers on a virtual phone: STEPS="e2e:connect stickers:ours,free,hint,made,file,keep,smooth". One of each kind goes out, and what the other person's
app shows of it is looked at; smooth counts the frames of the full shelf. This phone draws without a graphics chip, so it is far slower than a weak real one."""
import os, re, struct, time, zipfile, zlib
import emu, e2e
from emu import adb, sh, tap, see, find, shot, write, words, nodes, back
A, B = e2e.A, e2e.B
PACK = '/sdcard/Download/tea.wastickers'


def edge(): print('   the zone of Android\'s own swipes:', [x.strip()[:200] for x in sh('dumpsys window', ok=False).splitlines() if 'andatoryGest' in x or 'mandatorySystemGest' in x][:6], [x.strip() for x in sh('cmd overlay list', ok=False).splitlines() if 'navbar' in x and '[x]' in x], flush=True)
def shelf():
    e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.hide(); tap('Attach', exact=True); time.sleep(1.2); tap('Sticker', exact=True); see('Draw one'); see('Yes and no', 30); time.sleep(1.5)
def size(): return tuple(map(int, sh('wm size').split()[-1].split('x')))
def drag(x1, y1, x2, y2, ms=250): sh(f'input swipe {int(x1)} {int(y1)} {int(x2)} {int(y2)} {ms}')
def touch(b): sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(.5)
def whole():
    """The stickers that lie in the shelf in their full height: those of the chat stand above it."""
    n = nodes(); top = next((x[3][3] for x in n if x[0] == 'Stickers'), 0); end = next((x[3][1] for x in n if x[0] == 'Search stickers'), size()[1])
    return [x for x in n if (x[0] + ': ').startswith('Sticker: ') and x[3][1] >= top and x[3][3] <= end and (x[3][3] - x[3][1]) > .9 * (x[3][2] - x[3][0])]
def sign(name):
    """The sign of a pack in the row below, which is longer than the screen."""
    w, h = size()
    for k in range(16):
        n = [x for x in nodes() if x[2] == name and x[3][1] > h * .8]
        if n: return touch(n[-1][3])
        b = see('Search stickers')[3]; y = (b[1] + b[3]) / 2 if k % 2 == 0 else b[1] + 12; drag(w * .8, y, w * .25, y, 1400); time.sleep(.8) # slowly: of a quick one this phone gives the app two or three places only
        if k < 3: shot(f'st-row-{k}')
        print('   the row', k, [(x[2] or x[1], x[3]) for x in nodes() if (x[2] or x[1]) and x[3][1] > h * .5][:16], 'at', int(y), flush=True)
    raise AssertionError(f'no sign {name} in the row')
def choose(n=0): x = whole()[n]; touch(x[3]); return x[0]
def sent(says, name):
    """It stands in the chat of both as a sticker, with its meaning for a screen reader."""
    time.sleep(3); back(); time.sleep(1); see('You: ' + says, 30); shot(f'st-{name}-a'); e2e.home(B); tap('Local User', exact=True); see('Local User: ' + says, 60); time.sleep(1.5); shot(f'st-{name}-b')
def pull(up=True):
    w, h = size(); drag(w / 2, h * (.85 if up else .66), w / 2, h * (.66 if up else .85), 200)

def ours():
    shelf(); shot('st-shelf'); sign('Laughing'); time.sleep(2); shot('st-laughing'); sent(choose(1), 'ours')
def search():
    shelf(); tap('Search stickers', exact=True); time.sleep(1.5); write('A word or an emoji', 'saapadu'); time.sleep(2); shot('st-search'); sent(choose(), 'search')
def free():
    edge(); shelf(); sign('Fluent Emoji'); time.sleep(2); see('Free pictures by Microsoft'); shot('st-free'); sent(choose(2), 'free')
def hint():
    e2e.home(A); tap('Contact', exact=True); time.sleep(1); write('Message', 'ok'); b = see('No stickers while writing', 15)[3]; time.sleep(1); shot('st-hint')
    x = next(x for x in nodes() if x[0].startswith('Sticker: ') and abs((x[3][1] + x[3][3]) - (b[1] + b[3])) < 60); touch(x[3]); sent(x[0], 'hint')
def made():
    """Draw one stays the first of all."""
    shelf(); tap('Draw one'); time.sleep(1.5); b = see('Drawing sheet')[3]; w = b[2] - b[0]; drag(b[0] + w / 4, b[1] + w / 2, b[2] - w / 4, b[1] + w / 3, 400); drag(b[0] + w / 3, b[3] - w / 4, b[2] - w / 3, b[3] - w / 4, 400); shot('st-drawing')
    tap('Send as sticker'); time.sleep(4); shot('st-made-a')
def _png(rgb, side=160):
    row = lambda y: b'\0' + b''.join(bytes(rgb) + (b'\xff' if (x - side / 2) ** 2 + (y - side / 2) ** 2 < (side * .45) ** 2 else b'\0') for x in range(side))
    all = b''.join(row(y) for y in range(side))
    part = lambda k, d: struct.pack('>I', len(d)) + k + d + struct.pack('>I', zlib.crc32(k + d))
    return b'\x89PNG\r\n\x1a\n' + part(b'IHDR', struct.pack('>IIBBBBB', side, side, 8, 6, 0, 0, 0)) + part(b'IDAT', zlib.compress(all)) + part(b'IEND', b'')
def file():
    """A sticker file from the phone's downloads, the way over the page Bring in stickers."""
    f = os.path.join(emu.OUT, 'tea.wastickers')
    with zipfile.ZipFile(f, 'w') as z: z.writestr('title.txt', 'Tea time'); z.writestr('author.txt', 'Guest'); z.writestr('1.png', _png((200, 60, 60))); z.writestr('2.png', _png((40, 120, 180))); z.writestr('3.webp', b'broken')
    adb('push', f, PACK); sh(f'am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://{PACK}', ok=False)
    shelf(); tap('Bring in stickers', exact=True); see('A sticker file'); time.sleep(1); shot('st-bring'); tap('A sticker file'); time.sleep(4); shot('st-android')
    if not find('tea.wastickers'): tap('Show roots') if find('Show roots') else None; time.sleep(1.5); tap('Downloads'); time.sleep(2)
    tap('tea.wastickers'); see('Tea time', 30); see('1 file could not be read'); time.sleep(1); shot('st-found'); tap('Keep 2 stickers'); time.sleep(1); shot('st-kept'); time.sleep(3); shelf(); sign('Tea time'); time.sleep(2); shot('st-tea'); x = whole()[0]; touch(x[3]); time.sleep(4); back(); shot('st-tea-a')
def keep():
    """What came from the other one is held for long: kept, and its whole pack shown."""
    e2e.home(B); tap('Local User', exact=True); time.sleep(1.5); x = [n for n in nodes() if n[0].startswith('Sticker: ')][-1][3]; m = (x[0] + x[2]) / 2, (x[1] + x[3]) / 2; drag(*m, *m, 900); time.sleep(1.5); see('Keep this sticker'); shot('st-held')
    tap('See the whole pack'); time.sleep(2); see('Search stickers'); shot('st-pack')

def _frames(name, act):
    sh(f'dumpsys gfxinfo {A} reset', ok=False); t = time.time(); act(); t = time.time() - t; own = []; head = None
    g = sh(f'dumpsys gfxinfo {A} framestats', ok=False); n = re.search(r'Total frames rendered: (\d+)', g)
    for l in g.splitlines():
        c = l.strip().rstrip(',').split(',')
        if c[0] == 'Flags': head = {k: i for i, k in enumerate(c)}
        elif head and len(c) == len(head) and c[0].isdigit():
            v = lambda k: int(c[head[k]])
            if 0 < v('HandleInputStart') < v('SyncQueued') and v('FrameCompleted') < 9e18: own.append((v('SyncQueued') - v('HandleInputStart')) / 1e6)
    own.sort(); at = lambda q: own[min(len(own) - 1, int(len(own) * q))] if own else -1
    print(f'   {name}: {int(n.group(1)) if n else 0} frames in {t:.1f} s; own work half {at(.5):.1f}, most (90 %) {at(.9):.1f}, longest {own[-1] if own else -1:.1f} ms (a frame has 16.7)', flush=True)
    return at(.5), at(.9), int(n.group(1)) if n else 0
def smooth():
    e2e.home(B); time.sleep(12); shelf(); # the other person's app lies on the same phone: while its shelf is open, the sign "choosing a sticker" moves here
    sign('Laughing'); time.sleep(5)
    _frames('the full shelf at rest, two of them move', lambda: time.sleep(6))
    def run():
        for up in (True, True, True, False, True, True): pull(up); time.sleep(.5)
    half, most, _ = _frames('the shelf pulled through', run); shot('st-pulled')
    assert half < 16.7, f'the own work of a frame takes {half:.1f} ms'
    names = ('animator_duration_scale', 'transition_animation_scale', 'window_animation_scale'); was = {n: sh(f'settings get global {n}', ok=False).strip() for n in names}
    for n in names: sh(f'settings put global {n} 0')
    try:
        sh('input keyevent 3'); time.sleep(3); shelf(); sign('Laughing'); time.sleep(4) # the app reads the switch when it comes back
        n = _frames('with reduced motion', lambda: time.sleep(5))[2]; shot('st-calm'); assert n < 15, f'{n} pictures while all should stand still'
    finally:
        for n, v in was.items(): sh(f'settings delete global {n}' if v in ('', 'null') else f'settings put global {n} {v}')
