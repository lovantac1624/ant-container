package main

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

// The admin support pack: overview counts, the usage journal and the CSV
// export all reflect what actually happened on the relay.
func TestAdminOverviewUsageAndExport(t *testing.T) {
	r := keyRelay(t)
	r.usagePath = t.TempDir() + "/ant-usage.jsonl"
	h := r.handler()
	sessionID, _ := liveRoom(t, r, h, 5)
	_ = sessionID
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}

	w := roomRequest(t, h, "POST", "/api/admin/keys", r.publisherKey, "",
		map[string]any{"regions": []int{5, 6}, "days": 1, "note": "khach B"}, http.StatusCreated)
	formatted := decodeBody(t, w)["key"].(string)
	roomRequest(t, h, "POST", "/api/keys/"+formatted+"/claim", "", "",
		map[string]any{"controller": controller, "region": 5}, http.StatusOK)

	// Overview: one active key, one live region, one player connected.
	roomRequest(t, h, "GET", "/api/admin/overview", "", "", nil, http.StatusUnauthorized)
	w = roomRequest(t, h, "GET", "/api/admin/overview", r.publisherKey, "", nil, http.StatusOK)
	overview := decodeBody(t, w)
	if overview["keysActive"] != float64(1) || overview["regionsLive"] != float64(1) ||
		overview["regionsBusy"] != float64(1) {
		t.Fatalf("overview = %v", overview)
	}

	// The journal recorded creation and the claim, newest first.
	w = roomRequest(t, h, "GET", "/api/admin/usage", r.publisherKey, "", nil, http.StatusOK)
	entries := decodeBody(t, w)["entries"].([]any)
	if len(entries) != 2 {
		t.Fatalf("usage entries = %d, want 2", len(entries))
	}
	if entries[0].(map[string]any)["event"] != "claim" ||
		entries[1].(map[string]any)["event"] != "key_created" {
		t.Fatalf("usage order = %v", entries)
	}

	// The CSV export carries the sold key.
	req := httptest.NewRequest("GET", "/api/admin/keys/export", nil)
	req.Header.Set("Authorization", "Bearer "+r.publisherKey)
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	if rec.Code != http.StatusOK || !strings.Contains(rec.Body.String(), formatted) {
		t.Fatalf("export = %d %q", rec.Code, rec.Body.String())
	}
}
