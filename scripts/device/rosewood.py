"""Rosewood on the emulator, by touch only: STEPS="e2e:connect rosewood:play,pair,call" python run.py.
The striker is pulled back like a sling and let go, or a coin is chosen under "Aim at" and a strength is touched."""
import time
import e2e, emu
from emu import sh, see, tap, tapif, shot, words, find, nodes
from e2e import A, B, home, front, down, press, answer, callpage
from games import play as page, start_game, invite, hints, side, alone_again
from proofs import aside # the small window of the other phone lies over the board: pushed aside with a finger

def look():
    """One look at the screen: where my striker stands (None: it is not my turn), what a screen reader says of the board, and every word."""
    n = nodes()
    striker = next((x[3] for x in n if (x[2] or '').startswith('Your striker')), None)
    board = next((x for x in n if (x[2] or '').startswith('The board of Rosewood')), None)
    return striker, board and board[2], ' | '.join(x[0] for x in n if x[0]), board and board[3]
def over(w): return 'Play again' in w or 'another round' in w
def turn(s=60):
    """Waits until this phone may shoot or the game is over."""
    end = time.time() + s
    while time.time() < end:
        k, _, w, _ = look()
        if over(w): return None
        if k: return k
        time.sleep(.4)
    shot('r-FAIL-turn'); raise AssertionError(f'it does not become my turn: {w[:600]}')
def touch(kind, x, y): return f'input motionevent {kind} {int(x)} {int(y)}'
def pull(k, across, back, held=None, slide=0, let=True):
    """Takes the striker, slides it along its line, pulls it back and lets go. [held]: a picture while the thread is drawn. In parts of the board's width."""
    w = look()[3]; w = w[2] - w[0]
    x, y = (k[0] + k[2]) / 2, (k[1] + k[3]) / 2; c = [touch('DOWN', x, y)]
    if slide: c += [touch('MOVE', x + slide * w * n / 4, y) for n in range(1, 5)]; x += slide * w
    c += [touch('MOVE', x + across * w * n / 5, y + back * w * n / 5) for n in range(1, 6)]
    sh('; '.join(c), t=90)
    if held:
        time.sleep(.6); shot(held); said = words()
        if not any('Let go to shoot' in s for s in said): sh(touch('UP', x, y)); shot('r-FAIL-hand'); raise AssertionError(f'the striker is not in the hand: {said[:30]}')
    if let: sh(touch('UP', x + across * w, y + back * w))
def gone(before, s=12):
    """The proof that a shot was taken: the striker leaves the line, or the board is another one."""
    end = time.time() + s
    while time.time() < end:
        k, b, w, _ = look()
        if not k or b != before or over(w): return True
        time.sleep(.2)
    return False
def aim(strength='Firm'):
    """With the keys. False: no coin can be reached from where the striker stands."""
    n = find('Aim at', exact=True)
    if not n or not n[5]: return False
    tap('Aim at', exact=True); time.sleep(.5)
    if not find(strength, exact=True): return False
    tap(strength, exact=True); return True
def shoot(n, held=None):
    """One shot of this person, with the thread or with the keys, and the proof that it was taken."""
    k = turn()
    if not k: return False
    before = look()[1]
    if n % 3 == 0 or not aim('Hard' if n % 2 else 'Firm'): pull(k, (-.06, .03, .1)[n % 3], .22, held)
    if not gone(before):
        shot(f'r-lost-{n}'); print('a shot was not taken:', n, words()[:20], flush=True); k = turn(); pull(k, 0, .2); assert gone(before), 'two shots were not taken'
    return True

def waiting(p):
    """From anywhere back to the table that waits: it stands above the games."""
    home(p); page(p); time.sleep(1); shot('r-waits')
    b = next(x[3] for x in nodes() if 'Rosewood' in x[1] + x[2]); sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(3)

