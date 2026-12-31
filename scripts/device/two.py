"""Two people on two phones: two emulators on one computer, the same app on both, each with its own person before the camera.
STEPS="two:call,table,play,states,end" python3 two.py; two:spare,call,weak,wifi for "Video only on Wi-Fi" and a weak line. On one phone Android holds one of two calls, so only this shows a call as it is."""
import os, re, sys, threading, time, traceback
import emu, e2e
from emu import sh, see, tap, shot, words, find, back, nodes
from PIL import Image

A = e2e.A
OLD = '' # the app of an older build, for the second phone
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
    SPOT['Stop video'] = (SPOT['Stop video'][0], SPOT['End'][1]) # it is read out for the whole button, the others for the name under it; all circles stand on one line
FOOT = {1: 0, 2: 0} # how much lower the buttons stand on this phone than on the first: a phone may keep more room for its own bar below
def lit(n=1):
    """Are the buttons shown? The red of End says so."""
    import io
    r, g, b = Image.open(io.BytesIO(emu.adb('exec-out', 'screencap -p', raw=True))).convert('RGB').getpixel((SPOT['End'][0], SPOT['End'][1] + FOOT[n])); return r > 140 and g < 80 and b < 80
def bars():
    for _ in range(8):
        if lit(): return
        w, h = map(int, sh('wm size').split()[-1].split('x')); sh(f'input tap {w // 2} {h // 2}'); time.sleep(.5)
    shot('FAIL-bars'); raise AssertionError('the buttons of the call do not come back when the video is touched')
def knob(name, then):
    """Touches a button of the running call and waits for what it opens. The buttons step aside after four seconds, and a look at the screen takes about
    as long: so they are left to go first, then called back by a touch and used at once, both in one go on the phone."""
    w, h = map(int, sh('wm size').split()[-1].split('x'))
    for again in range(5):
        end = time.time() + 15
        while lit() and time.time() < end: time.sleep(.3)
        sh(f'input tap {w // 2} {h // 2}; sleep {0.7 + again * .6:.1f}; input tap %d %d' % SPOT[name]); time.sleep(1)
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
    see('wants to connect', 40); shot('b-connect'); tap('Connect', exact=True)
    if int(sh('getprop ro.build.version.sdk')) < 27: time.sleep(12) # Android 8.0 ends an app whose window closes while a look at the screen begins (ViewRootImpl, mended in 8.1)
    see('You are connected', 60)
    on(1); e2e.home(A); see('Contact', 40, True)
def call():
    """A video call: rings on the second phone, is taken there, both see each other."""
    both(lambda n: [sh(f'pm grant {A} android.permission.{r}', ok=False) for r in ('RECORD_AUDIO', 'CAMERA')])
    on(2); e2e.home(A); on(1); e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.dial('Video call'); time.sleep(3); pair('two-1-rings'); spots()
    on(2); _take('Local User')
    time.sleep(14); pair('two-2-call'); on(2); bars(); on(1); bars(); pair('two-2-call-buttons')
    knob('More', 'Play a game together'); pair('two-3-more'); print('more:', words()[:16])
    time.sleep(6); pair('two-3-more-later'); see('Play a game together', 5, True) # it stays until it is closed
def _take(by):
    """The phone that is chosen now answers the call that comes."""
    end = time.time() + 32; shade = False # with the app open the call fills the screen (Accept), else Android tells of it (Answer, Video)
    while time.time() < end:
        n = nodes(); k = next((x for x in n if x[0] == 'Accept' or x[0] == 'ANSWER' or (x[0] or '').startswith(('\u2068Answer', '\u2068Video'))), None)
        if k: b = k[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); print('answered by', k[0], flush=True); break
        if not shade and not any(by in (x[0] or '') and 'call' in ' '.join(y[0] or '' for y in n).lower() for x in n): sh('cmd statusbar expand-notifications'); shade = True
        time.sleep(.5)
    else: raise AssertionError(f'nothing to answer with: {words()[:30]}')
CLOTHES = {'Contact': (193, 80, 58), 'Local User': (61, 91, 165)} # what the two wear in front of their pretended cameras
def _screen():
    import io
    return Image.open(io.BytesIO(emu.adb('exec-out', 'screencap -p', raw=True))).convert('RGB')
