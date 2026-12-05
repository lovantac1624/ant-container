package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func keyRelay(t *testing.T) *relay {
	t.Helper()
	r := roomRelay()
	r.regions = loadRegionRegistry(t.TempDir() + "/ant-rooms.json")
	r.keys = loadKeyStore(t.TempDir() + "/ant-keys.json")
	return r
}

func decodeBody(t *testing.T, w *httptest.ResponseRecorder) map[string]any {
	t.Helper()
	var value map[string]any
	if err := json.NewDecoder(w.Body).Decode(&value); err != nil {
		t.Fatalf("decode response: %v", err)
	}
	return value
}

// liveRoom registers a region code and opens a standing session bound to it,
// returning the session id and host token.
func liveRoom(t *testing.T, r *relay, h http.Handler, region int) (string, string) {
	t.Helper()
	code, err := r.regions.codeFor(mainMachine(region), "")
	if err != nil {
		t.Fatal(err)
	}
	w := roomRequest(t, h, "POST", "/api/sessions", r.publisherKey, code, nil, http.StatusCreated)
	info := decodeBody(t, w)
	return info["id"].(string), info["hostToken"].(string)
}

func TestCustomerKeyClaimAndRenewFlag(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	sessionID, hostToken := liveRoom(t, r, h, 5)
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	other, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}

	// Admin creates a one-day key for region 5.
	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 5, "days": 1, "note": "khach A"}, http.StatusCreated)
	created := decodeBody(t, w)
	keyID := created["id"].(string)
	formatted := created["key"].(string)

	// The buyer claims with the formatted (dashed) key as printed.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]string{"controller": controller}, http.StatusOK)
	claim := decodeBody(t, w)
	if claim["id"] != sessionID {
		t.Fatalf("claim returned session %v, want %v", claim["id"], sessionID)
	}
	if _, ok := claim["keyExpiresAt"]; !ok {
		t.Fatal("claim response is missing keyExpiresAt")
	}

	// A second browser cannot take the slot while the buyer holds it.
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]string{"controller": other}, http.StatusConflict)

	// Renewal is quiet while the key is live.
	w = roomRequest(t, h, "POST", "/api/sessions/"+sessionID+"/renew", hostToken, "", nil, http.StatusOK)
	if renewed := decodeBody(t, w); renewed["controllerExpired"] == true {
		t.Fatal("renew flagged a live customer key as expired")
	}

	// Revoking the key blocks new claims and flags the next renewal so the
	// host ends the in-progress session.
	roomRequest(t, h, "POST", "/api/admin/keys/"+keyID+"/revoke", r.publisherKey, "", nil, http.StatusOK)
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]string{"controller": other}, http.StatusForbidden)
	w = roomRequest(t, h, "POST", "/api/sessions/"+sessionID+"/renew", hostToken, "", nil, http.StatusOK)
	if renewed := decodeBody(t, w); renewed["controllerExpired"] != true {
		t.Fatal("renew did not flag the revoked customer key")
	}
}

