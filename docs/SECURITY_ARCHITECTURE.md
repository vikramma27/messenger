# Security architecture

What protects what, exactly, and what does not. This product has **not been audited** by an outside firm.

## Keys

| Key | Made | Kept | Used for |
|---|---|---|---|
| Identity key (X25519/Ed25519) | on the first phone | encrypted database; copied to linked phones over a channel with a fresh key | who an account is; the safety number |
| Signed prekey, Kyber-1024 prekeys, one-time prekeys | on each phone, renewed | encrypted database | starting sessions (PQXDH) |
| Session keys | Double Ratchet, a new one for each message | encrypted database | message contents |
| Device sign-in key (P-256) | in the phone's security chip, cannot be read out | Android Keystore | proving to the service which phone is asking |
| Recovery key (150 bits, 30 characters) | when backup is switched on | only on paper or wherever the person writes it | the backup file, and moving the account |
| Code of the copy in Google Drive (6 digits) and the half of the service (256 bits, random) | when that copy is switched on | the code only in the person's head; the half at the service | the recovery key beside the copy, see below |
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

Each file has its own random key and is encrypted while it is written. Files over 100 MB (up to 2 GB) go straight from phone to phone and never touch the service; the two phones then see each other's internet address, and with "Hide my internet address" on the app asks first. Of all others the service stores the same encrypted bytes and deletes them as soon as every phone they were sent to has them, after 30 days at the latest (`BLOB_DAYS`). A phone that needs an old file asks the others of the chat inside encrypted messages; a phone answers only members of that chat who name the right checksum, and never for photos to be seen once or deleted messages. A file whose bytes were changed is refused when it is opened. Pictures are sent without place, camera and time data unless "as a file" is chosen.

## Calls

DTLS-SRTP between the phones. The fingerprints that decide who is at the other end travel inside encrypted messages, so the service cannot put itself in between. "Hide my internet address in calls" sends the packets through a TURN relay (ExpressTURN; the voices of a call of two that finds no way go over a small reserve at Metered), so the other person does not see your address. The relay sees the addresses of both phones and when they talk, and only encrypted packets. The app forces relayed routes when this is on. When the service has no relay, the option is greyed out, and a call with it switched on is not made at all and says why, rather than giving the address away.

## Recorded calls

A person can record calls on their own phone (Decision 44). The others in the call are not told: not by a signal, not by a sign. The app and the website say so.

The file lies in shared storage (`Documents/Wagtongue/Recordings`) so that it outlives the app, therefore nothing in it can be read there. Each file has a random key of 256 bits. Everything is written in records of about a second, each sealed with AES-256-GCM before it reaches the storage; the number of the record and the file's own mark are part of the seal, so records can neither be changed nor moved, nor taken from another file. A damaged record is left out and stays silent. The name of the file says only day and time.

The key of a file stands in the encrypted database and, sealed with a key made from the recovery key (HKDF-SHA-256), in the file itself. So a new installation with the recovery key finds and opens the recordings again. Without a recovery key only this installation can open them, and the page says so. When a recovery key is made or changed, each file gets a further sealed copy of its key; an older recovery key goes on opening the files it opened before.

Nothing about a recording is sent to the service, to Google Drive or to the people in the call. "Save as ordinary file" and "Share" unseal while they write, straight to the place the person chose, after a warning.

## Vault

The vault opens only with its PIN *and* this phone's security chip: copying the files to a computer and trying all PINs there does not work. The first four wrong PINs are free, after that the waiting time starts at 30 seconds and doubles. A second PIN can open a second, separate vault; both always exist on the storage and look the same, so the files do not tell whether a second one is in use. This hides. It is not stronger encryption, and it does not help against somebody who watches you use it.

Erasing the chats, because they are damaged or this phone was signed out, leaves the vault where it is, behind its PIN: it is in no backup. It goes with the account when that is deleted, and with the app. If the list of what is in the vault is lost, its files are kept.

## The copy in Google Drive

By choice, and only with a Google account the person picks. The app asks Google for one permission, `drive.file`: it sees the files that it put there itself, and no other. They lie in an ordinary folder that the person sees, may rename and may move; folder and files are found by a mark. What the person deletes there is copied again as long as the phone still has it. The phone speaks to Google directly, the service is not on the way.

What lies there: `chats-<time>`, the backup file without attachments, locked with the recovery key, the last two of them; `f-<name>`, each photo, video, recording and file once, encrypted under its own key that stands only inside the chats, named by a keyed hash (HMAC-SHA-256, the key stands in the chats); and `key`, the recovery key itself, locked. Not there: the vault, photos to be seen once, messages that disappear, status.

