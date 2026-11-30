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
}

const (
	turnCredentialTTL = time.Hour
	turnRefreshAhead  = 10 * time.Minute
	turnAPITimeout    = 8 * time.Second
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
	defer t.mu.Unlock()
	if len(t.cached) > 0 && now.Before(t.expiresAt.Add(-turnRefreshAhead)) {
		return t.cached, true
	}
	generated, err := t.generate()
	if err != nil {
		log.Printf("TURN credential generation failed: %v", err)
		if len(t.cached) > 0 && now.Before(t.expiresAt) {
			return t.cached, true
		}
		return nil, false
	}
	t.cached = generated
	t.expiresAt = now.Add(turnCredentialTTL)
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

// selectTurnServers prefers the TURN-over-TLS endpoint, the path most likely
// to survive the firewalls between a cloud phone and a home browser. Without
// it, the credentialed servers are handed back as received.
func selectTurnServers(servers []iceServer) []iceServer {
	var fallback []iceServer
	for _, server := range servers {
		if server.Username == "" || server.Credential == "" {
			continue
		}
		fallback = append(fallback, server)
		for _, url := range server.URLs {
			if url == turnTLSEndpoint {
				return []iceServer{{URLs: []string{turnTLSEndpoint},
					Username: server.Username, Credential: server.Credential}}
			}
		}
	}
	return fallback
}
