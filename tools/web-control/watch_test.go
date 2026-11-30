package main

import (
	"bytes"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func previewPost(t *testing.T, h http.Handler, sessionID, token string, body []byte) *httptest.ResponseRecorder {
	t.Helper()
	q := httptest.NewRequest("POST", "/api/sessions/"+sessionID+"/preview", bytes.NewReader(body))
	q.Header.Set("Authorization", "Bearer "+token)
	q.Header.Set("Content-Type", "image/jpeg")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	return w
}

func previewGet(t *testing.T, h http.Handler, sessionID, token string) *httptest.ResponseRecorder {
	t.Helper()
	q := httptest.NewRequest("GET", "/api/sessions/"+sessionID+"/preview.jpg", nil)
	q.Header.Set("Authorization", "Bearer "+token)
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	return w
}

// View-only watching: a key holder registers as a watcher without taking
// the controller slot, the host poll reports the region as watched, the
// host publishes snapshots the watcher (and only the watcher) can read,
// and leaving releases the region again.
func TestWatchPeek(t *testing.T) {
	previousWait := hostPollWait
	hostPollWait = 50 * time.Millisecond
	defer func() { hostPollWait = previousWait }()

	r := keyRelay(t)
	h := r.handler()
	sessionID, hostToken := liveRoom(t, r, h, 14)
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}

	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{14}, "days": 1}, http.StatusCreated)
	formatted := decodeBody(t, w)["key"].(string)

	// Watching does not need — and does not take — the controller slot.
	w = roomRequest(t, h, "POST", "/api/keys/"+formatted+"/watch", "", "",
		map[string]any{"region": 14}, http.StatusOK)
	watch := decodeBody(t, w)
	watchToken := watch["watchToken"].(string)
	r.mu.Lock()
	claimed := r.find(sessionID).controller != ""
	r.mu.Unlock()
	if claimed {
		t.Fatal("watching took the controller slot")
	}

	// The host poll now reports region 14 as watched.
	w = roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusOK)
	watchRegions := decodeBody(t, w)["watchRegions"].([]any)
	if len(watchRegions) != 1 || watchRegions[0] != float64(14) {
		t.Fatalf("poll watchRegions = %v, want [14]", watchRegions)
	}

	// No snapshot yet: the watcher gets 204; strangers get 404.
	roomRequest(t, h, "GET", "/api/sessions/"+sessionID+"/preview.jpg", watchToken, "", nil, http.StatusNoContent)
	roomRequest(t, h, "GET", "/api/sessions/"+sessionID+"/preview.jpg", controller, "", nil, http.StatusNotFound)

	// The host publishes a snapshot; the watcher can read it back. A
	// wrong host token cannot publish.
	if bad := previewPost(t, h, sessionID, "wrong", []byte("x")); bad.Code != http.StatusNotFound {
		t.Fatalf("publish with wrong token = %d, want 404", bad.Code)
	}
	if req := previewPost(t, h, sessionID, hostToken, []byte("\xff\xd8\xff\xe0jpeg")); req.Code != http.StatusNoContent {
		t.Fatalf("publish preview = %d, want 204", req.Code)
	}
	got := previewGet(t, h, sessionID, watchToken)
	if got.Code != http.StatusOK || got.Body.String() != "\xff\xd8\xff\xe0jpeg" {
		t.Fatalf("watcher preview = %d %q", got.Code, got.Body.String())
	}

	// Watching never blocks the real claim, and leaving unwatches.
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller}, http.StatusOK)
	roomRequest(t, h, "DELETE", "/api/sessions/"+sessionID+"/watch", watchToken, "", nil, http.StatusNoContent)
	roomRequest(t, h, "GET", "/api/sessions/"+sessionID+"/preview.jpg", watchToken, "", nil, http.StatusNotFound)
	w = roomRequest(t, h, "POST", "/api/host/poll", r.publisherKey, "", nil, http.StatusOK)
	if regions := decodeBody(t, w)["watchRegions"].([]any); len(regions) != 0 {
		t.Fatalf("poll watchRegions after leave = %v, want []", regions)
	}
}
