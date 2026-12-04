package hieu9779.automate.core.domain.logging

import timber.log.Timber
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Diagnostics sink for template/text/color DETECTION outcomes.
 *
 * Why this exists: the capture/gesture diagnostics added on 2026-12-04
 * proved frames reach the matcher (`AutoMateVD capture ok … blank=false`)
 * but no detection RESULT ever reached the uploaded diagnostics log —
 * the executor only Timber.d'd match outcomes, which land in the
 * AutoMate execution-log store, not in the host app's diagnostics log
 * (LaunchDiagnostics) that gets uploaded and read back after a field
 * failure. A run could therefore scan-and-miss for minutes invisibly.
 *
 * The host app installs [reporter] at startup (same static-hook pattern
 * as OverlayDiagnostics / OverlayHosts); the container forwards to
 * LaunchDiagnostics. With no reporter installed (standalone app) the
 * lines still go out through Timber, so logcat keeps them. Reporting
 * must never break execution: a throwing reporter is swallowed.
 *
 * All lines are prefixed `AutoMateVD detect …` so they sit next to the
 * existing `AutoMateVD capture …` / `AutoMateVD tap …` lines.
 */
object DetectionDiagnostics {

    @Volatile
    var reporter: ((String) -> Unit)? = null

    /** Emits one detection-diagnostics line. Never throws. */
    fun report(message: String) {
        try {
            Timber.i(message)
        } catch (t: Throwable) {
            // Observability only.
        }
        val sink = reporter ?: return
        try {
            sink(message)
        } catch (t: Throwable) {
            // Observability only; a failing sink must never break a run.
        }
    }
}

/**
 * Pure formatting for detection-outcome lines (JVM-testable).
 *
 * Conventions:
 * - FOUND lines carry the match centre in SCREEN coordinates (the same
 *   space taps are dispatched in), the confidence and the threshold.
 * - NOT FOUND template lines carry `best=` — the matcher's peak score
 *   even though it stayed below threshold — because best≈threshold is a
 *   near-miss (wrong threshold / slight visual change) while best≈0
 *   means the element is simply not on screen. When the matcher never
 *   produced a score (template larger than the search area, ROI
 *   invalid, …) the line prints `best=n/a`.
 */
object DetectLogLines {

    const val PREFIX = "AutoMateVD detect"

    private fun score(value: Float): String = String.format(Locale.US, "%.2f", value)

    private fun bestScore(confidence: Float): String =
        if (confidence > 0f) score(confidence) else "n/a"

    /** ` scale=0.67` suffix, or empty when no scale is supplied. */
    private fun scaleSuffix(scale: Float?): String =
        scale?.let { " scale=${String.format(Locale.US, "%.2f", it)}" } ?: ""

    /**
     * Scale suffix for a MISS line: the winning scale is only
     * meaningful when the matcher actually produced a score — with
     * `best=n/a` there is no winning scale, so it is omitted rather
     * than printing a misleading default.
     */
    private fun missScaleSuffix(scale: Float?, confidence: Float?): String =
        if (confidence != null && confidence > 0f) scaleSuffix(scale) else ""

    /** Short form of a macro/template id for log lines (first 8 chars). */
    fun shortId(id: String): String = id.take(8)

    /** Template reference as printed in lines: name when known, else id only. */
    private fun templateRef(name: String?, id: String): String =
        if (name.isNullOrBlank()) "id=${shortId(id)}" else "template='$name' id=${shortId(id)}"

    /** Truncates user text for a log line and flattens newlines. */
    fun clipText(text: String, maxChars: Int = 40): String {
        val flat = text.replace('\n', ' ').replace('\r', ' ')
        return if (flat.length <= maxChars) flat else flat.take(maxChars) + "…"
    }

    fun tapOnTemplate(
        templateName: String?,
        templateId: String,
        found: Boolean,
        x: Int? = null,
        y: Int? = null,
        confidence: Float? = null,
        threshold: Float? = null,
        elapsedMs: Long,
        tapOk: Boolean? = null,
        cached: Boolean = false,
        scale: Float? = null
    ): String {
        val ref = templateRef(templateName, templateId)
        val src = if (cached) " source=cached" else ""
        val thr = threshold?.let { score(it) } ?: "?"
        return if (found) {
            "$PREFIX tap_on_template $ref FOUND at ($x,$y) conf=${confidence?.let { score(it) } ?: "?"}${scaleSuffix(scale)} " +
                "threshold=$thr in ${elapsedMs}ms tap=${tapOk?.let { if (it) "ok" else "FAILED" } ?: "?"}$src"
        } else {
            "$PREFIX tap_on_template $ref NOT FOUND in ${elapsedMs}ms threshold=$thr " +
                "best=${confidence?.let { bestScore(it) } ?: "n/a"}${missScaleSuffix(scale, confidence)}$src"
        }
    }

