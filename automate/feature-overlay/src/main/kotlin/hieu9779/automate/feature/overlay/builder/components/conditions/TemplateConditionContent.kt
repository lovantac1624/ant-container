package hieu9779.automate.feature.overlay.builder.components.conditions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.ImageNotSupported
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template

@Composable
fun TemplateConditionContent(
    condition: MacroCondition.TemplateVisible,
    templates: List<Template>,
    defaultPadding: Int = 50,
    onUpdate: (MacroCondition.TemplateVisible) -> Unit,
    onPickTemplate: () -> Unit,
    onPickRegion: (Region?) -> Unit,
    onFocusChange: (Boolean) -> Unit = {}
) {
    val template = templates.find { it.id == condition.templateId }
    val searchRegion = condition.searchRegion
    var selectedMode by remember(searchRegion) {
        mutableIntStateOf(
            when {
                searchRegion == null -> 0
                template != null && 
                template.roiX != null &&
                searchRegion.x == ((template.roiX ?: 0) - defaultPadding).coerceAtLeast(0) &&
                searchRegion.y == ((template.roiY ?: 0) - defaultPadding).coerceAtLeast(0) &&
                searchRegion.width == ((template.roiWidth ?: 0) + (defaultPadding * 2)) &&
                searchRegion.height == ((template.roiHeight ?: 0) + (defaultPadding * 2)) -> 1
                else -> 2
            }
        )
    }
    
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Template Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (template != null) {
                AsyncImage(
                    model = template.imagePath,
                    contentDescription = null,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    contentScale = ContentScale.Crop
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(template.name, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${template.width}x${template.height} • ${(template.threshold * 100).toInt()}%", 
                        style = MaterialTheme.typography.bodySmall, 
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.ImageNotSupported, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (condition.templateId.isEmpty()) "Select a template" else "Template not found",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (condition.templateId.isEmpty()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                )
            }
            
            Button(onClick = onPickTemplate, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
                Text("Change", style = MaterialTheme.typography.labelSmall)
            }
        }

        // Invert Condition Checkbox
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Checkbox(
                checked = condition.isInverted,
                onCheckedChange = { isChecked ->
                    onUpdate(condition.copy(isInverted = isChecked))
                }
            )
            Text(
                text = "Execute if NOT visible",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 8.dp)
            )
        }

        // Skip on Pass Checkbox
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Checkbox(
                checked = condition.skipOnPass,
                onCheckedChange = { isChecked ->
                    onUpdate(condition.copy(skipOnPass = isChecked))
                }
            )
            Text(
                text = "Skip action if condition passes",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 8.dp)
            )
        }

        // Region Selection Options
        Column {
            Text("Search Region", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 4.dp))
            
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selectedMode == 0, onClick = { 
                    selectedMode = 0
                    onUpdate(condition.copy(searchRegion = null))
                })
                Text("Full Screen", style = MaterialTheme.typography.bodySmall)
            }
            
            if (template?.roiX != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = selectedMode == 1, onClick = { 
                        selectedMode = 1
                        val x = (template.roiX ?: 0) - defaultPadding
                        val y = (template.roiY ?: 0) - defaultPadding
                        val w = (template.roiWidth ?: 0) + (defaultPadding * 2)
                        val h = (template.roiHeight ?: 0) + (defaultPadding * 2)
                        val region = Region(
                            x = x.coerceAtLeast(0),
                            y = y.coerceAtLeast(0),
                            width = w,
                            height = h
                        )
                        onUpdate(condition.copy(searchRegion = region))
                    })
                    Text("Template Area (+${defaultPadding}px)", style = MaterialTheme.typography.bodySmall)
                }
            }
            
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selectedMode == 2, onClick = { 
                    selectedMode = 2
                    // Keep existing custom region or null if switching from others
                })
                Text("Custom Region", style = MaterialTheme.typography.bodySmall)
            }
            
            if (selectedMode == 2) {
                Spacer(modifier = Modifier.height(4.dp))
                if (searchRegion != null) {
                    Text(
                        "Region: (${searchRegion.x}, ${searchRegion.y}) - ${searchRegion.width}x${searchRegion.height}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                OutlinedButton(
                    onClick = { onPickRegion(condition.searchRegion) },
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (condition.searchRegion == null) "Pick Region" else "Change Region", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        
    }
}
