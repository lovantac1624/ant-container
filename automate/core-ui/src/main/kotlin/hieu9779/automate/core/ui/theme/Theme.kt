package hieu9779.automate.core.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import hieu9779.automate.core.ui.util.findActivity

// ============================================================================
// THEME MODE
// ============================================================================

/**
 * Enum representing available theme modes
 */
enum class ThemeMode {
    /** Follow system theme */
    System,
    /** Always use light theme */
    Light,
    /** Always use dark theme */
    Dark
}

// ============================================================================
// COLOR SCHEMES
// ============================================================================

/**
 * Light color scheme for AutoMate
 * Modern glassmorphism design with clean white/gray backgrounds
 */
private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    inverseSurface = LightInverseSurface,
    inverseOnSurface = LightInverseOnSurface,
    inversePrimary = LightInversePrimary,
    scrim = LightScrim,
)

/**
 * Dark color scheme for AutoMate
 * Deep dark theme with vibrant accent colors for glassmorphism
 */
private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    inverseSurface = DarkInverseSurface,
    inverseOnSurface = DarkInverseOnSurface,
    inversePrimary = DarkInversePrimary,
    scrim = DarkScrim,
)

// ============================================================================
// EXTENDED THEME DATA
// ============================================================================

/**
 * Extended colors that are not part of Material 3 ColorScheme
 * Includes success, warning, glass effects, gradients, etc.
 */
data class ExtendedThemeColors(
    // Status colors
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val info: Color,
    
    // Glass effect colors
    val glassSurface: Color,
    val glassBorder: Color,
    val glassAlpha: Float,
    val glassBorderAlpha: Float,
    
    // Shimmer colors
    val shimmerBase: Color,
    val shimmerHighlight: Color,
    
    // Gradient colors
    val gradientPrimaryStart: Color,
    val gradientPrimaryEnd: Color,
    val gradientSuccessStart: Color,
    val gradientSuccessEnd: Color,
)

/**
 * Light theme extended colors
 */
private val LightExtendedColors = ExtendedThemeColors(
    success = ExtendedColors.SuccessLight,
    onSuccess = ExtendedColors.OnSuccessLight,
    successContainer = ExtendedColors.SuccessContainerLight,
    warning = ExtendedColors.WarningLight,
    onWarning = ExtendedColors.OnWarningLight,
    warningContainer = ExtendedColors.WarningContainerLight,
    info = ExtendedColors.InfoLight,
    glassSurface = ExtendedColors.GlassSurfaceLight,
    glassBorder = ExtendedColors.GlassBorderLight,
    glassAlpha = ExtendedColors.GlassAlphaLight,
    glassBorderAlpha = ExtendedColors.GlassBorderAlphaLight,
    shimmerBase = ExtendedColors.ShimmerBaseLight,
    shimmerHighlight = ExtendedColors.ShimmerHighlightLight,
    gradientPrimaryStart = ExtendedColors.GradientPrimaryStart,
    gradientPrimaryEnd = ExtendedColors.GradientPrimaryEnd,
    gradientSuccessStart = ExtendedColors.GradientSuccessStart,
    gradientSuccessEnd = ExtendedColors.GradientSuccessEnd,
)

/**
 * Dark theme extended colors
 */
private val DarkExtendedColors = ExtendedThemeColors(
    success = ExtendedColors.SuccessDark,
    onSuccess = ExtendedColors.OnSuccessDark,
    successContainer = ExtendedColors.SuccessContainerDark,
    warning = ExtendedColors.WarningDark,
    onWarning = ExtendedColors.OnWarningDark,
    warningContainer = ExtendedColors.WarningContainerDark,
    info = ExtendedColors.InfoDark,
    glassSurface = ExtendedColors.GlassSurfaceDark,
    glassBorder = ExtendedColors.GlassBorderDark,
    glassAlpha = ExtendedColors.GlassAlphaDark,
    glassBorderAlpha = ExtendedColors.GlassBorderAlphaDark,
    shimmerBase = ExtendedColors.ShimmerBaseDark,
    shimmerHighlight = ExtendedColors.ShimmerHighlightDark,
    gradientPrimaryStart = ExtendedColors.GradientPrimaryStart,
    gradientPrimaryEnd = ExtendedColors.GradientPrimaryEnd,
    gradientSuccessStart = ExtendedColors.GradientSuccessStart,
    gradientSuccessEnd = ExtendedColors.GradientSuccessEnd,
)

// ============================================================================
// COMPOSITION LOCALS
// ============================================================================

/**
 * CompositionLocal for extended theme colors
 */
val LocalExtendedColors = staticCompositionLocalOf { DarkExtendedColors }

/**
 * CompositionLocal to check if current theme is dark
 */
val LocalIsDarkTheme = staticCompositionLocalOf { true }

// ============================================================================
// THEME COMPOSABLE
// ============================================================================

/**
 * AutoMate Material 3 theme wrapper with Light/Dark/Auto support.
 *
 * @param themeMode Theme mode: System (auto), Light, or Dark
 * @param dynamicColor Whether to use dynamic Material You colors (Android 12+)
 * @param content The composable content to wrap with theme
 */
@Composable
fun AutoMateTheme(
    themeMode: ThemeMode = ThemeMode.System,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val isDarkTheme = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    
    val colorScheme = when {
        // Dynamic color only works on Android 12+
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalView.current.context
            if (isDarkTheme) dynamicDarkColorScheme(context) 
            else dynamicLightColorScheme(context)
        }
        isDarkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    
    val extendedColors = if (isDarkTheme) DarkExtendedColors else LightExtendedColors
    
    // Edge-to-edge configuration. The theme is also composed inside
    // non-Activity hosts (WindowManager overlays whose view context is an
    // android.window.WindowContext — e.g. the AutoMate Studio hosted
    // inside an Ant Container Virtual Display window), where no Activity
    // exists in the context chain: findActivity() then returns null and
    // the window tweaks are skipped instead of crashing on a hard cast.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            // Use transparent status bar for edge-to-edge
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = colorScheme.surface.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !isDarkTheme
                isAppearanceLightNavigationBars = !isDarkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalExtendedColors provides extendedColors,
        LocalIsDarkTheme provides isDarkTheme,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AutoMateShapes,
            content = content
        )
    }
}

// ============================================================================
// THEME ACCESSORS
// ============================================================================

/**
 * Object to access extended theme colors outside of composables
 */
object AutoMateTheme {
    /**
     * Access extended colors
     */
    val extendedColors: ExtendedThemeColors
        @Composable
        @ReadOnlyComposable
        get() = LocalExtendedColors.current
    
    /**
     * Check if current theme is dark
     */
    val isDarkTheme: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalIsDarkTheme.current
}
