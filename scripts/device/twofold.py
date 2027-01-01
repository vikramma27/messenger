"""Twofold on the emulator, by touch only: STEPS="e2e:connect twofold:play,alone,pair,call" python run.py.
The tray is read as a screen reader reads it: "Row 2, card 3, hidden", "Row 1, card 4, a kite, turned"."""
import re, time
import emu
from emu import sh, see, tap, tapif, shot, words, nodes
from e2e import A, B, home, front, down, press, answer, callpage
from games import play as page, start_game, invite, hints, now_start
import e2e

MINE = ('Your turn', 'Go on.', 'Now find the other one', 'Turn another one', 'Touch a cloth to unfold it')
def tile(): page(A); shot('t-page'); down('Twofold', exact=True); time.sleep(.6); shot('t-page-down'); tap('Twofold', exact=True); time.sleep(1.5)
def leave():
    """Leaves the table in front, so that the next step finds the page of the games without it."""
    tap('More', exact=True); time.sleep(.8); tapif('Leave table') or tapif('Resign'); time.sleep(1.2); tapif('Leave', exact=True) or tapif('Resign', exact=True); time.sleep(2)
def look():
    """One look at the screen: what stands at each place, where it is, and every word on it."""
    n = nodes(); tray = {}
    for x in n:
        m = re.match(r'Row (\d+), card (\d+), (.*)', x[2] or '')
        if m: tray[int(m[1]), int(m[2])] = (m[3], x[3])
    return tray, ' | '.join(x[0] for x in n if x[0])
def said(w): return re.findall(r'(?:Both are folded back|Not the same|A draught: )[^|]*', w)
CALL = [] # during a call: the small window of the other phone, which is this same phone, can lie over a cloth
def touch(b):
    x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    for ms in (700, 400, 250) if CALL else ():
        r = re.search(r'mBounds=Rect\((\d+), (\d+) - (\d+), (\d+)\)', ' '.join(CALL[0]()))
        if not r: break
        l, t, rr, bb = map(int, r.groups())
        if not (l - 12 <= x <= rr + 12 and t - 12 <= y <= bb + 12): break
        w = int(re.search(r'(\d+)x\d+', sh('wm size')).group(1)); sh(f'input swipe {(l + rr) // 2} {(t + bb) // 2} {w * 5 // 6 if x < w // 2 else w // 6} {(t + bb) // 2} {ms}'); time.sleep(1.8) # to the other side, as a person does
    sh(f'input tap {x} {y}')
def hidden(tray): return sorted(p for p, (w, _) in tray.items() if w == 'hidden')
def over(w): return 'Play again' in w or 'another round' in w

class Head:
    """What a person remembers: every cloth that lay open while this phone was looked at."""
    def __init__(self): self.known = {}
    def see(self, tray, w):
        for p, (what, _) in tray.items():
            if what.endswith(', turned'): self.known[p] = what[:-8]
            elif what.startswith('empty'): self.known.pop(p, None)
        m = re.search(r'A draught: row (\d+), card (\d+) and row (\d+), card (\d+) change', w)
        if m: a, b = (int(m[1]), int(m[2])), (int(m[3]), int(m[4])); self.known.pop(a, None); self.known.pop(b, None)
    def twin(self, what, but): return next((p for p, w in self.known.items() if w == what and p != but), None)
    def pair(self, free):
        for p, w in self.known.items():
            q = self.twin(w, p)
            if q and p in free and q in free: return p, q
    def new(self, free, k): u = [p for p in free if p not in self.known] or free; return u[k * 7 % len(u)]

def turn(head, s=60):
    """Waits until this phone may turn a cloth, or the game is over (then None)."""
    end = time.time() + s; w = ''
    while time.time() < end:
        t, w = look(); head.see(t, w)
        if over(w) or t and not hidden(t): return None
        if any(m in w for m in MINE) and not sum(v[0].endswith(', turned') for v in t.values()) == 2: return t
        time.sleep(.3)
    shot('t-FAIL-turn'); raise AssertionError(f'it does not become my turn: {w[:600]}')
def unfold(head, p, name=None):
    """Touches one cloth and waits until it lies open; gives what is on it."""
    for again in range(2):
        t, w = look(); before = said(w); touch(t[p][1]); end = time.time() + 8
        if name: shot(name)
        while time.time() < end:
            t, w = look(); head.see(t, w)
            if t[p][0] != 'hidden': return head.known.get(p) or t[p][0]
            if said(w) != before and said(w): return None # opened and folded back between two looks; after the third miss a draught is told instead
            time.sleep(.2)
        print('a touch was not taken:', p, w[:300], flush=True); shot('t-lost')
    raise AssertionError(f'{p} was touched twice and stays folded')
