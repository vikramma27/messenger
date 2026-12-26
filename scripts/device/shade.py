"""The app's notifications as Android shows them: every kind in the panel and coming down over another app (STEPS="e2e:connect shade:waiting,kinds" python
run.py), and a call that is answered and declined from each place it can be (STEPS="two:headsup,panels,ended,onhold,locked" python two.py). A call needs two phones: with both
people on one, Android's own phone service ends the call that goes out when the one that comes in is answered."""
import re, time, xml.etree.ElementTree as E
import emu, e2e
from emu import sh, adb, tap, shot, find
A, B = e2e.A, e2e.B
def phone(n): pass # two.py puts its own here: 1 calls, 2 is called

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
def bare(t):
    """The word of a button alone: Android puts its icon as a sign of its own, and marks of direction, around it."""
    return re.sub(r'^\W+|[^\w.!?%)…]+$', '', t)
def there(word, s=8):
    """The place of a button in Android's own surface, waited for."""
    t = time.time(); n = 0
    while time.time() < t + s or n < 3: # one look takes some seconds on Android 15
        m = [x for x in seen() if x[6] in ('com.android.systemui', A, B) if bare(x[0]).lower() == word.lower()]; n += 1
        if m: return m[0][3]
        time.sleep(.3)
    print(f'   {word} not seen: {n} looks in {time.time() - t:.0f} s', flush=True); return None
def touch(b): sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}')
def press(word, then, what):
    """Touches the button once it stands still, and waits for what it does. The virtual phone loses about one touch in seventy before any app sees it: one without effect is written down and sent once more."""
    for n in (1, 2):
        b = there(word, 12); end = time.time() + 8
        while b and (c := there(word, 3)) != b and time.time() < end: b = c
        assert b or n == 2, f'{word} is not there: {[x[0] for x in seen() if x[0]][:40]}'
        if b: touch(b)
        try: return until(what, then, 25)
        except AssertionError:
            if n == 2 or not there(word, 2): raise
            print(f'   {what}: the touch had no effect, once more', flush=True)
def panel(open=True): sh('cmd statusbar ' + ('expand-notifications' if open else 'collapse')); time.sleep(1.5)

def note():
    """What Android keeps of the call notification of the first app (number 3), or nothing."""
    for r in re.split(r'\n(?=\s+NotificationRecord\()', sh('dumpsys notification --noredact', ok=False)):
        if f'pkg={A} ' in r and re.search(r'\bid=3\b', r[:400]): return r
    return ''
def rings(): return 'channel=calls' in note() or 'mId=\'calls\'' in note() or 'Incoming' in note()
def serves(p): return 'CallService' in sh(f'dumpsys activity services {p}', ok=False)
def until(what, f, s=20):
    end = time.time() + s
    while time.time() < end:
        if f(): return
        time.sleep(.5)
    shot('FAIL-own'); raise AssertionError(f'{what}: not within {s} s. There is: {[n[0] for n in seen() if n[0]][:40]}')

def clock():
    """The page of the call is in front and counts: both people are in it."""
    return any(n[6] == A and re.fullmatch(r'\d\d:\d\d(:\d\d)?', n[0]) for n in seen())
def talks():
    """It runs on both phones, not only in the words of one."""
    phone(1); one = clock(); phone(2); return one and 'Call in progress' in note() and clock()
def ring(name):
    """1 calls; 2 lies there with its home screen in front, and rings."""
    phone(2); sh('input keyevent 3'); phone(1); e2e.home(A); tap('Contact', exact=True); time.sleep(1.2); tap('Voice call'); phone(2); until(f'{name}: it rings', rings, 40)
def over():
    """Ended on the page of the call; nothing of it is left, on neither side."""
    for n in (1, 2):
        phone(n); panel(False)
        if note():
            try: e2e.callpage(A); e2e.press('End')
            except AssertionError as x: print('   no page to end it on phone', n, str(x)[:160], flush=True)
            time.sleep(4)
    for n in (1, 2): phone(n); until(f'the call is over on phone {n}', lambda: not serves(A) and not note(), 25)
    time.sleep(2)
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
        time.sleep(15); assert there(word, 4), 'it went away while it was still ringing'; assert rings(), 'it does not ring any more'
        press(word, then, name)
    return f
def drawn(word, then):
    def f(name):
        ring(name); panel()
        if not there(word, 4): o = there('Expand', 3); o and touch(o)
        shot('own-' + name.replace(' ', '-')); press(word, then, name)
    return f
def gone(): return not serves(A) and not note()
def aside(b):
    """Pushes the notification that holds this button to the side."""
    w = int(sh('wm size').split()[-1].split('x')[0]); y = b[1] - 40; sh(f'input swipe {w // 5} {y} {w - 20} {y} 150'); time.sleep(2)
def away(name):
    """Pushed up, it goes into the panel and rings on; pushed aside there, it stays."""
    ring(name); b = there('Answer', 10); assert b, 'it does not come down'
    w = int(sh('wm size').split()[-1].split('x')[0]); sh(f'input swipe {w // 2} {b[1]} {w // 2} 5 120'); time.sleep(1.5); assert rings(), 'pushed up, it is lost'; shot('own-pushed-up')
    panel(); b = there('Decline', 12); shot('own-pushed-up-panel'); assert b, 'not in the panel'; aside(b); assert rings(), 'pushed aside, it is lost'; shot('own-pushed-aside')
    panel(False); panel(); press('Answer', talks, name)
