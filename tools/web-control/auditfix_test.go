package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
	"time"
)

// Peek must work for the keys the shop actually sells: a floating
// key covers the machines it holds, so its holder can watch a busy
// machine of theirs. (claimWatch used to consult only bound
// regions and always refused floating keys.)
func TestWatchFloatingKey(t *testing.T) {
	r := keyRelay(t)
	h := r.handler()
	liveRoom(t, r, h, 1)
	entry, err := r.keys.createFloating(1, "khach shop", time.Hour)
	if err != nil {
		t.Fatal(err)
	}
	if _, ok := r.keys.addAssigned(entry.ID, 1, time.Now()); !ok {
		t.Fatal("assign")
	}
	roomRequest(t, h, "POST", "/api/keys/"+formatKey(entry.Key)+"/watch", "", "",
		map[string]any{"region": 1}, http.StatusOK)
	// A machine the key does not hold stays refused.
	roomRequest(t, h, "POST", "/api/keys/"+formatKey(entry.Key)+"/watch", "", "",
		map[string]any{"region": 2}, http.StatusBadRequest)
}

// A PayOS webhook that lands after the order aged out still
// fulfills inside the grace window when the amount matches — the
// buyer did everything right, just slowly. Past the grace it does
// not fulfill (the payment is journaled for a manual refund
// instead, covered by the paid_unfulfilled record).
func TestPayOSLateWebhookGrace(t *testing.T) {
	r := keyRelay(t)
	r.orders = loadOrderStore(t.TempDir() + "/ant-orders.json")
	r.payos = &payosClient{checksumKey: "test-checksum"}
	r.packages = []shopPackage{{ID: "p0", Label: "Gói ngày", Amount: 50000, Value: 1, Unit: "days"}}
	h := r.handler()

	insert := func(id string, code int64, age time.Duration) {
		order := &shopOrder{ID: id, OrderCode: code, PackageLabel: "Gói ngày",
			Amount: 50000, Machines: 1, Status: orderExpired, DurValue: 1, DurUnit: "days",
			CreatedAt: time.Now().Add(-age)}
		r.orders.mu.Lock()
		r.orders.byID[order.ID] = order
		r.orders.byCode[order.OrderCode] = order
		r.orders.saveLocked()
		r.orders.mu.Unlock()
	}
	sendWebhook := func(code int64) {
		data := map[string]any{
			"orderCode":     json.Number(strconv.FormatInt(code, 10)),
			"amount":        json.Number("50000"),
			"description":   "ANT X",
			"accountNumber": "12345678",
			"reference":     "TF1",
			"paymentLinkId": "link1",
		}
		envelope := map[string]any{"code": "00", "desc": "success", "success": true,
			"data": data, "signature": payosSignature("test-checksum", data)}
		raw, _ := json.Marshal(envelope)
		req := httptest.NewRequest(http.MethodPost, "/api/payos/webhook", bytes.NewReader(raw))
		w := httptest.NewRecorder()
		h.ServeHTTP(w, req)
		if w.Code != http.StatusOK {
			t.Fatalf("webhook: HTTP %d", w.Code)
		}
	}
	statusOf := func(id string) string {
		r.orders.mu.Lock()
		defer r.orders.mu.Unlock()
		return r.orders.byID[id].Status
	}

	insert("LATEOK1234", 515151, orderLifetime+10*time.Minute)
	sendWebhook(515151)
	if got := statusOf("LATEOK1234"); got != orderPaid {
		t.Fatalf("late-but-in-grace order = %s, want paid", got)
	}
	insert("TOOLATE123", 626262, orderLifetime+latePaymentGrace+time.Minute)
	sendWebhook(626262)
	if got := statusOf("TOOLATE123"); got == orderPaid {
		t.Fatal("order past the grace window was fulfilled")
	}
}

// The admin orders tab lists orders, and the refund mark persists
// on the order so a hand-refunded payment stays visibly settled.
func TestAdminOrdersAndRefund(t *testing.T) {
	r := keyRelay(t)
	r.orders = loadOrderStore(t.TempDir() + "/ant-orders.json")
	h := r.handler()
	order := &shopOrder{ID: "ADMINORD01", OrderCode: 777, PackageLabel: "Gói ngày",
		Amount: 15000, Machines: 1, Status: orderExpired, DurValue: 1, DurUnit: "days",
		CreatedAt: time.Now()}
	r.orders.mu.Lock()
	r.orders.byID[order.ID] = order
	r.orders.byCode[order.OrderCode] = order
	r.orders.saveLocked()
	r.orders.mu.Unlock()

	w := roomRequest(t, h, "GET", "/api/admin/orders", r.publisherKey, "", nil, http.StatusOK)
	body := decodeBody(t, w)
	orders := body["orders"].([]any)
	if len(orders) != 1 || orders[0].(map[string]any)["id"] != "ADMINORD01" {
		t.Fatalf("admin orders = %v", body)
	}
	roomRequest(t, h, "POST", "/api/admin/orders/ADMINORD01/refund", r.publisherKey, "",
		map[string]any{"refunded": true}, http.StatusOK)
	r.orders.mu.Lock()
	refunded := r.orders.byID["ADMINORD01"].Refunded
	r.orders.mu.Unlock()
	if !refunded {
		t.Fatal("refund mark did not persist")
	}
	// No admin key, no list.
	roomRequest(t, h, "GET", "/api/admin/orders", "", "", nil, http.StatusUnauthorized)
}

