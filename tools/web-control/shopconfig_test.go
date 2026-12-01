package main

import (
	"net/http"
	"os"
	"path/filepath"
	"testing"
)

// The Windows run configures the shop through ant-shop.txt: known
// keys land in the environment, environment values already set win,
// and unknown lines are ignored.
func TestLoadShopFileFillsUnsetOnly(t *testing.T) {
	path := filepath.Join(t.TempDir(), "ant-shop.txt")
	content := "# comment\n" +
		"ANT_WEB_SHOP_PACKAGES=Goi ngay|50000|1|ngay\n" +
		"ANT_WEB_SHOP_CONTACT=https://zalo.me/0900000000\n" +
		"ANT_WEB_PUBLISHER_KEY=must-not-be-loaded\n" +
		"GARBAGE LINE\n"
	if err := os.WriteFile(path, []byte(content), 0o600); err != nil {
		t.Fatal(err)
	}
	t.Setenv("ANT_WEB_SHOP_FILE", path)
	t.Setenv("ANT_WEB_SHOP_CONTACT", "https://already.set")
	os.Unsetenv("ANT_WEB_SHOP_PACKAGES")
	loadShopFile()
	if got := os.Getenv("ANT_WEB_SHOP_PACKAGES"); got != "Goi ngay|50000|1|ngay" {
		t.Fatalf("packages = %q", got)
	}
	if got := os.Getenv("ANT_WEB_SHOP_CONTACT"); got != "https://already.set" {
		t.Fatalf("contact = %q, want the pre-set environment value", got)
	}
	if got := os.Getenv("ANT_WEB_PUBLISHER_KEY"); got == "must-not-be-loaded" {
		t.Fatal("shop file must not carry server credentials")
	}
	os.Unsetenv("ANT_WEB_SHOP_PACKAGES")
}

// The public-URL endpoint is admin-gated, validates the address,
// and flips the shop online once PayOS and packages exist.
func TestAdminSetPublicURL(t *testing.T) {
	r := keyRelay(t)
	r.payos = &payosClient{checksumKey: "x"}
	r.packages = []shopPackage{{ID: "p0", Label: "Gói ngày", Amount: 50000, Machines: 1}}
	h := r.handler()
	if r.shopEnabled() {
		t.Fatal("shop online before any public URL")
	}
	roomRequest(t, h, "POST", "/api/admin/public-url", "", "",
		map[string]any{"url": "https://abc.trycloudflare.com"}, http.StatusUnauthorized)
	roomRequest(t, h, "POST", "/api/admin/public-url", r.publisherKey, "",
		map[string]any{"url": "http://insecure.example"}, http.StatusBadRequest)
	w := roomRequest(t, h, "POST", "/api/admin/public-url", r.publisherKey, "",
		map[string]any{"url": "https://abc.trycloudflare.com/"}, http.StatusOK)
	if decodeBody(t, w)["shopOnline"] != true {
		t.Fatalf("response = %s, want shopOnline true", w.Body.String())
	}
	if got := r.publicURLGet(); got != "https://abc.trycloudflare.com" {
		t.Fatalf("public URL = %q (trailing slash must be trimmed)", got)
	}
	if !r.shopEnabled() {
		t.Fatal("shop not online after the URL arrived")
	}
}
