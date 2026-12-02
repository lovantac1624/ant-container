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

// The host link lets the web drive the phone's regions: the app keeps a
// long-poll open to the relay, and "open region N" / "close region N"
// commands (from a key holder, or from the operator's admin page) are
// handed to the app, which launches or closes the region through its
// normal UI paths; auto-share then brings a freshly opened region's
// standing session up by itself. The poll body doubles as the host's
// region-state report — every region it has, its name, and whether its
// display is open — which is what the admin page's region board renders.
// The channel stays minimal on purpose: the app never accepts
// connections, and open/close are the only commands.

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

func (r *relay) hostOnline() bool {
	r.hostMu.Lock()
	defer r.hostMu.Unlock()
	return !r.hostSeen.IsZero() && time.Since(r.hostSeen) < hostOnlineWindow
}

// hostStaleWindow is how long the host app — which long-polls
// continuously while it is alive — may stay silent before its standing
// sessions count as corpses: the app is gone (crashed, force-stopped,
// phone off) and its rooms would pair a buyer with a dead peer.
const hostStaleWindow = 3 * time.Minute

// hostGone reports whether a host that was polling has gone silent
// past the online window: it was there and disappeared. The status
// boards use it to stop advertising the dead phone's machines. A
// host that has never polled gates nothing — its standing sessions
// speak for themselves.
func (r *relay) hostGone() bool {
	r.hostMu.Lock()
	defer r.hostMu.Unlock()
	return !r.hostSeen.IsZero() && time.Since(r.hostSeen) >= hostOnlineWindow
}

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

// hostStale reports whether a previously seen host has vanished. A host
// that has never polled (older app version, or the link is not up yet)
// does not gate anything: only a host that was there and disappeared
// marks its sessions dead.
func (r *relay) hostStale() bool {
	r.hostMu.Lock()
	defer r.hostMu.Unlock()
	return !r.hostSeen.IsZero() && time.Since(r.hostSeen) > hostStaleWindow
}

// queueOpenRegion records an open command for the host, deduplicated: the
// app only needs to hear about a closed region once.
func (r *relay) queueOpenRegion(region int) {
	r.hostMu.Lock()
	r.hostCloseQueue = removeRegion(r.hostCloseQueue, region)
	for _, queued := range r.hostQueue {
		if queued == region {
			r.hostMu.Unlock()
			return
		}
	}
	r.hostQueue = append(r.hostQueue, region)
	r.pokeHostLocked()
	r.hostMu.Unlock()
}

// queueCloseRegion records a close command for the host, deduplicated
// the same way.
func (r *relay) queueCloseRegion(region int) {
	r.hostMu.Lock()
	r.hostQueue = removeRegion(r.hostQueue, region)
	for _, queued := range r.hostCloseQueue {
		if queued == region {
			r.hostMu.Unlock()
			return
		}
	}
	r.hostCloseQueue = append(r.hostCloseQueue, region)
	r.pokeHostLocked()
	r.hostMu.Unlock()
}

// queueWipeRegion records a handover-wipe command for the host,
// deduplicated like the open/close queues. A queued open for the
// same region is dropped: opening before the wipe would show the
// previous buyer's game, and any open request that matters is
// remembered in openAfterWipe and re-queued when the wipe lands.
func (r *relay) queueWipeRegion(region int) {
	r.hostMu.Lock()
	r.hostQueue = removeRegion(r.hostQueue, region)
	for _, queued := range r.hostWipeQueue {
		if queued == region {
			r.hostMu.Unlock()
			return
		}
	}
	r.hostWipeQueue = append(r.hostWipeQueue, region)
	r.pokeHostLocked()
	r.hostMu.Unlock()
}

