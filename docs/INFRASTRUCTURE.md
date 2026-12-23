# Infrastructure

| Part | Where | Needs |
|---|---|---|
| Relay | one computer that stays on | 1 CPU core, 100 MB of memory free (measured use: about 25 MB), storage for files that wait (see below), an address phones can reach |
| Website | GitHub Pages | nothing |
| Builds and downloads | GitHub Actions and Releases | a GitHub account |

There is no other server: no database server, no push service, no media server, no domain needed.

## Ports

| Port | For | Needed |
|---|---|---|
| 8443/tcp (or 443 with a domain) | everything but calls | always |
| 3478/udp and tcp | finding a way for calls (STUN/TURN) | for calls outside the home network |
| 49160–49259/udp | forwarded calls | for calls when phones cannot reach each other directly |

## Storage

Messages leave the server when they are delivered, so its database stays small (some MB). Files are kept up to 30 days for phones that are away: 20 people who send 20 photos of 1 MB a day need about 12 GB at most. Limits: 100 MB for each file (adjustable) and twenty times that for each account and day, so 2 GB.

## Where to run it, without monthly cost

| Place | Good | Not so good |
|---|---|---|
| A PC or Raspberry Pi at home with port forwarding | yours alone, no account anywhere | the router must forward ports; some providers share one address among many customers (CGNAT), then it does not work from outside |
| The same, reached over a private network such as Tailscale (free for personal use) | no open ports, works behind CGNAT | every phone needs that app too |
| A free cloud machine (for example Oracle Cloud "Always Free") | always on, public address | needs an account with a card for identification; the provider can change its offer |
| Behind a Cloudflare Tunnel (`behindProxy`) | no open ports | needs a domain; calls that need forwarding do not work through it; Cloudflare sees the metadata |

## Watching it

`GET /healthz` answers `ok`. `relay status` shows accounts, waiting messages and storage. The log has warnings only when something is wrong. A lost connection shows in the app as "Offline", messages wait and are sent later.

## Backups

Every night the relay writes a copy of its database to `backups/` in its folder and keeps the last seven. `relay backup file` makes one at once. Copy this folder to another disk from time to time. If the server is lost for good, accounts and sessions are gone, but every phone still has its chats; people join the new server with new invitations.
