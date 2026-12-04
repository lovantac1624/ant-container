package hieu9779.automate.core.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * AutoMate Color System
 * 
 * Modern Glassmorphism Design with Light + Dark Theme Support
 * Based on Tailwind CSS color palette for consistency
 */

// ============================================================================
// LIGHT THEME COLORS
// ============================================================================

// Primary - Modern Blue (Blue 500)
val LightPrimary = Color(0xFF3B82F6)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFFDBEAFE) // Blue 100
val LightOnPrimaryContainer = Color(0xFF1E40AF) // Blue 800

// Secondary - Teal Accent (Teal 500)
val LightSecondary = Color(0xFF14B8A6)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFCCFBF1) // Teal 100
val LightOnSecondaryContainer = Color(0xFF115E59) // Teal 800

// Tertiary - Purple Highlight (Violet 500)
val LightTertiary = Color(0xFF8B5CF6)
val LightOnTertiary = Color(0xFFFFFFFF)
val LightTertiaryContainer = Color(0xFFEDE9FE) // Violet 100
val LightOnTertiaryContainer = Color(0xFF5B21B6) // Violet 800

// Backgrounds - Clean White/Gray (Slate palette)
val LightBackground = Color(0xFFF8FAFC) // Slate 50
val LightOnBackground = Color(0xFF0F172A) // Slate 900
val LightSurface = Color(0xFFFFFFFF)
val LightOnSurface = Color(0xFF1E293B) // Slate 800
val LightSurfaceVariant = Color(0xFFF1F5F9) // Slate 100
val LightOnSurfaceVariant = Color(0xFF475569) // Slate 600
val LightSurfaceContainer = Color(0xFFFFFFFF)
val LightSurfaceContainerHigh = Color(0xFFF1F5F9) // Slate 100
val LightSurfaceContainerHighest = Color(0xFFE2E8F0) // Slate 200

// Error (Red 500)
val LightError = Color(0xFFEF4444)
val LightOnError = Color(0xFFFFFFFF)
val LightErrorContainer = Color(0xFFFEE2E2) // Red 100
val LightOnErrorContainer = Color(0xFF991B1B) // Red 800

// Outline
val LightOutline = Color(0xFFCBD5E1) // Slate 300
val LightOutlineVariant = Color(0xFFE2E8F0) // Slate 200

// Inverse
val LightInverseSurface = Color(0xFF1E293B) // Slate 800
val LightInverseOnSurface = Color(0xFFF1F5F9) // Slate 100
val LightInversePrimary = Color(0xFF60A5FA) // Blue 400

// Scrim
val LightScrim = Color(0xFF000000)

// ============================================================================
// DARK THEME COLORS
// ============================================================================

// Primary - Vibrant Blue (Blue 400)
val DarkPrimary = Color(0xFF60A5FA)
val DarkOnPrimary = Color(0xFF1E3A5F)
val DarkPrimaryContainer = Color(0xFF1E3A8A) // Blue 900
val DarkOnPrimaryContainer = Color(0xFFBFDBFE) // Blue 200

// Secondary - Bright Teal (Teal 400)
val DarkSecondary = Color(0xFF2DD4BF)
val DarkOnSecondary = Color(0xFF134E4A)
val DarkSecondaryContainer = Color(0xFF134E4A) // Teal 900
val DarkOnSecondaryContainer = Color(0xFF99F6E4) // Teal 200

// Tertiary - Soft Purple (Violet 400)
val DarkTertiary = Color(0xFFA78BFA)
val DarkOnTertiary = Color(0xFF4C1D95)
val DarkTertiaryContainer = Color(0xFF4C1D95) // Violet 900
val DarkOnTertiaryContainer = Color(0xFFDDD6FE) // Violet 200

// Backgrounds - Deep Dark. Aligned with the standalone AutoMate app's dark
// builder palette (scaffold #10101C, surfaces #1A1A2E — cf. BuilderColors in
// feature-overlay) so the embedded Studio and the standalone app look alike.
val DarkBackground = Color(0xFF10101C)
val DarkOnBackground = Color(0xFFF1F5F9) // Slate 100
val DarkSurface = Color(0xFF1A1A2E)
val DarkOnSurface = Color(0xFFE2E8F0) // Slate 200
val DarkSurfaceVariant = Color(0xFF262640)
val DarkOnSurfaceVariant = Color(0xFFA2A2C0)
val DarkSurfaceContainer = Color(0xFF1A1A2E)
val DarkSurfaceContainerHigh = Color(0xFF23233C)
val DarkSurfaceContainerHighest = Color(0xFF2C2C48)

