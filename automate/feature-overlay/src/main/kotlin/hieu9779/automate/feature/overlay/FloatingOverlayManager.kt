package hieu9779.automate.feature.overlay

import android.app.Service
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.View
import android.widget.Toast
import hieu9779.automate.core.domain.executor.ActionExecutor
import hieu9779.automate.core.ui.util.ScreenSizeUtils
import hieu9779.automate.core.ui.window.OverlayWindowManager
import hieu9779.automate.feature.overlay.builder.FloatingBuilderViewModel
import hieu9779.automate.feature.overlay.builder.PickTarget
import hieu9779.automate.feature.overlay.picker.PickerMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber
import hieu9779.automate.core.domain.executor.ConditionEvaluator
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

import kotlinx.coroutines.delay

class FloatingOverlayManager(
    private val context: Context,
    private val service: Service,
    private val overlayWindowManager: OverlayWindowManager,
    private val viewFactory: OverlayViewFactory,
    private val builderViewModel: FloatingBuilderViewModel,
    private val actionExecutor: ActionExecutor,
    private val templateSaver: TemplateSaver,
    private val scope: CoroutineScope,
    private val onStopService: () -> Unit
) : KoinComponent {

    private val conditionEvaluator: ConditionEvaluator by inject()

    private var floatingView: View? = null
    private var captureView: View? = null
    private var builderView: View? = null
    private var pickerView: View? = null
    
    private var currentMode = FloatingOverlayService.OverlayMode.DEFAULT

    fun showFloatingButton() {
        overlayWindowManager.removeView()
        currentMode = FloatingOverlayService.OverlayMode.DEFAULT
        
        floatingView = viewFactory.createFloatingButtonView()
        val trashView = viewFactory.createTrashView()
        val trashIcon = trashView.findViewById<View>(R.id.trash_icon)
        overlayWindowManager.setTrashView(trashView, trashIcon)
        
        overlayWindowManager.setFullScreen(false)
        overlayWindowManager.addView(floatingView!!)
        
        overlayWindowManager.makeDraggable(
            view = floatingView!!,
            onClick = { onFloatingButtonClick() },
            onDismiss = {
                onStopService()
                ScreenCaptureManager.stopCapture(context)
            }
        )
    }

    fun showBuilderOverlay() {
        Timber.d("Showing builder overlay")
        overlayWindowManager.removeView()
        currentMode = FloatingOverlayService.OverlayMode.BUILDER
        
        floatingView = viewFactory.createBuilderView(
            overlayWindowManager = overlayWindowManager,
            onCloseClick = {
                Timber.d("Builder overlay close clicked")
                onStopService()
                ScreenCaptureManager.stopCapture(context)
            },
            onTestAction = { actionItem, view ->
                view.visibility = View.INVISIBLE
                scope.launch {
                    try {
                        // Retry mechanism: delay 100ms and retry 5 times
                        var conditionsMet = false
                        for (i in 1..5) {
                            delay(100)
                            conditionsMet = if (actionItem.action.conditions.isNotEmpty()) {
                                actionItem.action.conditions.all { condition ->
                                    conditionEvaluator.evaluate(condition)
                                }
                            } else {
                                true
                            }
                            if (conditionsMet) break
                        }

                        if (!conditionsMet) {
                            Toast.makeText(context, "Conditions not met", Toast.LENGTH_SHORT).show()
                            return@launch
                        }

                        val result = actionExecutor.executeAction(actionItem.action)
                        if (result is hieu9779.automate.core.domain.model.ActionResult.Failure) {
                            Toast.makeText(context, "Action failed: ${result.error}", Toast.LENGTH_SHORT).show()
                        } else if (result is hieu9779.automate.core.domain.model.ActionResult.TemplateNotFound) {
                            Toast.makeText(context, "Template not found", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "Failed to execute test action")
                        Toast.makeText(context, "Test failed: ${e.message}", Toast.LENGTH_SHORT).show()
                    } finally {
                        view.visibility = View.VISIBLE
                    }
                }
            },
            onPickLocation = { target ->
                builderViewModel.setPickTarget(target)
                val coords = builderViewModel.getCurrentActionCoordinates()
                val mode = if (target == PickTarget.SWIPE_PATH) PickerMode.SWIPE else PickerMode.SINGLE
                showPickerOverlay(mode, coords.first, coords.second, coords.third, coords.fourth) { x1, y1, x2, y2 ->
                    builderViewModel.updatePickedCoordinates(x1, y1, x2, y2)
                }
            },
            onPickRegion = { onResult ->
                hideAndCapture { bitmap ->
                    showRegionSelectionOverlay(bitmap, onResult)
                }
            },
            onCaptureForSwipePath = { onResult ->
                hideAndCapture { bitmap ->
                    // Make the builder overlay visible again before delivering the bitmap.
                    // SwipePathCanvas will be shown as a Compose overlay inside the same view,
                    // so we need the view back first.
                    floatingView?.visibility = View.VISIBLE
                    onResult(bitmap)
                }
            },
            onCaptureClick = { view ->
                view.visibility = View.INVISIBLE
                builderViewModel.setWaitingForTemplate(true)
                
                view.postDelayed({
                    captureScreenshot(
                        onSuccess = { bitmap ->
                            showCaptureOverlay(bitmap)
                        },
                        onError = {
                            view.visibility = View.VISIBLE
                            builderViewModel.setWaitingForTemplate(false)
                        }
                    )
                }, 100)
            }
        )
        
        overlayWindowManager.setFullScreen(false)
        overlayWindowManager.addView(floatingView!!, isCentered = true)
        overlayWindowManager.setLayoutNoLimits(false)
        Timber.d("Builder overlay added to window manager")
    }

    private fun showPickerOverlay(
        mode: PickerMode, 
        initialX1: Int = 0, 
        initialY1: Int = 0, 
        initialX2: Int? = null, 
        initialY2: Int? = null, 
        onResult: (Int, Int, Int?, Int?) -> Unit
    ) {
        overlayWindowManager.removeView()
        currentMode = FloatingOverlayService.OverlayMode.PICKER
        
        pickerView = viewFactory.createPickerView(
            mode = mode,
            initialX1 = initialX1,
            initialY1 = initialY1,
            initialX2 = initialX2,
            initialY2 = initialY2,
            onResult = { x1, y1, x2, y2 ->
                val (mx1, my1) = ScreenSizeUtils.mapOverlayPointToTarget(x1, y1, context)
                val (mx2, my2) = if (x2 != null && y2 != null) {
                    ScreenSizeUtils.mapOverlayPointToTarget(x2, y2, context)
                } else {
                    null to null
                }
                onResult(mx1, my1, mx2, my2)
                showBuilderOverlay()
            },
            onCancel = {
                showBuilderOverlay()
            }
        )
        
        overlayWindowManager.addView(pickerView!!, isCentered = false)
        overlayWindowManager.setFullScreen(true)
    }

    private fun showCaptureOverlay(bitmap: Bitmap) {
        overlayWindowManager.removeView()
        currentMode = FloatingOverlayService.OverlayMode.CAPTURE
        
        captureView = viewFactory.createCaptureView(
            bitmap = bitmap,
            onConfirm = { croppedBitmap, rect ->
                templateSaver.saveTemplate(
                    scope = scope,
                    bitmap = croppedBitmap,
                    roi = rect,
                    onSuccess = { template ->
                        Toast.makeText(context, "Template saved!", Toast.LENGTH_SHORT).show()
                        if (builderViewModel.isWaitingForTemplate) {
                            builderViewModel.onTemplateCaptured(template)
                            showBuilderOverlay()
                        } else {
                            showFloatingButton()
                        }
                    },
                    onError = { error ->
                        Timber.e(error, "Failed to save template")
                        Toast.makeText(context, "Failed to save template", Toast.LENGTH_SHORT).show()
                        if (builderViewModel.isWaitingForTemplate) {
                            showBuilderOverlay()
                        } else {
                            showFloatingButton()
                        }
                    }
                )
            },
            onCancel = {
                if (builderViewModel.isWaitingForTemplate) {
                    builderViewModel.setWaitingForTemplate(false)
                    showBuilderOverlay()
                } else {
                    showFloatingButton()
                }
            }
        )
        
        // addView first (creates overlayParams), then setFullScreen (updates params to MATCH_PARENT).
        // setFullScreen before addView is a no-op because overlayParams is null after removeView().
        overlayWindowManager.addView(captureView!!)
        overlayWindowManager.setFullScreen(true)
    }

    private fun showRegionSelectionOverlay(bitmap: Bitmap, onResult: (Rect) -> Unit) {
        overlayWindowManager.removeView()
        currentMode = FloatingOverlayService.OverlayMode.REGION_SELECTION
        
        captureView = viewFactory.createCaptureView(
            bitmap = bitmap,
            onConfirm = { _, rect ->
                // Scale rect from Bitmap coords to Screen coords
                // This ensures the saved region is resolution-independent (relative to screen size)
                // and matches what GestureActionExecutor expects.
                val screenSize = ScreenSizeUtils.getRealScreenSize(context)
                val screenWidth = screenSize.x
                val screenHeight = screenSize.y
                
                val scaleX = screenWidth.toFloat() / bitmap.width
                val scaleY = screenHeight.toFloat() / bitmap.height
                
                val screenRect = Rect(
                    (rect.left * scaleX).toInt(),
                    (rect.top * scaleY).toInt(),
                    (rect.right * scaleX).toInt(),
                    (rect.bottom * scaleY).toInt()
                )

                onResult(screenRect)
                showBuilderOverlay()
            },
            onCancel = {
                showBuilderOverlay()
            }
        )
        
        // addView first (creates overlayParams), then setFullScreen (updates params to MATCH_PARENT).
        overlayWindowManager.addView(captureView!!)
        overlayWindowManager.setFullScreen(true)
    }

    private fun onFloatingButtonClick() {
        hideAndCapture { bitmap ->
            showCaptureOverlay(bitmap)
        }
    }

    private fun hideAndCapture(onCapture: (Bitmap) -> Unit) {
        if (!ScreenCaptureManager.isCaptureActive()) {
            Toast.makeText(context, "Screen capture not active. Please enable it in app.", Toast.LENGTH_LONG).show()
            return
        }
        
        floatingView?.visibility = View.INVISIBLE
        
        floatingView?.postDelayed({
            captureScreenshot(
                onSuccess = onCapture,
                onError = {
                    floatingView?.visibility = View.VISIBLE
                }
            )
        }, 100)
    }

    private fun captureScreenshot(onSuccess: (Bitmap) -> Unit, onError: () -> Unit) {
        try {
            if (!ScreenCaptureManager.isCaptureActive()) {
                Toast.makeText(context, "Screen capture service not active", Toast.LENGTH_SHORT).show()
                onError()
                return
            }
            
            ScreenCaptureManager.captureScreenshot { bitmap ->
                if (bitmap != null) {
                    onSuccess(bitmap)
                } else {
                    Toast.makeText(context, "Failed to capture screenshot", Toast.LENGTH_SHORT).show()
                    onError()
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to capture screenshot")
            Toast.makeText(context, "Capture failed: ${e.message}", Toast.LENGTH_SHORT).show()
            onError()
        }
    }
    
    fun onDestroy() {
        overlayWindowManager.removeView()
    }

    /**
     * Called when device orientation changes.
     * If the coordinate picker is currently shown, recreate it so the new Compose
     * composition gets the correct landscape/portrait window constraints and
     * View.getLocationOnScreen() returns the updated window offset.
     */
    fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        when (currentMode) {
            FloatingOverlayService.OverlayMode.BUILDER -> {
                // Re-apply centered layout so the builder card stays centred in the new
                // orientation. The Compose tree recomposes automatically with the updated
                // screen dimensions; we just need to push the stale window params update.
                Timber.d("Overlay=BUILDER during orientation change – refreshing window layout")
                overlayWindowManager.setCentered(true)
            }
            FloatingOverlayService.OverlayMode.PICKER -> {
                Timber.d("Overlay=PICKER during orientation change – recreating picker view")
                // The picker's BoxWithConstraints will re-read correct landscape/portrait
                // dimensions. We force a view recreation by removing and re-adding the view.
                pickerView?.let { view ->
                    overlayWindowManager.removeView()
                    overlayWindowManager.addView(view, isCentered = false)
                    overlayWindowManager.setFullScreen(true)
                }
            }
            else -> { /* no special handling needed for DEFAULT, CAPTURE, TESTING modes */ }
        }
    }

    fun isDefaultMode() = currentMode == FloatingOverlayService.OverlayMode.DEFAULT
}