def play():
    """A whole game against the app, with the app left, ended, turned and offline in the middle of it."""
    page(A); down('Rosewood'); time.sleep(.5); shot('r-page'); tap('Rosewood', exact=True); time.sleep(1.5); shot('r-new'); tap('Play against the app'); see('Powder'); time.sleep(1); shot('r-lobby')
    down('do not see your hints'); start_game()
    for i in range(8): shot(f'r-open-{i}') # the cloth, the coins rolling into the rose
    k = turn(); time.sleep(1); shot('r-start')
    pull(k, 0, .25, 'r-pulled', let=False); w = look()[3]; mid = (k[0] + k[2]) / 2, (k[1] + k[3]) / 2
    sh(touch('MOVE', mid[0], mid[1] + 4) + '; ' + touch('UP', mid[0], mid[1] + 4)); time.sleep(1.5); assert look()[0], 'pulled back to the start it was shot all the same'; shot('r-taken-back')
    before = look()[1]; pull(k, -.02, .3, 'r-first'); [shot(f'r-first-{i}') for i in range(8)]; assert gone(before)
    n = 1; hinted = powdered = aimed = False; began = time.time()
    while n < 70:
        assert time.time() - began < 1200, f'no end after {n} shots'
        k = turn()
        if not k: break
        if not hinted: hints(True); hinted = True; pull(turn(), -.12, .2, 'r-hints', slide=.12); n += 1; time.sleep(1); continue
        if n >= 3 and not aimed and (find('Aim at', exact=True) or [False] * 6)[5]: aimed = True; tap('Aim at', exact=True); time.sleep(.8); shot('r-aim-at'); tapif('Right', exact=True); time.sleep(.5); shot('r-aim-next'); tap('Hard', exact=True); [shot(f'r-hard-{i}') for i in range(5)]; n += 1; continue
        if n >= 5 and not powdered:
            k = turn() # the thread is pulled from where the striker stands now
            if not k: break
            powdered = True; tap('Powder', exact=True); time.sleep(.6); shot('r-powder'); before = look()[1]; pull(k, .04, .2); [shot(f'r-powder-{i}') for i in range(7)]; assert gone(before); n += 1; continue
        if n == 7: # left and opened again
            sh('input keyevent 3'); time.sleep(3); front(A); assert turn(); shot('r-back')
        if n == 9: # ended by Android and started anew: the same board
            before = look()[1]; sh(f'am force-stop {A}'); time.sleep(1.5); waiting(A)
            assert turn(); after = look()[1]; assert before == after, f'another board after the start: {before} {after}'; shot('r-anew')
        if n == 11: # turned to its side and back
            sh('settings put system user_rotation 1'); time.sleep(3); shot('r-side'); assert shoot(n); time.sleep(1); shot('r-side-shot'); sh('settings put system user_rotation 0'); time.sleep(3); n += 1; continue
        if n == 13: # no connection: nothing can be shot, and nothing is lost
            before = look()[1]; sh('svc wifi disable; svc data disable'); see('Offline', 60); shot('r-offline'); pull(k, 0, .2); time.sleep(2); assert look()[1] == before
            sh('svc wifi enable; svc data enable'); end = time.time() + 60
            while find('Offline') and time.time() < end: time.sleep(1)
            time.sleep(1)
        if not shoot(n): break
        if n in (2, 6, 10, 16, 22): time.sleep(.8); shot(f'r-middle-{n}')
        n += 1
    for i in range(8): shot(f'r-end-{i}') # the last coin, the lamp, the words
    time.sleep(3); s = ' | '.join(words()); shot('r-end'); print(n, 'shots,', s[:700]); assert 'Play again' in s and (' won' in s or 'draw' in s), s
    tap('Play again'); see('Start the game', 20); time.sleep(1); shot('r-next')

def pair():
    """Two people: where one aims is seen on the other's phone, each shot ends the same on both, one leaves and the other has won."""
    invite('Rosewood'); time.sleep(4); shot('r-pair-start')
    for n in range(4):
        for p in (A, B):
            front(p); end = time.time() + 9 # the other's shot may still be running here
            while time.time() < end:
                if look()[0]: shoot(3 * n + 1); time.sleep(1); break
                time.sleep(.5)
    time.sleep(6); front(A); time.sleep(2); a = look()[1]; front(B); time.sleep(2); b = look()[1]
    count = lambda s: (s.count('ale coin '), s.count('ark coin '))
    assert count(a) == count(b), f'the two phones show different boards: {a} {b}'
    side(); time.sleep(3); shot('r-side-by-side') # both at one table, on one wide screen
    for p in (A, B, A, B): # only the half that was touched last is read: the one whose turn it is
        front(p); time.sleep(1.5); k = look()[0]
        if k: break
    assert k, 'nobody can shoot, side by side'; pull(k, -.1, .2, 'r-aim-seen'); [shot(f'r-seen-{i}') for i in range(5)]
    alone_again(); waiting(B); tap('More', exact=True); tap('Resign'); time.sleep(1.5); shot('r-pair-resign'); tapif('Resign', exact=True); time.sleep(2)
    front(A); see('You won', 20); time.sleep(3); shot('r-pair-won'); print(words()[:16])

def call():
    """Rosewood out of a video call: the board keeps its size under the two faces, and is shot at on both phones."""
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    home(A); tap('Contact', exact=True); time.sleep(1.5); see('Video call')
    if e2e.OWN: front(B); time.sleep(3); front(A) # it hears the call only a few seconds after it was in front
    tap('Video call'); time.sleep(5); sh('cmd statusbar expand-notifications'); time.sleep(1.5); answer(); time.sleep(6)
    callpage(A); press('More'); time.sleep(1); tap('Play a game together'); time.sleep(1); shot('r-call-choice'); tap('Rosewood'); time.sleep(4)
    front(B); time.sleep(2); e2e.maybe('Join', 8); time.sleep(4); e2e.maybe('Back to this call', 3); see('The board of Rosewood', 20); time.sleep(3); shot('r-call-start') # who has the table open already is not asked to join; two accounts on one phone: Android puts one of the two calls on hold
    try:
        done = 0
        for n in range(10):
            p = (A, B)[n % 2]; front(p); time.sleep(1); aside(); end = time.time() + 9
            while time.time() < end and not look()[0]: time.sleep(.5) # the other's shot may still be running here
            if look()[0]: assert shoot(3 * n), 'no shot in the call'; done += 1; time.sleep(.6); shot(f'r-call-{n}')
            if done >= 5: break
        assert done >= 2, 'no shot in the call'
        faces = [w for w in words() if 'in the call' in w]; print('at the table:', faces); assert len(faces) >= 2, 'a face is missing'
    finally:
        for n in range(3): # both calls are on this one phone: Android lets only one of them run
            front(A); time.sleep(1); aside()
            if e2e.maybe('Back to this call', 2): time.sleep(3); aside()
            if tapif('End the call'): break
            try: callpage(A); aside(); press('End'); break
            except AssertionError:
                if n == 2: raise
        time.sleep(3)
