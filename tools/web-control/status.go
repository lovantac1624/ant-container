package main

import (
	"net/http"
	"os"
	"sort"
	"strings"
	"time"
)

// Public shop status: what a prospective buyer may see without any key —
// which machines exist and whether each is free, busy or off, plus the
// shop's own contact/pricing blurb when the operator configured one
// (ANT_WEB_SHOP_TITLE / ANT_WEB_SHOP_CONTACT / ANT_WEB_SHOP_PRICES).
// Region codes, keys and session details never leave through here.
func (r *relay) publicStatus(w http.ResponseWriter, q *http.Request) {
	regions := []map[string]any{}
	// Display truth follows the host link: once a phone that was
	// polling has gone silent past the online window, every machine
	// reads as off — leftover standing sessions exist to survive
	// brief app restarts for claiming, but a dead phone must not
	// advertise free machines.
	gone := r.hostGone()
	r.hostMu.Lock()
	report := r.hostReport
	r.hostMu.Unlock()
	reported := len(report) > 0
	seen := map[int]bool{}
	// Rented machines: an active key covers the machine (bound) or
	// holds it (floating), whether or not its buyer is playing right
	// now — a shopper must see it as spoken for.
	rented := map[int]bool{}
	if r.keys != nil {
		now := time.Now()
		for _, entry := range r.keys.list() {
			if entry.status(now) != "active" {
				continue
			}
			for _, region := range keyRegions(entry) {
				rented[region] = true
			}
		}
	}
	if r.regions != nil {
		r.mu.Lock()
		for _, entry := range r.regions.list() {
			// Once the phone has reported, only its real regions are
			// listed — codes are pre-created for a whole range, and
			// machines the phone does not have are not for rent.
			if reported {
				if _, ok := report[entry.Region]; !ok {
					continue
				}
			}
			state := "off"
			if !gone {
				if liveID, ok := r.byCode[entry.Code]; ok {
					if s := r.find(liveID); r.claimable(s) {
						state = "free"
						if s.controller != "" {
							state = "busy"
						}
					}
				}
				if state != "busy" && rented[entry.Region] {
					state = "rented"
				}
			}
			name := entry.Name
			if rep, ok := report[entry.Region]; ok && rep.Name != "" {
				name = rep.Name
			}
			seen[entry.Region] = true
			regions = append(regions, map[string]any{
				"region": entry.Region, "name": name, "state": state,
			})
		}
		r.mu.Unlock()
	}
	// Regions the phone reported but the registry has no code for yet
	// (never shared) still exist as machines; they rent once sharing
	// assigns a code, so they list as off — unless a key already
	// covers them, which the shopper should see.
	for region, rep := range report {
		if seen[region] {
			continue
		}
		state := "off"
		if !gone && rented[region] {
			state = "rented"
		}
		regions = append(regions, map[string]any{
			"region": region, "name": rep.Name, "state": state,
		})
	}
	sort.Slice(regions, func(i, j int) bool {
		return regions[i]["region"].(int) < regions[j]["region"].(int)
	})
	shop := map[string]any{
		"title":   os.Getenv("ANT_WEB_SHOP_TITLE"),
		"contact": os.Getenv("ANT_WEB_SHOP_CONTACT"),
		// Environment files are single-line, so a price list
		// separates its lines with a literal \n.
		"prices":       strings.ReplaceAll(os.Getenv("ANT_WEB_SHOP_PRICES"), `\n`, "\n"),
		"packages":     r.packages,
		"online":       r.shopEnabled(),
		"paypalOnline": r.paypalEnabled(),
	}
	// How many machines a buyer may still rent: the buy modal caps
	// its machine-count picker at this, and order creation refuses
	// anything beyond it. Omitted while the pool is unknown.
	if left := r.machinesLeft(); left >= 0 {
		shop["machinesLeft"] = left
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"regions": regions, "hostOnline": r.hostOnline(),
		"shop": shop,
	})
}
