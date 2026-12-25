"""Hushword for two, four words at once, on the emulator, by touch only: STEPS="e2e:connect fourwords:bot,pair,line,one,call" python run.py.
The board is read as a screen reader reads it: the loom tells the rows of the word in hand, the four cloths what is known of each word. A player
here knows the everyday words of the game and never guesses one that the rows rule out, like somebody who is good at it."""
import os, re, time
import emu
from emu import sh, see, tap, tapif, shot, words, nodes, find
from e2e import A, B, home, front, maybe, down, press, ring, callpage
from games import play as page, start_game, at, keys, invite, side, alone_again
from proofs import aside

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
def look():
    """The loom, the four cloths with their places on the glass, and all words of the screen."""
    n = nodes(); loom = next((x[2] for x in n if ' in your hand. ' in (x[2] or '')), ''); cloths = {}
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
def state(c): return 'found' if 'found by' in c else 'closed' if 'closed, it was' in c else 'open'
def over(w): return 'Play again' in w or 'another round' in w
def take(n): loom, c, w = look(); touch(c[n][1]); time.sleep(.6)
def touch(b): sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}')
def hand(loom): m = re.match(r'Word (\d)', loom); return int(m[1]) if m else 0
def typing(loom): t = re.search(r'You are typing: (.*?)\.', loom); return '' if not t or t[1] == 'nothing yet' else t[1].replace(' ', '').lower()
def write(w):
    """Letters in one go on the phone, as quick as a person types; they must all be there."""
    k = keys(); sh('; '.join(f'input tap {(k[c][0] + k[c][2]) // 2} {(k[c][1] + k[c][3]) // 2}' for c in w.upper())); time.sleep(.4)
    have = typing(look()[0]); assert have.endswith(w), f'typed {w}, there is {have!r}'
