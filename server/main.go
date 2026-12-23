// The relay: one program that stores encrypted messages until they are
// fetched, connects calls and referees games. Run it without arguments.
package main

import (
	"context"
	"crypto/tls"
	_ "embed"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"log/slog"
	"net"
	"net/http"
	"net/url"
	"os"
	"os/signal"
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"

	"golang.org/x/crypto/acme/autocert"
	"rsc.io/qr"

	"relay/internal/api"
	"relay/internal/netx"
	"relay/internal/store"
)

// Written by scripts/licences.py.
//
//go:embed licences.txt
var licences string

// Set by the build: -ldflags "-X main.version=1.0.0 -X main.product=Name".
var (
	version = "dev"
	product = "Private relay"
)

// config is data/config.json. It is created with working defaults.
type config struct {
	Name            string `json:"name"`            // shown to people who join
	Listen          string `json:"listen"`          // address and port of the server
	Domain          string `json:"domain"`          // set it to get a public certificate automatically (needs port 443)
	PublicHost      string `json:"publicHost"`      // host or host:port written into invitations, empty = detect
	OpenSignup      bool   `json:"openSignup"`      // true: anyone who can reach the server may join
	BehindProxy     bool   `json:"behindProxy"`     // true: plain HTTP on this computer only, a tunnel or proxy adds TLS
	MaxAttachmentMB int64  `json:"maxAttachmentMB"` // size of one file
	AttachmentDays  int    `json:"attachmentDays"`  // how long the server keeps encrypted files
	TurnPort        int    `json:"turnPort"`        // call relay, 0 = off
	RelayPortMin    int    `json:"relayPortMin"`
	RelayPortMax    int    `json:"relayPortMax"`
	PublicIP        string `json:"publicIP"` // for the call relay, empty = detect
}

func defaults() config {
	return config{Name: product, Listen: ":8443", MaxAttachmentMB: 100, AttachmentDays: 30, TurnPort: 3478, RelayPortMin: 49160, RelayPortMax: 49259}
}

func loadConfig(dir string) (config, error) {
	c, path := defaults(), filepath.Join(dir, "config.json")
	b, err := os.ReadFile(path)
	if errors.Is(err, os.ErrNotExist) {
		if err := os.MkdirAll(dir, 0o700); err != nil {
			return c, err
		}
		b, _ = json.MarshalIndent(c, "", "  ")
		return c, os.WriteFile(path, append(b, '\n'), 0o600)
	} else if err != nil {
		return c, err
	}
	if err := json.Unmarshal(b, &c); err != nil {
		return c, fmt.Errorf("%s is not valid JSON: %w", path, err)
	}
	return c, c.check()
}

func (c config) check() error {
	if _, _, err := net.SplitHostPort(c.Listen); err != nil {
		return fmt.Errorf("config: listen %q must look like :8443", c.Listen)
	}
	if c.MaxAttachmentMB < 1 || c.AttachmentDays < 1 {
		return errors.New("config: maxAttachmentMB and attachmentDays must be at least 1")
	}
	if c.TurnPort != 0 && (c.RelayPortMin < 1024 || c.RelayPortMax > 65535 || c.RelayPortMax < c.RelayPortMin) {
		return errors.New("config: relayPortMin and relayPortMax must be a range between 1024 and 65535")
	}
	if c.PublicIP != "" && net.ParseIP(c.PublicIP) == nil {
		return fmt.Errorf("config: publicIP %q is not an address", c.PublicIP)
	}
	return nil
}

// host is what phones connect to.
func (c config) host() string {
	_, port, _ := net.SplitHostPort(c.Listen)
	switch {
	case c.PublicHost != "":
		if _, _, err := net.SplitHostPort(c.PublicHost); err == nil || c.Domain != "" || c.BehindProxy {
			return c.PublicHost
		}
		return net.JoinHostPort(c.PublicHost, port)
	case c.Domain != "":
		return c.Domain
	}
	return net.JoinHostPort(netx.LocalIP().String(), port)
}

