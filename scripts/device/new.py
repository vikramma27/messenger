"""Lock with an own code, simulated finger, sounds, scores: on the installed app. python new.py STEP..."""
import sys, time, re
import emu
from emu import sh, adb, see, tap, tapif, back, shot, words, find, nodes, crashes, write
import e2e
from e2e import A, B, home, front, maybe
from games import play, at, hints, invite, word, keys, start_game, thread

CODE = '258025'
def digits(c):
    k = {n[0]: n[3] for n in nodes() if n[0] and n[0] in '0123456789'}
    for d in c: at(k[d]); time.sleep(.12)
    tap('Continue', exact=True); time.sleep(1.6)
def seek():
    sh('settings put global heads_up_notifications_enabled 0') # both apps are on this one phone: the other's news would drop down over the buttons
    try: _seek()
    finally: sh('settings put global heads_up_notifications_enabled 1', ok=False)
def _seek():
    """A word is looked for in a chat, with the keyboard on the glass; then the way to a day. The found message has to stand between the bar and the keyboard."""
    lines = ['The harbour is quiet today'] + [f'Something else, number {k}' for k in range(1, 9)] + ['Boats left the harbour at noon'] + [f'And more of it, number {k}' for k in range(1, 9)]
    home(A); tap('Contact', exact=True); time.sleep(1.2)
    for l in lines: write('Message', l); tap('Send', exact=True); time.sleep(.5)
    e2e.hide(); tap('More', exact=True); time.sleep(.6); tap('Search in this chat', exact=True); time.sleep(1); write('Search in this chat', 'harbour'); see('1 of 2', 15); time.sleep(1.5); shot('seek-typed')
    n = see('Boats left the harbour at noon', 10); low = 0.62 * emu.high(); print('found at', n[3], 'of', emu.high()); assert n[3][3] < low, f'the keyboard may lie over it: {n[3]}'
    sh('input keyevent 66'); time.sleep(2); shot('seek-key'); see('1 of 2', 5); see('Boats left the harbour at noon', 5) # the search key puts the keyboard away and stays
    tap('Older', exact=True); see('2 of 2', 10); time.sleep(1.2); see('The harbour is quiet today', 5); shot('seek-older')
    tap('Go to a date', exact=True); see('The very first message', 10); time.sleep(1.2); shot('seek-day'); tap('Year', exact=True); time.sleep(.8); shot('seek-year'); tap('Month', exact=True); time.sleep(.8); shot('seek-month')
    y = time.strftime('%B %Y', time.localtime()); tap(sh('date "+%B %Y"').strip() or y, exact=True); time.sleep(2); shot('seek-arrived')
    back(); time.sleep(.8); shot('seek-over'); see('More', 5, True)
    home(A); tap('Search', exact=True); time.sleep(.8); write('Search chats and messages', 'harbour'); see('The harbour is quiet today', 15); e2e.hide(); time.sleep(.8); shot('seek-common'); tap('The harbour is quiet today'); see('2 of 2', 15); time.sleep(1.2); shot('seek-from-common')
    back(); time.sleep(1); shot('seek-back'); see('Boats left the harbour at noon', 5)
def clock():
    """The turn timer against the computer: a ring that counts down; the time runs out once, the app moves and says so."""
    play(A); e2e.down('Beadfall'); tap('Beadfall'); time.sleep(1); tap('Play against the app'); time.sleep(2.5); e2e.down('Turn timer'); time.sleep(.6)
    n = [x for x in nodes() if x[0] == 'Turn timer'][-1]; at(n[3]); time.sleep(1.5); e2e.down('10 s'); tap('10 s', exact=True); time.sleep(1); shot('clock-lobby'); start_game()
    # On a slow machine one look takes as long as half a turn, so what is said is waited for in whatever order it is met: the turn, and that the app has moved.
    # After three of its moves the table rests until the person comes back.
    def mine(): return find('Your turn, 10 seconds')
    def moved(): return find('The app played for you') or find('The app plays for you')
    def back_(): m = find('The app plays for you'); m and at(m[3]); return m
    met = set(); end = time.time() + 150; k = 0
    while len(met) < 2:
        assert time.time() < end, f'only {met or "nothing"} was seen: {words()}'
        if mine(): met.add('the turn')
        if moved(): met.add('the move of the app'); shot('clock-played')
        if 'the turn' not in met: back_()
        if k < 20: shot(f'clock-{k}'); k += 1
    end = time.time() + 90
    while not mine(): assert time.time() < end, f'the turn does not come back: {words()}'; back_()
    thread(4); time.sleep(.3); shot('clock-computer'); time.sleep(2); shot('clock-again')
