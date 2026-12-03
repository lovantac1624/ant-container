package hieu9779.automate.core.ui.util

import android.app.Activity
import android.content.res.Configuration
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

/**
 * Tablet and responsive layout utilities for AutoMate.
 * Provides adaptive layouts based on screen size and orientation.
 */

// region Window Size Classes (Material 3 guidelines)

/**
 * Window size class following Material 3 guidelines.
 * - Compact: < 600dp (phones)
 * - Medium: 600-840dp (small tablets, large phones landscape)
 * - Expanded: >= 840dp (tablets, desktop)
 */
enum class WindowSizeClass {
    COMPACT,
    MEDIUM,
    EXPANDED
}

/**
 * Device orientation.
 */
enum class DeviceOrientation {
    PORTRAIT,
    LANDSCAPE
}

// endregion

// region Window Info

@Composable
fun rememberWindowInfo(): WindowInfo {
    val configuration = LocalConfiguration.current
    
    return WindowInfo(
        screenWidthDp = configuration.screenWidthDp.dp,
        screenHeightDp = configuration.screenHeightDp.dp,
        screenWidthPx = configuration.screenWidthDp,
        screenHeightPx = configuration.screenHeightDp,
        orientation = if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            DeviceOrientation.LANDSCAPE
        } else {
            DeviceOrientation.PORTRAIT
        }
    )
}

data class WindowInfo(
    val screenWidthDp: Dp,
    val screenHeightDp: Dp,
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val orientation: DeviceOrientation = DeviceOrientation.PORTRAIT
) {
    val widthSizeClass: WindowSizeClass
        get() = when {
            screenWidthDp < 600.dp -> WindowSizeClass.COMPACT
            screenWidthDp < 840.dp -> WindowSizeClass.MEDIUM
            else -> WindowSizeClass.EXPANDED
        }
    
    val heightSizeClass: WindowSizeClass
        get() = when {
            screenHeightDp < 480.dp -> WindowSizeClass.COMPACT
            screenHeightDp < 900.dp -> WindowSizeClass.MEDIUM
            else -> WindowSizeClass.EXPANDED
        }
    
    val isCompact: Boolean
        get() = widthSizeClass == WindowSizeClass.COMPACT
    
    val isMedium: Boolean
        get() = widthSizeClass == WindowSizeClass.MEDIUM
    
    val isExpanded: Boolean
        get() = widthSizeClass == WindowSizeClass.EXPANDED
    
    val isTablet: Boolean
        get() = screenWidthDp >= 600.dp
    
    val isLandscape: Boolean
        get() = orientation == DeviceOrientation.LANDSCAPE
    
    val isPortrait: Boolean
        get() = orientation == DeviceOrientation.PORTRAIT
    
    /**
     * Grid columns for gallery/template grids.
     */
    val gridColumns: Int
        get() = when {
            isExpanded && isLandscape -> 5
            isExpanded -> 4
            isMedium && isLandscape -> 4
            isMedium -> 3
            isLandscape -> 3
            else -> 2
        }
    
    /**
     * List columns for macro list.
     */
    val listColumns: Int
        get() = when {
            isExpanded -> 2
            isMedium && isLandscape -> 2
            else -> 1
        }
    
    /**
     * Content max width for readability.
     */
    val contentMaxWidth: Dp
        get() = when {
            isExpanded -> 1200.dp
            isMedium -> 840.dp
            else -> Dp.Unspecified
        }
    
    /**
     * Horizontal content padding.
     */
    val horizontalPadding: Dp
        get() = when {
            isExpanded -> 32.dp
            isMedium -> 24.dp
            else -> 16.dp
        }
    
    /**
     * Whether to show navigation rail instead of bottom bar.
     */
    val useNavigationRail: Boolean
        get() = isTablet && isLandscape
    
    /**
     * Whether to show permanent navigation drawer.
     */
    val usePermanentDrawer: Boolean
        get() = isExpanded && isLandscape
}

// endregion

// region Adaptive Layout Composables

/**
 * Composable that provides different layouts based on window size.
 */
@Composable
fun <T> AdaptiveLayout(
    compact: @Composable () -> T,
    medium: @Composable () -> T = compact,
    expanded: @Composable () -> T = medium
): T {
    val windowInfo = rememberWindowInfo()
    
    return when (windowInfo.widthSizeClass) {
        WindowSizeClass.EXPANDED -> expanded()
        WindowSizeClass.MEDIUM -> medium()
        WindowSizeClass.COMPACT -> compact()
    }
}

