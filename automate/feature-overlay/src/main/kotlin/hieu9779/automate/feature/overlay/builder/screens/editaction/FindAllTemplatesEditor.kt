package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.MatchSortOrder
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GradientActionButton
import hieu9779.automate.feature.overlay.builder.components.SearchRegionPicker
import hieu9779.automate.feature.overlay.builder.components.VariableDropdown
import java.io.File

/**
 * Editor for FindAllTemplates action.
 * Shows template preview, TABLE variable selector, sort order, maxResults, minDistance,
 * and search region options.
 */
@Composable
fun FindAllTemplatesEditor(
    templateId: String,
    tableVariable: String,
    templates: List<Template>,
    variables: List<MacroVariable>,
    searchRegion: Region?,
    defaultPadding: Int,
    maxResults: String,
    minDistance: String,
    sortOrder: MatchSortOrder,
    onTableVariableChange: (String) -> Unit,
    onMaxResultsChange: (String) -> Unit,
    onMinDistanceChange: (String) -> Unit,
    onSortOrderChange: (MatchSortOrder) -> Unit,
    onSearchRegionChange: (Region?) -> Unit,
    onChangeTemplate: () -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onQuickCreateTable: ((String) -> Unit)? = null,
    onSyncToCondition: (() -> Unit)? = null,
    onFocusChange: (Boolean) -> Unit = {}
) {
    val currentTemplate = templates.find { it.id == templateId }
    
    // Filter to only TABLE type variables
    val tableVariables = variables.filter { it.type == VariableType.TABLE }
    
    // Gradient colors for template type
    val gradientColors = listOf(Color(0xFFEC4899), Color(0xFF8B5CF6))
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    val errorColor = Color(0xFFEF4444)
    
    Column {
        // Template preview card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(colors = gradientColors.map { it.copy(alpha = 0.3f) }),
                    shape = RoundedCornerShape(12.dp)
                ),
            shape = RoundedCornerShape(12.dp),
            color = itemBackground
        ) {
            if (currentTemplate != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                width = 2.dp,
                                brush = Brush.linearGradient(colors = gradientColors),
                                shape = RoundedCornerShape(10.dp)
                            )
                    ) {
                        AsyncImage(
                            model = File(currentTemplate.imagePath),
                            contentDescription = "Template Thumbnail",
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF2A2A45)),
                            contentScale = ContentScale.Crop
                        )
                    }
                    
                    Spacer(modifier = Modifier.width(16.dp))
                    
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentTemplate.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = textColor
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = gradientColors[0].copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = "${currentTemplate.width}x${currentTemplate.height}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = gradientColors[0],
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = gradientColors[1].copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = "${(currentTemplate.threshold * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = gradientColors[1],
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(errorColor.copy(alpha = 0.1f))
                            .border(
                                width = 2.dp,
                                color = errorColor.copy(alpha = 0.3f),
                                shape = RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = null,
                            tint = errorColor.copy(alpha = 0.5f),
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    
                    Spacer(modifier = Modifier.width(16.dp))
                    
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "No Template Selected",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = errorColor
                        )
                        Text(
                            text = "Select a template to find all occurrences",
                            style = MaterialTheme.typography.bodySmall,
                            color = subtitleColor
                        )
                    }
                }
            }
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        
        GradientActionButton(
            text = if (currentTemplate != null) "Change Template" else "Select Template",
            onClick = onChangeTemplate,
            icon = Icons.Default.Image,
            modifier = Modifier.fillMaxWidth()
        )
        
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
        Spacer(modifier = Modifier.height(12.dp))
        
        // TABLE Variable selector
        Text(
            text = "Store Results In (TABLE)",
            style = MaterialTheme.typography.labelMedium,
            color = subtitleColor,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        
        if (tableVariables.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFFF59E0B).copy(alpha = 0.1f)
            ) {
                Text(
                    text = "⚠️ No TABLE variables defined yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFF59E0B),
                    modifier = Modifier.padding(12.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        } else {
            VariableDropdown(
                selectedValue = tableVariable,
                variables = tableVariables,
                label = "Target TABLE Variable",
                onValueChange = onTableVariableChange
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
        
        if (onQuickCreateTable != null) {
            var quickName by remember { mutableStateOf("") }
            var showCreateRow by remember { mutableStateOf(tableVariables.isEmpty()) }
            val isDuplicate = quickName.isNotBlank() && variables.any { it.name == quickName.trim() }
            
            if (!showCreateRow) {
                TextButton(
                    onClick = { showCreateRow = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "+ Quick Create TABLE Variable",
                        color = gradientColors[0],
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = quickName,
                        onValueChange = { quickName = it },
                        label = { Text("Table name", color = subtitleColor) },
                        placeholder = { Text("e.g. results", color = subtitleColor.copy(alpha = 0.5f)) },
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { onFocusChange(it.isFocused) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = textColor,
                            unfocusedTextColor = textColor,
                            focusedBorderColor = if (isDuplicate) errorColor else gradientColors[0],
                            unfocusedBorderColor = if (isDuplicate) errorColor.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.2f),
                            errorBorderColor = errorColor
                        ),
                        isError = isDuplicate,
                        supportingText = if (isDuplicate) {
                            { Text("\"${quickName.trim()}\" already exists", color = errorColor, style = MaterialTheme.typography.labelSmall) }
                        } else null,
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            if (quickName.isNotBlank() && !isDuplicate) {
                                onQuickCreateTable(quickName.trim())
                                quickName = ""
                                showCreateRow = false
                            }
                        },
                        enabled = quickName.isNotBlank() && !isDuplicate,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = gradientColors[0]
                        ),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("+ Create", style = MaterialTheme.typography.labelMedium)
                    }
                }
                
                if (!isDuplicate) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Auto-creates TABLE with columns: x, y, confidence, index",
                        style = MaterialTheme.typography.labelSmall,
                        color = subtitleColor
                    )
                }
            }
        }
        
        // Info about auto-generated columns
        Spacer(modifier = Modifier.height(8.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = Color(0xFF3B82F6).copy(alpha = 0.1f)
        ) {
            Text(
                text = "ℹ️ Table will be filled with columns: x, y, confidence, index\nUse \${$tableVariable.x} and \${$tableVariable.y} in a Table Loop.",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF3B82F6),
                modifier = Modifier.padding(12.dp)
            )
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
        Spacer(modifier = Modifier.height(12.dp))
        
        // Sort Order
        Text(
            text = "Sort Order",
            style = MaterialTheme.typography.labelMedium,
            color = subtitleColor,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        
        val sortOptions = MatchSortOrder.entries
        val sortLabels = mapOf(
            MatchSortOrder.TOP_TO_BOTTOM to "Top → Bottom",
            MatchSortOrder.LEFT_TO_RIGHT to "Left → Right",
            MatchSortOrder.CONFIDENCE_DESC to "Confidence (High → Low)",
            MatchSortOrder.TOP_LEFT_GRID to "Grid (Top-Left → Bottom-Right)"
        )
        
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            sortOptions.forEach { option ->
                val isSelected = sortOrder == option
                Surface(
                    onClick = { onSortOrderChange(option) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) gradientColors[1].copy(alpha = 0.3f) else Color(0xFF2A2A45),
                    border = if (isSelected) null else androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = sortLabels[option] ?: option.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) gradientColors[1] else subtitleColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                        maxLines = 2
                    )
                }
            }
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        
        // Max Results and Min Distance
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = maxResults,
                onValueChange = onMaxResultsChange,
                label = { Text("Max Results", color = subtitleColor) },
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = textColor,
                    unfocusedTextColor = textColor,
                    focusedBorderColor = gradientColors[1],
                    unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                ),
                singleLine = true
            )
            
            OutlinedTextField(
                value = minDistance,
                onValueChange = onMinDistanceChange,
                label = { Text("Min Distance (px)", color = subtitleColor) },
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = textColor,
                    unfocusedTextColor = textColor,
                    focusedBorderColor = gradientColors[1],
                    unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                ),
                singleLine = true
            )
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
        Spacer(modifier = Modifier.height(12.dp))
        
        // Search Region picker
        SearchRegionPicker(
            currentRegion = searchRegion,
            template = currentTemplate,
            showTemplateAreaOption = currentTemplate?.roiX != null,
            defaultPadding = defaultPadding,
            onRegionChange = onSearchRegionChange,
            onPickRegion = onPickRegion
        )
        
        // Sync to condition button
        if (onSyncToCondition != null && searchRegion != null) {
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onSyncToCondition,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFEC4899)
                )
            ) {
                Text("Sync Region to Condition", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
