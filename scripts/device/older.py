"""The newest app over an older one, the way it happens on a real phone: STEPS="older:RUN e2e:connect,talk older:update".
older:RUN (a whole build, by its number at GitHub) has to stand first: both people sign up with the apps of that build. older:update
then puts the newest app over the older one for A. B keeps the older one, so that a new and an older app talk to each other: its own update
cannot be tried, because GitHub signs the second app with a key made anew for every build, and Android takes no update signed by another key."""
import os, subprocess, time
import e2e
from emu import adb, sh, shot, words, tap, see, find, write, back
from e2e import A, B, front, home, pid

NEW = e2e.REL
OLD_SECOND = False # whether B really has an older app
FOLDER = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'older'))

def fetch(run):
    """Called before anything is installed: the apps of the older build take the place of the newest ones."""
    got = [subprocess.run(['gh', 'run', 'download', run, '-n', part, '-D', os.path.join(FOLDER, part)], timeout=300).returncode == 0 for part in ('app', 'app-second')]
    assert got[0], f'the app of the build {run} is no longer there'
    e2e.REL = os.path.join(FOLDER, 'app', 'app-x86_64.apk')
    global OLD_SECOND; OLD_SECOND = got[1]
    if got[1]: e2e.DBG = os.path.join(FOLDER, 'app-second', 'app-x86_64-debug.apk')
    else: print('the second app of that build is no longer there: B has the newest one from the start') # old and new still talk to each other, before the update
    print('the older apps are of the build', run)

def over(pkg, file):
    """Over the older one, nothing taken away: Android refuses it when the key is another one."""
    said = adb('install', '-r', '-t', file, t=300).splitlines()[-1]; print(pkg, 'newest over older:', said); assert 'Success' in said, said

def update():
    home(A); shot('up-0-before'); print('before:', words()[:20]); sh('input keyevent 3'); time.sleep(1); over(A, NEW)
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
    home(B); tap('Local User', exact=True); see('Something this large goes straight from phone to phone', 90); see('Update the app'); see('Here is the archive'); shot('up-far-2-old'); print('the older app says:', [w for w in words() if 'this large' in w], flush=True)
    e2e.say(B, 'Local User', 'I will update the app'); home(A); tap('Contact', exact=True); see('I will update the app', 60); shot('up-far-3-new'); back()

def __getattr__(name):
    if name.isdigit(): return lambda: None # fetched already, before the two signed up
    raise AttributeError(name)
