package hieu9779.automate.core.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AutoMateTheme

/**
 * Empty state illustration types for different scenarios.
 */
enum class EmptyStateType {
    NO_MACROS,
    NO_GROUPS,
    NO_TEMPLATES,
    NO_SEARCH_RESULTS,
    NO_ACTIONS,
    ERROR,
    OFFLINE,
    LOADING_FAILED
}

private val EaseInOutSine = CubicBezierEasing(0.37f, 0f, 0.63f, 1f)

/**
 * Glass-styled empty state illustration with animated elements.
 * Provides consistent empty states across the app.
 */
@Composable
fun GlassEmptyStateIllustration(
    type: EmptyStateType,
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
    title: String,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(size),
            contentAlignment = Alignment.Center
        ) {
            when (type) {
                EmptyStateType.NO_MACROS -> NoMacrosIllustration()
                EmptyStateType.NO_GROUPS -> NoGroupsIllustration()
                EmptyStateType.NO_TEMPLATES -> NoTemplatesIllustration()
                EmptyStateType.NO_SEARCH_RESULTS -> NoSearchResultsIllustration()
                EmptyStateType.NO_ACTIONS -> NoActionsIllustration()
                EmptyStateType.ERROR -> ErrorIllustration()
                EmptyStateType.OFFLINE -> OfflineIllustration()
                EmptyStateType.LOADING_FAILED -> LoadingFailedIllustration()
            }
        }
        
        Spacer(modifier = Modifier.height(24.dp))
        
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        
        if (subtitle != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp)
            )
        }
        
        if (action != null) {
            Spacer(modifier = Modifier.height(24.dp))
            action()
        }
    }
}

