package api

import (
	"bytes"
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/x509"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/coder/websocket"

	"relay/internal/store"
)

// These tests talk to a real listener over HTTP and WebSocket, as a phone does.

type world struct {
	t    *testing.T
	dir  string
	cfg  Config
	st   *store.Store
	srv  *Server
	http *httptest.Server
}

func start(t *testing.T, change ...func(*Config)) *world {
	t.Helper()
	w := &world{t: t, dir: t.TempDir()}
	w.cfg = Config{Name: "Test relay", OpenSignup: true, MaxBlob: 1 << 20, DailyBlobs: 3 << 20, BlobDir: filepath.Join(w.dir, "blobs"),
		NoLimits: true, TurnTimeout: time.Minute, AwayTimeout: time.Minute, BotDelay: time.Millisecond}
	for _, f := range change {
		f(&w.cfg)
	}
	w.up()
	t.Cleanup(w.down)
	return w
}

func (w *world) up() {
	w.t.Helper()
	var err error
	if w.st, err = store.Open(filepath.Join(w.dir, "relay.db")); err != nil {
		w.t.Fatal(err)
	}
	if w.srv, err = New(w.cfg, w.st); err != nil {
		w.t.Fatal(err)
	}
	w.http = httptest.NewServer(w.srv)
}

func (w *world) down() {
	w.srv.Close()
	w.http.Close()
	_ = w.st.Close()
}

// phone is a minimal client.
type phone struct {
	w              *world
	auth, recovery *ecdsa.PrivateKey
	account, tok   string
	device, regID  int64
	header         http.Header // of the last answer
	conn           *websocket.Conn
}

func newKey(t *testing.T) *ecdsa.PrivateKey {
	k, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	return k
}

func spki(t *testing.T, k *ecdsa.PrivateKey) []byte {
	b, err := x509.MarshalPKIXPublicKey(&k.PublicKey)
	if err != nil {
		t.Fatal(err)
	}
	return b
}

func sign(t *testing.T, k *ecdsa.PrivateKey, text string) []byte {
	h := sha256.Sum256([]byte(text))
	b, err := ecdsa.SignASN1(rand.Reader, k, h[:])
	if err != nil {
		t.Fatal(err)
	}
	return b
}

func (p *phone) deviceBody() store.NewDevice {
	return store.NewDevice{Name: "Phone", AuthKey: spki(p.w.t, p.auth), RegistrationID: p.regID,
		SignedPrekey: store.Prekey{ID: 1, Key: "spk", Sig: "sig"}, KyberPrekey: store.Prekey{ID: 1, Key: "last", Sig: "sig"},
		Prekeys:      []store.Prekey{{ID: 1, Key: "one"}, {ID: 2, Key: "two"}},
		KyberPrekeys: []store.Prekey{{ID: 2, Key: "k-one", Sig: "sig"}}}
}

// do sends JSON (or raw bytes) and decodes the answer into out when given.
func (p *phone) do(method, path string, body, out any) int {
	p.w.t.Helper()
	b, raw := body.([]byte)
	if !raw && body != nil {
		var err error
		if b, err = json.Marshal(body); err != nil {
			p.w.t.Fatal(err)
		}
	}
	return p.send(method, path, b, nil, out)
}

func (p *phone) send(method, path string, body []byte, h map[string]string, out any) int {
	p.w.t.Helper()
	q, err := http.NewRequest(method, p.w.http.URL+path, bytes.NewReader(body))
	if err != nil {
		p.w.t.Fatal(err)
	}
	if p.tok != "" {
		q.Header.Set("Authorization", "Bearer "+p.tok)
	}
	for k, v := range h {
		q.Header.Set(k, v)
	}
	res, err := http.DefaultClient.Do(q)
	if err != nil {
		p.w.t.Fatal(err)
	}
	defer res.Body.Close()
	b, _ := io.ReadAll(res.Body)
	switch o := out.(type) {
	case nil:
	case *[]byte:
		*o = b
	default:
		if err := json.Unmarshal(b, out); err != nil {
			p.w.t.Fatalf("%s %s: %d %q", method, path, res.StatusCode, b)
		}
	}
	p.header = res.Header
	return res.StatusCode
}

