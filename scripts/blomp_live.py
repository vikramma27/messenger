"""Runs the live check of the copy at Blomp (LiveBlompTest) in the job "blomp" of build.yml and prints what it says: which steps passed, and nothing
about the account. What Gradle writes is thrown away. Before a line is printed it is looked at: with a trace of the address or the password in it nothing is."""
import base64, os, re, subprocess, sys, urllib.parse

mail, word, says = os.environ.get('BLOMP_EMAIL', '').strip(), os.environ.get('BLOMP_PASSWORD', '').strip('\r\n'), os.environ['BLOMP_SAYS']
if not mail or not word: sys.exit('The secrets BLOMP_EMAIL and BLOMP_PASSWORD are not there: nothing was asked')


def shapes():
    """The address and the password in every way they could be written."""
    user = mail.split('@')[0]; all_ = {word, urllib.parse.quote(word, safe=''), urllib.parse.quote_plus(word)}
    for m in {mail, mail.lower(), mail.upper()}:
        all_ |= {m, m.replace('@', '%40'), m.replace('@', '-at-'), m.replace('@', '_at_'), m.replace('@', ' at '), urllib.parse.quote(m, safe=''), urllib.parse.quote_plus(m)}
    if len(user) > 3: all_ |= {user, user.lower()}
    for t in (mail, mail.lower(), word, f'{mail}:{word}'):
        for b in (base64.b64encode(t.encode()).decode(), base64.urlsafe_b64encode(t.encode()).decode()): all_ |= {b, b.rstrip('=')}
    return sorted((x for x in all_ if len(x) > 3), key=len, reverse=True)


secret = shapes()
for x in secret: print('::add-mask::' + x.replace('%', '%25'), flush=True) # GitHub reads this line itself and does not show it
end = subprocess.run(['./gradlew', '--no-daemon', '--no-build-cache', '--quiet', ':app:testDebugUnitTest', '--tests', 'app.relay.LiveBlompTest', '--rerun'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode
lines = open(says, encoding='utf-8').read().splitlines() if os.path.exists(says) else []
for f in (says,):
    if os.path.exists(f): os.remove(f)
if not lines: sys.exit('The check said nothing: it did not begin')
for l in lines:
    if any(x.lower() in l.lower() for x in secret) or not re.fullmatch(r"[A-Za-z0-9 .,:'-]{1,300}", l): print('(a line that is not shown)')
    else: print(l)
sys.exit(0 if end == 0 and lines[-1] == 'everything passed' else 'A step failed')
