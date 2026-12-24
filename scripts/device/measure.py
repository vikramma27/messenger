"""Measurements of the release app on the emulator, each with a limit: a run whose numbers get worse than the limit fails.
Steps for run.py: STEPS="e2e:connect,talk measure:size,start,scroll,idle,memory,table"  (memory takes ten minutes).
The numbers go to OUT/measurements.json and as one table to OUT/measurements.md (and the job summary).
The emulator has no real graphics chip and shares the machine: its numbers are higher than a phone's; the limits allow for that."""
import json, os, re, statistics, time
import emu, e2e
from emu import sh, swipe, find, back

A, MAIN = e2e.A, e2e.MAIN
OUT = emu.OUT
# name -> (limit, unit, the bigger the worse)
LIMITS = {
    'size of the app (x86_64)': (50.0, 'MB'),
    'cold start': (4000, 'ms'),
    'warm start': (1500, 'ms'),
    'frames missed while scrolling a chat': (25.0, '%'),
    'processor, idle in front': (3.0, '% of one core'),
    'processor, idle in the background': (1.0, '% of one core'),
    'memory after ten minutes of use': (300.0, 'MB'),
}
got = {}

def keep(name, value, note=''):
    limit, unit = LIMITS[name]
    got[name] = {'value': round(value, 1), 'limit': limit, 'unit': unit, 'note': note, 'ok': value <= limit}
    json.dump(got, open(OUT + 'measurements.json', 'w', encoding='utf-8'), indent=1)
    print(f'   {name}: {value:.1f} {unit} (limit {limit})', flush=True)
    if value > limit: raise AssertionError(f'{name}: {value:.1f} {unit} is worse than the limit {limit}')

def size():
    keep('size of the app (x86_64)', os.path.getsize(e2e.REL) / 1e6)

def launched(cold):
    if cold: sh(f'am force-stop {A}'); time.sleep(2)
    else: sh('input keyevent KEYCODE_HOME'); time.sleep(2)
    out = sh(f'am start -W -n {A}{MAIN}', t=60)
    m = re.search(r'TotalTime: (\d+)', out)
    if not m: raise AssertionError(f'no start time in: {out[:200]}')
    time.sleep(2)
    return int(m.group(1))

def start():
    e2e.home(A)
    keep('cold start', statistics.median(launched(True) for _ in range(5)), 'median of 5, process ended before each')
    keep('warm start', statistics.median(launched(False) for _ in range(5)), 'median of 5, from the home screen')

def scroll():
    """Frames missed while flinging up and down through the chat with Contact (made by e2e:talk)."""
    e2e.home(A); emu.tap('Contact'); time.sleep(2); e2e.hide()
    sh(f'dumpsys gfxinfo {A} reset')
    for _ in range(6):
        swipe(540, 700, 540, 1900, 120); time.sleep(0.4)
        swipe(540, 1900, 540, 700, 120); time.sleep(0.4)
    g = sh(f'dumpsys gfxinfo {A}')
    total = int(re.search(r'Total frames rendered: (\d+)', g).group(1))
    janky = int(re.search(r'Janky frames: (\d+)', g).group(1))
    keep('frames missed while scrolling a chat', 100.0 * janky / max(total, 1), f'{janky} of {total} frames; the chat has the messages of the earlier steps, not 5,000')
    back()

def cpu_share(seconds):
    pid = e2e.pid(A).split()[0]
    hz = 100
    def ticks():
        f = sh(f'cat /proc/{pid}/stat').rsplit(')', 1)[1].split()
        return int(f[11]) + int(f[12])  # user and system time of the process
    t0, c0 = time.time(), ticks()
    time.sleep(seconds)
    return 100.0 * (ticks() - c0) / hz / (time.time() - t0)

def idle():
    e2e.home(A); time.sleep(10)
    keep('processor, idle in front', cpu_share(60), 'chat list shown, nothing happening, 60 s')
    sh('input keyevent KEYCODE_HOME'); time.sleep(10)
    keep('processor, idle in the background', cpu_share(60), 'app in the background, 60 s')

def memory():
    """Ten minutes of use: chats, the chat, settings, back; then what the app holds (PSS, after it was told to free memory)."""
    end = time.time() + 600
    while time.time() < end:
        e2e.home(A); emu.tap('Contact'); time.sleep(1); e2e.hide(); swipe(540, 900, 540, 1800, 200); back(); time.sleep(0.5)
        if find('Settings'): emu.tap('Settings'); time.sleep(1); back()
        time.sleep(1)
    pid = e2e.pid(A).split()[0]
    sh(f'am send-trim-memory {pid} RUNNING_LOW', ok=False); time.sleep(5)
    m = re.search(r'TOTAL PSS:\s+(\d+)', sh(f'dumpsys meminfo {A}')) or re.search(r'TOTAL\s+(\d+)', sh(f'dumpsys meminfo {A}'))
    keep('memory after ten minutes of use', int(m.group(1)) / 1024, 'PSS after ten minutes of moving between pages')

def table():
    rows = ['| Measurement | Value | Limit | Note |', '|---|---|---|---|']
    rows += [f"| {k} | {v['value']} {v['unit']} | {v['limit']} | {v['note']} |" for k, v in got.items()]
    text = '\n'.join(rows) + '\n'
    open(OUT + 'measurements.md', 'w', encoding='utf-8').write(text)
    if os.environ.get('GITHUB_STEP_SUMMARY'): open(os.environ['GITHUB_STEP_SUMMARY'], 'a', encoding='utf-8').write(text)
    print(text)
