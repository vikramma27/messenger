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
    r = subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', mp4, '-vf', f'fps=25,mpdecimate,setpts=N/25/TB,scale={wide}:-1,tile={1728 // wide}x{4 if wide < 400 else 2}:padding=4:color=magenta', '-fps_mode', 'passthrough', f'{emu.OUT}film-{name}-%d.png'], capture_output=True, text=True)
    made = [f for f in os.listdir(emu.OUT) if f.startswith(f'film-{name}-')]
    assert made, f'no pictures of {name}: {r.stderr[-300:]}'
    print('  ', name, len(made), 'sheets', flush=True)

def film():
    e2e.say(B, 'Local User', 'Are you coming on Saturday?')
    e2e.home(A); tap('Contact', exact=True); time.sleep(2)
    write('Message', 'Good morning'); tap('Send', exact=True); time.sleep(6) # the very first flight stops this phone for seconds, and the film would end before it
    write('Message', 'Yes, I take the early train'); x, y = middle('Send'); filmed('send', lambda: sh(f'input tap {x} {y}'), seconds=7, wide=432) # large: every letter must be clear in the air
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
    own, drawn, parts, head = [], [], [], None
    for l in sh(f'dumpsys gfxinfo {A} framestats', ok=False).splitlines():
        c = l.strip().rstrip(',').split(',')
        if c[0] == 'Flags': head = {k: i for i, k in enumerate(c)}
        elif head and len(c) == len(head) and c[0].isdigit():
            t = lambda k: int(c[head[k]])
            if 0 < t('HandleInputStart') < t('SyncQueued') and t('FrameCompleted') < 9e18: own.append((t('SyncQueued') - t('HandleInputStart')) / 1e6); drawn.append((t('FrameCompleted') - t('SyncStart')) / 1e6); w = ['HandleInputStart', 'AnimationStart', 'PerformTraversalsStart', 'DrawStart', 'SyncQueued', 'SyncStart', 'IssueDrawCommandsStart', 'FrameCompleted']; parts.append([(t(b) - t(a)) / 1e6 for a, b in zip(w, w[1:])])
    if not own: print('  ', name, 'no frames were told', flush=True); return
    def at(l, q): return sorted(l)[min(len(l) - 1, int(len(l) * q))]
    print(f'   {name}: {len(own)} frames; own work half {at(own, .5):.1f}, most (90 %) {at(own, .9):.1f}, longest {max(own):.1f} ms; drawing without a chip half {at(drawn, .5):.0f}, most {at(drawn, .9):.0f} ms', flush=True)
    for i in sorted(range(len(own)), key=lambda i: -own[i])[:3]: print(f'      frame {i}: {own[i]:.1f} = ' + ', '.join(f'{n} {v:.1f}' for n, v in zip(('touch', 'time and composing', 'measuring', 'telling what to draw'), parts[i])) + f'; then waiting {parts[i][4]:.1f}, handing over {parts[i][5]:.1f}, drawing {parts[i][6]:.1f}', flush=True)

def sends():
    """Only the sending, four times."""
    cost(True)

def cost(only=False):
    e2e.home(A); tap('Contact', exact=True); time.sleep(2)
    for k in range(4):
        write('Message', f'Number {k + 1} of the short ones'); e2e.hide(); x, y = middle('Send')
        times(f'send {k + 1}', lambda: sh(f'input tap {x} {y}')); see(f'Number {k + 1} of', 20)
    if only: return
    for k in range(3):
        a, b = middle('Number 2 of'); times(f'hold {k + 1}', lambda: sh(f'input swipe {a} {b} {a} {b} 900')); assert find('More reactions'), 'the message is not held'
        hx, hy = middle(['\u2764', '\U0001f602', '\U0001f44d'][k]); times(f'reaction {k + 1}', lambda: sh(f'input tap {hx} {hy}'))
    for k in (4, 3):
        a, b = middle(f'Number {k} of'); sh(f'input swipe {a} {b} {a} {b} 900'); time.sleep(1.5); tap('Delete', exact=True); time.sleep(1.5)
        r = (find('Delete for everybody') or find('for everybody'))[3]; times(f'delete {k}', lambda: sh(f'input tap {(r[0] + r[2]) // 2} {(r[1] + r[3]) // 2}'))
    def flings():
        for _ in range(4): emu.swipe(540, 700, 540, 1900, 120); time.sleep(.4); emu.swipe(540, 1900, 540, 700, 120); time.sleep(.4)
    times('to compare: flings in this chat', flings)

def shares(times=16):
    """Texts shared from another app right after each other, faster than any hand: the next one is touched while the news of the last one still hangs
    at the top, for the other app on this phone gets them. First with that news, then without it. Every touch on the row is on a picture."""
    lost = {}
    for name, first in (('news', 1), ('quiet', 101)):
        sh(f'settings put global heads_up_notifications_enabled {1 if name == "news" else 0}'); row = button = None
        for k in range(first, first + times):
            said = f'Number {k}. ' + 'We meet at the station and walk to the garden from there. ' * 6
            start = f"am start -n {A}{e2e.MAIN} -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{said}'"
            if row is None: # where they are: looked up once, slowly
                sh(start); see('Send to', 30); b = see('Contact', 25, True)[3]; row = f'{(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'; b = see('Send', 25, True)[3]; button = f'{(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'
                sh(f'input tap {row}; sleep 1; input tap {button}; sleep {1 + k % 3}')
            else: sh(f'{start} > /dev/null; sleep 1.5; screencap -p /sdcard/{k}.png; input tap {row}; sleep 1; input tap {button}; sleep {1 + k % 3}', t=60)
        # which of them are in the chat: from the newest one upwards
        time.sleep(6); e2e.home(A); emu.tap('Contact'); time.sleep(2); e2e.hide(); have = set()
        for _ in range(times * 2):
            have |= {int(m) for w in emu.words() for m in re.findall(r'Number (\d+)\. ', w or '')}
            if min(have, default=9999) <= first: break
            sh('input swipe 360 500 360 1000 400'); time.sleep(.8)
        lost[name] = [k for k in range(first, first + times) if k not in have]
        print(f'   {name}: {times} shared, never sent: {lost[name] or "none"}', flush=True)
        for n, k in enumerate(range(first + 1, first + times)): adb('pull', f'/sdcard/{k}.png', f'{emu.OUT}tap-{name}-{n:02d}.png')
        subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-i', f'{emu.OUT}tap-{name}-%02d.png', '-vf', 'scale=240:-1,crop=240:300:0:0,tile=5x3:padding=4:color=magenta', '-frames:v', '1', f'{emu.OUT}taps-{name}.png'])
        for n in range(times - 1): os.remove(f'{emu.OUT}tap-{name}-{n:02d}.png')
    sh('settings put global heads_up_notifications_enabled 0')
    assert not lost['quiet'], f'never sent, with nothing over the page: {lost["quiet"]}'
