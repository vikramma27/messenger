package games

import (
	"encoding/json"
	"fmt"
	"strings"
	"testing"
)

// Card ids used below (see vannam.go): kaavi 0-24, manjal 25-49, pachai 50-74, neelam 75-99.
// number n copy c of suit s: s*25 + 1 + (n-1)*2 + c; pause +19; turn +21; take2 +23.
const (
	red0     = 0
	red5     = 9
	red7     = 13
	redPause = 19
	redTurn  = 21
	redTake2 = 23
	yel5     = 25 + 9
	yel7     = 25 + 13
	yel3     = 25 + 5
	grn2     = 50 + 3
	blu9     = 75 + 17
	any1     = 100
	any2     = 101
	four1    = 104
)

// vSetup builds a game whose hands and top card are fixed; remaining cards form the draw pile.
func vSetup(seats int, hands [][]int, top, suit int) *vGame {
	g := newVannam(seats, &splitmix{1}).(*vGame)
	used := map[int]bool{top: true}
	for i := range g.s.Hands {
		g.s.Hands[i] = []int{}
		if i < len(hands) {
			g.s.Hands[i] = append([]int{}, hands[i]...)
			for _, c := range hands[i] {
				used[c] = true
			}
		}
	}
	g.s.Draw = nil
	for c := vCards - 1; c >= 0; c-- {
		if !used[c] {
			g.s.Draw = append(g.s.Draw, c)
		}
	}
	g.s.Disc = []int{top}
	g.s.Suit = suit
	g.s.Turn, g.s.Dir, g.s.Phase, g.s.Drawn, g.s.Catch = 0, 1, "play", -1, -1
	return g
}

func play(c int, extra string) string { return fmt.Sprintf(`{"type":"play","card":%d%s}`, c, extra) }

func TestVannamDeck(t *testing.T) {
	kinds := map[string]int{}
	suits := map[string]int{}
	for id := 0; id < vCards; id++ {
		k, v := vKind(id)
		key := k
		if k == "num" {
			key = fmt.Sprintf("num%d", v)
		}
		kinds[key]++
		suits[vView(id).Suit]++
	}
	if kinds["num0"] != 4 || kinds["pause"] != 8 || kinds["turn"] != 8 || kinds["take2"] != 8 || kinds["any"] != 4 || kinds["any4"] != 4 {
		t.Fatalf("composition %v", kinds)
	}
	for n := 1; n <= 9; n++ {
		if kinds[fmt.Sprintf("num%d", n)] != 8 {
			t.Fatalf("number %d: %v", n, kinds)
		}
	}
	for _, s := range vSuitNames {
		if suits[s] != 25 {
			t.Fatalf("suit %s has %d", s, suits[s])
		}
	}
	for seats := 2; seats <= 6; seats++ {
		for seed := 0; seed < 300; seed++ {
			g := newVannam(seats, &splitmix{uint64(seed)}).(*vGame)
			if g.s.top() >= 100 {
				t.Fatal("first card must not be a wild")
			}
			for _, h := range g.s.Hands {
				if len(h) != 7 {
					t.Fatal("deal 7")
				}
			}
			if len(g.s.Draw)+len(g.s.Disc)+7*seats != vCards {
				t.Fatal("card count")
			}
		}
	}
}

func TestVannamMatching(t *testing.T) {
	g := vSetup(3, [][]int{{red7, yel5, yel7, blu9}, {80}, {81}}, red5, 0)
	g.s.Hands[0] = []int{red7, yel5, yel7, blu9}
	legal := g.s.playableCards(0)
	want := map[int]bool{red7: true, yel5: true}
	if len(legal) != 2 || !want[legal[0]] || !want[legal[1]] {
		t.Fatalf("playable %v", legal)
	}
	reject(t, g, 0, play(yel7, ""), ErrIllegal)
	reject(t, g, 0, play(blu9, ""), ErrIllegal)
	reject(t, g, 0, play(999, ""), ErrIllegal)
	reject(t, g, 1, play(red5, ""), ErrNotYourTurn)
	apply(t, g, 0, play(yel5, "")) // same number, other colour: colour in force changes
	if g.s.Suit != 1 || g.Turn() != 1 || g.s.top() != yel5 {
		t.Fatalf("%+v", g.s.Suit)
	}
	// zero matches zero of another suit; action matches same action
	g = vSetup(2, [][]int{{25, redTake2, 99}, {80, 81}}, red0, 0)
	if len(g.s.playableCards(0)) != 2 { // 25 (yellow zero) and red take2 (colour)
		t.Fatalf("zero face: %v", g.s.playableCards(0))
	}
}

