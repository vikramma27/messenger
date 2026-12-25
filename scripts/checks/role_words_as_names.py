"""Sample people have role words for names ("Local User", "Another Host"), never invented identities.

Looked at: the names given to people and phones in the tests, in the scripts that play on an emulator, and in example settings.
"""
import re

from common import lines, tracked

ROLES = {"local", "remote", "user", "contact", "participant", "sender", "recipient", "caller", "receiver", "host", "guest", "player", "administrator", "stranger"}
WHICH = {"another", "second", "third", "fourth", "fifth", "new", "old", "broken", "phone", "tablet", "one", "two", "three", "four", "of", "the"}
KOTLIN = [
    r'\bjoin\([^"\n]*(?:"[a-z0-9_]+", ?)?"([A-Z][\w ${}.]*)"',  # relay.join("Name", ...) and account.join(door, "handle", "Name")
    r'\b(?:person|phone|Phone)\("([A-Z][\w ${}.]*)"',
    r'\b(?:Seat|Contact|Person)\([^"()\n]*(?:"[^"\n]*", ?)?"([A-Z][\w ${}.]*)"',
]
PYTHON = [r"write\('Your name', ?'([^']*)'", r"\bjoin\w*\([^'\n]*'([A-Z][^'\n]*)'"]


def named(name):
    """Whether every word of it is a role or says which one. What the program puts in ($x) is not looked at."""
    words = [w for w in re.split(r"[\s_]+", re.sub(r"\$\{[^}]*\}|\$\w+|\d+", "", name).lower()) if w]
    return all(w in ROLES | WHICH for w in words)


def check():
    found = []
    for path in tracked("android", "scripts/device"):
        ways = KOTLIN if re.search(r"/src/(test|shared)/.*\.kt$", path) else PYTHON if path.endswith(".py") else []
        for n, line in lines(path) if ways else []:
            for way in ways:
                found += [(path, n, f'"{m.group(1)}" is no role word: use one such as Local User, Contact, Host, Guest or Player') for m in re.finditer(way, line) if not named(m.group(1))]
    return found
