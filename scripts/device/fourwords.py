"""Hushword for two, four words one after the other, on the emulator, by touch only: STEPS="e2e:connect fourwords:bot,alone,pair,three,line,one,call,touches" python run.py.
The board is read as a screen reader reads it: the loom tells the rows of the word everybody is looking for, the four small cloths the way through the game. A player
here knows the everyday words of the game and never guesses one that the rows rule out, like somebody who is good at it."""
import os, re, time
import emu
from emu import sh, see, tap, tapif, shot, words, nodes, find
from e2e import A, B, home, front, maybe, down, press, ring, callpage
from games import play as page, start_game, at, keys, side, alone_again
import games
from proofs import _pinned, _small, aside

LIST = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'cloud', 'src', 'games', 'wordlist.ts'), encoding='utf-8').read()
def cut(name): s = ''.join(re.findall(r'[a-z]+', re.search(name + r'\s*(?::[^=]*)?=(.*?);', LIST, re.S)[1])); return [s[i:i + 5] for i in range(0, len(s), 5)]
EVERYDAY = cut('ANSWERS')
SAYS = {'right place': 'g', 'in the word, other place': 'y', 'not in the word': '-'}

def marks(w, answer):
    m = ['-'] * 5; left = {}
    for i in range(5):
        if w[i] == answer[i]: m[i] = 'g'
        else: left[answer[i]] = left.get(answer[i], 0) + 1
    for i in range(5):
        if m[i] != 'g' and left.get(w[i], 0): m[i] = 'y'; left[w[i]] -= 1
    return ''.join(m)
def look(n=None):
    """The loom, the four cloths with their places on the glass, and all words of the screen ([n]: as it was read already)."""
    n = n or nodes(); loom = next((x[2] for x in n if ' on the loom. ' in (x[2] or '') or (x[2] or '').startswith('Your cloth: ')), ''); cloths = {}
    for x in n:
        m = re.match(r'Word (\d): (.*)', x[2] or '', re.S)
        if m: cloths[int(m[1])] = (m[2], x[3])
    return loom, cloths, ' | '.join(x[0] for x in n if x[0])
def rows(loom):
    out = []
    for r in re.findall(r'Row \d+: (.*?)\. (?=Row|\d of|Found|Closed|\d+ of)', loom):
        lamp = re.search(r'lamp: ([A-Z]) at place (\d)', r)
        if lamp: out.append((None, int(lamp[2]) - 1, lamp[1].lower())); continue
        g = re.findall(r'\b([A-Z]) (right place|in the word, other place|not in the word)', r); out.append((''.join(x[0] for x in g).lower(), ''.join(SAYS[x[1]] for x in g), r.split(',')[0]))
    return out
def fits(loom):
    rs = rows(loom); return [w for w in EVERYDAY if all(w[r[1]] == r[2] if r[0] is None else marks(r[0], w) == r[1] for r in rs)]
def state(c): return 'found' if 'found by' in c else 'closed' if 'closed, it was' in c else 'coming' if 'still to come' in c else 'open'
ORDER = {'coming': 0, 'open': 1, 'closed': 2, 'found': 2}
def over(w):
    """The end is there, or it is being told: then one sentence says all of it, and the buttons come a moment later."""
    return 'Play again' in w or 'another round' in w or bool(re.search(r' won\. .*points?\.', w))
def stop():
    """Gives up, in both touches; a touch the virtual phone swallowed is written down and sent once more."""
    for n in range(3):
        tap('Stop looking for the words'); time.sleep(.6); tap('Stop', exact=True); time.sleep(2)
        if not find('Stop looking for the words'): return
        print('touch not delivered: Stop', flush=True)
    raise AssertionError('Stop: touched three times, without effect')
