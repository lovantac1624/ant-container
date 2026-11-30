package main

import (
	"crypto/rand"
	"crypto/subtle"
	"embed"
	"encoding/base64"
	"encoding/json"
	"errors"
	"flag"
	"io"
	"io/fs"
	"log"
	"net/http"
	"os"
	"strings"
	"sync"
	"time"
)

//go:embed web/*
var assets embed.FS

const (
	sessionTTL  = 15 * time.Minute
	maxSessions = 64
	maxRequest  = 64 << 10
)

type iceServer struct {
	URLs       []string `json:"urls"`
	Username   string   `json:"username,omitempty"`
	Credential string   `json:"credential,omitempty"`
}

type description struct {
	Type string `json:"type"`
	SDP  string `json:"sdp"`
}

type session struct {
	host, viewer, controller       string
	expires                        time.Time
	offer, answer                  *description
	offerReady, answerReady, ended chan struct{}
	https                          *httpsSession
	xepGach                        *xepGachSession
}

type relay struct {
	mu           sync.Mutex
	sessions     map[string]*session
	publisherKey string
	ice          []iceServer
	useHTTPS     bool
}

func main() {
	addr := flag.String("listen", "127.0.0.1:8080", "HTTP address, or TLS address when a certificate is configured")
	cert := flag.String("tls-cert", "", "TLS certificate PEM")
	key := flag.String("tls-key", "", "TLS private key PEM")
	transport := flag.String("transport", "webrtc", "web control transport: webrtc or https")
	flag.Parse()
	publisherKey := os.Getenv("ANT_WEB_PUBLISHER_KEY")
	if len(publisherKey) < 24 || strings.ContainsAny(publisherKey, " \t\r\n") {
		log.Fatal("Set ANT_WEB_PUBLISHER_KEY to a random secret with at least 24 non-whitespace characters")
	}
	if (*cert == "") != (*key == "") {
		log.Fatal("-tls-cert and -tls-key must be supplied together")
	}
	if *transport != "webrtc" && *transport != "https" {
		log.Fatal("-transport must be webrtc or https")
	}
	r := &relay{publisherKey: publisherKey, sessions: make(map[string]*session), ice: []iceServer{}, useHTTPS: *transport == "https"}
	if raw := os.Getenv("ANT_WEB_ICE_SERVERS"); raw != "" {
		if err := json.Unmarshal([]byte(raw), &r.ice); err != nil || !validICE(r.ice) {
			log.Fatal("ANT_WEB_ICE_SERVERS must be a JSON array of STUN/TURN configurations")
		}
	}
	if r.ice == nil {
		r.ice = []iceServer{}
	}
	srv := &http.Server{
		Addr: *addr, Handler: r.handler(), ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout: 10 * time.Second, WriteTimeout: 12 * time.Second, IdleTimeout: 30 * time.Second,
		MaxHeaderBytes: 16 << 10,
	}
	log.Printf("Ant Container web control listening on %s", *addr)
	log.Printf("Web control transport: %s", *transport)
	if *cert != "" {
		log.Fatal(srv.ListenAndServeTLS(*cert, *key))
	}
	log.Fatal(srv.ListenAndServe())
}

func validICE(servers []iceServer) bool {
	if len(servers) > 8 {
		return false
	}
	for _, server := range servers {
		if len(server.URLs) == 0 || len(server.URLs) > 8 {
			return false
		}
		for _, url := range server.URLs {
			if !strings.HasPrefix(url, "stun:") && !strings.HasPrefix(url, "stuns:") &&
				!strings.HasPrefix(url, "turn:") && !strings.HasPrefix(url, "turns:") {
				return false
			}
		}
	}
	return true
}

