#!/bin/sh
# Puts the service back from nothing: after a lost computer, a lost or closed Cloudflare account, or a broken service.
#   scripts/recover.sh                          deploy anew, set the secrets anew, check the stored part
#   scripts/recover.sh BACKUP.json PRIVATE.jwk  the same, then put the accounts of that backup back
# Needs Node 22 or newer and a copy of this repository (git clone). Asks for what is not in the environment:
#   CLOUDFLARE_API_TOKEN (needed), ADMIN_TOKEN (made new if empty), TURN_KEY_ID + TURN_KEY_TOKEN (optional),
#   BACKUP_KEY or the file backup-public.jwk beside PRIVATE.jwk (optional).
# What it changes: the Worker "private-relay" on the Cloudflare account of the token, its secrets, the address in
# brand.properties, and, when the GitHub command line is signed in, the repository secrets of the same names.
set -eu
command -v node >/dev/null 2>&1 || { echo "Missing: Node 22 or newer, https://nodejs.org"; exit 1; }
[ $# -eq 0 ] || [ $# -eq 2 ] || { echo "Use: scripts/recover.sh [BACKUP.json PRIVATE.jwk]"; exit 1; }
whole() { echo "$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"; }
if [ $# -eq 2 ]; then
    [ -f "$1" ] && [ -f "$2" ] || { echo "$1 or $2 is not there."; exit 1; }
    set -- "$(whole "$1")" "$(whole "$2")"
fi
cd "$(dirname "$0")/../cloud"

ask() { # ask NAME "question": reads a secret without showing it
    eval "v=\${$1:-}"
    if [ -z "$v" ]; then printf '%s ' "$2"; stty -echo 2>/dev/null || true; read -r v; stty echo 2>/dev/null || true; echo; fi
    eval "$1=\$v"; export "$1"
}
ask CLOUDFLARE_API_TOKEN 'Cloudflare API token (dashboard, My Profile, API Tokens, template "Edit Cloudflare Workers"):'
[ -n "$CLOUDFLARE_API_TOKEN" ] || { echo "Without it nothing can be deployed."; exit 1; }
made_admin=0
if [ -z "${ADMIN_TOKEN:-}" ]; then npm ci --silent; ADMIN_TOKEN=$(node recovery.mjs token); made_admin=1; fi
export ADMIN_TOKEN
if [ -z "${BACKUP_KEY:-}" ] && [ $# -eq 2 ] && [ -f "$(dirname "$2")/backup-public.jwk" ]; then BACKUP_KEY=$(cat "$(dirname "$2")/backup-public.jwk"); export BACKUP_KEY; fi

echo "1/5 Parts of the service"; npm ci --silent
echo "2/5 The optional parts, before anything changes"; node integrations.mjs || { echo "Put the part marked BAD right, or leave its value empty, then run this again. Nothing was changed."; exit 1; }
echo "3/5 Types"; npm run check --silent
echo "4/5 Deploy, secrets and the stored part"; node deploy.mjs
HOST=$(sed -n 's/^server=//p' ../brand.properties)
node recovery.mjs check "$HOST"
if [ $# -eq 2 ]; then echo "5/5 The backup"; node recovery.mjs restore "$1" "$2" "$HOST"; else echo "5/5 No backup given: the service starts empty."; fi

if command -v gh >/dev/null 2>&1 && gh auth status >/dev/null 2>&1; then
    for k in CLOUDFLARE_API_TOKEN ADMIN_TOKEN TURN_KEY_ID TURN_KEY_TOKEN BACKUP_KEY; do
        eval "v=\${$k:-}"
        if [ -n "$v" ]; then printf %s "$v" | gh secret set "$k" >/dev/null && echo "repository secret $k set"; fi
    done
elif [ $made_admin = 1 ]; then
    echo "A new operator token was made. Keep it in your password manager and set it as the repository secret ADMIN_TOKEN:"
    echo "$ADMIN_TOKEN"
fi
echo
if git diff --quiet -- ../brand.properties; then echo "The address stayed https://$HOST: the phones go on as before."
else echo "The address is new: https://$HOST. Commit brand.properties and push; the workflow Build makes the app with it. Install it over the old app on each phone."
fi
if [ $# -eq 0 ]; then echo "No accounts were put back: each phone says that the service no longer knows its account and offers to open a new one with its chats."; fi
