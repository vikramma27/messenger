"""The big movements of a chat, filmed on the virtual phone while they really run: STEPS="e2e:connect chatmedia:film,cost".
The tests look at single moments with a clock that stands still; here the clock runs. Every film lands in OUT as sheets of small pictures,
25 a second at most. This phone draws without a graphics chip: it shows that things move and where, not how smoothly a real one shows them.
(The word "media" in the name makes the workflow install ffmpeg.)"""
import os, re, subprocess, time
import emu, e2e
from emu import adb, sh, tap, see, find, shot, write

A, B = e2e.A, e2e.B
def middle(t):
    b = see(t)[3]; return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
def filmed(name, act, seconds=4, wide=216):
    """Films [act] and lays the pictures, each [wide] points wide, side by side."""
    p = subprocess.Popen([emu.SDK + 'platform-tools/adb' + emu.EXE, '-s', emu.SERIAL, 'shell', f'screenrecord --time-limit {seconds + 2} --bit-rate 12000000 /sdcard/film.mp4'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, **emu.QUIET)
    time.sleep(1.5); sh(f'dumpsys gfxinfo {A} reset', ok=False); act(); p.wait(timeout=60); time.sleep(1)
    g = sh(f'dumpsys gfxinfo {A}', ok=False); told = [re.search(k + r': (\S+)', g) for k in ('Total frames rendered', 'Janky frames', '50th percentile', '90th percentile', '99th percentile')]
    print('  ', name, 'frames, missed, half, most and nearly all of them within:', *[t.group(1) if t else '?' for t in told], flush=True)
    mp4 = f'{emu.OUT}film-{name}.mp4'; adb('pull', '/sdcard/film.mp4', mp4)
    # only where something changes: the still parts before and after say nothing
    r = subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', mp4, '-vf', 'fps=25,mpdecimate,setpts=N/25/TB,scale={wide}:-1,tile={1728 // wide}x{4 if wide < 400 else 2}:padding=4:color=magenta', '-fps_mode', 'passthrough', f'{emu.OUT}film-{name}-%d.png'], capture_output=True, text=True)
    made = [f for f in os.listdir(emu.OUT) if f.startswith(f'film-{name}-')]
    assert made, f'no pictures of {name}: {r.stderr[-300:]}'
    print('  ', name, len(made), 'sheets', flush=True)

def film():
    e2e.say(B, 'Local User', 'Are you coming on Saturday?')
    e2e.home(A); tap('Contact', exact=True); time.sleep(2)
    write('Message', 'Yes, I take the early train'); x, y = middle('Send'); filmed('send', lambda: sh(f'input tap {x} {y}'), wide=432) # large: every letter must be clear in the air
    write('Message', 'And I bring the lamp'); e2e.hide(); x, y = middle('Send'); sh(f'input tap {x} {y}'); time.sleep(3)
    a, b = middle('early train')
    filmed('hold', lambda: sh(f'input swipe {a} {b} {a} {b} 900'))
    assert find('More reactions'), 'the message is not held'; shot('film-held')
    hx, hy = middle('\u2764'); filmed('heart', lambda: sh(f'input tap {hx} {hy}'))
    a, b = middle('bring the lamp')
    sh(f'input swipe {a} {b} {a} {b} 900'); time.sleep(1.5); tap('Delete', exact=True); time.sleep(1.5); shot('film-ask')
    every = find('Delete for everybody') or find('for everybody'); assert every, emu.words(); r = every[3]
    filmed('delete', lambda: sh(f'input tap {(r[0] + r[2]) // 2} {(r[1] + r[3]) // 2}'))
    see('Message deleted', 20); shot('film-after')

def times(name, act, wait=2.0):
    """Runs [act] without a film and tells for every frame what the app itself had to do (its main thread, from the touch to the finished list of
    what is to be drawn) and what the drawing took. Here the drawing is done by the processor in place of a graphics chip; the first number is the
    one that says something about a real phone. A frame has 16.7 ms."""
    sh(f'dumpsys gfxinfo {A} reset', ok=False); act(); time.sleep(wait)
    own, drawn, head = [], [], None
    for l in sh(f'dumpsys gfxinfo {A} framestats', ok=False).splitlines():
        c = l.strip().rstrip(',').split(',')
        if c[0] == 'Flags': head = {k: i for i, k in enumerate(c)}
        elif head and len(c) == len(head) and c[0].isdigit():
            t = lambda k: int(c[head[k]])
            if 0 < t('HandleInputStart') < t('SyncQueued') and t('FrameCompleted') < 9e18: own.append((t('SyncQueued') - t('HandleInputStart')) / 1e6); drawn.append((t('FrameCompleted') - t('SyncStart')) / 1e6)
    if not own: print('  ', name, 'no frames were told', flush=True); return
    def at(l, q): return sorted(l)[min(len(l) - 1, int(len(l) * q))]
    print(f'   {name}: {len(own)} frames; own work half {at(own, .5):.1f}, most (90 %) {at(own, .9):.1f}, longest {max(own):.1f} ms; drawing without a chip half {at(drawn, .5):.0f}, most {at(drawn, .9):.0f} ms', flush=True)

def cost():
    e2e.home(A); tap('Contact', exact=True); time.sleep(2)
    for k in range(4):
        write('Message', f'Number {k + 1} of the short ones'); e2e.hide(); x, y = middle('Send')
        times(f'send {k + 1}', lambda: sh(f'input tap {x} {y}')); see(f'Number {k + 1} of', 20)
    for k in range(3):
        a, b = middle('Number 2 of'); times(f'hold {k + 1}', lambda: sh(f'input swipe {a} {b} {a} {b} 900')); assert find('More reactions'), 'the message is not held'
        hx, hy = middle(['\u2764', '\U0001f602', '\U0001f44d'][k]); times(f'reaction {k + 1}', lambda: sh(f'input tap {hx} {hy}'))
    for k in (4, 3):
        a, b = middle(f'Number {k} of'); sh(f'input swipe {a} {b} {a} {b} 900'); time.sleep(1.5); tap('Delete', exact=True); time.sleep(1.5)
        r = (find('Delete for everybody') or find('for everybody'))[3]; times(f'delete {k}', lambda: sh(f'input tap {(r[0] + r[2]) // 2} {(r[1] + r[3]) // 2}'))
    def flings():
        for _ in range(4): emu.swipe(540, 700, 540, 1900, 120); time.sleep(.4); emu.swipe(540, 1900, 540, 700, 120); time.sleep(.4)
    times('to compare: flings in this chat', flings)

def shares(times=30):
    """Texts shared from another app one after the other, as fast as measure:scroll once did it when two of nine never went out (run 51930244022).
    Every tap tells what it was aimed at, and a text that is not in the chat afterwards tells what is there instead."""
    lost = []
    def aim(t):
        seen = [n for n in emu.nodes() if t in (n[1], n[2])]
        end = time.time() + 25
        while not seen and time.time() < end: time.sleep(.4); seen = [n for n in emu.nodes() if t in (n[1], n[2])]
        assert seen, f'not on screen: {t}. There is: {emu.words()}'
        b = seen[-1][3]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(.5)
        return f'{t} at {b}{"" if seen[-1][5] else " OFF"}' + (f' of {[n[3] for n in seen]}' if len(seen) > 1 else '')
    for k in range(1, times + 1):
        said = f'Number {k}. ' + 'We meet at the station and walk to the garden from there. ' * 6; t0 = time.time()
        out = sh(f"am start -n {A}{e2e.MAIN} -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{said}'").replace('\n', ' ')
        see('Send to', 30); t1 = time.time(); one = aim('Contact'); time.sleep(.6); chosen = [w[:40] for w in emu.words()]; two = aim('Send'); t2 = time.time(); time.sleep(2.5)
        there = any(f'Number {k}. ' in (w or '') for w in emu.words())
        print(f'   {k}: page after {t1 - t0:.1f} s, sent after {t2 - t0:.1f} s; {one}; {"chosen" if "Chosen" in chosen else "NOT CHOSEN"}; {two}; {"in the chat" if there else "NOT IN THE CHAT"}', flush=True)
        if not there:
            shot(f'share-{k}'); print('      there is:', [w[:50] for w in emu.words()], '| before Send:', chosen, '|', out[-160:], flush=True); time.sleep(6)
            late = any(f'Number {k}. ' in (w or '') for w in emu.words()); print('      six seconds later:', 'in the chat' if late else 'still not', flush=True)
            if not late: lost.append(k)
    assert not lost, f'never sent: {lost}'
