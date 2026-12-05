package main

import (
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"sync"
	"testing"
	"time"
)

// fakePayPal implements just enough of the PayPal API for the
// shop flow: token, create, get, capture, webhook verification.
// The test drives each order's state (CREATED → APPROVED →
// COMPLETED) by hand, like a buyer approving on PayPal's page.
type fakePayPal struct {
	mu       sync.Mutex
	orders   map[string]*fakePayPalOrder
	webhooks map[string]string
	seq      int
}

type fakePayPalOrder struct {
	amount string
	status string
}

func (f *fakePayPal) orderJSON(id string, order *fakePayPalOrder) map[string]any {
	out := map[string]any{"id": id, "status": order.status}
	if order.status == "COMPLETED" {
		out["purchase_units"] = []any{map[string]any{
			"payments": map[string]any{
				"captures": []any{map[string]any{
					"id":     "CAP-" + id,
					"status": "COMPLETED",
					"amount": map[string]any{"currency_code": "USD", "value": order.amount},
				}},
			},
		}}
	}
	return out
}

func newFakePayPal(t *testing.T) (*fakePayPal, *httptest.Server) {
	t.Helper()
	f := &fakePayPal{orders: map[string]*fakePayPalOrder{}}
	mux := http.NewServeMux()
	write := func(w http.ResponseWriter, value any) {
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(value)
	}
	mux.HandleFunc("POST /v1/oauth2/token", func(w http.ResponseWriter, q *http.Request) {
		write(w, map[string]any{"access_token": "test-token", "expires_in": 3600})
	})
	mux.HandleFunc("POST /v2/checkout/orders", func(w http.ResponseWriter, q *http.Request) {
		var body struct {
			PurchaseUnits []struct {
				Amount struct {
					Value string `json:"value"`
				} `json:"amount"`
			} `json:"purchase_units"`
		}
		if err := json.NewDecoder(q.Body).Decode(&body); err != nil || len(body.PurchaseUnits) == 0 {
			http.Error(w, "bad order", http.StatusBadRequest)
			return
		}
		f.mu.Lock()
		f.seq++
		id := fmt.Sprintf("PP-%d", f.seq)
		f.orders[id] = &fakePayPalOrder{amount: body.PurchaseUnits[0].Amount.Value, status: "CREATED"}
		f.mu.Unlock()
		write(w, map[string]any{"id": id, "status": "CREATED",
			"links": []any{map[string]any{"rel": "payer-action",
				"href": "https://paypal.example/approve/" + id}}})
	})
	mux.HandleFunc("GET /v2/checkout/orders/{id}", func(w http.ResponseWriter, q *http.Request) {
		f.mu.Lock()
		defer f.mu.Unlock()
		order, ok := f.orders[q.PathValue("id")]
		if !ok {
			http.Error(w, "not found", http.StatusNotFound)
			return
		}
		write(w, f.orderJSON(q.PathValue("id"), order))
	})
	mux.HandleFunc("POST /v2/checkout/orders/{id}/capture", func(w http.ResponseWriter, q *http.Request) {
		f.mu.Lock()
		defer f.mu.Unlock()
		order, ok := f.orders[q.PathValue("id")]
		if !ok {
			http.Error(w, "not found", http.StatusNotFound)
			return
		}
		if order.status == "APPROVED" {
			order.status = "COMPLETED"
		}
		write(w, f.orderJSON(q.PathValue("id"), order))
	})
	mux.HandleFunc("POST /v1/notifications/verify-webhook-signature", func(w http.ResponseWriter, q *http.Request) {
		write(w, map[string]any{"verification_status": "SUCCESS"})
	})
	mux.HandleFunc("GET /v1/notifications/webhooks", func(w http.ResponseWriter, q *http.Request) {
		f.mu.Lock()
		defer f.mu.Unlock()
		hooks := []any{}
		for url, id := range f.webhooks {
			hooks = append(hooks, map[string]any{"id": id, "url": url})
		}
		write(w, map[string]any{"webhooks": hooks})
	})
	mux.HandleFunc("POST /v1/notifications/webhooks", func(w http.ResponseWriter, q *http.Request) {
		var body struct {
			URL string `json:"url"`
		}
		if err := json.NewDecoder(q.Body).Decode(&body); err != nil || body.URL == "" {
			http.Error(w, "bad webhook", http.StatusBadRequest)
			return
		}
		f.mu.Lock()
		f.seq++
		id := fmt.Sprintf("WH-%d", f.seq)
		if f.webhooks == nil {
			f.webhooks = map[string]string{}
		}
		f.webhooks[body.URL] = id
		f.mu.Unlock()
		write(w, map[string]any{"id": id, "url": body.URL})
	})
	server := httptest.NewServer(mux)
	t.Cleanup(server.Close)
	return f, server
}

