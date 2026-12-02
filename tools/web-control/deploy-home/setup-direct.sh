#!/usr/bin/env bash
# Ant Container Web Control — direct hosting without the Cloudflare Tunnel.
#
# For a home Ubuntu VM whose house has a REAL public IPv4 (router WAN IP
# equals the public egress IP, i.e. no CGNAT). Installs:
#   - Caddy as the public web server on 80/443 with automatic Let's
#     Encrypt HTTPS for ant.autoantlegion.online, reverse-proxying to
#     the relay on 127.0.0.1:8080.
#   - UFW rules opening 80/443 on the LAN interface (the existing
#     tailscale-only SSH rule is left untouched).
#   - A Cloudflare DDNS updater (systemd timer, every 5 minutes) that
#     keeps the A record ant.autoantlegion.online pointed at the house's
#     current public IP. It only runs once the API token exists at
#     /opt/antweb/cf-dns-token.txt (create it on the VM, never in chat:
#     Cloudflare dashboard -> My Profile -> API Tokens -> template
#     "Edit zone DNS", zone autoantlegion.online).
#
# Prerequisites done by hand BEFORE the certificate can be issued
# (Caddy retries on its own, so order with this script is flexible):
#   1. Hyper-V: put the VM on an External (bridged) switch so it gets a
#      LAN IP from the router; reserve that IP in the router (DHCP
#      reservation by MAC) so it never changes.
#   2. Router port forwarding: 80 -> VM_LAN_IP:80, 443 -> VM_LAN_IP:443.
#   3. Cloudflare DNS: replace the tunnel CNAME for "ant" with an
#      A record ant.autoantlegion.online -> current public IP,
#      proxy OFF (grey cloud, "DNS only").
# The tunnel service is NOT touched by this script. Disable it only
# after the direct path is verified:  sudo systemctl disable --now ant-tunnel
set -euo pipefail

HOSTNAME="ant.autoantlegion.online"
ZONE="autoantlegion.online"
TOKEN_FILE="/opt/antweb/cf-dns-token.txt"

say() { printf '\n== %s ==\n' "$*"; }

if [ "$(id -u)" -ne 0 ]; then
  echo "Run with sudo: sudo bash setup-direct.sh" >&2
  exit 1
fi

# 1) Caddy ----------------------------------------------------------------------
if ! command -v caddy >/dev/null 2>&1; then
  say "Installing Caddy"
  apt-get update -y
  apt-get install -y debian-keyring debian-archive-keyring apt-transport-https curl gnupg
  curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/gpg.key' \
    | gpg --dearmor -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
  curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt' \
    | tee /etc/apt/sources.list.d/caddy-stable.list >/dev/null
  chmod o+r /usr/share/keyrings/caddy-stable-archive-keyring.gpg /etc/apt/sources.list.d/caddy-stable.list
  apt-get update -y
  apt-get install -y caddy
fi

say "Writing Caddyfile"
cat > /etc/caddy/Caddyfile <<EOF
$HOSTNAME {
	reverse_proxy 127.0.0.1:8080
}
EOF
systemctl enable caddy
systemctl restart caddy

# 2) Firewall -------------------------------------------------------------------
say "Opening 80/443 on the LAN interface (UFW)"
ufw allow in on eth0 to any port 80 proto tcp || true
ufw allow in on eth0 to any port 443 proto tcp || true
ufw status || true

# 3) DDNS updater ---------------------------------------------------------------
say "Installing the Cloudflare DDNS updater"
mkdir -p /opt/antweb
cat > /opt/antweb/cf-ddns.sh <<'EOS'
#!/usr/bin/env bash
# Keep the A record ant.autoantlegion.online on the house's current
# public IP. No-ops silently when the token file is missing.
set -u
TOKEN_FILE="/opt/antweb/cf-dns-token.txt"
ZONE_NAME="autoantlegion.online"
RECORD_NAME="ant.autoantlegion.online"
[ -f "$TOKEN_FILE" ] || exit 0
TOKEN="$(tr -d '[:space:]' < "$TOKEN_FILE")"
[ -n "$TOKEN" ] || exit 0
IP="$(curl -s -4 --max-time 15 https://api.ipify.org || true)"
case "$IP" in
  *.*.*.*) ;;
  *) echo "cf-ddns: no public IPv4 (got '$IP')" >&2; exit 0 ;;
esac
API="https://api.cloudflare.com/client/v4"
AUTH="Authorization: Bearer $TOKEN"
ZONE_ID="$(curl -s --max-time 20 -H "$AUTH" "$API/zones?name=$ZONE_NAME" \
  | python3 -c 'import sys,json; r=json.load(sys.stdin).get("result") or []; print(r[0]["id"] if r else "")')"
[ -n "$ZONE_ID" ] || { echo "cf-ddns: zone not found" >&2; exit 0; }
REC_JSON="$(curl -s --max-time 20 -H "$AUTH" "$API/zones/$ZONE_ID/dns_records?type=A&name=$RECORD_NAME")"
REC_ID="$(printf '%s' "$REC_JSON" | python3 -c 'import sys,json; r=json.load(sys.stdin).get("result") or []; print(r[0]["id"] if r else "")')"
CUR_IP="$(printf '%s' "$REC_JSON" | python3 -c 'import sys,json; r=json.load(sys.stdin).get("result") or []; print(r[0]["content"] if r else "")')"
[ -n "$REC_ID" ] || { echo "cf-ddns: A record $RECORD_NAME not found" >&2; exit 0; }
if [ "$CUR_IP" = "$IP" ]; then
  exit 0
fi
curl -s --max-time 20 -X PATCH -H "$AUTH" -H 'Content-Type: application/json' \
  "$API/zones/$ZONE_ID/dns_records/$REC_ID" \
  --data "{\"content\":\"$IP\",\"proxied\":false}" >/dev/null
echo "cf-ddns: $RECORD_NAME $CUR_IP -> $IP"
EOS
chmod 0755 /opt/antweb/cf-ddns.sh

cat > /etc/systemd/system/cf-ddns.service <<'EOF'
[Unit]
Description=Cloudflare DDNS updater for ant.autoantlegion.online
After=network-online.target
Wants=network-online.target

[Service]
Type=oneshot
ExecStart=/opt/antweb/cf-ddns.sh
EOF

cat > /etc/systemd/system/cf-ddns.timer <<'EOF'
[Unit]
Description=Run the Cloudflare DDNS updater every 5 minutes

[Timer]
OnBootSec=2min
OnUnitActiveSec=5min

[Install]
WantedBy=timers.target
EOF

systemctl daemon-reload
systemctl enable --now cf-ddns.timer

# 4) Report ---------------------------------------------------------------------
LAN_IP="$(ip -4 addr show eth0 | awk '/inet / {print $2}' | cut -d/ -f1 | head -1)"
cat <<DONE

================ XONG (phan may ao) ================
VM LAN IP right now: ${LAN_IP:-unknown}
Caddy is running and will fetch the HTTPS certificate by itself once:
  - the router forwards 80/443 to the VM LAN IP above, and
  - the Cloudflare DNS record "ant" is an A record (grey cloud)
    pointing at the house public IP.
DDNS updater runs every 5 min once the token exists at $TOKEN_FILE
Check the certificate later with:  curl -sI https://$HOSTNAME/api/status
Keep the tunnel running until the direct path is verified, then:
  sudo systemctl disable --now ant-tunnel
DONE
