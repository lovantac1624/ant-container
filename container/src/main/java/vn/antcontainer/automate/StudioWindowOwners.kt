package vn.antcontainer.automate

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner

/**
 * Lifecycle / saved-state / view-model owners for a ComposeView hosted
 * OUTSIDE an activity's setContent — here, inside a Virtual Display
 * window (a WindowManager overlay) or the plain-Activity fullscreen
 * surface, neither of which installs the androidx view-tree owners
 * Compose needs (rememberNavController and koinViewModel() both look
 * them up). The hosting [AutoMateStudioWindow] sets this object on its
 * ComposeView AND on the host layout's root view (Compose's
 * window-recomposer lookup resolves the owner at the root view, not at
 * the ComposeView) via the ViewTree* setters and drives the lifecycle:
 *
 *   create()  -> INITIALIZED -> CREATED (saved state restored, empty)
 *   resume()  -> RESUMED while the Studio window is open
 *   pause()   -> back to CREATED while it is closed (views stay attached,
 *                so the composition — and the Studio's nav state — survives)
 *   destroy() -> DESTROYED + view-model store cleared; terminal.
 */
class StudioWindowOwners : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry

    private val savedStateController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    override val viewModelStore: ViewModelStore = ViewModelStore()

    private var restored = false
    private var destroyed = false

    fun create() {
        if (destroyed || restored) return
        // No saved bundle is carried across opens: each Studio window
        // session restores from null, but the registry must still be
        // restored before CREATED or rememberSaveable/NavController break.
        savedStateController.performRestore(null)
        restored = true
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun resume() {
        if (destroyed) return
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun pause() {
        if (destroyed) return
        if (lifecycleRegistry.currentState == Lifecycle.State.RESUMED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        if (lifecycleRegistry.currentState == Lifecycle.State.STARTED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}
