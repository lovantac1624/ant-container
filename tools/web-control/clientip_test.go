package main

import (
	"net/http"
	"testing"
)

// Behind the cloudflared tunnel every request's RemoteAddr is the
// loopback proxy; the guess lockout must key on the real visitor from
// CF-Connecting-IP there, or all buyers share one failure bucket that
// anyone can poison. A direct (non-loopback) peer must not be able to
// spoof the header.
func TestClientIPBehindTunnel(t *testing.T) {
	req := func(remoteAddr, cfIP string) *http.Request {
		q := &http.Request{RemoteAddr: remoteAddr, Header: http.Header{}}
		if cfIP != "" {
			q.Header.Set("CF-Connecting-IP", cfIP)
		}
		return q
	}
	if got := clientIP(req("127.0.0.1:51000", "203.0.113.7")); got != "203.0.113.7" {
		t.Fatalf("loopback + CF header = %q, want the CF address", got)
	}
	if got := clientIP(req("198.51.100.9:51000", "203.0.113.7")); got != "198.51.100.9" {
		t.Fatalf("direct peer + CF header = %q, want the peer (header untrusted)", got)
	}
	if got := clientIP(req("127.0.0.1:51000", "")); got != "127.0.0.1" {
		t.Fatalf("loopback without header = %q, want 127.0.0.1", got)
	}
	if got := clientIP(req("127.0.0.1:51000", "not-an-ip")); got != "127.0.0.1" {
		t.Fatalf("loopback + garbage header = %q, want 127.0.0.1", got)
	}
}
