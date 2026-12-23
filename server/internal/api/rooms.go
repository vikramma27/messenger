package api

import (
	"crypto/rand"
	"crypto/subtle"
	"encoding/json"
	"errors"
	"log/slog"
	"math/big"
	"net/http"
	"sort"
	"sync"
	"time"

	"relay/internal/games"
	"relay/internal/store"
)

// Rooms run the games. Every state change happens here, under the room lock,
// is saved before it is announced, and reaches each player as their own view.

type cryptoRNG struct{}

func (cryptoRNG) Intn(n int) int {
	v, err := rand.Int(rand.Reader, big.NewInt(int64(n)))
	if err != nil {
		panic(err) // no randomness: refuse to deal
	}
	return int(v.Int64())
}

type seat struct {
	Account string `json:"account,omitempty"`
	Bot     bool   `json:"bot,omitempty"`
	Left    bool   `json:"left,omitempty"`
}

type room struct {
	mu    sync.Mutex
	s     *rooms
	timer *time.Timer

	ID       string          `json:"id"`
	Kind     string          `json:"kind"`
	Secret   string          `json:"secret"`
	Host     string          `json:"host"`
	Status   string          `json:"status"` // lobby, playing, done
	Seats    []seat          `json:"seats"`
	Rev      int64           `json:"rev"`
	Updated  int64           `json:"updated"`
	Deadline int64           `json:"deadline,omitempty"`
	Snap     json.RawMessage `json:"snapshot,omitempty"`
	game     games.Game
	events   []games.Event // of the last change only
	gone     bool
}

type rooms struct {
	srv *Server
	mu  sync.Mutex
	m   map[string]*room
}

func loadRooms(s *Server) (*rooms, error) {
	rs := &rooms{srv: s, m: map[string]*room{}}
	all, err := s.st.Rooms()
	if err != nil {
		return nil, err
	}
	for _, b := range all {
		rm := &room{s: rs}
		if err := json.Unmarshal(b, rm); err != nil {
			slog.Error("skip unreadable game room", "err", err)
			continue
		}
		if len(rm.Snap) > 0 {
			if rm.game, err = games.Restore(rm.Kind, rm.Snap, cryptoRNG{}); err != nil {
				slog.Error("skip unreadable game", "kind", rm.Kind, "err", err)
				continue
			}
		}
		rs.m[rm.ID] = rm
		rm.mu.Lock()
		rm.schedule()
		rm.mu.Unlock()
	}
	return rs, nil
}

func (rs *rooms) all() []*room {
	rs.mu.Lock()
	defer rs.mu.Unlock()
	out := make([]*room, 0, len(rs.m))
	for _, r := range rs.m {
		out = append(out, r)
	}
	return out
}

func (rs *rooms) close() {
	for _, r := range rs.all() {
		r.mu.Lock()
		r.gone = true
		r.stop()
		r.mu.Unlock()
	}
}

func (rs *rooms) expire(life time.Duration) {
	for _, r := range rs.all() {
		r.mu.Lock()
		if time.Since(time.UnixMilli(r.Updated)) > life {
			r.remove()
		}
		r.mu.Unlock()
	}
}

// presence refreshes the online marks of rooms this account plays in.
func (rs *rooms) presence(account string) {
	for _, r := range rs.all() {
		r.mu.Lock()
		if r.Status != "done" && r.seatOf(account) >= 0 {
			r.events = nil
			r.schedule()
			r.announce()
		}
		r.mu.Unlock()
	}
}

func (rs *rooms) leaveAll(account string) {
	for _, r := range rs.all() {
		r.mu.Lock()
		if r.seatOf(account) >= 0 {
			if err := r.leave(account); err != nil {
				slog.Error("leave room", "err", err)
			}
		}
		r.mu.Unlock()
	}
}

// ---- one room; every method below needs r.mu

func (r *room) seatOf(account string) int {
	for i, s := range r.Seats {
		if s.Account == account && !s.Left {
			return i
		}
	}
	return -1
}

func (r *room) stop() {
	if r.timer != nil {
		r.timer.Stop()
		r.timer = nil
	}
}

func (r *room) remove() {
	r.gone = true
	r.stop()
	if err := r.s.srv.st.DeleteRoom(r.ID); err != nil {
		slog.Error("delete room", "err", err)
	}
	r.s.mu.Lock()
	delete(r.s.m, r.ID)
	r.s.mu.Unlock()
}

// commit saves the new state and tells everybody.
func (r *room) commit(ev []games.Event) error {
	r.Rev++
	r.Updated = time.Now().UnixMilli()
	r.events = ev
	if r.game != nil {
		b, err := r.game.Snapshot()
		if err != nil {
			return err
		}
		r.Snap = b
		if r.game.Result() != nil {
			r.Status = "done"
		}
	}
	r.schedule()
	b, err := json.Marshal(r)
	if err != nil {
		return err
	}
	if err := r.s.srv.st.SaveRoom(r.ID, b); err != nil {
		return err
	}
	r.announce()
	return nil
}

