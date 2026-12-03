package hieu9779.automate.feature.macro.list.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Publish
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.ui.components.animation.AnimatedExpandable
import hieu9779.automate.core.ui.components.animation.animatedExpandRotation
import hieu9779.automate.core.ui.components.animation.pressScale
import hieu9779.automate.core.ui.components.glass.GlassSurface
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens

/**
 * Glass-styled group header component for the macro list.
 * Uses glassmorphism design with animations.
 */
@Composable
fun GlassGroupSection(
    group: MacroGroup?,  // null = Uncategorized
    macros: List<Macro>,
    isExpanded: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onToggleExpand: () -> Unit,
    onMacroClick: (Macro) -> Unit,
    onMacroDelete: (Macro) -> Unit,
    onMacroMoveToGroup: (Macro) -> Unit,
    onMacroToggleEnabled: (String, Boolean) -> Unit,
    onMacroRun: (String) -> Unit,
    onMacroDuplicate: (Macro) -> Unit = {},
    onEdit: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onPublish: (() -> Unit)? = null,
    onPublishUpdate: (() -> Unit)? = null,
    onViewTemplates: (() -> Unit)? = null,
    onRunGroup: (() -> Unit)? = null,
    onResetPublishState: (() -> Unit)? = null,
    onConfigureThreshold: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Column(modifier = modifier) {
        // Group Header
        GlassGroupHeader(
            group = group,
            macroCount = macros.size,
            isExpanded = isExpanded,
            isFirst = isFirst,
            isLast = isLast,
            onToggleExpand = onToggleExpand,
            onEdit = onEdit,
            onMoveUp = onMoveUp,
            onMoveDown = onMoveDown,
            onPublish = onPublish,
            onPublishUpdate = onPublishUpdate,
            onViewTemplates = onViewTemplates,
            onRunGroup = onRunGroup,
            onResetPublishState = onResetPublishState,
            onConfigureThreshold = onConfigureThreshold
        )
        
        // Animated Macro List
        AnimatedExpandable(expanded = isExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Dimens.Spacing.lg, top = Dimens.Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
            ) {
                macros.forEach { macro ->
                    GlassMacroItem(
                        macro = macro,
                        onClick = { onMacroClick(macro) },
                        onDelete = { onMacroDelete(macro) },
                        onMoveToGroup = { onMacroMoveToGroup(macro) },
                        onToggleEnabled = { enabled -> onMacroToggleEnabled(macro.id, enabled) },
                        onRun = { onMacroRun(macro.id) },
                        onDuplicate = { onMacroDuplicate(macro) }
                    )
                }
            }
        }
    }
}

/**
 * Glass-styled group header with expand/collapse animation.
 */
