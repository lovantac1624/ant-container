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
	// Display truth follows the host link, per host: once a phone that
	// was polling has gone silent past the online window, ITS machines
	// read as off — leftover standing sessions exist to survive brief
	// app restarts for claiming, but a dead phone must not advertise
	// free machines. Other hosts' machines are unaffected.
	reports := map[string]map[int]hostRegionState{}
	for _, host := range r.hostIDs() {
		r.hostMu.Lock()
		if link := r.hostLinkIf(host); link != nil && len(link.report) > 0 {
			reports[host] = link.report
		}
		r.hostMu.Unlock()
	}
	seen := map[machineID]bool{}
	// Rented machines: an active key covers the machine (bound) or
	// holds it (floating), whether or not its buyer is playing right
	// now — a shopper must see it as spoken for.
	rented := map[machineID]bool{}
	if r.keys != nil {
		now := time.Now()
		for _, entry := range r.keys.list() {
			if entry.status(now) != "active" {
				continue
			}
			for _, machine := range keyMachines(entry) {
				rented[machine] = true
			}
		}
	}
	if r.regions != nil {
		r.mu.Lock()
		for _, entry := range r.regions.list() {
			machine := entry.machine()
			// Once a host has reported, only its real regions are
			// listed — codes are pre-created for a whole range, and
			// machines the phone does not have are not for rent.
			if report, ok := reports[machine.Host]; ok {
				if _, ok := report[machine.Region]; !ok {
					continue
				}
			}
			state := "off"
			if !r.hostGoneFor(machine.Host) {
				if liveID, ok := r.byCode[entry.Code]; ok {
					if s := r.find(liveID); r.claimable(s) {
						state = "free"
						if s.controller != "" {
							state = "busy"
						}
					}
				}
				if state != "busy" && rented[machine] {
					state = "rented"
				}
			}
			name := entry.Name
			if report, ok := reports[machine.Host]; ok {
				if rep, ok := report[machine.Region]; ok && rep.Name != "" {
					name = rep.Name
				}
			}
			seen[machine] = true
			regions = append(regions, map[string]any{
				"region": machine.Region, "host": machine.Host, "name": name, "state": state,
			})
		}
		r.mu.Unlock()
	}
	// Machines a phone reported but the registry has no code for yet
	// (never shared) still exist as machines; they rent once sharing
	// assigns a code, so they list as off — unless a key already
	// covers them, which the shopper should see.
	for host, report := range reports {
		gone := r.hostGoneFor(host)
		for region, rep := range report {
			machine := machineID{Host: host, Region: region}
			if seen[machine] {
				continue
			}
			state := "off"
			if !gone && rented[machine] {
				state = "rented"
			}
			regions = append(regions, map[string]any{
				"region": region, "host": host, "name": rep.Name, "state": state,
			})
		}
	}
	sort.Slice(regions, func(i, j int) bool {
		return machineLess(
			machineID{Host: regions[i]["host"].(string), Region: regions[i]["region"].(int)},
			machineID{Host: regions[j]["host"].(string), Region: regions[j]["region"].(int)})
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
	// The pool is the sum across hosts; the hosts list lets the page
	// say which devices are up when there is more than one.
	hosts := []map[string]any{}
	for _, host := range r.hostIDs() {
		hosts = append(hosts, map[string]any{
			"id": host, "online": r.hostOnlineFor(host),
		})
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"regions": regions, "hostOnline": r.hostOnline(), "hosts": hosts,
		"shop": shop,
	})
}
