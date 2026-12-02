#!/usr/bin/env bash
# Ant Container Web Control — home server setup (Ubuntu VM or spare PC).
#
# Installs the relay + the existing named Cloudflare Tunnel as systemd
# services that start on boot and restart on failure, reusing the fixed
# address https://ant.autoantlegion.online. No public IP or port
# forwarding is needed: cloudflared only makes outbound connections.
#
# Before running, copy these into ONE folder on this machine (for
# example ~/ant-migration) together with this script:
#   ant-web-control-linux   the Linux relay binary (rename to ant-web-control)
#   From the Windows folder build\web-control:
#     ant-shop.txt ant-keys.json ant-orders.json ant-rooms.json
#     ant-admin.txt ant-monitor.txt ant-public-url.txt ant-usage.jsonl
#     (the .bak twins too if present; missing files are skipped)
#   From the Windows cloudflared folder (F:\GoNew\src\.cloudflared):
#     dd200648-a5fc-45a6-b61a-af9512a901fe.json   (tunnel credentials)
#
# Run:  bash setup-home-server.sh [staging-dir]
# The script asks for the publisher key once (hidden input) — the same
# key the Windows launcher copies to the clipboard. It is stored only
# in /opt/antweb/antweb.env (mode 600) on this machine.
set -euo pipefail

TUNNEL_ID="dd200648-a5fc-45a6-b61a-af9512a901fe"
HOSTNAME="ant.autoantlegion.online"
PUBLIC_URL="https://ant.autoantlegion.online"
INSTALL_DIR="/opt/antweb"
SERVICE_USER="antweb"
STAGING="${1:-$PWD}"

say() { printf '\n== %s ==\n' "$*"; }

if [ "$(id -u)" -ne 0 ]; then
  echo "Run with sudo: sudo bash setup-home-server.sh" >&2
  exit 1
fi

# 1) Staging checks -----------------------------------------------------------
say "Checking staging files in $STAGING"
BIN_SRC=""
for cand in "$STAGING/ant-web-control" "$STAGING/ant-web-control-linux"; do
  [ -f "$cand" ] && BIN_SRC="$cand" && break
done
if [ -z "$BIN_SRC" ]; then
  echo "Missing the Linux relay binary in $STAGING (ant-web-control-linux)" >&2
  exit 1
fi
CRED_SRC="$STAGING/$TUNNEL_ID.json"
if [ ! -f "$CRED_SRC" ]; then
  echo "Missing tunnel credentials $TUNNEL_ID.json in $STAGING" >&2
  echo "Copy it from the Windows folder F:\\GoNew\\src\\.cloudflared" >&2
  exit 1
fi
if [ ! -f "$STAGING/ant-shop.txt" ]; then
  echo "Missing ant-shop.txt in $STAGING (shop config, PayOS/PayPal codes)" >&2
  exit 1
fi

# 2) Install the relay --------------------------------------------------------
say "Installing the relay into $INSTALL_DIR"
id "$SERVICE_USER" >/dev/null 2>&1 || useradd --system --home "$INSTALL_DIR" --shell /usr/sbin/nologin "$SERVICE_USER"
mkdir -p "$INSTALL_DIR"
install -m 0755 "$BIN_SRC" "$INSTALL_DIR/ant-web-control"
for f in ant-shop.txt ant-keys.json ant-keys.json.bak ant-orders.json ant-orders.json.bak \
         ant-rooms.json ant-admin.txt ant-monitor.txt ant-public-url.txt ant-usage.jsonl; do
  if [ -f "$STAGING/$f" ]; then
    install -m 0600 "$STAGING/$f" "$INSTALL_DIR/$f"
    echo "copied $f"
  fi
done
chown -R "$SERVICE_USER:$SERVICE_USER" "$INSTALL_DIR"

