"""A real picture of every feature, taken on the emulator by touch. Steps for run.py: STEPS="album:setup,connect,chats".
The list of pictures is album_list.py; the sheets and the index come from ../album_sheet.py, which also starts the runs.
All words of the app that are looked for stand in this file. A feature that cannot be reached is written into missed.json."""
import glob, json, math, os, shutil, struct, subprocess, tempfile, time, types, wave, zlib
import emu, e2e, games, new
from emu import sh, adb, see, tap, write, back, shot, words, find, nodes
from e2e import A, B, home, front, hide, maybe, down
from album_list import BY_NAME, file_name

T0 = time.time()
BUDGET = 26 * 60          # after this nothing new is started, so that the pictures are still saved
TAKEN, MISSED = set(), {}
MADE = os.path.join(tempfile.gettempdir(), 'album-made')


# ---------------------------------------------------------------- pictures
def _console(path):
    """The emulator's own picture of its screen: pages that forbid screenshots are seen too."""
    d = tempfile.mkdtemp()
    adb('emu', 'screenrecord', 'screenshot', d.replace('\\', '/'), ok=False)
    for _ in range(20):
        found = glob.glob(d + '/*.png')
        if found and os.path.getsize(found[0]) > 0:
            time.sleep(0.5); shutil.copyfile(found[0], path); return True
        time.sleep(0.3)
    return False


def take(name, *must, keys=False, private=False, pause=1.0):
    """Waits for the words that say this is the right page, closes the keyboard and saves the picture."""
    for m in must:
        see(m, 15)
    if not keys:
        hide()
    if name.startswith('site-'):
        tidy_bar()
    time.sleep(pause)
    path = emu.OUT + file_name(name)
    if not (private and _console(path)):
        os.makedirs(emu.OUT, exist_ok=True)
        open(path, 'wb').write(adb('exec-out', 'screencap -p', raw=True))
    TAKEN.add(name); MISSED.pop(name, None); _save()
    print('   picture', file_name(name), flush=True)


def _save():
    os.makedirs(emu.OUT, exist_ok=True)
    first = os.environ.get('STEPS', '').replace(':', '-').replace(',', '-')[:80]
    json.dump(MISSED, open(f'{emu.OUT}missed-{first}.json', 'w', encoding='utf-8'), indent=1)


def miss(name, why):
    if name not in TAKEN:
        MISSED.setdefault(name, why[:400]); _save(); print('   NOT REACHED', name, '|', why[:200], flush=True)


def reset():
    """Whatever is open (a dialog, a call, another app): both apps are ended and the first one is started again."""
    try:
        sh('cmd connectivity airplane-mode disable', ok=False); sh('cmd statusbar collapse', ok=False); sh('input keyevent 3')
        for p in (A, B):
            sh(f'am force-stop {p}')
        time.sleep(1); front(A); time.sleep(2)
    except Exception as x:
        print('   reset failed', x, flush=True)


def do(names, fn):
    """One visit that takes the pictures [names]. What it does not reach is written down and the next visit starts clean."""
    names = names.split()
    if time.time() - T0 > BUDGET:
        for n in names:
            miss(n, 'this run was out of time')
        return
    try:
        fn()
        for n in names:
            miss(n, 'the visit ended without it')
    except BaseException as x:
        left = [n for n in names if n not in TAKEN]
        try:
            there = ' / '.join(words()[:18])
            if left:
                emu.shot('miss-' + left[0])
        except Exception:
            there = '?'
        for n in left:
            miss(n, f'{str(x).split(". There is:")[0][:160]} | on the screen: {there}')
        reset()


# ---------------------------------------------------------------- ways around the app
def at(n):
    b = n[3]; sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(0.6)


def hold(text, s=20):
    b = see(text, s)[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    sh(f'input swipe {x} {y} {x} {y} 900'); time.sleep(1.2)


def up():
    emu.swipe(540, 1800, 540, 900, 350); time.sleep(1)


def reach(text, times=5, exact=False):
    """Scrolls a page or a sheet until the words are there."""
    for _ in range(times):
        if find(text, exact):
            return
        up()
    see(text, 3, exact)


def older(text, times=6):
    """Back in a chat until the message is there: it opens at its newest words."""
    for _ in range(times):
        if find(text): break
        emu.swipe(540, 900, 540, 1600, 350); time.sleep(1)
    hold(text)


def press(text, exact=True):
    reach(text, exact=exact); tap(text, exact=exact); time.sleep(0.6)


def tab(name, pkg=A):
    home(pkg)
    h = emu.high() # a place of the bar reaches down to the edge; where it begins depends on the screen
    there = [n for n in nodes() if n[3][3] > h * 0.88 and n[3][1] > h * 0.75 and (n[1].startswith(name) or n[2].startswith(name))]
    assert there, f'no place {name} in the bar'
    at(there[-1]); time.sleep(1)


def you(item, pkg=A):
    e2e.myself(pkg); press(item); time.sleep(1.2)


def chat(who='Contact', pkg=A):
    for go in (1, 2, 3): # the list can still move while it loads: the touch counts when the chat's own button is there
        home(pkg); tap(who, exact=True); time.sleep(1.5)
        if go == 3 or find('Attach', True): break
    see('Attach', exact=True)


def say(text, who='Contact', pkg=A):
    chat(who, pkg); write('Message', text); tap('Send', exact=True); time.sleep(1.5); hide()


def other(text):
    say(text, 'Local User', B)


def section(name, pkg=A):
    e2e.myself(pkg); press('Settings'); time.sleep(1); press(name); time.sleep(1.2)


def attach(way):
    chat(); tap('Attach', exact=True); time.sleep(1.2); press(way); time.sleep(2)


def chosen():
    """Takes the newest picture or film in the app's own gallery; the versions before it open Android's picker."""
    import re
    if maybe('Show my photos', 3): time.sleep(2); emu.fallen(); maybe('Allow all', 6) or maybe('Allow', 3) or maybe('ALLOW', 2); time.sleep(2)
    end = time.time() + 20
    while time.time() < end:
        if emu.fallen(): maybe('ALLOW', 2)
        own = [x for x in nodes() if re.match(r'(Photo|Video, [\d:]+), ', x[2] or '')]
        if own: at(own[0]); time.sleep(1); maybe('Next', 3); time.sleep(2); return
        n = [x for x in nodes() if re.match(r'(Photo|Video|Media|GIF) taken', x[2] or '')]
        if n:
            at(n[0]); time.sleep(1)
            for x in nodes():
                if (x[0] or '').startswith(('Add', 'Done')):
                    at(x); break
            time.sleep(2); return
        time.sleep(1)
    raise AssertionError('the picker shows nothing to choose')


def pick(kind):
    """From the gallery: the newest one of this kind was put on the phone last."""
    push(kind); attach('Gallery'); chosen()


def named(name):
    """The line with the file's name, not the small picture beside it that only shows the file."""
    n = [x for x in nodes() if name in (x[1] or '')]
    at(n[0]) if n else tap(name)


def file_of(name):
    """Takes a file in Android's own file window."""
    time.sleep(2)
    if not find(name):
        maybe('Show roots', 3); maybe('Downloads', 5); time.sleep(2)
    emu.shot('diag-files-' + name.split()[0]); reach(name, 4); named(name); time.sleep(2.5); emu.shot('diag-files-after-' + name.split()[0]); print('   after the file window:', words()[:12], flush=True)


# ---------------------------------------------------------------- things to send, all drawn here
def _png(path, w, h, colour):
    rows = bytearray()
    for y in range(h):
        rows.append(0)
        for x in range(w):
            rows += bytes(colour(x / w, y / h))
    def block(t, d):
        return struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d))
    open(path, 'wb').write(b'\x89PNG\r\n\x1a\n' + block(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 2, 0, 0, 0)) + block(b'IDAT', zlib.compress(bytes(rows), 6)) + block(b'IEND', b''))


