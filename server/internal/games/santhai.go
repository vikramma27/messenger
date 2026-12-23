package games

import (
	"encoding/json"
	"errors"
	"fmt"
	"sort"
)

// Santhai: an original property-trading board game, 2-6 seats, 36 squares.

type sAuction struct {
	Square   int    `json:"square"`
	Bidder   int    `json:"bidder"`
	High     int    `json:"high"`
	HighSeat int    `json:"highSeat"`
	Passed   []bool `json:"passed"`
}

type sOffer struct {
	From        int   `json:"from"`
	To          int   `json:"to"`
	GiveSquares []int `json:"giveSquares"`
	GiveCoins   int   `json:"giveCoins"`
	WantSquares []int `json:"wantSquares"`
	WantCoins   int   `json:"wantCoins"`
}

type sDebt struct {
	Amount   int    `json:"amount"`
	Creditor int    `json:"creditor"` // seat or -1 for the bank
	After    string `json:"after"`    // land | move
}

type sState struct {
	Seats    int       `json:"seats"`
	Cash     []int     `json:"cash"`
	Pos      []int     `json:"pos"`
	Out      []bool    `json:"out"`
	Held     []bool    `json:"held"`
	Tries    []int     `json:"tries"`
	Passes   [][]int   `json:"passes"` // News card ids kept as hold passes
	Owner    []int     `json:"owner"`  // per square, -1 bank
	Mort     []bool    `json:"mort"`
	Build    []int     `json:"build"`    // 0..4 stalls, 5 warehouse
	Deck     []int     `json:"deck"`     // next card is index 0
	NewsDisc []int     `json:"newsDisc"` // used News cards, reshuffled into the deck when it runs out
	Turn     int       `json:"turn"`
	Phase    string    `json:"phase"` // roll buy act debt auction trade over
	Dice     []int     `json:"dice"`
	Doubles  int       `json:"doubles"`
	Extra    bool      `json:"extra"`
	Round    int       `json:"round"`
	Bank     int       `json:"bank"` // coins held by the bank (may be negative): sum(cash)+bank is constant
	OutOrder []int     `json:"outOrder"`
	Auction  *sAuction `json:"auction,omitempty"`
	Offer    *sOffer   `json:"offer,omitempty"`
	Debt     *sDebt    `json:"debt,omitempty"`
	Over     bool      `json:"over"`
	Res      *Result   `json:"result,omitempty"`
}

type sGame struct {
	s   sState
	rng RNG
	ev  []Event
}

func newSanthai(seats int, rng RNG) Game {
	rng = rngOrDefault(rng)
	s := sState{Seats: seats, Phase: "roll", Round: 1, Dice: []int{0, 0}, OutOrder: []int{},
		Cash: make([]int, seats), Pos: make([]int, seats), Out: make([]bool, seats), Held: make([]bool, seats),
		Tries: make([]int, seats), Passes: make([][]int, seats),
		Owner: make([]int, sSquares), Mort: make([]bool, sSquares), Build: make([]int, sSquares)}
	for i := range s.Cash {
		s.Cash[i] = sStartCash
		s.Passes[i] = []int{}
	}
	for i := range s.Owner {
		s.Owner[i] = -1
	}
	s.Deck = make([]int, len(sNews))
	for i := range s.Deck {
		s.Deck[i] = i
	}
	shuffle(s.Deck, rng)
	s.NewsDisc = []int{}
	return &sGame{s: s, rng: rng}
}

func restoreSanthai(b []byte, rng RNG) (Game, error) {
	var s sState
	if err := json.Unmarshal(b, &s); err != nil {
		return nil, fmt.Errorf("santhai snapshot: %w", err)
	}
	if err := s.validate(); err != nil {
		return nil, fmt.Errorf("santhai snapshot: %w", err)
	}
	return &sGame{s: s, rng: rngOrDefault(rng)}, nil
}

