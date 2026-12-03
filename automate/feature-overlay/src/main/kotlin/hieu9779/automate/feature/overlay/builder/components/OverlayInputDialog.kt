package hieu9779.automate.feature.overlay.builder.components

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import hieu9779.automate.core.ui.R as CoreUiR

private const val TAG = "OverlayInputDialog"

/**
 * A styled input dialog for the overlay builder.
 * Similar to OverlayConfirmDialog but with a text input field.
 *
 * @deprecated Use [hieu9779.automate.core.ui.components.dialogs.GlassInputDialog] instead.
 * This overlay-specific version will be removed in a future release.
 */
@Deprecated(
    message = "Use GlassInputDialog from core-ui instead",
    replaceWith = ReplaceWith(
        "GlassInputDialog(title, initialValue, label, onConfirm, onDismiss, confirmText, dismissText, confirmColor)",
        "hieu9779.automate.core.ui.components.dialogs.GlassInputDialog"
    )
)
@Composable
fun OverlayInputDialog(
    title: String,
    initialValue: String = "",
    label: String = "",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    confirmText: String = stringResource(CoreUiR.string.action_confirm),
    dismissText: String = stringResource(CoreUiR.string.action_cancel),
    confirmColor: Color = Color(0xFF6366F1)
) {
    val dialogBackground = Color(0xFF1A1A2E)
    val textColor = Color.White.copy(alpha = 0.9f)
    
    Log.d(TAG, "OverlayInputDialog composing, title=$title, initialValue=$initialValue")
    
    // Use TextFieldValue to control selection (select all text initially)
    var textFieldValue by remember { 
        mutableStateOf(TextFieldValue(initialValue, TextRange(0, initialValue.length))) 
    }
    
    // Focus requester to auto-focus the text field
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    
    Log.d(TAG, "keyboardController is null: ${keyboardController == null}")
    
    // Request focus and show keyboard when dialog appears
    LaunchedEffect(Unit) {
        Log.d(TAG, "LaunchedEffect started")
        delay(100) // Small delay to ensure UI is ready
        Log.d(TAG, "Requesting focus...")
        try {
            focusRequester.requestFocus()
            Log.d(TAG, "Focus requested successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Focus request failed: ${e.message}")
        }
        delay(100)
        Log.d(TAG, "Showing keyboard...")
        keyboardController?.show()
        Log.d(TAG, "Keyboard show called")
    }
    
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = { 
                    Log.d(TAG, "Box clicked - dismissing")
                    onDismiss() 
                }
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
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null,
                    onClick = { Log.d(TAG, "Surface clicked") } // Consume clicks on dialog surface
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
                    onValueChange = { 
                        Log.d(TAG, "TextField value changed: ${it.text}")
                        textFieldValue = it 
                    },
                    label = if (label.isNotEmpty()) {{ Text(label) }} else null,
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = textColor,
                        unfocusedTextColor = textColor,
                        focusedBorderColor = confirmColor,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                        cursorColor = confirmColor,
                        focusedLabelColor = confirmColor,
                        unfocusedLabelColor = Color.White.copy(alpha = 0.5f),
                        selectionColors = TextSelectionColors(
                            handleColor = confirmColor,
                            backgroundColor = confirmColor.copy(alpha = 0.3f)
                        )
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { focusState ->
                            Log.d(TAG, "TextField focus changed: isFocused=${focusState.isFocused}")
                        }
                )
                
                Spacer(Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(dismissText, color = Color.White.copy(alpha = 0.6f))
                    }
                    TextButton(
                        onClick = { 
                            if (textFieldValue.text.isNotBlank()) {
                                onConfirm(textFieldValue.text) 
                            }
                        },
                        enabled = textFieldValue.text.isNotBlank()
                    ) {
                        Text(confirmText, color = if (textFieldValue.text.isNotBlank()) confirmColor else confirmColor.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}
