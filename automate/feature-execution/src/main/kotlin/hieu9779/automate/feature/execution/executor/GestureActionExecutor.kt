package hieu9779.automate.feature.execution.executor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import hieu9779.automate.core.detection.detector.TemplateDetector
import hieu9779.automate.core.ui.util.ScreenSizeUtils
import hieu9779.automate.core.domain.executor.ActionExecutor
import hieu9779.automate.core.domain.executor.ExecutionContext
import hieu9779.automate.core.domain.executor.GestureDispatcher
import hieu9779.automate.core.domain.executor.VariableNotFoundException
import hieu9779.automate.core.domain.model.ActionResult
import hieu9779.automate.core.domain.model.BoundingBox
import hieu9779.automate.core.domain.model.Coordinate
import hieu9779.automate.core.domain.model.CoordinateOperation
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.VariableOperation
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.core.domain.repository.TemplateRepository
import hieu9779.automate.feature.execution.debug.DebugOverlayService
import hieu9779.automate.feature.execution.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.coroutines.coroutineContext
import kotlin.system.measureTimeMillis

import hieu9779.automate.feature.execution.debug.DebugOverlayHelper

import hieu9779.automate.core.domain.repository.VisionRepository
import hieu9779.automate.core.domain.model.TextSearchOptions
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.MatchSortOrder
import hieu9779.automate.core.domain.model.TableColumn
import hieu9779.automate.core.domain.model.TableColumnType
import hieu9779.automate.core.domain.model.TableRow
import hieu9779.automate.core.domain.model.TableSchema
import hieu9779.automate.core.domain.model.TemplateTapTarget
import hieu9779.automate.core.domain.executor.TableVariableData
import hieu9779.automate.core.domain.logging.DetectLogLines
import hieu9779.automate.core.domain.logging.DetectionDiagnostics
import java.util.UUID

/**
 * Extension function to convert domain BoundingBox to android.graphics.Rect.
 */
private fun BoundingBox.toRect(): Rect = Rect(left, top, right, bottom)

