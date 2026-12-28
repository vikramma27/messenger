"""What only a real Android can prove: the small window and calls in the background, Android's own call handling, the encrypted
database, the security chip, and the vault with a finger. Every step asserts, and leaves the phone as it found it.
Played after e2e:install,joinA,joinB,connect, for example proofs:telecom,pip,background,dark,fingerprint,database,keystore"""
import os, re, sqlite3, tempfile, time
import emu
from emu import adb, sh, see, tap, find, shot, words
import e2e
from e2e import A, B, home, front, down

CODE = '258025'
DB_WORDS = 'Zebrafinch at the harbour'

# ---- calls

def _call(video):
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.dial('Video call' if video else 'Voice call'); time.sleep(5)
    sh('cmd statusbar expand-notifications'); time.sleep(2); e2e.answer(); time.sleep(6)
    sh('cmd statusbar collapse'); time.sleep(1)

def _services():
    """The apps whose call runs as a foreground service."""
    out = sh('dumpsys activity services', ok=False)
    on = set()
    for block in out.split('ServiceRecord{')[1:]:
        m = re.search(r' (' + re.escape(A) + r'(?:\.debug)?)/[\w.]*CallService', block.split('\n', 1)[0])
        if m and 'isForeground=true' in block: on.add(m.group(1))
    return on

def _hang():
    """Ends the call on whichever side is easiest to reach; both must be gone afterwards."""
    # The small window of one end can lie over "End" of the other: the one that is small becomes large first.
    for p in (A, B):
        if _services(): e2e.callpage(p); time.sleep(1); aside(); e2e.press('End'); time.sleep(4)
    assert not _services(), f'the call did not end: {_services()}'

def _pinned():
    return [l.strip()[:160] for l in sh('dumpsys activity activities', ok=False).splitlines() if re.search(r'(mode|windowingMode|mWindowingMode)=pinned', l)]

def _uid(p):
    return next(l.rsplit('uid:', 1)[1].strip() for l in sh('cmd package list packages -U').splitlines() if l.startswith(f'package:{p} '))

def _small(p):
    """Whether the small window is this app's. Both ends of the call are on this one phone: the end that is not in front is small already."""
    return any(f'A={_uid(p)}:' in l for l in _pinned())

def aside():
    """The small window can lie over the buttons of the page behind it: pushed to the left, above the lower buttons, with a finger, as a person does."""
    w = int(re.search(r'(\d+)x\d+', sh('wm size')).group(1)); high = emu.high()
    for ms in (700, 400, 250, 1200):
        r = re.search(r'mBounds=Rect\((\d+), (\d+) - (\d+), (\d+)\)', ' '.join(_pinned()))
        if not r: return
        l, t, rr, b = map(int, r.groups())
        if (l + rr) // 2 < w // 2 and b < high * 7 // 10: return
        sh(f'input swipe {(l + rr) // 2} {(t + b) // 2} {w // 6} {high * 2 // 5} {ms}'); time.sleep(1.8)
    print('the small window does not go aside:', (l, t, rr, b))

def pip():
    """139: leaving a video call puts it into a small window over the home screen, if there is somebody to be seen in it; without a picture no window lies in the way."""
    # Both ends are on this one phone, and Android holds the call of one while the other talks. The one that talks films; the one on hold sees that picture.
    _call(True); seen = None
    try:
        for talks, looks in ((A, B), (B, A)):
            e2e.callpage(talks); time.sleep(1); emu.tapif('Back to this call'); time.sleep(5)
            e2e.callpage(looks); time.sleep(3); w = ' | '.join(words()); print(looks, w[:300], flush=True); sees = not re.search('camera off|picture is coming', w, re.I); assert not _small(looks), f'small window before leaving: {_pinned()}'
            sh('input keyevent 3'); time.sleep(4); shot('p-pip-' + ('picture' if sees else 'nothing')); print(looks, 'sees the other:', sees, 'pinned:', _pinned()[:4], flush=True)
            assert _small(looks) == sees, f'the other is seen: {sees}, small window: {_pinned()}'
            assert _services() == {A, B}, f'the call ended: {_services()}'
            if sees: seen = looks; break
    finally:
        _hang()
    assert not _pinned(), f'the small window stays after the call: {_pinned()}'
    assert seen, 'neither end saw the other, so the small window with a picture was not proven'

