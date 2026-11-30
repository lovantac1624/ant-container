package com.xepgach.engine

import kotlin.math.abs
import kotlin.math.max

/**
 * Temporal gate for auto-detected board geometry.
 *
 * A single animation/popup frame must never permanently lock the 9x9 board.
 * Two compatible detections are averaged before runtime accepts the rectangle.
 */
object BoardGeometryConsensusPolicy {
    const val REQUIRED_CONFIRMATIONS = 2

    data class Geometry(
        val left: Float,
        val top: Float,
        val size: Float
    )

    data class State(
        val geometry: Geometry? = null,
        val confirmations: Int = 0
    )

    data class Observation(
        val state: State,
        val accepted: Boolean
    )

    fun compatible(a: Geometry, b: Geometry): Boolean {
        val cell = max(a.size, b.size) / 9f
        val positionTolerance = max(4f, cell * 0.22f)
        val sizeTolerance = max(6f, cell * 0.28f)
        return abs(a.left - b.left) <= positionTolerance &&
            abs(a.top - b.top) <= positionTolerance &&
            abs(a.size - b.size) <= sizeTolerance
    }

    fun observe(
        state: State,
        detected: Geometry,
        requiredConfirmations: Int = REQUIRED_CONFIRMATIONS
    ): Observation {
        val required = requiredConfirmations.coerceAtLeast(1)
        val previous = state.geometry
        val next = if (previous != null && compatible(previous, detected)) {
            val oldCount = state.confirmations.coerceAtLeast(1)
            val newCount = oldCount + 1
            State(
                geometry = Geometry(
                    left = (previous.left * oldCount + detected.left) / newCount,
                    top = (previous.top * oldCount + detected.top) / newCount,
                    size = (previous.size * oldCount + detected.size) / newCount
                ),
                confirmations = newCount
            )
        } else {
            State(geometry = detected, confirmations = 1)
        }
        return Observation(next, next.confirmations >= required)
    }
}
