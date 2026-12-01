package main

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strconv"
	"testing"
	"time"
)

// The webhook signature is the only thing standing between the
// public internet and free keys: it must accept PayOS's own
// computation and reject any tampering.
func TestPayOSSignatureRoundTripAndTamper(t *testing.T) {
	data := map[string]any{
		"orderCode":           json.Number("123456"),
		"amount":              json.Number("50000"),
		"description":         "ANT ABC123",
		"accountNumber":       "12345678",
		"reference":           "TF230204212323",
		"transactionDateTime": "2023-02-04 18:25:00",
		"currency":            "VND",
		"paymentLinkId":       "124c33293c43417ab7879e14c8d9eb18",
		"counterAccountName":  nil,
	}
	signature := payosSignature("test-checksum", data)
	if signature == "" {
		t.Fatal("empty signature")
	}
	if payosSignature("test-checksum", data) != signature {
		t.Fatal("signature is not deterministic")
	}
	data["amount"] = json.Number("1")
	if payosSignature("test-checksum", data) == signature {
		t.Fatal("tampered amount still verifies")
	}
	if payosSignature("wrong-checksum", data) == signature {
		t.Fatal("wrong checksum key still verifies")
	}
}

// A paid webhook issues exactly one key for the order's machine and
// package duration; PayOS retries and duplicates change nothing.
func TestPayOSWebhookFulfillsOnce(t *testing.T) {
	r := keyRelay(t)
	r.orders = loadOrderStore(t.TempDir() + "/ant-orders.json")
	r.payos = &payosClient{checksumKey: "test-checksum"}
	r.packages = []shopPackage{{ID: "p0", Label: "Gói ngày", Amount: 50000, Value: 1, Unit: "days"}}
	h := r.handler()

	if _, err := r.regions.codeFor(7, ""); err != nil {
		t.Fatalf("register region: %v", err)
	}
	order := &shopOrder{ID: "ORDER12345", OrderCode: 424242, PackageLabel: "Gói ngày",
		Amount: 50000, Region: 7, Status: orderPending, DurValue: 1, DurUnit: "days",
		CreatedAt: time.Now()}
	r.orders.mu.Lock()
	r.orders.byID[order.ID] = order
	r.orders.byCode[order.OrderCode] = order
	r.orders.saveLocked()
	r.orders.mu.Unlock()

	sendWebhook := func(amount int64) *httptest.ResponseRecorder {
		data := map[string]any{
			"orderCode":     json.Number("424242"),
			"amount":        json.Number(strconv.FormatInt(amount, 10)),
			"description":   "ANT ORDER12345",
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
		return w
	}

	// Wrong amount: acknowledged by signature rules but never paid.
	if w := sendWebhook(1); w.Code != http.StatusOK {
		t.Fatalf("wrong-amount webhook: HTTP %d", w.Code)
	}
	if got := len(r.keys.list()); got != 0 {
		t.Fatalf("wrong amount issued %d keys", got)
	}

	// Right amount: one key, order paid, key bound to region 7.
	if w := sendWebhook(50000); w.Code != http.StatusOK {
		t.Fatalf("paid webhook: HTTP %d", w.Code)
	}
	keys := r.keys.list()
	if len(keys) != 1 {
		t.Fatalf("issued %d keys, want 1", len(keys))
	}
	if keys[0].Region != 7 || len(keys[0].Regions) != 1 || keys[0].Regions[0] != 7 {
		t.Fatalf("key regions = %v/%v, want machine 7", keys[0].Region, keys[0].Regions)
	}
	r.orders.mu.Lock()
	paid := r.orders.byID[order.ID]
	r.orders.mu.Unlock()
	if paid.Status != orderPaid || paid.Key != formatKey(keys[0].Key) {
		t.Fatalf("order after payment: status %q key %q", paid.Status, paid.Key)
	}

	// Duplicate delivery: still exactly one key.
	if w := sendWebhook(50000); w.Code != http.StatusOK {
		t.Fatalf("duplicate webhook: HTTP %d", w.Code)
	}
	if got := len(r.keys.list()); got != 1 {
		t.Fatalf("duplicate webhook issued %d keys total", got)
	}

	// The buyer-facing status endpoint reveals the key by order id.
	req := httptest.NewRequest(http.MethodGet, "/api/shop/order/"+order.ID, nil)
	w := httptest.NewRecorder()
	h.ServeHTTP(w, req)
	body := decodeBody(t, w)
	if body["status"] != orderPaid || body["key"] != paid.Key {
		t.Fatalf("order status = %v", body)
	}
}
