package vn.antcontainer.auto

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import hieu9779.automate.core.detection.model.GrayImage

/**
 * READ-ONLY daily-quest panel scan — M1 phase A port of the navigation and
 * scanning parts of `~/workspace/vmos-auto/engine.py`.
 *
 * It opens the Daily Quest panel, reads the points counter and walks the
 * quest list counting rows by their Claim/Go buttons. It NEVER taps a Claim
 * button and NEVER taps a quest's Go button; the only inputs are the
 * bottom-bar quests button, the Daily tab, list swipes and Back.
 *
 * Layout model (to be calibrated from dump-mode frames): the game canvas
 * scales by width, so on the 720x1600 region-1 frame top-anchored elements
 * keep their 720x1280 pixel positions (list top y=330, points label, daily
 * tab at (360, 92)) while bottom-anchored elements shift down (quests
 * button at (283, 1565) = frame height - 35). The copied templates are
 * 720x1280-era English-UI crops running against the Vietnamese UI, so every
 * match is provisional: confidences are logged, threshold 0.85.
 */
class DailyScanEngine(
    private val driver: AntDriver,
    private val assets: AssetManager,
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
    private var ptsTpl: GrayImage? = null
    private var panelTopTpl: GrayImage? = null
    private var tabDailyTpl: GrayImage? = null

    private var templatesLoaded = false
    private var templatesOk = false

    private fun loadTemplates(): Boolean {
        if (templatesLoaded) return templatesOk
        templatesLoaded = true
        AutoVision.initialize()
        claimTpl = loadTpl("claim_btn.png")
        goTpl = loadTpl("go_btn.png")
        ptsTpl = loadTpl("pts_label.png")
        panelTopTpl = loadTpl("panel_top.png")
        tabDailyTpl = loadTpl("tab_daily.png")
        // Loaded and logged for the future safety gate; unused by the scan.
        loadTpl("gem_icon.png")
        val glyphCount = AutoVision.loadDigitGlyphs(assets)
        log("digit glyphs loaded: $glyphCount (need 10 for read_points)")
        templatesOk = claimTpl != null && goTpl != null && ptsTpl != null
        if (!templatesOk) log("FATAL: claim_btn/go_btn/pts_label template missing — scan cannot run")
        return templatesOk
    }

    private fun loadTpl(name: String): GrayImage? {
        val g = AutoVision.grayFromAsset(assets, "antauto/templates/$name")
        if (g == null) log("template $name: FAILED to load")
        else log("template $name: ${g.width}x${g.height}")
        return g
    }

    // -- geometry (720x1280 reference, width-scaled canvas model) -----------------

    private fun questsButton(w: Int, h: Int) = Pair(283 * w / REF_W, h - 35)
    private fun dailyTab(w: Int) = Pair(w / 2, 92)
    private fun listRect(w: Int, h: Int) = Rect(0, LIST_TOP, w, h)
    private fun swipeDelta(h: Int) = (h - 330) - SWIPE_END_Y

    // -- panel anchors ---------------------------------------------------------------

    /**
     * Checks the three panel anchors and logs each one's outcome. The panel
     * counts as open when ANY anchor matches (the Python code used pts_label
     * alone; panel_top/tab_daily are the alternates named for this port).
     */
    fun panelAnchors(gray: GrayImage): Map<String, AutoVision.Match?> {
        val w = gray.width
        val h = gray.height
        val out = LinkedHashMap<String, AutoVision.Match?>()
        out["pts_label"] = matchLogged("pts_label", gray, ptsTpl, Rect(0, 100, w, minOf(h, 760)))
        out["panel_top"] = matchLogged("panel_top", gray, panelTopTpl, Rect(80, 30, w - 40, minOf(h, 480)))
        out["tab_daily"] = matchLogged("tab_daily", gray, tabDailyTpl, Rect(120, 30, w - 40, minOf(h, 240)))
        return out
    }

    private fun matchLogged(name: String, gray: GrayImage, tpl: GrayImage?, roi: Rect): AutoVision.Match? {
        if (tpl == null) {
            log("anchor $name: template not loaded")
            return null
        }
        val m = AutoVision.find(gray, tpl, roi, ANCHOR_THRESHOLD)
        if (m == null) log("anchor $name: not found (best < $ANCHOR_THRESHOLD in roi $roi)")
        else log("anchor $name: MATCH conf=${fmt(m.confidence)} at (${m.x},${m.y}) size=${m.tplWidth}x${m.tplHeight}")
        return m
    }

    fun isPanelOpen(gray: GrayImage): Boolean = panelAnchors(gray).values.any { it != null }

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
            driver.back()
            SystemClock.sleep(BACK_WAIT_MS)
            img = driver.shot()
            gray = AutoVision.toGray(img)
            if (isPanelOpen(gray)) {
                log("panel still open after Back; scanning from the current scroll position")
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

    /** One forward scroll of the quest list (port of Ctx.swipe_list up). */
    fun swipeListUp() {
        val w = driverFrameWidth()
        val h = driverFrameHeight()
        val x = 360 * w / REF_W
        val y1 = h - 330
        val y2 = SWIPE_END_Y
        log("swipe list up: ($x,$y1) -> ($x,$y2)")
        driver.swipe(x, y1, x, y2, SWIPE_DURATION_MS)
    }

    private var lastFrameW = REF_W
    private var lastFrameH = REF_H
    private fun driverFrameWidth() = lastFrameW
    private fun driverFrameHeight() = lastFrameH
    private fun noteFrame(img: Bitmap) {
        lastFrameW = img.width
        lastFrameH = img.height
    }

    /** Best-effort panel close via Back; never fights an interlock stop. */
    fun closePanel() {
        try {
            var img = driver.shot()
            noteFrame(img)
            var gray = AutoVision.toGray(img)
            var backs = 0
            while (isPanelOpen(gray) && backs < 2) {
                log("closing panel via Back (${backs + 1})")
                driver.back()
                backs++
                SystemClock.sleep(BACK_WAIT_MS)
                img = driver.shot()
                gray = AutoVision.toGray(img)
            }
            log(if (isPanelOpen(gray)) "closePanel: panel still open after $backs Back presses" else "closePanel: panel closed")
        } catch (error: Throwable) {
            log("closePanel: stopped (${error.javaClass.simpleName}: ${error.message})")
        }
    }

    // -- points ---------------------------------------------------------------------------

    /**
     * Port of engine.read_points: locate the pts_label anchor, then read the
     * number at the harvest-relative offset (+194, +10, 46x24 — pts_label was
     * cropped at (22,280) and PTS_REGION was (216,290,262,314) in the
     * 720x1280 reference). Falls back to the absolute reference region when
     * the anchor is not found. Accepts only mean glyph score >= 0.65.
     */
    fun readPoints(img: Bitmap): Pair<Int?, Float> {
        noteFrame(img)
        val gray = AutoVision.toGray(img)
        val anchor = ptsTpl?.let {
            AutoVision.find(gray, it, Rect(0, 100, gray.width, minOf(gray.height, 760)), ANCHOR_THRESHOLD)
        }
        val rect: Rect
        if (anchor != null) {
            rect = Rect(anchor.x + 194, anchor.y + 10, anchor.x + 194 + 46, anchor.y + 10 + 24)
            log("read_points: pts_label anchor at (${anchor.x},${anchor.y}) conf=${fmt(anchor.confidence)}; number region=$rect (harvest-relative)")
        } else {
            rect = Rect(216, 290, 262, 314)
            log("read_points: pts_label anchor NOT found; falling back to absolute reference region $rect (only valid if the header sits at its 720x1280 position)")
        }
        val (value, score) = AutoVision.readNumberWithScore(img, rect)
        val accepted = value != null && score >= POINTS_MIN_SCORE
        log("read_points: rawValue=$value meanGlyphScore=${fmt(score)} accepted=$accepted (min score $POINTS_MIN_SCORE)")
        return Pair(if (accepted) value else null, score)
    }

    // -- row detection -----------------------------------------------------------------------

    /** Finds Claim/Go buttons in the list ROI of one frame (no tapping, ever). */
    fun detectRows(gray: GrayImage): List<RowHit> {
        val roi = listRect(gray.width, gray.height)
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
     * aborted/abortReason, and the panel is closed via Back on the way out.
     */
    fun scan(): ScanReport {
        val screens = ArrayList<ScreenScan>()
        var points: Int? = null
        var pointsScore = 0f
        var scrollsUsed = 0
        var aborted = false
        var abortReason: String? = null
        try {
            if (!loadTemplates()) throw ScanAbort("essential templates missing from assets")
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
     * Distinct-row estimate: all rows of the first screen, plus for each
     * later screen only the rows in the bottom band newly scrolled into view
     * (height = swipe delta). Overlapping rows are counted once, roughly —
     * the number is an estimate, the per-screen hits are the raw evidence.
     */
    private fun estimateTotalRows(screens: List<ScreenScan>): Int {
        if (screens.isEmpty()) return 0
        val delta = swipeDelta(lastFrameH)
        val bandTop = lastFrameH - delta
        var total = screens[0].rows.size
        for (i in 1 until screens.size) {
            total += screens[i].rows.count { it.centerY >= bandTop }
        }
        return total
    }

    companion object {
        const val KIND_CLAIM = "claim"
        const val KIND_GO = "go"

        private const val REF_W = 720
        private const val REF_H = 1280
        private const val LIST_TOP = 330
        private const val SWIPE_END_Y = 420
        private const val SWIPE_DURATION_MS = 350L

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
