package hieu9779.automate.feature.overlay.builder.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template

/**
 * Represents the search region mode for template/text matching.
 */
enum class SearchRegionMode {
    FULL_SCREEN,
    TEMPLATE_AREA,
    CUSTOM
}

/**
 * Reusable component for picking search region.
 * 
 * @param currentRegion Current search region (null = full screen)
 * @param template Optional template for Template Area mode
 * @param defaultPadding Padding around template for Template Area mode
 * @param showTemplateAreaOption Whether to show Template Area option
 * @param onRegionChange Callback when region changes
 * @param onPickRegion Callback to launch region picker UI
 */
@Composable
fun SearchRegionPicker(
    currentRegion: Region?,
    template: Template? = null,
    defaultPadding: Int = 50,
    showTemplateAreaOption: Boolean = template?.roiX != null,
    onRegionChange: (Region?) -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit
) {
    val initialMode = remember(currentRegion, template) {
        when {
            currentRegion == null -> SearchRegionMode.FULL_SCREEN
            template != null && template.roiX != null && isTemplateAreaRegion(currentRegion, template, defaultPadding) -> SearchRegionMode.TEMPLATE_AREA
            else -> SearchRegionMode.CUSTOM
        }
    }
    
    var selectedMode by remember(currentRegion) { mutableStateOf(initialMode) }
    
    Column {
        Text("Search Region", style = MaterialTheme.typography.labelMedium)
        Spacer(modifier = Modifier.height(4.dp))
        
        // Full Screen option
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = selectedMode == SearchRegionMode.FULL_SCREEN,
                onClick = {
                    selectedMode = SearchRegionMode.FULL_SCREEN
                    onRegionChange(null)
                }
            )
            Text("Full Screen", style = MaterialTheme.typography.bodySmall)
        }
        
        // Template Area option (only if template has ROI)
        if (showTemplateAreaOption && template != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = selectedMode == SearchRegionMode.TEMPLATE_AREA,
                    onClick = {
                        selectedMode = SearchRegionMode.TEMPLATE_AREA
                        val region = createTemplateAreaRegion(template, defaultPadding)
                        onRegionChange(region)
                    }
                )
                Text("Template Area (+${defaultPadding}px)", style = MaterialTheme.typography.bodySmall)
            }
        }
        
        // Custom Region option
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = selectedMode == SearchRegionMode.CUSTOM,
                onClick = { selectedMode = SearchRegionMode.CUSTOM }
            )
            Text("Custom Region", style = MaterialTheme.typography.bodySmall)
        }
        
        // Custom region picker UI
        if (selectedMode == SearchRegionMode.CUSTOM) {
            Spacer(modifier = Modifier.height(4.dp))
            
            if (currentRegion != null) {
                Text(
                    "Region: (${currentRegion.x}, ${currentRegion.y}) - ${currentRegion.width}x${currentRegion.height}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            
            Button(
                onClick = {
                    onPickRegion { rect ->
                        val newRegion = Region(rect.left, rect.top, rect.width(), rect.height())
                        onRegionChange(newRegion)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
            ) {
                Icon(Icons.Default.Crop, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (currentRegion == null) "Pick Region" else "Change Region")
            }
        }
    }
}

/**
 * Check if the region matches template area with padding.
 */
private fun isTemplateAreaRegion(region: Region, template: Template, padding: Int): Boolean {
    val expectedX = ((template.roiX ?: 0) - padding).coerceAtLeast(0)
    val expectedY = ((template.roiY ?: 0) - padding).coerceAtLeast(0)
    val expectedWidth = (template.roiWidth ?: 0) + (padding * 2)
    val expectedHeight = (template.roiHeight ?: 0) + (padding * 2)
    
    return region.x == expectedX && 
           region.y == expectedY && 
           region.width == expectedWidth && 
           region.height == expectedHeight
}

/**
 * Create a region around template with padding.
 */
private fun createTemplateAreaRegion(template: Template, padding: Int): Region {
    return Region(
        x = ((template.roiX ?: 0) - padding).coerceAtLeast(0),
        y = ((template.roiY ?: 0) - padding).coerceAtLeast(0),
        width = (template.roiWidth ?: 0) + (padding * 2),
        height = (template.roiHeight ?: 0) + (padding * 2)
    )
}