// Error (Red 400)
val DarkError = Color(0xFFF87171)
val DarkOnError = Color(0xFF450A0A)
val DarkErrorContainer = Color(0xFF7F1D1D) // Red 900
val DarkOnErrorContainer = Color(0xFFFECACA) // Red 200

// Outline
val DarkOutline = Color(0xFF3D3D5C)
val DarkOutlineVariant = Color(0xFF2A2A44)

// Inverse
val DarkInverseSurface = Color(0xFFE2E8F0) // Slate 200
val DarkInverseOnSurface = Color(0xFF1A1A2E)
val DarkInversePrimary = Color(0xFF3B82F6) // Blue 500

// Scrim
val DarkScrim = Color(0xFF000000)

// ============================================================================
// EXTENDED COLORS (Used across both themes)
// ============================================================================

object ExtendedColors {
    // Success - Green
    val SuccessLight = Color(0xFF22C55E) // Green 500
    val SuccessDark = Color(0xFF4ADE80) // Green 400
    val OnSuccessLight = Color(0xFFFFFFFF)
    val OnSuccessDark = Color(0xFF052E16) // Green 950
    val SuccessContainerLight = Color(0xFFDCFCE7) // Green 100
    val SuccessContainerDark = Color(0xFF14532D) // Green 900
    
    // Warning - Amber
    val WarningLight = Color(0xFFF59E0B) // Amber 500
    val WarningDark = Color(0xFFFBBF24) // Amber 400
    val OnWarningLight = Color(0xFFFFFFFF)
    val OnWarningDark = Color(0xFF451A03) // Amber 950
    val WarningContainerLight = Color(0xFFFEF3C7) // Amber 100
    val WarningContainerDark = Color(0xFF78350F) // Amber 900
    
    // Info - Blue (same as Primary)
    val InfoLight = Color(0xFF3B82F6)
    val InfoDark = Color(0xFF60A5FA)
    
    // ========================================================================
    // GLASS EFFECT COLORS
    // ========================================================================
    
    // Light Theme Glass
    val GlassSurfaceLight = Color(0xFFFFFFFF)
    val GlassBorderLight = Color(0xFFFFFFFF)
    const val GlassAlphaLight = 0.7f
    const val GlassBorderAlphaLight = 0.5f
    
    // Dark Theme Glass
    val GlassSurfaceDark = Color(0xFF1A1A2E)
    val GlassBorderDark = Color(0xFF3D3D5C)
    const val GlassAlphaDark = 0.6f
    const val GlassBorderAlphaDark = 0.4f
    
    // ========================================================================
    // GRADIENT COLORS
    // ========================================================================
    
    // Primary Gradient (Blue → Violet)
    val GradientPrimaryStart = Color(0xFF3B82F6)
    val GradientPrimaryEnd = Color(0xFF8B5CF6)
    
    // Success Gradient (Green → Teal)
    val GradientSuccessStart = Color(0xFF22C55E)
    val GradientSuccessEnd = Color(0xFF14B8A6)
    
    // Accent Gradients
    val AccentBlueStart = Color(0xFF3B82F6)
    val AccentBlueEnd = Color(0xFF06B6D4) // Cyan 500
    
    val AccentPurpleStart = Color(0xFF8B5CF6)
    val AccentPurpleEnd = Color(0xFFEC4899) // Pink 500
    
    val AccentOrangeStart = Color(0xFFF59E0B)
    val AccentOrangeEnd = Color(0xFFEF4444)
    
    val AccentGreenStart = Color(0xFF22C55E)
    val AccentGreenEnd = Color(0xFF14B8A6)
    
    val AccentPinkStart = Color(0xFFEC4899)
    val AccentPinkEnd = Color(0xFFF43F5E) // Rose 500
    
    // ========================================================================
    // CATEGORY COLORS (for visual distinction)
    // ========================================================================
    
    val CategoryGaming = Color(0xFFEF4444) // Red
    val CategoryApps = Color(0xFF3B82F6) // Blue
    val CategoryAutomation = Color(0xFF22C55E) // Green
    val CategoryCreative = Color(0xFF8B5CF6) // Violet
    val CategoryProductivity = Color(0xFFF59E0B) // Amber
    val CategorySocial = Color(0xFFEC4899) // Pink
    val CategoryUtility = Color(0xFF14B8A6) // Teal
    val CategoryOther = Color(0xFF6B7280) // Gray
    
