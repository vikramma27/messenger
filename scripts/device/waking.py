"""One person wakes the other, with the real alarm clock of the phone: STEPS="e2e:connect waking:asked,rings,unheard,told,speech,restart".
A sleeps, B wakes. The minutes are real ones."""
import re, time
import emu, e2e
from emu import adb, sh, shot, words, tap, see, find, write, back, nodes
from e2e import A, B, home, front, hide, pid

def now(): return int(sh('date +%s'))
def clock(at): return sh(f'date -d @{at} +%H:%M').strip()
def notes(pkg):
    """What the notifications of an app say now."""
    return '\n'.join(n for n in sh('dumpsys notification --noredact', ok=False).split('NotificationRecord(')[1:] if f'pkg={pkg} ' in n)
def until(what, ok, s):
    end = time.time() + s
    while time.time() < end:
        if ok(): return
        time.sleep(.5)
    shot('FAIL'); raise AssertionError(f'{what}: not within {s} s. There is: {words()[:30]}')
def page(pkg, who):
    home(pkg); tap(who, exact=True); time.sleep(1.2); tap('More', exact=True); time.sleep(.8); shot('waking-menu')
def latest():
    """Touches the newest wake-up of the chat: older ones stand above it."""
    b = max((n for n in nodes() if n[0] and 'wakes you' in n[0]), key=lambda n: n[3][1])[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1)
def typed(due):
    """A time of day by its figures, in the app's own clock."""
    want = clock(due).split(':'); tap('Type it', exact=True); time.sleep(1)
    for k, x in enumerate(want): # the first field is the hour, the second the minute
        n = sorted((n for n in nodes() if 'EditText' in (n[4] or '')), key=lambda n: n[3][0])[-2:][k][3]; sh(f'input tap {(n[0]+n[2])//2} {(n[1]+n[3])//2}'); time.sleep(.4); sh('input keyevent 123 67 67'); sh(f'input text {x}'); time.sleep(.5)
    hide(); tap(f'Choose {want[0]}:{want[1]}'); time.sleep(1)
