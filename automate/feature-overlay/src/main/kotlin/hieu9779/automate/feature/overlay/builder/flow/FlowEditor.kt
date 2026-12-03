package hieu9779.automate.feature.overlay.builder.flow

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.components.glass.GlassSurface
import hieu9779.automate.core.ui.theme.Dimens
import kotlin.math.roundToInt

/**
 * Visual Flow Editor — Node-based macro builder (like iOS Shortcuts).
 *
 * Architecture:
 * - FlowCanvas: Zoomable/pannable canvas with nodes and connections
 * - FlowNode: Represents an action (tap, swait, condition, loop)
 * - FlowConnection: Directed edge between nodes
 * - FlowEditorState: Manages node positions, selection, zoom/pan
 *
 * This is a scaffold — Phase 5 will add full drag-drop, connection
 * editing, and node property sheets.
 */

// region Data Models

/**
 * A node in the visual flow editor.
 */
data class FlowNode(
    val id: String,
    val type: FlowNodeType,
    val label: String,
    val position: Offset = Offset.Zero,
    val isSelected: Boolean = false
)

enum class FlowNodeType {
    START,
    TAP,
    SWIPE,
    WAIT,
    CONDITION,
    LOOP,
    END
}

/**
 * A directed connection between two nodes.
 */
data class FlowConnection(
    val fromNodeId: String,
    val toNodeId: String,
    val label: String? = null
)

/**
 * State holder for the visual flow editor.
 */
class FlowEditorState {
    var nodes by mutableStateOf(listOf<FlowNode>())
    var connections by mutableStateOf(listOf<FlowConnection>())
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    var selectedNodeId by mutableStateOf<String?>(null)

    fun addNode(node: FlowNode) {
        nodes = nodes + node
    }

    fun removeNode(nodeId: String) {
        nodes = nodes.filter { it.id != nodeId }
        connections = connections.filter { it.fromNodeId != nodeId && it.toNodeId != nodeId }
    }

    fun moveNode(nodeId: String, newPosition: Offset) {
        nodes = nodes.map { if (it.id == nodeId) it.copy(position = newPosition) else it }
    }

    fun selectNode(nodeId: String?) {
        selectedNodeId = nodeId
        nodes = nodes.map { it.copy(isSelected = it.id == nodeId) }
    }

    fun addConnection(from: String, to: String, label: String? = null) {
        connections = connections + FlowConnection(from, to, label)
    }

    fun removeConnection(from: String, to: String) {
        connections = connections.filter { !(it.fromNodeId == from && it.toNodeId == to) }
    }
}

@Composable
fun rememberFlowEditorState(): FlowEditorState {
    return remember { FlowEditorState() }
}

// endregion

// region Flow Canvas

/**
 * The main visual flow editor composable.
 * Supports zoom, pan, and node dragging.
 */
@Composable
fun FlowCanvas(
    state: FlowEditorState,
    modifier: Modifier = Modifier,
    onNodeClick: (FlowNode) -> Unit = {},
    onNodeLongClick: (FlowNode) -> Unit = {},
    onCanvasTap: (Offset) -> Unit = {}
) {
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        state.scale = (state.scale * zoomChange).coerceIn(0.3f, 3f)
        state.offset += panChange
    }

    val connectionColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
    val gridColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .transformable(transformState)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    // Check if tapped on empty space
                    val worldOffset = (offset - state.offset) / state.scale
                    onCanvasTap(worldOffset)
                }
            }
    ) {
        // Grid background
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gridSize = 40f * state.scale
            val offsetX = state.offset.x % gridSize
            val offsetY = state.offset.y % gridSize

            var x = offsetX
            while (x < size.width) {
                drawLine(gridColor, Offset(x, 0f), Offset(x, size.height))
                x += gridSize
            }
            var y = offsetY
            while (y < size.height) {
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y))
                y += gridSize
            }
        }

        // Connections (drawn as bezier curves)
        Canvas(modifier = Modifier.fillMaxSize()) {
            state.connections.forEach { connection ->
                val fromNode = state.nodes.find { it.id == connection.fromNodeId }
                val toNode = state.nodes.find { it.id == connection.toNodeId }

                if (fromNode != null && toNode != null) {
                    val from = fromNode.position * state.scale + state.offset
                    val to = toNode.position * state.scale + state.offset

                    val controlPointOffset = (to.y - from.y).coerceAtLeast(60f) * 0.5f

                    val path = Path().apply {
                        moveTo(from.x, from.y + 30 * state.scale)
                        cubicTo(
                            from.x, from.y + 30 * state.scale + controlPointOffset,
                            to.x, to.y - controlPointOffset,
                            to.x, to.y - 30 * state.scale
                        )
                    }

                    drawPath(path, connectionColor, style = Stroke(width = 2f * state.scale))

                    // Arrow head
                    drawCircle(
                        connectionColor,
                        radius = 4f * state.scale,
                        center = Offset(to.x, to.y - 30 * state.scale)
                    )
                }
            }
        }

        // Nodes
        state.nodes.forEach { node ->
            FlowNodeView(
                node = node,
                scale = state.scale,
                canvasOffset = state.offset,
                onClick = { onNodeClick(node) },
                onLongClick = { onNodeLongClick(node) },
                onDrag = { delta ->
                    state.moveNode(
                        node.id,
                        node.position + delta / state.scale
                    )
                }
            )
        }
    }
}

