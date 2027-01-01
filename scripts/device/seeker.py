"""A person looking for things: only what stands on the screen is read (words and descriptions), the most promising word is touched,
the page is scrolled, and back is taken when nothing fits. STEPS="e2e:connect seeker:worlds1" python run.py; after e2e:connect.
Every look is written down (aim, taps, scrolls, ways back, seconds) and pictured. Nothing is asserted: a thing not found is a result."""
import re, time
import xml.etree.ElementTree as E
import emu, e2e
from emu import sh, adb, see, tap, shot, words, find, nodes, back, write
from e2e import A, B, home, hide

SEEN = set()

# ---------------------------------------------------------------- what a screen reader would meet
def labels(tag):
    """Things that can be touched but say nothing, and touch places under 48 dp. Each is written once."""
    x = emu.dump(); i, j = x.find('<?xml'), x.rfind('</hierarchy>')
    if i < 0 or j < 0: return
    dpi = int(re.findall(r'\d+', sh('wm density'))[-1]); least = int(48 * dpi / 160) - 2
    for n in E.fromstring(x[i:j + 12]).iter('node'):
        if n.get('clickable') != 'true' and n.get('long-clickable') != 'true': continue
        if n.get('package') != A: continue
        b = list(map(int, re.findall(r'\d+', n.get('bounds')))); w, h = b[2] - b[0], b[3] - b[1]
        said = [m.get('text') or m.get('content-desc') for m in n.iter('node') if m.get('text') or m.get('content-desc')]
        kind = ('silent' if not said else '') + (' small' if min(w, h) < least else '')
        if not kind: continue
        key = (kind, (said or [''])[0][:30], w, h)
        if key in SEEN: continue
        SEEN.add(key); print(f'   LABEL {kind} {w}x{h}px at {b} on "{tag}": {said[:2]}', flush=True)

def page():
    return [n for n in nodes() if n[0] and n[3][3] > n[3][1] and n[3][2] > n[3][0] and n[6] != 'com.android.systemui']
def touch(n):
    b = n[3]; sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1.3)
