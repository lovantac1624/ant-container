package hieu9779.automate.core.detection

import android.content.Context
import timber.log.Timber

/**
 * Vision engine initializer. Kept as `OpenCVManager` for startup API compatibility,
 * now backed by the lightweight native `libautomate_vision.so` library.
 */
object OpenCVManager {

    private var isInitialized = false

    fun initialize(@Suppress("UNUSED_PARAMETER") context: Context): Boolean {
        if (isInitialized) {
            Timber.d("Vision engine already initialized")
            return true
        }

        val nativeOk = NativeVision.initialize()
        if (!nativeOk) {
            Timber.w("Native vision library unavailable; using Kotlin fallback")
        }
        isInitialized = true
        return true
    }

    fun isInitialized(): Boolean = isInitialized
}
