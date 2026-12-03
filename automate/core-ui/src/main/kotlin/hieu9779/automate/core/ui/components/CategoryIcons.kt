package hieu9779.automate.core.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AutoMateTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Category icons for macros with glassmorphism style and optional animations.
 */

/**
 * Macro category types.
 */
enum class MacroCategory {
    AUTOMATION,
    SOCIAL_MEDIA,
    GAMING,
    PRODUCTIVITY,
    UTILITY,
    ACCESSIBILITY,
    TESTING,
    CUSTOM,
    SYSTEM,
    NAVIGATION
}

/**
 * Category icon composable with glassmorphism style.
 */
@Composable
fun CategoryIcon(
    category: MacroCategory,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    animated: Boolean = false
) {
    val primaryColor = AutoMateTheme.extendedColors.gradientPrimaryStart
    val secondaryColor = AutoMateTheme.extendedColors.gradientPrimaryEnd
    val accentColor = AutoMateTheme.extendedColors.gradientSuccessStart
    val surfaceColor = AutoMateTheme.extendedColors.glassSurface
    
    // Animation for animated icons
    val infiniteTransition = rememberInfiniteTransition(label = "category_icon")
    val animatedProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(3000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "progress"
    )
    
    val progress = if (animated) animatedProgress else 0f
    
    Canvas(modifier = modifier.size(size)) {
        val canvasSize = this.size.minDimension
        val center = Offset(canvasSize / 2, canvasSize / 2)
        val iconSize = canvasSize * 0.6f
        
        // Glass background
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    surfaceColor.copy(alpha = 0.3f),
                    surfaceColor.copy(alpha = 0.1f)
                ),
                center = center
            ),
            radius = canvasSize / 2
        )
        
        // Draw category-specific icon
        when (category) {
            MacroCategory.AUTOMATION -> drawAutomationIcon(
                center, iconSize, primaryColor, secondaryColor, progress
            )
            MacroCategory.SOCIAL_MEDIA -> drawSocialMediaIcon(
                center, iconSize, primaryColor, secondaryColor, progress
            )
            MacroCategory.GAMING -> drawGamingIcon(
                center, iconSize, primaryColor, secondaryColor, progress
            )
            MacroCategory.PRODUCTIVITY -> drawProductivityIcon(
                center, iconSize, primaryColor, secondaryColor, progress
            )
            MacroCategory.UTILITY -> drawUtilityIcon(
                center, iconSize, primaryColor, secondaryColor, progress
            )
            MacroCategory.ACCESSIBILITY -> drawAccessibilityIcon(
                center, iconSize, primaryColor, secondaryColor, progress
            )
            MacroCategory.TESTING -> drawTestingIcon(
                center, iconSize, primaryColor, secondaryColor, progress
            )
            MacroCategory.CUSTOM -> drawCustomIcon(
                center, iconSize, primaryColor, secondaryColor, progress
            )
            MacroCategory.SYSTEM -> drawSystemIcon(
                center, iconSize, primaryColor, secondaryColor, progress
            )
            MacroCategory.NAVIGATION -> drawNavigationIcon(
                center, iconSize, primaryColor, secondaryColor, progress
            )
        }
    }
}

// region Icon Drawing Functions

