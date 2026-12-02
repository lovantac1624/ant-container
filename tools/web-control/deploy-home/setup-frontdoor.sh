#!/usr/bin/env bash
# Ant Container — WireGuard front door (run on the rented VPS, e.g. the
# Sydney EC2). The VPS holds the public IP and the HTTPS certificate and
# forwards everything over WireGuard to the home VM, which runs the
# real shop. Cloudflare Tunnel is not used.
#
#   First run (no args): installs WireGuard + Caddy, stops the VPS's
#   own old relay if one is still installed (the live shop state lives
#   on the home VM now — the front door must never serve its stale
#   copy), generates the VPS WireGuard key, writes the Caddy proxy to
#   the VM's tunnel address, and PRINTS the VPS public key.
#
#   Second run:  sudo bash setup-frontdoor.sh <VM_WIREGUARD_PUBLIC_KEY>
#   adds the home VM as the WireGuard peer and brings the tunnel up.
#
# AWS console, by hand: the security group needs inbound 80/tcp,
# 443/tcp and 51820/udp. Allocate an Elastic IP and associate it with
# the instance so the front-door address never changes.
set -euo pipefail

HOSTNAME="ant.autoantlegion.online"
WG_ADDR="10.66.0.1/24"
VM_WG_IP="10.66.0.2"
KEY_FILE="/etc/wireguard/frontdoor.key"
CONF="/etc/wireguard/wg0.conf"

say() { printf '\n== %s ==\n' "$*"; }

if [ "$(id -u)" -ne 0 ]; then
  echo "Run with sudo: sudo bash setup-frontdoor.sh [VM_PUBLIC_KEY]" >&2
  exit 1
fi

# 1) Packages -------------------------------------------------------------------
if ! command -v wg >/dev/null 2>&1 || ! command -v caddy >/dev/null 2>&1; then
  say "Installing WireGuard + Caddy"
  apt-get update -y
  apt-get install -y wireguard curl
  if ! command -v caddy >/dev/null 2>&1; then
    apt-get install -y debian-keyring debian-archive-keyring apt-transport-https gnupg
    curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/gpg.key' \
      | gpg --dearmor -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
    curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt' \
      | tee /etc/apt/sources.list.d/caddy-stable.list >/dev/null
    chmod o+r /usr/share/keyrings/caddy-stable-archive-keyring.gpg /etc/apt/sources.list.d/caddy-stable.list
    apt-get update -y
    apt-get install -y caddy
  fi
fi

# 2) Stop the VPS's own old relay (front door must not serve stale state) -------
if systemctl list-unit-files antweb.service >/dev/null 2>&1 && \
   systemctl list-unit-files antweb.service | grep -q antweb; then
  say "Stopping the VPS's own old antweb relay (front door only from now on)"
  systemctl disable --now antweb || true
fi
if systemctl list-unit-files coturn.service >/dev/null 2>&1 && \
   systemctl list-unit-files coturn.service | grep -q coturn; then
  systemctl disable --now coturn || true
fi

# 3) WireGuard key + config ------------------------------------------------------
mkdir -p /etc/wireguard
if [ ! -f "$KEY_FILE" ]; then
  umask 077
  wg genkey > "$KEY_FILE"
fi
PUB="$(wg pubkey < "$KEY_FILE")"

{
  echo "[Interface]"
  echo "Address = $WG_ADDR"
  echo "ListenPort = 51820"
  echo "PrivateKey = $(cat "$KEY_FILE")"
  if [ "${1:-}" != "" ]; then
    echo ""
    echo "[Peer]"
    echo "# home VM"
    echo "PublicKey = $1"
    echo "AllowedIPs = $VM_WG_IP/32"
  fi
} > "$CONF"
chmod 600 "$CONF"

systemctl enable wg-quick@wg0
systemctl restart wg-quick@wg0 || systemctl start wg-quick@wg0

# 4) Caddy proxies to the VM over the tunnel -------------------------------------
say "Writing Caddyfile (proxy to the home VM via WireGuard)"
cat > /etc/caddy/Caddyfile <<EOF
$HOSTNAME {
	reverse_proxy $VM_WG_IP:8080
}
EOF
systemctl enable caddy
systemctl restart caddy

PUBLIC_IP="$(curl -s -4 --max-time 10 https://api.ipify.org || echo unknown)"
cat <<DONE

================ FRONT DOOR ================
VPS public IP: $PUBLIC_IP
VPS WireGuard public key: $PUB
Next:
  1. Send the WireGuard public key above back (it is safe to share).
  2. Run the VM-side script on the home VM with this key and the VPS
     public IP (use the Elastic IP if one is associated).
  3. Then re-run THIS script with the VM's public key as the argument.
  4. In Cloudflare DNS, replace the "ant" CNAME with an A record to
     the VPS public IP, proxy OFF (grey cloud) — do this LAST, after
     the tunnel handshake is verified.
DONE
