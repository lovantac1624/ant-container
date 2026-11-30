package com.xepgach

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.*
import android.util.Log
import android.view.*
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import vn.antcontainer.LaunchDiagnostics
import vn.antcontainer.OverlayDisplayContext
import vn.antcontainer.R
import com.xepgach.engine.AutoLearningPolicy
import com.xepgach.engine.AutoRecoveryPolicy
import com.xepgach.engine.CalibrationPolicy
import com.xepgach.engine.CalibrationSelectionPolicy
import com.xepgach.engine.CalibrationContextPolicy
import com.xepgach.engine.DragAttemptPolicy
import com.xepgach.engine.PostDropPolicy
import com.xepgach.engine.PostDropBudgetPolicy
import com.xepgach.engine.SourceConsumptionPolicy
import com.xepgach.engine.ScannerPixelPolicy
import com.xepgach.engine.ScanValidationPolicy
import com.xepgach.engine.ScanFrameConsensusPolicy
import com.xepgach.engine.RecoveryKeyPolicy
import com.xepgach.engine.BoardGeometryConsensusPolicy
import com.xepgach.engine.VisualDragServoPolicy
import com.xepgach.learning.ExactCellMemory
import com.xepgach.learning.ExactCellMemoryRepository
import com.xepgach.learning.PreviewMemory
import com.xepgach.learning.PreviewMemoryRepository
import com.xepgach.learning.RecoveryStateRepository
import com.xepgach.learning.SharedPreferencesPreviewMemoryStore
import com.xepgach.learning.SharedLearningClient
import com.xepgach.engine.BlockBotAdapter
import com.xepgach.engine.BlokieSolver
import java.nio.ByteBuffer

