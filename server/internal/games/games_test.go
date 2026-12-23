package games

import (
	"bytes"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"runtime/debug"
	"strconv"
	"strings"
	"testing"
)

func TestMain(m *testing.M) {
	debug.SetGCPercent(800) // the simulations allocate a lot of short-lived JSON
	os.Exit(m.Run())
}

// ---------- test helpers ----------

// splitmix is a small deterministic RNG that can be copied by value.
type splitmix struct{ s uint64 }

func (r *splitmix) Intn(n int) int {
	r.s += 0x9e3779b97f4a7c15
	z := r.s
	z = (z ^ (z >> 30)) * 0xbf58476d1ce4e5b9
	z = (z ^ (z >> 27)) * 0x94d049bb133111eb
	z ^= z >> 31
	return int(z % uint64(n))
}

// script returns the given values (taken modulo n) in order, then zeros.
type script struct {
	v []int
	i int
}

func (r *script) Intn(n int) int {
	if r.i >= len(r.v) {
		return 0
	}
	x := r.v[r.i] % n
	r.i++
	return x
}

// dice turns die faces into the script values consumed by pick(rng,6)+1.
func dice(faces ...int) *script {
	s := &script{}
	for _, f := range faces {
		s.v = append(s.v, f-1)
	}
	return s
}

func snap(t testing.TB, g Game) []byte {
	t.Helper()
	b, err := g.Snapshot()
	if err != nil {
		t.Fatal(err)
	}
	return b
}

func apply(t testing.TB, g Game, seat int, a string) []Event {
	t.Helper()
	ev, err := g.Apply(seat, json.RawMessage(a))
	if err != nil {
		t.Fatalf("seat %d %s: unexpected error %v", seat, a, err)
	}
	return ev
}

// reject asserts that the action fails with want and leaves the state untouched.
func reject(t testing.TB, g Game, seat int, a string, want error) {
	t.Helper()
	before := snap(t, g)
	_, err := g.Apply(seat, json.RawMessage(a))
	if !errors.Is(err, want) {
		t.Fatalf("seat %d %s: got %v want %v", seat, a, err, want)
	}
	if !bytes.Equal(before, snap(t, g)) {
		t.Fatalf("seat %d %s: state changed by a rejected action", seat, a)
	}
}

func evTypes(ev []Event) string {
	var s []string
	for _, e := range ev {
		s = append(s, e.Type)
	}
	return strings.Join(s, ",")
}

func hasEvent(ev []Event, typ string) bool {
	for _, e := range ev {
		if e.Type == typ {
			return true
		}
	}
	return false
}

func viewJSON(t testing.TB, g Game, seat int) string {
	t.Helper()
	b, err := json.Marshal(g.View(seat))
	if err != nil {
		t.Fatal(err)
	}
	return string(b)
}

func viewMap(t testing.TB, g Game, seat int) map[string]any {
	t.Helper()
	var m map[string]any
	if err := json.Unmarshal([]byte(viewJSON(t, g, seat)), &m); err != nil {
		t.Fatal(err)
	}
	return m
}

type legaler interface {
	legal(seat int) []map[string]any
}

// inLegal checks that an action produced by Auto is offered in the seat's legal list.
func inLegal(t testing.TB, g Game, seat int, act json.RawMessage) {
	t.Helper()
	var a map[string]any
	if err := json.Unmarshal(act, &a); err != nil {
		t.Fatalf("auto returned bad json %s", act)
	}
	legal := g.(legaler).legal(seat)
	for _, e := range legal {
		if e["type"] != a["type"] {
			continue
		}
		ok := true
		for k, v := range a {
			switch k {
			case "type", "last", "suit":
			case "amount":
				if e["min"] != nil {
					f, _ := v.(float64)
					ok = ok && int(f) >= e["min"].(int) && int(f) <= e["max"].(int)
				}
			default:
				ok = ok && fmt.Sprint(e[k]) == fmt.Sprint(v)
			}
		}
		if ok {
			return
		}
	}
	t.Fatalf("seat %d auto action %s not in legal list %v", seat, act, legal)
}

