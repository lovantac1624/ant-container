package hieu9779.automate.feature.execution.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hieu9779.automate.core.domain.model.LoopConfiguration
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariablePreset
import hieu9779.automate.core.domain.model.VariableType
import kotlin.math.max

// ============================================================================
// RUNTIME VARIABLE PANEL — Near-full-height tabbed bottom panel
// ============================================================================

/**
 * Redesigned "Run Macro" panel.
 *
 * Replaces [RuntimeVariableInput] with a near-full-height tabbed overlay panel:
 *  - "🎛️ Variables" tab — FlowRow chip layout, search, collapsible groups, table sub-panel
 *  - "⚙️ Configuration" tab — loop mode control, presets
 *
 * The [onRun] callback signature is **unchanged** vs [RuntimeVariableInput].
 * This composable must be hosted in a system-overlay window that wraps in [BoxWithConstraints].
 */
@Composable
fun RuntimeVariablePanel(
    variables: List<MacroVariable>,
    variableGroupOrder: List<String> = emptyList(),
    loopConfig: LoopConfiguration = LoopConfiguration.DEFAULT,
    cachedValues: Map<String, String> = emptyMap(),
    cachedLoopValues: Map<String, String> = emptyMap(),
    expandedGroups: Set<String?>? = null,
    onExpandedGroupsChange: (Set<String?>) -> Unit = {},
    macroName: String = "",
    presets: List<VariablePreset> = emptyList(),
    isLoadingPresets: Boolean = false,
    isSavingPreset: Boolean = false,
    onLoadPreset: (VariablePreset) -> Unit = {},
    onSavePreset: (name: String, values: Map<String, String>, tableNextRows: Map<String, Int>) -> Unit = { _, _, _ -> },
    onDeletePreset: (VariablePreset) -> Unit = {},
    onRun: (Map<String, String>, Map<String, Int>, LoopConfiguration) -> Unit,
    onCancel: () -> Unit
) {
    // ── Core state ──────────────────────────────────────────────────────────
    var activeTab by remember { mutableStateOf(PanelTab.VARIABLES) }

    var inputValues by remember(variables, cachedValues) {
        mutableStateOf(
            variables.associate { v ->
                v.name to (cachedValues[v.name] ?: v.initialValue)
            }
        )
    }

    var tableNextRowOverrides by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }

    // Loop state — init from cached then fallback to loopConfig
    var loopMode by remember(loopConfig, cachedLoopValues) {
        val cachedCount = cachedLoopValues["loopCount"]?.toIntOrNull()
            ?: loopConfig.loopCount
        mutableStateOf(
            when {
                cachedCount == LoopConfiguration.INFINITE_LOOP_COUNT -> LoopMode.INFINITE
                cachedCount > 1 -> LoopMode.COUNT
                else -> LoopMode.ONCE
            }
        )
    }

    var loopCountText by remember(loopConfig, cachedLoopValues) {
        val cachedCount = cachedLoopValues["loopCount"]?.toIntOrNull()
            ?: loopConfig.loopCount
        mutableStateOf(if (cachedCount > 1 && cachedCount != LoopConfiguration.INFINITE_LOOP_COUNT) cachedCount.toString() else "2")
    }

    var loopDelayMinutesText by remember(loopConfig, cachedLoopValues) {
        val cachedMs = cachedLoopValues["loopDelayMs"]?.toLongOrNull()
            ?: loopConfig.loopDelayMs
        val mins = cachedMs / 60_000.0
        mutableStateOf(
            if (mins == 0.0) "0"
            else if (mins == mins.toLong().toDouble()) mins.toLong().toString()
            else String.format("%.1f", mins)
        )
    }

    // Expanded groups state
    val defaultExpanded = remember(variableGroupOrder) {
        setOf<String?>(null) + variableGroupOrder.toSet()
    }
    var localExpandedGroups by remember { mutableStateOf(expandedGroups ?: defaultExpanded) }
    LaunchedEffect(expandedGroups) {
        if (expandedGroups != null) localExpandedGroups = expandedGroups
    }

    // Search
    var searchQuery by remember { mutableStateOf("") }

    // Sub-panel + dialog visibility
    var showTableSubPanelFor by remember { mutableStateOf<String?>(null) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var showDeletePresetDialog by remember { mutableStateOf<VariablePreset?>(null) }
    var showStringEditFor by remember { mutableStateOf<String?>(null) }
    var showNumberEditFor by remember { mutableStateOf<String?>(null) }

    // Groups
    val groups = remember(variables, variableGroupOrder) {
        buildGroupedList(variables, variableGroupOrder)
    }

    // Filtered groups (for search)
    val filteredGroups by remember(searchQuery, groups) {
        derivedStateOf {
            if (searchQuery.isBlank()) groups
            else groups.mapNotNull { group ->
                val matchingVars = group.variables.filter { variable ->
                    group.name?.contains(searchQuery, ignoreCase = true) == true ||
                            variable.name.contains(searchQuery, ignoreCase = true)
                }
                if (matchingVars.isEmpty()) null
                else group.copy(variables = matchingVars)
            }
        }
    }

    // Auto-expand matched groups during search (transient — doesn't mutate localExpandedGroups)
    val displayExpandedGroups by remember(searchQuery, localExpandedGroups, filteredGroups) {
        derivedStateOf {
            if (searchQuery.isBlank()) localExpandedGroups
            else localExpandedGroups + filteredGroups.map { it.name }.toSet()
        }
    }

    // ── RunSummaryLine ───────────────────────────────────────────────────────
    val runSummaryLine by remember(inputValues, tableNextRowOverrides, loopMode, loopCountText, variables) {
        derivedStateOf {
            val activeBoolCount = variables.count { v ->
                v.type == VariableType.BOOLEAN && inputValues[v.name]?.lowercase() == "true"
            }
            val tableVars = variables.filter { it.type == VariableType.TABLE }
            val tableSegment = when (tableVars.size) {
                0 -> null
                1 -> {
                    val v = tableVars.first()
                    val nextRow = tableNextRowOverrides[v.name] ?: v.tableNextRow
                    "${v.name} row ${nextRow + 1}/${v.tableRows.size}"
                }
                else -> "${tableVars.size} tables"
            }
            val loopSegment = when (loopMode) {
                LoopMode.ONCE -> "1×"
                LoopMode.COUNT -> "${max(2, loopCountText.toIntOrNull() ?: 2)}×"
                LoopMode.INFINITE -> "∞"
            }
            val parts = buildList {
                add("$activeBoolCount active")
                if (tableSegment != null) add(tableSegment)
                add("loop $loopSegment")
            }
            "Running: ${parts.joinToString(" · ")}"
        }
    }

    // ── onRun builder ────────────────────────────────────────────────────────
    fun fireRun() {
        val tableNextRows = variables
            .filter { it.type == VariableType.TABLE }
            .associate { it.name to (tableNextRowOverrides[it.name] ?: it.tableNextRow) }

        val builtLoopConfig = LoopConfiguration(
            loopCount = when (loopMode) {
                LoopMode.ONCE -> 1
                LoopMode.COUNT -> max(2, loopCountText.toIntOrNull() ?: 2)
                LoopMode.INFINITE -> LoopConfiguration.INFINITE_LOOP_COUNT
            },
            loopDelayMs = when (loopMode) {
                LoopMode.ONCE -> 0L
                else -> ((loopDelayMinutesText.toDoubleOrNull() ?: 0.0) * 60_000.0).toLong()
            },
            stopOnError = loopConfig.stopOnError
        )

        onRun(inputValues, tableNextRows, builtLoopConfig)
    }

    // ── Layout ───────────────────────────────────────────────────────────────
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isLandscape = maxHeight < 480.dp
        val topBarPadding = if (isLandscape) 8.dp else 12.dp
        val footerPadding = if (isLandscape) 8.dp else 12.dp

        // Root Box — panel + sub-panel overlay
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {

            // ── Main panel ────────────────────────────────────────────────────
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(if (isLandscape) 1f else 0.95f)
                    .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                    .background(ExecutionColors.background)
                    .border(
                        1.dp,
                        ExecutionColors.border,
                        RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
                    )
            ) {
                // ── TOP APP BAR (sticky) ──────────────────────────────────────
                PanelTopAppBar(
                    macroName = macroName,
                    varCount = variables.size,
                    groupCount = groups.size,
                    isLandscape = isLandscape,
                    verticalPadding = topBarPadding,
                    onRun = { fireRun() }
                )

                // ── TAB ROW (sticky) ──────────────────────────────────────────
                PanelTabRow(
                    activeTab = activeTab,
                    variableCount = variables.size,
                    onTabSelected = { activeTab = it }
                )

                // ── SCROLLABLE BODY ───────────────────────────────────────────
                when (activeTab) {
                    PanelTab.VARIABLES -> {
                        VariablesTabBody(
                            modifier = Modifier.weight(1f),
                            variables = variables,
                            filteredGroups = filteredGroups,
                            displayExpandedGroups = displayExpandedGroups,
                            localExpandedGroups = localExpandedGroups,
                            searchQuery = searchQuery,
                            inputValues = inputValues,
                            tableNextRowOverrides = tableNextRowOverrides,
                            onSearchQueryChange = { searchQuery = it },
                            onToggleExpand = { groupName ->
                                localExpandedGroups = if (groupName in localExpandedGroups)
                                    localExpandedGroups - groupName
                                else
                                    localExpandedGroups + groupName
                                onExpandedGroupsChange(localExpandedGroups)
                            },
                            onExpandAll = {
                                localExpandedGroups = groups.map { it.name }.toSet()
                                onExpandedGroupsChange(localExpandedGroups)
                            },
                            onCollapseAll = {
                                localExpandedGroups = emptySet()
                                onExpandedGroupsChange(localExpandedGroups)
                            },
                            onResetDefaults = {
                                inputValues = variables.associate { it.name to it.initialValue }
                            },
                            onBooleanToggle = { varName ->
                                inputValues = inputValues.toMutableMap().apply {
                                    val current = get(varName)?.lowercase() == "true"
                                    put(varName, (!current).toString())
                                }
                            },
                            onToggleAllBooleans = { group ->
                                val boolVars = group.variables.filter { it.type == VariableType.BOOLEAN }
                                val anyOff = boolVars.any { inputValues[it.name]?.lowercase() != "true" }
                                inputValues = inputValues.toMutableMap().apply {
                                    boolVars.forEach { put(it.name, anyOff.toString()) }
                                }
                            },
                            onValueChipTap = { varName, varType ->
                                when (varType) {
                                    VariableType.STRING -> showStringEditFor = varName
                                    VariableType.NUMBER -> showNumberEditFor = varName
                                    else -> { /* DROPDOWN handled inline; read-only for COORDINATE/OBJECT */ }
                                }
                            },
                            onDropdownSelect = { varName, value ->
                                inputValues = inputValues.toMutableMap().apply { put(varName, value) }
                            },
                            onOpenTableSubPanel = { varName ->
                                showTableSubPanelFor = varName
                            }
                        )
                    }

                    PanelTab.CONFIGURATION -> {
                        ConfigurationTabBody(
                            modifier = Modifier.weight(1f),
                            loopMode = loopMode,
                            loopCountText = loopCountText,
                            loopDelayMinutesText = loopDelayMinutesText,
                            presets = presets,
                            isLoadingPresets = isLoadingPresets,
                            isSavingPreset = isSavingPreset,
                            onLoopModeChange = { loopMode = it },
                            onLoopCountTextChange = { loopCountText = it },
                            onLoopDelayMinutesTextChange = { loopDelayMinutesText = it },
                            onApplyPreset = { preset ->
                                inputValues = inputValues.toMutableMap().apply {
                                    preset.values.forEach { (k, v) ->
                                        if (containsKey(k)) put(k, v)
                                    }
                                }
                                tableNextRowOverrides = preset.tableNextRows
                                onLoadPreset(preset)
                            },
                            onSavePresetTap = { showSavePresetDialog = true },
                            onDeletePresetTap = { showDeletePresetDialog = it }
                        )
                    }
                }

                // ── STICKY FOOTER ─────────────────────────────────────────────
                PanelFooter(
                    summaryLine = runSummaryLine,
                    isLandscape = isLandscape,
                    verticalPadding = footerPadding,
                    onCancel = onCancel,
                    onRun = { fireRun() }
                )
            }

            // ── TABLE SUB-PANEL OVERLAY ───────────────────────────────────────
            AnimatedVisibility(
                visible = showTableSubPanelFor != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it }
            ) {
                showTableSubPanelFor?.let { varName ->
                    val tableVar = variables.find { it.name == varName }
                    if (tableVar != null) {
                        TableSubPanel(
                            variable = tableVar,
                            currentValue = inputValues[varName] ?: "",
                            nextRowIndex = tableNextRowOverrides[varName] ?: tableVar.tableNextRow,
                            onDismiss = { showTableSubPanelFor = null },
                            onValueChange = { newVal ->
                                inputValues = inputValues.toMutableMap().apply { put(varName, newVal) }
                            },
                            onNextRowChange = { idx ->
                                tableNextRowOverrides = tableNextRowOverrides.toMutableMap().apply {
                                    put(varName, idx)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // ── Inline dialogs ────────────────────────────────────────────────────────
    showStringEditFor?.let { varName ->
        RuntimeStringEditDialog(
            variableName = varName,
            currentValue = inputValues[varName] ?: "",
            onDismiss = { showStringEditFor = null },
            onConfirm = { newVal ->
                inputValues = inputValues.toMutableMap().apply { put(varName, newVal) }
                showStringEditFor = null
            }
        )
    }

    showNumberEditFor?.let { varName ->
        RuntimeNumberEditDialog(
            variableName = varName,
            currentValue = inputValues[varName] ?: "",
            onDismiss = { showNumberEditFor = null },
            onConfirm = { newVal ->
                inputValues = inputValues.toMutableMap().apply { put(varName, newVal) }
                showNumberEditFor = null
            }
        )
    }

    if (showSavePresetDialog) {
        SavePresetDialog(
            existingPresets = presets,
            onDismiss = { showSavePresetDialog = false },
            onSave = { name ->
                val tableNextRows = variables
                    .filter { it.type == VariableType.TABLE }
                    .associate { it.name to (tableNextRowOverrides[it.name] ?: it.tableNextRow) }
                onSavePreset(name, inputValues, tableNextRows)
                showSavePresetDialog = false
            }
        )
    }

    showDeletePresetDialog?.let { preset ->
        DeletePresetDialog(
            presetName = preset.name,
            onDismiss = { showDeletePresetDialog = null },
            onConfirm = {
                onDeletePreset(preset)
                showDeletePresetDialog = null
            }
        )
    }
}

// ============================================================================
// TOP APP BAR
// ============================================================================

@Composable
private fun PanelTopAppBar(
    macroName: String,
    varCount: Int,
    groupCount: Int,
    isLandscape: Boolean,
    verticalPadding: androidx.compose.ui.unit.Dp,
    onRun: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ExecutionColors.surface)
            .padding(horizontal = 16.dp, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Drag handle / icon
        Icon(
            imageVector = Icons.Default.Settings,
            contentDescription = null,
            tint = ExecutionColors.accent,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Run Macro",
                fontSize = if (isLandscape) 14.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                color = ExecutionColors.textPrimary
            )
            val subtitle = buildString {
                if (macroName.isNotBlank()) {
                    append(macroName)
                    append(" · ")
                }
                append("$varCount vars")
                if (groupCount > 1) append(" · $groupCount groups")
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = ExecutionColors.textTertiary
                )
            }
        }

        // ▶ Run button in header
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(ExecutionColors.accent)
                .clickable(onClick = onRun)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Run",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Run", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
    // Divider
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(ExecutionColors.divider)
    )
}

// ============================================================================
// TAB ROW
// ============================================================================

@Composable
private fun PanelTabRow(
    activeTab: PanelTab,
    variableCount: Int,
    onTabSelected: (PanelTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ExecutionColors.surface)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PanelTabItem(
            label = "🎛️ Variables",
            badge = if (variableCount > 0) "$variableCount" else null,
            isSelected = activeTab == PanelTab.VARIABLES,
            modifier = Modifier.weight(1f),
            onClick = { onTabSelected(PanelTab.VARIABLES) }
        )
        PanelTabItem(
            label = "⚙️ Configuration",
            badge = null,
            isSelected = activeTab == PanelTab.CONFIGURATION,
            modifier = Modifier.weight(1f),
            onClick = { onTabSelected(PanelTab.CONFIGURATION) }
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(ExecutionColors.divider)
    )
}

@Composable
private fun PanelTabItem(
    label: String,
    badge: String?,
    isSelected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val bgColor = if (isSelected) ExecutionColors.accent.copy(alpha = 0.15f) else Color.Transparent
    val labelColor = if (isSelected) ExecutionColors.accent else ExecutionColors.textTertiary

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(label, fontSize = 13.sp, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal, color = labelColor)
        if (badge != null) {
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .background(ExecutionColors.accent, RoundedCornerShape(8.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) {
                Text(badge, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

// ============================================================================
// FOOTER
// ============================================================================

@Composable
private fun PanelFooter(
    summaryLine: String,
    isLandscape: Boolean,
    verticalPadding: androidx.compose.ui.unit.Dp,
    onCancel: () -> Unit,
    onRun: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(ExecutionColors.divider)
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ExecutionColors.surface)
            .padding(horizontal = 16.dp, vertical = verticalPadding)
    ) {
        if (!isLandscape) {
            Text(
                text = summaryLine,
                fontSize = 11.sp,
                color = ExecutionColors.textTertiary,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Cancel button
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ExecutionColors.surfaceHigh)
                    .border(1.dp, ExecutionColors.border, RoundedCornerShape(10.dp))
                    .clickable(onClick = onCancel)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Cancel", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ExecutionColors.textSecondary)
            }
            // Run button
            Box(
                modifier = Modifier
                    .weight(2f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ExecutionColors.accent)
                    .clickable(onClick = onRun)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("▶ Run", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}

// ============================================================================
// TABLE SUB-PANEL
// ============================================================================

@Composable
private fun TableSubPanel(
    variable: hieu9779.automate.core.domain.model.MacroVariable,
    currentValue: String,
    nextRowIndex: Int,
    onDismiss: () -> Unit,
    onValueChange: (String) -> Unit,
    onNextRowChange: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.95f)
            .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
            .background(ExecutionColors.background)
            .border(
                1.dp,
                ExecutionColors.border,
                RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
            )
    ) {
        // Sub-panel header with ← Back
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ExecutionColors.surface)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(ExecutionColors.surfaceHigh)
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    "← Back",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = ExecutionColors.textSecondary
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = variable.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = ExecutionColors.textPrimary,
                modifier = Modifier.weight(1f)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ExecutionColors.divider)
        )

        // Body — reuse existing RuntimeTableCard
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            RuntimeTableCard(
                variable = variable,
                currentValue = currentValue,
                onValueChange = onValueChange,
                onNextRowChange = onNextRowChange
            )
        }
    }
}

// ============================================================================
// VARIABLES TAB BODY (T011 + T013 + T014 + T015)
// ============================================================================

@Composable
private fun VariablesTabBody(
    modifier: Modifier,
    variables: List<MacroVariable>,
    filteredGroups: List<RuntimeVariableGroup>,
    displayExpandedGroups: Set<String?>,
    localExpandedGroups: Set<String?>,
    searchQuery: String,
    inputValues: Map<String, String>,
    tableNextRowOverrides: Map<String, Int>,
    onSearchQueryChange: (String) -> Unit,
    onToggleExpand: (String?) -> Unit,
    onExpandAll: () -> Unit,
    onCollapseAll: () -> Unit,
    onResetDefaults: () -> Unit,
    onBooleanToggle: (varName: String) -> Unit,
    onToggleAllBooleans: (group: RuntimeVariableGroup) -> Unit,
    onValueChipTap: (varName: String, type: VariableType) -> Unit,
    onDropdownSelect: (varName: String, value: String) -> Unit,
    onOpenTableSubPanel: (varName: String) -> Unit
) {
    Column(modifier = modifier) {
        // ── Sticky search bar ────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ExecutionColors.surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                singleLine = true,
                textStyle = androidx.compose.material3.LocalTextStyle.current.copy(
                    color = ExecutionColors.textPrimary,
                    fontSize = 13.sp
                ),
                cursorBrush = SolidColor(ExecutionColors.accent),
                modifier = Modifier
                    .weight(1f)
                    .background(ExecutionColors.inputBackground, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                decorationBox = { inner ->
                    Box {
                        if (searchQuery.isEmpty()) {
                            Text(
                                "Search variables…",
                                fontSize = 13.sp,
                                color = ExecutionColors.textDisabled
                            )
                        }
                        inner()
                    }
                }
            )
            if (searchQuery.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(ExecutionColors.surfaceHigh)
                        .clickable { onSearchQueryChange("") }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text("✕", fontSize = 12.sp, color = ExecutionColors.textTertiary)
                }
            }
        }

        // ── Quick-action chip row (T014) ──────────────────────────────────────
        if (variables.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ExecutionColors.surface)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QuickActionChip(label = "Expand all", onClick = onExpandAll)
                QuickActionChip(label = "Collapse all", onClick = onCollapseAll)
                QuickActionChip(label = "Reset defaults", onClick = onResetDefaults)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ExecutionColors.divider)
        )

        // ── Groups scrollable list ────────────────────────────────────────────
        when {
            variables.isEmpty() -> {
                // T015: Empty state — no variables
                EmptyStateMessage(
                    icon = "🎛️",
                    title = "No variables",
                    subtitle = "This macro has no configurable variables.",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            filteredGroups.isEmpty() && searchQuery.isNotBlank() -> {
                // T015: Empty state — no search match
                EmptyStateMessage(
                    icon = "🔍",
                    title = "No matches",
                    subtitle = "No variables match \"$searchQuery\".",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    filteredGroups.forEach { group ->
                        val isExpanded = (group.name in displayExpandedGroups) ||
                                (group.name == null && null in displayExpandedGroups)
                        val activeBoolCount = group.variables.count { v ->
                            v.type == VariableType.BOOLEAN && inputValues[v.name]?.lowercase() == "true"
                        }
                        GroupChipHeader(
                            groupName = group.name,
                            variableCount = group.variables.size,
                            activeBoolCount = activeBoolCount,
                            isExpanded = isExpanded,
                            groupColor = ExecutionColors.VarType.boolean,
                            onToggleExpand = { onToggleExpand(group.name) }
                        )
                        AnimatedVisibility(visible = isExpanded) {
                            ChipRowGroupContent(
                                group = group,
                                inputValues = inputValues,
                                tableNextRowOverrides = tableNextRowOverrides,
                                onBooleanToggle = onBooleanToggle,
                                onToggleAll = onToggleAllBooleans,
                                onValueChipTap = onValueChipTap,
                                onDropdownSelect = onDropdownSelect,
                                onOpenTableSubPanel = onOpenTableSubPanel
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(ExecutionColors.divider)
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

// ── Quick action chip ─────────────────────────────────────────────────────────

@Composable
private fun QuickActionChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(ExecutionColors.surfaceHigh)
            .border(1.dp, ExecutionColors.border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(label, fontSize = 11.sp, color = ExecutionColors.textTertiary)
    }
}

// ── Group chip header (compact — "X active" badge) ────────────────────────────

@Composable
private fun GroupChipHeader(
    groupName: String?,
    variableCount: Int,
    activeBoolCount: Int,
    isExpanded: Boolean,
    groupColor: Color,
    onToggleExpand: () -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        label = "chevron"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ExecutionColors.surface)
            .clickable(onClick = onToggleExpand)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = groupName ?: "Variables",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = ExecutionColors.textPrimary,
            modifier = Modifier.weight(1f)
        )
        if (activeBoolCount > 0) {
            Box(
                modifier = Modifier
                    .background(ExecutionColors.VarType.boolean.copy(alpha = 0.20f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "$activeBoolCount active",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ExecutionColors.VarType.boolean
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = "$variableCount",
            fontSize = 11.sp,
            color = ExecutionColors.textTertiary
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Default.ExpandMore,
            contentDescription = null,
            tint = ExecutionColors.textTertiary,
            modifier = Modifier
                .size(18.dp)
                .rotate(chevronRotation)
        )
    }
}

// ── Empty state ───────────────────────────────────────────────────────────────

@Composable
private fun EmptyStateMessage(
    icon: String,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(icon, fontSize = 36.sp)
        Spacer(Modifier.height(12.dp))
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ExecutionColors.textPrimary)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, fontSize = 12.sp, color = ExecutionColors.textTertiary)
    }
}

// ============================================================================
// CONFIGURATION TAB BODY (T019 + T020 + T021 + T022 + T023)
// ============================================================================

@Composable
private fun ConfigurationTabBody(
    modifier: Modifier,
    loopMode: LoopMode,
    loopCountText: String,
    loopDelayMinutesText: String,
    presets: List<VariablePreset>,
    isLoadingPresets: Boolean,
    isSavingPreset: Boolean,
    onLoopModeChange: (LoopMode) -> Unit,
    onLoopCountTextChange: (String) -> Unit,
    onLoopDelayMinutesTextChange: (String) -> Unit,
    onApplyPreset: (VariablePreset) -> Unit,
    onSavePresetTap: () -> Unit,
    onDeletePresetTap: (VariablePreset) -> Unit
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // ── LOOP SECTION ─────────────────────────────────────────────────────
        ConfigSection(title = "Loop") {
            // 3-segment mode selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ExecutionColors.surfaceHigh)
                    .border(1.dp, ExecutionColors.border, RoundedCornerShape(10.dp)),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                LoopMode.entries.forEach { mode ->
                    val isSelected = loopMode == mode
                    val label = when (mode) {
                        LoopMode.ONCE -> "1×"
                        LoopMode.COUNT -> "N×"
                        LoopMode.INFINITE -> "∞"
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) ExecutionColors.accent else Color.Transparent)
                            .clickable { onLoopModeChange(mode) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 14.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) Color.White else ExecutionColors.textSecondary
                        )
                    }
                }
            }

            // Animated count + delay inputs (T020)
            AnimatedVisibility(visible = loopMode == LoopMode.COUNT || loopMode == LoopMode.INFINITE) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.height(4.dp))

                    // Repeat count (COUNT mode only)
                    AnimatedVisibility(visible = loopMode == LoopMode.COUNT) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Repeat",
                                fontSize = 13.sp,
                                color = ExecutionColors.textSecondary,
                                modifier = Modifier.width(80.dp)
                            )
                            BasicTextField(
                                value = loopCountText,
                                onValueChange = { v ->
                                    if (v.all { it.isDigit() } && v.length <= 4) onLoopCountTextChange(v)
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                textStyle = LocalTextStyle.current.copy(
                                    color = ExecutionColors.textPrimary,
                                    fontSize = 13.sp
                                ),
                                cursorBrush = SolidColor(ExecutionColors.accent),
                                modifier = Modifier
                                    .width(80.dp)
                                    .background(ExecutionColors.inputBackground, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("times", fontSize = 13.sp, color = ExecutionColors.textTertiary)
                        }
                    }

                    // Loop delay (COUNT + INFINITE)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Delay",
                            fontSize = 13.sp,
                            color = ExecutionColors.textSecondary,
                            modifier = Modifier.width(80.dp)
                        )
                        BasicTextField(
                            value = loopDelayMinutesText,
                            onValueChange = { v ->
                                if (v.isEmpty() || v == "." || v.all { it.isDigit() || it == '.' })
                                    onLoopDelayMinutesTextChange(v)
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(
                                color = ExecutionColors.textPrimary,
                                fontSize = 13.sp
                            ),
                            cursorBrush = SolidColor(ExecutionColors.accent),
                            modifier = Modifier
                                .width(80.dp)
                                .background(ExecutionColors.inputBackground, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("min between loops", fontSize = 13.sp, color = ExecutionColors.textTertiary)
                    }
                }
            }
        }

        // ── PRESETS SECTION (T021) ────────────────────────────────────────────
        ConfigSection(title = "Presets") {
            if (isLoadingPresets) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = ExecutionColors.accent,
                        strokeWidth = 2.dp
                    )
                }
            } else {
                // Existing presets list
                presets.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ExecutionColors.surfaceHigh)
                            .border(1.dp, ExecutionColors.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preset.name,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ExecutionColors.textPrimary
                            )
                            Text(
                                text = "${preset.values.size} values",
                                fontSize = 11.sp,
                                color = ExecutionColors.textTertiary
                            )
                        }
                        // Apply button
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(ExecutionColors.accent.copy(alpha = 0.15f))
                                .clickable { onApplyPreset(preset) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text("Apply", fontSize = 12.sp, color = ExecutionColors.accent, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.width(6.dp))
                        // Delete button
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(ExecutionColors.error.copy(alpha = 0.12f))
                                .clickable { onDeletePresetTap(preset) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text("Delete", fontSize = 12.sp, color = ExecutionColors.error)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }

                // Save new preset button
                val atLimit = presets.size >= VariablePreset.MAX_PRESETS_PER_MACRO
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (atLimit) ExecutionColors.surfaceHigh else ExecutionColors.accent.copy(alpha = 0.12f))
                        .border(
                            1.dp,
                            if (atLimit) ExecutionColors.border else ExecutionColors.accent.copy(alpha = 0.25f),
                            RoundedCornerShape(8.dp)
                        )
                        .clickable(enabled = !atLimit && !isSavingPreset) { onSavePresetTap() }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (isSavingPreset) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = ExecutionColors.accent,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Saving…", fontSize = 13.sp, color = ExecutionColors.textTertiary)
                    } else {
                        Text(
                            text = if (atLimit) "Preset limit reached (${VariablePreset.MAX_PRESETS_PER_MACRO})" else "+ Save current as preset",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (atLimit) ExecutionColors.textDisabled else ExecutionColors.accent
                        )
                    }
                }
            }
        }
    }
}

// ── Config section wrapper ─────────────────────────────────────────────────────

@Composable
private fun ConfigSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ExecutionColors.surfaceHigh)
            .border(1.dp, ExecutionColors.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = ExecutionColors.textSecondary
        )
        content()
    }
}