func (r *relay) handler() http.Handler {
	web, err := fs.Sub(assets, "web")
	if err != nil {
		panic(err)
	}
	mux := http.NewServeMux()
	mux.HandleFunc("POST /api/sessions", r.create)
	mux.HandleFunc("POST /api/sessions/{id}/claim", r.claim)
	mux.HandleFunc("DELETE /api/sessions/{id}", r.stop)
	mux.HandleFunc("GET /api/sessions/{id}/ready", r.httpsReady)
	mux.HandleFunc("GET /api/sessions/{id}/frame", r.receiveFrame)
	mux.HandleFunc("GET /api/sessions/{id}/publisher", r.publisherSocket)
	mux.HandleFunc("GET /api/sessions/{id}/stream", r.viewerSocket)
	mux.HandleFunc("POST /api/sessions/{id}/frame", r.publishFrame)
	mux.HandleFunc("POST /api/sessions/{id}/input", r.publishInput)
	mux.HandleFunc("GET /api/sessions/{id}/xep-gach", r.viewerXepGach)
	mux.HandleFunc("POST /api/sessions/{id}/xep-gach", r.viewerXepGach)
	mux.HandleFunc("POST /api/sessions/{id}/xep-gach/host", r.hostXepGach)
	mux.HandleFunc("DELETE /api/sessions/{id}/viewer", r.disconnectViewer)
	mux.HandleFunc("POST /api/sessions/{id}/{kind}", r.publish)
	mux.HandleFunc("GET /api/sessions/{id}/{kind}", r.receive)
	mux.Handle("GET /", http.FileServer(http.FS(web)))
	return http.HandlerFunc(func(w http.ResponseWriter, q *http.Request) {
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("Referrer-Policy", "no-referrer")
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src blob:; media-src 'self' blob:; base-uri 'none'; frame-ancestors 'none'")
		mux.ServeHTTP(w, q)
	})
}

func newToken(size int) (string, error) {
	b := make([]byte, size)
	if _, err := rand.Read(b); err != nil {
		return "", err
	}
	return base64.RawURLEncoding.EncodeToString(b), nil
}

func tokenMatches(expected string, q *http.Request) bool {
	actual, ok := strings.CutPrefix(q.Header.Get("Authorization"), "Bearer ")
	return ok && expected != "" && subtle.ConstantTimeCompare([]byte(expected), []byte(actual)) == 1
}

func writeJSON(w http.ResponseWriter, status int, value any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(value)
}

func decodeJSON(w http.ResponseWriter, q *http.Request, dst any) bool {
	defer q.Body.Close()
	d := json.NewDecoder(http.MaxBytesReader(w, q.Body, maxRequest))
	d.DisallowUnknownFields()
	if err := d.Decode(dst); err != nil {
		http.Error(w, "invalid request", http.StatusBadRequest)
		return false
	}
	if err := d.Decode(new(any)); !errors.Is(err, io.EOF) {
		http.Error(w, "invalid request", http.StatusBadRequest)
		return false
	}
	return true
}

func (r *relay) create(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	if r.useHTTPS && q.Header.Get("X-Ant-HTTPS-Relay") != "1" {
		http.Error(w, "update Ant Container to share over HTTPS", http.StatusUpgradeRequired)
		return
	}
	id, idErr := newToken(16)
	host, hostErr := newToken(32)
	viewer, viewerErr := newToken(32)
	if idErr != nil || hostErr != nil || viewerErr != nil {
		http.Error(w, "unable to create session", http.StatusInternalServerError)
		return
	}
	s := &session{host: host, viewer: viewer, expires: time.Now().Add(sessionTTL),
		offerReady: make(chan struct{}), answerReady: make(chan struct{}), ended: make(chan struct{})}
	if q.Header.Get("X-Ant-Xep-Gach") == "1" {
		s.xepGach = &xepGachSession{}
	}
	if r.useHTTPS {
		s.https = &httpsSession{
			frameReady: make(chan struct{}), inputReady: make(chan struct{}),
			stream: q.Header.Get("X-Ant-WebSocket") == "1",
		}
	}
	r.mu.Lock()
	for oldID, old := range r.sessions {
		if !time.Now().Before(old.expires) {
			r.remove(oldID, old)
		}
	}
	if len(r.sessions) >= maxSessions {
		r.mu.Unlock()
		http.Error(w, "too many active sessions", http.StatusServiceUnavailable)
		return
	}
	r.sessions[id] = s
	r.mu.Unlock()
	info := r.sessionInfo(s)
	info["id"], info["hostToken"], info["viewerToken"] = id, host, viewer
	writeJSON(w, http.StatusCreated, info)
}

func (r *relay) sessionInfo(s *session) map[string]any {
	transport := "webrtc"
	ice := r.ice
	if s.https != nil {
		transport = "https"
		ice = []iceServer{}
	}
	return map[string]any{"expiresAt": s.expires.UnixMilli(), "iceServers": ice, "transport": transport,
		"webSocket": s.https != nil && s.https.stream, "xepGach": s.xepGach != nil}
}

