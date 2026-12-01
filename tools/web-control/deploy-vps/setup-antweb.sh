#!/bin/bash
# Ant Container Web Control — standalone VPS installer.
# The cloud-init.yaml in this folder embeds the same steps for a
# one-paste launch; this script is the recovery/update path for a
# machine that is already running: write /root/antweb-config.sh
# (DOMAIN, PUBLISHER_KEY, ADMIN_KEY), then run this as root.
# Safe to re-run: it rebuilds and rewrites every config it owns.
# It never touches ant-keys.json / ant-rooms.json.
set -e
. /root/antweb-config.sh
: "${DOMAIN:?antweb-config.sh must set DOMAIN}"
: "${PUBLISHER_KEY:?antweb-config.sh must set PUBLISHER_KEY}"
: "${ADMIN_KEY:?antweb-config.sh must set ADMIN_KEY}"

export DEBIAN_FRONTEND=noninteractive
apt-get update -q
apt-get install -y -q coturn caddy git curl openssl ufw

TURN_SECRET="$(openssl rand -hex 24)"
mkdir -p /opt/antweb/ant-logs

# 1) Build the relay from GitHub (public repo)
curl -fsSL https://go.dev/dl/go1.23.4.linux-amd64.tar.gz | tar -C /usr/local -xz
export PATH="$PATH:/usr/local/go/bin"
rm -rf /opt/antweb-src
git clone --depth 1 https://github.com/lovantac1624/ant-container /opt/antweb-src
(cd /opt/antweb-src/tools/web-control && go build -trimpath -o /opt/antweb/ant-web-control .)

# 2) coturn: self-hosted TURN, ephemeral credentials via shared secret
cat > /etc/turnserver.conf <<EOF
listening-port=3478
fingerprint
use-auth-secret
static-auth-secret=$TURN_SECRET
realm=$DOMAIN
server-name=$DOMAIN
no-cli
min-port=49152
max-port=65535
EOF
grep -q "TURNSERVER_ENABLED=1" /etc/default/coturn || echo "TURNSERVER_ENABLED=1" >> /etc/default/coturn
systemctl restart coturn || true

# 3) The relay as a systemd service
cat > /opt/antweb/antweb.env <<EOF
ANT_WEB_PUBLISHER_KEY=$PUBLISHER_KEY
ANT_WEB_ADMIN_KEY=$ADMIN_KEY
ANT_WEB_TURN_HOST=$DOMAIN
ANT_WEB_TURN_SECRET=$TURN_SECRET
ANT_WEB_KEYS_FILE=/opt/antweb/ant-keys.json
ANT_WEB_STATE_FILE=/opt/antweb/ant-rooms.json
ANT_WEB_USAGE_FILE=/opt/antweb/ant-usage.jsonl
ANT_WEB_LOG_DIR=/opt/antweb/ant-logs
ANT_WEB_ORDERS_FILE=/opt/antweb/ant-orders.json
ANT_WEB_PUBLIC_URL=https://$DOMAIN
EOF
chmod 600 /opt/antweb/antweb.env
# Optional shop blurb for the public /status page, from the config.
[ -n "${SHOP_TITLE:-}" ] && echo "ANT_WEB_SHOP_TITLE=$SHOP_TITLE" >> /opt/antweb/antweb.env
[ -n "${SHOP_CONTACT:-}" ] && echo "ANT_WEB_SHOP_CONTACT=$SHOP_CONTACT" >> /opt/antweb/antweb.env
[ -n "${SHOP_PRICES:-}" ] && echo "ANT_WEB_SHOP_PRICES=$SHOP_PRICES" >> /opt/antweb/antweb.env
# Optional online shop: sellable packages + PayOS credentials.
[ -n "${SHOP_PACKAGES:-}" ] && echo "ANT_WEB_SHOP_PACKAGES=$SHOP_PACKAGES" >> /opt/antweb/antweb.env
[ -n "${PAYOS_CLIENT_ID:-}" ] && echo "ANT_WEB_PAYOS_CLIENT_ID=$PAYOS_CLIENT_ID" >> /opt/antweb/antweb.env
[ -n "${PAYOS_API_KEY:-}" ] && echo "ANT_WEB_PAYOS_API_KEY=$PAYOS_API_KEY" >> /opt/antweb/antweb.env
[ -n "${PAYOS_CHECKSUM_KEY:-}" ] && echo "ANT_WEB_PAYOS_CHECKSUM_KEY=$PAYOS_CHECKSUM_KEY" >> /opt/antweb/antweb.env
# Optional international checkout: PayPal credentials.
[ -n "${PAYPAL_CLIENT_ID:-}" ] && echo "ANT_WEB_PAYPAL_CLIENT_ID=$PAYPAL_CLIENT_ID" >> /opt/antweb/antweb.env
[ -n "${PAYPAL_SECRET:-}" ] && echo "ANT_WEB_PAYPAL_SECRET=$PAYPAL_SECRET" >> /opt/antweb/antweb.env
[ -n "${PAYPAL_SANDBOX:-}" ] && echo "ANT_WEB_PAYPAL_SANDBOX=$PAYPAL_SANDBOX" >> /opt/antweb/antweb.env
[ -n "${PAYPAL_WEBHOOK_ID:-}" ] && echo "ANT_WEB_PAYPAL_WEBHOOK_ID=$PAYPAL_WEBHOOK_ID" >> /opt/antweb/antweb.env
cat > /etc/systemd/system/antweb.service <<EOF
[Unit]
Description=Ant Container Web Control relay
After=network.target

[Service]
WorkingDirectory=/opt/antweb
EnvironmentFile=/opt/antweb/antweb.env
ExecStart=/opt/antweb/ant-web-control -listen 127.0.0.1:8080
Restart=always
RestartSec=3

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable --now antweb
systemctl restart antweb

# 4) Caddy: automatic HTTPS for the domain
cat > /etc/caddy/Caddyfile <<EOF
$DOMAIN {
    reverse_proxy 127.0.0.1:8080
}
EOF
systemctl enable --now caddy || true
systemctl restart caddy || true

# 5) Firewall: web + TURN + coturn's relay port range
ufw allow 22/tcp || true
ufw allow 80/tcp || true
ufw allow 443/tcp || true
ufw allow 3478/udp || true
ufw allow 3478/tcp || true
ufw allow 49152:65535/udp || true
ufw --force enable || true

echo "ANTWEB READY: https://$DOMAIN/status" > /root/ANTWEB-READY.txt
echo "Done: https://$DOMAIN/status"
