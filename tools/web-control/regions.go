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

// regionRegistry assigns each machine (host + region) a stable
// standing-room code. The server owns the codes (persisted next to the
// executable), so the launcher can print every machine's code and direct
// link at startup, and the app simply asks for its machine's code
// instead of inventing one. Codes are random tokens from one registry,
// so they stay globally unique across hosts: a code always resolves to
// exactly one machine.
type regionRegistry struct {
	mu        sync.Mutex
	path      string
	byMachine map[machineID]*regionCode
}

type regionCode struct {
	// Host is the machine's host device ID. Files written before
	// multi-host have no host field; those entries belong to the
	// default host ("main") — see loadRegionRegistry.
	Host   string `json:"host,omitempty"`
	Region int    `json:"region"`
	Name   string `json:"name,omitempty"`
	Code   string `json:"code"`
	// Owner is the customer key ID whose buyer last claimed this
	// machine ("" when nobody has, "operator" after a room-code
	// claim). It drives the handover wipe: a different key claiming
	// the machine must find the previous buyer's game data gone.
	Owner string `json:"owner,omitempty"`
}

// machine is the entry's composite identity, with the host defaulted.
func (e regionCode) machine() machineID {
	return machineID{Host: normalizeHostID(e.Host), Region: e.Region}
}

func loadRegionRegistry(path string) *regionRegistry {
	registry := &regionRegistry{path: path, byMachine: make(map[machineID]*regionCode)}
	raw := readStoreBytes(path)
	if raw == nil {
		return registry
	}
	var stored struct {
		Regions []regionCode `json:"regions"`
	}
	if !unmarshalStore(path, raw, &stored) {
		log.Printf("Region codes: ignoring corrupt %s", path)
		return registry
	}
	for i := range stored.Regions {
		entry := stored.Regions[i]
		if entry.Region >= 1 && entry.Region <= 64 && validRoomCode(entry.Code) {
			// Pre-multi-host files carry no host: the machine is on
			// the default host (machine() defaults it). The stored
			// field stays empty for main so a re-save keeps those
			// entries byte-identical to the legacy format.
			registry.byMachine[entry.machine()] = &entry
		}
	}
	return registry
}

func (g *regionRegistry) saveLocked() {
	regions := make([]regionCode, 0, len(g.byMachine))
	for _, entry := range g.byMachine {
		regions = append(regions, *entry)
	}
	sort.Slice(regions, func(i, j int) bool {
		return machineLess(regions[i].machine(), regions[j].machine())
	})
	raw, err := json.MarshalIndent(map[string]any{"regions": regions}, "", "  ")
	if err != nil {
		return
	}
	if err := writeFileSync(g.path, raw, 0o600); err != nil {
		log.Printf("Region codes: cannot save %s: %v", g.path, err)
	}
}

// hostMachines lists the machines of one host that have registry
// entries, in presentation order.
func (g *regionRegistry) hostMachines(host string) []machineID {
	g.mu.Lock()
	defer g.mu.Unlock()
	machines := []machineID{}
	for machine := range g.byMachine {
		if machine.Host == host {
			machines = append(machines, machine)
		}
	}
	sortMachines(machines)
	return machines
}

// removeHost deletes every registry entry belonging to host and
// persists, returning the removed entries. Other hosts' entries are
// untouched — and stay in their stored shape (a default-host entry
// keeps its elided host field), so the file only loses the removed
// host's lines.
func (g *regionRegistry) removeHost(host string) []regionCode {
	g.mu.Lock()
	defer g.mu.Unlock()
	removed := []regionCode{}
	for machine, entry := range g.byMachine {
		if machine.Host == host {
			removed = append(removed, *entry)
			delete(g.byMachine, machine)
		}
	}
	if len(removed) > 0 {
		sort.Slice(removed, func(i, j int) bool {
			return machineLess(removed[i].machine(), removed[j].machine())
		})
		g.saveLocked()
	}
	return removed
}

