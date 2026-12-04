package vn.antcontainer.automate

import hieu9779.automate.core.ui.window.OverlayDiagnostics
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The overlay diagnostics sink: with no reporter installed (the
 * standalone app) reporting is a silent no-op; with one installed
 * (the container app forwards to LaunchDiagnostics) messages are
 * delivered verbatim; a throwing reporter must never propagate —
 * diagnostics sit on the panel-open path and must not be able to
 * break the overlay they observe.
 */
class OverlayDiagnosticsTest {

    @After
    fun resetReporter() {
        OverlayDiagnostics.reporter = null
    }

    @Test
    fun report_withoutReporter_isNoOp() {
        OverlayDiagnostics.reporter = null
        // Must simply not throw.
        OverlayDiagnostics.report("AutoMateVD test line")
    }

    @Test
    fun report_withReporter_deliversMessageVerbatim() {
        val received = mutableListOf<String>()
        OverlayDiagnostics.reporter = { received.add(it) }
        OverlayDiagnostics.report("AutoMateVD variable panel shown: macro=abc")
        assertEquals(listOf("AutoMateVD variable panel shown: macro=abc"), received)
    }

    @Test
    fun report_withThrowingReporter_doesNotThrow() {
        OverlayDiagnostics.reporter = { throw IllegalStateException("sink broken") }
        var survived = false
        OverlayDiagnostics.report("AutoMateVD test line")
        survived = true
        assertTrue(survived)
    }
}
