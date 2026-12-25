"""No private keys, access tokens, passwords or key stores in tracked files."""
import re

from common import lines, tracked

PATTERNS = {
    "a private key": r"BEGIN [A-Z ]*PRIVATE KEY",
    "a GitHub token": r"\b(ghp_|gho_|ghu_|ghs_|github_pat_)[A-Za-z0-9_]{20,}",
    "an AWS access key": r"\b(AKIA|ASIA)[0-9A-Z]{16}\b",
    "a 40 character token": r"(?i)(token|secret|password|key)\w*[\"']?\s*[:=]\s*[\"']?(?=[A-Za-z_-]*\d)[A-Za-z0-9_-]{40}(?![A-Za-z0-9_-])",
    "a password written in the code": r"(?i)(password|passwd|passphrase)\w*(\s*:\s*String\??)?\s*[:=]\s*(\"[^\"$\s]{4,}\"|'[^'$\s]{4,}')",
}
KEY_STORES = (".jks", ".keystore", ".p12", ".pfx")
# (file, text on the line) that is allowed, with the reason.
ALLOWED = {
    ("cloud/test/harness.ts", 'ADMIN = "test-admin-token-0123456789"'): "a made-up token of the test server",
}


def check():
    found = []
    for path in tracked():
        if path.lower().endswith(KEY_STORES):
            found.append((path, 1, "a key store is tracked"))
        for n, line in lines(path):
            if any(path == f and part in line for f, part in ALLOWED):
                continue
            found += [(path, n, what) for what, p in PATTERNS.items() if re.search(p, line)]
    return found
