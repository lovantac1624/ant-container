package main

import (
	"net/http"
	"testing"
	"time"
)

// Display truth follows the host link: while the phone polls, a live
// machine reads live/free; once the link has been silent past the
// online window, both boards show every machine off at once, even
// though the standing session itself would still count as claimable
// (it is kept for claiming through brief app restarts, not for
// display).
func TestBoardsShowAllOffWhenHostGoesSilent(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 15)
	report := map[string]any{"regions": []map[string]any{
		{"id": 15, "name": "May 15", "open": true},
	}}
	roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", report, http.StatusNoContent)

	w := roomRequest(t, h, "GET", "/api/admin/regions", r.publisherKey, "", nil, http.StatusOK)
	board := decodeBody(t, w)
	if board["hostOnline"] != true {
		t.Fatalf("hostOnline = %v, want true while the phone polls", board["hostOnline"])
	}
	if got := board["regions"].([]any)[0].(map[string]any)["state"]; got != "live" {
		t.Fatalf("admin region 15 state = %v, want live", got)
	}
	w = roomRequest(t, h, "GET", "/api/status", "", "", nil, http.StatusOK)
	status := decodeBody(t, w)
	if got := status["regions"].([]any)[0].(map[string]any)["state"]; got != "free" {
		t.Fatalf("public region 15 state = %v, want free", got)
	}

	// The phone dies: no poll for five minutes.
	r.hostMu.Lock()
	r.hostLinkFor(defaultHostID).seen = time.Now().Add(-5 * time.Minute)
	r.hostMu.Unlock()

	w = roomRequest(t, h, "GET", "/api/admin/regions", r.publisherKey, "", nil, http.StatusOK)
	board = decodeBody(t, w)
	if board["hostOnline"] != false {
		t.Fatalf("hostOnline = %v, want false after silence", board["hostOnline"])
	}
	if got := board["regions"].([]any)[0].(map[string]any)["state"]; got != "off" {
		t.Fatalf("admin region 15 state = %v, want off after silence", got)
	}
	w = roomRequest(t, h, "GET", "/api/status", "", "", nil, http.StatusOK)
	status = decodeBody(t, w)
	if status["hostOnline"] != false {
		t.Fatalf("public hostOnline = %v, want false after silence", status["hostOnline"])
	}
	if got := status["regions"].([]any)[0].(map[string]any)["state"]; got != "off" {
		t.Fatalf("public region 15 state = %v, want off after silence", got)
	}
}
