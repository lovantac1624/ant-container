package hieu9779.automate.core.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
 * Onboarding illustrations with glassmorphism style and animations.
 * These are used in the onboarding flow to introduce app features.
 */

/**
 * Onboarding step types.
 */
enum class OnboardingStep {
    WELCOME,
    CREATE_MACRO,
    RECORD_ACTIONS,
    ORGANIZE,
    TEMPLATES,
    ACCESSIBILITY_SERVICE,
    OVERLAY_PERMISSION,
    READY
}

/**
 * Main onboarding illustration composable.
 */
@Composable
fun OnboardingIllustration(
    step: OnboardingStep,
    modifier: Modifier = Modifier,
    size: Dp = 280.dp
) {
    val primaryColor = AutoMateTheme.extendedColors.gradientPrimaryStart
    val secondaryColor = AutoMateTheme.extendedColors.gradientPrimaryEnd
    val accentColor = AutoMateTheme.extendedColors.gradientSuccessStart
    val surfaceColor = AutoMateTheme.extendedColors.glassSurface
    
    val infiniteTransition = rememberInfiniteTransition(label = "onboarding")
    
    val progress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(4000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "progress"
    )
    
    val breathe by infiniteTransition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )
    
    Canvas(modifier = modifier.size(size)) {
        val canvasSize = this.size.minDimension
        val center = Offset(canvasSize / 2, canvasSize / 2)
        
        // Glass background with gradient
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    surfaceColor.copy(alpha = 0.2f),
                    surfaceColor.copy(alpha = 0.05f),
                    Color.Transparent
                ),
                center = center,
                radius = canvasSize / 2
            )
        )
        
        when (step) {
            OnboardingStep.WELCOME -> drawWelcomeIllustration(
                center, canvasSize, primaryColor, secondaryColor, accentColor, progress, breathe
            )
            OnboardingStep.CREATE_MACRO -> drawCreateMacroIllustration(
                center, canvasSize, primaryColor, secondaryColor, accentColor, progress, breathe
            )
            OnboardingStep.RECORD_ACTIONS -> drawRecordActionsIllustration(
                center, canvasSize, primaryColor, secondaryColor, accentColor, progress, breathe
            )
            OnboardingStep.ORGANIZE -> drawOrganizeIllustration(
                center, canvasSize, primaryColor, secondaryColor, accentColor, progress, breathe
            )
            OnboardingStep.TEMPLATES -> drawTemplatesIllustration(
                center, canvasSize, primaryColor, secondaryColor, accentColor, progress, breathe
            )
            OnboardingStep.ACCESSIBILITY_SERVICE -> drawAccessibilityServiceIllustration(
                center, canvasSize, primaryColor, secondaryColor, accentColor, progress, breathe
            )
            OnboardingStep.OVERLAY_PERMISSION -> drawOverlayPermissionIllustration(
                center, canvasSize, primaryColor, secondaryColor, accentColor, progress, breathe
            )
            OnboardingStep.READY -> drawReadyIllustration(
                center, canvasSize, primaryColor, secondaryColor, accentColor, progress, breathe
            )
        }
    }
}

// region Illustration Drawing Functions

