package hieu9779.automate.feature.overlay.canvas

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hieu9779.automate.core.domain.model.SwipeWaypoint
import hieu9779.automate.core.domain.util.PathSimplifier
import timber.log.Timber

/**
 * Full-screen canvas overlay for recording a freeform swipe path.
 *
 * Shows a screenshot background so the user can draw their swipe path
 * over the device's actual screen content. The drawn path is simplified
 * via Ramer-Douglas-Peucker before being passed to [onConfirm].
 *
 * Supports displaying an [existingWaypoints] preview — used when editing
 * a previously recorded Custom Swipe path (User Story 2).
 *
 * @param screenshotBitmap Screenshot bitmap to display as background. When null a black background is shown.
 * @param existingWaypoints Optional pre-existing path to show on open. Empty means fresh canvas.
 * @param onConfirm Called with the simplified waypoints when the user taps Confirm.
 * @param onDismiss Called when the user cancels without saving.
 */
@Composable
fun SwipePathCanvas(
    screenshotBitmap: Bitmap?,
    existingWaypoints: List<SwipeWaypoint> = emptyList(),
    onConfirm: (List<SwipeWaypoint>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    // Canvas pixel dimensions — updated by onSizeChanged on every layout pass.
    val displayMetrics = context.resources.displayMetrics
    var canvasWidthPx by remember { mutableStateOf(displayMetrics.widthPixels.toFloat()) }
    var canvasHeightPx by remember { mutableStateOf(displayMetrics.heightPixels.toFloat()) }

    // Letterbox / pillarbox layout of the screenshot inside the canvas.
    // All four are MutableState so reading them inside lambdas (pointerInput, Canvas draw)
    // always returns the latest value after onSizeChanged fires.
    var imgOffX by remember { mutableStateOf(0f) }
    var imgOffY by remember { mutableStateOf(0f) }
    var imgW    by remember { mutableStateOf(canvasWidthPx) }
    var imgH    by remember { mutableStateOf(canvasHeightPx) }

    // Raw points collected during current drag gesture
    var rawPoints by remember { mutableStateOf<List<Offset>>(emptyList()) }

    // Simplified path confirmed after finger lift (in proportional coords)
    // Initialized from existingWaypoints so it shows on open (US2)
    var confirmedWaypoints by remember(existingWaypoints) { mutableStateOf(existingWaypoints) }

    // True while user is actively drawing
    var isDrawing by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size ->
                    canvasWidthPx = size.width.toFloat()
                    canvasHeightPx = size.height.toFloat()
                    // Recompute letterbox layout whenever the canvas is measured.
                    val bmp = screenshotBitmap
                    if (bmp != null && size.width > 0 && size.height > 0) {
                        val bmpAspect = bmp.width.toFloat() / bmp.height.toFloat()
                        val canvasAspect = size.width.toFloat() / size.height.toFloat()
                        if (bmpAspect > canvasAspect) {
                            // Bitmap wider: fit width, letterbox top & bottom
                            imgW = size.width.toFloat()
                            imgH = size.width.toFloat() / bmpAspect
                            imgOffX = 0f
                            imgOffY = (size.height - imgH) / 2f
                        } else {
                            // Bitmap taller: fit height, pillarbox left & right
                            imgH = size.height.toFloat()
                            imgW = size.height.toFloat() * bmpAspect
                            imgOffX = (size.width - imgW) / 2f
                            imgOffY = 0f
                        }
                    } else {
                        imgOffX = 0f; imgOffY = 0f
                        imgW = size.width.toFloat()
                        imgH = size.height.toFloat()
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            // Start a new recording — clear previous raw points
                            rawPoints = listOf(offset)
                            confirmedWaypoints = emptyList()
                            isDrawing = true
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            rawPoints = rawPoints + change.position
                        },
                        onDragEnd = {
                            // Convert canvas touch coords into proportional screen coords
                            // relative to the letterboxed image area (not the full canvas).
                            val oX = imgOffX; val oY = imgOffY
                            val iW = imgW;    val iH = imgH
                            val proportional = rawPoints.map { offset ->
                                SwipeWaypoint(
                                    x = ((offset.x - oX) / iW).coerceIn(0f, 1f),
                                    y = ((offset.y - oY) / iH).coerceIn(0f, 1f)
                                )
                            }
                            confirmedWaypoints = PathSimplifier.simplify(proportional)
                            rawPoints = emptyList()
                            isDrawing = false
                            Timber.d("SwipePath recorded: ${confirmedWaypoints.size} waypoints after RDP simplification")
                        },
                        onDragCancel = {
                            rawPoints = emptyList()
                            isDrawing = false
                        }
                    )
                }
        ) {
            // Draw screenshot letterboxed (aspect-ratio preserved) inside the canvas.
            screenshotBitmap?.let { bmp ->
                drawImage(
                    image = bmp.asImageBitmap(),
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(bmp.width, bmp.height),
                    dstOffset = IntOffset(imgOffX.toInt(), imgOffY.toInt()),
                    dstSize = IntSize(imgW.toInt(), imgH.toInt())
                )
            }

            // All waypoint rendering uses image-area coordinates so dots/lines
            // line up with the correctly scaled screenshot.
            val oX = imgOffX; val oY = imgOffY
            val iW = imgW;    val iH = imgH

            // Draw existing/confirmed simplified path
            if (confirmedWaypoints.size >= 2) {
                drawWaypointPath(
                    waypoints = confirmedWaypoints,
                    offX = oX, offY = oY,
                    imageWidth = iW, imageHeight = iH,
                    color = Color(0xFF4ADE80),
                    strokeWidth = 6f,
                    alpha = 0.9f
                )
                // Start dot
                val startWp = confirmedWaypoints.first()
                drawCircle(
                    color = Color(0xFF22C55E),
                    radius = 14f,
                    center = Offset(oX + startWp.x * iW, oY + startWp.y * iH),
                    alpha = 0.95f
                )
                // End dot
                val endWp = confirmedWaypoints.last()
                drawCircle(
                    color = Color(0xFFF97316),
                    radius = 12f,
                    center = Offset(oX + endWp.x * iW, oY + endWp.y * iH),
                    alpha = 0.95f
                )
            }

            // Draw raw in-progress path while finger is down
            if (isDrawing && rawPoints.size >= 2) {
                val liveColor = Color(0xFF60A5FA)  // blue — live drawing
                drawRawPath(rawPoints, liveColor, strokeWidth = 5f, alpha = 0.8f)
            }
        }

        // Top controls — keeps the entire canvas below free for drawing.
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 16.dp, start = 24.dp, end = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Primary action: Save / Draw prompt
            Button(
                onClick = {
                    if (confirmedWaypoints.size >= 2) {
                        onConfirm(confirmedWaypoints)
                    }
                },
                enabled = confirmedWaypoints.size >= 2,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF22C55E),
                    disabledContainerColor = Color(0xFF1F2937)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Confirm path",
                    tint = Color.White
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (confirmedWaypoints.size >= 2)
                        "Save  (${confirmedWaypoints.size} pts)"
                    else
                        "Draw a path first",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1
                )
            }

            // Secondary actions: Clear + Cancel
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        confirmedWaypoints = emptyList()
                        rawPoints = emptyList()
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = Color.White
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = "Clear path",
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear", color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = Color(0xFFEF4444)
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel", color = Color(0xFFEF4444), fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

private fun DrawScope.drawWaypointPath(
    waypoints: List<SwipeWaypoint>,
    offX: Float,
    offY: Float,
    imageWidth: Float,
    imageHeight: Float,
    color: Color,
    strokeWidth: Float,
    alpha: Float
) {
    val path = Path().apply {
        val first = waypoints.first()
        moveTo(offX + first.x * imageWidth, offY + first.y * imageHeight)
        for (i in 1 until waypoints.size) {
            val wp = waypoints[i]
            lineTo(offX + wp.x * imageWidth, offY + wp.y * imageHeight)
        }
    }
    drawPath(
        path = path,
        color = color,
        alpha = alpha,
        style = Stroke(
            width = strokeWidth,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )
}

private fun DrawScope.drawRawPath(
    points: List<Offset>,
    color: Color,
    strokeWidth: Float,
    alpha: Float
) {
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (i in 1 until points.size) {
            lineTo(points[i].x, points[i].y)
        }
    }
    drawPath(
        path = path,
        color = color,
        alpha = alpha,
        style = Stroke(
            width = strokeWidth,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )
}