def _land(x, y, sun=(0.72, 0.24), warm=0.0, shift=0.0):
    """A drawn landscape: sky, sun, two hills and water."""
    if (x - sun[0]) ** 2 + ((y - sun[1]) * 0.75) ** 2 < 0.006:
        return (255, 214, 110)
    far = 0.52 + 0.08 * math.sin(x * 7 + 1 + shift)
    near = 0.64 + 0.09 * math.sin(x * 4 + 3 + shift)
    if y > 0.76:
        k = int(18 * math.sin(y * 160 + math.sin(x * 25 + shift * 6) * 2))
        return (60 + k, 120 + k, 160 + k)
    if y > near:
        return (46, 92, 66)
    if y > far:
        return (92, 138, 104)
    return (min(255, int(125 + 110 * y + 90 * warm)), int(175 + 60 * y), int(232 - 60 * y - 80 * warm))


def _film(path):
    exe = shutil.which('ffmpeg')
    if not exe:
        subprocess.run('sudo apt-get update -q >/dev/null; sudo apt-get install -y -q ffmpeg >/dev/null', shell=True, check=True, timeout=300)
        exe = shutil.which('ffmpeg')
    w, h = 480, 360
    p = subprocess.Popen([exe, '-y', '-loglevel', 'error', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f'{w}x{h}', '-r', '12', '-i', '-', '-c:v', 'libx264', '-pix_fmt', 'yuv420p', path], stdin=subprocess.PIPE)
    for i in range(48):
        sun = (0.2 + 0.6 * i / 47, 0.34 - 0.2 * math.sin(math.pi * i / 47))
        p.stdin.write(b''.join(bytes(_land(x / w, y / h, sun, shift=i / 24)) for y in range(h) for x in range(w)))
    p.stdin.close()
    assert p.wait(timeout=120) == 0, 'the film could not be made'


def _pdf(path):
    text = b'BT /F1 28 Tf 60 760 Td (Plan for the weekend) Tj 0 -40 Td /F1 16 Tf (Saturday: the lake. Sunday: rest.) Tj ET'
    objs = [b'<< /Type /Catalog /Pages 2 0 R >>', b'<< /Type /Pages /Kids [3 0 R] /Count 1 >>', b'<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>',
            b'<< /Length %d >>\nstream\n%s\nendstream' % (len(text), text), b'<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>']
    out, at_ = bytearray(b'%PDF-1.4\n'), []
    for i, o in enumerate(objs):
        at_.append(len(out)); out += b'%d 0 obj\n%s\nendobj\n' % (i + 1, o)
    x = len(out); out += b'xref\n0 6\n0000000000 65535 f \n' + b''.join(b'%010d 00000 n \n' % a for a in at_) + b'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n%d\n%%%%EOF' % x
    open(path, 'wb').write(out)


