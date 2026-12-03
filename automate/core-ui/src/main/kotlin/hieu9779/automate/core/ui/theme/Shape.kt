package hieu9779.automate.core.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * AutoMate Shape System
 * 
 * Defines all shape tokens used throughout the app for consistent visual language.
 * Follows Material 3 shape system with custom extensions for glassmorphism.
 */

// ============================================================================
// MATERIAL 3 SHAPES
// ============================================================================

val AutoMateShapes = Shapes(
    // Used for small components like Chips, small buttons
    extraSmall = RoundedCornerShape(4.dp),
    
    // Used for Cards, TextFields, smaller containers
    small = RoundedCornerShape(8.dp),
    
    // Used for Modal dialogs, medium-sized containers
    medium = RoundedCornerShape(12.dp),
    
    // Used for Bottom sheets, large cards
    large = RoundedCornerShape(16.dp),
    
    // Used for Full-screen dialogs, expanded containers
    extraLarge = RoundedCornerShape(24.dp),
)

// ============================================================================
// CUSTOM SHAPE TOKENS
// ============================================================================

object AppShapes {
    // None - Sharp corners
    val None = RoundedCornerShape(0.dp)
    
    // Extra Small - 4dp (Chips, Tags)
    val ExtraSmall = RoundedCornerShape(4.dp)
    
    // Small - 8dp (Small cards, Buttons)
    val Small = RoundedCornerShape(8.dp)
    
    // Medium - 12dp (Cards, Dialogs)
    val Medium = RoundedCornerShape(12.dp)
    
    // Large - 16dp (Glass cards, Containers)
    val Large = RoundedCornerShape(16.dp)
    
    // Extra Large - 20dp (Featured cards)
    val ExtraLarge = RoundedCornerShape(20.dp)
    
    // XXL - 24dp (Bottom sheets, Modals)
    val XXL = RoundedCornerShape(24.dp)
    
    // Full/Pill - Circular ends
    val Full = CircleShape
    val Pill = RoundedCornerShape(percent = 50)
    
    // ========================================================================
    // GLASS COMPONENT SHAPES
    // ========================================================================
    
    // Glass Card - Main container with frosted glass effect
    val GlassCard = RoundedCornerShape(16.dp)
    
    // Glass Surface - Background surfaces
    val GlassSurface = RoundedCornerShape(20.dp)
    
    // Glass Bottom Sheet - Bottom sheets with rounded top
    val GlassBottomSheet = RoundedCornerShape(
        topStart = 24.dp,
        topEnd = 24.dp,
        bottomStart = 0.dp,
        bottomEnd = 0.dp
    )
    
    // Glass Dialog - Alert dialogs
    val GlassDialog = RoundedCornerShape(24.dp)
    
    // Glass TextField - Input fields
    val GlassTextField = RoundedCornerShape(12.dp)
    
    // Glass Chip - Filter chips, tags
    val GlassChip = RoundedCornerShape(8.dp)
    
    // ========================================================================
    // BUTTON SHAPES
    // ========================================================================
    
    // Primary Button - Rounded rectangle
    val ButtonPrimary = RoundedCornerShape(12.dp)
    
    // Secondary Button - Slightly less rounded
    val ButtonSecondary = RoundedCornerShape(10.dp)
    
    // Icon Button - Circular
    val ButtonIcon = CircleShape
    
    // FAB - Floating Action Button
    val FAB = RoundedCornerShape(16.dp)
    
    // Extended FAB
    val FABExtended = RoundedCornerShape(16.dp)
    
    // ========================================================================
    // CARD SHAPES
    // ========================================================================
    
    // Macro Card - List item for macros
    val MacroCard = RoundedCornerShape(16.dp)
    
    // Group Card - Group container
    val GroupCard = RoundedCornerShape(16.dp)
    
    // Gallery Card - Gallery grid item
    val GalleryCard = RoundedCornerShape(16.dp)
    