// queueWipeCancel calls off a pending wipe: the region leaves the
// wipe queue if it is still sitting there, and the cancellation is
// delivered with the next poll response so the host drops the
// command from its own persisted queue too.
func (r *relay) queueWipeCancel(region int) {
	r.hostMu.Lock()
	r.hostWipeQueue = removeRegion(r.hostWipeQueue, region)
	for _, queued := range r.hostWipeCancelQueue {
		if queued == region {
			r.hostMu.Unlock()
			return
		}
	}
	r.hostWipeCancelQueue = append(r.hostWipeCancelQueue, region)
	r.pokeHostLocked()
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

// pokeHostLocked wakes a host poll waiting for commands. hostMu is held.
func (r *relay) pokeHostLocked() {
	if r.hostSignal == nil {
		r.hostSignal = make(chan struct{})
	}
	close(r.hostSignal)
	r.hostSignal = make(chan struct{})
}

// hostPoll is the app's long-poll: it marks the host reachable, then waits
// until an open command is queued or the wait elapses (204: poll again).
// Responses also carry the current watch-region set (regions with
// view-only watchers) whenever it changed since the last report, so the
// app knows where to publish preview snapshots.
func (r *relay) hostPoll(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	// The poll body doubles as the host's region-state report. Older
	// apps send an empty object; a missing or malformed report simply
	// leaves the previous one in place.
	var report struct {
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
	if len(report.Regions) > 0 {
		states := make(map[int]hostRegionState, len(report.Regions))
		for _, entry := range report.Regions {
			if entry.ID >= 1 && entry.ID <= 64 {
				states[entry.ID] = hostRegionState{Name: entry.Name, Open: entry.Open}
			}
		}
		r.hostMu.Lock()
		r.hostReport = states
		r.hostMu.Unlock()
	}
	if len(report.Wiped) > 0 {
		var reopen []int
		r.mu.Lock()
		for _, region := range report.Wiped {
			pw, ok := r.pendingWipe[region]
			if !ok {
				continue
			}
			delete(r.pendingWipe, region)
			if r.regions != nil {
				r.regions.setOwner(region, "")
			}
			if r.openAfterWipe[region] {
				delete(r.openAfterWipe, region)
				reopen = append(reopen, region)
			}
			r.recordUsage("wipe_done", map[string]any{"region": region, "forKeyId": pw.keyID})
		}
		r.mu.Unlock()
		for _, region := range reopen {
			r.queueOpenRegion(region)
		}
	}
	deadline := time.Now().Add(hostPollWait)
	for {
		r.mu.Lock()
		watch := r.watchRegionsLocked()
		// Re-queue wipes whose acknowledgement never arrived; the
		// host may have missed the first delivery (app restart, a
		// dropped poll) and the claim gate stays shut until it acks.
		var staleWipes []int
		for region, pw := range r.pendingWipe {
			if time.Since(pw.since) > wipeRequeueAfter {
				staleWipes = append(staleWipes, region)
			}
		}
		r.mu.Unlock()
		for _, region := range staleWipes {
			r.queueWipeRegion(region)
		}
		// The empty set's signature is the zero value, so a fresh relay
		// starts out in sync with "nobody is watching".
		watchSig := ""
		if len(watch) > 0 {
			watchSig = fmt.Sprint(watch)
		}
		r.hostMu.Lock()
		r.hostSeen = time.Now()
		if len(r.hostQueue) > 0 || len(r.hostCloseQueue) > 0 || len(r.hostWipeQueue) > 0 || len(r.hostWipeCancelQueue) > 0 {
			opens := r.hostQueue
			closes := r.hostCloseQueue
			wipes := r.hostWipeQueue
			cancels := r.hostWipeCancelQueue
			r.hostQueue = nil
			r.hostCloseQueue = nil
			r.hostWipeQueue = nil
			r.hostWipeCancelQueue = nil
			r.watchSent = watchSig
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
		if watchSig != r.watchSent {
			r.watchSent = watchSig
			r.hostMu.Unlock()
			writeJSON(w, http.StatusOK, map[string]any{
				"openRegions": []int{}, "closeRegions": []int{}, "watchRegions": watch,
				"wipeRegions": []int{}, "cancelWipeRegions": []int{},
			})
			return
		}
		if r.hostSignal == nil {
			r.hostSignal = make(chan struct{})
		}
		signal := r.hostSignal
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
		Region int `json:"region"`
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
	region := body.Region
	if entry.Floating {
		// A floating key opens a machine it already holds, or — with
		// no region named — a fresh assignment.
		resolved, failStatus, failText := r.resolveFloatingTargetLocked(entry, region, false, time.Now())
		if failStatus != 0 {
			r.mu.Unlock()
			http.Error(w, failText, failStatus)
			return
		}
		region = resolved
	} else if region == 0 || !entry.covers(region) {
		r.mu.Unlock()
		http.Error(w, "region not covered by this key", http.StatusBadRequest)
		return
	}
	if entry.HasWindow && !entry.windowActive(time.Now()) {
		r.mu.Unlock()
		http.Error(w, "key outside window", http.StatusForbidden)
		return
	}
	if _, pending := r.pendingWipe[region]; pending {
		// The machine is being reset for this buyer; remember the
		// open and queue it the moment the wipe is acknowledged.
		if r.openAfterWipe == nil {
			r.openAfterWipe = make(map[int]bool)
		}
		r.openAfterWipe[region] = true
		r.mu.Unlock()
		writeJSON(w, http.StatusAccepted, map[string]any{"state": "preparing", "region": region})
		return
	}
	live := false
	if r.regions != nil {
		if code, ok := r.regions.codeOf(region); ok {
			if liveID, ok := r.byCode[code]; ok {
				live = r.claimable(r.find(liveID))
			}
		}
	}
	r.mu.Unlock()
	if live {
		writeJSON(w, http.StatusOK, map[string]any{"state": "live", "region": region})
		return
	}
	if !r.hostOnline() {
		http.Error(w, "host offline", http.StatusServiceUnavailable)
		return
	}
	r.queueOpenRegion(region)
	r.recordUsage("open", map[string]any{
		"key": formatKey(entry.Key), "keyId": entry.ID, "region": region, "ip": ip,
	})
	writeJSON(w, http.StatusAccepted, map[string]any{"state": "opening", "region": region})
}

// adminRegions is the operator's region board: every region the host app
// has reported, plus every region that has a code or a live session, each
// with its state — live (a claimable standing session), open (the display
// is open on the phone but no session is live) or off — so the admin page
// can show ALL machines, not just the live ones, and drive the open/close
// commands below.
func (r *relay) adminRegions(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
		http.Error(w, "admin key rejected", http.StatusUnauthorized)
		return
	}
	r.hostMu.Lock()
	report := r.hostReport
	online := !r.hostSeen.IsZero() && time.Since(r.hostSeen) < hostOnlineWindow
	gone := !r.hostSeen.IsZero() && time.Since(r.hostSeen) >= hostOnlineWindow
	r.hostMu.Unlock()

	type regionState struct {
		Region int    `json:"region"`
		Name   string `json:"name,omitempty"`
		Code   string `json:"code,omitempty"`
		State  string `json:"state"`
	}
	states := map[int]*regionState{}
	ensure := func(region int) *regionState {
		s, ok := states[region]
		if !ok {
			s = &regionState{Region: region, State: "off"}
			states[region] = s
		}
		return s
	}
	reported := len(report) > 0
	r.mu.Lock()
	if r.regions != nil {
		for _, entry := range r.regions.list() {
			// Once the phone has reported, its region set is the truth:
			// codes are pre-created for a whole range, and regions the
			// phone does not have must not clutter the board as
			// phantom machines. (Before the first report the registry
			// is all the board knows.)
			if reported {
				if _, ok := report[entry.Region]; !ok {
					continue
				}
			}
			s := ensure(entry.Region)
			s.Code = entry.Code
			if entry.Name != "" {
				s.Name = entry.Name
			}
			// Once a polling host has gone silent past the online
			// window the phone is gone, whatever its leftover
			// sessions still claim: the board shows every machine
			// off instead of haunting the operator with stale
			// "live" machines for minutes.
			if !gone {
				if id, ok := r.byCode[entry.Code]; ok && r.claimable(r.find(id)) {
					s.State = "live"
				}
			}
		}
	}
	r.mu.Unlock()
	for region, reported := range report {
		s := ensure(region)
		if reported.Name != "" {
			s.Name = reported.Name
		}
		if !gone && reported.Open && s.State != "live" {
			s.State = "open"
		}
	}
	list := make([]regionState, 0, len(states))
	for _, s := range states {
		list = append(list, *s)
	}
	sort.Slice(list, func(i, j int) bool { return list[i].Region < list[j].Region })
	writeJSON(w, http.StatusOK, map[string]any{"hostOnline": online, "regions": list})
}

func (r *relay) adminRegionOpen(w http.ResponseWriter, q *http.Request) {
	r.adminRegionCommand(w, q, true)
}

func (r *relay) adminRegionClose(w http.ResponseWriter, q *http.Request) {
	r.adminRegionCommand(w, q, false)
}

// adminRegionCommand queues a remote open/close for one region, executed
// by the phone through its host link. Commands that change nothing
// answer with the current state instead of queueing.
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
	r.mu.Lock()
	live := false
	if r.regions != nil {
		if code, ok := r.regions.codeOf(region); ok {
			if id, ok := r.byCode[code]; ok {
				live = r.claimable(r.find(id))
			}
		}
	}
	wipePending := false
	if open {
		if _, pending := r.pendingWipe[region]; pending {
			wipePending = true
			if r.openAfterWipe == nil {
				r.openAfterWipe = make(map[int]bool)
			}
			r.openAfterWipe[region] = true
		}
	}
	r.mu.Unlock()
	if wipePending {
		writeJSON(w, http.StatusAccepted, map[string]any{"state": "preparing", "region": region})
		return
	}
	r.hostMu.Lock()
	reported, hasReport := r.hostReport[region]
	r.hostMu.Unlock()
	displayOpen := live || (hasReport && reported.Open)

	if open {
		if live {
			writeJSON(w, http.StatusOK, map[string]any{"state": "live", "region": region})
			return
		}
		if !r.hostOnline() {
			http.Error(w, "host offline", http.StatusServiceUnavailable)
			return
		}
		r.queueOpenRegion(region)
		r.recordUsage("admin_open", map[string]any{"region": region})
		writeJSON(w, http.StatusAccepted, map[string]any{"state": "opening", "region": region})
		return
	}
	if !displayOpen {
		writeJSON(w, http.StatusOK, map[string]any{"state": "off", "region": region})
		return
	}
	if !r.hostOnline() {
		http.Error(w, "host offline", http.StatusServiceUnavailable)
		return
	}
	r.queueCloseRegion(region)
	r.recordUsage("admin_close", map[string]any{"region": region})
	writeJSON(w, http.StatusAccepted, map[string]any{"state": "closing", "region": region})
}
