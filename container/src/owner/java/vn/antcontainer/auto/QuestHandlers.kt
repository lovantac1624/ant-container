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
 * (h_worship, h_hatch, h_donate) where a Python flow exists; the
 * EN templates and 720x1280 coordinates are NOT — this rig is the
 * 720x1600 Vietnamese UI, so detection here is STRUCTURAL (HSV color
 * blobs, the same ranges the panel band scan uses) and all geometry
 * is reference-frame constants scaled to the actual frame.
 *
 * Phase C (M2): worship, hatch, donate_tech and boost_output follow
 * the FRAME-VERIFIED flows in
 * ~/workspace/blackbox-auto/VIDEO_FINDINGS.md (Joshua's own manual
 * runs on Machine 1, 2026-12-03) wherever the video evidence
 * overrides the Python port — the worship thumb's DIM gold (its own
 * HSV range), the hatchery FREE main-screen button + result-screen
 * Đóng loop, the donate popup's green-gem-left / gold-right layout
 * verification, and the Leaf Pile popup's gem-left / free-right
 * verification. get_supplies and harvest_peanut stay unimplemented
 * this phase (their flows rest on v1/Python evidence only).
 *
 * Safety invariants (hard, DESIGN 5.2 — the Python checks preserved):
 * - No tap ever lands on a button whose cost area shows the diamond
 *   gem icon. Every cost-carrying button a handler is about to tap is
 *   checked first with [QuestHandlerContext.gemCheck] (the Python
 *   gem_in, template match at 0.80 over the cost area). GEM -> the
 *   handler aborts without tapping; UNREADABLE (template missing or
 *   area too small to hold it) fails closed the same way. The two
 *   video-verified exceptions are layouts where a gem button is part
 *   of the VERIFICATION, never the target: donate requires the LEFT
 *   popup button to carry the gem (proving the layout) while only
 *   the gem-free RIGHT button is tapped, and boost requires the same
 *   of its LEFT button while only the green RIGHT one is tapped.
 * - No "Train Now" / instant-finish style button is ever tapped —
 *   handlers tap only the controls their verified flows name.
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
 * The handler registry, keyed by catalog quest key. get_supplies and
 * harvest_peanut plug in here in a later phase by adding one `when`
 * branch and one function each.
 */
object QuestHandlers {

    /** Handler outcome: status done | partial | failed | skipped, plus a log note. */
    data class Result(val status: String, val note: String)

    /** Catalog keys with an implemented handler. */
    val IMPLEMENTED: Set<String> = setOf("worship", "hatch", "donate_tech", "boost_output")

