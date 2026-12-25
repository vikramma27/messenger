"""No personal names, usernames or e-mail addresses in tracked text files.

The forbidden words are kept only as SHA-256 digests of the lower-case word, so they are not written
here. More words can be given in PERSONAL_WORDS (comma separated). The report never prints the word.
"""
import hashlib
import os
import re

from common import lines, tracked

DIGESTS = {
    "4b7bb8c301065be38ebed64ed1e85e4ef6f6a06210b6c29abc5919619819b7c0",
    "5e4894b95926dfa0776f6728762843f82bc852f4422b07f294ff7a04ae246b62",
    "9065a60ee655349f6d1946a48ef9dd99bb24c52c22ef8633fde380b890757497",
    "8035548e2893b40dc3665dfff36efa141feeb3679c309304075e27a00bec0d07",
}
# Addresses that name nobody.
ALLOWED_MAIL = re.compile(
    r"@users\.noreply\.github\.com$|^noreply@|^no-reply@|@(.+\.)?example(\.(com|org|net))?$|\.(invalid|test)$|\.iam\.gserviceaccount\.com$", re.I)
# Licence texts of other people must be copied as written, with the addresses of their authors.
MAIL_ALLOWED_IN = ("docs/licences/", "android/app/src/main/assets/licences.txt")
MAIL = re.compile(r"\b([\w.+-]+)@([A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*\.[a-z]{2,})\b")
# The addresses of the public website, its releases and the source hold the name of the account; nothing else may.
ADDRESSES = re.compile(r"(https://github\.com/|--repo |gh api repos/)vikra[m]ma27/[\w.-]+|https://vikra[m]ma27\.github\.io/")
KOTLIN_LABELS = {"this", "return", "break", "continue", "super"}  # this@Name.field is not an address


def digest(word):
    return hashlib.sha256(word.encode("utf-8")).hexdigest()


def check():
    extra = {w.strip().lower() for w in os.environ.get("PERSONAL_WORDS", "").split(",") if w.strip()}
    forbidden = DIGESTS | {digest(w) for w in extra}
    seen = {}
    found = []
    for path in tracked():
        for n, line in lines(path):
            chains = re.findall(r"[a-z0-9]+(?:[-_.][a-z0-9]+)*", ADDRESSES.sub("", line).lower())  # words, also joined by - _ .
            for w in chains + [p for c in chains for p in re.split(r"[-_.]", c)]:
                if 4 <= len(w) <= 30:
                    if w not in seen:
                        seen[w] = digest(w) in forbidden
                    if seen[w]:
                        found.append((path, n, "a forbidden personal word"))
                        break
            for m in MAIL.finditer(line) if "@" in line and not path.startswith(MAIL_ALLOWED_IN) else ():
                if m[1] not in KOTLIN_LABELS and not ALLOWED_MAIL.search(m.group()):
                    found.append((path, n, "an e-mail address"))
    return found
