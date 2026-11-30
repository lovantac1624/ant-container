package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func TestXepGachCommandsAndStateAreBoundToTheClaimedSession(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session)}
	h := r.handler()
	q := httptest.NewRequest("POST", "/api/sessions", nil)
	q.Header.Set("Authorization", "Bearer "+r.publisherKey)
	q.Header.Set("X-Ant-Xep-Gach", "1")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	var room struct {
		ID, HostToken, ViewerToken string
		XepGach                    bool
	}
	if err := json.Unmarshal(w.Body.Bytes(), &room); err != nil || w.Code != http.StatusCreated || !room.XepGach {
		t.Fatalf("could not create Xếp Gạch room: HTTP %d, %v", w.Code, err)
	}
	base := "/api/sessions/" + room.ID
	viewerPath, hostPath := base+"/xep-gach", base+"/xep-gach/host"
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	request(t, h, "POST", base+"/claim", room.ViewerToken, map[string]string{"controller": controller}, http.StatusOK)
	report := func(state string, ack int) *xepGachCommand {
		t.Helper()
		w := request(t, h, "POST", hostPath, room.HostToken,
			map[string]any{"state": state, "ack": ack}, http.StatusOK)
		var reply struct{ Command *xepGachCommand }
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
	request(t, h, "POST", viewerPath, controller, on, http.StatusConflict)
	report("off", 0)
	request(t, h, "GET", viewerPath, room.ViewerToken, nil, http.StatusNotFound)
	request(t, h, "POST", viewerPath, room.HostToken, on, http.StatusNotFound)
	request(t, h, "POST", hostPath, controller, map[string]string{"state": "on"}, http.StatusNotFound)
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
	request(t, h, "POST", viewerPath, controller, off, http.StatusOK)
	stop := report("on", start.ID)
	if stop == nil || stop.Enabled || stop.ID <= start.ID {
		t.Fatalf("host did not receive stop: %+v", stop)
	}
	report("off", stop.ID)
	checkState("off", false)
	report("on", stop.ID)
	checkState("on", false)

	request(t, h, "POST", viewerPath, controller, off, http.StatusOK)
	r.mu.Lock()
	r.sessions[room.ID].xepGach.command.expires = time.Now().Add(-time.Second)
	r.mu.Unlock()
	if report("on", stop.ID) != nil {
		t.Fatal("delivered expired command")
	}
	checkState("on", false)
	request(t, h, "DELETE", base, room.HostToken, nil, http.StatusNoContent)
	request(t, h, "GET", viewerPath, controller, nil, http.StatusNotFound)
}
