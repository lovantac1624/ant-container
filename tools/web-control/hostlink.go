package main

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"sort"
	"strconv"
	"time"
)

// The host link lets the web drive the phones' regions: each host app
// keeps a long-poll open to the relay, and "open region N" / "close
// region N" commands (from a key holder, or from the operator's admin
// page) are handed to the host that owns the machine, which launches or
// closes the region through its normal UI paths; auto-share then brings
// a freshly opened region's standing session up by itself. The poll
// body doubles as the host's region-state report — every region it has,
// its name, and whether its display is open — which is what the admin
// page's region board renders. The poll carries the device's host ID
// ("Mã máy chủ" in the app); devices that predate multi-host send none
// and are the default host. Commands queue per host: a poll only ever
// receives its own host's commands. The channel stays minimal on
// purpose: the app never accepts connections, and open/close are the
// only commands.

// hostRegionState is one region as last reported by the host app.
type hostRegionState struct {
	Name string
	Open bool
}

// wipeRequest is one pending handover wipe: the region's game data
// belongs to a previous key, and the host app must reset the region
// before KeyID's buyer may claim it.
type wipeRequest struct {
	keyID string
	since time.Time
}

// wipeRequeueAfter is how long the relay waits for a wipe
// acknowledgement before handing the command to the host again (the
// first delivery may have raced an app restart or a dropped poll).
const wipeRequeueAfter = 3 * time.Minute

// hostPollWait is how long a host poll is held while no command is pending.
// It stays well under tunnel/proxy idle timeouts; tests shrink it.
var hostPollWait = 25 * time.Second

// hostOnlineWindow is how long after its last poll the host still counts
// as reachable: a couple of poll cycles plus reconnect slack.
const hostOnlineWindow = 75 * time.Second

// hostStaleWindow is how long a host app — which long-polls
// continuously while it is alive — may stay silent before its standing
// sessions count as corpses: the app is gone (crashed, force-stopped,
// phone off) and its rooms would pair a buyer with a dead peer.
const hostStaleWindow = 3 * time.Minute

// hostDeadWindow is how long a standing session's own host activity
// (creation or renewal, on the signaling path) may be silent before
// the session counts as a corpse. It is deliberately much longer
// than hostStaleWindow: the host link and the signaling path are
// separate connections, and a stuck long-poll (or a poll still
// pointing at a restarted tunnel's old address) must not block
// buyers while the app demonstrably keeps its sessions renewed.
// The app renews every ~4 minutes, so 10 minutes means at least
// two missed renewals — the app is really gone.
const hostDeadWindow = 10 * time.Minute

// queueOpenRegion records an open command for the machine's host,
// deduplicated: the app only needs to hear about a closed region once.
func (r *relay) queueOpenRegion(machine machineID) {
	r.hostMu.Lock()
	link := r.hostLinkFor(machine.Host)
	link.closeQueue = removeRegion(link.closeQueue, machine.Region)
	for _, queued := range link.queue {
		if queued == machine.Region {
			r.hostMu.Unlock()
			return
		}
	}
	link.queue = append(link.queue, machine.Region)
	r.pokeHostLocked(link)
	r.hostMu.Unlock()
}

// queueCloseRegion records a close command for the machine's host,
// deduplicated the same way.
func (r *relay) queueCloseRegion(machine machineID) {
	r.hostMu.Lock()
	link := r.hostLinkFor(machine.Host)
	link.queue = removeRegion(link.queue, machine.Region)
	for _, queued := range link.closeQueue {
		if queued == machine.Region {
			r.hostMu.Unlock()
			return
		}
	}
	link.closeQueue = append(link.closeQueue, machine.Region)
	r.pokeHostLocked(link)
	r.hostMu.Unlock()
}

