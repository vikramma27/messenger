"""The assistant with a real model on the emulator, as a person uses it: the small model (Qwen3 0.6B) is downloaded from
Hugging Face in the app, then it translates in both directions. The time to the first word, the words per second and the
app's memory are written to OUT/minds.txt. Needs a phone with at least 4 GB (run.py starts the emulator with 6 GB for minds).
STEPS="minds:think" python run.py"""
import os, re, time
import emu
from emu import sh, see, tap, write, back, shot, find, nodes
from e2e import A, home, hide, maybe

TAMIL = re.compile('[\u0b80-\u0bff]')
LOG = []

def note(s): print('  ', s, flush=True); LOG.append(s)

def near(label, button):
    """Taps [button] in the row of [label]: the one nearest to it from top to bottom."""
    l = see(label, 30, exact=True)[3]; y = (l[1] + l[3]) // 2
    b = min([n for n in nodes() if button in (n[1], n[2])], key=lambda n: abs((n[3][1] + n[3][3]) // 2 - y))[3]
    sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(0.6)

def memory():
    """The app's memory in MB (PSS, all of it: Java, native code and the model's pages that are in memory)."""
    m = re.search(r'TOTAL PSS:\s+(\d+)', sh(f'dumpsys meminfo {A}', ok=False)) or re.search(r'TOTAL\s+(\d+)', sh(f'dumpsys meminfo {A}', ok=False))
    return int(m[1]) // 1024 if m else -1

def get():
    """Turns the assistant on and downloads the small model in the app."""
    home(A); tap('Assistant', exact=True); time.sleep(1)
    maybe('Turn it on', 5)
    see('Simple helpers are on', 90); shot('minds-01-simple')
    tap('Choose a model'); see('Qwen3 0.6B', 60, exact=True); shot('minds-02-list')
    near('Qwen3 0.6B', 'Get it')
    if not maybe('Download', 8): tap('Use mobile data', 8, exact=True)
    t = time.time(); end = t + 900
    while time.time() < end and not find('In use', exact=True): time.sleep(3)
    see('In use', 5, exact=True); note(f'download and check of 343 MB: {time.time() - t:.0f} s'); shot('minds-03-here')
    back(); time.sleep(1)

def answer(before, s=300):
    """Waits for the assistant's answer: the first word, then until it is written out ("Thinking on this phone…" is gone) and
    nothing changes for 4 seconds. Memory is read meanwhile."""
    t = time.time(); first = None; last = ''; still = time.time(); top = memory()
    while time.time() - t < s:
        n = nodes(); busy = any(x[1].startswith('Thinking on this phone') for x in n)
        texts = [x[1] for x in n if x[1] and x[1] not in before and len(x[1]) > 1 and not x[1].startswith('Thinking on this phone') and x[1] != 'Assistant']
        now = max(texts, key=len) if texts else ''
        if now and first is None: first = time.time() - t
        if now != last: last, still = now, time.time()
        elif first is not None and not busy and time.time() - still > 4: break
        top = max(top, memory()); time.sleep(0.5)
    took = still - t - (first or 0)
    return last, first, (len(last.split()) / took if first is not None and took > 0.5 else None), top

def topmost(label):
    """Taps the highest of several with this name: the language chips at the top, not those under an answer."""
    see(label, 20, exact=True); b = min([n for n in nodes() if label in (n[1], n[2])], key=lambda n: n[3][1])[3]
    sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(0.5)

def translate(text, to, ok, name):
    maybe('Translate a text', 3) # afterwards the chip "Translate to ..." stays
    topmost({'en': 'English', 'ta': 'தமிழ்', 'tl': 'Tanglish'}[to])
    write('Text to translate', text); hide()
    before = {n[1] for n in nodes() if n[1]}
    tap('Send', exact=True)
    said, first, speed, top = answer(before | {text})
    shot('minds-' + name)
    note(f'{name}: first word after {first if first is None else round(first, 1)} s, {speed if speed is None else round(speed, 1)} words/s, app memory up to {top} MB: {said[:200]!r}')
    assert first is not None, 'no answer came'
    assert ok(said), f'not the right answer: {said!r}'

def think():
    """Real model, real engine, x86_64: download, then without any connection translate Tanglish to English and English to Tamil."""
    get()
    note(f'app memory with the model loaded and idle: {memory()} MB')
    sh('svc wifi disable; svc data disable', ok=False); time.sleep(3) # from here on the phone is offline: nothing may need the internet
    note('offline: ' + sh('dumpsys connectivity | grep -m1 "Active default network"', ok=False))
    try:
        translate('Naalaiku office leave, veetla dhaan irupen.', 'en', lambda s: re.search(r'tomorrow|home|leave|office', s, re.I) is not None and not TAMIL.search(s), 'tanglish-to-english')
        translate('I will be late today, start dinner without me.', 'ta', lambda s: TAMIL.search(s) is not None, 'english-to-tamil')
    finally:
        sh('svc wifi enable; svc data enable', ok=False); time.sleep(3)
        out = os.environ.get('OUT', 'build/device')
        os.makedirs(out, exist_ok=True)
        open(os.path.join(out, 'minds.txt'), 'w', encoding='utf-8').write('\n'.join(LOG) + '\n')
