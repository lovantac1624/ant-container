package vn.antcontainer.auto

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import hieu9779.automate.core.detection.model.GrayImage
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
 *   Harvest v2 (M2) additionally writes BAND-RELATIVE row-title
 *   templates to templates_vn/rowtitles/rt_<seq>.png: for every
 *   structurally detected row band (green "Tới" / gold "Nhận") on every
 *   panel frame, the title line is cropped at the band-relative rect
 *   (48, bandTop+2, 320, 30) — the old titles/ grid is kept as raw
 *   material but its geometry caught title or reward lines depending
 *   on the scroll phase, so identification never uses it. Crops are
 *   deduplicated across overlapping screens by same-size NCC against
 *   the already-saved crops (conf >= 0.90 = same quest); seq is the
 *   panel traversal order.
 *   Harvest v3 (M2 phase C) fixes two defects the videos exposed:
 *   the scroll is now the SHORT ~400 px step of mode=run instead of
 *   the long fling (the fling carried the consume_ap and donate_tech
 *   rows past the capture window entirely), and the dedup library is
 *   SEEDED with the templates already on disk — known quests keep
 *   their seq numbers (the QuestCatalog mapping is keyed by them),
 *   genuinely new titles take fresh seqs, and comparisons run over
 *   ±8 px vertical shifts (the same-position NCC produced the
 *   rt_27/rt_28 duplicate templates).
 * - mode=run: the top-down run (DESIGN 2.3). Walks the panel from
 *   the top: CLAIM rows are tapped FOR REAL (a claimed quest
 *   leaves/sinks and the list pushes up, so a log-only dry run could
 *   never validate the flow) — after each claim the pass restarts on a
 *   fresh frame and points are re-read to verify. GO rows whose quest
 *   has an implemented handler (M2: worship, hatch, donate_tech,
 *   boost_output — see [QuestHandlers]) are executed FOR REAL: tap
 *   "Tới", run the
 *   handler on the destination screen, return to the panel, restart
 *   the pass so the claim path takes the completed quest. Remaining
 *   GO rows are log-only (TARGET-FOUND for the five M2 target quests,
 *   "pass" for the rest). The optional string extra "only"
 *   (comma-separated catalog keys) restricts which handlers may run
 *   this pass, for staged live tests; default is all implemented
 *   handlers.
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
        val only = intent?.getStringExtra(EXTRA_ONLY)
        Thread({ run(region, mode, only) }, "AntAutoScan").start()
        finish()
    }

    private fun run(region: Int, mode: String, only: String?) {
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
                MODE_RUN -> runRun(driver, engine, store, log, only)
                MODE_SCAN -> {
                    val report = engine.scan()
                    "scan region=$region ${report.summaryLine()}"
                }
                else -> {
                    log("unknown mode '$mode' — expected '$MODE_SCAN', '$MODE_DUMP', '$MODE_HARVEST', '$MODE_PROBE' or '$MODE_RUN'")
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

        // Harvest v2/v3 state: band-relative row-title templates.
        // Dedup compares each fresh crop against ALL templates in the
        // library (a row stays visible across several overlapping
        // screens, not just the previous one); >= RT_DEDUP_CONF means
        // same quest. Harvest v3 SEEDS the library with the templates
        // already on disk before the traversal starts, so known
        // quests keep their seq numbers (the QuestCatalog seq->quest
        // mapping is keyed by the rt_<seq> file indices) and only
        // genuinely new titles take fresh seqs.
        val rowTitlesDir = store.rowTitlesDir
        rowTitlesDir.mkdirs()
        val savedRowTitles = ArrayList<Pair<Int, GrayImage>>()
        var rtSeq = 0
        val rtNameRx = Regex("""rt_(\d+)\.png""")
        val seedFiles = rowTitlesDir.listFiles()
            ?.filter { rtNameRx.matches(it.name) }
            ?.sortedBy { rtNameRx.matchEntire(it.name)!!.groupValues[1].toInt() }
            ?: emptyList()
        for (f in seedFiles) {
            val seq = rtNameRx.matchEntire(f.name)!!.groupValues[1].toInt()
            val bmp = try {
                BitmapFactory.decodeFile(f.absolutePath)
            } catch (error: Throwable) {
                null
            }
            if (bmp != null) {
                savedRowTitles.add(Pair(seq, AutoVision.toGray(bmp)))
                bmp.recycle()
                if (seq >= rtSeq) rtSeq = seq + 1
            } else {
                log("harvest rowtitles: seed file ${f.name} failed to decode — seq $seq is NOT reserved")
            }
        }
        if (savedRowTitles.isNotEmpty()) {
            val first = savedRowTitles.first().second
            log(
                "harvest rowtitles: seeded ${savedRowTitles.size} existing template(s) " +
                    "(seqs ${savedRowTitles.first().first}..${savedRowTitles.last().first}, ${first.width}x${first.height}); " +
                    "new titles get fresh seqs from $rtSeq"
            )
        } else {
            log("harvest rowtitles: no existing templates to seed — traversal starts at seq 0")
        }
        val newRowTitleSeqs = ArrayList<Int>()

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

        /**
         * Band-relative row titles of one panel frame (harvest v2/v3):
         * every structurally detected band contributes its title-line
         * crop at [DailyScanEngine.titleRectFor]; a crop that matches
         * a library template at >= [RT_DEDUP_CONF] is the same quest
         * seen again on an overlapping screen and is skipped,
         * otherwise it is saved as rt_<seq>.png under the next fresh
         * seq. The comparison is OFFSET-TOLERANT (harvest v3): band
         * detection can place the same row's band top a few px apart
         * between screens, so every library template is scored over
         * vertical shifts ±[RT_DEDUP_SHIFT_PX] and the best shift
         * counts — the plain same-position NCC produced the rt_27/28
         * duplicates of rt_21/23 (VIDEO_FINDINGS).
         */
        fun cropRowTitles(src: Bitmap, frameIdx: Int) {
            val bands = engine.detectBands(src)
            log("harvest rowtitles: frame $frameIdx bands=${bands.size}")
            for (band in bands) {
                val rect = engine.titleRectFor(band.rect.top, src.width, src.height)
                val cx = rect.left.coerceIn(0, maxOf(0, src.width - 1))
                val cy = rect.top.coerceIn(0, maxOf(0, src.height - 1))
                val cw = rect.width().coerceAtMost(src.width - cx)
                val ch = rect.height().coerceAtMost(src.height - cy)
                if (cw <= 0 || ch <= 0) continue
                val crop = Bitmap.createBitmap(src, cx, cy, cw, ch)
                val gray = AutoVision.toGray(crop)
                var dupSeq = -1
                var dupConf = 0f
                var dupShift = 0
                for ((savedSeq, savedTpl) in savedRowTitles) {
                    for (dy in -RT_DEDUP_SHIFT_PX..RT_DEDUP_SHIFT_PX) {
                        val conf = AutoVision.nccSameSizeShiftY(gray, savedTpl, dy)
                        if (conf > dupConf) {
                            dupConf = conf
                            dupSeq = savedSeq
                            dupShift = dy
                        }
                    }
                }
                if (dupSeq >= 0 && dupConf >= RT_DEDUP_CONF) {
                    log(
                        "harvest rowtitle dedup: frame $frameIdx kind=${band.kind} bandTop=${band.rect.top} " +
                            "matches rt_$dupSeq conf=${String.format(java.util.Locale.US, "%.3f", dupConf)} " +
                            "shiftY=$dupShift — skipped"
                    )
                    crop.recycle()
                    continue
                }
                val newSeq = rtSeq
                val file = save(crop, rowTitlesDir, "rt_$newSeq.png")
                savedRowTitles.add(Pair(newSeq, gray))
                rtSeq++
                newRowTitleSeqs.add(newSeq)
                val quest = engine.questKeyForSeq(newSeq)
                if (quest != null) {
                    log("harvest rowtitle saved seq=$newSeq kind=${band.kind} bandTop=${band.rect.top} quest=$quest file=${file.absolutePath}")
                } else {
                    log(
                        "harvest rowtitle saved seq=$newSeq kind=${band.kind} bandTop=${band.rect.top} file=${file.absolutePath} — " +
                            "NEW title with NO verified quest mapping yet (reports seq-only until mapped in QuestCatalog)"
                    )
                }
                crop.recycle()
            }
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
        cropRowTitles(panel0, 0)
        if (!claimSaved) {
            claimSaved = detectGoldClaim(panel0, tplDir, log, goldCropper) != null
        }
        var prevGray = AutoVision.toGray(panel0)
        panel0.recycle()

        // 5. Scroll series: save each frame, hunt the gold Claim button,
        // crop row titles. Stop at two consecutive stationary comparisons
        // or MAX_HARVEST_SCROLLS scrolls. Harvest v3 scrolls with the
        // SHORT ~400 px step of mode=run instead of the driver's long
        // fling — the fling carried whole rows (consume_ap, donate_tech)
        // past the capture window so they were never harvested
        // (VIDEO_FINDINGS).
        var still = 0
        var scrolls = 0
        var frameIdx = 0
        while (scrolls < MAX_HARVEST_SCROLLS) {
            val swx = 360 * w / 720
            val swy1 = 1150 * h / 1600
            val swy2 = 750 * h / 1600
            log("harvest: short scroll ($swx,$swy1)->($swx,$swy2)")
            driver.swipe(swx, swy1, swx, swy2, 450)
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
            cropRowTitles(copy, frameIdx)
            copy.recycle()
            prevGray = gray
        }

        // 6. Summary of everything written.
        log("harvest summary: ${written.size} files written")
        for (line in written) log("  written: $line")
        return "harvest region=${driver.regionId} frames=${frameIdx + 1} scrolls=$scrolls " +
            "claimSaved=$claimSaved rowTitles=${savedRowTitles.size} " +
            "newRowTitleSeqs=[${newRowTitleSeqs.joinToString(",")}] files=${written.size} tplDir=${tplDir.absolutePath}"
    }

    // -- run (top-down, M2) --------------------------------------------------------

    /**
     * The top-down run loop (DESIGN 2.3) with REAL claim taps and,
     * since M2 phase B, REAL quest handlers.
     *
     * Why claims are real: in the game a claimed quest leaves or
     * sinks and the rows below push up, so a log-only dry run never
     * changes the list state and cannot validate the flow. Claiming a
     * completed quest is always the desired action, so CLAIM rows are
     * tapped for real: tap the gold band's center, wait, then RE-READ
     * the panel from the top of the current view (fresh frame, fresh
     * identification — stale row coordinates are never reused) and
     * verify via the button's disappearance and/or a points increase.
     * A button that survives gets ONE retry, then a warning, and the
     * row is left alone for the rest of the run.
     *
     * GO rows whose quest has an implemented handler ([QuestHandlers])
     * and is allowed by the "only" extra run FOR REAL, top-down: tap
     * the row's "Tới" button (the game's own navigation), wait for
     * the destination screen, run the handler, then return to the
     * panel via [DailyScanEngine.returnToPanel] and restart the pass
     * on a fresh frame — when the quest completed, its row now shows
     * CLAIM and the claim path above takes it and verifies the points
     * increase. Each handler result is logged as
     * "HANDLER <key> result=<status> note=<note>". A handler that
     * FAILS twice is marked failed for the rest of the run (the
     * Python 2-strike) and its row is passed over from then on; a
     * handler that returned done is not re-run. Remaining GO rows are
     * log-only: TARGET-FOUND for the five M2 target quests, "pass"
     * otherwise. Rows already logged in the current pass are tracked
     * by titleId and not re-logged; the passed-set resets after any
     * claim, handler run or scroll, so each fresh view is judged on
     * what it actually shows.
     *
     * The pass ends at the list bottom (two consecutive stationary
     * scrolls, or two consecutive scrolls revealing no new rows), the
     * iteration cap, or the time cap — whichever comes first. The
     * panel is closed on the way out. Interlock refusals propagate to
     * the caller's ABORTED handling.
     */
    private fun runRun(
        driver: AntAutoDriver,
        engine: DailyScanEngine,
        store: TemplateStore,
        log: (String) -> Unit,
        onlyRaw: String?
    ): String {
        val region = driver.regionId
        if (!driver.ensureGameRunning()) {
            log("run aborted: no live session for region $region")
            return "run region=$region aborted=no-session claims=0"
        }
        // "only" extra: comma-separated catalog keys allowed to run
        // their handlers this pass (staged live tests). Null = all
        // implemented handlers.
        val onlySet: Set<String>? = onlyRaw
            ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
        val allowedHandlers: Set<String> =
            QuestHandlers.IMPLEMENTED.filter { onlySet == null || it in onlySet }.toSet()
        log("run: implemented handlers=${QuestHandlers.IMPLEMENTED} only=${onlySet ?: "all"} -> allowed=$allowedHandlers")
        val startMs = SystemClock.elapsedRealtime()
        var claims = 0
        var iterations = 0
        var pointsStart: Int? = null
        var pointsNow: Int? = null
        val rowsSeen = LinkedHashSet<Int>()
        val targetsFound = LinkedHashSet<String>()
        val claimAttempts = HashMap<String, Int>()
        // Handler bookkeeping for the whole run: attempts and failures
        // per quest key, the last result per key (for the summary),
        // keys whose handler failed twice (dead for this run) and keys
        // whose handler already returned done (never re-run).
        val handlerAttempts = HashMap<String, Int>()
        val handlerFails = HashMap<String, Int>()
        val handlerResults = LinkedHashMap<String, String>()
        val handlerDead = HashSet<String>()
        val handlerDone = HashSet<String>()
        var aborted: String? = null
        try {
            var img = engine.openDailyPanel()
            val (pts0, _) = engine.readPoints(img)
            pointsStart = pts0
            pointsNow = pts0
            log("run: panel open, points=${pts0 ?: "?"} — top-down pass begins (claims REAL, handlers REAL for allowed=$allowedHandlers)")
            val passed = HashSet<String>()
            var stillStreak = 0
            var noNewStreak = 0
            var done = false
            while (!done) {
                if (iterations >= RUN_MAX_ITERATIONS) {
                    log("run: iteration cap $RUN_MAX_ITERATIONS reached — pass ends")
                    break
                }
                if (SystemClock.elapsedRealtime() - startMs >= RUN_MAX_MS) {
                    log("run: time cap ${RUN_MAX_MS}ms reached — pass ends")
                    break
                }
                iterations++
                val rows = engine.identifyRows(img)
                log("run pass $iterations: ${rows.size} visible row(s)")
                var claimedThisPass = false
                var handledThisPass = false
                for (row in rows) {
                    val seq = row.titleSeq
                    if (seq != null) rowsSeen.add(seq)
                    val key = seq?.let { engine.questKeyForSeq(it) }
                    // Passed-set / attempt key: the titleId when known;
                    // unmatched rows fall back to a coarse band-position
                    // key (positions are only stable within one view,
                    // and the set resets on claim/scroll anyway).
                    val passKey = seq?.toString() ?: "band@${row.centerY / 65}"
                    if (row.kind == DailyScanEngine.KIND_CLAIM) {
                        val attemptsSoFar = claimAttempts.getOrDefault(passKey, 0)
                        if (attemptsSoFar >= RUN_MAX_CLAIM_ATTEMPTS) {
                            if (passKey !in passed) {
                                log("pass seq=${seq ?: "?"} quest=${key ?: "unknown"} kind=claim (claim attempts exhausted)")
                                passed.add(passKey)
                            }
                            continue
                        }
                        // REAL claim: tap, wait, re-read from the top
                        // of the current view, verify.
                        val (before, _) = engine.readPoints(img)
                        if (before != null) pointsNow = before
                        var success = false
                        var attempt = attemptsSoFar
                        while (attempt < RUN_MAX_CLAIM_ATTEMPTS && !success) {
                            attempt++
                            claimAttempts[passKey] = attempt
                            log("run: claiming seq=${seq ?: "?"} quest=${key ?: "unknown"} attempt $attempt/$RUN_MAX_CLAIM_ATTEMPTS — tap (${row.centerX},${row.centerY})")
                            driver.tap(row.centerX, row.centerY)
                            SystemClock.sleep(RUN_CLAIM_WAIT_MS)
                            img = driver.shot()
                            val (after, _) = engine.readPoints(img)
                            if (after != null) pointsNow = after
                            val rowsAfter = engine.identifyRows(img)
                            val stillThere = if (seq != null) {
                                rowsAfter.any { it.kind == DailyScanEngine.KIND_CLAIM && it.titleSeq == seq }
                            } else {
                                rowsAfter.any {
                                    it.kind == DailyScanEngine.KIND_CLAIM &&
                                        Math.abs(it.centerY - row.centerY) <= 65
                                }
                            }
                            val gained = before != null && after != null && after > before
                            success = !stillThere || gained
                            log(
                                "run: claim attempt $attempt result: goldStillThere=$stillThere " +
                                    "points ${before ?: "?"} -> ${after ?: "?"} success=$success"
                            )
                            if (!success && attempt < RUN_MAX_CLAIM_ATTEMPTS) {
                                log("run: claim not confirmed — retrying once")
                            }
                        }
                        if (success) {
                            claims++
                            log("CLAIMED seq=${seq ?: "?"} quest=${key ?: "unknown"} pointsBefore=${before ?: "?"} pointsAfter=${pointsNow ?: "?"}")
                        } else {
                            log("run: CLAIM-WARN seq=${seq ?: "?"} quest=${key ?: "unknown"} gold button still present after $attempt attempt(s) — moving on")
                        }
                        claimedThisPass = true
                        break // restart the pass on the fresh frame
                    }
                    // GO row with an implemented handler: run it for
                    // real (unless excluded by "only", already done,
                    // or dead from two failures). The handler branch
                    // breaks out of the row loop and restarts the pass
                    // on a fresh frame, like a claim does.
                    val handler = key?.let { QuestHandlers.handlerFor(it) }
                    if (key != null && handler != null) {
                        if (key !in allowedHandlers) {
                            if (passKey !in passed) {
                                passed.add(passKey)
                                log("pass seq=${seq ?: "?"} quest=$key kind=go (handler implemented but excluded by only=[${onlySet?.joinToString(",")}])")
                            }
                            continue
                        }
                        if (key in handlerDead) {
                            if (passKey !in passed) {
                                passed.add(passKey)
                                log("pass seq=${seq ?: "?"} quest=$key kind=go (handler failed twice — left alone for the rest of the run)")
                            }
                            continue
                        }
                        if (key in handlerDone) {
                            if (passKey !in passed) {
                                passed.add(passKey)
                                log("pass seq=${seq ?: "?"} quest=$key kind=go (handler done — row not yet showing claim)")
                            }
                            continue
                        }
                        val reward = engine.questRewardFor(key)
                        log(
                            "run: GO quest=$key seq=${seq ?: "?"} reward=${reward ?: "?"} — tapping Tới at " +
                                "(${row.centerX},${row.centerY}); handler starts after ${RUN_GO_WAIT_MS}ms"
                        )
                        driver.tap(row.centerX, row.centerY)
                        SystemClock.sleep(RUN_GO_WAIT_MS)
                        val ctx = QuestHandlerContext(driver, engine, store, log)
                        val result = try {
                            handler(ctx)
                        } catch (error: AutoInterlockException) {
                            // Safety stop: never swallow an interlock trip.
                            throw error
                        } catch (error: Throwable) {
                            QuestHandlers.Result(
                                "failed",
                                "handler threw ${error.javaClass.simpleName}: ${error.message}"
                            )
                        }
                        log("HANDLER $key result=${result.status} note=${result.note}")
                        val attempts = (handlerAttempts[key] ?: 0) + 1
                        handlerAttempts[key] = attempts
                        handlerResults[key] = result.status
                        if (result.status == "done") {
                            handlerDone.add(key)
                        }
                        if (result.status == "failed") {
                            val fails = (handlerFails[key] ?: 0) + 1
                            handlerFails[key] = fails
                            if (fails >= 2) {
                                handlerDead.add(key)
                                log("run: handler $key failed twice (attempts=$attempts) — marked failed for the rest of the run")
                            }
                        }
                        // Back to the daily panel, then restart the
                        // pass on a fresh frame: if the quest
                        // completed, its row now shows CLAIM and the
                        // claim path takes it (verifying the points).
                        val backOk = engine.returnToPanel()
                        log("run: returnToPanel after handler $key -> $backOk")
                        if (!backOk) {
                            log("run: WARNING panel not restored after handler $key — continuing cautiously on the current frame")
                        }
                        img = driver.shot()
                        val (ptsAfter, _) = engine.readPoints(img)
                        if (ptsAfter != null) pointsNow = ptsAfter
                        handledThisPass = true
                        break // restart the pass on the fresh frame
                    }
                    // GO row without a handler: log-only.
                    if (passKey in passed) continue
                    passed.add(passKey)
                    if (key != null && key in QuestCatalog.M2_TARGETS) {
                        targetsFound.add(key)
                        log("TARGET-FOUND seq=${seq ?: "?"} quest=$key at (${row.centerX},${row.centerY})")
                    } else {
                        log("pass seq=${seq ?: "?"} quest=${key ?: "unknown"} kind=${row.kind}")
                    }
                }
                if (claimedThisPass || handledThisPass) {
                    passed.clear()
                    stillStreak = 0
                    noNewStreak = 0
                    continue
                }
                // Everything visible has been logged this pass: one
                // short scroll step (~400 reference px), then judge the
                // new view.
                val preGray = AutoVision.toGray(img)
                val seenBefore = HashSet(rowsSeen)
                val sx = 360 * img.width / 720
                val sy1 = 1150 * img.height / 1600
                val sy2 = 750 * img.height / 1600
                log("run: pass complete — short scroll ($sx,$sy1)->($sx,$sy2)")
                driver.swipe(sx, sy1, sx, sy2, 450)
                SystemClock.sleep(RUN_SETTLE_MS)
                img = driver.shot()
                passed.clear()
                if (engine.stationary(preGray, AutoVision.toGray(img))) {
                    stillStreak++
                    log("run: scroll left the frame stationary (streak $stillStreak/2)")
                } else {
                    stillStreak = 0
                }
                val newSeqs = engine.identifyRows(img)
                    .mapNotNull { it.titleSeq }
                    .filter { it !in seenBefore }
                if (newSeqs.isEmpty()) {
                    noNewStreak++
                    log("run: scroll revealed no new rows (streak $noNewStreak/2)")
                } else {
                    noNewStreak = 0
                    log("run: scroll revealed new seqs $newSeqs")
                }
                if (stillStreak >= 2 || noNewStreak >= 2) {
                    log("run: list bottom reached (stationary streak=$stillStreak, no-new streak=$noNewStreak) — pass ends")
                    done = true
                }
            }
        } catch (error: AutoInterlockException) {
            // Safety stop: propagate to the entry point's ABORTED handling.
            throw error
        } catch (error: Throwable) {
            aborted = "${error.javaClass.simpleName}: ${error.message}"
            log("run aborted: $aborted")
        } finally {
            engine.closePanel()
        }
        val handlerSummary = handlerResults.entries.joinToString(",") { "${it.key}:${it.value}" }
        return "run region=$region points=${pointsStart ?: "?"}->${pointsNow ?: "?"} " +
            "rowsSeen=${rowsSeen.size} targetsFound=[${targetsFound.joinToString(",")}] " +
            "claims=$claims handlers=[$handlerSummary] iterations=$iterations" +
            (aborted?.let { " aborted=$it" } ?: "")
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
        private const val EXTRA_ONLY = "only"
        private const val MODE_SCAN = "scan"
        private const val MODE_DUMP = "dump"
        private const val MODE_HARVEST = "harvest"
        private const val MODE_PROBE = "probe"
        private const val MODE_RUN = "run"

        // Run caps: the pass is bounded in both iterations and wall
        // time; a claim gets at most 2 taps total per row for the
        // whole run; a handler that fails twice is dead for the run.
        private const val RUN_MAX_ITERATIONS = 40
        private const val RUN_MAX_MS = 20 * 60 * 1000L
        private const val RUN_MAX_CLAIM_ATTEMPTS = 2
        private const val RUN_CLAIM_WAIT_MS = 1_200L
        private const val RUN_SETTLE_MS = 1_600L

        // Wait between tapping a quest's "Tới" button and invoking its
        // handler — the Python goto() used wait=3.5 after the Go tap
        // for the destination screen to load.
        private const val RUN_GO_WAIT_MS = 3_500L

        // Harvest row-title dedup: an offset-tolerant NCC at or above
        // this against a library template means the same quest; the
        // comparison scans vertical shifts of ±RT_DEDUP_SHIFT_PX px
        // (harvest v3 — band tops jitter a few px between screens).
        private const val RT_DEDUP_CONF = 0.90f
        private const val RT_DEDUP_SHIFT_PX = 8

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

        // Short ~400 px scroll steps need more of them to walk the
        // whole list than the old long fling did (harvest v3).
        private const val MAX_HARVEST_SCROLLS = 24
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
