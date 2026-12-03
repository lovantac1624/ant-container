package hieu9779.automate.feature.overlay.builder.screens.variables

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.OverlayConfirmDialog
import hieu9779.automate.feature.overlay.builder.components.OverlayInputDialog

private const val TAG = "GroupedVariableList"

/**
 * Data class representing a group with its variables
 */
data class VariableGroup(
    val name: String?, // null = Ungrouped
    val variables: List<MacroVariable>
)

/**
 * Grouped variable list with expand/collapse and reorder support
 */
@Composable
fun GroupedVariableList(
    variables: List<MacroVariable>,
    groupOrder: List<String>,
    modifier: Modifier = Modifier,
    onReorderVariable: (fromIndex: Int, toIndex: Int) -> Unit,
    onReorderGroup: (fromIndex: Int, toIndex: Int) -> Unit,
    onEditVariable: (MacroVariable) -> Unit,
    onDeleteVariable: (String) -> Unit,
    onRenameGroup: (oldName: String, newName: String) -> Unit,
    onDeleteGroup: (String) -> Unit, // Ungroup all variables in this group
    onFocusChange: (Boolean) -> Unit = {} // For enabling keyboard input in overlay
) {
    // Track expanded state for each group
    val expandedGroups = remember { mutableStateMapOf<String?, Boolean>().apply {
        put(null, true) // Ungrouped expanded by default
    }}
    
    // Dialog state - hoisted to avoid issues with LazyColumn
    var showRenameDialogFor by remember { mutableStateOf<String?>(null) }
    var showDeleteDialogFor by remember { mutableStateOf<String?>(null) }
    
    // Enable/disable keyboard input when dialogs show/hide
    LaunchedEffect(showRenameDialogFor) {
        onFocusChange(showRenameDialogFor != null)
    }
    
    // Build ordered groups - DON'T use remember here because we need items to recompose when groupOrder changes
    val groups = buildGroupedList(variables, groupOrder)
    
    // Log when groupOrder changes
    LaunchedEffect(groupOrder) {
        Log.d(TAG, "groupOrder changed: $groupOrder")
    }

    Box(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            groups.forEach { group ->
                val isExpanded = expandedGroups[group.name] ?: true
                
                // Group header - use only group.name as key (stable identifier)
                item(key = "group_header_${group.name ?: "ungrouped"}") {
                    // Calculate index inside composable to get fresh value on recomposition
                    val groupOrderIndex = if (group.name != null) {
                        groupOrder.indexOf(group.name)
                    } else -1
                    val isFirstNamedGroup = groupOrderIndex == 0
                    val isLastNamedGroup = groupOrderIndex == groupOrder.lastIndex
                    
                    Log.d(TAG, "Group: ${group.name}, groupOrderIndex: $groupOrderIndex, isFirst: $isFirstNamedGroup, isLast: $isLastNamedGroup")
                    
                    GroupHeader(
                        groupName = group.name,
                        variableCount = group.variables.size,
                        isExpanded = isExpanded,
                        isFirst = group.name == null || isFirstNamedGroup,
                        isLast = group.name == null || isLastNamedGroup,
                        onToggleExpand = { 
                            expandedGroups[group.name] = !isExpanded 
                        },
                        onMoveUp = { 
                            // Recalculate index at click time to ensure fresh value
                            val currentIndex = groupOrder.indexOf(group.name)
                            if (group.name != null && currentIndex > 0) {
                                onReorderGroup(currentIndex, currentIndex - 1)
                            }
                        },
                        onMoveDown = { 
                            // Recalculate index at click time to ensure fresh value
                            val currentIndex = groupOrder.indexOf(group.name)
                            if (group.name != null && currentIndex >= 0 && currentIndex < groupOrder.lastIndex) {
                                onReorderGroup(currentIndex, currentIndex + 1)
                            }
                        },
                        onRename = if (group.name != null) {
                            { showRenameDialogFor = group.name }
                        } else null,
                        onDelete = if (group.name != null) {
                            { showDeleteDialogFor = group.name }
                        } else null
                    )
                }
                
                // Variables in this group
                if (isExpanded) {
                    items(
                        items = group.variables,
                        key = { "var_${it.name}" }
                    ) { variable ->
                        val varIndex = variables.indexOf(variable)
                        val isFirstInGroup = group.variables.firstOrNull() == variable
                        val isLastInGroup = group.variables.lastOrNull() == variable
                        
                        VariableCard(
                            variable = variable,
                            isFirst = isFirstInGroup,
                            isLast = isLastInGroup,
                            onClick = { onEditVariable(variable) },
                            onDelete = { onDeleteVariable(variable.name) },
                            onMoveUp = { 
                                if (!isFirstInGroup && varIndex > 0) {
                                    onReorderVariable(varIndex, varIndex - 1)
                                }
                            },
                            onMoveDown = { 
                                if (!isLastInGroup && varIndex < variables.lastIndex) {
                                    onReorderVariable(varIndex, varIndex + 1)
                                }
                            },
                            modifier = Modifier.padding(start = 16.dp)
                        )
                    }
                }
            }
        }
        
        // Rename dialog - drawn on top of LazyColumn
        if (showRenameDialogFor != null) {
            OverlayInputDialog(
                title = "Rename Group",
                initialValue = showRenameDialogFor ?: "",
                label = "Group Name",
                onConfirm = { newName ->
                    showRenameDialogFor?.let { oldName ->
                        onRenameGroup(oldName, newName)
                    }
                    showRenameDialogFor = null
                },
                onDismiss = { showRenameDialogFor = null },
                confirmText = "Rename"
            )
        }
        
        // Delete confirmation dialog - drawn on top of LazyColumn
        if (showDeleteDialogFor != null) {
            OverlayConfirmDialog(
                title = "Delete Group?",
                text = { 
                    Text(
                        "Variables in this group will be moved to Ungrouped.",
                        color = Color.White.copy(alpha = 0.7f)
                    ) 
                },
                onConfirm = {
                    showDeleteDialogFor?.let { groupName ->
                        onDeleteGroup(groupName)
                    }
                    showDeleteDialogFor = null
                },
                onDismiss = { showDeleteDialogFor = null },
                confirmText = "Delete",
                confirmColor = Color(0xFFEF4444)
            )
        }
    }
}