func (p *phone) want(status, got int) {
	p.w.t.Helper()
	if got != status {
		p.w.t.Fatalf("status %d, want %d", got, status)
	}
}

type apiErr struct {
	Error  string
	Detail json.RawMessage
}

func (p *phone) fails(status int, code, method, path string, body any) apiErr {
	p.w.t.Helper()
	var e apiErr
	if c := p.do(method, path, body, &e); c != status || e.Error != code {
		p.w.t.Fatalf("%s %s: %d %q, want %d %q", method, path, c, e.Error, status, code)
	}
	return e
}

func (w *world) join(handle, invite string) *phone {
	w.t.Helper()
	p := &phone{w: w, auth: newKey(w.t), recovery: newKey(w.t), regID: 77}
	p.want(200, p.register(handle, invite))
	return p
}

func (p *phone) register(handle, invite string) int {
	p.w.t.Helper()
	var s session
	c := p.do("POST", "/v1/accounts", map[string]any{"handle": handle, "identityKey": bytes.Repeat([]byte{5}, 33),
		"recoveryKey": spki(p.w.t, p.recovery), "invite": invite, "device": p.deviceBody()}, &s)
	p.account, p.device, p.tok = s.Account, s.Device, s.Token
	return c
}

func (p *phone) nonce() string {
	p.w.t.Helper()
	var n struct{ Nonce string }
	p.want(200, p.do("POST", "/v1/auth/challenge", nil, &n))
	return n.Nonce
}

// addTo registers this phone as another device of an account.
func (p *phone) addTo(account string, replace bool, key *ecdsa.PrivateKey) int {
	p.w.t.Helper()
	n := p.nonce()
	var s session
	c := p.do("POST", "/v1/auth/recover", map[string]any{"accountId": account, "nonce": n, "replace": replace,
		"signature": sign(p.w.t, key, AuthText("recover", n, account, 0)), "device": p.deviceBody()}, &s)
	p.account, p.device, p.tok = s.Account, s.Device, s.Token
	return c
}

func env(guid string, to *phone, body string) store.Envelope {
	return store.Envelope{GUID: guid, To: to.account, Device: to.device, RegistrationID: to.regID, Kind: "msg", Body: []byte(body)}
}

func post(e ...store.Envelope) map[string]any { return map[string]any{"envelopes": e} }

func (p *phone) connect() {
	p.w.t.Helper()
	ctx, stop := context.WithTimeout(context.Background(), 5*time.Second)
	defer stop()
	c, _, err := websocket.Dial(ctx, "ws"+strings.TrimPrefix(p.w.http.URL, "http")+"/v1/ws",
		&websocket.DialOptions{HTTPHeader: http.Header{"Authorization": {"Bearer " + p.tok}}})
	if err != nil {
		p.w.t.Fatal(err)
	}
	c.SetReadLimit(1 << 22)
	p.conn = c
	p.w.t.Cleanup(func() { _ = c.CloseNow() })
}

type frame struct {
	T    string
	Msgs []store.Delivery
	Room *roomView
}

// next returns the first frame of the wanted type and skips others.
func (p *phone) next(kind string) frame {
	p.w.t.Helper()
	ctx, stop := context.WithTimeout(context.Background(), 5*time.Second)
	defer stop()
	for {
		_, b, err := p.conn.Read(ctx)
		if err != nil {
			p.w.t.Fatalf("waiting for %q: %v", kind, err)
		}
		var f frame
		if err := json.Unmarshal(b, &f); err != nil {
			p.w.t.Fatal(err)
		}
		if f.T == kind {
			return f
		}
	}
}

func (p *phone) ack(m []store.Delivery) {
	p.w.t.Helper()
	ids := make([]int64, len(m))
	for i := range m {
		ids[i] = m[i].ID
	}
	b, _ := json.Marshal(command{T: "ack", IDs: ids})
	if err := p.conn.Write(context.Background(), websocket.MessageText, b); err != nil {
		p.w.t.Fatal(err)
	}
}

