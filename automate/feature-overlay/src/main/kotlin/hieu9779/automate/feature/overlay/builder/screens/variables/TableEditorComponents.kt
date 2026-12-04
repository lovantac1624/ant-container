package hieu9779.automate.feature.overlay.builder.screens.variables

import hieu9779.automate.core.ui.components.dialogs.HostedAlertDialog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.TableColumn
import hieu9779.automate.core.domain.model.TableColumnType
import hieu9779.automate.core.domain.model.TableRow
import hieu9779.automate.core.domain.model.TableSchema
import hieu9779.automate.feature.overlay.builder.components.GlassTextField
import hieu9779.automate.feature.overlay.builder.components.GradientActionButton
import java.util.UUID

// Colors
private val tableColor = Color(0xFFEC4899) // Pink for TABLE
private val textColor = Color.White.copy(alpha = 0.9f)
private val subtitleColor = Color.White.copy(alpha = 0.6f)
private val sectionBackground = Color(0xFF252540)
private val resumeColor = Color(0xFFF59E0B) // Amber for resume indicator

/**
 * Main TABLE value editor composable.
 * Manages both schema (columns), data (rows), and auto-resume cursor.
 */
@Composable
fun TableValueEditor(
    schema: TableSchema,
    rows: List<TableRow>,
    tableNextRow: Int = 0,
    onSchemaChange: (TableSchema) -> Unit,
    onRowsChange: (List<TableRow>) -> Unit,
    onTableNextRowChange: (Int) -> Unit = {},
    onFocusChange: (Boolean) -> Unit
) {
    var showColumnDialog by remember { mutableStateOf(false) }
    var editingColumn by remember { mutableStateOf<TableColumn?>(null) }
    var showRowDialog by remember { mutableStateOf(false) }
    var editingRowIndex by remember { mutableStateOf<Int?>(null) }
    
    Column(modifier = Modifier.fillMaxWidth()) {
        // Schema Section
        TableSchemaEditor(
            schema = schema,
            onSchemaChange = { newSchema ->
                onSchemaChange(newSchema)
                // Update rows to match new schema
                val updatedRows = rows.map { row ->
                    row.filterBySchema(newSchema)
                }
                onRowsChange(updatedRows)
            },
            onAddColumn = { showColumnDialog = true },
            onEditColumn = { column -> 
                editingColumn = column
                showColumnDialog = true
            }
        )
        
        Spacer(modifier = Modifier.height(16.dp))
        
        // Data Section
        if (schema.columns.isNotEmpty()) {
            TableDataEditor(
                schema = schema,
                rows = rows,
                tableNextRow = tableNextRow,
                onRowsChange = onRowsChange,
                onTableNextRowChange = onTableNextRowChange,
                onAddRow = { showRowDialog = true },
                onEditRow = { index ->
                    editingRowIndex = index
                    showRowDialog = true
                },
                onFocusChange = onFocusChange
            )
        } else {
            // Show hint to add columns first
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = tableColor.copy(alpha = 0.1f)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Default.GridOn,
                        contentDescription = null,
                        tint = tableColor.copy(alpha = 0.5f),
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Add columns first to define your table structure",
                        style = MaterialTheme.typography.bodyMedium,
                        color = subtitleColor
                    )
                }
            }
        }
    }
    
    // Column Dialog
    if (showColumnDialog) {
        ColumnEditorDialog(
            column = editingColumn,
            existingColumnNames = schema.columns.map { it.name },
            onDismiss = { 
                showColumnDialog = false
                editingColumn = null
            },
            onConfirm = { column ->
                val newColumns = if (editingColumn != null) {
                    schema.columns.map { if (it.id == editingColumn!!.id) column else it }
                } else {
                    schema.columns + column
                }
                onSchemaChange(TableSchema(newColumns))
                showColumnDialog = false
                editingColumn = null
            },
            onFocusChange = onFocusChange
        )
    }
    
    // Row Dialog
    if (showRowDialog) {
        RowEditorDialog(
            schema = schema,
            row = editingRowIndex?.let { rows.getOrNull(it) },
            onDismiss = { 
                showRowDialog = false
                editingRowIndex = null
            },
            onConfirm = { row ->
                val newRows = if (editingRowIndex != null) {
                    rows.toMutableList().apply { set(editingRowIndex!!, row) }
                } else {
                    rows + row
                }
                onRowsChange(newRows)
                showRowDialog = false
                editingRowIndex = null
            },
            onFocusChange = onFocusChange
        )
    }
}

