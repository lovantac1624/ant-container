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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import kotlin.math.roundToInt

/**
 * Dialog for configuring custom threshold override for imported groups.
 * 
 * When a threshold is configured, it has the highest priority during execution,
 * overriding both template-level and condition-level thresholds.
 * 
 * @param group The imported group to configure
 * @param onDismiss Called when dialog is dismissed
 * @param onSave Called with the new threshold value (null = reset to template defaults)
 */
@Composable
fun ThresholdConfigDialog(
    group: MacroGroup,
    onDismiss: () -> Unit,
    onSave: (Float?) -> Unit,
    modifier: Modifier = Modifier
) {
    // Initialize with current custom threshold or default 0.8
    var thresholdValue by remember(group.id) { 
        mutableFloatStateOf(group.customThreshold ?: 0.8f) 
    }
    
    // Track if using custom threshold - OFF by default for new groups, ON if already configured
    var isCustomEnabled by remember(group.id) {
        mutableStateOf(group.customThreshold != null)
    }
    
    HostedAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = stringResource(R.string.threshold_config_title),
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
                    text = stringResource(R.string.threshold_config_description),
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
                            text = stringResource(R.string.threshold_enable_custom),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (isCustomEnabled) {
                                stringResource(R.string.threshold_status_custom, "${(thresholdValue * 100).roundToInt()}%")
                            } else {
                                stringResource(R.string.threshold_status_default)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isCustomEnabled) MaterialTheme.colorScheme.primary 
                                   else MaterialTheme.colorScheme.outline
                        )
                    }
                    Switch(
                        checked = isCustomEnabled,
                        onCheckedChange = { isCustomEnabled = it }
                    )
                }
                
                // Threshold slider - only shown when custom is enabled
                AnimatedVisibility(
                    visible = isCustomEnabled,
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
                                text = stringResource(R.string.threshold_label),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${(thresholdValue * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                
                                // Reset to 80% button
                                Spacer(modifier = Modifier.width(8.dp))
                                IconButton(
                                    onClick = { thresholdValue = 0.8f }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.RestartAlt,
                                        contentDescription = stringResource(R.string.threshold_reset),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        // Slider: 50% - 100%
                        Slider(
                            value = thresholdValue,
                            onValueChange = { thresholdValue = it },
                            valueRange = 0.5f..1.0f,
                            steps = 9,  // 50, 55, 60, 65, 70, 75, 80, 85, 90, 95, 100
                            modifier = Modifier.fillMaxWidth()
                        )
                        
                        // Min/Max labels
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "50%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                            Text(
                                text = "100%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }
                
                // Info text
                Text(
                    text = stringResource(R.string.threshold_config_info),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val newThreshold = if (isCustomEnabled) thresholdValue else null
                    onSave(newThreshold)
                }
            ) {
                Text(stringResource(R.string.threshold_save))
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
