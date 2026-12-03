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
 * points number at the absolute rect (322,360)-(390,402), row buttons in
 * x 460..700 from list top y=330.
 *
 * Phase E (after probe crops exported from the live panel): the template
 * harvested as pts_label_vn.png does NOT contain the points label — it
 * contains the chest milestone numbers ("30", "60", …). It is still a
 * valid, stable panel landmark, so it is kept as the PANEL ANCHOR; the
 * points value itself (yellow digits after "Điểm N.Vụ Hằng Ngày:", ink
 * starting at frame x≈326, "Reset" text from x≈390) is read from the
 * absolute rect above. The real points label text is harvested separately
 * as pts_text_vn.png.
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

    // -- points ---------------------------------------------------------------------------

    /**
     * Port of engine.read_points, re-based on probe ground truth from the
     * live VN panel: the points value is the yellow digit run right after
     * "Điểm N.Vụ Hằng Ngày:" — ink starts at frame x≈326 (a single "0"
     * spans ≈ x 328..345, y 367..394) and the "Reset" text starts at
     * x≈390, so the number lives in the ABSOLUTE rect (322,360)-(390,402)
     * on the 720x1600 reference frame, scaled by (frameW/720, frameH/1600)
     * like the tap geometry. The panel anchor (pts_label_vn = the chest
     * milestone numbers, see panelAnchorTpl) is matched only to confirm
     * the panel is the expected one; it no longer positions the read —
     * the previous anchor-relative window sat on the milestone row and
     * read the "90" milestone as points ("80" for a ground-truth 0).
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
            scrollsUsed = scanList(first, screens)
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
            points, pointsScore, screens, totalHits, estimateTotalRows(screens),
            claimRows, goRows, scrollsUsed, aborted, abortReason
        )
        log("scan report: ${report.summaryLine()}")
        return report
    }

    /**
     * Walks the list from [firstImg] to the bottom, one ScreenScan per
     * distinct frame. Stops after two consecutive stationary comparisons
     * (the Python bottom confirmation) or [MAX_SCROLLS] scrolls. A frame
     * whose panel anchors are missing counts as unexpected; two in a row
     * abort the scan (2-strike rule). Returns the number of scrolls used.
     */
    private fun scanList(firstImg: Bitmap, screens: MutableList<ScreenScan>): Int {
        var img = firstImg
        var prevGray: GrayImage? = null
        var still = 0
        var scrolls = 0
        var unexpected = 0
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
            swipeListUp()
            scrolls++
            SystemClock.sleep(SETTLE_MS)
            img = driver.shot()
        }
        return scrolls
    }

    /**
     * Distinct-row estimate by band dedup. Each screen contributes the
     * y-centers of its detected row buttons ("bands"; Claim and Go hits
     * are already merged per row by detectRows). Between consecutive
     * screens the scroll shift s is estimated by alignment: try s in
     * 300..900 step 10 and score how many previous-screen bands have a
     * counterpart in the current screen — content moves UP when the list
     * scrolls, so a band at prevY reappears at prevY - s (within ±18 px);
     * the best-scoring s wins, ties go to the smallest s. A screen pair
     * with no aligned band at all falls back to the nominal swipe travel
     * (SCROLL_DELTA) so the absolute positions stay sane. Absolute band
     * position = screen y + cumulative shift; estRows counts the distinct
     * absolute bands, two bands within 40 px counting as the same row.
     * (The old bottom-band heuristic undercounted badly — 23 for a true
     * 34 buttons — because the real swipe travel varies per scroll.)
     */
    private fun estimateTotalRows(screens: List<ScreenScan>): Int {
        if (screens.isEmpty()) return 0
        val absolute = ArrayList<Int>()
        var cumulativeShift = 0
        var prevBands: List<Int>? = null
        for ((index, screen) in screens.withIndex()) {
            val bands = screen.rows.map { it.centerY }.sorted()
            val prev = prevBands
            if (prev != null) {
                var bestShift = -1
                var bestScore = 0
                var s = SHIFT_MIN
                while (s <= SHIFT_MAX) {
                    var score = 0
                    for (p in prev) {
                        val target = p - s
                        if (bands.any { Math.abs(it - target) <= SHIFT_TOL }) score++
                    }
                    if (score > bestScore) {
                        bestScore = score
                        bestShift = s
                    }
                    s += SHIFT_STEP
                }
                val shift: Int
                if (bestShift >= 0 && bestScore > 0) {
                    shift = bestShift
                } else {
                    shift = SCROLL_DELTA
                    log("estRows: screen $index: no band alignment with previous screen — nominal shift $SCROLL_DELTA assumed")
                }
                cumulativeShift += shift
                log("estRows: screen $index: shift=$shift (aligned $bestScore/${prev.size} prev bands) cumulative=$cumulativeShift bands=${bands.size}")
            } else {
                log("estRows: screen $index: first screen, bands=${bands.size}")
            }
            for (b in bands) absolute.add(b + cumulativeShift)
            prevBands = bands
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
        private const val POINTS_RECT_L = 322
        private const val POINTS_RECT_T = 360
        private const val POINTS_RECT_R = 390
        private const val POINTS_RECT_B = 402

        /** Band-dedup row estimate: scroll-shift search range and tolerances. */
        private const val SHIFT_MIN = 300
        private const val SHIFT_MAX = 900
        private const val SHIFT_STEP = 10
        private const val SHIFT_TOL = 18
        private const val SAME_ROW_TOL = 40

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

        private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.3f", v)
    }
}
