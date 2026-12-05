package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func roomRelay() *relay {
	return &relay{publisherKey: "test-publisher-secret-xxxxxxxx",
		sessions: make(map[string]*session), byCode: make(map[string]string),
		codeFails: make(map[string][]time.Time)}
}

func roomRequest(t *testing.T, h http.Handler, method, path, token, roomCode string, body any, want int) *httptest.ResponseRecorder {
	t.Helper()
	var data []byte
	if body != nil {
		var err error
		data, err = json.Marshal(body)
		if err != nil {
			t.Fatal(err)
		}
	}
	q := httptest.NewRequest(method, path, bytes.NewReader(data))
	if token != "" {
		q.Header.Set("Authorization", "Bearer "+token)
	}
	if roomCode != "" {
		q.Header.Set("X-Ant-Room-Code", roomCode)
	}
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	if w.Code != want {
		t.Fatalf("%s %s got %d want %d: %s", method, path, w.Code, want, w.Body)
	}
	return w
}

func TestStandingRoomLifecycle(t *testing.T) {
	r := roomRelay()
	h := r.handler()
	code, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	// A one-shot link session cannot be renewed.
	plain := roomRequest(t, h, "POST", "/api/sessions", r.publisherKey, "", nil, http.StatusCreated)
	var plainInfo struct{ ID, HostToken string }
	if err := json.Unmarshal(plain.Body.Bytes(), &plainInfo); err != nil {
		t.Fatal(err)
	}
	roomRequest(t, h, "POST", "/api/sessions/"+plainInfo.ID+"/renew", plainInfo.HostToken, "", nil, http.StatusNotFound)

	created := roomRequest(t, h, "POST", "/api/sessions", r.publisherKey, code, nil, http.StatusCreated)
	var info struct {
		ID, HostToken, ViewerToken string
		ExpiresAt                  int64
	}
	if err := json.Unmarshal(created.Body.Bytes(), &info); err != nil {
		t.Fatal(err)
	}
	// A duplicate create replaces a session no viewer has connected to:
	// an orphaned room must not lock its region out until the TTL
	// lapses. The replacement is the session later claims reach.
	second := roomRequest(t, h, "POST", "/api/sessions", r.publisherKey, code, nil, http.StatusCreated)
	if err := json.Unmarshal(second.Body.Bytes(), &info); err != nil {
		t.Fatal(err)
	}
	// Malformed codes are rejected at creation time.
	roomRequest(t, h, "POST", "/api/sessions", r.publisherKey, "short", nil, http.StatusBadRequest)

	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	other, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	claim := roomRequest(t, h, "POST", "/api/rooms/"+code+"/claim", "", "", map[string]string{"controller": controller}, http.StatusOK)
	var claimed struct{ ID string }
	if err := json.Unmarshal(claim.Body.Bytes(), &claimed); err != nil {
		t.Fatal(err)
	}
	if claimed.ID != info.ID {
		t.Fatalf("claimed session %q, want %q", claimed.ID, info.ID)
	}
	roomRequest(t, h, "POST", "/api/rooms/"+code+"/claim", "", "", map[string]string{"controller": other}, http.StatusConflict)
	roomRequest(t, h, "POST", "/api/rooms/"+code+"/claim", "", "", map[string]string{"controller": controller}, http.StatusOK)

	// Only the host may renew, and renewal pushes the expiry back out to the
	// full TTL even when the session was about to lapse.
	r.mu.Lock()
	r.sessions[info.ID].expires = time.Now().Add(time.Minute)
	r.mu.Unlock()
	roomRequest(t, h, "POST", "/api/sessions/"+info.ID+"/renew", info.ViewerToken, "", nil, http.StatusNotFound)
	renewed := roomRequest(t, h, "POST", "/api/sessions/"+info.ID+"/renew", info.HostToken, "", nil, http.StatusOK)
	var renewBody struct{ ExpiresAt int64 }
	if err := json.Unmarshal(renewed.Body.Bytes(), &renewBody); err != nil {
		t.Fatal(err)
	}
	if want := time.Now().Add(sessionTTL - time.Minute).UnixMilli(); renewBody.ExpiresAt < want {
		t.Fatalf("renewal did not restore the full TTL: got %d, want >= %d", renewBody.ExpiresAt, want)
	}

	// A viewer leaving a standing room frees the slot without ending the room.
	roomRequest(t, h, "DELETE", "/api/sessions/"+info.ID+"/viewer", controller, "", nil, http.StatusNoContent)
	roomRequest(t, h, "POST", "/api/rooms/"+code+"/claim", "", "", map[string]string{"controller": other}, http.StatusOK)

	// Ending the session releases the code for reuse.
	roomRequest(t, h, "DELETE", "/api/sessions/"+info.ID, info.HostToken, "", nil, http.StatusNoContent)
	roomRequest(t, h, "POST", "/api/rooms/"+code+"/claim", "", "", map[string]string{"controller": controller}, http.StatusNotFound)
	roomRequest(t, h, "POST", "/api/sessions", r.publisherKey, code, nil, http.StatusCreated)
}