func usage() {
	fmt.Fprintf(os.Stderr, `%s server %s

  relay                       start (creates everything it needs on first use)
  relay invite [-uses 1] [-days 7] [-admin]
                              make an invitation link and QR code
  relay status                accounts, waiting messages, storage
  relay backup [file]         copy the database while the server runs
  relay restore <file>        put a backup back (stop the server first)
  relay version
  relay licences              the open-source parts of this program

  -data <folder>              where everything is stored (default: relay-data)
`, product, version)
}

func main() {
	slog.SetDefault(slog.New(slog.NewTextHandler(os.Stderr, nil)))
	args := os.Args[1:]
	cmd := "serve"
	if len(args) > 0 && !strings.HasPrefix(args[0], "-") {
		cmd, args = args[0], args[1:]
	}
	fs := flag.NewFlagSet(cmd, flag.ExitOnError)
	fs.Usage = usage
	dir := fs.String("data", env("RELAY_DATA", "relay-data"), "")
	uses := fs.Int("uses", 1, "")
	days := fs.Int("days", 7, "")
	admin := fs.Bool("admin", false, "")
	_ = fs.Parse(args)
	var err error
	switch cmd {
	case "serve":
		ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
		err = serve(ctx, *dir)
		stop()
	case "invite":
		err = invite(*dir, *uses, *days, *admin)
	case "status":
		err = status(*dir)
	case "backup":
		err = backup(*dir, fs.Arg(0))
	case "restore":
		err = restore(*dir, fs.Arg(0))
	case "licences":
		fmt.Println(licences)
	case "version":
		fmt.Println(product, version)
	default:
		usage()
		os.Exit(2)
	}
	if err != nil {
		fmt.Fprintln(os.Stderr, "error:", err)
		os.Exit(1)
	}
}

func env(k, def string) string {
	if v := os.Getenv(k); v != "" {
		return v
	}
	return def
}

func dbPath(dir string) string { return filepath.Join(dir, "relay.db") }

func serve(ctx context.Context, dir string) error {
	cfg, err := loadConfig(dir)
	if err != nil {
		return err
	}
	st, err := store.Open(dbPath(dir))
	if err != nil {
		return err
	}
	defer st.Close()
	// The first bind fails early when another copy is already running.
	ln, err := net.Listen("tcp", listenAddr(cfg))
	if err != nil {
		return fmt.Errorf("cannot listen on %s (is the server already running?): %w", cfg.Listen, err)
	}
	defer ln.Close()

	ac := api.Config{Name: cfg.Name, Version: version, OpenSignup: cfg.OpenSignup, MaxBlob: cfg.MaxAttachmentMB << 20, DailyBlobs: 20 * cfg.MaxAttachmentMB << 20,
		BlobLife: time.Duration(cfg.AttachmentDays) * 24 * time.Hour, BlobDir: filepath.Join(dir, "blobs"), TrustProxy: cfg.BehindProxy}
	if cfg.TurnPort != 0 {
		h, _, err := net.SplitHostPort(cfg.host())
		if err != nil {
			h = cfg.host()
		}
		creds, stop, err := netx.StartTURN(st, netx.TurnConfig{Host: h, PublicIP: publicIP(cfg), Port: cfg.TurnPort, MinPort: cfg.RelayPortMin, MaxPort: cfg.RelayPortMax})
		if err != nil {
			slog.Warn("calls will only connect directly", "err", err)
		} else {
			defer stop()
			ac.TURN = creds
		}
	}
	srv, err := api.New(ac, st)
	if err != nil {
		return err
	}
	defer srv.Close()

	hs := &http.Server{Handler: srv, ReadHeaderTimeout: 10 * time.Second, ReadTimeout: 60 * time.Second, IdleTimeout: 2 * time.Minute, MaxHeaderBytes: 16 << 10}
	hs.TLSConfig = &tls.Config{MinVersion: tls.VersionTLS12}
	switch {
	case cfg.BehindProxy:
	case cfg.Domain != "":
		m := &autocert.Manager{Prompt: autocert.AcceptTOS, HostPolicy: autocert.HostWhitelist(cfg.Domain), Cache: autocert.DirCache(filepath.Join(dir, "certificates"))}
		hs.TLSConfig = m.TLSConfig()
		hs.TLSConfig.MinVersion = tls.VersionTLS12
	default:
		c, _, err := netx.Identity(st)
		if err != nil {
			return err
		}
		hs.TLSConfig.Certificates = []tls.Certificate{c}
	}

	if s, err := st.Stats(); err == nil && s.Accounts == 0 {
		fmt.Println("\nNobody has joined yet. This invitation makes the first person the administrator:")
		if err := printInvite(st, cfg, 1, 7, true); err != nil {
			return err
		}
	}
	ctx, stop := context.WithCancel(ctx)
	var tasks sync.WaitGroup
	defer func() { stop(); tasks.Wait() }() // nothing may use the database after it is closed
	tasks.Go(func() { srv.Run(ctx) })
	tasks.Go(func() { nightly(ctx, st, dir) })
	done := make(chan error, 1)
	go func() {
		if cfg.BehindProxy {
			done <- hs.Serve(ln)
		} else {
			done <- hs.ServeTLS(ln, "", "")
		}
	}()
	slog.Info("running", "version", version, "listen", ln.Addr().String(), "phones connect to", cfg.host(), "call relay", ac.TURN != nil)
	select {
	case err := <-done:
		return err
	case <-ctx.Done():
	}
	slog.Info("stopping")
	srv.Close()
	sc, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	return hs.Shutdown(sc)
}