private fun DrawScope.drawWelcomeIllustration(
    center: Offset,
    canvasSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    accentColor: Color,
    progress: Float,
    breathe: Float
) {
    val logoSize = canvasSize * 0.35f * breathe
    
    // Animated rings
    for (i in 0..2) {
        val ringProgress = (progress + i * 0.33f) % 1f
        val ringRadius = logoSize * (0.8f + ringProgress * 0.8f)
        val ringAlpha = (1f - ringProgress) * 0.4f
        
        drawCircle(
            color = primaryColor.copy(alpha = ringAlpha),
            radius = ringRadius,
            center = center,
            style = Stroke(width = 3f)
        )
    }
    
    // Robot head (app logo representation)
    val headWidth = logoSize * 0.7f
    val headHeight = logoSize * 0.6f
    
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor),
            start = Offset(center.x - headWidth / 2, center.y - headHeight / 2),
            end = Offset(center.x + headWidth / 2, center.y + headHeight / 2)
        ),
        topLeft = Offset(center.x - headWidth / 2, center.y - headHeight / 2),
        size = Size(headWidth, headHeight),
        cornerRadius = CornerRadius(headHeight / 4)
    )
    
    // Eyes - animated blinking
    val eyeSize = logoSize * 0.12f
    val eyeY = center.y - headHeight / 8
    val blinkPhase = (progress * 4) % 1f
    val eyeHeight = if (blinkPhase > 0.9f) eyeSize * 0.2f else eyeSize
    
    // Left eye
    drawOval(
        color = accentColor,
        topLeft = Offset(center.x - headWidth / 4 - eyeSize / 2, eyeY - eyeHeight / 2),
        size = Size(eyeSize, eyeHeight)
    )
    
    // Right eye
    drawOval(
        color = accentColor,
        topLeft = Offset(center.x + headWidth / 4 - eyeSize / 2, eyeY - eyeHeight / 2),
        size = Size(eyeSize, eyeHeight)
    )
    
    // Smile
    val smilePath = Path().apply {
        val smileY = center.y + headHeight / 8
        val smileWidth = headWidth / 3
        moveTo(center.x - smileWidth / 2, smileY)
        quadraticTo(
            center.x, smileY + logoSize * 0.08f,
            center.x + smileWidth / 2, smileY
        )
    }
    
    drawPath(
        path = smilePath,
        color = accentColor,
        style = Stroke(width = 4f, cap = StrokeCap.Round)
    )
    
    // Antenna
    val antennaTop = center.y - headHeight / 2 - logoSize * 0.15f
    drawLine(
        color = primaryColor,
        start = Offset(center.x, center.y - headHeight / 2),
        end = Offset(center.x, antennaTop),
        strokeWidth = 4f,
        cap = StrokeCap.Round
    )
    
    val antennaBob = sin(progress * 2 * PI.toFloat()) * 3f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accentColor, secondaryColor)
        ),
        radius = logoSize * 0.08f,
        center = Offset(center.x, antennaTop + antennaBob)
    )
}

private fun DrawScope.drawCreateMacroIllustration(
    center: Offset,
    canvasSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    accentColor: Color,
    progress: Float,
    breathe: Float
) {
    val phoneWidth = canvasSize * 0.35f
    val phoneHeight = canvasSize * 0.6f
    
    // Phone frame
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(primaryColor.copy(alpha = 0.3f), secondaryColor.copy(alpha = 0.3f))
        ),
        topLeft = Offset(center.x - phoneWidth / 2, center.y - phoneHeight / 2),
        size = Size(phoneWidth, phoneHeight),
        cornerRadius = CornerRadius(phoneWidth / 8)
    )
    
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor)
        ),
        topLeft = Offset(center.x - phoneWidth / 2, center.y - phoneHeight / 2),
        size = Size(phoneWidth, phoneHeight),
        cornerRadius = CornerRadius(phoneWidth / 8),
        style = Stroke(width = 4f)
    )
    
    // FAB (Floating Action Button) with + sign
    val fabRadius = canvasSize * 0.08f * breathe
    val fabCenter = Offset(
        center.x + phoneWidth / 3,
        center.y + phoneHeight / 3
    )
    
    // FAB glow
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accentColor.copy(alpha = 0.4f), Color.Transparent),
            center = fabCenter
        ),
        radius = fabRadius * 1.5f,
        center = fabCenter
    )
    
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accentColor, secondaryColor)
        ),
        radius = fabRadius,
        center = fabCenter
    )
    
    // Plus sign
    val plusSize = fabRadius * 0.6f
    drawLine(
        color = Color.White,
        start = Offset(fabCenter.x - plusSize, fabCenter.y),
        end = Offset(fabCenter.x + plusSize, fabCenter.y),
        strokeWidth = 4f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color.White,
        start = Offset(fabCenter.x, fabCenter.y - plusSize),
        end = Offset(fabCenter.x, fabCenter.y + plusSize),
        strokeWidth = 4f,
        cap = StrokeCap.Round
    )
    
    // Animated sparkles around FAB
    for (i in 0..3) {
        val angle = (progress * 360f + i * 90f) * (PI / 180f).toFloat()
        val sparkleRadius = fabRadius * 1.8f
        val sparklePos = Offset(
            fabCenter.x + cos(angle) * sparkleRadius,
            fabCenter.y + sin(angle) * sparkleRadius
        )
        val sparkleAlpha = (sin(progress * 4 * PI.toFloat() + i) + 1f) / 2f * 0.8f
        
        drawCircle(
            color = accentColor.copy(alpha = sparkleAlpha),
            radius = canvasSize * 0.015f,
            center = sparklePos
        )
    }
    
    // List items on phone
    val itemHeight = phoneHeight / 8
    val itemWidth = phoneWidth * 0.7f
    val startY = center.y - phoneHeight / 4
    
    for (i in 0..2) {
        val itemY = startY + i * itemHeight * 1.3f
        val itemAlpha = 0.3f + (1f - i * 0.2f) * 0.3f
        
        drawRoundRect(
            color = primaryColor.copy(alpha = itemAlpha),
            topLeft = Offset(center.x - itemWidth / 2, itemY),
            size = Size(itemWidth, itemHeight),
            cornerRadius = CornerRadius(itemHeight / 4)
        )
    }
}

