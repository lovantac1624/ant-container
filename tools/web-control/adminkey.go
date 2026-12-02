package main

import (
	"log"
	"net/http"
	"os"
	"path/filepath"
	"strings"
)

// The admin key is a separate credential for the shop-admin endpoints
// (customer keys, overview, usage, export). The publisher key lives on
// the phone and in the Windows scripts, so it should not also be the
// key that can mint and revoke the product being sold. Resolution:
// ANT_WEB_ADMIN_KEY when set, else the ant-admin.txt file next to the
// executable, generated on first run so a fresh install is split by
// default with zero configuration.

func defaultAdminKeyPath() string {
	if configured := os.Getenv("ANT_WEB_ADMIN_FILE"); configured != "" {
		return configured
	}
	if exe, err := os.Executable(); err == nil {
		return filepath.Join(filepath.Dir(exe), "ant-admin.txt")
	}
	return "ant-admin.txt"
}

func validAdminKey(key string) bool {
	return len(key) >= 24 && !strings.ContainsAny(key, " \t\r\n")
}

func resolveAdminKey() string {
	if configured := os.Getenv("ANT_WEB_ADMIN_KEY"); configured != "" {
		if validAdminKey(configured) {
			return configured
		}
		log.Printf("Admin key: ANT_WEB_ADMIN_KEY is too short or contains whitespace; ignoring it")
	}
	path := defaultAdminKeyPath()
	if raw, err := os.ReadFile(path); err == nil {
		if key := strings.TrimSpace(string(raw)); validAdminKey(key) {
			return key
		}
	}
	key, err := newToken(32)
	if err != nil {
		log.Printf("Admin key: cannot generate one (%v); admin stays on the publisher key", err)
		return ""
	}
	if err := writeFileSync(path, []byte(key+"\n"), 0o600); err != nil {
		log.Printf("Admin key: cannot save %s (%v); admin stays on the publisher key for this run", path, err)
		return ""
	}
	log.Printf("Admin key: generated and saved to %s — log in at /admin with it; the publisher key no longer opens admin", path)
	return key
}

// adminAuthorized reports whether the request carries the admin
// credential. With a separate admin key configured it is the only way
// in; without one, the legacy single-key setup applies and the
// publisher key opens admin as before.
func (r *relay) adminAuthorized(q *http.Request) bool {
	if r.adminKey != "" {
		return tokenMatches(r.adminKey, q)
	}
	return tokenMatches(r.publisherKey, q)
}