func (s *sState) validate() error {
	bad := errors.New("invalid state")
	n := s.Seats
	if n < 2 || n > 6 || len(s.Cash) != n || len(s.Pos) != n || len(s.Out) != n || len(s.Held) != n ||
		len(s.Tries) != n || len(s.Passes) != n || len(s.Owner) != sSquares || len(s.Mort) != sSquares ||
		len(s.Build) != sSquares || len(s.Dice) != 2 {
		return bad
	}
	total := s.Bank
	for i := 0; i < n; i++ {
		if s.Cash[i] < 0 || s.Pos[i] < 0 || s.Pos[i] >= sSquares || s.Tries[i] < 0 || s.Tries[i] > 2 {
			return bad
		}
		if s.Out[i] && (s.Cash[i] != 0 || len(s.Passes[i]) != 0 || s.Held[i]) {
			return bad
		}
		if s.Held[i] && s.Pos[i] != sCustoms {
			return bad
		}
		total += s.Cash[i]
	}
	if total != n*sStartCash {
		return bad
	}
	for i := 0; i < sSquares; i++ {
		o := s.Owner[i]
		if o < -1 || o >= n || (o >= 0 && (!sOwnable(i) || s.Out[o])) || (o == -1 && (s.Mort[i] || s.Build[i] != 0)) {
			return bad
		}
		if s.Build[i] < 0 || s.Build[i] > 5 || (s.Build[i] > 0 && (sBoard[i].Type != "town" || s.Mort[i])) {
			return bad
		}
		if s.Mort[i] && !sOwnable(i) {
			return bad
		}
	}
	seen := make([]bool, len(sNews))
	cnt := 0
	for _, l := range append([][]int{s.Deck, s.NewsDisc}, s.Passes...) {
		for _, c := range l {
			if c < 0 || c >= len(sNews) || seen[c] {
				return bad
			}
			seen[c] = true
			cnt++
		}
	}
	if cnt != len(sNews) {
		return bad
	}
	for _, p := range s.Passes {
		for _, c := range p {
			if sNews[c].Kind != "holdPass" {
				return bad
			}
		}
	}
	for _, d := range s.Dice {
		if d < 0 || d > 6 {
			return bad
		}
	}
	if s.Turn < 0 || s.Turn >= n || s.Doubles < 0 || s.Doubles > 2 || s.Round < 1 || s.Round > sMaxRounds+1 {
		return bad
	}
	for _, x := range s.OutOrder {
		if x < 0 || x >= n || !s.Out[x] {
			return bad
		}
	}
	if (s.Phase == "over") != s.Over || (s.Over && s.Res == nil) {
		return bad
	}
	if s.Over {
		if s.Res.Winner < 0 || s.Res.Winner >= n || len(s.Res.Ranks) != n {
			return bad
		}
		return nil
	}
	alive := 0
	for _, o := range s.Out {
		if !o {
			alive++
		}
	}
	if alive < 2 || s.Out[s.Turn] {
		return bad
	}
	sq := s.Pos[s.Turn]
	switch s.Phase {
	case "roll", "act":
		if s.Auction != nil || s.Offer != nil || s.Debt != nil {
			return bad
		}
	case "buy":
		if !sOwnable(sq) || s.Owner[sq] != -1 || s.Auction != nil || s.Offer != nil || s.Debt != nil {
			return bad
		}
	case "debt":
		d := s.Debt
		if d == nil || d.Amount <= 0 || d.Creditor < -1 || d.Creditor >= n || (d.After != "land" && d.After != "move") ||
			s.Auction != nil || s.Offer != nil {
			return bad
		}
	case "auction":
		a := s.Auction
		if a == nil || !sOwnable(a.Square) || s.Owner[a.Square] != -1 || a.Bidder < 0 || a.Bidder >= n || s.Out[a.Bidder] ||
			len(a.Passed) != n || a.High < 0 || a.HighSeat < -1 || a.HighSeat >= n || s.Offer != nil || s.Debt != nil {
			return bad
		}
	case "trade":
		o := s.Offer
		if o == nil || s.Auction != nil || s.Debt != nil || o.From != s.Turn || !s.offerOK(o) {
			return bad
		}
	default:
		return bad
	}
	return nil
}

// ---------- helpers ----------

func (s *sState) pay(from, to, amt int) {
	if from >= 0 {
		s.Cash[from] -= amt
	} else {
		s.Bank -= amt
	}
	if to >= 0 {
		s.Cash[to] += amt
	} else {
		s.Bank += amt
	}
}

func sRedeemCost(sq int) int { m := sBoard[sq].Mortgage; return m + (m+9)/10 }

func (s *sState) groupOwned(owner, group int) bool {
	for _, q := range sGroups[group] {
		if s.Owner[q] != owner {
			return false
		}
	}
	return true
}

func (s *sState) groupHasBuild(sq int) bool {
	if sBoard[sq].Type != "town" {
		return false
	}
	for _, q := range sGroups[sBoard[sq].Group] {
		if s.Build[q] > 0 {
			return true
		}
	}
	return false
}

func (s *sState) groupMort(group int) bool {
	for _, q := range sGroups[group] {
		if s.Mort[q] {
			return true
		}
	}
	return false
}

func (s *sState) owned(owner int, typ string) int {
	n := 0
	for i := range sBoard {
		if sBoard[i].Type == typ && s.Owner[i] == owner {
			n++
		}
	}
	return n
}

func (s *sState) rent(sq int) int {
	q, o := sBoard[sq], s.Owner[sq]
	switch q.Type {
	case "town":
		r := q.Rents[s.Build[sq]]
		if s.Build[sq] == 0 && s.groupOwned(o, q.Group) {
			r *= 2
		}
		return r
	case "ferry":
		return q.Rents[s.owned(o, "ferry")-1]
	case "workshop":
		m := q.Rents[0]
		if s.owned(o, "workshop") >= 2 {
			m = q.Rents[1]
		}
		return (s.Dice[0] + s.Dice[1]) * m
	}
	return 0
}

func (s *sState) worth(seat int) int {
	w := s.Cash[seat]
	for i := range sBoard {
		if s.Owner[i] != seat {
			continue
		}
		if s.Mort[i] {
			w += sBoard[i].Mortgage
		} else {
			w += sBoard[i].Price
		}
		w += s.Build[i] * sBoard[i].BuildCost
	}
	return w
}

