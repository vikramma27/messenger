"""Measurements of the release app on the emulator, each with a limit: a run whose numbers get worse than the limit fails.
Steps for run.py: STEPS="e2e:connect,talk measure:size,start,scroll,cloth,history,idle,call,rest,leaks,memory,table"  (rest and memory take ten minutes each).
The numbers go to OUT/measurements.json and as one table to OUT/measurements.md (and the job summary).
The emulator has no real graphics chip and shares the machine: its numbers are higher than a phone's; the limits allow for that."""
import json, os, re, statistics, time
import emu, e2e, proofs
from emu import sh, swipe, find, back, tap, tapif, shot, see

A, B, MAIN = e2e.A, e2e.B, e2e.MAIN
OUT = emu.OUT
# name -> (limit, unit, the bigger the worse)
LIMITS = {
    'size of the app (x86_64)': (50.0, 'MB'),
    'cold start': (4000, 'ms'),
    'warm start': (1500, 'ms'),
    'frames missed more in a chat than in a list of Android itself': (10.0, 'points'),
    'frames missed more on a page with the large cloth than in a list of Android itself': (10.0, 'points'),
    'frames missed more with 5,000 messages than with 60': (10.0, 'points'),
    'voice call connected after answering': (8.0, 's'),
    'processor in a voice call': (60.0, '% of one core'),
    'data in a minute of a voice call': (1500.0, 'kB'),
    'processor, idle in front': (3.0, '% of one core'),
    'processor, idle in the background': (1.0, '% of one core'),
    'processor in ten minutes of rest': (6.0, 's'),
    'phone woken in ten minutes of rest': (3, 'times'),
    'data in ten minutes of rest': (60.0, 'kB'),
    'memory after ten minutes of use': (300.0, 'MB'),
    'closed screens still in memory': (1, 'pieces'),
    'memory grown by opening and closing 12 times': (40.0, 'MB'),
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
    """Frames missed while flinging up and down through a chat of long messages. This phone has no graphics chip and misses most frames of any app, so the same
    flings go through Android's own settings first: judged is what the chat misses more than they do. A count of few frames means nothing moved and proves nothing."""
    def missed(pkg):
        sh(f'dumpsys gfxinfo {pkg} reset')
        for _ in range(8):
            swipe(540, 700, 540, 1900, 120); time.sleep(0.5)
            swipe(540, 1900, 540, 700, 120); time.sleep(0.5)
        g = sh(f'dumpsys gfxinfo {pkg}')
        total = int(re.search(r'Total frames rendered: (\d+)', g).group(1)); janky = int(re.search(r'Janky frames: (\d+)', g).group(1))
        assert total >= 100, f'only {total} frames in {pkg}: nothing was scrolled'
        return 100.0 * janky / total, total
    sh('am start -W -a android.settings.SETTINGS', t=60); time.sleep(3); missed('com.android.settings') # once for nothing: the first time everything is prepared
    own, n = missed('com.android.settings'); back()
    # Long texts come through Android's own "Share": typed by the emulator, one of them takes minutes and loses letters.
    sh('settings put global heads_up_notifications_enabled 0') # both apps are on this one phone: the other's news would drop down over the row to tap
    for k in range(9):
        said = f'Number {k + 1}. ' + 'We meet at the station and walk to the garden from there. ' * 6
        sh(f"am start -n {A}{e2e.MAIN} -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{said}'"); see('Send to', 30); tap('Contact', exact=True); see('Chosen'); tap('Send', exact=True); see(f'You: Number {k + 1}. ') # each step waits for what the last one did: a text that does not go stops here, with a picture
    e2e.home(A); emu.tap('Contact'); time.sleep(2); e2e.hide(); see('Number 9'); missed(A); shot('m-scroll')
    here, m = missed(A)
    keep('frames missed more in a chat than in a list of Android itself', max(0.0, here - own), f'{here:.1f} % of {m} frames in the chat, {own:.1f} % of {n} in the settings of Android')
    back()

def cloth():
    """The same on a page under the large cloth, whose folds sway while it is flung and which gathers and falls open at the top; and how the places turn."""
    def frames(pkg, what):
        sh(f'dumpsys gfxinfo {pkg} reset'); what(); g = sh(f'dumpsys gfxinfo {pkg}')
        total = int(re.search(r'Total frames rendered: (\d+)', g).group(1)); janky = int(re.search(r'Janky frames: (\d+)', g).group(1)); mid = re.search(r'50th percentile: (\d+)', g)
        return 100.0 * janky / max(total, 1), total, int(mid.group(1)) if mid else -1
    def flung():
        for _ in range(8):
            swipe(540, 1900, 540, 700, 120); time.sleep(0.5)
            swipe(540, 700, 540, 1900, 120); time.sleep(0.5)
    sh('am start -W -a android.settings.SETTINGS', t=60); time.sleep(3); flung(); own, n, a = frames('com.android.settings', flung); back()
    e2e.home(A); tap('You', exact=True); time.sleep(1); e2e.down('Settings', exact=True); time.sleep(1.2); tap('Settings', exact=True); time.sleep(2); flung(); shot('m-cloth')
    here, m, b = frames(A, flung); assert min(n, m) >= 100, f'only {n} and {m} frames: nothing was scrolled'
    e2e.home(A); at = [find(t, exact=True)[3] for t in ('Calls', 'Chats')]
    def turned():
        for _ in range(6):
            for r in at: sh(f'input tap {(r[0] + r[2]) // 2} {(r[1] + r[3]) // 2}'); time.sleep(0.7)
    turned(); there, k, c = frames(A, turned)
    print(f'   the places turn: {there:.1f} % of {k} frames missed, the middle one took {c} ms', flush=True)
    keep('frames missed more on a page with the large cloth than in a list of Android itself', max(0.0, here - own),
         f'{here:.1f} % of {m} frames under the cloth (the middle one {b} ms), {own:.1f} % of {n} in the settings of Android ({a} ms); from place to place {there:.1f} % of {k} ({c} ms)')

def history():
    """A chat of 5,000 messages must run under the finger as a short one does. The second app gets them written into its database (android/app/src/debug,
    Fill.kt). It is built for looking into, so its numbers are higher than the real app's: judged is only what the length of the chat adds."""
    def missed(flings):
        sh(f'dumpsys gfxinfo {B} reset')
        for _ in range(flings): swipe(540, 600, 540, 1900, 90); time.sleep(0.5)
        for _ in range(flings // 3): swipe(540, 1900, 540, 600, 90); time.sleep(0.5)
        g = sh(f'dumpsys gfxinfo {B}')
        return 100.0 * int(re.search(r'Janky frames: (\d+)', g).group(1)) / max(int(re.search(r'Total frames rendered: (\d+)', g).group(1)), 1)
    def fill(n, days):
        t = time.time(); said = sh(f'am broadcast -n {B}/app.relay.Fill --ei n {n} --ei days {days}', t=60); print('  ', said.splitlines()[-1], f'{time.time() - t:.1f} s', flush=True)
        assert 'filled' in said, said
    fill(60, 1); e2e.home(B); tap('Local User', exact=True); time.sleep(3); e2e.hide(); missed(6)  # once for nothing: the first time everything is prepared
    short = missed(12); back()
    fill(5000, 2); e2e.home(B); tap('Local User', exact=True); time.sleep(3); e2e.hide()
    long = missed(60); shot('m-history')
    tap('Newest message', exact=True); time.sleep(2); shot('m-history-newest'); assert not find('Newest message', exact=True), 'the way back to the newest message does not work'
    keep('frames missed more with 5,000 messages than with 60', max(0.0, long - short), f'{short:.1f} % with 60, {long:.1f} % with 5,000 messages, in the second app')
    back()

def call():
    """A voice call between the two apps on this phone: how long it takes to stand after "Answer", and what it costs the one that people get."""
    for p in (A, B): sh(f'pm grant {p} android.permission.RECORD_AUDIO', ok=False)
    e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.dial('Voice call'); time.sleep(5)
    sh('cmd statusbar expand-notifications'); time.sleep(2); e2e.answer(); t = time.time(); time.sleep(8)
    sh('cmd statusbar collapse'); time.sleep(1)
    def arrived(): return sum(int(l.split(':', 1)[1].split()[0]) for l in sh('cat /proc/net/dev').splitlines() if ':' in l)
    try:
        proofs._clock(A); a = time.time(); shown = proofs._clock(A); b = time.time()
        ready = (a + b) / 2 - shown - t
        n0, t0 = arrived(), time.time(); busy = cpu_share(40)
        data = (arrived() - n0) / 1024 / (time.time() - t0) * 60
    finally:
        proofs._hang()
    keep('voice call connected after answering', max(0.0, ready), 'from the touch on "Answer", two apps on one phone; right to about two seconds')
    keep('processor in a voice call', busy, 'one side, 40 s, the page of the call in front')
    keep('data in a minute of a voice call', data, 'both directions together, with everything else the phone gets')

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

def rest():
    """What the app costs while nobody uses it: on battery, screen off, ten minutes. The phone's own books are read: time of the processor, alarms that woke the
    phone, bytes. The battery itself is only a calculation of Android's for a phone that does not exist; it is printed, not judged."""
    e2e.home(A); sh('input keyevent KEYCODE_HOME'); time.sleep(20)
    sh('dumpsys battery unplug; svc power stayon false; dumpsys batterystats --reset; input keyevent 223', ok=False); time.sleep(5)
    pid = e2e.pid(A)
    def woken(): m = re.search(r':' + re.escape(A) + r'\s+\+\S+ running, (\d+) wakeups', sh('dumpsys alarm', ok=False)); return int(m.group(1)) if m else 0
    def busy():
        total = 0
        for q in e2e.pid(A).split():
            f = sh(f'cat /proc/{q}/stat', ok=False).rsplit(')', 1)[-1].split()
            if len(f) > 12: total += int(f[11]) + int(f[12])
        return total / 100
    w0, c0 = woken(), busy()
    time.sleep(600)
    w1, c1 = woken(), busy(); books = sh(f'dumpsys batterystats {A}', ok=False); same = e2e.pid(A) == pid
    sh('input keyevent 224; dumpsys battery reset; svc power stayon true', ok=False); time.sleep(2); sh('wm dismiss-keyguard', ok=False)
    told = [l.strip() for l in books.splitlines() if re.search(r'Total cpu time|Wake lock|Wakeup alarm|Wi-?Fi network|Mobile network|Foreground services|Estimated|[Uu][Ii][Dd] u0a\d+:|Job ', l)]
    print('   Android keeps in its books:\n     ' + '\n     '.join(told[:40]), flush=True)
    units = {'B': 1 / 1024, 'KB': 1, 'MB': 1024}
    data = sum(float(n) * units[u] for l in told if 'network' in l for n, u in re.findall(r'([\d.]+)(B|KB|MB) (?:received|sent)', l))
    note = 'the same process all the time' if same else 'Android ended the process meanwhile'
    keep('processor in ten minutes of rest', max(0.0, c1 - c0), note)
    keep('phone woken in ten minutes of rest', max(0, w1 - w0), 'alarms of the app that wake the phone')
    keep('data in ten minutes of rest', data, 'received and sent')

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

def held():
    """What the app holds after it has cleaned up: its memory in MB, and how many of its screens (activities and their windows) exist."""
    pid = e2e.pid(A).split()[0]
    for _ in range(3): sh(f'su 0 kill -10 {pid}', ok=False); time.sleep(2)  # asks the app's own memory cleaner to run
    m = sh(f'dumpsys meminfo {A}')
    pss = re.search(r'TOTAL PSS:\s+(\d+)', m) or re.search(r'TOTAL\s+(\d+)', m)
    return int(pss.group(1)) / 1024, int(re.search(r'Activities:\s+(\d+)', m).group(1)), int(re.search(r'ViewRootImpl:\s+(\d+)', m).group(1))

def leaks():
    """The app is opened and closed again and again, each time with a chat, its details and the settings: what was closed must leave the memory."""
    def round_():
        e2e.home(A); emu.tap('Contact'); time.sleep(0.8); e2e.hide(); back(); time.sleep(0.4)
        if find('Settings'): emu.tap('Settings'); time.sleep(0.8); back(); time.sleep(0.4)
        sh(f'am start -n {A}{MAIN} --activity-clear-task'); time.sleep(1.5)  # closes the screen for good and makes a new one; the process stays
    for _ in range(3): round_()
    before, _, _ = held()
    pid = e2e.pid(A)
    for _ in range(12): round_()
    after, screens, windows = held()
    if e2e.pid(A) != pid: raise AssertionError('the app was ended and started anew in between: nothing was measured')
    print(f'   {before:.0f} MB before, {after:.0f} MB after; {screens} screens and {windows} windows in memory', flush=True)
    keep('closed screens still in memory', max(screens, windows) - 1, f'{screens} screens and {windows} windows exist after opening and closing 12 times; one of each is open')
    keep('memory grown by opening and closing 12 times', max(0.0, after - before), f'{before:.0f} MB before, {after:.0f} MB after')

def table():
    rows = ['| Measurement | Value | Limit | Note |', '|---|---|---|---|']
    rows += [f"| {k} | {v['value']} {v['unit']} | {v['limit']} | {v['note']} |" for k, v in got.items()]
    text = '\n'.join(rows) + '\n'
    open(OUT + 'measurements.md', 'w', encoding='utf-8').write(text)
    if os.environ.get('GITHUB_STEP_SUMMARY'): open(os.environ['GITHUB_STEP_SUMMARY'], 'a', encoding='utf-8').write(text)
    print(text)

def longest(pkg):
    """The longest picture since the last reset, in milliseconds; -1 when Android has noted none."""
    l = sh(f'dumpsys gfxinfo {pkg} framestats', ok=False).splitlines(); head = next((x.split(',') for x in l if x.startswith('Flags,')), [])
    if 'IntendedVsync' not in head: return -1
    a, b = head.index('IntendedVsync'), head.index('FrameCompleted'); rows = [x.split(',') for x in l if re.match(r'\d+(,-?\d+){12,}', x)]
    return max((d for d in ((int(r[b]) - int(r[a])) // 1000000 for r in rows) if 0 <= d < 60000), default=-1)

def again():
    """How long the first pictures take when the app comes back from the background: Android has let go of what the graphics chip had built, and all of it is built once more.
    For the list of chats, "You" and a chat; five times each, the last time after Android has asked for all memory. In milliseconds, the longest picture of each time."""
    pages = (('chats', lambda: e2e.home(A)), ('you', lambda: e2e.myself(A)), ('chat', lambda: (e2e.home(A), tap('Contact', exact=True))))
    for name, go in pages:
        go(); time.sleep(4); took = []
        for k in range(5):
            sh('input keyevent 3'); time.sleep(3)
            if k == 4: sh(f'am send-trim-memory {A} COMPLETE', ok=False); time.sleep(2)
            sh(f'dumpsys gfxinfo {A} reset', ok=False); e2e.front(A); time.sleep(9); took.append(longest(A))
        print(f'   back to {name}: longest picture {took} ms, stuck {len(emu.stuck(A)) > 0}, fell {len(emu.ended(A)) > 0}', flush=True)

def _locks():
    """The app closes at once, with a code of its own."""
    import album, new
    album.section('Privacy'); album.press('Lock the app'); tap('A code of your own'); see('Choose a code')
    new.digits(new.CODE); see('The same code again'); new.digits(new.CODE); time.sleep(2); e2e.down('Lock after'); tap('Lock after'); tap('At once', exact=True); time.sleep(1)

def _ticks(pkg):
    """Hundredths of a second the thread that draws the pages has worked, and the whole app."""
    pid = e2e.pid(pkg).split()[0]
    def busy(path): f = sh(f'cat {path}', ok=False).rsplit(')', 1)[1].split(); return int(f[11]) + int(f[12])
    return busy(f'/proc/{pid}/task/{pid}/stat'), busy(f'/proc/{pid}/stat')

LETTERS = [29 + ord(c) - 97 if c != ' ' else 62 for c in 'we meet at the station and walk to the garden from there and then we eat ']

def _write(n, gap=0.0):
    """[n] letters one after the other, each a touch of its own, as from a hand that types quickly."""
    for i in range(0, n, 12): sh('; '.join(f'input keyevent {LETTERS[(i + k) % len(LETTERS)]}' + (f'; sleep {gap}' if gap else '') for k in range(min(12, n - i))), t=120)

def typed():
    """What one letter costs in the field of a chat, in the app people get: work of the thread that draws the pages, and of the whole app. Quick typing, and with rests, when the draft is kept."""
    sh('settings put global heads_up_notifications_enabled 0'); out = {}
    for pkg, who in ((A, 'Contact'), (B, 'Local User')):
        if pkg == B: print('  ', sh(f'am broadcast -n {B}/app.relay.Fill --ei n 60 --ei days 1', t=60).splitlines()[-1], flush=True)
        e2e.home(pkg); tap(who, exact=True); time.sleep(3); tap('Message', exact=True); time.sleep(2); _write(60); time.sleep(5) # everything is warm then
        for name, n, gap in (('quickly', 120, 0), ('with rests', 24, 0.9)):
            sh(f'dumpsys gfxinfo {pkg} reset', ok=False); m0, a0 = _ticks(pkg); t = time.time(); _write(n, gap); took = time.time() - t; m1, a1 = _ticks(pkg); g = sh(f'dumpsys gfxinfo {pkg}', ok=False)
            def part(k): x = re.search(k + r': (\d+)', g); return int(x.group(1)) if x else -1
            out[f'{"app" if pkg == A else "second app"}, {name}'] = dict(main=round((m1 - m0) * 10 / n, 1), all=round((a1 - a0) * 10 / n, 1), pictures=part('Total frames rendered'), late=part('Janky frames'), half=part('50th percentile'), most=part('95th percentile'), gap=round(took * 1000 / n))
            time.sleep(4)
        shot('typed-' + ('a' if pkg == A else 'b'))
        if pkg == B:
            sh(f'am profile start --sampling 500 {B} /data/local/tmp/typed.trace'); time.sleep(1); _write(120); sh(f'am profile stop {B}'); time.sleep(4); emu.adb('pull', '/data/local/tmp/typed.trace', OUT + 'typed.trace', ok=False)
        # The field is left as it was found.
        sh('input keyevent 123; ' + '; '.join(['input keyevent ' + ' '.join(['67'] * 60)] * 5), t=120, ok=False); e2e.hide(); back(); time.sleep(1)
    for k, v in out.items(): print(f'   typed, {k}: {v["main"]} ms of the drawing thread for each letter, {v["all"]} ms of the whole app; {v["pictures"]} pictures, {v["late"]} late, half within {v["half"]} ms, 95 of 100 within {v["most"]} ms; a letter every {v["gap"]} ms', flush=True)
    json.dump(out, open(OUT + 'typed.json', 'w')); import weigh_trace; weigh_trace.tell(OUT + 'typed.trace')

def leaves():
    """"Lock after: At once" counts from the press on Home: whoever is back before Android has put the page away is asked for the code as well. What the app itself opens over
    its page is no leaving: its list for sharing, a question of Android, the page of its own call."""
    import new; _locks(); asked = []; LOCK = 'Your code for this app'
    def top(): return sh('dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity"', ok=False)
    def over(what):
        end = time.time() + 15
        while time.time() < end and f'{A}/app.relay.MainActivity' in top(): time.sleep(.4)
        t = top(); shot('leaves-' + what); print(f'   over the page, {what}: {t.strip()[:150]}', flush=True); assert f'{A}/app.relay.MainActivity' not in t, f'{what} did not come: {emu.words()}'
    def same(what, says): time.sleep(2); shot(f'leaves-{what}-back'); assert not find(LOCK), f'asked for the code after {what}'; see(says, 10); print(f'   {what} and back: not asked', flush=True)
    for k in range(10):
        # Both in one breath, and later and later: from before the page is put away until long after it.
        sh(f'input keyevent 3; sleep {k * .12:.2f}; am start -n {A}{MAIN}'); time.sleep(2.5); asked.append(bool(find(LOCK)))
        if asked[-1]: new.digits(new.CODE); time.sleep(1.5)
    print('   Home and back, asked for the code:', asked, flush=True); assert all(asked), f'not asked every time: {asked}'
    def shut(): # some versions of Android do not let one go back out of their question
        back(); time.sleep(1.5)
        if f'{A}/app.relay.MainActivity' not in top(): any(tapif(w) for w in ('Don’t allow', "Don't allow", 'Deny'))
    e2e.home(A); tap('New chat'); tap('Show my invitation'); see('Send as a link', 30); time.sleep(5); tap('Send as a link'); see('Send the link with', 20); back(); same('the-list-for-sharing', 'Send as a link')
    back(); time.sleep(1); e2e.home(A); sh(f'pm revoke {A} android.permission.CAMERA', ok=False); time.sleep(2) # takes the right away, and Android ends the app with it
    e2e.home(A); tap('New chat'); tap('Scan an invitation'); tap('Use the camera'); over('a-question-of-android'); shut(); same('a-question-of-android', 'Paste a link')
    # Its own call, which nobody answers: the page of the call lies over the chat, and goes when it is ended. The second app is stopped, or it would ring on the same phone.
    back(); time.sleep(1); sh(f'pm grant {A} android.permission.RECORD_AUDIO', ok=False); sh(f'am force-stop {B}')
    e2e.home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.dial('Voice call'); over('its-own-call'); time.sleep(2); e2e.press('End'); time.sleep(4); same('its-own-call', 'Message')

def unlocked():
    """Opens the app from behind its code a dozen times in a row. In every second round the page of the code is photographed as well, through the emulator, for Android gives no picture of it."""
    import album, new; _locks(); took = []
    try:
        for k in range(12):
            sh('input keyevent 3'); t = time.time() # Android counts the app as left when it has put it away; on a slow phone that takes seconds, and until then nothing asks for the code
            while time.time() - t < 15 and not re.search(r'state=(STOPPED|DESTROYED)', sh(f'dumpsys activity activities | grep -A80 "ActivityRecord.*{A}/app.relay.MainActivity" | grep -m1 "state="', ok=False)): time.sleep(.3)
            if time.time() - t > 4: print(f'   round {k}: put away after {time.time() - t:.1f} s', flush=True)
            time.sleep(1.5); sh(f'dumpsys gfxinfo {A} reset', ok=False); e2e.front(A); see('Your code for this app', 20)
            if k % 2: album._console(emu.OUT + f'unlocked-{k}.png')
            new.digits(new.CODE); time.sleep(3); see('Lock after', 20); took.append(longest(A))
    finally: print(f'   opened from behind the code: {len(took)} of 12, longest pictures {took} ms', flush=True)

def otherpainter():
    """Does nothing itself: a visit with this step has its pictures drawn by the other program of the emulator, see emu.painter."""
