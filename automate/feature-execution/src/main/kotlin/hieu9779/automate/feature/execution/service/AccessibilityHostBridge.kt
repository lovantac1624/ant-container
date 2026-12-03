package hieu9779.automate.feature.execution.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * Shared bridge connecting Ant Container's single [AccessibilityService] (`AntAutoClickService`)
 * to AutoMate's gesture dispatcher and monitors without registering a duplicate service.
 */
object AccessibilityHostBridge {

    @Volatile
    private var service: AccessibilityService? = null

    private val _connectionState = MutableStateFlow(false)

    @Volatile
    var serviceClassName: String = "vn.antcontainer.AntAutoClickService"

    @JvmStatic
    fun onServiceConnected(svc: AccessibilityService) {
        service = svc
        serviceClassName = svc::class.java.name
        _connectionState.value = true
    }

    @JvmStatic
    fun onServiceDisconnected(svc: AccessibilityService) {
        if (service === svc) {
            service = null
            _connectionState.value = false
        }
    }

    fun getInstance(): AccessibilityService? = service

    fun isConnected(): Boolean = service != null

    fun getConnectionState(): StateFlow<Boolean> = _connectionState.asStateFlow()

    suspend fun dispatchGestureSuspend(
        svc: AccessibilityService,
        gesture: GestureDescription
    ): Boolean {
        return suspendCoroutine { continuation ->
            val callback = object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    Timber.d("Gesture completed successfully")
                    continuation.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    Timber.w("Gesture cancelled")
                    continuation.resume(false)
                }
            }

            val dispatched = svc.dispatchGesture(gesture, callback, null)
            if (!dispatched) {
                Timber.e("Failed to dispatch gesture")
                continuation.resume(false)
            }
        }
    }
}