def typing():
    """Are letters lost while typing fast? The same words, typed by the same means, into a field of the app and into one of Android itself."""
    def field(): return next((n for n in nodes() if 'EditText' in (n[4] or '')), None)
    def times(where, most=230):
        f = field(); assert f, f'{where}: no field; {words()}'
        at(f[3]); time.sleep(1.5); end = time.time() + most; n = 0; wrong = []
        while time.time() < end and n < 60:
            w = ('Local User', 'DELETE', 'Contact', 'River Stone')[n % 4]; n += 1
            sh('input keycombination 113 29; input keyevent 67'); time.sleep(.3)
            sh("input text '" + w.replace(' ', '%s') + "'"); time.sleep(.6); have = (field() or ('', ''))[1]
            if have != w: time.sleep(2); have = (field() or ('', ''))[1]
            if have != w: wrong.append((w, have)); shot(f'typing-{where}-{len(wrong)}')
        print(f'TYPED {where}: {n} words, {len(wrong)} not whole: {wrong}', flush=True); return wrong
    e2e.section(A, 'Privacy'); e2e.down('Delete my account'); tap('Delete my account'); see('Delete your account?'); lost = times('app'); e2e.hide(); back(); home(A)
    sh('am start -a android.settings.SETTINGS'); time.sleep(4)
    if not field():
        n = next((x for x in ('Search settings', 'Search Settings', 'Search') if find(x)), None); print('settings:', n or words()[:20])
        if n: tap(n); time.sleep(4)
    shot('typing-android-field'); times('android'); sh('input keyevent 3'); assert not lost, f'letters were lost in the app: {lost}'

def fields():
    """Do whole sentences arrive in the field for messages, and how long does the last letter take? The same into a field of Android itself: what both lose, the virtual phone loses."""
    LINES = ['Are you coming tonight?', 'Got it. This is the second one', 'I will bring the bread at eight', 'ok see you at the lake']
    def field(): return next((n[1] for n in nodes() if 'EditText' in (n[4] or '')), '')
    def times(where, rounds=16):
        n = next(x for x in nodes() if 'EditText' in (x[4] or '')); at(n[3]); time.sleep(2); lost = []; took = []
        for k in range(rounds):
            w = LINES[k % 4]; sh('input keycombination 113 29; input keyevent 67'); time.sleep(.6); sh('logcat -c', ok=False); t = time.time()
            sh("input text '" + w.replace("'", '').replace(' ', '%s') + "'"); a = time.time() - t; have = ''
            while time.time() - t < 25:
                have = field()
                if have == w: break
            took.append(round(time.time() - t, 1))
            if have != w:
                said = [l[:230] for l in sh('logcat -d', ok=False).splitlines() if re.search(r'InputDispatcher|stale|ropping|ANR|Skipped|not responding', l)][-8:]
                lost.append((w, have)); print(f'   {where}: {w!r} -> {have!r}, sent in {a:.1f} s; Android: {said}', flush=True)
        print(f'SENTENCES {where}: {rounds}, not whole {len(lost)}, seconds until whole {sorted(took)}', flush=True); return lost
    home(A); tap('Contact', exact=True); time.sleep(2); sh(f'dumpsys gfxinfo {A} reset', ok=False); mine = times('message')
    print('\n'.join(l for l in sh(f'dumpsys gfxinfo {A}', ok=False).splitlines() if re.search(r'Total frames|Janky|percentile|Number Slow UI', l))[:700], flush=True)
    sh('input keycombination 113 29; input keyevent 67'); e2e.hide(); home(A); sh('am start -a android.settings.SETTINGS'); time.sleep(4)
    if not any('EditText' in (n[4] or '') for n in nodes()): tap(next(x for x in ('Search settings', 'Search Settings', 'Search') if find(x))); time.sleep(4)
    theirs = times('android'); sh('input keyevent 3'); assert len(mine) <= len(theirs) + 1, f'the app loses more than Android: {mine}'

