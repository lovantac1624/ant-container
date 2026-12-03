package hieu9779.automate.feature.overlay

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import hieu9779.automate.core.domain.executor.ActionExecutor
import hieu9779.automate.core.domain.repository.MacroGroupRepository
import hieu9779.automate.core.domain.repository.MacroRepository
import hieu9779.automate.core.domain.repository.TemplateRepository
import hieu9779.automate.core.domain.executor.MacroEngine
import hieu9779.automate.core.domain.repository.SettingsRepository
import hieu9779.automate.core.ui.service.ComposeOverlayService
import hieu9779.automate.feature.overlay.builder.FloatingBuilderViewModel
import org.koin.android.ext.android.inject
import timber.log.Timber

/**
 * Foreground service that displays a draggable floating button overlay.
 */
class FloatingOverlayService : ComposeOverlayService() {

    override val overlayPrefsName = "capture_overlay_prefs"
    
    private lateinit var overlayManager: FloatingOverlayManager
    
    private val templateRepository: TemplateRepository by inject()
    private val macroRepository: MacroRepository by inject()
    private val macroGroupRepository: MacroGroupRepository by inject()
    private val actionExecutor: ActionExecutor by inject()
    private val macroExecutionEngine: MacroEngine by inject()
    private val settingsRepository: SettingsRepository by inject()
    
    private val notificationManager by lazy { FloatingNotificationManager(this) }
    private val viewFactory by lazy { 
        OverlayViewFactory(this, this, this, this, builderViewModel) 
    }
    private val templateSaver by lazy { TemplateSaver(this, templateRepository, settingsRepository) }
    
    // ViewModels
    private val builderViewModel: FloatingBuilderViewModel by lazy {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return FloatingBuilderViewModel(
                    macroRepository, 
                    actionExecutor, 
                    templateRepository,
                    macroExecutionEngine,
                    settingsRepository,
                    macroGroupRepository
                ) as T
            }
        }
        ViewModelProvider(this, factory)[FloatingBuilderViewModel::class.java]
    }
    
    enum class OverlayMode {
        DEFAULT,    // Floating Button
        BUILDER,    // Vertical Toolbar
        CAPTURE,    // Capture Overlay
        PICKER,     // Coordinate Picker
        REGION_SELECTION, // Region Selection Overlay
        TESTING     // Hidden/Minimal during test
    }
    
    companion object {
        const val ACTION_START_BUILDER = "START_BUILDER"
        const val EXTRA_MACRO_ID = "EXTRA_MACRO_ID"
        
        /**
         * Track if service is currently running.
         * Set to true in onCreate, false in onDestroy.
         */
        @Volatile
        var isRunning: Boolean = false
            private set
        
        fun start(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java)
            context.startForegroundService(intent)
            Timber.d("FloatingOverlayService start requested")
        }
        
        fun startBuilder(context: Context, macroId: String? = null) {
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                action = ACTION_START_BUILDER
                if (macroId != null) {
                    putExtra(EXTRA_MACRO_ID, macroId)
                }
            }
            context.startForegroundService(intent)
        }
        
        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingOverlayService::class.java))
            Timber.d("FloatingOverlayService stop requested")
        }
    }
    
    override fun onServiceCreated() {
        isRunning = true
        Timber.d("FloatingOverlayService created")
        
        overlayManager = FloatingOverlayManager(
            context = this,
            service = this,
            overlayWindowManager = overlayWindowManager,
            viewFactory = viewFactory,
            builderViewModel = builderViewModel,
            actionExecutor = actionExecutor,
            templateSaver = templateSaver,
            scope = serviceScope,
            onStopService = { stopSelf() }
        )
        
        notificationManager.createNotificationChannel()
        // Default start - will be overridden by onStartCommand if action is present
        overlayManager.showFloatingButton()
    }
    
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        Timber.d("FloatingOverlayService onStartCommand: action=${intent?.action}")
        
        if (intent?.action == "STOP_SERVICE") {
            stopSelf()
            ScreenCaptureManager.stopCapture(this)
            return START_NOT_STICKY
        }
        
        if (intent?.action == ACTION_START_BUILDER) {
            val macroId = intent.getStringExtra(EXTRA_MACRO_ID)
            if (macroId != null) {
                builderViewModel.loadMacro(macroId)
            } else {
                builderViewModel.clear()
            }
            overlayManager.showBuilderOverlay()
        } else if (overlayManager.isDefaultMode()) {
             overlayManager.showFloatingButton()
        }
        
        // Start as foreground service with notification
        val notification = notificationManager.createNotification()
        startForeground(FloatingNotificationManager.NOTIFICATION_ID, notification)
        
        // Restart service if killed by system
        return START_STICKY
    }
    
    override fun onServiceDestroyed() {
        isRunning = false
        Timber.d("FloatingOverlayService destroyed")
        overlayManager.onDestroy()
    }
    
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Timber.d("Configuration changed: orientation=${newConfig.orientation}")
        // Notify the overlay manager so it can recreate any orientation-sensitive views
        // (e.g. the coordinate picker, which must reflect the new landscape/portrait layout).
        overlayManager.onConfigurationChanged(newConfig)
    }
}
