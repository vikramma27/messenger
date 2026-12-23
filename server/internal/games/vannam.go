package games

import (
	"encoding/json"
	"errors"
	"fmt"
	"sort"
)

// Vannam: a shed-your-hand colour-matching card game. 108 cards, ids 0..107:
//
//	suit s (0..3) owns ids s*25 .. s*25+24:
//	  +0 the zero; +1..+18 numbers 1-9 two each (id = +1 + (n-1)*2 + copy);
//	  +19,+20 pause; +21,+22 turn; +23,+24 take2
//	100..103 any, 104..107 any4.
const vCards = 108

var vSuitNames = [4]string{"kaavi", "manjal", "pachai", "neelam"}

func vSuit(id int) int {
	if id >= 100 {
		return -1
	}
	return id / 25
}

// vKind returns the kind and (for numbers) the face value.
func vKind(id int) (string, int) {
	switch {
	case id >= 104:
		return "any4", 0
	case id >= 100:
		return "any", 0
	}
	r := id % 25
	switch {
	case r == 0:
		return "num", 0
	case r <= 18:
		return "num", (r-1)/2 + 1
	case r <= 20:
		return "pause", 0
	case r <= 22:
		return "turn", 0
	}
	return "take2", 0
}

func vPoints(id int) int {
	k, v := vKind(id)
	switch k {
	case "num":
		return v
	case "any", "any4":
		return 50
	}
	return 20
}

type vCardView struct {
	ID    int    `json:"id"`
	Suit  string `json:"suit"` // "" for any / any4
	Kind  string `json:"kind"`
	Value int    `json:"value"`
}

func vView(id int) vCardView {
	k, v := vKind(id)
	n := ""
	if s := vSuit(id); s >= 0 {
		n = vSuitNames[s]
	}
	return vCardView{ID: id, Suit: n, Kind: k, Value: v}
}

type vState struct {
	Seats int     `json:"seats"`
	Hands [][]int `json:"hands"`
	Draw  []int   `json:"draw"` // top = last
	Disc  []int   `json:"disc"` // top = last
	Suit  int     `json:"suit"` // suit in force
	Turn  int     `json:"turn"`
	Dir   int     `json:"dir"`
	Phase string  `json:"phase"` // play | drawn | over
	Drawn int     `json:"drawn"` // card drawn this turn, -1 none
	Catch int     `json:"catch"` // seat holding one undeclared card, -1 none
	Out   []bool  `json:"out"`
	Over  bool    `json:"over"`
	Res   *Result `json:"result,omitempty"`
}

type vGame struct {
	s   vState
	rng RNG
	ev  []Event
}

func newVannam(seats int, rng RNG) Game {
	rng = rngOrDefault(rng)
	s := vState{Seats: seats, Dir: 1, Phase: "play", Drawn: -1, Catch: -1, Out: make([]bool, seats)}
	deck := make([]int, vCards)
	for i := range deck {
		deck[i] = i
	}
	shuffle(deck, rng)
	s.Hands = make([][]int, seats)
	for i := range s.Hands {
		s.Hands[i] = []int{}
	}
	for i := 0; i < 7*seats; i++ {
		s.Hands[i%seats] = append(s.Hands[i%seats], deck[len(deck)-1])
		deck = deck[:len(deck)-1]
	}
	// First card: any / any4 go back into the pile, which is reshuffled.
	for tries := 0; ; tries++ {
		top := deck[len(deck)-1]
		if top < 100 {
			break
		}
		if tries > 200 { // cannot realistically happen; keep the loop bounded
			for i := range deck {
				if deck[i] < 100 {
					deck[i], deck[len(deck)-1] = deck[len(deck)-1], deck[i]
					break
				}
			}
			break
		}
		shuffle(deck, rng)
	}
	top := deck[len(deck)-1]
	s.Disc = []int{top}
	s.Draw = deck[:len(deck)-1]
	s.Suit = vSuit(top)
	return &vGame{s: s, rng: rng}
}

func restoreVannam(b []byte, rng RNG) (Game, error) {
	var s vState
	if err := json.Unmarshal(b, &s); err != nil {
		return nil, fmt.Errorf("vannam snapshot: %w", err)
	}
	if err := s.validate(); err != nil {
		return nil, fmt.Errorf("vannam snapshot: %w", err)
	}
	return &vGame{s: s, rng: rngOrDefault(rng)}, nil
}

