package hieu9779.automate.core.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface MacroCondition {
    
    @Serializable
    @SerialName("template_visible")
    data class TemplateVisible(
        val templateId: String,
        val searchRegion: Region? = null,
        val threshold: Float? = null,
        val isInverted: Boolean = false,
        val skipOnPass: Boolean = false
    ) : MacroCondition

    @Serializable
    @SerialName("text_visible")
    data class TextVisible(
        val text: String,
        val searchRegion: Region? = null,
        val isCaseSensitive: Boolean = false,
        val ignoreDiacritics: Boolean = false,
        val isInverted: Boolean = false,
        val skipOnPass: Boolean = false
    ) : MacroCondition

    /**
     * True when at least one pixel matching [colorHex] exists on screen
     * (optionally only inside [searchRegion]). A pixel matches when every
     * RGB channel differs by at most [tolerance] (0-255 per channel).
     */
    @Serializable
    @SerialName("color_visible")
    data class ColorVisible(
        val colorHex: String = "#FFFFFF",
        val searchRegion: Region? = null,
        val tolerance: Int = 16,
        val isInverted: Boolean = false,
        val skipOnPass: Boolean = false
    ) : MacroCondition

    @Serializable
    @SerialName("logic_or")
    data class LogicOr(
        val conditions: List<MacroCondition>
    ) : MacroCondition
    
    @Serializable
    @SerialName("logic_and")
    data class LogicAnd(
        val conditions: List<MacroCondition>
    ) : MacroCondition

    @Serializable
    @SerialName("check_variable")
    data class CheckVariable(
        val variableName: String,
        val operator: VariableOperator,
        val targetValue: String,
        val skipOnPass: Boolean = false
    ) : MacroCondition
    
    /**
     * Compare two variables of the same type.
     * Both variables must exist and have the same type for comparison to succeed.
     */
    @Serializable
    @SerialName("compare_variables")
    data class CompareVariables(
        val leftVariable: String,
        val operator: VariableOperator,
        val rightVariable: String,
        val skipOnPass: Boolean = false
    ) : MacroCondition
}

@Serializable
enum class VariableOperator {
    EQUALS,
    NOT_EQUALS,
    GREATER_THAN,
    LESS_THAN,
    GREATER_THAN_OR_EQUALS,
    LESS_THAN_OR_EQUALS
}

/**
 * Extended operator enum for conditional argument mapping.
 * Includes string-specific operators (CONTAINS, STARTS_WITH, ENDS_WITH).
 */
@Serializable
enum class ArgumentOperator {
    // For all types
    EQUALS,
    NOT_EQUALS,
    // For NUMBER only
    GREATER_THAN,
    LESS_THAN,
    GREATER_THAN_OR_EQUALS,
    LESS_THAN_OR_EQUALS,
    // For STRING only
    CONTAINS,
    STARTS_WITH,
    ENDS_WITH;
    
    companion object {
        /**
         * Get operators valid for a specific variable type.
         */
        fun forType(type: VariableType): List<ArgumentOperator> = when (type) {
            VariableType.STRING -> listOf(EQUALS, NOT_EQUALS, CONTAINS, STARTS_WITH, ENDS_WITH)
            VariableType.NUMBER -> listOf(EQUALS, NOT_EQUALS, GREATER_THAN, LESS_THAN, GREATER_THAN_OR_EQUALS, LESS_THAN_OR_EQUALS)
            VariableType.BOOLEAN -> listOf(EQUALS, NOT_EQUALS)
            VariableType.DROPDOWN -> listOf(EQUALS, NOT_EQUALS)
            VariableType.COORDINATE -> listOf(EQUALS, NOT_EQUALS)
            VariableType.TABLE -> listOf(EQUALS, NOT_EQUALS) // TABLE comparisons based on row count
            VariableType.OBJECT -> listOf(EQUALS, NOT_EQUALS) // OBJECT compared as JSON string
        }
        
        /**
         * Get user-friendly display name for an operator.
         */
        fun displayName(operator: ArgumentOperator): String = when (operator) {
            EQUALS -> "="
            NOT_EQUALS -> "≠"
            GREATER_THAN -> ">"
            LESS_THAN -> "<"
            GREATER_THAN_OR_EQUALS -> "≥"
            LESS_THAN_OR_EQUALS -> "≤"
            CONTAINS -> "contains"
            STARTS_WITH -> "starts with"
            ENDS_WITH -> "ends with"
        }
    }
}
