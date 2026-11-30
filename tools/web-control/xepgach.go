package main

import (
	"net/http"
	"time"
)

const xepGachTimeout = 5 * time.Second

// All fields are protected by relay.mu.
type xepGachSession struct {
	state      string
	reportedAt time.Time
	nextID     int
	command    *xepGachCommand
}

type xepGachCommand struct {
	ID      int  `json:"id"`
	Enabled bool `json:"enabled"`
	expires time.Time
}

func (x *xepGachSession) expireCommand(now time.Time) {
	if x.command != nil && !now.Before(x.command.expires) {
		x.command = nil
	}
}

func (r *relay) viewerXepGach(w http.ResponseWriter, q *http.Request) {
	var requested struct {
		Enabled *bool `json:"enabled"`
	}
	if q.Method == http.MethodPost {
		if !decodeJSON(w, q, &requested) {
			return
		}
		if requested.Enabled == nil {
			http.Error(w, "missing xep gach command", http.StatusBadRequest)
			return
		}
	}

	r.mu.Lock()
	s := r.find(q.PathValue("id"))
	if s == nil || s.xepGach == nil || !tokenMatches(s.controller, q) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	x := s.xepGach
	now := time.Now()
	x.expireCommand(now)
	state := x.state
	if now.Sub(x.reportedAt) >= xepGachTimeout {
		state = "unavailable"
	}
	if requested.Enabled != nil {
		if state == "unavailable" || x.command != nil {
			r.mu.Unlock()
			http.Error(w, "xep gach command unavailable", http.StatusConflict)
			return
		}
		if (state == "on") != *requested.Enabled {
			x.nextID++
			x.command = &xepGachCommand{ID: x.nextID, Enabled: *requested.Enabled, expires: now.Add(xepGachTimeout)}
		}
	}
	pending := x.command != nil
	r.mu.Unlock()
	writeJSON(w, http.StatusOK, map[string]any{"state": state, "pending": pending})
}

func (r *relay) hostXepGach(w http.ResponseWriter, q *http.Request) {
	var report struct {
		State string `json:"state"`
		Ack   int    `json:"ack"`
	}
	if !decodeJSON(w, q, &report) {
		return
	}
	if (report.State != "on" && report.State != "off" && report.State != "unavailable") || report.Ack < 0 {
		http.Error(w, "invalid xep gach state", http.StatusBadRequest)
		return
	}
	r.mu.Lock()
	s := r.find(q.PathValue("id"))
	if s == nil || s.xepGach == nil || !tokenMatches(s.host, q) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	x := s.xepGach
	now := time.Now()
	x.expireCommand(now)
	x.state, x.reportedAt = report.State, now
	if x.command != nil && report.Ack == x.command.ID {
		x.command = nil
	}
	var command any
	if pending := x.command; pending != nil {
		command = map[string]any{"id": pending.ID, "enabled": pending.Enabled,
			"validForMs": pending.expires.Sub(now).Milliseconds()}
	}
	r.mu.Unlock()
	writeJSON(w, http.StatusOK, map[string]any{"command": command})
}
