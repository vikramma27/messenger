"""Beadfall on the emulator, by touch only. The frame is read as a screen reader reads it:
"Thread 1: your circle. Thread 2: empty. Thread 4: Computer 2's square." from the bottom up."""
import re, time
from emu import nodes, shot
from games import at

COLS, ROWS = 7, 6


def look():
    """The threads as lists from the bottom (True = this phone's bead), and every word on the page."""
    n = nodes(); threads = None
    for x in n:
        if 'filled from the bottom' in (x[2] or ''):
            threads = [[] if m == 'empty' else [b.lower().startswith('your ') for b in m.split(', ')] for m in re.findall(r'Thread \d+: ([^.]*)\.', x[2])[:COLS]]
    return threads, ' | '.join(x[0] for x in n if x[0]).replace('\xa0', ' ')


def four(threads, col, mine):
    """Would a bead of this one on this thread finish four?"""
    row, has = len(threads[col]), lambda c, r: 0 <= c < COLS and 0 <= r < len(threads[c]) and threads[c][r] == mine
    for dc, dr in ((1, 0), (0, 1), (1, 1), (1, -1)):
        run = 1
        for way in (1, -1):
            k = 1
            while has(col + way * k * dc, row + way * k * dr): run += 1; k += 1
        if run >= 4: return True
    return False


def choose(threads):
    """A thread that keeps the game going: it neither wins nor lets the other win with the next bead. None when there is no such thread."""
    good = []
    for col in range(COLS):
        if len(threads[col]) == ROWS or four(threads, col, True): continue
        after = [list(t) for t in threads]; after[col].append(True)
        if not any(len(after[c]) < ROWS and four(after, c, False) for c in range(COLS)): good.append(col)
    beads = sum(map(len, threads))
    return min(good, key=lambda c: (len(threads[c]), (c * 3 + beads) % COLS)) if good else None # low threads first: the beads spread over the frame


def turn(s=40):
    """Waits until this phone may drop a bead; gives the threads then, or None when the game is over."""
    end = time.time() + s; words = ''
    while time.time() < end:
        threads, words = look()
        if 'The game is over' in words or 'Play again' in words: return None
        if threads and len(threads) == COLS and 'Your turn' in words: return threads
        time.sleep(.5)
    shot('b-FAIL-turn'); raise AssertionError(f'it does not become my turn: {words[:600]}')


def drop(col, before):
    """One bead, and the proof that it hangs there."""
    b = next(n[3] for n in nodes() if (n[2] or '').startswith(f'Thread {col + 1}') and 'filled' not in n[2]); at(b); end = time.time() + 12
    while time.time() < end:
        threads, _ = look()
        if threads and len(threads[col]) > len(before[col]) and threads[col][len(before[col])]: return
        time.sleep(.4)
    shot('b-FAIL-drop'); raise AssertionError(f'the bead did not reach thread {col + 1}')
