package hieu9779.automate.core.ui.components.animation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AnimationDuration
import hieu9779.automate.core.ui.theme.AnimationEasing
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.theme.AutoMateTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// ============================================================================
// PULL TO REFRESH STATE
// ============================================================================

enum class RefreshState {
    Idle,
    Pulling,
    ReadyToRefresh,
    Refreshing,
    Completing
}

class PullToRefreshState(
    private val refreshThreshold: Float = 80f,
    private val maxPullDistance: Float = 150f
) {
    var refreshState by mutableStateOf(RefreshState.Idle)
        private set
    
    var pullOffset by mutableFloatStateOf(0f)
        private set
    
    val progress: Float
        get() = (pullOffset / refreshThreshold).coerceIn(0f, 1f)
    
    val isRefreshing: Boolean
        get() = refreshState == RefreshState.Refreshing
    
    fun onPull(delta: Float): Float {
        if (refreshState == RefreshState.Refreshing || refreshState == RefreshState.Completing) {
            return 0f
        }
        
        val newOffset = (pullOffset + delta).coerceIn(0f, maxPullDistance)
        val consumed = newOffset - pullOffset
        pullOffset = newOffset
        
        refreshState = when {
            pullOffset >= refreshThreshold -> RefreshState.ReadyToRefresh
            pullOffset > 0f -> RefreshState.Pulling
            else -> RefreshState.Idle
        }
        
        return consumed
    }
    
    suspend fun onRelease(onRefresh: suspend () -> Unit) {
        if (refreshState == RefreshState.ReadyToRefresh) {
            refreshState = RefreshState.Refreshing
            onRefresh()
            refreshState = RefreshState.Completing
            delay(300) // Short delay for completion animation
        }
        // Animate back to 0
        pullOffset = 0f
        refreshState = RefreshState.Idle
    }
    
    fun reset() {
        pullOffset = 0f
        refreshState = RefreshState.Idle
    }
}

@Composable
fun rememberPullToRefreshState(
    refreshThreshold: Float = 80f,
    maxPullDistance: Float = 150f
): PullToRefreshState {
    return remember {
        PullToRefreshState(
            refreshThreshold = refreshThreshold,
            maxPullDistance = maxPullDistance
        )
    }
}

// ============================================================================
// PULL TO REFRESH INDICATOR
// ============================================================================

/**
 * Glassmorphism pull-to-refresh indicator.
 */
@Composable
fun GlassPullToRefreshIndicator(
    state: PullToRefreshState,
    modifier: Modifier = Modifier
) {
    val extendedColors = AutoMateTheme.extendedColors
    
    // Animation values
    val scale by animateFloatAsState(
        targetValue = when (state.refreshState) {
            RefreshState.Idle -> 0f
            RefreshState.Pulling -> 0.5f + (state.progress * 0.5f)
            RefreshState.ReadyToRefresh -> 1f
            RefreshState.Refreshing -> 1f
            RefreshState.Completing -> 0f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "indicatorScale"
    )
    
    val rotation = remember { Animatable(0f) }
    
    LaunchedEffect(state.refreshState) {
        if (state.refreshState == RefreshState.Refreshing) {
            rotation.animateTo(
                targetValue = rotation.value + 360f * 100, // Many rotations
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 1000,
                        easing = LinearEasing
                    )
                )
            )
        }
    }
    
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp),
        contentAlignment = Alignment.Center
    ) {
        // Glass background circle
        Box(
            modifier = Modifier
                .size(48.dp)
                .scale(scale)
                .clip(MaterialTheme.shapes.extraLarge)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            extendedColors.glassSurface.copy(alpha = 0.9f),
                            extendedColors.glassSurface.copy(alpha = 0.7f)
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            when (state.refreshState) {
                RefreshState.Idle, RefreshState.Pulling -> {
                    // Arrow pointing down
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Pull down to refresh",
                        modifier = Modifier
                            .size(24.dp)
                            .rotate(state.progress * 180f),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                RefreshState.ReadyToRefresh -> {
                    // Arrow pointing up (release to refresh)
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Release to refresh",
                        modifier = Modifier
                            .size(24.dp)
                            .rotate(180f),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                RefreshState.Refreshing -> {
                    // Spinning indicator
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .rotate(rotation.value),
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 2.dp
                    )
                }
                RefreshState.Completing -> {
                    // Checkmark
                    Canvas(
                        modifier = Modifier.size(24.dp)
                    ) {
                        val path = Path().apply {
                            moveTo(size.width * 0.2f, size.height * 0.5f)
                            lineTo(size.width * 0.4f, size.height * 0.7f)
                            lineTo(size.width * 0.8f, size.height * 0.3f)
                        }
                        drawPath(
                            path = path,
                            color = Color(0xFF4CAF50), // Success green
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
            }
        }
        
        // Text indicator below
        if (scale > 0.5f) {
            Text(
                text = when (state.refreshState) {
                    RefreshState.Idle, RefreshState.Pulling -> "Pull to refresh"
                    RefreshState.ReadyToRefresh -> "Release to refresh"
                    RefreshState.Refreshing -> "Refreshing..."
                    RefreshState.Completing -> "Done!"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 52.dp)
                    .alpha(scale),
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Custom circular progress indicator for refresh.
 */
@Composable
private fun CircularProgressIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    strokeWidth: Dp = 3.dp
) {
    Canvas(modifier = modifier) {
        val sweepAngle = 270f
        
        drawArc(
            color = color.copy(alpha = 0.3f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
        )
        
        drawArc(
            color = color,
            startAngle = -90f,
            sweepAngle = sweepAngle,
            useCenter = false,
            style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
        )
    }
}

// ============================================================================
// PULL TO REFRESH CONTAINER
// ============================================================================

/**
 * Container that adds pull-to-refresh functionality to its content.
 */
@Composable
fun GlassPullToRefreshContainer(
    state: PullToRefreshState,
    onRefresh: suspend () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    
    val nestedScrollConnection = remember(enabled) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // If we're pulling and user scrolls up, consume that
                if (state.pullOffset > 0 && available.y < 0) {
                    val consumed = state.onPull(available.y)
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }
            
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                // If content can't scroll anymore and user is pulling down
                if (enabled && available.y > 0 && source == NestedScrollSource.UserInput) {
                    val consumed = state.onPull(available.y)
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }
            
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (state.pullOffset > 0) {
                    scope.launch {
                        state.onRelease(onRefresh)
                    }
                    return available
                }
                return Velocity.Zero
            }
        }
    }
    
    Box(
        modifier = modifier
            .nestedScroll(nestedScrollConnection)
    ) {
        // Content with offset
        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, state.pullOffset.roundToInt()) }
        ) {
            content()
        }
        
        // Indicator at top
        GlassPullToRefreshIndicator(
            state = state,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(0, (state.pullOffset - 60).roundToInt().coerceAtLeast(-60)) }
        )
    }
}
