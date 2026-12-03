package vn.antcontainer.auto

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import hieu9779.automate.core.detection.model.GrayImage

/**
 * Per-quest handlers for the top-down run (DESIGN 2.3) — M2 phase B.
 *
 * The run loop in [AntAutoScanActivity] owns navigation: it taps the
 * quest row's "Tới" (Go) button, waits for the destination screen,
 * then invokes the handler found here via [QuestHandlers.handlerFor];
 * after the handler returns, the loop returns to the daily panel,
 * re-identifies the rows and takes the CLAIM through the normal claim
 * path when the quest completed. A handler therefore only performs
 * the in-game action on its destination screen, safely, and reports
 * (status, note) with status done | partial | failed | skipped — the
 * vocabulary of the Python handlers this ports.
 *
 * FLOWS are ported from `~/workspace/vmos-auto/handlers.py`
 * (h_worship, h_hatch); the EN templates and 720x1280 coordinates are
 * NOT — this rig is the 720x1600 Vietnamese UI, so detection here is
 * STRUCTURAL (HSV color blobs, the same ranges the panel band scan
 * uses) and all geometry is reference-frame constants scaled to the
 * actual frame.
 *
 * Safety invariants (hard, DESIGN 5.2 — the Python checks preserved):
 * - No tap ever lands on a button whose cost area shows the diamond
 *   gem icon. Every cost-carrying button a handler is about to tap is
 *   checked first with [QuestHandlerContext.gemCheck] (the Python
 *   gem_in, template match at 0.80 over the cost area). GEM -> the
 *   handler aborts without tapping; UNREADABLE (template missing or
 *   area too small to hold it) fails closed the same way.
 * - No "Train Now" / instant-finish style button is ever tapped —
 *   these handlers tap only the worship thumb and the hatch buttons
 *   they positively identified.
 * - Every input goes through the [AntDriver], which re-checks the
 *   customer interlock before each shot/tap/swipe; an interlock trip
 *   throws [AutoInterlockException] out of the handler and stops the
 *   whole run.
 */
class QuestHandlerContext(
    val driver: AntDriver,
    val engine: DailyScanEngine,
    val store: TemplateStore,
    val log: (String) -> Unit
) {
    fun shot(): Bitmap = driver.shot()

    fun tap(x: Int, y: Int): Boolean = driver.tap(x, y)

    fun sleep(ms: Long) = SystemClock.sleep(ms)

    /** Outcome of the diamond check on one cost area. */
    enum class GemCheck { GEM, NO_GEM, UNREADABLE }

    private var gemTpl: GrayImage? = null
    private var gemTplTried = false

    /** The bundled gem/diamond icon template (asset antauto/templates/gem_icon.png). */
    fun gemTemplate(): GrayImage? {
        if (!gemTplTried) {
            gemTplTried = true
            gemTpl = store.load("gem_icon.png")
            if (gemTpl == null) {
                log("gem check: gem_icon.png template UNAVAILABLE — every cost check fails closed (UNREADABLE)")
            }
        }
        return gemTpl
    }

    /**
     * Diamond check on [rect] of [img] — port of the Python gem_in
     * (template match at [GEM_THRESHOLD]). Fail-closed: when the
     * template is missing, or the rect is too small to hold the
     * template (a match search would silently find nothing), the
     * answer is [GemCheck.UNREADABLE] and the caller must treat the
     * button as untappable.
     */
    fun gemCheck(img: Bitmap, rect: Rect): GemCheck {
        val tpl = gemTemplate() ?: return GemCheck.UNREADABLE
        val r = Rect(rect)
        if (r.left < 0) r.left = 0
        if (r.top < 0) r.top = 0
        if (r.right > img.width) r.right = img.width
        if (r.bottom > img.height) r.bottom = img.height
        if (r.width() < tpl.width || r.height() < tpl.height) {
            log("gem check: rect $rect too small to hold the ${tpl.width}x${tpl.height} gem template — UNREADABLE")
            return GemCheck.UNREADABLE
        }
        val gray = AutoVision.toGray(img)
        val m = AutoVision.find(gray, tpl, r, GEM_THRESHOLD)
        if (m != null) {
            log("gem check: GEM FOUND at (${m.x},${m.y}) conf=${fmt(m.confidence)} in $r — tap forbidden")
            return GemCheck.GEM
        }
        return GemCheck.NO_GEM
    }

    companion object {
        /** Python gem_in matched the gem icon at 0.80. */
        private const val GEM_THRESHOLD = 0.80f

        private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.3f", v)
    }
}

