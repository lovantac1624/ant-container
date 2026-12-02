package main

import (
	"encoding/json"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"
)

// Self-service extras around the shop: a short free trial so a
// stranger can feel a real machine before paying, key recovery by
// order id for buyers who lost their key, a waitlist for sold-out
// moments, and a buyer problem-report that lands in the usage
// journal with its session context attached.

// --- Free trial -------------------------------------------------

const (
	trialDuration      = 30 * time.Minute
	trialCooldown      = 24 * time.Hour
	trialMaxConcurrent = 3
	// A trial never takes the last sellable machine: paying
	// customers keep priority.
	trialKeepMachines = 1
	trialNote         = "Dùng thử từ trang chủ"
)

type trialGrant struct {
	IP string `json:"ip"`
	At int64  `json:"at"` // unix ms
}

type trialStore struct {
	mu     sync.Mutex
	path   string
	Grants []trialGrant `json:"grants"`
}

func defaultTrialPath() string {
	if configured := os.Getenv("ANT_WEB_TRIALS_FILE"); configured != "" {
		return configured
	}
	if exe, err := os.Executable(); err == nil {
		return filepath.Join(filepath.Dir(exe), "ant-trials.json")
	}
	return "ant-trials.json"
}

func loadTrialStore(path string) *trialStore {
	store := &trialStore{path: path}
	if raw := readStoreBytes(path); raw != nil {
		var doc struct {
			Grants []trialGrant `json:"grants"`
		}
		if unmarshalStore(path, raw, &doc) {
			store.Grants = doc.Grants
		}
	}
	return store
}

func (s *trialStore) saveLocked() {
	cutoff := time.Now().Add(-trialCooldown).UnixMilli()
	kept := s.Grants[:0]
	for _, grant := range s.Grants {
		if grant.At >= cutoff {
			kept = append(kept, grant)
		}
	}
	s.Grants = kept
	raw, err := json.MarshalIndent(map[string]any{"grants": s.Grants}, "", "  ")
	if err != nil {
		return
	}
	_ = writeFileSync(s.path, raw, 0o600)
}

// shopTrial issues one short floating key per visitor per day,
// only while a spare machine exists beyond the paying reserve.
func (r *relay) shopTrial(w http.ResponseWriter, q *http.Request) {
	if r.keys == nil || r.trials == nil || len(r.packages) == 0 {
		writeJSON(w, http.StatusServiceUnavailable, map[string]any{"error": "trial unavailable"})
		return
	}
	ip := clientIP(q)
	if left := r.machinesLeft(); left >= 0 && left <= trialKeepMachines {
		writeJSON(w, http.StatusConflict, map[string]any{"error": "no spare machine for a trial right now"})
		return
	}
	now := time.Now()
	activeTrials := 0
	for _, entry := range r.keys.list() {
		if entry.Note == trialNote && entry.status(now) == "active" {
			activeTrials++
		}
	}
	if activeTrials >= trialMaxConcurrent {
		writeJSON(w, http.StatusTooManyRequests, map[string]any{"error": "too many trials running, try again later"})
		return
	}
	r.trials.mu.Lock()
	cutoff := now.Add(-trialCooldown).UnixMilli()
	for _, grant := range r.trials.Grants {
		if grant.IP == ip && grant.At >= cutoff {
			r.trials.mu.Unlock()
			writeJSON(w, http.StatusTooManyRequests, map[string]any{"error": "this connection already used a trial today"})
			return
		}
	}
	entry, err := r.keys.createFloating(1, trialNote, trialDuration)
	if err != nil {
		r.trials.mu.Unlock()
		writeJSON(w, http.StatusInternalServerError, map[string]any{"error": "cannot create trial"})
		return
	}
	r.trials.Grants = append(r.trials.Grants, trialGrant{IP: ip, At: now.UnixMilli()})
	r.trials.saveLocked()
	r.trials.mu.Unlock()
	r.recordUsage("trial_granted", map[string]any{"key": formatKey(entry.Key)})
	writeJSON(w, http.StatusOK, map[string]any{
		"key": formatKey(entry.Key), "expiresAt": entry.ExpiresAt.UnixMilli(),
	})
}

// --- Key recovery -----------------------------------------------

