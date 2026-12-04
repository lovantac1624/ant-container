package hieu9779.automate.feature.execution

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import hieu9779.automate.core.detection.detector.TemplateDetector
import hieu9779.automate.core.domain.debug.DebugStateManager
import hieu9779.automate.core.domain.error.ErrorHandler
import hieu9779.automate.core.domain.executor.ActionExecutor
import hieu9779.automate.core.domain.executor.ConditionEvaluator
import hieu9779.automate.core.domain.executor.ExecutionContext
import hieu9779.automate.core.domain.executor.GestureDispatcher
import hieu9779.automate.core.domain.executor.HttpClient
import hieu9779.automate.core.domain.executor.HttpExecRequest
import hieu9779.automate.core.domain.executor.HttpExecResponse
import hieu9779.automate.core.domain.model.ActionResult
import hieu9779.automate.core.domain.model.Coordinate
import hieu9779.automate.core.domain.model.ExecutionRecord
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.MatchResult
import hieu9779.automate.core.domain.model.PressKey
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.Template
import hieu9779.automate.core.domain.model.TextMatchResult
import hieu9779.automate.core.domain.model.TextSearchOptions
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.core.domain.repository.ExecutionRecordRepository
import hieu9779.automate.core.domain.repository.MacroRepository
import hieu9779.automate.core.domain.repository.ScreenshotProvider
import hieu9779.automate.core.domain.repository.TemplateRepository
import hieu9779.automate.core.domain.repository.VisionRepository
import hieu9779.automate.core.domain.util.ColorMatching
import hieu9779.automate.feature.execution.debug.DebugOverlayHelper
import hieu9779.automate.feature.execution.engine.ExecutionMonitorCoordinator
import hieu9779.automate.feature.execution.engine.LabelResolver
import hieu9779.automate.feature.execution.engine.MacroExecutionEngine
import hieu9779.automate.feature.execution.executor.GestureActionExecutor
import hieu9779.automate.feature.execution.executor.ScreenCaptureClient
import hieu9779.automate.core.domain.monitor.AccessibilityServiceMonitor
import hieu9779.automate.core.domain.monitor.MemoryMonitor
import hieu9779.automate.core.domain.monitor.OrientationChangeDetector
import hieu9779.automate.core.domain.monitor.ScreenStateMonitor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Tests for the second-wave action pack: LongPress, DoubleTap, TypeText,
 * PressKey, LaunchApp, FindColor + ColorVisible, Label/GoTo.
 */
class NewActionPackTest {

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    // ---------- Serialization round-trip ----------

    @Test
    fun newActions_serializationRoundTrip() {
        val actions: List<MacroAction> = listOf(
            MacroAction.LongPress(x = 10, y = 20, durationMs = 900),
            MacroAction.LongPress(coordinateVariable = "found", durationMs = 600),
            MacroAction.DoubleTap(x = 1, y = 2, intervalMs = 150),
            MacroAction.TypeText(text = "Hello \${name}"),
            MacroAction.PressKeyAction(key = PressKey.HOME),
            MacroAction.PressKeyAction(key = PressKey.VOLUME_DOWN),
            MacroAction.LaunchApp(packageName = "com.example.game", waitTimeoutMs = 3000),
            MacroAction.FindColor(colorHex = "#FF8800", variableName = "pos", tolerance = 24),
            MacroAction.Label(name = "retry"),
            MacroAction.GoTo(label = "retry")
        )
        for (action in actions) {
            val encoded = json.encodeToString<MacroAction>(action)
            val decoded = json.decodeFromString<MacroAction>(encoded)
            assertEquals(action, decoded)
        }
        // Snake-case serial names follow the existing convention.
        assertTrue(json.encodeToString<MacroAction>(MacroAction.LongPress()).contains("long_press"))
        assertTrue(json.encodeToString<MacroAction>(MacroAction.DoubleTap()).contains("double_tap"))
        assertTrue(json.encodeToString<MacroAction>(MacroAction.TypeText()).contains("type_text"))
        assertTrue(json.encodeToString<MacroAction>(MacroAction.PressKeyAction()).contains("press_key"))
        assertTrue(json.encodeToString<MacroAction>(MacroAction.LaunchApp()).contains("launch_app"))
        assertTrue(json.encodeToString<MacroAction>(MacroAction.FindColor(variableName = "v")).contains("find_color"))
        assertTrue(json.encodeToString<MacroAction>(MacroAction.GoTo()).contains("goto"))
    }