/**
 * The handler registry, keyed by catalog quest key. Handlers 3-5
 * (donate_tech, get_supplies, harvest_peanut) plug in here next phase
 * by adding one `when` branch and one function each.
 */
object QuestHandlers {

    /** Handler outcome: status done | partial | failed | skipped, plus a log note. */
    data class Result(val status: String, val note: String)

    /** Catalog keys with an implemented handler. */
    val IMPLEMENTED: Set<String> = setOf("worship", "hatch")

    fun handlerFor(key: String): ((QuestHandlerContext) -> Result)? = when (key) {
        "worship" -> ::worship
        "hatch" -> ::hatch
        else -> null
    }

    // -- structural color blobs ---------------------------------------------------

    /** One connected region of HSV-matching pixels, in frame coordinates. */
    private data class ColorBlob(val rect: Rect, val areaPx: Int, val fillRatio: Float)

    /** A connected component on a sampled boolean grid (cell coordinates). */
    private data class CellComp(
        val minCx: Int, val minCy: Int, val maxCx: Int, val maxCy: Int, val cells: Int
    )

    /** 8-connected components of [mask] (row-major, [gw] x [gh]). */
    private fun cellComponents(mask: BooleanArray, gw: Int, gh: Int): List<CellComp> {
        val seen = BooleanArray(gw * gh)
        val stack = IntArray(gw * gh)
        val out = ArrayList<CellComp>()
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var sp = 0
            stack[sp++] = start
            seen[start] = true
            var minCx = gw
            var maxCx = -1
            var minCy = gh
            var maxCy = -1
            var cells = 0
            while (sp > 0) {
                val idx = stack[--sp]
                cells++
                val cx = idx % gw
                val cy = idx / gw
                if (cx < minCx) minCx = cx
                if (cx > maxCx) maxCx = cx
                if (cy < minCy) minCy = cy
                if (cy > maxCy) maxCy = cy
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = cx + dx
                        val ny = cy + dy
                        if (nx < 0 || ny < 0 || nx >= gw || ny >= gh) continue
                        val nIdx = ny * gw + nx
                        if (mask[nIdx] && !seen[nIdx]) {
                            seen[nIdx] = true
                            stack[sp++] = nIdx
                        }
                    }
                }
            }
            out.add(CellComp(minCx, minCy, maxCx, maxCy, cells))
        }
        return out
    }

    /**
     * Connected blobs of pixels whose HSV falls in [hsvLo]..[hsvHi]
     * inside [roi], sampled every [step] px. Blob rects are bounding
     * boxes in frame coordinates; [ColorBlob.fillRatio] is the share
     * of the bounding box (in sampled cells) the blob actually fills.
     */
    private fun findColorBlobs(
        img: Bitmap,
        roi: Rect,
        hsvLo: FloatArray,
        hsvHi: FloatArray,
        step: Int
    ): List<ColorBlob> {
        val r = Rect(roi)
        if (r.left < 0) r.left = 0
        if (r.top < 0) r.top = 0
        if (r.right > img.width) r.right = img.width
        if (r.bottom > img.height) r.bottom = img.height
        if (r.width() <= 0 || r.height() <= 0) return emptyList()
        val gw = (r.width() + step - 1) / step
        val gh = (r.height() + step - 1) / step
        val mask = BooleanArray(gw * gh)
        for (cy in 0 until gh) {
            val y = r.top + cy * step
            for (cx in 0 until gw) {
                val x = r.left + cx * step
                mask[cy * gw + cx] = AutoVision.hsvMatches(img.getPixel(x, y), hsvLo, hsvHi)
            }
        }
        return cellComponents(mask, gw, gh).map { comp ->
            val rect = Rect(
                r.left + comp.minCx * step,
                r.top + comp.minCy * step,
                minOf(r.right, r.left + (comp.maxCx + 1) * step),
                minOf(r.bottom, r.top + (comp.maxCy + 1) * step)
            )
            val boxCells = (comp.maxCx - comp.minCx + 1) * (comp.maxCy - comp.minCy + 1)
            ColorBlob(
                rect,
                comp.cells * step * step,
                if (boxCells > 0) comp.cells.toFloat() / boxCells else 0f
            )
        }
    }

    /** Mean absolute grayscale difference of two same-size frames over [roi] (full frame when null). */
    private fun meanAbsDiff(a: GrayImage, b: GrayImage, roi: Rect?): Float {
        if (a.width != b.width || a.height != b.height) return Float.MAX_VALUE
        val r = roi ?: Rect(0, 0, a.width, a.height)
        val x0 = maxOf(0, r.left)
        val y0 = maxOf(0, r.top)
        val x1 = minOf(a.width, r.right)
        val y1 = minOf(a.height, r.bottom)
        if (x1 <= x0 || y1 <= y0) return 0f
        var sum = 0L
        var count = 0L
        for (y in y0 until y1) {
            val off = y * a.width
            for (x in x0 until x1) {
                val d = (a.data[off + x].toInt() and 0xFF) - (b.data[off + x].toInt() and 0xFF)
                sum += if (d < 0) -d else d
                count++
            }
        }
        return if (count == 0L) 0f else sum.toFloat() / count
    }

    /**
     * Loose "some non-gem cost icon is drawn on this button" test for
     * the hatch egg-cost branch: a compact bright non-green graphic
     * (the egg icon) inside the button rect, as opposed to the plain
     * label of a free button. Bright = luma > 140; text strokes are
     * thin and small, an egg icon is a solid-ish oval — the component
     * must be at least [ICON_MIN_W]x[ICON_MIN_H] with a solid area.
     * This only classifies the button for the log and the branch
     * choice; the tap itself is always gated by the gem check.
     */
    private fun costIconPresent(img: Bitmap, buttonRect: Rect): Boolean {
        val r = Rect(buttonRect)
        if (r.left < 0) r.left = 0
        if (r.top < 0) r.top = 0
        if (r.right > img.width) r.right = img.width
        if (r.bottom > img.height) r.bottom = img.height
        val w = r.width()
        val h = r.height()
        if (w < 40 || h < 20) return false
        val mask = BooleanArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = img.getPixel(r.left + x, r.top + y)
                val luma = 0.299 * ((c ushr 16) and 0xFF) +
                    0.587 * ((c ushr 8) and 0xFF) +
                    0.114 * (c and 0xFF)
                mask[y * w + x] = luma > ICON_LUMA_MIN &&
                    !AutoVision.hsvMatches(c, GREEN_HSV_LO, GREEN_HSV_HI)
            }
        }
        val minW = maxOf(6, ICON_MIN_W * img.width / REF_W)
        val maxW = maxOf(minW + 1, ICON_MAX_W * img.width / REF_W)
        val minH = maxOf(6, ICON_MIN_H * img.height / REF_H)
        val maxH = maxOf(minH + 1, ICON_MAX_H * img.height / REF_H)
        val minArea = ICON_MIN_AREA * img.width * img.height / (REF_W * REF_H)
        return cellComponents(mask, w, h).any { comp ->
            val bw = comp.maxCx - comp.minCx + 1
            val bh = comp.maxCy - comp.minCy + 1
            bw in minW..maxW && bh in minH..maxH && comp.cells >= minArea
        }
    }

    // -- geometry helpers (reference frame 720x1600) -------------------------------

    private fun sx(frameW: Int, ref: Int) = ref * frameW / REF_W
    private fun sy(frameH: Int, ref: Int) = ref * frameH / REF_H

    private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.3f", v)

    // -- a. Worship -----------------------------------------------------------------

    /**
     * Port of h_worship's action (its goto/claim pre-checks are the
     * run loop's job here). On the Personal Power ranking screen
     * ("BXH Sức Mạnh Cá Nhân"), the tappable worship control is the
     * GOLD thumbs-up at the right end of a ranking row: scan the right
     * column ROI for a gold blob of plausible thumb size and tap the
     * topmost one. Python then trusted the tap; here the tap is
     * verified — the blob must stop being gold (turned grey) or the
     * ROI must change. A same-size GREY blob with no gold anywhere
     * means today's worship is already done. No blob at all = the
     * ranking screen was not reached (or its layout moved) -> failed.
     * The thumb carries no cost, so no gem check applies to it.
     */
    private fun worship(ctx: QuestHandlerContext): Result {
        val img = ctx.shot()
        val w = img.width
        val h = img.height
        val roi = Rect(
            sx(w, WORSHIP_ROI_L), sy(h, WORSHIP_ROI_T),
            sx(w, WORSHIP_ROI_R), sy(h, WORSHIP_ROI_B)
        )
        val gold = findColorBlobs(img, roi, GOLD_HSV_LO, GOLD_HSV_HI, BLOB_STEP)
            .filter { thumbSizeOk(it.rect, w, h) }
        ctx.log(
            "worship: gold thumb candidates in $roi: " +
                gold.joinToString(", ") { "${it.rect} fill=${fmt(it.fillRatio)}" }.ifEmpty { "none" }
        )
        if (gold.isNotEmpty()) {
            val blob = gold.minByOrNull { it.rect.top }!!
            val preGray = AutoVision.toGray(img)
            ctx.log("worship: tapping gold thumbs-up at (${blob.rect.centerX()},${blob.rect.centerY()}) rect=${blob.rect}")
            ctx.tap(blob.rect.centerX(), blob.rect.centerY())
            ctx.sleep(WORSHIP_TAP_WAIT_MS)
            val img2 = ctx.shot()
            val goldAfter = findColorBlobs(img2, roi, GOLD_HSV_LO, GOLD_HSV_HI, BLOB_STEP)
                .filter { thumbSizeOk(it.rect, w, h) }
            val stillGold = goldAfter.any { Rect.intersects(it.rect, blob.rect) }
            val diff = meanAbsDiff(preGray, AutoVision.toGray(img2), roi)
            val changed = diff > FRAME_CHANGE_MIN
            ctx.log("worship: after tap: goldStillThere=$stillGold roiMeanAbsDiff=${fmt(diff)} (changed if > $FRAME_CHANGE_MIN)")
            return if (!stillGold || changed) {
                Result("done", "tapped gold thumbs-up at (${blob.rect.centerX()},${blob.rect.centerY()}); goldGone=${!stillGold} frameChanged=$changed")
            } else {
                Result("failed", "thumbs-up still gold after the tap and the frame did not change")
            }
        }
        val grey = findColorBlobs(img, roi, GREY_HSV_LO, GREY_HSV_HI, BLOB_STEP)
            .filter { thumbSizeOk(it.rect, w, h) && it.fillRatio >= GREY_MIN_FILL }
        ctx.log(
            "worship: grey thumb candidates: " +
                grey.joinToString(", ") { "${it.rect} fill=${fmt(it.fillRatio)}" }.ifEmpty { "none" }
        )
        if (grey.isNotEmpty()) {
            return Result("done", "thumbs-up already grey (already worshipped today)")
        }
        return Result("failed", "no thumbs-up icon (gold or grey) found in the ranking right column — CP Rank screen not reached?")
    }

    /** Plausible worship-thumb size: 25..70 px on the reference frame, scaled. */
    private fun thumbSizeOk(rect: Rect, frameW: Int, frameH: Int): Boolean {
        val wOk = rect.width() in (THUMB_MIN * frameW / REF_W)..(THUMB_MAX * frameW / REF_W)
        val hOk = rect.height() in (THUMB_MIN * frameH / REF_H)..(THUMB_MAX * frameH / REF_H)
        return wOk && hOk
    }

    // -- b. Hatch -------------------------------------------------------------------

    /** One hatch-button candidate after its cost area was evaluated. */
    private class ButtonEval(
        val blob: ColorBlob,
        val gem: QuestHandlerContext.GemCheck,
        val costIcon: Boolean
    )

    /**
     * Port of h_hatch's loop. Up to [HATCH_MAX_ATTEMPTS] iterations
     * until [HATCH_TARGET] hatches are counted:
     * - Find the FREE hatch button: a wide green button (Tới-green
     *   HSV, width > 120 reference px) in the lower half. Its cost
     *   area (the button itself) must show NO gem before any tap.
     * - If no free button, the egg-cost "Ấp 1 lần" button — the other
     *   wide button in the lower half — may be tapped only when its
     *   cost area holds a non-gem cost icon and no gem (see
     *   [costIconPresent]); a gem on the chosen button, or an
     *   unreadable cost area, aborts the handler (fail-closed).
     * - After a tap, a result popup is a real frame change; it is
     *   closed via a small bright X blob at the popup's top-right when
     *   one is found, else via the panel back-arrow position (48,50).
     *   Only then does the hatch count.
     * Neither button found twice in a row, or two result-less taps in
     * a row (the Python 2-strike), stops the loop. Result: done at 5,
     * partial at 1-4, failed at 0.
     */
    private fun hatch(ctx: QuestHandlerContext): Result {
        var hatched = 0
        var noButtonStreak = 0
        var noResultStreak = 0
        var lastProblem = "no hatch button found"
        var attempt = 0
        while (attempt < HATCH_MAX_ATTEMPTS && hatched < HATCH_TARGET) {
            attempt++
            val img = ctx.shot()
            val w = img.width
            val h = img.height
            val region = Rect(0, sy(h, HATCH_REGION_T), w, sy(h, HATCH_REGION_B))
            val minBtnW = HATCH_BTN_MIN_W * w / REF_W
            val btnHRange = (HATCH_BTN_MIN_H * h / REF_H)..(HATCH_BTN_MAX_H * h / REF_H)
            val candidates = findColorBlobs(img, region, GREEN_HSV_LO, GREEN_HSV_HI, BLOB_STEP)
                .filter { it.rect.width() > minBtnW && it.rect.height() in btnHRange }
                .sortedBy { it.rect.top }
            if (candidates.isEmpty()) {
                noButtonStreak++
                lastProblem = "no wide green hatch button in lower half (streak $noButtonStreak/2)"
                ctx.log("hatch: attempt $attempt: $lastProblem")
                if (noButtonStreak >= 2) break
                ctx.sleep(HATCH_RETRY_WAIT_MS)
                continue
            }
            noButtonStreak = 0
            // Evaluate EVERY candidate's cost area before any tap.
            val evals = candidates.map { blob ->
                val gem = ctx.gemCheck(img, blob.rect)
                val cost = costIconPresent(img, blob.rect)
                ctx.log("hatch: candidate rect=${blob.rect} fill=${fmt(blob.fillRatio)} gem=$gem costIcon=$cost")
                ButtonEval(blob, gem, cost)
            }
            val tappable = evals.filter { it.gem == QuestHandlerContext.GemCheck.NO_GEM }
            if (tappable.isEmpty()) {
                val doneNote = if (hatched > 0) "$hatched hatch(es) performed before the abort" else "no hatches performed"
                return if (evals.any { it.gem == QuestHandlerContext.GemCheck.GEM }) {
                    Result(
                        if (hatched > 0) "partial" else "failed",
                        "hatch button carries a GEM cost — handler aborted (never spend diamonds); $doneNote"
                    )
                } else {
                    Result(
                        if (hatched > 0) "partial" else "failed",
                        "hatch button cost area UNREADABLE — handler aborted fail-closed; $doneNote"
                    )
                }
            }
            // Prefer the free button (no cost icon); otherwise the
            // topmost egg-cost button (its icon is non-gem by the gem
            // check above).
            val chosen = tappable.firstOrNull { !it.costIcon } ?: tappable.first()
            val kindNote = if (chosen.costIcon) "egg-cost" else "free"
            val preGray = AutoVision.toGray(img)
            ctx.log(
                "hatch: tapping $kindNote hatch button at " +
                    "(${chosen.blob.rect.centerX()},${chosen.blob.rect.centerY()}) rect=${chosen.blob.rect} (hatched=$hatched)"
            )
            ctx.tap(chosen.blob.rect.centerX(), chosen.blob.rect.centerY())
            ctx.sleep(HATCH_TAP_WAIT_MS)
            val img2 = ctx.shot()
            val diff = meanAbsDiff(preGray, AutoVision.toGray(img2), null)
            if (diff <= FRAME_CHANGE_MIN) {
                noResultStreak++
                lastProblem = "no result screen after hatch tap (frame diff ${fmt(diff)}, strike $noResultStreak/2)"
                ctx.log("hatch: $lastProblem")
                if (noResultStreak >= 2) break
                continue
            }
            noResultStreak = 0
            hatched++
            val closeX = findCloseX(img2)
            if (closeX != null) {
                ctx.log("hatch: result screen #$hatched — closing via X at (${closeX.centerX()},${closeX.centerY()}) rect=$closeX")
                ctx.tap(closeX.centerX(), closeX.centerY())
            } else {
                val bx = 48 * img2.width / REF_W
                ctx.log("hatch: result screen #$hatched — no X blob found, closing via back-arrow at ($bx,50)")
                ctx.tap(bx, 50)
            }
            ctx.sleep(HATCH_CLOSE_WAIT_MS)
        }
        return when {
            hatched >= HATCH_TARGET -> Result("done", "$hatched hatches performed")
            hatched > 0 -> Result("partial", "$hatched hatch(es) performed; stopped: $lastProblem")
            else -> Result("failed", "no hatches performed; $lastProblem")
        }
    }

    /**
     * The result popup's close affordance: a small bright X-like blob
     * in the top-right of the popup area (reference rect
     * (560,250)-(715,750)). Bright = high value, low saturation; the
     * blob must be 12..45 reference px on both sides with a moderate
     * fill (an X is strokes, not a solid block). The topmost-rightmost
     * candidate wins. Null when nothing qualifies — the caller falls
     * back to the back-arrow position.
     */
    private fun findCloseX(img: Bitmap): Rect? {
        val w = img.width
        val h = img.height
        val roi = Rect(sx(w, CLOSE_X_ROI_L), sy(h, CLOSE_X_ROI_T), sx(w, CLOSE_X_ROI_R), sy(h, CLOSE_X_ROI_B))
        val minDimW = CLOSE_X_MIN * w / REF_W
        val maxDimW = CLOSE_X_MAX * w / REF_W
        val minDimH = CLOSE_X_MIN * h / REF_H
        val maxDimH = CLOSE_X_MAX * h / REF_H
        val blobs = findColorBlobs(img, roi, BRIGHT_HSV_LO, BRIGHT_HSV_HI, 1)
            .filter {
                it.rect.width() in minDimW..maxDimW &&
                    it.rect.height() in minDimH..maxDimH &&
                    it.fillRatio in CLOSE_X_FILL_MIN..CLOSE_X_FILL_MAX
            }
        return blobs.maxWithOrNull(compareBy<ColorBlob>({ it.rect.right }, { -it.rect.top }))?.rect
    }

    // -- constants --------------------------------------------------------------------

    private const val REF_W = 720
    private const val REF_H = 1600

    /** Pixel sampling step for the large blob scans (thumb column, hatch buttons). */
    private const val BLOB_STEP = 2

    /** Mean-abs-diff above this counts as "the frame changed" (the engine's stationary cut is 0.6). */
    private const val FRAME_CHANGE_MIN = 1.5f

    // HSV ranges (OpenCV scale H 0..179 / S,V 0..255) — the same gold
    // ("Nhận" gradient) and green ("Tới" gradient) ranges as the panel
    // band scan in DailyScanEngine.
    private val GOLD_HSV_LO = floatArrayOf(15f, 100f, 120f)
    private val GOLD_HSV_HI = floatArrayOf(35f, 255f, 255f)
    private val GREEN_HSV_LO = floatArrayOf(35f, 80f, 80f)
    private val GREEN_HSV_HI = floatArrayOf(85f, 255f, 255f)

    /** Grey (desaturated mid-bright) — an already-used worship thumb. */
    private val GREY_HSV_LO = floatArrayOf(0f, 0f, 90f)
    private val GREY_HSV_HI = floatArrayOf(179f, 90f, 215f)
    private const val GREY_MIN_FILL = 0.30f

    /** Bright near-white — the popup close X. */
    private val BRIGHT_HSV_LO = floatArrayOf(0f, 0f, 200f)
    private val BRIGHT_HSV_HI = floatArrayOf(179f, 70f, 255f)

    // Worship: right-column ROI and thumb size on the reference frame
    // (the Python searched (600,90)-(720,420) on the 720x1280 frame;
    // the task's 720x1600 window is x 590..715, y 100..560).
    private const val WORSHIP_ROI_L = 590
    private const val WORSHIP_ROI_T = 100
    private const val WORSHIP_ROI_R = 715
    private const val WORSHIP_ROI_B = 560
    private const val THUMB_MIN = 25
    private const val THUMB_MAX = 70
    private const val WORSHIP_TAP_WAIT_MS = 2_000L

    // Hatch: lower-half search band and wide-button shape on the
    // reference frame; the loop mirrors the Python's 7 attempts / 5
    // target and its waits (4.0s there, 3.5s per the task here).
    private const val HATCH_REGION_T = 900
    private const val HATCH_REGION_B = 1500
    private const val HATCH_BTN_MIN_W = 120
    private const val HATCH_BTN_MIN_H = 28
    private const val HATCH_BTN_MAX_H = 110
    private const val HATCH_MAX_ATTEMPTS = 7
    private const val HATCH_TARGET = 5
    private const val HATCH_TAP_WAIT_MS = 3_500L
    private const val HATCH_CLOSE_WAIT_MS = 2_200L
    private const val HATCH_RETRY_WAIT_MS = 1_500L

    // Cost-icon heuristic (see costIconPresent): bright non-green
    // component of roughly egg-icon size inside the button rect.
    private const val ICON_LUMA_MIN = 140.0
    private const val ICON_MIN_W = 16
    private const val ICON_MAX_W = 55
    private const val ICON_MIN_H = 16
    private const val ICON_MAX_H = 45
    private const val ICON_MIN_AREA = 150 // px at the reference frame, area-scaled at the use site

    // Close-X search window (popup top-right) and blob shape.
    private const val CLOSE_X_ROI_L = 560
    private const val CLOSE_X_ROI_T = 250
    private const val CLOSE_X_ROI_R = 715
    private const val CLOSE_X_ROI_B = 750
    private const val CLOSE_X_MIN = 12
    private const val CLOSE_X_MAX = 45
    private const val CLOSE_X_FILL_MIN = 0.25f
    private const val CLOSE_X_FILL_MAX = 0.85f
}
