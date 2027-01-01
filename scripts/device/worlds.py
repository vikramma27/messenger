"""The pages of the worlds, with the real packed app: STEPS="e2e:connect,talk worlds:sky,garden,atlas,shapes,thread". Each page is opened and used by touch, one thing is sent to the other one, and it is opened there.
How fast each page draws is written down as well; a virtual phone without a graphics chip draws much slower than a real one."""
import re, time
import e2e, emu
from emu import adb, sh, shot, words, tap, tapif, see, find, write, back, swipe
from e2e import A, B, home, hide

def drawn(pkg, what):
    """How many pictures the page drew in five seconds."""
    sh(f'dumpsys gfxinfo {pkg} reset', ok=False); time.sleep(5); s = sh(f'dumpsys gfxinfo {pkg}', ok=False)
    m = {k: (re.search(k + r': (\S+)', s) or [0, '?'])[1] for k in ('Total frames rendered', '50th percentile', '95th percentile')}; print('   drawn in 5 s,', what + ':', m, flush=True)
def world(name):
    home(A); tap('Play', exact=True); time.sleep(1.5); e2e.down(name); shot('worlds-0-play'); tap(name); time.sleep(3)
def sent(n, what):
    """The page where to send it: to the other one, and there it is opened."""
    see('Contact', 20); shot(f'worlds-{n}-send'); tap('Contact', exact=True); time.sleep(1.5); tap('Done', exact=True); time.sleep(4); shot(f'worlds-{n}-sent'); print('   after sending:', words()[-14:], flush=True)
    home(B); tap('Local User', exact=True); time.sleep(5); shot(f'worlds-{n}-there'); print('   it came:', words()[-14:], flush=True); assert find(what), 'it did not come'; tap(what); time.sleep(4); shot(f'worlds-{n}-opened'); print('   opened there:', words()[:12], flush=True); back()
def sky():
    world('Gravity'); shot('worlds-1-sky'); drawn(A, 'the sky')
    for x in (300, 760): swipe(x, 1000, x + 130, 1330, 900); time.sleep(2); shot(f'worlds-1-thrown-{x}')
    tap('Stop the time'); see('Let time go on'); tap('One small step on'); tap('Let time go on'); see('Stop the time'); tap('Skies and tasks'); time.sleep(1.5); shot('worlds-1-skies'); tap('Tasks', exact=True); time.sleep(1.5); shot('worlds-1-tasks'); back(); time.sleep(1); back() if not find('More', exact=True) else None
    tap('More', exact=True); time.sleep(.8); tap('Send this sky'); time.sleep(1.5); sent('1', 'Tap to go on with it')
def garden():
    world('Small garden'); shot('worlds-2-begin'); e2e.down('Meadow'); tap('Meadow', exact=True); time.sleep(1.5); shot('worlds-2-how'); e2e.down('Begin', exact=True); tap('Begin', exact=True); time.sleep(4); shot('worlds-2-garden'); drawn(A, 'the garden')
    tap('Rain', exact=True); swipe(400, 900, 600, 1000, 2500); shot('worlds-2-rain'); tap('More', exact=True); tap('Ten days ahead'); time.sleep(6); shot('worlds-2-later'); assert find('Day 1') or find('Day 2'), words()
    tap('Diary', exact=True); time.sleep(1.5); shot('worlds-2-diary'); back(); time.sleep(1); tap('More', exact=True); tap('Send to a chat'); time.sleep(1.5); sent('2', 'Tap to grow the same one')
def atlas():
    world('Atlas of history'); shot('worlds-3-map'); drawn(A, 'the map')
    for k in range(3): tap('The next moment'); time.sleep(2)
    shot('worlds-3-card'); swipe(300, 900, 800, 1000, 500); time.sleep(1); shot('worlds-3-turned'); tapif('Close the card', exact=True); time.sleep(1)
    tap('Search', exact=True); time.sleep(1); write('A word, a place or a year', 'Chola'); hide(); time.sleep(1.5); shot('worlds-3-search'); back(); time.sleep(1)
    tapif('Close the card', exact=True); tap('More', exact=True); tap('Side by side'); time.sleep(2); shot('worlds-3-beside'); back(); time.sleep(1); tap('More', exact=True); tap('Guess the year'); time.sleep(2); shot('worlds-3-guess'); back(); time.sleep(1)
    tap('More', exact=True); tap('Send this moment'); time.sleep(1.5); sent('3', 'History. Tap to open')