func TestRoomCodeGuessLockout(t *testing.T) {
	r := roomRelay()
	h := r.handler()
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	unknown, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	for i := 0; i < codeFailLimit; i++ {
		roomRequest(t, h, "POST", "/api/rooms/"+unknown+"/claim", "", "", map[string]string{"controller": controller}, http.StatusNotFound)
	}
	roomRequest(t, h, "POST", "/api/rooms/"+unknown+"/claim", "", "", map[string]string{"controller": controller}, http.StatusTooManyRequests)
}

func TestKnownOfflineCodeNeverLocksOut(t *testing.T) {
	r := roomRelay()
	r.regions = loadRegionRegistry(t.TempDir() + "/ant-rooms.json")
	code, err := r.regions.codeFor(mainMachine(7), "")
	if err != nil {
		t.Fatal(err)
	}
	h := r.handler()
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	// The region is registered but offline (standing session between
	// attempts): repeated claims stay 404 and never trip the guess lockout.
	for i := 0; i < codeFailLimit+3; i++ {
		roomRequest(t, h, "POST", "/api/rooms/"+code+"/claim", "", "", map[string]string{"controller": controller}, http.StatusNotFound)
	}
}

func TestStandingRoomRecreateReplacesOrphan(t *testing.T) {
	r := roomRelay()
	h := r.handler()
	code, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	first := roomRequest(t, h, "POST", "/api/sessions", r.publisherKey, code, nil, http.StatusCreated)
	var firstInfo struct{ ID, HostToken string }
	if err := json.Unmarshal(first.Body.Bytes(), &firstInfo); err != nil {
		t.Fatal(err)
	}
	// No viewer ever connected: a fresh create with the same code (the
	// app re-sharing after a restart whose close never reached the
	// relay) takes over instead of failing with 409 until the TTL.
	second := roomRequest(t, h, "POST", "/api/sessions", r.publisherKey, code, nil, http.StatusCreated)
	var secondInfo struct{ ID, HostToken string }
	if err := json.Unmarshal(second.Body.Bytes(), &secondInfo); err != nil {
		t.Fatal(err)
	}
	if secondInfo.ID == firstInfo.ID {
		t.Fatal("recreate returned the orphaned session")
	}
	roomRequest(t, h, "POST", "/api/sessions/"+firstInfo.ID+"/renew", firstInfo.HostToken, "", nil, http.StatusNotFound)

	// A session with a connected viewer stays protected: claim it,
	// complete the handshake, and a recreate must conflict.
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	roomRequest(t, h, "POST", "/api/rooms/"+code+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)
	roomRequest(t, h, "POST", "/api/sessions/"+secondInfo.ID+"/offer", secondInfo.HostToken, "",
		map[string]any{"type": "offer", "sdp": "v=0\r\noffer"}, http.StatusNoContent)
	roomRequest(t, h, "POST", "/api/sessions/"+secondInfo.ID+"/answer", controller, "",
		map[string]any{"type": "answer", "sdp": "v=0\r\nanswer"}, http.StatusNoContent)
	roomRequest(t, h, "POST", "/api/sessions", r.publisherKey, code, nil, http.StatusConflict)
}