// queueWipeRegion records a handover-wipe command for the machine's
// host, deduplicated like the open/close queues. A queued open for the
// same region is dropped: opening before the wipe would show the
// previous buyer's game, and any open request that matters is
// remembered in openAfterWipe and re-queued when the wipe lands.
func (r *relay) queueWipeRegion(machine machineID) {
	r.hostMu.Lock()
	link := r.hostLinkFor(machine.Host)
	link.queue = removeRegion(link.queue, machine.Region)
	for _, queued := range link.wipeQueue {
		if queued == machine.Region {
			r.hostMu.Unlock()
			return
		}
	}
	link.wipeQueue = append(link.wipeQueue, machine.Region)
	r.pokeHostLocked(link)
	r.hostMu.Unlock()
}

// queueWipeCancel calls off a pending wipe: the region leaves the
// wipe queue if it is still sitting there, and the cancellation is
// delivered with the host's next poll response so the host drops the
// command from its own persisted queue too.
func (r *relay) queueWipeCancel(machine machineID) {
	r.hostMu.Lock()
	link := r.hostLinkFor(machine.Host)
	link.wipeQueue = removeRegion(link.wipeQueue, machine.Region)
	for _, queued := range link.wipeCancelQueue {
		if queued == machine.Region {
			r.hostMu.Unlock()
			return
		}
	}
	link.wipeCancelQueue = append(link.wipeCancelQueue, machine.Region)
	r.pokeHostLocked(link)
	r.hostMu.Unlock()
}

func removeRegion(queue []int, region int) []int {
	kept := queue[:0]
	for _, queued := range queue {
		if queued != region {
			kept = append(kept, queued)
		}
	}
	return kept
}

// pokeHostLocked wakes a host's poll waiting for commands. hostMu is held.
func (r *relay) pokeHostLocked(link *hostLink) {
	if link.signal == nil {
		link.signal = make(chan struct{})
	}
	close(link.signal)
	link.signal = make(chan struct{})
}