# 3) Environment (publisher key) ----------------------------------------------
ENV_FILE="$INSTALL_DIR/antweb.env"
if [ ! -f "$ENV_FILE" ]; then
  echo "The publisher key is the session key the Windows launcher copies"
  echo "to the clipboard, and the key saved in the phone app. Paste it here"
  echo "(input hidden, stored only in $ENV_FILE):"
  read -rsp "ANT_WEB_PUBLISHER_KEY: " PUBKEY </dev/tty
  echo
  if [ ${#PUBKEY} -lt 24 ]; then
    echo "That key looks too short (needs 24+ characters). Nothing written." >&2
    exit 1
  fi
  {
    echo "ANT_WEB_PUBLISHER_KEY=$PUBKEY"
    echo "ANT_WEB_PUBLIC_URL=$PUBLIC_URL"
  } > "$ENV_FILE"
  chmod 0600 "$ENV_FILE"
  chown "$SERVICE_USER:$SERVICE_USER" "$ENV_FILE"
  unset PUBKEY
fi

# 4) cloudflared ---------------------------------------------------------------
if ! command -v cloudflared >/dev/null 2>&1; then
  say "Installing cloudflared"
  TMPD="$(mktemp -d)"
  curl -fsSL -o "$TMPD/cloudflared.deb" \
    "https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-amd64.deb"
  dpkg -i "$TMPD/cloudflared.deb" || { apt-get update -y && apt-get install -yf; }
  rm -rf "$TMPD"
fi
mkdir -p /etc/cloudflared
install -m 0600 "$CRED_SRC" "/etc/cloudflared/$TUNNEL_ID.json"
cat > /etc/cloudflared/config.yml <<EOF
tunnel: $TUNNEL_ID
credentials-file: /etc/cloudflared/$TUNNEL_ID.json
ingress:
  - hostname: $HOSTNAME
    service: http://127.0.0.1:8080
  - service: http_status:404
EOF
chmod 0644 /etc/cloudflared/config.yml

# 5) systemd services -----------------------------------------------------------
say "Creating systemd services"
cat > /etc/systemd/system/antweb.service <<EOF
[Unit]
Description=Ant Container Web Control relay
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=$SERVICE_USER
WorkingDirectory=$INSTALL_DIR
EnvironmentFile=$ENV_FILE
ExecStart=$INSTALL_DIR/ant-web-control -transport https
Restart=always
RestartSec=3

[Install]
WantedBy=multi-user.target
EOF

cat > /etc/systemd/system/ant-tunnel.service <<EOF
[Unit]
Description=Cloudflare Tunnel for Ant Container ($HOSTNAME)
After=network-online.target antweb.service
Wants=network-online.target

[Service]
Type=simple
ExecStart=/usr/local/bin/cloudflared tunnel --protocol http2 --config /etc/cloudflared/config.yml run $TUNNEL_ID
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
EOF
# cloudflared from the .deb lands in /usr/bin on some versions.
if [ ! -x /usr/local/bin/cloudflared ] && [ -x /usr/bin/cloudflared ]; then
  sed -i 's|/usr/local/bin/cloudflared|/usr/bin/cloudflared|' /etc/systemd/system/ant-tunnel.service
fi

systemctl daemon-reload
systemctl enable --now antweb.service
systemctl enable --now ant-tunnel.service

# 6) Health check ----------------------------------------------------------------
say "Waiting for the relay to answer locally"
ok=""
for i in $(seq 1 30); do
  if curl -fsS "http://127.0.0.1:8080/api/status" >/tmp/antweb-status.json 2>/dev/null; then
    ok=1; break
  fi
  sleep 2
done
if [ -n "$ok" ]; then
  echo "Relay is up locally. Public check (can take a minute for the tunnel):"
  for i in $(seq 1 15); do
    if curl -fsS "$PUBLIC_URL/api/status" >/tmp/antweb-public.json 2>/dev/null; then
      echo "PUBLIC OK: $PUBLIC_URL answers."
      head -c 300 /tmp/antweb-public.json; echo
      break
    fi
    sleep 4
  done
else
  echo "Relay did not answer locally. Recent log:" >&2
  journalctl -u antweb.service -n 30 --no-pager >&2 || true
  exit 1
fi

cat <<'DONE'

================ XONG ================
The shop now runs from this machine at the same fixed address.
NEXT, on the Windows PC: close the old exe AND its tunnel window
(Start-Ant-All) so only this machine serves the address.
Keep the Windows host awake (never sleep) and set this VM to start
automatically with Windows, or the shop still stops with the PC.
Useful commands:  systemctl status antweb ant-tunnel
                  journalctl -u antweb -f
DONE
