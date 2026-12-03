package vn.antcontainer.auto

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.util.Log
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import hieu9779.automate.core.detection.NativeVision
import hieu9779.automate.core.detection.model.GrayImage
import kotlin.math.sqrt

/**
 * Vision primitives for the in-app auto — a faithful Kotlin port of the
 * concepts in `~/workspace/vmos-auto/vision.py`, built on the lifted
 * AutoMate NCC engine ([NativeVision], TM_CCOEFF_NORMED equivalent).
 *
 * Conventions:
 * - Rects are (left, top, right, bottom) in frame pixels, like the Python
 *   (x1, y1, x2, y2) regions.
 * - [NativeVision] reports match positions RELATIVE to the search ROI;
 *   [find]/[findAll] convert them to absolute frame coordinates.
 * - HSV ranges use the OpenCV scale of the Python code (H 0..179,
 *   S/V 0..255) so calibrated thresholds port unchanged.
 *
 * Pure and testable: no driver, no Android UI, only Bitmap/GrayImage math
 * plus asset decoding.
 */
object AutoVision {

    private const val TAG = "AutoVision"

    /** A template match in absolute frame coordinates. */
    data class Match(
        val x: Int,
        val y: Int,
        val centerX: Int,
        val centerY: Int,
        val confidence: Float,
        val tplWidth: Int,
        val tplHeight: Int
    )

    /** Loads the native engine if present (Kotlin fallback works regardless). */
    fun initialize(): Boolean = NativeVision.initialize()

    // -- grayscale -------------------------------------------------------------

    fun toGray(bitmap: Bitmap): GrayImage = NativeVision.bitmapToGrayscale(bitmap, false, false)

