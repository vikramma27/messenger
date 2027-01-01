"""A whole visit to the app on an emulator: start it, sign two people up, play the steps, remove both accounts again.
STEPS="e2e:connect,talk games:alone new:lock" python run.py. A step that fails is written down and the next one still runs."""
import os, sys, time, traceback
import emu, e2e, examined, games, new, proofs, album, minds, measure, keyboard, fourwords, rosewood, twofold, hemline, older, chatmedia, ours, photos, cloud, trial, shade, walk, volume, stickers, waking, updates, near, fresh, worlds, seeker
from emu import adb, sh, shot, words, crashes

emu.start(memory=6144 if 'minds:' in os.environ.get('STEPS', '') else 3072) # a language model needs a phone with 4 GB or more
size, _, dpi = os.environ.get('SIZE', '1080x2340/450').partition('/')
sh(f"wm size {size}; wm density {dpi or 450}; cmd uimode night {'yes' if os.environ.get('DARK') == 'true' else 'no'}; svc power stayon true; settings put system accelerometer_rotation 0; settings put global hide_error_dialogs 1")
if os.environ.get('STEPS', '').startswith('examined:'): # only the packed app itself: nobody signs up
    try: examined.app()
    except BaseException: traceback.print_exc(limit=3); print('not right: examined:app'); emu.stop(); sys.exit(1)
    print('not right: nothing'); emu.stop(); sys.exit(0)
if os.environ.get('STEPS', '').startswith('older:'): older.fetch(os.environ['STEPS'].split()[0].partition(':')[2])
e2e.install()
emu.calm(); emu.night()
sh('setprop log.tag.unseen DEBUG') # both accounts lie on this one phone: the app that is not in front films all the same, which a real phone never does
bad = []
if os.environ.get('STEPS', '').startswith('trial:'): # measuring only: nobody signs up, nothing goes to the service
    trial.ready()
    for n in os.environ['STEPS'].split()[0].partition(':')[2].split(','):
        print('==', n, flush=True)
        try: getattr(trial, n)()
        except BaseException: bad.append(n); traceback.print_exc(limit=3); print('\n'.join(crashes()))
    print(open(emu.OUT + 'trial.md').read() if trial.rows else 'nothing measured'); print('not right:', bad or 'nothing'); emu.stop(); sys.exit(1 if bad else 0)
def androids():
    """Android 8.0 ends an app when a screen reader (or the tool that reads the screen here) comes or goes while a window closes; repaired by Google in 8.1. Only this one fault counts apart."""
    if sh('getprop ro.build.version.sdk', ok=False).strip() != '26': return 0, 0
    falls = adb('logcat', '-d', '-b', 'crash').split('FATAL EXCEPTION')[1:]
    return len(falls), sum('ViewRootImpl$AccessibilityInteractionConnectionManager.onAccessibilityStateChanged' in f for f in falls)
AGAIN = {'e2e:connect': e2e.connected} # what is looked at after such an end, instead of the whole step
def step(name, f):
    t = time.time(); print('==', name, flush=True)
    try: f(); print('   ok', round(time.time() - t), 's', flush=True)
    except BaseException as x:
        if name in AGAIN and emu.find('Open app again') and len(set(androids())) == 1 and androids()[0]:
            print('   ended by Android 8.0 itself, opened again', flush=True); emu.tap('Open app again'); time.sleep(4)
            try: AGAIN[name](); print('   ok', round(time.time() - t), 's', flush=True); return
            except BaseException: print('   not right after that either', flush=True)
        bad.append(name); traceback.print_exc(limit=3); shot('FAIL-' + name.replace(':', '-')); print('   there is:', words()[:40], flush=True)
        # At once: a later step empties Android's record, and then nobody knows any more why an app has stopped.
        fell = adb('logcat', '-d', '-b', 'crash', ok=False).strip()
        if fell: print('   Android 8.0 ended', *androids()[::-1], 'of them by itself (own, all)\n' + '\n'.join(l[:240] for l in fell.splitlines()[:140]), flush=True)
for n in ('joinA', 'joinB'): step('e2e:' + n, getattr(e2e, n))
for part in os.environ.get('STEPS', '').split():
    m, _, l = part.partition(':')
    for n in l.split(','): step(f'{m}:{n}', getattr({'e2e': e2e, 'walk': walk, 'volume': volume, 'waking': waking, 'updates': updates, 'near': near, 'fresh': fresh, 'worlds': worlds, 'seeker': seeker, 'games': games, 'new': new, 'proofs': proofs, 'album': album.run, 'minds': minds, 'measure': measure, 'keyboard': keyboard, 'fourwords': fourwords, 'rosewood': rosewood, 'twofold': twofold, 'hemline': hemline, 'older': older, 'chatmedia': chatmedia, 'ours': ours, 'photos': photos, 'shade': shade, 'cloud': cloud, 'trial': trial, 'stickers': stickers}[m], n))
for p in (e2e.A, e2e.B):
    # An app that was replaced by the public file for ARM is translated here, and libsignal does not live through that: it can sign nothing, so it cannot delete its account either.
    if p == e2e.A and updates.BORN and updates.BORN[0] != updates.abi(): print('not wiped:', p, 'is translated from', updates.abi()); continue
    step('wipe ' + p, lambda: e2e.wipe(p))
c = emu.ended(e2e.A)
falls, own = androids()
if own: print('ended by Android 8.0 itself:', own, 'of', falls)
if own and own == falls: c = []
slow = emu.stuck(e2e.A)
print('stuck:', len(slow)); print('\n'.join(slow[:110]))
emu.strangers()
print('crashes:', len(c)); print('\n'.join(c[:30]))
if c: # the lines that name the reason do not carry the name of the app: everything, and what was said just before
    whole = adb('logcat', '-d', '-b', 'crash').splitlines(); print('\n'.join('! ' + l for l in whole[:90]))
    said = adb('logcat', '-d', '-v', 'threadtime').splitlines(); at = next((i for i, l in enumerate(said) if 'Fatal signal' in l or 'FATAL EXCEPTION' in l), len(said))
    print('\n'.join('< ' + l[:240] for l in said[max(0, at - 120):at + 5]))
print('not right:', bad or 'nothing')
emu.stop(); sys.exit(1 if bad or c or slow else 0)