/**
 * Composable that provides window info to its content.
 */
@Composable
fun ResponsiveContainer(
    modifier: Modifier = Modifier,
    content: @Composable (WindowInfo) -> Unit
) {
    val windowInfo = rememberWindowInfo()
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        content(windowInfo)
    }
}

/**
 * Two-pane layout for tablets in landscape.
 */
@Composable
fun TwoPaneLayout(
    modifier: Modifier = Modifier,
    listPane: @Composable () -> Unit,
    detailPane: @Composable () -> Unit,
    listPaneWeight: Float = 0.4f
) {
    val windowInfo = rememberWindowInfo()
    
    if (windowInfo.usePermanentDrawer || (windowInfo.isTablet && windowInfo.isLandscape)) {
        androidx.compose.foundation.layout.Row(modifier = modifier.fillMaxSize()) {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.weight(listPaneWeight)
            ) {
                listPane()
            }
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.weight(1f - listPaneWeight)
            ) {
                detailPane()
            }
        }
    } else {
        // Single pane - show list only, detail navigates
        listPane()
    }
}

// endregion

// region Adaptive Values

/**
 * Returns adaptive padding values based on screen size.
 */
@Composable
fun adaptivePadding(): PaddingValues {
    val windowInfo = rememberWindowInfo()
    return PaddingValues(horizontal = windowInfo.horizontalPadding)
}

/**
 * Returns adaptive corner radius based on screen size.
 */
@Composable
fun adaptiveCornerRadius(): Dp {
    val windowInfo = rememberWindowInfo()
    return when {
        windowInfo.isExpanded -> 20.dp
        windowInfo.isMedium -> 16.dp
        else -> 12.dp
    }
}

/**
 * Returns adaptive card elevation based on screen size.
 */
@Composable
fun adaptiveElevation(): Dp {
    val windowInfo = rememberWindowInfo()
    return when {
        windowInfo.isExpanded -> 8.dp
        windowInfo.isMedium -> 6.dp
        else -> 4.dp
    }
}

/**
 * Returns adaptive icon size based on screen size.
 */
@Composable
fun adaptiveIconSize(): Dp {
    val windowInfo = rememberWindowInfo()
    return when {
        windowInfo.isExpanded -> 28.dp
        windowInfo.isMedium -> 26.dp
        else -> 24.dp
    }
}

/**
 * Returns adaptive spacing based on screen size.
 */
@Composable
fun adaptiveSpacing(): Dp {
    val windowInfo = rememberWindowInfo()
    return when {
        windowInfo.isExpanded -> 24.dp
        windowInfo.isMedium -> 20.dp
        else -> 16.dp
    }
}

// endregion

// region Dimension Helpers

/**
 * Provides responsive dimension values.
 */
object ResponsiveDimens {
    /**
     * Card width for grid layouts.
     */
    @Composable
    fun cardWidth(): Dp {
        val windowInfo = rememberWindowInfo()
        return when {
            windowInfo.isExpanded -> 280.dp
            windowInfo.isMedium -> 240.dp
            else -> 160.dp
        }
    }
    
    /**
     * Bottom sheet peek height.
     */
    @Composable
    fun bottomSheetPeekHeight(): Dp {
        val windowInfo = rememberWindowInfo()
        return when {
            windowInfo.isExpanded -> 400.dp
            windowInfo.isMedium -> 320.dp
            else -> 256.dp
        }
    }
    
    /**
     * Dialog width.
     */
    @Composable
    fun dialogWidth(): Dp {
        val windowInfo = rememberWindowInfo()
        return when {
            windowInfo.isExpanded -> 560.dp
            windowInfo.isMedium -> 480.dp
            else -> Dp.Unspecified // Full width minus padding
        }
    }
    
    /**
     * Navigation rail width.
     */
    val navigationRailWidth: Dp = 80.dp
    
    /**
     * Navigation drawer width.
     */
    val navigationDrawerWidth: Dp = 360.dp
}

// endregion

// region Preview Helpers

/**
 * Device configurations for previews.
 */
object DevicePreviewConfigs {
    const val PHONE_PORTRAIT = "spec:width=411dp,height=891dp,dpi=420"
    const val PHONE_LANDSCAPE = "spec:width=891dp,height=411dp,dpi=420"
    const val TABLET_PORTRAIT = "spec:width=800dp,height=1280dp,dpi=240"
    const val TABLET_LANDSCAPE = "spec:width=1280dp,height=800dp,dpi=240"
    const val FOLDABLE_UNFOLDED = "spec:width=673dp,height=841dp,dpi=420"
    const val DESKTOP = "spec:width=1920dp,height=1080dp,dpi=160"
}

