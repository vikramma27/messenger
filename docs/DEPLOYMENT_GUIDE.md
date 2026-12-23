# Deployment guide

From nothing to the first message in about ten minutes. You need a computer that stays on.

## 1. Start the server

Pick one. The files are on the release page.

**Windows** (Windows 10 or newer), in PowerShell as administrator:

```powershell
powershell -ExecutionPolicy Bypass -File install.ps1 .\relay-windows-amd64.exe
```

**Linux and Raspberry Pi** (`amd64` for PCs, `arm64` for Raspberry Pi 3 and newer with a 64-bit system, `arm` for 32-bit):

```sh
sudo sh install.sh ./relay-linux-arm64
```

**Docker:**

```sh
docker compose -f deploy/compose.yaml up -d --build
docker compose -f deploy/compose.yaml logs relay
```

**Just trying it out:** start `relay` in a terminal. It keeps its data in `relay-data` next to it.

Each way ends with an **administrator invitation**: a link and a QR code, valid for 7 days and for one person.

## 2. Let phones reach it

*Only at home:* nothing to do; the invitation carries the address in your network.

*From everywhere:* forward these ports in your router to this computer: **8443 TCP**, **3478 TCP and UDP**, **49160–49259 UDP**. Then tell the server its public name or address in `config.json` in its data folder (`C:\ProgramData\Relay` or `/var/lib/relay`) and restart it:

```json
{ "publicHost": "home.example.net:8443" }
```

Without a fixed address use a free dynamic DNS name. Make the invitations *after* this step, because they contain the address.

*With an own domain on port 443* set `"domain": "chat.example.net"` instead. The server then gets a certificate from Let's Encrypt and renews it by itself. Port 443 must reach it.

*Behind a reverse proxy or tunnel* set `"behindProxy": true` and `"publicHost": "chat.example.net"`. The server then speaks plain HTTP, on this computer only. The proxy must pass WebSockets on and set `X-Forwarded-For`.

## 3. Install the app

Open the APK on the phone (`arm64` for all current phones) and allow the installation. Tap "Join with an invitation" and scan the code.

## 4. Invite the others

In the app: New chat › Invite somebody. Or on the server:

```sh
relay invite -uses 5 -days 3
```

## Settings

`config.json`; a restart applies them.

| Key | Default | |
|---|---|---|
| `name` | product name | shown to people who join |
| `listen` | `:8443` | |
| `domain` | – | public certificate, needs port 443 |
| `publicHost` | found by itself | what invitations contain |
| `openSignup` | `false` | `true`: anybody who can reach the server may join |
| `behindProxy` | `false` | |
| `maxAttachmentMB` | 100 | |
| `attachmentDays` | 30 | |
| `turnPort` | 3478 | 0 switches the call relay off |
| `relayPortMin`, `relayPortMax` | 49160, 49259 | |
| `publicIP` | found by itself | for forwarded calls |

## Update

Run the installer again with the newer file. It makes a backup first. Docker: get the new source and run the same command again. Phones: install the new APK over the old one; nothing is lost.

## Move or restore

1. `relay backup server.db` on the old machine.
2. Install the relay on the new one and stop it.
3. `relay restore server.db`, copy the `blobs` folder, start it.

The backup holds the server's TLS key, so phones accept the new machine without a question. If the address changed, everybody must enter the new one: Settings › About › Server.

## When something does not work

| Seen | Do |
|---|---|
| "No connection" outside the home | Is the port forwarded? Test with a phone on mobile data: `https://address:8443/healthz` (the browser warns about the certificate, that is expected). |
| "This server is not the one named in the invitation" | The address leads to another machine, or the server was set up anew. Make a new invitation. |
| Calls connect at home but not outside | Ports 3478 and 49160–49259 UDP. |
| Messages arrive late | On the phone: Settings › Delivery. Some makers stop apps in the background; the page shows what to allow. |
| "is the server already running?" | Another program uses the port. Change `listen`. |