// hostPoll is one host app's long-poll: it marks that host reachable,
// then waits until a command for THAT host is queued or the wait
// elapses (204: poll again). Responses also carry the host's current
// watch-region set (its regions with view-only watchers) whenever it
// changed since the last report, so the app knows where to publish
// preview snapshots. Region numbers in both directions are the host's
// own — namespacing happens entirely on the relay side.
func (r *relay) hostPoll(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	// The poll body doubles as the host's region-state report. Older
	// apps send an empty object; a missing or malformed report simply
	// leaves the previous one in place.
	var report struct {
		// HostID is the device's "Mã máy chủ"; absent (older apps) it
		// is the default host.
		HostID  string `json:"hostId"`
		Regions []struct {
			ID   int    `json:"id"`
			Name string `json:"name"`
			Open bool   `json:"open"`
		} `json:"regions"`
		// Wiped lists regions whose handover wipe this host has
		// completed since its last poll.
		Wiped []int `json:"wipedRegions"`
	}
	if q.Body != nil {
		_ = json.NewDecoder(io.LimitReader(q.Body, 64<<10)).Decode(&report)
	}
	host := normalizeHostID(report.HostID)
	if len(report.Regions) > 0 {
		states := make(map[int]hostRegionState, len(report.Regions))
		for _, entry := range report.Regions {
			if entry.ID >= 1 && entry.ID <= 64 {
				states[entry.ID] = hostRegionState{Name: entry.Name, Open: entry.Open}
			}
		}
		r.hostMu.Lock()
		r.hostLinkFor(host).report = states
		r.hostMu.Unlock()
	}
	if len(report.Wiped) > 0 {
		var reopen []machineID
		r.mu.Lock()
		for _, region := range report.Wiped {
			machine := machineID{Host: host, Region: region}
			pw, ok := r.pendingWipe[machine]
			if !ok {
				continue
			}
			delete(r.pendingWipe, machine)
			if r.regions != nil {
				r.regions.setOwner(machine, "")
			}
			if r.openAfterWipe[machine] {
				delete(r.openAfterWipe, machine)
				reopen = append(reopen, machine)
			}
			r.recordUsage("wipe_done", map[string]any{
				"host": host, "region": region, "forKeyId": pw.keyID,
			})
		}
		r.mu.Unlock()
		for _, machine := range reopen {
			r.queueOpenRegion(machine)
		}
	}
	deadline := time.Now().Add(hostPollWait)
	for {
		r.mu.Lock()
		watch := r.watchRegionsLocked(host)
		// Re-queue this host's wipes whose acknowledgement never
		// arrived; the host may have missed the first delivery (app
		// restart, a dropped poll) and the claim gate stays shut
		// until it acks.
		var staleWipes []machineID
		for machine, pw := range r.pendingWipe {
			if machine.Host == host && time.Since(pw.since) > wipeRequeueAfter {
				staleWipes = append(staleWipes, machine)
			}
		}
		r.mu.Unlock()
		for _, machine := range staleWipes {
			r.queueWipeRegion(machine)
		}
		// The empty set's signature is the zero value, so a fresh relay
		// starts out in sync with "nobody is watching".
		watchSig := ""
		if len(watch) > 0 {
			watchSig = fmt.Sprint(watch)
		}
		r.hostMu.Lock()
		link := r.hostLinkFor(host)
		link.seen = time.Now()
		if len(link.queue) > 0 || len(link.closeQueue) > 0 || len(link.wipeQueue) > 0 || len(link.wipeCancelQueue) > 0 {
			opens := link.queue
			closes := link.closeQueue
			wipes := link.wipeQueue
			cancels := link.wipeCancelQueue
			link.queue = nil
			link.closeQueue = nil
			link.wipeQueue = nil
			link.wipeCancelQueue = nil
			link.watchSent = watchSig
			r.hostMu.Unlock()
			if opens == nil {
				opens = []int{}
			}
			if closes == nil {
				closes = []int{}
			}
			if wipes == nil {
				wipes = []int{}
			}
			if cancels == nil {
				cancels = []int{}
			}
			writeJSON(w, http.StatusOK, map[string]any{
				"openRegions": opens, "closeRegions": closes, "watchRegions": watch,
				"wipeRegions": wipes, "cancelWipeRegions": cancels,
			})
			return
		}
		if watchSig != link.watchSent {
			link.watchSent = watchSig
			r.hostMu.Unlock()
			writeJSON(w, http.StatusOK, map[string]any{
				"openRegions": []int{}, "closeRegions": []int{}, "watchRegions": watch,
				"wipeRegions": []int{}, "cancelWipeRegions": []int{},
			})
			return
		}
		if link.signal == nil {
			link.signal = make(chan struct{})
		}
		signal := link.signal
		r.hostMu.Unlock()
		remaining := time.Until(deadline)
		if remaining <= 0 {
			w.WriteHeader(http.StatusNoContent)
			return
		}
		timer := time.NewTimer(remaining)
		select {
		case <-signal:
			timer.Stop()
		case <-timer.C:
			w.WriteHeader(http.StatusNoContent)
			return
		case <-q.Context().Done():
			timer.Stop()
			return
		}
	}
}

