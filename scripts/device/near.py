"""Between two people, with two real apps: STEPS="e2e:connect,talk near:support,later,patch,greetings". A greeting itself waits for the morning: that it goes out is proven in NearsTest."""
import time
import e2e
from emu import sh, shot, words, tap, see, find, write, back, checked
from e2e import A, B, home, hide
from waking import until, notes

def page(pkg, who): home(pkg); tap(who, exact=True); time.sleep(1.2); tap('More', exact=True); time.sleep(.8); tap('Between you two', exact=True); time.sleep(1.5)

def support():
    page(A, 'Contact'); shot('near-1-page'); tap('I could use some support'); time.sleep(1.5); shot('near-2-asked'); sh('input keyevent 3'); until('B is told', lambda: 'support' in notes(B).lower(), 60)
    home(B); time.sleep(2); shot('near-3-glow'); tap('Local User', exact=True); see('I am here', 30); shot('near-4-strip'); tap('I am here', exact=True); time.sleep(2)
    page(A, 'Contact'); see('They know that you are here' if find('They know that you are here') else 'Contact', 20); shot('near-5-here'); tap('Put it out') if find('Put it out') else tap('I could use some support'); time.sleep(2)
    home(B); time.sleep(3); shot('near-6-out'); tap('Local User', exact=True); time.sleep(2); assert not find('I am here', exact=True), words()

def later():
    e2e.say(B, 'Local User', 'Which train do we take'); home(A); tap('Contact', exact=True); b = see('Which train do we take', 60)[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2; sh(f'input swipe {x} {y} {x} {y} 900'); time.sleep(1.5); shot('near-10-menu')
    tap('I answer later'); time.sleep(2); shot('near-11-later'); home(B); tap('Local User', exact=True); time.sleep(3); shot('near-12-told'); print('B sees:', words()[-12:]); assert find('later'), words()
    e2e.say(A, 'Contact', 'The one at seven'); home(B); tap('Local User', exact=True); see('The one at seven', 60); time.sleep(1.5); assert not find('answers later'), words(); shot('near-13-answered')

def patch():
    page(A, 'Contact'); e2e.down('Sew on a thank-you'); tap('Sew on a thank-you'); time.sleep(1.5); shot('near-20-choose'); tap('You listened', exact=True); time.sleep(.6); write('What for', 'For the long evening'); hide(); time.sleep(.5); shot('near-21-words'); tap('Sew it on', exact=True); time.sleep(2.5); shot('near-22-sewn')
    page(B, 'Local User'); e2e.down('For the long evening'); time.sleep(1); shot('near-23-theirs'); see('For the long evening', 30)

def greetings():
    for pkg, who in ((A, 'Contact'), (B, 'Local User')):
        page(pkg, who); e2e.down('Good morning and good night'); on = checked('Good morning and good night')
        if not on[0]: sh(f'input tap {on[2][0]} {on[2][1]}')
        time.sleep(2); shot('near-30-' + ('a' if pkg == A else 'b')); print(words()[:30])
    page(A, 'Contact'); e2e.down('Good morning at'); assert not find('Waits until'), words(); shot('near-31-both')
