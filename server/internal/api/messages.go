package api

import (
	"context"
	"encoding/json"
	"log/slog"
	"net/http"
	"sync"
	"time"

	"github.com/coder/websocket"

	"relay/internal/store"
)

const (
	maxBody      = 256 << 10 // one encrypted envelope
	maxEnvelopes = 500       // one request
	pageSize     = 50        // deliveries in flight before an acknowledgement is needed
	pingEvery    = 50 * time.Second
	writeTimeout = 15 * time.Second
)

func (s *Server) send(r *request) error {
	var q struct {
		Envelopes []store.Envelope `json:"envelopes"`
	}
	if err := r.read(&q, 24<<20); err != nil {
		return err
	}
	if len(q.Envelopes) == 0 || len(q.Envelopes) > maxEnvelopes {
		return bad("envelopes")
	}
	for _, e := range q.Envelopes {
		if (e.Kind != "pre" && e.Kind != "msg") || len(e.Body) == 0 || len(e.Body) > maxBody || len(e.GUID) < 8 || len(e.GUID) > 64 || e.TTL < 0 {
			return bad("envelope")
		}
	}
	mis, ts, err := s.st.Enqueue(r.account, r.device, q.Envelopes)
	if err != nil {
		return err
	}
	if len(mis) > 0 {
		return fail{status: http.StatusConflict, code: "device_mismatch", detail: mis}
	}
	for _, e := range q.Envelopes {
		if e.Ephemeral {
			s.hub.push(e.To, e.Device, event{T: "msgs", Msgs: []store.Delivery{{GUID: e.GUID, From: r.account, FromDevice: r.device, Kind: e.Kind, Body: e.Body, TS: ts}}})
		} else {
			s.hub.wake(e.To, e.Device)
		}
	}
	return r.reply(map[string]int64{"ts": ts})
}

// event is one server-to-client WebSocket frame.
type event struct {
	T    string           `json:"t"` // msgs, idle, room
	Msgs []store.Delivery `json:"msgs,omitempty"`
	Room any              `json:"room,omitempty"`
}

// command is one client-to-server WebSocket frame.
type command struct {
	T   string  `json:"t"` // ack
	IDs []int64 `json:"ids"`
}

type devKey struct {
	account string
	device  int64
}

// conn is one connected device. The mailbox stays in the database; the
// connection only remembers how far it has read.
type conn struct {
	wake   chan struct{} // new mail or an acknowledgement
	events chan event    // ephemeral messages and game states
	cancel context.CancelFunc
}

type hub struct {
	st *store.Store
	mu sync.Mutex
	m  map[devKey]*conn
}

func newHub(st *store.Store) *hub { return &hub{st: st, m: map[devKey]*conn{}} }

func (h *hub) wake(account string, device int64) {
	h.mu.Lock()
	c := h.m[devKey{account, device}]
	h.mu.Unlock()
	if c != nil {
		c.nudge()
	}
}

func (c *conn) nudge() {
	select {
	case c.wake <- struct{}{}:
	default: // already pending
	}
}

func (h *hub) push(account string, device int64, e event) {
	h.mu.Lock()
	c := h.m[devKey{account, device}]
	h.mu.Unlock()
	if c == nil {
		return
	}
	select {
	case c.events <- e:
	default: // a slow phone loses typing hints, never messages
	}
}

// pushAll sends to every connected device of an account and says whether one was there.
func (h *hub) pushAll(account string, e event) {
	for d := range h.connected(account) {
		h.push(account, d, e)
	}
}

func (h *hub) connected(account string) map[int64]bool {
	h.mu.Lock()
	defer h.mu.Unlock()
	out := map[int64]bool{}
	for k := range h.m {
		if k.account == account {
			out[k.device] = true
		}
	}
	return out
}

func (h *hub) online(account string) bool { return len(h.connected(account)) > 0 }

// drop disconnects a device, or all devices of an account when device is 0.
func (h *hub) drop(account string, device int64) {
	h.mu.Lock()
	defer h.mu.Unlock()
	for k, c := range h.m {
		if k.account == account && (device == 0 || k.device == device) {
			c.cancel()
		}
	}
}

func (h *hub) closeAll() {
	h.mu.Lock()
	defer h.mu.Unlock()
	for _, c := range h.m {
		c.cancel()
	}
}

func (s *Server) socket(r *request) error {
	ws, err := websocket.Accept(r.w, r.Request, &websocket.AcceptOptions{CompressionMode: websocket.CompressionDisabled})
	if err != nil {
		return nil // Accept has already answered
	}
	defer ws.CloseNow()
	ws.SetReadLimit(64 << 10)
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	c := &conn{wake: make(chan struct{}, 1), events: make(chan event, 64), cancel: cancel}
	key := devKey{r.account, r.device}
	s.hub.mu.Lock()
	if old := s.hub.m[key]; old != nil {
		old.cancel() // the newest connection wins
	}
	s.hub.m[key] = c
	s.hub.mu.Unlock()
	s.rooms.presence(r.account)
	defer func() {
		s.hub.mu.Lock()
		if s.hub.m[key] == c {
			delete(s.hub.m, key)
		}
		s.hub.mu.Unlock()
		s.rooms.presence(r.account)
	}()

	acks := make(chan int, 8)
	go func() {
		defer cancel()
		for {
			_, b, err := ws.Read(ctx)
			if err != nil {
				return
			}
			var q command
			if json.Unmarshal(b, &q) != nil || q.T != "ack" || len(q.IDs) == 0 || len(q.IDs) > 4*pageSize {
				continue
			}
			if err := s.st.Ack(r.account, r.device, q.IDs); err != nil {
				slog.Error("acknowledge", "err", err)
				return
			}
			select {
			case acks <- len(q.IDs):
			case <-ctx.Done():
				return
			}
		}
	}()

	write := func(e event) error {
		b, err := json.Marshal(e)
		if err != nil {
			return err
		}
		wc, done := context.WithTimeout(ctx, writeTimeout)
		defer done()
		return ws.Write(wc, websocket.MessageText, b)
	}
	c.nudge()
	ping := time.NewTicker(pingEvery)
	defer ping.Stop()
	var after int64
	flight, idle := 0, false
	for {
		select {
		case <-ctx.Done():
			_ = ws.Close(websocket.StatusGoingAway, "")
			return nil
		case e := <-c.events:
			if write(e) != nil {
				return nil
			}
			continue
		case <-ping.C:
			pc, done := context.WithTimeout(ctx, writeTimeout)
			err := ws.Ping(pc)
			done()
			if err != nil {
				return nil
			}
			continue
		case n := <-acks:
			flight = max(0, flight-n)
		case <-c.wake:
		}
		for flight < pageSize {
			msgs, err := s.st.Pending(r.account, r.device, after, pageSize-flight)
			if err != nil {
				slog.Error("mailbox", "err", err)
				return nil
			}
			if len(msgs) == 0 {
				if flight == 0 && !idle {
					idle = true
					if write(event{T: "idle"}) != nil { // the queue is empty: the app is up to date
						return nil
					}
				}
				break
			}
			idle = false
			if write(event{T: "msgs", Msgs: msgs}) != nil {
				return nil
			}
			after = msgs[len(msgs)-1].ID
			flight += len(msgs)
		}
	}
}
