package com.xepgach

import android.graphics.Point
import android.util.Log
import com.xepgach.engine.BoardAutoDetectorPolicy
import com.xepgach.engine.BoardGeometryConsensusPolicy
import com.xepgach.engine.BoardSamplingPolicy
import com.xepgach.engine.PieceShapeFitterPolicy
import com.xepgach.engine.PieceSlotEvidencePolicy
import com.xepgach.engine.ScannerPixelPolicy
import java.nio.ByteBuffer

/**
 * Pure frame buffer scanner for board auto-detection, 9x9 cell occupancy, and bottom piece shapes
 * extracted from [XepGachSession].
 */
internal object XepGachBoardScanner {
    private const val TAG = "XepGach"

    data class BoardDetectionOutcome(
        val locked: Boolean,
        val consensusState: BoardGeometryConsensusPolicy.State,
        val left: Float = 0f,
        val top: Float = 0f,
        val size: Float = 0f
    )

    data class BoardScanOutcome(
        val ambiguousCells: Int,
        val cells: List<List<Int>>
    )

    data class BlocksScanOutcome(
        val blocks: List<BlockShape>,
        val ambiguousSlots: Int,
        val minCoverage: Float,
        val ambiguousSlotIndices: Set<Int> = emptySet(),
        val strongUnfittedSlots: Set<Int> = emptySet(),
        val totalSlotEvidence: Int = 0
    )

    fun readRgb(buffer: ByteBuffer, x: Int, y: Int, ps: Int, rs: Int): Int {
        val offset = y * rs + x * ps
        if (offset < 0 || offset + 2 >= buffer.limit()) return 0
        val red = buffer.get(offset).toInt() and 0xFF
        val green = buffer.get(offset + 1).toInt() and 0xFF
        val blue = buffer.get(offset + 2).toInt() and 0xFF
        return (red shl 16) or (green shl 8) or blue
    }

    fun detectBoard(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int,
        gridSize: Int,
        currentConsensus: BoardGeometryConsensusPolicy.State
    ): BoardDetectionOutcome {
        val geometry = BoardAutoDetectorPolicy.detect(
            width = width,
            height = height,
            pixelReader = BoardAutoDetectorPolicy.PixelReader { x, y ->
                readRgb(buffer, x, y, ps, rs)
            }
        ) ?: run {
            Log.w(TAG, "BOARD_DETECT_FAILED policy=v5 frame=${width}x$height")
            return BoardDetectionOutcome(
                locked = false,
                consensusState = BoardGeometryConsensusPolicy.State()
            )
        }

        val consensus = BoardGeometryConsensusPolicy.observe(
            state = currentConsensus,
            detected = BoardGeometryConsensusPolicy.Geometry(
                left = geometry.left,
                top = geometry.top,
                size = geometry.size
            )
        )
        if (!consensus.accepted) {
            Log.d(
                TAG,
                "BOARD_GEOMETRY_CONFIRMING " +
                    "count=${consensus.state.confirmations}/" +
                    "${BoardGeometryConsensusPolicy.REQUIRED_CONFIRMATIONS} " +
                    "left=${"%.1f".format(geometry.left)} " +
                    "top=${"%.1f".format(geometry.top)} " +
                    "size=${"%.1f".format(geometry.size)}"
            )
            return BoardDetectionOutcome(
                locked = false,
                consensusState = consensus.state
            )
        }

        val accepted = requireNotNull(consensus.state.geometry)
        Log.d(
            TAG,
            "BOARD_AUTO_LOCKED_V5 left=${"%.1f".format(accepted.left)} " +
                "top=${"%.1f".format(accepted.top)} " +
                "size=${"%.1f".format(accepted.size)} " +
                "cell=${"%.2f".format(accepted.size / gridSize)} " +
                "score=${"%.1f".format(geometry.verticalScore)}/" +
                "${"%.1f".format(geometry.horizontalScore)} seed=" +
                (geometry.seedScore?.let { "%.1f".format(it) } ?: "none")
        )
        return BoardDetectionOutcome(
            locked = true,
            consensusState = BoardGeometryConsensusPolicy.State(),
            left = accepted.left,
            top = accepted.top,
            size = accepted.size
        )
    }

    fun scanBoard(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int,
        boardLeft: Float,
        boardTop: Float,
        boardSize: Float,
        gridSize: Int
    ): BoardScanOutcome {
        val result = BoardSamplingPolicy.scan(
            imageWidth = width,
            imageHeight = height,
            geometry = BoardSamplingPolicy.Geometry(
                left = boardLeft,
                top = boardTop,
                size = boardSize,
                gridSize = gridSize
            ),
            pixelReader = BoardSamplingPolicy.PixelReader { x, y ->
                readRgb(buffer, x, y, ps, rs)
            }
        )
        val overlayNote = if (result.overlayMaskDetected || result.overlayFilteredCells > 0) {
            " overlayMask=${result.overlayMaskDetected} filtered=${result.overlayFilteredCells}"
        } else {
            ""
        }
        Log.d(
            TAG,
            "BOARD_STATE ambiguous=${result.ambiguousCells}$overlayNote\n" +
                result.rows().joinToString("\n")
        )
        return BoardScanOutcome(
            ambiguousCells = result.ambiguousCells,
            cells = result.cells
        )
    }