def far():
    """The atlas as a whole: the ball in the night, time that runs, a journey, a town, the travels, five questions."""
    def menu(x): tapif('Close the card', exact=True); tap('More', exact=True); time.sleep(.8); tap(x); time.sleep(2)
    world('Atlas of history'); time.sleep(3); shot('far-0-map'); menu('The whole earth'); time.sleep(3); shot('far-1-ball'); drawn(A, 'the ball'); swipe(300, 900, 850, 900, 500); time.sleep(2); shot('far-1-turned')
    tap('Let the time run fast'); drawn(A, 'the ball while time runs'); shot('far-2-runs'); tapif('Let the time stand')
    tap('Journeys', exact=True); time.sleep(1.5); shot('far-3-journeys'); e2e.down('On the Silk Road'); tap('On the Silk Road'); time.sleep(4); shot('far-3-first'); tapif('Wait here')
    for k in range(3): tap('The next halt'); time.sleep(3.5); shot(f'far-3-halt-{k}')
    drawn(A, 'a journey'); tap('End the journey'); time.sleep(1); tap('Near you', exact=True); time.sleep(1.5); shot('far-4-which'); write('A town or a country', 'Madurai'); hide(); time.sleep(1); tap('Madurai'); time.sleep(2); shot('far-4-near'); back(); time.sleep(1)
    menu('Something new'); time.sleep(3); shot('far-5-new'); menu('Your travels'); shot('far-5-travels'); back(); time.sleep(1); menu('Five questions'); time.sleep(2); shot('far-6-five'); tap('End the questions'); time.sleep(1)
    tap('Search', exact=True); time.sleep(1); write('A word, a place or a year', 'lighthouse'); hide(); time.sleep(1.5); shot('far-7-search')
    back(); time.sleep(1); home(A); sh('am start -a android.intent.action.VIEW -d open:atlas -n ' + A + '/app.relay.MainActivity', ok=False); time.sleep(3); see('Time wheel'); shot('far-8-from-outside')
def shapes():
    """A voice message becomes shapes, and the shapes become a real video, made by the encoder of the phone."""
    sh(f'pm grant {A} android.permission.RECORD_AUDIO'); home(A); tap('Contact', exact=True); b = see('Record a voice message')[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2; sh(f'input swipe {x} {y} {x} {y} 7000'); time.sleep(4); shot('worlds-4-voice')
    import album; album.hold('You: Voice message'); shot('worlds-4-menu'); album.press('See it as shapes'); time.sleep(3)
    for k in ('Rings', 'Hills', 'Sparks', 'Cloth', 'Bells', 'Knot'):
        if tapif(k, exact=True): time.sleep(1.5); shot('worlds-4-' + k.lower())
    tapif('Play', exact=True); drawn(A, 'the shapes'); tapif('Got it', exact=True); time.sleep(1); find('Make a video') or tap('moved by the sound'); tap('Make a video'); time.sleep(4); shot('worlds-4-takes'); tapif('Finish the video'); see('Your video is ready', 180); shot('worlds-4-ready'); tap('Save it on this phone'); time.sleep(4); print(words()[-10:]); tap('In Downloads', exact=True); time.sleep(5); shot('worlds-4-saved')
    f = [l for l in sh("find /sdcard/ -name '*.mp4' -mmin -5", ok=False).splitlines() if l.strip()]; assert f, 'no video on the phone'; to = emu.OUT + 'shapes.mp4'; adb('pull', f[-1].strip(), to)
    b = open(to, 'rb').read(); print('   the video:', len(b), 'bytes', [k.decode() for k in (b'avc1', b'hvc1', b'mp4a') if k in b], flush=True); assert b'moov' in b and (b'avc1' in b or b'hvc1' in b) and b'mp4a' in b, 'no picture or no sound in the video'
def thread_():
    home(A); tap('Contact', exact=True); time.sleep(1); tap('Attach', exact=True); time.sleep(1.5); e2e.down('Countdown'); tap('Countdown', exact=True); see('A new countdown'); shot('worlds-5-new'); tap('Go on to the knots'); time.sleep(2.5); shot('worlds-5-knots')
    e2e.down('Empty. Touch to tie something in'); b = [n for n in emu.nodes() if 'Touch to tie something in' in (n[1] + n[2])][0][3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); see('Tie it in'); write('Your words', 'The first knot'); hide(); shot('worlds-5-sheet'); tap('Tie it in', exact=True); time.sleep(2.5); shot('worlds-5-tied')
    tap('Start it and send it'); time.sleep(4)
def thread():
    thread_(); shot('worlds-5-begun'); home(B); tap('Local User', exact=True); time.sleep(5); shot('worlds-5-there'); print(words()[-14:]); tap('Until your birthday'); time.sleep(2.5); shot('worlds-5-theirs'); assert not find('The first knot'), 'the words can be read before their day'
def site():
    """The pictures of the website: -f size=824x1784/320, by day and at night. After e2e:connect."""
    import album
    world('Gravity')
    for x in (240, 640, 860): swipe(x, 900 + x // 4, x + 150, 1230, 900); time.sleep(3)
    album.tidy_bar(); time.sleep(5); shot('worlds-1-shown'); world('Atlas of history')
    for _ in range(3): tap('The next moment'); time.sleep(2)
    album.tidy_bar(); time.sleep(3); shot('worlds-3-shown'); tapif('Close the card', exact=True); tap('More', exact=True); time.sleep(.8); tap('The whole earth'); time.sleep(4); album.tidy_bar(); time.sleep(2); shot('worlds-3-earth'); thread_(); album.tidy_bar(); time.sleep(9); shot('worlds-5-started')
