package main

// PayPal checkout for international buyers, alongside PayOS for
// Vietnam: the buyer pays by card or PayPal balance on PayPal's
// own page and the same order pipeline issues the key. PayPal
// has no signed-webhook shortcut like PayOS — fulfillment is
// driven by the order's own state: once the buyer approves, the
// server captures through the API (triggered by the buyer page's
// polling and, when a webhook id is configured, by PayPal's
// CHECKOUT.ORDER.APPROVED event), verifies the captured amount,
// and only then issues the key. A verified
// PAYMENT.CAPTURE.COMPLETED webhook is accepted as a second,
// independent trigger. Credentials come from
// ANT_WEB_PAYPAL_CLIENT_ID / ANT_WEB_PAYPAL_SECRET (ant-shop.txt
// on Windows, the VPS config there); ANT_WEB_PAYPAL_SANDBOX=1
// talks to the sandbox while testing.

import (
	"bytes"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"
)

type paypalClient struct {
	base      string
	clientID  string
	secret    string
	webhookID string
	http      *http.Client

	mu       sync.Mutex
	token    string
	tokenExp time.Time
}

func paypalFromEnv() *paypalClient {
	clientID := os.Getenv("ANT_WEB_PAYPAL_CLIENT_ID")
	secret := os.Getenv("ANT_WEB_PAYPAL_SECRET")
	if clientID == "" || secret == "" {
		return nil
	}
	base := "https://api-m.paypal.com"
	if sandbox := os.Getenv("ANT_WEB_PAYPAL_SANDBOX"); sandbox == "1" || strings.EqualFold(sandbox, "true") {
		base = "https://api-m.sandbox.paypal.com"
	}
	return &paypalClient{base: base, clientID: clientID, secret: secret,
		webhookID: os.Getenv("ANT_WEB_PAYPAL_WEBHOOK_ID"),
		http:      &http.Client{Timeout: 20 * time.Second}}
}

func formatUSD(cents int64) string {
	return fmt.Sprintf("$%d.%02d", cents/100, cents%100)
}

func usdValue(cents int64) string {
	return fmt.Sprintf("%d.%02d", cents/100, cents%100)
}

func parseUSDValue(value string) (int64, bool) {
	whole, frac, found := strings.Cut(strings.TrimSpace(value), ".")
	dollars, err := strconv.ParseInt(whole, 10, 64)
	if err != nil || dollars < 0 {
		return 0, false
	}
	cents := dollars * 100
	if found {
		if len(frac) == 1 {
			frac += "0"
		}
		if len(frac) != 2 {
			return 0, false
		}
		f, err := strconv.ParseInt(frac, 10, 64)
		if err != nil {
			return 0, false
		}
		cents += f
	}
	return cents, true
}

