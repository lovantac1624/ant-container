package hieu9779.automate.feature.overlay.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.feature.overlay.R
import kotlinx.coroutines.delay

/**
 * Dialog for entering template name and selecting optional group.
 * 
 * Features:
 * - Pre-filled with auto-generated name
 * - Single-line text field
 * - Optional group selector (horizontal chips)
 * - Save button (enabled when name not blank)
 * - Cancel button
 * 
 * Uses Box+Surface pattern for overlay compatibility (no AlertDialog).
 */
@Composable
fun TemplateNameDialog(
    initialName: String,
    groups: List<MacroGroup>,
    selectedGroupId: String?,
    onNameChange: (String) -> Unit,
    onGroupSelect: (String?) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    
    val dialogBackground = Color(0xFF1A1A2E)
    val textColor = Color.White.copy(alpha = 0.9f)
    val accentColor = Color(0xFF6366F1)
    
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    
    // Request focus and show keyboard when dialog appears
    LaunchedEffect(Unit) {
        delay(100)
        try {
            focusRequester.requestFocus()
        } catch (_: Exception) { }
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
                onClick = onDismiss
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
                // Title
                Text(
                    text = stringResource(R.string.capture_name_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = textColor
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // Description
                Text(
                    text = stringResource(R.string.capture_name_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor.copy(alpha = 0.7f)
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                // Name input field
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        onNameChange(it)
                    },
                    label = { Text(stringResource(R.string.capture_name_label)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = textColor,
                        unfocusedTextColor = textColor,
                        focusedBorderColor = accentColor,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                        cursorColor = accentColor,
                        focusedLabelColor = accentColor,
                        unfocusedLabelColor = Color.White.copy(alpha = 0.5f),
                        selectionColors = TextSelectionColors(
                            handleColor = accentColor,
                            backgroundColor = accentColor.copy(alpha = 0.3f)
                        )
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
                
                // Group selector (if groups available)
                if (groups.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.template_group_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = textColor.copy(alpha = 0.6f)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // "No Group" option
                        item {
                            GroupChip(
                                name = stringResource(R.string.template_no_group),
                                icon = null,
                                color = null,
                                isSelected = selectedGroupId == null,
                                onClick = { onGroupSelect(null) }
                            )
                        }
                        
                        // Group chips
                        items(groups, key = { it.id }) { group ->
                            GroupChip(
                                name = group.name,
                                icon = group.icon,
                                color = group.color,
                                isSelected = selectedGroupId == group.id,
                                onClick = { onGroupSelect(group.id) }
                            )
                        }
                    }
                }
                
                Spacer(modifier = Modifier.height(24.dp))
                
                // Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(
                            stringResource(R.string.capture_cancel),
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onSave,
                        enabled = name.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentColor,
                            disabledContainerColor = accentColor.copy(alpha = 0.3f)
                        )
                    ) {
                        Text(stringResource(R.string.capture_save))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupChip(
    name: String,
    icon: String?,
    color: Long?,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = isSelected,
        onClick = onClick,
        label = {
            Text(
                text = name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            if (color != null) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color(color.toInt()))
                )
            } else {
                Icon(
                    imageVector = Icons.Default.FolderOff,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        },
        trailingIcon = if (isSelected) {
            {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }
        } else null,
        modifier = modifier
    )
}