package main

// Self-serve shop orders: a buyer picks a package and a machine on
// the public /status page, pays through PayOS, and the webhook
// issues the key. Orders persist next to the executable in
// ant-orders.json; the issued key lives in the normal key store,
// so the admin page manages it like any hand-sold key.

import (
	"crypto/rand"
	"crypto/subtle"
	"encoding/json"
	"fmt"
	"log"
	"math/big"
	"net/http"
	"os"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"
)

// A sellable package, configured with ANT_WEB_SHOP_PACKAGES:
//
//	"Gói ngày|50000|1|ngày;Gói tuần|300000|7|ngày;2 máy ngày|90000|1|ngày|2"
//
// label | amount in VND | duration value | unit (ngày/giờ/phút or
// days/hours/minutes) | machines (optional, default 1) | USD price
// for PayPal (optional, dollars — international buyers only).
// Packages sell floating keys: the buyer rents that many machines,
// assigned from whichever are free when they play. The free-text
// ANT_WEB_SHOP_PRICES stays as the chat-to-buy price list.
type shopPackage struct {
	ID         string  `json:"id"`
	Label      string  `json:"label"`
	Amount     int64   `json:"amount"`
	AmountText string  `json:"amountText"`
	USDText    string  `json:"usdText,omitempty"`
	Value      float64 `json:"-"`
	Unit       string  `json:"-"`
	Machines   int     `json:"machines"`
	USD        int64   `json:"usdCents,omitempty"` // cents; 0 = not sold through PayPal
	// Window, when set ("7-17"), makes the package off-peak: keys
	// issued from it may only be used inside those ICT hours.
	Window string `json:"window,omitempty"`
}

func (p shopPackage) ttl() (time.Duration, bool) {
	switch p.Unit {
	case "days":
		return keyDuration(p.Value, 0, 0)
	case "hours":
		return keyDuration(0, p.Value, 0)
	default:
		return keyDuration(0, 0, p.Value)
	}
}

func parseShopPackages() []shopPackage {
	raw := strings.TrimSpace(os.Getenv("ANT_WEB_SHOP_PACKAGES"))
	if raw == "" {
		return nil
	}
	var packages []shopPackage
	for i, entry := range strings.Split(raw, ";") {
		fields := strings.Split(strings.TrimSpace(entry), "|")
		if len(fields) < 4 || len(fields) > 7 {
			log.Printf("shop package %q: want label|amount|value|unit[|machines[|usd[|window]]], skipped", entry)
			continue
		}
		window := ""
		if len(fields) == 7 && strings.TrimSpace(fields[6]) != "" {
			candidate := strings.TrimSpace(fields[6])
			if _, _, ok := parseKeyWindow(candidate); !ok {
				log.Printf("shop package %q: bad window %q, skipped", entry, candidate)
				continue
			}
			window = candidate
		}
		amount, err := strconv.ParseInt(strings.TrimSpace(fields[1]), 10, 64)
		value, ferr := strconv.ParseFloat(strings.TrimSpace(fields[2]), 64)
		machines := 1
		if len(fields) >= 5 && strings.TrimSpace(fields[4]) != "" {
			if parsed, merr := strconv.Atoi(strings.TrimSpace(fields[4])); merr == nil {
				machines = parsed
			} else {
				machines = 0
			}
		}
		var usdCents int64
		if len(fields) == 6 && strings.TrimSpace(fields[5]) != "" {
			dollars, derr := strconv.ParseFloat(strings.TrimSpace(fields[5]), 64)
			if derr != nil || dollars < 0.5 {
				log.Printf("shop package %q: bad USD price, skipped", entry)
				continue
			}
			usdCents = int64(dollars*100 + 0.5)
		}
		unit := ""
		switch strings.ToLower(strings.TrimSpace(fields[3])) {
		case "ngày", "ngay", "day", "days", "d":
			unit = "days"
		case "giờ", "gio", "hour", "hours", "h":
			unit = "hours"
		case "phút", "phut", "minute", "minutes", "m":
			unit = "minutes"
		}
		label := strings.TrimSpace(fields[0])
		if err != nil || ferr != nil || amount <= 0 || value <= 0 || unit == "" || label == "" || machines < 1 || machines > 64 {
			log.Printf("shop package %q: invalid, skipped", entry)
			continue
		}
		pkg := shopPackage{ID: fmt.Sprintf("p%d", i), Label: label, Amount: amount,
			AmountText: formatVND(amount), Value: value, Unit: unit, Machines: machines,
			USD: usdCents, Window: window}
		if usdCents > 0 {
			pkg.USDText = formatUSD(usdCents)
		}
		if _, ok := pkg.ttl(); !ok {
			log.Printf("shop package %q: duration out of range, skipped", entry)
			continue
		}
		packages = append(packages, pkg)
	}
	return packages
}

