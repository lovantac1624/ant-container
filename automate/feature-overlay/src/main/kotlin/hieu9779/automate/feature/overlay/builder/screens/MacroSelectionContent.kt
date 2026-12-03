package hieu9779.automate.feature.overlay.builder.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.domain.model.Macro

@Composable
fun MacroSelectionContent(
    macros: List<Macro>,
    currentMacroId: String?,
    onBack: () -> Unit,
    onMacroSelected: (Macro) -> Unit
) {
    val gradientColors = listOf(Color(0xFF10B981), Color(0xFF06B6D4))
    val textColor = Color.White.copy(alpha = 0.9f)
    val subtitleColor = Color.White.copy(alpha = 0.6f)
    val itemBackground = Color(0xFF252540)
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(4.dp)
    ) {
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
                text = "Select Macro to Run",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                modifier = Modifier.weight(1f)
            )
        }
        
        Spacer(modifier = Modifier.height(8.dp))
        
        val availableMacros = macros.filter { it.id != currentMacroId }
        
        if (availableMacros.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "No other macros available",
                        style = MaterialTheme.typography.bodyMedium,
                        color = subtitleColor
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Create more macros to use this feature",
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor.copy(alpha = 0.7f)
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(availableMacros) { macro ->
                    Surface(
                        onClick = { onMacroSelected(macro) },
                        shape = RoundedCornerShape(12.dp),
                        color = itemBackground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                brush = Brush.linearGradient(
                                    colors = gradientColors.map { it.copy(alpha = 0.3f) }
                                ),
                                shape = RoundedCornerShape(12.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Play icon with gradient background
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = gradientColors[0].copy(alpha = 0.15f),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    Icon(
                                        Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        tint = gradientColors[0],
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            
                            Spacer(Modifier.width(12.dp))
                            
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    macro.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = textColor
                                )
                                Spacer(Modifier.height(2.dp))
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = gradientColors[1].copy(alpha = 0.15f)
                                ) {
                                    Text(
                                        text = "${macro.actions.size} actions",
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
