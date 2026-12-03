package vn.antcontainer.automate

/**
 * Pure decision logic for the in-window AutoMate macro panel (tap a macro
 * to run it on THIS machine — no assignment step). Deliberately free of
 * Android dependencies so the panel's start/switch/stop rules are
 * JVM-unit-testable; [AutoMateMultiRunner.start] (direct start) and
 * [AutoMateMacroPanel] both drive their behaviour from these functions.
 */
object AutoMatePanelLogic {

    /** What a direct start request for (region, macro) must do first. */
    enum class DirectStartAction {
        /** Nothing active on the region — start right away. */
        START,

        /** The very same macro is already RUNNING/QUEUED — nothing to do. */
        ALREADY_ACTIVE,

        /** A DIFFERENT macro is RUNNING/QUEUED — stop it first, then start. */
        SWITCH
    }

    /** How one macro row renders, given the region's current runner status. */
    enum class RowState {
        /** This macro is not the region's active one and the region is idle. */
        IDLE,

        /** This macro is the region's RUNNING instance. */
        RUNNING_THIS,

        /** This macro is the region's QUEUED instance. */
        QUEUED_THIS,

        /** A different macro is RUNNING/QUEUED on the region (tap = switch). */
        OTHER_ACTIVE
    }

    fun isActive(status: AutoMateInstanceRegistry.Status?): Boolean =
        status?.state == AutoMateInstanceRegistry.State.RUNNING ||
            status?.state == AutoMateInstanceRegistry.State.QUEUED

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

    fun rowStateFor(
        status: AutoMateInstanceRegistry.Status?,
        macroId: String
    ): RowState {
        if (!isActive(status)) return RowState.IDLE
        if (status?.macroId != macroId) return RowState.OTHER_ACTIVE
        return if (status?.state == AutoMateInstanceRegistry.State.RUNNING) {
            RowState.RUNNING_THIS
        } else {
            RowState.QUEUED_THIS
        }
    }
}
