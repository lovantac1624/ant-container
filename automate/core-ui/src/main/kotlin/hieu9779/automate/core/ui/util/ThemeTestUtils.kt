package hieu9779.automate.core.ui.util

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.AutoMateTheme

/**
 * Theme testing and validation utilities.
 * Used for visual testing of theme colors and components.
 */

/**
 * A comprehensive theme preview component showing all theme colors.
 */
@Composable
fun ThemeColorPalette(
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val extendedColors = AutoMateTheme.extendedColors
    
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Theme Color Palette",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        
        // Primary colors
        ColorSection("Primary") {
            ColorSwatch("Primary", colorScheme.primary, colorScheme.onPrimary)
            ColorSwatch("On Primary", colorScheme.onPrimary, colorScheme.primary)
            ColorSwatch("Primary Container", colorScheme.primaryContainer, colorScheme.onPrimaryContainer)
            ColorSwatch("On Primary Container", colorScheme.onPrimaryContainer, colorScheme.primaryContainer)
        }
        
        // Secondary colors
        ColorSection("Secondary") {
            ColorSwatch("Secondary", colorScheme.secondary, colorScheme.onSecondary)
            ColorSwatch("On Secondary", colorScheme.onSecondary, colorScheme.secondary)
            ColorSwatch("Secondary Container", colorScheme.secondaryContainer, colorScheme.onSecondaryContainer)
            ColorSwatch("On Secondary Container", colorScheme.onSecondaryContainer, colorScheme.secondaryContainer)
        }
        
        // Tertiary colors
        ColorSection("Tertiary") {
            ColorSwatch("Tertiary", colorScheme.tertiary, colorScheme.onTertiary)
            ColorSwatch("On Tertiary", colorScheme.onTertiary, colorScheme.tertiary)
            ColorSwatch("Tertiary Container", colorScheme.tertiaryContainer, colorScheme.onTertiaryContainer)
            ColorSwatch("On Tertiary Container", colorScheme.onTertiaryContainer, colorScheme.tertiaryContainer)
        }
        
        // Surface colors
        ColorSection("Surface") {
            ColorSwatch("Background", colorScheme.background, colorScheme.onBackground)
            ColorSwatch("On Background", colorScheme.onBackground, colorScheme.background)
            ColorSwatch("Surface", colorScheme.surface, colorScheme.onSurface)
            ColorSwatch("On Surface", colorScheme.onSurface, colorScheme.surface)
            ColorSwatch("Surface Variant", colorScheme.surfaceVariant, colorScheme.onSurfaceVariant)
            ColorSwatch("On Surface Variant", colorScheme.onSurfaceVariant, colorScheme.surfaceVariant)
        }
        
        // Error colors
        ColorSection("Status") {
            ColorSwatch("Error", colorScheme.error, colorScheme.onError)
            ColorSwatch("On Error", colorScheme.onError, colorScheme.error)
            ColorSwatch("Error Container", colorScheme.errorContainer, colorScheme.onErrorContainer)
        }
        
        // Extended colors (Gradients)
        ColorSection("Extended - Gradients") {
            GradientSwatch(
                "Primary Gradient",
                extendedColors.gradientPrimaryStart,
                extendedColors.gradientPrimaryEnd
            )
            GradientSwatch(
                "Success Gradient",
                extendedColors.gradientSuccessStart,
                extendedColors.gradientSuccessEnd
            )
        }
        
        // Glass colors
        ColorSection("Extended - Glass") {
            ColorSwatch("Glass Surface", extendedColors.glassSurface, colorScheme.onSurface)
            ColorSwatch("Glass Border", extendedColors.glassBorder, colorScheme.onSurface)
        }
        
        // Outline colors
        ColorSection("Outline") {
            ColorSwatch("Outline", colorScheme.outline, colorScheme.surface)
            ColorSwatch("Outline Variant", colorScheme.outlineVariant, colorScheme.surface)
        }
    }
}

@Composable
private fun ColorSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            content()
        }
    }
}

