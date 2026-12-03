package vn.antcontainer.auto

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import hieu9779.automate.core.detection.model.GrayImage

/**
 * READ-ONLY daily-quest panel scan — M1 port of the navigation and
 * scanning parts of `~/workspace/vmos-auto/engine.py`.
 *
 * It opens the Daily Quest panel, reads the points counter and walks the
 * quest list counting rows by their Claim/Go buttons. It NEVER taps a Claim
 * button and NEVER taps a quest's Go button; the only inputs are the
 * bottom-bar quests button, the Daily tab, list scrolls and the panel's
 * own back arrow.
 *
 * Phase B (after the first live test on the Vietnamese UI): the English
 * anchors copied from the VMOS build do NOT describe the VN panel (the EN
 * pts_label even false-matched a nest element), so panel verification,
 * points reading and row detection now run on the harvested VN templates
 * (`*_vn.png` in templates_vn, written by harvest mode) whenever they
 * exist, with the EN templates as logged provisional fallbacks. Geometry
 * is the VN layout measured on the real 720x1600 frame: quests button
 * (283, h-35), Daily tab center (326, 89), panel back arrow (48, 50),
 * points number at the absolute rect (300,360)-(384,402), row buttons in
 * x 460..700 from list top y=330.
 *
 * Phase E (after probe crops exported from the live panel): the template
 * harvested as pts_label_vn.png does NOT contain the points label — it
 * contains the chest milestone numbers ("30", "60", …). It is still a
 * valid, stable panel landmark, so it is kept as the PANEL ANCHOR; the
 * points value itself (yellow digits after "Điểm N.Vụ Hằng Ngày:") is
 * read from the absolute rect above. The real points label text is
 * harvested separately as pts_text_vn.png.
 *
 * Phase F (pixel-level re-measurement of the exported probe crop
 * probe_a.png, frame-native pixels): the phase-E points rect was ~20 px
 * too far right — the label ink ends at x≈295, a single "0" spans
 * x≈305..325 (luma>110 core 307..318, y 368..384) and the "R" of
 * "Reset" starts at x≈386 — so the rect is (300,360)-(384,402). The
 * digits are saturated yellow ((235,210,3), blue ≈ 0): readNumber's
 * mask is now an explicit luma threshold (see AutoVision) and sliver
 * components are dropped. Row counting no longer estimates the scroll
 * shift from button-band alignment (ambiguous at the ~131 px row
 * pitch); the shift is MEASURED per scroll by template-matching a
 * content strip of the pre-scroll frame in the post-scroll frame.
 *
 * Phase G (live-rig log evidence): the phase-F strip (0,560,720,120)
 * was too short and too generic — it matched spuriously at conf
 * 0.76-0.79 at impossible positions (including BELOW its origin,
 * which an upward scroll cannot produce), so most transitions fell
 * back to the nominal shift and estRows still undercounted (23-25 for
 * a true 34 buttons). The strip is now (0,880,720,200) — ~1.5 rows
 * including quest title text and the left icon column — the search is
 * restricted to the y-window an upward scroll can actually reach, and
 * a measured shift is accepted only at conf >= 0.85 with the shift in
 * [80, 1300] reference px.
 *
 * Phase H (M2 phase A): row identification for the top-down run model
 * (DESIGN 2.3, Joshua 2026-12-03). [detectBands] finds the quest rows
 * STRUCTURALLY — green "Tới" / gold "Nhận" button bands in the button
 * column, the same HSV test the harvest uses — because a row's button
 * band is the one stable per-row landmark (the old fixed-grid title
 * crops caught the title line or the reward line depending on the
 * scroll phase). [identifyRows] then names each band by matching its
 * BAND-RELATIVE title crop (rect (48, bandTop+2, 320, 30) reference
 * geometry, see [titleRectFor]) against the harvest-v2 row-title
 * templates (templates_vn/rowtitles/rt_<seq>.png); the seq maps to a
 * catalog quest via [QuestCatalog]'s verified template-file mapping
 * (VIDEO_FINDINGS; the catalog file order is alphabetical, NOT panel
 * order).
 *
 * Phase I (M2 phase B): the engine gains [returnToPanel] — the way
 * back from a quest handler's destination screen to the verified
 * daily panel (back-arrow taps until the anchors verify, full
 * [openDailyPanel] as fallback). The handlers themselves live in
 * QuestHandlers.kt; the run loop in AntAutoScanActivity wires Go
 * taps, handlers, panel return and the claim path together.
 */
