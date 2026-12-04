package hieu9779.automate.feature.overlay.builder.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import java.io.File

/**
 * Glass-styled action item for the builder actions list.
 * Features press animation, colored gradient based on action type.
 */
@Composable
fun GlassActionItem(
    index: Int,
    item: BuilderActionItem,
    templateMap: Map<String, Template>,
    macroMap: Map<String, Macro> = emptyMap(),
    hasClipboardContent: Boolean,
    isReadOnly: Boolean = false,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onTest: (() -> Unit)? = null,
    onInsertAbove: (() -> Unit)? = null,
    onInsertBelow: (() -> Unit)? = null,
    onDuplicate: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onPasteAbove: (() -> Unit)? = null,
    onPasteBelow: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showMenu by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    
    // Cache computed values - only recalculate when item.action changes
    val actionTypeInfo = remember(item.action) { getActionTypeInfo(item.action) }
    val title = remember(item.action, templateMap, macroMap) { getActionTitle(item.action, templateMap, macroMap) }
    val details = remember(item.action) { getActionDetails(item.action) }
    
    // Cache Brush objects to avoid recreation on each recomposition
    val accentGradient = remember(actionTypeInfo.gradientColors) {
        Brush.verticalGradient(colors = actionTypeInfo.gradientColors)
    }
    val badgeGradient = remember(actionTypeInfo.gradientColors) {
        Brush.linearGradient(colors = actionTypeInfo.gradientColors)
    }
    // Cache primary color for quick action buttons
    val primaryColor = remember(actionTypeInfo.gradientColors) { actionTypeInfo.gradientColors.first() }
    
    // Dark glass theme colors
    val itemBackground = Color(0xFF252540)
    val borderColor = Color.White.copy(alpha = 0.08f)
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    val conditionColor = Color(0xFF10B981)
    
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(color = itemBackground, shape = RoundedCornerShape(12.dp))
                .border(width = 1.dp, color = borderColor, shape = RoundedCornerShape(12.dp))
        ) {
            // Left accent bar - use cached gradient
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(72.dp)
                    .background(brush = accentGradient)
            )
            
            Row(
                modifier = Modifier.weight(1f).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Index badge - use cached gradient
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(brush = badgeGradient),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$index",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
                
                Spacer(modifier = Modifier.width(12.dp))
                
                // Icon or Thumbnail
                ActionThumbnail(
                    action = item.action,
                    templateMap = templateMap,
                    gradientColors = actionTypeInfo.gradientColors,
                    modifier = Modifier.size(44.dp)
                )
                
                Spacer(modifier = Modifier.width(12.dp))
                
                // Content
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor,
                        maxLines = 1
                    )
                    
                    if (details.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = details.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = subtitleColor,
                            maxLines = 1
                        )
                    }
                    
                    // Conditions badge
                    if (item.action.conditions.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(conditionColor.copy(alpha = 0.15f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.PlaylistAddCheck,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = conditionColor
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "${item.action.conditions.size} conditions",
                                style = MaterialTheme.typography.labelSmall,
                                color = conditionColor
                            )
                        }
                    }
                }
                
                // Quick actions
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Test button
                    if (onTest != null) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(primaryColor.copy(alpha = 0.15f))
                                .clickable(onClick = onTest),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = "Test",
                                tint = primaryColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    
                    // Menu button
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
                                    tint = subtitleColor,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            
                            if (showMenu) {
                                ActionItemMenu(
                                    expanded = showMenu,
                                    onDismiss = { showMenu = false },
                                    isReadOnly = isReadOnly,
                                    hasClipboardContent = hasClipboardContent,
                                    onDelete = onDelete,
                                    onInsertAbove = onInsertAbove,
                                    onInsertBelow = onInsertBelow,
                                    onDuplicate = onDuplicate,
                                    onCopy = onCopy,
                                    onPasteAbove = onPasteAbove,
                                    onPasteBelow = onPasteBelow
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Thumbnail or icon for action item based on action type.
 * Optimized with cached gradients to reduce object allocation.
 */
@Composable
private fun ActionThumbnail(
    action: MacroAction,
    templateMap: Map<String, Template>,
    gradientColors: List<Color>,
    modifier: Modifier = Modifier
) {
    // Cache gradient brushes to avoid recreation on each recomposition
    val backgroundGradient = remember(gradientColors) {
        Brush.linearGradient(colors = gradientColors.map { it.copy(alpha = 0.15f) })
    }
    val borderGradient = remember(gradientColors) {
        Brush.linearGradient(colors = gradientColors.map { it.copy(alpha = 0.3f) })
    }
    val iconTint = remember(gradientColors) { gradientColors.first() }
    
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(brush = backgroundGradient)
            .border(width = 1.dp, brush = borderGradient, shape = RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center
    ) {
        when (action) {
            is MacroAction.TapOnTemplate -> {
                val template = templateMap[action.templateId]
                if (template != null) {
                    // Use produceState for async thumbnail loading - doesn't block main thread
                    val thumbnailState = produceState<Bitmap?>(initialValue = null, template.id) {
                        value = loadThumbnail(template.imagePath, 44)
                    }
                    val thumbnail = thumbnailState.value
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
            is MacroAction.TapText -> Icon(Icons.Default.TextFormat, contentDescription = "Tap text action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.ReadText -> Icon(Icons.Default.DocumentScanner, contentDescription = "Read text action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.Wait -> Icon(Icons.Default.HourglassEmpty, contentDescription = "Wait action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.TapCoordinate -> Icon(Icons.Default.TouchApp, contentDescription = "Tap coordinate action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.Swipe -> Icon(Icons.Default.Gesture, contentDescription = "Swipe action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.GoBack -> Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Go back action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.SetVariable -> Icon(Icons.Default.DataObject, contentDescription = "Set variable action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.SetCoordinate -> Icon(Icons.Default.PinDrop, contentDescription = "Set coordinate action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.EndMacro -> Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = "End macro action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.LoopStart -> Icon(Icons.Default.Repeat, contentDescription = "Loop start action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.LoopEnd -> Icon(Icons.Default.Update, contentDescription = "Loop end action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.LoopTable -> Icon(Icons.Default.GridOn, contentDescription = "Loop table action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.RunMacro -> Icon(Icons.Default.PlayArrow, contentDescription = "Run macro action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.FindTemplate -> {
                val template = templateMap[action.templateId]
                if (template != null) {
                    val thumbnailState = produceState<Bitmap?>(initialValue = null, template.id) {
                        value = loadThumbnail(template.imagePath, 44)
                    }
                    val thumbnail = thumbnailState.value
                    if (thumbnail != null) {
                        Image(
                            bitmap = thumbnail.asImageBitmap(),
                            contentDescription = "Find Template",
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(Icons.Default.Search, contentDescription = "Find template action", tint = iconTint, modifier = Modifier.size(24.dp))
                    }
                } else {
                    Icon(Icons.Default.Search, contentDescription = "Find template action", tint = iconTint, modifier = Modifier.size(24.dp))
                }
            }
            is MacroAction.FindAllTemplates -> {
                val template = templateMap[action.templateId]
                if (template != null) {
                    val thumbnailState = produceState<Bitmap?>(initialValue = null, template.id) {
                        value = loadThumbnail(template.imagePath, 44)
                    }
                    val thumbnail = thumbnailState.value
                    if (thumbnail != null) {
                        Image(
                            bitmap = thumbnail.asImageBitmap(),
                            contentDescription = "Find All Templates",
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(Icons.Default.GridView, contentDescription = "Find all templates action", tint = iconTint, modifier = Modifier.size(24.dp))
                    }
                } else {
                    Icon(Icons.Default.GridView, contentDescription = "Find all templates action", tint = iconTint, modifier = Modifier.size(24.dp))
                }
            }
            is MacroAction.FindTextToCoordinate -> Icon(Icons.Default.FindInPage, contentDescription = "Find text action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.ClearTable -> Icon(Icons.Default.DeleteSweep, contentDescription = "Clear table action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.CustomSwipe -> Icon(Icons.Default.Timeline, contentDescription = "Custom swipe action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.HttpRequest -> Icon(Icons.Default.Cloud, contentDescription = "HTTP request action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.PasteVariable -> Icon(Icons.Default.ContentPaste, contentDescription = "Paste variable action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.LongPress -> Icon(Icons.Default.TouchApp, contentDescription = "Long press action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.DoubleTap -> Icon(Icons.Default.TouchApp, contentDescription = "Double tap action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.TypeText -> Icon(Icons.Default.Keyboard, contentDescription = "Type text action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.PressKeyAction -> Icon(Icons.Default.KeyboardCommandKey, contentDescription = "Press key action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.LaunchApp -> Icon(Icons.Default.Launch, contentDescription = "Launch app action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.FindColor -> Icon(Icons.Default.Colorize, contentDescription = "Find color action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.Label -> Icon(Icons.Default.Label, contentDescription = "Label action", tint = iconTint, modifier = Modifier.size(24.dp))
            is MacroAction.GoTo -> Icon(Icons.Default.Redo, contentDescription = "GoTo action", tint = iconTint, modifier = Modifier.size(24.dp))
        }
    }
}

// Helper data class for action type visualization
internal data class ActionTypeInfo(
    val icon: ImageVector,
    val gradientColors: List<Color>
)

internal fun getActionTypeInfo(action: MacroAction): ActionTypeInfo {
    return when (action) {
        is MacroAction.TapOnTemplate -> ActionTypeInfo(Icons.Default.Image, listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6)))
        is MacroAction.TapText -> ActionTypeInfo(Icons.Default.TextFormat, listOf(Color(0xFFF59E0B), Color(0xFFEF4444)))
        is MacroAction.TapCoordinate -> ActionTypeInfo(Icons.Default.TouchApp, listOf(Color(0xFF3B82F6), Color(0xFF06B6D4)))
        is MacroAction.ReadText -> ActionTypeInfo(Icons.Default.DocumentScanner, listOf(Color(0xFF10B981), Color(0xFF14B8A6)))
        is MacroAction.Wait -> ActionTypeInfo(Icons.Default.HourglassEmpty, listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)))
        is MacroAction.Swipe -> ActionTypeInfo(Icons.Default.Gesture, listOf(Color(0xFF14B8A6), Color(0xFF22C55E)))
        is MacroAction.GoBack -> ActionTypeInfo(Icons.AutoMirrored.Filled.ArrowBack, listOf(Color(0xFF6366F1), Color(0xFF8B5CF6)))
        is MacroAction.SetVariable -> ActionTypeInfo(Icons.Default.DataObject, listOf(Color(0xFFF97316), Color(0xFFFBBF24)))
        is MacroAction.SetCoordinate -> ActionTypeInfo(Icons.Default.PinDrop, listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)))
        is MacroAction.EndMacro -> ActionTypeInfo(Icons.AutoMirrored.Filled.ExitToApp, listOf(Color(0xFFEF4444), Color(0xFFF97316)))
        is MacroAction.LoopStart -> ActionTypeInfo(Icons.Default.Repeat, listOf(Color(0xFF06B6D4), Color(0xFF3B82F6)))
        is MacroAction.LoopEnd -> ActionTypeInfo(Icons.Default.Update, listOf(Color(0xFF06B6D4), Color(0xFF3B82F6)))
        is MacroAction.LoopTable -> ActionTypeInfo(Icons.Default.GridOn, listOf(Color(0xFFEC4899), Color(0xFFA855F7)))
        is MacroAction.RunMacro -> ActionTypeInfo(Icons.Default.PlayArrow, listOf(Color(0xFF22C55E), Color(0xFF10B981)))
        is MacroAction.FindTemplate -> ActionTypeInfo(Icons.Default.Search, listOf(Color(0xFF06B6D4), Color(0xFF3B82F6)))
        is MacroAction.FindAllTemplates -> ActionTypeInfo(Icons.Default.GridView, listOf(Color(0xFFEC4899), Color(0xFF8B5CF6)))
        is MacroAction.FindTextToCoordinate -> ActionTypeInfo(Icons.Default.FindInPage, listOf(Color(0xFF06B6D4), Color(0xFF8B5CF6)))
        is MacroAction.ClearTable -> ActionTypeInfo(Icons.Default.DeleteSweep, listOf(Color(0xFFEF4444), Color(0xFFF97316)))
        is MacroAction.CustomSwipe -> ActionTypeInfo(Icons.Default.Timeline, listOf(Color(0xFFF59E0B), Color(0xFF8B5CF6)))
        is MacroAction.HttpRequest -> ActionTypeInfo(Icons.Default.Cloud, listOf(Color(0xFF06B6D4), Color(0xFF6366F1)))
        is MacroAction.PasteVariable -> ActionTypeInfo(Icons.Default.ContentPaste, listOf(Color(0xFFEC4899), Color(0xFFF43F5E)))
        is MacroAction.LongPress -> ActionTypeInfo(Icons.Default.TouchApp, listOf(Color(0xFF10B981), Color(0xFF059669)))
        is MacroAction.DoubleTap -> ActionTypeInfo(Icons.Default.TouchApp, listOf(Color(0xFF10B981), Color(0xFF06B6D4)))
        is MacroAction.TypeText -> ActionTypeInfo(Icons.Default.Keyboard, listOf(Color(0xFFEC4899), Color(0xFFF43F5E)))
        is MacroAction.PressKeyAction -> ActionTypeInfo(Icons.Default.KeyboardCommandKey, listOf(Color(0xFF6B7280), Color(0xFF4B5563)))
        is MacroAction.LaunchApp -> ActionTypeInfo(Icons.Default.Launch, listOf(Color(0xFF22C55E), Color(0xFF10B981)))
        is MacroAction.FindColor -> ActionTypeInfo(Icons.Default.Colorize, listOf(Color(0xFFF59E0B), Color(0xFFEC4899)))
        is MacroAction.Label -> ActionTypeInfo(Icons.Default.Label, listOf(Color(0xFF8B5CF6), Color(0xFF6366F1)))
        is MacroAction.GoTo -> ActionTypeInfo(Icons.Default.Redo, listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)))
    }
}

internal fun getActionTitle(action: MacroAction, templateMap: Map<String, Template>, macroMap: Map<String, Macro> = emptyMap()): String {
    return when (action) {
        is MacroAction.TapOnTemplate -> templateMap[action.templateId]?.name ?: "Unknown Template"
        is MacroAction.TapText -> "Tap Text '${action.text}'"
        is MacroAction.ReadText -> "Read to '${action.variableName}'"
        is MacroAction.Wait -> "Wait ${action.durationMs}ms"
        is MacroAction.TapCoordinate -> {
            if (action.coordinateVariable != null) {
                "Tap \${${action.coordinateVariable}}"
            } else {
                "Tap (${action.x}, ${action.y})"
            }
        }
        is MacroAction.Swipe -> "Swipe"
        is MacroAction.GoBack -> "Go Back"
        is MacroAction.SetVariable -> "${action.variableName} ${action.operation} ${action.value}"
        is MacroAction.SetCoordinate -> "Set ${action.variableName}"
        is MacroAction.EndMacro -> "End Macro"
        is MacroAction.LoopStart -> "Loop Start (${action.maxLoopCount}x)"
        is MacroAction.LoopEnd -> "Loop End"
        is MacroAction.LoopTable -> "Loop Table: ${action.tableVariable.ifEmpty { "?" }}"
        is MacroAction.RunMacro -> {
            val targetName = macroMap[action.macroId]?.name
            if (targetName != null) "Run: $targetName" else "Run Macro"
        }
        is MacroAction.FindTemplate -> "Find → ${action.variableName}"
        is MacroAction.FindAllTemplates -> "Find All → ${action.tableVariable}"
        is MacroAction.FindTextToCoordinate -> "Find '${action.text}' → ${action.variableName}"
        is MacroAction.ClearTable -> "Clear: ${action.tableVariable.ifEmpty { "?" }}"
        is MacroAction.CustomSwipe -> "Custom Swipe (${action.waypoints.size} pts)"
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

internal fun getActionDetails(action: MacroAction): List<String> {
    return buildList {
        if (action.delay > 0) add("Delay: ${action.delay}ms")
        if (action.postDelay > 0) add("Post: ${action.postDelay}ms")
        
        when (action) {
            is MacroAction.TapOnTemplate -> {
                if (action.searchRegion != null) add("Region")
                if (action.timeout != 5000L) add("${action.timeout}ms")
            }
            is MacroAction.Swipe -> add("${action.duration}ms")
            else -> {}
        }
    }
}

// Utility function for loading thumbnail
private fun loadThumbnail(imagePath: String, size: Int): Bitmap? {
    return try {
        val file = File(imagePath)
        if (!file.exists()) return null
        
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imagePath, options)
        
        val sampleSize = calculateInSampleSize(options, size, size)
        options.inJustDecodeBounds = false
        options.inSampleSize = sampleSize
        
        BitmapFactory.decodeFile(imagePath, options)
    } catch (e: Exception) {
        null
    }
}

private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
    val (height: Int, width: Int) = options.run { outHeight to outWidth }
    var inSampleSize = 1
    
    if (height > reqHeight || width > reqWidth) {
        val halfHeight: Int = height / 2
        val halfWidth: Int = width / 2
        
        while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
            inSampleSize *= 2
        }
    }
    
    return inSampleSize
}
