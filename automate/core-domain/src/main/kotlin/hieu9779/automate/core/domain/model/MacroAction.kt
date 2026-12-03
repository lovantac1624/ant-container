package hieu9779.automate.core.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed class MacroAction {
    abstract val delay: Long
    abstract val postDelay: Long
    abstract val conditions: List<MacroCondition>
    abstract val conditionRetryCount: Int
    abstract val conditionRetryInterval: Long

    @Serializable
    @SerialName("tap_on_template")
    data class TapOnTemplate(
        val templateId: String,
        val offsetX: Int = 0,
        val offsetY: Int = 0,
        val timeout: Long = 5000,
        val searchRegion: Region? = null,
        val redetect: Boolean = false, // OFF: use cached coords from condition; ON: always re-detect
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    /**
     * Find template on screen and store coordinates in a COORDINATE variable.
     * If template not found, stores [Coordinate.EMPTY].
     */
    @Serializable
    @SerialName("find_template")
    data class FindTemplate(
        val templateId: String,
        val variableName: String,
        val timeout: Long = 5000,
        val searchRegion: Region? = null,
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    @Serializable
    @SerialName("tap_text")
    data class TapText(
        val text: String,
        val isCaseSensitive: Boolean = false,
        val ignoreDiacritics: Boolean = false,
        val timeout: Long = 5000,
        val searchRegion: Region? = null,
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    /**
     * Find text on screen using OCR and store coordinates in a COORDINATE variable.
     * If text not found, stores [Coordinate.EMPTY].
     */
    @Serializable
    @SerialName("find_text_to_coordinate")
    data class FindTextToCoordinate(
        val text: String,
        val variableName: String,
        val isCaseSensitive: Boolean = false,
        val ignoreDiacritics: Boolean = false,
        val timeout: Long = 5000,
        val searchRegion: Region? = null,
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()
    
    @Serializable
    @SerialName("read_text")
    data class ReadText(
        val variableName: String,
        val searchRegion: Region? = null,
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    @Serializable
    @SerialName("tap_coordinate")
    data class TapCoordinate(
        val x: Int = 0,
        val y: Int = 0,
        val coordinateVariable: String? = null,
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()
    
    @Serializable
    @SerialName("swipe")
    data class Swipe(
        val fromX: Int,
        val fromY: Int,
        val toX: Int,
        val toY: Int,
        val duration: Long = 300,
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()
    
    @Serializable
    @SerialName("wait")
    data class Wait(
        val durationMs: Long,
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()
    
    @Serializable
    @SerialName("go_back")
    data class GoBack(
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    @Serializable
    @SerialName("set_variable")
    data class SetVariable(
        val variableName: String,
        val value: String,
        val operation: VariableOperation = VariableOperation.SET,
        val sourceVariable: String? = null, // Source variable for EXTRACT_X/Y or arithmetic with variable
        val useVariableValue: Boolean = false, // True if value should come from sourceVariable for +,-,*,/
        override val conditions: List<MacroCondition> = emptyList(),
        override val delay: Long = 0,
        override val postDelay: Long = 0,
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    /**
     * Paste the value of [variableName] into the currently focused input field.
     * Writes the value to the system clipboard, then invokes ACTION_PASTE on the
     * focused accessibility node. Assumes a prior action (e.g. TapOnTemplate or
     * TapCoordinate) has already focused the target field.
     */
    @Serializable
    @SerialName("paste_variable")
    data class PasteVariable(
        val variableName: String,
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    @Serializable
    @SerialName("end_macro")
    data class EndMacro(
        override val delay: Long = 0,
        override val postDelay: Long = 0,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    @Serializable
    @SerialName("run_macro")
    data class RunMacro(
        val macroId: String,
        val arguments: Map<String, String> = emptyMap(),
        val conditionalArguments: Map<String, ConditionalArgument> = emptyMap(),
        override val delay: Long = 0,
        override val postDelay: Long = 0,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    @Serializable
    @SerialName("loop_start")
    data class LoopStart(
        val loopId: String,
        val maxLoopCount: Int = 20,
        override val delay: Long = 0,
        override val postDelay: Long = 0,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    @Serializable
    @SerialName("loop_end")
    data class LoopEnd(
        val loopStartId: String,
        override val delay: Long = 0,
        override val postDelay: Long = 0,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    /**
     * Loop through each row of a TABLE variable.
     * Access current row values using ${tableVariable.columnName} syntax in subsequent actions.
     * Loop ends when LoopEnd with matching loopId is reached.
     */
    @Serializable
    @SerialName("loop_table")
    data class LoopTable(
        val loopId: String,
        val tableVariable: String,          // Name of TABLE variable to iterate
        val indexVariable: String? = null,  // Optional: NUMBER variable to store current index (0-based)
        override val delay: Long = 0,
        override val postDelay: Long = 0,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    /**
     * Build a COORDINATE variable from X and Y sources.
     * Each source can be a fixed value or reference to a NUMBER variable.
     */
    @Serializable
    @SerialName("set_coordinate")
    data class SetCoordinate(
        val variableName: String,          // Target COORDINATE variable
        val xValue: String = "0",          // Fixed value or empty if using variable
        val yValue: String = "0",          // Fixed value or empty if using variable
        val xVariable: String? = null,     // Source NUMBER variable for x (if not using fixed)
        val yVariable: String? = null,     // Source NUMBER variable for y (if not using fixed)
        // Arithmetic operations for X
        val xOperation: CoordinateOperation = CoordinateOperation.NONE,
        val xOffsetValue: String = "0",        // Fixed offset value
        val xOffsetVariable: String? = null,   // Variable for offset (if useXOffsetVariable)
        val useXOffsetVariable: Boolean = false,
        // Arithmetic operations for Y
        val yOperation: CoordinateOperation = CoordinateOperation.NONE,
        val yOffsetValue: String = "0",        // Fixed offset value
        val yOffsetVariable: String? = null,   // Variable for offset (if useYOffsetVariable)
        val useYOffsetVariable: Boolean = false,
        override val delay: Long = 0,
        override val postDelay: Long = 0,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    /**
     * Find ALL occurrences of a template on screen and store coordinates in a TABLE variable.
     * Each match becomes a row with columns: x, y, confidence, index.
     * Uses Non-Maximum Suppression (NMS) to avoid duplicate matches.
     * 
     * If no matches found, the TABLE variable will have 0 rows.
     * Combine with LoopTable to iterate through all found positions.
     */
    @Serializable
    @SerialName("find_all_templates")
    data class FindAllTemplates(
        val templateId: String,
        val tableVariable: String,                              // TABLE variable to store results
        val searchRegion: Region? = null,                       // ROI to search within
        val maxResults: Int = 50,                               // Max number of matches to find
        val minDistance: Int = 10,                               // Min pixel distance between matches (NMS)
        val sortOrder: MatchSortOrder = MatchSortOrder.TOP_TO_BOTTOM,
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    /**
     * Clear all rows from a TABLE variable while preserving its schema.
     * Useful for resetting table data between iterations or before re-populating.
     */
    @Serializable
    @SerialName("clear_table")
    data class ClearTable(
        val tableVariable: String,          // Name of TABLE variable to clear
        override val delay: Long = 0,
        override val postDelay: Long = 0,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    /**
     * Perform an HTTP request. Variables are interpolated in [url], header values, and [body]
     * via the `${variableName}` syntax.
     *
     * Failure handling: this action does NOT fail the macro on network errors or non-2xx
     * status. Instead it always writes results to the auto-managed system variables
     * (`__lastHttpOk`, `__lastHttpStatus`, `__lastHttpError`) and optionally to
     * [successFlagVariable]. The macro can then branch via conditions.
     *
     * If [awaitResponse] is false, the request is fired in the background and the action
     * returns immediately — variables are NOT populated in that case.
     */
    @Serializable
    @SerialName("http_request")
    data class HttpRequest(
        val url: String = "",
        val method: HttpMethod = HttpMethod.GET,
        val headers: List<HttpHeader> = emptyList(),
        val bodyType: HttpBodyType = HttpBodyType.NONE,
        val body: String = "",
        val timeoutMs: Long = 10_000L,
        val awaitResponse: Boolean = true,
        /** Hint for future retry logic. UI defaults to true for GET/HEAD, false otherwise. */
        val idempotent: Boolean = false,
        /** Optional user-named BOOLEAN variable that receives `true` on 2xx, `false` otherwise. */
        val successFlagVariable: String? = null,
        val parseRules: List<HttpResponseParseRule> = emptyList(),
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()

    @Serializable
    @SerialName("custom_swipe")
    data class CustomSwipe(
        val waypoints: List<SwipeWaypoint> = emptyList(),
        val duration: Long = 300,
        val templateId: String? = null,
        val coordinateVariable: String? = null,
        val searchRegion: Region? = null,
        val preSwipeEnabled: Boolean = false,
        val approachX: Int? = null,
        val approachY: Int? = null,
        val approachVariable: String? = null,
        val preSwipeDuration: Long = 300,
        override val delay: Long = 100,
        override val postDelay: Long = 500,
        override val conditions: List<MacroCondition> = emptyList(),
        override val conditionRetryCount: Int = 10,
        override val conditionRetryInterval: Long = 500L
    ) : MacroAction()
}

/**
 * Sort order for multi-match template results.
 */
@Serializable
enum class MatchSortOrder {
    TOP_TO_BOTTOM,      // Sort by Y ascending (most common for lists)
    LEFT_TO_RIGHT,      // Sort by X ascending
    CONFIDENCE_DESC,    // Highest confidence first
    TOP_LEFT_GRID       // Sort by Y first, then X (reading order)
}

@Serializable
enum class VariableOperation {
    SET,
    ADD,
    SUBTRACT,
    MULTIPLY,
    DIVIDE,
    EXTRACT_X,   // Extract x from COORDINATE variable to NUMBER variable
    EXTRACT_Y    // Extract y from COORDINATE variable to NUMBER variable
}

@Serializable
enum class CoordinateOperation {
    NONE,        // No operation, just use base value
    ADD,         // Base + offset
    SUBTRACT,    // Base - offset
    MULTIPLY,    // Base * offset
    DIVIDE       // Base / offset
}

/**
 * A single case in a switch statement.
 */
@Serializable
data class SwitchCase(
    val caseValue: String,   // Value to match against switch variable
    val resultValue: String  // Value to use if case matches (can be {varName} for variable reference)
)

/**
 * A single condition for conditional argument mapping.
 * IF sourceVariable [operator] compareValue THEN use resultValue or evaluate switch.
 * 
 * Simple mode: Just use resultValue directly
 * Switch mode: When switchVariable is set, evaluate switchCases against that variable
 */
@Serializable
data class ArgumentCondition(
    val sourceVariable: String,           // Parent variable to check
    val operator: ArgumentOperator,       // Comparison operator
    val compareValue: String,             // Value to compare against
    val resultValue: String = "",         // Value to use if condition matches (simple mode, or switch default)
    // Nested switch support (optional)
    val switchVariable: String? = null,   // Variable to switch on (if set, enables switch mode)
    val switchCases: List<SwitchCase> = emptyList(),  // Cases for switch
    val switchDefault: String? = null     // Default value if no case matches (null = use resultValue)
)

/**
 * Conditional argument with multiple conditions.
 * Conditions are evaluated in order; first match wins.
 * If no condition matches, falls back to target variable's default value.
 */
@Serializable
data class ConditionalArgument(
    val conditions: List<ArgumentCondition> = emptyList()
)