// legalAccepted applies every legal entry on a restored copy and expects success.
func legalAccepted(t testing.TB, g Game, kind string, seat int) {
	t.Helper()
	legal := g.(legaler).legal(seat)
	b := snap(t, g)
	for _, e := range legal {
		e := e
		if e["type"] == "play" || e["type"] == "bid" {
			e = map[string]any{"type": e["type"], "card": e["card"], "min": e["min"], "suits": e["suits"]}
		}
		switch e["type"] {
		case "offer":
			continue
		case "bid":
			e["amount"] = e["min"]
		case "play":
			if s, ok := e["suits"].([]string); ok {
				e["suit"] = s[0]
			}
		}
		c, err := Restore(kind, b, &splitmix{1})
		if err != nil {
			t.Fatalf("restore: %v", err)
		}
		raw, _ := json.Marshal(e)
		if _, err := c.Apply(seat, raw); err != nil {
			t.Fatalf("legal entry %s rejected: %v", raw, err)
		}
	}
}

// ---------- hostile input ----------

func hostile(r *splitmix) json.RawMessage {
	if r.Intn(25) == 0 {
		odd := []string{``, `[]`, `null`, `"roll"`, `123`, `{"type":`, `{"type":["roll"]}`, `{"type":{"a":1}}`, `true`, `{"type":"roll"}x`, strings.Repeat("[", 5000)}
		return json.RawMessage(odd[r.Intn(len(odd))])
	}
	types := []string{"roll", "move", "play", "draw", "pass", "call", "catch", "buy", "decline", "bid", "build", "sellBuilding",
		"mortgage", "redeem", "offer", "accept", "reject", "withdraw", "payHold", "useHoldPass", "endTurn", "bankrupt", "", "ROLL", "x"}
	vals := []string{"-1", "0", "1", "2", "3", "5", "6", "9", "10", "35", "36", "99", "107", "108", "1000000", "-5", "1.5", "1e30",
		`"kaavi"`, `"x"`, "null", "true", "false", "[]", "[1,2]", "[0]", "{}", "[1,1]", `["a"]`, "[1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1,1]"}
	keys := []string{"card", "suit", "last", "seat", "token", "amount", "square", "to", "giveSquares", "giveCoins", "wantSquares", "wantCoins"}
	var sb strings.Builder
	fmt.Fprintf(&sb, `{"type":%q`, types[r.Intn(len(types))])
	for i := r.Intn(4); i > 0; i-- {
		fmt.Fprintf(&sb, `,%q:%s`, keys[r.Intn(len(keys))], vals[r.Intn(len(vals))])
	}
	sb.WriteString("}")
	return json.RawMessage(sb.String())
}

// ---------- simulation ----------

type checker func(t *testing.T, g Game)

func simulate(t *testing.T, kind string, seats, matches, maxSteps int, check checker, secrecy func(t *testing.T, g Game, ev []Event)) {
	t.Helper()
	if v, err := strconv.Atoi(os.Getenv("GAMES_SIM_MATCHES")); err == nil {
		matches = v // development override; the default is the full 300
	}
	for m := 0; m < matches; m++ {
		g, err := New(kind, seats, &splitmix{uint64(m*7919 + seats)})
		if err != nil {
			t.Fatal(err)
		}
		hr := &splitmix{uint64(m) + 99}
		steps := 0
		for g.Result() == nil {
			steps++
			if steps > maxSteps {
				t.Fatalf("%s/%d match %d: no end after %d steps", kind, seats, m, maxSteps)
			}
			seat := g.Turn()
			if seat < 0 {
				t.Fatalf("turn -1 while running")
			}
			act := g.Auto(seat)
			if act == nil {
				t.Fatalf("%s/%d match %d step %d: Auto returned nil for turn seat %d", kind, seats, m, steps, seat)
			}
			if steps%5 == 0 {
				inLegal(t, g, seat, act)
			}
			if steps%131 == 0 {
				legalAccepted(t, g, kind, seat)
			}
			if steps%61 == 0 { // hostile attempts must leave the state untouched
				before := snap(t, g)
				for i := 0; i < 5; i++ {
					h := hostile(hr)
					hs := hr.Intn(seats+3) - 2
					if _, err := g.Apply(hs, h); err != nil && !bytes.Equal(before, snap(t, g)) {
						t.Fatalf("hostile %s by %d changed state on error %v", h, hs, err)
					} else if err == nil {
						before = snap(t, g)
					}
				}
				if g.Result() != nil {
					break
				}
				seat = g.Turn()
				act = g.Auto(seat)
			}
			ev, err := g.Apply(seat, act)
			if err != nil {
				t.Fatalf("%s/%d match %d step %d: Auto %s by %d rejected: %v", kind, seats, m, steps, act, seat, err)
			}
			check(t, g)
			if secrecy != nil && steps%31 == 0 {
				secrecy(t, g, ev)
			}
		}
		check(t, g)
		r := g.Result()
		if r.Winner < 0 || r.Winner >= seats || len(r.Ranks) == 0 || r.Ranks[0] != r.Winner {
			t.Fatalf("%s/%d match %d: bad result %+v", kind, seats, m, r)
		}
		if g.Turn() != -1 {
			t.Fatalf("turn must be -1 after the end")
		}
		if _, err := g.Apply(0, json.RawMessage(`{"type":"roll"}`)); !errors.Is(err, ErrOver) {
			t.Fatalf("apply after end: %v", err)
		}
	}
}

