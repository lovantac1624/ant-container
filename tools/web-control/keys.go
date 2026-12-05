package main

import (
	"crypto/rand"
	"crypto/subtle"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"sort"
	"strconv"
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
	Region  int   `json:"region"`
	Regions []int `json:"regions,omitempty"`
	// Machines is the key's bound machine set in multi-host form: each
	// entry names a host and a region on it. When present it is the
	// truth; Regions/Region stay in sync with its region numbers so
	// older servers can still read newer key files. Files written
	// before multi-host have no Machines: every region is on the
	// default host (see machineList).
	Machines   []keyMachine `json:"machines,omitempty"`
	Note       string       `json:"note,omitempty"`
	CreatedAt  time.Time    `json:"createdAt"`
	ExpiresAt  time.Time    `json:"expiresAt"`
	Revoked    bool         `json:"revoked,omitempty"`
	LastUsedAt time.Time    `json:"lastUsedAt,omitempty"`
	// Floating keys are not bound to machines when sold: the key rents
	// Slots machines and the relay assigns whichever machine is free
	// when the buyer claims. Assigned holds the key's machines; the
	// hold is sticky for the key's whole lifetime (see holdsMachines),
	// so the buyer always returns to the same machine and their game
	// exactly as they left it.
	Floating bool            `json:"floating,omitempty"`
	Slots    int             `json:"slots,omitempty"`
	Assigned []keyAssignment `json:"assigned,omitempty"`
	// Window restricts when the key may be used, as "7-17" (ICT
	// hours, start inclusive, end exclusive; start > end wraps past
	// midnight). Set from an off-peak shop package at fulfillment;
	// empty means usable at any hour.
	Window string `json:"window,omitempty"`
}

// keyMachine is one bound machine in a key file / key info payload:
// a region on a host. Host is omitted for the default host, matching
// the pre-multi-host format.
type keyMachine struct {
	Host   string `json:"host,omitempty"`
	Region int    `json:"region"`
}

// id is the entry's composite identity, with the host defaulted.
func (m keyMachine) id() machineID {
	return machineID{Host: normalizeHostID(m.Host), Region: m.Region}
}

// keyMachineOf builds the stored form of a machine (default host elided).
func keyMachineOf(machine machineID) keyMachine {
	host := machine.Host
	if host == defaultHostID {
		host = ""
	}
	return keyMachine{Host: host, Region: machine.Region}
}

// keyAssignment is one machine a floating key currently holds.
type keyAssignment struct {
	// Host is the machine's host device; empty in pre-multi-host
	// files, where every assignment was on the default host.
	Host   string `json:"host,omitempty"`
	Region int    `json:"region"`
	At     int64  `json:"at"` // unix milli, when the reservation was made
}

// machine is the assignment's composite identity, with the host defaulted.
func (a keyAssignment) machine() machineID {
	return machineID{Host: normalizeHostID(a.Host), Region: a.Region}
}

// regionList is the key's region-number set: the multi-region field when
// present, otherwise the legacy single region. Kept for the displays
// that only ever showed numbers (CSV export, legacy payloads); logic
// that decides WHICH machine a key means uses machineList.
func (k customerKey) regionList() []int {
	if len(k.Regions) > 0 {
		return k.Regions
	}
	if k.Region > 0 {
		return []int{k.Region}
	}
	return nil
}

// machineList is the key's bound machines: the multi-host field when
// present, otherwise the region set mapped onto the default host.
func (k customerKey) machineList() []machineID {
	if len(k.Machines) > 0 {
		machines := make([]machineID, 0, len(k.Machines))
		for _, entry := range k.Machines {
			machines = append(machines, entry.id())
		}
		return machines
	}
	regions := k.regionList()
	machines := make([]machineID, 0, len(regions))
	for _, region := range regions {
		machines = append(machines, mainMachine(region))
	}
	return machines
}

// assignedMachines is the machines a floating key currently holds.
func (k customerKey) assignedMachines() []machineID {
	machines := make([]machineID, 0, len(k.Assigned))
	for _, a := range k.Assigned {
		machines = append(machines, a.machine())
	}
	return machines
}

func (k customerKey) coversMachine(machine machineID) bool {
	for _, candidate := range k.machineList() {
		if candidate == machine {
			return true
		}
	}
	return false
}

