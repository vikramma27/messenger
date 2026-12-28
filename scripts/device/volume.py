"""How loud the app is, read back from Android itself, and the lock of the assistant with a finger. On the installed app, after e2e:connect.
volume:loud        our own volume for messages: the channel, the copy of the sound, who plays it, the phone at zero and on Do not disturb
volume:assistant   the assistant opens with the right finger only, or with the PIN, and still opens when the phone has no lock any more"""
import array, base64, os, re, time, wave
import emu, e2e, album, new, ours, proofs
from e2e import A, B, front, home
from emu import adb, find, nodes, see, sh, shot, tap, words

NOTES, RING, MEDIA = 5, 2, 3

def _page():
    e2e.section(A, 'Notifications and sounds'); e2e.down('Volume'); tap('Volume', exact=True); see('Voices in a call', 15); time.sleep(1)
def _pull(kind, part):
    """The bead on the thread of this kind is put to a part of a hundred."""
    for n in range(3):
        d = int(sh('wm density').split()[-1]) / 160; b = max((x[3] for x in nodes() if x[2] == kind and x[3][3] > x[3][1]), key=lambda b: b[2] - b[0])
        x = b[0] + 17 * d + (b[2] - b[0] - 34 * d) * part / 100; y = (b[1] + b[3]) // 2
        x += {0: -14 * d, 100: 14 * d}.get(part, 0) # past the end, as a finger goes: a busy phone loses the last piece of a movement
        sh(f'input swipe {(b[0] + b[2]) // 2} {y} {x:.0f} {y} 500'); time.sleep(2.5)
        want = 'Silent' if part == 0 else str(part)
        if want in words(): return
        print(f'   the bead for {kind} did not come to {part}: {words()[:30]}', flush=True); shot(f'volume-bead-{n}')
    raise AssertionError(f'{kind} does not go to {part}')
def _channels():
    """Android's own list: the channels of the app that live, each with its sound and what kind of sound it is."""
    out = {}; whose = ''
    for l in sh("dumpsys notification --noredact | grep -E 'AppSettings: |NotificationChannel\\{'", ok=False).splitlines():
        if 'AppSettings: ' in l: whose = l.split('AppSettings: ')[1].split()[0]
        if whose != A: continue
        i = re.search(r"mId='([^']+)'", l); s = re.search(r'mSound=([^,]+)', l); u = re.search(r'usage=(\w+)', l)
        if i and s and 'mDeleted=true' not in l and re.match(r'(messages|groups|games|missed|remind|nudges|chat)\b', i[1]): out[i[1]] = (s[1], u[1] if u else '')
    return out
def _made_of(all, kind):
    """What the copy in the channel of this kind was made of."""
    s = next(s for k, (s, _) in all.items() if k.startswith(kind)).rsplit('/', 1)[1]; return base64.urlsafe_b64decode(s + '=' * (-len(s) % 4)).decode()
def _stream(n, to=None):
    """The phone's own volume of one kind, as Android says it: now, and the most."""
    if to is not None:
        for c in ('cmd media_session volume', 'media volume'):
            said = sh(f'{c} --stream {n} --set {to}', ok=False)
            if 'volume' in said.lower() and 'unknown' not in said.lower(): break
        time.sleep(1.5)
    for c in ('cmd media_session volume', 'media volume'):
        m = re.search(r'volume is (\d+) in range \[(\d+)\.\.(\d+)\]', sh(f'{c} --stream {n} --get', ok=False))
        if m: return int(m[1]), int(m[3])
    raise AssertionError('the phone does not say its volume')
def _keys(code, n):
    """The keys at the side of the phone, on our own page: there they change the volume of notifications. Then their window has to go."""
    for _ in range(n): sh(f'input keyevent {code}'); time.sleep(.4)
    time.sleep(6); return _stream(NOTES)
def _copies():
    """The app's quieter copies as they lie on the phone, and the strongest beat in each."""
    adb('root', ok=False); time.sleep(3); adb('wait-for-device', ok=False); out = {}
    for f in sh(f'ls /data/data/{A}/no_backup/quiet', ok=False).split():
        if not f.endswith('.wav'): continue
        near = os.path.join(album.MADE, f); adb('pull', f'/data/data/{A}/no_backup/quiet/{f}', near, ok=False)
        with wave.open(near) as w: a = array.array('h', w.readframes(w.getnframes())); out[f] = max(map(abs, a), default=0)
    return out
