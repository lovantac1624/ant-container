package com.xepgach.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Pure tray-piece detector shared by Android runtime and JVM image-fixture tests.
 * It extracts coloured components, groups adjacent cells and fits a connected
 * shape on a grid of at most 5x5 cells.
 */
object PieceShapeFitterPolicy {
    data class Cell(val x: Int, val y: Int)
    data class PixelPoint(val x: Int, val y: Int)

    data class PixelComponent(
        val points: List<PixelPoint>,
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int
    ) {
        val sampleCount: Int get() = points.size
        val centerX: Float get() = (minX + maxX) / 2f
        val centerY: Float get() = (minY + maxY) / 2f
    }

    data class Fit(
        val cells: List<Cell>,
        val startX: Float,
        val startY: Float,
        val cellSize: Float,
        val score: Int,
        val coverage: Float
    )

    data class Detection(
        val fits: List<Fit>,
        val componentCount: Int,
        val clusterCount: Int
    ) {
        val best: Fit? get() = fits.firstOrNull()
        val secondBest: Fit? get() = fits.getOrNull(1)
    }

    fun detect(
        imageWidth: Int,
        imageHeight: Int,
        region: PieceSlotEvidencePolicy.Region,
        expectedCell: Float,
        boardCell: Float,
        pixelReader: BoardSamplingPolicy.PixelReader
    ): Detection {
        val components = findComponents(
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            region = region,
            expectedCell = expectedCell,
            pixelReader = pixelReader
        )
        val clusters = groupComponents(components, expectedCell)
        val fits = clusters.mapNotNull { cluster ->
            fitCluster(
                cluster = cluster,
                boardCell = boardCell,
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                pixelReader = pixelReader
            )
        }.sortedWith(
            compareByDescending<Fit> { it.score }
                .thenByDescending { it.coverage }
        )
        return Detection(
            fits = fits,
            componentCount = components.size,
            clusterCount = clusters.size
        )
    }

    private fun isStrictPixel(
        imageWidth: Int,
        imageHeight: Int,
        x: Int,
        y: Int,
        pixelReader: BoardSamplingPolicy.PixelReader
    ): Boolean {
        if (x !in 0 until imageWidth || y !in 0 until imageHeight) return false
        val rgb = pixelReader.rgbAt(x, y)
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        return ScannerPixelPolicy.isStrictPiecePixel(r, g, b)
    }

