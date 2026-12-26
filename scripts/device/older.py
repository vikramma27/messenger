"""The newest app over an older one, the way it happens on a real phone: STEPS="older:RUN e2e:connect,talk older:update".
older:RUN (a whole build, by its number at GitHub) has to stand first: both people sign up with the apps of that build. older:update
then puts the newest app over the older one for A. B keeps the older one, so that a new and an older app talk to each other: its own update
cannot be tried, because GitHub signs the second app with a key made anew for every build, and Android takes no update signed by another key."""
import os, subprocess, time
import e2e
from emu import adb, sh, shot, words, tap, see, find, write, back
from e2e import A, B, front, home, pid

NEW = e2e.REL
FOLDER = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'older'))

def fetch(run):
    """Called before anything is installed: the apps of the older build take the place of the newest ones."""
    got = [subprocess.run(['gh', 'run', 'download', run, '-n', part, '-D', os.path.join(FOLDER, part)], timeout=300).returncode == 0 for part in ('app', 'app-second')]
    assert got[0], f'the app of the build {run} is no longer there'
    e2e.REL = os.path.join(FOLDER, 'app', 'app-x86_64.apk')
    if got[1]: e2e.DBG = os.path.join(FOLDER, 'app-second', 'app-x86_64-debug.apk')
    else: print('the second app of that build is no longer there: B has the newest one from the start') # old and new still talk to each other, before the update
    print('the older apps are of the build', run)

def both():
    """For a step that needs an older app on B as well: a build of a push to main has none, and the visit would say nothing about older ones."""
    assert e2e.DBG.startswith(FOLDER), 'B has the newest app: take an older build that was started by hand, it has a second app'

def over(pkg, file):
    """Over the older one, nothing taken away: Android refuses it when the key is another one."""
    said = adb('install', '-r', '-t', file, t=300).splitlines()[-1]; print(pkg, 'newest over older:', said); assert 'Success' in said, said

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

def __getattr__(name):
    if name.isdigit(): return lambda: None # fetched already, before the two signed up
    raise AttributeError(name)
