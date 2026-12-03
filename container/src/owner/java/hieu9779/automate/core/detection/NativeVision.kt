package hieu9779.automate.core.detection

import android.graphics.Bitmap
import hieu9779.automate.core.detection.model.GrayImage
import timber.log.Timber
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * JNI bridge to the lightweight C11 vision engine (`libautomate_vision.so`),
 * with a mathematically equivalent pure-Kotlin fallback for JVM unit tests
 * or devices where native loading fails.
 */
object NativeVision {

    @Volatile
    var isNativeLoaded: Boolean = false
        private set

    fun initialize(): Boolean {
        if (isNativeLoaded) return true
        return try {
            System.loadLibrary("automate_vision")
            isNativeLoaded = true
            Timber.d("NativeVision library loaded successfully")
            true
        } catch (t: Throwable) {
            Timber.e(t, "Failed to load libautomate_vision; falling back to Kotlin implementation")
            false
        }
    }

    fun bitmapToGrayscale(
        bitmap: Bitmap,
        applyNormalization: Boolean,
        applyBlur: Boolean
    ): GrayImage {
        val w = bitmap.width
        val h = bitmap.height
        require(w > 0 && h > 0) { "Invalid bitmap dimensions: ${w}x${h}" }

        if (isNativeLoaded) {
            val safeBitmap = if (bitmap.config == Bitmap.Config.ARGB_8888) {
                bitmap
            } else {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            }
            if (safeBitmap != null) {
                try {
                    val bytes = nativeBitmapToGrayscale(safeBitmap, applyNormalization, applyBlur)
                    if (bytes != null && bytes.size == w * h) {
                        return GrayImage(w, h, bytes)
                    }
                } finally {
                    if (safeBitmap !== bitmap) safeBitmap.recycle()
                }
            }
        }

        // Pure-Kotlin fallback (used on JVM tests or non-ARGB_8888 fallback)
        val pixels = IntArray(w * h)
        val srcBitmap = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: bitmap
        } else {
            bitmap
        }
        try {
            srcBitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        } finally {
            if (srcBitmap !== bitmap) srcBitmap.recycle()
        }