    @Test
    fun colorVisibleCondition_serializationRoundTrip() {
        val condition: MacroCondition = MacroCondition.ColorVisible(
            colorHex = "#00FF00", tolerance = 8, isInverted = true, skipOnPass = true,
            searchRegion = Region(1, 2, 30, 40)
        )
        val encoded = json.encodeToString<MacroCondition>(condition)
        assertTrue(encoded.contains("color_visible"))
        assertEquals(condition, json.decodeFromString<MacroCondition>(encoded))
    }

    // ---------- ColorMatching (pure logic behind FindColor/ColorVisible) ----------

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun findColor_matchesWithinTolerance_andReturnsFirstInReadingOrder() {
        // 4x3 image, target ~ (200, 30, 30); a near-match at (3,0) and an
        // exact match later at (1,2) — reading order must win.
        val width = 4
        val height = 3
        val pixels = IntArray(width * height) { argb(0, 0, 0) }
        pixels[0 * width + 3] = argb(195, 35, 28) // within tolerance 10
        pixels[2 * width + 1] = argb(200, 30, 30) // exact, but later
        val target = ColorMatching.parseHexColor("#C81E1E")!!
        val found = ColorMatching.findFirstMatch(pixels, width, height, target, tolerance = 10)
        assertEquals(Coordinate(3, 0), found)
    }

    @Test
    fun findColor_noMatchBeyondTolerance_returnsNull() {
        val pixels = IntArray(4) { argb(100, 100, 100) }
        val target = ColorMatching.parseHexColor("#FFFFFF")!!
        assertNull(ColorMatching.findFirstMatch(pixels, 2, 2, target, tolerance = 16))
        // Same pixels DO match with a wide enough tolerance.
        assertEquals(
            Coordinate(0, 0),
            ColorMatching.findFirstMatch(pixels, 2, 2, target, tolerance = 200)
        )
    }

    @Test
    fun findColor_respectsSearchRegion() {
        val width = 4
        val height = 4
        val pixels = IntArray(width * height) { argb(0, 0, 0) }
        pixels[0] = argb(255, 0, 0) // match at (0,0), outside the region below
        val target = ColorMatching.parseHexColor("FF0000")!!
        assertNull(
            ColorMatching.findFirstMatch(
                pixels, width, height, target, tolerance = 0,
                region = Region(x = 2, y = 2, width = 2, height = 2)
            )
        )
        assertEquals(
            Coordinate(0, 0),
            ColorMatching.findFirstMatch(pixels, width, height, target, tolerance = 0)
        )
    }

    @Test
    fun parseHexColor_variants() {
        assertEquals(Triple(255, 136, 0), ColorMatching.parseHexColor("#FF8800"))
        assertEquals(Triple(255, 136, 0), ColorMatching.parseHexColor("FF8800"))
        assertEquals(Triple(255, 136, 0), ColorMatching.parseHexColor("#80FF8800"))
        assertNull(ColorMatching.parseHexColor("#XYZ"))
        assertNull(ColorMatching.parseHexColor(""))
    }

    // ---------- LabelResolver ----------

    @Test
    fun labelResolver_hitAndMiss() {
        val actions = listOf(
            MacroAction.Wait(durationMs = 1),
            MacroAction.Label(name = "start"),
            MacroAction.Wait(durationMs = 1),
            MacroAction.Label(name = "end")
        )
        assertEquals(1, LabelResolver.findLabelIndex(actions, "start"))
        assertEquals(3, LabelResolver.findLabelIndex(actions, " end "))
        assertEquals(-1, LabelResolver.findLabelIndex(actions, "missing"))
        assertEquals(-1, LabelResolver.findLabelIndex(actions, ""))
    }

    // ---------- Engine: GoTo / Label ----------

    private val fakeContext: Context = object : ContextWrapper(null) {}

