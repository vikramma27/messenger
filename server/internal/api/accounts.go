package api

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/sha256"
	"crypto/x509"
	"errors"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"

	"relay/internal/store"
)

func (s *Server) info(r *request) error {
	return r.reply(map[string]any{
		"name": s.cfg.Name, "version": s.cfg.Version, "protocol": 1, "openSignup": s.cfg.OpenSignup,
		"maxBlob": s.cfg.MaxBlob, "blobDays": int(s.cfg.BlobLife.Hours() / 24), "turn": s.cfg.TURN != nil,
	})
}

var handleRE = regexp.MustCompile(`^[a-z][a-z0-9_]{2,23}$`)

func checkDevice(d *store.NewDevice) error {
	if n := len(d.Name); n == 0 || n > 60 {
		return bad("device_name")
	}
	if _, err := p256(d.AuthKey); err != nil {
		return bad("auth_key")
	}
	if d.RegistrationID < 1 || d.RegistrationID > 0x3fff {
		return bad("registration_id")
	}
	if err := checkSigned(&d.SignedPrekey, &d.KyberPrekey); err != nil {
		return err
	}
	return checkPrekeys(d.Prekeys, d.KyberPrekeys)
}

func checkSigned(keys ...*store.Prekey) error {
	for _, k := range keys {
		if k != nil && (k.ID < 1 || k.Key == "" || k.Sig == "" || len(k.Key) > 3000 || len(k.Sig) > 200) {
			return bad("signed_keys")
		}
	}
	return nil
}

func checkPrekeys(ec, kem []store.Prekey) error {
	if len(ec) > 200 || len(kem) > 200 {
		return bad("too_many_keys")
	}
	for _, k := range ec {
		if k.ID < 1 || k.Key == "" || len(k.Key) > 100 {
			return bad("pre_keys")
		}
	}
	for i := range kem {
		if err := checkSigned(&kem[i]); err != nil {
			return err
		}
	}
	return nil
}

func p256(der []byte) (*ecdsa.PublicKey, error) {
	k, err := x509.ParsePKIXPublicKey(der)
	if err != nil {
		return nil, err
	}
	pk, ok := k.(*ecdsa.PublicKey)
	if !ok || pk.Curve != elliptic.P256() {
		return nil, errors.New("not a P-256 key")
	}
	return pk, nil
}

func verify(der []byte, text string, sig []byte) bool {
	pk, err := p256(der)
	if err != nil {
		return false
	}
	h := sha256.Sum256([]byte(text))
	return ecdsa.VerifyASN1(pk, h[:], sig)
}

// AuthText is what a device signs to prove possession of its key.
func AuthText(purpose, nonce, account string, device int64) string {
	return strings.Join([]string{"relay-auth-v1", purpose, nonce, account, strconv.FormatInt(device, 10)}, "|")
}

// nonces are single use and live for two minutes.
type nonces struct {
	mu sync.Mutex
	m  map[string]time.Time
}

const nonceLife = 2 * time.Minute

func (n *nonces) issue() string {
	n.mu.Lock()
	defer n.mu.Unlock()
	for k, t := range n.m {
		if time.Since(t) > nonceLife {
			delete(n.m, k)
		}
	}
	id := store.RandomID(24)
	n.m[id] = time.Now()
	return id
}

func (n *nonces) use(id string) bool {
	n.mu.Lock()
	defer n.mu.Unlock()
	t, ok := n.m[id]
	delete(n.m, id)
	return ok && time.Since(t) <= nonceLife
}

type session struct {
	Account string `json:"accountId"`
	Device  int64  `json:"deviceId"`
	Handle  string `json:"handle"`
	Token   string `json:"token"`
	Expires int64  `json:"expiresAt"`
	Now     int64  `json:"serverTime"`
}

func (s *Server) replySession(r *request, account string, device int64) error {
	a, _, err := s.st.Account(account)
	if err != nil {
		return err
	}
	t, exp, err := s.st.IssueToken(account, device)
	if err != nil {
		return err
	}
	return r.reply(session{account, device, a.Handle, t, exp, time.Now().UnixMilli()})
}

func (s *Server) register(r *request) error {
	var q struct {
		Handle      string          `json:"handle"`
		IdentityKey []byte          `json:"identityKey"`
		RecoveryKey []byte          `json:"recoveryKey"`
		Invite      string          `json:"invite"`
		Device      store.NewDevice `json:"device"`
	}
	if err := r.read(&q, 1<<20); err != nil {
		return err
	}
	if !handleRE.MatchString(q.Handle) {
		return bad("handle_invalid")
	}
	if len(q.IdentityKey) != 33 {
		return bad("identity_key")
	}
	if _, err := p256(q.RecoveryKey); err != nil {
		return bad("recovery_key")
	}
	if err := checkDevice(&q.Device); err != nil {
		return err
	}
	id, err := s.st.CreateAccount(q.Handle, q.IdentityKey, q.RecoveryKey, q.Device, q.Invite, !s.cfg.OpenSignup)
	if err != nil {
		return err
	}
	return s.replySession(r, id, 1)
}

func (s *Server) challenge(r *request) error {
	return r.reply(map[string]string{"nonce": s.nonces.issue()})
}

