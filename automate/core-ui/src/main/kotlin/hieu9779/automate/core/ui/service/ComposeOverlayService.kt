package hieu9779.automate.core.ui.service

import android.app.Service
import android.os.IBinder
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import hieu9779.automate.core.ui.window.OverlayWindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Base class for overlay services that need to display Compose UI.
 * 
 * Provides:
 * - Lifecycle management (LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner)
 * - OverlayWindowManager setup
 * - Service-scoped CoroutineScope
 * 
 * Usage:
 * ```kotlin
 * class MyOverlayService : ComposeOverlayService() {
 *     override val overlayPrefsName = "my_overlay_prefs"
 *     
 *     override fun onServiceCreated() {
 *         // Setup your overlay views here
 *     }
 *     
 *     override fun onServiceDestroyed() {
 *         // Cleanup resources
 *     }
 * }
 * ```
 */
abstract class ComposeOverlayService : Service(), 
    LifecycleOwner, 
    ViewModelStoreOwner, 
    SavedStateRegistryOwner {

    /**
     * Preferences name for storing overlay window position.
     * Override in subclass.
     */
    protected abstract val overlayPrefsName: String

    /**
     * OverlayWindowManager instance for managing overlay window.
     * Available after onCreate().
     */
    protected lateinit var overlayWindowManager: OverlayWindowManager
        private set

    /**
     * Service-scoped CoroutineScope. Cancelled automatically in onDestroy().
     */
    protected val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Lifecycle management for Compose
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    override fun onCreate() {
        super.onCreate()
        
        // Initialize lifecycle
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        
        // Initialize window manager
        val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        overlayWindowManager = OverlayWindowManager(this, windowManager, overlayPrefsName)
        
        onServiceCreated()
    }

    override fun onStartCommand(intent: android.content.Intent?, flags: Int, startId: Int): Int {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onBind(intent: android.content.Intent?): IBinder? = null

    override fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        overlayWindowManager.removeView()
        serviceScope.cancel()
        onServiceDestroyed()
        super.onDestroy()
    }

    /**
     * Called after onCreate() lifecycle setup is complete.
     * Override to setup overlay views and start notification.
     */
    protected abstract fun onServiceCreated()

    /**
     * Called before onDestroy() completes.
     * Override to cleanup additional resources.
     */
    protected open fun onServiceDestroyed() {}
}
