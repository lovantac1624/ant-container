package hieu9779.automate.feature.overlay.builder.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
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
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.feature.overlay.builder.components.GradientActionButton
import java.io.File

@Composable
fun TemplateSelectionContent(
    templates: List<Template>,
    onBack: () -> Unit,
    onTemplateSelected: (Template) -> Unit,
    onCaptureNew: () -> Unit
) {
    val gradientColors = listOf(Color(0xFF3B82F6), Color(0xFF8B5CF6))
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    val itemBackground = Color(0xFF252540)
    
    Column(modifier = Modifier.fillMaxSize().padding(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack, 
                    contentDescription = "Back",
                    tint = textColor
                )
            }
            Text(
                "Select Template",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = textColor
            )
        }
        
        Spacer(modifier = Modifier.height(12.dp))
        
        GradientActionButton(
            text = "Capture New",
            onClick = onCaptureNew,
            icon = Icons.Default.CameraAlt,
            modifier = Modifier.fillMaxWidth()
        )
        
        Spacer(modifier = Modifier.height(12.dp))
        
        if (templates.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "No templates yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = subtitleColor
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Capture a new template to get started",
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor.copy(alpha = 0.7f)
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(templates) { template ->
                    Surface(
                        onClick = { onTemplateSelected(template) },
                        shape = RoundedCornerShape(12.dp),
                        color = itemBackground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                brush = Brush.linearGradient(
                                    colors = gradientColors.map { it.copy(alpha = 0.2f) }
                                ),
                                shape = RoundedCornerShape(12.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Template thumbnail with gradient border
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = 1.5.dp,
                                        brush = Brush.linearGradient(colors = gradientColors),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                            ) {
                                AsyncImage(
                                    model = File(template.imagePath),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF2A2A45)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            
                            Spacer(Modifier.width(12.dp))
                            
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = template.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = textColor
                                )
                                Spacer(Modifier.height(2.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = gradientColors[0].copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            text = "${template.width}x${template.height}",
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
                                            text = "${(template.threshold * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = gradientColors[1],
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
