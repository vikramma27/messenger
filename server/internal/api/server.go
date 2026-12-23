// Package api is the HTTP and WebSocket surface of the relay. It moves
// ciphertext and public keys; it never receives anything it could read.
package api

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net"
	"net/http"
	"runtime/debug"
	"strings"
	"sync"
	"time"

	"relay/internal/store"
)

// Config is what the operator can tune. Zero durations get safe defaults.
type Config struct {
	Name        string // shown to people who join
	Version     string
	OpenSignup  bool // false: an invite is needed
	MaxBlob     int64
	DailyBlobs  int64 // bytes per account and day
	BlobLife    time.Duration
	BlobDir     string
	TrustProxy  bool // take the client address from X-Forwarded-For
	TURN        func(user string) *TURNCredentials
	TurnTimeout time.Duration // time to act in a game
	AwayTimeout time.Duration // the same for a player who is offline
	BotDelay    time.Duration
	NoLimits    bool // tests only: no rate limits
}

type TURNCredentials struct {
	URLs       []string `json:"urls"`
	Username   string   `json:"username"`
	Credential string   `json:"credential"`
	TTL        int64    `json:"ttl"`
}

type Server struct {
	cfg    Config
	st     *store.Store
	hub    *hub
	rooms  *rooms
	limit  *limiter
	nonces nonces
	pairs  pairs
	mux    *http.ServeMux
}

func New(cfg Config, st *store.Store) (*Server, error) {
	def := func(p *time.Duration, d time.Duration) {
		if *p == 0 {
			*p = d
		}
	}
	def(&cfg.TurnTimeout, 60*time.Second)
	def(&cfg.AwayTimeout, 20*time.Second)
	def(&cfg.BotDelay, 900*time.Millisecond)
	def(&cfg.BlobLife, 30*24*time.Hour)
	s := &Server{cfg: cfg, st: st, hub: newHub(st), mux: http.NewServeMux(),
		limit: &limiter{off: cfg.NoLimits, m: map[string]*bucket{}}, nonces: nonces{m: map[string]time.Time{}}, pairs: pairs{m: map[string]*pairBox{}}}
	var err error
	if s.rooms, err = loadRooms(s); err != nil {
		return nil, err
	}
	s.routes()
	return s, nil
}

// Close stops timers and connections.
func (s *Server) Close() {
	s.rooms.close()
	s.hub.closeAll()
}

func (s *Server) routes() {
	open := func(p string, perMinute int, h func(*request) error) {
		s.mux.HandleFunc(p, s.wrap(p, perMinute, false, h))
	}
	auth := func(p string, perMinute int, h func(*request) error) {
		s.mux.HandleFunc(p, s.wrap(p, perMinute, true, h))
	}
	open("GET /healthz", 0, func(r *request) error { return r.reply(map[string]string{"status": "ok"}) })
	open("GET /{$}", 60, s.page)
	open("GET /v1/server", 60, s.info)
	open("POST /v1/accounts", 10, s.register)
	open("POST /v1/auth/challenge", 60, s.challenge)
	open("POST /v1/auth/token", 60, s.token)
	open("POST /v1/auth/recover", 10, s.recover)

	auth("POST /v1/pair", 10, s.createPair)
	open("PUT /v1/pair/{id}/{slot}", 20, s.putPair)
	open("GET /v1/pair/{id}/{slot}", 60, s.getPair)

	auth("GET /v1/accounts/me", 60, s.me)
	auth("PATCH /v1/accounts/me", 20, s.updateMe)
	auth("DELETE /v1/accounts/me", 5, s.deleteMe)
	auth("GET /v1/devices", 60, s.devices)
	auth("DELETE /v1/devices/{id}", 20, s.removeDevice)
	auth("GET /v1/handles/{handle}", 20, s.lookup)
	auth("POST /v1/invites", 10, s.invite)

	auth("GET /v1/keys", 60, s.keyCounts)
	auth("PUT /v1/keys", 30, s.putKeys)
	auth("GET /v1/keys/{account}", 120, s.bundles)

	auth("POST /v1/messages", 1200, s.send)
	auth("GET /v1/ws", 60, s.socket)
	auth("GET /v1/turn", 60, s.turn)

	auth("POST /v1/blobs", 240, s.createBlob)
	auth("HEAD /v1/blobs/{id}", 600, s.blobOffset)
	auth("PATCH /v1/blobs/{id}", 1200, s.appendBlob)
	auth("GET /v1/blobs/{id}", 1200, s.getBlob)
	auth("DELETE /v1/blobs/{id}", 240, s.dropBlob)

	auth("GET /v1/rooms", 60, s.listRooms)
	auth("POST /v1/rooms", 20, s.createRoom)
	auth("GET /v1/rooms/{id}", 120, s.getRoom)
	auth("POST /v1/rooms/{id}/{op}", 600, s.roomOp)
}

func (s *Server) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	h := w.Header()
	h.Set("X-Content-Type-Options", "nosniff")
	h.Set("Referrer-Policy", "no-referrer")
	h.Set("Cache-Control", "no-store")
	h.Set("Strict-Transport-Security", "max-age=31536000")
	s.mux.ServeHTTP(w, r)
}

// Run performs the periodic clean-up until ctx ends.
func (s *Server) Run(ctx context.Context) {
	t := time.NewTicker(10 * time.Minute)
	defer t.Stop()
	for {
		if err := s.upkeep(); err != nil {
			slog.Error("upkeep", "err", err)
		}
		select {
		case <-ctx.Done():
			return
		case <-t.C:
		}
	}
}

