package hieu9779.automate.feature.overlay.builder.screens.tabs

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.LoopConfiguration
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.feature.overlay.builder.BuilderUiState
import hieu9779.automate.feature.overlay.builder.components.SectionCard
import hieu9779.automate.feature.overlay.builder.screens.BuilderHeaderRow
import hieu9779.automate.feature.overlay.builder.screens.BuilderConfigRow
import hieu9779.automate.feature.overlay.builder.theme.BuilderColors

/**
 * Config Tab — macro settings, loop config, save controls.
 *
 * Sections:
 * - Macro Identity (name + group)
 * - Loop Configuration
 * - Save / Undo / Redo
 */
@Composable
fun ConfigTabContent(
    uiState: BuilderUiState,
    groups: List<MacroGroup>,
    onNameChange: (String) -> Unit,
    onGroupChange: (String?) -> Unit,
    onLoopConfigChange: (LoopConfiguration) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onSaveClick: () -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Section 1: Macro Identity
        SectionCard(title = "📝 MACRO") {
            BuilderHeaderRow(
                macroName = uiState.macroName,
                groupId = uiState.groupId,
                groups = groups,
                isReadOnly = uiState.isReadOnly,
                onNameChange = onNameChange,
                onGroupChange = onGroupChange,
                onFocusChange = onFocusChange
            )
        }

        // Section 2: Loop Configuration
        SectionCard(title = "🔄 LOOP CONFIG") {
            BuilderConfigRow(
                loopConfig = uiState.loopConfig,
                onLoopConfigChange = onLoopConfigChange,
                onFocusChange = onFocusChange,
                onVariablesClick = {} // Variables are now their own tab
            )
        }

        // Section 3: Save & Undo/Redo
        if (!uiState.isReadOnly) {
            SectionCard(title = "💾 SAVE") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Save button — prominent
                    Button(
                        onClick = onSaveClick,
                        enabled = uiState.macroName.isNotBlank() && uiState.actions.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BuilderColors.accent,
                            contentColor = BuilderColors.textPrimary,
                            disabledContainerColor = BuilderColors.accent.copy(alpha = 0.3f),
                            disabledContentColor = BuilderColors.textDisabled
                        )
                    ) {
                        Icon(
                            Icons.Default.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Save Macro",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    // Undo
                    IconButton(
                        onClick = onUndo,
                        enabled = canUndo,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Undo",
                            modifier = Modifier.size(20.dp),
                            tint = if (canUndo) BuilderColors.accent else BuilderColors.textDisabled
                        )
                    }

                    // Redo
                    IconButton(
                        onClick = onRedo,
                        enabled = canRedo,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Redo,
                            contentDescription = "Redo",
                            modifier = Modifier.size(20.dp),
                            tint = if (canRedo) BuilderColors.accent else BuilderColors.textDisabled
                        )
                    }
                }
            }
        }

        // Info section
        SectionCard(title = "ℹ️ INFO", initiallyExpanded = false) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                InfoRow("Actions", "${uiState.actions.size}")
                InfoRow("Variables", "${uiState.variables.size}")
                InfoRow("Created", uiState.createdAt?.let { 
                    java.text.SimpleDateFormat("MMM dd, yyyy", java.util.Locale.getDefault()).format(it)
                } ?: "New")
            }
        }

        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = BuilderColors.textSecondary,
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            text = value,
            color = BuilderColors.textPrimary,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
    }
}