func formatVND(amount int64) string {
	digits := strconv.FormatInt(amount, 10)
	var out []byte
	for i, c := range digits {
		if i > 0 && (len(digits)-i)%3 == 0 {
			out = append(out, '.')
		}
		out = append(out, byte(c))
	}
	return string(out) + "đ"
}

const (
	orderPending = "pending"
	orderPaid    = "paid"
	orderExpired = "expired"
	// A pending order is payable for this long (the PayOS link's own
	// expiry matches); afterwards the buyer starts a fresh order.
	orderLifetime = 15 * time.Minute
	// A bank transfer that lands after the order aged out still
	// fulfills inside this grace when the amount matches exactly:
	// the buyer did everything right, just slowly.
	latePaymentGrace = 60 * time.Minute
	// The most machines a single shop order (and its key) may carry.
	maxOrderMachines = 16
)

type shopOrder struct {
	ID           string `json:"id"`
	OrderCode    int64  `json:"orderCode"`
	PackageLabel string `json:"packageLabel"`
	// Gateway is "payos" (Amount in VND) or "paypal" (Amount in
	// USD cents, PayPalID set). Orders written before PayPal
	// existed have it empty and count as PayOS.
	Gateway     string `json:"gateway,omitempty"`
	PayPalID    string `json:"paypalId,omitempty"`
	Amount      int64  `json:"amount"`
	Machines    int    `json:"machines"`
	Status      string `json:"status"`
	CheckoutURL string `json:"checkoutUrl,omitempty"`
	KeyID       string `json:"keyId,omitempty"`
	Key         string `json:"key,omitempty"` // formatted, set when paid
	// RenewKeyID marks a renewal order: fulfillment extends this
	// existing key instead of issuing a new one, so the buyer keeps
	// their machines and game data.
	RenewKeyID string  `json:"renewKeyId,omitempty"`
	DurValue   float64 `json:"durValue"`
	DurUnit    string  `json:"durUnit"`
	// Window is the off-peak usable-hours window copied from the
	// package at order time, so a later config edit cannot change
	// what a paid order delivers.
	Window string `json:"window,omitempty"`
	ClientIP   string  `json:"clientIp,omitempty"`
	// Refunded marks an order whose money the owner has returned
	// by hand (a payment that never earned a key); set from the
	// admin orders tab.
	Refunded  bool      `json:"refunded,omitempty"`
	CreatedAt time.Time `json:"createdAt"`
	PaidAt    time.Time `json:"paidAt,omitempty"`
}

type orderStore struct {
	mu     sync.Mutex
	path   string
	byID   map[string]*shopOrder
	byCode map[int64]*shopOrder
}

func loadOrderStore(path string) *orderStore {
	store := &orderStore{path: path, byID: make(map[string]*shopOrder), byCode: make(map[int64]*shopOrder)}
	raw := readStoreBytes(path)
	if raw == nil {
		return store
	}
	var doc struct {
		Orders []shopOrder `json:"orders"`
	}
	if !unmarshalStore(path, raw, &doc) {
		log.Printf("order store %s unreadable; starting empty", path)
		return store
	}
	for i := range doc.Orders {
		entry := doc.Orders[i]
		store.byID[entry.ID] = &entry
		store.byCode[entry.OrderCode] = &entry
	}
	return store
}

