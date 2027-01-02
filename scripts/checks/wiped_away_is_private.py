"""A notification that is wiped away tells nobody, except a reminder or a wake-up that another person set.

Android can tell an app that a notification was wiped away (setDeleteIntent). Only the places below may
ask for that. A message, a voice message, a photo, a call or anything else must not: nobody is told
that it was wiped away.
"""
import re

from common import code_only, line_of, text, tracked

ROOT = "android/app/src/main/java/app/relay/work/"
# file -> (how many places, why)
ALLOWED = {
    ROOT + "Rings.kt": (1, "a reminder: whoever set it is told"),
    ROOT + "Morning.kt": (2, "a wake-up: whoever set it is told"),
    ROOT + "VoiceService.kt": (1, "stops the voice message on this phone, tells nobody"),
    ROOT + "ReelService.kt": (1, "stops the recorded call on this phone, tells nobody"),
}


def check():
    found = []
    for path in tracked("android/app/src/main", "android/core/src/main"):
        if not path.endswith(".kt"):
            continue
        src = code_only(text(path))
        at = [m.start() for m in re.finditer(r"\bsetDeleteIntent\s*\(|\bdeleteIntent\s*=", src)]
        if len(at) > ALLOWED.get(path, (0, ""))[0]:
            found.append((path, line_of(src, at[-1]), "asks to hear when a notification is wiped away; only reminders and wake-ups may"))
    return found
