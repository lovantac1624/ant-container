package hieu9779.automate.feature.execution.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import hieu9779.automate.core.detection.detector.TemplateDetector
import hieu9779.automate.core.ui.util.ScreenSizeUtils
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.TextSearchOptions
import hieu9779.automate.core.domain.repository.SettingsRepository
import hieu9779.automate.core.domain.repository.TemplateRepository
import hieu9779.automate.core.domain.repository.VisionRepository
import hieu9779.automate.feature.execution.executor.ScreenCaptureClient
import timber.log.Timber

import hieu9779.automate.core.domain.executor.BatchLogicType
import hieu9779.automate.core.domain.executor.ConditionEvaluator
import hieu9779.automate.core.domain.executor.ExecutionContext
import hieu9779.automate.core.domain.model.Coordinate
import hieu9779.automate.core.domain.model.VariableOperator
import hieu9779.automate.core.domain.model.VariableType

import hieu9779.automate.feature.execution.debug.DebugOverlayHelper
import hieu9779.automate.core.domain.logging.DetectLogLines
import hieu9779.automate.core.domain.logging.DetectThrottle
import hieu9779.automate.core.domain.logging.DetectionDiagnostics
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

class ConditionEvaluatorImpl(
    private val context: Context,
    private val screenCaptureClient: ScreenCaptureClient,
    private val templateRepository: TemplateRepository,
    private val templateDetector: TemplateDetector,
    private val debugOverlayHelper: DebugOverlayHelper,
    private val visionRepository: VisionRepository,
    private val settingsRepository: SettingsRepository
) : ConditionEvaluator {

    /**
     * Detection-outcome diagnostics throttle: conditions re-evaluate on
     * every retry attempt, so a line reaches the diagnostics log only
     * when a condition's outcome changes or every 5 s while it holds —
     * enough to prove recognition works (or not) from a field log
     * without flooding it.
     */
    private val detectThrottle = DetectThrottle()

    /**
     * Single condition evaluation - delegates to batch evaluation for consistency.
     */
    override suspend fun evaluate(
        condition: MacroCondition, 
        context: ExecutionContext?,
        groupThresholdOverride: Float?
    ): Boolean {
        return when (condition) {
            is MacroCondition.LogicOr -> evaluateBatch(condition.conditions, BatchLogicType.OR, 0, 500L, context, groupThresholdOverride)
            is MacroCondition.LogicAnd -> evaluateBatch(condition.conditions, BatchLogicType.AND, 0, 500L, context, groupThresholdOverride)
            is MacroCondition.CheckVariable -> evaluateCheckVariable(condition, context)
            is MacroCondition.CompareVariables -> evaluateCompareVariables(condition, context)
            is MacroCondition.TemplateVisible, is MacroCondition.TextVisible, is MacroCondition.ColorVisible -> {
                // Single visual condition - use batch with one item, no retry
                evaluateBatch(listOf(condition), BatchLogicType.AND, 0, 500L, context, groupThresholdOverride)
            }
        }
    }

    /**
     * Batch evaluate multiple conditions with shared screen capture.
     * 
     * Logic per attempt:
     * 1. Capture screen once
     * 2. Check ALL conditions (skipOnPass + regular) with same bitmap
     * 3. If ANY skipOnPass condition PASSES → return false (skip action immediately)
     * 4. Evaluate regular conditions with AND/OR logic
     * 5. If success → return true
     * 6. If fail and retries left → delay and retry
     * 
     * @param conditions List of conditions to evaluate
     * @param logicType How to combine results: AND (all must pass) or OR (any must pass)
     * @param retryCount Number of retries (0 = only initial attempt)
     * @param retryInterval Delay between retries in milliseconds
     * @param context Execution context for variable access
     * @param groupThresholdOverride Group-level threshold override (highest priority)
     */
    override suspend fun evaluateBatch(
        conditions: List<MacroCondition>,
        logicType: BatchLogicType,
        retryCount: Int,
        retryInterval: Long,
        context: ExecutionContext?,
        groupThresholdOverride: Float?
    ): Boolean {
        if (conditions.isEmpty()) return true

        // 1. Separate conditions by type
        val skipOnPassTemplates = mutableListOf<MacroCondition.TemplateVisible>()
        val skipOnPassTexts = mutableListOf<MacroCondition.TextVisible>()
        val skipOnPassColors = mutableListOf<MacroCondition.ColorVisible>()
        val regularColors = mutableListOf<MacroCondition.ColorVisible>()
        val skipOnPassVariables = mutableListOf<MacroCondition>() // CheckVariable or CompareVariables
        val regularTemplates = mutableListOf<MacroCondition.TemplateVisible>()
        val regularTexts = mutableListOf<MacroCondition.TextVisible>()
        val regularVariables = mutableListOf<MacroCondition>() // CheckVariable or CompareVariables
        val groupConditions = mutableListOf<MacroCondition>() // LogicOr, LogicAnd

        for (condition in conditions) {
            when (condition) {
                is MacroCondition.TemplateVisible -> {
                    if (condition.skipOnPass) {
                        skipOnPassTemplates.add(condition)
                    } else {
                        regularTemplates.add(condition)
                    }
                }
                is MacroCondition.TextVisible -> {
                    if (condition.skipOnPass) {
                        skipOnPassTexts.add(condition)
                    } else {
                        regularTexts.add(condition)
                    }
                }
                is MacroCondition.ColorVisible -> {
                    if (condition.skipOnPass) {
                        skipOnPassColors.add(condition)
                    } else {
                        regularColors.add(condition)
                    }
                }
                is MacroCondition.CheckVariable -> {
                    if (condition.skipOnPass) {
                        skipOnPassVariables.add(condition)
                    } else {
                        regularVariables.add(condition)
                    }
                }
                is MacroCondition.CompareVariables -> {
                    if (condition.skipOnPass) {
                        skipOnPassVariables.add(condition)
                    } else {
                        regularVariables.add(condition)
                    }
                }
                is MacroCondition.LogicOr, is MacroCondition.LogicAnd -> groupConditions.add(condition)
            }
        }

        Timber.d("Batch evaluate: ${skipOnPassTemplates.size} skipOnPass templates, ${skipOnPassTexts.size} skipOnPass texts, ${skipOnPassVariables.size} skipOnPass variables, ${regularTemplates.size} templates, ${regularTexts.size} texts, ${regularVariables.size} variables, ${groupConditions.size} groups | Logic: $logicType | Retry: $retryCount, ${retryInterval}ms")

        // If no conditions that need visual capture or retry
        val hasVisualConditions = skipOnPassTemplates.isNotEmpty() || skipOnPassTexts.isNotEmpty() ||
                                   regularTemplates.isNotEmpty() || regularTexts.isNotEmpty() ||
                                   skipOnPassColors.isNotEmpty() || regularColors.isNotEmpty()
        val hasVariableConditions = skipOnPassVariables.isNotEmpty() || regularVariables.isNotEmpty()
        
        if (!hasVisualConditions && groupConditions.isEmpty() && !hasVariableConditions) {
            return true // No conditions to check
        }

        // 2. Batch check with retry (all conditions checked inside loop so variables can change)
        val totalAttempts = 1 + retryCount

        for (attempt in 1..totalAttempts) {
            // Check for cancellation at start of each attempt
            coroutineContext.ensureActive()
            
            // 2a. Check skipOnPass variables FIRST (no capture needed)
            for (condition in skipOnPassVariables) {
                val result = evaluateVariableCondition(condition, context)
                val conditionDesc = getVariableConditionDescription(condition)
                Timber.d("SkipOnPass variable $conditionDesc: $result (attempt $attempt)")
                if (result) {
                    Timber.d("SkipOnPass triggered by variable condition (attempt $attempt)")
                    return false // Skip action
                }
            }

            // 2b. Evaluate regular variable conditions
            val variableResults = regularVariables.map { condition ->
                val result = evaluateVariableCondition(condition, context)
                val conditionDesc = getVariableConditionDescription(condition)
                Timber.d("Variable $conditionDesc: $result (attempt $attempt)")
                result
            }

            // If no visual conditions, just evaluate variables and groups
            if (!hasVisualConditions && groupConditions.isEmpty()) {
                val success = combineResults(variableResults, logicType)
                if (success) return true
                
                if (attempt < totalAttempts) {
                    Timber.d("Variable conditions not met, retrying in ${retryInterval}ms...")
                    delay(retryInterval)
                    continue
                }
                return false
            }

            // 2c. Capture screen for visual conditions
            val screenBitmap = screenCaptureClient.captureScreen()
            if (screenBitmap == null) {
                Timber.w("Batch condition failed: Could not capture screen (attempt $attempt/$totalAttempts)")
                if (attempt < totalAttempts) {
                    delay(retryInterval)
                    continue
                }
                // Last attempt failed to capture
                val allResults = variableResults +
                    List(skipOnPassTemplates.size + skipOnPassTexts.size + regularTemplates.size + regularTexts.size + regularColors.size) { false }
                return combineResults(allResults, logicType)
            }

            try {
                // 2d. Check skipOnPass visual conditions
                for (condition in skipOnPassTemplates) {
                    val result = evaluateTemplateWithBitmap(condition, screenBitmap, attempt, totalAttempts, groupThresholdOverride, context)
                    if (result) {
                        Timber.d("SkipOnPass triggered by template ${condition.templateId} (attempt $attempt)")
                        screenBitmap.recycle()
                        return false // Skip action
                    }
                }
                
                for (condition in skipOnPassTexts) {
                    val result = evaluateTextWithBitmap(condition, screenBitmap, context, skipOnPass = true)
                    if (result) {
                        Timber.d("SkipOnPass triggered by text '${condition.text}' (attempt $attempt)")
                        screenBitmap.recycle()
                        return false // Skip action
                    }
                }

                for (condition in skipOnPassColors) {
                    val result = evaluateColorWithBitmap(condition, screenBitmap, context, skipOnPass = true)
                    if (result) {
                        Timber.d("SkipOnPass triggered by color '${condition.colorHex}' (attempt $attempt)")
                        screenBitmap.recycle()
                        return false // Skip action
                    }
                }

                // 2e. Check regular visual conditions
                val templateResults = regularTemplates.map { condition ->
                    evaluateTemplateWithBitmap(condition, screenBitmap, attempt, totalAttempts, groupThresholdOverride, context)
                }

                val textResults = regularTexts.map { condition ->
                    evaluateTextWithBitmap(condition, screenBitmap, context, skipOnPass = false)
                }

                val colorResults = regularColors.map { condition ->
                    evaluateColorWithBitmap(condition, screenBitmap, context, skipOnPass = false)
                }

                // 2f. Recursively evaluate group conditions (they use their own retry from parent)
                val groupResults = groupConditions.map { condition ->
                    when (condition) {
                        is MacroCondition.LogicOr -> evaluateBatch(condition.conditions, BatchLogicType.OR, 0, retryInterval, context, groupThresholdOverride)
                        is MacroCondition.LogicAnd -> evaluateBatch(condition.conditions, BatchLogicType.AND, 0, retryInterval, context, groupThresholdOverride)
                        else -> evaluate(condition, context, groupThresholdOverride)
                    }
                }

                // 2g. Combine all results
                val allResults = variableResults + templateResults + textResults + colorResults + groupResults
                val success = combineResults(allResults, logicType)

                Timber.d("Batch attempt $attempt/$totalAttempts: variables=$variableResults, templates=$templateResults, texts=$textResults, groups=$groupResults, combined=$success")

                screenBitmap.recycle()

                if (success) {
                    return true
                }

                // Not successful, retry if attempts left
                if (attempt < totalAttempts) {
                    Timber.d("Batch conditions not met, retrying in ${retryInterval}ms...")
                    // Check cancellation before delay
                    coroutineContext.ensureActive()
                    delay(retryInterval)
                }

            } catch (e: Exception) {
                Timber.e(e, "Error in batch condition evaluation (attempt $attempt/$totalAttempts)")
                screenBitmap.recycle()
                if (attempt < totalAttempts) {
                    // Check cancellation before retry delay
                    coroutineContext.ensureActive()
                    delay(retryInterval)
                }
            }
        }

        Timber.w("Batch conditions failed after $totalAttempts attempts")
        return false
    }

    /**
     * Combine results based on logic type.
     */
    private fun combineResults(results: List<Boolean>, logicType: BatchLogicType): Boolean {
        return when (logicType) {
            BatchLogicType.AND -> results.all { it }
            BatchLogicType.OR -> results.any { it }
        }
    }

    /**
     * Evaluate a single template condition using an existing bitmap.
     * 
     * Threshold priority: groupThresholdOverride > condition.threshold > template.threshold
     * 
     * Caches successful match coordinates in ExecutionContext for TapOnTemplate reuse.
     */
    private suspend fun evaluateTemplateWithBitmap(
        condition: MacroCondition.TemplateVisible,
        screenBitmap: Bitmap,
        attempt: Int,
        totalAttempts: Int,
        groupThresholdOverride: Float? = null,
        execContext: ExecutionContext? = null
    ): Boolean {
        val template = templateRepository.getTemplateById(condition.templateId)
        if (template == null) {
            Timber.w("Template ${condition.templateId} not found")
            return false
        }

        // Debug: Show search region (Yellow/Dashed)
        debugOverlayHelper.showSearchRegion(condition.searchRegion, screenBitmap.width, screenBitmap.height)

        val templateBitmap = BitmapFactory.decodeFile(template.imagePath)
        if (templateBitmap == null) {
            Timber.w("Could not load template image for ${condition.templateId}")
            return false
        }

        try {
            // Scale ROI with cross-device support:
            // 1. If source screen dimensions available, scale from source device → current device → bitmap
            // 2. Otherwise, just scale from current screen → bitmap (legacy behavior)
            val scaledRoi = condition.searchRegion?.let { region ->
                ScreenSizeUtils.scaleRegionForDeviceToBitmap(
                    region = region,
                    sourceScreenWidth = execContext?.sourceScreenWidth,
                    sourceScreenHeight = execContext?.sourceScreenHeight,
                    bitmapWidth = screenBitmap.width,
                    bitmapHeight = screenBitmap.height,
                    context = context
                )
            }
            
            // Log scaling info for debugging
            if (condition.searchRegion != null) {
                Timber.d("ROI scaling: original=${condition.searchRegion}, scaled=$scaledRoi, " +
                    "sourceScreen=${execContext?.sourceScreenWidth}x${execContext?.sourceScreenHeight}, " +
                    "bitmap=${screenBitmap.width}x${screenBitmap.height}")
            }

            // Threshold priority: group override > condition > template
            val effectiveThreshold = groupThresholdOverride ?: condition.threshold ?: template.threshold

            val result = templateDetector.matchTemplate(
                sourceImage = screenBitmap,
                templateImage = templateBitmap,
                templateId = condition.templateId,
                threshold = effectiveThreshold,
                roi = scaledRoi
            )

            Timber.d("Template '${template.name}' | Threshold: $effectiveThreshold (group=${groupThresholdOverride}, condition=${condition.threshold}, template=${template.threshold}) | Found: ${result.found} | Confidence: ${result.confidence} | Attempt: $attempt/$totalAttempts")

            // Debug: Show match (Blue for Condition)
            if (result.found && result.boundingBox != null) {
                debugOverlayHelper.showMatch(
                    matchRect = result.boundingBox!!,
                    confidence = result.confidence,
                    screenBitmapWidth = screenBitmap.width,
                    screenBitmapHeight = screenBitmap.height,
                    isAction = false
                )
                
                // Cache the match coordinates for TapOnTemplate reuse (when redetect=false)
                // Scale back to CURRENT screen coordinates for action execution
                val screenSize = ScreenSizeUtils.getRealScreenSize(context)
                val scaleX = screenSize.x.toFloat() / screenBitmap.width
                val scaleY = screenSize.y.toFloat() / screenBitmap.height
                val screenCenterX = (result.centerX * scaleX).toInt()
                val screenCenterY = (result.centerY * scaleY).toInt()
                
                execContext?.cacheTemplateMatch(
                    templateId = condition.templateId,
                    centerX = screenCenterX,
                    centerY = screenCenterY,
                    confidence = result.confidence,
                    scale = result.scale
                )
                Timber.d("Cached template match for '${condition.templateId}' at ($screenCenterX, $screenCenterY)")
            }

            val isFound = if (condition.isInverted) !result.found else result.found

            val throttleKey = "tpl:${condition.templateId}:inv=${condition.isInverted}:skip=${condition.skipOnPass}"
            if (detectThrottle.shouldLog(throttleKey, isFound)) {
                DetectionDiagnostics.report(
                    DetectLogLines.conditionTemplate(
                        templateName = template.name,
                        templateId = condition.templateId,
                        result = isFound,
                        found = result.found,
                        confidence = result.confidence,
                        threshold = effectiveThreshold,
                        inverted = condition.isInverted,
                        skipOnPass = condition.skipOnPass,
                        scale = result.scale
                    )
                )
            }

            return isFound

        } finally {
            templateBitmap.recycle()
        }
    }

    /**
     * Evaluate a single text condition using an existing bitmap.
     */
    private suspend fun evaluateTextWithBitmap(
        condition: MacroCondition.TextVisible,
        screenBitmap: Bitmap,
        execContext: ExecutionContext? = null,
        skipOnPass: Boolean = false
    ): Boolean {
        // Scale region with cross-device support
        val scaledRegion = condition.searchRegion?.let { region ->
            ScreenSizeUtils.scaleRegionForDeviceToBitmap(
                region = region,
                sourceScreenWidth = execContext?.sourceScreenWidth,
                sourceScreenHeight = execContext?.sourceScreenHeight,
                bitmapWidth = screenBitmap.width,
                bitmapHeight = screenBitmap.height,
                context = context
            )
        }

        val results = visionRepository.findText(
            bitmap = screenBitmap,
            text = condition.text,
            options = TextSearchOptions(
                caseSensitive = condition.isCaseSensitive,
                ignoreDiacritics = condition.ignoreDiacritics
            ),
            region = scaledRegion
        )

        val isVisible = results.isNotEmpty()
        val finalResult = if (condition.isInverted) !isVisible else isVisible

        Timber.d("Text '${condition.text}' | Found: $isVisible | Inverted: ${condition.isInverted} | Result: $finalResult")

        val throttleKey = "txt:${condition.text}:inv=${condition.isInverted}:skip=$skipOnPass"
        if (detectThrottle.shouldLog(throttleKey, finalResult)) {
            DetectionDiagnostics.report(
                DetectLogLines.conditionText(
                    text = condition.text,
                    result = finalResult,
                    found = isVisible,
                    inverted = condition.isInverted,
                    skipOnPass = skipOnPass
                )
            )
        }

        return finalResult
    }

    /**
     * Evaluate a ColorVisible condition against an existing bitmap, using
     * the pure [hieu9779.automate.core.domain.util.ColorMatching] scan.
     * Only the (scaled) search region's pixels are read from the bitmap.
     */
    private fun evaluateColorWithBitmap(
        condition: MacroCondition.ColorVisible,
        screenBitmap: Bitmap,
        execContext: ExecutionContext? = null,
        skipOnPass: Boolean = false
    ): Boolean {
        val target = hieu9779.automate.core.domain.util.ColorMatching.parseHexColor(condition.colorHex)
        if (target == null) {
            Timber.w("ColorVisible: invalid color hex '${condition.colorHex}'")
            return false
        }
        val scaledRegion = condition.searchRegion?.let { region ->
            ScreenSizeUtils.scaleRegionForDeviceToBitmap(
                region = region,
                sourceScreenWidth = execContext?.sourceScreenWidth,
                sourceScreenHeight = execContext?.sourceScreenHeight,
                bitmapWidth = screenBitmap.width,
                bitmapHeight = screenBitmap.height,
                context = context
            )
        }
        val x0 = (scaledRegion?.x ?: 0).coerceIn(0, screenBitmap.width - 1)
        val y0 = (scaledRegion?.y ?: 0).coerceIn(0, screenBitmap.height - 1)
        val w = if (scaledRegion == null) screenBitmap.width else scaledRegion.width.coerceIn(1, screenBitmap.width - x0)
        val h = if (scaledRegion == null) screenBitmap.height else scaledRegion.height.coerceIn(1, screenBitmap.height - y0)
        val pixels = IntArray(w * h)
        screenBitmap.getPixels(pixels, 0, w, x0, y0, w, h)
        val match = hieu9779.automate.core.domain.util.ColorMatching.findFirstMatch(
            pixels = pixels,
            width = w,
            height = h,
            target = target,
            tolerance = condition.tolerance,
            region = null
        )
        val found = match != null
        val result = if (condition.isInverted) !found else found
        Timber.d("Color '${condition.colorHex}' tol=${condition.tolerance} | Found: $found | Inverted: ${condition.isInverted} | Result: $result")

        val throttleKey = "clr:${condition.colorHex}:inv=${condition.isInverted}:skip=$skipOnPass"
        if (detectThrottle.shouldLog(throttleKey, result)) {
            // Match coords are in the cropped bitmap space; scale to screen space.
            val screenSize = ScreenSizeUtils.getRealScreenSize(context)
            val matchX = match?.let { (it.x + x0) * screenSize.x / screenBitmap.width }
            val matchY = match?.let { (it.y + y0) * screenSize.y / screenBitmap.height }
            DetectionDiagnostics.report(
                DetectLogLines.conditionColor(
                    colorHex = condition.colorHex,
                    result = result,
                    found = found,
                    x = matchX,
                    y = matchY,
                    tolerance = condition.tolerance,
                    inverted = condition.isInverted,
                    skipOnPass = skipOnPass
                )
            )
        }

        return result
    }

    /**
     * Evaluate a variable check condition.
     */
    private fun evaluateCheckVariable(condition: MacroCondition.CheckVariable, context: ExecutionContext?): Boolean {
        if (context == null) return false

        val variableValue = context.getVariable(condition.variableName) ?: return false
        val variableType = context.getVariableType(condition.variableName) ?: return false

        return try {
            when (variableType) {
                VariableType.STRING -> {
                    val target = condition.targetValue
                    val current = variableValue.toString()
                    when (condition.operator) {
                        VariableOperator.EQUALS -> current == target
                        VariableOperator.NOT_EQUALS -> current != target
                        else -> false // String only supports EQ/NEQ
                    }
                }
                VariableType.NUMBER -> {
                    val target = condition.targetValue.toDoubleOrNull() ?: 0.0
                    val current = (variableValue as? Number)?.toDouble() ?: 0.0
                    when (condition.operator) {
                        VariableOperator.EQUALS -> current == target
                        VariableOperator.NOT_EQUALS -> current != target
                        VariableOperator.GREATER_THAN -> current > target
                        VariableOperator.LESS_THAN -> current < target
                        VariableOperator.GREATER_THAN_OR_EQUALS -> current >= target
                        VariableOperator.LESS_THAN_OR_EQUALS -> current <= target
                    }
                }
                VariableType.BOOLEAN -> {
                    val target = condition.targetValue.toBoolean()
                    val current = (variableValue as? Boolean) ?: false
                    when (condition.operator) {
                        VariableOperator.EQUALS -> current == target
                        VariableOperator.NOT_EQUALS -> current != target
                        else -> false
                    }
                }
                VariableType.DROPDOWN -> {
                    val target = condition.targetValue
                    val current = variableValue.toString()
                    when (condition.operator) {
                        VariableOperator.EQUALS -> current == target
                        VariableOperator.NOT_EQUALS -> current != target
                        else -> false // Dropdown only supports EQ/NEQ
                    }
                }
                VariableType.COORDINATE -> {
                    // Support EQUALS/NOT_EQUALS with "EMPTY" or "NOT_EMPTY"
                    val coordinate = variableValue as? Coordinate ?: Coordinate.EMPTY
                    val targetIsEmpty = condition.targetValue.equals("EMPTY", ignoreCase = true)
                    val currentIsEmpty = coordinate.isEmpty()
                    
                    when (condition.operator) {
                        VariableOperator.EQUALS -> {
                            if (targetIsEmpty) currentIsEmpty else !currentIsEmpty
                        }
                        VariableOperator.NOT_EQUALS -> {
                            if (targetIsEmpty) !currentIsEmpty else currentIsEmpty
                        }
                        else -> false // COORDINATE only supports EQ/NEQ
                    }
                }
                VariableType.TABLE -> {
                    // TABLE variables use EQUALS/NOT_EQUALS with row count comparison
                    val target = condition.targetValue
                    val current = variableValue.toString()
                    when (condition.operator) {
                        VariableOperator.EQUALS -> current == target
                        VariableOperator.NOT_EQUALS -> current != target
                        else -> false
                    }
                }
                VariableType.OBJECT -> {
                    // OBJECT compares JSON string (case-sensitive). EMPTY/NOT_EMPTY supported via target="".
                    val target = condition.targetValue
                    val current = variableValue.toString()
                    when (condition.operator) {
                        VariableOperator.EQUALS -> current == target
                        VariableOperator.NOT_EQUALS -> current != target
                        else -> false
                    }
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Error evaluating variable check")
            false
        }
    }
    
    /**
     * Evaluate a variable comparison condition (comparing two variables).
     */
    private fun evaluateCompareVariables(condition: MacroCondition.CompareVariables, context: ExecutionContext?): Boolean {
        if (context == null) return false

        val leftValue = context.getVariable(condition.leftVariable) ?: return false
        val rightValue = context.getVariable(condition.rightVariable) ?: return false
        val leftType = context.getVariableType(condition.leftVariable) ?: return false
        val rightType = context.getVariableType(condition.rightVariable) ?: return false
        
        // Types must match
        if (leftType != rightType) {
            Timber.w("CompareVariables type mismatch: ${condition.leftVariable}($leftType) vs ${condition.rightVariable}($rightType)")
            return false
        }

        return try {
            when (leftType) {
                VariableType.STRING -> {
                    val left = leftValue.toString()
                    val right = rightValue.toString()
                    when (condition.operator) {
                        VariableOperator.EQUALS -> left == right
                        VariableOperator.NOT_EQUALS -> left != right
                        else -> false // String only supports EQ/NEQ
                    }
                }
                VariableType.NUMBER -> {
                    val left = (leftValue as? Number)?.toDouble() ?: 0.0
                    val right = (rightValue as? Number)?.toDouble() ?: 0.0
                    when (condition.operator) {
                        VariableOperator.EQUALS -> left == right
                        VariableOperator.NOT_EQUALS -> left != right
                        VariableOperator.GREATER_THAN -> left > right
                        VariableOperator.LESS_THAN -> left < right
                        VariableOperator.GREATER_THAN_OR_EQUALS -> left >= right
                        VariableOperator.LESS_THAN_OR_EQUALS -> left <= right
                    }
                }
                VariableType.BOOLEAN -> {
                    val left = (leftValue as? Boolean) ?: false
                    val right = (rightValue as? Boolean) ?: false
                    when (condition.operator) {
                        VariableOperator.EQUALS -> left == right
                        VariableOperator.NOT_EQUALS -> left != right
                        else -> false
                    }
                }
                VariableType.DROPDOWN -> {
                    val left = leftValue.toString()
                    val right = rightValue.toString()
                    when (condition.operator) {
                        VariableOperator.EQUALS -> left == right
                        VariableOperator.NOT_EQUALS -> left != right
                        else -> false // Dropdown only supports EQ/NEQ
                    }
                }
                VariableType.COORDINATE -> {
                    val leftCoord = leftValue as? Coordinate ?: Coordinate.EMPTY
                    val rightCoord = rightValue as? Coordinate ?: Coordinate.EMPTY
                    
                    when (condition.operator) {
                        VariableOperator.EQUALS -> leftCoord == rightCoord
                        VariableOperator.NOT_EQUALS -> leftCoord != rightCoord
                        else -> false // COORDINATE only supports EQ/NEQ
                    }
                }
                VariableType.TABLE -> {
                    // TABLE comparison - compare string representation
                    val left = leftValue.toString()
                    val right = rightValue.toString()
                    when (condition.operator) {
                        VariableOperator.EQUALS -> left == right
                        VariableOperator.NOT_EQUALS -> left != right
                        else -> false
                    }
                }
                VariableType.OBJECT -> {
                    // OBJECT comparison - compare JSON string representation
                    val left = leftValue.toString()
                    val right = rightValue.toString()
                    when (condition.operator) {
                        VariableOperator.EQUALS -> left == right
                        VariableOperator.NOT_EQUALS -> left != right
                        else -> false
                    }
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Error evaluating variable comparison")
            false
        }
    }
    
    /**
     * Evaluate a variable condition (either CheckVariable or CompareVariables).
     */
    private fun evaluateVariableCondition(condition: MacroCondition, context: ExecutionContext?): Boolean {
        return when (condition) {
            is MacroCondition.CheckVariable -> evaluateCheckVariable(condition, context)
            is MacroCondition.CompareVariables -> evaluateCompareVariables(condition, context)
            else -> false
        }
    }
    
    /**
     * Get a description string for a variable condition for logging.
     */
    private fun getVariableConditionDescription(condition: MacroCondition): String {
        return when (condition) {
            is MacroCondition.CheckVariable -> "'${condition.variableName}' ${condition.operator} '${condition.targetValue}'"
            is MacroCondition.CompareVariables -> "'${condition.leftVariable}' ${condition.operator} '${condition.rightVariable}'"
            else -> "unknown"
        }
    }
}
