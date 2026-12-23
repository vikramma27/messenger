package games

import (
	"encoding/json"
	"errors"
	"fmt"
)

// Ludo: 52-square ring, 6-square home column, 4 tokens per seat.
// Token position: -1 base, 0..50 ring progress from own start, 51..56 home column (56 = home).

const (
	ludoRing     = 52
	ludoLastRing = 50
	ludoHomePos  = 56
)

type ludoState struct {
	Seats  int     `json:"seats"`
	Corner []int   `json:"corner"`
	Tok    [][]int `json:"tok"`
	Turn   int     `json:"turn"`
	Phase  string  `json:"phase"` // roll | move | over
	Dice   int     `json:"dice"`  // last roll, 0 before the first
	Sixes  int     `json:"sixes"` // consecutive sixes in the current chain
	Out    []bool  `json:"out"`   // seat left the game
	Ranks  []int   `json:"ranks"` // seats that finished, in order
	Left   []int   `json:"left"`  // seats that forfeited, in order
	Over   bool    `json:"over"`
	Res    *Result `json:"result,omitempty"`
}

type ludoGame struct {
	s   ludoState
	rng RNG
	ev  []Event
}

func newLudo(seats int, rng RNG) Game {
	s := ludoState{Seats: seats, Phase: "roll", Out: make([]bool, seats), Ranks: []int{}, Left: []int{}}
	s.Corner = make([]int, seats)
	s.Tok = make([][]int, seats)
	for i := 0; i < seats; i++ {
		s.Corner[i] = i
		s.Tok[i] = []int{-1, -1, -1, -1}
	}
	if seats == 2 {
		s.Corner[1] = 2
	}
	return &ludoGame{s: s, rng: rngOrDefault(rng)}
}

func restoreLudo(b []byte, rng RNG) (Game, error) {
	var s ludoState
	if err := json.Unmarshal(b, &s); err != nil {
		return nil, fmt.Errorf("ludo snapshot: %w", err)
	}
	if err := s.validate(); err != nil {
		return nil, fmt.Errorf("ludo snapshot: %w", err)
	}
	return &ludoGame{s: s, rng: rngOrDefault(rng)}, nil
}

func (s *ludoState) validate() error {
	bad := errors.New("invalid state")
	if s.Seats < 2 || s.Seats > 4 || len(s.Corner) != s.Seats || len(s.Tok) != s.Seats || len(s.Out) != s.Seats {
		return bad
	}
	seenC := map[int]bool{}
	for i := 0; i < s.Seats; i++ {
		c := s.Corner[i]
		if c < 0 || c > 3 || seenC[c] || len(s.Tok[i]) != 4 {
			return bad
		}
		seenC[c] = true
		for _, p := range s.Tok[i] {
			if p < -1 || p > ludoHomePos {
				return bad
			}
		}
	}
	if s.Turn < 0 || s.Turn >= s.Seats || s.Dice < 0 || s.Dice > 6 || s.Sixes < 0 || s.Sixes > 2 {
		return bad
	}
	if s.Phase != "roll" && s.Phase != "move" && s.Phase != "over" {
		return bad
	}
	if s.Phase == "move" && s.Dice == 0 {
		return bad
	}
	if (s.Phase == "over") != s.Over || (s.Over && s.Res == nil) {
		return bad
	}
	seen := map[int]bool{}
	for _, l := range [][]int{s.Ranks, s.Left} {
		for _, x := range l {
			if x < 0 || x >= s.Seats || seen[x] {
				return bad
			}
			seen[x] = true
		}
	}
	for _, x := range s.Left {
		if !s.Out[x] {
			return bad
		}
	}
	if s.Over {
		r := s.Res
		if r.Winner < 0 || r.Winner >= s.Seats || len(r.Ranks) == 0 || len(r.Ranks) > s.Seats {
			return bad
		}
		for _, x := range r.Ranks {
			if x < 0 || x >= s.Seats {
				return bad
			}
		}
	} else if s.Out[s.Turn] || s.finished(s.Turn) {
		return bad
	}
	return nil
}

func (s *ludoState) finished(seat int) bool {
	for _, p := range s.Tok[seat] {
		if p != ludoHomePos {
			return false
		}
	}
	return true
}

func (s *ludoState) active(seat int) bool { return !s.Out[seat] && !s.finished(seat) }

func ludoSafe(sq int) bool { return sq%13 == 0 || sq%13 == 8 }

// ring returns the ring square of progress p for seat, or -1 when off the ring.
func (s *ludoState) ring(seat, p int) int {
	if p < 0 || p > ludoLastRing {
		return -1
	}
	return (s.Corner[seat]*13 + p) % ludoRing
}

