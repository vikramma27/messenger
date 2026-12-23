package api

import (
	"io"
	"net/http"
	"sync"
	"time"

	"relay/internal/store"
)

// A pairing box lets a signed-in phone hand its account to a new phone. It
// lives in memory for a few minutes and holds two sealed notes: one from the
// new phone (its public key) and one from the old phone (the account, sealed
// for that key). The relay can read neither.

const (
	pairLife = 5 * time.Minute
	pairMax  = 64 << 10
	pairWait = 25 * time.Second
)

type pairBox struct {
	made  time.Time
	notes map[string][]byte
	news  chan struct{} // closed and replaced at every change
}

type pairs struct {
	mu sync.Mutex
	m  map[string]*pairBox
}

func (p *pairs) sweep() {
	for id, b := range p.m {
		if time.Since(b.made) > pairLife {
			delete(p.m, id)
		}
	}
}

func (s *Server) createPair(r *request) error {
	s.pairs.mu.Lock()
	defer s.pairs.mu.Unlock()
	s.pairs.sweep()
	id := store.RandomID(24)
	s.pairs.m[id] = &pairBox{made: time.Now(), notes: map[string][]byte{}, news: make(chan struct{})}
	return r.reply(map[string]any{"id": id, "seconds": int(pairLife.Seconds())})
}

func pairSlot(r *request) (string, error) {
	slot := r.PathValue("slot")
	if slot != "new" && slot != "old" {
		return "", store.ErrNotFound
	}
	return slot, nil
}

func (s *Server) putPair(r *request) error {
	slot, err := pairSlot(r)
	if err != nil {
		return err
	}
	body, err := io.ReadAll(http.MaxBytesReader(r.w, r.Body, pairMax))
	if err != nil || len(body) == 0 {
		return bad("note")
	}
	s.pairs.mu.Lock()
	defer s.pairs.mu.Unlock()
	s.pairs.sweep()
	b := s.pairs.m[r.PathValue("id")]
	if b == nil {
		return store.ErrNotFound
	}
	if b.notes[slot] != nil {
		return conflict("already_used") // a second phone cannot replace the first one
	}
	b.notes[slot] = body
	close(b.news)
	b.news = make(chan struct{})
	return r.reply(struct{}{})
}

// getPair waits a while for the note, so phones need not ask in a loop.
func (s *Server) getPair(r *request) error {
	slot, err := pairSlot(r)
	if err != nil {
		return err
	}
	timeout := time.After(pairWait)
	for {
		s.pairs.mu.Lock()
		s.pairs.sweep()
		b := s.pairs.m[r.PathValue("id")]
		if b == nil {
			s.pairs.mu.Unlock()
			return store.ErrNotFound
		}
		note, news := b.notes[slot], b.news
		s.pairs.mu.Unlock()
		if note != nil {
			r.w.Header().Set("Content-Type", "application/octet-stream")
			_, err := r.w.Write(note)
			return err
		}
		select {
		case <-news:
		case <-timeout:
			r.w.WriteHeader(http.StatusNoContent)
			return nil
		case <-r.Context().Done():
			return nil
		}
	}
}
