package hieu9779.automate.core.ui.components.dialogs

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.R
import hieu9779.automate.core.ui.theme.AutoMateTheme
import kotlinx.coroutines.delay

// ============================================================================
// GLASS CONFIRM DIALOG
// ============================================================================

/**
 * Glass-styled confirmation dialog with dark overlay backdrop.
 *
 * Used for confirming destructive actions (delete, discard) in overlay builder
 * and other contexts. Features:
 * - Full-screen dark scrim backdrop
 * - Glass/dark themed surface
 * - Customizable confirm/dismiss text and colors
 *
 * @param title Dialog title
 * @param text Composable content for the dialog body
 * @param onConfirm Callback when confirmed
 * @param onDismiss Callback when dismissed
 * @param confirmText Text for confirm button
 * @param dismissText Text for dismiss button
 * @param confirmColor Color for confirm button text
 */
@Composable
fun GlassConfirmDialog(
    title: String,
    text: @Composable () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmText: String = stringResource(R.string.action_confirm),
    dismissText: String = stringResource(R.string.action_cancel),
    confirmColor: Color = Color(0xFF6366F1)
) {
    val dialogBackground = AutoMateTheme.extendedColors.glassSurface
    val textColor = MaterialTheme.colorScheme.onSurface

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(enabled = true, onClick = {}) // Block clicks through
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = dialogBackground,
            tonalElevation = 6.dp,
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = textColor
                )
                Spacer(Modifier.height(16.dp))
                text()
                Spacer(Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(
                            dismissText,
                            color = textColor.copy(alpha = 0.6f)
                        )
                    }
                    TextButton(onClick = onConfirm) {
                        Text(confirmText, color = confirmColor)
                    }
                }
            }
        }
    }
}

// ============================================================================
// GLASS INPUT DIALOG
// ============================================================================

private const val TAG = "GlassInputDialog"

/**
 * Glass-styled input dialog with text field and dark overlay backdrop.
 *
 * Similar to [GlassConfirmDialog] but includes a single-line text input.
 * Auto-focuses the text field and shows keyboard on appearance.
 * Text is initially selected for easy replacement.
 *
 * @param title Dialog title
 * @param initialValue Initial text value (selected by default)
 * @param label Optional label for the text field
 * @param onConfirm Callback with entered text when confirmed
 * @param onDismiss Callback when dismissed
 * @param confirmText Text for confirm button
 * @param dismissText Text for dismiss button
 * @param confirmColor Color for confirm button text
 */
@Composable
fun GlassInputDialog(
    title: String,
    initialValue: String = "",
    label: String = "",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    confirmText: String = stringResource(R.string.action_confirm),
    dismissText: String = stringResource(R.string.action_cancel),
    confirmColor: Color = Color(0xFF6366F1)
) {
    val dialogBackground = AutoMateTheme.extendedColors.glassSurface
    val textColor = MaterialTheme.colorScheme.onSurface

    // Use TextFieldValue to control selection (select all text initially)
    var textFieldValue by remember {
        mutableStateOf(TextFieldValue(initialValue, TextRange(0, initialValue.length)))
    }

    // Focus requester to auto-focus the text field
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    // Request focus and show keyboard when dialog appears
    LaunchedEffect(Unit) {
        delay(100) // Small delay to ensure UI is ready
        try {
            focusRequester.requestFocus()
        } catch (e: Exception) {
            Log.e(TAG, "Focus request failed: ${e.message}")
        }
        delay(100)
        keyboardController?.show()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onDismiss() }
            )
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = dialogBackground,
            tonalElevation = 6.dp,
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { } // Consume clicks on dialog surface
                )
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = textColor
                )
                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = textFieldValue,
                    onValueChange = { textFieldValue = it },
                    label = if (label.isNotEmpty()) {
                        { Text(label) }
                    } else null,
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = textColor,
                        unfocusedTextColor = textColor,
                        focusedBorderColor = confirmColor,
                        unfocusedBorderColor = textColor.copy(alpha = 0.3f),
                        cursorColor = confirmColor,
                        focusedLabelColor = confirmColor,
                        unfocusedLabelColor = textColor.copy(alpha = 0.6f),
                        selectionColors = TextSelectionColors(
                            handleColor = confirmColor,
                            backgroundColor = confirmColor.copy(alpha = 0.3f)
                        )
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
                Spacer(Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(
                            dismissText,
                            color = textColor.copy(alpha = 0.6f)
                        )
                    }
                    TextButton(
                        onClick = { onConfirm(textFieldValue.text) },
                        enabled = textFieldValue.text.isNotBlank()
                    ) {
                        Text(confirmText, color = confirmColor)
                    }
                }
            }
        }
    }
}