func TestVannamWild(t *testing.T) {
	g := vSetup(3, [][]int{{any1, yel3, blu9}, {80, 81}, {82, 83}}, red5, 0)
	reject(t, g, 0, play(any1, ""), ErrBadAction)
	reject(t, g, 0, play(any1, `,"suit":"purple"`), ErrBadAction)
	apply(t, g, 0, play(any1, `,"suit":"pachai"`))
	if g.s.Suit != 2 || g.Turn() != 1 {
		t.Fatalf("wild suit %d", g.s.Suit)
	}
	// any4: refused while the hand holds the current suit, allowed otherwise, next draws 4 and is skipped
	g = vSetup(3, [][]int{{four1, red7, blu9}, {80, 81}, {82, 83}}, red5, 0)
	reject(t, g, 0, play(four1, `,"suit":"neelam"`), ErrIllegal)
	g = vSetup(3, [][]int{{four1, yel7, blu9}, {80, 81}, {82, 83}}, red5, 0)
	apply(t, g, 0, play(four1, `,"suit":"neelam"`))
	if len(g.s.Hands[1]) != 6 || g.Turn() != 2 || g.s.Suit != 3 {
		t.Fatalf("any4: hand1=%d turn=%d", len(g.s.Hands[1]), g.Turn())
	}
	// a wild does not count as "a card of the current suit"
	g = vSetup(2, [][]int{{four1, any2, yel7}, {80, 81}}, red5, 0)
	apply(t, g, 0, play(four1, `,"suit":"kaavi"`))
}

func TestVannamActions(t *testing.T) {
	// pause: next seat skipped
	g := vSetup(4, [][]int{{redPause, yel7, blu9}, {80, 81}, {82, 83}, {84, 85}}, red5, 0)
	apply(t, g, 0, play(redPause, ""))
	if g.Turn() != 2 {
		t.Fatalf("pause: %d", g.Turn())
	}
	// take2: next draws two and is skipped
	g = vSetup(4, [][]int{{redTake2, yel7, blu9}, {80, 81}, {82, 83}, {84, 85}}, red5, 0)
	ev := apply(t, g, 0, play(redTake2, ""))
	if len(g.s.Hands[1]) != 4 || g.Turn() != 2 || !hasEvent(ev, "penalty") {
		t.Fatalf("take2: %d %d", len(g.s.Hands[1]), g.Turn())
	}
	// turn: reverses with 3+ seats
	g = vSetup(4, [][]int{{redTurn, yel7, blu9}, {80, 81}, {82, 83}, {84, 85}}, red5, 0)
	apply(t, g, 0, play(redTurn, ""))
	if g.Turn() != 3 || g.s.Dir != -1 {
		t.Fatalf("turn: %d dir %d", g.Turn(), g.s.Dir)
	}
	// turn with two seats acts as a skip
	g = vSetup(2, [][]int{{redTurn, yel7, blu9}, {80, 81}}, red5, 0)
	apply(t, g, 0, play(redTurn, ""))
	if g.Turn() != 0 {
		t.Fatalf("turn with 2 seats must skip: %d", g.Turn())
	}
	// wrap-around in reverse
	g = vSetup(3, [][]int{{redTurn, yel7}, {80, 81}, {82, 83}}, red5, 0)
	apply(t, g, 0, play(redTurn, ""))
	if g.Turn() != 2 {
		t.Fatalf("reverse wraps: %d", g.Turn())
	}
}

