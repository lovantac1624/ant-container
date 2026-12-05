package main

import (
	"net/http"
	"strings"
	"testing"
	"time"
)

// The admin split: once a separate admin key exists, the publisher key
// (which lives on the phone) no longer opens admin, while the app's own
// endpoints keep accepting it. Without an admin key, the legacy
// single-key behavior is unchanged.
func TestAdminKeySplit(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()

	// Legacy mode: no admin key configured, publisher opens admin.
	roomRequest(t, h, "GET", "/api/admin/keys", r.publisherKey, "", nil, http.StatusOK)

	r.adminKey = "admin-secret-admin-secret-admin-secret"
	roomRequest(t, h, "GET", "/api/admin/keys", r.publisherKey, "", nil, http.StatusUnauthorized)
	roomRequest(t, h, "GET", "/api/admin/keys", r.adminKey, "", nil, http.StatusOK)
	roomRequest(t, h, "GET", "/api/admin/overview", r.publisherKey, "", nil, http.StatusUnauthorized)
	roomRequest(t, h, "GET", "/api/admin/overview", r.adminKey, "", nil, http.StatusOK)

	// The app's endpoints still belong to the publisher key alone.
	roomRequest(t, h, "POST", "/api/sessions", r.adminKey, "", nil, http.StatusUnauthorized)
	w := roomRequest(t, h, "POST", "/api/sessions", r.publisherKey, "", nil, http.StatusCreated)
	_ = decodeBody(t, w)

	// The region list serves both operators.
	roomRequest(t, h, "GET", "/api/regions", r.publisherKey, "", nil, http.StatusOK)
	roomRequest(t, h, "GET", "/api/regions", r.adminKey, "", nil, http.StatusOK)
	roomRequest(t, h, "GET", "/api/regions", "nobody", "", nil, http.StatusUnauthorized)
}

// The buyer hub embeds the control page in same-origin iframes, so the
// security headers must allow self-framing; 'none' here silently blanks
// every hub tile while the top-level page keeps working.
func TestControlPageAllowsSelfFraming(t *testing.T) {
	r := keyRelay(t)
	w := roomRequest(t, r.handler(), "GET", "/", "", "", nil, http.StatusOK)
	if csp := w.Header().Get("Content-Security-Policy"); !strings.Contains(csp, "frame-src 'self'") {
		t.Fatalf("Content-Security-Policy = %q, want frame-src 'self' (the key hub embeds control tiles)", csp)
	}
	if csp := w.Header().Get("Content-Security-Policy"); !strings.Contains(csp, "frame-ancestors 'self'") {
		t.Fatalf("Content-Security-Policy = %q, want frame-ancestors 'self'", csp)
	}
}

// The host-liveness gate: a standing session whose host app has stopped
// polling counts as offline for claims and key info, so buyers are told
// the machine is off instead of pairing with a dead peer until the
// session TTL runs out. A host that never polled gates nothing.
func TestHostStaleGate(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 10 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	sessionID, _ := liveRoom(t, r, h, 15)
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{15}, "days": 1}, http.StatusCreated)
	formatted := decodeBody(t, w)["key"].(string)

	// Never polled: the claim works (older app / link not up yet).
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)

	// The host polls once, then its link goes silent past the stale
	// window — but the session itself was just created on the
	// signaling path, so the link's silence alone must not gate the
	// region: the two connections fail independently.
	roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusNoContent)
	r.hostMu.Lock()
	r.hostLinkFor(defaultHostID).seen = time.Now().Add(-hostStaleWindow - time.Minute)
	r.hostMu.Unlock()
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/info", "", "", nil, http.StatusOK)
	regions := decodeBody(t, w)["regions"].([]any)
	if regions[0].(map[string]any)["live"] != true {
		t.Fatalf("info regions = %v, want the region live while its session is freshly renewed", regions)
	}

	// Once the session's own host activity is also long gone, the
	// host has truly vanished and the region reads offline.
	r.mu.Lock()
	r.sessions[sessionID].hostActiveAt = time.Now().Add(-hostDeadWindow - time.Minute)
	r.mu.Unlock()
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/info", "", "", nil, http.StatusOK)
	regions = decodeBody(t, w)["regions"].([]any)
	if regions[0].(map[string]any)["live"] != false {
		t.Fatalf("info regions = %v, want the vanished host's region offline", regions)
	}

	// The host returns: the region is claimable again.
	r.hostMu.Lock()
	r.hostLinkFor(defaultHostID).seen = time.Now()
	r.hostMu.Unlock()
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)
}
