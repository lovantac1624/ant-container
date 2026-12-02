#!/usr/bin/env bash
# Ant Container — home VM side of the WireGuard front door.
# The VM dials OUT to the VPS (works with no router access and behind
# NAT/CGNAT) and the relay starts accepting shop traffic on the tunnel
# interface only: UFW opens 8080 on wg0 and nowhere else, so the LAN
# and Tailscale interfaces stay closed. The Cloudflare Tunnel keeps
# working during the transition (it uses loopback), so run this any
# time; the cutover happens later by changing DNS.
#
# Usage:
#   sudo bash setup-vm-wireguard.sh <VPS_WIREGUARD_PUBLIC_KEY> <VPS_PUBLIC_IP>
# With no arguments it only generates the VM key and prints the VM
# public key.
set -euo pipefail

WG_ADDR="10.66.0.2/24"
VPS_WG_IP="10.66.0.1"
KEY_FILE="/etc/wireguard/vm.key"
CONF="/etc/wireguard/wg0.conf"

say() { printf '\n== %s ==\n' "$*"; }

if [ "$(id -u)" -ne 0 ]; then
  echo "Run with sudo: sudo bash setup-vm-wireguard.sh [VPS_PUBLIC_KEY VPS_PUBLIC_IP]" >&2
  exit 1
fi

if ! command -v wg >/dev/null 2>&1; then
  say "Installing WireGuard"
  apt-get update -y
  apt-get install -y wireguard
fi

mkdir -p /etc/wireguard
if [ ! -f "$KEY_FILE" ]; then
  umask 077
  wg genkey > "$KEY_FILE"
fi
PUB="$(wg pubkey < "$KEY_FILE")"
echo "VM WireGuard public key: $PUB"

if [ "${1:-}" = "" ] || [ "${2:-}" = "" ]; then
  echo "Re-run with the VPS public key and the VPS public IP to connect."
  exit 0
fi

{
  echo "[Interface]"
  echo "Address = $WG_ADDR"
  echo "PrivateKey = $(cat "$KEY_FILE")"
  echo ""
  echo "[Peer]"
  echo "# front-door VPS"
  echo "PublicKey = $1"
  echo "Endpoint = $2:51820"
  echo "AllowedIPs = $VPS_WG_IP/32"
  echo "PersistentKeepalive = 25"
} > "$CONF"
chmod 600 "$CONF"

systemctl enable wg-quick@wg0
systemctl restart wg-quick@wg0 || systemctl start wg-quick@wg0

# Relay: also listen on the tunnel interface (UFW keeps it off the LAN) ---------
say "Pointing the relay at the tunnel interface"
mkdir -p /etc/systemd/system/antweb.service.d
cat > /etc/systemd/system/antweb.service.d/20-listen-all.conf <<'EOF'
[Service]
ExecStart=
ExecStart=/opt/antweb/ant-web-control -transport https -listen 0.0.0.0:8080
EOF
ufw allow in on wg0 to any port 8080 proto tcp || true
systemctl daemon-reload
systemctl restart antweb

say "WireGuard status"
wg show || true
cat <<DONE

================ VM SIDE DONE ================
VM WireGuard public key: $PUB
Send this key back so the VPS can add this VM as its peer
(re-run setup-frontdoor.sh on the VPS with this key as the argument).
DONE
