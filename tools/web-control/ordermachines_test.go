package main

import (
	"net/http"
	"path/filepath"
	"testing"
)

// The buy modal lets the buyer pick a machine count: the order
// price scales linearly from the package's per-machine price and
// the order (hence the issued key) carries the chosen count.
func TestOrderMachineCountScalesPrice(t *testing.T) {
	fake, server := newFakePayPal(t)
	_ = fake
	r := keyRelay(t)
	r.orders = loadOrderStore(filepath.Join(t.TempDir(), "ant-orders.json"))
	r.paypal = &paypalClient{base: server.URL, clientID: "id", secret: "secret",
		webhookID: "WH-1", http: server.Client()}
	r.setPublicURL("https://shop.example")
	t.Setenv("ANT_WEB_SHOP_PACKAGES", "Goi ngay|15000|1|ngay|1|2;Goi 2 may ngay|30000|1|ngay|2|3.5")
	r.packages = parseShopPackages()
	if len(r.packages) != 2 {
		t.Fatalf("packages = %v", r.packages)
	}
	h := r.handler()

	// 3 machines on the 1-machine day package: 3 × $2.00.
	w := roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p0", "gateway": "paypal", "machines": 3}, http.StatusOK)
	body := decodeBody(t, w)
	if body["amountText"] != "$6.00" {
		t.Fatalf("amountText = %v, want $6.00", body["amountText"])
	}
	id := body["id"].(string)
	r.orders.mu.Lock()
	order := r.orders.byID[id]
	r.orders.mu.Unlock()
	if order.Machines != 3 || order.Amount != 600 {
		t.Fatalf("order = %d machines / %d cents, want 3 / 600", order.Machines, order.Amount)
	}

	// 1 machine on the 2-machine package: exactly half, $1.75.
	w = roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p1", "gateway": "paypal", "machines": 1}, http.StatusOK)
	if got := decodeBody(t, w)["amountText"]; got != "$1.75" {
		t.Fatalf("amountText = %v, want $1.75", got)
	}

	// No count given: the package's own count stands.
	w = roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p1", "gateway": "paypal"}, http.StatusOK)
	if got := decodeBody(t, w)["amountText"]; got != "$3.50" {
		t.Fatalf("amountText = %v, want $3.50", got)
	}

	// Out-of-range counts are refused.
	roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p0", "gateway": "paypal", "machines": maxOrderMachines + 1},
		http.StatusBadRequest)
}
