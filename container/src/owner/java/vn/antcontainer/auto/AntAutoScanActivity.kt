package vn.antcontainer.auto

import android.app.Activity
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import vn.antcontainer.LaunchDiagnostics

/**
 * M1 phase A entry point for the in-app auto (owner build only).
 *
 * Two read-only modes, both fully logged to logcat under tag "AntAutoScan"
 * and summarized in one line via LaunchDiagnostics:
 *
 * - mode=scan (default): run [DailyScanEngine] — open the Daily Quest
 *   panel, read the points, count quest rows screen by screen. No Claim
 *   taps, no quest Go taps, ever.
 * - mode=dump: capture calibration frames to
 *   getExternalFilesDir/antauto/frames/ — nest.png, panel_00.png, then one
 *   panel_NN.png per scroll until the list is stationary or 12 scrolls —
 *   then Back out to the nest. Used to calibrate the 720x1600 layout and
 *   harvest Vietnamese templates (design section 4).
 *
 * Trigger (host phone, region running):
 *   adb shell am start -n vn.antcontainer.experimental/vn.antcontainer.auto.AntAutoScanActivity
 *   adb shell am start -n ... --es mode dump --ei region 1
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
            val engine = DailyScanEngine(driver, assets, log)
            summary = when (mode) {
                MODE_DUMP -> runDump(driver, engine, log)
                MODE_SCAN -> {
                    val report = engine.scan()
                    "scan region=$region ${report.summaryLine()}"
                }
                else -> {
                    log("unknown mode '$mode' — expected '$MODE_SCAN' or '$MODE_DUMP'")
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

    /** Calibration frame dump; returns the one-line summary. */
    private fun runDump(driver: AntAutoDriver, engine: DailyScanEngine, log: (String) -> Unit): String {
        val base = getExternalFilesDir(null) ?: filesDir
        val dir = File(base, "antauto/frames")
        if (!dir.exists()) dir.mkdirs()
        val saved = ArrayList<String>()

        fun save(bmp: Bitmap, name: String) {
            val file = File(dir, name)
            FileOutputStream(file).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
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

    companion object {
        private const val TAG = "AntAutoScan"
        private const val EXTRA_REGION = "region"
        private const val EXTRA_MODE = "mode"
        private const val MODE_SCAN = "scan"
        private const val MODE_DUMP = "dump"
        private const val MAX_DUMP_SCROLLS = 12
        private const val SETTLE_MS = 1_600L
    }
}