    /** Grayscale of a bitmap sub-rect, computed on CPU pixels. */
    fun toGray(bitmap: Bitmap, rect: Rect): GrayImage? {
        val r = clampRect(bitmap, rect) ?: return null
        val w = r.width()
        val h = r.height()
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, r.left, r.top, w, h)
        val data = ByteArray(w * h)
        for (i in px.indices) {
            data[i] = luminance(px[i]).toByte()
        }
        return GrayImage(w, h, data)
    }

    private fun luminance(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (77 * r + 150 * g + 29 * b + 128) ushr 8
    }

    private fun clampRect(bitmap: Bitmap, rect: Rect): Rect? {
        val r = Rect(rect)
        if (r.left < 0) r.left = 0
        if (r.top < 0) r.top = 0
        if (r.right > bitmap.width) r.right = bitmap.width
        if (r.bottom > bitmap.height) r.bottom = bitmap.height
        return if (r.width() > 0 && r.height() > 0) r else null
    }

    // -- template matching -------------------------------------------------------

    /**
     * Best match of [tpl] inside [roi] (whole frame when null) at or above
     * [threshold]; null when the best score is below it. Port of vision.find.
     */
    fun find(gray: GrayImage, tpl: GrayImage, roi: Rect? = null, threshold: Float = 0.85f): Match? {
        val best = findBest(gray, tpl, roi) ?: return null
        return if (best.confidence >= threshold) best else null
    }

    /**
     * The best-scoring match of [tpl] inside [roi] REGARDLESS of threshold
     * (null only when no candidate exists at all: bad roi or template larger
     * than the roi). Callers that need diagnostics — "how close did we get,
     * and where" — use this and compare the confidence themselves.
     */
    fun findBest(gray: GrayImage, tpl: GrayImage, roi: Rect? = null): Match? {
        val r = resolveRoi(gray, roi) ?: return null
        if (tpl.width > r.width() || tpl.height > r.height()) return null
        val raw = NativeVision.matchTemplateBest(gray, r.left, r.top, r.width(), r.height(), tpl)
            ?: return null
        val ax = r.left + raw.x
        val ay = r.top + raw.y
        return Match(ax, ay, ax + tpl.width / 2, ay + tpl.height / 2, raw.confidence, tpl.width, tpl.height)
    }

    /**
     * All matches of [tpl] inside [roi] at or above [threshold], best first,
     * with non-maximum suppression by center distance (port of vision.find_all
     * with min_dist). The native matcher already blanks a ±minDist window
     * around each hit; the Python-style center NMS is applied on top so the
     * semantics match the reference exactly.
     */
    fun findAll(
        gray: GrayImage,
        tpl: GrayImage,
        roi: Rect? = null,
        threshold: Float = 0.85f,
        maxResults: Int = 40,
        minDist: Int = 25
    ): List<Match> {
        val r = resolveRoi(gray, roi) ?: return emptyList()
        if (tpl.width > r.width() || tpl.height > r.height()) return emptyList()
        val raw = NativeVision.matchTemplateAll(
            gray, r.left, r.top, r.width(), r.height(), tpl,
            threshold, maxResults, minDist, minDist
        )
        val out = ArrayList<Match>(raw.size)
        for (m in raw) {
            val ax = r.left + m.x
            val ay = r.top + m.y
            val cx = ax + tpl.width / 2
            val cy = ay + tpl.height / 2
            val suppressed = out.any { o -> Math.abs(cx - o.centerX) <= minDist && Math.abs(cy - o.centerY) <= minDist }
            if (!suppressed) {
                out.add(Match(ax, ay, cx, cy, m.confidence, tpl.width, tpl.height))
            }
        }
        return out
    }

    /**
     * Normalized cross-correlation of two SAME-SIZE grayscale images
     * (1.0 = identical). Returns 0 when the sizes differ. Used for
     * crop-vs-crop comparisons where no search is involved — the
     * harvest's row-title dedup compares a fresh band-relative title
     * crop against the already-saved ones, all cut with identical
     * geometry, so a direct NCC is exact and far cheaper than a
     * template search.
     */
    fun nccSameSize(a: GrayImage, b: GrayImage): Float {
        if (a.width != b.width || a.height != b.height || a.data.size != b.data.size) return 0f
        val n = a.data.size
        if (n == 0) return 0f
        var meanA = 0.0
        var meanB = 0.0
        for (i in 0 until n) {
            meanA += a.data[i].toInt() and 0xFF
            meanB += b.data[i].toInt() and 0xFF
        }
        meanA /= n
        meanB /= n
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in 0 until n) {
            val da = (a.data[i].toInt() and 0xFF) - meanA
            val db = (b.data[i].toInt() and 0xFF) - meanB
            dot += da * db
            normA += da * da
            normB += db * db
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom > 0) (dot / denom).toFloat() else 0f
    }

    /**
     * NCC of two same-size grayscale images with [b] shifted vertically
     * by [dy] px relative to [a]: a's row y is compared against b's row
     * (y - dy), and only the overlapping rows contribute. Returns 0
     * when the sizes differ or the overlap covers less than half the
     * height. The harvest's row-title dedup scans dy in a small window
     * (±8 px) with this: band detection can place the same row's band
     * top a few px apart between overlapping screens, and the plain
     * same-position NCC then scored the SAME title as a new quest
     * (the rt_27/rt_28 duplicates in VIDEO_FINDINGS).
     */
    fun nccSameSizeShiftY(a: GrayImage, b: GrayImage, dy: Int): Float {
        if (a.width != b.width || a.height != b.height) return 0f
        val w = a.width
        val h = a.height
        val y0 = maxOf(0, dy)
        val y1 = minOf(h, h + dy)
        val rows = y1 - y0
        if (rows < h / 2) return 0f
        var meanA = 0.0
        var meanB = 0.0
        for (y in y0 until y1) {
            val offA = y * w
            val offB = (y - dy) * w
            for (x in 0 until w) {
                meanA += a.data[offA + x].toInt() and 0xFF
                meanB += b.data[offB + x].toInt() and 0xFF
            }
        }
        val n = (rows * w).toDouble()
        meanA /= n
        meanB /= n
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (y in y0 until y1) {
            val offA = y * w
            val offB = (y - dy) * w
            for (x in 0 until w) {
                val da = (a.data[offA + x].toInt() and 0xFF) - meanA
                val db = (b.data[offB + x].toInt() and 0xFF) - meanB
                dot += da * db
                normA += da * da
                normB += db * db
            }
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom > 0) (dot / denom).toFloat() else 0f
    }

    private fun resolveRoi(gray: GrayImage, roi: Rect?): Rect? {
        if (roi == null) return Rect(0, 0, gray.width, gray.height)
        val r = Rect(roi)
        if (r.left < 0) r.left = 0
        if (r.top < 0) r.top = 0
        if (r.right > gray.width) r.right = gray.width
        if (r.bottom > gray.height) r.bottom = gray.height
        return if (r.width() > 0 && r.height() > 0) r else null
    }

    // -- color -------------------------------------------------------------------

    /**
     * Fraction of pixels in [rect] whose HSV falls inside [hsvLo]..[hsvHi]
     * (OpenCV scale: H 0..179, S/V 0..255). Port of vision.color_ratio.
     * Hue wraps when lo > hi (red ranges), which cv2.inRange callers in the
     * Python code handled by splitting ranges manually.
     */
    fun colorRatio(bitmap: Bitmap, rect: Rect, hsvLo: FloatArray, hsvHi: FloatArray): Float {
        val r = clampRect(bitmap, rect) ?: return 0f
        val w = r.width()
        val h = r.height()
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, r.left, r.top, w, h)
        var inside = 0
        for (p in px) {
            if (hsvMatches(p, hsvLo, hsvHi)) inside++
        }
        return inside.toFloat() / px.size
    }

    /**
     * True when one ARGB pixel's HSV (OpenCV scale: H 0..179, S/V 0..255)
     * falls inside [hsvLo]..[hsvHi]; hue wraps when lo > hi. The per-pixel
     * test behind [colorRatio], exposed for structural color scans (e.g.
     * the harvest mode's gold-button band detection).
     */
    fun hsvMatches(argb: Int, hsvLo: FloatArray, hsvHi: FloatArray): Boolean {
        val hsv = FloatArray(3)
        Color.RGBToHSV(Color.red(argb), Color.green(argb), Color.blue(argb), hsv)
        val hh = hsv[0] / 2f          // 0..360 -> 0..180 (OpenCV scale)
        val ss = hsv[1] * 255f
        val vv = hsv[2] * 255f
        val hueOk = if (hsvLo[0] <= hsvHi[0]) {
            hh >= hsvLo[0] && hh <= hsvHi[0]
        } else {
            hh >= hsvLo[0] || hh <= hsvHi[0]
        }
        return hueOk && ss >= hsvLo[1] && ss <= hsvHi[1] && vv >= hsvLo[2] && vv <= hsvHi[2]
    }

    // -- assets --------------------------------------------------------------------

    /** Decodes an asset PNG to a grayscale template; null when unreadable. */
    fun grayFromAsset(assets: AssetManager, path: String): GrayImage? {
        val bmp = decodeAsset(assets, path) ?: return null
        val gray = toGray(bmp)
        bmp.recycle()
        return gray
    }

    private fun decodeAsset(assets: AssetManager, path: String): Bitmap? {
        return try {
            assets.open(path).use { BitmapFactory.decodeStream(it) }
        } catch (error: Throwable) {
            null
        }
    }

    // -- digit glyph reading (port of vision.read_number / match_glyph) -----------

    const val GLYPH_W = 16
    const val GLYPH_H = 24

    @Volatile
    private var glyphs: Map<String, FloatArray> = emptyMap()

    /** Loads digit glyph templates from `assets/<dir>/<d>.png` (Python load_glyphs). */
    fun loadDigitGlyphs(assets: AssetManager, dir: String = "antauto/digits"): Int {
        val out = HashMap<String, FloatArray>()
        val names = try {
            assets.list(dir)
        } catch (error: Throwable) {
            null
        } ?: return 0
        for (name in names) {
            if (!name.endsWith(".png")) continue
            val key = name.dropLast(4)
            if (key.isEmpty() || !key.all { it.isDigit() }) continue
            val bmp = decodeAsset(assets, "$dir/$name") ?: continue
            val w = bmp.width
            val h = bmp.height
            val px = IntArray(w * h)
            bmp.getPixels(px, 0, w, 0, 0, w, h)
            bmp.recycle()
            var floats = FloatArray(w * h) { i -> luminance(px[i]) / 255f }
            if (w != GLYPH_W || h != GLYPH_H) {
                floats = resizeArea(floats, w, h, GLYPH_W, GLYPH_H)
            }
            out[key] = floats
        }
        glyphs = out
        return out.size
    }

    fun digitGlyphCount(): Int = glyphs.size

    /** Reads an integer from a region of bright digits on a dark background. */
    fun readNumber(bitmap: Bitmap, rect: Rect, threshMask: Int = 110): Int? {
        return readNumberWithScore(bitmap, rect, threshMask).first
    }

    /**
     * Port of vision.read_number: threshold -> connected components ->
     * per-component glyph NCC. Returns (value, mean glyph score); the value
     * is null (and score 0) when nothing readable is found. Callers apply
     * the acceptance threshold (engine.read_points uses mean score >= 0.65).
     *
     * The mask is a LUMA threshold, exactly like the Python original
     * (cv2.threshold over cv2.COLOR_BGR2GRAY): a pixel counts when
     * 0.299R + 0.587G + 0.114B > thresh. This matters on the VN panel,
     * whose points digits are saturated YELLOW (measured (235,210,3) on
     * the live frame): the blue channel is ~0, so any near-white /
     * all-channels-high test misses the digits entirely, while their
     * luma is ~194 and passes easily.
     */
    fun readNumberWithScore(bitmap: Bitmap, rect: Rect, threshMask: Int = 110): Pair<Int?, Float> {
        val r = clampRect(bitmap, rect) ?: return Pair(null, 0f)
        val w = r.width()
        val h = r.height()
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, r.left, r.top, w, h)
        // cv2.threshold(gray, 110, 255, THRESH_BINARY): luma > thresh -> on.
        val binary = IntArray(w * h) { i ->
            val c = px[i]
            val luma = 0.299 * ((c ushr 16) and 0xFF) +
                0.587 * ((c ushr 8) and 0xFF) +
                0.114 * (c and 0xFF)
            if (luma > threshMask) 1 else 0
        }
        val comps = components(binary, w, h)
        if (comps.isEmpty()) return Pair(null, 0f)
        if (glyphs.isEmpty()) return Pair(null, 0f)
        val digits = StringBuilder()
        var scoreSum = 0f
        for (comp in comps) {
            val norm = normGlyph(binary, w, comp) ?: return Pair(null, 0f)
            val (digit, score) = matchGlyph(norm)
            if (digit == null) return Pair(null, 0f)
            // Every accepted component is logged (box relative to the read
            // region) so a bad read is diagnosable from the log alone.
            Log.i(
                TAG,
                "digit component box=(${comp.x},${comp.y} ${comp.w}x${comp.h}) digit=$digit " +
                    "score=${String.format(java.util.Locale.US, "%.3f", score)}"
            )
            digits.append(digit)
            scoreSum += score
        }
        val value = digits.toString().toIntOrNull() ?: return Pair(null, 0f)
        return Pair(value, scoreSum / comps.size)
    }

    private data class Component(val x: Int, val y: Int, val w: Int, val h: Int)

    /** Minimum plausible digit width; narrower components are edge slivers. */
    private const val MIN_DIGIT_W = 6

    /**
     * 8-connected components of a binary image, filtered and sorted by x —
     * port of vision.components (min_h=10, max_h=30, min_w=3, max_w=22,
     * area >= 20 pixels), plus one phase-F guard: components narrower
     * than [MIN_DIGIT_W] px are dropped as edge slivers (a read region
     * that clips a neighbouring glyph — e.g. the "R" of "Reset" beside
     * the points number — otherwise yields a thin vertical fragment that
     * glyph-matching can mistake for a digit). Real digit strokes in
     * this UI are 12-18 px wide, well above the cut.
     */
    private fun components(binary: IntArray, w: Int, h: Int): List<Component> {
        val labels = IntArray(w * h) { -1 }
        val out = ArrayList<Component>()
        val stack = IntArray(w * h)
        var label = 0
        for (start in binary.indices) {
            if (binary[start] == 0 || labels[start] >= 0) continue
            var sp = 0
            stack[sp++] = start
            labels[start] = label
            var minX = w
            var maxX = -1
            var minY = h
            var maxY = -1
            var area = 0
            while (sp > 0) {
                val idx = stack[--sp]
                area++
                val cx = idx % w
                val cy = idx / w
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = cx + dx
                        val ny = cy + dy
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                        val nIdx = ny * w + nx
                        if (binary[nIdx] != 0 && labels[nIdx] < 0) {
                            labels[nIdx] = label
                            stack[sp++] = nIdx
                        }
                    }
                }
            }
            label++
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (bh in 10..30 && bw in 3..22 && area >= 20) {
                if (bw < MIN_DIGIT_W) {
                    Log.d(
                        TAG,
                        "digit component dropped as sliver box=($minX,$minY ${bw}x$bh) area=$area " +
                            "(width < $MIN_DIGIT_W)"
                    )
                } else {
                    out.add(Component(minX, minY, bw, bh))
                }
            }
        }
        out.sortBy { it.x }
        return out
    }

    /**
     * Port of vision._norm_glyph: crop the component's bounding box, tighten
     * to the nonzero bounds inside it, area-resize to 16x24, values 0..1.
     */
    private fun normGlyph(binary: IntArray, imgW: Int, comp: Component): FloatArray? {
        var minX = comp.w
        var maxX = -1
        var minY = comp.h
        var maxY = -1
        for (yy in 0 until comp.h) {
            val rowOff = (comp.y + yy) * imgW + comp.x
            for (xx in 0 until comp.w) {
                if (binary[rowOff + xx] != 0) {
                    if (xx < minX) minX = xx
                    if (xx > maxX) maxX = xx
                    if (yy < minY) minY = yy
                    if (yy > maxY) maxY = yy
                }
            }
        }
        if (maxX < 0) return null
        val cw = maxX - minX + 1
        val ch = maxY - minY + 1
        val crop = FloatArray(cw * ch)
        for (yy in 0 until ch) {
            val rowOff = (comp.y + minY + yy) * imgW + comp.x + minX
            for (xx in 0 until cw) {
                crop[yy * cw + xx] = binary[rowOff + xx].toFloat()
            }
        }
        return resizeArea(crop, cw, ch, GLYPH_W, GLYPH_H)
    }

    /** Area-average resample (cv2.INTER_AREA equivalent for our small glyphs). */
    private fun resizeArea(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
        val dst = FloatArray(dw * dh)
        val scaleX = sw.toDouble() / dw
        val scaleY = sh.toDouble() / dh
        for (dy in 0 until dh) {
            val y0 = dy * scaleY
            val y1 = (dy + 1) * scaleY
            for (dx in 0 until dw) {
                val x0 = dx * scaleX
                val x1 = (dx + 1) * scaleX
                var sum = 0.0
                var weight = 0.0
                var sy = Math.floor(y0).toInt()
                while (sy < Math.ceil(y1) && sy < sh) {
                    if (sy >= 0) {
                        val wy = Math.min(y1, sy + 1.0) - Math.max(y0, sy.toDouble())
                        var sx = Math.floor(x0).toInt()
                        while (sx < Math.ceil(x1) && sx < sw) {
                            if (sx >= 0) {
                                val wx = Math.min(x1, sx + 1.0) - Math.max(x0, sx.toDouble())
                                val wgt = wx * wy
                                if (wgt > 0) {
                                    sum += src[sy * sw + sx] * wgt
                                    weight += wgt
                                }
                            }
                            sx++
                        }
                    }
                    sy++
                }
                dst[dy * dw + dx] = if (weight > 0) (sum / weight).toFloat() else 0f
            }
        }
        return dst
    }

    /** Normalized cross-correlation against every loaded glyph (vision.match_glyph). */
    private fun matchGlyph(norm: FloatArray): Pair<String?, Float> {
        var best: String? = null
        var bestScore = -1f
        for ((digit, g) in glyphs) {
            if (g.size != norm.size) continue
            var meanA = 0.0
            var meanB = 0.0
            for (i in norm.indices) {
                meanA += norm[i]
                meanB += g[i]
            }
            meanA /= norm.size
            meanB /= g.size
            var dot = 0.0
            var normA = 0.0
            var normB = 0.0
            for (i in norm.indices) {
                val a = norm[i] - meanA
                val b = g[i] - meanB
                dot += a * b
                normA += a * a
                normB += b * b
            }
            val denom = sqrt(normA) * sqrt(normB)
            val s = (dot / if (denom > 0) denom else 1.0).toFloat()
            if (s > bestScore) {
                bestScore = s
                best = digit
            }
        }
        return Pair(best, bestScore)
    }
}
