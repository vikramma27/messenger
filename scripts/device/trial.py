"""What one phone has to do in a call of many, measured without the service: STEPS="trial:video,voice,see" python3 run.py.
The second app carries a try-out (android/app/src/debug, Trial.kt) that is one phone of such a call with real connections and real encoders.
The machine is weak and has no chip for pictures: read the numbers against each other and per person, not as those of a phone.
Heat and battery cannot be measured here."""
import json, os, re, time
import emu, e2e
from emu import sh, adb

B = e2e.B
rows = []

def clocks():
    """Processor time of every process so far, in hundredths of a second."""
    out = {}
    for l in sh('cat /proc/[0-9]*/stat 2>/dev/null', ok=False).splitlines():
        m = re.match(r'(\d+) \((.*)\) \S (.*)', l)
        if m: f = m.group(3).split(); out[m.group(2) + ' ' + m.group(1)] = int(f[10]) + int(f[11])
    return out

def memory():
    """What the app holds and what the phone has left, in MB."""
    held = re.search(r'TOTAL(?: PSS)?:?\s+(\d+)', sh(f'dumpsys meminfo {B}', ok=False)); left = re.search(r'MemAvailable:\s+(\d+)', sh('cat /proc/meminfo', ok=False))
    return [int(m.group(1)) // 1024 if m else 0 for m in (held, left)]

def lines(): return [l.split('trial   : ', 1)[-1].split('trial: ', 1)[-1] for l in adb('logcat', '-d', '-s', 'trial:I', ok=False).splitlines() if 'trial' in l]
def until(word, s):
    end = time.time() + s
    while time.time() < end:
        got = [l for l in lines() if l.startswith(word) or l.startswith('result')]
        if got: return got[-1]
        time.sleep(.4)
    raise AssertionError(f'the try-out never said {word}: {lines()[-3:]} {emu.crashes()[-12:]}')

def stuck():
    """What the app waits for when it says nothing any more: the threads that have to do with pictures and connections, as root."""
    adb('root', ok=False); time.sleep(4); pid = sh(f'pidof {B}', ok=False).split()
    if not pid: print('the app is gone'); return
    now, keep, n = '', [], 0
    for l in sh(f'debuggerd -b {pid[0]}', ok=False).splitlines():
        if l.startswith('"'): now, n = l.split('"')[1], 0
        elif ' pc ' in l and 'libart.so' not in l and (n := n + 1) < 16 and not re.search('Jit|Profile|Finalizer|Reference|HeapTask|Signal Catcher|binder|RenderThread|hwui|perfetto|ADB', now): keep.append(now + ': ' + l.split(' pc ')[1][17:190])
    print('\n'.join('   ' + x for x in keep[:420]), flush=True)
    # The same from the side of Java, with who holds which lock.
    sh(f'kill -3 {pid[0]}', ok=False); said, end = '', time.time() + 60
    while 'DALVIK THREADS' not in said or '----- end' not in said: # it is written slowly while the phone is busy
        time.sleep(3); said = sh('cat $(ls -t /data/anr/* | head -1)', ok=False)
        if time.time() > end: break
    print('-- locks', flush=True)
    for part in re.split(r'\n\n', said):
        if part.startswith('"') and re.search('waiting|locked|org.webrtc|app.relay|Blocked', part) and not re.match('"(Jit|Finalizer|Reference|HeapTask|Signal|binder|Render|Profile)', part):
            print('\n'.join('   ' + l[:200] for l in part.splitlines() if not l.startswith('  |') and 'libart.so' not in l)[:2600], flush=True)

def picture(raw, name):
    """The brightness the far end showed (as the try-out wrote it down), and the same as a picture to look at."""
    import struct, zlib
    head, seen = raw.split(b'\n', 1); w, h = map(int, head.split()[1:3]); assert len(seen) == w * h, f'{head} {len(seen)}'
    part = lambda kind, x: struct.pack('>I', len(x)) + kind + x + struct.pack('>I', zlib.crc32(kind + x))
    rows = b''.join(b'\0' + seen[y * w:(y + 1) * w] for y in range(h))
    open(f'{emu.OUT}{name}.png', 'wb').write(b'\x89PNG\r\n\x1a\n' + part(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 0, 0, 0, 0)) + part(b'IDAT', zlib.compress(rows)) + part(b'IEND', b''))
    return w, h, seen
