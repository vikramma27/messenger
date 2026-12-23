// Package netx holds the network edges that would otherwise need extra
// services: the TLS identity and the TURN/STUN relay for calls.
package netx

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/base64"
	"encoding/pem"
	"errors"
	"fmt"
	"math/big"
	"net"
	"net/netip"
	"strconv"
	"sync"
	"time"

	"github.com/pion/logging"
	"github.com/pion/turn/v5"

	"relay/internal/api"
	"relay/internal/store"
)

// Identity returns the server's own certificate, creating it on first use, and
// its pin. The pin travels inside the invitation, so phones can verify a server
// that has no domain and no certificate authority.
func Identity(st *store.Store) (tls.Certificate, string, error) {
	certPEM, err1 := st.Setting("tls_cert")
	keyPEM, err2 := st.Setting("tls_key")
	if errors.Is(err1, store.ErrNotFound) || errors.Is(err2, store.ErrNotFound) {
		var err error
		if certPEM, keyPEM, err = selfSigned(); err != nil {
			return tls.Certificate{}, "", err
		}
		err1, err2 = st.SetSetting("tls_cert", certPEM), st.SetSetting("tls_key", keyPEM)
	}
	if err := errors.Join(err1, err2); err != nil {
		return tls.Certificate{}, "", err
	}
	c, err := tls.X509KeyPair(certPEM, keyPEM)
	if err != nil {
		return c, "", err
	}
	leaf, err := x509.ParseCertificate(c.Certificate[0])
	if err != nil {
		return c, "", err
	}
	pin := sha256.Sum256(leaf.RawSubjectPublicKeyInfo)
	return c, base64.RawURLEncoding.EncodeToString(pin[:]), nil
}

func selfSigned() (cert, key []byte, err error) {
	k, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		return nil, nil, err
	}
	serial, err := rand.Int(rand.Reader, new(big.Int).Lsh(big.NewInt(1), 120))
	if err != nil {
		return nil, nil, err
	}
	t := &x509.Certificate{
		SerialNumber: serial, Subject: pkix.Name{CommonName: "private relay"}, DNSNames: []string{"relay.invalid"},
		NotBefore: time.Now().Add(-24 * time.Hour), NotAfter: time.Now().AddDate(20, 0, 0),
		KeyUsage: x509.KeyUsageDigitalSignature, ExtKeyUsage: []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth}, BasicConstraintsValid: true,
	}
	der, err := x509.CreateCertificate(rand.Reader, t, t, &k.PublicKey, k)
	if err != nil {
		return nil, nil, err
	}
	kb, err := x509.MarshalPKCS8PrivateKey(k)
	if err != nil {
		return nil, nil, err
	}
	return pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: der}), pem.EncodeToMemory(&pem.Block{Type: "PRIVATE KEY", Bytes: kb}), nil
}

// LocalIP is the address this computer uses towards the network. No packet is sent.
func LocalIP() net.IP {
	c, err := net.Dial("udp4", "192.0.2.1:9")
	if err != nil {
		return net.IPv4(127, 0, 0, 1)
	}
	defer c.Close()
	return c.LocalAddr().(*net.UDPAddr).IP
}

// TurnConfig describes the relay for calls that cannot connect directly.
type TurnConfig struct {
	Host             string // name or address that phones use
	PublicIP         net.IP // address announced for relayed media
	Port             int
	MinPort, MaxPort int
}

const (
	turnTTL     = 12 * time.Hour
	turnPerUser = 8 // simultaneous allocations: a call of four needs up to six
)

