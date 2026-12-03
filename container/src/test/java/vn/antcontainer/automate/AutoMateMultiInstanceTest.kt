package vn.antcontainer.automate

import hieu9779.automate.core.domain.executor.RegionBinding
import hieu9779.automate.core.domain.executor.RegionCoroutineContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Multi-instance isolation tests (per-region macros, parallel runs):
 * registry rules, start planning, assignment persistence, and coroutine
 * region binding — the mechanisms capture/gesture routing rely on.
 */
class AutoMateMultiInstanceTest {

    // ---------- (binding) two instances keep their own region ----------

    @Test
    fun regionBinding_twoConcurrentCoroutines_eachSeesOnlyItsOwnRegion() = runBlocking {
        val seen = mutableMapOf<Int, MutableList<Int?>>()
        val lock = Any()
        suspend fun probe(regionId: Int) {
            repeat(5) {
                delay(10)
                synchronized(lock) {
                    seen.getOrPut(regionId) { mutableListOf() }.add(RegionBinding.current())
                }
                delay(5)
            }
        }
        listOf(
            async(RegionCoroutineContext(3)) { probe(3) },
            async(RegionCoroutineContext(7)) { probe(7) }
        ).awaitAll()

        assertEquals(listOf(3, 3, 3, 3, 3), seen[3])
        assertEquals(listOf(7, 7, 7, 7, 7), seen[7])
        // Binding is restored after the coroutines finish.
        assertNull(RegionBinding.current())
    }

    @Test
    fun regionBinding_unboundIsNull_soLegacyFallbackApplies() {
        assertNull(RegionBinding.current())
    }

    // ---------- registry: one instance per region, per-region stop ----------

    @Test
    fun registry_twoRegionsDifferentMacros_runInParallel_duplicateRejected() {
        val registry = AutoMateInstanceRegistry(maxInstances = 8)
        assertEquals(
            AutoMateInstanceRegistry.StartDecision.STARTED,
            registry.tryStart(1, "macro-a")
        )
        assertEquals(
            AutoMateInstanceRegistry.StartDecision.STARTED,
            registry.tryStart(2, "macro-b")
        )
        assertEquals(2, registry.runningCount())
        assertEquals("macro-a", registry.statusOf(1)?.macroId)
        assertEquals("macro-b", registry.statusOf(2)?.macroId)
        // A second instance on the same region is refused.
        assertEquals(
            AutoMateInstanceRegistry.StartDecision.REJECTED_DUPLICATE,
            registry.tryStart(1, "macro-c")
        )
        assertEquals("macro-a", registry.statusOf(1)?.macroId)
    }

    @Test
    fun registry_stopOneRegion_doesNotStopAnother() {
        val registry = AutoMateInstanceRegistry(maxInstances = 8)
        registry.tryStart(1, "macro-a")
        registry.tryStart(2, "macro-b")

        assertEquals(
            AutoMateInstanceRegistry.State.RUNNING,
            registry.requestStop(1)
        )
        assertEquals(
            AutoMateInstanceRegistry.State.STOPPED,
            registry.statusOf(1)?.state
        )
        assertEquals(
            AutoMateInstanceRegistry.State.RUNNING,
            registry.statusOf(2)?.state
        )
        assertEquals(1, registry.runningCount())
    }

    @Test
    fun registry_capQueuesAndPromotesInOrder() {
        val registry = AutoMateInstanceRegistry(maxInstances = 2)
        registry.tryStart(1, "m1")
        registry.tryStart(2, "m2")
        assertEquals(
            AutoMateInstanceRegistry.StartDecision.QUEUED,
            registry.tryStart(3, "m3")
        )
        assertEquals(2, registry.runningCount())
        // No promotion while the cap is full.
        assertNull(registry.promoteNextQueued())
        registry.finish(1, AutoMateInstanceRegistry.State.COMPLETED)
        assertEquals(3, registry.promoteNextQueued())
        assertEquals(
            AutoMateInstanceRegistry.State.RUNNING,
            registry.statusOf(3)?.state
        )
        assertEquals("m3", registry.statusOf(3)?.macroId)
    }

