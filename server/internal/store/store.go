// Package store is the server's only persistence: one SQLite file that holds
// everything a restore needs (including the TLS identity and the TURN secret).
package store

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	"database/sql"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"time"

	_ "modernc.org/sqlite" // pure Go driver, no C toolchain needed
)

var (
	ErrNotFound = errors.New("not_found")
	ErrTaken    = errors.New("handle_taken")
	ErrInvite   = errors.New("invite_invalid")
	ErrFull     = errors.New("quota_exceeded")
	ErrTooMany  = errors.New("too_many_devices")
	errMismatch = errors.New("mismatch")
)

const (
	MaxDevices    = 5
	MailboxLimit  = 10000
	MessageTTL    = 30 * 24 * time.Hour
	TokenLifetime = 24 * time.Hour
	dayMs         = 86400000
)

type Store struct{ db *sql.DB }

func Open(path string) (*Store, error) {
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return nil, err
	}
	dsn := "file:" + filepath.ToSlash(path) + "?_pragma=busy_timeout(5000)&_pragma=journal_mode(WAL)&_pragma=synchronous(NORMAL)&_pragma=foreign_keys(1)&_pragma=secure_delete(1)&_txlock=immediate"
	db, err := sql.Open("sqlite", dsn)
	if err != nil {
		return nil, err
	}
	// One connection serialises writers; every query here is short.
	db.SetMaxOpenConns(1)
	s := &Store{db}
	if err := s.migrate(); err != nil {
		db.Close()
		return nil, fmt.Errorf("database %s: %w", path, err)
	}
	_ = os.Chmod(path, 0o600)
	return s, nil
}

func (s *Store) Close() error { return s.db.Close() }

func (s *Store) migrate() error {
	var v int
	if err := s.db.QueryRow("PRAGMA user_version").Scan(&v); err != nil {
		return err
	}
	if v > len(migrations) {
		return fmt.Errorf("written by a newer version (schema %d, this program knows %d)", v, len(migrations))
	}
	for ; v < len(migrations); v++ {
		if err := s.tx(func(tx *sql.Tx) error {
			if _, err := tx.Exec(migrations[v]); err != nil {
				return err
			}
			_, err := tx.Exec(fmt.Sprintf("PRAGMA user_version=%d", v+1))
			return err
		}); err != nil {
			return fmt.Errorf("migration %d: %w", v+1, err)
		}
	}
	return nil
}

func (s *Store) tx(f func(*sql.Tx) error) error {
	tx, err := s.db.Begin()
	if err != nil {
		return err
	}
	if err := f(tx); err != nil {
		_ = tx.Rollback()
		return err
	}
	return tx.Commit()
}

// RandomID returns n random bytes as unpadded base64url.
func RandomID(n int) string {
	b := make([]byte, n)
	_, _ = rand.Read(b) // cannot fail since Go 1.24
	return base64.RawURLEncoding.EncodeToString(b)
}

func now() int64 { return time.Now().UnixMilli() }

func notFound(err error) error {
	if errors.Is(err, sql.ErrNoRows) {
		return ErrNotFound
	}
	return err
}

func collect[T any](r *sql.Rows, err error, scan func(*sql.Rows, *T) error) ([]T, error) {
	if err != nil {
		return nil, err
	}
	defer r.Close()
	out := []T{}
	for r.Next() {
		var x T
		if err := scan(r, &x); err != nil {
			return nil, err
		}
		out = append(out, x)
	}
	return out, r.Err()
}

func scanString(r *sql.Rows, x *string) error { return r.Scan(x) }

// ---- settings

func (s *Store) Setting(k string) ([]byte, error) {
	var v []byte
	err := s.db.QueryRow("SELECT v FROM settings WHERE k=?", k).Scan(&v)
	return v, notFound(err)
}

func (s *Store) SetSetting(k string, v []byte) error {
	_, err := s.db.Exec("INSERT INTO settings(k,v) VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=excluded.v", k, v)
	return err
}

// ---- accounts and devices

type Prekey struct {
	ID  int64  `json:"id"`
	Key string `json:"key"`
	Sig string `json:"sig,omitempty"`
}

