package hieu9779.automate.feature.overlay.builder.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp

/**
 * Glass-styled text field for builder overlay.
 * Features animated border on focus and glass-like transparency.
 *
 * @deprecated Use [hieu9779.automate.core.ui.components.inputs.GlassTextField] from core-ui instead.
 * The core-ui version supports leading/trailing icons, error states, character counter,
 * and uses AutoMateTheme design tokens.
 */
@Deprecated(
    message = "Use GlassTextField from core-ui instead",
    replaceWith = ReplaceWith(
        "hieu9779.automate.core.ui.components.inputs.GlassTextField(value = value, onValueChange = onValueChange, modifier = modifier, label = label, placeholder = placeholder, enabled = enabled, singleLine = singleLine, keyboardOptions = keyboardOptions)"
    )
)
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    placeholder: String? = null,
    onFocusChanged: (Boolean) -> Unit = {}
) {
    var isFocused by remember { mutableStateOf(false) }
    
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) 
            MaterialTheme.colorScheme.primary 
        else 
            MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
        label = "borderColor"
    )
    
    val backgroundColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { 
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall
            ) 
        },
        placeholder = if (placeholder != null) {
            { Text(text = placeholder, style = MaterialTheme.typography.bodyMedium) }
        } else null,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { 
                isFocused = it.isFocused
                onFocusChanged(it.isFocused)
            },
        enabled = enabled,
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = backgroundColor,
            unfocusedContainerColor = backgroundColor,
            disabledContainerColor = backgroundColor.copy(alpha = 0.3f),
            focusedBorderColor = borderColor,
            unfocusedBorderColor = borderColor
        ),
        shape = RoundedCornerShape(12.dp)
    )
}