// blocked reports whether an opposing block (>=2 tokens of one seat) sits on ring square sq.
func (s *ludoState) blocked(sq, seat int) bool {
	for o := 0; o < s.Seats; o++ {
		if o == seat {
			continue
		}
		n := 0
		for _, p := range s.Tok[o] {
			if s.ring(o, p) == sq {
				n++
			}
		}
		if n >= 2 {
			return true
		}
	}
	return false
}

// target returns where token t of seat would go with dice, if the move is legal.
func (s *ludoState) target(seat, t, dice int) (int, bool) {
	if t < 0 || t > 3 || dice < 1 || dice > 6 {
		return 0, false
	}
	pos := s.Tok[seat][t]
	if pos == -1 {
		if dice != 6 || s.blocked(s.ring(seat, 0), seat) {
			return 0, false
		}
		return 0, true
	}
	to := pos + dice
	if pos == ludoHomePos || to > ludoHomePos {
		return 0, false
	}
	for q := pos + 1; q <= to && q <= ludoLastRing; q++ {
		if s.blocked(s.ring(seat, q), seat) {
			return 0, false
		}
	}
	return to, true
}

func (s *ludoState) moves(seat, dice int) []int {
	var m []int
	for t := 0; t < 4; t++ {
		if _, ok := s.target(seat, t, dice); ok {
			m = append(m, t)
		}
	}
	return m
}

// victims lists (seat, token) of opposing tokens captured by landing on progress `to`.
func (s *ludoState) victims(seat, to int) [][2]int {
	sq := s.ring(seat, to)
	if sq < 0 || ludoSafe(sq) {
		return nil
	}
	var v [][2]int
	for o := 0; o < s.Seats; o++ {
		if o == seat {
			continue
		}
		for t, p := range s.Tok[o] {
			if s.ring(o, p) == sq {
				v = append(v, [2]int{o, t})
			}
		}
	}
	return v
}

func (g *ludoGame) emit(t string, seat int, data any) {
	g.ev = append(g.ev, Event{Type: t, Seat: seat, Data: data})
}

func (g *ludoGame) Turn() int {
	if g.s.Over {
		return -1
	}
	return g.s.Turn
}

func (g *ludoGame) Result() *Result {
	if g.s.Res == nil {
		return nil
	}
	r := *g.s.Res
	r.Ranks = copyInts(r.Ranks)
	return &r
}

func (g *ludoGame) Snapshot() ([]byte, error) { return json.Marshal(&g.s) }

func (g *ludoGame) Apply(seat int, raw json.RawMessage) ([]Event, error) {
	s := &g.s
	if s.Over {
		return nil, ErrOver
	}
	var a struct {
		Type  string `json:"type"`
		Token *int   `json:"token"`
	}
	if err := parseAction(raw, &a); err != nil {
		return nil, err
	}
	if a.Type != "roll" && a.Type != "move" {
		return nil, ErrBadAction
	}
	if seat != s.Turn {
		return nil, ErrNotYourTurn
	}
	switch a.Type {
	case "roll":
		if s.Phase != "roll" {
			return nil, ErrIllegal
		}
		g.ev = nil
		g.roll()
	case "move":
		if s.Phase != "move" {
			return nil, ErrIllegal
		}
		if a.Token == nil {
			return nil, ErrBadAction
		}
		to, ok := s.target(seat, *a.Token, s.Dice)
		if !ok {
			return nil, ErrIllegal
		}
		g.ev = nil
		g.move(*a.Token, to)
	}
	return g.ev, nil
}

func (g *ludoGame) roll() {
	s := &g.s
	d := pick(g.rng, 6) + 1
	s.Dice = d
	g.emit("roll", s.Turn, map[string]any{"dice": d})
	if d == 6 {
		s.Sixes++
		if s.Sixes >= 3 {
			g.emit("tripleSix", s.Turn, nil)
			g.next()
			return
		}
	} else {
		s.Sixes = 0
	}
	if len(s.moves(s.Turn, d)) == 0 {
		g.emit("noMove", s.Turn, map[string]any{"dice": d})
		g.next()
		return
	}
	s.Phase = "move"
}

func (g *ludoGame) move(t, to int) {
	s := &g.s
	seat := s.Turn
	from := s.Tok[seat][t]
	caught := s.victims(seat, to)
	s.Tok[seat][t] = to
	g.emit("move", seat, map[string]any{"token": t, "from": from, "to": to, "ring": s.ring(seat, to)})
	for _, v := range caught {
		s.Tok[v[0]][v[1]] = -1
		g.emit("capture", seat, map[string]any{"victim": v[0], "token": v[1]})
	}
	if s.finished(seat) {
		s.Ranks = append(s.Ranks, seat)
		g.emit("finish", seat, map[string]any{"rank": len(s.Ranks)})
		if g.checkEnd() {
			return
		}
		g.next()
		return
	}
	if to == ludoHomePos {
		g.emit("home", seat, map[string]any{"token": t})
	}
	if s.Dice == 6 || len(caught) > 0 || to == ludoHomePos {
		s.Phase = "roll"
		return
	}
	g.next()
}