private fun DrawScope.drawAutomationIcon(
    center: Offset,
    iconSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    progress: Float
) {
    val radius = iconSize / 3
    val gearTeeth = 8
    val rotation = progress * 360f
    
    rotate(rotation, center) {
        // Outer gear
        val path = Path().apply {
            for (i in 0 until gearTeeth * 2) {
                val angle = (i * 180f / gearTeeth) * (PI / 180f).toFloat()
                val r = if (i % 2 == 0) radius else radius * 0.75f
                val x = center.x + r * cos(angle)
                val y = center.y + r * sin(angle)
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        
        drawPath(
            path = path,
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            )
        )
        
        // Inner circle
        drawCircle(
            color = primaryColor.copy(alpha = 0.3f),
            radius = radius * 0.4f,
            center = center
        )
    }
}

private fun DrawScope.drawSocialMediaIcon(
    center: Offset,
    iconSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    progress: Float
) {
    val nodeRadius = iconSize / 8
    val orbitRadius = iconSize / 3
    
    // Draw connections
    val nodes = listOf(
        center + Offset(0f, -orbitRadius),
        center + Offset(orbitRadius * 0.866f, orbitRadius * 0.5f),
        center + Offset(-orbitRadius * 0.866f, orbitRadius * 0.5f)
    )
    
    nodes.forEachIndexed { index, node ->
        val nextNode = nodes[(index + 1) % nodes.size]
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(primaryColor.copy(alpha = 0.6f), secondaryColor.copy(alpha = 0.6f))
            ),
            start = node,
            end = nextNode,
            strokeWidth = 3f
        )
    }
    
    // Draw center node
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(primaryColor, secondaryColor)
        ),
        radius = nodeRadius * 1.2f,
        center = center
    )
    
    // Draw outer nodes with animation
    nodes.forEachIndexed { index, node ->
        val animOffset = (progress * 2 * PI).toFloat()
        val pulse = 1f + sin(animOffset + index * 2.1f) * 0.15f
        
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondaryColor, primaryColor)
            ),
            radius = nodeRadius * pulse,
            center = node
        )
    }
}

private fun DrawScope.drawGamingIcon(
    center: Offset,
    iconSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    progress: Float
) {
    val controllerWidth = iconSize * 0.8f
    val controllerHeight = iconSize * 0.5f
    
    // Controller body
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor)
        ),
        topLeft = Offset(center.x - controllerWidth / 2, center.y - controllerHeight / 2),
        size = Size(controllerWidth, controllerHeight),
        cornerRadius = CornerRadius(controllerHeight / 3)
    )
    
    // D-pad
    val dpadSize = iconSize / 8
    val dpadCenter = Offset(center.x - controllerWidth / 4, center.y)
    
    drawRoundRect(
        color = primaryColor.copy(alpha = 0.4f),
        topLeft = Offset(dpadCenter.x - dpadSize / 4, dpadCenter.y - dpadSize),
        size = Size(dpadSize / 2, dpadSize * 2),
        cornerRadius = CornerRadius(2f)
    )
    drawRoundRect(
        color = primaryColor.copy(alpha = 0.4f),
        topLeft = Offset(dpadCenter.x - dpadSize, dpadCenter.y - dpadSize / 4),
        size = Size(dpadSize * 2, dpadSize / 2),
        cornerRadius = CornerRadius(2f)
    )
    
    // Buttons with animation
    val buttonRadius = iconSize / 16
    val buttonCenter = Offset(center.x + controllerWidth / 4, center.y)
    val animPulse = 1f + sin(progress * 2 * PI.toFloat()) * 0.2f
    
    listOf(
        Offset(buttonCenter.x, buttonCenter.y - buttonRadius * 1.5f),
        Offset(buttonCenter.x + buttonRadius * 1.5f, buttonCenter.y),
        Offset(buttonCenter.x, buttonCenter.y + buttonRadius * 1.5f),
        Offset(buttonCenter.x - buttonRadius * 1.5f, buttonCenter.y)
    ).forEachIndexed { index, pos ->
        val pulse = if (index == (progress * 4).toInt() % 4) animPulse else 1f
        drawCircle(
            color = secondaryColor.copy(alpha = 0.6f),
            radius = buttonRadius * pulse,
            center = pos
        )
    }
}