func (s *orderStore) saveLocked() {
	if previous, err := os.ReadFile(s.path); err == nil && len(previous) > 0 {
		_ = os.WriteFile(s.path+".bak", previous, 0o600)
	}
	orders := make([]shopOrder, 0, len(s.byID))
	for _, entry := range s.byID {
		orders = append(orders, *entry)
	}
	sort.Slice(orders, func(i, j int) bool { return orders[i].CreatedAt.Before(orders[j].CreatedAt) })
	raw, err := json.MarshalIndent(map[string]any{"orders": orders}, "", "  ")
	if err != nil {
		return
	}
	if err := writeFileSync(s.path, raw, 0o600); err != nil {
		log.Printf("order store: cannot save %s: %v", s.path, err)
	}
}

func defaultOrderStorePath() string {
	if configured := os.Getenv("ANT_WEB_ORDERS_FILE"); configured != "" {
		return configured
	}
	if exe, err := os.Executable(); err == nil {
		return filepath.Join(filepath.Dir(exe), "ant-orders.json")
	}
	return "ant-orders.json"
}

func newOrderID() string {
	full, err := newKeyString()
	if err != nil || len(full) < 10 {
		return fmt.Sprintf("%d", time.Now().UnixNano())
	}
	return full[:10]
}

func (s *orderStore) newOrderCode() int64 {
	for {
		n, err := rand.Int(rand.Reader, big.NewInt(1000))
		if err != nil {
			return time.Now().UnixMilli()
		}
		code := time.Now().UnixMilli()*1000 + n.Int64()
		if _, taken := s.byCode[code]; !taken {
			return code
		}
	}
}

// shopEnabled reports whether online ordering can run at all.
func (r *relay) shopEnabled() bool {
	return r.payos != nil && len(r.packages) > 0 && r.publicURLGet() != ""
}

// machinesLeftBase counts the machines that exist minus those an
// active key already covers (bound) or holds (floating): the pool
// new sales may draw from, before pending orders are subtracted.
// The machine universe mirrors the public status page: once the
// phone has reported, only its real machines count (registry codes
// are pre-created for a whole range); before any report, the
// registry stands in. It returns -1 when no machine is known at
// all, in which case capacity is not enforced.
func (r *relay) machinesLeftBase() int {
	universe := map[machineID]bool{}
	r.hostMu.Lock()
	reported := false
	for host, link := range r.hosts {
		if len(link.report) > 0 {
			reported = true
		}
		for region := range link.report {
			universe[machineID{Host: host, Region: region}] = true
		}
	}
	r.hostMu.Unlock()
	if !reported && r.regions != nil {
		for _, rc := range r.regions.list() {
			universe[rc.machine()] = true
		}
	}
	if len(universe) == 0 {
		return -1
	}
	left := len(universe)
	if r.keys != nil {
		now := time.Now()
		committed := map[machineID]bool{}
		for _, entry := range r.keys.list() {
			if entry.status(now) != "active" {
				continue
			}
			for _, machine := range keyMachines(entry) {
				if universe[machine] {
					committed[machine] = true
				}
			}
		}
		left -= len(committed)
	}
	if left < 0 {
		left = 0
	}
	return left
}

// machinesLeft is how many more machines the shop may sell right
// now: the unrented pool minus the machines live pending orders
// are about to take. -1 means the pool is unknown (not enforced).
func (r *relay) machinesLeft() int {
	base := r.machinesLeftBase()
	if base < 0 || r.orders == nil {
		return base
	}
	r.orders.mu.Lock()
	defer r.orders.mu.Unlock()
	now := time.Now()
	left := base
	for _, entry := range r.orders.byID {
		// Renewal orders hold no new machines (the key already owns
		// them), so they never shrink the sellable pool.
		if entry.Status == orderPending && entry.RenewKeyID == "" && now.Sub(entry.CreatedAt) <= orderLifetime {
			left -= entry.Machines
		}
	}
	if left < 0 {
		left = 0
	}
	return left
}