private fun DrawScope.drawRecordActionsIllustration(
    center: Offset,
    canvasSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    accentColor: Color,
    progress: Float,
    breathe: Float
) {
    // Recording circle (big pulsing)
    val recordRadius = canvasSize * 0.15f * breathe
    
    // Pulse rings
    for (i in 0..2) {
        val ringProgress = (progress + i * 0.33f) % 1f
        val ringRadius = recordRadius * (1f + ringProgress * 0.8f)
        val ringAlpha = (1f - ringProgress) * 0.5f
        
        drawCircle(
            color = Color.Red.copy(alpha = ringAlpha),
            radius = ringRadius,
            center = center,
            style = Stroke(width = 3f)
        )
    }
    
    // Main record button
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color.Red.copy(alpha = 0.9f), Color.Red.copy(alpha = 0.6f))
        ),
        radius = recordRadius * 0.7f,
        center = center
    )
    
    // Finger tap animation
    val fingerSize = canvasSize * 0.12f
    val tapProgress = (progress * 2) % 1f
    val fingerY = center.y + canvasSize * 0.25f - sin(tapProgress * PI.toFloat()) * canvasSize * 0.1f
    val fingerScale = if (tapProgress > 0.4f && tapProgress < 0.6f) 0.9f else 1f
    
    // Finger shape
    val fingerPath = Path().apply {
        val fingerTop = fingerY - fingerSize
        val fingerBottom = fingerY + fingerSize / 2
        
        moveTo(center.x, fingerTop)
        quadraticTo(
            center.x + fingerSize / 2, fingerTop + fingerSize / 3,
            center.x + fingerSize / 2, fingerY
        )
        lineTo(center.x + fingerSize / 3, fingerBottom)
        lineTo(center.x - fingerSize / 3, fingerBottom)
        lineTo(center.x - fingerSize / 2, fingerY)
        quadraticTo(
            center.x - fingerSize / 2, fingerTop + fingerSize / 3,
            center.x, fingerTop
        )
        close()
    }
    
    scale(fingerScale, fingerScale, Offset(center.x, fingerY)) {
        drawPath(
            path = fingerPath,
            brush = Brush.linearGradient(
                colors = listOf(primaryColor, secondaryColor)
            )
        )
    }
    
    // Touch ripple when finger is down
    if (tapProgress > 0.4f && tapProgress < 0.7f) {
        val rippleProgress = (tapProgress - 0.4f) / 0.3f
        val rippleRadius = canvasSize * 0.05f * (1f + rippleProgress)
        
        drawCircle(
            color = accentColor.copy(alpha = 0.5f * (1f - rippleProgress)),
            radius = rippleRadius,
            center = Offset(center.x, center.y + canvasSize * 0.15f)
        )
    }
    
    // Action timeline at bottom
    val timelineY = center.y + canvasSize * 0.35f
    val timelineWidth = canvasSize * 0.6f
    
    drawLine(
        brush = Brush.horizontalGradient(
            colors = listOf(primaryColor.copy(alpha = 0.3f), secondaryColor.copy(alpha = 0.3f))
        ),
        start = Offset(center.x - timelineWidth / 2, timelineY),
        end = Offset(center.x + timelineWidth / 2, timelineY),
        strokeWidth = 4f,
        cap = StrokeCap.Round
    )
    
    // Action dots on timeline
    val dotCount = 4
    for (i in 0 until dotCount) {
        val dotProgress = i.toFloat() / (dotCount - 1)
        val dotX = center.x - timelineWidth / 2 + timelineWidth * dotProgress
        val isRecorded = progress > dotProgress
        
        drawCircle(
            color = if (isRecorded) accentColor else primaryColor.copy(alpha = 0.4f),
            radius = if (isRecorded) canvasSize * 0.02f else canvasSize * 0.015f,
            center = Offset(dotX, timelineY)
        )
    }
}