// schedule arms the clock for the seat that has to act: quick for computer
// players, short for people who are offline, the full time for everyone else.
func (r *room) schedule() {
	r.stop()
	r.Deadline = 0
	if r.Status != "playing" || r.game == nil || r.gone {
		return
	}
	t := r.game.Turn()
	if t < 0 {
		return
	}
	cfg := r.s.srv.cfg
	wait := cfg.TurnTimeout
	switch s := r.Seats[t]; {
	case s.Bot || s.Left:
		wait = cfg.BotDelay
	case !r.s.srv.hub.online(s.Account):
		wait = cfg.AwayTimeout
	}
	if !r.Seats[t].Bot {
		r.Deadline = time.Now().Add(wait).UnixMilli()
	}
	rev := r.Rev
	r.timer = time.AfterFunc(wait, func() {
		r.mu.Lock()
		defer r.mu.Unlock()
		if r.gone || r.Rev != rev || r.Status != "playing" {
			return
		}
		seat := r.game.Turn()
		ev, err := r.game.Apply(seat, r.game.Auto(seat))
		if err != nil {
			slog.Error("automatic move", "kind", r.Kind, "err", err)
			ev = r.game.Forfeit(seat) // never leave a table stuck
		}
		if err := r.commit(ev); err != nil {
			slog.Error("save game", "err", err)
		}
	})
}

type seatView struct {
	seat
	Online bool `json:"online"`
}

type roomView struct {
	ID       string        `json:"id"`
	Kind     string        `json:"kind"`
	Secret   string        `json:"secret"`
	Host     int           `json:"host"`
	Status   string        `json:"status"`
	Rev      int64         `json:"rev"`
	Seats    []seatView    `json:"seats"`
	You      int           `json:"you"`
	MinSeats int           `json:"minSeats"`
	MaxSeats int           `json:"maxSeats"`
	Left     int64         `json:"timeLeft,omitempty"` // ms, so phones need no exact clock
	Game     any           `json:"game,omitempty"`
	Events   []games.Event `json:"events,omitempty"`
}

func (r *room) view(account string) roomView {
	k := kindOf(r.Kind)
	v := roomView{ID: r.ID, Kind: r.Kind, Secret: r.Secret, Host: r.seatOf(r.Host), Status: r.Status, Rev: r.Rev,
		You: r.seatOf(account), MinSeats: k.MinSeats, MaxSeats: k.MaxSeats, Events: r.events}
	for _, s := range r.Seats {
		v.Seats = append(v.Seats, seatView{s, s.Bot || (!s.Left && r.s.srv.hub.online(s.Account))})
	}
	if r.Deadline > 0 {
		v.Left = max(0, r.Deadline-time.Now().UnixMilli())
	}
	if r.game != nil {
		v.Game = r.game.View(v.You)
	}
	return v
}

func (r *room) announce() {
	for _, s := range r.Seats {
		if s.Account != "" && !s.Left {
			r.s.srv.hub.pushAll(s.Account, event{T: "room", Room: r.view(s.Account)})
		}
	}
}

func (r *room) leave(account string) error {
	i := r.seatOf(account)
	if i < 0 {
		return store.ErrNotFound
	}
	var ev []games.Event
	if r.Status == "lobby" {
		r.Seats = append(r.Seats[:i], r.Seats[i+1:]...)
	} else {
		r.Seats[i].Left = true
		if r.Status == "playing" {
			ev = r.game.Forfeit(i)
		}
	}
	people := 0
	for _, s := range r.Seats {
		if s.Account != "" && !s.Left {
			if people == 0 && r.Host == account {
				r.Host = s.Account
			}
			people++
		}
	}
	if people == 0 {
		r.remove()
		return nil
	}
	return r.commit(ev)
}

func kindOf(id string) games.Kind {
	for _, k := range games.Kinds {
		if k.ID == id {
			return k
		}
	}
	return games.Kind{}
}

// ---- requests

func (s *Server) listRooms(r *request) error {
	out := []roomView{}
	for _, rm := range s.rooms.all() {
		rm.mu.Lock()
		if rm.seatOf(r.account) >= 0 && !rm.gone {
			out = append(out, rm.view(r.account))
		}
		rm.mu.Unlock()
	}
	sort.Slice(out, func(i, j int) bool { return out[i].ID < out[j].ID })
	return r.reply(map[string]any{"rooms": out, "kinds": games.Kinds})
}