def go(head, k, name=None):
    """One turn of this person, two cloths; the third touch while two that differ lie open must do nothing."""
    t = turn(head)
    if t is None: return None
    free = hidden(t); two = head.pair(free); a = two[0] if two else head.new(free, k)
    if any(v[0].endswith(', turned') for v in t.values()): a = next(p for p, v in t.items() if v[0].endswith(', turned')); what = t[a][0][:-8]
    else: what = unfold(head, a, name)
    if name: shot(name + '-one')
    free = [p for p in free if p != a]; b = head.twin(what, a)
    if b not in free: b = head.new(free, k + 1)
    second = unfold(head, b); t, w = look(); head.see(t, w)
    if name: shot(name + '-two')
    same = what is not None and what == second or t.get(b, ('',))[0].startswith('empty') # found: it lies on a pile already
    if not same and len(free) > 2:
        c = next(p for p in free if p != b)
        lying = [v[0] for v in t.values() if v[0].endswith(', turned')]
        if len(lying) == 2 and lying[0] != lying[1]: # two alike are a pair on its way to the pile, and the same person goes on at once
            touch(t[c][1]); touch(t[c][1]); t, w = look()
            open_ = sum(v[0].endswith(', turned') for v in t.values()) # one alone: the two were folded back before the touch came, and it began the next turn; and empty: the app had its whole turn between two looks and found this cloth's twin
            assert t[c][0] == 'hidden' or open_ == 1 or t[c][0].startswith('empty'), f'a third cloth was turned while two lay open: {t[c]} {w[:300]}'
    return same

def play():
    """A whole game against the app, with the app left, ended and turned in the middle of it."""
    tile(); shot('t-new'); tap('Play against the app'); see('Start the game'); shot('t-seats'); down('Draught'); time.sleep(1); shot('t-lobby')
    down('do not see your hints'); shot('t-lobby-hints'); start_game()
    for i in range(7): shot(f't-open-{i}') # the cloth of the opening, then the deal
    head = Head(); turn(head); hints(True); pairs = tries = 0
    for k in range(70):
        got = go(head, k, f't-go-{k}' if k in (0, 1, 2, 5) else None)
        if got is None: break
        tries += 1; pairs += got
        if got and pairs in (1, 2, 4): shot(f't-pair-{pairs}')
        if k in (3, 6, 10, 14): time.sleep(.2); shot(f't-middle-{k}')
        if k == 2: sh('input keyevent 3'); time.sleep(3); front(A); assert turn(head); shot('t-back') # left and opened again
        if k == 4: # ended by Android and started anew: the same tray
            turn(head); before = {p: v[0] for p, v in look()[0].items() if v[0].startswith('empty')}; sh(f'am force-stop {A}'); time.sleep(1.5); home(A); page(A); see('Against the app', 30); time.sleep(.6); shot('t-waits') # the list comes from the service: until then only the games stand there
            tap('Against the app'); time.sleep(3)
            assert turn(head); after = {p: v[0] for p, v in look()[0].items() if v[0].startswith('empty')}; assert set(before) <= set(after), f'another tray after the start: {before} {after}'; shot('t-anew')
        if k == 3: # turned to its side and back: every cloth keeps its place on the glass
            if turn(head) is None: break
            sh('settings put system user_rotation 1'); time.sleep(3); shot('t-side'); small = min(min(b[2] - b[0], b[3] - b[1]) for _, b in look()[0].values()) / (int(re.findall(r'\d+', sh('wm density'))[-1]) / 160); assert small >= 43, f'lying down a cloth is only {small:.0f} dp'; go(Head(), k); time.sleep(.5); shot('t-side-go'); sh('settings put system user_rotation 0'); time.sleep(3); head = Head()
    for i in range(8): shot(f't-end-{i}') # the last pair, the band
    time.sleep(3); s = ' | '.join(words()); shot('t-end'); print(f'{tries} tries, {pairs} pairs of mine;', s[:700]); assert 'Play again' in s and (' won' in s or 'draw' in s) and 'pairs' in s, s
    tap('Play again'); see('Start the game', 20); time.sleep(1); shot('t-next'); leave()

