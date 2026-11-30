package main

import (
	"encoding/csv"
	"encoding/json"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"
)

// Usage journal: a small append-only JSONL record of the events the seller
// may need to check later — who claimed with which key and when, remote
// opens, and admin actions on keys. It lives next to the executable
// (ant-usage.jsonl, override ANT_WEB_USAGE_FILE) and is trimmed back to
// the newest entries once it grows past a megabyte, so it can run forever
// unattended. Recording is best-effort: a journal failure never breaks the
// operation it describes.

const usageTrimBytes = 1 << 20
const usageKeepLines = 1000

var usageMu sync.Mutex

func defaultUsagePath() string {
	if configured := os.Getenv("ANT_WEB_USAGE_FILE"); configured != "" {
		return configured
	}
	if exe, err := os.Executable(); err == nil {
		return filepath.Join(filepath.Dir(exe), "ant-usage.jsonl")
	}
	return "ant-usage.jsonl"
}

func (r *relay) recordUsage(event string, fields map[string]any) {
	if r.usagePath == "" {
		return
	}
	usageMu.Lock()
	defer usageMu.Unlock()
	entry := map[string]any{"at": time.Now().UnixMilli(), "event": event}
	for name, value := range fields {
		entry[name] = value
	}
	raw, err := json.Marshal(entry)
	if err != nil {
		return
	}
	file, err := os.OpenFile(r.usagePath, os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0o600)
	if err != nil {
		return
	}
	_, _ = file.Write(append(raw, '\n'))
	_ = file.Close()
	if info, err := os.Stat(r.usagePath); err == nil && info.Size() > usageTrimBytes {
		if content, err := os.ReadFile(r.usagePath); err == nil {
			lines := strings.Split(strings.TrimRight(string(content), "\n"), "\n")
			if len(lines) > usageKeepLines {
				trimmed := strings.Join(lines[len(lines)-usageKeepLines:], "\n") + "\n"
				_ = os.WriteFile(r.usagePath, []byte(trimmed), 0o600)
			}
		}
	}
}

// recentUsage returns the newest journal entries, newest first.
func (r *relay) recentUsage(limit int) []map[string]any {
	usageMu.Lock()
	defer usageMu.Unlock()
	entries := []map[string]any{}
	if r.usagePath == "" {
		return entries
	}
	content, err := os.ReadFile(r.usagePath)
	if err != nil {
		return entries
	}
	lines := strings.Split(strings.TrimRight(string(content), "\n"), "\n")
	for i := len(lines) - 1; i >= 0 && len(entries) < limit; i-- {
		var entry map[string]any
		if json.Unmarshal([]byte(lines[i]), &entry) == nil {
			entries = append(entries, entry)
		}
	}
	return entries
}

// adminOverview is the admin page's summary strip: key counts by status,
// how many machines are up and how many have a player right now, and
// whether the phone is still talking to the relay.
func (r *relay) adminOverview(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	overview := map[string]any{"hostOnline": r.hostOnline()}
	if r.keys != nil {
		now := time.Now()
		counts := map[string]int{"active": 0, "expired": 0, "revoked": 0}
		for _, entry := range r.keys.list() {
			counts[entry.status(now)]++
		}
		overview["keysActive"] = counts["active"]
		overview["keysExpired"] = counts["expired"]
		overview["keysRevoked"] = counts["revoked"]
	}
	r.mu.Lock()
	live, busy := 0, 0
	seenCodes := map[string]bool{}
	for _, s := range r.sessions {
		if s.code != "" && !seenCodes[s.code] {
			seenCodes[s.code] = true
			live++
		}
		if s.controller != "" {
			busy++
		}
	}
	r.mu.Unlock()
	overview["regionsLive"] = live
	overview["regionsBusy"] = busy
	writeJSON(w, http.StatusOK, overview)
}

func (r *relay) adminUsage(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	limit := 100
	if parsed, err := strconv.Atoi(q.URL.Query().Get("limit")); err == nil && parsed > 0 && parsed <= 500 {
		limit = parsed
	}
	writeJSON(w, http.StatusOK, map[string]any{"entries": r.recentUsage(limit)})
}

// adminExportKeys downloads the whole key list as CSV — the seller's
// portable record of what was sold, to whom, and until when.
func (r *relay) adminExportKeys(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	w.Header().Set("Content-Type", "text/csv; charset=utf-8")
	w.Header().Set("Content-Disposition", `attachment; filename="ant-keys.csv"`)
	writer := csv.NewWriter(w)
	_ = writer.Write([]string{"key", "regions", "note", "created_at", "expires_at", "status", "last_used_at"})
	if r.keys != nil {
		now := time.Now()
		format := func(t time.Time) string {
			if t.IsZero() {
				return ""
			}
			return t.Format("2006-01-02 15:04:05")
		}
		for _, entry := range r.keys.list() {
			regions := make([]string, 0, len(entry.regionList()))
			for _, region := range entry.regionList() {
				regions = append(regions, strconv.Itoa(region))
			}
			expires := format(entry.ExpiresAt)
			if entry.Metered {
				expires = "play time left " + time.Duration(entry.BudgetMs-entry.UsedMs).Round(time.Minute).String()
			}
			_ = writer.Write([]string{
				formatKey(entry.Key), strings.Join(regions, " "), entry.Note,
				format(entry.CreatedAt), expires, entry.status(now),
				format(entry.LastUsedAt),
			})
		}
	}
	writer.Flush()
}
