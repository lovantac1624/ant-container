package vn.antcontainer.auto

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import vn.antcontainer.LaunchDiagnostics

/**
 * M1 entry point for the in-app auto (owner build only).
 *
 * Three modes, all fully logged to logcat under tag "AntAutoScan" and
 * summarized in one line via LaunchDiagnostics:
 *
 * - mode=scan (default): run [DailyScanEngine] — open the Daily Quest
 *   panel, read the points, count quest rows screen by screen. No Claim
 *   taps, no quest Go taps, ever.
 * - mode=dump: capture calibration frames to
 *   getExternalFilesDir/antauto/frames/ — nest.png, panel_00.png, then one
 *   panel_NN.png per scroll until the list is stationary or 12 scrolls —
 *   then close the panel. Used to calibrate the layout (design section 4).
 * - mode=harvest: build the Vietnamese template set in
 *   getExternalFilesDir/antauto/templates_vn/ from the live panel: fixed
 *   crops of panel_00 (panel anchor, real points label, Daily tab),
 *   a structurally detected gold Claim button while scrolling, and raw
 *   row-title crops from every panel frame. The only taps are the panel
 *   back arrow, the bottom-bar quests button and the Daily tab — a quest
 *   row button is NEVER tapped.
 * - mode=probe: navigate to the Daily panel with the same flow as
 *   harvest, capture one frame and save two narrow crops of the points
 *   line area into getExternalFilesDir/antauto/frames/ (probe_a.png at
 *   (0,350,400,55), probe_b.png at (0,405,400,55)) — the harvested
 *   pts_label_vn crop turned out to be the chest-milestone row, so these
 *   probes locate the real "Điểm N.Vụ Hằng Ngày: N" line. No other taps.
 *
 * Trigger (host phone, region running):
 *   adb shell am start -n vn.antcontainer.experimental/vn.antcontainer.auto.AntAutoScanActivity
 *   adb shell am start -n ... --es mode harvest --ei region 1
 */
class AntAutoScanActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val region = intent?.getIntExtra(EXTRA_REGION, 1) ?: 1
        val mode = intent?.getStringExtra(EXTRA_MODE) ?: MODE_SCAN
        Thread({ run(region, mode) }, "AntAutoScan").start()
        finish()
    }

    private fun run(region: Int, mode: String) {
        var summary = "mode=$mode region=$region"
        val log: (String) -> Unit = { message -> Log.i(TAG, message) }
        val driver = AntAutoDriver(region, log)
        try {
            log("AntAutoScan start mode=$mode region=$region")
            val base = getExternalFilesDir(null) ?: filesDir
            val store = TemplateStore(assets, base, log)
            val engine = DailyScanEngine(driver, store, log)
            summary = when (mode) {
                MODE_DUMP -> runDump(driver, engine, store, log)
                MODE_HARVEST -> runHarvest(driver, engine, store, log)
                MODE_PROBE -> runProbe(driver, store, log)
                MODE_SCAN -> {
                    val report = engine.scan()
                    "scan region=$region ${report.summaryLine()}"
                }
                else -> {
                    log("unknown mode '$mode' — expected '$MODE_SCAN', '$MODE_DUMP', '$MODE_HARVEST' or '$MODE_PROBE'")
                    "unknown mode=$mode region=$region"
                }
            }
        } catch (error: AutoInterlockException) {
            summary = "mode=$mode region=$region ABORTED interlock: ${error.message}"
            Log.w(TAG, summary)
        } catch (error: Throwable) {
            // The scan entry point must never crash the host app.
            summary = "mode=$mode region=$region FAILED ${error.javaClass.simpleName}: ${error.message}"
            Log.e(TAG, "scan run failed", error)
        } finally {
            try {
                driver.close()
            } catch (ignored: Throwable) {
                // Release is best-effort; the app must not die here.
            }
            LaunchDiagnostics.record("AntAutoScan: $summary")
            Log.i(TAG, "AntAutoScan done: $summary")
        }
    }

    /** Saves [bmp] as PNG into [dir]/[name]; returns the file. */
    private fun savePng(bmp: Bitmap, dir: File, name: String): File {
        val file = File(dir, name)
        FileOutputStream(file).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
        return file
    }

    /** Calibration frame dump; returns the one-line summary. */
    private fun runDump(
        driver: AntAutoDriver,
        engine: DailyScanEngine,
        store: TemplateStore,
        log: (String) -> Unit
    ): String {
        val dir = store.framesDir
        if (!dir.exists()) dir.mkdirs()
        val saved = ArrayList<String>()

        fun save(bmp: Bitmap, name: String) {
            val file = savePng(bmp, dir, name)
            saved.add(file.absolutePath)
            log("dump saved ${file.absolutePath} (${bmp.width}x${bmp.height}, ${file.length()} bytes)")
        }

        if (!driver.ensureGameRunning()) {
            log("dump aborted: no live session for region ${driver.regionId}")
            return "dump region=${driver.regionId} aborted=no-session saved=0"
        }
        var img = driver.shot()
        save(img, "nest.png")

        img = engine.openDailyPanel()
        save(img, "panel_00.png")

        var prevGray = AutoVision.toGray(img)
        var still = 0
        var scrolls = 0
        var index = 0
        while (scrolls < MAX_DUMP_SCROLLS) {
            engine.swipeListUp()
            scrolls++
            SystemClock.sleep(SETTLE_MS)
            img = driver.shot()
            val gray = AutoVision.toGray(img)
            if (engine.stationary(prevGray, gray)) {
                still++
                log("dump: stationary pair #$still at scroll $scrolls")
                if (still >= 2) {
                    log("dump: list bottom reached")
                    break
                }
            } else {
                still = 0
            }
            index++
            save(img, String.format(java.util.Locale.US, "panel_%02d.png", index))
            prevGray = gray
        }
        engine.closePanel()
        return "dump region=${driver.regionId} saved=${saved.size} scrolls=$scrolls dir=${dir.absolutePath}"
    }

    // -- probe -------------------------------------------------------------------

    /**
     * Points-line probe: navigate to the Daily panel with the exact same
     * flow as harvest (back-arrow taps x2, quests tap, Daily tab tap, same
     * waits), capture one frame and save two narrow crops of the strip
     * between the chest-milestone row (y~308..352) and the first quest row
     * (button at y~440) into the frames dir: probe_a.png (0,350,400,55)
     * and probe_b.png (0,405,400,55). No other taps, ever.
     */
    private fun runProbe(
        driver: AntAutoDriver,
        store: TemplateStore,
        log: (String) -> Unit
    ): String {
        val framesDir = store.framesDir
        framesDir.mkdirs()
        var saved = 0

        fun cropSave(src: Bitmap, name: String, x: Int, y: Int, w: Int, h: Int) {
            val cx = x.coerceIn(0, maxOf(0, src.width - 1))
            val cy = y.coerceIn(0, maxOf(0, src.height - 1))
            val cw = w.coerceAtMost(src.width - cx)
            val ch = h.coerceAtMost(src.height - cy)
            if (cw <= 0 || ch <= 0) {
                log("probe crop $name: rect ($x,$y ${w}x$h) outside frame ${src.width}x${src.height} — skipped")
                return
            }
            if (cx != x || cy != y || cw != w || ch != h) {
                log("probe crop $name: rect clamped to ($cx,$cy ${cw}x$ch)")
            }
            val crop = Bitmap.createBitmap(src, cx, cy, cw, ch)
            val file = savePng(crop, framesDir, name)
            crop.recycle()
            saved++
            log("probe saved ${file.absolutePath} (${cw}x$ch, ${file.length()} bytes)")
        }

        if (!driver.ensureGameRunning()) {
            log("probe aborted: no live session for region ${driver.regionId}")
            return "probe region=${driver.regionId} aborted=no-session saved=0"
        }

        var img = driver.shot()
        val w = img.width
        val h = img.height
        log("probe start: frame ${w}x$h hash=${frameHash(img)}")

        // 1. Back to the nest: two taps on the panel back-arrow position
        // (same flow and waits as harvest).
        val bx = 48 * w / 720
        val by = 50
        for (i in 1..2) {
            log("probe: back-arrow tap $i at ($bx,$by)")
            driver.tap(bx, by)
            SystemClock.sleep(HARVEST_BACK_WAIT_MS)
        }
        img = driver.shot()
        log("probe: after back taps hash=${frameHash(img)}")

        // 2. Open the panel: quests button, then the Daily tab.
        val qx = 283 * w / 720
        val qy = h - 35
        log("probe: quests tap at ($qx,$qy)")
        driver.tap(qx, qy)
        SystemClock.sleep(HARVEST_OPEN_WAIT_MS)
        val tx = 326 * w / 720
        val ty = 89
        log("probe: daily tab tap at ($tx,$ty)")
        driver.tap(tx, ty)
        SystemClock.sleep(HARVEST_TAB_WAIT_MS)

        // 3. One panel frame — copy it: the driver reuses its frame bitmap.
        img = driver.shot()
        val panel = img.copy(Bitmap.Config.ARGB_8888, false)
        log("probe: panel frame ${panel.width}x${panel.height} hash=${frameHash(panel)}")
        cropSave(panel, "probe_a.png", PROBE_A_X, PROBE_A_Y, PROBE_W, PROBE_H)
        cropSave(panel, "probe_b.png", PROBE_B_X, PROBE_B_Y, PROBE_W, PROBE_H)
        panel.recycle()

        return "probe region=${driver.regionId} saved=$saved"
    }

    // -- harvest -----------------------------------------------------------------

    /**
     * Harvests the VN template set from the live daily panel. Returns the
     * one-line summary. See the class doc for the safety contract: the only
     * taps are back-arrow / quests / Daily tab.
     */
    private fun runHarvest(
        driver: AntAutoDriver,
        engine: DailyScanEngine,
        store: TemplateStore,
        log: (String) -> Unit
    ): String {
        val framesDir = store.framesDir
        val tplDir = store.templatesVnDir
        val titlesDir = File(tplDir, "titles")
        framesDir.mkdirs()
        tplDir.mkdirs()
        titlesDir.mkdirs()
        val written = ArrayList<String>()

        fun save(bmp: Bitmap, dir: File, name: String): File {
            val file = savePng(bmp, dir, name)
            written.add("${file.absolutePath} (${file.length()} bytes)")
            log("harvest saved ${file.absolutePath} (${bmp.width}x${bmp.height}, ${file.length()} bytes)")
            return file
        }

        fun cropSave(src: Bitmap, dir: File, name: String, x: Int, y: Int, w: Int, h: Int): File? {
            val cx = x.coerceIn(0, maxOf(0, src.width - 1))
            val cy = y.coerceIn(0, maxOf(0, src.height - 1))
            val cw = w.coerceAtMost(src.width - cx)
            val ch = h.coerceAtMost(src.height - cy)
            if (cw <= 0 || ch <= 0) {
                log("harvest crop $name: rect ($x,$y ${w}x$h) outside frame ${src.width}x${src.height} — skipped")
                return null
            }
            if (cx != x || cy != y || cw != w || ch != h) {
                log("harvest crop $name: rect clamped to ($cx,$cy ${cw}x$ch)")
            }
            val crop = Bitmap.createBitmap(src, cx, cy, cw, ch)
            val file = save(crop, dir, name)
            crop.recycle()
            return file
        }

        if (!driver.ensureGameRunning()) {
            log("harvest aborted: no live session for region ${driver.regionId}")
            return "harvest region=${driver.regionId} aborted=no-session files=0"
        }

        var img = driver.shot()
        val w = img.width
        val h = img.height
        log("harvest start: frame ${w}x$h hash=${frameHash(img)}")

        // 1. Back to the nest: two taps on the panel back-arrow position.
        val bx = 48 * w / 720
        val by = 50
        for (i in 1..2) {
            log("harvest: back-arrow tap $i at ($bx,$by)")
            driver.tap(bx, by)
            SystemClock.sleep(HARVEST_BACK_WAIT_MS)
        }
        img = driver.shot()
        log("harvest: after back taps hash=${frameHash(img)}")

        // 2. Open the panel: quests button, then the Daily tab.
        val qx = 283 * w / 720
        val qy = h - 35
        log("harvest: quests tap at ($qx,$qy)")
        driver.tap(qx, qy)
        SystemClock.sleep(HARVEST_OPEN_WAIT_MS)
        val tx = 326 * w / 720
        val ty = 89
        log("harvest: daily tab tap at ($tx,$ty)")
        driver.tap(tx, ty)
        SystemClock.sleep(HARVEST_TAB_WAIT_MS)

        // 3. Panel frame 0 — copy it: the driver reuses its frame bitmap.
        img = driver.shot()
        val panel0 = img.copy(Bitmap.Config.ARGB_8888, false)
        save(panel0, framesDir, "panel_00.png")

        // 4. Fixed template crops from panel_00 (VN layout measured on the
        // real 720x1600 frame; the follow-up scan validates them by match
        // confidence).
        cropSave(panel0, tplDir, "pts_label_vn.png", 15, 308, 235, 44)
        // The REAL points label ("Điểm N.Vụ Hằng Ngày:") — probe ground
        // truth: ink at frame ~(28,365), size ~295x30. pts_label_vn above
        // actually holds the chest milestone numbers and serves only as
        // the panel anchor; this crop is the label text itself.
        cropSave(panel0, tplDir, "pts_text_vn.png", 24, 362, 300, 36)
        cropSave(panel0, tplDir, "tab_daily_vn.png", 245, 55, 165, 55)

        var claimSaved = File(tplDir, "claim_btn_vn.png").isFile
        if (claimSaved) log("harvest: claim_btn_vn.png already exists — keeping it")
        val record: (File) -> Unit = { f -> written.add("${f.absolutePath} (${f.length()} bytes)") }
        val goldCropper: (Bitmap, File, String, Int, Int, Int, Int) -> File? =
            { b, d, n, x, y, cw, ch -> cropSave(b, d, n, x, y, cw, ch) }

        // go_btn_vn: locate the green "Tới" button STRUCTURALLY — the old
        // fixed rect (488,383) sat ~56 px too high and cropped row
        // background/title area, so it only ever matched its own source
        // row. The legacy rect remains only as a logged fallback.
        if (detectGreenGo(panel0, tplDir, log, goldCropper) == null) {
            log("harvest: WARNING no green button band found on panel_00 — falling back to legacy fixed go_btn_vn crop (488,383 145x62)")
            val goAvg = avgColor(panel0, 488, 383, 145, 62)
            log(
                "harvest: go_btn_vn fallback crop (488,383 145x62) avg RGB=(${goAvg.first},${goAvg.second},${goAvg.third})" +
                    " greenDominance=${goAvg.second - (goAvg.first + goAvg.third) / 2}"
            )
            cropSave(panel0, tplDir, "go_btn_vn.png", 488, 383, 145, 62)
        }
        cropTitles(panel0, 0, titlesDir, log, record)
        if (!claimSaved) {
            claimSaved = detectGoldClaim(panel0, tplDir, log, goldCropper) != null
        }
        var prevGray = AutoVision.toGray(panel0)
        panel0.recycle()

        // 5. Scroll series: save each frame, hunt the gold Claim button,
        // crop row titles. Stop at two consecutive stationary comparisons
        // or 10 scrolls.
        var still = 0
        var scrolls = 0
        var frameIdx = 0
        while (scrolls < MAX_HARVEST_SCROLLS) {
            driver.scrollList()
            scrolls++
            SystemClock.sleep(HARVEST_SCROLL_WAIT_MS)
            img = driver.shot()
            val gray = AutoVision.toGray(img)
            if (engine.stationary(prevGray, gray)) {
                still++
                log("harvest: stationary pair #$still at scroll $scrolls")
                if (still >= 2) {
                    log("harvest: list bottom reached")
                    break
                }
            } else {
                still = 0
            }
            frameIdx++
            val copy = img.copy(Bitmap.Config.ARGB_8888, false)
            save(copy, framesDir, String.format(java.util.Locale.US, "panel_%02d.png", frameIdx))
            if (!claimSaved) {
                claimSaved = detectGoldClaim(copy, tplDir, log, goldCropper) != null
            }
            cropTitles(copy, frameIdx, titlesDir, log, record)
            copy.recycle()
            prevGray = gray
        }

        // 6. Summary of everything written.
        log("harvest summary: ${written.size} files written")
        for (line in written) log("  written: $line")
        return "harvest region=${driver.regionId} frames=${frameIdx + 1} scrolls=$scrolls " +
            "claimSaved=$claimSaved files=${written.size} tplDir=${tplDir.absolutePath}"
    }

    /**
     * Row-title raw material from one panel frame: crops of x 50..485,
     * every 131 px starting at y=420, height 44, while the crop fits above
     * y=1560. Each written file is logged and passed to [record] for the
     * caller's harvest summary.
     */
    private fun cropTitles(
        src: Bitmap,
        frameIdx: Int,
        titlesDir: File,
        log: (String) -> Unit,
        record: (File) -> Unit
    ) {
        var idx = 0
        var y = TITLE_FIRST_Y
        while (y + TITLE_H < TITLE_MAX_BOTTOM) {
            val name = "title_f${frameIdx}_r${idx}.png"
            val cx = TITLE_X.coerceIn(0, maxOf(0, src.width - 1))
            val cy = y.coerceIn(0, maxOf(0, src.height - 1))
            val cw = TITLE_W.coerceAtMost(src.width - cx)
            val ch = TITLE_H.coerceAtMost(src.height - cy)
            if (cw > 0 && ch > 0) {
                val crop = Bitmap.createBitmap(src, cx, cy, cw, ch)
                val file = savePng(crop, titlesDir, name)
                crop.recycle()
                record(file)
                log("harvest saved ${file.absolutePath} (${cw}x$ch, ${file.length()} bytes)")
            }
            idx++
            y += TITLE_PITCH
        }
    }

    /**
     * Structural gold-Claim detection on one panel frame: scans the button
     * column ROI (x 480..640, list height) for a horizontal band whose
     * rows are predominantly gold/yellow in HSV. On the first qualifying
     * band, crops (bandX-5, bandY-5, 150, 55) via [cropper] as
     * claim_btn_vn.png and returns the file; null when no band qualifies.
     */
    private fun detectGoldClaim(
        src: Bitmap,
        tplDir: File,
        log: (String) -> Unit,
        cropper: (Bitmap, File, String, Int, Int, Int, Int) -> File?
    ): File? {
        val x0 = GOLD_ROI_X0
        val x1 = minOf(GOLD_ROI_X1, src.width)
        val y0 = GOLD_ROI_Y0
        val y1 = src.height
        if (x1 - x0 < 100 || y1 - y0 < GOLD_BAND_MIN_PX) return null
        var runStart = -1
        var y = y0
        while (y < y1) {
            val rowH = minOf(GOLD_ROW_H, y1 - y)
            val ratio = AutoVision.colorRatio(src, Rect(x0, y, x1, y + rowH), GOLD_HSV_LO, GOLD_HSV_HI)
            if (ratio >= GOLD_ROW_RATIO) {
                if (runStart < 0) runStart = y
            } else {
                if (runStart >= 0 && y - runStart >= GOLD_BAND_MIN_PX) {
                    return cropGoldBand(src, tplDir, log, cropper, x0, x1, runStart, y - runStart)
                }
                runStart = -1
            }
            y += GOLD_ROW_STEP
        }
        if (runStart >= 0 && y1 - runStart >= GOLD_BAND_MIN_PX) {
            return cropGoldBand(src, tplDir, log, cropper, x0, x1, runStart, y1 - runStart)
        }
        return null
    }

    private fun cropGoldBand(
        src: Bitmap,
        tplDir: File,
        log: (String) -> Unit,
        cropper: (Bitmap, File, String, Int, Int, Int, Int) -> File?,
        x0: Int,
        x1: Int,
        bandTop: Int,
        bandHeight: Int
    ): File? {
        // Leftmost gold pixel on the band's middle row = the button's left edge.
        val midY = (bandTop + bandHeight / 2).coerceAtMost(src.height - 1)
        val rowPx = IntArray(x1 - x0)
        src.getPixels(rowPx, 0, x1 - x0, x0, midY, x1 - x0, 1)
        var bandX = x0
        for (i in rowPx.indices) {
            if (AutoVision.hsvMatches(rowPx[i], GOLD_HSV_LO, GOLD_HSV_HI)) {
                bandX = x0 + i
                break
            }
        }
        log("harvest: gold band top=$bandTop height=$bandHeight leftEdge=$bandX — cropping claim_btn_vn.png")
        return cropper(src, tplDir, "claim_btn_vn.png", bandX - 5, bandTop - 5, 150, 55)
    }

    /**
     * Structural green "Tới" (Go) detection on panel_00: scans the button
     * column ROI (x 470..660, y 330..frame bottom) for horizontal bands of
     * bright-green rows — a row counts as a button row when >= 55% of the
     * pixels sampled in x 480..640 match the green HSV range, and a band
     * >= 24 px tall is a button (panel_00 shows ~8-9). The FIRST band is
     * cropped via [cropper] as go_btn_vn.png with a 3 px margin, its
     * x-extent taken from the leftmost/rightmost green pixel on the band's
     * middle row. Returns the file, or null when no band qualifies.
     */
    private fun detectGreenGo(
        src: Bitmap,
        tplDir: File,
        log: (String) -> Unit,
        cropper: (Bitmap, File, String, Int, Int, Int, Int) -> File?
    ): File? {
        val roiX0 = GREEN_ROI_X0
        val roiX1 = minOf(GREEN_ROI_X1, src.width)
        val sampleX0 = GREEN_SAMPLE_X0
        val sampleX1 = minOf(GREEN_SAMPLE_X1, src.width)
        val y0 = GREEN_ROI_Y0
        val y1 = src.height
        if (sampleX1 - sampleX0 < 100 || y1 - y0 < GREEN_BAND_MIN_PX) return null
        val rowW = sampleX1 - sampleX0
        val rowPx = IntArray(rowW)
        val bands = ArrayList<Pair<Int, Int>>() // (top, height)
        var runStart = -1
        var y = y0
        while (y < y1) {
            src.getPixels(rowPx, 0, rowW, sampleX0, y, rowW, 1)
            var match = 0
            for (p in rowPx) if (AutoVision.hsvMatches(p, GREEN_HSV_LO, GREEN_HSV_HI)) match++
            val isButtonRow = match.toFloat() / rowW >= GREEN_ROW_RATIO
            if (isButtonRow) {
                if (runStart < 0) runStart = y
            } else {
                if (runStart >= 0 && y - runStart >= GREEN_BAND_MIN_PX) {
                    bands.add(Pair(runStart, y - runStart))
                }
                runStart = -1
            }
            y += GREEN_ROW_STEP
        }
        if (runStart >= 0 && y1 - runStart >= GREEN_BAND_MIN_PX) {
            bands.add(Pair(runStart, y1 - runStart))
        }
        log("harvest: green go-button scan found ${bands.size} band(s) in ROI x $roiX0..$roiX1 y $y0..$y1")
        if (bands.isEmpty()) return null
        val bandTop = bands[0].first
        val bandHeight = bands[0].second
        // X-extent from the band's middle row over the full scan column.
        val midY = (bandTop + bandHeight / 2).coerceAtMost(src.height - 1)
        val midW = roiX1 - roiX0
        val midPx = IntArray(midW)
        src.getPixels(midPx, 0, midW, roiX0, midY, midW, 1)
        var left = -1
        var right = -1
        for (i in midPx.indices) {
            if (AutoVision.hsvMatches(midPx[i], GREEN_HSV_LO, GREEN_HSV_HI)) {
                if (left < 0) left = roiX0 + i
                right = roiX0 + i
            }
        }
        if (left < 0) {
            log("harvest: green band top=$bandTop height=$bandHeight but no green pixel on its middle row — no crop")
            return null
        }
        val cropX = left - GREEN_CROP_MARGIN
        val cropY = bandTop - GREEN_CROP_MARGIN
        val cropW = (right - left + 1) + 2 * GREEN_CROP_MARGIN
        val cropH = bandHeight + 2 * GREEN_CROP_MARGIN
        log(
            "harvest: green go bands=${bands.size} first bounds=($left,$bandTop ${(right - left + 1)}x$bandHeight)" +
                " — cropping go_btn_vn.png at ($cropX,$cropY ${cropW}x$cropH) (3px margin)"
        )
        return cropper(src, tplDir, "go_btn_vn.png", cropX, cropY, cropW, cropH)
    }

    /** Mean RGB of a rect (diagnostics for the fixed Go-button crop). */
    private fun avgColor(bmp: Bitmap, x: Int, y: Int, w: Int, h: Int): Triple<Int, Int, Int> {
        val cx = x.coerceIn(0, maxOf(0, bmp.width - 1))
        val cy = y.coerceIn(0, maxOf(0, bmp.height - 1))
        val cw = w.coerceAtMost(bmp.width - cx)
        val ch = h.coerceAtMost(bmp.height - cy)
        if (cw <= 0 || ch <= 0) return Triple(0, 0, 0)
        val px = IntArray(cw * ch)
        bmp.getPixels(px, 0, cw, cx, cy, cw, ch)
        var r = 0L
        var g = 0L
        var b = 0L
        for (p in px) {
            r += Color.red(p)
            g += Color.green(p)
            b += Color.blue(p)
        }
        val n = px.size.toLong()
        return Triple((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
    }

    /** Cheap FNV-1a hash over a strided grayscale sample — frame identity for logs. */
    private fun frameHash(bmp: Bitmap): String {
        val gray = AutoVision.toGray(bmp)
        var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
        val data = gray.data
        var i = 0
        while (i < data.size) {
            hash = (hash xor (data[i].toInt() and 0xFF).toLong()) * 1099511628211L
            i += 61
        }
        return String.format(java.util.Locale.US, "%016x", hash)
    }

    companion object {
        private const val TAG = "AntAutoScan"
        private const val EXTRA_REGION = "region"
        private const val EXTRA_MODE = "mode"
        private const val MODE_SCAN = "scan"
        private const val MODE_DUMP = "dump"
        private const val MODE_HARVEST = "harvest"
        private const val MODE_PROBE = "probe"

        // Points-line probe crops (720x1600 frame measurements): the strip
        // between the chest-milestone row (y~308..352) and the first quest
        // row, left half where the "Điểm N.Vụ Hằng Ngày: N" label sits.
        private const val PROBE_A_X = 0
        private const val PROBE_A_Y = 350
        private const val PROBE_B_X = 0
        private const val PROBE_B_Y = 405
        private const val PROBE_W = 400
        private const val PROBE_H = 55
        private const val MAX_DUMP_SCROLLS = 12
        private const val SETTLE_MS = 1_600L

        private const val MAX_HARVEST_SCROLLS = 10
        private const val HARVEST_BACK_WAIT_MS = 1_500L
        private const val HARVEST_OPEN_WAIT_MS = 3_000L
        private const val HARVEST_TAB_WAIT_MS = 2_500L
        private const val HARVEST_SCROLL_WAIT_MS = 1_200L

        // Row-title crop grid (720x1600 frame measurements).
        private const val TITLE_X = 50
        private const val TITLE_W = 435
        private const val TITLE_FIRST_Y = 420
        private const val TITLE_H = 44
        private const val TITLE_PITCH = 131
        private const val TITLE_MAX_BOTTOM = 1560

        // Gold Claim band scan (button column ROI + HSV gold range,
        // OpenCV scale H 0..179 / S,V 0..255).
        private const val GOLD_ROI_X0 = 480
        private const val GOLD_ROI_X1 = 640
        private const val GOLD_ROI_Y0 = 330
        private const val GOLD_ROW_STEP = 2
        private const val GOLD_ROW_H = 4
        private const val GOLD_ROW_RATIO = 0.55f
        private const val GOLD_BAND_MIN_PX = 24
        private val GOLD_HSV_LO = floatArrayOf(15f, 100f, 120f)
        private val GOLD_HSV_HI = floatArrayOf(35f, 255f, 255f)

        // Green Go band scan (button column ROI + HSV green range,
        // OpenCV scale H 0..179 / S,V 0..255; the button is a saturated
        // green gradient). Rows are sampled every 2 px over x 480..640;
        // a band >= 24 px tall is a button.
        private const val GREEN_ROI_X0 = 470
        private const val GREEN_ROI_X1 = 660
        private const val GREEN_SAMPLE_X0 = 480
        private const val GREEN_SAMPLE_X1 = 640
        private const val GREEN_ROI_Y0 = 330
        private const val GREEN_ROW_STEP = 2
        private const val GREEN_ROW_RATIO = 0.55f
        private const val GREEN_BAND_MIN_PX = 24
        private const val GREEN_CROP_MARGIN = 3
        private val GREEN_HSV_LO = floatArrayOf(35f, 80f, 80f)
        private val GREEN_HSV_HI = floatArrayOf(85f, 255f, 255f)
    }
}
