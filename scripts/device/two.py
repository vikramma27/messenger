"""Two people on two phones: two emulators on one computer, the same app on both, each with its own person before the camera.
STEPS="two:call,table,play,states,end" python3 two.py; two:spare,call,weak,wifi for "Video only on Wi-Fi" and a weak line. On one phone Android holds one of two calls, so only this shows a call as it is."""
import os, sys, threading, time, traceback
import emu, e2e
from emu import sh, see, tap, shot, words, find, back, nodes
from PIL import Image

A = e2e.A
PHONES = {1: ('phone', 5580, 'one'), 2: ('phone2', 5582, 'two')}
PEOPLE = os.environ.get('PEOPLE', '')
def on(n): emu.SERIAL = f'emulator-{PHONES[n][1]}'
def both(f):
    for n in (1, 2): on(n); f(n)
def pair(name):
    """Both phones at the same moment, side by side."""
    got = {}
    def take(n):
        import subprocess
        got[n] = subprocess.run([emu.SDK + 'platform-tools/adb' + emu.EXE, '-s', f'emulator-{PHONES[n][1]}', 'exec-out', 'screencap', '-p'], capture_output=True, timeout=60, **emu.QUIET).stdout
    t = [threading.Thread(target=take, args=(n,)) for n in (1, 2)]; [x.start() for x in t]; [x.join() for x in t]
    import io
    a, b = (Image.open(io.BytesIO(got[n])).convert('RGB') for n in (1, 2))
    o = Image.new('RGB', (a.width + b.width + 24, max(a.height, b.height)), (30, 30, 32)); o.paste(a, (0, 0)); o.paste(b, (a.width + 24, 0)); o.save(f'{emu.OUT}{name}.png')
def faces(where):
    """Both people are seen on both phones, and nobody is on hold."""
    bad = []
    for n in (1, 2):
        on(n); w = words(); f = [x for x in w if 'in the call' in x]; print(where, 'phone', n, f, flush=True)
        if len(f) < 2: bad.append(f'phone {n}: {w[:30]}')
        if any(x.lower().startswith('on hold') for x in w): bad.append(f'phone {n} on hold')
    assert not bad, bad

SPOT = {}
def spots():
    """Where the call's round buttons are, read while it rings: once the video runs they step aside after four seconds, faster than the words of a screen are read."""
    for name in ('Stop video', 'More', 'End'): b = see(name, 20, True)[3]; SPOT[name] = ((b[0] + b[2]) // 2, b[1] - 110)
def lit():
    """Are the buttons shown? The red of End says so."""
    import io
    r, g, b = Image.open(io.BytesIO(emu.adb('exec-out', 'screencap -p', raw=True))).convert('RGB').getpixel(SPOT['End']); return r > 140 and g < 80 and b < 80
def bars():
    for _ in range(8):
        if lit(): return
        w, h = map(int, sh('wm size').split()[-1].split('x')); sh(f'input tap {w // 2} {h // 2}'); time.sleep(.5)
    shot('FAIL-bars'); raise AssertionError('the buttons of the call do not come back when the video is touched')
def knob(name, then):
    """Touches a button of the running call and waits for what it opens. The buttons step aside after four seconds, and a look at the screen takes about
    as long: so they are left to go first, then called back by a touch and used at once, both in one go on the phone."""
    w, h = map(int, sh('wm size').split()[-1].split('x'))
    for again in range(4):
        end = time.time() + 15
        while lit() and time.time() < end: time.sleep(.3)
        sh(f'input tap {w // 2} {h // 2}; sleep 0.7; input tap %d %d' % SPOT[name]); time.sleep(1)
        if any(then in x for x in words()): print(name, 'opened, try', again + 1, flush=True); return
    shot(f'FAIL-{name}'); raise AssertionError(f'{name} does not open: {words()}')

def join():
    on(1); e2e.join(A, 'Local User', 'local_user' + e2e.TAG, 'a-'); on(2); e2e.join(A, 'Contact', 'contact_one' + e2e.TAG, 'b-')
def connect():
    """The invitation is copied on the first phone, read there and opened on the second as the web page of the invitation opens it: with the app's own link."""
    on(1); e2e.front(A); tap('Invite'); see('Copy', 30, True); time.sleep(1.5); tap('Copy', exact=True); time.sleep(1); back(); time.sleep(1)
    e2e.home(A); tap('Invite someone'); tap('Scan a code', 30); time.sleep(2); tap('Paste a link'); time.sleep(1.5)
    f = [n for n in nodes() if 'EditText' in (n[4] or '')][0][3]; sh(f'input tap {(f[0]+f[2])//2} {(f[1]+f[3])//2}'); time.sleep(1); sh('input keyevent 279'); time.sleep(1.5)
    link = next(n[1] for n in nodes() if 'EditText' in (n[4] or '') and '://' in n[1]); print('invitation read,', len(link), 'signs'); e2e.home(A)
    on(2); e2e.home(A); emu.open_link(A, e2e.SCHEME + '://join?' + link.split('#', 1)[1])
    see('wants to connect', 40); shot('b-connect'); tap('Connect', exact=True); see('You are connected', 60)
    on(1); e2e.home(A); see('Contact', 40, True)
def call():
    """A video call: rings on the second phone, is taken there, both see each other."""
    both(lambda n: [sh(f'pm grant {A} android.permission.{r}', ok=False) for r in ('RECORD_AUDIO', 'CAMERA')])
    on(2); e2e.home(A); on(1); e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); tap('Video call'); time.sleep(3); pair('two-1-rings'); spots()
    on(2)
    end = time.time() + 32; shade = False # with the app open the call fills the screen (Accept), else Android tells of it (Answer, Video)
    while time.time() < end:
        n = nodes(); k = next((x for x in n if x[0] == 'Accept' or x[0] == 'ANSWER' or (x[0] or '').startswith(('\u2068Answer', '\u2068Video'))), None)
        if k: b = k[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); print('answered by', k[0], flush=True); break
        if not shade and not any('Local User' in (x[0] or '') and 'call' in ' '.join(y[0] or '' for y in n).lower() for x in n): sh('cmd statusbar expand-notifications'); shade = True
        time.sleep(.5)
    else: raise AssertionError(f'nothing to answer with: {words()[:30]}')
    time.sleep(14); pair('two-2-call'); on(2); bars(); on(1); bars(); pair('two-2-call-buttons')
    knob('More', 'Play a game together'); pair('two-3-more'); print('more:', words()[:16])
    time.sleep(6); pair('two-3-more-later'); see('Play a game together', 5, True) # it stays until it is closed
