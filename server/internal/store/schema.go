package store

// migrations run in order, each exactly once, inside a transaction. Never edit
// one that has shipped: append a new one.
var migrations = []string{
	`CREATE TABLE settings (k TEXT PRIMARY KEY, v BLOB NOT NULL) WITHOUT ROWID;
	CREATE TABLE accounts (
		id TEXT PRIMARY KEY,
		handle TEXT NOT NULL UNIQUE COLLATE NOCASE,
		identity_key BLOB NOT NULL,
		recovery_key BLOB NOT NULL,
		discoverable INTEGER NOT NULL DEFAULT 0, -- found by handle only after the person allows it
		admin INTEGER NOT NULL DEFAULT 0,
		next_device INTEGER NOT NULL DEFAULT 2,
		created INTEGER NOT NULL
	) WITHOUT ROWID;
	CREATE TABLE devices (
		account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
		id INTEGER NOT NULL,
		name TEXT NOT NULL,
		auth_key BLOB NOT NULL,
		registration_id INTEGER NOT NULL,
		signed_prekey TEXT NOT NULL,
		kyber_prekey TEXT NOT NULL,
		token_hash BLOB,
		token_expires INTEGER NOT NULL DEFAULT 0,
		created INTEGER NOT NULL,
		seen_day INTEGER NOT NULL,
		PRIMARY KEY (account, id)
	) WITHOUT ROWID;
	CREATE UNIQUE INDEX devices_token ON devices(token_hash) WHERE token_hash IS NOT NULL;
	CREATE TABLE prekeys (
		account TEXT NOT NULL, device INTEGER NOT NULL,
		kind TEXT NOT NULL, id INTEGER NOT NULL, data TEXT NOT NULL,
		PRIMARY KEY (account, device, kind, id),
		FOREIGN KEY (account, device) REFERENCES devices(account, id) ON DELETE CASCADE
	) WITHOUT ROWID;
	CREATE TABLE messages (
		id INTEGER PRIMARY KEY AUTOINCREMENT,
		account TEXT NOT NULL, device INTEGER NOT NULL,
		sender TEXT NOT NULL, sender_device INTEGER NOT NULL,
		guid TEXT NOT NULL, kind TEXT NOT NULL,
		body BLOB NOT NULL, ts INTEGER NOT NULL, expires INTEGER NOT NULL,
		FOREIGN KEY (account, device) REFERENCES devices(account, id) ON DELETE CASCADE
	);
	CREATE UNIQUE INDEX messages_once ON messages(account, device, sender, sender_device, guid);
	CREATE INDEX messages_queue ON messages(account, device, id);
	CREATE INDEX messages_expiry ON messages(expires);
	CREATE TABLE blobs (
		id TEXT PRIMARY KEY,
		owner TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
		size INTEGER NOT NULL, received INTEGER NOT NULL DEFAULT 0,
		created INTEGER NOT NULL
	) WITHOUT ROWID;
	CREATE INDEX blobs_owner ON blobs(owner, created);
	CREATE TABLE invites (
		code TEXT PRIMARY KEY, creator TEXT, uses_left INTEGER NOT NULL,
		admin INTEGER NOT NULL DEFAULT 0, expires INTEGER NOT NULL
	) WITHOUT ROWID;
	CREATE TABLE rooms (
		id TEXT PRIMARY KEY, data TEXT NOT NULL, updated INTEGER NOT NULL
	) WITHOUT ROWID;`,
}