def _writes(ear, said, what):
    """The other one writes while the app is out of sight: whether the copy is opened by the player of the phone."""
    home(A); sh('input keyevent 3'); time.sleep(1); home(B); tap('Local User', exact=True); see('Message', 15); emu.write('Message', said); e2e.hide(); ear.now(); tap('Send', exact=True)
    hit = ear.heard('.wav', what, 15); ours._alerts(); return hit
def _quiet(kind): print(f'   {kind}:', *(f'{k} {s} {u}' for k, (s, u) in sorted(_channels().items())), sep='\n     ', flush=True)

def loud():
    ours._loud(); os.makedirs(album.MADE, exist_ok=True)
    before = _stream(NOTES); most = before[1]; _stream(NOTES, max(2, most // 2)); was = _channels(); _quiet('before anything is moved')
    assert was and not any('/quiet/' in s for s, _ in was.values()), 'something is quieter before it was asked for'
    assert all(u in ('USAGE_NOTIFICATION', '5') for _, u in was.values()), f'a sound that does not follow the volume of notifications: {was}'
    own = sh('settings get system notification_sound', ok=False).strip().startswith('content:')
    try:
        _page(); shot('volume-page'); _pull('Messages', 60); high = _copies(); sixty = _channels(); _quiet('at 60')
        print('   the phone has:', sh('settings get system notification_sound', ok=False), '\n   ', sh("logcat -d | grep -E ' quiet *:| quiet  ' | tail -5", ok=False), flush=True)
        assert _made_of(sixty, 'missed') != _made_of(sixty, 'messages') or not own, 'the own sound of the phone was not copied'
        with ours._Ear() as ear:
            assert _writes(ear, 'Is the door open', 'a message at 60'), 'the copy was not played'
            _page(); _pull('Messages', 30); low = _copies(); thirty = _channels(); _quiet('at 30'); shot('volume-30')
            assert all('/quiet/60/' in s for k, (s, _) in sixty.items() if s != 'null'), sixty
            assert all('/quiet/30/' in s for k, (s, _) in thirty.items() if s != 'null'), thirty
            assert not set(sixty) & set(thirty), 'a channel cannot be changed: each loudness needs new ones, and the old ones go'
            a, b = max(high.values()), max(low.values()); print(f'   the strongest beat: {a} at 60, {b} at 30', flush=True); assert .2 < b / a < .3, 'a half of the way is a quarter of the strength'
            assert _writes(ear, 'The ferry leaves at nine', 'a message at 30'), 'the copy was not played'
            _page(); _pull('Messages', 0); _quiet('at 0'); assert max(_copies().values()) == 0, 'silence is not silent'; shot('volume-0')
            _pull('Messages', 30); assert all('/quiet/30/' in s for s, _ in _channels().values() if s != 'null'), 'the second movement on the same page was lost'
            now = _keys(25, 9); print('   the phone after nine touches of the key at its side:', now, flush=True); shot('volume-phone-zero'); there = ' | '.join(words())
            assert now[0] == 0 and any(w in there for w in ('of your phone is at zero', 'Your phone is on silent', 'not disturb is on')), there # Android 8 switches Do not disturb on by itself at the end of the key
            assert not _writes(ear, 'Bring the ladder back', 'a message while the phone is at zero'), 'heard although the phone is at zero'
            sh('settings put global zen_mode 0', ok=False); _page(); up = _keys(24, 4); print('   and four up again:', up, flush=True); assert up[0] > 0, up; sh('settings put global zen_mode 1; cmd notification set_dnd priority', ok=False); time.sleep(2)
            if sh('settings get global zen_mode', ok=False).strip() == '0' or ours._api() < 28: _page(); print('   Do not disturb by the keys, the shell may not here:', _keys(25, 9), flush=True)
            _page(); shot('volume-do-not-disturb'); there = ' | '.join(words()); assert 'not disturb is on' in there, there
            assert not _writes(ear, 'See you at the lake', 'a message on Do not disturb'), 'heard although Do not disturb is on'
            sh('settings put global zen_mode 0; cmd notification set_dnd off', ok=False); time.sleep(1)
            if ours._api() < 28: _page(); _keys(24, 4)
        _page(); _pull('Messages', 100); _quiet('at 100 again'); assert not any('/quiet/' in s for s, _ in _channels().values()), 'at 100 it is the sound itself'
        for kind in ('Ringing', 'Voices in a call', 'Sound effects'): e2e.down(kind, exact=True); emu.swipe(540, 1500, 540, 1000, 400); time.sleep(1); _pull(kind, 50); shot('volume-' + kind.split()[0]); _pull(kind, 100)
    finally:
        sh('settings put global zen_mode 0; cmd notification set_dnd off', ok=False); _stream(RING, max(2, most // 2)); _stream(NOTES, before[0])

QUESTION = 'Where is the blue pot'
def _away():
    sh('input keyevent 3'); time.sleep(2); front(A); time.sleep(2)
def _hidden(when):
    w = ' | '.join(words()); assert QUESTION not in w, f'{when}: what was talked about is on the screen: {w}'
def _asks(when):
    """The question comes by itself. Whoever left while it was open finds the locked page and its button: a no is not followed by the same question."""
    if not e2e.appears('Open the assistant', 10): _hidden(when); print(f'   {when}: the page is locked and waits for a touch', flush=True); tap('Open', exact=True)
    see('Open the assistant', 20); _hidden(when)

def assistant():
    try:
        proofs._enroll(); album.tab('Assistant'); e2e.maybe('Turn it on', 4); see('Lock the assistant?', 20); shot('assistant-offer'); tap('Lock it', exact=True); time.sleep(1.5); assert not find('Lock the assistant?')
        write = next(n for n in nodes() if 'EditText' in (n[4] or ''))[2] or 'Ask'; emu.write(write, QUESTION); e2e.hide(); tap('Send', exact=True); time.sleep(6); see(QUESTION, 10)
        size = os.path.getsize(shot('assistant-open')); print('   a picture of the open page has', size, 'bytes: Android gives none of a private window', flush=True); assert size < 60000
        sh('input keyevent 3'); time.sleep(2); sh('input keyevent 187'); time.sleep(5); shot('assistant-recents'); print('   in front:', sh('dumpsys window | grep mCurrentFocus', ok=False), flush=True); print('   among the recent apps:', words()[:20], flush=True); _hidden('recent apps')
        safe = sh("dumpsys window windows | grep -A12 -E 'Window #.*app.relay' | grep -E 'fl=|SECURE' | head -4", ok=False); print('   the window:', safe, flush=True)
        _away(); _asks('back in the app'); shot('assistant-asks')
        proofs._touch(2); time.sleep(1); _hidden('a finger that was never enrolled')
        proofs._touch(1); see(QUESTION, 20); shot('assistant-finger')
        # turning it off needs the finger, too
        e2e.section(A, 'Privacy'); e2e.down('Lock the assistant'); tap('Lock the assistant'); see('Stop locking the assistant', 15); shot('assistant-off-asks'); sh('input keyevent 4'); time.sleep(1.5); assert emu.checked('Lock the assistant')[0], 'switched off without a finger'
        # the PIN of the phone opens it as well: a finger may be gone or hurt
        album.tab('Assistant'); time.sleep(1); _away(); _asks('for the PIN'); pin = next((w for w in ('Use PIN', 'USE PIN') if find(w, True)), None); print('   the ways offered:', words()[:12], flush=True)
        assert pin, words(); tap(pin, exact=True); time.sleep(2); sh('input text 1111; input keyevent 66'); see(QUESTION, 20); print('   opened with the PIN', flush=True)
        # the lock of the phone is taken away: with it go all fingers
        sh('input keyevent 3'); time.sleep(1); print(sh('locksettings clear --old 1111', ok=False)); front(A); time.sleep(2); _hidden('no lock left'); shot('assistant-no-lock'); tap('Open', exact=True)
        see('The assistant needs a lock', 10); tap('Choose a code', exact=True); time.sleep(1); new.digits(new.CODE); new.digits(new.CODE); see(QUESTION, 20); shot('assistant-code')
        _away(); see('Your code for this app', 15); _hidden('with the code'); new.digits(new.CODE); see(QUESTION, 20)
    finally:
        sh('locksettings clear --old 1111', ok=False); front(A); time.sleep(1); emu.tapif('Close', True); time.sleep(1); emu.tapif('Chats', True) # the page has the same word as the lock of the whole app, which the next step would take it for