def _until(n, text, seconds, there=True, touch=False):
    """Waits until phone [n] shows [text], or shows it no longer; says how long that took. [touch]: over a running video the buttons are called back for each look."""
    on(n); t = time.time()
    while time.time() - t < seconds:
        if touch: bars()
        w = words()
        if any(text in x for x in w) == there: print(f'phone {n}: "{text}"', 'there' if there else 'gone', 'after', round(time.time() - t), 's', flush=True); return
        assert not any('Call ended' in x for x in w), f'the call itself ended: {w}'
        time.sleep(1)
    raise AssertionError(f'phone {n}, {seconds} s: "{text}" {"never came" if there else "stayed"}: {words()}')
def weak():
    """A quarter of what the first phone sends in the call is lost on the way: its picture rests, both are told, the voices go on; on a good line it comes back by itself."""
    on(1); back(); emu.adb('root', ok=False); time.sleep(4); assert 'uid=0' in sh('id', ok=False), 'no root here: no weak line can be made'
    loss = 'OUTPUT -p udp ! --dport 53 -m statistic --mode random --probability 0.25 -j DROP'
    try:
        sh(f'iptables -I {loss}; ip6tables -I {loss}'); print(sh('iptables -L OUTPUT -v -n | head -4'), flush=True)
        _until(2, 'Weak connection, picture paused', 90); pair('two-weak-1-rests'); _until(1, 'but your picture is paused', 30, touch=True); print(sh('iptables -L OUTPUT -v -n | head -4'), flush=True)
        time.sleep(20); pair('two-weak-2-stays'); _until(2, 'Weak connection, picture paused', 5)
    finally: on(1); sh(f'iptables -D {loss}; ip6tables -D {loss}', ok=False)
    _until(2, 'picture paused', 120, there=False); time.sleep(4); pair('two-weak-3-back'); time.sleep(25); pair('two-weak-4-whole')
def spare():
    """The first phone wants video only on Wi-Fi; chosen before the call."""
    on(1); e2e.section(A, 'Calls'); e2e.down('Video only on Wi-Fi'); tap('Video only on Wi-Fi'); time.sleep(1); pair('two-wifi-1-chosen')
def wifi():
    """Off the Wi-Fi the call goes on with the voices, back on it both pictures come by themselves."""
    on(1)
    try:
        sh('svc wifi disable'); end = time.time() + 60
        while time.time() < end and not any('Video only on Wi-Fi' in x for x in words()): time.sleep(1)
        pair('two-wifi-2-mobile'); time.sleep(12); pair('two-wifi-3-voices'); assert any('Video only on Wi-Fi' in x for x in words()), words(); assert not any('Call ended' in x for x in words()), 'the call broke'
        _until(2, 'without video now', 30)
    finally: on(1); sh('svc wifi enable')
    end = time.time() + 90
    while time.time() < end and any('Video only on Wi-Fi' in x for x in words()): time.sleep(1)
    _until(2, 'without video now', 60, there=False); time.sleep(6); pair('two-wifi-4-back'); on(1); assert not any('Video only on Wi-Fi' in x or 'Call ended' in x for x in words()), words()

