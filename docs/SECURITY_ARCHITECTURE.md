# Security architecture

What protects what, exactly, and what does not. This product has **not been audited** by an outside firm.

## Keys

| Key | Made | Kept | Used for |
|---|---|---|---|
| Identity key (X25519/Ed25519) | on the first phone | encrypted database; copied to linked phones over a channel with a fresh key | who an account is; the safety number |
| Signed prekey, Kyber-1024 prekeys, one-time prekeys | on each phone, renewed | encrypted database | starting sessions (PQXDH) |
| Session keys | Double Ratchet, a new one for each message | encrypted database | message contents |
| Device sign-in key (P-256) | in the phone's security chip, cannot be read out | Android Keystore | proving to the server which phone is asking |
| Recovery key (150 bits, 30 characters) | when backup is switched on | only on paper or wherever the person writes it | the backup file, and moving the account |
| Database key (256 bits, random) | first start | sealed by a key in the security chip | SQLCipher: messages, contacts, search index, sessions |
| File keys (one per file) | for each file | inside the encrypted database or message | AES-256-GCM-HKDF in segments of 64 KB |
| Vault key (one per vault) | when the vault is made | sealed twice: by the PIN (PBKDF2, 210 000 rounds) and by the security chip | the vault's own database and files |

## Messages

- **Agreement:** PQXDH, a combination of X25519 and Kyber-1024: recorded traffic stays closed even to a future quantum computer. **Afterwards** the Double Ratchet: a stolen key does not open earlier messages (forward secrecy), and after a few messages back and forth it does not open later ones either (post-compromise security).
- The library is Signal's own libsignal. This project adds no cryptography of its own to it.
- Contents are padded to multiples of 160 bytes, so that their length says little.
- **Safety numbers.** Two people can compare a number or scan a code. If the key of a *verified* person changes, messages to them wait until you agree. If the key of a person who was not verified changes, the chat says so.
- All phones of one account share the identity key. A linked phone must show the same six digits as the first one, which stops somebody in between from slipping in their own keys.

## Files

Each file has its own random key and is encrypted while it is written. The relay stores the same encrypted bytes and deletes them after 30 days (adjustable). A file whose bytes were changed is refused when it is opened. Pictures are sent without place, camera and time data unless "as a file" is chosen.

## Calls

DTLS-SRTP between the phones. The fingerprints that decide who is at the other end travel inside encrypted messages, so the relay cannot put itself in between. "Hide my internet address in calls" sends the packets through the relay, so the other person does not see your address; the relay still sees only encrypted packets.

## Vault

The vault opens only with its PIN *and* this phone's security chip: copying the files to a computer and trying all PINs there does not work. The first four wrong PINs are free, after that the waiting time starts at 30 seconds and doubles. A second PIN can open a second, separate vault; both always exist on the storage and look the same, so the files do not tell whether a second one is in use. This hides. It is not stronger encryption, and it does not help against somebody who watches you use it.

## Deleting

Deleting destroys the key of a file and the row of a message (SQLite `secure_delete`). Flash storage may keep old blocks for a while, but without the key they are noise. A deleted message is also removed on the other phones; somebody may have made a photo of the screen before.

## Signing in

There is no password that could be guessed or stolen. The server gives out a random number, valid once and for a short time, and the phone signs it with the key in its chip. The session token lives 24 hours at most and the server stores only its hash. After a restore all earlier phones of the account are signed out.

## Transport

TLS 1.2 or newer. With a domain the certificate comes from Let's Encrypt. Without one the server makes its own, and the invitation carries its fingerprint (SHA-256 of the public key): the app accepts exactly that server and no other, which is stricter than the usual web rules. Android's network security configuration forbids plain HTTP for the whole app and ignores certificates that somebody added to the phone.

## On the phone

App lock with fingerprint, face or phone PIN; screenshots can be blocked, and are always blocked in the vault and on view-once photos; notifications show who wrote, not what, and on the lock screen neither, unless the person changes it; Android's cloud backup is switched off for this app; the keyboard is asked not to learn (private keyboard); other apps can hand files to the app but cannot make it send its own; logs contain no names, texts or keys.

## The relay

Runs as an own user without rights, writes only to its folder, checks and limits every request, stores no internet addresses in its database and no contents in its log. Attachment names, group names and profile pictures are encrypted, so it does not have them.

## What the relay does learn

Handles and random ids of accounts; which account sends to which, when, and roughly how much; the internet address of a connected phone while it is connected; the day a phone was last there; moves in games. See [THREAT_MODEL.md](THREAT_MODEL.md).
