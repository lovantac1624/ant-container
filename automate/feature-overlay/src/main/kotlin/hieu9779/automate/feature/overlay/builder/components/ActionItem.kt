package hieu9779.automate.feature.overlay.builder.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import java.io.File

@Composable
fun ActionItem(
    index: Int,
    item: BuilderActionItem,
    templateMap: Map<String, Template>,
    hasClipboardContent: Boolean,
    isReadOnly: Boolean = false,
    onDelete: (() -> Unit)? = null,
    onTest: (() -> Unit)? = null,
    onInsertAbove: (() -> Unit)? = null,
    onInsertBelow: (() -> Unit)? = null,
    onDuplicate: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onPasteAbove: (() -> Unit)? = null,
    onPasteBelow: (() -> Unit)? = null
) {
    var showMenu by remember { mutableStateOf(false) }
    
    // Pre-compute title to avoid recalculation on every recompose
    val title = remember(item.action, templateMap) {
        when (val action = item.action) {
            is MacroAction.TapOnTemplate -> {
                val template = templateMap[action.templateId]
                template?.name ?: "Unknown Template"
            }
            is MacroAction.TapText -> "Tap Text '${action.text}'"
            is MacroAction.ReadText -> "Read Text to '${action.variableName}'"
            is MacroAction.Wait -> "Wait ${action.durationMs}ms"
            is MacroAction.TapCoordinate -> "Tap (${action.x}, ${action.y})"
            is MacroAction.Swipe -> "Swipe (${action.fromX},${action.fromY}) -> (${action.toX},${action.toY})"
            is MacroAction.GoBack -> "Go Back"
            is MacroAction.SetVariable -> "Set ${action.variableName} ${action.operation} ${action.value}"
            is MacroAction.SetCoordinate -> "Set Coord ${action.variableName}"
            is MacroAction.EndMacro -> "End Macro"
            is MacroAction.LoopStart -> "Loop Start (Max: ${action.maxLoopCount})"
            is MacroAction.LoopEnd -> "Loop End (Target: ${action.loopStartId.take(8)}...)"
            is MacroAction.LoopTable -> "Loop Table: ${action.tableVariable}"
            is MacroAction.RunMacro -> "Run Macro: ${action.macroId}"
            is MacroAction.FindTemplate -> {
                val template = templateMap[action.templateId]
                "Find Template '${template?.name ?: "Unknown"}' → ${action.variableName}"
            }
            is MacroAction.FindAllTemplates -> {
                val template = templateMap[action.templateId]
                "Find All '${template?.name ?: "Unknown"}' → ${action.tableVariable}"
            }
            is MacroAction.FindTextToCoordinate -> "Find Text '${action.text}' → ${action.variableName}"
            is MacroAction.ClearTable -> "Clear Table: ${action.tableVariable.ifEmpty { "?" }}"
            is MacroAction.CustomSwipe -> "Custom Swipe (${action.waypoints.size} pts, ${action.duration}ms)"
            is MacroAction.HttpRequest -> "HTTP ${action.method.name} ${action.url.ifEmpty { "(no url)" }}"
            is MacroAction.PasteVariable -> "Paste ${action.variableName}"
            is MacroAction.LongPress -> "Long Press (${action.x}, ${action.y}) ${action.durationMs}ms"
            is MacroAction.DoubleTap -> "Double Tap (${action.x}, ${action.y})"
            is MacroAction.TypeText -> "Type '${action.text}'"
            is MacroAction.PressKeyAction -> "Press Key ${action.key.name}"
            is MacroAction.LaunchApp -> "Launch ${action.packageName.ifEmpty { "?" }}"
            is MacroAction.FindColor -> "Find Color ${action.colorHex} → ${action.variableName}"
            is MacroAction.Label -> "Label '${action.name}'"
            is MacroAction.GoTo -> "GoTo '${action.label}'"
        }
    }

    // Pre-compute details list to avoid mutableListOf allocation on every recompose
    val details = remember(item.action) {
        buildList {
            if (item.action.delay > 0) add("Delay: ${item.action.delay}ms")
            if (item.action.postDelay > 0) add("Post: ${item.action.postDelay}ms")
            
            if (item.action is MacroAction.TapOnTemplate) {
                if (item.action.searchRegion != null) add("Region Set")
                if (item.action.timeout != 5000L) add("Timeout: ${item.action.timeout}ms")
            }

            if (item.action is MacroAction.Swipe) {
                add("Duration: ${item.action.duration}ms")
            }
        }
    }
    
    // Dark glass theme colors
    val itemBackground = Color(0xFF252540)
    val indexBgColor = Color(0xFF6366F1)
    val iconBgColor = Color(0xFF2A2A45)
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(itemBackground)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Index with gradient background
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(indexBgColor, Color(0xFF8B5CF6))
                    ),
                    shape = RoundedCornerShape(8.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "$index",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        }
        
        Spacer(modifier = Modifier.width(10.dp))

        // Icon or Thumbnail
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconBgColor),
            contentAlignment = Alignment.Center
        ) {
            val iconTint = Color(0xFF6366F1)
            when (val action = item.action) {
                is MacroAction.TapOnTemplate -> {
                    val template = templateMap[action.templateId]
                    if (template != null) {
                        // Load thumbnail with caching - only decode once per template
                        val thumbnail = remember(template.id) {
                            loadThumbnail(template.imagePath, 40)
                        }
                        if (thumbnail != null) {
                            Image(
                                bitmap = thumbnail.asImageBitmap(),
                                contentDescription = "Template",
                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(Icons.Default.Image, contentDescription = "Template", tint = iconTint, modifier = Modifier.size(24.dp))
                        }
                    } else {
                        Icon(Icons.Default.Image, contentDescription = "Template", tint = iconTint, modifier = Modifier.size(24.dp))
                    }
                }
                is MacroAction.TapText -> Icon(Icons.Default.TextFormat, contentDescription = "Tap Text", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.ReadText -> Icon(Icons.Default.DocumentScanner, contentDescription = "Read Text", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.Wait -> Icon(Icons.Default.HourglassEmpty, contentDescription = "Wait", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.TapCoordinate -> Icon(Icons.Default.TouchApp, contentDescription = "Tap", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.Swipe -> Icon(Icons.Default.Gesture, contentDescription = "Swipe", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.GoBack -> Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.SetVariable -> Icon(Icons.Default.DataObject, contentDescription = "Variable", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.SetCoordinate -> Icon(Icons.Default.PinDrop, contentDescription = "Set Coord", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.EndMacro -> Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = "End Macro", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.LoopStart -> Icon(Icons.Default.Repeat, contentDescription = "Loop Start", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.LoopEnd -> Icon(Icons.Default.Update, contentDescription = "Loop End", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.LoopTable -> Icon(Icons.Default.GridOn, contentDescription = "Loop Table", tint = Color(0xFFEC4899), modifier = Modifier.size(24.dp))
                is MacroAction.RunMacro -> Icon(Icons.Default.PlayArrow, contentDescription = "Run Macro", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.FindTemplate -> {
                    val template = templateMap[action.templateId]
                    if (template != null) {
                        val thumbnail = remember(template.id) {
                            loadThumbnail(template.imagePath, 40)
                        }
                        if (thumbnail != null) {
                            Image(
                                bitmap = thumbnail.asImageBitmap(),
                                contentDescription = "Find Template",
                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(Icons.Default.Search, contentDescription = "Find Template", tint = iconTint, modifier = Modifier.size(24.dp))
                        }
                    } else {
                        Icon(Icons.Default.Search, contentDescription = "Find Template", tint = iconTint, modifier = Modifier.size(24.dp))
                    }
                }
                is MacroAction.FindAllTemplates -> {
                    val template = templateMap[action.templateId]
                    if (template != null) {
                        val thumbnail = remember(template.id) {
                            loadThumbnail(template.imagePath, 40)
                        }
                        if (thumbnail != null) {
                            Image(
                                bitmap = thumbnail.asImageBitmap(),
                                contentDescription = "Find All Templates",
                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(Icons.Default.GridView, contentDescription = "Find All Templates", tint = Color(0xFFEC4899), modifier = Modifier.size(24.dp))
                        }
                    } else {
                        Icon(Icons.Default.GridView, contentDescription = "Find All Templates", tint = Color(0xFFEC4899), modifier = Modifier.size(24.dp))
                    }
                }
                is MacroAction.FindTextToCoordinate -> Icon(Icons.Default.FindInPage, contentDescription = "Find Text", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.ClearTable -> Icon(Icons.Default.DeleteSweep, contentDescription = "Clear Table", tint = Color(0xFFEF4444), modifier = Modifier.size(24.dp))
                is MacroAction.CustomSwipe -> Icon(Icons.Default.Timeline, contentDescription = "Custom Swipe", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.HttpRequest -> Icon(Icons.Default.Cloud, contentDescription = "HTTP Request", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.PasteVariable -> Icon(Icons.Default.ContentPaste, contentDescription = "Paste Variable", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.LongPress -> Icon(Icons.Default.TouchApp, contentDescription = "Long Press", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.DoubleTap -> Icon(Icons.Default.TouchApp, contentDescription = "Double Tap", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.TypeText -> Icon(Icons.Default.Keyboard, contentDescription = "Type Text", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.PressKeyAction -> Icon(Icons.Default.KeyboardCommandKey, contentDescription = "Press Key", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.LaunchApp -> Icon(Icons.Default.Launch, contentDescription = "Launch App", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.FindColor -> Icon(Icons.Default.Colorize, contentDescription = "Find Color", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.Label -> Icon(Icons.Default.Label, contentDescription = "Label", tint = iconTint, modifier = Modifier.size(24.dp))
                is MacroAction.GoTo -> Icon(Icons.Default.Redo, contentDescription = "GoTo", tint = iconTint, modifier = Modifier.size(24.dp))
            }
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            // 1. Main Action Info (Bold)
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                maxLines = 1
            )
            
            // 2. Settings Details (Small, Gray)
            if (details.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    details.forEach { detail ->
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = subtitleColor
                        )
                    }
                }
            }

            // 3. Conditions Badge (if any)
            if (item.action.conditions.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.PlaylistAddCheck,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = Color(0xFF10B981)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${item.action.conditions.size} conditions",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF10B981)
                    )
                }
            }
        }
        
        // Test button - always available
        if (onTest != null) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF10B981).copy(alpha = 0.15f))
                    .clickable(onClick = onTest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "Test",
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }
        
        // Menu button - only show if not read-only or if has any actions
        if (!isReadOnly || onCopy != null) {
            Box {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable { showMenu = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "More options",
                        tint = Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.size(18.dp)
                    )
                }
                
                // Only compose DropdownMenu when it's actually shown
                if (showMenu) {
                    ActionItemDropdownMenu(
                        hasClipboardContent = hasClipboardContent,
                        isReadOnly = isReadOnly,
                        onDismiss = { showMenu = false },
                        onInsertAbove = onInsertAbove?.let { { it(); showMenu = false } },
                        onInsertBelow = onInsertBelow?.let { { it(); showMenu = false } },
                        onDuplicate = onDuplicate?.let { { it(); showMenu = false } },
                        onCopy = onCopy?.let { { it(); showMenu = false } },
                        onPasteAbove = onPasteAbove?.let { { it(); showMenu = false } },
                        onPasteBelow = onPasteBelow?.let { { it(); showMenu = false } },
                        onDelete = onDelete?.let { { it(); showMenu = false } }
                    )
                }
            }
        }
    }
}

/**
 * Extracted dropdown menu to avoid composing when not needed.
 * This is only composed when showMenu = true.
 */
@Composable
private fun ActionItemDropdownMenu(
    hasClipboardContent: Boolean,
    isReadOnly: Boolean = false,
    onDismiss: () -> Unit,
    onInsertAbove: (() -> Unit)? = null,
    onInsertBelow: (() -> Unit)? = null,
    onDuplicate: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onPasteAbove: (() -> Unit)? = null,
    onPasteBelow: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    val menuBackground = Color(0xFF1A1A2E)
    val textColor = Color.White.copy(alpha = 0.9f)
    val iconColor = Color(0xFF6366F1)
    
    // Custom dark theme for dropdown
    val darkColorScheme = darkColorScheme(
        surface = menuBackground,
        onSurface = textColor,
        surfaceContainer = menuBackground,
        surfaceContainerHigh = menuBackground,
        surfaceContainerHighest = menuBackground,
        surfaceContainerLow = menuBackground,
        surfaceContainerLowest = menuBackground
    )
    
    MaterialTheme(colorScheme = darkColorScheme) {
        DropdownMenu(
            expanded = true,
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
            // Edit operations - hidden for read-only
            if (!isReadOnly) {
                onInsertAbove?.let {
                    GlassDropdownItem(
                        text = "Insert Above",
                        icon = Icons.Default.ArrowUpward,
                        textColor = textColor,
                        iconColor = iconColor,
                        onClick = it
                    )
                }
                onInsertBelow?.let {
                    GlassDropdownItem(
                        text = "Insert Below",
                        icon = Icons.Default.ArrowDownward,
                        textColor = textColor,
                        iconColor = iconColor,
                        onClick = it
                    )
                }
                onDuplicate?.let {
                    GlassDropdownItem(
                        text = "Duplicate",
                        icon = Icons.Default.CopyAll,
                        textColor = textColor,
                        iconColor = iconColor,
                        onClick = it
                    )
                }
            }
            
            // Copy - always available
            onCopy?.let {
                GlassDropdownItem(
                    text = "Copy",
                    icon = Icons.Default.ContentCopy,
                    textColor = textColor,
                    iconColor = iconColor,
                    onClick = it
                )
            }
            
            // Paste operations - hidden for read-only
            if (!isReadOnly && hasClipboardContent) {
                onPasteAbove?.let {
                    GlassDropdownItem(
                        text = "Paste Above",
                        icon = Icons.Default.ContentPaste,
                        textColor = textColor,
                        iconColor = iconColor,
                        onClick = it
                    )
                }
                onPasteBelow?.let {
                    GlassDropdownItem(
                        text = "Paste Below",
                        icon = Icons.Default.ContentPaste,
                        textColor = textColor,
                        iconColor = iconColor,
                        onClick = it
                    )
                }
            }
            
            // Delete - hidden for read-only
            if (!isReadOnly) {
                onDelete?.let {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        color = Color.White.copy(alpha = 0.1f),
                        thickness = 1.dp
                    )
                    GlassDropdownItem(
                        text = "Delete",
                        icon = Icons.Default.Delete,
                        textColor = Color(0xFFEF4444),
                        iconColor = Color(0xFFEF4444),
                        onClick = it
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassDropdownItem(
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

/**
 * Load thumbnail with downsampling for better performance.
 * Uses inSampleSize to load smaller image directly into memory.
 */
private fun loadThumbnail(imagePath: String, targetSize: Int): Bitmap? {
    return try {
        val file = File(imagePath)
        if (!file.exists()) return null
        
        // First decode bounds only
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(imagePath, options)
        
        // Calculate inSampleSize (must be power of 2)
        val sampleSize = calculateInSampleSize(options.outWidth, options.outHeight, targetSize)
        
        // Decode with sample size
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565 // Uses less memory than ARGB_8888
        }
        BitmapFactory.decodeFile(imagePath, decodeOptions)
    } catch (e: Exception) {
        null
    }
}

private fun calculateInSampleSize(width: Int, height: Int, targetSize: Int): Int {
    var inSampleSize = 1
    val minDimension = minOf(width, height)
    
    while (minDimension / inSampleSize > targetSize * 2) {
        inSampleSize *= 2
    }
    return inSampleSize
}