// All room mutations, including expiration, run under relay.mu.
func (r *relay) remove(id string, s *session) {
	delete(r.sessions, id)
	close(s.ended)
}

func (r *relay) find(id string) *session {
	s := r.sessions[id]
	if s != nil && !time.Now().Before(s.expires) {
		r.remove(id, s)
		return nil
	}
	return s
}

func (r *relay) claim(w http.ResponseWriter, q *http.Request) {
	var body struct {
		Controller string `json:"controller"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	b, err := base64.RawURLEncoding.Strict().DecodeString(body.Controller)
	if err != nil || len(b) != 32 {
		http.Error(w, "invalid controller", http.StatusBadRequest)
		return
	}
	r.mu.Lock()
	s := r.find(q.PathValue("id"))
	if s == nil || !tokenMatches(s.viewer, q) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	if s.controller != "" && subtle.ConstantTimeCompare([]byte(s.controller), []byte(body.Controller)) != 1 {
		r.mu.Unlock()
		http.Error(w, "another browser already controls this region", http.StatusConflict)
		return
	}
	s.controller = body.Controller
	if s.https != nil {
		s.https.lastViewer = time.Now()
	}
	r.mu.Unlock()
	writeJSON(w, http.StatusOK, r.sessionInfo(s))
}

func (r *relay) stop(w http.ResponseWriter, q *http.Request) {
	id := q.PathValue("id")
	r.mu.Lock()
	s := r.find(id)
	if s == nil || !tokenMatches(s.host, q) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	r.remove(id, s)
	r.mu.Unlock()
	w.WriteHeader(http.StatusNoContent)
}

func (r *relay) publish(w http.ResponseWriter, q *http.Request) {
	kind := q.PathValue("kind")
	if kind != "offer" && kind != "answer" {
		http.NotFound(w, q)
		return
	}
	var d description
	if !decodeJSON(w, q, &d) {
		return
	}
	if d.Type != kind || !strings.HasPrefix(d.SDP, "v=0") || strings.IndexByte(d.SDP, 0) >= 0 {
		http.Error(w, "invalid session description", http.StatusBadRequest)
		return
	}
	r.mu.Lock()
	s := r.find(q.PathValue("id"))
	if s == nil || s.https != nil || (kind == "offer" && !tokenMatches(s.host, q)) || (kind == "answer" && !tokenMatches(s.controller, q)) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	var target **description
	var ready chan struct{}
	if kind == "offer" {
		target, ready = &s.offer, s.offerReady
	} else {
		target, ready = &s.answer, s.answerReady
	}
	if (kind == "answer" && s.offer == nil) || (*target != nil && **target != d) {
		r.mu.Unlock()
		http.Error(w, "negotiation already in progress", http.StatusConflict)
		return
	}
	if *target == nil {
		*target = &d
		close(ready)
	}
	r.mu.Unlock()
	w.WriteHeader(http.StatusNoContent)
}

func (r *relay) receive(w http.ResponseWriter, q *http.Request) {
	kind := q.PathValue("kind")
	if kind != "offer" && kind != "answer" {
		http.NotFound(w, q)
		return
	}
	id := q.PathValue("id")
	r.mu.Lock()
	s := r.find(id)
	if s == nil || s.https != nil || (kind == "offer" && !tokenMatches(s.controller, q)) || (kind == "answer" && !tokenMatches(s.host, q)) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	ready := s.offerReady
	if kind == "answer" {
		ready = s.answerReady
	}
	remaining := time.Until(s.expires)
	r.mu.Unlock()
	wait := time.NewTimer(min(5*time.Second, remaining))
	defer wait.Stop()
	select {
	case <-q.Context().Done():
		return
	case <-s.ended:
		http.NotFound(w, q)
		return
	case <-wait.C:
		w.WriteHeader(http.StatusNoContent)
		return
	case <-ready:
	}
	r.mu.Lock()
	if r.find(id) != s {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	value := s.offer
	if kind == "answer" {
		value = s.answer
	}
	r.mu.Unlock()
	writeJSON(w, http.StatusOK, value)
}
