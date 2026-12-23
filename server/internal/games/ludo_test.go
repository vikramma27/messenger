package games

import (
	"testing"
)

func newL(seats int, rng RNG) *ludoGame { return newLudo(seats, rng).(*ludoGame) }

func TestLudoSetup(t *testing.T) {
	g := newL(2, nil)
	if g.s.Corner[0] != 0 || g.s.Corner[1] != 2 {
		t.Fatalf("2 seats must use opposite corners: %v", g.s.Corner)
	}
	g = newL(4, nil)
	if g.s.Corner[3] != 3 {
		t.Fatal(g.s.Corner)
	}
	for _, p := range g.s.Tok {
		for _, x := range p {
			if x != -1 {
				t.Fatal("tokens start in base")
			}
		}
	}
	for _, sq := range []int{0, 8, 13, 21, 26, 34, 39, 47} {
		if !ludoSafe(sq) {
			t.Fatalf("%d must be safe", sq)
		}
	}
	n := 0
	for sq := 0; sq < 52; sq++ {
		if ludoSafe(sq) {
			n++
		}
	}
	if n != 8 {
		t.Fatalf("%d safe squares", n)
	}
}

func TestLudoNeedSixToLeave(t *testing.T) {
	g := newL(4, dice(3, 6))
	ev := apply(t, g, 0, `{"type":"roll"}`)
	if !hasEvent(ev, "noMove") || g.Turn() != 1 {
		t.Fatalf("expected pass, got %s turn %d", evTypes(ev), g.Turn())
	}
	apply(t, g, 1, `{"type":"roll"}`)
	if g.s.Phase != "move" || len(g.s.moves(1, 6)) != 4 {
		t.Fatal("a six must offer all four tokens")
	}
	apply(t, g, 1, `{"type":"move","token":2}`)
	if g.s.Tok[1][2] != 0 || g.Turn() != 1 || g.s.Phase != "roll" {
		t.Fatalf("token must enter and the six gives an extra roll: %+v", g.s)
	}
}

func TestLudoTripleSix(t *testing.T) {
	g := newL(3, dice(6, 6, 6))
	apply(t, g, 0, `{"type":"roll"}`)
	apply(t, g, 0, `{"type":"move","token":0}`)
	apply(t, g, 0, `{"type":"roll"}`)
	apply(t, g, 0, `{"type":"move","token":1}`)
	ev := apply(t, g, 0, `{"type":"roll"}`)
	if !hasEvent(ev, "tripleSix") || g.Turn() != 1 || g.s.Phase != "roll" {
		t.Fatalf("third six must forfeit the turn: %s", evTypes(ev))
	}
}

func TestLudoSixesResetByOtherRoll(t *testing.T) {
	g := newL(2, dice(6, 6, 2, 6, 6))
	apply(t, g, 0, `{"type":"roll"}`)
	apply(t, g, 0, `{"type":"move","token":0}`)
	apply(t, g, 0, `{"type":"roll"}`)
	apply(t, g, 0, `{"type":"move","token":0}`) // 6 -> 6
	apply(t, g, 0, `{"type":"roll"}`)           // 2
	apply(t, g, 0, `{"type":"move","token":0}`)
	if g.Turn() != 1 {
		t.Fatal("a plain roll ends the chain")
	}
}

func TestLudoCapture(t *testing.T) {
	g := newL(4, dice(4))
	g.s.Tok[0][0], g.s.Tok[1][0] = 10, 1 // both on ring 14
	apply(t, g, 0, `{"type":"roll"}`)
	ev := apply(t, g, 0, `{"type":"move","token":0}`)
	if !hasEvent(ev, "capture") || g.s.Tok[1][0] != -1 || g.Turn() != 0 || g.s.Phase != "roll" {
		t.Fatalf("capture + extra roll expected: %s %+v", evTypes(ev), g.s.Tok)
	}
}

func TestLudoSafeSquareNoCapture(t *testing.T) {
	g := newL(4, dice(3))
	g.s.Tok[0][0], g.s.Tok[1][0] = 5, 47 // seat 1 progress 47 = ring 8 (a star)
	apply(t, g, 0, `{"type":"roll"}`)
	ev := apply(t, g, 0, `{"type":"move","token":0}`)
	if hasEvent(ev, "capture") || g.s.Tok[1][0] != 47 || g.Turn() != 1 {
		t.Fatalf("no capture on a safe square: %s", evTypes(ev))
	}
	// entering on an occupied start square does not capture either
	g = newL(4, dice(6))
	g.s.Tok[1][0] = 39 // ring 13+39=52%52=0 = seat 0's start
	apply(t, g, 0, `{"type":"roll"}`)
	apply(t, g, 0, `{"type":"move","token":0}`)
	if g.s.Tok[1][0] != 39 || g.s.Tok[0][0] != 0 {
		t.Fatal("start squares are safe")
	}
}

