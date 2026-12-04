package hieu9779.automate.feature.macro.list.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.ui.components.dialogs.LocalInCompositionDialogs
import hieu9779.automate.feature.macro.R

/**
 * Bottom sheet for selecting a group to move a macro to.
 * Shows all available groups with an option for "No Group".
 * 
 * @param groups List of available groups
 * @param currentGroupId Currently selected group ID (null for uncategorized)
 * @param macroName Name of the macro being moved (for display)
 * @param sheetState State of the bottom sheet
 * @param onDismiss Callback when sheet is dismissed
 * @param onGroupSelected Callback when a group is selected (null = uncategorized)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectGroupBottomSheet(
    groups: List<MacroGroup>,
    currentGroupId: String?,
    macroName: String,
    sheetState: SheetState = rememberModalBottomSheetState(),
    onDismiss: () -> Unit,
    onGroupSelected: (groupId: String?) -> Unit
) {
    // ModalBottomSheet is a platform Dialog under the hood: inside a
    // WindowContext host (the Studio embedded in a VD window) it hits
    // the same "Window type mismatch" FATAL as AlertDialog. There it
    // renders as an in-composition bottom sheet instead — same content.
    if (LocalInCompositionDialogs.current) {
        androidx.activity.compose.BackHandler { onDismiss() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(
                    interactionSource = androidx.compose.runtime.remember {
                        androidx.compose.foundation.interaction.MutableInteractionSource()
                    },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(
                    topStart = 28.dp, topEnd = 28.dp
                ),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = androidx.compose.runtime.remember {
                            androidx.compose.foundation.interaction.MutableInteractionSource()
                        },
                        indication = null,
                        onClick = {} // Consume clicks on the sheet surface
                    )
            ) {
                SelectGroupSheetContent(groups, currentGroupId, macroName, onGroupSelected)
            }
        }
        return
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        SelectGroupSheetContent(groups, currentGroupId, macroName, onGroupSelected)
    }
}

@Composable
private fun SelectGroupSheetContent(
    groups: List<MacroGroup>,
    currentGroupId: String?,
    macroName: String,
    onGroupSelected: (groupId: String?) -> Unit
) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 32.dp)
        ) {
            // Header
            Text(
                text = stringResource(R.string.move_macro_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            
            Spacer(modifier = Modifier.height(4.dp))
            
            Text(
                text = stringResource(R.string.move_macro_subtitle, macroName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            
            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider()
            
            LazyColumn(
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                // "No Group" option (uncategorized)
                item {
                    GroupOptionItem(
                        name = stringResource(R.string.group_uncategorized),
                        icon = null,
                        color = null,
                        isSelected = currentGroupId == null,
                        onClick = { onGroupSelected(null) }
                    )
                }
                
                if (groups.isNotEmpty()) {
                    item {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }
                
                // Group options - filter out imported groups (read-only)
                items(
                    items = groups.filter { !it.isImported },
                    key = { it.id }
                ) { group ->
                    GroupOptionItem(
                        name = group.name,
                        icon = group.icon,
                        color = GroupColors.toComposeColor(group.color),
                        isSelected = currentGroupId == group.id,
                        onClick = { onGroupSelected(group.id) }
                    )
                }
            }
        }
}

@Composable
private fun GroupOptionItem(
    name: String,
    icon: String?,
    color: Color?,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Group icon
        if (icon != null && color != null) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(color),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = GroupIcons.getIcon(icon),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        } else {
            // No group icon
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        
        // Group name
        Text(
            text = name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        
        // Selection indicator
        if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = stringResource(R.string.selected),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}