func TestCustomerKeyExpiredUnknownAndOffline(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}

	// An already-lapsed key is refused as expired, not as a wrong guess.
	lapsed, err := r.keys.create([]machineID{mainMachine(5)}, "het han", -time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	roomRequest(t, h, "POST", "/api/keys/"+lapsed.Key+"/claim", "", "",
		map[string]string{"controller": controller}, http.StatusForbidden)

	// A valid key for an offline region stays 404 without ever locking the
	// buyer out, however often they retry while the region is down.
	offline, err := r.keys.create([]machineID{mainMachine(6)}, "chua mo", 24*time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	for i := 0; i < codeFailLimit+3; i++ {
		roomRequest(t, h, "POST", "/api/keys/"+offline.Key+"/claim", "", "",
			map[string]string{"controller": controller}, http.StatusNotFound)
	}

	// Unknown keys still count toward the guess lockout.
	unknown, err := newKeyString()
	if err != nil {
		t.Fatal(err)
	}
	for i := 0; i < codeFailLimit; i++ {
		roomRequest(t, h, "POST", "/api/keys/"+unknown+"/claim", "", "",
			map[string]string{"controller": controller}, http.StatusNotFound)
	}
	roomRequest(t, h, "POST", "/api/keys/"+unknown+"/claim", "", "",
		map[string]string{"controller": controller}, http.StatusTooManyRequests)
}

func TestAdminKeysRequirePublisherAndExtend(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()

	roomRequest(t, h, "GET", "/api/admin/keys", "", "", nil, http.StatusUnauthorized)
	roomRequest(t, h, "POST", "/api/admin/keys", "", "",
		map[string]any{"region": 5, "days": 1}, http.StatusUnauthorized)

	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 5, "days": 1, "note": ""}, http.StatusCreated)
	created := decodeBody(t, w)
	keyID := created["id"].(string)
	before := created["expiresAt"].(float64)

	w = roomRequest(t, h, "POST", "/api/admin/keys/"+keyID+"/extend", r.publisherKey, "",
		map[string]any{"days": 7}, http.StatusOK)
	extended := decodeBody(t, w)
	if extended["expiresAt"].(float64) <= before {
		t.Fatal("extend did not move the expiry forward")
	}

	w = roomRequest(t, h, "GET", "/api/admin/keys", r.publisherKey, "", nil, http.StatusOK)
	list := decodeBody(t, w)
	if keys := list["keys"].([]any); len(keys) != 1 {
		t.Fatalf("admin list has %d keys, want 1", len(keys))
	}
}

// After the viewer disconnects, an instant re-entry must NOT land on the
// draining session (its peer is already gone); once the drain window has
// passed, the same session is claimable again.
func TestKeyClaimDrainsAfterViewerLeaves(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	sessionID, hostToken := liveRoom(t, r, h, 7)
	code, _ := r.regions.codeOf(mainMachine(7))
	// A published offer marks a real WebRTC session whose peer can die.
	roomRequest(t, h, "POST", "/api/sessions/"+sessionID+"/offer", hostToken, "",
		map[string]string{"type": "offer", "sdp": "v=0\r\ns=offer\r\n"}, http.StatusNoContent)
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	created, err := r.keys.create([]machineID{mainMachine(7)}, "Khach A", time.Hour)
	if err != nil {
		t.Fatalf("create: %v", err)
	}
	roomRequest(t, h, "POST", "/api/keys/"+created.Key+"/claim", "", "",
		map[string]string{"controller": controller}, http.StatusOK)
	roomRequest(t, h, "DELETE", "/api/sessions/"+sessionID+"/viewer", controller, "",
		nil, http.StatusNoContent)
	// Instant re-entry is refused as offline while the session drains.
	w := roomRequest(t, h, "POST", "/api/keys/"+created.Key+"/claim", "", "",
		map[string]string{"controller": controller}, http.StatusNotFound)
	_ = w
	roomRequest(t, h, "POST", "/api/rooms/"+code+"/claim", "", "",
		map[string]string{"controller": controller}, http.StatusNotFound)
	// After the window, the same session accepts a claim again.
	r.mu.Lock()
	r.sessions[sessionID].drainingSince = time.Now().Add(-2 * time.Minute)
	r.mu.Unlock()
	roomRequest(t, h, "POST", "/api/keys/"+created.Key+"/claim", "", "",
		map[string]string{"controller": controller}, http.StatusOK)
}

