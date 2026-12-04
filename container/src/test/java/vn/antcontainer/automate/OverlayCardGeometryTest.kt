package vn.antcontainer.automate

import android.view.Gravity
import hieu9779.automate.core.ui.window.expandedCardTranslationY
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The in-app expanded card's vertical placement: with the system
 * overlay's CENTER gravity the card centers in the container; with a
 * plain top gravity it sits at the params' y (clamped); unknown sizes
 * (before the first layout pass) yield 0 and are corrected by the
 * host's layout listeners once measured.
 */
class OverlayCardGeometryTest {

    @Test
    fun centeredGravity_centersCardVertically() {
        assertEquals(
            400f,
            expandedCardTranslationY(Gravity.CENTER, paramsY = 0, containerHeight = 1000, viewHeight = 200),
            0.001f
        )
    }

    @Test
    fun centeredGravity_cardTallerThanContainer_clampsToTop() {
        assertEquals(
            0f,
            expandedCardTranslationY(Gravity.CENTER, paramsY = 0, containerHeight = 300, viewHeight = 500),
            0.001f
        )
    }

    @Test
    fun centeredGravity_unmeasuredView_returnsZeroUntilLayout() {
        assertEquals(
            0f,
            expandedCardTranslationY(Gravity.CENTER, paramsY = 0, containerHeight = 1000, viewHeight = 0),
            0.001f
        )
    }

    @Test
    fun topGravity_usesParamsY() {
        assertEquals(
            120f,
            expandedCardTranslationY(
                Gravity.TOP or Gravity.START, paramsY = 120, containerHeight = 1000, viewHeight = 200
            ),
            0.001f
        )
    }

    @Test
    fun topGravity_paramsYBeyondContainer_clampsToContainer() {
        assertEquals(
            1000f,
            expandedCardTranslationY(
                Gravity.TOP or Gravity.START, paramsY = 5000, containerHeight = 1000, viewHeight = 200
            ),
            0.001f
        )
    }

    @Test
    fun bottomGravity_alignsCardToBottom() {
        assertEquals(
            800f,
            expandedCardTranslationY(Gravity.BOTTOM, paramsY = 0, containerHeight = 1000, viewHeight = 200),
            0.001f
        )
    }

    @Test
    fun unknownContainerHeight_returnsZero() {
        assertEquals(
            0f,
            expandedCardTranslationY(Gravity.CENTER, paramsY = 50, containerHeight = 0, viewHeight = 200),
            0.001f
        )
    }

    @Test
    fun centeredGravity_viewFillsContainer_returnsZero() {
        // The in-app EXPANDED frame now fills the container
        // (MATCH_PARENT height), so once laid out the view height
        // equals the container height and the card translation must
        // settle at exactly 0 — the panel sheet then occupies the
        // whole frame and aligns itself inside it.
        assertEquals(
            0f,
            expandedCardTranslationY(Gravity.CENTER, paramsY = 0, containerHeight = 1000, viewHeight = 1000),
            0.001f
        )
    }
}