@Composable
private fun NoMacrosIllustration() {
    val infiniteTransition = rememberInfiniteTransition(label = "no_macros")
    
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    
    val glowAlpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow"
    )
    
    val extendedColors = AutoMateTheme.extendedColors
    val primaryColor = extendedColors.gradientPrimaryStart
    val secondaryColor = extendedColors.gradientPrimaryEnd
    val surfaceColor = extendedColors.glassSurface
    
    Canvas(modifier = Modifier.fillMaxSize()) {
        val center = Offset(size.width / 2, size.height / 2)
        val baseRadius = size.minDimension / 3 * pulseScale
        
        // Glow effect
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryColor.copy(alpha = glowAlpha * 0.3f),
                    Color.Transparent
                ),
                center = center,
                radius = baseRadius * 1.5f
            ),
            radius = baseRadius * 1.5f,
            center = center
        )
        
        // Glass circle background
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    surfaceColor.copy(alpha = 0.3f),
                    surfaceColor.copy(alpha = 0.1f)
                )
            ),
            radius = baseRadius,
            center = center
        )
        
        // Circle border
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    primaryColor.copy(alpha = 0.6f),
                    secondaryColor.copy(alpha = 0.3f)
                )
            ),
            radius = baseRadius,
            center = center,
            style = Stroke(width = 3f)
        )
        
        // Play icon triangle
        val trianglePath = Path().apply {
            val iconSize = baseRadius * 0.5f
            moveTo(center.x - iconSize * 0.3f, center.y - iconSize * 0.5f)
            lineTo(center.x + iconSize * 0.6f, center.y)
            lineTo(center.x - iconSize * 0.3f, center.y + iconSize * 0.5f)
            close()
        }
        
        drawPath(
            path = trianglePath,
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            )
        )
        
        // Plus sign
        val plusOffset = Offset(center.x + baseRadius * 0.7f, center.y - baseRadius * 0.7f)
        val plusSize = baseRadius * 0.3f
        
        drawCircle(
            color = secondaryColor,
            radius = plusSize,
            center = plusOffset
        )
        
        drawLine(
            color = Color.White,
            start = Offset(plusOffset.x - plusSize * 0.5f, plusOffset.y),
            end = Offset(plusOffset.x + plusSize * 0.5f, plusOffset.y),
            strokeWidth = 3f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White,
            start = Offset(plusOffset.x, plusOffset.y - plusSize * 0.5f),
            end = Offset(plusOffset.x, plusOffset.y + plusSize * 0.5f),
            strokeWidth = 3f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun NoGroupsIllustration() {
    val infiniteTransition = rememberInfiniteTransition(label = "no_groups")
    
    val floatOffset by infiniteTransition.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(2500, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "float"
    )
    
    val extendedColors = AutoMateTheme.extendedColors
    val primaryColor = extendedColors.gradientPrimaryStart
    val secondaryColor = extendedColors.gradientPrimaryEnd
    val surfaceColor = extendedColors.glassSurface
    
    Canvas(modifier = Modifier.fillMaxSize()) {
        val centerX = size.width / 2
        val baseY = size.height / 2
        val cardWidth = size.width * 0.5f
        val cardHeight = size.height * 0.15f
        
        for (i in 2 downTo 0) {
            val yOffset = baseY + (i - 1) * cardHeight * 0.4f + floatOffset * (3 - i) * 0.3f
            val alpha = 0.3f + (2 - i) * 0.2f
            
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.1f),
                topLeft = Offset(centerX - cardWidth / 2 + 4, yOffset + 4),
                size = Size(cardWidth, cardHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f)
            )
            
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        surfaceColor.copy(alpha = alpha),
                        surfaceColor.copy(alpha = alpha * 0.5f)
                    )
                ),
                topLeft = Offset(centerX - cardWidth / 2, yOffset),
                size = Size(cardWidth, cardHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f)
            )
            
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = alpha),
                        secondaryColor.copy(alpha = alpha * 0.5f)
                    )
                ),
                topLeft = Offset(centerX - cardWidth / 2, yOffset),
                size = Size(cardWidth, cardHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f),
                style = Stroke(width = 2f)
            )
            
            if (i == 0) {
                val lineY = yOffset + cardHeight / 2
                drawLine(
                    color = primaryColor.copy(alpha = 0.3f),
                    start = Offset(centerX - cardWidth / 2 + 16, lineY),
                    end = Offset(centerX + cardWidth / 4, lineY),
                    strokeWidth = 4f,
                    cap = StrokeCap.Round
                )
            }
        }
        
        val tabPath = Path().apply {
            moveTo(centerX - cardWidth / 2, baseY - cardHeight * 0.8f + floatOffset)
            lineTo(centerX - cardWidth / 4, baseY - cardHeight * 0.8f + floatOffset)
            lineTo(centerX - cardWidth / 6, baseY - cardHeight * 0.4f + floatOffset)
            lineTo(centerX - cardWidth / 2, baseY - cardHeight * 0.4f + floatOffset)
            close()
        }
        
        drawPath(
            path = tabPath,
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            )
        )
    }
}