func listenAddr(c config) string {
	h, p, _ := net.SplitHostPort(c.Listen)
	if c.BehindProxy && h == "" {
		h = env("RELAY_PROXY_BIND", "127.0.0.1") // never offer plain HTTP to the network by accident
	}
	return net.JoinHostPort(h, p)
}

func publicIP(c config) net.IP {
	if ip := net.ParseIP(c.PublicIP); ip != nil {
		return ip
	}
	if c.Domain != "" {
		if ips, err := net.LookupIP(c.Domain); err == nil {
			for _, ip := range ips {
				if ip.To4() != nil {
					return ip
				}
			}
		}
	}
	return netx.LocalIP()
}

const keepBackups = 7

// nightly copies the database once a day and keeps the last week.
func nightly(ctx context.Context, st *store.Store, dir string) {
	folder := filepath.Join(dir, "backups")
	for {
		path := filepath.Join(folder, "relay-"+time.Now().Format("2006-01-02")+".db")
		if _, err := os.Stat(path); errors.Is(err, os.ErrNotExist) {
			if err := st.Backup(ctx, path); err != nil && ctx.Err() == nil {
				slog.Error("backup", "err", err)
			}
			old, _ := filepath.Glob(filepath.Join(folder, "relay-????-??-??.db"))
			slices.Sort(old)
			for len(old) > keepBackups {
				_ = os.Remove(old[0])
				old = old[1:]
			}
		}
		select {
		case <-ctx.Done():
			return
		case <-time.After(time.Hour):
		}
	}
}

func open(dir string) (*store.Store, config, error) {
	if _, err := os.Stat(dbPath(dir)); err != nil {
		return nil, config{}, fmt.Errorf("no server data in %q (start the server once, or use -data)", dir)
	}
	cfg, err := loadConfig(dir)
	if err != nil {
		return nil, cfg, err
	}
	st, err := store.Open(dbPath(dir))
	return st, cfg, err
}

func invite(dir string, uses, days int, admin bool) error {
	if uses < 1 || days < 1 || days > 365 {
		return errors.New("-uses must be at least 1 and -days between 1 and 365")
	}
	st, cfg, err := open(dir)
	if err != nil {
		return err
	}
	defer st.Close()
	return printInvite(st, cfg, uses, days, admin)
}

