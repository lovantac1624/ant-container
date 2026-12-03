package hieu9779.automate.core.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * AutoMate Dimension System
 * 
 * Defines all spacing, sizing, and dimension tokens for consistent layout.
 * Based on an 4dp/8dp grid system for visual harmony.
 */
object Dimens {
    
    // ========================================================================
    // SPACING SCALE
    // ========================================================================
    
    object Spacing {
        /** 2dp - Micro spacing */
        val xxxs = 2.dp
        
        /** 4dp - Extra extra small */
        val xxs = 4.dp
        
        /** 8dp - Extra small */
        val xs = 8.dp
        
        /** 12dp - Small */
        val sm = 12.dp
        
        /** 16dp - Medium (default) */
        val md = 16.dp
        
        /** 24dp - Large */
        val lg = 24.dp
        
        /** 32dp - Extra large */
        val xl = 32.dp
        
        /** 48dp - Extra extra large */
        val xxl = 48.dp
        
        /** 64dp - Huge */
        val xxxl = 64.dp
    }
    
    // ========================================================================
    // CORNER RADIUS
    // ========================================================================
    
    object Corner {
        /** 0dp - No rounding */
        val none = 0.dp
        
        /** 4dp - Extra small radius */
        val xs = 4.dp
        
        /** 8dp - Small radius */
        val sm = 8.dp
        
        /** 12dp - Medium radius */
        val md = 12.dp
        
        /** 16dp - Large radius */
        val lg = 16.dp
        
        /** 20dp - Extra large radius */
        val xl = 20.dp
        
        /** 24dp - Extra extra large radius */
        val xxl = 24.dp
        
        /** 9999dp - Full/Pill shape */
        val full = 9999.dp
    }
    
    // ========================================================================
    // ELEVATION
    // ========================================================================
    
    object Elevation {
        /** 0dp - No elevation */
        val none = 0.dp
        
        /** 2dp - Extra small (subtle lift) */
        val xs = 2.dp
        
        /** 4dp - Small (cards) */
        val sm = 4.dp
        
        /** 8dp - Medium (modals, sheets) */
        val md = 8.dp
        
        /** 16dp - Large (floating elements) */
        val lg = 16.dp
        
        /** 24dp - Extra large (overlays) */
        val xl = 24.dp
    }
    
    // ========================================================================
    // ICON SIZES
    // ========================================================================
    
    object Icon {
        /** 12dp - Tiny icon */
        val tiny = 12.dp
        
        /** 16dp - Small icon */
        val sm = 16.dp
        
        /** 20dp - Small-medium icon */
        val smMd = 20.dp
        
        /** 24dp - Medium icon (default) */
        val md = 24.dp
        
        /** 32dp - Large icon */
        val lg = 32.dp
        
        /** 40dp - Extra large icon */
        val xl = 40.dp
        
        /** 48dp - Huge icon */
        val xxl = 48.dp
        
        /** 56dp - Extra huge icon */
        val xxxl = 56.dp
        
        /** 64dp - Display icon */
        val display = 64.dp
    }
    
    // ========================================================================
    // COMPONENT SIZES
    // ========================================================================
    
    object Component {
        /** Button heights */
        val buttonSmall = 32.dp
        val buttonMedium = 40.dp
        val buttonLarge = 48.dp
        val buttonExtraLarge = 56.dp
        
        /** FAB sizes */
        val fabSmall = 40.dp
        val fabMedium = 56.dp
        val fabLarge = 96.dp
        
        /** TextField heights */
        val textFieldSmall = 40.dp
        val textFieldMedium = 48.dp
        val textFieldLarge = 56.dp
        
        /** Chip heights */
        val chipSmall = 28.dp
        val chipMedium = 32.dp
        val chipLarge = 40.dp
        
        /** Avatar sizes */
        val avatarTiny = 24.dp
        val avatarSmall = 32.dp
        val avatarMedium = 40.dp
        val avatarLarge = 56.dp
        val avatarExtraLarge = 80.dp
        val avatarHuge = 120.dp
        
        /** List item heights */
        val listItemSmall = 48.dp
        val listItemMedium = 56.dp
        val listItemLarge = 72.dp
        val listItemExtraLarge = 88.dp
        
