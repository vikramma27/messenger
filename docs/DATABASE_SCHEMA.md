# Database schema

Databases: the service's (SQLite in Durable Objects), the app's and the vault's (SQLite inside SQLCipher). The app's tables are listed from the schema files that Room exports at every build (`android/core/schemas`).

## Service

Two kinds of Durable Object, each with its own SQLite database (`cloud/src/store.ts`, `files.ts`). All tables are `WITHOUT ROWID`; the only secondary indexes are `accounts_handle` (unique), `blobs_owner` and `halves_account`. Migrations are the list `migrations` in `store.ts` (now ten steps); a new step is added at the end, an old one never changes. No plain contents, no names; internet addresses only in `signups`.

**`Home` (one object)**

- **settings** — keys of the service and counters. Columns: `k`, `v`. Rows: `mac_key`, `housekeep`, `count_day` (the day that is being counted), `blob_bytes` (all files together), `schema` (how many steps were taken), `turn_grants`, `express_grants` and `reserve_grants` (`YYYY-MM:count`, one for each relay), `reserve_ready` (the credential of Metered that is ready), `turn_fault` (when a relay last refused, and why), `sent:<account>` (`day|count` of messages and other writing today, in tenths), `words:<account>` (which hidden words of Hushword the account has met: one bit for each word and round, a few hundred bytes, no times and no partners; deleted with the account), `words` (for each hidden word whether it is open or waiting, and its counters), `wake_refused` (Google does not take the key)
- **accounts** — random id, handle, public keys. Columns: `id`, `handle`, `identity_key`, `recovery_key`, `discoverable`, `admin`, `next_device`, `created`
- **devices** — the phones of an account; the day last in touch, not the time: `seen_day` in UTC (the apps show it), `here_day` in India (the owner's numbers); written once a day; `can`: 1 when its app takes groups of more than fifty people. Columns: `account`, `id`, `name`, `auth_key`, `registration_id`, `signed_prekey`, `kyber_prekey`, `token_hash`, `token_expires`, `created`, `seen_day`, `here_day`, `can`
- **days** — the owner's sums of each day that is over, without any account; kept for two years. Columns: `day` (India's, counted from 1970), `accounts`, `fresh`, `today`, `week`, `month`, `phones`
- **prekeys** — one list row for each device and kind. Not in the locked backup: a key used once must never come back, the phones bring new ones. Columns: `account`, `device`, `kind`, `data`
- **messages** — sealed envelopes that wait for a phone; deleted when it confirms or after 30 days. Columns: `account`, `device`, `id`, `sender`, `sender_device`, `guid`, `kind`, `body`, `ts`, `expires`
- **blobs** — which files exist and who owns them (the bytes are in `Files`). Columns: `id`, `owner`, `size`, `complete`, `created`, `due` (the phones that were told about it and do not have it yet, as short marks; empty: nobody was told, it stays until it expires)
- **blob_day** — bytes uploaded today per account. Columns: `owner`, `day`, `bytes`
- **invites** — open invitations. Columns: `code`, `creator`, `uses_left`, `admin`, `expires`
- **rooms** — running games. Columns: `id`, `data`, `updated`
- **duels** — head-to-head scores, one row for each side and game. Columns: `me`, `other`, `kind`, `won`, `lost`, `drawn`, `past`, `at`. Removed on both sides with either account
- **wake** — where Google can wake a phone, one row for each device. Columns: `account`, `device`, `address`, `at`. Removed with the device or the account, when Google no longer knows the address, and by `DELETE /v1/wake`.
- **seen** — when a person last had the app on the screen of a phone, one row for each device. Columns: `account`, `device`, `at`, `named` (the contacts who may know). No row for somebody who hides "Online and last seen"; removed with the device or the account. Not part of the backup.
- **busy** — until when a phone says that its person is in another call, never which call; one row for each device whose person lets it be known, `until` 0 when there is no call. Columns: `account`, `device`, `until`. No row for somebody who has not turned it on; removed with "Online and last seen", the device or the account. Not part of the backup.
- **phone** — the phone number by which an account lets itself be found, as a keyed hash; only while its person has switched that on. Nobody has proven it. Columns: `account`, `n`.
- **sought** — how many numbers an account looked for on a day, so that nobody tries out all numbers there are. Columns: `account`, `day`, `n`.
- **halves** — for the copy in a person's own cloud: one random half of the lock, given out only for the right code, after ten wrong ones never again. Neither the code nor the recovery key can be worked out from it. At most 3 for each account, the oldest goes. Columns: `id`, `account`, `proof`, `half`, `wrong`, `at`. Removed with the account and by `DELETE /v1/halves`
- **pairs** — boxes for linking a phone. Columns: `id`, `made`, `new_note`, `old_note`
- **used_nonces** — login and sign-up numbers already used. Columns: `n`, `exp`
- **signups** — accounts made today from one internet address (IPv6 as /64), removed after a day or two. Columns: `addr`, `day`, `n`