def _clock(pkg):
    """Seconds on the call page's timer."""
    e2e.callpage(pkg)
    s = words(); t = [w for w in s if re.fullmatch(r'\d{1,2}:\d\d', w)]
    assert t, f'no timer: {s}'
    assert any('Good connection' in w for w in s) or find('Good connection'), f'no good connection: {s}'
    m, sec = t[0].split(':'); return int(m) * 60 + int(sec)

def background():
    """140, 137, 138: a voice call goes on while both apps are off the screen; the clock kept running."""
    _call(False)
    try:
        sh('input keyevent 3'); time.sleep(1); t = time.time()
        time.sleep(25); shot('p-background')
        on = _services(); print('services in the background:', on)
        assert on == {A, B}, f'the call does not go on in the background: {on}'
        a = _clock(A); print('A shows', a, 's'); shot('p-background-a')
        assert a >= 25, f'the call began again or stood still: {a} s after {time.time() - t:.0f} s away'
    finally:
        _hang()

def telecom():
    """143: Android itself knows of the call, and forgets it when it ends."""
    def ours():
        out = sh('dumpsys telecom', ok=False)
        calls = out.split('mCalls:', 1)[1].split('mCallAudioManager', 1)[0] if 'mCalls:' in out else ''
        return out, [l.strip()[:200] for l in calls.splitlines() if l.strip()]
    print('before:', ours()[1][:6])
    assert not any(A in l for l in ours()[1]), 'a call is left over before the test'
    _call(False)
    try:
        out, live = ours()
        print('during:', live[:12]); print([l.strip()[:200] for l in out.splitlines() if A in l][:12])
        assert any(A in l for l in live), 'Android does not list the call'
    finally:
        _hang()
    time.sleep(3)
    after = ours()[1]; print('after:', after[:6])
    assert not any(A in l for l in after), f'Android still holds the call: {after[:6]}'

def dark():
    """A voice message goes on while the screen is off, and what played it is gone when it ends."""
    sh(f'pm grant {A} android.permission.RECORD_AUDIO', ok=False)
    home(A); tap('Contact', exact=True); r = see('Record a voice message', 20)[3]; x, y = (r[0] + r[2]) // 2, (r[1] + r[3]) // 2
    sh(f'input swipe {x} {y} {x} {y} 50000', t=120); time.sleep(4) # long: every look at a busy virtual phone takes some seconds
    home(B); tap('Local User', exact=True); time.sleep(4); e2e.hide()
    # As long as sound comes out, Android keeps the phone awake for the app it comes from. The list of sounds itself (dumpsys audio) hangs on a virtual phone while something plays.
    uid = str(_uid(B))
    def awake(): return [l.strip()[:200] for l in sh('dumpsys -t 20 power', t=30, ok=False).splitlines() if "'Audio" in l]
    def playing(): return [l for l in awake() if uid in l]
    def service(): return 'VoiceService' in sh(f'dumpsys activity services {B}', ok=False)
    assert not playing(), f'something plays already: {playing()}'
    b = [n for n in emu.nodes() if 'Play' in (n[1], n[2])][-1][3]; sh('logcat -c', ok=False); sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}')
    end = time.time() + 40; said = []
    while not playing() and time.time() < end: said.append([w for w in emu.words() if w in ('Play', 'Pause') or w.startswith(('This recording', 'Another app', 'End the call', 'Loading'))]); time.sleep(.3)
    if not playing():
        print('touched at', b, 'then on the page:', said[-6:], 'awake for sound:', awake(), 'uid', uid)
        print('\n'.join(l[:220] for l in sh('logcat -d -t 1500', ok=False).splitlines() if re.search(r'MediaPlayer|MediaCodec|AudioTrack|AudioFocus|MediaFocus|OggExtractor|NuPlayer|MediaExtractor|AudioFlinger|relay', l))[-6000:])
        shot('p-dark-silent'); raise AssertionError('the voice message does not play')
    sh('input keyevent 223')
    try:
        for s in (3, 7):
            time.sleep(s); state = re.search(r'mWakefulness=(\w+)', sh('dumpsys power', ok=False)); on = playing()
            print(f'screen: {state and state[1]}; playing: {on[:2]}; service: {service()}')
            assert state and state[1] != 'Awake', 'the screen is still on'
            assert on, 'the voice message stopped with the screen'
        end = time.time() + 120
        while playing() and time.time() < end: time.sleep(5)
        assert not playing(), f'it still plays after its end: {playing()}'
        time.sleep(3)
        assert not service(), 'the service of the voice message is still there after its end'
    finally:
        sh('input keyevent 224', ok=False); time.sleep(2); sh('wm dismiss-keyguard', ok=False); time.sleep(1); shot('p-dark')