// StartTURN runs a STUN/TURN server and returns a credential source.
func StartTURN(st *store.Store, cfg TurnConfig) (func(account string) *api.TURNCredentials, func() error, error) {
	secret, err := st.Setting("turn_secret")
	if errors.Is(err, store.ErrNotFound) {
		secret = []byte(store.RandomID(32))
		err = st.SetSetting("turn_secret", secret)
	}
	if err != nil {
		return nil, nil, err
	}
	addr := net.JoinHostPort("", strconv.Itoa(cfg.Port))
	udp, err := net.ListenPacket("udp4", addr)
	if err != nil {
		return nil, nil, fmt.Errorf("call relay: %w", err)
	}
	tcp, err := net.Listen("tcp4", addr)
	if err != nil {
		udp.Close()
		return nil, nil, fmt.Errorf("call relay: %w", err)
	}
	gen := func() turn.RelayAddressGenerator {
		return &turn.RelayAddressGeneratorPortRange{RelayAddress: cfg.PublicIP, Address: "0.0.0.0", MinPort: uint16(cfg.MinPort), MaxPort: uint16(cfg.MaxPort)}
	}
	allow := PeerFilter(cfg.PublicIP)
	q := &quota{m: map[string]int{}}
	logs := logging.NewDefaultLoggerFactory()
	logs.DefaultLogLevel = logging.LogLevelDisabled // it would log addresses
	srv, err := turn.NewServer(turn.ServerConfig{
		Realm:        "relay",
		AuthHandler:  turn.LongTermTURNRESTAuthHandler(string(secret), logs.NewLogger("turn")),
		QuotaHandler: q.allow,
		EventHandler: turn.EventHandler{
			OnAllocationCreated: func(_, _ net.Addr, _, user, _ string, _ net.Addr, _ int) { q.add(user, 1) },
			OnAllocationDeleted: func(_, _ net.Addr, _, user, _ string) { q.add(user, -1) },
		},
		LoggerFactory:     logs,
		PacketConnConfigs: []turn.PacketConnConfig{{PacketConn: udp, RelayAddressGenerator: gen(), PermissionHandler: allow}},
		ListenerConfigs:   []turn.ListenerConfig{{Listener: tcp, RelayAddressGenerator: gen(), PermissionHandler: allow}},
	})
	if err != nil {
		udp.Close()
		tcp.Close()
		return nil, nil, fmt.Errorf("call relay: %w", err)
	}
	host := net.JoinHostPort(cfg.Host, strconv.Itoa(cfg.Port))
	creds := func(account string) *api.TURNCredentials {
		// TURN sends the user name in clear text, so it must not be the account id.
		m := hmac.New(sha256.New, secret)
		m.Write([]byte("turn-user|" + account))
		alias := base64.RawURLEncoding.EncodeToString(m.Sum(nil)[:12])
		user, pass, err := turn.GenerateLongTermTURNRESTCredentials(string(secret), alias, turnTTL)
		if err != nil {
			return &api.TURNCredentials{URLs: []string{}}
		}
		return &api.TURNCredentials{
			URLs:     []string{"stun:" + host, "turn:" + host + "?transport=udp", "turn:" + host + "?transport=tcp"},
			Username: user, Credential: pass, TTL: int64(turnTTL.Seconds()),
		}
	}
	return creds, srv.Close, nil
}

var sharedNAT = netip.MustParsePrefix("100.64.0.0/10")

// PeerFilter keeps the relay from being used to reach machines behind it.
// Private addresses are allowed only when the relay itself lives in a private network.
func PeerFilter(public net.IP) turn.PermissionHandler {
	private := public.IsPrivate() || public.IsLoopback()
	return func(_ net.Addr, ip net.IP) bool {
		if ip.Equal(public) {
			return true // another call relayed by this server
		}
		a, ok := netip.AddrFromSlice(ip)
		if !ok {
			return false
		}
		if a = a.Unmap(); !a.IsGlobalUnicast() { // loopback, link-local, multicast, unspecified
			return false
		}
		if a.IsPrivate() || sharedNAT.Contains(a) {
			return private
		}
		return true
	}
}

// quota counts live allocations per user.
type quota struct {
	mu sync.Mutex
	m  map[string]int
}

func (q *quota) allow(user, _ string, _ net.Addr) bool {
	q.mu.Lock()
	defer q.mu.Unlock()
	return q.m[user] < turnPerUser
}

func (q *quota) add(user string, n int) {
	q.mu.Lock()
	defer q.mu.Unlock()
	if q.m[user] += n; q.m[user] <= 0 {
		delete(q.m, user)
	}
}
