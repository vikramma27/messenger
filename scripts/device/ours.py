"""What the app opens and shows is its own: a day and a time, the sounds of the phone, passing on, saving. On the installed app, after e2e:connect."""
import time
import emu, e2e, album
from album import hold, press
from e2e import A, B, home
from emu import back, find, nodes, see, sh, shot, tap, words

def _box(name):
    """Where the thing with this name lies."""
    see(name, 10); return next(n[3] for n in reversed(nodes()) if name in (n[0], n[1], n[2]))
def _stock():
    """No window of Android lies over the app."""
    top = sh('dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity"', ok=False); assert e2e.A in top or e2e.B in top, f'another window is in front: {top}'

def when():
    """A reminder for a message at a day and a time of one's own: the calendar, the cords, typing."""
    home(A); tap('Contact', exact=True); see('Message', 15); emu.write('Message', 'Bring the ladder back'); tap('Send', exact=True); time.sleep(1.5); e2e.hide()
    hold('Bring the ladder back'); press('Remind me'); time.sleep(1); shot('when-choices'); tap('Type a time', exact=True); see('Show the calendar', 10); time.sleep(1.5); _stock(); shot('when-typed'); e2e.hide(); tap('Show the calendar', exact=True); see('Later month', 10); time.sleep(1.2); shot('when-open')
    tap('Later month', exact=True); time.sleep(.4); shot('when-month-moves'); time.sleep(1); shot('when-month')
    d = next(n for n in nodes() if any(' 15' in w or '15 ' in w for w in (n[1], n[2]) if len(w) > 8)); b = d[3]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(.2); shot('when-day-sewn'); time.sleep(1); shot('when-day')
    if not find('Hour'): tap('Time', exact=True); time.sleep(1)
    b = _box('Hour'); x = (b[0] + b[2]) // 2; y = (b[1] + b[3]) // 2; sh(f'input swipe {x} {y} {x} {y - (b[3] - b[1]) // 3} 700'); time.sleep(1); shot('when-hour')
    b = _box('Minute'); x = (b[0] + b[2]) // 2; y = (b[1] + b[3]) // 2; sh(f'input swipe {x} {y} {x} {y - (b[3] - b[1]) // 2} 120'); time.sleep(.25); shot('when-minute-runs'); time.sleep(2); shot('when-minute')
    said = [w for w in words() if w.startswith('Remind me ')]; print('the button says:', said); tap(said[-1], exact=True); see('Reminder set for', 10); shot('when-set'); print([w for w in words() if 'Reminder set' in w])

def sounds():
    """The sounds of a real phone in our own list."""
    e2e.section(A, 'Notifications and sounds'); e2e.down('Loom'); tap('Loom', exact=True); time.sleep(1.5); tap('Calls', exact=True); time.sleep(1); e2e.down('Pick a sound'); tap('Pick a sound'); see('of this phone', 10); time.sleep(2); _stock(); shot('sounds-list')
    rows = [n for n in nodes() if n[0] and n[3][1] > emu.high() * .3 and n[0] not in ('A file of your own', 'Use this sound')]; assert rows, words(); print('sounds:', [n[0] for n in rows][:12])
    b = rows[1][3]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(.6); shot('sounds-playing'); time.sleep(1); use = [w for w in words() if w.startswith('Use ')]; assert use and use[-1] != 'Use this sound', words()
    tap(use[-1], exact=True); time.sleep(1.5); shot('sounds-used'); assert find(use[-1][4:]), words()

def share():
    """A document and the invitation go to another app: ours is the question, Android's window stays shut."""
    album.push('paper'); album.attach('Document'); album.file_of('Plan for the weekend'); album.maybe('Send', 5); time.sleep(5); hold('Plan for the weekend'); press('Share outside the app'); see('Share with', 15); time.sleep(1.5); _stock(); shot('share-document'); tap('Close', exact=True); time.sleep(1); assert not find('Share with')
    home(A); e2e.down('Bring somebody in'); tap('Bring somebody in'); see('Your invitation', 15); e2e.down('Send as a link'); tap('Send as a link', exact=True); see('Send the link with', 15); time.sleep(1.5); _stock() # no picture: the page with the invitation is kept from screenshots, and the question over it too
    print('apps:', words()[:30]); tap('Close', exact=True); time.sleep(1); assert not find('Send the link with')
    tap('Send as a link', exact=True); see('Send the link with', 15); time.sleep(1); skip = {'Send the link with', 'Close'}
    app = next(n for n in nodes() if n[0] and n[0] not in skip and n[3][1] > _box('Send the link with')[3]); print('taken:', app[0]); b = app[3]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(4); shot('share-other-app')
    print('in front:', sh('dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity"', ok=False).strip()); home(A)

def save():
    """A chat is exported into the downloads: no window of Android, and a whole file."""
    sh('rm -rf /sdcard/Download/*', ok=False); home(A); tap('Contact', exact=True); see('Message', 15); tap('Contact', exact=True); time.sleep(1.5); e2e.down('Export the chat'); tap('Export the chat'); see('Where should it be saved?', 10); time.sleep(1); shot('save-where')
    tap('In Downloads'); see('The chat was exported to Downloads.', 30); _stock(); shot('save-done'); tap('Open', exact=True); time.sleep(3); shot('save-open'); print('open:', words()[:12]); tap('Close', exact=True) if find('Open with') else None; time.sleep(1.5); e2e.front(A); see('Export the chat', 10); got = sh('ls -lR /sdcard/Download', ok=False); print(got); assert 'chat.zip' in got, got
    tap('Export the chat'); tap('Another place'); time.sleep(3); shot('save-another-place'); back(); time.sleep(1.5); see('Export the chat', 10)
