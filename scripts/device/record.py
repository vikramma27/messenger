"""Recording calls, proven on two phones: STEPS="two:join,connect,choose,tape,listen,file,cut" (the finished app) and "two:join,connect,choose,bare,film,listen,file"
(the test build, whose picture may be encoded in software: a virtual phone has no encoder of its own). Phone 1 records. Each phone hears its own voice: syllables of
500 Hz before phone 1, of 820 Hz before phone 2, never at the same time. What the saved ordinary file holds is measured here, outside the app."""
import array, glob, json, math, os, re, subprocess, tempfile, time
import emu, e2e
from emu import sh, see, tap, words, find, back, nodes

TONES = {1: 500, 2: 820}
LONG = int(os.environ.get('LONG', '120'))
QUIET = 'quiet' in os.environ.get('STEPS', '') # phones without a microphone and a loudspeaker, as in all other runs: everything but the voices
FOLDER = f'/sdcard/Documents/{e2e.APP}/Recordings'
seen = {}

def voices(tones=True):
    """Two microphones that are not there, with a voice before each."""
    # The emulator asks for the sound server only where it is told to, or where XDG_RUNTIME_DIR names a running one. On GitHub's machine there is neither: the phones were deaf, and nobody said so.
    run = os.path.join(tempfile.gettempdir(), 'sound'); os.makedirs(run, mode=0o700, exist_ok=True); os.chmod(run, 0o700); os.environ['XDG_RUNTIME_DIR'] = run
    subprocess.run(['pulseaudio', '--start', '--exit-idle-time=-1'], check=True); subprocess.Popen(['Xvfb', ':7', '-screen', '0', '1600x1200x24'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); time.sleep(2)
    subprocess.run(['pactl', 'load-module', 'module-native-protocol-tcp', 'listen=127.0.0.1', 'port=4713', 'auth-anonymous=1'], check=True, stdout=subprocess.DEVNULL)
    for n, hz in TONES.items():
        for name in (f'mouth{n}', f'ear{n}'): subprocess.run(['pactl', 'load-module', 'module-null-sink', f'sink_name={name}', 'rate=48000', 'channels=1'], check=True, stdout=subprocess.DEVNULL)
        if not tones: continue
        turn = f'lt(mod(t+{4 if n == 2 else 0},8),3.6)'; beat = 'pow(sin(PI*mod(t,0.4)/0.4),2)'
        subprocess.Popen(['ffmpeg', '-loglevel', 'error', '-re', '-f', 'lavfi', '-i', f"aevalsrc='{turn}*{beat}*(0.4*sin(2*PI*{hz}*t)+0.12*sin(4*PI*{hz}*t))':s=48000", '-f', 'pulse', '-device', f'mouth{n}', f'voice{n}'], stdin=subprocess.DEVNULL)
def loud(source, seconds=9):
    """How loud it is at a place of the sound server, and how often it swings in a second: 0 to 32767. Nine seconds hold a whole turn of each voice."""
    raw = subprocess.run(f'timeout {seconds} parecord -d {source} --raw --rate=48000 --channels=1 --format=s16le', shell=True, capture_output=True, env={**os.environ, 'PULSE_SERVER': 'tcp:127.0.0.1:4713'}).stdout
    v = array.array('h', raw[:len(raw) // 2 * 2]); return max(map(abs, v), default=0), round(sum(a < 0 <= b for a, b in zip(v, v[1:])) / max(1e-9, len(v) / 48000))
def speaking():
    """The two voices themselves, and what comes out of the phones. A voice that is not there would look like an app that does not record."""
    at = [f'{k}{n}' for n in TONES for k in ('mouth', 'ear')]; said = dict(zip(at, __import__('concurrent.futures').futures.ThreadPoolExecutor(4).map(lambda x: loud(x + '.monitor'), at))); print('LOUD', json.dumps(said), flush=True); return said
def listening(n):
    """Who holds the microphone of this phone, whether Android gives them silence or has switched it off for the whole phone, and how loud it is where Android reads it."""
    on(n); said = [l.strip()[:260] for l in sh('dumpsys audio', ok=False).splitlines() if re.search(r'silenced|session:.*source|RecordActivity|mMode|mode owner|mic.{0,3}mute|muted=|MicMute', l, re.I)][-40:]
    rows = sh('dumpsys media.audio_flinger', ok=False).splitlines()
    for i, l in enumerate(rows):
        if re.search(r'Input device|Audio source|Total reads|Overruns|Frames read|Record thread|Input thread|Hal format|mic mute|mMicMute', l, re.I): said.append(l.strip()[:200])
        if 'Signal power history' in l: said += [x.strip()[:200] for x in rows[i:i + 4]]
    said += [l.strip()[:240] for l in sh('dumpsys telecom', ok=False).splitlines() if re.search(r'mute', l, re.I)][-14:]
    said += [l.strip()[:240] for l in sh('logcat -d', ok=False).splitlines() if re.search(r'ranchu.*(mic|gain|source|pcm|mode)|setMic|MicMute|microphone', l, re.I)][-25:]
    print(f'MICROPHONE of phone {n}', *said, sep='\n   ', flush=True)

def ear(n):
    there = 'tcp:127.0.0.1:4713'; mouth, own = f'mouth{n}.monitor', f'ear{n}'
    return {'DISPLAY': ':7', 'PULSE_SERVER': there, 'PULSE_SOURCE': mouth, 'PULSE_SINK': own, 'QEMU_PA_SERVER': there, 'QEMU_PA_SOURCE': mouth, 'QEMU_PA_SINK': own}
def hears(port):
    """Whether the phone found its microphone: said at once, not after twenty minutes of silence."""
    said = [l.strip() for l in open(f'{emu.OUT}emulator{"" if port == 5580 else port}.log', encoding='utf-8', errors='replace') if 'pulse' in l.lower() or 'audio driver' in l]
    print('sound of the phone:', said or 'no complaint', flush=True); print(subprocess.run('pactl list short clients; pactl list short source-outputs; pactl list short sink-inputs', shell=True, capture_output=True, text=True).stdout[-900:], flush=True)
    talks = subprocess.run('pactl list short source-outputs', shell=True, capture_output=True, text=True).stdout.strip().splitlines()
    if len(talks) < (1 if port == 5580 else 2) or any('Could not init' in l or 'Failed' in l for l in said): raise SystemExit('the phone has no sound: ' + (' / '.join(said) or 'it does not listen'))

def main(): import sys; return sys.modules['__main__']
def on(n): main().on(n)
def pair(name): main().pair(name)
def A(): return main().A

def choose():
    """Both kinds of calls are recorded by themselves, after the one card was read."""
    on(1); sh('setprop log.tag.calls DEBUG'); sh('settings put secure immersive_mode_confirmations confirmed') # Android's hint about the full screen, which comes once on a new phone
    e2e.section(A(), 'Calls'); e2e.down('Recording calls'); tap('Recording calls'); see('Voice calls'); emu.shot('rec-1-choices')
    every(0); see('Before you record'); emu.shot('rec-2-card'); tap('I have read this'); time.sleep(1); emu.shot('rec-3-chosen')
    e2e.down('Your recordings', 1) if find('Your recordings') else None
def every(which):
    """"Every call" stands twice on the page: 0 for voice calls, -1 for video calls."""
    b = sorted((n[3] for n in nodes() if (n[0] or '').startswith('Every call') or n[1] == 'Every call'), key=lambda b: b[1])[which]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1)
def videos():
    on(1); e2e.section(A(), 'Calls'); e2e.down('Recording calls'); tap('Recording calls'); see('Voice calls'); emu.swipe(540, 1700, 540, 900); time.sleep(1)
    every(-1); emu.shot('rec-3-videos')

def ring(kind):
    a = A(); main().both(lambda n: [sh(f'pm grant {a} android.permission.{r}', ok=False) for r in ('RECORD_AUDIO', 'CAMERA')])
    # The microphone of a virtual phone hands out silence when the computer is busy: each voice is laid in right behind it, see Rtc.kt. All the rest of its way is real.
    if not QUIET: main().both(lambda n: sh(f'setprop log.tag.voice{TONES[n]} DEBUG'))
    on(2); e2e.home(a); on(1); sh('logcat -c'); e2e.home(a); tap('Contact', exact=True); time.sleep(1.5); e2e.dial(kind); kind == 'Video call' and (time.sleep(2), main().spots()); on(2); end = time.time() + 40; t = None
    while time.time() < end:
        n = nodes(); k = next((x for x in n if x[0] == 'Accept'), None)
        if k: b = k[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); t = time.time(); time.sleep(.5)
        elif t: return t # the note was still coming down when it was touched: it is touched until it is gone
        else: time.sleep(.5)
    raise AssertionError(f'nothing to answer with: {words()[:30]}')
def calling(): return 'CallService' in sh(f'dumpsys activity services {A()}', ok=False)
def hang():
    """Over a running picture the buttons step aside faster than a screen is read: they are called back and End is touched in one go, where it stood while it rang. It counts when the call is over."""
    on(1); w, h = map(int, sh('wm size').split()[-1].split('x')); assert calling(), 'no call is running'
    for _ in range(8):
        n = find('End', exact=True) or find('End the call', exact=True)
        if n: b = n[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}')
        else: sh(f'input tap {w // 2} {h // 2}' + ('; sleep 0.7; input tap %d %d' % main().SPOT['End'] if main().SPOT else ''))
        time.sleep(3)
        if not calling(): return
    raise AssertionError(f'the call does not end: {words()[:30]}')
def smooth(name):
    """How many pictures of the other one were decoded and shown in the call, by WebRTC's own count, and what the app and the phone had to do for it."""
    on(1); said = [json.loads(l.split('frames ', 1)[1]) for l in sh('logcat -d -s calls:D', ok=False).splitlines() if 'frames {' in l]
    if len(said) < 3: print(name, 'no counts', said); return
    a, b = said[1], said[-1]; s = (b['ms'] - a['ms']) / 1000; r = {k: round((b[k] - a[k]) / s, 2) for k in ('got', 'sent')}; r['stood'] = b['stood'] - a['stood']; r['seconds'] = round(s); r['processor'] = sh(f'top -b -n 2 -d 3 -p $(pidof {A()}) | tail -1', ok=False).split()[8:9]
    seen[name] = r; print('CALL', name, json.dumps(r), flush=True)

def signs(n, wanted):
    """What phone n says about recording. A screen that could not be read says nothing: it is read again, up to a minute. Where a sign must stand, it is given that time to come; where none may stand, the first screen that can be read counts."""
    on(n); end = time.time() + 60
    while True:
        w = words(); r = [x for x in w if 'ecord' in x]
        if not w: # over a running picture without its buttons Android's reader often finds no page: it says why, the buttons are called back by a touch, and it looks at once
            print(f'   phone {n}: no page to read:', sh('uiautomator dump /sdcard/page.xml', ok=False)[-160:].strip(), flush=True)
            try: main().SPOT and main().bars(); w = words(); r = [x for x in w if 'ecord' in x]
            except AssertionError as x: print('  ', x, flush=True)
        if w and (r or not wanted) or time.time() > end: assert w, f'phone {n}: the screen could not be read for a minute'; return r
        time.sleep(1.5)
def talk(name, kind, seconds, recorded):
    try: talked(name, kind, seconds, recorded)
    except BaseException:
        try: calling() and hang() # a call left behind makes every step after it red
        except Exception as x: print('   and it could not be ended:', x, flush=True)
        raise
def talked(name, kind, seconds, recorded):
    ring(kind); time.sleep(8); sign = signs(1, recorded); pair(f'rec-{name}-call'); print('the sign:', sign, flush=True)
    assert bool(sign) == recorded, f'recorded: {recorded}, on the page: {words()[:40]}'
    told = signs(2, False); assert not told, f'the other phone knows of it: {told}'
    if not QUIET and kind == 'Voice call': listening(1); listening(2); said = speaking(); assert min(v[0] for k, v in said.items() if k[0] == 'm') > 3000, 'the voices before the phones are silent'
    time.sleep(max(0, seconds - 14)); smooth(name); hang(); time.sleep(4)
def inside():
    """A short voice call, looked at from inside: where a voice gets lost between the microphone of one phone and the loudspeaker of the other."""
    ring('Voice call'); time.sleep(10); listening(1); listening(2); print('in the call'); speaking(); pair('rec-inside')
    for n in (1, 2): on(n); sh('input keyevent KEYCODE_VOLUME_UP KEYCODE_VOLUME_UP KEYCODE_VOLUME_UP'); print(f'phone {n}:', sh('dumpsys media_session | grep -i volume | head -5; settings get system volume_voice; dumpsys audio | grep -A6 STREAM_VOICE_CALL', ok=False)[:900], flush=True)
    print('louder'); speaking()
    for n in (1, 2): on(n); tap('Mute'); time.sleep(1); tap('Mute' if find('Mute', exact=True) else 'Unmute')
    time.sleep(2); print('muted and back again'); speaking(); listening(1); hang()
def whole():
    """Not one block of the voices was left out: the recorder says so itself when it closes the file."""
    on(1); end = time.time() + 90
    while True:
        said = sh('logcat -d -s record', ok=False)[-1500:]
        if 'sound: ' in said or time.time() > end: break
        time.sleep(3) # a busy phone is still encoding what came last
    print('THE RECORDER', said, sep='\n', flush=True); assert QUIET or 'sound: whole' in said, 'sound is missing in the recording'
def tape(): talk('voice', 'Voice call', LONG, True); sealed('voice'); whole()
def bare():
    """The same video call without a recording, to compare with."""
    talk('bare', 'Video call', min(LONG, 75), False)
def film(): videos(); talk('video', 'Video call', LONG, True); sealed('video'); whole()

def sealed(name):
    """The file as it lies on the phone: nothing in it can be read, its name says only when."""
    on(1); f = sh(f'ls -t {FOLDER}').splitlines(); print('files:', f, flush=True); assert f and re.fullmatch(r'\d{4}-\d\d-\d\d \d\d\.\d\d\.\d\d\.sealed', f[0]), f
    assert not [x for x in sh('find /sdcard -newer /sdcard/Android -type f', ok=False).splitlines() if x.endswith(('.mp4', '.m4a', '.aac', '.wav'))], 'a plain file'
    p = f'{emu.OUT}{name}.sealed'; emu.adb('pull', f'{FOLDER}/{f[0]}', p); raw = open(p, 'rb').read(); os.remove(p)
    for w in (b'ftypM4A', b'ftypisom', b'moov\x00', b'mp4a\x00', b'avc1\x00', b'avcC\x01', b'Contact', b'contact_one', b'Local User'): assert w not in raw, w
    assert len(set(raw[-65536:])) == 256; seen[name + '-bytes'] = len(raw); print('SEALED', name, len(raw), 'bytes', flush=True)

def newest():
    on(1); e2e.home(A()); n = [x for x in nodes() if (x[0] or '').startswith('Calls')][-1][3]; sh(f'input tap {(n[0]+n[2])//2} {(n[1]+n[3])//2}'); time.sleep(1.5); tap('Recordings', exact=True); see('Contact', 20); time.sleep(1.5); emu.shot('rec-list')
def openit():
    """The newest one: the uppermost in the list."""
    newest(); b = min((n[3] for n in nodes() if 'contact' in (n[1] + '|' + n[2]).lower()), key=lambda b: b[1]); sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); see('Place in the recording', 20); time.sleep(1.5)
def where(): return next((n[0] for n in nodes() if re.search(r'\d+:\d\d', n[0] or '')), '')
def clock():
    t = [n[0] for n in nodes() if re.fullmatch(r'\d+:\d\d(:\d\d)?', n[0] or '')]; f = lambda x: sum(int(v) * 60 ** i for i, v in enumerate(reversed(x.split(':')))); return [f(x) for x in t]
def player():
    """What Android's player said about it, and the app beside it."""
    own = sh(f'pidof {A()}', ok=False).split()[:1]; keys = ('MediaPlayer', 'NuPlayer', 'GenericSource', 'Extractor', 'MPEG4', 'CCodec', 'Codec2', 'MediaCodec', 'AudioTrack', 'DataSource', ' play ', 'IllegalState', 'Exception')
    said = [l for l in sh('logcat -d', ok=False).splitlines() if any(k in l for k in keys) or own and f' {own[0]} ' in l[18:32] and (' W ' in l or ' E ' in l)]
    print('THE PLAYER', *[l[6:260] for l in said[-70:]], sep='\n   ', flush=True)
def listen():
    """It plays: the time runs, also with the screen off."""
    openit(); emu.shot('rec-page')
    if find('Large picture'): # before it is played there is a picture already, no black cloth
        b = next(n[3] for n in nodes() if 'The picture of the call' in (n[1] + '|' + n[2])); from PIL import Image
        light = max(v for v, n in enumerate(Image.open(f'{emu.OUT}rec-page.png').convert('L').crop((b[0] + 9, b[1] + 9, b[2] - 9, b[1] + (b[3] - b[1]) // 2)).histogram()) if n > 50); print('the first picture', light, flush=True); assert light > 40, 'black before it is played'
    a = clock(); tap('Play', exact=True); time.sleep(5); emu.shot('rec-plays'); b = clock(); print('time', a, '->', b, flush=True); b[0] < a[0] + 3 and player(); assert b[0] >= a[0] + 3, (a, b)
    sh('input keyevent 26'); time.sleep(8); sh('input keyevent 224; wm dismiss-keyguard'); time.sleep(2); c = clock(); print('after the dark', c, flush=True); assert c and c[0] >= b[0] + 6, (b, c); tapped = find('Pause', exact=True); tapped and tap('Pause', exact=True)
    if find('Large picture'): tap('Large picture'); time.sleep(2); emu.shot('rec-large'); back()
def heard(p):
    """Per quarter of a second how much of each voice is in the file."""
    raw = subprocess.run(['ffmpeg', '-loglevel', 'error', '-i', p, '-vn', '-ac', '1', '-ar', '8000', '-f', 's16le', '-'], capture_output=True, check=True).stdout; x = array.array('h', raw); n = 2000; out = []
    def part(s, hz):
        w = 2 * math.cos(2 * math.pi * hz / 8000); a = b = 0.0
        for v in s: a, b = v + w * a - b, a
        return math.sqrt(max(0, a * a + b * b - w * a * b)) * 2 / len(s) / 32768
    for i in range(0, len(x) - n, n): out.append((part(x[i:i+n], TONES[1]), part(x[i:i+n], TONES[2])))
    return out
def file(name='saved', least=0.8):
    """Saved as an ordinary file into the downloads, taken off the phone and measured with a tool that is not ours."""
    openit(); tap('More', exact=True); tap('Save as ordinary file'); see('An ordinary file is not locked'); emu.shot('rec-warning'); tap('Go on', exact=True); see('Where should it be saved?', 10); time.sleep(1); emu.shot('rec-save'); tap('In Downloads'); see('Saved in Downloads', 40)
    f = sh('ls -t /sdcard/Download/*/Call*').splitlines()[0].strip(); p = f'{emu.OUT}{name}{os.path.splitext(f)[1]}'; emu.adb('pull', f, p, t=300); print('ordinary file:', os.path.basename(f), os.path.getsize(p), flush=True)
    info = json.loads(subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration,size:stream=codec_name,width,height,avg_frame_rate,nb_frames,duration', '-of', 'json', p], capture_output=True, check=True, text=True).stdout); print('FILE', name, json.dumps(info), flush=True)
    # Decoded from beginning to end without a complaint. The tool's own output counts pictures by their usual pace; a slow phone brings less than one a second, so two may fall on one count there: the times in the file itself are looked at instead.
    broken = '\n'.join(l for l in subprocess.run(['ffmpeg', '-v', 'error', '-i', p, '-f', 'null', '-'], capture_output=True, text=True).stderr.splitlines() if l.strip() and 'dts to muxer' not in l and 'Last message repeated' not in l); assert not broken, broken[:500]
    for k in 'va':
        t = [float(x) for x in subprocess.run(['ffprobe', '-v', 'error', '-select_streams', k, '-show_entries', 'packet=dts_time', '-of', 'csv=p=0', p], capture_output=True, text=True, check=True).stdout.replace(',', '').split()]; assert all(b > a for a, b in zip(t, t[1:])), 'the times do not rise: ' + k
    q = heard(p); s = float(info['format']['duration']); one = sum(a > .01 and a > 3 * b for a, b in q); other = sum(b > .01 and b > 3 * a for a, b in q); loud = lambda k: round(sorted(x[k] for x in q)[int(len(q) * .9)], 3)
    print('HEARD', name, json.dumps(dict(seconds=round(s, 1), own=one, other=other, of=len(q), own_loud=loud(0), other_loud=loud(1), megabytes_an_hour=round(int(info['format']['size']) / s * 3600 / 1e6, 1))), flush=True)
    if any('width' in x for x in info['streams']):
        for at in (2, s / 2, s - 3): subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-ss', str(at), '-i', p, '-frames:v', '1', f'{emu.OUT}{name}-{int(at)}.png'], check=True)
    assert QUIET or one > len(q) * .15 and other > len(q) * .15, 'one of the voices is missing'
    hush = max((len(x) for x in ''.join('.' if max(a, b) < .01 else 'x' for a, b in q).split('x')), default=0) / 4; print('longest silence', hush, 's', flush=True) # they speak in turns, so more than a second says that something is missing: read together with whole()
    sh(f"rm '{f}'"); return s
def cut():
    """The app is killed in the middle of a recorded call. At its next start everything up to then is there."""
    began = ring('Voice call'); time.sleep(45); on(1); assert any('ecord' in w for w in words()), words()[:30]
    lasted = time.time() - began; sh(f'am force-stop {A()}'); print('ended after', round(lasted), 's', flush=True); time.sleep(3)
    e2e.front(A()); time.sleep(6); openit(); see('The app ended during this call', 10); emu.shot('rec-cut'); back(); s = file('cut'); print('of', round(lasted), 'seconds of the call', round(s), 'are there', flush=True); assert lasted - 14 < s <= lasted + 2, (lasted, s)