type NewDevice struct {
	Name           string   `json:"name"`
	AuthKey        []byte   `json:"authKey"`
	RegistrationID int64    `json:"registrationId"`
	SignedPrekey   Prekey   `json:"signedPreKey"`
	KyberPrekey    Prekey   `json:"kyberPreKey"` // last resort key
	Prekeys        []Prekey `json:"preKeys"`
	KyberPrekeys   []Prekey `json:"kyberPreKeys"`
}

type Account struct {
	ID           string `json:"accountId"`
	Handle       string `json:"handle"`
	IdentityKey  []byte `json:"identityKey"`
	Discoverable bool   `json:"discoverable"`
	Admin        bool   `json:"admin"`
}

type Device struct {
	ID      int64  `json:"id"`
	Name    string `json:"name"`
	Created int64  `json:"created"`
	SeenDay int64  `json:"seenDay"` // only the day is kept, on purpose
}

// CreateAccount registers an account with its first device. An invite is
// consumed when one is given, and required when needInvite is set.
func (s *Store) CreateAccount(handle string, identity, recovery []byte, d NewDevice, invite string, needInvite bool) (id string, err error) {
	id = RandomID(16)
	err = s.tx(func(tx *sql.Tx) error {
		admin := false
		if needInvite || invite != "" {
			err := tx.QueryRow("UPDATE invites SET uses_left=uses_left-1 WHERE code=? AND expires>? AND uses_left>0 RETURNING admin", invite, now()).Scan(&admin)
			if errors.Is(err, sql.ErrNoRows) {
				return ErrInvite
			} else if err != nil {
				return err
			}
		}
		if err := freeHandle(tx, handle, ""); err != nil {
			return err
		}
		if _, err := tx.Exec("INSERT INTO accounts(id,handle,identity_key,recovery_key,admin,created) VALUES(?,?,?,?,?,?)", id, handle, identity, recovery, admin, now()); err != nil {
			return err
		}
		return insertDevice(tx, id, 1, d)
	})
	return id, err
}

func freeHandle(tx *sql.Tx, handle, except string) error {
	var n int
	if err := tx.QueryRow("SELECT COUNT(*) FROM accounts WHERE handle=? AND id<>?", handle, except).Scan(&n); err != nil {
		return err
	}
	if n > 0 {
		return ErrTaken
	}
	return nil
}

func insertDevice(tx *sql.Tx, account string, id int64, d NewDevice) error {
	sp, _ := json.Marshal(d.SignedPrekey)
	kp, _ := json.Marshal(d.KyberPrekey)
	if _, err := tx.Exec("INSERT INTO devices(account,id,name,auth_key,registration_id,signed_prekey,kyber_prekey,created,seen_day) VALUES(?,?,?,?,?,?,?,?,?)",
		account, id, d.Name, d.AuthKey, d.RegistrationID, sp, kp, now(), now()/dayMs); err != nil {
		return err
	}
	return insertPrekeys(tx, account, id, d.Prekeys, d.KyberPrekeys)
}

func insertPrekeys(tx *sql.Tx, account string, device int64, ec, kem []Prekey) error {
	for kind, keys := range map[string][]Prekey{"ec": ec, "kem": kem} {
		for _, k := range keys {
			b, _ := json.Marshal(k)
			if _, err := tx.Exec("INSERT OR IGNORE INTO prekeys(account,device,kind,id,data) VALUES(?,?,?,?,?)", account, device, kind, k.ID, b); err != nil {
				return err
			}
		}
	}
	return nil
}

// AddDevice adds a device to an existing account; replace removes all others first.
func (s *Store) AddDevice(account string, d NewDevice, replace bool) (id int64, err error) {
	err = s.tx(func(tx *sql.Tx) error {
		if replace {
			if _, err := tx.Exec("DELETE FROM devices WHERE account=?", account); err != nil {
				return err
			}
		}
		var n int
		if err := tx.QueryRow("SELECT COUNT(*) FROM devices WHERE account=?", account).Scan(&n); err != nil {
			return err
		}
		if n >= MaxDevices {
			return ErrTooMany
		}
		// Device ids are never reused, so peers cannot confuse old sessions with new ones.
		if err := tx.QueryRow("UPDATE accounts SET next_device=next_device+1 WHERE id=? RETURNING next_device-1", account).Scan(&id); err != nil {
			return notFound(err)
		}
		return insertDevice(tx, account, id, d)
	})
	return id, err
}