// inviteLink creates an invitation. It carries everything a phone needs to
// find this server and to be sure that it is the right one.
func inviteLink(st *store.Store, cfg config, uses, days int, admin bool) (string, error) {
	code, err := st.CreateInvite("", uses, admin, time.Duration(days)*24*time.Hour)
	if err != nil {
		return "", err
	}
	q := url.Values{"h": {cfg.host()}, "c": {code}, "n": {cfg.Name}}
	if cfg.Domain == "" && !cfg.BehindProxy {
		_, pin, err := netx.Identity(st)
		if err != nil {
			return "", err
		}
		q.Set("p", pin)
	}
	return api.Scheme + "://join?" + strings.ReplaceAll(q.Encode(), "+", "%20"), nil
}

func printInvite(st *store.Store, cfg config, uses, days int, admin bool) error {
	link, err := inviteLink(st, cfg, uses, days, admin)
	if err != nil {
		return err
	}
	code, err := qr.Encode(link, qr.L)
	if err != nil {
		return err
	}
	fmt.Println()
	printQR(code)
	fmt.Printf("\nScan it in the app, or open this link on the phone (valid for %s, %s):\n\n%s\n\n", plural(days, "day"), plural(uses, "use"), link)
	return nil
}

func plural(n int, w string) string {
	if n == 1 {
		return "1 " + w
	}
	return strconv.Itoa(n) + " " + w + "s"
}

// printQR draws two modules per character cell, dark on light.
func printQR(c *qr.Code) {
	const quiet = 2
	for y := -quiet; y < c.Size+quiet; y += 2 {
		var b strings.Builder
		b.WriteString("  ")
		for x := -quiet; x < c.Size+quiet; x++ {
			b.WriteString([]string{"█", "▄", "▀", " "}[btoi(c.Black(x, y))+2*btoi(c.Black(x, y+1))])
		}
		fmt.Println(b.String())
	}
}

func btoi(b bool) int {
	if b {
		return 1
	}
	return 0
}

func status(dir string) error {
	st, cfg, err := open(dir)
	if err != nil {
		return err
	}
	defer st.Close()
	s, err := st.Stats()
	if err != nil {
		return err
	}
	fmt.Printf("%s %s\nphones connect to  %s\naccounts           %d (%d devices)\nwaiting messages   %d\nencrypted files    %d (%.1f MB)\n",
		cfg.Name, version, cfg.host(), s.Accounts, s.Devices, s.Queued, s.Blobs, float64(s.BlobBytes)/1e6)
	return nil
}

func backup(dir, path string) error {
	st, _, err := open(dir)
	if err != nil {
		return err
	}
	defer st.Close()
	if path == "" {
		path = filepath.Join(dir, "backups", "manual-"+time.Now().Format("2006-01-02-150405")+".db")
	}
	if _, err := os.Stat(path); err == nil {
		return fmt.Errorf("%s already exists", path)
	}
	if err := st.Backup(context.Background(), path); err != nil {
		return err
	}
	fmt.Println("saved", path)
	return nil
}

func restore(dir, path string) error {
	if path == "" {
		return errors.New("which backup? relay restore <file>")
	}
	cfg, err := loadConfig(dir)
	if err != nil {
		return err
	}
	ln, err := net.Listen("tcp", listenAddr(cfg))
	if err != nil {
		return errors.New("the server is running: stop it first")
	}
	defer ln.Close()
	b, err := os.ReadFile(path)
	if err != nil {
		return err
	}
	tmp := dbPath(dir) + ".restore"
	if err := os.WriteFile(tmp, b, 0o600); err != nil {
		return err
	}
	st, err := store.Open(tmp) // proves the file is readable and migrates it
	if err != nil {
		_ = os.Remove(tmp)
		return err
	}
	if err := st.Close(); err != nil {
		return err
	}
	keep := dbPath(dir) + ".before-restore-" + time.Now().Format("20060102-150405")
	for _, ext := range []string{"", "-wal", "-shm"} {
		if err := os.Rename(dbPath(dir)+ext, keep+ext); err != nil && !errors.Is(err, os.ErrNotExist) {
			return err
		}
	}
	if err := os.Rename(tmp, dbPath(dir)); err != nil {
		return err
	}
	fmt.Println("restored. The previous database is kept as", keep)
	return nil
}
