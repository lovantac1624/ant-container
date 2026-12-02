package main

import (
	"io"
	"net/http"
	"sort"
	"strings"
	"time"
)

// View-only watching ("peek"): a key holder can look at a machine's
// screen without taking its controller slot — checking whether troops
// finished or resources filled up should not need a full control
// session. The host app publishes a snapshot every few seconds for
// regions with watchers (it learns about them through the host poll),
// and watchers poll the latest snapshot. Watch tokens authorize ONLY
// the snapshot read: every input path still requires the controller
// token, so a watcher can never touch the game.

const maxPreviewBytes = 512 * 1024

// claimWatch registers a view-only watcher on a region's live session.
func (r *relay) claimWatch(w http.ResponseWriter, q *http.Request) {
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
	// A floating key covers the machines it currently holds (its
	// Assigned set), a bound key its region list — keyRegions is
	// the union, so shop-bought floating keys can peek at their
	// own busy machines like bound keys always could.
	covered := keyRegions(entry)
	target := body.Region
	if target == 0 && len(covered) == 1 {
		target = covered[0]
	}
	found := false
	for _, region := range covered {
		if region == target {
			found = true
			break
		}
	}
	if target == 0 || !found {
		r.mu.Unlock()
		http.Error(w, "region not covered by this key", http.StatusBadRequest)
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
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	token, err := newToken(32)
	if err != nil {
		r.mu.Unlock()
		http.Error(w, "unable to create watch token", http.StatusInternalServerError)
		return
	}
	if s.watchers == nil || len(s.watchers) >= 16 {
		// Bound the set: the oldest watchers simply stop resolving and
		// their pages ask for a fresh watch claim.
		s.watchers = make(map[string]bool)
	}
	s.watchers[token] = true
	r.mu.Unlock()
	r.pokeHost()
	writeJSON(w, http.StatusOK, map[string]any{
		"id": id, "region": target, "watchToken": token,
	})
}

// publishPreview stores the host's latest snapshot for a session.
func (r *relay) publishPreview(w http.ResponseWriter, q *http.Request) {
	id := q.PathValue("id")
	r.mu.Lock()
	s := r.find(id)
	if s == nil || !tokenMatches(s.host, q) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	r.mu.Unlock()
	body, err := io.ReadAll(http.MaxBytesReader(w, q.Body, maxPreviewBytes))
	if err != nil || len(body) == 0 {
		http.Error(w, "invalid preview", http.StatusBadRequest)
		return
	}
	r.mu.Lock()
	if current := r.find(id); current == s {
		s.preview = body
		s.previewAt = time.Now()
	}
	r.mu.Unlock()
	w.WriteHeader(http.StatusNoContent)
}

// servePreview returns the latest snapshot to a watcher token holder.
func (r *relay) servePreview(w http.ResponseWriter, q *http.Request) {
	id := q.PathValue("id")
	token, _ := strings.CutPrefix(q.Header.Get("Authorization"), "Bearer ")
	r.mu.Lock()
	s := r.find(id)
	if s == nil || token == "" || !s.watchers[token] {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	preview := s.preview
	r.mu.Unlock()
	if len(preview) == 0 {
		w.WriteHeader(http.StatusNoContent)
		return
	}
	w.Header().Set("Content-Type", "image/jpeg")
	_, _ = w.Write(preview)
}

// leaveWatch releases a watch token (the page is closing the peek view).
func (r *relay) leaveWatch(w http.ResponseWriter, q *http.Request) {
	id := q.PathValue("id")
	token, _ := strings.CutPrefix(q.Header.Get("Authorization"), "Bearer ")
	r.mu.Lock()
	if s := r.find(id); s != nil && token != "" {
		delete(s.watchers, token)
	}
	r.mu.Unlock()
	r.pokeHost()
	w.WriteHeader(http.StatusNoContent)
}

// watchRegionsLocked lists the regions whose live sessions currently
// have watchers, so the host poll can tell the app where to publish
// snapshots. Caller holds r.mu.
func (r *relay) watchRegionsLocked() []int {
	if r.regions == nil {
		return nil
	}
	out := []int{}
	for _, rc := range r.regions.list() {
		id, ok := r.byCode[rc.Code]
		if !ok {
			continue
		}
		if s := r.find(id); s != nil && len(s.watchers) > 0 {
			out = append(out, rc.Region)
		}
	}
	sort.Ints(out)
	return out
}

// pokeHost wakes a pending host poll so watch changes reach the app
// promptly instead of at the next poll cycle.
func (r *relay) pokeHost() {
	r.hostMu.Lock()
	r.pokeHostLocked()
	r.hostMu.Unlock()
}