    // ---------- start planning: per-region assigned macros ----------

    @Test
    fun planner_startsAssignedMacroPerRegion_andSkipsUnassignedAndLive() {
        val decisions = AutoMateStartPlanner.plan(
            activeRegionIds = listOf(1, 2, 3, 4),
            assignments = mapOf(1 to "macro-a", 2 to "macro-b", 4 to "macro-d"),
            isWebControlViewerActive = { it == 4 }
        )
        assertEquals(
            listOf(
                AutoMateStartPlanner.Decision.Start(1, "macro-a"),
                AutoMateStartPlanner.Decision.Start(2, "macro-b"),
                AutoMateStartPlanner.Decision.Skip(3, "", AutoMateStartPlanner.REASON_NO_MACRO),
                AutoMateStartPlanner.Decision.Skip(4, "macro-d", AutoMateStartPlanner.REASON_WEB_LIVE)
            ),
            decisions
        )
    }

    @Test
    fun planner_skipsOnlyViewerActiveRegions_andStartsOthers() {
        // A region whose Web Control share merely exists (standing session,
        // nobody connected) reports viewer-active = false and must START;
        // only a region with a viewer actually connected is skipped.
        val assignments = mapOf(1 to "macro-a", 2 to "macro-b")

        val withViewerOn2 = AutoMateStartPlanner.plan(
            activeRegionIds = listOf(1, 2),
            assignments = assignments,
            isWebControlViewerActive = { it == 2 }
        )
        assertEquals(
            listOf(
                AutoMateStartPlanner.Decision.Start(1, "macro-a"),
                AutoMateStartPlanner.Decision.Skip(2, "macro-b", AutoMateStartPlanner.REASON_WEB_LIVE)
            ),
            withViewerOn2
        )

        val noViewerAnywhere = AutoMateStartPlanner.plan(
            activeRegionIds = listOf(1, 2),
            assignments = assignments,
            isWebControlViewerActive = { false }
        )
        assertEquals(
            listOf(
                AutoMateStartPlanner.Decision.Start(1, "macro-a"),
                AutoMateStartPlanner.Decision.Start(2, "macro-b")
            ),
            noViewerAnywhere
        )
    }

    // ---------- assignments: assign / clear / persistence round-trip ----------

    /** In-memory store sharing one backing map — simulating SharedPreferences. */
    private class FakeStore(private val backing: MutableMap<String, String>) : RegionMacroStore {
        override fun getMacroId(regionId: Int): String? = backing["macro_$regionId"]
        override fun putMacroId(regionId: Int, macroId: String?) {
            if (macroId == null) backing.remove("macro_$regionId") else backing["macro_$regionId"] = macroId
        }

        override fun allAssignments(): Map<Int, String> =
            backing.entries.mapNotNull { (k, v) ->
                k.removePrefix("macro_").toIntOrNull()?.let { it to v }
            }.toMap()
    }

    @Test
    fun assignments_assignClearAndReloadFromSameStore() {
        val backing = mutableMapOf<String, String>()
        val first = AutoMateRegionAssignments(FakeStore(backing))
        first.assign(1, "macro-a")
        first.assign(2, "macro-b")
        assertEquals("macro-a", first.assignedMacroId(1))
        assertEquals("macro-b", first.assignedMacroId(2))
        assertNull(first.assignedMacroId(3))

        // A fresh facade over the same persisted store sees the same mapping
        // (this is what survives an app restart with SharedPreferences).
        val reloaded = AutoMateRegionAssignments(FakeStore(backing))
        assertEquals(mapOf(1 to "macro-a", 2 to "macro-b"), reloaded.snapshot())

        reloaded.clear(1)
        assertNull(reloaded.assignedMacroId(1))
        assertEquals("macro-b", reloaded.assignedMacroId(2))
        assertTrue(backing.keys.none { it == "macro_1" })
    }
}
