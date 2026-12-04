package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.runtime.*
import hieu9779.automate.core.domain.model.CoordinateOperation
import hieu9779.automate.core.domain.model.HttpBodyType
import hieu9779.automate.core.domain.model.HttpHeader
import hieu9779.automate.core.domain.model.HttpMethod
import hieu9779.automate.core.domain.model.HttpResponseParseRule
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.MatchSortOrder
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.SwipeWaypoint
import hieu9779.automate.core.domain.model.VariableOperation
import hieu9779.automate.feature.overlay.builder.BuilderActionItem

/**
 * State holder for action editor fields.
 * Centralizes all mutable state for editing different action types.
 */
class ActionEditorState(
    initialAction: MacroAction
) {
    // Wait
    var waitDuration by mutableStateOf(
        (initialAction as? MacroAction.Wait)?.durationMs?.toString() ?: "1000"
    )
    
    // TapCoordinate
    var tapX by mutableStateOf(
        (initialAction as? MacroAction.TapCoordinate)?.x?.toString() ?: "0"
    )
    var tapY by mutableStateOf(
        (initialAction as? MacroAction.TapCoordinate)?.y?.toString() ?: "0"
    )
    
    // Swipe
    var swipeFromX by mutableStateOf(
        (initialAction as? MacroAction.Swipe)?.fromX?.toString() ?: "0"
    )
    var swipeFromY by mutableStateOf(
        (initialAction as? MacroAction.Swipe)?.fromY?.toString() ?: "0"
    )
    var swipeToX by mutableStateOf(
        (initialAction as? MacroAction.Swipe)?.toX?.toString() ?: "0"
    )
    var swipeToY by mutableStateOf(
        (initialAction as? MacroAction.Swipe)?.toY?.toString() ?: "0"
    )
    var swipeDuration by mutableStateOf(
        (initialAction as? MacroAction.Swipe)?.duration?.toString() ?: "500"
    )
    
    // Search Region (shared by TapOnTemplate, TapText, ReadText, FindTemplate, FindTextToCoordinate, FindAllTemplates)
    var searchRegion by mutableStateOf(
        (initialAction as? MacroAction.TapOnTemplate)?.searchRegion
            ?: (initialAction as? MacroAction.TapText)?.searchRegion
            ?: (initialAction as? MacroAction.FindTextToCoordinate)?.searchRegion
            ?: (initialAction as? MacroAction.ReadText)?.searchRegion
            ?: (initialAction as? MacroAction.FindTemplate)?.searchRegion
            ?: (initialAction as? MacroAction.FindAllTemplates)?.searchRegion
    )
    
    // TapOnTemplate - redetect toggle
    var redetect by mutableStateOf(
        (initialAction as? MacroAction.TapOnTemplate)?.redetect ?: false
    )
    
    // TapText / FindTextToCoordinate
    var textToFind by mutableStateOf(
        (initialAction as? MacroAction.TapText)?.text
            ?: (initialAction as? MacroAction.FindTextToCoordinate)?.text ?: ""
    )
    var isCaseSensitive by mutableStateOf(
        (initialAction as? MacroAction.TapText)?.isCaseSensitive
            ?: (initialAction as? MacroAction.FindTextToCoordinate)?.isCaseSensitive ?: false
    )
    var ignoreDiacritics by mutableStateOf(
        (initialAction as? MacroAction.TapText)?.ignoreDiacritics
            ?: (initialAction as? MacroAction.FindTextToCoordinate)?.ignoreDiacritics ?: false
    )
    var timeout by mutableStateOf(
        (initialAction as? MacroAction.TapText)?.timeout
            ?: (initialAction as? MacroAction.FindTextToCoordinate)?.timeout ?: 5000L
    )
    
    // SetVariable / ReadText / FindTemplate / FindTextToCoordinate / PasteVariable
    var variableName by mutableStateOf(
        (initialAction as? MacroAction.SetVariable)?.variableName
            ?: (initialAction as? MacroAction.ReadText)?.variableName
            ?: (initialAction as? MacroAction.SetCoordinate)?.variableName
            ?: (initialAction as? MacroAction.FindTemplate)?.variableName
            ?: (initialAction as? MacroAction.FindTextToCoordinate)?.variableName
            ?: (initialAction as? MacroAction.PasteVariable)?.variableName ?: ""
    )
    var variableOperation by mutableStateOf(
        (initialAction as? MacroAction.SetVariable)?.operation ?: VariableOperation.SET
    )
    var variableValue by mutableStateOf(
        (initialAction as? MacroAction.SetVariable)?.value ?: ""
    )
    var sourceVariable by mutableStateOf(
        (initialAction as? MacroAction.SetVariable)?.sourceVariable
    )
    var useVariableValue by mutableStateOf(
        (initialAction as? MacroAction.SetVariable)?.useVariableValue ?: false
    )
    
    // SetCoordinate
    var coordXValue by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.xValue ?: "0"
    )
    var coordYValue by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.yValue ?: "0"
    )
    var coordXVariable by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.xVariable
    )
    var coordYVariable by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.yVariable
    )
    // Arithmetic for X
    var coordXOperation by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.xOperation ?: CoordinateOperation.NONE
    )
    var coordXOffsetValue by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.xOffsetValue ?: "0"
    )
    var coordXOffsetVariable by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.xOffsetVariable
    )
    var useXOffsetVariable by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.useXOffsetVariable ?: false
    )
    // Arithmetic for Y
    var coordYOperation by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.yOperation ?: CoordinateOperation.NONE
    )
    var coordYOffsetValue by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.yOffsetValue ?: "0"
    )
    var coordYOffsetVariable by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.yOffsetVariable
    )
    var useYOffsetVariable by mutableStateOf(
        (initialAction as? MacroAction.SetCoordinate)?.useYOffsetVariable ?: false
    )
    
    // Loop
    var maxLoopCount by mutableStateOf(
        (initialAction as? MacroAction.LoopStart)?.maxLoopCount?.toString() ?: "20"
    )
    var loopStartId by mutableStateOf(
        (initialAction as? MacroAction.LoopEnd)?.loopStartId ?: ""
    )
    
    // LoopTable
    var tableVariable by mutableStateOf(
        (initialAction as? MacroAction.LoopTable)?.tableVariable
            ?: (initialAction as? MacroAction.FindAllTemplates)?.tableVariable
            ?: (initialAction as? MacroAction.ClearTable)?.tableVariable ?: ""
    )
    var indexVariable by mutableStateOf(
        (initialAction as? MacroAction.LoopTable)?.indexVariable ?: ""
    )
    
    // FindAllTemplates
    var maxResults by mutableStateOf(
        (initialAction as? MacroAction.FindAllTemplates)?.maxResults?.toString() ?: "50"
    )
    var minDistance by mutableStateOf(
        (initialAction as? MacroAction.FindAllTemplates)?.minDistance?.toString() ?: "10"
    )
    var sortOrder by mutableStateOf(
        (initialAction as? MacroAction.FindAllTemplates)?.sortOrder ?: MatchSortOrder.TOP_TO_BOTTOM
    )

    // CustomSwipe
    var customSwipeWaypoints by mutableStateOf(
        (initialAction as? MacroAction.CustomSwipe)?.waypoints ?: emptyList<SwipeWaypoint>()
    )
    var customSwipeDuration by mutableStateOf(
        (initialAction as? MacroAction.CustomSwipe)?.duration?.toString() ?: "300"
    )
    var customSwipeTemplateId by mutableStateOf(
        (initialAction as? MacroAction.CustomSwipe)?.templateId
    )
    var customSwipeCoordVariable by mutableStateOf(
        (initialAction as? MacroAction.CustomSwipe)?.coordinateVariable
    )
    var customSwipeSearchRegion by mutableStateOf<Region?>(
        (initialAction as? MacroAction.CustomSwipe)?.searchRegion
    )
    var showSwipePathCanvas by mutableStateOf(false)

    // CustomSwipe — pre-swipe approach point
    var customSwipePreSwipeEnabled by mutableStateOf(
        (initialAction as? MacroAction.CustomSwipe)?.preSwipeEnabled ?: false
    )
    var customSwipeApproachX by mutableStateOf(
        (initialAction as? MacroAction.CustomSwipe)?.approachX
    )
    var customSwipeApproachY by mutableStateOf(
        (initialAction as? MacroAction.CustomSwipe)?.approachY
    )
    var customSwipeApproachVariable by mutableStateOf(
        (initialAction as? MacroAction.CustomSwipe)?.approachVariable
    )
    var customSwipePreSwipeDuration by mutableStateOf(
        (initialAction as? MacroAction.CustomSwipe)?.preSwipeDuration?.toString() ?: "300"
    )

    // HttpRequest
    var httpUrl by mutableStateOf(
        (initialAction as? MacroAction.HttpRequest)?.url ?: ""
    )
    var httpMethod by mutableStateOf(
        (initialAction as? MacroAction.HttpRequest)?.method ?: HttpMethod.GET
    )
    val httpHeaders = mutableStateListOf<HttpHeader>().apply {
        addAll((initialAction as? MacroAction.HttpRequest)?.headers ?: emptyList())
    }
    var httpBodyType by mutableStateOf(
        (initialAction as? MacroAction.HttpRequest)?.bodyType ?: HttpBodyType.NONE
    )
    var httpBody by mutableStateOf(
        (initialAction as? MacroAction.HttpRequest)?.body ?: ""
    )
    var httpTimeoutMs by mutableStateOf(
        (initialAction as? MacroAction.HttpRequest)?.timeoutMs?.toString() ?: "10000"
    )
    var httpAwaitResponse by mutableStateOf(
        (initialAction as? MacroAction.HttpRequest)?.awaitResponse ?: true
    )
    var httpIdempotent by mutableStateOf(
        (initialAction as? MacroAction.HttpRequest)?.idempotent ?: false
    )
    var httpSuccessFlagVariable by mutableStateOf(
        (initialAction as? MacroAction.HttpRequest)?.successFlagVariable ?: ""
    )
    val httpParseRules = mutableStateListOf<HttpResponseParseRule>().apply {
        addAll((initialAction as? MacroAction.HttpRequest)?.parseRules ?: emptyList())
    }

    // LongPress / DoubleTap (shared coordinate fields, own timing fields)
    var pressX by mutableStateOf(
        (initialAction as? MacroAction.LongPress)?.x?.toString()
            ?: (initialAction as? MacroAction.DoubleTap)?.x?.toString() ?: "0"
    )
    var pressY by mutableStateOf(
        (initialAction as? MacroAction.LongPress)?.y?.toString()
            ?: (initialAction as? MacroAction.DoubleTap)?.y?.toString() ?: "0"
    )
    var pressCoordinateVariable by mutableStateOf(
        (initialAction as? MacroAction.LongPress)?.coordinateVariable
            ?: (initialAction as? MacroAction.DoubleTap)?.coordinateVariable
    )
    var longPressDurationMs by mutableStateOf(
        (initialAction as? MacroAction.LongPress)?.durationMs?.toString() ?: "600"
    )
    var doubleTapIntervalMs by mutableStateOf(
        (initialAction as? MacroAction.DoubleTap)?.intervalMs?.toString() ?: "120"
    )

    // TypeText
    var typeText by mutableStateOf(
        (initialAction as? MacroAction.TypeText)?.text ?: ""
    )

    // PressKeyAction
    var pressKey by mutableStateOf(
        (initialAction as? MacroAction.PressKeyAction)?.key
            ?: hieu9779.automate.core.domain.model.PressKey.ENTER
    )

    // LaunchApp
    var launchPackageName by mutableStateOf(
        (initialAction as? MacroAction.LaunchApp)?.packageName ?: ""
    )
    var launchWaitTimeoutMs by mutableStateOf(
        (initialAction as? MacroAction.LaunchApp)?.waitTimeoutMs?.toString() ?: "5000"
    )

    // FindColor
    var findColorHex by mutableStateOf(
        (initialAction as? MacroAction.FindColor)?.colorHex ?: "#FFFFFF"
    )
    var findColorTolerance by mutableStateOf(
        (initialAction as? MacroAction.FindColor)?.tolerance?.toString() ?: "16"
    )
    var findColorVariableName by mutableStateOf(
        (initialAction as? MacroAction.FindColor)?.variableName ?: ""
    )
    var findColorSearchRegion by mutableStateOf(
        (initialAction as? MacroAction.FindColor)?.searchRegion
    )

    // Label / GoTo
    var labelName by mutableStateOf(
        (initialAction as? MacroAction.Label)?.name
            ?: (initialAction as? MacroAction.GoTo)?.label ?: ""
    )
}