// Account also returns the public recovery key, which is never sent to clients.
func (s *Store) Account(id string) (a Account, recovery []byte, err error) {
	err = s.db.QueryRow("SELECT id,handle,identity_key,recovery_key,discoverable,admin FROM accounts WHERE id=?", id).
		Scan(&a.ID, &a.Handle, &a.IdentityKey, &recovery, &a.Discoverable, &a.Admin)
	return a, recovery, notFound(err)
}

func (s *Store) AccountByHandle(handle string) (Account, error) {
	var id string
	if err := s.db.QueryRow("SELECT id FROM accounts WHERE handle=? AND discoverable=1", handle).Scan(&id); err != nil {
		return Account{}, notFound(err)
	}
	a, _, err := s.Account(id)
	return a, err
}

func (s *Store) UpdateAccount(id, handle string, discoverable bool) error {
	return s.tx(func(tx *sql.Tx) error {
		if err := freeHandle(tx, handle, id); err != nil {
			return err
		}
		_, err := tx.Exec("UPDATE accounts SET handle=?, discoverable=? WHERE id=?", handle, discoverable, id)
		return err
	})
}

// DeleteAccount removes the account and everything stored for it. It returns the blob ids to unlink.
func (s *Store) DeleteAccount(id string) (blobs []string, err error) {
	err = s.tx(func(tx *sql.Tx) error {
		r, err := tx.Query("SELECT id FROM blobs WHERE owner=?", id)
		if blobs, err = collect(r, err, scanString); err != nil {
			return err
		}
		for _, q := range []string{"DELETE FROM messages WHERE sender=?", "DELETE FROM invites WHERE creator=?", "DELETE FROM accounts WHERE id=?"} {
			if _, err := tx.Exec(q, id); err != nil {
				return err
			}
		}
		return nil
	})
	return blobs, err
}

func (s *Store) Devices(account string) ([]Device, error) {
	r, err := s.db.Query("SELECT id,name,created,seen_day FROM devices WHERE account=? ORDER BY id", account)
	return collect(r, err, func(r *sql.Rows, d *Device) error { return r.Scan(&d.ID, &d.Name, &d.Created, &d.SeenDay) })
}

func (s *Store) RemoveDevice(account string, id int64) error {
	r, err := s.db.Exec("DELETE FROM devices WHERE account=? AND id=?", account, id)
	if err != nil {
		return err
	}
	if n, _ := r.RowsAffected(); n == 0 {
		return ErrNotFound
	}
	return nil
}

func (s *Store) AuthKey(account string, device int64) ([]byte, error) {
	var k []byte
	err := s.db.QueryRow("SELECT auth_key FROM devices WHERE account=? AND id=?", account, device).Scan(&k)
	return k, notFound(err)
}

func hash(token string) []byte { h := sha256.Sum256([]byte(token)); return h[:] }

// IssueToken replaces the device's access token. Only its hash is stored.
func (s *Store) IssueToken(account string, device int64) (token string, expires int64, err error) {
	token = RandomID(32)
	expires = now() + TokenLifetime.Milliseconds()
	_, err = s.db.Exec("UPDATE devices SET token_hash=?, token_expires=?, seen_day=? WHERE account=? AND id=?", hash(token), expires, now()/dayMs, account, device)
	return
}

func (s *Store) Authenticate(token string) (account string, device int64, err error) {
	err = s.db.QueryRow("SELECT account,id FROM devices WHERE token_hash=? AND token_expires>?", hash(token), now()).Scan(&account, &device)
	return account, device, notFound(err)
}

// ---- keys

type DeviceBundle struct {
	Device         int64   `json:"device"`
	RegistrationID int64   `json:"registrationId"`
	SignedPrekey   Prekey  `json:"signedPreKey"`
	KyberPrekey    Prekey  `json:"kyberPreKey"`
	Prekey         *Prekey `json:"preKey,omitempty"`
}