func TestVannamDrawPass(t *testing.T) {
	g := vSetup(3, [][]int{{yel7, blu9}, {80, 81}, {82, 83}}, red5, 0)
	reject(t, g, 0, `{"type":"pass"}`, ErrIllegal) // only after drawing
	n := len(g.s.Draw)
	ev := apply(t, g, 0, `{"type":"draw"}`)
	if b, _ := json.Marshal(ev); strings.Contains(string(b), fmt.Sprintf(`"id":%d`, g.s.Drawn)) {
		t.Fatal("draw event must not reveal the card")
	}
	if len(g.s.Hands[0]) != 3 || len(g.s.Draw) != n-1 || g.s.Phase != "drawn" || g.Turn() != 0 {
		t.Fatal("draw one, same player")
	}
	reject(t, g, 0, `{"type":"draw"}`, ErrIllegal)
	reject(t, g, 0, play(blu9, ""), ErrIllegal) // only the drawn card may be played
	apply(t, g, 0, `{"type":"pass"}`)
	if g.Turn() != 1 || g.s.Phase != "play" {
		t.Fatal("pass moves on")
	}
	// drawn card playable: set the draw pile so the next card is red 7
	g = vSetup(2, [][]int{{yel7, blu9}, {80, 81}}, red5, 0)
	g.s.Draw = append(g.s.Draw, red7)
	apply(t, g, 0, `{"type":"draw"}`)
	reject(t, g, 0, play(yel7, ""), ErrIllegal)
	apply(t, g, 0, play(red7, ""))
	if g.Turn() != 1 || g.s.top() != red7 {
		t.Fatal("play drawn card")
	}
}

func TestVannamReshuffle(t *testing.T) {
	g := vSetup(2, [][]int{{yel7, blu9}, {80, 81}}, red5, 0)
	g.s.Disc = append([]int{}, g.s.Draw...)
	g.s.Disc = append(g.s.Disc, red5)
	g.s.Draw = nil
	total := len(g.s.Disc)
	apply(t, g, 0, `{"type":"draw"}`)
	if g.s.top() != red5 || len(g.s.Disc) != 1 || len(g.s.Draw) != total-2 || len(g.s.Hands[0]) != 3 {
		t.Fatalf("reshuffle: disc %d draw %d", len(g.s.Disc), len(g.s.Draw))
	}
	// nothing left at all: draw yields nothing, player must pass
	g = vSetup(2, [][]int{{yel7, blu9}, {80, 81}}, red5, 0)
	g.s.Draw = nil
	apply(t, g, 0, `{"type":"draw"}`)
	if g.s.Phase != "drawn" || g.s.Drawn != -1 {
		t.Fatal("empty draw")
	}
	apply(t, g, 0, `{"type":"pass"}`)
}

func TestVannamLastCard(t *testing.T) {
	// declared: no penalty window
	g := vSetup(3, [][]int{{red7, yel7}, {80, 81, 82}, {83, 84}}, red5, 0)
	apply(t, g, 0, play(red7, `,"last":true`))
	if g.s.Catch != -1 {
		t.Fatal("declared")
	}
	reject(t, g, 1, `{"type":"catch","seat":0}`, ErrIllegal)
	// undeclared: anybody may catch, even out of turn
	g = vSetup(3, [][]int{{red7, yel7}, {80, 81, 82}, {83, 84}}, red5, 0)
	apply(t, g, 0, play(red7, ""))
	if g.s.Catch != 0 {
		t.Fatal("window open")
	}
	reject(t, g, 0, `{"type":"catch","seat":0}`, ErrIllegal)
	reject(t, g, 1, `{"type":"catch","seat":2}`, ErrIllegal)
	reject(t, g, 1, `{"type":"call"}`, ErrIllegal)
	ev := apply(t, g, 2, `{"type":"catch","seat":0}`) // seat 2 is not on turn
	if len(g.s.Hands[0]) != 3 || !hasEvent(ev, "catch") || g.s.Catch != -1 || g.Turn() != 1 {
		t.Fatal("caught")
	}
	// late call by the holder, until the next player acts
	g = vSetup(3, [][]int{{red7, yel7}, {80, 81, 82}, {83, 84}}, red5, 0)
	apply(t, g, 0, play(red7, ""))
	apply(t, g, 0, `{"type":"call"}`)
	reject(t, g, 1, `{"type":"catch","seat":0}`, ErrIllegal)
	// too late once the next player acts
	g = vSetup(3, [][]int{{red7, yel7}, {80, 81, 82}, {83, 84}}, red5, 0)
	apply(t, g, 0, play(red7, ""))
	apply(t, g, 1, `{"type":"draw"}`)
	reject(t, g, 2, `{"type":"catch","seat":0}`, ErrIllegal)
	reject(t, g, 0, `{"type":"call"}`, ErrIllegal)
	reject(t, g, 2, `{"type":"catch"}`, ErrBadAction)
}

