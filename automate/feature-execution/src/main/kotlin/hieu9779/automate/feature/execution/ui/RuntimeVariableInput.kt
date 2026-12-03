package hieu9779.automate.feature.execution.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hieu9779.automate.core.domain.model.VariablePreset
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.core.domain.model.LoopConfiguration

/**
 * Main runtime variable configuration sheet shown before macro execution.
 *
 * Renders as a 90%-width floating card in the system overlay with glass D3 aesthetic:
 * - Gradient header accent strip
 * - Title + subtitle
 * - Preset selector (load / save / delete)
 * - Grouped variables list (scrollable, collapsible groups, type-colored cards)
 * - Run / Cancel action buttons
 */
@Deprecated(
    "Use RuntimeVariablePanel for the redesigned tabbed chip-layout panel.",
    ReplaceWith("RuntimeVariablePanel(variables, variableGroupOrder, loopConfig, cachedValues, cachedLoopValues, expandedGroups, onExpandedGroupsChange, macroName, presets, isLoadingPresets, isSavingPreset, onLoadPreset, onSavePreset, onDeletePreset, onRun, onCancel)")
)
@Composable
fun RuntimeVariableInput(
    variables: List<MacroVariable>,
    variableGroupOrder: List<String> = emptyList(),
    loopConfig: LoopConfiguration = LoopConfiguration.DEFAULT,
    cachedValues: Map<String, String> = emptyMap(),
    cachedLoopValues: Map<String, String> = emptyMap(),
    expandedGroups: Set<String?>? = null,
    onExpandedGroupsChange: (Set<String?>) -> Unit = {},
    // Preset support
    presets: List<VariablePreset> = emptyList(),
    isLoadingPresets: Boolean = false,
    isSavingPreset: Boolean = false,
    onLoadPreset: (VariablePreset) -> Unit = {},
    onSavePreset: (name: String, values: Map<String, String>, tableNextRows: Map<String, Int>) -> Unit = { _, _, _ -> },
    onDeletePreset: (VariablePreset) -> Unit = {},
    onRun: (Map<String, String>, Map<String, Int>, LoopConfiguration) -> Unit,
    onCancel: () -> Unit
) {
    // Track tableNextRow overrides (when user uses Reset/Jump)
    var tableNextRowOverrides by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }

    // State for preset dialogs
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var showDeletePresetDialog by remember { mutableStateOf<VariablePreset?>(null) }
    var presetDropdownExpanded by remember { mutableStateOf(false) }

    // Loop config state — initialize from cached values, fallback to macro's build-time config
    var runtimeLoopCount by remember(loopConfig, cachedLoopValues) {
        val cached = cachedLoopValues["loopCount"]?.toIntOrNull()
        mutableStateOf(cached ?: loopConfig.loopCount)
    }
    var runtimeLoopDelayMs by remember(loopConfig, cachedLoopValues) {
        val cached = cachedLoopValues["loopDelayMs"]?.toLongOrNull()
        mutableStateOf(cached ?: loopConfig.loopDelayMs)
    }
    val isInfiniteLoop = LoopConfiguration.isInfinite(runtimeLoopCount)

    // Initialize with cached values first, fallback to initialValue
    var inputValues by remember(variables, cachedValues) {
        mutableStateOf(
            variables.associate { variable ->
                variable.name to (cachedValues[variable.name] ?: variable.initialValue)
            }
        )
    }

    // Calculate default expanded state (all groups expanded)
    val defaultExpanded = remember(variableGroupOrder) {
        setOf<String?>(null) + variableGroupOrder.toSet()
    }

    var localExpandedGroups by remember { mutableStateOf(defaultExpanded) }

    LaunchedEffect(expandedGroups) {
        if (expandedGroups != null) {
            localExpandedGroups = expandedGroups
        }
    }

    val groups = remember(variables, variableGroupOrder) {
        buildGroupedList(variables, variableGroupOrder)
    }

    // ===== MAIN CARD =====
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth(0.92f)
            .padding(12.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(ExecutionColors.background)
            .border(1.dp, ExecutionColors.border, RoundedCornerShape(20.dp))
    ) {
        val isLandscape = maxHeight < 480.dp

        Column(modifier = Modifier.fillMaxWidth()) {
            // ===== Header gradient accent strip =====
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(ExecutionColors.accentGradient)
            )

            Column(
                modifier = Modifier
                    .padding(horizontal = if (isLandscape) 12.dp else 20.dp)
                    .padding(top = if (isLandscape) 8.dp else 16.dp, bottom = if (isLandscape) 8.dp else 20.dp)
                    .fillMaxWidth()
            ) {
                // ===== Title =====
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = null,
                        tint = ExecutionColors.accent,
                        modifier = Modifier.size(if (isLandscape) 18.dp else 22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Configure Execution",
                            fontSize = if (isLandscape) 15.sp else 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = ExecutionColors.textPrimary
                        )
                        if (!isLandscape) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Set loop and variable options",
                                fontSize = 12.sp,
                                color = ExecutionColors.textTertiary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(if (isLandscape) 6.dp else 16.dp))

                // ===== Divider =====
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(ExecutionColors.divider)
                )

                Spacer(modifier = Modifier.height(if (isLandscape) 6.dp else 12.dp))

                if (isLandscape) {
                    // ── Landscape: side-by-side columns ──
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Left column: Loop config + Preset selector
                        Column(
                            modifier = Modifier
                                .weight(0.42f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LoopConfigSection(
                                loopCount = runtimeLoopCount,
                                loopDelayMs = runtimeLoopDelayMs,
                                isInfinite = isInfiniteLoop,
                                onLoopCountChange = { runtimeLoopCount = it },
                                onLoopDelayChange = { runtimeLoopDelayMs = it },
                                onInfiniteToggle = { enabled ->
                                    runtimeLoopCount = if (enabled) LoopConfiguration.INFINITE_LOOP_COUNT else 1
                                }
                            )

                            PresetSelector(
                                presets = presets,
                                isLoadingPresets = isLoadingPresets,
                                isSavingPreset = isSavingPreset,
                                presetDropdownExpanded = presetDropdownExpanded,
                                onExpandedChange = { presetDropdownExpanded = it },
                                onLoadPreset = { preset ->
                                    onLoadPreset(preset)
                                    inputValues = inputValues.toMutableMap().apply {
                                        preset.values.forEach { (k, v) -> put(k, v) }
                                    }
                                    tableNextRowOverrides = preset.tableNextRows
                                },
                                onSaveClick = { showSavePresetDialog = true },
                                onDeleteClick = { preset ->
                                    presetDropdownExpanded = false
                                    showDeletePresetDialog = preset
                                }
                            )
                        }

                        // Vertical separator
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(ExecutionColors.divider)
                        )

                        // Right column: Variables list (scrollable)
                        Column(
                            modifier = Modifier
                                .weight(0.58f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VariableGroupsList(
                                groups = groups,
                                localExpandedGroups = localExpandedGroups,
                                inputValues = inputValues,
                                onExpandedGroupsChange = { newExpanded ->
                                    localExpandedGroups = newExpanded
                                    onExpandedGroupsChange(newExpanded)
                                },
                                onInputValueChange = { name, value ->
                                    inputValues = inputValues.toMutableMap().apply { put(name, value) }
                                },
                                onTableNextRowChange = { name, nextRow ->
                                    tableNextRowOverrides = tableNextRowOverrides.toMutableMap().apply {
                                        put(name, nextRow)
                                    }
                                }
                            )
                        }
                    }
                } else {
                    // ── Portrait: original single-column layout ──
                    LoopConfigSection(
                        loopCount = runtimeLoopCount,
                        loopDelayMs = runtimeLoopDelayMs,
                        isInfinite = isInfiniteLoop,
                        onLoopCountChange = { runtimeLoopCount = it },
                        onLoopDelayChange = { runtimeLoopDelayMs = it },
                        onInfiniteToggle = { enabled ->
                            runtimeLoopCount = if (enabled) LoopConfiguration.INFINITE_LOOP_COUNT else 1
                        }
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    PresetSelector(
                        presets = presets,
                        isLoadingPresets = isLoadingPresets,
                        isSavingPreset = isSavingPreset,
                        presetDropdownExpanded = presetDropdownExpanded,
                        onExpandedChange = { presetDropdownExpanded = it },
                        onLoadPreset = { preset ->
                            onLoadPreset(preset)
                            inputValues = inputValues.toMutableMap().apply {
                                preset.values.forEach { (k, v) -> put(k, v) }
                            }
                            tableNextRowOverrides = preset.tableNextRows
                        },
                        onSaveClick = { showSavePresetDialog = true },
                        onDeleteClick = { preset ->
                            presetDropdownExpanded = false
                            showDeletePresetDialog = preset
                        }
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Variables list — grouped with expand/collapse
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VariableGroupsList(
                            groups = groups,
                            localExpandedGroups = localExpandedGroups,
                            inputValues = inputValues,
                            onExpandedGroupsChange = { newExpanded ->
                                localExpandedGroups = newExpanded
                                onExpandedGroupsChange(newExpanded)
                            },
                            onInputValueChange = { name, value ->
                                inputValues = inputValues.toMutableMap().apply { put(name, value) }
                            },
                            onTableNextRowChange = { name, nextRow ->
                                tableNextRowOverrides = tableNextRowOverrides.toMutableMap().apply {
                                    put(name, nextRow)
                                }
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(if (isLandscape) 8.dp else 20.dp))

                // ===== Divider =====
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(ExecutionColors.divider)
                )

                Spacer(modifier = Modifier.height(if (isLandscape) 8.dp else 16.dp))

                // ===== Action buttons =====
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlineActionButton(
                        text = "Cancel",
                        onClick = onCancel
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    GradientActionButton(
                        text = "Run Macro",
                        onClick = {
                            val runtimeLoop = LoopConfiguration(
                                loopCount = runtimeLoopCount,
                                loopDelayMs = runtimeLoopDelayMs,
                                stopOnError = loopConfig.stopOnError
                            )
                            onRun(inputValues, tableNextRowOverrides, runtimeLoop)
                        },
                        icon = Icons.Default.PlayArrow
                    )
                }
            }
        }
    }

    // ===== Dialogs =====
    if (showSavePresetDialog) {
        SavePresetDialog(
            existingPresets = presets,
            onDismiss = { showSavePresetDialog = false },
            onSave = { presetName ->
                showSavePresetDialog = false
                val currentTableNextRows = variables
                    .filter { it.type == VariableType.TABLE }
                    .associate { variable ->
                        variable.name to (tableNextRowOverrides[variable.name] ?: variable.tableNextRow)
                    }
                onSavePreset(presetName, inputValues, currentTableNextRows)
            }
        )
    }

    showDeletePresetDialog?.let { preset ->
        DeletePresetDialog(
            presetName = preset.name,
            onDismiss = { showDeletePresetDialog = null },
            onConfirm = {
                showDeletePresetDialog = null
                onDeletePreset(preset)
            }
        )
    }
}

