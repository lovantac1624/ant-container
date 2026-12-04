package vn.antcontainer.automate

import hieu9779.automate.core.domain.executor.GestureDispatcher
import hieu9779.automate.feature.execution.gesture.AccessibilityGestureDispatcher

/**
 * Routes gesture dispatch either to [VirtualDisplayGestureDispatcher] when a Virtual Display
 * region is targeted, or to [AccessibilityGestureDispatcher] for Main Display execution.
 */
class RoutableGestureDispatcher(
    private val fallback: AccessibilityGestureDispatcher,
    private val vdDispatcher: VirtualDisplayGestureDispatcher
) : GestureDispatcher {

    private fun active(): GestureDispatcher {
        // A region-bound (multi-instance) execution always goes to the VD
        // dispatcher for its own region, even if the Studio selection is on
        // the Main Display at that moment. The same holds for a pinned Studio
        // session: its gestures route to the VD dispatcher for the pinned
        // region. effectiveRegionId() covers all cases (binding > legacy
        // execution lease > Studio pin > global selection).
        return if (VirtualDisplayTargetManager.effectiveRegionId() != null) {
            vdDispatcher
        } else {
            // Decisive field diagnostic (throttled): a gesture routed
            // here lands on the HOST display, never in a game — the
            // 2026-12-04 in-window run failure was invisible in the
            // logs precisely because this fallback was silent.
            val now = System.currentTimeMillis()
            if (now - lastFallbackDiagMs >= DIAG_INTERVAL_MS) {
                lastFallbackDiagMs = now
                vn.antcontainer.LaunchDiagnostics.record(
                    "AutoMateVD gesture routed to HOST display: no VD target resolved " +
                        "(binding/lease/pin/selection all empty) — tap will NOT reach the game"
                )
            }
            fallback
        }
    }

    private companion object {
        const val DIAG_INTERVAL_MS = 5_000L

        @Volatile
        var lastFallbackDiagMs: Long = 0L
    }

    override suspend fun isAvailable(): Boolean = active().isAvailable()

    override suspend fun tap(x: Int, y: Int, durationMs: Long): Boolean {
        return active().tap(x, y, durationMs)
    }

    override suspend fun swipe(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Long
    ): Boolean {
        return active().swipe(startX, startY, endX, endY, durationMs)
    }

    override suspend fun back(): Boolean = active().back()

    override suspend fun swipePath(waypoints: List<Pair<Int, Int>>, durationMs: Long): Boolean {
        return active().swipePath(waypoints, durationMs)
    }

    override suspend fun pasteFromClipboard(text: String): Boolean {
        return active().pasteFromClipboard(text)
    }

    override suspend fun pressKey(key: hieu9779.automate.core.domain.model.PressKey): Boolean {
        return active().pressKey(key)
    }
}