/**
 * Schema editor for managing table columns.
 */
@Composable
fun TableSchemaEditor(
    schema: TableSchema,
    onSchemaChange: (TableSchema) -> Unit,
    onAddColumn: () -> Unit,
    onEditColumn: (TableColumn) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Columns",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = subtitleColor
            )
            TextButton(
                onClick = onAddColumn,
                colors = ButtonDefaults.textButtonColors(contentColor = tableColor)
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Column")
            }
        }
        
        Spacer(modifier = Modifier.height(8.dp))
        
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = sectionBackground,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (schema.columns.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No columns defined",
                        style = MaterialTheme.typography.bodyMedium,
                        color = subtitleColor
                    )
                }
            } else {
                Column(modifier = Modifier.padding(8.dp)) {
                    schema.columns.forEachIndexed { index, column ->
                        ColumnItem(
                            column = column,
                            index = index,
                            totalCount = schema.columns.size,
                            onEdit = { onEditColumn(column) },
                            onDelete = {
                                val newColumns = schema.columns.toMutableList().apply { removeAt(index) }
                                onSchemaChange(TableSchema(newColumns))
                            },
                            onMoveUp = {
                                if (index > 0) {
                                    val newColumns = schema.columns.toMutableList().apply {
                                        add(index - 1, removeAt(index))
                                    }
                                    onSchemaChange(TableSchema(newColumns))
                                }
                            },
                            onMoveDown = {
                                if (index < schema.columns.size - 1) {
                                    val newColumns = schema.columns.toMutableList().apply {
                                        add(index + 1, removeAt(index))
                                    }
                                    onSchemaChange(TableSchema(newColumns))
                                }
                            }
                        )
                        
                        if (index < schema.columns.size - 1) {
                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.1f),
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Single column item in schema editor.
 */
@Composable
private fun ColumnItem(
    column: TableColumn,
    index: Int,
    totalCount: Int,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Column index
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(tableColor.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "${index + 1}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = tableColor
            )
        }
        
        Spacer(modifier = Modifier.width(12.dp))
        
        // Column info
        Column(modifier = Modifier.weight(1f)) {
            Text(
                column.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = textColor
            )
            Text(
                when (column.type) {
                    TableColumnType.TEXT -> "Text"
                    TableColumnType.DROPDOWN -> "Dropdown (${column.options.size} options)"
                },
                style = MaterialTheme.typography.bodySmall,
                color = subtitleColor
            )
        }
        
        // Reorder buttons
        Column {
            IconButton(
                onClick = onMoveUp,
                enabled = index > 0,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    Icons.Default.KeyboardArrowUp,
                    contentDescription = "Move up",
                    tint = if (index > 0) subtitleColor else subtitleColor.copy(alpha = 0.3f),
                    modifier = Modifier.size(18.dp)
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
                    tint = if (index < totalCount - 1) subtitleColor else subtitleColor.copy(alpha = 0.3f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        
        // Delete button
        IconButton(
            onClick = onDelete,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                Icons.Default.Delete,
                contentDescription = "Delete",
                tint = Color(0xFFEF4444),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Data editor for managing table rows with auto-resume support.
 */
@Composable
fun TableDataEditor(
    schema: TableSchema,
    rows: List<TableRow>,
    tableNextRow: Int = 0,
    onRowsChange: (List<TableRow>) -> Unit,
    onTableNextRowChange: (Int) -> Unit = {},
    onAddRow: () -> Unit,
    onEditRow: (Int) -> Unit,
    onFocusChange: (Boolean) -> Unit = {}
) {
    var showJumpDialog by remember { mutableStateOf(false) }
    
    Column(modifier = Modifier.fillMaxWidth()) {
        // Header row with resume indicator
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Rows (${rows.size})",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = subtitleColor
            )
            TextButton(
                onClick = onAddRow,
                colors = ButtonDefaults.textButtonColors(contentColor = tableColor)
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Row")
            }
        }
        
        // Resume indicator (only show if not starting from row 1)
        if (tableNextRow > 0 && rows.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            TableResumeIndicator(
                tableNextRow = tableNextRow,
                totalRows = rows.size,
                onReset = { onTableNextRowChange(0) },
                onJumpTo = { showJumpDialog = true }
            )
        }
        
        Spacer(modifier = Modifier.height(8.dp))
        
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = sectionBackground,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (rows.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No rows added",
                        style = MaterialTheme.typography.bodyMedium,
                        color = subtitleColor
                    )
                }
            } else {
                Column(modifier = Modifier.padding(8.dp)) {
                    // Table header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(8.dp)
                    ) {
                        // Row number header
                        Box(
                            modifier = Modifier.width(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "#",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = subtitleColor
                            )
                        }
                        
                        // Column headers
                        schema.columns.forEach { column ->
                            Box(
                                modifier = Modifier.width(100.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    column.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = tableColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        
                        // Actions header
                        Box(modifier = Modifier.width(100.dp))
                    }
                    
                    HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                    
                    // Table rows
                    rows.forEachIndexed { index, row ->
                        RowItem(
                            row = row,
                            schema = schema,
                            index = index,
                            totalCount = rows.size,
                            isNextRow = index == tableNextRow,
                            onEdit = { onEditRow(index) },
                            onDelete = {
                                onRowsChange(rows.toMutableList().apply { removeAt(index) })
                                // Adjust tableNextRow if we deleted a row before or at the cursor
                                if (index < tableNextRow) {
                                    onTableNextRowChange((tableNextRow - 1).coerceAtLeast(0))
                                } else if (index == tableNextRow && tableNextRow >= rows.size - 1) {
                                    onTableNextRowChange((rows.size - 2).coerceAtLeast(0))
                                }
                            },
                            onMoveUp = {
                                if (index > 0) {
                                    val newRows = rows.toMutableList().apply {
                                        add(index - 1, removeAt(index))
                                    }
                                    onRowsChange(newRows)
                                }
                            },
                            onMoveDown = {
                                if (index < rows.size - 1) {
                                    val newRows = rows.toMutableList().apply {
                                        add(index + 1, removeAt(index))
                                    }
                                    onRowsChange(newRows)
                                }
                            }
                        )
                        
                        if (index < rows.size - 1) {
                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.05f),
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
    
    // Jump to row dialog
    if (showJumpDialog) {
        JumpToRowDialog(
            currentRow = tableNextRow,
            maxRow = rows.size - 1,
            onDismiss = { showJumpDialog = false },
            onConfirm = { newRow ->
                onTableNextRowChange(newRow)
                showJumpDialog = false
            },
            onFocusChange = onFocusChange
        )
    }
}

/**
 * Single row item in data editor with optional highlighting for next row to execute.
 */
@Composable
private fun RowItem(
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
    val backgroundColor = if (isNextRow) resumeColor.copy(alpha = 0.15f) else Color.Transparent
    val rowNumberColor = if (isNextRow) resumeColor else subtitleColor
    
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor)
            .horizontalScroll(rememberScrollState())
            .clickable(onClick = onEdit)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Row number with indicator for next row
        Box(
            modifier = Modifier.width(32.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isNextRow) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "Next row",
                        tint = resumeColor,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = rowNumberColor
                    )
                }
            } else {
                Text(
                    "${index + 1}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = rowNumberColor
                )
            }
        }
        
        // Column values
        schema.columns.forEach { column ->
            val value = row.getValue(column.id)
            Box(
                modifier = Modifier.width(100.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    value.ifEmpty { "-" },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (value.isNotEmpty()) textColor else subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        
        // Actions
        Row(
            modifier = Modifier.width(100.dp),
            horizontalArrangement = Arrangement.End
        ) {
            // Reorder buttons
            IconButton(
                onClick = onMoveUp,
                enabled = index > 0,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    Icons.Default.KeyboardArrowUp,
                    contentDescription = "Move up",
                    tint = if (index > 0) subtitleColor else subtitleColor.copy(alpha = 0.3f),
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
                    tint = if (index < totalCount - 1) subtitleColor else subtitleColor.copy(alpha = 0.3f),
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
                    tint = Color(0xFFEF4444),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * Dialog for adding/editing a column.
 * Uses Box+Surface pattern for overlay compatibility (no AlertDialog).
 */
@Composable
fun ColumnEditorDialog(
    column: TableColumn?,
    existingColumnNames: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (TableColumn) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    var name by remember { mutableStateOf(column?.name ?: "") }
    var type by remember { mutableStateOf(column?.type ?: TableColumnType.TEXT) }
    var options by remember { mutableStateOf(column?.options ?: emptyList()) }
    var newOption by remember { mutableStateOf("") }
    
    val isEditing = column != null
    val nameError = name.isNotBlank() && 
        name != column?.name && 
        name in existingColumnNames
    
    val canSave = name.isNotBlank() && !nameError && 
        (type != TableColumnType.DROPDOWN || options.isNotEmpty())
    
    // Overlay-compatible dialog using Box + Surface
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF1A1A2E),
            tonalElevation = 6.dp,
            modifier = Modifier
                .widthIn(max = 340.dp)
                .heightIn(max = 500.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { } // Consume clicks
                )
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Title
                Text(
                    if (isEditing) "Edit Column" else "Add Column",
                    style = MaterialTheme.typography.headlineSmall,
                    color = textColor
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // Column name
                GlassTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = "Column Name",
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { onFocusChange(it.isFocused) }
                )
                
                if (nameError) {
                    Text(
                        "Column name already exists",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFEF4444),
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // Column type
                Text(
                    "Type",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = subtitleColor
                )
                Spacer(modifier = Modifier.height(8.dp))
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TableColumnType.entries.forEach { columnType ->
                        val isSelected = type == columnType
                        Surface(
                            onClick = { type = columnType },
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) tableColor.copy(alpha = 0.2f) else sectionBackground,
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (isSelected) Modifier.border(
                                        1.dp,
                                        tableColor.copy(alpha = 0.5f),
                                        RoundedCornerShape(8.dp)
                                    ) else Modifier
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    when (columnType) {
                                        TableColumnType.TEXT -> Icons.Default.TextFields
                                        TableColumnType.DROPDOWN -> Icons.Default.ArrowDropDown
                                    },
                                    contentDescription = null,
                                    tint = if (isSelected) tableColor else subtitleColor,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    when (columnType) {
                                        TableColumnType.TEXT -> "Text"
                                        TableColumnType.DROPDOWN -> "Dropdown"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) tableColor else subtitleColor
                                )
                            }
                        }
                    }
                }
                
                // Dropdown options (if DROPDOWN type)
                if (type == TableColumnType.DROPDOWN) {
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Text(
                        "Options",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = subtitleColor
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = sectionBackground,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            options.forEachIndexed { index, option ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(4.dp)
                                ) {
                                    Text(
                                        "${index + 1}.",
                                        color = subtitleColor,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.width(24.dp)
                                    )
                                    Text(
                                        option,
                                        color = textColor,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { 
                                            options = options.toMutableList().apply { removeAt(index) }
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Remove",
                                            tint = Color(0xFFEF4444),
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                            
                            if (options.isNotEmpty()) {
                                HorizontalDivider(
                                    color = Color.White.copy(alpha = 0.1f),
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            }
                            
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GlassTextField(
                                    value = newOption,
                                    onValueChange = { newOption = it },
                                    label = "New option",
                                    modifier = Modifier
                                        .weight(1f)
                                        .onFocusChanged { onFocusChange(it.isFocused) }
                                )
                                IconButton(
                                    onClick = {
                                        if (newOption.isNotBlank() && newOption !in options) {
                                            options = options + newOption
                                            newOption = ""
                                        }
                                    }
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = "Add option",
                                        tint = Color(0xFF10B981)
                                    )
                                }
                            }
                        }
                    }
                }
                
                Spacer(modifier = Modifier.height(24.dp))
                
                // Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = subtitleColor)
                    }
                    TextButton(
                        onClick = {
                            if (canSave) {
                                val newColumn = TableColumn(
                                    id = column?.id ?: UUID.randomUUID().toString(),
                                    name = name,
                                    type = type,
                                    options = if (type == TableColumnType.DROPDOWN) options else emptyList()
                                )
                                onConfirm(newColumn)
                            }
                        },
                        enabled = canSave
                    ) {
                        Text(
                            "Save", 
                            color = if (canSave) tableColor else tableColor.copy(alpha = 0.4f)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dialog for adding/editing a row.
 * Uses Box+Surface pattern for overlay compatibility (no AlertDialog).
 */
@Composable
fun RowEditorDialog(
    schema: TableSchema,
    row: TableRow?,
    onDismiss: () -> Unit,
    onConfirm: (TableRow) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    var values by remember { 
        mutableStateOf(
            row?.values ?: schema.columns.associate { it.id to "" }
        )
    }
    
    // Overlay-compatible dialog using Box + Surface
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF1A1A2E),
            tonalElevation = 6.dp,
            modifier = Modifier
                .widthIn(max = 340.dp)
                .heightIn(max = 500.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { } // Consume clicks
                )
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Title
                Text(
                    if (row != null) "Edit Row" else "Add Row",
                    style = MaterialTheme.typography.headlineSmall,
                    color = textColor
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // Column fields
                schema.columns.forEach { column ->
                    val value = values[column.id] ?: ""
                    
                    when (column.type) {
                        TableColumnType.TEXT -> {
                            GlassTextField(
                                value = value,
                                onValueChange = { newValue ->
                                    values = values + (column.id to newValue)
                                },
                                label = column.name,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { onFocusChange(it.isFocused) }
                            )
                        }
                        
                        TableColumnType.DROPDOWN -> {
                            var expanded by remember { mutableStateOf(false) }
                            
                            Text(
                                column.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = subtitleColor
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = sectionBackground,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    // Selected value row
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { expanded = !expanded }
                                            .padding(12.dp)
                                    ) {
                                        Text(
                                            value.ifEmpty { "Select..." },
                                            color = if (value.isEmpty()) subtitleColor else textColor,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.ArrowDropDown,
                                            contentDescription = null,
                                            tint = subtitleColor
                                        )
                                    }
                                    
                                    // Inline options list (no DropdownMenu - avoids Dialog)
                                    if (expanded) {
                                        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                                        column.options.forEach { option ->
                                            val isSelected = value == option
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        values = values + (column.id to option)
                                                        expanded = false
                                                    }
                                                    .background(
                                                        if (isSelected) tableColor.copy(alpha = 0.15f) 
                                                        else Color.Transparent
                                                    )
                                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                            ) {
                                                Text(
                                                    option,
                                                    color = if (isSelected) tableColor else textColor,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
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
                
                Spacer(modifier = Modifier.height(12.dp))
                
                // Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = subtitleColor)
                    }
                    TextButton(
                        onClick = {
                            onConfirm(TableRow(
                                id = row?.id ?: UUID.randomUUID().toString(),
                                values = values
                            ))
                        }
                    ) {
                        Text("Save", color = tableColor)
                    }
                }
            }
        }
    }
}

/**
 * Resume indicator showing current progress and providing reset/jump controls.
 */
@Composable
fun TableResumeIndicator(
    tableNextRow: Int,
    totalRows: Int,
    onReset: () -> Unit,
    onJumpTo: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = resumeColor.copy(alpha = 0.1f)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = resumeColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        "Next row: ${tableNextRow + 1} / $totalRows",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = resumeColor
                    )
                    Text(
                        "Will resume from this row on next run",
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor
                    )
                }
            }
            
            Row {
                // Jump to button
                IconButton(
                    onClick = onJumpTo,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = "Jump to row",
                        tint = resumeColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
                
                // Reset button
                IconButton(
                    onClick = onReset,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "Reset to row 1",
                        tint = resumeColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * Dialog for jumping to a specific row.
 */
@Composable
fun JumpToRowDialog(
    currentRow: Int,
    maxRow: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    // Display as 1-indexed
    var inputValue by remember { mutableStateOf((currentRow + 1).toString()) }
    var isError by remember { mutableStateOf(false) }
    
    HostedAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = sectionBackground,
        title = {
            Text(
                "Jump to Row",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = textColor
            )
        },
        text = {
            Column {
                Text(
                    "Enter row number (1 - ${maxRow + 1})",
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = inputValue,
                    onValueChange = { newValue ->
                        inputValue = newValue
                        val num = newValue.toIntOrNull()
                        isError = num == null || num < 1 || num > maxRow + 1
                    },
                    label = { Text("Row number") },
                    isError = isError,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = resumeColor,
                        unfocusedBorderColor = subtitleColor,
                        focusedLabelColor = resumeColor,
                        unfocusedLabelColor = subtitleColor,
                        cursorColor = resumeColor,
                        focusedTextColor = textColor,
                        unfocusedTextColor = textColor
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { onFocusChange(it.isFocused) }
                )
                if (isError) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Please enter a number between 1 and ${maxRow + 1}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFEF4444)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val num = inputValue.toIntOrNull()
                    if (num != null && num >= 1 && num <= maxRow + 1) {
                        onConfirm(num - 1) // Convert back to 0-indexed
                    }
                },
                enabled = !isError && inputValue.isNotEmpty()
            ) {
                Text("Jump", color = if (!isError && inputValue.isNotEmpty()) resumeColor else subtitleColor)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = subtitleColor)
            }
        }
    )
}
