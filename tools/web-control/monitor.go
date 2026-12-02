package main

// Read-only log monitoring: the phone auto-uploads its diagnostics
// (see receiveDiagnostics), and this side lets a monitor — the
// operator's assistant — read them back without holding any key
// that can change anything. The monitor token is its own
// credential: ANT_WEB_MONITOR_TOKEN when set, else the
// ant-monitor.txt file next to the executable, generated on first
// run like the admin key. It can only list and read uploaded logs
// and a small status digest; the admin key is also accepted.

import (
	"log"
	"net/http"
	"os"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"time"
)

func defaultMonitorTokenPath() string {
	if configured := os.Getenv("ANT_WEB_MONITOR_FILE"); configured != "" {
		return configured
	}
	if exe, err := os.Executable(); err == nil {
		return filepath.Join(filepath.Dir(exe), "ant-monitor.txt")
	}
	return "ant-monitor.txt"
}

func resolveMonitorToken() string {
	if configured := os.Getenv("ANT_WEB_MONITOR_TOKEN"); validAdminKey(configured) {
		return configured
	}
	path := defaultMonitorTokenPath()
	if raw, err := os.ReadFile(path); err == nil {
		if key := strings.TrimSpace(string(raw)); validAdminKey(key) {
			return key
		}
	}
	key, err := newToken(24)
	if err != nil {
		log.Printf("Monitor token: cannot generate one (%v); log monitoring stays off", err)
		return ""
	}
	if err := writeFileSync(path, []byte(key+"\n"), 0o600); err != nil {
		log.Printf("Monitor token: cannot save %s (%v); log monitoring stays off", path, err)
		return ""
	}
	log.Printf("Monitor token: generated and saved to %s — it only reads uploaded logs", path)
	return key
}

func (r *relay) monitorAuthorized(q *http.Request) bool {
	if r.monitorToken != "" && tokenMatches(r.monitorToken, q) {
		return true
	}
	return r.adminAuthorized(q)
}

type monitorLogEntry struct {
	Name       string `json:"name"`
	Bytes      int64  `json:"bytes"`
	ModifiedAt int64  `json:"modifiedAt"`
}

func (r *relay) monitorLogEntries() []monitorLogEntry {
	dir := r.logDir
	if dir == "" {
		dir = defaultLogDir()
	}
	files, err := os.ReadDir(dir)
	if err != nil {
		return []monitorLogEntry{}
	}
	entries := []monitorLogEntry{}
	for _, file := range files {
		if file.IsDir() {
			continue
		}
		info, err := file.Info()
		if err != nil {
			continue
		}
		entries = append(entries, monitorLogEntry{
			Name: file.Name(), Bytes: info.Size(), ModifiedAt: info.ModTime().UnixMilli(),
		})
	}
	sort.Slice(entries, func(i, j int) bool { return entries[i].ModifiedAt > entries[j].ModifiedAt })
	if len(entries) > 200 {
		entries = entries[:200]
	}
	return entries
}

func (r *relay) monitorStatus(w http.ResponseWriter, q *http.Request) {
	if !r.monitorAuthorized(q) {
		http.Error(w, "monitor token rejected", http.StatusUnauthorized)
		return
	}
	entries := r.monitorLogEntries()
	var lastUpload any
	if len(entries) > 0 {
		lastUpload = entries[0].ModifiedAt
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"serverTime":  time.Now().UnixMilli(),
		"hostOnline":  r.hostOnline(),
		"uploads":     len(entries),
		"lastUpload":  lastUpload,
		"latestLog":   entries,
		"monitorNote": "latestLog lists newest first; read one at /api/monitor/logs/{name}?tail=<bytes>",
	})
}

func (r *relay) monitorListLogs(w http.ResponseWriter, q *http.Request) {
	if !r.monitorAuthorized(q) {
		http.Error(w, "monitor token rejected", http.StatusUnauthorized)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"logs": r.monitorLogEntries()})
}

const maxMonitorTail = 1 << 20

func (r *relay) monitorReadLog(w http.ResponseWriter, q *http.Request) {
	if !r.monitorAuthorized(q) {
		http.Error(w, "monitor token rejected", http.StatusUnauthorized)
		return
	}
	name := q.PathValue("name")
	// Uploaded names are timestamp-prefixed safeLogName output; a
	// name that is not exactly its own sanitised form (or that
	// tries to walk out of the folder) is refused outright.
	if name == "" || name != safeLogName(name) || strings.ContainsAny(name, "/\\") {
		http.Error(w, "invalid log name", http.StatusBadRequest)
		return
	}
	dir := r.logDir
	if dir == "" {
		dir = defaultLogDir()
	}
	raw, err := os.ReadFile(filepath.Join(dir, name))
	if err != nil {
		http.Error(w, "log not found", http.StatusNotFound)
		return
	}
	if tail, _ := strconv.Atoi(q.URL.Query().Get("tail")); tail > 0 {
		if tail > maxMonitorTail {
			tail = maxMonitorTail
		}
		if len(raw) > tail {
			raw = raw[len(raw)-tail:]
		}
	}
	w.Header().Set("Content-Type", "text/plain; charset=utf-8")
	_, _ = w.Write(raw)
}

// pruneOldLogs keeps the upload folder bounded: reports older than
// the retention window are deleted (best effort, after each save).
const logRetention = 14 * 24 * time.Hour

func pruneOldLogs(dir string) {
	files, err := os.ReadDir(dir)
	if err != nil {
		return
	}
	cutoff := time.Now().Add(-logRetention)
	for _, file := range files {
		if file.IsDir() {
			continue
		}
		if info, err := file.Info(); err == nil && info.ModTime().Before(cutoff) {
			_ = os.Remove(filepath.Join(dir, file.Name()))
		}
	}
}

// monitorBackup returns the shop's whole sales record — keys,
// orders and the tail of the usage journal — as one JSON bundle,
// so an outside monitor can keep an off-site copy. The state
// files live on a home PC; this endpoint is the cheap insurance
// against losing the disk they sit on. Read-only, like every
// monitor endpoint.
func (r *relay) monitorBackup(w http.ResponseWriter, q *http.Request) {
	if !r.monitorAuthorized(q) {
		http.Error(w, "monitor token rejected", http.StatusUnauthorized)
		return
	}
	read := func(path string) string {
		if path == "" {
			return ""
		}
		raw, err := os.ReadFile(path)
		if err != nil {
			return ""
		}
		return string(raw)
	}
	bundle := map[string]any{"at": time.Now().UnixMilli()}
	if r.keys != nil {
		bundle["keys"] = read(r.keys.path)
	}
	if r.orders != nil {
		bundle["orders"] = read(r.orders.path)
	}
	usage := read(r.usagePath)
	if lines := strings.Split(strings.TrimRight(usage, "\n"), "\n"); len(lines) > 4000 {
		usage = strings.Join(lines[len(lines)-4000:], "\n") + "\n"
	}
	bundle["usage"] = usage
	writeJSON(w, http.StatusOK, bundle)
}