def alone():
    """The whole tray alone; the tries are kept as the own best and stand there in the next game."""
    tile(); tap('Play alone'); time.sleep(1.5); start_game(); time.sleep(4); head = Head(); tries = 0
    for k in range(90):
        if go(head, k) is None: break
        tries += 1
        if k == 8: shot('t-alone')
    time.sleep(4); s = ' | '.join(words()); shot('t-alone-end'); print(tries, 'tries;', s[:500]); assert 'All pairs found' in s and 'Your best so far' in s, s
    n = int(re.search(r'(\d+) tries', s)[1]); tap('Play again'); time.sleep(1.5); start_game(); time.sleep(5); s = ' | '.join(words()); shot('t-alone-best'); assert f'Your best: {n} tries' in s, s; leave()

def lies(c, s=12):
    """What lies open at this place on the phone in front, once the app is back on its line and knows."""
    end = time.time() + s
    while True:
        what = look()[0].get(c, ('no tray',))[0]
        if what.endswith(', turned') or time.time() > end: return what
        time.sleep(.4)
def pair():
    """Two people: what one unfolds lies open on the other's phone too; one leaves in the middle and the other has won."""
    invite('Twofold'); time.sleep(4); shot('t-pair-start'); heads = {A: Head(), B: Head()}
    for k in range(3): # not longer: the tray must not be empty when one leaves
        for p, o, n in ((A, B, 'a'), (B, A, 'b')):
            front(p); t = turn(heads[p]); assert t
            c = heads[p].new(hidden(t), k); what = unfold(heads[p], c); front(o); there = lies(c); shot(f't-pair-{k}{n}'); assert there == f'{what}, turned', f'{c} is {what} here and {there} there'
            heads[o].see(*look()); front(p); go(heads[p], k)
            for _ in range(6): # a pair gives another turn: play until it is the other's
                time.sleep(2.5); t, w = look()
                if not any(m in w for m in MINE): break
                if go(heads[p], k) is None: break
    front(A); time.sleep(2); a = {p: v[0].split(' are with')[0] for p, v in look()[0].items() if v[0].startswith('empty')}; front(B); time.sleep(2); b = {p: v[0].split(' are with')[0] for p, v in look()[0].items() if v[0].startswith('empty')}; assert a == b, f'two different trays: {a} {b}'
    tap('More', exact=True); tap('Resign'); time.sleep(1.5); shot('t-pair-resign'); tapif('Resign', exact=True); time.sleep(2)
    front(A); see('You won', 20); time.sleep(4); shot('t-pair-won'); print(words()[:16])

def call():
    """Twofold out of a video call: the tray stands under the two faces, and cloths are turned on both phones."""
    from proofs import aside, _pinned # the small window of the other phone lies over the tray: pushed aside with a finger
    CALL[:] = [_pinned]
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    home(A); tap('Contact', exact=True); time.sleep(1.5); see('Video call')
    if e2e.OWN: front(B); time.sleep(3); front(A) # it hears the call only a few seconds after it was in front
    e2e.dial('Video call'); time.sleep(5); sh('cmd statusbar expand-notifications'); time.sleep(1.5); answer(); time.sleep(6)
    callpage(A); press('More'); time.sleep(1); tap('Play a game together'); time.sleep(1); shot('t-call-choice'); tap('Twofold'); time.sleep(4)
    home(B); time.sleep(1); shot('t-call-asked'); e2e.maybe('Join', 8); time.sleep(4); e2e.maybe('Back to this call', 3); front(A); time.sleep(2); now_start(); front(B); time.sleep(1); see('Tray with', 30); shot('t-call-start') # who has the table open already is not asked to join; two accounts on one phone: Android puts one of the two calls on hold
    try:
        done = 0
        for k in range(12):
            p = (A, B)[k % 2]; front(p); time.sleep(1); aside(); t, w = look()
            if any(m in w for m in MINE): go(Head(), k, f't-call-{k}'); done += 1; time.sleep(3)
            if done >= 4: break
        assert done >= 2, 'no cloth was turned in the call'
        faces = [w for w in words() if 'in the call' in w]; print('at the table:', faces); assert len(faces) >= 2, 'a face is missing'
    finally:
        CALL.clear()
        for n in range(3): # both calls are on this one phone: Android lets only one of them run
            front(A); time.sleep(1); aside()
            if e2e.maybe('Back to this call', 2): time.sleep(3); aside()
            if not tapif('End the call'): callpage(A); aside(); press('End')
            time.sleep(4)
            if not e2e.find('Mute') and not e2e.find('End the call'): break