    fun findTemplate(
        templateName: String?,
        templateId: String,
        variableName: String,
        found: Boolean,
        x: Int? = null,
        y: Int? = null,
        confidence: Float? = null,
        threshold: Float,
        elapsedMs: Long,
        scale: Float? = null
    ): String {
        val ref = templateRef(templateName, templateId)
        return if (found) {
            "$PREFIX find_template $ref FOUND at ($x,$y) conf=${confidence?.let { score(it) } ?: "?"}${scaleSuffix(scale)} " +
                "threshold=${score(threshold)} in ${elapsedMs}ms -> var='$variableName'"
        } else {
            "$PREFIX find_template $ref NOT FOUND best=${confidence?.let { bestScore(it) } ?: "n/a"}${missScaleSuffix(scale, confidence)} " +
                "threshold=${score(threshold)} in ${elapsedMs}ms -> var='$variableName' (EMPTY)"
        }
    }

    fun findAllTemplates(
        templateName: String?,
        templateId: String,
        tableVariable: String,
        count: Int,
        firstX: Int? = null,
        firstY: Int? = null,
        firstConfidence: Float? = null,
        threshold: Float,
        elapsedMs: Long,
        scale: Float? = null
    ): String {
        val ref = templateRef(templateName, templateId)
        val first = if (count > 0 && firstX != null && firstY != null) {
            " first=($firstX,$firstY) conf=${firstConfidence?.let { score(it) } ?: "?"}"
        } else {
            ""
        }
        // All matches of one find-all run share the single winning
        // scale chosen by the engine, so one scale= covers the line.
        val scalePart = if (count > 0) scaleSuffix(scale) else ""
        return "$PREFIX find_all_templates $ref count=$count$first$scalePart " +
            "threshold=${score(threshold)} in ${elapsedMs}ms -> table='$tableVariable'"
    }

    /**
     * CustomSwipe's template-anchor search — the one template consumer
     * the original detection-logging pass skipped. The anchor point is
     * the match centre in screen coordinates (where the swipe path is
     * re-based to).
     */
    fun customSwipeAnchor(
        templateName: String?,
        templateId: String,
        found: Boolean,
        x: Int? = null,
        y: Int? = null,
        confidence: Float? = null,
        threshold: Float,
        elapsedMs: Long,
        scale: Float? = null
    ): String {
        val ref = templateRef(templateName, templateId)
        return if (found) {
            "$PREFIX custom_swipe_anchor $ref FOUND at ($x,$y) conf=${confidence?.let { score(it) } ?: "?"}${scaleSuffix(scale)} " +
                "threshold=${score(threshold)} in ${elapsedMs}ms"
        } else {
            "$PREFIX custom_swipe_anchor $ref NOT FOUND in ${elapsedMs}ms threshold=${score(threshold)} " +
                "best=${confidence?.let { bestScore(it) } ?: "n/a"}${missScaleSuffix(scale, confidence)}"
        }
    }

    fun tapText(
        text: String,
        found: Boolean,
        x: Int? = null,
        y: Int? = null,
        confidence: Float? = null,
        elapsedMs: Long,
        timeoutMs: Long,
        tapOk: Boolean? = null
    ): String {
        return if (found) {
            "$PREFIX tap_text text='${clipText(text)}' FOUND at ($x,$y) " +
                "conf=${confidence?.let { score(it) } ?: "?"} in ${elapsedMs}ms " +
                "tap=${tapOk?.let { if (it) "ok" else "FAILED" } ?: "?"}"
        } else {
            "$PREFIX tap_text text='${clipText(text)}' NOT FOUND after ${timeoutMs}ms"
        }
    }

    fun findText(
        text: String,
        variableName: String,
        found: Boolean,
        x: Int? = null,
        y: Int? = null,
        confidence: Float? = null,
        elapsedMs: Long,
        timeoutMs: Long
    ): String {
        return if (found) {
            "$PREFIX find_text text='${clipText(text)}' FOUND at ($x,$y) " +
                "conf=${confidence?.let { score(it) } ?: "?"} in ${elapsedMs}ms -> var='$variableName'"
        } else {
            "$PREFIX find_text text='${clipText(text)}' NOT FOUND after ${timeoutMs}ms -> var='$variableName' (EMPTY)"
        }
    }

