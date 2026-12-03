package vn.antcontainer.automate

/**
 * Pure routing/gating decisions for the Studio's Run flow, split by host:
 * the full-screen [AutoMateStudioActivity] versus the EMBEDDED (in-window)
 * Studio hosted inside one machine's Virtual Display window. Deliberately
 * free of Android dependencies so the rules are JVM-unit-testable;
 * [AutoMateStudioContent] drives its Run behaviour from these functions.
 *
 * Embedded runs deliberately do NOT use [AutoMateMultiRunner]: Joshua's
 * model is that tapping a macro's green ▶ in the machine's Studio brings
 * up that macro's OWN native floating control — the vendored
 * ExecutionOverlayService overlay (floating button → Run Macro
 * Variables/Configuration panel → pause/resume/stop while running) —
 * exactly like the standalone AutoMate app. Since the control is hosted
 * INSIDE the machine's own VD window (see [HostMode.IN_WINDOW]), an
 * embedded start needs no draw-overlays permission at all. The legacy
 * engine is a single global instance whose capture/gesture layers
 * resolve [VirtualDisplayTargetManager.effectiveRegionId]; the embedded
 * session is pinned to its machine, so the run acts on that machine's
 * VD frame only — while the control's HOST is bound explicitly to the
 * starting region at start time, so it stays in that machine's window
 * even if the Studio pin later moves.
 */
object AutoMateEmbeddedRunPolicy {

    /** Which execution path a Studio Run request takes. */
    enum class RunPath {
        /** Embedded (in-window) Studio: the macro's native floating control via ExecutionOverlayService. */
        EMBEDDED_LEGACY_SERVICE,

        /** Activity Studio: the existing launch flow (overlay service / media projection / accessibility). */
        ACTIVITY_FLOW
    }

    fun runPath(embedded: Boolean): RunPath =
        if (embedded) RunPath.EMBEDDED_LEGACY_SERVICE else RunPath.ACTIVITY_FLOW

    /** Where the execution floating control is hosted for a Studio run. */
    enum class HostMode {
        /** Inside the run region's own Virtual Display window, at the VD-proportional scale. */
        IN_WINDOW,

        /** The system overlay (TYPE_APPLICATION_OVERLAY), as the standalone app does. */
        SYSTEM_OVERLAY
    }

    fun hostMode(embedded: Boolean): HostMode =
        if (embedded) HostMode.IN_WINDOW else HostMode.SYSTEM_OVERLAY

    /**
     * Gate outcome for an embedded start. Conditions are evaluated in
     * declaration order: the FIRST failing gate wins, so the user sees
     * the most fundamental problem first (a busy engine before liveness
     * before the Web Control interlock). There is deliberately no
     * permission gate: the control is hosted in-app, inside the
     * machine's window, which needs no system permission.
     */
    enum class StartGate {
        /** All gates pass — start the execution overlay service. */
        START,

        /** The single legacy engine is already executing a macro; a second start would re-target its overlay. */
        LEGACY_ALREADY_EXECUTING,

        /** The pinned machine's Virtual Display session is gone. */
        VD_NOT_LIVE,

        /** A Web Control customer is actually connected to the pinned region. */
        VIEWER_ACTIVE
    }

    fun startGate(
        legacyAlreadyExecuting: Boolean,
        hasLiveVdTarget: Boolean,
        viewerActive: Boolean
    ): StartGate = when {
        legacyAlreadyExecuting -> StartGate.LEGACY_ALREADY_EXECUTING
        !hasLiveVdTarget -> StartGate.VD_NOT_LIVE
        viewerActive -> StartGate.VIEWER_ACTIVE
        else -> StartGate.START
    }

    /** Which ExecutionOverlayService start entry an embedded start uses. */
    enum class ServiceEntry {
        /** ExecutionOverlayService.startInWindow — a plain macro run. */
        PLAIN,

        /** ExecutionOverlayService.startForGroupInWindow — group overrides (threshold / source size / extra delay) present. */
        GROUP
    }

    fun serviceEntry(
        groupThreshold: Float?,
        sourceWidth: Int?,
        extraPostDelay: Long
    ): ServiceEntry =
        if (groupThreshold != null || sourceWidth != null || extraPostDelay > 0L) {
            ServiceEntry.GROUP
        } else {
            ServiceEntry.PLAIN
        }
}