def table():
    on(1)
    if not find('Play a game together'): knob('More', 'Play a game together') # another step came between and closed the sheet
    tap('Play a game together'); time.sleep(1.2); pair('two-4-choice'); tap('Homeward', exact=True); time.sleep(3); pair('two-5-asked')
    on(2); see('Join', 40, True); tap('Join', exact=True); time.sleep(1.5); pair('two-6-sits'); time.sleep(5); pair('two-7-table'); faces('at the table')
def play():
    for i in range(6):
        for n in (1, 2):
            on(n)
            if not find('Roll', exact=True): continue
            tap('Roll', exact=True); time.sleep(.5); pair(f'two-8-{i}{n}-rolls'); time.sleep(2.2)
            if find('Move here', exact=True): tap('Move here', exact=True); time.sleep(.5); pair(f'two-8-{i}{n}-moves'); time.sleep(1.5)
    faces('after some turns'); pair('two-9-played')
def states():
    """A face made large, a camera switched off and on, the app left and opened again."""
    on(1); tap('Contact, in the call'); time.sleep(1.5); pair('two-10-large'); time.sleep(4); faces('after the large face') # it grows small again by itself after 2.5 s: a back here would leave the table
    on(2); tap('Stop video', exact=True); time.sleep(3); pair('two-11-camera-off'); tap('Video', exact=True); time.sleep(4); faces('camera on again')
    on(1); sh('input keyevent 3'); time.sleep(3); pair('two-12-left'); e2e.front(A); time.sleep(3); pair('two-13-back'); print('after coming back:', words()[:20])
def end():
    """The call ends; the game stays."""
    on(1); e2e.front(A); tap('End the call'); time.sleep(4); pair('two-14-call-ended'); print('game after the call:', words()[:24])
    assert any('Homeward' in w or 'Game board' in w for w in words()), 'the table is gone with the call'

if __name__ == '__main__':
    os.makedirs(emu.OUT, exist_ok=True); bad = []
    wanted = os.environ.get('STEPS', '').partition(':')[2].split(',')
    if 'choose' in wanted: # recording calls: the phones have ears, and a voice before each
        import record
        for k in ('choose', 'tape', 'bare', 'film', 'listen', 'file', 'cut'): globals()[k] = getattr(record, k)
        if 'quiet' not in wanted: record.voices()
        if 'film' in wanted: A = e2e.A = e2e.ID + '.debug'; e2e.REL = e2e.DBG
    def step(name, f):
        t = time.time(); print('==', name, flush=True)
        try: f(); print('   ok', round(time.time() - t), 's', flush=True); return True
        except BaseException as x:
            bad.append(name); traceback.print_exc(limit=3)
            try: pair('FAIL-' + name)
            except Exception: pass
            both(lambda n: print('   phone', n, words()[:36], flush=True)); return False
    for n, (avd, port, who) in PHONES.items(): on(n); emu.start(avd, port, f'videofile:{PEOPLE}/{who}.mp4' if PEOPLE else None, ear=record.ear(n) if 'choose' in wanted and 'quiet' not in wanted else None); 'choose' in wanted and 'quiet' not in wanted and record.hears(port)
    size, _, dpi = os.environ.get('SIZE', '720x1560/300').partition('/')
    def ready(n):
        sh(f"wm size {size}; wm density {dpi or 300}; cmd uimode night {'yes' if os.environ.get('DARK') == 'true' else 'no'}; svc power stayon true; settings put system accelerometer_rotation 0; settings put global hide_error_dialogs 1; settings put global window_animation_scale 0; settings put global transition_animation_scale 0")
        print(emu.adb('install', '-r', '-t', e2e.REL, t=300).splitlines()[-1])
    both(ready); both(lambda n: emu.calm(180))
    if step('join', join) and step('connect', connect):
        for n in os.environ.get('STEPS', '').partition(':')[2].split(','):
            if n in ('join', 'connect', 'quiet'): continue # done already; once more would throw the account of the first phone away
            if not step(n, globals()[n]) and n in ('call', 'table'): break
    for n in (1, 2): on(n); step(f'wipe {n}', lambda: e2e.wipe(A))
    def last(n):
        c = [l for l in emu.crashes() if 'relay' in l or e2e.ID in l]; print('crashes on phone', n, len(c)); print('\n'.join(c[:30])); bad.extend(c[:1]); emu.stop()
    both(last); print('not right:', bad or 'nothing'); sys.exit(1 if bad else 0)