func (s *vState) validate() error {
	bad := errors.New("invalid state")
	if s.Seats < 2 || s.Seats > 6 || len(s.Hands) != s.Seats || len(s.Out) != s.Seats {
		return bad
	}
	seen := make([]bool, vCards)
	count := 0
	add := func(l []int) bool {
		for _, c := range l {
			if c < 0 || c >= vCards || seen[c] {
				return false
			}
			seen[c] = true
			count++
		}
		return true
	}
	for _, h := range s.Hands {
		if !add(h) {
			return bad
		}
	}
	if !add(s.Draw) || !add(s.Disc) || count != vCards || len(s.Disc) == 0 {
		return bad
	}
	if s.Suit < 0 || s.Suit > 3 || (s.Dir != 1 && s.Dir != -1) || s.Turn < 0 || s.Turn >= s.Seats {
		return bad
	}
	if s.Phase != "play" && s.Phase != "drawn" && s.Phase != "over" {
		return bad
	}
	if (s.Phase == "over") != s.Over || (s.Over && s.Res == nil) {
		return bad
	}
	if s.Phase == "drawn" {
		if s.Drawn != -1 && !containsInt(s.Hands[s.Turn], s.Drawn) {
			return bad
		}
	} else if s.Drawn != -1 {
		return bad
	}
	if s.Catch < -1 || s.Catch >= s.Seats || (s.Catch >= 0 && len(s.Hands[s.Catch]) != 1) {
		return bad
	}
	if !s.Over {
		if s.Out[s.Turn] {
			return bad
		}
		if s.activeCount() < 2 {
			return bad
		}
	} else {
		r := s.Res
		if r.Winner < 0 || r.Winner >= s.Seats || len(r.Ranks) != s.Seats || len(r.Scores) != s.Seats {
			return bad
		}
	}
	return nil
}

func (s *vState) activeCount() int {
	n := 0
	for _, o := range s.Out {
		if !o {
			n++
		}
	}
	return n
}

// nextActive is the next seat in direction dir (-1/+1) that has not left.
func (s *vState) nextActive(from, dir int) int {
	n := from
	for i := 0; i < s.Seats; i++ {
		n = ((n+dir)%s.Seats + s.Seats) % s.Seats
		if !s.Out[n] {
			return n
		}
	}
	return from
}

func (s *vState) top() int { return s.Disc[len(s.Disc)-1] }

func (s *vState) sameFace(a, b int) bool {
	ka, va := vKind(a)
	kb, vb := vKind(b)
	if ka == "any" || ka == "any4" || ka != kb {
		return false
	}
	return ka != "num" || va == vb
}

func (s *vState) hasSuit(seat int) bool {
	for _, c := range s.Hands[seat] {
		if vSuit(c) == s.Suit {
			return true
		}
	}
	return false
}

func (s *vState) playable(seat, c int) bool {
	switch k, _ := vKind(c); k {
	case "any":
		return true
	case "any4":
		return !s.hasSuit(seat)
	}
	return vSuit(c) == s.Suit || s.sameFace(c, s.top())
}

// playableCards lists the cards the seat may play now (turn phase aware).
func (s *vState) playableCards(seat int) []int {
	var l []int
	switch s.Phase {
	case "play":
		for _, c := range s.Hands[seat] {
			if s.playable(seat, c) {
				l = append(l, c)
			}
		}
	case "drawn":
		if s.Drawn >= 0 && s.playable(seat, s.Drawn) {
			l = []int{s.Drawn}
		}
	}
	sort.Ints(l)
	return l
}

func (g *vGame) emit(t string, seat int, data any) {
	g.ev = append(g.ev, Event{Type: t, Seat: seat, Data: data})
}

func (g *vGame) Turn() int {
	if g.s.Over {
		return -1
	}
	return g.s.Turn
}

func (g *vGame) Result() *Result {
	if g.s.Res == nil {
		return nil
	}
	r := *g.s.Res
	r.Ranks, r.Scores = copyInts(r.Ranks), copyInts(r.Scores)
	return &r
}

func (g *vGame) Snapshot() ([]byte, error) { return json.Marshal(&g.s) }

// reshuffle turns the discard pile (except its top card) into a new draw pile.
func (g *vGame) reshuffle() {
	s := &g.s
	if len(s.Disc) <= 1 {
		return
	}
	n := len(s.Disc) - 1
	pile := copyInts(s.Disc[:n])
	s.Disc = []int{s.Disc[n]}
	shuffle(pile, g.rng)
	s.Draw = append(pile, s.Draw...) // draw pile is empty when this runs
	g.emit("reshuffle", -1, map[string]any{"count": n})
}

// give moves up to n cards from the pile into the seat's hand and returns how many.
func (g *vGame) give(seat, n int) int {
	s := &g.s
	got := 0
	for i := 0; i < n; i++ {
		if len(s.Draw) == 0 {
			g.reshuffle()
		}
		if len(s.Draw) == 0 {
			break
		}
		s.Hands[seat] = append(s.Hands[seat], s.Draw[len(s.Draw)-1])
		s.Draw = s.Draw[:len(s.Draw)-1]
		got++
	}
	if s.Catch == seat && len(s.Hands[seat]) != 1 {
		s.Catch = -1
	}
	return got
}

