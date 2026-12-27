"""What the app opens and shows is its own: a day and a time, the sounds of the phone, passing on, saving. On the installed app, after e2e:connect."""
import os, time, zipfile
import emu, e2e, album
from album import hold, press
from e2e import A, B, front, home
from emu import adb, back, find, nodes, see, sh, shot, tap, tapif, words

def _box(name):
    """Where the thing with this name lies."""
    see(name, 10); return next(n[3] for n in reversed(nodes()) if name in (n[0], n[1], n[2]))
def _stock():
    """No window of Android lies over the app."""
    top = sh('dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity"', ok=False); assert e2e.A in top or e2e.B in top, f'another window is in front: {top}'

def _api(): return int(sh('getprop ro.build.version.sdk'))
def _tell(far):
    """An old phone takes a file into its lists only when it is told to."""
    for to in ('', ' -n com.android.providers.media/.MediaScannerReceiver'): sh(f"am broadcast{to} -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d 'file://{far.replace(' ', '%20')}'", ok=False)
    time.sleep(3)
def _file(name, folder='Download'):
    """A file in Android's own window. On Android 8 its downloads show only what a browser has fetched: the way goes through the memory of the phone."""
    time.sleep(3); print('   the window for files:', words()[:20], flush=True)
    if not find(name):
        if tapif('More options', True): time.sleep(1); tapif('Show internal storage', True) or back(); time.sleep(1.5)
        tapif('Show roots', True); time.sleep(1.5); there = words(); print('   its places:', there, flush=True)
        own = [w for w in (sh('settings get global device_name', ok=False).strip(), sh('getprop ro.product.model').strip(), 'Internal storage', 'Internal shared storage') if w in there]
        tap(own[0] if own else 'Downloads', exact=True); time.sleep(2)
        if not find(name): album.reach(folder, 4, True); tap(folder, exact=True); time.sleep(2)
        album.reach(name, 4)
    shot('old-file-' + name.split()[0]); album.named(name); time.sleep(3)
def _store(name, root=''):
    """Android's own window for a new file: what it offers is taken, or this place of it."""
    time.sleep(3)
    if root: tap('Show roots', exact=True); time.sleep(1.5); tap(root, exact=True); time.sleep(2)
    shot(name); print('   the window for a new file:', words()[:20], flush=True); assert e2e.maybe('Save', 5) or e2e.maybe('SAVE', 3), words()
def _lay(): return set(sh('find /sdcard/Download /sdcard/Documents /sdcard/Pictures -type f', ok=False).splitlines())
def _got(was):
    """The one new file, as it lies on the phone."""
    end = time.time() + 20
    while not (more := _lay() - was) and time.time() < end: time.sleep(1)
    print('   new on the phone:', more, flush=True); assert len(more) == 1, more; far = more.pop(); near = os.path.join(album.MADE, 'got'); os.makedirs(album.MADE, exist_ok=True); adb('pull', far, near); return far, near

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

def _playing():
    """The files the player of the phone holds open at this moment, as Android itself tells it."""
    said = sh("dumpsys media.player | grep -E '/(storage|mnt|data|system)/'; for p in $(pidof mediaserver); do su 0 ls -l /proc/$p/fd; done 2>/dev/null | grep -E ' -> /(storage|mnt|data|system)/'", ok=False)
    return {l.split(' -> ')[-1].strip() for l in said.splitlines()}
def _heard(folder, what, s):
    """Whether the copy in this folder was played within so many seconds."""
    end = time.time() + s; open_ = set()
    while time.time() < end:
        now = _playing(); open_ |= now; hit = [l for l in now if f'/{folder}/Morning tune' in l]
        if hit: print(f'   {what} plays', hit, flush=True); return True
    print(f'   {what}: not heard yet. The player had open:', sorted(open_), flush=True)
def _fell():
    """Every app that crashed on this phone, Android's own too, with its reason."""
    said = [l[:260] for l in adb('logcat', '-d', '-b', 'crash', ok=False).splitlines() if l.strip()]; print('   what crashed on this phone:', len(said), 'lines', *said[:70], sep='\n     ', flush=True)
