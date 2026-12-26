// The tables of the stored part, as steps from an empty store to the present one.
// The service is in use: never change a step that is here, add a new one at the end.
export const migrations: string[] = [
  `CREATE TABLE settings (k TEXT PRIMARY KEY, v BLOB NOT NULL) WITHOUT ROWID;
  CREATE TABLE accounts (
    id TEXT PRIMARY KEY,
    handle TEXT NOT NULL COLLATE NOCASE,
    identity_key BLOB NOT NULL,
    recovery_key BLOB NOT NULL,
    discoverable INTEGER NOT NULL DEFAULT 0,
    admin INTEGER NOT NULL DEFAULT 0,
    next_device INTEGER NOT NULL DEFAULT 2,
    created INTEGER NOT NULL
  ) WITHOUT ROWID;
  CREATE UNIQUE INDEX accounts_handle ON accounts(handle);
  CREATE TABLE devices (
    account TEXT NOT NULL,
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
  CREATE TABLE prekeys (
    account TEXT NOT NULL, device INTEGER NOT NULL, kind TEXT NOT NULL, data TEXT NOT NULL,
    PRIMARY KEY (account, device, kind)
  ) WITHOUT ROWID;
  CREATE TABLE messages (
    account TEXT NOT NULL, device INTEGER NOT NULL, id INTEGER NOT NULL,
    sender TEXT NOT NULL, sender_device INTEGER NOT NULL,
    guid TEXT NOT NULL, kind TEXT NOT NULL,
    body BLOB NOT NULL, ts INTEGER NOT NULL, expires INTEGER NOT NULL,
    PRIMARY KEY (account, device, id)
  ) WITHOUT ROWID;
  CREATE TABLE blobs (
    id TEXT PRIMARY KEY, owner TEXT NOT NULL, size INTEGER NOT NULL,
    complete INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL
  ) WITHOUT ROWID;
  CREATE INDEX blobs_owner ON blobs(owner, size);
  CREATE TABLE blob_day (owner TEXT PRIMARY KEY, day INTEGER NOT NULL, bytes INTEGER NOT NULL) WITHOUT ROWID;
  CREATE TABLE invites (
    code TEXT PRIMARY KEY, creator TEXT, uses_left INTEGER NOT NULL,
    admin INTEGER NOT NULL DEFAULT 0, expires INTEGER NOT NULL
  ) WITHOUT ROWID;
  CREATE TABLE rooms (id TEXT PRIMARY KEY, data TEXT NOT NULL, updated INTEGER NOT NULL) WITHOUT ROWID;
  CREATE TABLE pairs (id TEXT PRIMARY KEY, made INTEGER NOT NULL, new_note BLOB, old_note BLOB) WITHOUT ROWID;
  CREATE TABLE used_nonces (n TEXT PRIMARY KEY, exp INTEGER NOT NULL) WITHOUT ROWID;
  CREATE TABLE signups (addr TEXT PRIMARY KEY, day INTEGER NOT NULL, n INTEGER NOT NULL) WITHOUT ROWID;`,
  // due: the phones that were told about a file and do not have it yet. Empty: nobody was told, it stays until it expires.
  `ALTER TABLE blobs ADD COLUMN due TEXT NOT NULL DEFAULT '';`,
  // head to head: one row for each side, so that each person's scores lie together
  `CREATE TABLE duels (me TEXT NOT NULL, other TEXT NOT NULL, kind TEXT NOT NULL, won INTEGER NOT NULL, lost INTEGER NOT NULL, drawn INTEGER NOT NULL,
    past TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY (me, other, kind)) WITHOUT ROWID;`,
  // the business board game is gone, and with it its tables and its scores
  `DELETE FROM duels WHERE kind = 'santhai'; DELETE FROM rooms WHERE data LIKE '%"kind":"santhai"%';`,
  // where Google can wake a phone whose own line is closed (an FCM registration); one per phone, gone with the phone
  `CREATE TABLE wake (account TEXT NOT NULL, device INTEGER NOT NULL, address TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY (account, device)) WITHOUT ROWID;`,
  // one half of what opens the copy a person keeps in their own cloud; given out for the right code only, and gone after ten wrong ones
  `CREATE TABLE halves (id TEXT PRIMARY KEY, account TEXT NOT NULL, proof BLOB NOT NULL, half BLOB NOT NULL, wrong INTEGER NOT NULL DEFAULT 0, at INTEGER NOT NULL) WITHOUT ROWID;
  CREATE INDEX halves_account ON halves(account, at);`,
  // The owner's numbers. here_day: the last day in India on which this phone was in touch (seen_day is a UTC day, and the apps show it).
  // days: the sums of each day that has ended, without any account.
  `ALTER TABLE devices ADD COLUMN here_day INTEGER NOT NULL DEFAULT 0;
  UPDATE devices SET here_day = seen_day;
  CREATE TABLE days (day INTEGER PRIMARY KEY, accounts INTEGER NOT NULL, fresh INTEGER NOT NULL, today INTEGER NOT NULL,
    week INTEGER NOT NULL, month INTEGER NOT NULL, phones INTEGER NOT NULL) WITHOUT ROWID;`,
  // Circles (switched off, see docs/audits/EDGES-BIGGROUPS.md): a larger group, as far as the service knows it. One encrypted copy of a message lies here once, however many get it.
  // can: 1 when the app on this phone knows circles; an older one gets a copy of its own. roll: who holds a seat, with their phones, and who
  // may take one away. places: how far each phone has come. marks: sealed by the phones, what each has read. wake: when a wave of wake-ups goes on.
  `ALTER TABLE devices ADD COLUMN can INTEGER NOT NULL DEFAULT 0;
  CREATE TABLE circles (id TEXT PRIMARY KEY, version INTEGER NOT NULL, roll TEXT NOT NULL, last INTEGER NOT NULL DEFAULT 0,
    places TEXT NOT NULL DEFAULT '{}', marks TEXT NOT NULL DEFAULT '{}', wake INTEGER NOT NULL DEFAULT 0, wave TEXT NOT NULL DEFAULT '{}') WITHOUT ROWID;
  CREATE INDEX circles_wake ON circles(wake) WHERE wake > 0;
  CREATE TABLE seats (account TEXT NOT NULL, circle TEXT NOT NULL, PRIMARY KEY (account, circle)) WITHOUT ROWID;
  CREATE TABLE casts (circle TEXT NOT NULL, id INTEGER NOT NULL, sender TEXT NOT NULL, sender_device INTEGER NOT NULL, guid TEXT NOT NULL,
    body BLOB NOT NULL, skip TEXT NOT NULL DEFAULT '', parts INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (circle, id)) WITHOUT ROWID;
  CREATE TABLE parts (circle TEXT NOT NULL, id INTEGER NOT NULL, n INTEGER NOT NULL, data TEXT NOT NULL, PRIMARY KEY (circle, id, n)) WITHOUT ROWID;`,
];