    private fun findComponents(
        imageWidth: Int,
        imageHeight: Int,
        region: PieceSlotEvidencePolicy.Region,
        expectedCell: Float,
        pixelReader: BoardSamplingPolicy.PixelReader
    ): List<PixelComponent> {
        val scanLeft = region.left
        val scanTop = region.top
        val scanRight = region.right
        val scanBottom = region.bottom
        if (scanRight <= scanLeft || scanBottom <= scanTop) return emptyList()

        val step = max(2, (expectedCell / 19f).toInt())
        val gridW = (scanRight - scanLeft + step - 1) / step
        val gridH = (scanBottom - scanTop + step - 1) / step
        if (gridW <= 0 || gridH <= 0) return emptyList()

        val mask = BooleanArray(gridW * gridH)
        val visited = BooleanArray(gridW * gridH)
        for (gy in 0 until gridH) {
            val y = min(scanBottom - 1, scanTop + gy * step)
            for (gx in 0 until gridW) {
                val x = min(scanRight - 1, scanLeft + gx * step)
                mask[gy * gridW + gx] = isStrictPixel(
                    imageWidth,
                    imageHeight,
                    x,
                    y,
                    pixelReader
                )
            }
        }

        val queue = java.util.ArrayDeque<Int>()
        val result = mutableListOf<PixelComponent>()
        val minimumSamples = max(9, ((expectedCell / step) * 0.65f).toInt())

        for (startIndex in mask.indices) {
            if (!mask[startIndex] || visited[startIndex]) continue
            visited[startIndex] = true
            queue.add(startIndex)

            val points = mutableListOf<PixelPoint>()
            var minX = Int.MAX_VALUE
            var minY = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var maxY = Int.MIN_VALUE

            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                val gx = index % gridW
                val gy = index / gridW
                val x = min(scanRight - 1, scanLeft + gx * step)
                val y = min(scanBottom - 1, scanTop + gy * step)
                points += PixelPoint(x, y)
                minX = min(minX, x)
                minY = min(minY, y)
                maxX = max(maxX, x)
                maxY = max(maxY, y)

                if (gx > 0) {
                    val next = index - 1
                    if (mask[next] && !visited[next]) {
                        visited[next] = true
                        queue.add(next)
                    }
                }
                if (gx + 1 < gridW) {
                    val next = index + 1
                    if (mask[next] && !visited[next]) {
                        visited[next] = true
                        queue.add(next)
                    }
                }
                if (gy > 0) {
                    val next = index - gridW
                    if (mask[next] && !visited[next]) {
                        visited[next] = true
                        queue.add(next)
                    }
                }
                if (gy + 1 < gridH) {
                    val next = index + gridW
                    if (mask[next] && !visited[next]) {
                        visited[next] = true
                        queue.add(next)
                    }
                }
            }

            if (points.size < minimumSamples) continue
            val componentWidth = maxX - minX + step
            val componentHeight = maxY - minY + step
            val minSpan = expectedCell * 0.14f
            val maxSpan = expectedCell * 5.35f
            if (componentWidth < minSpan || componentHeight < minSpan) continue
            if (componentWidth > maxSpan || componentHeight > maxSpan) continue

            result += PixelComponent(points, minX, minY, maxX, maxY)
        }
        return result
    }

    private fun groupComponents(
        components: List<PixelComponent>,
        expectedCell: Float
    ): List<List<PixelComponent>> {
        if (components.isEmpty()) return emptyList()
        val visited = BooleanArray(components.size)
        val groups = mutableListOf<List<PixelComponent>>()

        fun close(a: PixelComponent, b: PixelComponent): Boolean {
            val gapX = max(0, max(a.minX, b.minX) - min(a.maxX, b.maxX))
            val gapY = max(0, max(a.minY, b.minY) - min(a.maxY, b.maxY))
            if (gapX <= expectedCell * 0.48f && gapY <= expectedCell * 0.48f) {
                return true
            }
            val dx = abs(a.centerX - b.centerX)
            val dy = abs(a.centerY - b.centerY)
            val diagonal =
                dx in (expectedCell * 0.62f)..(expectedCell * 1.42f) &&
                    dy in (expectedCell * 0.62f)..(expectedCell * 1.42f)
            if (diagonal) return true
            return dx * dx + dy * dy <= expectedCell * expectedCell * 2.45f
        }

        for (i in components.indices) {
            if (visited[i]) continue
            val queue = java.util.ArrayDeque<Int>()
            val group = mutableListOf<PixelComponent>()
            visited[i] = true
            queue.add(i)
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                group += components[current]
                for (next in components.indices) {
                    if (!visited[next] && close(components[current], components[next])) {
                        visited[next] = true
                        queue.add(next)
                    }
                }
            }
            if (group.sumOf { it.sampleCount } >= 14) groups += group
        }
        return groups.sortedByDescending { group -> group.sumOf { it.sampleCount } }
    }

    private fun fitCluster(
        cluster: List<PixelComponent>,
        boardCell: Float,
        imageWidth: Int,
        imageHeight: Int,
        pixelReader: BoardSamplingPolicy.PixelReader
    ): Fit? {
        if (cluster.isEmpty()) return null
        val allPoints = cluster.flatMap { it.points }
        if (allPoints.isEmpty()) return null

        val minPx = cluster.minOf { it.minX }
        val minPy = cluster.minOf { it.minY }
        val maxPx = cluster.maxOf { it.maxX }
        val maxPy = cluster.maxOf { it.maxY }
        val pixelWidth = maxPx - minPx + 1
        val pixelHeight = maxPy - minPy + 1

        fun search(cellScales: FloatArray, insets: FloatArray): Fit? {
            var best: Fit? = null
            for (cellScale in cellScales) {
                val pieceCell = boardCell * cellScale
                if (pieceCell < 16f) continue
                for (insetY in insets) {
                    for (insetX in insets) {
                        val rawStartX = minPx - insetX * pieceCell
                        val rawStartY = minPy - insetY * pieceCell
                        val rawCells = mutableListOf<Cell>()
                        var confidenceTotal = 0
                        var weakCells = 0
                        for (row in 0 until 5) {
                            for (col in 0 until 5) {
                                val confidence = sampleCellConfidence(
                                    centerX = rawStartX + col * pieceCell + pieceCell / 2f,
                                    centerY = rawStartY + row * pieceCell + pieceCell / 2f,
                                    cellSize = pieceCell,
                                    imageWidth = imageWidth,
                                    imageHeight = imageHeight,
                                    pixelReader = pixelReader
                                )
                                if (confidence >= 13) {
                                    rawCells += Cell(col, row)
                                    confidenceTotal += confidence * confidence
                                } else if (confidence in 7..12) {
                                    weakCells++
                                }
                            }
                        }
                        if (rawCells.isEmpty() || rawCells.size > 9) continue

                        val minCellX = rawCells.minOf { it.x }
                        val minCellY = rawCells.minOf { it.y }
                        val normalized = rawCells
                            .map { Cell(it.x - minCellX, it.y - minCellY) }
                            .distinctBy { it.y * 8 + it.x }
                        if (normalized.size != rawCells.size || !isConnected(normalized)) continue

                        val shapeWidth = normalized.maxOf { it.x } + 1
                        val shapeHeight = normalized.maxOf { it.y } + 1
                        if (shapeWidth > 5 || shapeHeight > 5) continue

                        val startX = rawStartX + minCellX * pieceCell
                        val startY = rawStartY + minCellY * pieceCell
                        val widthInCells = pixelWidth / pieceCell
                        val heightInCells = pixelHeight / pieceCell
                        val widthError = abs(widthInCells - (shapeWidth - 0.14f))
                        val heightError = abs(heightInCells - (shapeHeight - 0.14f))
                        if (widthError > 0.42f || heightError > 0.42f) continue

                        var cellMask = 0
                        for (cell in normalized) {
                            cellMask = cellMask or (1 shl (cell.y * 5 + cell.x))
                        }
                        var coveredPoints = 0
                        for (point in allPoints) {
                            val cellX = floor(((point.x - startX) / pieceCell).toDouble()).toInt()
                            val cellY = floor(((point.y - startY) / pieceCell).toDouble()).toInt()
                            if (
                                cellX in 0 until shapeWidth &&
                                cellY in 0 until shapeHeight &&
                                (cellMask and (1 shl (cellY * 5 + cellX))) != 0
                            ) {
                                coveredPoints++
                            }
                        }
                        val coverage = coveredPoints.toFloat() / allPoints.size.toFloat()
                        if (coverage < 0.82f) continue
                        if (allPoints.size.toFloat() / normalized.size < 11f) continue

                        val score = confidenceTotal +
                            (coverage * 2400f).toInt() -
                            weakCells * 24 -
                            ((widthError + heightError) * 850f).toInt() -
                            (abs(cellScale - 0.54f) * 450f).toInt()

                        val estimatedCellX = pixelWidth / max(0.86f, shapeWidth - 0.14f)
                        val estimatedCellY = pixelHeight / max(0.86f, shapeHeight - 0.14f)
                        val measuredCell = (
                            estimatedCellX * max(1f, shapeWidth.toFloat()) +
                                estimatedCellY * max(1f, shapeHeight.toFloat())
                            ) / (max(1f, shapeWidth.toFloat()) + max(1f, shapeHeight.toFloat()))
                        val sourceCell = measuredCell.coerceIn(pieceCell * 0.84f, pieceCell * 1.16f)
                        val sourceInset = sourceCell * 0.07f
                        val candidate = Fit(
                            cells = normalized,
                            startX = minPx - sourceInset,
                            startY = minPy - sourceInset,
                            cellSize = sourceCell,
                            score = score,
                            coverage = coverage
                        )
                        val currentBest = best
                        if (
                            currentBest == null || candidate.score > currentBest.score ||
                            (candidate.score == currentBest.score &&
                                candidate.coverage > currentBest.coverage)
                        ) {
                            best = candidate
                        }
                    }
                }
            }
            return best
        }

        return search(
            floatArrayOf(0.48f, 0.51f, 0.54f, 0.57f, 0.60f),
            floatArrayOf(0.06f, 0.14f, 0.22f)
        ) ?: search(
            floatArrayOf(0.48f, 0.51f, 0.54f, 0.57f, 0.60f),
            floatArrayOf(0.04f, 0.09f, 0.14f, 0.19f, 0.24f)
        )
    }

    private fun sampleCellConfidence(
        centerX: Float,
        centerY: Float,
        cellSize: Float,
        imageWidth: Int,
        imageHeight: Int,
        pixelReader: BoardSamplingPolicy.PixelReader
    ): Int {
        val offsets = floatArrayOf(-0.28f, -0.14f, 0f, 0.14f, 0.28f)
        var hits = 0
        for (dy in offsets) {
            for (dx in offsets) {
                if (
                    isStrictPixel(
                        imageWidth,
                        imageHeight,
                        (centerX + dx * cellSize).toInt(),
                        (centerY + dy * cellSize).toInt(),
                        pixelReader
                    )
                ) hits++
            }
        }
        if (
            isStrictPixel(
                imageWidth,
                imageHeight,
                centerX.toInt(),
                centerY.toInt(),
                pixelReader
            )
        ) hits += 3
        return hits
    }

    private fun isConnected(cells: List<Cell>): Boolean {
        if (cells.isEmpty()) return false
        if (cells.size == 1) return true
        if (isFourWayConnected(cells)) return true
        return isStraightDiagonal(cells)
    }

    private fun isFourWayConnected(cells: List<Cell>): Boolean {
        val keys = cells.map { it.x to it.y }.toHashSet()
        val visited = hashSetOf<Pair<Int, Int>>()
        val queue = java.util.ArrayDeque<Cell>()
        queue.add(cells.first())
        val directions = arrayOf(Cell(1, 0), Cell(-1, 0), Cell(0, 1), Cell(0, -1))
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current.x to current.y)) continue
            for (direction in directions) {
                val next = Cell(current.x + direction.x, current.y + direction.y)
                if ((next.x to next.y) in keys && (next.x to next.y) !in visited) {
                    queue.add(next)
                }
            }
        }
        return visited.size == keys.size
    }

    private fun isStraightDiagonal(cells: List<Cell>): Boolean {
        if (cells.size !in 2..5) return false
        val minX = cells.minOf { it.x }
        val minY = cells.minOf { it.y }
        val normalized = cells
            .map { Cell(it.x - minX, it.y - minY) }
            .distinctBy { it.x to it.y }
        if (normalized.size != cells.size) return false
        val width = normalized.maxOf { it.x } + 1
        val height = normalized.maxOf { it.y } + 1
        if (width != normalized.size || height != normalized.size) return false
        return normalized.all { it.x == it.y } ||
            normalized.all { it.x + it.y == normalized.size - 1 }
    }
}
