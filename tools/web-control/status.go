package main

import (
	"net/http"
	"os"
)

// Public shop status: what a prospective buyer may see without any key —
// which machines exist and whether each is free, busy or off, plus the
// shop's own contact/pricing blurb when the operator configured one
// (ANT_WEB_SHOP_TITLE / ANT_WEB_SHOP_CONTACT / ANT_WEB_SHOP_PRICES).
// Region codes, keys and session details never leave through here.
func (r *relay) publicStatus(w http.ResponseWriter, q *http.Request) {
	regions := []map[string]any{}
	if r.regions != nil {
		r.mu.Lock()
		for _, entry := range r.regions.list() {
			state := "off"
			if liveID, ok := r.byCode[entry.Code]; ok {
				if s := r.find(liveID); r.claimable(s) {
					state = "free"
					if s.controller != "" {
						state = "busy"
					}
				}
			}
			regions = append(regions, map[string]any{
				"region": entry.Region, "name": entry.Name, "state": state,
			})
		}
		r.mu.Unlock()
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"regions": regions, "hostOnline": r.hostOnline(),
		"shop": map[string]any{
			"title":   os.Getenv("ANT_WEB_SHOP_TITLE"),
			"contact": os.Getenv("ANT_WEB_SHOP_CONTACT"),
			"prices":  os.Getenv("ANT_WEB_SHOP_PRICES"),
		},
	})
}