# ---- the vault

def _digits(c):
    import new
    new.digits(c)

def _vault():
    """The vault of B, open. Made if there is none."""
    e2e.section(B, 'Privacy'); down('Open the vault'); tap('Open the vault'); time.sleep(1.5)
    if find('Choose a PIN', exact=True) and find('Continue', exact=True) is None:
        tap('Choose a PIN', exact=True); time.sleep(1); _digits(CODE); see('The same PIN again'); _digits(CODE)
    elif find('Fingerprint sensor'): _touch(1) # Android asks for the finger by itself
    elif find('Tie the knot with your PIN'): _digits(CODE)
    see('Lock now', 30)

def _destroy():
    _vault(); tap('More', exact=True); tap('PIN and fingerprint'); time.sleep(1); down('Delete the vault'); tap('Delete the vault'); time.sleep(1.5); tap('Delete the vault', exact=True); time.sleep(2)

def _touch(n=1): adb('emu', 'finger', 'touch', str(n)); time.sleep(.7); adb('emu', 'finger', 'remove'); time.sleep(1.3)

def _enroll():
    """A screen lock and one finger, through Android's own pages. The finger is the emulator's."""
    print(sh('locksettings set-pin 1111', ok=False))
    sh('am start -a android.settings.FINGERPRINT_ENROLL'); time.sleep(3)
    for _ in range(40):
        s = words(); line = ' | '.join(s)
        if find('Fingerprint added') or find('Done', exact=True) or find('DONE', exact=True): break
        if 'Re-enter' in line or 'Confirm your PIN' in line or 'Enter your PIN' in line or 'your device PIN' in line: sh('input text 1111; input keyevent 66'); time.sleep(2); continue
        n = next((w for k in ('I agree', 'Agree', 'More', 'Continue', 'Start', 'Next') for w in (k, k.upper()) if find(w, exact=True)), None)
        if n: tap(n, exact=True); time.sleep(1.5)
        else: _touch()
    shot('p-finger-enrolled'); print('enrolment ends with:', words()[:10])
    for w in ('Done', 'DONE'):
        if find(w, exact=True): tap(w, exact=True); break
    sh('input keyevent 3'); time.sleep(1)
    assert 'count":1' in sh('dumpsys fingerprint', ok=False).replace(' ', ''), 'no finger was taken: ' + sh('dumpsys fingerprint', ok=False)[:300]

def fingerprint():
    """185, 190: the vault opens with the right finger only, and is locked again after the app was left."""
    try:
        _enroll()
        _vault(); tap('More', exact=True); tap('PIN and fingerprint'); time.sleep(1); tap('Open with fingerprint'); time.sleep(2); shot('p-finger-ask')
        _touch(1); time.sleep(1.5); sh('input keyevent 4'); time.sleep(1.5)   # the sheet goes
        see('Lock now'); sh('input keyevent 3'); time.sleep(3); front(B); time.sleep(2)
        assert not find('Lock now'), 'still open after the app was left'
        if not find('Tie the knot with your PIN'): e2e.section(B, 'Privacy'); down('Open the vault'); tap('Open the vault'); time.sleep(2)
        if not find('Open the vault'): tap('Fingerprint', exact=True); time.sleep(1.5)   # the page came back locked: its key asks
        see('Open the vault', 20)           # Android's own question
        _touch(2); time.sleep(1)
        assert not find('Lock now'), 'a finger that was never enrolled opened it'
        _touch(1); see('Lock now', 20); shot('p-finger-open')
        _destroy()
    finally:
        sh('locksettings clear --old 1111', ok=False)

# ---- a phone that is opened, and one whose app was stopped

def fold():
    """534: a phone that opens while something is being written: both pages side by side, the words stay, also after closing it."""
    before = sh('wm size').split()[-1], sh('wm density').split()[-1]
    half = 'Half a sentence before the phone is opened'
    home(A); tap('Contact', exact=True); emu.write('Message', half); see(half)
    try:
        sh('wm size 1768x2208; wm density 320'); time.sleep(4) # 884 dp wide: room for the list (it ends at 441 dp) beside the chat
        field = see(half, 20)[3]; shot('p-unfolded')
        assert field[0] > 870, f'the chat does not stand on the right: {field}'
        assert any(n[3][2] < 890 and 'Contact' in (n[1], n[2]) for n in emu.nodes()), f'the list does not stand beside the chat: {words()}'
    finally:
        sh(f'wm size {before[0]}; wm density {before[1]}'); time.sleep(4)
    see(half, 20); shot('p-folded'); tap('Send', exact=True)
    home(B); tap('Local User', exact=True); see(half, 30)

