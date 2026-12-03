package hieu9779.automate.feature.execution.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.TableColumnType
import hieu9779.automate.core.domain.model.TableRow
import hieu9779.automate.core.domain.model.TableSchema
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// ============================================================================
// TABLE EDITOR CARD
// ============================================================================

/**
 * Runtime TABLE editor card — allows add/edit/delete/reorder rows.
 *
 * Shows a resume indicator with current next-row position,
 * column headers, row list, and row editing dialogs.
 */
@Composable
internal fun RuntimeTableCard(
    variable: MacroVariable,
    currentValue: String,
    onValueChange: (String) -> Unit,
    onNextRowChange: (Int) -> Unit = {}
) {
    val tableColor = ExecutionColors.VarType.table

    // Handle missing schema — show error state
    val schema = variable.tableSchema
    if (schema == null || schema.isEmpty()) {
        TableEmptySchemaCard(variableName = variable.name, tableColor = tableColor)
        return
    }

    // Parse current rows from value (JSON) or use variable's tableRows
    var rows by remember(currentValue) {
        mutableStateOf(
            if (currentValue.isNotEmpty()) {
                try {
                    Json.decodeFromString<List<TableRow>>(currentValue)
                } catch (_: Exception) {
                    variable.tableRows
                }
            } else {
                variable.tableRows
            }
        )
    }

    // inline add-form visible state (replaces dialog for new rows)
    var showInlineAddForm by remember { mutableStateOf(false) }
    // dialog only used when editing an existing row
    var showEditRowDialog by remember { mutableStateOf(false) }
    var editingRowIndex by remember { mutableStateOf<Int?>(null) }

    // Track tableNextRow — changed via inline stepper / Reset
    var nextRowIndex by remember(variable.tableNextRow) {
        mutableStateOf(variable.tableNextRow)
    }

    // Notify parent when nextRowIndex changes
    LaunchedEffect(nextRowIndex) {
        if (nextRowIndex != variable.tableNextRow) {
            onNextRowChange(nextRowIndex)
        }
    }

    // Sync rows to value when rows change
    LaunchedEffect(rows) {
        val json = Json.encodeToString(rows)
        if (json != currentValue) {
            onValueChange(json)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ExecutionColors.surface.copy(alpha = 0.5f))
            .border(1.dp, tableColor.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
    ) {
        // Left accent strip at top
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(tableColor.copy(alpha = 0.6f))
        )

        Column(modifier = Modifier.padding(12.dp)) {
            // Header row — button toggles inline add form
            TableHeader(
                variableName = variable.name,
                tableColor = tableColor,
                isAddFormVisible = showInlineAddForm,
                onAddRowTap = { showInlineAddForm = !showInlineAddForm }
            )

            // Inline add-row form (slides in below header, stays in visible area)
            AnimatedVisibility(
                visible = showInlineAddForm,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                InlineAddRowForm(
                    schema = schema,
                    tableColor = tableColor,
                    onCancel = { showInlineAddForm = false },
                    onSave = { newRow ->
                        rows = rows + newRow
                        showInlineAddForm = false
                    }
                )
            }

            // Resume indicator with inline stepper (no dialog needed)
            if (rows.isNotEmpty()) {
                ResumeIndicator(
                    nextRowIndex = nextRowIndex,
                    totalRows = rows.size,
                    onReset = { nextRowIndex = 0 },
                    onNextRowChange = { newIndex ->
                        nextRowIndex = newIndex.coerceIn(0, rows.size - 1)
                    }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (rows.isEmpty()) {
                Text(
                    "No rows. Tap \"Add Row\" to begin.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExecutionColors.textTertiary,
                    modifier = Modifier.padding(8.dp)
                )
            } else {
                // Column headers
                TableColumnHeaders(schema = schema, tableColor = tableColor)
                Spacer(modifier = Modifier.height(4.dp))

                // Rows
                rows.forEachIndexed { index, row ->
                    RuntimeTableRowItem(
                        row = row,
                        schema = schema,
                        index = index,
                        totalCount = rows.size,
                        isNextRow = index == nextRowIndex,
                        onEdit = {
                            editingRowIndex = index
                            showEditRowDialog = true
                        },
                        onDelete = {
                            rows = rows.toMutableList().apply { removeAt(index) }
                            if (index < nextRowIndex && nextRowIndex > 0) {
                                nextRowIndex--
                            } else if (index == nextRowIndex && nextRowIndex >= rows.size - 1) {
                                nextRowIndex = maxOf(0, rows.size - 2)
                            }
                        },
                        onMoveUp = {
                            if (index > 0) {
                                rows = rows.toMutableList().apply { add(index - 1, removeAt(index)) }
                            }
                        },
                        onMoveDown = {
                            if (index < rows.size - 1) {
                                rows = rows.toMutableList().apply { add(index + 1, removeAt(index)) }
                            }
                        }
                    )
                }
            }
        } // inner Column(padding)
    } // outer Column(styled)

    // Edit dialog — only for editing existing rows (tap a row to edit)
    if (showEditRowDialog) {
        RuntimeTableRowDialog(
            schema = schema,
            row = editingRowIndex?.let { rows.getOrNull(it) },
            onDismiss = {
                showEditRowDialog = false
                editingRowIndex = null
            },
            onConfirm = { updatedRow ->
                rows = rows.toMutableList().apply { set(editingRowIndex!!, updatedRow) }
                showEditRowDialog = false
                editingRowIndex = null
            }
        )
    }
}

// ============================================================================
// TABLE SUB-COMPONENTS
// ============================================================================

@Composable
private fun TableEmptySchemaCard(variableName: String, tableColor: androidx.compose.ui.graphics.Color) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, tableColor.copy(alpha = 0.12f), RoundedCornerShape(10.dp)),
        shape = RoundedCornerShape(10.dp),
        color = ExecutionColors.surface.copy(alpha = 0.5f)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.GridOn,
                contentDescription = null,
                tint = tableColor.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    variableName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tableColor
                )
                Text(
                    "No columns defined",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExecutionColors.textTertiary
                )
            }
        }
    }
}

