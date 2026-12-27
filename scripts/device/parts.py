"""Android examines every part of the packed app, as every phone does when the app is installed. A part it refuses ends the app as soon as somebody opens the page it belongs to,
and no test before the packing can see it. Nobody signs up, nothing goes to the service."""
import re, time
import emu, e2e
from emu import adb, sh

REFUSED = re.compile(r'Verification error in|Verifier rejected|failed to verify|VerifyError|Verification failed on class')

def app():
    adb('logcat', '-G', '16M', ok=False); adb('logcat', '-c', ok=False)
    print('installed:', adb('install', '-r', '-t', e2e.REL, t=300).splitlines()[-1], flush=True); time.sleep(5)
    t = time.time(); said = sh(f'cmd package compile -m verify -f {e2e.A}', t=600); print('examined:', said.strip()[-200:], round(time.time() - t), 's', flush=True)
    assert 'Success' in said, 'Android did not examine the app'
    state = [l.strip() for l in sh(f'dumpsys package dexopt', ok=False).split(f'[{e2e.A}]')[-1].splitlines()[:6]]; print('state:', state, flush=True)
    assert any('status=verify' in l for l in state), 'Android does not say that the app is examined'
    lines = adb('logcat', '-d', '-b', 'all', ok=False).splitlines(); bad = [l for l in lines if REFUSED.search(l)]
    print('lines of the examiner:', sum('dex2oat' in l for l in lines), '; refused:', len(bad), flush=True)
    print('\n'.join('   ! ' + l[:700] for l in bad[:20]), flush=True)
    assert not bad, 'Android refuses a part of the app'
