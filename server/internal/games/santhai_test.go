package games

import (
	"bytes"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func newS(seats int, rng RNG) *sGame {
	g := newSanthai(seats, &splitmix{3}).(*sGame)
	if rng != nil {
		g.rng = rng
	}
	return g
}

func sCheck(t testing.TB, g *sGame) {
	t.Helper()
	if err := g.s.validate(); err != nil {
		t.Fatalf("invariant: %v\n%+v", err, g.s)
	}
}

func setCash(g *sGame, seat, v int) {
	g.s.Bank += g.s.Cash[seat] - v
	g.s.Cash[seat] = v
}

func own(g *sGame, seat int, sqs ...int) {
	for _, q := range sqs {
		g.s.Owner[q] = seat
	}
}

// topCard moves News card id to the top of the deck (taking it from wherever it is).
func topCard(g *sGame, id int) {
	g.s.Deck = removeInt(g.s.Deck, id)
	g.s.NewsDisc = removeInt(g.s.NewsDisc, id)
	g.s.Deck = append([]int{id}, g.s.Deck...)
}

func giveCard(g *sGame, seat, id int) {
	g.s.Deck = removeInt(g.s.Deck, id)
	g.s.NewsDisc = removeInt(g.s.NewsDisc, id)
	g.s.Passes[seat] = append(g.s.Passes[seat], id)
}

func at(g *sGame, seat, pos int) { g.s.Pos[seat] = pos }

func TestSanthaiBoardLayout(t *testing.T) {
	count := map[string]int{}
	for i, q := range sBoard {
		if q.Index != i || q.Name == "" || q.Type == "" {
			t.Fatalf("square %d malformed", i)
		}
		count[q.Type]++
	}
	want := map[string]int{"start": 1, "town": 22, "ferry": 3, "workshop": 2, "news": 3, "toll": 2, "customs": 1, "rest": 1, "goCustoms": 1}
	if len(sBoard) != 36 || fmt.Sprint(count) != fmt.Sprint(want) {
		t.Fatalf("layout %v", count)
	}
	if sBoard[0].Type != "start" || sBoard[sCustoms].Type != "customs" {
		t.Fatal("corners")
	}
	for gi, l := range sGroups {
		if len(l) < 2 || len(l) > 3 {
			t.Fatalf("group %d has %d towns", gi, len(l))
		}
	}
	if len(sNews) != 16 {
		t.Fatal("16 news cards")
	}
	kinds := map[string]int{}
	for i, c := range sNews {
		if c.ID != i || c.Key == "" || c.Text == "" {
			t.Fatal("card", i)
		}
		kinds[c.Kind]++
	}
	for _, k := range []string{"collect", "pay", "perBuilding", "moveTo", "holdPass", "customs"} {
		if kinds[k] == 0 {
			t.Fatalf("no %s card", k)
		}
	}
}

// TestSanthaiBoardFile keeps docs/santhai-board.json equal to the engine's table.
// Regenerate with: SANTHAI_WRITE_BOARD=1 go test -run BoardFile
func TestSanthaiBoardFile(t *testing.T) {
	path := filepath.Join("..", "..", "..", "docs", "santhai-board.json")
	want := append(SanthaiBoardJSON(), '\n')
	if os.Getenv("SANTHAI_WRITE_BOARD") != "" {
		if err := os.WriteFile(path, want, 0o644); err != nil {
			t.Fatal(err)
		}
	}
	got, err := os.ReadFile(path)
	if err != nil {
		t.Skipf("no board file: %v", err)
	}
	if !bytes.Equal(bytes.ReplaceAll(got, []byte("\r\n"), []byte("\n")), want) {
		t.Fatal("docs/santhai-board.json is out of date")
	}
}

func TestSanthaiPassStartAndBuyRent(t *testing.T) {
	g := newS(2, dice(1, 2, 2, 4, 2, 4))
	at(g, 0, 33)
	apply(t, g, 0, `{"type":"roll"}`) // 36 -> square 0
	if g.s.Cash[0] != 1700 || g.s.Pos[0] != 0 || g.s.Phase != "act" {
		t.Fatalf("pass start: %+v", g.s.Cash)
	}
	sCheck(t, g)
	apply(t, g, 0, `{"type":"endTurn"}`)
	at(g, 0, 0)
	setCash(g, 0, 1500)
	apply(t, g, 1, `{"type":"roll"}`) // 2+4 -> Thenmalai (100)
	if g.s.Phase != "buy" {
		t.Fatalf("phase %s", g.s.Phase)
	}
	reject(t, g, 0, `{"type":"buy"}`, ErrNotYourTurn)
	apply(t, g, 1, `{"type":"buy"}`)
	if g.s.Owner[6] != 1 || g.s.Cash[1] != 1400 || g.s.Phase != "act" {
		t.Fatal("buy")
	}
	apply(t, g, 1, `{"type":"endTurn"}`)
	apply(t, g, 0, `{"type":"roll"}`)
	if g.s.Cash[0] != 1495 || g.s.Cash[1] != 1405 {
		t.Fatalf("rent 5: %v", g.s.Cash)
	}
	sCheck(t, g)
}

func TestSanthaiDoublesAndCustoms(t *testing.T) {
	g := newS(2, dice(3, 3, 1, 2))
	own(g, 0, 6)
	apply(t, g, 0, `{"type":"roll"}`)
	if g.s.Phase != "roll" || g.s.Turn != 0 || g.s.Doubles != 1 {
		t.Fatalf("doubles roll again: %s", g.s.Phase)
	}
	apply(t, g, 0, `{"type":"roll"}`) // 3 -> news? pos 6+3=9 customs (visiting)
	if g.s.Pos[0] != 9 || g.s.Held[0] || g.s.Phase != "act" {
		t.Fatalf("visiting customs: %+v", g.s.Pos)
	}
	g = newS(2, dice(2, 2))
	g.s.Doubles = 2
	apply(t, g, 0, `{"type":"roll"}`)
	if !g.s.Held[0] || g.s.Pos[0] != 9 || g.s.Phase != "act" {
		t.Fatal("third double goes to customs")
	}
	apply(t, g, 0, `{"type":"endTurn"}`)
	if g.s.Turn != 1 || g.s.Doubles != 0 {
		t.Fatal("turn passes")
	}
	// Gate square
	g = newS(2, dice(4, 5))
	at(g, 0, 18) // 18+9 = 27
	ev := apply(t, g, 0, `{"type":"roll"}`)
	if !hasEvent(ev, "customs") || !g.s.Held[0] || g.s.Pos[0] != 9 || g.s.Phase != "act" {
		t.Fatal("customs gate")
	}
}

func TestSanthaiHeldRules(t *testing.T) {
	hold := func(rng RNG) *sGame {
		g := newS(2, rng)
		g.s.Held[0], g.s.Pos[0] = true, 9
		return g
	}
	g := hold(dice(3, 3))
	apply(t, g, 0, `{"type":"roll"}`)
	if g.s.Held[0] || g.s.Pos[0] != 15 || g.s.Phase != "buy" {
		t.Fatalf("a double frees and moves: %+v", g.s.Pos)
	}
	g = hold(nil)
	apply(t, g, 0, `{"type":"payHold"}`)
	if g.s.Held[0] || g.s.Cash[0] != 1450 || g.s.Phase != "roll" || g.s.Bank != 50 {
		t.Fatal("pay 50")
	}
	reject(t, g, 0, `{"type":"payHold"}`, ErrIllegal)
	g = hold(nil)
	reject(t, g, 0, `{"type":"useHoldPass"}`, ErrIllegal)
	giveCard(g, 0, 7)
	apply(t, g, 0, `{"type":"useHoldPass"}`)
	if g.s.Held[0] || len(g.s.Passes[0]) != 0 || g.s.Cash[0] != 1500 || !containsInt(g.s.NewsDisc, 7) {
		t.Fatal("pass card returns to the deck")
	}
	sCheck(t, g)
	// three failed tries: forced payment, then the roll is played
	g = hold(dice(1, 2, 1, 2, 1, 2))
	apply(t, g, 0, `{"type":"roll"}`)
	if !g.s.Held[0] || g.s.Phase != "act" || g.s.Tries[0] != 1 {
		t.Fatal("first failure")
	}
	g.s.Phase = "roll"
	apply(t, g, 0, `{"type":"roll"}`)
	g.s.Phase = "roll"
	ev := apply(t, g, 0, `{"type":"roll"}`)
	if g.s.Held[0] || g.s.Cash[0] != 1450 || g.s.Pos[0] != 12 || !hasEvent(ev, "holdFee") {
		t.Fatalf("forced pay: %+v %s", g.s.Cash, evTypes(ev))
	}
	// forced payment with no cash goes through the debt phase and then moves
	g = hold(dice(1, 2))
	g.s.Tries[0] = 2
	own(g, 0, 6)
	setCash(g, 0, 20)
	apply(t, g, 0, `{"type":"roll"}`)
	if g.s.Phase != "debt" || g.s.Debt.After != "move" {
		t.Fatalf("phase %s", g.s.Phase)
	}
	apply(t, g, 0, `{"type":"mortgage","square":6}`)
	if g.s.Pos[0] != 12 || g.s.Phase != "buy" || g.s.Cash[0] != 20 {
		t.Fatalf("after debt: pos %d phase %s cash %d", g.s.Pos[0], g.s.Phase, g.s.Cash[0])
	}
	sCheck(t, g)
}

func TestSanthaiAuction(t *testing.T) {
	g := newS(3, nil)
	at(g, 0, 6)
	g.s.Phase = "buy"
	apply(t, g, 0, `{"type":"decline"}`)
	if g.s.Phase != "auction" || g.Turn() != 1 {
		t.Fatalf("auction starts with the next seat: %d", g.Turn())
	}
	reject(t, g, 0, `{"type":"bid","amount":10}`, ErrNotYourTurn)
	reject(t, g, 1, `{"type":"bid","amount":9}`, ErrIllegal)
	reject(t, g, 1, `{"type":"bid","amount":99999}`, ErrIllegal)
	reject(t, g, 1, `{"type":"bid"}`, ErrIllegal)
	reject(t, g, 1, `{"type":"roll"}`, ErrIllegal)
	apply(t, g, 1, `{"type":"bid","amount":10}`)
	reject(t, g, 2, `{"type":"bid","amount":19}`, ErrIllegal)
	apply(t, g, 2, `{"type":"bid","amount":25}`)
	if g.Turn() != 0 {
		t.Fatalf("decliner bids last: %d", g.Turn())
	}
	apply(t, g, 0, `{"type":"pass"}`)
	reject(t, g, 1, `{"type":"bid","amount":34}`, ErrIllegal)
	ev := apply(t, g, 1, `{"type":"pass"}`)
	if !hasEvent(ev, "auctionEnd") || g.s.Owner[6] != 2 || g.s.Cash[2] != 1475 || g.s.Phase != "act" || g.Turn() != 0 {
		t.Fatalf("won: owner %d cash %d phase %s", g.s.Owner[6], g.s.Cash[2], g.s.Phase)
	}
	sCheck(t, g)
	// nobody bids: lot stays with the bank
	g = newS(2, nil)
	at(g, 0, 6)
	g.s.Phase = "buy"
	apply(t, g, 0, `{"type":"decline"}`)
	apply(t, g, 1, `{"type":"pass"}`)
	apply(t, g, 0, `{"type":"pass"}`)
	if g.s.Owner[6] != -1 || g.s.Phase != "act" || g.s.Turn != 0 {
		t.Fatal("unsold")
	}
	// a seat that cannot afford the minimum step is skipped automatically
	g = newS(3, nil)
	at(g, 0, 6)
	g.s.Phase = "buy"
	setCash(g, 1, 5)
	apply(t, g, 0, `{"type":"decline"}`)
	if g.Turn() != 2 {
		t.Fatalf("broke seat skipped: %d", g.Turn())
	}
	// forfeit of the current bidder and of the high bidder
	apply(t, g, 2, `{"type":"bid","amount":50}`)
	g.Forfeit(2)
	if g.s.Auction == nil || g.s.Auction.HighSeat != -1 || g.Turn() != 0 {
		t.Fatalf("forfeit in auction: %+v", g.s.Auction)
	}
	sCheck(t, g)
}

func TestSanthaiBuild(t *testing.T) {
	g := newS(2, nil)
	own(g, 0, 1)
	g.s.Phase = "act"
	reject(t, g, 0, `{"type":"build","square":1}`, ErrIllegal) // group incomplete
	own(g, 0, 2)
	reject(t, g, 0, `{"type":"build","square":0}`, ErrIllegal)
	reject(t, g, 0, `{"type":"build","square":5}`, ErrIllegal)
	reject(t, g, 0, `{"type":"build","square":99}`, ErrBadAction)
	reject(t, g, 0, `{"type":"build"}`, ErrBadAction)
	apply(t, g, 0, `{"type":"build","square":1}`)
	if g.s.Build[1] != 1 || g.s.Cash[0] != 1450 {
		t.Fatal("first stall")
	}
	reject(t, g, 0, `{"type":"build","square":1}`, ErrIllegal) // uneven
	reject(t, g, 0, `{"type":"mortgage","square":2}`, ErrIllegal)
	apply(t, g, 0, `{"type":"build","square":2}`)
	for lvl := 2; lvl <= 4; lvl++ {
		apply(t, g, 0, `{"type":"build","square":1}`)
		apply(t, g, 0, `{"type":"build","square":2}`)
	}
	if g.s.Build[1] != 4 || g.s.Build[2] != 4 {
		t.Fatal("four stalls")
	}
	apply(t, g, 0, `{"type":"build","square":1}`) // warehouse
	if g.s.Build[1] != 5 {
		t.Fatal("warehouse")
	}
	reject(t, g, 0, `{"type":"build","square":1}`, ErrIllegal)
	reject(t, g, 0, `{"type":"sellBuilding","square":2}`, ErrIllegal) // 2 is not the highest
	c := g.s.Cash[0]
	apply(t, g, 0, `{"type":"sellBuilding","square":1}`)
	if g.s.Build[1] != 4 || g.s.Cash[0] != c+25 {
		t.Fatal("sell refunds half")
	}
	sCheck(t, g)
	// mortgaged lot in the group blocks building; buildings need cash
	g = newS(2, nil)
	own(g, 0, 1, 2)
	g.s.Phase = "act"
	g.s.Mort[2] = true
	reject(t, g, 0, `{"type":"build","square":1}`, ErrIllegal)
	g.s.Mort[2] = false
	setCash(g, 0, 40)
	reject(t, g, 0, `{"type":"build","square":1}`, ErrIllegal)
	g.s.Phase = "roll"
	reject(t, g, 0, `{"type":"mortgage","square":1}`, ErrIllegal)
}

func TestSanthaiMortgageRedeem(t *testing.T) {
	g := newS(2, nil)
	own(g, 0, 6)
	g.s.Phase = "act"
	apply(t, g, 0, `{"type":"mortgage","square":6}`)
	if !g.s.Mort[6] || g.s.Cash[0] != 1550 {
		t.Fatal("mortgage value is half the price")
	}
	reject(t, g, 0, `{"type":"mortgage","square":6}`, ErrIllegal)
	reject(t, g, 0, `{"type":"redeem","square":7}`, ErrIllegal)
	apply(t, g, 0, `{"type":"redeem","square":6}`)
	if g.s.Mort[6] || g.s.Cash[0] != 1550-55 { // 50 + 10% = 55
		t.Fatalf("redeem cost: %d", g.s.Cash[0])
	}
	// mortgaged lots collect no rent
	own(g, 0, 7)
	g.s.Mort[7] = true
	g.s.Turn, g.s.Phase, g.s.Dice = 1, "roll", []int{1, 1}
	g.rng = dice(2, 3)
	at(g, 1, 2)
	apply(t, g, 1, `{"type":"roll"}`) // 2+5 -> 7
	if g.s.Cash[1] != 1500 {
		t.Fatal("no rent on a mortgaged lot")
	}
	sCheck(t, g)
}

func TestSanthaiRents(t *testing.T) {
	g := newS(2, nil)
	own(g, 0, 1)
	if g.s.rent(1) != 2 {
		t.Fatalf("base rent %d", g.s.rent(1))
	}
	own(g, 0, 2)
	if g.s.rent(1) != 4 {
		t.Fatalf("unbuilt full group pays double: %d", g.s.rent(1))
	}
	g.s.Build[1] = 2
	if g.s.rent(1) != 20 {
		t.Fatalf("two stalls: %d", g.s.rent(1))
	}
	g.s.Build[1] = 5
	if g.s.rent(1) != 120 {
		t.Fatalf("warehouse: %d", g.s.rent(1))
	}
	own(g, 1, 5)
	if g.s.rent(5) != 25 {
		t.Fatal("one ferry")
	}
	own(g, 1, 14)
	if g.s.rent(5) != 50 {
		t.Fatal("two ferries")
	}
	own(g, 1, 23)
	if g.s.rent(23) != 100 {
		t.Fatal("three ferries")
	}
	g.s.Dice = []int{3, 4}
	own(g, 0, 11)
	if g.s.rent(11) != 28 {
		t.Fatalf("workshop x4: %d", g.s.rent(11))
	}
	own(g, 0, 32)
	if g.s.rent(11) != 70 {
		t.Fatalf("workshop x10: %d", g.s.rent(11))
	}
	// a ferry mortgaged still counts towards the number owned; rent is paid in a real landing
	g = newS(2, dice(2, 3))
	own(g, 0, 5, 14)
	at(g, 1, 0)
	g.s.Turn = 1
	apply(t, g, 1, `{"type":"roll"}`) // 5 -> ferry
	if g.s.Cash[1] != 1450 || g.s.Cash[0] != 1550 {
		t.Fatalf("ferry rent paid: %v", g.s.Cash)
	}
}

func TestSanthaiDebtAndBankruptcy(t *testing.T) {
	// toll with too little cash: raise it by mortgaging
	g := newS(2, dice(1, 3))
	g.s.Turn = 1
	own(g, 1, 1, 2)
	setCash(g, 1, 100)
	apply(t, g, 1, `{"type":"roll"}`) // 4 = Harbour Toll 150
	if g.s.Phase != "debt" || g.s.Debt.Amount != 150 {
		t.Fatalf("phase %s", g.s.Phase)
	}
	reject(t, g, 1, `{"type":"endTurn"}`, ErrIllegal)
	reject(t, g, 1, `{"type":"build","square":1}`, ErrIllegal)
	reject(t, g, 1, `{"type":"redeem","square":1}`, ErrIllegal)
	apply(t, g, 1, `{"type":"mortgage","square":1}`)
	if g.s.Phase != "debt" {
		t.Fatal("still short")
	}
	apply(t, g, 1, `{"type":"mortgage","square":2}`)
	if g.s.Phase != "act" || g.s.Cash[1] != 9 {
		t.Fatalf("paid: phase %s cash %v", g.s.Phase, g.s.Cash)
	}
	sCheck(t, g)
	// buildings must be sold before mortgaging, and selling can clear the debt
	g = newS(2, dice(1, 3))
	g.s.Turn = 1
	own(g, 1, 1, 2)
	g.s.Build[1], g.s.Build[2] = 3, 3
	setCash(g, 1, 0)
	apply(t, g, 1, `{"type":"roll"}`)
	reject(t, g, 1, `{"type":"mortgage","square":1}`, ErrIllegal)
	for g.s.Phase == "debt" {
		apply(t, g, 1, `{"type":"sellBuilding","square":1}`)
		if g.s.Phase == "debt" {
			apply(t, g, 1, `{"type":"sellBuilding","square":2}`)
		}
	}
	sCheck(t, g)
	// bankruptcy to a creditor: lots and cash move over, play continues
	g = newS(3, dice(2, 4))
	g.s.Turn = 1
	own(g, 0, 6)
	own(g, 1, 1)
	g.s.Build[6] = 0
	g.s.Cash[0] += 0
	setCash(g, 1, 1)
	g.s.Round = 3
	apply(t, g, 1, `{"type":"roll"}`) // lands on 6, owned by 0, rent 5, cash 1
	if g.s.Phase != "debt" || g.s.Debt.Creditor != 0 {
		t.Fatal("rent debt")
	}
	c0 := g.s.Cash[0]
	apply(t, g, 1, `{"type":"mortgage","square":1}`) // +27 -> 28 >= 5: paid
	if g.s.Phase != "act" || g.s.Cash[0] != c0+5 {
		t.Fatalf("paid rent: %d", g.s.Cash[0])
	}
	g = newS(3, dice(2, 4))
	g.s.Turn = 1
	own(g, 0, 6)
	own(g, 1, 1)
	g.s.Mort[1] = true
	setCash(g, 1, 1)
	apply(t, g, 1, `{"type":"roll"}`)
	if g.s.Phase != "debt" {
		t.Fatal("debt expected")
	}
	reject(t, g, 1, `{"type":"mortgage","square":1}`, ErrIllegal)
	c0 = g.s.Cash[0]
	ev := apply(t, g, 1, `{"type":"bankrupt"}`)
	if !hasEvent(ev, "bankrupt") || !g.s.Out[1] || g.s.Owner[1] != 0 || !g.s.Mort[1] || g.s.Cash[0] != c0+1 || g.s.Cash[1] != 0 {
		t.Fatalf("bankruptcy transfer: owner %d cash %v", g.s.Owner[1], g.s.Cash)
	}
	if g.Result() != nil || g.s.Turn != 2 || g.s.Phase != "roll" {
		t.Fatalf("play continues with seat 2: turn %d", g.s.Turn)
	}
	sCheck(t, g)
	// bankruptcy to the bank frees the lots; with one seat left the game ends
	g = newS(2, dice(1, 3))
	own(g, 0, 1, 2)
	g.s.Build[1] = 2
	setCash(g, 0, 10)
	apply(t, g, 0, `{"type":"roll"}`) // toll 150, can raise 2*25 + 2*... via sale then mortgages
	for g.s.Phase == "debt" {
		if len(g.legal(0)) == 0 {
			t.Fatal("no legal action in debt")
		}
		a := g.Auto(0)
		apply(t, g, 0, string(a))
	}
	sCheck(t, g)
}

func TestSanthaiBankruptToBank(t *testing.T) {
	g := newS(2, dice(1, 3))
	own(g, 0, 1)
	g.s.Mort[1] = true
	setCash(g, 0, 10)
	apply(t, g, 0, `{"type":"roll"}`)
	apply(t, g, 0, `{"type":"bankrupt"}`)
	r := g.Result()
	if r == nil || r.Winner != 1 || fmt.Sprint(r.Ranks) != "[1 0]" || g.s.Owner[1] != -1 || g.s.Mort[1] {
		t.Fatalf("result %+v owner %d", r, g.s.Owner[1])
	}
	if g.s.Bank+g.s.Cash[0]+g.s.Cash[1] != 3000 {
		t.Fatal("coins conserved")
	}
}

func TestSanthaiNews(t *testing.T) {
	land := func(id int, setup func(g *sGame)) (*sGame, []Event) {
		g := newS(2, dice(1, 2))
		topCard(g, id)
		if setup != nil {
			setup(g)
		}
		ev := apply(t, g, 0, `{"type":"roll"}`) // 0 -> 3 (News)
		sCheck(t, g)
		if !hasEvent(ev, "news") {
			t.Fatal("no news event")
		}
		return g, ev
	}
	g, _ := land(0, nil)
	if g.s.Cash[0] != 1620 || g.s.Phase != "act" {
		t.Fatal("collect")
	}
	g, _ = land(1, nil)
	if g.s.Cash[0] != 1420 {
		t.Fatal("pay")
	}
	g, _ = land(2, nil) // advance to Threshold from 3: wraps -> +200
	if g.s.Pos[0] != 0 || g.s.Cash[0] != 1700 {
		t.Fatalf("harbour-run: pos %d cash %d", g.s.Pos[0], g.s.Cash[0])
	}
	g, _ = land(3, nil)
	if g.s.Pos[0] != 5 || g.s.Phase != "buy" {
		t.Fatal("nearest ferry")
	}
	g, _ = land(4, func(g *sGame) { own(g, 0, 1, 2); g.s.Build[1], g.s.Build[2] = 2, 5 })
	if g.s.Cash[0] != 1500-195 {
		t.Fatalf("per building: %d", g.s.Cash[0])
	}
	g, _ = land(6, nil)
	if g.s.Pos[0] != 0 || g.s.Cash[0] != 1500 {
		t.Fatal("back 3 does not pay the start bonus")
	}
	g, _ = land(7, nil)
	if len(g.s.Passes[0]) != 1 || containsInt(g.s.NewsDisc, 7) || containsInt(g.s.Deck, 7) {
		t.Fatal("hold pass kept")
	}
	g, _ = land(8, nil)
	if !g.s.Held[0] || g.s.Pos[0] != 9 || g.s.Phase != "act" {
		t.Fatal("go to customs")
	}
	g, _ = land(11, nil)
	if g.s.Pos[0] != 24 || g.s.Cash[0] != 1500 || g.s.Phase != "buy" {
		t.Fatal("advance without wrapping")
	}
	g, _ = land(15, nil)
	if g.s.Pos[0] != 11 || g.s.Phase != "buy" {
		t.Fatal("nearest workshop")
	}
	// drawing from an empty deck reshuffles the used cards
	g = newS(2, dice(1, 2))
	g.s.NewsDisc, g.s.Deck = append(g.s.NewsDisc, g.s.Deck...), []int{}
	apply(t, g, 0, `{"type":"roll"}`)
	if len(g.s.Deck) != 15 || len(g.s.NewsDisc) != 1 {
		t.Fatalf("reshuffle: deck %d disc %d", len(g.s.Deck), len(g.s.NewsDisc))
	}
	sCheck(t, g)
}

func TestSanthaiTrade(t *testing.T) {
	setup := func() *sGame {
		g := newS(3, nil)
		own(g, 0, 1)
		own(g, 1, 2, 6)
		g.s.Phase = "act"
		return g
	}
	g := setup()
	reject(t, g, 0, `{"type":"offer","to":0,"giveSquares":[1]}`, ErrIllegal)
	reject(t, g, 0, `{"type":"offer","to":7,"giveSquares":[1]}`, ErrIllegal)
	reject(t, g, 0, `{"type":"offer","to":1}`, ErrIllegal)
	reject(t, g, 0, `{"type":"offer","to":1,"giveSquares":[2]}`, ErrIllegal)
	reject(t, g, 0, `{"type":"offer","to":1,"giveSquares":[1,1]}`, ErrIllegal)
	reject(t, g, 0, `{"type":"offer","to":1,"giveCoins":9999}`, ErrIllegal)
	reject(t, g, 0, `{"type":"offer","to":1,"giveCoins":-5,"wantCoins":5}`, ErrIllegal)
	reject(t, g, 0, `{"type":"offer","to":1,"wantSquares":[1]}`, ErrIllegal)
	reject(t, g, 0, `{"type":"offer","to":1}`, ErrIllegal)
	reject(t, g, 0, `{"type":"offer","to":1,"giveCoins":0}`, ErrIllegal)
	reject(t, g, 1, `{"type":"offer","to":0,"giveCoins":5}`, ErrNotYourTurn)
	g.s.Build[2] = 1 // buildings in the group block a transfer
	reject(t, g, 0, `{"type":"offer","to":1,"giveSquares":[1],"wantSquares":[2]}`, ErrIllegal)
	g.s.Build[2] = 0
	apply(t, g, 0, `{"type":"offer","to":1,"giveSquares":[1],"giveCoins":100,"wantSquares":[2]}`)
	if g.s.Phase != "trade" || g.Turn() != 1 {
		t.Fatal("target must answer")
	}
	reject(t, g, 0, `{"type":"endTurn"}`, ErrNotYourTurn)
	reject(t, g, 2, `{"type":"accept"}`, ErrNotYourTurn)
	reject(t, g, 1, `{"type":"withdraw"}`, ErrIllegal)
	reject(t, g, 1, `{"type":"endTurn"}`, ErrIllegal)
	if len(viewMap(t, g, 0)["legal"].([]any)) != 1 || len(viewMap(t, g, 1)["legal"].([]any)) != 2 || len(viewMap(t, g, 2)["legal"].([]any)) != 0 {
		t.Fatal("legal lists in trade")
	}
	apply(t, g, 1, `{"type":"accept"}`)
	if g.s.Owner[1] != 1 || g.s.Owner[2] != 0 || g.s.Cash[0] != 1400 || g.s.Cash[1] != 1600 || g.s.Phase != "act" || g.s.Offer != nil {
		t.Fatalf("trade result owners %d %d cash %v", g.s.Owner[1], g.s.Owner[2], g.s.Cash)
	}
	sCheck(t, g)
	g = setup()
	apply(t, g, 0, `{"type":"offer","to":1,"giveCoins":10}`)
	apply(t, g, 0, `{"type":"withdraw"}`)
	if g.s.Phase != "act" || g.Turn() != 0 {
		t.Fatal("withdraw")
	}
	apply(t, g, 0, `{"type":"offer","to":1,"giveCoins":10}`)
	apply(t, g, 1, `{"type":"reject"}`)
	if g.s.Phase != "act" || g.s.Owner[1] != 0 {
		t.Fatal("reject")
	}
	// the target leaving cancels the offer; the proposer leaving too
	apply(t, g, 0, `{"type":"offer","to":1,"giveCoins":10}`)
	g.Forfeit(1)
	if g.s.Phase != "act" || g.s.Offer != nil || g.Turn() != 0 {
		t.Fatal("target forfeits")
	}
	g = setup()
	apply(t, g, 0, `{"type":"offer","to":1,"giveCoins":10}`)
	g.Forfeit(0)
	if g.s.Offer != nil || g.s.Turn == 0 || g.s.Phase != "roll" {
		t.Fatal("proposer forfeits")
	}
	sCheck(t, g)
	// Auto answers offers addressed to it
	g = setup()
	apply(t, g, 0, `{"type":"offer","to":1,"giveCoins":500}`)
	if string(g.Auto(1)) != `{"type":"accept"}` {
		t.Fatalf("free money is accepted: %s", g.Auto(1))
	}
	g = setup()
	apply(t, g, 0, `{"type":"offer","to":1,"giveCoins":10,"wantSquares":[6]}`)
	if string(g.Auto(1)) != `{"type":"reject"}` {
		t.Fatal("a lowball is rejected")
	}
	if g.Auto(0) != nil {
		t.Fatal("proposer has nothing to do")
	}
}

func TestSanthaiRoundsAndEnd(t *testing.T) {
	g := newS(2, nil)
	g.s.Turn, g.s.Phase = 1, "act"
	apply(t, g, 1, `{"type":"endTurn"}`)
	if g.s.Round != 2 || g.s.Turn != 0 {
		t.Fatal("round counter")
	}
	g = newS(3, nil)
	g.s.Round, g.s.Turn, g.s.Phase = sMaxRounds, 2, "act"
	setCash(g, 0, 1000)
	own(g, 1, 35)
	setCash(g, 1, 1500)
	setCash(g, 2, 1200)
	ev := apply(t, g, 2, `{"type":"endTurn"}`)
	r := g.Result()
	if r == nil || !hasEvent(ev, "gameOver") || r.Winner != 1 || fmt.Sprint(r.Ranks) != "[1 2 0]" || r.Scores[1] != 1900 {
		t.Fatalf("round limit: %+v", r)
	}
	if g.Turn() != -1 || g.s.Phase != "over" {
		t.Fatal("over")
	}
	sCheck(t, g)
	reject(t, g, 0, `{"type":"roll"}`, ErrOver)
	for s := -1; s < 3; s++ {
		if len(viewMap(t, g, s)["legal"].([]any)) != 0 {
			t.Fatal("no legal actions after the end")
		}
	}
}

func TestSanthaiIllegal(t *testing.T) {
	g := newS(3, dice(2, 4))
	for _, a := range []string{`{"type":"buy"}`, `{"type":"decline"}`, `{"type":"endTurn"}`, `{"type":"bid","amount":10}`, `{"type":"pass"}`,
		`{"type":"accept"}`, `{"type":"reject"}`, `{"type":"bankrupt"}`, `{"type":"redeem","square":1}`, `{"type":"payHold"}`, `{"type":"useHoldPass"}`} {
		reject(t, g, 0, a, ErrIllegal)
	}
	reject(t, g, 1, `{"type":"roll"}`, ErrNotYourTurn)
	reject(t, g, 3, `{"type":"roll"}`, ErrIllegal)
	reject(t, g, -1, `{"type":"roll"}`, ErrIllegal)
	reject(t, g, 0, `{"type":"teleport"}`, ErrBadAction)
	apply(t, g, 0, `{"type":"roll"}`)
	reject(t, g, 0, `{"type":"roll"}`, ErrIllegal)
	reject(t, g, 0, `{"type":"buy","amount":"x"}`, ErrBadAction)
	// not enough cash to buy
	setCash(g, 0, 50)
	reject(t, g, 0, `{"type":"buy"}`, ErrIllegal)
	apply(t, g, 0, `{"type":"decline"}`)
}

// santhaiSecrecy: upcoming News cards never appear in any view or event; neither does a card order.
func santhaiSecrecy(t *testing.T, gm Game, ev []Event) {
	g := gm.(*sGame)
	b, _ := json.Marshal(ev)
	evj := string(b)
	for _, id := range g.s.Deck {
		if strings.Contains(evj, `"`+sNews[id].Key+`"`) {
			t.Fatalf("event reveals upcoming card %s", sNews[id].Key)
		}
	}
	for _, seat := range []int{-1, g.s.Turn, (g.s.Turn + 1) % g.s.Seats} {
		v := viewJSON(t, gm, seat)
		for _, c := range sNews {
			if strings.Contains(v, c.Key) {
				t.Fatalf("seat %d view contains news key %s", seat, c.Key)
			}
		}
		if strings.Contains(v, `"deck"`) {
			t.Fatal("deck in view")
		}
	}
}

func TestSanthaiViewShape(t *testing.T) {
	g := midGame(t, "santhai", 4, 60, 11)
	for seat := -1; seat < 4; seat++ {
		m := viewMap(t, g, seat)
		if len(m["lots"].([]any)) != 27 || len(m["players"].([]any)) != 4 || m["boardVersion"].(float64) != 1 {
			t.Fatal("view shape")
		}
	}
}

func TestSanthaiSimulation(t *testing.T) {
	n := 0
	check := func(t *testing.T, gm Game) {
		g := gm.(*sGame)
		if n++; n%5 == 0 || g.s.Over {
			if err := g.s.validate(); err != nil {
				t.Fatalf("%v\n%+v", err, g.s)
			}
		}
		if g.s.Over && g.s.Round > sMaxRounds+1 {
			t.Fatal("round")
		}
	}
	for seats := 2; seats <= 6; seats++ {
		simulate(t, "santhai", seats, 300, 30000, check, santhaiSecrecy)
	}
}
