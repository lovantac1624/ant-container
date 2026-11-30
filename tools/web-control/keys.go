package main

import (
	"crypto/rand"
	"crypto/subtle"
	"encoding/base64"
	"encoding/json"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"
)

// Customer keys are the sellable credential for the standing rooms: one key
// opens one region until its expiry, and the key — never the region's own
// room code — is what a buyer types into the web page. Keys live server-side
// (ant-keys.json next to the executable) so the admin page can create,
// revoke and extend them, and so expiry is enforced by the server: claims
// check it up front, and the host's periodic room renewal learns about a
// lapsed key so a session already in progress is ended too.
const customerKeyLength = 12

// No 0/O, 1/I/L: keys get read aloud and retyped by humans.
const keyAlphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

type customerKey struct {
	ID         string    `json:"id"`
	Key        string    `json:"key"` // normalized: uppercase, no separators
	Region     int       `json:"region"`
	Note       string    `json:"note,omitempty"`
	CreatedAt  time.Time `json:"createdAt"`
	ExpiresAt  time.Time `json:"expiresAt"`
	Revoked    bool      `json:"revoked,omitempty"`
	LastUsedAt time.Time `json:"lastUsedAt,omitempty"`
}

func (k customerKey) status(now time.Time) string {
	if k.Revoked {
		return "revoked"
	}
	if !now.Before(k.ExpiresAt) {
		return "expired"
	}
	return "active"
}

type keyStore struct {
	mu    sync.Mutex
	path  string
	byID  map[string]*customerKey
	byKey map[string]*customerKey
}

func defaultKeyStorePath() string {
	if configured := os.Getenv("ANT_WEB_KEYS_FILE"); configured != "" {
		return configured
	}
	if exe, err := os.Executable(); err == nil {
		return filepath.Join(filepath.Dir(exe), "ant-keys.json")
	}
	return "ant-keys.json"
}

func loadKeyStore(path string) *keyStore {
	store := &keyStore{path: path, byID: make(map[string]*customerKey), byKey: make(map[string]*customerKey)}
	raw, err := os.ReadFile(path)
	if err != nil {
		if !os.IsNotExist(err) {
			log.Printf("Customer keys: cannot read %s: %v", path, err)
		}
		return store
	}
	var stored struct {
		Keys []customerKey `json:"keys"`
	}
	if err := json.Unmarshal(raw, &stored); err != nil {
		log.Printf("Customer keys: ignoring corrupt %s: %v", path, err)
		return store
	}
	for i := range stored.Keys {
		entry := stored.Keys[i]
		if entry.ID == "" || entry.Key == "" {
			continue
		}
		store.byID[entry.ID] = &entry
		store.byKey[entry.Key] = &entry
	}
	return store
}

func (s *keyStore) saveLocked() {
	keys := make([]customerKey, 0, len(s.byID))
	for _, entry := range s.byID {
		keys = append(keys, *entry)
	}
	sort.Slice(keys, func(i, j int) bool { return keys[i].CreatedAt.Before(keys[j].CreatedAt) })
	raw, err := json.MarshalIndent(map[string]any{"keys": keys}, "", "  ")
	if err != nil {
		return
	}
	tmp := s.path + ".tmp"
	if err := os.WriteFile(tmp, raw, 0o600); err == nil {
		if err := os.Rename(tmp, s.path); err != nil {
			log.Printf("Customer keys: cannot save %s: %v", s.path, err)
		}
	}
}

func newKeyString() (string, error) {
	out := make([]byte, 0, customerKeyLength)
	buf := make([]byte, 32)
	for len(out) < customerKeyLength {
		if _, err := rand.Read(buf); err != nil {
			return "", err
		}
		for _, b := range buf {
			if b >= 248 { // 31*8: rejection sampling keeps the alphabet uniform
				continue
			}
			out = append(out, keyAlphabet[int(b)%len(keyAlphabet)])
			if len(out) == customerKeyLength {
				break
			}
		}
	}
	return string(out), nil
}

