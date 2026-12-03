package hieu9779.automate.feature.overlay.builder.components.conditions

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.Region

@Composable
fun TextVisibleConditionContent(
    condition: MacroCondition.TextVisible,
    onUpdate: (MacroCondition.TextVisible) -> Unit,
    onPickRegion: (Region?) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Text Input
        OutlinedTextField(
            value = condition.text,
            onValueChange = { onUpdate(condition.copy(text = it)) },
            label = { Text("Text to find") },
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) },
            singleLine = true
        )

        // Region Selection
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Search Region:", style = MaterialTheme.typography.bodyMedium)
            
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

        // Options
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = condition.isCaseSensitive,
                        onCheckedChange = { onUpdate(condition.copy(isCaseSensitive = it)) }
                    )
                    Text("Case Sensitive")
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = condition.isInverted,
                        onCheckedChange = { onUpdate(condition.copy(isInverted = it)) }
                    )
                    Text("Invert (Not Visible)")
                }
            }
            
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = condition.ignoreDiacritics,
                    onCheckedChange = { onUpdate(condition.copy(ignoreDiacritics = it)) }
                )
                Text("Ignore Accents (Vietnamese)")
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
}