def send(): at(keys()['Send the guess'])
def choose(p, k=0):
    """The word this person works at next, and what they guess there."""
    loom, c, w = look(); assert c, f'no board: {w[:400]}'
    free = [n for n in c if state(c[n][0]) == 'open']
    if not free: return None
    n = free[k % len(free)]
    if hand(loom) != n: touch(c[n][1]); time.sleep(.6); loom = look()[0]
    f = fits(loom); assert f, f'no word fits any more: {loom}'
    return n, f[(k * 7919 + len(f) // 2) % len(f)], loom

def others(seconds, name):
    """Waits until somebody else is seen typing, with a picture of it: the cloth where they are, or None if it never shows."""
    end = time.time() + seconds
    while time.time() < end:
        c = look()[1]; n = [k for k in c if 'is typing here' in c[k][0]]
        if n: shot(name); return n
    return None
def again(p):
    """The table that waits, opened from the Play page."""
    page(p); time.sleep(1); touch(next(x[3] for x in nodes() if 'Hushword' in (x[1] or '') + (x[2] or ''))); time.sleep(3); see('Word 1: ', 20)
def table(against):
    page(A); down('Hushword'); tap('Hushword', exact=True); time.sleep(1.2); tap(against); time.sleep(2)

def bot():
    """A whole game against the app: it types where one can see it, it finds things, and the end tells who found what."""
    table('Play against the app'); down('Four words at once'); shot('f-lobby'); start_game()
    for i in range(6): shot(f'f-open-{i}')
    see('Word 1: ', 20); time.sleep(3)
    for k in range(40):
        loom, c, w = look()
        if over(w): break
        if k == 1: shot('f-start'); assert others(120, 'f-typing'), 'nobody saw the computer type' # it types for three seconds in every twenty
        got = choose(A, k)
        if got is None: time.sleep(2); continue
        n, word, before = got; write(word); send()
        if k in (0, 2, 4):
            for i in range(9): shot(f'f-reveal-{k}-{i}')
        time.sleep(2.6); loom, c, w = look()
        if k == 3: # left, ended by Android and opened again: the same rows, and the letters of the others come again
            tap('Back', exact=True); time.sleep(1); sh(f'am force-stop {A}'); time.sleep(1.5); again(A); after = look()[1]; assert all(state(c[x][0]) == 'open' or state(after[x][0]) != 'open' for x in c), f'{c} {after}'; shot('f-anew')
        if k == 5:
            sh('settings put system user_rotation 1'); time.sleep(3); shot('f-side'); assert len(look()[1]) == 4; sh('settings put system user_rotation 0'); time.sleep(3)
        if k in (6, 9): shot(f'f-middle-{k}')
    for i in range(6): shot(f'f-end-{i}')
    see('Play again', 60); time.sleep(3); shot('f-end'); s = ' | '.join(words()); print(s[:900]); assert 'placed' in s, s
    tap('Play again'); see('Start the game', 20); time.sleep(1); assert find('Four words at once'), words(); shot('f-next')

def together():
    """Both at one table, side by side on a wide screen: an app behind another one is asleep and tells nobody anything."""
    side(); front(B); see('Word 1: ', 20); time.sleep(3) # side by side: an app behind another one is asleep and tells nobody anything
    # B takes the third word and types: A sees whose letters they are and where, before anything is sent.
    take(3); write('cra'); shot('f-pair-typing'); front(A); time.sleep(1); c = look()[1]; assert c[3][0].endswith('Contact is typing here'), c; assert sum('typing here' in x[0] for x in c.values()) == 1, c
    # Both on one word: two rows of letters, the first who sends takes the row, the other keeps their letters.
    take(3); write('light'); shot('f-pair-both'); send(); time.sleep(3.5); shot('f-pair-both-sent'); front(B); time.sleep(1.5); loom, c, w = look(); shot('f-pair-both-b'); assert typing(loom) == 'cra', loom; assert rows(loom)[0][0] == 'light', loom
    k = keys(); [at(k['Delete the last letter']) for _ in range(3)]; time.sleep(.5)
    # What was tried there is refused for everybody.
    write('light'); send(); time.sleep(.8); see('tried LIGHT here already', 5); shot('f-pair-tried'); [at(k['Delete the last letter']) for _ in range(5)]

def pair():
    """Two people: letters are seen while they are typed, both work at once, both count the same, and the last word ends it for both."""
    invite('Hushword'); time.sleep(4); shot('f-pair-start')
    try: together()
    finally: alone_again() # the rest with the whole phone for each
    again(B); again(A); done = False
    for k in range(40):
        for p, n in ((A, 'a'), (B, 'b')):
            front(p); time.sleep(.6); loom, c, w = look()
            if over(w): done = True; break
            got = choose(p, k + (n == 'b') * 2)
            if got is None: continue
            write(got[1]); send(); time.sleep(2.8)
            if k < 4: shot(f'f-pair-{k}{n}')
        if done: break
    assert done, 'the game does not come to its end'
    sums = []
    for p in (A, B):
        front(p); see('Play again' if p == A else 'another round', 30); time.sleep(3); shot(f'f-pair-end-{"a" if p == A else "b"}'); s = ' | '.join(words()); print(s[:900]); sums.append(sorted(int(x) for x in re.findall(r'(?:\| |^)(\d+) points?(?= \||$)', s))[-2:])
    assert sums[0] == sums[1] and sums[0], f'both count the same: {sums}'

def line():
    """The line is cut while letters are typed: they stay, they are sent when it is back, and what was typed by the other meanwhile is seen again."""
    invite('Hushword'); time.sleep(4)
    try: cut_off()
    finally: sh('svc wifi enable; svc data enable'); alone_again()
def cut_off():
    """The part with both apps side by side: only so can one hear the other type."""
    side(); front(B); see('Word 1: ', 20); time.sleep(2); take(2); write('sto'); front(A); time.sleep(1); c = look()[1]; assert 'typing here' in c[2][0], c
    sh('svc wifi disable; svc data disable'); time.sleep(4); c = look()[1]; shot('f-line-cut'); assert not any('typing here' in x[0] for x in c.values()), f'letters stand there although nothing is heard: {c}'
    take(1); write('house'); send(); time.sleep(2); shot('f-line-sent'); sh('svc wifi enable; svc data enable'); end = time.time() + 60; ok = False
    while time.time() < end and not ok:
        time.sleep(1.5); loom, c, w = look()
        if typing(loom) == 'house' and find('Send the guess'): send(); time.sleep(1.5) # it came back to the hand: nothing was lost
        ok = any(r[0] == 'house' for r in rows(look()[0]))
    shot('f-line-back'); assert ok, look()[0]; end = time.time() + 20
    while 'typing here' not in look()[1][2][0]: assert time.time() < end, f'the letters of the other one do not come back: {look()[1]}'; time.sleep(1)
    # One stops, the other goes on; then the other leaves and it is over.
    tap('Stop looking for the words'); time.sleep(.6); shot('f-stop'); tap('Stop', exact=True); time.sleep(2); see('You have stopped. Contact goes on', 10); shot('f-stopped')
    front(B); time.sleep(1.5); see('Word 1: ', 10); assert find('Send the guess'); shot('f-other-stopped'); tap('Stop looking for the words'); time.sleep(.6); tap('Stop', exact=True); see('another round', 30); time.sleep(3); shot('f-both-stopped'); assert words().count('Left open') >= 3

def one():
    """The host turns four words off: the same table plays today's game, each on their own rows."""
    page(A); down('Hushword'); tap('Hushword', exact=True); time.sleep(1); tap('Contact', exact=True); time.sleep(2); down('Four words at once'); tap('Four words at once', exact=True); time.sleep(1.5); shot('f-one-lobby')
    home(B); tap('Local User', exact=True); time.sleep(2); tap('Join', exact=True); time.sleep(2); down('One word'); shot('f-one-guest'); front(A); start_game(); time.sleep(4); see('Send the guess'); w = look()[2]; assert 'Word 1: ' not in w, w; shot('f-one')
    k = keys(); [at(k[c]) for c in 'CRANE']; at(k['Send the guess'])
    for i in range(10): shot(f'f-one-reveal-{i}')
    for p in (A, B): front(p); maybe('Give up'); tap('Give up', exact=True); time.sleep(2)

def call():
    """Four words out of a video call: the board stands under the two faces, whole, and is played on both phones."""
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA'): sh(f'pm grant {p} android.permission.{r}', ok=False)
    home(A); tap('Contact', exact=True); time.sleep(1.5); see('Video call'); ring()
    callpage(A); press('More'); time.sleep(1); tap('Play a game together'); time.sleep(1); tap('Hushword'); time.sleep(4)
    front(B); time.sleep(2); maybe('Join', 8); time.sleep(4); maybe('Back to this call', 3); front(A); time.sleep(1); aside() # who has the table open already is not asked to join; two accounts on one phone: Android puts one of the two calls on hold
    if find('Start the game', exact=True): tap('Start the game', exact=True); time.sleep(4)
    try:
        for k in range(4):
            for p in (A, B):
                front(p); time.sleep(1); aside(); got = choose(p, k)
                if got: write(got[1]); send(); time.sleep(.6); shot(f'f-call-{k}{"a" if p == A else "b"}'); time.sleep(2.2)
        faces = [w for w in words() if 'in the call' in w]; print('at the table:', faces); assert len(faces) >= 2, 'a face is missing'
        loom, c, w = look(); high = emu.high(); assert len(c) == 4 and all(x[1][3] <= high for x in c.values()), c
    finally:
        for n in range(3): # both calls are on this one phone: Android lets only one of them run
            front(A); time.sleep(1); aside()
            if maybe('Back to this call', 2): time.sleep(3); aside()
            if tapif('End the call'): break
            try: callpage(A); aside(); press('End'); break
            except AssertionError:
                if n == 2: raise
        time.sleep(3)
