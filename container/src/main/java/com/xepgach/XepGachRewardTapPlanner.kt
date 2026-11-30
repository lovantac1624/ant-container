package com.xepgach

/**
 * Pure geometry for score-reward popup dismissal. No touch dispatch or screen
 * capture is performed here; the session chooses when an action is permitted.
 */
internal object XepGachRewardTapPlanner {
    data class Target(
        val x: Float,
        val y: Float,
        val attemptIndex: Int,
        val centerX: Float,
        val centerY: Float
    )

    fun target(
        frameWidth: Int,
        frameHeight: Int,
        minX: Int,
        minY: Int,
        maxX: Int,
        maxY: Int,
        detectedCenterX: Float,
        detectedCenterY: Float,
        attempts: Int
    ): Target {
        val hasBox = minX >= 0 && minY >= 0 && maxX > minX && maxY > minY
        val boxHeight = if (hasBox) maxY - minY + 1 else (frameHeight * 0.26f).toInt()
        val centerX = if (detectedCenterX.isFinite()) detectedCenterX else frameWidth * 0.50f
        val centerY = if (detectedCenterY.isFinite()) detectedCenterY else frameHeight * 0.39f
        val bottomY = if (hasBox) maxY.toFloat() else centerY + boxHeight * 0.50f
        val screenCenterX = frameWidth * 0.50f
        val instructionY = (bottomY + boxHeight * 0.30f)
            .coerceIn(frameHeight * 0.62f, frameHeight * 0.78f)
        val instructionLowerY = (bottomY + boxHeight * 0.42f)
            .coerceIn(frameHeight * 0.66f, frameHeight * 0.82f)

        val targets = listOf(
            screenCenterX to instructionY,
            screenCenterX to instructionLowerY,
            (screenCenterX - frameWidth * 0.10f) to instructionY,
            (screenCenterX + frameWidth * 0.10f) to instructionY,
            screenCenterX to centerY
        )
        val index = attempts.coerceAtLeast(0) % targets.size
        return Target(targets[index].first, targets[index].second, index, centerX, centerY)
    }
}
