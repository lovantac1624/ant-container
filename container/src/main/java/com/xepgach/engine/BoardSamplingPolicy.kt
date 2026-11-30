package com.xepgach.engine

/**
 * Pure 9x9 board sampler shared by Android runtime and local JVM fixture tests.
 * RGB values are packed as 0xRRGGBB.
 */
object BoardSamplingPolicy {
    data class Geometry(
        val left: Float,
        val top: Float,
        val size: Float,
        val gridSize: Int = 9
    )

    fun interface PixelReader {
        fun rgbAt(x: Int, y: Int): Int
    }

    data class Result(
        val cells: List<List<Int>>,
        val sampleHits: List<List<Int>>,
        val ambiguousCells: Int,
        val overlayMaskDetected: Boolean = false,
        val overlayFilteredCells: Int = 0
    ) {
        fun rows(): List<String> = cells.map { row -> row.joinToString(separator = "") }
    }

    fun scan(
        imageWidth: Int,
        imageHeight: Int,
        geometry: Geometry,
        pixelReader: PixelReader
    ): Result {
        val gridSize = geometry.gridSize.coerceAtLeast(1)
        if (imageWidth <= 0 || imageHeight <= 0 || geometry.size <= 0f) {
            return Result(
                cells = List(gridSize) { List(gridSize) { 0 } },
                sampleHits = List(gridSize) { List(gridSize) { 0 } },
                ambiguousCells = gridSize * gridSize
            )
        }

        val overlayMask = BoardOverlayMaskPolicy.detectRightEdgeIconMask(
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            geometry = geometry,
            pixelReader = pixelReader
        )
        var ambiguousCount = 0
        var overlayFilteredCells = 0
        val rows = ArrayList<List<Int>>(gridSize)
        val hitRows = ArrayList<List<Int>>(gridSize)

        for (row in 0 until gridSize) {
            val cells = ArrayList<Int>(gridSize)
            val hitsForRow = ArrayList<Int>(gridSize)
            for (col in 0 until gridSize) {
                val evaluation = BoardOverlayMaskPolicy.evaluateCell(
                    imageWidth = imageWidth,
                    imageHeight = imageHeight,
                    geometry = geometry,
                    row = row,
                    col = col,
                    overlayMask = overlayMask,
                    pixelReader = pixelReader
                )
                if (evaluation.ambiguous) ambiguousCount++
                if (evaluation.maskedSamples > 0 || evaluation.splitFiltered) {
                    overlayFilteredCells++
                }
                cells += if (evaluation.occupied) 1 else 0
                hitsForRow += evaluation.hits
            }
            rows += cells
            hitRows += hitsForRow
        }

        return Result(
            cells = rows,
            sampleHits = hitRows,
            ambiguousCells = ambiguousCount,
            overlayMaskDetected = overlayMask != null,
            overlayFilteredCells = overlayFilteredCells
        )
    }
}
