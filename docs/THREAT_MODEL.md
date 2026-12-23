# Threat model

Who might want to get in, what they would try, what stops them, and what remains.

## What is worth protecting

Contents of messages, files, calls, vault and backup; who talks to whom; the accounts themselves; the phone's owner in a difficult situation.

## Who

| | Can do | Example |
|---|---|---|
| N | read and change network traffic | open Wi-Fi, internet provider |
| S | control the relay completely | the host is curious, or the machine was broken into |
| P | hold the locked phone | a thief |
| U | hold the unlocked phone for a while | a flatmate |
| F | force the owner to open the app | |
| C | be a contact, or have been one | |
| X | run another app on the same phone | |

## Threats and answers

| # | Threat | Who | Answer | What remains |
|---|---|---|---|---|
| 1 | Reading messages on the way | N, S | end-to-end encryption, TLS around it | nothing known |
| 2 | Recording now, decrypting with a quantum computer later | N, S | PQXDH with Kyber-1024 | later ratchet steps are classical, protected by the first secret |
| 3 | A stolen phone key opens old messages | S+P | Double Ratchet, used keys are deleted | messages still kept on the phone |
| 4 | The relay hands out a false key for a contact | S | friend codes carry the key; safety numbers; warning on change; verified contacts block sending | a person who joins by handle only and never compares numbers trusts the relay once |
| 5 | A false relay | N | pinned fingerprint from the invitation, or a public certificate | an invitation that was exchanged on its way: hand it over in person |
| 6 | Listening to calls | N, S | DTLS-SRTP, fingerprints inside encrypted messages | the length and time of a call |
| 7 | Learning who talks to whom | S | no names, no groups, no address book, little stored | the relay must know sender and receiver of an envelope. Sealed sender is not used |
| 8 | Finding your internet address through a call | C | switch "hide my internet address" | on by choice, off by default for better quality |
| 9 | Reading storage of a locked phone | P | Android's own encryption, plus SQLCipher with a key in the security chip | a phone without a screen lock |
| 10 | Looking around in an open phone | U | app lock, locked chats, vault, private notifications, blocked screenshots | what is on screen |
| 11 | Trying all vault PINs | P, U | key bound to the chip, waiting time doubles | a PIN that was seen |
| 12 | Being made to open the vault | F | second PIN with harmless contents; both slots always exist | somebody who knows this feature may ask for the other PIN |
| 13 | Unwanted messages and calls | C | only contacts can write; requests show no pictures or links; blocking | another member of the circle can send a request |
| 14 | Keeping what was meant to vanish | C | disappearing messages, view once, screenshots blocked | a second camera. The app says so |
| 15 | Another app reading or sending files | X | nothing is written unencrypted to shared storage; foreign file links to our own files are refused | apps with accessibility rights can read the screen |
| 16 | Sending damaged data to crash or trick the app | S, C | strict parsing, size limits, errors drop one message only, links are shown as they are | unknown bugs in media decoders of Android |
| 17 | Flooding the relay | anybody | limits per address and account, queue and storage limits, invitation only | a large attack on a home connection |
| 18 | Taking over an account | N, S, C | no password; sign-in key in the chip; moving needs the recovery key | whoever finds backup file *and* recovery key |
| 19 | Cheating in games | C | the relay referees and deals; phones get only what they may see | the host of the relay could read hands from memory |
| 20 | A manipulated update | N | same signing key for every version, checksums in the release | the GitHub account |
| 21 | A weakness in a library | — | few dependencies, automatic checks (govulncheck, osv-scanner) on every build | the time until a fix exists |

## Not covered

- A phone that is broken into deeply (root malware, a commercial spyware kit): it sees what you see.
- Hiding *that* you use this app. Use Tor or a VPN for that; a relay behind Tailscale or a VPN works.
- Availability when the only relay is switched off: messages wait on the phones and are sent later.

## When something happened

| Event | Do |
|---|---|
| Phone lost | On another linked phone: Settings › Devices › remove it. Without one: restore the backup on a new phone, which signs out all others. |
| Recovery key seen by somebody | Settings › Backup › new key. Delete old backup files. |
| Relay broken into | Set it up fresh and restore the database backup, or start a new one. Messages were unreadable. Compare safety numbers for verified people. |
