"""The app's notifications as Android shows them: every kind in the panel and coming down over another app (STEPS="e2e:connect shade:waiting,kinds" python
run.py), and a call that is answered and declined from each place it can be (STEPS="two:headsup,panels,ended,onhold,locked" python two.py). A call needs two phones: with both
people on one, Android's own phone service ends the call that goes out when the one that comes in is answered."""
import re, time, xml.etree.ElementTree as E
import emu, e2e
from emu import sh, adb, tap, shot, find, see, back, words, write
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
        if word in ('Answer', 'Decline') and android() == 29 and (b := coloured(word)): return b
        time.sleep(.3)
    print(f'   {word} not seen: {n} looks in {time.time() - t:.0f} s', flush=True); return None
def coloured(word):
    """Android 10 shows the call that has come down, and its reader of the screen does not name it. So the green and the red button are looked for in the picture."""
    import io
    from PIL import Image
    p = Image.open(io.BytesIO(adb('exec-out', 'screencap -p', raw=True))).convert('RGB'); w, h = p.size; of = (lambda r, g, b: g > 85 and g > r + 40 and g > b + 25) if word == 'Answer' else (lambda r, g, b: r > 150 and r > g + 90 and r > b + 90)
    at = [(x, y) for y in range(0, h // 3, 4) for x in range(0, w, 4) if of(*p.getpixel((x, y)))]
    if len(at) < 200: return None
    return [min(x for x, _ in at), min(y for _, y in at), max(x for x, _ in at), max(y for _, y in at)]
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
def panel(open=True):
    """Opens or shuts the panel. Told to open while it is still shutting, Android forgets it: then once more, as a person pulls once more."""
    for n in range(3):
        sh('cmd statusbar ' + ('expand-notifications' if open else 'collapse')); time.sleep(1.5)
        if not open or re.search(r'mCurrentFocus=\S+ \S+ (NotificationShade|StatusBar)', sh('dumpsys window | grep mCurrentFocus', ok=False)): return
    print('   the panel does not say that it is open', flush=True)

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
    """The page of the call is in front and counts: both people are in it. Up to Android 11 a page that counts can hardly be read, so there the note says that it counts."""
    if android() < 31: return counts() and 'CallActivity' in sh('dumpsys activity activities | grep -i resumedactivity', ok=False)
    return any(n[6] == A and re.fullmatch(r'\d\d:\d\d(:\d\d)?', n[0]) for n in seen())
def talks():
    """It runs on both phones, not only in the words of one."""
    phone(1); one = clock(); phone(2); return one and 'Call in progress' in note() and clock()
def line():
    """What Google's part of this phone says about its own line, without the long numbers that name the phone."""
    t = sh("dumpsys activity service com.google.android.gms/.gcm.GcmService", ok=False)
    return [re.sub(r'\d{9,}', '...', x.strip())[:170] for x in t.splitlines() if re.search(r'connect|heartbeat|alive|last (ping|ack)|socket', x, re.I)][:14]
def awake(most=100):
    """Google's line of this phone is looked at, and waited for: when the network has dropped it unseen, Google waits a minute for the answer and then opens a new one, and a call made meanwhile never arrives."""
    def seen(): m = re.search(r'connected=\S+.*?streamId=(\d+)/(\d+),connects=(\d+)', ' '.join(line())); return tuple(map(int, m.groups())) if m else None
    was = seen(); e2e.heartbeat(); t = time.time()
    if not was and not seen(): time.sleep(3); return print("   Google's line does not tell how it is", flush=True)
    while time.time() - t < most:
        now = seen()
        if now and (not was or now[2] != was[2] or now[0] > was[0] and now[1] > was[1]): return print(f"   Google's line answered after {time.time() - t:.0f} s", flush=True) if time.time() - t > 5 else None
        time.sleep(1)
    print(f"   Google's line did not answer in {most} s: {was}, {seen()}", flush=True)
def ring(name, asked=True):
    """1 calls; 2 lies there with its home screen in front, and rings. Android takes the internet away from an app a few seconds after it has left the screen: from then on only
    Google's line reaches it, and the network around these phones drops that one unseen (e2e.heartbeat), so Google is asked to look at it first."""
    phone(2); sh('input keyevent 3')
    if asked: awake()
    phone(1); e2e.home(A); tap('Contact', exact=True); time.sleep(1.2); e2e.dial('Voice call'); phone(2); until(f'{name}: it rings', rings, 40)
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
def logs(name):
    """What both phones wrote down lately, into the pictures: why a call ended by itself cannot be seen on a screen."""
    for n in (1, 2):
        try: phone(n); open(emu.OUT + f'LOG-{name.replace(" ", "-")}-{n}.txt', 'w', encoding='utf-8').write('\n'.join(emu.adb('logcat', '-d', '-b', 'main,system,events,crash', '-v', 'time', ok=False).splitlines()[-9000:]))
        except Exception as x: print('   no log of phone', n, str(x)[:200], flush=True)
        try: print(f"   Google's line on phone {n}:", *line(), sep='\n      ', flush=True)
        except Exception as x: print("   nothing about Google's line", n, str(x)[:200], flush=True)
        try:
            for f, t in traces(): open(emu.OUT + f'TRACE-{name.replace(" ", "-")}-{n}-{f}.txt', 'w', encoding='utf-8').write(t)
        except Exception as x: print('   no traces of phone', n, str(x)[:200], flush=True)
def root():
    if 'uid=0' not in sh('id', ok=False): adb('root', ok=False); time.sleep(4); adb('wait-for-device', ok=False); time.sleep(2)
def traces():
    """What every thread of our app did when Android found that it does not answer, or when it was asked (kill -3)."""
    root(); got = [(f, sh(f'cat /data/anr/{f}', ok=False)) for f in sh('ls -tr /data/anr', ok=False).split()[-12:]]
    return [(f, t) for f, t in got if f'Cmd line: {A}' in t]
def thread(t, name):
    """The part of a trace that belongs to one thread."""
    m = re.search(r'^"' + re.escape(name) + r'.*?(?=^$)', t, re.M | re.S); return m.group(0).splitlines() if m else []
def rows(*steps):
    """Every way by itself: one that fails is written down, and the next one is tried all the same."""
    bad = []
    for name, f in steps:
        t = time.time()
        try: f(name); print(f'   {name}: ok, {time.time() - t:.0f} s', flush=True)
        except Exception as x: bad.append(name); shot('FAIL-' + name.replace(' ', '-')); print(f'   {name}: NOT RIGHT, {str(x)[:500]}', flush=True); logs(name)
        try: over()
        except Exception as x: bad.append(name + ', the end'); print('   the end:', str(x)[:300], flush=True)
    assert not bad, bad

def heads(word, then):
    def f(name):
        ring(name); t = time.time(); b = there(word, 10); shot('own-' + name.replace(' ', '-')); assert b, f'{word} does not come down: {[n[0] for n in seen() if n[0]][:30]}'
        time.sleep(max(0, 15 - (time.time() - t))); assert there(word, 4), 'it went away while it was still ringing'; assert rings(), 'it does not ring any more'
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
    w = int(sh('wm size').split()[-1].split('x')[0]); sh(f'input swipe {w // 2} {b[1] - 40} {w // 2} 5 120'); time.sleep(1.5); assert rings(), 'pushed up, it is lost or answered'; shot('own-pushed-up')
    panel(); b = there('Decline', 12); shot('own-pushed-up-panel'); assert b, 'not in the panel'; aside(b); assert rings(), 'pushed aside, it is lost'; shot('own-pushed-aside')
    # It rings for forty seconds, and a slow virtual phone has used them up by now: answered is a call of its own.
    panel(False); panel(); assert there('Answer', 12) or not rings(), 'its button is gone'; until('it rang out', gone, 60); drawn('Answer', talks)(name)
def held(name):
    """The running call: it stays in the panel when it is pushed aside, counts, and is ended from there."""
    ring(name); panel()
    if not there('Decline', 4): o = there('Expand', 3); o and touch(o)
    # While its clock counts, the screen never rests for a second, and Android's reader gives nothing back. The one button of the running call stands where Decline stood.
    b = there('Decline', 12); assert b, 'not in the panel'; press('Answer', talks, 'it runs'); sh('input keyevent 3'); time.sleep(1.5); shot('own-running-line')
    panel(); time.sleep(1); shot('own-running'); fold = re.findall(r'\S*(?:ranker_group|Aggregate_)\S*', note()); assert not fold, f'Android folded it into a group: {fold[:2]}'; aside(b); assert 'Call in progress' in note(), 'pushed aside, it is lost'; panel(False); panel(); ran = counts(); shot('own-running-pushed-aside')
    if android() < 31: up = 48 * int(sh('wm density').split()[-1]) // 160; b = [b[0], b[1] - up, b[2], b[3] - up] # there a running call stands above the list, without the line "Notifications" that stood over the one that rang
    for n in (1, 2):
        touch(b if n == 1 else [b[0], b[1], (b[0] + b[2]) // 2, b[3]]) # a shorter button may stand more to the left
        try: until(name, gone, 20); break
        except AssertionError:
            if n == 2: raise
            print('   the touch had no effect, once more', flush=True); sh('input keyevent 3'); panel(); time.sleep(1)
    assert ran, 'the notification does not say how long the call has lasted'
def frozen():
    """What the app waits for while the page of an answered call opens: every second for seven seconds each of its threads is asked. Twice held up for
    two seconds or longer is enough to read the reason; otherwise ten calls."""
    caught = 0
    for n in (1, 2): phone(n); root(); sh('logcat -G 16M', ok=False)
    for k in range(1, 11):
        name = f'frozen {k}'; ring(name); b = there('Answer', 12); assert b, 'it does not come down'; sh('rm -f /data/anr/*', ok=False)
        sh(f'p=$(pidof {A}); input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}; for i in 1 2 3 4 5 6 7; do kill -3 $p; sleep 1; done', ok=False); time.sleep(3)
        got = traces(); held_up = 0
        for f, t in got:
            m = thread(t, 'main'); idle = any('nativePollOnce' in x for x in m[:14]); held_up += not idle
            if idle: continue
            print(f'   {name}, {f}:', flush=True)
            for who, most in (('main', 34), ('RenderThread', 16), ('signaling_threa', 14), ('worker_thread', 14), ('AudioTrack', 8)):
                for x in thread(t, who)[:most]: print('      ' + x.strip()[:190], flush=True)
        print(f'   {name}: {len(got)} traces, the main thread was busy or waiting in {held_up}', flush=True)
        if held_up > 1:
            caught += held_up > 2; logs(name)
        try: over()
        except Exception as x: print('   the end:', str(x)[:300], flush=True)
        sh('rm -f /data/anr/*', ok=False) # these were asked for: at the end of the run only what Android itself wrote down counts
        if caught > 1: break
def ended(): rows(('running', held))
def counts(): return 'showChronometer=Boolean (true)' in note()
def reached():
    """Phone 2 can be called the ordinary way. Now and then a virtual phone has no mobile network, and then nothing rings: it is switched off and on once."""
    phone(2); there = lambda: 'mVoiceRegState=0' in sh('dumpsys telephony.registry')
    if there(): return
    print('   phone 2 has no mobile network: switched off and on', flush=True)
    for w in ('enable', 'disable'): sh('cmd connectivity airplane-mode ' + w, ok=False); time.sleep(5)
    end = time.time() + 60
    while time.time() < end:
        if there(): time.sleep(10); return
        time.sleep(2)
    raise AssertionError('the virtual phone 2 has no mobile network at all: this says nothing about the app')
def hold(name):
    """An ordinary call of the phone comes and is taken: this one waits, its note says so and counts no longer. Afterwards it goes on."""
    import measure
    reached(); ring(name); panel(); press('Answer', talks, 'it runs'); panel(False); until('the clock runs', counts); adb('emu', 'gsm', 'call', '5550100')
    try:
        until('the phone itself rings', lambda: 'mCallState=1' in sh('dumpsys telephony.registry'), 20); time.sleep(2); sh('input keyevent 5')
        taken = lambda: 'mCallState=1' not in sh('dumpsys telephony.registry')
        end = time.time() + 6
        while not taken() and time.time() < end: time.sleep(.5)
        if not taken(): # the key was lost: then with the finger, on the note of the phone itself
            b = next((x[3] for x in seen() if bare(x[0]).lower() == 'answer'), None); print('   the key did not take it: touched', b, flush=True); b and touch(b); until('the ordinary call is taken', taken, 10)
        until('the note says that it waits', lambda: 'On hold' in note() and not counts(), 25); time.sleep(3); sh('input keyevent 3'); time.sleep(1.5); panel(); shot('own-on-hold'); panel(False)
        # the other phone says it too: on two real phones it went on saying "Call in progress"
        phone(1); until('the note of the other phone says it', lambda: 'On hold' in note() and not counts(), 15); e2e.callpage(A); see('is on another call'); shot('own-on-hold-there'); phone(2)
    finally: adb('emu', 'gsm', 'cancel', '5550100', ok=False); time.sleep(4)
    if 'On hold' in note():
        sh(f'dumpsys gfxinfo {A} reset', ok=False)
        try: e2e.callpage(A)
        finally: print(f'   {name}: back in the app, the longest picture took {measure.longest(A)} ms', flush=True)
        shot('own-on-hold-page'); tap('Back to this call')
    until('it goes on, with its clock', lambda: 'Call in progress' in note() and counts(), 25)
    phone(1); until('at the other phone too', lambda: 'Call in progress' in note() and counts(), 15); phone(2)
def headsup(): rows(('heads-up answer', heads('Answer', talks)), ('heads-up decline', heads('Decline', gone)))
def panels(): rows(('panel answer', drawn('Answer', talks)), ('panel decline', drawn('Decline', gone)), ('pushed away', away))
def onhold(): rows(('on hold', hold))
def onholds(): rows(*[(f'on hold {k}', hold) for k in range(1, 5)])
def answers():
    """Declined and answered from the panel, again and again: once such a call ended by itself after nine seconds. Each one is still there fifteen seconds later."""
    def stays(name): drawn('Answer', talks)(name); time.sleep(15); assert talks(), 'it ended by itself'
    for n in (1, 2): phone(n); sh('logcat -G 16M', ok=False)
    rows(*[(f'{what} {k}', f) for k in range(1, 8) for what, f in (('declined', heads('Decline', gone)), ('answered', stays))])
def net(): return re.search(r'Active default network: (\d+)', sh('dumpsys connectivity | grep -m1 "Active default network"', ok=False)) is not None
def mobile(n):
    """Without the Wi-Fi this phone has another network. Now and then a virtual phone starts without one, and then no app can go on talking."""
    try:
        sh('svc wifi disable'); time.sleep(4)
        for k in range(3):
            end = time.time() + 30
            while time.time() < end:
                if net(): print(f'   phone {n} has a mobile network', flush=True); return
                time.sleep(1)
            print(f'   phone {n} has no mobile network yet: switched off and on', flush=True); sh('svc data disable', ok=False); time.sleep(3); sh('svc data enable', ok=False)
        raise AssertionError(f'the virtual phone {n} has no mobile network at all: this says nothing about the app')
    finally: sh('svc wifi enable', ok=False); until(f'phone {n} is back on the Wi-Fi', net, 60); time.sleep(6)
def rest():
    """How many seconds until Google looks at its line by itself: it does so when nothing has come over it for nine or ten minutes."""
    m = re.search(r'Heartbeat: alarm\((\d+):(\d+)', '\n'.join(line())); return int(m[1]) * 60 + int(m[2]) if m else None
def stillness():
    """Why the first call after a quiet time does not always ring here: nothing comes until shortly before Google would look at its line, then a call as it is; once more, and Google is
    asked to look at it first. It waits a minute for an answer before it opens a new one."""
    for n in (1, 2): phone(n); sh('logcat -G 16M', ok=False)
    got = {}
    for asked in (False, True):
        phone(2); sh('input keyevent 3'); end = time.time() + 620; phone(2)
        while time.time() < end and (rest() or 999) > 45: time.sleep(8)
        what = 'Google was asked' if asked else 'as it is'; print('   before the call:', *line()[:5], sep='\n      ', flush=True)
        if asked: e2e.heartbeat(); time.sleep(80); print('   after Google was asked:', *line()[:5], sep='\n      ', flush=True)
        t = time.time()
        try: ring(what, False); got[what] = f'rang after {time.time() - t:.0f} s'
        except AssertionError:
            logs(what); phone(2); end = time.time() + 600; got[what] = 'did not ring, and nothing came within ten minutes'
            while time.time() < end:
                if any(f'pkg={A} ' in r and 'Missed ' in r[:6000] for r in re.split(r'\n(?=\s+NotificationRecord\()', sh('dumpsys notification --noredact', ok=False))): got[what] = f'did not ring; the missed call was told after {time.time() - t:.0f} s'; break
                time.sleep(3)
        print('   ', what, ':', got[what], flush=True); over()
    assert got['Google was asked'].startswith('rang'), got
def _typed():
    """The words that come one by one are all there: on a busy machine they take longer than any time set beforehand, and what came after the sending stood in the field."""
    end = time.time() + 120; was = None; n = 0
    while time.time() < end and n < 3: # three looks without a new letter
        now = next((x[0] for x in seen() if x[6] == A and 'until then' in (x[0] or '')), None); n = n + 1 if now and now == was else 0; was = now; time.sleep(1)
def signs():
    """What one person sees of the other: online, typing, recording, last here; and what becomes of a message: waiting, sent, delivered, read, all four in one picture."""
    def says(what, text, s=60): until(f'{text!r} is {what}', lambda: any(text in w and w.rstrip().endswith(what) for w in words()), s)
    def top(what, s=40): until(f'the line under the name: {what}', lambda: any(w.startswith(what) for w in words()), s)
    def tell(text): write('Message', text); tap('Send', exact=True); time.sleep(1.5); e2e.hide()
    def field(): b = see('Message', exact=True)[3]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(1.5)
    phone(2); sh(f'pm grant {A} android.permission.RECORD_AUDIO', ok=False); e2e.home(A); tap('Local User', exact=True); phone(1); e2e.home(A); tap('Contact', exact=True)
    top('Online'); shot('si-1-online'); tell('Are you coming tonight?'); says('read', 'Are you coming tonight?')
    phone(2); field(); sh("nohup sh -c 'for w in Yes, %sI %swill %sbe %sthere %sat %seight %sand %sbring %sthe %sbread %sfrom %sthe %sbakery %sby %sthe %slake %sif %sit %sis %sopen %suntil %sthen; do input text $w; sleep 1; done' >/dev/null 2>&1 &")
    phone(1); time.sleep(3)
    for k in range(4): shot(f'si-2-typing-{k}'); time.sleep(.6)
    top('typing', 15); back(); time.sleep(1.5); shot('si-3-typing-list'); assert any('typing' in w for w in words()), words()[:30]; tap('Contact', exact=True)
    phone(2); _typed(); tap('Send', exact=True); time.sleep(2); e2e.hide(); b = see('Record a voice message')[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    sh(f"nohup sh -c 'input swipe {x} {y} {x} {y} 14000' >/dev/null 2>&1 &"); phone(1); time.sleep(4)
    for k in range(3): shot(f'si-4-recording-{k}'); time.sleep(.8)
    print('   while they record:', words()[:4], flush=True); time.sleep(10)
    phone(2); sh('input keyevent 3'); phone(1); top('Last here', 90); shot('si-5-last-here')
    phone(2); e2e.heartbeat(); phone(1); tell('I will save you a seat'); says('delivered', 'I will save you a seat', 90)
    phone(2); sh('cmd connectivity airplane-mode enable'); time.sleep(5); phone(1); tell('Call me when you leave'); says('sent', 'Call me when you leave')
    sh('cmd connectivity airplane-mode enable'); time.sleep(4); tell('The door is open'); says('waiting', 'The door is open'); time.sleep(1); shot('si-6-all-four'); print('  ', [w for w in words() if w.startswith('You: ')], flush=True)
    back(); time.sleep(1.5); shot('si-7-list-waiting'); tap('Contact', exact=True)
    for n in (1, 2): phone(n); sh('cmd connectivity airplane-mode disable')
    phone(2); time.sleep(8); e2e.home(A); tap('Local User', exact=True); see('The door is open', 90); phone(1); says('read', 'The door is open', 60); shot('si-8-all-read')
def first():
    """The very first call between two new phones, as it is. When it does not ring: what Google's part of the called phone says about its line, until the missed call is told."""
    for n in (1, 2): phone(n); sh('logcat -G 16M', ok=False)
    phone(2); print('   before the call:', *line()[:6], sep='\n      ', flush=True); t = time.time()
    try: ring('first', False); print(f'   rang after {time.time() - t:.0f} s', flush=True)
    except AssertionError:
        logs('first'); phone(2); told = None
        while time.time() < t + 420 and told is None:
            print(f'   {time.time() - t:.0f} s:', ' | '.join(x for x in line() if re.search('connected=|streamId|connectTime|alarm|ping|Is client', x)), flush=True)
            if any(f'pkg={A} ' in r and 'Missed ' in r[:6000] for r in re.split(r'\n(?=\s+NotificationRecord\()', sh('dumpsys notification --noredact', ok=False))): told = time.time() - t
            time.sleep(8)
        logs('first-later'); print('   the missed call was told', 'never' if told is None else f'after {told:.0f} s', flush=True); raise
    over()
def leaves():
    """One of both leaves the Wi-Fi while the call rings, is answered or has just begun: it goes on over the mobile network."""
    def off(n, wait):
        def f(name):
            ring(name); panel(); b = there('Answer', 12); assert b, 'not in the panel'
            def cut(): phone(n); sh('svc wifi disable'); phone(2)
            try:
                if wait < 0: cut(); time.sleep(2)
                touch(b); time.sleep(max(0, wait))
                if wait >= 0: cut()
                until(f'{name}: they talk', talks, 60); time.sleep(20); assert talks(), 'it ended by itself'
            finally: phone(n); sh('svc wifi enable', ok=False); time.sleep(6); phone(2)
        return f
    for n in (1, 2): phone(n); sh('logcat -G 16M', ok=False); mobile(n)
    rows(*[(f'phone {n} leaves {what}', off(n, s)) for n in (1, 2) for what, s in (('while it rings', -1), ('as it is answered', 0), ('three seconds later', 3), ('eight seconds later', 8))])

def closed(): return re.search(r'(KeyguardShowing|mKeyguardShowing|showing)=true', sh('dumpsys activity activities | grep -i keyguard', ok=False)) is not None
def open_up():
    """Types the code of the phone, as its owner does."""
    sh('input keyevent 224; wm dismiss-keyguard', ok=False); time.sleep(1.5)
    if closed(): sh('input text 2580; input keyevent 66', ok=False); time.sleep(2)
def dark(word, then):
    def f(name):
        phone(2); open_up(); sh('input keyevent 3; input keyevent 223'); time.sleep(3); assert 'mWakefulness=Awake' not in sh('dumpsys power', ok=False), 'the phone does not sleep'
        e2e.heartbeat(); phone(1); e2e.home(A); tap('Contact', exact=True); time.sleep(1.2); e2e.dial('Voice call'); phone(2); until('it rings', rings, 40); time.sleep(4)
        on = 'mWakefulness=Awake' in sh('dumpsys power', ok=False); shot('own-' + name.replace(' ', '-')); assert on, 'the screen stays dark'; assert closed(), 'the phone was not locked'
        top = sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'", ok=False); assert 'CallActivity' in top, f'the page of the call is not in front: {top[:300]}'
        press(word, then, name); print('   still locked:', closed(), flush=True); shot('own-' + name.replace(' ', '-') + '-after')
    return f
def locked():
    """A phone that lies there dark, with a code: the call lights it up, fills it, and is answered and declined without the code."""
    phone(2); sh('locksettings set-pin 2580')
    try: rows(('locked answer', dark('Accept', talks)), ('locked decline', dark('Decline', gone)))
    finally: phone(2); open_up(); sh('locksettings clear --old 2580', ok=False); sh('input keyevent 224; wm dismiss-keyguard', ok=False); time.sleep(2)

# ---- messages on two phones: 1 writes, 2 shows another app and gets the note (STEPS="two:msglooks,msgreply,msgread,msgchats,msgphoto,msghidden,msgrow" python two.py)
def notes():
    """What Android keeps of the message notes of the app: the last words of each."""
    return '\n'.join(r for r in re.split(r'\n(?=\s+NotificationRecord\()', sh('dumpsys notification --noredact', ok=False)) if f'pkg={A} ' in r and re.search(r'\bid=1\b', r[:400]))
def stands(text): return f'({text})' in notes()
def arrow(title):
    """The arrow of the note with this title: others stand there, too."""
    x = seen(); y = lambda n: n[3][1] + n[3][3]; t = [n for n in x if bare(n[0]) == bare(title) and n[6] == 'com.android.systemui']; m = [n for n in x if n[0] in ('Expand', 'Collapse')]
    return min(m, key=lambda n: abs(y(n) - y(t[0])))[3] if t and m else None
def below(title, word, s=6):
    """This button of the note with this title: the nearest one under it."""
    t0 = time.time(); k = 0
    while time.time() < t0 + s or k < 2:
        x = seen(); k += 1; t = [n[3][1] for n in x if bare(n[0]) == bare(title) and n[6] == 'com.android.systemui']; m = sorted((n[3] for n in x if t and bare(n[0]).lower() == word.lower() and n[3][1] > min(t)), key=lambda b: b[1])
        beside = [n[3][1] for n in x if t and bare(n[0]) == 'Mark as read' and n[3][1] > min(t)]
        if word == 'Reply' and beside: m = [b for b in m if abs(b[1] - min(beside)) < 30] or m # up to Android 11 an arrow of ours says Reply, too
        if m: return m[0]
        time.sleep(.3)
    return None
def large(title, word):
    """Opens the note, and the group around it, until this button is there."""
    for _ in range(3):
        b = below(title, word)
        if b: return b
        o = arrow(title); assert o, f'{title} is not in the panel: {[n[0] for n in seen() if n[0]][:40]}'; touch(o); time.sleep(1.5)
    raise AssertionError(f'{title} has no button {word}: {[n[0] for n in seen() if n[0]][:40]}')
def slow():
    """Android's own setting for people who need more time: what comes down stays for a minute instead of five seconds, long enough to be read from outside."""
    lasts(60000)
def lasts(ms):
    for n in (1, 2): phone(n); sh(f'settings put secure accessibility_interactive_ui_timeout_ms {ms}; settings put secure accessibility_non_interactive_ui_timeout_ms {ms}')
def up():
    """Nothing hangs down over the home screen any more."""
    phone(2); panel(False); sh('input keyevent 3'); until('what came down is gone', lambda: (x := seen()) and not any(n[0] in ('Expand', 'Collapse') for n in x), 90)
def empty():
    """Everything is read on 2: the chats are opened."""
    phone(2); panel(False)
    for who in ('Local User', 'Circle'):
        e2e.home(A)
        if find(who, exact=True): tap(who, exact=True); time.sleep(1.5); e2e.hide()
    sh('input keyevent 3'); time.sleep(1)
def writes(text, who='Contact', says=None):
    phone(2); panel(False); sh('input keyevent 3'); phone(1); e2e.say(A, who, text); phone(2); until(f'the note says {text}', lambda: stands(says or text), 60)
def answer(b, text, name):
    """Touches Reply, types and sends; the words have to arrive on 1. A single word goes letter by letter: a note that hangs down swallows some on a slow phone."""
    touch(b); time.sleep(2)
    for w in re.findall(r'\S+ ?', text) if ' ' in text else text: sh("input text '" + w.replace(' ', '%s') + "'"); time.sleep(.6)
    time.sleep(1); shot(name + '-typed'); x = seen(); assert not x or any(text == n[0].strip() for n in x), f'typed wrongly: {[n[0] for n in x if n[0]][:30]}' # a screen that cannot be read at all says nothing: whether the words are right, 1 sees when they arrive
    s = there('Send', 4); touch(s) if s else sh('input keyevent 66')
def lines(title):
    """How many lines the conversation in this note has, as Android keeps it: the own answer is one of them."""
    n = [int(m[1]) for r in re.split(r'\n(?=\s+NotificationRecord\()', notes()) if f'({title})' in r and (m := re.search(r'android\.messages=Parcelable\[\] \((\d+)\)', r))]
    return max(n, default=0)
def once(text, title, name):
    """The own answer stands in the note, once, and after three seconds the note goes by itself. That is too short for the screen to be read, but Android can be asked, and there are pictures to look at."""
    end = time.time() + 12; n = 0
    while time.time() < end and (n := max(n, lines(title))) < 2: pass
    t0 = time.time(); held = []
    for i in range(6): shot(f'{name}-{i + 1}'); held.append((round(time.time() - t0, 1), lines(title)))
    print('   lines in the note after so many seconds:', held, flush=True)
    assert n == 2, f'the own answer never stood in the note: {n} lines'
    k = sum(bare(x[0]) == text or bare(x[0]).endswith(': ' + text) for x in seen()); assert k < 2, f'the own answer stands there {k} times'
    until('the answered note goes', lambda: not lines(title), 20); there_ = lambda: any(bare(x[0]) == title for x in seen()); end = time.time() + 15
    while time.time() < end and there_(): time.sleep(1)
    if there_(): print('   Android still draws the note, though its own list has it no more: the panel is shut and opened', flush=True); panel(False); time.sleep(1); panel(); assert not there_(), 'the answered note is still there after the panel was shut'
def arrives(text): phone(1); e2e.front(A); emu.see(text, 60); phone(2)
def msglooks():
    """The same message small, large and coming down, by day and by night: from Android 12 on the small one is ours, the two others are Android's, and they have to look like one thing."""
    lasts(25000); was = 'yes' in sh('cmd uimode night').lower()
    try:
        for mode in ('day', 'night'):
            phone(2); sh(f"cmd uimode night {'yes' if mode == 'night' else 'no'}"); time.sleep(3); empty(); writes('Lunch at one?'); b = there('Reply', 8); shot(f'msg-{mode}-down')
            assert b, 'what comes down has no Reply'; up(); panel(); large('Local User', 'Reply'); shot(f'msg-{mode}-large'); touch(arrow('Local User')); time.sleep(1.5); shot(f'msg-{mode}-small')
            assert android() < 31 or not below('Local User', 'Reply', 1), 'this is not the small one of ours'; panel(False)
    finally: phone(2); sh(f"cmd uimode night {'yes' if was else 'no'}"); time.sleep(3)
def msgreply():
    """Answered in the note, from the large one and from the one that comes down: the words arrive, and the own answer stands in the note."""
    slow(); empty(); writes('Lunch at one'); panel(); answer(large('Local User', 'Reply'), 'Yes, see you there', 'msg-reply-large'); once('Yes, see you there', 'Local User', 'msg-reply-large-answered'); arrives('Yes, see you there'); empty()
    writes('By the lake'); b = there('Reply', 10); assert b, 'what comes down has no Reply'; answer(b, 'Tea', 'msg-reply-down'); time.sleep(.5); shot('msg-reply-down-answered'); arrives('Tea'); empty()
def msgread():
    """Marked as read, from both: the note goes, and 1 learns that it was read."""
    slow(); empty()
    for text, where in (('One more thing', 'large'), ('And one for later', 'down')):
        writes(text)
        if where == 'large': panel(); b = large('Local User', 'Mark as read')
        else: b = there('Mark as read', 10); assert b, 'what comes down has no Mark as read'
        shot(f'msg-read-{where}'); touch(b); until('the note goes', lambda: not stands(text), 20); panel(False)
        phone(1); e2e.front(A); until('1 learns that it was read', lambda: any(text in w and w.endswith('read') for w in emu.words()), 40); phone(2)
def msgchats():
    """A group with names and a chat with one person stand there at once: an answer goes to the one it was given to, the other one stays."""
    slow(); phone(1); e2e.home(A); tap('New chat'); time.sleep(1); tap('New group', exact=True); time.sleep(1.5); emu.write('Name', 'Circle'); e2e.hide(); emu.see('Contact', 10, True); tap('Contact', exact=True); time.sleep(1); tap('Create', exact=True); time.sleep(4)
    phone(2); e2e.home(A); emu.see('Circle', 90, True); empty(); writes('Who brings the map', 'Circle'); writes('Lunch at one', 'Contact'); assert stands('Who brings the map'), 'the first chat went when the second came'
    panel(); shot('msg-chats'); b = large('Circle', 'Reply'); shot('msg-chats-large'); answer(b, 'I bring it', 'msg-chats-reply'); once('I bring it', 'Circle', 'msg-chats-answered'); shot('msg-chats-one-left'); phone(1); e2e.home(A); tap('Circle', exact=True); emu.see('I bring it', 60); e2e.home(A); tap('Contact', exact=True); time.sleep(1.5)
    assert not find('I bring it'), 'the answer went to the other chat, too'; phone(2); assert stands('Lunch at one'), 'the other chat is gone'; panel(); assert there('Local User'), 'the other chat is not to be seen'; empty()
def msgphoto():
    """A photo, and then three together: the note says so in words, coming down and large, not only with a picture, and it can be answered."""
    import album, photos
    def said(name):
        w = [bare(n[1]) for n in seen()]; shot(name); assert any(x in ('Photo', 'Local User: Photo') for x in w), f'{name} does not say what came: {[x for x in w if x][:30]}' # n[1]: what is written, not what a picture is called
    slow(); empty(); phone(1); [photos.put(n) for n in list(photos.MADE)[:3]]; pictures = e2e.A; photos.way(pictures, 'Contact'); album.chosen(); emu.see('Add words', 40); time.sleep(4); tap('Send', exact=True)
    phone(2); until('the note says Photo', lambda: stands('Photo'), 90); time.sleep(3); said('msg-photo-down'); panel(); b = large('Local User', 'Reply'); said('msg-photo-large'); answer(b, 'What a view', 'msg-photo-reply'); arrives('What a view'); empty(); up()
    slow(); phone(1); photos.way(pictures, 'Contact'); time.sleep(2)
    for k in range(3): album.at(photos.tiles()[k])
    emu.see('3 of 20', 20); tap('Next', exact=True); emu.see('1 of 3', 20); time.sleep(4); tap('Send', exact=True); phone(2); sh('input keyevent 3'); until('three came, in one message', lambda: stands('Photo'), 120); time.sleep(4); said('msg-photos-down')
    up(); panel(); time.sleep(1); large('Local User', 'Reply'); said('msg-photos-large'); touch(arrow('Local User')); time.sleep(1.5); said('msg-photos-small'); panel(False); empty()
def ours():
    """The notes about people that stand there, without the head that Android draws over several chats: tag and what they say."""
    r = [x for x in re.split(r'\n(?=\s+NotificationRecord\()', sh('dumpsys notification --noredact', ok=False)) if f'pkg={A} ' in x[:400] and re.search(r'\bid=1\b', x[:400])]
    return [(m[1] if (m := re.search(r'\btag=(\S+)', x)) else '', re.findall(r'android\.(?:title|text)=\S+ \((.*?)\)\n', x)) for x in r if not re.search(r'tag=summary\b', x[:400])]
def reacts(text, emoji):
    """1 holds the message of 2 and touches a sign."""
    phone(1); e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.hide(); b = emu.see(text, 60)[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    sh(f'input swipe {x} {y} {x} {y} 900'); emu.see('More reactions', 10); tap(emoji); time.sleep(1); phone(2)
def msgrow():
    """Three messages in a row and a reaction, all from one person: one note, and nothing in it of what this person has written."""
    mine = 'The lake opens at nine'; empty(); e2e.say(A, 'Local User', mine); sh('input keyevent 3'); slow(); awake()
    for k, text in enumerate(('Are you there', 'I have the tickets', 'Call me back')): writes(text); time.sleep(.5); shot(f'msg-row-down-{k + 1}')
    reacts(mine, '\U0001f44d'); until('the reaction is told', lambda: 'eacted' in notes(), 60); shot('msg-row-reacted'); up(); panel(); time.sleep(1.5); shot('msg-row-panel'); x = ours(); print('   there stands:', x, flush=True); secret = mine in notes()
    large('Local User', 'Reply'); shot('msg-row-large'); empty(); until('read, so gone', lambda: not ours(), 20)
    sh('input keyevent 3'); reacts(mine, '\u2764'); until('the reaction alone is told', lambda: 'eacted' in notes(), 60); panel(); time.sleep(1.5); shot('msg-row-alone'); y = ours(); print('   alone:', y, flush=True); secret = secret or mine in notes(); empty()
    assert len(x) == 1 and len(y) == 1, f'one person, and so many notes: {x} {y}'; assert not secret, 'the own message stands in the note'
def msghidden():
    """Nothing may be said: neither who nor what stands in the note, on the screen or in what Android keeps."""
    lasts(0); empty(); up(); slow(); e2e.section(A, 'Notifications and sounds'); e2e.down('Nothing', exact=True); tap('Nothing', exact=True); time.sleep(1.5)
    try:
        writes('The secret place', says='New message'); time.sleep(1); shot('msg-hidden-down'); panel(); time.sleep(1); shot('msg-hidden-panel'); r = notes(); assert 'The secret place' not in r and 'Local User' not in r, 'the note knows more than it may say'
        w = [n[0] for n in seen() if n[6] == 'com.android.systemui']; assert not any('The secret place' in x or 'Local User' in x for x in w), [x for x in w if x]
    finally: lasts(0); up(); e2e.section(A, 'Notifications and sounds'); e2e.down('Who and what', exact=True); tap('Who and what', exact=True); time.sleep(1); empty()

def show(what):
    """One kind of note; gives back its title."""
    r = sh(f"am broadcast -n {B}/app.relay.Show --es what '{what}'"); assert 'data="shown' in r, r; time.sleep(1.2); m = re.search(r'data="shown [^|"]*\|([^"]*)"', r); return m[1] if m else ''
def waiting():
    """The note of a second call: Android takes it (from Android 12 on it refused it), quietly, with its buttons."""
    sh('input keyevent 3'); show('waiting'); time.sleep(1.5)
    r = sh('dumpsys notification --noredact', ok=False); assert 'Calling while you are in a call' in r, 'Android did not take it'
    panel(); shot('own-waiting'); ok = there('Decline', 5) or there('Expand', 2); panel(False); show('clear'); assert ok, 'no buttons'

def beside():
    """A message, a missed call and calls that ring and run stand below each other in the open panel, by day and by night: each with a face and the sign of the app. Then a real call comes down over the home screen, and a message."""
    was = 'yes' in sh('cmd uimode night').lower()
    try:
        for mode in ('day', 'night'):
            sh(f"cmd uimode night {'yes' if mode == 'night' else 'no'}"); time.sleep(3); show('clear'); sh('input keyevent 3')
            for k in ('one message', 'missed'): show(k)
            panel(); time.sleep(1); x = [bare(n[0]) for n in seen() if n[0]]; print('  ', mode, x[:40], flush=True); assert any('Missed call' in w for w in x), x # read before the call: beside a clock that runs Android gives nothing to read
            for k in ('a call runs', 'a call rings'): show(k)
            time.sleep(2.5); shot(f'beside-{mode}'); r = sh('dumpsys notification --noredact', ok=False); assert 'Call in progress' in r and 'Incoming voice call' in r, 'Android did not take the calls'
            panel(False); show('clear'); show('a call rings'); panel(); time.sleep(2.5); shot(f'beside-{mode}-rings'); panel(False); show('clear'); show('a call runs'); panel(); time.sleep(2.5); shot(f'beside-{mode}-runs'); panel(False)
    finally: show('clear'); sh(f"cmd uimode night {'yes' if was else 'no'}"); time.sleep(3)
    for r in ('RECORD_AUDIO', 'CAMERA'): [sh(f'pm grant {p} android.permission.{r}', ok=False) for p in (A, B)]
    slow(); e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.dial('Voice call'); time.sleep(5); sh('input keyevent 3'); time.sleep(3); shot('beside-real'); panel(); time.sleep(1); shot('beside-real-panel'); panel(False)
    try: e2e.callpage(A); e2e.press('End'); time.sleep(4)
    except AssertionError:
        if not find('No answer'): raise # nobody answers here: on a slow phone the call has rung to its end meanwhile
    lasts(0)

KINDS = ('one message', 'a long one', 'a photo', 'a group', 'nothing said', 'reaction', 'missed', 'missed, no name', 'reminder', 'not sent', 'a turn', 'location', 'sending', 'download', 'connection', 'locked', 'a full Drive', 'the others wait', 'location off', 'location ended', 'a large file', 'a backup', 'signed out', 'not answered', 'connected')
BUTTONS = {**{k: ('Reply', 'Mark as read') for k in KINDS[:4]}, 'missed': ('Call back',), 'reminder': ('Done', 'In 10 minutes'), 'location': ('Stop',), 'download': ('Stop',)}
def kind(n, k, bad):
    name = f'kind-{n:02}-' + re.sub('[^a-z]+', '-', k); title = show(k); shot(name + '-down'); panel(); shot(name + '-panel'); said = lambda: [bare(x[0]).lower() for x in seen() if x[0]]
    want = BUTTONS.get(k, ()); first = said(); o = arrow(title)
    if o: touch(o); time.sleep(1.2); shot(name + '-large')
    second = said()
    for w in want:
        c = max(first.count(w.lower()), second.count(w.lower()))
        if c != 1: bad.append(f'{k}: {w} stands there {c} times')
    if k in ('reminder', 'location', 'download'):
        if want[0].lower() not in second and o: touch(arrow(title) or o); time.sleep(1.2) # it was large already
        b = there(want[0], 3)
        if b:
            touch(b); time.sleep(3); top = sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'", ok=False)
            if B not in top: bad.append(f'{k}: its button does nothing')
            sh('input keyevent 3')
    panel(False); show('clear')
def alone():
    """Beside "Ready to receive" a missed call, a shared location and a download stand singly in the app's own look, their button one touch away at most, also all three at once; when they are cleared no empty head of a group is left."""
    mine = lambda: [r for r in re.split(r'\n(?=\s+NotificationRecord\()', sh('dumpsys notification --noredact', ok=False)) if f'pkg={B} ' in r[:400]]
    heads = lambda: [' '.join(r[:260].split()) for r in mine() if 'id=2147483647' in r[:400] or 'GROUP_SUMMARY' in r[:900]] # the number Android gives the heads it makes itself
    e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); sh('input keyevent 3'); show('clear'); bad = []; three = ('missed', 'location', 'download')
    for k in three:
        title = show(k); time.sleep(4); panel(); shot(f'alone-{k}'); word = BUTTONS[k][0].lower(); said = lambda: [bare(x[0]).lower() for x in seen() if x[0]] # Android 16 looks once more after three seconds
        if heads(): bad.append(f'{k}: folded by Android: {heads()}')
        if word not in said():
            o = arrow(title); touch(o) if o else None; time.sleep(1.2); shot(f'alone-{k}-large')
            if word not in said(): bad.append(f'{k}: "{word}" is not one touch away')
        panel(False); show('clear')
    titles = [show(k) for k in three]; time.sleep(4); panel(); shot('alone-three'); w = [bare(x[0]) for x in seen()]; bad += [f'at once: {t} is not to be seen by itself' for t in titles if w.count(bare(t)) != 1]
    if heads(): bad.append(f'at once: folded by Android: {heads()}')
    panel(False); show('clear'); time.sleep(4); left = [' '.join(r[:200].split()) for r in mine()]; panel(); shot('alone-cleared'); panel(False)
    sdk = int(sh('getprop ro.build.version.sdk')); print('   Android with API', sdk, 'folds:', bad or 'nothing', '| left when cleared:', len(left), flush=True)
    assert not heads(), f'an empty head is left: {heads()}'; assert len(left) == 1, f'only "Ready to receive" may be left: {left}'
    assert not bad or sdk >= 36, bad # from 16 on Android folds whatever it likes but calls
def kinds():
    """Every kind as it comes down, small and large in the panel; and the app's own buttons answer to a touch there."""
    e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); sh('input keyevent 3'); bad = [] # what stood there is read
    for n, k in enumerate(KINDS):
        try: kind(n, k, bad)
        except Exception as x: bad.append(f'{k}: {str(x)[:200]}'); panel(False)
    assert not bad, bad
