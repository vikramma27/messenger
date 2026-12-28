"""Stickers on a virtual phone: STEPS="e2e:connect stickers:ours,free,hint,made,file,keep,smooth". One of each kind goes out, and what the other person's
app shows of it is looked at; smooth counts the frames of the full shelf. This phone draws without a graphics chip, so it is far slower than a weak real one."""
import io, os, re, struct, time, zipfile, zlib
import emu, e2e
from emu import adb, sh, tap, see, find, shot, write, words, nodes, back
A, B = e2e.A, e2e.B
PACK = '/sdcard/Download/tea.wastickers'


def shelf():
    e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.hide(); tap('Attach', exact=True); time.sleep(1.2); tap('Sticker', exact=True); see('Draw one'); see('Yes and no', 30); time.sleep(1.5)
def sent(says, name):
    """It stands in the chat of both, and moves or lies there as a sticker."""
    time.sleep(3); back(); time.sleep(1); see(says, 30); shot(f'st-{name}-a'); e2e.home(B); tap('Local User', exact=True); see(says, 60); time.sleep(1.5); shot(f'st-{name}-b')
def pull(up=True):
    """Moves the shelf by hand."""
    h = emu.high(); w = emu.wide(); a, b = (int(h * .84), int(h * .68)) if up else (int(h * .68), int(h * .84)); emu.swipe(w // 2, a, w // 2, b, 200)

def ours():
    shelf(); shot('st-shelf'); tap('Laughing', exact=True); time.sleep(2); shot('st-laughing'); says = next(x[0] for x in nodes() if x[0].startswith('Sticker: ')); tap(says, exact=True); sent(says, 'ours')
def search():
    shelf(); tap('Search stickers', exact=True); time.sleep(1.5); write('A word or an emoji', 'saapadu'); time.sleep(2); shot('st-search'); says = next(x[0] for x in nodes() if x[0].startswith('Sticker: ')); tap(says, exact=True); sent(says, 'search')
def free():
    shelf(); tap('Fluent Emoji', exact=True) if find('Fluent Emoji', exact=True) else None
    for _ in range(14):
        if find('Fluent Emoji', exact=True): break
        b = see('Search stickers')[3]; y = (b[1] + b[3]) // 2; emu.swipe(int(emu.wide() * .8), y, int(emu.wide() * .25), y, 250); time.sleep(.6)
    tap('Fluent Emoji', exact=True); time.sleep(2); shot('st-free'); see('Free pictures by Microsoft'); all = [x[0] for x in nodes() if x[0].startswith('Sticker: ')]; tap(all[-1], exact=True); sent(all[-1], 'free')
def hint():
    e2e.home(A); tap('Contact', exact=True); time.sleep(1); write('Message', 'ok'); see('No stickers while writing', 15); time.sleep(1); shot('st-hint'); says = next(x[0] for x in nodes() if x[0].startswith('Sticker: ')); tap(says, exact=True); sent(says, 'hint')
def made():
    """Draw one stays the first of all."""
    shelf(); tap('Draw one'); time.sleep(1.5); b = see('Drawing sheet')[3]; w = b[2] - b[0]; emu.swipe(b[0] + w // 4, b[1] + w // 2, b[2] - w // 4, b[1] + w // 3, 400); emu.swipe(b[0] + w // 3, b[3] - w // 4, b[2] - w // 3, b[3] - w // 4, 400); shot('st-drawing')
    tap('Send as sticker'); time.sleep(4); shot('st-made-a')
def _png(rgb, side=160):
    row = lambda y: b'\0' + b''.join(bytes(rgb) + (b'\xff' if (x - side / 2) ** 2 + (y - side / 2) ** 2 < (side * .45) ** 2 else b'\0') for x in range(side))
    part = lambda k, d: struct.pack('>I', len(d)) + k + d + struct.pack('>I', zlib.crc32(k + d))
    return b'\x89PNG\r\n\x1a\n' + part(b'IHDR', struct.pack('>IIBBBBB', side, side, 8, 6, 0, 0, 0)) + part(b'IDAT', zlib.compress(b''.join(row(y) for y in range(side)))) + part(b'IEND', b'')
def file():
    """A sticker file from the phone's downloads, the way over the page Bring in stickers."""
    f = os.path.join(emu.OUT, 'tea.wastickers')
    with zipfile.ZipFile(f, 'w') as z: z.writestr('title.txt', 'Tea time'); z.writestr('author.txt', 'Guest'); z.writestr('1.png', _png((200, 60, 60))); z.writestr('2.png', _png((40, 120, 180))); z.writestr('3.webp', b'broken')
    adb('push', f, PACK); sh(f'am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://{PACK}', ok=False)
    shelf(); tap('Bring in stickers', exact=True); see('A sticker file'); time.sleep(1); shot('st-bring'); tap('A sticker file'); time.sleep(4); shot('st-android')
    if not find('tea.wastickers'): tap('Show roots') if find('Show roots') else None; time.sleep(1.5); tap('Downloads'); time.sleep(2)
    tap('tea.wastickers'); see('Tea time', 30); see('1 file could not be read'); time.sleep(1); shot('st-found'); tap('Keep 2 stickers'); see('beside the emoji now', 20); shot('st-kept')
def keep():
    """What came from the other one is held for long: kept, and its whole pack shown."""
    e2e.home(B); tap('Local User', exact=True); time.sleep(1.5); x = [n for n in nodes() if n[0].startswith('Sticker: ')][-1][3]; emu.swipe((x[0] + x[2]) // 2, (x[1] + x[3]) // 2, (x[0] + x[2]) // 2, (x[1] + x[3]) // 2, 900); time.sleep(1.5); see('Keep this sticker'); shot('st-held')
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
    return at(.5), at(.9)
def smooth():
    shelf(); tap('Laughing', exact=True); time.sleep(5)
    _frames('the full shelf at rest, two of them move', lambda: time.sleep(6))
    def run():
        for up in (True, True, True, False, True, True): pull(up); time.sleep(.5)
    half, most = _frames('the shelf pulled through', run); shot('st-pulled')
    assert half < 16.7, f'the own work of a frame takes {half:.1f} ms'
    names = ('animator_duration_scale', 'transition_animation_scale', 'window_animation_scale'); was = {n: sh(f'settings get global {n}', ok=False).strip() for n in names}
    for n in names: sh(f'settings put global {n} 0')
    try: e2e.home(A); shelf(); tap('Laughing', exact=True); time.sleep(3); _frames('with reduced motion', lambda: time.sleep(5)); shot('st-calm')
    finally:
        for n, v in was.items(): sh(f'settings delete global {n}' if v in ('', 'null') else f'settings put global {n} {v}')
