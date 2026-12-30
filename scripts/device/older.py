"""The newest app over an older one, the way it happens on a real phone: STEPS="older:RUN e2e:connect,talk older:update".
older:RUN (a whole build, by its number at GitHub) has to stand first: both people sign up with the apps of that build. older:update
then puts the newest app over the older one for A. B keeps the older one, so that a new and an older app talk to each other: its own update
cannot be tried, because GitHub signs the second app with a key made anew for every build, and Android takes no update signed by another key."""
import os, re, subprocess, time
import e2e
from emu import adb, sh, shot, words, tap, see, find, write, back, nodes
from e2e import A, B, front, home, pid

NEW = e2e.REL
OLD_SECOND = False # whether B really has an older app
KNOWS = False # whether that app is 1.2.0 or newer: it tells what was played, leaves groups quietly and takes files straight from phone to phone
FOLDER = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'older'))


def fetch(run):
    """Called before anything is installed: the apps of the older build take the place of the newest ones."""
    got = [subprocess.run(['gh', 'run', 'download', run, '-n', part, '-D', os.path.join(FOLDER, part)], timeout=300).returncode == 0 for part in ('app', 'app-second')]
    assert got[0], f'the app of the build {run} is no longer there'
    e2e.REL = os.path.join(FOLDER, 'app', 'app-x86_64.apk')
    global OLD_SECOND, KNOWS; OLD_SECOND = got[1]; KNOWS = int(run) > 51983538456 # the last build of 1.1.0
    if got[1]: e2e.DBG = os.path.join(FOLDER, 'app-second', 'app-x86_64-debug.apk')
    else: print('the second app of that build is no longer there: B has the newest one from the start') # old and new still talk to each other, before the update
    print('the older apps are of the build', run)

def both():
    """For a step that needs an older app on B as well: a build of a push to main has none, and the visit would say nothing about older ones."""
    assert e2e.DBG.startswith(FOLDER), 'B has the newest app: take an older build that was started by hand, it has a second app'

SWITCHES = ('USE_FULL_SCREEN_INTENT', 'POST_NOTIFICATION', 'SCHEDULE_EXACT_ALARM', 'RUN_ANY_IN_BACKGROUND')
def allowed(pkg):
    """All that Android allows an app: the permissions, the switches of its settings, and that the battery saver leaves it alone."""
    said = sh(f'dumpsys package {pkg}'); got = {n for n in re.findall(r'(android\.permission\.\w+): granted=true', said)}
    for op in SWITCHES: got.add(op + ': ' + ' '.join(re.findall(rf'{op}: (\w+)', sh(f'cmd appops get {pkg} {op}', ok=False))))
    return got | {'battery: ' + str(pkg in sh('dumpsys deviceidle whitelist', ok=False))}
def over(pkg, file):
    """Over the older one, nothing taken away: Android refuses it when the key is another one. All that was allowed stays allowed."""
    for op in SWITCHES[:1]: sh(f'cmd appops set {pkg} {op} allow', ok=False)
    before = allowed(pkg); assert any('POST_NOTIFICATIONS' in x or 'INTERNET' in x for x in before), before
    said = adb('install', '-r', '-t', file, t=300).splitlines()[-1]; print(pkg, 'newest over older:', said); assert 'Success' in said, said
    now = allowed(pkg); lost = before - now
    if 'android.permission.USE_EXACT_ALARM' in now: lost.discard('SCHEDULE_EXACT_ALARM: allow') # the newer app may ring to the minute without the switch: Android gives it that by itself, and nobody is asked
    print('allowed before:', len(before), sorted(x for x in before if ':' in x), 'lost by the update:', sorted(lost) or 'nothing'); assert not lost, lost

def locked():
    """Calls over the locked screen, with Android's real switch: taken away it is said once, closed it stays closed, allowed again it is gone. Android 14 and newer."""
    if int(sh('getprop ro.build.version.sdk')) < 34: print('Android asks nothing here'); return
    turn = lambda how: (sh('input keyevent 3'), time.sleep(1), sh(f'cmd appops set {A} USE_FULL_SCREEN_INTENT {how}'), time.sleep(1), front(A), time.sleep(3))
    home(A); tap('Calls', exact=True); time.sleep(1); turn('allow'); assert not find('when locked'), words()
    turn('ignore'); see('Calls no longer show when locked', 10); shot('lock-1-taken'); tap('Calls no longer show when locked'); time.sleep(3); shot('lock-2-switch'); print('the switch:', words()[:8]); back(); time.sleep(1)
    tap('Not now', exact=True); time.sleep(1); assert not find('when locked'), words()
    sh(f'am force-stop {A}'); home(A); tap('Calls', exact=True); time.sleep(2); assert not find('when locked'), 'closed, and it asks again after a new start'
    turn('allow'); turn('ignore'); see('Calls no longer show when locked', 10); turn('allow'); assert not find('when locked'), words(); shot('lock-3-allowed')

