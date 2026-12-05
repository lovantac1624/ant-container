package main

import (
	"strings"
	"time"
)

// Multi-host model: one shop server may serve several host devices
// (phones/pads running the app) at once. A machine is therefore the
// composite (host, region): region numbers are only unique per device,
// so host "pad2"'s region 1 and host "main"'s region 1 are different
// machines everywhere — codes, key bindings, claims, wipes, boards.
//
// Host identity is an operator-set label in the app ("Mã máy chủ").
// Apps that predate it send nothing and land on the default host, so
// the existing single-device shop keeps working untouched: all of its
// state — region codes, key bindings, journal entries — reads as
// belonging to "main".

// defaultHostID is the host every pre-multi-host app and every piece of
// pre-existing server state belongs to.
const defaultHostID = "main"

// machineID is one machine's composite identity: a region on a host.
type machineID struct {
	Host   string
	Region int
}

// mainMachine is the machineID of a region on the default host; the
// pre-multi-host world was all main.
func mainMachine(region int) machineID {
	return machineID{Host: defaultHostID, Region: region}
}

// normalizeHostID folds a wire-supplied host label to its canonical
// form: trimmed, lowercased, [a-z0-9_-] up to 32 characters. Anything
// empty or invalid becomes the default host — a misconfigured or old
// app must keep working (as "main"), never lose its shop.
func normalizeHostID(raw string) string {
	id := strings.ToLower(strings.TrimSpace(raw))
	if !validHostID(id) {
		return defaultHostID
	}
	return id
}

// validHostID reports whether id is a well-formed host label in
// canonical form (normalizeHostID's output alphabet).
func validHostID(id string) bool {
	if id == "" || len(id) > 32 {
		return false
	}
	for _, c := range id {
		if (c < 'a' || c > 'z') && (c < '0' || c > '9') && c != '-' && c != '_' {
			return false
		}
	}
	return true
}

// hostLink is one host device's slice of the host link: its command
// queues, its last region report and its liveness. Guarded by
// relay.hostMu.
type hostLink struct {
	queue      []int
	closeQueue []int
	wipeQueue  []int
	// wipeCancelQueue carries wipe cancellations to this host: a
	// cleanup wipe whose key was renewed in time must be called off
	// before the app executes it.
	wipeCancelQueue []int
	signal          chan struct{}
	seen            time.Time
	// report is the region set this host last sent with a poll: every
	// region it has, its name, and whether its display is open.
	report map[int]hostRegionState
	// watchSent is the signature of the watch-region set last reported
	// to this host, so its polls only answer early when it changes.
	watchSent string
}

// hostLinkFor returns the host's link state, creating it on first use.
// Caller holds relay.hostMu.
func (r *relay) hostLinkFor(host string) *hostLink {
	if r.hosts == nil {
		r.hosts = make(map[string]*hostLink)
	}
	link, ok := r.hosts[host]
	if !ok {
		link = &hostLink{}
		r.hosts[host] = link
	}
	return link
}

// hostLinkIf returns the host's link state or nil when the host has
// never been seen. Caller holds relay.hostMu.
func (r *relay) hostLinkIf(host string) *hostLink {
	if r.hosts == nil {
		return nil
	}
	return r.hosts[host]
}

// hostOnlineFor reports whether one host polled within the online window.
func (r *relay) hostOnlineFor(host string) bool {
	r.hostMu.Lock()
	defer r.hostMu.Unlock()
	link := r.hostLinkIf(host)
	return link != nil && !link.seen.IsZero() && time.Since(link.seen) < hostOnlineWindow
}

// hostOnline reports whether ANY host is reachable; the shop-level
// surfaces (monitor, overview, shop status) keep this aggregate meaning.
func (r *relay) hostOnline() bool {
	r.hostMu.Lock()
	defer r.hostMu.Unlock()
	for _, link := range r.hosts {
		if !link.seen.IsZero() && time.Since(link.seen) < hostOnlineWindow {
			return true
		}
	}
	return false
}

