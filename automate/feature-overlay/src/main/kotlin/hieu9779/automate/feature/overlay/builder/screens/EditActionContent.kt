package hieu9779.automate.feature.overlay.builder.screens

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.TableColumn
import hieu9779.automate.core.domain.model.TableSchema
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.core.domain.model.withConditions
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.model.VariableOperation
import hieu9779.automate.feature.overlay.R
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import hieu9779.automate.feature.overlay.builder.PickTarget
import hieu9779.automate.feature.overlay.builder.components.ConditionListEditor
import hieu9779.automate.feature.overlay.builder.components.GradientActionButton
import hieu9779.automate.feature.overlay.builder.components.SectionCard
import hieu9779.automate.feature.overlay.builder.screens.editaction.*
import hieu9779.automate.feature.overlay.builder.screens.editaction.variable.*
import hieu9779.automate.feature.overlay.canvas.SwipePathCanvas
import hieu9779.automate.feature.overlay.builder.theme.BuilderColors

@Composable
fun EditActionContent(
    action: BuilderActionItem,
    templates: List<Template>,
    variables: List<MacroVariable> = emptyList(),
    onBack: () -> Unit,
    onUpdate: (BuilderActionItem) -> Unit,
    onActionModified: (BuilderActionItem) -> Unit,
    onChangeTemplate: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onPickLocation: (PickTarget) -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onCaptureForSwipePath: ((Bitmap?) -> Unit) -> Unit = { it(null) },
    onPickTemplateForCondition: (List<Int>) -> Unit,
    onPickRegionForCondition: (List<Int>, Region?) -> Unit,
    onAddVariable: ((MacroVariable) -> Unit)? = null,
    defaultPadding: Int = 50,
    targetMacro: Macro? = null,
    onCopyCondition: ((MacroCondition) -> Unit)? = null,
    onPasteCondition: ((List<MacroCondition>) -> List<MacroCondition>)? = null,
    onGetCopiedCondition: (() -> MacroCondition?)? = null
) {
    // Captured bitmap for SwipePathCanvas background
    var swipePathBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val focusManager = LocalFocusManager.current
    val macroAction = action.action
    
    // Performance: Cache template map for O(1) lookups
    val templateMap = remember(templates) {
        templates.associateBy { it.id }
    }
    
    // Common delay state
    var delay by remember(action) { mutableStateOf(action.action.delay.toString()) }
    var postDelay by remember(action) { mutableStateOf(action.action.postDelay.toString()) }
    
    // Condition retry state (action-level)
    var conditionRetryCount by remember(action) { mutableStateOf(action.action.conditionRetryCount.toString()) }
    var conditionRetryInterval by remember(action) { mutableStateOf(action.action.conditionRetryInterval.toString()) }
    
    // Action-specific state
    val editorState = rememberActionEditorState(action)

    val textColor = Color.White.copy(alpha = 0.9f)

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(4.dp)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { focusManager.clearFocus() })
            }
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack, 
                    contentDescription = stringResource(hieu9779.automate.core.ui.R.string.action_back),
                    tint = textColor
                )
            }
            Text(
                stringResource(R.string.edit_action_title), 
                style = MaterialTheme.typography.titleMedium,
                color = textColor
            )
        }
        
        Spacer(modifier = Modifier.height(8.dp))

        // Unified scroll view with SectionCards
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // ⚙ Settings — action-specific editor
            SectionCard(title = "⚙  SETTINGS") {
                ActionSettingsContent(
                    action = action,
                    macroAction = macroAction,
                    editorState = editorState,
                    templates = templates,
                    variables = variables,
                    defaultPadding = defaultPadding,
                    targetMacro = targetMacro,
                    onActionModified = onActionModified,
                    onChangeTemplate = onChangeTemplate,
                    onPickLocation = onPickLocation,
                    onPickRegion = onPickRegion,
                    onFocusChange = onFocusChange,
                    onAddVariable = onAddVariable,
                    onRecordSwipePath = {
                        onCaptureForSwipePath { bitmap ->
                            swipePathBitmap = bitmap
                            editorState.showSwipePathCanvas = true
                        }
                    }
                )
            }
            
            // ⏱ Timing — before/after delay
            SectionCard(title = "⏱  TIMING") {
                DelayFields(
                    delay = delay,
                    postDelay = postDelay,
                    onDelayChange = { delay = it },
                    onPostDelayChange = { postDelay = it },
                    onFocusChange = onFocusChange
                )
            }
            
            // 🔀 Conditions — retry settings + condition list
            SectionCard(
                title = "🔀  CONDITIONS",
                trailing = {
                    val conditionCount = action.action.conditions.size
                    if (conditionCount > 0) {
                        Text(
                            text = "$conditionCount",
                            color = BuilderColors.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            ) {
                ConditionsSectionContent(
                    action = action,
                    templates = templates,
                    variables = variables,
                    defaultPadding = defaultPadding,
                    conditionRetryCount = conditionRetryCount,
                    conditionRetryInterval = conditionRetryInterval,
                    onConditionRetryCountChange = { conditionRetryCount = it },
                    onConditionRetryIntervalChange = { conditionRetryInterval = it },
                    onActionModified = onActionModified,
                    onPickTemplateForCondition = onPickTemplateForCondition,
                    onPickRegionForCondition = onPickRegionForCondition,
                    onFocusChange = onFocusChange,
                    onCopyCondition = onCopyCondition,
                    onPasteCondition = onPasteCondition,
                    onGetCopiedCondition = onGetCopiedCondition
                )
            }
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        // Track if we should save after focus is cleared
        var pendingSave by remember { mutableStateOf(false) }
        
        // Handle save after focus cleared and state synced
        LaunchedEffect(pendingSave, action) {
            if (pendingSave) {
                pendingSave = false
                val delayMs = delay.toLongOrNull() ?: 100L
                val postDelayMs = postDelay.toLongOrNull() ?: 500L
                val retryCount = conditionRetryCount.toIntOrNull() ?: 10
                val retryInterval = conditionRetryInterval.toLongOrNull() ?: 500L
                val updatedAction = buildUpdatedAction(action.action, editorState, delayMs, postDelayMs, retryCount, retryInterval)
                onUpdate(action.copy(action = updatedAction))
            }
        }
        
        // Update Button with gradient
        GradientActionButton(
            text = stringResource(R.string.edit_action_update),
            onClick = {
                // Clear focus first to trigger onFocusChanged and sync any pending input values
                focusManager.clearFocus()
                // Set pending save - will execute after recomposition with synced state
                pendingSave = true
            },
            icon = Icons.Default.Check,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        )
    } // end Column

    // Canvas overlay for custom swipe path drawing (shown above all content)
    if (editorState.showSwipePathCanvas) {
        SwipePathCanvas(
            screenshotBitmap = swipePathBitmap,
            existingWaypoints = editorState.customSwipeWaypoints,
            onConfirm = { waypoints ->
                editorState.customSwipeWaypoints = waypoints
                editorState.showSwipePathCanvas = false
                swipePathBitmap = null
            },
            onDismiss = {
                editorState.showSwipePathCanvas = false
                swipePathBitmap = null
            }
        )
    }
    } // end Box
}

