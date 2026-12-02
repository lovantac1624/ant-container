package main

import (
	"crypto/subtle"
	"encoding/json"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
)

// regionRegistry assigns each app region a stable standing-room code. The
// Windows server owns the codes (persisted next to the executable), so the
// launcher can print every region's code and direct link at startup, and the
// app simply asks for its region's code instead of inventing one.
type regionRegistry struct {
	mu       sync.Mutex
	path     string
	byRegion map[int]*regionCode
}

type regionCode struct {
	Region int    `json:"region"`
	Name   string `json:"name,omitempty"`
	Code   string `json:"code"`
	// Owner is the customer key ID whose buyer last claimed this
	// region ("" when nobody has, "operator" after a room-code
	// claim). It drives the handover wipe: a different key claiming
	// the region must find the previous buyer's game data gone.
	Owner string `json:"owner,omitempty"`
}

func loadRegionRegistry(path string) *regionRegistry {
	registry := &regionRegistry{path: path, byRegion: make(map[int]*regionCode)}
	raw, err := os.ReadFile(path)
	if err != nil {
		if !os.IsNotExist(err) {
			log.Printf("Region codes: cannot read %s: %v", path, err)
		}
		return registry
	}
	var stored struct {
		Regions []regionCode `json:"regions"`
	}
	if err := json.Unmarshal(raw, &stored); err != nil {
		log.Printf("Region codes: ignoring corrupt %s: %v", path, err)
		return registry
	}
	for i := range stored.Regions {
		entry := stored.Regions[i]
		if entry.Region >= 1 && entry.Region <= 64 && validRoomCode(entry.Code) {
			registry.byRegion[entry.Region] = &entry
		}
	}
	return registry
}

func (g *regionRegistry) saveLocked() {
	regions := make([]regionCode, 0, len(g.byRegion))
	for _, entry := range g.byRegion {
		regions = append(regions, *entry)
	}
	sort.Slice(regions, func(i, j int) bool { return regions[i].Region < regions[j].Region })
	raw, err := json.MarshalIndent(map[string]any{"regions": regions}, "", "  ")
	if err != nil {
		return
	}
	tmp := g.path + ".tmp"
	if err := os.WriteFile(tmp, raw, 0o600); err == nil {
		if err := os.Rename(tmp, g.path); err != nil {
			log.Printf("Region codes: cannot save %s: %v", g.path, err)
		}
	}
}

// codeFor returns the region's stable code, generating and persisting one on
// first use. A non-empty name refreshes the stored display name.
func (g *regionRegistry) codeFor(region int, name string) (string, error) {
	g.mu.Lock()
	defer g.mu.Unlock()
	if entry, ok := g.byRegion[region]; ok {
		if name != "" && entry.Name != name {
			entry.Name = name
			g.saveLocked()
		}
		return entry.Code, nil
	}
	code, err := newToken(32)
	if err != nil {
		return "", err
	}
	g.byRegion[region] = &regionCode{Region: region, Name: name, Code: code}
	g.saveLocked()
	return code, nil
}

// ownerOf returns the key ID recorded as the region's data owner
// ("" when the region has no entry or no recorded owner).
func (g *regionRegistry) ownerOf(region int) string {
	g.mu.Lock()
	defer g.mu.Unlock()
	if entry, ok := g.byRegion[region]; ok {
		return entry.Owner
	}
	return ""
}

// setOwner records the region's data owner, persisting on change.
// Regions without a registry entry are skipped: ownership only
// matters once a region has a code, and codes precede any claim.
func (g *regionRegistry) setOwner(region int, owner string) {
	g.mu.Lock()
	defer g.mu.Unlock()
	entry, ok := g.byRegion[region]
	if !ok || entry.Owner == owner {
		return
	}
	entry.Owner = owner
	g.saveLocked()
}

// regionOfCode resolves a standing-room code back to its region.
func (g *regionRegistry) regionOfCode(code string) (int, bool) {
	g.mu.Lock()
	defer g.mu.Unlock()
	for _, entry := range g.byRegion {
		if subtle.ConstantTimeCompare([]byte(entry.Code), []byte(code)) == 1 {
			return entry.Region, true
		}
	}
	return 0, false
}

