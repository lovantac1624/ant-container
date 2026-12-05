package main

import (
	"net/http"
	"os"
	"strings"
	"testing"
	"time"
)

// Admin host deletion: the cleanup for a renamed device's old
// identity. The endpoint must refuse anything that would strand a
// buyer or fight a live device, and a successful delete must remove
// exactly that host — durably, across a registry reload.

// An offline host with registry entries is deleted whole: link,
// registry entries and board/status presence, while the other host's
// machines and codes stay byte-identical.
func TestAdminDeletesOfflineHost(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	pad2 := machineID{Host: "pad2", Region: 1}
	pad2b := machineID{Host: "pad2", Region: 2}
	mainCode, err := r.regions.codeFor(mainMachine(1), "Main 1")
	if err != nil {
		t.Fatal(err)
	}
	if _, err := r.regions.codeFor(pad2, "Pad2 1"); err != nil {
		t.Fatal(err)
	}
	if _, err := r.regions.codeFor(pad2b, "Pad2 2"); err != nil {
		t.Fatal(err)
	}
	pollAs(t, h, r, "", []map[string]any{{"id": 1, "name": "Main 1", "open": false}}, http.StatusNoContent)
	pollAs(t, h, r, "pad2", []map[string]any{
		{"id": 1, "name": "Pad2 1", "open": false},
		{"id": 2, "name": "Pad2 2", "open": false},
	}, http.StatusNoContent)
	// Pad2 goes silent: a renamed device's ghost.
	r.hostMu.Lock()
	r.hostLinkFor("pad2").seen = time.Now().Add(-5 * time.Minute)
	r.hostMu.Unlock()

	w := roomRequest(t, h, "POST", "/api/admin/hosts/pad2/delete", r.publisherKey, "",
		map[string]any{}, http.StatusOK)
	deleted := decodeBody(t, w)
	if deleted["host"] != "pad2" || deleted["removedRegions"] != float64(2) {
		t.Fatalf("delete response = %v, want pad2 with 2 removed regions", deleted)
	}

	// Gone from the board and the public status; main remains.
	w = roomRequest(t, h, "GET", "/api/admin/regions", r.publisherKey, "", nil, http.StatusOK)
	board := decodeBody(t, w)
	if hosts := board["hosts"].([]any); len(hosts) != 1 || hosts[0].(map[string]any)["id"] != "main" {
		t.Fatalf("board hosts after delete = %v, want only main", hosts)
	}
	for _, entry := range boardRegions(t, board) {
		if entry["host"] == "pad2" {
			t.Fatalf("board still lists a pad2 machine: %v", entry)
		}
	}
	w = roomRequest(t, h, "GET", "/api/status", "", "", nil, http.StatusOK)
	status := decodeBody(t, w)
	if hosts := status["hosts"].([]any); len(hosts) != 1 || hosts[0].(map[string]any)["id"] != "main" {
		t.Fatalf("status hosts after delete = %v, want only main", hosts)
	}

	// The registry file no longer carries pad2, and main's entry kept
	// its code and its hostless legacy shape.
	if _, ok := r.regions.codeOf(pad2); ok {
		t.Fatal("pad2 region 1 still has a registry entry")
	}
	if code, ok := r.regions.codeOf(mainMachine(1)); !ok || code != mainCode {
		t.Fatalf("main region 1 code = %q, %v; want unchanged %q", code, ok, mainCode)
	}
	raw, err := os.ReadFile(r.regions.path)
	if err != nil {
		t.Fatal(err)
	}
	if strings.Contains(string(raw), "pad2") {
		t.Fatalf("registry file still mentions pad2: %s", raw)
	}
	if strings.Contains(string(raw), `"host"`) {
		t.Fatalf("registry file gained a host field for main's entry: %s", raw)
	}
	reloaded := loadRegionRegistry(r.regions.path)
	if _, ok := reloaded.codeOf(pad2b); ok {
		t.Fatal("pad2 region 2 resurrected on registry reload")
	}

	// Deleting the same host again is a plain 404.
	roomRequest(t, h, "POST", "/api/admin/hosts/pad2/delete", r.publisherKey, "",
		map[string]any{}, http.StatusNotFound)
}

// A host that is still polling is a live device: deletion refuses.
func TestAdminDeleteOnlineHostRefused(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	pollAs(t, h, r, "pad2", []map[string]any{{"id": 1, "open": false}}, http.StatusNoContent)
	if !r.hostOnlineFor("pad2") {
		t.Fatal("pad2 should be online right after its poll")
	}
	w := roomRequest(t, h, "POST", "/api/admin/hosts/pad2/delete", r.publisherKey, "",
		map[string]any{}, http.StatusConflict)
	if !strings.Contains(w.Body.String(), "đang kết nối") {
		t.Fatalf("refusal = %q, want it to name the online blocker", w.Body.String())
	}
	if r.hostLinkIf("pad2") == nil {
		t.Fatal("refused delete removed the host link")
	}
}

