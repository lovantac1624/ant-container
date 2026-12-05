package main

import (
	"net/http"
	"testing"
	"time"
)

// Sticky floating holds: an assigned machine stays the key's for its
// whole lifetime — far past the old 3-minute reservation grace — and
// is released only when the key itself lapses.
// secondKeyForRegion mints the next renter's key straight from the
// store. The admin endpoint refuses a second live key for a machine
// that already has one, but the handover flow itself starts from two
// existing keys, so these tests create the second one directly.
func secondKeyForRegion(t *testing.T, r *relay, region int) string {
	t.Helper()
	entry, err := r.keys.create([]machineID{mainMachine(region)}, "B", 24*time.Hour)
	if err != nil {
		t.Fatalf("create second key: %v", err)
	}
	return formatKey(entry.Key)
}

func TestFloatingHoldIsStickyForKeyLifetime(t *testing.T) {
	r := keyRelay(t)
	key, err := r.keys.createFloating(1, "", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	if _, ok := r.keys.addAssigned(key.ID, mainMachine(4), time.Now()); !ok {
		t.Fatal("addAssigned failed")
	}
	entry, ok := r.keys.find(normalizeKey(key.Key))
	if !ok {
		t.Fatal("key not found")
	}
	r.mu.Lock()
	held := r.floatingHeldLocked(entry, time.Now().Add(50*time.Minute))
	r.mu.Unlock()
	if len(held) != 1 || held[0] != mainMachine(4) {
		t.Fatalf("held after 50 minutes = %v, want [main:4]", held)
	}
	r.mu.Lock()
	held = r.floatingHeldLocked(entry, time.Now().Add(2*time.Hour))
	r.mu.Unlock()
	if len(held) != 0 {
		t.Fatalf("held after expiry = %v, want none", held)
	}
}

// releaseController simulates a buyer closing their page: the claim
// ends but the standing session (and the machine) stays up.
func releaseController(r *relay, region int) {
	r.mu.Lock()
	defer r.mu.Unlock()
	if s := r.machineSessionLocked(mainMachine(region)); s != nil {
		s.controller = ""
	}
}

func pendingWipeFor(r *relay, region int) bool {
	r.mu.Lock()
	defer r.mu.Unlock()
	_, ok := r.pendingWipe[mainMachine(region)]
	return ok
}

// Handover wipe, bound keys: key B claiming a machine whose game data
// belongs to key A waits while the host wipes; only the host's
// acknowledgement opens the gate, and B then owns the machine.
func TestHandoverWipeGatesClaimUntilAck(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 3)
	controllerA, _ := newToken(32)
	controllerB, _ := newToken(32)

	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 3, "days": 1, "note": "A"}, http.StatusCreated)
	keyA := decodeBody(t, w)["key"].(string)
	keyB := secondKeyForRegion(t, r, 3)

	// A plays, then leaves. The machine's data is now A's.
	roomRequest(t, h, "POST", "/api/keys/"+keyA+"/claim", "", "",
		map[string]any{"controller": controllerA}, http.StatusOK)
	releaseController(r, 3)

	// B's claim is gated (404) and the wipe is queued for the host.
	roomRequest(t, h, "POST", "/api/keys/"+keyB+"/claim", "", "",
		map[string]any{"controller": controllerB}, http.StatusNotFound)
	if !pendingWipeFor(r, 3) {
		t.Fatal("no pending wipe after B claimed A's machine")
	}

	// The next host poll delivers the wipe command.
	w = roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusOK)
	wipes := decodeBody(t, w)["wipeRegions"].([]any)
	if len(wipes) != 1 || wipes[0] != float64(3) {
		t.Fatalf("poll wipeRegions = %v, want [3]", wipes)
	}

	// Still gated until the host acknowledges.
	roomRequest(t, h, "POST", "/api/keys/"+keyB+"/claim", "", "",
		map[string]any{"controller": controllerB}, http.StatusNotFound)

	// The ack (sent with a poll body) clears the gate and the owner.
	roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "",
		map[string]any{"wipedRegions": []int{3}}, http.StatusNoContent)
	if pendingWipeFor(r, 3) {
		t.Fatal("wipe still pending after host ack")
	}
	roomRequest(t, h, "POST", "/api/keys/"+keyB+"/claim", "", "",
		map[string]any{"controller": controllerB}, http.StatusOK)
	if owner := r.regions.ownerOf(mainMachine(3)); owner == "" || owner == decodeKeyID(t, r, keyA) {
		t.Fatalf("owner after B claim = %q, want B's key id", owner)
	}
	if want := decodeKeyID(t, r, keyB); r.regions.ownerOf(mainMachine(3)) != want {
		t.Fatalf("owner = %q, want %q", r.regions.ownerOf(mainMachine(3)), want)
	}
}

func decodeKeyID(t *testing.T, r *relay, formatted string) string {
	t.Helper()
	entry, ok := r.keys.find(normalizeKey(formatted))
	if !ok {
		t.Fatalf("key %s not found", formatted)
	}
	return entry.ID
}

