package hieu9779.automate.feature.execution

import android.content.Context
import android.content.ContextWrapper
import hieu9779.automate.core.domain.error.ErrorHandler
import hieu9779.automate.core.domain.executor.ActionExecutor
import hieu9779.automate.core.domain.executor.ConditionEvaluator
import hieu9779.automate.core.domain.executor.ExecutionContext
import hieu9779.automate.core.domain.executor.RegionBinding
import hieu9779.automate.core.domain.model.ActionResult
import hieu9779.automate.core.domain.model.ExecutionRecord
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.monitor.AccessibilityServiceMonitor
import hieu9779.automate.core.domain.monitor.MemoryMonitor
import hieu9779.automate.core.domain.monitor.OrientationChangeDetector
import hieu9779.automate.core.domain.monitor.ScreenStateMonitor
import hieu9779.automate.core.domain.repository.ExecutionRecordRepository
import hieu9779.automate.core.domain.repository.MacroRepository
import hieu9779.automate.feature.execution.engine.ExecutionMonitorCoordinator
import hieu9779.automate.feature.execution.engine.MacroExecutionEngine
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Multi-instance engine isolation: two engines bound to DIFFERENT regions
 * run DIFFERENT macros at the same time. Before the upgrade the engine was
 * a Koin single and the second executeMacro() call threw
 * "execution in progress"; here each engine is an independent instance.
 */
class MultiInstanceEngineTest {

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
        val inserted = CopyOnWriteArrayList<ExecutionRecord>()
        override suspend fun insertRecord(record: ExecutionRecord) {
            inserted.add(record)
        }

        override fun getAllRecords(): Flow<List<ExecutionRecord>> = flowOf(inserted.toList())
        override suspend fun getRecordById(recordId: String): ExecutionRecord? = null
        override fun getRecordsByMacroId(macroId: String): Flow<List<ExecutionRecord>> =
            flowOf(inserted.filter { it.macroId == macroId })

        override suspend fun deleteRecordsBefore(beforeTimestamp: Long): Int = 0
        override suspend fun deleteRecord(recordId: String) = Unit
        override suspend fun getRecordCount(): Int = inserted.size
    }

    /** Records, per executed action, the ExecutionContext region and the coroutine RegionBinding. */
    private class RecordingExecutor(
        val seen: CopyOnWriteArrayList<Triple<Int?, Int?, String>>
    ) : ActionExecutor {
        override suspend fun executeAction(
            action: MacroAction,
            context: ExecutionContext?,
            groupThresholdOverride: Float?,
            extraPostDelay: Long
        ): ActionResult {
            // Force overlap between the two concurrent executions.
            delay(150)
            seen.add(Triple(context?.regionId, RegionBinding.current(), action::class.simpleName ?: "?"))
            return ActionResult.Success(action, 0)
        }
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

    private fun macro(id: String, name: String) = Macro(
        id = id,
        name = name,
        actions = listOf(MacroAction.Wait(durationMs = 10, delay = 0, postDelay = 0)),
        isEnabled = true,
        createdAt = 0,
        updatedAt = 0
    )

    private fun engine(
        regionId: Int,
        repository: MacroRepository,
        records: ExecutionRecordRepository,
        executor: ActionExecutor
    ) = MacroExecutionEngine(
        context = fakeContext,
        actionExecutor = executor,
        macroRepository = repository,
        executionRecordRepository = records,
        monitorCoordinator = fakeCoordinator(),
        conditionEvaluator = FakeConditionEvaluator,
        boundRegionId = regionId
    )

    @Test
    fun twoEngines_differentRegions_runDifferentMacrosConcurrently() = runBlocking {
        val macroA = macro("macro-a", "Macro A")
        val macroB = macro("macro-b", "Macro B")
        val repository = FakeMacroRepository(mapOf(macroA.id to macroA, macroB.id to macroB))
        val records = FakeRecordRepository()
        val seen = CopyOnWriteArrayList<Triple<Int?, Int?, String>>()
        val executor = RecordingExecutor(seen)

        val engineA = engine(3, repository, records, executor)
        val engineB = engine(7, repository, records, executor)

        val resultA = async { engineA.executeMacro("macro-a") }
        val resultB = async { engineB.executeMacro("macro-b") }
        val a = resultA.await()
        val b = resultB.await()

        assertTrue("engine A should succeed: ${a.errorMessage}", a.success)
        assertTrue("engine B should succeed: ${b.errorMessage}", b.success)
        // Both regions executed actions, each under its OWN region binding —
        // the ExecutionContext region and the coroutine RegionBinding agree.
        assertTrue(seen.any { it.first == 3 && it.second == 3 })
        assertTrue(seen.any { it.first == 7 && it.second == 7 })
        assertEquals(2, seen.size)
    }

    @Test
    fun twoEngines_sameMacro_runConcurrentlyWithoutInProgressFailure() = runBlocking {
        val shared = macro("macro-shared", "Shared")
        val repository = FakeMacroRepository(mapOf(shared.id to shared))
        val records = FakeRecordRepository()
        val seen = CopyOnWriteArrayList<Triple<Int?, Int?, String>>()
        val executor = RecordingExecutor(seen)

        val engineA = engine(1, repository, records, executor)
        val engineB = engine(2, repository, records, executor)

        val results = listOf(
            async { engineA.executeMacro("macro-shared") },
            async { engineB.executeMacro("macro-shared") }
        ).map { it.await() }

        assertTrue(results.all { it.success })
        assertEquals(2, seen.size)
    }
}
