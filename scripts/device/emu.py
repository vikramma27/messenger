"""Drives an emulator (port 5580 only) by what is written on the screen. No window is ever opened."""
import os, re, subprocess, sys, threading, time, xml.etree.ElementTree as E
SDK = (os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT') or '').replace('\\', '/').rstrip('/') + '/'
OUT = os.environ.get('OUT', 'build/device') + '/'
QUIET = {'creationflags': 0x08000000} if os.name == 'nt' else {}
EXE = '.exe' if os.name == 'nt' else ''
SERIAL = 'emulator-5580'
def adb(*a, raw=False, ok=True, t=60):
    r = subprocess.run([SDK + 'platform-tools/adb' + EXE, '-s', SERIAL, *a], capture_output=True, timeout=t, **QUIET)
    if ok and r.returncode: raise RuntimeError(f"adb {a}: {(r.stderr or r.stdout)[:300]}")
    return r.stdout if raw else r.stdout.decode('utf-8', 'replace').strip()
def sh(c, **k): return adb('shell', c, **k)
def beside(p, port):
    """Writes down every 15 s how much memory the emulator takes and what the machine has left; when it ends by itself, with what number, and what the machine says about it."""
    if os.name == 'nt': return
    def read(f, *keys):
        try: return ' '.join(l.replace(' ', '').strip() for l in open(f) if l.startswith(keys)).replace('\t', '')
        except OSError: return '-'
    with open(f'{OUT}memory{port}.txt', 'w') as o:
        while p.poll() is None:
            kids = subprocess.run(['pgrep', '-f', f'qemu-system.*-port {port}'], capture_output=True, text=True).stdout.split() or [str(p.pid)]
            print(time.strftime('%H:%M:%S'), ' | '.join(read(f'/proc/{k}/status', 'VmRSS', 'Threads') for k in kids), read('/proc/meminfo', 'MemAvailable', 'SwapFree'), file=o, flush=True); time.sleep(15)
        said = subprocess.run('sudo -n dmesg | grep -iE "oom|killed|segfault|trap|qemu" | tail -12', shell=True, capture_output=True, text=True).stdout
        print('the emulator ended with', p.returncode, time.strftime('%H:%M:%S'), said, sep='\n', file=o, flush=True); print('!! the emulator itself ended with', p.returncode, said, flush=True)

def painter():
    """Which program draws for the emulator. The usual one ends the whole emulator (segmentation fault, 7 of 7 on Android 14, 15 and 16, also with older versions of the app) when the last
    seconds of a turn are drawn; with SwANGLE and with lavapipe the same moments run through."""
    return os.environ.get('GPU') or ('swangle_indirect' if re.search(r'\b(live|clock|limit|timer|hushword|otherpainter)\b', os.environ.get('STEPS', '')) else 'swiftshader_indirect')
def start(avd=None, port=5580, face=None, memory=3072, ear=None):
    """[face]: what the front camera sees, for example videofile:/path.mp4. [ear]: where its microphone and loudspeaker are, as PulseAudio wants to be told; without it the phone is deaf and mute."""
    a = [SDK + 'emulator/emulator' + EXE, '-avd', avd or os.environ.get('AVD', 'relay_s26u'), '-port', str(port), '-no-window', '-no-audio', '-no-boot-anim', '-no-snapshot', '-dns-server', '1.1.1.1', '-gpu', painter(), '-memory', str(memory), '-cores', '4']
    if face: a += ['-camera-front', face]
    if ear: a[a.index('-no-audio')] = '-allow-host-audio'; a.remove('-no-window') # without a window the emulator never asks for the sound server: it gets one that nobody sees, see record.voices
    os.makedirs(OUT, exist_ok=True); log = f'{OUT}emulator{"" if port == 5580 else port}.log'
    p = subprocess.Popen(a, stdout=open(log, 'w'), stderr=subprocess.STDOUT, env={**os.environ, **(ear or {})}, **QUIET)
    end = time.time() + 600
    while time.time() < end:
        try:
            if sh('getprop sys.boot_completed', ok=False, t=10) == '1': threading.Thread(target=beside, args=(p, port), daemon=True).start(); return print('booted')
        except Exception: pass
        if p.poll() is not None: break
        time.sleep(4)
    print(open(log, encoding='utf-8', errors='replace').read()[-1500:])
    sys.exit('did not boot')
_sdk = None
def dump():
    """The page as a screen reader gets it. The tool waits until nothing on it changes for a second, and Android 9 tells it of every blink of the cursor in a text field, twice a
    second: it gives up. So there, when it has not got the page after three seconds, our app is held still for the next two and a half, and goes on. Not from the start: first
    Android has to connect the reader with the app. Nobody touches it meanwhile, and Android waits five seconds before it calls an app stuck."""
    global _sdk
    if _sdk is None: _sdk = int(sh('getprop ro.build.version.sdk', ok=False) or 0)
    read = lambda c: adb('exec-out', c, raw=True, ok=False).decode('utf-8', 'replace')
    m = re.search(r'mResumedActivity.*? (app\.[\w.]+)/', sh('dumpsys activity activities | grep mResumedActivity', ok=False)) if _sdk == 28 else None
    pid = m and sh(f'pidof {m.group(1)}', ok=False).split()
    if not pid: return read('uiautomator dump /dev/tty')
    at = '/data/local/tmp/page'
    try: return read(f'rm -f {at}.xml; uiautomator dump {at}.xml > {at}.txt 2>&1 & u=$!; for i in 1 2 3 4 5 6 7 8 9 10; do sleep .3; kill -0 $u 2>/dev/null || break; done; '
                     f'if kill -0 $u 2>/dev/null; then su 0 kill -STOP {pid[0]}; sleep 2.5; su 0 kill -CONT {pid[0]}; fi; wait $u; cat {at}.xml 2>/dev/null || cat {at}.txt')
    finally: sh(f'su 0 kill -CONT {pid[0]}', ok=False)
def nodes():
    for _ in range(4):
        try: x = dump()
        except subprocess.TimeoutExpired: print('   the reader of the screen gave no answer for a minute: asked again', flush=True); sh('pkill -f uiautomator', ok=False); time.sleep(2); x = ''; continue
        i, j = x.find('<?xml'), x.rfind('</hierarchy>')
        if i >= 0 and j > 0:
            out = []
            for n in E.fromstring(x[i:j + 12]).iter('node'):
                w = n.get('text') or n.get('content-desc')
                b = list(map(int, re.findall(r'\d+', n.get('bounds'))))
                out.append((w, n.get('text') or '', n.get('content-desc') or '', b, n.get('class'), n.get('enabled') == 'true', n.get('package'), n.get('focused') == 'true', n.get('checked') == 'true' if n.get('checkable') == 'true' else None))
            # Android's own apps stand still now and then on a busy machine, and their message covers ours: wait, as a person would. Our own app never gets this help.
            m = next((w[1] for w in out if "isn't responding" in w[1]), ''); wait = next((w[3] for w in out if w[1] == 'Wait'), None)
            if m and wait and 'agtongue' not in m:
                print('   Android says:', m, flush=True); sh(f'input tap {(wait[0] + wait[2]) // 2} {(wait[1] + wait[3]) // 2}'); time.sleep(2); continue
            return out
        time.sleep(0.6)
    print('   the screen could not be read:', x.strip()[:200] or 'no answer', flush=True)
    return []
def words(): return [n[0] for n in nodes() if n[0]]
def high():
    """Height of the screen in pixels."""
    return int(sh('wm size').split()[-1].split('x')[1])
def wide():
    """Is the screen set wide, for both apps side by side?"""
    w, h = map(int, sh('wm size').split()[-1].split('x')); return w > h
def swipe(x1, y1, x2, y2, ms=300):
    """Places are given for a screen of 1080 x 2340 and fitted to the real one."""
    w, h = map(int, sh('wm size').split()[-1].split('x')); sh(f'input swipe {x1*w//1080} {y1*h//2340} {x2*w//1080} {y2*h//2340} {ms}')
def find(t, exact=False):
    m = [n for n in nodes() if t in (n[1], n[2])] or ([] if exact else [n for n in nodes() if t.lower() in (n[1] + '|' + n[2]).lower()])
    return m[-1] if m else None
def see(t, s=25, exact=False):
    end = time.time() + s
    while time.time() < end:
        n = find(t, exact)
        if n: return n
        time.sleep(0.4)
    shot('FAIL'); raise AssertionError(f'not on screen: {t!r}. There is: {words()}')
def tap(t, s=25, exact=False):
    b = see(t, s, exact)[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(0.5)
def tapif(t, exact=False):
    """Taps it if it is there: one look, so that a button which is about to go is not waited for."""
    n = find(t, exact)
    if n: b = n[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(0.5)
    return bool(n)
def write(label, text):
    """Taps the field under or with this label and types (ASCII only)."""
    f = [n for n in nodes() if 'EditText' in (n[4] or '')]
    l = find(label); assert f, f'no field; {words()}'
    b = min(f, key=lambda n: abs(n[3][1] - (l[3][1] if l else 0)))[3]
    sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(0.4)
    want = text.replace("'", "")
    parts = re.findall(r'.{1,24}(?:\s|$)|.{1,24}', want) # Android throws keys away that wait longer than 10 s for a busy app, so they come in small parts
    for again in (False, True):
        so = ''
        if again: parts = re.findall('.{1,4}', want) # a very slow phone: a few letters, and the next ones when they are there
        for part in parts[:-1]:
            sh("input text '" + part.replace(' ', '%s') + "'"); so += part; end = time.time() + 20
            while time.time() < end and not any(so.strip().lower() in h.lower() for h in [n[1] or '' for n in nodes() if 'EditText' in (n[4] or '')]): time.sleep(.4)
        sh("input text '" + parts[-1].replace(' ', '%s') + "'")
        end = time.time() + 90; since = time.time(); was = None
        while time.time() < end and time.time() - since < (6 if not again else 14): # a busy phone types slowly: it is over when nothing more comes
            have = [n[1] for n in nodes() if 'EditText' in (n[4] or '')]
            if any(want.lower() in (h or '').lower() for h in have): return # the keyboard makes the first letter of a message large by itself
            if have != was: was = have; since = time.time()
            time.sleep(0.4)
        print(f'   NOT WHOLE: typed {want!r}, there is {have}', flush=True) # new:typing measures whether the app or the typing loses it
        if not again: shot('typed-not-whole'); sh('input keyevent 123; input keyevent ' + ' '.join(['67'] * (max([len(h or '') for h in have] + [0]) + 2))); time.sleep(.5) # to the end, and everything away: Android 11 knows no two keys at once
    raise AssertionError(f'typed text did not arrive: {text!r}')
def back(): sh('input keyevent 4'); time.sleep(0.5)
def shot(name):
    os.makedirs(OUT, exist_ok=True); p = f'{OUT}{name}.png'
    open(p, 'wb').write(adb('exec-out', 'screencap -p', raw=True)); return p
def touches():
    """What Android itself says about the last touches: when one had no effect, this tells whether it ever reached the app."""
    said = [l[:230] for l in adb('logcat', '-d', '-t', '3000', ok=False).splitlines() if any(k in l for k in ('InputDispatcher', 'InputManager', 'Input channel', 'Choreographer', 'Davey', 'freez', 'Freez', 'AccessibilityInputFilter'))]
    said += [l[:200] for l in adb('logcat', '-d', '-b', 'events', '-t', '300', ok=False).splitlines() if re.search(r'wm_(on_|relaunch|pause|resume|set_resumed|destroy|create)|input_focus|configuration_changed', l)][-25:]
    print('\n'.join('. ' + l for l in said[-45:]), flush=True)
def handed(app, act):
    """Does [act] and counts what Android handed to [app] meanwhile: touches given to its window, and touches its page began to work on. Two for each: down and up."""
    sh(f'atrace --async_stop > /dev/null; atrace --async_start -b 16384 -a {app} view input', ok=False); act(); time.sleep(.5)
    said = adb('exec-out', 'atrace --async_stop', raw=True, ok=False).decode('utf-8', 'replace'); pid = sh(f'pidof {app}', ok=False).split()
    mine = [l for l in said.splitlines() if any(f'B|{p}|' in l for p in pid)]
    return {'to the window': sum('deliverInputEvent src=0x1002' in l for l in mine), 'in the page': sum('onTouch' in l for l in mine), 'lines': len(mine)}
def checked(name):
    """Whether the switch with this name is on, whether it can be used, and where it is."""
    n = nodes(); t = [x for x in n if name in (x[1], x[2])]; assert t, f'{name}: not there'; b = t[-1][3]; at = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    s = [x for x in n if x[8] is not None and x[3][0] <= at[0] <= x[3][2] and x[3][1] <= at[1] <= x[3][3]]; assert s, f'{name}: no switch around it'
    return s[-1][8], s[-1][5], at
def switch(name, on):
    """Turns a switch and looks whether it stands so. The virtual phone does not hand every touch to the app (9 of 660 in a count of their own): one without effect is written down and sent once more. Twice without effect is a fault."""
    def look(): return checked(name)
    end = time.time() + 20
    while not (was := look())[1] and time.time() < end: time.sleep(1)
    if was[0] == on: return
    for n in (1, 2):
        sh(f'input tap {was[2][0]} {was[2][1]}'); time.sleep(1.5); now = look()
        if now[0] == on: return
        print(f'touch not delivered: the switch "{name}", before {was}, after {now}', flush=True); shot(f'touch-switch-{n}'); touches(); time.sleep(3)
        assert look()[0] != on, f'{name}: it turned only seconds after the touch'
    raise AssertionError(f'{name}: touched twice, and it did not change: {was}, {now}')
def strangers():
    """What the other programs of the phone fell over, System UI above all: something of ours may be the reason, such as a notification it cannot draw."""
    for f in adb('logcat', '-d', '-b', 'crash', ok=False).split('FATAL EXCEPTION')[1:]:
        if not re.search(r'Process: app\.', f): print('\n'.join('another program fell: ' + re.sub(r'^.*?AndroidRuntime: ', '', l)[:230] for l in f.splitlines()[:26]), flush=True)
def fallen():
    """Android's word that System UI has stopped lies over everything: it is written down why, and closed. True if it was there."""
    if not find('System UI has stopped'): return False
    print('   System UI has stopped', flush=True); strangers(); shot(f'system-ui-{int(time.time()) % 100000}'); tap('Close app'); time.sleep(5); return True
def crashes(pkg='app.relay'): return [l for l in adb('logcat', '-d', '-b', 'crash').splitlines() if l.strip()][-40:]
def ended(mine):
    """Every end of our app by a fault, from the whole log of them: of a long report the last forty lines name only Android's own parts, and such an end was once not counted."""
    l = [x for x in adb('logcat', '-d', '-b', 'crash', ok=False).splitlines() if x.strip()]; at = [i for i, x in enumerate(l) if f'Process: {mine}' in x or f'>>> {mine}' in x]
    more = [x for x in adb('logcat', '-d', '-b', 'events', ok=False).splitlines() if ('am_crash' in x or 'am_anr' in x) and mine in x]
    return [y for i in at for y in l[max(0, i - 1):i + 60]] + ([] if at else more)
def night():
    """Day or night as the visit was asked for ([DARK]), and looked at whether the phone took it: a busy one once stayed at day for a whole visit."""
    want = 'yes' if os.environ.get('DARK') == 'true' else 'no'
    for _ in range(6):
        if want in sh('cmd uimode night', ok=False).lower(): return
        sh(f'cmd uimode night {want}', ok=False); time.sleep(2)
    print('the phone does not take night:', want, flush=True)
def calm(most=240):
    """A phone that has just started is busy with itself for minutes. What is measured before that says nothing about the app."""
    end = time.time() + most; quiet = 0
    while time.time() < end and quiet < 3:
        busy = [float(x) for x in re.findall(r'(\d+)%idle', sh('top -b -n 1 -d 3 | head -8', ok=False, t=30))]
        cores = float(sh('nproc', ok=False) or 1) * 100
        quiet = quiet + 1 if busy and busy[-1] > cores * 0.6 else 0
        time.sleep(3)
    print('calm' if quiet >= 3 else 'still busy', round(most - (end - time.time())), 's', flush=True)
def stuck(mine):
    """Every time our app did not answer for five seconds: why, and what its main thread did then. Android's own apps (the start screen while
    the phone starts) are only named."""
    l, ours = [], False
    for x in adb('logcat', '-d', '-s', 'ActivityManager:E', ok=False).splitlines():
        if 'ANR in' in x:
            ours = f'ANR in {mine}' in x
            if not ours: print('not ours:', x[-120:], flush=True)
        if ours and ('ANR in' in x or 'Reason:' in x): l.append(x)
    adb('root', ok=False); time.sleep(3)
    for f in sh('ls /data/anr', ok=False).split()[:8]:
        t = sh(f'cat /data/anr/{f}', ok=False); i = t.find('"main"'); who = re.search(r'Cmd line: (\S+)', t)
        if who and not who.group(1).startswith(mine): continue
        if i >= 0: l += ['-- ' + f] + t[i:i + 2500].splitlines()
        j = t.find('"RenderThread"') # the main thread often only waits for this one
        if i >= 0 and j >= 0: l += t[j:j + 2500].splitlines()
    return l
def stop(): adb('emu', 'kill', ok=False)
def open_link(pkg, link): sh(f"am start -W -a android.intent.action.VIEW -d '{link}' {pkg}"); time.sleep(1)
if __name__ == '__main__': globals()[sys.argv[1]](*sys.argv[2:])