def thumbs():
    """The same question as a person puts it: the keys on the screen are touched, quickly, and the word is taken away again with the key for it."""
    KEY = {k: (40 + 71 * i, 1170) for i, k in enumerate('qwertyuiop')} | {k: (75 + 71 * i, 1265) for i, k in enumerate('asdfghjkl')} | {k: (146 + 71 * i, 1362) for i, k in enumerate('zxcvbnm')} | {'<': (661, 1362)}
    w0, h0 = map(int, sh('wm size').split()[-1].split('x'))
    def touch(keys): sh('; '.join(f'input tap {KEY[k][0] * w0 // 720} {KEY[k][1] * h0 // 1560}' for k in keys))
    def field(): return next((n for n in nodes() if 'EditText' in (n[4] or '')), None)
    def times(where, empty, most=200):
        f = field(); assert f, f'{where}: no field; {words()}'
        at(f[3]); time.sleep(2.5); shot(f'thumbs-{where}'); end = time.time() + most; n = 0; wrong = []; pace = 0
        while time.time() < end and n < 60:
            w = ('hello', 'table', 'river', 'stone', 'candle')[n % 5]; n += 1
            t = time.time(); touch(w); pace += (time.time() - t) / len(w); time.sleep(.6); have = (field() or ('', ''))[1]
            if have.lower() != w: wrong.append((w, have)); shot(f'thumbs-{where}-{len(wrong)}')
            touch('<' * max(len(have), len(w))); time.sleep(.6); left = (field() or ('', ''))[1]
            if left and left not in empty: wrong.append(('taken away', left)); touch('<' * (len(left) + 2)); time.sleep(.6)
        print(f'TOUCHED {where}: {n} words, {pace / max(n, 1) * 1000:.0f} ms a key, {len(wrong)} not right: {wrong}', flush=True)
    e2e.section(A, 'Privacy'); e2e.down('Delete my account'); tap('Delete my account'); see('Delete your account?'); times('app', ('Type DELETE',)); e2e.hide(); back(); home(A)
    sh('am start -a android.settings.SETTINGS'); time.sleep(4)
    if not field():
        n = next((x for x in ('Search settings', 'Search Settings', 'Search') if find(x)), None); print('settings:', n or words()[:20])
        if n: tap(n); time.sleep(4)
    times('android', ('Search settings', 'Search Settings', 'Search')); sh('input keyevent 3')

def lock():
    e2e.section(A, 'Privacy'); e2e.down('Lock the app'); tap('Lock the app'); see('What opens the app?'); shot('l-1-choice'); tap('A code of your own'); see('Choose a code'); shot('l-2-new')
    digits(CODE); see('The same code again'); digits(CODE); time.sleep(2); e2e.down('Lock after'); shot('l-3-settings')
    tap('Lock after'); tap('At once', exact=True); time.sleep(1)
    sh('input keyevent 3'); time.sleep(2); front(A); see('Your code for this app'); shot('l-4-locked')
    digits('111111'); see('Wrong code'); digits(CODE); see('Lock after'); print('back where the person was: yes')
def finger():
    """A screen lock and one enrolled finger, as on a real phone. The finger is the emulator's own simulation."""
    print(sh('locksettings set-pin 1111', ok=False)); sh('am start -a android.settings.FINGERPRINT_ENROLL'); time.sleep(3); shot('f-1'); print(words())
def touch(n=1): adb('emu', 'finger', 'touch', str(n)); time.sleep(.6); adb('emu', 'finger', 'remove'); time.sleep(1.2)
def sounds():
    e2e.section(A, 'Notifications and sounds'); e2e.down('Loom'); tap('Loom', exact=True); time.sleep(1.5); see('Calls', exact=True); shot('s-1'); print(words())
    # Every kind must be heard while the choices are swiped: Android's own list says which players of this app have started. It keeps only the last hundred lines or so: the lines are compared, not counted.
    def started(): return {l.strip() for l in sh("dumpsys audio | sed -n '/playback activity/,$p'").splitlines() if 'event:started' in l}
    quiet = []
    for kind in ('Calls', 'Groups', 'Messages'):
        tap(kind, exact=True); time.sleep(2)
        for i in range(3):
            n = started(); emu.swipe(850, 900, 300, 900, 250); time.sleep(2)
            if not started() - n: quiet.append(f'{kind} {i}')
        shot('s-2-' + kind)
    print(*sorted(started())[-3:], sep='\n'); print('heard:', 9 - len(quiet), 'of 9', quiet or ''); assert not quiet, f'nothing is heard: {quiet}'
    b = [w for w in words() if w.startswith('Use ')][0]; tap(b); time.sleep(1.5); print(b, '->', [w for w in words() if 'in use' in w])
    print(sh("dumpsys notification | grep -E 'NotificationChannel.*messages\\.' | head -3")[:700]); shot('s-3')
