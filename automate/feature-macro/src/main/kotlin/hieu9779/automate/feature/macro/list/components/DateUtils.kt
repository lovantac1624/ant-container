package hieu9779.automate.feature.macro.list.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import hieu9779.automate.feature.macro.R
import java.text.SimpleDateFormat
import java.util.*

/**
 * Converts a timestamp to a human-readable relative time string.
 * 
 * Examples:
 * - "Just now" (< 1 minute)
 * - "5 minutes ago"
 * - "2 hours ago"
 * - "3 days ago"
 * - "Mar 15, 2025" (> 7 days)
 */
@Composable
fun Long.toRelativeTime(): String {
    val now = System.currentTimeMillis()
    val diff = now - this
    
    return when {
        diff < 60_000 -> stringResource(R.string.time_just_now)
        diff < 3600_000 -> stringResource(R.string.time_minutes_ago, diff / 60_000)
        diff < 86400_000 -> stringResource(R.string.time_hours_ago, diff / 3600_000)
        diff < 604800_000 -> stringResource(R.string.time_days_ago, diff / 86400_000)
        else -> SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date(this))
    }
}
