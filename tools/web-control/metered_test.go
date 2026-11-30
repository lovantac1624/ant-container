package main

import (
	"net/http"
	"testing"
	"time"
)

// Metered keys sell play time: the budget only burns while a buyer holds
// a controller slot, settles into the key on disconnect and on renewal,
// and an exhausted budget refuses new claims while flagging live
// sessions so the host cuts them.
func TestMeteredKeyAccruesOnlyWhilePlaying(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	sessionID, hostToken := liveRoom(t, r, h, 9)
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}

	// Admin creates a metered key with 60 minutes of play time.
	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{9}, "minutes": 60, "metered": true}, http.StatusCreated)
	created := decodeBody(t, w)
	formatted := created["key"].(string)
	if created["metered"] != true ||
		created["budgetMs"] != float64((60*time.Minute).Milliseconds()) {
		t.Fatalf("created = %v, want a metered key with a 60m budget", created)
	}

	// The claim reports the full budget as remaining play time.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)
	claim := decodeBody(t, w)
	if claim["keyMetered"] != true ||
		claim["keyRemainingMs"] != float64((60*time.Minute).Milliseconds()) {
		t.Fatalf("claim = %v, want metered with 60m remaining", claim)
	}

	// 25 minutes of play, then the viewer leaves: the time settles into
	// the key instead of vanishing with the session.
	r.mu.Lock()
	r.find(sessionID).keySince = time.Now().Add(-25 * time.Minute)
	r.mu.Unlock()
	roomRequest(t, h, "DELETE", "/api/sessions/"+sessionID+"/viewer", controller, "", nil, http.StatusNoContent)
	entry, _ := r.keys.find(normalizeKey(formatted))
	if entry.UsedMs < (24*time.Minute).Milliseconds() || entry.UsedMs > (26*time.Minute).Milliseconds() {
		t.Fatalf("usedMs = %d, want ~25m settled", entry.UsedMs)
	}

	// Key info reports ~35 minutes left; time offline does not burn.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/info", "", "", nil, http.StatusOK)
	remaining := decodeBody(t, w)["keyRemainingMs"].(float64)
	if remaining < float64((34*time.Minute).Milliseconds()) || remaining > float64((36*time.Minute).Milliseconds()) {
		t.Fatalf("remaining = %v ms, want ~35m", remaining)
	}

	// A second session burns past the budget; the host's renewal settles
	// it and learns the key has lapsed.
	r.mu.Lock()
	s := r.find(sessionID)
	s.drainingSince = time.Now().Add(-time.Minute) // skip the drain window
	r.mu.Unlock()
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)
	r.mu.Lock()
	r.find(sessionID).keySince = time.Now().Add(-40 * time.Minute)
	r.mu.Unlock()
	w = roomRequest(t, h, "POST", "/api/sessions/"+sessionID+"/renew", hostToken, "", nil, http.StatusOK)
	if decodeBody(t, w)["controllerExpired"] != true {
		t.Fatal("renew did not flag the exhausted metered key")
	}

	// Once exhausted, fresh claims are refused outright.
	roomRequest(t, h, "DELETE", "/api/sessions/"+sessionID+"/viewer", controller, "", nil, http.StatusNoContent)
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusForbidden)
}

// A buyer page that re-claims in place (its retry path) must bank the
// outgoing claim's play time: resetting the metered clock without
// settling would hand out up to a renew interval of free play per
// re-claim.
func TestMeteredReclaimSettlesAccruedTime(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	sessionID, _ := liveRoom(t, r, h, 9)
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{9}, "minutes": 60, "metered": true}, http.StatusCreated)
	formatted := decodeBody(t, w)["key"].(string)

	claim := func() map[string]any {
		w := roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
			map[string]any{"controller": controller}, http.StatusOK)
		return decodeBody(t, w)
	}
	if got := claim()["keyRemainingMs"]; got != float64((60 * time.Minute).Milliseconds()) {
		t.Fatalf("first claim remaining = %v, want the full 60m", got)
	}

	// Ten minutes of play pass, then the page re-claims with the same
	// controller token: the ten minutes settle into the key.
	r.mu.Lock()
	r.find(sessionID).keySince = time.Now().Add(-10 * time.Minute)
	r.mu.Unlock()
	if got := claim()["keyRemainingMs"]; got != float64((50 * time.Minute).Milliseconds()) {
		t.Fatalf("re-claim remaining = %v, want 50m after settling 10m", got)
	}
	entry, _ := r.keys.find(normalizeKey(formatted))
	if entry.UsedMs != (10 * time.Minute).Milliseconds() {
		t.Fatalf("usedMs = %d, want exactly the settled 10m", entry.UsedMs)
	}
}
