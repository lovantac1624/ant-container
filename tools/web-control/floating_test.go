package main

import (
	"net/http"
	"strings"
	"testing"
	"time"
)

// Floating keys rent a number of machines instead of specific
// ones: claiming assigns whichever machine is free, live ones
// first; reservations exclude other buyers; the slot cap holds.
func TestFloatingKeyAssignsFreeMachines(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	// Machine 3 is sharing live; machine 4 exists but is off.
	liveRoom(t, r, h, 3)
	if _, err := r.regions.codeFor(4, ""); err != nil {
		t.Fatalf("register region 4: %v", err)
	}
	controllerA, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	controllerB, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	controllerC, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}

	keyA, err := r.keys.createFloating(1, "", time.Hour, false, -1, -1)
	if err != nil {
		t.Fatal(err)
	}
	keyB, err := r.keys.createFloating(1, "", time.Hour, false, -1, -1)
	if err != nil {
		t.Fatal(err)
	}
	keyC, err := r.keys.createFloating(1, "", time.Hour, false, -1, -1)
	if err != nil {
		t.Fatal(err)
	}

	// A claims with no machine named: the live machine wins over
	// the closed one.
	w := roomRequest(t, h, "POST", "/api/keys/"+formatKey(keyA.Key)+"/claim", "", "",
		map[string]any{"controller": controllerA}, http.StatusOK)
	if got := decodeBody(t, w)["region"]; got != float64(3) {
		t.Fatalf("key A assigned region %v, want the live machine 3", got)
	}

	// B claims: machine 3 is controlled by A, so B is assigned the
	// closed machine 4 and told which one to remote-open.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatKey(keyB.Key)+"/claim", "", "",
		map[string]any{"controller": controllerB}, http.StatusNotFound)
	if got := decodeBody(t, w)["assignedRegion"]; got != float64(4) {
		t.Fatalf("key B assigned region %v, want 4", got)
	}

	// C claims: 3 is busy and 4 is reserved by B — nothing is free.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatKey(keyC.Key)+"/claim", "", "",
		map[string]any{"controller": controllerC}, http.StatusConflict)
	if body := w.Body.String(); !strings.Contains(body, "no free machine") {
		t.Fatalf("key C refusal = %q, want the no-free-machine text", body)
	}

	// A already holds its one machine: asking for another is the
	// slots cap, not a new assignment.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatKey(keyA.Key)+"/claim", "", "",
		map[string]any{"controller": controllerA, "assignNew": true}, http.StatusConflict)
	if body := w.Body.String(); !strings.Contains(body, "slots full") {
		t.Fatalf("key A second claim = %q, want the slots-full text", body)
	}

	// Info for B shows its held machine and the floating terms.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatKey(keyB.Key)+"/info", "", "", nil, http.StatusOK)
	info := decodeBody(t, w)
	if info["floating"] != true || info["slots"] != float64(1) {
		t.Fatalf("key B info floating/slots = %v/%v", info["floating"], info["slots"])
	}
	regions := info["regions"].([]any)
	if len(regions) != 1 || regions[0].(map[string]any)["region"] != float64(4) {
		t.Fatalf("key B held regions = %v, want [4]", info["regions"])
	}
	if info["freeAvailable"] != float64(0) {
		t.Fatalf("freeAvailable = %v, want 0", info["freeAvailable"])
	}
}

// The admin endpoint mints floating keys, and the admin serializer
// reports them as such.
func TestAdminCreatesFloatingKey(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"floating": true, "slots": 3, "days": 1, "note": "gói 3 máy"}, http.StatusCreated)
	entry := decodeBody(t, w)
	if entry["floating"] != true || entry["slots"] != float64(3) {
		t.Fatalf("created key floating/slots = %v/%v", entry["floating"], entry["slots"])
	}
	stored, ok := r.keys.find(normalizeKey(entry["key"].(string)))
	if !ok || !stored.Floating || stored.Slots != 3 {
		t.Fatalf("stored key = %+v", stored)
	}
}