        /** Bottom navigation */
        val bottomBarHeight = 80.dp
        val bottomBarItemHeight = 56.dp
        
        /** Top app bar */
        val topBarSmall = 56.dp
        val topBarMedium = 64.dp
        val topBarLarge = 112.dp
        val topBarHeight = topBarMedium // Default top bar height
        val topBarLargeHeight = topBarLarge // Large/collapsible top bar height
        
        /** Bottom sheet handle */
        val bottomSheetHandle = 4.dp
        val bottomSheetHandleWidth = 32.dp
        
        /** Divider */
        val dividerThickness = 1.dp
        
        /** Progress indicators */
        val progressBarHeight = 4.dp
        val progressBarHeightLarge = 8.dp
        val circularProgressSmall = 24.dp
        val circularProgressMedium = 40.dp
        val circularProgressLarge = 48.dp
    }
    
    // ========================================================================
    // CARD SIZES
    // ========================================================================
    
    object Card {
        /** Minimum card width */
        val minWidth = 280.dp
        
        /** Gallery card dimensions */
        val galleryCardWidth = 160.dp
        val galleryCardMinHeight = 200.dp
        
        /** Template card dimensions */
        val templateCardWidth = 120.dp
        val templateCardMinHeight = 150.dp
        
        /** Macro card height */
        val macroCardMinHeight = 80.dp
        
        /** Featured card height */
        val featuredCardHeight = 200.dp
        
        /** Stats card dimensions */
        val statsCardWidth = 80.dp
        val statsCardHeight = 80.dp
        
        /** Card padding */
        val paddingSmall = Spacing.sm
        val paddingMedium = Spacing.md
        val paddingLarge = Spacing.lg
    }
    
    // ========================================================================
    // GLASS EFFECT
    // ========================================================================
    
    object Glass {
        /** Blur radius for glass effect */
        val blurRadiusLight = 20.dp
        val blurRadiusDark = 24.dp
        
        /** Border width */
        val borderWidth = 1.dp
        
        /** Glass card padding */
        val padding = Spacing.md
    }
    
    // ========================================================================
    // SCREEN MARGINS
    // ========================================================================
    
    object Screen {
        /** Horizontal screen padding */
        val horizontalPadding = Spacing.md
        
        /** Vertical screen padding (top) */
        val topPadding = Spacing.md
        
        /** Vertical screen padding (bottom) */
        val bottomPadding = Spacing.lg
        
        /** Maximum content width for tablets */
        val maxContentWidth = 600.dp
        
        /** Maximum content width for large screens */
        val maxContentWidthLarge = 840.dp
    }
    
    // ========================================================================
    // GRID
    // ========================================================================
    
    object Grid {
        /** Base grid unit */
        val unit = 4.dp
        
        /** Column count for phones */
        val columnsPhone = 4
        
        /** Column count for tablets */
        val columnsTablet = 8
        
        /** Column count for large screens */
        val columnsDesktop = 12
        
        /** Gutter width */
        val gutter = Spacing.md
    }
    
    // ========================================================================
    // TOUCH TARGET
    // ========================================================================
    
    object TouchTarget {
        /** Minimum touch target size (Material guidelines) */
        val minimum = 48.dp
        
        /** Recommended touch target size */
        val recommended = 56.dp
    }
    
    // ========================================================================
    // ANIMATION VALUES
    // ========================================================================
    
    object Animation {
        /** Pull to refresh threshold */
        val pullRefreshThreshold = 80.dp
        
        /** Swipe to dismiss threshold */
        val swipeDismissThreshold = 100.dp
        
        /** Drag handle size */
        val dragHandleSize = 24.dp
    }
}

// ============================================================================
// EXTENSION FUNCTIONS
// ============================================================================

/**
 * Multiply Dp by a float value
 */
operator fun Dp.times(multiplier: Float): Dp = (this.value * multiplier).dp

/**
 * Get spacing value based on multiplier of base unit (4dp)
 */
fun gridUnit(multiplier: Int): Dp = (Dimens.Grid.unit.value * multiplier).dp
