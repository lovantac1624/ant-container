package main

import (
	"net/http"
	"net/http/httptest"
	"sync/atomic"
	"testing"
	"time"
)

func turnStub(t *testing.T, hits *atomic.Int32, status int, body string) *turnSource {
	t.Helper()
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		hits.Add(1)
		if r.Header.Get("Authorization") != "Bearer test-token" {
			t.Errorf("missing bearer token: %q", r.Header.Get("Authorization"))
		}
		w.WriteHeader(status)
		_, _ = w.Write([]byte(body))
	}))
	t.Cleanup(server.Close)
	source := newTurnSource("0123456789abcdef0123456789abcdef", "test-token")
	source.apiBase = server.URL
	return source
}

func TestTurnServersSelectTLSEndpoint(t *testing.T) {
	var hits atomic.Int32
	source := turnStub(t, &hits, http.StatusOK, `{"iceServers":{"urls":[
		"stun:stun.cloudflare.com:3478",
		"turn:turn.cloudflare.com:3478?transport=udp",
		"turns:turn.cloudflare.com:443?transport=tcp"],
		"username":"user","credential":"secret"}}`)
	servers, ok := source.servers(time.Now())
	if !ok || len(servers) != 1 {
		t.Fatalf("servers = %v, ok = %v", servers, ok)
	}
	// The TLS endpoint is offered first, but every other returned URL is
	// kept as an additional ICE path instead of being thrown away.
	if len(servers[0].URLs) != 3 || servers[0].URLs[0] != turnTLSEndpoint {
		t.Fatalf("urls = %v", servers[0].URLs)
	}
	if servers[0].Username != "user" || servers[0].Credential != "secret" {
		t.Fatalf("credentials = %q/%q", servers[0].Username, servers[0].Credential)
	}
}

func TestTurnServersArrayShapeAndCache(t *testing.T) {
	var hits atomic.Int32
	source := turnStub(t, &hits, http.StatusOK, `{"iceServers":[
		{"urls":["turn:turn.cloudflare.com:3478?transport=udp"],
		 "username":"user","credential":"secret"}]}`)
	now := time.Now()
	if _, ok := source.servers(now); !ok {
		t.Fatal("first call not ok")
	}
	if _, ok := source.servers(now.Add(time.Minute)); !ok {
		t.Fatal("cached call not ok")
	}
	if hits.Load() != 1 {
		t.Fatalf("API hits = %d, want 1 (cache)", hits.Load())
	}
}

func TestTurnServersFailureHasNoFallback(t *testing.T) {
	var hits atomic.Int32
	source := turnStub(t, &hits, http.StatusInternalServerError, `{}`)
	if _, ok := source.servers(time.Now()); ok {
		t.Fatal("expected ok=false when generation fails without a cache")
	}
}

func TestTurnServersStaleCacheSurvivesFailure(t *testing.T) {
	var hits atomic.Int32
	source := turnStub(t, &hits, http.StatusOK, `{"iceServers":[
		{"urls":["turns:turn.cloudflare.com:443?transport=tcp"],
		 "username":"user","credential":"secret"}]}`)
	now := time.Now()
	if _, ok := source.servers(now); !ok {
		t.Fatal("seed call not ok")
	}
	// Past the refresh-ahead window but before expiry: a failed refresh must
	// still serve the previous credentials.
	source.apiBase = "http://127.0.0.1:1"
	if _, ok := source.servers(now.Add(turnCredentialTTL - time.Minute)); !ok {
		t.Fatal("expected stale cache to be served before expiry")
	}
	if _, ok := source.servers(now.Add(turnCredentialTTL + time.Minute)); ok {
		t.Fatal("expected ok=false after the cached credentials expired")
	}
}
