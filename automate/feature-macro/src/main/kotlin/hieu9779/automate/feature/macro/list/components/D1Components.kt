package hieu9779.automate.feature.macro.list.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.ui.components.glass.GlassSurface
import hieu9779.automate.core.ui.theme.Dimens
import java.util.Calendar

/**
 * D1: Greeting header with user's time-of-day greeting.
 */
@Composable
fun GreetingHeader(
    macroCount: Int,
    modifier: Modifier = Modifier
) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning ☀️"
            in 12..17 -> "Good afternoon 🌤"
            in 18..21 -> "Good evening 🌙"
            else -> "Night owl 🦉"
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.Spacing.md)
            .padding(top = Dimens.Spacing.sm, bottom = Dimens.Spacing.xxs)
    ) {
        Text(
            text = greeting,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "Your Macros",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * D1: Stats bar — 3 glass cards showing key metrics.
 */
@Composable
fun StatsBar(
    macros: List<Macro>,
    modifier: Modifier = Modifier
) {
    val totalMacros = macros.size
    val activeMacros = macros.count { it.isEnabled }
    val totalActions = macros.sumOf { it.actions.size }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.Spacing.md, vertical = Dimens.Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.xs)
    ) {
        StatCard(
            value = "$totalMacros",
            label = "Macros",
            icon = Icons.Default.Favorite,
            iconTint = Color(0xFF3B82F6),
            modifier = Modifier.weight(1f)
        )
        StatCard(
            value = "$activeMacros",
            label = "Active",
            icon = Icons.Default.PlayArrow,
            iconTint = Color(0xFF22C55E),
            modifier = Modifier.weight(1f)
        )
        StatCard(
            value = "$totalActions",
            label = "Actions",
            icon = Icons.Default.TrendingUp,
            iconTint = Color(0xFF8B5CF6),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun StatCard(
    value: String,
    label: String,
    icon: ImageVector,
    iconTint: Color,
    modifier: Modifier = Modifier
) {
    GlassSurface(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.Spacing.sm, vertical = Dimens.Spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = iconTint
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