def _sees(n, who, seconds=40):
    """Phone [n] shows [who] on the whole screen, known by the clothes. Over a running picture no words can be read: the time in the call changes every second, and the reader waits for a screen that stands still."""
    on(n); end = time.time() + seconds
    while True:
        x = _screen(); c = x.getpixel((x.width // 5, x.height * 9 // 10))
        if all(abs(a - b) < 40 for a, b in zip(c, CLOTHES[who])): return x
        if time.time() > end: shot(f'FAIL-sees-{n}'); raise AssertionError(f'phone {n} does not show {who}: {c} where the clothes are')
        time.sleep(1)
def _moves(n, who):
    """The other person is seen there and moves: the middle of the screen is not the same a second later. My own small picture stands at the edge and does not count."""
    from PIL import ImageChops, ImageStat
    def middle(x): return x.convert('L').crop((x.width // 20, x.height // 4, x.width * 6 // 10, x.height * 6 // 10))
    a = middle(_sees(n, who)); seen = []
    for _ in range(8): time.sleep(1); b = middle(_screen()); seen.append(round(ImageStat.Stat(ImageChops.difference(a, b)).mean[0], 2)); a = b
    print('phone', n, 'sees', who, 'move:', seen, flush=True); assert sum(x > .1 for x in seen) >= 4, f'phone {n}: the picture of {who} stands still: {seen}'
def old():
    """The newest app on the first phone and an older one on the second: STEPS="two:older51980190964,old". Each calls the other with a picture, and both pictures run."""
    assert OLD, 'both phones have the newest app: name the older build before this step, as older51980190964'
    both(lambda n: [sh(f'pm grant {A} android.permission.{r}', ok=False) for r in ('RECORD_AUDIO', 'CAMERA')])
    for a, b, who, by, name in ((1, 2, 'Contact', 'Local User', 'new-calls'), (2, 1, 'Local User', 'Contact', 'old-calls')):
        on(b); e2e.home(A); on(a); e2e.home(A); tap(who, exact=True); time.sleep(1.5); e2e.dial('Video call'); time.sleep(3); spots()
        on(b); _take(by); time.sleep(10)
        _moves(a, who); _moves(b, by); pair(f'two-old-{name}')
        x = _sees(a, who); sh(f'input tap {x.width // 2} {x.height // 2}; sleep 0.7; input tap %d %d' % SPOT['End']); time.sleep(4)
        for n in (1, 2):
            on(n); end = time.time() + 30
            while not (w := words()) or any('Video of ' in x for x in w): assert time.time() < end, f'phone {n}: the call is still there after the end, or nothing can be read: {w}'; time.sleep(1)
            print('phone', n, 'after the call:', w[:6], flush=True)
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
def stalls():
    """How long one picture takes at worst when a table is opened inside a video call, three times from cold and with another game each time: the numbers of two versions of the app
    can be put beside each other. One look alone says nothing, the machine is never twice as fast."""
    for turn, game in enumerate(('Homeward', 'Beadfall', 'Hemline'), 1):
        both(lambda n: [sh(f'am force-stop {A}', ok=False), sh(f'su 0 rm -rf /data/user/0/{A}/code_cache', ok=False), sh('logcat -G 16M; logcat -c', ok=False)]); time.sleep(3)
        try:
            call(); both(lambda n: sh('logcat -c', ok=False)); on(1)
            if not find('Play a game together'): knob('More', 'Play a game together')
            tap('Play a game together'); time.sleep(1.2); e2e.down(game, exact=True); tap(game, exact=True)
            on(2); see('Join', 60, True); tap('Join', exact=True); began = time.time(); there = {}
            while time.time() - began < 60 and len(there) < 2:
                for n in (1, 2):
                    on(n)
                    if n not in there and sum('in the call' in x for x in words()) > 1: there[n] = round(time.time() - began)
            print(f'turn {turn}, {game}: both faces after {there} s', flush=True)
        except AssertionError as x: print(f'turn {turn}, {game}: NOT THERE, {str(x)[:300]}', flush=True)
        for n in (1, 2):
            on(n); t = sh('logcat -d -v brief', ok=False); ms = sorted((int(x) for x in re.findall(r'Davey! duration=(\d+)ms', t)), reverse=True)
            print(f'STALL turn {turn} phone {n}: longest {ms[:4]} ms, {sum(x > 2000 for x in ms)} over 2 s, stood still: {t.count("ANR in " + A)}', flush=True)
        pair(f'two-stall-{turn}')
def hushword():
    """A whole game of Hushword on two phones with half a minute for each guess, and again and again somebody lets the time run out: no word stands there that no hand has typed."""
    import fourwords, games
    on(1); games.play(A); e2e.down('Hushword', exact=True); tap('Hushword', exact=True); time.sleep(1); games.rules('30 s', 'Mixed'); e2e.down('Contact', exact=True); tap('Contact', exact=True); time.sleep(2)
    on(2); e2e.home(A); tap('Local User', exact=True); time.sleep(2); tap('Join', exact=True); time.sleep(3)
    on(1); pair('two-hushword-lobby'); games.start_game()
    pair('two-hushword-open') # one picture only: the first half minute runs already
    fourwords.hurried(1, 2, on, lambda name: pair('two-' + name)); time.sleep(3); pair('two-hushword-end')
def _film(n, name, seconds):
    """Films phone [n] in the background; gives what waits for the end and fetches the film."""
    import subprocess
    p = subprocess.Popen([emu.SDK + 'platform-tools/adb' + emu.EXE, '-s', f'emulator-{PHONES[n][1]}', 'shell', f'screenrecord --time-limit {seconds} --size 480x1040 --bit-rate 3000000 /sdcard/{name}.mp4'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, **emu.QUIET)
    began = time.time()
    def done():
        p.wait(timeout=seconds + 40); time.sleep(1); on(n); emu.adb('pull', f'/sdcard/{name}.mp4', f'{emu.OUT}{name}.mp4'); sh(f'rm /sdcard/{name}.mp4', ok=False); return began
    return done
def _sheets(name, a, b, joined):
    """What both phones showed: twice a second side by side, and the second phone ten times a second from the touch on Join on."""
    import subprocess
    films = [f'{emu.OUT}{name}-{n}.mp4' for n in (1, 2)]
    def cut(*x): r = subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', *x], capture_output=True, text=True); assert not r.returncode, r.stderr[-300:]
    late = max(0, a - b), max(0, b - a) # both films from the same moment on
    cut('-ss', f'{late[1]:.2f}', '-i', films[0], '-ss', f'{late[0]:.2f}', '-i', films[1], '-filter_complex', '[0:v]fps=2,scale=480:-2,setpts=N/TB[x];[1:v]fps=2,scale=480:-2,setpts=N/TB[y];[x][y]hstack=inputs=2:shortest=1', '-fps_mode', 'passthrough', f'{emu.OUT}{name}-%02d.png')
    cut('-ss', f'{max(0, joined - b - .3):.2f}', '-t', '8', '-i', films[1], '-vf', 'fps=10,scale=160:-2,tile=16x5:padding=4:color=magenta', '-frames:v', '1', f'{emu.OUT}{name}-join.png')
    # The call stays in sight until its table is drawn: a phone that goes black in between had shown nothing of its own.
    dark = subprocess.run(['ffmpeg', '-i', films[1], '-vf', 'blackdetect=d=0.3:pix_th=0.10', '-an', '-f', 'null', '-'], capture_output=True, text=True).stderr
    dark = [float(x) for x in re.findall(r'black_duration:([0-9.]+)', dark)]; print('   black on the way to the table, seconds:', dark, flush=True); BLACK.append((name, dark))
BLACK = []
def _began(kind, join, seconds=20):
    """The first phone asks to a game in the call, the second joins in the way [join]; both are filmed from there until the board is free."""
    on(1)
    if not any('Play a game together' in w for w in words()):
        if not _calling(): _line()
        knob('More', 'Play a game together')
    tap('Play a game together'); time.sleep(1.2)
    for _ in range(5):
        if find(kind, exact=True): break
        emu.swipe(360, 1300, 360, 800, 300); time.sleep(.8)
    tap(kind, exact=True); time.sleep(5); pair(f'begin-{kind}-1-asked'); print('   the host sees:', words()[:24], flush=True)
    seen = ' | '.join(words()); assert any(x in seen for x in ('game begins', 'asked to this table', 'Waiting for')), f'the host is not told what is waited for: {seen}'
    on(2); spot = join(kind); f1, f2 = _film(1, f'begin-{kind}-1', seconds), _film(2, f'begin-{kind}-2', seconds); time.sleep(2)
    on(2); sh('logcat -G 8M; logcat -b all -c', ok=False); joined = time.time(); sh(f'input tap {spot[0]} {spot[1]}'); a, b = f1(), f2(); on(2); _log(f'begin-{kind}'); _sheets(f'begin-{kind}', a, b, joined)
    faces(f'{kind}, after the opening'); pair(f'begin-{kind}-2-free')
    for n in (1, 2): on(n); w = ' | '.join(words()); print('   phone', n, w[:500], flush=True); assert 'begins when' not in w and 'Join' not in w.split(' | '), f'phone {n}: the game did not begin'
def _calling():
    """Is the page of the call in front on the phone that is chosen now?"""
    return '.calls.CallActivity' in sh("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'", ok=False)
def _middle(t):
    b = see(t, 40, True)[3]; return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
def _left(kind):
    """Both leave the table of the game that is over for this step: the page of the call comes back, and the next game can be made there."""
    for n in (1, 2):
        on(n); e2e.front(A); time.sleep(n * 2); tap('More', exact=True); time.sleep(1); what = next(x for x in ('Resign', 'Leave table', 'Remove game') if find(x, exact=True)); tap(what, exact=True); time.sleep(1)
        if what != 'Remove game': tap(what.split()[0], exact=True)
        time.sleep(4); print('   phone', n, 'left', kind, 'by', what, '; the call in front:', _calling(), flush=True)
    pair(f'begin-{kind}-3-left')
def _log(name):
    """What Android said about the windows on the way to the table: when the page was started, drawn, and shown."""
    said = [x[:900 if 'Davey' in x else 260] for x in sh('logcat -d -b all -v time', ok=False).splitlines() if re.search(r'SurfaceSyncGroup|Displayed|Davey|Skipped|wm_\w+.*relay|START u0.*relay', x)]
    open(f'{emu.OUT}LOG-{name}.txt', 'w', encoding='utf-8').write('\n'.join(said)); print('   shown before it was drawn:', [x[6:18] + x[-110:] for x in said if 'transaction ready' in x], flush=True)
def begin():
    """Three games in one video call, each begun together, and joined in three ways: on the page of the call, on the line of the call over the chats, in the notification."""
    _began('Homeward', lambda kind: _middle('Join'))
    def line(kind): e2e.home(A); return _middle('Join')
    _left('Homeward'); on(2); e2e.home(A); on(1); _began('Rosewood', line)
    def note(kind): # the notification is folded: a touch on it joins as its button does. The clock of the call beside it runs, and the reader of the screen may wait for rest in vain: then its place is known from pictures
        import shade
        time.sleep(1); shade.panel(); time.sleep(2); shot(f'begin-{kind}-1-shade'); b = shade.there(f'Local User wants to play {kind}', 15); w, h = map(int, sh('wm size').split()[-1].split('x')); print('   the notification stands at', b, flush=True)
        return ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2) if b else (int(w * .42), int(h * .525))
    _left('Rosewood'); on(2); e2e.home(A); sh('input keyevent 3'); on(1); _began('Shades', note)
    print('   black on the way:', BLACK, flush=True) # no fault by itself: a first picture that takes the painted graphics of two phones on one machine more than a second is shown black by Android (52378937225: 6.2 s of 7 in libEGL_emulation)
def _drops():
    """Beadfall, played to its end: each phone drops on a thread of its own until four hang there."""
    for _ in range(24):
        for n in (1, 2):
            on(n)
            if find('Play again', exact=True) or find('Ask for another round', exact=True): time.sleep(4); return
            if find('Your turn', exact=True): b = see(f'Thread {n + 1}')[3]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(2.2)
    pair('FAIL-drops'); raise AssertionError(f'the game does not end: {words()}')
def _incall(n, what):
    """The page of the call on phone [n] shows nothing of a table, and its More offers a new game and no way back."""
    on(n); end = time.time() + 20
    while not _calling() and time.time() < end: time.sleep(.5)
    assert _calling(), f'{what}: the page of the call is not in front on phone {n}'
    time.sleep(3); w = words(); assert not any('Back to the' in x or 'At the table' in x for x in w), f'{what}, phone {n}: {w}'
def _offers(n, name):
    for again in range(5):
        _press(n, 'More'); time.sleep(1.4)
        if find('Play a game together'): break
    w = words(); shot(name); assert find('Play a game together') and not any('Back to the' in x for x in w), f'phone {n}: {w}'
def again():
    """The owner's way: a game from More, played, "Play again", played, both leave its page. The call shows nothing of it any more, and a new game of another kind is made, by the other one."""
    on(1); knob('More', 'Play a game together'); tap('Play a game together'); time.sleep(1.2)
    for _ in range(5):
        if find('Beadfall', exact=True): break
        emu.swipe(360, 1300, 360, 800, 300); time.sleep(.8)
    tap('Beadfall', exact=True); on(2); see('Join', 40, True); tap('Join', exact=True); time.sleep(14); pair('again-1-begun')
    on(1); see('Thread 2', 30); _drops(); pair('again-2-over')
    on(1); tap('Play again', exact=True); time.sleep(9); pair('again-3-second-round'); see('Thread 2', 30); _drops(); pair('again-4-over-again')
    on(1); tap('Back', exact=True); on(2); back(); time.sleep(3)
    for n in (1, 2): _incall(n, 'both left the table')
    pair('again-5-in-the-call')
    _offers(1, 'again-6-more-1'); on(1); back(); time.sleep(1); _offers(2, 'again-6-more-2')
    on(2); tap('Play a game together'); time.sleep(1.2); shot('again-7-games')
    for _ in range(5):
        if find('Hemline', exact=True): break
        emu.swipe(360, 1300, 360, 800, 300); time.sleep(.8)
    tap('Hemline', exact=True); on(1); see('Join', 40, True); pair('again-8-asked'); tap('Join', exact=True); time.sleep(14); pair('again-9-new-game')
    for n in (1, 2): on(n); w = ' | '.join(words()); print('   phone', n, w[:300], flush=True); assert 'Hemline' in w and 'Join' not in w.split(' | '), f'phone {n}: {w}'
    faces('at the new game')
def play():
    for i in range(6):
        for n in (1, 2):
            on(n)
            if not find('Roll', exact=True): continue
            tap('Roll', exact=True); time.sleep(.5); pair(f'two-8-{i}{n}-rolls'); time.sleep(2.2)
            if find('Move here', exact=True): tap('Move here', exact=True); time.sleep(.5); pair(f'two-8-{i}{n}-moves'); time.sleep(1.5)
    faces('after some turns'); pair('two-9-played')
def cards():
    """A whole game of Shades on two phones: only cards are touched. There is no key to draw or to pass, and the game goes on all the same, to its end."""
    import games
    on(1); games.play(A); games.down('Shades', exact=True); tap('Shades', exact=True); time.sleep(1.5); tap('Contact', exact=True); time.sleep(2); shot('cards-0-lobby')
    on(2); e2e.home(A); tap('Local User', exact=True); time.sleep(2); see('Join', 30, True); games.at(max((n[3] for n in nodes() if 'Join' in (n[1], n[2])), key=lambda b: b[1])); time.sleep(2)
    on(1); games.start_game(); time.sleep(9); pair('cards-1-first')
    for n in (1, 2): on(n); e2e.maybe('Skip', 3)
    did = {}; still = 0; last = None; end = time.time() + 900; seen = set()
    def count(k): did[k] = did.get(k, 0) + 1
    def touch(node): b = node[3]; sh(f'input tap {b[0] + (b[2] - b[0]) // 4} {(b[1] + b[3]) // 2}')
    while time.time() < end:
        said = []
        for n in (1, 2):
            on(n); there = nodes(); w = [x for m in there for x in (m[1], m[2]) if x]; said += w
            assert not {'Draw a card', 'Draw', 'Pass'} & set(w), f'phone {n} has a key to draw or to pass: {w}'
            if 'Play again' in w: pair('cards-9-end'); print('   a whole game, touched:', did, w[:14], flush=True); assert did.get('card', 0) >= 5, did; return
            if any('Nothing fits' in x for x in w): count('nothing fits, seen')
            mine = [m for m in there if 'can be played' in (m[2] or '')]
            if not mine: continue
            drawn = [m for m in mine if 'just drawn' in m[2]]
            called = [m for m in there if 'Last card!' in (m[1], m[2])] # touched where it was just seen: to read the screen again takes longer than an offered card lies there
            if called: touch(called[-1]); count('last card'); time.sleep(.3)
            touch((drawn or mine)[0]); count('drawn card' if drawn else 'card'); time.sleep(.5); name = (drawn or mine)[0][2].split(',')[0]
            kind = next((k for k in ('Skip', 'Reverse', 'Draw two', 'Wild draw four', 'Wild') if k in name), '')
            if name.startswith('Wild') and find('Blue', exact=True): pair(f'cards-3-{name}-colours'); tap('Blue', exact=True); time.sleep(.4)
            if kind and kind not in seen: seen.add(kind); pair(f'cards-4-{kind}')
        now = [x for x in said if 'left' in x or 'cards' in x or ', can be played' in x or 'On the pile' in x]
        still = still + 1 if now == last else 0; last = now
        assert still < 25, f'the game stands still: {said}'
    raise AssertionError(f'no end after 15 minutes: {did}')
def states():
    """A face made large, a camera switched off and on, the app left and opened again."""
    on(1); tap('Contact, in the call'); time.sleep(1.5); pair('two-10-large'); time.sleep(4); faces('after the large face') # it grows small again by itself after 2.5 s: a back here would leave the table
    on(2); tap('Stop video', exact=True); time.sleep(3); pair('two-11-camera-off')
    on(1); sh('input keyevent 3'); _is(1, False, True, 'the table left, nobody to be seen'); e2e.front(A); _is(1, True, True, 'back at the table') # without a small window, for nobody else is seen
    on(2); tap('Video', exact=True); time.sleep(4); faces('camera on again')
    on(1); sh('input keyevent 3'); time.sleep(3); pair('two-12-left'); e2e.front(A); time.sleep(3); pair('two-13-back'); print('after coming back:', words()[:20])
def _uses(n):
    """Whether the app on phone [n] holds the camera and the microphone right now, as Android itself knows it: what its green dot goes by."""
    on(n); return tuple('running' in sh(f'cmd appops get {A} {op}', ok=False) for op in ('CAMERA', 'RECORD_AUDIO'))
def _is(n, camera, mic, what, seconds=10, stays=3):
    """Camera and microphone of phone [n] are so within [seconds], and stay so."""
    t = time.time()
    while (got := _uses(n)) != (camera, mic) and time.time() - t < seconds: time.sleep(.3)
    took = round(time.time() - t, 1); seen = [got]
    for _ in range(stays): time.sleep(1); seen.append(_uses(n))
    print(f'phone {n}, {what}: camera {got[0]}, microphone {got[1]} after {took} s', flush=True)
    if any(x != (camera, mic) for x in seen): print(sh(f'cmd appops get {A} CAMERA; cmd appops get {A} RECORD_AUDIO; dumpsys media.camera | grep -A4 "Active Camera Clients"', ok=False), flush=True); raise AssertionError(f'phone {n}, {what}: camera, microphone {seen}, not {(camera, mic)}')
def _press(n, name):
    """A round button of a call whose picture runs: the buttons go first, are called back by a touch and used at once."""
    on(n); w, h = map(int, sh('wm size').split()[-1].split('x')); end = time.time() + 15
    while lit(n) and time.time() < end: time.sleep(.3)
    x, y = SPOT[name]; sh(f'input tap {w // 2} {h // 2}; sleep 0.7; input tap {x} {y + FOOT[n]}')
def _ring(kind):
    on(2); e2e.home(A); on(1); e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.dial(kind)
def _over(what):
    for n in (1, 2): _is(n, False, False, what, 6)
    for n in (1, 2): _until_quiet(n)
def _until_quiet(n):
    on(n); end = time.time() + 30
    while any('Video of ' in x or x == 'End' for x in words()) and time.time() < end: time.sleep(1)
def strict():
    """Nothing of a phone is open that the call does not need: Android itself is asked who holds camera and microphone, before the answer, during it, away from it and after it."""
    both(lambda n: [sh(f'pm grant {A} android.permission.{r}', ok=False) for r in ('RECORD_AUDIO', 'CAMERA')])
    both(lambda n: _is(n, False, False, 'before any call'))
    _ring('Voice call'); time.sleep(3); _is(2, False, False, 'a voice call rings'); _is(1, False, _uses(1)[1], 'who calls'); on(2); _take('Local User'); time.sleep(6)
    for n in (1, 2): _is(n, False, True, 'a voice call', stays=5)
    for n in (1, 2): on(n); FOOT[n] = see('End', 15, True)[3][1]
    FOOT[2] -= FOOT[1]; FOOT[1] = 0; print('the buttons of phone 2 stand', FOOT[2], 'lower than those of phone 1', flush=True)
    pair('two-strict-1-voice'); on(1); tap('Mute', exact=True); see('Unmute', 10); sh('input keyevent 3'); time.sleep(2); _line(); see('Unmute', 15); pair('two-strict-2-muted')
    on(1); tap('End', exact=True); _over('a voice call is over')
    for k in range(3): # ended while it rings, a little later each time
        _ring('Video call'); see('End', 15, True); time.sleep(k * 1.2); on(1); tap('End', exact=True); _over(f'a video call ended while it rang, {k + 1}')
    _ring('Video call'); time.sleep(3); spots(); on(2); _take('Local User'); on(1); sh('input tap %d %d' % SPOT['End']); time.sleep(.5)
    if any(_uses(1)): _press(1, 'End') # the touch only brought the buttons back
    _over('a video call ended right after the answer')
    _ring('Video call'); time.sleep(3); spots(); _is(2, False, False, 'a video call rings'); on(2); _take('Local User'); time.sleep(12)
    for n in (1, 2): _is(n, True, True, 'a video call', stays=5)
    _press(2, 'Stop video'); _is(2, False, True, 'the camera switched off', stays=5); time.sleep(2); pair('two-strict-3-one-camera')
    on(1); sh('input keyevent 3'); _is(1, False, True, 'the app left, nobody to be seen', stays=5); pair('two-strict-4-left')
    _line(); _is(1, True, True, 'back on the page'); time.sleep(2); pair('two-strict-5-back')
    on(1); sh('input keyevent 223'); _is(1, False, True, 'the screen dark', stays=5); sh('input keyevent 224; wm dismiss-keyguard', ok=False); time.sleep(2); _is(1, True, True, 'the screen lit'); pair('two-strict-6-lit')
    _press(1, 'End'); _over('a video call is over')
def gap():
    """Phone 2 leaves the Wi-Fi in the very moment it answers, each time a little later: what it says just then is lost. The call comes about all the same.
    Then phone 1 leaves it in the moment it hangs up: phone 2 hears of it, and does not sit in a call that is over."""
    import re
    both(lambda n: sh(f'pm grant {A} android.permission.RECORD_AUDIO', ok=False)); bad = []
    def wifi_on(n):
        on(n); sh('svc wifi enable'); end = time.time() + 60
        while 'is connected to' not in sh('cmd wifi status', ok=False) and time.time() < end: time.sleep(1)
        time.sleep(4) # and the line to the service with it
    try:
        for after in ('0', '0.1', '0.3', '0.8', '1.5', '3'):
            wifi_on(1); wifi_on(2); _ring('Voice call'); on(2); b = see('Accept', 40, True)[3]; t = time.time()
            sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}; sleep {after}; svc wifi disable'); on_since = {}
            while time.time() - t < 45 and len(on_since) < 2:
                for n in (1, 2):
                    on(n)
                    if n not in on_since and any(re.fullmatch(r'\d+:\d\d', x) for x in words()): on_since[n] = round(time.time() - t, 1)
            print(f'   answered, the Wi-Fi gone {after} s later: in the call after', on_since, 's', flush=True)
            if len(on_since) < 2: pair(f'FAIL-gap-{after}'); bad.append(f'answered, {after} s'); print('   there is:', words()[:12], flush=True)
            time.sleep(3); both(lambda n: bad.append(f'{after} s: phone {n} is out again') if len(on_since) == 2 and not any(re.fullmatch(r'\d+:\d\d', x) for x in words()) else None)
            if after == '0.3': pair('two-gap-in-the-call')
            on(1)
            if find('End', exact=True): b = find('End', exact=True)[3]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}; sleep {after}; svc wifi disable'); t = time.time()
            took = {}
            while time.time() - t < 60 and len(took) < 2:
                for n in (1, 2):
                    if n not in took and not _uses(n)[1]: took[n] = round(time.time() - t, 1)
            print(f'   hung up, the Wi-Fi gone {after} s later: microphone off after', took, 's', flush=True)
            if took.get(1, 99) > 10 or took.get(2, 99) > 20: bad.append(f'hung up, {after} s: {took}')
            for n in (1, 2): _until_quiet(n)
    finally: both(lambda n: sh('svc wifi enable', ok=False))
    assert not bad, bad
def _line():
    """Back to the call by the line at the top of the app."""
    on(1); e2e.front(A); time.sleep(1); w, h = map(int, sh('wm size').split()[-1].split('x')); b = next((x[3] for x in nodes() if (x[0] or '').startswith('Contact') and x[3][3] < h * .12), (w // 3, 70, w * 2 // 3, 110))
    sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(2)

def end():
    """The call ends; the game stays."""
    on(1); e2e.front(A); tap('End the call'); time.sleep(4); pair('two-14-call-ended'); print('game after the call:', words()[:24])
    assert any('Homeward' in w or 'Game board' in w for w in words()), 'the table is gone with the call'
def calling(f):
    """A call as the notifications tell of it, on a phone that shows another app or lies there locked: scripts/device/shade.py."""
    import shade; shade.phone = on
    both(lambda n: [sh(f'pm grant {A} android.permission.{r}', ok=False) for r in ('RECORD_AUDIO', 'CAMERA', 'POST_NOTIFICATIONS')])
    try: getattr(shade, f)()
    finally: shade.lasts(0) # what comes down goes as soon as usual again
def headsup(): calling('headsup')
def panels(): calling('panels')
def answers(): calling('answers')
def leaves(): calling('leaves')
def first(): calling('first')
def signs(): calling('signs')
def stillness(): calling('stillness')
def ended(): calling('ended')
def onhold(): calling('onhold')
def onholds(): calling('onholds')
def frozen(): calling('frozen')
def locked(): calling('locked')
def msglooks(): calling('msglooks')
def msgreply(): calling('msgreply')
def msgread(): calling('msgread')
def msgchats(): calling('msgchats')
def msgphoto(): calling('msgphoto')
def msghidden(): calling('msghidden')
def msgrow(): calling('msgrow')
def elsewhere():
    """Phone 2 lets it be known when its person is in another call, and takes an ordinary one: phone 1 sees it in the list, in the chat and before calling, and it goes when the call is over.
    First with the app of phone 2 in front, then left for so long that its line is closed: there the phone is asked when somebody opens the chat."""
    WORDS = 'On another call'
    ringing = lambda: 'mCallState=1' in sh('dumpsys telephony.registry'); there = lambda: find(WORDS) or None; gone = lambda: True if not find(WORDS) else None
    on(2); e2e.section(A, 'Privacy'); see('What others see'); tap(WORDS, exact=True); time.sleep(1.5); shot('elsewhere-1-setting'); e2e.home(A)
    def takes(what):
        on(2); emu.adb('emu', 'gsm', 'call', '5550100'); until(f'{what}: the phone rings', lambda: ringing() or None, 25); time.sleep(2); sh('input keyevent 5'); until(f'{what}: it is taken', lambda: not ringing() or None, 15)
    def ends(): on(2); emu.adb('emu', 'gsm', 'cancel', '5550100', ok=False)
    try:
        on(1); e2e.home(A); takes('in front'); on(1); t = time.time(); until('the list says it', there, 30); print(f'  seen in the list after {time.time() - t:.0f} s', flush=True); shot('elsewhere-2-list')
        tap('Contact', exact=True); time.sleep(2); see(WORDS); time.sleep(2); pair('elsewhere-3-chat'); tap('Voice call', exact=True); see('They are on another call'); shot('elsewhere-4-before'); tap('Not now', exact=True)
    finally: ends()
    on(1); t = time.time(); until('it goes when the call is over', gone, 40); print(f'  gone after {time.time() - t:.0f} s', flush=True); time.sleep(1); shot('elsewhere-5-over'); e2e.home(A)
    on(2); sh('input keyevent 3'); time.sleep(60)
    try:
        takes('left'); time.sleep(5); on(1); tap('Contact', exact=True); t = time.time(); until('a phone whose app was left says it as well', there, 60); print(f'  the app was left: seen after {time.time() - t:.0f} s', flush=True); time.sleep(2); shot('elsewhere-6-asked')
    finally: ends()
    on(1); t = time.time(); until('and it goes again', gone, 130); print(f'  the app was left: gone after {time.time() - t:.0f} s', flush=True)
def alone_():
    """Nothing of the page below shines through the black page of a photo: Android 10 drew its title over it."""
    p = _screen(); w, h = p.size; b = p.crop((int(w * .15), int(h * .05), int(w * .47), int(h * .26))).convert('L').tobytes(); lit = sum(v > 60 for v in b) / len(b)
    print('  light in the empty part above the photo:', round(lit, 4)); assert lit < .002, 'something of the page below is seen over the photo'
def journal():
    """A bucket list of two: an address in it opens the browser and ticks nothing, the rest of the row ticks; a photo and words come into its journal, on both phones, and stay when the app starts anew."""
    import album, photos
    wish = 'https://example.org/lake at sunrise'
    on(1); [photos.put(n) for n in list(photos.MADE)[:1]]; e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); tap('More', exact=True); tap('Lists, notes and reminders'); tap('New list or note'); time.sleep(1); tap('Bucket', exact=True)
    emu.write('Name', 'One day'); e2e.hide(); tap('Create', exact=True); time.sleep(1.5); emu.write('Add something', wish); tap('Add', exact=True); time.sleep(1); e2e.hide(); time.sleep(1); shot('journal-1-list')
    row = lambda: next(n for n in nodes() if 'at sunrise' in (n[1] or '') and 'EditText' not in (n[4] or ''))[3]
    front = lambda: re.findall(r'(?:mResumedActivity|topResumedActivity|ResumedActivity)[:=]\s*\S+ \S+ (\S+)/', sh('dumpsys activity activities', ok=False))
    b = row(); sh(f'input tap {b[0] + 60} {b[1] + min(30, (b[3] - b[1]) // 4)}'); time.sleep(5); f = front(); shot('journal-2-opened'); print('  in front after the address was touched:', f); assert f and not f[0].startswith(A), f
    e2e.front(A); time.sleep(1.5); see('at sunrise'); shot('journal-3-back'); assert any('0 of 1' in w for w in words()), words()
    tap('Photos and words of', 10); see('No photos or words yet'); see('Still to do'); tap('Photos, videos', exact=True); album.chosen(); emu.see('Today', 40); shot('journal-4-look'); time.sleep(4); shot('journal-4-rest'); alone_(); tap('Send', exact=True); time.sleep(3)
    see('Photo', 60, True); shot('journal-5-photo'); tap('Words', exact=True); time.sleep(1); emu.write('How was it?', 'Cold and wonderful'); tap('Save', exact=True); see('Cold and wonderful', 20); tap('Still to do'); see('Done, Today', 10); time.sleep(5); shot('journal-6-done')
    on(2); e2e.home(A); tap('Local User', exact=True); see('One day: https', 90); time.sleep(3); shot('journal-7-chat'); tap('One day: https'); see('Cold and wonderful', 30); see('Done, Today', 30); time.sleep(3); pair('journal-8-both')
    for n in (1, 2): on(n); sh(f'am force-stop {A}'); e2e.home(A); tap('Contact' if n == 1 else 'Local User', exact=True); time.sleep(1.5); tap('More', exact=True); tap('Lists, notes and reminders'); tap('One day'); see('photo or video', 30); tap('Journal', exact=True); see('Cold and wonderful', 30)
    pair('journal-9-anew')

FILE, MOST = 'archive.zip', 250_000_000 # the largest one the app lets go: Straight.LARGEST
def share_of(n):
    """How much of the file is there, as the bubble says it; None while it says something else."""
    import re
    on(n); got = [int(m.group(1)) for m in (re.match(r'(\d+) %', w) for w in words()) if m]; return got[0] if got else None
def until(what, f, s):
    end = time.time() + s
    while time.time() < end:
        x = f()
        if x is not None and x is not False: return x
        time.sleep(1)
    pair('FAIL-far-' + what.replace(' ', '-')); raise AssertionError(f'not within {s} s: {what}. There is: {words()[:30]}')
def came():
    """The bytes that lie on phone 2 by now, read from its disk: a look at the screen waits until nothing moves there, and a running share always moves."""
    on(2); x = sh(f"find /data/data/{A}/files -name '*.part' -exec stat -c %s {{}} +", ok=False).split(); return max((int(n) for n in x if n.isdigit()), default=0)
def grows(what, s=180):
    """How long it takes from now until more bytes come."""
    t = time.time(); had = came()
    while came() <= had:
        assert time.time() - t < s, f'{what}: nothing more came within {s} s, {had} bytes are there'
        time.sleep(.5)
    print(f'   {what}: more came after', round(time.time() - t, 1), 's, on top of', had, 'bytes', flush=True)
ASKED = []
def finder(host=''):
    """Answers "how do I look from outside?" (STUN) for both phones. Each emulator stands behind its own address translation on this computer, and the
    outer address of the computer leads nowhere from inside: so this tells each phone where the other one reaches it here, 10.0.2.2 and the port of its
    translation. The app asks its usual address and knows nothing of it; the way itself, through two translations, is a real one. No relay."""
    import socket, struct
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.bind((host, 3478 if not host else 0))
    def answer():
        while True:
            try: d, a = s.recvfrom(2048)
            except OSError: continue
            if len(d) < 20 or struct.unpack('>H', d[:2])[0] != 1: continue
            ASKED.append(a); where = struct.pack('>BBHI', 0, 1, a[1] ^ 0x2112, 0x0A000202 ^ 0x2112A442)
            s.sendto(struct.pack('>HH', 0x0101, 12) + d[4:20] + struct.pack('>HH', 0x0020, 8) + where, a)
    threading.Thread(target=answer, daemon=True).start(); return s.getsockname()[1]
def far():
    """A file far too large for the service goes from phone to phone. The line breaks twice: no network at all, and the app is ended. Then it is
    saved there with Android's own window, and the prints of both files are compared outside of the app."""
    def memory():
        for n in (1, 2):
            on(n); m = [l.split() for l in sh(f'dumpsys meminfo {A}', ok=False).splitlines() if 'TOTAL PSS' in l or l.strip().startswith('TOTAL ')]; print('   memory of the app on phone', n, 'in KB:', next((x for x in (m[0] if m else []) if x.isdigit()), '?'), flush=True)
    finder()
    for n in (1, 2):
        on(n); emu.adb('root', ok=False); time.sleep(4); emu.adb('wait-for-device', ok=False); time.sleep(2)
        sh('iptables -w -t nat -I OUTPUT -p udp --dport 3478 -j DNAT --to-destination 10.0.2.2:3478')
    on(1); sh(f'head -c {MOST} /dev/urandom > /sdcard/Download/{FILE}; content call --uri content://media --method scan_volume --arg external_primary', t=400)
    want = sh(f'sha256sum /sdcard/Download/{FILE}', t=120).split()[0]; print('made:', sh(f'stat -c %s /sdcard/Download/{FILE}'), 'bytes', want[:12], flush=True)
    on(2); e2e.home(A); tap('Local User', exact=True)
    on(1); e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); tap('Attach', exact=True); time.sleep(1.2); emu.swipe(360, 1300, 360, 700); time.sleep(.6); tap('Document', exact=True); time.sleep(3)
    if not find(FILE):
        for t in ('Show roots', 'Downloads'):
            if find(t): tap(t); time.sleep(2)
    tap(FILE); see('Add words', 60); shot('far-1-page'); began = time.time(); tap('Send', exact=True)
    until('the message is there', lambda: (on(2), find(FILE))[1], 240); print('the message is there after', round(time.time() - began), 's', flush=True)
    if find('Tap to load'): tap('Tap to load'); time.sleep(1); tap('Load', exact=True)
    first = until('it comes', lambda: share_of(2), 180); t0 = time.time(); print('it comes, after', round(t0 - began), 's:', first, '%', flush=True); pair('far-2-comes')
    a = until('a quarter', lambda: (lambda x: x if x is not None and x >= 25 else None)(share_of(2)), 600); t1 = time.time(); print('at', a, '% after', round(t1 - t0), 's; the address finder was asked', len(ASKED), 'times', flush=True); memory()
    # The sender holds it back, both phones say so, nothing comes meanwhile; then it goes on where it stopped.
    on(1); tap('%'); tap('Not now', exact=True); until('both say that it is on hold', lambda: (on(2), find('On hold on the other phone'))[1], 60); pair('far-3-hold')
    had = came(); time.sleep(5); assert came() == had, 'held back, and more came all the same'
    on(1); tap('On hold', exact=True); tap('Go on', exact=True); grows('after Go on')
    h = until('it goes on after the hold', lambda: (lambda x: x if x is not None and x >= a else None)(share_of(2)), 120); print('held back and let go, goes on at', h, '%', flush=True)
    on(2); sh('cmd connectivity airplane-mode enable'); time.sleep(20); pair('far-3-no-network'); on(2); print('without a network:', words()[-8:], flush=True); sh('cmd connectivity airplane-mode disable'); back_on = time.time(); grows('after the network was back', 420)
    b = until('it goes on after the break', lambda: (lambda x: x if x is not None and x >= a else None)(share_of(2)), 420); print('goes on at', b, '%,', round(time.time() - back_on), 's after the network was back', flush=True)
    c = until('more than half', lambda: (lambda x: x if x is not None and x >= 55 else None)(share_of(2)), 600)
    on(2); sh(f'am force-stop {A}'); time.sleep(8); left = came(); e2e.front(A); grows('after the app was opened again', 420); e2e.home(A); tap('Local User', exact=True); again = time.time()
    def there():
        """The rest may be there before anybody has looked at the screen."""
        x = share_of(2); return x if x is not None else 100 if (on(1), find('Arrived'))[1] else None
    d = until('it goes on after the app was ended', there, 420); print('ended at', c, '%, goes on at', d, '%,', round(time.time() - again), 's after it was opened', flush=True); assert d >= c - 3 and left >= MOST * (c - 3) // 100, f'began anew: {d} % after {c} %, {left} bytes were there'
    pair('far-4-goes-on'); memory()
    until('the sender hears of it', lambda: (on(1), find('Arrived'))[1], 900); print('arrived,', round(time.time() - began), 's after Send, with both breaks', flush=True); time.sleep(2); pair('far-5-arrived')
    on(2); x = see(FILE)[3]; x, y = (x[0] + x[2]) // 2, (x[1] + x[3]) // 2; sh(f'input swipe {x} {y} {x} {y} 900'); time.sleep(1.5); shot('far-6-held')
    if not find('Save to this phone'): tap('More', exact=True); time.sleep(1)
    tap('Save to this phone'); time.sleep(2)
    if find('Another place'): tap('Another place') # where the app asks first by itself
    time.sleep(3); shot('far-7-where')
    for t in ('SAVE', 'Save'):
        if find(t, exact=True): tap(t, exact=True); break
    # What the app says of it, whether it is still the same one, and the file as it lies on the disk itself: the usual path may show an old size.
    def there(): on(2); return sh(f'stat -c %s /data/media/0/Download/{FILE}', ok=False)
    lasted = time.time(); process = e2e.pid(A)
    try: until('it is saved', lambda: there() == str(MOST) or None, 240)
    finally: print('saving:', round(time.time() - lasted), 's,', there() or 'nothing', 'bytes there; the app is', process, 'and', e2e.pid(A), '; room:', sh('df -k /data | tail -1', ok=False), flush=True)
    got = sh(f'sha256sum /data/media/0/Download/{FILE}', t=120).split()[0]
    print('the same file on both phones:', got == want, got[:12], flush=True); assert got == want, 'the file is not the same'

if __name__ == '__main__':
    os.makedirs(emu.OUT, exist_ok=True); bad = []
    wanted = os.environ.get('STEPS', '').partition(':')[2].split(',')
    for n in wanted:
        if n.startswith('older') and n[5:].isdigit(): import older; older.fetch(n[5:]); OLD, e2e.REL = e2e.REL, older.NEW # only the second phone gets it
    if 'choose' in wanted: # recording calls: the phones have ears, and a voice before each
        import record
        for k in ('choose', 'inside', 'tape', 'bare', 'film', 'listen', 'file', 'cut'): globals()[k] = getattr(record, k)
        if 'quiet' not in wanted: record.voices()
        if 'film' in wanted: A = e2e.A = e2e.ID + '.debug'; e2e.REL = e2e.DBG
    if 'read' in wanted: # captions: somebody really speaks before the second phone
        import record, captions; captions.sounds(); read = captions.read
    if 'music' in wanted: import spool; music = spool.music
    def step(name, f):
        t = time.time(); print('==', name, flush=True)
        try: f(); print('   ok', round(time.time() - t), 's', flush=True); return True
        except BaseException as x:
            bad.append(name); traceback.print_exc(limit=3)
            try: pair('FAIL-' + name)
            except Exception: pass
            import shade; shade.phone = on # what both phones wrote down: without it a call that did not ring cannot be explained afterwards
            shade.logs('FAIL-' + name)
            both(lambda n: print('   phone', n, words()[:36], flush=True)); return False
    EARS = 'read' in wanted or 'choose' in wanted and 'quiet' not in wanted
    for n, (avd, port, who) in PHONES.items(): on(n); emu.start(avd, port, f'videofile:{PEOPLE}/{who}.mp4' if PEOPLE else None, ear=record.ear(n) if EARS else None); EARS and record.hears(port)
    size, _, dpi = os.environ.get('SIZE', '720x1560/300').partition('/')
    def ready(n):
        sh(f"wm size {size}; wm density {dpi or 300}; cmd uimode night {'yes' if os.environ.get('DARK') == 'true' else 'no'}; svc power stayon true; settings put system accelerometer_rotation 0; settings put global hide_error_dialogs 1; settings put global window_animation_scale 0; settings put global transition_animation_scale 0")
        print(emu.adb('install', '-r', '-t', OLD if OLD and n == 2 else e2e.REL, t=300).splitlines()[-1], 'older' if OLD and n == 2 else '')
    both(ready); both(lambda n: emu.calm(180)); both(lambda n: emu.night())
    if step('join', join) and step('connect', connect):
        for n in os.environ.get('STEPS', '').partition(':')[2].split(','):
            if n in ('join', 'connect', 'quiet') or n.startswith('older'): continue # done already; once more would throw the account of the first phone away
            if not step(n, globals()[n]) and n in ('call', 'table'): break
    import shade
    for n in (1, 2): # a step that stopped in the middle of a call leaves it running: two painted pictures take the machine, and letters that are typed get lost
        on(n); shade.serves(A) and (print('   a call still runs: the app is ended first', flush=True), sh(f'am force-stop {A}', ok=False), time.sleep(3)); step(f'wipe {n}', lambda: e2e.wipe(A))
    def last(n):
        c = emu.ended(e2e.ID); print('crashes on phone', n, len(c)); print('\n'.join(c[:30])); bad.extend(c[:1])
        still = emu.stuck(A); print('stuck on phone', n, len(still)); print('\n'.join(still[:80])); bad.extend(still[:1]); emu.stop()
    both(last); print('not right:', bad or 'nothing'); sys.exit(1 if bad else 0)