@Composable
fun rememberActionEditorState(action: BuilderActionItem): ActionEditorState {
    // Only recreate state when action ID changes, not when action content changes
    // This prevents losing focus when editing fields
    return remember(action.id) { ActionEditorState(action.action) }
}

/**
 * Build updated action from editor state.
 */
fun buildUpdatedAction(
    macroAction: MacroAction,
    state: ActionEditorState,
    delayMs: Long,
    postDelayMs: Long,
    conditionRetryCount: Int = 10,
    conditionRetryInterval: Long = 500L
): MacroAction {
    return when (macroAction) {
        is MacroAction.Wait -> macroAction.copy(
            durationMs = state.waitDuration.toLongOrNull() ?: 1000L,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.TapCoordinate -> macroAction.copy(
            x = state.tapX.toIntOrNull() ?: 0,
            y = state.tapY.toIntOrNull() ?: 0,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.Swipe -> macroAction.copy(
            fromX = state.swipeFromX.toIntOrNull() ?: 0,
            fromY = state.swipeFromY.toIntOrNull() ?: 0,
            toX = state.swipeToX.toIntOrNull() ?: 0,
            toY = state.swipeToY.toIntOrNull() ?: 0,
            duration = state.swipeDuration.toLongOrNull() ?: 500L,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.TapOnTemplate -> macroAction.copy(
            delay = delayMs,
            postDelay = postDelayMs,
            searchRegion = state.searchRegion,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.TapText -> macroAction.copy(
            text = state.textToFind,
            isCaseSensitive = state.isCaseSensitive,
            ignoreDiacritics = state.ignoreDiacritics,
            timeout = state.timeout,
            delay = delayMs,
            postDelay = postDelayMs,
            searchRegion = state.searchRegion,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.ReadText -> macroAction.copy(
            variableName = state.variableName,
            searchRegion = state.searchRegion,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.PasteVariable -> macroAction.copy(
            variableName = state.variableName,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.GoBack -> macroAction.copy(
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.SetVariable -> macroAction.copy(
            variableName = state.variableName,
            operation = state.variableOperation,
            value = state.variableValue,
            sourceVariable = state.sourceVariable,
            useVariableValue = state.useVariableValue,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.EndMacro -> macroAction.copy(
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.LoopStart -> macroAction.copy(
            maxLoopCount = state.maxLoopCount.toIntOrNull() ?: 20,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.LoopEnd -> macroAction.copy(
            loopStartId = state.loopStartId,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.LoopTable -> macroAction.copy(
            tableVariable = state.tableVariable,
            indexVariable = state.indexVariable,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.RunMacro -> macroAction.copy(
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.FindTemplate -> macroAction.copy(
            delay = delayMs,
            postDelay = postDelayMs,
            searchRegion = state.searchRegion,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.FindTextToCoordinate -> macroAction.copy(
            text = state.textToFind,
            variableName = state.variableName,
            isCaseSensitive = state.isCaseSensitive,
            ignoreDiacritics = state.ignoreDiacritics,
            timeout = state.timeout,
            searchRegion = state.searchRegion,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.SetCoordinate -> macroAction.copy(
            variableName = state.variableName,
            xValue = state.coordXValue,
            yValue = state.coordYValue,
            xVariable = state.coordXVariable.takeIf { !it.isNullOrBlank() },
            yVariable = state.coordYVariable.takeIf { !it.isNullOrBlank() },
            // X arithmetic
            xOperation = state.coordXOperation,
            xOffsetValue = state.coordXOffsetValue,
            xOffsetVariable = state.coordXOffsetVariable.takeIf { !it.isNullOrBlank() },
            useXOffsetVariable = state.useXOffsetVariable,
            // Y arithmetic
            yOperation = state.coordYOperation,
            yOffsetValue = state.coordYOffsetValue,
            yOffsetVariable = state.coordYOffsetVariable.takeIf { !it.isNullOrBlank() },
            useYOffsetVariable = state.useYOffsetVariable,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.FindAllTemplates -> macroAction.copy(
            tableVariable = state.tableVariable,
            maxResults = state.maxResults.toIntOrNull() ?: 50,
            minDistance = state.minDistance.toIntOrNull() ?: 10,
            sortOrder = state.sortOrder,
            searchRegion = state.searchRegion,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.ClearTable -> macroAction.copy(
            tableVariable = state.tableVariable,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.CustomSwipe -> macroAction.copy(
            waypoints = state.customSwipeWaypoints,
            duration = (state.customSwipeDuration.toLongOrNull() ?: 300L).coerceAtLeast(50L),
            templateId = state.customSwipeTemplateId,
            coordinateVariable = state.customSwipeCoordVariable,
            searchRegion = state.customSwipeSearchRegion,
            preSwipeEnabled = state.customSwipePreSwipeEnabled,
            approachX = state.customSwipeApproachX,
            approachY = state.customSwipeApproachY,
            approachVariable = state.customSwipeApproachVariable.takeIf { !it.isNullOrBlank() },
            preSwipeDuration = (state.customSwipePreSwipeDuration.toLongOrNull() ?: 300L).coerceAtLeast(50L),
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.LongPress -> macroAction.copy(
            x = state.pressX.toIntOrNull() ?: 0,
            y = state.pressY.toIntOrNull() ?: 0,
            coordinateVariable = state.pressCoordinateVariable,
            durationMs = (state.longPressDurationMs.toLongOrNull() ?: 600L).coerceAtLeast(50L),
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.DoubleTap -> macroAction.copy(
            x = state.pressX.toIntOrNull() ?: 0,
            y = state.pressY.toIntOrNull() ?: 0,
            coordinateVariable = state.pressCoordinateVariable,
            intervalMs = (state.doubleTapIntervalMs.toLongOrNull() ?: 120L).coerceAtLeast(0L),
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.TypeText -> macroAction.copy(
            text = state.typeText,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.PressKeyAction -> macroAction.copy(
            key = state.pressKey,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.LaunchApp -> macroAction.copy(
            packageName = state.launchPackageName,
            waitTimeoutMs = (state.launchWaitTimeoutMs.toLongOrNull() ?: 5000L).coerceAtLeast(0L),
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.FindColor -> macroAction.copy(
            colorHex = state.findColorHex,
            variableName = state.findColorVariableName,
            tolerance = (state.findColorTolerance.toIntOrNull() ?: 16).coerceIn(0, 255),
            searchRegion = state.findColorSearchRegion,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.Label -> macroAction.copy(
            name = state.labelName,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.GoTo -> macroAction.copy(
            label = state.labelName,
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
        is MacroAction.HttpRequest -> macroAction.copy(
            url = state.httpUrl,
            method = state.httpMethod,
            headers = state.httpHeaders.toList(),
            bodyType = state.httpBodyType,
            body = state.httpBody,
            timeoutMs = (state.httpTimeoutMs.toLongOrNull() ?: 10_000L).coerceAtLeast(100L),
            awaitResponse = state.httpAwaitResponse,
            idempotent = state.httpIdempotent,
            successFlagVariable = state.httpSuccessFlagVariable.takeIf { it.isNotBlank() },
            parseRules = state.httpParseRules.toList(),
            delay = delayMs,
            postDelay = postDelayMs,
            conditionRetryCount = conditionRetryCount,
            conditionRetryInterval = conditionRetryInterval
        )
    }
}


