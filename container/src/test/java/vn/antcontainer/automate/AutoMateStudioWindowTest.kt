package vn.antcontainer.automate

import androidx.compose.ui.unit.dp
import hieu9779.automate.core.ui.theme.Dimens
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
    fun closeChipTopMargin_centresChipOnTheTopBarRow() {
        // The chip sits ON the top-bar row (owner request 2026-12-05:
        // the ✕ on the same row as the Play button, not in a band
        // above it): its top margin must centre it on the row, i.e.
        // the chip's centre lands exactly on the row's centre.
        val topMargin = AutoMateStudioWindow.closeChipTopMarginDp()
        assertEquals(
            (AutoMateStudioWindow.STUDIO_TOP_BAR_HEIGHT_DP -
                AutoMateStudioWindow.CLOSE_CHIP_SIZE_DP) / 2,
            topMargin
        )
        assertEquals(
            AutoMateStudioWindow.STUDIO_TOP_BAR_HEIGHT_DP / 2,
            topMargin + AutoMateStudioWindow.CLOSE_CHIP_SIZE_DP / 2
        )
    }

    @Test
    fun closeChipEndInset_clearsChipFootprintPlusOneMarginGap() {
        // The top bars reserve this inset at the end of their actions
        // (LocalTopBarEndInset): it must cover the chip's whole
        // footprint measured from the window's right edge (end
        // margin + size) and still leave one margin of gap before
        // the chip's left edge, so the last action — e.g. the
        // Builder's Play All — ends clear of the chip.
        val chipLeftEdgeFromRight = AutoMateStudioWindow.CLOSE_CHIP_MARGIN_DP +
            AutoMateStudioWindow.CLOSE_CHIP_SIZE_DP
        assertEquals(
            chipLeftEdgeFromRight + AutoMateStudioWindow.CLOSE_CHIP_MARGIN_DP,
            AutoMateStudioWindow.closeChipEndInsetDp()
        )
    }

    @Test
    fun studioTopBarHeight_matchesSharedGlassTopBarHeight() {
        // STUDIO_TOP_BAR_HEIGHT_DP must stay in lockstep with the
        // GlassTopBar row height the macro list / template library /
        // history screens use (Dimens.Component.topBarHeight); the
        // Builder's material3 TopAppBar defaults to the same 64dp,
        // which is what lets one constant align the chip with both
        // bars.
        assertEquals(
            Dimens.Component.topBarHeight,
            AutoMateStudioWindow.STUDIO_TOP_BAR_HEIGHT_DP.dp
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
