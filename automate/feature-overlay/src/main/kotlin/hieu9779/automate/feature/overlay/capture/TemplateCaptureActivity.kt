package hieu9779.automate.feature.overlay.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import hieu9779.automate.core.ui.theme.AutoMateTheme
import hieu9779.automate.feature.overlay.ScreenCaptureManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.viewModel
import timber.log.Timber

/**
 * Fullscreen activity for template capture with crop selection.
 * 
 * Flow:
 * 1. Request screenshot from ScreenCaptureService (onCreate)
 * 2. Display screenshot with CropOverlayView
 * 3. User selects crop region with handles
 * 4. User confirms → Name dialog appears
 * 5. User saves → Template saved to database/storage
 * 6. Activity finishes with RESULT_OK
 * 
 * IMPORTANT: ScreenCaptureService must be running before launching this activity.
 */
class TemplateCaptureActivity : ComponentActivity() {
    
    private val viewModel: TemplateCaptureViewModel by viewModel()
    
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            Timber.d("Permission granted, starting service")
            ScreenCaptureManager.startCapture(this, result.resultCode, result.data)
            // Delay slightly to allow service to start
            lifecycleScope.launch {
                delay(500) // Wait for service to initialize
                requestScreenshot()
            }
        } else {
            Timber.w("Permission denied")
            finish()
        }
    }
    
    companion object {
        /**
         * Launch TemplateCaptureActivity.
         * 
         * IMPORTANT: Must have ScreenCaptureService running before calling.
         * If service not running, captureScreenshot() callback won't fire.
         */
        fun start(context: Context) {
            val intent = Intent(context, TemplateCaptureActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or 
                       Intent.FLAG_ACTIVITY_CLEAR_TOP or
                       Intent.FLAG_ACTIVITY_NO_ANIMATION
            }
            context.startActivity(intent)
            Timber.d("TemplateCaptureActivity start requested")
        }
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Enable fullscreen (hide status bar, navigation bar)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Make window transparent to see underlying app
        window.setBackgroundDrawableResource(android.R.color.transparent)
        
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = 
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        
        Timber.d("TemplateCaptureActivity created")
        
        if (ScreenCaptureManager.isCaptureActive()) {
            requestScreenshot()
        } else {
            Timber.d("Service not active, requesting permission")
            ScreenCaptureManager.requestPermission(this, permissionLauncher)
        }
        
        setContent {
            AutoMateTheme {
                TemplateCaptureScreen(
                    viewModel = viewModel,
                    onCancel = { 
                        Timber.d("Capture cancelled")
                        finish() 
                    },
                    onSave = { templateId ->
                        Timber.d("Template saved: $templateId")
                        setResult(Activity.RESULT_OK)
                        finish()
                    }
                )
            }
        }
    }

    private fun requestScreenshot() {
        Timber.d("Requesting screenshot")
        ScreenCaptureManager.captureScreenshot { bitmap ->
            if (bitmap != null) {
                Timber.d("Screenshot captured: ${bitmap.width}x${bitmap.height}")
                viewModel.setScreenshot(bitmap)
            } else {
                Timber.e("Failed to capture screenshot")
                Toast.makeText(this, "Failed to capture screenshot", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }
}
