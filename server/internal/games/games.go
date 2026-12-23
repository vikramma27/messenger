// Package games holds the authoritative rules engines. The server is the only
// place where a game state changes: clients send intentions, receive a view.
package games

import (
	"encoding/json"
	"errors"
	"fmt"
)

// RNG is the only source of chance. Production uses crypto/rand; tests use a script.
type RNG interface {
	// Intn returns a uniform number in [0, n).
	Intn(n int) int
}

// Event describes one thing that happened, in order, so clients can animate it.
// Data must never contain information hidden from any seat (events go to everybody).
type Event struct {
	Type string `json:"type"`
	Seat int    `json:"seat"`
	Data any    `json:"data,omitempty"`
}

// Result is set once a game is over.
type Result struct {
	Winner int   `json:"winner"`           // seat
	Ranks  []int `json:"ranks"`            // seats, best first
	Scores []int `json:"scores,omitempty"` // by seat
}

// Game is one running match. It is not safe for concurrent use; the room locks it.
type Game interface {
	// Apply validates and performs an action. On error the state is unchanged.
	Apply(seat int, action json.RawMessage) ([]Event, error)
	// View is what this seat may see. Seat -1 is a spectator. Never leaks hidden information.
	View(seat int) any
	// Turn is the seat that must act now, or -1 when the game is over.
	Turn() int
	// Auto picks a sensible legal action for the seat (computer players and timeouts).
	Auto(seat int) json.RawMessage
	// Forfeit removes a seat that left for good. The game continues or ends.
	Forfeit(seat int) []Event
	// Result is nil while the game is running.
	Result() *Result
	// Snapshot serialises the full state; Restore(kind, snapshot) resumes it exactly.
	Snapshot() ([]byte, error)
}

// Kind describes a game for the lobby.
type Kind struct {
	ID       string `json:"id"`
	MinSeats int    `json:"minSeats"`
	MaxSeats int    `json:"maxSeats"`
}

// Kinds lists what this server can host.
var Kinds = []Kind{{"ludo", 2, 4}, {"vannam", 2, 6}, {"santhai", 2, 6}}

// Errors shared by all engines. Clients show a localised text by code.
var (
	ErrNotYourTurn = errors.New("not_your_turn")
	ErrIllegal     = errors.New("illegal_action")
	ErrOver        = errors.New("game_over")
	ErrBadAction   = errors.New("bad_action")
)

// New starts a match.
func New(kind string, seats int, rng RNG) (Game, error) {
	for _, k := range Kinds {
		if k.ID == kind && (seats < k.MinSeats || seats > k.MaxSeats) {
			return nil, fmt.Errorf("%s needs %d to %d players", kind, k.MinSeats, k.MaxSeats)
		}
	}
	switch kind {
	case "ludo":
		return newLudo(seats, rng), nil
	case "vannam":
		return newVannam(seats, rng), nil
	case "santhai":
		return newSanthai(seats, rng), nil
	}
	return nil, fmt.Errorf("unknown game %q", kind)
}

// Restore resumes a match from Snapshot.
func Restore(kind string, snapshot []byte, rng RNG) (Game, error) {
	switch kind {
	case "ludo":
		return restoreLudo(snapshot, rng)
	case "vannam":
		return restoreVannam(snapshot, rng)
	case "santhai":
		return restoreSanthai(snapshot, rng)
	}
	return nil, fmt.Errorf("unknown game %q", kind)
}