// openByKey is the buyer's "open this machine" button: a live key covering
// the region queues an open command for the phone. A region that is already
// live answers 200 instead, and with no host listening the buyer is told
// the phone is unreachable (503) rather than left waiting on nothing.
func (r *relay) openByKey(w http.ResponseWriter, q *http.Request) {
	var body struct {
		Region int    `json:"region"`
		Host   string `json:"host"`
	}
	if !decodeJSON(w, q, &body) {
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
	var machine machineID
	if entry.Floating {
		// A floating key opens a machine it already holds, or — with
		// no region named — a fresh assignment.
		resolved, failStatus, failText := r.resolveFloatingTargetLocked(entry, body.Host, body.Region, false, time.Now())
		if failStatus != 0 {
			r.mu.Unlock()
			http.Error(w, failText, failStatus)
			return
		}
		machine = resolved
	} else {
		resolved, ok := resolveCoveredMachine(entry.machineList(), body.Host, body.Region)
		if !ok {
			r.mu.Unlock()
			http.Error(w, "region not covered by this key", http.StatusBadRequest)
			return
		}
		machine = resolved
	}
	if _, pending := r.pendingWipe[machine]; pending {
		// The machine is being reset for this buyer; remember the
		// open and queue it the moment the wipe is acknowledged.
		if r.openAfterWipe == nil {
			r.openAfterWipe = make(map[machineID]bool)
		}
		r.openAfterWipe[machine] = true
		r.mu.Unlock()
		writeJSON(w, http.StatusAccepted, map[string]any{
			"state": "preparing", "region": machine.Region, "host": machine.Host,
		})
		return
	}
	live := false
	if r.regions != nil {
		if code, ok := r.regions.codeOf(machine); ok {
			if liveID, ok := r.byCode[code]; ok {
				live = r.claimable(r.find(liveID))
			}
		}
	}
	r.mu.Unlock()
	if live {
		writeJSON(w, http.StatusOK, map[string]any{
			"state": "live", "region": machine.Region, "host": machine.Host,
		})
		return
	}
	if !r.hostOnlineFor(machine.Host) {
		http.Error(w, "host offline", http.StatusServiceUnavailable)
		return
	}
	r.queueOpenRegion(machine)
	r.recordUsage("open", map[string]any{
		"key": formatKey(entry.Key), "keyId": entry.ID,
		"host": machine.Host, "region": machine.Region, "ip": ip,
	})
	writeJSON(w, http.StatusAccepted, map[string]any{
		"state": "opening", "region": machine.Region, "host": machine.Host,
	})
}

// adminRegions is the operator's region board: every machine on every
// host — grouped by host in the response's hosts list, and also as one
// flat list with a host field per entry — each with its state: live (a
// claimable standing session), open (the display is open on the phone
// but no session is live) or off. Per-host liveness follows that host's
// own poll: one dead phone marks only its own machines off.
func (r *relay) adminRegions(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
		http.Error(w, "admin key rejected", http.StatusUnauthorized)
		return
	}
	type hostInfo struct {
		ID     string `json:"id"`
		Online bool   `json:"online"`
	}
	hosts := []hostInfo{}
	reports := map[string]map[int]hostRegionState{}
	anyOnline := false
	for _, host := range r.hostIDs() {
		online := r.hostOnlineFor(host)
		if online {
			anyOnline = true
		}
		hosts = append(hosts, hostInfo{ID: host, Online: online})
		r.hostMu.Lock()
		if link := r.hostLinkIf(host); link != nil {
			reports[host] = link.report
		}
		r.hostMu.Unlock()
	}

	type regionState struct {
		Host   string `json:"host"`
		Region int    `json:"region"`
		Name   string `json:"name,omitempty"`
		Code   string `json:"code,omitempty"`
		State  string `json:"state"`
	}
	states := map[machineID]*regionState{}
	ensure := func(machine machineID) *regionState {
		s, ok := states[machine]
		if !ok {
			s = &regionState{Host: machine.Host, Region: machine.Region, State: "off"}
			states[machine] = s
		}
		return s
	}
	r.mu.Lock()
	if r.regions != nil {
		for _, entry := range r.regions.list() {
			machine := entry.machine()
			// Once a host has reported, its region set is the truth:
			// codes are pre-created for a whole range, and regions
			// the phone does not have must not clutter the board as
			// phantom machines. (Before a host's first report the
			// registry is all the board knows about it.)
			if report, ok := reports[machine.Host]; ok && len(report) > 0 {
				if _, ok := report[machine.Region]; !ok {
					continue
				}
			}
			s := ensure(machine)
			s.Code = entry.Code
			if entry.Name != "" {
				s.Name = entry.Name
			}
			// Once a polling host has gone silent past the online
			// window the phone is gone, whatever its leftover
			// sessions still claim: the board shows that phone's
			// machines off instead of haunting the operator with
			// stale "live" machines for minutes.
			if !r.hostGoneFor(machine.Host) {
				if id, ok := r.byCode[entry.Code]; ok && r.claimable(r.find(id)) {
					s.State = "live"
				}
			}
		}
	}
	r.mu.Unlock()
	for host, report := range reports {
		gone := r.hostGoneFor(host)
		for region, reported := range report {
			s := ensure(machineID{Host: host, Region: region})
			if reported.Name != "" {
				s.Name = reported.Name
			}
			if !gone && reported.Open && s.State != "live" {
				s.State = "open"
			}
		}
	}
	list := make([]regionState, 0, len(states))
	for _, s := range states {
		list = append(list, *s)
	}
	sort.Slice(list, func(i, j int) bool {
		return machineLess(
			machineID{Host: list[i].Host, Region: list[i].Region},
			machineID{Host: list[j].Host, Region: list[j].Region})
	})
	writeJSON(w, http.StatusOK, map[string]any{
		"hostOnline": anyOnline, "hosts": hosts, "regions": list,
	})
}

