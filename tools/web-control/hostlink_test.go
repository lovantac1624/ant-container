package main

import (
	"net/http"
	"testing"
	"time"
)

// The host link: the app long-polls for open commands; a buyer whose key
// covers a closed region can queue one, and only then.
func TestHostLinkOpenRegion(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 20)

	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{20, 21}, "days": 1}, http.StatusCreated)
	formatted := decodeBody(t, w)["key"].(string)

	// The poll is the phone's channel: publisher key only.
	roomRequest(t, h, "POST", "/api/host/poll", "", "", nil, http.StatusUnauthorized)

	// No host has polled yet: the phone counts as unreachable and the key
	// info says so.
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/open", "", "",
		map[string]any{"region": 21}, http.StatusServiceUnavailable)
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/info", "", "", nil, http.StatusOK)
	if info := decodeBody(t, w); info["hostOnline"] != false {
		t.Fatalf("hostOnline = %v, want false before any poll", info["hostOnline"])
	}

	// An idle poll answers 204 (poll again) and marks the host reachable.
	roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusNoContent)
	if !r.hostOnline() {
		t.Fatal("host not online after a poll")
	}

	// Opening a covered, closed region queues a command (202); the next
	// poll delivers it exactly once.
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/open", "", "",
		map[string]any{"region": 21}, http.StatusAccepted)
	w = roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusOK)
	poll := decodeBody(t, w)
	regions := poll["openRegions"].([]any)
	if len(regions) != 1 || regions[0] != float64(21) {
		t.Fatalf("poll openRegions = %v, want [21]", poll["openRegions"])
	}
	roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusNoContent)

	// A region the key does not cover is refused, and a live region needs
	// no opening at all.
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/open", "", "",
		map[string]any{"region": 7}, http.StatusBadRequest)
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/open", "", "",
		map[string]any{"region": 20}, http.StatusOK)
	if state := decodeBody(t, w)["state"]; state != "live" {
		t.Fatalf("open live region state = %v, want live", state)
	}
}
