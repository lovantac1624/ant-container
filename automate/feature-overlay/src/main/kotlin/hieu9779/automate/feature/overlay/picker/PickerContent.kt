package hieu9779.automate.feature.overlay.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalView

enum class PickerMode {
    SINGLE, SWIPE
}

@Composable
fun PickerContent(
    mode: PickerMode = PickerMode.SINGLE,
    initialX1: Int = 0,
    initialY1: Int = 0,
    initialX2: Int? = null,
    initialY2: Int? = null,
    onConfirm: (Int, Int, Int?, Int?) -> Unit,
    onCancel: () -> Unit
) {
    val rootView = LocalView.current
    
    val density = LocalDensity.current

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Use actual Compose layout constraints (orientation-aware window dimensions)
        // instead of potentially stale context.resources.displayMetrics from the service.
        val windowWidthPx = with(density) { maxWidth.toPx() }
        val windowHeightPx = with(density) { maxHeight.toPx() }

        // Initial positions
        // Start: Use initial if > 0, else Center
        var startX by remember {
            mutableFloatStateOf(if (initialX1 > 0) initialX1.toFloat() else (windowWidthPx / 2))
        }
        var startY by remember {
            mutableFloatStateOf(if (initialY1 > 0) initialY1.toFloat() else (windowHeightPx / 2))
        }

        // End: Use initial if provided, else Start + 100dp
        var endX by remember {
            mutableFloatStateOf(if (initialX2 != null && initialX2 > 0) initialX2.toFloat() else startX + (100 * density.density))
        }
        var endY by remember {
            mutableFloatStateOf(if (initialY2 != null && initialY2 > 0) initialY2.toFloat() else startY + (100 * density.density))
        }

        // Track which target is being dragged
        var draggingTarget by remember { mutableStateOf<String?>(null) } // "START", "END", or null

        Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        // Determine which target is closer to touch point
                        val startDist = kotlin.math.hypot(offset.x - startX, offset.y - startY)
                        val endDist = if (mode == PickerMode.SWIPE) kotlin.math.hypot(offset.x - endX, offset.y - endY) else Float.MAX_VALUE
                        
                        // Threshold for grabbing (48dp radius)
                        val threshold = 48.dp.toPx()
                        
                        if (mode == PickerMode.SWIPE && endDist < threshold && endDist < startDist) {
                            draggingTarget = "END"
                        } else if (startDist < threshold) {
                            draggingTarget = "START"
                        } else {
                            draggingTarget = null
                        }
                    },
                    onDragEnd = { draggingTarget = null },
                    onDragCancel = { draggingTarget = null }
                ) { change, dragAmount ->
                    change.consume()
                    when (draggingTarget) {
                        "START" -> {
                            startX += dragAmount.x
                            startY += dragAmount.y
                        }
                        "END" -> {
                            endX += dragAmount.x
                            endY += dragAmount.y
                        }
                    }
                }
            }
    ) {
        // Draw Swipe Path Line
        if (mode == PickerMode.SWIPE) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawLine(
                    color = Color.Blue.copy(alpha = 0.5f),
                    start = Offset(startX, startY),
                    end = Offset(endX, endY),
                    strokeWidth = 4.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                )
            }
        }

        // Start Target (Green)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset { IntOffset(startX.roundToInt() - 24.dp.roundToPx(), startY.roundToInt() - 24.dp.roundToPx()) }
                .size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.GpsFixed,
                contentDescription = "Start Target",
                tint = Color.Green,
                modifier = Modifier.size(48.dp)
            )
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(Color.Green)
            )
        }

        // End Target (Red) - Only for Swipe
        if (mode == PickerMode.SWIPE) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .offset { IntOffset(endX.roundToInt() - 24.dp.roundToPx(), endY.roundToInt() - 24.dp.roundToPx()) }
                    .size(48.dp)
        ) {
                Icon(
                    imageVector = Icons.Default.GpsFixed,
                    contentDescription = "End Target",
                    tint = Color.Red,
                    modifier = Modifier.size(48.dp)
                )
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(Color.Red)
                )
            }
        }

        // Controls (Fixed at Bottom Center)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    // Get the actual screen position of the Compose root to correct for any
                    // window offset (e.g. status bar, display cutout in landscape mode).
                    // Without this, the drag coords are window-local and may not match
                    // screen-absolute coords expected by GestureDescription.
                    val windowScreenPos = IntArray(2)
                    rootView.getLocationOnScreen(windowScreenPos)
                    val offsetX = windowScreenPos[0]
                    val offsetY = windowScreenPos[1]
                    if (mode == PickerMode.SWIPE) {
                        onConfirm(
                            startX.roundToInt() + offsetX,
                            startY.roundToInt() + offsetY,
                            endX.roundToInt() + offsetX,
                            endY.roundToInt() + offsetY
                        )
                    } else {
                        onConfirm(startX.roundToInt() + offsetX, startY.roundToInt() + offsetY, null, null)
                    }
                },
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .size(56.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Confirm",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(32.dp)
                )
            }
            
            Spacer(modifier = Modifier.width(32.dp))
            
            IconButton(
                onClick = onCancel,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .size(56.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Cancel",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        }
    } // BoxWithConstraints
}
