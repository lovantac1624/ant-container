package hieu9779.automate.core.domain.executor

import hieu9779.automate.core.domain.model.ActionResult
import hieu9779.automate.core.domain.model.MacroAction

interface ActionExecutor {
    suspend fun executeAction(
        action: MacroAction, 
        context: ExecutionContext? = null,
        groupThresholdOverride: Float? = null,
        extraPostDelay: Long = 0L
    ): ActionResult
}
