package main

import (
	"bytes"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

// Multi-host: several host devices share one shop. Region numbers are
// per-device, so (host, region) is the machine identity everywhere.

// pollAs sends one host poll for host ("" = a pre-multi-host app, which
// the relay reads as the default host) with the given report body.
func pollAs(t *testing.T, h http.Handler, r *relay, host string, regions []map[string]any, want int) *httptest.ResponseRecorder {
	t.Helper()
	body := map[string]any{}
	if host != "" {
		body["hostId"] = host
	}
	if regions != nil {
		body["regions"] = regions
	}
	return roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", body, want)
}

// liveRoomOn opens a standing session for one machine, returning the
// session id and host token. The session create carries the host
// header like the multi-host app sends.
func liveRoomOn(t *testing.T, r *relay, h http.Handler, machine machineID) (string, string) {
	t.Helper()
	code, err := r.regions.codeFor(machine, "")
	if err != nil {
		t.Fatal(err)
	}
	var data []byte
	q := httptest.NewRequest("POST", "/api/sessions", bytes.NewReader(data))
	q.Header.Set("Authorization", "Bearer "+r.publisherKey)
	q.Header.Set("X-Ant-Room-Code", code)
	q.Header.Set("X-Ant-Host-Id", machine.Host)
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	if w.Code != http.StatusCreated {
		t.Fatalf("create session for %v: got %d: %s", machine, w.Code, w.Body)
	}
	info := decodeBody(t, w)
	return info["id"].(string), info["hostToken"].(string)
}

func boardRegions(t *testing.T, body map[string]any) []map[string]any {
	t.Helper()
	raw, ok := body["regions"].([]any)
	if !ok {
		t.Fatalf("board regions missing: %v", body)
	}
	out := make([]map[string]any, 0, len(raw))
	for _, entry := range raw {
		out = append(out, entry.(map[string]any))
	}
	return out
}

func findBoardRegion(regions []map[string]any, host string, region float64) map[string]any {
	for _, entry := range regions {
		if entry["host"] == host && entry["region"] == region {
			return entry
		}
	}
	return nil
}

// Two hosts reporting overlapping region numbers coexist: the board
// and the public status keep (host, region) apart, and the pool is
// the sum across hosts.
func TestTwoHostsCoexistOnBoards(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	pollAs(t, h, r, "", []map[string]any{
		{"id": 1, "name": "Main 1", "open": true},
		{"id": 2, "name": "Main 2", "open": false},
		{"id": 3, "name": "Main 3", "open": false},
	}, http.StatusNoContent)
	pollAs(t, h, r, "pad2", []map[string]any{
		{"id": 1, "name": "Pad2 1", "open": true},
		{"id": 2, "name": "Pad2 2", "open": false},
	}, http.StatusNoContent)

	w := roomRequest(t, h, "GET", "/api/admin/regions", r.publisherKey, "", nil, http.StatusOK)
	board := decodeBody(t, w)
	hosts := board["hosts"].([]any)
	if len(hosts) != 2 {
		t.Fatalf("board hosts = %v, want main + pad2", hosts)
	}
	regions := boardRegions(t, board)
	if len(regions) != 5 {
		t.Fatalf("board regions = %v, want 5 machines across both hosts", regions)
	}
	if got := findBoardRegion(regions, "main", 1); got == nil || got["name"] != "Main 1" || got["state"] != "open" {
		t.Fatalf("board main region 1 = %v, want open Main 1", got)
	}
	if got := findBoardRegion(regions, "pad2", 1); got == nil || got["name"] != "Pad2 1" || got["state"] != "open" {
		t.Fatalf("board pad2 region 1 = %v, want open Pad2 1", got)
	}

	// The public pool is combined: 5 machines, region 1 twice.
	w = roomRequest(t, h, "GET", "/api/status", "", "", nil, http.StatusOK)
	status := decodeBody(t, w)
	if got := len(status["regions"].([]any)); got != 5 {
		t.Fatalf("status regions = %d, want 5", got)
	}

	// One host dying marks only its own machines off.
	r.hostMu.Lock()
	r.hostLinkFor("pad2").seen = time.Now().Add(-5 * time.Minute)
	r.hostMu.Unlock()
	w = roomRequest(t, h, "GET", "/api/admin/regions", r.publisherKey, "", nil, http.StatusOK)
	board = decodeBody(t, w)
	regions = boardRegions(t, board)
	if got := findBoardRegion(regions, "pad2", 1); got == nil || got["state"] != "off" {
		t.Fatalf("board pad2 region 1 after silence = %v, want off", got)
	}
	if got := findBoardRegion(regions, "main", 1); got == nil || got["state"] != "open" {
		t.Fatalf("board main region 1 after pad2 silence = %v, want still open", got)
	}
	for _, entry := range board["hosts"].([]any) {
		host := entry.(map[string]any)
		if host["id"] == "pad2" && host["online"] != false {
			t.Fatalf("pad2 online = %v, want false", host["online"])
		}
		if host["id"] == "main" && host["online"] != true {
			t.Fatalf("main online = %v, want true", host["online"])
		}
	}
}

// Commands queue per host: an open for pad2's region 1 is delivered to
// pad2's poll only, never to main's — and vice versa for key opens.
func TestHostCommandRouting(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	pollAs(t, h, r, "", []map[string]any{{"id": 1, "open": false}}, http.StatusNoContent)
	pollAs(t, h, r, "pad2", []map[string]any{{"id": 1, "open": false}, {"id": 2, "open": false}}, http.StatusNoContent)

	// Admin opens pad2's region 1.
	roomRequest(t, h, "POST", "/api/admin/regions/1/open?host=pad2", r.publisherKey, "", nil, http.StatusAccepted)
	// Main's poll hears nothing.
	pollAs(t, h, r, "", nil, http.StatusNoContent)
	// Pad2's poll receives exactly [1].
	w := pollAs(t, h, r, "pad2", nil, http.StatusOK)
	opens := decodeBody(t, w)["openRegions"].([]any)
	if len(opens) != 1 || opens[0] != float64(1) {
		t.Fatalf("pad2 poll openRegions = %v, want [1]", opens)
	}

	// A key bound to pad2's region 2 opens it remotely; the command
	// again lands only on pad2.
	w = roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"machines": []map[string]any{{"host": "pad2", "region": 2}}, "days": 1}, http.StatusCreated)
	formatted := decodeBody(t, w)["key"].(string)
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/open", "", "",
		map[string]any{"region": 2, "host": "pad2"}, http.StatusAccepted)
	pollAs(t, h, r, "", nil, http.StatusNoContent)
	w = pollAs(t, h, r, "pad2", nil, http.StatusOK)
	opens = decodeBody(t, w)["openRegions"].([]any)
	if len(opens) != 1 || opens[0] != float64(2) {
		t.Fatalf("pad2 poll openRegions = %v, want [2]", opens)
	}

	// Naming the wrong host explicitly fails: the key covers region 2
	// on pad2 only, never on main. (Omitting the host would resolve —
	// region 2 matches exactly one of the key's machines.)
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/open", "", "",
		map[string]any{"region": 2, "host": "main"}, http.StatusBadRequest)
}

