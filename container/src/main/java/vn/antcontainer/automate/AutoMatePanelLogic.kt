package vn.antcontainer.automate

/**
 * Pure decision logic for direct per-region macro starts (tap a macro to
 * run it on THIS machine — no assignment step). Deliberately free of
 * Android dependencies so the start/switch rules are JVM-unit-testable;
 * [AutoMateMultiRunner.start] (direct start) drives its behaviour from
 * these functions. (The in-window Studio's Run flow no longer uses this:
 * it starts macros through the native ExecutionOverlayService floating
 * control — see [AutoMateEmbeddedRunPolicy]. The direct-start API stays
 * for its other callers.)
 */
object AutoMatePanelLogic {

    /** What a direct start request for (region, macro) must do first. */
    enum class DirectStartAction {
        /** Nothing active on the region — start right away. */
        START,

        /** The very same macro is already RUNNING/QUEUED/PAUSED — nothing to do. */
        ALREADY_ACTIVE,

        /** A DIFFERENT macro is RUNNING/QUEUED/PAUSED — stop it first, then start. */
        SWITCH
    }

    /** True while the region has a live (stoppable / switchable) instance. */
    fun isActive(status: AutoMateInstanceRegistry.Status?): Boolean =
        status?.state == AutoMateInstanceRegistry.State.RUNNING ||
            status?.state == AutoMateInstanceRegistry.State.QUEUED ||
            status?.state == AutoMateInstanceRegistry.State.PAUSED

    fun directStartAction(
        status: AutoMateInstanceRegistry.Status?,
        macroId: String
    ): DirectStartAction {
        if (!isActive(status)) return DirectStartAction.START
        return if (status?.macroId == macroId) {
            DirectStartAction.ALREADY_ACTIVE
        } else {
            DirectStartAction.SWITCH
        }
    }
}