// shopFindKey returns the key a paid order issued, given the order
// id the buyer can read in their bank transfer note ("ANT <id>")
// or PayPal receipt. The order id is itself a bearer secret; the
// guess lockout still applies.
func (r *relay) shopFindKey(w http.ResponseWriter, q *http.Request) {
	var body struct {
		Code string `json:"code"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	ip := clientIP(q)
	if r.codeFailCount(ip) >= codeFailLimit {
		writeJSON(w, http.StatusTooManyRequests, map[string]any{"error": "too many failed attempts, try again later"})
		return
	}
	code := strings.ToUpper(strings.ReplaceAll(strings.TrimSpace(body.Code), " ", ""))
	if strings.HasPrefix(code, "ANT") && len(code) > 10 {
		code = strings.TrimPrefix(code, "ANT")
	}
	var order *shopOrder
	if r.orders != nil {
		r.orders.mu.Lock()
		if found, ok := r.orders.byID[code]; ok {
			order = found
		} else if numeric, err := strconv.ParseInt(code, 10, 64); err == nil {
			order = r.orders.byCode[numeric]
		}
		r.orders.mu.Unlock()
	}
	if order == nil {
		r.noteCodeFailure(ip)
		writeJSON(w, http.StatusNotFound, map[string]any{"error": "order not found"})
		return
	}
	out := map[string]any{"status": order.Status}
	if order.Status == orderPaid {
		out["key"] = order.Key
		out["renewal"] = order.RenewKeyID != ""
	}
	writeJSON(w, http.StatusOK, out)
}

// --- Waitlist -----------------------------------------------------

type waitlistEntry struct {
	Contact string `json:"contact"`
	At      int64  `json:"at"` // unix ms
}

type waitlistStore struct {
	mu      sync.Mutex
	path    string
	Entries []waitlistEntry `json:"entries"`
}

func defaultWaitlistPath() string {
	if configured := os.Getenv("ANT_WEB_WAITLIST_FILE"); configured != "" {
		return configured
	}
	if exe, err := os.Executable(); err == nil {
		return filepath.Join(filepath.Dir(exe), "ant-waitlist.json")
	}
	return "ant-waitlist.json"
}

func loadWaitlistStore(path string) *waitlistStore {
	store := &waitlistStore{path: path}
	if raw := readStoreBytes(path); raw != nil {
		var doc struct {
			Entries []waitlistEntry `json:"entries"`
		}
		if unmarshalStore(path, raw, &doc) {
			store.Entries = doc.Entries
		}
	}
	return store
}

func (s *waitlistStore) saveLocked() {
	raw, err := json.MarshalIndent(map[string]any{"entries": s.Entries}, "", "  ")
	if err != nil {
		return
	}
	_ = writeFileSync(s.path, raw, 0o600)
}

func (r *relay) shopWaitlist(w http.ResponseWriter, q *http.Request) {
	var body struct {
		Contact string `json:"contact"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	contact := strings.TrimSpace(body.Contact)
	if len(contact) < 3 || len(contact) > 120 || r.waitlist == nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid contact"})
		return
	}
	r.waitlist.mu.Lock()
	found := false
	for _, entry := range r.waitlist.Entries {
		if strings.EqualFold(entry.Contact, contact) {
			found = true
			break
		}
	}
	if !found {
		r.waitlist.Entries = append(r.waitlist.Entries, waitlistEntry{Contact: contact, At: time.Now().UnixMilli()})
		if len(r.waitlist.Entries) > 200 {
			r.waitlist.Entries = r.waitlist.Entries[len(r.waitlist.Entries)-200:]
		}
		r.waitlist.saveLocked()
	}
	r.waitlist.mu.Unlock()
	r.recordUsage("waitlist_joined", map[string]any{"contact": contact})
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

// --- Buyer problem reports ----------------------------------------

// ipGate is a tiny per-key minimum-interval limiter.
type ipGate struct {
	mu   sync.Mutex
	last map[string]time.Time
	gap  time.Duration
}

func (g *ipGate) allow(key string) bool {
	g.mu.Lock()
	defer g.mu.Unlock()
	if g.last == nil {
		g.last = make(map[string]time.Time)
	}
	if time.Since(g.last[key]) < g.gap {
		return false
	}
	g.last[key] = time.Now()
	return true
}

// shopReport files a buyer's problem report into the usage
// journal with the context the owner would otherwise have to ask
// for over Zalo: which key, which machine, what went wrong.
func (r *relay) shopReport(w http.ResponseWriter, q *http.Request) {
	var body struct {
		Key    string `json:"key"`
		Region int    `json:"region"`
		Text   string `json:"text"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	text := strings.TrimSpace(body.Text)
	if text == "" || len(text) > 500 {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid report"})
		return
	}
	if r.reportGate != nil && !r.reportGate.allow(clientIP(q)) {
		writeJSON(w, http.StatusTooManyRequests, map[string]any{"error": "too many reports, wait a bit"})
		return
	}
	fields := map[string]any{"text": text}
	if key := normalizeKey(body.Key); len(key) == customerKeyLength {
		fields["key"] = formatKey(key)
	}
	if body.Region >= 1 && body.Region <= 64 {
		fields["region"] = body.Region
	}
	r.recordUsage("buyer_report", fields)
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}