/**
 * Build grouped list from variables and group order
 */
private fun buildGroupedList(
    variables: List<MacroVariable>,
    groupOrder: List<String>
): List<VariableGroup> {
    val result = mutableListOf<VariableGroup>()
    
    // Ungrouped first
    val ungrouped = variables.filter { it.group == null }
    if (ungrouped.isNotEmpty()) {
        result.add(VariableGroup(null, ungrouped))
    }
    
    // Then ordered groups
    val variablesByGroup = variables.filter { it.group != null }.groupBy { it.group }
    
    // Add groups in order
    for (groupName in groupOrder) {
        val groupVars = variablesByGroup[groupName]
        if (groupVars != null) {
            result.add(VariableGroup(groupName, groupVars))
        }
    }
    
    // Add any groups not in groupOrder (backward compatibility)
    val orderedGroupNames = groupOrder.toSet()
    variablesByGroup.forEach { (name, vars) ->
        if (name != null && name !in orderedGroupNames) {
            result.add(VariableGroup(name, vars))
        }
    }
    
    return result
}

/**
 * Group header with expand/collapse and actions
 */
@Composable
private fun GroupHeader(
    groupName: String?,
    variableCount: Int,
    isExpanded: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onToggleExpand: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRename: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    val headerColor = if (groupName != null) Color(0xFF10B981) else Color.White.copy(alpha = 0.5f)
    val bgColor = Color(0xFF1E1E35)
    
    var showMenu by remember { mutableStateOf(false) }
    
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleExpand() }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Expand/Collapse icon
            Icon(
                imageVector = if (isExpanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                tint = headerColor,
                modifier = Modifier.size(24.dp)
            )
            
            // Folder icon
            Icon(
                imageVector = if (groupName != null) Icons.Default.Folder else Icons.Default.FolderOff,
                contentDescription = null,
                tint = headerColor,
                modifier = Modifier.size(20.dp)
            )
            
            Spacer(Modifier.width(8.dp))
            
            // Group name
            Text(
                text = groupName ?: "Ungrouped",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = headerColor,
                modifier = Modifier.weight(1f)
            )
            
            // Variable count badge
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = headerColor.copy(alpha = 0.15f)
            ) {
                Text(
                    text = "$variableCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = headerColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            
            // Actions for named groups
            if (groupName != null) {
                // Up/Down buttons
                IconButton(
                    onClick = onMoveUp,
                    enabled = !isFirst,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowUp,
                        contentDescription = "Move up",
                        tint = if (isFirst) Color.White.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = !isLast,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "Move down",
                        tint = if (isLast) Color.White.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                
                // More menu
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "More",
                            tint = Color.White.copy(alpha = 0.6f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Rename Group") },
                            onClick = {
                                showMenu = false
                                onRename?.invoke()
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Edit, contentDescription = null)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Group", color = Color(0xFFEF4444)) },
                            onClick = {
                                showMenu = false
                                onDelete?.invoke()
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFEF4444))
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Variable card (simplified, without group reorder buttons)
 */
@Composable
private fun VariableCard(
    variable: MacroVariable,
    isFirst: Boolean,
    isLast: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier
) {
    val typeColor = when (variable.type) {
        VariableType.STRING -> Color(0xFF3B82F6)
        VariableType.NUMBER -> Color(0xFF10B981)
        VariableType.BOOLEAN -> Color(0xFF8B5CF6)
        VariableType.DROPDOWN -> Color(0xFFF59E0B)
        VariableType.COORDINATE -> Color(0xFF06B6D4)
        VariableType.TABLE -> Color(0xFFEC4899)
        VariableType.OBJECT -> Color(0xFF6366F1)
    }
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = itemBackground,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Up/Down buttons
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = !isFirst,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowUp,
                        contentDescription = "Move up",
                        tint = if (isFirst) Color.White.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = !isLast,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "Move down",
                        tint = if (isLast) Color.White.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            
            Spacer(Modifier.width(4.dp))
            
            // Type indicator
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(typeColor.copy(alpha = 0.15f), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when (variable.type) {
                        VariableType.STRING -> Icons.Default.TextFields
                        VariableType.NUMBER -> Icons.Default.Tag
                        VariableType.BOOLEAN -> Icons.Default.ToggleOn
                        VariableType.DROPDOWN -> Icons.AutoMirrored.Filled.List
                        VariableType.COORDINATE -> Icons.Default.GpsFixed
                        VariableType.TABLE -> Icons.Default.GridOn
                        VariableType.OBJECT -> Icons.Default.DataObject
                    },
                    contentDescription = null,
                    tint = typeColor,
                    modifier = Modifier.size(18.dp)
                )
            }
            
            Spacer(Modifier.width(10.dp))
            
            // Variable info
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    variable.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor
                )
                Text(
                    text = when (variable.type) {
                        VariableType.DROPDOWN -> "= ${variable.initialValue}"
                        VariableType.BOOLEAN -> if (variable.initialValue.lowercase() == "true") "✓ true" else "✗ false"
                        VariableType.COORDINATE -> if (variable.initialValue == "EMPTY") "EMPTY" else "(${variable.initialValue})"
                        else -> "= ${variable.initialValue}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 1
                )
            }
            
            // Delete button
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete",
                    tint = Color(0xFFEF4444).copy(alpha = 0.6f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