def scores():
    play(A); shot('d-play'); print([w for w in words() if 'lead' in w or 'won' in w or 'Head' in w])
def yarn():
    """Recording and hearing, as rows of pictures: a voice message is spoken and heard, then a song, whose loudness the phone finds out by itself."""
    import threading, album
    album.setup()
    home(A); tap('Contact', exact=True); b = see('Record a voice message', 20)[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    h = threading.Thread(target=lambda: sh(f'input swipe {x} {y} {x} {y} 7000')); h.start(); time.sleep(1.2)
    for i in range(4): shot(f'yarn-spoken-{i}')
    h.join(); time.sleep(3); shot('yarn-sent')
    def heard(name):
        tap('Play', exact=True)
        for i in range(6): shot(f'yarn-{name}-{i}')
        print(name, [w for w in words() if 'Pause' in w or 'Play' in w or 'speed' in w.lower()])
    home(B); tap('Local User', exact=True); time.sleep(4); shot('yarn-arrived'); heard('voice')
    album.push('tune'); album.attach('Audio'); album.file_of('Morning tune'); maybe('Send', 5); time.sleep(5); shot('yarn-song-sent')
    b = [n for n in nodes() if 'Play' in (n[1], n[2])]; assert b, words(); at(b[-1][3])
    for i in range(6): shot(f'yarn-song-{i}')
def popups(on):
    """With both accounts on one phone each message sent makes a notification for the other one come down. While it slides away Android's own window takes the touches of the whole screen
    ("Touched window was removed: NotificationShade", 5 of 24 holds on Android 15): the app never sees them. Two people have two phones, so here nothing comes down."""
    sh(f'settings put global heads_up_notifications_enabled {int(on)}'); time.sleep(1)
def gestures():
    """What a finger does with a message, on one of the other and on an own one: held, the menu comes; pulled to the right it is answered, to the left it is sent on; half the way is nothing."""
    THEIRS, MINE = 'The boat leaves at nine', 'Then I come at eight'
    popups(False)
    home(B); tap('Local User', exact=True); write('Message', THEIRS); tap('Send', exact=True); home(A); tap('Contact', exact=True); see(THEIRS, 30); write('Message', MINE); tap('Send', exact=True); time.sleep(2); e2e.hide()
    w = int(sh('wm size').split()[-1].split('x')[0]); dp = int(sh('wm density').split()[-1]) / 160
    def pull(text, by):
        b = see(text)[3]; x, y = min(max((b[0] + b[2]) // 2, int(80 * dp)), w - int(80 * dp)), (b[1] + b[3]) // 2
        sh(f'input swipe {x} {y} {int(x + by * dp)} {y} 350'); time.sleep(1.5)
    for text, n in ((THEIRS, 'theirs'), (MINE, 'mine')):
        b = see(text)[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
        sh(f'input swipe {x} {y} {x} {y} 900'); time.sleep(1.5); shot(f'ge-{n}-held'); had = ' | '.join(words()); print(f'held, {n}:', words()[:40])
        if 'Reply' in had and 'Select' not in had: emu.swipe(540, 1100, 540, 700, 300); time.sleep(1); had += ' | '.join(words()) # the menu of an own message is longer than the room for it
        for want in ('Reply', 'Copy', 'Forward', 'Delete', 'Star', 'Remind me', 'Select'): assert want in had, f'{want} is missing in the menu ({n})'
        back(); time.sleep(1)
        pull(text, 35); assert not find('Replying to'), 'half the way was enough'
        pull(text, 130); shot(f'ge-{n}-right'); assert find('Replying to'), f'to the right does not answer ({n}): {words()[:20]}'
        tap('Cancel', exact=True); time.sleep(1); e2e.hide(); time.sleep(1)
        pull(text, -130); shot(f'ge-{n}-left'); assert find('Forward to') or find('Forward', True), f'to the left does not send on ({n}): {words()[:20]}'
        back(); time.sleep(1.5); e2e.hide()
def holds():
    """The same message held many times, each time as after sending: does the menu come every time, and how busy was the phone?"""
    THEIRS, MINE = 'The boat leaves at nine', 'Then I come at eight'; bad = []
    popups(False)
    home(B); tap('Local User', exact=True); write('Message', THEIRS); tap('Send', exact=True); home(A); tap('Contact', exact=True); see(THEIRS, 30)
    for k in range(8):
        write('Message', f'{MINE}, {k}'); tap('Send', exact=True); time.sleep(2); e2e.hide(); b = see(THEIRS)[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
        sh('logcat -c', ok=False); sh(f'input swipe {x} {y} {x} {y} 900'); time.sleep(1.5); w = words(); ok = any('More reactions' in i for i in w)
        busy = [l[-120:] for l in emu.adb('logcat', '-d', '-v', 'time', ok=False).splitlines() if re.search(r'Skipped \d+ frames|Davey|Slow (dispatch|delivery|Looper)|Long monitor|GC freed', l)][:8]
        print(f'hold {k}:', 'menu' if ok else 'NOTHING', (x, y), *busy, sep='\n      ', flush=True)
        if ok: back(); time.sleep(1)
        else: bad.append(k); shot(f'ho-{k}-nothing')
    assert not bad, f'{len(bad)} of 8 did nothing: {bad}'
LOUD = 'The train is loud and I cannot speak here, so I write to you instead and you simply go on talking. ' * 3 # long words stand up to 25 seconds: time enough to come to the other account
def writecall():
    import keyboard # it brings the album, and that brings this file
    """In a running video call one of the two cannot speak and writes: a ready answer, own words, and what the other side writes stands over the picture."""
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.dial('Video call'); time.sleep(4); sh('cmd statusbar expand-notifications'); time.sleep(2); e2e.answer(); time.sleep(6)
    e2e.maybe('Back to this call', 4); time.sleep(2); shot('wc-1-talking') # two accounts on one phone: Android puts one of the two calls on hold
    if not find('Write to Local User'): emu.swipe(540, 1100, 541, 1100, 60); time.sleep(1)
    tap('Write to Local User'); time.sleep(2.5); shot('wc-2-line'); keyboard.under('I hear you, but I cannot speak now.', 'writing in a call'); e2e.hide(); time.sleep(1); tap('Yes', exact=True); time.sleep(2)
    write('Message', LOUD); time.sleep(1); shot('wc-3-typed'); keyboard.under(LOUD[:40], 'words in a call'); tap('Send', exact=True); time.sleep(3); shot('wc-4-sent'); print(words()[:20])
    tap('Back to the buttons'); time.sleep(1); see('End', 10, True); shot('wc-5-buttons')
    e2e.callpage(A)
    if not find('The train is loud'): e2e.maybe('Back to this call', 3)
    see('The train is loud', 12); shot('wc-6-other-side'); print(words()[:20])
    e2e.press('End'); time.sleep(3); home(A); tap('Contact', exact=True); see('The train is loud', 20); see('Yes', 10); shot('wc-7-chat')
def notes():
    """The place for oneself: write three notes, tie one off, choose a tag, pull the cloth."""
    home(A); tap('You', exact=True); time.sleep(1); tap('Note to self'); time.sleep(2); shot('no-1-empty')
    for t in ('Buy lamp oil #home', 'https://example.org/looms', 'Paint the kitchen door #home', 'Call the workshop before noon'): write('Message', t); tap('Send', exact=True); time.sleep(1.2)
    e2e.hide(); time.sleep(1.5); shot('no-2-cloth'); see('4 notes'); tap('Done: Buy lamp oil'); time.sleep(1.5); shot('no-3-tied')
    for _ in range(3): # the tags stand at the end of the row
        if find('#home', exact=True): break
        b = see('Not done', exact=True)[3] if find('Not done', exact=True) else see('Words', exact=True)[3]; y = (b[1] + b[3]) // 2; sh(f'input swipe {b[2] + 200} {y} {max(b[0] - 300, 40)} {y} 400'); time.sleep(1)
    tap('#home', exact=True); time.sleep(1.5); shot('no-4-tag'); assert not find('Done: Call the workshop'), words()[:30]
    tap('#home', exact=True); time.sleep(1.5); b = see('The cloth of your notes')[3]; y = (b[1] + b[3]) // 2; w = b[2] - b[0]
    sh(f'input swipe {b[0] + w * 3 // 10} {y} {b[0] + w * 7 // 10} {y} 900'); time.sleep(1.5); shot('no-5-pulled'); print(words()[:30])
    b = see('Paint the kitchen door')[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2; sh(f'input swipe {x} {y} {x} {y} 900'); time.sleep(1.5); shot('no-6-held'); assert not find('Pin for everybody'); back()
def drive():
    """The page Backup asks Google for the folder of this app. On this phone nobody is signed in to Google: its own page must come, and going back from it leaves everything as it was, with no copy made."""
    GOOGLE = 'com.google.android.gms'
    home(A); tap('You', exact=True); time.sleep(1); e2e.down('Backup'); tap('Backup'); time.sleep(1.5); e2e.down('Connect Google Drive'); shot('dr-1-card'); tap('Connect Google Drive', exact=True)
    end = time.time() + 40; seen = set()
    while time.time() < end and not any(p.startswith('com.google') for p in seen): time.sleep(1.5); seen = {n[6] for n in nodes() if n[6]}
    shot('dr-2-google'); print('on the screen:', seen, words()[:30])
    if any(p.startswith('com.google') for p in seen):
        assert GOOGLE in seen or any(p.startswith(GOOGLE) for p in seen), seen
        for _ in range(4): # one or two pages deep, by how Google asks
            if find('Connect Google Drive'): break
            back(); time.sleep(2)
    else: assert find('Google could not be reached') or find('Google did not open'), f'neither the page nor a word: {words()[:30]}'
    time.sleep(1); shot('dr-3-back'); see('Connect Google Drive', 10); assert not find('Choose a code of six digits') and not find('Copy now'), words()[:30]
    n = next(x for x in nodes() if 'Connect Google Drive' in (x[0] or '')); assert n[5], 'the button stays asleep after the way back'
def invited():
    """A copies the invitation, as its page does for somebody who has no app yet. B is started for the first time and finds it by itself."""
    e2e.wipe(B) # the account goes at the service too: a phone that is only cleared would leave its name taken for ever
    sh(f"pm clear {B}"); home(A); tap('Bring somebody in'); see('Copy', 30, True); time.sleep(1.5); tap('Copy', exact=True); time.sleep(1)
    front(B); see('Local User will be your first contact', 60); time.sleep(1); shot('i-1-found'); print(words()[:20])
    write('Your name', 'Contact'); e2e.hide(); tap('Handle'); sh('input keyevent 123; input keyevent ' + ' '.join(['67'] * 24)); write('Handle', 'contact_two' + e2e.TAG); e2e.hide(); shot('i-2-name')
    tap('Continue'); see('Let it reach you', 60); time.sleep(3); e2e.permissions('i-'); see('Local User', 40); shot('i-3-home'); print(words()[:20])
    front(A); e2e.home(A); see('Contact', 30); shot('i-4-other'); print(words()[:20])
def links():
    """Android has asked the service which app its links belong to, and opens an invitation in the app without a browser."""
    host = e2e.BRAND['server'].split(':')[0]
    sh(f'pm verify-app-links --re-verify {A}'); end = time.time() + 60
    while time.time() < end:
        said = sh(f'pm get-app-links {A}'); state = re.search(re.escape(host) + r':\s*(\S+)', said)
        if state and state[1] == 'verified': break
        time.sleep(4)
    print(said); assert state and state[1] == 'verified', 'Android does not take the app for the owner of the links'
    # Opened as another messenger does it: Android itself decides who gets it.
    sh('input keyevent 3'); time.sleep(1); sh(f"am start -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d 'https://{host}/#h=x'"); time.sleep(5); shot('n-link')
    who = sh("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'"); print(who); assert A + '/' in who, 'the link opens elsewhere'
if __name__ == '__main__':
    for f in sys.argv[1:]:
        t = time.time(); print('==', f, flush=True)
        try: globals()[f](); print('   ok', round(time.time() - t), 'crashes', len([l for l in crashes() if 'relay' in l]), flush=True)
        except BaseException as x: print('   FAIL', repr(x)[:700], flush=True); shot('n-FAIL-' + f); print(words()[:30]); sys.exit(1)