def sign(p): return '|'.join(x[0] for x in p)[:600]
def hit(p, wants, tried):
    """The first wanted word that stands on the screen. "=x": the whole word must be x."""
    for w in wants:
        exact = w.startswith('='); t = w.lstrip('=').lower()
        for n in p:
            s = n[0].lower()
            if (s == t if exact else re.search(r'(?<![a-z])' + re.escape(t), s)) and (n[0], n[3][1] // 40) not in tried: return n, w
    return None, None
def scroll(up=False):
    if up: emu.swipe(540, 800, 540, 1750, 300)
    else: emu.swipe(540, 1750, 540, 800, 300)
    time.sleep(1.1)

def seek(name, goal, strong, weak=(), start=None, most=9):
    """[goal]: words of which one shows that the thing is there. [strong]: words the person would touch at once. [weak]: where they would
    look when nothing strong is on the page or further down."""
    t = time.time(); taps = scrolls = backs = 0; path = []; tried = set(); found = False; k = 0
    try:
        home(A)
        if start: start()
        while taps < most and time.time() - t < 150:
            p = page(); shot(f'p-{name}-{k:02d}'); labels(name); k += 1
            whole = ' | '.join(x[0] for x in p).lower()
            if any(g.lower() in whole for g in goal) and (taps > 0 or start): found = True; break
            mine = tried.copy() if False else {(a, b) for (s, a, b) in tried if s == sign(p)[:120]}
            n, w = hit(p, strong, mine); moved = 0
            here = sign(p)
            if not n: # a person looks further down before settling for a weaker word
                last = here
                while moved < 6:
                    scroll(); moved += 1; scrolls += 1; q = page()
                    if sign(q) == last: break
                    last = sign(q)
                    if any(g.lower() in ' | '.join(x[0] for x in q).lower() for g in goal): p = q; found = True; shot(f'p-{name}-{k:02d}'); k += 1; break
                    n, w = hit(q, strong, {(a, b) for (s, a, b) in tried if s == sign(q)[:120]})
                    if n: p = q; shot(f'p-{name}-{k:02d}'); k += 1; break
                if found: break
                if not n:
                    for _ in range(moved): scroll(True)
                    p = page(); n, w = hit(p, weak, {(a, b) for (s, a, b) in tried if s == sign(p)[:120]})
            if n:
                tried.add((sign(p)[:120], n[0], n[3][1] // 40)); path.append(n[0][:28]); taps += 1; touch(n)
                if sign(page()) == sign(p): path[-1] += ' (nothing happened)'
            else:
                if backs >= 3 or not find('Back', exact=True) and not find('Close'): break
                back(); time.sleep(1); backs += 1; path.append('<back')
    except BaseException as x:
        print('   the script stumbled:', repr(x)[:200], flush=True); shot(f'p-{name}-stumble')
    last = [x[0] for x in page()][:25]; shot(f'p-{name}-end')
    print(f'RESULT {name} | found={found} | taps={taps} scrolls={scrolls} backs={backs} | {round(time.time()-t)}s | {" > ".join(path)}', flush=True)
    if not found: print('   ends at:', last, flush=True)
    for _ in range(6):
        if find('Assistant', exact=True) and not find('Back', exact=True): break
        back()

def chat(): tap('Contact', exact=True); time.sleep(2)

# ---------------------------------------------------------------- the four worlds, from every place
WORLDS = {'garden': (['Day 1', 'Meadow', 'Begin', 'Ten days', 'Rain'], ['small garden', 'garden']),
          'gravity': (['Skies and tasks', 'Stop the time'], ['gravity']),
          'shapes': (['Rings', 'Hills', 'Sparks'], ['shapes of sound', 'shapes']),
          'atlas': (['The next moment', 'Side by side'], ['atlas of history', 'atlas', 'history'])}
def worlds_from(place, start, extra_strong=()):
    for k, (goal, strong) in WORLDS.items():
        seek(f'{k}-from-{place}', goal, strong + ['worlds'] + list(extra_strong), ['=Play', 'explore', 'games', 'more', 'what is new', 'about', 'settings', 'you'], start)
def worlds1(): worlds_from('chats', None)
def worlds2():
    def prof(): tap('You', exact=True); time.sleep(1.5)
    def sett(): e2e.myself(A); e2e.down('Settings'); e2e.still('Settings'); tap('Settings', exact=True); time.sleep(1.5)
    worlds_from('profile', prof); worlds_from('settings', sett)
def worlds3():
    def play(): tap('Play', exact=True); time.sleep(2)
    worlds_from('play', play); worlds_from('chat', chat, ('attach', 'game'))
def words_in_search():
    """Somebody types the name of a thing into the only search there is."""
    for w in ('garden', 'gravity', 'dark', 'lock', 'backup', 'sticker'):
        home(A); tap('Search', exact=True); time.sleep(1); write('Search chats and messages', w); hide(); time.sleep(2); shot(f'p-search-{w}'); print(f'SEARCH {w}:', words()[:14], flush=True); back()

# ---------------------------------------------------------------- other aims, all from the list of chats
def privacy():
    seek('applock', ['Lock after', 'Lock the app', 'App lock'], ['app lock', 'lock the app', 'privacy', 'security'], ['=You', 'settings', 'lock'])
    seek('hidechat', ['Lock this chat', 'Hide behind the lock'], ['hidden', 'hide', 'lock this chat', 'lock chat'], ['=Contact', 'chat details', 'more', 'privacy', 'settings', '=You'])
    seek('vault', ['Choose a PIN', 'Enter your PIN', 'PIN'], ['vault'], ['privacy', 'settings', '=You'])
    seek('disappear', ['1 hour', '30 days'], ['disappearing', 'timer'], ['=Contact', 'chat details', 'privacy', 'chats', 'settings', '=You'])
    seek('block', ['Block Contact?', 'Messages and calls from them'], ['block'], ['=Contact', 'chat details', 'more', 'privacy', 'settings', '=You'])
    seek('devices', ['Link a', 'second phone', 'Add a device', 'This phone'], ['devices', 'linked', 'another phone', 'new phone'], ['settings', '=You'])
    seek('backup', ['recovery', 'Blomp', 'Google Drive'], ['backup', 'back up', 'new phone', 'copy'], ['settings', '=You'])
    seek('lastseen', ['My contacts', 'Nobody', 'Never for', 'Always for'], ['last seen', 'online', 'privacy'], ['settings', '=You'])
def worker():
    seek('search-message', ['Search on this phone', 'Search chats and messages'], ['search', 'find'], [])
    seek('later', ['It goes out', 'Send later', 'Pick a time', 'Tomorrow'], ['send later', 'schedule', 'later'], ['=Contact', 'more', 'settings', '=You'])
    seek('folder', ['New folder'], ['folder'], ['more', 'settings', '=You'])
    seek('mute', ['For 8 hours', 'Until I turn it back on'], ['mute', 'silence'], ['=Contact', 'more', 'chat details'])
    seek('files', ['Documents', 'Nothing yet'], ['files', 'documents', 'media', 'photos'], ['=Contact', 'more', 'chat details', 'settings'])
    seek('record-call', ['Record calls', 'what to record', 'Recordings', 'Record every'], ['record'], ['=Calls', 'settings', '=You'])
    seek('notes-self', ['Only on your devices'], ['note to self', 'notes to self', 'my notes', 'note'], ['new chat', '=You'])
    seek('lists', ['New list', 'No lists'], ['list', 'to-do', 'shopping'], ['=Contact', 'attach', 'more', '=You'])
    seek('reminders', ['New reminder', 'No reminders', 'Remind me'], ['reminder', 'remind'], ['=You', 'settings', 'more'])
    seek('starred', ['No starred', 'Starred messages'], ['starred', 'star', 'saved'], ['=You', 'settings'])
def parent():
    seek('wake', ['May I wake', 'wake you', 'Bells', 'Ask them', 'Once'], ['wake', 'alarm'], ['=Contact', 'more', 'settings', '=You'])
    seek('greeting', ['Good morning', 'sunrise'], ['good morning', 'greeting', 'between you two'], ['=Contact', 'more', 'settings', '=You'])
    seek('countdown', ['A new countdown', 'Go on to the knots'], ['countdown', 'count down', 'birthday', 'event'], ['=Contact', 'attach', 'more', '=You'])
    seek('location', ['Send where I am', 'Share live', 'Where you are', 'Search for a place'], ['location', 'where i am', 'share location'], ['=Contact', 'attach', 'more'])
    seek('steps', ['steps', 'Your walk is', 'Count my steps', 'Turn it on'], ['walk', 'steps', 'health'], ['=You', 'settings', 'more'])
    seek('sos', ['Choose up to', 'Choose people', 'does not replace'], ['sos', 'emergency', 'help', 'safety'], ['=You', 'settings', 'privacy', 'calls'])
def teen():
    seek('stickers', ['More packs', 'Favourites', 'Search stickers'], ['sticker'], ['=Contact', 'attach', 'emoji'])
    seek('status', ['Words', 'Who sees my status'], ['my status', '=Status', 'story'], ['=You', 'settings'])
    seek('game-friend', ['Play together', 'Against', 'Invite', 'Who plays'], ['=Play', 'game'], ['=Contact', 'attach', 'more'])
    seek('themes', ['Follow the phone', 'Wallpaper', 'Black, saves'], ['theme', 'look', 'dark', 'appearance', 'wallpaper', 'colour'], ['=You', 'settings'])
    seek('textsize', ['Text size in this app'], ['text size', 'font', 'large', 'look', 'accessibility'], ['=You', 'settings'])
    seek('voice-to-text', ['Show voice messages as text', 'Writes down what'], ['as text', 'transcri', 'caption', 'voice'], ['=You', 'settings', 'assistant', 'look', 'chats'])
    seek('ask-voice', ['Turn it on', 'Ask your chats'], ['=Assistant', 'ask', 'speak'], ['settings'])
    seek('invite-daughter', ['Copy', 'Share', 'Scan a code'], ['invite', 'add a person', 'add contact', 'bring somebody'], ['new chat', '=You', 'calls'])
    seek('language', ['தமிழ்', 'Tanglish', 'Hindi'], ['language', 'tamil'], ['settings', '=You', 'assistant'])
def group():
    seek('newgroup', ['Name of the group', 'Group name', 'Choose people'], ['new group', 'group'], ['new chat', '=You'])
    # a group with the one person there is, then everything a member looks for
    try:
        home(A); tap('Groups', exact=True); time.sleep(1); tap('New group'); time.sleep(1.5); shot('p-grp-0'); tap('Contact', exact=True); time.sleep(.8)
        for w in ('Next', 'Done', 'Create', 'Continue'):
            if emu.tapif(w, exact=True): break
        time.sleep(1.5); shot('p-grp-1'); labels('new group')
        if find('Group name') or find('Name'): write('name', 'Family'); hide()
        shot('p-grp-2')
        for w in ('Create', 'Done', 'Save', 'Next'):
            if emu.tapif(w, exact=True): break
        time.sleep(3); shot('p-grp-3'); print('in the group:', words()[:30])
    except BaseException as x: print('   the script stumbled:', repr(x)[:200]); shot('p-grp-stumble')
    def g(): tap('Family'); time.sleep(2)
    seek('grp-poll', ['Several choices', 'Question'], ['poll', 'vote'], ['attach', 'more'], g)
    seek('grp-role', ['Make admin', 'Remove from', 'Only admins'], ['admin', 'role', 'member', '=Contact'], ['family', 'chat details', 'more'], g)
    seek('grp-call', ['Calling', 'Ringing', 'Use the microphone', 'Record audio', 'allow'], ['voice call', 'group call', 'call'], ['more'], g)
    seek('grp-leave', ['Leave the group?', 'Leave'], ['leave', 'exit'], ['family', 'chat details', 'more'], g)

# ---------------------------------------------------------------- mistakes
def oops():
    home(A); emu.tapif('All', exact=True); chat(); write('Message', 'this was for someone else'); tap('Send', exact=True); time.sleep(3); hide(); shot('p-oops-1-sent'); print('after sending:', words()[-14:])
    n = find('this was for someone else'); b = n[3]; x, y = (b[0]+b[2])//2, (b[1]+b[3])//2; sh(f'input swipe {x} {y} {x} {y} 900'); time.sleep(1.5); shot('p-oops-2-menu'); labels('message menu'); print('menu:', words())
    if emu.tapif('Delete', exact=True):
        time.sleep(1); shot('p-oops-3-delete'); print(words()[-10:])
        if emu.tapif('Delete for me'): time.sleep(1.5); shot('p-oops-4-deleted'); print('after delete:', words()[-14:])
    adb('shell', 'cmd', 'connectivity', 'airplane-mode', 'enable', ok=False); time.sleep(12); home(A); shot('p-oops-5-nonet-list'); print('no network:', words()[:14])
    chat(); write('Message', 'are you there'); tap('Send', exact=True); time.sleep(3); hide(); shot('p-oops-6-nonet-chat'); print(words()[-14:])
    emu.tapif('Voice call', exact=True); time.sleep(3); shot('p-oops-7-nonet-call'); print('calling without network:', words()[:16])
    for w in ('End', 'Cancel', 'Close', 'Not now'): emu.tapif(w, exact=True)
    adb('shell', 'cmd', 'connectivity', 'airplane-mode', 'disable', ok=False); time.sleep(10)
    sh(f'pm revoke {A} android.permission.RECORD_AUDIO', ok=False); sh(f'pm revoke {A} android.permission.CAMERA', ok=False); time.sleep(3); home(A); chat()
    r = find('Record a voice message');
    if r: touch(r); time.sleep(1.5); shot('p-oops-8-mic'); print('mic asked:', words()[-12:])
    for w in ('Continue', 'Allow', 'Use the microphone'):
        if emu.tapif(w, exact=True): break
    time.sleep(2); shot('p-oops-9-android');
    for w in ('Don’t allow', "Don't allow", 'Deny'):
        if emu.tapif(w): break
    time.sleep(2); shot('p-oops-10-refused'); print('after refusing:', words()[-12:])

# ---------------------------------------------------------------- sixty years old, large letters
def old():
    """A fresh app with the largest letters: the whole first start, then the first things to do. Play with -f size=720x1280/320."""
    e2e.home(B); time.sleep(1)
    try: e2e.wipe(B)
    except BaseException as x: print('   could not wipe first:', repr(x)[:200])
    sh('settings put system font_scale 2.0'); sh(f'pm clear {B}'); e2e.front(B); see('Begin', 90); time.sleep(3)
    try: old_(B)
    finally: sh('settings put system font_scale 1.0')
def old_(B):
    def s(name):
        time.sleep(1.5); shot('p-old-' + name); labels('old ' + name); print(f'OLD {name}:', words()[:30], flush=True)
    s('01-welcome'); tap('Begin'); see('Make your mark'); s('02-mark')
    try:
        e2e.mark(0); s('03-drawn')
        if find('Done', exact=True): e2e.mark(0); tap('Done', exact=True); see('Your name')
        write('Your name', 'Guest'); hide(); s('04-name'); tap('Continue'); see('Let it reach you', 60); s('05-permission')
        e2e.permissions('p-old-'); time.sleep(3); s('06-home')
        tap('Invite someone'); time.sleep(4); s('07-invite'); back(); s('08-home-again')
        if emu.tapif('New chat', exact=True): s('09-new'); back()
        tap('Calls', exact=True); s('10-calls'); tap('Chats', exact=True); tap('You', exact=True); s('11-you')
        for i in range(4): scroll(); s(f'12-you-{i}')
    except BaseException as x:
        print('   the script stumbled:', repr(x)[:300]); shot('p-old-stumble'); print(words())
def oldchat():
    """The chat with the daughter, in the same large letters. After e2e:connect."""
    def s(name):
        time.sleep(1.5); shot('p-old-' + name); labels('old ' + name); print(f'OLD {name}:', words()[:30], flush=True)
    sh('settings put system font_scale 2.0')
    try:
        home(A); s('20-list'); chat(); s('21-chat'); emu.tapif('Attach', exact=True); s('22-attach'); back(); emu.tapif('More', exact=True); s('23-menu'); back()
        home(A); tap('Play', exact=True); s('24-play'); tap('Calls', exact=True); s('25-calls'); tap('Chats', exact=True); tap('You', exact=True); s('26-you')
    finally: sh('settings put system font_scale 1.0')

# ---------------------------------------------------------------- lying down and wide
def wide():
    def s(name): time.sleep(1.5); shot('p-wide-' + name); labels('wide ' + name); print(f'WIDE {name}:', words()[:24], flush=True)
    def round_(tag):
        home(A); s(tag + '-1-list'); chat(); s(tag + '-2-chat'); emu.tapif('Attach', exact=True); s(tag + '-3-attach'); back(); emu.tapif('More', exact=True); s(tag + '-4-menu'); back(); home(A)
        tap('Play', exact=True); s(tag + '-5-play'); tap('Calls', exact=True); s(tag + '-6-calls'); tap('Chats', exact=True)
        if emu.tapif('You', exact=True): s(tag + '-7-you'); back()
    sh('settings put system accelerometer_rotation 0'); sh('wm set-user-rotation lock 1'); sh('settings put system user_rotation 1'); time.sleep(3); round_('land')
    sh('wm set-user-rotation lock 0'); sh('settings put system user_rotation 0'); sh('wm size 1600x2560; wm density 320'); time.sleep(5); round_('tab')
    sh('wm set-user-rotation lock 1'); sh('settings put system user_rotation 1'); time.sleep(4); round_('tabland'); sh('wm set-user-rotation lock 0'); sh('settings put system user_rotation 0; wm size reset; wm density reset')

# ---------------------------------------------------------------- pages that the album may leave out
def tour():
    def s(name): time.sleep(1.5); shot('p-tour-' + name); labels('tour ' + name); print(f'TOUR {name}:', words()[:40], flush=True)
    def down_all(tag, most=7):
        s(tag + '-0'); last = sign(page())
        for i in range(1, most):
            scroll()
            if sign(page()) == last: break
            last = sign(page()); s(f'{tag}-{i}')
    home(A); s('chats'); tap('You', exact=True); down_all('you')
    e2e.myself(A); e2e.down('Settings'); e2e.still('Settings'); tap('Settings', exact=True); time.sleep(1.5); down_all('settings')
    home(A); tap('Play', exact=True); down_all('play')
    e2e.down('Worlds'); tap('Worlds', exact=True); down_all('worlds')
    for name in ('about', 'look', 'chats', 'privacy'):
        row = {'about': 'About', 'look': 'Text size and look', 'chats': 'Chats', 'privacy': 'Privacy'}[name]
        try: e2e.section(A, row); down_all(name, 6)
        except BaseException as x: print('   stumbled:', repr(x)[:200])
    home(A); tap('Assistant', exact=True); s('assistant')
    home(A); chat(); s('chat'); tap('More', exact=True); s('chat-menu'); tap('Lists, notes and reminders'); s('chat-together'); back()
    tap('More', exact=True); tap('Between you two'); down_all('between', 4); back()
    tap('Attach', exact=True); s('chat-attach'); tap('Game', exact=True); s('chat-attach-game'); back(); back()
    home(A); chat(); tap('Chat details'); down_all('details')