    // Template Card - Template grid item
    val TemplateCard = RoundedCornerShape(12.dp)
    
    // Stats Card - Statistics display
    val StatsCard = RoundedCornerShape(12.dp)
    
    // Settings Card - Settings section
    val SettingsCard = RoundedCornerShape(16.dp)
    
    // ========================================================================
    // NAVIGATION SHAPES
    // ========================================================================
    
    // Top Bar - App bar (if not edge-to-edge)
    val TopBar = RoundedCornerShape(0.dp)
    
    // Bottom Bar - Bottom navigation
    val BottomBar = RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomStart = 0.dp,
        bottomEnd = 0.dp
    )
    
    // Tab Indicator - Selected tab indicator
    val TabIndicator = RoundedCornerShape(
        topStart = 3.dp,
        topEnd = 3.dp,
        bottomStart = 0.dp,
        bottomEnd = 0.dp
    )
    
    // ========================================================================
    // FEEDBACK SHAPES
    // ========================================================================
    
    // Skeleton - Loading placeholder
    val Skeleton = RoundedCornerShape(8.dp)
    
    // Skeleton Text - Text line placeholder
    val SkeletonText = RoundedCornerShape(4.dp)
    
    // Skeleton Avatar - Circular placeholder
    val SkeletonAvatar = CircleShape
    
    // Snackbar - Toast messages
    val Snackbar = RoundedCornerShape(8.dp)
    
    // Badge - Notification badges
    val Badge = CircleShape
    
    // ========================================================================
    // MEDIA SHAPES
    // ========================================================================
    
    // Image - Image containers
    val Image = RoundedCornerShape(12.dp)
    
    // Avatar - User avatars
    val Avatar = CircleShape
    
    // Thumbnail - Small preview images
    val Thumbnail = RoundedCornerShape(8.dp)
    
    // Icon Container - Icon backgrounds
    val IconContainer = RoundedCornerShape(12.dp)
    
    // ========================================================================
    // INPUT SHAPES
    // ========================================================================
    
    // TextField - Standard text input
    val TextField = RoundedCornerShape(12.dp)
    
    // SearchField - Search input with pill shape
    val SearchField = RoundedCornerShape(percent = 50)
    
    // Dropdown - Dropdown menus
    val Dropdown = RoundedCornerShape(12.dp)
    
    // Switch Track - Toggle switch
    val SwitchTrack = RoundedCornerShape(percent = 50)
    
    // Slider Track - Range slider
    val SliderTrack = RoundedCornerShape(percent = 50)
    
    // Progress Bar - Linear progress
    val ProgressBar = RoundedCornerShape(percent = 50)
}

// ============================================================================
// SHAPE UTILITIES
// ============================================================================

/**
 * Creates a rounded corner shape with custom corners.
 * Useful for creating asymmetric shapes.
 */
fun customCornerShape(
    topStart: Int = 0,
    topEnd: Int = 0,
    bottomEnd: Int = 0,
    bottomStart: Int = 0
): Shape = RoundedCornerShape(
    topStart = topStart.dp,
    topEnd = topEnd.dp,
    bottomEnd = bottomEnd.dp,
    bottomStart = bottomStart.dp
)

/**
 * Creates a rounded corner shape with only top corners rounded.
 * Useful for bottom sheets and panels.
 */
fun topRoundedShape(radius: Int = 24): Shape = RoundedCornerShape(
    topStart = radius.dp,
    topEnd = radius.dp,
    bottomStart = 0.dp,
    bottomEnd = 0.dp
)

/**
 * Creates a rounded corner shape with only bottom corners rounded.
 * Useful for headers that connect to content.
 */
fun bottomRoundedShape(radius: Int = 24): Shape = RoundedCornerShape(
    topStart = 0.dp,
    topEnd = 0.dp,
    bottomStart = radius.dp,
    bottomEnd = radius.dp
)
