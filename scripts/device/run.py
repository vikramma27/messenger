"""A whole visit to the app on an emulator: start it, sign two people up, play the steps, remove both accounts again.
STEPS="e2e:connect,talk games:alone new:lock" python run.py. A step that fails is written down and the next one still runs."""
import os, sys, time, traceback
import emu, e2e, games, new, proofs, album, minds, measure, keyboard, fourwords, rosewood, twofold, hemline, older
from emu import adb, sh, shot, words, crashes

emu.start(memory=6144 if 'minds:' in os.environ.get('STEPS', '') else 3072) # a language model needs a phone with 4 GB or more
size, _, dpi = os.environ.get('SIZE', '1080x2340/450').partition('/')
sh(f"wm size {size}; wm density {dpi or 450}; cmd uimode night {'yes' if os.environ.get('DARK') == 'true' else 'no'}; svc power stayon true; settings put system accelerometer_rotation 0; settings put global hide_error_dialogs 1")
if os.environ.get('STEPS', '').startswith('older:'): older.fetch(os.environ['STEPS'].split()[0].partition(':')[2])
e2e.install()
emu.calm()
bad = []
def step(name, f):
    t = time.time(); print('==', name, flush=True)
    try: f(); print('   ok', round(time.time() - t), 's', flush=True)
    except BaseException as x:
        bad.append(name); traceback.print_exc(limit=3); shot('FAIL-' + name.replace(':', '-')); print('   there is:', words()[:40], flush=True)
for n in ('joinA', 'joinB'): step('e2e:' + n, getattr(e2e, n))
for part in os.environ.get('STEPS', '').split():
    m, _, l = part.partition(':')
    for n in l.split(','): step(f'{m}:{n}', getattr({'e2e': e2e, 'games': games, 'new': new, 'proofs': proofs, 'album': album.run, 'minds': minds, 'measure': measure, 'keyboard': keyboard, 'fourwords': fourwords, 'rosewood': rosewood, 'twofold': twofold, 'hemline': hemline, 'older': older}[m], n))
for p in (e2e.A, e2e.B): step('wipe ' + p, lambda: e2e.wipe(p))
c = [l for l in crashes() if 'relay' in l or e2e.A in l]
slow = emu.stuck(e2e.A)
print('stuck:', len(slow)); print('\n'.join(slow[:110]))
print('crashes:', len(c)); print('\n'.join(c[:30]))
if c: # the lines that name the reason do not carry the name of the app: everything, and what was said just before
    whole = adb('logcat', '-d', '-b', 'crash').splitlines(); print('\n'.join('! ' + l for l in whole[:90]))
    said = adb('logcat', '-d', '-v', 'threadtime').splitlines(); at = next((i for i, l in enumerate(said) if 'Fatal signal' in l or 'FATAL EXCEPTION' in l), len(said))
    print('\n'.join('< ' + l[:240] for l in said[max(0, at - 120):at + 5]))
print('not right:', bad or 'nothing')
emu.stop(); sys.exit(1 if bad or c or slow else 0)
