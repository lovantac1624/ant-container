package main

import (
	"crypto/hmac"
	"crypto/sha1" //nolint:gosec // The coturn scheme is HMAC-SHA1 by definition.
	"encoding/base64"
	"strconv"
	"testing"
	"time"
)

// The coturn source must mint credentials coturn's use-auth-secret
// validation accepts: username = expiry unix time, credential =
// base64(HMAC-SHA1(secret, username)), on the standard ports.
func TestCoturnSourceMintsVerifiableCredentials(t *testing.T) {
	const secret = "test-shared-secret"
	src := newCoturnSource("turn.example.com", secret)
	now := time.Unix(1_800_000_000, 0)
	servers, ok := src.servers(now)
	if !ok || len(servers) != 1 {
		t.Fatalf("servers = %v, %v; want one entry", servers, ok)
	}
	entry := servers[0]
	wantExpiry := now.Add(turnCredentialTTL).Unix()
	if entry.Username != strconv.FormatInt(wantExpiry, 10) {
		t.Fatalf("username = %q, want expiry %d", entry.Username, wantExpiry)
	}
	mac := hmac.New(sha1.New, []byte(secret))
	mac.Write([]byte(entry.Username))
	wantCredential := base64.StdEncoding.EncodeToString(mac.Sum(nil))
	if entry.Credential != wantCredential {
		t.Fatalf("credential = %q, want %q", entry.Credential, wantCredential)
	}
	wantURLs := []string{
		"turn:turn.example.com:3478?transport=udp",
		"turn:turn.example.com:3478?transport=tcp",
	}
	if len(entry.URLs) != len(wantURLs) {
		t.Fatalf("urls = %v, want %v", entry.URLs, wantURLs)
	}
	for i, url := range wantURLs {
		if entry.URLs[i] != url {
			t.Fatalf("urls = %v, want %v", entry.URLs, wantURLs)
		}
	}
	if !validICE(servers) {
		t.Fatalf("minted servers fail validICE: %v", servers)
	}
	// A different secret must not verify against these credentials.
	other := hmac.New(sha1.New, []byte("another-secret"))
	other.Write([]byte(entry.Username))
	if base64.StdEncoding.EncodeToString(other.Sum(nil)) == entry.Credential {
		t.Fatal("credential does not depend on the shared secret")
	}
}
