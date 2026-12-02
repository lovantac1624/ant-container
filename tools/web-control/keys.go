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
	// Floating keys are not bound to machines when sold: the key rents
	// Slots machines and the relay assigns whichever machine is free
	// when the buyer claims. Assigned holds the key's machines; the
	// hold is sticky for the key's whole lifetime (see holdsMachines),
	// so the buyer always returns to the same machine and their game
	// exactly as they left it.
	Floating bool            `json:"floating,omitempty"`
	Slots    int             `json:"slots,omitempty"`
	Assigned []keyAssignment `json:"assigned,omitempty"`
}

// keyAssignment is one machine a floating key currently holds.
type keyAssignment struct {
	Region int   `json:"region"`
	At     int64 `json:"at"` // unix milli, when the reservation was made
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

// slotCount is how many machines the key may hold at once: the slot
// count for a floating key, the region count for a bound one.
func (k customerKey) slotCount() int {
	if k.Floating {
		if k.Slots > 0 {
			return k.Slots
		}
		return 1
	}
	return len(k.regionList())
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

// holdsMachines reports whether the key's machine assignments still
// stand: until the key is revoked or (for non-metered keys) expires.
// A metered key never expires by the clock, and running out of play
// budget does not free its machines either — the buyer may top up and
// return to their own game, untouched.
func (k customerKey) holdsMachines(now time.Time) bool {
	if k.Revoked {
		return false
	}
	if k.Metered {
		return true
	}
	return now.Before(k.ExpiresAt)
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

// mintLocked generates a fresh key string and ID; caller holds s.mu.
func (s *keyStore) mintLocked() (string, string, error) {
	for {
		candidate, err := newKeyString()
		if err != nil {
			return "", "", err
		}
		if _, taken := s.byKey[candidate]; !taken {
			idBytes := make([]byte, 9)
			if _, err := rand.Read(idBytes); err != nil {
				return "", "", err
			}
			return base64.RawURLEncoding.EncodeToString(idBytes), candidate, nil
		}
	}
}

// finishLocked applies the shared duration/window terms, stores the
// entry and persists it; caller holds s.mu.
func (s *keyStore) finishLocked(entry *customerKey, ttl time.Duration, metered bool, windowStart, windowEnd int) customerKey {
	if metered {
		entry.Metered = true
		entry.BudgetMs = ttl.Milliseconds()
	} else {
		entry.ExpiresAt = entry.CreatedAt.Add(ttl)
	}
	if windowStart >= 0 {
		entry.HasWindow = true
		entry.WindowStart = windowStart
		entry.WindowEnd = windowEnd
	}
	s.byID[entry.ID] = entry
	s.byKey[entry.Key] = entry
	s.saveLocked()
	return *entry
}

func (s *keyStore) create(regions []int, note string, ttl time.Duration, metered bool, windowStart, windowEnd int) (customerKey, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	id, key, err := s.mintLocked()
	if err != nil {
		return customerKey{}, err
	}
	entry := &customerKey{
		ID: id, Key: key,
		Region: regions[0], Regions: append([]int(nil), regions...),
		Note: note, CreatedAt: time.Now(),
	}
	return s.finishLocked(entry, ttl, metered, windowStart, windowEnd), nil
}

// createFloating mints a key bound to no machine: it rents slots
// machines, assigned from whichever are free at claim time.
func (s *keyStore) createFloating(slots int, note string, ttl time.Duration, metered bool, windowStart, windowEnd int) (customerKey, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	id, key, err := s.mintLocked()
	if err != nil {
		return customerKey{}, err
	}
	if slots < 1 {
		slots = 1
	}
	entry := &customerKey{
		ID: id, Key: key, Note: note, CreatedAt: time.Now(),
		Floating: true, Slots: slots,
	}
	return s.finishLocked(entry, ttl, metered, windowStart, windowEnd), nil
}

// addAssigned appends one reservation to a floating key.
func (s *keyStore) addAssigned(id string, region int, now time.Time) (customerKey, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	entry, ok := s.byID[id]
	if !ok {
		return customerKey{}, false
	}
	entry.Assigned = append(entry.Assigned, keyAssignment{Region: region, At: now.UnixMilli()})
	s.saveLocked()
	return *entry, true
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

// delete hard-removes a key: unlike revoke it leaves the list
// entirely. A buyer mid-session is cut at the next renew (the key
// no longer resolves as live), and a floating key's machines are
// freed at once because holds only exist for keys in the store.
func (s *keyStore) delete(id string) (customerKey, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	entry, ok := s.byID[id]
	if !ok {
		return customerKey{}, false
	}
	delete(s.byID, id)
	delete(s.byKey, entry.Key)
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
	if entry.Floating {
		info["floating"] = true
		info["slots"] = entry.slotCount()
		assigned := []int{}
		for _, a := range entry.Assigned {
			assigned = append(assigned, a.Region)
		}
		info["assigned"] = assigned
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

// wipeGateLocked decides whether a claim must wait for a handover
// wipe: the region's stored game data belongs to a different key (or
// the operator), so this buyer must find a fresh machine, never the
// previous buyer's logged-in game. The first gated claim queues the
// wipe for the host app; every claim stays gated until the host
// acknowledges it. A wipe is never started under a buyer who is
// playing right now — their controller conflict stands, and a later
// claim after they leave starts the wipe instead. Caller holds r.mu.
func (r *relay) wipeGateLocked(region int, keyID string) bool {
	if r.regions == nil {
		return false
	}
	if pw, pending := r.pendingWipe[region]; pending {
		if pw.keyID == "" && r.regions.ownerOf(region) == keyID {
			// A cleanup wipe queued when this key had lapsed; the
			// key is claiming again (it was renewed), so call the
			// wipe off and let the claim through — the data is the
			// key's own and stays.
			delete(r.pendingWipe, region)
			r.queueWipeCancel(region)
			return false
		}
		return true
	}
	owner := r.regions.ownerOf(region)
	if owner == "" || owner == keyID {
		return false
	}
	if s := r.regionSessionLocked(region); s != nil && s.controller != "" {
		return false
	}
	if r.pendingWipe == nil {
		r.pendingWipe = make(map[int]wipeRequest)
	}
	r.pendingWipe[region] = wipeRequest{keyID: keyID, since: time.Now()}
	r.queueWipeRegion(region)
	r.recordUsage("wipe_queued", map[string]any{
		"region": region, "forKeyId": keyID, "fromOwner": owner,
	})
	return true
}

// keyRegions lists every machine a key's data may live on: its bound
// regions plus a floating key's assigned machines.
func keyRegions(entry customerKey) []int {
	seen := map[int]bool{}
	regions := []int{}
	for _, region := range entry.regionList() {
		if !seen[region] {
			seen[region] = true
			regions = append(regions, region)
		}
	}
	for _, a := range entry.Assigned {
		if !seen[a.Region] {
			seen[a.Region] = true
			regions = append(regions, a.Region)
		}
	}
	return regions
}

// queueCleanupWipesLocked starts a handover wipe for every machine
// whose stored data belongs to entry, because entry's rental has
// ended (expired, revoked or deleted): the machine must sit clean
// for whoever rents it next, not merely be wiped when the next
// claim happens to arrive. The pending wipe's empty keyID marks it
// as a cleanup (no buyer is waiting on it). Caller holds r.mu.
func (r *relay) queueCleanupWipesLocked(entry customerKey) {
	if r.regions == nil {
		return
	}
	for _, region := range keyRegions(entry) {
		if r.regions.ownerOf(region) != entry.ID {
			continue
		}
		if _, pending := r.pendingWipe[region]; pending {
			continue
		}
		if r.pendingWipe == nil {
			r.pendingWipe = make(map[int]wipeRequest)
		}
		r.pendingWipe[region] = wipeRequest{keyID: "", since: time.Now()}
		r.queueWipeRegion(region)
		r.recordUsage("wipe_queued", map[string]any{
			"region": region, "fromOwner": entry.ID, "cleanup": true,
		})
	}
}

// cancelCleanupWipesLocked calls off pending cleanup wipes for
// entry's machines: the key was extended back to life, so its data
// stays. Buyer-specific pending wipes (a different key waiting) are
// untouched. Caller holds r.mu.
func (r *relay) cancelCleanupWipesLocked(entry customerKey) {
	if r.regions == nil {
		return
	}
	for _, region := range keyRegions(entry) {
		if pw, ok := r.pendingWipe[region]; ok && pw.keyID == "" {
			delete(r.pendingWipe, region)
			r.queueWipeCancel(region)
			r.recordUsage("wipe_cancelled", map[string]any{"region": region, "keyId": entry.ID})
		}
	}
}

// wipeCleanupGrace is how long after a key's rental ends the relay
// waits before wiping its machines: long enough for a just-late
// renewal to land and cancel the cleanup, keeping the buyer's data.
const wipeCleanupGrace = 5 * time.Minute

// sweepEndedKeysLocked queues cleanup wipes for keys whose rental
// ended at least the grace span ago: wall-clock keys by their
// expiry, metered keys by when the sweep first saw them exhausted.
// Revoked keys are handled at revoke time, not here. Caller holds
// r.mu.
func (r *relay) sweepEndedKeysLocked(now time.Time) {
	if r.keys == nil || r.regions == nil {
		return
	}
	for _, entry := range r.keys.list() {
		if entry.Revoked {
			continue
		}
		if entry.Metered {
			if entry.status(now) != "exhausted" {
				delete(r.endSeen, entry.ID)
				continue
			}
			if r.endSeen == nil {
				r.endSeen = make(map[string]time.Time)
			}
			first, ok := r.endSeen[entry.ID]
			if !ok {
				r.endSeen[entry.ID] = now
				continue
			}
			if now.Sub(first) >= wipeCleanupGrace {
				r.queueCleanupWipesLocked(entry)
			}
			continue
		}
		if entry.status(now) == "expired" && now.Sub(entry.ExpiresAt) >= wipeCleanupGrace {
			r.queueCleanupWipesLocked(entry)
		}
	}
}

// claimByKey is the buyer entry point: the key resolves to one of its
// regions' live standing sessions. A multi-region key must name the region
// (the buyer page's hub claims each rented machine separately); a
// single-region key may omit it. Unknown keys count toward the same guess
// lockout as room codes; a valid key whose region is offline does not.

// regionSessionLocked resolves a region's current session through
// its room code, or nil. Caller holds r.mu.
func (r *relay) regionSessionLocked(region int) *session {
	if r.regions == nil {
		return nil
	}
	code, ok := r.regions.codeOf(region)
	if !ok {
		return nil
	}
	id, ok := r.byCode[code]
	if !ok {
		return nil
	}
	return r.find(id)
}

// floatingHeldLocked lists the machines a floating key holds. The
// hold is sticky for the key's whole lifetime (holdsMachines): a
// buyer who leaves and returns always lands on the same machine,
// with their game exactly as they left it. Caller holds r.mu.
func (r *relay) floatingHeldLocked(entry customerKey, now time.Time) []int {
	if !entry.Floating || !entry.holdsMachines(now) {
		return nil
	}
	held := make([]int, 0, len(entry.Assigned))
	for _, a := range entry.Assigned {
		held = append(held, a.Region)
	}
	return held
}

// machineBusyLocked reports whether a machine is unavailable to a
// floating key: someone controls its session, another key holds
// its claim, or another floating key reserves it. Caller holds r.mu.
func (r *relay) machineBusyLocked(region int, exceptKeyID string, now time.Time) bool {
	if s := r.regionSessionLocked(region); s != nil {
		if s.controller != "" {
			return true
		}
		if s.keyID != "" && s.keyID != exceptKeyID && r.keys != nil {
			// The claim stamp blocks only while that key can still
			// come back for the machine: a deleted, revoked, expired
			// or exhausted key's stamp is void (its session is cut
			// at the next renew anyway).
			if entry, ok := r.keys.get(s.keyID); ok && entry.status(now) == "active" {
				return true
			}
		}
	}
	if r.keys != nil {
		for _, other := range r.keys.list() {
			if !other.Floating || other.ID == exceptKeyID {
				continue
			}
			for _, held := range r.floatingHeldLocked(other, now) {
				if held == region {
					return true
				}
			}
		}
	}
	return false
}

// freeMachinesLocked lists every machine a floating key could take
// right now, best first: already-sharing machines, then ones whose
// display is open, then closed ones (needing a remote open).
// Caller holds r.mu.
func (r *relay) freeMachinesLocked(exceptKeyID string, now time.Time) []int {
	candidates := map[int]bool{}
	r.hostMu.Lock()
	for region := range r.hostReport {
		candidates[region] = true
	}
	r.hostMu.Unlock()
	if r.regions != nil {
		for _, rc := range r.regions.list() {
			candidates[rc.Region] = true
		}
	}
	type scored struct{ region, tier int }
	free := []scored{}
	for region := range candidates {
		if r.machineBusyLocked(region, exceptKeyID, now) {
			continue
		}
		tier := 2
		if s := r.regionSessionLocked(region); s != nil && r.claimable(s) {
			tier = 0
		} else {
			r.hostMu.Lock()
			if state, ok := r.hostReport[region]; ok && state.Open {
				tier = 1
			}
			r.hostMu.Unlock()
		}
		free = append(free, scored{region, tier})
	}
	sort.Slice(free, func(i, j int) bool {
		if free[i].tier != free[j].tier {
			return free[i].tier < free[j].tier
		}
		return free[i].region < free[j].region
	})
	out := make([]int, 0, len(free))
	for _, f := range free {
		out = append(out, f.region)
	}
	return out
}

// resolveFloatingTargetLocked decides which machine a floating
// key's claim lands on: an explicitly named held machine, the one
// machine it already holds, or a fresh assignment of a free one.
// The failure is an HTTP status plus its text (409 splits into
// "key slots full" and "no free machine available"). Caller holds
// r.mu.
func (r *relay) resolveFloatingTargetLocked(entry customerKey, target int, assignNew bool, now time.Time) (int, int, string) {
	held := r.floatingHeldLocked(entry, now)
	if target != 0 {
		for _, region := range held {
			if region == target {
				return target, 0, ""
			}
		}
		return 0, http.StatusBadRequest, "region not covered by this key"
	}
	if !assignNew && len(held) == 1 {
		return held[0], 0, ""
	}
	if len(held) >= entry.slotCount() {
		return 0, http.StatusConflict, "key slots full"
	}
	free := r.freeMachinesLocked(entry.ID, now)
	if len(free) == 0 {
		return 0, http.StatusConflict, "no free machine available"
	}
	if _, ok := r.keys.addAssigned(entry.ID, free[0], now); !ok {
		return 0, http.StatusInternalServerError, "unable to assign machine"
	}
	return free[0], 0, ""
}

func (r *relay) claimByKey(w http.ResponseWriter, q *http.Request) {
	var body struct {
		Controller string `json:"controller"`
		Region     int    `json:"region"`
		AssignNew  bool   `json:"assignNew"`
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
	if entry.Floating {
		resolved, failStatus, failText := r.resolveFloatingTargetLocked(entry, target, body.AssignNew, time.Now())
		if failStatus != 0 {
			r.recordUsage("claim_fail", map[string]any{
				"key": formatKey(entry.Key), "keyId": entry.ID, "region": target,
				"status": failStatus, "reason": failText, "floating": true,
			})
			r.mu.Unlock()
			http.Error(w, failText, failStatus)
			return
		}
		target = resolved
	} else {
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
	}
	if entry.HasWindow && !entry.windowActive(time.Now()) {
		r.mu.Unlock()
		http.Error(w, "key outside window", http.StatusForbidden)
		return
	}
	if r.wipeGateLocked(target, entry.ID) {
		// The machine still holds a previous buyer's game data. The
		// claim answers like an offline machine while the host wipes
		// it: the buyer page waits, and its open request is remembered
		// and queued the moment the wipe lands.
		r.recordUsage("claim_wait_wipe", map[string]any{
			"key": formatKey(entry.Key), "keyId": entry.ID, "region": target,
			"floating": entry.Floating,
		})
		r.mu.Unlock()
		if entry.Floating {
			writeJSON(w, http.StatusNotFound, map[string]any{"error": "offline", "assignedRegion": target})
			return
		}
		http.NotFound(w, q)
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
		r.recordUsage("claim_fail", map[string]any{
			"key": formatKey(entry.Key), "keyId": entry.ID, "region": target,
			"status": http.StatusNotFound, "reason": "offline", "floating": entry.Floating,
		})
		r.mu.Unlock()
		if entry.Floating {
			// The assignment stands; the page needs the region so it
			// can offer the remote-open button for exactly that one.
			writeJSON(w, http.StatusNotFound, map[string]any{"error": "offline", "assignedRegion": target})
			return
		}
		http.NotFound(w, q)
		return
	}
	if s.controller != "" && subtle.ConstantTimeCompare([]byte(s.controller), []byte(body.Controller)) != 1 {
		r.recordUsage("claim_fail", map[string]any{
			"key": formatKey(entry.Key), "keyId": entry.ID, "region": target,
			"status": http.StatusConflict, "reason": "controller_conflict", "floating": entry.Floating,
		})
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
	if r.regions != nil {
		r.regions.setOwner(target, entry.ID)
	}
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
	regionNumbers := entry.regionList()
	freeAvailable := 0
	if entry.Floating {
		now := time.Now()
		regionNumbers = r.floatingHeldLocked(entry, now)
		// Machines this key could still take: free ones minus the
		// ones it already holds (its own reservations count as free
		// for itself in the assignment scan).
		freeList := r.freeMachinesLocked(entry.ID, now)
		freeAvailable = len(freeList)
		for _, held := range regionNumbers {
			for _, free := range freeList {
				if free == held {
					freeAvailable--
				}
			}
		}
	}
	regions := make([]map[string]any, 0, len(regionNumbers))
	for _, region := range regionNumbers {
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
	if entry.Floating {
		payload["floating"] = true
		payload["slots"] = entry.slotCount()
		payload["freeAvailable"] = freeAvailable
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
		// Floating keys rent Slots machines, assigned at claim time.
		Floating bool `json:"floating"`
		Slots    int  `json:"slots"`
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
	if r.keys == nil || !valid {
		http.Error(w, "invalid key request", http.StatusBadRequest)
		return
	}
	var entry customerKey
	var err error
	if body.Floating {
		if body.Slots < 1 || body.Slots > 64 {
			http.Error(w, "invalid key request", http.StatusBadRequest)
			return
		}
		entry, err = r.keys.createFloating(body.Slots, strings.TrimSpace(body.Note), duration, body.Metered, windowStart, windowEnd)
	} else {
		if !validRegionSet(regions) {
			http.Error(w, "invalid key request", http.StatusBadRequest)
			return
		}
		entry, err = r.keys.create(regions, strings.TrimSpace(body.Note), duration, body.Metered, windowStart, windowEnd)
	}
	if err != nil {
		http.Error(w, "unable to create key", http.StatusInternalServerError)
		return
	}
	r.recordUsage("key_created", map[string]any{
		"key": formatKey(entry.Key), "keyId": entry.ID,
		"regions": entry.regionList(), "expiresAt": entry.ExpiresAt.UnixMilli(),
		"floating": entry.Floating, "slots": entry.slotCount(),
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
	// The rental is over: its machines are wiped for the next buyer.
	r.mu.Lock()
	r.queueCleanupWipesLocked(entry)
	r.mu.Unlock()
	r.recordUsage("key_revoked", map[string]any{"key": formatKey(entry.Key), "keyId": entry.ID})
	writeJSON(w, http.StatusOK, keyInfo(entry, time.Now()))
}

func (r *relay) adminDeleteKey(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	if r.keys == nil {
		http.NotFound(w, q)
		return
	}
	entry, ok := r.keys.delete(q.PathValue("id"))
	if !ok {
		http.NotFound(w, q)
		return
	}
	// The rental is over: its machines are wiped for the next buyer.
	r.mu.Lock()
	r.queueCleanupWipesLocked(entry)
	r.mu.Unlock()
	r.recordUsage("key_deleted", map[string]any{"key": formatKey(entry.Key), "keyId": entry.ID})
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
	// A lapsed key brought back to life keeps its data: call off any
	// cleanup wipe the expiry sweep queued for its machines. (A
	// revoked key stays revoked through an extend, so its cleanup
	// stands.)
	if entry.status(time.Now()) == "active" {
		r.mu.Lock()
		r.cancelCleanupWipesLocked(entry)
		r.mu.Unlock()
	}
	r.recordUsage("key_extended", map[string]any{
		"key": formatKey(entry.Key), "keyId": entry.ID, "expiresAt": entry.ExpiresAt.UnixMilli(),
	})
	writeJSON(w, http.StatusOK, keyInfo(entry, time.Now()))
}
