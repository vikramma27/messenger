"""Nothing that can cost money is switched on: the service uses only what Cloudflare's free plan has, the builds only GitHub's
standard computers, and every address outside that the app or the service talks to stands in the table of costs."""
import json
import re

from common import lines, text, tracked

FREE_KEYS = {"name", "main", "compatibility_date", "compatibility_flags", "durable_objects", "migrations", "vars", "observability"}
COSTS = "docs/COST_AND_MAINTENANCE.md"
# Names that are written in the code and never called: the grammar of files, licences, examples.
NEVER_CALLED = {"schemas.android.com", "www.w3.org", "www.apache.org", "openfontlicense.org", "owner.github.io", "example.org", "files.invalid", "creativecommons.org", "googlefonts.github.io", "www.openpeeps.com", "www.opendoodles.com", "www.naturalearthdata.com", "www.wikidata.org"}
# The works a card of the atlas names: the app never asks them for anything, a touch on the name opens the page in the browser of the phone.
ONLY_NAMED = {"android/core/src/main/java/app/relay/core/Atlas.kt", "android/app/src/main/assets/atlas/cards.txt"}
# An address -> the words that name its owner in the table.
OWNERS = {"googleapis.com": "Firebase Cloud Messaging", "cloudflare.com": "Cloudflare", "openstreetmap.org": "OpenStreetMap", "huggingface.co": "huggingface.co", "github.com": "GitHub", "githubusercontent.com": "raw.githubusercontent.com", "koofr.net": "Koofr", "blomp.com": "Blomp"}


def check():
    found = []
    wrangler = "cloud/wrangler.jsonc"
    plain = re.sub(r"(?m)(^|\s)//.*$", "", text(wrangler))
    conf = json.loads(plain)
    for key in conf.keys() - FREE_KEYS:
        found.append((wrangler, 1, f"'{key}' is not among the parts known to be free"))
    for step in conf.get("migrations", []):
        if "new_classes" in step:
            found.append((wrangler, 1, "objects without SQLite are not in the free plan"))
    if conf.get("observability", {}).get("enabled"):
        found.append((wrangler, 1, "logs are kept: they count against a limit and hold addresses"))
    for path in tracked(".github/workflows"):
        before = ""
        for n, line in lines(path):
            m = re.match(r"\s*runs-on:\s*(.+?)\s*$", line)
            # GitHub's Windows computers are free for a public repository; for a private one they use up the free minutes faster.
            public = m and m.group(1) == "windows-latest" and "if: ${{ !github.event.repository.private }}" in before
            if m and m.group(1) != "ubuntu-latest" and not public:
                found.append((path, n, f"'{m.group(1)}': only ubuntu-latest is known to be free, and windows-latest while the repository is public"))
            before = line
    table = text(COSTS)
    for path in tracked("android/app", "android/core", "cloud/src"):
        if not re.match(r"android/[^/]+/src/main/|cloud/src/", path) or path in ONLY_NAMED or text(path) is None:
            continue
        for n, line in lines(path):
            for host in re.findall(r"(?:https?|wss)://([a-z0-9.-]+\.[a-z]{2,})|stuns?:([a-z0-9.-]+\.[a-z]{2,})", line):
                host = host[0] or host[1]
                if host in NEVER_CALLED:
                    continue
                owner = next((w for end, w in OWNERS.items() if host == end or host.endswith("." + end)), None)
                if owner is None or owner not in table:
                    found.append((path, n, f"{host} is not in {COSTS}"))
    return found