func (s *sState) canBuild(seat, sq int) bool {
	if !sOwnable(sq) || sBoard[sq].Type != "town" || s.Owner[sq] != seat || s.Build[sq] >= 5 {
		return false
	}
	g := sBoard[sq].Group
	if !s.groupOwned(seat, g) || s.groupMort(g) || s.Cash[seat] < sBoard[sq].BuildCost {
		return false
	}
	for _, q := range sGroups[g] {
		if s.Build[q] < s.Build[sq] {
			return false
		}
	}
	return true
}

func (s *sState) canSell(seat, sq int) bool {
	if !sOwnable(sq) || s.Owner[sq] != seat || s.Build[sq] <= 0 {
		return false
	}
	for _, q := range sGroups[sBoard[sq].Group] {
		if s.Build[q] > s.Build[sq] {
			return false
		}
	}
	return true
}

func (s *sState) canMortgage(seat, sq int) bool {
	return sOwnable(sq) && s.Owner[sq] == seat && !s.Mort[sq] && !s.groupHasBuild(sq)
}

func (s *sState) canRedeem(seat, sq int) bool {
	return sOwnable(sq) && s.Owner[sq] == seat && s.Mort[sq] && s.Cash[seat] >= sRedeemCost(sq)
}

// offerOK checks an offer against the current state.
func (s *sState) offerOK(o *sOffer) bool {
	if o.From < 0 || o.From >= s.Seats || o.To < 0 || o.To >= s.Seats || o.From == o.To || s.Out[o.From] || s.Out[o.To] {
		return false
	}
	if o.GiveCoins < 0 || o.WantCoins < 0 || o.GiveCoins > s.Cash[o.From] || o.WantCoins > s.Cash[o.To] {
		return false
	}
	if len(o.GiveSquares)+len(o.WantSquares) == 0 && o.GiveCoins == 0 && o.WantCoins == 0 {
		return false
	}
	seen := map[int]bool{}
	for side, l := range [][]int{o.GiveSquares, o.WantSquares} {
		owner := o.From
		if side == 1 {
			owner = o.To
		}
		if len(l) > sSquares {
			return false
		}
		for _, q := range l {
			if !sOwnable(q) || seen[q] || s.Owner[q] != owner || s.groupHasBuild(q) {
				return false
			}
			seen[q] = true
		}
	}
	return true
}

// ---------- engine ----------

func (g *sGame) emit(t string, seat int, data any) {
	g.ev = append(g.ev, Event{Type: t, Seat: seat, Data: data})
}

func (g *sGame) Turn() int {
	s := &g.s
	if s.Over {
		return -1
	}
	switch {
	case s.Phase == "auction" && s.Auction != nil:
		return s.Auction.Bidder
	case s.Phase == "trade" && s.Offer != nil:
		return s.Offer.To
	}
	return s.Turn
}

func (g *sGame) Result() *Result {
	if g.s.Res == nil {
		return nil
	}
	r := *g.s.Res
	r.Ranks, r.Scores = copyInts(r.Ranks), copyInts(r.Scores)
	return &r
}

func (g *sGame) Snapshot() ([]byte, error) { return json.Marshal(&g.s) }

func (g *sGame) collect(seat, amt int, why string) {
	g.s.pay(-1, seat, amt)
	g.emit("collect", seat, map[string]any{"amount": amt, "why": why})
}

// charge takes amt from seat for creditor (-1 bank), or opens the debt phase.
func (g *sGame) charge(seat, amt, creditor int, after, why string, sq int) {
	s := &g.s
	if amt <= 0 {
		g.finishCharge(after)
		return
	}
	if s.Cash[seat] >= amt {
		s.pay(seat, creditor, amt)
		g.emit(why, seat, map[string]any{"amount": amt, "to": creditor, "square": sq})
		g.finishCharge(after)
		return
	}
	s.Debt = &sDebt{Amount: amt, Creditor: creditor, After: after}
	s.Phase = "debt"
	g.emit("debt", seat, map[string]any{"amount": amt, "creditor": creditor, "why": why, "square": sq})
}

func (g *sGame) finishCharge(after string) {
	if after == "move" {
		g.moveBy(g.s.Dice[0] + g.s.Dice[1])
		return
	}
	g.cont()
}

// cont resumes the turn after a square has been resolved.
func (g *sGame) cont() {
	s := &g.s
	if s.Over || g.checkEnd() {
		return
	}
	if s.Out[s.Turn] {
		g.nextTurn()
		return
	}
	if s.Extra && !s.Held[s.Turn] {
		s.Extra, s.Phase = false, "roll"
		return
	}
	s.Extra, s.Phase = false, "act"
}

func (g *sGame) nextTurn() {
	s := &g.s
	prev := s.Turn
	n := prev
	for i := 0; i < s.Seats; i++ {
		n = (n + 1) % s.Seats
		if !s.Out[n] {
			break
		}
	}
	s.Doubles, s.Extra, s.Offer, s.Debt, s.Auction = 0, false, nil, nil, nil
	if n <= prev {
		s.Round++
		if s.Round > sMaxRounds {
			g.endByWorth()
			return
		}
		g.emit("round", n, map[string]any{"round": s.Round})
	}
	s.Turn, s.Phase = n, "roll"
}