def update():
    both(); home(A); shot('up-0-before'); print('before:', words()[:20]); sh('input keyevent 3'); time.sleep(1); over(A, NEW)
    # Nobody opens the app after an update: Android tells it, and a message still comes.
    time.sleep(8); e2e.heartbeat(); e2e.say(B, 'Local User', 'Sent while nobody had opened the new app'); sh('input keyevent 3')
    end = time.time() + 90
    while 'Sent while nobody' not in sh('dumpsys notification --noredact', ok=False) and time.time() < end: time.sleep(2)
    print('after the update, not opened: the app is', pid(A) or 'not running'); shot('up-1-not-opened')
    assert 'Sent while nobody' in sh('dumpsys notification --noredact', ok=False), 'no news of a message after the update, until the app is opened'
    home(A); see('Contact', 60); shot('up-2-chats'); tap('Contact'); see('Sent while nobody had opened the new app', 40); see('Hello from the first phone'); see('Got it. This is the second one'); shot('up-3-chat')
    e2e.say(A, 'Contact', 'From the new app to the old one'); home(B); see('From the new app to the old one', 60); shot('up-4-old')
    e2e.say(B, 'Local User', 'And from the old one to the new'); home(A); tap('Contact'); see('And from the old one to the new', 60); shot('up-5-both-ways'); back()
    # What the older app did not have yet has its place in the older data too.
    home(A); tap('You', exact=True); time.sleep(1); tap('Note to self'); time.sleep(1.5); write('Message', 'First note after the update'); tap('Send', exact=True); time.sleep(1.5); e2e.hide(); see('First note after the update'); shot('up-6-note')

def lost():
    """In the older app A deletes the chat and B writes: the chat is in no list there. The new version goes over it: the chat is in the list, with what B wrote."""
    both(); e2e.delete_chat()
    e2e.say(B, 'Local User', 'Written while the older app hid it'); time.sleep(6); home(A); time.sleep(3); shot('lost-1-older')
    print('the older app shows it:', bool(find('Written while the older app hid it')))
    over(A, NEW); time.sleep(8); home(A); see('Written while the older app hid it', 90); shot('lost-2-back')
    tap('Written while the older app hid it'); time.sleep(2); see('Written while the older app hid it', 10); shot('lost-3-open')
    assert not find('Hello from the first phone'), 'what was deleted is there again'
    e2e.say(A, 'Contact', 'Found it'); home(B); see('Found it', 60)

def _voice(pkg, who, ms=4000):
    """Records in the open chat, by holding the round button."""
    home(pkg); tap(who, exact=True); time.sleep(1.5); e2e.hide(); r = see('Record a voice message', 20)[3]; x, y = (r[0] + r[2]) // 2, (r[1] + r[3]) // 2
    sh(f'input swipe {x} {y} {x} {y} {ms}', t=60); time.sleep(4)

def small():
    """The new app (A) and the older one (B): a voice message that was played, dressed words, and a group left quietly. The older one must stand all of it."""
    assert OLD_SECOND, 'the second app of that build is gone, so both would be new: take a build that still has it (the code of 1.1.0: 51980190964)'
    for p in (A, B): sh(f'pm grant {p} android.permission.RECORD_AUDIO', ok=False)
    if adb('install', '-r', '-t', NEW, t=300).splitlines()[-1] != 'Success': raise AssertionError('the newest app does not go over the older one')
    # Played: the new one tells the older one that it listened. The older one does not know this word and goes on as before.
    _voice(B, 'Local User'); shot('os-1-old-recorded'); home(A); tap('Contact', exact=True); see('Play', 60, True); time.sleep(1); e2e.hide(); shot('os-2-new-got-it'); tap('Play', exact=True); time.sleep(7); shot('os-3-new-played')
    e2e.say(B, 'Local User', 'Still here after it was played'); shot('os-4-old-after-played'); home(A); tap('Contact', exact=True); see('Still here after it was played', 60)
    # And the other way: the older one plays, the new one shows nothing that is not known.
    _voice(A, 'Contact'); home(B); tap('Local User', exact=True); time.sleep(4); e2e.hide(); b = max((n[3] for n in nodes() if 'Play' in (n[1], n[2])), key=lambda r: r[1]); sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(7); shot('os-5-old-played')
    home(A); tap('Contact', exact=True); time.sleep(2); e2e.hide(); shot('os-6-new-sees'); assert any(w.startswith('Played') for w in words()) == KNOWS, 'told that it was played' if not KNOWS else 'the older app tells that it was played, and nothing shows it'
    # The bar over the keyboard, with the real keyboard of a phone; what it writes is readable in the older app.
    write('Message', 'Bring the red rope'); sh('input keycombination 113 29'); time.sleep(1.5); see('Bold', 10); shot('os-7-bar'); tap('Bold', exact=True); time.sleep(1); shot('os-8-bold'); e2e.hide(); tap('Send', exact=True); time.sleep(2)
    write('Message', '- rope'); e2e.hide(); tap('Send', exact=True); time.sleep(3); shot('os-9-new-dressed')
    home(B); tap('Local User', exact=True); see('Bring the red rope', 60); time.sleep(1); e2e.hide(); shot('os-10-old-dressed')
    # Leaving quietly.
    home(A); tap('New chat'); time.sleep(1); tap('New group', exact=True); time.sleep(1.5); write('Name', 'Rope makers'); e2e.hide(); see('Contact', 10, True); tap('Contact', exact=True); time.sleep(1); tap('Create', exact=True); time.sleep(4)
    see('Message', 20); write('Message', 'Welcome to the group'); tap('Send', exact=True); time.sleep(2); home(B); see('Rope makers', 60); tap('Rope makers', exact=True); see('Welcome to the group', 60); shot('os-11-old-group')
    home(A); tap('Rope makers', exact=True); time.sleep(1.5); e2e.hide(); tap('Rope makers', exact=True); time.sleep(1.5); e2e.down('Leave the group', 12); tap('Leave the group', exact=True); see('Leave quietly', 10); time.sleep(1); shot('os-12-new-asks'); tap('Leave', exact=True); time.sleep(4)
    home(B); tap('Rope makers', exact=True); see('left', 60); time.sleep(1); e2e.hide(); shot('os-13-old-after-leaving'); print('the older one says:', words()[:40])
    assert KNOWS or not any('quietly' in w for w in words()), 'these are words of the new app: B is not the older one'
    # The older one has the group now, and goes on with it.
    write('Message', 'I keep the group'); e2e.hide(); tap('Send', exact=True); see('I keep the group', 10); tap('Rope makers', exact=True); time.sleep(2); shot('os-14-old-info'); print('members in the older one:', words()[:40]); assert not find('Local User', exact=True), 'whoever left still stands in the list of the older app'
    e2e.say(B, 'Local User', 'And we still talk'); home(A); tap('Contact', exact=True); see('And we still talk', 60); shot('os-15-new-end')

