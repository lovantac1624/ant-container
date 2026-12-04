package hieu9779.automate.core.ui.window

/**
 * Process-wide diagnostics sink for the overlay machinery (the
 * execution overlay service and [OverlayWindowManager]).
 *
 * The vendored overlay code reports through Timber, which the host app
 * routes to the AutoMate execution-log store — NOT to the app
 * diagnostics log (LaunchDiagnostics) that is uploaded and read back
 * when a field problem is investigated. Overlay events that matter for
 * field diagnosis (which host a control attached to, taps on the
 * floating control, the variable panel opening, focus-need publishes)
 * therefore used to be invisible exactly when they were needed.
 *
 * The host app installs [reporter] at startup (the same static-hook
 * pattern as [OverlayHosts.provider]); the container app forwards to
 * LaunchDiagnostics. With no reporter installed (the standalone app),
 * reporting is a no-op and overlay behaviour is unchanged. Reporting
 * must never break the overlay: a throwing reporter is swallowed.
 */
object OverlayDiagnostics {

    @Volatile
    var reporter: ((String) -> Unit)? = null

    /** Forwards [message] to the installed reporter, if any. Never throws. */
    fun report(message: String) {
        val sink = reporter ?: return
        try {
            sink(message)
        } catch (t: Throwable) {
            // Diagnostics are observability only; a failing sink must
            // never take the overlay (or the panel-open path) down.
        }
    }
}
