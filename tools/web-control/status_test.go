package main

import (
	"net/http"
	"strings"
	"testing"
)

// The public status shows machine states and shop info — and never leaks
// a region code or a customer key.
func TestPublicStatus(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 5)
	if _, err := r.regions.codeFor(mainMachine(6), "May Sau"); err != nil {
		t.Fatal(err)
	}
	code, _ := r.regions.codeOf(mainMachine(5))

	w := roomRequest(t, h, "GET", "/api/status", "", "", nil, http.StatusOK)
	body := w.Body.String()
	if strings.Contains(body, code) {
		t.Fatal("public status leaked a region code")
	}
	status := decodeBody(t, w)
	regions := status["regions"].([]any)
	if len(regions) != 2 {
		t.Fatalf("status regions = %v", status["regions"])
	}
	states := map[int]string{}
	names := map[int]string{}
	for _, raw := range regions {
		entry := raw.(map[string]any)
		states[int(entry["region"].(float64))] = entry["state"].(string)
		names[int(entry["region"].(float64))] = entry["name"].(string)
	}
	if states[5] != "free" || states[6] != "off" {
		t.Fatalf("states = %v, want 5 free and 6 off", states)
	}
	if names[6] != "May Sau" {
		t.Fatalf("names = %v", names)
	}
}