// midGame plays n Auto steps.
func midGame(t testing.TB, kind string, seats, n int, seed uint64) Game {
	g, err := New(kind, seats, &splitmix{seed})
	if err != nil {
		t.Fatal(err)
	}
	for i := 0; i < n && g.Result() == nil; i++ {
		seat := g.Turn()
		if _, err := g.Apply(seat, g.Auto(seat)); err != nil {
			t.Fatal(err)
		}
	}
	return g
}

// ---------- common tests ----------

func TestNewAndKinds(t *testing.T) {
	for _, k := range Kinds {
		for s := k.MinSeats; s <= k.MaxSeats; s++ {
			g, err := New(k.ID, s, &splitmix{1})
			if err != nil || g.Turn() != 0 || g.Result() != nil {
				t.Fatalf("%s/%d: %v", k.ID, s, err)
			}
			if _, err := New(k.ID, k.MaxSeats+1, &splitmix{1}); err == nil {
				t.Fatal("too many seats accepted")
			}
			for seat := -1; seat < s; seat++ {
				m := viewMap(t, g, seat)
				for _, key := range []string{"kind", "turn", "phase", "seat", "players", "legal", "result"} {
					if _, ok := m[key]; !ok {
						t.Fatalf("%s view missing %q", k.ID, key)
					}
				}
				if m["kind"] != k.ID || int(m["seat"].(float64)) != seat {
					t.Fatalf("%s view header wrong", k.ID)
				}
				for _, p := range m["players"].([]any) {
					if _, ok := p.(map[string]any)["out"]; !ok {
						t.Fatalf("%s player without out", k.ID)
					}
				}
			}
		}
	}
	if _, err := New("chess", 2, nil); err == nil {
		t.Fatal("unknown kind accepted")
	}
	if _, err := Restore("chess", nil, nil); err == nil {
		t.Fatal("unknown kind restored")
	}
}

// TestSnapshotRestore: a restored game is indistinguishable, also after more play.
func TestSnapshotRestore(t *testing.T) {
	for _, k := range Kinds {
		for _, seats := range []int{k.MinSeats, k.MaxSeats} {
			for _, n := range []int{0, 1, 37, 150} {
				g := midGame(t, k.ID, seats, n, uint64(n+seats))
				b := snap(t, g)
				r, err := Restore(k.ID, b, &splitmix{5})
				if err != nil {
					t.Fatalf("%s restore: %v", k.ID, err)
				}
				if !bytes.Equal(b, snap(t, r)) {
					t.Fatalf("%s: snapshot differs after restore", k.ID)
				}
				for s := -1; s < seats; s++ {
					if viewJSON(t, g, s) != viewJSON(t, r, s) {
						t.Fatalf("%s: view differs for seat %d", k.ID, s)
					}
				}
				// continue both with identical dice
				ra, rb := &splitmix{777}, &splitmix{777}
				setRNG(g, ra)
				setRNG(r, rb)
				for i := 0; i < 60 && g.Result() == nil; i++ {
					seat := g.Turn()
					a, c := g.Auto(seat), r.Auto(seat)
					if string(a) != string(c) {
						t.Fatalf("%s: auto differs %s vs %s", k.ID, a, c)
					}
					e1, err1 := g.Apply(seat, a)
					e2, err2 := r.Apply(seat, c)
					if err1 != nil || err2 != nil {
						t.Fatalf("%s: %v %v", k.ID, err1, err2)
					}
					j1, _ := json.Marshal(e1)
					j2, _ := json.Marshal(e2)
					if string(j1) != string(j2) || !bytes.Equal(snap(t, g), snap(t, r)) {
						t.Fatalf("%s: diverged after restore", k.ID)
					}
				}
			}
		}
	}
}

func setRNG(g Game, r RNG) {
	switch x := g.(type) {
	case *ludoGame:
		x.rng = r
	case *vGame:
		x.rng = r
	case *sGame:
		x.rng = r
	}
}

