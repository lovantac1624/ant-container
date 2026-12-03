package timber.log

import android.util.Log

/**
 * Minimal stand-in for the Timber API used by the vision core lifted from
 * AutoMate (owner source set only). Forwards to android.util.Log so the
 * lifted files can stay byte-identical to upstream. Tag: "AutoVision".
 */
object Timber {
    private const val TAG = "AutoVision"

    private fun fmt(message: String?, args: Array<out Any?>): String {
        if (message == null) return ""
        if (args.isEmpty()) return message
        return try {
            String.format(message, *args)
        } catch (e: Exception) {
            message
        }
    }

    @JvmStatic
    fun d(message: String?, vararg args: Any?) {
        Log.d(TAG, fmt(message, args))
    }

    @JvmStatic
    fun i(message: String?, vararg args: Any?) {
        Log.i(TAG, fmt(message, args))
    }

    @JvmStatic
    fun w(message: String?, vararg args: Any?) {
        Log.w(TAG, fmt(message, args))
    }

    @JvmStatic
    fun e(t: Throwable?, message: String?, vararg args: Any?) {
        Log.e(TAG, fmt(message, args), t)
    }
}
