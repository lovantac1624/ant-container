package main

import (
	"net/http"
	"testing"
	"time"
)

// Self-service renewal: the buyer pays like a normal purchase, but
// fulfillment extends their existing key — same key string, same
// machines, expiry pushed out — instead of issuing a new key (a
// new key would land on wiped or different machines).
func TestRenewalExtendsExistingKey(t *testing.T) {
	r, fake, h := paypalRelay(t)
	entry, err := r.keys.create([]machineID{mainMachine(1), mainMachine(2)}, "khach quen", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	oldExpiry := entry.ExpiresAt

	// renew-info prices the key by its own machine count.
	w := roomRequest(t, h, "POST", "/api/shop/renew-info", "", "",
		map[string]any{"key": entry.Key}, http.StatusOK)
	info := decodeBody(t, w)
	if info["machines"] != float64(2) || info["status"] != "active" {
		t.Fatalf("renew-info = %v", info)
	}

	// The order carries the renewal and the 2-machine price.
	w = roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p0", "gateway": "paypal", "renewKey": entry.Key}, http.StatusOK)
	body := decodeBody(t, w)
	if body["amountText"] != "$4.00" {
		t.Fatalf("amountText = %v, want $4.00 (2 machines)", body["amountText"])
	}
	id := body["id"].(string)
	r.orders.mu.Lock()
	order := r.orders.byID[id]
	r.orders.mu.Unlock()
	if order.RenewKeyID != entry.ID || order.Machines != 2 {
		t.Fatalf("order renewal = %q / %d machines", order.RenewKeyID, order.Machines)
	}
	fake.set(order.PayPalID, "APPROVED", "")
	var paid map[string]any
	deadline := time.Now().Add(5 * time.Second)
	for time.Now().Before(deadline) {
		paid = orderStatus(t, h, id)
		if paid["status"] == "paid" {
			break
		}
		time.Sleep(250 * time.Millisecond)
	}
	if paid["status"] != "paid" || paid["renewal"] != true || paid["key"] != formatKey(entry.Key) {
		t.Fatalf("paid = %v", paid)
	}
	after, ok := r.keys.get(entry.ID)
	if !ok {
		t.Fatal("key vanished")
	}
	// One day on top of the old expiry (which was in the future).
	if after.ExpiresAt.Before(oldExpiry.Add(23*time.Hour)) || after.ExpiresAt.After(oldExpiry.Add(25*time.Hour)) {
		t.Fatalf("expiry %v, want ~%v + 24h", after.ExpiresAt, oldExpiry)
	}
	if got := len(r.keys.list()); got != 1 {
		t.Fatalf("keys = %d, want still exactly 1 (no new key issued)", got)
	}
}

// An expired key renews back to life; a revoked or unknown key is
// refused at both the info check and order creation.
func TestRenewalKeyStates(t *testing.T) {
	r, _, h := paypalRelay(t)
	expired, err := r.keys.create([]machineID{mainMachine(3)}, "", -time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	w := roomRequest(t, h, "POST", "/api/shop/renew-info", "", "",
		map[string]any{"key": expired.Key}, http.StatusOK)
	if got := decodeBody(t, w)["status"]; got != "expired" {
		t.Fatalf("expired key renew-info status = %v", got)
	}
	roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p0", "gateway": "paypal", "renewKey": expired.Key}, http.StatusOK)

	revoked, err := r.keys.create([]machineID{mainMachine(4)}, "", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	if _, ok := r.keys.revoke(revoked.ID); !ok {
		t.Fatal("revoke")
	}
	roomRequest(t, h, "POST", "/api/shop/renew-info", "", "",
		map[string]any{"key": revoked.Key}, http.StatusForbidden)
	roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p0", "gateway": "paypal", "renewKey": revoked.Key}, http.StatusBadRequest)

	ghost, err := r.keys.create([]machineID{mainMachine(5)}, "", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	if _, ok := r.keys.delete(ghost.ID); !ok {
		t.Fatal("delete")
	}
	roomRequest(t, h, "POST", "/api/shop/renew-info", "", "",
		map[string]any{"key": ghost.Key}, http.StatusNotFound)
	roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p0", "gateway": "paypal", "renewKey": ghost.Key}, http.StatusBadRequest)
}
