package hieu9779.automate.feature.overlay.builder.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.LoopConfiguration
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.feature.overlay.R

// ============================================================================
// BUILDER HEADER SECTION
// Extracted from MainBuilderContent to reduce recomposition scope.
// Contains: ReadOnlyBanner, HeaderRow (name + group), ConfigRow (loop + vars)
// ============================================================================

/**
 * Read-only banner shown for imported groups.
 */
@Composable
internal fun ReadOnlyBanner(readOnlyReason: String?) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = readOnlyReason ?: "Read-only",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
    Spacer(modifier = Modifier.height(4.dp))
}

/**
 * Header row: Macro Name + Group selector (compact).
 * Only recomposes when name, groupId, or groups change.
 */
@Composable
internal fun BuilderHeaderRow(
    macroName: String,
    groupId: String?,
    groups: List<MacroGroup>,
    isReadOnly: Boolean,
    onNameChange: (String) -> Unit,
    onGroupChange: (String?) -> Unit,
    onFocusChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompactTextField(
            value = macroName,
            onValueChange = onNameChange,
            placeholder = stringResource(R.string.builder_macro_name),
            modifier = Modifier.weight(1f),
            enabled = !isReadOnly,
            onFocusChanged = onFocusChange
        )

        CompactGroupSelector(
            groups = groups,
            selectedGroupId = groupId,
            onGroupSelected = onGroupChange
        )
    }
}

/**
 * Config row: Loop configuration + Variables button.
 * Only recomposes when loopConfig changes.
 */
@Composable
internal fun BuilderConfigRow(
    loopConfig: LoopConfiguration,
    onLoopConfigChange: (LoopConfiguration) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onVariablesClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val isInfinite = LoopConfiguration.isInfinite(loopConfig.loopCount)

        // Loop Config (compact)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                .clickable {
                    onLoopConfigChange(
                        loopConfig.copy(
                            loopCount = if (isInfinite) 1 else LoopConfiguration.INFINITE_LOOP_COUNT
                        )
                    )
                }
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Checkbox(
                checked = isInfinite,
                onCheckedChange = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("∞", style = MaterialTheme.typography.labelMedium)
        }

        if (!isInfinite) {
            OutlinedTextField(
                value = loopConfig.loopCount.toString(),
                onValueChange = {
                    if (it.all { c -> c.isDigit() }) {
                        val count = it.toIntOrNull() ?: 1
                        onLoopConfigChange(loopConfig.copy(loopCount = count))
                    }
                },
                label = { Text("×", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier
                    .width(56.dp)
                    .height(48.dp)
                    .onFocusChanged { onFocusChange(it.isFocused) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        // Compact Variables Button
        Surface(
            onClick = onVariablesClick,
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
            border = ButtonDefaults.outlinedButtonBorder(enabled = true)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.List,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    "Vars",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

// ============================================================================
// PRIVATE HELPER COMPONENTS
// ============================================================================

/**
 * Compact text field for macro name - minimal height.
 */
@Composable
internal fun CompactTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onFocusChanged: (Boolean) -> Unit = {}
) {
    var isFocused by remember { mutableStateOf(false) }
    val borderColor = if (isFocused)
        MaterialTheme.colorScheme.primary
    else
        MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = ButtonDefaults.outlinedButtonBorder(enabled = true)
    ) {
        androidx.compose.foundation.text.BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .onFocusChanged {
                    isFocused = it.isFocused
                    onFocusChanged(it.isFocused)
                },
            decorationBox = { innerTextField ->
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
                innerTextField()
            }
        )
    }
}

/**
 * Compact group selector - shows only color dot and dropdown arrow.
 */
@Composable
internal fun CompactGroupSelector(
    groups: List<MacroGroup>,
    selectedGroupId: String?,
    onGroupSelected: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedGroup = groups.find { it.id == selectedGroupId }

    Box {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            border = ButtonDefaults.outlinedButtonBorder(enabled = true)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Color dot
                if (selectedGroup != null) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color(selectedGroup.color))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Inbox,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                Icon(
                    imageVector = if (expanded) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Dropdown menu
        GroupDropdownMenu(
            expanded = expanded,
            groups = groups,
            onGroupSelected = { groupId ->
                onGroupSelected(groupId)
                expanded = false
            },
            onDismiss = { expanded = false }
        )
    }
}

/**
 * Shared dropdown menu for group selection.
 */
@Composable
internal fun GroupDropdownMenu(
    expanded: Boolean,
    groups: List<MacroGroup>,
    onGroupSelected: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val menuBackground = Color(0xFF1A1A2E)
    val menuBorder = Brush.linearGradient(
        colors = listOf(
            Color(0xFF6366F1).copy(alpha = 0.4f),
            Color(0xFF8B5CF6).copy(alpha = 0.2f),
            Color(0xFF6366F1).copy(alpha = 0.4f)
        )
    )
    val textColor = Color.White.copy(alpha = 0.9f)

    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            surface = menuBackground,
            surfaceContainer = menuBackground
        )
    ) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            modifier = Modifier.border(1.dp, menuBorder, RoundedCornerShape(12.dp))
        ) {
            // Uncategorized option
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.builder_uncategorized),
                        color = textColor,
                        fontWeight = FontWeight.Medium
                    )
                },
                leadingIcon = {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Inbox,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = Color.White.copy(alpha = 0.6f)
                        )
                    }
                },
                onClick = { onGroupSelected(null) },
                modifier = Modifier.padding(horizontal = 4.dp)
            )

            // Group options - filter out imported groups
            groups.filter { !it.isImported }.forEach { group ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = group.name,
                            color = textColor,
                            fontWeight = FontWeight.Medium
                        )
                    },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(group.color))
                        )
                    },
                    onClick = { onGroupSelected(group.id) },
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }
}