@Composable
fun GlassGroupHeader(
    group: MacroGroup?,  // null = Uncategorized
    macroCount: Int,
    isExpanded: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    onToggleExpand: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    onPublish: (() -> Unit)? = null,
    onPublishUpdate: (() -> Unit)? = null,
    onViewTemplates: (() -> Unit)? = null,
    onRunGroup: (() -> Unit)? = null,
    onResetPublishState: (() -> Unit)? = null,
    onConfigureThreshold: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    var showMenu by remember { mutableStateOf(false) }
    
    // Rotation animation for expand arrow
    val rotation = animatedExpandRotation(isExpanded)
    
    // Color animation based on expansion state
    val backgroundColor by animateColorAsState(
        targetValue = if (isExpanded) 
            extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
        else 
            extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha * 0.7f),
        label = "groupBgColor"
    )
    
    GlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(enabled = true)
            .clickable(onClick = onToggleExpand),
        shape = AppShapes.GlassCard
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.Spacing.md, vertical = Dimens.Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Expand/Collapse indicator
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                modifier = Modifier
                    .size(24.dp)
                    .rotate(rotation),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
            
            // Group icon with gradient background
            GroupIconBadge(
                group = group,
                modifier = Modifier.size(36.dp)
            )
            
            Spacer(modifier = Modifier.width(Dimens.Spacing.md))
            
            // Group name and import status
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group?.name ?: "Uncategorized",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                
                // Imported badge
                if (group?.isImported == true) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Imported" + (group.sourceAuthorName?.let { " from @$it" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            
            // Macro count badge with glass effect
            GlassCountBadge(count = macroCount)
            
            // Run button for imported groups
            if (group?.isImported == true && group.mainMacroId != null && onRunGroup != null) {
                Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
                FilledTonalButton(
                    onClick = onRunGroup,
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Run",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Run", style = MaterialTheme.typography.labelSmall)
                }
            }
            
            // More options menu
            if (group != null) {
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    
                    GroupOptionsMenu(
                        expanded = showMenu,
                        onDismiss = { showMenu = false },
                        group = group,
                        isFirst = isFirst,
                        isLast = isLast,
                        onEdit = onEdit,
                        onMoveUp = onMoveUp,
                        onMoveDown = onMoveDown,
                        onPublish = onPublish,
                        onPublishUpdate = onPublishUpdate,
                        onViewTemplates = onViewTemplates,
                        onResetPublishState = onResetPublishState,
                        onConfigureThreshold = onConfigureThreshold
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupIconBadge(
    group: MacroGroup?,
    modifier: Modifier = Modifier
) {
    val backgroundColor = if (group != null) {
        GroupColors.toComposeColor(group.color)
    } else {
        MaterialTheme.colorScheme.outline
    }
    
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        backgroundColor,
                        backgroundColor.copy(alpha = 0.7f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (group != null) GroupIcons.getIcon(group.icon) else Icons.Default.Inbox,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun GlassCountBadge(
    count: Int,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    Box(
        modifier = modifier
            .clip(AppShapes.Small)
            .background(
                color = extendedColors.glassSurface.copy(alpha = 0.8f)
            )
            .padding(horizontal = Dimens.Spacing.sm, vertical = Dimens.Spacing.xxs),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun GroupOptionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    group: MacroGroup,
    isFirst: Boolean,
    isLast: Boolean,
    onEdit: (() -> Unit)?,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onPublish: (() -> Unit)?,
    onPublishUpdate: (() -> Unit)?,
    onViewTemplates: (() -> Unit)?,
    onResetPublishState: (() -> Unit)? = null,
    onConfigureThreshold: (() -> Unit)? = null
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        // Edit option (local groups only)
        if (!group.isImported && onEdit != null) {
            DropdownMenuItem(
                text = { Text("Edit Group") },
                onClick = {
                    onDismiss()
                    onEdit()
                },
                leadingIcon = {
                    Icon(Icons.Default.Edit, contentDescription = null)
                }
            )
        }
        
        // Configure Threshold (imported groups only)
        if (group.isImported && onConfigureThreshold != null) {
            DropdownMenuItem(
                text = { Text("Configure Threshold") },
                onClick = {
                    onDismiss()
                    onConfigureThreshold()
                },
                leadingIcon = {
                    Icon(Icons.Default.Tune, contentDescription = null)
                }
            )
        }
        
        // Move Up
        if (!isFirst && onMoveUp != null) {
            DropdownMenuItem(
                text = { Text("Move Up") },
                onClick = {
                    onDismiss()
                    onMoveUp()
                },
                leadingIcon = {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = null)
                }
            )
        }
        
        // Move Down
        if (!isLast && onMoveDown != null) {
            DropdownMenuItem(
                text = { Text("Move Down") },
                onClick = {
                    onDismiss()
                    onMoveDown()
                },
                leadingIcon = {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = null)
                }
            )
        }
        
        // View Templates
        if (onViewTemplates != null) {
            DropdownMenuItem(
                text = { Text("View Templates") },
                onClick = {
                    onDismiss()
                    onViewTemplates()
                },
                leadingIcon = {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                }
            )
        }
        
        // Publish option (local unpublished groups only)
        if (!group.isImported && group.publishedId == null && onPublish != null) {
            DropdownMenuItem(
                text = { Text("Publish to Gallery") },
                onClick = {
                    onDismiss()
                    onPublish()
                },
                leadingIcon = {
                    Icon(Icons.Default.Publish, contentDescription = null)
                }
            )
        }
        
        // Publish Update (published groups only)
        if (!group.isImported && group.publishedId != null && onPublishUpdate != null) {
            DropdownMenuItem(
                text = { Text("Publish Update") },
                onClick = {
                    onDismiss()
                    onPublishUpdate()
                },
                leadingIcon = {
                    Icon(Icons.Default.Update, contentDescription = null)
                }
            )
        }
        
        // DEBUG: Reset Publish State (published groups only)
        if (!group.isImported && group.publishedId != null && onResetPublishState != null) {
            DropdownMenuItem(
                text = { Text("🔧 Reset Publish State") },
                onClick = {
                    onDismiss()
                    onResetPublishState()
                },
                leadingIcon = {
                    Icon(Icons.Default.RestartAlt, contentDescription = null)
                }
            )
        }
    }
}