class GestureActionExecutor(
    private val context: Context,
    private val gestureDispatcher: GestureDispatcher,
    private val templateDetector: TemplateDetector,
    private val templateRepository: TemplateRepository,
    private val screenCaptureClient: ScreenCaptureClient,
    private val debugOverlayHelper: DebugOverlayHelper,
    private val visionRepository: VisionRepository,
    private val httpClient: hieu9779.automate.core.domain.executor.HttpClient,
    private val appLauncher: hieu9779.automate.core.domain.executor.AppLauncher? = null
) : ActionExecutor {

    /** Background scope for fire-and-forget HTTP requests (awaitResponse=false). */
    private val backgroundScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )

    override suspend fun executeAction(
        action: MacroAction, 
        executionContext: ExecutionContext?,
        groupThresholdOverride: Float?,
        extraPostDelay: Long
    ): ActionResult {
        val startTime = System.currentTimeMillis()
        
        // Check for cancellation at start of action
        coroutineContext.ensureActive()
        
        // Broadcast action info for debug overlay
        broadcastActionInfo(action)
        
        // Note: Delay is handled by MacroExecutionEngine BEFORE calling this method.
        // Do NOT add delay here to avoid double-delay.
        
        return try {
            val result = when (action) {
                is MacroAction.Wait -> {
                    executeWait(action)
                    ActionResult.Success(action, 0)
                }
                is MacroAction.TapCoordinate -> {
                    executeTapCoordinate(action, executionContext)
                }
                is MacroAction.Swipe -> {
                    executeSwipe(action, executionContext)
                }
                is MacroAction.TapOnTemplate -> {
                    executeTapOnTemplate(action, executionContext, startTime, groupThresholdOverride)
                }
                is MacroAction.FindTemplate -> {
                    executeFindTemplate(action, executionContext, startTime, groupThresholdOverride)
                }
                is MacroAction.FindAllTemplates -> {
                    executeFindAllTemplates(action, executionContext, startTime, groupThresholdOverride)
                }
                is MacroAction.TapText -> {
                    executeTapText(action, executionContext, startTime)
                }
                is MacroAction.FindTextToCoordinate -> {
                    executeFindTextToCoordinate(action, executionContext, startTime)
                }
                is MacroAction.ReadText -> {
                    executeReadText(action, executionContext, startTime)
                }
                is MacroAction.GoBack -> {
                    executeGoBack(action)
                }
                is MacroAction.SetVariable -> {
                    executeSetVariable(action, executionContext)
                    ActionResult.Success(action, 0)
                }
                is MacroAction.PasteVariable -> {
                    executePasteVariable(action, executionContext)
                }
                is MacroAction.EndMacro -> {
                    ActionResult.Success(action, 0)
                }
                is MacroAction.LoopStart -> {
                    ActionResult.Success(action, 0)
                }
                is MacroAction.LoopEnd -> {
                    ActionResult.Success(action, 0)
                }
                is MacroAction.LoopTable -> {
                    // LoopTable is handled by MacroExecutionEngine, not here
                    ActionResult.Success(action, 0)
                }
                is MacroAction.RunMacro -> {
                    ActionResult.Success(action, 0)
                }
                is MacroAction.SetCoordinate -> {
                    executeSetCoordinate(action, executionContext)
                }
                is MacroAction.ClearTable -> {
                    executeClearTable(action, executionContext)
                }
                is MacroAction.CustomSwipe -> {
                    executeCustomSwipe(action, executionContext, System.currentTimeMillis())
                }
                is MacroAction.HttpRequest -> {
                    executeHttpRequest(action, executionContext)
                }
                is MacroAction.LongPress -> {
                    executeLongPress(action, executionContext)
                }
                is MacroAction.DoubleTap -> {
                    executeDoubleTap(action, executionContext)
                }
                is MacroAction.TypeText -> {
                    executeTypeText(action, executionContext)
                }
                is MacroAction.PressKeyAction -> {
                    executePressKey(action)
                }
                is MacroAction.LaunchApp -> {
                    executeLaunchApp(action, executionContext)
                }
                is MacroAction.FindColor -> {
                    executeFindColor(action, executionContext, startTime)
                }
                is MacroAction.Label -> {
                    // Handled by MacroExecutionEngine; no-op if routed here.
                    ActionResult.Success(action, 0)
                }
                is MacroAction.GoTo -> {
                    // Handled by MacroExecutionEngine; reaching the executor
                    // means the jump was not resolved — fail loudly.
                    ActionResult.Failure(action, "GoTo must be handled by the execution engine", 0)
                }
            }
            
            if (result is ActionResult.Success) {
                // Apply post delay + extra post delay for slower devices
                val totalPostDelay = action.postDelay + extraPostDelay
                if (totalPostDelay > 0) {
                    delay(totalPostDelay)
                }
                return result.copy(executionTimeMs = System.currentTimeMillis() - startTime)
            }
            
            result
        } catch (e: Exception) {
            Timber.e(e, "Action execution failed")
            ActionResult.Failure(
                action = action,
                error = e.message ?: context.getString(R.string.executor_error_unknown),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }

    private fun broadcastActionInfo(action: MacroAction) {
        try {
            val coordinates = when (action) {
                is MacroAction.TapCoordinate -> "(${action.x}, ${action.y})"
                is MacroAction.Swipe -> "(${action.fromX}, ${action.fromY}) -> (${action.toX}, ${action.toY})"
                is MacroAction.TapOnTemplate -> "Template: ${action.templateId}"
                else -> ""
            }
            
            val intent = android.content.Intent(context, DebugOverlayService::class.java).apply {
                setAction(DebugOverlayService.ACTION_SHOW_ACTION_INFO)
                putExtra(DebugOverlayService.EXTRA_ACTION_TYPE, action::class.simpleName)
                putExtra(DebugOverlayService.EXTRA_COORDINATES, coordinates)
            }
            context.startService(intent)
        } catch (e: Exception) {
            // Ignore errors if service not running or permission missing
        }
    }

    /**
     * Execute wait action with cancellable delay.
     * Splits long delays into small chunks to respond to cancellation quickly.
     */
    private suspend fun executeWait(action: MacroAction.Wait) {
        cancellableDelay(action.durationMs)
    }
    
    /**
     * Cancellable delay that responds to cancellation immediately.
     * Splits delay into 50ms chunks and checks for cancellation between chunks.
     */
    private suspend fun cancellableDelay(totalMs: Long, chunkMs: Long = 50L) {
        var remaining = totalMs
        while (remaining > 0) {
            coroutineContext.ensureActive()
            val delayTime = minOf(remaining, chunkMs)
            delay(delayTime)
            remaining -= delayTime
        }
    }

    private suspend fun executeTapCoordinate(action: MacroAction.TapCoordinate, executionContext: ExecutionContext?): ActionResult {
        if (!gestureDispatcher.isAvailable()) {
            return ActionResult.Failure(action, context.getString(R.string.executor_error_accessibility_unavailable), 0)
        }
        
        // Determine coordinates: from variable or fixed
        val coordinateVar = action.coordinateVariable
        val (rawX, rawY) = if (coordinateVar != null) {
            // Use coordinate from variable (already in current screen coordinates)
            val coordinate = executionContext?.getCoordinate(coordinateVar)
            if (coordinate == null) {
                return ActionResult.Failure(
                    action, 
                    "Coordinate variable '$coordinateVar' not found", 
                    0
                )
            }
            if (coordinate.isEmpty()) {
                return ActionResult.Failure(
                    action, 
                    "Coordinate variable '$coordinateVar' is empty (template not found)", 
                    0
                )
            }
            coordinate.x to coordinate.y
        } else {
            // Use fixed coordinates - need cross-device scaling
            action.x to action.y
        }
        
        // Scale coordinates if source screen dimensions available (for cross-device support)
        val (tapX, tapY) = if (coordinateVar == null) {
            // Only scale fixed coordinates - variable coordinates are already in current screen coords
            val scaled = ScreenSizeUtils.scaleCoordinatesForDevice(
                x = rawX,
                y = rawY,
                sourceScreenWidth = executionContext?.sourceScreenWidth,
                sourceScreenHeight = executionContext?.sourceScreenHeight,
                context = context
            )
            Timber.d("TapCoordinate: original=($rawX, $rawY), scaled=(${scaled.first}, ${scaled.second}), sourceScreen=${executionContext?.sourceScreenWidth}x${executionContext?.sourceScreenHeight}")
            scaled
        } else {
            Timber.i("TapCoordinate: using variable '$coordinateVar' coordinates=($rawX, $rawY) - no scaling")
            rawX to rawY
        }
        
        val success = gestureDispatcher.tap(tapX, tapY)
        if (!success) {
            return ActionResult.Failure(action, context.getString(R.string.executor_error_tap_failed), 0)
        }
        return ActionResult.Success(action, 0)
    }

    private suspend fun executeSwipe(action: MacroAction.Swipe, executionContext: ExecutionContext?): ActionResult {
        if (!gestureDispatcher.isAvailable()) {
            return ActionResult.Failure(action, context.getString(R.string.executor_error_accessibility_unavailable), 0)
        }
        
        // Scale swipe coordinates for cross-device support
        val (startX, startY) = ScreenSizeUtils.scaleCoordinatesForDevice(
            x = action.fromX,
            y = action.fromY,
            sourceScreenWidth = executionContext?.sourceScreenWidth,
            sourceScreenHeight = executionContext?.sourceScreenHeight,
            context = context
        )
        val (endX, endY) = ScreenSizeUtils.scaleCoordinatesForDevice(
            x = action.toX,
            y = action.toY,
            sourceScreenWidth = executionContext?.sourceScreenWidth,
            sourceScreenHeight = executionContext?.sourceScreenHeight,
            context = context
        )
        
        Timber.d("Swipe: original=(${action.fromX},${action.fromY})->(${action.toX},${action.toY}), scaled=($startX,$startY)->($endX,$endY)")
        
        val success = gestureDispatcher.swipe(
            startX = startX,
            startY = startY,
            endX = endX,
            endY = endY,
            durationMs = action.duration
        )
        
        if (!success) {
            return ActionResult.Failure(action, "Failed to dispatch swipe gesture after retries", 0)
        }
        return ActionResult.Success(action, 0)
    }

    private suspend fun executeCustomSwipe(
        action: MacroAction.CustomSwipe,
        executionContext: ExecutionContext?,
        startTime: Long
    ): ActionResult {
        if (!gestureDispatcher.isAvailable()) {
            return ActionResult.Failure(
                action,
                context.getString(R.string.executor_error_accessibility_unavailable),
                System.currentTimeMillis() - startTime
            )
        }

        if (action.waypoints.size < 2) {
            return ActionResult.Failure(
                action,
                "CustomSwipe requires at least 2 waypoints",
                System.currentTimeMillis() - startTime
            )
        }

        val screenSize = ScreenSizeUtils.getRealScreenSize(context)
        val screenW = screenSize.x
        val screenH = screenSize.y

        // Compute dx/dy offset for anchored mode (template or coord variable)
        // preSwipeStartPoint: if pre-swipe is active, the finger-down origin to prepend to the path
        var dx = 0
        var dy = 0
        var preSwipeStartPoint: Pair<Int, Int>? = null
        val coordinateVar = action.coordinateVariable
        val templateId = action.templateId
        if (coordinateVar != null) {
            // Anchor via COORDINATE variable
            val coordinate = executionContext?.getCoordinate(coordinateVar)
            if (coordinate == null) {
                return ActionResult.Failure(
                    action,
                    "Coordinate variable '$coordinateVar' not found",
                    System.currentTimeMillis() - startTime
                )
            }
            if (coordinate.isEmpty()) {
                return ActionResult.Failure(
                    action,
                    "Coordinate variable '$coordinateVar' is empty",
                    System.currentTimeMillis() - startTime
                )
            }
            val anchorX = (action.waypoints[0].x * screenW).toInt()
            val anchorY = (action.waypoints[0].y * screenH).toInt()
            if (action.preSwipeEnabled) {
                val approachVar = action.approachVariable
                val approachAbsX: Int
                val approachAbsY: Int
                when {
                    approachVar != null -> {
                        val coord = executionContext?.getCoordinate(approachVar)
                        if (coord == null || coord.isEmpty()) {
                            return ActionResult.Failure(
                                action,
                                "Approach variable '$approachVar' not found or empty",
                                System.currentTimeMillis() - startTime
                            )
                        }
                        approachAbsX = coord.x
                        approachAbsY = coord.y
                    }
                    action.approachX != null && action.approachY != null -> {
                        approachAbsX = action.approachX!!
                        approachAbsY = action.approachY!!
                    }
                    else -> {
                        approachAbsX = coordinate.x
                        approachAbsY = coordinate.y
                    }
                }
                dx = approachAbsX - anchorX
                dy = approachAbsY - anchorY
                preSwipeStartPoint = Pair(coordinate.x, coordinate.y)
                Timber.d("CustomSwipe coord pre-swipe: var=(${coordinate.x},${coordinate.y}) approach=($approachAbsX,$approachAbsY) recorded=($anchorX,$anchorY) delta=($dx,$dy)")
            } else {
                dx = coordinate.x - anchorX
                dy = coordinate.y - anchorY
                Timber.d("CustomSwipe coord anchor: recorded=($anchorX,$anchorY) var=(${coordinate.x},${coordinate.y}) delta=($dx,$dy)")
            }
        } else if (templateId != null) {
            coroutineContext.ensureActive()

            val template = templateRepository.getTemplateById(templateId)
                ?: return ActionResult.Failure(
                    action,
                    "Template not found: $templateId",
                    System.currentTimeMillis() - startTime
                )

            val templateBitmap = android.graphics.BitmapFactory.decodeFile(template.imagePath)
                ?: return ActionResult.Failure(
                    action,
                    "Failed to load template image: ${template.imagePath}",
                    System.currentTimeMillis() - startTime
                )

            val screenBitmap = screenCaptureClient.captureScreen()
            if (screenBitmap == null) {
                templateBitmap.recycle()
                return ActionResult.Failure(
                    action,
                    "Failed to capture screen for template detection",
                    System.currentTimeMillis() - startTime
                )
            }

            try {
                val matchResult = templateDetector.matchTemplate(
                    sourceImage = screenBitmap,
                    templateImage = templateBitmap,
                    templateId = templateId,
                    threshold = template.threshold,
                    roi = action.searchRegion
                )

                if (!matchResult.found) {
                    DetectionDiagnostics.report(
                        DetectLogLines.customSwipeAnchor(
                            templateName = template.name,
                            templateId = templateId,
                            found = false,
                            confidence = matchResult.confidence,
                            threshold = template.threshold,
                            elapsedMs = System.currentTimeMillis() - startTime,
                            scale = matchResult.scale
                        )
                    )
                    return ActionResult.Failure(
                        action,
                        "Template not found on screen: $templateId",
                        System.currentTimeMillis() - startTime
                    )
                }

                // Scale detected center from bitmap to screen coordinates.
                // The match centre is scale-invariant as a point, so a
                // multi-scale hit needs no anchor correction here.
                val scaleX = screenW.toFloat() / screenBitmap.width
                val scaleY = screenH.toFloat() / screenBitmap.height
                val detectedX = (matchResult.centerX * scaleX).toInt()
                val detectedY = (matchResult.centerY * scaleY).toInt()
                DetectionDiagnostics.report(
                    DetectLogLines.customSwipeAnchor(
                        templateName = template.name,
                        templateId = templateId,
                        found = true,
                        x = detectedX,
                        y = detectedY,
                        confidence = matchResult.confidence,
                        threshold = template.threshold,
                        elapsedMs = System.currentTimeMillis() - startTime,
                        scale = matchResult.scale
                    )
                )

                // Anchor: first waypoint treated as recorded reference position
                val anchorX = (action.waypoints[0].x * screenW).toInt()
                val anchorY = (action.waypoints[0].y * screenH).toInt()

                if (action.preSwipeEnabled) {
                    val approachVar = action.approachVariable
                    val approachAbsX: Int
                    val approachAbsY: Int
                    when {
                        approachVar != null -> {
                            val coord = executionContext?.getCoordinate(approachVar)
                            if (coord == null || coord.isEmpty()) {
                                return ActionResult.Failure(
                                    action,
                                    "Approach variable '$approachVar' not found or empty",
                                    System.currentTimeMillis() - startTime
                                )
                            }
                            approachAbsX = coord.x
                            approachAbsY = coord.y
                        }
                        action.approachX != null && action.approachY != null -> {
                            approachAbsX = action.approachX!!
                            approachAbsY = action.approachY!!
                        }
                        else -> {
                            // No approach point configured — fall back to normal anchor
                            approachAbsX = detectedX
                            approachAbsY = detectedY
                        }
                    }
                    // Phase 1: pre-drag from template to approach point
                    // Phase 2: offset main path to start from approach point
                    // Both phases merged into one continuous gesture — no finger lift
                    dx = approachAbsX - anchorX
                    dy = approachAbsY - anchorY
                    preSwipeStartPoint = Pair(detectedX, detectedY)
                    Timber.d("CustomSwipe pre-swipe: template=($detectedX,$detectedY) approach=($approachAbsX,$approachAbsY) recorded=($anchorX,$anchorY) delta=($dx,$dy)")
                } else {
                    dx = detectedX - anchorX
                    dy = detectedY - anchorY
                    Timber.d("CustomSwipe anchor: recorded=($anchorX,$anchorY) detected=($detectedX,$detectedY) delta=($dx,$dy)")
                }
            } finally {
                screenBitmap.recycle()
                templateBitmap.recycle()
            }
        }

        // Convert proportional waypoints to absolute pixel coordinates with optional offset
        val absoluteWaypoints = action.waypoints.map { wp ->
            val px = ((wp.x * screenW).toInt() + dx).coerceIn(0, screenW)
            val py = ((wp.y * screenH).toInt() + dy).coerceIn(0, screenH)
            Pair(px, py)
        }

        // If pre-swipe is active, prepend the start point so the entire gesture is one
        // continuous StrokeDescription — no finger lift between pre-swipe and main path.
        val finalWaypoints: List<Pair<Int, Int>>
        val finalDuration: Long
        if (preSwipeStartPoint != null) {
            finalWaypoints = listOf(preSwipeStartPoint) + absoluteWaypoints
            finalDuration = action.preSwipeDuration + action.duration
        } else {
            finalWaypoints = absoluteWaypoints
            finalDuration = action.duration
        }

        Timber.d("CustomSwipe: ${finalWaypoints.size} pts, duration=${finalDuration}ms, preSwipe=${preSwipeStartPoint != null}, templateId=${action.templateId}, coordVar=${action.coordinateVariable}")

        val success = gestureDispatcher.swipePath(
            waypoints = finalWaypoints,
            durationMs = finalDuration
        )

        if (!success) {
            return ActionResult.Failure(
                action,
                "Failed to dispatch custom swipe gesture after retries",
                System.currentTimeMillis() - startTime
            )
        }
        return ActionResult.Success(action, System.currentTimeMillis() - startTime)
    }

    /**
     * Resolve the target point for the coordinate-based actions
     * (LongPress / DoubleTap), mirroring TapCoordinate semantics: a
     * coordinate variable is used as-is (already in current screen coords),
     * fixed coordinates are scaled from the macro's source screen size.
     * Returns the point, or an error message.
     */
    private fun resolveCoordinatePoint(
        x: Int,
        y: Int,
        coordinateVariable: String?,
        executionContext: ExecutionContext?
    ): Result<Pair<Int, Int>> {
        if (coordinateVariable != null) {
            val coordinate = executionContext?.getCoordinate(coordinateVariable)
                ?: return Result.failure(IllegalStateException("Coordinate variable '$coordinateVariable' not found"))
            if (coordinate.isEmpty()) {
                return Result.failure(IllegalStateException("Coordinate variable '$coordinateVariable' is empty (template not found)"))
            }
            return Result.success(coordinate.x to coordinate.y)
        }
        val scaled = ScreenSizeUtils.scaleCoordinatesForDevice(
            x = x,
            y = y,
            sourceScreenWidth = executionContext?.sourceScreenWidth,
            sourceScreenHeight = executionContext?.sourceScreenHeight,
            context = context
        )
        return Result.success(scaled)
    }

    private suspend fun executeLongPress(action: MacroAction.LongPress, executionContext: ExecutionContext?): ActionResult {
        if (!gestureDispatcher.isAvailable()) {
            return ActionResult.Failure(action, context.getString(R.string.executor_error_accessibility_unavailable), 0)
        }
        val (x, y) = resolveCoordinatePoint(action.x, action.y, action.coordinateVariable, executionContext)
            .getOrElse { return ActionResult.Failure(action, it.message ?: "Invalid coordinate", 0) }
        // Both dispatchers implement tap(duration): the accessibility one as a
        // long stroke, the VD one as touch-down / hold / touch-up (or an ADB
        // swipe-in-place for long holds) — so a long press is a held tap.
        val success = gestureDispatcher.tap(x, y, action.durationMs.coerceIn(50L, 5_000L))
        if (!success) {
            return ActionResult.Failure(action, "Failed to dispatch long press gesture", 0)
        }
        return ActionResult.Success(action, 0)
    }

    private suspend fun executeDoubleTap(action: MacroAction.DoubleTap, executionContext: ExecutionContext?): ActionResult {
        if (!gestureDispatcher.isAvailable()) {
            return ActionResult.Failure(action, context.getString(R.string.executor_error_accessibility_unavailable), 0)
        }
        val (x, y) = resolveCoordinatePoint(action.x, action.y, action.coordinateVariable, executionContext)
            .getOrElse { return ActionResult.Failure(action, it.message ?: "Invalid coordinate", 0) }
        if (!gestureDispatcher.tap(x, y)) {
            return ActionResult.Failure(action, "Failed to dispatch first tap of double tap", 0)
        }
        val interval = action.intervalMs.coerceIn(0L, 2_000L)
        if (interval > 0) delay(interval)
        if (!gestureDispatcher.tap(x, y)) {
            return ActionResult.Failure(action, "Failed to dispatch second tap of double tap", 0)
        }
        return ActionResult.Success(action, 0)
    }

    /**
     * TypeText delivers its (interpolated) text through the dispatcher's
     * pasteFromClipboard — the exact mechanism PasteVariable uses. That name
     * is historical: standalone it is clipboard + ACTION_PASTE on the focused
     * node, but the Virtual Display dispatcher implements it as
     * touch-bridge `sendText` / ADB `input text` into the bound region, so
     * TypeText types real text inside the virtual display too.
     */
    private suspend fun executeTypeText(action: MacroAction.TypeText, executionContext: ExecutionContext?): ActionResult {
        if (!gestureDispatcher.isAvailable()) {
            return ActionResult.Failure(action, "Accessibility service not available", 0)
        }
        val text = if (executionContext != null && executionContext.containsVariables(action.text)) {
            executionContext.resolveVariables(action.text).getOrElse {
                return ActionResult.Failure(action, "Variable resolution failed: ${it.message}", 0)
            }
        } else {
            action.text
        }
        if (text.isEmpty()) {
            return ActionResult.Success(action, 0)
        }
        val typed = gestureDispatcher.pasteFromClipboard(text)
        if (!typed) {
            return ActionResult.Failure(action, "Failed to type text into focused field (no focused input, or field rejected it)", 0)
        }
        return ActionResult.Success(action, 0)
    }

    private suspend fun executePressKey(action: MacroAction.PressKeyAction): ActionResult {
        if (!gestureDispatcher.isAvailable()) {
            return ActionResult.Failure(action, "Accessibility service not available", 0)
        }
        var success = gestureDispatcher.pressKey(action.key)
        if (!success && action.key == hieu9779.automate.core.domain.model.PressKey.BACK) {
            // Reuse the long-standing GoBack path as a fallback.
            success = gestureDispatcher.back()
        }
        if (!success) {
            return ActionResult.Failure(action, "Failed to dispatch key ${action.key}", 0)
        }
        return ActionResult.Success(action, 0)
    }

    private suspend fun executeLaunchApp(action: MacroAction.LaunchApp, executionContext: ExecutionContext?): ActionResult {
        val launcher = appLauncher
            ?: return ActionResult.Failure(action, "No AppLauncher available in this host", 0)
        val packageName = resolveOrFallback(executionContext, action.packageName).trim()
        if (packageName.isEmpty()) {
            return ActionResult.Failure(action, "LaunchApp: package name is empty", 0)
        }
        val regionId = executionContext?.regionId
        val launched = launcher.launchApp(packageName, regionId)
        if (!launched) {
            return ActionResult.Failure(action, "LaunchApp: failed to launch '$packageName'", 0)
        }
        if (action.waitTimeoutMs > 0) {
            val deadline = System.currentTimeMillis() + action.waitTimeoutMs
            var foreground = false
            while (System.currentTimeMillis() < deadline) {
                if (launcher.isAppForeground(packageName, regionId)) {
                    foreground = true
                    break
                }
                delay(250)
            }
            if (!foreground && !launcher.isAppForeground(packageName, regionId)) {
                return ActionResult.Failure(
                    action,
                    "LaunchApp: '$packageName' not foreground within ${action.waitTimeoutMs}ms",
                    0
                )
            }
        }
        return ActionResult.Success(action, 0)
    }

    /**
     * FindColor: capture the screen, scan pixels (optionally inside the
     * search region) with the pure [hieu9779.automate.core.domain.util.ColorMatching]
     * logic, and store the first match (in screen coordinates) in a
     * COORDINATE variable — Coordinate.EMPTY when nothing matches, mirroring
     * FindTemplate semantics (the action itself still succeeds).
     */
    private suspend fun executeFindColor(
        action: MacroAction.FindColor,
        executionContext: ExecutionContext?,
        startTime: Long
    ): ActionResult {
        coroutineContext.ensureActive()
        if (executionContext == null) {
            return ActionResult.Failure(action, "No execution context", 0)
        }
        val variableType = executionContext.getVariableType(action.variableName)
        if (variableType == null) {
            return ActionResult.Failure(action, "Variable '${action.variableName}' not defined", System.currentTimeMillis() - startTime)
        }
        if (variableType != VariableType.COORDINATE) {
            return ActionResult.Failure(action, "Variable '${action.variableName}' is not COORDINATE type (is $variableType)", System.currentTimeMillis() - startTime)
        }
        val target = hieu9779.automate.core.domain.util.ColorMatching.parseHexColor(action.colorHex)
            ?: return ActionResult.Failure(action, "Invalid color hex: '${action.colorHex}'", System.currentTimeMillis() - startTime)

        val screenBitmap = screenCaptureClient.captureScreen()
            ?: return ActionResult.Failure(action, "Failed to capture screen", System.currentTimeMillis() - startTime)
        try {
            val screenSize = ScreenSizeUtils.getRealScreenSize(context)
            val scaledRegion = action.searchRegion?.let { roi ->
                val scaleX = screenBitmap.width.toFloat() / screenSize.x
                val scaleY = screenBitmap.height.toFloat() / screenSize.y
                Region(
                    x = (roi.x * scaleX).toInt(),
                    y = (roi.y * scaleY).toInt(),
                    width = (roi.width * scaleX).toInt(),
                    height = (roi.height * scaleY).toInt()
                )
            }
            val pixels = IntArray(screenBitmap.width * screenBitmap.height)
            screenBitmap.getPixels(pixels, 0, screenBitmap.width, 0, 0, screenBitmap.width, screenBitmap.height)
            val match = hieu9779.automate.core.domain.util.ColorMatching.findFirstMatch(
                pixels = pixels,
                width = screenBitmap.width,
                height = screenBitmap.height,
                target = target,
                tolerance = action.tolerance,
                region = scaledRegion
            )
            if (match != null) {
                val scaleX = screenSize.x.toFloat() / screenBitmap.width
                val scaleY = screenSize.y.toFloat() / screenBitmap.height
                val coordinate = Coordinate((match.x * scaleX).toInt(), (match.y * scaleY).toInt())
                Timber.d("FindColor: '${action.colorHex}' found at $coordinate")
                DetectionDiagnostics.report(
                    DetectLogLines.findColor(
                        colorHex = action.colorHex,
                        variableName = action.variableName,
                        found = true,
                        x = coordinate.x,
                        y = coordinate.y,
                        tolerance = action.tolerance,
                        elapsedMs = System.currentTimeMillis() - startTime
                    )
                )
                executionContext.detectionStats.record(true)
                executionContext.setVariable(action.variableName, coordinate)
            } else {
                Timber.d("FindColor: '${action.colorHex}' not found, storing EMPTY")
                DetectionDiagnostics.report(
                    DetectLogLines.findColor(
                        colorHex = action.colorHex,
                        variableName = action.variableName,
                        found = false,
                        tolerance = action.tolerance,
                        elapsedMs = System.currentTimeMillis() - startTime
                    )
                )
                executionContext.detectionStats.record(false)
                debugOverlayHelper.showNotFound()
                executionContext.setVariable(action.variableName, Coordinate.EMPTY)
            }
            return ActionResult.Success(action, System.currentTimeMillis() - startTime)
        } finally {
            screenBitmap.recycle()
        }
    }

    private suspend fun executeGoBack(action: MacroAction.GoBack): ActionResult {
        if (!gestureDispatcher.isAvailable()) {
            return ActionResult.Failure(action, "Accessibility service not available", 0)
        }

        val success = gestureDispatcher.back()
        if (!success) {
            return ActionResult.Failure(action, "Failed to dispatch back action after retries", 0)
        }
        return ActionResult.Success(action, 0)
    }

    /**
     * Execute tap on template action.
     * 
     * Threshold priority: groupThresholdOverride > template.threshold
     * 
     * When redetect=false (default), uses cached coordinates from condition evaluation if available.
     * When redetect=true, always re-detects template position.
     */
    private suspend fun executeTapOnTemplate(
        action: MacroAction.TapOnTemplate,
        executionContext: ExecutionContext?,
        startTime: Long,
        groupThresholdOverride: Float? = null
    ): ActionResult {
        // Check cancellation before expensive operation
        coroutineContext.ensureActive()
        
        // Check for cached match when redetect=false
        if (!action.redetect && executionContext != null) {
            val cachedMatch = executionContext.getCachedTemplateMatch(action.templateId)
            if (cachedMatch != null) {
                Timber.d("TapOnTemplate using cached coords for '${action.templateId}' at (${cachedMatch.centerX}, ${cachedMatch.centerY})")

                // Apply offset if any, scaled by the cached match's
                // winning scale (see TemplateTapTarget).
                val (targetX, targetY) = TemplateTapTarget.point(
                    centerX = cachedMatch.centerX,
                    centerY = cachedMatch.centerY,
                    offsetX = action.offsetX,
                    offsetY = action.offsetY,
                    matchScale = cachedMatch.scale
                )

                // Perform tap
                if (!gestureDispatcher.isAvailable()) {
                    DetectionDiagnostics.report(
                        DetectLogLines.tapOnTemplate(
                            templateName = null,
                            templateId = action.templateId,
                            found = true,
                            x = targetX,
                            y = targetY,
                            confidence = cachedMatch.confidence,
                            elapsedMs = System.currentTimeMillis() - startTime,
                            tapOk = false,
                            cached = true,
                            scale = cachedMatch.scale
                        )
                    )
                    executionContext.detectionStats.record(true)
                    return ActionResult.Failure(action, "Accessibility service not available", System.currentTimeMillis() - startTime)
                }

                val success = gestureDispatcher.tap(targetX, targetY)
                DetectionDiagnostics.report(
                    DetectLogLines.tapOnTemplate(
                        templateName = null,
                        templateId = action.templateId,
                        found = true,
                        x = targetX,
                        y = targetY,
                        confidence = cachedMatch.confidence,
                        elapsedMs = System.currentTimeMillis() - startTime,
                        tapOk = success,
                        cached = true,
                        scale = cachedMatch.scale
                    )
                )
                executionContext.detectionStats.record(true)
                if (!success) {
                    return ActionResult.Failure(action, "Failed to dispatch tap gesture after retries", System.currentTimeMillis() - startTime)
                }

                return ActionResult.Success(action, System.currentTimeMillis() - startTime)
            } else {
                Timber.d("TapOnTemplate no cached match for '${action.templateId}', falling back to detection")
            }
        } else if (action.redetect) {
            Timber.d("TapOnTemplate redetect=ON, skipping cache for '${action.templateId}'")
        }
        
        // Fallback to normal detection
        // 1. Get template from repository
        val template = templateRepository.getTemplateById(action.templateId)
            ?: return ActionResult.Failure(
                action,
                "Template not found in database: ${action.templateId}",
                System.currentTimeMillis() - startTime
            )

        // Load template bitmap
        val templateBitmap = android.graphics.BitmapFactory.decodeFile(template.imagePath)
        if (templateBitmap == null) {
             return ActionResult.Failure(
                action,
                "Failed to load template image from path: ${template.imagePath}",
                System.currentTimeMillis() - startTime
            )
        }

        // 2. Capture screen and detect template (no retry - condition already verified)
        val screenBitmap = screenCaptureClient.captureScreen()
        if (screenBitmap == null) {
            templateBitmap.recycle()
            return ActionResult.Failure(
                action,
                "Failed to capture screen",
                System.currentTimeMillis() - startTime
            )
        }

        try {
            // Show search region overlay
            debugOverlayHelper.showSearchRegion(action.searchRegion)

            // Scale ROI from screen coordinates to bitmap coordinates
            val screenSize = ScreenSizeUtils.getRealScreenSize(context)
            val scaledRoi = action.searchRegion?.let { roi ->
                val scaleX = screenBitmap.width.toFloat() / screenSize.x
                val scaleY = screenBitmap.height.toFloat() / screenSize.y
                val scaled = Region(
                    x = (roi.x * scaleX).toInt(),
                    y = (roi.y * scaleY).toInt(),
                    width = (roi.width * scaleX).toInt(),
                    height = (roi.height * scaleY).toInt()
                )
                Timber.d("TapOnTemplate ROI scaling: Screen ${screenSize.x}x${screenSize.y} -> Bitmap ${screenBitmap.width}x${screenBitmap.height}")
                Timber.d("TapOnTemplate ROI screen coords: (${roi.x}, ${roi.y}) ${roi.width}x${roi.height}")
                Timber.d("TapOnTemplate ROI bitmap coords: (${scaled.x}, ${scaled.y}) ${scaled.width}x${scaled.height}")
                
                // Validate ROI bounds
                if (scaled.x + scaled.width > screenBitmap.width || scaled.y + scaled.height > screenBitmap.height) {
                    Timber.w("TapOnTemplate ROI exceeds bitmap bounds! Clamping...")
                }
                
                scaled
            }

            // Threshold priority: group override > template
            val effectiveThreshold = groupThresholdOverride ?: template.threshold
            Timber.d("TapOnTemplate threshold: $effectiveThreshold (group=$groupThresholdOverride, template=${template.threshold})")

            // Detect template
            val matchResult = templateDetector.matchTemplate(
                sourceImage = screenBitmap,
                templateImage = templateBitmap,
                templateId = action.templateId,
                threshold = effectiveThreshold,
                roi = scaledRoi
            )
            
            if (matchResult.found) {
                // Show match overlay
                matchResult.boundingBox?.let { rect ->
                    debugOverlayHelper.showMatch(
                        matchRect = rect,
                        confidence = matchResult.confidence,
                        screenBitmapWidth = screenBitmap.width,
                        screenBitmapHeight = screenBitmap.height,
                        isAction = true
                    )
                }

                // Calculate scaling factors
                val scaleX = screenSize.x.toFloat() / screenBitmap.width
                val scaleY = screenSize.y.toFloat() / screenBitmap.height

                // Use pre-calculated center point with scaling
                val centerX = (matchResult.centerX * scaleX).toInt()
                val centerY = (matchResult.centerY * scaleY).toInt()

                // Tap target: match centre plus the action's stored
                // offset, scaled by the match's winning scale (see
                // TemplateTapTarget). This path previously dropped
                // the offset entirely; the cached path above already
                // applied it.
                val (targetX, targetY) = TemplateTapTarget.point(
                    centerX = centerX,
                    centerY = centerY,
                    offsetX = action.offsetX,
                    offsetY = action.offsetY,
                    matchScale = matchResult.scale
                )

                Timber.d("Template matched at (${matchResult.centerX}, ${matchResult.centerY}) on bitmap ${screenBitmap.width}x${screenBitmap.height}")
                Timber.d("Scaled to ($centerX, $centerY) for screen ${screenSize.x}x${screenSize.y}; tap target ($targetX, $targetY) at match scale ${matchResult.scale}")

                // Perform tap
                if (!gestureDispatcher.isAvailable()) {
                    DetectionDiagnostics.report(
                        DetectLogLines.tapOnTemplate(
                            templateName = template.name,
                            templateId = action.templateId,
                            found = true,
                            x = targetX,
                            y = targetY,
                            confidence = matchResult.confidence,
                            threshold = effectiveThreshold,
                            elapsedMs = System.currentTimeMillis() - startTime,
                            tapOk = false,
                            scale = matchResult.scale
                        )
                    )
                    executionContext?.detectionStats?.record(true)
                    return ActionResult.Failure(action, "Accessibility service not available", System.currentTimeMillis() - startTime)
                }

                val success = gestureDispatcher.tap(targetX, targetY)
                DetectionDiagnostics.report(
                    DetectLogLines.tapOnTemplate(
                        templateName = template.name,
                        templateId = action.templateId,
                        found = true,
                        x = targetX,
                        y = targetY,
                        confidence = matchResult.confidence,
                        threshold = effectiveThreshold,
                        elapsedMs = System.currentTimeMillis() - startTime,
                        tapOk = success,
                        scale = matchResult.scale
                    )
                )
                executionContext?.detectionStats?.record(true)
                if (!success) {
                    return ActionResult.Failure(action, "Failed to dispatch tap gesture after retries", System.currentTimeMillis() - startTime)
                }

                return ActionResult.Success(action, System.currentTimeMillis() - startTime)
            } else {
                Timber.d("Template not found")
                DetectionDiagnostics.report(
                    DetectLogLines.tapOnTemplate(
                        templateName = template.name,
                        templateId = action.templateId,
                        found = false,
                        confidence = matchResult.confidence,
                        threshold = effectiveThreshold,
                        elapsedMs = System.currentTimeMillis() - startTime,
                        scale = matchResult.scale
                    )
                )
                executionContext?.detectionStats?.record(false)
                return ActionResult.TemplateNotFound(
                    action,
                    1, // Single attempt since condition already verified
                    System.currentTimeMillis() - startTime
                )
            }
        } finally {
            // Clean up bitmaps
            screenBitmap.recycle()
            templateBitmap.recycle()
        }
    }

    /**
     * Find template on screen and store coordinates in a COORDINATE variable.
     * If template not found, stores [Coordinate.EMPTY].
     * Debug overlay is shown regardless of result.
     * 
     * Threshold priority: groupThresholdOverride > template.threshold
     */
    private suspend fun executeFindTemplate(
        action: MacroAction.FindTemplate,
        executionContext: ExecutionContext?,
        startTime: Long,
        groupThresholdOverride: Float? = null
    ): ActionResult {
        // Check cancellation before expensive operation
        coroutineContext.ensureActive()
        
        if (executionContext == null) {
            return ActionResult.Failure(action, "No execution context", 0)
        }
        
        // Verify variable exists and is COORDINATE type
        val variableType = executionContext.getVariableType(action.variableName)
        if (variableType == null) {
            return ActionResult.Failure(
                action,
                "Variable '${action.variableName}' not defined",
                System.currentTimeMillis() - startTime
            )
        }
        if (variableType != VariableType.COORDINATE) {
            return ActionResult.Failure(
                action,
                "Variable '${action.variableName}' is not COORDINATE type (is $variableType)",
                System.currentTimeMillis() - startTime
            )
        }
        
        // Get template from repository
        val template = templateRepository.getTemplateById(action.templateId)
            ?: return ActionResult.Failure(
                action,
                "Template not found in database: ${action.templateId}",
                System.currentTimeMillis() - startTime
            )

        // Load template bitmap
        val templateBitmap = android.graphics.BitmapFactory.decodeFile(template.imagePath)
        if (templateBitmap == null) {
            return ActionResult.Failure(
                action,
                "Failed to load template image from path: ${template.imagePath}",
                System.currentTimeMillis() - startTime
            )
        }

        // Capture screen
        val screenBitmap = screenCaptureClient.captureScreen()
        if (screenBitmap == null) {
            templateBitmap.recycle()
            return ActionResult.Failure(
                action,
                "Failed to capture screen",
                System.currentTimeMillis() - startTime
            )
        }

        try {
            // Show search region overlay
            debugOverlayHelper.showSearchRegion(action.searchRegion)

            // Scale ROI from screen coordinates to bitmap coordinates
            val screenSize = ScreenSizeUtils.getRealScreenSize(context)
            val scaledRoi = action.searchRegion?.let { roi ->
                val scaleX = screenBitmap.width.toFloat() / screenSize.x
                val scaleY = screenBitmap.height.toFloat() / screenSize.y
                Region(
                    x = (roi.x * scaleX).toInt(),
                    y = (roi.y * scaleY).toInt(),
                    width = (roi.width * scaleX).toInt(),
                    height = (roi.height * scaleY).toInt()
                )
            }

            // Threshold priority: group override > template
            val effectiveThreshold = groupThresholdOverride ?: template.threshold
            Timber.d("FindTemplate threshold: $effectiveThreshold (group=$groupThresholdOverride, template=${template.threshold})")

            // Detect template
            val matchResult = templateDetector.matchTemplate(
                sourceImage = screenBitmap,
                templateImage = templateBitmap,
                templateId = action.templateId,
                threshold = effectiveThreshold,
                roi = scaledRoi
            )

            if (matchResult.found) {
                // Show match overlay
                matchResult.boundingBox?.let { rect ->
                    debugOverlayHelper.showMatch(
                        matchRect = rect,
                        confidence = matchResult.confidence,
                        screenBitmapWidth = screenBitmap.width,
                        screenBitmapHeight = screenBitmap.height,
                        isAction = true
                    )
                }

                // Calculate scaling factors and final coordinates
                val scaleX = screenSize.x.toFloat() / screenBitmap.width
                val scaleY = screenSize.y.toFloat() / screenBitmap.height
                val centerX = (matchResult.centerX * scaleX).toInt()
                val centerY = (matchResult.centerY * scaleY).toInt()

                Timber.d("FindTemplate: Template found at ($centerX, $centerY)")
                DetectionDiagnostics.report(
                    DetectLogLines.findTemplate(
                        templateName = template.name,
                        templateId = action.templateId,
                        variableName = action.variableName,
                        found = true,
                        x = centerX,
                        y = centerY,
                        confidence = matchResult.confidence,
                        threshold = effectiveThreshold,
                        elapsedMs = System.currentTimeMillis() - startTime,
                        scale = matchResult.scale
                    )
                )
                executionContext.detectionStats.record(true)

                // Store coordinate in variable
                executionContext.setVariable(action.variableName, Coordinate(centerX, centerY))

                return ActionResult.Success(action, System.currentTimeMillis() - startTime)
            } else {
                Timber.d("FindTemplate: Template not found, storing EMPTY")
                DetectionDiagnostics.report(
                    DetectLogLines.findTemplate(
                        templateName = template.name,
                        templateId = action.templateId,
                        variableName = action.variableName,
                        found = false,
                        confidence = matchResult.confidence,
                        threshold = effectiveThreshold,
                        elapsedMs = System.currentTimeMillis() - startTime,
                        scale = matchResult.scale
                    )
                )
                executionContext.detectionStats.record(false)

                // Show "not found" in debug overlay
                debugOverlayHelper.showNotFound()
                
                // Store EMPTY coordinate in variable
                executionContext.setVariable(action.variableName, Coordinate.EMPTY)
                
                // Still return success - the action completed, just didn't find template
                // User should use condition to check if coordinate is EMPTY
                return ActionResult.Success(action, System.currentTimeMillis() - startTime)
            }
        } finally {
            screenBitmap.recycle()
            templateBitmap.recycle()
        }
    }

    /**
     * Find ALL occurrences of a template on screen and store as TABLE variable.
     * Creates table with columns: x, y, confidence, index.
     * Uses NMS (Non-Maximum Suppression) to avoid duplicate matches.
     * 
     * Threshold priority: groupThresholdOverride > template.threshold
     */
    private suspend fun executeFindAllTemplates(
        action: MacroAction.FindAllTemplates,
        executionContext: ExecutionContext?,
        startTime: Long,
        groupThresholdOverride: Float? = null
    ): ActionResult {
        coroutineContext.ensureActive()
        
        if (executionContext == null) {
            return ActionResult.Failure(action, "No execution context", 0)
        }
        
        // Verify variable exists and is TABLE type
        val variableType = executionContext.getVariableType(action.tableVariable)
        if (variableType == null) {
            return ActionResult.Failure(
                action,
                "Variable '${action.tableVariable}' not defined",
                System.currentTimeMillis() - startTime
            )
        }
        if (variableType != VariableType.TABLE) {
            return ActionResult.Failure(
                action,
                "Variable '${action.tableVariable}' is not TABLE type (is $variableType)",
                System.currentTimeMillis() - startTime
            )
        }
        
        // Get template from repository
        val template = templateRepository.getTemplateById(action.templateId)
            ?: return ActionResult.Failure(
                action,
                "Template not found in database: ${action.templateId}",
                System.currentTimeMillis() - startTime
            )
        
        // Load template bitmap
        val templateBitmap = android.graphics.BitmapFactory.decodeFile(template.imagePath)
            ?: return ActionResult.Failure(
                action,
                "Failed to load template image from path: ${template.imagePath}",
                System.currentTimeMillis() - startTime
            )
        
        // Capture screen
        val screenBitmap = screenCaptureClient.captureScreen()
        if (screenBitmap == null) {
            templateBitmap.recycle()
            return ActionResult.Failure(
                action,
                "Failed to capture screen",
                System.currentTimeMillis() - startTime
            )
        }
        
        try {
            // Show search region overlay
            debugOverlayHelper.showSearchRegion(action.searchRegion)
            
            // Scale ROI from screen coordinates to bitmap coordinates
            val screenSize = ScreenSizeUtils.getRealScreenSize(context)
            val scaledRoi = action.searchRegion?.let { roi ->
                val scaleX = screenBitmap.width.toFloat() / screenSize.x
                val scaleY = screenBitmap.height.toFloat() / screenSize.y
                Region(
                    x = (roi.x * scaleX).toInt(),
                    y = (roi.y * scaleY).toInt(),
                    width = (roi.width * scaleX).toInt(),
                    height = (roi.height * scaleY).toInt()
                )
            }
            
            // Threshold priority: group override > template
            val effectiveThreshold = groupThresholdOverride ?: template.threshold
            Timber.d("FindAllTemplates threshold: $effectiveThreshold (group=$groupThresholdOverride, template=${template.threshold})")
            
            // Detect all matches
            val matchResults = templateDetector.matchAllTemplates(
                sourceImage = screenBitmap,
                templateImage = templateBitmap,
                templateId = action.templateId,
                threshold = effectiveThreshold,
                roi = scaledRoi,
                maxResults = action.maxResults,
                minDistance = action.minDistance
            )
            
            // Convert bitmap coords to screen coords
            val scaleX = screenSize.x.toFloat() / screenBitmap.width
            val scaleY = screenSize.y.toFloat() / screenBitmap.height
            
            val screenMatches = matchResults.map { result ->
                result.copy(
                    centerX = (result.centerX * scaleX).toInt(),
                    centerY = (result.centerY * scaleY).toInt()
                )
            }
            
            // Sort matches according to sortOrder
            val sortedMatches = when (action.sortOrder) {
                MatchSortOrder.TOP_TO_BOTTOM -> screenMatches.sortedBy { it.centerY }
                MatchSortOrder.LEFT_TO_RIGHT -> screenMatches.sortedBy { it.centerX }
                MatchSortOrder.CONFIDENCE_DESC -> screenMatches.sortedByDescending { it.confidence }
                MatchSortOrder.TOP_LEFT_GRID -> screenMatches.sortedWith(
                    compareBy<hieu9779.automate.core.detection.model.MatchResult> { it.centerY }
                        .thenBy { it.centerX }
                )
            }
            
            // Build TABLE schema with fixed columns: x, y, confidence, index
            val colX = TableColumn(id = "col_x", name = "x", type = TableColumnType.TEXT)
            val colY = TableColumn(id = "col_y", name = "y", type = TableColumnType.TEXT)
            val colConfidence = TableColumn(id = "col_confidence", name = "confidence", type = TableColumnType.TEXT)
            val colIndex = TableColumn(id = "col_index", name = "index", type = TableColumnType.TEXT)
            val schema = TableSchema(columns = listOf(colX, colY, colConfidence, colIndex))
            
            // Build rows from sorted matches
            val rows = sortedMatches.mapIndexed { index, match ->
                TableRow(
                    id = UUID.randomUUID().toString(),
                    values = mapOf(
                        "col_x" to match.centerX.toString(),
                        "col_y" to match.centerY.toString(),
                        "col_confidence" to "%.3f".format(match.confidence),
                        "col_index" to index.toString()
                    )
                )
            }
            
            // Store in TABLE variable
            val tableData = TableVariableData(schema = schema, rows = rows)
            executionContext.setTableData(action.tableVariable, tableData)
            
            Timber.d("FindAllTemplates: Found ${rows.size} matches, stored in '${action.tableVariable}'")
            DetectionDiagnostics.report(
                DetectLogLines.findAllTemplates(
                    templateName = template.name,
                    templateId = action.templateId,
                    tableVariable = action.tableVariable,
                    count = rows.size,
                    firstX = sortedMatches.firstOrNull()?.centerX,
                    firstY = sortedMatches.firstOrNull()?.centerY,
                    firstConfidence = sortedMatches.firstOrNull()?.confidence,
                    threshold = effectiveThreshold,
                    elapsedMs = System.currentTimeMillis() - startTime,
                    scale = sortedMatches.firstOrNull()?.scale
                )
            )
            executionContext.detectionStats.record(rows.isNotEmpty())
            
            // Show debug overlay for all matches
            sortedMatches.forEachIndexed { index, match ->
                val bitmapCenterX = (match.centerX / scaleX).toInt()
                val bitmapCenterY = (match.centerY / scaleY).toInt()
                // Overlay rectangle uses the size the template
                // appeared at (native size × winning match scale).
                val halfW = (templateBitmap.width * match.scale / 2).toInt()
                val halfH = (templateBitmap.height * match.scale / 2).toInt()
                val rect = Rect(bitmapCenterX - halfW, bitmapCenterY - halfH, bitmapCenterX + halfW, bitmapCenterY + halfH)
                debugOverlayHelper.showMatch(
                    matchRect = rect,
                    confidence = match.confidence,
                    screenBitmapWidth = screenBitmap.width,
                    screenBitmapHeight = screenBitmap.height,
                    isAction = true
                )
            }
            
            if (sortedMatches.isEmpty()) {
                debugOverlayHelper.showNotFound()
            }
            
            return ActionResult.Success(action, System.currentTimeMillis() - startTime)
        } finally {
            screenBitmap.recycle()
            templateBitmap.recycle()
        }
    }

    private suspend fun executeSetVariable(action: MacroAction.SetVariable, context: ExecutionContext?): ActionResult {
        if (context == null) {
             return ActionResult.Failure(action, "No execution context", 0)
        }
        
        val variableName = action.variableName
        val currentType = context.getVariableType(variableName)
            ?: return ActionResult.Failure(action, "Variable $variableName not defined", 0)
        
        // Resolve any ${variable} placeholders in the value (including ${table.column} syntax)
        val resolvedValue = context.resolveVariables(action.value).getOrElse { ex ->
            Timber.e(ex, "Failed to resolve variables in SetVariable value: ${action.value}")
            return ActionResult.Failure(action, "Variable resolution failed: ${ex.message}", 0)
        }
        Timber.d("SetVariable: ${action.variableName} = '${action.value}' resolved to '$resolvedValue'")
            
        try {
            val sourceVarName = action.sourceVariable // Store in local variable for smart cast
            val newValue = when (action.operation) {
                VariableOperation.SET -> {
                    parseValue(resolvedValue, currentType)
                }
                VariableOperation.ADD -> {
                    val current = context.getVariable(variableName)
                    if (currentType == VariableType.NUMBER) {
                        val currentNum = (current as? Number)?.toDouble() ?: 0.0
                        val delta = if (action.useVariableValue && sourceVarName != null) {
                            val srcVar = context.getVariable(sourceVarName)
                            (srcVar as? Number)?.toDouble() ?: 0.0
                        } else {
                            resolvedValue.toDoubleOrNull() ?: 0.0
                        }
                        currentNum + delta
                    } else if (currentType == VariableType.STRING) {
                        val currentStr = current as? String ?: ""
                        val addStr = if (action.useVariableValue && sourceVarName != null) {
                            context.getVariable(sourceVarName)?.toString() ?: ""
                        } else {
                            resolvedValue
                        }
                        currentStr + addStr
                    } else {
                        return ActionResult.Failure(action, "Cannot ADD to ${currentType}", 0)
                    }
                }
                VariableOperation.SUBTRACT -> {
                    val current = context.getVariable(variableName)
                    if (currentType == VariableType.NUMBER) {
                        val currentNum = (current as? Number)?.toDouble() ?: 0.0
                        val delta = if (action.useVariableValue && sourceVarName != null) {
                            val srcVar = context.getVariable(sourceVarName)
                            (srcVar as? Number)?.toDouble() ?: 0.0
                        } else {
                            resolvedValue.toDoubleOrNull() ?: 0.0
                        }
                        currentNum - delta
                    } else {
                        return ActionResult.Failure(action, "Cannot SUBTRACT from ${currentType}", 0)
                    }
                }
                VariableOperation.MULTIPLY -> {
                    val current = context.getVariable(variableName)
                    if (currentType == VariableType.NUMBER) {
                        val currentNum = (current as? Number)?.toDouble() ?: 0.0
                        val factor = if (action.useVariableValue && sourceVarName != null) {
                            val srcVar = context.getVariable(sourceVarName)
                            (srcVar as? Number)?.toDouble() ?: 1.0
                        } else {
                            resolvedValue.toDoubleOrNull() ?: 1.0
                        }
                        currentNum * factor
                    } else {
                        return ActionResult.Failure(action, "Cannot MULTIPLY ${currentType}", 0)
                    }
                }
                VariableOperation.DIVIDE -> {
                    val current = context.getVariable(variableName)
                    if (currentType == VariableType.NUMBER) {
                        val currentNum = (current as? Number)?.toDouble() ?: 0.0
                        val divisor = if (action.useVariableValue && sourceVarName != null) {
                            val srcVar = context.getVariable(sourceVarName)
                            (srcVar as? Number)?.toDouble() ?: 1.0
                        } else {
                            resolvedValue.toDoubleOrNull() ?: 1.0
                        }
                        if (divisor == 0.0) {
                            return ActionResult.Failure(action, "Cannot divide by zero", 0)
                        }
                        currentNum / divisor
                    } else {
                        return ActionResult.Failure(action, "Cannot DIVIDE ${currentType}", 0)
                    }
                }
                VariableOperation.EXTRACT_X -> {
                    // Extract X from COORDINATE variable - target must be NUMBER
                    if (currentType != VariableType.NUMBER) {
                        return ActionResult.Failure(action, "EXTRACT_X target must be NUMBER type", 0)
                    }
                    val sourceVar = action.sourceVariable
                        ?: return ActionResult.Failure(action, "EXTRACT_X requires sourceVariable", 0)
                    val coordinate = context.getCoordinate(sourceVar)
                        ?: return ActionResult.Failure(action, "Source coordinate variable '$sourceVar' not found", 0)
                    coordinate.x.toDouble()
                }
                VariableOperation.EXTRACT_Y -> {
                    // Extract Y from COORDINATE variable - target must be NUMBER
                    if (currentType != VariableType.NUMBER) {
                        return ActionResult.Failure(action, "EXTRACT_Y target must be NUMBER type", 0)
                    }
                    val sourceVar = action.sourceVariable
                        ?: return ActionResult.Failure(action, "EXTRACT_Y requires sourceVariable", 0)
                    val coordinate = context.getCoordinate(sourceVar)
                        ?: return ActionResult.Failure(action, "Source coordinate variable '$sourceVar' not found", 0)
                    coordinate.y.toDouble()
                }
            }
            
            context.setVariable(variableName, newValue)
            return ActionResult.Success(action, 0)
        } catch (e: Exception) {
            return ActionResult.Failure(action, "Error setting variable: ${e.message}", 0)
        }
    }

    /**
     * Resolve [action]'s variable to a string (reusing the same interpolation
     * formatting as ${variableName} substitution elsewhere), write it to the
     * clipboard, and paste it into the currently focused field.
     */
    private suspend fun executePasteVariable(
        action: MacroAction.PasteVariable,
        executionContext: ExecutionContext?
    ): ActionResult {
        if (executionContext == null) {
            return ActionResult.Failure(action, "No execution context", 0)
        }
        if (!gestureDispatcher.isAvailable()) {
            return ActionResult.Failure(action, "Accessibility service not available", 0)
        }
        if (action.variableName.isBlank()) {
            return ActionResult.Failure(action, "No variable selected for Paste Variable", 0)
        }

        val resolved = executionContext.resolveVariables("\${${action.variableName}}")
        val text = resolved.getOrElse {
            return ActionResult.Failure(action, "Variable '${action.variableName}' not defined", 0)
        }

        val pasted = gestureDispatcher.pasteFromClipboard(text)
        if (!pasted) {
            return ActionResult.Failure(
                action,
                "Failed to paste into focused field (no focused input, or field rejected paste)",
                0
            )
        }
        return ActionResult.Success(action, 0)
    }

    private suspend fun executeSetCoordinate(action: MacroAction.SetCoordinate, context: ExecutionContext?): ActionResult {
        if (context == null) {
            return ActionResult.Failure(action, "No execution context", 0)
        }
        
        val variableName = action.variableName
        val currentType = context.getVariableType(variableName)
            ?: return ActionResult.Failure(action, "Variable $variableName not defined", 0)
            
        if (currentType != VariableType.COORDINATE) {
            return ActionResult.Failure(action, "SetCoordinate target must be COORDINATE type", 0)
        }
        
        try {
            // Get base X value: from variable or fixed value
            val xVariableName = action.xVariable
            var xValue = if (xVariableName != null) {
                val xVar = context.getVariable(xVariableName)
                (xVar as? Number)?.toInt() ?: return ActionResult.Failure(
                    action, "X variable '$xVariableName' is not a number", 0
                )
            } else {
                action.xValue.toIntOrNull() ?: 0
            }
            
            // Apply X arithmetic operation if present
            if (action.xOperation != CoordinateOperation.NONE) {
                val xOffset = if (action.useXOffsetVariable && action.xOffsetVariable != null) {
                    val offsetVar = context.getVariable(action.xOffsetVariable!!)
                    (offsetVar as? Number)?.toInt() ?: return ActionResult.Failure(
                        action, "X offset variable '${action.xOffsetVariable}' is not a number", 0
                    )
                } else {
                    action.xOffsetValue.toIntOrNull() ?: 0
                }
                
                xValue = when (action.xOperation) {
                    CoordinateOperation.ADD -> xValue + xOffset
                    CoordinateOperation.SUBTRACT -> xValue - xOffset
                    CoordinateOperation.MULTIPLY -> xValue * xOffset
                    CoordinateOperation.DIVIDE -> if (xOffset != 0) xValue / xOffset else xValue
                    CoordinateOperation.NONE -> xValue
                }
            }
            
            // Get base Y value: from variable or fixed value
            val yVariableName = action.yVariable
            var yValue = if (yVariableName != null) {
                val yVar = context.getVariable(yVariableName)
                (yVar as? Number)?.toInt() ?: return ActionResult.Failure(
                    action, "Y variable '$yVariableName' is not a number", 0
                )
            } else {
                action.yValue.toIntOrNull() ?: 0
            }
            
            // Apply Y arithmetic operation if present
            if (action.yOperation != CoordinateOperation.NONE) {
                val yOffset = if (action.useYOffsetVariable && action.yOffsetVariable != null) {
                    val offsetVar = context.getVariable(action.yOffsetVariable!!)
                    (offsetVar as? Number)?.toInt() ?: return ActionResult.Failure(
                        action, "Y offset variable '${action.yOffsetVariable}' is not a number", 0
                    )
                } else {
                    action.yOffsetValue.toIntOrNull() ?: 0
                }
                
                yValue = when (action.yOperation) {
                    CoordinateOperation.ADD -> yValue + yOffset
                    CoordinateOperation.SUBTRACT -> yValue - yOffset
                    CoordinateOperation.MULTIPLY -> yValue * yOffset
                    CoordinateOperation.DIVIDE -> if (yOffset != 0) yValue / yOffset else yValue
                    CoordinateOperation.NONE -> yValue
                }
            }
            
            val coordinate = Coordinate(xValue, yValue)
            context.setVariable(variableName, coordinate)
            Timber.d("SetCoordinate: $variableName = ($xValue, $yValue)")
            return ActionResult.Success(action, 0)
        } catch (e: Exception) {
            return ActionResult.Failure(action, "Error setting coordinate: ${e.message}", 0)
        }
    }

    private fun executeClearTable(action: MacroAction.ClearTable, executionContext: ExecutionContext?): ActionResult {
        if (executionContext == null) {
            return ActionResult.Failure(action, "No execution context", 0)
        }
        
        val tableName = action.tableVariable
        if (tableName.isBlank()) {
            return ActionResult.Failure(action, "No table variable specified", 0)
        }
        
        val tableData = executionContext.getTableData(tableName)
            ?: return ActionResult.Failure(action, "Table variable '$tableName' not found", 0)
        
        val rowCount = tableData.rowCount()
        executionContext.clearTableData(tableName)
        Timber.d("ClearTable: Cleared $rowCount rows from '$tableName'")
        
        return ActionResult.Success(action, 0)
    }

    private fun parseValue(value: String, type: VariableType): Any {
        return when (type) {
            VariableType.STRING -> value
            VariableType.NUMBER -> value.toDoubleOrNull() ?: 0.0
            VariableType.BOOLEAN -> value.toBooleanStrictOrNull() ?: false
            VariableType.DROPDOWN -> value
            VariableType.COORDINATE -> parseCoordinate(value)
            VariableType.TABLE -> value // TABLE stores JSON string
            VariableType.OBJECT -> value // OBJECT stores JSON string
        }
    }
    
    private fun parseCoordinate(value: String): Coordinate {
        if (value.isBlank() || value.equals("EMPTY", ignoreCase = true)) {
            return Coordinate.EMPTY
        }
        val parts = value.split(",")
        if (parts.size == 2) {
            val x = parts[0].trim().toIntOrNull()
            val y = parts[1].trim().toIntOrNull()
            if (x != null && y != null) {
                return Coordinate(x, y)
            }
        }
        return Coordinate.EMPTY
    }

    private suspend fun executeTapText(
        action: MacroAction.TapText, 
        executionContext: ExecutionContext?,
        startTime: Long
    ): ActionResult {
        // Resolve variables in text (e.g., "Hello ${name}" -> "Hello John")
        val resolvedText = if (executionContext != null && executionContext.containsVariables(action.text)) {
            val result = executionContext.resolveVariables(action.text)
            if (result.isFailure) {
                val varName = (result.exceptionOrNull() as? VariableNotFoundException)?.variableName ?: "unknown"
                return ActionResult.Failure(
                    action,
                    context.getString(R.string.executor_error_variable_not_found, varName),
                    System.currentTimeMillis() - startTime
                )
            }
            result.getOrThrow()
        } else {
            action.text
        }
        
        Timber.i("TapText: Searching for '$resolvedText' (original: '${action.text}')")
        
        val timeout = action.timeout
        val endTime = startTime + timeout
        
        while (System.currentTimeMillis() < endTime) {
            val bitmap = screenCaptureClient.captureScreen()
            if (bitmap == null) {
                delay(500)
                continue
            }
            
            try {
                val results = visionRepository.findText(
                    bitmap,
                    resolvedText,
                    TextSearchOptions(
                        caseSensitive = action.isCaseSensitive,
                        ignoreDiacritics = action.ignoreDiacritics
                    ),
                    action.searchRegion?.let { region ->
                        // Scale region to bitmap coordinates
                        val realScreenSize = ScreenSizeUtils.getRealScreenSize(context)
                        val scaleX = bitmap.width.toFloat() / realScreenSize.x
                        val scaleY = bitmap.height.toFloat() / realScreenSize.y
                        
                        Region(
                            x = (region.x * scaleX).toInt(),
                            y = (region.y * scaleY).toInt(),
                            width = (region.width * scaleX).toInt(),
                            height = (region.height * scaleY).toInt()
                        )
                    }
                )
                
                if (results.isNotEmpty()) {
                    // Pick the best match (highest confidence or first found)
                    val match = results.first()
                    
                    // Calculate scale factor if bitmap was downscaled
                    val realScreenSize = ScreenSizeUtils.getRealScreenSize(context)
                    val scaleX = realScreenSize.x.toFloat() / bitmap.width
                    val scaleY = realScreenSize.y.toFloat() / bitmap.height
                    
                    val x = (match.bounds.centerX * scaleX).toInt()
                    val y = (match.bounds.centerY * scaleY).toInt()
                    
                    // Draw debug overlay (using original bounds for visualization on bitmap)
                    debugOverlayHelper.showMatch(
                        matchRect = match.bounds.toRect(), 
                        confidence = match.confidence,
                        screenBitmapWidth = bitmap.width,
                        screenBitmapHeight = bitmap.height,
                        isAction = true
                    )
                    
                    val success = gestureDispatcher.tap(x, y)
                    DetectionDiagnostics.report(
                        DetectLogLines.tapText(
                            text = resolvedText,
                            found = true,
                            x = x,
                            y = y,
                            confidence = match.confidence,
                            elapsedMs = System.currentTimeMillis() - startTime,
                            timeoutMs = timeout,
                            tapOk = success
                        )
                    )
                    executionContext?.detectionStats?.record(true)
                    if (success) {
                        return ActionResult.Success(action, System.currentTimeMillis() - startTime)
                    } else {
                        return ActionResult.Failure(action, context.getString(R.string.executor_error_gesture_failed), System.currentTimeMillis() - startTime)
                    }
                }
            } finally {
                bitmap.recycle()
            }

            delay(200) // Retry interval
        }

        DetectionDiagnostics.report(
            DetectLogLines.tapText(
                text = resolvedText,
                found = false,
                elapsedMs = System.currentTimeMillis() - startTime,
                timeoutMs = timeout
            )
        )
        executionContext?.detectionStats?.record(false)
        return ActionResult.Failure(
            action,
            context.getString(R.string.executor_error_text_not_found, resolvedText),
            System.currentTimeMillis() - startTime
        )
    }

    private suspend fun executeFindTextToCoordinate(
        action: MacroAction.FindTextToCoordinate, 
        executionContext: ExecutionContext?,
        startTime: Long
    ): ActionResult {
        if (executionContext == null) {
            return ActionResult.Failure(action, "No execution context", 0)
        }
        
        // Verify variable exists and is COORDINATE type
        val variableType = executionContext.getVariableType(action.variableName)
        if (variableType == null) {
            return ActionResult.Failure(
                action,
                "Variable '${action.variableName}' not defined",
                System.currentTimeMillis() - startTime
            )
        }
        if (variableType != VariableType.COORDINATE) {
            return ActionResult.Failure(
                action,
                "Variable '${action.variableName}' is not COORDINATE type (is $variableType)",
                System.currentTimeMillis() - startTime
            )
        }
        
        // Resolve variables in text (e.g., "Hello ${name}" -> "Hello John")
        val resolvedText = if (executionContext.containsVariables(action.text)) {
            val result = executionContext.resolveVariables(action.text)
            if (result.isFailure) {
                val varName = (result.exceptionOrNull() as? VariableNotFoundException)?.variableName ?: "unknown"
                return ActionResult.Failure(
                    action,
                    context.getString(R.string.executor_error_variable_not_found, varName),
                    System.currentTimeMillis() - startTime
                )
            }
            result.getOrThrow()
        } else {
            action.text
        }
        
        Timber.i("FindTextToCoordinate: Searching for '$resolvedText' (original: '${action.text}')")
        
        val timeout = action.timeout
        val endTime = startTime + timeout
        
        while (System.currentTimeMillis() < endTime) {
            val bitmap = screenCaptureClient.captureScreen()
            if (bitmap == null) {
                delay(500)
                continue
            }
            
            try {
                val results = visionRepository.findText(
                    bitmap,
                    resolvedText,
                    TextSearchOptions(
                        caseSensitive = action.isCaseSensitive,
                        ignoreDiacritics = action.ignoreDiacritics
                    ),
                    action.searchRegion?.let { region ->
                        // Scale region to bitmap coordinates
                        val realScreenSize = ScreenSizeUtils.getRealScreenSize(context)
                        val scaleX = bitmap.width.toFloat() / realScreenSize.x
                        val scaleY = bitmap.height.toFloat() / realScreenSize.y
                        
                        Region(
                            x = (region.x * scaleX).toInt(),
                            y = (region.y * scaleY).toInt(),
                            width = (region.width * scaleX).toInt(),
                            height = (region.height * scaleY).toInt()
                        )
                    }
                )
                
                if (results.isNotEmpty()) {
                    // Pick the first match
                    val match = results.first()
                    
                    // Calculate scale factor if bitmap was downscaled
                    val realScreenSize = ScreenSizeUtils.getRealScreenSize(context)
                    val scaleX = realScreenSize.x.toFloat() / bitmap.width
                    val scaleY = realScreenSize.y.toFloat() / bitmap.height
                    
                    val x = (match.bounds.centerX * scaleX).toInt()
                    val y = (match.bounds.centerY * scaleY).toInt()
                    
                    // Draw debug overlay
                    debugOverlayHelper.showMatch(
                        matchRect = match.bounds.toRect(), 
                        confidence = match.confidence,
                        screenBitmapWidth = bitmap.width,
                        screenBitmapHeight = bitmap.height,
                        isAction = true
                    )
                    
                    Timber.d("FindTextToCoordinate: Text found at ($x, $y)")
                    DetectionDiagnostics.report(
                        DetectLogLines.findText(
                            text = resolvedText,
                            variableName = action.variableName,
                            found = true,
                            x = x,
                            y = y,
                            confidence = match.confidence,
                            elapsedMs = System.currentTimeMillis() - startTime,
                            timeoutMs = timeout
                        )
                    )
                    executionContext.detectionStats.record(true)

                    // Store coordinate in variable
                    executionContext.setVariable(action.variableName, Coordinate(x, y))

                    return ActionResult.Success(action, System.currentTimeMillis() - startTime)
                }
            } finally {
                bitmap.recycle()
            }

            delay(200) // Retry interval
        }

        DetectionDiagnostics.report(
            DetectLogLines.findText(
                text = resolvedText,
                variableName = action.variableName,
                found = false,
                elapsedMs = System.currentTimeMillis() - startTime,
                timeoutMs = timeout
            )
        )
        executionContext.detectionStats.record(false)
        Timber.i("FindTextToCoordinate: Text not found, storing EMPTY")
        
        // Show "not found" in debug overlay
        debugOverlayHelper.showNotFound()
        
        // Store EMPTY coordinate in variable
        executionContext.setVariable(action.variableName, Coordinate.EMPTY)
        
        // Still return success - the action completed, just didn't find text
        // User should use condition to check if coordinate is EMPTY
        return ActionResult.Success(action, System.currentTimeMillis() - startTime)
    }

    private suspend fun executeReadText(action: MacroAction.ReadText, executionContext: ExecutionContext?, startTime: Long): ActionResult {
        val varName = action.variableName
        val declaredType = executionContext?.getVariableType(varName)
        Timber.i("ReadText →  variable='$varName' declaredType=$declaredType region=${action.searchRegion}")

        val bitmap = screenCaptureClient.captureScreen()
        if (bitmap == null) {
            Timber.w("ReadText ✗ failed to capture screen")
            return ActionResult.Failure(action, "Failed to capture screen", 0)
        }

        try {
            val scaledRegion = action.searchRegion?.let { region ->
                val realScreenSize = ScreenSizeUtils.getRealScreenSize(context)
                val scaleX = bitmap.width.toFloat() / realScreenSize.x
                val scaleY = bitmap.height.toFloat() / realScreenSize.y

                Region(
                    x = (region.x * scaleX).toInt(),
                    y = (region.y * scaleY).toInt(),
                    width = (region.width * scaleX).toInt(),
                    height = (region.height * scaleY).toInt()
                )
            }

            val text = visionRepository.readText(bitmap, scaledRegion)
            val preview = text.take(120).replace('\n', '⏎')
            Timber.i("ReadText ←  text.length=${text.length} preview=\"$preview${if (text.length > 120) "…" else ""}\"")
            DetectionDiagnostics.report(
                DetectLogLines.readText(
                    variableName = varName,
                    charCount = text.length,
                    elapsedMs = System.currentTimeMillis() - startTime
                )
            )

            // Cast to declared variable type so downstream consumers (HTTP body interpolation,
            // condition evaluation, runtime UI) see the expected shape. If the variable was
            // not declared, fall back to raw String (legacy behavior).
            val typedValue: Any = if (declaredType != null) parseValue(text, declaredType) else text
            if (declaredType != null && declaredType != VariableType.STRING) {
                Timber.i("ReadText →  casting to $declaredType: $typedValue")
            }
            executionContext?.setVariable(varName, typedValue)
            return ActionResult.Success(action, System.currentTimeMillis() - startTime)
        } catch (e: Exception) {
            Timber.e(e, "ReadText ✗ error reading text")
            return ActionResult.Failure(action, "Error reading text: ${e.message}", System.currentTimeMillis() - startTime)
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Execute an HTTP request action. Never returns Failure for non-2xx / network errors —
     * results are written to system variables (`__lastHttpOk`, `__lastHttpStatus`,
     * `__lastHttpError`) and to the user-supplied [MacroAction.HttpRequest.successFlagVariable]
     * + [MacroAction.HttpRequest.parseRules]. Use macro conditions on those variables to branch.
     *
     * If [MacroAction.HttpRequest.awaitResponse] is false, the request is dispatched in a
     * background scope and the action returns Success immediately (variables NOT updated).
     */
    private suspend fun executeHttpRequest(
        action: MacroAction.HttpRequest,
        executionContext: ExecutionContext?
    ): ActionResult {
        val startTime = System.currentTimeMillis()

        // Resolve variables in URL, header values, and body
        val resolvedUrl = resolveOrFallback(executionContext, action.url)
        val resolvedHeaders = action.headers.map { h ->
            h.copy(value = resolveOrFallback(executionContext, h.value))
        }
        // For JSON bodies, escape variable values as JSON string contents so multi-line
        // OCR text / quotes / backslashes don't break the JSON envelope.
        val resolvedBody = if (action.bodyType == hieu9779.automate.core.domain.model.HttpBodyType.JSON) {
            resolveJsonAware(executionContext, action.body)
        } else {
            resolveOrFallback(executionContext, action.body)
        }

        // Trace what got interpolated (helps diagnose ReadText→body→HTTP chains)
        if (action.url != resolvedUrl) {
            Timber.i("HttpRequest: URL '${action.url}' → '$resolvedUrl'")
        }
        if (action.body != resolvedBody) {
            val bodyPrev = resolvedBody.take(200).replace('\n', '⏎')
            Timber.i("HttpRequest: body resolved (${resolvedBody.length} chars) preview=\"$bodyPrev${if (resolvedBody.length > 200) "…" else ""}\"")
        }

        if (resolvedUrl.isBlank()) {
            Timber.w("HttpRequest ✗ URL is empty after variable resolution")
            return ActionResult.Failure(
                action,
                "HttpRequest: URL is empty",
                System.currentTimeMillis() - startTime
            )
        }

        val request = hieu9779.automate.core.domain.executor.HttpExecRequest(
            url = resolvedUrl,
            method = action.method,
            headers = resolvedHeaders,
            bodyType = action.bodyType,
            body = resolvedBody,
            timeoutMs = action.timeoutMs
        )

        // Fire-and-forget mode
        if (!action.awaitResponse) {
            backgroundScope.launch {
                try {
                    val r = httpClient.execute(request)
                    Timber.d("HTTP fire-and-forget done: ${action.method} → ${r.statusCode} (${r.durationMs}ms)")
                } catch (e: Exception) {
                    Timber.w(e, "HTTP fire-and-forget failed")
                }
            }
            return ActionResult.Success(action, System.currentTimeMillis() - startTime)
        }

        // Blocking mode: await the response and apply parse rules
        val response = httpClient.execute(request)

        // Update auto-managed system variables (always created in ExecutionContext)
        executionContext?.let { ctx ->
            ctx.setVariable(SYS_LAST_HTTP_OK, response.isSuccess)
            ctx.setVariable(SYS_LAST_HTTP_STATUS, response.statusCode.toDouble())
            ctx.setVariable(SYS_LAST_HTTP_ERROR, response.errorMessage ?: "")
        }

        // Optional user-named success flag (BOOLEAN)
        action.successFlagVariable
            ?.takeIf { it.isNotBlank() }
            ?.let { name ->
                executionContext?.setVariable(name, response.isSuccess)
            }

        // Apply parse rules
        if (executionContext != null) {
            for (rule in action.parseRules) {
                val target = rule.targetVariable.takeIf { it.isNotBlank() } ?: continue
                val varType = executionContext.getVariableType(target)
                if (varType == null) {
                    Timber.w("HttpRequest parseRule: target variable '$target' not declared, skipping")
                    continue
                }
                val raw = extractFromResponse(response, rule)
                val effective = raw ?: rule.defaultValue
                val parsed = parseValue(effective, varType)
                executionContext.setVariable(target, parsed)
                val rawPreview = effective.take(120).replace('\n', '⏎')
                Timber.i("HttpRequest parseRule: ${rule.source}${if (rule.expression.isNotBlank()) "(${rule.expression})" else ""} → $target[$varType]=\"$rawPreview${if (effective.length > 120) "…" else ""}\"${if (raw == null) " (default)" else ""}")
            }
        }

        Timber.d("HTTP ${action.method} → ${response.statusCode} (${response.durationMs}ms, ok=${response.isSuccess})")

        return ActionResult.Success(action, System.currentTimeMillis() - startTime)
    }

    private fun extractFromResponse(
        response: hieu9779.automate.core.domain.executor.HttpExecResponse,
        rule: hieu9779.automate.core.domain.model.HttpResponseParseRule
    ): String? = when (rule.source) {
        hieu9779.automate.core.domain.model.ResponseSource.STATUS -> response.statusCode.toString()
        hieu9779.automate.core.domain.model.ResponseSource.BODY_RAW -> response.body
        hieu9779.automate.core.domain.model.ResponseSource.HEADER -> {
            val key = rule.expression
            response.headers.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
        }
        hieu9779.automate.core.domain.model.ResponseSource.BODY_JSON ->
            SimpleJsonPath.extract(response.body, rule.expression)
    }

    /** Resolve variables; on missing variable returns the original text unchanged. */
    private fun resolveOrFallback(ctx: ExecutionContext?, text: String): String {
        if (ctx == null || text.isEmpty() || !ctx.containsVariables(text)) return text
        return ctx.resolveVariables(text).getOrElse {
            Timber.w("HttpRequest: failed to resolve variable in '$text': ${it.message}")
            text
        }
    }

    /**
     * JSON-aware variable interpolation for HTTP request bodies.
     *
     * Each `${name}` placeholder is replaced with its value, but the value's content is
     * JSON-escaped (newlines → `\n`, quotes → `\"`, backslashes → `\\`, etc.) so that
     * a body template like `{"q": "${ocrText}"}` remains valid JSON regardless of what
     * OCR returned.
     *
     * Special case: if a variable's value already parses as a JSON object/array (typical
     * for `VariableType.OBJECT`), it is inlined verbatim (without surrounding quotes) so
     * users can write templates like `{"data": ${userObj}}`.
     */
    private fun resolveJsonAware(ctx: ExecutionContext?, text: String): String {
        if (ctx == null || text.isEmpty() || !ctx.containsVariables(text)) return text
        val pattern = Regex("""\$\{([^}]+)\}""")
        return pattern.replace(text) { match ->
            val varName = match.groupValues[1]
            val raw = ctx.getVariable(varName)
            if (raw == null) {
                Timber.w("HttpRequest(JSON): variable '$varName' not found, leaving placeholder")
                return@replace match.value
            }
            val str = raw.toString()
            // If value is already a JSON object/array, inline verbatim.
            val trimmed = str.trim()
            val isJsonContainer = (trimmed.startsWith("{") && trimmed.endsWith("}")) ||
                (trimmed.startsWith("[") && trimmed.endsWith("]"))
            if (isJsonContainer) trimmed else jsonEscapeString(str)
        }
    }

    /** Escape a raw string into a JSON string literal's *contents* (no surrounding quotes). */
    private fun jsonEscapeString(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    companion object {
        const val SYS_LAST_HTTP_OK = "__lastHttpOk"
        const val SYS_LAST_HTTP_STATUS = "__lastHttpStatus"
        const val SYS_LAST_HTTP_ERROR = "__lastHttpError"
    }
}
