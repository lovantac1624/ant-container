package hieu9779.automate.feature.overlay.builder.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
 * Vertical tab rail used in landscape mode.
 * Replaces the horizontal [OverlayTabBar] to preserve vertical space.
 *
 * Displays tabs as a narrow column (48dp wide) on the left edge of the builder card.
 */
@Composable
fun OverlayTabRailVertical(
    selectedTab: BuilderTab,
    onTabSelected: (BuilderTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(52.dp)
            .fillMaxHeight()
            .background(BuilderColors.backgroundDark)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BuilderTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            VerticalTabItem(
                tab = tab,
                selected = selected,
                onClick = { onTabSelected(tab) }
            )
        }
    }
}

@Composable
private fun VerticalTabItem(
    tab: BuilderTab,
    selected: Boolean,
    onClick: () -> Unit
) {
    val color = if (selected) BuilderColors.accent else BuilderColors.textTertiary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        // Active indicator — horizontal 2dp pill at top of item
        Box(
            modifier = Modifier
                .width(20.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(if (selected) BuilderColors.accent else BuilderColors.backgroundDark)
        )

        Icon(
            imageVector = tab.icon,
            contentDescription = tab.label,
            tint = color,
            modifier = Modifier.size(18.dp)
        )

        Text(
            text = tab.label,
            color = color,
            fontSize = 9.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            lineHeight = 11.sp
        )
    }
}
