package hieu9779.automate.feature.execution.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableType

/**
 * Minimum number of BOOLEAN variables in a named group to show the toggle-all checkbox.
 */
private const val MIN_BOOLEANS_FOR_TOGGLE_ALL = 5

/**
 * Data class representing a group with its variables for runtime input.
 */
internal data class RuntimeVariableGroup(
    val name: String?, // null = Ungrouped
    val variables: List<MacroVariable>
)

// ============================================================================
// GROUP HEADER — Glass card with accent border + animated chevron
// ============================================================================

@Composable
internal fun RuntimeGroupHeader(
    groupName: String?,
    variableCount: Int,
    isExpanded: Boolean,
    groupColor: Color,
    booleanCheckState: ToggleableState? = null,
    checkedBooleanCount: Int = 0,
    totalBooleanCount: Int = 0,
    onToggleAllBooleans: () -> Unit = {},
    onToggleExpand: () -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 0f else -90f,
        label = "group_chevron"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ExecutionColors.surface.copy(alpha = 0.6f))
            .border(1.dp, groupColor.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
            .clickable { onToggleExpand() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Folder icon — open/closed state
            Icon(
                imageVector = if (isExpanded) Icons.Default.FolderOpen else Icons.Default.Folder,
                contentDescription = null,
                tint = groupColor,
                modifier = Modifier.size(18.dp)
            )

            Spacer(Modifier.width(8.dp))

            // Group name
            Text(
                text = groupName ?: "Ungrouped",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = groupColor,
                letterSpacing = 0.3.sp,
                modifier = Modifier.weight(1f)
            )

            // Tri-state checkbox with count badge for groups with ≥5 booleans
            if (booleanCheckState != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(ExecutionColors.VarType.booleanDim)
                        .clickable(onClick = onToggleAllBooleans)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    TriStateCheckbox(
                        state = booleanCheckState,
                        onClick = onToggleAllBooleans,
                        colors = CheckboxDefaults.colors(
                            checkedColor = ExecutionColors.VarType.boolean,
                            uncheckedColor = ExecutionColors.textTertiary,
                            checkmarkColor = Color.White
                        ),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "$checkedBooleanCount/$totalBooleanCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = ExecutionColors.VarType.boolean,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(Modifier.width(8.dp))
            }

            // Variable count badge
            Box(
                modifier = Modifier
                    .background(groupColor.copy(alpha = 0.15f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "$variableCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = groupColor,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.width(6.dp))

            // Animated chevron
            Icon(
                imageVector = Icons.Default.ExpandMore,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                tint = ExecutionColors.textTertiary,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(chevronRotation)
            )
        }

        // Accent colored divider line at bottom when expanded
        if (isExpanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(groupColor.copy(alpha = 0.15f))
            )
        }
    }
}

// ============================================================================
// GROUPED VARIABLE LIST — animated expand/collapse
// ============================================================================

@Composable
internal fun RuntimeVariableGroupContent(
    group: RuntimeVariableGroup,
    groups: List<RuntimeVariableGroup>,
    isExpanded: Boolean,
    inputValues: Map<String, String>,
    onInputValueChange: (String, String) -> Unit,
    onTableNextRowChange: (String, Int) -> Unit
) {
    AnimatedVisibility(
        visible = isExpanded || groups.none { it.name != null },
        enter = expandVertically(),
        exit = shrinkVertically()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (groups.any { it.name != null }) 8.dp else 0.dp,
                    top = 4.dp
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            group.variables.forEach { variable ->
                val currentValue = inputValues[variable.name] ?: ""

                if (variable.type == VariableType.TABLE) {
                    RuntimeTableCard(
                        variable = variable,
                        currentValue = currentValue,
                        onValueChange = { newValue ->
                            onInputValueChange(variable.name, newValue)
                        },
                        onNextRowChange = { nextRow ->
                            onTableNextRowChange(variable.name, nextRow)
                        }
                    )
                } else {
                    GlassVariableInputCard(
                        variable = variable,
                        currentValue = currentValue,
                        onValueChange = { newValue ->
                            onInputValueChange(variable.name, newValue)
                        }
                    )
                }
            }
        }
    }
}

/**
 * Calculate boolean check state for group-level tri-state toggle.
 */
internal fun calculateBooleanCheckState(
    group: RuntimeVariableGroup,
    inputValues: Map<String, String>
): Triple<ToggleableState?, Int, Int>? {
    if (group.name == null) return null
    val booleanVars = group.variables.filter { it.type == VariableType.BOOLEAN }
    if (booleanVars.size < MIN_BOOLEANS_FOR_TOGGLE_ALL) return null

    val checkedCount = booleanVars.count { inputValues[it.name]?.lowercase() == "true" }
    val state = when (checkedCount) {
        0 -> ToggleableState.Off
        booleanVars.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    return Triple(state, checkedCount, booleanVars.size)
}

// ============================================================================
// VARIABLE INPUT CARD — Type-colored glass card with left accent strip
// ============================================================================

@Composable
internal fun GlassVariableInputCard(
    variable: MacroVariable,
    currentValue: String,
    onValueChange: (String) -> Unit
) {
    val varTypeColor = typeColor(variable.type)
    val varTypeDim = typeDimColor(variable.type)
    val label = typeLabel(variable.type)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(10.dp))
            .background(ExecutionColors.surface.copy(alpha = 0.5f))
            .border(1.dp, varTypeColor.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
            .then(
                if (variable.type == VariableType.BOOLEAN) {
                    Modifier.clickable {
                        onValueChange(if (currentValue.lowercase() == "true") "false" else "true")
                    }
                } else Modifier
            )
    ) {
        // Left accent strip
        Box(
            modifier = Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(varTypeColor)
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            // Top: Type badge + Variable name
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Type badge
                Text(
                    text = label,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = varTypeColor,
                    letterSpacing = 0.3.sp,
                    modifier = Modifier
                        .background(varTypeDim, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = variable.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ExecutionColors.textPrimary
                )
            }

            // Input area — type-specific
            when (variable.type) {
                VariableType.BOOLEAN -> {
                    // Switch inline — no separate input area needed
                    // Layout: name row + switch on the right
                }

                VariableType.NUMBER -> {
                    Spacer(Modifier.height(8.dp))
                    BasicTextField(
                        value = currentValue,
                        onValueChange = { newValue ->
                            if (newValue.all { c -> c.isDigit() || c == '.' || c == '-' }) {
                                onValueChange(newValue)
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = ExecutionColors.textPrimary
                        ),
                        cursorBrush = SolidColor(varTypeColor),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ExecutionColors.inputBackground, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        decorationBox = { innerTextField ->
                            Box {
                                if (currentValue.isEmpty()) {
                                    Text(
                                        "0",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = ExecutionColors.textDisabled
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )
                }

                VariableType.STRING -> {
                    Spacer(Modifier.height(8.dp))
                    BasicTextField(
                        value = currentValue,
                        onValueChange = onValueChange,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = ExecutionColors.textPrimary
                        ),
                        cursorBrush = SolidColor(varTypeColor),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ExecutionColors.inputBackground, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        decorationBox = { innerTextField ->
                            Box {
                                if (currentValue.isEmpty()) {
                                    Text(
                                        "Enter text...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = ExecutionColors.textDisabled
                                    )
                                }
                                innerTextField()
                            }
                        }
                    )
                }

                VariableType.DROPDOWN -> {
                    Spacer(Modifier.height(8.dp))
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ExecutionColors.inputBackground, RoundedCornerShape(8.dp))
                                .clickable { expanded = true }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                currentValue.ifEmpty { "Select option..." },
                                color = if (currentValue.isEmpty()) ExecutionColors.textDisabled else ExecutionColors.textPrimary,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = varTypeColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false },
                            modifier = Modifier.background(ExecutionColors.surface)
                        ) {
                            variable.options.forEach { option ->
                                val isSelected = option == currentValue
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            option,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (isSelected) varTypeColor else ExecutionColors.textPrimary,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        onValueChange(option)
                                        expanded = false
                                    },
                                    modifier = Modifier.background(
                                        if (isSelected) varTypeDim else Color.Transparent
                                    )
                                )
                            }
                        }
                    }
                }

                VariableType.COORDINATE -> {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ExecutionColors.inputBackgroundDim, RoundedCornerShape(8.dp))
                            .border(1.dp, varTypeColor.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = if (currentValue == "EMPTY" || currentValue.isEmpty())
                                "EMPTY (auto-detect)"
                            else
                                "($currentValue)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ExecutionColors.textTertiary
                        )
                    }
                }

                VariableType.OBJECT -> {
                    // OBJECT shown read-only at runtime (typically populated by HTTP Request).
                    Spacer(Modifier.height(8.dp))
                    val preview = currentValue.ifBlank { "(empty)" }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(ExecutionColors.inputBackgroundDim, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = if (preview.length > 120) preview.take(120) + "…" else preview,
                            style = MaterialTheme.typography.bodySmall,
                            color = ExecutionColors.textTertiary,
                            maxLines = 4
                        )
                    }
                }

                else -> { /* TABLE is rendered separately via RuntimeTableCard */ }
            }
        }

        // BOOLEAN: Switch on the right side of card
        if (variable.type == VariableType.BOOLEAN) {
            val isChecked = currentValue.lowercase() == "true"
            val trackColor by animateColorAsState(
                targetValue = if (isChecked) varTypeColor else ExecutionColors.textDisabled,
                label = "switch_track"
            )
            Switch(
                checked = isChecked,
                onCheckedChange = { checked ->
                    onValueChange(if (checked) "true" else "false")
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = varTypeColor,
                    uncheckedThumbColor = ExecutionColors.textTertiary,
                    uncheckedTrackColor = ExecutionColors.inputBackground,
                    uncheckedBorderColor = ExecutionColors.textDisabled
                ),
                modifier = Modifier.padding(end = 8.dp)
            )
        }
    }
}