func (s *Server) upkeep() error {
	ids, err := s.st.Cleanup(s.cfg.BlobLife)
	for _, id := range ids {
		s.unlinkBlob(id)
	}
	s.rooms.expire(7 * 24 * time.Hour)
	s.limit.sweep()
	return err
}

// ---- request plumbing

// fail is an error the client may see. Everything else becomes "internal".
type fail struct {
	status int
	code   string
	detail any
}

func (f fail) Error() string { return f.code }

func bad(code string) error { return fail{status: http.StatusBadRequest, code: code} }

var (
	errLimited = fail{status: http.StatusTooManyRequests, code: "rate_limited"}
	errAuth    = fail{status: http.StatusForbidden, code: "auth_failed"}
	errNoToken = fail{status: http.StatusUnauthorized, code: "unauthorized"}
)

type request struct {
	*http.Request
	w       http.ResponseWriter
	account string
	device  int64
}

func (r *request) reply(v any) error {
	r.w.Header().Set("Content-Type", "application/json")
	return json.NewEncoder(r.w).Encode(v)
}

func (r *request) read(v any, max int64) error {
	if err := json.NewDecoder(http.MaxBytesReader(r.w, r.Body, max)).Decode(v); err != nil {
		var big *http.MaxBytesError
		if errors.As(err, &big) {
			return fail{status: http.StatusRequestEntityTooLarge, code: "too_large"}
		}
		return bad("bad_json")
	}
	return nil
}

func (s *Server) wrap(route string, perMinute int, needAuth bool, h func(*request) error) http.HandlerFunc {
	return func(w http.ResponseWriter, hr *http.Request) {
		r := &request{Request: hr, w: w}
		err := s.guard(r, route, perMinute, needAuth, h)
		if err == nil {
			return
		}
		f := toFail(err)
		if f.code == "internal" {
			// Only the route pattern is logged: never ids, addresses or bodies.
			slog.Error("request failed", "route", route, "err", err)
		}
		if f.status == http.StatusTooManyRequests {
			w.Header().Set("Retry-After", "30")
		}
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(f.status)
		out := map[string]any{"error": f.code}
		if f.detail != nil {
			out["detail"] = f.detail
		}
		_ = json.NewEncoder(w).Encode(out)
	}
}

func (s *Server) guard(r *request, route string, perMinute int, needAuth bool, h func(*request) error) (err error) {
	defer func() {
		if p := recover(); p != nil {
			slog.Error("handler panic", "route", route, "panic", p, "stack", string(debug.Stack()))
			err = errors.New("panic")
		}
	}()
	who := s.clientIP(r.Request)
	if needAuth {
		tok, ok := strings.CutPrefix(r.Header.Get("Authorization"), "Bearer ")
		if !ok {
			return errNoToken
		}
		r.account, r.device, err = s.st.Authenticate(tok)
		if errors.Is(err, store.ErrNotFound) {
			if !s.limit.allow("badtoken|"+who, 120) {
				return errLimited
			}
			return errNoToken
		} else if err != nil {
			return err
		}
		who = r.account
	}
	if perMinute > 0 && !s.limit.allow(route+"|"+who, perMinute) {
		return errLimited
	}
	return h(r)
}

func toFail(err error) fail {
	var f fail
	switch {
	case errors.As(err, &f):
		return f
	case errors.Is(err, store.ErrNotFound):
		return fail{status: http.StatusNotFound, code: err.Error()}
	case errors.Is(err, store.ErrTaken), errors.Is(err, store.ErrTooMany):
		return fail{status: http.StatusConflict, code: err.Error()}
	case errors.Is(err, store.ErrInvite):
		return fail{status: http.StatusForbidden, code: err.Error()}
	case errors.Is(err, store.ErrFull):
		return fail{status: http.StatusInsufficientStorage, code: err.Error()}
	}
	return fail{status: http.StatusInternalServerError, code: "internal"}
}

func (s *Server) clientIP(r *http.Request) string {
	h, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		h = r.RemoteAddr
	}
	if f := r.Header.Get("X-Forwarded-For"); s.cfg.TrustProxy && f != "" {
		parts := strings.Split(f, ",")
		h = strings.TrimSpace(parts[len(parts)-1])
	}
	if ip := net.ParseIP(h); ip != nil && ip.To4() == nil {
		return ip.Mask(net.CIDRMask(64, 128)).String() // one IPv6 customer is a /64
	}
	return h
}

// limiter is a token bucket per key, held in memory only.
type limiter struct {
	off bool
	mu  sync.Mutex
	m   map[string]*bucket
}

type bucket struct {
	tokens float64
	last   time.Time
}

func (l *limiter) allow(key string, perMinute int) bool {
	if l.off {
		return true
	}
	l.mu.Lock()
	defer l.mu.Unlock()
	t, full := time.Now(), float64(perMinute)
	b := l.m[key]
	if b == nil {
		b = &bucket{full, t}
		l.m[key] = b
	}
	b.tokens = min(full, b.tokens+t.Sub(b.last).Minutes()*full)
	b.last = t
	if b.tokens < 1 {
		return false
	}
	b.tokens--
	return true
}

func (l *limiter) sweep() {
	l.mu.Lock()
	defer l.mu.Unlock()
	for k, b := range l.m {
		if time.Since(b.last) > 2*time.Minute {
			delete(l.m, k)
		}
	}
}
