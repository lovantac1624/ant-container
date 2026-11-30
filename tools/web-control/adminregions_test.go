package main

import (
	"net/http"
	"testing"
	"time"
)

// The operator's region board: the host app reports every region with
// its poll; the admin page lists them all with states and can queue
// open/close commands that the next poll delivers.
func TestAdminRegionsBoardAndCommands(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 15)

	// No report yet: the board knows region 15 only from its session,
	// and the host counts as offline.
	w := roomRequest(t, h, "GET", "/api/admin/regions", r.publisherKey, "", nil, http.StatusOK)
	board := decodeBody(t, w)
	if board["hostOnline"] != false {
		t.Fatalf("hostOnline = %v, want false before any poll", board["hostOnline"])
	}

	// The host polls with a state report: region 15 open, 16 closed.
	report := map[string]any{"regions": []map[string]any{
		{"id": 15, "name": "May 15", "open": true},
		{"id": 16, "name": "May 16", "open": false},
	}}
	roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", report, http.StatusNoContent)

	w = roomRequest(t, h, "GET", "/api/admin/regions", r.publisherKey, "", nil, http.StatusOK)
	board = decodeBody(t, w)
	if board["hostOnline"] != true {
		t.Fatalf("hostOnline = %v, want true after a poll", board["hostOnline"])
	}
	byRegion := map[float64]map[string]any{}
	for _, raw := range board["regions"].([]any) {
		entry := raw.(map[string]any)
		byRegion[entry["region"].(float64)] = entry
	}
	if got := byRegion[15]["state"]; got != "live" {
		t.Fatalf("region 15 state = %v, want live", got)
	}
	if got := byRegion[16]["state"]; got != "off" {
		t.Fatalf("region 16 state = %v, want off", got)
	}
	if got := byRegion[16]["name"]; got != "May 16" {
		t.Fatalf("region 16 name = %v, want the reported name", got)
	}

	// Close on the live region queues a command the next poll delivers.
	roomRequest(t, h, "POST", "/api/admin/regions/15/close", r.publisherKey, "", nil, http.StatusAccepted)
	w = roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusOK)
	poll := decodeBody(t, w)
	closes := poll["closeRegions"].([]any)
	if len(closes) != 1 || closes[0] != float64(15) {
		t.Fatalf("poll closeRegions = %v, want [15]", poll["closeRegions"])
	}

	// Open on the closed region queues the other way; closing an
	// already-off region is a no-op answer, not a command.
	roomRequest(t, h, "POST", "/api/admin/regions/16/open", r.publisherKey, "", nil, http.StatusAccepted)
	roomRequest(t, h, "POST", "/api/admin/regions/16/close", r.publisherKey, "", nil, http.StatusOK)
	w = roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusOK)
	poll = decodeBody(t, w)
	opens := poll["openRegions"].([]any)
	if len(opens) != 1 || opens[0] != float64(16) {
		t.Fatalf("poll openRegions = %v, want [16]", poll["openRegions"])
	}
	if got := poll["closeRegions"].([]any); len(got) != 0 {
		t.Fatalf("poll closeRegions = %v, want none queued by the no-op close", got)
	}

	// A bad region id is refused.
	roomRequest(t, h, "POST", "/api/admin/regions/99/open", r.publisherKey, "", nil, http.StatusBadRequest)
}
