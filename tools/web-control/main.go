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
	"net"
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
	host, viewer, controller string
	// code binds the session to a standing room code; empty for one-shot link sessions.
	code string
	// hostID is the host device that created this session (its "Mã máy
	// chủ"); claimable checks that host's liveness, not another's.
	// Empty (sessions from pre-multi-host tests) reads as "main".
	hostID string
	// keyID is the customer key that claimed the controller slot, if any;
	// the renew handler reports when that key has lapsed so the host ends
	// the in-progress session.
	keyID string
	// claimedAt is when the current controller claimed the session; the
	// room-code takeover guard treats a fresh claim as connected even
	// before the viewer posts its answer.
	claimedAt time.Time
	// watchers holds view-only tokens (the peek feature): their holders
	// may read the session's preview snapshots but never send input.
	watchers map[string]bool
	// preview is the host's latest snapshot JPEG for watchers.
	preview   []byte
	previewAt time.Time
	// hostActiveAt is the last time the host app itself touched this
	// session on the signaling path (creation or renewal). claimable
	// uses it alongside the host link's silence: a session whose host
	// keeps renewing is alive even when the separate host-link poll
	// is stuck, so the stale-link veto only lands when both are old.
	hostActiveAt time.Time
	// drainingSince marks when the viewer left a standing room. The host
	// needs a few seconds to notice the dead peer and rotate to a fresh
	// session; claims in that window would land on the dying session and
	// pair with a peer that is already gone, so they are refused (offline)
	// until the window passes or the host rotates.
	drainingSince                  time.Time
	expires                        time.Time
	offer, answer                  *description
	offerReady, answerReady, ended chan struct{}
	https                          *httpsSession
	xepGach                        *xepGachSession
	autoMate                       *autoMateSession
	antAuto                        *antAutoSession
}

