package main

import (
	"crypto/hmac"
	"crypto/sha1" //nolint:gosec // HMAC-SHA1 is the coturn use-auth-secret scheme itself.
	"encoding/base64"
	"strconv"
	"time"
)

// coturnSource mints ephemeral credentials for a self-hosted coturn
// server running with use-auth-secret (the TURN REST API scheme):
// the username is the credentials' expiry as a unix timestamp and
// the password is base64(HMAC-SHA1(shared secret, username)).
// coturn validates the pair without any per-user database, and the
// shared secret itself never leaves the server — unlike static
// long-term TURN credentials, a leaked pair is useless after its
// expiry (one hour here, matching the Cloudflare source).
type coturnSource struct {
	host   string
	secret string
}

func newCoturnSource(host, secret string) *coturnSource {
	return &coturnSource{host: host, secret: secret}
}

// servers implements the same contract as turnSource.servers: the
// ICE configuration to hand a session, freshly minted each call.
func (c *coturnSource) servers(now time.Time) ([]iceServer, bool) {
	username := strconv.FormatInt(now.Add(turnCredentialTTL).Unix(), 10)
	mac := hmac.New(sha1.New, []byte(c.secret))
	mac.Write([]byte(username))
	credential := base64.StdEncoding.EncodeToString(mac.Sum(nil))
	return []iceServer{{
		URLs: []string{
			"turn:" + c.host + ":3478?transport=udp",
			"turn:" + c.host + ":3478?transport=tcp",
		},
		Username:   username,
		Credential: credential,
	}}, true
}
