package main

import (
	"net/http"
	"path/filepath"
	"testing"
	"time"
)

// The shop never sells more machines than remain unrented: a paid
// key must always be assignable at once, so order creation counts
// the machines active keys already cover or hold, plus the
// machines other pending orders are about to take.
func TestOrderCapacityBlocksOversell(t *testing.T) {
	_, server := newFakePayPal(t)
	r := keyRelay(t)
	r.orders = loadOrderStore(filepath.Join(t.TempDir(), "ant-orders.json"))
	r.paypal = &paypalClient{base: server.URL, clientID: "id", secret: "secret",
		webhookID: "WH-1", http: server.Client()}
	r.setPublicURL("https://shop.example")
	t.Setenv("ANT_WEB_SHOP_PACKAGES", "Goi ngay|15000|1|ngay|1|2")
	r.packages = parseShopPackages()
	// The phone has exactly three machines.
	r.hostLinkFor(defaultHostID).report = map[int]hostRegionState{1: {}, 2: {}, 3: {}}
	// A bound key rents machine 1; a floating key holds machine 2.
	if _, err := r.keys.create([]machineID{mainMachine(1)}, "bound", time.Hour); err != nil {
		t.Fatal(err)
	}
	floating, err := r.keys.createFloating(1, "floating", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	if _, ok := r.keys.addAssigned(floating.ID, mainMachine(2), time.Now()); !ok {
		t.Fatal("assign floating hold")
	}
	if left := r.machinesLeft(); left != 1 {
		t.Fatalf("machinesLeft = %d, want 1", left)
	}
	h := r.handler()

	// Two machines wanted, one left: refused, with the count.
	w := roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p0", "gateway": "paypal", "machines": 2}, http.StatusConflict)
	if got := decodeBody(t, w)["machinesLeft"]; got != float64(1) {
		t.Fatalf("machinesLeft in refusal = %v, want 1", got)
	}

	// One machine fits — and its pending order reserves it, so the
	// next checkout is refused even before anyone pays.
	roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p0", "gateway": "paypal", "machines": 1}, http.StatusOK)
	if left := r.machinesLeft(); left != 0 {
		t.Fatalf("machinesLeft after pending order = %d, want 0", left)
	}
	w = roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p0", "gateway": "paypal", "machines": 1}, http.StatusConflict)
	if got := decodeBody(t, w)["machinesLeft"]; got != float64(0) {
		t.Fatalf("machinesLeft in refusal = %v, want 0", got)
	}
}