// Bundles hands out one prekey bundle per device (except skip) and consumes the
// one-time keys. only, if not empty, limits the devices.
func (s *Store) Bundles(account string, skip int64, only []int64) (identity []byte, out []DeviceBundle, err error) {
	err = s.tx(func(tx *sql.Tx) error {
		if err := tx.QueryRow("SELECT identity_key FROM accounts WHERE id=?", account).Scan(&identity); err != nil {
			return notFound(err)
		}
		r, err := tx.Query("SELECT id,registration_id,signed_prekey,kyber_prekey FROM devices WHERE account=? AND id<>? ORDER BY id", account, skip)
		out, err = collect(r, err, func(r *sql.Rows, b *DeviceBundle) error {
			var sp, kp []byte
			if err := r.Scan(&b.Device, &b.RegistrationID, &sp, &kp); err != nil {
				return err
			}
			return errors.Join(json.Unmarshal(sp, &b.SignedPrekey), json.Unmarshal(kp, &b.KyberPrekey))
		})
		if err != nil {
			return err
		}
		if len(only) > 0 {
			out = slices.DeleteFunc(out, func(b DeviceBundle) bool { return !slices.Contains(only, b.Device) })
		}
		for i := range out {
			if out[i].Prekey, err = takePrekey(tx, account, out[i].Device, "ec"); err != nil {
				return err
			}
			kem, err := takePrekey(tx, account, out[i].Device, "kem")
			if err != nil {
				return err
			}
			if kem != nil {
				out[i].KyberPrekey = *kem
			}
		}
		return nil
	})
	return identity, out, err
}

func takePrekey(tx *sql.Tx, account string, device int64, kind string) (*Prekey, error) {
	var data []byte
	err := tx.QueryRow(`DELETE FROM prekeys WHERE account=?1 AND device=?2 AND kind=?3 AND id=
		(SELECT MIN(id) FROM prekeys WHERE account=?1 AND device=?2 AND kind=?3) RETURNING data`, account, device, kind).Scan(&data)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, nil
	} else if err != nil {
		return nil, err
	}
	var k Prekey
	return &k, json.Unmarshal(data, &k)
}

func (s *Store) PrekeyCounts(account string, device int64) (ec, kem int, err error) {
	err = s.db.QueryRow("SELECT COALESCE(SUM(kind='ec'),0), COALESCE(SUM(kind='kem'),0) FROM prekeys WHERE account=? AND device=?", account, device).Scan(&ec, &kem)
	return
}

func (s *Store) AddKeys(account string, device int64, signed, kyberLast *Prekey, ec, kem []Prekey) error {
	return s.tx(func(tx *sql.Tx) error {
		for col, k := range map[string]*Prekey{"signed_prekey": signed, "kyber_prekey": kyberLast} {
			if k == nil {
				continue
			}
			b, _ := json.Marshal(k)
			if _, err := tx.Exec("UPDATE devices SET "+col+"=? WHERE account=? AND id=?", b, account, device); err != nil {
				return err
			}
		}
		return insertPrekeys(tx, account, device, ec, kem)
	})
}

// ---- mailbox

type Envelope struct {
	GUID           string `json:"guid"`
	To             string `json:"to"`
	Device         int64  `json:"device"`
	RegistrationID int64  `json:"registrationId"`
	Kind           string `json:"kind"` // "pre" or "msg": the ciphertext type of the Signal protocol
	Body           []byte `json:"body"`
	Ephemeral      bool   `json:"ephemeral,omitempty"` // delivered only to a connected device, never stored
	TTL            int64  `json:"ttl,omitempty"`       // seconds, 0 = default
}

type Delivery struct {
	ID         int64  `json:"id,omitempty"` // absent for ephemeral messages: nothing to acknowledge
	GUID       string `json:"guid"`
	From       string `json:"from"`
	FromDevice int64  `json:"fromDevice"`
	Kind       string `json:"kind"`
	Body       []byte `json:"body"`
	TS         int64  `json:"ts"`
}

// Mismatch tells the sender that its view of a recipient's devices is outdated.
type Mismatch struct {
	Account string  `json:"account"`
	Missing []int64 `json:"missing,omitempty"` // devices the sender did not encrypt for
	Extra   []int64 `json:"extra,omitempty"`   // devices that no longer exist
	Stale   []int64 `json:"stale,omitempty"`   // devices that were set up again
	Gone    bool    `json:"gone,omitempty"`    // the account has no devices any more
}

