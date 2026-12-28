"""Every person has an account of their own at Blomp: no address, password or key of ours is in the app, and only the live check knows the names of the two secrets."""
import re

from common import lines, tracked

SECRETS = re.compile(r"BLOMP_(EMAIL|PASSWORD)")
LIVE = {".github/workflows/build.yml", "scripts/blomp_live.py", "android/app/src/test/java/app/relay/LiveBlompTest.kt", "scripts/checks/everybody_has_an_own_blomp.py"}
# An address or a password written where the way in at Blomp is made: the two come from what the person typed, or from what waits sealed.
WRITTEN = re.compile(r"(Way\(Way\.BLOMP, Blomp\.ENTER,|\bBlomp\(|Coming\(|begin\()[^)\n]*\"[^\"$]*\"")
MAIL = re.compile(r"\"[^\"\s]+@[a-z0-9-]+(\.[a-z0-9-]+)+\"", re.I)
FILES = re.compile(r"/src/main/.*/(Blomp|BlompPage|Coming|Ways|Attics|CloudPage|PlacePage)\.kt$")


def check():
    found = []
    for path in tracked():
        for n, line in lines(path):
            if SECRETS.search(line) and path not in LIVE:
                found.append((path, n, "only the live check knows the secrets of the account at Blomp"))
            if FILES.search(path) and (WRITTEN.search(line) or MAIL.search(line)):
                found.append((path, n, "an address or a password for Blomp written in the app"))
    return found