    // ========================================================================
    // SHIMMER COLORS
    // ========================================================================
    
    val ShimmerBaseLight = Color(0xFFE2E8F0) // Slate 200
    val ShimmerHighlightLight = Color(0xFFF8FAFC) // Slate 50
    
    val ShimmerBaseDark = Color(0xFF334155) // Slate 700
    val ShimmerHighlightDark = Color(0xFF475569) // Slate 600
}

// ============================================================================
// LEGACY COLORS (Deprecated - for backward compatibility)
// ============================================================================

@Deprecated("Use DarkPrimary instead", ReplaceWith("DarkPrimary"))
val Primary = DarkPrimary

@Deprecated("Use DarkOnPrimary instead", ReplaceWith("DarkOnPrimary"))
val OnPrimary = DarkOnPrimary

@Deprecated("Use DarkPrimaryContainer instead", ReplaceWith("DarkPrimaryContainer"))
val PrimaryContainer = DarkPrimaryContainer

@Deprecated("Use DarkOnPrimaryContainer instead", ReplaceWith("DarkOnPrimaryContainer"))
val OnPrimaryContainer = DarkOnPrimaryContainer

@Deprecated("Use DarkSecondary instead", ReplaceWith("DarkSecondary"))
val Secondary = DarkSecondary

@Deprecated("Use DarkOnSecondary instead", ReplaceWith("DarkOnSecondary"))
val OnSecondary = DarkOnSecondary

@Deprecated("Use DarkSecondaryContainer instead", ReplaceWith("DarkSecondaryContainer"))
val SecondaryContainer = DarkSecondaryContainer

@Deprecated("Use DarkOnSecondaryContainer instead", ReplaceWith("DarkOnSecondaryContainer"))
val OnSecondaryContainer = DarkOnSecondaryContainer

@Deprecated("Use DarkTertiary instead", ReplaceWith("DarkTertiary"))
val Tertiary = DarkTertiary

@Deprecated("Use DarkOnTertiary instead", ReplaceWith("DarkOnTertiary"))
val OnTertiary = DarkOnTertiary

@Deprecated("Use DarkTertiaryContainer instead", ReplaceWith("DarkTertiaryContainer"))
val TertiaryContainer = DarkTertiaryContainer

@Deprecated("Use DarkOnTertiaryContainer instead", ReplaceWith("DarkOnTertiaryContainer"))
val OnTertiaryContainer = DarkOnTertiaryContainer

@Deprecated("Use DarkBackground instead", ReplaceWith("DarkBackground"))
val Background = DarkBackground

@Deprecated("Use DarkOnBackground instead", ReplaceWith("DarkOnBackground"))
val OnBackground = DarkOnBackground

@Deprecated("Use DarkSurface instead", ReplaceWith("DarkSurface"))
val Surface = DarkSurface

@Deprecated("Use DarkOnSurface instead", ReplaceWith("DarkOnSurface"))
val OnSurface = DarkOnSurface

@Deprecated("Use DarkSurfaceVariant instead", ReplaceWith("DarkSurfaceVariant"))
val SurfaceVariant = DarkSurfaceVariant

@Deprecated("Use DarkOnSurfaceVariant instead", ReplaceWith("DarkOnSurfaceVariant"))
val OnSurfaceVariant = DarkOnSurfaceVariant

@Deprecated("Use DarkError instead", ReplaceWith("DarkError"))
val Error = DarkError

@Deprecated("Use DarkOnError instead", ReplaceWith("DarkOnError"))
val OnError = DarkOnError

@Deprecated("Use DarkErrorContainer instead", ReplaceWith("DarkErrorContainer"))
val ErrorContainer = DarkErrorContainer

@Deprecated("Use DarkOnErrorContainer instead", ReplaceWith("DarkOnErrorContainer"))
val OnErrorContainer = DarkOnErrorContainer

@Deprecated("Use DarkOutline instead", ReplaceWith("DarkOutline"))
val Outline = DarkOutline

@Deprecated("Use DarkOutlineVariant instead", ReplaceWith("DarkOutlineVariant"))
val OutlineVariant = DarkOutlineVariant

@Deprecated("Use ExtendedColors.SuccessDark instead", ReplaceWith("ExtendedColors.SuccessDark"))
val Success = ExtendedColors.SuccessDark

@Deprecated("Use ExtendedColors.OnSuccessDark instead", ReplaceWith("ExtendedColors.OnSuccessDark"))
val OnSuccess = ExtendedColors.OnSuccessDark