// Enqueue stores all envelopes or none. A non-empty mismatch means nothing was stored.
func (s *Store) Enqueue(sender string, senderDevice int64, envs []Envelope) (mis []Mismatch, ts int64, err error) {
	ts = now()
	err = s.tx(func(tx *sql.Tx) error {
		var order []string
		by := map[string]map[int64]int64{}
		for _, e := range envs {
			if by[e.To] == nil {
				by[e.To] = map[int64]int64{}
				order = append(order, e.To)
			}
			by[e.To][e.Device] = e.RegistrationID
		}
		for _, acct := range order {
			m, err := compareDevices(tx, acct, by[acct], acct == sender, senderDevice)
			if err != nil {
				return err
			}
			if m != nil {
				mis = append(mis, *m)
			}
		}
		if len(mis) > 0 {
			return errMismatch
		}
		for _, e := range envs {
			if e.Ephemeral {
				continue
			}
			var n int
			if err := tx.QueryRow("SELECT COUNT(*) FROM messages WHERE account=? AND device=?", e.To, e.Device).Scan(&n); err != nil {
				return err
			}
			if n >= MailboxLimit {
				return ErrFull
			}
			ttl := MessageTTL.Milliseconds()
			if e.TTL > 0 && e.TTL*1000 < ttl {
				ttl = e.TTL * 1000
			}
			// A repeated guid is a retry after a lost answer: keep the first copy.
			if _, err := tx.Exec("INSERT OR IGNORE INTO messages(account,device,sender,sender_device,guid,kind,body,ts,expires) VALUES(?,?,?,?,?,?,?,?,?)",
				e.To, e.Device, sender, senderDevice, e.GUID, e.Kind, e.Body, ts, ts+ttl); err != nil {
				return err
			}
		}
		return nil
	})
	if errors.Is(err, errMismatch) {
		return mis, ts, nil
	}
	return nil, ts, err
}

func compareDevices(tx *sql.Tx, acct string, got map[int64]int64, self bool, senderDevice int64) (*Mismatch, error) {
	r, err := tx.Query("SELECT id,registration_id FROM devices WHERE account=?", acct)
	rows, err := collect(r, err, func(r *sql.Rows, x *[2]int64) error { return r.Scan(&x[0], &x[1]) })
	if err != nil {
		return nil, err
	}
	have := map[int64]int64{}
	for _, x := range rows {
		if !(self && x[0] == senderDevice) {
			have[x[0]] = x[1]
		}
	}
	m := &Mismatch{Account: acct, Gone: len(have) == 0 && !self}
	for id, reg := range have {
		if g, ok := got[id]; !ok {
			m.Missing = append(m.Missing, id)
		} else if g != reg {
			m.Stale = append(m.Stale, id)
		}
	}
	for id := range got {
		if _, ok := have[id]; !ok {
			m.Extra = append(m.Extra, id)
		}
	}
	if !m.Gone && len(m.Missing)+len(m.Extra)+len(m.Stale) == 0 {
		return nil, nil
	}
	return m, nil
}

func (s *Store) Pending(account string, device, after int64, limit int) ([]Delivery, error) {
	r, err := s.db.Query("SELECT id,guid,sender,sender_device,kind,body,ts FROM messages WHERE account=? AND device=? AND id>? AND expires>? ORDER BY id LIMIT ?", account, device, after, now(), limit)
	return collect(r, err, func(r *sql.Rows, d *Delivery) error {
		return r.Scan(&d.ID, &d.GUID, &d.From, &d.FromDevice, &d.Kind, &d.Body, &d.TS)
	})
}

// Ack deletes delivered messages: the server keeps nothing it no longer needs.
func (s *Store) Ack(account string, device int64, ids []int64) error {
	if len(ids) == 0 {
		return nil
	}
	args := []any{account, device}
	for _, id := range ids {
		args = append(args, id)
	}
	_, err := s.db.Exec("DELETE FROM messages WHERE account=? AND device=? AND id IN (?"+strings.Repeat(",?", len(ids)-1)+")", args...)
	return err
}