// ============================================================================
// GROUP LIST BUILDER
// ============================================================================

internal fun buildGroupedList(
    variables: List<MacroVariable>,
    groupOrder: List<String>
): List<RuntimeVariableGroup> {
    val result = mutableListOf<RuntimeVariableGroup>()

    // Ungrouped first
    val ungrouped = variables.filter { it.group == null }
    if (ungrouped.isNotEmpty()) {
        result.add(RuntimeVariableGroup(null, ungrouped))
    }

    // Determine effective group order
    val effectiveGroupOrder = if (groupOrder.isNotEmpty()) {
        groupOrder
    } else {
        variables.mapNotNull { it.group }.distinct()
    }

    // Then ordered groups
    val variablesByGroup = variables.filter { it.group != null }.groupBy { it.group }

    for (groupName in effectiveGroupOrder) {
        val groupVars = variablesByGroup[groupName]
        if (groupVars != null) {
            result.add(RuntimeVariableGroup(groupName, groupVars))
        }
    }

    // Add any groups not in effectiveGroupOrder (backward compatibility)
    val orderedGroupNames = effectiveGroupOrder.toSet()
    variablesByGroup.forEach { (name, vars) ->
        if (name != null && name !in orderedGroupNames) {
            result.add(RuntimeVariableGroup(name, vars))
        }
    }

    return result
}