func (r *relay) createShopOrder(w http.ResponseWriter, q *http.Request) {
	var body struct {
		PackageID string `json:"packageId"`
		Gateway   string `json:"gateway"`
		Machines  int    `json:"machines"`
		// RenewKey turns the order into a renewal of an existing
		// key: fulfillment extends that key instead of issuing one.
		RenewKey string `json:"renewKey"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	gateway := body.Gateway
	if gateway == "" {
		gateway = "payos"
	}
	if gateway != "payos" && gateway != "paypal" {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "unknown gateway"})
		return
	}
	if (gateway == "payos" && !r.shopEnabled()) || (gateway == "paypal" && !r.paypalEnabled()) {
		writeJSON(w, http.StatusServiceUnavailable, map[string]any{"error": "shop online payment is not configured"})
		return
	}
	var pkg *shopPackage
	for i := range r.packages {
		if r.packages[i].ID == body.PackageID {
			pkg = &r.packages[i]
			break
		}
	}
	if pkg == nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "unknown package"})
		return
	}
	if gateway == "paypal" && pkg.USD <= 0 {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "package has no USD price"})
		return
	}
	// A renewal names the key to extend. It must exist and not be
	// revoked; an expired key is the normal case (extending revives
	// it). The price follows the key's own machine count — the
	// buyer keeps exactly the machines they already rent.
	renewKeyID := ""
	var renewEntry customerKey
	if body.RenewKey != "" {
		if r.keys == nil {
			writeJSON(w, http.StatusBadRequest, map[string]any{"error": "renew key not found"})
			return
		}
		entry, found := r.keys.find(normalizeKey(body.RenewKey))
		if !found {
			writeJSON(w, http.StatusBadRequest, map[string]any{"error": "renew key not found"})
			return
		}
		if entry.Revoked {
			writeJSON(w, http.StatusBadRequest, map[string]any{"error": "renew key revoked"})
			return
		}
		renewKeyID, renewEntry = entry.ID, entry
	}
	// The buyer may pick a different machine count than the
	// package's own: the price scales linearly from the package's
	// per-machine price (a 2-machine day costs exactly two 1-machine
	// days), and the issued key carries the chosen count. A renewal
	// ignores the picker: the key's own count rules.
	machines := pkg.Machines
	if renewKeyID != "" {
		machines = renewEntry.slotCount()
	} else if body.Machines > 0 {
		machines = body.Machines
	}
	if machines < 1 || machines > maxOrderMachines {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid machine count"})
		return
	}
	amount := pkg.Amount * int64(machines) / int64(pkg.Machines)
	usdAmount := pkg.USD * int64(machines) / int64(pkg.Machines)
	if gateway == "paypal" && usdAmount <= 0 {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "package has no USD price"})
		return
	}
	ip := clientIP(q)
	r.orders.mu.Lock()
	// Sweep expired pending orders first: expiry is otherwise lazy
	// (only the polled order ever lapses), so abandoned checkouts
	// would count against the caps forever and lock the buyer out.
	now := time.Now()
	swept := false
	for _, entry := range r.orders.byID {
		if entry.Status == orderPending && now.Sub(entry.CreatedAt) > orderLifetime {
			entry.Status = orderExpired
			swept = true
		}
	}
	if swept {
		r.orders.saveLocked()
	}
	pendingForIP, pendingTotal, pendingMachines := 0, 0, 0
	for _, entry := range r.orders.byID {
		if entry.Status == orderPending {
			pendingTotal++
			if entry.RenewKeyID == "" {
				pendingMachines += entry.Machines
			}
			if entry.ClientIP == ip {
				pendingForIP++
			}
		}
	}
	if pendingForIP >= 5 || pendingTotal >= 300 {
		r.orders.mu.Unlock()
		log.Printf("shop order create refused: too many pending orders (ip %s has %d, total %d)", ip, pendingForIP, pendingTotal)
		writeJSON(w, http.StatusTooManyRequests, map[string]any{"error": "too many pending orders"})
		return
	}
	// Capacity: never sell more machines than remain unrented, so a
	// paid key can always be assigned its machines at once — a buyer
	// must not pay for a machine that may never free up before the
	// key expires. Pending orders (including this buyer's own
	// earlier checkouts) reserve their machines while they await
	// payment. Checked under orders.mu so concurrent checkouts
	// cannot oversell between the count and the insert. Renewals
	// skip the check: the key already owns its machines, so an
	// extension consumes no new capacity.
	if base := r.machinesLeftBase(); renewKeyID == "" && base >= 0 {
		if left := base - pendingMachines; machines > left {
			r.orders.mu.Unlock()
			if left < 0 {
				left = 0
			}
			log.Printf("shop order create refused: %d machines wanted, %d unrented left", machines, left)
			writeJSON(w, http.StatusConflict, map[string]any{"error": "not enough unrented machines", "machinesLeft": left})
			return
		}
	}
	order := &shopOrder{
		ID: r.orders.newOrderIDLocked(), OrderCode: r.orders.newOrderCode(),
		PackageLabel: pkg.Label, Amount: amount, Machines: machines,
		Status: orderPending, Gateway: gateway, RenewKeyID: renewKeyID,
		DurValue: pkg.Value, DurUnit: pkg.Unit, Window: pkg.Window,
		ClientIP: ip, CreatedAt: time.Now(),
	}
	if gateway == "paypal" {
		order.Amount = usdAmount // USD cents from here on
	}
	r.orders.byID[order.ID] = order
	r.orders.byCode[order.OrderCode] = order
	r.orders.saveLocked()
	r.orders.mu.Unlock()

	publicURL := r.publicURLGet()
	returnURL := publicURL + "/status?order=" + order.ID
	var checkoutURL, qrCode string
	var linkErr error
	if gateway == "paypal" {
		var paypalID string
		paypalID, checkoutURL, linkErr = r.paypal.createOrder(order.ID, order.Amount,
			pkg.Label, returnURL, publicURL+"/status")
		if linkErr == nil {
			r.orders.mu.Lock()
			order.PayPalID = paypalID
			r.orders.saveLocked()
			r.orders.mu.Unlock()
		}
	} else {
		var link *payosPaymentLink
		link, linkErr = r.payos.createPaymentLink(order.OrderCode, order.Amount,
			"ANT "+order.ID, pkg.Label, returnURL, publicURL+"/status",
			order.CreatedAt.Add(orderLifetime))
		if linkErr == nil {
			checkoutURL, qrCode = link.CheckoutURL, link.QRCode
		}
	}
	if linkErr != nil {
		log.Printf("shop order %s: create payment link: %v", order.ID, linkErr)
		r.orders.mu.Lock()
		delete(r.orders.byID, order.ID)
		delete(r.orders.byCode, order.OrderCode)
		r.orders.saveLocked()
		r.orders.mu.Unlock()
		writeJSON(w, http.StatusBadGateway, map[string]any{"error": "payment provider unavailable"})
		return
	}
	r.orders.mu.Lock()
	order.CheckoutURL = checkoutURL
	r.orders.saveLocked()
	r.orders.mu.Unlock()
	r.recordUsage("order_created", map[string]any{"order": order.ID, "gateway": gateway,
		"machines": order.Machines, "amount": order.Amount, "package": order.PackageLabel})
	amountText := formatVND(order.Amount)
	if gateway == "paypal" {
		amountText = formatUSD(order.Amount)
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"id": order.ID, "checkoutUrl": checkoutURL, "qrCode": qrCode,
		"amount": order.Amount, "amountText": amountText, "gateway": gateway,
		"expiresAt": order.CreatedAt.Add(orderLifetime).Unix(),
	})
}

// newOrderIDLocked wraps newOrderID with a uniqueness retry; the
// caller holds the store lock.
func (s *orderStore) newOrderIDLocked() string {
	for {
		id := newOrderID()
		if _, taken := s.byID[id]; !taken {
			return id
		}
	}
}

func (r *relay) shopOrderStatus(w http.ResponseWriter, q *http.Request) {
	id := q.PathValue("id")
	// A paid order's status carries the issued key, so unknown
	// ids count toward the same guess lockout as the key/code
	// endpoints. Legitimate polling always names a real order
	// and never accrues failures.
	ip := clientIP(q)
	r.mu.Lock()
	blocked := r.codeFailCount(ip) >= codeFailLimit
	r.mu.Unlock()
	if blocked {
		writeJSON(w, http.StatusTooManyRequests, map[string]any{"error": "too many failed attempts, try again later"})
		return
	}
	// A pending PayPal order advances here: this poll is what
	// captures the payment once the buyer comes back from PayPal.
	r.advancePayPalOrder(id)
	r.orders.mu.Lock()
	order, ok := r.orders.byID[id]
	if ok && order.Status == orderPending && time.Since(order.CreatedAt) > orderLifetime {
		order.Status = orderExpired
		r.orders.saveLocked()
	}
	r.orders.mu.Unlock()
	if !ok {
		r.mu.Lock()
		r.noteCodeFailure(ip)
		r.mu.Unlock()
		writeJSON(w, http.StatusNotFound, map[string]any{"error": "unknown order"})
		return
	}
	amountText := formatVND(order.Amount)
	if order.Gateway == "paypal" {
		amountText = formatUSD(order.Amount)
	}
	out := map[string]any{"status": order.Status, "amount": order.Amount, "amountText": amountText,
		"gateway": order.Gateway, "packageLabel": order.PackageLabel, "machines": order.Machines}
	if order.Status == orderPending {
		out["checkoutUrl"] = order.CheckoutURL
	}
	if order.Status == orderPaid {
		out["key"] = order.Key
		if order.RenewKeyID != "" {
			out["renewal"] = true
			if r.keys != nil {
				if entry, ok := r.keys.get(order.KeyID); ok {
					out["keyExpiresAt"] = entry.ExpiresAt.UnixMilli()
				}
			}
		}
	}
	writeJSON(w, http.StatusOK, out)
}

// shopRenewInfo answers the buy page's renewal form: the buyer
// proves they hold the key (it is the credential), and learns its
// machine count and current expiry so the renewal can be priced
// and confirmed before paying. Expired keys answer normally —
// renewing one is the point — while unknown keys count toward the
// shared guess lockout and revoked keys are refused.
func (r *relay) shopRenewInfo(w http.ResponseWriter, q *http.Request) {
	var body struct {
		Key string `json:"key"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	ip := clientIP(q)
	if r.codeFailCount(ip) >= codeFailLimit {
		writeJSON(w, http.StatusTooManyRequests, map[string]any{"error": "too many failed attempts, try again later"})
		return
	}
	var entry customerKey
	var found bool
	if r.keys != nil && validKeyShape(normalizeKey(body.Key)) {
		entry, found = r.keys.find(normalizeKey(body.Key))
	}
	if !found {
		r.noteCodeFailure(ip)
		writeJSON(w, http.StatusNotFound, map[string]any{"error": "key not found"})
		return
	}
	if entry.Revoked {
		writeJSON(w, http.StatusForbidden, map[string]any{"error": "key revoked"})
		return
	}
	now := time.Now()
	writeJSON(w, http.StatusOK, map[string]any{
		"machines": entry.slotCount(), "status": entry.status(now),
		"expiresAt": entry.ExpiresAt.UnixMilli(), "floating": entry.Floating,
	})
}

// payosWebhook is the money path: PayOS signs every call, and only a
// valid signature with a matching amount fulfills an order — once:
// repeat deliveries answer 200 without issuing a second key.
func (r *relay) payosWebhook(w http.ResponseWriter, q *http.Request) {
	if r.payos == nil {
		writeJSON(w, http.StatusServiceUnavailable, map[string]any{"error": "payos is not configured"})
		return
	}
	decoder := json.NewDecoder(http.MaxBytesReader(w, q.Body, 64<<10))
	decoder.UseNumber()
	var envelope struct {
		Code      string         `json:"code"`
		Desc      string         `json:"desc"`
		Success   bool           `json:"success"`
		Data      map[string]any `json:"data"`
		Signature string         `json:"signature"`
	}
	if err := decoder.Decode(&envelope); err != nil || envelope.Data == nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid webhook"})
		return
	}
	if subtle.ConstantTimeCompare([]byte(payosSignature(r.payos.checksumKey, envelope.Data)), []byte(envelope.Signature)) != 1 {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "invalid signature"})
		return
	}
	// Signed but not a success notice (or PayOS's own test ping,
	// whose order code matches nothing): acknowledge and move on.
	if envelope.Code == "00" && envelope.Success {
		if err := r.fulfillFromWebhook(envelope.Data); err != nil {
			log.Printf("payos webhook fulfill: %v", err)
			writeJSON(w, http.StatusInternalServerError, map[string]any{"error": "fulfillment failed"})
			return
		}
	}
	writeJSON(w, http.StatusOK, map[string]any{"success": true})
}