def group():
    """A group with an older app in it: STEPS="older:RUN e2e:connect older:first,group". The newest app makes it, both write and read, and who is taken out hears nothing more."""
    both(); home(A); tap('New chat'); time.sleep(1); tap('New group', exact=True); time.sleep(1.5); write('Name', 'Kites'); e2e.hide(); e2e.down('Contact', exact=True); tap('Contact', exact=True)
    tap('Create', exact=True); time.sleep(4); see('Message'); e2e.say(A, 'Kites', 'From the new app to everybody'); shot('og-1-new')
    home(B); see('Kites', 60); tap('Kites', exact=True); see('From the new app to everybody', 60); shot('og-2-old')
    e2e.say(B, 'Kites', 'From the old one to everybody'); home(A); tap('Kites', exact=True); see('From the old one to everybody', 60); shot('og-3-both-ways')
    tap('Kites'); time.sleep(1.5); e2e.down('Contact', exact=True); tap('Contact', exact=True); see('Remove from the group'); shot('og-4-member'); tap('Remove from the group'); time.sleep(3)
    home(B); tap('Kites', exact=True); see('removed you from the group', 60); shot('og-5-out')
    e2e.say(A, 'Kites', 'Only for who is still in'); time.sleep(10); home(B); tap('Kites', exact=True); time.sleep(2); assert not find('Only for who is still in'), 'the older app reads on after it was removed'

def first():
    """Only A gets the newest app: from here on a new and an older one talk to each other."""
    both(); home(A); over(A, NEW); home(A); see('Contact', 60)

def far():
    """After update: the new app sends a file that only goes straight from phone to phone. The older app cannot do that: it reads what to do, in
    plain words, and shows no file that would never come. Both go on talking."""
    assert OLD_SECOND, 'B has no older app: take a build that still has its second app (app-second), this visit would prove nothing'
    size = 120_000_000
    sh(f'head -c {size} /dev/urandom > /sdcard/Download/archive.zip; content call --uri content://media --method scan_volume --arg external_primary', t=300)
    home(A); tap('Contact', exact=True); time.sleep(1.5); tap('Attach', exact=True); time.sleep(1.2); e2e.down('Document', exact=True); tap('Document', exact=True); time.sleep(3)
    if not find('archive.zip'):
        for t in ('Show roots', 'Downloads'):
            if find(t): tap(t); time.sleep(2)
    tap('archive.zip'); see('Add words', 60); write('Add words', 'Here is the archive'); e2e.hide(); tap('Send', exact=True); see('Goes when both phones are online', 120); shot('up-far-1-new')
    if KNOWS: # it takes the file itself; on one phone both are never open at once, so it only has to say truthfully what it waits for
        home(B); tap('Local User', exact=True); see('Here is the archive', 90); see('archive.zip'); time.sleep(3); shot('up-far-2-old'); print('the older app shows:', words()[:14], flush=True); assert not find('Update the app'), 'an app that can take the file asks for an update'
    else: home(B); tap('Local User', exact=True); see('Something this large goes straight from phone to phone', 90); see('Update the app'); see('Here is the archive'); shot('up-far-2-old'); print('the older app says:', [w for w in words() if 'this large' in w], flush=True)
    e2e.say(B, 'Local User', 'I will update the app'); home(A); tap('Contact', exact=True); see('I will update the app', 60); shot('up-far-3-new'); back()

def __getattr__(name):
    if name.isdigit(): return lambda: None # fetched already, before the two signed up
    raise AttributeError(name)
