package vn.antcontainer.automate

/**
 * Pure start planning for a parallel run: given the active regions, the
 * persisted region -> macro assignments, and which regions are currently
 * live-controlled by a Web Control customer, decide per region whether to
 * start its own assigned macro or skip it (and why).
 *
 * Kept Android-free so the rules are unit-testable:
 * - no assignment -> Skip("Chưa gán macro")
 * - Web Control viewer active (a customer is actually connected) -> Skip(interlock)
 * - otherwise -> Start(regionId, assignedMacroId) — each region starts a
 *   DIFFERENT macro when assignments differ.
 */
object AutoMateStartPlanner {

    sealed interface Decision {
        data class Start(val regionId: Int, val macroId: String) : Decision
        data class Skip(val regionId: Int, val macroId: String, val reason: String) : Decision
    }

    const val REASON_NO_MACRO = "Chưa gán macro"
    const val REASON_WEB_LIVE = "Đang có khách Web Control"

    fun plan(
        activeRegionIds: List<Int>,
        assignments: Map<Int, String>,
        isWebControlViewerActive: (Int) -> Boolean
    ): List<Decision> {
        return activeRegionIds.map { regionId ->
            val macroId = assignments[regionId]?.takeIf { it.isNotBlank() }
            when {
                macroId == null -> Decision.Skip(regionId, "", REASON_NO_MACRO)
                isWebControlViewerActive(regionId) -> Decision.Skip(regionId, macroId, REASON_WEB_LIVE)
                else -> Decision.Start(regionId, macroId)
            }
        }
    }
}