func TestVannamEnd(t *testing.T) {
	g := vSetup(3, [][]int{{red7}, {80, redTake2, any1}, {yel3, 81}}, red5, 0)
	ev := apply(t, g, 0, play(red7, ""))
	r := g.Result()
	if r == nil || r.Winner != 0 || !hasEvent(ev, "gameOver") || g.Turn() != -1 {
		t.Fatal("round over")
	}
	// scores: numbers face value, actions 20, wild 50
	if r.Scores[1] != 3+20+50 || r.Scores[2] != 3+3 || r.Scores[0] != 0 {
		t.Fatalf("scores %v", r.Scores)
	}
	if fmt.Sprint(r.Ranks) != "[0 2 1]" {
		t.Fatalf("ranks %v", r.Ranks)
	}
	// last card is take2: the victim still draws before scoring
	g = vSetup(2, [][]int{{redTake2}, {80, 81}}, red5, 0)
	apply(t, g, 0, play(redTake2, ""))
	if len(g.s.Hands[1]) != 4 || g.Result() == nil {
		t.Fatal("penalty applies at the end")
	}
	reject(t, g, 1, `{"type":"draw"}`, ErrOver)
}

// vannamSecrecy: a seat's view and the events never reveal cards the seat cannot know.
func vannamSecrecy(t *testing.T, gm Game, ev []Event) {
	g := gm.(*vGame)
	pat := func(c int) string { return fmt.Sprintf(`"id":%d,`, c) }
	for _, seat := range []int{-1, g.s.Turn, (g.s.Turn + 1) % g.s.Seats} {
		v := viewJSON(t, gm, seat)
		own := map[int]bool{g.s.top(): true}
		if seat >= 0 {
			for _, c := range g.s.Hands[seat] {
				own[c] = true
			}
		}
		var hidden []int
		for o, h := range g.s.Hands {
			if o != seat {
				hidden = append(hidden, h...)
			}
		}
		hidden = append(hidden, g.s.Draw...)
		for _, c := range hidden {
			if !own[c] && strings.Contains(v, pat(c)) {
				t.Fatalf("seat %d view leaks card %d: %s", seat, c, v)
			}
		}
		if strings.Contains(v, `"draw":[`) || strings.Contains(v, `"hands"`) {
			t.Fatal("view carries raw piles")
		}
	}
	b, _ := json.Marshal(ev)
	evj := string(b)
	for _, h := range g.s.Hands {
		for _, c := range h {
			if strings.Contains(evj, pat(c)) {
				t.Fatalf("event leaks card %d: %s", c, evj)
			}
		}
	}
	for _, c := range g.s.Draw {
		if strings.Contains(evj, pat(c)) {
			t.Fatalf("event leaks draw pile card %d", c)
		}
	}
}

func TestVannamSimulation(t *testing.T) {
	check := func(t *testing.T, gm Game) {
		g := gm.(*vGame)
		seen := make([]bool, vCards)
		n := 0
		add := func(l []int) {
			for _, c := range l {
				if c < 0 || c >= vCards || seen[c] {
					t.Fatalf("card %d duplicated or out of range", c)
				}
				seen[c] = true
				n++
			}
		}
		for _, h := range g.s.Hands {
			add(h)
		}
		add(g.s.Draw)
		add(g.s.Disc)
		if n != vCards {
			t.Fatalf("%d cards", n)
		}
		if err := g.s.validate(); err != nil {
			t.Fatal(err)
		}
	}
	for seats := 2; seats <= 6; seats++ {
		simulate(t, "vannam", seats, 300, 20000, check, vannamSecrecy)
	}
}
