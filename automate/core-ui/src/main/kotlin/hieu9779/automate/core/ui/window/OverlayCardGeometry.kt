package hieu9779.automate.core.ui.window

import android.view.Gravity

/**
 * Pure geometry for the in-app EXPANDED overlay's vertical placement.
 *
 * The system overlay's expanded mode (the runtime variable panel) is
 * a card — MATCH_PARENT width × WRAP_CONTENT height, gravity CENTER —
 * floating over the screen with FLAG_NOT_TOUCH_MODAL, so touches
 * outside the card pass through. The in-app host instead gives the
 * view a container-filling frame (MATCH_PARENT × MATCH_PARENT): the
 * panel is a near-full-height bottom sheet whose layout contract
 * (fillMaxSize / fillMaxHeight against a bounded height) only holds
 * when its host offers the full height, which the system window does
 * implicitly (its WRAP_CONTENT height grows to the display because
 * the content fills the measure bound) but a wrap-content frame
 * inside a layout host does not. With a filling frame the laid-out
 * view height equals the container height and this function yields 0;
 * on the transition pass (the view still measured at its collapsed
 * height) it yields the provisional centering, corrected by the
 * host's layout listeners once the real sizes land.
 *
 * Returns 0 while either size is unknown (before the first layout
 * pass).
 */
fun expandedCardTranslationY(
    gravity: Int,
    paramsY: Int,
    containerHeight: Int,
    viewHeight: Int
): Float {
    if (containerHeight <= 0) return 0f
    // Compare the vertical axis by equality under its mask, as
    // Gravity.apply does: TOP (0x30) shares a bit with CENTER_VERTICAL
    // (0x10), so a plain bit test would mistake top for centered.
    return when (gravity and Gravity.VERTICAL_GRAVITY_MASK) {
        Gravity.CENTER_VERTICAL -> {
            if (viewHeight <= 0) {
                0f
            } else {
                ((containerHeight - viewHeight) / 2).coerceAtLeast(0).toFloat()
            }
        }
        Gravity.BOTTOM -> {
            if (viewHeight <= 0) {
                0f
            } else {
                (containerHeight - viewHeight).coerceAtLeast(0).toFloat()
            }
        }
        else -> paramsY.coerceIn(0, containerHeight).toFloat()
    }
}