internal class XepGachSession(
    private val context: Context,
    private val host: XepGachHost
) {

    companion object {
        private const val TAG = "XepGach"

        const val ACTION_START_CAPTURE = "com.xepgach.action.START_CAPTURE"
        const val ACTION_STOP_AUTOMATION = "com.xepgach.action.STOP_AUTOMATION"
        const val ACTION_EXIT_SERVICE = "com.xepgach.action.EXIT_SERVICE"
        const val EXTRA_RESULT_CODE = "RESULT_CODE"
        const val EXTRA_DATA_INTENT = "DATA_INTENT"

        @Volatile
        var isRunning: Boolean = false
            private set

        const val REF_WIDTH = 1080f
        const val REF_HEIGHT = 2400f

        const val GRID_SIZE = 9

        const val BOARD_LEFT = 40f
        const val BOARD_TOP = 430f
        const val BOARD_SIZE = 1000f

        // Luôn tìm bàn 9x9 theo các đường lưới thật của game. Không sử dụng tọa độ
        // 1080x2400 để tiếp tục quét nếu detector không khóa được bàn.
        private const val FAST_FIXED_BOARD = false
        // BLOKIE-STYLE SOLVER:
        // Tính kế hoạch cho toàn bộ tối đa 3 mảnh, nhưng overlay chỉ vẽ bước đầu tiên.
        private const val SOLVER_MAX_DEPTH = 3
        // Ngân sách thích ứng: bàn thoáng dừng sớm, bàn gần đầy được tính lâu hơn.
        private const val SOLVER_BUDGET_ONE_PIECE_MS = 120L
        private const val SOLVER_BUDGET_TWO_PIECES_MS = 300L
        private const val SOLVER_BUDGET_NORMAL_MS = 430L
        private const val SOLVER_BUDGET_DENSE_MS = 560L
        private const val SOLVER_BUDGET_CRITICAL_MS = 720L
        private const val SOLVER_STAGNATION_NORMAL_MS = 70L
        private const val SOLVER_STAGNATION_DENSE_MS = 100L

        // Quét lại tự động khi số mảnh thay đổi bất thường hoặc frame đầu chưa ổn định.
        private const val MAX_SCAN_RETRIES = 8
        private const val INITIAL_STABILITY_DELAY_MS = 170L
        private const val RESCAN_DELAY_MS = 220L
        private const val VD_INITIAL_STABILITY_DELAY_MS = 120L
        private const val VD_RESCAN_DELAY_MS = 180L
        private const val VD_SCAN_DEFAULT_MIN_STABLE_MS = 160L
        private const val VD_NEW_BATCH_CONFIRMATIONS = 3
        private const val VD_NEW_BATCH_MIN_STABLE_MS = 500L

        // CLEAN CAPTURE MODE:
        // Khi bấm START, ẩn toàn bộ overlay/nút nổi trong lúc chụp để bot không tự nhận nhầm
        // màu gợi ý cũ, khung debug, nút START/STOP/EXIT thành block thật.
        private const val CLEAN_CAPTURE_DELAY_MS = 150L
        private const val VD_CLEAN_CAPTURE_DELAY_MS = 16L
        private const val VD_PRE_DRAG_DELAY_MS = 25L

        // Không để giao diện đứng mãi nếu hệ thống không trả frame.
        private const val CAPTURE_TIMEOUT_MS = 3000L

        // SCORE REWARD POPUP:
        // Khi đạt mốc điểm, game phủ một vòng sáng xanh và yêu cầu chạm để tiếp tục.
        // Không được quét board/mảnh trong frame này vì modal làm sai lưới 9x9.
        private const val REWARD_POPUP_RESCAN_DELAY_MS = 950L
        private const val VD_REWARD_POPUP_RESCAN_DELAY_MS = 650L
        private const val REWARD_POPUP_TAP_DURATION_MS = 220L
        private const val REWARD_POPUP_MAX_TAP_ATTEMPTS = 5

        // WINNER / CHALLENGE-AGAIN POPUP:
        // Sau khi hoàn thành, game hiện popup WINNER với nút "Khiêu chiến lại".
        // Popup này không có vòng sáng xanh như cửa sổ nhận thưởng, nên cần detector riêng
        // dựa trên tiêu đề vàng + cặp nút xanh/cam phía dưới.
        private const val WINNER_POPUP_RESCAN_DELAY_MS = 1100L
        private const val VD_WINNER_POPUP_RESCAN_DELAY_MS = 750L

        // Bản hint-only chỉ cần vẽ nước gợi ý, không vẽ debug board/block quá nhiều.
        private const val SHOW_DEBUG_BOARD_STATE = false

        // Khung 9x9 chỉnh tay được lưu riêng theo từng độ phân giải màn hình.
        private const val BOARD_CALIBRATION_PREFS = "xepgach_board_calibration"
        private const val BOARD_CALIBRATION_STEP_DIVISOR = 240f

        private const val PLAY_MODE_PREFS = "xepgach_play_mode"
        private const val PREF_EXACT_BLIND_DROP = "exact_blind_drop"
        private const val EXACT_CELL_MEMORY_PREFS = "xepgach_exact_cell_memory_v1"
        private const val AUTO_DRAG_WAIT_AFTER_DROP_MS = 1200L
        private const val VD_AUTO_DRAG_WAIT_AFTER_DROP_MS = 520L
        private const val VD_AUTO_DRAG_WAIT_AFTER_CLEAR_DROP_MS = 1200L
        private const val AUTO_DRAG_GESTURE_DURATION_MS = 1000L
        private const val AUTO_DRAG_RETRY_GESTURE_DURATION_MS = 1350L
        private const val AUTO_DRAG_RETURN_TO_TRAY_DURATION_MS = 750L
        private const val AUTO_DRAG_RETRY_DELAY_MS = 320L

        // Phần nâng mảnh dùng mô hình Woodoku theo width x height.
        // Residual theo shape chỉ dùng cho sai khác đã được exact-placement xác nhận.
        // Gesture luôn kết thúc ở tâm một ô preview, không sát đường lưới.
        private const val AUTO_DRAG_DROP_Y_OFFSET_CELLS = 0.00f

        // Giữ mảnh một lúc trước khi di chuyển để game kịp chuyển sang trạng thái kéo.
        private const val AUTO_DRAG_HOLD_MS = 320L
        private const val AUTO_DRAG_DESTINATION_HOLD_MS = 240L

        private const val AUTO_DRAG_ADAPTIVE_PREFS = "xepgach_visual_align_v26"
        private const val AUTO_DRAG_MAX_OFFSET_ATTEMPTS = 12
        private const val AUTO_DRAG_MAX_TOTAL_ATTEMPTS = 24
        private const val AUTO_DRAG_RELEASE_CELL_CENTER = 0.50f

        // VISUAL CLOSED-LOOP DRAG:
        // Giữ ngón tay tại đích, chụp preview của game, căn lại rồi mới nhả.
        private const val VISUAL_ALIGN_CAPTURE_DELAY_MS = 140L
        private const val VD_VISUAL_ALIGN_CAPTURE_DELAY_MS = 75L
        private const val VISUAL_ALIGN_MAX_ADJUSTMENTS = 7
        private const val VISUAL_ALIGN_MAX_SEARCH_STEPS = 20
        private const val AUTO_FAILED_SLOT_RETRY_BASE_MS = 2500L
        private const val AUTO_FAILED_SLOT_RETRY_MAX_MS = 15000L
        private const val POST_DROP_VERIFY_INTERVAL_MS = 320L
        private const val VD_POST_DROP_VERIFY_INTERVAL_MS = 180L
        private const val VD_POST_DROP_FAST_CONFIRM_INTERVAL_MS = 90L
        private const val POST_DROP_STABLE_FRAMES = 2
        private const val POST_DROP_SOURCE_STABLE_FRAMES = 2
        private const val POST_DROP_MAX_AMBIGUOUS_FRAMES = 6
        private const val POST_DROP_MAX_BLANK_FRAMES = 14
        private const val POST_DROP_MAX_AMBIGUOUS_BOARD_CELLS = 3
        private const val MAX_AMBIGUOUS_BOARD_CELLS = 4
        private const val MIN_PIECE_RESCAN_COVERAGE = 0.86f
        private const val MIN_PIECE_SCORE_MARGIN = 140
        private const val VISUAL_ALIGN_DIFF_THRESHOLD = 18
        private const val VISUAL_ALIGN_RELEASE_HOLD_MS = 240L
        private const val VISUAL_ALIGN_EDGE_RELEASE_HOLD_MS = 180L
        private const val VD_RELEASE_HOLD_MS = 50L
        private const val VISUAL_ALIGN_EDGE_WEAK_MAX_FRAMES = 3

        /*
         * Full Auto learning:
         * mọi shape, kể cả shape phức tạp, đều được tự kéo. Sau mỗi lần thả,
         * board thực tế phải khớp chính xác board solver dự đoán mới lưu offset.
         * Giữ nguyên tên SharedPreferences cũ để không làm mất dữ liệu đã học.
         */
        private const val FULL_AUTO_LEARNING_PREFS = "xepgach_full_auto_learning_v26"
        private const val FULL_AUTO_RECOVERY_PREFS = "xepgach_full_auto_recovery_v1"

        /*
         * WoodokuAI-style placement model:
         * use a 3x3 reference hotspot, then move that hotspot according to
         * the detected piece bounding-box width and height.
         *
         * These are board-cell units adapted to this game, not fixed pixels,
         * so they continue working after board calibration and on other screens.
         */
        private const val WOODOKU_MODEL_REFERENCE_WIDTH = 3
        private const val WOODOKU_MODEL_REFERENCE_HEIGHT = 3
        private const val WOODOKU_MODEL_TOUCH_X_3X3_CELLS = 1.50f
        private const val WOODOKU_MODEL_TOUCH_Y_3X3_CELLS = 2.50f
        private const val WOODOKU_MODEL_PER_WIDTH_CELL_X = 1.00f
        private const val WOODOKU_MODEL_PER_HEIGHT_CELL_Y = 1.00f
        private const val WOODOKU_MODEL_MIN_TOUCH_X_CELLS = 0.25f
    }

    private var floatingPanel: XepGachFloatingPanel? = null
    private val floatingView: View? get() = floatingPanel?.floatingView
    private val emergencyView: View? get() = floatingPanel?.emergencyView
    private var overlayView: View? = null

    private var autoDragMode = false
    private var exactBlindDropEnabled = false
    private var autoDragScheduled = false
    private var autoPlayRunning = false

    // Mọi lỗi Full Auto dùng chung RecoveryStateRepository theo shape/context.
    // Không giữ một hệ quarantine riêng trong RAM vì nó sẽ mất khi service restart.

    // ACCESSIBILITY_DRAG_COMPLETED chỉ có nghĩa Android đã phát gesture, không có
    // nghĩa game đã nhận mảnh. Dùng fingerprint trước/sau để xác minh.
    private var pendingDragFingerprint = ""
    private var pendingDragBoardHashBefore = ""
    private var pendingDragBoardOccupiedBefore = 0
    private var pendingDragVerification = false
    private var pendingDragSourceSlotIndex = -1
    private var pendingDragPieceCountBefore = 0
    private var pendingDragPieceSignatureBefore = ""

    private var pendingDragMove: BestMove? = null
    private var pendingDragBlock: BlockShape? = null
    private var pendingDragShapeKey = ""
    private var pendingDragAttemptIndex = 0
    private var pendingDragTotalAttemptCount = 0
    private var pendingDragOffsetXCells = 0f
    private var pendingDragOffsetYCells = 0f
    private var pendingDragCandidates: List<Pair<Float, Float>> = emptyList()
    private var pendingDragSourceCandidates: List<Point> = emptyList()
    private var pendingDragSourceOriginalIndices: List<Int> = emptyList()
    private var pendingDragSourceIndex = 0
    private var pendingAppliedPreviewRowDelta = 0
    private var pendingAppliedPreviewColDelta = 0
    private var pendingPreviewLearnRowDelta = 0
    private var pendingPreviewLearnColDelta = 0
    private var pendingPreviewLearnValid = false
    private var pendingPreviewMemoryKey = ""
    private var pendingExactMemory: ExactCellMemory? = null
    private var pendingExactMemoryApplied = false
    private var pendingExactMemoryFastLock = false
    private var pendingExactMemoryBlindDrop = false
    private var pendingExactMemorySlotSpecific = false

    // Không chỉ kiểm tra "bàn có thay đổi", mà phải đúng chính xác trạng thái
    // solver dự đoán sau khi đặt và xóa hàng/cột/vùng 3x3.
    private var pendingDragExpectedBoardHash = ""
    private var pendingDragExpectedBoard: Array<IntArray>? = null
    private var pendingDragPreClearBoard: Array<IntArray>? = null
    private var pendingDragClearsLines = false
    private var pendingPostDropLastBoardHash = ""
    private var pendingPostDropStableCount = 0
    private var pendingPostDropFrameCount = 0
    private var pendingPostDropAmbiguousFrameCount = 0
    private var pendingPostDropBlankFrameCount = 0
    private var pendingPostDropSourceConsumedStableCount = 0

    // Visual servo: không nhả mảnh cho tới khi preview trên bàn trùng gợi ý.
    @Volatile
    private var visualAlignmentCaptureRequested = false
    private var lastBoardCellColors = IntArray(GRID_SIZE * GRID_SIZE)
    private var visualBaselineColors = IntArray(0)
    private var visualBaselineBoard: Array<IntArray>? = null
    private var visualBaseTargetX = 0f
    private var visualBaseTargetY = 0f
    private var visualBaseReleaseRow = 0
    private var visualBaseReleaseCol = 0
    private var visualCurrentTargetX = 0f
    private var visualCurrentTargetY = 0f
    private var visualSourceX = 0f
    private var visualSourceY = 0f
    private var visualCurrentReleaseRow = 0
    private var visualCurrentReleaseCol = 0
    private var visualAdjustmentCount = 0
    private var visualServoState = VisualDragServoPolicy.ServoState()
    private val pendingRejectedReleasePoints =
        mutableListOf<VisualDragServoPolicy.RejectedReleasePoint>()
    private var visualSearchIndex = 0
    private var visualNoPreviewCount = 0
    private var visualEdgeWeakFrameCount = 0
    private var visualEdgeInsetApplied = false
    private var visualStableMatchCount = 0
    private var visualStableMatchRow = Int.MIN_VALUE
    private var visualStableMatchCol = Int.MIN_VALUE
    private var boardCalibrationMode = false
    private var savedBoardCalibrationActive = false

    private var calibrationOriginalLeft = BOARD_LEFT
    private var calibrationOriginalTop = BOARD_TOP
    private var calibrationOriginalSize = BOARD_SIZE

    @Volatile
    var isSessionRunning: Boolean = false
        private set

    fun isAutoPlayActive(): Boolean = autoPlayRunning && !emergencyStopRequested && !serviceDestroying
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scheduler = XepGachCoroutineScheduler()
    val sessionPhase get() = scheduler.phase
    private val movePlanner by lazy { XepGachMovePlanner(blokieSolver, GRID_SIZE) }
    private var serviceDestroying = false

    @Volatile
    private var emergencyStopRequested = false

    @Volatile
    private var capturePipelineReady = false

    @Volatile
    private var captureRequested = false

    @Volatile
    private var isProcessing = false

    @Volatile
    private var cleanCaptureActive = false
    private var hasHintToShow = false
    private var waitingUserMove = false
    private var lastBoardHash = ""
    private var lastStableBoardHash = ""
    private var lastStableBlockCount = -1
    private var lastStablePieceSignature = ""
    private var scanRetryCount = 0
    private var previousAttemptFingerprint = ""
    private var previousAttemptFingerprintCount = 0
    private var previousAttemptFingerprintFirstSeenElapsedMs = 0L
    private var nextPersistentRecoveryWakeupEpochMs = 0L
    private var boardRedetectAttempted = false
    private var scaleX = 1f
    private var scaleY = 1f

    // Kích thước hệ tọa độ của frame MediaProjection. Overlay sẽ scale từ hệ
    // tọa độ này sang kích thước View thực tế để không lệch trên máy có tai thỏ,
    // thanh điều hướng hoặc tỉ lệ màn hình khác máy tham chiếu.
    private var captureFrameWidth = 0
    private var captureFrameHeight = 0

    private var lastActionTime = 0L

    @Volatile
    private var rewardPopupDismissInProgress = false

    private var rewardPopupTapAttempts = 0
    private var winnerPopupHighConfidence = false
    private var winnerPopupIsLoseScreen = false
    private var lastRewardPopupDetectedAt = 0L

    // Last detected reward-popup geometry in capture coordinates. These values
    // let the tap handler target the real popup instead of fixed screen ratios.
    private var rewardPopupMinX = -1
    private var rewardPopupMinY = -1
    private var rewardPopupMaxX = -1
    private var rewardPopupMaxY = -1
    private var rewardPopupCenterX = Float.NaN
    private var rewardPopupCenterY = Float.NaN

    private fun handleCaptureTimeout() {
        if (isProcessing && captureRequested) {
            captureRequested = false
            isProcessing = false

            if (visualAlignmentCaptureRequested) {
                visualAlignmentCaptureRequested = false
                Log.e(
                    TAG,
                    "VISUAL_ALIGN_CAPTURE_TIMEOUT after=${CAPTURE_TIMEOUT_MS}ms"
                )
                returnHeldPieceAndRetrySource("không nhận được frame preview")
            } else {
                Log.e(
                    TAG,
                    "ONE_STEP timeout: không nhận được frame trong " +
                        "${CAPTURE_TIMEOUT_MS}ms"
                )
                exitCleanCaptureMode()
                scheduler.transitionTo(XepGachSessionPhase.Idle)
                updateStatus("Quét bị timeout, hãy bấm Start lại")
            }
        }
    }

    private val boardState = Array(9) { IntArray(9) }
    private val currentBlocks = mutableListOf<BlockShape>()
    private var currentBoardAmbiguousCells = 0
    private var currentPieceAmbiguousSlots = 0
    private var currentPieceAmbiguousSlotIndices: Set<Int> = emptySet()
    private var currentPieceStrongUnfittedSlots: Set<Int> = emptySet()
    private var currentPieceTotalSlotEvidence = 0
    private var currentPieceMinCoverage = 1f

    private val suggestedMoves = mutableListOf<BestMove>()

    // Exact Blokie evaluator/search. It considers every order and every legal placement.
    private val blokieSolver = BlokieSolver()

    private var detectedBoardLeft = BOARD_LEFT
    private var detectedBoardTop = BOARD_TOP
    private var detectedBoardSize = BOARD_SIZE
    private var boardLocked = false
    private var boardGeometryConsensusState = BoardGeometryConsensusPolicy.State()

    // Có hai chế độ: chỉ gợi ý hoặc tự kéo bằng AccessibilityService.

    fun start() {
        if (isSessionRunning || serviceDestroying) return
        if (!host.canShowUi()) {
            Log.e(TAG, "OVERLAY_ERROR permission_missing")
            host.onExitRequested()
            return
        }

        try {
            initViews()
            host.attachViews(floatingView, emergencyView, overlayView)
            isSessionRunning = true
            initializeFrameGeometryIfNeeded()
            Log.d(TAG, "SESSION_READY id=${host.sessionId} sdk=${Build.VERSION.SDK_INT}")
        } catch (error: Exception) {
            Log.e(TAG, "SESSION_ERROR create_failed", error)
            LaunchDiagnostics.record("XepGachSession create failed (${host.sessionId}): ${error.javaClass.simpleName}: ${error.message}")
            mainHandler.post {
                OverlayDisplayContext.showToast(
                    context,
                    "Lỗi bật Xếp Gạch: ${error.javaClass.simpleName}",
                    Toast.LENGTH_SHORT
                )
            }
            removeOverlayViews()
            host.onExitRequested()
        }
    }

    private fun initializeFrameGeometryIfNeeded() {
        val bounds = host.currentOverlayBounds()
        if (bounds.width() > 0 && bounds.height() > 0) {
            initializeFrameGeometry(
                frameWidth = bounds.width(),
                frameHeight = bounds.height(),
                densityDpi = context.resources.displayMetrics.densityDpi
            )
        }
    }

    fun initializeFrameGeometry(frameWidth: Int, frameHeight: Int, densityDpi: Int) {
        val w = frameWidth.coerceAtLeast(1)
        val h = frameHeight.coerceAtLeast(1)
        scaleX = w / REF_WIDTH
        scaleY = h / REF_HEIGHT
        captureFrameWidth = w
        captureFrameHeight = h

        Log.d(TAG, "session=${host.sessionId} frame=${w}x${h} densityDpi=$densityDpi")
        Log.d(TAG, "scaleX=$scaleX scaleY=$scaleY")

        detectedBoardLeft = BOARD_LEFT * scaleX
        detectedBoardTop = BOARD_TOP * scaleY
        detectedBoardSize = BOARD_SIZE * scaleX
        boardLocked = FAST_FIXED_BOARD
        boardGeometryConsensusState = BoardGeometryConsensusPolicy.State()

        loadSavedBoardCalibration()
        capturePipelineReady = host.isCaptureReady()
    }

    private fun initViews() {
        val panel = XepGachFloatingPanel(
            context = context,
            host = host,
            versionName = currentVersionName(),
            callbacks = object : XepGachFloatingPanel.Callbacks {
                override fun onStartClicked() = handleStartButtonClicked()
                override fun onTogglePlayMode() = togglePlayMode()
                override fun onToggleOneShotMode() = toggleOneShotMode()
                override fun onToggleCalibration() {
                    if (boardCalibrationMode) cancelBoardCalibration() else beginBoardCalibration()
                }
                override fun onMoveCalibration(dx: Float, dy: Float) {
                    val step = boardCalibrationStep()
                    moveBoardCalibration(dx * step, dy * step)
                }
                override fun onSaveCalibration() = saveBoardCalibration()
                override fun onCancelCalibration() = cancelBoardCalibration()
                override fun onStopClicked(source: String) = stopAutomationImmediately(source)
                override fun onExitClicked(source: String) = exitServiceImmediately(source)
            }
        )
        floatingPanel = panel
        loadPlayMode()
        panel.createViews(autoDragMode, exactBlindDropEnabled)
        showOverlay()
    }

    private fun loadPlayMode() {
        val prefs = context.getSharedPreferences(
            PLAY_MODE_PREFS,
            Context.MODE_PRIVATE
        )
        autoDragMode = prefs.getBoolean("auto_drag", false)
        exactBlindDropEnabled = prefs.getBoolean(PREF_EXACT_BLIND_DROP, false)
        refreshPlayModeButton()
        refreshOneShotModeButton()
    }

    private fun refreshPlayModeButton() {
        floatingPanel?.refreshPlayModeButton(autoDragMode)
    }

    private fun refreshOneShotModeButton() {
        floatingPanel?.refreshOneShotModeButton(exactBlindDropEnabled)
    }

    private fun toggleOneShotMode() {
        if (boardCalibrationMode) {
            updateStatus("Hãy lưu hoặc hủy chỉnh khung 9x9 trước")
            return
        }
        exactBlindDropEnabled = !exactBlindDropEnabled
        context.getSharedPreferences(
            PLAY_MODE_PREFS,
            Context.MODE_PRIVATE
        ).edit().putBoolean(PREF_EXACT_BLIND_DROP, exactBlindDropEnabled).apply()
        refreshOneShotModeButton()
        updateStatus(
            if (exactBlindDropEnabled) {
                "1-Shot M2: Nhả mù khi đủ tin cậy"
            } else {
                "1-Shot M1: Xác nhận nhanh 1 frame"
            }
        )
        Log.d(TAG, "ONE_SHOT_MODE sid=${host.sessionId} blindDrop=$exactBlindDropEnabled")
    }

    private fun togglePlayMode() {
        if (boardCalibrationMode || isProcessing || autoDragScheduled) {
            updateStatus("Chờ thao tác hiện tại hoàn tất rồi đổi chế độ")
            return
        }

        autoDragMode = !autoDragMode
        context.getSharedPreferences(
            PLAY_MODE_PREFS,
            Context.MODE_PRIVATE
        ).edit().putBoolean("auto_drag", autoDragMode).apply()
        refreshPlayModeButton()

        if (!autoDragMode) {
            autoPlayRunning = false
            scheduler.cancelAutoLoop()
            emergencyView?.visibility = View.GONE
        }

        if (autoDragMode && !host.gestureDispatcher.isReady()) {
            updateStatus("Hãy bật Auto Click / Trợ năng để dùng Tự kéo")
            host.onMissingAccessibility()
        } else {
            updateStatus(
                if (autoDragMode) "Đã bật Full Auto" else "Đã chuyển sang Gợi ý"
            )
        }

        Log.d(TAG, "PLAY_MODE autoDrag=$autoDragMode")
    }

    private fun scheduleAutoLoopScan(
        reason: String,
        delayMs: Long = 650L
    ) {
        if (!autoPlayRunning || !autoDragMode || serviceDestroying) return

        scheduler.scheduleAutoLoop(
            delayMs = delayMs,
            shouldContinue = { !emergencyStopRequested && autoPlayRunning && autoDragMode && !serviceDestroying },
            isBusy = { isProcessing || autoDragScheduled },
            onReady = { handleStartButtonClicked() }
        )
        Log.d(TAG, "FULL_AUTO_NEXT_SCAN reason=$reason delayMs=$delayMs")
    }

    private fun clearPendingDragState() {
        pendingDragVerification = false
        pendingDragFingerprint = ""
        pendingDragBoardHashBefore = ""
        pendingDragBoardOccupiedBefore = 0
        pendingDragSourceSlotIndex = -1
        pendingDragPieceCountBefore = 0
        pendingDragPieceSignatureBefore = ""
        pendingDragMove = null
        pendingDragBlock = null
        pendingDragShapeKey = ""
        pendingDragAttemptIndex = 0
        pendingDragTotalAttemptCount = 0
        pendingDragCandidates = emptyList()
        pendingDragSourceCandidates = emptyList()
        pendingDragSourceOriginalIndices = emptyList()
        pendingDragSourceIndex = 0
        pendingAppliedPreviewRowDelta = 0
        pendingAppliedPreviewColDelta = 0
        pendingPreviewLearnRowDelta = 0
        pendingPreviewLearnColDelta = 0
        pendingPreviewLearnValid = false
        pendingPreviewMemoryKey = ""
        pendingExactMemory = null
        pendingExactMemoryApplied = false
        pendingExactMemoryFastLock = false
        pendingExactMemoryBlindDrop = false
        pendingExactMemorySlotSpecific = false
        pendingDragExpectedBoardHash = ""
        pendingDragExpectedBoard = null
        pendingDragPreClearBoard = null
        pendingDragClearsLines = false
        pendingPostDropLastBoardHash = ""
        pendingPostDropStableCount = 0
        pendingPostDropFrameCount = 0
        pendingPostDropAmbiguousFrameCount = 0
        pendingPostDropBlankFrameCount = 0
        pendingPostDropSourceConsumedStableCount = 0
        visualAlignmentCaptureRequested = false
        visualBaselineColors = IntArray(0)
        visualBaselineBoard = null
        visualBaseTargetX = 0f
        visualBaseTargetY = 0f
        visualBaseReleaseRow = 0
        visualBaseReleaseCol = 0
        visualCurrentTargetX = 0f
        visualCurrentTargetY = 0f
        visualSourceX = 0f
        visualSourceY = 0f
        visualCurrentReleaseRow = 0
        visualCurrentReleaseCol = 0
        visualAdjustmentCount = 0
        visualServoState = VisualDragServoPolicy.ServoState()
        pendingRejectedReleasePoints.clear()
        visualSearchIndex = 0
        visualNoPreviewCount = 0
        visualEdgeWeakFrameCount = 0
        visualEdgeInsetApplied = false
        visualStableMatchCount = 0
        visualStableMatchRow = Int.MIN_VALUE
        visualStableMatchCol = Int.MIN_VALUE
    }

    /**
     * Điểm chạm nguồn phải nằm trên một ô thật để game nhận thao tác.
     * Sau khi giữ, game tự căn mảnh theo tâm hình; vì vậy điểm đích phải là
     * tâm hình học của toàn bộ mảnh tại placement, không phải ô đã chạm.
     */

    private fun isReverseLThreeShape(block: BlockShape): Boolean =
        XepGachDragModel.isReverseLThreeShape(block.cells)

    private fun isBottomRightLFourShape(block: BlockShape): Boolean =
        XepGachDragModel.isBottomRightLFourShape(block.cells)

    private fun isRightTopJFourShape(block: BlockShape): Boolean =
        XepGachDragModel.isRightTopJFourShape(block.cells)

    private fun dragShapeKey(block: BlockShape): String =
        XepGachDragModel.dragShapeKey(block.cells)

    private fun woodokuSizeHotspot(block: BlockShape): Pair<Float, Float> =
        XepGachDragModel.woodokuSizeHotspot(block.cells)

    private fun preferredDragOffset(block: BlockShape): Pair<Float, Float> =
        XepGachDragModel.preferredDragOffset(block.cells)

    private fun releaseCellOffsetFor(
        block: BlockShape,
        residual: Pair<Float, Float>
    ): Pair<Int, Int> = XepGachDragModel.releaseCellOffsetFor(block.cells, residual)

    private fun adaptiveDragCandidates(
        block: BlockShape,
        learned: Pair<Float, Float>? = null
    ): List<Pair<Float, Float>> = XepGachDragModel.adaptiveDragCandidates(
        cells = block.cells,
        learned = learned,
        maxCandidates = AUTO_DRAG_MAX_OFFSET_ATTEMPTS
    )

    private fun fullAutoLearningPrefs() =
        context.getSharedPreferences(FULL_AUTO_LEARNING_PREFS, Context.MODE_PRIVATE)

    private val previewMemoryRepository: PreviewMemoryRepository by lazy {
        PreviewMemoryRepository(
            SharedPreferencesPreviewMemoryStore(context, AUTO_DRAG_ADAPTIVE_PREFS)
        )
    }

    private val exactCellMemoryRepository: ExactCellMemoryRepository by lazy {
        ExactCellMemoryRepository(
            SharedPreferencesPreviewMemoryStore(context, EXACT_CELL_MEMORY_PREFS)
        )
    }

    private val recoveryStateRepository: RecoveryStateRepository by lazy {
        RecoveryStateRepository(
            SharedPreferencesPreviewMemoryStore(context, "${FULL_AUTO_RECOVERY_PREFS}_${host.sessionId}")
        )
    }

    private val sharedLearningClient: SharedLearningClient by lazy {
        SharedLearningClient(context.applicationContext)
    }

    /**
     * Đánh dấu shape đã từng được đặt đúng. Cờ này chỉ phục vụ log/chẩn đoán;
     * Full Auto không dùng nó để chặn shape chưa học.
     */
    private fun markShapeAutoLearned(shapeKey: String) {
        if (shapeKey.isEmpty()) return

        fullAutoLearningPrefs().edit()
            .putBoolean("${shapeKey}_trusted", true)
            .remove("${shapeKey}_blocked")
            .apply()

        Log.d(TAG, "FULL_AUTO_SHAPE_LEARNED shape=$shapeKey")
    }

    private fun clearPreviewMemory(memoryKey: String) {
        if (memoryKey.isEmpty()) return
        previewMemoryRepository.clearCalibration(memoryKey)
        Log.w(TAG, "PREVIEW_MEMORY_CALIBRATION_CLEARED key=$memoryKey")
    }

    private fun recordPreviewFailure(
        memoryKey: String,
        misplaced: Boolean,
        affectCalibration: Boolean = true
    ) {
        val result = previewMemoryRepository.recordFailure(
            memoryKey = memoryKey,
            misplaced = misplaced,
            affectCalibration = affectCalibration
        ) ?: return
        Log.w(
            TAG,
            "PREVIEW_MEMORY_FAILURE key=$memoryKey failure=${result.failureCount} " +
                "misplaced=${result.misplacedCount} historyFailure=" +
                "${result.historicalFailureCount} historyMisplaced=" +
                "${result.historicalMisplacedCount}"
        )
        sharedLearningClient.enqueueFailure(
            memoryKey = memoryKey,
            misplaced = misplaced,
            verified = affectCalibration
        )
    }

    private fun resetShapeCalibrationAfterMismatch(
        shapeKey: String,
        previewMemoryKey: String,
        reason: String
    ) {
        if (shapeKey.isEmpty()) return

        val contextKey = previewMemoryKey.ifEmpty { shapeKey }
        recordPreviewFailure(contextKey, misplaced = true)
        if (contextKey != shapeKey) {
            // Shape-level statistics vẫn được giữ để chẩn đoán, nhưng không xóa
            // fallback chung chỉ vì một lần lỗi ở mép/góc cụ thể.
            recordPreviewFailure(
                shapeKey,
                misplaced = false,
                affectCalibration = false
            )
        }
        // Không xóa ngay một profile đã có nhiều lần thành công. Majority
        // voting + recovery escalation sẽ chỉ thay/xóa profile sau khi lỗi lặp lại.
        Log.e(
            TAG,
            "FULL_AUTO_CONTEXT_CALIBRATION_DEGRADED shape=$shapeKey " +
                "context=$contextKey reason=$reason"
        )
    }

    private fun persistentRecoveryKey(
        shapeKey: String,
        contextKey: String,
        sourceSlotIndex: Int? = null
    ): String {
        return RecoveryKeyPolicy.key(shapeKey, contextKey, sourceSlotIndex)
    }

    private fun recordFullAutoRecoveryFailure(
        slotIndex: Int,
        shapeKey: String,
        contextKey: String,
        kind: AutoRecoveryPolicy.FailureKind,
        source: String,
        sourceSpecific: Boolean
    ): AutoRecoveryPolicy.Action {
        if (slotIndex !in 0..2) {
            Log.e(
                TAG,
                "FULL_AUTO_RECOVERY_INVALID_SLOT source=$source slot=$slotIndex shape=$shapeKey kind=$kind"
            )
            return AutoRecoveryPolicy.Action.BACKOFF
        }

        val key = persistentRecoveryKey(
            shapeKey = shapeKey,
            contextKey = contextKey,
            sourceSlotIndex = if (sourceSpecific) slotIndex else null
        )
        val update = recoveryStateRepository.recordFailure(
            key = key,
            kind = kind,
            nowEpochMs = System.currentTimeMillis(),
            retryBaseMs = AUTO_FAILED_SLOT_RETRY_BASE_MS,
            retryMaxMs = AUTO_FAILED_SLOT_RETRY_MAX_MS
        )

        when (update.action) {
            AutoRecoveryPolicy.Action.BACKOFF -> Unit

            AutoRecoveryPolicy.Action.FORCE_RECALIBRATION -> {
                if (sourceSpecific) {
                    // Failure belongs to one tray slot/gesture path. Keep the
                    // target calibration shared by the same shape/context; the
                    // source-specific recovery key already backoffs this slot.
                    Log.w(
                        TAG,
                        "FULL_AUTO_SOURCE_RECALIBRATION_KEEP_TARGET source=$source " +
                            "slot=$slotIndex context=$contextKey"
                    )
                } else {
                    clearPreviewMemory(contextKey.ifEmpty { shapeKey })
                }
                previousAttemptFingerprint = ""
                previousAttemptFingerprintCount = 0
                previousAttemptFingerprintFirstSeenElapsedMs = 0L
                lastStableBoardHash = ""
                lastStableBlockCount = -1
                lastStablePieceSignature = ""
                scanRetryCount = 0
                boardRedetectAttempted = false
                if (!savedBoardCalibrationActive) {
                    boardLocked = false
                    boardGeometryConsensusState = BoardGeometryConsensusPolicy.State()
                }
                Log.e(
                    TAG,
                    "FULL_AUTO_FORCE_RECALIBRATION source=$source slot=$slotIndex key=$key " +
                        "kind=$kind cycle=${update.state.forcedRecalibrations}/" +
                        "${AutoRecoveryPolicy.MAX_FORCED_RECALIBRATIONS}"
                )
            }

            AutoRecoveryPolicy.Action.QUARANTINE -> {
                Log.e(
                    TAG,
                    "FULL_AUTO_HARD_QUARANTINE source=$source slot=$slotIndex key=$key " +
                        "kind=$kind durationMs=${AutoRecoveryPolicy.HARD_QUARANTINE_MS}"
                )
            }
        }

        Log.w(
            TAG,
            "FULL_AUTO_RECOVERY_FAILURE source=$source slot=$slotIndex key=$key kind=$kind " +
                "weightedAttempts=${update.state.attempts} action=${update.action} " +
                "cooldownMs=${update.cooldownMs} durable=true sourceSpecific=$sourceSpecific"
        )
        return update.action
    }

    private fun markPostDropRecoveryFailure(
        slotIndex: Int,
        shapeKey: String,
        contextKey: String,
        kind: AutoRecoveryPolicy.FailureKind
    ): AutoRecoveryPolicy.Action {
        return recordFullAutoRecoveryFailure(
            slotIndex = slotIndex,
            shapeKey = shapeKey,
            contextKey = contextKey,
            kind = kind,
            source = "post-drop",
            sourceSpecific = false
        )
    }

    private fun clearPostDropRecoveryAfterSuccess(
        slotIndex: Int,
        shapeKey: String,
        contextKey: String
    ) {
        if (slotIndex !in 0..2) return
        recoveryStateRepository.clear(persistentRecoveryKey(shapeKey, contextKey))
        recoveryStateRepository.clear(
            persistentRecoveryKey(shapeKey, contextKey, sourceSlotIndex = slotIndex)
        )
    }

    private fun recoveryBlockedUntil(
        move: BestMove,
        block: BlockShape,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Long {
        val shapeKey = dragShapeKey(block)
        val contextKey = previewMemoryContextKey(shapeKey, move, block)
        val keys = listOf(
            persistentRecoveryKey(shapeKey, contextKey),
            persistentRecoveryKey(shapeKey, contextKey, sourceSlotIndex = block.slotIndex)
        )
        var blockedUntil = 0L
        for (key in keys) {
            val availability = recoveryStateRepository.availability(key, nowEpochMs)
            if (availability.resumedFromQuarantine) {
                Log.w(
                    TAG,
                    "FULL_AUTO_QUARANTINE_RESUMED key=$key attempts=" +
                        "${availability.state.attempts} forced=" +
                        "${availability.state.forcedRecalibrations}"
                )
            }
            blockedUntil = RecoveryKeyPolicy.combinedBlockedUntil(
                blockedUntil,
                availability.blockedUntilEpochMs
            )
        }
        return blockedUntil
    }

    private fun isPersistentContextBlocked(
        move: BestMove,
        block: BlockShape
    ): Boolean {
        val nowEpochMs = System.currentTimeMillis()
        val blockedUntil = recoveryBlockedUntil(move, block, nowEpochMs)
        if (blockedUntil > nowEpochMs) {
            nextPersistentRecoveryWakeupEpochMs = RecoveryKeyPolicy.mergeNextWakeup(
                currentWakeup = nextPersistentRecoveryWakeupEpochMs,
                candidateBlockedUntil = blockedUntil,
                nowEpochMs = nowEpochMs
            )
            return true
        }
        return false
    }

    private fun recoveryAwareScanDelayMs(defaultMs: Long): Long {
        val nowEpochMs = System.currentTimeMillis()
        return RecoveryKeyPolicy.recoveryAwareDelayMs(
            defaultMs = defaultMs,
            nextWakeupEpochMs = nextPersistentRecoveryWakeupEpochMs,
            nowEpochMs = nowEpochMs
        )
    }

    private fun previewMemoryContextKey(
        shapeKey: String,
        move: BestMove,
        block: BlockShape
    ): String {
        if (shapeKey.isEmpty()) return shapeKey
        val width = block.cells.maxOf { it.x } - block.cells.minOf { it.x } + 1
        val height = block.cells.maxOf { it.y } - block.cells.minOf { it.y } + 1
        val edgeTag = CalibrationContextPolicy.edgeTag(
            row = move.row,
            col = move.col,
            width = width,
            height = height,
            gridSize = GRID_SIZE,
            nearDistance = 1
        )
        val sizeTag = when {
            block.cells.size >= 7 -> "L"
            block.cells.size >= 4 -> "M"
            else -> "S"
        }
        return "${shapeKey}__${sizeTag}_$edgeTag"
    }

    private fun PreviewMemory.toSelectionEvidence() =
        CalibrationSelectionPolicy.Evidence(
            successCount = successCount,
            failureCount = failureCount,
            misplacedCount = misplacedCount,
            lastUsedAt = lastUsedAt,
            confidence = confidence
        )

    private fun isCenterPreviewContext(memoryKey: String): Boolean =
        memoryKey.substringAfterLast('_', missingDelimiterValue = "") == "C"

    private fun loadPreviewMemory(memoryKey: String): PreviewMemory? {
        // Network is never used on the drag path. Refresh happens asynchronously
        // and this method only reads the local and shared caches.
        sharedLearningClient.fetchLater(memoryKey)

        val local = previewMemoryRepository.load(memoryKey)
        if (local != null && local.isTrusted) return local

        if (local != null) {
            Log.w(
                TAG,
                "PREVIEW_MEMORY_IGNORED_LOW_CONFIDENCE key=$memoryKey " +
                    "success=${local.successCount} failure=${local.failureCount} " +
                    "misplaced=${local.misplacedCount} " +
                    "confidence=${"%.2f".format(local.confidence)}"
            )
        }

        val shared = sharedLearningClient.cachedProfile(memoryKey)?.asPreviewMemory()
        if (shared != null) {
            Log.d(
                TAG,
                "PREVIEW_MEMORY_SHARED_USED key=$memoryKey delta=" +
                    "(${shared.rowDelta},${shared.colDelta}) source=${shared.sourceIndex} " +
                    "success=${shared.successCount} confidence=${"%.2f".format(shared.confidence)}"
            )
        }
        return shared
    }

    private fun savePreviewMemory(
        memoryKey: String,
        rowDelta: Int,
        colDelta: Int,
        sourceIndex: Int
    ) {
        val result = previewMemoryRepository.saveSuccess(
            memoryKey = memoryKey,
            rowDelta = rowDelta,
            colDelta = colDelta,
            sourceIndex = sourceIndex
        )
        if (result == null) {
            Log.w(
                TAG,
                "PREVIEW_MEMORY_NOT_SAVED key=$memoryKey " +
                    "delta=($rowDelta,$colDelta) source=$sourceIndex"
            )
            return
        }

        Log.d(
            TAG,
            "PREVIEW_MEMORY_SAVED key=$memoryKey delta=($rowDelta,$colDelta) " +
                "source=$sourceIndex success=${result.successCount} " +
                "failure=${result.failureCount} promoted=${result.promoted} " +
                "pendingConfirmations=${result.pendingConfirmations}/" +
                "${result.requiredConfirmations} " +
                "confidence=${"%.2f".format(result.confidence)}"
        )
        // This method is called only after exact post-drop board verification.
        sharedLearningClient.enqueueExactSuccess(
            memoryKey = memoryKey,
            rowDelta = rowDelta,
            colDelta = colDelta,
            sourceIndex = sourceIndex
        )
    }

    /*
     * Drag residual X/Y của các bản cũ đã bị loại bỏ. Visual preview memory
     * theo row/col + sourceIndex là calibration duy nhất để tránh hai hệ nhớ
     * ghi đè lẫn nhau. Các khóa _x/_y cũ được bỏ qua an toàn.
     */

    private fun buildSourceCandidates(block: BlockShape): List<Point> =
        XepGachDragModel.buildSourceCandidates(block.cells)

    private fun projectedPlacementCells(
        move: BestMove,
        block: BlockShape
    ): List<Point> = XepGachDragModel.projectedPlacementCells(move.row, move.col, block.cells)

    private fun currentOriginalSourceIndex(): Int {
        return pendingDragSourceOriginalIndices
            .getOrNull(pendingDragSourceIndex)
            ?.coerceIn(0, 2)
            ?: pendingDragSourceIndex.coerceIn(0, 2)
    }

    private fun calculateDragCoordinates(
        move: BestMove,
        block: BlockShape,
        offsetXCells: Float,
        offsetYCells: Float,
        sourceCellOverride: Point? = null
    ): DragCoordinates? {
        val sourceCell =
            sourceCellOverride ?: buildSourceCandidates(block).first()

        // Chạm đúng giữa một ô thật của mảnh.
        val singleCellJitter =
            if (block.cells.size == 1) {
                when (currentOriginalSourceIndex()) {
                    1 -> -0.18f to 0.00f
                    2 -> 0.18f to 0.00f
                    else -> 0.00f to 0.00f
                }
            } else {
                0.00f to 0.00f
            }

        val sourceX =
            block.startX +
                (sourceCell.x + 0.5f + singleCellJitter.first) * block.cellSize
        val sourceY =
            block.startY +
                (sourceCell.y + 0.5f + singleCellJitter.second) * block.cellSize

        val modelHotspot = woodokuSizeHotspot(block)
        val hotspotX =
            modelHotspot.first + offsetXCells
        val hotspotY =
            modelHotspot.second +
                AUTO_DRAG_DROP_Y_OFFSET_CELLS +
                offsetYCells

        /*
         * Điểm thả được quy về Ô PREVIEW mà game đang trỏ tới, rồi đặt chính
         * giữa ô đó. Không thả sát đường lưới như các bản trước.
         */
        val rawReleaseCol =
            move.col +
                kotlin.math.floor(hotspotX.toDouble()).toInt()
        val rawReleaseRow =
            move.row +
                kotlin.math.floor(hotspotY.toDouble()).toInt()

        /*
         * Cho phép ngón tay đi ra ngoài khung bàn tối đa 1 ô ảo.
         *
         * Ở các nước sát mép (đặc biệt target=(8,8)), preview có thể vẫn nằm
         * ở (7,7) khi ngón tay đang tại tâm ô (8,8). Khi đó phải kéo tiếp ra
         * ngoài bàn một phần ô; nếu ép ngược về 0..8 thì preview không thể tiến
         * tới ô cuối và bot lặp vô hạn.
         */
        val releaseCol = rawReleaseCol.coerceIn(
            VisualDragServoPolicy.EXTENDED_MIN_COL,
            GRID_SIZE + VisualDragServoPolicy.EXTENDED_MAX_COL_EXTRA
        )
        val releaseRow = rawReleaseRow.coerceIn(
            VisualDragServoPolicy.EXTENDED_MIN_ROW,
            GRID_SIZE + VisualDragServoPolicy.EXTENDED_MAX_ROW_EXTRA
        )
        val wasClampedInsideBoard =
            releaseCol != rawReleaseCol ||
                releaseRow != rawReleaseRow

        if (wasClampedInsideBoard) {
            Log.w(
                TAG,
                "AUTO_DRAG_START_CLAMP_EXTENDED " +
                    "raw=($rawReleaseRow,$rawReleaseCol) " +
                    "safe=($releaseRow,$releaseCol) " +
                    "hint=(${move.row},${move.col})"
            )
        }

        val projected = projectedPlacementCells(move, block)
        val unique = projected.map { "${it.x}_${it.y}" }.toSet()

        if (
            unique.size != block.cells.size ||
            projected.any {
                it.x !in 0 until GRID_SIZE ||
                    it.y !in 0 until GRID_SIZE ||
                    boardState[it.y][it.x] != 0
            }
        ) {
            Log.e(
                TAG,
                "AUTO_DRAG_PREVIEW_REJECT invalid_projected_cells " +
                    "slot=${block.slotIndex} move=(${move.row},${move.col})"
            )
            return null
        }

        val (targetX, targetY) =
            boardExtendedReleasePoint(releaseRow, releaseCol)

        Log.d(
            TAG,
            "AUTO_DRAG_PREVIEW slot=${block.slotIndex} " +
                "sourceCell=(${sourceCell.x},${sourceCell.y}) " +
                "model=(${"%.2f".format(modelHotspot.first)}," +
                "${"%.2f".format(modelHotspot.second)}) " +
                "residual=(${"%.2f".format(offsetXCells)}," +
                "${"%.2f".format(offsetYCells)}) " +
                "hotspot=(${"%.2f".format(hotspotX)}," +
                "${"%.2f".format(hotspotY)}) " +
                "releaseCell=($releaseRow,$releaseCol) " +
                "rawRelease=($rawReleaseRow,$rawReleaseCol) " +
                "clamped=$wasClampedInsideBoard " +
                "projected=" +
                projected.joinToString { "(${it.y},${it.x})" }
        )

        return DragCoordinates(
            sourceX = sourceX,
            sourceY = sourceY,
            targetX = targetX,
            targetY = targetY,
            releaseRow = releaseRow,
            releaseCol = releaseCol,
            rawReleaseRow = rawReleaseRow,
            rawReleaseCol = rawReleaseCol,
            wasClampedInsideBoard = wasClampedInsideBoard,
            hotspotX = hotspotX,
            hotspotY = hotspotY
        )
    }

    private fun advanceFullAutoAttempt(
        move: BestMove,
        block: BlockShape,
        reason: String,
        delayMs: Long = 0L
    ): Boolean {
        val totalSourceAttempts = sourceAttemptCount(block)
        val step = DragAttemptPolicy.nextStep(
            currentSourceIndex = pendingDragSourceIndex,
            currentTargetIndex = pendingDragAttemptIndex,
            totalAttemptCount = pendingDragTotalAttemptCount,
            totalSources = totalSourceAttempts,
            totalTargets = pendingDragCandidates.size,
            maxTotalAttempts = AUTO_DRAG_MAX_TOTAL_ATTEMPTS
        ) ?: return false

        pendingDragSourceIndex = step.sourceIndex
        pendingDragAttemptIndex = step.targetIndex
        pendingDragTotalAttemptCount = step.totalAttemptCount
        val nextOffset = pendingDragCandidates.getOrNull(step.targetIndex)
            ?: return false

        visualAdjustmentCount = 0
        visualServoState = VisualDragServoPolicy.ServoState()
        visualSearchIndex = 0
        visualNoPreviewCount = 0
        visualEdgeWeakFrameCount = 0
        visualEdgeInsetApplied = false
        visualStableMatchCount = 0
        visualStableMatchRow = Int.MIN_VALUE
        visualStableMatchCol = Int.MIN_VALUE

        Log.w(
            TAG,
            "FULL_AUTO_RETRY_MATRIX reason=$reason " +
                "source=${pendingDragSourceIndex + 1}/$totalSourceAttempts " +
                "target=${pendingDragAttemptIndex + 1}/${pendingDragCandidates.size} " +
                "total=$pendingDragTotalAttemptCount/$AUTO_DRAG_MAX_TOTAL_ATTEMPTS " +
                "switchedSource=${step.switchedSource} switchedTarget=${step.switchedTarget}"
        )

        val scheduleRetry = Runnable {
            if (!serviceDestroying && !emergencyStopRequested && autoDragMode) {
                scheduleAutoDrag(
                    move = move,
                    block = block,
                    requestedOffset = nextOffset,
                    resetAttempts = false
                )
            }
        }
        if (delayMs > 0L) {
            mainHandler.postDelayed(scheduleRetry, delayMs)
        } else {
            scheduleRetry.run()
        }
        return true
    }

    private fun scheduleAutoDrag(
        move: BestMove,
        block: BlockShape,
        requestedOffset: Pair<Float, Float>? = null,
        resetAttempts: Boolean = true
    ) {
        val shapeKey = dragShapeKey(block)

        if (resetAttempts) {
            exactBlindDropEnabled = context.getSharedPreferences(
                PLAY_MODE_PREFS,
                Context.MODE_PRIVATE
            ).getBoolean(PREF_EXACT_BLIND_DROP, false)
            refreshOneShotModeButton()

            pendingDragAttemptIndex = 0
            pendingDragTotalAttemptCount = 1
            pendingRejectedReleasePoints.clear()
            pendingDragShapeKey = shapeKey
            pendingPreviewMemoryKey = previewMemoryContextKey(shapeKey, move, block)
            val contextMemory = loadPreviewMemory(pendingPreviewMemoryKey)
            val shapeMemory = loadPreviewMemory(shapeKey)
            // Context is normally more relevant, but do not blindly prefer a
            // weak/stale context profile over a much stronger shape-wide fallback.
            val selectedMemory = when (
                CalibrationSelectionPolicy.choose(
                    context = contextMemory?.toSelectionEvidence(),
                    shape = shapeMemory?.toSelectionEvidence()
                )
            ) {
                CalibrationSelectionPolicy.Choice.CONTEXT ->
                    pendingPreviewMemoryKey to requireNotNull(contextMemory)
                CalibrationSelectionPolicy.Choice.SHAPE ->
                    shapeKey to requireNotNull(shapeMemory)
                CalibrationSelectionPolicy.Choice.NONE -> null
            }
            val appliedMemoryKey = selectedMemory?.first.orEmpty()
            val previewMemory = selectedMemory?.second

            // Preview memory là nguồn calibration duy nhất. Không cộng thêm drag
            // residual X/Y cũ vì hai hệ tọa độ có thể xung đột với nhau.
            val baseOffset = preferredDragOffset(block)
            pendingAppliedPreviewRowDelta = previewMemory?.rowDelta ?: 0
            pendingAppliedPreviewColDelta = previewMemory?.colDelta ?: 0
            val initialOffset =
                (baseOffset.first + pendingAppliedPreviewColDelta.toFloat()) to
                    (baseOffset.second + pendingAppliedPreviewRowDelta.toFloat())

            pendingDragCandidates = adaptiveDragCandidates(
                block = block,
                learned = initialOffset
            )
            val sources = buildSourceCandidates(block)
            val sourceCount =
                if (block.cells.size == 1 && sources.isNotEmpty()) 3 else sources.size
            val exactMemory = exactCellMemoryRepository.lookup(
                boardSizePx = detectedBoardSize,
                shapeKey = shapeKey,
                slotIndex = block.slotIndex,
                row = move.row,
                col = move.col,
                sourceCount = sourceCount
            )
            pendingExactMemory = exactMemory
            pendingExactMemoryApplied = false
            pendingExactMemoryFastLock = false
            pendingExactMemoryBlindDrop = false
            pendingExactMemorySlotSpecific = exactMemory?.slotSpecific == true

            val sourceOrder = AutoLearningPolicy.sourceOrder(
                sourceCount = sourceCount,
                preferredIndex = exactMemory?.sourceIndex ?: previewMemory?.sourceIndex
            )
            pendingDragSourceOriginalIndices = sourceOrder
            pendingDragSourceCandidates = sourceOrder.map { originalIndex ->
                if (block.cells.size == 1) {
                    sources.first()
                } else {
                    sources[originalIndex]
                }
            }
            pendingDragSourceIndex = 0
            pendingPreviewLearnValid = false
            pendingPostDropLastBoardHash = ""
            pendingPostDropStableCount = 0
            pendingPostDropFrameCount = 0
            pendingPostDropAmbiguousFrameCount = 0
            pendingPostDropBlankFrameCount = 0
            pendingPostDropSourceConsumedStableCount = 0
            pendingDragSourceSlotIndex = block.slotIndex
            pendingDragPieceCountBefore = currentBlocks.size.coerceAtLeast(1)
            pendingDragPieceSignatureBefore = currentPieceSignature()

            if (previewMemory != null) {
                Log.d(
                    TAG,
                    "PREVIEW_MEMORY_APPLIED shape=$shapeKey key=$appliedMemoryKey " +
                        "targetContext=$pendingPreviewMemoryKey " +
                        "delta=(${previewMemory.rowDelta},${previewMemory.colDelta}) " +
                        "source=${previewMemory.sourceIndex} " +
                        "success=${previewMemory.successCount} " +
                        "failure=${previewMemory.failureCount} " +
                        "confidence=${"%.2f".format(previewMemory.confidence)}"
                )
            }
        } else {
            pendingExactMemory = null
            pendingExactMemoryApplied = false
            pendingExactMemoryFastLock = false
            pendingExactMemoryBlindDrop = false
            pendingExactMemorySlotSpecific = false
        }

        val chosenOffset =
            requestedOffset
                ?: pendingDragCandidates.firstOrNull()
                ?: preferredDragOffset(block)

        // The candidate itself may differ from the learned/default release cell.
        // Track the actual release-cell delta so a successful retry is persisted,
        // not merely the first candidate that happened to be loaded.
        val baseReleaseOffset = releaseCellOffsetFor(block, preferredDragOffset(block))
        val chosenReleaseOffset = releaseCellOffsetFor(block, chosenOffset)
        pendingAppliedPreviewRowDelta =
            (chosenReleaseOffset.first - baseReleaseOffset.first)
                .coerceIn(-CalibrationPolicy.MAX_PREVIEW_DELTA, CalibrationPolicy.MAX_PREVIEW_DELTA)
        pendingAppliedPreviewColDelta =
            (chosenReleaseOffset.second - baseReleaseOffset.second)
                .coerceIn(-CalibrationPolicy.MAX_PREVIEW_DELTA, CalibrationPolicy.MAX_PREVIEW_DELTA)

        if (resetAttempts && isBottomRightLFourShape(block)) {
            Log.d(
                TAG,
                "AUTO_DRAG_L4_EXACT_RELEASE " +
                    "shape=XXX/..X sourceCell=(2,1) " +
                    "residual=(0.00,1.00) " +
                    "expectedRelease=(moveRow+2,moveCol+1) " +
                    "adaptiveCandidates=${pendingDragCandidates.size}"
            )
        }

        if (resetAttempts) {
            val width =
                block.cells.maxOf { it.x } - block.cells.minOf { it.x } + 1
            val height =
                block.cells.maxOf { it.y } - block.cells.minOf { it.y } + 1
            val model = woodokuSizeHotspot(block)
            val preferred = preferredDragOffset(block)

            Log.d(
                TAG,
                "AUTO_DRAG_WOODOKU_MODEL shape=$shapeKey " +
                    "bbox=${width}x${height} " +
                    "base=(${"%.2f".format(model.first)}," +
                    "${"%.2f".format(model.second)}) " +
                    "residual=(${"%.2f".format(preferred.first)}," +
                    "${"%.2f".format(preferred.second)}) " +
                    "memoryApplied=${pendingAppliedPreviewRowDelta != 0 || pendingAppliedPreviewColDelta != 0} " +
                    "candidates=${pendingDragCandidates.size}"
            )
        }

        pendingDragOffsetXCells = chosenOffset.first
        pendingDragOffsetYCells = chosenOffset.second
        pendingDragMove = move
        pendingDragBlock = block
        pendingDragShapeKey = shapeKey

        val sourceCell =
            pendingDragSourceCandidates.getOrNull(pendingDragSourceIndex)
                ?: pendingDragSourceCandidates.firstOrNull()
                ?: buildSourceCandidates(block).first()

        val coords = calculateDragCoordinates(
            move = move,
            block = block,
            offsetXCells = pendingDragOffsetXCells,
            offsetYCells = pendingDragOffsetYCells,
            sourceCellOverride = sourceCell
        )

        if (coords == null) {
            if (!advanceFullAutoAttempt(move, block, "tọa độ kéo không hợp lệ")) {
                val action = markAutoSlotFailed(
                    slotIndex = block.slotIndex,
                    shapeKey = pendingDragShapeKey,
                    contextKey = pendingPreviewMemoryKey
                )
                clearPendingDragState()
                updateStatus(
                    if (action == AutoRecoveryPolicy.Action.FORCE_RECALIBRATION) {
                        "Tọa độ không hợp lệ; đang tự căn lại nhận diện"
                    } else {
                        "Đang thử mảnh khác..."
                    }
                )
                scheduleAutoLoopScan(
                    if (action == AutoRecoveryPolicy.Action.FORCE_RECALIBRATION) {
                        "tọa độ lỗi; forced recalibration"
                    } else {
                        "hết tọa độ cho slot ${block.slotIndex}"
                    },
                    900L
                )
            }
            return
        }

        if (coords.wasClampedInsideBoard) {
            val model = woodokuSizeHotspot(block)
            val safeReleaseOffsetCol = coords.releaseCol - move.col
            val safeReleaseOffsetRow = coords.releaseRow - move.row

            pendingDragOffsetXCells =
                safeReleaseOffsetCol + AUTO_DRAG_RELEASE_CELL_CENTER - model.first
            pendingDragOffsetYCells =
                safeReleaseOffsetRow + AUTO_DRAG_RELEASE_CELL_CENTER - model.second

            Log.w(
                TAG,
                "AUTO_DRAG_SAFE_RESIDUAL " +
                    "shape=$shapeKey " +
                    "rawRelease=(${coords.rawReleaseRow}," +
                    "${coords.rawReleaseCol}) " +
                    "safeRelease=(${coords.releaseRow}," +
                    "${coords.releaseCol}) " +
                    "residual=(${"%.2f".format(pendingDragOffsetXCells)}," +
                    "${"%.2f".format(pendingDragOffsetYCells)})"
            )
        }

        val sourceX = coords.sourceX
        val sourceY = coords.sourceY
        var targetX = coords.targetX
        var targetY = coords.targetY
        var initialReleaseRow = coords.releaseRow
        var initialReleaseCol = coords.releaseCol

        val exactMem = pendingExactMemory
        if (resetAttempts && pendingDragAttemptIndex == 0 && detectedBoardSize > 0f && exactMem != null) {
            val cellPx = detectedBoardSize / GRID_SIZE.toFloat()
            val frameWidth = captureFrameWidth.takeIf { it > 0 } ?: currentOverlayBounds().width()
            val frameHeight = captureFrameHeight.takeIf { it > 0 } ?: currentOverlayBounds().height()
            val clampedExact = VisualDragServoPolicy.clampContinuousTargetPx(
                rawX = detectedBoardLeft + exactMem.relXCells * cellPx,
                rawY = detectedBoardTop + exactMem.relYCells * cellPx,
                boardLeft = detectedBoardLeft,
                boardTop = detectedBoardTop,
                boardSize = detectedBoardSize,
                gridSize = GRID_SIZE,
                frameWidth = frameWidth,
                frameHeight = frameHeight
            )
            targetX = clampedExact.x
            targetY = clampedExact.y
            initialReleaseRow = clampedExact.releaseRow
            initialReleaseCol = clampedExact.releaseCol
            pendingAppliedPreviewRowDelta =
                (initialReleaseRow - (move.row + baseReleaseOffset.first))
                    .coerceIn(-CalibrationPolicy.MAX_PREVIEW_DELTA, CalibrationPolicy.MAX_PREVIEW_DELTA)
            pendingAppliedPreviewColDelta =
                (initialReleaseCol - (move.col + baseReleaseOffset.second))
                    .coerceIn(-CalibrationPolicy.MAX_PREVIEW_DELTA, CalibrationPolicy.MAX_PREVIEW_DELTA)
            pendingExactMemoryApplied = true
            pendingExactMemoryFastLock = ExactCellMemoryRepository.canUseLevel1FastLock(exactMem)
            pendingExactMemoryBlindDrop = ExactCellMemoryRepository.canUseLevel2BlindDrop(
                memory = exactMem,
                blindDropEnabled = exactBlindDropEnabled
            )
            Log.d(
                TAG,
                "EXACT_CELL_MEMORY_APPLIED sid=${host.sessionId} shape=$shapeKey " +
                    "slot=${block.slotIndex} move=(${move.row},${move.col}) " +
                    "rel=(${"%.2f".format(exactMem.relXCells)},${"%.2f".format(exactMem.relYCells)}) " +
                    "px=(${"%.1f".format(targetX)},${"%.1f".format(targetY)}) " +
                    "src=${exactMem.sourceIndex} success=${exactMem.successCount} " +
                    "slotSpecific=${exactMem.slotSpecific} " +
                    "fastLock=$pendingExactMemoryFastLock blindDrop=$pendingExactMemoryBlindDrop"
            )
        }

        if (!pendingExactMemoryApplied && pendingDragAttemptIndex == 0 && detectedBoardSize > 0f) {
            val subCellKey = pendingPreviewMemoryKey.ifEmpty { pendingDragShapeKey }
            val subOffset = previewMemoryRepository.loadSubCellOffset(subCellKey)
                ?: previewMemoryRepository.loadSubCellOffset(pendingDragShapeKey)
            if (
                subOffset != null &&
                (kotlin.math.abs(subOffset.xCells) >= 0.06f || kotlin.math.abs(subOffset.yCells) >= 0.06f)
            ) {
                val cellPx = detectedBoardSize / GRID_SIZE.toFloat()
                val frameWidth = captureFrameWidth.takeIf { it > 0 } ?: currentOverlayBounds().width()
                val frameHeight = captureFrameHeight.takeIf { it > 0 } ?: currentOverlayBounds().height()
                val shifted = VisualDragServoPolicy.clampContinuousTargetPx(
                    rawX = targetX + subOffset.xCells * cellPx,
                    rawY = targetY + subOffset.yCells * cellPx,
                    boardLeft = detectedBoardLeft,
                    boardTop = detectedBoardTop,
                    boardSize = detectedBoardSize,
                    gridSize = GRID_SIZE,
                    frameWidth = frameWidth,
                    frameHeight = frameHeight
                )
                if (
                    pendingRejectedReleasePoints.isEmpty() ||
                    !VisualDragServoPolicy.isNearRejectedPoint(
                        shifted.x,
                        shifted.y,
                        pendingRejectedReleasePoints,
                        cellPx
                    )
                ) {
                    Log.d(
                        TAG,
                        "SUBCELL_MEMORY_APPLIED sid=${host.sessionId} key=$subCellKey " +
                            "offset=(${"%.2f".format(subOffset.xCells)},${"%.2f".format(subOffset.yCells)}) " +
                            "samples=${subOffset.samples} " +
                            "px=(${"%.1f".format(shifted.x)},${"%.1f".format(shifted.y)})"
                    )
                    targetX = shifted.x
                    targetY = shifted.y
                    initialReleaseRow = shifted.releaseRow
                    initialReleaseCol = shifted.releaseCol
                }
            }
        }

        if (pendingRejectedReleasePoints.isNotEmpty() && detectedBoardSize > 0f) {
            val cellPx = detectedBoardSize / GRID_SIZE.toFloat()
            if (
                VisualDragServoPolicy.isNearRejectedPoint(
                    targetX,
                    targetY,
                    pendingRejectedReleasePoints,
                    cellPx
                )
            ) {
                val frameWidth = captureFrameWidth.takeIf { it > 0 } ?: currentOverlayBounds().width()
                val frameHeight = captureFrameHeight.takeIf { it > 0 } ?: currentOverlayBounds().height()
                val blockedSides = VisualDragServoPolicy.computeBlockedSides(
                    board = boardState,
                    pieceCells = block.cells.map { it.x to it.y },
                    targetRow = move.row,
                    targetCol = move.col,
                    gridSize = GRID_SIZE
                )
                val escaped = VisualDragServoPolicy.findSubCellEscapeTargetPx(
                    anchorX = targetX,
                    anchorY = targetY,
                    rejectedPoints = pendingRejectedReleasePoints,
                    blockedSides = blockedSides,
                    boardLeft = detectedBoardLeft,
                    boardTop = detectedBoardTop,
                    boardSize = detectedBoardSize,
                    gridSize = GRID_SIZE,
                    frameWidth = frameWidth,
                    frameHeight = frameHeight
                )
                if (escaped != null) {
                    Log.w(
                        TAG,
                        "AUTO_DRAG_PROACTIVE_ESCAPE sid=${host.sessionId} " +
                            "from=(${"%.1f".format(targetX)},${"%.1f".format(targetY)}) " +
                            "to=(${"%.1f".format(escaped.x)},${"%.1f".format(escaped.y)}) " +
                            "rejectedCount=${pendingRejectedReleasePoints.size}"
                    )
                    targetX = escaped.x
                    targetY = escaped.y
                    initialReleaseRow = escaped.releaseRow
                    initialReleaseCol = escaped.releaseCol
                }
            }
        }

        val sourceHoldMs = if (host.usesEmbeddedContainer) {
            if (block.cells.size <= 2) 220L else 190L
        } else {
            when {
                block.cells.size >= 4 -> 380L
                block.cells.size == 3 -> 360L
                block.cells.size == 2 -> 420L
                else -> 360L
            }
        }

        val destinationHoldMs = if (host.usesEmbeddedContainer) {
            if (block.cells.size <= 2) 160L else 140L
        } else {
            when {
                block.cells.size >= 4 -> 260L
                block.cells.size <= 2 -> 280L
                else -> 250L
            }
        }

        // Khi lần thả trước không được game nhận, kéo chậm hơn để game có thời gian
        // bắt lại điểm cầm và cập nhật preview. Lần kéo đầu vẫn giữ tốc độ cũ.
        val gestureDurationMs = adaptiveDragDurationMs(
            sourceX = sourceX,
            sourceY = sourceY,
            targetX = targetX,
            targetY = targetY,
            block = block,
            retry = pendingDragSourceIndex > 0 || pendingDragAttemptIndex > 0
        )

        visualBaselineColors = lastBoardCellColors.clone()
        visualBaselineBoard = cloneBoard(boardState)
        visualBaseTargetX = targetX
        visualBaseTargetY = targetY
        visualBaseReleaseRow = initialReleaseRow
        visualBaseReleaseCol = initialReleaseCol
        visualCurrentTargetX = targetX
        visualCurrentTargetY = targetY
        visualSourceX = sourceX
        visualSourceY = sourceY
        visualCurrentReleaseRow = initialReleaseRow
        visualCurrentReleaseCol = initialReleaseCol
        visualAdjustmentCount = 0
        visualServoState = VisualDragServoPolicy.ServoState()
        visualSearchIndex = 0
        visualNoPreviewCount = 0
        visualEdgeWeakFrameCount = 0
        visualEdgeInsetApplied = false
        visualStableMatchCount = 0
        visualStableMatchRow = Int.MIN_VALUE
        visualStableMatchCol = Int.MIN_VALUE
        visualAlignmentCaptureRequested = false

        pendingDragBoardHashBefore = boardHash()
        pendingDragBoardOccupiedBefore = countOccupiedBoardCells(boardState)
        pendingDragFingerprint =
            "$pendingDragBoardHashBefore#${currentPieceSignature()}"

        pendingDragPreClearBoard = VisualDragServoPolicy.preClearBoardAfterMove(
            boardBefore = boardState,
            pieceCells = block.cells.map { it.x to it.y },
            targetRow = move.row,
            targetCol = move.col,
            gridSize = GRID_SIZE
        )

        pendingDragExpectedBoard =
            expectedBoardAfterMove(move, block)

        pendingDragExpectedBoardHash =
            pendingDragExpectedBoard?.let { boardHash(it) } ?: ""

        val preClearHash = pendingDragPreClearBoard?.let { boardHash(it) } ?: ""
        pendingDragClearsLines =
            preClearHash.isNotEmpty() &&
                pendingDragExpectedBoardHash.isNotEmpty() &&
                preClearHash != pendingDragExpectedBoardHash

        pendingPostDropLastBoardHash = ""
        pendingPostDropStableCount = 0
        pendingPostDropFrameCount = 0
        pendingPostDropAmbiguousFrameCount = 0
        pendingPostDropBlankFrameCount = 0
        pendingDragVerification = true

        val originalSourceIndex = pendingDragSourceOriginalIndices
            .getOrNull(pendingDragSourceIndex)
            ?: pendingDragSourceIndex.coerceIn(0, 2)
        sharedLearningClient.noteAttempt(
            memoryKey = pendingPreviewMemoryKey.ifEmpty { pendingDragShapeKey },
            rowDelta = pendingAppliedPreviewRowDelta,
            colDelta = pendingAppliedPreviewColDelta,
            sourceIndex = originalSourceIndex,
            attemptOrdinal = pendingDragTotalAttemptCount.coerceAtLeast(1),
            sourceSlot = block.slotIndex,
            targetRow = move.row,
            targetCol = move.col
        )

        Log.d(
            TAG,
            "AUTO_DRAG_EXPECTED boardHash=" +
                "${pendingDragExpectedBoardHash.hashCode()} " +
                "move=slot${move.blockIndex}@(${move.row},${move.col})"
        )

        autoDragScheduled = true
        isProcessing = false
        hasHintToShow = true
        overlayView?.postInvalidate()
        exitCleanCaptureMode()

        updateStatus("Đang tự kéo mảnh ${move.blockIndex + 1}...")
        Log.d(
            TAG,
            "AUTO_DRAG_SCHEDULE slot=${move.blockIndex} " +
                "from=(${"%.1f".format(sourceX)},${"%.1f".format(sourceY)}) " +
                "to=(${"%.1f".format(targetX)},${"%.1f".format(targetY)}) " +
                "hintCell=(${move.row},${move.col}) " +
                "releaseCell=(${coords.releaseRow},${coords.releaseCol}) " +
                "dropOffsetCells=$AUTO_DRAG_DROP_Y_OFFSET_CELLS " +                "holdMs=$sourceHoldMs " +
                "durationMs=$gestureDurationMs " +
                "destinationHoldMs=$destinationHoldMs " +
                "targetAttempt=${pendingDragAttemptIndex + 1}/${pendingDragCandidates.size} " +
                "sourceAttempt=${pendingDragSourceIndex + 1}/${pendingDragSourceCandidates.size} " +
                "shapeKey=$pendingDragShapeKey " +
                "adaptiveOffset=(${"%.2f".format(pendingDragOffsetXCells)}," +
                "${"%.2f".format(pendingDragOffsetYCells)})"
        )

        mainHandler.postDelayed({
            if (
                emergencyStopRequested ||
                !autoDragMode ||
                serviceDestroying
            ) {
                autoDragScheduled = false
                return@postDelayed
            }

            val started = host.gestureDispatcher.beginDragAndHold(
                startX = sourceX,
                startY = sourceY,
                endX = targetX,
                endY = targetY,
                holdMs = sourceHoldMs,
                durationMs = gestureDurationMs,
                destinationHoldMs = destinationHoldMs,
                onHoldingAtTarget = {
                    mainHandler.post {
                        if (emergencyStopRequested || serviceDestroying) {
                            host.gestureDispatcher.requestEmergencyCancel()
                            return@post
                        }

                        if (pendingExactMemoryBlindDrop) {
                            val activeMove = pendingDragMove
                            Log.d(
                                TAG,
                                "EXACT_CELL_BLIND_RELEASE sid=${host.sessionId} " +
                                    "shape=$pendingDragShapeKey slot=$pendingDragSourceSlotIndex " +
                                    "move=(${activeMove?.row},${activeMove?.col}) " +
                                    "release=($visualCurrentReleaseRow,$visualCurrentReleaseCol) " +
                                    "px=(${"%.1f".format(visualCurrentTargetX)},${"%.1f".format(visualCurrentTargetY)})"
                            )
                            pendingPreviewLearnValid = false
                            releaseHeldPieceAfterVisualMatch()
                        } else {
                            Log.d(
                                TAG,
                                "VISUAL_ALIGN_HOLD_READY " +
                                    "release=($visualCurrentReleaseRow," +
                                    "$visualCurrentReleaseCol)"
                            )
                            requestVisualAlignmentCapture("đã giữ mảnh tại đích")
                        }
                    }
                },
                onCancelled = {
                    mainHandler.post {
                        if (emergencyStopRequested || serviceDestroying) {
                            return@post
                        }

                        handleVisualGestureCancelled(
                            "gesture bắt đầu hoặc giữ đích bị hủy"
                        )
                    }
                }
            )

            if (!started) {
                autoDragScheduled = false
                autoPlayRunning = false
                clearPendingDragState()
                exitCleanCaptureMode()
                updateStatus("Chưa bật dịch vụ Trợ năng; Auto đã dừng")
                Log.w(TAG, "AUTO_DRAG_NOT_STARTED accessibility_unavailable")
            }
        }, if (host.usesEmbeddedContainer) VD_PRE_DRAG_DELAY_MS else 180L)
    }

    private fun boardCalibrationKey(name: String): String {
        val frameWidth =
            captureFrameWidth.takeIf { it > 0 } ?: currentOverlayBounds().width()
        val frameHeight =
            captureFrameHeight.takeIf { it > 0 } ?: currentOverlayBounds().height()
        return "${frameWidth}x${frameHeight}_$name"
    }

    private fun loadSavedBoardCalibration(): Boolean {
        val prefs = context.getSharedPreferences(
            BOARD_CALIBRATION_PREFS,
            Context.MODE_PRIVATE
        )

        if (!prefs.getBoolean(boardCalibrationKey("saved"), false)) {
            return false
        }

        val left = prefs.getFloat(boardCalibrationKey("left"), Float.NaN)
        val top = prefs.getFloat(boardCalibrationKey("top"), Float.NaN)
        val size = prefs.getFloat(boardCalibrationKey("size"), Float.NaN)

        if (
            !left.isFinite() ||
            !top.isFinite() ||
            !size.isFinite() ||
            size <= 0f
        ) {
            return false
        }

        val frameWidth =
            captureFrameWidth.takeIf { it > 0 } ?: currentOverlayBounds().width()
        val frameHeight =
            captureFrameHeight.takeIf { it > 0 } ?: currentOverlayBounds().height()

        val valid =
            size in (frameWidth * 0.55f)..(frameWidth * 1.05f) &&
                left >= -frameWidth * 0.15f &&
                top >= -frameHeight * 0.10f &&
                left + size <= frameWidth * 1.15f &&
                top + size <= frameHeight * 0.95f

        if (!valid) {
            Log.w(
                TAG,
                "BOARD_CALIBRATION_IGNORED left=$left top=$top size=$size"
            )
            return false
        }

        detectedBoardLeft = left
        detectedBoardTop = top
        detectedBoardSize = size
        boardLocked = true
        savedBoardCalibrationActive = true

        Log.d(
            TAG,
            "BOARD_CALIBRATION_LOADED " +
                "left=${"%.1f".format(left)} " +
                "top=${"%.1f".format(top)} " +
                "size=${"%.1f".format(size)}"
        )
        return true
    }

    private fun beginBoardCalibration() {
        if (isProcessing) {
            updateStatus("Đang quét; chờ xong rồi sửa khung")
            return
        }

        calibrationOriginalLeft = detectedBoardLeft
        calibrationOriginalTop = detectedBoardTop
        calibrationOriginalSize = detectedBoardSize

        boardCalibrationMode = true
        boardLocked = true
        hasHintToShow = false
        suggestedMoves.clear()

        floatingPanel?.setCalibrationUi(true)
        overlayView?.postInvalidate()

        updateStatus("Dùng 4 phím để căn khung rồi bấm Lưu")
        Log.d(TAG, "BOARD_CALIBRATION_BEGIN")
    }

    private fun cancelBoardCalibration() {
        detectedBoardLeft = calibrationOriginalLeft
        detectedBoardTop = calibrationOriginalTop
        detectedBoardSize = calibrationOriginalSize

        boardCalibrationMode = false
        floatingPanel?.setCalibrationUi(false)
        overlayView?.postInvalidate()

        updateStatus("Đã hủy chỉnh khung")
        Log.d(TAG, "BOARD_CALIBRATION_CANCELLED")
    }

    private fun saveBoardCalibration() {
        context.getSharedPreferences(
            BOARD_CALIBRATION_PREFS,
            Context.MODE_PRIVATE
        ).edit()
            .putBoolean(boardCalibrationKey("saved"), true)
            .putFloat(boardCalibrationKey("left"), detectedBoardLeft)
            .putFloat(boardCalibrationKey("top"), detectedBoardTop)
            .putFloat(boardCalibrationKey("size"), detectedBoardSize)
            .apply()

        boardLocked = true
        savedBoardCalibrationActive = true
        boardCalibrationMode = false
        floatingPanel?.setCalibrationUi(false)
        overlayView?.postInvalidate()

        updateStatus("Đã lưu vị trí khung 9x9")
        Log.d(
            TAG,
            "BOARD_CALIBRATION_SAVED " +
                "left=${"%.1f".format(detectedBoardLeft)} " +
                "top=${"%.1f".format(detectedBoardTop)} " +
                "size=${"%.1f".format(detectedBoardSize)}"
        )
    }

    private fun moveBoardCalibration(dx: Float, dy: Float) {
        if (!boardCalibrationMode) return

        val frameWidth =
            captureFrameWidth.takeIf { it > 0 } ?: currentOverlayBounds().width()
        val frameHeight =
            captureFrameHeight.takeIf { it > 0 } ?: currentOverlayBounds().height()

        detectedBoardLeft = (detectedBoardLeft + dx).coerceIn(
            -detectedBoardSize * 0.10f,
            frameWidth - detectedBoardSize * 0.90f
        )

        detectedBoardTop = (detectedBoardTop + dy).coerceIn(
            -detectedBoardSize * 0.10f,
            frameHeight - detectedBoardSize * 0.90f
        )

        boardLocked = true
        overlayView?.postInvalidate()

        updateStatus(
            "Khung x=${detectedBoardLeft.toInt()} " +
                "y=${detectedBoardTop.toInt()}"
        )
    }

    private fun boardCalibrationStep(): Float {
        return maxOf(
            2f,
            detectedBoardSize / BOARD_CALIBRATION_STEP_DIVISOR
        )
    }

    private fun setControlDetailsExpanded(expanded: Boolean) {
        floatingPanel?.setControlDetailsExpanded(expanded)
    }

    private fun currentVersionName(): String {
        return try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        } catch (error: Exception) {
            Log.w(TAG, "Không đọc được versionName", error)
            "?"
        }
    }

    /**
     * Tính thời gian kéo theo quãng đường và độ phức tạp của mảnh.
     * Mảnh lớn/xa được kéo chậm hơn để game theo kịp preview; mảnh nhỏ/gần
     * không còn phải chờ đủ một giây như bản cũ. Retry luôn chậm hơn lần đầu.
     */
    private fun cleanCaptureDelayMs(): Long =
        if (host.usesEmbeddedContainer) VD_CLEAN_CAPTURE_DELAY_MS else CLEAN_CAPTURE_DELAY_MS

    private fun visualAlignCaptureDelayMs(): Long =
        if (host.usesEmbeddedContainer) VD_VISUAL_ALIGN_CAPTURE_DELAY_MS else VISUAL_ALIGN_CAPTURE_DELAY_MS

    private fun waitAfterDropMs(): Long = if (host.usesEmbeddedContainer) {
        if (pendingDragClearsLines) VD_AUTO_DRAG_WAIT_AFTER_CLEAR_DROP_MS
        else VD_AUTO_DRAG_WAIT_AFTER_DROP_MS
    } else {
        AUTO_DRAG_WAIT_AFTER_DROP_MS
    }

    private fun postDropVerifyIntervalMs(): Long =
        if (host.usesEmbeddedContainer) VD_POST_DROP_VERIFY_INTERVAL_MS else POST_DROP_VERIFY_INTERVAL_MS

    private fun rescanDelayMs(): Long =
        if (host.usesEmbeddedContainer) VD_RESCAN_DELAY_MS else RESCAN_DELAY_MS

    private fun initialStabilityDelayMs(): Long =
        if (host.usesEmbeddedContainer) VD_INITIAL_STABILITY_DELAY_MS else INITIAL_STABILITY_DELAY_MS

    private fun adaptiveDragDurationMs(
        sourceX: Float,
        sourceY: Float,
        targetX: Float,
        targetY: Float,
        block: BlockShape,
        retry: Boolean
    ): Long {
        val distancePx = kotlin.math.hypot(
            (targetX - sourceX).toDouble(),
            (targetY - sourceY).toDouble()
        ).toFloat()
        val boardCellPx = (detectedBoardSize / GRID_SIZE.toFloat()).coerceAtLeast(1f)
        val distanceCells = distancePx / boardCellPx
        val width = block.cells.maxOf { it.x } - block.cells.minOf { it.x } + 1
        val height = block.cells.maxOf { it.y } - block.cells.minOf { it.y } + 1
        val span = maxOf(width, height)

        return VisualDragServoPolicy.adaptiveDragDurationMs(
            distanceCells = distanceCells,
            cellCount = block.cells.size,
            maxSpan = span,
            retry = retry,
            embeddedVirtualDisplay = host.usesEmbeddedContainer
        )
    }

    fun startFullAuto() {
        if (isAutoPlayActive() || !host.gestureDispatcher.isReady()) return
        handleStartButtonClicked(fullAuto = true)
    }

    private fun handleStartButtonClicked(fullAuto: Boolean = false) {
        emergencyStopRequested = false
        setControlDetailsExpanded(false)

        if (!host.isCaptureReady()) {
            updateStatus("Chưa sẵn sàng chụp khung hình")
            return
        }

        if (boardCalibrationMode) {
            updateStatus("Hãy Lưu hoặc Hủy chỉnh khung trước")
            return
        }

        if (isProcessing) {
            updateStatus("Đang quét, vui lòng chờ kết quả")
            return
        }

        // ONE STEP MODE:
        // Mỗi lần bấm START quét 1 lần, tính đủ các mảnh đang có, vẽ toàn bộ kế hoạch rồi dừng.
        // Trước khi chụp phải ẩn overlay/nút nổi để không nhận nhầm chính gợi ý cũ.
        if (!capturePipelineReady) {
            initializeFrameGeometryIfNeeded()
            capturePipelineReady = host.isCaptureReady()
        }

        if (!capturePipelineReady) {
            updateStatus("Không khởi tạo được bộ chụp khung hình")
            return
        }

        if (fullAuto && !autoDragMode) {
            autoDragMode = true
            refreshPlayModeButton()
        }
        if (autoDragMode) {
            autoPlayRunning = true
            scheduler.cancelAutoLoop()

            // Khi Auto chạy, ẩn toàn bộ bảng điều khiển lớn để không che bàn/mảnh.
            // Chỉ giữ cụm Pause + Exit nhỏ ở góc trên bên phải.
            floatingView?.visibility = View.GONE
            emergencyView?.visibility = View.VISIBLE
            Log.d(TAG, "FULL_AUTO_STARTED controls=compact_only")
        } else {
            autoPlayRunning = false
            emergencyView?.visibility = View.GONE
        }

        scheduler.transitionTo(XepGachSessionPhase.Scanning)
        isProcessing = true
        captureRequested = false
        hasHintToShow = false
        waitingUserMove = false
        suggestedMoves.clear()
        currentBlocks.clear()

        // Giữ boardRect đã khóa thành công từ lần quét trước.
        if (FAST_FIXED_BOARD) boardLocked = true
        Log.d(
            TAG,
            "BOARD_LOCK_START reuse=$boardLocked " +
                "left=${"%.1f".format(detectedBoardLeft)} " +
                "top=${"%.1f".format(detectedBoardTop)} " +
                "size=${"%.1f".format(detectedBoardSize)}"
        )
        scanRetryCount = 0
        previousAttemptFingerprint = ""
        previousAttemptFingerprintCount = 0
        previousAttemptFingerprintFirstSeenElapsedMs = 0L
        boardRedetectAttempted = false
        overlayView?.postInvalidate()
        updateStatus("Đang quét...")

        enterCleanCaptureMode()

        // VirtualDisplay đã chạy sẵn. Sau khi overlay biến mất, chỉ cần lấy frame mới tiếp theo.
        requestNextCapture(cleanCaptureDelayMs())
    }

    private fun resetAutomationState() {
        captureRequested = false
        isProcessing = false
        autoDragScheduled = false
        autoPlayRunning = false
        visualAlignmentCaptureRequested = false
        pendingDragVerification = false
        pendingDragFingerprint = ""
        hasHintToShow = false
        waitingUserMove = false
        suggestedMoves.clear()
        currentBlocks.clear()
        rewardPopupDismissInProgress = false
        rewardPopupTapAttempts = 0
        lastRewardPopupDetectedAt = 0L

        scheduler.cancelAllPending()
        scheduler.transitionTo(XepGachSessionPhase.Stopped)
        clearPendingDragState()
    }

    fun stopAutomationImmediately(source: String) {
        emergencyStopRequested = true
        Log.w(TAG, "EMERGENCY_STOP source=$source")

        resetAutomationState()
        host.gestureDispatcher.requestEmergencyCancel()
        emergencyView?.visibility = View.GONE
        floatingView?.visibility = View.VISIBLE

        exitCleanCaptureMode()
        overlayView?.postInvalidate()
        host.onStopTriggered()
        updateStatus("ĐÃ DỪNG — bấm Start để chạy lại")
    }

    fun exitServiceImmediately(source: String) {
        if (serviceDestroying) return

        serviceDestroying = true
        emergencyStopRequested = true
        Log.w(TAG, "EMERGENCY_EXIT source=$source")

        resetAutomationState()
        host.gestureDispatcher.requestEmergencyCancel()

        // Ẩn ngay để người dùng thấy lệnh Exit đã được nhận.
        emergencyView?.visibility = View.GONE
        floatingView?.visibility = View.GONE
        overlayView?.visibility = View.GONE

        destroy()
        host.onExitRequested()
    }

    private fun currentOverlayBounds(): Rect = host.currentOverlayBounds()

    private fun boardHash(): String = XepGachBoardState.hash(boardState)

    private fun boardHash(board: Array<IntArray>): String = XepGachBoardState.hash(board)

    private fun expectedBoardAfterMove(move: BestMove, block: BlockShape): Array<IntArray>? {
        val expected = XepGachBoardState.simulateMove(
            boardState, block.cells.map { it.x to it.y }, move.row, move.col, GRID_SIZE
        )
        if (expected == null) {
            Log.e(TAG, "AUTO_DRAG_EXPECTED_INVALID slot=${move.blockIndex} " +
                "at=(${move.row},${move.col})")
        }
        return expected
    }

    private fun boardMismatchSummary(expected: Array<IntArray>): String =
        XepGachBoardState.mismatchSummary(expected, boardState, GRID_SIZE)

    private fun updateStatus(message: String) {
        floatingPanel?.updateStatus(message)
    }


    private fun isScoreRewardPopupVisible(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int
    ): Boolean {
        val result = XepGachPopupDetector.detectScoreRewardPopup(
            buffer = buffer,
            width = width,
            height = height,
            ps = ps,
            rs = rs,
            detectedBoardLeft = detectedBoardLeft,
            detectedBoardTop = detectedBoardTop,
            detectedBoardSize = detectedBoardSize
        )
        if (result.detected) {
            rewardPopupCenterX = result.centerX
            rewardPopupCenterY = result.centerY
            rewardPopupMinX = result.minX
            rewardPopupMinY = result.minY
            rewardPopupMaxX = result.maxX
            rewardPopupMaxY = result.maxY
        }
        return result.detected
    }

    private fun detectTipGiveUpPopup(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int
    ): PointF? {
        val result = XepGachPopupDetector.detectTipGiveUpPopup(
            buffer = buffer,
            width = width,
            height = height,
            ps = ps,
            rs = rs
        )
        return if (result != null) PointF(result.tapX, result.tapY) else null
    }

    private fun detectWinnerChallengeAgainPopup(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int
    ): PointF? {
        val result = XepGachPopupDetector.detectWinnerChallengeAgainPopup(
            buffer = buffer,
            width = width,
            height = height,
            ps = ps,
            rs = rs
        )
        winnerPopupHighConfidence = result?.highConfidence == true
        winnerPopupIsLoseScreen = result?.isLoseScreen == true
        return if (result != null) PointF(result.tapX, result.tapY) else null
    }

    private fun resetRewardPopupGuardAfterNormalFrame() {
        rewardPopupDismissInProgress = false

        val elapsed =
            SystemClock.elapsedRealtime() - lastRewardPopupDetectedAt

        if (elapsed > 2_500L) {
            rewardPopupTapAttempts = 0
            rewardPopupMinX = -1
            rewardPopupMinY = -1
            rewardPopupMaxX = -1
            rewardPopupMaxY = -1
            rewardPopupCenterX = Float.NaN
            rewardPopupCenterY = Float.NaN
        }
    }

    private fun handlePopupTapAction(
        tapX: Float,
        tapY: Float,
        statusText: String,
        detectedLogLabel: String,
        completedReason: String,
        rescanDelayMs: Long
    ) {
        if (serviceDestroying || emergencyStopRequested) return

        val nowElapsed = SystemClock.elapsedRealtime()
        if (rewardPopupDismissInProgress) {
            if (nowElapsed - lastRewardPopupDetectedAt <= 4_000L) {
                Log.d(TAG, "${detectedLogLabel}_DISMISS_ALREADY_RUNNING")
                return
            }
            Log.w(TAG, "${detectedLogLabel}_STALE_DISMISS_GUARD_RESET")
            rewardPopupDismissInProgress = false
        }

        rewardPopupDismissInProgress = true
        lastRewardPopupDetectedAt = nowElapsed

        isProcessing = false
        captureRequested = false
        hasHintToShow = false
        suggestedMoves.clear()
        exitCleanCaptureMode()
        overlayView?.postInvalidate()

        if (!autoPlayRunning || !autoDragMode) {
            rewardPopupDismissInProgress = false
            updateStatus("Có popup kết thúc/vật phẩm — chạm màn hình để tiếp tục")
            Log.w(TAG, "${detectedLogLabel}_WAITING_MANUAL_TAP")
            return
        }

        if (!host.gestureDispatcher.isReady()) {
            rewardPopupDismissInProgress = false
            updateStatus("Đang chờ TouchBridge/Trợ năng sẵn sàng để bấm popup...")
            Log.w(TAG, "${detectedLogLabel}_DISPATCHER_NOT_READY_RETRY")
            scheduleAutoLoopScan(
                reason = "chờ touch dispatcher sẵn sàng cho popup",
                delayMs = 650L
            )
            return
        }

        if (rewardPopupTapAttempts >= REWARD_POPUP_MAX_TAP_ATTEMPTS) {
            rewardPopupDismissInProgress = false

            if (detectedLogLabel == "REWARD_POPUP_DETECTED") {
                // Reward popup can ignore taps near the item card. Do not lock Auto
                // permanently after five attempts; restart the tap pattern and keep trying.
                Log.w(
                    TAG,
                    "${detectedLogLabel}_RETRY_CYCLE_RESET attempts=$rewardPopupTapAttempts"
                )
                rewardPopupTapAttempts = 0
                scheduleAutoLoopScan(
                    reason = "thử lại popup nhận thưởng bằng điểm chạm khác",
                    delayMs = 1_200L
                )
            } else {
                Log.w(
                    TAG,
                    "${detectedLogLabel}_RETRY_CYCLE_RESET attempts=$rewardPopupTapAttempts"
                )
                rewardPopupTapAttempts = 0
                scheduleAutoLoopScan(
                    reason = "thử lại nút Khiêu chiến lại",
                    delayMs = 1_200L
                )
            }
            return
        }

        rewardPopupTapAttempts++
        updateStatus("$statusText ($rewardPopupTapAttempts/$REWARD_POPUP_MAX_TAP_ATTEMPTS)")
        Log.w(
            TAG,
            "$detectedLogLabel attempt=$rewardPopupTapAttempts " +
                "tap=(${"%.1f".format(tapX)},${"%.1f".format(tapY)})"
        )

        val onTapCompleted: () -> Unit = {
            mainHandler.post {
                rewardPopupDismissInProgress = false
                Log.d(TAG, "${detectedLogLabel}_TAP_COMPLETED")
                scheduleAutoLoopScan(
                    reason = completedReason,
                    delayMs = rescanDelayMs
                )
            }
            Unit
        }

        val onTapCancelled: () -> Unit = {
            mainHandler.post {
                rewardPopupDismissInProgress = false
                Log.w(TAG, "${detectedLogLabel}_TAP_CANCELLED")
                scheduleAutoLoopScan(
                    reason = "thử lại đóng popup",
                    delayMs = rescanDelayMs
                )
            }
            Unit
        }

        val started =
            if (detectedLogLabel == "REWARD_POPUP_DETECTED") {
                host.gestureDispatcher.performPopupPress(
                    x = tapX,
                    y = tapY,
                    durationMs = 460L,
                    onCompleted = onTapCompleted,
                    onCancelled = onTapCancelled
                )
            } else {
                host.gestureDispatcher.performTap(
                    x = tapX,
                    y = tapY,
                    durationMs = REWARD_POPUP_TAP_DURATION_MS,
                    onCompleted = onTapCompleted,
                    onCancelled = onTapCancelled
                )
            }

        if (!started) {
            rewardPopupDismissInProgress = false
            Log.w(TAG, "${detectedLogLabel}_TAP_NOT_STARTED")
            scheduleAutoLoopScan(
                reason = "tap popup chưa bắt đầu",
                delayMs = rescanDelayMs
            )
        }
    }

    private fun handleTipGiveUpPopup(
        tapX: Float,
        tapY: Float
    ) {
        autoDragScheduled = false
        clearPendingDragState()
        handlePopupTapAction(
            tapX = tapX,
            tapY = tapY,
            statusText = "Hết chỗ — đang bấm Give Up để sang màn hình Lose",
            detectedLogLabel = "TIP_POPUP_GIVE_UP",
            completedReason = "đã bấm Give Up",
            rescanDelayMs = if (host.usesEmbeddedContainer) VD_WINNER_POPUP_RESCAN_DELAY_MS else WINNER_POPUP_RESCAN_DELAY_MS
        )
    }

    private fun handleWinnerChallengePopup(
        tapX: Float,
        tapY: Float
    ) {
        autoDragScheduled = false
        clearPendingDragState()
        lastStableBoardHash = ""
        lastStableBlockCount = -1
        lastStablePieceSignature = ""
        val isLose = winnerPopupIsLoseScreen
        handlePopupTapAction(
            tapX = tapX,
            tapY = tapY,
            statusText = if (isLose) {
                "Màn hình Lose — đang bấm Challenge Again để chơi lại"
            } else {
                "Đang bấm Khiêu chiến lại để chơi tiếp"
            },
            detectedLogLabel = if (isLose) "LOSE_POPUP_CHALLENGE_AGAIN" else "WINNER_POPUP_CHALLENGE_AGAIN",
            completedReason = if (isLose) "đã bấm Challenge Again sau Lose" else "đã bấm Khiêu chiến lại",
            rescanDelayMs = if (host.usesEmbeddedContainer) VD_WINNER_POPUP_RESCAN_DELAY_MS else WINNER_POPUP_RESCAN_DELAY_MS
        )
    }

    private fun handleScoreRewardPopup(
        frameWidth: Int,
        frameHeight: Int
    ) {
        val target = XepGachRewardTapPlanner.target(
            frameWidth = frameWidth,
            frameHeight = frameHeight,
            minX = rewardPopupMinX,
            minY = rewardPopupMinY,
            maxX = rewardPopupMaxX,
            maxY = rewardPopupMaxY,
            detectedCenterX = rewardPopupCenterX,
            detectedCenterY = rewardPopupCenterY,
            attempts = rewardPopupTapAttempts
        )

        pendingDragVerification = false

        Log.d(
            TAG,
            "REWARD_POPUP_TAP_TARGET_DYNAMIC index=${target.attemptIndex} " +
                "tap=(${"%.1f".format(target.x)},${"%.1f".format(target.y)}) " +
                "center=(${"%.1f".format(target.centerX)},${"%.1f".format(target.centerY)}) " +
                "bbox=[$rewardPopupMinX,$rewardPopupMinY..$rewardPopupMaxX,$rewardPopupMaxY]"
        )

        handlePopupTapAction(
            tapX = target.x,
            tapY = target.y,
            statusText = "Đang nhận thưởng và tiếp tục Auto",
            detectedLogLabel = "REWARD_POPUP_DETECTED",
            completedReason = "đã chạm đóng cửa sổ nhận thưởng",
            rescanDelayMs = if (host.usesEmbeddedContainer) VD_REWARD_POPUP_RESCAN_DELAY_MS else REWARD_POPUP_RESCAN_DELAY_MS
        )
    }

    private fun captureBoardCellColors(
        buffer: ByteBuffer, width: Int, height: Int, ps: Int, rs: Int
    ): IntArray = XepGachBoardFrameSampler.captureBoardCellColors(
        buffer, width, height, ps, rs, detectedBoardLeft, detectedBoardTop,
        detectedBoardSize, GRID_SIZE
    )

    private fun captureBoardOccupancy(
        buffer: ByteBuffer, width: Int, height: Int, ps: Int, rs: Int
    ): Array<IntArray> = XepGachBoardFrameSampler.captureBoardOccupancy(
        buffer, width, height, ps, rs, detectedBoardLeft, detectedBoardTop,
        detectedBoardSize, GRID_SIZE
    )

    private fun captureVisualBoardFrame(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int
    ): VisualBoardFrame = XepGachBoardFrameSampler.captureVisualBoardFrame(
        buffer = buffer,
        width = width,
        height = height,
        ps = ps,
        rs = rs,
        boardLeft = detectedBoardLeft,
        boardTop = detectedBoardTop,
        boardSize = detectedBoardSize,
        gridSize = GRID_SIZE
    )

    private fun colorDistance(first: Int, second: Int): Int {
        val red =
            kotlin.math.abs(
                ((first shr 16) and 0xFF) -
                    ((second shr 16) and 0xFF)
            )
        val green =
            kotlin.math.abs(
                ((first shr 8) and 0xFF) -
                    ((second shr 8) and 0xFF)
            )
        val blue =
            kotlin.math.abs(
                (first and 0xFF) -
                    (second and 0xFF)
            )
        return (red + green + blue) / 3
    }

    private fun detectVisualPreview(
        frame: VisualBoardFrame,
        block: BlockShape,
        expectedMove: BestMove
    ): VisualPreviewPlacement? {
        val baseline = visualBaselineBoard ?: return null
        return XepGachVisualMatcher.detectVisualPreview(
            frame = frame,
            baseline = baseline,
            baselineColors = visualBaselineColors,
            block = block,
            expectedMove = expectedMove,
            gridSize = GRID_SIZE,
            visualAlignDiffThreshold = VISUAL_ALIGN_DIFF_THRESHOLD,
            colorDistanceFn = ::colorDistance
        )
    }

    private fun isInsideBoardReleaseCell(row: Int, col: Int): Boolean {
        return XepGachVisualMatcher.isInsideBoardReleaseCell(row, col, GRID_SIZE)
    }

    private fun isInsideExtendedReleaseArea(row: Int, col: Int): Boolean {
        return XepGachVisualMatcher.isInsideExtendedReleaseArea(row, col, GRID_SIZE)
    }

    private fun boardExtendedReleasePoint(row: Int, col: Int): Pair<Float, Float> {
        val frameWidth = captureFrameWidth.takeIf { it > 0 } ?: currentOverlayBounds().width()
        val frameHeight = captureFrameHeight.takeIf { it > 0 } ?: currentOverlayBounds().height()
        return XepGachVisualMatcher.boardExtendedReleasePoint(
            row = row,
            col = col,
            boardLeft = detectedBoardLeft,
            boardTop = detectedBoardTop,
            boardSize = detectedBoardSize,
            gridSize = GRID_SIZE,
            releaseCellCenter = AUTO_DRAG_RELEASE_CELL_CENTER,
            frameWidth = frameWidth,
            frameHeight = frameHeight
        )
    }

    private fun visualSearchOffsets(
        baseRow: Int,
        baseCol: Int,
        block: BlockShape
    ): List<Pair<Int, Int>> = XepGachVisualMatcher.visualSearchOffsets(baseRow, baseCol, block, GRID_SIZE)

    private fun requestVisualAlignmentCapture(reason: String) {
        if (
            !autoPlayRunning ||
            !autoDragMode ||
            serviceDestroying ||
            !host.gestureDispatcher.hasHeldDrag()
        ) {
            returnHeldPieceAndRetrySource("drag không còn được giữ")
            return
        }

        visualAlignmentCaptureRequested = true
        captureRequested = false
        isProcessing = true
        enterCleanCaptureMode()
        updateStatus("Đang nhìn preview để căn đúng ô...")
        Log.d(
            TAG,
            "VISUAL_ALIGN_CAPTURE reason=$reason " +
                "release=($visualCurrentReleaseRow,$visualCurrentReleaseCol)"
        )
        requestNextCapture(visualAlignCaptureDelayMs())
    }

    private fun handleVisualAlignmentFrame(frame: VisualBoardFrame) {
        val move = pendingDragMove
        val block = pendingDragBlock

        if (move == null || block == null) {
            returnHeldPieceAndRetrySource("mất trạng thái nước đi")
            return
        }

        val placement = detectVisualPreview(
            frame = frame,
            block = block,
            expectedMove = move
        )

        if (placement == null) {
            visualNoPreviewCount++

            // Chụp lại một frame tại cùng vị trí để tránh bỏ sót animation đầu.
            if (visualNoPreviewCount == 1) {
                requestVisualAlignmentCapture("đợi preview ổn định")
                return
            }

            val offsets = visualSearchOffsets(
                baseRow = visualBaseReleaseRow,
                baseCol = visualBaseReleaseCol,
                block = block
            )

            val maxSearchStepsForBlock =
                when {
                    block.cells.size >= 7 -> 6
                    block.cells.size <= 3 -> 8
                    else -> 10
                }
            while (
                visualSearchIndex < offsets.size &&
                visualSearchIndex < maxSearchStepsForBlock
            ) {
                val (rowDelta, colDelta) = offsets[visualSearchIndex++]
                val candidateRow = visualBaseReleaseRow + rowDelta
                val candidateCol = visualBaseReleaseCol + colDelta

                if (!isInsideExtendedReleaseArea(candidateRow, candidateCol)) {
                    Log.w(
                        TAG,
                        "VISUAL_ALIGN_SKIP_OUTSIDE " +
                            "step=$visualSearchIndex " +
                            "release=($candidateRow,$candidateCol) " +
                            "delta=($rowDelta,$colDelta)"
                    )
                    continue
                }

                val (targetX, targetY) =
                    boardExtendedReleasePoint(candidateRow, candidateCol)

                Log.w(
                    TAG,
                    "VISUAL_ALIGN_SEARCH no_preview=true " +
                        "step=$visualSearchIndex " +
                        "delta=($rowDelta,$colDelta) " +
                        "release=($candidateRow,$candidateCol)"
                )

                visualServoState = VisualDragServoPolicy.ServoState()
                moveHeldFingerForVisual(
                    targetX = targetX,
                    targetY = targetY,
                    reason = "tìm preview",
                    snapToCellCenter = true
                )
                return
            }

            returnHeldPieceAndRetrySource(
                "không thấy preview trong vùng mở rộng quanh bàn 9x9"
            )
            return
        }

        visualNoPreviewCount = 0

        if (
            placement.row == move.row &&
            placement.col == move.col
        ) {
            val cellPx = detectedBoardSize / GRID_SIZE.toFloat()
            if (
                pendingRejectedReleasePoints.isNotEmpty() &&
                VisualDragServoPolicy.isNearRejectedPoint(
                    visualCurrentTargetX,
                    visualCurrentTargetY,
                    pendingRejectedReleasePoints,
                    cellPx
                )
            ) {
                val baseline = visualBaselineBoard ?: boardState
                val blockedSides = VisualDragServoPolicy.computeBlockedSides(
                    board = baseline,
                    pieceCells = block.cells.map { it.x to it.y },
                    targetRow = move.row,
                    targetCol = move.col,
                    gridSize = GRID_SIZE
                )
                val frameWidth = captureFrameWidth.takeIf { it > 0 } ?: currentOverlayBounds().width()
                val frameHeight = captureFrameHeight.takeIf { it > 0 } ?: currentOverlayBounds().height()
                val escapeTarget = VisualDragServoPolicy.findSubCellEscapeTargetPx(
                    anchorX = visualCurrentTargetX,
                    anchorY = visualCurrentTargetY,
                    rejectedPoints = pendingRejectedReleasePoints,
                    blockedSides = blockedSides,
                    boardLeft = detectedBoardLeft,
                    boardTop = detectedBoardTop,
                    boardSize = detectedBoardSize,
                    gridSize = GRID_SIZE,
                    frameWidth = frameWidth,
                    frameHeight = frameHeight
                )
                if (escapeTarget != null && visualAdjustmentCount < VISUAL_ALIGN_MAX_ADJUSTMENTS) {
                    val escapeDx = escapeTarget.x - visualCurrentTargetX
                    val escapeDy = escapeTarget.y - visualCurrentTargetY
                    visualAdjustmentCount++
                    visualServoState = VisualDragServoPolicy.servoStateAfterEscape(escapeDx, escapeDy)
                    visualStableMatchCount = 0
                    visualStableMatchRow = Int.MIN_VALUE
                    visualStableMatchCol = Int.MIN_VALUE
                    Log.w(
                        TAG,
                        "VISUAL_ALIGN_ESCAPE_REJECTED sid=${host.sessionId} " +
                            "from=(${"%.1f".format(visualCurrentTargetX)},${"%.1f".format(visualCurrentTargetY)}) " +
                            "to=(${"%.1f".format(escapeTarget.x)},${"%.1f".format(escapeTarget.y)}) " +
                            "blocked=(T=${blockedSides.topBlocked},B=${blockedSides.bottomBlocked}," +
                            "L=${blockedSides.leftBlocked},R=${blockedSides.rightBlocked}) " +
                            "rejectedCount=${pendingRejectedReleasePoints.size}"
                    )
                    moveHeldFingerForVisual(
                        targetX = escapeTarget.x,
                        targetY = escapeTarget.y,
                        reason = "né điểm thả bị game từ chối",
                        snapToCellCenter = false
                    )
                    return
                }
            }

            val releaseOutsideBoard =
                !isInsideBoardReleaseCell(
                    visualCurrentReleaseRow,
                    visualCurrentReleaseCol
                )

            // Từ thời điểm game đã phóng to mảnh và preview xuất hiện trên bàn,
            // chỉ preview thực tế mới là nguồn sự thật. Không tiếp tục căn theo
            // model của mảnh dưới khay, residual cũ hay adaptive offset.
            val sameStableTarget =
                visualStableMatchRow == placement.row &&
                    visualStableMatchCol == placement.col

            if (sameStableTarget) {
                visualStableMatchCount++
            } else {
                visualStableMatchRow = placement.row
                visualStableMatchCol = placement.col
                visualStableMatchCount = 1
            }

            val baseRequiredStableFrames =
                if (releaseOutsideBoard || block.cells.size >= 7) 3 else 2
            val requiredStableFrames = ExactCellMemoryRepository.requiredStableFramesForPreview(
                baseRequiredFrames = baseRequiredStableFrames,
                fastLockActive = pendingExactMemoryFastLock,
                visualAdjustmentCount = visualAdjustmentCount,
                visualSearchIndex = visualSearchIndex,
                occupiedHits = placement.occupiedHits,
                pieceCellCount = block.cells.size,
                strongDifferenceHits = placement.strongDifferenceHits
            )

            Log.d(
                TAG,
                "VISUAL_ALIGN_PREVIEW_IS_SOURCE_OF_TRUTH " +
                    "preview=(${placement.row},${placement.col}) " +
                    "target=(${move.row},${move.col}) " +
                    "stable=$visualStableMatchCount/$requiredStableFrames " +
                    "fastLock=${requiredStableFrames == 1} " +
                    "edge=$releaseOutsideBoard " +
                    "occupied=${placement.occupiedHits}/${block.cells.size} " +
                    "strong=${placement.strongDifferenceHits}/${block.cells.size}"
            )

            if (visualStableMatchCount < requiredStableFrames) {
                Log.d(TAG, "VISUAL_ALIGN_STABLE_RECHECK_NO_MOVE")
                requestVisualAlignmentCapture("xác nhận preview đúng nhiều frame")
                return
            }

            visualEdgeWeakFrameCount = 0
            Log.d(
                TAG,
                "VISUAL_ALIGN_MATCH_LOCKED_BY_PREVIEW " +
                    "preview=(${placement.row},${placement.col}) " +
                    "target=(${move.row},${move.col}) " +
                    "stable=$visualStableMatchCount/$requiredStableFrames"
            )
            Log.d(
                TAG,
                "VISUAL_ALIGN_IGNORE_MODEL_OFFSET_AFTER_PREVIEW " +
                    "oldOffset=(${"%.2f".format(pendingDragOffsetXCells)}," +
                    "${"%.2f".format(pendingDragOffsetYCells)})"
            )

            // Không dịch ngón tay thêm sau khi preview đã đúng và ổn định.
            // Đồng thời xóa offset cũ để retry sau này bắt đầu sạch.
            val additionalRowDelta =
                visualCurrentReleaseRow - visualBaseReleaseRow
            val additionalColDelta =
                visualCurrentReleaseCol - visualBaseReleaseCol
            pendingPreviewLearnRowDelta = AutoLearningPolicy.cumulativeDelta(
                pendingAppliedPreviewRowDelta,
                visualCurrentReleaseRow,
                visualBaseReleaseRow
            )
            pendingPreviewLearnColDelta = AutoLearningPolicy.cumulativeDelta(
                pendingAppliedPreviewColDelta,
                visualCurrentReleaseCol,
                visualBaseReleaseCol
            )
            pendingPreviewLearnValid = true
            val originalSourceIndex = currentOriginalSourceIndex()
            Log.d(
                TAG,
                "PREVIEW_MEMORY_CANDIDATE shape=$pendingDragShapeKey key=$pendingPreviewMemoryKey " +
                    "applied=($pendingAppliedPreviewRowDelta,$pendingAppliedPreviewColDelta) " +
                    "additional=($additionalRowDelta,$additionalColDelta) " +
                    "cumulative=($pendingPreviewLearnRowDelta,$pendingPreviewLearnColDelta) " +
                    "sourceOriginal=$originalSourceIndex"
            )
            pendingDragOffsetXCells = 0f
            pendingDragOffsetYCells = 0f
            visualEdgeInsetApplied = false
            releaseHeldPieceAfterVisualMatch()
            return
        }

        // Preview đang ở vị trí khác target: reset bộ đếm ổn định trước khi căn.
        visualStableMatchCount = 0
        visualStableMatchRow = Int.MIN_VALUE
        visualStableMatchCol = Int.MIN_VALUE

        if (visualAdjustmentCount >= VISUAL_ALIGN_MAX_ADJUSTMENTS) {
            returnHeldPieceAndRetrySource("preview chưa căn được sau nhiều lần")
            return
        }

        val rowDelta = move.row - placement.row
        val colDelta = move.col - placement.col
        val frameWidth = captureFrameWidth.takeIf { it > 0 } ?: currentOverlayBounds().width()
        val frameHeight = captureFrameHeight.takeIf { it > 0 } ?: currentOverlayBounds().height()
        val servoStep = VisualDragServoPolicy.computeNextTargetPx(
            currentX = visualCurrentTargetX,
            currentY = visualCurrentTargetY,
            rowDelta = rowDelta,
            colDelta = colDelta,
            state = visualServoState,
            boardLeft = detectedBoardLeft,
            boardTop = detectedBoardTop,
            boardSize = detectedBoardSize,
            gridSize = GRID_SIZE,
            frameWidth = frameWidth,
            frameHeight = frameHeight
        )
        visualServoState = servoStep.nextState
        visualAdjustmentCount++

        Log.w(
            TAG,
            "VISUAL_ALIGN_ADJUST from=(${placement.row},${placement.col}) " +
                "to=(${move.row},${move.col}) " +
                "delta=($rowDelta,$colDelta) " +
                "stepCells=(${"%.2f".format(servoStep.rowStepCells)},${"%.2f".format(servoStep.colStepCells)}) " +
                "bisect=(${servoStep.bisectedRow},${servoStep.bisectedCol}) " +
                "attempt=$visualAdjustmentCount/$VISUAL_ALIGN_MAX_ADJUSTMENTS"
        )

        moveHeldFingerForVisual(
            targetX = servoStep.target.x,
            targetY = servoStep.target.y,
            reason = "căn preview theo gợi ý",
            snapToCellCenter = false
        )
    }

    private fun moveHeldFingerForVisual(
        targetX: Float,
        targetY: Float,
        reason: String,
        snapToCellCenter: Boolean = false
    ) {
        val cell = detectedBoardSize / GRID_SIZE.toFloat()
        val frameWidth = captureFrameWidth.takeIf { it > 0 } ?: currentOverlayBounds().width()
        val frameHeight = captureFrameHeight.takeIf { it > 0 } ?: currentOverlayBounds().height()

        val safeTargetX: Float
        val safeTargetY: Float
        val safeRow: Int
        val safeCol: Int

        if (snapToCellCenter) {
            val requestedCol =
                kotlin.math.floor(
                    ((targetX - detectedBoardLeft) / cell).toDouble()
                ).toInt()
            val requestedRow =
                kotlin.math.floor(
                    ((targetY - detectedBoardTop) / cell).toDouble()
                ).toInt()

            safeCol = requestedCol.coerceIn(
                VisualDragServoPolicy.EXTENDED_MIN_COL,
                GRID_SIZE + VisualDragServoPolicy.EXTENDED_MAX_COL_EXTRA
            )
            safeRow = requestedRow.coerceIn(
                VisualDragServoPolicy.EXTENDED_MIN_ROW,
                GRID_SIZE + VisualDragServoPolicy.EXTENDED_MAX_ROW_EXTRA
            )
            val snapped = boardExtendedReleasePoint(safeRow, safeCol)
            safeTargetX = snapped.first
            safeTargetY = snapped.second

            if (safeRow != requestedRow || safeCol != requestedCol) {
                Log.w(
                    TAG,
                    "VISUAL_ALIGN_CLAMP_EXTENDED " +
                        "requested=($requestedRow,$requestedCol) " +
                        "clamped=($safeRow,$safeCol)"
                )
            }
        } else {
            val clamped = VisualDragServoPolicy.clampContinuousTargetPx(
                rawX = targetX,
                rawY = targetY,
                boardLeft = detectedBoardLeft,
                boardTop = detectedBoardTop,
                boardSize = detectedBoardSize,
                gridSize = GRID_SIZE,
                frameWidth = frameWidth,
                frameHeight = frameHeight
            )
            safeTargetX = clamped.x
            safeTargetY = clamped.y
            safeRow = clamped.releaseRow
            safeCol = clamped.releaseCol

            if (clamped.clampedToExtendedBoard || clamped.clampedToFrame) {
                Log.w(
                    TAG,
                    "VISUAL_ALIGN_CLAMP_CONTINUOUS " +
                        "raw=(${"%.1f".format(targetX)},${"%.1f".format(targetY)}) " +
                        "clamped=(${"%.1f".format(safeTargetX)},${"%.1f".format(safeTargetY)}) " +
                        "release=($safeRow,$safeCol)"
                )
            }
        }

        val moveDistancePx = kotlin.math.hypot(
            (safeTargetX - visualCurrentTargetX).toDouble(),
            (safeTargetY - visualCurrentTargetY).toDouble()
        ).toFloat()

        visualCurrentTargetX = safeTargetX
        visualCurrentTargetY = safeTargetY
        visualCurrentReleaseRow = safeRow
        visualCurrentReleaseCol = safeCol

        Log.d(
            TAG,
            "VISUAL_ALIGN_MOVE_INSIDE release=($safeRow,$safeCol) " +
                "px=(${"%.1f".format(safeTargetX)},${"%.1f".format(safeTargetY)}) " +
                "subCell=${!snapToCellCenter} reason=$reason"
        )

        // Khi đã kéo sai vị trí lần đầu, di chuyển ngón tay chậm hơn để game
        // kịp cập nhật preview; với bước chỉnh sub-cell ngắn thì đi gọn hơn.
        val isShortFineStep = !snapToCellCenter && moveDistancePx <= cell * 1.15f
        val visualMoveDurationMs = if (host.usesEmbeddedContainer) {
            when {
                reason == "tìm preview" -> 300L
                isShortFineStep -> 180L
                else -> 260L
            }
        } else {
            when {
                reason == "tìm preview" -> 460L
                isShortFineStep -> 240L
                else -> 380L
            }
        }
        val visualMoveHoldMs = if (host.usesEmbeddedContainer) {
            when {
                reason == "tìm preview" -> 160L
                isShortFineStep -> 110L
                else -> 140L
            }
        } else {
            when {
                reason == "tìm preview" -> 260L
                isShortFineStep -> 180L
                else -> 220L
            }
        }

        Log.d(
            TAG,
            "VISUAL_ALIGN_MOVE_SPEED reason=$reason " +
                "durationMs=$visualMoveDurationMs holdMs=$visualMoveHoldMs"
        )

        val started = host.gestureDispatcher.moveHeldDrag(
            endX = safeTargetX,
            endY = safeTargetY,
            durationMs = visualMoveDurationMs,
            holdMs = visualMoveHoldMs,
            onHoldingAtTarget = {
                mainHandler.post {
                    requestVisualAlignmentCapture(reason)
                }
            },
            onCancelled = {
                mainHandler.post {
                    handleVisualGestureCancelled("move visual bị hủy")
                }
            }
        )

        if (!started) {
            handleVisualGestureCancelled("không tiếp tục được gesture")
        }
    }

    private fun releaseHeldPieceAfterVisualMatch() {
        if (
            !isInsideExtendedReleaseArea(
                visualCurrentReleaseRow,
                visualCurrentReleaseCol
            )
        ) {
            Log.e(
                TAG,
                "VISUAL_ALIGN_RELEASE_REJECT outside_extended_area " +
                    "release=($visualCurrentReleaseRow," +
                    "$visualCurrentReleaseCol)"
            )
            returnHeldPieceAndRetrySource(
                "không nhả vì điểm thả vượt vùng an toàn"
            )
            return
        }

        if (pendingDragMove == null) {
            returnHeldPieceAndRetrySource("mất target trước khi nhả")
            return
        }
        val block = pendingDragBlock ?: run {
            returnHeldPieceAndRetrySource("mất block trước khi nhả")
            return
        }

        // Preview trên bàn đã được xác nhận ổn định. Không học residual từ
        // vị trí ngón tay vì kích thước mảnh dưới khay và mảnh đã phóng to khác nhau.
        pendingDragOffsetXCells = 0f
        pendingDragOffsetYCells = 0f
        Log.d(
            TAG,
            "VISUAL_ALIGN_OFFSET_LEARNING_SKIPPED shape=$pendingDragShapeKey " +
                "reason=preview_on_board_is_source_of_truth"
        )

        val releaseOutsideBoard =
            !isInsideBoardReleaseCell(
                visualCurrentReleaseRow,
                visualCurrentReleaseCol
            )
        val releaseHoldMs =
            if (releaseOutsideBoard) VISUAL_ALIGN_EDGE_RELEASE_HOLD_MS
            else VISUAL_ALIGN_RELEASE_HOLD_MS

        if (releaseOutsideBoard) {
            Log.d(
                TAG,
                "VISUAL_ALIGN_EDGE_RELEASE_STABILIZE " +
                    "release=($visualCurrentReleaseRow,$visualCurrentReleaseCol) " +
                    "holdMs=$releaseHoldMs"
            )
        }

        // On VirtualDisplayTouchBridge, ACTION_UP can be dispatched cleanly at the
        // exact preview-locked coordinates without an AccessibilityService edge micro-nudge
        // that risks jolting the piece off its confirmed cell at the final moment.
        val releaseNudgeXOverridePx: Float?
        val releaseNudgeYOverridePx: Float?
        val effectiveReleaseHoldMs: Long

        if (host.usesEmbeddedContainer) {
            releaseNudgeXOverridePx = null
            releaseNudgeYOverridePx = null
            effectiveReleaseHoldMs = minOf(releaseHoldMs, VD_RELEASE_HOLD_MS)
            Log.d(
                TAG,
                "VISUAL_ALIGN_CLEAN_VD_RELEASE sid=${host.sessionId} " +
                    "release=($visualCurrentReleaseRow,$visualCurrentReleaseCol) " +
                    "px=(${"%.1f".format(visualCurrentTargetX)},${"%.1f".format(visualCurrentTargetY)}) " +
                    "holdMs=$effectiveReleaseHoldMs"
            )
        } else {
            val boardCellPx = detectedBoardSize / GRID_SIZE.toFloat()
            val largeOrWideBlock = block.cells.size >= 7 ||
                (block.cells.maxOf { it.x } - block.cells.minOf { it.x } + 1) >= 4 ||
                (block.cells.maxOf { it.y } - block.cells.minOf { it.y } + 1) >= 4
            // The preview is already confirmed at the exact solver target. A large
            // release movement can drag a long/large piece away at the final moment.
            // Use only a small inward micro-nudge to make Android finish the gesture
            // inside the playable area without changing the visible preview cell.
            val outsideInsetFactor = if (largeOrWideBlock) 0.08f else 0.12f
            val nearEdgeInsetFactor = if (largeOrWideBlock) 0.025f else 0.04f
            val outsideInsetPx = maxOf(4f, boardCellPx * outsideInsetFactor)
            val nearEdgeInsetPx = maxOf(2f, boardCellPx * nearEdgeInsetFactor)

            // Final release must end slightly inside the playable board. This is
            // intentionally applied only after the preview has matched for two
            // consecutive frames, so the search/alignment position is never changed.
            releaseNudgeXOverridePx =
                when {
                    visualCurrentReleaseCol >= GRID_SIZE -> -outsideInsetPx
                    visualCurrentReleaseCol < 0 -> outsideInsetPx
                    visualCurrentReleaseCol == GRID_SIZE - 1 -> -nearEdgeInsetPx
                    visualCurrentReleaseCol == 0 -> nearEdgeInsetPx
                    else -> null
                }
            releaseNudgeYOverridePx =
                when {
                    visualCurrentReleaseRow >= GRID_SIZE -> -outsideInsetPx
                    visualCurrentReleaseRow < 0 -> outsideInsetPx
                    visualCurrentReleaseRow == GRID_SIZE - 1 -> -nearEdgeInsetPx
                    visualCurrentReleaseRow == 0 -> nearEdgeInsetPx
                    else -> null
                }

            if (releaseNudgeXOverridePx != null || releaseNudgeYOverridePx != null) {
                Log.d(
                    TAG,
                    "VISUAL_ALIGN_SAFE_RELEASE_INSET " +
                        "release=($visualCurrentReleaseRow,$visualCurrentReleaseCol) " +
                        "nudgeX=${"%.1f".format(releaseNudgeXOverridePx ?: 0f)} " +
                        "nudgeY=${"%.1f".format(releaseNudgeYOverridePx ?: 0f)} " +
                        "largeOrWide=$largeOrWideBlock mode=micro"
                )
            }

            effectiveReleaseHoldMs =
                if (releaseNudgeXOverridePx != null || releaseNudgeYOverridePx != null) {
                    // Complete the micro-nudge quickly. Moving for 180-350 ms can make
                    // the game continuously recalculate preview and reject the drop.
                    minOf(releaseHoldMs, 90L)
                } else {
                    releaseHoldMs
                }
        }

        val started = host.gestureDispatcher.releaseHeldDrag(
            holdMs = effectiveReleaseHoldMs,
            releaseNudgeXOverridePx = releaseNudgeXOverridePx,
            releaseNudgeYOverridePx = releaseNudgeYOverridePx,
            onCompleted = {
                mainHandler.post {
                    autoDragScheduled = false
                    visualAlignmentCaptureRequested = false
                    isProcessing = false
                    Log.d(TAG, "VISUAL_ALIGN_RELEASED awaitingVerification=true")
                    updateStatus("Đã căn đúng preview; đang xác minh bàn...")
                    scheduleAutoLoopScan(
                        reason = "xác minh sau visual release",
                        delayMs = waitAfterDropMs()
                    )
                }
            },
            onCancelled = {
                mainHandler.post {
                    handleVisualGestureCancelled("nhả visual bị hủy")
                }
            }
        )

        if (!started) {
            handleVisualGestureCancelled("không nhả được gesture visual")
        }
    }

    private fun returnHeldPieceAndRetrySource(reason: String) {
        visualAlignmentCaptureRequested = false
        isProcessing = false

        val move = pendingDragMove
        val block = pendingDragBlock

        if (
            move == null ||
            block == null ||
            !host.gestureDispatcher.hasHeldDrag()
        ) {
            autoDragScheduled = false
            exitCleanCaptureMode()

            if (move != null && block != null) {
                retryNextVisualSourceOrSkip(move, block, reason)
            } else {
                clearPendingDragState()
                scheduleAutoLoopScan("visual state lost", 450L)
            }
            return
        }

        val frameWidth = captureFrameWidth.takeIf { it > 0 } ?: currentOverlayBounds().width()
        val frameHeight = captureFrameHeight.takeIf { it > 0 } ?: currentOverlayBounds().height()
        val (returnX, returnY) = VisualDragServoPolicy.safeReturnToTrayPointPx(
            sourceX = visualSourceX,
            sourceY = visualSourceY,
            boardTop = detectedBoardTop,
            boardSize = detectedBoardSize,
            gridSize = GRID_SIZE,
            frameWidth = frameWidth,
            frameHeight = frameHeight
        )

        Log.w(
            TAG,
            "VISUAL_ALIGN_RETURN_TO_TRAY sid=${host.sessionId} reason=$reason " +
                "source=(${"%.1f".format(visualSourceX)},${"%.1f".format(visualSourceY)}) " +
                "safeReturn=(${"%.1f".format(returnX)},${"%.1f".format(returnY)})"
        )

        val moved = host.gestureDispatcher.moveHeldDrag(
            endX = returnX,
            endY = returnY,
            durationMs = AUTO_DRAG_RETURN_TO_TRAY_DURATION_MS,
            holdMs = 180L,
            onHoldingAtTarget = {
                val released = host.gestureDispatcher.releaseHeldDrag(
                    holdMs = 120L,
                    onCompleted = {
                        mainHandler.post {
                            pendingDragVerification = false
                            pendingDragFingerprint = ""
                            autoDragScheduled = false
                            isProcessing = false
                            exitCleanCaptureMode()
                            retryNextVisualSourceOrSkip(move, block, reason)
                        }
                    },
                    onCancelled = {
                        mainHandler.post {
                            handleVisualGestureCancelled(
                                "không nhả được mảnh về khay"
                            )
                        }
                    }
                )

                if (!released) {
                    mainHandler.post {
                        handleVisualGestureCancelled(
                            "không bắt đầu được thao tác trả mảnh"
                        )
                    }
                }
            },
            onCancelled = {
                mainHandler.post {
                    handleVisualGestureCancelled("trả mảnh về khay bị hủy")
                }
            }
        )

        if (!moved) {
            handleVisualGestureCancelled("không thể đưa mảnh về khay")
        }
    }

    private fun retryNextVisualSourceOrSkip(
        move: BestMove,
        block: BlockShape,
        reason: String
    ) {
        Log.d(
            TAG,
            "VISUAL_ALIGN_RETRY_MATRIX reason=$reason " +
                "source=${pendingDragSourceIndex + 1}/${sourceAttemptCount(block)} " +
                "target=${pendingDragAttemptIndex + 1}/${pendingDragCandidates.size}"
        )

        if (
            advanceFullAutoAttempt(
                move = move,
                block = block,
                reason = reason,
                delayMs = AUTO_DRAG_RETRY_DELAY_MS
            )
        ) {
            updateStatus("Đang thử tọa độ/điểm cầm tiếp theo...")
            return
        }

        val action = markAutoSlotFailed(
            slotIndex = move.blockIndex,
            shapeKey = pendingDragShapeKey,
            contextKey = pendingPreviewMemoryKey
        )
        Log.e(
            TAG,
            "VISUAL_ALIGN_ATTEMPT_MATRIX_EXHAUSTED slot=${move.blockIndex} " +
                "shape=$pendingDragShapeKey reason=$reason action=$action"
        )
        clearPendingDragState()
        when (action) {
            AutoRecoveryPolicy.Action.FORCE_RECALIBRATION -> {
                updateStatus("Đã hết cách kéo; đang tự căn lại nhận diện")
                scheduleAutoLoopScan("forced recalibration", 900L)
            }
            AutoRecoveryPolicy.Action.QUARANTINE -> {
                updateStatus("Mảnh lỗi nhiều lần; tạm ưu tiên mảnh khác")
                scheduleAutoLoopScan("hard quarantine", 650L)
            }
            AutoRecoveryPolicy.Action.BACKOFF -> {
                updateStatus("Không cầm được mảnh; đang thử mảnh khác")
                scheduleAutoLoopScan("visual attempts exhausted", 450L)
            }
        }
    }

    private fun handleVisualGestureCancelled(reason: String) {
        if (emergencyStopRequested || serviceDestroying) {
            resetAutomationState()
            exitCleanCaptureMode()
            return
        }

        val move = pendingDragMove
        val block = pendingDragBlock

        Log.e(
            TAG,
            "VISUAL_ALIGN_GESTURE_CANCELLED reason=$reason " +
                "source=${pendingDragSourceIndex + 1}/" +
                "${pendingDragSourceCandidates.size}"
        )

        visualAlignmentCaptureRequested = false
        autoDragScheduled = false
        isProcessing = false
        pendingDragVerification = false
        pendingDragFingerprint = ""
        exitCleanCaptureMode()

        /*
         * Không lặp vô hạn đúng cùng source như V20. Nếu continuation bị hủy,
         * thử ô cầm tiếp theo; hết source thì chuyển sang mảnh khác.
         */
        if (move != null && block != null) {
            updateStatus("Gesture bị hủy; đang thử điểm cầm khác")
            retryNextVisualSourceOrSkip(move, block, reason)
        } else {
            clearPendingDragState()
            updateStatus("Gesture visual bị hủy; đang quét lại")
            scheduleAutoLoopScan("visual gesture cancelled", 600L)
        }
    }

    private fun requestNextCapture(delayMs: Long) {
        scheduler.scheduleCaptureDispatch(
            dispatchDelayMs = delayMs,
            timeoutMs = CAPTURE_TIMEOUT_MS,
            onDispatch = {
                if (emergencyStopRequested || serviceDestroying || !isProcessing) {
                    false
                } else {
                    captureRequested = true
                    host.requestNextFrame(0L)
                    true
                }
            },
            onTimeout = { handleCaptureTimeout() }
        )
    }

    private fun currentPieceSignature(): String {
        return currentBlocks
            .sortedBy { it.slotIndex }
            .joinToString("|") { block ->
                val cells = block.cells
                    .sortedWith(compareBy<Point> { it.y }.thenBy { it.x })
                    .joinToString(",") { "${it.x}:${it.y}" }
                "${block.slotIndex}[$cells]"
            }
    }

    private fun currentScanAmbiguityReason(): String? {
        return when {
            currentBoardAmbiguousCells >= MAX_AMBIGUOUS_BOARD_CELLS ->
                "board có $currentBoardAmbiguousCells ô sát ngưỡng"
            currentPieceAmbiguousSlots > 0 ->
                "có $currentPieceAmbiguousSlots slot mảnh fit chưa chắc chắn"
            else -> null
        }
    }

    private fun currentPostDropAmbiguityReason(
        boardChangedFromBefore: Boolean,
        boardExact: Boolean,
        sourceConsumedThisFrame: Boolean
    ): String? {
        return PostDropPolicy.ambiguityReason(
            boardAmbiguousCells = currentBoardAmbiguousCells,
            maxBoardAmbiguousCells = POST_DROP_MAX_AMBIGUOUS_BOARD_CELLS,
            ambiguousSlotIndices = currentPieceAmbiguousSlotIndices,
            sourceSlot = pendingDragSourceSlotIndex,
            beforePieceCount = pendingDragPieceCountBefore,
            currentSlots = currentBlocks.map { it.slotIndex }.toSet(),
            boardChangedFromBefore = boardChangedFromBefore,
            boardExact = boardExact,
            sourceConsumedThisFrame = sourceConsumedThisFrame
        )
    }

    private fun logPostDropMismatchAndInvalidateIfNeeded(
        reason: String,
        boardChangedFromBefore: Boolean,
        boardExact: Boolean,
        invalidateExactMemory: Boolean
    ) {
        val move = pendingDragMove
        val diffSummary = pendingDragExpectedBoard?.let { boardMismatchSummary(it) } ?: "expected_missing"
        Log.e(
            TAG,
            "POST_DROP_MISMATCH_DETAIL sid=${host.sessionId} reason=$reason " +
                "shape=$pendingDragShapeKey slot=$pendingDragSourceSlotIndex " +
                "move=(${move?.row},${move?.col}) " +
                "release=($visualCurrentReleaseRow,$visualCurrentReleaseCol) " +
                "px=(${"%.1f".format(visualCurrentTargetX)},${"%.1f".format(visualCurrentTargetY)}) " +
                "exact=$pendingExactMemoryApplied fastLock=$pendingExactMemoryFastLock " +
                "blind=$pendingExactMemoryBlindDrop " +
                "boardChanged=$boardChangedFromBefore boardExact=$boardExact " +
                "frames=$pendingPostDropFrameCount stable=$pendingPostDropStableCount " +
                "diff=$diffSummary"
        )
        if (invalidateExactMemory && move != null) {
            exactCellMemoryRepository.invalidate(
                boardSizePx = detectedBoardSize,
                shapeKey = pendingDragShapeKey,
                slotIndex = pendingDragSourceSlotIndex,
                row = move.row,
                col = move.col,
                includeShared = true
            )
            Log.w(
                TAG,
                "EXACT_CELL_MEMORY_INVALIDATED sid=${host.sessionId} " +
                    "reason=$reason shape=$pendingDragShapeKey slot=$pendingDragSourceSlotIndex " +
                    "move=(${move.row},${move.col}) blind=$pendingExactMemoryBlindDrop"
            )
        }
    }

    private fun pendingSourceWasConsumed(): Boolean {
        return SourceConsumptionPolicy.wasConsumed(
            sourceSlot = pendingDragSourceSlotIndex,
            beforeCount = pendingDragPieceCountBefore,
            beforeSignature = pendingDragPieceSignatureBefore,
            currentSlots = currentBlocks.map { it.slotIndex }.toSet(),
            currentSignature = currentPieceSignature(),
            strongUnfittedSlots = currentPieceStrongUnfittedSlots
        )
    }

    /** Returns a reason when another frame is needed, otherwise null. */
    private fun scanValidationReason(
        currentBoardHash: String,
        currentBlockCount: Int,
        fingerprint: String
    ): String? {
        val reason = ScanValidationPolicy.reason(
            ambiguityReason = currentScanAmbiguityReason(),
            lastStableBlockCount = lastStableBlockCount,
            currentBlockCount = currentBlockCount,
            lastStableBoardHash = lastStableBoardHash,
            currentBoardHash = currentBoardHash
        ) ?: return null

        val baseRequiredFrames = ScanFrameConsensusPolicy.requiredIdenticalFrames(
            previousPieceCount = lastStableBlockCount,
            currentPieceCount = currentBlockCount
        )
        val requiredFrames =
            if (
                host.usesEmbeddedContainer &&
                baseRequiredFrames == ScanFrameConsensusPolicy.NEW_BATCH_CONFIRMATIONS
            ) {
                VD_NEW_BATCH_CONFIRMATIONS
            } else {
                baseRequiredFrames
            }
        val baseRequiredStableMs = ScanFrameConsensusPolicy.requiredStableDurationMs(
            previousPieceCount = lastStableBlockCount,
            currentPieceCount = currentBlockCount
        )
        val requiredStableMs =
            if (host.usesEmbeddedContainer) {
                if (baseRequiredFrames == ScanFrameConsensusPolicy.NEW_BATCH_CONFIRMATIONS) {
                    VD_NEW_BATCH_MIN_STABLE_MS
                } else {
                    VD_SCAN_DEFAULT_MIN_STABLE_MS
                }
            } else {
                baseRequiredStableMs
            }
        val consensus = ScanFrameConsensusPolicy.observe(
            state = ScanFrameConsensusPolicy.State(
                fingerprint = previousAttemptFingerprint,
                identicalFrames = previousAttemptFingerprintCount,
                firstSeenElapsedMs = previousAttemptFingerprintFirstSeenElapsedMs
            ),
            fingerprint = fingerprint,
            requiredFrames = requiredFrames,
            nowElapsedMs = SystemClock.elapsedRealtime(),
            minStableDurationMs = requiredStableMs
        )
        previousAttemptFingerprint = consensus.state.fingerprint
        previousAttemptFingerprintCount = consensus.state.identicalFrames
        previousAttemptFingerprintFirstSeenElapsedMs = consensus.state.firstSeenElapsedMs

        if (!consensus.accepted) {
            return "$reason (${previousAttemptFingerprintCount}/$requiredFrames frame, " +
                "${consensus.stableDurationMs}/$requiredStableMs ms ổn định)"
        }

        // Nếu nhiều frame liên tiếp đều trả 0 mảnh dù trước đó còn mảnh,
        // bỏ board lock đúng một lần rồi căn lại bàn. Với bộ 3 mới, bốn frame
        // và ít nhất 850 ms ổn định được yêu cầu để animation điểm/xóa khối
        // không lọt vào solver trên thiết bị chậm.
        if (
            currentBlockCount == 0 &&
            lastStableBlockCount > 0 &&
            boardLocked &&
            !savedBoardCalibrationActive &&
            !boardRedetectAttempted
        ) {
            boardLocked = false
            boardGeometryConsensusState = BoardGeometryConsensusPolicy.State()
            boardRedetectAttempted = true
            previousAttemptFingerprint = ""
            previousAttemptFingerprintCount = 0
            previousAttemptFingerprintFirstSeenElapsedMs = 0L
            Log.w(TAG, "BOARD_REDETECT_AFTER_ZERO previous=$lastStableBlockCount current=0")
            return "nhiều frame liên tiếp không thấy mảnh; căn lại bàn"
        }
        if (
            currentBlockCount == 0 &&
            lastStableBlockCount > 0 &&
            boardLocked &&
            savedBoardCalibrationActive
        ) {
            Log.w(
                TAG,
                "BOARD_REDETECT_SKIPPED_SAVED_CALIBRATION " +
                    "previous=$lastStableBlockCount current=0"
            )
        }

        previousAttemptFingerprint = ""
        previousAttemptFingerprintCount = 0
        previousAttemptFingerprintFirstSeenElapsedMs = 0L
        return null
    }

    private fun scheduleRescan(reason: String, delayMs: Long = rescanDelayMs()): Boolean {
        if (scanRetryCount >= MAX_SCAN_RETRIES) {
            Log.w(TAG, "SCAN_VALIDATION retries_exhausted=$scanRetryCount reason=$reason")
            return false
        }
        scanRetryCount++

        // Giữ nguyên boardRect trong toàn bộ các frame xác nhận của cùng một lần
        // bấm Start. Bàn 9x9 không di chuyển giữa hai frame, nên chạy auto detector
        // lại chỉ làm tăng nguy cơ khóa vào đường chữ/khung thưởng khác. Khi người
        // dùng bấm Start lần tiếp theo vẫn tái sử dụng boardRect tốt gần nhất.
        // Nếu hai frame liên tiếp trả 0 mảnh dù trước đó còn mảnh, logic validation
        // sẽ mở khóa đúng một lần để detector căn lại từ đầu.
        Log.d(
            TAG,
            "SCAN_REUSE_BOARD_LOCK locked=$boardLocked " +
                "left=${"%.1f".format(detectedBoardLeft)} " +
                "top=${"%.1f".format(detectedBoardTop)} " +
                "size=${"%.1f".format(detectedBoardSize)}"
        )
        Log.d(TAG, "SCAN_VALIDATION retry=$scanRetryCount/$MAX_SCAN_RETRIES reason=$reason")
        updateStatus("Đang kiểm tra lại nhận diện...")
        requestNextCapture(delayMs)
        return true
    }

    private fun markStableScan(currentBoardHash: String) {
        lastStableBoardHash = currentBoardHash
        lastStableBlockCount = currentBlocks.size
        lastStablePieceSignature = currentPieceSignature()
        previousAttemptFingerprint = ""
        previousAttemptFingerprintCount = 0
        previousAttemptFingerprintFirstSeenElapsedMs = 0L
        Log.d(
            TAG,
            "SCAN_STABLE blocks=$lastStableBlockCount boardHash=${currentBoardHash.hashCode()} " +
                "pieces=$lastStablePieceSignature"
        )
    }

    private fun enterCleanCaptureMode() {
        cleanCaptureActive = true
        Log.d(TAG, "CLEAN_CAPTURE_ENTER settle=${cleanCaptureDelayMs()}ms")
        Handler(Looper.getMainLooper()).post {
            // Không chỉ ẩn View mà còn chặn onDraw bằng cleanCaptureActive. Trên một
            // số máy Android 15/16, SurfaceFlinger có thể giữ lại buffer overlay cũ
            // trong vài frame; nếu lưới cũ lọt vào MediaProjection, detector sẽ tự
            // khóa vào chính lưới gợi ý thay vì bàn thật.
            overlayView?.visibility = View.INVISIBLE
            if (!host.usesEmbeddedContainer) {
                floatingView?.visibility = View.INVISIBLE
            }

            // emergencyView có FLAG_SECURE nên không lọt vào MediaProjection,
            // nhưng vẫn luôn hiện để STOP/EXIT bấm được giữa lúc đang quét.
            emergencyView?.visibility =
                if (autoPlayRunning && !emergencyStopRequested)
                    View.VISIBLE
                else
                    View.GONE
            overlayView?.postInvalidate()
        }
    }

    private fun exitCleanCaptureMode() {
        cleanCaptureActive = false
        Log.d(TAG, "CLEAN_CAPTURE_EXIT")
        Handler(Looper.getMainLooper()).post {
            val autoActive = autoPlayRunning && !emergencyStopRequested
            // Auto: chỉ hiện cụm Pause/Exit nhỏ. Khi Pause hoặc Auto dừng,
            // bảng điều khiển chính mới hiện trở lại.
            floatingView?.visibility =
                if (autoActive) View.GONE else View.VISIBLE
            emergencyView?.visibility =
                if (autoActive) View.VISIBLE else View.GONE
            overlayView?.visibility = View.VISIBLE
            overlayView?.postInvalidate()
        }
    }
    private fun showOverlay() {
        overlayView = XepGachOverlayView(context, host) {
            XepGachOverlayView.State(
                cleanCaptureActive = cleanCaptureActive,
                hasHintToShow = hasHintToShow,
                boardCalibrationMode = boardCalibrationMode,
                showDebugBoardState = SHOW_DEBUG_BOARD_STATE,
                captureFrameWidth = captureFrameWidth,
                captureFrameHeight = captureFrameHeight,
                detectedBoardLeft = detectedBoardLeft,
                detectedBoardTop = detectedBoardTop,
                detectedBoardSize = detectedBoardSize,
                gridSize = GRID_SIZE,
                boardState = boardState,
                suggestedMoves = suggestedMoves,
                currentBlocks = currentBlocks
            )
        }
    }

    fun wantsFrame(): Boolean = isProcessing && captureRequested && !serviceDestroying

    fun onFrameCaptured(
        buffer: ByteBuffer,
        frameWidth: Int,
        frameHeight: Int,
        ps: Int,
        rs: Int,
        releaseFrame: () -> Unit
    ) {
        if (!isProcessing || !captureRequested) {
            releaseFrame()
            return
        }

        if (captureFrameWidth != frameWidth || captureFrameHeight != frameHeight) {
            initializeFrameGeometry(
                frameWidth = frameWidth,
                frameHeight = frameHeight,
                densityDpi = context.resources.displayMetrics.densityDpi
            )
        }

        captureRequested = false
        scheduler.cancelCaptureTimeout()

        if (visualAlignmentCaptureRequested) {
            val visualFrame = try {
                captureVisualBoardFrame(
                    buffer = buffer,
                    width = frameWidth,
                    height = frameHeight,
                    ps = ps,
                    rs = rs
                )
            } catch (error: Exception) {
                Log.e(TAG, "VISUAL_ALIGN_FRAME_ERROR", error)
                null
            } finally {
                releaseFrame()
            }

            visualAlignmentCaptureRequested = false
            isProcessing = false

            mainHandler.post {
                if (visualFrame == null) {
                    returnHeldPieceAndRetrySource("không đọc được frame preview")
                } else {
                    handleVisualAlignmentFrame(visualFrame)
                }
            }
            return
        }

        var scanSucceeded = false
        var boardDetectionFailed = false
        var rewardPopupDetected = false
        var tipGiveUpTapTarget: PointF? = null
        var winnerPopupTapTarget: PointF? = null
        val scanStart = SystemClock.elapsedRealtime()
        var boardScanMs = 0L
        var blockScanMs = 0L

        try {
            tipGiveUpTapTarget =
                detectTipGiveUpPopup(
                    buffer = buffer,
                    width = frameWidth,
                    height = frameHeight,
                    ps = ps,
                    rs = rs
                )

            winnerPopupTapTarget =
                if (tipGiveUpTapTarget != null) {
                    winnerPopupHighConfidence = false
                    winnerPopupIsLoseScreen = false
                    null
                } else {
                    detectWinnerChallengeAgainPopup(
                        buffer = buffer,
                        width = frameWidth,
                        height = frameHeight,
                        ps = ps,
                        rs = rs
                    )
                }

            rewardPopupDetected =
                if (tipGiveUpTapTarget != null || winnerPopupTapTarget != null) {
                    true
                } else {
                    isScoreRewardPopupVisible(
                        buffer = buffer,
                        width = frameWidth,
                        height = frameHeight,
                        ps = ps,
                        rs = rs
                    )
                }

            val tipPopupDetected = tipGiveUpTapTarget != null
            val winnerPopupDetected = winnerPopupTapTarget != null

            if (!boardLocked) {
                boardDetectionFailed = !autoDetectBoard(
                    buffer,
                    frameWidth,
                    frameHeight,
                    ps,
                    rs
                )
            }

            if (!boardDetectionFailed) {
                val boardScanStart = SystemClock.elapsedRealtime()
                scanBoardState(buffer, frameWidth, frameHeight, ps, rs)
                lastBoardCellColors = captureBoardCellColors(buffer, frameWidth, frameHeight, ps, rs)
                boardScanMs = SystemClock.elapsedRealtime() - boardScanStart

                val blockScanStart = SystemClock.elapsedRealtime()
                scanBlocksState(buffer, frameWidth, frameHeight, ps, rs)
                blockScanMs = SystemClock.elapsedRealtime() - blockScanStart

                scanSucceeded = true

                if (
                    winnerPopupDetected &&
                    currentBlocks.isNotEmpty() &&
                    !winnerPopupHighConfidence
                ) {
                    winnerPopupTapTarget = null
                    rewardPopupDetected = false
                } else if (
                    rewardPopupDetected &&
                    currentBlocks.isNotEmpty() &&
                    !winnerPopupDetected &&
                    !tipPopupDetected
                ) {
                    rewardPopupDetected = false
                    rewardPopupMinX = -1
                    rewardPopupMinY = -1
                    rewardPopupMaxX = -1
                    rewardPopupMaxY = -1
                    rewardPopupCenterX = Float.NaN
                    rewardPopupCenterY = Float.NaN
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Lỗi quét frame", e)
        } finally {
            releaseFrame()
        }

        if (rewardPopupDetected) {
            if (pendingDragVerification && scanSucceeded) {
                val popupBoardHash = boardHash()
                val popupBoardChanged =
                    pendingDragBoardHashBefore.isNotEmpty() &&
                        popupBoardHash != pendingDragBoardHashBefore
                val popupBoardExact =
                    pendingDragExpectedBoardHash.isNotEmpty() &&
                        popupBoardHash == pendingDragExpectedBoardHash
                if (popupBoardChanged && !popupBoardExact) {
                    logPostDropMismatchAndInvalidateIfNeeded(
                        reason = when {
                            tipGiveUpTapTarget != null -> "popup_interrupted_tip"
                            winnerPopupTapTarget != null -> "popup_interrupted_endgame"
                            else -> "popup_interrupted_reward"
                        },
                        boardChangedFromBefore = true,
                        boardExact = false,
                        invalidateExactMemory = false
                    )
                }
            }
            val tipTap = tipGiveUpTapTarget
            val winnerTap = winnerPopupTapTarget
            if (tipTap != null) {
                handleTipGiveUpPopup(tapX = tipTap.x, tapY = tipTap.y)
            } else if (winnerTap != null) {
                handleWinnerChallengePopup(tapX = winnerTap.x, tapY = winnerTap.y)
            } else {
                handleScoreRewardPopup(frameWidth = frameWidth, frameHeight = frameHeight)
            }
            return
        }

            resetRewardPopupGuardAfterNormalFrame()

            if (boardDetectionFailed) {
                if (scheduleRescan("không khóa được đúng khung bàn 9x9")) {
                    return
                }

                suggestedMoves.clear()
                hasHintToShow = false
                isProcessing = false
                exitCleanCaptureMode()
                updateStatus("Không nhận diện được khung 9x9; Auto đang thử lại")
                scheduleAutoLoopScan("không nhận diện board", 900L)
                return
            }

            if (!scanSucceeded) {
                suggestedMoves.clear()
                hasHintToShow = false
                isProcessing = false
                exitCleanCaptureMode()
                updateStatus("Lỗi khi quét màn hình; Auto đang thử lại")
                scheduleAutoLoopScan("scan failed", 900L)
                return
            }

            val currentBoardHash = boardHash()
            val currentSignature = currentPieceSignature()
            val fingerprint = "$currentBoardHash#$currentSignature"

            if (pendingDragVerification) {
                val currentBoardOccupied = countOccupiedBoardCells(boardState)
                val expectedBoardOccupied =
                    pendingDragExpectedBoard?.let { countOccupiedBoardCells(it) } ?: 0
                if (
                    PostDropPolicy.isBlankOrOccludedPostDropFrame(
                        currentBoardOccupiedCells = currentBoardOccupied,
                        expectedBoardOccupiedCells = expectedBoardOccupied,
                        beforeBoardOccupiedCells = pendingDragBoardOccupiedBefore,
                        currentBlockCount = currentBlocks.size,
                        beforePieceCount = pendingDragPieceCountBefore,
                        totalSlotEvidence = currentPieceTotalSlotEvidence
                    )
                ) {
                    pendingPostDropBlankFrameCount++
                    pendingPostDropLastBoardHash = ""
                    pendingPostDropStableCount = 0
                    pendingPostDropSourceConsumedStableCount = 0
                    Log.w(
                        TAG,
                        "POST_DROP_WAIT_BLANK_FRAME frame=$pendingPostDropBlankFrameCount/" +
                            "$POST_DROP_MAX_BLANK_FRAMES sid=${host.sessionId} " +
                            "slot=$pendingDragSourceSlotIndex shape=$pendingDragShapeKey " +
                            "beforeOcc=$pendingDragBoardOccupiedBefore expectedOcc=$expectedBoardOccupied"
                    )
                    if (pendingPostDropBlankFrameCount < POST_DROP_MAX_BLANK_FRAMES) {
                        updateStatus("Màn hình game đang tạm ẩn/đen; chờ khôi phục...")
                        requestNextCapture(postDropVerifyIntervalMs())
                    } else {
                        Log.w(
                            TAG,
                            "POST_DROP_BLANK_FRAME_TIMEOUT sid=${host.sessionId} " +
                                "slot=$pendingDragSourceSlotIndex shape=$pendingDragShapeKey " +
                                "frames=$pendingPostDropBlankFrameCount (preserving learned memory)"
                        )
                        pendingDragVerification = false
                        autoDragScheduled = false
                        isProcessing = false
                        clearPendingDragState()
                        exitCleanCaptureMode()
                        overlayView?.postInvalidate()
                        updateStatus("Màn hình game vẫn trống; chờ quét lại")
                        scheduleAutoLoopScan("post-drop blank frame", 1000L)
                    }
                    return
                }
                pendingPostDropBlankFrameCount = 0

                val boardChangedFromBefore =
                    pendingDragBoardHashBefore.isNotEmpty() &&
                        currentBoardHash != pendingDragBoardHashBefore
                val boardExact =
                    pendingDragExpectedBoardHash.isNotEmpty() &&
                        currentBoardHash == pendingDragExpectedBoardHash
                val sourceConsumedThisFrame = pendingSourceWasConsumed()
                val ambiguityReason = currentPostDropAmbiguityReason(
                    boardChangedFromBefore = boardChangedFromBefore,
                    boardExact = boardExact,
                    sourceConsumedThisFrame = sourceConsumedThisFrame
                )
                if (ambiguityReason != null) {
                    pendingPostDropAmbiguousFrameCount++
                    pendingPostDropSourceConsumedStableCount = 0
                    Log.w(
                        TAG,
                        "POST_DROP_SCAN_AMBIGUOUS frame=$pendingPostDropAmbiguousFrameCount/" +
                            "$POST_DROP_MAX_AMBIGUOUS_FRAMES reason=$ambiguityReason " +
                            "ambiguousSlots=$currentPieceAmbiguousSlotIndices " +
                            "strongUnfitted=$currentPieceStrongUnfittedSlots " +
                            "boardExact=$boardExact"
                    )
                    if (pendingPostDropAmbiguousFrameCount < POST_DROP_MAX_AMBIGUOUS_FRAMES) {
                        updateStatus("Frame xác minh chưa rõ; đang quét lại...")
                        requestNextCapture(postDropVerifyIntervalMs())
                    } else {
                        val failedSlot = pendingDragSourceSlotIndex
                        val failedShape = pendingDragShapeKey
                        val failedContext = pendingPreviewMemoryKey
                        logPostDropMismatchAndInvalidateIfNeeded(
                            reason = "ambiguous_timeout",
                            boardChangedFromBefore = boardChangedFromBefore,
                            boardExact = boardExact,
                            invalidateExactMemory = boardChangedFromBefore && !boardExact
                        )
                        recordPreviewFailure(
                            failedContext.ifEmpty { failedShape },
                            misplaced = false,
                            affectCalibration = false
                        )
                        markPostDropRecoveryFailure(
                            slotIndex = failedSlot,
                            shapeKey = failedShape,
                            contextKey = failedContext,
                            kind = AutoRecoveryPolicy.FailureKind.AMBIGUOUS_SCAN
                        )
                        pendingDragVerification = false
                        autoDragScheduled = false
                        isProcessing = false
                        clearPendingDragState()
                        exitCleanCaptureMode()
                        overlayView?.postInvalidate()
                        updateStatus("Xác minh chưa rõ; đã backoff và quét lại")
                        scheduleAutoLoopScan("post-drop ambiguous scanner", 800L)
                    }
                    return
                }
                pendingPostDropAmbiguousFrameCount = 0
                pendingPostDropFrameCount++

                val unchangedFromBefore = fingerprint == pendingDragFingerprint
                if (boardChangedFromBefore) {
                    if (currentBoardHash == pendingPostDropLastBoardHash) {
                        pendingPostDropStableCount++
                    } else {
                        pendingPostDropLastBoardHash = currentBoardHash
                        pendingPostDropStableCount = 1
                    }
                } else {
                    // The tray may disappear one frame before the board starts
                    // animating. Never count the old board as a stable final state.
                    pendingPostDropLastBoardHash = ""
                    pendingPostDropStableCount = 0
                }

                val clearAnimInProgress =
                    !boardExact && (
                        (
                            pendingDragClearsLines &&
                                VisualDragServoPolicy.isClearAnimationInProgress(
                                    currentBoard = boardState,
                                    preClearBoard = pendingDragPreClearBoard,
                                    expectedBoard = pendingDragExpectedBoard,
                                    gridSize = GRID_SIZE
                                )
                        ) || (
                            !pendingDragClearsLines &&
                                VisualDragServoPolicy.isTransientOverlayOnExactBoard(
                                    currentBoard = boardState,
                                    expectedBoard = pendingDragExpectedBoard,
                                    gridSize = GRID_SIZE
                                )
                        )
                    )
                if (clearAnimInProgress) {
                    // Piece landed on exact target cells; cleared cells or floating score overlay
                    // are still fading out. Never count transient overlay frames as misplaced.
                    pendingPostDropLastBoardHash = ""
                    pendingPostDropStableCount = 0
                }
                pendingPostDropSourceConsumedStableCount =
                    if (sourceConsumedThisFrame) {
                        pendingPostDropSourceConsumedStableCount + 1
                    } else {
                        0
                    }
                val sourceConsumed =
                    pendingPostDropSourceConsumedStableCount >=
                        POST_DROP_SOURCE_STABLE_FRAMES
                val postDropMaxFrames = VisualDragServoPolicy.postDropMaxFrames(
                    baseMaxFrames = PostDropBudgetPolicy.maxFrames(
                        unchangedFromBefore = unchangedFromBefore,
                        sourceConsumedThisFrame = sourceConsumedThisFrame,
                        stableFrames = pendingPostDropStableCount
                    ),
                    clearOrOverlayInProgress = clearAnimInProgress
                )
                val decision = PostDropPolicy.decide(
                    unchangedFromBefore = unchangedFromBefore,
                    boardChangedFromBefore = boardChangedFromBefore,
                    boardExact = boardExact,
                    sourceConsumed = sourceConsumed,
                    stableFrames = pendingPostDropStableCount,
                    frameCount = pendingPostDropFrameCount,
                    requiredStableFrames = POST_DROP_STABLE_FRAMES,
                    maxFrames = postDropMaxFrames
                )

                when (decision) {
                    PostDropPolicy.Decision.WAIT_FOR_ACCEPT -> {
                        Log.w(
                            TAG,
                            "POST_DROP_WAIT_ACCEPT frame=$pendingPostDropFrameCount/" +
                                "$postDropMaxFrames shape=$pendingDragShapeKey"
                        )
                        updateStatus("Đang chờ game nhận mảnh...")
                        requestNextCapture(postDropVerifyIntervalMs())
                        return
                    }

                    PostDropPolicy.Decision.RELEASE_NOT_ACCEPTED -> {
                        val retryMove = pendingDragMove
                        val retryBlock = pendingDragBlock
                        val rejectedX = visualCurrentTargetX
                        val rejectedY = visualCurrentTargetY
                        val cellPx = detectedBoardSize / GRID_SIZE.toFloat()
                        if (
                            rejectedX.isFinite() &&
                            rejectedY.isFinite() &&
                            cellPx > 0f &&
                            !VisualDragServoPolicy.isNearRejectedPoint(
                                rejectedX,
                                rejectedY,
                                pendingRejectedReleasePoints,
                                cellPx
                            )
                        ) {
                            pendingRejectedReleasePoints.add(
                                VisualDragServoPolicy.RejectedReleasePoint(rejectedX, rejectedY)
                            )
                        }
                        pendingDragVerification = false
                        autoDragScheduled = false
                        isProcessing = false
                        exitCleanCaptureMode()
                        overlayView?.postInvalidate()
                        if (
                            retryMove != null &&
                            retryBlock != null &&
                            (pendingExactMemoryApplied || pendingExactMemoryBlindDrop)
                        ) {
                            exactCellMemoryRepository.invalidate(
                                boardSizePx = detectedBoardSize,
                                shapeKey = pendingDragShapeKey,
                                slotIndex = retryBlock.slotIndex,
                                row = retryMove.row,
                                col = retryMove.col,
                                includeShared = !pendingExactMemorySlotSpecific || pendingExactMemoryBlindDrop
                            )
                            Log.w(
                                TAG,
                                "EXACT_CELL_MEMORY_INVALIDATED sid=${host.sessionId} " +
                                    "reason=release_not_accepted shape=$pendingDragShapeKey " +
                                    "slot=${retryBlock.slotIndex} move=(${retryMove.row},${retryMove.col}) " +
                                    "blind=$pendingExactMemoryBlindDrop"
                            )
                        }
                        recordPreviewFailure(
                            pendingPreviewMemoryKey.ifEmpty { pendingDragShapeKey },
                            misplaced = false,
                            affectCalibration = false
                        )
                        Log.w(
                            TAG,
                            "VISUAL_ALIGN_RELEASE_NOT_ACCEPTED sid=${host.sessionId} " +
                                "shape=$pendingDragShapeKey frames=$pendingPostDropFrameCount " +
                                "rejectedPx=(${"%.1f".format(rejectedX)},${"%.1f".format(rejectedY)}) " +
                                "rejectedCount=${pendingRejectedReleasePoints.size}"
                        )

                        if (retryMove != null && retryBlock != null) {
                            retryNextVisualSourceOrSkip(
                                move = retryMove,
                                block = retryBlock,
                                reason = "preview đúng nhưng game không nhận khi nhả"
                            )
                        } else {
                            clearPendingDragState()
                            scheduleAutoLoopScan("release not accepted", 650L)
                        }
                        return
                    }

                    PostDropPolicy.Decision.WAIT_FOR_STABLE_BOARD -> {
                        Log.d(
                            TAG,
                            "POST_DROP_WAIT_STABLE frame=$pendingPostDropFrameCount/" +
                                "$postDropMaxFrames stable=$pendingPostDropStableCount/" +
                                "$POST_DROP_STABLE_FRAMES boardExact=$boardExact " +
                                "clearAnim=$clearAnimInProgress " +
                                "sourceConsumed=$sourceConsumed rawSource=$sourceConsumedThisFrame " +
                                "sourceStable=$pendingPostDropSourceConsumedStableCount/" +
                                "$POST_DROP_SOURCE_STABLE_FRAMES"
                        )
                        updateStatus("Đang chờ animation kết thúc...")
                        val nextVerifyIntervalMs =
                            if (
                                host.usesEmbeddedContainer &&
                                !pendingDragClearsLines &&
                                boardExact &&
                                sourceConsumedThisFrame &&
                                !clearAnimInProgress
                            ) {
                                VD_POST_DROP_FAST_CONFIRM_INTERVAL_MS
                            } else {
                                postDropVerifyIntervalMs()
                            }
                        requestNextCapture(nextVerifyIntervalMs)
                        return
                    }

                    PostDropPolicy.Decision.WAIT_FOR_SOURCE_CONSUMPTION -> {
                        Log.w(
                            TAG,
                            "POST_DROP_WAIT_SOURCE frame=$pendingPostDropFrameCount/" +
                                "$postDropMaxFrames slot=$pendingDragSourceSlotIndex " +
                                "shape=$pendingDragShapeKey raw=$sourceConsumedThisFrame " +
                                "stable=$pendingPostDropSourceConsumedStableCount/" +
                                "$POST_DROP_SOURCE_STABLE_FRAMES"
                        )
                        updateStatus("Bàn đúng; đang xác nhận mảnh đã rời khay...")
                        requestNextCapture(postDropVerifyIntervalMs())
                        return
                    }

                    PostDropPolicy.Decision.RESCAN_SOURCE_UNCONFIRMED -> {
                        val failedSlot = pendingDragSourceSlotIndex
                        val failedShape = pendingDragShapeKey
                        val failedContext = pendingPreviewMemoryKey
                        Log.w(
                            TAG,
                            "POST_DROP_SOURCE_UNCONFIRMED sid=${host.sessionId} slot=$failedSlot " +
                                "shape=$failedShape frames=$pendingPostDropFrameCount " +
                                "boardExact=$boardExact"
                        )
                        if (!boardExact) {
                            logPostDropMismatchAndInvalidateIfNeeded(
                                reason = "source_unconfirmed",
                                boardChangedFromBefore = boardChangedFromBefore,
                                boardExact = false,
                                invalidateExactMemory = boardChangedFromBefore
                            )
                        }
                        recordPreviewFailure(
                            failedContext.ifEmpty { failedShape },
                            misplaced = false,
                            affectCalibration = false
                        )
                        markPostDropRecoveryFailure(
                            slotIndex = failedSlot,
                            shapeKey = failedShape,
                            contextKey = failedContext,
                            kind = AutoRecoveryPolicy.FailureKind.SOURCE_UNCONFIRMED
                        )
                        pendingDragVerification = false
                        autoDragScheduled = false
                        isProcessing = false
                        clearPendingDragState()
                        exitCleanCaptureMode()
                        overlayView?.postInvalidate()
                        updateStatus("Chưa xác nhận khay; đã backoff và quét lại")
                        scheduleAutoLoopScan("source slot unconfirmed", 800L)
                        return
                    }

                    PostDropPolicy.Decision.RESCAN_UNSTABLE -> {
                        val failedSlot = pendingDragSourceSlotIndex
                        val failedShape = pendingDragShapeKey
                        val failedContext = pendingPreviewMemoryKey
                        Log.w(
                            TAG,
                            "POST_DROP_UNSTABLE_GIVE_UP sid=${host.sessionId} shape=$failedShape " +
                                "frames=$pendingPostDropFrameCount boardExact=$boardExact " +
                                "lastHash=${currentBoardHash.hashCode()}"
                        )
                        if (!boardExact) {
                            logPostDropMismatchAndInvalidateIfNeeded(
                                reason = "unstable_give_up",
                                boardChangedFromBefore = boardChangedFromBefore,
                                boardExact = false,
                                invalidateExactMemory = boardChangedFromBefore
                            )
                        }
                        recordPreviewFailure(
                            failedContext.ifEmpty { failedShape },
                            misplaced = false,
                            affectCalibration = false
                        )
                        markPostDropRecoveryFailure(
                            slotIndex = failedSlot,
                            shapeKey = failedShape,
                            contextKey = failedContext,
                            kind = AutoRecoveryPolicy.FailureKind.UNSTABLE_BOARD
                        )
                        pendingDragVerification = false
                        autoDragScheduled = false
                        isProcessing = false
                        clearPendingDragState()
                        exitCleanCaptureMode()
                        overlayView?.postInvalidate()
                        updateStatus("Bàn chưa ổn định; đã backoff và quét lại")
                        scheduleAutoLoopScan("post-drop board unstable", 800L)
                        return
                    }

                    PostDropPolicy.Decision.ACCEPT_MISMATCH -> {
                        val expectedBoard = pendingDragExpectedBoard
                        if (expectedBoard == null) {
                            Log.e(TAG, "POST_DROP_EXPECTED_BOARD_MISSING")
                            pendingDragVerification = false
                            autoDragScheduled = false
                            isProcessing = false
                            clearPendingDragState()
                            exitCleanCaptureMode()
                            scheduleAutoLoopScan("expected board missing", 800L)
                            return
                        }

                        pendingDragVerification = false
                        autoDragScheduled = false
                        isProcessing = false
                        suggestedMoves.clear()
                        hasHintToShow = false

                        val failedSlot = pendingDragSourceSlotIndex
                        val failedShape = pendingDragShapeKey
                        val failedContext = pendingPreviewMemoryKey
                        val failedMove = pendingDragMove
                        val mismatchDiff = boardMismatchSummary(expectedBoard)

                        Log.e(
                            TAG,
                            "FULL_AUTO_MISPLACED_RECOVER sid=${host.sessionId} " +
                                "shape=$failedShape slot=$failedSlot " +
                                "move=(${failedMove?.row},${failedMove?.col}) " +
                                "release=($visualCurrentReleaseRow,$visualCurrentReleaseCol) " +
                                "px=(${"%.1f".format(visualCurrentTargetX)},${"%.1f".format(visualCurrentTargetY)}) " +
                                "exact=$pendingExactMemoryApplied fastLock=$pendingExactMemoryFastLock " +
                                "blind=$pendingExactMemoryBlindDrop " +
                                "stableFrames=$pendingPostDropStableCount " +
                                "expectedHash=${pendingDragExpectedBoardHash.hashCode()} " +
                                "actualHash=${currentBoardHash.hashCode()} " +
                                "diff=$mismatchDiff"
                        )

                        logPostDropMismatchAndInvalidateIfNeeded(
                            reason = "misplaced",
                            boardChangedFromBefore = boardChangedFromBefore,
                            boardExact = false,
                            invalidateExactMemory = true
                        )
                        resetShapeCalibrationAfterMismatch(
                            shapeKey = failedShape,
                            previewMemoryKey = failedContext,
                            reason = "stable board sau thả khác vị trí dự kiến: $mismatchDiff"
                        )
                        markPostDropRecoveryFailure(
                            slotIndex = failedSlot,
                            shapeKey = failedShape,
                            contextKey = failedContext,
                            kind = AutoRecoveryPolicy.FailureKind.MISPLACED
                        )
                        clearPendingDragState()
                        exitCleanCaptureMode()
                        overlayView?.postInvalidate()
                        updateStatus("Mảnh lệch; đang tự tính lại từ bàn thực tế")
                        scheduleAutoLoopScan("phục hồi sau misplaced", 650L)
                        return
                    }

                    PostDropPolicy.Decision.ACCEPT_EXACT -> {
                        pendingDragVerification = false
                        Log.d(
                            TAG,
                            "AUTO_DRAG_ACCEPTED exactPlacement=true sourceConsumed=$sourceConsumed " +
                                "sourceStable=$pendingPostDropSourceConsumedStableCount " +
                                "stableFrames=$pendingPostDropStableCount " +
                                "verifyFrames=$pendingPostDropFrameCount"
                        )
                        if (pendingPreviewLearnValid) {
                            val memoryKey =
                                pendingPreviewMemoryKey.ifEmpty { pendingDragShapeKey }
                            val originalSourceIndex = currentOriginalSourceIndex()
                            savePreviewMemory(
                                memoryKey,
                                pendingPreviewLearnRowDelta,
                                pendingPreviewLearnColDelta,
                                originalSourceIndex
                            )
                            if (isCenterPreviewContext(memoryKey)) {
                                savePreviewMemory(
                                    pendingDragShapeKey,
                                    pendingPreviewLearnRowDelta,
                                    pendingPreviewLearnColDelta,
                                    originalSourceIndex
                                )
                            }
                            if (detectedBoardSize > 0f && visualCurrentTargetX.isFinite() && visualCurrentTargetY.isFinite()) {
                                val cellPx = detectedBoardSize / GRID_SIZE.toFloat()
                                val centerX = detectedBoardLeft + (visualCurrentReleaseCol + AUTO_DRAG_RELEASE_CELL_CENTER) * cellPx
                                val centerY = detectedBoardTop + (visualCurrentReleaseRow + AUTO_DRAG_RELEASE_CELL_CENTER) * cellPx
                                val subX = ((visualCurrentTargetX - centerX) / cellPx).coerceIn(-0.48f, 0.48f)
                                val subY = ((visualCurrentTargetY - centerY) / cellPx).coerceIn(-0.48f, 0.48f)
                                val hasExistingSub = previewMemoryRepository.loadSubCellOffset(memoryKey) != null
                                if (hasExistingSub || kotlin.math.abs(subX) >= 0.08f || kotlin.math.abs(subY) >= 0.08f) {
                                    val savedSub = previewMemoryRepository.saveSubCellOffset(memoryKey, subX, subY)
                                    if (savedSub != null) {
                                        Log.d(
                                            TAG,
                                            "SUBCELL_MEMORY_SAVED sid=${host.sessionId} key=$memoryKey " +
                                                "obs=(${"%.2f".format(subX)},${"%.2f".format(subY)}) " +
                                                "ema=(${"%.2f".format(savedSub.xCells)},${"%.2f".format(savedSub.yCells)}) " +
                                                "samples=${savedSub.samples}"
                                        )
                                    }
                                }
                            }
                        }
                        val acceptedMove = pendingDragMove
                        val acceptedBlock = pendingDragBlock
                        if (
                            acceptedMove != null &&
                            acceptedBlock != null &&
                            detectedBoardSize > 0f &&
                            visualCurrentTargetX.isFinite() &&
                            visualCurrentTargetY.isFinite()
                        ) {
                            val cellPx = detectedBoardSize / GRID_SIZE.toFloat()
                            val relXCells = (visualCurrentTargetX - detectedBoardLeft) / cellPx
                            val relYCells = (visualCurrentTargetY - detectedBoardTop) / cellPx
                            val acceptedSourceIndex = currentOriginalSourceIndex()
                            val savedExact = exactCellMemoryRepository.recordSuccess(
                                boardSizePx = detectedBoardSize,
                                shapeKey = pendingDragShapeKey,
                                slotIndex = acceptedBlock.slotIndex,
                                row = acceptedMove.row,
                                col = acceptedMove.col,
                                relXCells = relXCells,
                                relYCells = relYCells,
                                sourceIndex = acceptedSourceIndex
                            )
                            if (savedExact != null) {
                                Log.d(
                                    TAG,
                                    "EXACT_CELL_MEMORY_SAVED sid=${host.sessionId} " +
                                        "shape=$pendingDragShapeKey slot=${acceptedBlock.slotIndex} " +
                                        "move=(${acceptedMove.row},${acceptedMove.col}) " +
                                        "rel=(${"%.2f".format(savedExact.relXCells)},${"%.2f".format(savedExact.relYCells)}) " +
                                        "src=$acceptedSourceIndex slotSuccess=${savedExact.slotSuccessCount} " +
                                        "sharedSuccess=${savedExact.sharedSuccessCount} " +
                                        "blind=$pendingExactMemoryBlindDrop"
                                )
                            }
                        }
                        clearPostDropRecoveryAfterSuccess(
                            slotIndex = pendingDragSourceSlotIndex,
                            shapeKey = pendingDragShapeKey,
                            contextKey = pendingPreviewMemoryKey
                        )
                        markShapeAutoLearned(pendingDragShapeKey)
                        clearPendingDragState()
                        if (
                            VisualDragServoPolicy.canSkipRedundantScanValidationAfterExactDrop(
                                previousStableBlockCount = lastStableBlockCount,
                                currentBlockCount = currentBlocks.size,
                                hasScanAmbiguity = currentScanAmbiguityReason() != null
                            )
                        ) {
                            markStableScan(currentBoardHash)
                        }
                    }
                }
            }

            Log.d(
                TAG,
                "SCAN_TIME total=${SystemClock.elapsedRealtime() - scanStart}ms " +
                    "board=${boardScanMs}ms blocks=${blockScanMs}ms retry=$scanRetryCount"
            )

            val validationReason = scanValidationReason(
                currentBoardHash = currentBoardHash,
                currentBlockCount = currentBlocks.size,
                fingerprint = fingerprint
            )
            if (validationReason != null) {
                val delay = if (lastStableBlockCount < 0) {
                    initialStabilityDelayMs()
                } else {
                    rescanDelayMs()
                }
                if (scheduleRescan(validationReason, delay)) {
                    return
                }
                // Không bao giờ đưa một frame vẫn còn bất thường vào solver chỉ
                // vì đã hết retry của chu kỳ hiện tại. Thoát clean capture rồi
                // mở một chu kỳ mới để animation có thời gian kết thúc.
                isProcessing = false
                exitCleanCaptureMode()
                updateStatus("Frame chưa ổn định; Auto sẽ quét lại")
                scheduleAutoLoopScan("scan validation exhausted: $validationReason", 700L)
                return
            }

            var rescanScheduled = false
            autoDragScheduled = false
            try {
                nextPersistentRecoveryWakeupEpochMs = 0L
                val solveStart = SystemClock.elapsedRealtime()
                val plan = calculateBestMovePlan()
                val solveMs = SystemClock.elapsedRealtime() - solveStart

                val completePlan =
                    plan != null && plan.moves.size == currentBlocks.size

                // Khi nhận diện có mảnh nhưng solver nói không có kế hoạch đủ cả bộ, quét xác nhận
                // tối đa 2 frame để loại animation dở dang, sau đó đi cạn mọi nước đơn hợp lệ còn lại
                // để mở bảng Tip -> Give Up -> Challenge Again thay vì kẹt chờ 8 lần quét.
                if (
                    currentBlocks.isNotEmpty() &&
                    !completePlan &&
                    !blokieSolver.lastTimedOut &&
                    scanRetryCount < 2 &&
                    scheduleRescan("solver không tìm thấy kế hoạch cho frame hiện tại")
                ) {
                    rescanScheduled = true
                    return
                }

                suggestedMoves.clear()
                if (completePlan) {
                    val selected =
                        if (autoPlayRunning) {
                            selectAutoMoveFromPlan(plan!!.moves) ?: findFallbackSingleMove()
                        } else {
                            plan!!.moves.firstOrNull()
                        }

                    selected?.let { suggestedMoves.add(it) }
                }

                hasHintToShow = suggestedMoves.isNotEmpty()
                waitingUserMove = hasHintToShow
                lastBoardHash = currentBoardHash
                markStableScan(currentBoardHash)

                if (currentBlocks.isEmpty()) {
                    Log.d(TAG, "GUIDED_HINT: không phát hiện mảnh nào solveMs=$solveMs")
                    updateStatus(
                        if (autoPlayRunning) "Auto đang chờ bộ mảnh mới..."
                        else "Không phát hiện mảnh nào"
                    )
                    if (autoPlayRunning) {
                        scheduleAutoLoopScan("chờ bộ mảnh mới", 800L)
                    }
                } else if (!completePlan) {
                    val chosenFallback =
                        findFallbackSingleMove(ignoreRecoveryBlock = false)
                            ?: if (autoPlayRunning) {
                                findFallbackSingleMove(ignoreRecoveryBlock = true)
                            } else {
                                null
                            }

                    if (chosenFallback != null) {
                        suggestedMoves.clear()
                        suggestedMoves.add(chosenFallback)
                        hasHintToShow = true
                        waitingUserMove = true
                        if (autoDragMode && autoPlayRunning) {
                            val block = currentBlocks.firstOrNull {
                                it.slotIndex == chosenFallback.blockIndex
                            }
                            if (block == null) {
                                scheduleAutoLoopScan("fallback chưa sẵn sàng", 500L)
                            } else if (host.gestureDispatcher.isReady()) {
                                Log.w(
                                    TAG,
                                    "FULL_AUTO_SINGLE_FALLBACK slot=${chosenFallback.blockIndex} " +
                                        "at=(${chosenFallback.row},${chosenFallback.col})"
                                )
                                scheduleAutoDrag(chosenFallback, block)
                            } else {
                                scheduleAutoLoopScan("fallback chưa sẵn sàng", 500L)
                            }
                        } else {
                            updateStatus(
                                "Không đủ nước thắng; đặt nốt mảnh ${chosenFallback.blockIndex + 1}"
                            )
                        }
                    } else {
                        Log.w(
                            TAG,
                            "FULL_AUTO_NO_LEGAL_MOVE blocks=${currentBlocks.size} " +
                                "timedOut=${blokieSolver.lastTimedOut}"
                        )
                        updateStatus("Hết nước hợp lệ; đang chờ bảng Tip/Lose...")
                        if (autoPlayRunning) {
                            scheduleAutoLoopScan(
                                "hết nước hợp lệ; chờ bảng Tip",
                                650L
                            )
                        }
                    }
                } else {
                    val first = suggestedMoves.firstOrNull()
                        ?: selectAutoMoveFromPlan(plan!!.moves)
                    val movesText = plan!!.moves.mapIndexed { index, move ->
                        "${index + 1}:slot${move.blockIndex}@(${move.row},${move.col})"
                    }.joinToString(" -> ")

                    Log.d(
                        TAG,
                        "GUIDED_HINT plan=${plan.moves.size}/${currentBlocks.size} " +
                            "solveMs=$solveMs moves=$movesText"
                    )

                    if (first == null) {
                        updateStatus("Auto đang đổi thứ tự mảnh...")
                        scheduleAutoLoopScan(
                            "không chọn được move",
                            recoveryAwareScanDelayMs(450L)
                        )
                    } else if (autoDragMode && autoPlayRunning) {
                        val block = currentBlocks.find {
                            it.slotIndex == first.blockIndex
                        }
                        if (block == null) {
                            scheduleAutoLoopScan("không tìm thấy block", 450L)
                        } else if (!host.gestureDispatcher.isReady()) {
                            autoPlayRunning = false
                            emergencyView?.visibility = View.GONE
                            floatingView?.visibility = View.VISIBLE
                            updateStatus("Hãy bật Xếp Gạch trong Trợ năng; Auto đã dừng")
                        } else {
                            Log.d(
                                TAG,
                                "FULL_AUTO_EXECUTE shape=${dragShapeKey(block)} " +
                                    "slot=${block.slotIndex}"
                            )
                            scheduleAutoDrag(first, block)
                        }
                    } else {
                        updateStatus(
                            "Đặt mảnh ${first.blockIndex + 1}; xong bấm Start để tính tiếp"
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Lỗi solver", e)
                suggestedMoves.clear()
                hasHintToShow = false
                updateStatus("Lỗi khi tính nước đi")
                if (autoPlayRunning) {
                    scheduleAutoLoopScan("solver exception", 800L)
                }
            } finally {
                if (!rescanScheduled && !autoDragScheduled) {
                    isProcessing = false
                    overlayView?.postInvalidate()
                    exitCleanCaptureMode()
                }
            }



    }

    private fun autoDetectBoard(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int
    ): Boolean {
        if (boardLocked) return true
        val outcome = XepGachBoardScanner.detectBoard(
            buffer = buffer,
            width = width,
            height = height,
            ps = ps,
            rs = rs,
            gridSize = GRID_SIZE,
            currentConsensus = boardGeometryConsensusState
        )
        boardGeometryConsensusState = outcome.consensusState
        if (!outcome.locked) return false
        detectedBoardLeft = outcome.left
        detectedBoardTop = outcome.top
        detectedBoardSize = outcome.size
        boardLocked = true
        return true
    }

    private fun scanBoardState(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int
    ) {
        val outcome = XepGachBoardScanner.scanBoard(
            buffer = buffer,
            width = width,
            height = height,
            ps = ps,
            rs = rs,
            boardLeft = detectedBoardLeft,
            boardTop = detectedBoardTop,
            boardSize = detectedBoardSize,
            gridSize = GRID_SIZE
        )
        currentBoardAmbiguousCells = outcome.ambiguousCells
        for (row in 0 until GRID_SIZE) {
            for (col in 0 until GRID_SIZE) {
                boardState[row][col] = outcome.cells[row][col]
            }
        }
    }

    private fun scanBlocksState(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        ps: Int,
        rs: Int
    ) {
        currentBlocks.clear()
        val outcome = XepGachBoardScanner.scanBlocks(
            buffer = buffer,
            width = width,
            height = height,
            ps = ps,
            rs = rs,
            boardLeft = detectedBoardLeft,
            boardTop = detectedBoardTop,
            boardSize = detectedBoardSize,
            gridSize = GRID_SIZE,
            minPieceRescanCoverage = MIN_PIECE_RESCAN_COVERAGE,
            minPieceScoreMargin = MIN_PIECE_SCORE_MARGIN
        )
        currentPieceAmbiguousSlots = outcome.ambiguousSlots
        currentPieceAmbiguousSlotIndices = outcome.ambiguousSlotIndices
        currentPieceStrongUnfittedSlots = outcome.strongUnfittedSlots
        currentPieceTotalSlotEvidence = outcome.totalSlotEvidence
        currentPieceMinCoverage = outcome.minCoverage
        currentBlocks.addAll(outcome.blocks)
    }

    private fun countOccupiedBoardCells(board: Array<IntArray>): Int {
        var count = 0
        for (row in board) {
            for (cell in row) {
                if (cell != 0) count++
            }
        }
        return count
    }

    private fun isBoardOccupiedPixel(
        buffer: ByteBuffer,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        ps: Int,
        rs: Int
    ): Boolean = XepGachBoardScanner.isBoardOccupiedPixel(buffer, x, y, w, h, ps, rs)

    /**
     * Visual alignment và post-drop dùng chung recovery bền theo shape/context.
     * Vì vậy restart service hoặc board thay đổi không xóa bằng chứng lỗi cũ.
     */
    private fun markAutoSlotFailed(
        slotIndex: Int,
        shapeKey: String = pendingDragShapeKey,
        contextKey: String = pendingPreviewMemoryKey
    ): AutoRecoveryPolicy.Action {
        return recordFullAutoRecoveryFailure(
            slotIndex = slotIndex,
            shapeKey = shapeKey,
            contextKey = contextKey,
            kind = AutoRecoveryPolicy.FailureKind.VISUAL_ALIGNMENT_FAILED,
            source = "visual-align",
            sourceSpecific = true
        )
    }

    private fun sourceAttemptCount(block: BlockShape): Int {
        return pendingDragSourceCandidates.size.coerceAtLeast(
            if (block.cells.size == 1) 3 else 1
        )
    }

    private fun selectAutoMoveFromPlan(moves: List<BestMove>): BestMove? {
        val currentlyValid = moves.mapNotNull { move ->
            val block = currentBlocks.firstOrNull { it.slotIndex == move.blockIndex }
            if (block != null && canPlaceOnBoard(boardState, block, move.row, move.col)) {
                move
            } else {
                null
            }
        }

        val preferred = currentlyValid.firstOrNull { move ->
            val block = currentBlocks.firstOrNull { it.slotIndex == move.blockIndex }
            block != null && !isPersistentContextBlocked(move, block)
        }
        if (preferred != null) return preferred

        if (currentlyValid.isNotEmpty()) {
            /*
             * Không xóa failed slots ngay khi board chưa đổi. Nếu xóa tại đây,
             * bot sẽ thử lại cùng một thao tác thất bại sau mỗi vài trăm ms.
             * Sau cooldown, shape phức tạp cũng sẽ được Auto thử lại.
             */
            Log.w(
                TAG,
                "FULL_AUTO_ALL_MOVES_TEMPORARILY_FAILED " +
                    "boardHash=${boardHash().hashCode()} " +
                    "persistentRecovery=true nextWakeup=" +
                    nextPersistentRecoveryWakeupEpochMs
            )
        }
        return null
    }

    private fun findFallbackSingleMove(
        ignoreRecoveryBlock: Boolean = false
    ): BestMove? = movePlanner.findFallbackSingleMove(
        boardState = boardState,
        availableBlocks = currentBlocks,
        isBlocked = { candidate, block ->
            !ignoreRecoveryBlock && isPersistentContextBlocked(candidate, block)
        }
    )

    private fun calculateBestMovePlan(): MovePlan? {
        val outcome = movePlanner.calculateBestMovePlan(boardState, currentBlocks) ?: return null
        Log.d(
            TAG,
            "BLOKIE_SOLVER visited=${outcome.visitedNodes} " +
                "evaluation=${outcome.evaluation} finalCells=${outcome.finalCells} " +
                "budget=${outcome.budgetMs}ms occupied=${outcome.occupiedCells} " +
                "timedOut=${outcome.timedOut} stoppedEarly=${outcome.stoppedEarly}"
        )
        return outcome.plan
    }

    private fun canPlaceOnBoard(
        board: Array<IntArray>,
        block: BlockShape,
        row: Int,
        col: Int
    ): Boolean {
        return XepGachBoardEvaluator.canPlace(
            board = board,
            cells = block.cells.map { it.x to it.y },
            row = row,
            col = col,
            gridSize = GRID_SIZE
        )
    }

    private fun cloneBoard(board: Array<IntArray>): Array<IntArray> {
        return XepGachBoardEvaluator.cloneBoard(board, GRID_SIZE)
    }

    private fun placeBlock(
        board: Array<IntArray>,
        block: BlockShape,
        row: Int,
        col: Int
    ) {
        XepGachBoardEvaluator.placeCells(
            board = board,
            cells = block.cells.map { it.x to it.y },
            row = row,
            col = col
        )
    }

    private fun clearLines(board: Array<IntArray>): Int {
        return XepGachBoardEvaluator.clearLines(board, GRID_SIZE)
    }

    private fun evaluateBoardCleanliness(board: Array<IntArray>): Int {
        return XepGachBoardEvaluator.evaluateBoardCleanliness(board, GRID_SIZE)
    }

    private fun evaluateFutureMobility(board: Array<IntArray>): Int {
        return XepGachBoardEvaluator.evaluateFutureMobility(
            board = board,
            pieceCells = currentBlocks.map { block -> block.cells.map { it.x to it.y } },
            gridSize = GRID_SIZE
        )
    }

    fun updateStatusMessage(message: String) = updateStatus(message)

    fun destroy() {
        if (serviceDestroying) return
        serviceDestroying = true
        autoPlayRunning = false
        scheduler.close()
        mainHandler.removeCallbacksAndMessages(null)
        host.gestureDispatcher.requestEmergencyCancel()
        isSessionRunning = false
        captureRequested = false
        capturePipelineReady = false
        isProcessing = false
        hasHintToShow = false
        removeOverlayViews()
        Log.d(TAG, "SESSION_DESTROYED id=${host.sessionId}")
    }

    private fun removeOverlayViews() {
        host.detachViews(floatingView, emergencyView, overlayView)
        floatingPanel?.clearRefs()
        floatingPanel = null
        overlayView = null
    }
}
