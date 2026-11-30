package main

import (
	"fmt"
	"net/http"
	"time"
)

// The host link lets a buyer open a region that is switched off: the phone
// app keeps a long-poll open to the relay, and an "open region" command
// from a key holder is handed to the app, which launches the region; the
// usual auto-share then brings its standing session up. The channel is
// one-way and minimal on purpose — the app never accepts connections, and
// the only command is "open region N".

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
	for _, queued := range r.hostQueue {
		if queued == region {
			r.hostMu.Unlock()
			return
		}
	}
	r.hostQueue = append(r.hostQueue, region)
	if r.hostSignal == nil {
		r.hostSignal = make(chan struct{})
	}
	close(r.hostSignal)
	r.hostSignal = make(chan struct{})
	r.hostMu.Unlock()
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
	deadline := time.Now().Add(hostPollWait)
	for {
		r.mu.Lock()
		watch := r.watchRegionsLocked()
		r.mu.Unlock()
		// The empty set's signature is the zero value, so a fresh relay
		// starts out in sync with "nobody is watching".
		watchSig := ""
		if len(watch) > 0 {
			watchSig = fmt.Sprint(watch)
		}
		r.hostMu.Lock()
		r.hostSeen = time.Now()
		if len(r.hostQueue) > 0 {
			regions := r.hostQueue
			r.hostQueue = nil
			r.watchSent = watchSig
			r.hostMu.Unlock()
			writeJSON(w, http.StatusOK, map[string]any{
				"openRegions": regions, "watchRegions": watch,
			})
			return
		}
		if watchSig != r.watchSent {
			r.watchSent = watchSig
			r.hostMu.Unlock()
			writeJSON(w, http.StatusOK, map[string]any{
				"openRegions": []int{}, "watchRegions": watch,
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
	if body.Region == 0 || !entry.covers(body.Region) {
		r.mu.Unlock()
		http.Error(w, "region not covered by this key", http.StatusBadRequest)
		return
	}
	if entry.HasWindow && !entry.windowActive(time.Now()) {
		r.mu.Unlock()
		http.Error(w, "key outside window", http.StatusForbidden)
		return
	}
	live := false
	if r.regions != nil {
		if code, ok := r.regions.codeOf(body.Region); ok {
			if liveID, ok := r.byCode[code]; ok {
				live = r.claimable(r.find(liveID))
			}
		}
	}
	r.mu.Unlock()
	if live {
		writeJSON(w, http.StatusOK, map[string]any{"state": "live", "region": body.Region})
		return
	}
	if !r.hostOnline() {
		http.Error(w, "host offline", http.StatusServiceUnavailable)
		return
	}
	r.queueOpenRegion(body.Region)
	r.recordUsage("open", map[string]any{
		"key": formatKey(entry.Key), "keyId": entry.ID, "region": body.Region, "ip": ip,
	})
	writeJSON(w, http.StatusAccepted, map[string]any{"state": "opening", "region": body.Region})
}
