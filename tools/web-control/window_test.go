package main

import (
	"net/http"
	"testing"
	"time"
)

// Windowed keys: claims and remote opens only work inside the daily
// window (server-local minutes of day). Key info still answers outside
// the window so the buyer page can say when the key works, and the
// renewal liveness check closes with the window.
func TestWindowedKey(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	sessionID, hostToken := liveRoom(t, r, h, 11)
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	now := time.Now()
	mins := now.Hour()*60 + now.Minute()
	at := func(delta int) int { return (mins + delta + 1440) % 1440 }

	// A degenerate window is refused.
	roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{11}, "days": 1, "windowStart": 600, "windowEnd": 600},
		http.StatusBadRequest)

	// A window covering now: claim and renewal work.
	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{11}, "days": 1, "windowStart": at(-30), "windowEnd": at(30)},
		http.StatusCreated)
	inside := decodeBody(t, w)
	insideKey := inside["key"].(string)
	if inside["windowStartMin"] != float64(at(-30)) {
		t.Fatalf("created = %v, want the window stored", inside)
	}
	w = roomRequest(t, h, "POST", "/api/keys/"+insideKey+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)
	if decodeBody(t, w)["windowEndsAt"] == nil {
		t.Fatal("claim did not report the window end")
	}
	w = roomRequest(t, h, "POST", "/api/sessions/"+sessionID+"/renew", hostToken, "", nil, http.StatusOK)
	if decodeBody(t, w)["controllerExpired"] == true {
		t.Fatal("renew flagged a key still inside its window")
	}
	roomRequest(t, h, "DELETE", "/api/sessions/"+sessionID+"/viewer", controller, "", nil, http.StatusNoContent)

	// A window that starts in two hours: claims and opens are refused,
	// info still answers and reports the window as inactive, and the key
	// no longer counts as live.
	w = roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{11}, "days": 1, "windowStart": at(120), "windowEnd": at(180)},
		http.StatusCreated)
	later := decodeBody(t, w)
	laterKey := later["key"].(string)
	laterID := later["id"].(string)
	roomRequest(t, h, "POST", "/api/keys/"+laterKey+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusForbidden)
	roomRequest(t, h, "POST", "/api/keys/"+laterKey+"/open", "", "",
		map[string]any{"region": 11}, http.StatusForbidden)
	w = roomRequest(t, h, "POST", "/api/keys/"+laterKey+"/info", "", "", nil, http.StatusOK)
	window, ok := decodeBody(t, w)["window"].(map[string]any)
	if !ok || window["active"] != false {
		t.Fatalf("info window = %v, want present and inactive", window)
	}
	if r.keys.live(laterID) {
		t.Fatal("key outside its window still counts as live")
	}
}
