package main

import (
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"time"
)

// Phones upload diagnostics reports here so the operator no longer has to
// move logs off the phone through a share sheet or a chat attachment: the
// report lands in a folder next to the server binary.
const maxLogUpload = 16 << 20

func defaultLogDir() string {
	if configured := os.Getenv("ANT_WEB_LOG_DIR"); configured != "" {
		return configured
	}
	if exe, err := os.Executable(); err == nil {
		return filepath.Join(filepath.Dir(exe), "ant-logs")
	}
	return "ant-logs"
}

func (r *relay) receiveDiagnostics(w http.ResponseWriter, q *http.Request) {
	if !tokenMatches(r.publisherKey, q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	body, err := io.ReadAll(http.MaxBytesReader(w, q.Body, maxLogUpload))
	if err != nil {
		http.Error(w, "log too large or unreadable", http.StatusRequestEntityTooLarge)
		return
	}
	if len(body) == 0 {
		http.Error(w, "empty log", http.StatusBadRequest)
		return
	}
	saved := time.Now().Format("20060102-150405") + "-" + safeLogName(q.Header.Get("X-Ant-Log-Name"))
	dir := r.logDir
	if dir == "" {
		dir = defaultLogDir()
	}
	if err := os.MkdirAll(dir, 0o755); err != nil {
		http.Error(w, "cannot store log", http.StatusInternalServerError)
		return
	}
	if err := os.WriteFile(filepath.Join(dir, saved), body, 0o644); err != nil {
		http.Error(w, "cannot store log", http.StatusInternalServerError)
		return
	}
	pruneOldLogs(dir)
	fmt.Printf("Diagnostics received from phone: %s (%d bytes)\n", filepath.Join(dir, saved), len(body))
	writeJSON(w, http.StatusCreated, map[string]any{"saved": saved, "bytes": len(body)})
}

// safeLogName reduces a client-supplied file name to a plain base name in a
// conservative character set, so an upload can never escape the log folder.
func safeLogName(name string) string {
	name = filepath.Base(strings.TrimSpace(name))
	var b strings.Builder
	for _, ch := range name {
		switch {
		case ch >= 'a' && ch <= 'z', ch >= 'A' && ch <= 'Z', ch >= '0' && ch <= '9',
			ch == '.', ch == '-', ch == '_':
			b.WriteRune(ch)
		default:
			b.WriteByte('_')
		}
	}
	clean := strings.Trim(b.String(), ".")
	if len(clean) > 80 {
		clean = clean[len(clean)-80:]
	}
	if clean == "" {
		clean = "ant-log.txt"
	}
	return clean
}