private fun DrawScope.drawOrganizeIllustration(
    center: Offset,
    canvasSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    accentColor: Color,
    progress: Float,
    breathe: Float
) {
    val folderWidth = canvasSize * 0.25f
    val folderHeight = canvasSize * 0.2f
    
    // Three folders with animation
    val folders = listOf(
        Triple(Offset(center.x - folderWidth * 0.8f, center.y - folderHeight * 0.6f), 0f, primaryColor),
        Triple(Offset(center.x, center.y), 0.33f, secondaryColor),
        Triple(Offset(center.x + folderWidth * 0.6f, center.y + folderHeight * 0.4f), 0.66f, accentColor)
    )
    
    folders.forEachIndexed { index, (basePos, delay, color) ->
        val animPhase = (progress + delay) % 1f
        val yOffset = sin(animPhase * 2 * PI.toFloat()) * canvasSize * 0.02f
        val pos = Offset(basePos.x, basePos.y + yOffset)
        val scale = 0.9f + (1f - kotlin.math.abs(animPhase - 0.5f) * 2f) * 0.1f
        
        scale(scale, scale, pos) {
            // Folder back
            val backPath = Path().apply {
                val tabWidth = folderWidth * 0.35f
                val tabHeight = folderHeight * 0.15f
                
                moveTo(pos.x - folderWidth / 2, pos.y - folderHeight / 2 + tabHeight)
                lineTo(pos.x - folderWidth / 2, pos.y - folderHeight / 2)
                lineTo(pos.x - folderWidth / 2 + tabWidth, pos.y - folderHeight / 2)
                lineTo(pos.x - folderWidth / 2 + tabWidth + tabHeight, pos.y - folderHeight / 2 + tabHeight)
                lineTo(pos.x + folderWidth / 2, pos.y - folderHeight / 2 + tabHeight)
                lineTo(pos.x + folderWidth / 2, pos.y + folderHeight / 2)
                lineTo(pos.x - folderWidth / 2, pos.y + folderHeight / 2)
                close()
            }
            
            drawPath(
                path = backPath,
                brush = Brush.linearGradient(
                    colors = listOf(color.copy(alpha = 0.8f), color.copy(alpha = 0.5f))
                )
            )
            
            // Folder front
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(color, color.copy(alpha = 0.7f))
                ),
                topLeft = Offset(pos.x - folderWidth / 2, pos.y - folderHeight / 4),
                size = Size(folderWidth, folderHeight * 0.75f),
                cornerRadius = CornerRadius(folderHeight / 10)
            )
            
            // File icons inside folder
            val fileSize = folderWidth * 0.15f
            for (j in 0..1) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.6f),
                    topLeft = Offset(
                        pos.x - folderWidth / 4 + j * folderWidth / 3,
                        pos.y - folderHeight / 8
                    ),
                    size = Size(fileSize, fileSize * 1.3f),
                    cornerRadius = CornerRadius(2f)
                )
            }
        }
    }
    
    // Connecting lines (organization flow)
    val lineAlpha = 0.3f + sin(progress * 2 * PI.toFloat()) * 0.2f
    for (i in 0 until folders.size - 1) {
        val start = folders[i].first
        val end = folders[i + 1].first
        
        drawLine(
            color = primaryColor.copy(alpha = lineAlpha),
            start = start,
            end = end,
            strokeWidth = 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), progress * 16f)
        )
    }
}

