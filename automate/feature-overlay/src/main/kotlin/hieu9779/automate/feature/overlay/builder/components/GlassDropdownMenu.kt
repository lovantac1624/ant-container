package hieu9779.automate.feature.overlay.builder.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Dropdown menu for action item context actions.
 * Styled with glass/dark theme.
 */
@Composable
fun ActionItemMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    isReadOnly: Boolean,
    hasClipboardContent: Boolean,
    onDelete: (() -> Unit)?,
    onInsertAbove: (() -> Unit)?,
    onInsertBelow: (() -> Unit)?,
    onDuplicate: (() -> Unit)?,
    onCopy: (() -> Unit)?,
    onPasteAbove: (() -> Unit)?,
    onPasteBelow: (() -> Unit)?
) {
    val menuBackground = Color(0xFF1A1A2E)
    val textColor = Color.White.copy(alpha = 0.9f)
    val iconColor = Color(0xFF6366F1)
    val errorColor = Color(0xFFEF4444)
    
    val darkColorScheme = darkColorScheme(
        surface = menuBackground,
        onSurface = textColor,
        surfaceContainer = menuBackground,
        surfaceContainerHigh = menuBackground,
        surfaceContainerHighest = menuBackground
    )
    
    MaterialTheme(colorScheme = darkColorScheme) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            modifier = Modifier
                .background(menuBackground)
                .border(
                    1.dp,
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF6366F1).copy(alpha = 0.5f),
                            Color(0xFF8B5CF6).copy(alpha = 0.3f)
                        )
                    ),
                    RoundedCornerShape(12.dp)
                )
        ) {
            if (!isReadOnly) {
                onInsertAbove?.let {
                    GlassDropdownMenuItem(
                        text = "Insert Above",
                        icon = Icons.Default.ArrowUpward,
                        textColor = textColor,
                        iconColor = iconColor,
                        onClick = { onDismiss(); it() }
                    )
                }
                onInsertBelow?.let {
                    GlassDropdownMenuItem(
                        text = "Insert Below",
                        icon = Icons.Default.ArrowDownward,
                        textColor = textColor,
                        iconColor = iconColor,
                        onClick = { onDismiss(); it() }
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    color = Color.White.copy(alpha = 0.1f)
                )
            }
            
            onCopy?.let {
                GlassDropdownMenuItem(
                    text = "Copy",
                    icon = Icons.Default.ContentCopy,
                    textColor = textColor,
                    iconColor = iconColor,
                    onClick = { onDismiss(); it() }
                )
            }
            
            if (!isReadOnly && hasClipboardContent) {
                onPasteAbove?.let {
                    GlassDropdownMenuItem(
                        text = "Paste Above",
                        icon = Icons.Default.ContentPaste,
                        textColor = textColor,
                        iconColor = iconColor,
                        onClick = { onDismiss(); it() }
                    )
                }
                onPasteBelow?.let {
                    GlassDropdownMenuItem(
                        text = "Paste Below",
                        icon = Icons.Default.ContentPaste,
                        textColor = textColor,
                        iconColor = iconColor,
                        onClick = { onDismiss(); it() }
                    )
                }
            }
            
            if (!isReadOnly) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    color = Color.White.copy(alpha = 0.1f)
                )
                onDuplicate?.let {
                    GlassDropdownMenuItem(
                        text = "Duplicate",
                        icon = Icons.Default.CopyAll,
                        textColor = textColor,
                        iconColor = iconColor,
                        onClick = { onDismiss(); it() }
                    )
                }
                onDelete?.let {
                    GlassDropdownMenuItem(
                        text = "Delete",
                        icon = Icons.Default.Delete,
                        textColor = errorColor,
                        iconColor = errorColor,
                        onClick = { onDismiss(); it() }
                    )
                }
            }
        }
    }
}

/**
 * Styled dropdown menu item with icon.
 */
@Composable
fun GlassDropdownMenuItem(
    text: String,
    icon: ImageVector,
    textColor: Color,
    iconColor: Color,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { 
            Text(
                text = text, 
                color = textColor,
                fontWeight = FontWeight.Medium
            ) 
        },
        onClick = onClick,
        leadingIcon = { 
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(
                        iconColor.copy(alpha = 0.15f),
                        RoundedCornerShape(8.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon, 
                    contentDescription = null, 
                    tint = iconColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        },
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}
