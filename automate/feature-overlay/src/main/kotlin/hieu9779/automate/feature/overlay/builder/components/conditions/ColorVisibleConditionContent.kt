package hieu9779.automate.feature.overlay.builder.components.conditions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.Region

/**
 * Editor for the ColorVisible condition: hex color + per-channel tolerance,
 * optional search region, invert and skip-on-pass — mirroring
 * TextVisibleConditionContent's layout.
 */
@Composable
fun ColorVisibleConditionContent(
    condition: MacroCondition.ColorVisible,
    onUpdate: (MacroCondition.ColorVisible) -> Unit,
    onPickRegion: (Region?) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = condition.colorHex,
            onValueChange = { onUpdate(condition.copy(colorHex = it)) },
            label = { Text("Color (#RRGGBB)") },
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) },
            singleLine = true
        )

        OutlinedTextField(
            value = condition.tolerance.toString(),
            onValueChange = { value ->
                value.toIntOrNull()?.let { onUpdate(condition.copy(tolerance = it.coerceIn(0, 255))) }
            },
            label = { Text("Tolerance per channel (0-255)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) },
            singleLine = true
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Search Region:")
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(
                    selected = condition.searchRegion == null,
                    onClick = { onUpdate(condition.copy(searchRegion = null)) },
                    label = { Text("Full Screen") }
                )
                FilterChip(
                    selected = condition.searchRegion != null,
                    onClick = { onPickRegion(condition.searchRegion) },
                    label = { Text(if (condition.searchRegion != null) "Custom Region" else "Select Region") },
                    leadingIcon = { Icon(Icons.Default.Crop, null) }
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = condition.isInverted,
                onCheckedChange = { onUpdate(condition.copy(isInverted = it)) }
            )
            Text("Invert (Color Not Visible)")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = condition.skipOnPass,
                onCheckedChange = { onUpdate(condition.copy(skipOnPass = it)) }
            )
            Text("Skip action if condition passes")
        }
    }
}
