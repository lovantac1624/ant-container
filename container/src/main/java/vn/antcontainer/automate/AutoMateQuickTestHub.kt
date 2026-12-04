package vn.antcontainer.automate

/**
 * Pending Studio-restore bookkeeping for embedded Quick Test runs.
 *
 * When the embedded Studio starts a Builder Quick Test it hides (the
 * in-window execution control takes the screen); unlike a list run —
 * where the user reopens the Studio manually — a Quick Test is a
 * detour out of the Builder, so when the quick-test session ends the
 * Studio must come BACK on its own, still on the Builder route for
 * the macro being edited (the hidden Studio window keeps its views
 * attached, so its navigation/editor state survives — see
 * AutoMateStudioWindow). The flow:
 *
 * 1. The Studio marks the region when it starts the quick-test
 *    service ([markStarted]).
 * 2. The quick-test session ends → the execution control detaches →
 *    the region's hosted-control presence falls → the per-window
 *    controller consumes the mark ([consumeRestore]) and re-shows
 *    its Studio window.
 * 3. Anything that takes the screen back first — the user reopening
 *    the Studio by hand, a list run starting — clears the mark
 *    ([clear]), so a stale mark can never resurrect the Studio after
 *    some later, unrelated control detach.
 *
 * The state is a single region slot: the legacy execution control is
 * a single global instance, so at most one quick-test session (hence
 * one pending restore) can exist at a time. The pure state class is
 * JVM-unit-testable; [AutoMateQuickTestHub] is the process-wide
 * instance the Studio content and the window controllers share.
 */
class QuickTestRestoreState {

    private var pendingRegionId: Int? = null

    /** Records that [regionId]'s Studio is owed a restore. */
    @Synchronized
    fun markStarted(regionId: Int) {
        pendingRegionId = regionId
    }

    /** Drops the pending restore for [regionId], if it is the marked one. */
    @Synchronized
    fun clear(regionId: Int) {
        if (pendingRegionId == regionId) {
            pendingRegionId = null
        }
    }

    /** True while a restore is pending for [regionId]. */
    @Synchronized
    fun isPending(regionId: Int): Boolean = pendingRegionId == regionId

    /**
     * Consumes the pending restore for [regionId]: returns true
     * exactly once per [markStarted], so one session end restores the
     * Studio one time and later detaches do nothing.
     */
    @Synchronized
    fun consumeRestore(regionId: Int): Boolean {
        if (pendingRegionId != regionId) return false
        pendingRegionId = null
        return true
    }
}

/** Process-wide [QuickTestRestoreState] shared by Studio and window controllers. */
object AutoMateQuickTestHub {

    private val state = QuickTestRestoreState()

    fun markStarted(regionId: Int) = state.markStarted(regionId)

    fun clear(regionId: Int) = state.clear(regionId)

    fun isPending(regionId: Int): Boolean = state.isPending(regionId)

    fun consumeRestore(regionId: Int): Boolean = state.consumeRestore(regionId)
}