def apart(w, h, seen, cut):
    """How far it lies from what was filmed, left and right of the head, when [cut] columns were left out at the right."""
    film = lambda x, y: 72 + int(x) // 16 + 20 * ((int(x) // 80 + int(y) // 90) % 2)
    fx, fy = 1280 / (w + cut), 720 / h; worst = 0
    for part in (range(0, w * 12 // 100, 2), range(w * 88 // 100, w, 2)):
        off = [abs(seen[y * w + x] - sum(film((x + i) * fx, (y + j) * fy) for i in (.2, .5, .8) for j in (.2, .5, .8)) / 9) for y in range(0, h, 3) for x in part]
        worst = max(worst, sum(off) / len(off))
    return round(worst, 2)

def one(people, once=True, video=True, real=0, talk=True, seconds=15, soft=False):
    adb('logcat', '-c', ok=False)
    b = lambda x: 'true' if x else 'false'
    sh(f'am broadcast --receiver-foreground -n {B}/app.relay.calls.Trial --ei people {people} --ei seconds {seconds} --ei real {real} --ez once {b(once)} --ez video {b(video)} --ez talk {b(talk)} --ez soft {b(soft)}')
    try: first = until('begin', 120)
    except AssertionError: print('it said:', lines()); stuck(); raise
    c0, t0 = clocks(), time.time()
    held = [0, 0]
    if not first.startswith('result'): time.sleep(seconds / 2); held = memory(); until('end', seconds + 60) # asked while everything still runs
    c1, t1 = clocks(), time.time()
    try: said = until('result', 40)
    except AssertionError: print('it hangs after the measuring; it said:', lines()[-4:]); stuck(); raise
    r = json.loads(said[len('result '):])
    r['others_percent'] = {k: round((c1[k] - c0.get(k, 0)) / (t1 - t0), 1) for k in sorted(c1, key=lambda k: c0.get(k, 0) - c1[k])[:6] if c1[k] - c0.get(k, 0) > (t1 - t0)}
    if real:
        # what the far end shows beside what was filmed: the pattern around the head stands still, so both must lie on each other
        name = f"seen-{people}-{'once' if once else 'each'}-{'soft' if soft else 'chip'}"; raw = adb('exec-out', f'cat /data/data/{B}/files/seen.pgm', raw=True, ok=False)
        w, h, seen = picture(raw, name)
        far = lambda cut: apart(w, h, seen, cut)
        r['off'] = {'as it is': far(0), 'one column cut': far(1)}; print('   seen', name, (w, h), 'differs from the film at its edges by', r['off'], flush=True)
    codec = sum(v for k, v in r['others_percent'].items() if 'codec' in k or 'c2' in k)
    r['app_mb'], r['free_mb'] = held
    r['app_and_codec'] = round(r.get('cpu_percent', 0) + codec, 1)
    rows.append(r); print(json.dumps(r), flush=True)
    json.dump(rows, open(emu.OUT + 'trial.json', 'w'), indent=1); table(); time.sleep(3)
    assert 'broken' not in r, r['broken']
    if real: assert min(r['off'].values()) < 3, f"the picture is cut or squeezed: {r['off']}"
    return r

def table():
    with open(emu.OUT + 'trial.md', 'w') as f:
        print('| people | encoded | picture | far end decodes | app + codec, % of one core | pictures/s made | reach each | ms a picture | kbit/s each | size, by | connected in | app holds, free, MB |', file=f); print('|' + '---|' * 12, file=f)
        for r in rows:
            if 'broken' in r: print('| broken |', r['broken'], file=f); continue
            print(f"| {r['people']} | {'once' if r['once'] else 'for each'} | {'video' if r['video'] else 'voice' + ('' if r['talk'] else ', silent')} | {r['real']} | {r['app_and_codec']} | {r['encoded_fps']:.1f} | {r['got_fps_each']:.1f} | {r['encode_ms']:.1f} | {r['kbit_each'] if r['video'] else r['sound_kbit_each']:.0f} | {r['size']} {r['codec']} {r['by']} | {r['connect_ms']} ms, {r['up']} of {2 * r['people'] - 2} | {r['app_mb']}, {r['free_mb']} |", file=f)

def door():
    """Does WebRTC take a UDP port on this very phone as the address of somebody else, and is what goes through it sealed? The helper phone rests on that."""
    good = []
    for at in ('127.0.0.1', 'own'):
        adb('logcat', '-c', ok=False)
        sh(f'am broadcast --receiver-foreground -n {B}/app.relay.calls.Trial --es door {at}')
        r = json.loads(until('result', 90)[len('result '):]); print('door', json.dumps(r), flush=True)
        if r.get('joined') and sorted(r['chosen']) == sorted(r['doors']) and r['media'] > 0 and r['other'] == 0: good.append(at)
        time.sleep(3)
    print('WebRTC takes the address of:', good or 'neither'); assert good, 'WebRTC takes no such address: a helper phone cannot be built this way'
def help():
    """Two real clients that do not reach each other talk through a third one, with the part of the app that passes on. The third one sees only sealed packets."""
    adb('logcat', '-c', ok=False)
    sh(f'am broadcast --receiver-foreground -n {B}/app.relay.calls.Trial --es help yes')
    r = json.loads(until('result', 150)[len('result '):]); print('help', json.dumps(r), flush=True)
    assert 'broken' not in r, r['broken']
    assert r['before'] == 0, 'they reached each other without help: this proves nothing'
    assert r['joined'] and r['passed'] == [True, True], r
    assert min(r['voice_packets']) > 100 and len(r['voice_packets']) == 4, r['voice_packets']
    assert r['helping'] == 1 and r['media'] > 200 and r['other'] == 0, r
    # passed on means heard: each line brings the pitch of the one at its other end, and of nobody else; the two in question first
    pitches = [500, 820, 1240]; ears = {(h['at'], h['from']): h for h in r['heard']}
    assert {('Guest', 'Player'), ('Player', 'Guest')} <= set(ears) and len(ears) == 6, sorted(ears)
    for (at, who), h in ears.items():
        k = pitches.index(h['pitch']); rest = max(x for i, x in enumerate(h['share']) if i != k)
        print(at, 'hears', who, 'at', h['pitch'], 'Hz in', h['loud'], 'of', h['of'], 'tenths of a second; the loudest other pitch:', rest, flush=True)
        assert h['loud'] >= 20, f'{at} hears next to nothing of {who}: {h}'
        assert h['share'][k] == 1 and rest < .01, f'{at} hears somebody else in the place of {who}: {h}'
def leaks():
    """What must never leave a phone, heard and seen at the other end of a real connection: a muted voice, a picture in a voice call, anything after hanging up."""
    adb('logcat', '-c', ok=False); sh(f'am broadcast --receiver-foreground -n {B}/app.relay.calls.Trial --es leaks yes')
    r = json.loads(until('result', 240)[len('result '):])
    for k, v in r.items(): print('  ', k, json.dumps(v), flush=True)
    assert 'broken' not in r, r['broken']
    for k in ('speaks', 'again', 'both'): assert r[k]['loudest'] > 500, f'{k}: nothing is heard with the microphone open either, so this proves nothing'
    for k in ('filmed', 'both'): assert r[k]['bright'] >= 5, f'{k}: nothing is seen with the camera on either, so this proves nothing'
    for k in ('shut', 'muted', 'restart', 'anew', 'cut', 'late'): assert r[k]['parts'] > 100 and r[k]['loudest'] < 60, f'{k}: heard, {r[k]}'
    for k in ('shut', 'speaks', 'muted', 'restart', 'anew', 'again', 'dark', 'quick', 'cut', 'late'): assert r[k]['bright'] == 0, f'{k}: seen, {r[k]}'
    assert r['frames'] == 0, 'a voice call has made pictures'
    assert r['packets_after'] == 0, 'something came after the line was closed'
    assert r['stood'] == 0 and r['agreed'] > 0, 'hung up while both agreed: ' + str((r['stood'], r['agreed']))
def film():
    """Is a picture from a decoder in software straight in a recording, also at the odd widths of a weak line? Without the app's setting it must tear, or this proves nothing."""
    adb('logcat', '-c', ok=False)
    sh(f'am broadcast --receiver-foreground -n {B}/app.relay.calls.Trial --es film yes')
    r = json.loads(until('result', 90)[len('result '):]); print('film, rows torn with the setting of the app and without:', json.dumps(r), flush=True)
    assert 'broken' not in r, r['broken']
    assert len(r) == 6 and sum(1 for _, without in r.values() if without) >= 4, 'no picture tears without the setting either: this proves nothing'
    assert not any(mine for mine, _ in r.values()), 'a recorded picture is torn'
def first():
    """The page of a call as the first thing the app draws: how long it stands still at a stretch, with everything in one picture and with one thing in each.
    What Android keeps of the shaders from before is thrown away, so each start is the first one."""
    got = {}
    for k in range(3):
        for n, name in ((0, 'words and buttons'), (1, 'and the face'), (2, 'and the cloth'), (3, 'everything at once'), (-1, 'as the app does it')):
            sh(f'am force-stop {B}; rm -rf /data/user_de/0/{B}/code_cache/* /data/user/0/{B}/code_cache/*', ok=False); time.sleep(2); adb('logcat', '-c', ok=False)
            sh(f'am start -n {B}/app.relay.calls.FirstLook --ei drawn {n}'); r = json.loads(until('result', 90)[len('result '):]); draws = []
            for block in sh(f'dumpsys gfxinfo {B} framestats', ok=False).split('---PROFILEDATA---')[1::2]:
                t = [l.split(',') for l in block.strip().splitlines()]; h = t[0]; at = {w: h.index(w) for w in ('IntendedVsync', 'IssueDrawCommandsStart', 'SwapBuffers', 'FrameCompleted') if w in h}
                draws += [round((int(x[at['SwapBuffers']]) - int(x[at['IssueDrawCommandsStart']])) / 1e6) for x in t[1:] if len(x) > max(at.values()) and x[0] in ('0', '1')]
            got.setdefault(name, []).append(r['stood']); print(f'   {name}: stood still {r["stood"]} ms; the first pictures took', draws[:9], 'ms to draw', flush=True)
            if k == 0: emu.shot(f'first-{n}')
    said = {k: sorted(v)[1] for k, v in got.items()}; print('first look, middle of three:', json.dumps(said), flush=True)
    assert said['as the app does it'] < said['everything at once'], said
def ready():
    adb('root', ok=False); time.sleep(4)
    sh(f'pm grant {B} android.permission.RECORD_AUDIO', ok=False); sh(f'pm grant {B} android.permission.CAMERA', ok=False)
    sh(f'am start -n {B}{e2e.MAIN}'); time.sleep(5); print(sh('nproc'), 'cores')

def video():
    """Sending: every picture for each person, and once for all."""
    for n in (2, 3, 4, 6, 8): one(n, once=False)
    for n in (3, 4, 6, 8, 12, 16): one(n)
def see():
    """Receiving: the far end decodes what one phone of a call would get."""
    for n in (3, 4, 6, 8): one(n, real=n - 1, soft=True)
    for n in (3, 8): one(n, once=False, real=n - 1, soft=True)
def chip():
    """The same with the decoders a call takes by itself: here those of the emulator."""
    for n in (4, 5, 6, 8): one(n, real=n - 1)
def voice():
    bad = []
    for n in (2, 6, 6, 12, 20, 32):
        try: one(n, video=False)
        except AssertionError as x:
            bad.append(f'{n}: {str(x)[:120]}'); print('   voices of', n, 'not measured', flush=True)
            if n == 32: break
            sh(f'am force-stop {B}'); time.sleep(3); sh(f'am start -n {B}{e2e.MAIN}'); time.sleep(6); help() # what hangs does not disturb the next one; the second try with six shows whether it comes again
    assert not bad, bad
def knot():
    """Both ends hand their address to each other at the same moment: straight from WebRTC's own thread each waits for the other for ever; handed over nobody waits."""
    said = {}
    for how in ('handed', 'direct'):
        adb('logcat', '-c', ok=False); sh(f'am broadcast --receiver-foreground -n {B}/app.relay.calls.Trial --es knot {how}')
        try: r = json.loads(until('result', 120)[len('result '):])
        except AssertionError: stuck(); raise
        said[how] = r; print('knot', how, json.dumps({k: v for k, v in r.items() if k != 'stand'}), flush=True)
        for x in r.get('stand', []): print('   stands:', x, flush=True)
    sh(f'am force-stop {B}'); time.sleep(3); sh(f'am start -n {B}{e2e.MAIN}'); time.sleep(6)
    h, d = said['handed'], said['direct']
    assert h['up'] and h['met'] == 2 and h['given'] == 2 and not h['stand'] and h['asked'].startswith('said'), h
    assert d['up'] and d['met'] == 2 and d['given'] == 0 and len(d['stand']) == 2 and d['asked'].startswith('nothing after'), d
def turns():
    """The network comes and goes while they talk, so both ends find new addresses at the same moment."""
    import threading
    stop = threading.Event()
    def turn():
        on = True
        while not stop.wait(2.5): on = not on; sh(f"svc wifi {'enable' if on else 'disable'}", ok=False)
        sh('svc wifi enable', ok=False)
    t = threading.Thread(target=turn, daemon=True); t.start()
    try: again(14, seconds=8, busy=0)
    finally: stop.set(); t.join(20)
def again(times=36, seconds=2, busy=3):
    """The same small call again and again on a busy phone, each opened, asked and closed: whether one of them ever stands still."""
    for _ in range(busy): adb('shell', "nohup sh -c 'while :; do :; done' >/dev/null 2>&1 &", ok=False)
    hung = 0
    for k in range(times):
        try: one(6, video=False, seconds=seconds)
        except AssertionError as x:
            hung += 1; print(f'   round {k + 1} stood still: {str(x)[:200]}', flush=True)
            if hung == 2: break
            sh(f'am force-stop {B}'); time.sleep(3); sh(f'am start -n {B}{e2e.MAIN}'); time.sleep(8)
    print(f'{k + 1} rounds, {hung} stood still', flush=True)
    assert not hung, f'{hung} of {k + 1} stood still'
def short():
    one(4, once=False, real=1); one(4, real=1); one(8, video=False)
