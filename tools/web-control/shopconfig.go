package main

// Shop configuration for the Windows 1-click run: the relay reads
// ant-shop.txt next to the executable (KEY=VALUE lines) for any
// shop setting the environment does not already provide — the
// packages, price list and contact, plus the PayOS credentials —
// so the operator edits one text file instead of setting
// environment variables. On the VPS the environment wins and the
// file simply does not exist.

import (
	"log"
	"net/http"
	"os"
	"path/filepath"
	"strings"
)

var shopFileKeys = []string{
	"ANT_WEB_SHOP_TITLE", "ANT_WEB_SHOP_CONTACT", "ANT_WEB_SHOP_PRICES",
	"ANT_WEB_SHOP_PACKAGES", "ANT_WEB_PAYOS_CLIENT_ID", "ANT_WEB_PAYOS_API_KEY",
	"ANT_WEB_PAYOS_CHECKSUM_KEY", "ANT_WEB_PUBLIC_URL",
	"ANT_WEB_PAYPAL_CLIENT_ID", "ANT_WEB_PAYPAL_SECRET",
	"ANT_WEB_PAYPAL_SANDBOX", "ANT_WEB_PAYPAL_WEBHOOK_ID",
}

func shopFilePath() string {
	if configured := os.Getenv("ANT_WEB_SHOP_FILE"); configured != "" {
		return configured
	}
	if exe, err := os.Executable(); err == nil {
		return filepath.Join(filepath.Dir(exe), "ant-shop.txt")
	}
	return "ant-shop.txt"
}

func loadShopFile() {
	path := shopFilePath()
	raw, err := os.ReadFile(path)
	if err != nil {
		return
	}
	known := make(map[string]bool, len(shopFileKeys))
	for _, key := range shopFileKeys {
		known[key] = true
	}
	loaded := 0
	for _, line := range strings.Split(string(raw), "\n") {
		line = strings.TrimSpace(line)
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		key, value, ok := strings.Cut(line, "=")
		if !ok {
			continue
		}
		key = strings.TrimSpace(key)
		value = strings.TrimSpace(value)
		if !known[key] || value == "" {
			continue
		}
		if os.Getenv(key) == "" {
			os.Setenv(key, value)
			loaded++
		}
	}
	if loaded > 0 {
		log.Printf("shop config: loaded %d setting(s) from %s", loaded, path)
	}
}

// The public URL can arrive after startup — the Windows status
// board posts the tunnel address once cloudflared prints it — so
// it is guarded, and setting it (re)registers the PayOS webhook.
func (r *relay) publicURLGet() string {
	r.publicURLMu.RLock()
	defer r.publicURLMu.RUnlock()
	return r.publicURL
}

func publicURLFilePath() string {
	if configured := os.Getenv("ANT_WEB_PUBLIC_URL_FILE"); configured != "" {
		return configured
	}
	if exe, err := os.Executable(); err == nil {
		return filepath.Join(filepath.Dir(exe), "ant-public-url.txt")
	}
	return "ant-public-url.txt"
}

// loadPersistedPublicURL returns the last public URL the status
// board told this relay, saved by setPublicURL. The board only
// posts when the tunnel address changes, and the named tunnel's
// address never changes — so without this, every exe restart lost
// the URL and silently disabled online payment (paypalEnabled
// requires it) until the board happened to post again.
func loadPersistedPublicURL() string {
	raw, err := os.ReadFile(publicURLFilePath())
	if err != nil {
		return ""
	}
	url := strings.TrimSuffix(strings.TrimSpace(string(raw)), "/")
	if !strings.HasPrefix(url, "https://") || len(url) <= len("https://") ||
		strings.ContainsAny(url, " \t\"'<>") {
		return ""
	}
	return url
}

func (r *relay) setPublicURL(url string) {
	r.publicURLMu.Lock()
	r.publicURL = url
	r.publicURLMu.Unlock()
	if url != "" {
		if err := writeFileSync(publicURLFilePath(), []byte(url+"\n"), 0o600); err != nil {
			log.Printf("public URL: could not persist %s: %v", url, err)
		}
	}
	if r.payos != nil && url != "" {
		go func() {
			webhook := url + "/api/payos/webhook"
			if err := r.payos.confirmWebhook(webhook); err != nil {
				log.Printf("PayOS webhook confirm for %s failed: %v", webhook, err)
			} else {
				log.Printf("PayOS webhook confirmed: %s", webhook)
			}
		}()
	}
	if r.paypal != nil && url != "" && r.paypal.webhookID == "" {
		go func() {
			webhook := url + "/api/paypal/webhook"
			if err := r.paypal.ensureWebhook(webhook); err != nil {
				log.Printf("PayPal webhook setup for %s failed: %v (polling still fulfills)", webhook, err)
			} else {
				log.Printf("PayPal webhook active: %s", webhook)
			}
		}()
	}
}

// adminSetPublicURL lets the operator's tooling tell the relay its
// current public address, which online payment needs for return
// URLs and the PayOS webhook registration.
func (r *relay) adminSetPublicURL(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
		http.Error(w, "admin key rejected", http.StatusUnauthorized)
		return
	}
	var body struct {
		URL string `json:"url"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	url := strings.TrimSuffix(strings.TrimSpace(body.URL), "/")
	if !strings.HasPrefix(url, "https://") || len(url) <= len("https://") ||
		strings.ContainsAny(url, " \t\"'<>") {
		http.Error(w, "invalid url", http.StatusBadRequest)
		return
	}
	r.setPublicURL(url)
	writeJSON(w, http.StatusOK, map[string]any{"publicUrl": url, "shopOnline": r.shopEnabled()})
}
