package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func request(t *testing.T, h http.Handler, method, path, token string, body any, want int) *httptest.ResponseRecorder {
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
	w := httptest.NewRecorder()
	h.ServeHTTP(w, q)
	if w.Code != want {
		t.Fatalf("%s %s got %d want %d: %s", method, path, w.Code, want, w.Body)
	}
	return w
}

func TestOneControllerAndRoleBoundSignaling(t *testing.T) {
	r := relay{publisherKey: "test-publisher-secret-xxxxxxxx", sessions: make(map[string]*session)}
	h := r.handler()
	request(t, h, "POST", "/api/sessions", "", nil, http.StatusUnauthorized)
	created := request(t, h, "POST", "/api/sessions", r.publisherKey, nil, http.StatusCreated)
	var info struct{ ID, HostToken, ViewerToken string }
	if err := json.Unmarshal(created.Body.Bytes(), &info); err != nil {
		t.Fatal(err)
	}
	if info.ID == "" || info.HostToken == info.ViewerToken {
		t.Fatal("missing or reused credentials")
	}
	base := "/api/sessions/" + info.ID
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	other, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	claim := map[string]string{"controller": controller}
	request(t, h, "POST", base+"/claim", info.ViewerToken, claim, http.StatusOK)
	request(t, h, "POST", base+"/claim", info.ViewerToken, claim, http.StatusOK)
	request(t, h, "POST", base+"/claim", info.ViewerToken, map[string]string{"controller": other}, http.StatusConflict)
	request(t, h, "GET", base+"/offer", info.ViewerToken, nil, http.StatusNotFound)
	offer := description{Type: "offer", SDP: "v=0\r\ns=offer\r\n"}
	answer := description{Type: "answer", SDP: "v=0\r\ns=answer\r\n"}
	request(t, h, "POST", base+"/answer", controller, answer, http.StatusConflict)
	request(t, h, "POST", base+"/offer", controller, offer, http.StatusNotFound)
	request(t, h, "POST", base+"/offer", info.HostToken, offer, http.StatusNoContent)
	request(t, h, "GET", base+"/offer", controller, nil, http.StatusOK)
	request(t, h, "POST", base+"/answer", controller, answer, http.StatusNoContent)
	request(t, h, "POST", base+"/answer", controller, description{Type: "answer", SDP: "v=0\r\ns=modified"}, http.StatusConflict)
	request(t, h, "GET", base+"/answer", info.HostToken, nil, http.StatusOK)
	request(t, h, "DELETE", base, controller, nil, http.StatusNotFound)
	request(t, h, "DELETE", base, info.HostToken, nil, http.StatusNoContent)
	request(t, h, "GET", base+"/offer", controller, nil, http.StatusNotFound)
}

func TestExpiredSessionCannotBeClaimed(t *testing.T) {
	room := &session{viewer: "expired-token", expires: time.Now().Add(-time.Minute), ended: make(chan struct{})}
	r := relay{sessions: map[string]*session{"expired": room}}
	controller, err := newToken(32)
	if err != nil {
		t.Fatal(err)
	}
	request(t, r.handler(), "POST", "/api/sessions/expired/claim", room.viewer, map[string]string{"controller": controller}, http.StatusNotFound)
	select {
	case <-room.ended:
	default:
		t.Fatal("expired room did not terminate")
	}
}
