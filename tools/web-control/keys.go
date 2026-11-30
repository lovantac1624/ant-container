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
// opens one or more regions until its expiry, and the key — never a region's
// own room code — is what a buyer types into the web page. Keys live server-side
// (ant-keys.json next to the executable) so the admin page can create,
// revoke and extend them, and so expiry is enforced by the server: claims
// check it up front, and the host's periodic room renewal learns about a
// lapsed key so a session already in progress is ended too.
const customerKeyLength = 12

// No 0/O, 1/I/L: keys get read aloud and retyped by humans.
const keyAlphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

type customerKey struct {
	ID  string `json:"id"`
	Key string `json:"key"` // normalized: uppercase, no separators
	// Region is the legacy single-region field, kept in sync with the first
	// entry of Regions so older servers can still read newer key files.
	Region     int       `json:"region"`
	Regions    []int     `json:"regions,omitempty"`
	Note       string    `json:"note,omitempty"`
	CreatedAt  time.Time `json:"createdAt"`
	ExpiresAt  time.Time `json:"expiresAt"`
	Revoked    bool      `json:"revoked,omitempty"`
	LastUsedAt time.Time `json:"lastUsedAt,omitempty"`
	// Metered keys sell play time instead of wall-clock time: the duration
	// becomes BudgetMs and only accrues (UsedMs) while a buyer actually
	// holds a controller slot. ExpiresAt stays zero for them.
	Metered  bool  `json:"metered,omitempty"`
	BudgetMs int64 `json:"budgetMs,omitempty"`
	UsedMs   int64 `json:"usedMs,omitempty"`
	// Windowed keys only work inside a daily window (minutes of day,
	// server-local; end <= start wraps past midnight), so one machine can
	// be sold to different buyers at different hours.
	HasWindow   bool `json:"hasWindow,omitempty"`
	WindowStart int  `json:"windowStart,omitempty"`
	WindowEnd   int  `json:"windowEnd,omitempty"`
}

// windowBounds resolves the key's daily window against now: whether now
// is inside it, plus the current window's end (when active) or the next
// window's start (when not).
func windowBounds(k customerKey, now time.Time) (bool, time.Time, time.Time) {
	if !k.HasWindow {
		return true, time.Time{}, time.Time{}
	}
	day := time.Date(now.Year(), now.Month(), now.Day(), 0, 0, 0, 0, now.Location())
	start := day.Add(time.Duration(k.WindowStart) * time.Minute)
	end := day.Add(time.Duration(k.WindowEnd) * time.Minute)
	if k.WindowEnd <= k.WindowStart {
		// The window wraps past midnight (e.g. 22:00-02:00).
		if now.Before(end) {
			return true, start.Add(-24 * time.Hour), end
		}
		if !now.Before(start) {
			return true, start, end.Add(24 * time.Hour)
		}
		return false, start, end.Add(24 * time.Hour)
	}
	if now.Before(start) {
		return false, start, end
	}
	if !now.Before(end) {
		return false, start.Add(24 * time.Hour), end.Add(24 * time.Hour)
	}
	return true, start, end
}

func (k customerKey) windowActive(now time.Time) bool {
	active, _, _ := windowBounds(k, now)
	return active
}

// regionList is the key's region set: the multi-region field when present,
// otherwise the legacy single region.
func (k customerKey) regionList() []int {
	if len(k.Regions) > 0 {
		return k.Regions
	}
	if k.Region > 0 {
		return []int{k.Region}
	}
	return nil
}

func (k customerKey) covers(region int) bool {
	for _, candidate := range k.regionList() {
		if candidate == region {
			return true
		}
	}
	return false
}

func (k customerKey) status(now time.Time) string {
	if k.Revoked {
		return "revoked"
	}
	if k.Metered {
		if k.UsedMs >= k.BudgetMs {
			return "exhausted"
		}
		return "active"
	}
	if !now.Before(k.ExpiresAt) {
		return "expired"
	}
	return "active"
}