@Composable
private fun ColorSwatch(
    name: String,
    backgroundColor: Color,
    textColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(backgroundColor)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name,
            color = textColor,
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = backgroundColor.toHexString(),
            color = textColor.copy(alpha = 0.7f),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun GradientSwatch(
    name: String,
    startColor: Color,
    endColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(
                brush = Brush.horizontalGradient(
                    colors = listOf(startColor, endColor)
                )
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "${startColor.toHexString()} → ${endColor.toHexString()}",
            color = Color.White.copy(alpha = 0.7f),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

/**
 * Component showcase for theme testing.
 */
@Composable
fun ThemeComponentShowcase(
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Text(
            text = "Component Showcase",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        
        // Buttons
        ComponentSection("Buttons") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(onClick = {}) {
                    Text("Primary")
                }
                OutlinedButton(onClick = {}) {
                    Text("Outlined")
                }
                TextButton(onClick = {}) {
                    Text("Text")
                }
            }
            
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilledTonalButton(onClick = {}) {
                    Text("Tonal")
                }
                ElevatedButton(onClick = {}) {
                    Text("Elevated")
                }
            }
        }
        
        // Text Fields
        ComponentSection("Text Fields") {
            var text by remember { mutableStateOf("") }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Outlined") },
                modifier = Modifier.fillMaxWidth()
            )
            TextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Filled") },
                modifier = Modifier.fillMaxWidth()
            )
        }
        
        // Cards
        ComponentSection("Cards") {
            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Filled Card",
                    modifier = Modifier.padding(16.dp)
                )
            }
            OutlinedCard(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Outlined Card",
                    modifier = Modifier.padding(16.dp)
                )
            }
            ElevatedCard(
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Elevated Card",
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
        
        // Chips
        ComponentSection("Chips") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                AssistChip(onClick = {}, label = { Text("Assist") })
                FilterChip(
                    selected = true,
                    onClick = {},
                    label = { Text("Filter") }
                )
                SuggestionChip(onClick = {}, label = { Text("Suggestion") })
            }
        }
        
        // Switches & Checkboxes
        ComponentSection("Toggles") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                var switchState by remember { mutableStateOf(true) }
                var checkState by remember { mutableStateOf(true) }
                var radioState by remember { mutableStateOf(true) }
                
                Switch(checked = switchState, onCheckedChange = { switchState = it })
                Checkbox(checked = checkState, onCheckedChange = { checkState = it })
                RadioButton(selected = radioState, onClick = { radioState = !radioState })
            }
        }
        
        // Progress Indicators
        ComponentSection("Progress") {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                CircularProgressIndicator()
                CircularProgressIndicator(
                    progress = { 0.7f }
                )
            }
        }
        
        // Sliders
        ComponentSection("Sliders") {
            var sliderValue by remember { mutableStateOf(0.5f) }
            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                modifier = Modifier.fillMaxWidth()
            )
        }
        
        // Typography
        ComponentSection("Typography") {
            Text("Display Large", style = MaterialTheme.typography.displayLarge)
            Text("Headline Large", style = MaterialTheme.typography.headlineLarge)
            Text("Title Large", style = MaterialTheme.typography.titleLarge)
            Text("Body Large", style = MaterialTheme.typography.bodyLarge)
            Text("Label Large", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun ComponentSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        content()
    }
}

/**
 * Utility to convert Color to hex string.
 */
private fun Color.toHexString(): String {
    val alpha = (this.alpha * 255).toInt()
    val red = (this.red * 255).toInt()
    val green = (this.green * 255).toInt()
    val blue = (this.blue * 255).toInt()
    return if (alpha == 255) {
        String.format("#%02X%02X%02X", red, green, blue)
    } else {
        String.format("#%02X%02X%02X%02X", alpha, red, green, blue)
    }
}

// region Previews

@Preview(name = "Light Theme - Colors", showBackground = true)
@Composable
private fun ThemeColorPalettePreviewLight() {
    AutoMateTheme {
        ThemeColorPalette()
    }
}

@Preview(name = "Dark Theme - Colors", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ThemeColorPalettePreviewDark() {
    AutoMateTheme {
        ThemeColorPalette()
    }
}

@Preview(name = "Light Theme - Components", showBackground = true)
@Composable
private fun ThemeComponentShowcasePreviewLight() {
    AutoMateTheme {
        ThemeComponentShowcase()
    }
}

@Preview(name = "Dark Theme - Components", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ThemeComponentShowcasePreviewDark() {
    AutoMateTheme {
        ThemeComponentShowcase()
    }
}

// endregion