    private class FakeMacroRepository(private val macros: Map<String, Macro>) : MacroRepository {
        override fun getAllMacros(): Flow<List<Macro>> = flowOf(macros.values.toList())
        override fun getMacrosByGroupId(groupId: String): Flow<List<Macro>> = flowOf(emptyList())
        override suspend fun getMacroById(id: String): Macro? = macros[id]
        override suspend fun getMacroCount(): Int = macros.size
        override suspend fun getMacroCountByGroup(groupId: String): Int = 0
        override suspend fun insertMacro(macro: Macro) = Unit
        override suspend fun updateMacro(macro: Macro) = Unit
        override suspend fun deleteMacro(macro: Macro) = Unit
        override suspend fun deleteByGroupId(groupId: String) = Unit
        override suspend fun updateTableNextRow(macroId: String, variableName: String, nextRow: Int) = Unit
    }

    private class FakeRecordRepository : ExecutionRecordRepository {
        override suspend fun insertRecord(record: ExecutionRecord) = Unit
        override fun getAllRecords(): Flow<List<ExecutionRecord>> = flowOf(emptyList())
        override suspend fun getRecordById(recordId: String): ExecutionRecord? = null
        override fun getRecordsByMacroId(macroId: String): Flow<List<ExecutionRecord>> = flowOf(emptyList())
        override suspend fun deleteRecordsBefore(beforeTimestamp: Long): Int = 0
        override suspend fun deleteRecord(recordId: String) = Unit
        override suspend fun getRecordCount(): Int = 0
    }

    private object FakeConditionEvaluator : ConditionEvaluator {
        override suspend fun evaluate(
            condition: MacroCondition,
            context: ExecutionContext?,
            groupThresholdOverride: Float?
        ): Boolean = true

        override suspend fun evaluateBatch(
            conditions: List<MacroCondition>,
            logicType: hieu9779.automate.core.domain.executor.BatchLogicType,
            retryCount: Int,
            retryInterval: Long,
            context: ExecutionContext?,
            groupThresholdOverride: Float?
        ): Boolean = true
    }

    private fun fakeCoordinator(): ExecutionMonitorCoordinator {
        val accessibility = object : AccessibilityServiceMonitor {
            override fun monitorServiceStatus(intervalMs: Long): Flow<Boolean> = flowOf(true)
            override suspend fun waitForReconnection(timeoutMs: Long): Boolean = true
        }
        val orientation = object : OrientationChangeDetector {
            override fun observeOrientationChanges(): Flow<Int> = emptyFlow()
            override fun getCurrentOrientation(): Int = 0
            override fun isPortrait(): Boolean = true
            override fun isLandscape(): Boolean = false
        }
        val screen = object : ScreenStateMonitor {
            override fun observeScreenState(): Flow<ScreenStateMonitor.ScreenState> =
                flowOf(ScreenStateMonitor.ScreenState.On)
        }
        val memory = object : MemoryMonitor {
            override fun monitorMemory(intervalMs: Long): Flow<MemoryMonitor.MemoryStatus> = emptyFlow()
            override fun isLowMemory(): Boolean = false
        }
        return ExecutionMonitorCoordinator(
            accessibilityServiceMonitor = accessibility,
            orientationChangeDetector = orientation,
            screenStateMonitor = screen,
            memoryMonitor = memory,
            errorHandler = ErrorHandler(),
            errorNotificationManager = null,
            executionFailureLogger = null,
            screenshotProvider = null,
            analyticsTracker = null
        )
    }

    /** Records the text of every TypeText action that reaches the executor. */
    private class RecordingExecutor(val seen: CopyOnWriteArrayList<String>) : ActionExecutor {
        override suspend fun executeAction(
            action: MacroAction,
            context: ExecutionContext?,
            groupThresholdOverride: Float?,
            extraPostDelay: Long
        ): ActionResult {
            if (action is MacroAction.TypeText) seen.add(action.text)
            return ActionResult.Success(action, 0)
        }
    }

    private fun engineFor(macro: Macro, executor: ActionExecutor): MacroExecutionEngine {
        val repository = FakeMacroRepository(mapOf(macro.id to macro))
        return MacroExecutionEngine(
            context = fakeContext,
            actionExecutor = executor,
            macroRepository = repository,
            executionRecordRepository = FakeRecordRepository(),
            monitorCoordinator = fakeCoordinator(),
            conditionEvaluator = FakeConditionEvaluator
        )
    }

