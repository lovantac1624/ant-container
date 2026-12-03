package hieu9779.automate.feature.execution.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.VariablePreset

// ============================================================================
// SAVE PRESET DIALOG
// ============================================================================

/**
 * Dialog for saving a variable preset.
 * Uses Box+Surface pattern for overlay compatibility (no AlertDialog).
 */
@Composable
internal fun SavePresetDialog(
    existingPresets: List<VariablePreset>,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var presetName by remember { mutableStateOf("") }
    val existingNames = remember(existingPresets) {
        existingPresets.map { it.name.lowercase() }.toSet()
    }
    val isDuplicate = presetName.isNotBlank() && presetName.lowercase().trim() in existingNames
    val isAtLimit = existingPresets.size >= VariablePreset.MAX_PRESETS_PER_MACRO && !isDuplicate
    val isValid = presetName.isNotBlank() && presetName.length <= 50 && !isAtLimit

    OverlayDialog(onDismiss = onDismiss, maxWidth = 360.dp) {
        Column(modifier = Modifier.padding(24.dp)) {
            // Title
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Save,
                    contentDescription = null,
                    tint = ExecutionColors.accent,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Save Preset",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = ExecutionColors.textPrimary
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Save current variable values for quick restore later.",
                style = MaterialTheme.typography.bodySmall,
                color = ExecutionColors.textSecondary
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Name input
            OutlinedTextField(
                value = presetName,
                onValueChange = { if (it.length <= 50) presetName = it },
                label = { Text("Preset Name") },
                placeholder = { Text("e.g., Shop A Config") },
                singleLine = true,
                isError = isAtLimit,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = ExecutionColors.textPrimary,
                    unfocusedTextColor = ExecutionColors.textPrimary,
                    focusedBorderColor = if (isDuplicate) ExecutionColors.warning else ExecutionColors.accent,
                    unfocusedBorderColor = ExecutionColors.textTertiary,
                    focusedLabelColor = if (isDuplicate) ExecutionColors.warning else ExecutionColors.accent,
                    unfocusedLabelColor = ExecutionColors.textTertiary,
                    cursorColor = ExecutionColors.accent,
                    errorBorderColor = ExecutionColors.error,
                    errorLabelColor = ExecutionColors.error
                ),
                modifier = Modifier.fillMaxWidth()
            )

            // Status messages
            if (isDuplicate) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "⚠️ A preset with this name exists and will be updated",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExecutionColors.warning
                )
            }
            if (isAtLimit) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Maximum ${VariablePreset.MAX_PRESETS_PER_MACRO} presets reached. Delete one first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ExecutionColors.error
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(contentColor = ExecutionColors.textTertiary)
                ) {
                    Text("Cancel")
                }
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(
                    onClick = { onSave(presetName.trim()) },
                    enabled = isValid,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = ExecutionColors.accent,
                        disabledContentColor = ExecutionColors.textDisabled
                    )
                ) {
                    Text(
                        if (isDuplicate) "Update" else "Save",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

// ============================================================================
// DELETE PRESET DIALOG
// ============================================================================

/**
 * Dialog for confirming preset deletion.
 * Uses Box+Surface pattern for overlay compatibility (no AlertDialog).
 */
@Composable
internal fun DeletePresetDialog(
    presetName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    OverlayDialog(onDismiss = onDismiss, maxWidth = 360.dp) {
        Column(modifier = Modifier.padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null,
                    tint = ExecutionColors.error,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "Delete Preset",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = ExecutionColors.textPrimary
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "Are you sure you want to delete \"$presetName\"?",
                style = MaterialTheme.typography.bodyMedium,
                color = ExecutionColors.textPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "This will also remove it from all synced devices.",
                style = MaterialTheme.typography.bodySmall,
                color = ExecutionColors.textSecondary
            )

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(contentColor = ExecutionColors.textTertiary)
                ) {
                    Text("Cancel")
                }
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(
                    onClick = onConfirm,
                    colors = ButtonDefaults.textButtonColors(contentColor = ExecutionColors.error)
                ) {
                    Text("Delete", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ============================================================================
// STRING EDIT DIALOG (RuntimeVariablePanel)
// ============================================================================

/**
 * Inline single-line text editor for STRING variables in the FlowRow chip layout.
 * Uses Box+Surface pattern for overlay compatibility.
 */
@Composable
internal fun RuntimeStringEditDialog(
    variableName: String,
    currentValue: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(currentValue) }

    OverlayDialog(onDismiss = onDismiss, maxWidth = 340.dp) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = variableName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = ExecutionColors.textPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Edit value",
                style = MaterialTheme.typography.bodySmall,
                color = ExecutionColors.textTertiary
            )
            Spacer(Modifier.height(12.dp))
            androidx.compose.foundation.text.BasicTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = ExecutionColors.textPrimary
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(ExecutionColors.VarType.string),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ExecutionColors.inputBackground, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                decorationBox = { inner ->
                    Box {
                        if (text.isEmpty()) {
                            Text(
                                "Enter text…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ExecutionColors.textDisabled
                            )
                        }
                        inner()
                    }
                }
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(contentColor = ExecutionColors.textTertiary)
                ) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = { onConfirm(text) },
                    colors = ButtonDefaults.textButtonColors(contentColor = ExecutionColors.VarType.string)
                ) { Text("OK", fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

// ============================================================================
// NUMBER EDIT DIALOG (RuntimeVariablePanel)
// ============================================================================

/**
 * Inline numeric editor for NUMBER variables in the FlowRow chip layout.
 * Uses Box+Surface pattern for overlay compatibility.
 */
@Composable
internal fun RuntimeNumberEditDialog(
    variableName: String,
    currentValue: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(currentValue) }

    OverlayDialog(onDismiss = onDismiss, maxWidth = 280.dp) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = variableName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = ExecutionColors.textPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Edit number",
                style = MaterialTheme.typography.bodySmall,
                color = ExecutionColors.textTertiary
            )
            Spacer(Modifier.height(12.dp))
            androidx.compose.foundation.text.BasicTextField(
                value = text,
                onValueChange = { newVal ->
                    if (newVal.isEmpty() || newVal == "-" || newVal == "." ||
                        newVal.all { c -> c.isDigit() || c == '.' || c == '-' }
                    ) {
                        text = newVal
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = ExecutionColors.textPrimary
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(ExecutionColors.VarType.number),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ExecutionColors.inputBackground, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                decorationBox = { inner ->
                    Box {
                        if (text.isEmpty()) {
                            Text(
                                "0",
                                style = MaterialTheme.typography.bodyMedium,
                                color = ExecutionColors.textDisabled
                            )
                        }
                        inner()
                    }
                }
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onDismiss,
                    colors = ButtonDefaults.textButtonColors(contentColor = ExecutionColors.textTertiary)
                ) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = { onConfirm(text) },
                    colors = ButtonDefaults.textButtonColors(contentColor = ExecutionColors.VarType.number)
                ) { Text("OK", fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

// ============================================================================
// OVERLAY DIALOG SHELL
// ============================================================================

/**
 * Reusable overlay-safe dialog shell (Box+Surface with scrim).
 *
 * This pattern is required for system overlays — cannot use AlertDialog.
 */
@Composable
internal fun OverlayDialog(
    onDismiss: () -> Unit,
    maxWidth: androidx.compose.ui.unit.Dp = 300.dp,
    maxHeight: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ExecutionColors.scrim)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = ExecutionColors.background,
            tonalElevation = 6.dp,
            modifier = Modifier
                .widthIn(max = maxWidth)
                .then(
                    if (maxHeight != androidx.compose.ui.unit.Dp.Unspecified)
                        Modifier.heightIn(max = maxHeight)
                    else Modifier
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {} // Consume clicks on dialog surface
                )
        ) {
            content()
        }
    }
}