// ============================================================================
// PRESET SELECTOR — Glass row with better styling
// ============================================================================

@Composable
private fun PresetSelector(
    presets: List<VariablePreset>,
    isLoadingPresets: Boolean,
    isSavingPreset: Boolean,
    presetDropdownExpanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onLoadPreset: (VariablePreset) -> Unit,
    onSaveClick: () -> Unit,
    onDeleteClick: (VariablePreset) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Preset dropdown
        Box(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ExecutionColors.surface.copy(alpha = 0.6f))
                    .border(1.dp, ExecutionColors.border, RoundedCornerShape(10.dp))
                    .clickable(enabled = !isLoadingPresets && !isSavingPreset && presets.isNotEmpty()) {
                        onExpandedChange(true)
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isLoadingPresets || isSavingPreset) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = ExecutionColors.accent,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isSavingPreset) "Saving..." else "Loading presets...",
                        fontSize = 13.sp,
                        color = ExecutionColors.textTertiary,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Text(
                        text = if (presets.isEmpty()) "No presets saved" else "Load preset...",
                        fontSize = 13.sp,
                        color = if (presets.isEmpty()) ExecutionColors.textTertiary else ExecutionColors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = "Select preset",
                    tint = ExecutionColors.textTertiary,
                    modifier = Modifier.size(20.dp)
                )
            }

            DropdownMenu(
                expanded = presetDropdownExpanded && presets.isNotEmpty(),
                onDismissRequest = { onExpandedChange(false) },
                modifier = Modifier
                    .background(ExecutionColors.surface)
                    .widthIn(min = 200.dp)
            ) {
                presets.forEach { preset ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                preset.name,
                                color = ExecutionColors.textPrimary,
                                fontSize = 13.sp
                            )
                        },
                        onClick = {
                            onExpandedChange(false)
                            onLoadPreset(preset)
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { onDeleteClick(preset) },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete preset",
                                    tint = ExecutionColors.error.copy(alpha = 0.7f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    )
                }
            }
        }

        // Save preset button
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ExecutionColors.accentDim)
                .border(1.dp, ExecutionColors.borderAccent, RoundedCornerShape(10.dp))
                .clickable { onSaveClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Save,
                contentDescription = "Save preset",
                tint = ExecutionColors.accent,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    // Preset count / hint text
    if (presets.isNotEmpty()) {
        Text(
            text = "${presets.size}/${VariablePreset.MAX_PRESETS_PER_MACRO} presets",
            fontSize = 11.sp,
            color = ExecutionColors.textTertiary,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
        )
    } else if (!isLoadingPresets) {
        Text(
            text = "Save current config as a preset",
            fontSize = 11.sp,
            color = ExecutionColors.textTertiary.copy(alpha = 0.7f),
            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
        )
    }

    Spacer(modifier = Modifier.height(8.dp))
}

