package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.KeyboardType
import hieu9779.automate.feature.overlay.builder.components.GlassTextField

/**
 * Editor for Wait action - allows setting duration.
 */
@Composable
fun WaitActionEditor(
    duration: String,
    onDurationChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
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