def _no():
    """No to Android's question. A crash of Android's own bar may lie over it: it is written down and put aside."""
    if find('has stopped') or find('keeps stopping'): shot('old-android-fell'); _fell(); tapif('Close app'); time.sleep(4)
    assert e2e.maybe('DENY', 8) or e2e.maybe('Deny', 3), words(); time.sleep(1.5)

def ownsound():
    try: _ownsound()
    finally: _fell()
def _ownsound():
    """Below Android 10: a file of one's own for calls and for messages. Android asks for access only at the touch, a no is told; after a new start of the app a message and a call really play the file."""
    assert _api() < 29; album.push('tune'); sent = open(os.path.join(album.MADE, album.THINGS['tune'][1]), 'rb').read()
    def sheet(kind): tap(kind, exact=True); time.sleep(1); e2e.down('Pick a sound'); tap('Pick a sound'); see('of this phone', 10); time.sleep(1.5)
    e2e.section(A, 'Notifications and sounds'); e2e.down('Loom'); tap('Loom', exact=True); time.sleep(1.5); sheet('Calls'); _stock(); shot('old-own-before')
    tap('A file of your own', exact=True); time.sleep(2); shot('old-own-asked'); print('   Android asks:', words(), flush=True); _no()
    see('allow access to files when Android asks', 10); shot('old-own-no'); tap('Ask again', exact=True); time.sleep(2); tap('ask again'); time.sleep(.8); shot('old-own-asked-again'); _no()
    see('switch on Storage under Permissions', 10); shot('old-own-no-for-good'); tap('Open settings', exact=True); time.sleep(3); e2e.down('Permissions'); tap('Permissions', exact=True); time.sleep(2); tap('Storage', exact=True); time.sleep(1.5); shot('old-own-allowed'); back(); time.sleep(1); back(); time.sleep(2)
    if not find('A file of your own', True): front(A)
    tap('A file of your own', exact=True); _file('Morning tune'); see('Use Morning tune', 15); _stock(); shot('old-own-sound'); tap('Use Morning tune', exact=True); time.sleep(1.5); shot('old-own-sound-used'); assert find('Morning tune'), words()
    for _ in range(3): emu.swipe(540, 800, 540, 1700, 300); time.sleep(.5)
    sheet('Messages'); tap('A file of your own', exact=True); _file('Morning tune'); tap('Use Morning tune', 15, True); time.sleep(2); shot('old-own-sound-messages')
    print('   on the phone:', sh('ls -l /sdcard/Ringtones /sdcard/Notifications', ok=False), sh('content query --uri content://media/external/audio/media --projection _id:_data:mime_type:is_ringtone:is_notification', ok=False), sep='\n', flush=True)
    for folder in ('Ringtones', 'Notifications'):
        near = os.path.join(album.MADE, 'got'); adb('pull', f'/sdcard/{folder}/Morning tune.wav', near); assert open(near, 'rb').read() == sent, f'{folder}: the copy is not whole'
    sh(f'am force-stop {A}'); time.sleep(2); home(A); time.sleep(4); sh('input keyevent 3'); time.sleep(2) # everything from here on is the app started anew, and out of sight
    print('   what Android has for the messages:', sh("dumpsys notification --noredact | grep -oE \"mId='messages[^']*'|mSound=content://media/external[^, ]*\"", ok=False).split(), sh("dumpsys audio | grep -iE 'ringer mode|mode \\(ext'", ok=False).split('\n')[:3], flush=True)
    for p in (A, B): sh(f'pm grant {p} android.permission.RECORD_AUDIO', ok=False)
    for said in ('The kettle is on', 'The tea is ready'): # the first may still find the app on its way out of sight
        home(B); tap('Local User', exact=True); see('Message', 15); emu.write('Message', said); e2e.hide(); tap('Send', exact=True); heard = _heard('Notifications', 'the message', 20)
        if heard: break
        front(A); time.sleep(3); sh('input keyevent 3'); time.sleep(2)
    sh('cmd statusbar expand-notifications'); time.sleep(1.5); shot('old-own-message'); sh('cmd statusbar collapse'); time.sleep(1); assert heard, 'the message did not play the chosen sound'
    tap('Voice call'); heard = _heard('Ringtones', 'the call', 20); shot('old-own-call')
    if not heard: front(A); heard = _heard('Ringtones', 'the call with the app in front', 15); shot('old-own-call-front')
    e2e.callpage(B); e2e.press('End'); assert heard, 'the call did not ring with the chosen sound'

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
    sh('rm -rf /sdcard/Download/*', ok=False); home(A); tap('Contact', exact=True); see('Message', 15); tap('Contact', exact=True); time.sleep(1.5); e2e.down('Export the chat'); tap('Export the chat')
    if _api() < 29: # only Android's window can make a file there
        was = _lay(); _store('old-save-where'); see('The chat was exported.', 30); shot('old-save-done'); assert not find('Open', True), words(); far, near = _got(was); names = zipfile.ZipFile(near).namelist(); print('   in it:', names); assert far.endswith('chat.zip') and 'chat.txt' in names; return
    see('Where should it be saved?', 10); time.sleep(1); shot('save-where')
    tap('In Downloads'); see('The chat was exported to Downloads.', 30); _stock(); shot('save-done'); tap('Open', exact=True); time.sleep(3); shot('save-open'); print('open:', words()[:12]); tap('Close', exact=True) if find('Open with') else None; time.sleep(1.5); e2e.front(A); see('Export the chat', 10); got = sh('ls -lR /sdcard/Download', ok=False); print(got); assert 'chat.zip' in got, got
    tap('Export the chat'); tap('Another place'); time.sleep(3); shot('save-another-place'); back(); time.sleep(1.5); see('Export the chat', 10)