/**
 * Action-specific settings content — renders the appropriate editor for each action type.
 */
@Composable
private fun ActionSettingsContent(
    action: BuilderActionItem,
    macroAction: MacroAction,
    editorState: ActionEditorState,
    templates: List<Template>,
    variables: List<MacroVariable>,
    defaultPadding: Int,
    targetMacro: Macro?,
    onActionModified: (BuilderActionItem) -> Unit,
    onChangeTemplate: () -> Unit,
    onPickLocation: (PickTarget) -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onAddVariable: ((MacroVariable) -> Unit)? = null,
    onRecordSwipePath: (() -> Unit)? = null
) {
    // Action-specific editor
    when (macroAction) {
        is MacroAction.Wait -> {
            WaitActionEditor(
                duration = editorState.waitDuration,
                onDurationChange = { editorState.waitDuration = it },
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.TapCoordinate -> {
            TapCoordinateEditor(
                tapX = editorState.tapX,
                tapY = editorState.tapY,
                coordinateVariable = macroAction.coordinateVariable,
                variables = variables,
                onTapXChange = { editorState.tapX = it },
                onTapYChange = { editorState.tapY = it },
                onCoordinateVariableChange = { variable ->
                    onActionModified(action.copy(action = macroAction.copy(coordinateVariable = variable)))
                },
                onPickLocation = onPickLocation,
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.TapText -> {
            TapTextEditor(
                text = editorState.textToFind,
                isCaseSensitive = editorState.isCaseSensitive,
                ignoreDiacritics = editorState.ignoreDiacritics,
                searchRegion = editorState.searchRegion,
                variables = variables,
                onTextChange = { editorState.textToFind = it },
                onCaseSensitiveChange = { editorState.isCaseSensitive = it },
                onIgnoreDiacriticsChange = { editorState.ignoreDiacritics = it },
                onSearchRegionChange = { region ->
                    editorState.searchRegion = region
                    onActionModified(action.copy(action = macroAction.copy(searchRegion = region)))
                },
                onPickRegion = onPickRegion,
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.Swipe -> {
            SwipeActionEditor(
                fromX = editorState.swipeFromX,
                fromY = editorState.swipeFromY,
                toX = editorState.swipeToX,
                toY = editorState.swipeToY,
                duration = editorState.swipeDuration,
                onFromXChange = { editorState.swipeFromX = it },
                onFromYChange = { editorState.swipeFromY = it },
                onToXChange = { editorState.swipeToX = it },
                onToYChange = { editorState.swipeToY = it },
                onDurationChange = { editorState.swipeDuration = it },
                onPickLocation = onPickLocation,
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.TapOnTemplate -> {
            TemplateActionEditor(
                templateId = macroAction.templateId,
                templates = templates,
                searchRegion = editorState.searchRegion,
                defaultPadding = defaultPadding,
                redetect = editorState.redetect,
                onRedetectChange = { newValue ->
                    editorState.redetect = newValue
                    onActionModified(action.copy(action = macroAction.copy(redetect = newValue)))
                },
                onSearchRegionChange = { region ->
                    editorState.searchRegion = region
                    onActionModified(action.copy(action = macroAction.copy(searchRegion = region)))
                },
                onChangeTemplate = onChangeTemplate,
                onPickRegion = onPickRegion,
                onSyncToCondition = if (editorState.searchRegion != null) {
                    {
                        // Sync action's searchRegion to all TemplateVisible conditions with same templateId
                        val updatedConditions = macroAction.conditions.map { condition ->
                            if (condition is MacroCondition.TemplateVisible && 
                                condition.templateId == macroAction.templateId) {
                                condition.copy(searchRegion = editorState.searchRegion)
                            } else {
                                condition
                            }
                        }
                        val updatedAction = macroAction.copy(conditions = updatedConditions)
                        onActionModified(action.copy(action = updatedAction))
                    }
                } else null
            )
        }
        
        is MacroAction.FindTemplate -> {
            FindTemplateEditor(
                templateId = macroAction.templateId,
                variableName = editorState.variableName,
                templates = templates,
                variables = variables,
                searchRegion = editorState.searchRegion,
                defaultPadding = defaultPadding,
                onVariableNameChange = { name ->
                    editorState.variableName = name
                    onActionModified(action.copy(action = macroAction.copy(variableName = name)))
                },
                onSearchRegionChange = { region ->
                    editorState.searchRegion = region
                    onActionModified(action.copy(action = macroAction.copy(searchRegion = region)))
                },
                onChangeTemplate = onChangeTemplate,
                onPickRegion = onPickRegion,
                onSyncToCondition = if (editorState.searchRegion != null) {
                    {
                        // Sync action's searchRegion to all TemplateVisible conditions with same templateId
                        val updatedConditions = macroAction.conditions.map { condition ->
                            if (condition is MacroCondition.TemplateVisible && 
                                condition.templateId == macroAction.templateId) {
                                condition.copy(searchRegion = editorState.searchRegion)
                            } else {
                                condition
                            }
                        }
                        val updatedAction = macroAction.copy(conditions = updatedConditions)
                        onActionModified(action.copy(action = updatedAction))
                    }
                } else null
            )
        }
        
        is MacroAction.FindAllTemplates -> {
            FindAllTemplatesEditor(
                templateId = macroAction.templateId,
                tableVariable = editorState.tableVariable,
                templates = templates,
                variables = variables,
                searchRegion = editorState.searchRegion,
                defaultPadding = defaultPadding,
                maxResults = editorState.maxResults,
                minDistance = editorState.minDistance,
                sortOrder = editorState.sortOrder,
                onTableVariableChange = { variable ->
                    editorState.tableVariable = variable
                    onActionModified(action.copy(action = macroAction.copy(tableVariable = variable)))
                },
                onMaxResultsChange = { value ->
                    editorState.maxResults = value
                    onActionModified(action.copy(action = macroAction.copy(maxResults = value.toIntOrNull() ?: 50)))
                },
                onMinDistanceChange = { value ->
                    editorState.minDistance = value
                    onActionModified(action.copy(action = macroAction.copy(minDistance = value.toIntOrNull() ?: 10)))
                },
                onSortOrderChange = { order ->
                    editorState.sortOrder = order
                    onActionModified(action.copy(action = macroAction.copy(sortOrder = order)))
                },
                onSearchRegionChange = { region ->
                    editorState.searchRegion = region
                    onActionModified(action.copy(action = macroAction.copy(searchRegion = region)))
                },
                onChangeTemplate = onChangeTemplate,
                onPickRegion = onPickRegion,
                onQuickCreateTable = if (onAddVariable != null) { { name ->
                    val addVar = onAddVariable
                    val schema = TableSchema(
                        columns = listOf(
                            TableColumn(id = "x", name = "x"),
                            TableColumn(id = "y", name = "y"),
                            TableColumn(id = "confidence", name = "confidence"),
                            TableColumn(id = "index", name = "index")
                        )
                    )
                    val newVar = MacroVariable(
                        name = name,
                        type = VariableType.TABLE,
                        initialValue = "",
                        tableSchema = schema
                    )
                    addVar(newVar)
                    editorState.tableVariable = name
                    onActionModified(action.copy(action = macroAction.copy(tableVariable = name)))
                } } else null,
                onSyncToCondition = if (editorState.searchRegion != null) {
                    {
                        val updatedConditions = macroAction.conditions.map { condition ->
                            if (condition is MacroCondition.TemplateVisible && 
                                condition.templateId == macroAction.templateId) {
                                condition.copy(searchRegion = editorState.searchRegion)
                            } else {
                                condition
                            }
                        }
                        val updatedAction = macroAction.copy(conditions = updatedConditions)
                        onActionModified(action.copy(action = updatedAction))
                    }
                } else null,
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.ClearTable -> {
            ClearTableEditor(
                tableVariable = editorState.tableVariable,
                variables = variables,
                onTableVariableChange = { variable ->
                    editorState.tableVariable = variable
                    onActionModified(action.copy(action = macroAction.copy(tableVariable = variable)))
                },
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.FindTextToCoordinate -> {
            FindTextToCoordEditor(
                text = editorState.textToFind,
                variableName = editorState.variableName,
                isCaseSensitive = editorState.isCaseSensitive,
                ignoreDiacritics = editorState.ignoreDiacritics,
                timeout = editorState.timeout,
                searchRegion = editorState.searchRegion,
                variables = variables,
                onTextChange = { editorState.textToFind = it },
                onVariableNameChange = { name ->
                    editorState.variableName = name
                    onActionModified(action.copy(action = macroAction.copy(variableName = name)))
                },
                onCaseSensitiveChange = { editorState.isCaseSensitive = it },
                onIgnoreDiacriticsChange = { editorState.ignoreDiacritics = it },
                onTimeoutChange = { time ->
                    editorState.timeout = time
                    onActionModified(action.copy(action = macroAction.copy(timeout = time)))
                },
                onSearchRegionChange = { region ->
                    editorState.searchRegion = region
                    onActionModified(action.copy(action = macroAction.copy(searchRegion = region)))
                },
                onPickRegion = onPickRegion,
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.SetVariable -> {
            SetVariableEditor(
                variableName = editorState.variableName,
                operation = editorState.variableOperation,
                value = editorState.variableValue,
                sourceVariable = editorState.sourceVariable,
                useVariableValue = editorState.useVariableValue,
                variables = variables,
                onVariableNameChange = { name ->
                    editorState.variableName = name
                    onActionModified(action.copy(action = macroAction.copy(variableName = name)))
                },
                onOperationChange = { op ->
                    editorState.variableOperation = op
                    val newValue = if ((op == VariableOperation.ADD || op == VariableOperation.SUBTRACT ||
                                        op == VariableOperation.MULTIPLY || op == VariableOperation.DIVIDE) && 
                                       editorState.variableValue.isEmpty()) "1" else editorState.variableValue
                    editorState.variableValue = newValue
                    // Reset useVariableValue when changing operation
                    if (op == VariableOperation.SET || op == VariableOperation.EXTRACT_X || op == VariableOperation.EXTRACT_Y) {
                        editorState.useVariableValue = false
                    }
                    onActionModified(action.copy(action = macroAction.copy(
                        operation = op, 
                        value = newValue,
                        useVariableValue = editorState.useVariableValue
                    )))
                },
                onValueChange = { value ->
                    editorState.variableValue = value
                    onActionModified(action.copy(action = macroAction.copy(value = value)))
                },
                onSourceVariableChange = { source ->
                    editorState.sourceVariable = source
                    onActionModified(action.copy(action = macroAction.copy(sourceVariable = source)))
                },
                onUseVariableValueChange = { useVar ->
                    editorState.useVariableValue = useVar
                    onActionModified(action.copy(action = macroAction.copy(useVariableValue = useVar)))
                },
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.ReadText -> {
            ReadTextEditor(
                variableName = editorState.variableName,
                searchRegion = editorState.searchRegion,
                variables = variables,
                onVariableNameChange = { name ->
                    editorState.variableName = name
                    onActionModified(action.copy(action = macroAction.copy(variableName = name)))
                },
                onSearchRegionChange = { region ->
                    editorState.searchRegion = region
                    onActionModified(action.copy(action = macroAction.copy(searchRegion = region)))
                },
                onPickRegion = onPickRegion,
                onFocusChange = onFocusChange
            )
        }

        is MacroAction.PasteVariable -> {
            PasteVariableEditor(
                variableName = editorState.variableName,
                variables = variables,
                onVariableNameChange = { name ->
                    editorState.variableName = name
                    onActionModified(action.copy(action = macroAction.copy(variableName = name)))
                }
            )
        }

        is MacroAction.LoopStart -> {
            LoopStartEditor(
                loopId = macroAction.loopId,
                maxLoopCount = editorState.maxLoopCount,
                onMaxLoopCountChange = { count ->
                    editorState.maxLoopCount = count
                    onActionModified(action.copy(action = macroAction.copy(maxLoopCount = count.toIntOrNull() ?: 20)))
                },
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.LoopEnd -> {
            LoopEndEditor(
                loopStartId = editorState.loopStartId,
                onLoopStartIdChange = { id ->
                    editorState.loopStartId = id
                    onActionModified(action.copy(action = macroAction.copy(loopStartId = id)))
                },
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.LoopTable -> {
            LoopTableEditor(
                loopId = macroAction.loopId,
                tableVariable = editorState.tableVariable,
                indexVariable = editorState.indexVariable,
                variables = variables,
                onTableVariableChange = { variable ->
                    editorState.tableVariable = variable
                    onActionModified(action.copy(action = macroAction.copy(tableVariable = variable)))
                },
                onIndexVariableChange = { variable ->
                    editorState.indexVariable = variable
                    onActionModified(action.copy(action = macroAction.copy(indexVariable = variable)))
                },
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.EndMacro -> {
            EndMacroEditor()
        }
        
        is MacroAction.GoBack -> {
            GoBackEditor()
        }

        is MacroAction.LongPress -> {
            LongPressEditor(
                x = editorState.pressX,
                y = editorState.pressY,
                durationMs = editorState.longPressDurationMs,
                coordinateVariable = editorState.pressCoordinateVariable,
                variables = variables,
                onXChange = { editorState.pressX = it },
                onYChange = { editorState.pressY = it },
                onDurationChange = { editorState.longPressDurationMs = it },
                onCoordinateVariableChange = { variable ->
                    editorState.pressCoordinateVariable = variable
                    onActionModified(action.copy(action = macroAction.copy(coordinateVariable = variable)))
                },
                onPickLocation = onPickLocation,
                onFocusChange = onFocusChange
            )
        }

        is MacroAction.DoubleTap -> {
            DoubleTapEditor(
                x = editorState.pressX,
                y = editorState.pressY,
                intervalMs = editorState.doubleTapIntervalMs,
                coordinateVariable = editorState.pressCoordinateVariable,
                variables = variables,
                onXChange = { editorState.pressX = it },
                onYChange = { editorState.pressY = it },
                onIntervalChange = { editorState.doubleTapIntervalMs = it },
                onCoordinateVariableChange = { variable ->
                    editorState.pressCoordinateVariable = variable
                    onActionModified(action.copy(action = macroAction.copy(coordinateVariable = variable)))
                },
                onPickLocation = onPickLocation,
                onFocusChange = onFocusChange
            )
        }

        is MacroAction.TypeText -> {
            TypeTextEditor(
                text = editorState.typeText,
                onTextChange = { editorState.typeText = it },
                onFocusChange = onFocusChange
            )
        }

        is MacroAction.PressKeyAction -> {
            PressKeyEditor(
                key = editorState.pressKey,
                onKeyChange = { key ->
                    editorState.pressKey = key
                    onActionModified(action.copy(action = macroAction.copy(key = key)))
                }
            )
        }

        is MacroAction.LaunchApp -> {
            LaunchAppEditor(
                packageName = editorState.launchPackageName,
                waitTimeoutMs = editorState.launchWaitTimeoutMs,
                onPackageNameChange = { editorState.launchPackageName = it },
                onWaitTimeoutChange = { editorState.launchWaitTimeoutMs = it },
                onFocusChange = onFocusChange
            )
        }

        is MacroAction.FindColor -> {
            FindColorEditor(
                colorHex = editorState.findColorHex,
                tolerance = editorState.findColorTolerance,
                variableName = editorState.findColorVariableName,
                variables = variables,
                searchRegion = editorState.findColorSearchRegion,
                onColorHexChange = { editorState.findColorHex = it },
                onToleranceChange = { editorState.findColorTolerance = it },
                onVariableNameChange = { name ->
                    editorState.findColorVariableName = name
                    onActionModified(action.copy(action = macroAction.copy(variableName = name)))
                },
                onSearchRegionChange = { region ->
                    editorState.findColorSearchRegion = region
                    onActionModified(action.copy(action = macroAction.copy(searchRegion = region)))
                },
                onPickRegion = onPickRegion,
                onFocusChange = onFocusChange
            )
        }

        is MacroAction.Label -> {
            LabelEditor(
                name = editorState.labelName,
                label = "Label Name",
                onNameChange = { editorState.labelName = it },
                onFocusChange = onFocusChange
            )
        }

        is MacroAction.GoTo -> {
            LabelEditor(
                name = editorState.labelName,
                label = "Go To Label",
                onNameChange = { editorState.labelName = it },
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.RunMacro -> {
            RunMacroEditor(
                macroId = macroAction.macroId,
                targetMacro = targetMacro,
                arguments = macroAction.arguments,
                conditionalArguments = macroAction.conditionalArguments,
                parentVariables = variables,
                onArgumentChange = { name, value ->
                    val newArgs = macroAction.arguments.toMutableMap()
                    if (value.isEmpty()) {
                        newArgs.remove(name)
                    } else {
                        newArgs[name] = value
                    }
                    onActionModified(action.copy(action = macroAction.copy(arguments = newArgs)))
                },
                onConditionalArgumentChange = { name, condArg ->
                    val newCondArgs = macroAction.conditionalArguments.toMutableMap()
                    if (condArg == null || condArg.conditions.isEmpty()) {
                        newCondArgs.remove(name)
                    } else {
                        newCondArgs[name] = condArg
                    }
                    onActionModified(action.copy(action = macroAction.copy(conditionalArguments = newCondArgs)))
                },
                onFocusChange = onFocusChange
            )
        }
        
        is MacroAction.SetCoordinate -> {
            SetCoordinateEditor(
                variableName = editorState.variableName,
                xValue = editorState.coordXValue,
                yValue = editorState.coordYValue,
                xVariable = editorState.coordXVariable,
                yVariable = editorState.coordYVariable,
                // X arithmetic
                xOperation = editorState.coordXOperation,
                xOffsetValue = editorState.coordXOffsetValue,
                xOffsetVariable = editorState.coordXOffsetVariable,
                useXOffsetVariable = editorState.useXOffsetVariable,
                // Y arithmetic
                yOperation = editorState.coordYOperation,
                yOffsetValue = editorState.coordYOffsetValue,
                yOffsetVariable = editorState.coordYOffsetVariable,
                useYOffsetVariable = editorState.useYOffsetVariable,
                variables = variables,
                onVariableNameChange = { name ->
                    editorState.variableName = name
                    onActionModified(action.copy(action = macroAction.copy(variableName = name)))
                },
                onXValueChange = { value ->
                    editorState.coordXValue = value
                    onActionModified(action.copy(action = macroAction.copy(xValue = value)))
                },
                onYValueChange = { value ->
                    editorState.coordYValue = value
                    onActionModified(action.copy(action = macroAction.copy(yValue = value)))
                },
                onXVariableChange = { variable ->
                    editorState.coordXVariable = variable
                    onActionModified(action.copy(action = macroAction.copy(xVariable = variable)))
                },
                onYVariableChange = { variable ->
                    editorState.coordYVariable = variable
                    onActionModified(action.copy(action = macroAction.copy(yVariable = variable)))
                },
                // X arithmetic callbacks
                onXOperationChange = { op ->
                    editorState.coordXOperation = op
                    onActionModified(action.copy(action = macroAction.copy(xOperation = op)))
                },
                onXOffsetValueChange = { value ->
                    editorState.coordXOffsetValue = value
                    onActionModified(action.copy(action = macroAction.copy(xOffsetValue = value)))
                },
                onXOffsetVariableChange = { variable ->
                    editorState.coordXOffsetVariable = variable
                    onActionModified(action.copy(action = macroAction.copy(xOffsetVariable = variable)))
                },
                onUseXOffsetVariableChange = { use ->
                    editorState.useXOffsetVariable = use
                    onActionModified(action.copy(action = macroAction.copy(useXOffsetVariable = use)))
                },
                // Y arithmetic callbacks
                onYOperationChange = { op ->
                    editorState.coordYOperation = op
                    onActionModified(action.copy(action = macroAction.copy(yOperation = op)))
                },
                onYOffsetValueChange = { value ->
                    editorState.coordYOffsetValue = value
                    onActionModified(action.copy(action = macroAction.copy(yOffsetValue = value)))
                },
                onYOffsetVariableChange = { variable ->
                    editorState.coordYOffsetVariable = variable
                    onActionModified(action.copy(action = macroAction.copy(yOffsetVariable = variable)))
                },
                onUseYOffsetVariableChange = { use ->
                    editorState.useYOffsetVariable = use
                    onActionModified(action.copy(action = macroAction.copy(useYOffsetVariable = use)))
                },
                onFocusChange = onFocusChange
            )
        }

        is MacroAction.CustomSwipe -> {
            // Sync editorState when the action model changes externally (e.g. template picker returns)
            LaunchedEffect(macroAction.templateId) {
                if (editorState.customSwipeTemplateId != macroAction.templateId) {
                    editorState.customSwipeTemplateId = macroAction.templateId
                }
            }
            LaunchedEffect(macroAction.coordinateVariable) {
                if (editorState.customSwipeCoordVariable != macroAction.coordinateVariable) {
                    editorState.customSwipeCoordVariable = macroAction.coordinateVariable
                }
            }
            LaunchedEffect(macroAction.searchRegion) {
                if (editorState.customSwipeSearchRegion != macroAction.searchRegion && macroAction.searchRegion != null) {
                    editorState.customSwipeSearchRegion = macroAction.searchRegion
                }
            }
            LaunchedEffect(macroAction.approachX, macroAction.approachY) {
                if (editorState.customSwipeApproachX != macroAction.approachX) {
                    editorState.customSwipeApproachX = macroAction.approachX
                }
                if (editorState.customSwipeApproachY != macroAction.approachY) {
                    editorState.customSwipeApproachY = macroAction.approachY
                }
            }
            LaunchedEffect(macroAction.preSwipeEnabled) {
                if (editorState.customSwipePreSwipeEnabled != macroAction.preSwipeEnabled) {
                    editorState.customSwipePreSwipeEnabled = macroAction.preSwipeEnabled
                }
            }
            CustomSwipeActionEditor(
                editorState = editorState,
                templates = templates,
                variables = variables,
                onFocusChange = onFocusChange,
                onChangeTemplate = onChangeTemplate,
                onPickRegion = onPickRegion,
                onRecordPath = onRecordSwipePath,
                onSearchRegionChange = { region ->
                    onActionModified(action.copy(action = macroAction.copy(searchRegion = region)))
                },
                onSyncToCondition = if (editorState.customSwipeSearchRegion != null && editorState.customSwipeTemplateId != null) {
                    {
                        val updatedConditions = macroAction.conditions.map { condition ->
                            if (condition is MacroCondition.TemplateVisible &&
                                condition.templateId == macroAction.templateId) {
                                condition.copy(searchRegion = editorState.customSwipeSearchRegion)
                            } else {
                                condition
                            }
                        }
                        val updatedAction = macroAction.copy(conditions = updatedConditions)
                        onActionModified(action.copy(action = updatedAction))
                    }
                } else null,
                onPickApproachPoint = { onPickLocation(PickTarget.CUSTOM_SWIPE_APPROACH) },
                onPreSwipeEnabledChange = { enabled ->
                    onActionModified(action.copy(action = macroAction.copy(preSwipeEnabled = enabled)))
                },
                onCoordVariableChange = { variable ->
                    onActionModified(action.copy(action = macroAction.copy(coordinateVariable = variable)))
                }
            )
        }

        is MacroAction.HttpRequest -> {
            HttpRequestActionEditor(
                state = editorState,
                variables = variables,
                onFocusChange = onFocusChange
            )
        }
    }
}

/**
 * Conditions section content — retry settings + condition list editor.
 */
@Composable
private fun ConditionsSectionContent(
    action: BuilderActionItem,
    templates: List<Template>,
    variables: List<MacroVariable>,
    defaultPadding: Int,
    conditionRetryCount: String,
    conditionRetryInterval: String,
    onConditionRetryCountChange: (String) -> Unit,
    onConditionRetryIntervalChange: (String) -> Unit,
    onActionModified: (BuilderActionItem) -> Unit,
    onPickTemplateForCondition: (List<Int>) -> Unit,
    onPickRegionForCondition: (List<Int>, Region?) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onCopyCondition: ((MacroCondition) -> Unit)? = null,
    onPasteCondition: ((List<MacroCondition>) -> List<MacroCondition>)? = null,
    onGetCopiedCondition: (() -> MacroCondition?)? = null
) {
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    val sectionBackground = Color(0xFF252540)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Retry Settings Header
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = sectionBackground,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Retry icon
                Icon(
                    imageVector = Icons.Default.Replay,
                    contentDescription = null,
                    tint = Color(0xFF8B5CF6),
                    modifier = Modifier.size(20.dp)
                )
                
                // Retry Count
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.condition_retry_count),
                        style = MaterialTheme.typography.labelSmall,
                        color = subtitleColor
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(
                            value = conditionRetryCount,
                            onValueChange = { if (it.all { c -> c.isDigit() }) onConditionRetryCountChange(it) },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = textColor,
                                fontWeight = FontWeight.Medium
                            ),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .width(50.dp)
                                .background(
                                    Color.White.copy(alpha = 0.08f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .onFocusChanged { onFocusChange(it.isFocused) },
                            cursorBrush = SolidColor(Color(0xFF8B5CF6))
                        )
                    }
                }
                
                // Divider
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(32.dp)
                        .background(Color.White.copy(alpha = 0.1f))
                )
                
                // Retry Interval
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.condition_retry_interval),
                        style = MaterialTheme.typography.labelSmall,
                        color = subtitleColor
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(
                            value = conditionRetryInterval,
                            onValueChange = { if (it.all { c -> c.isDigit() }) onConditionRetryIntervalChange(it) },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = textColor,
                                fontWeight = FontWeight.Medium
                            ),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .width(60.dp)
                                .background(
                                    Color.White.copy(alpha = 0.08f),
                                    RoundedCornerShape(6.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .onFocusChanged { onFocusChange(it.isFocused) },
                            cursorBrush = SolidColor(Color(0xFF8B5CF6))
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("ms", style = MaterialTheme.typography.labelSmall, color = subtitleColor)
                    }
                }
            }
        }

        // Condition List Editor
        ConditionListEditor(
            conditions = action.action.conditions,
            templates = templates,
            variables = variables,
            defaultPadding = defaultPadding,
            onConditionsChanged = { newConditions ->
                Log.d("ConditionDebug", "ConditionsTabContent onConditionsChanged: ${newConditions.size} conditions")
                val updatedAction = action.action.withConditions(newConditions)
                Log.d("ConditionDebug", "ConditionsTabContent calling onActionModified")
                onActionModified(action.copy(action = updatedAction))
            },
            onPickTemplate = onPickTemplateForCondition,
            onPickRegion = onPickRegionForCondition,
            onFocusChange = onFocusChange,
            onCopyCondition = onCopyCondition,
            onPasteCondition = if (onPasteCondition != null) {
                { onPasteCondition(action.action.conditions) }
            } else null,
            onGetCopiedCondition = onGetCopiedCondition
        )
    }
}

/**
 * Compact inline delay input fields.
 * Displays both before/after delays in a single row to save vertical space.
 */
@Composable
private fun DelayFields(
    delay: String,
    postDelay: String,
    onDelayChange: (String) -> Unit,
    onPostDelayChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    val sectionBackground = Color(0xFF252540)
    
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = sectionBackground,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Timer icon
            Icon(
                imageVector = Icons.Default.Timer,
                contentDescription = null,
                tint = Color(0xFF8B5CF6),
                modifier = Modifier.size(20.dp)
            )
            
            // Before delay
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Before",
                    style = MaterialTheme.typography.labelSmall,
                    color = subtitleColor
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = delay,
                        onValueChange = { if (it.all { c -> c.isDigit() }) onDelayChange(it) },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = textColor,
                            fontWeight = FontWeight.Medium
                        ),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .width(60.dp)
                            .background(
                                Color.White.copy(alpha = 0.08f),
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .onFocusChanged { onFocusChange(it.isFocused) },
                        cursorBrush = SolidColor(Color(0xFF8B5CF6))
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("ms", style = MaterialTheme.typography.labelSmall, color = subtitleColor)
                }
            }
            
            // Divider
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(32.dp)
                    .background(Color.White.copy(alpha = 0.1f))
            )
            
            // After delay
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "After",
                    style = MaterialTheme.typography.labelSmall,
                    color = subtitleColor
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = postDelay,
                        onValueChange = { if (it.all { c -> c.isDigit() }) onPostDelayChange(it) },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = textColor,
                            fontWeight = FontWeight.Medium
                        ),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .width(60.dp)
                            .background(
                                Color.White.copy(alpha = 0.08f),
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .onFocusChanged { onFocusChange(it.isFocused) },
                        cursorBrush = SolidColor(Color(0xFF8B5CF6))
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("ms", style = MaterialTheme.typography.labelSmall, color = subtitleColor)
                }
            }
        }
    }
}