private fun DrawScope.drawProductivityIcon(
    center: Offset,
    iconSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    progress: Float
) {
    val checklistWidth = iconSize * 0.6f
    val lineHeight = iconSize / 6
    val startY = center.y - iconSize / 3
    
    // Checklist lines
    for (i in 0..2) {
        val y = startY + i * lineHeight
        val lineProgress = ((progress * 3 - i).coerceIn(0f, 1f))
        
        // Checkbox
        drawRoundRect(
            color = if (lineProgress > 0.5f) primaryColor else primaryColor.copy(alpha = 0.4f),
            topLeft = Offset(center.x - checklistWidth / 2, y - lineHeight / 4),
            size = Size(lineHeight / 2, lineHeight / 2),
            cornerRadius = CornerRadius(2f)
        )
        
        // Checkmark
        if (lineProgress > 0.5f) {
            val checkPath = Path().apply {
                val boxStart = center.x - checklistWidth / 2 + 2
                val boxY = y
                moveTo(boxStart + 2, boxY)
                lineTo(boxStart + lineHeight / 6, boxY + lineHeight / 6)
                lineTo(boxStart + lineHeight / 3, boxY - lineHeight / 6)
            }
            drawPath(
                path = checkPath,
                color = secondaryColor,
                style = Stroke(width = 2f, cap = StrokeCap.Round)
            )
        }
        
        // Line
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(primaryColor.copy(alpha = 0.6f), secondaryColor.copy(alpha = 0.3f))
            ),
            topLeft = Offset(center.x - checklistWidth / 2 + lineHeight, y - lineHeight / 8),
            size = Size(checklistWidth - lineHeight - 8, lineHeight / 4),
            cornerRadius = CornerRadius(2f)
        )
    }
}

private fun DrawScope.drawUtilityIcon(
    center: Offset,
    iconSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    progress: Float
) {
    val wrenchLength = iconSize * 0.7f
    val wrenchWidth = iconSize / 6
    val rotation = progress * 30f - 15f
    
    rotate(rotation, center) {
        // Wrench handle
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            ),
            topLeft = Offset(center.x - wrenchWidth / 2, center.y - wrenchLength / 4),
            size = Size(wrenchWidth, wrenchLength / 2),
            cornerRadius = CornerRadius(wrenchWidth / 4)
        )
        
        // Wrench head
        val headPath = Path().apply {
            val headTop = center.y - wrenchLength / 4
            val headWidth = wrenchWidth * 1.5f
            
            moveTo(center.x - headWidth / 2, headTop)
            lineTo(center.x - headWidth / 2, headTop - wrenchLength / 4)
            lineTo(center.x - wrenchWidth / 4, headTop - wrenchLength / 4)
            lineTo(center.x - wrenchWidth / 4, headTop - wrenchLength / 6)
            lineTo(center.x + wrenchWidth / 4, headTop - wrenchLength / 6)
            lineTo(center.x + wrenchWidth / 4, headTop - wrenchLength / 4)
            lineTo(center.x + headWidth / 2, headTop - wrenchLength / 4)
            lineTo(center.x + headWidth / 2, headTop)
            close()
        }
        
        drawPath(
            path = headPath,
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            )
        )
    }
}

private fun DrawScope.drawAccessibilityIcon(
    center: Offset,
    iconSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    progress: Float
) {
    val personRadius = iconSize / 3
    val pulse = 1f + sin(progress * 2 * PI.toFloat()) * 0.1f
    
    // Head
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(primaryColor, secondaryColor)
        ),
        radius = personRadius / 3 * pulse,
        center = Offset(center.x, center.y - personRadius / 2)
    )
    
    // Body
    drawLine(
        brush = Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor)
        ),
        start = Offset(center.x, center.y - personRadius / 4),
        end = Offset(center.x, center.y + personRadius / 2),
        strokeWidth = 4f,
        cap = StrokeCap.Round
    )
    
    // Arms
    drawLine(
        brush = Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor)
        ),
        start = Offset(center.x - personRadius / 2, center.y),
        end = Offset(center.x + personRadius / 2, center.y),
        strokeWidth = 4f,
        cap = StrokeCap.Round
    )
    
    // Legs
    drawLine(
        color = primaryColor,
        start = Offset(center.x, center.y + personRadius / 2),
        end = Offset(center.x - personRadius / 3, center.y + personRadius),
        strokeWidth = 4f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = secondaryColor,
        start = Offset(center.x, center.y + personRadius / 2),
        end = Offset(center.x + personRadius / 3, center.y + personRadius),
        strokeWidth = 4f,
        cap = StrokeCap.Round
    )
    
    // Accessibility rings
    listOf(0.6f, 0.8f, 1f).forEachIndexed { index, scale ->
        val alpha = (1f - scale) * 0.5f * pulse
        drawCircle(
            color = primaryColor.copy(alpha = alpha),
            radius = personRadius * scale * 1.5f,
            center = center,
            style = Stroke(width = 2f)
        )
    }
}

