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
        // region. effectiveRegionId() covers all three cases (binding >
        // Studio pin > global selection).
        return if (VirtualDisplayTargetManager.effectiveRegionId() != null) {
            vdDispatcher
        } else {
            fallback
        }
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
