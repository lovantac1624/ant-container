package vn.antcontainer.automate

import hieu9779.automate.core.domain.model.MacroAction

/**
 * Pure geometry for the recorder's IMAGE mode: where to crop the
 * template image for a recorded tap, and what tap offset the resulting
 * [MacroAction.TapOnTemplate] needs.
 *
 * TapOnTemplate taps the CENTER of the template match (plus its
 * offsetX/offsetY). So the crop is a square of [CROP_SIZE_PX] centered
 * on the touch point whenever the frame allows it; near a frame edge
 * the crop window is SHIFTED inside the frame (kept full-size) rather
 * than shrunk, and the offset compensates: offset = touchPoint −
 * cropCenter, so replay taps the exact recorded point even when the
 * crop center is not the touch point. When the frame itself is
 * smaller than the crop on an axis, the window spans the whole frame
 * on that axis.
 *
 * No Android dependencies — the controller crops the real Bitmap with
 * the window computed here.
 */
object TemplateCropGeometry {

    /** Side of the square template crop, in VD frame pixels. */
    const val CROP_SIZE_PX = 120

    data class CropWindow(
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int,
        /** TapOnTemplate offset: touch point relative to the crop center. */
        val offsetX: Int,
        val offsetY: Int
    )

    fun computeCropWindow(
        frameWidth: Int,
        frameHeight: Int,
        touchX: Int,
        touchY: Int,
        cropSize: Int = CROP_SIZE_PX
    ): CropWindow {
        val (left, width) = axisWindow(frameWidth, touchX, cropSize)
        val (top, height) = axisWindow(frameHeight, touchY, cropSize)
        return CropWindow(
            left = left,
            top = top,
            width = width,
            height = height,
            offsetX = touchX - (left + width / 2),
            offsetY = touchY - (top + height / 2)
        )
    }

    /** (start, size) of the crop window on one axis, shifted inside the frame. */
    private fun axisWindow(frameSize: Int, center: Int, cropSize: Int): Pair<Int, Int> {
        if (frameSize <= cropSize) return 0 to frameSize.coerceAtLeast(1)
        val start = (center - cropSize / 2).coerceIn(0, frameSize - cropSize)
        return start to cropSize
    }
}

/** A saved template standing in for one recorded tap step. */
data class RecordedTemplateAssignment(
    val templateId: String,
    val offsetX: Int,
    val offsetY: Int
)

/**
 * Pure mapper for the recorder's IMAGE mode: replaces the
 * [MacroAction.TapCoordinate] steps listed in [assignments] (keyed by
 * action index, as reported by
 * [RecordedGestureConverter.TapStep.actionIndex]) with
 * [MacroAction.TapOnTemplate] using the saved template and the crop
 * offset. Steps without an assignment keep their coordinate action —
 * that is the fallback path when a frame capture or template save
 * failed for that step. Non-tap actions are never touched. The
 * replacement carries delay/postDelay 0 like every recorded action,
 * so the recorded timing (carried by Waits) is unchanged.
 */
object RecordedTapImageMapper {

    fun applyTemplateSteps(
        actions: List<MacroAction>,
        assignments: Map<Int, RecordedTemplateAssignment>
    ): List<MacroAction> {
        if (assignments.isEmpty()) return actions
        return actions.mapIndexed { index, action ->
            val assignment = assignments[index]
            if (assignment != null && action is MacroAction.TapCoordinate) {
                MacroAction.TapOnTemplate(
                    templateId = assignment.templateId,
                    offsetX = assignment.offsetX,
                    offsetY = assignment.offsetY,
                    delay = 0,
                    postDelay = 0
                )
            } else {
                action
            }
        }
    }
}
