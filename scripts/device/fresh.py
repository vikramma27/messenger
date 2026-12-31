"""What came with 1.9.0, once each, between two real apps: STEPS="e2e:connect,talk fresh:sos,room,guess,chain,status,pages". Each step ends on the other person's phone."""
import time
import e2e, emu
from emu import adb, sh, shot, words, tap, tapif, see, find, nodes, write
from e2e import A, B, home, front, hide
from waking import until, notes

def fields(): return sorted((n for n in nodes() if 'EditText' in (n[4] or '')), key=lambda n: n[3][1])
def touch(b): sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(.6)
def settings(row): e2e.myself(A); time.sleep(1); e2e.down('Settings', exact=True); tap('Settings', exact=True); time.sleep(1); e2e.down(row, exact=True); tap(row, exact=True); time.sleep(1.5)
def near(pkg, who, row): home(pkg); tap(who, exact=True); time.sleep(1.2); tap('More', exact=True); time.sleep(.8); tap('Between you two', exact=True); time.sleep(1.5); e2e.down(row); tap(row, exact=True); time.sleep(1.5)

def sos():
    """Set up, tried as a test, then sent in earnest with the volume key's way left to a hand: the page's own button is the test, and the tile sends."""
    settings('Silent SOS'); shot('fresh-sos-1-setup'); print('SOS page:', words()[:24]); tapif('Choose people', exact=True) or tap('Add', exact=True); time.sleep(1.5); tap('Contact', exact=True); time.sleep(1); shot('fresh-sos-2-people')
    if not find('Send a test'): tap('Add 1', exact=True); time.sleep(1.5)
    e2e.down('Send a test'); tap('Send a test', exact=True); time.sleep(1.5); shot('fresh-sos-3-counts'); see('Take it back', 8)
    sh('input keyevent 3'); until('B is called, as a test', lambda: 'est' in notes(B) and 'SOS' in notes(B), 90); print('B:', notes(B)[:500]); sh('cmd statusbar expand-notifications'); time.sleep(1.5); shot('fresh-sos-4-note'); sh('cmd statusbar collapse')
    settings('Silent SOS'); tap('End the test' if find('End the test') else 'I am safe'); time.sleep(1.5); tapif('End the test', exact=True)
    # The tile, on Android's own shelf: pressed like a hand would, with the app closed.
    tile = sh(f'cmd package query-services -a android.service.quicksettings.action.QS_TILE --brief | grep {A}/', ok=False).strip().splitlines(); assert tile, 'Android finds no tile'; tile = tile[-1].strip(); print('tile:', tile)
    time.sleep(3); sh('input keyevent 3'); sh(f'cmd statusbar add-tile {tile}'); time.sleep(2); sh('cmd statusbar expand-settings'); time.sleep(2); shot('fresh-sos-5-tile'); sh(f'cmd statusbar click-tile {tile}'); time.sleep(2); shot('fresh-sos-6-pressed'); sh('cmd statusbar collapse')
    home(B); tap('Local User', exact=True); time.sleep(16); shot('fresh-sos-7-chat'); print('B, in the chat:', words()[-14:]); tap('Open the SOS') if find('Open the SOS') else touch(max((n for n in nodes() if 'SOS' in (n[0] or '')), key=lambda n: n[3][1])[3]); time.sleep(1.5); shot('fresh-sos-8-theirs'); print('the page of B:', words()[:20])
    settings('Silent SOS'); tap('I am safe'); time.sleep(1.2); shot('fresh-sos-9-safe'); n = [x for x in nodes() if (x[1] or '') == 'I am safe']; touch(n[-1][3]) if n else tapif('Yes'); time.sleep(3)
    home(B); tap('Local User', exact=True); see('safe', 60); shot('fresh-sos-10-over')

