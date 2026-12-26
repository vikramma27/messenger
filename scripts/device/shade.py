"""The app's notifications as Android shows them: every kind in the panel and coming down over another app, and a call that is answered and declined from
each place it can be. usage: STEPS="e2e:connect shade:line,ringing,locked,waiting,kinds" python run.py"""
import re, time, xml.etree.ElementTree as E
import emu, e2e
from emu import sh, adb, tap, shot, find
A, B = e2e.A, e2e.B

def android(): return int(sh('getprop ro.build.version.sdk'))
def seen():
    """Everything that can be read on the screen, also in what comes down from the top. Before Android 11 only the window in front can be read."""
    if android() < 30: return emu.nodes()
    for _ in range(4):
        x = adb('exec-out', 'uiautomator dump --windows /dev/tty', raw=True, ok=False).decode('utf-8', 'replace'); i, j = x.find('<?xml'), x.rfind('</displays>')
        if i >= 0 and j > 0:
            return [(n.get('text') or n.get('content-desc') or '', n.get('text') or '', n.get('content-desc') or '', list(map(int, re.findall(r'\d+', n.get('bounds')))), n.get('class'), n.get('enabled') == 'true', n.get('package')) for n in E.fromstring(x[i:j + 11]).iter('node')]
        time.sleep(.5)
    return []
def bare(t): return re.sub('[\u2066-\u2069]', '', t).strip()
def there(word, s=8):
    """The place of a button in Android's own surface, waited for."""
    end = time.time() + s
    while time.time() < end:
        m = [n for n in seen() if n[6] == 'com.android.systemui' or n[6] == B if bare(n[0]).lower() == word.lower()]
        if m: return m[0][3]
        time.sleep(.3)
    return None
def touch(b): sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}')
def panel(open=True): sh('cmd statusbar ' + ('expand-notifications' if open else 'collapse')); time.sleep(1.5)

def note():
    """What Android keeps of the call notification of B (number 3), or nothing."""
    for r in re.split(r'\n(?=\s+NotificationRecord\()', sh('dumpsys notification --noredact', ok=False)):
        if f'pkg={B} ' in r and re.search(r'\bid=3\b', r[:400]): return r
    return ''
def rings(): return 'channel=calls' in note() or 'mId=\'calls\'' in note() or 'Incoming' in note()
def talks(): return 'Call in progress' in note()
def serves(p): return 'CallService' in sh(f'dumpsys activity services {p}', ok=False)
def until(what, f, s=20):
    end = time.time() + s
    while time.time() < end:
        if f(): return
        time.sleep(.5)
    shot('FAIL-own'); raise AssertionError(f'{what}: not within {s} s. There is: {[n[0] for n in seen() if n[0]][:40]}')

def line():
    """Without Google both apps keep their own line open, so that a call reaches an app that is not in front."""
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA', 'POST_NOTIFICATIONS'): sh(f'pm grant {p} android.permission.{r}', ok=False)
        sh(f'cmd deviceidle whitelist +{p}', ok=False)
    print('the lines:', re.findall(r'ServiceRecord\{[^}]*LinkService[^}]*\}', sh('dumpsys activity services', ok=False)))

def ring(name):
    """A calls; B is behind it and rings."""
    e2e.front(B); time.sleep(2); e2e.home(A); tap('Contact', exact=True); time.sleep(1.2); tap('Voice call'); until(f'{name}: B rings', rings, 40)
def over():
    """Nothing of the call is left, on neither side."""
    for p in (A, B):
        if serves(p):
            e2e.front(p); time.sleep(1.5)
            if find('End', exact=True): e2e.press('End')
    until('the call is over on both sides', lambda: not serves(A) and not serves(B) and not note(), 25); panel(False); time.sleep(2)
def rows(*steps):
    """Every way by itself: one that fails is written down, and the next one is tried all the same."""
    bad = []
    for name, f in steps:
        t = time.time()
        try: f(name); print(f'   {name}: ok, {time.time() - t:.0f} s', flush=True)
        except Exception as x: bad.append(name); shot('FAIL-' + name.replace(' ', '-')); print(f'   {name}: NOT RIGHT, {str(x)[:500]}', flush=True)
        try: over()
        except Exception as x: bad.append(name + ', the end'); print('   the end:', str(x)[:300], flush=True)
    assert not bad, bad

def heads(word, then):
    def f(name):
        ring(name); b = there(word, 10); shot('own-' + name.replace(' ', '-')); assert b, f'{word} does not come down: {[n[0] for n in seen() if n[0]][:30]}'
        time.sleep(20); b = there(word, 4); assert b, 'it went away while it was still ringing'; assert rings(), 'it does not ring any more'
        touch(b); until(name, then)
    return f
def drawn(word, then):
    def f(name):
        ring(name); panel(); b = there(word, 4)
        if not b: o = there('Expand', 3); o and touch(o); time.sleep(1); b = there(word, 5)
        shot('own-' + name.replace(' ', '-')); assert b, f'{word} is not in the panel: {[n[0] for n in seen() if n[0]][:30]}'; touch(b); until(name, then)
    return f