func (s *Server) token(r *request) error {
	var q struct {
		Account   string `json:"accountId"`
		Device    int64  `json:"deviceId"`
		Nonce     string `json:"nonce"`
		Signature []byte `json:"signature"`
	}
	if err := r.read(&q, 8<<10); err != nil {
		return err
	}
	if !s.nonces.use(q.Nonce) {
		return errAuth
	}
	key, err := s.st.AuthKey(q.Account, q.Device)
	if errors.Is(err, store.ErrNotFound) {
		// Told apart on purpose: this device was removed and the app must say so.
		// Account ids are random 128-bit values, so this reveals nothing guessable.
		return fail{status: errAuth.status, code: "device_removed"}
	} else if err != nil {
		return err
	}
	if !verify(key, AuthText("token", q.Nonce, q.Account, q.Device), q.Signature) {
		return errAuth
	}
	return s.replySession(r, q.Account, q.Device)
}

// recover adds a device to an account with the recovery key held in a backup or handed over by a linked phone.
func (s *Server) recover(r *request) error {
	var q struct {
		Account   string          `json:"accountId"`
		Nonce     string          `json:"nonce"`
		Signature []byte          `json:"signature"`
		Replace   bool            `json:"replace"`
		Device    store.NewDevice `json:"device"`
	}
	if err := r.read(&q, 1<<20); err != nil {
		return err
	}
	if err := checkDevice(&q.Device); err != nil {
		return err
	}
	if !s.nonces.use(q.Nonce) {
		return errAuth
	}
	_, key, err := s.st.Account(q.Account)
	if errors.Is(err, store.ErrNotFound) {
		return errAuth
	} else if err != nil {
		return err
	}
	if !verify(key, AuthText("recover", q.Nonce, q.Account, 0), q.Signature) {
		return errAuth
	}
	id, err := s.st.AddDevice(q.Account, q.Device, q.Replace)
	if err != nil {
		return err
	}
	if q.Replace {
		s.hub.drop(q.Account, 0)
	}
	return s.replySession(r, q.Account, id)
}

func (s *Server) me(r *request) error {
	a, _, err := s.st.Account(r.account)
	if err != nil {
		return err
	}
	return r.reply(a)
}

func (s *Server) updateMe(r *request) error {
	var q struct {
		Handle       string `json:"handle"`
		Discoverable bool   `json:"discoverable"`
	}
	if err := r.read(&q, 4<<10); err != nil {
		return err
	}
	if !handleRE.MatchString(q.Handle) {
		return bad("handle_invalid")
	}
	if err := s.st.UpdateAccount(r.account, q.Handle, q.Discoverable); err != nil {
		return err
	}
	return s.me(r)
}

func (s *Server) deleteMe(r *request) error {
	s.rooms.leaveAll(r.account)
	blobs, err := s.st.DeleteAccount(r.account)
	if err != nil {
		return err
	}
	for _, id := range blobs {
		s.unlinkBlob(id)
	}
	s.hub.drop(r.account, 0)
	return r.reply(struct{}{})
}

func (s *Server) devices(r *request) error {
	d, err := s.st.Devices(r.account)
	if err != nil {
		return err
	}
	return r.reply(map[string]any{"devices": d, "current": r.device})
}

func (s *Server) removeDevice(r *request) error {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil {
		return bad("device_id")
	}
	if err := s.st.RemoveDevice(r.account, id); err != nil {
		return err
	}
	s.hub.drop(r.account, id)
	return r.reply(struct{}{})
}

func (s *Server) lookup(r *request) error {
	a, err := s.st.AccountByHandle(r.PathValue("handle"))
	if err != nil {
		return err
	}
	return r.reply(map[string]any{"accountId": a.ID, "handle": a.Handle, "identityKey": a.IdentityKey})
}

func (s *Server) invite(r *request) error {
	const days = 7
	code, err := s.st.CreateInvite(r.account, 1, false, days*24*time.Hour)
	if err != nil {
		return err
	}
	return r.reply(map[string]any{"code": code, "days": days})
}

func (s *Server) turn(r *request) error {
	if s.cfg.TURN == nil {
		return r.reply(TURNCredentials{URLs: []string{}})
	}
	return r.reply(s.cfg.TURN(r.account))
}

// ---- keys

func (s *Server) keyCounts(r *request) error {
	ec, kem, err := s.st.PrekeyCounts(r.account, r.device)
	if err != nil {
		return err
	}
	return r.reply(map[string]int{"preKeys": ec, "kyberPreKeys": kem})
}

func (s *Server) putKeys(r *request) error {
	var q struct {
		Signed    *store.Prekey  `json:"signedPreKey"`
		KyberLast *store.Prekey  `json:"kyberPreKey"`
		EC        []store.Prekey `json:"preKeys"`
		KEM       []store.Prekey `json:"kyberPreKeys"`
	}
	if err := r.read(&q, 1<<20); err != nil {
		return err
	}
	if err := errors.Join(checkPrekeys(q.EC, q.KEM), checkSigned(q.Signed, q.KyberLast)); err != nil {
		return err
	}
	if err := s.st.AddKeys(r.account, r.device, q.Signed, q.KyberLast, q.EC, q.KEM); err != nil {
		return err
	}
	return s.keyCounts(r)
}

func (s *Server) bundles(r *request) error {
	account := r.PathValue("account")
	// Limited per target as well, so nobody can drain one person's one-time keys.
	if !s.limit.allow("bundle|"+r.account+"|"+account, 20) {
		return errLimited
	}
	var only []int64
	for _, x := range r.URL.Query()["device"] {
		id, err := strconv.ParseInt(x, 10, 64)
		if err != nil {
			return bad("device_id")
		}
		only = append(only, id)
	}
	var skip int64
	if account == r.account {
		skip = r.device
	}
	identity, b, err := s.st.Bundles(account, skip, only)
	if err != nil {
		return err
	}
	return r.reply(map[string]any{"identityKey": identity, "devices": b})
}
