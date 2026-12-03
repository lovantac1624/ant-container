package hieu9779.automate.feature.macro.list.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwipeRight
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material.icons.filled.ToggleOff
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.ui.components.animation.pressScale
import hieu9779.automate.core.ui.components.glass.GlassSurface
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.Dimens

// D1 color constants
private val EmeraldGreen = Color(0xFF22C55E)
private val EmeraldGreenDark = Color(0xFF16A34A)
private val RoseRed = Color(0xFFEF4444)

/**
 * D1: Compact macro item — dense list style matching design direction.
 * ~56dp height, emerald Run button, status badge, long-press for context menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassMacroItem(
    macro: Macro,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onMoveToGroup: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onRun: () -> Unit,
    onDuplicate: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showContextMenu by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(enabled = true)
    ) {
        GlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { showContextMenu = true }
                ),
            shape = AppShapes.GlassCard
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimens.Spacing.sm, vertical = Dimens.Spacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Leading: Category icon (40dp circle)
                MacroIconBadge(
                    macro = macro,
                    isEnabled = macro.isEnabled,
                    modifier = Modifier.size(40.dp)
                )

                Spacer(modifier = Modifier.width(Dimens.Spacing.sm))

                // Center: Name + subtitle
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = macro.name,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (macro.isEnabled)
                            MaterialTheme.colorScheme.onSurface
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${macro.actions.size} actions",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "·",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = macro.updatedAt.toRelativeTime(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )

                        // Status badge
                        StatusBadge(
                            isEnabled = macro.isEnabled,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(Dimens.Spacing.xs))

                // Trailing: Emerald Run button
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (macro.isEnabled) EmeraldGreen else Color.Gray.copy(alpha = 0.3f)
                        )
                        .clickable(enabled = macro.isEnabled) { onRun() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Run ${macro.name}",
                        modifier = Modifier.size(20.dp),
                        tint = Color.White
                    )
                }
            }
        }

        // Context menu on long-press
        MacroContextMenu(
            expanded = showContextMenu,
            onDismiss = { showContextMenu = false },
            onDelete = onDelete,
            onMoveToGroup = onMoveToGroup,
            onDuplicate = onDuplicate,
            isEnabled = macro.isEnabled,
            onToggleEnabled = { onToggleEnabled(!macro.isEnabled) }
        )
    }
}

/**
 * D1: Status badge chip — Ready (emerald) / Disabled (slate).
 */
@Composable
private fun StatusBadge(
    isEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val (bgColor, textColor, label) = if (isEnabled) {
        Triple(
            EmeraldGreen.copy(alpha = 0.15f),
            EmeraldGreen,
            "Ready"
        )
    } else {
        Triple(
            Color.Gray.copy(alpha = 0.15f),
            MaterialTheme.colorScheme.onSurfaceVariant,
            "Off"
        )
    }

    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 1.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = textColor
        )
    }
}

@Composable
private fun MacroIconBadge(
    macro: Macro,
    isEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    // Get icon based on first action type using sealed class checks
    val iconType = macro.actions.firstOrNull()?.let { action ->
        when (action) {
            is MacroAction.TapOnTemplate,
            is MacroAction.TapText,
            is MacroAction.TapCoordinate -> MacroIconType.Click
            is MacroAction.Swipe -> MacroIconType.Swipe
            is MacroAction.ReadText,
            is MacroAction.SetVariable -> MacroIconType.Text
            is MacroAction.PasteVariable -> MacroIconType.Text
            is MacroAction.Wait -> MacroIconType.Wait
            else -> MacroIconType.Default
        }
    } ?: MacroIconType.Default
    
    val gradientColors = if (isEnabled) {
        when (iconType) {
            MacroIconType.Click -> listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6))
            MacroIconType.Swipe -> listOf(Color(0xFF14B8A6), Color(0xFF22C55E))
            MacroIconType.Text -> listOf(Color(0xFFF59E0B), Color(0xFFEF4444))
            MacroIconType.Wait -> listOf(Color(0xFF8B5CF6), Color(0xFFEC4899))
            MacroIconType.Default -> listOf(Color(0xFF3B82F6), Color(0xFF06B6D4))
        }
    } else {
        listOf(Color.Gray.copy(alpha = 0.5f), Color.Gray.copy(alpha = 0.3f))
    }
    
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(
                brush = Brush.linearGradient(colors = gradientColors)
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = iconType.icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(24.dp)
        )
    }
}

private enum class MacroIconType(val icon: ImageVector) {
    Click(Icons.Default.TouchApp),
    Swipe(Icons.Default.SwipeRight),
    Text(Icons.Default.TextFields),
    Wait(Icons.Default.Schedule),
    Default(Icons.Default.PlayArrow)
}

@Composable
private fun MacroContextMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onMoveToGroup: () -> Unit,
    onDuplicate: () -> Unit,
    isEnabled: Boolean,
    onToggleEnabled: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        // Toggle enable/disable (replaces inline Switch)
        DropdownMenuItem(
            text = { Text(if (isEnabled) "Disable" else "Enable") },
            onClick = {
                onDismiss()
                onToggleEnabled()
            },
            leadingIcon = {
                Icon(
                    if (isEnabled) Icons.Default.ToggleOff else Icons.Default.ToggleOn,
                    contentDescription = null
                )
            }
        )

        DropdownMenuItem(
            text = { Text("Duplicate") },
            onClick = {
                onDismiss()
                onDuplicate()
            },
            leadingIcon = {
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = null
                )
            }
        )

        DropdownMenuItem(
            text = { Text("Move to Group") },
            onClick = {
                onDismiss()
                onMoveToGroup()
            },
            leadingIcon = {
                Icon(
                    Icons.AutoMirrored.Filled.DriveFileMove,
                    contentDescription = null
                )
            }
        )
        
        DropdownMenuItem(
            text = { 
                Text(
                    "Delete",
                    color = MaterialTheme.colorScheme.error
                ) 
            },
            onClick = {
                onDismiss()
                onDelete()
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
}
