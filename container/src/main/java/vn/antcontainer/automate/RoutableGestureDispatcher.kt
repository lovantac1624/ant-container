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
        // the Main Display at that moment.
        return if (hieu9779.automate.core.domain.executor.RegionBinding.current() != null ||
            VirtualDisplayTargetManager.isTargetingVirtualDisplay()
        ) {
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
}
