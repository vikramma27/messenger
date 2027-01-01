"""The three games on the emulator, by touch only. python games.py STEP..."""
import sys, time, random
import emu
from emu import sh, see, tap, tapif, back, shot, words, find, nodes, crashes
from e2e import A, B, home, front, maybe, down, dial

def at(b): sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}')
def start_game():
    for _ in range(4):
        if find('Start the game', exact=True): break
        scroll()
    tap('Start the game', exact=True); now_start()
def now_start():
    """Two apps on one phone: the other one is away, and the table waits for it. The host does not want to wait."""
    end = time.time() + 5
    while time.time() < end:
        if tapif('Start without waiting', exact=True): time.sleep(1); return
        if not find('Start the game', exact=True) and not any('come to the table' in w for w in words()): return
        time.sleep(.4)
def play(p):
    home(p)
    b = [n for n in nodes() if (n[0] or '').split(',')[0] == 'Play'] # with a waiting game the name is 'Play, 1 waiting'
    at(b[-1][3]); time.sleep(1.2)
def rules(limit='No limit', letters='Only 5 letters'):
    """On the page of a new table of Hushword: the length of the words, and the time for a guess. Both stay chosen for the next table."""
    for x in (letters, limit): down(x, exact=True); tap(x, exact=True); time.sleep(.5)
def keys(): return {(n[2] or n[1]).split(',')[0]: n[3] for n in nodes() if n[2]}
def word(w):
    k = keys()
    for c in w.upper(): at(k[c]); time.sleep(.15)
    at(k['Send the guess']); time.sleep(2.2)
def scroll(up=True): emu.swipe(540, 1800 if up else 800, 540, 800 if up else 1800); time.sleep(.8)
def shadesapp():
    """Shades against five players of the app, for two dozen turns: the fullest table. Once the packed app was gone as soon as it was opened."""
    play(A)
    for _ in range(5):
        if find('Shades'): break
        scroll()
    tap('Shades'); time.sleep(1.5); tap('Play against the app'); time.sleep(3); there = words(); shot('g-shades-open'); print('   open:', there[:14], flush=True)
    assert not emu.ended(A) and find('2 of 6 seats are taken'), 'the table does not stand open'
    for _ in range(4): down('Add a computer player', exact=True); tap('Add a computer player', exact=True); time.sleep(1.5)
    start_game(); see('Draw pile', 40); time.sleep(4); shot('g-shades-six'); did = {}
    for i in range(40):
        w = ' | '.join(words())
        if 'Play again' in w or emu.ended(A): break
        c = [x for x in nodes() if ', can be played' in (x[2] or '')]
        if c and find('Your turn'):
            b = c[0][3]; sh(f'input tap {b[0] + (b[2] - b[0]) // 4} {(b[1] + b[3]) // 2}'); time.sleep(.9); did['card'] = did.get('card', 0) + 1
            for _ in range(3):
                if find('Choose a colour'): shot('g-shades-colours'); at((find('Blue', exact=True) or find('Blue'))[3]); time.sleep(1); did['colour'] = did.get('colour', 0) + 1
                seat = [x for x in nodes() if (x[2] or '').startswith('Choose ')]
                if seat: at(seat[0][3]); time.sleep(1); did['seat'] = did.get('seat', 0) + 1
                g = [x for x in nodes() if ', can be given' in (x[2] or '')]
                if g: b = g[0][3]; sh(f'input tap {b[0] + (b[2] - b[0]) // 4} {(b[1] + b[3]) // 2}'); time.sleep(1.2)
        else: time.sleep(1.5) # where nothing fits a card comes by itself and the turn goes on: there is nothing to touch
        if i % 5 == 0: shot(f'g-shades-six{i:02}')
        if sum(did.values()) >= 24: break
    shot('g-shades-last'); print('   played:', did, words()[:12], flush=True); assert not emu.ended(A) and did.get('card'), 'Shades did not go on'
def tab():
    """The Play page of both, and what a new table offers."""
    play(A); shot('g-play'); print(words())
