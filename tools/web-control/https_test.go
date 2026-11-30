package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestHTTPSFrameAndInputRoles(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session), useHTTPS: true}
	h := r.handler()
	request(t, h, "POST", "/api/sessions", r.publisherKey, nil, http.StatusUpgradeRequired)
	q := httptest.NewRequest("POST", "/api/sessions", nil)
	q.Header.Set("Authorization", "Bearer "+r.publisherKey)
	q.Header.Set("X-Ant-HTTPS-Relay", "1")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	var room struct{ ID, HostToken, ViewerToken, Transport string }
	if err := json.Unmarshal(w.Body.Bytes(), &room); err != nil || w.Code != http.StatusCreated || room.Transport != "https" {
		t.Fatalf("create room got %d transport=%q: %v", w.Code, room.Transport, err)
	}
	base := "/api/sessions/" + room.ID
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	request(t, h, "GET", base+"/ready", room.HostToken, nil, http.StatusNoContent)
	request(t, h, "POST", base+"/claim", room.ViewerToken, map[string]string{"controller": controller}, http.StatusOK)
	request(t, h, "GET", base+"/ready", room.HostToken, nil, http.StatusOK)

	postBinary := func(path, role string, data []byte, status int) *httptest.ResponseRecorder {
		t.Helper()
		q := httptest.NewRequest("POST", base+path, bytes.NewReader(data))
		q.Header.Set("Authorization", "Bearer "+role)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, q)
		if w.Code != status {
			t.Fatalf("POST %s got %d want %d", path, w.Code, status)
		}
		return w
	}
	jpeg := []byte{0xff, 0xd8, 0xff, 0xd9}
	postBinary("/frame", controller, jpeg, http.StatusNotFound)
	postBinary("/frame", room.HostToken, []byte{0, 1}, http.StatusBadRequest)
	postBinary("/frame", room.HostToken, jpeg, http.StatusNoContent)
	request(t, h, "GET", base+"/frame?after=0", room.ViewerToken, nil, http.StatusNotFound)
	frame := request(t, h, "GET", base+"/frame?after=0", controller, nil, http.StatusOK)
	if frame.Header().Get("X-Ant-Frame") != "1" || !bytes.Equal(frame.Body.Bytes(), jpeg) {
		t.Fatal("viewer did not receive the published frame")
	}
	back := []byte{4, 0, 0, 0, 0, 0, 0, 0, 0}
	postBinary("/input", room.HostToken, back, http.StatusNotFound)
	postBinary("/input", controller, []byte{5}, http.StatusBadRequest)
	postBinary("/input", controller, back, http.StatusNoContent)
	got := postBinary("/frame", room.HostToken, jpeg, http.StatusOK)
	if !bytes.Equal(got.Body.Bytes(), back) {
		t.Fatal("host did not receive the controller input")
	}
	postBinary("/frame", room.HostToken, jpeg, http.StatusNoContent)
	request(t, h, "DELETE", base+"/viewer", controller, nil, http.StatusNoContent)
	postBinary("/frame", room.HostToken, jpeg, http.StatusNotFound)
}
