package main

import (
	"net/http"
	"testing"
	"time"
)

// forceExpire moves a stored key's expiry into the past, as if its
// rental had just run out.
func forceExpire(r *relay, id string, ago time.Duration) {
	r.keys.mu.Lock()
	defer r.keys.mu.Unlock()
	if entry, ok := r.keys.byID[id]; ok {
		entry.ExpiresAt = time.Now().Add(-ago)
	}
}

func cleanupPending(r *relay, region int) (wipeRequest, bool) {
	r.mu.Lock()
	defer r.mu.Unlock()
	pw, ok := r.pendingWipe[mainMachine(region)]
	return pw, ok
}

// When a key's rental ends, its machines are wiped for the next
// buyer without waiting for a claim: expiry (after a renewal grace),
// revoke and delete all queue the cleanup; an extend that revives
// the key calls it off.
func TestExpirySweepQueuesCleanupWipe(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 3)
	controller, _ := newToken(32)

	entry, err := r.keys.create([]machineID{mainMachine(3)}, "", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	roomRequest(t, h, "POST", "/api/keys/"+formatKey(entry.Key)+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)
	releaseController(r, 3)
	if owner := r.regions.ownerOf(mainMachine(3)); owner != entry.ID {
		t.Fatalf("owner = %q, want the claiming key", owner)
	}

	// Just expired: inside the renewal grace, no cleanup yet.
	forceExpire(r, entry.ID, time.Minute)
	r.mu.Lock()
	r.sweepEndedKeysLocked(time.Now())
	r.mu.Unlock()
	if _, ok := cleanupPending(r, 3); ok {
		t.Fatal("cleanup wipe queued inside the renewal grace")
	}

	// Past the grace: the sweep queues a cleanup wipe (empty keyID),
	// the host poll delivers it, and the ack clears the ownership.
	forceExpire(r, entry.ID, time.Hour)
	r.mu.Lock()
	r.sweepEndedKeysLocked(time.Now())
	r.mu.Unlock()
	pw, ok := cleanupPending(r, 3)
	if !ok || pw.keyID != "" {
		t.Fatalf("pending wipe = %+v, %v; want a cleanup wipe", pw, ok)
	}
	w := roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusOK)
	if wipes := decodeBody(t, w)["wipeRegions"].([]any); len(wipes) != 1 || wipes[0] != float64(3) {
		t.Fatalf("poll wipeRegions = %v, want [3]", wipes)
	}
	roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "",
		map[string]any{"wipedRegions": []int{3}}, http.StatusNoContent)
	if owner := r.regions.ownerOf(mainMachine(3)); owner != "" {
		t.Fatalf("owner after cleanup ack = %q, want empty", owner)
	}
}

// Extending a lapsed key back to life cancels its queued cleanup
// wipe: the poll delivers a cancellation, not the wipe.
func TestExtendCancelsCleanupWipe(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 3)
	controller, _ := newToken(32)

	entry, err := r.keys.create([]machineID{mainMachine(3)}, "", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	roomRequest(t, h, "POST", "/api/keys/"+formatKey(entry.Key)+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)
	releaseController(r, 3)
	forceExpire(r, entry.ID, time.Hour)
	r.mu.Lock()
	r.sweepEndedKeysLocked(time.Now())
	r.mu.Unlock()
	if _, ok := cleanupPending(r, 3); !ok {
		t.Fatal("no cleanup wipe queued before extend")
	}

	roomRequest(t, h, "POST", "/api/admin/keys/"+entry.ID+"/extend", r.publisherKey, "",
		map[string]any{"days": 1}, http.StatusOK)
	if _, ok := cleanupPending(r, 3); ok {
		t.Fatal("cleanup wipe still pending after the key was revived")
	}
	w := roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusOK)
	poll := decodeBody(t, w)
	if cancels := poll["cancelWipeRegions"].([]any); len(cancels) != 1 || cancels[0] != float64(3) {
		t.Fatalf("poll cancelWipeRegions = %v, want [3]", cancels)
	}
	if wipes := poll["wipeRegions"].([]any); len(wipes) != 0 {
		t.Fatalf("poll wipeRegions = %v, want none after cancellation", wipes)
	}
	// And the revived key claims its machine with its data intact:
	// no gate, straight in.
	roomRequest(t, h, "POST", "/api/keys/"+formatKey(entry.Key)+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)
}

// Revoking a key queues the cleanup wipe immediately (no grace):
// the rental was ended deliberately.
func TestRevokeQueuesCleanupWipe(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 3)
	controller, _ := newToken(32)

	entry, err := r.keys.create([]machineID{mainMachine(3)}, "", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	roomRequest(t, h, "POST", "/api/keys/"+formatKey(entry.Key)+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)
	releaseController(r, 3)

	roomRequest(t, h, "POST", "/api/admin/keys/"+entry.ID+"/revoke", r.publisherKey, "",
		map[string]any{}, http.StatusOK)
	pw, ok := cleanupPending(r, 3)
	if !ok || pw.keyID != "" {
		t.Fatalf("pending wipe after revoke = %+v, %v; want a cleanup wipe", pw, ok)
	}
}

// The public status marks a machine covered by an active key as
// rented — bought, whether or not its buyer is playing right now.
func TestPublicStatusShowsRentedMachines(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 6)
	if _, err := r.regions.codeFor(mainMachine(5), "May Nam"); err != nil {
		t.Fatal(err)
	}
	entry, err := r.keys.create([]machineID{mainMachine(5)}, "", time.Hour)
	if err != nil {
		t.Fatal(err)
	}

	states := func() map[int]string {
		w := roomRequest(t, h, "GET", "/api/status", "", "", nil, http.StatusOK)
		out := map[int]string{}
		for _, raw := range decodeBody(t, w)["regions"].([]any) {
			e := raw.(map[string]any)
			out[int(e["region"].(float64))] = e["state"].(string)
		}
		return out
	}
	if got := states(); got[5] != "rented" || got[6] != "free" {
		t.Fatalf("states = %v, want 5 rented and 6 free", got)
	}
	if _, ok := r.keys.revoke(entry.ID); !ok {
		t.Fatal("revoke failed")
	}
	if got := states(); got[5] != "off" || got[6] != "free" {
		t.Fatalf("states after revoke = %v, want 5 off and 6 free", got)
	}
}