        val gray = ByteArray(w * h)
        for (i in pixels.indices) {
            val px = pixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            gray[i] = ((77 * r + 150 * g + 29 * b + 128) ushr 8).toByte()
        }
        val blurred = if (applyBlur) gaussianBlur3x3Kotlin(gray, w, h) else gray
        if (applyNormalization) normalizeMinMaxKotlin(blurred)
        return GrayImage(w, h, blurred)
    }

    fun resizeGrayscale(src: GrayImage, dstW: Int, dstH: Int): GrayImage {
        if (src.width == dstW && src.height == dstH) return src.copy()
        if (isNativeLoaded) {
            val bytes = nativeResizeGrayscale(src.data, src.width, src.height, dstW, dstH)
            if (bytes != null && bytes.size == dstW * dstH) {
                return GrayImage(dstW, dstH, bytes)
            }
        }
        return GrayImage(dstW, dstH, resizeBilinearKotlin(src.data, src.width, src.height, dstW, dstH))
    }

    data class RawMatch(val confidence: Float, val x: Int, val y: Int)

    fun matchTemplateBest(
        src: GrayImage,
        roiX: Int,
        roiY: Int,
        roiW: Int,
        roiH: Int,
        tpl: GrayImage
    ): RawMatch? {
        if (roiX < 0 || roiY < 0 || roiW <= 0 || roiH <= 0 ||
            roiX + roiW > src.width || roiY + roiH > src.height ||
            tpl.width > roiW || tpl.height > roiH
        ) {
            return null
        }

        if (isNativeLoaded) {
            val out = FloatArray(3)
            val ok = nativeMatchTemplateBest(
                src.data, src.width, src.height,
                roiX, roiY, roiW, roiH,
                tpl.data, tpl.width, tpl.height,
                out
            )
            if (ok) {
                return RawMatch(out[0], out[1].toInt(), out[2].toInt())
            }
        }

        return matchTemplateBestKotlin(src, roiX, roiY, roiW, roiH, tpl)
    }

    fun matchTemplateAll(
        src: GrayImage,
        roiX: Int,
        roiY: Int,
        roiW: Int,
        roiH: Int,
        tpl: GrayImage,
        threshold: Float,
        maxResults: Int,
        blankRadiusX: Int,
        blankRadiusY: Int
    ): List<RawMatch> {
        if (maxResults <= 0 || roiX < 0 || roiY < 0 || roiW <= 0 || roiH <= 0 ||
            roiX + roiW > src.width || roiY + roiH > src.height ||
            tpl.width > roiW || tpl.height > roiH
        ) {
            return emptyList()
        }

        if (isNativeLoaded) {
            val out = FloatArray(maxResults * 3)
            val count = nativeMatchTemplateAll(
                src.data, src.width, src.height,
                roiX, roiY, roiW, roiH,
                tpl.data, tpl.width, tpl.height,
                threshold, maxResults, blankRadiusX, blankRadiusY,
                out
            )
            if (count <= 0) return emptyList()
            return List(count) { i ->
                RawMatch(out[i * 3], out[i * 3 + 1].toInt(), out[i * 3 + 2].toInt())
            }
        }

        return matchTemplateAllKotlin(
            src, roiX, roiY, roiW, roiH, tpl,
            threshold, maxResults, blankRadiusX, blankRadiusY
        )
    }

    // ==================== JNI Declarations ====================

    @JvmStatic
    private external fun nativeBitmapToGrayscale(
        bitmap: Bitmap,
        applyNormalization: Boolean,
        applyBlur: Boolean
    ): ByteArray?

    @JvmStatic
    private external fun nativeResizeGrayscale(
        src: ByteArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int
    ): ByteArray?

    @JvmStatic
    private external fun nativeMatchTemplateBest(
        src: ByteArray,
        srcW: Int,
        srcH: Int,
        roiX: Int,
        roiY: Int,
        roiW: Int,
        roiH: Int,
        tpl: ByteArray,
        tplW: Int,
        tplH: Int,
        outBest: FloatArray
    ): Boolean

    @JvmStatic
    private external fun nativeMatchTemplateAll(
        src: ByteArray,
        srcW: Int,
        srcH: Int,
        roiX: Int,
        roiY: Int,
        roiW: Int,
        roiH: Int,
        tpl: ByteArray,
        tplW: Int,
        tplH: Int,
        threshold: Float,
        maxResults: Int,
        blankRadiusX: Int,
        blankRadiusY: Int,
        outMatches: FloatArray
    ): Int

    // ==================== Pure-Kotlin Reference Implementation ====================

    internal fun reflect101(idx: Int, len: Int): Int {
        if (len <= 1) return 0
        var i = idx
        while (i < 0 || i >= len) {
            if (i < 0) i = -i
            if (i >= len) i = 2 * len - 2 - i
        }
        return i
    }

    internal fun gaussianBlur3x3Kotlin(src: ByteArray, w: Int, h: Int): ByteArray {
        val tmp = IntArray(w * h)
        for (y in 0 until h) {
            val rowOff = y * w
            if (w == 1) {
                tmp[rowOff] = (src[rowOff].toInt() and 0xFF) * 4
            } else {
                tmp[rowOff] = (src[rowOff + 1].toInt() and 0xFF) * 2 + (src[rowOff].toInt() and 0xFF) * 2
                for (x in 1 until w - 1) {
                    tmp[rowOff + x] = (src[rowOff + x - 1].toInt() and 0xFF) +
                        (src[rowOff + x].toInt() and 0xFF) * 2 +
                        (src[rowOff + x + 1].toInt() and 0xFF)
                }
                tmp[rowOff + w - 1] = (src[rowOff + w - 2].toInt() and 0xFF) * 2 +
                    (src[rowOff + w - 1].toInt() and 0xFF) * 2
            }
        }
        val dst = ByteArray(w * h)
        for (y in 0 until h) {
            val r0 = reflect101(y - 1, h) * w
            val r1 = y * w
            val r2 = reflect101(y + 1, h) * w
            for (x in 0 until w) {
                dst[r1 + x] = ((tmp[r0 + x] + tmp[r1 + x] * 2 + tmp[r2 + x] + 8) ushr 4).toByte()
            }
        }
        return dst
    }

    internal fun normalizeMinMaxKotlin(data: ByteArray) {
        if (data.isEmpty()) return
        var minv = 255
        var maxv = 0
        for (b in data) {
            val v = b.toInt() and 0xFF
            if (v < minv) minv = v
            if (v > maxv) maxv = v
        }
        if (maxv <= minv) return
        val scale = 255.0 / (maxv - minv)
        for (i in data.indices) {
            val v = data[i].toInt() and 0xFF
            data[i] = ((v - minv) * scale).roundToInt().coerceIn(0, 255).toByte()
        }
    }

    internal fun resizeBilinearKotlin(
        src: ByteArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int
    ): ByteArray {
        val dst = ByteArray(dstW * dstH)
        val scaleX = srcW.toDouble() / dstW
        val scaleY = srcH.toDouble() / dstH
        for (y in 0 until dstH) {
            val fy = (y + 0.5) * scaleY - 0.5
            var iy = floor(fy).toInt()
            var wy = fy - iy
            if (iy < 0) {
                iy = 0
                wy = 0.0
            }
            var iy1 = iy + 1
            if (iy >= srcH - 1) {
                iy = srcH - 1
                iy1 = srcH - 1
                wy = 0.0
            }
            for (x in 0 until dstW) {
                val fx = (x + 0.5) * scaleX - 0.5
                var ix = floor(fx).toInt()
                var wx = fx - ix
                if (ix < 0) {
                    ix = 0
                    wx = 0.0
                }
                var ix1 = ix + 1
                if (ix >= srcW - 1) {
                    ix = srcW - 1
                    ix1 = srcW - 1
                    wx = 0.0
                }
                val p00 = src[iy * srcW + ix].toInt() and 0xFF
                val p10 = src[iy * srcW + ix1].toInt() and 0xFF
                val p01 = src[iy1 * srcW + ix].toInt() and 0xFF
                val p11 = src[iy1 * srcW + ix1].toInt() and 0xFF
                val top = p00 * (1.0 - wx) + p10 * wx
                val bot = p01 * (1.0 - wx) + p11 * wx
                dst[y * dstW + x] = (top * (1.0 - wy) + bot * wy + 0.5).toInt().coerceIn(0, 255).toByte()
            }
        }
        return dst
    }

    internal fun computeCCoeffNormedKotlin(
        src: GrayImage,
        roiX: Int,
        roiY: Int,
        roiW: Int,
        roiH: Int,
        tpl: GrayImage
    ): FloatArray {
        val resW = roiW - tpl.width + 1
        val resH = roiH - tpl.height + 1
        val out = FloatArray(resW * resH)
        val n = tpl.width * tpl.height
        var tplSum = 0.0
        for (b in tpl.data) tplSum += (b.toInt() and 0xFF)
        val tplMean = tplSum / n
        val tplZero = DoubleArray(n)
        var tplEnergy = 0.0
        for (i in 0 until n) {
            val d = (tpl.data[i].toInt() and 0xFF) - tplMean
            tplZero[i] = d
            tplEnergy += d * d
        }
        if (tplEnergy <= 1e-12) return out

        val intW = roiW + 1
        val sumI = LongArray(intW * (roiH + 1))
        val sumI2 = LongArray(intW * (roiH + 1))
        for (y in 0 until roiH) {
            var rs1 = 0L
            var rs2 = 0L
            val sOff = (roiY + y) * src.width + roiX
            val cur = (y + 1) * intW
            val prev = y * intW
            for (x in 0 until roiW) {
                val v = (src.data[sOff + x].toInt() and 0xFF).toLong()
                rs1 += v
                rs2 += v * v
                sumI[cur + x + 1] = sumI[prev + x + 1] + rs1
                sumI2[cur + x + 1] = sumI2[prev + x + 1] + rs2
            }
        }

        val invN = 1.0 / n
        for (y in 0 until resH) {
            for (x in 0 until resW) {
                var num = 0.0
                for (ty in 0 until tpl.height) {
                    val sRow = (roiY + y + ty) * src.width + roiX + x
                    val tRow = ty * tpl.width
                    for (tx in 0 until tpl.width) {
                        num += (src.data[sRow + tx].toInt() and 0xFF) * tplZero[tRow + tx]
                    }
                }
                val x1 = x + tpl.width
                val y1 = y + tpl.height
                val s1 = sumI[y1 * intW + x1] - sumI[y * intW + x1] - sumI[y1 * intW + x] + sumI[y * intW + x]
                val s2 = sumI2[y1 * intW + x1] - sumI2[y * intW + x1] - sumI2[y1 * intW + x] + sumI2[y * intW + x]
                val wndVar = s2.toDouble() - (s1.toDouble() * s1.toDouble()) * invN
                if (wndVar > 1e-12) {
                    val denom = sqrt(wndVar * tplEnergy)
                    if (denom > 1e-12) {
                        out[y * resW + x] = (num / denom).coerceIn(-1.0, 1.0).toFloat()
                    }
                }
            }
        }
        return out
    }

    private fun matchTemplateBestKotlin(
        src: GrayImage,
        roiX: Int,
        roiY: Int,
        roiW: Int,
        roiH: Int,
        tpl: GrayImage
    ): RawMatch {
        val resW = roiW - tpl.width + 1
        val resH = roiH - tpl.height + 1
        val map = computeCCoeffNormedKotlin(src, roiX, roiY, roiW, roiH, tpl)
        var bestVal = -2f
        var bestX = 0
        var bestY = 0
        for (y in 0 until resH) {
            val row = y * resW
            for (x in 0 until resW) {
                val v = map[row + x]
                if (v > bestVal) {
                    bestVal = v
                    bestX = x
                    bestY = y
                }
            }
        }
        return RawMatch(bestVal, bestX, bestY)
    }

    private fun matchTemplateAllKotlin(
        src: GrayImage,
        roiX: Int,
        roiY: Int,
        roiW: Int,
        roiH: Int,
        tpl: GrayImage,
        threshold: Float,
        maxResults: Int,
        blankRadiusX: Int,
        blankRadiusY: Int
    ): List<RawMatch> {
        val resW = roiW - tpl.width + 1
        val resH = roiH - tpl.height + 1
        val map = computeCCoeffNormedKotlin(src, roiX, roiY, roiW, roiH, tpl)
        val results = ArrayList<RawMatch>()
        for (i in 0 until maxResults) {
            var bestVal = -2f
            var bestX = 0
            var bestY = 0
            for (y in 0 until resH) {
                val row = y * resW
                for (x in 0 until resW) {
                    val v = map[row + x]
                    if (v > bestVal) {
                        bestVal = v
                        bestX = x
                        bestY = y
                    }
                }
            }
            if (bestVal < threshold) break
            results.add(RawMatch(bestVal, bestX, bestY))
            val bx1 = (bestX - blankRadiusX).coerceAtLeast(0)
            val by1 = (bestY - blankRadiusY).coerceAtLeast(0)
            val bx2 = (bestX + blankRadiusX).coerceAtMost(resW - 1)
            val by2 = (bestY + blankRadiusY).coerceAtMost(resH - 1)
            for (by in by1..by2) {
                val row = by * resW
                for (bx in bx1..bx2) {
                    map[row + bx] = -2f
                }
            }
        }
        return results
    }
}