// A bound key can hold the same region number on two hosts: claims
// name the host explicitly, and a host-less claim for the ambiguous
// number is refused instead of guessing a device.
func TestKeyClaimsMachinesOnBothHosts(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	mainSession, _ := liveRoomOn(t, r, h, mainMachine(1))
	pad2Session, _ := liveRoomOn(t, r, h, machineID{Host: "pad2", Region: 1})
	if mainSession == pad2Session {
		t.Fatal("the two hosts' region 1 must be distinct sessions")
	}
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"machines": []map[string]any{{"region": 1}, {"host": "pad2", "region": 1}}, "days": 1},
		http.StatusCreated)
	created := decodeBody(t, w)
	formatted := created["key"].(string)
	if machines := created["machines"].([]any); len(machines) != 2 {
		t.Fatalf("created machines = %v, want both hosts", machines)
	}

	// Ambiguous: region 1 with no host could be either device.
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller, "region": 1}, http.StatusBadRequest)

	// Naming pad2 claims pad2's session.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller, "region": 1, "host": "pad2"}, http.StatusOK)
	info := decodeBody(t, w)
	if info["id"] != pad2Session || info["host"] != "pad2" {
		t.Fatalf("claim info = %v, want pad2 session", info)
	}
	r.mu.Lock()
	owner := r.regions.ownerOf(machineID{Host: "pad2", Region: 1})
	mainOwner := r.regions.ownerOf(mainMachine(1))
	r.mu.Unlock()
	if owner == "" || mainOwner != "" {
		t.Fatalf("owners: pad2=%q main=%q, want only pad2 stamped", owner, mainOwner)
	}

	// The hub lists both machines with their hosts.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/info", "", "", nil, http.StatusOK)
	regions := decodeBody(t, w)["regions"].([]any)
	if len(regions) != 2 {
		t.Fatalf("info regions = %v, want both machines", regions)
	}
	byHost := map[string]map[string]any{}
	for _, raw := range regions {
		entry := raw.(map[string]any)
		byHost[entry["host"].(string)] = entry
	}
	if !byHost["pad2"]["live"].(bool) || !byHost["main"]["live"].(bool) {
		t.Fatalf("info regions = %v, want both live", regions)
	}
}

