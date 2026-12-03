package hieu9779.automate.core.ui.window

import android.view.Gravity

/**
 * Pure geometry for the in-app EXPANDED overlay: a floating card, not
 * a container-filling layer.
 *
 * The system overlay's expanded mode (the runtime variable panel) is
 * a card — MATCH_PARENT width × WRAP_CONTENT height, gravity CENTER —
 * floating over the screen with FLAG_NOT_TOUCH_MODAL, so touches
 * outside the card pass through. The in-app host mirrors that inside
 * its container: the view takes the container's width, wraps its
 * height, and is positioned by translation. This function computes
 * the card's vertical translation from the same inputs the system
 * window uses (the expanded params' gravity and y), so both hosts
 * place the card identically.
 *
 * Returns 0 while either size is unknown (before the first layout
 * pass); the host's layout listeners re-run the computation once the
 * real sizes land, so the card settles without a visible jump in
 * practice.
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