type vAct struct {
	Type string `json:"type"`
	Card *int   `json:"card"`
	Suit string `json:"suit"`
	Last bool   `json:"last"`
	Seat *int   `json:"seat"`
}

func (g *vGame) Apply(seat int, raw json.RawMessage) ([]Event, error) {
	s := &g.s
	if s.Over {
		return nil, ErrOver
	}
	var a vAct
	if err := parseAction(raw, &a); err != nil {
		return nil, err
	}
	switch a.Type {
	case "play", "draw", "pass", "call", "catch":
	default:
		return nil, ErrBadAction
	}
	if seat < 0 || seat >= s.Seats || s.Out[seat] {
		return nil, ErrIllegal
	}
	switch a.Type {
	case "call":
		if s.Catch != seat {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.Catch = -1
		g.emit("last", seat, nil)
	case "catch":
		if a.Seat == nil {
			return nil, ErrBadAction
		}
		t := *a.Seat
		if t < 0 || t >= s.Seats || t == seat || s.Catch != t {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.Catch = -1
		n := g.give(t, 2)
		g.emit("catch", seat, map[string]any{"target": t, "count": n})
	case "draw":
		if seat != s.Turn {
			return nil, ErrNotYourTurn
		}
		if s.Phase != "play" {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.Catch = -1
		n := g.give(seat, 1)
		s.Phase, s.Drawn = "drawn", -1
		if n == 1 {
			s.Drawn = s.Hands[seat][len(s.Hands[seat])-1]
		}
		g.emit("draw", seat, map[string]any{"count": n})
	case "pass":
		if seat != s.Turn {
			return nil, ErrNotYourTurn
		}
		if s.Phase != "drawn" {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.Catch = -1
		g.emit("pass", seat, nil)
		g.advance(seat, 1)
	case "play":
		if seat != s.Turn {
			return nil, ErrNotYourTurn
		}
		if a.Card == nil {
			return nil, ErrBadAction
		}
		c := *a.Card
		if s.Phase == "over" || !containsInt(s.playableCards(seat), c) {
			return nil, ErrIllegal
		}
		k, _ := vKind(c)
		suit := vSuit(c)
		if k == "any" || k == "any4" {
			suit = -1
			for i, n := range vSuitNames {
				if n == a.Suit {
					suit = i
				}
			}
			if suit < 0 {
				return nil, ErrBadAction
			}
		}
		g.ev = nil
		g.play(seat, c, k, suit, a.Last)
	}
	return g.ev, nil
}

func (g *vGame) play(seat, c int, kind string, suit int, last bool) {
	s := &g.s
	s.Catch = -1
	s.Hands[seat] = removeInt(s.Hands[seat], c)
	s.Disc = append(s.Disc, c)
	s.Suit = suit
	s.Drawn, s.Phase = -1, "play"
	g.emit("play", seat, map[string]any{"card": vView(c), "suit": vSuitNames[suit]})
	left := len(s.Hands[seat])
	if left == 1 {
		if last {
			g.emit("last", seat, nil)
		} else {
			s.Catch = seat
		}
	}
	steps := 1
	switch kind {
	case "pause":
		steps = 2
	case "turn":
		s.Dir = -s.Dir
		g.emit("reverse", seat, nil)
		if s.activeCount() == 2 {
			steps = 2
		}
	case "take2", "any4":
		n := 2
		if kind == "any4" {
			n = 4
		}
		v := s.nextActive(seat, s.Dir)
		got := g.give(v, n)
		g.emit("penalty", v, map[string]any{"count": got, "reason": kind})
		steps = 2
	}
	if left == 0 {
		g.finish(seat)
		return
	}
	g.advance(seat, steps)
}

// advance moves the turn `steps` active seats from `from` in the current direction.
func (g *vGame) advance(from, steps int) {
	s := &g.s
	n := from
	for i := 0; i < steps; i++ {
		n = s.nextActive(n, s.Dir)
	}
	s.Turn, s.Phase, s.Drawn = n, "play", -1
}

func (g *vGame) scoreOf(seat int) int {
	t := 0
	for _, c := range g.s.Hands[seat] {
		t += vPoints(c)
	}
	return t
}

// finish ends the round. winner is the seat that goes first in the ranking.
func (g *vGame) finish(winner int) {
	s := &g.s
	scores := make([]int, s.Seats)
	var order []int
	for i := range scores {
		scores[i] = g.scoreOf(i)
		order = append(order, i)
	}
	sort.SliceStable(order, func(x, y int) bool {
		a, b := order[x], order[y]
		if (a == winner) != (b == winner) {
			return a == winner
		}
		if s.Out[a] != s.Out[b] {
			return !s.Out[a]
		}
		return scores[a] < scores[b]
	})
	s.Over, s.Phase, s.Catch, s.Drawn = true, "over", -1, -1
	s.Res = &Result{Winner: winner, Ranks: order, Scores: scores}
	g.emit("gameOver", winner, map[string]any{"scores": scores, "ranks": order})
}

func (g *vGame) Forfeit(seat int) []Event {
	s := &g.s
	if s.Over || seat < 0 || seat >= s.Seats || s.Out[seat] {
		return nil
	}
	g.ev = nil
	s.Out[seat] = true
	if s.Catch == seat {
		s.Catch = -1
	}
	g.emit("forfeit", seat, nil)
	if s.activeCount() < 2 {
		for i, o := range s.Out {
			if !o {
				g.finish(i)
			}
		}
		return g.ev
	}
	if s.Turn == seat {
		g.advance(seat, 1)
	}
	return g.ev
}

func (g *vGame) Auto(seat int) json.RawMessage {
	s := &g.s
	if s.Over || seat < 0 || seat >= s.Seats || s.Out[seat] {
		return nil
	}
	if s.Catch == seat {
		return json.RawMessage(`{"type":"call"}`)
	}
	if seat != s.Turn {
		if s.Catch >= 0 {
			return rawf(`{"type":"catch","seat":%d}`, s.Catch)
		}
		return nil
	}
	cards := s.playableCards(seat)
	if len(cards) == 0 {
		if s.Phase == "drawn" {
			return json.RawMessage(`{"type":"pass"}`)
		}
		return json.RawMessage(`{"type":"draw"}`)
	}
	// Prefer coloured cards that carry the most points, wilds only when forced.
	best, bestScore := -1, -1
	for _, c := range cards {
		k, _ := vKind(c)
		sc := vPoints(c)
		if k == "any" {
			sc = -1
		}
		if k == "any4" {
			sc = -2
		}
		if sc > bestScore || best < 0 {
			best, bestScore = c, sc
		}
	}
	suit := ""
	if k, _ := vKind(best); k == "any" || k == "any4" {
		cnt := [4]int{}
		for _, c := range s.Hands[seat] {
			if su := vSuit(c); su >= 0 {
				cnt[su]++
			}
		}
		bs := 0
		for i := 1; i < 4; i++ {
			if cnt[i] > cnt[bs] {
				bs = i
			}
		}
		suit = fmt.Sprintf(`,"suit":%q`, vSuitNames[bs])
	}
	return rawf(`{"type":"play","card":%d,"last":%t%s}`, best, len(s.Hands[seat]) == 2, suit)
}

func (g *vGame) legal(seat int) []map[string]any {
	s := &g.s
	l := []map[string]any{}
	if s.Over || seat < 0 || seat >= s.Seats || s.Out[seat] {
		return l
	}
	if s.Catch == seat {
		l = append(l, entry("call"))
	} else if s.Catch >= 0 {
		l = append(l, entry("catch", "seat", s.Catch))
	}
	if seat != s.Turn {
		return l
	}
	for _, c := range s.playableCards(seat) {
		e := entry("play", "card", c, "leavesOne", len(s.Hands[seat]) == 2)
		if k, _ := vKind(c); k == "any" || k == "any4" {
			e["suits"] = vSuitNames[:]
		}
		l = append(l, e)
	}
	if s.Phase == "play" {
		l = append(l, entry("draw"))
	} else if s.Phase == "drawn" {
		l = append(l, entry("pass"))
	}
	return l
}

type vPlayerView struct {
	Seat  int  `json:"seat"`
	Count int  `json:"count"`
	Out   bool `json:"out"`
	Last  bool `json:"last"` // holds one card
	Catch bool `json:"catchable"`
}

func (g *vGame) View(seat int) any {
	s := &g.s
	players := make([]vPlayerView, s.Seats)
	for i := range players {
		n := len(s.Hands[i])
		players[i] = vPlayerView{Seat: i, Count: n, Out: s.Out[i], Last: n == 1, Catch: s.Catch == i}
	}
	hand := []vCardView{}
	if seat >= 0 && seat < s.Seats {
		h := copyInts(s.Hands[seat])
		sort.Ints(h)
		for _, c := range h {
			hand = append(hand, vView(c))
		}
	}
	var res any
	if s.Res != nil {
		res = g.Result()
	}
	drawn := -1
	if seat == s.Turn && !s.Over {
		drawn = s.Drawn
	}
	return map[string]any{
		"kind": "vannam", "turn": g.Turn(), "phase": s.Phase, "seat": seat, "dir": s.Dir,
		"suit": vSuitNames[s.Suit], "top": vView(s.top()), "drawCount": len(s.Draw), "discardCount": len(s.Disc),
		"hand": hand, "drawn": drawn, "catch": s.Catch, "players": players,
		"legal": g.legal(seat), "result": res,
	}
}