// A floating key's fresh assignment may land on any host: the free
// pool spans devices.
func TestFloatingAssignmentSpansHosts(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	// Main reports one closed machine; pad2 has a live room on its
	// region 2 — the best free machine in the combined pool.
	pollAs(t, h, r, "", []map[string]any{{"id": 1, "open": false}}, http.StatusNoContent)
	pollAs(t, h, r, "pad2", []map[string]any{{"id": 2, "open": true}}, http.StatusNoContent)
	liveRoomOn(t, r, h, machineID{Host: "pad2", Region: 2})

	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"floating": true, "slots": 1, "days": 1}, http.StatusCreated)
	formatted := decodeBody(t, w)["key"].(string)
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)
	info := decodeBody(t, w)
	if info["host"] != "pad2" || info["region"] != float64(2) {
		t.Fatalf("floating claim = %v, want pad2 region 2 (the live free machine)", info)
	}
	// The hold is recorded against pad2's machine, not main's region 2.
	entry, ok := r.keys.find(normalizeKey(formatted))
	if !ok || len(entry.Assigned) != 1 || entry.Assigned[0].machine() != (machineID{Host: "pad2", Region: 2}) {
		t.Fatalf("assigned = %+v, want pad2 region 2", entry.Assigned)
	}
}

// A wipe acknowledgement only clears the wipe of the host that sends
// it: main acking "region 1 wiped" must not release pad2's region 1.
func TestWipeAckIsPerHost(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	pad2Machine := machineID{Host: "pad2", Region: 1}
	r.mu.Lock()
	r.pendingWipe = map[machineID]wipeRequest{pad2Machine: {keyID: "k1", since: time.Now()}}
	r.mu.Unlock()

	roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "",
		map[string]any{"regions": []map[string]any{{"id": 1, "open": false}}, "wipedRegions": []int{1}},
		http.StatusNoContent)
	r.mu.Lock()
	_, stillPending := r.pendingWipe[pad2Machine]
	r.mu.Unlock()
	if !stillPending {
		t.Fatal("main's wipe ack cleared pad2's pending wipe")
	}

	roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "",
		map[string]any{"hostId": "pad2", "wipedRegions": []int{1}}, http.StatusNoContent)
	r.mu.Lock()
	_, stillPending = r.pendingWipe[pad2Machine]
	r.mu.Unlock()
	if stillPending {
		t.Fatal("pad2's wipe ack did not clear its pending wipe")
	}
}

// Host labels normalize: case and padding fold, garbage falls back to
// the default host, and a poll with no host ID is main's.
func TestHostIDNormalization(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	pollAs(t, h, r, " Pad2 ", []map[string]any{{"id": 7, "open": true}}, http.StatusNoContent)
	if !r.hostOnlineFor("pad2") {
		t.Fatal("poll from ' Pad2 ' did not land on host pad2")
	}
	if r.hostOnlineFor("Pad2") {
		t.Fatal("host IDs must be case-folded")
	}
	pollAs(t, h, r, "!!bad!!", []map[string]any{{"id": 1, "open": false}}, http.StatusNoContent)
	if !r.hostOnlineFor(defaultHostID) {
		t.Fatal("an invalid host ID must fall back to the default host")
	}
	if got := len(r.hostIDs()); got != 2 {
		t.Fatalf("hostIDs = %v, want main + pad2", r.hostIDs())
	}
}

