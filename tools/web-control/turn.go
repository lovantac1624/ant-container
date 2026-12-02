package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"sync"
	"time"
)

// turnProvider is the ICE source currentICE consults before the
// static configuration: Cloudflare's generated credentials, or a
// self-hosted coturn's minted ones.
type turnProvider interface {
	servers(now time.Time) ([]iceServer, bool)
}

// turnSource generates short-lived Cloudflare Realtime TURN credentials and
// caches them, so a long-running relay never hands out expired ICE servers.
// Cloudflare credentials live for the requested TTL (one hour here); the
// cache refreshes ahead of expiry, and a failed refresh keeps serving the
// previous credentials until they actually lapse.
type turnSource struct {
	keyID    string
	apiToken string
	apiBase  string
	client   *http.Client

	mu        sync.Mutex
	cached    []iceServer
	expiresAt time.Time
	retryAt   time.Time
}

const (
	turnCredentialTTL  = time.Hour
	turnRefreshAhead   = 10 * time.Minute
	turnAPITimeout     = 8 * time.Second
	turnFailureBackoff = 30 * time.Second
)

func newTurnSource(keyID, apiToken string) *turnSource {
	return &turnSource{
		keyID: keyID, apiToken: apiToken,
		apiBase: "https://rtc.live.cloudflare.com",
		client:  &http.Client{Timeout: turnAPITimeout},
	}
}

// servers returns generated TURN servers, or ok=false when none are usable
// yet (the caller then falls back to the static ICE configuration).
func (t *turnSource) servers(now time.Time) ([]iceServer, bool) {
	t.mu.Lock()
	if len(t.cached) > 0 && now.Before(t.expiresAt.Add(-turnRefreshAhead)) {
		cached := t.cached
		t.mu.Unlock()
		return cached, true
	}
	if now.Before(t.retryAt) {
		// A recent generation failure: serve the still-valid cache
		// instead of making every caller wait on Cloudflare again.
		cached, ok := t.cached, len(t.cached) > 0 && now.Before(t.expiresAt)
		t.mu.Unlock()
		if ok {
			return cached, true
		}
		return nil, false
	}
	// Generate WITHOUT the mutex: the HTTP call can take seconds, and
	// holding the lock would serialize (and stall) every create/claim
	// behind one slow dependency.
	t.mu.Unlock()
	generated, err := t.generate()
	t.mu.Lock()
	defer t.mu.Unlock()
	if err != nil {
		log.Printf("TURN credential generation failed: %v", err)
		t.retryAt = now.Add(turnFailureBackoff)
		if len(t.cached) > 0 && now.Before(t.expiresAt) {
			return t.cached, true
		}
		return nil, false
	}
	t.cached = generated
	t.expiresAt = now.Add(turnCredentialTTL)
	t.retryAt = time.Time{}
	log.Printf("TURN credentials refreshed; %d ICE server(s), valid for %s", len(generated), turnCredentialTTL)
	return t.cached, true
}

func (t *turnSource) generate() ([]iceServer, error) {
	body, err := json.Marshal(map[string]any{"ttl": int(turnCredentialTTL / time.Second)})
	if err != nil {
		return nil, err
	}
	url := fmt.Sprintf("%s/v1/turn/keys/%s/credentials/generate-ice-servers", t.apiBase, t.keyID)
	req, err := http.NewRequest(http.MethodPost, url, bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Authorization", "Bearer "+t.apiToken)
	req.Header.Set("Content-Type", "application/json")
	resp, err := t.client.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK && resp.StatusCode != http.StatusCreated {
		return nil, fmt.Errorf("Cloudflare returned %s", resp.Status)
	}
	raw, err := io.ReadAll(io.LimitReader(resp.Body, 64<<10))
	if err != nil {
		return nil, err
	}
	parsed, err := parseTurnResponse(raw)
	if err != nil {
		return nil, err
	}
	selected := selectTurnServers(parsed)
	if len(selected) == 0 || !validICE(selected) {
		return nil, fmt.Errorf("Cloudflare response had no usable TURN endpoint")
	}
	return selected, nil
}

// The generate-ice-servers response carries iceServers as one object or as
// an array depending on the key configuration; accept both.
func parseTurnResponse(raw []byte) ([]iceServer, error) {
	var envelope struct {
		IceServers json.RawMessage `json:"iceServers"`
	}
	if err := json.Unmarshal(raw, &envelope); err != nil {
		return nil, err
	}
	var many []iceServer
	if err := json.Unmarshal(envelope.IceServers, &many); err == nil && len(many) > 0 {
		return many, nil
	}
	var one iceServer
	if err := json.Unmarshal(envelope.IceServers, &one); err == nil && len(one.URLs) > 0 {
		return []iceServer{one}, nil
	}
	return nil, fmt.Errorf("response had no iceServers")
}

const turnTLSEndpoint = "turns:turn.cloudflare.com:443?transport=tcp"

// selectTurnServers orders the credentialed servers so the TURN-over-TLS
// endpoint is offered first, the path most likely to survive the firewalls
// between a cloud phone and a home browser, while keeping every other
// endpoint Cloudflare returned as additional ICE paths. It used to hand
// out ONLY the TLS endpoint; when that single path failed, viewers had
// no other candidate to try and every connection died in ICE CHECKING
// (seen live 2026-12-02: five attempts in a row, FAILED at +15 s, zero
// frames, while the same setup had streamed fine hours earlier).
func selectTurnServers(servers []iceServer) []iceServer {
	var first []iceServer
	var rest []iceServer
	for _, server := range servers {
		if server.Username == "" || server.Credential == "" {
			continue
		}
		urls := make([]string, 0, len(server.URLs))
		hasTLS := false
		for _, url := range server.URLs {
			if url == turnTLSEndpoint {
				hasTLS = true
				continue
			}
			urls = append(urls, url)
		}
		if hasTLS {
			server.URLs = append([]string{turnTLSEndpoint}, urls...)
			first = append(first, server)
		} else {
			rest = append(rest, server)
		}
	}
	return append(first, rest...)
}