type keyStore struct {
	mu        sync.Mutex
	path      string
	byID      map[string]*customerKey
	byKey     map[string]*customerKey
	saveTimer *time.Timer
	saveDirty bool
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
		// Migrate pre-multi-region files in memory: the region set is the
		// single stored region until the entry is saved again.
		if len(entry.Regions) == 0 && entry.Region > 0 {
			entry.Regions = []int{entry.Region}
		}
		store.byID[entry.ID] = &entry
		store.byKey[entry.Key] = &entry
	}
	return store
}

const meteredFlushDelay = 500 * time.Millisecond

func (s *keyStore) saveLocked() {
	s.saveDirty = false
	// Keep the previous file as a .bak before replacing it: the key list is
	// the shop's sales record and must survive a corrupt write.
	if previous, err := os.ReadFile(s.path); err == nil && len(previous) > 0 {
		_ = os.WriteFile(s.path+".bak", previous, 0o600)
	}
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

// validRegionSet reports whether regions is a sellable set: 1–64 distinct
// region ids in the customer-key range.
func validRegionSet(regions []int) bool {
	if len(regions) == 0 || len(regions) > 64 {
		return false
	}
	seen := make(map[int]bool, len(regions))
	for _, region := range regions {
		if region < 1 || region > 64 || seen[region] {
			return false
		}
		seen[region] = true
	}
	return true
}

func (s *keyStore) create(regions []int, note string, ttl time.Duration, metered bool, windowStart, windowEnd int) (customerKey, error) {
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
		ID: base64.RawURLEncoding.EncodeToString(idBytes), Key: key,
		Region: regions[0], Regions: append([]int(nil), regions...),
		Note: note, CreatedAt: now,
	}
	if metered {
		entry.Metered = true
		entry.BudgetMs = ttl.Milliseconds()
	} else {
		entry.ExpiresAt = now.Add(ttl)
	}
	if windowStart >= 0 {
		entry.HasWindow = true
		entry.WindowStart = windowStart
		entry.WindowEnd = windowEnd
	}
	s.byID[entry.ID] = entry
	s.byKey[entry.Key] = entry
	s.saveLocked()
	return *entry, nil
}