func (r *relay) adminRegionOpen(w http.ResponseWriter, q *http.Request) {
	r.adminRegionCommand(w, q, true)
}

func (r *relay) adminRegionClose(w http.ResponseWriter, q *http.Request) {
	r.adminRegionCommand(w, q, false)
}

// adminRegionCommand queues a remote open/close for one machine,
// executed by its host phone through its host link. The host is the
// ?host= query parameter (default host when omitted). Commands that
// change nothing answer with the current state instead of queueing.
func (r *relay) adminRegionCommand(w http.ResponseWriter, q *http.Request, open bool) {
	if !r.adminAuthorized(q) {
		http.Error(w, "admin key rejected", http.StatusUnauthorized)
		return
	}
	region, err := strconv.Atoi(q.PathValue("region"))
	if err != nil || region < 1 || region > 64 {
		http.Error(w, "bad region", http.StatusBadRequest)
		return
	}
	machine := machineID{Host: normalizeHostID(q.URL.Query().Get("host")), Region: region}
	r.mu.Lock()
	live := false
	if r.regions != nil {
		if code, ok := r.regions.codeOf(machine); ok {
			if id, ok := r.byCode[code]; ok {
				live = r.claimable(r.find(id))
			}
		}
	}
	wipePending := false
	if open {
		if _, pending := r.pendingWipe[machine]; pending {
			wipePending = true
			if r.openAfterWipe == nil {
				r.openAfterWipe = make(map[machineID]bool)
			}
			r.openAfterWipe[machine] = true
		}
	}
	r.mu.Unlock()
	if wipePending {
		writeJSON(w, http.StatusAccepted, map[string]any{
			"state": "preparing", "region": region, "host": machine.Host,
		})
		return
	}
	r.hostMu.Lock()
	var reported hostRegionState
	hasReport := false
	if link := r.hostLinkIf(machine.Host); link != nil {
		reported, hasReport = link.report[region]
	}
	r.hostMu.Unlock()
	displayOpen := live || (hasReport && reported.Open)

	if open {
		if live {
			writeJSON(w, http.StatusOK, map[string]any{
				"state": "live", "region": region, "host": machine.Host,
			})
			return
		}
		if !r.hostOnlineFor(machine.Host) {
			http.Error(w, "host offline", http.StatusServiceUnavailable)
			return
		}
		r.queueOpenRegion(machine)
		r.recordUsage("admin_open", map[string]any{"host": machine.Host, "region": region})
		writeJSON(w, http.StatusAccepted, map[string]any{
			"state": "opening", "region": region, "host": machine.Host,
		})
		return
	}
	if !displayOpen {
		writeJSON(w, http.StatusOK, map[string]any{
			"state": "off", "region": region, "host": machine.Host,
		})
		return
	}
	if !r.hostOnlineFor(machine.Host) {
		http.Error(w, "host offline", http.StatusServiceUnavailable)
		return
	}
	r.queueCloseRegion(machine)
	r.recordUsage("admin_close", map[string]any{"host": machine.Host, "region": region})
	writeJSON(w, http.StatusAccepted, map[string]any{
		"state": "closing", "region": region, "host": machine.Host,
	})
}