// Pre-multi-host state files load as the default host's: region codes
// keep resolving, bound and floating key machines land on main, and a
// re-save keeps main's entries in the legacy shape (no host field).
func TestLegacyStateLoadsAsMainHost(t *testing.T) {
	dir := t.TempDir()
	code1 := strings.Repeat("a", 43)
	code2 := strings.Repeat("b", 43)
	roomsPath := filepath.Join(dir, "ant-rooms.json")
	legacyRooms := `{"regions":[` +
		`{"region":1,"name":"May 1","code":"` + code1 + `","owner":"keyX"},` +
		`{"region":2,"name":"May 2","code":"` + code2 + `"}` +
		`]}`
	if err := os.WriteFile(roomsPath, []byte(legacyRooms), 0o600); err != nil {
		t.Fatal(err)
	}
	registry := loadRegionRegistry(roomsPath)
	if code, ok := registry.codeOf(mainMachine(1)); !ok || code != code1 {
		t.Fatalf("legacy region 1 code = %q, %v; want the stored code under main", code, ok)
	}
	if _, ok := registry.codeOf(machineID{Host: "pad2", Region: 1}); ok {
		t.Fatal("legacy region 1 must not appear under pad2")
	}
	if machine, ok := registry.regionOfCode(code2); !ok || machine != mainMachine(2) {
		t.Fatalf("regionOfCode(legacy) = %v, %v; want main region 2", machine, ok)
	}
	if owner := registry.ownerOf(mainMachine(1)); owner != "keyX" {
		t.Fatalf("legacy owner = %q, want keyX", owner)
	}
	// A save triggered by an owner change keeps main's entries hostless.
	registry.setOwner(mainMachine(2), "keyY")
	raw, err := os.ReadFile(roomsPath)
	if err != nil {
		t.Fatal(err)
	}
	if strings.Contains(string(raw), `"host"`) {
		t.Fatalf("saved rooms file gained a host field for main machines: %s", raw)
	}
	reloaded := loadRegionRegistry(roomsPath)
	if owner := reloaded.ownerOf(mainMachine(2)); owner != "keyY" {
		t.Fatalf("reloaded owner = %q, want keyY", owner)
	}

	keysPath := filepath.Join(dir, "ant-keys.json")
	legacyKeys := `{"keys":[` +
		`{"id":"kbound","key":"BOUNDKEY1234","region":5,"regions":[5,6],` +
		`"createdAt":"2026-01-01T00:00:00Z","expiresAt":"2027-01-01T00:00:00Z"},` +
		`{"id":"kfloat","key":"FLOATKEY1234","floating":true,"slots":1,` +
		`"createdAt":"2026-01-01T00:00:00Z","expiresAt":"2027-01-01T00:00:00Z",` +
		`"assigned":[{"region":3,"at":1767225600000}]}` +
		`]}`
	if err := os.WriteFile(keysPath, []byte(legacyKeys), 0o600); err != nil {
		t.Fatal(err)
	}
	store := loadKeyStore(keysPath)
	bound, ok := store.get("kbound")
	if !ok {
		t.Fatal("legacy bound key missing")
	}
	if machines := bound.machineList(); len(machines) != 2 ||
		machines[0] != mainMachine(5) || machines[1] != mainMachine(6) {
		t.Fatalf("legacy bound machines = %v, want main 5 and 6", machines)
	}
	floating, ok := store.get("kfloat")
	if !ok {
		t.Fatal("legacy floating key missing")
	}
	if machines := floating.assignedMachines(); len(machines) != 1 || machines[0] != mainMachine(3) {
		t.Fatalf("legacy assigned machines = %v, want main 3", machines)
	}
	// A multi-host key survives a save/load round trip with its hosts.
	created, err := store.create([]machineID{mainMachine(1), {Host: "pad2", Region: 1}}, "hai may", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	reloadedStore := loadKeyStore(keysPath)
	got, ok := reloadedStore.get(created.ID)
	if !ok {
		t.Fatal("created key lost on reload")
	}
	if machines := got.machineList(); len(machines) != 2 ||
		machines[0] != mainMachine(1) || machines[1] != (machineID{Host: "pad2", Region: 1}) {
		t.Fatalf("round-tripped machines = %v, want main 1 and pad2 1", machines)
	}
}

// Codes are per machine: two hosts' region 1 get different codes from
// the code endpoint, and each code keeps resolving to its own machine.
func TestRegionCodesArePerMachine(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	w := roomRequest(t, h, "POST", "/api/regions/code", r.publisherKey, "",
		map[string]any{"region": 1, "name": "May chinh"}, http.StatusOK)
	mainCode := decodeBody(t, w)["code"].(string)
	w = roomRequest(t, h, "POST", "/api/regions/code", r.publisherKey, "",
		map[string]any{"region": 1, "name": "May phu", "host": "pad2"}, http.StatusOK)
	pad2Body := decodeBody(t, w)
	pad2Code := pad2Body["code"].(string)
	if mainCode == pad2Code {
		t.Fatal("two hosts' region 1 must not share a code")
	}
	if pad2Body["host"] != "pad2" {
		t.Fatalf("code response host = %v, want pad2", pad2Body["host"])
	}
	if machine, ok := r.regions.regionOfCode(pad2Code); !ok || machine != (machineID{Host: "pad2", Region: 1}) {
		t.Fatalf("regionOfCode(pad2 code) = %v, %v", machine, ok)
	}
	// Asking again returns the same codes (stable per machine).
	w = roomRequest(t, h, "POST", "/api/regions/code", r.publisherKey, "",
		map[string]any{"region": 1, "host": "pad2"}, http.StatusOK)
	if again := decodeBody(t, w)["code"].(string); again != pad2Code {
		t.Fatalf("pad2 code changed between asks: %q vs %q", again, pad2Code)
	}
}
