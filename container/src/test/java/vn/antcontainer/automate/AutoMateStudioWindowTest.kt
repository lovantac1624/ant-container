package vn.antcontainer.automate

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure owner-gate rules of the in-window Studio: hiding the Studio
 * pauses its lifecycle owners (the VD window's composition frame
 * clock follows them) ONLY while no run's execution control is
 * hosted in the window, and a hosted-control presence change resumes
 * the owners while the Studio is hidden / pauses them again when
 * the control goes away. Regression coverage for the field bug where
 * the hidden Studio's pause froze the hosted control's expanding
 * strip at size zero, so its Play button never appeared.
 */
class AutoMateStudioWindowTest {

    @Test
    fun shouldPauseOwnersOnHide_onlyWhenNoControlHosted() {
        assertEquals(
            true,
            AutoMateStudioWindow.shouldPauseOwnersOnHide(hostedControlPresent = false)
        )
        assertEquals(
            false,
            AutoMateStudioWindow.shouldPauseOwnersOnHide(hostedControlPresent = true)
        )
    }

    @Test
    fun ownersActionOnPresenceChange_showingStudio_neverTouchesOwners() {
        assertEquals(
            AutoMateStudioWindow.OwnersGateAction.NONE,
            AutoMateStudioWindow.ownersActionOnPresenceChange(showing = true, present = true)
        )
        assertEquals(
            AutoMateStudioWindow.OwnersGateAction.NONE,
            AutoMateStudioWindow.ownersActionOnPresenceChange(showing = true, present = false)
        )
    }

    @Test
    fun ownersActionOnPresenceChange_hiddenStudio_followsPresence() {
        assertEquals(
            AutoMateStudioWindow.OwnersGateAction.RESUME,
            AutoMateStudioWindow.ownersActionOnPresenceChange(showing = false, present = true)
        )
        assertEquals(
            AutoMateStudioWindow.OwnersGateAction.PAUSE,
            AutoMateStudioWindow.ownersActionOnPresenceChange(showing = false, present = false)
        )
    }
}
