package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.overlay.builder.components.GradientActionButton
import hieu9779.automate.feature.overlay.builder.components.SearchRegionPicker
import hieu9779.automate.feature.overlay.builder.components.VariableDropdown
import java.io.File

/**
 * Editor for FindTemplate action.
 * Shows template preview, variable selector (COORDINATE type only), and search region options.
 */
@Composable
fun FindTemplateEditor(
    templateId: String,
    variableName: String,
    templates: List<Template>,
    variables: List<MacroVariable>,
    searchRegion: Region?,
    defaultPadding: Int,
    onVariableNameChange: (String) -> Unit,
    onSearchRegionChange: (Region?) -> Unit,
    onChangeTemplate: () -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onSyncToCondition: (() -> Unit)? = null
) {
    val currentTemplate = templates.find { it.id == templateId }
    
    // Filter to only COORDINATE type variables
    val coordinateVariables = variables.filter { it.type == VariableType.COORDINATE }
    
    // Gradient colors for template type
    val gradientColors = listOf(Color(0xFF8B5CF6), Color(0xFF6366F1))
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
                    // Template thumbnail with gradient border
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
                        
                        // Size and confidence info
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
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
                // No template selected - show error state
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
                            text = "Select a template to find",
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
        
        // Variable selector (COORDINATE type only)
        Text(
            text = "Store Result In",
            style = MaterialTheme.typography.labelMedium,
            color = subtitleColor,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        
        if (coordinateVariables.isEmpty()) {
            // No coordinate variables - show warning
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = Color(0xFFF59E0B).copy(alpha = 0.1f)
            ) {
                Text(
                    text = "⚠️ No COORDINATE variables defined. Create one in Variables tab first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFF59E0B),
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            VariableDropdown(
                selectedValue = variableName,
                variables = coordinateVariables,
                label = "Target Variable",
                onValueChange = onVariableNameChange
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
        
        // Sync to condition button (only show if callback provided and region is set)
        if (onSyncToCondition != null && searchRegion != null) {
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onSyncToCondition,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF8B5CF6)
                )
            ) {
                Text("Sync Region to Condition", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
