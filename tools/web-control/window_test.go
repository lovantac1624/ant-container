package main

import (
	"testing"
	"time"
)

func ictHour(hour int) time.Time {
	return time.Date(2026, 12, 5, hour, 30, 0, 0, time.FixedZone("ICT", 7*60*60))
}

func TestKeyWindowActive(t *testing.T) {
	cases := []struct {
		window string
		hour   int
		want   bool
	}{
		{"", 3, true},        // no window: always usable
		{"7-17", 6, false},   // before the window
		{"7-17", 7, true},    // start inclusive
		{"7-17", 16, true},   // inside
		{"7-17", 17, false},  // end exclusive
		{"22-6", 23, true},   // night window, before midnight
		{"22-6", 5, true},    // night window, after midnight
		{"22-6", 12, false},  // night window, midday
		{"bogus", 3, true},   // unreadable window never blocks
		{"7-7", 7, true},     // degenerate window never blocks
	}
	for _, c := range cases {
		if got := keyWindowActive(c.window, ictHour(c.hour)); got != c.want {
			t.Errorf("keyWindowActive(%q, %dh) = %v, want %v", c.window, c.hour, got, c.want)
		}
	}
}

func TestParseShopPackagesWindow(t *testing.T) {
	t.Setenv("ANT_WEB_SHOP_PACKAGES",
		"Thấp điểm ngày|3000|1|days|1|0.5|7-17;Hỏng|3000|1|days|1|0.5|25-30;Thường|5000|1|hours")
	packages := parseShopPackages()
	if len(packages) != 2 {
		t.Fatalf("got %d packages, want 2 (bad window skipped)", len(packages))
	}
	if packages[0].Window != "7-17" {
		t.Errorf("off-peak package window = %q, want 7-17", packages[0].Window)
	}
	if packages[1].Window != "" {
		t.Errorf("plain package window = %q, want empty", packages[1].Window)
	}
}