// normalizeKey folds a typed key to its stored form: buyers may type it in
// lowercase or with the display dashes and spaces.
func normalizeKey(value string) string {
	var b strings.Builder
	for _, r := range strings.ToUpper(value) {
		if r == '-' || r == ' ' {
			continue
		}
		b.WriteRune(r)
	}
	return b.String()
}

func validKeyShape(normalized string) bool {
	if len(normalized) != customerKeyLength {
		return false
	}
	for _, r := range normalized {
		if !strings.ContainsRune(keyAlphabet, r) {
			return false
		}
	}
	return true
}

func formatKey(normalized string) string {
	if len(normalized) != customerKeyLength {
		return normalized
	}
	return normalized[0:4] + "-" + normalized[4:8] + "-" + normalized[8:12]
}

func (s *keyStore) create(region int, note string, ttl time.Duration) (customerKey, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	var key string
	for {
		candidate, err := newKeyString()
		if err != nil {
			return customerKey{}, err
		}
		if _, taken := s.byKey[candidate]; !taken {
			key = candidate
			break
		}
	}
	idBytes := make([]byte, 9)
	if _, err := rand.Read(idBytes); err != nil {
		return customerKey{}, err
	}
	now := time.Now()
	entry := &customerKey{
		ID: base64.RawURLEncoding.EncodeToString(idBytes), Key: key, Region: region,
		Note: note, CreatedAt: now, ExpiresAt: now.Add(ttl),
	}
	s.byID[entry.ID] = entry
	s.byKey[entry.Key] = entry
	s.saveLocked()
	return *entry, nil
}

func (s *keyStore) find(normalized string) (customerKey, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	entry, ok := s.byKey[normalized]
	if !ok {
		return customerKey{}, false
	}
	return *entry, true
}

func (s *keyStore) get(id string) (customerKey, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	entry, ok := s.byID[id]
	if !ok {
		return customerKey{}, false
	}
	return *entry, true
}

func (s *keyStore) list() []customerKey {
	s.mu.Lock()
	defer s.mu.Unlock()
	keys := make([]customerKey, 0, len(s.byID))
	for _, entry := range s.byID {
		keys = append(keys, *entry)
	}
	sort.Slice(keys, func(i, j int) bool { return keys[i].CreatedAt.After(keys[j].CreatedAt) })
	return keys
}

func (s *keyStore) revoke(id string) (customerKey, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	entry, ok := s.byID[id]
	if !ok {
		return customerKey{}, false
	}
	entry.Revoked = true
	s.saveLocked()
	return *entry, true
}

// extend adds time on top of the later of now and the current expiry, so
// renewing an already-lapsed key revives it for the full added span.
func (s *keyStore) extend(id string, extra time.Duration) (customerKey, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	entry, ok := s.byID[id]
	if !ok {
		return customerKey{}, false
	}
	base := entry.ExpiresAt
	if now := time.Now(); now.After(base) {
		base = now
	}
	entry.ExpiresAt = base.Add(extra)
	s.saveLocked()
	return *entry, true
}

func (s *keyStore) touch(id string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if entry, ok := s.byID[id]; ok {
		entry.LastUsedAt = time.Now()
		s.saveLocked()
	}
}

// live reports whether the key may control a session right now.
func (s *keyStore) live(id string) bool {
	entry, ok := s.get(id)
	return ok && entry.status(time.Now()) == "active"
}

func keyInfo(entry customerKey, now time.Time) map[string]any {
	info := map[string]any{
		"id": entry.ID, "key": formatKey(entry.Key), "region": entry.Region,
		"note": entry.Note, "createdAt": entry.CreatedAt.UnixMilli(),
		"expiresAt": entry.ExpiresAt.UnixMilli(), "status": entry.status(now),
	}
	if !entry.LastUsedAt.IsZero() {
		info["lastUsedAt"] = entry.LastUsedAt.UnixMilli()
	}
	return info
}