// ============================================================================
// VARIABLE GROUPS LIST — shared between portrait and landscape layouts
// ============================================================================

@Composable
internal fun VariableGroupsList(
    groups: List<RuntimeVariableGroup>,
    localExpandedGroups: Set<String?>,
    inputValues: Map<String, String>,
    onExpandedGroupsChange: (Set<String?>) -> Unit,
    onInputValueChange: (String, String) -> Unit,
    onTableNextRowChange: (String, Int) -> Unit
) {
    val hasNamedGroups = groups.any { it.name != null }
    groups.forEach { group ->
        val isExpanded = localExpandedGroups.contains(group.name)

        if (hasNamedGroups) {
            val checkInfo = calculateBooleanCheckState(group, inputValues)
            RuntimeGroupHeader(
                groupName = group.name,
                variableCount = group.variables.size,
                isExpanded = isExpanded,
                groupColor = if (group.name != null)
                    ExecutionColors.VarType.number
                else
                    ExecutionColors.textTertiary,
                booleanCheckState = checkInfo?.first,
                checkedBooleanCount = checkInfo?.second ?: 0,
                totalBooleanCount = checkInfo?.third ?: 0,
                onToggleAllBooleans = {
                    val booleanVars = group.variables.filter { it.type == VariableType.BOOLEAN }
                    val currentState = checkInfo?.first
                    val newValue = if (currentState == ToggleableState.On) "false" else "true"
                    booleanVars.forEach { variable -> onInputValueChange(variable.name, newValue) }
                },
                onToggleExpand = {
                    val newExpanded = if (isExpanded) {
                        localExpandedGroups.filterNot { it == group.name }.toSet()
                    } else {
                        if (group.name == null) localExpandedGroups + setOf<String?>(null)
                        else localExpandedGroups + group.name
                    }
                    onExpandedGroupsChange(newExpanded)
                }
            )
        }

        RuntimeVariableGroupContent(
            group = group,
            groups = groups,
            isExpanded = isExpanded,
            inputValues = inputValues,
            onInputValueChange = onInputValueChange,
            onTableNextRowChange = onTableNextRowChange
        )
    }
}

