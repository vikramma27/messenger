"""The assistant with a real model on the emulator, as a person uses it: a model is downloaded from Hugging Face in the app, then,
without any connection, it puts a sloppy English text right and says honestly that it does not write Tamil well enough.
think: the small one (Qwen3 0.6B), which the app itself calls "often wrong": it must answer in English about the matter, and quickly.
middle: Qwen3 1.7B, "mostly right": here the meaning has to be right, too (docs/TECHNOLOGY_SELECTION.md: what each model was measured to be good at). The time to the first word, the words per second and the
app's memory are written to OUT/minds.txt. Needs a phone with at least 4 GB (run.py starts the emulator with 6 GB for minds).
STEPS="minds:think" or "minds:middle" python run.py"""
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

def get(model='Qwen3 0.6B', wait=900):
    """Turns the assistant on and downloads a model in the app."""
    home(A); tap('Assistant', exact=True); time.sleep(1)
    maybe('Turn it on', 5); maybe('Not now', 3) # the offer to lock it
    see('Simple helpers are on', 90); shot('minds-01-simple')
    for _ in range(5): # the card may be half behind the line one writes in
        if find('Choose a model'): break
        emu.swipe(540, 1400, 540, 800, 300); time.sleep(1)
    tap('Choose a model'); see(model, 60, exact=True); shot('minds-02-list')
    near(model, 'Get it')
    if not maybe('Download', 8): tap('Use mobile data', 8, exact=True)
    t = time.time(); end = t + wait
    while time.time() < end and not find('In use', exact=True): time.sleep(3)
    see('In use', 5, exact=True); note(f'{model}: download and check {time.time() - t:.0f} s'); shot('minds-03-here')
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

def ask(start, field, text, to, ok, name):
    """[start]: the tile on the empty page. After an answer the tiles are gone, so the page is cleared first."""
    if not find(start, exact=True): tap('More', exact=True); tap('Clear this page')
    topmost({'en': 'English', 'ta': 'தமிழ்', 'tl': 'Tanglish'}[to])
    tap(start, exact=True)
    write(field, text); hide()
    before = {n[1] for n in nodes() if n[1]}
    tap('Send', exact=True)
    said, first, speed, top = answer(before | {text})
    shot('minds-' + name)
    note(f'{name}: first word after {first if first is None else round(first, 1)} s, {speed if speed is None else round(speed, 1)} words/s, app memory up to {top} MB: {said[:200]!r}')
    assert first is not None, 'no answer came'
    assert ok(said), f'not the right answer: {said!r}'

def think(model='Qwen3 0.6B', strict=False):
    """Real model, real engine, x86_64: download, then without any connection rewrite an English text; Tamil it leaves alone, and says which model can."""
    get(model)
    note(f'app memory with the model loaded and idle: {memory()} MB')
    sh('svc wifi disable; svc data disable', ok=False); time.sleep(3) # from here on the phone is offline: nothing may need the internet
    note('offline: ' + sh('dumpsys connectivity | grep -m1 "Active default network"', ok=False))
    try:
        ask('Rewrite my text', 'Text to rewrite', 'Cannot come tomorrow because of being sick, is meeting on Friday instead good for you', 'en',
            lambda s: re.search(r'friday', s, re.I) is not None and not TAMIL.search(s) and (not strict or re.search(r'sick|unwell|\bill\b|not feeling', s, re.I) is not None), 'rewrite')
        ask('Translate a text', 'Text to translate', 'I will be late today, start dinner without me.', 'ta', lambda s: 'does not write Tamil well enough' in s, 'tamil-left-alone')
    finally:
        sh('svc wifi enable; svc data enable', ok=False); time.sleep(3)
        out = os.environ.get('OUT', 'build/device')
        os.makedirs(out, exist_ok=True)
        open(os.path.join(out, 'minds.txt'), 'w', encoding='utf-8').write('\n'.join(LOG) + '\n')

def middle(): think('Qwen3 1.7B', strict=True)