def kept():
    """Below Android 10: a document and a picture out of a chat are saved whole; the document opens, and the phone knows the picture."""
    album.push('paper'); sent = open(os.path.join(album.MADE, album.THINGS['paper'][1]), 'rb').read(); album.attach('Document'); _file('Plan for the weekend'); album.maybe('Send', 5); time.sleep(5); sh('rm -f /sdcard/Download/Plan*'); shot('old-document')
    was = _lay(); hold('Plan for the weekend'); press('Save to this phone'); _store('old-document-where', 'Downloads'); see('Saved', 30); shot('old-document-saved'); far, near = _got(was); assert open(near, 'rb').read() == sent, 'the saved document is not the one that was sent'
    print('   apps for a document:', sh('cmd package query-activities --brief -a android.intent.action.VIEW -t application/pdf -d content://a/b', ok=False).split()); sh('am start -a android.intent.action.VIEW_DOWNLOADS', ok=False); time.sleep(4); shot('old-downloads'); print('   the downloads:', words()[:20], flush=True)
    album.named('Plan for the weekend'); time.sleep(5); shot('old-document-open'); by = sh('dumpsys activity activities | grep -m1 mResumedActivity', ok=False).strip(); print('   the document is opened by:', by, words()[:12], flush=True)
    album.push('lake'); _tell('/sdcard/Pictures/Lake.png'); album.attach('Gallery'); _file('Lake.png', 'Pictures'); tapif('Open', True) or tapif('OPEN', True); see('Add words', 30); time.sleep(2); tap('Send', exact=True); time.sleep(6); shot('old-picture')
    was = _lay(); hold('Photo'); press('Save to this phone'); _store('old-picture-where'); see('Saved', 30); far, near = _got(was); print('   its first bytes:', open(near, 'rb').read(12)); name = far.split('/')[-1]; end = time.time() + 60; known = ''
    while name not in known and time.time() < end: time.sleep(3); known = sh('content query --uri content://media/external/images/media --projection _display_name:mime_type:_size', ok=False)
    print('   pictures the phone knows:', known); sh('am start -a android.intent.action.MAIN -c android.intent.category.APP_GALLERY', ok=False); time.sleep(6); shot('old-gallery'); print('   the gallery:', words()[:20]); assert name in known, 'no gallery finds the saved picture'
    assert 'Pdf' in by, f'the saved document is not opened as what it is: {by}'
