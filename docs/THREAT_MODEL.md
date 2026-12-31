# Threat model

Who might want to get in, what they would try, what stops them, and what remains.

## What is worth protecting

Contents of messages, files, calls, vault and backup; who talks to whom; the accounts themselves; the phone's owner in a difficult situation.

## Who

| | Can do | Example |
|---|---|---|
| N | read and change network traffic | open Wi-Fi, internet provider |
| S | control the service completely: the Maintainer, Cloudflare, or somebody who got the deployment token | curious operator, a break-in at the Cloudflare account or the GitHub repository |
| M | run the map service | OpenStreetMap, when "Maps" is on |
| G | wake phones | Google, unless "Without Google" is on |
| O | be anybody on the internet | a stranger who makes accounts or floods the service |
| P | hold the locked phone | a thief |
| U | hold the unlocked phone for a while | a flatmate |
| F | force the owner to open the app | |
| C | be a contact, or have been one | |
| X | run another app on the same phone | |

## Threats and answers

| # | Threat | Who | Answer | What remains |
|---|---|---|---|---|
| 1 | Reading messages on the way | N, S | end-to-end encryption, TLS around it | nothing known; Cloudflare terminates the TLS, so it sees the sealed envelopes and their metadata, never the contents |
| 2 | Recording now, decrypting with a quantum computer later | N, S | PQXDH with Kyber-1024 | later ratchet steps are classical, protected by the first secret |
| 3 | A stolen phone key opens old messages | S+P | Double Ratchet, used keys are deleted | messages still kept on the phone |
| 4 | The service hands out a false key for a contact | S | friend codes carry the key; safety numbers; warning on change; verified contacts block sending | a person who finds somebody by handle only and never compares numbers trusts the service once |
| 5 | A false service | N | the address is built into the app; the connection needs a certificate that a public authority signed; certificates added to the phone are ignored | no pinned key by default: a wrongly issued public certificate would pass. An app build that was changed to name another address (hand out the APK from the release page only) |
| 6 | Listening to calls | N, S | DTLS-SRTP, fingerprints inside encrypted messages | the length and time of a call; a relay (ExpressTURN, Metered) also sees the internet addresses of the phones |
| 7 | Learning who talks to whom | S | no names, no groups, no address book, little stored | the service must know sender and receiver of an envelope, and the internet address of every request. Cloudflare sees the same. Before a group grows beyond 50 people, the app asks for up to 200 accounts at once whether their apps can take it: the service can guess that these belong together. Sealed sender is not used |
| 8 | Finding your internet address through a call or a file over 100 MB | C | switch "hide my internet address" | on by choice, off by default for better quality |
| 9 | Reading storage of a locked phone | P | Android's own encryption, plus SQLCipher with a key in the security chip | a phone without a screen lock |
| 10 | Looking around in an open phone | U | app lock, locked chats, vault, private notifications, blocked screenshots | what is on screen |
| 11 | Trying all vault PINs | P, U | key bound to the chip, waiting time doubles | a PIN that was seen |
| 12 | Being made to open the vault | F | second PIN with harmless contents; both slots always exist | somebody who knows this feature may ask for the other PIN |
| 13 | Unwanted messages and calls | C | only contacts can write; requests show no pictures or links; blocking | another member of the circle can send a request |
| 14 | Keeping what was meant to vanish | C | disappearing messages, view once, screenshots blocked | a second camera. The app says so |
| 15 | Another app reading or sending files | X | nothing is written unencrypted to shared storage; foreign file links to our own files are refused | apps with accessibility rights can read the screen |
| 16 | Sending damaged data to crash or trick the app | S, C | strict parsing, size limits, errors drop one message only, links are shown as they are | unknown bugs in media decoders of Android |
| 17 | Flooding the service | O | per-minute limits per address and account; queue, message and file limits (see 23 and 24) | a large attack on Cloudflare's free allowance: the service then stops until 00:00 UTC |
| 18 | Taking over an account | N, S, C | no password; sign-in key in the chip; moving needs the recovery key | whoever finds backup file *and* recovery key |
| 19 | Cheating in games | C | the service referees and deals; phones get only what they may see | whoever controls the service can read hands |
| 20 | A manipulated update, or a manipulated service | N, S | same signing key for every version, checksums in the release; the service is deployed only by the workflow from the repository | the GitHub account and the secret `CLOUDFLARE_API_TOKEN`: whoever has them can deploy a changed service (it still cannot read messages) or publish a changed app |
| 21 | A weakness in a library | — | few dependencies, an automatic check (osv-scanner over the app's and the service's lock files) on every build | the time until a fix exists |
| 22 | The map provider learns where you look | M | "Maps" can be switched off (then positions go as numbers); no map data goes through the service; the app sends only its application id and version as its name, no account or chat; a place in a chat carries its own small picture, so the receiving phone asks nobody | when on, OpenStreetMap sees the map area on the screen and the phone's internet address, and what is typed into the place search. A pin sent in a chat is still end-to-end encrypted |
| 23 | Open sign-up and spam | O | no invitation is needed, so: proof of work of 16 bits for each account, 20 accounts per internet address and day, a ceiling of 2,000 accounts; only contacts can write, requests show no pictures or links, blocking | a determined person with many addresses can fill the 2,000 places and keep real people out (`signup_full`); one person can still make 20 accounts a day. The proof of work was measured only in Node (about 185,000 hashes a second; 65,000 needed on average), not on a phone |
| 24 | Exhausting the daily allowance | O, C | per account: 6,000 stored messages a day (ten times that handed over directly), a quarter of the file store; message database limit of 400,000,000 bytes; largest file 100 MB, 2 GB a day | the free plan has one allowance for everybody, so a few accounts can make the service stop for all until 00:00 UTC. Nothing is lost: phones keep their messages and send them again |
| 25 | Getting old files out of somebody's phone | C, N | a phone sends an old file again only to a member of the chat it belongs to, who names the message and the checksum; not for photos to be seen once, deleted messages, or people who left or are blocked; 200 files or 1 GB a day for each person | a member can fetch again what they once received. Asking shows the others that this phone no longer has the file |
| 26 | An invitation on its way through the clipboard | S | somebody without the app touches "Get the app", which copies the invitation; the app looks into the clipboard only on its first page and only as long as there is no account, takes nothing but an invitation of its own service, shows whose it is before anybody is connected, and empties the clipboard afterwards. Android shows that the app has read it | the app in front in between (a keyboard, for example) can read it too; an invitation is good for one person and 7 days, and who came with it is shown |
| 27 | A false copy of the app | N | every version has the same signing key, and Android refuses an update with another one; the website and the invitation lead to the same file | the first installation: whoever gets the file from elsewhere has only its certificate (docs/DEPLOYMENT_GUIDE.md) to compare; whoever holds the GitHub account can put another file there |
| 28 | Google learning from the wake-up signal | G | the signal is empty and always the same; the service sends at most one until the phone has come; no analytics and no delivery reports of Firebase are built in; "Without Google" removes the address from the service | Google sees that this phone was woken, and when. It may guess from the times when somebody is written to |
| 29 | A contact, or somebody who was blocked, floods a phone from an app of their own | N | one sender may fill half of a box at the service and can have a phone woken only so often; messages under a name that is not in the app's own form, or that belongs to somebody else's message, are not taken in, nor a status from somebody who is no contact, nor a reminder on a day that does not exist; who asks for the shared lists of a chat is answered once an hour; a picture is never opened with more than 4 million dots in a list or 16 million close up | the service does not know who is blocked, because the app does not tell it: up to those limits the phone still wakes and throws the message away |
| 30 | Somebody in the person's Google account, or Google itself, opens the copy in Drive | G, N, S | everything is encrypted before it leaves the phone; the code of six digits works only together with a random half at the service, which ends after ten wrong tries and tells the person; codes such as 123456 are refused | whoever controls Google's side *and* the service can try all codes; without that copy, or with a folder and the recovery key, nobody can |
| 31 | Another app, or somebody with a cable, reads or changes recorded calls in shared storage | X, U | sealed record by record with a key of its own for each file; the name says only when; one changed byte is noticed | such an app can delete or copy the sealed files, and see how many there are, when each was made and how large it is |
| 32 | A contact records the call | C | none is possible on somebody else's phone; the app and the website say that it can happen and is not shown | everything said in a call can be kept by the others |
| 33 | A false new version is put in place of the real one | N, S | size and SHA-256 of the file, the app's own name and signature are checked before it is handed over, and Android checks the signature again | who holds the signing key could do it; who takes over the releases can hold new versions back |
| 34 | A contact turns captions on and keeps what is said | C | the sign for it comes before the first word and stays; the app keeps no words | a changed app could leave the sign out, as anybody can record a call |
| 35 | Somebody relies on the silent SOS in danger | everybody | the page, the message and the card say that it does not replace 112; a test for everybody; ten seconds to take it back | without a network nothing goes out, and a phone whose maker stops apps in the background may show it late |

