#!/bin/sh
# Installs the server on Linux (PC, Raspberry Pi or a small cloud machine) as a service that starts with it.
#
#   sudo sh install.sh ./relay-linux-amd64
#
# Run it again with a newer file to update. Remove everything but the data with: sudo sh install.sh --remove
set -eu
[ "$(id -u)" = 0 ] || { echo "Please run this with sudo." >&2; exit 1; }
DATA=/var/lib/relay
UNIT=/etc/systemd/system/relay.service

if [ "${1:-}" = --remove ]; then
    systemctl disable --now relay 2>/dev/null || true
    rm -f "$UNIT" /usr/local/bin/relay
    systemctl daemon-reload
    echo "Removed. The data is still in $DATA."
    exit 0
fi
[ -f "${1:-}" ] || { echo "Which file? For example: sudo sh install.sh ./relay-linux-amd64" >&2; exit 1; }

chmod +x "$1"
"$1" version >/dev/null || { echo "This file does not run on this machine. Take the one for $(uname -m)." >&2; exit 1; }
if [ -f /usr/local/bin/relay ] && [ -d "$DATA" ]; then /usr/local/bin/relay backup -data "$DATA" || true; fi # before every update
id relay >/dev/null 2>&1 || useradd --system --home-dir "$DATA" --shell /usr/sbin/nologin relay
install -d -o relay -g relay -m 700 "$DATA"
systemctl stop relay 2>/dev/null || true
install -m 755 "$1" /usr/local/bin/relay

cat > "$UNIT" <<UNIT
[Unit]
Description=Private messenger relay
Wants=network-online.target
After=network-online.target

[Service]
User=relay
ExecStart=/usr/local/bin/relay -data $DATA
Restart=always
RestartSec=3
AmbientCapabilities=CAP_NET_BIND_SERVICE
CapabilityBoundingSet=CAP_NET_BIND_SERVICE
NoNewPrivileges=yes
ProtectSystem=strict
ProtectHome=yes
PrivateTmp=yes
PrivateDevices=yes
ProtectKernelTunables=yes
ProtectControlGroups=yes
RestrictSUIDSGID=yes
ReadWritePaths=$DATA
MemoryMax=512M

[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable --now relay
sleep 2
systemctl is-active --quiet relay || { journalctl -u relay -n 20 --no-pager; exit 1; }
if command -v ufw >/dev/null 2>&1 && ufw status | grep -q "Status: active"; then
    ufw allow 8443/tcp >/dev/null; ufw allow 3478 >/dev/null; ufw allow 49160:49259/udp >/dev/null
fi
echo
echo "The server runs. Open this invitation on the first phone:"
runuser -u relay -- /usr/local/bin/relay invite -admin -data "$DATA"
echo
echo "More invitations:  sudo -u relay relay invite -data $DATA"
echo "How it is doing:   sudo -u relay relay status -data $DATA"