private fun DrawScope.drawTestingIcon(
    center: Offset,
    iconSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    progress: Float
) {
    val flaskHeight = iconSize * 0.7f
    val flaskWidth = iconSize * 0.4f
    val neckWidth = flaskWidth * 0.4f
    val liquidLevel = 0.3f + progress * 0.3f
    
    // Flask outline
    val flaskPath = Path().apply {
        val top = center.y - flaskHeight / 2
        val bottom = center.y + flaskHeight / 2
        val neckHeight = flaskHeight * 0.3f
        
        moveTo(center.x - neckWidth / 2, top)
        lineTo(center.x - neckWidth / 2, top + neckHeight)
        lineTo(center.x - flaskWidth / 2, bottom - flaskWidth / 4)
        quadraticTo(
            center.x - flaskWidth / 2, bottom,
            center.x, bottom
        )
        quadraticTo(
            center.x + flaskWidth / 2, bottom,
            center.x + flaskWidth / 2, bottom - flaskWidth / 4
        )
        lineTo(center.x + neckWidth / 2, top + neckHeight)
        lineTo(center.x + neckWidth / 2, top)
        close()
    }
    
    drawPath(
        path = flaskPath,
        brush = Brush.linearGradient(
            colors = listOf(primaryColor.copy(alpha = 0.3f), secondaryColor.copy(alpha = 0.3f))
        )
    )
    
    drawPath(
        path = flaskPath,
        color = primaryColor,
        style = Stroke(width = 3f)
    )
    
    // Bubbles
    val bubbleCount = 3
    for (i in 0 until bubbleCount) {
        val bubbleProgress = (progress + i * 0.33f) % 1f
        val bubbleY = center.y + flaskHeight / 4 - bubbleProgress * flaskHeight / 2
        val bubbleX = center.x + sin(bubbleProgress * 4 * PI.toFloat()) * flaskWidth / 6
        val bubbleRadius = iconSize / 20 * (1f - bubbleProgress * 0.5f)
        
        if (bubbleY > center.y - flaskHeight / 6) {
            drawCircle(
                color = secondaryColor.copy(alpha = 0.6f * (1f - bubbleProgress)),
                radius = bubbleRadius,
                center = Offset(bubbleX, bubbleY)
            )
        }
    }
}