// endregion

// region Flow Node View

@Composable
private fun FlowNodeView(
    node: FlowNode,
    scale: Float,
    canvasOffset: Offset,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDrag: (Offset) -> Unit
) {
    val screenPos = node.position * scale + canvasOffset
    val nodeColor = nodeTypeColor(node.type)
    val nodeIcon = nodeTypeIcon(node.type)
    val isSelected = node.isSelected

    val borderAlpha by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = tween(200),
        label = "selected_border"
    )

    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (screenPos.x - 60 * scale).roundToInt(),
                    (screenPos.y - 30 * scale).roundToInt()
                )
            }
            .size(
                width = (120 * scale).dp,
                height = (60 * scale).dp
            )
            .graphicsLayer(scaleX = 1f, scaleY = 1f) // Placeholder for animations
            .pointerInput(node.id) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(Offset(dragAmount.x, dragAmount.y))
                }
            }
            .pointerInput(node.id) {
                detectTapGestures(
                    onTap = { onClick() },
                    onLongPress = { onLongClick() }
                )
            }
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(12.dp),
            color = nodeColor.copy(alpha = 0.15f),
            border = if (isSelected) {
                ButtonDefaults.outlinedButtonBorder(enabled = true)
            } else null,
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = nodeIcon,
                    contentDescription = null,
                    modifier = Modifier.size((16 * scale).dp),
                    tint = nodeColor
                )
                Text(
                    text = node.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // Input/Output connection dots
        // Top (input)
        if (node.type != FlowNodeType.START) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-4).dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(nodeColor)
            )
        }
        // Bottom (output)
        if (node.type != FlowNodeType.END) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = 4.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(nodeColor)
            )
        }
    }
}

// endregion

// region Helpers

@Composable
private fun nodeTypeColor(type: FlowNodeType): Color {
    return when (type) {
        FlowNodeType.START -> Color(0xFF4CAF50)
        FlowNodeType.TAP -> MaterialTheme.colorScheme.primary
        FlowNodeType.SWIPE -> MaterialTheme.colorScheme.secondary
        FlowNodeType.WAIT -> Color(0xFFFF9800)
        FlowNodeType.CONDITION -> Color(0xFF9C27B0)
        FlowNodeType.LOOP -> Color(0xFF00BCD4)
        FlowNodeType.END -> Color(0xFFF44336)
    }
}

private fun nodeTypeIcon(type: FlowNodeType) = when (type) {
    FlowNodeType.START -> Icons.Default.PlayArrow
    FlowNodeType.TAP -> Icons.Default.TouchApp
    FlowNodeType.SWIPE -> Icons.Default.Swipe
    FlowNodeType.WAIT -> Icons.Default.HourglassEmpty
    FlowNodeType.CONDITION -> Icons.Default.CallSplit
    FlowNodeType.LOOP -> Icons.Default.Loop
    FlowNodeType.END -> Icons.Default.Stop
}

// endregion
