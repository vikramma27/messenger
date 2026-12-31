"""Two accounts on one emulator: A = the release build, B = the debug build next to it. Everything is done by touching what the screen says.
usage: python e2e.py STEP [STEP...]   (steps are the functions below; "all" runs them in order)"""
import os, re, sys, time, traceback
import emu
from emu import sh, see, tap, write, back, shot, words, find, adb, nodes

BRAND = dict(l.strip().split('=', 1) for l in open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'brand.properties'), encoding='utf-8') if '=' in l and not l.startswith('#'))
ID, APP, SCHEME = BRAND['id'], BRAND['name'], BRAND['scheme']
A, B = ID, ID + '.debug'
import os
REL = os.environ.get('REL', 'dist/app-x86_64.apk')
DBG = os.environ.get('SECOND', 'second/app-x86_64-debug.apk')
MAIN = '/app.relay.MainActivity'

# A try-out against the service of its own branch: Google is played by a stand-in there, and nothing wakes a phone that is not in front.
OWN = os.path.exists(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'service', 'runtime.json'))

def front(pkg): sh(f'am start -n {pkg}{MAIN}'); time.sleep(1.6) # without -W: Android sometimes never says that an app already in front has been shown
def home(pkg):
    front(pkg)
    if find('Locked', exact=True): # an earlier step has set this code
        for d in '258025': tap(d, exact=True)
        tap('Continue'); time.sleep(1.5)
    for _ in range(4):
        if find('Assistant', exact=True) and not find('Back', exact=True):
            n = [x for x in nodes() if x[3][3] > emu.high() * 0.88 and x[3][1] > emu.high() * 0.75 and (x[1].startswith('Chats') or x[2].startswith('Chats'))]
            if not n: wide = max(x[3][2] for x in nodes()); n = [x for x in nodes() if x[3][2] < wide * 0.2 and (x[1].startswith('Chats') or x[2].startswith('Chats'))] # on a tablet the pages stand in a bar at the left
            if n: b = n[-1][3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(0.8)
            return
        back(); front(pkg)
    see('Assistant', exact=True)
def hide():
    """Closes the keyboard, only if it is open (otherwise 'back' would leave the page)."""
    if 'mInputShown=true' in sh('dumpsys input_method | grep -m1 mInputShown', ok=False): back(); time.sleep(1)
def maybe(t, s=3):
    end = time.time() + s
    while time.time() < end:
        n = find(t, exact=True)
        if n: # what has just appeared may still be sliding: a touch then meets its neighbour
            time.sleep(0.4); m = find(t, exact=True)
            if m and m[3] == n[3]: tap(t, exact=True); return True
        else: time.sleep(0.4)
    return False
def pid(pkg): return sh(f'pidof {pkg}', ok=False)

def install():
    for f in (REL, DBG):
        print(f.rsplit('/', 1)[1], adb('install', '-r', '-t', f, t=300).splitlines()[-1])
    sh('settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 1')

def join(pkg, name, handle, pre):
    """Sign-up as a new person sees it: no invitation, no address, no password."""
    sh(f'pm clear {pkg}')
    front(pkg); see('Begin', 60); time.sleep(3); shot(pre + '01-welcome')
    tap('Begin'); see('Make your mark'); time.sleep(1)
    kind = 1 if handle.startswith('local_user') else 0; mark(kind); time.sleep(1)
    if find('Done', exact=True): mark(kind); time.sleep(1); shot(pre + '02-mark-large'); tap('Done', exact=True); see('Your name'); time.sleep(1) # on a low phone the first touch makes the tag large
    write('Your name', name); hide(); tap('Handle'); sh('input keyevent 123; input keyevent ' + ' '.join(['67'] * 24)); write('Handle', handle); hide(); shot(pre + '02-mark'); print([n[1] for n in emu.nodes() if 'EditText' in (n[4] or '')])
    t = time.time(); tap('Continue'); see('Let it reach you', 60); print(f'signed up in {time.time() - t:.1f}s'); time.sleep(3); permissions(pre)
    see('No threads yet', 40); time.sleep(2); shot(pre + '04-home')
def permissions(pre):
    """One station for each permission. Android asks in a window or on a page of its own; afterwards the app goes on to the next station."""
    for n in range(8):
        see('Let it reach you', 20); time.sleep(1.5); shot(f'{pre}03-permission-{n}')
        if find('Start', exact=True): break
        if not find('Allow', exact=True): tap('Next', exact=True); continue
        tap('Allow', exact=True); time.sleep(2); print('asked:', words()[:6]); shot(f'{pre}03-permission-{n}-android')
        if find('Allow setting alarms and reminders'): alarms()
        elif not find('Let it reach you') and not maybe('Allow', 3) and not maybe('ALLOW', 1): back() # older phones write their buttons in capitals
        end = time.time() + 8
        while not find('Let it reach you') and time.time() < end: back(); time.sleep(1.5)
    tap('Start', exact=True)
def alarms():
    """Android's own page for exact alarms: switch it on and come back."""
    time.sleep(1)
    if find('Allow setting alarms and reminders'): tap('Allow setting alarms and reminders'); time.sleep(1); back(); time.sleep(1)
def mark(kind):
    """A mark drawn with a finger: a flower of loops, or a sun wound as a spiral."""
    from math import cos, sin, pi
    b = see('Drawing area')[3]; cx, cy, r = (b[0]+b[2])/2, (b[1]+b[3])/2, min(b[2]-b[0], b[3]-b[1]) * 0.38; n = 46 if kind else 34
    if kind: pts = [(cx + r*cos(3*t)*cos(t), cy + r*cos(3*t)*sin(t)) for t in (pi*k/n for k in range(n+1))]
    else: pts = [(cx + r*(0.12+0.88*k/n)*cos(k/n*4.4*pi), cy + r*(0.12+0.88*k/n)*sin(k/n*4.4*pi)) for k in range(n+1)]
    cmd = [f'input motionevent {"DOWN" if k == 0 else "UP" if k == n else "MOVE"} {x:.0f} {y:.0f}' for k, (x, y) in enumerate(pts)]
    for k in range(0, len(cmd), 12): sh('; '.join(cmd[k:k+12]))
def down(text, times=8, exact=False):
    """Scrolls until this is on the screen."""
    for _ in range(times):
        n = find(text, exact)
        if n and n[3][3] > n[3][1]: return # Android 8 also names what still lies below the edge, with the place 0,0: a touch there hits the corner of the screen
        emu.swipe(540, 1700, 540, 700, 300); time.sleep(.8)
    see(text, 2, exact)
def myself(pkg):
    """One's own page. Its button says more once a status is up: "You, your status: 1 part, 23 h left"."""
    home(pkg); end = time.time() + 25
    while time.time() < end:
        n = next((x for x in nodes() if 'You' in (x[1], x[2]) or x[2].startswith('You, your status')), None)
        if n: b = n[3]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(1.5); return
        time.sleep(.5)
    see('You', 1, True)
def still(text):
    """Where this stands once the page has stopped gliding: a touch on a gliding page only stops it, on every Android."""
    b = see(text, 10, True)[3]
    for _ in range(12):
        time.sleep(.3); n = find(text, True)
        if n and n[3] == b: return b
        b = n[3] if n else b
    return b
def section(pkg, name):
    myself(pkg); down('Settings'); still('Settings'); tap('Settings', exact=True); time.sleep(1); down(name); still(name); tap(name, exact=True); time.sleep(1.2)
def gliding():
    """Does a touch on Settings always open them? Twelve times on a page at rest, twelve times 0.8 s after a swipe. At rest each one has to."""
    missed = {}
    for rest in (True, False):
        for k in range(12):
            myself(A); down('Settings'); b = still('Settings') if rest else find('Settings', True)[3]
            sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(2.5)
            if find('THIS PHONE AND THE APP') or not find('Privacy'):
                n = find('Settings', True); w = words()
                if 'Lists' in w or 'Devices' in w and 'Reminders' in w: missed.setdefault(rest, []).append((k, b, n and n[3])); shot(f'gliding-{rest}-{k}')
            back(); time.sleep(.6)
    print('not opened (at rest: True):', missed or 'none', 'screen', emu.high(), flush=True); assert not missed.get(True), missed
def wipe(pkg):
    """Removes the account from the service again, the way a person does it."""
    if emu.wide(): import games; games.alone_again() # a visit may leave both apps side by side, where a swipe hits the bar between them
    section(pkg, 'Privacy'); down('Delete my account'); tap('Delete my account'); see('Delete your account?'); write('Type DELETE', 'DELETE'); hide(); tap('Delete everything', exact=True); time.sleep(1.5)
    if find('Your code for this app'):
        import new; new.digits(new.CODE)
    time.sleep(8); front(pkg); end = time.time() + 60 # Android clears the app and ends it
    while not find('Begin') and not find('Make your mark'): # an invitation copied earlier is found at the first start: then the app is a page further
        assert time.time() < end, f'the app does not start anew. There is: {words()}'
        time.sleep(1)
    print('account deleted:', pkg)
def wipeA(): wipe(A)
def wipeB(): wipe(B)
TAG = os.environ.get('TAG', '') # handles are unique at the service: every run on another computer takes its own
def joinA(): join(A, 'Local User', 'local_user' + TAG, 'a-')
def joinB(): join(B, 'Contact', 'contact_one' + TAG, 'b-')

def say(pkg, who, text):
    home(pkg); tap(who, exact=True); time.sleep(1); write('Message', text); tap('Send', exact=True); time.sleep(1.2)
def appears(t, s):
    end = time.time() + s
    while time.time() < end:
        if find(t): return True
        time.sleep(0.5)
    return False
def google():
    """What Google's own part of the phone says about its line and the wake-ups for the app."""
    print(sh(f"dumpsys activity service com.google.android.gms/.gcm.GcmService | grep -E 'net=1|{A}' | tail -30", ok=False)[-3000:])
def heartbeat():
    """The network around these emulators drops a line after four quiet minutes without telling; Google notices it only at its next
    heartbeat, up to nine minutes later (a real phone learns the pace its network needs). Asked for now, so that the app is measured, not that."""
    for x in ('GTALK', 'MCS'): sh(f'am broadcast -a com.google.android.intent.action.{x}_HEARTBEAT', ok=False)
def accept():
    """B opens the invitation with the link that A copied."""
    front(B); tap('Invite someone'); tap('Scan a code', 30); time.sleep(2); shot('b-scan'); tap('Paste a link'); time.sleep(1.5)
    f = [n for n in nodes() if 'EditText' in (n[4] or '')][0][3]; sh(f'input tap {(f[0]+f[2])//2} {(f[1]+f[3])//2}'); time.sleep(1); sh('input keyevent 279'); time.sleep(1); hide()
    tap('Continue'); see('wants to connect', 20); shot('b-connect'); tap('Connect', exact=True); t = time.time()
    for n in range(4): # a service of its own cannot wake a phone: the app that shall answer has to be in front, and a busy machine takes its time
        if not OWN or appears('You are connected', 6): break
        front(A); time.sleep(6 + 4 * n); front(B)
    if not appears('You are connected', 12): shot('b-waiting'); assert appears('Waiting for Local User', 5) or find('You are connected'), words(); see('You are connected', 150) # it may come between the two looks
    print(f'connected after {time.time() - t:.0f}s'); time.sleep(1); shot('b-connected'); print(words()[:20])
def connect():
    """A copies the invitation, B opens it as a link: the way it goes through another messenger."""
    heartbeat(); front(A); print(words()[:20]); tap('Invite'); see('Copy', 30, True); time.sleep(1.5); shot('a-invitation'); print(words()[:20])
    sh('logcat -c', ok=False); tap('Copy', exact=True); time.sleep(1)
    accept()
def connected():
    """Both ends know of it, also when the page was closed in between."""
    for p, n in ((B, 'Local User'), (A, 'Contact')): home(p); see(n, 90); tap(n, exact=True); see('You are connected', 60)
def talk():
    home(A); tap('Contact'); write('Message', 'Hello from the first phone'); tap('Send'); time.sleep(2); shot('a-talk')
    home(B); see('Hello from the first phone', 30); shot('b-home'); tap('Local User'); write('Message', 'Got it. This is the second one'); tap('Send'); time.sleep(2); shot('b-talk')
    front(A); see('Got it. This is the second one', 30); shot('a-talk2')

def delete_chat():
    """A deletes the chat with B, the way a person does it."""
    home(A); see('Contact', 30); tap('Contact'); see('Message', 20); hide(); tap('More', exact=True); tap('Chat details', exact=True); time.sleep(1.5); down('Delete messages'); tap('Delete messages', exact=True)
    tap('Delete the chat', exact=True); time.sleep(3); shot('a-erased'); home(A); time.sleep(2)
    assert not find('Got it. This is the second one'), f'the deleted chat still stands in the list. There is: {words()}'

def erased():
    """A deletes the chat: it is in the list no more. B writes: it is there again, with this message alone."""
    delete_chat(); say(B, 'Local User', 'Written after the chat was deleted'); time.sleep(2); shot('b-after-erased')
    home(A); see('Written after the chat was deleted', 40); shot('a-there-again')
    tap('Written after the chat was deleted'); time.sleep(2); shot('a-erased-open')
    see('Written after the chat was deleted', 10); assert not find('Hello from the first phone'), 'what was deleted is there again'

def notify():
    """B writes while A is in the background: A shows a notification."""
    front(B); write('Message', 'Are you there'); tap('Send'); time.sleep(4)
    sh('cmd statusbar expand-notifications'); time.sleep(1.5); shot('a-notification'); print(words()[:30]); sh('cmd statusbar collapse')

def answer():
    """Android names the button of its call notification 'Answer', or 'Video' for a call with a picture; Android 8 writes ANSWER, with nothing around it. While this phone is in the call of the other app, Android writes it plainly, too, and says that answering ends that call."""
    end = time.time() + 25
    while time.time() < end:
        for name, whole in (('\u2068Answer', False), ('\u2068Video', False), ('ANSWER', True), ('Answer', True), ('Video', True)):
            b = find(name, whole)
            if b: return sh(f'input tap {(b[3][0]+b[3][2])//2} {(b[3][1]+b[3][3])//2}') # touched where it was seen: looking again can be too late
        time.sleep(0.4)
    see('\u2068Answer', 1)
def dial(kind='Voice call'):
    """Touches a button for a call and says yes to the question that comes first. An older app, or a group where a call goes on, has no question: there the page of the call is in front at once."""
    tap(kind); end = time.time() + 15
    while time.time() < end:
        if find('Not now', exact=True) and find('Call', exact=True): time.sleep(0.6); return tap('Call', exact=True) # the cloth has come to rest
        if find('Make the call small') or find('End', exact=True) or find('Whom to ring', exact=True): return
        time.sleep(0.3)
    raise AssertionError(f'neither the question nor the call after "{kind}": {words()[:20]}')
def ring(kind='Video call'):
    """A calls out of the open chat, B takes the call from its notification. Without a push service B may have to come to the front to hear it."""
    if OWN: front(B); time.sleep(3); front(A)
    dial(kind); time.sleep(5); sh('cmd statusbar expand-notifications'); time.sleep(1.5)
    try: answer()
    except AssertionError:
        if not OWN: raise
        print('   the call was not heard behind the other app: B comes to the front', flush=True); sh('cmd statusbar collapse'); front(B); time.sleep(4); sh('cmd statusbar expand-notifications'); time.sleep(1.5); answer()
    time.sleep(6)
def callpage(pkg):
    """The page of the running call: from the line at the top of the app, when it is not in front."""
    front(pkg)
    if not find('Make the call small'): sh(f'input tap {emu.high() * 500 // 2340} {emu.high() * 130 // 2340}')
    see('Make the call small'); time.sleep(0.8)

def reply():
    """B writes while A is in the background: A answers inside the notification, and B gets it."""
    home(A); sh('input keyevent 3'); say(B, 'Local User', 'Lunch at one'); time.sleep(3)
    sh('cmd statusbar expand-notifications'); time.sleep(1.5)
    if not find('Reply', exact=True): tap('Expand')
    see('Reply', exact=True); shot('a-reply-1'); tap('Reply', exact=True); time.sleep(1.5); sh('input text Yes,%ssee%syou%sthere'); time.sleep(1); shot('a-reply-2')
    sh('input keyevent 66') if not find('Send') else tap('Send'); time.sleep(3); shot('a-reply-3'); sh('cmd statusbar collapse')
    front(B); see('Yes, see you there', 30); shot('b-reply')

def camera():
    """A photo with the phone's own camera app: out of the chat, back with the picture, and over to B."""
    for p in (A, B): sh(f'pm grant {p} android.permission.CAMERA', ok=False)
    home(A); tap('Contact'); tap('Camera', exact=True); time.sleep(5); shot('a-camera-1-opens') # the camera chosen last opens at once
    for _ in range(4): # what the camera app asks when it is opened for the first time
        n = next((w for w in ('While using the app', 'Allow', 'NEXT', 'Next', 'Got it', 'Continue', "Don’t allow", 'No thanks') if find(w, exact=True)), None)
        if not n: break
        tap(n, exact=True); time.sleep(1.5)
    shot('a-camera-2-phone'); tap('Shutter'); time.sleep(4); shot('a-camera-3-taken'); tap('Done'); time.sleep(3)
    shot('a-camera-4-last-look'); tap('Send', exact=True); time.sleep(6); shot('a-camera-5-chat')
    home(B); tap('Local User'); time.sleep(4); shot('b-camera-6-arrived'); see('Photo')

def call(video=False):
    kind = 'video' if video else 'voice'
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    home(A); tap('Contact', exact=True); time.sleep(1.5); dial('Video call' if video else 'Voice call'); time.sleep(3); shot(f'a-{kind}-calling'); print('caller:', words()[:14])
    time.sleep(4); sh('cmd statusbar expand-notifications'); time.sleep(2); shot(f'b-{kind}-ringing')
    answer(); time.sleep(6); shot(f'b-{kind}-talking'); print('answered:', words()[:20])
    print(sh("dumpsys notification --noredact | grep -E 'android.callType|android.text=String \\(Incoming'", ok=False)); print(sh("dumpsys activity services app.relay.messenger.debug | grep -E 'ServiceRecord.*Call|types=|foregroundServiceType'", ok=False)[:400])
    time.sleep(4); shot(f'b-{kind}-later'); print(sh('dumpsys activity services | grep -c "ServiceRecord.*CallService"', ok=False), 'call services')
    press('More'); time.sleep(1.4); shot(f'b-{kind}-more'); print('more:', words()); shut(); shot(f'b-{kind}-shut'); see('End', 10, True) # the sheet goes, the call page stays
    press('End'); time.sleep(3); shot(f'b-{kind}-ended'); print('ended:', words()[:14])
def videocall(): call(True)
def linked(where):
    """The call page of the app in front shows a running call: its clock, or that Android holds it for the other app's call on this one phone. Both stand there only when the two have found each other."""
    end = time.time() + 40
    while True:
        w = words()
        if any(x.startswith('On hold') or re.fullmatch(r'\d+:\d\d(:\d\d)?', x) for x in w) and not any(x.startswith(('Connecting', 'Reconnecting', 'Calling', 'Ringing')) for x in w): print(where, 'is in the call:', w[:12], flush=True); return
        assert time.time() < end, f'{where} is not in the call: {w[:20]}'
        time.sleep(1)
def bothways():
    """Each rings the other, with the voice and with a picture, and both are in the call. After older:update this is a new app and an older one, in both directions."""
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    for caller, other, who, name in ((A, B, 'Contact', 'a'), (B, A, 'Local User', 'b')):
        for kind in ('Voice call', 'Video call'):
            shotname = f'both-{name}-{kind.split()[0].lower()}'
            home(caller); tap(who, exact=True); time.sleep(1.5); dial(kind); time.sleep(6); shot(shotname + '-calls')
            sh('cmd statusbar expand-notifications'); time.sleep(2); answer(); time.sleep(5)
            callpage(other); linked(f'{kind} from {name}: who was called'); shot(shotname + '-called')
            callpage(caller); linked(f'{kind} from {name}: who calls'); shot(shotname + '-caller')
            press('End'); time.sleep(4)
            for p in (A, B):
                front(p); end = time.time() + 20
                while find('Make the call small'): assert time.time() < end, f'{p}: the call page is still there after the end'; time.sleep(1)
def shut():
    """
    Back closes the open sheet, and only that. Says how long it took. Twice in all these days a sheet stayed, and it could not be brought back: 154 sheets
    in a row were closed by the first key (proofs:sheets, proofs:answered). The virtual phone loses about one touch in seventy before any app sees it, so
    here too a second key is sent, and written down; a sheet that stays open after two is a fault of the app.
    """
    assert any('Close sheet' in (n[0], n[2]) for n in nodes()), 'no sheet is open'
    sh('input keyevent 4'); t = time.time(); again = False
    while any('Close sheet' in (n[0], n[2]) for n in nodes()):
        if time.time() - t > 10 and not again:
            shot('sheet-stays'); again = True; print('key not delivered? The sheet is open 10 s after back:', sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'", ok=False)[:400], '\n', sh("dumpsys input | grep -iE -A8 'RecentQueue|FocusedWindows'", ok=False)[:1500], flush=True)
            sh('input keyevent 4')
        if time.time() - t > 22: shot('FAIL-sheet'); raise AssertionError('back does not close the sheet')
        time.sleep(.3)
    print(f'the sheet was gone at most {time.time() - t:.1f} s after back', flush=True)
def press(name):
    """A round button of the call page: the button is above its name."""
    if not emu.find(name, True): emu.swipe(540, 1400, 541, 1400, 60); time.sleep(.8) # a running video hides its buttons until it is touched
    b = see(name, 20, True)[3]; sh(f'input tap {(b[0]+b[2])//2} {b[1]-110}'); time.sleep(0.6)

def typed(minutes=4):
    """In the sheet 'Send later': types a time some minutes from now, and gives that moment. The waiting is real, because a clock
    moved by hand moves nothing in the app: both phones keep the common time."""
    sh('settings put system time_12_24 24')
    today = next(n for n in nodes() if n[2].lower() == 'today'); b = today[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1.5)
    b = next(n for n in nodes() if re.fullmatch(r'\d\d?:\d\d', n[0] or ''))[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}') # the large time; the key for it may be out of sight at the right
    time.sleep(1.5); shot('later-day')
    if not find('Hour', exact=True): tap('Type a time', exact=True); time.sleep(1.5)
    due = (int(sh('date +%s')) // 60 + minutes) * 60; want = sh(f'date -d @{due} +%H:%M').split(':')
    def part(k, name): n = [n for n in nodes() if 'EditText' in (n[4] or '')]; return next((x for x in n if x[2] == name), n[k - 2])
    # Shortly before midnight "Today" offers the next time, which is tomorrow's already: the day is typed too.
    day = sh(f'date -d @{due} +%d').strip(); b = part(-2, 'Day')[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(0.4); sh('input keyevent 123 67 67'); sh(f'input text {day}'); time.sleep(0.6)
    for k, name in enumerate(('Hour', 'Minute')):
        b = part(k, name)[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(0.4)
        sh('input keyevent 123 67 67'); sh(f'input text {want[k]}'); time.sleep(0.6)
    have = [part(k, x)[1] for k, x in enumerate(('Hour', 'Minute'))]; shot('later-time')
    assert [int(x) for x in have] == [int(x) for x in want], f'typed {want}, there is {have}'
    hide(); tap(f"Send {'today' if day == sh('date +%d').strip() else 'tomorrow'} at {want[0]}:{want[1]}"); time.sleep(2); return due

def comes(text, due):
    """It arrives, and not before its time."""
    see(text, max(due - int(sh('date +%s')), 0) + 120); over = int(sh('date +%s')) - due
    print(f'arrived {over} s after its time'); assert over >= -2, 'it came before its time'

def asleep():
    """Google's wake-up signal (needs the two secrets): no permanent notification; A in the background, the phone in Doze, and a
    message and a call from B still arrive. Then nothing permanent is left in the notification panel."""
    lasting = lambda: sh(f"dumpsys notification --noredact | grep -c 'Ready to receive'", ok=False).strip() or '0'
    heartbeat(); front(A); time.sleep(4)
    if lasting() != '0': raise AssertionError('the permanent notification is there: is the wake-up signal set up?')
    sh('settings put global heads_up_notifications_enabled 0') # both apps are on this one phone: A's message would drop down over B's call button
    try: sleeping()
    except BaseException: google(); print(sh(f"ss -tno state all | head -20; dumpsys activity processes | grep -E 'Proc #.*{A}|isFrozen' | head -8", ok=False)[:2500]); raise
    finally: sh('dumpsys deviceidle unforce; dumpsys battery reset; settings put global heads_up_notifications_enabled 1')
    if lasting() != '0': raise AssertionError('a permanent notification came back')
def rings(pkg):
    """An incoming call of this app is in the notifications; the caller's own note of the running call is not meant."""
    return any(f'pkg={pkg} ' in n and re.search(r'android\.callType=\w+ \(1\)', n) for n in sh('dumpsys notification --noredact', ok=False).split('NotificationRecord(')[1:])
def sleeping():
    for p in (A, B): # Android's question for the microphone would stand before the call
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    sh('input keyevent 3'); time.sleep(25) # A is left; its line closes after a short while
    home(B); tap('Local User', exact=True); time.sleep(1); write('Message', 'Sent while you slept')
    print(sh('dumpsys battery unplug; dumpsys deviceidle force-idle', ok=False)); t = time.time()
    tap('Send', exact=True)
    while 'Sent while you slept' not in sh('dumpsys notification --noredact', ok=False):
        if time.time() - t > 90: raise AssertionError('no notification of the message on the sleeping phone')
        time.sleep(0.5)
    print(f'message shown after {time.time() - t:.1f}s (Doze: {sh("dumpsys deviceidle get deep", ok=False).strip()})')
    sh('dumpsys deviceidle force-idle'); t = time.time()
    dial('Voice call'); time.sleep(0.5)
    while not rings(A):
        if time.time() - t > 45: shot('b-asleep-calling'); raise AssertionError('the sleeping phone did not ring')
        time.sleep(0.3)
    print(f'rings after {time.time() - t:.1f}s'); shot('a-asleep-ringing')
    callpage(B); press('End'); time.sleep(4)
    google(); assert not rings(A), 'it still rings after the caller hung up'

def alarm(pkg):
    a = sh('dumpsys alarm', ok=False).splitlines(); print('   alarms:', [' / '.join(x.strip()[:170] for x in a[i:i + 4]) for i, l in enumerate(a) if 'work.Due' in l and f'{pkg}/' in l][:3], sh('date +%T').strip(), flush=True)
def later():
    """A message for in some minutes; the app is left and Android may end it; the message must arrive, at its time."""
    home(A); tap('Contact'); write('Message', 'This was written a while ago'); tap('Send later', exact=True); time.sleep(1.5); shot('a-later-sheet'); print(words()[-14:])
    due = typed(); shot('a-later-waiting'); print('waits:', see('Sends', 20)[0])
    alarm(A); sh('logcat -c', ok=False); sh('input keyevent 3'); time.sleep(1); sh(f'am kill {A}'); time.sleep(2); print('A is', pid(A) or 'ended'); alarm(A)
    home(B); tap('Local User', exact=True)
    try: comes('This was written a while ago', due)
    except AssertionError: # what Android did with the alarm, and whether it goes once the app is opened
        alarm(A); print(sh('dumpsys activity processes', ok=False).count('mFrozen=true'), 'frozen; A is', pid(A)); print('\n'.join(l[:260] for l in sh('logcat -d', ok=False).splitlines() if re.search(r'work.Due|freez|Freez|' + re.escape(A) + r'[^.]', l))[-5000:], flush=True)
        home(A); tap('Contact', exact=True); time.sleep(4); shot('a-later-missed'); print('opened again:', words()[-16:], flush=True); raise
    print('A runs as', pid(A)); time.sleep(1); shot('b-later-arrived')

def hard():
    """The same from B, whose process is ended by force: only Android can bring it back."""
    home(B); tap('Local User', exact=True); write('Message', 'Written before the process was ended'); tap('Send later', exact=True); time.sleep(1.5)
    due = typed(); print('waits:', see('Sends', 20)[0])
    sh('input keyevent 3'); time.sleep(1); was = pid(B); sh(f'run-as {B} kill -9 {was}', ok=False); time.sleep(1); print('B was', was, 'now', pid(B) or 'ended')
    home(A); tap('Contact', exact=True); comes('Written before the process was ended', due); print('B runs as', pid(B)); shot('a-hard')

def voice():
    """Hold the button, speak, let go."""
    for p in (A, B): sh(f'pm grant {p} android.permission.RECORD_AUDIO', ok=False)
    home(A); tap('Contact', exact=True); b = see('Record a voice message', 20)[3]; x, y = (b[0]+b[2])//2, (b[1]+b[3])//2
    import threading; h = threading.Thread(target=lambda: sh(f'input swipe {x} {y} {x} {y} 5000')); h.start(); time.sleep(2.5); shot('a-recording'); h.join(); time.sleep(3); shot('a-voice-sent'); print('A:', words()[6:12])
    home(B); tap('Local User', exact=True); time.sleep(4); shot('b-voice'); print('B:', [w for w in words() if 'oice' in w or 'Play' in w])
def opens(name):
    """Touches "+" and waits for its sheet. Where nothing comes, it is written down what Android did with the touch, and what a second one does."""
    b = see('Attach', 20, True)[3]; at = f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'; sh('logcat -c', ok=False); sh(at); t = time.time()
    while time.time() - t < 8:
        if find('Send something', True): print(f'   "+" {name}: open after {time.time() - t:.1f} s', flush=True); return True
    shot('FAIL-plus'); print(f'   "+" {name}: NOT OPEN, touched with "{at}"', flush=True)
    print(sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp|mInputMethodTarget|isKeyboardShowing|mObscuringWindow'", ok=False)[:900], flush=True)
    print(sh("dumpsys input | grep -iE -A14 'RecentQueue|TouchStates|FocusedWindows|Windows:'", ok=False)[:5000], flush=True)
    print('\n'.join('   < ' + l[:220] for l in sh('logcat -d -v time', ok=False).splitlines()[:160]), flush=True)
    sh(at); time.sleep(3); second = bool(find('Send something', True)); print('   the second touch:', 'opens it' if second else 'does nothing either', flush=True); assert second, f'"+" {name} does not open'; return False
def pauses():
    """Does "+" open after the phone was left alone for a while, and to which window does Android give the touch? Android's home screen watches the lower
    edge for its own swipe. Touched as a finger does (80 ms) and as adb does (0 ms), after 1, 6 and 12 seconds, and a place higher up to compare with."""
    if 'uid=0' not in sh('id', ok=False): adb('root', ok=False); time.sleep(4); adb('wait-for-device', ok=False); time.sleep(2)
    for t in ('OutboundEvent', 'DispatchCycle', 'TouchOcclusion', 'Focus'): sh(f'setprop log.tag.InputDispatcher{t} DEBUG', ok=False)
    print('   ', sh('wm size; wm density', ok=False).split('\n'), 'the lower edge:', sh("dumpsys window | grep -iE 'mandatorySystemGestures|systemGestures' | head -4", ok=False)[:400], flush=True)
    home(A); tap('Contact', exact=True); time.sleep(2); high = int(sh('wm size').split()[-1].split('x')[1]); bad = []
    for k in range(2):
        for ms in (80, 0):
            for rest in (1, 6, 12):
                name = f'{ms} ms, {rest} s after the last touch'
                b = see('Attach', 20, True)[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2; sh('input tap 360 700'); time.sleep(rest); sh('logcat -c', ok=False)
                sh(f'input swipe {x} {y} {x} {y} {ms}' if ms else f'input tap {x} {y}'); t = time.time(); up = False
                while time.time() - t < 5 and not up: up = bool(find('Send something', True))
                log = [l for l in sh('logcat -d -v time', ok=False).splitlines() if re.search(r'InputDispatcher|OtherActivityInputConsumer\(.*(ACTION|finishTouchTracking: is)|startRecentsTransition|pilfer|ACTION_CANCEL', l)]
                print(f'   {name}: {"open" if up else "NOT OPEN"}, {high - y} of {high} from the lower edge', flush=True)
                if not up or k == 0: print('\n'.join('      < ' + l[6:240] for l in log[:26]), flush=True)
                if up: sh('input keyevent 4'); time.sleep(1.2)
                else: bad.append(name); shot(f'pauses-{len(bad)}')
    print('   not open:', bad or 'none', flush=True); assert not bad, bad
def plus2():
    """The way through the map four times, just as the long visit goes it."""
    for k in range(4): print('   round', k + 1, flush=True); ways()

def ways():
    """The attachments that need nothing from outside: place, drawing, contact card, poll."""
    sh(f'pm grant {A} android.permission.ACCESS_FINE_LOCATION', ok=False); sh(f'pm grant {A} android.permission.ACCESS_COARSE_LOCATION', ok=False)
    adb('emu', 'geo', 'fix', '77.2090', '28.6139')
    home(A); tap('Contact'); tap('Attach'); time.sleep(1.2); shot('a-attach'); print(words()[-22:])
    tap('Location', exact=True)
    sh('appops set com.android.shell android:mock_location allow; cmd location providers add-test-provider gps; cmd location providers set-test-provider-enabled gps true', ok=False)
    for k in range(4): sh(f'cmd location providers set-test-provider-location gps --location 28.613{k},77.2090 --accuracy 8', ok=False); time.sleep(1)
    time.sleep(4); shot('a-place'); print(words())
    if maybe('Turn maps on', 2): time.sleep(8); shot('a-place-map')
    tap('Send this point', 20); time.sleep(3); shot('a-place-sent'); print(words()[-12:])
    first = opens('after the place'); time.sleep(1); tap('Drawing', exact=True); time.sleep(1.5)
    for x in ('300 900 900 1500', '900 900 300 1500', '300 1700 1100 1700'): sh(f'input swipe {x} 500')
    shot('a-draw'); tap('Send as sticker'); time.sleep(3); shot('a-draw-sent')
    front(B); time.sleep(4); shot('b-ways'); print('B:', words()[-14:]); return first
def plus3():
    """The way through the map while the other account's notification drops down on the same phone, and while Android shows none dropping down."""
    got = []
    try:
        for heads in (0, 1, 0, 1): sh(f'settings put global heads_up_notifications_enabled {heads}'); time.sleep(1); got.append((heads, ways())); print('   notifications drop down:', bool(heads), '- the first touch on "+" opened it:', got[-1][1], flush=True)
    finally: sh('settings put global heads_up_notifications_enabled 1', ok=False)
    print('   all four:', got, flush=True); assert all(ok for heads, ok in got if not heads), got

def plus():
    """Does "+" open its sheet, on the way back from the map and while the other one's news comes down? Each case three times, looked at right after the touch."""
    sh(f'pm grant {A} android.permission.ACCESS_FINE_LOCATION', ok=False); sh(f'pm grant {A} android.permission.ACCESS_COARSE_LOCATION', ok=False); bad = []
    adb('emu', 'geo', 'fix', '77.2090', '28.6139'); sh('appops set com.android.shell android:mock_location allow; cmd location providers add-test-provider gps; cmd location providers set-test-provider-enabled gps true', ok=False)
    def touched(name):
        b = see('Attach', 20, True)[3]; news = 'mHeadsUp' in sh('dumpsys statusbar | grep -i headsup | head -3', ok=False); sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); t = time.time(); shot(f'plus-{name}')
        front_ = sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'", ok=False).split(); up = False
        while time.time() - t < 6 and not up: up = bool(find('Close sheet', True) or find('Send something', True))
        print('  ', name, 'opened' if up else 'DID NOT OPEN', f'after {time.time() - t:.1f} s;', ' '.join(front_)[:200], news, flush=True)
        if not up:
            bad.append(name); print(sh("dumpsys input | grep -iE -A12 'RecentQueue'", ok=False)[:1500], flush=True)
            sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(2); print('   the second touch:', 'opened' if find('Send something', True) else 'did not open', flush=True)
        if find('Send something', True): sh('input keyevent 4'); time.sleep(1.5)
    def placed():
        for k in range(4): sh(f'cmd location providers set-test-provider-location gps --location 28.613{k},77.2090 --accuracy 8', ok=False); time.sleep(1)
        time.sleep(3)
    try:
        for heads in (0, 1):
            sh(f'settings put global heads_up_notifications_enabled {heads}'); time.sleep(1)
            for k in range(3):
                home(A); tap('Contact', exact=True); time.sleep(1.5); touched(f'news{heads}-quiet-{k}')
                write('Message', f'Word {heads}{k}'); tap('Send', exact=True); time.sleep(3); sh('input keyevent 111', ok=False); touched(f'news{heads}-word-{k}')
                home(A); tap('Contact', exact=True); tap('Attach', exact=True); time.sleep(1.2); tap('Location', exact=True); placed(); tap('Send this point', 20); time.sleep(3); touched(f'news{heads}-map-{k}')
    finally: sh('settings put global heads_up_notifications_enabled 1', ok=False)
    assert not bad, bad

def death():
    """The system ends the app; what was written is still there and the link comes back."""
    front(A); sh('input keyevent 3'); time.sleep(1); before = pid(A); sh(f'am kill {A}'); time.sleep(3); print('was', before, 'now', pid(A) or 'ended')
    front(A); see('Contact', 40); shot('a-after-death'); print(words()[:16])

def rotate():
    front(A); sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); time.sleep(2.5); shot('a-landscape'); print(words()[:16])
    sh('settings put system user_rotation 0'); time.sleep(2)

def reboot():
    sh('reboot', ok=False); time.sleep(20); end = time.time() + 300
    while time.time() < end and sh('getprop sys.boot_completed', ok=False, t=15) != '1': time.sleep(4)
    time.sleep(25); print('after start-up: A', pid(A) or 'not running', '| B', pid(B) or 'not running'); sh('input keyevent 82', ok=False)

def scene():
    """A natural conversation, a group with a poll, for the pictures."""
    say(A, 'Contact', 'Did you try the bakery by the lake'); say(B, 'Local User', 'Yes. The walnut bread is worth the walk'); say(A, 'Contact', 'Then Saturday morning, my treat'); say(B, 'Local User', 'Nine at the gate')
def health():
    c = emu.crashes(); print('crash log lines:', len(c)); print('\n'.join(c[-30:]))
    for p in (A, B): print(p, 'pid', pid(p) or '-', '|', sh(f'dumpsys meminfo {p} | grep -m1 "TOTAL PSS"', ok=False))
    print('files that hold plain text of messages:', sh(f'run-as {B} grep -rlE "Hello from|Got it. This" . 2>/dev/null', ok=False) or 'none')

ORDER = ['install', 'joinA', 'joinB', 'connect', 'talk', 'notify', 'call', 'videocall', 'ways', 'voice', 'death', 'rotate', 'hard', 'health']
if __name__ == '__main__':
    todo = ORDER if sys.argv[1:] == ['all'] else sys.argv[1:]
    for s in todo:
        t = time.time(); print(f'== {s}', flush=True)
        try: globals()[s](); print(f'   ok {time.time() - t:.0f}s', flush=True)
        except Exception as x: print(f'   FAIL {time.time() - t:.0f}s {x}', flush=True); traceback.print_exc(limit=3); sys.exit(1)