// ---- blobs

type Blob struct {
	ID, Owner      string
	Size, Received int64
}

func (s *Store) CreateBlob(owner string, size, dayLimit int64) (string, error) {
	var used int64
	if err := s.db.QueryRow("SELECT COALESCE(SUM(size),0) FROM blobs WHERE owner=? AND created>?", owner, now()-dayMs).Scan(&used); err != nil {
		return "", err
	}
	if used+size > dayLimit {
		return "", ErrFull
	}
	id := RandomID(24)
	_, err := s.db.Exec("INSERT INTO blobs(id,owner,size,created) VALUES(?,?,?,?)", id, owner, size, now())
	return id, err
}

func (s *Store) Blob(id string) (b Blob, err error) {
	err = s.db.QueryRow("SELECT id,owner,size,received FROM blobs WHERE id=?", id).Scan(&b.ID, &b.Owner, &b.Size, &b.Received)
	return b, notFound(err)
}

func (s *Store) SetBlobReceived(id string, n int64) error {
	_, err := s.db.Exec("UPDATE blobs SET received=? WHERE id=?", n, id)
	return err
}

func (s *Store) DeleteBlob(id string) error {
	_, err := s.db.Exec("DELETE FROM blobs WHERE id=?", id)
	return err
}

// ---- invites

func (s *Store) CreateInvite(creator string, uses int, admin bool, life time.Duration) (string, error) {
	code := RandomID(12)
	_, err := s.db.Exec("INSERT INTO invites(code,creator,uses_left,admin,expires) VALUES(?,NULLIF(?,''),?,?,?)", code, creator, uses, admin, now()+life.Milliseconds())
	return code, err
}

// ---- rooms

func (s *Store) SaveRoom(id string, data []byte) error {
	_, err := s.db.Exec("INSERT INTO rooms(id,data,updated) VALUES(?,?,?) ON CONFLICT(id) DO UPDATE SET data=excluded.data, updated=excluded.updated", id, data, now())
	return err
}

func (s *Store) DeleteRoom(id string) error {
	_, err := s.db.Exec("DELETE FROM rooms WHERE id=?", id)
	return err
}

func (s *Store) Rooms() ([][]byte, error) {
	r, err := s.db.Query("SELECT data FROM rooms")
	return collect(r, err, func(r *sql.Rows, b *[]byte) error { return r.Scan(b) })
}

// ---- upkeep

// Cleanup removes expired rows and returns the blob ids whose files can be unlinked.
func (s *Store) Cleanup(blobLife time.Duration) (blobs []string, err error) {
	old, unfinished := now()-blobLife.Milliseconds(), now()-2*dayMs
	err = s.tx(func(tx *sql.Tx) error {
		r, err := tx.Query("DELETE FROM blobs WHERE created<? OR (received<size AND created<?) RETURNING id", old, unfinished)
		if blobs, err = collect(r, err, scanString); err != nil {
			return err
		}
		if _, err := tx.Exec("DELETE FROM messages WHERE expires<?", now()); err != nil {
			return err
		}
		_, err = tx.Exec("DELETE FROM invites WHERE expires<? OR uses_left<1", now())
		return err
	})
	return blobs, err
}

// Backup writes a consistent copy while the server keeps running.
func (s *Store) Backup(ctx context.Context, path string) error {
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return err
	}
	tmp := path + ".part"
	_ = os.Remove(tmp)
	if _, err := s.db.ExecContext(ctx, "VACUUM INTO ?", tmp); err != nil {
		return err
	}
	_ = os.Chmod(tmp, 0o600)
	return os.Rename(tmp, path)
}

type Stats struct{ Accounts, Devices, Queued, Blobs, BlobBytes int64 }

func (s *Store) Stats() (x Stats, err error) {
	err = s.db.QueryRow(`SELECT (SELECT COUNT(*) FROM accounts),(SELECT COUNT(*) FROM devices),(SELECT COUNT(*) FROM messages),
		(SELECT COUNT(*) FROM blobs),(SELECT COALESCE(SUM(received),0) FROM blobs)`).
		Scan(&x.Accounts, &x.Devices, &x.Queued, &x.Blobs, &x.BlobBytes)
	return
}