def told():
    """B reminds A. A wipes it away with the phone's own "Clear all": B hears it, lets it ring once more, and hears that it was opened and done."""
    sh('settings put system time_12_24 24'); page(B, 'Local User'); tap('Lists, notes and reminders'); time.sleep(1.5); tap('New reminder' if find('New reminder') else 'Reminder'); time.sleep(1.2)
    write('Remind of', 'Water the plants'); hide(); due = (now() // 60 + 3) * 60; e2e.down('Other time'); tap('Other time'); time.sleep(1.2); typed(due); shot('told-1-set'); tap('Set the reminder'); see('Water the plants', 20)
    sh('input keyevent 3'); sh('cmd statusbar expand-notifications'); time.sleep(1); wipe(); until('it rings', lambda: 'reminds you' in notes(A), 260); print('rang', now() - due, 's after its minute')
    sh('cmd statusbar expand-notifications'); time.sleep(1.5); shot('told-2-rings'); wipe(); assert 'reminds you' not in notes(A), 'it still stands there'
    until('B hears that it was wiped away', lambda: 'wiped your reminder away' in notes(B), 60); sh('cmd statusbar expand-notifications'); time.sleep(1.5); shot('told-3-news'); tap('wiped your reminder away'); see('Wiped away at', 20); shot('told-4-page')
    e2e.down('Remind again now'); tap('Remind again now'); sh('input keyevent 3'); until('it rings once more', lambda: 'reminds you' in notes(A), 60)
    sh('cmd statusbar expand-notifications'); time.sleep(1.5); tap('reminds you'); see('In 10 minutes', 20); time.sleep(1); shot('told-5-opened'); until('B hears that it was opened', lambda: 'opened your reminder' in notes(B), 60)
    tap('Done', exact=True); until('B hears that it is done', lambda: 'Local User: done' in notes(B), 60); sh('cmd statusbar expand-notifications'); time.sleep(1.5); shot('told-6-done'); sh('cmd statusbar collapse')
def wipe():
    """Everything that can be wiped goes, by the button of the phone itself; it stands below the last note."""
    for _ in range(6):
        for w in ('Clear all', 'CLEAR ALL', 'Clear all notifications.'):
            if find(w, exact=True): tap(w, exact=True); time.sleep(2); sh('cmd statusbar collapse'); return
        w, h = map(int, re.search(r'(\d+)x(\d+)', sh('wm size')).groups()); sh(f'input swipe {w//2} {h*3//5} {w//2} {h//5} 300'); time.sleep(1)
    print('   nothing to clear:', words()[:20]); sh('cmd statusbar collapse')
def ask(minutes, words_='The train goes at seven', kind=None):
    """B asks A for a time some minutes from now, and A says yes. Gives the moment."""
    sh('settings put system time_12_24 24'); page(B, 'Local User'); tap('Wake them up'); time.sleep(1.5); shot('waking-1-new')
    due = (now() // 60 + minutes) * 60; want = clock(due).split(':'); tap('Time', exact=True); time.sleep(1.2); tap('Type it', exact=True); time.sleep(1)
    for k, x in enumerate(want): # the first field is the hour, the second the minute
        n = sorted((n for n in nodes() if 'EditText' in (n[4] or '')), key=lambda n: n[3][0])[k][3]; sh(f'input tap {(n[0]+n[2])//2} {(n[1]+n[3])//2}'); time.sleep(.4); sh('input keyevent 123 67 67'); sh(f'input text {x}'); time.sleep(.5)
    hide(); tap(f'Choose {want[0]}:{want[1]}'); time.sleep(1)
    if kind: tap(kind, exact=True)
    e2e.down('A few words'); write('A few words', words_); hide(); shot('waking-2-filled'); print('asked for', want, 'day:', [w for w in words() if 'oday' in w or 'omorrow' in w]); tap('Ask Local User'); time.sleep(2)
    home(A); tap('Contact', exact=True); see('wakes you', 60); time.sleep(1); shot('waking-3-asked'); latest(); see('Yes, wake me'); shot('waking-4-agree'); tap('Yes, wake me'); see('Do not wake me', 20); time.sleep(1); shot('waking-5-agreed')
    print('what A says:', words()[-14:]); assert due - now() > 15, 'it took too long: the minute is over'
    return due
def asleep_until(due):
    """The screen is off, the app ended, the phone in deep sleep."""
    sh('input keyevent 3'); time.sleep(1); sh(f'am kill {A}'); sh('input keyevent 223'); time.sleep(1); sh('dumpsys battery unplug; dumpsys deviceidle force-idle', ok=False)
    print('A is', pid(A) or 'ended', '|', [l.strip()[:120] for l in sh('dumpsys alarm', ok=False).splitlines() if 'WAKE_RING' in l][:2]); time.sleep(max(0, due - now() - 1))
def sounds():
    """The alarm sounds that Android plays now. Android 8.0 writes numbers in the place of the names: 4 an alarm, 1 speech."""
    out = sh('dumpsys audio', ok=False).replace('usage=4 ', 'usage=USAGE_ALARM ').replace('content=1 ', 'content=CONTENT_TYPE_SPEECH ')
    return [l.strip()[:400] for l in out.splitlines() if 'USAGE_ALARM' in l and 'state:started' in l]
def voices():
    """What Android's speaking service has by now: after the evening before it had time to fetch a voice."""
    print('voices on the phone:', sh('ls /data/data/com.google.android.tts/files /data/data/com.google.android.tts/app_voices_v1 2>/dev/null | head -20', ok=False).split())
def speaks():
    """Does the phone say it aloud? A phone without a voice of its own stays silent, and then the log has to say so."""
    end = time.time() + 20
    while time.time() < end:
        x = [l for l in sounds() if 'CONTENT_TYPE_SPEECH' in l]
        if x: print('it speaks:', x[0]); return
        time.sleep(0.4)
    voices(); print('it does not speak. Engines:', sh("cmd package query-services -a android.intent.action.TTS_SERVICE | grep -E 'packageName|name=' | head -6", ok=False))
    print('\n'.join('   < ' + l[:240] for l in sh('logcat -d -v time', ok=False).splitlines() if re.search(r'TextToSpeech|[Tt]ts|Mouth', l))[-4000:])
def rung(due, title='wakes you'):
    time.sleep(max(0, due - now() - 1))
    until('it rings', lambda: title in notes(A), 40); late = now() - due; print(f'rings {late} s after its minute'); assert -2 <= late <= 25, late
    until('the page stands there', lambda: 'MorningActivity' in sh('dumpsys activity activities | grep -E "ResumedActivity|topResumed"', ok=False), 20)
    assert 'mWakefulness=Awake' in sh('dumpsys power', ok=False), 'it rings, and the screen stays dark'
    time.sleep(2); x = sounds(); print('sound:', x[:2])
    if not x: print(sh("dumpsys audio | grep -E 'ID:|AudioPlaybackConfiguration|USAGE_' | head -30", ok=False)); print(sh("dumpsys media.audio_flinger | grep -iE 'Output thread|Standby|tracks|active|^ +[0-9]+ ' | head -60", ok=False)[:5000])
    if not x: print('\n'.join('   < ' + l.strip()[:220] for l in sh('dumpsys audio', ok=False).splitlines() if 'piid' in l or 'player' in l.lower())[-5000:]); print('\n'.join('   < ' + l[:220] for l in sh('logcat -d -v time', ok=False).splitlines() if re.search(r'AudioTrack|AudioFlinger|APM|bells|MorningS', l))[-5000:]); print(sh('dumpsys audio | grep -A8 STREAM_ALARM', ok=False)[:700])
    assert x, 'the page stands there, and nothing sounds'
def awake():
    sh('dumpsys deviceidle unforce; dumpsys battery reset', ok=False)

def asked():
    """No from the one who sleeps: nothing is set. Then the plan is taken back."""
    ask(30); tap('Do not wake me'); see('You said no', 20); assert 'WAKE_RING' not in sh('dumpsys alarm | grep -A3 ' + A + '/', ok=False), 'an alarm stands although A said no'
    home(B); tap('Local User', exact=True); see('does not want this', 60); shot('waking-6-refused'); tap('You wake'); e2e.down('Take it back'); tap('Take it back'); see('Take this wake-up back?', 10); shot('waking-6-back'); time.sleep(1); tap('Take it back'); time.sleep(2); home(A); tap('Contact', exact=True); see('Taken back', 60)

def rings():
    due = ask(4); asleep_until(due)
    try: rung(due); time.sleep(2); shot('waking-7-rings'); see('Contact wakes you', 10); see('The train goes at seven', 5)
    finally: awake()
    tap('I am coming', exact=True); see('Are you awake?', 15); shot('waking-8-awake'); speaks(); until('it is quiet', lambda: not sounds(), 40)
    tap('5 minutes', exact=True); time.sleep(3); home(B); tap('Local User', exact=True); see('sleeps on until', 60); shot('waking-9-later'); again = [l for l in sh('dumpsys alarm', ok=False).splitlines() if 'WAKE_RING' in l]; print('set again:', again[:1])
    time.sleep(1); at = now(); sh('input keyevent 3'); until('it rings again', lambda: 'wakes you' in notes(A), 330); print('again after', now() - at, 's'); front(A) if not find('I am coming', exact=True) else None
    if not find('I am coming', exact=True): sh('cmd statusbar expand-notifications'); time.sleep(1.5); shot('waking-10-note'); tap('wakes you')
    tap('I am coming', exact=True); tap('I am awake', 15, exact=True); see('Are you standing up?', 15); time.sleep(3); shot('waking-11-standing'); tap('Still lying down'); time.sleep(3); x = sounds(); print('the tune:', x[:1]); assert x; shot('waking-11-lying'); tap('I am up', exact=True); time.sleep(1); until('the tune ends', lambda: not sounds(), 12); see('Drink some water', 5); time.sleep(3); shot('waking-11-morning'); tap('Drink some water'); time.sleep(1); shot('waking-12-list'); e2e.down('Start the day'); tap('Start the day')
    home(B); tap('Local User', exact=True); see('was awake', 60); shot('waking-13-told'); sh('cmd statusbar expand-notifications'); time.sleep(1.5); shot('waking-14-news'); sh('cmd statusbar collapse')

def unheard():
    """Nobody answers: three rounds, then B is told."""
    due = ask(4, 'Nobody hears this'); asleep_until(due)
    try:
        for n in range(3):
            rung(due + 180 * n); time.sleep(2)
            if n: see(f'Round {n + 1} of 3', 10)
            shot(f'waking-20-round{n + 1}'); time.sleep(75)
    finally: awake()
    until('B hears it', lambda: 'did not answer the wake-up' in notes(B), 180); shot('waking-21-missed')

def speech():
    """The answer by speaking: the pack comes, every byte is judged, and the engine runs on this processor. The emulator is deaf: what it hears is silence."""
    sh(f'pm grant {A} android.permission.RECORD_AUDIO', ok=False);
    home(A); tap('You', exact=True); time.sleep(1); tap('Note to self'); time.sleep(1.2); tap('More', exact=True); time.sleep(.8); tap('Wake me up'); time.sleep(1.5); e2e.down('Answer by speaking'); tap('Answer by speaking'); time.sleep(1.5)
    e2e.down('Tamil', exact=True); tap('Tamil', exact=True); time.sleep(1); e2e.down('Get what it needs for Tamil'); shot('waking-30-speech'); tap('Get what it needs for Tamil'); tap('Download', exact=True); see('It understands Tamil', 240); shot('waking-31-here')
    e2e.down('Try it', exact=True); tap('Try it', exact=True); time.sleep(2); shot('waking-32-listens'); see('Touch to speak once more', 30); assert not find('cannot listen'), words(); shot('waking-33-silence')

def restart():
    """The phone restarts at night and stands before its lock: the chats cannot be read, and it rings all the same."""
    due = ask(6, 'After the restart'); sh('locksettings set-pin 1357')
    try:
        sh('reboot', ok=False); time.sleep(20); end = time.time() + 300
        while time.time() < end and sh('getprop sys.boot_completed', ok=False, t=15) != '1': time.sleep(3)
        print('started', due - now(), 's before the time; unlocked:', sh('am get-started-user-state 0', ok=False).strip()); assert 'LOCKED' in sh('am get-started-user-state 0', ok=False).upper()
        print('alarms after the start:', [l.strip()[:150] for l in sh('dumpsys alarm', ok=False).splitlines() if 'WAKE_RING' in l][:3], '| what was sent:', [l.strip()[:200] for l in sh('dumpsys activity broadcasts history', ok=False).splitlines() if 'LOCKED_BOOT' in l][:3])
        due = max(due, now()); time.sleep(max(0, due - now())); until('it rings before the lock', lambda: 'Wake-up' in notes(A), 60); print('rings', now() - due, 's after its minute, before the first unlocking'); time.sleep(2); x = sounds(); print('sound:', x[:2]); assert x, 'it says so before the lock, and nothing sounds'; sh('input keyevent 224'); time.sleep(2); shot('waking-40-locked')
        assert 'Contact wakes' not in notes(A) and 'After the restart' not in notes(A), 'a name is told before the phone is unlocked'
        n = find('I am awake'); print('the button is there:', bool(n))
        if n: tap('I am awake')
        time.sleep(3); shot('waking-41-said'); sh('input keyevent 82'); time.sleep(1.5); sh('input text 1357; input keyevent 66'); time.sleep(12); print('unlocked:', sh('am get-started-user-state 0', ok=False).strip()); shot('waking-42-unlocked')
    finally: sh('locksettings clear --old 1357', ok=False)
    if n: assert 'MorningActivity' not in sh('dumpsys activity activities | grep ResumedActivity', ok=False), 'it rings again although A said to be awake'
    home(B); tap('Local User', exact=True); see('was awake' if n else 'It rings now', 200); shot('waking-43-told'); sh(f'am force-stop {A}') # it would go on ringing over everything that follows