## Not covered

- A phone that is broken into deeply (root malware, a commercial spyware kit): it sees what you see.
- Hiding *that* you use this app. Use Tor or a VPN for that; a VPN works.
- Availability when the only service is stopped (by a limit, by Cloudflare, by a failed deployment): messages wait on the phones and are sent later.
- Anybody who gets the APK may ask for its source (AGPL-3.0). The library for the phone's own AI model is not open source (`-PphoneAi=false` leaves it out).
- An outside security audit: none has been done.

## When something happened

| Event | Do |
|---|---|
| Phone lost | On another linked phone: Settings › Devices › remove it. Without one: restore the backup on a new phone, which signs out all others. |
| Google account taken over | Settings › Backup › Change the code, and a new password at Google. The copy stays closed without the code. |
| Recovery key seen by somebody | Settings › Backup › new key. Delete old backup files. |
| Cloudflare account or deployment token taken | Delete the token in Cloudflare and the GitHub secret, make new ones, run the workflow **Service**. Messages were unreadable to the intruder. Compare safety numbers for verified people. |
| A person makes many accounts | Remove them with `DELETE /admin/accounts/{handle}` (needs `ADMIN_TOKEN`); lower `SIGNUP_PER_ADDRESS_PER_DAY` or `ACCOUNT_CEILING`. |