def gone(): return not serves(B) and not note()
def away(name):
    """Pushed up, it goes into the panel and rings on; pushed aside there, it stays."""
    ring(name); b = there('Answer', 10); assert b, 'it does not come down'
    w = int(sh('wm size').split()[-1].split('x')[0]); sh(f'input swipe {w // 2} {b[1]} {w // 2} 5 120'); time.sleep(2); assert rings(), 'pushed up, it is lost'; shot('own-pushed-up')
    panel(); b = there('Decline', 6); assert b, 'not in the panel'
    y = b[1] - 40; sh(f'input swipe {w // 5} {y} {w - 20} {y} 150'); time.sleep(2); assert rings(), 'pushed aside, it is lost'; shot('own-pushed-aside')
    panel(False); panel(); b = there('Answer', 6); assert b, 'no Answer after that'; touch(b); until(name, talks)
def held(name):
    """The running call: it stays in the panel when it is pushed aside, and is ended from there."""
    ring(name); panel(); b = there('Answer', 6); assert b, 'no Answer'; touch(b); until('it runs', talks); sh('input keyevent 3'); time.sleep(1.5); shot('own-running-line')
    panel(); shot('own-running'); b = there('Hang up', 4) or there('End', 4); assert b, f'no way to end it: {[n[0] for n in seen() if n[0]][:30]}'
    w = int(sh('wm size').split()[-1].split('x')[0]); y = b[1] - 40; sh(f'input swipe {w // 5} {y} {w - 20} {y} 150'); time.sleep(2); assert talks(), 'pushed aside, it is lost'
    panel(False); panel(); b = there('Hang up', 4) or there('End', 4); assert b, 'no way to end it after that'; touch(b); until(name, gone)
def ringing():
    rows(('heads-up answer', heads('Answer', talks)), ('heads-up decline', heads('Decline', gone)), ('panel answer', drawn('Answer', talks)), ('panel decline', drawn('Decline', gone)), ('pushed away', away), ('running', held))

def dark(word, then):
    def f(name):
        e2e.front(B); time.sleep(2); e2e.home(A); tap('Contact', exact=True); time.sleep(1.2)
        # The caller lies on the same phone: the call goes out, and the screen is off before it arrives.
        tap('Voice call'); sh('input keyevent 223'); until('B rings', rings, 40); time.sleep(5)
        on = 'mWakefulness=Awake' in sh('dumpsys power', ok=False); shot('own-' + name.replace(' ', '-')); assert on, 'the screen stays dark'
        top = sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'", ok=False); assert 'CallActivity' in top and B in top, f'the page of the call is not in front: {top[:300]}'
        b = there(word, 8); assert b, f'{word} is not on the page: {[n[0] for n in seen() if n[0]][:30]}'; touch(b); until(name, then)
    return f
def locked():
    """A phone that lies there dark, with a code: the call lights it up, fills it, and is answered and declined without the code."""
    sh('locksettings set-pin 2580')
    try: rows(('locked answer', dark('Answer', talks)), ('locked decline', dark('Decline', gone)))
    finally: sh('locksettings clear --old 2580', ok=False); sh('input keyevent 224; wm dismiss-keyguard; input keyevent 82', ok=False); time.sleep(2)

def show(what): r = sh(f"am broadcast -n {B}/app.relay.Show --es what '{what}'"); assert 'data="shown' in r, r; time.sleep(1.2)
def waiting():
    """The note of a second call: Android takes it (from Android 12 on it refused it), quietly, with its buttons."""
    sh('input keyevent 3'); show('waiting'); time.sleep(1.5)
    r = sh('dumpsys notification --noredact', ok=False); assert 'Calling while you are in a call' in r, 'Android did not take it'
    panel(); shot('own-waiting'); ok = there('Decline', 5) or there('Expand', 2); panel(False); show('clear'); assert ok, 'no buttons'

KINDS = ('one message', 'a long one', 'a photo', 'a group', 'nothing said', 'reaction', 'missed', 'missed, no name', 'reminder', 'not sent', 'a turn', 'location', 'sending', 'download', 'connection', 'locked')
def kinds():
    """Every kind as it comes down, small and large in the panel; and the app's own buttons answer to a touch there."""
    sh('input keyevent 3'); bad = []
    for n, k in enumerate(KINDS):
        name = f'kind-{n:02}-' + re.sub('[^a-z]+', '-', k); show(k); shot(name + '-down'); panel(); shot(name + '-panel')
        o = there('Expand', 2)
        if o: touch(o); time.sleep(1.2); shot(name + '-large')
        said = [bare(x[0]) for x in seen() if x[0]]
        if k in ('reminder', 'location', 'download'):
            for w in {'reminder': ('Done', 'In 10 minutes')}.get(k, ('Stop',)):
                if said.count(w) != 1: bad.append(f'{k}: {w} stands there {said.count(w)} times')
            b = there('Done' if k == 'reminder' else 'Stop', 3)
            if b:
                touch(b); time.sleep(3); top = sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'", ok=False)
                if B not in top: bad.append(f'{k}: its button does nothing')
                sh('input keyevent 3')
        panel(False); show('clear')
    assert not bad, bad