func (f *fakePayPal) set(id, status, amount string) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if order, ok := f.orders[id]; ok {
		order.status = status
		if amount != "" {
			order.amount = amount
		}
	}
}

func paypalRelay(t *testing.T) (*relay, *fakePayPal, http.Handler) {
	t.Helper()
	fake, server := newFakePayPal(t)
	r := keyRelay(t)
	r.orders = loadOrderStore(filepath.Join(t.TempDir(), "ant-orders.json"))
	r.paypal = &paypalClient{base: server.URL, clientID: "id", secret: "secret",
		webhookID: "WH-1", http: server.Client()}
	r.setPublicURL("https://shop.example")
	t.Setenv("ANT_WEB_SHOP_PACKAGES", "Goi ngay|50000|1|ngay|1|2;Goi gio|5000|1|gio")
	r.packages = parseShopPackages()
	if len(r.packages) != 2 {
		t.Fatalf("packages = %v", r.packages)
	}
	return r, fake, r.handler()
}

func createPayPalOrder(t *testing.T, h http.Handler, pkg string) string {
	t.Helper()
	w := roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": pkg, "gateway": "paypal"}, http.StatusOK)
	body := decodeBody(t, w)
	id, _ := body["id"].(string)
	if id == "" || !strings.Contains(fmt.Sprint(body["checkoutUrl"]), "paypal.example/approve/") {
		t.Fatalf("create response = %v", body)
	}
	if body["amountText"] != "$2.00" {
		t.Fatalf("amountText = %v, want $2.00", body["amountText"])
	}
	return id
}

func orderStatus(t *testing.T, h http.Handler, id string) map[string]any {
	t.Helper()
	w := roomRequest(t, h, "GET", "/api/shop/order/"+id, "", "", nil, http.StatusOK)
	return decodeBody(t, w)
}

// The full international flow: create → buyer approves on PayPal
// → the status poll captures → exactly one key is issued, and
// further polls change nothing.
func TestPayPalOrderFlow(t *testing.T) {
	r, fake, h := paypalRelay(t)
	id := createPayPalOrder(t, h, "p0")
	if got := orderStatus(t, h, id)["status"]; got != "pending" {
		t.Fatalf("before approval: status = %v", got)
	}
	r.orders.mu.Lock()
	paypalID := r.orders.byID[id].PayPalID
	r.orders.mu.Unlock()
	fake.set(paypalID, "APPROVED", "")

	// The buyer page polls every few seconds; the first poll
	// after approval may still sit inside the idle-throttle
	// window, so poll like the page does until it lands.
	var paid map[string]any
	deadline := time.Now().Add(5 * time.Second)
	for time.Now().Before(deadline) {
		paid = orderStatus(t, h, id)
		if paid["status"] == "paid" {
			break
		}
		time.Sleep(250 * time.Millisecond)
	}
	if paid["status"] != "paid" || paid["key"] == "" {
		t.Fatalf("after approval: %v", paid)
	}
	again := orderStatus(t, h, id)
	if again["key"] != paid["key"] {
		t.Fatal("second poll issued a different key")
	}
	r.keys.mu.Lock()
	keyCount := len(r.keys.byID)
	r.keys.mu.Unlock()
	if keyCount != 1 {
		t.Fatalf("keys issued = %d, want exactly 1", keyCount)
	}
}

// A capture for the wrong amount never fulfills the order.
func TestPayPalAmountMismatchStaysPending(t *testing.T) {
	r, fake, h := paypalRelay(t)
	id := createPayPalOrder(t, h, "p0")
	r.orders.mu.Lock()
	paypalID := r.orders.byID[id].PayPalID
	r.orders.mu.Unlock()
	fake.set(paypalID, "APPROVED", "9.99")
	if got := orderStatus(t, h, id)["status"]; got != "pending" {
		t.Fatalf("mismatched capture fulfilled the order: %v", got)
	}
}