func (g *sGame) checkEnd() bool {
	s := &g.s
	var alive []int
	for i := 0; i < s.Seats; i++ {
		if !s.Out[i] {
			alive = append(alive, i)
		}
	}
	if len(alive) > 1 {
		return false
	}
	ranks := append([]int(nil), alive...)
	for i := len(s.OutOrder) - 1; i >= 0; i-- {
		ranks = append(ranks, s.OutOrder[i])
	}
	g.over(ranks)
	return true
}

func (g *sGame) endByWorth() {
	s := &g.s
	var alive []int
	for i := 0; i < s.Seats; i++ {
		if !s.Out[i] {
			alive = append(alive, i)
		}
	}
	sort.SliceStable(alive, func(a, b int) bool { return s.worth(alive[a]) > s.worth(alive[b]) })
	ranks := alive
	for i := len(s.OutOrder) - 1; i >= 0; i-- {
		ranks = append(ranks, s.OutOrder[i])
	}
	g.over(ranks)
}

func (g *sGame) over(ranks []int) {
	s := &g.s
	scores := make([]int, s.Seats)
	for i := range scores {
		if !s.Out[i] {
			scores[i] = s.worth(i)
		}
	}
	s.Over, s.Phase = true, "over"
	s.Auction, s.Offer, s.Debt = nil, nil, nil
	s.Res = &Result{Winner: ranks[0], Ranks: ranks, Scores: scores}
	g.emit("gameOver", ranks[0], map[string]any{"ranks": ranks, "scores": scores})
}

func (g *sGame) toCustoms(seat int, why string) {
	s := &g.s
	s.Pos[seat], s.Held[seat], s.Tries[seat] = sCustoms, true, 0
	s.Doubles, s.Extra = 0, false
	g.emit("customs", seat, map[string]any{"why": why})
}

func (g *sGame) moveBy(n int) {
	s := &g.s
	seat := s.Turn
	from := s.Pos[seat]
	to := (from + n) % sSquares
	s.Pos[seat] = to
	g.emit("move", seat, map[string]any{"from": from, "to": to})
	if from+n >= sSquares {
		g.collect(seat, sPassStart, "passStart")
	}
	g.land()
}

// advanceTo moves forward to square `to`, collecting the passing bonus when it wraps.
func (g *sGame) advanceTo(to int) {
	s := &g.s
	seat := s.Turn
	from := s.Pos[seat]
	s.Pos[seat] = to
	g.emit("move", seat, map[string]any{"from": from, "to": to})
	if to < from {
		g.collect(seat, sPassStart, "passStart")
	}
	g.land()
}

func (g *sGame) land() {
	s := &g.s
	seat := s.Turn
	sq := s.Pos[seat]
	q := sBoard[sq]
	switch q.Type {
	case "toll":
		g.charge(seat, q.Amount, -1, "land", "toll", sq)
	case "goCustoms":
		g.toCustoms(seat, "gate")
		g.cont()
	case "news":
		g.drawNews()
	case "town", "ferry", "workshop":
		o := s.Owner[sq]
		switch {
		case o == -1:
			s.Phase = "buy"
		case o == seat || s.Mort[sq]:
			g.cont()
		default:
			g.charge(seat, s.rent(sq), o, "land", "rent", sq)
		}
	default:
		g.cont()
	}
}

func (g *sGame) drawNews() {
	s := &g.s
	seat := s.Turn
	if len(s.Deck) == 0 {
		s.Deck, s.NewsDisc = s.NewsDisc, []int{}
		shuffle(s.Deck, g.rng)
	}
	if len(s.Deck) == 0 {
		g.cont()
		return
	}
	id := s.Deck[0]
	s.Deck = s.Deck[1:]
	c := sNews[id]
	g.emit("news", seat, map[string]any{"card": id, "key": c.Key, "text": c.Text})
	if c.Kind == "holdPass" {
		s.Passes[seat] = append(s.Passes[seat], id)
	} else {
		s.NewsDisc = append(s.NewsDisc, id)
	}
	switch c.Kind {
	case "collect":
		g.collect(seat, c.Arg, "news")
		g.cont()
	case "pay":
		g.charge(seat, c.Arg, -1, "land", "newsPay", s.Pos[seat])
	case "perBuilding":
		tot := 0
		for i := range sBoard {
			if s.Owner[i] == seat && s.Build[i] > 0 {
				if s.Build[i] == 5 {
					tot += c.Arg2
				} else {
					tot += s.Build[i] * c.Arg
				}
			}
		}
		g.charge(seat, tot, -1, "land", "newsPay", s.Pos[seat])
	case "moveTo":
		g.advanceTo(c.Arg)
	case "back":
		from := s.Pos[seat]
		s.Pos[seat] = ((from-c.Arg)%sSquares + sSquares) % sSquares
		g.emit("move", seat, map[string]any{"from": from, "to": s.Pos[seat]})
		g.land()
	case "nearestFerry", "nearestWorkshop":
		typ := "ferry"
		if c.Kind == "nearestWorkshop" {
			typ = "workshop"
		}
		for i := 1; i <= sSquares; i++ {
			if t := (s.Pos[seat] + i) % sSquares; sBoard[t].Type == typ {
				g.advanceTo(t)
				return
			}
		}
	case "customs":
		g.toCustoms(seat, "news")
		g.cont()
	default: // holdPass
		g.cont()
	}
}