@Composable
private fun TableHeader(
    variableName: String,
    tableColor: androidx.compose.ui.graphics.Color,
    isAddFormVisible: Boolean,
    onAddRowTap: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.GridOn,
                contentDescription = null,
                tint = tableColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                variableName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = tableColor
            )
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(
                    if (isAddFormVisible) ExecutionColors.textTertiary.copy(alpha = 0.10f)
                    else tableColor.copy(alpha = 0.12f)
                )
                .clickable(onClick = onAddRowTap)
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (isAddFormVisible) Icons.Default.Close else Icons.Default.Add,
                    contentDescription = null,
                    tint = if (isAddFormVisible) ExecutionColors.textTertiary else tableColor,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    if (isAddFormVisible) "Cancel" else "Add Row",
                    fontSize = 12.sp,
                    color = if (isAddFormVisible) ExecutionColors.textTertiary else tableColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

// ============================================================================
// INLINE ADD ROW FORM
// ============================================================================

/**
 * Inline form that slides in below the table header when "Add Row" is tapped.
 * Each column gets a compact label + input (TEXT = BasicTextField, DROPDOWN = ‹ cycle ›).
 * Stays within the visible area — no dialog / scroll required.
 */
@Composable
private fun InlineAddRowForm(
    schema: TableSchema,
    tableColor: androidx.compose.ui.graphics.Color,
    onCancel: () -> Unit,
    onSave: (TableRow) -> Unit
) {
    var values by remember { mutableStateOf(schema.columns.associate { it.id to "" }) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(tableColor.copy(alpha = 0.06f))
            .border(1.dp, tableColor.copy(alpha = 0.20f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "New Row",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = tableColor
        )

        schema.columns.forEach { column ->
            val value = values[column.id] ?: ""
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    column.name,
                    fontSize = 12.sp,
                    color = ExecutionColors.textSecondary,
                    modifier = Modifier.width(72.dp),
                    maxLines = 1
                )
                Spacer(Modifier.width(8.dp))
                when (column.type) {
                    TableColumnType.TEXT -> {
                        BasicTextField(
                            value = value,
                            onValueChange = { values = values + (column.id to it) },
                            textStyle = LocalTextStyle.current.copy(
                                color = ExecutionColors.textPrimary,
                                fontSize = 13.sp
                            ),
                            cursorBrush = SolidColor(tableColor),
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .background(ExecutionColors.inputBackground, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            decorationBox = { inner ->
                                Box {
                                    if (value.isEmpty()) {
                                        Text("Enter...", fontSize = 13.sp, color = ExecutionColors.textDisabled)
                                    }
                                    inner()
                                }
                            }
                        )
                    }
                    TableColumnType.DROPDOWN -> {
                        // Cycle through options with ‹ › buttons — no dropdown dialog needed
                        val options = column.options
                        val currentIdx = if (value.isEmpty()) 0 else options.indexOf(value).coerceAtLeast(0)
                        // Initialise value if empty
                        if (value.isEmpty() && options.isNotEmpty()) {
                            values = values + (column.id to options[0])
                        }
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(ExecutionColors.surfaceHigh)
                                    .clickable(enabled = options.size > 1) {
                                        val newIdx = if (currentIdx <= 0) options.size - 1 else currentIdx - 1
                                        values = values + (column.id to options[newIdx])
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.KeyboardArrowLeft, contentDescription = null,
                                    tint = ExecutionColors.textSecondary, modifier = Modifier.size(16.dp)
                                )
                            }
                            Text(
                                value.ifEmpty { options.firstOrNull() ?: "-" },
                                fontSize = 12.sp,
                                color = ExecutionColors.textPrimary,
                                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(ExecutionColors.surfaceHigh)
                                    .clickable(enabled = options.size > 1) {
                                        val newIdx = (currentIdx + 1) % options.size
                                        values = values + (column.id to options[newIdx])
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.KeyboardArrowRight, contentDescription = null,
                                    tint = ExecutionColors.textSecondary, modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Save / Cancel
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(ExecutionColors.textTertiary.copy(alpha = 0.08f))
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text("Cancel", fontSize = 12.sp, color = ExecutionColors.textTertiary)
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(tableColor.copy(alpha = 0.15f))
                    .clickable {
                        onSave(
                            TableRow(
                                id = java.util.UUID.randomUUID().toString(),
                                values = values
                            )
                        )
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text("Save Row", fontSize = 12.sp, color = tableColor, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

// ============================================================================
// RESUME INDICATOR — inline stepper replaces Jump dialog
// ============================================================================

@Composable
private fun ResumeIndicator(
    nextRowIndex: Int,
    totalRows: Int,
    onReset: () -> Unit,
    onNextRowChange: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .background(ExecutionColors.warningDim, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = null,
                tint = ExecutionColors.warning,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                "Next row",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = ExecutionColors.warning
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Reset — only when not already at row 1
            if (nextRowIndex > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(ExecutionColors.warning.copy(alpha = 0.15f))
                        .clickable(onClick = onReset)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text("↺", fontSize = 12.sp, color = ExecutionColors.warning, fontWeight = FontWeight.Bold)
                }
            }

            // ‹ [N / Total] ›  inline stepper
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(ExecutionColors.warning.copy(alpha = 0.10f))
                    .clickable(enabled = nextRowIndex > 0) { onNextRowChange(nextRowIndex - 1) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.KeyboardArrowLeft, contentDescription = "Previous row",
                    tint = if (nextRowIndex > 0) ExecutionColors.warning else ExecutionColors.textDisabled,
                    modifier = Modifier.size(14.dp)
                )
            }

            Text(
                "${nextRowIndex + 1} / $totalRows",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = ExecutionColors.warning,
                modifier = Modifier.widthIn(min = 36.dp),
                textAlign = TextAlign.Center
            )

            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(ExecutionColors.warning.copy(alpha = 0.10f))
                    .clickable(enabled = nextRowIndex < totalRows - 1) { onNextRowChange(nextRowIndex + 1) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.KeyboardArrowRight, contentDescription = "Next row",
                    tint = if (nextRowIndex < totalRows - 1) ExecutionColors.warning else ExecutionColors.textDisabled,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun TableColumnHeaders(schema: TableSchema, tableColor: androidx.compose.ui.graphics.Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tableColor.copy(alpha = 0.1f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            "#",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = tableColor,
            modifier = Modifier.width(24.dp)
        )
        schema.columns.forEach { column ->
            Text(
                column.name,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = tableColor,
                modifier = Modifier.weight(1f),
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.width(72.dp)) // Actions space
    }
}

// ============================================================================
// TABLE ROW ITEM
// ============================================================================

@Composable
internal fun RuntimeTableRowItem(
    row: TableRow,
    schema: TableSchema,
    index: Int,
    totalCount: Int,
    isNextRow: Boolean = false,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    val rowBackground = if (isNextRow) {
        ExecutionColors.warning.copy(alpha = 0.15f)
    } else {
        androidx.compose.ui.graphics.Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBackground, RoundedCornerShape(4.dp))
            .clickable(onClick = onEdit)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Row number with indicator for next row
        Row(
            modifier = Modifier.width(32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isNextRow) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "Next row",
                    tint = ExecutionColors.warning,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                "${index + 1}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (isNextRow) FontWeight.Bold else FontWeight.Normal,
                color = if (isNextRow) ExecutionColors.warning else ExecutionColors.textTertiary
            )
        }

        schema.columns.forEach { column ->
            val value = row.getValue(column.id)
            Text(
                value.ifEmpty { "-" },
                style = MaterialTheme.typography.bodySmall,
                color = if (value.isNotEmpty()) ExecutionColors.textPrimary else ExecutionColors.textTertiary,
                modifier = Modifier.weight(1f),
                maxLines = 1
            )
        }

        // Actions
        Row {
            IconButton(
                onClick = onMoveUp,
                enabled = index > 0,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    Icons.Default.KeyboardArrowUp,
                    contentDescription = "Move up",
                    tint = if (index > 0) ExecutionColors.textTertiary else ExecutionColors.textDisabled,
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(
                onClick = onMoveDown,
                enabled = index < totalCount - 1,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    contentDescription = "Move down",
                    tint = if (index < totalCount - 1) ExecutionColors.textTertiary else ExecutionColors.textDisabled,
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete",
                    tint = ExecutionColors.error,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

// ============================================================================
// TABLE ROW EDIT DIALOG
// ============================================================================

/**
 * Dialog for editing a table row's column values.
 * Uses Box+Surface pattern for overlay compatibility.
 */
@Composable
internal fun RuntimeTableRowDialog(
    schema: TableSchema,
    row: TableRow?,
    onDismiss: () -> Unit,
    onConfirm: (TableRow) -> Unit
) {
    val tableColor = ExecutionColors.VarType.table

    var values by remember {
        mutableStateOf(
            row?.values ?: schema.columns.associate { it.id to "" }
        )
    }

    // Track which dropdown is expanded (by column id)
    var expandedDropdownId by remember { mutableStateOf<String?>(null) }

    OverlayDialog(onDismiss = onDismiss, maxWidth = 340.dp, maxHeight = 500.dp) {
        Column(modifier = Modifier.padding(24.dp)) {
            // Title
            Text(
                if (row != null) "Edit Row" else "Add Row",
                style = MaterialTheme.typography.headlineSmall,
                color = ExecutionColors.textPrimary
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Content — scrollable
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                schema.columns.forEach { column ->
                    val value = values[column.id] ?: ""

                    when (column.type) {
                        TableColumnType.TEXT -> {
                            Text(
                                column.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = ExecutionColors.textSecondary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            BasicTextField(
                                value = value,
                                onValueChange = { newValue ->
                                    values = values + (column.id to newValue)
                                },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = ExecutionColors.textPrimary
                                ),
                                cursorBrush = SolidColor(tableColor),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ExecutionColors.surfaceHigh, RoundedCornerShape(8.dp))
                                    .padding(12.dp),
                                decorationBox = { innerTextField ->
                                    Box {
                                        if (value.isEmpty()) {
                                            Text(
                                                "Enter ${column.name}...",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = ExecutionColors.textDisabled
                                            )
                                        }
                                        innerTextField()
                                    }
                                }
                            )
                        }

                        TableColumnType.DROPDOWN -> {
                            val isExpanded = expandedDropdownId == column.id

                            Text(
                                column.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = ExecutionColors.textSecondary
                            )
                            Spacer(modifier = Modifier.height(4.dp))

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ExecutionColors.surfaceHigh, RoundedCornerShape(8.dp))
                            ) {
                                // Dropdown header
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            expandedDropdownId = if (isExpanded) null else column.id
                                        }
                                        .padding(12.dp)
                                ) {
                                    Text(
                                        value.ifEmpty { "Select..." },
                                        color = if (value.isEmpty()) ExecutionColors.textTertiary else ExecutionColors.textPrimary,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        if (isExpanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                                        contentDescription = null,
                                        tint = ExecutionColors.textTertiary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                // Inline options list
                                if (isExpanded) {
                                    HorizontalDivider(color = ExecutionColors.divider)
                                    column.options.forEach { option ->
                                        val isSelected = value == option
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    values = values + (column.id to option)
                                                    expandedDropdownId = null
                                                }
                                                .background(
                                                    if (isSelected) tableColor.copy(alpha = 0.2f)
                                                    else androidx.compose.ui.graphics.Color.Transparent
                                                )
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                        ) {
                                            Text(
                                                option,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = if (isSelected) tableColor else ExecutionColors.textPrimary,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (isSelected) {
                                                Icon(
                                                    Icons.Default.ChevronRight,
                                                    contentDescription = null,
                                                    tint = tableColor,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = ExecutionColors.textTertiary)
                }
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(
                    onClick = {
                        onConfirm(
                            TableRow(
                                id = row?.id ?: java.util.UUID.randomUUID().toString(),
                                values = values
                            )
                        )
                    }
                ) {
                    Text("Save", color = tableColor)
                }
            }
        }
    }
}

// ============================================================================
// TABLE SUMMARY CARD (RuntimeVariablePanel — FlowRow chip layout)
// ============================================================================

/**
 * Compact full-width card representing a TABLE variable in the FlowRow chip layout.
 * Tapping opens the full [RuntimeTableCard] in the table sub-panel.
 */
@Composable
internal fun TableSummaryCard(
    variable: MacroVariable,
    currentValue: String = "",
    nextRowIndex: Int,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rowCount = remember(currentValue, variable.tableRows) {
        if (currentValue.isNotEmpty()) {
            try {
                Json.decodeFromString<List<TableRow>>(currentValue).size
            } catch (_: Exception) {
                variable.tableRows.size
            }
        } else {
            variable.tableRows.size
        }
    }
    val displayNext = (nextRowIndex % rowCount.coerceAtLeast(1)) + 1
    val tableColor = ExecutionColors.VarType.table

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(tableColor.copy(alpha = 0.10f))
            .border(1.dp, tableColor.copy(alpha = 0.20f), RoundedCornerShape(10.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.GridOn,
            contentDescription = null,
            tint = tableColor,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            androidx.compose.material3.Text(
                text = variable.name,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = ExecutionColors.textPrimary
            )
            androidx.compose.material3.Text(
                text = "$rowCount rows · next $displayNext/$rowCount",
                fontSize = 11.sp,
                color = ExecutionColors.textTertiary
            )
        }
        Spacer(Modifier.width(8.dp))
        androidx.compose.material3.Text(
            text = "Open ›",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = tableColor
        )
    }
}
