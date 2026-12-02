package main

import (
	"bytes"
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/coder/websocket"
)

func TestWebSocketInputDoesNotWaitForAnotherFrame(t *testing.T) {
	publisher, controller := "host-token-for-test", "controller-token-for-test"
	s := &session{
		host: publisher, controller: controller, expires: time.Now().Add(time.Minute), ended: make(chan struct{}),
		https: &httpsSession{stream: true, frameReady: make(chan struct{}), inputReady: make(chan struct{}), lastViewer: time.Now()},
	}
	r := &relay{useHTTPS: true, sessions: map[string]*session{"test": s}}
	srv := httptest.NewServer(r.handler())
	defer srv.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 4*time.Second)
	defer cancel()
	room := "ws" + strings.TrimPrefix(srv.URL, "http") + "/api/sessions/test"
	bad, rejected, err := websocket.Dial(ctx, room+"/stream", &websocket.DialOptions{Subprotocols: []string{streamProtocol, "ant-auth.invalid"}})
	if bad != nil {
		bad.CloseNow()
	}
	if err == nil || rejected == nil || rejected.StatusCode != http.StatusNotFound {
		t.Fatalf("unauthorized viewer was not rejected: %v", err)
	}
	if rejected.Body != nil {
		io.Copy(io.Discard, rejected.Body)
		rejected.Body.Close()
	}
	viewer, _, err := websocket.Dial(ctx, room+"/stream", &websocket.DialOptions{Subprotocols: []string{streamProtocol, "ant-auth." + controller}})
	if err != nil {
		t.Fatal(err)
	}
	defer viewer.CloseNow()
	if viewer.Subprotocol() != streamProtocol {
		t.Fatal("controller secret must not be echoed as the negotiated protocol")
	}
	host, _, err := websocket.Dial(ctx, room+"/publisher", &websocket.DialOptions{
		HTTPHeader: http.Header{"Authorization": []string{"Bearer " + publisher}},
	})
	if err != nil {
		t.Fatal(err)
	}
	defer host.CloseNow()

	jpeg := []byte{0xff, 0xd8, 0xff, 0xd9}
	if err := host.Write(ctx, websocket.MessageBinary, jpeg); err != nil {
		t.Fatal(err)
	}
	if kind, frame, err := viewer.Read(ctx); err != nil || kind != websocket.MessageBinary || !bytes.Equal(frame, jpeg) {
		t.Fatalf("viewer did not receive frame: %v", err)
	}
	back := []byte{4, 0, 0, 0, 0, 0, 0, 0, 0}
	if err := viewer.Write(ctx, websocket.MessageBinary, back); err != nil {
		t.Fatal(err)
	}
	if kind, input, err := host.Read(ctx); err != nil || kind != websocket.MessageBinary || !bytes.Equal(input, back) {
		t.Fatalf("input was not delivered independently of frames: %v", err)
	}
}

// Regression for the 2026-12-02 live failure: a viewer socket dropping
// right after the claim removed the host's whole standing session, so
// the host's first frame post and the viewer's fallback poll both got
// 404 and the visit died within a second. The session must survive a
// viewer socket close with its controller slot freed for a re-claim.
func TestViewerSocketCloseKeepsStandingSession(t *testing.T) {
	publisher, controller := "host-token-for-test", "controller-token-for-test"
	s := &session{
		host: publisher, controller: controller, code: "TESTCODE1234567890",
		claimedAt: time.Now(), expires: time.Now().Add(time.Minute), ended: make(chan struct{}),
		https: &httpsSession{stream: true, frameReady: make(chan struct{}), inputReady: make(chan struct{}), lastViewer: time.Now()},
	}
	r := &relay{useHTTPS: true, sessions: map[string]*session{"test": s}}
	srv := httptest.NewServer(r.handler())
	defer srv.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 4*time.Second)
	defer cancel()
	room := "ws" + strings.TrimPrefix(srv.URL, "http") + "/api/sessions/test"
	viewer, _, err := websocket.Dial(ctx, room+"/stream", &websocket.DialOptions{Subprotocols: []string{streamProtocol, "ant-auth." + controller}})
	if err != nil {
		t.Fatal(err)
	}
	_ = viewer.CloseNow()

	deadline := time.Now().Add(3 * time.Second)
	for {
		r.mu.Lock()
		alive := r.sessions["test"] == s
		freed := s.controller == ""
		r.mu.Unlock()
		if alive && freed {
			return
		}
		if !alive {
			t.Fatal("viewer socket close removed the standing session")
		}
		if time.Now().After(deadline) {
			t.Fatal("viewer socket close did not free the controller slot")
		}
		time.Sleep(20 * time.Millisecond)
	}
}