    private fun macro(id: String, actions: List<MacroAction>) = Macro(
        id = id,
        name = id,
        actions = actions.map {
            // Zero out delays so tests run instantly.
            when (it) {
                is MacroAction.TypeText -> it.copy(delay = 0, postDelay = 0)
                is MacroAction.Label -> it.copy(delay = 0, postDelay = 0)
                is MacroAction.GoTo -> it.copy(delay = 0, postDelay = 0)
                else -> it
            }
        },
        isEnabled = true,
        createdAt = 0,
        updatedAt = 0
    )

    @Test
    fun goto_skipsActionsBetweenJumpAndLabel() = runBlocking {
        val seen = CopyOnWriteArrayList<String>()
        val macro = macro(
            "goto-hit",
            listOf(
                MacroAction.TypeText(text = "first"),
                MacroAction.GoTo(label = "end"),
                MacroAction.TypeText(text = "skipped"),
                MacroAction.Label(name = "end"),
                MacroAction.TypeText(text = "last")
            )
        )
        val result = engineFor(macro, RecordingExecutor(seen)).executeMacro(macro.id)
        assertTrue("goto macro should succeed: ${result.errorMessage}", result.success)
        assertEquals(listOf("first", "last"), seen.toList())
    }

    @Test
    fun goto_missingLabel_failsExecution() = runBlocking {
        val seen = CopyOnWriteArrayList<String>()
        val macro = macro(
            "goto-miss",
            listOf(
                MacroAction.GoTo(label = "nowhere"),
                MacroAction.TypeText(text = "never")
            )
        )
        val result = engineFor(macro, RecordingExecutor(seen)).executeMacro(macro.id)
        assertTrue("missing label must fail the run (stopOnError default)", !result.success)
        assertTrue(seen.isEmpty())
    }

    // ---------- Gesture executor: TypeText interpolation, LongPress, DoubleTap, PressKey ----------