func TestInvitationIsNeededAndSingleUse(t *testing.T) {
	w := start(t, func(c *Config) { c.OpenSignup = false })
	code, err := w.st.CreateInvite("", 1, true, time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	x := &phone{w: w, auth: newKey(t), recovery: newKey(t), regID: 1}
	x.want(403, x.register("guest_zero", ""))
	x.want(403, x.register("guest_zero", "wrong"))
	host := w.join("host_one", code)
	x.want(403, x.register("guest_zero", code)) // used up
	var me store.Account
	host.want(200, host.do("GET", "/v1/accounts/me", nil, &me))
	if !me.Admin || me.Handle != "host_one" {
		t.Fatalf("%+v", me)
	}
	var inv struct{ Code string }
	host.want(200, host.do("POST", "/v1/invites", nil, &inv))
	w.join("guest_one", inv.Code)
}

func TestSignIn(t *testing.T) {
	w := start(t)
	p := w.join("guest_one", "")
	anon := &phone{w: w}
	anon.fails(401, "unauthorized", "GET", "/v1/accounts/me", nil)
	anon.tok = "nonsense"
	anon.fails(401, "unauthorized", "GET", "/v1/accounts/me", nil)

	attempt := func(key *ecdsa.PrivateKey, purpose string) map[string]any {
		n := p.nonce()
		return map[string]any{"accountId": p.account, "deviceId": p.device, "nonce": n, "signature": sign(t, key, AuthText(purpose, n, p.account, p.device))}
	}
	good := attempt(p.auth, "token")
	var s session
	p.want(200, p.do("POST", "/v1/auth/token", good, &s))
	if s.Token == "" || s.Token == p.tok || s.Expires < time.Now().UnixMilli() {
		t.Fatalf("%+v", s)
	}
	p.fails(403, "auth_failed", "POST", "/v1/auth/token", good) // a nonce works once
	p.fails(403, "auth_failed", "POST", "/v1/auth/token", attempt(newKey(t), "token"))
	p.fails(403, "auth_failed", "POST", "/v1/auth/token", attempt(p.auth, "recover")) // signed for another purpose
}

func TestRegistrationRejectsBadInput(t *testing.T) {
	w := start(t)
	w.join("guest_one", "")
	x := &phone{w: w, auth: newKey(t), recovery: newKey(t), regID: 1}
	x.want(409, x.register("guest_one", ""))
	x.want(400, x.register("No Spaces", ""))
	x.want(400, x.register("ab", ""))
	x.regID = 0
	x.want(400, x.register("guest_two", ""))
	x.fails(400, "bad_json", "POST", "/v1/accounts", []byte("{"))
	x.fails(413, "too_large", "POST", "/v1/accounts", []byte(`{"handle":"`+strings.Repeat("a", 1<<20)+`"}`))
}

func TestOneTimeKeysAreHandedOutOnce(t *testing.T) {
	w := start(t)
	a, b := w.join("guest_one", ""), w.join("guest_two", "")
	seen := map[string]int{}
	for range 3 {
		var x struct {
			IdentityKey []byte
			Devices     []store.DeviceBundle
		}
		a.want(200, a.do("GET", "/v1/keys/"+b.account, nil, &x))
		if len(x.Devices) != 1 || len(x.IdentityKey) != 33 {
			t.Fatalf("%+v", x)
		}
		if k := x.Devices[0].Prekey; k != nil {
			seen[k.Key]++
		}
		seen[x.Devices[0].KyberPrekey.Key]++
	}
	if seen["one"] != 1 || seen["two"] != 1 || seen["k-one"] != 1 || seen["last"] != 2 {
		t.Fatalf("%v", seen)
	}
	var n map[string]int
	b.want(200, b.do("PUT", "/v1/keys", map[string]any{"preKeys": []store.Prekey{{ID: 9, Key: "nine"}}}, &n))
	if n["preKeys"] != 1 || n["kyberPreKeys"] != 0 {
		t.Fatalf("%v", n)
	}
	a.fails(404, "not_found", "GET", "/v1/keys/nobody", nil)
}

func TestMailboxKeepsOrderAndDeliversOnce(t *testing.T) {
	w := start(t)
	a, b := w.join("guest_one", ""), w.join("guest_two", "")
	const n = 130 // more than two pages
	for i := range n {
		a.want(200, a.do("POST", "/v1/messages", post(env(fmt.Sprintf("guid-%05d", i), b, fmt.Sprint(i))), nil))
	}
	a.want(200, a.do("POST", "/v1/messages", post(env("guid-00000", b, "retry")), nil)) // the answer was lost, the phone repeats
	b.connect()
	got := 0
	for got < n {
		f := b.next("msgs")
		if len(f.Msgs) > pageSize {
			t.Fatalf("%d at once", len(f.Msgs))
		}
		for _, m := range f.Msgs {
			if string(m.Body) != fmt.Sprint(got) || m.From != a.account || m.FromDevice != 1 {
				t.Fatalf("at %d: %+v", got, m)
			}
			got++
		}
		b.ack(f.Msgs)
	}
	b.next("idle")
	a.want(200, a.do("POST", "/v1/messages", post(env("guid-live-1", b, "live")), nil))
	if f := b.next("msgs"); string(f.Msgs[0].Body) != "live" {
		t.Fatalf("%+v", f)
	}
	// Not acknowledged: it must come again after a reconnect, and nothing else.
	_ = b.conn.CloseNow()
	b.connect()
	f := b.next("msgs")
	if len(f.Msgs) != 1 || string(f.Msgs[0].Body) != "live" {
		t.Fatalf("%+v", f)
	}
	b.ack(f.Msgs)
	b.next("idle")
	if s, _ := w.st.Stats(); s.Queued != 0 {
		t.Fatalf("%d messages left on the server", s.Queued)
	}
}

func TestQueueSurvivesRestart(t *testing.T) {
	w := start(t)
	a, b := w.join("guest_one", ""), w.join("guest_two", "")
	a.want(200, a.do("POST", "/v1/messages", post(env("guid-offline", b, "hello")), nil))
	w.down()
	w.up()
	b.connect() // the token still works too
	if f := b.next("msgs"); string(f.Msgs[0].Body) != "hello" {
		t.Fatalf("%+v", f)
	}
}

func TestEphemeralIsNeverStored(t *testing.T) {
	w := start(t)
	a, b := w.join("guest_one", ""), w.join("guest_two", "")
	e := env("guid-typing", b, "typing")
	e.Ephemeral = true
	a.want(200, a.do("POST", "/v1/messages", post(e), nil))
	if s, _ := w.st.Stats(); s.Queued != 0 {
		t.Fatal("stored")
	}
	b.connect()
	b.next("idle")
	a.want(200, a.do("POST", "/v1/messages", post(e), nil))
	if f := b.next("msgs"); f.Msgs[0].ID != 0 || string(f.Msgs[0].Body) != "typing" {
		t.Fatalf("%+v", f)
	}
}

func TestSenderLearnsAboutDeviceChanges(t *testing.T) {
	w := start(t)
	a, b := w.join("guest_one", ""), w.join("guest_two", "")
	mismatch := func(e ...store.Envelope) store.Mismatch {
		t.Helper()
		var m []store.Mismatch
		if err := json.Unmarshal(a.fails(409, "device_mismatch", "POST", "/v1/messages", post(e...)).Detail, &m); err != nil || len(m) != 1 {
			t.Fatal(err, m)
		}
		return m[0]
	}
	// Link a second device with the recovery key.
	second := &phone{w: w, auth: newKey(t), recovery: b.recovery, regID: 88}
	second.want(403, second.addTo(b.account, false, newKey(t)))
	second.want(200, second.addTo(b.account, false, b.recovery))
	if second.device != 2 {
		t.Fatalf("device %d", second.device)
	}
	if m := mismatch(env("guid-000001", b, "x")); len(m.Missing) != 1 || m.Missing[0] != 2 {
		t.Fatalf("%+v", m)
	}
	a.want(200, a.do("POST", "/v1/messages", post(env("guid-000001", b, "x"), env("guid-000001", second, "y")), nil))
	stale := env("guid-000002", b, "x")
	stale.RegistrationID++
	if m := mismatch(stale, env("guid-000002", second, "y")); len(m.Stale) != 1 {
		t.Fatalf("%+v", m)
	}
	// A device also sends its own messages to the person's other device.
	b.want(200, b.do("POST", "/v1/messages", post(env("guid-000003", second, "sync")), nil))
	second.connect()
	for got := ""; got != "y sync "; {
		f := second.next("msgs")
		for _, m := range f.Msgs {
			got += string(m.Body) + " "
		}
		second.ack(f.Msgs)
	}
	// Removing a device cuts it off at once.
	b.want(200, b.do("DELETE", "/v1/devices/2", nil, nil))
	second.fails(401, "unauthorized", "GET", "/v1/accounts/me", nil)
	second.fails(403, "device_removed", "POST", "/v1/auth/token",
		map[string]any{"accountId": b.account, "deviceId": 2, "nonce": second.nonce(), "signature": sign(t, second.auth, "x")})
	if m := mismatch(env("guid-000004", b, "x"), env("guid-000004", second, "y")); len(m.Extra) != 1 {
		t.Fatalf("%+v", m)
	}
	// Restoring a backup replaces every device; ids are never used twice.
	third := &phone{w: w, auth: newKey(t), recovery: b.recovery, regID: 99}
	third.want(200, third.addTo(b.account, true, b.recovery))
	if third.device != 3 {
		t.Fatalf("device %d", third.device)
	}
	b.fails(401, "unauthorized", "GET", "/v1/accounts/me", nil)
	// Deleting the account leaves nothing behind.
	third.want(200, third.do("DELETE", "/v1/accounts/me", nil, nil))
	if m := mismatch(env("guid-000005", third, "x")); !m.Gone {
		t.Fatalf("%+v", m)
	}
	if s, _ := w.st.Stats(); s.Accounts != 1 || s.Devices != 1 || s.Queued != 0 {
		t.Fatalf("%+v", s)
	}
}

func TestDiscoveryIsOptIn(t *testing.T) {
	w := start(t)
	a, b := w.join("guest_one", ""), w.join("guest_two", "")
	a.fails(404, "not_found", "GET", "/v1/handles/guest_two", nil)
	b.want(200, b.do("PATCH", "/v1/accounts/me", map[string]any{"handle": "guest_two", "discoverable": true}, nil))
	var x struct{ AccountID string }
	a.want(200, a.do("GET", "/v1/handles/guest_two", nil, &x))
	if x.AccountID != b.account {
		t.Fatal(x)
	}
	a.fails(409, "handle_taken", "PATCH", "/v1/accounts/me", map[string]any{"handle": "guest_two"})
}

func TestAttachmentsResume(t *testing.T) {
	w := start(t)
	a, b := w.join("guest_one", ""), w.join("guest_two", "")
	data := make([]byte, 300_000)
	_, _ = rand.Read(data)
	var id struct{ ID string }
	a.want(200, a.do("POST", "/v1/blobs", map[string]any{"size": len(data)}, &id))
	path := "/v1/blobs/" + id.ID
	up := func(p *phone, off int, part []byte) int {
		return p.send("PATCH", path, part, map[string]string{"Upload-Offset": fmt.Sprint(off)}, nil)
	}
	a.want(200, up(a, 0, data[:100_000]))
	b.fails(404, "incomplete", "GET", path, nil)
	a.want(409, up(a, 50_000, data[50_000:]))
	if a.header.Get("Upload-Offset") != "100000" {
		t.Fatal(a.header)
	}
	b.want(404, up(b, 100_000, data[100_000:])) // only the owner may write
	w.down()
	w.up()
	a.want(200, a.do("HEAD", path, nil, nil))
	if a.header.Get("Upload-Offset") != "100000" {
		t.Fatal(a.header)
	}
	a.want(200, up(a, 100_000, data[100_000:]))
	var got []byte
	b.want(200, b.do("GET", path, nil, &got))
	if !bytes.Equal(got, data) {
		t.Fatal("content differs")
	}
	b.want(206, b.send("GET", path, nil, map[string]string{"Range": "bytes=299990-"}, &got))
	if !bytes.Equal(got, data[299_990:]) {
		t.Fatal("range differs")
	}
	b.want(404, b.do("DELETE", path, nil, nil))
	a.want(200, a.do("DELETE", path, nil, nil))
	b.want(404, b.do("GET", path, nil, nil))
	a.fails(413, "too_large", "POST", "/v1/blobs", map[string]any{"size": 2 << 20})
	last := 200
	for i := 0; i < 4 && last == 200; i++ {
		last = a.do("POST", "/v1/blobs", map[string]any{"size": 1 << 20}, nil)
	}
	a.want(507, last) // the daily allowance is 3 MB
}

func TestLimits(t *testing.T) {
	w := start(t, func(c *Config) { c.NoLimits = false })
	a := w.join("guest_one", "")
	for i := range 40 {
		if c := a.do("POST", "/v1/invites", nil, nil); c == 429 {
			if i < 10 || a.header.Get("Retry-After") == "" {
				t.Fatalf("limited after %d requests, %v", i, a.header)
			}
			return
		}
	}
	t.Fatal("no limit")
}

func TestGameRoom(t *testing.T) {
	w := start(t)
	a, b, c := w.join("guest_one", ""), w.join("guest_two", ""), w.join("guest_three", "")
	b.connect()
	b.next("idle")
	var rm roomView
	a.want(200, a.do("POST", "/v1/rooms", map[string]string{"kind": "ludo"}, &rm))
	path := "/v1/rooms/" + rm.ID
	none, secret := map[string]any{}, map[string]any{"secret": rm.Secret}
	a.want(409, a.do("POST", path+"/start", none, nil)) // alone
	b.want(404, b.do("POST", path+"/join", map[string]any{"secret": "guess"}, nil))
	b.want(404, b.do("GET", path, nil, nil))
	b.want(200, b.do("POST", path+"/join", secret, nil))
	b.want(200, b.do("POST", path+"/join", secret, nil)) // again: a reconnect
	b.want(403, b.do("POST", path+"/start", none, nil))
	a.want(200, a.do("POST", path+"/start", none, nil))
	c.want(409, c.do("POST", path+"/join", secret, nil))
	f := b.next("room")
	for f.Room.Status != "playing" {
		f = b.next("room")
	}
	if f.Room.You != 1 || len(f.Room.Seats) != 2 || f.Room.Seats[0].Online || !f.Room.Seats[1].Online || f.Room.Left <= 0 {
		t.Fatalf("%+v", f.Room)
	}
	// The server decides who moves and what is legal.
	live := w.srv.rooms.m[rm.ID]
	live.mu.Lock()
	turn := live.game.Turn()
	live.mu.Unlock()
	players := []*phone{a, b}
	players[1-turn].fails(409, "not_your_turn", "POST", path+"/action", map[string]any{"action": map[string]any{"type": "roll"}})
	players[turn].want(409, players[turn].do("POST", path+"/action", map[string]any{"action": map[string]any{"type": "cheat"}}, nil))

	// The table is the same after a server restart.
	table := func() []byte {
		var v map[string]any
		a.want(200, a.do("GET", path, nil, &v))
		for _, k := range []string{"timeLeft", "seats", "events"} {
			delete(v, k)
		}
		x, _ := json.Marshal(v)
		return x
	}
	before := table()
	w.down()
	w.up()
	if after := table(); !bytes.Equal(before, after) {
		t.Fatalf("\n%s\n%s", before, after)
	}
	// Leaving ends a two player game and keeps the room for a rematch.
	b.want(200, b.do("POST", path+"/leave", none, nil))
	a.want(200, a.do("GET", path, nil, &rm))
	if rm.Status != "done" {
		t.Fatalf("%+v", rm)
	}
	a.want(200, a.do("POST", path+"/rematch", none, nil))
	a.want(200, a.do("POST", path+"/leave", none, nil))
	a.want(404, a.do("GET", path, nil, nil))
}

func TestComputerPlayersAndTimeoutsFinishEveryGame(t *testing.T) {
	for _, kind := range []string{"ludo", "vannam", "santhai"} {
		t.Run(kind, func(t *testing.T) {
			w := start(t, func(c *Config) {
				c.TurnTimeout, c.AwayTimeout, c.BotDelay = time.Millisecond, time.Millisecond, time.Millisecond
			})
			a := w.join("guest_one", "")
			var rm roomView
			a.want(200, a.do("POST", "/v1/rooms", map[string]string{"kind": kind}, &rm))
			path := "/v1/rooms/" + rm.ID
			a.want(200, a.do("POST", path+"/addBot", map[string]any{}, nil))
			a.want(200, a.do("POST", path+"/start", map[string]any{}, nil))
			for end := time.Now().Add(90 * time.Second); rm.Status != "done"; time.Sleep(20 * time.Millisecond) {
				if time.Now().After(end) {
					t.Fatalf("still running at revision %d", rm.Rev)
				}
				rm = roomView{}
				a.want(200, a.do("GET", path, nil, &rm))
			}
		})
	}
}

func TestPageAndHeaders(t *testing.T) {
	w := start(t, func(c *Config) { c.Name = `<script>alert(1)</script>` })
	p := &phone{w: w}
	var b []byte
	p.want(200, p.do("GET", "/", nil, &b))
	if bytes.Contains(b, []byte("<script>alert")) || !strings.Contains(p.header.Get("Content-Security-Policy"), "default-src 'none'") {
		t.Fatalf("%s", b)
	}
	p.want(404, p.do("GET", "/etc/passwd", nil, nil))
	p.want(200, p.do("GET", "/healthz", nil, nil))
}

func TestPairingBox(t *testing.T) {
	w := start(t)
	old := w.join("oldphone", "")
	fresh := &phone{w: w} // has no account yet
	fresh.fails(401, "unauthorized", "POST", "/v1/pair", nil)
	var box struct{ ID string }
	old.want(200, old.do("POST", "/v1/pair", nil, &box))

	got := make(chan []byte, 1)
	go func() { // the old phone waits before the new one has answered
		var b []byte
		old.do("GET", "/v1/pair/"+box.ID+"/new", nil, &b)
		got <- b
	}()
	time.Sleep(50 * time.Millisecond)
	fresh.want(200, fresh.do("PUT", "/v1/pair/"+box.ID+"/new", []byte("public key"), nil))
	select {
	case b := <-got:
		if string(b) != "public key" {
			t.Fatalf("got %q", b)
		}
	case <-time.After(5 * time.Second):
		t.Fatal("the waiting phone was not woken")
	}
	fresh.fails(409, "already_used", "PUT", "/v1/pair/"+box.ID+"/new", []byte("attacker"))
	fresh.fails(404, "not_found", "PUT", "/v1/pair/"+box.ID+"/other", []byte("x"))
	fresh.fails(404, "not_found", "GET", "/v1/pair/unknown/new", nil)
	fresh.fails(400, "note", "PUT", "/v1/pair/"+box.ID+"/old", bytes.Repeat([]byte{1}, pairMax+1))
	old.want(200, old.do("PUT", "/v1/pair/"+box.ID+"/old", []byte("sealed account"), nil))
	var b []byte
	fresh.want(200, fresh.do("GET", "/v1/pair/"+box.ID+"/old", nil, &b))
	if string(b) != "sealed account" {
		t.Fatalf("got %q", b)
	}
	w.srv.pairs.m[box.ID].made = time.Now().Add(-pairLife - time.Second)
	fresh.fails(404, "not_found", "GET", "/v1/pair/"+box.ID+"/old", nil)
}
