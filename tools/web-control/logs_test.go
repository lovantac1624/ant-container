package main

import (
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

// The phone uploads its diagnostics report with the publisher key; the
// server stores it under a timestamped, sanitized name in the log folder.
func TestReceiveDiagnostics(t *testing.T) {
	r := roomRelay()
	r.logDir = t.TempDir()
	h := r.handler()

	anon := httptest.NewRequest(http.MethodPost, "/api/diagnostics", strings.NewReader("secret log"))
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, anon)
	if rec.Code != http.StatusUnauthorized {
		t.Fatalf("anonymous upload = %d, want 401", rec.Code)
	}

	req := httptest.NewRequest(http.MethodPost, "/api/diagnostics", strings.NewReader("log content 123"))
	req.Header.Set("Authorization", "Bearer "+r.publisherKey)
	req.Header.Set("X-Ant-Log-Name", "../../evil name.txt")
	rec2 := httptest.NewRecorder()
	h.ServeHTTP(rec2, req)
	if rec2.Code != http.StatusCreated {
		t.Fatalf("upload = %d, want 201 (%s)", rec2.Code, rec2.Body.String())
	}
	entries, err := os.ReadDir(r.logDir)
	if err != nil || len(entries) != 1 {
		t.Fatalf("log dir entries = %v, err = %v", entries, err)
	}
	name := entries[0].Name()
	if strings.Contains(name, "..") || strings.Contains(name, " ") || !strings.HasSuffix(name, "-evil_name.txt") {
		t.Fatalf("stored name is not sanitized: %q", name)
	}
	content, err := os.ReadFile(filepath.Join(r.logDir, name))
	if err != nil || string(content) != "log content 123" {
		t.Fatalf("stored content = %q, err = %v", content, err)
	}

	empty := httptest.NewRequest(http.MethodPost, "/api/diagnostics", strings.NewReader(""))
	empty.Header.Set("Authorization", "Bearer "+r.publisherKey)
	rec3 := httptest.NewRecorder()
	h.ServeHTTP(rec3, empty)
	if rec3.Code != http.StatusBadRequest {
		t.Fatalf("empty upload = %d, want 400", rec3.Code)
	}
}