    fun handlerFor(key: String): ((QuestHandlerContext) -> Result)? = when (key) {
        "worship" -> ::worship
        "hatch" -> ::hatch
        "donate_tech" -> ::donateTech
        "boost_output" -> ::boostOutput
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
     * Loose "some non-gem cost icon is drawn on this button" test,
     * used by the hatch flow to prove its candidate really is the
     * FREE button: a compact bright non-green graphic (an egg icon)
     * inside the button rect, as opposed to the plain label of a
     * free button. Bright = luma > 140; text strokes are thin and
     * small, an egg icon is a solid-ish oval — the component must be
     * at least [ICON_MIN_W]x[ICON_MIN_H] with a solid area. This only
     * classifies the button; the tap itself is always gated by the
     * gem check.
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

    /** A verified side-by-side pair of wide buttons (donate / Leaf Pile popups). */
    private data class ButtonPair(val left: ColorBlob, val right: ColorBlob)

    /** True when [a] and [b] overlap vertically by at least half the shorter height. */
    private fun verticalOverlap(a: Rect, b: Rect): Boolean {
        val overlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        return overlap >= minOf(a.height(), b.height()) / 2
    }

    /**
     * Finds a side-by-side pair of wide buttons inside [region]: a blob
     * of the left HSV range left of a blob of the right HSV range, both
     * at least [PAIR_BTN_MIN_W] wide (reference px) with button-like
     * heights and overlapping vertical ranges. The leftmost left-blob
     * that has any partner wins, paired with the rightmost partner —
     * popups draw exactly one such pair, so this is unambiguous when
     * the popup is really on screen. Candidates are logged via [ctx].
     */
    private fun findButtonPair(
        ctx: QuestHandlerContext,
        img: Bitmap,
        region: Rect,
        leftLo: FloatArray,
        leftHi: FloatArray,
        rightLo: FloatArray,
        rightHi: FloatArray,
        what: String
    ): ButtonPair? {
        val w = img.width
        val h = img.height
        val minW = PAIR_BTN_MIN_W * w / REF_W
        val hRange = (PAIR_BTN_MIN_H * h / REF_H)..(PAIR_BTN_MAX_H * h / REF_H)
        val lefts = findColorBlobs(img, region, leftLo, leftHi, BLOB_STEP)
            .filter { it.rect.width() >= minW && it.rect.height() in hRange }
            .sortedBy { it.rect.left }
        val rights = findColorBlobs(img, region, rightLo, rightHi, BLOB_STEP)
            .filter { it.rect.width() >= minW && it.rect.height() in hRange }
            .sortedBy { it.rect.left }
        ctx.log(
            "$what pair scan in $region: left candidates=" +
                lefts.joinToString(", ") { "${it.rect}" }.ifEmpty { "none" } +
                " right candidates=" +
                rights.joinToString(", ") { "${it.rect}" }.ifEmpty { "none" }
        )
        for (l in lefts) {
            val partner = rights
                .filter { it.rect.centerX() > l.rect.centerX() && verticalOverlap(l.rect, it.rect) }
                .maxByOrNull { it.rect.right }
            if (partner != null) return ButtonPair(l, partner)
        }
        return null
    }

    // -- geometry helpers (reference frame 720x1600) -------------------------------

    private fun sx(frameW: Int, ref: Int) = ref * frameW / REF_W
    private fun sy(frameH: Int, ref: Int) = ref * frameH / REF_H

    private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.3f", v)

    // -- a. Worship -----------------------------------------------------------------

    /**
     * Port of h_worship's action (its goto/claim pre-checks are the
     * run loop's job here), corrected by the video evidence
     * (VIDEO_FINDINGS): on the Personal Power ranking screen
     * ("Hạng Lực Chiến Cá Nhân"), the tappable worship control is the
     * circular thumbs-up at the right edge of the RANK 1 row
     * (reference ≈ (686,242), ~34 px). Its gold is DIM — measured avg
     * RGB (90,73,37), HSV ≈ H20/S150/V90 — BELOW the claim-gold range
     * (V >= 120) the panel scan uses, so the thumb scan runs on its
     * own range (H 12..32, S >= 80, V >= 55); the claim GOLD range
     * never sees it. Scan the right-column ROI for a dim-gold blob of
     * plausible thumb size and tap the topmost one; the tap is
     * verified — the blob must stop being gold (after worship it is
     * grey, RGB ≈ (47,54,57)) or the ROI must change. A same-size
     * GREY blob with no gold anywhere means today's worship is
     * already done. No blob at all = the ranking screen was not
     * reached (or its layout moved) -> failed. The thumb carries no
     * cost, so no gem check applies to it.
     */
    private fun worship(ctx: QuestHandlerContext): Result {
        val img = ctx.shot()
        val w = img.width
        val h = img.height
        val roi = Rect(
            sx(w, WORSHIP_ROI_L), sy(h, WORSHIP_ROI_T),
            sx(w, WORSHIP_ROI_R), sy(h, WORSHIP_ROI_B)
        )
        val gold = findColorBlobs(img, roi, WORSHIP_GOLD_HSV_LO, WORSHIP_GOLD_HSV_HI, BLOB_STEP)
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
            val goldAfter = findColorBlobs(img2, roi, WORSHIP_GOLD_HSV_LO, WORSHIP_GOLD_HSV_HI, BLOB_STEP)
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

    /**
     * Video-verified flow (VIDEO_FINDINGS, Joshua's manual run on
     * Machine 1) — replaces the phase-B generic port. The hatchery
     * MAIN screen ("Phòng Ấp Trứng Kiến Đặc Chủng") has three columns
     * (Thường / Trung Cấp / Cao Cấp); with the normal column selected,
     * its bottom row holds two GOLD buttons: LEFT "Miễn phí — Ấp 1
     * lần" (the FREE hatch — the normal column has exactly 5 free
     * hatches/day) at reference ≈ (190,1135), and RIGHT "9 trứng —
     * Ấp 10 lần" (egg cost — NEVER tapped). Tapping FREE lands on a
     * result screen whose bottom LEFT holds a GREEN "Đóng" button
     * (reference ≈ (226,1294)); the result screen's own gold "Ấp 1
     * lần" (1-egg cost, ≈ (455,1294)) is never tapped either.
     *
     * Loop until [HATCH_TARGET] hatches: detect the free button as
     * the left of the wide gold bottom pair, gem-check its cost area
     * (must be NO_GEM) and require NO egg-cost icon on it (a cost
     * icon means the candidate is not the free button), tap it, then
     * verify the hatch by the result screen's Đóng button appearing,
     * tap Đóng, and repeat on the main screen. If the free button
     * greys out or vanishes before 5, the daily free quota is
     * exhausted -> partial. The Python 2-strike rule is kept (button
     * missing twice, result missing twice).
     */
    private fun hatch(ctx: QuestHandlerContext): Result {
        var hatched = 0
        var noButtonStreak = 0
        var noResultStreak = 0
        var lastProblem = "free hatch button not found"
        var attempt = 0
        while (attempt < HATCH_MAX_ATTEMPTS && hatched < HATCH_TARGET) {
            attempt++
            val img = ctx.shot()
            val free = findHatchFreeButton(ctx, img)
            if (free == null) {
                // A result screen left open (its Đóng visible) means
                // the previous close tap did not land: close it
                // without counting and look again.
                val stray = findHatchClose(img)
                if (stray != null) {
                    ctx.log(
                        "hatch: attempt $attempt: result screen still open — tapping Đóng at " +
                            "(${stray.centerX()},${stray.centerY()}) rect=$stray without counting"
                    )
                    ctx.tap(stray.centerX(), stray.centerY())
                    ctx.sleep(HATCH_CLOSE_WAIT_MS)
                    continue
                }
                if (hatchFreeGreyed(img)) {
                    lastProblem = "free hatch button greyed out (daily free quota exhausted) at $hatched hatch(es)"
                    ctx.log("hatch: $lastProblem")
                    break
                }
                noButtonStreak++
                lastProblem = "free hatch button not found on the main screen (strike $noButtonStreak/2)"
                ctx.log("hatch: attempt $attempt: $lastProblem")
                if (noButtonStreak >= 2) break
                ctx.sleep(HATCH_RETRY_WAIT_MS)
                continue
            }
            noButtonStreak = 0
            // The FREE button must carry NO cost at all: no gem (the
            // hard rule) and no egg icon — an egg icon means this
            // candidate is not the free button and the layout moved.
            val gem = ctx.gemCheck(img, free.rect)
            val cost = costIconPresent(img, free.rect)
            ctx.log(
                "hatch: free-button candidate rect=${free.rect} fill=${fmt(free.fillRatio)} " +
                    "gem=$gem costIcon=$cost (hatched=$hatched)"
            )
            if (gem != QuestHandlerContext.GemCheck.NO_GEM) {
                val doneNote = if (hatched > 0) "$hatched hatch(es) performed before the abort" else "no hatches performed"
                return Result(
                    if (hatched > 0) "partial" else "failed",
                    "free hatch button cost check failed (gem=$gem) — handler aborted without tapping; $doneNote"
                )
            }
            if (cost) {
                noButtonStreak++
                lastProblem = "free-button candidate carries an egg-cost icon — not the free button (strike $noButtonStreak/2)"
                ctx.log("hatch: $lastProblem")
                if (noButtonStreak >= 2) break
                ctx.sleep(HATCH_RETRY_WAIT_MS)
                continue
            }
            ctx.log("hatch: tapping FREE hatch button at (${free.rect.centerX()},${free.rect.centerY()}) rect=${free.rect}")
            ctx.tap(free.rect.centerX(), free.rect.centerY())
            ctx.sleep(HATCH_TAP_WAIT_MS)
            var img2 = ctx.shot()
            var close = findHatchClose(img2)
            if (close == null) {
                // The result screen can lag a beat behind the tap.
                ctx.sleep(HATCH_RESULT_LAG_MS)
                img2 = ctx.shot()
                close = findHatchClose(img2)
            }
            if (close == null) {
                noResultStreak++
                lastProblem = "result screen (Đóng button) not seen after the free-hatch tap (strike $noResultStreak/2)"
                ctx.log("hatch: $lastProblem")
                if (noResultStreak >= 2) break
                continue
            }
            noResultStreak = 0
            hatched++
            ctx.log("hatch: result screen #$hatched verified — tapping Đóng at (${close.centerX()},${close.centerY()}) rect=$close")
            ctx.tap(close.centerX(), close.centerY())
            ctx.sleep(HATCH_CLOSE_WAIT_MS)
        }
        return when {
            hatched >= HATCH_TARGET -> Result("done", "$hatched free hatches performed")
            hatched > 0 -> Result("partial", "$hatched free hatch(es) performed; stopped: $lastProblem")
            else -> Result("failed", "no hatches performed; $lastProblem")
        }
    }

    /**
     * The hatchery main screen's FREE button: the left of the two
     * wide GOLD bottom buttons (band reference y 1020..1240). With
     * two or more candidates the leftmost wins; a single candidate
     * counts only in the frame's left half (a lone right-half gold
     * button would be the "Ấp 10 lần" egg button, which is never
     * tapped). Null when no candidate qualifies.
     */
    private fun findHatchFreeButton(ctx: QuestHandlerContext, img: Bitmap): ColorBlob? {
        val w = img.width
        val h = img.height
        val region = Rect(0, sy(h, HATCH_MAIN_BAND_T), w, sy(h, HATCH_MAIN_BAND_B))
        val minW = HATCH_BTN_MIN_W * w / REF_W
        val hRange = (HATCH_BTN_MIN_H * h / REF_H)..(HATCH_BTN_MAX_H * h / REF_H)
        val golds = findColorBlobs(img, region, GOLD_HSV_LO, GOLD_HSV_HI, BLOB_STEP)
            .filter { it.rect.width() >= minW && it.rect.height() in hRange }
            .sortedBy { it.rect.left }
        ctx.log(
            "hatch: main-band gold button candidates: " +
                golds.joinToString(", ") { "${it.rect}" }.ifEmpty { "none" }
        )
        if (golds.size >= 2) return golds.first()
        val single = golds.singleOrNull() ?: return null
        return if (single.rect.centerX() < w / 2) single else null
    }

    /** True when the free button's slot holds a wide GREY (exhausted) button. */
    private fun hatchFreeGreyed(img: Bitmap): Boolean {
        val w = img.width
        val h = img.height
        val region = Rect(0, sy(h, HATCH_MAIN_BAND_T), w, sy(h, HATCH_MAIN_BAND_B))
        val minW = HATCH_BTN_MIN_W * w / REF_W
        val hRange = (HATCH_BTN_MIN_H * h / REF_H)..(HATCH_BTN_MAX_H * h / REF_H)
        return findColorBlobs(img, region, GREY_HSV_LO, GREY_HSV_HI, BLOB_STEP).any {
            it.rect.width() >= minW && it.rect.height() in hRange &&
                it.rect.centerX() < w / 2 && it.fillRatio >= GREY_MIN_FILL
        }
    }

    /**
     * The result screen's GREEN "Đóng" button (bottom-left, reference
     * ≈ (226,1294)): the widest green blob in the reference ROI
     * (30,1180)-(430,1420). Null when absent — the caller treats that
     * as "result screen not (yet) shown".
     */
    private fun findHatchClose(img: Bitmap): Rect? {
        val w = img.width
        val h = img.height
        val roi = Rect(
            sx(w, HATCH_CLOSE_ROI_L), sy(h, HATCH_CLOSE_ROI_T),
            sx(w, HATCH_CLOSE_ROI_R), sy(h, HATCH_CLOSE_ROI_B)
        )
        val minW = HATCH_BTN_MIN_W * w / REF_W
        val hRange = (HATCH_BTN_MIN_H * h / REF_H)..(HATCH_BTN_MAX_H * h / REF_H)
        return findColorBlobs(img, roi, GREEN_HSV_LO, GREEN_HSV_HI, BLOB_STEP)
            .filter { it.rect.width() >= minW && it.rect.height() in hRange }
            .maxByOrNull { it.rect.width() * it.rect.height() }
            ?.rect
    }

    // -- c. Donate alliance tech ------------------------------------------------------

    /**
     * Video-verified flow (VIDEO_FINDINGS; the Python h_donate layout
     * check is the same idea in EN geometry). After Go, the alliance
     * tech tree is showing: tap tech-node candidates — a node marked
     * with a HOT badge first when one is detectable, else the fixed
     * candidate positions (the Python's, scaled to 720x1600) — until
     * the donate popup VERIFIES: two wide buttons side by side in the
     * popup band, LEFT green and RIGHT gold. The layout is then
     * proven by cost: gemCheck on the LEFT button must return GEM
     * (it carries the "10 Góp" diamond cost — that button is NEVER
     * tapped) and gemCheck on the RIGHT button must return NO_GEM
     * (the resource cost). Any mismatch aborts with no donation.
     * Then the RIGHT button is tapped [DONATE_TARGET] times, 1.4 s
     * apart; the layout is re-verified after the first tap (left
     * still green + GEM, right still gold) and the loop stops early
     * if the popup closes (donations exhausted or the quest
     * completed). The popup is closed at the end.
     */
    private fun donateTech(ctx: QuestHandlerContext): Result {
        var img = ctx.shot()
        val w = img.width
        val h = img.height
        val taps = ArrayList<Pair<Int, Int>>()
        val hot = findHotBadge(img)
        if (hot != null) {
            ctx.log("donate: HOT badge detected at $hot — tapping its tech node first")
            taps.add(Pair(hot.centerX(), hot.centerY()))
        } else {
            ctx.log("donate: no HOT badge detected — using the fixed candidate node positions")
        }
        for ((nx, ny) in DONATE_NODE_CANDIDATES) taps.add(Pair(sx(w, nx), sy(h, ny)))
        var pair: ButtonPair? = null
        var pairImg: Bitmap? = null
        for ((index, pos) in taps.withIndex()) {
            ctx.log("donate: tapping tech node candidate ${index + 1}/${taps.size} at (${pos.first},${pos.second})")
            ctx.tap(pos.first, pos.second)
            ctx.sleep(DONATE_NODE_WAIT_MS)
            val shotAfter = ctx.shot()
            val found = findDonateLayout(ctx, shotAfter)
            if (found != null) {
                pair = found
                pairImg = shotAfter
                break
            }
        }
        val layout = pair ?: return Result(
            "failed", "donate popup (green-left / gold-right pair) never verified after ${taps.size} node tap(s)"
        )
        val imgL = pairImg!!
        val leftGem = ctx.gemCheck(imgL, layout.left.rect)
        ctx.log("donate: layout left=${layout.left.rect} (green) right=${layout.right.rect} (gold); leftGem=$leftGem")
        if (leftGem != QuestHandlerContext.GemCheck.GEM) {
            closeDonatePopup(ctx)
            return Result(
                "failed",
                "donate layout NOT verified: left (green) button gem check = $leftGem, expected GEM — aborted, no donation"
            )
        }
        val rightGem = ctx.gemCheck(imgL, layout.right.rect)
        if (rightGem != QuestHandlerContext.GemCheck.NO_GEM) {
            closeDonatePopup(ctx)
            return Result(
                "failed",
                "donate layout NOT verified: right (gold) button gem check = $rightGem, expected NO_GEM — aborted, no donation"
            )
        }
        var current = layout
        var donated = 0
        var stopNote = "popup closed early"
        for (i in 1..DONATE_TARGET) {
            ctx.tap(current.right.rect.centerX(), current.right.rect.centerY())
            donated++
            ctx.log(
                "donate: resource donation $donated/$DONATE_TARGET — tapped right (gold) button at " +
                    "(${current.right.rect.centerX()},${current.right.rect.centerY()})"
            )
            if (i >= DONATE_TARGET) break
            ctx.sleep(DONATE_TAP_WAIT_MS)
            if (i == 1) {
                // Strict re-verification after the first tap: same
                // layout, left still green + GEM, right still gold —
                // detected and gem-checked on ONE frame.
                var imgV = ctx.shot()
                var again = findDonateLayout(ctx, imgV)
                if (again == null) {
                    ctx.sleep(DONATE_RECHECK_WAIT_MS)
                    imgV = ctx.shot()
                    again = findDonateLayout(ctx, imgV)
                }
                if (again == null) {
                    stopNote = "popup closed right after the first donation"
                    break
                }
                val gemAgain = ctx.gemCheck(imgV, again.left.rect)
                if (gemAgain != QuestHandlerContext.GemCheck.GEM) {
                    stopNote = "layout changed after the first donation (left gem check = $gemAgain)"
                    ctx.log("donate: $stopNote — stopping with no further taps")
                    closeDonatePopup(ctx)
                    return Result(
                        "partial",
                        "$donated donation(s) sent before the layout changed; stopped: $stopNote"
                    )
                }
                current = again
            } else {
                val again = recheckDonateLayout(ctx)
                if (again == null) {
                    stopNote = "popup closed after $donated donation(s)"
                    break
                }
                current = again
            }
        }
        closeDonatePopup(ctx)
        return when {
            donated >= DONATE_TARGET -> Result("done", "$donated resource donations sent (right/gold button only; left gem button never tapped)")
            donated > 0 -> Result("partial", "$donated donation(s) sent; stopped: $stopNote")
            else -> Result("failed", "no donations sent")
        }
    }

    /** The donate popup's button pair: GREEN left, GOLD right, in the popup band. */
    private fun findDonateLayout(ctx: QuestHandlerContext, img: Bitmap): ButtonPair? {
        val region = Rect(0, sy(img.height, DONATE_POPUP_BAND_T), img.width, sy(img.height, DONATE_POPUP_BAND_B))
        return findButtonPair(ctx, img, region, GREEN_HSV_LO, GREEN_HSV_HI, GOLD_HSV_LO, GOLD_HSV_HI, "donate")
    }

    /**
     * Re-shoots and re-detects the donate layout, with one delayed
     * retry — the donation reward animation can briefly cover the
     * buttons right after a tap. Null when the popup is really gone.
     */
    private fun recheckDonateLayout(ctx: QuestHandlerContext): ButtonPair? {
        val first = findDonateLayout(ctx, ctx.shot())
        if (first != null) return first
        ctx.sleep(DONATE_RECHECK_WAIT_MS)
        return findDonateLayout(ctx, ctx.shot())
    }

    /**
     * The small red/orange "HOT" badge a tech node can carry: a
     * compact blob in the red-orange wrap hue range (H >= 170 or
     * H <= 12 on the OpenCV scale), 12..55 reference px on a side
     * with a solid fill, anywhere over the tech-tree area. The
     * largest candidate wins; null when no node is marked HOT.
     */
    private fun findHotBadge(img: Bitmap): Rect? {
        val w = img.width
        val h = img.height
        val roi = Rect(0, sy(h, HOT_ROI_T), w, sy(h, HOT_ROI_B))
        val minDimW = HOT_MIN * w / REF_W
        val maxDimW = HOT_MAX * w / REF_W
        val minDimH = HOT_MIN * h / REF_H
        val maxDimH = HOT_MAX * h / REF_H
        return findColorBlobs(img, roi, HOT_HSV_LO, HOT_HSV_HI, 1)
            .filter {
                it.rect.width() in minDimW..maxDimW &&
                    it.rect.height() in minDimH..maxDimH &&
                    it.fillRatio >= HOT_MIN_FILL
            }
            .maxByOrNull { it.areaPx }
            ?.rect
    }

    /**
     * Closes the donate popup: its bright X when one is found (the
     * shared popup-X search), else a tap on the dimmed area below the
     * popup — the Python's close tap (360,1080) on the 720x1280
     * frame, (360,1350) on this reference frame. The run loop's
     * returnToPanel finishes the trip back regardless.
     */
    private fun closeDonatePopup(ctx: QuestHandlerContext) {
        val img = ctx.shot()
        val x = findCloseX(img)
        if (x != null) {
            ctx.log("donate: closing popup via X at (${x.centerX()},${x.centerY()}) rect=$x")
            ctx.tap(x.centerX(), x.centerY())
        } else {
            val cx = sx(img.width, 360)
            val cy = sy(img.height, DONATE_CLOSE_TAP_Y)
            ctx.log("donate: no popup X found — closing via outside tap at ($cx,$cy)")
            ctx.tap(cx, cy)
        }
        ctx.sleep(DONATE_CLOSE_WAIT_MS)
    }

    // -- d. Boost output (Leaf Pile) ---------------------------------------------------

    /**
     * Video-verified flow (VIDEO_FINDINGS; matches the v2 EN lesson).
     * After Go, the camera centers on a Leaf Pile ("Đống Lá") in the
     * outdoor tree scene: tap the pile (reference ≈ (360,800)) and
     * the "Đống Lá" popup opens with two bottom buttons — LEFT gold
     * carrying a gem cost ("60"), RIGHT green = the free boost.
     * Verify before tapping: gemCheck LEFT must be GEM (proving the
     * layout; that button is NEVER tapped) and gemCheck RIGHT must
     * be NO_GEM. Then tap RIGHT once -> done. Any layout mismatch
     * aborts without a tap.
     */
    private fun boostOutput(ctx: QuestHandlerContext): Result {
        var img = ctx.shot()
        val pileX = sx(img.width, BOOST_PILE_X)
        val pileY = sy(img.height, BOOST_PILE_Y)
        var pair: ButtonPair? = null
        var pairImg: Bitmap? = null
        for (attempt in 1..2) {
            ctx.log("boost: tapping Leaf Pile at ($pileX,$pileY) attempt $attempt/2")
            ctx.tap(pileX, pileY)
            ctx.sleep(BOOST_POPUP_WAIT_MS)
            val shotAfter = ctx.shot()
            val found = findBoostLayout(ctx, shotAfter)
            if (found != null) {
                pair = found
                pairImg = shotAfter
                break
            }
        }
        val layout = pair ?: return Result(
            "failed", "Leaf Pile popup (gold-left / green-right pair) not found after 2 pile taps"
        )
        val imgL = pairImg!!
        val leftGem = ctx.gemCheck(imgL, layout.left.rect)
        val rightGem = ctx.gemCheck(imgL, layout.right.rect)
        ctx.log(
            "boost: layout left=${layout.left.rect} (gold, gem=$leftGem) " +
                "right=${layout.right.rect} (green, gem=$rightGem)"
        )
        if (leftGem != QuestHandlerContext.GemCheck.GEM || rightGem != QuestHandlerContext.GemCheck.NO_GEM) {
            return Result(
                "failed",
                "Leaf Pile layout NOT verified (left gem=$leftGem expected GEM, right gem=$rightGem expected NO_GEM) — aborted without tapping"
            )
        }
        ctx.log("boost: tapping the FREE (right, green) button at (${layout.right.rect.centerX()},${layout.right.rect.centerY()})")
        ctx.tap(layout.right.rect.centerX(), layout.right.rect.centerY())
        ctx.sleep(BOOST_TAP_WAIT_MS)
        return Result("done", "free Leaf Pile boost applied (right/green button); left gem button never tapped")
    }

    /** The Leaf Pile popup's button pair: GOLD left (gem cost), GREEN right (free). */
    private fun findBoostLayout(ctx: QuestHandlerContext, img: Bitmap): ButtonPair? {
        val region = Rect(0, sy(img.height, BOOST_POPUP_BAND_T), img.width, sy(img.height, BOOST_POPUP_BAND_B))
        return findButtonPair(ctx, img, region, GOLD_HSV_LO, GOLD_HSV_HI, GREEN_HSV_LO, GREEN_HSV_HI, "boost")
    }

    /**
     * A popup's close affordance: a small bright X-like blob in the
     * top-right of the popup area (reference rect
     * (560,250)-(715,750)). Bright = high value, low saturation; the
     * blob must be 12..45 reference px on both sides with a moderate
     * fill (an X is strokes, not a solid block). The topmost-rightmost
     * candidate wins. Null when nothing qualifies — the caller
     * (closeDonatePopup) falls back to an outside tap.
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

    /**
     * The worship thumb's DIM gold (VIDEO_FINDINGS: avg RGB (90,73,37)
     * -> HSV ≈ H20/S150/V90). Its V sits below the claim-gold range's
     * V >= 120 floor, so the thumb scan needs this separate range:
     * H 12..32, S >= 80, V >= 55 (OpenCV scale).
     */
    private val WORSHIP_GOLD_HSV_LO = floatArrayOf(12f, 80f, 55f)
    private val WORSHIP_GOLD_HSV_HI = floatArrayOf(32f, 255f, 255f)

    /** Red-orange wrap range for the tech tree's HOT badge (hue wraps at 179/0). */
    private val HOT_HSV_LO = floatArrayOf(170f, 120f, 120f)
    private val HOT_HSV_HI = floatArrayOf(12f, 255f, 255f)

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

    // Hatch (video flow): the main screen's gold button pair sits in
    // the band y 1020..1240 (free button center ≈ (190,1135)); the
    // result screen's green Đóng sits in (30,1180)-(430,1420)
    // (center ≈ (226,1294)). Attempts allow for the 2-strike rule
    // plus stray-close recoveries on top of the 5 target hatches.
    private const val HATCH_MAIN_BAND_T = 1020
    private const val HATCH_MAIN_BAND_B = 1240
    private const val HATCH_CLOSE_ROI_L = 30
    private const val HATCH_CLOSE_ROI_T = 1180
    private const val HATCH_CLOSE_ROI_R = 430
    private const val HATCH_CLOSE_ROI_B = 1420
    private const val HATCH_BTN_MIN_W = 150
    private const val HATCH_BTN_MIN_H = 28
    private const val HATCH_BTN_MAX_H = 110
    private const val HATCH_MAX_ATTEMPTS = 10
    private const val HATCH_TARGET = 5
    private const val HATCH_TAP_WAIT_MS = 3_500L
    private const val HATCH_RESULT_LAG_MS = 1_200L
    private const val HATCH_CLOSE_WAIT_MS = 2_200L
    private const val HATCH_RETRY_WAIT_MS = 1_500L

    // Side-by-side popup button pairs (donate, Leaf Pile): wide
    // buttons of button-like height.
    private const val PAIR_BTN_MIN_W = 150
    private const val PAIR_BTN_MIN_H = 28
    private const val PAIR_BTN_MAX_H = 110

    // Donate: node candidates are the Python's positions scaled to
    // the 720x1600 reference frame (HOT node preferred when its badge
    // is detected); the popup's button pair is searched in the band
    // y 780..1250; donations are the Python's 10 taps at 1.4 s.
    private val DONATE_NODE_CANDIDATES: List<Pair<Int, Int>> = listOf(
        Pair(552, 956), Pair(110, 413), Pair(287, 413),
        Pair(465, 413), Pair(640, 413), Pair(110, 931)
    )
    private const val DONATE_POPUP_BAND_T = 780
    private const val DONATE_POPUP_BAND_B = 1250
    private const val DONATE_TARGET = 10
    private const val DONATE_NODE_WAIT_MS = 2_500L
    private const val DONATE_TAP_WAIT_MS = 1_400L
    private const val DONATE_RECHECK_WAIT_MS = 900L
    private const val DONATE_CLOSE_WAIT_MS = 1_500L
    private const val DONATE_CLOSE_TAP_Y = 1350

    // HOT badge shape on the tech tree.
    private const val HOT_ROI_T = 280
    private const val HOT_ROI_B = 1250
    private const val HOT_MIN = 12
    private const val HOT_MAX = 55
    private const val HOT_MIN_FILL = 0.30f

    // Boost (Leaf Pile): pile tap point and popup band on the
    // reference frame (video: the camera centers the pile; the
    // popup's buttons are its bottom pair).
    private const val BOOST_PILE_X = 360
    private const val BOOST_PILE_Y = 800
    private const val BOOST_POPUP_BAND_T = 850
    private const val BOOST_POPUP_BAND_B = 1500
    private const val BOOST_POPUP_WAIT_MS = 2_500L
    private const val BOOST_TAP_WAIT_MS = 2_000L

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
