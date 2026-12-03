package hieu9779.automate.core.ui.components.cards

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Spring
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.core.ui.theme.Dimens

/**
 * GlassGroupHeader - Modern glassmorphism group header component
 * 
 * Features:
 * - Frosted glass effect with translucent background
 * - Animated expand/collapse indicator
 * - Group icon with customizable color
 * - Macro count badge
 * - Optional "Run" button for imported groups
 * - Context menu for additional actions
 * - Imported badge for imported groups
 * 
 * @param name Group name (null for "Uncategorized")
 * @param macroCount Number of macros in the group
 * @param isExpanded Whether the group is expanded
 * @param onToggleExpand Callback when expand/collapse is toggled
 * @param icon Group icon
 * @param iconColor Group icon background color
 * @param isImported Whether this group is imported from gallery
 * @param importedFrom Author name if imported
 * @param onRunGroup Callback to run the group's main macro (imported only)
 * @param menuItems List of menu items for context menu
 * @param modifier Modifier for the header
 */
@Composable
fun GlassGroupHeader(
    name: String?,
    macroCount: Int,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    icon: ImageVector = Icons.Default.Folder,
    iconColor: Color = MaterialTheme.colorScheme.primary,
    isImported: Boolean = false,
    importedFrom: String? = null,
    onRunGroup: (() -> Unit)? = null,
    menuItems: List<GroupHeaderMenuItem> = emptyList(),
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    val isDarkTheme = AutoMateTheme.isDarkTheme
    
    var showMenu by remember { mutableStateOf(false) }
    
    // Animated rotation for expand/collapse indicator
    val rotationAngle by animateFloatAsState(
        targetValue = if (isExpanded) 0f else -90f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "RotationAngle"
    )
    
    // Animated background color when expanded
    val backgroundColor by animateColorAsState(
        targetValue = if (isExpanded) {
            extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha)
        } else {
            extendedColors.glassSurface.copy(alpha = extendedColors.glassAlpha * 0.7f)
        },
        animationSpec = tween(durationMillis = AnimationDuration.Normal),
        label = "BackgroundColor"
    )
    
    // Border gradient for expanded state
    val borderColor = if (isExpanded) {
        iconColor.copy(alpha = 0.3f)
    } else {
        extendedColors.glassBorder.copy(alpha = extendedColors.glassBorderAlpha * 0.5f)
    }
    
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (isExpanded) Dimens.Elevation.xs else 0.dp,
                shape = RoundedCornerShape(12.dp),
                spotColor = if (isDarkTheme) Color.Black.copy(alpha = 0.2f)
                           else iconColor.copy(alpha = 0.1f)
            ),
        shape = RoundedCornerShape(12.dp),
        color = backgroundColor
    ) {
        Row(
            modifier = Modifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(),
                    onClick = onToggleExpand
                )
                .padding(horizontal = Dimens.Spacing.sm, vertical = Dimens.Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Expand/Collapse Indicator
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                modifier = Modifier
                    .size(24.dp)
                    .rotate(rotationAngle),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            
            Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
            
            // Group Icon
            GroupIcon(
                icon = if (name != null) icon else Icons.Default.Inbox,
                backgroundColor = if (name != null) iconColor else MaterialTheme.colorScheme.outline,
                isExpanded = isExpanded
            )
            
            Spacer(modifier = Modifier.width(Dimens.Spacing.sm))
            
            // Group Name and Info
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name ?: "Uncategorized",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                
                // Imported badge
                if (isImported) {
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
                            text = if (importedFrom != null) "from @$importedFrom" else "Imported",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            
            // Macro Count Badge
            MacroCountBadge(count = macroCount)
            
            // Run Button (for imported groups with main macro)
            if (isImported && onRunGroup != null) {
                Spacer(modifier = Modifier.width(Dimens.Spacing.xs))
                
                FilledTonalButton(
                    onClick = onRunGroup,
                    modifier = Modifier.height(32.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 12.dp,
                        vertical = 0.dp
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Run",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            
            // Context Menu (only for actual groups)
            if (name != null && menuItems.isNotEmpty()) {
                Spacer(modifier = Modifier.width(Dimens.Spacing.xxs))
                
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Group options",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        menuItems.forEachIndexed { index, item ->
                            if (item.showDividerBefore && index > 0) {
                                HorizontalDivider()
                            }
                            
                            DropdownMenuItem(
                                text = { 
                                    Text(
                                        text = item.title,
                                        color = if (item.enabled) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.outline
                                        }
                                    )
                                },
                                onClick = {
                                    if (item.enabled) {
                                        showMenu = false
                                        item.onClick()
                                    }
                                },
                                enabled = item.enabled,
                                leadingIcon = item.icon?.let { iconVector ->
                                    {
                                        Icon(
                                            imageVector = iconVector,
                                            contentDescription = null,
                                            tint = item.iconTint 
                                                ?: if (item.enabled) {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                } else {
                                                    MaterialTheme.colorScheme.outline
                                                }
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
}

/**
 * Group icon with animated background
 */
@Composable
private fun GroupIcon(
    icon: ImageVector,
    backgroundColor: Color,
    isExpanded: Boolean,
    modifier: Modifier = Modifier
) {
    val scale by animateFloatAsState(
        targetValue = if (isExpanded) 1f else 0.95f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "IconScale"
    )
    
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(backgroundColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Macro count badge component
 */
@Composable
private fun MacroCountBadge(
    count: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

/**
 * Menu item data class for group header menu
 */
data class GroupHeaderMenuItem(
    val title: String,
    val onClick: () -> Unit,
    val icon: ImageVector? = null,
    val iconTint: Color? = null,
    val enabled: Boolean = true,
    val showDividerBefore: Boolean = false
)

/**
 * Collapsed group header variant - simplified view when collapsed
 */
@Composable
fun CollapsedGlassGroupHeader(
    name: String?,
    macroCount: Int,
    onToggleExpand: () -> Unit,
    icon: ImageVector = Icons.Default.Folder,
    iconColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    GlassGroupHeader(
        name = name,
        macroCount = macroCount,
        isExpanded = false,
        onToggleExpand = onToggleExpand,
        icon = icon,
        iconColor = iconColor,
        modifier = modifier
    )
}

/**
 * Imported group header with run button - specialized for imported groups
 */
@Composable
fun ImportedGlassGroupHeader(
    name: String,
    macroCount: Int,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    importedFrom: String,
    onRunGroup: () -> Unit,
    icon: ImageVector = Icons.Default.Folder,
    iconColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    GlassGroupHeader(
        name = name,
        macroCount = macroCount,
        isExpanded = isExpanded,
        onToggleExpand = onToggleExpand,
        icon = icon,
        iconColor = iconColor,
        isImported = true,
        importedFrom = importedFrom,
        onRunGroup = onRunGroup,
        menuItems = listOf(
            GroupHeaderMenuItem(
                title = "Read-only (imported)",
                onClick = {},
                icon = Icons.Default.Lock,
                enabled = false
            )
        ),
        modifier = modifier
    )
}

/**
 * Editable group header - for local (non-imported) groups
 */
@Composable
fun EditableGlassGroupHeader(
    name: String,
    macroCount: Int,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onEdit: () -> Unit,
    icon: ImageVector = Icons.Default.Folder,
    iconColor: Color = MaterialTheme.colorScheme.primary,
    additionalMenuItems: List<GroupHeaderMenuItem> = emptyList(),
    modifier: Modifier = Modifier
) {
    GlassGroupHeader(
        name = name,
        macroCount = macroCount,
        isExpanded = isExpanded,
        onToggleExpand = onToggleExpand,
        icon = icon,
        iconColor = iconColor,
        isImported = false,
        menuItems = listOf(
            GroupHeaderMenuItem(
                title = "Edit",
                onClick = onEdit,
                icon = Icons.Default.Edit
            )
        ) + additionalMenuItems,
        modifier = modifier
    )
}
