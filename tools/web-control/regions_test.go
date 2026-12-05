package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"
)

func TestRegionRegistryStableCodesAndPersistence(t *testing.T) {
	path := filepath.Join(t.TempDir(), "ant-rooms.json")
	registry := loadRegionRegistry(path)
	first, err := registry.codeFor(mainMachine(1), "NamAnt1")
	if err != nil || !validRoomCode(first) {
		t.Fatalf("code = %q, err = %v", first, err)
	}
	again, _ := registry.codeFor(mainMachine(1), "NamAnt1")
	if again != first {
		t.Fatalf("code changed: %q then %q", first, again)
	}
	other, _ := registry.codeFor(mainMachine(2), "")
	if other == first {
		t.Fatal("regions share a code")
	}
	reloaded := loadRegionRegistry(path)
	persisted, _ := reloaded.codeFor(mainMachine(1), "")
	if persisted != first {
		t.Fatalf("persisted code = %q, want %q", persisted, first)
	}
}

func TestRegionEndpointsRequirePublisherKey(t *testing.T) {
	relay := &relay{
		publisherKey: strings.Repeat("k", 32),
		sessions:     make(map[string]*session),
		byCode:       make(map[string]string),
		regions:      loadRegionRegistry(filepath.Join(t.TempDir(), "ant-rooms.json")),
	}
	handler := relay.handler()

	unauthorized := httptest.NewRecorder()
	handler.ServeHTTP(unauthorized, httptest.NewRequest("POST", "/api/regions/code",
		strings.NewReader(`{"region":1}`)))
	if unauthorized.Code != http.StatusUnauthorized {
		t.Fatalf("no key: status = %d", unauthorized.Code)
	}

	request := httptest.NewRequest("POST", "/api/regions/code", strings.NewReader(`{"region":3,"name":"Vung 3"}`))
	request.Header.Set("Authorization", "Bearer "+relay.publisherKey)
	created := httptest.NewRecorder()
	handler.ServeHTTP(created, request)
	if created.Code != http.StatusOK {
		t.Fatalf("assign: status = %d", created.Code)
	}
	var assigned struct {
		Region int    `json:"region"`
		Code   string `json:"code"`
	}
	if err := json.Unmarshal(created.Body.Bytes(), &assigned); err != nil || assigned.Region != 3 || !validRoomCode(assigned.Code) {
		t.Fatalf("assign body = %s", created.Body.String())
	}

	listRequest := httptest.NewRequest("GET", "/api/regions", nil)
	listRequest.Header.Set("Authorization", "Bearer "+relay.publisherKey)
	listed := httptest.NewRecorder()
	handler.ServeHTTP(listed, listRequest)
	if listed.Code != http.StatusOK || !strings.Contains(listed.Body.String(), assigned.Code) {
		t.Fatalf("list: status = %d body = %s", listed.Code, listed.Body.String())
	}

	bad := httptest.NewRequest("POST", "/api/regions/code", strings.NewReader(`{"region":0}`))
	bad.Header.Set("Authorization", "Bearer "+relay.publisherKey)
	badResponse := httptest.NewRecorder()
	handler.ServeHTTP(badResponse, bad)
	if badResponse.Code != http.StatusBadRequest {
		t.Fatalf("region 0: status = %d", badResponse.Code)
	}
}
