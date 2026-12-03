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
 * exactly like the standalone AutoMate app. The legacy engine is a single
 * global instance whose capture/gesture layers resolve
 * [VirtualDisplayTargetManager.effectiveRegionId]; the embedded session
 * is pinned to its machine, so the run acts on that machine's VD frame
 * only.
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

    /**
     * Gate outcome for an embedded start. Conditions are evaluated in
     * declaration order: the FIRST failing gate wins, so the user sees the
     * most fundamental problem first (permission before liveness before
     * the Web Control interlock).
     */
    enum class StartGate {
        /** All gates pass — start the execution overlay service. */
        START,

        /** The floating control is a system overlay: without the draw-overlays permission it cannot appear. */
        NEEDS_OVERLAY_PERMISSION,

        /** The single legacy engine is already executing a macro; a second start would re-target its overlay. */
        LEGACY_ALREADY_EXECUTING,

        /** The pinned machine's Virtual Display session is gone. */
        VD_NOT_LIVE,

        /** A Web Control customer is actually connected to the pinned region. */
        VIEWER_ACTIVE
    }

    fun startGate(
        canDrawOverlays: Boolean,
        legacyAlreadyExecuting: Boolean,
        hasLiveVdTarget: Boolean,
        viewerActive: Boolean
    ): StartGate = when {
        !canDrawOverlays -> StartGate.NEEDS_OVERLAY_PERMISSION
        legacyAlreadyExecuting -> StartGate.LEGACY_ALREADY_EXECUTING
        !hasLiveVdTarget -> StartGate.VD_NOT_LIVE
        viewerActive -> StartGate.VIEWER_ACTIVE
        else -> StartGate.START
    }

    /** Which ExecutionOverlayService start entry an embedded start uses. */
    enum class ServiceEntry {
        /** ExecutionOverlayService.start — a plain macro run. */
        PLAIN,

        /** ExecutionOverlayService.startForGroup — group overrides (threshold / source size / extra delay) present. */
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
