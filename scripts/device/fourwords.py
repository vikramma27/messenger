"""Hushword for two, four words one after the other, one guess after the other, on the emulator, by touch only: STEPS="e2e:connect fourwords:bot,alone,pair,three,line,one,limit,call,touches" python run.py.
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
EVERYDAY = {n: [w[i:i + n] for i in range(0, len(w), n)] for n, w in zip((4, 5, 6), re.findall(r'words: "([a-z]+)"', LIST))}
LENGTH = {'four': 4, 'six': 6}
SAYS = {'right place': 'g', 'in the word, other place': 'y', 'not in the word': '-'}

def marks(w, answer):
    m = ['-'] * len(answer); left = {}
    for i in range(len(answer)):
        if w[i] == answer[i]: m[i] = 'g'
        else: left[answer[i]] = left.get(answer[i], 0) + 1
    for i in range(len(answer)):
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
    m = re.search(r'It has (\w+) letters', loom); rs = rows(loom); return [w for w in EVERYDAY[LENGTH[m[1]] if m else 5] if all(w[r[1]] == r[2] if r[0] is None else marks(r[0], w) == r[1] for r in rs)]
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
def turn(loom):
    """Whose turn it is, as the board says it: 'You', a name, or '' while nobody guesses."""
    m = re.search(r'([A-Z][\w ]*?) (?:is guessing|is typing: )', loom); return m[1] if m else 'You' if 'You are typing: ' in loom else ''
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
        if max(failed.values(), default=0) > 1: # with a time limit the time may have run out under the fingers: a moment later the turn is the other one's
            end = time.time() + 15
            while time.time() < end:
                loom, _, said = look()
                if turn(loom) not in ('You', '') or 'Your time ran out' in said or 'The table rests' in said: print(f'the time was up while {w} was typed', flush=True); return False
                time.sleep(.5)
        assert all(x < 2 for x in failed.values()), f'touched twice, without effect: {failed}'
        last = key, have; at(KEYS[key]); time.sleep(.5)
def go(): at(KEYS['Send the guess'])
def send():
    """The guess leaves the row; when it stays, the touch is sent once more."""
    w = typing(look()[0]); go(); time.sleep(.6)
    if len(w) > 3 and any('here already' in x for x in words()): print('somebody was quicker with', w, flush=True); letters_away(len(w)); return
    if len(w) > 3 and typing(look()[0]) == w: print('touch not delivered: Send the guess', flush=True); go(); time.sleep(.6); assert typing(look()[0]) != w, 'Send the guess: touched twice, without effect'
def choose(p, k=0, seen=None):
    """The word that is looked for, and what this person guesses. None: somebody else guesses now, a word is done and the next has not begun, or all of it is over."""
    loom, c, w = seen or look()
    if not c and not over(w): time.sleep(2); loom, c, w = look() # the loom has stepped back, and the end is not there yet
    if over(w): return None
    assert c, f'no board: {w[:400]}'
    free = [n for n in c if state(c[n][0]) == 'open']
    if not free: return None
    assert len(free) == 1, f"one word after the other: {c}"; n = free[0]
    if hand(loom) != n: touch(c[n][1]); time.sleep(.6); loom = look()[0]
    if turn(loom) != 'You': return None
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
def table(against, limit='No limit', letters='Mixed'):
    clear(); page(A); down('Hushword'); tap('Hushword', exact=True); time.sleep(1.2); shot('f-new'); games.rules(limit, letters); down(against); tap(against); time.sleep(2)

def bot():
    """A whole game against the app: it types where one can see it, it finds things, and the end tells who found what."""
    table('Play against the app'); down('Four words in a row'); shot('f-lobby'); start_game()
    for i in range(6): shot(f'f-open-{i}')
    see('Word 1: ', 20); time.sleep(3); last = 0; back = False; k = -1; saw = False; end = time.time() + 900
    while time.time() < end:
        loom, c, w = seen = look()
        if over(w): break
        last = max([last] + [x for x in c if state(c[x][0]) != 'coming'])
        got = choose(A, k + 1, seen)
        if got is None: # the computer guesses now, or everybody sees what the word brought; the next one comes by itself
            if not saw and turn(loom): others(25, 'f-typing') or print('the reader of the screen was too slow for the typing of the computer: it is seen in the pictures f-reveal', flush=True); saw = True
            else: shot('f-waiting')
            time.sleep(1); continue
        n, word, before = got; k += 1
        if n == 2 and not back: # the word that is done, looked at once more; whoever types is back at the one that is looked for
            back = True; take(1); assert hand(look()[0]) == 1, look()[0]; shot('f-again'); write(word[:1]); assert hand(look()[0]) == 2, look()[0]; at(keys()['Delete the last letter'])
        if not write(word, before): k -= 1; continue
        go()
        if k in (0, 2, 4):
            for i in range(9): shot(f'f-reveal-{k}-{i}')
        time.sleep(2.6); loom, c, w = look()
        if k == 3: # left, ended by Android and opened again: the same rows, and the letters of the others come again
            tap('Back', exact=True); time.sleep(1); sh(f'am force-stop {A}'); time.sleep(1.5); again(A); after = look()[1]; assert all(ORDER[state(after[x][0])] >= ORDER[state(c[x][0])] for x in c), f'nothing goes back while the app is closed: {c} {after}'; shot('f-anew')
        if k == 5:
            sh('settings put system user_rotation 1'); time.sleep(3); shot('f-side'); assert len(look()[1]) == 4; sh('settings put system user_rotation 0'); time.sleep(3)
        if k in (6, 9): shot(f'f-middle-{k}')
    assert last == 4 and saw, f'the game ended with word {last}'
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
    """Both at one table, side by side on a wide screen: an app behind another one is asleep and tells nobody anything. A begins."""
    side(); front(A); see('Word 1: ', 20); time.sleep(3); first = choose(A)[1]; part = first[:2]
    write(part); shot('f-pair-typing'); front(B); time.sleep(1); loom, c, w = look(); assert turn(loom) == 'Local User' and f'Local User is typing: {" ".join(part.upper())}.' in loom, loom; assert [state(c[n][0]) for n in (1, 2, 3, 4)] == ['open', 'coming', 'coming', 'coming'], c
    # B waits: the keys rest, and a touch says who is guessing.
    k = keys(); [at(k[x]) for x in 'QW']; time.sleep(.6); loom, c, w = look(); shot('f-pair-waits'); assert not typing(loom), loom; assert 'Local User is guessing' in w, w
    front(A); write(first); send()
    for n in range(4): shot(f'f-pair-over-{n}') # the turn goes over
    time.sleep(2.5); loom = look()[0]; assert turn(loom) == 'Contact', loom; assert rows(loom)[0][0] == first, loom; shot('f-pair-sent-a')
    # What was tried there costs nothing, and it is still B's turn.
    front(B); time.sleep(1); assert turn(look()[0]) == 'You', look()[0]; write(first); go(); time.sleep(.8); see(f'tried {first.upper()} here already', 5); shot('f-pair-tried'); letters_away(len(first)); assert turn(look()[0]) == 'You', look()[0]

def pair():
    """Two people: letters are seen while they are typed, one guesses after the other, both count the same, and the last word ends it for both."""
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
    for k in range(90):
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
        m = re.match(r'([^,|]+), [a-z ]+, (\d+) points?(?:, left|, stopped)?(?:, playing now)?(?:, typing ([A-Z ]+))?$', x[2] or '')
        if m: out[m[1]] = (int(m[2]), (m[3] or '').replace(' ', '').lower())
    return out
def three():
    """Two people and a computer at one table: each sees the letters of whoever guesses, all three share ten rows, and all count the same at the end."""
    invite('Hushword', bots=1); time.sleep(4); shot('f-three-start')
    try: crowd()
    finally: alone_again()
    again(B); again(A); play_out('three'); sums = []
    for p in (A, B):
        front(p); see('Play again' if p == A else 'another round', 30); time.sleep(3); shot(f'f-three-end-{"a" if p == A else "b"}')
        s = ' | '.join(x[2] or '' for x in nodes()); sums.append(standing(s))
    assert len(sums[0]) == 3 and sums[0] == sums[1], f'all count the same: {sums}'
def crowd():
    side(); front(A); see('Word 1: ', 20); time.sleep(3); first = choose(A)[1]; write(first[:3]); front(B); time.sleep(1); loom = look()[0]; s = strips(); shot('f-three-typing')
    assert set(s) == {'You', 'Local User', 'Computer 3'}, s; assert turn(loom) == 'Local User' and 'of 10 shared rows left' in loom, loom
    front(A); write(first); send(); time.sleep(3.5); front(B); time.sleep(1); word = choose(B)[1]; write(word); go() # it types at once, and Android reads a page only when nothing on it moves: so that is seen on pictures
    for n in range(9): shot(f'f-three-computer-{n}')
    front(A); time.sleep(12); loom = look()[0]; shot('f-three-round'); assert [r[0] for r in rows(loom)][:2] == [first, word] or hand(loom) == 2, loom

def line():
    """The line is cut while somebody types: their letters go, and come again with it; a guess sent meanwhile goes when it is back, once."""
    invite('Hushword'); time.sleep(4)
    try: cut_off()
    finally: sh('svc wifi enable; svc data enable'); alone_again()
def cut_off():
    """The part with both apps side by side: only so can one hear the other type."""
    side(); front(A); see('Word 1: ', 20); time.sleep(2); first = choose(A)[1]; write(first); send(); time.sleep(3.5)
    front(B); time.sleep(1); word = choose(B)[1]; write(word[:3]); front(A); time.sleep(1); loom = look()[0]; assert 'Contact is typing: ' in loom, loom
    sh('svc wifi disable; svc data disable'); time.sleep(4); loom = look()[0]; shot('f-line-cut'); assert ' is typing: ' not in loom, f'letters stand there although nothing is heard: {loom}'
    sh('svc wifi enable; svc data enable'); end = time.time() + 60
    while 'Contact is typing: ' not in look()[0]: assert time.time() < end, f'the letters of the other one do not come back: {look()[0]}'; time.sleep(1)
    front(B); write(word); send(); time.sleep(3.5); front(A); end = time.time() + 30; got = None
    while not got: assert time.time() < end, f'it does not become my turn: {look()}'; time.sleep(1); got = choose(A) # it may have been the word: then the next one comes
    third = got[1]
    sh('svc wifi disable; svc data disable'); time.sleep(4); write(third); go(); time.sleep(2); shot('f-line-sent'); sh('svc wifi enable; svc data enable'); end = time.time() + 60; ok = False
    while time.time() < end and not ok:
        time.sleep(1.5); loom, c, w = look()
        if typing(loom) == third and find('Send the guess'): send(); time.sleep(1.5) # it came back to the hand: nothing was lost
        loom, c, w = look(); ok = [r[0] for r in rows(loom)].count(third) == 1 or f'{third.upper()}, found by you' in c.get(1, ('',))[0] # once on the board, or it was the word
    shot('f-line-back'); assert ok, look()[0]
    # One stops, the other goes on; then the other leaves and it is over.
    tap('Stop looking for the words'); time.sleep(.6); shot('f-stop'); tap('Stop', exact=True); time.sleep(2); see('You have stopped. Contact goes on', 10); shot('f-stopped')
    front(B); time.sleep(1.5); see('Word 1: ', 10); assert find('Send the guess'); shot('f-other-stopped'); tap('Stop looking for the words'); time.sleep(.6); tap('Stop', exact=True); see('another round', 30); time.sleep(3); shot('f-both-stopped'); w = ' | '.join(words()); print(w[:600]); assert ' won' in w and 'est guess: ' in w, w # in half a screen the four words stand on the small board; [pair] reads them one by one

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

def limit():
    """
    Two people, thirty seconds for each guess, a whole game: again and again somebody lets the time run out. Then the turn passes, no row is used and nothing is written; the letters that were begun
    wait for the next turn; and when both let it run out twice the table rests until it is touched. At the end every word on the board is one that a hand here has typed.
    """
    invite('Hushword', limit='30 s'); time.sleep(4); shot('f-limit-start')
    side()
    try: hurried(A, B, front, shot)
    finally: alone_again()
def hurried(A, B, front, shot):
    """[front] brings the one or the other before the hand: one of two apps on this phone, or one of two phones (two.py)."""
    front(A); see('Word 1: ', 120); typed = {}; there = {}; out = []; turns = 0; begun = {A: (0, ''), B: (0, '')}; rested = False; end = time.time() + 1320; before_me = None; where = {}
    def read(p):
        front(p); n = nodes(); loom, c, w = look(n); k = {(x[2] or x[1]).split(',')[0]: x[3] for x in n if x[2]}
        if 'Send the guess' in k and all(chr(65 + i) in k for i in range(26)): where[p] = k # each look at the phone costs seconds, and the time runs: so where the keys are is kept from it
        for i, r in enumerate(rows(loom)): there[hand(loom), i] = r[0]
        return loom, c, w
    def seen():
        """The board as it stands. A look in the middle of a move finds none: that is no empty board, and it is looked at again."""
        for _ in range(8):
            x = look()[0]
            if x: return x
            time.sleep(1)
        raise AssertionError(f'there is no board: {words()[:30]}')
    def back(p):
        """Who missed two turns is passed over until they touch the table: so they touch it."""
        loom, c, w = read(p)
        if 'Touch the table to go on' in w and c: at(c[hand(loom) or min(c)][1]); time.sleep(1.5); print('back at the table', flush=True)
    def hit(p, loom, w, enter=True):
        """Letters and Enter in one go. What stands there goes first."""
        k = ['Delete the last letter'] * len(typing(loom)) + list(w.upper()) + (['Send the guess'] if enter else [])
        sh('; '.join(f'input tap {(where[p][c][0] + where[p][c][2]) // 2} {(where[p][c][1] + where[p][c][3]) // 2}' for c in k))
    def passes(p, o, what):
        """The time of [p] runs out: the same rows as before, and the turn is the other one's."""
        loom = seen(); before = rows(loom), hand(loom); t = time.time()
        while time.time() - t < 45:
            loom = seen()
            if turn(loom) != 'You': break
        assert (rows(loom), hand(loom)) == before, f'something was written when the time was up: {before} {loom}'; assert turn(loom) != 'You', f'the time does not run out: {loom}'
        out.append(what); shot(f'f-limit-out-{len(out)}'); print(f'time up after {time.time() - t:.0f} s, {len(before[0])} rows as before', flush=True)
    while time.time() < end:
        loom, c, w = read(A)
        if over(w): break
        if 'Touch the table to go on' in w and c: at(c[hand(loom) or min(c)][1]); time.sleep(1.5); continue
        if not turn(loom): time.sleep(1); continue
        p, o = (A, B) if turn(loom) == 'You' else (B, A)
        if p == before_me: back(o); before_me = None; continue # twice in a row: the other one is passed over
        if p == B: loom, c, w = read(p)
        got = choose(p, turns, (loom, c, w)) if turn(loom) == 'You' else None
        if not got or p not in where: time.sleep(.5); continue
        if begun[p][0] == hand(loom): assert typing(loom) == begun[p][1], f'the letters that were begun are gone: {begun[p]} {loom}'; print('the begun letters waited:', begun[p][1], flush=True)
        turns += 1; begun[p] = 0, ''; before_me = p
        if not rested and turns == 3: # nobody plays: two turns of each, then the table rests
            t = time.time(); before = rows(loom)
            while time.time() - t < 200 and 'The table rests' not in look()[2]: time.sleep(2)
            shot('f-limit-rests'); loom, c, w = look(); assert 'The table rests' in w, w; assert rows(loom) == before or not loom, f'{before} {loom}'; print(f'the table rests after {time.time() - t:.0f} s', flush=True)
            touch(find('The table rests')[3]); time.sleep(2); rested = True; loom = seen(); assert 'The table rests' not in look()[2]; assert rows(loom) == before, loom; back(o); before_me = None; continue
        if turns % 5 == 0: # some letters, and then nothing
            hit(p, loom, got[1][:2], False); time.sleep(1); loom = look()[0]
            if turn(loom) == 'You' and typing(loom): begun[p] = hand(loom), typing(loom); passes(p, o, typing(loom))
            continue
        typed[got[1]] = p; hit(p, loom, got[1]); time.sleep(2.5); loom = read(p)[0]
        if turn(loom) == 'You' and typing(loom) == got[1]: print('touch not delivered: Send the guess', flush=True); at(where[p]['Send the guess']); time.sleep(2)
        elif turn(loom) == 'You' and typing(loom): print(f'touch not delivered: {got[1]} was typed, and there is {typing(loom)!r}', flush=True)
    read(A); shot('f-limit-end'); strange = {k: v for k, v in there.items() if v and v not in typed}
    print('turns', turns, 'run out', len(out), 'words', there, flush=True)
    print('typed by a hand:', sorted(typed), flush=True); assert there and not strange, f'words that nobody typed: {strange}'
    # Every look at a virtual phone costs seconds: a whole game may not fit into a visit. Its end is seen in alone, bot and pair.
    assert rested and out and (over(look()[2]) or turns >= 8), f'{turns} turns, and the time ran out {len(out)} times'
timer = limit # as it was called before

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
    table('Play against the app', letters='Only 5 letters'); start_game(); see('Word 1: ', 20); time.sleep(4)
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
    Four words out of a video call: the table waits until both have it before them, and of two apps on one phone only one is seen: so the host starts it; the board stands
    under the two faces, whole, and is played on both phones; the end is said on both, still in the call.
    """
    clear()
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    page(A); down('Hushword'); tap('Hushword', exact=True); time.sleep(1.2); games.rules('No limit', 'Mixed') # as it was chosen last: so it is played out of the call
    home(A); tap('Contact', exact=True); time.sleep(1.5); see('Video call'); ring()
    callpage(A); press('More'); time.sleep(1); tap('Play a game together'); time.sleep(1); tap('Hushword'); time.sleep(4)
    home(B); time.sleep(1); maybe('Join', 8); time.sleep(4); maybe('Back to this call', 3); front(A); time.sleep(2); games.now_start(); front(B); time.sleep(1); see('Word 1: ', 30); front(A); time.sleep(1); aside() # who has the table open already is not asked to join; two accounts on one phone: Android puts one of the two calls on hold
    try:
        for k in range(6):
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