func TestLudoBlock(t *testing.T) {
	for _, d := range []int{4, 5} { // land on the block / pass over it
		g := newL(4, nil)
		g.s.Tok[0][0] = 10
		g.s.Tok[1][0], g.s.Tok[1][1] = 1, 1 // ring 14, two tokens
		g.s.Phase, g.s.Dice = "move", d
		reject(t, g, 0, `{"type":"move","token":0}`, ErrIllegal)
	}
	// a single token is not a block
	g := newL(4, nil)
	g.s.Tok[0][0], g.s.Tok[1][0] = 10, 1
	g.s.Phase, g.s.Dice = "move", 5
	apply(t, g, 0, `{"type":"move","token":0}`)
	// own block does not stop its owner
	g = newL(4, nil)
	g.s.Tok[0][0], g.s.Tok[0][1], g.s.Tok[0][2] = 10, 12, 12
	g.s.Phase, g.s.Dice = "move", 4
	apply(t, g, 0, `{"type":"move","token":0}`)
	// entering a start square held by an opposing block is refused
	g = newL(4, nil)
	g.s.Tok[1][0], g.s.Tok[1][1] = 39, 39 // ring 0
	g.s.Phase, g.s.Dice = "move", 6
	reject(t, g, 0, `{"type":"move","token":0}`, ErrIllegal)
	// the block rule is for the ring only: home column squares are never blocked
	g = newL(4, nil)
	g.s.Tok[0][0], g.s.Tok[0][1], g.s.Tok[0][2] = 49, 52, 52
	g.s.Phase, g.s.Dice = "move", 4
	apply(t, g, 0, `{"type":"move","token":0}`)
}

func TestLudoHomeColumnAndExactFinish(t *testing.T) {
	g := newL(3, nil)
	g.s.Tok[0][0] = 54
	g.s.Phase, g.s.Dice = "move", 3
	reject(t, g, 0, `{"type":"move","token":0}`, ErrIllegal)
	g.s.Dice = 2
	ev := apply(t, g, 0, `{"type":"move","token":0}`)
	if !hasEvent(ev, "home") || g.s.Tok[0][0] != 56 || g.Turn() != 0 {
		t.Fatalf("home gives an extra roll: %s", evTypes(ev))
	}
	g.s.Tok[0][0] = 50
	g.s.Phase, g.s.Dice = "move", 3
	apply(t, g, 0, `{"type":"move","token":0}`)
	if g.s.Tok[0][0] != 53 {
		t.Fatal("ring to column")
	}
	// a token at home cannot move again
	g.s.Phase, g.s.Dice, g.s.Turn = "move", 1, 0
	g.s.Tok[0][1] = 56
	reject(t, g, 0, `{"type":"move","token":1}`, ErrIllegal)
}

func TestLudoRanksAndEnd(t *testing.T) {
	g := newL(3, nil)
	g.s.Tok[0] = []int{56, 56, 56, 55}
	g.s.Phase, g.s.Dice = "move", 1
	apply(t, g, 0, `{"type":"move","token":3}`)
	if g.Result() != nil || len(g.s.Ranks) != 1 || g.Turn() != 1 {
		t.Fatal("one finisher out of three: game goes on")
	}
	g.s.Tok[1] = []int{56, 56, 56, 55}
	g.s.Phase, g.s.Dice = "move", 1
	apply(t, g, 1, `{"type":"move","token":3}`)
	r := g.Result()
	if r == nil || r.Winner != 0 || len(r.Ranks) != 3 || r.Ranks[0] != 0 || r.Ranks[1] != 1 || r.Ranks[2] != 2 {
		t.Fatalf("result %+v", r)
	}
	if g.View(2).(map[string]any)["phase"] != "over" {
		t.Fatal("view phase")
	}
}

func TestLudoIllegal(t *testing.T) {
	g := newL(3, dice(6))
	reject(t, g, 1, `{"type":"roll"}`, ErrNotYourTurn)
	reject(t, g, -1, `{"type":"roll"}`, ErrNotYourTurn)
	reject(t, g, 0, `{"type":"move","token":0}`, ErrIllegal) // must roll first
	reject(t, g, 0, `{"type":"fly"}`, ErrBadAction)
	reject(t, g, 0, `garbage`, ErrBadAction)
	apply(t, g, 0, `{"type":"roll"}`)
	reject(t, g, 0, `{"type":"roll"}`, ErrIllegal) // must move
	reject(t, g, 0, `{"type":"move","token":4}`, ErrIllegal)
	reject(t, g, 0, `{"type":"move","token":-1}`, ErrIllegal)
	reject(t, g, 0, `{"type":"move","token":"a"}`, ErrBadAction)
	reject(t, g, 0, `{"type":"move"}`, ErrBadAction)
	g.s.Tok[0][1] = 56 // a finished token cannot move
	reject(t, g, 0, `{"type":"move","token":1}`, ErrIllegal)
}

func TestLudoSimulation(t *testing.T) {
	n := 0
	check := func(t *testing.T, gm Game) {
		g := gm.(*ludoGame)
		if n++; n%8 == 0 || g.s.Over {
			if err := g.s.validate(); err != nil {
				t.Fatal(err)
			}
		}
		at := map[int]int{} // ring square -> seat owning it
		for seat, toks := range g.s.Tok {
			for _, p := range toks {
				if p < -1 || p > 56 {
					t.Fatalf("token out of bounds %d", p)
				}
				if g.s.Out[seat] && p != -1 {
					t.Fatal("forfeited seat keeps tokens")
				}
				if sq := g.s.ring(seat, p); sq >= 0 && !ludoSafe(sq) {
					if o, ok := at[sq]; ok && o != seat {
						t.Fatalf("two seats share non-safe square %d", sq)
					}
					at[sq] = seat
				}
			}
		}
	}
	for seats := 2; seats <= 4; seats++ {
		simulate(t, "ludo", seats, 300, 30000, check, nil)
	}
}