    private class FakeGestureDispatcher : GestureDispatcher {
        val taps = CopyOnWriteArrayList<Triple<Int, Int, Long>>()
        val pasted = CopyOnWriteArrayList<String>()
        val keys = CopyOnWriteArrayList<PressKey>()
        var backCount = 0
        override suspend fun isAvailable(): Boolean = true
        override suspend fun tap(x: Int, y: Int, durationMs: Long): Boolean {
            taps.add(Triple(x, y, durationMs))
            return true
        }
        override suspend fun swipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long): Boolean = true
        override suspend fun back(): Boolean {
            backCount++
            return true
        }
        override suspend fun swipePath(waypoints: List<Pair<Int, Int>>, durationMs: Long): Boolean = true
        override suspend fun pasteFromClipboard(text: String): Boolean {
            pasted.add(text)
            return true
        }
        override suspend fun pressKey(key: PressKey): Boolean {
            keys.add(key)
            return true
        }
    }

    private object FakeTemplateDetector : TemplateDetector {
        override suspend fun matchTemplate(
            sourceImage: Bitmap,
            templateImage: Bitmap,
            templateId: String?,
            threshold: Float,
            roi: Region?
        ): hieu9779.automate.core.detection.model.MatchResult = throw NotImplementedError()

        override suspend fun matchAllTemplates(
            sourceImage: Bitmap,
            templateImage: Bitmap,
            templateId: String?,
            threshold: Float,
            roi: Region?,
            maxResults: Int,
            minDistance: Int
        ): List<hieu9779.automate.core.detection.model.MatchResult> = throw NotImplementedError()
    }

    private object FakeTemplateRepository : TemplateRepository {
        override fun getAllTemplates(): Flow<List<Template>> = flowOf(emptyList())
        override suspend fun getTemplateById(id: String): Template? = null
        override suspend fun getTemplateCount(): Int = 0
        override fun searchTemplates(query: String): Flow<List<Template>> = flowOf(emptyList())
        override fun getTemplatesByGroup(groupId: String): Flow<List<Template>> = flowOf(emptyList())
        override fun getUngroupedTemplates(): Flow<List<Template>> = flowOf(emptyList())
        override suspend fun insertTemplate(template: Template) = Unit
        override suspend fun deleteTemplate(template: Template) = Unit
        override suspend fun deleteByGroupId(groupId: String) = Unit
    }

    private object FakeVisionRepository : VisionRepository {
        override suspend fun findTemplate(
            screenshotProvider: ScreenshotProvider,
            templateProvider: ScreenshotProvider,
            threshold: Float
        ): List<MatchResult> = emptyList()

        override suspend fun findText(
            screenshotProvider: ScreenshotProvider,
            text: String,
            options: TextSearchOptions,
            region: Region?
        ): List<TextMatchResult> = emptyList()

        override suspend fun findText(
            bitmap: Bitmap,
            text: String,
            options: TextSearchOptions,
            region: Region?
        ): List<TextMatchResult> = emptyList()

        override suspend fun readText(screenshotProvider: ScreenshotProvider, region: Region?): String = ""
        override suspend fun readText(bitmap: Bitmap, region: Region?): String = ""
    }

    private object FakeHttpClient : HttpClient {
        override suspend fun execute(request: HttpExecRequest): HttpExecResponse =
            HttpExecResponse(statusCode = 200, body = "", headers = emptyMap(), durationMs = 0)
    }

    private object FakeScreenCaptureClient : ScreenCaptureClient {
        override suspend fun captureScreen(): Bitmap? = null
    }

    private object FakeDebugStateManager : DebugStateManager {
        override val isDebugModeEnabled = MutableStateFlow(false)
        override fun setDebugMode(enabled: Boolean) = Unit
    }

    private fun gestureExecutor(dispatcher: FakeGestureDispatcher): GestureActionExecutor {
        return GestureActionExecutor(
            context = fakeContext,
            gestureDispatcher = dispatcher,
            templateDetector = FakeTemplateDetector,
            templateRepository = FakeTemplateRepository,
            screenCaptureClient = FakeScreenCaptureClient,
            debugOverlayHelper = DebugOverlayHelper(fakeContext, FakeDebugStateManager),
            visionRepository = FakeVisionRepository,
            httpClient = FakeHttpClient
        )
    }

    @Test
    fun typeText_interpolatesVariablesBeforeTyping() = runBlocking {
        val dispatcher = FakeGestureDispatcher()
        val executor = gestureExecutor(dispatcher)
        val context = ExecutionContext(
            initialVariables = listOf(
                MacroVariable(name = "name", type = VariableType.STRING, initialValue = "Joshua"),
                MacroVariable(name = "count", type = VariableType.NUMBER, initialValue = "3")
            )
        )
        val result = executor.executeAction(
            MacroAction.TypeText(text = "Hello \${name}, x\${count}", delay = 0, postDelay = 0),
            context
        )
        assertTrue("TypeText should succeed: $result", result is ActionResult.Success)
        assertEquals(listOf("Hello Joshua, x3"), dispatcher.pasted.toList())
    }

    @Test
    fun longPress_usesHeldTap_andDoubleTap_tapsTwice() = runBlocking {
        val dispatcher = FakeGestureDispatcher()
        val executor = gestureExecutor(dispatcher)
        val context = ExecutionContext(
            initialVariables = listOf(
                MacroVariable(name = "pos", type = VariableType.COORDINATE, initialValue = "111,222")
            )
        )
        val longPress = executor.executeAction(
            MacroAction.LongPress(coordinateVariable = "pos", durationMs = 900, delay = 0, postDelay = 0),
            context
        )
        assertTrue(longPress is ActionResult.Success)
        assertEquals(listOf(Triple(111, 222, 900L)), dispatcher.taps.toList())

        val doubleTap = executor.executeAction(
            MacroAction.DoubleTap(x = 5, y = 6, intervalMs = 1, delay = 0, postDelay = 0),
            context
        )
        assertTrue(doubleTap is ActionResult.Success)
        // Two additional default-duration taps at the fixed point.
        assertEquals(3, dispatcher.taps.size)
        assertEquals(Triple(5, 6, 50L), dispatcher.taps[1])
        assertEquals(Triple(5, 6, 50L), dispatcher.taps[2])
    }

    @Test
    fun pressKey_dispatchesThroughGestureDispatcher() = runBlocking {
        val dispatcher = FakeGestureDispatcher()
        val executor = gestureExecutor(dispatcher)
        val result = executor.executeAction(
            MacroAction.PressKeyAction(key = PressKey.ENTER, delay = 0, postDelay = 0),
            ExecutionContext(initialVariables = emptyList())
        )
        assertTrue(result is ActionResult.Success)
        assertEquals(listOf(PressKey.ENTER), dispatcher.keys.toList())
    }
}
