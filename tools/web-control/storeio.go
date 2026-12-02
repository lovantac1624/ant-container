package main

import (
	"encoding/json"
	"log"
	"os"
	"path/filepath"
)

// The shop's whole sales record lives in JSON files next to the
// executable, on a home PC that can lose power mid-write. Two
// rules keep that record survivable:
//
//   - Writes are durable: the new content is fsynced in a tmp
//     file, renamed over the old one, and the directory is fsynced
//     so the rename itself survives a crash.
//   - Loads are forgiving: when the main file cannot be read or
//     parsed, the loader falls back to the .bak copy the saver
//     kept, instead of starting from an empty store and silently
//     wiping every key, order and region code.

// writeFileSync replaces path with raw durably (tmp + fsync +
// rename + directory fsync). Permissions apply to the tmp file
// and survive the rename.
func writeFileSync(path string, raw []byte, perm os.FileMode) error {
	tmp := path + ".tmp"
	file, err := os.OpenFile(tmp, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, perm)
	if err != nil {
		return err
	}
	if _, err := file.Write(raw); err != nil {
		file.Close()
		return err
	}
	if err := file.Sync(); err != nil {
		file.Close()
		return err
	}
	if err := file.Close(); err != nil {
		return err
	}
	if err := os.Rename(tmp, path); err != nil {
		return err
	}
	if dir, err := os.Open(filepath.Dir(path)); err == nil {
		_ = dir.Sync()
		dir.Close()
	}
	return nil
}

// readStoreBytes returns the content a store loader should parse:
// the main file when it reads, otherwise its .bak. A nil result
// means neither exists (a fresh store).
func readStoreBytes(path string) []byte {
	raw, err := os.ReadFile(path)
	if err == nil {
		return raw
	}
	if !os.IsNotExist(err) {
		log.Printf("store %s: cannot read main file (%v); trying backup", path, err)
	}
	if bak, berr := os.ReadFile(path + ".bak"); berr == nil {
		log.Printf("store %s: recovered content from backup file", path)
		return bak
	}
	return nil
}

// unmarshalStore parses raw into v, falling back to the .bak
// sibling of path when the main content is corrupt. It reports
// whether v was filled from either source.
func unmarshalStore(path string, raw []byte, v any) bool {
	if err := json.Unmarshal(raw, v); err == nil {
		return true
	}
	bak, err := os.ReadFile(path + ".bak")
	if err != nil {
		return false
	}
	if err := json.Unmarshal(bak, v); err != nil {
		return false
	}
	log.Printf("store %s: main file corrupt; recovered from backup file", path)
	return true
}
