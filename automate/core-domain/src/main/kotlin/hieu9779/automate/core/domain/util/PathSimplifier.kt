package hieu9779.automate.core.domain.util

import hieu9779.automate.core.domain.model.SwipeWaypoint
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Ramer-Douglas-Peucker path simplification algorithm.
 *
 * Reduces the number of points in a polyline while preserving its overall shape.
 * Operates on proportional coordinates (0.0–1.0), so epsilon is in the same space.
 *
 * Typical usage: simplify raw touch point recordings before saving as waypoints.
 */
object PathSimplifier {

    /**
     * Simplify a list of waypoints using the RDP algorithm.
     *
     * @param points Input waypoints in proportional coordinates (0.0–1.0).
     * @param epsilon Maximum allowed perpendicular distance from a point to the simplified
     *   line (in proportional units). Default 0.005 ≈ 0.5% of screen dimension.
     * @return Simplified list of waypoints preserving start and end points.
     *   Returns the original list unchanged if it has fewer than 3 points.
     */
    fun simplify(points: List<SwipeWaypoint>, epsilon: Float = 0.005f): List<SwipeWaypoint> {
        if (points.size < 3) return points
        return rdp(points, epsilon)
    }

    private fun rdp(points: List<SwipeWaypoint>, epsilon: Float): List<SwipeWaypoint> {
        if (points.size < 3) return points

        val first = points.first()
        val last = points.last()

        var maxDist = 0f
        var maxIndex = 0

        for (i in 1 until points.size - 1) {
            val dist = perpendicularDistance(points[i], first, last)
            if (dist > maxDist) {
                maxDist = dist
                maxIndex = i
            }
        }

        return if (maxDist > epsilon) {
            val left = rdp(points.subList(0, maxIndex + 1), epsilon)
            val right = rdp(points.subList(maxIndex, points.size), epsilon)
            left.dropLast(1) + right
        } else {
            listOf(first, last)
        }
    }

    private fun perpendicularDistance(
        point: SwipeWaypoint,
        lineStart: SwipeWaypoint,
        lineEnd: SwipeWaypoint
    ): Float {
        val dx = lineEnd.x - lineStart.x
        val dy = lineEnd.y - lineStart.y

        if (dx == 0f && dy == 0f) {
            // Line is a point — return distance from point to that point
            val ex = point.x - lineStart.x
            val ey = point.y - lineStart.y
            return sqrt(ex * ex + ey * ey)
        }

        val lineLen = sqrt(dx * dx + dy * dy)
        return abs((dy * point.x - dx * point.y + lineEnd.x * lineStart.y - lineEnd.y * lineStart.x) / lineLen)
    }
}