def _alarm():
    """Whether Android holds an alarm of B for what is due. Its lists of past alarms do not count."""
    return bool(re.search(r'#\d+: Alarm\{[^}\n]*' + re.escape(B) + r'\}\s*tag=\S*DueReceiver', sh('dumpsys alarm', ok=False)))

def alarm():
    """Android drops the alarms of an app that is stopped by force. Once it is opened again, a reminder has its alarm again."""
    from album import hold, press
    e2e.say(A, 'Contact', 'The boat leaves at noon')
    home(B); tap('Local User', exact=True); see('The boat leaves at noon', 30); hold('The boat leaves at noon'); press('Remind me'); tap('In 1 hour'); time.sleep(3)
    assert _alarm(), 'no alarm was set for the reminder'
    _stop(); assert not _alarm(), 'the alarm outlived the stop: this step proves nothing on this Android'
    front(B); time.sleep(8); assert _alarm(), 'after the stop the reminder has no alarm any more'

def sounds():
    """Android finds the sounds of the app by their names, which the shrinker does not see used: they must still stand in the finished app."""
    import glob, zipfile
    names = zipfile.ZipFile(e2e.REL).read('resources.arsc')
    want = [os.path.basename(f)[:-4] for f in glob.glob(os.path.join(os.path.dirname(__file__), '../../android/app/src/main/res/raw/*.ogg')) if re.match(r'[vr]_|turn', os.path.basename(f))]
    gone = [n for n in want if n.encode() not in names and n.encode('utf-16-le') not in names]
    assert len(want) >= 17 and not gone, f'{len(want)} sounds, not in the finished app: {gone}'
    print('sounds of the channels:', sorted(set(re.findall(r'android\.resource://' + re.escape(A) + r'/raw/\w+', sh('dumpsys notification', ok=False)))))

def _sheet(): return any('Close sheet' in (n[0], n[2]) for n in emu.nodes())

def _backs(where, open, rounds):
    """Opens a sheet and closes it with "back", again and again. For each one that stays: did the key reach the app, and does the next key close it?"""
    stayed = []; slow = 0
    for n in range(rounds):
        open(); time.sleep(1.4)
        for _ in range(3):
            if _sheet(): break
            open(); time.sleep(1.4) # the touch that opens it can be lost as well
        else: raise AssertionError(f'{where} {n}: the sheet does not open')
        calm = n % 2 == 1
        if calm: time.sleep(2) # the reading of the screen, which switches Android's helper for screen readers, is long over
        sh('logcat -c', ok=False); sh('input keyevent 4'); t = time.time(); time.sleep(.6)
        while _sheet() and time.time() - t < 7: pass
        if not _sheet(): continue
        log = [l for l in sh('logcat -d -v time', ok=False).splitlines() if re.search(r'InputDispatcher|InputReader|BackPreview|BackNav|BackInvoked|InputEventReceiver|ViewRootImpl|' + re.escape(A), l)]
        focus = sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'", ok=False); queue = sh("dumpsys input | grep -iE -A8 'RecentQueue|FocusedWindows|PendingEvent'", ok=False)
        shot(f'p-stays-{where}-{n}'); sh('input keyevent 4'); time.sleep(2.5); again = not _sheet()
        stayed.append(n); print(f'{where} {n}: STAYED ({"calm" if calm else "at once"}), the next key closes it: {again}\n  ' + '\n  '.join(x[:230] for x in log[-25:]) + '\n' + focus[:400] + '\n' + queue[:2500], flush=True)
        if not again: sh('input keyevent 4'); time.sleep(2)
    print(f'{where}: {len(stayed)} of {rounds} stayed: {stayed}', flush=True); return stayed

def sheets():
    """"Back" closes an open sheet, every time: on the page of a call that is on hold, and on an ordinary page."""
    home(A); plain = _backs('list', lambda: tap('Folder'), 24)
    _call(False)
    try: held = _backs('call', lambda: e2e.press('More'), 40)
    finally: _hang()
    assert not plain and not held, f'stayed open: {len(plain)} of 24 on an ordinary page, {len(held)} of 40 in a call'

