package hieu9779.automate.core.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed class ActionResult {
    @Serializable
    @SerialName("success")
    data class Success(
        val action: MacroAction,
        val executionTimeMs: Long
    ) : ActionResult()
    
    @Serializable
    @SerialName("failure")
    data class Failure(
        val action: MacroAction,
        val error: String,
        val executionTimeMs: Long
    ) : ActionResult()
    
    @Serializable
    @SerialName("template_not_found")
    data class TemplateNotFound(
        val action: MacroAction.TapOnTemplate,
        val attempts: Int,
        val executionTimeMs: Long
    ) : ActionResult()

    @Serializable
    @SerialName("skipped")
    data class Skipped(
        val action: MacroAction,
        val reason: String = "Conditions not met"
    ) : ActionResult()
}
