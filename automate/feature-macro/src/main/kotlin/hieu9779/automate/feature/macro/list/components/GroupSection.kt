package hieu9779.automate.feature.macro.list.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroGroup

@Composable
fun GroupHeader(
    group: MacroGroup?,  // null = Uncategorized
    macroCount: Int,
    isExpanded: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    hasUpdate: Boolean = false,
    onToggleExpand: () -> Unit,
    onUpdateClick: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onPublish: (() -> Unit)? = null,  // Publish to Gallery (local groups only)
    onPublishUpdate: (() -> Unit)? = null,  // Publish update (published groups only)
    onViewTemplates: (() -> Unit)? = null,  // View templates for this group
    onRunGroup: (() -> Unit)? = null,  // Run group's main macro (imported groups only)
    onResetPublishState: (() -> Unit)? = null,  // Debug: Reset publish state
    onConfigureThreshold: (() -> Unit)? = null,  // Configure threshold override (imported groups only)
    onConfigureExtraDelay: (() -> Unit)? = null,  // Configure extra post delay (imported groups only)
    onDeleteImportedGroup: (() -> Unit)? = null,  // Delete imported group
    modifier: Modifier = Modifier
) {
    var showMenu by remember { mutableStateOf(false) }
    val isImported = group?.isImported == true
    
    // Different colors for imported vs local groups
    val surfaceColor = if (isImported) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    }
    
    val borderModifier = if (isImported) {
        Modifier.border(
            width = 1.5.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                )
            ),
            shape = RoundedCornerShape(8.dp)
        )
    } else {
        Modifier
    }
    
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(borderModifier)
            .clickable(onClick = onToggleExpand),
        color = surfaceColor,
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Expand/Collapse indicator
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                modifier = Modifier
                    .size(24.dp)
                    .rotate(if (isExpanded) 0f else -90f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            Spacer(modifier = Modifier.width(8.dp))
            
            // Group icon with import indicator
            Box {
                if (group != null) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                if (isImported) {
                                    Brush.linearGradient(
                                        colors = listOf(
                                            GroupColors.toComposeColor(group.color),
                                            MaterialTheme.colorScheme.primary
                                        )
                                    )
                                } else {
                                    Brush.linearGradient(
                                        colors = listOf(
                                            GroupColors.toComposeColor(group.color),
                                            GroupColors.toComposeColor(group.color).copy(alpha = 0.8f)
                                        )
                                    )
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = GroupIcons.getIcon(group.icon),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    
                    // Imported badge overlay
                    if (isImported) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .align(Alignment.BottomEnd)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDownload,
                                contentDescription = "Imported",
                                tint = Color.White,
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    }
                } else {
                    // Uncategorized icon
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.outline),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Inbox,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            
            Spacer(modifier = Modifier.width(12.dp))
            
            // Group name
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group?.name ?: "Uncategorized",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                
                // Imported badge - show for imported groups
                if (isImported) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Imported" + (group?.sourceAuthorName?.let { " from $it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            
            // Update available badge — icon-only to save space
            if (hasUpdate && onUpdateClick != null) {
                Surface(
                    onClick = onUpdateClick,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdateAlt,
                            contentDescription = "Update available",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
                
                Spacer(modifier = Modifier.width(4.dp))
            }
            
            // Macro count badge
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Text(
                    text = macroCount.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            
            // Run button - compact icon for imported groups with main macro
            if (group?.isImported == true && group.mainMacroId != null && onRunGroup != null) {
                Spacer(modifier = Modifier.width(4.dp))
                Surface(
                    onClick = onRunGroup,
                    shape = CircleShape,
                    color = Color(0xFF22C55E),
                    modifier = Modifier.size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Run group",
                            modifier = Modifier.size(16.dp),
                            tint = Color.White
                        )
                    }
                }
            }
            
            // Options menu (only for actual groups, not Uncategorized)
            if (group != null) {
                Spacer(modifier = Modifier.width(4.dp))
                
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Group options",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        // Edit - only for local groups (not imported)
                        if (group.canEdit && onEdit != null) {
                            DropdownMenuItem(
                                text = { Text("Edit") },
                                onClick = {
                                    showMenu = false
                                    onEdit()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Edit, contentDescription = null)
                                }
                            )
                        }
                        // Configure Threshold - only for imported groups
                        if (group.isImported && onConfigureThreshold != null) {
                            DropdownMenuItem(
                                text = { Text("Configure Threshold") },
                                onClick = {
                                    showMenu = false
                                    onConfigureThreshold()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Tune, contentDescription = null)
                                }
                            )
                        }
                        // Configure Extra Delay - only for imported groups
                        if (group.isImported && onConfigureExtraDelay != null) {
                            DropdownMenuItem(
                                text = { Text("Configure Extra Delay") },
                                onClick = {
                                    showMenu = false
                                    onConfigureExtraDelay()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Timer, contentDescription = null)
                                }
                            )
                        }
                        if (!isFirst && onMoveUp != null) {
                            DropdownMenuItem(
                                text = { Text("Move Up") },
                                onClick = {
                                    showMenu = false
                                    onMoveUp()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = null)
                                }
                            )
                        }
                        if (!isLast && onMoveDown != null) {
                            DropdownMenuItem(
                                text = { Text("Move Down") },
                                onClick = {
                                    showMenu = false
                                    onMoveDown()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = null)
                                }
                            )
                        }
                        // View Templates - show templates for this group (only for local/published groups, not imported)
                        if (group.isImported != true && onViewTemplates != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("View Templates") },
                                onClick = {
                                    showMenu = false
                                    onViewTemplates()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.CropFree, contentDescription = null)
                                }
                            )
                        }
                        // Publish to Gallery - only for local groups (not imported, not already published)
                        if (group.isLocal && !group.isPublished && onPublish != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Publish to Gallery") },
                                onClick = {
                                    showMenu = false
                                    onPublish()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Share, contentDescription = null)
                                }
                            )
                        }
                        // Publish Update - only for published groups
                        if (group.isPublished && onPublishUpdate != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Publish Update") },
                                onClick = {
                                    showMenu = false
                                    onPublishUpdate()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.CloudUpload, contentDescription = null)
                                }
                            )
                        }
                        // Run Group - only for imported groups with main_macro_id
                        if (group.isImported && group.mainMacroId != null && onRunGroup != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Run Group") },
                                onClick = {
                                    showMenu = false
                                    onRunGroup()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                }
                            )
                        }
                        // Delete imported group
                        if (group.isImported && onDeleteImportedGroup != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { 
                                    Text(
                                        "Delete",
                                        color = MaterialTheme.colorScheme.error
                                    ) 
                                },
                                onClick = {
                                    showMenu = false
                                    onDeleteImportedGroup()
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Delete, 
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            )
                        }
                        // Debug: Reset publish state - only for published local groups
                        if (group.isPublished && !group.isImported && onResetPublishState != null) {
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { 
                                    Text(
                                        "🔧 Reset Publish State",
                                        color = MaterialTheme.colorScheme.error
                                    ) 
                                },
                                onClick = {
                                    showMenu = false
                                    onResetPublishState()
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GroupSection(
    group: MacroGroup?,  // null = Uncategorized
    macros: List<Macro>,
    isExpanded: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    hasUpdate: Boolean = false,
    onToggleExpand: () -> Unit,
    onUpdateClick: (() -> Unit)? = null,
    onEditGroup: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onPublishGroup: (() -> Unit)? = null,  // Publish to Gallery (local groups only)
    onPublishUpdate: (() -> Unit)? = null,  // Publish update (published groups)
    onViewTemplates: (() -> Unit)? = null,  // View templates for this group
    onRunGroup: (() -> Unit)? = null,  // Run group's main macro (imported groups only)
    onResetPublishState: (() -> Unit)? = null,  // Debug: Reset publish state
    onConfigureThreshold: (() -> Unit)? = null,  // Configure threshold override (imported groups only)
    onConfigureExtraDelay: (() -> Unit)? = null,  // Configure extra post delay (imported groups only)
    onDeleteImportedGroup: (() -> Unit)? = null,  // Delete imported group
    onMacroClick: (Macro) -> Unit,
    onMacroDelete: (Macro) -> Unit,
    onMacroMoveToGroup: (Macro) -> Unit,
    onToggleMacroEnabled: (String, Boolean) -> Unit,
    onRunMacro: (Macro) -> Unit,
    onDuplicateMacro: (Macro) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        GroupHeader(
            group = group,
            macroCount = macros.size,
            isExpanded = isExpanded,
            isFirst = isFirst,
            isLast = isLast,
            hasUpdate = hasUpdate,
            onToggleExpand = onToggleExpand,
            onUpdateClick = onUpdateClick,
            onEdit = onEditGroup,
            onMoveUp = onMoveUp,
            onMoveDown = onMoveDown,
            onPublish = onPublishGroup,
            onPublishUpdate = onPublishUpdate,
            onViewTemplates = onViewTemplates,
            onRunGroup = onRunGroup,
            onResetPublishState = onResetPublishState,
            onConfigureThreshold = onConfigureThreshold,
            onConfigureExtraDelay = onConfigureExtraDelay,
            onDeleteImportedGroup = onDeleteImportedGroup
        )
        
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            val isImportedGroup = group?.isImported == true
            
            if (isImportedGroup) {
                // Imported groups - show info message only (macros are hidden, run via group button)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, end = 8.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Imported from Gallery",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Contains ${macros.size} macros • Use Run button to execute",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                // Local groups - show macro list
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    macros.forEach { macro ->
                        GlassMacroItem(
                            macro = macro,
                            onClick = { onMacroClick(macro) },
                            onDelete = { onMacroDelete(macro) },
                            onMoveToGroup = { onMacroMoveToGroup(macro) },
                            onToggleEnabled = { enabled -> onToggleMacroEnabled(macro.id, enabled) },
                            onRun = { onRunMacro(macro) },
                            onDuplicate = { onDuplicateMacro(macro) }
                        )
                    }
                }
            }
        }
    }
}