// claimByKey is the buyer entry point: the key resolves to its region's live
// standing session. Unknown keys count toward the same guess lockout as room
// codes; a valid key whose region is offline does not.
func (r *relay) claimByKey(w http.ResponseWriter, q *http.Request) {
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
	normalized := normalizeKey(q.PathValue("key"))
	ip := clientIP(q)
	r.mu.Lock()
	if r.codeFailCount(ip) >= codeFailLimit {
		r.mu.Unlock()
		http.Error(w, "too many failed attempts, try again later", http.StatusTooManyRequests)
		return
	}
	var entry customerKey
	var found bool
	if r.keys != nil && validKeyShape(normalized) {
		entry, found = r.keys.find(normalized)
	}
	if !found {
		r.noteCodeFailure(ip)
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	switch entry.status(time.Now()) {
	case "revoked":
		r.mu.Unlock()
		http.Error(w, "key revoked", http.StatusForbidden)
		return
	case "expired":
		r.mu.Unlock()
		http.Error(w, "key expired", http.StatusForbidden)
		return
	}
	var s *session
	var id string
	if r.regions != nil {
		if code, ok := r.regions.codeOf(entry.Region); ok {
			if liveID, ok := r.byCode[code]; ok {
				s = r.find(liveID)
				id = liveID
			}
		}
	}
	if !r.claimable(s) {
		s = nil
		id = ""
	}
	if s == nil {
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
	s.keyID = entry.ID
	if s.https != nil {
		s.https.lastViewer = time.Now()
	}
	delete(r.codeFails, ip)
	r.mu.Unlock()
	r.keys.touch(entry.ID)
	info := r.sessionInfo(s)
	info["id"] = id
	info["keyExpiresAt"] = entry.ExpiresAt.UnixMilli()
	writeJSON(w, http.StatusOK, info)
}

func (r *relay) adminListKeys(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	now := time.Now()
	keys := []map[string]any{}
	if r.keys != nil {
		for _, entry := range r.keys.list() {
			keys = append(keys, keyInfo(entry, now))
		}
	}
	writeJSON(w, http.StatusOK, map[string]any{"keys": keys})
}

// keyDuration resolves an admin-supplied key lifetime: hours when given,
// otherwise days. Keys can be sold by the hour — the minimum is one hour
// and the cap matches the previous days limit.
func keyDuration(days, hours float64) (time.Duration, bool) {
	d := time.Duration(days * float64(24*time.Hour))
	if hours > 0 {
		d = time.Duration(hours * float64(time.Hour))
	}
	return d, d >= time.Hour && d <= 3660*24*time.Hour
}

func (r *relay) adminCreateKey(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	var body struct {
		Region int     `json:"region"`
		Note   string  `json:"note"`
		Days   float64 `json:"days"`
		Hours  float64 `json:"hours"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	duration, valid := keyDuration(body.Days, body.Hours)
	if r.keys == nil || body.Region < 1 || body.Region > 64 || !valid {
		http.Error(w, "invalid key request", http.StatusBadRequest)
		return
	}
	entry, err := r.keys.create(body.Region, strings.TrimSpace(body.Note), duration)
	if err != nil {
		http.Error(w, "unable to create key", http.StatusInternalServerError)
		return
	}
	writeJSON(w, http.StatusCreated, keyInfo(entry, time.Now()))
}

func (r *relay) adminRevokeKey(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	if r.keys == nil {
		http.NotFound(w, q)
		return
	}
	entry, ok := r.keys.revoke(q.PathValue("id"))
	if !ok {
		http.NotFound(w, q)
		return
	}
	writeJSON(w, http.StatusOK, keyInfo(entry, time.Now()))
}

func (r *relay) adminExtendKey(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	var body struct {
		Days  float64 `json:"days"`
		Hours float64 `json:"hours"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	duration, valid := keyDuration(body.Days, body.Hours)
	if r.keys == nil || !valid {
		http.Error(w, "invalid extend request", http.StatusBadRequest)
		return
	}
	entry, ok := r.keys.extend(q.PathValue("id"), duration)
	if !ok {
		http.NotFound(w, q)
		return
	}
	writeJSON(w, http.StatusOK, keyInfo(entry, time.Now()))
}