**`Files` (16 objects)**

- **blobs** — Columns: `id`, `created`, `size`, `received`
- **chunks** — the bytes in rows of at most 1 MiB. Columns: `id`, `idx`, `data`

## App (version 8; Room makes the steps from versions 1 to 7 by itself)

- **Kv** — own account, settings, small notes of the app (among them `attic`: the lock and the names of the copy in the person's own cloud, also part of that copy, never given to a linked phone; `signup`: a sign-up whose answer has not come yet, `look/<chat>/<part>`: when a look of a chat was last changed, so that of two linked phones the later change wins part by part; `card`: when this phone last told its own name and picture; `left`: the account this phone was signed out of, whose chats are still here; `gapOf/<pairing>` and `gap/<pairing>/<number>`: what happened while another phone was being linked and has not reached it yet, deleted once it has): `k`, `v`. Key: k
- **Contact** — people: name, key, state of the connection: `id`, `name`, `handle`, `about`, `avatar`, `alias`, `note`, `favourite`, `labels`, `bond`, `verified`, `changedAt`, `profileAt`, `seenAt`, `hello`, `hideStory`, `mark` (colour and hand-drawn sign). Key: id
- **Chat** — people and groups you talk to, with their settings: `id`, `kind`, `title`, `about`, `avatar`, `pinned`, `mutedUntil`, `archived`, `locked`, `markedUnread`, `unread`, `mentions`, `lastAt`, `lastId`, `draft`, `timer`, `until`, `rev`, `left`, `folder`, `dye` (colour chosen on this phone), `hue` (the group's own colour), `tone` and `toneRound` (a sound of its own, and how often it was changed), `creator` (who made the group), `everyone` (who may name everybody at once, and whether only admins write). Key: id
- **InFolder** — which chat is in which folder; a chat may be in several: `chat`, `folder`. Key: chat, folder
- **Member** — who is in a group: `chat`, `who`, `admin`. Key: chat, who
- **Message** — one row per message, story and note in a chat: `id`, `guid`, `chat`, `sender`, `mine`, `at`, `kind`, `body`, `extra`, `reply`, `state`, `read`, `edited`, `deleted`, `starred`, `forwarded`, `timer`, `expiresAt`, `pinned`, `pinUntil` (when the pin ends by itself), `away` (deleted for me at this time, still to be had back for a moment). Key: id
- **Later** — scheduled messages that wait for their time; attachments hang on `guid` in FileRow: `guid`, `chat`, `at`, `body`, `extra`, `reply`, `made`, `failed`. Key: guid
- **MessageText** — full-text search index over the messages: `body`
- **FileRow** — attachments: key, hash, where the encrypted bytes are: `id`, `message`, `kind`, `mime`, `size`, `name`, `width`, `height`, `millis`, `wave`, `thumb`, `blob`, `key`, `hash`, `path`, `state`, `once`, `opened`. Key: id
- **Ask** — a file the other phones were asked for: `file`, `at`, `asked`, `yes`, `no`, `source`, `since`. Key: file
- **Held** — files the service may forget, until it has confirmed: `blob`, `everywhere`. Key: blob
- **Reaction** — emoji reactions: `message`, `who`, `emoji`, `at`. Key: message, who
- **Receipt** — who has got and read a message in a group: `message`, `who`, `delivered`, `read`. Key: message, who
- **OldText** — earlier versions of edited messages: `id`, `message`, `body`, `at`. Key: id
- **Ballot** — votes in polls: `message`, `who`, `picks`. Key: message, who
- **Outbox** — what still has to be sent: `id`, `guid`, `wire`, `packet`, `targets`, `ttl`, `chat`, `shows`, `ready`, `tries`, `nextAt`, `again` (an old file for one phone). Key: id
- **Sent** — plain contents of the last 3 days, to send again when decryption failed: `wire`, `guid`, `packet`, `targets`, `chat`, `at`. Key: wire
- **Parked** — messages of a group this phone does not know yet: `id`, `group`, `who`, `packet`, `at`. Key: id
- **PeerDevice** — the phones of the people you write to: `account`, `device`, `registration`. Key: account, device
- **SessionRow** — Signal sessions: `account`, `device`, `record`. Key: account, device
- **KeyRow** — prekeys of this phone: `type`, `id`, `record`, `at`, `last`. Key: type, id
- **IdentityRow** — public identity keys of others: `account`, `key`. Key: account
- **CallRow** — call history: `id`, `chat`, `caller`, `mine`, `video`, `startedAt`, `answeredAt`, `endedAt`, `end`, `seen`. Key: id
- **Story** — status posts of the last hours: `guid`, `who`, `at`, `expiresAt`, `text`, `style`, `seen`. Key: guid
- **StoryViewer** — who has seen your status: `story`, `who`, `at`. Key: story, who
- **Folder** — chat folders: `id`, `name`, `position`. Key: id
- **ListRow** — shared lists and notes: `id`, `chat`, `title`, `at`, `gone`, `kind` (list, things to do, wishes, note), `body`, `bodyAt`, `bodyWho` (the text of a note, when and by whom), `versions` (its last versions), `other`, `otherWho`, `otherAt` (what somebody else wrote at the same time, kept beside it). Key: id
- **ListItem** — their entries: `id`, `list`, `text`, `done`, `position`, `at`, `who`, `gone`, `doneAt` (when it was ticked off). Key: id
- **Reminder** — reminders about messages: `id`, `text`, `at`, `chat`, `message`, `done`, `missed` (it was due while the phone could not show it). Key: id
- **Nudge** — reminders of a chat that ring for the people in it: `id`, `chat`, `text`, `people`, `times`, `repeat`, `days`, `start`, `end`, `at`, `maker`, `who` (changed it last), `gone`, `made`; on this phone only: `next` (when it rings here), `slot` (for which time of day), `rang` (the last one that rang), `off`, `snooze`. Key: id
- **NudgeSeen** — what the others' phones said about such a reminder: `nudge`, `who`, `seen`, `slot`, `state`, `stateAt`, `flags`, `zone`, `offset`, `at`. Key: nudge, who
- **WakeUp** — a wake-up between two people, or one's own: `id`, `chat`, `maker` (who wakes), `sleeper`, `minute`, `repeat`, `days`, `start`, `kind`, `text`, `voice` (the message with the recording), `at`, `gone`, `made`, `yes` (asked, agreed, refused), `state`, `stateAt`, `stateSlot`, `until`, `flags`, `zone`, `offset`, `said` (what the sleeper's phone last told), `steps`, `shares` (the morning list and whether the other one sees it); on the phone that rings only: `here`, `next`, `slot`, `rang`, `step`, `round`, `naps`, `napped`. Key: id
- **Trace** — what the suggested words noted: the time zone since a moment, the place of an own message, what was offered, taken, changed or refused (as marks, never the words), since when anything is learned. At most about 5,000 rows, in no copy: `id`, `kind`, `at`, `chat`, `message`, `what`, `place`, `fresh`. Key: id
- **Spot** — places without names, at most 40, only after the person said yes, in no copy: `id`, `lat`, `lon`, `since` (last arrival), `seen`, `wide` (known only roughly). Key: id
- **Recording** — recorded calls; the sealed file lies outside (`uri`, its name `file`), its key here (`secret`). Not in any copy, see decision 44: `id`, `call`, `chat`, `title`, `grouped`, `uri`, `file`, `secret`, `startedAt`, `millis`, `video`, `people`, `state`, `star`, `name`, `note`, `bytes`, `wave`, `heard`, `sealedFor`, `torn`. Key: id
- **WalkDay** — the person's own steps, only on this phone and in their own encrypted copy, never sent: `day` (since 1970, from 5:00 to 5:00; the whole day is shown from midnight to midnight, put together from two of them), `quarters` (for each of its 96 quarters of an hour the steps, the seconds walked, how much of it is known and whether it was spread evenly). What the person said about themselves and the last look at the counter lie in Kv (`walk`, `walk/mark`), and how far the step recorder has been taken over (`walk/check`). Key: day

## Vault (version 1)

- **VaultItem** — files and notes in the vault: `id`, `kind`, `folder`, `title`, `body`, `mime`, `size`, `path`, `key`, `width`, `height`, `millis`, `thumb`, `pinned`, `createdAt`, `changedAt`. Key: id
- **VaultFolder** — its folders: `id`, `name`. Key: id

## Changes

- **App:** Room migrations. A new version needs an `AutoMigration` (or a `Migration` where Room cannot work it out) and its schema file; `TakeOverTest` opens a database of every stored version; destructive migration is never switched on, so a missing one stops the build's tests and not the person's data.
- **Service:** add one entry at the end of `migrations` in `store.ts`; never change an old one. Backups of the service are optional (see [INFRASTRUCTURE](INFRASTRUCTURE.md#backups)).
- **Backup files** carry their own format number and are read table by table, so a newer app opens older files.