    fun readText(variableName: String, charCount: Int, elapsedMs: Long): String =
        "$PREFIX read_text var='$variableName' chars=$charCount in ${elapsedMs}ms"

    fun findColor(
        colorHex: String,
        variableName: String,
        found: Boolean,
        x: Int? = null,
        y: Int? = null,
        tolerance: Int,
        elapsedMs: Long
    ): String {
        return if (found) {
            "$PREFIX find_color color=$colorHex tol=$tolerance FOUND at ($x,$y) in ${elapsedMs}ms -> var='$variableName'"
        } else {
            "$PREFIX find_color color=$colorHex tol=$tolerance NOT FOUND in ${elapsedMs}ms -> var='$variableName' (EMPTY)"
        }
    }

    fun conditionTemplate(
        templateName: String?,
        templateId: String,
        result: Boolean,
        found: Boolean,
        confidence: Float? = null,
        threshold: Float,
        inverted: Boolean,
        skipOnPass: Boolean,
        scale: Float? = null
    ): String {
        val ref = templateRef(templateName, templateId)
        val mode = if (skipOnPass) " skipOnPass=true" else ""
        val inv = if (inverted) " inverted=true" else ""
        return "$PREFIX condition template_visible $ref result=$result found=$found " +
            "conf=${confidence?.let { score(it) } ?: "?"} best=${confidence?.let { bestScore(it) } ?: "n/a"}${missScaleSuffix(scale, confidence)} " +
            "threshold=${score(threshold)}$inv$mode"
    }

    fun conditionText(
        text: String,
        result: Boolean,
        found: Boolean,
        inverted: Boolean,
        skipOnPass: Boolean
    ): String {
        val mode = if (skipOnPass) " skipOnPass=true" else ""
        val inv = if (inverted) " inverted=true" else ""
        return "$PREFIX condition text_visible text='${clipText(text)}' result=$result found=$found$inv$mode"
    }

    fun conditionColor(
        colorHex: String,
        result: Boolean,
        found: Boolean,
        x: Int? = null,
        y: Int? = null,
        tolerance: Int,
        inverted: Boolean,
        skipOnPass: Boolean
    ): String {
        val mode = if (skipOnPass) " skipOnPass=true" else ""
        val inv = if (inverted) " inverted=true" else ""
        val at = if (found && x != null && y != null) " at ($x,$y)" else ""
        return "$PREFIX condition color_visible color=$colorHex tol=$tolerance result=$result found=$found$at$inv$mode"
    }

    fun summary(macroId: String, regionId: Int?, searches: Int, found: Int, missed: Int, elapsedMs: Long): String =
        "$PREFIX summary: macro=${shortId(macroId)} region=${regionId ?: "-"} " +
            "searches=$searches found=$found missed=$missed in ${elapsedMs}ms"
}

/**
 * Throttle for condition-outcome lines: conditions re-evaluate on every
 * retry attempt (and TapOnTemplate's pre-checks run them constantly),
 * so a line is emitted only when the OUTCOME for a key changes, or when
 * [intervalMs] has passed since the last emitted line for that key —
 * the same spirit as the 5 s throttling of the capture diagnostics.
 * Pure and JVM-testable (injectable clock).
 */
class DetectThrottle(
    private val intervalMs: Long = DEFAULT_INTERVAL_MS,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private data class Entry(val outcome: Boolean, val loggedAtMs: Long)

    private val entries = ConcurrentHashMap<String, Entry>()

    /** Returns true (once) when this (key, outcome) should be logged now. */
    fun shouldLog(key: String, outcome: Boolean): Boolean {
        val now = nowMs()
        var decision = false
        entries.compute(key) { _, previous ->
            when {
                previous == null -> {
                    decision = true
                    Entry(outcome, now)
                }
                previous.outcome != outcome -> {
                    decision = true
                    Entry(outcome, now)
                }
                now - previous.loggedAtMs >= intervalMs -> {
                    decision = true
                    Entry(outcome, now)
                }
                else -> previous
            }
        }
        return decision
    }

    companion object {
        const val DEFAULT_INTERVAL_MS = 5_000L
    }
}