def answered(rounds=13):
    """
    A call that is answered from the notifications, as in e2e:call: there "back" left the sheet open twice in all these days, and never on a page that
    was open for longer. So exactly that, again and again: ring, open the notifications, answer, "More", "back". What stays is looked into.
    """
    stayed = []
    for p in (A, B): sh(f'pm grant {p} android.permission.RECORD_AUDIO', ok=False)
    for n in range(rounds):
        home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.dial('Voice call'); time.sleep(6); sh('cmd statusbar expand-notifications'); time.sleep(2)
        e2e.answer(); time.sleep((3, 6, 10)[n % 3]); e2e.press('More'); time.sleep(1.4)
        if not _sheet(): e2e.press('More'); time.sleep(1.4)
        assert _sheet(), f'{n}: the sheet does not open: {words()[:20]}'
        sh('logcat -b all -c', ok=False); sh('input keyevent 4'); t = time.time(); time.sleep(.6)
        while _sheet() and time.time() - t < 8: pass
        if _sheet():
            log = [l for l in sh('logcat -b all -d -v time', ok=False).splitlines() if re.search(r'input_focus|input_interaction|InputDispatcher|InputReader|BackPreview|BackNav|CoreBack|BackInvoked|ViewRootImpl|wm_|sysui_|' + re.escape(A), l)]
            focus = sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp|mImeTarget'", ok=False); queue = sh("dumpsys input | grep -iE -A8 'RecentQueue|FocusedWindows|PendingEvent'", ok=False)
            shot(f'p-answered-{n}'); sh('input keyevent 4'); time.sleep(2.5); again = not _sheet(); stayed.append(n)
            print(f'{n}: STAYED, the next key closes it: {again}\n  ' + '\n  '.join(x[:230] for x in log[-45:]) + '\n' + focus[:500] + '\n' + queue[:1800], flush=True)
            if not again: sh('input keyevent 4'); time.sleep(2)
        _hang(); print(f'{n}: closed' if n not in stayed else f'{n}: stayed', flush=True) # both ends are gone: a second call beside a running one rings differently
    print(f'answered: {len(stayed)} of {rounds} stayed: {stayed}', flush=True); assert not stayed, f'stayed open after answering: {stayed}'

# ---- the line to the service

OFFLINE = ('Waiting for the network', 'cannot be reached', 'has no internet')

def _back(what, limit):
    """The line above the chat has gone, seconds after the network came back."""
    t = time.time(); looks = []
    while True: # one look at a time, by the clock before it: reading the screen takes seconds itself
        at = time.time() - t; there = words(); looks.append(f'{at:.1f} to {time.time() - t:.1f}')
        if not any(x in w for x in OFFLINE for w in there) or at > limit: break
    shot('p-line-' + what); print(f'{what}: the line was there again in the look from {looks[-1]} s after the network, number {len(looks)}')
    assert at < limit, f'{what}: no line {limit} s after the network came back: {words()[:9]}'

def _arrives(text): home(B); tap('Local User', exact=True); see(text, 40)

def line():
    """The internet goes away before the open app and comes back: the app connects by itself within seconds, and what was written meanwhile goes."""
    home(A); tap('Contact', exact=True); time.sleep(1)
    try:
        sh('svc wifi disable; svc data disable'); see('Waiting for the network', 30); shot('p-line-gone')
        emu.write('Message', 'Written without a network'); tap('Send', exact=True); e2e.hide(); time.sleep(40) # long enough for several attempts
    finally: sh('svc wifi enable; svc data enable')
    _back('network', 25); _arrives('Written without a network')
    # A network that swallows everything without a word, as in a tunnel. Only a virtual phone that lets us be root can play it.
    adb('root', ok=False); time.sleep(4)
    if 'uid=0' not in sh('id', ok=False): return print('no root here: the silent network was not played')
    home(A); tap('Contact', exact=True); time.sleep(1); wall = '-p tcp --dport 443 -j DROP'
    try:
        for x in ('iptables', 'ip6tables'): sh(f'{x} -I OUTPUT {wall}', ok=False)
        emu.write('Message', 'Written in a tunnel'); tap('Send', exact=True); e2e.hide(); time.sleep(50); shot('p-line-tunnel'); print('in the tunnel:', [w for w in words() if any(x in w for x in OFFLINE)])
    finally:
        for x in ('iptables', 'ip6tables'): sh(f'{x} -D OUTPUT {wall}', ok=False)
    _back('tunnel', 25); _arrives('Written in a tunnel')
    # Left for a moment and opened again while the line is gone: it is asked for at once.
    home(A); tap('Contact', exact=True); time.sleep(1)
    try:
        for x in ('iptables', 'ip6tables'): sh(f'{x} -I OUTPUT {wall}', ok=False)
        emu.write('Message', 'Written before leaving'); tap('Send', exact=True); e2e.hide(); time.sleep(45); sh('input keyevent 3'); time.sleep(3)
    finally:
        for x in ('iptables', 'ip6tables'): sh(f'{x} -D OUTPUT {wall}', ok=False)
    e2e.front(A); _back('returned', 15); _arrives('Written before leaving')

