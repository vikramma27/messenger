"""The listening room between two real phones: STEPS="two:join,connect,music" (python two.py). One phone alone cannot show it: there each of two apps takes the sound from the other.
A song made here goes over as an ordinary file, the other one comes in, and what Android itself says of its players is compared on both."""
import re, sys, threading, time
import emu, e2e, fresh
from emu import sh, see, tap, tapif, words, find, shot
from waking import until

def main(): return sys.modules['__main__']
def players():
    """The players of music that run on this phone, as Android counts them."""
    return [l.strip()[:200] for l in sh('dumpsys audio', ok=False).splitlines() if 'state:started' in l and ('USAGE_MEDIA' in l or 'usage=1 ' in l)]
def place():
    """Where the song is on this page, in seconds, and when that was read."""
    a = time.time(); w = words(); b = time.time(); t = [x for x in w if re.fullmatch(r'\d\d:\d\d', x)]
    return (int(t[0][:2]) * 60 + int(t[0][3:]), (a + b) / 2, w) if t else (None, 0, w)
def run(n): main().on(n); return players()
def heard(what, want):
    """Both phones play, or neither does; waited for, because the other one learns it over the network."""
    end = time.time() + 40; got = {}
    while time.time() < end:
        got = {n: run(n) for n in (1, 2)}
        if all(bool(got[n]) == want for n in got): print(what, '-', {n: len(got[n]) for n in got}, 'players', flush=True); return
        time.sleep(1)
    raise AssertionError(f'{what}: {got}')
def together():
    """Both pages stand at the same place of the song, as far as two looks at a screen can tell: a look takes a second or two."""
    main().on(1); a = place(); main().on(2); b = place(); assert a[0] is not None and b[0] is not None, (a[2], b[2])
    apart = (b[0] - a[0]) - (b[1] - a[1]); print(f'the places: {a[0]} s and {b[0]} s, read {b[1] - a[1]:.1f} s apart, so {apart:+.1f} s between them;', [w for w in b[2] if 'apart' in w or 'together' in w.lower()], flush=True); assert abs(apart) <= 4, 'the two are not at the same place'

def music():
    m = main(); on = m.on; on(1); fresh.tone(180); e2e.home(e2e.A); tap('Contact', exact=True); time.sleep(1.2); tap('More', exact=True); time.sleep(.8); tap('Listening room', exact=True); time.sleep(1.5)
    fresh.choose(); tapif('Send', exact=True); time.sleep(4)
    on(2); e2e.home(e2e.A); tap('Local User', exact=True); see('Look', 90, True); shot('music-1-invited'); tap('Look', exact=True); see('Join', 60); tap('Join', exact=True); see('is in the room', 60); time.sleep(3)
    heard('before anybody presses', False); m.pair('music-2-both')
    on(2); tap('Play for both', exact=True); heard('one presses play', True); time.sleep(4); m.pair('music-3-plays'); together()
    on(1); tap('Pause for both', exact=True); heard('the other one presses pause', False); m.pair('music-4-rests')
    on(1); tap('Play for both', exact=True); heard('and goes on', True); on(1); sh('input keyevent 3'); time.sleep(12); heard('with the app in the background of one', True); e2e.front(e2e.A); time.sleep(2); together()
    on(2); tap('From the beginning', exact=True); time.sleep(3); together(); heard('from the beginning', True)
    on(2); e2e.down('Leave the room'); tap('Leave the room'); time.sleep(4); assert not run(2), 'whoever left still hears it'; m.pair('music-5-left')
    on(1); e2e.down('Leave the room'); tap('Leave the room'); time.sleep(3); assert not run(1), 'it plays on after the last one left'