// ============================================================================
// LOOP CONFIGURATION SECTION
// ============================================================================

@Composable
private fun LoopConfigSection(
    loopCount: Int,
    loopDelayMs: Long,
    isInfinite: Boolean,
    onLoopCountChange: (Int) -> Unit,
    onLoopDelayChange: (Long) -> Unit,
    onInfiniteToggle: (Boolean) -> Unit
) {
    var isExpanded by remember { mutableStateOf(true) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 0f else -90f,
        label = "loop_config_chevron"
    )
    // Track whether user is in "N×" editing mode (survives clearing the text field)
    var isCountMode by remember { mutableStateOf(loopCount > 1 && !isInfinite) }
    // Local text state for the count field — prevents focus loss when clearing
    var loopCountText by remember(loopCount) {
        mutableStateOf(if (loopCount > 1) loopCount.toString() else "")
    }

    // Delay text field in minutes (convert from ms)
    var delayMinutesText by remember(loopDelayMs) {
        val minutes = loopDelayMs / 60_000.0
        mutableStateOf(
            if (minutes == 0.0) "0"
            else if (minutes == minutes.toLong().toDouble()) minutes.toLong().toString()
            else String.format("%.1f", minutes)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ExecutionColors.surfaceHigh.copy(alpha = 0.5f))
            .border(1.dp, ExecutionColors.border, RoundedCornerShape(12.dp))
    ) {
        // Clickable header — always visible
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { isExpanded = !isExpanded }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "🔁",
                fontSize = 14.sp
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Loop",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = ExecutionColors.textPrimary
            )
            Spacer(modifier = Modifier.width(6.dp))
            // Summary badge when collapsed
            val summary = when {
                isInfinite -> "∞"
                loopCount > 1 -> "×$loopCount"
                else -> "1×"
            }
            Text(
                text = summary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = ExecutionColors.accent,
                modifier = Modifier
                    .background(ExecutionColors.accent.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            Icon(
                imageVector = Icons.Default.ExpandMore,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                tint = ExecutionColors.textTertiary,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(chevronRotation)
            )
        }

        // Collapsible content
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Loop mode row: [Run Once] [Count] [∞]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Run Once chip
                    LoopModeChip(
                        label = "1×",
                        selected = !isInfinite && !isCountMode,
                        onClick = {
                            isCountMode = false
                            onLoopCountChange(1)
                        },
                        modifier = Modifier.weight(1f)
                    )

                    // Count input (editable)
                    if (!isInfinite && isCountMode) {
                        // Show count editor
                        Box(
                            modifier = Modifier
                                .weight(1.5f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ExecutionColors.accent.copy(alpha = 0.15f))
                                .border(1.dp, ExecutionColors.borderAccent, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text("×", fontSize = 12.sp, color = ExecutionColors.accent)
                                Spacer(modifier = Modifier.width(2.dp))
                                androidx.compose.foundation.text.BasicTextField(
                                    value = loopCountText,
                                    onValueChange = { text ->
                                        val filtered = text.filter { it.isDigit() }
                                        loopCountText = filtered
                                        val count = filtered.toIntOrNull()
                                        if (count != null && count >= 1) {
                                            onLoopCountChange(count)
                                        }
                                        // When empty, keep editor visible — don't reset to 1
                                    },
                                    singleLine = true,
                                    textStyle = androidx.compose.ui.text.TextStyle(
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ExecutionColors.accent,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                    ),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.width(48.dp)
                                )
                            }
                        }
                    } else {
                        // N× chip to enter count mode
                        LoopModeChip(
                            label = "N×",
                            selected = false,
                            onClick = {
                                isCountMode = true
                                loopCountText = "5"
                                onLoopCountChange(5)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Infinite chip
                    LoopModeChip(
                        label = "∞",
                        selected = isInfinite,
                        onClick = {
                            isCountMode = false
                            onInfiniteToggle(!isInfinite)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Delay configuration (only show when looping)
                if (isInfinite || isCountMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Delay",
                            fontSize = 12.sp,
                            color = ExecutionColors.textSecondary
                        )

                        // Free-text delay input in minutes
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ExecutionColors.inputBackground)
                                .border(1.dp, ExecutionColors.border, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                androidx.compose.foundation.text.BasicTextField(
                                    value = delayMinutesText,
                                    onValueChange = { text ->
                                        // Allow digits and one decimal point
                                        val filtered = text.filter { it.isDigit() || it == '.' }
                                        if (filtered.count { it == '.' } <= 1) {
                                            delayMinutesText = filtered
                                            val minutes = filtered.toDoubleOrNull()
                                            if (minutes != null && minutes >= 0) {
                                                onLoopDelayChange((minutes * 60_000).toLong())
                                            } else if (filtered.isEmpty()) {
                                                onLoopDelayChange(0L)
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    textStyle = androidx.compose.ui.text.TextStyle(
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = ExecutionColors.textPrimary
                                    ),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "min",
                                    fontSize = 12.sp,
                                    color = ExecutionColors.textTertiary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoopModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    small: Boolean = false
) {
    val bgColor = if (selected) ExecutionColors.accent.copy(alpha = 0.2f) else ExecutionColors.inputBackground
    val borderColor = if (selected) ExecutionColors.borderAccent else ExecutionColors.border
    val textColor = if (selected) ExecutionColors.accent else ExecutionColors.textSecondary
    val height = if (small) 30.dp else 36.dp
    val textSize = if (small) 12.sp else 13.sp

    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = textSize,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = textColor
        )
    }
}
