package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.PressKey
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.PickTarget
import hieu9779.automate.feature.overlay.builder.components.GlassTextField
import hieu9779.automate.feature.overlay.builder.components.SearchRegionPicker
import hieu9779.automate.feature.overlay.builder.components.VariableDropdown

/**
 * Editors for the second-wave action pack: LongPress, DoubleTap, TypeText,
 * PressKey, LaunchApp, FindColor, Label, GoTo. Deliberately simple — they
 * follow the Wait/Tap editor patterns (GlassTextField + VariableDropdown)
 * instead of bespoke UIs.
 */

@Composable
fun PressCoordinateFields(
    x: String,
    y: String,
    coordinateVariable: String?,
    variables: List<MacroVariable>,
    onXChange: (String) -> Unit,
    onYChange: (String) -> Unit,
    onCoordinateVariableChange: (String?) -> Unit,
    onPickLocation: (PickTarget) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val coordinateVariables = variables.filter { it.type == VariableType.COORDINATE }
    if (coordinateVariables.isNotEmpty()) {
        VariableDropdown(
            selectedValue = coordinateVariable ?: "",
            variables = coordinateVariables,
            label = "Coordinate Variable (optional)",
            emptyMessage = "No COORDINATE variables",
            onValueChange = { onCoordinateVariableChange(it) }
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
    Row(modifier = Modifier.fillMaxWidth()) {
        GlassTextField(
            value = x,
            onValueChange = { if (it.all { c -> c.isDigit() || c == '-' }) onXChange(it) },
            label = "X",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
        Spacer(modifier = Modifier.width(8.dp))
        GlassTextField(
            value = y,
            onValueChange = { if (it.all { c -> c.isDigit() || c == '-' }) onYChange(it) },
            label = "Y",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = "Tip: choose a Coordinate Variable to press where Find Template / Find Color found a match; otherwise the fixed X/Y are used (same semantics as Tap Coordinate). Picking a point on screen is available from the Tap Coordinate editor.",
        color = Color.White.copy(alpha = 0.5f)
    )
    // Note: onPickLocation is accepted for signature parity with
    // TapCoordinateEditor; the coordinate-variable flow above is the
    // primary way these two actions target found points.
    @Suppress("UNUSED_EXPRESSION")
    onPickLocation
}

@Composable
fun LongPressEditor(
    x: String,
    y: String,
    durationMs: String,
    coordinateVariable: String?,
    variables: List<MacroVariable>,
    onXChange: (String) -> Unit,
    onYChange: (String) -> Unit,
    onDurationChange: (String) -> Unit,
    onCoordinateVariableChange: (String?) -> Unit,
    onPickLocation: (PickTarget) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    Column {
        PressCoordinateFields(x, y, coordinateVariable, variables, onXChange, onYChange, onCoordinateVariableChange, onPickLocation, onFocusChange)
        Spacer(modifier = Modifier.height(8.dp))
        GlassTextField(
            value = durationMs,
            onValueChange = { if (it.all { c -> c.isDigit() }) onDurationChange(it) },
            label = "Hold Duration (ms)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
    }
}

@Composable
fun DoubleTapEditor(
    x: String,
    y: String,
    intervalMs: String,
    coordinateVariable: String?,
    variables: List<MacroVariable>,
    onXChange: (String) -> Unit,
    onYChange: (String) -> Unit,
    onIntervalChange: (String) -> Unit,
    onCoordinateVariableChange: (String?) -> Unit,
    onPickLocation: (PickTarget) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    Column {
        PressCoordinateFields(x, y, coordinateVariable, variables, onXChange, onYChange, onCoordinateVariableChange, onPickLocation, onFocusChange)
        Spacer(modifier = Modifier.height(8.dp))
        GlassTextField(
            value = intervalMs,
            onValueChange = { if (it.all { c -> c.isDigit() }) onIntervalChange(it) },
            label = "Interval Between Taps (ms)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
    }
}

@Composable
fun TypeTextEditor(
    text: String,
    onTextChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    GlassTextField(
        value = text,
        onValueChange = onTextChange,
        label = "Text to type (\${variable} supported)",
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { onFocusChange(it.isFocused) }
    )
}

@Composable
fun PressKeyEditor(
    key: PressKey,
    onKeyChange: (PressKey) -> Unit
) {
    Column {
        Text(text = "Key", color = Color.White.copy(alpha = 0.7f))
        Spacer(modifier = Modifier.height(8.dp))
        PressKey.values().forEach { candidate ->
            FilterChip(
                selected = key == candidate,
                onClick = { onKeyChange(candidate) },
                label = { Text(candidate.name) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color(0xFF6366F1).copy(alpha = 0.25f),
                    selectedLabelColor = Color(0xFF6366F1)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
fun LaunchAppEditor(
    packageName: String,
    waitTimeoutMs: String,
    onPackageNameChange: (String) -> Unit,
    onWaitTimeoutChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    Column {
        GlassTextField(
            value = packageName,
            onValueChange = onPackageNameChange,
            label = "Package Name (\${variable} supported)",
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
        Spacer(modifier = Modifier.height(8.dp))
        GlassTextField(
            value = waitTimeoutMs,
            onValueChange = { if (it.all { c -> c.isDigit() }) onWaitTimeoutChange(it) },
            label = "Wait For Foreground Timeout (ms, 0 = don't wait)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
    }
}

@Composable
fun FindColorEditor(
    colorHex: String,
    tolerance: String,
    variableName: String,
    variables: List<MacroVariable>,
    searchRegion: Region?,
    onColorHexChange: (String) -> Unit,
    onToleranceChange: (String) -> Unit,
    onVariableNameChange: (String) -> Unit,
    onSearchRegionChange: (Region?) -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    val coordinateVariables = variables.filter { it.type == VariableType.COORDINATE }
    Column {
        GlassTextField(
            value = colorHex,
            onValueChange = onColorHexChange,
            label = "Color (#RRGGBB)",
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
        Spacer(modifier = Modifier.height(8.dp))
        GlassTextField(
            value = tolerance,
            onValueChange = { if (it.all { c -> c.isDigit() }) onToleranceChange(it) },
            label = "Tolerance per channel (0-255)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (coordinateVariables.isNotEmpty()) {
            VariableDropdown(
                selectedValue = variableName,
                variables = coordinateVariables,
                label = "Store Coordinate In",
                onValueChange = onVariableNameChange
            )
        } else {
            GlassTextField(
                value = variableName,
                onValueChange = onVariableNameChange,
                label = "Store Coordinate In (COORDINATE variable)",
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        SearchRegionPicker(
            currentRegion = searchRegion,
            onRegionChange = onSearchRegionChange,
            onPickRegion = onPickRegion
        )
    }
}

@Composable
fun LabelEditor(
    name: String,
    label: String,
    onNameChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    GlassTextField(
        value = name,
        onValueChange = onNameChange,
        label = label,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { onFocusChange(it.isFocused) }
    )
}
