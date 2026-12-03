package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hieu9779.automate.core.domain.model.HttpBodyType
import hieu9779.automate.core.domain.model.HttpHeader
import hieu9779.automate.core.domain.model.HttpMethod
import hieu9779.automate.core.domain.model.HttpResponseParseRule
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.ResponseSource
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GlassTextField
import hieu9779.automate.feature.overlay.builder.theme.BuilderColors

/**
 * Editor for [hieu9779.automate.core.domain.model.MacroAction.HttpRequest].
 *
 * Style mirrors other action editors (Tap, Wait, FindTextToCoord):
 *  - `GlassTextField` from feature-overlay components for plain inputs.
 *  - Purple `${x}` chip next to text fields that accept variable interpolation —
 *    the chip opens a dropdown of all variables and inserts `${name}` AT THE CURSOR.
 *  - `BuilderColors` palette; HTTP accent = orange (network semantic).
 *  - Sub-sections grouped by uppercase header + thin divider (parent already wraps in SectionCard).
 *
 * All inputs forward [onFocusChange] so the overlay window can drop FLAG_NOT_FOCUSABLE
 * and bring up the system keyboard.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("DEPRECATION") // GlassTextField is the convention used by sibling action editors.
fun HttpRequestActionEditor(
    state: ActionEditorState,
    variables: List<MacroVariable>,
    onFocusChange: (Boolean) -> Unit
) {
    val httpAccent = Color(0xFFF97316) // Orange — HTTP / network operation

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ─────────────────────────── 1. URL + METHOD ───────────────────────────
        SubSectionHeader("REQUEST", accent = httpAccent)
        HttpMethodSelector(
            method = state.httpMethod,
            onMethodChange = { state.httpMethod = it },
            accent = httpAccent,
            modifier = Modifier.fillMaxWidth()
        )
        VarInsertableField(
            value = state.httpUrl,
            onValueChange = { state.httpUrl = it },
            label = "URL",
            placeholder = "https://api.example.com/path",
            variables = variables,
            onFocusChange = onFocusChange,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (state.httpUrl.startsWith("http://", ignoreCase = true)) {
            WarningBanner("Cleartext HTTP — consider HTTPS")
        }

        Divider()

        // ─────────────────────────── 2. HEADERS ───────────────────────────
        SubSectionHeader(
            title = "HEADERS",
            accent = httpAccent,
            count = state.httpHeaders.size,
            trailing = {
                AddInlineButton(label = "Add header", accent = httpAccent) {
                    state.httpHeaders.add(HttpHeader(key = "", value = ""))
                }
            }
        )
        if (state.httpHeaders.isEmpty()) {
            HintText("No headers. Common: Authorization, Content-Type, Accept.")
        } else {
            state.httpHeaders.forEachIndexed { index, header ->
                HeaderRow(
                    header = header,
                    variables = variables,
                    onFocusChange = onFocusChange,
                    onChange = { updated -> state.httpHeaders[index] = updated },
                    onRemove = { state.httpHeaders.removeAt(index) }
                )
            }
        }

        Divider()

        // ─────────────────────────── 3. BODY ───────────────────────────
        SubSectionHeader("BODY", accent = httpAccent)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            HttpBodyType.entries.forEach { type ->
                FilterChip(
                    selected = state.httpBodyType == type,
                    onClick = { state.httpBodyType = type },
                    label = { Text(type.label()) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = httpAccent.copy(alpha = 0.20f),
                        selectedLabelColor = httpAccent
                    )
                )
            }
        }
        if (state.httpBodyType != HttpBodyType.NONE) {
            VarInsertableField(
                value = state.httpBody,
                onValueChange = { state.httpBody = it },
                label = state.httpBodyType.bodyLabel(),
                placeholder = state.httpBodyType.placeholder(),
                variables = variables,
                onFocusChange = onFocusChange,
                singleLine = false,
                minHeightDp = 140,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Divider()

        // ─────────────────────────── 4. OPTIONS ───────────────────────────
        SubSectionHeader("OPTIONS", accent = httpAccent)
        GlassTextField(
            value = state.httpTimeoutMs,
            onValueChange = { v -> if (v.all { it.isDigit() }) state.httpTimeoutMs = v },
            label = "Timeout (ms)",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
        SwitchRow(
            label = "Await response",
            description = "If off, fire-and-forget (variables not updated).",
            checked = state.httpAwaitResponse,
            accent = httpAccent,
            onChange = { state.httpAwaitResponse = it }
        )
        SwitchRow(
            label = "Idempotent",
            description = "Hint: safe to retry (GET / HEAD usually true).",
            checked = state.httpIdempotent,
            accent = httpAccent,
            onChange = { state.httpIdempotent = it }
        )

        Divider()

        // ─────────────────────────── 5. RESPONSE HANDLING ───────────────────────────
        SubSectionHeader("RESPONSE — SUCCESS FLAG", accent = httpAccent)
        TargetVariableDropdown(
            selected = state.httpSuccessFlagVariable.ifEmpty { null },
            onSelect = { state.httpSuccessFlagVariable = it ?: "" },
            variables = variables.filter { it.type == VariableType.BOOLEAN },
            placeholder = "(none) — only \${__lastHttpOk} is set",
            allowClear = true,
            accent = httpAccent
        )

        SubSectionHeader(
            title = "RESPONSE — PARSE RULES",
            accent = httpAccent,
            count = state.httpParseRules.size,
            trailing = {
                AddInlineButton(label = "Add rule", accent = httpAccent) {
                    state.httpParseRules.add(HttpResponseParseRule())
                }
            }
        )
        if (state.httpParseRules.isEmpty()) {
            HintText("Add rules to extract values from the response into variables.")
        } else {
            state.httpParseRules.forEachIndexed { index, rule ->
                ParseRuleCard(
                    rule = rule,
                    variables = variables,
                    accent = httpAccent,
                    onFocusChange = onFocusChange,
                    onChange = { updated -> state.httpParseRules[index] = updated },
                    onRemove = { state.httpParseRules.removeAt(index) }
                )
            }
        }

        SystemVarsHint()
    }
}

// ═════════════════════════════════════════════════════════════════════════════
// Sub-section primitives
// ═════════════════════════════════════════════════════════════════════════════

@Composable
private fun SubSectionHeader(
    title: String,
    accent: Color,
    count: Int? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(14.dp)
                .background(accent, RoundedCornerShape(2.dp))
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            color = BuilderColors.textSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            modifier = Modifier.weight(1f)
        )
        if (count != null && count > 0) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = accent.copy(alpha = 0.18f)
            ) {
                Text(
                    text = "$count",
                    color = accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        trailing?.invoke()
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = BuilderColors.divider,
        modifier = Modifier.padding(vertical = 2.dp)
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        color = BuilderColors.textTertiary,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(start = 11.dp)
    )
}

@Composable
private fun WarningBanner(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = BuilderColors.warningDim,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = BuilderColors.warning,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(text, color = BuilderColors.warning, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SystemVarsHint() {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = BuilderColors.accentDim,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
    ) {
        Text(
            text = "Auto-set after request: \${__lastHttpOk}, \${__lastHttpStatus}, \${__lastHttpError}",
            color = BuilderColors.accentLight,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun AddInlineButton(label: String, accent: Color, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(Icons.Default.Add, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = accent, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun SwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    accent: Color,
    onChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = BuilderColors.surface.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, color = BuilderColors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                Text(description, color = BuilderColors.textTertiary, style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = accent,
                    uncheckedThumbColor = BuilderColors.textTertiary,
                    uncheckedTrackColor = BuilderColors.surfaceHigh
                )
            )
        }
    }
}

// ═════════════════════════════════════════════════════════════════════════════
// HTTP Method selector — mini dropdown styled like a chip
// ═════════════════════════════════════════════════════════════════════════════

@Composable
private fun HttpMethodSelector(
    method: HttpMethod,
    onMethodChange: (HttpMethod) -> Unit,
    accent: Color,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(12.dp),
            color = accent.copy(alpha = 0.15f),
            border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    method.name,
                    color = accent,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Default.ExpandMore, contentDescription = null, tint = accent)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            HttpMethod.entries.forEach { m ->
                DropdownMenuItem(
                    text = { Text(m.name, fontWeight = if (m == method) FontWeight.Bold else FontWeight.Normal) },
                    onClick = {
                        onMethodChange(m)
                        expanded = false
                    }
                )
            }
        }
    }
}

// ═════════════════════════════════════════════════════════════════════════════
// Header row
// ═════════════════════════════════════════════════════════════════════════════

@Composable
@Suppress("DEPRECATION")
private fun HeaderRow(
    header: HttpHeader,
    variables: List<MacroVariable>,
    onFocusChange: (Boolean) -> Unit,
    onChange: (HttpHeader) -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = BuilderColors.surface.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header bar: title + actions
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Header",
                    color = BuilderColors.textTertiary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { onChange(header.copy(isSensitive = !header.isSensitive)) },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = if (header.isSensitive) "Sensitive (redacted in logs)" else "Mark sensitive",
                        tint = if (header.isSensitive) BuilderColors.warning else BuilderColors.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Remove",
                        tint = BuilderColors.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            GlassTextField(
                value = header.key,
                onValueChange = { onChange(header.copy(key = it)) },
                label = "Name",
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocusChange(it.isFocused) }
            )
            VarInsertableField(
                value = header.value,
                onValueChange = { onChange(header.copy(value = it)) },
                label = "Value",
                variables = variables,
                onFocusChange = onFocusChange,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

// ═════════════════════════════════════════════════════════════════════════════
// Parse rule card
// ═════════════════════════════════════════════════════════════════════════════

@Composable
@Suppress("DEPRECATION")
private fun ParseRuleCard(
    rule: HttpResponseParseRule,
    variables: List<MacroVariable>,
    accent: Color,
    onFocusChange: (Boolean) -> Unit,
    onChange: (HttpResponseParseRule) -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = BuilderColors.surface.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Title bar: "Parse rule" + delete
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Parse rule",
                    color = BuilderColors.textTertiary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Remove rule",
                        tint = BuilderColors.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            ResponseSourceSelector(
                source = rule.source,
                onChange = { onChange(rule.copy(source = it)) },
                accent = accent,
                modifier = Modifier.fillMaxWidth()
            )
            val hasExpression = rule.source == ResponseSource.BODY_JSON ||
                rule.source == ResponseSource.HEADER
            if (hasExpression) {
                VarInsertableField(
                    value = rule.expression,
                    onValueChange = { onChange(rule.copy(expression = it)) },
                    label = rule.source.expressionLabel(),
                    variables = variables,
                    onFocusChange = onFocusChange,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            TargetVariableDropdown(
                selected = rule.targetVariable.ifEmpty { null },
                onSelect = { onChange(rule.copy(targetVariable = it ?: "")) },
                variables = variables.filter {
                    it.type == VariableType.STRING ||
                        it.type == VariableType.NUMBER ||
                        it.type == VariableType.BOOLEAN ||
                        it.type == VariableType.DROPDOWN ||
                        it.type == VariableType.OBJECT
                },
                placeholder = "Target variable",
                allowClear = false,
                accent = accent,
                modifier = Modifier.fillMaxWidth()
            )
            VarInsertableField(
                value = rule.defaultValue,
                onValueChange = { onChange(rule.copy(defaultValue = it)) },
                label = "Default value",
                variables = variables,
                onFocusChange = onFocusChange,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

// ═════════════════════════════════════════════════════════════════════════════
// ResponseSource selector — mini dropdown
// ═════════════════════════════════════════════════════════════════════════════

@Composable
private fun ResponseSourceSelector(
    source: ResponseSource,
    onChange: (ResponseSource) -> Unit,
    accent: Color,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(10.dp),
            color = BuilderColors.surfaceHigh,
            border = androidx.compose.foundation.BorderStroke(1.dp, BuilderColors.border),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    source.label(),
                    color = BuilderColors.textPrimary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Default.ExpandMore, contentDescription = null, tint = accent)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ResponseSource.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.label(), fontWeight = if (s == source) FontWeight.Bold else FontWeight.Normal) },
                    onClick = {
                        onChange(s)
                        expanded = false
                    }
                )
            }
        }
    }
}

// ═════════════════════════════════════════════════════════════════════════════
// Target Variable dropdown — used for both success-flag and parse-rule target
// (uses the same visual language as the inline VarInsertableField's `${x}` chip
//  but with the variable name shown directly)
// ═════════════════════════════════════════════════════════════════════════════

@Composable
private fun TargetVariableDropdown(
    selected: String?,
    onSelect: (String?) -> Unit,
    variables: List<MacroVariable>,
    placeholder: String,
    allowClear: Boolean,
    accent: Color,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(10.dp),
            color = BuilderColors.surfaceHigh,
            border = androidx.compose.foundation.BorderStroke(
                width = 1.dp,
                color = if (selected != null) accent.copy(alpha = 0.5f) else BuilderColors.border
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selected ?: placeholder,
                    color = if (selected != null) BuilderColors.textPrimary else BuilderColors.textTertiary,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (selected != null) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Default.ExpandMore, contentDescription = null, tint = accent)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (allowClear) {
                DropdownMenuItem(
                    text = { Text("(none)", color = BuilderColors.textTertiary) },
                    onClick = {
                        onSelect(null)
                        expanded = false
                    }
                )
            }
            if (variables.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("No matching variables", color = BuilderColors.textTertiary) },
                    onClick = { expanded = false },
                    enabled = false
                )
            } else {
                variables.forEach { v ->
                    DropdownMenuItem(
                        text = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VariableTypeBadge(v.type)
                                Text(v.name, fontWeight = FontWeight.Medium)
                            }
                        },
                        onClick = {
                            onSelect(v.name)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun VariableTypeBadge(type: VariableType) {
    val (color, label) = when (type) {
        VariableType.STRING -> BuilderColors.VarType.string to "STR"
        VariableType.NUMBER -> BuilderColors.VarType.number to "NUM"
        VariableType.BOOLEAN -> BuilderColors.VarType.boolean to "BOOL"
        VariableType.DROPDOWN -> BuilderColors.VarType.dropdown to "OPT"
        VariableType.COORDINATE -> BuilderColors.VarType.coordinate to "XY"
        VariableType.TABLE -> BuilderColors.VarType.table to "TBL"
        VariableType.OBJECT -> BuilderColors.VarType.obj to "OBJ"
    }
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = color.copy(alpha = 0.18f)
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
    }
}

// ═════════════════════════════════════════════════════════════════════════════
// VarInsertableField — text field + purple `${x}` chip that opens variable picker.
// Inserts `${name}` AT THE CURSOR POSITION (preserves UX upgrade).
// Visual styling matches the deprecated `GlassTextField` to stay consistent
// with sibling editors.
// ═════════════════════════════════════════════════════════════════════════════

@Composable
private fun VarInsertableField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    variables: List<MacroVariable>,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    minHeightDp: Int? = null,
    enabled: Boolean = true
) {
    val varAccent = BuilderColors.accentLight // purple — matches FindTextToCoord

    // TextFieldValue for cursor-aware insertion. Stay in sync with external String.
    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (tfv.text != value) {
        tfv = TextFieldValue(value, TextRange(value.length))
    }

    var pickerExpanded by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = if (isFocused) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
        label = "varField_border"
    )
    val backgroundColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)

    // Variable picker is rendered as the OutlinedTextField's trailingIcon so it
    // perfectly aligns with the input's text baseline (Material 3 contract).
    Box(modifier = modifier) {
        OutlinedTextField(
            value = tfv,
            onValueChange = {
                tfv = it
                if (it.text != value) onValueChange(it.text)
            },
            label = { Text(label, style = MaterialTheme.typography.bodySmall) },
            placeholder = placeholder?.let {
                { Text(it, style = MaterialTheme.typography.bodySmall, color = BuilderColors.textTertiary) }
            },
            singleLine = singleLine,
            enabled = enabled,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = backgroundColor,
                unfocusedContainerColor = backgroundColor,
                disabledContainerColor = backgroundColor.copy(alpha = 0.3f),
                focusedBorderColor = borderColor,
                unfocusedBorderColor = borderColor
            ),
            trailingIcon = {
                Box {
                    Surface(
                        onClick = { if (enabled) pickerExpanded = true },
                        enabled = enabled,
                        shape = RoundedCornerShape(8.dp),
                        color = if (enabled) varAccent.copy(alpha = 0.18f) else varAccent.copy(alpha = 0.05f),
                        border = androidx.compose.foundation.BorderStroke(
                            width = 1.dp,
                            color = varAccent.copy(alpha = if (enabled) 0.5f else 0.2f)
                        ),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(
                            text = "\${x}",
                            color = if (enabled) varAccent else varAccent.copy(alpha = 0.4f),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = pickerExpanded,
                        onDismissRequest = { pickerExpanded = false }
                    ) {
                        if (variables.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text("No variables defined", color = BuilderColors.textTertiary) },
                                onClick = { pickerExpanded = false },
                                enabled = false
                            )
                        } else {
                            variables.forEach { v ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            VariableTypeBadge(v.type)
                                            Text("\${${v.name}}", fontWeight = FontWeight.Medium)
                                        }
                                    },
                                    onClick = {
                                        val insert = "\${${v.name}}"
                                        val sel = tfv.selection
                                        val start = sel.start.coerceIn(0, tfv.text.length)
                                        val end = sel.end.coerceIn(0, tfv.text.length)
                                        val newText = tfv.text.substring(0, start) + insert + tfv.text.substring(end)
                                        val newCursor = start + insert.length
                                        tfv = TextFieldValue(newText, TextRange(newCursor))
                                        onValueChange(newText)
                                        pickerExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .let { m -> if (minHeightDp != null) m.heightIn(min = minHeightDp.dp) else m }
                .onFocusChanged {
                    isFocused = it.isFocused
                    onFocusChange(it.isFocused)
                }
        )
    }
}

// ═════════════════════════════════════════════════════════════════════════════
// Modifier helper: size shortcut for icons.
// ═════════════════════════════════════════════════════════════════════════════
private fun Modifier.size(size: androidx.compose.ui.unit.Dp): Modifier =
    this.then(Modifier.width(size).height(size))

// ═════════════════════════════════════════════════════════════════════════════
// Enum labels
// ═════════════════════════════════════════════════════════════════════════════

private fun HttpBodyType.label(): String = when (this) {
    HttpBodyType.NONE -> "None"
    HttpBodyType.TEXT -> "Text"
    HttpBodyType.JSON -> "JSON"
    HttpBodyType.FORM_URL_ENCODED -> "Form"
}

private fun HttpBodyType.bodyLabel(): String = when (this) {
    HttpBodyType.NONE -> ""
    HttpBodyType.TEXT -> "Text body"
    HttpBodyType.JSON -> "JSON body"
    HttpBodyType.FORM_URL_ENCODED -> "Form fields (key=value per line)"
}

private fun HttpBodyType.placeholder(): String = when (this) {
    HttpBodyType.NONE -> ""
    HttpBodyType.TEXT -> "raw text"
    HttpBodyType.JSON -> """{"key": "value"}"""
    HttpBodyType.FORM_URL_ENCODED -> "name=John\nage=30"
}

private fun ResponseSource.label(): String = when (this) {
    ResponseSource.BODY_RAW -> "Body (raw)"
    ResponseSource.BODY_JSON -> "Body (JSON)"
    ResponseSource.STATUS -> "Status"
    ResponseSource.HEADER -> "Header"
}

private fun ResponseSource.expressionLabel(): String = when (this) {
    ResponseSource.BODY_RAW -> "(no expression)"
    ResponseSource.BODY_JSON -> "JSONPath e.g. \$.data.id"
    ResponseSource.STATUS -> "(no expression)"
    ResponseSource.HEADER -> "Header name"
}