func (r *relay) fulfillFromWebhook(data map[string]any) error {
	codeNumber, ok := data["orderCode"].(json.Number)
	if !ok {
		return nil
	}
	orderCode, err := codeNumber.Int64()
	if err != nil {
		return nil
	}
	amountNumber, _ := data["amount"].(json.Number)
	amount, _ := amountNumber.Int64()

	// The store lock is held across key creation so two webhook
	// deliveries racing each other can never issue two keys: the
	// second one observes the paid state. Lock order is always
	// orders → keys; nothing takes them the other way.
	r.orders.mu.Lock()
	defer r.orders.mu.Unlock()
	order, found := r.orders.byCode[orderCode]
	if !found || order.Status == orderPaid {
		return nil
	}
	if amount != order.Amount {
		// Real money moved but not the ordered amount (a buyer can
		// edit the amount in their banking app): never fulfills,
		// but it must not vanish into a log line either — the
		// journal entry is how the owner finds it for a refund.
		log.Printf("payos webhook: order %s amount mismatch (%d vs %d)", order.ID, amount, order.Amount)
		r.recordUsage("paid_unfulfilled", map[string]any{
			"orderId": order.ID, "gateway": "payos", "reason": "amount_mismatch",
			"amount": amount, "expected": order.Amount,
		})
		return nil
	}
	if order.Status != orderPending {
		// The order aged out before the transfer landed. Inside a
		// grace window the exact-amount payment still earns its
		// key — the buyer did everything right, just slowly.
		// Beyond it, journal the payment for a manual refund.
		if time.Since(order.CreatedAt) <= orderLifetime+latePaymentGrace {
			order.Status = orderPending
			if err := r.fulfillOrderLocked(order, "PayOS "+order.ID+" (late)"); err != nil {
				return err
			}
			r.recordUsage("order_paid_late", map[string]any{"orderId": order.ID, "gateway": "payos"})
			return nil
		}
		log.Printf("payos webhook: order %s paid too late (status %s)", order.ID, order.Status)
		r.recordUsage("paid_unfulfilled", map[string]any{
			"orderId": order.ID, "gateway": "payos", "reason": "too_late",
			"amount": amount, "expected": order.Amount,
		})
		return nil
	}
	return r.fulfillOrderLocked(order, "PayOS "+order.ID)
}

