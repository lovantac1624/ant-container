package hieu9779.automate.feature.execution.history

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingUp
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hieu9779.automate.core.domain.model.ExecutionRecord
import hieu9779.automate.core.ui.components.glass.GlassCard
import hieu9779.automate.core.ui.components.glass.GlassSurface
import hieu9779.automate.core.ui.components.navigation.GlassTopBar
import hieu9779.automate.core.ui.theme.Dimens
import org.koin.androidx.compose.koinViewModel
import java.text.SimpleDateFormat
import java.util.*

/**
 * Execution Dashboard — a rich overview of macro execution stats.
 *
 * Features:
 * - Summary stat cards (total runs, success rate, avg duration, streak)
 * - Success rate line chart (last 7 days)
 * - Timeline view of recent executions
 * - Top performing macros
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExecutionDashboardScreen(
    onNavigateBack: () -> Unit,
    onViewHistory: () -> Unit,
    viewModel: ExecutionHistoryViewModel = koinViewModel()
) {
    val records by viewModel.executionRecords.collectAsStateWithLifecycle()
    val stats = remember(records) { computeDashboardStats(records) }

    Scaffold(
        topBar = {
            GlassTopBar(
                title = "Execution Dashboard",
                navigationIcon = Icons.AutoMirrored.Filled.ArrowBack,
                onNavigationClick = onNavigateBack,
                actions = {
                    IconButton(onClick = onViewHistory) {
                        Icon(Icons.Default.History, contentDescription = "View History")
                    }
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(Dimens.Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Dimens.Spacing.md)
        ) {
            // Summary Stats Row
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm)
                ) {
                    item {
                        StatCard(
                            icon = Icons.Default.PlayCircle,
                            label = "Total Runs",
                            value = stats.totalRuns.toString(),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    item {
                        StatCard(
                            icon = Icons.Default.CheckCircle,
                            label = "Success Rate",
                            value = "${stats.successRatePercent}%",
                            color = Color(0xFF4CAF50)
                        )
                    }
                    item {
                        StatCard(
                            icon = Icons.Default.Timer,
                            label = "Avg Duration",
                            value = "${stats.avgDurationMs}ms",
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    item {
                        StatCard(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            label = "Streak",
                            value = "${stats.currentStreak}",
                            color = Color(0xFFFF9800)
                        )
                    }
                }
            }

            // Success Rate Chart
            item {
                GlassCard(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(Dimens.Spacing.md)) {
                        Text(
                            text = "Success Rate (Last 7 Days)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(Dimens.Spacing.md))
                        SuccessRateChart(
                            dailyRates = stats.last7DaysSuccessRate,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
                        )
                    }
                }
            }

            // Timeline Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Timeline",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = onViewHistory) {
                        Text("View All")
                    }
                }
            }

            // Timeline Items
            val recentRecords = records.take(20)
            items(
                items = recentRecords,
                key = { it.id }
            ) { record ->
                TimelineItem(record = record)
            }

            if (records.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.Analytics,
                                contentDescription = null,
                                modifier = Modifier.size(64.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                            Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
                            Text(
                                "No execution data yet",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "Run your first macro to see stats here",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCard(
    icon: ImageVector,
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    GlassSurface(
        modifier = modifier.width(140.dp)
    ) {
        Column(
            modifier = Modifier.padding(Dimens.Spacing.md),
            horizontalAlignment = Alignment.Start
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(Dimens.Spacing.sm))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = color
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SuccessRateChart(
    dailyRates: List<Float>,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error

    Canvas(modifier = modifier) {
        if (dailyRates.isEmpty()) return@Canvas

        val spacingX = size.width / (dailyRates.size - 1).coerceAtLeast(1)
        val points = dailyRates.mapIndexed { index, rate ->
            Offset(
                x = index * spacingX,
                y = size.height - (rate / 100f * size.height)
            )
        }

        // Draw grid lines
        for (i in 0..4) {
            val y = size.height * (1 - i / 4f)
            drawLine(
                color = primaryColor.copy(alpha = 0.1f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f
            )
        }

        // Draw line
        if (points.size >= 2) {
            val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                for (i in 1 until points.size) {
                    lineTo(points[i].x, points[i].y)
                }
            }
            drawPath(path, primaryColor, style = Stroke(width = 3f))
        }

        // Draw dots
        points.forEachIndexed { index, point ->
            val rate = dailyRates[index]
            val dotColor = if (rate >= 80f) primaryColor else errorColor
            drawCircle(dotColor, radius = 5f, center = point)
        }
    }
}

@Composable
private fun TimelineItem(record: ExecutionRecord) {
    val color = if (record.success) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.sm),
        verticalAlignment = Alignment.Top
    ) {
        // Timeline dot + line
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(24.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(color)
                }
            }
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(40.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawLine(
                        color = color.copy(alpha = 0.3f),
                        start = Offset(size.width / 2, 0f),
                        end = Offset(size.width / 2, size.height),
                        strokeWidth = 2f
                    )
                }
            }
        }

        // Content
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = record.macroName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = buildString {
                    append(if (record.success) "✓ Success" else "✗ Failed")
                    append(" • ${record.executedActions}/${record.totalActions} actions")
                    append(" • ${record.executionTimeMs}ms")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Timestamp
        Text(
            text = formatTime(record.timestamp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// --- Helper Functions ---

private data class DashboardStats(
    val totalRuns: Int,
    val successRatePercent: Int,
    val avgDurationMs: Long,
    val currentStreak: Int,
    val last7DaysSuccessRate: List<Float>
)

private fun computeDashboardStats(records: List<ExecutionRecord>): DashboardStats {
    if (records.isEmpty()) {
        return DashboardStats(0, 0, 0, 0, emptyList())
    }

    val totalRuns = records.size
    val successCount = records.count { it.success }
    val successRate = (successCount * 100f / totalRuns).toInt()
    val avgDuration = records.map { it.executionTimeMs }.average().toLong()

    // Current success streak
    var streak = 0
    for (record in records) {
        if (record.success) streak++ else break
    }

    // Last 7 days success rates
    val cal = Calendar.getInstance()
    val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

    val last7Days = (6 downTo 0).map { daysAgo ->
        val tempCal = Calendar.getInstance()
        tempCal.add(Calendar.DAY_OF_YEAR, -daysAgo)
        dayFormat.format(tempCal.time)
    }

    val dailyRates = last7Days.map { day ->
        val dayRecords = records.filter {
            dayFormat.format(Date(it.timestamp)) == day
        }
        if (dayRecords.isEmpty()) 0f
        else dayRecords.count { it.success } * 100f / dayRecords.size
    }

    return DashboardStats(
        totalRuns = totalRuns,
        successRatePercent = successRate,
        avgDurationMs = avgDuration,
        currentStreak = streak,
        last7DaysSuccessRate = dailyRates
    )
}

private fun formatTime(timestamp: Long): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
    return sdf.format(Date(timestamp))
}
