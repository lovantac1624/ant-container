package hieu9779.automate.feature.execution.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.ExecutionState
import hieu9779.automate.core.ui.window.OverlayDiagnostics
import hieu9779.automate.feature.execution.R


/**
 * D4: Minimal Execution FAB with circular progress ring.
 *
 * Collapsed: 48dp FAB with progress ring + 36dp Kill button (solid red, always visible).
 * Expanded: Above FAB → dark strip with step name, progress bar, loop info, Pause/Stop.
 * Tapping the FAB toggles expand/collapse. Long-visible Kill button closes overlay.
 */
@Composable
fun ExecutionControls(
    executionState: ExecutionState,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onKill: () -> Unit,
    /** Reports floating-button expand/collapse (tap on the FAB toggles it); used for diagnostics. */
    onExpandedChanged: (Boolean) -> Unit = {}
) {
    var isExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(isExpanded) {
        onExpandedChanged(isExpanded)
    }

    val isRunning = executionState is ExecutionState.Running || executionState is ExecutionState.LoopDelaying
    val isPaused = executionState is ExecutionState.Paused
    val isRunningOrPaused = isRunning || isPaused
    val isFinished = executionState is ExecutionState.Completed || executionState is ExecutionState.Failed

    // Track transitions for auto-expand on finish
    var previousState by remember { mutableStateOf<ExecutionState?>(null) }
    LaunchedEffect(executionState) {
        val wasActive = previousState is ExecutionState.Running || previousState is ExecutionState.Paused || previousState is ExecutionState.LoopDelaying
        when {
            wasActive && (executionState is ExecutionState.Completed || executionState is ExecutionState.Failed) -> isExpanded = true
            !wasActive && (executionState is ExecutionState.Running || executionState is ExecutionState.LoopDelaying) -> isExpanded = false
        }
        previousState = executionState
    }

    Column(horizontalAlignment = Alignment.End) {
        // Expanded strip (visible when toggled)
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(expandFrom = Alignment.Bottom),
            exit = shrinkVertically(shrinkTowards = Alignment.Bottom)
        ) {
            ExpandedStrip(
                executionState = executionState,
                onPlay = onPlay,
                onPause = onPause,
                onResume = onResume,
                onStop = onStop,
                onKill = onKill
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Single FAB only — tap to toggle expand, minimal footprint
        Box(
            modifier = Modifier
                .size(48.dp)
                .shadow(6.dp, CircleShape)
                .clip(CircleShape)
                .clickable { isExpanded = !isExpanded },
            contentAlignment = Alignment.Center
        ) {
            // Background
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ExecutionColors.fabBackground, CircleShape)
                    .border(
                        width = 2.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                ExecutionColors.success.copy(alpha = 0.6f),
                                ExecutionColors.accent.copy(alpha = 0.4f)
                            )
                        ),
                        shape = CircleShape
                    )
            )

            // Progress ring (when active)
            if (isRunningOrPaused || isFinished) {
                val progress = calculateProgress(executionState)
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.size(44.dp),
                    color = when {
                        executionState is ExecutionState.Failed -> MaterialTheme.colorScheme.error
                    executionState is ExecutionState.Completed -> ExecutionColors.success
                        executionState is ExecutionState.LoopDelaying -> Color(0xFF818CF8) // Indigo for delay
                        isPaused -> Color(0xFFF59E0B)
                        else -> ExecutionColors.success
                    },
                    trackColor = ExecutionColors.textPrimary.copy(alpha = 0.08f),
                    strokeWidth = 3.dp
                )
            }

            // Center icon
            Icon(
                imageVector = when {
                    isRunning -> Icons.Default.Pause
                    isExpanded -> Icons.Default.ExpandMore
                    else -> Icons.Default.PlayArrow
                },
                contentDescription = "Execution",
                tint = ExecutionColors.textPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/**
 * D4: Expanded control strip with step info, progress bar, and inline controls.
 */
@Composable
private fun ExpandedStrip(
    executionState: ExecutionState,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onKill: () -> Unit
) {
    // Composition proof for field diagnosis: the strip — and with it
    // the Play/Pause control below, which is ALWAYS composed (never
    // state-gated) — entered the composition. If this line appears
    // while no strip is visible on screen, the strip is composed but
    // its AnimatedVisibility expand transition is not progressing:
    // the host window's composition frame clock is paused (in-window
    // hosting couples it to the hosting window's lifecycle owners).
    LaunchedEffect(Unit) {
        OverlayDiagnostics.report(
            "AutoMateVD execution control strip composed: " +
                "state=${executionState.javaClass.simpleName} playComposed=true"
        )
    }

    val isRunning = executionState is ExecutionState.Running || executionState is ExecutionState.LoopDelaying
    val isPaused = executionState is ExecutionState.Paused
    val isRunningOrPaused = isRunning || isPaused
    val progress = calculateProgress(executionState)
    val isDelaying = executionState is ExecutionState.LoopDelaying

    // Just current/total — compact
    val countText = when (executionState) {
        is ExecutionState.Running -> "${executionState.currentActionIndex + 1}/${executionState.totalActions}"
        is ExecutionState.Paused -> "${executionState.pausedAtActionIndex + 1}/${executionState.totalActions}"
        is ExecutionState.LoopDelaying -> {
            val secs = (executionState.remainingMs + 999) / 1000 // ceil
            val min = secs / 60
            val sec = secs % 60
            if (min > 0) "${min}m${sec}s" else "${sec}s"
        }
        is ExecutionState.Completed -> "${executionState.successfulActions}/${executionState.totalActions}"
        is ExecutionState.Failed -> "${executionState.failedAtActionIndex + 1}/${executionState.totalActions}"
        else -> "—"
    }

    val statusLabel = when (executionState) {
        is ExecutionState.Running -> null
        is ExecutionState.LoopDelaying -> "⏳"
        is ExecutionState.Paused -> "⏸"
        is ExecutionState.Completed -> "✓"
        is ExecutionState.Failed -> "✗"
        else -> null
    }

    val loopText = when (executionState) {
        is ExecutionState.Running ->
            if (executionState.totalLoops > 1 || executionState.totalLoops == -1)
                if (executionState.totalLoops == -1) "∞×${executionState.currentLoop}"
                else "${executionState.currentLoop}/${executionState.totalLoops}"
            else null
        is ExecutionState.LoopDelaying ->
            if (executionState.totalLoops > 1 || executionState.totalLoops == -1)
                if (executionState.totalLoops == -1) "∞×${executionState.currentLoop}"
                else "${executionState.currentLoop}/${executionState.totalLoops}"
            else null
        is ExecutionState.Paused ->
            if (executionState.totalLoops > 1 || executionState.totalLoops == -1)
                if (executionState.totalLoops == -1) "∞×${executionState.currentLoop}"
                else "${executionState.currentLoop}/${executionState.totalLoops}"
            else null
        else -> null
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ExecutionColors.fabBackground,
        shadowElevation = 8.dp,
        modifier = Modifier.width(120.dp)
    ) {
        Column(
            modifier = Modifier.padding(8.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Count + status in one row: "3/12" or "⏸ 3/12" or "L2/5 3/12"
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (statusLabel != null) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = when (executionState) {
                            is ExecutionState.Failed -> MaterialTheme.colorScheme.error
                            is ExecutionState.Completed -> ExecutionColors.success
                            else -> Color(0xFFF59E0B)
                        }
                    )
                }
                if (loopText != null) {
                    Text(
                        text = "L$loopText",
                        style = MaterialTheme.typography.labelSmall,
                        color = ExecutionColors.success.copy(alpha = 0.7f)
                    )
                }
                Text(
                    text = countText,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = ExecutionColors.textPrimary
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Thin progress bar
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .width(64.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = when {
                    executionState is ExecutionState.Failed -> MaterialTheme.colorScheme.error
                    executionState is ExecutionState.Completed -> ExecutionColors.success
                    isDelaying -> Color(0xFF818CF8) // Indigo for delay timer
                    isPaused -> Color(0xFFF59E0B)
else -> ExecutionColors.success
                    },
                trackColor = ExecutionColors.textDisabled.copy(alpha = 0.1f)
            )

            // Inline controls — always show Play/Pause + Kill; Stop when active
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Play / Pause / Resume
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(ExecutionColors.success.copy(alpha = 0.2f))
                        .clickable {
                            when (executionState) {
                                is ExecutionState.Running -> onPause()
                                is ExecutionState.LoopDelaying -> onPause()
                                is ExecutionState.Paused -> onResume()
                                else -> onPlay()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = if (executionState is ExecutionState.LoopDelaying) Color(0xFF818CF8) else ExecutionColors.success,
                        modifier = Modifier.size(16.dp)
                    )
                }

                // Stop (only when running/paused)
                if (isRunningOrPaused) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFF59E0B).copy(alpha = 0.2f))
                            .clickable { onStop() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Stop,
                            contentDescription = stringResource(R.string.execution_control_stop),
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // Kill — close overlay
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(ExecutionColors.fabKillRed.copy(alpha = 0.25f))
                        .clickable { onKill() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.execution_control_kill),
                        tint = ExecutionColors.fabKillRed,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

private fun calculateProgress(state: ExecutionState): Float = when (state) {
    is ExecutionState.Running ->
        if (state.totalActions > 0) state.currentActionIndex.toFloat() / state.totalActions else 0f
    is ExecutionState.Paused ->
        if (state.totalActions > 0) state.pausedAtActionIndex.toFloat() / state.totalActions else 0f
    is ExecutionState.LoopDelaying ->
        if (state.totalDelayMs > 0) 1f - (state.remainingMs.toFloat() / state.totalDelayMs) else 0f
    is ExecutionState.Completed -> 1f
    is ExecutionState.Failed ->
        if (state.totalActions > 0) state.failedAtActionIndex.toFloat() / state.totalActions else 0f
    else -> 0f
}


