package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestAutoMateCommandsAndStateAreBoundToTheClaimedSession(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session)}
	h := r.handler()
	q := httptest.NewRequest("POST", "/api/sessions", nil)
	q.Header.Set("Authorization", "Bearer "+r.publisherKey)
	q.Header.Set("X-Ant-Auto-Mate", "1")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	var room struct {
		ID, HostToken, ViewerToken string
		AutoMate                   bool
	}
	if err := json.Unmarshal(w.Body.Bytes(), &room); err != nil || w.Code != http.StatusCreated || !room.AutoMate {
		t.Fatalf("could not create AutoMate room: HTTP %d, %v", w.Code, err)
	}
	base := "/api/sessions/" + room.ID
	viewerPath, hostPath := base+"/automate", base+"/automate/host"
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	request(t, h, "POST", base+"/claim", room.ViewerToken, map[string]string{"controller": controller}, http.StatusOK)
	report := func(state string, ack int) *autoMateCommand {
		t.Helper()
		w := request(t, h, "POST", hostPath, room.HostToken,
			map[string]any{"state": state, "ack": ack}, http.StatusOK)
		var reply struct{ Command *autoMateCommand }
		if err := json.Unmarshal(w.Body.Bytes(), &reply); err != nil {
			t.Fatal(err)
		}
		return reply.Command
	}
	checkState := func(state string, pending bool) {
		t.Helper()
		w := request(t, h, "GET", viewerPath, controller, nil, http.StatusOK)
		var got struct {
			State   string
			Pending bool
		}
		if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil || got.State != state || got.Pending != pending {
			t.Fatalf("wanted state=%q, pending=%t, got %s (%v)", state, pending, w.Body, err)
		}
	}
	on := map[string]bool{"enabled": true}
	off := map[string]bool{"enabled": false}
	// No host report yet: the state is unavailable and commands are refused.
	request(t, h, "POST", viewerPath, controller, on, http.StatusConflict)
	report("unassigned", 0)
	checkState("unassigned", false)
	// An unassigned region refuses start commands too.
	request(t, h, "POST", viewerPath, controller, on, http.StatusConflict)
	report("off", 0)
	request(t, h, "GET", viewerPath, room.ViewerToken, nil, http.StatusNotFound)
	request(t, h, "POST", viewerPath, room.HostToken, on, http.StatusNotFound)
	request(t, h, "POST", hostPath, controller, map[string]string{"state": "on"}, http.StatusNotFound)
	request(t, h, "POST", hostPath, room.HostToken, map[string]string{"state": "bogus"}, http.StatusBadRequest)
	request(t, h, "POST", viewerPath, controller, on, http.StatusOK)
	request(t, h, "POST", viewerPath, controller, off, http.StatusConflict)
	checkState("off", true)
	start := report("off", 0)
	if start == nil || !start.Enabled {
		t.Fatalf("host did not receive start: %+v", start)
	}
	if duplicate := report("off", 0); duplicate == nil || duplicate.ID != start.ID {
		t.Fatalf("unacknowledged command changed: %+v", duplicate)
	}
	if report("on", start.ID) != nil {
		t.Fatal("acked command was delivered again")
	}
	checkState("on", false)
	// A queued instance still counts as active: asking to start again is a
	// no-op, asking to stop delivers a command.
	report("queued", start.ID)
	request(t, h, "POST", viewerPath, controller, on, http.StatusOK)
	checkState("queued", false)
	request(t, h, "POST", viewerPath, controller, off, http.StatusOK)
	stop := report("queued", start.ID)
	if stop == nil || stop.Enabled || stop.ID <= start.ID {
		t.Fatalf("host did not receive stop: %+v", stop)
	}
	report("off", stop.ID)
	checkState("off", false)

	// A command left unacked past its expiry is never delivered.
	request(t, h, "POST", viewerPath, controller, on, http.StatusOK)
	r.mu.Lock()
	r.sessions[room.ID].autoMate.command.expires = time.Now().Add(-time.Second)
	r.mu.Unlock()
	if report("off", stop.ID) != nil {
		t.Fatal("delivered expired command")
	}
	checkState("off", false)

	// A stale host report reads back as unavailable.
	r.mu.Lock()
	r.sessions[room.ID].autoMate.reportedAt = time.Now().Add(-autoMateTimeout - time.Second)
	r.mu.Unlock()
	checkState("unavailable", false)

	request(t, h, "DELETE", base, room.HostToken, nil, http.StatusNoContent)
	request(t, h, "GET", viewerPath, controller, nil, http.StatusNotFound)
}

