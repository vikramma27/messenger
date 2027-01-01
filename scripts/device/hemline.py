"""Hemline on the emulator, by touch only: STEPS="e2e:connect hemline:play,pair,call" python run.py.
The cloth is read as a screen reader reads it: "Row 2, patch 3: top open, right sewn, bottom open, left sewn"."""
import re, time
import emu
from emu import sh, see, tap, tapif, shot, words, find, nodes
from e2e import A, B, home, front, down, press, answer, callpage, dial
from games import play as page, start_game, hints, now_start
from proofs import _pinned, aside

SIDES = ('top', 'right', 'bottom', 'left')
def look():
    """One look at the screen: the patches with their places and open sides, and every word on it."""
    n = nodes(); patches = {}
    for x in n:
        m = re.match(r'Row (\d+), patch (\d+): (.*)', x[2] or '')
        if m: patches[int(m[1]), int(m[2])] = (x[3], {s for s in SIDES if f'{s} open' in m[3]}, m[3])
    return patches, ' | '.join(x[0] for x in n if x[0]).replace('\xa0', ' ')
def beside(at, side): r, c = at; return {'top': (r - 1, c), 'bottom': (r + 1, c), 'left': (r, c - 1), 'right': (r, c + 1)}[side]
def hidden(patches, at, side):
    """Does the small window of the other call lie over the middle of this line? Both phones of the try-out are one."""
    m = small and re.search(r'mBounds=Rect\((\d+), (\d+) - (\d+), (\d+)\)', small)
    if not m: return False
    l, t, r, b = map(int, m.groups()); x, y = middle(patches[at][0], side)
    return l - 30 < x < r + 30 and t - 30 < y < b + 30