def tone(long=40):
    """A sound file of [long] seconds for the phone, made here: one hum that changes its height every second."""
    import math, os, struct, wave
    p = emu.OUT + 'hum.wav'; w = wave.open(p, 'wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000)
    w.writeframes(b''.join(struct.pack('<h', int(9000 * math.sin(2 * math.pi * (220 + 40 * (i // 16000 % 8)) * i / 16000))) for i in range(16000 * long))); w.close()
    adb('push', p, '/sdcard/Download/hum.wav', t=120); os.remove(p)
    for to in ('', ' -n com.android.providers.media/.MediaScannerReceiver'): sh(f'am broadcast{to} -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/hum.wav', ok=False)
    sh('content call --uri content://media --method scan_volume --arg external_primary', ok=False, t=120); time.sleep(3)

def choose():
    """The song of [tone], through Android's own window for files."""
    tapif('Yes, these are headphones'); tap('Choose music', exact=True); time.sleep(1.2); shot('fresh-room-2-where'); tap('From this phone', exact=True); time.sleep(2.5); shot('fresh-room-2-files')
    if not find('hum.wav'): tapif('Show roots', exact=True); time.sleep(1.5); print('places:', words()[:16]); tapif('Downloads', exact=True); time.sleep(2.5)
    tap('hum.wav', 25); time.sleep(2)

def room():
    """One opens it with a file of the phone, the other comes in and presses play. On one phone only the app that asked last keeps the sound; two phones: spool.py."""
    tone(); home(A); tap('Contact', exact=True); time.sleep(1.2); tap('More', exact=True); time.sleep(.8); tap('Listening room', exact=True); time.sleep(1.5); shot('fresh-room-1-empty'); print(words()[:20])
    choose(); shot('fresh-room-3-chosen'); tapif('Send', exact=True); time.sleep(4); shot('fresh-room-4-open'); print('A:', words()[:20])
    home(B); tap('Local User', exact=True); time.sleep(2); shot('fresh-room-5-invited'); tapif('Look', exact=True); see('Join', 90); tap('Join', exact=True); time.sleep(6); shot('fresh-room-6-joined'); print('B:', words()[:20])
    from spool import players as playing; tap('Play for both', exact=True)
    until('a player runs', playing, 20); print('players that run:', playing())
    assert not find('00:00 long'), 'the length of the song is not known'; e2e.down('Leave the room')
    tap('Leave the room'); time.sleep(3); shot('fresh-room-7-left'); front(A); time.sleep(2); shot('fresh-room-8-alone'); tapif('Leave the room'); time.sleep(1)

def guess():
    near(A, 'Contact', 'Guess what I am doing'); e2e.down('Three at random', exact=True); tap('Three at random', exact=True); time.sleep(1); [emu.swipe(540, 800, 540, 1900, 300) for _ in range(2)]; time.sleep(1); shot('fresh-guess-1-ideas'); f = fields(); print('fields:', [n[1] for n in f]); right = f[1][1]
    knot = [n for n in nodes() if n[8] is not None and abs((n[3][1] + n[3][3]) // 2 - (f[1][3][1] + f[1][3][3]) // 2) < 90 and 'EditText' not in (n[4] or '')]; touch(knot[0][3]) if knot else touch([20, f[1][3][1], f[1][3][0], f[1][3][3]]); shot('fresh-guess-2-marked'); tap('Send', exact=True); time.sleep(3)
    home(B); tap('Local User', exact=True); see(right, 60); time.sleep(1); shot('fresh-guess-3-asked'); tap(right); time.sleep(1); tap('This is my guess', exact=True); time.sleep(6); shot('fresh-guess-4-opened'); print('B:', words()[-14:]); assert not find('This is my guess'), 'the guess is still open'
    home(A); tap('Contact', exact=True); time.sleep(3); shot('fresh-guess-5-told'); print('A:', words()[-14:])

def chain():
    near(A, 'Contact', 'Word chain'); shot('fresh-chain-1-new'); write('The first word', 'apple'); hide(); tap('Begin', exact=True); time.sleep(3); shot('fresh-chain-2-begun')
    home(B); tap('Local User', exact=True); see('Word chain', 60); shot('fresh-chain-3-card'); touch(max((n for n in nodes() if 'Word chain' in (n[0] or '')), key=lambda n: n[3][1])[3]); time.sleep(2); write('Your word', 'house'); hide(); tap('Tie it on', exact=True); time.sleep(1.2); shot('fresh-chain-4-wrong'); assert find('Tie it on'), 'house does not begin with e'
    sh('input keyevent 123 67 67 67 67 67 67'); touch(fields()[-1][3]); sh('input keyevent 123 67 67 67 67 67 67'); write('Your word', 'early'); hide(); tap('Tie it on', exact=True); see('turn', 20); time.sleep(1.5); shot('fresh-chain-5-tied')
    home(A); tap('Contact', exact=True); time.sleep(3); shot('fresh-chain-6-mine'); print('A:', words()[-12:])

def status():
    """For one person: they see that it is only for them."""
    from album import tab, press
    home(A); tab('Status'); press('Words'); write('Words of your status', 'Only you read this'); hide(); time.sleep(.5); shot('fresh-status-1-words'); tap('All contacts' if find('All contacts') else 'Who can see it'); time.sleep(1.2); tap('One person', exact=True); time.sleep(.8); shot('fresh-status-2-who'); tap('Contact', exact=True); time.sleep(1)
    tapif('Done', exact=True); time.sleep(.8); shot('fresh-status-3-ready'); print(words()[:20]); tap('Share', exact=True); time.sleep(5)
    home(B); tab('Status', B); time.sleep(3); shot('fresh-status-4-tab'); e2e.down('Local User'); tap('Local User'); time.sleep(1.2); shot('fresh-status-5-view'); print('B:', words()[:14])

def pages():
    """The quiet pages, for their looks."""
    e2e.myself(A); e2e.down('Then and now'); tap('Then and now', exact=True); time.sleep(1.5); shot('fresh-then'); settings('New versions'); shot('fresh-update'); e2e.down('What stays'); shot('fresh-update-2')
    home(A); tap('Contact', exact=True); time.sleep(1); tap('More', exact=True); time.sleep(.8); shot('fresh-menu')