private fun DrawScope.drawTemplatesIllustration(
    center: Offset,
    canvasSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    accentColor: Color,
    progress: Float,
    breathe: Float
) {
    val cardWidth = canvasSize * 0.28f
    val cardHeight = canvasSize * 0.35f
    
    // Template cards in a fan arrangement
    val cardAngles = listOf(-15f, 0f, 15f)
    val cardOffsets = listOf(-0.15f, 0f, 0.15f)
    
    cardAngles.forEachIndexed { index, angle ->
        val animAngle = angle + sin(progress * 2 * PI.toFloat() + index) * 3f
        val xOffset = cardOffsets[index] * canvasSize
        val yOffset = kotlin.math.abs(cardOffsets[index]) * canvasSize * 0.3f
        val cardCenter = Offset(center.x + xOffset, center.y + yOffset)
        
        rotate(animAngle, cardCenter) {
            // Card shadow
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.2f),
                topLeft = Offset(
                    cardCenter.x - cardWidth / 2 + 4,
                    cardCenter.y - cardHeight / 2 + 4
                ),
                size = Size(cardWidth, cardHeight),
                cornerRadius = CornerRadius(cardWidth / 10)
            )
            
            // Card background
            val cardColors = when (index) {
                0 -> listOf(primaryColor.copy(alpha = 0.9f), primaryColor.copy(alpha = 0.6f))
                1 -> listOf(secondaryColor.copy(alpha = 0.9f), secondaryColor.copy(alpha = 0.6f))
                else -> listOf(accentColor.copy(alpha = 0.9f), accentColor.copy(alpha = 0.6f))
            }
            
            drawRoundRect(
                brush = Brush.linearGradient(colors = cardColors),
                topLeft = Offset(cardCenter.x - cardWidth / 2, cardCenter.y - cardHeight / 2),
                size = Size(cardWidth, cardHeight),
                cornerRadius = CornerRadius(cardWidth / 10)
            )
            
            // Template icon on card
            val iconSize = cardWidth * 0.3f
            val iconCenter = Offset(cardCenter.x, cardCenter.y - cardHeight / 6)
            
            when (index) {
                0 -> {
                    // Lightning bolt (quick action)
                    val boltPath = Path().apply {
                        moveTo(iconCenter.x + iconSize / 4, iconCenter.y - iconSize / 2)
                        lineTo(iconCenter.x - iconSize / 4, iconCenter.y)
                        lineTo(iconCenter.x, iconCenter.y)
                        lineTo(iconCenter.x - iconSize / 4, iconCenter.y + iconSize / 2)
                        lineTo(iconCenter.x + iconSize / 4, iconCenter.y)
                        lineTo(iconCenter.x, iconCenter.y)
                        close()
                    }
                    drawPath(boltPath, color = Color.White.copy(alpha = 0.9f))
                }
                1 -> {
                    // Loop (repeat)
                    drawArc(
                        color = Color.White.copy(alpha = 0.9f),
                        startAngle = 0f,
                        sweepAngle = 270f,
                        useCenter = false,
                        topLeft = Offset(iconCenter.x - iconSize / 3, iconCenter.y - iconSize / 3),
                        size = Size(iconSize * 0.66f, iconSize * 0.66f),
                        style = Stroke(width = 4f, cap = StrokeCap.Round)
                    )
                    // Arrow head
                    val arrowPath = Path().apply {
                        moveTo(iconCenter.x + iconSize / 6, iconCenter.y - iconSize / 4)
                        lineTo(iconCenter.x + iconSize / 3, iconCenter.y - iconSize / 3)
                        lineTo(iconCenter.x + iconSize / 4, iconCenter.y - iconSize / 8)
                    }
                    drawPath(arrowPath, color = Color.White.copy(alpha = 0.9f), style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                else -> {
                    // Star (favorite)
                    val starPath = Path().apply {
                        val points = 5
                        val outerR = iconSize / 3
                        val innerR = iconSize / 6
                        for (i in 0 until points * 2) {
                            val r = if (i % 2 == 0) outerR else innerR
                            val angle = (i * 180f / points - 90f) * (PI / 180f).toFloat()
                            val x = iconCenter.x + r * cos(angle)
                            val y = iconCenter.y + r * sin(angle)
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                        close()
                    }
                    drawPath(starPath, color = Color.White.copy(alpha = 0.9f))
                }
            }
            
            // Template name placeholder lines
            val lineY = cardCenter.y + cardHeight / 6
            drawRoundRect(
                color = Color.White.copy(alpha = 0.5f),
                topLeft = Offset(cardCenter.x - cardWidth / 3, lineY),
                size = Size(cardWidth * 0.66f, cardHeight / 20),
                cornerRadius = CornerRadius(2f)
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.3f),
                topLeft = Offset(cardCenter.x - cardWidth / 4, lineY + cardHeight / 12),
                size = Size(cardWidth * 0.5f, cardHeight / 25),
                cornerRadius = CornerRadius(2f)
            )
        }
    }
}