def _tune(path):
    with wave.open(path, 'wb') as f:
        f.setnchannels(1); f.setsampwidth(2); f.setframerate(16000)
        notes = (392, 440, 523, 440, 659, 523)
        f.writeframes(b''.join(struct.pack('<h', int(9000 * math.sin(2 * math.pi * notes[i // 8000] * i / 16000) * (1 - (i % 8000) / 8000))) for i in range(48000)))


def _dusk(x, y):
    """The lake in the evening, with a boat: the picture in the conversation on the website."""
    line = 0.60
    hills = line - 0.10 - 0.05 * math.sin(x * 6 + 0.6) - 0.03 * math.sin(x * 13)
    trees = line - 0.025 - 0.012 * abs(math.sin(x * 70)) - 0.015 * math.sin(x * 5 + 2)
    def sky(v):
        t = max(0.0, min(1.0, v / line)); a, b, c = (72, 62, 122), (222, 126, 112), (255, 206, 132)
        p, q, k = (a, b, t / 0.6) if t < 0.6 else (b, c, (t - 0.6) / 0.4)
        s = max(0.0, 1 - math.hypot(x - 0.64, (v - 0.47) * 0.75) / 0.34) ** 2
        return tuple(min(255, int(p[i] + (q[i] - p[i]) * k + s * (70, 60, 30)[i])) for i in range(3))
    if math.hypot(x - 0.64, (y - 0.47) * 0.75) < 0.033 and y < hills: return (255, 238, 190)
    if 0.300 < x < 0.306 and 0.565 < y < 0.700: return (44, 40, 58)                       # mast, sail, boat
    if 0.310 < x < 0.310 + (y - 0.575) * 0.55 and 0.575 < y < 0.690: return (250, 240, 226)
    if 0.700 <= y < 0.722 and 0.262 + (y - 0.700) * 0.9 < x < 0.392 - (y - 0.700) * 0.9: return (44, 40, 58)
    if y > line:
        wave_ = math.sin(y * 190 + math.sin(x * 22) * 1.6)
        r, g, b = sky(line - (y - line) * 1.15 + 0.012 * wave_)
        if y < line + 0.05: r, g, b = r * 0.55, g * 0.52, b * 0.66
        if abs(x - 0.64) < 0.03 + 0.05 * (y - line) and wave_ > 0.1: r, g, b = 255, 226, 170
        return (min(255, int(r * 0.86 + 5 * wave_)), min(255, int(g * 0.86 + 5 * wave_)), min(255, int(b * 0.92 + 5 * wave_)))
    if y > trees: return (38, 44, 66)
    if y > hills: return (96, 78, 122)
    return sky(y)


THINGS = {'dusk': ('Pictures', 'Dusk.png', lambda p: _png(p, 1200, 860, _dusk)), 'lake': ('Pictures', 'Lake.png', lambda p: _png(p, 1200, 900, _land)),
          'evening': ('Pictures', 'Evening.png', lambda p: _png(p, 900, 1200, lambda x, y: _land(x, y, (0.3, 0.35), 1.0, 2.0))),
          'film': ('Movies', 'Sunrise.mp4', _film), 'paper': ('Download', 'Plan for the weekend.pdf', _pdf), 'tune': ('Download', 'Morning tune.wav', _tune)}


def push(kind):
    folder, name, make = THINGS[kind]
    os.makedirs(MADE, exist_ok=True)
    local = os.path.join(MADE, name)
    if not os.path.exists(local):
        make(local)
    far = f'/sdcard/{folder}/{name}'
    sh(f"mkdir -p /sdcard/{folder}")
    adb('push', local, far, t=120)
    sh(f"touch '{far}'; content call --uri content://media --method scan_volume --arg external_primary", ok=False); time.sleep(2)
    if int(sh('getprop ro.build.version.sdk') or 0) < 30: # these know no such call: the phone is told of the one file
        for to in ('', ' -n com.android.providers.media/.MediaScannerReceiver'): sh(f"am broadcast{to} -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d 'file://{far.replace(' ', '%20')}'", ok=False)
        time.sleep(3)


def tidy_bar(hour='0930'):
    """Half past nine, a full battery, no signs of notifications: Android's own demo mode. A call or a restart of the bar can end it."""
    sh('settings put global sysui_demo_allowed 1', ok=False)
    for c in ('enter', f'clock -e hhmm {hour}', 'battery -e level 100 -e plugged false', 'network -e wifi hide -e mobile hide', 'notifications -e visible false'):
        sh(f'am broadcast -a com.android.systemui.demo -e command {c}', ok=False)


def setup():
    """A quiet status bar, the rights the features need, and the drawn things on the phone."""
    for p in (A, B):
        for r in ('RECORD_AUDIO', 'CAMERA', 'ACCESS_FINE_LOCATION', 'ACCESS_COARSE_LOCATION', 'POST_NOTIFICATIONS'):
            sh(f'pm grant {p} android.permission.{r}', ok=False)
    tidy_bar()
    for k in ('paper', 'tune', 'lake'):
        try: push(k)
        except Exception as x: print('could not make', k, x, flush=True)


# ---------------------------------------------------------------- the visits
def onboarding():
    """run.py has just signed both up and kept a picture of each station."""
    for name, src in (('onboarding-welcome', 'a-01-welcome'), ('onboarding-mark', 'a-02-mark'), ('onboarding-permissions', 'a-03-permission-0'), ('onboarding-first-home', 'a-04-home')):
        p = f'{emu.OUT}{src}.png'
        if os.path.exists(p):
            shutil.copyfile(p, emu.OUT + file_name(name)); TAKEN.add(name)
        else:
            miss(name, 'sign-up did not get that far')


def connect():
    def go():
        e2e.heartbeat()  # Google's own line of this phone may have died unseen meanwhile
        for attempt in (1, 2, 3):  # the paste on the emulator sometimes brings nothing
            front(A); tap('Invite'); see('Copy', 30, True); time.sleep(1.5); take('people-invitation', 'Copy', private=True)
            sh('logcat -c', ok=False); tap('Copy', exact=True); time.sleep(2)
            front(B); tap('Invite someone'); tap('Scan a code', 30); time.sleep(2); tap('Paste a link'); time.sleep(1.5)
            f = [n for n in nodes() if 'EditText' in (n[4] or '')][0]; at(f); sh('input keyevent 279'); time.sleep(1.5); hide()
            tap('Continue')
            try:
                see('wants to connect', 20); break
            except AssertionError:
                if attempt == 3:
                    raise
                reset()
        take('people-invite-opened', 'wants to connect'); tap('Connect', exact=True); see('You are connected', 40); take('people-connected', 'You are connected')
    do('people-invitation people-invite-opened people-connected', go)


def put_away():
    """A folder, a chat in the archive, and the page of the archive."""
    def folder():
        home(A); press('Folder', exact=False); time.sleep(1); write('Name', 'Family'); hide(); tap('Save', exact=True); time.sleep(1.5)
        maybe('Choose chats', 3) and (maybe('Contact', 3), maybe('Save', 2) or maybe('Done', 2)); time.sleep(1); take('chats-folder', 'Family')
    do('chats-folder', folder)

    def archive():
        home(A); b = see('Contact', 10, True)[3]; y = (b[1] + b[3]) // 2; w = emu.high() * 1080 // 2340
        sh(f'input swipe {w * 9 // 10} {y} {w // 20} {y} 250'); time.sleep(2); take('chats-archived', 'Archived', pause=0)
        # The page of the archive itself. The notice has the same name as the row that leads there, so it has to be gone; and the chat goes back into the list from there.
        for _ in range(12):
            if not find('Undo', exact=True): break
            time.sleep(1.5)
        tap('Archived'); time.sleep(1.5); see('Contact', 10); shot('chats-archive-page')
        b = see('Contact', 10, True)[3]; y = (b[1] + b[3]) // 2; sh(f'input swipe {w * 9 // 10} {y} {w // 20} {y} 250'); time.sleep(2)
    do('chats-archived', archive)


def chats():
    def text():
        say('Did you try the bakery by the lake?'); other('Yes. The walnut bread is worth the walk'); say('Then Saturday morning, my treat'); other('Nine at the gate')
        chat(); hold('walnut bread'); take('chats-message-menu', 'Reply', 'Forward')
        tap('❤️', 10, True); time.sleep(1.5)
        hold('Nine at the gate'); tap('Reply', exact=True); time.sleep(1); write('Message', 'Perfect, see you there'); tap('Send', exact=True); time.sleep(1.5)
        take('chats-text-emoji-reply', 'Perfect, see you there')
    do('chats-message-menu chats-text-emoji-reply', text)

    def edit():
        say('We leave at eigt'); chat(); hold('We leave at eigt'); press('Edit'); time.sleep(1); sh('input keyevent 123; input keyevent 67 67 67'); sh("input text 'ight%ssharp'"); time.sleep(0.8)
        maybe('Save', 2) or tap('Send', exact=True); time.sleep(2); take('chats-edited', 'eight sharp')
        hold('eight sharp'); press('Delete'); take('chats-delete', 'Delete for'); tap('Cancel', exact=True)
    do('chats-edited chats-delete', edit)

    def onward():
        chat(); older('walnut bread'); press('Forward'); take('chats-forward', 'Forward to')
    do('chats-forward', onward)

    def link():
        section('Privacy'); press('Link previews'); time.sleep(1); say('This one: https://www.openstreetmap.org'); time.sleep(8); take('chats-link-preview', 'openstreetmap.org')
    do('chats-link-preview', link)

    def pin():
        chat(); older('Saturday morning'); press('Pin for everybody'); press('For a week'); time.sleep(2); take('chats-pinned', 'Pinned')
        tap('More', exact=True); take('chats-menu-mute', 'Search in this chat', 'Mute'); tap('Search in this chat', exact=True); time.sleep(1); write('Search in this chat', 'bread'); time.sleep(1.5)
        take('chats-search-in-chat', 'bread', keys=True)
    do('chats-pinned chats-menu-mute chats-search-in-chat', pin)

    # typing, online, recording, last here: photographed between two phones (shade.py signs())

    def details():
        front(B); time.sleep(1); chat(); older('Perfect, see you there'); press('Details'); take('chats-details', 'Read')
    do('chats-details', details)

    def star():
        chat(); older('walnut bread'); press('Star'); time.sleep(1); you('Starred messages'); take('chats-starred', 'walnut bread')
    do('chats-starred', star)

    def search():
        home(A); tap('Search', exact=True); time.sleep(1); write('Search chats and messages', 'gate'); time.sleep(2); take('chats-search', 'Nine at the')
    do('chats-search', search)

    def person(): # the first of that name is the head of the page; a message that answers them carries it too
        chat(); at(next(n for n in nodes() if n[1] == 'Contact')); time.sleep(1.5); take('chats-contact', 'Safety code'); press('Safety code'); take('chats-safety-code', 'Safety code for', private=True)
    do('chats-contact chats-safety-code', person)

    def offline():
        chat(); sh('cmd connectivity airplane-mode enable'); time.sleep(4); write('Message', 'This waits for the network'); tap('Send', exact=True); time.sleep(3)
        take('chats-offline', 'This waits for the network'); sh('cmd connectivity airplane-mode disable'); time.sleep(8)
    do('chats-offline', offline)

    def tidy():
        home(A); tap('Contact', exact=True); time.sleep(1); tap('More', exact=True); tap('Mute', exact=True); time.sleep(1); press('For 8 hours'); time.sleep(1); home(A); take('chats-muted', 'Muted')
        chat(); tap('More', exact=True); tap('Turn sound back on', exact=True)
        home(A); take('chats-list', 'Contact')
    do('chats-muted chats-list', tidy)

    put_away()


def media():
    def sheet():
        chat(); tap('Attach', exact=True); take('media-attach-sheet', 'Send something', 'Document')
    do('media-attach-sheet', sheet)

    def photo():
        pick('lake'); see('Add words', 20); write('Add words', 'The lake this morning'); take('media-photo-before', 'Send'); tap('Send', exact=True); time.sleep(5); take('media-photo-sent', 'The lake this morning')
        tap('Photo'); time.sleep(2); take('media-viewer', 'Back'); back()
    do('media-photo-before media-photo-sent media-viewer', photo)

    def film():
        pick('film'); see('Send', 40); time.sleep(3); take('media-video-before', 'Send'); tap('Send', exact=True); time.sleep(10); take('media-video-sent', 'Video')
    do('media-video-before media-video-sent', film)

    def once():
        pick('evening'); see('View once', 20); tap('View once'); take('media-view-once', 'View once'); tap('Send', exact=True); time.sleep(4)
    do('media-view-once', once)

    def paper():
        push('paper'); attach('Document'); file_of('Plan for the weekend'); maybe('Send', 5); time.sleep(5); take('media-document', 'Plan for the weekend')
    do('media-document', paper)

    def tune():
        push('tune'); attach('Audio'); file_of('Morning tune'); maybe('Send', 5); time.sleep(5); take('media-audio', 'Morning tune')
    do('media-audio', tune)

    def voice():
        chat(); b = see('Record a voice message', 20)[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
        import threading
        t = threading.Thread(target=lambda: sh(f'input swipe {x} {y} {x} {y} 6000')); t.start(); time.sleep(2.5); take('media-voice-recording', keys=True, pause=0); t.join(); time.sleep(3)
        take('media-voice-sent', 'Voice message')
    do('media-voice-recording media-voice-sent', voice)


def attach_more():

    def place():
        adb('emu', 'geo', 'fix', '77.2090', '28.6139'); attach('Location')
        sh('appops set com.android.shell android:mock_location allow; cmd location providers add-test-provider gps; cmd location providers set-test-provider-enabled gps true', ok=False)
        for k in range(4):
            sh(f'cmd location providers set-test-provider-location gps --location 28.613{k},77.2090 --accuracy 8', ok=False); time.sleep(1)
        if maybe('Turn maps on', 3):
            time.sleep(8)
        take('media-location-pick', 'Send this point'); tap('Send this point', 20); time.sleep(4); take('media-location-sent', 'Location')
    do('media-location-pick media-location-sent', place)

    def drawing():
        attach('Drawing')
        for x in ('300 900 900 1500', '900 900 300 1500', '300 1700 900 1700'):
            sh(f'input swipe {x} 500')
        take('media-drawing', 'Send as sticker'); tap('Send as sticker'); time.sleep(3); take('media-drawing-sent', 'Sticker')
    do('media-drawing media-drawing-sent', drawing)

    def looks():
        """Two more pages without a place in the list: the stickers and the camera."""
        for way in ('Sticker', 'Camera'):
            attach(way); time.sleep(2); shot('media-' + way.lower() + '-page'); back(); time.sleep(1)
    do('', looks)

    def card():
        attach('Contact'); take('media-contact-card', 'Type it in')
    do('media-contact-card', card)

    def poll():
        attach('Poll'); write('Question', 'Where on Sunday?'); hide(); tap('Choice 1'); sh("input text 'The%shills'"); hide(); tap('Choice 2'); sh("input text 'The%slake'"); time.sleep(1); shot('media-poll-keys'); hide(); shot('media-poll-form')
        press('Send'); time.sleep(3); take('media-poll', 'Where on Sunday?')
    do('media-poll', poll)

    def event():
        attach('Event'); write('What is it?', 'Picnic by the lake'); hide(); shot('media-event-form'); press('Send to the chat'); time.sleep(3); take('media-event', 'Picnic by the lake')
    do('media-event', event)

    def shopping():
        attach('List'); write('Name', 'Things to bring'); hide(); press('Create'); time.sleep(2)
        for t in ('Water', 'Fruit', 'A map'):
            write('Add something', t); tap('Add', exact=True); time.sleep(0.8)
        take('media-list', 'Water', 'A map')
    do('media-list', shopping)

    def gallery():
        chat(); tap('More', exact=True); tap('Photos, files and links', exact=True); time.sleep(3); take('media-gallery', 'Photos')
    do('media-gallery', gallery)


def groups():
    def make():
        home(A); tap('New chat'); time.sleep(1); tap('New group', exact=True); time.sleep(1.5); write('Name', 'Weekend circle'); hide(); reach('Contact', exact=True); tap('Contact', exact=True)
        take('groups-new-group', 'Weekend circle'); tap('Create', exact=True); time.sleep(4); see('Message')
    do('groups-new-group', make)

    def talk():
        say('Who brings the food on Sunday?', 'Weekend circle'); say('I can bring the bread', 'Weekend circle', B); say('Then I bring the fruit', 'Weekend circle')
        take('groups-group-chat', 'I can bring the bread')
        tap('Weekend circle'); time.sleep(1.5); take('groups-group-info', 'Members'); press('Link'); time.sleep(1.5); tap('Make a link', exact=True); time.sleep(6); take('groups-group-link', 'Copy', private=True)
    do('groups-group-chat groups-group-info groups-group-link', talk)

    def call():
        chat('Weekend circle'); e2e.dial('Voice call'); time.sleep(3); maybe('Ring 1 person', 3); time.sleep(2); take('groups-group-call', 'End'); e2e.press('End'); time.sleep(2)
    do('groups-group-call', call)

    def short():
        home(A); tap('New chat'); time.sleep(1); tap('Temporary chat', exact=True); time.sleep(1.5); take('groups-temporary', 'Ends after')
        home(A); tap('New chat'); time.sleep(1); tap('With somebody in your circle'); time.sleep(1.5); tap('Note to self'); time.sleep(1.5); write('Message', 'Buy lamp oil'); tap('Send', exact=True); time.sleep(1.5); take('groups-notes-to-self', 'Buy lamp oil')
    do('groups-temporary groups-notes-to-self', short)


def status():
    def page():
        tab('Status'); take('status-tab', 'My status'); press('Words'); write('Words of your status', 'A quiet morning by the lake'); take('status-compose', 'Share', keys=True)
        hide(); tap('Share', exact=True); time.sleep(3)
    do('status-tab status-compose', page)

    def who():
        tab('Status'); tap('Who sees my status'); take('status-who-sees', 'All contacts')
    do('status-who-sees', who)

    def view():
        tab('Status', B); time.sleep(3); down('Local User'); tap('Local User'); time.sleep(1.5); take('status-view', pause=0.2)
    do('status-view', view)

    def seen():
        tab('Status'); time.sleep(3); press('seen by', exact=False); time.sleep(1.5); maybe('Seen by 1', 4); take('status-seen-by', 'Seen by')
    do('status-seen-by', seen)

    def photo():
        push('evening'); tab('Status'); press('Gallery'); time.sleep(2); chosen(); time.sleep(2); take('status-photo', 'All contacts')
    do('status-photo', photo)


def later():
    def plan():
        say('See you soon'); chat(); write('Message', 'Good morning. Do not forget the map'); hide(); tap('Send later', exact=True); time.sleep(1.5); take('later-send-later', 'In 1 hour'); tap('In 1 hour'); time.sleep(2)
        you('Scheduled messages'); take('later-scheduled', 'Do not forget the map')
    do('later-send-later later-scheduled', plan)

    def remind():
        other('The tickets are on sale from Friday'); chat(); hold('tickets are on sale'); press('Remind me'); take('later-remind', 'In 1 hour'); tap('In 1 hour'); time.sleep(1); maybe('Remind me', 3); time.sleep(1)
        you('Reminders'); take('later-reminders', 'tickets are on sale')
    do('later-remind later-reminders', remind)


def notify():
    def answer():
        home(A); sh('input keyevent 3'); say('Lunch at one?', 'Local User', B); time.sleep(4)
        sh('cmd statusbar expand-notifications'); time.sleep(2); take('notify-notification', 'Lunch at one', keys=True)
        if not find('Reply', exact=True):
            tap('Expand')
        tap('Reply', exact=True); time.sleep(1.5); sh('input text Yes,%ssee%syou%sthere'); time.sleep(1); take('notify-reply', keys=True)
        sh('input keyevent 66') if not find('Send') else tap('Send'); time.sleep(2); sh('cmd statusbar collapse')
    do('notify-notification notify-reply', answer)

    def settings():
        section('Notifications and sounds'); take('notify-settings', 'What they show'); down('Loom'); tap('Loom', exact=True); time.sleep(1.5); take('notify-sounds', 'Calls')
    do('notify-settings notify-sounds', settings)

    def icon():
        sh('input keyevent 3'); time.sleep(1.5); emu.swipe(540, 1900, 540, 400, 250); time.sleep(2); reach(e2e.APP); take('notify-app-icon', e2e.APP, keys=True)
        hold(e2e.APP); take('notify-shortcuts', keys=True); sh('input keyevent 3')
    do('notify-app-icon notify-shortcuts', icon)


def _ring(video):
    home(A); tap('Contact', exact=True); time.sleep(1.5); e2e.dial('Video call' if video else 'Voice call'); time.sleep(4)


def _pick_up():
    """The app opened by hand while it rings shows the call on the line at the top: a touch opens its page."""
    front(B); time.sleep(1.5)
    if not find('Or slide the knot'): tap('Incoming v'); time.sleep(1.5)


def _accept():
    if not maybe('Accept', 3):
        sh('cmd statusbar expand-notifications'); time.sleep(1.5); e2e.answer()
    time.sleep(6)


def calls():
    def voice():
        _ring(False); take('calls-calling', 'End', keys=True); _pick_up(); take('calls-incoming', 'Decline'); _accept(); take('calls-voice', 'End')
        e2e.press('More'); time.sleep(1.5); take('calls-voice-more'); back(); time.sleep(1)
        e2e.press('Speaker'); time.sleep(1); take('calls-speaker', 'Speaker')
        sh('input keyevent 3'); time.sleep(2); sh('cmd statusbar expand-notifications'); time.sleep(2); take('calls-away', keys=True); sh('cmd statusbar collapse'); e2e.callpage(B); e2e.press('End'); time.sleep(3)
    do('calls-calling calls-incoming calls-voice calls-voice-more calls-speaker calls-away', voice)

    def video():
        _ring(True); _pick_up(); take('calls-video-incoming', 'Decline'); _accept(); take('calls-video', pause=2)
        sh('input keyevent 3'); time.sleep(3); take('calls-picture-in-picture', keys=True)
        e2e.callpage(B); e2e.press('End'); time.sleep(3)
    do('calls-video-incoming calls-video calls-picture-in-picture', video)

    def history():
        tab('Calls'); take('calls-history', 'Contact')
    do('calls-history', history)

    def game():
        _ring(True); _pick_up(); _accept(); e2e.callpage(A); e2e.press('More'); time.sleep(1.5); tap('Play a game together'); time.sleep(1.5); take('calls-game-choice', 'Homeward')
        tap('Homeward'); time.sleep(4); front(B); time.sleep(1.5); tap('Join', 30, True); time.sleep(5); front(A); time.sleep(2); take('calls-game-in-call', 'in the call')
    do('calls-game-choice calls-game-in-call', game)


def _add(item):
    tap('Add', exact=True); time.sleep(1); press(item); time.sleep(2)


def vault():
    def open_():
        you('Vault'); take('vault-start', 'A place of its own', private=True); tap('Choose a PIN', exact=True); take('vault-pin', 'Choose a PIN', private=True)
        new.digits(new.CODE); see('The same PIN again'); new.digits(new.CODE); time.sleep(3); take('vault-empty', 'Nothing here yet', private=True)
        _add('Note'); write('Title', 'Locker'); write('Write here', 'The spare key is with the neighbour'); take('vault-note', 'The spare key', private=True); hide(); back(); time.sleep(2)
    do('vault-start vault-pin vault-empty vault-note', open_)

    def _inside():
        """The vault locks itself when it is left: the PIN again."""
        if find('Tie the knot'):
            new.digits(new.CODE); time.sleep(2)
        if not find('Lock now'):
            you('Vault'); see('Tie the knot'); new.digits(new.CODE); time.sleep(2)

    def photos():
        push('lake'); _inside(); _add('Photos and videos from this phone'); time.sleep(2)
        import re
        reach('Lake', 3); named('Lake')
        emu.shot('diag-vault-picker'); time.sleep(1); maybe('Open', 2) or maybe('Select', 2); time.sleep(3); maybe('Keep them', 5); time.sleep(1); _inside(); take('vault-photos', 'Photo Lake', private=True, pause=2)
    do('vault-photos', photos)

    def paper():
        push('paper'); _inside(); _add('Documents'); file_of('Plan for the weekend'); maybe('Open', 2); time.sleep(2); maybe('Keep them', 5); _inside(); take('vault-document', 'Plan for the weekend', private=True)
    do('vault-document', paper)

    def folder():
        _inside(); tap('More', exact=True); tap('New folder', exact=True); time.sleep(1); write('Name of the folder', 'Papers'); hide(); tap('Save', exact=True); time.sleep(1.5); take('vault-folder', 'Papers', private=True)
        hold('Plan for the weekend') if find('Plan for the weekend') else hold('Locker'); take('vault-export', 'Save a readable copy', private=True)
    do('vault-folder vault-export', folder)

    def settings():
        _inside(); tap('More', exact=True); press('PIN and fingerprint'); take('vault-settings', 'Change the PIN', private=True); back(); time.sleep(1); tap('Lock now', exact=True); time.sleep(2); take('vault-locked', 'Tie the knot', private=True)
    do('vault-settings vault-locked', settings)


def devices():
    def link():
        you('Devices'); take('devices-devices', 'This phone'); press('Link a device'); time.sleep(3); take('devices-link-code', 'Show it to nobody', private=True)
    do('devices-devices devices-link-code', link)

    def backup():
        you('Backup'); take('devices-backup', 'Backup'); press('Turn backups on' if find('Turn backups on') else 'Use a folder'); time.sleep(3); take('devices-recovery-key', 'ecovery key', private=True)
    do('devices-backup devices-recovery-key', backup)

    def storage():
        section('Storage and data'); take('devices-storage', 'Free on this phone')
    do('devices-storage', storage)


def _start(kind, way):
    games.play(A); games.down(kind, exact=True); press(kind, exact=False); time.sleep(1.5); tap(way) if way else None; time.sleep(1.5)


def invite(kind):
    """games.invite, but the game is scrolled to first: with tables waiting it lies below the edge."""
    games.play(A); games.down(kind, exact=True); press(kind, exact=False); time.sleep(1); tap('Contact', exact=True); time.sleep(2)
    home(B); tap('Local User', exact=True); time.sleep(2); tap('Join', exact=True); time.sleep(2); front(A); games.start_game(); time.sleep(2)


def games_():
    def alone():
        games.play(A); take('games-play-page', 'Start'); games.down('Hushword', exact=True); tap('Hushword'); time.sleep(1.5); take('games-new-table', 'Letters'); games.rules(); down('Play alone'); tap('Play alone'); time.sleep(2); games.start_game(); see('Send the guess')
        games.word('stone'); games.hints(True); games.word('crate'); take('games-hushword', 'still fit')
        tap('More', exact=True); press('Rules'); time.sleep(1.5); take('games-rules', 'How to play')
    do('games-play-page games-new-table games-hushword games-rules', alone)

    def two():
        games.play(A); games.down('Hushword', exact=True); tap('Hushword'); time.sleep(1.5)
        if find('Stop looking for the words'): # the game alone still runs, and the touch opened it
            tap('Stop looking for the words'); time.sleep(.6); tap('Stop', exact=True); time.sleep(3); games.play(A); games.down('Hushword', exact=True); tap('Hushword'); time.sleep(1.5)
        games.rules(); down('Contact', exact=True); tap('Contact', exact=True); time.sleep(2.5); take('games-lobby', 'Waiting')
        home(B); tap('Local User', exact=True); time.sleep(2.5); take('games-invitation', 'Join'); tap('Join', exact=True); time.sleep(3); front(A); games.start_game(); time.sleep(2)
        games.word('stone'); front(B); see('Send the guess'); games.word('light'); take('games-hushword-two', 'Send the guess')
        maybe('Open chat', 2) or (tap('More', exact=True), tap('Open chat', exact=True)); time.sleep(1.5); write('Message', 'Your turn to shine'); tap('Send', exact=True); time.sleep(1.5); take('games-chat', 'Your turn to shine', keys=True)
    do('games-lobby games-invitation games-hushword-two games-chat', two)

    def ludo():
        _start('Homeward', 'Play against the app')
        if not find('Roll', exact=True):
            games.start_game(); time.sleep(2)
        for _ in range(12):
            if find('Move here', exact=True):
                tap('Move here', exact=True); time.sleep(1.5)
            elif maybe('Roll', 1):
                time.sleep(2)
        take('games-homeward', 'Homeward')
    do('games-homeward', ludo)

    def shades():
        invite('Shades'); time.sleep(3); take('games-shades', 'Draw pile', pause=2)
    do('games-shades', shades)

    def beads():
        invite('Beadfall')
        for a, b in ((1, 1), (2, 2), (3, 7)):
            front(A); games.thread(a); front(B); games.thread(b)
        front(A); time.sleep(1.5); take('games-beadfall', 'Beadfall')
    do('games-beadfall', beads)


def assistant():
    def on():
        say('Can we move the picnic to Sunday?'); other('Yes, Sunday at ten by the lake. I bring bread and fruit.'); other('Do not forget the blanket')
        tab('Assistant'); time.sleep(1); take('assistant-start', 'Assistant'); maybe('Turn it on', 4); maybe('Not now', 2); time.sleep(2)
        if maybe('Sum up a chat', 4):
            time.sleep(1); tap('Contact'); time.sleep(8); take('assistant-sum-up', 'Contact')
    do('assistant-start assistant-sum-up', on)

    def ask():
        tab('Assistant'); write('Ask about your chats', 'When is the picnic?'); tap('Send', exact=True); time.sleep(8); take('assistant-ask', 'Sunday')
    do('assistant-ask', ask)

    def finds():
        """What was said is found and taken out of the message, in all chats and in one, without a model."""
        other('By the way, my birthday is on 14 March 1998'); other('The wifi password is Sunflower22'); other('naalaiku kaalaila 7 mani ku kalyanam'); other('Good night')
        def ask(q, field='Ask about your chats'): write(field, q); tap('Send', exact=True); time.sleep(4); hide()
        tab('Assistant'); ask("When is Contact's birthday?"); take('assistant-finds', '14 March 1998', 'From one message')
        tap('my birthday is on'); see('Good night', 20); take('assistant-finds-message', '14 March 1998')
        tab('Assistant'); ask('kalyanam eppo?'); take('assistant-finds-tanglish', 'kaalaila 7 mani', 'That is')
        chat(); tap('More', exact=True); tap('Ask about this chat'); see('Reading: Contact', 15); ask('What is the wifi password?', 'Ask about this chat'); take('assistant-finds-in-chat', 'Sunflower22', 'Reading: Contact')
        ask('Where is the volcano?', 'Ask about this chat'); take('assistant-finds-nothing', 'I found nothing about this in this chat')
    do('assistant-finds assistant-finds-message assistant-finds-tanglish assistant-finds-in-chat assistant-finds-nothing', finds)

    def help_():
        chat(); hold('blanket'); press('Translate, explain or summarise'); time.sleep(1.5); take('assistant-help', 'Translate to')
    do('assistant-help', help_)

    def models():
        section('Assistant'); take('assistant-models', 'Hugging Face') if find('Hugging Face') else (press('Choose a model', exact=False), take('assistant-models', 'Hugging Face', pause=4))
    do('assistant-models', models)

    def replies():
        say('Good night, see you')  # the password above keeps the row silent until one has answered
        other('Shall I pick you up?'); chat(); time.sleep(4); take('assistant-replies', 'Suggested on this phone')
    do('assistant-replies', replies)


def settings():
    def top():
        e2e.myself(A); take('settings-you', 'Note to self'); press('Settings'); take('settings-home', 'Privacy', 'Notifications')
    do('settings-you settings-home', top)

    def profile():
        you('Settings'); tap('@local_user'); time.sleep(1.5); take('settings-profile', 'Your mark')
    do('settings-profile', profile)

    def privacy():
        section('Privacy'); take('settings-privacy', 'What others see'); up(); up(); take('settings-privacy-more', pause=1)
    do('settings-privacy settings-privacy-more', privacy)

    for key, name, word in (('settings-chats', 'Chats', 'Disappearing messages'), ('settings-connection', 'Connection', 'Without Google'), ('settings-assistant', 'Assistant', 'Assistant'), ('settings-about', 'About', 'The service sees')):
        do(key, lambda: (section(name), take(key, word)))

    def look():
        section('Text size and look'); take('settings-look', 'Text size'); press('Night'); time.sleep(2); home(A); take('settings-night', 'Contact')
        section('Text size and look'); press('Wallpaper', exact=False); time.sleep(2); take('settings-wallpaper', 'Plain weave')
        section('Text size and look'); emu.swipe(540, 800, 540, 1900, 300); time.sleep(1); tap('Device', exact=True)
    do('settings-look settings-night settings-wallpaper', look)


def lock():
    def code():
        section('Privacy'); press('Lock the app'); take('lock-choose', 'What opens the app?'); tap('A code of your own'); take('lock-code', 'Choose a code')
        new.digits(new.CODE); see('The same code again'); new.digits(new.CODE); time.sleep(2); e2e.down('Lock after'); tap('Lock after'); tap('At once', exact=True); time.sleep(1)
        sh('input keyevent 3'); time.sleep(2); front(A); take('lock-locked', 'Your code for this app', private=True); new.digits(new.CODE); time.sleep(2)
    do('lock-choose lock-code lock-locked', code)

    def hidden():
        home(A); hold('Contact'); tap('More', exact=True); tap('Hide behind the lock', exact=True); time.sleep(2); take('lock-hidden', 'Hidden')
    do('lock-hidden', hidden)


def site(only=None):
    """The pictures of the website (site/shots), at its own size: -f size=824x1784/320, once by day and once at night. After album:connect."""
    one = lambda name, f: only in (None, name) and do(name, f)
    def talk():
        say('I saved you a place by the water'); other('I will bring the blanket'); say('Then I bring lunch')
        push('dusk'); home(B); tap('Local User', exact=True); time.sleep(1.5); tap('Attach', exact=True); time.sleep(1.2); press('Gallery'); time.sleep(2); chosen()
        see('Add words', 20); write('Add words', 'The boats are back'); tap('Send', exact=True); time.sleep(6)
        try:  # the keyboard of the machine knows no Tamil: the words come as something shared from another app
            sh(f"am start -a android.intent.action.SEND -t text/plain -p {A} --es android.intent.extra.TEXT '\u0ba8\u0bbe\u0bb3\u0bc8\u0b95\u0bcd\u0b95\u0bc1 \u0b95\u0bca\u0b9e\u0bcd\u0b9a\u0bae\u0bcd \u0b9a\u0bc0\u0b95\u0bcd\u0b95\u0bbf\u0bb0\u0bae\u0bcd \u0bb5\u0bbe, \u0b9a\u0bb0\u0bbf\u0baf\u0bbe?'")
            see('Send to', 15); tap('Contact', exact=True); time.sleep(1); tap('Send', exact=True); time.sleep(3)
        except AssertionError as x: print('   no Tamil line', str(x)[:200], flush=True)
        chat('Local User', B); b = see('Record a voice message', 20)[3]; x, y = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2; sh(f'input swipe {x} {y} {x} {y} 6000'); time.sleep(3)
        chat(); time.sleep(2); hold('The boats are back'); tap('\u2764\ufe0f', 10, True); time.sleep(2); take('site-talk', 'The boats are back', pause=2)
    one('site-talk', talk)

    def table():
        # without the camera: a virtual phone films only a test picture
        _ring(False); _pick_up(); _accept(); e2e.callpage(A); maybe('Back to this call', 2); e2e.press('More'); time.sleep(1.5); tap('Play a game together'); time.sleep(1.5); tap('Homeward'); time.sleep(4)
        front(B); time.sleep(1.5); tap('Join', 30, True); time.sleep(5)
        for i in range(6):
            for p in (A, B):
                front(p); time.sleep(1.2); maybe('Roll', 1) and time.sleep(2.5); maybe('Move here', 1) and time.sleep(2)
        front(A); time.sleep(3); take('site-table', 'in the call', pause=2); e2e.callpage(A); e2e.press('End'); time.sleep(3)
    one('site-table', table)

    def voice():
        _ring(False); _pick_up(); _accept(); e2e.callpage(A); maybe('Back to this call', 3); time.sleep(6); take('site-call', 'End', keys=True, pause=2); e2e.press('End'); time.sleep(3)
    one('site-call', voice)

    def plans():
        say('Ready when you are'); chat(); write('Message', 'Happy birthday. Lunch at twelve'); hide(); tap('Send later', exact=True); time.sleep(1.5); print('   later:', words()[:30], flush=True)
        maybe('Tomorrow at 8:00', 2) or maybe('Tomorrow morning', 2) or tap('In 1 hour'); time.sleep(2); you('Scheduled messages'); take('site-later', 'Lunch at twelve')
    one('site-later', plans)

    def assistant_():
        other('Yes, Sunday at ten by the lake. I bring bread and fruit.'); tab('Assistant'); time.sleep(1); maybe('Turn it on', 4); maybe('Not now', 2); time.sleep(2)
        tap('Sum up a chat', 10); time.sleep(1); tap('Contact'); time.sleep(9); take('site-assistant', 'Days and times')
    one('site-assistant', assistant_)
def sitetable():
    """Only the game in a call, when nothing else has changed."""
    site('site-table')

def site2():
    """The rest of them, in a visit of its own: one run has no time for all."""
    def race():
        _start('Homeward', 'Play against the app')
        if not find('Roll', exact=True): games.start_game(); time.sleep(2)
        for _ in range(24):
            if find('Move here', exact=True): tap('Move here', exact=True); time.sleep(1.5)
            elif maybe('Roll', 1): time.sleep(2.2)
            if _ > 14 and find('Move here', exact=True): break
        take('site-homeward', 'Homeward')
    do('site-homeward', race)

    def cards():
        _start('Shades', 'Play against the app')
        if not find('Draw pile'): games.start_game()
        see('Your turn', 40); maybe('Skip', 1); take('site-shades', 'Draw pile', pause=2)
    do('site-shades', cards)

    def list_():
        for name, line in (('Book club', 'I am two chapters behind'), ('Weekend circle', 'I have two of them')):
            home(A); tap('New chat'); time.sleep(1); tap('New group', exact=True); time.sleep(1.5); write('Name', name); hide(); reach('Contact', exact=True); tap('Contact', exact=True); time.sleep(.6); tap('Create', exact=True); time.sleep(5); see('Message')
            say(line, name, B); time.sleep(2)
        tab('Status', B); press('Words'); write('Words of your status', 'A quiet morning by the lake'); hide(); tap('Share', exact=True); time.sleep(5)
        other('Ready when you are'); home(A); time.sleep(3); take('site-chats', 'Weekend circle', pause=2)
    do('site-chats', list_)


def site3():
    """The newest games, against the app and in the middle of it, and a word that was found in a chat."""
    sh('settings put global heads_up_notifications_enabled 0', ok=False) # both apps are on this one phone: the other's news would drop down over the picture
    import fourwords, hemline, rosewood, twofold
    def words_():
        fourwords.table('Play against the app'); games.start_game(); see('Word 1: ', 20); time.sleep(4); tidy_bar(); mine = 0
        for k in range(40): # into the second word; then one picture after the other, for the other one types for a few seconds only: the best is chosen by eye
            loom, c, w = seen = fourwords.look(); assert not fourwords.over(w), 'over before the picture'
            got = fourwords.choose(A, k, seen)
            if got is None: time.sleep(1); continue
            if fourwords.write(got[1], got[2]): fourwords.send()
            else: continue
            if got[0] < 2: time.sleep(2.5); continue
            end = time.time() + 25; n = 0 # the computer types its word right after mine, where one can see it
            while time.time() < end: emu.shot(f'site-hushword-{mine}{n:02d}'); n += 1
            mine += 1
            if mine == 2: TAKEN.add('site-hushword'); return
        raise AssertionError('the second word was not reached')
    do('site-hushword', words_)

    def carrom():
        _start('Rosewood', 'Play against the app'); games.start_game(); rosewood.turn(); time.sleep(1)
        for n in range(2): rosewood.shoot(n); time.sleep(1) # the computer is good: after four shots it has nearly won
        rosewood.turn(); take('site-rosewood', 'Powder', pause=3)
    do('site-rosewood', carrom)

    def cloth():
        page_ = hemline.pick; page_(); time.sleep(1.5); tap('Play against the app'); games.start_game()
        for k in range(14):
            if hemline.line(k, drawn=k % 4 == 3) is None: break
        hemline.turn(); take('site-hemline', 'Hemline', pause=3)
    do('site-hemline', cloth)

    def pairs():
        twofold.tile(); tap('Play against the app'); see('Start the game'); games.start_game(); head = twofold.Head()
        for k in range(8): # until each has something on their pile and the tray is still full enough
            if twofold.go(head, k) is None or sum(v[0].startswith('empty') for v in twofold.look()[0].values()) >= 8: break
        t = twofold.turn(head); assert t, 'over before the picture'; twofold.unfold(head, twofold.hidden(t)[0]); take('site-twofold', 'Twofold', pause=1.5)
    do('site-twofold', pairs)

    def found():
        for who, line in (('me', 'Shall we walk around the lake on Sunday?'), ('you', 'Yes. I know a bench by the water'), ('me', 'Then I bring the big blanket'), ('you', 'And I bring lunch for both of us'), ('me', 'The lake is quiet in the morning'), ('you', 'Then ten in the morning')):
            say(line) if who == 'me' else other(line)
        chat(); tap('More', exact=True); time.sleep(.6); tap('Search in this chat', exact=True); time.sleep(1); write('Search in this chat', 'lake'); time.sleep(2); take('site-found', '1 of 2', pause=2)
    do('site-found', found)


def site4():
    """Beadfall against the app, with beads on most threads and nobody at four yet."""
    sh('settings put global heads_up_notifications_enabled 0', ok=False)
    import beadfall
    def beads():
        for _ in range(3): # a game can be lost before there is something to see
            _start('Beadfall', 'Play against the app'); games.start_game(); time.sleep(2); hung = 0
            while 'site-beadfall' not in TAKEN or hung < 18:
                threads = beadfall.turn()
                if threads is None: break
                hung = sum(map(len, threads)); print('beads:', hung, threads, flush=True)
                if hung >= 10: take('site-beadfall', 'Your turn', pause=2.5) # the last one of these is used
                col = beadfall.choose(threads)
                if col is None: break
                beadfall.drop(col, threads)
            if 'site-beadfall' in TAKEN: return
        assert 'site-beadfall' in TAKEN, 'over before the picture'
    do('site-beadfall', beads)


def site5():
    """The page of a wake-up, really rung by the alarm clock. The phone goes to a place of the earth where it is morning now."""
    import waking
    def morning():
        utc = int(sh('date -u +%H')); by = (6 - utc) % 24; by -= 24 if by > 14 else 0
        sh(f"cmd alarm set-timezone Etc/GMT{'-' if by > 0 else '+'}{abs(by)}"); time.sleep(3); print('it is', sh('date +%H:%M'), flush=True)
        due = waking.ask(4); waking.asleep_until(due)
        try: waking.rung(due); tidy_bar(waking.clock(due).replace(':', '')); time.sleep(3); see('The train goes at seven'); shot('site-morning'); TAKEN.add('site-morning')
        finally: waking.awake()
        tap('Not today', exact=True)
    do('site-morning', morning)


STEPS = {'setup': setup, 'site': site, 'site2': site2, 'site3': site3, 'site4': site4, 'site5': site5, 'sitetable': sitetable, 'onboarding': onboarding, 'connect': connect, 'chats': chats, 'media': media, 'attach': attach_more, 'groups': groups, 'status': status, 'later': later, 'notify': notify,
         'putaway': put_away, 'calls': calls, 'vault': vault, 'devices': devices, 'games': games_, 'assistant': assistant, 'settings': settings, 'lock': lock}
run = types.SimpleNamespace(**STEPS)  # run.py looks a step up by its name
