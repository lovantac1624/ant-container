package vn.antcontainer.automate

/** One variable definition of a macro, as served to the buyer's web form. */
data class WebVariableDef(
    val name: String,
    val type: String,
    val initialValue: String,
    val options: List<String> = emptyList(),
    val group: String? = null
) {
    /** Types the web form can edit; COORDINATE/TABLE/OBJECT stay fixed. */
    val editable: Boolean
        get() = type == "STRING" || type == "NUMBER" || type == "BOOLEAN" || type == "DROPDOWN"
}

/** The assigned macro's name + variable definitions for one region. */
data class WebMacroSchema(
    val macroId: String,
    val name: String,
    val variables: List<WebVariableDef>
)

/**
 * Pure rules for the Web Control buyer channel into AutoMate.
 *
 * Locally started instances keep the long-standing interlock (commit
 * 9fd447e): a region with a live Web Control viewer is skipped at start,
 * and the session watchdog stops a local instance when a customer connects
 * mid-run — a paying customer must never fight AutoMate over the machine.
 *
 * An instance the buyer THEMSELVES started from the Web Control play page
 * is "web-owned": the active viewer is the person who asked for the run,
 * so the viewer-active checks must not block or stop it. Every other gate
 * (assignment, one instance per region, the instance cap/queue) applies
 * unchanged. The marker lives in [AutoMateMultiRunner] and is cleared when
 * the instance stops or finishes for any reason.
 *
 * Android-free so the exemption is unit-testable on the JVM.
 */
object AutoMateWebInterlock {

    /** True when a live viewer blocks a start attempt for this region. */
    fun viewerBlocksStart(viewerActive: Boolean, webOwned: Boolean): Boolean =
        viewerActive && !webOwned

    /** True when the watchdog must stop this region's instance for a viewer. */
    fun watchdogStopsForViewer(viewerActive: Boolean, webOwned: Boolean): Boolean =
        viewerActive && !webOwned

    /** True when a queued instance may be promoted despite a live viewer. */
    fun promotionBlockedByViewer(viewerActive: Boolean, webOwned: Boolean): Boolean =
        viewerActive && !webOwned

    /**
     * The state string the Web Control host sync reports for one region:
     * "on" (running or paused — the macro is engaged), "queued", "off"
     * (assigned but idle), or "unassigned" (no macro assigned, so the
     * buyer's button stays disabled). "unavailable" is produced by the
     * session layer, not here: it means the region/session cannot answer.
     */
    fun webState(status: AutoMateInstanceRegistry.Status?, hasAssignment: Boolean): String =
        when (status?.state) {
            AutoMateInstanceRegistry.State.RUNNING,
            AutoMateInstanceRegistry.State.PAUSED -> "on"
            AutoMateInstanceRegistry.State.QUEUED -> "queued"
            else -> if (hasAssignment) "off" else "unassigned"
        }
}