// fulfillOrderLocked issues the floating key for a paid order and
// marks it paid. The caller holds the orders lock and has already
// verified the money; the pending check makes fulfillment
// exactly-once across webhook retries, polling and captures
// racing each other.
func (r *relay) fulfillOrderLocked(order *shopOrder, note string) error {
	if order.Status != orderPending {
		return nil
	}
	pkg := shopPackage{Value: order.DurValue, Unit: order.DurUnit}
	ttl, ok := pkg.ttl()
	if !ok {
		return fmt.Errorf("order %s: stored duration invalid", order.ID)
	}
	// A renewal extends the buyer's existing key: same key, same
	// machines, same game data, more time. If that key vanished or
	// was revoked between checkout and payment, fall through and
	// issue a fresh key so the buyer still gets what they paid for.
	if order.RenewKeyID != "" && r.keys != nil {
		if entry, found := r.keys.get(order.RenewKeyID); found && !entry.Revoked {
			extended, _ := r.keys.extend(order.RenewKeyID, ttl)
			order.Status = orderPaid
			order.KeyID = extended.ID
			order.Key = formatKey(extended.Key)
			order.PaidAt = time.Now()
			r.orders.saveLocked()
			if extended.status(time.Now()) == "active" {
				// Call off any cleanup wipe the expiry sweep
				// queued for this key's machines, like an admin
				// extend does. Off-lock: fulfillment holds the
				// orders lock, the wipe state sits under r.mu,
				// and the two never nest.
				go func(entry customerKey) {
					r.mu.Lock()
					r.cancelCleanupWipesLocked(entry)
					r.mu.Unlock()
				}(extended)
			}
			r.recordUsage("order_paid", map[string]any{"order": order.ID, "gateway": order.Gateway,
				"machines": order.Machines, "amount": order.Amount, "key": extended.Key, "renewal": true})
			return nil
		}
		log.Printf("shop order %s: renewal key %s gone or revoked at fulfillment, issuing a fresh key", order.ID, order.RenewKeyID)
	}
	created, err := r.keys.createFloatingWindow(order.Machines, note, ttl, order.Window)
	if err != nil {
		return err
	}
	order.Status = orderPaid
	order.KeyID = created.ID
	order.Key = formatKey(created.Key)
	order.PaidAt = time.Now()
	r.orders.saveLocked()
	r.recordUsage("order_paid", map[string]any{"order": order.ID, "gateway": order.Gateway,
		"machines": order.Machines, "amount": order.Amount, "key": created.Key})
	return nil
}

