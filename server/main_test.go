package main

import (
	"context"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func freePort(t *testing.T) int {
	t.Helper()
	l, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer l.Close()
	return l.Addr().(*net.TCPAddr).Port
}

// The life of a server as its owner sees it: first start, invitation, backup,
// restore. The phone side checks the certificate against the pin in the invitation.
func TestServerLifecycle(t *testing.T) {
	dir := t.TempDir()
	c := defaults()
	c.Listen, c.PublicHost = fmt.Sprintf("127.0.0.1:%d", freePort(t)), "127.0.0.1"
	c.TurnPort, c.RelayPortMin, c.RelayPortMax = freePort(t), 43000, 43050
	b, _ := json.Marshal(c)
	if err := os.WriteFile(filepath.Join(dir, "config.json"), b, 0o600); err != nil {
		t.Fatal(err)
	}
	run := func() (stop func()) {
		ctx, cancel := context.WithCancel(context.Background())
		done := make(chan error, 1)
		go func() { done <- serve(ctx, dir) }()
		for end := time.Now().Add(20 * time.Second); ; time.Sleep(20 * time.Millisecond) {
			if l, err := net.Dial("tcp", c.Listen); err == nil {
				_ = l.Close()
				break
			}
			select {
			case err := <-done:
				t.Fatalf("server stopped: %v", err)
			default:
			}
			if time.Now().After(end) {
				t.Fatal("server did not start")
			}
		}
		return func() {
			cancel()
			if err := <-done; err != nil && !errors.Is(err, http.ErrServerClosed) {
				t.Fatal(err)
			}
		}
	}
	stop := run()
	st, cfg, err := open(dir)
	if err != nil {
		t.Fatal(err)
	}
	link, err := inviteLink(st, cfg, 2, 7, false)
	_ = st.Close()
	if err != nil {
		t.Fatal(err)
	}
	u, err := url.Parse(link)
	if err != nil || u.Host != "join" || u.Query().Get("h") != c.Listen || u.Query().Get("c") == "" || strings.Contains(link, "+") {
		t.Fatal(link, err)
	}
	get := func(pin string) (string, error) {
		cl := http.Client{Timeout: 5 * time.Second, Transport: &http.Transport{DisableKeepAlives: true, TLSClientConfig: &tls.Config{
			InsecureSkipVerify: true, // replaced by the pin, exactly as in the app
			VerifyPeerCertificate: func(raw [][]byte, _ [][]*x509.Certificate) error {
				leaf, err := x509.ParseCertificate(raw[0])
				if err != nil {
					return err
				}
				if h := sha256.Sum256(leaf.RawSubjectPublicKeyInfo); base64.RawURLEncoding.EncodeToString(h[:]) != pin {
					return errors.New("wrong pin")
				}
				return nil
			}}}}
		res, err := cl.Get("https://" + u.Query().Get("h") + "/v1/server")
		if err != nil {
			return "", err
		}
		defer res.Body.Close()
		b, err := io.ReadAll(res.Body)
		return string(b), err
	}
	info, err := get(u.Query().Get("p"))
	if err != nil || !strings.Contains(info, `"turn":true`) || !strings.Contains(info, `"openSignup":false`) {
		t.Fatal(info, err)
	}
	if _, err := get("another-pin"); err == nil {
		t.Fatal("a wrong pin was accepted")
	}
	if err := serve(context.Background(), dir); err == nil {
		t.Fatal("a second copy started")
	}
	file := filepath.Join(dir, "copy.db")
	if err := backup(dir, file); err != nil {
		t.Fatal(err)
	}
	if err := backup(dir, file); err == nil {
		t.Fatal("a backup was overwritten")
	}
	if err := restore(dir, file); err == nil {
		t.Fatal("restored under a running server")
	}
	stop()
	if err := os.WriteFile(filepath.Join(dir, "broken.db"), []byte("this is not a database, not at all"), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := restore(dir, filepath.Join(dir, "broken.db")); err == nil {
		t.Fatal("restored a broken file")
	}
	if err := restore(dir, file); err != nil {
		t.Fatal(err)
	}
	stop = run()
	defer stop()
	if _, err := get(u.Query().Get("p")); err != nil {
		t.Fatalf("the server has another identity after a restore: %v", err)
	}
	if err := status(dir); err != nil {
		t.Fatal(err)
	}
	for end := time.Now().Add(20 * time.Second); ; time.Sleep(20 * time.Millisecond) {
		if daily, _ := filepath.Glob(filepath.Join(dir, "backups", "relay-????-??-??.db")); len(daily) == 1 {
			break
		}
		if time.Now().After(end) {
			t.Fatal("no daily backup")
		}
	}
}

func TestConfig(t *testing.T) {
	dir := filepath.Join(t.TempDir(), "new")
	c, err := loadConfig(dir)
	if err != nil || c != defaults() {
		t.Fatal(c, err)
	}
	if again, err := loadConfig(dir); err != nil || again != c {
		t.Fatal(again, err)
	}
	for _, text := range []string{`{`, `{"listen":"8443"}`, `{"maxAttachmentMB":0}`, `{"relayPortMin":10}`, `{"publicIP":"home"}`} {
		if err := os.WriteFile(filepath.Join(dir, "config.json"), []byte(text), 0o600); err != nil {
			t.Fatal(err)
		}
		if _, err := loadConfig(dir); err == nil {
			t.Errorf("accepted %s", text)
		}
	}
	for want, c := range map[string]config{
		"chat.example.org":      {Listen: ":443", Domain: "chat.example.org"},
		"home.example.org:8443": {Listen: ":8443", PublicHost: "home.example.org"},
		"home.example.org:9000": {Listen: ":8443", PublicHost: "home.example.org:9000"},
		"tunnel.example.org":    {Listen: ":8080", PublicHost: "tunnel.example.org", BehindProxy: true},
	} {
		if got := c.host(); got != want {
			t.Errorf("%q, want %q", got, want)
		}
	}
	if got := listenAddr(config{Listen: ":8080", BehindProxy: true}); got != "127.0.0.1:8080" {
		t.Errorf("plain HTTP is offered on %s", got)
	}
}
