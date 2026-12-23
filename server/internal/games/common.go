package games

import (
	"encoding/json"
	"fmt"
	"math/rand/v2"
)

// fallbackRNG is used only when a caller passes a nil RNG.
type fallbackRNG struct{}

func (fallbackRNG) Intn(n int) int { return rand.IntN(n) }

func rngOrDefault(r RNG) RNG {
	if r == nil {
		return fallbackRNG{}
	}
	return r
}

// pick returns a number in [0,n) from rng, clamping a misbehaving source.
func pick(r RNG, n int) int {
	if n <= 1 {
		return 0
	}
	v := r.Intn(n)
	if v < 0 || v >= n {
		v = ((v % n) + n) % n
	}
	return v
}

// shuffle is a Fisher-Yates shuffle driven by rng.
func shuffle(a []int, r RNG) {
	for i := len(a) - 1; i > 0; i-- {
		j := pick(r, i+1)
		a[i], a[j] = a[j], a[i]
	}
}

// parseAction decodes a client action; anything that is not a JSON object of the
// right shape is ErrBadAction.
func parseAction(raw json.RawMessage, v any) error {
	if len(raw) == 0 || len(raw) > 1<<16 || json.Unmarshal(raw, v) != nil {
		return ErrBadAction
	}
	return nil
}

func rawf(format string, a ...any) json.RawMessage {
	return json.RawMessage(fmt.Sprintf(format, a...))
}

func rawJSON(v any) json.RawMessage {
	b, _ := json.Marshal(v)
	return b
}

// entry builds one `legal` list item: {"type":t, k:v, ...}.
func entry(t string, kv ...any) map[string]any {
	m := map[string]any{"type": t}
	for i := 0; i+1 < len(kv); i += 2 {
		m[kv[i].(string)] = kv[i+1]
	}
	return m
}

func containsInt(a []int, v int) bool {
	for _, x := range a {
		if x == v {
			return true
		}
	}
	return false
}

func removeInt(a []int, v int) []int {
	for i, x := range a {
		if x == v {
			return append(a[:i:i], a[i+1:]...)
		}
	}
	return a
}

func copyInts(a []int) []int { return append([]int(nil), a...) }