@Composable
private fun NoTemplatesIllustration() {
    val infiniteTransition = rememberInfiniteTransition(label = "no_templates")
    
    val rotation by infiniteTransition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(3000, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "rotation"
    )
    
    val extendedColors = AutoMateTheme.extendedColors
    val primaryColor = extendedColors.gradientPrimaryStart
    val secondaryColor = extendedColors.gradientPrimaryEnd
    val surfaceColor = extendedColors.glassSurface
    
    Canvas(modifier = Modifier.fillMaxSize()) {
        val center = Offset(size.width / 2, size.height / 2)
        val gridSize = size.minDimension * 0.6f
        
        rotate(rotation, center) {
            val cellSize = gridSize / 3
            val startX = center.x - gridSize / 2
            val startY = center.y - gridSize / 2
            
            for (row in 0 until 2) {
                for (col in 0 until 2) {
                    val cellX = startX + col * cellSize + cellSize * 0.1f
                    val cellY = startY + row * cellSize + cellSize * 0.1f
                    val rectSize = cellSize * 0.8f
                    val alpha = 0.3f + (row + col) * 0.1f
                    
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                surfaceColor.copy(alpha = alpha),
                                surfaceColor.copy(alpha = alpha * 0.5f)
                            )
                        ),
                        topLeft = Offset(cellX, cellY),
                        size = Size(rectSize, rectSize),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f)
                    )
                    
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                primaryColor.copy(alpha = alpha),
                                secondaryColor.copy(alpha = alpha * 0.5f)
                            )
                        ),
                        topLeft = Offset(cellX, cellY),
                        size = Size(rectSize, rectSize),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f),
                        style = Stroke(width = 1.5f)
                    )
                }
            }
            
            val arrowSize = gridSize * 0.25f
            
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(primaryColor, secondaryColor)
                ),
                radius = arrowSize,
                center = center
            )
            
            drawLine(
                color = Color.White,
                start = Offset(center.x, center.y - arrowSize * 0.4f),
                end = Offset(center.x, center.y + arrowSize * 0.2f),
                strokeWidth = 4f,
                cap = StrokeCap.Round
            )
            
            val headPath = Path().apply {
                moveTo(center.x - arrowSize * 0.3f, center.y)
                lineTo(center.x, center.y + arrowSize * 0.4f)
                lineTo(center.x + arrowSize * 0.3f, center.y)
            }
            drawPath(
                path = headPath,
                color = Color.White,
                style = Stroke(width = 4f, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun NoSearchResultsIllustration() {
    val infiniteTransition = rememberInfiniteTransition(label = "no_search")
    
    val searchOffset by infiniteTransition.animateFloat(
        initialValue = -8f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "search_offset"
    )
    
    val extendedColors = AutoMateTheme.extendedColors
    val primaryColor = extendedColors.gradientPrimaryStart
    val secondaryColor = extendedColors.gradientPrimaryEnd
    val surfaceColor = extendedColors.glassSurface
    
    Canvas(modifier = Modifier.fillMaxSize()) {
        val center = Offset(size.width / 2, size.height / 2)
        val glassRadius = size.minDimension * 0.2f
        val handleLength = glassRadius * 0.8f
        val animCenter = Offset(center.x + searchOffset, center.y)
        
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    surfaceColor.copy(alpha = 0.4f),
                    surfaceColor.copy(alpha = 0.1f)
                )
            ),
            radius = glassRadius,
            center = animCenter
        )
        
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            ),
            radius = glassRadius,
            center = animCenter,
            style = Stroke(width = 5f)
        )
        
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            ),
            start = Offset(
                animCenter.x + glassRadius * 0.7f,
                animCenter.y + glassRadius * 0.7f
            ),
            end = Offset(
                animCenter.x + glassRadius * 0.7f + handleLength * 0.7f,
                animCenter.y + glassRadius * 0.7f + handleLength * 0.7f
            ),
            strokeWidth = 8f,
            cap = StrokeCap.Round
        )
        
        drawCircle(
            color = primaryColor.copy(alpha = 0.3f),
            radius = glassRadius * 0.1f,
            center = Offset(animCenter.x, animCenter.y + glassRadius * 0.25f)
        )
        
        val questionPath = Path().apply {
            moveTo(animCenter.x - glassRadius * 0.15f, animCenter.y - glassRadius * 0.2f)
            quadraticBezierTo(
                animCenter.x - glassRadius * 0.15f, animCenter.y - glassRadius * 0.4f,
                animCenter.x, animCenter.y - glassRadius * 0.4f
            )
            quadraticBezierTo(
                animCenter.x + glassRadius * 0.2f, animCenter.y - glassRadius * 0.4f,
                animCenter.x + glassRadius * 0.1f, animCenter.y - glassRadius * 0.15f
            )
            quadraticBezierTo(
                animCenter.x, animCenter.y,
                animCenter.x, animCenter.y + glassRadius * 0.1f
            )
        }
        drawPath(
            path = questionPath,
            color = primaryColor.copy(alpha = 0.5f),
            style = Stroke(width = 3f, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun NoActionsIllustration() {
    val infiniteTransition = rememberInfiniteTransition(label = "no_actions")
    
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )
    
    val extendedColors = AutoMateTheme.extendedColors
    val primaryColor = extendedColors.gradientPrimaryStart
    val secondaryColor = extendedColors.gradientPrimaryEnd
    val surfaceColor = extendedColors.glassSurface
    
    Canvas(modifier = Modifier.fillMaxSize()) {
        val center = Offset(size.width / 2, size.height / 2)
        val boxSize = size.minDimension * 0.35f * scale
        
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    surfaceColor.copy(alpha = 0.3f),
                    surfaceColor.copy(alpha = 0.1f)
                )
            ),
            topLeft = Offset(center.x - boxSize / 2, center.y - boxSize / 2),
            size = Size(boxSize, boxSize),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(16f)
        )
        
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            ),
            topLeft = Offset(center.x - boxSize / 2, center.y - boxSize / 2),
            size = Size(boxSize, boxSize),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(16f),
            style = Stroke(width = 3f)
        )
        
        val lineSpacing = boxSize / 4
        for (i in 1..2) {
            val lineY = center.y - boxSize / 2 + lineSpacing * i + lineSpacing / 2
            drawLine(
                color = primaryColor.copy(alpha = 0.2f),
                start = Offset(center.x - boxSize / 3, lineY),
                end = Offset(center.x + boxSize / 3, lineY),
                strokeWidth = 2f,
                cap = StrokeCap.Round
            )
        }
        
        val plusSize = boxSize * 0.25f
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            ),
            start = Offset(center.x - plusSize / 2, center.y),
            end = Offset(center.x + plusSize / 2, center.y),
            strokeWidth = 4f,
            cap = StrokeCap.Round
        )
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            ),
            start = Offset(center.x, center.y - plusSize / 2),
            end = Offset(center.x, center.y + plusSize / 2),
            strokeWidth = 4f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun ErrorIllustration() {
    val infiniteTransition = rememberInfiniteTransition(label = "error")
    
    val shake by infiniteTransition.animateFloat(
        initialValue = -2f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(100, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
            initialStartOffset = StartOffset(3000)
        ),
        label = "shake"
    )
    
    val extendedColors = AutoMateTheme.extendedColors
    val errorColor = MaterialTheme.colorScheme.error
    val surfaceColor = extendedColors.glassSurface
    
    Canvas(modifier = Modifier.fillMaxSize()) {
        val center = Offset(size.width / 2 + shake, size.height / 2)
        val triangleSize = size.minDimension * 0.4f
        
        val trianglePath = Path().apply {
            moveTo(center.x, center.y - triangleSize / 2)
            lineTo(center.x + triangleSize / 2, center.y + triangleSize / 3)
            lineTo(center.x - triangleSize / 2, center.y + triangleSize / 3)
            close()
        }
        
        drawPath(
            path = trianglePath,
            brush = Brush.linearGradient(
                colors = listOf(
                    surfaceColor.copy(alpha = 0.3f),
                    surfaceColor.copy(alpha = 0.1f)
                )
            )
        )
        
        drawPath(
            path = trianglePath,
            color = errorColor,
            style = Stroke(width = 4f)
        )
        
        drawLine(
            color = errorColor,
            start = Offset(center.x, center.y - triangleSize * 0.15f),
            end = Offset(center.x, center.y + triangleSize * 0.05f),
            strokeWidth = 5f,
            cap = StrokeCap.Round
        )
        
        drawCircle(
            color = errorColor,
            radius = 4f,
            center = Offset(center.x, center.y + triangleSize * 0.15f)
        )
    }
}