func TestAutoMateVariablesAndSchemaSurviveTheRoundTrip(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session)}
	h := r.handler()
	q := httptest.NewRequest("POST", "/api/sessions", nil)
	q.Header.Set("Authorization", "Bearer "+r.publisherKey)
	q.Header.Set("X-Ant-Auto-Mate", "1")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	var room struct {
		ID, HostToken, ViewerToken string
		AutoMate                   bool
	}
	if err := json.Unmarshal(w.Body.Bytes(), &room); err != nil || w.Code != http.StatusCreated || !room.AutoMate {
		t.Fatalf("could not create AutoMate room: HTTP %d, %v", w.Code, err)
	}
	base := "/api/sessions/" + room.ID
	viewerPath, hostPath := base+"/automate", base+"/automate/host"
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	request(t, h, "POST", base+"/claim", room.ViewerToken, map[string]string{"controller": controller}, http.StatusOK)

	schema := []autoMateVariable{
		{Name: "Số lần", Type: "NUMBER", InitialValue: "3"},
		{Name: "Chế độ", Type: "DROPDOWN", InitialValue: "Nhanh", Options: []string{"Nhanh", "Chậm"}, Group: "Chung"},
		{Name: "", Type: "STRING", InitialValue: "dropped: no name"},
	}
	report := func(state string, ack int) *autoMateCommand {
		t.Helper()
		w := request(t, h, "POST", hostPath, room.HostToken,
			map[string]any{"state": state, "ack": ack, "macroName": "Farm vàng", "variables": schema}, http.StatusOK)
		var reply struct{ Command *autoMateCommand }
		if err := json.Unmarshal(w.Body.Bytes(), &reply); err != nil {
			t.Fatal(err)
		}
		return reply.Command
	}
	report("off", 0)

	// The viewer GET in the off state carries the sanitized schema.
	w = request(t, h, "GET", viewerPath, controller, nil, http.StatusOK)
	var view struct {
		State     string
		MacroName string
		Variables []autoMateVariable
	}
	if err := json.Unmarshal(w.Body.Bytes(), &view); err != nil {
		t.Fatal(err)
	}
	if view.State != "off" || view.MacroName != "Farm vàng" || len(view.Variables) != 2 {
		t.Fatalf("schema not served to viewer: %s", w.Body)
	}
	if view.Variables[1].Group != "Chung" || len(view.Variables[1].Options) != 2 {
		t.Fatalf("dropdown definition mangled: %+v", view.Variables[1])
	}

	// A start with variables delivers exactly those variables to the host;
	// an over-long value is dropped entry-wise, the toggle still succeeds.
	vars := map[string]string{"Số lần": "5", "Chế độ": "Chậm", "Bật": "true",
		"Quá dài": strings.Repeat("x", autoMateMaxValueLen+1)}
	request(t, h, "POST", viewerPath, controller,
		map[string]any{"enabled": true, "variables": vars}, http.StatusOK)
	start := report("off", 0)
	if start == nil || !start.Enabled {
		t.Fatalf("host did not receive start: %+v", start)
	}
	want := map[string]string{"Số lần": "5", "Chế độ": "Chậm", "Bật": "true"}
	if len(start.Variables) != len(want) {
		t.Fatalf("variables mangled in transit: %+v", start.Variables)
	}
	for name, value := range want {
		if start.Variables[name] != value {
			t.Fatalf("variable %q = %q, want %q", name, start.Variables[name], value)
		}
	}
	report("on", start.ID)

	// Stop carries no variables.
	request(t, h, "POST", viewerPath, controller, map[string]bool{"enabled": false}, http.StatusOK)
	stop := report("on", start.ID)
	if stop == nil || stop.Enabled || len(stop.Variables) != 0 {
		t.Fatalf("stop command should be plain: %+v", stop)
	}
	report("off", stop.ID)
}
