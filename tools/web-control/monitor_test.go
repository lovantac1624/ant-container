package main

import (
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

// The monitor token resolves from its file, is generated when
// missing, and then stays stable across restarts.
func TestResolveMonitorToken(t *testing.T) {
	path := filepath.Join(t.TempDir(), "ant-monitor.txt")
	t.Setenv("ANT_WEB_MONITOR_FILE", path)
	t.Setenv("ANT_WEB_MONITOR_TOKEN", "")
	first := resolveMonitorToken()
	if len(first) < 24 {
		t.Fatalf("generated token too short: %q", first)
	}
	if second := resolveMonitorToken(); second != first {
		t.Fatal("token changed across restarts")
	}
	if raw, err := os.ReadFile(path); err != nil || strings.TrimSpace(string(raw)) != first {
		t.Fatalf("token file = %q, %v", raw, err)
	}
}

// Uploaded logs can be listed and read back with the monitor
// token only; the publisher key alone does not open the monitor,
// and path tricks are refused.
func TestMonitorReadsUploadedLogs(t *testing.T) {
	r := keyRelay(t)
	r.monitorToken = "monitor-token-0123456789abcdef"
	// A distinct admin key, as every real install generates: with
	// it set, the publisher key no longer counts as an admin.
	r.adminKey = "admin-key-0123456789abcdef012345"
	r.logDir = t.TempDir()
	h := r.handler()

	roomRequest(t, h, "GET", "/api/monitor/logs", "", "",
		nil, http.StatusUnauthorized)
	roomRequest(t, h, "GET", "/api/monitor/logs", r.publisherKey, "",
		nil, http.StatusUnauthorized)

	// Upload a report as the phone would.
	req := httptest.NewRequest("POST", "/api/diagnostics", strings.NewReader("line one\nline two\n"))
	req.Header.Set("Authorization", "Bearer "+r.publisherKey)
	req.Header.Set("X-Ant-Log-Name", "ant_container_log_test.txt")
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	if rec.Code != http.StatusCreated {
		t.Fatalf("upload status = %d (%s)", rec.Code, rec.Body.String())
	}

	w := roomRequest(t, h, "GET", "/api/monitor/logs", r.monitorToken, "", nil, http.StatusOK)
	list := decodeBody(t, w)
	logs, _ := list["logs"].([]any)
	if len(logs) != 1 {
		t.Fatalf("logs = %v", list)
	}
	name, _ := logs[0].(map[string]any)["name"].(string)
	if !strings.HasSuffix(name, "-ant_container_log_test.txt") {
		t.Fatalf("stored name = %q", name)
	}

	full := roomRequest(t, h, "GET", "/api/monitor/logs/"+name, r.monitorToken, "", nil, http.StatusOK)
	if full.Body.String() != "line one\nline two\n" {
		t.Fatalf("full read = %q", full.Body.String())
	}
	tail := roomRequest(t, h, "GET", "/api/monitor/logs/"+name+"?tail=9", r.monitorToken, "", nil, http.StatusOK)
	if tail.Body.String() != "line two\n" {
		t.Fatalf("tail read = %q", tail.Body.String())
	}
	roomRequest(t, h, "GET", "/api/monitor/logs/..%2F..%2Fant-keys.json", r.monitorToken, "",
		nil, http.StatusBadRequest)
	status := roomRequest(t, h, "GET", "/api/monitor/status", r.monitorToken, "", nil, http.StatusOK)
	if decodeBody(t, status)["uploads"] != float64(1) {
		t.Fatalf("status = %s", status.Body.String())
	}
}