// hostGoneFor reports whether one host that was polling has gone silent
// past the online window: it was there and disappeared. A host that has
// never polled gates nothing.
func (r *relay) hostGoneFor(host string) bool {
	r.hostMu.Lock()
	defer r.hostMu.Unlock()
	link := r.hostLinkIf(host)
	return link != nil && !link.seen.IsZero() && time.Since(link.seen) >= hostOnlineWindow
}

// hostGone reports whether every host that ever polled has gone silent
// (or none ever did — callers treat "no report" separately where it
// matters). Kept for aggregate checks; per-machine display logic uses
// hostGoneFor on the machine's own host.
func (r *relay) hostGone() bool {
	r.hostMu.Lock()
	defer r.hostMu.Unlock()
	anySeen := false
	for _, link := range r.hosts {
		if link.seen.IsZero() {
			continue
		}
		anySeen = true
		if time.Since(link.seen) < hostOnlineWindow {
			return false
		}
	}
	return anySeen
}

// hostStaleFor reports whether one previously seen host has vanished
// past the stale window. A host that never polled does not gate
// anything: only a host that was there and disappeared marks its
// sessions dead.
func (r *relay) hostStaleFor(host string) bool {
	r.hostMu.Lock()
	defer r.hostMu.Unlock()
	link := r.hostLinkIf(host)
	return link != nil && !link.seen.IsZero() && time.Since(link.seen) > hostStaleWindow
}

// hostStale keeps the pre-multi-host aggregate for callers that do not
// know a session's host: any seen host gone stale. claimable prefers
// the per-host check via the session's own host.
func (r *relay) hostStale() bool {
	r.hostMu.Lock()
	defer r.hostMu.Unlock()
	for _, link := range r.hosts {
		if !link.seen.IsZero() && time.Since(link.seen) > hostStaleWindow {
			return true
		}
	}
	return false
}

// hostIDs returns every host the relay has state for: hosts that have
// polled plus hosts named by the region registry, sorted with the
// default host first. Used by the boards to group machines. A host
// with neither link state nor registry entries is not listed — not
// even the default host — which is what lets the operator delete a
// stale host (a renamed device's old identity) and have it stay gone
// across restarts: deletion removes both kinds of state.
func (r *relay) hostIDs() []string {
	seen := map[string]bool{}
	r.hostMu.Lock()
	for id := range r.hosts {
		seen[id] = true
	}
	r.hostMu.Unlock()
	if r.regions != nil {
		for _, entry := range r.regions.list() {
			seen[entry.machine().Host] = true
		}
	}
	ids := make([]string, 0, len(seen))
	for id := range seen {
		ids = append(ids, id)
	}
	sortHosts(ids)
	return ids
}

// sortHosts orders host labels with the default host first, then
// alphabetically — the order boards and machine lists present.
func sortHosts(ids []string) {
	for i := 1; i < len(ids); i++ {
		for j := i; j > 0 && hostLess(ids[j], ids[j-1]); j-- {
			ids[j], ids[j-1] = ids[j-1], ids[j]
		}
	}
}

func hostLess(a, b string) bool {
	if a == defaultHostID {
		return b != defaultHostID
	}
	if b == defaultHostID {
		return false
	}
	return a < b
}

// machineLess orders machines by host (default first) then region:
// the canonical presentation order everywhere.
func machineLess(a, b machineID) bool {
	if a.Host != b.Host {
		return hostLess(a.Host, b.Host)
	}
	return a.Region < b.Region
}

// sortMachines sorts machines into presentation order.
func sortMachines(machines []machineID) {
	for i := 1; i < len(machines); i++ {
		for j := i; j > 0 && machineLess(machines[j], machines[j-1]); j-- {
			machines[j], machines[j-1] = machines[j-1], machines[j]
		}
	}
}