// No wipe is started under a buyer who is playing right now: the
// second key gets the ordinary controller conflict instead.
func TestHandoverWipeNeverStartsUnderActivePlayer(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 3)
	controllerA, _ := newToken(32)
	controllerB, _ := newToken(32)

	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 3, "days": 1}, http.StatusCreated)
	keyA := decodeBody(t, w)["key"].(string)
	keyB := secondKeyForRegion(t, r, 3)

	roomRequest(t, h, "POST", "/api/keys/"+keyA+"/claim", "", "",
		map[string]any{"controller": controllerA}, http.StatusOK)
	// A is still playing: B conflicts, and no wipe is queued.
	roomRequest(t, h, "POST", "/api/keys/"+keyB+"/claim", "", "",
		map[string]any{"controller": controllerB}, http.StatusConflict)
	if pendingWipeFor(r, 3) {
		t.Fatal("wipe started under an active player")
	}
}

// An open request during a pending wipe answers "preparing" and the
// open is queued automatically when the wipe lands.
func TestOpenDuringWipeIsQueuedAfterAck(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 3)
	controllerA, _ := newToken(32)
	controllerB, _ := newToken(32)

	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 3, "days": 1}, http.StatusCreated)
	keyA := decodeBody(t, w)["key"].(string)
	keyB := secondKeyForRegion(t, r, 3)

	roomRequest(t, h, "POST", "/api/keys/"+keyA+"/claim", "", "",
		map[string]any{"controller": controllerA}, http.StatusOK)
	releaseController(r, 3)
	roomRequest(t, h, "POST", "/api/keys/"+keyB+"/claim", "", "",
		map[string]any{"controller": controllerB}, http.StatusNotFound)

	// The next poll delivers the wipe command (and marks the host
	// reachable for the open request below).
	w = roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusOK)
	if wipes := decodeBody(t, w)["wipeRegions"].([]any); len(wipes) != 1 || wipes[0] != float64(3) {
		t.Fatalf("poll wipeRegions = %v, want [3]", wipes)
	}

	// B asks to open the machine mid-wipe: accepted as "preparing".
	w = roomRequest(t, h, "POST", "/api/keys/"+keyB+"/open", "", "",
		map[string]any{"region": 3}, http.StatusAccepted)
	if state := decodeBody(t, w)["state"]; state != "preparing" {
		t.Fatalf("open during wipe state = %v, want preparing", state)
	}

	// The ack: the remembered open is queued right behind it and
	// delivered in the ack poll's own response.
	w = roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "",
		map[string]any{"wipedRegions": []int{3}}, http.StatusOK)
	opens := decodeBody(t, w)["openRegions"].([]any)
	if len(opens) != 1 || opens[0] != float64(3) {
		t.Fatalf("ack poll openRegions = %v, want [3]", opens)
	}
}

// Floating handover: key A's rental ends (revoked here; expiry is
// the same path), which releases its sticky hold on machine 3. Key B
// is assigned that machine, and B's first claim runs the wipe before
// B can play on the reopened machine.
func TestFloatingHandoverWipesBeforePlay(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	_, hostToken := liveRoom(t, r, h, 3)
	_ = hostToken
	controllerA, _ := newToken(32)
	controllerB, _ := newToken(32)

	keyA, err := r.keys.createFloating(1, "", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	keyB, err := r.keys.createFloating(1, "", time.Hour)
	if err != nil {
		t.Fatal(err)
	}

	w := roomRequest(t, h, "POST", "/api/keys/"+formatKey(keyA.Key)+"/claim", "", "",
		map[string]any{"controller": controllerA}, http.StatusOK)
	if got := decodeBody(t, w)["region"]; got != float64(3) {
		t.Fatalf("key A region = %v, want 3", got)
	}

	// A leaves, the machine's session ends entirely (the phone
	// closed the region), and A's key is revoked: the sticky hold is
	// released, but the stored game data on machine 3 is still A's.
	releaseController(r, 3)
	if _, ok := r.keys.revoke(keyA.ID); !ok {
		t.Fatal("revoke key A failed")
	}
	r.mu.Lock()
	if code, ok := r.regions.codeOf(mainMachine(3)); ok {
		if id, ok := r.byCode[code]; ok {
			delete(r.sessions, id)
			delete(r.byCode, code)
		}
	}
	r.mu.Unlock()

	// B is assigned machine 3, and the claim waits for the wipe.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatKey(keyB.Key)+"/claim", "", "",
		map[string]any{"controller": controllerB}, http.StatusNotFound)
	if got := decodeBody(t, w)["assignedRegion"]; got != float64(3) {
		t.Fatalf("key B assignedRegion = %v, want 3", got)
	}
	if !pendingWipeFor(r, 3) {
		t.Fatal("no pending wipe for the floating handover")
	}

	// Host wipes and acks; the machine reopens; B plays, owning it.
	w = roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusOK)
	if wipes := decodeBody(t, w)["wipeRegions"].([]any); len(wipes) != 1 {
		t.Fatalf("poll wipeRegions = %v, want [3]", wipes)
	}
	roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "",
		map[string]any{"wipedRegions": []int{3}}, http.StatusNoContent)
	liveRoom(t, r, h, 3)
	roomRequest(t, h, "POST", "/api/keys/"+formatKey(keyB.Key)+"/claim", "", "",
		map[string]any{"controller": controllerB}, http.StatusOK)
	if owner := r.regions.ownerOf(mainMachine(3)); owner != keyB.ID {
		t.Fatalf("owner = %q, want key B %q", owner, keyB.ID)
	}
}
