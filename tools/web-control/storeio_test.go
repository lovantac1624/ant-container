package main

import (
	"os"
	"path/filepath"
	"testing"
	"time"
)

// The sales record must survive a torn write: when the main store
// file is corrupt, the loader recovers the .bak the saver kept
// instead of starting empty and wiping every key.
func TestKeyStoreRecoversFromBackup(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "ant-keys.json")
	store := loadKeyStore(path)
	entry, err := store.create([]machineID{mainMachine(1)}, "khach", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	// A second save so .bak holds a complete previous generation.
	if _, err := store.create([]machineID{mainMachine(2)}, "khach 2", time.Hour); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, []byte("{corrupt"), 0o600); err != nil {
		t.Fatal(err)
	}
	loaded := loadKeyStore(path)
	if got, ok := loaded.get(entry.ID); !ok || got.Note != "khach" {
		t.Fatalf("recovered store lost the first key: %v", loaded.list())
	}
}

// The same recovery applies to orders, and a store whose main and
// backup are both unusable still starts empty rather than crashing.
func TestOrderStoreRecoversFromBackup(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "ant-orders.json")
	store := loadOrderStore(path)
	store.mu.Lock()
	store.byID["ORDER12345"] = &shopOrder{ID: "ORDER12345", Status: orderPaid}
	store.byCode[42] = store.byID["ORDER12345"]
	store.saveLocked()
	store.saveLocked() // .bak now holds the same generation
	store.mu.Unlock()
	if err := os.WriteFile(path, []byte("not json"), 0o600); err != nil {
		t.Fatal(err)
	}
	loaded := loadOrderStore(path)
	if _, ok := loaded.byID["ORDER12345"]; !ok {
		t.Fatalf("recovered orders = %v", loaded.byID)
	}

	broken := filepath.Join(dir, "ant-keys.json")
	if err := os.WriteFile(broken, []byte("{"), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(broken+".bak", []byte("{"), 0o600); err != nil {
		t.Fatal(err)
	}
	if got := loadKeyStore(broken).list(); len(got) != 0 {
		t.Fatalf("double-corrupt store loaded %d keys", len(got))
	}
}