// codeOf returns the region's code without creating one.
func (g *regionRegistry) codeOf(region int) (string, bool) {
	g.mu.Lock()
	defer g.mu.Unlock()
	entry, ok := g.byRegion[region]
	if !ok {
		return "", false
	}
	return entry.Code, true
}

// nameOf returns the region's display name as last reported by the app
// ("" when the region never reported one).
func (g *regionRegistry) nameOf(region int) string {
	g.mu.Lock()
	defer g.mu.Unlock()
	if entry, ok := g.byRegion[region]; ok {
		return entry.Name
	}
	return ""
}

// knownCode reports whether code belongs to some region in the registry,
// regardless of whether that region is currently live.
func (g *regionRegistry) knownCode(code string) bool {
	g.mu.Lock()
	defer g.mu.Unlock()
	for _, entry := range g.byRegion {
		if subtle.ConstantTimeCompare([]byte(entry.Code), []byte(code)) == 1 {
			return true
		}
	}
	return false
}

func (g *regionRegistry) list() []regionCode {
	g.mu.Lock()
	defer g.mu.Unlock()
	regions := make([]regionCode, 0, len(g.byRegion))
	for _, entry := range g.byRegion {
		regions = append(regions, *entry)
	}
	sort.Slice(regions, func(i, j int) bool { return regions[i].Region < regions[j].Region })
	return regions
}

func defaultRegionRegistryPath() string {
	if configured := os.Getenv("ANT_WEB_STATE_FILE"); configured != "" {
		return configured
	}
	if exe, err := os.Executable(); err == nil {
		return filepath.Join(filepath.Dir(exe), "ant-rooms.json")
	}
	return "ant-rooms.json"
}

// assignRegionCode lets the app (publisher key) fetch its region's stable
// standing-room code from the server.
func (r *relay) assignRegionCode(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	var body struct {
		Region int    `json:"region"`
		Name   string `json:"name"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	if body.Region < 1 || body.Region > 64 {
		http.Error(w, "region must be between 1 and 64", http.StatusBadRequest)
		return
	}
	name := strings.TrimSpace(body.Name)
	if len(name) > 64 {
		name = name[:64]
	}
	code, err := r.regions.codeFor(body.Region, name)
	if err != nil {
		http.Error(w, "cannot generate a code", http.StatusInternalServerError)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"region": body.Region, "code": code})
}

// listRegions serves the launcher/status tooling: every region's code and
// whether its standing room is live right now.
func (r *relay) listRegions(w http.ResponseWriter, q *http.Request) {
	// Both operators read this list: the status board (publisher key)
	// and the admin page (admin key).
	if !tokenMatches(r.publisherKey, q) && !r.adminAuthorized(q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	// Both keys are accepted here, but only the publisher key can create
	// sessions. Say which one matched so clients (the app's connection
	// health check) can catch the classic mix-up of saving the admin
	// key as the publisher key instead of reporting a false pass.
	role := "admin"
	if tokenMatches(r.publisherKey, q) {
		role = "publisher"
	}
	w.Header().Set("X-Ant-Key-Role", role)
	r.mu.Lock()
	live := make(map[string]string, len(r.byCode))
	for code, id := range r.byCode {
		if _, ok := r.sessions[id]; ok {
			live[code] = id
		}
	}
	r.mu.Unlock()
	type regionInfo struct {
		Region    int    `json:"region"`
		Name      string `json:"name,omitempty"`
		Code      string `json:"code"`
		Live      bool   `json:"live"`
		SessionID string `json:"sessionId,omitempty"`
	}
	regions := []regionInfo{}
	for _, entry := range r.regions.list() {
		info := regionInfo{Region: entry.Region, Name: entry.Name, Code: entry.Code}
		if id, ok := live[entry.Code]; ok {
			info.Live = true
			info.SessionID = id
		}
		regions = append(regions, info)
	}
	writeJSON(w, http.StatusOK, map[string]any{"regions": regions})
}
