"""The copy at a place of the person's own that speaks WebDAV, on the installed app: STEPS="e2e:connect,talk cloud:there,again".
The place is a real Apache on this computer, reached over https. Its certificate is made here and lives as long as this visit: the virtual phone is
told to trust it, the app is not changed and knows nothing of it. Before that the app has to refuse the place. The password is made here, too, and
is not written down anywhere."""
import base64, hashlib, os, secrets, shutil, socket, subprocess, tempfile, time
import emu, e2e, album, new
from emu import adb, back, find, see, sh, shot, tap, words, write
from e2e import A, B, home, hide

PORT, CODE = 8444, '482915'
AT = f'https://10.0.2.2:{PORT}/files'
WORD, WRONG = 'w' + secrets.token_hex(8), 'n' + secrets.token_hex(8)
PAPER = 'Plan for the weekend'
HOME = {}

def _run(*a): return subprocess.run(a, check=True, capture_output=True, text=True).stdout.strip()
def _apache():
    """Apache with its own WebDAV, for this computer alone, with a certificate of an authority that nobody knows."""
    d = tempfile.mkdtemp(prefix='place'); os.makedirs(d + '/www/files'); HOME['dir'] = d
    _run('openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '2', '-subj', '/CN=Try-out authority', '-addext', 'basicConstraints=critical,CA:TRUE', '-keyout', d + '/ca.key', '-out', d + '/ca.pem')
    _run('openssl', 'req', '-newkey', 'rsa:2048', '-nodes', '-subj', '/CN=10.0.2.2', '-keyout', d + '/key', '-out', d + '/ask')
    open(d + '/ext', 'w').write('subjectAltName=IP:10.0.2.2\nbasicConstraints=CA:FALSE\nextendedKeyUsage=serverAuth\n')
    _run('openssl', 'x509', '-req', '-in', d + '/ask', '-CA', d + '/ca.pem', '-CAkey', d + '/ca.key', '-CAcreateserial', '-days', '2', '-extfile', d + '/ext', '-out', d + '/cert')
    open(d + '/users', 'w').write('local_user:{SHA}' + base64.b64encode(hashlib.sha1(WORD.encode()).digest()).decode() + '\n')
    load = 'LoadModule {0}_module /usr/lib/apache2/modules/mod_{0}.so'; mods = '\n'.join(load.format(m) for m in ('mpm_event', 'authn_core', 'authn_file', 'auth_basic', 'authz_core', 'authz_user', 'dav', 'dav_fs', 'socache_shmcb', 'ssl')) + '\n'
    open(d + '/conf', 'w').write(mods + f'''ServerRoot "{d}"
ServerName 10.0.2.2
Listen 127.0.0.1:{PORT}
DefaultRuntimeDir "{d}"
PidFile "{d}/pid"
ErrorLog "{d}/errors"
LogFormat "%m %>s" short
CustomLog "{d}/asked" short
Mutex sem
DocumentRoot "{d}/www"
DavLockDB "{d}/locks"
SSLEngine on
SSLCertificateFile "{d}/cert"
SSLCertificateKeyFile "{d}/key"
<Directory "{d}/www">
  Dav On
  AuthType Basic
  AuthName "files"
  AuthUserFile "{d}/users"
  Require valid-user
</Directory>
''')
    HOME['runs'] = subprocess.Popen(['/usr/sbin/apache2', '-f', d + '/conf', '-D', 'FOREGROUND'], stdout=open(d + '/said', 'w'), stderr=subprocess.STDOUT)
    for _ in range(50):
        with socket.socket() as s:
            if s.connect_ex(('127.0.0.1', PORT)) == 0: return
        time.sleep(.2)
    raise AssertionError('the place does not start: ' + open(d + '/said').read()[-600:])
def _asked():
    """What was asked of the place so far, as (what, answer)."""
    f = HOME['dir'] + '/asked'; return [tuple(l.split()) for l in open(f)] if os.path.exists(f) else []
def _files():
    return [os.path.join(p, n) for p, _, ns in os.walk(HOME['dir'] + '/www/files') if '.DAV' not in p for n in ns]
def _trust():
    """The virtual phone trusts the authority of this visit, as if it had come with Android. Every app begins as a child of zygote and sees what that sees."""
    pem = HOME['dir'] + '/ca.pem'; name = _run('openssl', 'x509', '-in', pem, '-noout', '-subject_hash_old').splitlines()[0] + '.0'
    adb('root', ok=False); time.sleep(4); adb('wait-for-device', ok=False); time.sleep(2); adb('push', pem, '/data/local/tmp/' + name)
    own, mods = '/system/etc/security/cacerts', '/apex/com.android.conscrypt/cacerts'
    sh(f'rm -rf /data/local/tmp/ca; mkdir /data/local/tmp/ca; cp {mods}/* /data/local/tmp/ca/ 2>/dev/null || cp {own}/* /data/local/tmp/ca/; mv /data/local/tmp/{name} /data/local/tmp/ca/; mount -t tmpfs tmpfs {own}; mv /data/local/tmp/ca/* {own}/; '
       f'chown -R root:root {own}; chmod 755 {own}; chmod 644 {own}/*; chcon -R u:object_r:system_file:s0 {own}; [ -d {mods} ] && for p in 1 $(pidof zygote64) $(pidof zygote); do nsenter --mount=/proc/$p/ns/mnt -- mount --bind {own} {mods}; done; true')
    print('authorities the phone trusts now:', sh(f'for p in $(pidof zygote64); do nsenter --mount=/proc/$p/ns/mnt -- ls {mods} | wc -l; done', ok=False), '; ours among them:', name in sh(f'nsenter --mount=/proc/$(pidof zygote64)/ns/mnt -- ls {mods}', ok=False), flush=True)
    sh(f'am force-stop {A}'); time.sleep(1)
def _clear(label):
    """Empties the field with this name."""
    f = [n for n in emu.nodes() if 'EditText' in (n[4] or '')]; l = see(label, exact=True); b = min(f, key=lambda n: abs(n[3][1] - l[3][1]))[3]
    sh(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}'); time.sleep(.4); sh('input keycombination 113 29; input keyevent 67'); time.sleep(.5)
def _fill(word):
    e2e.down('Address', exact=True); write('Address', AT); hide(); e2e.down('User name', exact=True); write('User name', 'local_user'); hide(); _word(word)
def _word(word):
    e2e.down('Password', exact=True)
    if find('Show the password'): tap('Show the password', exact=True) # what stands there as dots cannot be compared with what was typed
    _clear('Password'); write('Password', word); hide()
def _test(says, s=60): e2e.down('Test it', exact=True); tap('Test it', exact=True); see(says, s); print('   it says:', next(w for w in words() if says in w), flush=True)
def _page(): e2e.section(A, 'Backup and recovery')
def _choose():
    e2e.down('Another cloud', exact=True); tap('Another cloud', exact=True); time.sleep(1)
def _code(title): see(title, 90, True); time.sleep(1); new.digits(CODE)
def _gone_through(s=180):
    """Until the copy is whole and nothing moves any more."""
    end = time.time() + s
    while not (any(w.startswith('In your cloud since') for w in words()) and find('This phone and your cloud hold the same')): assert time.time() < end, f'the copy does not come to its end: {words()[:20]}'; time.sleep(1)

def there():
    """Connected by hand, refused where it has to be, and then everything goes out, encrypted."""
    _apache()
    album.push('paper'); HOME['print'] = sh(f"sha256sum '/sdcard/Download/{PAPER}.pdf'").split()[0]
    album.attach('Document'); album.file_of(PAPER); album.maybe('Send', 5); see(PAPER, 30); time.sleep(5)
    _page(); e2e.down('Use another cloud'); shot('cloud-1-page'); tap('Use another cloud'); see('Choose a cloud', 15); shot('cloud-2-places'); _choose()
    _fill(WORD); _test('could not show that it is what it says'); assert not _asked(), f'something was sent to a place that is not proven: {_asked()}'
    _trust(); _page(); e2e.down('Use another cloud'); tap('Use another cloud'); _choose()
    _fill(WRONG); _test('The name or the password is not right.'); assert not _files(), 'something lies there without a right password'
    _word(WORD); _test('It works'); print('   beside it:', [w for w in words() if 'free' in w], flush=True); assert not _files(), 'the small file of the test was left there'
    e2e.down('Use this cloud'); t = time.time(); tap('Use this cloud'); _code('Choose a code of six digits'); _code('The same code again'); _gone_through(); print('the first copy took', round(time.time() - t), 's', flush=True); shot('cloud-3-on')
    print('the page says:', words()[:12], flush=True); lie = _files(); print('there lie', len(lie), 'files,', sum(map(os.path.getsize, lie)), 'bytes:', sorted({os.path.basename(f).split('-')[0].split('~')[0] for f in lie}), flush=True)
    assert len(lie) >= 3, lie
    for f in lie:
        b = open(f, 'rb').read()
        for plain in (b'%PDF', b'Hello from the first phone', b'Got it. This is the second one', PAPER.encode(), WORD.encode(), CODE.encode()): assert plain not in b, f'readable there: {plain[:12]}'
    # Without a network it says so, and goes on by itself or when it is asked again.
    e2e.say(A, 'Contact', 'Written while the way was closed'); sh('cmd connectivity airplane-mode enable'); time.sleep(4); had = set(_files()); _page(); e2e.down('Copy now'); tap('Copy now'); time.sleep(4); shot('cloud-4-no-network'); print('without a network:', words()[:14], flush=True); assert set(_files()) == had
    sh('cmd connectivity airplane-mode disable'); time.sleep(12); home(A); _page()
    if find('Try now'): tap('Try now')
    else: e2e.down('Copy now'); tap('Copy now')
    end = time.time() + 180 # only the last two copies of the chats are kept there: a new name counts, not how many there are
    while not set(_files()) - had: assert time.time() < end, f'nothing new goes there after the network is back: {words()[:16]}'; time.sleep(2)
    _page(); _gone_through(); shot('cloud-5-again'); print('asked of the place so far:', len(_asked()), 'times; refused:', sum(a[1] == '401' for a in _asked()), flush=True); HOME['whole'] = True

def again():
    """The app is taken off the phone, with everything it had. Installed anew, it brings the chats and the document back from there."""
    assert HOME.get('whole'), 'nothing whole lies there: the app stays on the phone, its account could not be brought back'
    print('taken off:', adb('uninstall', A, t=120)); print('put on:', adb('install', '-r', '-t', e2e.REL, t=300).splitlines()[-1]); sh('rm -rf /sdcard/Download/*', ok=False)
    e2e.front(A); end = time.time() + 60
    while not find('Begin', exact=True) and not find('Make your mark'): assert time.time() < end, words(); time.sleep(1)
    time.sleep(2)
    if find('Make your mark'): tap('Back', exact=True); see('Begin', 15, True) # the invitation of before is still on the clipboard and was found
    e2e.down('Restore from a backup'); tap('Restore from a backup'); time.sleep(1.5); shot('cloud-6-new-phone')
    way = 'From another cloud' if find('From another cloud') else 'From a cloud'; e2e.down(way); tap(way); see('Choose a cloud', 15); _choose(); _fill(WORD); _test('It works'); e2e.down('Use this cloud'); tap('Use this cloud')
    t = time.time(); _code('Your code of six digits'); see('Let it reach you', 180); print('the account is back after', round(time.time() - t), 's', flush=True); time.sleep(2); e2e.permissions('cloud-7-'); see('Contact', 60); shot('cloud-8-chats')
    tap('Contact', exact=True); time.sleep(2); shot('cloud-9-chat')
    for w in ('Got it. This is the second one', 'Written while the way was closed'): assert find(w), f'not back: {w}; there is {words()[:30]}'
    end = time.time() + 180
    while time.time() < end: # photos and files follow by themselves
        album.hold(PAPER)
        if find('Save to this phone') or album.maybe('More', 2): time.sleep(1)
        if find('Save to this phone'): break
        back(); time.sleep(5)
    tap('Save to this phone'); see('Where should it be saved?', 15); tap('In Downloads'); end = time.time() + 60; got = ''
    while not got and time.time() < end: time.sleep(2); got = sh(f"find /data/media/0/Download -name '{PAPER}*' -exec sha256sum {{}} +", ok=False)
    print('the document is the same as before:', got.split()[:1] == [HOME['print']], flush=True); assert got.split()[:1] == [HOME['print']], got or 'nothing was saved'
    # It is the same person as before for the other one, and the copy goes on from this phone without being asked.
    e2e.say(A, 'Contact', 'Back on a new phone'); home(B); tap('Local User', exact=True); see('Back on a new phone', 120); had = set(_files()); _page(); print('on the new phone the page says:', words()[:8], flush=True); e2e.down('Copy now'); tap('Copy now'); end = time.time() + 120
    while not set(_files()) - had: assert time.time() < end, f'the new phone does not go on with the copy: {words()[:16]}'; time.sleep(2)
    home(A); _page(); _gone_through(); shot('cloud-10-goes-on'); print('the page says:', words()[:10], flush=True)
    e2e.down('Switch this copy off'); tap('Switch this copy off'); tap('Delete it from my cloud'); end = time.time() + 60
    while _files(): assert time.time() < end, f'still there after deleting: {len(_files())} files; {words()[:12]}'; time.sleep(1)
    print('deleted there: nothing is left', flush=True); HOME['runs'].terminate(); shutil.rmtree(HOME['dir'], ignore_errors=True)