The lock of `key` is made of two parts. A code of six digits has only a million forms, so the code alone would protect nothing against somebody who holds the copy. Therefore: PBKDF2 (600,000 rounds) over the code gives a value from which come a proof, shown to the service, and one part of the lock; the other part is 256 random bits that only the service holds. The service gives them out for the right proof only, and after ten wrong ones never again; the person sees how many were tried.

- Google alone, or a thief in the Google account: misses the half; ten tries at the service, then nothing.
- The service alone: has a random number and a proof. It has no copy, no code and no recovery key, and cannot find the copy.
- Both together, against the person: a million codes at 600,000 rounds each can be tried in days. Who fears that uses a folder and the recovery key instead.
- The recovery key opens the copy without code and service.

What Google learns: that this account uses the app, how much lies there and when it changes. What the app put there is deleted when the copy is switched off with "Delete it from my Drive" or the account is deleted; the permission is handed back.

**The copy at Blomp** (or another cloud) is made of the same files in the same locks. The way in is the e-mail address and the password of the account there: the password is asked for by the app, kept on the phone sealed with a key of the Android Keystore, and goes only to `authenticate.blomp.com`. What comes back is a token for some time; it stays in memory. Blomp names the address of its files itself, so the app does not simply believe it: only https counts, the address has to answer as Swift before the token goes there, and otherwise Blomp's known address is used or nothing. The app follows no redirect. In the container of the account it asks only for what begins with its own folder. A password that is refused is not tried again and again, or the account would be locked.

**A new account at Blomp** is opened by the person on Blomp's own page. The app makes the password (20 signs from `SecureRandom`), puts it on the clipboard marked as sensitive, and opens the page; it neither fills in nor sends the form. Until Blomp lets the account in, at most seven days, the address and the password wait in a file sealed with the same key of the Android Keystore, outside every backup of Android. The app then asks at Blomp on each return and at most fifteen times while the page is open, never within twenty seconds of the last time, and stops when Blomp says "locked". Every person has an account of their own: no account of ours is in the app (`scripts/checks/everybody_has_an_own_blomp.py`).

**The chats at two places.** With the copy at Blomp the card `key` and the last two `chats-` can lie in the person's Google Drive as well. Both cards are the same, so the ten tries at the service count for both together. Two places can each see the size and the times of the chats; neither can read them.

## Deleting

Deleting destroys the key of a file and the row of a message (SQLite `secure_delete`). Flash storage may keep old blocks for a while, but without the key they are noise. A deleted message is also removed on the other phones; somebody may have made a photo of the screen before.

Who deletes the account says goodbye to the contacts. That message, which holds nothing else, waits at the service for a phone that is off for up to seven days; all other messages of the account that still wait are deleted at once.

## Signing in and signing up

There is no password that could be guessed or stolen. Making an account needs no invitation, phone number or e-mail: the phone asks for a challenge tied to its internet address and finds a proof of work (SHA-256 with 16 leading zero bits) that names the chosen handle; the service accepts each challenge once and at most 20 accounts per address and day. This slows down mass sign-up; it does not prove that a person is real. To sign in, the service gives out a random number, valid once and for a short time, and the phone signs it with the key in its chip. The session token lives 24 hours at most and the service stores only its hash. After a restore all earlier phones of the account are signed out.

## Transport

TLS 1.2 or newer, as Cloudflare offers it, with public certificates. The app has one address built in and pins no key by default: it trusts the certificate authorities of Android's system store and nothing that somebody added to the phone. Android's network security configuration forbids plain HTTP for the whole app. A test build can pin a key (`-PserverPin`). This is the usual web protection; it is weaker than the pinned key used in the first design (see [DECISIONS](DECISIONS.md), 3 and 21). Cloudflare ends the TLS connection, so it sees the sealed envelopes, their sizes and times, and the internet addresses.

## On the phone

App lock with the phone's own lock (fingerprint, face, PIN, pattern, password) or with a code of the app's own; screenshots can be blocked, and are always blocked in the vault and on view-once photos; notifications show who wrote and what, unless the person chooses "Who" or "Nothing"; on the lock screen the phone's own setting decides whether that can be read; a hidden chat never shows either; Android's cloud backup is switched off for this app; the keyboard is asked not to learn (private keyboard); other apps can hand files to the app but cannot make it send its own; logs contain no names, texts or keys.

