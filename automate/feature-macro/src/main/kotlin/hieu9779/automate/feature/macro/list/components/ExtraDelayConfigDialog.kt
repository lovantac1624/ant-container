package hieu9779.automate.feature.macro.list.components

import hieu9779.automate.core.ui.components.dialogs.HostedAlertDialog

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.feature.macro.R

/**
 * Dialog for configuring extra post delay for imported groups.
 * 
 * When enabled, this delay is added to each action's postDelay during execution,
 * which helps slower devices that need more time between actions.
 * 
 * @param group The imported group to configure
 * @param onDismiss Called when dialog is dismissed
 * @param onSave Called with the enabled state and delay value
 */
@Composable
fun ExtraDelayConfigDialog(
    group: MacroGroup,
    onDismiss: () -> Unit,
    onSave: (enabled: Boolean, delayMs: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    // Initialize with current extra delay values
    var delayValue by remember(group.id) { 
        mutableLongStateOf(group.extraPostDelay.coerceIn(0L, 5000L))
    }
    
    // Track if extra delay is enabled
    var isEnabled by remember(group.id) {
        mutableStateOf(group.extraPostDelayEnabled)
    }
    
    HostedAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Timer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = stringResource(R.string.extra_delay_config_title),
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Group name
                Text(
                    text = group.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                
                // Description
                Text(
                    text = stringResource(R.string.extra_delay_config_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                
                // Enable/Disable Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.extra_delay_enable),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (isEnabled) {
                                stringResource(R.string.extra_delay_status_enabled, delayValue)
                            } else {
                                stringResource(R.string.extra_delay_status_disabled)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isEnabled) MaterialTheme.colorScheme.primary 
                                   else MaterialTheme.colorScheme.outline
                        )
                    }
                    Switch(
                        checked = isEnabled,
                        onCheckedChange = { isEnabled = it }
                    )
                }
                
                // Delay slider - only shown when enabled
                AnimatedVisibility(
                    visible = isEnabled,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.extra_delay_label),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${delayValue}ms",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                
                                // Reset to 500ms button
                                Spacer(modifier = Modifier.width(8.dp))
                                IconButton(
                                    onClick = { delayValue = 500L }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.RestartAlt,
                                        contentDescription = stringResource(R.string.extra_delay_reset),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        // Slider: 0ms - 5000ms (step 100ms)
                        Slider(
                            value = delayValue.toFloat(),
                            onValueChange = { delayValue = it.toLong() },
                            valueRange = 0f..5000f,
                            steps = 49,  // 0, 100, 200, ..., 5000 (51 values, 49 steps)
                            modifier = Modifier.fillMaxWidth()
                        )
                        
                        // Min/Max labels
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "0ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                            Text(
                                text = "5000ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }
                
                // Info text
                Text(
                    text = stringResource(R.string.extra_delay_config_info),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(isEnabled, delayValue)
                }
            ) {
                Text(stringResource(R.string.extra_delay_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
        modifier = modifier
    )
}