@Composable
private fun OfflineIllustration() {
    val extendedColors = AutoMateTheme.extendedColors
    val primaryColor = extendedColors.gradientPrimaryStart
    val secondaryColor = extendedColors.gradientPrimaryEnd
    val surfaceColor = extendedColors.glassSurface
    val errorColor = MaterialTheme.colorScheme.error
    
    Canvas(modifier = Modifier.fillMaxSize()) {
        val center = Offset(size.width / 2, size.height / 2)
        val cloudWidth = size.minDimension * 0.5f
        val cloudHeight = cloudWidth * 0.5f
        val cloudCenterY = center.y - cloudHeight * 0.2f
        
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    surfaceColor.copy(alpha = 0.4f),
                    surfaceColor.copy(alpha = 0.1f)
                )
            ),
            radius = cloudWidth * 0.25f,
            center = Offset(center.x, cloudCenterY)
        )
        
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            ),
            radius = cloudWidth * 0.25f,
            center = Offset(center.x, cloudCenterY),
            style = Stroke(width = 3f)
        )
        
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    surfaceColor.copy(alpha = 0.3f),
                    surfaceColor.copy(alpha = 0.1f)
                )
            ),
            radius = cloudWidth * 0.18f,
            center = Offset(center.x - cloudWidth * 0.2f, cloudCenterY + cloudHeight * 0.1f)
        )
        
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(primaryColor.copy(alpha = 0.7f), secondaryColor.copy(alpha = 0.4f))
            ),
            radius = cloudWidth * 0.18f,
            center = Offset(center.x - cloudWidth * 0.2f, cloudCenterY + cloudHeight * 0.1f),
            style = Stroke(width = 2f)
        )
        
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    surfaceColor.copy(alpha = 0.3f),
                    surfaceColor.copy(alpha = 0.1f)
                )
            ),
            radius = cloudWidth * 0.15f,
            center = Offset(center.x + cloudWidth * 0.22f, cloudCenterY + cloudHeight * 0.12f)
        )
        
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(primaryColor.copy(alpha = 0.6f), secondaryColor.copy(alpha = 0.3f))
            ),
            radius = cloudWidth * 0.15f,
            center = Offset(center.x + cloudWidth * 0.22f, cloudCenterY + cloudHeight * 0.12f),
            style = Stroke(width = 2f)
        )
        
        val slashLength = cloudWidth * 0.7f
        drawLine(
            color = errorColor,
            start = Offset(center.x - slashLength / 2, center.y + slashLength / 4),
            end = Offset(center.x + slashLength / 2, center.y - slashLength / 4),
            strokeWidth = 4f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun LoadingFailedIllustration() {
    val infiniteTransition = rememberInfiniteTransition(label = "loading_failed")
    
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 30f,
        animationSpec = infiniteRepeatable(
            animation = tween(500, easing = EaseInOutSine),
            repeatMode = RepeatMode.Reverse
        ),
        label = "rotation"
    )
    
    val extendedColors = AutoMateTheme.extendedColors
    val primaryColor = extendedColors.gradientPrimaryStart
    val errorColor = MaterialTheme.colorScheme.error
    
    Canvas(modifier = Modifier.fillMaxSize()) {
        val center = Offset(size.width / 2, size.height / 2)
        val radius = size.minDimension * 0.25f
        
        rotate(rotation, center) {
            drawArc(
                brush = Brush.linearGradient(
                    colors = listOf(primaryColor, primaryColor.copy(alpha = 0.3f))
                ),
                startAngle = 0f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = 6f, cap = StrokeCap.Round)
            )
        }
        
        val xSize = radius * 0.4f
        drawLine(
            color = errorColor,
            start = Offset(center.x - xSize, center.y - xSize),
            end = Offset(center.x + xSize, center.y + xSize),
            strokeWidth = 4f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = errorColor,
            start = Offset(center.x + xSize, center.y - xSize),
            end = Offset(center.x - xSize, center.y + xSize),
            strokeWidth = 4f,
            cap = StrokeCap.Round
        )
    }
}