private fun DrawScope.drawAccessibilityServiceIllustration(
    center: Offset,
    canvasSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    accentColor: Color,
    progress: Float,
    breathe: Float
) {
    // Shield with accessibility icon
    val shieldWidth = canvasSize * 0.4f * breathe
    val shieldHeight = canvasSize * 0.5f * breathe
    
    // Glowing effect
    for (i in 0..2) {
        val glowAlpha = (0.3f - i * 0.1f) * (0.5f + sin(progress * 2 * PI.toFloat()) * 0.5f)
        val glowScale = 1f + i * 0.1f
        
        val glowPath = Path().apply {
            val w = shieldWidth * glowScale
            val h = shieldHeight * glowScale
            moveTo(center.x, center.y - h / 2)
            quadraticTo(center.x + w / 2, center.y - h / 3, center.x + w / 2, center.y)
            quadraticTo(center.x + w / 2, center.y + h / 3, center.x, center.y + h / 2)
            quadraticTo(center.x - w / 2, center.y + h / 3, center.x - w / 2, center.y)
            quadraticTo(center.x - w / 2, center.y - h / 3, center.x, center.y - h / 2)
            close()
        }
        
        drawPath(
            path = glowPath,
            color = primaryColor.copy(alpha = glowAlpha)
        )
    }
    
    // Shield path
    val shieldPath = Path().apply {
        moveTo(center.x, center.y - shieldHeight / 2)
        quadraticTo(
            center.x + shieldWidth / 2, center.y - shieldHeight / 3,
            center.x + shieldWidth / 2, center.y
        )
        quadraticTo(
            center.x + shieldWidth / 2, center.y + shieldHeight / 3,
            center.x, center.y + shieldHeight / 2
        )
        quadraticTo(
            center.x - shieldWidth / 2, center.y + shieldHeight / 3,
            center.x - shieldWidth / 2, center.y
        )
        quadraticTo(
            center.x - shieldWidth / 2, center.y - shieldHeight / 3,
            center.x, center.y - shieldHeight / 2
        )
        close()
    }
    
    drawPath(
        path = shieldPath,
        brush = Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor),
            start = Offset(center.x - shieldWidth / 2, center.y - shieldHeight / 2),
            end = Offset(center.x + shieldWidth / 2, center.y + shieldHeight / 2)
        )
    )
    
    // Accessibility person icon inside shield
    val personSize = shieldWidth * 0.4f
    val personCenter = Offset(center.x, center.y - shieldHeight * 0.05f)
    
    // Head
    drawCircle(
        color = Color.White,
        radius = personSize / 5,
        center = Offset(personCenter.x, personCenter.y - personSize / 3)
    )
    
    // Body
    drawLine(
        color = Color.White,
        start = Offset(personCenter.x, personCenter.y - personSize / 6),
        end = Offset(personCenter.x, personCenter.y + personSize / 4),
        strokeWidth = 5f,
        cap = StrokeCap.Round
    )
    
    // Arms
    drawLine(
        color = Color.White,
        start = Offset(personCenter.x - personSize / 3, personCenter.y),
        end = Offset(personCenter.x + personSize / 3, personCenter.y),
        strokeWidth = 5f,
        cap = StrokeCap.Round
    )
    
    // Legs
    drawLine(
        color = Color.White,
        start = Offset(personCenter.x, personCenter.y + personSize / 4),
        end = Offset(personCenter.x - personSize / 4, personCenter.y + personSize / 2),
        strokeWidth = 5f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color.White,
        start = Offset(personCenter.x, personCenter.y + personSize / 4),
        end = Offset(personCenter.x + personSize / 4, personCenter.y + personSize / 2),
        strokeWidth = 5f,
        cap = StrokeCap.Round
    )
    
    // Checkmark (permission granted indicator)
    val checkProgress = progress
    if (checkProgress > 0.5f) {
        val checkSize = canvasSize * 0.12f
        val checkCenter = Offset(center.x + shieldWidth / 3, center.y + shieldHeight / 3)
        val checkAlpha = ((checkProgress - 0.5f) * 2f).coerceIn(0f, 1f)
        
        drawCircle(
            color = accentColor.copy(alpha = checkAlpha),
            radius = checkSize,
            center = checkCenter
        )
        
        val checkPath = Path().apply {
            moveTo(checkCenter.x - checkSize / 3, checkCenter.y)
            lineTo(checkCenter.x - checkSize / 10, checkCenter.y + checkSize / 4)
            lineTo(checkCenter.x + checkSize / 3, checkCenter.y - checkSize / 4)
        }
        
        drawPath(
            path = checkPath,
            color = Color.White.copy(alpha = checkAlpha),
            style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

private fun DrawScope.drawOverlayPermissionIllustration(
    center: Offset,
    canvasSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    accentColor: Color,
    progress: Float,
    breathe: Float
) {
    // Phone screen with overlay
    val phoneWidth = canvasSize * 0.35f
    val phoneHeight = canvasSize * 0.55f
    
    // Phone frame
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(primaryColor.copy(alpha = 0.4f), secondaryColor.copy(alpha = 0.4f))
        ),
        topLeft = Offset(center.x - phoneWidth / 2, center.y - phoneHeight / 2),
        size = Size(phoneWidth, phoneHeight),
        cornerRadius = CornerRadius(phoneWidth / 8)
    )
    
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(primaryColor, secondaryColor)
        ),
        topLeft = Offset(center.x - phoneWidth / 2, center.y - phoneHeight / 2),
        size = Size(phoneWidth, phoneHeight),
        cornerRadius = CornerRadius(phoneWidth / 8),
        style = Stroke(width = 3f)
    )
    
    // App content (blurred background effect)
    val contentPadding = phoneWidth * 0.1f
    for (i in 0..3) {
        val lineY = center.y - phoneHeight / 3 + i * phoneHeight / 8
        drawRoundRect(
            color = primaryColor.copy(alpha = 0.2f),
            topLeft = Offset(center.x - phoneWidth / 2 + contentPadding, lineY),
            size = Size(phoneWidth - contentPadding * 2, phoneHeight / 15),
            cornerRadius = CornerRadius(4f)
        )
    }
    
    // Floating overlay button (animated)
    val overlaySize = canvasSize * 0.12f * breathe
    val overlayAngle = progress * 2 * PI.toFloat()
    val overlayOrbit = canvasSize * 0.08f
    val overlayCenter = Offset(
        center.x + phoneWidth / 3 + cos(overlayAngle) * overlayOrbit * 0.3f,
        center.y + sin(overlayAngle) * overlayOrbit
    )
    
    // Overlay glow
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accentColor.copy(alpha = 0.5f), Color.Transparent),
            center = overlayCenter
        ),
        radius = overlaySize * 1.5f,
        center = overlayCenter
    )
    
    // Overlay button
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accentColor, secondaryColor)
        ),
        radius = overlaySize,
        center = overlayCenter
    )
    
    // Play icon on overlay
    val playPath = Path().apply {
        val playSize = overlaySize * 0.5f
        moveTo(overlayCenter.x - playSize / 3, overlayCenter.y - playSize / 2)
        lineTo(overlayCenter.x + playSize / 2, overlayCenter.y)
        lineTo(overlayCenter.x - playSize / 3, overlayCenter.y + playSize / 2)
        close()
    }
    
    drawPath(
        path = playPath,
        color = Color.White
    )
    
    // Permission indicator
    val layersIcon = Offset(center.x - phoneWidth / 2 - canvasSize * 0.1f, center.y - phoneHeight / 4)
    
    // Stacked layers
    for (i in 0..2) {
        val layerY = layersIcon.y + i * canvasSize * 0.03f
        val layerAlpha = 0.9f - i * 0.2f
        
        drawRoundRect(
            color = primaryColor.copy(alpha = layerAlpha),
            topLeft = Offset(layersIcon.x - canvasSize * 0.06f, layerY),
            size = Size(canvasSize * 0.12f, canvasSize * 0.08f),
            cornerRadius = CornerRadius(4f)
        )
    }
}

