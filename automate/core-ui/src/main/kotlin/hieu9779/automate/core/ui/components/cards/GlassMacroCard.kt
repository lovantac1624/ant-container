package hieu9779.automate.core.ui.components.cards

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Spring
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AnimationEasing
import hieu9779.automate.core.ui.theme.AppShapes
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.theme.ExtendedColors
import hieu9779.automate.core.ui.theme.MotionScale

/**
 * MacroRunStatus - Represents the last run status of a macro
 */
enum class MacroRunStatus {
    NEVER_RUN,
    SUCCESS,
    FAILED,
    RUNNING
}

/**
 * GlassMacroCard - Modern glassmorphism macro card component
 * 
 * Features:
 * - Frosted glass effect with translucent background
 * - Auto-generated icon based on macro type
 * - Inline quick actions (Run, Menu)
 * - Progress indicator for last run
 * - Status badge (Success/Failed/Never run)
 * - Enable/disable toggle
 * - Press animation
 * 
 * @param name Macro name
 * @param actionCount Number of actions in the macro
 * @param modifiedTime Relative time string (e.g., "2h ago")
 * @param isEnabled Whether the macro is enabled
 * @param runStatus Last run status
 * @param lastRunDuration Last run duration string (e.g., "2.3s")
 * @param icon Icon to display (auto-generated based on first action type)
 * @param iconBackgroundColor Background color for the icon
 * @param onClick Card click handler
 * @param onRun Run button click handler
 * @param onToggleEnabled Toggle switch handler
 * @param onMenuClick Menu item click handlers
 * @param modifier Modifier for the card
 */
@Composable
fun GlassMacroCard(
    name: String,
    actionCount: Int,
    modifiedTime: String,
    isEnabled: Boolean,
    runStatus: MacroRunStatus = MacroRunStatus.NEVER_RUN,
    lastRunDuration: String? = null,
    icon: ImageVector = Icons.Default.TouchApp,
    iconBackgroundColor: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
    onRun: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    menuItems: List<MacroCardMenuItem> = emptyList(),
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    var showMenu by remember { mutableStateOf(false) }
    
    // Press animation
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionScale.CardPress else 1f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = AnimationDuration.ExtraFast,
            easing = AnimationEasing.EaseOut
        ),
        label = "MacroCardScale"
    )
    
    // Border color animation based on enabled state
    val borderColor by animateColorAsState(
        targetValue = if (isEnabled) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        } else {
            extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha)
        },
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = AnimationDuration.Normal
        ),
        label = "BorderColor"
    )
    
    // Glass surface color
    val glassColor = extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
    
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .shadow(
                elevation = Dimens.Elevation.sm,
                shape = AppShapes.MacroCard,
                spotColor = if (isDarkTheme) Color.Black.copy(alpha = 0.3f)
                           else MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
            ),
        shape = AppShapes.MacroCard,
        color = glassColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    onClick = onClick
                )
                .padding(Dimens.Spacing.md)
        ) {
            // Top row: Icon, Name, Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Macro Icon
                MacroIcon(
                    icon = icon,
                    backgroundColor = iconBackgroundColor,
                    isEnabled = isEnabled
                )
                
                Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
                
                // Name and Info
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isEnabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    
                    Spacer(modifier = Modifier.height(2.dp))
                    
                    Text(
                        text = "$actionCount actions • $modifiedTime",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                
                // Quick Actions
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xxs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Run Button
                    IconButton(
                        onClick = onRun,
                        enabled = isEnabled,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Run macro",
                            tint = if (isEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    
                    // Menu Button
                    if (menuItems.isNotEmpty()) {
                        Box {
                            IconButton(
                                onClick = { showMenu = true },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "More options",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                menuItems.forEach { item ->
                                    DropdownMenuItem(
                                        text = { Text(item.title) },
                                        onClick = {
                                            showMenu = false
                                            item.onClick()
                                        },
                                        leadingIcon = item.icon?.let { iconVector ->
                                            {
                                                Icon(
                                                    imageVector = iconVector,
                                                    contentDescription = null,
                                                    tint = item.iconTint ?: MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
            
            // Divider with gradient
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                MaterialTheme.colorScheme.outlineVariant,
                                Color.Transparent
                            )
                        )
                    )
            )
            
            Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
            
            // Bottom row: Progress, Status, Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Status and Last Run Info
                Column(modifier = Modifier.weight(1f)) {
                    // Progress bar (for running status or completion indicator)
                    if (runStatus == MacroRunStatus.RUNNING) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            strokeCap = StrokeCap.Round
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { if (runStatus == MacroRunStatus.NEVER_RUN) 0f else 1f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = when (runStatus) {
                                MacroRunStatus.SUCCESS -> extendedColors.success
                                MacroRunStatus.FAILED -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            strokeCap = StrokeCap.Round
                        )
                    }
                    
                    Spacer(modifier = Modifier.height(Dimens.Spacing.xs))
                    
                    // Status text
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs)
                    ) {
                        RunStatusBadge(status = runStatus)
                        
                        if (lastRunDuration != null && runStatus != MacroRunStatus.NEVER_RUN) {
                            Text(
                                text = "• $lastRunDuration",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                
                Spacer(modifier = Modifier.width(Dimens.Spacing.md))
                
                // Toggle Switch
                Switch(
                    checked = isEnabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            }
        }
    }
}

/**
 * Macro icon component with animated background
 */
@Composable
private fun MacroIcon(
    icon: ImageVector,
    backgroundColor: Color,
    isEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (isEnabled) backgroundColor else backgroundColor.copy(alpha = 0.3f),
        animationSpec = androidx.compose.animation.core.tween(AnimationDuration.Normal),
        label = "IconBgColor"
    )
    
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(24.dp)
        )
    }
}

/**
 * Run status badge component
 */
@Composable
private fun RunStatusBadge(
    status: MacroRunStatus,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    val (icon, text, color) = when (status) {
        MacroRunStatus.SUCCESS -> Triple(
            Icons.Default.Check,
            "Success",
            extendedColors.success
        )
        MacroRunStatus.FAILED -> Triple(
            Icons.Default.Close,
            "Failed",
            MaterialTheme.colorScheme.error
        )
        MacroRunStatus.RUNNING -> Triple(
            null,
            "Running...",
            MaterialTheme.colorScheme.primary
        )
        MacroRunStatus.NEVER_RUN -> Triple(
            null,
            "Never run",
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(12.dp)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}

/**
 * Menu item data class for macro card menu
 */
data class MacroCardMenuItem(
    val title: String,
    val onClick: () -> Unit,
    val icon: ImageVector? = null,
    val iconTint: Color? = null
)

/**
 * Compact variant of GlassMacroCard for list views
 */
@Composable
fun CompactGlassMacroCard(
    name: String,
    actionCount: Int,
    isEnabled: Boolean,
    icon: ImageVector = Icons.Default.TouchApp,
    iconBackgroundColor: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
    onRun: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    
    val scale by animateFloatAsState(
        targetValue = if (isPressed) MotionScale.CardPress else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "CompactCardScale"
    )
    
    val glassColor = extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
    val borderColor = if (isEnabled) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
    } else {
        extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha)
    }
    
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale),
        shape = RoundedCornerShape(12.dp),
        color = glassColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    onClick = onClick
                )
                .padding(Dimens.Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Small Icon
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (isEnabled) iconBackgroundColor 
                        else iconBackgroundColor.copy(alpha = 0.3f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            
            Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
            
            // Name and count
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (isEnabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$actionCount actions",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            // Run button
            IconButton(
                onClick = onRun,
                enabled = isEnabled,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Run",
                    tint = if (isEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    },
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