**The app's own code** is for people whose phone PIN is known to others. The phone keeps a random salt and a value made from the code with PBKDF2 (210,000 rounds) and a secret in the security chip, in a file that no backup contains; the code itself is nowhere. After four wrong tries each further one costs a wait of 30 seconds, doubling up to about an hour. The wait is counted with the clock that runs since the phone was switched on, so neither setting the clock nor a restart shortens it; the vault's PIN follows the same rule. While a code is set, it is also asked for hidden chats, the recovery key, linking a device and deleting the account. A fingerprint can stand in for it; its key in the chip dies when a finger is added to the phone, so knowing the phone's PIN is not a way in. Limits: the code guards the screen, it does not encrypt (the key in the chip does that, see "Keys"); nobody can reset it, so a forgotten code means removing the app's data and restoring the backup.

## New versions of the app

The app reads one public file at GitHub (`update.json`, beside the installer of the newest release). GitHub sees the internet address and which file was asked for, nothing about the person. The installer that follows must have the size and the SHA-256 of that file, the name of this app, a higher number, and the signature this app carries itself; anything else is deleted. Android checks the signature once more by itself and refuses an installer of another maker. So somebody who takes over the releases can keep people from new versions, but cannot put a foreign app over this one without the signing key.

## What two people do together

The listening room, captions, the silent SOS, support, patches, greetings, the word chain and a status for one person travel as encrypted messages or as encrypted call signals. The service sees that something went from one account to another, not what it was.

- *Listening room.* The song goes as an ordinary encrypted file. Each phone plays its own copy. The queue travels as encrypted messages; signs and short words go as fleeting encrypted signals and are never stored. What the other phone sends is judged: how many, how long, whose name, which song.
- *Captions.* Understood on the phone that reads, from the voice that arrives there. They begin only after the other phone has said that it shows a sign for it, and the words are gone with the call.
- *Voice messages as text, and speaking to the assistant.* Written down on this phone. With the language pack nothing goes out, and the unpacked sound is only in memory. The microphone is open only while the page says so. The text of a voice message is held in memory until the app ends, and never stored.
- *Silent SOS.* One encrypted message to each chosen person, then the place as an ordinary message of a place, if that is wished. Whom somebody chose stays on the phone and in the backup. It needs a network; it is no emergency call.
- *Old profile pictures.* Kept only while the other person allows it. Taking it back deletes them in every unchanged app; a photo of the screen cannot be prevented.

## The service

Runs in Cloudflare's sandbox, checks and limits every request, keeps internet addresses only for limits: per-minute counts in memory, and one row per address (IPv6 as its /64 part) with the number of sign-ups of the day, which is deleted after a day or two. It logs no contents. Attachment names, group names and profile pictures are encrypted, so it does not have them. The optional admin door is off unless the secret `ADMIN_TOKEN` exists; it compares the token in constant time. The owner's numbers have a key of their own, worked out from that token by HMAC-SHA-256: it opens the sums and no other door, the token cannot be worked out from it, and with a token short enough to be guessed the numbers stay closed. A new `ADMIN_TOKEN` ends the old link.

## What the service and others learn

The service: handles and random ids of accounts; the model name of each phone and the address under which Google wakes it; which account sends to which, when, and roughly how much; the internet address of a request while it is made; the day a phone was last in touch; unless "Online and last seen" is off, the moment the app was last left and which contacts may know it (one time for each phone, no history); if "On another call" is on, until when that person is in a call, never which one or with whom; and sums of that for each day without any account; moves in games and the scores between two people, and which hidden words of Hushword an account has met (one bit each, no times, no partners). Cloudflare, which runs it: the same, and its own request logs. Google, unless "Without Google" is on: that a phone was woken, and when. Google, when the copy in Google Drive is on: that this account uses the app, the size of the encrypted files and when they change. OpenStreetMap, only when "Maps" is on: the map area looked at, the text typed into the place search, and the phone's internet address. The relays ExpressTURN and Metered, when a call asks for them: the addresses of the phones and when they talk. Cloudflare's STUN: the address of a phone that looks for a way for a call or a large file. Blomp or another cloud, when the copy lies there: the account, the size of the files and when they change. Hugging Face and GitHub, only when somebody looks at the language models or loads one, or the language file for spoken answers: the address and which file. A website, only when link previews are on: the address of the phone that writes the link. See [THREAT_MODEL.md](THREAT_MODEL.md).

## Things that wait on the phone

A scheduled message (table `Later`) and its attachments stay on the phone, in the encrypted database and the encrypted file store, until their time; nothing about them reaches the service before they are sent. A wake-up (table WakeUp) lies in the encrypted database too; the plan and the answer travel as normal encrypted messages. Only the time of the next one, which round it is and when somebody said they are awake lie outside it, where Android can read them before the first unlocking after a restart: no name and no word. A spoken answer is understood on the phone and not kept. A position or a live location is a normal end-to-end encrypted message.
