package hieu9779.automate.feature.overlay.builder.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hieu9779.automate.feature.overlay.builder.theme.BuilderColors

/**
 * Header bar for sliding panels with back button, title, and optional trailing content.
 */
@Composable
fun PanelHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(BuilderColors.panelBackground)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Back button
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(BuilderColors.surface)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = BuilderColors.textSecondary,
                modifier = Modifier.size(16.dp)
            )
        }

        // Subtitle badge (e.g. "#3")
        if (subtitle != null) {
            Text(
                text = subtitle,
                color = BuilderColors.accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(BuilderColors.accentDim)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        // Title
        Text(
            text = title,
            color = BuilderColors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )

        // Trailing
        trailing?.invoke(this)
    }

    // Divider
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(BuilderColors.divider)
    )
}

/**
 * Auto-save badge — shown in panel headers.
 */
@Composable
fun AutoSaveBadge() {
    Text(
        text = "auto-save",
        color = BuilderColors.success,
        fontSize = 9.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(BuilderColors.successDim)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}
