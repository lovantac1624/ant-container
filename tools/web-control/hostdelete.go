package main

import (
	"fmt"
	"net/http"
	"strings"
	"time"
)

// Deleting a host: when an operator renames a device's "Mã máy chủ",
// the old identity stays behind on the server — its last report and
// its region codes keep the board listing a phone that will never
// poll again under that name. The delete endpoint removes such a
// stale host entirely: link state, region-code registry entries and
// any leftover sessions for its machines. It is deliberately hard to
// do by accident — the host must be offline and nothing of value may
// still point at its machines — because the removal is permanent: a
// device that later re-uses the name starts over with fresh codes.

// adminDeleteHost serves POST /api/admin/hosts/{host}/delete.
func (r *relay) adminDeleteHost(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
		http.Error(w, "admin key rejected", http.StatusUnauthorized)
		return
	}
	// Strict shape check on the raw label: normalizeHostID would fold
	// garbage onto the default host, and deleting the wrong host from
	// a typo'd URL must never happen.
	host := strings.ToLower(strings.TrimSpace(q.PathValue("host")))
	if !validHostID(host) {
		http.Error(w, "bad host", http.StatusBadRequest)
		return
	}

	// The host must be one the relay actually knows: a link, registry
	// entries, or a key naming one of its machines. Anything else is
	// a plain 404.
	r.hostMu.Lock()
	known := r.hostLinkIf(host) != nil
	r.hostMu.Unlock()
	var registryMachines []machineID
	if r.regions != nil {
		registryMachines = r.regions.hostMachines(host)
		if len(registryMachines) > 0 {
			known = true
		}
	}
	now := time.Now()
	if r.keys != nil {
		for _, entry := range r.keys.list() {
			for _, machine := range keyMachines(entry) {
				if machine.Host == host {
					known = true
				}
			}
		}
	}
	if !known {
		http.NotFound(w, q)
		return
	}

	// A host that is still polling is a live device, not a stale
	// identity: deleting it would fight its next poll, which would
	// simply recreate everything. The operator powers the app down
	// (or renames it) first.
	if r.hostOnlineFor(host) {
		http.Error(w, fmt.Sprintf("Máy chủ %s đang kết nối — hãy tắt app hoặc đổi mã máy chủ trên thiết bị đó, chờ mất kết nối rồi mới xóa.", hostLabel(host)), http.StatusConflict)
		return
	}

	r.mu.Lock()
	// A key that still holds machines on this host keeps them
	// claimable; deleting the host would strand the buyer (their
	// machines would vanish) or orphan the key. Rebind, revoke or
	// delete the key first.
	if r.keys != nil {
		for _, entry := range r.keys.list() {
			if !entry.holdsMachines(now) {
				continue
			}
			for _, machine := range keyMachines(entry) {
				if machine.Host != host {
					continue
				}
				r.mu.Unlock()
				http.Error(w, fmt.Sprintf("Máy %d (máy chủ %s) đang gắn với key %s còn hiệu lực — hãy chuyển key sang máy khác, thu hồi hoặc xóa key đó trước.",
					machine.Region, host, formatKey(entry.Key)), http.StatusConflict)
				return
			}
		}
	}
	// A pending handover wipe means a claim is mid-flight for one of
	// the host's machines; the wipe has to land (or be called off by
	// the key flow) before the machine can cease to exist.
	for machine := range r.pendingWipe {
		if machine.Host == host {
			r.mu.Unlock()
			http.Error(w, fmt.Sprintf("Máy %d (máy chủ %s) đang chờ xóa dữ liệu bàn giao — hãy chờ wipe hoàn tất hoặc xử lý key liên quan trước.",
				machine.Region, host), http.StatusConflict)
			return
		}
	}
	// Live sessions and claims: a claimable standing session, a
	// connected controller or an active watcher on any of the host's
	// machines means a buyer is (or could be) playing right now.
	// Sessions that are none of those are corpses — the host is
	// offline — and are removed with the host.
	var stale []string
	for id, s := range r.sessions {
		if !sessionOnHost(r, s, host) {
			continue
		}
		if r.claimable(s) || s.controller != "" || len(s.watchers) > 0 {
			r.mu.Unlock()
			http.Error(w, fmt.Sprintf("Máy chủ %s đang có phiên khách đang chơi hoặc đang xem — hãy chờ phiên kết thúc rồi mới xóa.", hostLabel(host)), http.StatusConflict)
			return
		}
		stale = append(stale, id)
	}
	for _, id := range stale {
		if s := r.sessions[id]; s != nil {
			r.remove(id, s)
		}
	}
	// Remembered opens for the host's machines die with the host.
	for machine := range r.openAfterWipe {
		if machine.Host == host {
			delete(r.openAfterWipe, machine)
		}
	}
	r.mu.Unlock()

	removed := []regionCode{}
	if r.regions != nil {
		removed = r.regions.removeHost(host)
	}
	r.hostMu.Lock()
	delete(r.hosts, host)
	r.hostMu.Unlock()
	r.recordUsage("host_deleted", map[string]any{
		"host": host, "regions": len(removed),
	})
	writeJSON(w, http.StatusOK, map[string]any{
		"host": host, "removedRegions": len(removed),
	})
}

// sessionOnHost reports whether a session belongs to one of the
// host's machines: by its room code's registry entry when that
// resolves, else by the host label the creating device sent.
// Caller holds relay.mu.
func sessionOnHost(r *relay, s *session, host string) bool {
	if s.code == "" {
		return false
	}
	if r.regions != nil {
		if machine, ok := r.regions.regionOfCode(s.code); ok {
			return machine.Host == host
		}
	}
	return normalizeHostID(s.hostID) == host
}

// hostLabel is how a host reads in operator-facing messages: the
// default host has a friendly name, others go by their label.
func hostLabel(host string) string {
	if host == defaultHostID {
		return "máy chủ chính"
	}
	return host
}
