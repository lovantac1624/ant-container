package hieu9779.automate.feature.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import hieu9779.automate.core.ui.window.OverlayWindowManager
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import hieu9779.automate.feature.overlay.builder.FloatingBuilderContent
import hieu9779.automate.feature.overlay.builder.FloatingBuilderViewModel
import hieu9779.automate.feature.overlay.builder.PickTarget
import hieu9779.automate.feature.overlay.capture.CaptureOverlayView
import hieu9779.automate.feature.overlay.picker.PickerContent
import hieu9779.automate.feature.overlay.picker.PickerMode

class OverlayViewFactory(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val viewModelStoreOwner: ViewModelStoreOwner,
    private val savedStateRegistryOwner: SavedStateRegistryOwner,
    private val builderViewModel: FloatingBuilderViewModel
) {

    fun createFloatingButtonView(): View {
        return LayoutInflater.from(context)
            .inflate(R.layout.floating_button_layout, null)
    }

    fun createTrashView(): View {
        return LayoutInflater.from(context)
            .inflate(R.layout.trash_overlay_layout, null)
    }

    /**
     * Creates a ComposeView optimized for overlay rendering.
     * 
     * Optimizations applied:
     * - Hardware acceleration already set in OverlayWindowManager flags
     * - setLayerType(View.LAYER_TYPE_HARDWARE) for GPU rendering
     * - Composition strategy set to DisposeOnDetachedFromWindowOrReleasedFromPool
     */
    private inline fun createOptimizedComposeView(
        crossinline content: @Composable (View) -> Unit
    ): ComposeView {
        return ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(viewModelStoreOwner)
            setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
            
            // Enable hardware acceleration for smoother rendering in overlay
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            
            setContent {
                content(this@apply)
            }
        }
    }

    fun createBuilderView(
        overlayWindowManager: OverlayWindowManager,
        onCloseClick: () -> Unit,
        onTestAction: (BuilderActionItem, View) -> Unit,
        onPickLocation: (PickTarget) -> Unit,
        onPickRegion: ((Rect) -> Unit) -> Unit,
        onCaptureForSwipePath: ((android.graphics.Bitmap?) -> Unit) -> Unit,
        onCaptureClick: (View) -> Unit
    ): View {
        return createOptimizedComposeView { view ->
            FloatingBuilderContent(
                viewModel = builderViewModel,
                onCloseClick = onCloseClick,
                onDrag = { x, y ->
                    overlayWindowManager.move(x.toInt(), y.toInt())
                },
                onFocusChange = { isFocused ->
                    overlayWindowManager.setInputMode(isFocused)
                },
                onTestAction = { actionItem ->
                    onTestAction(actionItem, view)
                },
                onExpandChange = { isExpanded ->
                    overlayWindowManager.setCentered(isExpanded)
                },
                onPickLocation = onPickLocation,
                onPickRegion = onPickRegion,
                onCaptureForSwipePath = onCaptureForSwipePath,
                onCaptureClick = {
                    onCaptureClick(view)
                }
            )
        }
    }

    fun createCaptureView(
        bitmap: Bitmap,
        onConfirm: (Bitmap, Rect) -> Unit,
        onCancel: () -> Unit
    ): View {
        return createOptimizedComposeView {
            val quickCaptureSize by builderViewModel.quickCaptureSize.collectAsState()
            
            CaptureOverlayView(
                screenshot = bitmap,
                quickCaptureSize = quickCaptureSize,
                onConfirm = onConfirm,
                onCancel = onCancel
            )
        }
    }

    fun createPickerView(
        mode: PickerMode,
        initialX1: Int,
        initialY1: Int,
        initialX2: Int?,
        initialY2: Int?,
        onResult: (Int, Int, Int?, Int?) -> Unit,
        onCancel: () -> Unit
    ): View {
        return createOptimizedComposeView {
            PickerContent(
                mode = mode,
                initialX1 = initialX1,
                initialY1 = initialY1,
                initialX2 = initialX2,
                initialY2 = initialY2,
                onConfirm = onResult,
                onCancel = onCancel
            )
        }
    }
}