// codeFor returns the machine's stable code, generating and persisting
// one on first use. A non-empty name refreshes the stored display name.
func (g *regionRegistry) codeFor(machine machineID, name string) (string, error) {
	g.mu.Lock()
	defer g.mu.Unlock()
	if entry, ok := g.byMachine[machine]; ok {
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
	storedHost := machine.Host
	if storedHost == defaultHostID {
		storedHost = "" // main is the file format's implicit host
	}
	g.byMachine[machine] = &regionCode{Host: storedHost, Region: machine.Region, Name: name, Code: code}
	g.saveLocked()
	return code, nil
}

// ownerOf returns the key ID recorded as the machine's data owner
// ("" when the machine has no entry or no recorded owner).
func (g *regionRegistry) ownerOf(machine machineID) string {
	g.mu.Lock()
	defer g.mu.Unlock()
	if entry, ok := g.byMachine[machine]; ok {
		return entry.Owner
	}
	return ""
}

// setOwner records the machine's data owner, persisting on change.
// Machines without a registry entry are skipped: ownership only
// matters once a machine has a code, and codes precede any claim.
func (g *regionRegistry) setOwner(machine machineID, owner string) {
	g.mu.Lock()
	defer g.mu.Unlock()
	entry, ok := g.byMachine[machine]
	if !ok || entry.Owner == owner {
		return
	}
	entry.Owner = owner
	g.saveLocked()
}

// regionOfCode resolves a standing-room code back to its machine.
func (g *regionRegistry) regionOfCode(code string) (machineID, bool) {
	g.mu.Lock()
	defer g.mu.Unlock()
	for _, entry := range g.byMachine {
		if subtle.ConstantTimeCompare([]byte(entry.Code), []byte(code)) == 1 {
			return entry.machine(), true
		}
	}
	return machineID{}, false
}

// codeOf returns the machine's code without creating one.
func (g *regionRegistry) codeOf(machine machineID) (string, bool) {
	g.mu.Lock()
	defer g.mu.Unlock()
	entry, ok := g.byMachine[machine]
	if !ok {
		return "", false
	}
	return entry.Code, true
}

// nameOf returns the machine's display name as last reported by the app
// ("" when the machine never reported one).
func (g *regionRegistry) nameOf(machine machineID) string {
	g.mu.Lock()
	defer g.mu.Unlock()
	if entry, ok := g.byMachine[machine]; ok {
		return entry.Name
	}
	return ""
}

// knownCode reports whether code belongs to some machine in the registry,
// regardless of whether that machine is currently live.
func (g *regionRegistry) knownCode(code string) bool {
	g.mu.Lock()
	defer g.mu.Unlock()
	for _, entry := range g.byMachine {
		if subtle.ConstantTimeCompare([]byte(entry.Code), []byte(code)) == 1 {
			return true
		}
	}
	return false
}

func (g *regionRegistry) list() []regionCode {
	g.mu.Lock()
	defer g.mu.Unlock()
	regions := make([]regionCode, 0, len(g.byMachine))
	for _, entry := range g.byMachine {
		regions = append(regions, *entry)
	}
	sort.Slice(regions, func(i, j int) bool {
		return machineLess(regions[i].machine(), regions[j].machine())
	})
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

// assignRegionCode lets the app (publisher key) fetch its machine's
// stable standing-room code from the server. The host field names the
// device asking; apps that predate multi-host omit it and get the
// default host's machine, exactly as before.
func (r *relay) assignRegionCode(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	var body struct {
		Region int    `json:"region"`
		Name   string `json:"name"`
		Host   string `json:"host"`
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
	machine := machineID{Host: normalizeHostID(body.Host), Region: body.Region}
	code, err := r.regions.codeFor(machine, name)
	if err != nil {
		http.Error(w, "cannot generate a code", http.StatusInternalServerError)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"region": body.Region, "host": machine.Host, "code": code})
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
		Host      string `json:"host"`
		Region    int    `json:"region"`
		Name      string `json:"name,omitempty"`
		Code      string `json:"code"`
		Live      bool   `json:"live"`
		SessionID string `json:"sessionId,omitempty"`
	}
	regions := []regionInfo{}
	for _, entry := range r.regions.list() {
		info := regionInfo{Host: entry.machine().Host, Region: entry.Region, Name: entry.Name, Code: entry.Code}
		if id, ok := live[entry.Code]; ok {
			info.Live = true
			info.SessionID = id
		}
		regions = append(regions, info)
	}
	writeJSON(w, http.StatusOK, map[string]any{"regions": regions})
}