func (s *Server) createRoom(r *request) error {
	var q struct {
		Kind string `json:"kind"`
	}
	if err := r.read(&q, 1<<10); err != nil {
		return err
	}
	if kindOf(q.Kind).ID == "" {
		return bad("game_unknown")
	}
	mine := 0
	for _, rm := range s.rooms.all() {
		rm.mu.Lock()
		if rm.Host == r.account && rm.Status != "done" {
			mine++
		}
		rm.mu.Unlock()
	}
	if mine >= 10 {
		return fail{status: http.StatusConflict, code: "too_many_rooms"}
	}
	rm := &room{s: s.rooms, ID: store.RandomID(12), Kind: q.Kind, Secret: store.RandomID(16), Host: r.account, Status: "lobby", Seats: []seat{{Account: r.account}}}
	rm.mu.Lock()
	defer rm.mu.Unlock()
	if err := rm.commit(nil); err != nil {
		return err
	}
	s.rooms.mu.Lock()
	s.rooms.m[rm.ID] = rm
	s.rooms.mu.Unlock()
	return r.reply(rm.view(r.account))
}

// room finds and locks a room. The caller must unlock it.
func (s *Server) room(r *request) (*room, error) {
	s.rooms.mu.Lock()
	rm := s.rooms.m[r.PathValue("id")]
	s.rooms.mu.Unlock()
	if rm == nil {
		return nil, store.ErrNotFound
	}
	rm.mu.Lock()
	if rm.gone {
		rm.mu.Unlock()
		return nil, store.ErrNotFound
	}
	return rm, nil
}

func (s *Server) getRoom(r *request) error {
	rm, err := s.room(r)
	if err != nil {
		return err
	}
	defer rm.mu.Unlock()
	if rm.seatOf(r.account) < 0 {
		return store.ErrNotFound
	}
	return r.reply(rm.view(r.account))
}

func conflict(code string) error { return fail{status: http.StatusConflict, code: code} }

func (s *Server) roomOp(r *request) error {
	var q struct {
		Secret string          `json:"secret"`
		Seat   int             `json:"seat"`
		Action json.RawMessage `json:"action"`
	}
	if err := r.read(&q, 16<<10); err != nil {
		return err
	}
	rm, err := s.room(r)
	if err != nil {
		return err
	}
	defer rm.mu.Unlock()
	me, k := rm.seatOf(r.account), kindOf(rm.Kind)
	op := r.PathValue("op")
	if op == "join" {
		if subtle.ConstantTimeCompare([]byte(q.Secret), []byte(rm.Secret)) != 1 {
			return store.ErrNotFound
		}
		switch {
		case me >= 0:
			return r.reply(rm.view(r.account)) // joining twice is a reconnect
		case rm.Status != "lobby":
			return conflict("game_started")
		case len(rm.Seats) >= k.MaxSeats:
			return conflict("room_full")
		}
		rm.Seats = append(rm.Seats, seat{Account: r.account})
		return s.finish(r, rm, nil)
	}
	if me < 0 {
		return store.ErrNotFound
	}
	host := rm.Host == r.account
	switch op {
	case "leave":
		if err := rm.leave(r.account); err != nil {
			return err
		}
		return r.reply(struct{}{})
	case "action":
		if rm.Status != "playing" {
			return conflict("not_playing")
		}
		ev, err := rm.game.Apply(me, q.Action)
		if err != nil {
			return conflict(gameCode(err))
		}
		return s.finish(r, rm, ev)
	case "addBot", "removeBot", "start", "rematch":
		if !host {
			return fail{status: http.StatusForbidden, code: "host_only"}
		}
	default:
		return store.ErrNotFound
	}
	switch op {
	case "addBot":
		if rm.Status != "lobby" || len(rm.Seats) >= k.MaxSeats {
			return conflict("room_full")
		}
		rm.Seats = append(rm.Seats, seat{Bot: true})
	case "removeBot":
		if rm.Status != "lobby" || q.Seat < 0 || q.Seat >= len(rm.Seats) || !rm.Seats[q.Seat].Bot {
			return bad("seat")
		}
		rm.Seats = append(rm.Seats[:q.Seat], rm.Seats[q.Seat+1:]...)
	case "start":
		if rm.Status != "lobby" {
			return conflict("game_started")
		}
		if len(rm.Seats) < k.MinSeats {
			return conflict("need_players")
		}
		g, err := games.New(rm.Kind, len(rm.Seats), cryptoRNG{})
		if err != nil {
			return err
		}
		rm.game, rm.Status = g, "playing"
	case "rematch":
		if rm.Status != "done" {
			return conflict("not_done")
		}
		seats := rm.Seats[:0:0]
		for _, x := range rm.Seats {
			if !x.Left {
				seats = append(seats, x)
			}
		}
		rm.Seats, rm.game, rm.Snap, rm.Status = seats, nil, nil, "lobby"
	}
	return s.finish(r, rm, nil)
}

func (s *Server) finish(r *request, rm *room, ev []games.Event) error {
	if err := rm.commit(ev); err != nil {
		return err
	}
	return r.reply(rm.view(r.account))
}

func gameCode(err error) string {
	for _, e := range []error{games.ErrNotYourTurn, games.ErrIllegal, games.ErrOver, games.ErrBadAction} {
		if errors.Is(err, e) {
			return e.Error()
		}
	}
	return games.ErrIllegal.Error()
}
