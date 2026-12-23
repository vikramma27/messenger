# Database schema

Three databases: the server's (SQLite), the app's and the vault's (SQLite inside SQLCipher). The app's tables are listed from the schema files that Room exports at every build (`android/core/schemas`).

## Server

`user_version` counts the steps in `schema.go`; each start applies the missing ones in one transaction. No plain contents, no names, no internet addresses.

- **settings** — TLS key, TURN secret, random salts. Columns: `k`, `v`
- **accounts** — who has an account: random id, handle, public keys. Columns: `id`, `handle`, `identity_key`, `recovery_key`, `discoverable`, `admin`, `next_device`, `created`
- **devices** — the phones of an account and their public keys; the day last seen, not the time. Columns: `account`, `id`, `name`, `auth_key`, `registration_id`, `signed_prekey`, `kyber_prekey`, `token_hash`, `token_expires`, `created`, `seen_day`
- **prekeys** — one-time public keys, removed when handed out. Columns: `account`, `device`, `kind`, `id`, `data`
- **messages** — sealed envelopes that wait for a phone; deleted when it confirms. Columns: `id`, `account`, `device`, `sender`, `sender_device`, `guid`, `kind`, `body`, `ts`, `expires`
- **blobs** — sealed files (the bytes are in `blobs/`), deleted after 30 days. Columns: `id`, `owner`, `size`, `received`, `created`
- **invites** — open invitations. Columns: `code`, `creator`, `uses_left`, `admin`, `expires`
- **rooms** — running games. Columns: `id`, `data`, `updated`

## App (version 1)

- **Kv** — own account and settings: `k`, `v`. Key: k
- **Contact** — people: name, key, state of the connection: `id`, `name`, `handle`, `about`, `avatar`, `alias`, `note`, `favourite`, `labels`, `bond`, `verified`, `changedAt`, `profileAt`, `seenAt`, `hello`, `hideStory`. Key: id
- **Chat** — people and groups you talk to, with their settings: `id`, `kind`, `title`, `about`, `avatar`, `pinned`, `mutedUntil`, `archived`, `locked`, `markedUnread`, `unread`, `mentions`, `lastAt`, `lastId`, `draft`, `timer`, `until`, `rev`, `left`, `folder`, `wallpaper`. Key: id
- **Member** — who is in a group: `chat`, `who`, `admin`. Key: chat, who
- **Message** — one row per message, story and note in a chat: `id`, `guid`, `chat`, `sender`, `mine`, `at`, `kind`, `body`, `extra`, `reply`, `state`, `read`, `edited`, `deleted`, `starred`, `forwarded`, `timer`, `expiresAt`, `pinned`. Key: id
- **MessageText** — full-text search index over the messages: `body`
- **FileRow** — attachments: key, hash, where the encrypted bytes are: `id`, `message`, `kind`, `mime`, `size`, `name`, `width`, `height`, `millis`, `wave`, `thumb`, `blob`, `key`, `hash`, `path`, `state`, `once`, `opened`. Key: id
- **Reaction** — emoji reactions: `message`, `who`, `emoji`, `at`. Key: message, who
- **Receipt** — who has got and read a message in a group: `message`, `who`, `delivered`, `read`. Key: message, who
- **OldText** — earlier versions of edited messages: `id`, `message`, `body`, `at`. Key: id
- **Ballot** — votes in polls: `message`, `who`, `picks`. Key: message, who
- **Outbox** — what still has to be sent: `id`, `guid`, `wire`, `packet`, `targets`, `ttl`, `chat`, `shows`, `ready`, `tries`, `nextAt`. Key: id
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
- **ListRow** — shared lists: `id`, `chat`, `title`, `at`, `gone`. Key: id
- **ListItem** — their entries: `id`, `list`, `text`, `done`, `position`, `at`, `who`, `gone`. Key: id
- **Reminder** — reminders about messages: `id`, `text`, `at`, `chat`, `message`, `done`. Key: id

## Vault (version 1)

- **VaultItem** — files and notes in the vault: `id`, `kind`, `folder`, `title`, `body`, `mime`, `size`, `path`, `key`, `width`, `height`, `millis`, `thumb`, `pinned`, `createdAt`, `changedAt`. Key: id
- **VaultFolder** — its folders: `id`, `name`. Key: id

## Changes

- **App:** Room migrations. A new version needs a `Migration` and a test with `MigrationTestHelper`; destructive migration is never switched on, so a missing one stops the build's tests and not the person's data.
- **Server:** add one entry at the end of the list in `schema.go`; never change an old one. The installers make a backup before each update.
- **Backup files** carry their own format number and are read table by table, so a newer app opens older files.