// ============================================================================
// BOOLEAN CHIP (FlowRow chip layout — RuntimeVariablePanel)
// ============================================================================

/**
 * Pill-shaped toggle chip for BOOLEAN variables.
 *
 * Shows a small colored dot and the variable label (truncated at 40 chars).
 * Background transitions between [ExecutionColors.chipSelectedBg] (ON) and
 * [ExecutionColors.chipUnselectedBg] (OFF).
 */
@Composable
internal fun BooleanChip(
    variableName: String,
    isChecked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (isChecked) ExecutionColors.chipSelectedBg else ExecutionColors.chipUnselectedBg,
        label = "bool_chip_bg"
    )
    val dotColor by animateColorAsState(
        targetValue = if (isChecked) ExecutionColors.VarType.boolean else ExecutionColors.textDisabled,
        label = "bool_chip_dot"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isChecked) ExecutionColors.VarType.boolean.copy(alpha = 0.35f) else Color.Transparent,
        label = "bool_chip_border"
    )
    val labelColor = if (isChecked) ExecutionColors.textPrimary else ExecutionColors.textSecondary

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Colored dot indicator
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(dotColor)
        )
        Spacer(Modifier.width(6.dp))
        val label = variableName.let { if (it.length > 40) it.take(40) + "…" else it }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (isChecked) FontWeight.SemiBold else FontWeight.Normal,
            color = labelColor,
            maxLines = 1
        )
    }
}