// resolveCoveredMachine picks the machine a key-holder request means
// from the key's covered set (bound machines, or a floating key's held
// machines): an explicit host names it directly; without one, the
// region number must match exactly one covered machine — a key holding
// region 1 on two hosts has to say which device it means.
func resolveCoveredMachine(covered []machineID, host string, region int) (machineID, bool) {
	if region < 1 || region > 64 {
		return machineID{}, false
	}
	if host != "" {
		machine := machineID{Host: normalizeHostID(host), Region: region}
		for _, candidate := range covered {
			if candidate == machine {
				return machine, true
			}
		}
		return machineID{}, false
	}
	var match machineID
	found := false
	for _, candidate := range covered {
		if candidate.Region != region {
			continue
		}
		if found {
			return machineID{}, false // ambiguous across hosts
		}
		match, found = candidate, true
	}
	return match, found
}

// slotCount is how many machines the key may hold at once: the slot
// count for a floating key, the machine count for a bound one.
func (k customerKey) slotCount() int {
	if k.Floating {
		if k.Slots > 0 {
			return k.Slots
		}
		return 1
	}
	return len(k.machineList())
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

// holdsMachines reports whether the key's machine assignments still
// stand: until the key is revoked or expires.
func (k customerKey) holdsMachines(now time.Time) bool {
	if k.Revoked {
		return false
	}
	return now.Before(k.ExpiresAt)
}

type keyStore struct {
	mu        sync.Mutex
	path      string
	byID      map[string]*customerKey
	byKey     map[string]*customerKey
	saveTimer *time.Timer
}

// scheduleSaveLocked persists the store a moment after a burst of
// low-stakes mutations (claim touches, floating assignments)
// instead of rewriting the whole file inside the relay lock on
// every claim. Money-path mutations (create, extend, revoke,
// delete, order fulfillment) keep saving synchronously. Caller
// holds s.mu.
func (s *keyStore) scheduleSaveLocked() {
	if s.saveTimer != nil {
		return
	}
	s.saveTimer = time.AfterFunc(time.Second, func() {
		s.mu.Lock()
		defer s.mu.Unlock()
		s.saveTimer = nil
		s.saveLocked()
	})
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
	raw := readStoreBytes(path)
	if raw == nil {
		return store
	}
	var stored struct {
		Keys []customerKey `json:"keys"`
	}
	if !unmarshalStore(path, raw, &stored) {
		log.Printf("Customer keys: ignoring corrupt %s", path)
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

func (s *keyStore) saveLocked() {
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
	if err := writeFileSync(s.path, raw, 0o600); err != nil {
		log.Printf("Customer keys: cannot save %s: %v", s.path, err)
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

// validMachineSet is validRegionSet for composite machines: 1–64
// distinct (host, region) pairs, region numbers in range, host labels
// already normalized by the caller.
func validMachineSet(machines []machineID) bool {
	if len(machines) == 0 || len(machines) > 64 {
		return false
	}
	seen := make(map[machineID]bool, len(machines))
	for _, machine := range machines {
		if machine.Region < 1 || machine.Region > 64 || seen[machine] {
			return false
		}
		seen[machine] = true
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

// finishLocked applies the duration, stores the entry and persists
// it; caller holds s.mu.
func (s *keyStore) finishLocked(entry *customerKey, ttl time.Duration) customerKey {
	entry.ExpiresAt = entry.CreatedAt.Add(ttl)
	s.byID[entry.ID] = entry
	s.byKey[entry.Key] = entry
	s.saveLocked()
	return *entry
}

func (s *keyStore) create(machines []machineID, note string, ttl time.Duration) (customerKey, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	id, key, err := s.mintLocked()
	if err != nil {
		return customerKey{}, err
	}
	entry := &customerKey{ID: id, Key: key, Note: note, CreatedAt: time.Now()}
	entry.setMachines(machines)
	return s.finishLocked(entry, ttl), nil
}

// setMachines records the key's bound machines, keeping the legacy
// region fields in sync (first machine's region, then every region
// number) so older servers can still read the file.
func (k *customerKey) setMachines(machines []machineID) {
	k.Machines = make([]keyMachine, 0, len(machines))
	k.Regions = make([]int, 0, len(machines))
	for _, machine := range machines {
		k.Machines = append(k.Machines, keyMachineOf(machine))
		k.Regions = append(k.Regions, machine.Region)
	}
	if len(machines) > 0 {
		k.Region = machines[0].Region
	}
}

// createFloating mints a key bound to no machine: it rents slots
// machines, assigned from whichever are free at claim time.
func (s *keyStore) createFloating(slots int, note string, ttl time.Duration) (customerKey, error) {
	return s.createFloatingWindow(slots, note, ttl, "")
}

// createFloatingWindow is createFloating for an off-peak package:
// the key carries the package's usable-hours window.
func (s *keyStore) createFloatingWindow(slots int, note string, ttl time.Duration, window string) (customerKey, error) {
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
		Floating: true, Slots: slots, Window: window,
	}
	return s.finishLocked(entry, ttl), nil
}

// parseKeyWindow reads an off-peak window "7-17": whole ICT hours,
// start inclusive, end exclusive. A start past the end wraps past
// midnight ("22-6" covers the night).
func parseKeyWindow(window string) (int, int, bool) {
	startText, endText, found := strings.Cut(window, "-")
	if !found {
		return 0, 0, false
	}
	start, errStart := strconv.Atoi(strings.TrimSpace(startText))
	end, errEnd := strconv.Atoi(strings.TrimSpace(endText))
	if errStart != nil || errEnd != nil || start < 0 || start > 23 || end < 0 || end > 24 || start == end {
		return 0, 0, false
	}
	return start, end, true
}

// keyWindowActive reports whether a key with this window may be
// used at now (Vietnam time). An empty or unreadable window never
// blocks: a config typo must not lock paying customers out.
func keyWindowActive(window string, now time.Time) bool {
	if window == "" {
		return true
	}
	start, end, ok := parseKeyWindow(window)
	if !ok {
		return true
	}
	hour := now.In(time.FixedZone("ICT", 7*60*60)).Hour()
	if start < end {
		return hour >= start && hour < end
	}
	return hour >= start || hour < end
}

// addAssigned appends one reservation to a floating key.
func (s *keyStore) addAssigned(id string, machine machineID, now time.Time) (customerKey, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	entry, ok := s.byID[id]
	if !ok {
		return customerKey{}, false
	}
	assignment := keyAssignment{Region: machine.Region, At: now.UnixMilli()}
	if machine.Host != defaultHostID {
		assignment.Host = machine.Host
	}
	entry.Assigned = append(entry.Assigned, assignment)
	s.scheduleSaveLocked()
	return *entry, true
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
		s.scheduleSaveLocked()
	}
}

// live reports whether the key may control a session right now:
// not revoked and not expired.
func (s *keyStore) live(id string) bool {
	entry, ok := s.get(id)
	return ok && entry.status(time.Now()) == "active"
}

func keyInfo(entry customerKey, now time.Time) map[string]any {
	info := map[string]any{
		"id": entry.ID, "key": formatKey(entry.Key), "region": entry.Region,
		"regions":  entry.regionList(),
		"machines": machinePayload(entry.machineList()),
		"note":     entry.Note, "createdAt": entry.CreatedAt.UnixMilli(),
		"expiresAt": entry.ExpiresAt.UnixMilli(), "status": entry.status(now),
	}
	if !entry.LastUsedAt.IsZero() {
		info["lastUsedAt"] = entry.LastUsedAt.UnixMilli()
	}
	if entry.Window != "" {
		info["window"] = entry.Window
	}
	if entry.Floating {
		info["floating"] = true
		info["slots"] = entry.slotCount()
		assigned := []int{}
		for _, a := range entry.Assigned {
			assigned = append(assigned, a.Region)
		}
		info["assigned"] = assigned
		info["assignedMachines"] = machinePayload(entry.assignedMachines())
	}
	return info
}

// machinePayload renders machines for API responses: region numbers
// plus the host label (always present here, unlike the stored form,
// so clients never have to guess the default).
func machinePayload(machines []machineID) []map[string]any {
	out := make([]map[string]any, 0, len(machines))
	for _, machine := range machines {
		out = append(out, map[string]any{"host": machine.Host, "region": machine.Region})
	}
	return out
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
	case "revoked", "expired":
		return entry, http.StatusForbidden
	}
	return entry, 0
}

func writeKeyLookupError(w http.ResponseWriter, q *http.Request, entry customerKey, status int) {
	switch status {
	case http.StatusTooManyRequests:
		http.Error(w, "too many failed attempts, try again later", status)
	case http.StatusForbidden:
		if entry.status(time.Now()) == "revoked" {
			http.Error(w, "key revoked", status)
		} else {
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
func (r *relay) wipeGateLocked(machine machineID, keyID string) bool {
	if r.regions == nil {
		return false
	}
	if pw, pending := r.pendingWipe[machine]; pending {
		if pw.keyID == "" && r.regions.ownerOf(machine) == keyID {
			// A cleanup wipe queued when this key had lapsed; the
			// key is claiming again (it was renewed), so call the
			// wipe off and let the claim through — the data is the
			// key's own and stays.
			delete(r.pendingWipe, machine)
			r.queueWipeCancel(machine)
			return false
		}
		return true
	}
	owner := r.regions.ownerOf(machine)
	if owner == "" || owner == keyID {
		return false
	}
	if s := r.machineSessionLocked(machine); s != nil && s.controller != "" {
		return false
	}
	if r.pendingWipe == nil {
		r.pendingWipe = make(map[machineID]wipeRequest)
	}
	r.pendingWipe[machine] = wipeRequest{keyID: keyID, since: time.Now()}
	r.queueWipeRegion(machine)
	r.recordUsage("wipe_queued", map[string]any{
		"host": machine.Host, "region": machine.Region, "forKeyId": keyID, "fromOwner": owner,
	})
	return true
}

// keyMachines lists every machine a key's data may live on: its bound
// machines plus a floating key's assigned machines.
func keyMachines(entry customerKey) []machineID {
	seen := map[machineID]bool{}
	machines := []machineID{}
	for _, machine := range entry.machineList() {
		if !seen[machine] {
			seen[machine] = true
			machines = append(machines, machine)
		}
	}
	for _, machine := range entry.assignedMachines() {
		if !seen[machine] {
			seen[machine] = true
			machines = append(machines, machine)
		}
	}
	return machines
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
	for _, machine := range keyMachines(entry) {
		if r.regions.ownerOf(machine) != entry.ID {
			continue
		}
		if _, pending := r.pendingWipe[machine]; pending {
			continue
		}
		if r.pendingWipe == nil {
			r.pendingWipe = make(map[machineID]wipeRequest)
		}
		r.pendingWipe[machine] = wipeRequest{keyID: "", since: time.Now()}
		r.queueWipeRegion(machine)
		r.recordUsage("wipe_queued", map[string]any{
			"host": machine.Host, "region": machine.Region, "fromOwner": entry.ID, "cleanup": true,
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
	for _, machine := range keyMachines(entry) {
		if pw, ok := r.pendingWipe[machine]; ok && pw.keyID == "" {
			delete(r.pendingWipe, machine)
			r.queueWipeCancel(machine)
			r.recordUsage("wipe_cancelled", map[string]any{
				"host": machine.Host, "region": machine.Region, "keyId": entry.ID,
			})
		}
	}
}

// wipeCleanupGrace is how long after a key's rental ends the relay
// waits before wiping its machines: long enough for a just-late
// renewal to land and cancel the cleanup, keeping the buyer's data.
const wipeCleanupGrace = 5 * time.Minute

// sweepEndedKeysLocked queues cleanup wipes for keys that expired
// at least the grace span ago. Revoked keys are handled at revoke
// time, not here. Caller holds r.mu.
func (r *relay) sweepEndedKeysLocked(now time.Time) {
	if r.keys == nil || r.regions == nil {
		return
	}
	for _, entry := range r.keys.list() {
		if entry.Revoked {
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

// machineSessionLocked resolves a machine's current session through
// its room code, or nil. Caller holds r.mu.
func (r *relay) machineSessionLocked(machine machineID) *session {
	if r.regions == nil {
		return nil
	}
	code, ok := r.regions.codeOf(machine)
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
func (r *relay) floatingHeldLocked(entry customerKey, now time.Time) []machineID {
	if !entry.Floating || !entry.holdsMachines(now) {
		return nil
	}
	return entry.assignedMachines()
}

// machineBusyLocked reports whether a machine is unavailable to a
// floating key: someone controls its session, another key holds
// its claim, or another floating key reserves it. Caller holds r.mu.
func (r *relay) machineBusyLocked(machine machineID, exceptKeyID string, now time.Time) bool {
	if s := r.machineSessionLocked(machine); s != nil {
		if s.controller != "" {
			return true
		}
		if s.keyID != "" && s.keyID != exceptKeyID && r.keys != nil {
			// The claim stamp blocks only while that key can still
			// come back for the machine: a deleted, revoked or
			// expired key's stamp is void (its session is cut at
			// the next renew anyway).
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
				if held == machine {
					return true
				}
			}
		}
	}
	return false
}

// freeMachinesLocked lists every machine a floating key could take
// right now — across ALL hosts — best first: already-sharing
// machines, then ones whose display is open, then closed ones
// (needing a remote open). Ties break by host then region, so the
// default host's machines fill first. Caller holds r.mu.
func (r *relay) freeMachinesLocked(exceptKeyID string, now time.Time) []machineID {
	candidates := map[machineID]bool{}
	r.hostMu.Lock()
	for host, link := range r.hosts {
		for region := range link.report {
			candidates[machineID{Host: host, Region: region}] = true
		}
	}
	r.hostMu.Unlock()
	if r.regions != nil {
		for _, rc := range r.regions.list() {
			candidates[rc.machine()] = true
		}
	}
	type scored struct {
		machine machineID
		tier    int
	}
	free := []scored{}
	for machine := range candidates {
		if r.machineBusyLocked(machine, exceptKeyID, now) {
			continue
		}
		tier := 2
		if s := r.machineSessionLocked(machine); s != nil && r.claimable(s) {
			tier = 0
		} else {
			r.hostMu.Lock()
			if link := r.hostLinkIf(machine.Host); link != nil {
				if state, ok := link.report[machine.Region]; ok && state.Open {
					tier = 1
				}
			}
			r.hostMu.Unlock()
		}
		free = append(free, scored{machine, tier})
	}
	sort.Slice(free, func(i, j int) bool {
		if free[i].tier != free[j].tier {
			return free[i].tier < free[j].tier
		}
		return machineLess(free[i].machine, free[j].machine)
	})
	out := make([]machineID, 0, len(free))
	for _, f := range free {
		out = append(out, f.machine)
	}
	return out
}

// resolveFloatingTargetLocked decides which machine a floating
// key's claim lands on: an explicitly named held machine (host and
// region; the host may be omitted when the region number matches
// exactly one held machine), the one machine it already holds, or a
// fresh assignment of a free one — on any host. The failure is an
// HTTP status plus its text (409 splits into "key slots full" and
// "no free machine available"). Caller holds r.mu.
func (r *relay) resolveFloatingTargetLocked(entry customerKey, host string, target int, assignNew bool, now time.Time) (machineID, int, string) {
	held := r.floatingHeldLocked(entry, now)
	if target != 0 {
		if machine, ok := resolveCoveredMachine(held, host, target); ok {
			return machine, 0, ""
		}
		return machineID{}, http.StatusBadRequest, "region not covered by this key"
	}
	if !assignNew && len(held) == 1 {
		return held[0], 0, ""
	}
	if len(held) >= entry.slotCount() {
		return machineID{}, http.StatusConflict, "key slots full"
	}
	free := r.freeMachinesLocked(entry.ID, now)
	if len(free) == 0 {
		return machineID{}, http.StatusConflict, "no free machine available"
	}
	if _, ok := r.keys.addAssigned(entry.ID, free[0], now); !ok {
		return machineID{}, http.StatusInternalServerError, "unable to assign machine"
	}
	return free[0], 0, ""
}

func (r *relay) claimByKey(w http.ResponseWriter, q *http.Request) {
	var body struct {
		Controller string `json:"controller"`
		Region     int    `json:"region"`
		// Host names the device the region lives on; pages that
		// predate multi-host omit it and the region number resolves
		// when the key covers it on exactly one host.
		Host      string `json:"host"`
		AssignNew bool   `json:"assignNew"`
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
	if !keyWindowActive(entry.Window, time.Now()) {
		r.mu.Unlock()
		http.Error(w, fmt.Sprintf("key giờ thấp điểm chỉ dùng được trong khung %s (giờ Việt Nam)", entry.Window), http.StatusForbidden)
		return
	}
	var target machineID
	if entry.Floating {
		resolved, failStatus, failText := r.resolveFloatingTargetLocked(entry, body.Host, body.Region, body.AssignNew, time.Now())
		if failStatus != 0 {
			r.recordUsage("claim_fail", map[string]any{
				"key": formatKey(entry.Key), "keyId": entry.ID, "region": body.Region,
				"status": failStatus, "reason": failText, "floating": true,
			})
			r.mu.Unlock()
			http.Error(w, failText, failStatus)
			return
		}
		target = resolved
	} else {
		machine, ok := resolveCoveredMachine(entry.machineList(), body.Host, body.Region)
		if !ok && body.Region == 0 && body.Host == "" {
			if machines := entry.machineList(); len(machines) == 1 {
				machine, ok = machines[0], true
			}
		}
		if !ok {
			r.mu.Unlock()
			http.Error(w, "region not covered by this key", http.StatusBadRequest)
			return
		}
		target = machine
	}
	if r.wipeGateLocked(target, entry.ID) {
		// The machine still holds a previous buyer's game data. The
		// claim answers like an offline machine while the host wipes
		// it: the buyer page waits, and its open request is remembered
		// and queued the moment the wipe lands.
		r.recordUsage("claim_wait_wipe", map[string]any{
			"key": formatKey(entry.Key), "keyId": entry.ID,
			"host": target.Host, "region": target.Region,
			"floating": entry.Floating,
		})
		r.mu.Unlock()
		if entry.Floating {
			writeJSON(w, http.StatusNotFound, map[string]any{
				"error": "offline", "assignedRegion": target.Region, "assignedHost": target.Host,
			})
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
			"key": formatKey(entry.Key), "keyId": entry.ID,
			"host": target.Host, "region": target.Region,
			"status": http.StatusNotFound, "reason": "offline", "floating": entry.Floating,
		})
		r.mu.Unlock()
		if entry.Floating {
			// The assignment stands; the page needs the machine so it
			// can offer the remote-open button for exactly that one.
			writeJSON(w, http.StatusNotFound, map[string]any{
				"error": "offline", "assignedRegion": target.Region, "assignedHost": target.Host,
			})
			return
		}
		http.NotFound(w, q)
		return
	}
	if s.controller != "" && subtle.ConstantTimeCompare([]byte(s.controller), []byte(body.Controller)) != 1 {
		r.recordUsage("claim_fail", map[string]any{
			"key": formatKey(entry.Key), "keyId": entry.ID,
			"host": target.Host, "region": target.Region,
			"status": http.StatusConflict, "reason": "controller_conflict", "floating": entry.Floating,
		})
		r.mu.Unlock()
		http.Error(w, "another browser already controls this region", http.StatusConflict)
		return
	}
	s.controller = body.Controller
	s.claimedAt = time.Now()
	s.keyID = entry.ID
	if r.regions != nil {
		r.regions.setOwner(target, entry.ID)
	}
	if s.https != nil {
		s.https.lastViewer = time.Now()
	}
	delete(r.codeFails, ip)
	r.mu.Unlock()
	r.keys.touch(entry.ID)
	r.recordUsage("claim", map[string]any{
		"key": formatKey(entry.Key), "keyId": entry.ID,
		"host": target.Host, "region": target.Region, "ip": ip,
	})
	info := r.sessionInfo(s)
	info["id"] = id
	info["region"] = target.Region
	info["host"] = target.Host
	info["keyExpiresAt"] = entry.ExpiresAt.UnixMilli()
	writeJSON(w, http.StatusOK, info)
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
	machines := entry.machineList()
	freeAvailable := 0
	if entry.Floating {
		now := time.Now()
		machines = r.floatingHeldLocked(entry, now)
		// Machines this key could still take: free ones minus the
		// ones it already holds (its own reservations count as free
		// for itself in the assignment scan).
		freeList := r.freeMachinesLocked(entry.ID, now)
		freeAvailable = len(freeList)
		for _, held := range machines {
			for _, free := range freeList {
				if free == held {
					freeAvailable--
				}
			}
		}
	}
	regions := make([]map[string]any, 0, len(machines))
	for _, machine := range machines {
		live := false
		busy := false
		name := ""
		if r.regions != nil {
			name = r.regions.nameOf(machine)
			if code, ok := r.regions.codeOf(machine); ok {
				if liveID, ok := r.byCode[code]; ok {
					if s := r.find(liveID); r.claimable(s) {
						live = true
						busy = s.controller != ""
					}
				}
			}
		}
		regions = append(regions, map[string]any{
			"region": machine.Region, "host": machine.Host,
			"hostOnline": r.hostOnlineFor(machine.Host),
			"live":       live, "busy": busy, "name": name,
		})
	}
	payload := map[string]any{
		"regions": regions, "keyExpiresAt": entry.ExpiresAt.UnixMilli(),
		"hostOnline": r.hostOnline(),
	}
	if entry.Window != "" {
		payload["window"] = entry.Window
		payload["windowActive"] = keyWindowActive(entry.Window, time.Now())
	}
	if entry.Floating {
		payload["floating"] = true
		payload["slots"] = entry.slotCount()
		payload["freeAvailable"] = freeAvailable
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
// hours, hours over days. The finest unit is minutes so short keys
// (15–30 minutes) are sellable; the minimum is five minutes and the
// cap matches the previous days limit.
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

// keyRegionConflict reports why a new bound key must not be created:
// one of the machines already belongs to a still-valid key. A second
// live key for the same machine leaves its buyer locked out (one
// controller per machine) and, when they do get in, triggers a
// handover wipe of the current renter's game data — so the admin has
// to revoke or delete the old key first. Returns "" when every
// requested machine is free.
func (r *relay) keyRegionConflict(machines []machineID, now time.Time) string {
	if r.keys == nil {
		return ""
	}
	ict := time.FixedZone("ICT", 7*60*60)
	for _, entry := range r.keys.list() {
		if entry.status(now) != "active" {
			continue
		}
		held := map[machineID]bool{}
		for _, machine := range keyMachines(entry) {
			held[machine] = true
		}
		for _, machine := range machines {
			if !held[machine] {
				continue
			}
			label := fmt.Sprintf("Máy %d", machine.Region)
			if machine.Host != defaultHostID {
				label = fmt.Sprintf("Máy %d (máy chủ %s)", machine.Region, machine.Host)
			}
			msg := fmt.Sprintf("%s đang có key %s còn hiệu lực", label, formatKey(entry.Key))
			if entry.Note != "" {
				msg += fmt.Sprintf(" (khách: %s)", entry.Note)
			}
			msg += fmt.Sprintf(", hết hạn %s — hãy thu hồi hoặc xóa key đó trước khi tạo key mới cho máy này.",
				entry.ExpiresAt.In(ict).Format("15:04 02/01/2006"))
			return msg
		}
	}
	return ""
}

func (r *relay) adminCreateKey(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	var body struct {
		Region  int   `json:"region"`
		Regions []int `json:"regions"`
		// Machines names bound machines with their hosts; Regions
		// alone (the pre-multi-host form) means the default host.
		Machines []keyMachine `json:"machines"`
		Note     string       `json:"note"`
		Days     float64      `json:"days"`
		Hours    float64      `json:"hours"`
		Minutes  float64      `json:"minutes"`
		// Floating keys rent Slots machines, assigned at claim time.
		Floating bool `json:"floating"`
		Slots    int  `json:"slots"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	machines := make([]machineID, 0, len(body.Machines))
	for _, entry := range body.Machines {
		machines = append(machines, entry.id())
	}
	if len(machines) == 0 {
		regions := body.Regions
		if len(regions) == 0 && body.Region > 0 {
			regions = []int{body.Region}
		}
		for _, region := range regions {
			machines = append(machines, mainMachine(region))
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
		entry, err = r.keys.createFloating(body.Slots, strings.TrimSpace(body.Note), duration)
	} else {
		if !validMachineSet(machines) {
			http.Error(w, "invalid key request", http.StatusBadRequest)
			return
		}
		if conflict := r.keyRegionConflict(machines, time.Now()); conflict != "" {
			http.Error(w, conflict, http.StatusConflict)
			return
		}
		entry, err = r.keys.create(machines, strings.TrimSpace(body.Note), duration)
	}
	if err != nil {
		http.Error(w, "unable to create key", http.StatusInternalServerError)
		return
	}
	r.recordUsage("key_created", map[string]any{
		"key": formatKey(entry.Key), "keyId": entry.ID,
		"regions": entry.regionList(), "machines": machinePayload(entry.machineList()),
		"expiresAt": entry.ExpiresAt.UnixMilli(),
		"floating":  entry.Floating, "slots": entry.slotCount(),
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