// Packages without a USD price cannot be sold through PayPal.
func TestPayPalRejectsPackageWithoutUSD(t *testing.T) {
	_, _, h := paypalRelay(t)
	roomRequest(t, h, "POST", "/api/shop/order", "", "",
		map[string]any{"packageId": "p1", "gateway": "paypal"}, http.StatusBadRequest)
}

// A verified PAYMENT.CAPTURE.COMPLETED webhook fulfills on its
// own, without any polling.
func TestPayPalWebhookFulfills(t *testing.T) {
	r, _, h := paypalRelay(t)
	id := createPayPalOrder(t, h, "p0")
	event := map[string]any{
		"event_type": "PAYMENT.CAPTURE.COMPLETED",
		"resource": map[string]any{
			"custom_id": id,
			"amount":    map[string]any{"currency_code": "USD", "value": "2.00"},
		},
	}
	raw, _ := json.Marshal(event)
	req := httptest.NewRequest("POST", "/api/paypal/webhook", strings.NewReader(string(raw)))
	req.Header.Set("Paypal-Transmission-Id", "t-1")
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	if rec.Code != http.StatusOK {
		t.Fatalf("webhook status = %d (%s)", rec.Code, rec.Body.String())
	}
	if got := orderStatus(t, h, id)["status"]; got != "paid" {
		t.Fatalf("after webhook: status = %v", got)
	}
	_ = r
}

// ensureWebhook creates the webhook once and adopts it on later
// runs instead of piling up duplicates.
func TestPayPalEnsureWebhook(t *testing.T) {
	fake, server := newFakePayPal(t)
	client := &paypalClient{base: server.URL, clientID: "id", secret: "secret", http: server.Client()}
	if err := client.ensureWebhook("https://shop.example/api/paypal/webhook"); err != nil {
		t.Fatal(err)
	}
	if client.webhookID == "" {
		t.Fatal("webhook id not adopted after create")
	}
	first := client.webhookID
	second := &paypalClient{base: server.URL, clientID: "id", secret: "secret", http: server.Client()}
	if err := second.ensureWebhook("https://shop.example/api/paypal/webhook"); err != nil {
		t.Fatal(err)
	}
	if second.webhookID != first {
		t.Fatalf("second run created a new webhook: %s vs %s", second.webhookID, first)
	}
	if len(fake.webhooks) != 1 {
		t.Fatalf("webhooks registered = %d, want 1", len(fake.webhooks))
	}
}

// An order that lapsed past the shop's 15 minutes still earns its
// key when PayPal captured the exact amount inside the grace
// window — approvals outlive the shop's own expiry.
func TestPayPalLateCaptureWithinGraceFulfills(t *testing.T) {
	r, fake, h := paypalRelay(t)
	id := createPayPalOrder(t, h, "p0")
	r.orders.mu.Lock()
	order := r.orders.byID[id]
	paypalID := order.PayPalID
	order.CreatedAt = time.Now().Add(-30 * time.Minute)
	order.Status = orderExpired
	r.orders.mu.Unlock()
	fake.set(paypalID, "APPROVED", "")
	var paid map[string]any
	deadline := time.Now().Add(5 * time.Second)
	for time.Now().Before(deadline) {
		paid = orderStatus(t, h, id)
		if paid["status"] == "paid" {
			break
		}
		time.Sleep(250 * time.Millisecond)
	}
	if paid["status"] != "paid" || paid["key"] == "" {
		t.Fatalf("late capture within grace: %v", paid)
	}
}

// Polling unknown order ids accrues guess-lockout failures; the
// (codeFailLimit+1)-th probe is refused with 429.
func TestShopOrderStatusGuessLockout(t *testing.T) {
	_, _, h := paypalRelay(t)
	for i := 0; i < codeFailLimit; i++ {
		roomRequest(t, h, "GET", "/api/shop/order/UNKNOWN"+fmt.Sprint(i), "", "", nil, http.StatusNotFound)
	}
	roomRequest(t, h, "GET", "/api/shop/order/UNKNOWNX", "", "", nil, http.StatusTooManyRequests)
}
