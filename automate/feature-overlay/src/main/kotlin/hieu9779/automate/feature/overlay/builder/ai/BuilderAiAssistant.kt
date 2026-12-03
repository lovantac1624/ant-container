package hieu9779.automate.feature.overlay.builder.ai

import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.Template
import kotlin.reflect.KClass

/**
 * AI Assist for the macro builder — suggests next actions based on context.
 *
 * This is a scaffold for the AI suggestion system. In production, this would:
 * - Analyze the current macro's action sequence pattern
 * - Look at frequently-used action combinations from the user's history
 * - Consider the current screen context (captured template)
 * - Query an ML model or rule engine for suggestions
 *
 * Current implementation: Rule-based heuristics that suggest common patterns.
 */
class BuilderAiAssistant {

    /**
     * Suggest next actions based on the current macro context.
     *
     * @param currentActions The list of actions already in the macro
     * @param availableTemplates Templates the user has captured
     * @return List of suggested actions, ranked by relevance
     */
    fun suggestNextActions(
        currentActions: List<MacroAction>,
        availableTemplates: List<Template> = emptyList()
    ): List<AiSuggestion> {
        val suggestions = mutableListOf<AiSuggestion>()
        val lastAction = currentActions.lastOrNull()

        // Rule 1: After a tap action, suggest adding a wait
        if (lastAction.isTapAction()) {
            suggestions.add(
                AiSuggestion(
                    type = SuggestionType.ADD_ACTION,
                    title = "Add a Wait",
                    description = "Wait for the screen to update after tapping",
                    confidence = 0.9f,
                    suggestedAction = MacroAction.Wait(durationMs = 1000L)
                )
            )
        }

        // Rule 2: After a wait, suggest another tap or a condition check
        if (lastAction is MacroAction.Wait) {
            suggestions.add(
                AiSuggestion(
                    type = SuggestionType.ADD_ACTION,
                    title = "Add a Tap",
                    description = "Tap on the next target element",
                    confidence = 0.7f,
                    suggestedAction = MacroAction.TapCoordinate(x = 0, y = 0)
                )
            )
        }

        // Rule 3: If no actions yet, suggest starting with a tap or template
        if (currentActions.isEmpty()) {
            suggestions.add(
                AiSuggestion(
                    type = SuggestionType.ADD_ACTION,
                    title = "Start with a Tap",
                    description = "Most macros begin by tapping a target on screen",
                    confidence = 0.8f
                )
            )

            if (availableTemplates.isNotEmpty()) {
                suggestions.add(
                    AiSuggestion(
                        type = SuggestionType.USE_TEMPLATE,
                        title = "Use a Template",
                        description = "Add visual detection with one of your ${availableTemplates.size} templates",
                        confidence = 0.75f
                    )
                )
            }
        }

        // Rule 4: Suggest wrapping in a loop for repetitive patterns
        if (currentActions.size >= 3) {
            val pattern = detectRepetitivePattern(currentActions)
            if (pattern != null) {
                suggestions.add(
                    AiSuggestion(
                        type = SuggestionType.WRAP_IN_LOOP,
                        title = "Wrap in Loop",
                        description = "Detected a repeating pattern — consider looping ${pattern.count} actions",
                        confidence = 0.6f
                    )
                )
            }
        }

        // Rule 5: Suggest adding error handling if no conditions present
        if (currentActions.size >= 5 && currentActions.none { it.conditions.isNotEmpty() }) {
            suggestions.add(
                AiSuggestion(
                    type = SuggestionType.ADD_ERROR_HANDLING,
                    title = "Add Error Handling",
                    description = "Your macro has ${currentActions.size} actions without conditions — consider adding a visibility check",
                    confidence = 0.4f
                )
            )
        }

        return suggestions.sortedByDescending { it.confidence }
    }

    /**
     * Analyze a captured screenshot for potential action targets.
     * This would use ML in production (OCR, object detection).
     */
    fun analyzeScreenForTargets(
        templateName: String
    ): List<AiSuggestion> {
        // Placeholder — in production, this would analyze the screen image
        return listOf(
            AiSuggestion(
                type = SuggestionType.SCREEN_INSIGHT,
                title = "Template '$templateName' detected",
                description = "Consider adding a tap action at the template location",
                confidence = 0.85f
            )
        )
    }

    private fun detectRepetitivePattern(actions: List<MacroAction>): RepeatPattern? {
        if (actions.size < 4) return null

        val types: List<KClass<out MacroAction>> = actions.map { it::class }

        // Check for 2-action or 3-action repeat (e.g., Tap, Wait, Tap, Wait)
        for (patternLength in 2..3) {
            if (types.size >= patternLength * 2) {
                val firstPattern = types.take(patternLength)
                val secondPattern = types.drop(patternLength).take(patternLength)
                if (firstPattern == secondPattern) {
                    return RepeatPattern(patternLength, types.size / patternLength)
                }
            }
        }
        return null
    }

    /** Check if a MacroAction is any form of tap action. */
    private fun MacroAction?.isTapAction(): Boolean = when (this) {
        is MacroAction.TapOnTemplate,
        is MacroAction.TapCoordinate,
        is MacroAction.TapText -> true
        else -> false
    }
}

/**
 * Types of AI suggestions.
 */
enum class SuggestionType {
    ADD_ACTION,
    USE_TEMPLATE,
    WRAP_IN_LOOP,
    ADD_ERROR_HANDLING,
    SCREEN_INSIGHT,
    OPTIMIZE
}

/**
 * An AI-generated suggestion for the builder.
 */
data class AiSuggestion(
    val type: SuggestionType,
    val title: String,
    val description: String,
    val confidence: Float,
    val suggestedAction: MacroAction? = null
)

private data class RepeatPattern(
    val count: Int,
    val repeats: Int
)