// next passes the turn to the next seat still playing.
func (g *ludoGame) next() {
	s := &g.s
	s.Sixes = 0
	s.Phase = "roll"
	for i := 1; i <= s.Seats; i++ {
		n := (s.Turn + i) % s.Seats
		if s.active(n) {
			s.Turn = n
			return
		}
	}
}

// checkEnd closes the game when at most one seat is still unfinished.
func (g *ludoGame) checkEnd() bool {
	s := &g.s
	var rem []int
	for i := 0; i < s.Seats; i++ {
		if s.active(i) {
			rem = append(rem, i)
		}
	}
	if len(rem) > 1 {
		return false
	}
	ranks := append(copyInts(s.Ranks), rem...)
	for i := len(s.Left) - 1; i >= 0; i-- {
		ranks = append(ranks, s.Left[i])
	}
	s.Over, s.Phase = true, "over"
	s.Res = &Result{Winner: ranks[0], Ranks: ranks}
	g.emit("gameOver", ranks[0], map[string]any{"ranks": ranks})
	return true
}

func (g *ludoGame) Forfeit(seat int) []Event {
	s := &g.s
	if s.Over || seat < 0 || seat >= s.Seats || s.Out[seat] || s.finished(seat) {
		return nil
	}
	g.ev = nil
	s.Out[seat] = true
	s.Left = append(s.Left, seat)
	for t := range s.Tok[seat] {
		s.Tok[seat][t] = -1
	}
	g.emit("forfeit", seat, nil)
	if !g.checkEnd() && s.Turn == seat {
		g.next()
	}
	return g.ev
}

func (g *ludoGame) Auto(seat int) json.RawMessage {
	s := &g.s
	if s.Over || seat != s.Turn {
		return nil
	}
	if s.Phase == "roll" {
		return json.RawMessage(`{"type":"roll"}`)
	}
	best, bestScore := -1, -1<<30
	for _, t := range s.moves(seat, s.Dice) {
		to, _ := s.target(seat, t, s.Dice)
		sc := to
		switch {
		case to == ludoHomePos:
			sc += 1000
		case s.Tok[seat][t] == -1:
			sc += 500
		}
		if v := s.victims(seat, to); len(v) > 0 {
			sc += 800
		}
		if sq := s.ring(seat, to); sq >= 0 && ludoSafe(sq) || to > ludoLastRing {
			sc += 150
		}
		for u, p := range s.Tok[seat] {
			if u != t && p == to && to >= 0 && to <= ludoLastRing {
				sc += 100 // forms a block
			}
		}
		if sc > bestScore {
			best, bestScore = t, sc
		}
	}
	if best < 0 {
		return nil
	}
	return rawf(`{"type":"move","token":%d}`, best)
}

func (g *ludoGame) legal(seat int) []map[string]any {
	s := &g.s
	l := []map[string]any{}
	if s.Over || seat != s.Turn {
		return l
	}
	if s.Phase == "roll" {
		return append(l, entry("roll"))
	}
	for _, t := range s.moves(seat, s.Dice) {
		to, _ := s.target(seat, t, s.Dice)
		l = append(l, entry("move", "token", t, "to", to))
	}
	return l
}

type ludoPlayerView struct {
	Seat     int   `json:"seat"`
	Corner   int   `json:"corner"`
	Tokens   []int `json:"tokens"`
	Ring     []int `json:"ring"`
	Home     int   `json:"home"`
	Out      bool  `json:"out"`
	Finished bool  `json:"finished"`
	Rank     int   `json:"rank"` // 1-based finishing rank, 0 while playing
	Start    int   `json:"start"`
}

// View: nothing is hidden in ludo; every seat and spectators see the same board.
func (g *ludoGame) View(seat int) any {
	s := &g.s
	players := make([]ludoPlayerView, s.Seats)
	for i := range players {
		p := ludoPlayerView{Seat: i, Corner: s.Corner[i], Tokens: copyInts(s.Tok[i]), Ring: make([]int, 4),
			Out: s.Out[i], Finished: s.finished(i), Start: s.Corner[i] * 13}
		for t, pos := range s.Tok[i] {
			p.Ring[t] = s.ring(i, pos)
			if pos == ludoHomePos {
				p.Home++
			}
		}
		for r, x := range s.Ranks {
			if x == i {
				p.Rank = r + 1
			}
		}
		players[i] = p
	}
	phase := s.Phase
	var res any
	if s.Res != nil {
		res = g.Result()
	}
	return map[string]any{
		"kind": "ludo", "turn": g.Turn(), "phase": phase, "seat": seat, "dice": s.Dice, "sixes": s.Sixes,
		"safe": []int{0, 8, 13, 21, 26, 34, 39, 47}, "players": players, "legal": g.legal(seat), "result": res,
	}
}