def take(n): loom, c, w = look(); touch(c[n][1]); time.sleep(.6)
def touch(b): sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}')
def hand(loom): m = re.match(r'Word (\d)', loom); return int(m[1]) if m else 0
def typing(loom): t = re.search(r'(?:You are|Row \d+,) typing: (.*?)\.', loom); return '' if not t or t[1] == 'nothing yet' else t[1].replace(' ', '').lower()
KEYS = {} # where the keys stood when the last word was typed
def letters_away(n): b = KEYS['Delete the last letter']; sh('; '.join([f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'] * n)); time.sleep(.3)
def write(w, before=None):
    """Letters in one go on the phone, as quick as a person types. What stood there goes first. False: the word was done meanwhile."""
    n = nodes(); KEYS.clear(); KEYS.update({(x[2] or x[1]).split(',')[0]: x[3] for x in n if x[2]}); loom = look(n)[0]
    if 'Send the guess' not in KEYS or before and hand(loom) != hand(before): return False
    if typing(loom): letters_away(len(typing(loom)))
    sh('; '.join(f'input tap {(KEYS[c][0] + KEYS[c][2]) // 2} {(KEYS[c][1] + KEYS[c][3]) // 2}' for c in w.upper())); time.sleep(.4)
    return mended(w, hand(before or ''))
def mended(w, was=0):
    """
    The word as it stands, and what is missing in it touched once more. The virtual phone does not hand every touch to the app: 9 of 660 in a count of
    their own, and the app counted all that reached its window. So each such touch is written down and sent again; one that has no effect twice is a fault.
    """
    failed = {}; last = None
    while True:
        n = nodes(); loom = look(n)[0]; have = typing(loom)
        if not any((x[2] or '').startswith('Send the guess') for x in n) or was and hand(loom) != was: return False # somebody else was quicker: the letters went with the word
        if ' is typing' not in loom and ('Found by' in loom or 'Closed.' in loom): return False
        if have == w: return True
        same = next((i for i in range(len(w)) if i >= len(have) or have[i] != w[i]), len(w)); key = w[same].upper() if len(have) == same else 'Delete the last letter'
        if last is None: print(f'touch not delivered: {w} was typed, and there is {have!r}', flush=True); shot('touch-letters'); failed[w[same:same + 1].upper(), have[:same]] = 1
        elif last[1] == have: print(f'touch not delivered: {last[0]}, there is still {have!r}', flush=True); failed[last] = failed.get(last, 0) + 1
        assert all(x < 2 for x in failed.values()), f'touched twice, without effect: {failed}'
        last = key, have; at(KEYS[key]); time.sleep(.5)
def go(): at(KEYS['Send the guess'])
def send():
    """The guess leaves the row; when it stays, the touch is sent once more."""
    w = typing(look()[0]); go(); time.sleep(.6)
    if len(w) == 5 and any('here already' in x for x in words()): print('somebody was quicker with', w, flush=True); letters_away(5); return
    if len(w) == 5 and typing(look()[0]) == w: print('touch not delivered: Send the guess', flush=True); go(); time.sleep(.6); assert typing(look()[0]) != w, 'Send the guess: touched twice, without effect'
def choose(p, k=0, seen=None):
    """The word that is looked for, and what this person guesses. None: a word is done and the next has not begun, or all of it is over."""
    loom, c, w = seen or look()
    if not c and not over(w): time.sleep(2); loom, c, w = look() # the loom has stepped back, and the end is not there yet
    if over(w): return None
    assert c, f'no board: {w[:400]}'
    free = [n for n in c if state(c[n][0]) == 'open']
    if not free: return None
    assert len(free) == 1, f"one word after the other: {c}"; n = free[0]
    if hand(loom) != n: touch(c[n][1]); time.sleep(.6); loom = look()[0]
    f = fits(loom); assert f, f'no word fits any more: {loom}'
    return n, f[(k * 7919 + len(f) // 2) % len(f)], loom

def others(seconds, name):
    """Waits until somebody else is seen typing, with a picture of it: the cloth where they are, or None if it never shows."""
    end = time.time() + seconds
    while time.time() < end:
        c = look()[1]; n = [k for k in c if 'is typing' in c[k][0]]
        if n: shot(name); return n
    return None
def again(p):
    """The table that waits, opened from the Play page."""
    page(p); time.sleep(1); touch(next(x[3] for x in nodes() if 'Hushword' in (x[1] or '') + (x[2] or ''))); time.sleep(3); see('Word 1: ', 20)
def clear():
    """No table of an earlier step waits any more, on neither phone: on the page Play it has the same name as the game itself."""
    for p in (A, B):
        for _ in range(4):
            page(p); [(emu.swipe(540, 700, 540, 1700, 200), time.sleep(.5)) for _ in range(2)]; n = nodes()
            foot = min((x[3][1] for x in n if (x[1] or '').lower().startswith('start a game')), default=10 ** 6)
            t = next((x for x in n if (x[1] or '').startswith('Hushword') and x[3][1] < foot), None)
            if not t: break
            touch(t[3]); time.sleep(3); tap('More', exact=True); time.sleep(.8)
            what = next((x for x in ('Resign', 'Leave table', 'Remove game') if find(x, exact=True)), None); assert what, words(); tap(what, exact=True); time.sleep(1)
            if what != 'Remove game': tap(what.split()[0], exact=True)
            time.sleep(2.5); print('ended an older table:', what, flush=True)
def invite(kind, **more): clear(); games.invite(kind, **more)
def table(against):
    clear(); page(A); down('Hushword'); tap('Hushword', exact=True); time.sleep(1.2); tap(against); time.sleep(2)

def bot():
    """A whole game against the app: it types where one can see it, it finds things, and the end tells who found what."""
    table('Play against the app'); down('Four words in a row'); shot('f-lobby'); start_game()
    for i in range(6): shot(f'f-open-{i}')
    see('Word 1: ', 20); time.sleep(3); last = 0; back = False
    for k in range(60):
        loom, c, w = seen = look()
        if over(w): break
        last = max([last] + [x for x in c if state(c[x][0]) != 'coming'])
        if k == 1: shot('f-start'); assert others(120, 'f-typing'), 'nobody saw the computer type'; seen = None # it types for three seconds in every twenty
        got = choose(A, k, seen)
        if got is None: shot(f'f-between-{k}'); time.sleep(1); continue # everybody sees what the word brought; the next one comes by itself
        n, word, before = got
        if n == 2 and not back: # the word that is done, looked at once more; whoever types is back at the one that is looked for
            back = True; take(1); assert hand(look()[0]) == 1, look()[0]; shot('f-again'); write(word[:1]); assert hand(look()[0]) == 2, look()[0]; at(keys()['Delete the last letter'])
        if not write(word, before): continue
        go()
        if k in (0, 2, 4):
            for i in range(9): shot(f'f-reveal-{k}-{i}')
        time.sleep(2.6); loom, c, w = look()
        if k == 3: # left, ended by Android and opened again: the same rows, and the letters of the others come again
            tap('Back', exact=True); time.sleep(1); sh(f'am force-stop {A}'); time.sleep(1.5); again(A); after = look()[1]; assert all(ORDER[state(after[x][0])] >= ORDER[state(c[x][0])] for x in c), f'nothing goes back while the app is closed: {c} {after}'; shot('f-anew')
        if k == 5:
            sh('settings put system user_rotation 1'); time.sleep(3); shot('f-side'); assert len(look()[1]) == 4; sh('settings put system user_rotation 0'); time.sleep(3)
        if k in (6, 9): shot(f'f-middle-{k}')
    assert last == 4, f'the game ended with word {last}'
    for i in range(6): shot(f'f-end-{i}')
    see('Play again', 60); time.sleep(3); shot('f-end'); s = ' | '.join(words()); print(s[:900]); assert 'placed' in s, s
    tap('Play again'); see('Start the game', 20); time.sleep(1); assert find('Four words in a row'), words(); shot('f-next')

def alone():
    """A whole game alone: the same four words, the next one by itself, the lamp once for each word, one end for all four."""
    table('Play alone'); down('Four words in a row'); shot('f-alone-lobby'); start_game(); see('Word 1: ', 20); time.sleep(3); seen = []
    for k in range(40):
        loom, c, w = seen_now = look()
        if over(w): break
        got = choose(A, k, seen_now)
        if got is None: shot(f'f-alone-between-{k}'); time.sleep(1); continue
        n, word, before = got
        if n not in seen: seen.append(n); assert 'of 8 rows left' in loom, loom; shot(f'f-alone-word-{n}')
        if write(word, before): go(); time.sleep(3)
    assert seen == [1, 2, 3, 4], f'words that were played: {seen}'
    see('Play again', 60); time.sleep(3); shot('f-alone-end'); s = ' | '.join(words()); print(s[:900]); assert re.search('four (words )?found|No word found', s) and 'placed' in s, s

def together():
    """Both at one table, side by side on a wide screen: an app behind another one is asleep and tells nobody anything."""
    side(); front(B); see('Word 1: ', 20); time.sleep(3) # side by side: an app behind another one is asleep and tells nobody anything
    # B types: A sees, letter by letter, what it is and in which row, before anything is sent.
    write('cra'); shot('f-pair-typing'); front(A); time.sleep(1); loom, c, w = look(); assert c[1][0].endswith('Contact is typing') and 'Contact is typing: C R A.' in loom, loom; assert [state(c[n][0]) for n in (1, 2, 3, 4)] == ['open', 'coming', 'coming', 'coming'], c
    # Both type: two rows of letters, the first who sends takes the row, the other keeps their letters.
    write('light'); shot('f-pair-both'); send(); time.sleep(3.5); shot('f-pair-both-sent'); front(B); time.sleep(1.5); loom, c, w = look(); shot('f-pair-both-b'); assert typing(loom) == 'cra', loom; assert rows(loom)[0][0] == 'light', loom
    # What was tried there is refused for everybody.
    write('light'); go(); time.sleep(.8); see('tried LIGHT here already', 5); shot('f-pair-tried'); letters_away(5)

def pair():
    """Two people: letters are seen while they are typed, both work at once, both count the same, and the last word ends it for both."""
    invite('Hushword'); time.sleep(4); shot('f-pair-start')
    try: together()
    finally: alone_again() # the rest with the whole phone for each
    again(B); again(A); play_out('pair'); sums = []
    for p in (A, B):
        front(p); see('Play again' if p == A else 'another round', 30); time.sleep(3); shot(f'f-pair-end-{"a" if p == A else "b"}'); s = ' | '.join(words()); print(s[:900]); sums.append(standing(s))
    assert sums[0] == sums[1] and sums[0], f'both count the same: {sums}'
def standing(s):
    """The points at the end, as the page says them for all: 1. Contact, 37 points. 2. You, 30 points"""
    return sorted(int(x) for x in re.findall(r'\d+\. [^,|]+, (\d+) points?', s))
def play_out(step):
    """Both play, one after the other, until the last word is done."""
    done = False
    for k in range(60):
        for p, n in ((A, 'a'), (B, 'b')):
            front(p); seen = look()
            if over(seen[2]): done = True; break
            got = choose(p, k + (n == 'b') * 2, seen)
            if got is None: continue
            if not write(got[1], got[2]): continue
            go(); time.sleep(2.4)
            if k < 4: shot(f'f-{step}-{k}{n}')
        if done: break
    assert done, 'the game does not come to its end'

def strips():
    """More than two at the table: what each strip says, by name: the points, and the letters that are typed there."""
    out = {}
    for x in nodes():
        m = re.match(r'([^,|]+), [a-z ]+, (\d+) points?(?:, left|, stopped)?(?:, typing ([A-Z ]+))?$', x[2] or '')
        if m: out[m[1]] = (int(m[2]), (m[3] or '').replace(' ', '').lower())
    return out
def three():
    """Two people and a computer at one table: each sees the letters of both others, all three share eight rows, and all count the same at the end."""
    invite('Hushword', bots=1); time.sleep(4); shot('f-three-start')
    try: crowd()
    finally: alone_again()
    again(B); again(A); play_out('three'); sums = []
    for p in (A, B):
        front(p); see('Play again' if p == A else 'another round', 30); time.sleep(3); shot(f'f-three-end-{"a" if p == A else "b"}')
        s = ' | '.join(x[2] or '' for x in nodes()); sums.append(standing(s))
    assert len(sums[0]) == 3 and sums[0] == sums[1], f'all count the same: {sums}'
def crowd():
    side(); front(B); see('Word 1: ', 20); time.sleep(3); write('cra'); shot('f-three-typing')
    front(A); time.sleep(1); s = strips(); loom = look()[0]; assert set(s) == {'You', 'Contact', 'Computer 3'} and s['Contact'][1] == 'cra', s; assert 'of 8 shared rows left' in loom, loom
    write('light'); front(B); time.sleep(1); s = strips(); shot('f-three-both'); assert s['Local User'][1] == 'light' and s['You'][1] == 'cra', s
    end = time.time() + 120 # the computer types for three seconds in every twenty
    while not strips().get('Computer 3', (0, ''))[1]: assert time.time() < end, f'nobody sees the computer type: {strips()}'
    shot('f-three-computer'); k = keys(); [at(k['Delete the last letter']) for _ in range(3)]
    front(A); time.sleep(.6)
    if typing(look()[0]) == 'light': send(); time.sleep(3.5); shot('f-three-sent')

def line():
    """The line is cut while letters are typed: they stay, they are sent when it is back, and what was typed by the other meanwhile is seen again."""
    invite('Hushword'); time.sleep(4)
    try: cut_off()
    finally: sh('svc wifi enable; svc data enable'); alone_again()
def cut_off():
    """The part with both apps side by side: only so can one hear the other type."""
    side(); front(B); see('Word 1: ', 20); time.sleep(2); write('sto'); front(A); time.sleep(1); c = look()[1]; assert 'is typing' in c[1][0], c
    sh('svc wifi disable; svc data disable'); time.sleep(4); c = look()[1]; shot('f-line-cut'); assert not any('is typing' in x[0] for x in c.values()), f'letters stand there although nothing is heard: {c}'
    write('house'); go(); time.sleep(2); shot('f-line-sent'); sh('svc wifi enable; svc data enable'); end = time.time() + 60; ok = False
    while time.time() < end and not ok:
        time.sleep(1.5); loom, c, w = look()
        if typing(loom) == 'house' and find('Send the guess'): send(); time.sleep(1.5) # it came back to the hand: nothing was lost
        ok = any(r[0] == 'house' for r in rows(look()[0]))
    shot('f-line-back'); assert ok, look()[0]; end = time.time() + 20
    while 'is typing' not in look()[1][1][0]: assert time.time() < end, f'the letters of the other one do not come back: {look()[1]}'; time.sleep(1)
    # One stops, the other goes on; then the other leaves and it is over.
    tap('Stop looking for the words'); time.sleep(.6); shot('f-stop'); tap('Stop', exact=True); time.sleep(2); see('You have stopped. Contact goes on', 10); shot('f-stopped')
    front(B); time.sleep(1.5); see('Word 1: ', 10); assert find('Send the guess'); shot('f-other-stopped'); tap('Stop looking for the words'); time.sleep(.6); tap('Stop', exact=True); see('another round', 30); time.sleep(3); shot('f-both-stopped'); assert words().count('Left open') >= 3

def one():
    """The host turns four words off: the same table plays today's game, each on their own rows."""
    table('Contact'); down('Four words in a row')
    emu.switch('Four words in a row', False); shot('f-one-lobby')
    home(B); tap('Local User', exact=True); time.sleep(2); see('Join', exact=True); touch(max((n[3] for n in nodes() if 'Join' in (n[1], n[2])), key=lambda b: b[1])); time.sleep(2); down('One word'); shot('f-one-guest'); front(A); start_game(); time.sleep(4); see('Send the guess'); w = look()[2]; assert 'Word 1: ' not in w, w; shot('f-one')
    write('crane'); shot('f-one-typed'); go()
    for i in range(10): shot(f'f-one-reveal-{i}')
    if not find('Row 2 of 8'): send(); see('Row 2 of 8', 10)
    for p in (A, B): front(p); maybe('Give up'); tap('Give up', exact=True); time.sleep(2)
    time.sleep(2); shot('f-one-end')

def timer():
    """Thirty seconds for each guess: it is seen running down, it runs out once, the app guesses for whoever let it, and the next guess has a whole new time."""
    table('Play against the app'); down('Nobody is hurried'); emu.switch('Turn timer', True); time.sleep(1.5); see('30 seconds a turn', 5); shot('f-timer-lobby'); start_game(); see('Word 1: ', 20)
    def mine(loom): return len(re.findall(r'Row \d+: You\b', loom))
    began = time.time(); told = []; at_ = 0; took = None
    while time.time() - began < 75:
        n = nodes(); loom = look(n)[0]; said = [x[2] for x in n if re.search(r'seconds|Time is up|Get ready', x[2] or '')]; now = time.time() - began
        if said and (not told or told[-1][1] != said): told.append((round(now), said)); shot(f'f-timer-{len(told)}')
        if mine(loom): took = now; break
        if now > at_: at_ += 8; shot(f'f-timer-at-{round(now)}')
    print('the timer said', told, 'and the app guessed after', took, flush=True); shot('f-timer-out'); assert took, f'nobody guessed for whoever let the time run out: {told}'
    assert 24 < took < 50, f'the app guessed after {took:.0f} seconds'
    assert any('10 seconds left' in x for t in told for x in t[1]) or any('5 seconds left' in x for t in told for x in t[1]), f'the end of the time was not told: {told}'
    time.sleep(3); loom, c, w = look(); print('after it:', w[:500], flush=True); shot('f-timer-after')
    for k in range(12): # the computer may be quicker, and between two words nobody can guess
        loom, c, w = seen = look(); assert not over(w), 'the computer had all four words before one guess of mine'; got = choose(A, k, seen)
        if not got or not write(got[1], got[2]): time.sleep(1.5); continue
        before = mine(got[2]); send(); time.sleep(3); n = nodes(); loom = look(n)[0]; print('my own guess:', got[1], loom[:400], [x[2] for x in n if 'seconds' in (x[2] or '')], flush=True); shot('f-timer-mine')
        assert mine(loom) > before or hand(loom) != hand(got[2]), loom; break
    else: raise AssertionError('no guess of mine went out after the time had run out once')
    time.sleep(8); shot('f-timer-quiet')

def tablet():
    """A large screen, upright and lying down (started with a screen such as 1600x2560/320): two at the table play a whole game, the letters are large, the end is seen both ways."""
    invite('Hushword'); time.sleep(4); w0, h0 = map(int, sh('wm size').split()[-1].split('x')); dp = int(sh('wm density').split()[-1]) / 160
    try:
        for turned, name in ((0, 'up'), (1, 'side')):
            sh(f'settings put system user_rotation {turned}'); time.sleep(4); wide, high = (h0, w0) if turned else (w0, h0)
            for p, who in ((B, 'b'), (A, 'a')):
                front(p); time.sleep(1); got = choose(p, turned * 3 + (p == B)); shot(f'f-tablet-{name}-{who}')
                if not got: continue
                k = keys(); n = nodes(); loom = next(x[3] for x in n if ' on the loom. ' in (x[2] or '')); q = k['Q']
                print(name, who, 'screen', wide / dp, high / dp, 'loom', [v / dp for v in loom], 'a key', (q[2] - q[0]) / dp, (q[3] - q[1]) / dp, flush=True)
                assert all(b[2] <= wide and b[3] <= high for b in k.values()), f'a key ends outside: {k}'; assert loom[3] - loom[1] > high * .4, f'the loom is small on a large screen: {loom} of {high}'
                if write(got[1], got[2]): shot(f'f-tablet-{name}-{who}-typed'); send(); time.sleep(3)
        play_out('tablet')
        for p, who in ((A, 'a'), (B, 'b')): front(p); see('Play again' if p == A else 'another round', 30); time.sleep(3); shot(f'f-tablet-end-side-{who}')
        sh('settings put system user_rotation 0'); time.sleep(4); front(A); time.sleep(1); shot('f-tablet-end-up'); s = ' | '.join(words()); print(s[:900]); assert 'placed' in s, s
    finally: sh('settings put system user_rotation 0'); time.sleep(3)

def touches():
    """Every touch counts: the switch before the start turned again and again, and words typed and deleted as quickly as a person does it. For each touch: did Android hand it to the app, and did it do something?"""
    lost = []; name = 'Four words in a row'
    for against in ('Contact', 'Play against the app', 'Contact'):
        table(against); down(name)
        for n in range(4):
            was, can, at_ = emu.checked(name); got = emu.handed(A, lambda: sh(f'input tap {at_[0]} {at_[1]}')); now = emu.checked(name)[0]
            time.sleep(1.5); late = emu.checked(name)[0]; print(f'switch, {against}, touch {n + 1}: {was} -> {now} -> {late}, usable {can}, {got}', flush=True)
            if now == was and got['to the window'] < 2: print('touch not delivered: the switch', flush=True) # the virtual phone never handed it to the app
            elif now == was: lost.append(f'{against} {n + 1}'); shot(f'FAIL-touch-{len(lost)}'); emu.touches()
    table('Play against the app'); start_game(); see('Word 1: ', 20); time.sleep(4)
    for w in ('crane', 'light', 'stomp', 'juicy', 'fable', 'vodka', 'winds', 'hazel', 'proxy', 'quilt'):
        loom = look()[0]; k = keys()
        if 'Send the guess' not in k: break
        old = typing(loom); assert old == '' or old not in w, old
        got = emu.handed(A, lambda: sh('; '.join(f'input tap {(k[c][0] + k[c][2]) // 2} {(k[c][1] + k[c][3]) // 2}' for c in w.upper()))); there = look()[0]
        b = k['Delete the last letter']; back = emu.handed(A, lambda: sh('; '.join([f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'] * 5))); then = look()[0]
        if hand(then) != hand(loom): time.sleep(5); continue # the computer has found the word meanwhile: the letters went with it
        print(f'{w}: {typing(there)!r} {got}, deleted: {typing(then)!r} {back}', flush=True)
        if got['to the window'] < 10 or back['to the window'] < 10: print('touch not delivered: in', w, flush=True); [at(b) for _ in range(5)] # two for each touch, down and up
        elif typing(there) != w or typing(then): lost.append(w); shot(f'FAIL-touch-{len(lost)}'); emu.touches(); [at(b) for _ in range(5)]
    assert not lost, f'touches without effect: {lost}'

def call():
    """
    Four words out of a video call: the table begins by itself when both sit, though the one who chose the game is not looking; the board stands
    under the two faces, whole, and is played on both phones; the end is said on both, still in the call.
    """
    clear()
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    home(A); tap('Contact', exact=True); time.sleep(1.5); see('Video call'); ring()
    callpage(A); press('More'); time.sleep(1); tap('Play a game together'); time.sleep(1); tap('Hushword'); time.sleep(4)
    home(B); time.sleep(1); maybe('Join', 8); time.sleep(4); maybe('Back to this call', 3); see('Word 1: ', 30); front(A); time.sleep(1); aside() # who has the table open already is not asked to join; two accounts on one phone: Android puts one of the two calls on hold
    try:
        for k in range(4):
            for p in (A, B):
                front(p); time.sleep(1); aside(); got = choose(p, k)
                if got and write(got[1], got[2]): send(); time.sleep(.6); shot(f'f-call-{k}{"a" if p == A else "b"}'); time.sleep(2.2)
        faces = [w for w in words() if 'in the call' in w]; print('at the table:', faces); assert len(faces) >= 2, 'a face is missing'
        loom, c, w = look(); high = emu.high(); assert len(c) == 4 and all(x[1][3] <= high for x in c.values()), c
        # Whose is the small window over the board? Never that of the app whose table is in sight; and with the other app's small window forbidden there is none.
        for p, o in ((A, B), (B, A)):
            front(p); time.sleep(2); print('small windows with', p, 'in front:', _pinned()); assert not _small(p), f'{p} shows its table and its own small window'
        try:
            for p, o in ((A, B), (B, A)):
                sh(f'cmd appops set {o} PICTURE_IN_PICTURE ignore'); front(o); time.sleep(2); front(p); time.sleep(3); shot(f'f-call-alone-{"a" if p == A else "b"}'); assert not _pinned(), f'a small window that is not the other app\'s: {_pinned()}'
                sh(f'cmd appops set {o} PICTURE_IN_PICTURE allow')
        finally:
            for o in (A, B): sh(f'cmd appops set {o} PICTURE_IN_PICTURE allow', ok=False)
        for p in (A, B): front(p); time.sleep(1); aside(); stop()
        for p in (A, B): front(p); time.sleep(1); aside(); see('Play again' if p == A else 'another round', 30); down('placed', 4); time.sleep(1); shot(f'f-call-end-{"a" if p == A else "b"}'); w = words(); assert any('placed' in x for x in w) and any(re.search(r'in the call|On\s+hold', x) for x in w), w # between the two words stands a space that does not break
    finally:
        for n in range(3): # both calls are on this one phone: Android lets only one of them run
            front(A); time.sleep(1); aside()
            if maybe('Back to this call', 2): time.sleep(3); aside()
            if tapif('End the call'): break
            try: callpage(A); aside(); press('End'); break
            except AssertionError:
                if n == 2: raise
        time.sleep(3)
