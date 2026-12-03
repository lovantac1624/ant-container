package hieu9779.automate.feature.overlay.builder.screens.editaction

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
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
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.feature.overlay.builder.components.GradientActionButton
import hieu9779.automate.feature.overlay.builder.components.SearchRegionPicker
import java.io.File

/**
 * Editor for TapOnTemplate action - template preview with search region options.
 */
@Composable
fun TemplateActionEditor(
    templateId: String,
    templates: List<Template>,
    searchRegion: Region?,
    defaultPadding: Int,
    redetect: Boolean,
    onRedetectChange: (Boolean) -> Unit,
    onSearchRegionChange: (Region?) -> Unit,
    onChangeTemplate: () -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onSyncToCondition: (() -> Unit)? = null
) {
    val currentTemplate = templates.find { it.id == templateId }
    
    // Gradient colors for template type
    val gradientColors = listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6))
    val itemBackground = Color(0xFF252540)
    val textColor = Color.White.copy(alpha = 0.9f)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Icon(
                        Icons.Default.Image,
                        contentDescription = null,
                        tint = errorColor,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        "Template not found",
                        color = errorColor
                    )
                }
            }
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        
        GradientActionButton(
            text = "Change Template",
            onClick = onChangeTemplate,
            icon = Icons.Default.Image,
            modifier = Modifier.fillMaxWidth()
        )
        
        // Redetect toggle
        Spacer(modifier = Modifier.height(12.dp))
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
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Re-detect template",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = textColor
                        )
                        Text(
                            text = if (redetect) 
                                "Always re-detect position" 
                            else 
                                "Use cached position from condition",
                            style = MaterialTheme.typography.bodySmall,
                            color = textColor.copy(alpha = 0.6f)
                        )
                    }
                    Switch(
                        checked = redetect,
                        onCheckedChange = onRedetectChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = gradientColors[0],
                            checkedTrackColor = gradientColors[0].copy(alpha = 0.5f),
                            uncheckedThumbColor = Color.Gray,
                            uncheckedTrackColor = Color.Gray.copy(alpha = 0.3f)
                        )
                    )
                }
                
                // Info text
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            color = gradientColors[1].copy(alpha = 0.1f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .padding(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = gradientColors[1],
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "When OFF: Uses coordinates found during condition check. Faster but may be stale if screen changed.\nWhen ON: Always re-detects template. Slower but accurate.",
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor.copy(alpha = 0.7f)
                    )
                }
            }
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
        Spacer(modifier = Modifier.height(12.dp))
        
        // Search region picker with template area option
        SearchRegionPicker(
            currentRegion = searchRegion,
            template = currentTemplate,
            defaultPadding = defaultPadding,
            showTemplateAreaOption = currentTemplate?.roiX != null,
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