private fun DrawScope.drawCustomIcon(
    center: Offset,
    iconSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    progress: Float
) {
    val starPoints = 5
    val outerRadius = iconSize / 2.5f
    val innerRadius = outerRadius / 2.5f
    val rotation = progress * 360f
    
    rotate(rotation, center) {
        val path = Path().apply {
            for (i in 0 until starPoints * 2) {
                val angle = (i * 180f / starPoints - 90f) * (PI / 180f).toFloat()
                val radius = if (i % 2 == 0) outerRadius else innerRadius
                val x = center.x + radius * cos(angle)
                val y = center.y + radius * sin(angle)
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        
        drawPath(
            path = path,
            brush = Brush.radialGradient(
                colors = listOf(secondaryColor, primaryColor),
                center = center
            )
        )
    }
}

private fun DrawScope.drawSystemIcon(
    center: Offset,
    iconSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    progress: Float
) {
    val screenWidth = iconSize * 0.7f
    val screenHeight = iconSize * 0.5f
    val borderRadius = iconSize / 12
    
    // Monitor frame
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor)
        ),
        topLeft = Offset(center.x - screenWidth / 2, center.y - screenHeight / 2 - iconSize / 8),
        size = Size(screenWidth, screenHeight),
        cornerRadius = CornerRadius(borderRadius),
        style = Stroke(width = 3f)
    )
    
    // Screen content - blinking cursor
    val cursorVisible = (progress * 2).toInt() % 2 == 0
    if (cursorVisible) {
        drawRoundRect(
            color = primaryColor.copy(alpha = 0.8f),
            topLeft = Offset(center.x - screenWidth / 4, center.y - screenHeight / 4 - iconSize / 8),
            size = Size(3f, screenHeight / 3),
            cornerRadius = CornerRadius(1f)
        )
    }
    
    // Code lines
    for (i in 0..2) {
        val lineWidth = screenWidth / 2 - i * screenWidth / 8
        drawRoundRect(
            color = secondaryColor.copy(alpha = 0.4f),
            topLeft = Offset(
                center.x - screenWidth / 4 + 8,
                center.y - screenHeight / 3 + i * screenHeight / 5 - iconSize / 8
            ),
            size = Size(lineWidth, 3f),
            cornerRadius = CornerRadius(1f)
        )
    }
    
    // Stand
    drawRoundRect(
        color = primaryColor.copy(alpha = 0.8f),
        topLeft = Offset(center.x - iconSize / 20, center.y + screenHeight / 2 - iconSize / 8),
        size = Size(iconSize / 10, iconSize / 6),
        cornerRadius = CornerRadius(2f)
    )
    
    // Base
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor)
        ),
        topLeft = Offset(center.x - screenWidth / 4, center.y + screenHeight / 2 + iconSize / 12 - iconSize / 8),
        size = Size(screenWidth / 2, iconSize / 16),
        cornerRadius = CornerRadius(4f)
    )
}

private fun DrawScope.drawNavigationIcon(
    center: Offset,
    iconSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    progress: Float
) {
    val arrowSize = iconSize / 2
    val bounce = sin(progress * 2 * PI.toFloat()) * iconSize / 12
    
    // Arrow pointing up (navigation)
    val arrowPath = Path().apply {
        moveTo(center.x, center.y - arrowSize / 2 + bounce)
        lineTo(center.x + arrowSize / 2, center.y + arrowSize / 4 + bounce)
        lineTo(center.x + arrowSize / 6, center.y + arrowSize / 4 + bounce)
        lineTo(center.x + arrowSize / 6, center.y + arrowSize / 2 + bounce)
        lineTo(center.x - arrowSize / 6, center.y + arrowSize / 2 + bounce)
        lineTo(center.x - arrowSize / 6, center.y + arrowSize / 4 + bounce)
        lineTo(center.x - arrowSize / 2, center.y + arrowSize / 4 + bounce)
        close()
    }
    
    drawPath(
        path = arrowPath,
        brush = Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor),
            start = Offset(center.x, center.y - arrowSize / 2),
            end = Offset(center.x, center.y + arrowSize / 2)
        )
    )
    
    // Motion lines
    val lineAlpha = 0.3f + progress * 0.3f
    for (i in 0..2) {
        val lineY = center.y + arrowSize / 2 + iconSize / 8 + i * iconSize / 10 + bounce
        val lineWidth = arrowSize / 3 - i * arrowSize / 12
        
        drawLine(
            color = primaryColor.copy(alpha = lineAlpha * (1f - i * 0.3f)),
            start = Offset(center.x - lineWidth / 2, lineY),
            end = Offset(center.x + lineWidth / 2, lineY),
            strokeWidth = 2f,
            cap = StrokeCap.Round
        )
    }
}

// endregion

// region Previews

@Preview(showBackground = true, backgroundColor = 0xFF1A1A2E)
@Composable
private fun CategoryIconsPreview() {
    AutoMateTheme {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MacroCategory.entries.chunked(5).forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { category ->
                        CategoryIcon(
                            category = category,
                            animated = true
                        )
                    }
                }
            }
        }
    }
}

// endregion
