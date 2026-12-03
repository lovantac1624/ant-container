package vn.antcontainer.automate

import hieu9779.automate.core.ui.window.OverlayFocusNeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure grant state machine behind the in-window variable panel's
 * focus loan: expand publishes a grant, collapse publishes exactly one
 * revoke, and a session end (overlay removed / host switched) revokes
 * any outstanding grant so it can never leak into the host window.
 */
class OverlayFocusNeedTest {

    @Test
    fun expand_publishesGrant() {
        val need = OverlayFocusNeed()
        assertEquals(true, need.onExpandedChanged(true))
        assertTrue(need.needed)
    }

    @Test
    fun expandTwice_publishesOnlyOnce() {
        val need = OverlayFocusNeed()
        assertEquals(true, need.onExpandedChanged(true))
        assertNull(need.onExpandedChanged(true))
        assertTrue(need.needed)
    }

    @Test
    fun collapseAfterExpand_publishesRevoke() {
        val need = OverlayFocusNeed()
        need.onExpandedChanged(true)
        assertEquals(false, need.onExpandedChanged(false))
        assertFalse(need.needed)
    }

    @Test
    fun collapseWithoutExpand_publishesNothing() {
        val need = OverlayFocusNeed()
        assertNull(need.onExpandedChanged(false))
        assertFalse(need.needed)
    }

    @Test
    fun sessionEndAfterExpand_publishesRevoke() {
        val need = OverlayFocusNeed()
        need.onExpandedChanged(true)
        assertEquals(false, need.onSessionEnded())
        assertFalse(need.needed)
    }

    @Test
    fun sessionEndWithoutExpand_publishesNothing() {
        val need = OverlayFocusNeed()
        assertNull(need.onSessionEnded())
        assertFalse(need.needed)
    }

    @Test
    fun expandAfterSessionEnd_publishesGrantAgain() {
        val need = OverlayFocusNeed()
        need.onExpandedChanged(true)
        need.onSessionEnded()
        assertEquals(true, need.onExpandedChanged(true))
        assertTrue(need.needed)
    }
}