    fun scanBlocks(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int,
        boardLeft: Float,
        boardTop: Float,
        boardSize: Float,
        gridSize: Int,
        minPieceRescanCoverage: Float,
        minPieceScoreMargin: Int
    ): BlocksScanOutcome {
        val blocks = mutableListOf<BlockShape>()
        var ambiguousSlots = 0
        val ambiguousSlotIndices = linkedSetOf<Int>()
        val strongUnfittedSlots = linkedSetOf<Int>()
        var minCoverage = 1f
        var totalSlotEvidence = 0

        val boardCell = boardSize / gridSize.toFloat()
        val expectedPieceCell = boardCell * 0.54f
        val pixelReader = BoardSamplingPolicy.PixelReader { x, y ->
            readRgb(buffer, x, y, ps, rs)
        }

        for (slotIndex in 0 until 3) {
            val slotRegion = PieceSlotEvidencePolicy.slotRegion(
                imageWidth = width,
                imageHeight = height,
                boardLeft = boardLeft,
                boardTop = boardTop,
                boardSize = boardSize,
                gridSize = gridSize,
                slotIndex = slotIndex
            )
            val slotEvidence = PieceSlotEvidencePolicy.scan(
                imageWidth = width,
                imageHeight = height,
                region = slotRegion,
                expectedCell = expectedPieceCell,
                pixelReader = pixelReader
            )
            totalSlotEvidence += slotEvidence.strictSamples

            val detection = PieceShapeFitterPolicy.detect(
                imageWidth = width,
                imageHeight = height,
                region = slotRegion,
                expectedCell = expectedPieceCell,
                boardCell = boardCell,
                pixelReader = pixelReader
            )
            val fit = detection.best
            val secondBestFit = detection.secondBest
            if (fit == null) {
                if (slotEvidence.strong || slotEvidence.ambiguous) {
                    ambiguousSlots++
                    ambiguousSlotIndices += slotIndex
                    if (slotEvidence.strong) {
                        strongUnfittedSlots += slotIndex
                    }
                    Log.w(
                        TAG,
                        "PIECE_EVIDENCE_WITHOUT_FIT slot=$slotIndex " +
                            "strict=${slotEvidence.strictSamples}/" +
                            "${slotEvidence.totalSamples} ratio=" +
                            "${"%.4f".format(slotEvidence.ratio)} " +
                            "components=${detection.componentCount} clusters=${detection.clusterCount}"
                    )
                } else {
                    Log.d(
                        TAG,
                        "BLOCK slot=$slotIndex empty/rejected " +
                            "evidence=${slotEvidence.strictSamples}/" +
                            "${slotEvidence.totalSamples} components=${detection.componentCount} " +
                            "clusters=${detection.clusterCount}"
                    )
                }
                continue
            }

            minCoverage = minOf(minCoverage, fit.coverage)
            val scoreMargin =
                if (secondBestFit == null) Int.MAX_VALUE else fit.score - secondBestFit.score
            val differentCompetingShape =
                secondBestFit != null && secondBestFit.cells.toSet() != fit.cells.toSet()
            val ambiguousFit =
                fit.coverage < minPieceRescanCoverage ||
                    slotEvidence.ambiguous ||
                    !slotEvidence.strong ||
                    (differentCompetingShape && scoreMargin < minPieceScoreMargin)
            if (ambiguousFit) {
                ambiguousSlots++
                ambiguousSlotIndices += slotIndex
                Log.w(
                    TAG,
                    "PIECE_FIT_AMBIGUOUS slot=$slotIndex " +
                        "coverage=${"%.2f".format(fit.coverage)} " +
                        "evidence=${"%.4f".format(slotEvidence.ratio)} " +
                        "score=${fit.score} margin=$scoreMargin " +
                        "best=${fit.cells.joinToString { "(${it.x},${it.y})" }} " +
                        "second=${secondBestFit?.cells?.joinToString { "(${it.x},${it.y})" }}"
                )
            }

            blocks.add(
                BlockShape(
                    cells = fit.cells.map { Point(it.x, it.y) },
                    slotIndex = slotIndex,
                    startX = fit.startX,
                    startY = fit.startY,
                    cellSize = fit.cellSize
                )
            )

            Log.d(
                TAG,
                "BLOCK slot=$slotIndex cells=${fit.cells.size} " +
                    "shape=${fit.cells.joinToString { "(${it.x},${it.y})" }} " +
                    "cell=${"%.1f".format(fit.cellSize)} " +
                    "source=(${"%.1f".format(fit.startX)},${"%.1f".format(fit.startY)}) " +
                    "score=${fit.score} coverage=${"%.2f".format(fit.coverage)}"
            )
        }

        Log.d(
            TAG,
            "DETECTED_BLOCKS count=${blocks.size} " +
                "ambiguousSlots=$ambiguousSlots " +
                "minCoverage=${"%.2f".format(minCoverage)} " +
                blocks.sortedBy { it.slotIndex }.joinToString { block ->
                    "slot${block.slotIndex}:${block.cells.size}"
                }
        )
        return BlocksScanOutcome(
            blocks = blocks,
            ambiguousSlots = ambiguousSlots,
            minCoverage = minCoverage,
            ambiguousSlotIndices = ambiguousSlotIndices,
            strongUnfittedSlots = strongUnfittedSlots,
            totalSlotEvidence = totalSlotEvidence
        )
    }

    fun isBoardOccupiedPixel(
        buffer: ByteBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        ps: Int,
        rs: Int
    ): Boolean {
        if (x < 0 || x >= w || y < 0 || y >= h) return false
        val offset = y * rs + x * ps
        if (offset < 0 || offset + 2 >= buffer.limit()) return false
        val r = buffer.get(offset).toInt() and 0xFF
        val g = buffer.get(offset + 1).toInt() and 0xFF
        val b = buffer.get(offset + 2).toInt() and 0xFF
        return ScannerPixelPolicy.isBoardOccupiedPixel(r, g, b)
    }
}