func (g *sGame) doRoll() {
	s := &g.s
	seat := s.Turn
	d1, d2 := pick(g.rng, 6)+1, pick(g.rng, 6)+1
	s.Dice = []int{d1, d2}
	dbl := d1 == d2
	g.emit("roll", seat, map[string]any{"dice": []int{d1, d2}, "double": dbl})
	if s.Held[seat] {
		s.Extra = false
		if dbl {
			s.Held[seat], s.Tries[seat] = false, 0
			g.emit("released", seat, map[string]any{"how": "double"})
			g.moveBy(d1 + d2)
			return
		}
		s.Tries[seat]++
		if s.Tries[seat] >= 3 {
			s.Held[seat], s.Tries[seat] = false, 0
			g.emit("released", seat, map[string]any{"how": "forced"})
			g.charge(seat, sHoldFee, -1, "move", "holdFee", sCustoms)
			return
		}
		s.Phase = "act"
		return
	}
	if dbl {
		s.Doubles++
		if s.Doubles >= 3 {
			g.toCustoms(seat, "tripleDouble")
			s.Phase = "act"
			return
		}
		s.Extra = true
	} else {
		s.Extra, s.Doubles = false, 0
	}
	g.moveBy(d1 + d2)
}

func (g *sGame) startAuction(sq int) {
	s := &g.s
	s.Auction = &sAuction{Square: sq, Bidder: s.Turn, HighSeat: -1, Passed: make([]bool, s.Seats)}
	s.Phase = "auction"
	g.emit("auctionStart", s.Turn, map[string]any{"square": sq})
	g.auctionAdvance(s.Turn)
}

func (g *sGame) auctionAdvance(from int) {
	s := &g.s
	a := s.Auction
	for i := 1; i <= s.Seats; i++ {
		n := (from + i) % s.Seats
		if s.Out[n] || a.Passed[n] || n == a.HighSeat {
			continue
		}
		if s.Cash[n] < a.High+10 {
			a.Passed[n] = true
			continue
		}
		a.Bidder = n
		return
	}
	g.endAuction()
}

func (g *sGame) endAuction() {
	s := &g.s
	a := s.Auction
	if a.HighSeat >= 0 {
		s.pay(a.HighSeat, -1, a.High)
		s.Owner[a.Square] = a.HighSeat
	}
	g.emit("auctionEnd", a.HighSeat, map[string]any{"square": a.Square, "winner": a.HighSeat, "price": a.High})
	s.Auction, s.Phase = nil, "act"
	g.cont()
}

// eliminate removes a seat: coins and lots go to the creditor (seat) or back to the bank (-1).
func (g *sGame) eliminate(seat, creditor int) {
	s := &g.s
	if creditor == seat || creditor >= s.Seats || (creditor >= 0 && s.Out[creditor]) {
		creditor = -1
	}
	if c := s.Cash[seat]; c > 0 {
		s.pay(seat, creditor, c)
	}
	for i := range s.Owner {
		if s.Owner[i] != seat {
			continue
		}
		s.Build[i] = 0
		if creditor >= 0 {
			s.Owner[i] = creditor
		} else {
			s.Owner[i], s.Mort[i] = -1, false
		}
	}
	s.NewsDisc = append(s.NewsDisc, s.Passes[seat]...)
	s.Passes[seat] = []int{}
	s.Out[seat], s.Held[seat] = true, false
	s.OutOrder = append(s.OutOrder, seat)
	g.emit("bankrupt", seat, map[string]any{"creditor": creditor})
}

func (g *sGame) checkDebt() {
	s := &g.s
	if s.Phase != "debt" || s.Debt == nil || s.Cash[s.Turn] < s.Debt.Amount {
		return
	}
	d := s.Debt
	s.pay(s.Turn, d.Creditor, d.Amount)
	s.Debt = nil
	g.emit("debtPaid", s.Turn, map[string]any{"amount": d.Amount, "to": d.Creditor})
	s.Phase = "act"
	g.finishCharge(d.After)
}

type sAct struct {
	Type        string `json:"type"`
	Amount      *int   `json:"amount"`
	Square      *int   `json:"square"`
	To          *int   `json:"to"`
	GiveSquares []int  `json:"giveSquares"`
	GiveCoins   *int   `json:"giveCoins"`
	WantSquares []int  `json:"wantSquares"`
	WantCoins   *int   `json:"wantCoins"`
}