def held(name):
    """The running call: it stays in the panel when it is pushed aside, counts, and is ended from there."""
    ring(name); panel()
    if not there('Decline', 4): o = there('Expand', 3); o and touch(o)
    # While its clock counts, the screen never rests for a second, and Android's reader gives nothing back. The one button of the running call stands where Decline stood.
    b = there('Decline', 12); assert b, 'not in the panel'; press('Answer', talks, 'it runs'); sh('input keyevent 3'); time.sleep(1.5); shot('own-running-line')
    panel(); time.sleep(1); shot('own-running'); fold = re.findall(r'\S*(?:ranker_group|Aggregate_)\S*', note()); assert not fold, f'Android folded it into a group: {fold[:2]}'; aside(b); assert 'Call in progress' in note(), 'pushed aside, it is lost'; panel(False); panel(); ran = counts(); shot('own-running-pushed-aside')
    for n in (1, 2):
        touch(b if n == 1 else [b[0], b[1], (b[0] + b[2]) // 2, b[3]]) # a shorter button may stand more to the left
        try: until(name, gone, 20); break
        except AssertionError:
            if n == 2: raise
            print('   the touch had no effect, once more', flush=True); sh('input keyevent 3'); panel(); time.sleep(1)
    assert ran, 'the notification does not say how long the call has lasted'
def ended(): rows(('running', held))
def counts(): return 'showChronometer=Boolean (true)' in note()
def hold(name):
    """An ordinary call of the phone comes and is taken: this one waits, its note says so and counts no longer. Afterwards it goes on."""
    ring(name); panel(); press('Answer', talks, 'it runs'); panel(False); until('the clock runs', counts); adb('emu', 'gsm', 'call', '5550100')
    try:
        until('the phone itself rings', lambda: 'mCallState=1' in sh('dumpsys telephony.registry'), 20); time.sleep(2); sh('input keyevent 5')
        until('the note says that it waits', lambda: 'On hold' in note() and not counts(), 25); time.sleep(3); sh('input keyevent 3'); time.sleep(1.5); panel(); shot('own-on-hold'); panel(False)
    finally: adb('emu', 'gsm', 'cancel', '5550100', ok=False); time.sleep(4)
    if 'On hold' in note(): e2e.callpage(A); shot('own-on-hold-page'); tap('Back to this call')
    until('it goes on, with its clock', lambda: 'Call in progress' in note() and counts(), 25)
def headsup(): rows(('heads-up answer', heads('Answer', talks)), ('heads-up decline', heads('Decline', gone)))
def panels(): rows(('panel answer', drawn('Answer', talks)), ('panel decline', drawn('Decline', gone)), ('pushed away', away))
def onhold(): rows(('on hold', hold))

def closed(): return re.search(r'(KeyguardShowing|mKeyguardShowing|showing)=true', sh('dumpsys activity activities | grep -i keyguard', ok=False)) is not None
def open_up():
    """Types the code of the phone, as its owner does."""
    sh('input keyevent 224; wm dismiss-keyguard', ok=False); time.sleep(1.5)
    if closed(): sh('input text 2580; input keyevent 66', ok=False); time.sleep(2)
def dark(word, then):
    def f(name):
        phone(2); open_up(); sh('input keyevent 3; input keyevent 223'); time.sleep(3); assert 'mWakefulness=Awake' not in sh('dumpsys power', ok=False), 'the phone does not sleep'
        phone(1); e2e.home(A); tap('Contact', exact=True); time.sleep(1.2); tap('Voice call'); phone(2); until('it rings', rings, 40); time.sleep(4)
        on = 'mWakefulness=Awake' in sh('dumpsys power', ok=False); shot('own-' + name.replace(' ', '-')); assert on, 'the screen stays dark'; assert closed(), 'the phone was not locked'
        top = sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'", ok=False); assert 'CallActivity' in top, f'the page of the call is not in front: {top[:300]}'
        press(word, then, name); print('   still locked:', closed(), flush=True); shot('own-' + name.replace(' ', '-') + '-after')
    return f
def locked():
    """A phone that lies there dark, with a code: the call lights it up, fills it, and is answered and declined without the code."""
    phone(2); sh('locksettings set-pin 2580')
    try: rows(('locked answer', dark('Accept', talks)), ('locked decline', dark('Decline', gone)))
    finally: phone(2); open_up(); sh('locksettings clear --old 2580', ok=False); sh('input keyevent 224; wm dismiss-keyguard', ok=False); time.sleep(2)

def show(what): r = sh(f"am broadcast -n {B}/app.relay.Show --es what '{what}'"); assert 'data="shown' in r, r; time.sleep(1.2)
def waiting():
    """The note of a second call: Android takes it (from Android 12 on it refused it), quietly, with its buttons."""
    sh('input keyevent 3'); show('waiting'); time.sleep(1.5)
    r = sh('dumpsys notification --noredact', ok=False); assert 'Calling while you are in a call' in r, 'Android did not take it'
    panel(); shot('own-waiting'); ok = there('Decline', 5) or there('Expand', 2); panel(False); show('clear'); assert ok, 'no buttons'

KINDS = ('one message', 'a long one', 'a photo', 'a group', 'nothing said', 'reaction', 'missed', 'missed, no name', 'reminder', 'not sent', 'a turn', 'location', 'sending', 'download', 'connection', 'locked', 'a full Drive')
def kind(n, k, bad):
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
def kinds():
    """Every kind as it comes down, small and large in the panel; and the app's own buttons answer to a touch there."""
    sh('input keyevent 3'); bad = []
    for n, k in enumerate(KINDS):
        try: kind(n, k, bad)
        except Exception as x: bad.append(f'{k}: {str(x)[:200]}'); panel(False)
    assert not bad, bad