// endregion

// region Foldable Device Support

/**
 * Device posture states for foldable devices.
 */
enum class DevicePosture {
    /** Normal flat phone/tablet posture. */
    NORMAL,
    /** Device is half-opened like a book (vertical fold). */
    BOOK_MODE,
    /** Device is half-opened like a laptop (horizontal fold). */
    TABLE_TOP
}

/**
 * Information about the current fold state of a foldable device.
 */
data class FoldableInfo(
    val posture: DevicePosture = DevicePosture.NORMAL,
    val isFolded: Boolean = false,
    val hingeBounds: androidx.compose.ui.geometry.Rect? = null,
    val isHingeVertical: Boolean = false
) {
    /** Whether the device supports folding (is a foldable). */
    val isFoldableDevice: Boolean
        get() = posture != DevicePosture.NORMAL

    /** Whether dual-pane layout should be used. */
    val shouldUseDualPane: Boolean
        get() = posture == DevicePosture.BOOK_MODE
}

/**
 * Remembers the current foldable device info.
 * Returns [FoldableInfo] with posture, hinge bounds, etc.
 *
 * Uses [WindowInfoTracker] to detect folding features on Samsung Fold, etc.
 */
@Composable
fun rememberFoldableInfo(): FoldableInfo {
    val context = LocalContext.current
    val activity = context as? Activity ?: return FoldableInfo()

    val windowInfoTracker = remember(activity) {
        WindowInfoTracker.getOrCreate(activity)
    }

    val layoutInfo by windowInfoTracker.windowLayoutInfo(activity)
        .collectAsState(initial = null)

    val foldingFeature = layoutInfo?.displayFeatures
        ?.filterIsInstance<FoldingFeature>()
        ?.firstOrNull()

    return if (foldingFeature != null) {
        val posture = when {
            foldingFeature.state == FoldingFeature.State.HALF_OPENED &&
                    foldingFeature.orientation == FoldingFeature.Orientation.VERTICAL ->
                DevicePosture.BOOK_MODE

            foldingFeature.state == FoldingFeature.State.HALF_OPENED &&
                    foldingFeature.orientation == FoldingFeature.Orientation.HORIZONTAL ->
                DevicePosture.TABLE_TOP

            else -> DevicePosture.NORMAL
        }

        val bounds = foldingFeature.bounds
        FoldableInfo(
            posture = posture,
            isFolded = foldingFeature.state == FoldingFeature.State.FLAT,
            hingeBounds = androidx.compose.ui.geometry.Rect(
                left = bounds.left.toFloat(),
                top = bounds.top.toFloat(),
                right = bounds.right.toFloat(),
                bottom = bounds.bottom.toFloat()
            ),
            isHingeVertical = foldingFeature.orientation == FoldingFeature.Orientation.VERTICAL
        )
    } else {
        FoldableInfo()
    }
}

/**
 * Layout that adapts to foldable device posture.
 *
 * On Samsung Fold in book mode (half-opened), shows dual pane.
 * On table-top mode, adjusts content vertically.
 * On normal devices, shows single pane.
 *
 * @param listContent The list/primary content pane
 * @param detailContent The detail/secondary content pane
 * @param listPaneWeight Weight of the list pane in dual-pane mode
 */
@Composable
fun FoldableAwareLayout(
    modifier: Modifier = Modifier,
    listContent: @Composable () -> Unit,
    detailContent: @Composable () -> Unit,
    listPaneWeight: Float = 0.4f
) {
    val foldableInfo = rememberFoldableInfo()
    val windowInfo = rememberWindowInfo()

    when {
        // Foldable in book mode → always dual pane
        foldableInfo.shouldUseDualPane -> {
            TwoPaneLayout(
                modifier = modifier,
                listPane = listContent,
                detailPane = detailContent,
                listPaneWeight = listPaneWeight
            )
        }
        // Large tablet in landscape → also dual pane
        windowInfo.isExpanded && windowInfo.isLandscape -> {
            TwoPaneLayout(
                modifier = modifier,
                listPane = listContent,
                detailPane = detailContent,
                listPaneWeight = listPaneWeight
            )
        }
        // Default → single pane
        else -> {
            listContent()
        }
    }
}

// endregion
