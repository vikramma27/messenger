package api

import (
	"errors"
	"io"
	"log/slog"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"sync"
	"time"

	"relay/internal/store"
)

// Blobs are encrypted attachments. Uploads and downloads both resume: an
// upload continues from the offset the server reports, a download uses Range.

var blobLocks sync.Map // id -> *sync.Mutex: one writer per blob

func (s *Server) blobPath(id string) string {
	return filepath.Join(s.cfg.BlobDir, id[:2], id)
}

func (s *Server) unlinkBlob(id string) {
	if err := os.Remove(s.blobPath(id)); err != nil && !errors.Is(err, os.ErrNotExist) {
		slog.Error("remove blob", "err", err)
	}
	blobLocks.Delete(id)
}

func (s *Server) createBlob(r *request) error {
	var q struct {
		Size int64 `json:"size"`
	}
	if err := r.read(&q, 1<<10); err != nil {
		return err
	}
	if q.Size < 1 {
		return bad("size")
	}
	if q.Size > s.cfg.MaxBlob {
		return fail{status: http.StatusRequestEntityTooLarge, code: "too_large"}
	}
	id, err := s.st.CreateBlob(r.account, q.Size, s.cfg.DailyBlobs)
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(s.blobPath(id)), 0o700); err != nil {
		return err
	}
	return r.reply(map[string]string{"id": id})
}

// own loads a blob that the caller uploaded. Strangers get "not found".
func (s *Server) own(r *request) (store.Blob, error) {
	b, err := s.st.Blob(r.PathValue("id"))
	if err == nil && b.Owner != r.account {
		err = store.ErrNotFound
	}
	return b, err
}

func setOffsets(w http.ResponseWriter, b store.Blob) {
	w.Header().Set("Upload-Offset", strconv.FormatInt(b.Received, 10))
	w.Header().Set("Upload-Length", strconv.FormatInt(b.Size, 10))
}

func (s *Server) blobOffset(r *request) error {
	b, err := s.own(r)
	if err != nil {
		return err
	}
	setOffsets(r.w, b)
	return nil
}

func (s *Server) appendBlob(r *request) error {
	l, _ := blobLocks.LoadOrStore(r.PathValue("id"), &sync.Mutex{})
	mu := l.(*sync.Mutex)
	if !mu.TryLock() {
		return fail{status: http.StatusConflict, code: "upload_busy"}
	}
	defer mu.Unlock()
	b, err := s.own(r)
	if err != nil {
		blobLocks.Delete(r.PathValue("id"))
		return err
	}
	off, err := strconv.ParseInt(r.Header.Get("Upload-Offset"), 10, 64)
	if err != nil || off != b.Received {
		setOffsets(r.w, b)
		return fail{status: http.StatusConflict, code: "wrong_offset"}
	}
	f, err := os.OpenFile(s.blobPath(b.ID), os.O_CREATE|os.O_WRONLY, 0o600)
	if err != nil {
		return err
	}
	defer f.Close()
	if err := f.Truncate(off); err != nil { // drop bytes that were written but never confirmed
		return err
	}
	if _, err := f.Seek(off, io.SeekStart); err != nil {
		return err
	}
	_ = http.NewResponseController(r.w).SetReadDeadline(time.Now().Add(10 * time.Minute))
	n, copyErr := io.Copy(f, io.LimitReader(r.Body, b.Size-off))
	if err := f.Sync(); err != nil {
		return err
	}
	b.Received = off + n
	if err := s.st.SetBlobReceived(b.ID, b.Received); err != nil {
		return err
	}
	setOffsets(r.w, b)
	if copyErr != nil {
		return bad("upload_interrupted") // what arrived is kept, the client continues from the offset
	}
	return r.reply(map[string]any{"received": b.Received, "complete": b.Received == b.Size})
}

func (s *Server) getBlob(r *request) error {
	b, err := s.st.Blob(r.PathValue("id")) // the id is an unguessable capability, handed over inside an encrypted message
	if err != nil {
		return err
	}
	if b.Received < b.Size {
		return fail{status: http.StatusNotFound, code: "incomplete"}
	}
	f, err := os.Open(s.blobPath(b.ID))
	if errors.Is(err, os.ErrNotExist) {
		return store.ErrNotFound
	} else if err != nil {
		return err
	}
	defer f.Close()
	r.w.Header().Set("Content-Type", "application/octet-stream")
	_ = http.NewResponseController(r.w).SetWriteDeadline(time.Now().Add(30 * time.Minute))
	http.ServeContent(r.w, r.Request, "", time.Time{}, f)
	return nil
}

func (s *Server) dropBlob(r *request) error {
	b, err := s.own(r)
	if err != nil {
		return err
	}
	if err := s.st.DeleteBlob(b.ID); err != nil {
		return err
	}
	s.unlinkBlob(b.ID)
	return r.reply(struct{}{})
}