// addUsage settles elapsed play time into a metered key. The update is
// applied in memory immediately; persistence is debounced (see
// scheduleSaveLocked), because settling runs under the relay's global
// lock on every renewal and teardown, and a full store rewrite there
// stalls all relay traffic behind file I/O. The flush delay is far
// below the crash-loss bound the metered design already accepts (one
// renew interval).
func (s *keyStore) addUsage(id string, elapsedMs int64) {
	if elapsedMs <= 0 {
		return
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if entry, ok := s.byID[id]; ok && entry.Metered {
		entry.UsedMs += elapsedMs
		s.scheduleSaveLocked()
	}
}

// scheduleSaveLocked marks the store dirty and arms a single coalesced
// flush. Caller holds s.mu. Synchronous saves (admin mutations) clear
// the flag, so the timer then writes nothing extra.
func (s *keyStore) scheduleSaveLocked() {
	s.saveDirty = true
	if s.saveTimer != nil {
		return
	}
	s.saveTimer = time.AfterFunc(meteredFlushDelay, func() {
		s.mu.Lock()
		defer s.mu.Unlock()
		s.saveTimer = nil
		if s.saveDirty {
			s.saveDirty = false
			s.saveLocked()
		}
	})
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
	if entry.Metered {
		// Extending a metered key tops up its play-time budget.
		entry.BudgetMs += extra.Milliseconds()
	} else {
		base := entry.ExpiresAt
		if now := time.Now(); now.After(base) {
			base = now
		}
		entry.ExpiresAt = base.Add(extra)
	}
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

// live reports whether the key may control a session right now: not
// revoked, not expired/exhausted, and inside its daily window — so a
// renewal also cuts a session when its window closes.
func (s *keyStore) live(id string) bool {
	entry, ok := s.get(id)
	now := time.Now()
	return ok && entry.status(now) == "active" && entry.windowActive(now)
}

func keyInfo(entry customerKey, now time.Time) map[string]any {
	info := map[string]any{
		"id": entry.ID, "key": formatKey(entry.Key), "region": entry.Region,
		"regions": entry.regionList(),
		"note":    entry.Note, "createdAt": entry.CreatedAt.UnixMilli(),
		"expiresAt": entry.ExpiresAt.UnixMilli(), "status": entry.status(now),
	}
	if !entry.LastUsedAt.IsZero() {
		info["lastUsedAt"] = entry.LastUsedAt.UnixMilli()
	}
	if entry.Metered {
		info["metered"] = true
		info["budgetMs"] = entry.BudgetMs
		info["usedMs"] = entry.UsedMs
	}
	if entry.HasWindow {
		info["windowStartMin"] = entry.WindowStart
		info["windowEndMin"] = entry.WindowEnd
	}
	return info
}

// lookupKey resolves a typed key under the relay lock, applying the shared
// guess lockout. It returns an HTTP status to fail with (0 when the key is
// live): unknown keys count toward the lockout, known ones never do.
func (r *relay) lookupKey(normalized, ip string) (customerKey, int) {
	if r.codeFailCount(ip) >= codeFailLimit {
		return customerKey{}, http.StatusTooManyRequests
	}
	var entry customerKey
	var found bool
	if r.keys != nil && validKeyShape(normalized) {
		entry, found = r.keys.find(normalized)
	}
	if !found {
		r.noteCodeFailure(ip)
		return customerKey{}, http.StatusNotFound
	}
	switch entry.status(time.Now()) {
	case "revoked", "expired", "exhausted":
		return entry, http.StatusForbidden
	}
	return entry, 0
}

func writeKeyLookupError(w http.ResponseWriter, q *http.Request, entry customerKey, status int) {
	switch status {
	case http.StatusTooManyRequests:
		http.Error(w, "too many failed attempts, try again later", status)
	case http.StatusForbidden:
		switch entry.status(time.Now()) {
		case "revoked":
			http.Error(w, "key revoked", status)
		case "exhausted":
			http.Error(w, "key out of play time", status)
		default:
			http.Error(w, "key expired", status)
		}
	default:
		http.NotFound(w, q)
	}
}

// claimByKey is the buyer entry point: the key resolves to one of its
// regions' live standing sessions. A multi-region key must name the region
// (the buyer page's hub claims each rented machine separately); a
// single-region key may omit it. Unknown keys count toward the same guess
// lockout as room codes; a valid key whose region is offline does not.
func (r *relay) claimByKey(w http.ResponseWriter, q *http.Request) {
	var body struct {
		Controller string `json:"controller"`
		Region     int    `json:"region"`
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
	entry, lookupStatus := r.lookupKey(normalized, ip)
	if lookupStatus != 0 {
		r.mu.Unlock()
		writeKeyLookupError(w, q, entry, lookupStatus)
		return
	}
	target := body.Region
	if target == 0 {
		if regions := entry.regionList(); len(regions) == 1 {
			target = regions[0]
		}
	}
	if target == 0 || !entry.covers(target) {
		r.mu.Unlock()
		http.Error(w, "region not covered by this key", http.StatusBadRequest)
		return
	}
	if entry.HasWindow && !entry.windowActive(time.Now()) {
		r.mu.Unlock()
		http.Error(w, "key outside window", http.StatusForbidden)
		return
	}
	var s *session
	var id string
	if r.regions != nil {
		if code, ok := r.regions.codeOf(target); ok {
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
	// A re-claim in place (the buyer page's retry path) must bank the
	// outgoing claim's play time first; resetting keySince without
	// settling silently unbilled up to a renew interval per re-claim.
	r.settleMeterLocked(s)
	s.controller = body.Controller
	s.claimedAt = time.Now()
	s.keyID = entry.ID
	s.keySince = time.Now()
	if s.https != nil {
		s.https.lastViewer = time.Now()
	}
	delete(r.codeFails, ip)
	remaining := int64(-1)
	if entry.Metered {
		if fresh, ok := r.keys.find(normalized); ok {
			remaining = r.meteredRemainingLocked(fresh, time.Now())
		}
	}
	r.mu.Unlock()
	r.keys.touch(entry.ID)
	r.recordUsage("claim", map[string]any{
		"key": formatKey(entry.Key), "keyId": entry.ID, "region": target, "ip": ip,
	})
	info := r.sessionInfo(s)
	info["id"] = id
	info["region"] = target
	info["keyExpiresAt"] = entry.ExpiresAt.UnixMilli()
	if entry.Metered {
		info["keyMetered"] = true
		if remaining >= 0 {
			info["keyRemainingMs"] = remaining
		}
	}
	if entry.HasWindow {
		_, _, ends := windowBounds(entry, time.Now())
		info["windowEndsAt"] = ends.UnixMilli()
	}
	writeJSON(w, http.StatusOK, info)
}

// settleMeterLocked banks the current claim's elapsed play time into a
// metered key and restarts the claim clock, so renewals bound how much
// play time a server crash can lose. Caller holds r.mu.
func (r *relay) settleMeterLocked(s *session) {
	if s == nil || s.keyID == "" || s.keySince.IsZero() || r.keys == nil {
		return
	}
	elapsed := time.Since(s.keySince).Milliseconds()
	s.keySince = time.Now()
	if elapsed > 0 {
		r.keys.addUsage(s.keyID, elapsed)
	}
}

// meteredRemainingLocked computes a metered key's unspent play time,
// including the in-flight accrual of any live claims against it.
// Caller holds r.mu.
func (r *relay) meteredRemainingLocked(entry customerKey, now time.Time) int64 {
	remaining := entry.BudgetMs - entry.UsedMs
	for _, s := range r.sessions {
		if s.keyID == entry.ID && !s.keySince.IsZero() {
			remaining -= now.Sub(s.keySince).Milliseconds()
		}
	}
	if remaining < 0 {
		remaining = 0
	}
	return remaining
}

// keyInfoByKey backs the buyer page's multi-machine hub: given a live key it
// lists the regions the key rents and which of them are online right now,
// without claiming any controller slot. Claiming stays per region.
func (r *relay) keyInfoByKey(w http.ResponseWriter, q *http.Request) {
	normalized := normalizeKey(q.PathValue("key"))
	ip := clientIP(q)
	r.mu.Lock()
	entry, lookupStatus := r.lookupKey(normalized, ip)
	if lookupStatus != 0 {
		r.mu.Unlock()
		writeKeyLookupError(w, q, entry, lookupStatus)
		return
	}
	regions := make([]map[string]any, 0, len(entry.regionList()))
	for _, region := range entry.regionList() {
		live := false
		busy := false
		name := ""
		if r.regions != nil {
			name = r.regions.nameOf(region)
			if code, ok := r.regions.codeOf(region); ok {
				if liveID, ok := r.byCode[code]; ok {
					if s := r.find(liveID); r.claimable(s) {
						live = true
						busy = s.controller != ""
					}
				}
			}
		}
		regions = append(regions, map[string]any{
			"region": region, "live": live, "busy": busy, "name": name,
		})
	}
	payload := map[string]any{
		"regions": regions, "keyExpiresAt": entry.ExpiresAt.UnixMilli(),
		"hostOnline": r.hostOnline(),
	}
	if entry.Metered {
		payload["metered"] = true
		payload["keyRemainingMs"] = r.meteredRemainingLocked(entry, time.Now())
	}
	if entry.HasWindow {
		active, starts, ends := windowBounds(entry, time.Now())
		payload["window"] = map[string]any{
			"startMin": entry.WindowStart, "endMin": entry.WindowEnd,
			"active": active, "startsAt": starts.UnixMilli(), "endsAt": ends.UnixMilli(),
		}
	}
	r.mu.Unlock()
	writeJSON(w, http.StatusOK, payload)
}

func (r *relay) adminListKeys(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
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

// keyDuration resolves an admin-supplied key lifetime: minutes win over
// hours, hours over days. The finest unit is minutes so short trial keys
// (15–30 minutes for a new buyer to test) are sellable; the minimum is
// five minutes and the cap matches the previous days limit.
func keyDuration(days, hours, minutes float64) (time.Duration, bool) {
	d := time.Duration(days * float64(24*time.Hour))
	if hours > 0 {
		d = time.Duration(hours * float64(time.Hour))
	}
	if minutes > 0 {
		d = time.Duration(minutes * float64(time.Minute))
	}
	return d, d >= 5*time.Minute && d <= 3660*24*time.Hour
}

func (r *relay) adminCreateKey(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	var body struct {
		Region      int     `json:"region"`
		Regions     []int   `json:"regions"`
		Note        string  `json:"note"`
		Days        float64 `json:"days"`
		Hours       float64 `json:"hours"`
		Minutes     float64 `json:"minutes"`
		Metered     bool    `json:"metered"`
		WindowStart *int    `json:"windowStart"`
		WindowEnd   *int    `json:"windowEnd"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	regions := body.Regions
	if len(regions) == 0 && body.Region > 0 {
		regions = []int{body.Region}
	}
	windowStart, windowEnd := -1, -1
	if (body.WindowStart == nil) != (body.WindowEnd == nil) {
		http.Error(w, "invalid key request", http.StatusBadRequest)
		return
	}
	if body.WindowStart != nil {
		windowStart, windowEnd = *body.WindowStart, *body.WindowEnd
		if windowStart < 0 || windowStart > 1439 || windowEnd < 0 || windowEnd > 1439 || windowStart == windowEnd {
			http.Error(w, "invalid key request", http.StatusBadRequest)
			return
		}
	}
	duration, valid := keyDuration(body.Days, body.Hours, body.Minutes)
	if r.keys == nil || !validRegionSet(regions) || !valid {
		http.Error(w, "invalid key request", http.StatusBadRequest)
		return
	}
	entry, err := r.keys.create(regions, strings.TrimSpace(body.Note), duration, body.Metered, windowStart, windowEnd)
	if err != nil {
		http.Error(w, "unable to create key", http.StatusInternalServerError)
		return
	}
	r.recordUsage("key_created", map[string]any{
		"key": formatKey(entry.Key), "keyId": entry.ID,
		"regions": entry.regionList(), "expiresAt": entry.ExpiresAt.UnixMilli(),
	})
	writeJSON(w, http.StatusCreated, keyInfo(entry, time.Now()))
}

func (r *relay) adminRevokeKey(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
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
	r.recordUsage("key_revoked", map[string]any{"key": formatKey(entry.Key), "keyId": entry.ID})
	writeJSON(w, http.StatusOK, keyInfo(entry, time.Now()))
}

func (r *relay) adminExtendKey(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	var body struct {
		Days    float64 `json:"days"`
		Hours   float64 `json:"hours"`
		Minutes float64 `json:"minutes"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	duration, valid := keyDuration(body.Days, body.Hours, body.Minutes)
	if r.keys == nil || !valid {
		http.Error(w, "invalid extend request", http.StatusBadRequest)
		return
	}
	entry, ok := r.keys.extend(q.PathValue("id"), duration)
	if !ok {
		http.NotFound(w, q)
		return
	}
	r.recordUsage("key_extended", map[string]any{
		"key": formatKey(entry.Key), "keyId": entry.ID, "expiresAt": entry.ExpiresAt.UnixMilli(),
	})
	writeJSON(w, http.StatusOK, keyInfo(entry, time.Now()))
}
