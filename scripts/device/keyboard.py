"""The real keyboard on every page that has a field: the field is in sight above it, and where the field stands at the bottom no empty strip lies between the two.
STEPS="e2e:connect keyboard:talks,pages,sheets" python run.py. Each page leaves a picture (keys-*.png); a step ends red when one of its pages is wrong."""
import re, struct, time
import album, e2e, emu, games
from album import attach, chat, press, push, tab, you
from e2e import A, down, home, maybe
from emu import adb, find, nodes, see, sh, shot, tap

NEAR = 40 # dp: the frame of the field, its own distance to the edge and nothing else
SHADE = 4 # dp: the keyboard throws a soft shadow of this height on the page above it

def edge():
    """Where the keyboard begins, in pixels from the top; None while there is none."""
    for l in sh('dumpsys window', ok=False).splitlines():
        m = re.search(r'(?:type=ime|ITYPE_IME)\b.*?frame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\].*?visible=true', l)
        if m and int(m[4]) > int(m[2]) > 0: return int(m[2])
    return None

def colours(x, top, end):
    """The colours of one column of the real picture between two heights, each with the height where it begins."""
    raw = adb('exec-out', 'screencap', raw=True); w, h = struct.unpack('<II', raw[:8]); start = len(raw) - w * h * 4; out = []
    for y in range(max(top, 0), min(end, h)):
        i = start + (y * w + x) * 4; c = tuple(raw[i:i + 3])
        if not out or max(abs(a - b) for a, b in zip(c, out[-1][1])) > 6: out.append((y, c))
    return out

def fields(): return [n for n in nodes() if 'EditText' in (n[4] or '')]

def hold(name, low, most=4):
    """Touches the fields of the page that is open, one after the other. [low]: the last one is docked at the bottom."""
    dp = int(re.findall(r'\d+', sh('wm density'))[-1]) / 160; bad = []
    see_field = time.time() + 12
    while not fields() and time.time() < see_field: time.sleep(.5)
    n = len(fields())
    if not n: shot(f'keys-{name}-none'); return [f'{name}: no field. There is: {emu.words()[:12]}']
    for i in range(min(n, most)):
        e2e.hide(); time.sleep(.6); f = fields()
        if i >= len(f): break
        album.at(f[i]); time.sleep(1.2); top = edge()
        if top is None: time.sleep(2); top = edge()
        if top is None: bad.append(f'{name}: no keyboard came for field {i + 1}'); continue
        shot(f'keys-{name}' + (f'-{i + 1}' if i else ''))
        # The one that is being written in. Not by its number: the page moves up under the keyboard, and the first fields are out of sight then.
        now = [x for x in fields() if x[7]]
        if not now: bad.append(f'{name}: field {i + 1} is out of sight over the keyboard'); continue
        b = now[0][3]; gap = (top - b[3]) / dp
        print(f'   {name} {i + 1}: field {b[1]} to {b[3]}, keyboard from {top}, {gap:.0f} dp between', flush=True)
        if b[3] > top + 1 or b[3] - b[1] < 16 * dp: bad.append(f'{name}: the keyboard covers field {i + 1} ({b[1]} to {b[3]}, keyboard from {top})')
        elif low and i == n - 1:
            if gap > NEAR: bad.append(f'{name}: {gap:.0f} dp are empty between the field and the keyboard')
            strip = colours(3, b[3] - 4, top - round(SHADE * dp)) # at the left edge: from the field down to the keyboard it is all one page
            if len(strip) > 1: bad.append(f'{name}: a strip of another colour lies between the field and the keyboard: {strip[:4]}')
    e2e.hide()
    return bad

def under(what, name):
    """What stands lowest on the page ([what]) lies right over the real keyboard: not behind it, and no empty strip between the two."""
    dp = int(re.findall(r'\d+', sh('wm density'))[-1]) / 160; top = edge(); b = see(what)[3]
    assert top, f'{name}: no keyboard'
    gap = (top - b[3]) / dp; print(f'   {name}: {what} ends at {b[3]}, keyboard from {top}, {gap:.0f} dp between', flush=True)
    assert -1 <= gap <= NEAR, f'{name}: {gap:.0f} dp between {what} and the keyboard'

def visit(pages):
    bad = []
    sh('settings put global heads_up_notifications_enabled 0') # both apps are on this one phone: the other's news would drop down over the buttons
    try:
        for name, low, go in pages:
            try: go(); bad += hold(name, low)
            except BaseException as x: bad.append(f'{name}: not reached, {str(x)[:300]}'); album.reset()
    finally: sh('settings put global heads_up_notifications_enabled 1', ok=False)
    assert not bad, '\n' + '\n'.join(bad)

def _more(what): tap('More', exact=True); time.sleep(.8); press(what); time.sleep(1)
def _new(what=None):
    home(A); tap('New chat'); time.sleep(1.2)
    if what: tap(what, exact=True); time.sleep(1.5)
def _assistant(): home(A); tab('Assistant'); maybe('Turn it on', 3); maybe('Not now', 2); time.sleep(1)
def _find(): home(A); tap('Search', exact=True); time.sleep(1)
def _in_chat(): chat(); _more('Search in this chat')
def _photo(): push('dusk'); attach('Gallery'); album.chosen(); see('Add words', 25)
def _list(): attach('List'); emu.write('Name', 'Things to bring'); e2e.hide(); press('Create'); time.sleep(2.5)
def _alias(): chat(); tap('Contact', exact=True); time.sleep(1.5); press('Your name for them'); time.sleep(1)
def _status(): home(A); tab('Status'); press('Words'); time.sleep(1.5)

def _table_chat():
    games.play(A); games.down('Hushword', exact=True); press('Hushword', exact=False); time.sleep(1.5); down('Contact', exact=True); press('Contact', exact=True); time.sleep(2.5) # on the smallest phone the people lie below the edge
    maybe('Open chat', 2) or (tap('More', exact=True), tap('Open chat', exact=True)); time.sleep(1.5)

def talks():
    """Where a line for writing stands at the bottom."""
    visit([('assistant', True, _assistant), ('talk', True, chat), ('photo', True, _photo), ('list', True, _list), ('table-chat', True, _table_chat)])

def pages():
    visit([('search', False, _find), ('search-in-chat', False, _in_chat), ('new-chat', False, lambda: _new('New chat')), ('new-group', False, lambda: _new('New group')), ('profile', False, lambda: you('Edit profile')),
           ('status', False, _status), ('event', False, lambda: attach('Event'))])

def sheets():
    """A sheet is a window of its own, and makes its own room for the keyboard."""
    def folder(): home(A); press('Folder', exact=False); time.sleep(1)
    def named(): attach('List'); time.sleep(.5)
    visit([('poll', False, lambda: attach('Poll')), ('list-name', False, named), ('folder', False, folder), ('their-name', False, _alias)])
