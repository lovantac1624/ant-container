package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hieu9779.automate.feature.overlay.builder.PickTarget
import hieu9779.automate.feature.overlay.builder.components.GlassTextField
import hieu9779.automate.feature.overlay.builder.components.GradientActionButton

/**
 * Editor for Swipe action - from/to coordinates and duration.
 */
@Composable
fun SwipeActionEditor(
    fromX: String,
    fromY: String,
    toX: String,
    toY: String,
    duration: String,
    onFromXChange: (String) -> Unit,
    onFromYChange: (String) -> Unit,
    onToXChange: (String) -> Unit,
    onToYChange: (String) -> Unit,
    onDurationChange: (String) -> Unit,
    onPickLocation: (PickTarget) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    Column {
        // Section label - Start Point
        Text(
            text = "Start Point",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.padding(bottom = 6.dp)
        )
        
        // Start coordinates
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassTextField(
                value = fromX,
                onValueChange = { if (it.all { c -> c.isDigit() }) onFromXChange(it) },
                label = "X",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
            Spacer(Modifier.width(8.dp))
            GlassTextField(
                value = fromY,
                onValueChange = { if (it.all { c -> c.isDigit() }) onFromYChange(it) },
                label = "Y",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
        }
        
        Spacer(Modifier.height(12.dp))
        
        // Section label - End Point
        Text(
            text = "End Point",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.padding(bottom = 6.dp)
        )
        
        // End coordinates
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlassTextField(
                value = toX,
                onValueChange = { if (it.all { c -> c.isDigit() }) onToXChange(it) },
                label = "X",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
            Spacer(Modifier.width(8.dp))
            GlassTextField(
                value = toY,
                onValueChange = { if (it.all { c -> c.isDigit() }) onToYChange(it) },
                label = "Y",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
        }
        
        Spacer(Modifier.height(12.dp))
        
        // Pick swipe path button
        GradientActionButton(
            text = "Pick Swipe Path",
            onClick = { onPickLocation(PickTarget.SWIPE_PATH) },
            icon = Icons.Default.GpsFixed,
            gradientColors = listOf(Color(0xFFF59E0B), Color(0xFFEF4444)),
            modifier = Modifier.fillMaxWidth()
        )
        
        Spacer(Modifier.height(12.dp))
        
        // Duration
        GlassTextField(
            value = duration,
            onValueChange = { if (it.all { c -> c.isDigit() }) onDurationChange(it) },
            label = "Duration (ms)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
    }
}