func (g *sGame) Apply(seat int, raw json.RawMessage) ([]Event, error) {
	s := &g.s
	if s.Over {
		return nil, ErrOver
	}
	var a sAct
	if err := parseAction(raw, &a); err != nil {
		return nil, err
	}
	switch a.Type {
	case "roll", "buy", "decline", "bid", "pass", "build", "sellBuilding", "mortgage", "redeem", "offer", "accept",
		"reject", "withdraw", "payHold", "useHoldPass", "endTurn", "bankrupt":
	default:
		return nil, ErrBadAction
	}
	if seat < 0 || seat >= s.Seats || s.Out[seat] {
		return nil, ErrIllegal
	}
	if a.Type == "withdraw" {
		if s.Phase != "trade" || s.Offer == nil || s.Offer.From != seat {
			return nil, ErrIllegal
		}
		g.ev = nil
		g.emit("tradeWithdrawn", seat, nil)
		s.Offer, s.Phase = nil, "act"
		return g.ev, nil
	}
	if seat != g.Turn() {
		return nil, ErrNotYourTurn
	}
	sq := -1
	switch a.Type {
	case "build", "sellBuilding", "mortgage", "redeem":
		if a.Square == nil || *a.Square < 0 || *a.Square >= sSquares {
			return nil, ErrBadAction
		}
		sq = *a.Square
	}
	ph := s.Phase
	switch a.Type {
	case "roll":
		if ph != "roll" {
			return nil, ErrIllegal
		}
		g.ev = nil
		g.doRoll()
	case "payHold":
		if ph != "roll" || !s.Held[seat] || s.Cash[seat] < sHoldFee {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.pay(seat, -1, sHoldFee)
		s.Held[seat], s.Tries[seat] = false, 0
		g.emit("released", seat, map[string]any{"how": "paid", "amount": sHoldFee})
	case "useHoldPass":
		if ph != "roll" || !s.Held[seat] || len(s.Passes[seat]) == 0 {
			return nil, ErrIllegal
		}
		g.ev = nil
		id := s.Passes[seat][len(s.Passes[seat])-1]
		s.Passes[seat] = s.Passes[seat][:len(s.Passes[seat])-1]
		s.NewsDisc = append(s.NewsDisc, id)
		s.Held[seat], s.Tries[seat] = false, 0
		g.emit("released", seat, map[string]any{"how": "pass"})
	case "buy":
		pos := s.Pos[seat]
		if ph != "buy" || s.Cash[seat] < sBoard[pos].Price {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.pay(seat, -1, sBoard[pos].Price)
		s.Owner[pos] = seat
		g.emit("buy", seat, map[string]any{"square": pos, "price": sBoard[pos].Price})
		g.cont()
	case "decline":
		if ph != "buy" {
			return nil, ErrIllegal
		}
		g.ev = nil
		g.emit("decline", seat, map[string]any{"square": s.Pos[seat]})
		g.startAuction(s.Pos[seat])
	case "bid":
		if ph != "auction" || a.Amount == nil {
			return nil, ErrIllegal
		}
		amt := *a.Amount
		if amt < s.Auction.High+10 || amt > s.Cash[seat] {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.Auction.High, s.Auction.HighSeat = amt, seat
		g.emit("bid", seat, map[string]any{"amount": amt, "square": s.Auction.Square})
		g.auctionAdvance(seat)
	case "pass":
		if ph != "auction" {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.Auction.Passed[seat] = true
		g.emit("auctionPass", seat, nil)
		g.auctionAdvance(seat)
	case "build":
		if ph != "act" || !s.canBuild(seat, sq) {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.pay(seat, -1, sBoard[sq].BuildCost)
		s.Build[sq]++
		g.emit("build", seat, map[string]any{"square": sq, "level": s.Build[sq], "cost": sBoard[sq].BuildCost})
	case "sellBuilding":
		if (ph != "act" && ph != "debt") || !s.canSell(seat, sq) {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.pay(-1, seat, sBoard[sq].BuildCost/2)
		s.Build[sq]--
		g.emit("sellBuilding", seat, map[string]any{"square": sq, "level": s.Build[sq], "refund": sBoard[sq].BuildCost / 2})
		g.checkDebt()
	case "mortgage":
		if (ph != "act" && ph != "debt") || !s.canMortgage(seat, sq) {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.pay(-1, seat, sBoard[sq].Mortgage)
		s.Mort[sq] = true
		g.emit("mortgage", seat, map[string]any{"square": sq, "value": sBoard[sq].Mortgage})
		g.checkDebt()
	case "redeem":
		if ph != "act" || !s.canRedeem(seat, sq) {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.pay(seat, -1, sRedeemCost(sq))
		s.Mort[sq] = false
		g.emit("redeem", seat, map[string]any{"square": sq, "cost": sRedeemCost(sq)})
	case "offer":
		if ph != "act" || a.To == nil {
			return nil, ErrIllegal
		}
		o := &sOffer{From: seat, To: *a.To, GiveSquares: append([]int{}, a.GiveSquares...), WantSquares: append([]int{}, a.WantSquares...)}
		if a.GiveCoins != nil {
			o.GiveCoins = *a.GiveCoins
		}
		if a.WantCoins != nil {
			o.WantCoins = *a.WantCoins
		}
		if !s.offerOK(o) {
			return nil, ErrIllegal
		}
		g.ev = nil
		s.Offer, s.Phase = o, "trade"
		g.emit("offer", seat, o)
	case "accept":
		if ph != "trade" || !s.offerOK(s.Offer) {
			return nil, ErrIllegal
		}
		g.ev = nil
		o := s.Offer
		for _, q := range o.GiveSquares {
			s.Owner[q] = o.To
		}
		for _, q := range o.WantSquares {
			s.Owner[q] = o.From
		}
		s.pay(o.From, o.To, o.GiveCoins)
		s.pay(o.To, o.From, o.WantCoins)
		s.Offer, s.Phase = nil, "act"
		g.emit("tradeDone", seat, o)
	case "reject":
		if ph != "trade" {
			return nil, ErrIllegal
		}
		g.ev = nil
		g.emit("tradeRejected", seat, map[string]any{"from": s.Offer.From})
		s.Offer, s.Phase = nil, "act"
	case "endTurn":
		if ph != "act" {
			return nil, ErrIllegal
		}
		g.ev = nil
		g.emit("endTurn", seat, nil)
		g.nextTurn()
	case "bankrupt":
		if ph != "debt" {
			return nil, ErrIllegal
		}
		g.ev = nil
		cr := s.Debt.Creditor
		s.Debt = nil
		g.eliminate(seat, cr)
		if !g.checkEnd() {
			g.nextTurn()
		}
	}
	return g.ev, nil
}

func (g *sGame) Forfeit(seat int) []Event {
	s := &g.s
	if s.Over || seat < 0 || seat >= s.Seats || s.Out[seat] {
		return nil
	}
	g.ev = nil
	g.emit("forfeit", seat, nil)
	g.eliminate(seat, -1)
	if g.checkEnd() {
		return g.ev
	}
	if s.Debt != nil && s.Debt.Creditor == seat {
		s.Debt.Creditor = -1
	}
	if a := s.Auction; a != nil {
		a.Passed[seat] = true
		if a.HighSeat == seat {
			a.HighSeat = -1
		}
		if a.Bidder == seat {
			g.auctionAdvance(seat)
		}
		return g.ev
	}
	if o := s.Offer; o != nil && (o.From == seat || o.To == seat) {
		s.Offer, s.Phase = nil, "act"
	}
	if s.Turn == seat {
		g.nextTurn()
	}
	return g.ev
}

// ---------- Auto ----------

func (s *sState) completes(seat, sq int) bool {
	if sBoard[sq].Type != "town" {
		return false
	}
	for _, q := range sGroups[sBoard[sq].Group] {
		if q != sq && s.Owner[q] != seat {
			return false
		}
	}
	return true
}

func (s *sState) lotValue(seat, sq int) int {
	v := sBoard[sq].Price
	if s.Mort[sq] {
		v = sBoard[sq].Mortgage
	}
	if s.completes(seat, sq) {
		v += sBoard[sq].Price / 2
	}
	return v
}

func (g *sGame) Auto(seat int) json.RawMessage {
	s := &g.s
	if s.Over || seat < 0 || seat >= s.Seats || seat != g.Turn() {
		return nil
	}
	cash := s.Cash[seat]
	switch s.Phase {
	case "roll":
		if s.Held[seat] {
			if len(s.Passes[seat]) > 0 {
				return json.RawMessage(`{"type":"useHoldPass"}`)
			}
			if cash >= 400 {
				return json.RawMessage(`{"type":"payHold"}`)
			}
		}
		return json.RawMessage(`{"type":"roll"}`)
	case "buy":
		sq := s.Pos[seat]
		if cash >= sBoard[sq].Price && (cash-sBoard[sq].Price >= 150 || s.completes(seat, sq)) {
			return json.RawMessage(`{"type":"buy"}`)
		}
		return json.RawMessage(`{"type":"decline"}`)
	case "auction":
		a := s.Auction
		limit := s.lotValue(seat, a.Square)
		if limit > cash-100 {
			limit = cash - 100
		}
		min := a.High + 10
		if min > limit {
			return json.RawMessage(`{"type":"pass"}`)
		}
		amt := min + ((limit-min)/4/10)*10
		return rawf(`{"type":"bid","amount":%d}`, amt)
	case "trade":
		o := s.Offer
		if !s.offerOK(o) {
			return json.RawMessage(`{"type":"reject"}`)
		}
		recv, give := o.GiveCoins, o.WantCoins
		for _, q := range o.GiveSquares {
			recv += s.lotValue(seat, q)
		}
		for _, q := range o.WantSquares {
			if s.groupOwned(seat, sBoard[q].Group) && sBoard[q].Type == "town" {
				return json.RawMessage(`{"type":"reject"}`)
			}
			give += sBoard[q].Price
			if s.completes(o.From, q) {
				give += sBoard[q].Price
			}
		}
		if recv*10 >= give*11+250 {
			return json.RawMessage(`{"type":"accept"}`)
		}
		return json.RawMessage(`{"type":"reject"}`)
	case "act":
		best, bl, bg := -1, 99, -1
		for q := 1; q < sSquares; q++ {
			if s.canBuild(seat, q) && cash-sBoard[q].BuildCost >= 150 &&
				(s.Build[q] < bl || (s.Build[q] == bl && sBoard[q].Group > bg)) {
				best, bl, bg = q, s.Build[q], sBoard[q].Group
			}
		}
		if best >= 0 {
			return rawf(`{"type":"build","square":%d}`, best)
		}
		for q := 1; q < sSquares; q++ {
			if s.canRedeem(seat, q) && cash-sRedeemCost(q) >= 300 {
				return rawf(`{"type":"redeem","square":%d}`, q)
			}
		}
		return json.RawMessage(`{"type":"endTurn"}`)
	case "debt":
		need := s.Debt.Amount - cash
		best, lvl := -1, 0
		for q := 0; q < sSquares; q++ {
			if s.canSell(seat, q) && s.Build[q] > lvl {
				best, lvl = q, s.Build[q]
			}
		}
		if best >= 0 {
			return rawf(`{"type":"sellBuilding","square":%d}`, best)
		}
		best = -1
		for q := 0; q < sSquares; q++ {
			if !s.canMortgage(seat, q) {
				continue
			}
			m := sBoard[q].Mortgage
			if best < 0 {
				best = q
				continue
			}
			bm := sBoard[best].Mortgage
			if (bm < need && m > bm) || (m >= need && bm >= need && m < bm) || (m >= need && bm < need) {
				best = q
			}
		}
		if best >= 0 {
			return rawf(`{"type":"mortgage","square":%d}`, best)
		}
		return json.RawMessage(`{"type":"bankrupt"}`)
	}
	return nil
}

// ---------- View ----------

func (g *sGame) legal(seat int) []map[string]any {
	s := &g.s
	l := []map[string]any{}
	if s.Over || seat < 0 || seat >= s.Seats || s.Out[seat] {
		return l
	}
	if s.Phase == "trade" && s.Offer != nil && s.Offer.From == seat {
		return append(l, entry("withdraw"))
	}
	if seat != g.Turn() {
		return l
	}
	switch s.Phase {
	case "roll":
		l = append(l, entry("roll"))
		if s.Held[seat] {
			if s.Cash[seat] >= sHoldFee {
				l = append(l, entry("payHold", "amount", sHoldFee))
			}
			if len(s.Passes[seat]) > 0 {
				l = append(l, entry("useHoldPass"))
			}
		}
	case "buy":
		pos := s.Pos[seat]
		if s.Cash[seat] >= sBoard[pos].Price {
			l = append(l, entry("buy", "square", pos, "price", sBoard[pos].Price))
		}
		l = append(l, entry("decline"))
	case "auction":
		l = append(l, entry("pass"))
		if s.Cash[seat] >= s.Auction.High+10 {
			l = append(l, entry("bid", "min", s.Auction.High+10, "max", s.Cash[seat]))
		}
	case "trade":
		l = append(l, entry("accept"), entry("reject"))
	case "act", "debt":
		for q := 0; q < sSquares; q++ {
			if s.Phase == "act" && s.canBuild(seat, q) {
				l = append(l, entry("build", "square", q, "cost", sBoard[q].BuildCost))
			}
			if s.canSell(seat, q) {
				l = append(l, entry("sellBuilding", "square", q, "refund", sBoard[q].BuildCost/2))
			}
			if s.canMortgage(seat, q) {
				l = append(l, entry("mortgage", "square", q, "value", sBoard[q].Mortgage))
			}
			if s.Phase == "act" && s.canRedeem(seat, q) {
				l = append(l, entry("redeem", "square", q, "cost", sRedeemCost(q)))
			}
		}
		if s.Phase == "act" {
			var to []int
			for i := 0; i < s.Seats; i++ {
				if i != seat && !s.Out[i] {
					to = append(to, i)
				}
			}
			l = append(l, entry("offer", "to", to), entry("endTurn"))
		} else {
			l = append(l, entry("bankrupt"))
		}
	}
	return l
}

type sPlayerView struct {
	Seat   int  `json:"seat"`
	Cash   int  `json:"cash"`
	Pos    int  `json:"pos"`
	Out    bool `json:"out"`
	Held   bool `json:"held"`
	Tries  int  `json:"tries"`
	Passes int  `json:"passes"`
	Worth  int  `json:"worth"`
}

type sLotView struct {
	Square    int  `json:"square"`
	Owner     int  `json:"owner"`
	Mortgaged bool `json:"mortgaged"`
	Build     int  `json:"build"`
}

func (g *sGame) View(seat int) any {
	s := &g.s
	players := make([]sPlayerView, s.Seats)
	for i := range players {
		players[i] = sPlayerView{Seat: i, Cash: s.Cash[i], Pos: s.Pos[i], Out: s.Out[i], Held: s.Held[i],
			Tries: s.Tries[i], Passes: len(s.Passes[i]), Worth: s.worth(i)}
	}
	lots := []sLotView{}
	for i := range sBoard {
		if sOwnable(i) {
			lots = append(lots, sLotView{i, s.Owner[i], s.Mort[i], s.Build[i]})
		}
	}
	var res any
	if s.Res != nil {
		res = g.Result()
	}
	return map[string]any{
		"kind": "santhai", "turn": g.Turn(), "phase": s.Phase, "seat": seat, "round": s.Round, "maxRounds": sMaxRounds,
		"roller": s.Turn, "dice": copyInts(s.Dice), "doubles": s.Doubles, "players": players, "lots": lots,
		"newsLeft": len(s.Deck), "auction": s.Auction, "offer": s.Offer, "debt": s.Debt, "boardVersion": 1,
		"legal": g.legal(seat), "result": res,
	}
}