def alone():
    play(A); down('Hushword', exact=True); tap('Hushword', exact=True); time.sleep(1); shot('g-word-new'); rules(); down('Play alone'); tap('Play alone'); down('do not see your hints'); shot('g-word-table'); start_game(); see('Send the guess'); shot('g-word-start')
    word('zzzzz'); print('refused:', [w for w in words() if 'list' in w]); shot('g-word-refused')
    k = keys()
    for _ in range(5): at(k['Delete the last letter']); time.sleep(.1)
    word('stone'); s = ' | '.join(words()); assert 'still fit' not in s and 'Lamp' not in s, s
    shot('g-word-plain'); hints(True); word('crate'); print('hint:', [w for w in words() if 'still fit' in w])
    shot('g-word-two')
    if maybe('Lamp'): tap('Light the lamp'); time.sleep(2); shot('g-word-lamp')
    for i, w in enumerate(('light', 'bumpy', 'whack', 'fudge', 'vinyl')):
        if not find('Send the guess'): break
        word(w); shot(f'g-word-{w}')
    if maybe('Give up'): tap('Give up', exact=True); time.sleep(2)
    shot('g-word-end'); print(words()[:14])
def loose():
    """Does every touch of a key count? Words are typed into Hushword and taken away again, touched in three ways: each key by its own command right after the
    screen was read, the same after a rest, and all in one go on the phone. Then the same on Android's own keyboard, to know what the phone itself loses."""
    WORDS = ('stone', 'crate', 'light', 'bumpy', 'whack', 'fudge', 'vinyl', 'zebra')
    def touch(places, how):
        if how == 'one go': sh('; '.join(f'input tap {x} {y}' for x, y in places)); return
        if how == 'rested': time.sleep(2)
        for x, y in places: sh(f'input tap {x} {y}'); time.sleep(.15)
    def lost(want, have):
        """The places in the word whose letter is missing (0 the first)."""
        out = []; j = 0
        for i, c in enumerate(want):
            if j < len(have) and have[j] == c: j += 1
            else: out.append(i)
        return out
    def run(where, place, gone, read, most=75):
        for how in ('at once', 'rested', 'one go'):
            end = time.time() + most; n = keys_ = away = left = 0; bad = []
            while time.time() < end:
                w = WORDS[n % len(WORDS)]; n += 1; touch([place(c) for c in w], how); time.sleep(.8); have = read(); m = lost(w, have); keys_ += 5
                if m or have != w: bad.append((w, have, m))
                touch([place(gone)] * len(have), how); time.sleep(.8); rest = read(); away += len(have); left += len(rest)
                if rest: touch([place(gone)] * (len(rest) + 3), 'rested'); time.sleep(.8)
            print(f'LOST {where}, {how}: {sum(len(b[2]) for b in bad)} of {keys_} letters, {left} of {away} deletions: {bad}', flush=True)
    play(A); down('Hushword', exact=True); tap('Hushword', exact=True); time.sleep(1); rules(); down('Play alone'); tap('Play alone'); start_game(); see('Send the guess'); time.sleep(4); k = keys()
    def mid(b): return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    def row():
        d = next(n[2] for n in nodes() if 'typing: ' in (n[2] or '')).split('typing: ')[1].split('.')[0]; return '' if d == 'nothing yet' else d.replace(' ', '').lower()
    sh('logcat -c', ok=False); run('Hushword', lambda c: mid(k[c.upper()] if len(c) == 1 else k[c]), 'Delete the last letter', row); shot('g-loose')
    print('the phone about its touches:', sh("logcat -d | grep -E 'InputDispatcher|AccessibilityInputFilter|TouchExplorer|Skipped [0-9]+ frames' | tail -25", ok=False)[:3500])
    w0, h0 = map(int, sh('wm size').split()[-1].split('x'))
    KEY = {c: (40 + 71 * i, 1170) for i, c in enumerate('qwertyuiop')} | {c: (75 + 71 * i, 1265) for i, c in enumerate('asdfghjkl')} | {c: (146 + 71 * i, 1362) for i, c in enumerate('zxcvbnm')} | {'<': (661, 1362)}
    sh('am start -a android.settings.SETTINGS'); time.sleep(4); tap(next(x for x in ('Search settings', 'Search Settings', 'Search') if find(x))); time.sleep(4)
    def field(): t = next((n[1] for n in nodes() if 'EditText' in (n[4] or '')), ''); return '' if t.lower().startswith('search') else t.lower()
    run("Android's keyboard", lambda c: (KEY[c][0] * w0 // 720, KEY[c][1] * h0 // 1560), '<', field); sh('input keyevent 3')
def early():
    """Every touch of a key, in the moments the measurement above leaves out: right after the opening of a new game, right after a refused word, and with two
    people at the table. Where one is missing, the phone's own list of touches says whether it ever reached the app."""
    tally = {}
    def row():
        d = next((n[2] for n in nodes() if 'typing: ' in (n[2] or '')), 'typing: nothing yet.').split('typing: ')[1].split('.')[0]; return '' if d == 'nothing yet' else d.replace(' ', '').lower()
    def why(what, want, have, since):
        print(f'MISSING {what}: wanted {want!r}, there is {have!r}', flush=True); shot(f'g-early-{sum(len(v[1]) for v in tally.values())}')
        print(sh(f"logcat -d -v time -T '{since}' | grep -iE 'InputDispatcher|InputManager|InputFilter|AccessibilityManagerS|UiAutomation|WindowManager|Skipped|GC freed|Choreographer|ANR' | tail -40", ok=False)[:5000])
        print(sh("dumpsys input | sed -n '/RecentQueue/,/PendingEvent/p' | tail -40", ok=False)[:5000], flush=True)
    def check(what, want, since):
        have = row(); n = tally.setdefault(what, [0, []]); n[0] += 1
        if have != want: n[1].append((want, have)); why(what, want, have, since)
        return have
    def now(): return sh("date '+%m-%d %H:%M:%S.000'")
    def empty():
        k = keys()
        for _ in range(8): at(k['Delete the last letter']); time.sleep(.1)
        time.sleep(.6); assert row() == '', row()
    def press(k, w):
        for c in w.upper(): at(k[c]); time.sleep(.15)
    end = time.time() + 420; n = 0
    while time.time() < end:
        play(A); down('Hushword', exact=True); tap('Hushword', exact=True); time.sleep(1); rules(); down('Play alone'); tap('Play alone'); start_game(); see('Send the guess'); t = now(); k = keys(); press(k, 'zzzzz'); time.sleep(.8); have = check('right after the opening', 'zzzzz', t)
        if len(have) < 5: empty(); k = keys(); press(k, 'zzzzz'); time.sleep(.8)
        t = now(); at(k['Send the guess']); time.sleep(2.2)
        for _ in range(5):
            if row() == 'zzzzz': break # the refused word is back
            time.sleep(1)
        k = keys(); assert row() == 'zzzzz', row()
        for _ in range(5): at(k['Delete the last letter']); time.sleep(.1)
        time.sleep(.8); have = check('deleting a refused word', '', t)
        if have: empty()
        t = now(); press(keys(), 'stone'); time.sleep(.8); check('right after deleting', 'stone', t); n += 1
        maybe('Give up'); tap('Give up', exact=True); time.sleep(3)
    print('new games:', n, {w: (v[0], v[1]) for w, v in tally.items()}, flush=True)
    end = time.time() + 300
    while time.time() < end:
        invite('Hushword', one=True); t = now(); press(keys(), 'stone'); time.sleep(.8); check('two people, the host', 'stone', t); front(B); see('Send the guess'); t = now(); press(keys(), 'stone'); time.sleep(.8); check('two people, the guest', 'stone', t)
        for p in (A, B): front(p); maybe('Give up'); tap('Give up', exact=True); time.sleep(2)
    for w, v in tally.items(): print(f'EARLY {w}: {len(v[1])} of {v[0]} words not whole: {v[1]}', flush=True)
def hints(on):
    """The switch stays as it was left, also from one game to the next: it may stand right already."""
    tap('More', exact=True); see('Rules', exact=True)
    if not maybe('Turn hints on' if on else 'Turn hints off', 3): back()
    time.sleep(1.2)
def personal():
    """Hints on for one of two people at the same table: the other must see nothing of them."""
    invite('Hushword', one=True); word('stone'); front(B); see('Send the guess'); word('stone')
    front(A); hints(True); shot('g-hints-a'); a = ' | '.join(words()); front(B); time.sleep(1); shot('g-hints-b'); b = ' | '.join(words())
    print('A sees:', 'still fit' in a, '| B sees:', 'still fit' in b or 'Lamp' in b); assert 'still fit' in a and 'still fit' not in b and 'Lamp' not in b
    front(A); hints(False); assert not find('still fit')
    for p in (A, B): front(p); maybe('Give up'); tap('Give up', exact=True); time.sleep(2)
def invite(kind, bots=0, one=False, limit='No limit', letters='Mixed'):
    """A opens a table for B, B joins from the chat. [one]: Hushword with one word, each on their own rows; four words are the rule for two. [limit], [letters]: how Hushword is played. [bots]: so many computers sit down too."""
    play(A); time.sleep(1.5); down(kind, exact=True); n = find(kind, exact=True)
    if n and n[3][3] > emu.high() * .84: emu.swipe(540, 1500, 540, 1000, 400); time.sleep(1) # it lies under the bar with the tabs: a touch would meet one of them
    tap(kind); time.sleep(1)
    if kind == 'Hushword': rules(limit, letters); down('Contact', exact=True)
    tap('Contact', exact=True); time.sleep(2); shot(f'g-{kind}-lobby')
    if one: down('Four words in a row'); emu.switch('Four words in a row', False)
    home(B); tap('Local User', exact=True); time.sleep(2); shot(f'g-{kind}-invite'); see('Join', exact=True)
    at(max((n[3] for n in nodes() if 'Join' in (n[1], n[2])), key=lambda b: b[1])); time.sleep(2); shot(f'g-{kind}-joined') # a large screen shows older invitations as well: the newest stands lowest
    assert find(kind, exact=True), f'not at the table of {kind}: {words()[:6]}'
    front(A)
    for _ in range(bots): down('Add a computer player'); tap('Add a computer player', exact=True); time.sleep(1.5)
    start_game(); time.sleep(2)
def together():
    invite('Hushword', one=True)
    word('stone'); shot('g-both-a'); front(B); see('Send the guess'); word('light'); word('crane'); shot('g-both-b')
    maybe('Give up'); tap('Give up', exact=True); time.sleep(2); shot('g-both-b-done')
    front(A); time.sleep(1); shot('g-both-a-clock'); print('clock:', [w for w in words() if 'seconds left' in w])
    maybe('Give up'); tap('Give up', exact=True); time.sleep(2); shot('g-both-a-end'); print(words()[:12])
def thread(n):
    b = see(f'Thread {n}', exact=False)[3]; at(b); time.sleep(1.8)
def beads():
    invite('Beadfall'); shot('g-beads-start'); print(words())
    for i, (a, b) in enumerate(((1, 1), (2, 2), (3, 7))):
        front(A); thread(a); shot(f'g-beads-a{i}'); front(B); thread(b); shot(f'g-beads-b{i}')
    front(A); thread(4); time.sleep(2); shot('g-beads-won'); print(words()[:12]); front(B); time.sleep(1.5); shot('g-beads-lost'); print(words()[:12])
def bot():
    play(A); down('Beadfall'); tap('Beadfall'); time.sleep(1); tap('Play against the app'); down('do not see your hints'); tap('Hints', exact=True); time.sleep(1); shot('g-beads-table'); start_game(); time.sleep(2)
    for i in range(24):
        w = ' | '.join(words())
        if 'Play again' in w: break
        if 'Drop it' in w: shot('g-second-look'); tap('Drop it'); time.sleep(2.5); continue
        thread(random.choice((3, 4, 5, 2, 6))); time.sleep(1.5)
    shot('g-bot-end'); print(words()[:14])
def ludo():
    play(A); down('Homeward'); tap('Homeward'); time.sleep(1.5)
    if find('Play against the app'): tap('Play against the app')
    if not find('Roll', exact=True): see('Patience'); shot('g-ludo-table'); start_game(); time.sleep(2)
    shot('g-ludo-start')
    chosen = False
    for i in range(60):
        w = words(); s = ' | '.join(w)
        if 'Choose 6' in s and not chosen: shot('g-ludo-choose'); tap('Choose 6', exact=True); chosen = True; time.sleep(2); shot('g-ludo-chosen'); continue
        if 'Move here' in s: tap('Move here', exact=True); time.sleep(1.5); continue
        if find('Roll', exact=True): tap('Roll', exact=True); time.sleep(1.2); continue
        time.sleep(.8)
        if chosen and i > 30: break
    shot('g-ludo'); print('chose a number:', chosen, words()[-12:])
def pair():
    """Four corners with two people: they sit across, and every turn is understood on both phones."""
    invite('Homeward'); shot('g-pair-start')
    for i in range(14):
        for p, n in ((A, 'a'), (B, 'b')):
            front(p)
            if find('Move here', exact=True): tap('Move here', exact=True); time.sleep(2.2)
            elif find('Roll', exact=True):
                tap('Roll', exact=True); time.sleep(.5); shot(f'g-pair-{i:02}{n}-rolling'); time.sleep(1.6); shot(f'g-pair-{i:02}{n}')
                print([w for w in words() if 'rolled' in w or 'turn' in w or 'six' in w.lower()][:4])
def shades():
    """Two people with the new cards. Whoever may play does."""
    invite('Shades'); time.sleep(3); shot('g-shades-start'); seen = set(); missed = []
    def face(b): return f'input tap {b[0] + (b[2] - b[0]) // 4} {(b[1] + b[3]) // 2}' # well on the part of the card that no other covers; its place is that of a tilted card
    for i in range(36):
        for p, n in ((A, 'a'), (B, 'b')):
            front(p); time.sleep(.6)
            w = ' | '.join(words())
            if 'Play again' in w or 'wins' in w: shot(f'g-shades-end-{n}'); print(words()[:12]); return
            c = [x for x in nodes() if ', can be played' in (x[2] or '')]
            if c:
                c.sort(key=lambda x: 0 if any(k in x[2] for k in ('X-ray', 'Gift', 'Trade') if k not in seen) else 1)
                name = c[0][2]; sh(face(c[0][3])); time.sleep(.9)
                if name in [x[2] for x in nodes()] and find('Your turn'): missed.append(name); print('a card did not go:', name, words()[-12:], flush=True); assert len(missed) < 4, missed
                for k in ('X-ray', 'Gift', 'Trade'):
                    if k in name and k not in seen: seen.add(k); shot(f'g-shades-{k}-1'); time.sleep(1); shot(f'g-shades-{k}-2'); front(B if p == A else A); shot(f'g-shades-{k}-other'); front(p)
                for _ in range(3):
                    if find('Choose a colour'): at((find('Blue', exact=True) or find('Blue'))[3]); time.sleep(1)
                    g = [x for x in nodes() if ', can be given' in (x[2] or '')]
                    if g: sh(face(g[0][3])); time.sleep(1.2)
            if i % 5 == 0: shot(f'g-shades-{i:02}{n}')
    print('new cards played:', seen, 'touches not taken:', missed)
def side():
    """Both apps on one wide screen at the same moment: A on the left, B on the right, as two people at one table."""
    import re
    def task(p): return re.search(r'#(\d+) type=standard A=\d+:' + re.escape(p) + r'[ }]', sh('dumpsys activity activities')).group(1)
    global before
    before = sh('wm size').split()[-1], sh('wm density').split()[-1]
    sh('wm size 1640x1560; wm density 300'); time.sleep(2)
    for p in (A, B): front(p); time.sleep(1)
    sh(f'dumpsys activity service SystemUIService WMShell splitscreen moveToSideStage {task(B)} 1', t=40); time.sleep(2); front(A); time.sleep(1); shot('live-side')
before = '1080x2340', '450'
def alone_again():
    """Ends the split screen: each app has the whole phone again."""
    for p in (A, B): sh(f'am force-stop {p}')
    sh(f'input keyevent 3; wm size {before[0]}; wm density {before[1]}'); time.sleep(2)
    for p in (B, A): front(p); time.sleep(2)
def drag(p, up=True): x = 400 if p == A else 1240; sh(f'input swipe {x} {1150 if up else 500} {x} {500 if up else 1150} 300'); time.sleep(.8)
def bring(p, name):
    front(p)
    for _ in range(6):
        if find(name, exact=True): return
        drag(p)
    see(name, 1, True)
def table(kind, seconds):
    """A opens a table with a timer for B; both sit and see it."""
    play(A); down(kind, exact=True); tap(kind, exact=True); time.sleep(1); tap('Contact', exact=True); time.sleep(2); bring(A, 'No timer'); at(find('No timer', exact=True)[3]); time.sleep(1.2)
    bring(A, f'{seconds} s'); tap(f'{seconds} s', exact=True); time.sleep(1.2); shot(f'live-{kind}-timer'); print('A:', [w for w in words() if 'seconds' in w])
    home(B); tap('Local User', exact=True); time.sleep(1.5); tap('Join', exact=True); time.sleep(2); bring(B, f'{seconds} seconds a turn'); shot(f'live-{kind}-both'); front(A) # side by side both are at the table: nothing to wait for
    for _ in range(4):
        if find('Start the game', exact=True): break
        drag(A)
    tap('Start the game', exact=True)
    for i in range(6): shot(f'live-{kind}-count-{i}'); time.sleep(.5)
def live():
    """The timer with two people who are both here: a common count-in, moves seen at once, time that runs out on both."""
    side(); table('Homeward', 10); print(words()[:24])
    for i in range(3):
        for p, n in ((A, 'a'), (B, 'b')):
            front(p)
            if tapif('Roll', exact=True): # ten seconds a turn: what is there now may be gone at the next look
                for k in range(3): shot(f'live-roll-{i}{n}-{k}')
                if tapif('Move here', exact=True): time.sleep(1.5)
    print('now nobody moves:')
    for i in range(10): shot(f'live-out-{i}'); print([w for w in words() if 'second' in w or 'turn' in w or 'Time' in w or 'rolled' in w][:5]); time.sleep(1.2)
    alone_again() # the next step wants each app on the whole phone
def atcall():
    """A voice call, a table in it, both at the table, the call page and back, hang up: the game stays."""
    from e2e import press, answer, callpage
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    home(A); tap('Contact', exact=True); time.sleep(1.5); dial('Voice call'); time.sleep(6); sh('cmd statusbar expand-notifications'); time.sleep(2); answer(); time.sleep(6)
    callpage(A); shot('g-call-a'); press('More'); time.sleep(1); tap('Play a game together'); time.sleep(1); shot('g-call-choice'); tap('Homeward'); time.sleep(3); shot('g-call-asks'); time.sleep(3); shot('g-call-asks-later')
    callpage(B); time.sleep(1.5); shot('g-call-invited'); tap('Join', exact=True); time.sleep(3); shot('g-call-table-b'); front(A); time.sleep(1.5); shot('g-call-waits'); now_start(); time.sleep(2); shot('g-call-table-a'); print(words()[:24])
    if tapif('Roll', exact=True): time.sleep(2); shot('g-call-rolled')
    back()
    for i in range(5): shot(f'g-call-back-{i}' if i < 4 else 'g-call-back'); time.sleep(0.8) # the way from the table to the page of the call, and that it is whole at the end
    print('after back:', words()[:12]); press('End'); time.sleep(3); shot('g-call-ended'); print('after the call:', words()[:12])
def tablewindow():
    """A video call at a game table: leaving the app keeps the other person in a small window, coming back brings the table, the call's end closes the window.
    A voice call at the table leaves no window: there is nothing to see."""
    from e2e import press, answer, callpage
    from proofs import _pinned, aside
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    def call(kind):
        home(A); tap('Contact', exact=True); time.sleep(1.5); dial(kind); time.sleep(5); sh('cmd statusbar expand-notifications'); time.sleep(1.5); answer(); time.sleep(6)
        callpage(A); press('More'); time.sleep(1); tap('Play a game together'); time.sleep(1); tap('Homeward'); time.sleep(4)
        front(A); time.sleep(2); at = [w for w in words() if 'in the call' in w]; assert at, f'not at the table during the call: {words()[:20]}'
    def end(p=A):
        for n in range(3): # both calls are on this one phone: Android lets only one of them run, and the small window can come back over a button
            front(p); time.sleep(1); aside()
            if tapif('Back to this call'): time.sleep(3); aside()
            if not tapif('End the call'): callpage(p); aside(); press('End') # at the table the call's buttons are on my own picture
            time.sleep(4)
            if not find('Mute') and not find('End the call'): return
            print('the call is still there, once more', words()[:12])
    call('Video call')
    try:
        assert not _pinned(), f'a small window before leaving: {_pinned()}'
        sh('input keyevent 3'); time.sleep(4); shot('g-small-window'); assert _pinned(), 'no small window after leaving the table'
        front(A); time.sleep(3); shot('g-small-back'); assert not _pinned(), 'the window stays small'; assert [w for w in words() if 'in the call' in w], f'not back at the table: {words()[:20]}'
        sh('input keyevent 3'); time.sleep(3); assert _pinned(), 'no small window the second time'
        end(B); time.sleep(2); shot('g-small-over'); assert not _pinned(), f'the small window stays after the call: {_pinned()}'
    except BaseException:
        shot('g-small-FAIL'); end(); raise
    call('Voice call')
    try: sh('input keyevent 3'); time.sleep(4); shot('g-voice-left'); assert not _pinned(), 'a small window for a voice call'
    finally: end()
def watchplay():
    """The scene of two friends: a video call, a game set up out of it, both play, and both faces stay at the table."""
    from e2e import press, answer, callpage
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    home(A); tap('Contact', exact=True); time.sleep(1.5); dial('Video call'); time.sleep(5); sh('cmd statusbar expand-notifications'); time.sleep(1.5); answer(); time.sleep(6)
    shot('w-1-call-b'); callpage(A); shot('w-1-call-a'); press('More'); time.sleep(1); shot('w-2-more'); print('more:', words()[:20])
    tap('Play a game together'); time.sleep(1); shot('w-3-choice'); tap('Homeward'); time.sleep(4); shot('w-4-a-waits')
    front(B); time.sleep(1.5); see('Join', 30, True); shot('w-5-b-is-asked'); tap('Join', exact=True); time.sleep(5); shot('w-6-table-b'); faces = [w for w in words() if 'in the call' in w]; print('B sees at the table:', faces)
    front(A); time.sleep(2); shot('w-6-table-a'); mine = [w for w in words() if 'in the call' in w]; print('A sees at the table:', mine); assert len(faces) >= 2 and len(mine) >= 2, 'a face is missing at the table'
    for i in range(3):
        for p, n in ((A, 'a'), (B, 'b')):
            front(p); time.sleep(1)
            if tapif('Roll', exact=True): time.sleep(.6); shot(f'w-7-{i}{n}-rolling'); time.sleep(2); shot(f'w-7-{i}{n}')
            if tapif('Move here', exact=True): time.sleep(2)
    front(A); tap('Contact, in the call'); time.sleep(1.5); shot('w-8-larger'); print('larger:', words()[:16]); back() if not find('End the call') else None
def bothfaces():
    """The same moment on one wide screen: both people at the table, in the video call."""
    side(); shot('w-9-both'); print([w for w in words() if 'in the call' in w])
if __name__ == '__main__':
    for f in sys.argv[1:]:
        t = time.time(); print('==', f, flush=True)
        try: globals()[f](); print('   ok', round(time.time() - t), 'crashes', len([l for l in crashes() if 'relay' in l]), flush=True)
        except BaseException as x: print('   FAIL', repr(x)[:700], flush=True); shot('g-FAIL-' + f); sys.exit(1)