// Keys can be sold by the hour or by the minute (trials): create and
// extend accept "hours"/"minutes", and the minimum lifetime is five
// minutes.
func TestAdminKeysByTheHour(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	before := time.Now()
	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 9, "hours": 5, "note": "theo gio"}, http.StatusCreated)
	created := decodeBody(t, w)
	expires := time.UnixMilli(int64(created["expiresAt"].(float64)))
	if expires.Before(before.Add(4*time.Hour+30*time.Minute)) || expires.After(before.Add(5*time.Hour+30*time.Minute)) {
		t.Fatalf("hour key expiry = %v, want about +5h", expires)
	}
	roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 9, "minutes": 2}, http.StatusBadRequest)
	// Short keys are sold by the minute (30 here); the floor is five.
	// A different machine: region 9 already has a live key, and the
	// admin endpoint refuses a second one for the same machine.
	w = roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 10, "minutes": 30, "note": "dung thu"}, http.StatusCreated)
	trial := decodeBody(t, w)
	trialExpires := time.UnixMilli(int64(trial["expiresAt"].(float64)))
	if trialExpires.Before(before.Add(25*time.Minute)) || trialExpires.After(before.Add(35*time.Minute)) {
		t.Fatalf("trial key expiry = %v, want about +30m", trialExpires)
	}
	id := created["id"].(string)
	w = roomRequest(t, h, "POST", "/api/admin/keys/"+id+"/extend", r.publisherKey, "",
		map[string]any{"hours": 2}, http.StatusOK)
	extended := decodeBody(t, w)
	newExpires := time.UnixMilli(int64(extended["expiresAt"].(float64)))
	if newExpires.Before(expires.Add(90*time.Minute)) || newExpires.After(expires.Add(150*time.Minute)) {
		t.Fatalf("extend by hours: expiry = %v, want %v + 2h", newExpires, expires)
	}
}

// One key can rent several regions: the info endpoint lists them with live
// flags, and each region is claimed separately by naming it.
func TestMultiRegionKeyInfoAndClaims(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 20)
	liveRoom(t, r, h, 21)
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}

	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{20, 21, 22}, "days": 1, "note": "thue 3 may"}, http.StatusCreated)
	created := decodeBody(t, w)
	if regions := created["regions"].([]any); len(regions) != 3 {
		t.Fatalf("created key regions = %v, want 3 entries", created["regions"])
	}
	formatted := created["key"].(string)

	// Info lists all three regions; 22 has no session, so it is offline.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/info", "", "", nil, http.StatusOK)
	info := decodeBody(t, w)
	byRegion := map[int]bool{}
	for _, raw := range info["regions"].([]any) {
		entry := raw.(map[string]any)
		byRegion[int(entry["region"].(float64))] = entry["live"].(bool)
	}
	if !byRegion[20] || !byRegion[21] || byRegion[22] {
		t.Fatalf("info live flags = %v, want 20/21 live and 22 offline", byRegion)
	}
	if _, ok := info["keyExpiresAt"]; !ok {
		t.Fatal("info response is missing keyExpiresAt")
	}

	// A multi-region key cannot claim without naming a region...
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]string{"controller": controller}, http.StatusBadRequest)
	// ...nor claim a region it does not cover.
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller, "region": 7}, http.StatusBadRequest)
	// Each covered region claims independently.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller, "region": 21}, http.StatusOK)
	if claim := decodeBody(t, w); claim["region"] != float64(21) {
		t.Fatalf("claim region = %v, want 21", claim["region"])
	}
	// The offline covered region stays a plain 404.
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller, "region": 22}, http.StatusNotFound)

	// Invalid region sets are refused at creation.
	roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{20, 20}, "days": 1}, http.StatusBadRequest)
	roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{}, "days": 1}, http.StatusBadRequest)
	roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{65}, "days": 1}, http.StatusBadRequest)
}

// A machine with a still-valid key cannot be sold again from the
// admin page: the second create is refused until the old key is
// revoked, deleted or expired.
func TestAdminCreateRefusedWhileMachineRented(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 7, "days": 1, "note": "khach dang thue"}, http.StatusCreated)
	id := decodeBody(t, w)["id"].(string)
	roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 7, "days": 1}, http.StatusConflict)
	// A different machine is unaffected.
	roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 8, "days": 1}, http.StatusCreated)
	// Revoking the renter frees the machine for a new key.
	roomRequest(t, h, "POST", "/api/admin/keys/"+id+"/revoke", r.publisherKey, "", nil, http.StatusOK)
	roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"region": 7, "days": 1}, http.StatusCreated)
}