// adminOrders feeds the admin page's orders tab: recent orders
// (newest first) plus the journal's paid-but-unfulfilled payments,
// so money that arrived without earning a key is visible — and
// markable as refunded — instead of living only in the server log.
func (r *relay) adminOrders(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	type orderView struct {
		ID           string `json:"id"`
		Gateway      string `json:"gateway"`
		PackageLabel string `json:"packageLabel"`
		Amount       int64  `json:"amount"`
		AmountText   string `json:"amountText"`
		Machines     int    `json:"machines"`
		Status       string `json:"status"`
		Renewal      bool   `json:"renewal,omitempty"`
		Key          string `json:"key,omitempty"`
		Refunded     bool   `json:"refunded,omitempty"`
		CreatedAt    int64  `json:"createdAt"`
		PaidAt       int64  `json:"paidAt,omitempty"`
	}
	views := []orderView{}
	if r.orders != nil {
		r.orders.mu.Lock()
		sorted := make([]*shopOrder, 0, len(r.orders.byID))
		for _, order := range r.orders.byID {
			sorted = append(sorted, order)
		}
		sort.Slice(sorted, func(i, j int) bool { return sorted[i].CreatedAt.After(sorted[j].CreatedAt) })
		for _, order := range sorted {
			if len(views) >= 100 {
				break
			}
			gateway := order.Gateway
			if gateway == "" {
				gateway = "payos"
			}
			amountText := formatVND(order.Amount)
			if gateway == "paypal" {
				amountText = formatUSD(order.Amount)
			}
			view := orderView{
				ID: order.ID, Gateway: gateway, PackageLabel: order.PackageLabel,
				Amount: order.Amount, AmountText: amountText, Machines: order.Machines,
				Status: order.Status, Renewal: order.RenewKeyID != "", Key: order.Key,
				Refunded: order.Refunded, CreatedAt: order.CreatedAt.UnixMilli(),
			}
			if !order.PaidAt.IsZero() {
				view.PaidAt = order.PaidAt.UnixMilli()
			}
			views = append(views, view)
		}
		r.orders.mu.Unlock()
	}
	unfulfilled := []map[string]any{}
	for _, entry := range r.recentUsage(1000) {
		if entry["event"] == "paid_unfulfilled" {
			unfulfilled = append(unfulfilled, entry)
		}
	}
	waitlist := []waitlistEntry{}
	if r.waitlist != nil {
		r.waitlist.mu.Lock()
		waitlist = append(waitlist, r.waitlist.Entries...)
		r.waitlist.mu.Unlock()
	}
	writeJSON(w, http.StatusOK, map[string]any{"orders": views, "unfulfilled": unfulfilled, "waitlist": waitlist})
}

// adminOrderRefund marks (or unmarks) an order as refunded by
// hand — the closing step for a paid-but-unfulfilled payment once
// the owner has returned the money outside the shop.
func (r *relay) adminOrderRefund(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	var body struct {
		Refunded bool `json:"refunded"`
	}
	if !decodeJSON(w, q, &body) {
		return
	}
	id := q.PathValue("id")
	r.orders.mu.Lock()
	order, ok := r.orders.byID[id]
	if ok {
		order.Refunded = body.Refunded
		r.orders.saveLocked()
	}
	r.orders.mu.Unlock()
	if !ok {
		writeJSON(w, http.StatusNotFound, map[string]any{"error": "unknown order"})
		return
	}
	r.recordUsage("order_refund_marked", map[string]any{"orderId": id, "refunded": body.Refunded})
	writeJSON(w, http.StatusOK, map[string]any{"refunded": body.Refunded})
}