// ============================================================================
// VALUE CHIP (FlowRow chip layout — RuntimeVariablePanel)
// ============================================================================

/**
 * Tappable chip representing a non-BOOLEAN, non-TABLE variable.
 *
 * Layout: `[TYPE_TAG] name: value`
 *
 * TYPE_TAG:
 *  - STRING → "Aa"
 *  - NUMBER → "123"
 *  - DROPDOWN → "▾"
 *  - COORDINATE → "XY"
 *  - OBJECT → "{}"
 */
@Composable
internal fun ValueChip(
    variable: MacroVariable,
    currentValue: String,
    onTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val typeColor = typeColor(variable.type)
    val isReadOnly = variable.type == VariableType.COORDINATE || variable.type == VariableType.OBJECT
    val bgColor = if (isReadOnly) ExecutionColors.chipDisabledBg else ExecutionColors.valueChipBg
    val typeTag = when (variable.type) {
        VariableType.STRING -> "Aa"
        VariableType.NUMBER -> "123"
        VariableType.DROPDOWN -> "▾"
        VariableType.COORDINATE -> "XY"
        VariableType.OBJECT -> "{}"
        else -> "?"
    }
    val displayValue = when {
        currentValue.isBlank() -> "—"
        currentValue.length > 18 -> currentValue.take(18) + "…"
        else -> currentValue
    }
    val chipModifier = if (isReadOnly) modifier else modifier.clickable(onClick = onTap)

    Row(
        modifier = chipModifier
            .clip(RoundedCornerShape(20.dp))
            .background(bgColor)
            .border(1.dp, typeColor.copy(alpha = 0.20f), RoundedCornerShape(20.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Type tag box
        Box(
            modifier = Modifier
                .background(typeColor.copy(alpha = 0.18f), RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp)
        ) {
            Text(
                text = typeTag,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = typeColor
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = variable.name,
            fontSize = 11.sp,
            color = ExecutionColors.textTertiary,
            maxLines = 1
        )
        Text(
            text = ": ",
            fontSize = 11.sp,
            color = ExecutionColors.textDisabled
        )
        Text(
            text = displayValue,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (isReadOnly) ExecutionColors.textTertiary else ExecutionColors.textPrimary,
            maxLines = 1
        )
    }
}

// ============================================================================
// CHIP ROW GROUP CONTENT (FlowRow layout — RuntimeVariablePanel)
// ============================================================================

/**
 * New FlowRow-based group body for [RuntimeVariablePanel].
 *
 * Replaces the old vertical [GlassVariableInputCard] list for the redesigned panel.
 * The existing [RuntimeVariableGroupContent] is retained for configuration-screen usage.
 *
 * Layout per group:
 *  1. "Toggle all" chip (when ≥1 boolean in group)
 *  2. [BooleanChip] per BOOLEAN variable
 *  3. [ValueChip] per STRING / NUMBER / DROPDOWN / COORDINATE / OBJECT
 *  4. [TableSummaryCard] below FlowRow (full-width, one per TABLE variable)
 */
@Composable
internal fun ChipRowGroupContent(
    group: RuntimeVariableGroup,
    inputValues: Map<String, String>,
    tableNextRowOverrides: Map<String, Int>,
    onBooleanToggle: (varName: String) -> Unit,
    onToggleAll: (group: RuntimeVariableGroup) -> Unit,
    onValueChipTap: (varName: String, type: VariableType) -> Unit,
    onDropdownSelect: (varName: String, value: String) -> Unit,
    onOpenTableSubPanel: (varName: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val boolVars = group.variables.filter { it.type == VariableType.BOOLEAN }
    val nonTableNonBoolVars = group.variables.filter {
        it.type != VariableType.BOOLEAN && it.type != VariableType.TABLE
    }
    val tableVars = group.variables.filter { it.type == VariableType.TABLE }

    Column(modifier = modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        // FlowRow for booleans + value chips
        val hasChips = boolVars.isNotEmpty() || nonTableNonBoolVars.isNotEmpty()
        if (hasChips) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                // "Toggle all" chip when there are boolean vars
                if (boolVars.isNotEmpty()) {
                    val anyOff = boolVars.any { inputValues[it.name]?.lowercase() != "true" }
                    val toggleAllLabel = if (anyOff) "Enable all" else "Disable all"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(ExecutionColors.surfaceHigh)
                            .border(1.dp, ExecutionColors.border, RoundedCornerShape(20.dp))
                            .clickable { onToggleAll(group) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = toggleAllLabel,
                            fontSize = 11.sp,
                            color = ExecutionColors.textTertiary
                        )
                    }
                }

                // Boolean chips
                boolVars.forEach { v ->
                    BooleanChip(
                        variableName = v.name,
                        isChecked = inputValues[v.name]?.lowercase() == "true",
                        onClick = { onBooleanToggle(v.name) }
                    )
                }

                // Value chips (non-boolean non-table)
                nonTableNonBoolVars.forEach { v ->
                    if (v.type == VariableType.DROPDOWN && v.options.isNotEmpty()) {
                        DropdownValueChip(
                            variable = v,
                            currentValue = inputValues[v.name] ?: v.initialValue,
                            onSelect = { value -> onDropdownSelect(v.name, value) }
                        )
                    } else {
                        ValueChip(
                            variable = v,
                            currentValue = inputValues[v.name] ?: v.initialValue,
                            onTap = { onValueChipTap(v.name, v.type) }
                        )
                    }
                }
            }

            if (tableVars.isNotEmpty()) Spacer(Modifier.height(8.dp))
        }

        // TABLE summary cards (full-width, below FlowRow)
        tableVars.forEach { v ->
            TableSummaryCard(
                variable = v,
                currentValue = inputValues[v.name] ?: "",
                nextRowIndex = tableNextRowOverrides[v.name] ?: v.tableNextRow,
                onOpen = { onOpenTableSubPanel(v.name) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
        }
    }
}

// ============================================================================
// DROPDOWN VALUE CHIP (inline popup)
// ============================================================================

/**
 * Dropdown chip — tapping opens a mini menu of allowed values.
 */
@Composable
private fun DropdownValueChip(
    variable: MacroVariable,
    currentValue: String,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val typeColor = ExecutionColors.VarType.dropdown

    Box {
        ValueChip(
            variable = variable,
            currentValue = currentValue,
            onTap = { expanded = true }
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(ExecutionColors.surfaceHigh)
        ) {
            variable.options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option,
                            color = if (option == currentValue) typeColor else ExecutionColors.textPrimary,
                            fontWeight = if (option == currentValue) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
}
