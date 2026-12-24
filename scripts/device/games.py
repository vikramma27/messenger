"""The three games on the emulator, by touch only. python games.py STEP..."""
import sys, time, random
from emu import sh, see, tap, back, shot, words, find, nodes, crashes
from e2e import A, B, home, front, maybe

def at(b): sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}')
def start_game():
    for _ in range(4):
        if find('Start the game', exact=True): break
        scroll()
    tap('Start the game', exact=True)
def play(p):
    home(p)
    b = [n for n in nodes() if (n[0] or '').split(',')[0] == 'Play'] # with a waiting game the name is 'Play, 1 waiting'
    at(b[-1][3]); time.sleep(1.2)
def keys(): return {(n[2] or n[1]).split(',')[0]: n[3] for n in nodes() if n[2]}
def word(w):
    k = keys()
    for c in w.upper(): at(k[c]); time.sleep(.15)
    at(k['Send the guess']); time.sleep(2.2)
def scroll(up=True): sh('input swipe 540 1800 540 800 300' if up else 'input swipe 540 800 540 1800 300'); time.sleep(.8)
def tab():
    """The Play page of both, and what a new table offers."""
    play(A); shot('g-play'); print(words())
def alone():
    play(A); tap('Hushword'); time.sleep(1); shot('g-word-new'); tap('Play alone'); see('do not see your hints'); shot('g-word-table'); start_game(); see('Send the guess'); shot('g-word-start')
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
def hints(on):
    tap('More', exact=True); tap('Turn hints on' if on else 'Turn hints off', exact=True); time.sleep(1.2)
def personal():
    """Hints on for one of two people at the same table: the other must see nothing of them."""
    invite('Hushword'); word('stone'); front(B); see('Send the guess'); word('stone')
    front(A); hints(True); shot('g-hints-a'); a = ' | '.join(words()); front(B); time.sleep(1); shot('g-hints-b'); b = ' | '.join(words())
    print('A sees:', 'still fit' in a, '| B sees:', 'still fit' in b or 'Lamp' in b); assert 'still fit' in a and 'still fit' not in b and 'Lamp' not in b
    front(A); hints(False); assert not find('still fit')
    for p in (A, B): front(p); maybe('Give up'); tap('Give up', exact=True); time.sleep(2)
def invite(kind, bots=0):
    """A opens a table for B, B joins from the chat."""
    play(A); tap(kind); time.sleep(1); tap('Contact', exact=True); time.sleep(2); shot(f'g-{kind}-lobby')
    home(B); tap('Local User', exact=True); time.sleep(2); shot(f'g-{kind}-invite'); tap('Join', exact=True); time.sleep(2); shot(f'g-{kind}-joined')
    front(A); start_game(); time.sleep(2)
def together():
    invite('Hushword')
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
    play(A); tap('Beadfall'); time.sleep(1); tap('Play against the app'); tap('Hints', exact=True); time.sleep(1); shot('g-beads-table'); start_game(); time.sleep(2)
    for i in range(24):
        w = ' | '.join(words())
        if 'Play again' in w: break
        if 'Drop it anyway' in w: shot('g-second-look'); tap('Drop it anyway'); time.sleep(2.5); continue
        thread(random.choice((3, 4, 5, 2, 6))); time.sleep(1.5)
    shot('g-bot-end'); print(words()[:14])
def ludo():
    play(A); tap('Homeward'); time.sleep(1.5)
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
if __name__ == '__main__':
    for f in sys.argv[1:]:
        t = time.time(); print('==', f, flush=True)
        try: globals()[f](); print('   ok', round(time.time() - t), 'crashes', len([l for l in crashes() if 'relay' in l]), flush=True)
        except BaseException as x: print('   FAIL', repr(x)[:700], flush=True); shot('g-FAIL-' + f); sys.exit(1)
