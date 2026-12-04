package main

import (
	"net/http"
	"time"
)

const autoMateTimeout = 5 * time.Second

// Sanity caps for the buyer-supplied run configuration and the macro
// schema the host reports: anything beyond them is dropped entry by
// entry instead of failing the whole toggle.
const (
	autoMateMaxVariables  = 64
	autoMateMaxSchemaVars = 128
	autoMateMaxNameLen    = 128
	autoMateMaxValueLen   = 2048
	autoMateMaxOptions    = 64
	autoMateMaxOptionLen  = 256
)

// autoMateVariable is one variable definition of the assigned macro, as
// reported by the host and shown on the buyer's configuration form.
type autoMateVariable struct {
	Name         string   `json:"name"`
	Type         string   `json:"type"`
	InitialValue string   `json:"initialValue"`
	Options      []string `json:"options,omitempty"`
	Group        string   `json:"group,omitempty"`
}

// sanitizeAutoMateVariables caps a buyer-supplied runtime-variable map:
// at most autoMateMaxVariables entries, names and values length-capped;
// invalid entries are dropped, never fatal.
func sanitizeAutoMateVariables(in map[string]string) map[string]string {
	if len(in) == 0 {
		return nil
	}
	out := make(map[string]string, len(in))
	for name, value := range in {
		if len(out) >= autoMateMaxVariables {
			break
		}
		if name == "" || len(name) > autoMateMaxNameLen || len(value) > autoMateMaxValueLen {
			continue
		}
		out[name] = value
	}
	if len(out) == 0 {
		return nil
	}
	return out
}

// sanitizeAutoMateSchema caps the host-reported variable definitions the
// same way: malformed entries are dropped, the list is truncated.
func sanitizeAutoMateSchema(in []autoMateVariable) []autoMateVariable {
	if len(in) == 0 {
		return nil
	}
	out := make([]autoMateVariable, 0, len(in))
	for _, v := range in {
		if len(out) >= autoMateMaxSchemaVars {
			break
		}
		if v.Name == "" || len(v.Name) > autoMateMaxNameLen || v.Type == "" {
			continue
		}
		if len(v.InitialValue) > autoMateMaxValueLen {
			v.InitialValue = v.InitialValue[:autoMateMaxValueLen]
		}
		if len(v.Group) > autoMateMaxNameLen {
			v.Group = v.Group[:autoMateMaxNameLen]
		}
		if len(v.Options) > autoMateMaxOptions {
			v.Options = v.Options[:autoMateMaxOptions]
		}
		for i, opt := range v.Options {
			if len(opt) > autoMateMaxOptionLen {
				v.Options[i] = opt[:autoMateMaxOptionLen]
			}
		}
		out = append(out, v)
	}
	if len(out) == 0 {
		return nil
	}
	return out
}

// All fields are protected by relay.mu.
type autoMateSession struct {
	state      string
	reportedAt time.Time
	nextID     int
	command    *autoMateCommand
	// Assigned macro schema from the host's latest report, served to the
	// viewer so the page can render the pre-run configuration form.
	macroName string
	variables []autoMateVariable
}

type autoMateCommand struct {
	ID        int               `json:"id"`
	Enabled   bool              `json:"enabled"`
	Variables map[string]string `json:"variables,omitempty"`
	expires   time.Time
}

func (x *autoMateSession) expireCommand(now time.Time) {
	if x.command != nil && !now.Before(x.command.expires) {
		x.command = nil
	}
}

func validAutoMateState(state string) bool {
	switch state {
	case "on", "queued", "off", "unassigned", "unavailable":
		return true
	}
	return false
}

// autoMateIsActive reports whether the reported state counts as "started"
// for the viewer's toggle decision: a queued instance is already accepted
// and will run when a slot frees up, so toggling from queued means stop.
func autoMateIsActive(state string) bool {
	return state == "on" || state == "queued"
}

func (r *relay) viewerAutoMate(w http.ResponseWriter, q *http.Request) {
	var requested struct {
		Enabled   *bool             `json:"enabled"`
		Variables map[string]string `json:"variables"`
	}
	if q.Method == http.MethodPost {
		if !decodeJSON(w, q, &requested) {
			return
		}
		if requested.Enabled == nil {
			http.Error(w, "missing automate command", http.StatusBadRequest)
			return
		}
	}

	r.mu.Lock()
	s := r.find(q.PathValue("id"))
	if s == nil || s.autoMate == nil || !tokenMatches(s.controller, q) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	x := s.autoMate
	now := time.Now()
	x.expireCommand(now)
	state := x.state
	if now.Sub(x.reportedAt) >= autoMateTimeout {
		state = "unavailable"
	}
	if requested.Enabled != nil {
		if state == "unavailable" || state == "unassigned" || x.command != nil {
			r.mu.Unlock()
			http.Error(w, "automate command unavailable", http.StatusConflict)
			return
		}
		if autoMateIsActive(state) != *requested.Enabled {
			x.nextID++
			cmd := &autoMateCommand{ID: x.nextID, Enabled: *requested.Enabled, expires: now.Add(autoMateTimeout)}
			if *requested.Enabled {
				cmd.Variables = sanitizeAutoMateVariables(requested.Variables)
			}
			x.command = cmd
		}
	}
	pending := x.command != nil
	reply := map[string]any{"state": state, "pending": pending}
	if state == "off" && len(x.variables) > 0 {
		reply["macroName"] = x.macroName
		reply["variables"] = x.variables
	}
	r.mu.Unlock()
	writeJSON(w, http.StatusOK, reply)
}

func (r *relay) hostAutoMate(w http.ResponseWriter, q *http.Request) {
	var report struct {
		State     string             `json:"state"`
		Ack       int                `json:"ack"`
		MacroName string             `json:"macroName"`
		Variables []autoMateVariable `json:"variables"`
	}
	if !decodeJSON(w, q, &report) {
		return
	}
	if !validAutoMateState(report.State) || report.Ack < 0 {
		http.Error(w, "invalid automate state", http.StatusBadRequest)
		return
	}
	r.mu.Lock()
	s := r.find(q.PathValue("id"))
	if s == nil || s.autoMate == nil || !tokenMatches(s.host, q) {
		r.mu.Unlock()
		http.NotFound(w, q)
		return
	}
	x := s.autoMate
	now := time.Now()
	x.expireCommand(now)
	x.state, x.reportedAt = report.State, now
	if len(report.MacroName) <= autoMateMaxNameLen {
		x.macroName = report.MacroName
	}
	x.variables = sanitizeAutoMateSchema(report.Variables)
	if x.command != nil && report.Ack == x.command.ID {
		x.command = nil
	}
	var command any
	if pending := x.command; pending != nil {
		delivered := map[string]any{"id": pending.ID, "enabled": pending.Enabled,
			"validForMs": pending.expires.Sub(now).Milliseconds()}
		if len(pending.Variables) > 0 {
			delivered["variables"] = pending.Variables
		}
		command = delivered
	}
	r.mu.Unlock()
	writeJSON(w, http.StatusOK, map[string]any{"command": command})
}