class DailyScanEngine(
    private val driver: AntDriver,
    private val store: TemplateStore,
    private val log: (String) -> Unit
) {

    /** One detected quest-row action button on one screen. */
    data class RowHit(val kind: String, val centerX: Int, val centerY: Int, val confidence: Float)

    /** All row buttons detected on one list screen. */
    data class ScreenScan(val index: Int, val rows: List<RowHit>) {
        val claimCount: Int get() = rows.count { it.kind == KIND_CLAIM }
        val goCount: Int get() = rows.count { it.kind == KIND_GO }
    }

    data class ScanReport(
        val points: Int?,
        val pointsScore: Float,
        val screens: List<ScreenScan>,
        val totalRowHits: Int,
        val estimatedTotalRows: Int,
        val claimRows: Int,
        val goRows: Int,
        val scrollsUsed: Int,
        val aborted: Boolean,
        val abortReason: String?
    ) {
        fun summaryLine(): String =
            "points=${points ?: "?"} pointsScore=${fmt(pointsScore)} screens=${screens.size} " +
                "rowHits=$totalRowHits estRows=$estimatedTotalRows claim=$claimRows go=$goRows " +
                "scrolls=$scrollsUsed aborted=$aborted" + (abortReason?.let { " reason=$it" } ?: "")
    }

    private class ScanAbort(reason: String) : Exception(reason)

    // -- templates ---------------------------------------------------------------

    private var claimTpl: GrayImage? = null
    private var goTpl: GrayImage? = null

    /**
     * Panel anchor template (file pts_label_vn.png). Despite the file
     * name, the crop holds the chest milestone numbers, not the points
     * label — probe exports proved it. It is a stable panel landmark and
     * is used ONLY to verify the panel is open, never to locate the
     * points digits (those live at an absolute rect; see readPoints).
     */
    private var panelAnchorTpl: GrayImage? = null
    private var panelTopTpl: GrayImage? = null
    private var tabDailyTpl: GrayImage? = null

    private var templatesLoaded = false
    private var templatesOk = false

    /** True when both row-button templates resolved to harvested VN crops. */
    private var buttonsVn = false

    private fun loadTemplates(): Boolean {
        if (templatesLoaded) return templatesOk
        templatesLoaded = true
        AutoVision.initialize()
        panelAnchorTpl = loadPreferred("pts_label_vn.png", "pts_label.png", "panel anchor (milestone numbers)")
        tabDailyTpl = loadPreferred("tab_daily_vn.png", "tab_daily.png", "daily tab anchor")
        goTpl = loadPreferred("go_btn_vn.png", "go_btn.png", "go button")
        claimTpl = loadPreferred("claim_btn_vn.png", "claim_btn.png", "claim button")
        buttonsVn = store.hasExternal("go_btn_vn.png") && store.hasExternal("claim_btn_vn.png")
        log(
            if (buttonsVn) "row buttons: VN template set (go_btn_vn + claim_btn_vn)"
            else "row buttons: VN set incomplete — EN buttons in use are PROVISIONAL"
        )
        panelTopTpl = store.load("panel_top.png")
        // Loaded and logged for the future safety gate; unused by the scan.
        store.load("gem_icon.png")
        val glyphCount = store.loadDigitGlyphs()
        log("digit glyphs loaded: $glyphCount (need 10 for read_points)")
        templatesOk = claimTpl != null && goTpl != null && panelAnchorTpl != null
        if (!templatesOk) log("FATAL: claim/go/pts template missing from every source — scan cannot run")
        return templatesOk
    }

    /**
     * Loads [vnName] (harvested) when present; otherwise falls back to the
     * bundled EN [enName] with a logged warning — EN matches against the VN
     * UI are provisional until the follow-up scan validates the VN crops.
     */
    private fun loadPreferred(vnName: String, enName: String, role: String): GrayImage? {
        if (store.hasExternal(vnName)) {
            val g = store.load(vnName)
            if (g != null) return g
            log("$role: harvested $vnName failed to decode — falling back to EN $enName")
        } else {
            log("WARNING: $role template $vnName not harvested yet — using EN $enName (provisional)")
        }
        return store.load(enName)
    }

    // -- geometry (VN layout measured on the 720x1600 frame) -----------------

    private fun questsButton(w: Int, h: Int) = Pair(283 * w / REF_W, h - 35)
    private fun dailyTab(w: Int) = Pair(326 * w / REF_W, 89)
    private fun backArrow(w: Int) = Pair(48 * w / REF_W, 50)
    private fun buttonRoi(w: Int, h: Int) = Rect(460 * w / REF_W, LIST_TOP, minOf(700 * w / REF_W, w), h)

    // -- panel anchors ---------------------------------------------------------------

    /**
     * Checks the panel anchors and logs each one's outcome, including the
     * best sub-threshold score on a miss. The panel counts as open when a
     * PRIMARY anchor matches: pts_label_vn (the milestone-numbers panel
     * anchor — see panelAnchorTpl) or tab_daily_vn (whichever template
     * each slot resolved to — VN preferred, EN provisional). The
     * EN panel_top is logged as a diagnostic only and never opens the gate:
     * on the VN panel it matches nothing, and EN anchors have already
     * false-matched nest elements once.
     */
    fun panelAnchors(gray: GrayImage): Map<String, AutoVision.Match?> {
        val w = gray.width
        val h = gray.height
        val out = LinkedHashMap<String, AutoVision.Match?>()
        out["pts_label_vn"] = matchLogged("pts_label_vn", gray, panelAnchorTpl, Rect(0, 100, w, minOf(h, 760)))
        out["tab_daily_vn"] = matchLogged("tab_daily_vn", gray, tabDailyTpl, Rect(120, 30, w - 40, minOf(h, 240)))
        out["panel_top"] = matchLogged("panel_top(en-diag)", gray, panelTopTpl, Rect(80, 30, w - 40, minOf(h, 480)))
        return out
    }

    private fun matchLogged(name: String, gray: GrayImage, tpl: GrayImage?, roi: Rect): AutoVision.Match? {
        if (tpl == null) {
            log("anchor $name: template not loaded")
            return null
        }
        val best = AutoVision.findBest(gray, tpl, roi)
        if (best == null) {
            log("anchor $name: no candidate in roi $roi (template ${tpl.width}x${tpl.height} larger than roi?)")
            return null
        }
        if (best.confidence < ANCHOR_THRESHOLD) {
            log("anchor $name: best ${fmt(best.confidence)} at (${best.x},${best.y}) < $ANCHOR_THRESHOLD")
            return null
        }
        log("anchor $name: MATCH conf=${fmt(best.confidence)} at (${best.x},${best.y}) size=${best.tplWidth}x${best.tplHeight}")
        return best
    }

    fun isPanelOpen(gray: GrayImage): Boolean {
        val anchors = panelAnchors(gray)
        return anchors["pts_label_vn"] != null || anchors["tab_daily_vn"] != null
    }

    // -- navigation --------------------------------------------------------------------

    /**
     * Port of engine.open_daily_panel (+ scroll_top's reopen-to-top trick):
     * if the panel is already open, close it first so the fresh open starts
     * at the top of the list; then tap the bottom-bar quests button, verify
     * via anchors, and fall back to the Daily tab tap. Throws on failure.
     */
    fun openDailyPanel(): Bitmap {
        loadTemplates()
        var img = driver.shot()
        var gray = AutoVision.toGray(img)
        if (isPanelOpen(gray)) {
            log("panel already open; closing it so the reopen starts at the list top")
            val (ax, ay) = backArrow(gray.width)
            driver.tap(ax, ay)
            SystemClock.sleep(BACK_WAIT_MS)
            img = driver.shot()
            gray = AutoVision.toGray(img)
            if (isPanelOpen(gray)) {
                log("panel still open after back-arrow tap; scanning from the current scroll position")
                noteFrame(img)
                return img
            }
        }
        val (qx, qy) = questsButton(gray.width, gray.height)
        log("tapping bottom-bar quests button at ($qx,$qy)")
        driver.tap(qx, qy)
        SystemClock.sleep(OPEN_WAIT_MS)
        img = driver.shot()
        gray = AutoVision.toGray(img)
        if (!isPanelOpen(gray)) {
            val (tx, ty) = dailyTab(gray.width)
            log("panel not detected after quests tap; tapping Daily tab at ($tx,$ty)")
            driver.tap(tx, ty)
            SystemClock.sleep(TAB_WAIT_MS)
            img = driver.shot()
            gray = AutoVision.toGray(img)
        }
        if (!isPanelOpen(gray)) {
            throw ScanAbort("could not open Daily Quest panel: no anchor matched after quests + tab taps")
        }
        log("daily panel open")
        noteFrame(img)
        return img
    }

    /** One forward scroll of the quest list (the driver's strengthened profile). */
    fun swipeListUp() {
        log("scroll list (driver.scrollList)")
        driver.scrollList()
    }

    private var lastFrameW = REF_W
    private var lastFrameH = REF_H
    private fun noteFrame(img: Bitmap) {
        lastFrameW = img.width
        lastFrameH = img.height
    }

    /**
     * Best-effort panel close via the panel's own back arrow at (48, 50) —
     * KEYCODE_BACK does not close game panels reliably, so it is kept as a
     * single last resort when the arrow taps leave the panel open. Never
     * fights an interlock stop.
     */
    fun closePanel() {
        try {
            var img = driver.shot()
            noteFrame(img)
            var gray = AutoVision.toGray(img)
            var taps = 0
            while (isPanelOpen(gray) && taps < 2) {
                val (ax, ay) = backArrow(gray.width)
                log("closing panel via back-arrow tap at ($ax,$ay) (${taps + 1})")
                driver.tap(ax, ay)
                taps++
                SystemClock.sleep(BACK_WAIT_MS)
                img = driver.shot()
                noteFrame(img)
                gray = AutoVision.toGray(img)
            }
            if (isPanelOpen(gray)) {
                log("closePanel: back-arrow taps left the panel open; last-resort KEYCODE_BACK")
                driver.back()
                SystemClock.sleep(BACK_WAIT_MS)
                img = driver.shot()
                noteFrame(img)
                gray = AutoVision.toGray(img)
            }
            log(if (isPanelOpen(gray)) "closePanel: panel STILL open after $taps arrow taps + 1 Back" else "closePanel: panel closed")
        } catch (error: Throwable) {
            log("closePanel: stopped (${error.javaClass.simpleName}: ${error.message})")
        }
    }

    /**
     * Returns to the Daily Quest panel from wherever a quest handler
     * left the game (M2 phase B; the Python handlers' back_to_panel,
     * which was open_daily_panel, split into a cheap path and the full
     * flow). If the panel already verifies, done. Otherwise tap the
     * panel back-arrow position (48,50) up to [RETURN_MAX_BACK_TAPS]
     * times, checking the anchors after each tap and stopping early
     * when a tap changes nothing — a root screen (nest), where more
     * back taps could only open unrelated UI. Last resort is the full
     * [openDailyPanel] flow (quests button / Daily tab). Returns
     * whether the panel verifies open at the end. Interlock refusals
     * from the driver propagate to the caller.
     */
    fun returnToPanel(): Boolean {
        loadTemplates()
        var img = driver.shot()
        noteFrame(img)
        var gray = AutoVision.toGray(img)
        if (isPanelOpen(gray)) {
            log("returnToPanel: panel already open")
            return true
        }
        val (ax, ay) = backArrow(gray.width)
        var taps = 0
        while (taps < RETURN_MAX_BACK_TAPS) {
            val prevGray = gray
            log("returnToPanel: back-arrow tap ${taps + 1}/$RETURN_MAX_BACK_TAPS at ($ax,$ay)")
            driver.tap(ax, ay)
            taps++
            SystemClock.sleep(BACK_WAIT_MS)
            img = driver.shot()
            noteFrame(img)
            gray = AutoVision.toGray(img)
            if (isPanelOpen(gray)) {
                log("returnToPanel: panel open after $taps back tap(s)")
                return true
            }
            if (stationary(prevGray, gray)) {
                log("returnToPanel: back tap changed nothing (root screen) — falling back to openDailyPanel")
                break
            }
        }
        return try {
            openDailyPanel()
            val open = isPanelOpen(AutoVision.toGray(driver.shot()))
            log("returnToPanel: openDailyPanel fallback -> panelOpen=$open")
            open
        } catch (error: Throwable) {
            log("returnToPanel: reopen failed (${error.javaClass.simpleName}: ${error.message})")
            false
        }
    }

    // -- points ---------------------------------------------------------------------------

    /**
     * Port of engine.read_points, re-based on probe ground truth from the
     * live VN panel: the points value is the yellow digit run right after
     * "Điểm N.Vụ Hằng Ngày:". Pixel measurement of the exported probe
     * crop (phase F): the label ink ends at x≈295, a single "0" spans
     * x≈305..325 (luma>110 core 307..318, y 368..384) and the "R" of
     * "Reset" starts at x≈386, so the number lives in the ABSOLUTE rect
     * (300,360)-(384,402) on the 720x1600 reference frame, scaled by
     * (frameW/720, frameH/1600) like the tap geometry. The panel anchor
     * (pts_label_vn = the chest milestone numbers, see panelAnchorTpl)
     * is matched only to confirm the panel is the expected one; it no
     * longer positions the read — the previous anchor-relative window
     * sat on the milestone row and read the "90" milestone as points
     * ("80" for a ground-truth 0), and the first absolute rect (322..390)
     * still missed the digits, catching only the "R" sliver of "Reset".
     * Accepts only mean glyph score >= 0.65.
     */
    fun readPoints(img: Bitmap): Pair<Int?, Float> {
        noteFrame(img)
        val gray = AutoVision.toGray(img)
        val best = panelAnchorTpl?.let {
            AutoVision.findBest(gray, it, Rect(0, 100, gray.width, minOf(gray.height, 760)))
        }
        val anchor = best?.takeIf { it.confidence >= ANCHOR_THRESHOLD }
        if (anchor != null) {
            log("read_points: panel anchor (pts_label_vn, milestone numbers) at (${anchor.x},${anchor.y}) conf=${fmt(anchor.confidence)} — panel confirmed")
        } else {
            val bestNote = best?.let { "best ${fmt(it.confidence)} at (${it.x},${it.y}) < $ANCHOR_THRESHOLD" } ?: "no candidate"
            log("read_points: panel anchor NOT matched ($bestNote) — reading the absolute region anyway")
        }
        val w = gray.width
        val h = gray.height
        val rect = Rect(
            POINTS_RECT_L * w / REF_W, POINTS_RECT_T * h / REF_H,
            POINTS_RECT_R * w / REF_W, POINTS_RECT_B * h / REF_H
        )
        log("read_points: number region=$rect (absolute (${POINTS_RECT_L},${POINTS_RECT_T})-(${POINTS_RECT_R},${POINTS_RECT_B}) on ${REF_W}x$REF_H, scaled to ${w}x$h)")
        val (value, score) = AutoVision.readNumberWithScore(img, rect)
        val accepted = value != null && score >= POINTS_MIN_SCORE
        log("read_points: rawValue=$value meanGlyphScore=${fmt(score)} accepted=$accepted (min score $POINTS_MIN_SCORE) rect=$rect")
        return Pair(if (accepted) value else null, score)
    }

    // -- row detection -----------------------------------------------------------------------

    /**
     * Finds Claim/Go buttons in the button-column ROI of one frame
     * (x 460..700, list top to frame bottom; no tapping, ever). Uses the
     * VN button templates when harvested, the EN ones (provisional)
     * otherwise — the set in use is logged at template load.
     */
    fun detectRows(gray: GrayImage): List<RowHit> {
        val roi = buttonRoi(gray.width, gray.height)
        val claims = claimTpl?.let { AutoVision.findAll(gray, it, roi, BUTTON_THRESHOLD, MAX_ROW_HITS, ROW_MIN_DIST) }
            ?: emptyList()
        val gos = goTpl?.let { AutoVision.findAll(gray, it, roi, BUTTON_THRESHOLD, MAX_ROW_HITS, ROW_MIN_DIST) }
            ?: emptyList()
        val hits = ArrayList<RowHit>()
        for (m in claims) hits.add(RowHit(KIND_CLAIM, m.centerX, m.centerY, m.confidence))
        for (m in gos) {
            // claim_btn and go_btn share size/art style; if both templates hit
            // the same button, keep only the stronger match.
            val clash = hits.firstOrNull {
                it.kind == KIND_CLAIM && Math.abs(it.centerY - m.centerY) <= 30 && Math.abs(it.centerX - m.centerX) <= 40
            }
            if (clash != null) {
                log("row detect: claim/go clash at (${m.centerX},${m.centerY}) claimConf=${fmt(clash.confidence)} goConf=${fmt(m.confidence)} — keeping ${if (clash.confidence >= m.confidence) "claim" else "go"}")
                if (m.confidence > clash.confidence) {
                    hits.remove(clash)
                    hits.add(RowHit(KIND_GO, m.centerX, m.centerY, m.confidence))
                }
            } else {
                hits.add(RowHit(KIND_GO, m.centerX, m.centerY, m.confidence))
            }
        }
        hits.sortBy { it.centerY }
        return hits
    }

    // -- structural band detection + row identification (M2) -----------------------------

    /** One quest row's action-button band, found structurally by color. */
    data class Band(val kind: String, val rect: Rect)

    /**
     * One visible quest row: its button [band], the button kind
     * ([KIND_GO] / [KIND_CLAIM]), the button center (the tap target),
     * and the identified row-title seq (null when no harvested title
     * template matched at >= [TITLE_ACCEPT_CONF]).
     */
    data class VisibleRow(
        val band: Rect,
        val kind: String,
        val centerX: Int,
        val centerY: Int,
        val titleSeq: Int?,
        val titleConf: Float
    )

    /**
     * Finds every quest-row button band on one panel frame by color:
     * rows of the button column (x 480..640 reference) are classified
     * green ("Tới") or gold ("Nhận") by HSV ratio — the same test and
     * thresholds as the harvest's structural scans — and consecutive
     * same-kind rows >= [BAND_MIN_PX] tall form a band. The band's
     * x-extent comes from the matching pixels of its middle row over
     * x 470..660. No templates are involved, so this works before any
     * button template exists and never confuses the two button kinds
     * by artwork similarity.
     */
    fun detectBands(img: Bitmap): List<Band> {
        val w = img.width
        val h = img.height
        val sampleX0 = BAND_SAMPLE_X0 * w / REF_W
        val sampleX1 = minOf(BAND_SAMPLE_X1 * w / REF_W, w)
        val scanX0 = BAND_SCAN_X0 * w / REF_W
        val scanX1 = minOf(BAND_SCAN_X1 * w / REF_W, w)
        val y0 = LIST_TOP * h / REF_H
        val minBandPx = maxOf(8, BAND_MIN_PX * h / REF_H)
        if (sampleX1 - sampleX0 < 40 || h - y0 < minBandPx) return emptyList()
        val rowW = sampleX1 - sampleX0
        val rowPx = IntArray(rowW)
        val rowKinds = ArrayList<Pair<Int, String>>()
        var y = y0
        while (y < h) {
            img.getPixels(rowPx, 0, rowW, sampleX0, y, rowW, 1)
            var green = 0
            var gold = 0
            for (p in rowPx) {
                if (AutoVision.hsvMatches(p, GREEN_HSV_LO, GREEN_HSV_HI)) green++
                else if (AutoVision.hsvMatches(p, GOLD_HSV_LO, GOLD_HSV_HI)) gold++
            }
            val greenRatio = green.toFloat() / rowW
            val goldRatio = gold.toFloat() / rowW
            val kind = when {
                greenRatio >= BAND_ROW_RATIO && greenRatio >= goldRatio -> KIND_GO
                goldRatio >= BAND_ROW_RATIO -> KIND_CLAIM
                else -> null
            }
            if (kind != null) rowKinds.add(Pair(y, kind))
            y += BAND_ROW_STEP
        }
        val bands = ArrayList<Band>()
        var i = 0
        while (i < rowKinds.size) {
            val kind = rowKinds[i].second
            val top = rowKinds[i].first
            var j = i
            while (j + 1 < rowKinds.size &&
                rowKinds[j + 1].second == kind &&
                rowKinds[j + 1].first - rowKinds[j].first <= BAND_ROW_STEP * 2
            ) {
                j++
            }
            val height = rowKinds[j].first - top + BAND_ROW_STEP
            if (height >= minBandPx) {
                val midY = (top + height / 2).coerceAtMost(h - 1)
                val midW = scanX1 - scanX0
                val midPx = IntArray(midW)
                img.getPixels(midPx, 0, midW, scanX0, midY, midW, 1)
                val lo = if (kind == KIND_GO) GREEN_HSV_LO else GOLD_HSV_LO
                val hi = if (kind == KIND_GO) GREEN_HSV_HI else GOLD_HSV_HI
                var left = -1
                var right = -1
                for (k in midPx.indices) {
                    if (AutoVision.hsvMatches(midPx[k], lo, hi)) {
                        if (left < 0) left = scanX0 + k
                        right = scanX0 + k
                    }
                }
                if (left >= 0) {
                    bands.add(Band(kind, Rect(left, top, right + 1, top + height)))
                } else {
                    log("band detect: $kind band top=$top height=$height but no matching pixel on its middle row — skipped")
                }
            }
            i = j + 1
        }
        bands.sortBy { it.rect.top }
        return bands
    }

    /**
     * The band-relative title crop rect for a row whose button band
     * starts at [bandTop]: reference rect (48, bandTop+2, 320, 30) —
     * the title line's ink starts ~5 px below the band top and the
     * reward line sits ~30 px below it, so a 30 px window from +2
     * holds the title line. x/w scale with the frame width, the y
     * offset and height with the frame height. This ONE geometry is
     * shared by harvest v2 (which cuts the templates) and
     * [identifyRows] (which matches against them).
     */
    fun titleRectFor(bandTop: Int, frameW: Int, frameH: Int): Rect {
        val x = TITLE_X * frameW / REF_W
        val y = bandTop + TITLE_DY * frameH / REF_H
        val tw = TITLE_W * frameW / REF_W
        val th = TITLE_H * frameH / REF_H
        return Rect(x, y, x + tw, y + th)
    }

    private var rowTitleTpls: Map<Int, GrayImage>? = null
    private var catalog: QuestCatalog? = null
    private var catalogTried = false

    /** The quest catalog (parsed once; null when the asset is unreadable). */
    fun questCatalog(): QuestCatalog? {
        if (!catalogTried) {
            catalogTried = true
            catalog = store.questCatalogText()?.let { QuestCatalog.parse(it, log) }
            if (catalog == null) log("quest catalog unavailable — seq->quest mapping disabled")
        }
        return catalog
    }

    /** Catalog quest key for a traversal seq, or null (see [QuestCatalog]). */
    fun questKeyForSeq(seq: Int): String? = questCatalog()?.questForSeq(seq)

    /** Catalog reward (points) for a quest key, or null. */
    fun questRewardFor(key: String): Int? = questCatalog()?.rewardFor(key)

    /**
     * Identifies the visible quest rows of one panel frame, top to
     * bottom: structural bands from [detectBands], each named by the
     * best-matching harvested row-title template inside a small padded
     * ROI around its band-relative title rect. A title counts as
     * identified at conf >= [TITLE_ACCEPT_CONF]; on rejection the top-3
     * candidate seqs are logged so a bad template set is diagnosable
     * from the log alone.
     */
    fun identifyRows(img: Bitmap): List<VisibleRow> {
        noteFrame(img)
        if (rowTitleTpls == null) rowTitleTpls = store.loadRowTitles()
        val tpls = rowTitleTpls ?: emptyMap()
        val gray = AutoVision.toGray(img)
        val bands = detectBands(img)
        val out = ArrayList<VisibleRow>(bands.size)
        for (band in bands) {
            val rect = titleRectFor(band.rect.top, img.width, img.height)
            var bestSeq: Int? = null
            var bestConf = 0f
            val scored = ArrayList<Pair<Int, Float>>()
            if (tpls.isNotEmpty()) {
                val padX = TITLE_SEARCH_PAD_X * img.width / REF_W
                val padY = TITLE_SEARCH_PAD_Y * img.height / REF_H
                val roi = Rect(
                    maxOf(0, rect.left - padX), maxOf(0, rect.top - padY),
                    minOf(img.width, rect.right + padX), minOf(img.height, rect.bottom + padY)
                )
                for ((seq, tpl) in tpls) {
                    val m = AutoVision.findBest(gray, tpl, roi) ?: continue
                    scored.add(Pair(seq, m.confidence))
                    if (m.confidence > bestConf) {
                        bestConf = m.confidence
                        bestSeq = seq
                    }
                }
                scored.sortByDescending { it.second }
            }
            val acceptedSeq = if (bestSeq != null && bestConf >= TITLE_ACCEPT_CONF) bestSeq else null
            if (acceptedSeq != null) {
                log(
                    "identify: band kind=${band.kind} rect=${band.rect} titleSeq=$acceptedSeq " +
                        "conf=${fmt(bestConf)} quest=${questKeyForSeq(acceptedSeq) ?: "unknown"}"
                )
            } else {
                val top3 = scored.take(3).joinToString(", ") { "seq=${it.first}:${fmt(it.second)}" }
                log("identify: band kind=${band.kind} rect=${band.rect} title UNMATCHED best=${fmt(bestConf)} top3=[$top3]")
            }
            out.add(
                VisibleRow(
                    band.rect, band.kind, band.rect.centerX(), band.rect.centerY(),
                    acceptedSeq, bestConf
                )
            )
        }
        return out
    }

    // -- stationarity (port of engine._stationary) ----------------------------------------------

    /** True when the list area of two frames is (nearly) identical: mean abs diff < 0.6. */
    fun stationary(a: GrayImage, b: GrayImage): Boolean {
        if (a.width != b.width || a.height != b.height) return false
        val w = a.width
        val y0 = minOf(LIST_TOP, a.height - 1)
        var sum = 0L
        var count = 0L
        for (y in y0 until a.height) {
            val off = y * w
            for (x in 0 until w) {
                val d = (a.data[off + x].toInt() and 0xFF) - (b.data[off + x].toInt() and 0xFF)
                sum += if (d < 0) -d else d
                count++
            }
        }
        if (count == 0L) return true
        val mean = sum.toDouble() / count
        log("stationary check: meanAbsDiff=${fmt(mean.toFloat())} over rows $y0..${a.height} (stationary if < 0.6)")
        return mean < 0.6
    }

    // -- the scan -----------------------------------------------------------------------------------

    /**
     * Full read-only scan. Never throws: failures land in the report's
     * aborted/abortReason, and the panel is closed via its back arrow on
     * the way out.
     */
    fun scan(): ScanReport {
        val screens = ArrayList<ScreenScan>()
        var points: Int? = null
        var pointsScore = 0f
        var scrollsUsed = 0
        var rowShifts: List<Int> = emptyList()
        var aborted = false
        var abortReason: String? = null
        try {
            if (!loadTemplates()) throw ScanAbort("essential templates missing from every source")
            if (!driver.ensureGameRunning()) throw ScanAbort("region session not running (ensureGameRunning=false)")
            val first = openDailyPanel()
            noteFrame(first)
            val (pts, score) = readPoints(first)
            points = pts
            pointsScore = score
            val walk = scanList(first, screens)
            scrollsUsed = walk.scrolls
            rowShifts = walk.shifts
        } catch (error: AutoInterlockException) {
            aborted = true
            abortReason = "interlock: ${error.message}"
            log("scan ABORTED by interlock: ${error.message}")
        } catch (error: ScanAbort) {
            aborted = true
            abortReason = error.message
            log("scan ABORTED: ${error.message}")
        } catch (error: Throwable) {
            aborted = true
            abortReason = "${error.javaClass.simpleName}: ${error.message}"
            log("scan ABORTED unexpectedly: $abortReason")
        } finally {
            closePanel()
        }
        val totalHits = screens.sumOf { it.rows.size }
        val claimRows = screens.sumOf { it.claimCount }
        val goRows = screens.sumOf { it.goCount }
        val report = ScanReport(
            points, pointsScore, screens, totalHits, estimateTotalRows(screens, rowShifts),
            claimRows, goRows, scrollsUsed, aborted, abortReason
        )
        log("scan report: ${report.summaryLine()}")
        return report
    }

    /** Outcome of the list walk: scrolls performed + measured per-transition shifts. */
    private data class ListWalk(val scrolls: Int, val shifts: List<Int>)

    /**
     * The strip of frame content used to MEASURE one scroll's travel:
     * reference rect (0,880,720,200) — ~1.5 quest rows tall, including
     * quest title text and the left icon column, which makes the content
     * unique (unlike the periodic button bands or the phase-F strip's
     * uniform row backgrounds) — scaled to the actual frame.
     */
    private fun stripRect(w: Int, h: Int) =
        Rect(0, STRIP_TOP * h / REF_H, w, (STRIP_TOP + STRIP_H) * h / REF_H)

    /**
     * Where the strip may be searched in the post-scroll frame. Scrolling
     * up moves content only UP, so the strip's top edge can land anywhere
     * from [STRIP_MAX_UP] px above its origin down to [STRIP_SLACK_DOWN]
     * px below it — never lower. The rect extends one strip height past
     * the lower bound because findBest requires the template to fit
     * inside the ROI: with the bottom at stripBottom + STRIP_SLACK_DOWN
     * the strip's top edge can still reach stripTop + STRIP_SLACK_DOWN.
     * (Phase F searched the whole frame and accepted matches below the
     * origin — geometrically impossible, and a source of bogus shifts.)
     */
    private fun stripSearchRoi(frameW: Int, frameH: Int, strip: Rect): Rect {
        val maxUp = STRIP_MAX_UP * frameH / REF_H
        val slack = STRIP_SLACK_DOWN * frameH / REF_H
        return Rect(
            0,
            maxOf(0, strip.top - maxUp),
            frameW,
            minOf(frameH, strip.bottom + slack)
        )
    }

    /** Nominal one-scroll travel, scaled to the actual frame height. */
    private fun nominalShift(frameH: Int) = SCROLL_DELTA * frameH / REF_H

    /**
     * Walks the list from [firstImg] to the bottom, one ScreenScan per
     * distinct frame. Stops after two consecutive stationary comparisons
     * (the Python bottom confirmation) or [MAX_SCROLLS] scrolls. A frame
     * whose panel anchors are missing counts as unexpected; two in a row
     * abort the scan (2-strike rule).
     *
     * Phase F: the travel of every scroll is MEASURED from frame content.
     * Before scrolling, a strip ([stripRect]) of the current frame is
     * kept as a template; right after the scroll the strip is searched in
     * the new frame and shift = stripCenterY(before) − matchCenterY
     * (content moves up, so a positive shift is the list travel in px).
     * The measured shift is attached to the transition when the new frame
     * is recorded as a screen.
     *
     * Phase G: the search runs only inside [stripSearchRoi] (the strip
     * cannot move down or more than [STRIP_MAX_UP] up), and a measurement
     * is accepted only at conf >= [STRIP_MIN_CONF] with the shift inside
     * [STRIP_MIN_SHIFT]..[STRIP_MAX_SHIFT]; every scroll logs the match
     * position, its confidence and the accept/reject reason. A rejected
     * or missing measurement falls back to the stationary rule — a
     * stationary frame records no screen at all (shift effectively 0) —
     * or, for a non-stationary frame, to the nominal swipe travel
     * ([nominalShift]).
     */
    private fun scanList(firstImg: Bitmap, screens: MutableList<ScreenScan>): ListWalk {
        var img = firstImg
        var prevGray: GrayImage? = null
        var still = 0
        var scrolls = 0
        var unexpected = 0
        val shifts = ArrayList<Int>()
        var pendingShift: Int? = null
        while (true) {
            noteFrame(img)
            val gray = AutoVision.toGray(img)
            if (!isPanelOpen(gray)) {
                unexpected++
                log("scanList: panel anchors missing on fresh frame (unexpected $unexpected/2)")
                if (unexpected >= 2) throw ScanAbort("panel lost: two consecutive unexpected screens")
                SystemClock.sleep(SETTLE_MS)
                img = driver.shot()
                continue
            }
            unexpected = 0
            val pGray = prevGray
            if (pGray != null && stationary(pGray, gray)) {
                still++
                log("scanList: stationary pair #$still")
                if (still >= 2) {
                    log("scanList: bottom reached (two consecutive stationary comparisons)")
                    break
                }
                // Stationary once: do not double-count this frame's rows;
                // scroll once more to confirm the bottom.
            } else {
                still = 0
                if (screens.isNotEmpty()) {
                    // The scroll that produced this frame becomes a screen
                    // transition: attach its measured shift, or fall back
                    // to the nominal travel when measurement failed.
                    val shift = pendingShift ?: nominalShift(gray.height)
                    shifts.add(shift)
                    log(
                        "scanList: transition to screen ${screens.size}: shift=$shift " +
                            if (pendingShift != null) "(measured)" else "(nominal fallback)"
                    )
                }
                pendingShift = null
                val rows = detectRows(gray)
                val screen = ScreenScan(screens.size, rows)
                screens.add(screen)
                log("screen ${screen.index}: rows=${rows.size} claim=${screen.claimCount} go=${screen.goCount}")
                for (row in rows) {
                    log("  row kind=${row.kind} center=(${row.centerX},${row.centerY}) conf=${fmt(row.confidence)}")
                }
            }
            prevGray = gray
            if (scrolls >= MAX_SCROLLS) {
                log("scanList: scroll cap reached ($MAX_SCROLLS)")
                break
            }
            // Crop the measurement strip from the CURRENT frame before
            // scrolling; it is matched against the post-scroll frame.
            val sRect = stripRect(img.width, img.height)
            val stripTpl = AutoVision.toGray(img, sRect)
            val stripCenterY = sRect.centerY()
            swipeListUp()
            scrolls++
            SystemClock.sleep(SETTLE_MS)
            img = driver.shot()
            pendingShift = null
            if (stripTpl != null) {
                val newGray = AutoVision.toGray(img)
                val searchRoi = stripSearchRoi(img.width, img.height, sRect)
                val best = AutoVision.findBest(newGray, stripTpl, searchRoi)
                val minShift = STRIP_MIN_SHIFT * img.height / REF_H
                val maxShift = STRIP_MAX_SHIFT * img.height / REF_H
                if (best == null) {
                    log("scroll shift: no strip candidate in roi $searchRoi — REJECTED (no match) — nominal fallback when the screen is recorded")
                } else {
                    val measured = stripCenterY - best.centerY
                    when {
                        best.confidence < STRIP_MIN_CONF -> log(
                            "scroll shift: match at (${best.x},${best.y}) conf=${fmt(best.confidence)} " +
                                "centerY $stripCenterY -> ${best.centerY} shift=$measured — " +
                                "REJECTED (conf < $STRIP_MIN_CONF) — nominal fallback when the screen is recorded"
                        )
                        measured < minShift || measured > maxShift -> log(
                            "scroll shift: match at (${best.x},${best.y}) conf=${fmt(best.confidence)} " +
                                "centerY $stripCenterY -> ${best.centerY} shift=$measured — " +
                                "REJECTED (shift outside [$minShift,$maxShift]) — nominal fallback when the screen is recorded"
                        )
                        else -> {
                            log(
                                "scroll shift: match at (${best.x},${best.y}) conf=${fmt(best.confidence)} " +
                                    "centerY $stripCenterY -> ${best.centerY} shift=$measured — ACCEPTED"
                            )
                            pendingShift = measured
                        }
                    }
                }
            } else {
                log("scroll shift: strip crop failed on ${img.width}x${img.height} frame — nominal fallback")
            }
        }
        return ListWalk(scrolls, shifts)
    }

    /**
     * Distinct-row estimate by band dedup over MEASURED scroll shifts.
     * Each screen contributes the y-centers of its detected row buttons
     * ("bands"; Claim and Go hits are already merged per row by
     * detectRows). Absolute band position = screen y + the cumulative
     * shift measured by scanList's strip matching (shifts[i] is the
     * travel between screens i and i+1; a missing entry falls back to
     * the nominal SCROLL_DELTA). estRows counts the distinct absolute
     * bands, two bands within 40 px counting as the same row.
     *
     * Phase F replaced the phase-E band-alignment shift search: button
     * bands repeat at the ~131 px row pitch, so many candidate shifts
     * align equally well and the estimate collapsed (15-17 for a true
     * 34 buttons). The strip match measures the travel from the rows'
     * unique title/button content instead and is unambiguous.
     */
    private fun estimateTotalRows(screens: List<ScreenScan>, shifts: List<Int>): Int {
        if (screens.isEmpty()) return 0
        val absolute = ArrayList<Int>()
        var cumulativeShift = 0
        for ((index, screen) in screens.withIndex()) {
            if (index > 0) {
                val shift = shifts.getOrElse(index - 1) {
                    log("estRows: screen $index: no recorded shift — nominal $SCROLL_DELTA assumed")
                    SCROLL_DELTA
                }
                cumulativeShift += shift
                log("estRows: screen $index: shift=$shift cumulative=$cumulativeShift bands=${screen.rows.size}")
            } else {
                log("estRows: screen $index: first screen, bands=${screen.rows.size}")
            }
            for (row in screen.rows) absolute.add(row.centerY + cumulativeShift)
        }
        absolute.sort()
        var distinct = 0
        var lastKept = Int.MIN_VALUE / 2
        for (a in absolute) {
            if (a - lastKept >= SAME_ROW_TOL) {
                distinct++
                lastKept = a
            }
        }
        log("estRows: ${absolute.size} band sightings -> $distinct distinct rows")
        return distinct
    }

    companion object {
        const val KIND_CLAIM = "claim"
        const val KIND_GO = "go"

        private const val REF_W = 720
        private const val REF_H = 1600
        private const val LIST_TOP = 330
        /** Vertical travel of one driver.scrollList() on the 720x1600 frame. */
        private const val SCROLL_DELTA = 700

        /** Absolute points-number rect on the 720x1600 reference frame. */
        private const val POINTS_RECT_L = 300
        private const val POINTS_RECT_T = 360
        private const val POINTS_RECT_R = 384
        private const val POINTS_RECT_B = 402

        /**
         * Scroll-shift measurement strip on the reference frame + search
         * window + acceptance gate (phase G). The strip is ~1.5 rows at
         * y 880..1080; after an upward scroll its top edge can only land
         * in [STRIP_TOP - STRIP_MAX_UP, STRIP_TOP + STRIP_SLACK_DOWN],
         * and a measurement counts only at conf >= STRIP_MIN_CONF with
         * the shift inside [STRIP_MIN_SHIFT, STRIP_MAX_SHIFT] (reference
         * px, scaled by frame height at the use site).
         */
        private const val STRIP_TOP = 880
        private const val STRIP_H = 200
        private const val STRIP_MAX_UP = 1250
        private const val STRIP_SLACK_DOWN = 10
        private const val STRIP_MIN_CONF = 0.85f
        private const val STRIP_MIN_SHIFT = 80
        private const val STRIP_MAX_SHIFT = 1300

        /** Band-dedup row estimate: two absolute bands closer than this are one row. */
        private const val SAME_ROW_TOL = 40

        /**
         * Structural band scan (M2): the button column is sampled over
         * x 480..640 and a row counts as a button row when >= 55% of it
         * matches the kind's HSV range; band x-extents are measured
         * over x 470..660. Same ranges as the harvest's gold/green
         * scans (OpenCV scale H 0..179 / S,V 0..255): gold is the
         * yellow "Nhận" gradient, green the saturated "Tới" gradient.
         */
        private const val BAND_SAMPLE_X0 = 480
        private const val BAND_SAMPLE_X1 = 640
        private const val BAND_SCAN_X0 = 470
        private const val BAND_SCAN_X1 = 660
        private const val BAND_ROW_STEP = 2
        private const val BAND_ROW_RATIO = 0.55f
        private const val BAND_MIN_PX = 24
        private val GOLD_HSV_LO = floatArrayOf(15f, 100f, 120f)
        private val GOLD_HSV_HI = floatArrayOf(35f, 255f, 255f)
        private val GREEN_HSV_LO = floatArrayOf(35f, 80f, 80f)
        private val GREEN_HSV_HI = floatArrayOf(85f, 255f, 255f)

        /**
         * Band-relative title crop (M2): reference rect
         * (48, bandTop+2, 320, 30); the live crop is searched with a
         * small pad ([TITLE_SEARCH_PAD_X]/[TITLE_SEARCH_PAD_Y]) to
         * absorb band-detection jitter, and a title is identified at
         * conf >= [TITLE_ACCEPT_CONF].
         */
        private const val TITLE_X = 48
        private const val TITLE_DY = 2
        private const val TITLE_W = 320
        private const val TITLE_H = 30
        private const val TITLE_SEARCH_PAD_X = 8
        private const val TITLE_SEARCH_PAD_Y = 6
        private const val TITLE_ACCEPT_CONF = 0.85f

        private const val ANCHOR_THRESHOLD = 0.85f
        private const val BUTTON_THRESHOLD = 0.85f
        private const val POINTS_MIN_SCORE = 0.65f
        private const val MAX_ROW_HITS = 20
        private const val ROW_MIN_DIST = 25
        private const val MAX_SCROLLS = 12

        private const val OPEN_WAIT_MS = 3_000L
        private const val TAB_WAIT_MS = 2_500L
        private const val BACK_WAIT_MS = 2_000L
        private const val SETTLE_MS = 1_600L

        /** Back-arrow taps returnToPanel tries before the full reopen flow. */
        private const val RETURN_MAX_BACK_TAPS = 4

        private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.3f", v)
    }
}