// TestRestoreHostile: corrupted snapshots are rejected or yield a game that cannot panic.
func TestRestoreHostile(t *testing.T) {
	for _, k := range Kinds {
		g := midGame(t, k.ID, k.MaxSeats, 80, 3)
		b := snap(t, g)
		r := &splitmix{42}
		accepted, rejected := 0, 0
		for i := 0; i < 1500; i++ {
			c := append([]byte(nil), b...)
			for j := r.Intn(3) + 1; j > 0; j-- {
				p := r.Intn(len(c))
				switch r.Intn(3) {
				case 0:
					c[p] = byte('0' + r.Intn(10))
				case 1:
					c[p] = '-'
				default:
					c = append(c[:p], c[min(len(c), p+1+r.Intn(4)):]...)
				}
			}
			x, err := Restore(k.ID, c, &splitmix{1})
			if err != nil {
				rejected++
				continue
			}
			accepted++
			for s := -1; s < k.MaxSeats; s++ {
				viewJSON(t, x, s)
			}
			for j := 0; j < 20 && x.Result() == nil; j++ {
				x.Apply(x.Turn(), x.Auto(x.Turn()))
				x.Apply(r.Intn(8)-1, hostile(r))
			}
			x.Forfeit(r.Intn(8) - 1)
		}
		if rejected == 0 {
			t.Fatalf("%s: validation never rejected a corrupt snapshot", k.ID)
		}
		t.Logf("%s: %d corrupt snapshots accepted (harmless), %d rejected", k.ID, accepted, rejected)
	}
	for _, bad := range []string{``, `null`, `[]`, `{}`, `{"seats":99}`, `"x"`} {
		for _, k := range Kinds {
			if _, err := Restore(k.ID, []byte(bad), nil); err == nil {
				t.Fatalf("%s accepted %q", k.ID, bad)
			}
		}
	}
}

// TestForfeitAnywhere: forfeiting any seat at any point never breaks the game.
func TestForfeitAnywhere(t *testing.T) {
	for _, k := range Kinds {
		for seats := k.MinSeats; seats <= k.MaxSeats; seats++ {
			for n := 0; n < 120; n += 7 {
				for who := 0; who < seats; who++ {
					g := midGame(t, k.ID, seats, n, uint64(n*31+who))
					if g.Result() != nil {
						continue
					}
					g.Forfeit(who)
					for i := 0; i < 400 && g.Result() == nil; i++ {
						seat := g.Turn()
						if seat == who {
							t.Fatalf("%s: turn still with forfeited seat", k.ID)
						}
						a := g.Auto(seat)
						if a == nil {
							t.Fatalf("%s: no auto after forfeit", k.ID)
						}
						if _, err := g.Apply(seat, a); err != nil {
							t.Fatalf("%s: %v after forfeit", k.ID, err)
						}
					}
					if _, err := Restore(k.ID, snap(t, g), nil); err != nil {
						t.Fatalf("%s: snapshot after forfeit invalid: %v", k.ID, err)
					}
				}
			}
		}
	}
}

func TestOnlyOneLeft(t *testing.T) {
	for _, k := range Kinds {
		g, _ := New(k.ID, 2, &splitmix{1})
		g.Forfeit(0)
		r := g.Result()
		if r == nil || r.Winner != 1 || len(r.Ranks) != 2 || r.Ranks[1] != 0 {
			t.Fatalf("%s: result after forfeit %+v", k.ID, r)
		}
		if g.Forfeit(1) != nil {
			t.Fatalf("%s: forfeit after end must be a no-op", k.ID)
		}
	}
}

// TestHostileMidGame: random hostile JSON from every seat; errors never change state.
func TestHostileMidGame(t *testing.T) {
	for _, k := range Kinds {
		for _, seats := range []int{k.MinSeats, k.MaxSeats} {
			g := midGame(t, k.ID, seats, 40, uint64(seats))
			r := &splitmix{uint64(seats) * 31}
			for i := 0; i < 6000 && g.Result() == nil; i++ {
				before := snap(t, g)
				seat := r.Intn(seats+3) - 2
				_, err := g.Apply(seat, hostile(r))
				if err != nil && !bytes.Equal(before, snap(t, g)) {
					t.Fatalf("%s: state changed on error %v", k.ID, err)
				}
				if i%9 == 0 && g.Result() == nil {
					s := g.Turn()
					g.Apply(s, g.Auto(s))
				}
			}
		}
	}
}
