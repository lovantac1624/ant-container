package hieu9779.automate.core.ui.window

/**
 * Pure state machine behind the in-app overlay focus grant.
 *
 * An overlay hosted inside an app window (see [OverlayHostProvider])
 * can only receive keyboard input while its HOST window is focusable,
 * and some hosts are deliberately non-focusable while idle (a Virtual
 * Display window must not steal keys from other apps). The host
 * therefore lends focus only while the overlay actually presents text
 * fields — for the execution overlay, its expanded runtime-variable
 * panel. This tracker turns the overlay's expand / collapse / session
 * events into publishable need changes: every method returns the new
 * value to forward to [OverlayHostProvider.onFocusNeededChanged], or
 * null when nothing changed (so hosts are never spammed with repeats
 * and a revoke is published exactly once per grant).
 *
 * Session end (the overlay view is removed, or hosting switches to
 * another region / back to the system WindowManager) always revokes:
 * a grant must never outlive the panel that asked for it.
 */
class OverlayFocusNeed {

    /** Whether the host window currently needs to be focusable. */
    var needed: Boolean = false
        private set

    /** The expanded (variable panel) state changed. */
    fun onExpandedChanged(expanded: Boolean): Boolean? = transition(expanded)

    /** The hosting session ended; any outstanding grant is revoked. */
    fun onSessionEnded(): Boolean? = transition(false)

    private fun transition(target: Boolean): Boolean? {
        if (needed == target) return null
        needed = target
        return target
    }
}
