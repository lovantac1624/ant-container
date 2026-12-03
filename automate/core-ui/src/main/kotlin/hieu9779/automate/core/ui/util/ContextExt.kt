package hieu9779.automate.core.ui.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/**
 * Walks the [ContextWrapper] chain looking for an [Activity].
 *
 * Returns null when the chain contains no Activity — e.g. views hosted
 * under an `android.window.WindowContext` (WindowManager overlays such
 * as the Ant Container Virtual Display windows, where the in-window
 * AutoMate Studio lives). Callers must degrade gracefully on null
 * (skip window/status-bar tweaks, skip Activity-only flows) instead of
 * casting, which throws [ClassCastException] in those hosts.
 */
fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