private fun DrawScope.drawReadyIllustration(
    center: Offset,
    canvasSize: Float,
    primaryColor: Color,
    secondaryColor: Color,
    accentColor: Color,
    progress: Float,
    breathe: Float
) {
    // Celebration effect - confetti and checkmark
    val checkSize = canvasSize * 0.25f * breathe
    
    // Success circle background
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accentColor.copy(alpha = 0.3f), Color.Transparent),
            center = center
        ),
        radius = canvasSize * 0.4f,
        center = center
    )
    
    // Animated rings
    for (i in 0..2) {
        val ringProgress = (progress + i * 0.33f) % 1f
        val ringRadius = checkSize * (1f + ringProgress)
        val ringAlpha = (1f - ringProgress) * 0.5f
        
        drawCircle(
            color = accentColor.copy(alpha = ringAlpha),
            radius = ringRadius,
            center = center,
            style = Stroke(width = 3f)
        )
    }
    
    // Main success circle
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(accentColor, accentColor.copy(alpha = 0.8f))
        ),
        radius = checkSize,
        center = center
    )
    
    // Checkmark
    val checkPath = Path().apply {
        val startX = center.x - checkSize / 2.5f
        val startY = center.y
        val midX = center.x - checkSize / 10
        val midY = center.y + checkSize / 3
        val endX = center.x + checkSize / 2.5f
        val endY = center.y - checkSize / 3
        
        moveTo(startX, startY)
        lineTo(midX, midY)
        lineTo(endX, endY)
    }
    
    drawPath(
        path = checkPath,
        color = Color.White,
        style = Stroke(width = checkSize / 6, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    
    // Confetti particles
    val confettiColors = listOf(primaryColor, secondaryColor, accentColor, Color.Yellow, Color.Magenta)
    val confettiCount = 20
    
    for (i in 0 until confettiCount) {
        val angle = (i * 360f / confettiCount + progress * 180f) * (PI / 180f).toFloat()
        val distance = canvasSize * 0.3f + sin(progress * 4 * PI.toFloat() + i) * canvasSize * 0.1f
        val confettiPos = Offset(
            center.x + cos(angle) * distance,
            center.y + sin(angle) * distance
        )
        val confettiRotation = progress * 360f + i * 45f
        val confettiSize = canvasSize * 0.02f
        val confettiColor = confettiColors[i % confettiColors.size]
        
        rotate(confettiRotation, confettiPos) {
            drawRect(
                color = confettiColor.copy(alpha = 0.8f),
                topLeft = Offset(confettiPos.x - confettiSize / 2, confettiPos.y - confettiSize),
                size = Size(confettiSize, confettiSize * 2)
            )
        }
    }
    
    // Sparkles
    for (i in 0..5) {
        val sparkleAngle = (i * 60f + progress * 120f) * (PI / 180f).toFloat()
        val sparkleDistance = canvasSize * 0.35f
        val sparklePos = Offset(
            center.x + cos(sparkleAngle) * sparkleDistance,
            center.y + sin(sparkleAngle) * sparkleDistance
        )
        val sparkleAlpha = (sin(progress * 4 * PI.toFloat() + i) + 1f) / 2f
        
        // Four-point star sparkle
        val sparkleSize = canvasSize * 0.03f
        val sparklePath = Path().apply {
            moveTo(sparklePos.x, sparklePos.y - sparkleSize)
            lineTo(sparklePos.x + sparkleSize / 3, sparklePos.y)
            lineTo(sparklePos.x + sparkleSize, sparklePos.y)
            lineTo(sparklePos.x + sparkleSize / 3, sparklePos.y)
            lineTo(sparklePos.x, sparklePos.y + sparkleSize)
            lineTo(sparklePos.x - sparkleSize / 3, sparklePos.y)
            lineTo(sparklePos.x - sparkleSize, sparklePos.y)
            lineTo(sparklePos.x - sparkleSize / 3, sparklePos.y)
            close()
        }
        
        drawPath(
            path = sparklePath,
            color = Color.White.copy(alpha = sparkleAlpha)
        )
    }
}

// endregion

// region Previews

@Preview(showBackground = true, backgroundColor = 0xFF1A1A2E)
@Composable
private fun OnboardingIllustrationsPreview() {
    AutoMateTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OnboardingStep.entries.take(4).forEach { step ->
                OnboardingIllustration(
                    step = step,
                    size = 120.dp
                )
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1A1A2E)
@Composable
private fun OnboardingIllustrationsPreview2() {
    AutoMateTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OnboardingStep.entries.drop(4).forEach { step ->
                OnboardingIllustration(
                    step = step,
                    size = 120.dp
                )
            }
        }
    }
}

// endregion
