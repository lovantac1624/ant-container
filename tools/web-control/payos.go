package main

// PayOS (payos.vn) online payments for the public shop: the relay
// creates a VietQR payment link per order, PayOS calls the webhook
// when the money lands, and the webhook issues the buyer's key.
// Credentials come from the environment (ANT_WEB_PAYOS_CLIENT_ID /
// ANT_WEB_PAYOS_API_KEY / ANT_WEB_PAYOS_CHECKSUM_KEY); without them
// the shop stays in chat-to-buy mode and no order endpoints work.

import (
	"bytes"
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"net/http"
	"os"
	"sort"
	"strconv"
	"strings"
	"time"
)

const payosBaseURL = "https://api-merchant.payos.vn"

type payosClient struct {
	clientID    string
	apiKey      string
	checksumKey string
	http        *http.Client
}

func payosFromEnv() *payosClient {
	id := os.Getenv("ANT_WEB_PAYOS_CLIENT_ID")
	key := os.Getenv("ANT_WEB_PAYOS_API_KEY")
	sum := os.Getenv("ANT_WEB_PAYOS_CHECKSUM_KEY")
	if id == "" || key == "" || sum == "" {
		return nil
	}
	return &payosClient{clientID: id, apiKey: key, checksumKey: sum,
		http: &http.Client{Timeout: 15 * time.Second}}
}

// payosValueString renders one value the way PayOS's signer does:
// null becomes empty, numbers plain, strings untouched.
func payosValueString(v any) string {
	switch t := v.(type) {
	case nil:
		return ""
	case string:
		return t
	case json.Number:
		return t.String()
	case bool:
		return strconv.FormatBool(t)
	case float64:
		return strconv.FormatFloat(t, 'f', -1, 64)
	default:
		raw, err := json.Marshal(t)
		if err != nil {
			return ""
		}
		return string(raw)
	}
}

// payosSignature signs a flat object: keys sorted alphabetically,
// "key=value" joined with &, HMAC-SHA256 keyed by the checksum key.
// This is both the webhook verification and the response signature.
func payosSignature(checksumKey string, data map[string]any) string {
	keys := make([]string, 0, len(data))
	for k := range data {
		keys = append(keys, k)
	}
	sort.Strings(keys)
	parts := make([]string, 0, len(keys))
	for _, k := range keys {
		parts = append(parts, k+"="+payosValueString(data[k]))
	}
	mac := hmac.New(sha256.New, []byte(checksumKey))
	mac.Write([]byte(strings.Join(parts, "&")))
	return hex.EncodeToString(mac.Sum(nil))
}

// payosRequestSignature signs a create-payment-link request: only
// five fields, in this fixed order (PayOS's payment-request rule,
// different from the object rule above).
func payosRequestSignature(checksumKey string, amount int64, cancelURL, description string, orderCode int64, returnURL string) string {
	data := fmt.Sprintf("amount=%d&cancelUrl=%s&description=%s&orderCode=%d&returnUrl=%s",
		amount, cancelURL, description, orderCode, returnURL)
	mac := hmac.New(sha256.New, []byte(checksumKey))
	mac.Write([]byte(data))
	return hex.EncodeToString(mac.Sum(nil))
}

type payosPaymentLink struct {
	CheckoutURL   string
	QRCode        string
	PaymentLinkID string
}

func (c *payosClient) createPaymentLink(orderCode, amount int64, description, itemName, returnURL, cancelURL string, expiresAt time.Time) (*payosPaymentLink, error) {
	body := map[string]any{
		"orderCode":   orderCode,
		"amount":      amount,
		"description": description,
		"cancelUrl":   cancelURL,
		"returnUrl":   returnURL,
		"expiredAt":   expiresAt.Unix(),
		"items":       []map[string]any{{"name": itemName, "quantity": 1, "price": amount}},
		"signature": payosRequestSignature(c.checksumKey, amount, cancelURL,
			description, orderCode, returnURL),
	}
	var out struct {
		Code string `json:"code"`
		Desc string `json:"desc"`
		Data struct {
			CheckoutURL   string `json:"checkoutUrl"`
			QRCode        string `json:"qrCode"`
			PaymentLinkID string `json:"paymentLinkId"`
		} `json:"data"`
	}
	if err := c.post("/v2/payment-requests", body, &out); err != nil {
		return nil, err
	}
	if out.Code != "00" || out.Data.CheckoutURL == "" {
		return nil, fmt.Errorf("payos create payment link: code %s (%s)", out.Code, out.Desc)
	}
	return &payosPaymentLink{CheckoutURL: out.Data.CheckoutURL,
		QRCode: out.Data.QRCode, PaymentLinkID: out.Data.PaymentLinkID}, nil
}

// confirmWebhook registers the webhook URL with PayOS so the
// operator does not have to paste it into the dashboard.
func (c *payosClient) confirmWebhook(webhookURL string) error {
	var out struct {
		Code string `json:"code"`
		Desc string `json:"desc"`
	}
	if err := c.post("/confirm-webhook", map[string]any{"webhookUrl": webhookURL}, &out); err != nil {
		return err
	}
	if out.Code != "00" {
		return fmt.Errorf("payos confirm webhook: code %s (%s)", out.Code, out.Desc)
	}
	return nil
}

func (c *payosClient) post(path string, body, out any) error {
	raw, err := json.Marshal(body)
	if err != nil {
		return err
	}
	req, err := http.NewRequest(http.MethodPost, payosBaseURL+path, bytes.NewReader(raw))
	if err != nil {
		return err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("x-client-id", c.clientID)
	req.Header.Set("x-api-key", c.apiKey)
	client := c.http
	if client == nil {
		client = http.DefaultClient
	}
	resp, err := client.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("payos %s: HTTP %d", path, resp.StatusCode)
	}
	return json.NewDecoder(resp.Body).Decode(out)
}