func (c *paypalClient) accessToken() (string, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.token != "" && time.Now().Before(c.tokenExp) {
		return c.token, nil
	}
	req, err := http.NewRequest(http.MethodPost, c.base+"/v1/oauth2/token",
		strings.NewReader("grant_type=client_credentials"))
	if err != nil {
		return "", err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	req.Header.Set("Authorization", "Basic "+
		base64.StdEncoding.EncodeToString([]byte(c.clientID+":"+c.secret)))
	resp, err := c.http.Do(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(io.LimitReader(resp.Body, 64<<10))
	if resp.StatusCode != http.StatusOK {
		return "", fmt.Errorf("paypal token: HTTP %d: %s", resp.StatusCode, raw)
	}
	var out struct {
		AccessToken string `json:"access_token"`
		ExpiresIn   int    `json:"expires_in"`
	}
	if err := json.Unmarshal(raw, &out); err != nil || out.AccessToken == "" {
		return "", fmt.Errorf("paypal token: unreadable response")
	}
	c.token = out.AccessToken
	margin := 60 * time.Second
	if out.ExpiresIn <= 120 {
		margin = 0
	}
	c.tokenExp = time.Now().Add(time.Duration(out.ExpiresIn)*time.Second - margin)
	return c.token, nil
}

func (c *paypalClient) call(method, path string, body any, requestID string) (map[string]any, error) {
	token, err := c.accessToken()
	if err != nil {
		return nil, err
	}
	var reader io.Reader
	if body != nil {
		raw, err := json.Marshal(body)
		if err != nil {
			return nil, err
		}
		reader = bytes.NewReader(raw)
	}
	req, err := http.NewRequest(method, c.base+path, reader)
	if err != nil {
		return nil, err
	}
	req.Header.Set("Authorization", "Bearer "+token)
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	if requestID != "" {
		req.Header.Set("PayPal-Request-Id", requestID)
	}
	resp, err := c.http.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(io.LimitReader(resp.Body, 1<<20))
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return nil, fmt.Errorf("paypal %s %s: HTTP %d: %s", method, path, resp.StatusCode, raw)
	}
	if len(raw) == 0 {
		return map[string]any{}, nil
	}
	var out map[string]any
	if err := json.Unmarshal(raw, &out); err != nil {
		return nil, fmt.Errorf("paypal %s %s: unreadable response", method, path)
	}
	return out, nil
}

// createOrder opens a PayPal order for one shop order and returns
// PayPal's order id plus the page the buyer approves payment on.
// custom_id carries our order id so webhook resources map back.
func (c *paypalClient) createOrder(orderID string, cents int64, label, returnURL, cancelURL string) (string, string, error) {
	body := map[string]any{
		"intent": "CAPTURE",
		"purchase_units": []map[string]any{{
			"reference_id": orderID,
			"custom_id":    orderID,
			"description":  label,
			"amount":       map[string]any{"currency_code": "USD", "value": usdValue(cents)},
		}},
		"application_context": map[string]any{
			"brand_name":          "Ant Container",
			"shipping_preference": "NO_SHIPPING",
			"user_action":         "PAY_NOW",
			"return_url":          returnURL,
			"cancel_url":          cancelURL,
		},
	}
	out, err := c.call(http.MethodPost, "/v2/checkout/orders", body, "create-"+orderID)
	if err != nil {
		return "", "", err
	}
	id, _ := out["id"].(string)
	approve := ""
	if links, ok := out["links"].([]any); ok {
		for _, entry := range links {
			link, _ := entry.(map[string]any)
			rel, _ := link["rel"].(string)
			if rel == "payer-action" || rel == "approve" {
				approve, _ = link["href"].(string)
				if rel == "payer-action" {
					break
				}
			}
		}
	}
	if id == "" || approve == "" {
		return "", "", fmt.Errorf("paypal create order: no id/approve link in response")
	}
	return id, approve, nil
}

type paypalOrderState struct {
	Status string
	// Completed capture, when one exists on the order.
	CaptureCents int64
	Captured     bool
}

func paypalStateFromOrder(out map[string]any) paypalOrderState {
	state := paypalOrderState{}
	state.Status, _ = out["status"].(string)
	units, _ := out["purchase_units"].([]any)
	for _, rawUnit := range units {
		unit, _ := rawUnit.(map[string]any)
		payments, _ := unit["payments"].(map[string]any)
		captures, _ := payments["captures"].([]any)
		for _, rawCapture := range captures {
			capture, _ := rawCapture.(map[string]any)
			if status, _ := capture["status"].(string); status != "COMPLETED" {
				continue
			}
			amount, _ := capture["amount"].(map[string]any)
			currency, _ := amount["currency_code"].(string)
			value, _ := amount["value"].(string)
			if currency != "USD" {
				continue
			}
			if cents, ok := parseUSDValue(value); ok {
				state.CaptureCents = cents
				state.Captured = true
			}
		}
	}
	return state
}

func (c *paypalClient) getOrder(id string) (paypalOrderState, error) {
	out, err := c.call(http.MethodGet, "/v2/checkout/orders/"+id, nil, "")
	if err != nil {
		return paypalOrderState{}, err
	}
	return paypalStateFromOrder(out), nil
}

func (c *paypalClient) captureOrder(id, requestID string) (paypalOrderState, error) {
	out, err := c.call(http.MethodPost, "/v2/checkout/orders/"+id+"/capture",
		map[string]any{}, "capture-"+requestID)
	if err != nil {
		return paypalOrderState{}, err
	}
	return paypalStateFromOrder(out), nil
}

// ensureWebhook makes this server's PayPal webhook exist and
// adopts its id for signature verification: an existing webhook
// for the same URL is reused, otherwise one is created through
// the API with the two events fulfillment listens to. It runs
// whenever the public URL is set, so a fresh deployment needs no
// dashboard visit — without it, fulfillment depends on the
// buyer's browser coming back to poll.
func (c *paypalClient) ensureWebhook(webhookURL string) error {
	out, err := c.call(http.MethodGet, "/v1/notifications/webhooks", nil, "")
	if err != nil {
		return err
	}
	if hooks, ok := out["webhooks"].([]any); ok {
		for _, raw := range hooks {
			hook, _ := raw.(map[string]any)
			if url, _ := hook["url"].(string); url == webhookURL {
				if id, _ := hook["id"].(string); id != "" {
					c.webhookID = id
					return nil
				}
			}
		}
	}
	created, err := c.call(http.MethodPost, "/v1/notifications/webhooks", map[string]any{
		"url": webhookURL,
		"event_types": []map[string]any{
			{"name": "CHECKOUT.ORDER.APPROVED"},
			{"name": "PAYMENT.CAPTURE.COMPLETED"},
		},
	}, "")
	if err != nil {
		return err
	}
	id, _ := created["id"].(string)
	if id == "" {
		return fmt.Errorf("paypal create webhook: no id in response")
	}
	c.webhookID = id
	return nil
}

// verifyWebhook asks PayPal itself whether a webhook delivery is
// genuine — the only supported check for PayPal signatures.
func (c *paypalClient) verifyWebhook(q *http.Request, rawBody []byte) (bool, error) {
	var event any
	if err := json.Unmarshal(rawBody, &event); err != nil {
		return false, fmt.Errorf("webhook body is not JSON")
	}
	body := map[string]any{
		"auth_algo":         q.Header.Get("Paypal-Auth-Algo"),
		"cert_url":          q.Header.Get("Paypal-Cert-Url"),
		"transmission_id":   q.Header.Get("Paypal-Transmission-Id"),
		"transmission_sig":  q.Header.Get("Paypal-Transmission-Sig"),
		"transmission_time": q.Header.Get("Paypal-Transmission-Time"),
		"webhook_id":        c.webhookID,
		"webhook_event":     event,
	}
	out, err := c.call(http.MethodPost, "/v1/notifications/verify-webhook-signature", body, "")
	if err != nil {
		return false, err
	}
	status, _ := out["verification_status"].(string)
	return status == "SUCCESS", nil
}

// paypalEnabled reports whether international checkout can run:
// client configured, a public URL for returns, and at least one
// package carrying a USD price.
func (r *relay) paypalEnabled() bool {
	if r.paypal == nil || r.publicURLGet() == "" {
		return false
	}
	for _, pkg := range r.packages {
		if pkg.USD > 0 {
			return true
		}
	}
	return false
}

// advancePayPalOrder moves one pending PayPal order toward
// fulfillment: capture it if the buyer has approved, then issue
// the key when a completed capture for the exact amount exists.
// Called from the buyer page's polling and from webhooks; safe to
// call repeatedly — fulfillment itself is exactly-once.
func (r *relay) advancePayPalOrder(orderID string) {
	if r.paypal == nil {
		return
	}
	// Polls arrive every few seconds; only throttle the idle
	// re-checks (nothing approved yet, or PayPal unreachable) so
	// an approval is captured on the very next poll after it
	// lands, while a created-but-unpaid order costs one API read
	// per throttle window.
	r.paypalMu.Lock()
	if r.paypalChecked == nil {
		r.paypalChecked = make(map[string]time.Time)
	}
	idle := time.Since(r.paypalChecked[orderID]) < 2*time.Second
	r.paypalMu.Unlock()
	if idle {
		return
	}
	stampIdle := func() {
		r.paypalMu.Lock()
		r.paypalChecked[orderID] = time.Now()
		r.paypalMu.Unlock()
	}

	r.orders.mu.Lock()
	order, ok := r.orders.byID[orderID]
	var paypalID string
	var wantCents int64
	// An order that lapsed past its 15 minutes still advances
	// inside the late-payment grace: PayPal approvals outlive the
	// shop's own expiry, and a completed capture for the exact
	// amount has earned its key (the PayOS path treats late
	// transfers the same way).
	if ok && order.Gateway == "paypal" &&
		(order.Status == orderPending ||
			(order.Status == orderExpired && time.Since(order.CreatedAt) <= orderLifetime+latePaymentGrace)) {
		paypalID, wantCents = order.PayPalID, order.Amount
	}
	r.orders.mu.Unlock()
	if paypalID == "" {
		// Not a live PayPal order: drop its throttle entry so the
		// map cannot grow with every order ever created.
		r.paypalMu.Lock()
		delete(r.paypalChecked, orderID)
		r.paypalMu.Unlock()
		return
	}
	state, err := r.paypal.getOrder(paypalID)
	if err != nil {
		log.Printf("paypal order %s: read state: %v", orderID, err)
		stampIdle()
		return
	}
	if state.Status == "APPROVED" {
		state, err = r.paypal.captureOrder(paypalID, orderID)
		if err != nil {
			log.Printf("paypal order %s: capture: %v", orderID, err)
			return
		}
	}
	if state.Status != "COMPLETED" || !state.Captured {
		stampIdle()
		return
	}
	if state.CaptureCents != wantCents {
		log.Printf("paypal order %s: captured %d cents, want %d — not fulfilling",
			orderID, state.CaptureCents, wantCents)
		return
	}
	r.orders.mu.Lock()
	defer r.orders.mu.Unlock()
	order, ok = r.orders.byID[orderID]
	if !ok {
		return
	}
	late := order.Status == orderExpired
	if late {
		order.Status = orderPending
	}
	if err := r.fulfillOrderLocked(order, "PayPal "+order.ID); err != nil {
		log.Printf("paypal order %s: fulfill: %v", orderID, err)
		return
	}
	if late && order.Status == orderPaid {
		r.recordUsage("order_paid_late", map[string]any{"orderId": order.ID, "gateway": "paypal"})
	}
}

// paypalWebhook is the second fulfillment trigger, for setups
// that registered a webhook in the PayPal dashboard (its id in
// ANT_WEB_PAYPAL_WEBHOOK_ID). Without a webhook id the endpoint
// stays off and polling drives everything.
func (r *relay) paypalWebhook(w http.ResponseWriter, q *http.Request) {
	if r.paypal == nil || r.paypal.webhookID == "" {
		writeJSON(w, http.StatusServiceUnavailable, map[string]any{"error": "paypal webhook is not configured"})
		return
	}
	raw, err := io.ReadAll(http.MaxBytesReader(w, q.Body, 256<<10))
	if err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid webhook"})
		return
	}
	verified, err := r.paypal.verifyWebhook(q, raw)
	if err != nil || !verified {
		log.Printf("paypal webhook: verification failed (err=%v)", err)
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid signature"})
		return
	}
	var event struct {
		EventType string         `json:"event_type"`
		Resource  map[string]any `json:"resource"`
	}
	if err := json.Unmarshal(raw, &event); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid webhook"})
		return
	}
	switch event.EventType {
	case "CHECKOUT.ORDER.APPROVED":
		if paypalID, _ := event.Resource["id"].(string); paypalID != "" {
			if order := r.orderByPayPalID(paypalID); order != nil {
				go r.advancePayPalOrder(order.ID)
			}
		}
	case "PAYMENT.CAPTURE.COMPLETED":
		// The capture resource carries our order id in custom_id
		// and the PayPal order id under supplementary_data.
		orderID, _ := event.Resource["custom_id"].(string)
		amount, _ := event.Resource["amount"].(map[string]any)
		currency, _ := amount["currency_code"].(string)
		value, _ := amount["value"].(string)
		cents, ok := parseUSDValue(value)
		if orderID != "" && currency == "USD" && ok {
			r.orders.mu.Lock()
			order, found := r.orders.byID[orderID]
			if found && order.Gateway == "paypal" && order.Amount == cents &&
				(order.Status == orderPending ||
					(order.Status == orderExpired && time.Since(order.CreatedAt) <= orderLifetime+latePaymentGrace)) {
				late := order.Status == orderExpired
				if late {
					order.Status = orderPending
				}
				if err := r.fulfillOrderLocked(order, "PayPal "+order.ID); err != nil {
					log.Printf("paypal webhook fulfill %s: %v", orderID, err)
				} else if late && order.Status == orderPaid {
					r.recordUsage("order_paid_late", map[string]any{"orderId": order.ID, "gateway": "paypal"})
				}
			}
			r.orders.mu.Unlock()
		}
	}
	writeJSON(w, http.StatusOK, map[string]any{"success": true})
}

func (r *relay) orderByPayPalID(paypalID string) *shopOrder {
	r.orders.mu.Lock()
	defer r.orders.mu.Unlock()
	for _, order := range r.orders.byID {
		if order.PayPalID == paypalID {
			return order
		}
	}
	return nil
}
