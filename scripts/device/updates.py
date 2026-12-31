"""The app renews itself over the real network, twice: STEPS="e2e:connect,talk updates:byhand,byitself". For this the app under test is a try build whose address leads to a
release with a higher number, and that one leads to a third (brand.properties, updates=). The first time a person touches everything; the second time nobody touches anything."""
import re, time
import e2e
import older
from emu import sh, shot, words, tap, tapif, see, find, nodes, checked
from e2e import A, B, home, pid
from waking import until, notes

def version(): return re.search(r'versionName=(\S+)', sh(f'dumpsys package {A}'))[1]
def abi(): return re.search(r'primaryCpuAbi=(\S+)', sh(f'dumpsys package {A}'))[1]
def calls(on=None):
    """Android's switch for calls over the locked screen, as a person sets it. Its own installer takes it away from what is installed by hand; the app's updater must not."""
    if on: sh(f'cmd appops set {A} USE_FULL_SCREEN_INTENT allow', ok=False)
    return sh(f'cmd appops get {A} USE_FULL_SCREEN_INTENT', ok=False).strip().splitlines()[-1:]
BORN = [] # what the app was built for before the update
def sdk(): return int(sh('getprop ro.build.version.sdk'))
def page(): e2e.myself(A); e2e.down('Settings', exact=True); tap('Settings', exact=True); time.sleep(1); e2e.down('New versions', exact=True); tap('New versions', exact=True); time.sleep(1.5)
def kept():
    """What was there before is there now: the chat, its messages, and that they still reach each other."""
    home(A); see('Contact', 40, exact=True); shot('updates-9-chats'); tap('Contact', exact=True); time.sleep(1.5); print('in the chat:', words()[:14])
    # The public file is for ARM. On this machine Android translates it, and libsignal does not live through that: such an app cannot even sign up (31 December, 52947534344 and 52947538486).
    if BORN and BORN[0] != abi(): print('the new version is translated from', abi(), 'here: whether messages arrive is for older:update to say'); return
    text = f'After {version()}'; e2e.say(B, 'Local User', text); home(A); tap('Contact', exact=True); see(text, 60)

def byhand():
    calls(True); was = version(); BORN[:] = [abi()]; before = older.allowed(A); page(); shot('updates-1-page'); tapif('Look now', exact=True); until('it is found, or already brought', lambda: find('is there') or find('is ready'), 90); time.sleep(1); shot('updates-2-found'); print('found:', [w for w in words() if 'ersion' in w])
    if not find('is ready'): tapif('Get it'); see('is ready', 240)
    shot('updates-3-ready'); tap('Install', exact=True); time.sleep(1.5)
    if find('Allow it once'): # Android's own switch, on its own page
        shot('updates-4-allow'); tap('Open the page', exact=True); time.sleep(3); shot('updates-5-switch'); print('the page of Android:', words()[:8])
        may = lambda: 'allow' in sh(f'cmd appops get {A} REQUEST_INSTALL_PACKAGES', ok=False).split('REQUEST_INSTALL_PACKAGES')[-1][:12]
        for _ in range(3): # its switch is built differently in each Android: the row itself is touched, and Android is asked whether it is on
            if may(): break
            tap('Allow from this source'); time.sleep(2)
        assert may(), f'Android does not allow it: {words()}'; print('allowed', flush=True); sh('input keyevent 4'); time.sleep(2.5); shot('updates-6-back')
        if not [n for n in nodes() if 'installer' in (n[6] or '')]: tapif('Install', exact=True) # Android does not ask yet
    end = time.time() + 60 # Android asks: Update, Install, in small or capital letters
    while time.time() < end and version() == was:
        n = next((n for n in nodes() if (n[1] or '').lower() in ('update', 'install') and n[6] and 'installer' in n[6]), None)
        if n: shot('updates-7-android'); b = n[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}')
        time.sleep(2)
    until('the newer version is there', lambda: version() != was, 90); print('was', was, 'is', version()); time.sleep(8); shot('updates-8-after')
    print('calls over the locked screen after the update:', calls()); lost = before - older.allowed(A); assert not lost, lost
    t = time.time(); until('the new version runs by itself: else messages would wait until somebody opens it', lambda: pid(A), 90); print('runs again by itself:', pid(A), 'after', round(time.time() - t) + 8, 's'); kept(); page(); shot('updates-10-newest')

def byitself():
    """Nobody touches the app: from Android 12 on it is simply there. Before that Android wants to be asked, and one notification stands there."""
    was = version(); BORN[:] = [abi()]; sh(f'cmd appops set {A} REQUEST_INSTALL_PACKAGES allow') # what a person allows once: byhand does it by touch
    page(); tapif('Look now', exact=True); until('it is found, or already brought', lambda: find('is there') or find('is ready'), 90)
    for n in ('Also over mobile data',): # the network of the emulator may count as a dear one
        e2e.down(n); on = checked(n)
        if not on[0]: sh(f"input tap {on[2][0]} {on[2][1]}"); time.sleep(1)
    shot('updates-20-switches'); sh('input keyevent 3'); t = time.time()
    ready = lambda: 'A new version is ready' in notes(A)
    if sdk() >= 31: until('it renews itself, or Android wants to be asked', lambda: version() != was or ready(), 420); print('renewed' if version() != was else 'Android asks first, as it does when the app did not come from the app itself', 'after', round(time.time() - t), 's', flush=True)
    if sdk() >= 31 and version() != was:
        until('it renews itself', lambda: version() != was, 420); print('was', was, 'is', version(), 'after', round(time.time() - t), 's, nobody touched anything'); time.sleep(12)
        until('the new version runs: else messages would wait', lambda: pid(A), 90); assert 'is ready' not in notes(A), notes(A)[:600]; kept()
    else:
        until('it says so', ready, 420); assert version() == was; sh('cmd statusbar expand-notifications'); time.sleep(1.5); shot('updates-21-note'); tap('A new version is ready'); time.sleep(3); shot('updates-22-asks')
        n = next((n for n in nodes() if (n[1] or '').lower() in ('update', 'install')), None); assert n, words(); b = n[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); until('it is there', lambda: version() != was, 90); print('was', was, 'is', version(), 'after one touch'); time.sleep(8); kept()
