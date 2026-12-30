"""The walk, with a pretended step counter: a virtual phone has none. The second app (B) gets it from outside, see android/app/src/debug, Walked.kt."""
import re, time
import emu, e2e
from emu import sh, see, tap, back, shot, words, find, write
from e2e import A, B, down, home, maybe

INVITES = 'See how far your day goes'
def pretend(days=0, steps=0):
    said = sh(f'am broadcast -n {B}/app.relay.Walked --ei days {days} --ei walk {steps}', t=60); print('  ', said.splitlines()[-1], flush=True); assert 'pretended' in said, said
def page():
    e2e.myself(B); down('Your walk'); tap('Your walk', exact=True); time.sleep(2)

def offer():
    """After an update: the invitation comes by itself, Android is asked only after "Turn on", and from then on every step is seen."""
    home(B); pretend(); sh('input keyevent 3'); time.sleep(1.5); e2e.front(B); see(INVITES, 30); time.sleep(1.2); shot('walk-offer-moves'); time.sleep(3); shot('walk-offer')
    assert not find('physical activity'), 'Android asks before the person has said yes'
    tap('Turn on', exact=True); time.sleep(2); shot('walk-android'); print('Android:', words()[:6]); assert find(INVITES) is None or find('Allow'), words()
    maybe('Allow', 6) or maybe('ALLOW', 3); time.sleep(2); assert not find(INVITES), words()
    page(); see('Nothing yet', 20); shot('walk-nothing'); pretend(steps=40); see('40 steps', 25); time.sleep(1.5); shot('walk-first'); back()
    sh('input keyevent 3'); time.sleep(1); e2e.front(B); time.sleep(4); assert not find(INVITES), 'it asks again'
def views():
    """A year of invented days: every view, the evening alone, the time before, and an hour under the finger."""
    pretend(days=420); page(); see('Today', 20); time.sleep(3); shot('walk-today')
    w, h = map(int, sh('wm size').split()[-1].split('x')); sh(f'input swipe {w // 5} {h * 6 // 10} {w * 9 // 10} {h * 6 // 10} 250'); see('Yesterday', 10); time.sleep(3); shot('walk-yesterday') # the finger pulls the day before into the room
    b = see('The band: hours', 10)[3]; sh(f'input tap {b[0] + (b[2] - b[0]) * 25 // 48} {(b[1] + b[3]) // 2}'); time.sleep(1); shot('walk-hour')
    low = not find('kcal and')
    if low: down('kcal and'); shot('walk-hour-low') # on a small phone the words lie further down
    assert find('kcal and'), words()
    for _ in range(4):
        if find('Week', exact=True): break
        sh(f'input swipe {w // 2} {h * 35 // 100} {w // 2} {h * 9 // 10} 300'); time.sleep(1)
    tap('Evening', exact=True); time.sleep(2); shot('walk-evening'); tap('Whole day', exact=True)
    for s in ('Week', 'Month', 'Year'): tap(s, exact=True); time.sleep(2.5); shot('walk-' + s.lower())
    tap('Day', exact=True); down('How it is counted'); shot('walk-choices'); back()
def recorder():
    """The step recorder of Google's services is really asked, on a phone that has them, and takes nothing away while it knows nothing."""
    pretend(steps=120); page(); see('steps', 20); time.sleep(3); shot('walk-with-recorder'); down('How it is counted'); tap('How it is counted', exact=True); see('counts your steps by itself', 15); time.sleep(1); shot('walk-how')
    print('the recorder answers:', bool(find("Google's step recorder"))); back(); back()
def share():
    """The evening of yesterday goes to the other phone as a card: only what was chosen, and it opens large there."""
    pretend(days=60); page(); tap('Earlier', exact=True); see('Yesterday', 10); time.sleep(1); tap('Evening', exact=True); time.sleep(1.5); down('Make a card'); tap('Make a card', exact=True); see('A card of your walk', 15); time.sleep(2); shot('walk-make')
    if not find('Woven', exact=True): down('Woven') # their names lie under the pictures
    for look in ('Spool', 'Award', 'Trail', 'Loud', 'Receipt', 'Patch', 'Woven'):
        n = find(look, exact=True)
        for _ in range(3):
            if n: break
            row = see('Woven' if look != 'Woven' else 'Trail', 5, True)[3] if find('Woven', True) else see('Receipt', 5, True)[3]; d = -500 if look != 'Woven' else 500
            sh(f'input swipe 540 {row[1] - 60} {540 + d} {row[1] - 60} 300'); time.sleep(.8); n = find(look, exact=True)
        if n: tap(look, exact=True); time.sleep(1); shot('walk-look-' + look.lower())
    down('Distance'); tap('Distance', exact=True); time.sleep(.6); shot('walk-chosen') # the distance is not to be told
    tap('Send to a chat', exact=True); see('Send to', 20); time.sleep(1)
    w, h = map(int, sh('wm size').split()[-1].split('x'))
    if not find('Local User', exact=True): sh(f'input swipe {w // 2} {h * 58 // 100} {w // 2} {h * 25 // 100} 300'); time.sleep(1) # on a small phone the people lie under the lower part
    tap('Local User', exact=True); time.sleep(.6); shot('walk-to'); tap('Send', exact=True); time.sleep(3)
    home(A); tap('Contact', exact=True); n = see('A walk:', 90); time.sleep(.4); shot('walk-comes'); time.sleep(3); shot('walk-arrived'); heard = n[2] or n[1]; print('heard:', heard); assert 'evening' in heard and 'steps' in heard and ' km' not in heard and ' m,' not in heard, heard
    tap('A walk:'); see('The walk of', 20); time.sleep(2.5); shot('walk-large'); down('This is all that was sent'); shot('walk-large-foot'); assert not find('km'), words(); back()
def off():
    """Turned off with everything deleted: nothing is left on the page."""
    page(); down('Count my steps'); tap('Count my steps', exact=True); see('Stop counting?', 10); time.sleep(1); shot('walk-off'); tap('Stop and delete it', exact=True); see(INVITES, 20); time.sleep(4); shot('walk-again'); back()