# ---- what lies on the phone

def _bytes(path):
    return adb('exec-out', f'run-as {B} cat {path}', raw=True, ok=False)

def _ls(folder): return sh(f'run-as {B} ls {folder}', ok=False).split()

def _stop(): sh(f'am force-stop {B}'); time.sleep(2)

def database():
    """156: the database on the phone shows no header and no words, and opens with its own key only."""
    home(B); tap('Local User', exact=True); emu.write('Message', DB_WORDS); tap('Send', exact=True); see(DB_WORDS); time.sleep(3)
    main = _bytes('databases/app.db'); all = main + _bytes('databases/app.db-wal')
    print('database:', len(main), 'bytes, with its log', len(all))
    assert len(main) >= 4096, 'no database was read'
    assert not main.startswith(b'SQLite format 3'), 'the database is not encrypted'
    for w in (DB_WORDS.encode(), b'Local User', b'CREATE TABLE', b'sqlite_master'):
        assert w not in all, f'{w} can be read in the database file'
    # A wrong key: the vault's database is encrypted too, but with another key. Put in the place of the chats it must be refused.
    _vault()
    other = [f for f in _ls('databases') if re.fullmatch(r'vault\d\.db', f)]
    assert other, f'no vault database: {_ls("databases")}'
    _stop()
    sh(f'run-as {B} sh -c "cd databases && cp app.db ../keep.db && (cp app.db-wal ../keep.wal; cp app.db-shm ../keep.shm; rm -f app.db-wal app.db-shm; cp {other[0]} app.db)"', ok=False)
    try:
        front(B); see('Your chats could not be opened', 60); shot('p-wrong-key')
    finally:
        _stop()
        sh(f'run-as {B} sh -c "cp keep.db databases/app.db; rm -f databases/app.db-wal databases/app.db-shm; cp keep.wal databases/app.db-wal; cp keep.shm databases/app.db-shm; rm -f keep.db keep.wal keep.shm"', ok=False)
    home(B); tap('Local User', exact=True); see(DB_WORDS, 30)
    _destroy()

def keystore():
    """157: the keys live in Android's key store, and the database's key is sealed by a key that only this app has."""
    adb('root', ok=False); time.sleep(3); adb('wait-for-device', ok=False); time.sleep(2)
    try:
        uid = int(sh(f'stat -c %u /data/data/{B}'))
        d = tempfile.mkdtemp()
        for f in ('persistent.sqlite', 'persistent.sqlite-wal'):
            x = adb('exec-out', f'cat /data/misc/keystore/{f} 2>/dev/null', raw=True, ok=False)
            with open(os.path.join(d, f), 'wb') as o: o.write(x)
        c = sqlite3.connect(os.path.join(d, 'persistent.sqlite'))
        names = {a.decode() if isinstance(a, bytes) else a for a, in c.execute('select alias from keyentry where namespace = ? and state = 1', (uid,)) if a}
        c.close()
        print('keys of the app in the key store:', sorted(names))
        assert {'relay.wrap', 'relay.auth'} <= names, f'the keys are not in the key store: {names}'
        mine, theirs = f'/data/data/{B}/no_backup/key', f'/data/data/{A}/no_backup/key'
        size = int(sh(f'stat -c %s {mine}'))
        assert size == 12 + 32 + 16, f'the database key is not stored sealed: {size} bytes'
        _stop(); sh(f'cp {mine} /data/local/tmp/key.keep; cat {theirs} > {mine}')
        try:
            front(B); see('cannot be opened', 60); shot('p-other-chip-key')
        finally:
            _stop(); sh(f'cat /data/local/tmp/key.keep > {mine}; rm /data/local/tmp/key.keep')
    finally:
        adb('unroot', ok=False); time.sleep(3); adb('wait-for-device', ok=False); time.sleep(2)
    home(B); see('Local User', 30)
