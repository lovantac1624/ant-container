package main

import (
	"net/http"
	"testing"
	"time"
)

// Admin key deletion: the key leaves the list entirely, can no
// longer claim (it reads as unknown), a second delete 404s, and a
// deleted floating key's machines are free for the next buyer.
func TestAdminDeletesKey(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 3)
	controller, _ := newToken(32)

	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 3, "days": 1, "note": "xoa"}, http.StatusCreated)
	created := decodeBody(t, w)
	id := created["id"].(string)
	formatted := created["key"].(string)

	// Unauthorized callers cannot delete.
	roomRequest(t, h, "POST", "/api/admin/keys/"+id+"/delete", "", "", nil, http.StatusUnauthorized)

	roomRequest(t, h, "POST", "/api/admin/keys/"+id+"/delete", r.publisherKey, "",
		map[string]any{}, http.StatusOK)

	// Gone from the list, and the key itself no longer resolves.
	w = roomRequest(t, h, "GET", "/api/admin/keys", r.publisherKey, "", nil, http.StatusOK)
	for _, raw := range decodeBody(t, w)["keys"].([]any) {
		if raw.(map[string]any)["id"] == id {
			t.Fatal("deleted key still listed")
		}
	}
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusNotFound)

	// Deleting twice is a plain 404.
	roomRequest(t, h, "POST", "/api/admin/keys/"+id+"/delete", r.publisherKey, "",
		map[string]any{}, http.StatusNotFound)
}

// A deleted floating key frees its machine immediately: the next
// floating buyer is assigned the very machine the deleted key held.
// The deleted buyer's game data is still on it, so the handover wipe
// runs first — deletion frees the machine, not the data.
func TestDeletedFloatingKeyFreesMachine(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 3)
	controllerA, _ := newToken(32)
	controllerB, _ := newToken(32)

	keyA, err := r.keys.createFloating(1, "", time.Hour, false, -1, -1)
	if err != nil {
		t.Fatal(err)
	}
	keyB, err := r.keys.createFloating(1, "", time.Hour, false, -1, -1)
	if err != nil {
		t.Fatal(err)
	}
	w := roomRequest(t, h, "POST", "/api/keys/"+formatKey(keyA.Key)+"/claim", "", "",
		map[string]any{"controller": controllerA}, http.StatusOK)
	if got := decodeBody(t, w)["region"]; got != float64(3) {
		t.Fatalf("key A region = %v, want 3", got)
	}
	releaseController(r, 3)
	if _, ok := r.keys.delete(keyA.ID); !ok {
		t.Fatal("delete key A failed")
	}

	// B is assigned the freed machine 3 — and waits for its wipe.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatKey(keyB.Key)+"/claim", "", "",
		map[string]any{"controller": controllerB}, http.StatusNotFound)
	if got := decodeBody(t, w)["assignedRegion"]; got != float64(3) {
		t.Fatalf("key B assignedRegion = %v, want the freed machine 3", got)
	}
	w = roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusOK)
	if wipes := decodeBody(t, w)["wipeRegions"].([]any); len(wipes) != 1 {
		t.Fatalf("poll wipeRegions = %v, want [3]", wipes)
	}
	roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "",
		map[string]any{"wipedRegions": []int{3}}, http.StatusNoContent)
	roomRequest(t, h, "POST", "/api/keys/"+formatKey(keyB.Key)+"/claim", "", "",
		map[string]any{"controller": controllerB}, http.StatusOK)
}
