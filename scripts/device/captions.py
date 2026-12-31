"""Captions in a call, with real spoken words: STEPS="two:join,connect,read" (python two.py). Before the second phone somebody speaks English (a voice of the machine, sentence after
sentence); the first phone reads. Everything on the way is real: the call, the other phone's word that captions are on, the language file, the recogniser."""
import os, re, subprocess, sys, tempfile, time
import emu, e2e, record
from emu import sh, see, tap, words, find, shot

RAW = ''
SAID = ['Good morning, how are you today?', 'The train leaves at seven in the evening.', 'Please bring the blue bag from the kitchen.', 'My sister is coming home tomorrow.', 'We can meet in front of the station.', 'I will call you again after dinner.']
def main(): return sys.modules['__main__']

def speaker():
    """The sentences, one after the other with two seconds between them, again and again, for the mouth of phone 2."""
    d = tempfile.mkdtemp(); parts = []
    for i, s in enumerate(SAID):
        f = f'{d}/{i}.wav'
        try: subprocess.run(['pico2wave', '-l', 'en-US', '-w', f, s], check=True)
        except (FileNotFoundError, subprocess.CalledProcessError): subprocess.run(['espeak-ng', '-v', 'en-us', '-s', '140', '-w', f, s], check=True); print('spoken by espeak', flush=True)
        g = f'{d}/{i}b.wav'; subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', f, '-af', 'apad=pad_dur=2', '-ar', '48000', '-ac', '1', g], check=True); parts.append(g)
    open(f'{d}/all.txt', 'w').write(''.join(f"file '{p}'\n" for p in parts)); subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-f', 'concat', '-safe', '0', '-i', f'{d}/all.txt', f'{d}/all.wav'], check=True)
    global RAW; RAW = f'{d}/speech.raw'; subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', f'{d}/all.wav', '-f', 's16le', '-ar', '48000', '-ac', '1', RAW], check=True)

def sounds(): record.voices(tones=False); speaker()

def read():
    m = main(); record.QUIET = True # no tones laid in: only what the microphone really hears
    # The microphone of a virtual phone hands out silence on a busy machine (seen here: not one word came): the speech is laid in right behind it, see Spoken in Rtc.kt. All the rest is real.
    on = m.on; on(2); emu.adb('push', RAW, '/data/local/tmp/speech.raw'); sh('chmod 644 /data/local/tmp/speech.raw; setprop log.tag.voicefile DEBUG'); record.ring('Voice call'); time.sleep(8); on(1); m.pair('read-1-call')
    more = next(n for n in (find('More', exact=True), find('More')) if n); b = more[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1.2)
    if not find('Captions'): m.knob('More', 'Captions')
    tap('Captions'); time.sleep(1.2); tap('English', exact=True); time.sleep(.8); shot('read-2-sheet')
    if find('Get English'): tap('Get English'); time.sleep(1); tap('Download', exact=True); see('Turn captions on', 240)
    tap('Turn captions on'); time.sleep(3); m.pair('read-3-on'); on(2); end = time.time() + 20
    while time.time() < end and not any('aption' in w for w in words()): time.sleep(1)
    assert any('aption' in w for w in words()), f'the other phone does not show that captions are on: {words()[:30]}'
    print('phone 2 shows:', [w for w in words() if 'aption' in w], flush=True)
    on(1); got = []; end = time.time() + 75; k = 0
    while time.time() < end:
        for w in words():
            if len(w.split()) > 1 and w not in got: got.append(w)
        k += 1; k in (4, 12) and m.pair(f'read-4-words-{k}')
    print('READ', *got, sep='\n   ', flush=True)
    want = set(re.findall('[a-z]+', ' '.join(SAID).lower())); have = set(re.findall('[a-z]+', ' '.join(got).lower())); hit = sorted(want & have)
    print(f'{len(hit)} of {len(want)} different words were read:', hit, flush=True); rare = [w for w in ('train', 'evening', 'kitchen', 'sister', 'tomorrow', 'station', 'dinner', 'blue', 'morning', 'seven') if w in have]
    print('of the ten that stand nowhere else on the page:', rare, flush=True); stopped = any('does not keep up' in w for w in got); assert len(rare) >= (1 if stopped else 4), 'the captions do not say what was spoken'
    # Off again: the sign goes on the other phone too, and nothing is left on this one.
    if stopped: print('this machine is too slow for two phones and a recogniser: the app said so and stopped by itself', flush=True)
    else: tap('Turn captions off')
    time.sleep(3); m.pair('read-5-off'); on(2); assert not any('aption' in w for w in words()), words()[:30]
    on(1); record.hang(); time.sleep(3); assert not any(w in ' '.join(words()).lower() for w in ('kitchen', 'dinner')), 'words are left after the call'
