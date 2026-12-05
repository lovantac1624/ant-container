package main

import (
	"net/http"
	"time"
)

// adminStats feeds the admin page's business dashboard: revenue
// over the ICT day / last 7 days / last 30 days from paid orders,
// how full the machine pool is, and which package sells best. All
// figures derive from the order and key stores the shop already
// keeps — nothing new is persisted.
func (r *relay) adminStats(w http.ResponseWriter, q *http.Request) {
	if !r.adminAuthorized(q) {
		http.Error(w, "publisher key rejected", http.StatusUnauthorized)
		return
	}
	ict := time.FixedZone("ICT", 7*60*60)
	now := time.Now()
	nowICT := now.In(ict)
	dayStart := time.Date(nowICT.Year(), nowICT.Month(), nowICT.Day(), 0, 0, 0, 0, ict)
	weekStart := now.Add(-7 * 24 * time.Hour)
	monthStart := now.Add(-30 * 24 * time.Hour)

	stats := map[string]any{
		"revenueTodayVND": int64(0), "revenueWeekVND": int64(0), "revenueMonthVND": int64(0),
		"revenueMonthUSD": int64(0),
		"ordersPaidTotal": 0, "ordersPaidToday": 0,
	}
	if r.orders != nil {
		r.orders.mu.Lock()
		packageSales := map[string]int{}
		var today, week, month, monthUSD, todayUSD int64
		paidTotal, paidToday := 0, 0
		for _, order := range r.orders.byID {
			if order.Status != orderPaid || order.Refunded || order.PaidAt.IsZero() {
				continue
			}
			paidTotal++
			packageSales[order.PackageLabel]++
			if !order.PaidAt.Before(dayStart) {
				paidToday++
			}
			if order.Gateway == "paypal" {
				if !order.PaidAt.Before(dayStart) {
					todayUSD += order.Amount
				}
				if !order.PaidAt.Before(monthStart) {
					monthUSD += order.Amount
				}
				continue
			}
			if !order.PaidAt.Before(dayStart) {
				today += order.Amount
			}
			if !order.PaidAt.Before(weekStart) {
				week += order.Amount
			}
			if !order.PaidAt.Before(monthStart) {
				month += order.Amount
			}
		}
		r.orders.mu.Unlock()
		topPackage, topCount := "", 0
		for label, count := range packageSales {
			if count > topCount {
				topPackage, topCount = label, count
			}
		}
		stats["revenueTodayVND"] = today
		stats["revenueWeekVND"] = week
		stats["revenueMonthVND"] = month
		stats["revenueMonthUSD"] = monthUSD
		stats["revenueTodayUSD"] = todayUSD
		stats["ordersPaidTotal"] = paidTotal
		stats["ordersPaidToday"] = paidToday
		stats["topPackage"] = topPackage
		stats["topPackageSales"] = topCount
	}

	// Pool occupancy: machines an active key already covers against
	// the whole known pool (the same universe machinesLeftBase uses).
	total := 0
	{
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
		total = len(universe)
	}
	stats["machinesTotal"] = total
	if base := r.machinesLeftBase(); base >= 0 && total > 0 {
		stats["machinesRented"] = total - base
		stats["occupancyPct"] = (total - base) * 100 / total
	} else {
		stats["machinesRented"] = 0
		stats["occupancyPct"] = 0
	}

	expiring := 0
	if r.keys != nil {
		for _, entry := range r.keys.list() {
			if entry.status(now) == "active" && entry.ExpiresAt.Sub(now) < 24*time.Hour {
				expiring++
			}
		}
	}
	stats["keysExpiring24h"] = expiring
	writeJSON(w, http.StatusOK, stats)
}