// A live key bound to one of the host's machines blocks deletion:
// removing the host would strand the buyer.
func TestAdminDeleteHostWithBoundKeyRefused(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	pad2 := machineID{Host: "pad2", Region: 1}
	if _, err := r.regions.codeFor(pad2, "Pad2 1"); err != nil {
		t.Fatal(err)
	}
	roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"machines": []map[string]any{{"host": "pad2", "region": 1}}, "days": 1},
		http.StatusCreated)
	w := roomRequest(t, h, "POST", "/api/admin/hosts/pad2/delete", r.publisherKey, "",
		map[string]any{}, http.StatusConflict)
	if !strings.Contains(w.Body.String(), "key") {
		t.Fatalf("refusal = %q, want it to name the bound key", w.Body.String())
	}
	if _, ok := r.regions.codeOf(pad2); !ok {
		t.Fatal("refused delete removed pad2's registry entry")
	}
}

// A pending handover wipe blocks deletion: a claim is mid-flight for
// the machine and the wipe has to resolve first.
func TestAdminDeleteHostWithPendingWipeRefused(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	pad2 := machineID{Host: "pad2", Region: 1}
	if _, err := r.regions.codeFor(pad2, "Pad2 1"); err != nil {
		t.Fatal(err)
	}
	r.mu.Lock()
	r.pendingWipe = map[machineID]wipeRequest{pad2: {keyID: "k1", since: time.Now()}}
	r.mu.Unlock()
	w := roomRequest(t, h, "POST", "/api/admin/hosts/pad2/delete", r.publisherKey, "",
		map[string]any{}, http.StatusConflict)
	if !strings.Contains(w.Body.String(), "wipe") {
		t.Fatalf("refusal = %q, want it to name the pending wipe", w.Body.String())
	}
	if _, ok := r.regions.codeOf(pad2); !ok {
		t.Fatal("refused delete removed pad2's registry entry")
	}
}

// A live standing session on one of the host's machines blocks
// deletion even when the host itself is not polling.
func TestAdminDeleteHostWithLiveSessionRefused(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	liveRoomOn(t, r, h, machineID{Host: "pad2", Region: 1})
	roomRequest(t, h, "POST", "/api/admin/hosts/pad2/delete", r.publisherKey, "",
		map[string]any{}, http.StatusConflict)
	if _, ok := r.regions.codeOf(machineID{Host: "pad2", Region: 1}); !ok {
		t.Fatal("refused delete removed pad2's registry entry")
	}
}

// The legacy default host is deletable like any other once nothing
// binds to it — and stays deleted: it must not reappear in the host
// list just for being the default.
func TestAdminDeletesLegacyMainHost(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	if _, err := r.regions.codeFor(mainMachine(1), "May 1"); err != nil {
		t.Fatal(err)
	}
	if _, err := r.regions.codeFor(mainMachine(2), "May 2"); err != nil {
		t.Fatal(err)
	}
	w := roomRequest(t, h, "POST", "/api/admin/hosts/main/delete", r.publisherKey, "",
		map[string]any{}, http.StatusOK)
	if got := decodeBody(t, w)["removedRegions"]; got != float64(2) {
		t.Fatalf("removedRegions = %v, want 2", got)
	}
	for _, id := range r.hostIDs() {
		if id == defaultHostID {
			t.Fatalf("hostIDs still lists main after deletion: %v", r.hostIDs())
		}
	}
	w = roomRequest(t, h, "GET", "/api/status", "", "", nil, http.StatusOK)
	for _, raw := range decodeBody(t, w)["hosts"].([]any) {
		if raw.(map[string]any)["id"] == "main" {
			t.Fatal("public status still lists main after deletion")
		}
	}
	reloaded := loadRegionRegistry(r.regions.path)
	if len(reloaded.list()) != 0 {
		t.Fatalf("registry reload has %d entries, want 0", len(reloaded.list()))
	}
}

// Auth and shape: no admin credential, no deletion; an unknown host
// 404s; a malformed host label is a 400, never a fold onto main.
func TestAdminDeleteHostGuards(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	if _, err := r.regions.codeFor(mainMachine(1), "May 1"); err != nil {
		t.Fatal(err)
	}
	roomRequest(t, h, "POST", "/api/admin/hosts/main/delete", "", "",
		map[string]any{}, http.StatusUnauthorized)
	roomRequest(t, h, "POST", "/api/admin/hosts/ghost/delete", r.publisherKey, "",
		map[string]any{}, http.StatusNotFound)
	roomRequest(t, h, "POST", "/api/admin/hosts/bad!!host/delete", r.publisherKey, "",
		map[string]any{}, http.StatusBadRequest)
	if _, ok := r.regions.codeOf(mainMachine(1)); !ok {
		t.Fatal("a guarded delete removed main's registry entry")
	}
}