// Self-service extras: a trial issues one short floating key per
// connection per day; key recovery returns a paid order's key by
// order id; the waitlist accepts a contact and surfaces it to the
// admin orders view; problem reports land in the journal.
func TestShopExtras(t *testing.T) {
	r := keyRelay(t)
	r.orders = loadOrderStore(t.TempDir() + "/ant-orders.json")
	r.trials = loadTrialStore(t.TempDir() + "/ant-trials.json")
	r.waitlist = loadWaitlistStore(t.TempDir() + "/ant-waitlist.json")
	r.reportGate = &ipGate{gap: time.Minute}
	r.packages = []shopPackage{{ID: "p0", Label: "Gói ngày", Amount: 15000, Value: 1, Unit: "days"}}
	h := r.handler()

	w := roomRequest(t, h, "POST", "/api/shop/trial", "", "", nil, http.StatusOK)
	trialKey := decodeBody(t, w)["key"].(string)
	if len(r.keys.list()) != 1 {
		t.Fatalf("trial issued %d keys", len(r.keys.list()))
	}
	roomRequest(t, h, "POST", "/api/shop/trial", "", "", nil, http.StatusTooManyRequests)
	_ = trialKey

	order := &shopOrder{ID: "FINDME1234", OrderCode: 313131, PackageLabel: "Gói ngày",
		Amount: 15000, Machines: 1, Status: orderPaid, Key: "ABCD-EFGH-JKLM",
		DurValue: 1, DurUnit: "days", CreatedAt: time.Now()}
	r.orders.mu.Lock()
	r.orders.byID[order.ID] = order
	r.orders.byCode[order.OrderCode] = order
	r.orders.saveLocked()
	r.orders.mu.Unlock()
	w = roomRequest(t, h, "POST", "/api/shop/find-key", "", "",
		map[string]any{"code": "ANT FINDME1234"}, http.StatusOK)
	if got := decodeBody(t, w)["key"]; got != "ABCD-EFGH-JKLM" {
		t.Fatalf("find-key returned %v", got)
	}
	roomRequest(t, h, "POST", "/api/shop/find-key", "", "",
		map[string]any{"code": "NOSUCHORDE"}, http.StatusNotFound)

	roomRequest(t, h, "POST", "/api/shop/waitlist", "", "",
		map[string]any{"contact": "0901234567"}, http.StatusOK)
	w = roomRequest(t, h, "GET", "/api/admin/orders", r.publisherKey, "", nil, http.StatusOK)
	waitlist := decodeBody(t, w)["waitlist"].([]any)
	if len(waitlist) != 1 || waitlist[0].(map[string]any)["contact"] != "0901234567" {
		t.Fatalf("waitlist in admin orders = %v", waitlist)
	}

	roomRequest(t, h, "POST", "/api/report", "", "",
		map[string]any{"text": "máy lag quá"}, http.StatusOK)
	roomRequest(t, h, "POST", "/api/report", "", "",
		map[string]any{"text": ""}, http.StatusBadRequest)
}

// The monitor backup bundle carries the whole sales record for
// off-site keeping, and stays behind the monitor token.
func TestMonitorBackup(t *testing.T) {
	r := keyRelay(t)
	r.orders = loadOrderStore(t.TempDir() + "/ant-orders.json")
	r.monitorToken = "monitor-token-0123456789abcdef"
	h := r.handler()
	if _, err := r.keys.create([]int{1}, "khach", time.Hour); err != nil {
		t.Fatal(err)
	}
	req := httptest.NewRequest(http.MethodGet, "/api/monitor/backup", nil)
	w := httptest.NewRecorder()
	h.ServeHTTP(w, req)
	if w.Code != http.StatusUnauthorized {
		t.Fatalf("backup without token: HTTP %d", w.Code)
	}
	req = httptest.NewRequest(http.MethodGet, "/api/monitor/backup", nil)
	req.Header.Set("Authorization", "Bearer monitor-token-0123456789abcdef")
	w = httptest.NewRecorder()
	h.ServeHTTP(w, req)
	if w.Code != http.StatusOK {
		t.Fatalf("backup with token: HTTP %d", w.Code)
	}
	bundle := decodeBody(t, w)
	if keys, _ := bundle["keys"].(string); !strings.Contains(keys, "khach") {
		t.Fatalf("backup keys payload missing the key: %q", keys)
	}
}