small = ''
def middle(b, side): l, t, r, b = b; return {'top': ((l + r) // 2, t), 'bottom': ((l + r) // 2, b), 'left': (l, (t + b) // 2), 'right': (r, (t + b) // 2)}[side]
def choose(patches, k):
    """Closes what can be closed, else gives nothing away, else opens whatever is left."""
    free = [(at, s) for at, (_, open_, _) in sorted(patches.items()) for s in SIDES if s in open_ and not hidden(patches, at, s)]
    closing = [f for f in free if len(patches[f[0]][1]) == 1]
    safe = [f for f in free if all(len(patches[p][1]) > 2 for p in (f[0], beside(*f)) if p in patches)]
    from_ = closing or safe or free
    return from_[k * 7 % len(from_)] if from_ else None
def sew(patches, at, side, drawn=False):
    """Touches between the two pins, or draws from one to the other."""
    l, t, r, b = patches[at][0]
    x1, y1, x2, y2 = {'top': (l, t, r, t), 'bottom': (l, b, r, b), 'left': (l, t, l, b), 'right': (r, t, r, b)}[side]
    sh(f'input swipe {x1} {y1} {x2} {y2} 350' if drawn else f'input tap {(x1 + x2) // 2} {(y1 + y2) // 2}')
def mine(s):
    """The words below the cloth, or the seat: in a call the keys are small, and while the call is on hold the seats are covered."""
    return any(x in s for x in ('Your turn', 'Sew another line', 'Touch between two pins')) or any(w.startswith('You, ') and 'playing now' in w for w in s.split(' | '))
def turn(s=40):
    """Waits until this phone may sew or the game is over; gives the cloth then, or None."""
    end = time.time() + s
    while time.time() < end:
        p, w = look()
        if 'Play again' in w or 'another round' in w or p and not any(o for _, o, _ in p.values()): return None, w # nothing to read yet: the cloth is still unrolled
        if mine(w): return p, w
        time.sleep(.5)
    shot('h-FAIL-turn'); raise AssertionError(f'it does not become my turn: {w[:600]}')
def line(k, drawn=False):
    """One line of this person, and the proof that it lies there."""
    p, w = turn()
    if p is None: return None
    at, side = choose(p, k)
    for again in range(2):
        sew(p, at, side, drawn); end = time.time() + 8
        while time.time() < end:
            q, w = look()
            if not q or at not in q or side not in q[at][1]: return at, side
            time.sleep(.3)
        print('a touch was not taken:', at, side, w[:300], flush=True); shot(f'h-lost-{k}')
        p, w = look()
    raise AssertionError(f'the line {side} of {at} was touched twice and is not there')

def name(times=6):
    """Scrolls until the name of the game stands free on the screen. A waiting table says more: "Hemline · Against the app"."""
    for _ in range(times):
        if any(x[0] == 'Hemline' and x[3][3] < emu.high() * .84 for x in nodes()): return
        emu.swipe(540, 1600, 540, 900, 300); time.sleep(.8)
    see('Hemline', 2, True)
def pick():
    """The Play page of the first phone, down to Hemline."""
    page(A); name(); time.sleep(2.5); shot('h-page'); name() # its cloth unrolls once its row is seen
    tap('Hemline', exact=True)

def play():
    """A whole game against the app, with the app left, ended and turned in the middle of it."""
    pick(); time.sleep(1.5); shot('h-new'); tap('Play against the app'); see('Gold thread'); time.sleep(1); shot('h-lobby')
    down('do not see your hints'); shot('h-lobby-hints'); start_game()
    for i in range(6): shot(f'h-open-{i}') # the cloth of the opening, the pins falling
    turn(); hints(True); lost = 0
    for k in range(80):
        done = line(k, drawn=k % 4 == 3)
        if done is None: break
        if k in (0, 1, 2): shot(f'h-line-{k}')
        if k in (6, 12, 18, 24, 30): time.sleep(.2); shot(f'h-middle-{k}')
        if k == 5: # left and opened again
            sh('input keyevent 3'); time.sleep(3); front(A); p, _ = turn(); assert p; shot('h-back')
        if k == 9: # ended by Android and started anew: the same cloth
            before = {a: o for a, (_, o, _) in turn()[0].items()}; sh(f'am force-stop {A}'); time.sleep(1.5); home(A); page(A); time.sleep(1); shot('h-waits')
            b = next(n[3] for n in nodes() if 'Hemline' in n[1] + n[2]); sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(3) # the waiting table stands above the games
            after = {a: o for a, (_, o, _) in turn()[0].items()}; assert before == after, f'another cloth after the start: {before} {after}'; shot('h-anew')
        if k == 13: # turned to its side and back
            sh('settings put system user_rotation 1'); time.sleep(3); shot('h-side'); assert line(k) is not None; time.sleep(1); shot('h-side-line'); sh('settings put system user_rotation 0'); time.sleep(3)
    for i in range(8): shot(f'h-end-{i}') # the last patches, the hoop that opens, the words
    time.sleep(3); s = ' | '.join(words()); shot('h-end'); print(k, 'lines,', s[:700]); assert 'Play again' in s and (' won' in s or 'draw' in s), s
    tap('Play again'); see('Start the game', 20); time.sleep(1); shot('h-next')

def pair():
    """Two people: each line of one is there on the other's phone; one leaves in the middle and the other has won."""
    pick(); time.sleep(1); tap('Contact', exact=True); time.sleep(2); shot('h-pair-lobby')
    home(B); tap('Local User', exact=True); time.sleep(2); shot('h-pair-invite'); tap('Join', exact=True); see('Waiting for the host', 30); shot('h-pair-joined')
    front(A); start_game(); time.sleep(3); shot('h-pair-start')
    for k in range(9):
        for p, n in ((A, 'a'), (B, 'b')):
            front(p); done = line(k, drawn=k % 2 == 1); assert done; shot(f'h-pair-{k}{n}')
    a = {at: o for at, (_, o, _) in look()[0].items()}; front(A); time.sleep(2); assert a == {at: o for at, (_, o, _) in look()[0].items()}, 'the two phones show different cloths'
    front(B); tap('More', exact=True); tap('Resign'); time.sleep(1.5); shot('h-pair-resign'); tapif('Resign', exact=True); time.sleep(2)
    front(A); see('You won', 20); time.sleep(3); shot('h-pair-won'); print(words()[:16])

def call():
    """Hemline out of a video call: the cloth keeps its size under the two faces, and lines are sewn on both phones."""
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    home(B) # away from the chat: an older invitation there has a "Join" of its own
    home(A); tap('Contact', exact=True); time.sleep(1.5); dial('Video call'); time.sleep(5); sh('cmd statusbar expand-notifications'); time.sleep(1.5); answer(); time.sleep(6)
    callpage(A); press('More'); time.sleep(1); tap('Play a game together'); time.sleep(1); see('Hemline', 5, True); shot('h-call-choice'); tap('Hemline', exact=True); time.sleep(4)
    front(B); time.sleep(1.5); see('Join', 30, True); tap('Join', exact=True); time.sleep(4); front(A); time.sleep(2); now_start(); front(B); time.sleep(1); see('Hemline: a cloth', 45); time.sleep(3); shot('h-call-start')
    global small
    try:
        for k in range(3):
            for p, n in ((A, 'a'), (B, 'b')): front(p); time.sleep(1.5); small = ' '.join(_pinned()); assert line(k, drawn=k == 1), 'no line in the call'; time.sleep(.6); shot(f'h-call-{k}{n}')
        front(A); time.sleep(1.5); faces = [w for w in words() if 'in the call' in w]; print('at the table:', faces); assert len(faces) >= 2, 'a face is missing' # on the other end the call is on hold, and that covers the faces
    finally:
        small = ''; front(A); time.sleep(1); aside()
        if not tapif('End the call'): callpage(A); press('End')
        time.sleep(3)