type relay struct {
	mu           sync.Mutex
	sessions     map[string]*session
	byCode       map[string]string
	codeFails    map[string][]time.Time
	publisherKey string
	// adminKey gates the shop-admin endpoints when set; empty keeps the
	// legacy single-key behavior (publisher key opens admin).
	adminKey string

	// Read-only credential for the log monitor endpoints.
	monitorToken string
	ice          []iceServer
	turn         turnProvider
	regions      *regionRegistry
	keys         *keyStore
	logDir       string
	usagePath    string
	useHTTPS     bool
	// Self-serve shop: orders + PayOS client + sellable packages.
	// payos is nil unless all three PayOS credentials are set.
	orders        *orderStore
	waitlist      *waitlistStore
	reportGate    *ipGate
	payos         *payosClient
	paypal        *paypalClient
	paypalMu      sync.Mutex
	paypalChecked map[string]time.Time
	packages      []shopPackage
	publicURL     string
	publicURLMu   sync.RWMutex

	hostMu sync.Mutex
	// hosts holds every host device's host-link state by host ID.
	// Guarded by hostMu.
	hosts map[string]*hostLink

	// pendingWipe tracks machines whose stored game data belongs to a
	// previous key and must be wiped by the host app before the next
	// key may claim them: machine -> the pending wipe request. Guarded
	// by mu.
	pendingWipe map[machineID]wipeRequest
	// openAfterWipe remembers open requests that arrived while a wipe
	// was pending for the machine; the open is queued when the host
	// acknowledges the wipe. Guarded by mu.
	openAfterWipe map[machineID]bool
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
	r := &relay{publisherKey: publisherKey, sessions: make(map[string]*session),
		byCode: make(map[string]string), codeFails: make(map[string][]time.Time),
		ice: []iceServer{}, regions: loadRegionRegistry(defaultRegionRegistryPath()),
		keys: loadKeyStore(defaultKeyStorePath()), logDir: defaultLogDir(),
		usagePath: defaultUsagePath(), useHTTPS: *transport == "https"}
	r.adminKey = resolveAdminKey()
	if r.adminKey != "" {
		log.Printf("Admin key: /admin requires the separate admin key")
	}
	r.monitorToken = resolveMonitorToken()
	loadShopFile()
	r.orders = loadOrderStore(defaultOrderStorePath())
	r.waitlist = loadWaitlistStore(defaultWaitlistPath())
	r.reportGate = &ipGate{gap: time.Minute}
	r.payos = payosFromEnv()
	r.paypal = paypalFromEnv()
	r.packages = parseShopPackages()
	if r.payos != nil {
		log.Printf("PayOS shop: online payments enabled, %d package(s) configured", len(r.packages))
	}
	if r.paypal != nil {
		log.Printf("PayPal shop: international payments enabled (%s)", r.paypal.base)
	}
	if initial := strings.TrimSuffix(os.Getenv("ANT_WEB_PUBLIC_URL"), "/"); initial != "" {
		r.setPublicURL(initial)
	}
	if r.publicURLGet() == "" {
		if saved := loadPersistedPublicURL(); saved != "" {
			r.setPublicURL(saved)
			log.Printf("public URL: restored %s (saved from an earlier run)", saved)
		}
	}
	if raw := os.Getenv("ANT_WEB_ICE_SERVERS"); raw != "" {
		if err := json.Unmarshal([]byte(raw), &r.ice); err != nil || !validICE(r.ice) {
			log.Fatal("ANT_WEB_ICE_SERVERS must be a JSON array of STUN/TURN configurations")
		}
	}
	if r.ice == nil {
		r.ice = []iceServer{}
	}
	turnHost, turnSecret := os.Getenv("ANT_WEB_TURN_HOST"), os.Getenv("ANT_WEB_TURN_SECRET")
	turnKeyID, turnAPIToken := os.Getenv("ANT_WEB_TURN_KEY_ID"), os.Getenv("ANT_WEB_TURN_API_TOKEN")
	switch {
	case turnHost != "" && turnSecret != "":
		// Self-hosted coturn (the VPS deployment): takes precedence
		// over Cloudflare so a migrated server stops depending on
		// Cloudflare TURN the moment the env is set.
		r.turn = newCoturnSource(turnHost, turnSecret)
		log.Printf("coturn: ephemeral credentials for %s enabled", turnHost)
	case turnHost != "" || turnSecret != "":
		log.Printf("coturn: ANT_WEB_TURN_HOST and ANT_WEB_TURN_SECRET must be set together; ignoring")
	case turnKeyID != "" && turnAPIToken != "":
		r.turn = newTurnSource(turnKeyID, turnAPIToken)
		log.Printf("Cloudflare TURN: automatic credential refresh enabled")
	case turnKeyID != "" || turnAPIToken != "":
		log.Printf("Cloudflare TURN: ANT_WEB_TURN_KEY_ID and ANT_WEB_TURN_API_TOKEN must be set together; ignoring")
	}
	// The expiry sweep: keys whose rental has ended get their
	// machines wiped clean for the next buyer (see keys.go).
	go func() {
		ticker := time.NewTicker(time.Minute)
		defer ticker.Stop()
		for now := range ticker.C {
			r.mu.Lock()
			r.sweepEndedKeysLocked(now)
			r.mu.Unlock()
		}
	}()
	srv := &http.Server{
		Addr: *addr, Handler: r.handler(), ReadHeaderTimeout: 5 * time.Second,
		// WriteTimeout must outlast the host link's 25 s long-poll: with a
		// shorter deadline every idle poll's 204 response is cut before it
		// is written, the app backs off, and the host flaps offline.
		ReadTimeout: 10 * time.Second, WriteTimeout: 40 * time.Second, IdleTimeout: 30 * time.Second,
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
	mux.HandleFunc("POST /api/regions/code", r.assignRegionCode)
	mux.HandleFunc("GET /api/regions", r.listRegions)
	mux.HandleFunc("POST /api/sessions", r.create)
	mux.HandleFunc("POST /api/sessions/{id}/claim", r.claim)
	mux.HandleFunc("POST /api/rooms/{code}/claim", r.claimByCode)
	mux.HandleFunc("POST /api/keys/{key}/claim", r.claimByKey)
	mux.HandleFunc("POST /api/keys/{key}/info", r.keyInfoByKey)
	mux.HandleFunc("POST /api/keys/{key}/open", r.openByKey)
	mux.HandleFunc("POST /api/keys/{key}/watch", r.claimWatch)
	mux.HandleFunc("POST /api/sessions/{id}/preview", r.publishPreview)
	mux.HandleFunc("GET /api/sessions/{id}/preview.jpg", r.servePreview)
	mux.HandleFunc("DELETE /api/sessions/{id}/watch", r.leaveWatch)
	mux.HandleFunc("POST /api/host/poll", r.hostPoll)
	mux.HandleFunc("GET /api/admin/regions", r.adminRegions)
	mux.HandleFunc("POST /api/admin/hosts/{host}/delete", r.adminDeleteHost)
	mux.HandleFunc("POST /api/admin/regions/{region}/open", r.adminRegionOpen)
	mux.HandleFunc("POST /api/admin/regions/{region}/close", r.adminRegionClose)
	mux.HandleFunc("GET /api/admin/keys", r.adminListKeys)
	mux.HandleFunc("POST /api/admin/keys", r.adminCreateKey)
	mux.HandleFunc("GET /api/admin/overview", r.adminOverview)
	mux.HandleFunc("GET /api/admin/stats", r.adminStats)
	mux.HandleFunc("GET /api/admin/usage", r.adminUsage)
	mux.HandleFunc("GET /api/admin/orders", r.adminOrders)
	mux.HandleFunc("POST /api/admin/orders/{id}/refund", r.adminOrderRefund)
	mux.HandleFunc("GET /api/admin/keys/export", r.adminExportKeys)
	mux.HandleFunc("POST /api/admin/keys/{id}/revoke", r.adminRevokeKey)
	mux.HandleFunc("POST /api/admin/keys/{id}/delete", r.adminDeleteKey)
	mux.HandleFunc("POST /api/admin/keys/{id}/extend", r.adminExtendKey)
	mux.HandleFunc("POST /api/diagnostics", r.receiveDiagnostics)
	mux.HandleFunc("GET /api/monitor/status", r.monitorStatus)
	mux.HandleFunc("GET /api/monitor/backup", r.monitorBackup)
	mux.HandleFunc("GET /api/monitor/logs", r.monitorListLogs)
	mux.HandleFunc("GET /api/monitor/logs/{name}", r.monitorReadLog)
	mux.HandleFunc("GET /api/status", r.publicStatus)
	mux.HandleFunc("POST /api/admin/public-url", r.adminSetPublicURL)
	mux.HandleFunc("POST /api/shop/order", r.createShopOrder)
	mux.HandleFunc("POST /api/shop/renew-info", r.shopRenewInfo)
	mux.HandleFunc("GET /api/shop/order/{id}", r.shopOrderStatus)
	mux.HandleFunc("POST /api/shop/find-key", r.shopFindKey)
	mux.HandleFunc("POST /api/shop/waitlist", r.shopWaitlist)
	mux.HandleFunc("POST /api/report", r.shopReport)
	mux.HandleFunc("POST /api/payos/webhook", r.payosWebhook)
	mux.HandleFunc("POST /api/paypal/webhook", r.paypalWebhook)
	mux.HandleFunc("GET /manifest.webmanifest", func(w http.ResponseWriter, q *http.Request) {
		page, err := fs.ReadFile(assets, "web/manifest.webmanifest")
		if err != nil {
			http.NotFound(w, q)
			return
		}
		w.Header().Set("Content-Type", "application/manifest+json")
		_, _ = w.Write(page)
	})
	mux.HandleFunc("GET /status", func(w http.ResponseWriter, q *http.Request) {
		page, err := fs.ReadFile(assets, "web/status.html")
		if err != nil {
			http.NotFound(w, q)
			return
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		_, _ = w.Write(page)
	})
	mux.HandleFunc("GET /landing", func(w http.ResponseWriter, q *http.Request) {
		page, err := fs.ReadFile(assets, "web/landing.html")
		if err != nil {
			http.NotFound(w, q)
			return
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		_, _ = w.Write(page)
	})
	mux.HandleFunc("GET /admin", func(w http.ResponseWriter, q *http.Request) {
		page, err := fs.ReadFile(assets, "web/admin.html")
		if err != nil {
			http.NotFound(w, q)
			return
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		_, _ = w.Write(page)
	})
	mux.HandleFunc("POST /api/sessions/{id}/renew", r.renew)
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
	mux.HandleFunc("GET /api/sessions/{id}/automate", r.viewerAutoMate)
	mux.HandleFunc("POST /api/sessions/{id}/automate", r.viewerAutoMate)
	mux.HandleFunc("POST /api/sessions/{id}/automate/host", r.hostAutoMate)
	mux.HandleFunc("GET /api/sessions/{id}/antauto", r.viewerAntAuto)
	mux.HandleFunc("POST /api/sessions/{id}/antauto", r.viewerAntAuto)
	mux.HandleFunc("POST /api/sessions/{id}/antauto/host", r.hostAntAuto)
	mux.HandleFunc("DELETE /api/sessions/{id}/viewer", r.disconnectViewer)
	mux.HandleFunc("POST /api/sessions/{id}/{kind}", r.publish)
	mux.HandleFunc("GET /api/sessions/{id}/{kind}", r.receive)
	mux.Handle("GET /", http.FileServer(http.FS(web)))
	return http.HandlerFunc(func(w http.ResponseWriter, q *http.Request) {
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("Referrer-Policy", "no-referrer")
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' blob:; media-src 'self' blob:; manifest-src 'self'; frame-src 'self'; base-uri 'none'; frame-ancestors 'self'")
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
	code := q.Header.Get("X-Ant-Room-Code")
	if code != "" && !validRoomCode(code) {
		http.Error(w, "invalid room code", http.StatusBadRequest)
		return
	}
	// Which host device is publishing: its own label when it sends one,
	// else the machine its room code belongs to, else the default host
	// (pre-multi-host apps). Recorded on the session so liveness checks
	// follow the right device.
	hostID := normalizeHostID(q.Header.Get("X-Ant-Host-Id"))
	if q.Header.Get("X-Ant-Host-Id") == "" && code != "" && r.regions != nil {
		if machine, ok := r.regions.regionOfCode(code); ok {
			hostID = machine.Host
		}
	}
	id, idErr := newToken(16)
	host, hostErr := newToken(32)
	viewer, viewerErr := newToken(32)
	if idErr != nil || hostErr != nil || viewerErr != nil {
		http.Error(w, "unable to create session", http.StatusInternalServerError)
		return
	}
	s := &session{host: host, viewer: viewer, code: code, hostID: hostID, expires: time.Now().Add(sessionTTL),
		hostActiveAt: time.Now(),
		offerReady:   make(chan struct{}), answerReady: make(chan struct{}), ended: make(chan struct{})}
	if q.Header.Get("X-Ant-Xep-Gach") == "1" {
		s.xepGach = &xepGachSession{}
	}
	if q.Header.Get("X-Ant-Auto-Mate") == "1" {
		s.autoMate = &autoMateSession{}
	}
	if q.Header.Get("X-Ant-Ant-Auto") == "1" {
		s.antAuto = &antAutoSession{}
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
	if code != "" {
		if r.byCode == nil {
			r.byCode = make(map[string]string)
		}
		if oldID, taken := r.byCode[code]; taken {
			// The code's previous session blocks a new one only while a
			// viewer is actually connected to it. An orphaned session —
			// the app restarted, or its close never reached the relay —
			// would otherwise lock the region out until the TTL lapses:
			// up to 15 minutes of failed re-share attempts (seen in the
			// field as HTTP 409 on every standing attempt).
			old := r.find(oldID)
			if old != nil && old.controller != "" && (old.answer != nil || old.https != nil ||
				time.Since(old.claimedAt) < 30*time.Second) {
				r.mu.Unlock()
				http.Error(w, "room code already in use", http.StatusConflict)
				return
			}
			if old != nil {
				r.remove(oldID, old)
			}
		}
		r.byCode[code] = id
	}
	r.sessions[id] = s
	r.mu.Unlock()
	info := r.sessionInfo(s)
	info["id"], info["hostToken"], info["viewerToken"] = id, host, viewer
	writeJSON(w, http.StatusCreated, info)
}

// currentICE prefers freshly generated TURN servers over the static
// ANT_WEB_ICE_SERVERS configuration when TURN auto-refresh is configured.
func (r *relay) currentICE() []iceServer {
	if r.turn != nil {
		if generated, ok := r.turn.servers(time.Now()); ok {
			return generated
		}
	}
	return r.ice
}

func (r *relay) sessionInfo(s *session) map[string]any {
	r.mu.Lock()
	expires := s.expires
	https := s.https
	xepGach := s.xepGach
	autoMate := s.autoMate
	antAuto := s.antAuto
	r.mu.Unlock()
	transport := "webrtc"
	ice := r.currentICE()
	if https != nil {
		transport = "https"
		ice = []iceServer{}
	}
	return map[string]any{"expiresAt": expires.UnixMilli(), "iceServers": ice, "transport": transport,
		"webSocket": https != nil && https.stream, "xepGach": xepGach != nil, "autoMate": autoMate != nil,
		"antAuto": antAuto != nil}
}

// drainWindow is how long a standing session stays unclaimable after its
// viewer leaves, giving the host time to rotate to a fresh session.
const drainWindow = 30 * time.Second

func (r *relay) claimable(s *session) bool {
	if s == nil {
		return false
	}
	// A standing session whose host app has vanished is a corpse: its
	// room would stay "live" until the 15-minute TTL while pairing
	// buyers with a dead peer. The veto needs both signals old — the
	// host link silent past its window AND the session itself not
	// created or renewed within hostDeadWindow — because the link is
	// a separate connection that can stall (or lag a tunnel restart)
	// while the app keeps renewing its sessions just fine.
	if s.code != "" && r.hostStaleFor(normalizeHostID(s.hostID)) && time.Since(s.hostActiveAt) > hostDeadWindow {
		return false
	}
	// Only a session whose WebRTC peer actually existed can be draining:
	// HTTPS sessions never publish an offer and their host keeps streaming
	// for the next viewer without rotating.
	if s.offer == nil {
		return true
	}
	return time.Since(s.drainingSince) >= drainWindow
}

// All room mutations, including expiration, run under relay.mu.
func (r *relay) remove(id string, s *session) {
	delete(r.sessions, id)
	if s.code != "" && r.byCode[s.code] == id {
		delete(r.byCode, s.code)
	}
	close(s.ended)
}

// A room code is a long-lived viewer credential, so it must stay unguessable:
// 16-64 URL-safe characters (the app generates 43, like its other tokens).
func validRoomCode(code string) bool {
	if len(code) < 16 || len(code) > 64 {
		return false
	}
	for _, c := range code {
		if (c < 'a' || c > 'z') && (c < 'A' || c > 'Z') && (c < '0' || c > '9') && c != '-' && c != '_' {
			return false
		}
	}
	return true
}

const (
	codeFailWindow = 5 * time.Minute
	// Only unknown keys/codes count toward this limit, and the key
	// space (32^12) makes even 10 tries per window useless for
	// guessing; the higher limit exists so buyers sharing one public
	// address (carrier NAT, family Wi-Fi) do not lock each other out
	// over a few typos.
	codeFailLimit = 10
)

func clientIP(q *http.Request) string {
	host, _, err := net.SplitHostPort(q.RemoteAddr)
	if err != nil {
		host = q.RemoteAddr
	}
	// Behind the cloudflared tunnel every request arrives from the local
	// proxy, so RemoteAddr is loopback for everyone and per-IP limits
	// (the key/code guess lockout) would lump all buyers into one bucket
	// that anyone can poison. Cloudflare stamps the real visitor address
	// in CF-Connecting-IP; trust it only when the direct peer is loopback
	// (the tunnel on this machine), never from a direct internet peer.
	if ip := net.ParseIP(host); ip != nil && ip.IsLoopback() {
		if cf := strings.TrimSpace(q.Header.Get("CF-Connecting-IP")); cf != "" {
			if parsed := net.ParseIP(cf); parsed != nil {
				return cf
			}
		}
	}
	return host
}

// codeFailCount prunes expired failures for ip and returns how many remain.
// Callers hold relay.mu.
func (r *relay) codeFailCount(ip string) int {
	attempts := r.codeFails[ip]
	cutoff := time.Now().Add(-codeFailWindow)
	kept := attempts[:0]
	for _, at := range attempts {
		if at.After(cutoff) {
			kept = append(kept, at)
		}
	}
	if len(kept) == 0 {
		delete(r.codeFails, ip)
	} else {
		r.codeFails[ip] = kept
	}
	return len(kept)
}

// Callers hold relay.mu.
func (r *relay) noteCodeFailure(ip string) {
	if r.codeFails == nil {
		r.codeFails = make(map[string][]time.Time)
	}
	r.codeFails[ip] = append(r.codeFails[ip], time.Now())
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
	s.claimedAt = time.Now()
	if s.https != nil {
		s.https.lastViewer = time.Now()
	}
	r.mu.Unlock()
	writeJSON(w, http.StatusOK, r.sessionInfo(s))
}

// claimByCode is the standing-room entry point: the code itself is the viewer
// credential, so unknown codes are indistinguishable from expired rooms and
// repeated misses from one address are locked out for a while.
func (r *relay) claimByCode(w http.ResponseWriter, q *http.Request) {
	code := q.PathValue("code")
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
	ip := clientIP(q)
	r.mu.Lock()
	if r.codeFailCount(ip) >= codeFailLimit {
		r.mu.Unlock()
		http.Error(w, "too many failed attempts, try again later", http.StatusTooManyRequests)
		return
	}
	var s *session
	if validRoomCode(code) {
		if id, ok := r.byCode[code]; ok {
			s = r.find(id)
		}
	}
	if !r.claimable(s) {
		s = nil
	}
	if s == nil {
		// Only unknown codes count toward the lockout. A registered region
		// that is momentarily offline (its standing session is between
		// attempts) is a legitimate holder arriving early, not a guesser —
		// counting those locked real viewers out within a few retries.
		if r.regions == nil || !r.regions.knownCode(code) {
			r.noteCodeFailure(ip)
		}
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
	s.claimedAt = time.Now()
	s.keyID = ""
	if s.https != nil {
		s.https.lastViewer = time.Now()
	}
	delete(r.codeFails, ip)
	id := r.byCode[code]
	// A room-code claim is the operator playing their own machine:
	// stamp the machine's data ownership so the next customer key to
	// claim it gets a wiped machine, never the operator's game.
	if r.regions != nil {
		if machine, ok := r.regions.regionOfCode(code); ok {
			r.regions.setOwner(machine, "operator")
		}
	}
	r.mu.Unlock()
	info := r.sessionInfo(s)
	info["id"] = id
	writeJSON(w, http.StatusOK, info)
}

// renew lets the host keep a standing room alive past the one-shot TTL. The
// renewed expiry only gates signaling and relay access; the app still owns
// the media session and recreates the room when its side fails.
func (r *relay) renew(w http.ResponseWriter, q *http.Request) {
	id := q.PathValue("id")
	r.mu.Lock()
	s := r.find(id)
	if s == nil || s.code == "" || !tokenMatches(s.host, q) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	s.expires = time.Now().Add(sessionTTL)
	s.hostActiveAt = time.Now()
	expires := s.expires
	keyID := s.keyID
	r.mu.Unlock()
	info := map[string]any{"expiresAt": expires.UnixMilli()}
	// A buyer whose key lapsed mid-session loses the stream: the host ends
	// the attempt when its renewal reports the lapse. An off-peak key
	// whose window has closed for the day lapses the same way.
	if keyID != "" {
		expired := r.keys == nil || !r.keys.live(keyID)
		if !expired {
			if entry, ok := r.keys.get(keyID); ok && !keyWindowActive(entry.Window, time.Now()) {
				expired = true
			}
		}
		if expired {
			info["controllerExpired"] = true
		}
	}
	writeJSON(w, http.StatusOK, info)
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
