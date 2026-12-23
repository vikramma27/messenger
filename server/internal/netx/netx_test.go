package netx

import (
	"net"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/pion/logging"
	"github.com/pion/turn/v5"

	"relay/internal/store"
)

func open(t *testing.T) *store.Store {
	t.Helper()
	st, err := store.Open(filepath.Join(t.TempDir(), "relay.db"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = st.Close() })
	return st
}

func TestIdentityIsStable(t *testing.T) {
	st := open(t)
	a, pin, err := Identity(st)
	if err != nil || len(pin) != 43 {
		t.Fatal(pin, err)
	}
	b, again, err := Identity(st)
	if err != nil || again != pin || string(a.Certificate[0]) != string(b.Certificate[0]) {
		t.Fatal("the pin changed: every phone would refuse the server")
	}
	if _, other, _ := Identity(open(t)); other == pin {
		t.Fatal("two servers share a key")
	}
}

func freePort(t *testing.T) int {
	t.Helper()
	c, err := net.ListenPacket("udp4", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer c.Close()
	return c.LocalAddr().(*net.UDPAddr).Port
}

func TestRelayCarriesMediaBetweenTwoPhones(t *testing.T) {
	home := net.IPv4(127, 0, 0, 1)
	creds, stop, err := StartTURN(open(t), TurnConfig{Host: "127.0.0.1", PublicIP: home, Port: freePort(t), MinPort: 42000, MaxPort: 42100})
	if err != nil {
		t.Fatal(err)
	}
	defer stop()
	// phone opens a relayed address the way WebRTC does.
	phone := func(user, pass, server string) (net.PacketConn, error) {
		c, err := net.ListenPacket("udp4", "127.0.0.1:0")
		if err != nil {
			t.Fatal(err)
		}
		logs := logging.NewDefaultLoggerFactory()
		logs.DefaultLogLevel = logging.LogLevelDisabled
		cl, err := turn.NewClient(&turn.ClientConfig{STUNServerAddr: server, TURNServerAddr: server, Username: user, Password: pass, Conn: c, LoggerFactory: logs})
		if err != nil {
			t.Fatal(err)
		}
		t.Cleanup(func() { cl.Close(); _ = c.Close() })
		if err := cl.Listen(); err != nil {
			t.Fatal(err)
		}
		return cl.Allocate()
	}
	x, y := creds("account-one"), creds("account-two")
	server := strings.TrimPrefix(x.URLs[0], "stun:")
	if strings.Contains(x.Username, "account-one") {
		t.Fatal("the user name reveals the account")
	}
	a, err := phone(x.Username, x.Credential, server)
	if err != nil {
		t.Fatal(err)
	}
	b, err := phone(y.Username, y.Credential, server)
	if err != nil {
		t.Fatal(err)
	}
	// Both sides open a permission by sending first; media then flows.
	_, _ = a.WriteTo([]byte("open"), b.LocalAddr())
	_, _ = b.WriteTo([]byte("voice"), a.LocalAddr())
	buf := make([]byte, 100)
	_ = a.SetReadDeadline(time.Now().Add(5 * time.Second))
	n, from, err := a.ReadFrom(buf)
	if err != nil || string(buf[:n]) != "voice" || from.String() != b.LocalAddr().String() {
		t.Fatalf("%q from %v: %v", buf[:n], from, err)
	}
	if _, err := phone(x.Username, "wrong", server); err == nil {
		t.Fatal("a wrong password was accepted")
	}
	// One account cannot use up the relay.
	for i := 1; i < turnPerUser; i++ {
		if _, err := phone(x.Username, x.Credential, server); err != nil {
			t.Fatalf("allocation %d: %v", i+1, err)
		}
	}
	if _, err := phone(x.Username, x.Credential, server); err == nil {
		t.Fatal("no limit per account")
	}
}

func TestPeerFilter(t *testing.T) {
	for _, c := range []struct {
		public, peer string
		want         bool
	}{
		{"203.0.113.5", "198.51.100.7", true},
		{"203.0.113.5", "203.0.113.5", true}, // the other side of a relayed call
		{"203.0.113.5", "192.168.1.10", false},
		{"203.0.113.5", "10.0.0.1", false},
		{"203.0.113.5", "100.64.0.1", false},
		{"203.0.113.5", "127.0.0.1", false},
		{"203.0.113.5", "::ffff:127.0.0.1", false},
		{"203.0.113.5", "169.254.169.254", false}, // cloud metadata
		{"203.0.113.5", "0.0.0.0", false},
		{"203.0.113.5", "224.0.0.1", false},
		{"203.0.113.5", "fd00::1", false},
		{"192.168.1.5", "192.168.1.10", true}, // a server at home serves phones at home
		{"192.168.1.5", "127.0.0.1", false},
	} {
		if got := PeerFilter(net.ParseIP(c.public))(nil, net.ParseIP(c.peer)); got != c.want {
			t.Errorf("relay %s, peer %s: %v", c.public, c.peer, got)
		}
	}
}
