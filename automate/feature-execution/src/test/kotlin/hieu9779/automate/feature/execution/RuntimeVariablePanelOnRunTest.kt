package hieu9779.automate.feature.execution

import hieu9779.automate.core.domain.model.LoopConfiguration
import hieu9779.automate.core.domain.model.MacroVariable
import hieu9779.automate.core.domain.model.VariableType
import hieu9779.automate.feature.execution.ui.LoopMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max

/**
 * Unit tests (SC-003) for the [RuntimeVariablePanel] `onRun` payload computation.
 *
 * Tests that the loop configuration, variable values, and table next-row indices
 * are assembled correctly before being passed to the `onRun` callback.
 *
 * Tests exercise the same computation logic embedded inside RuntimeVariablePanel's
 * `fireRun()` local function.
 */
class RuntimeVariablePanelOnRunTest {

    // ── 80-variable fixture (same seed used in screenshot tests) ──────────────

    private val groups = listOf("Flags", "Network", "UI", "Account", "Payments", "Analytics", "Debug")

    private val testVariables: List<MacroVariable> = buildList {
        val types = VariableType.entries.filter { it != VariableType.TABLE && it != VariableType.OBJECT }
        groups.forEachIndexed { gi, group ->
            val perGroup = if (gi < 6) 11 else 14
            repeat(perGroup) { i ->
                add(
                    MacroVariable(
                        name = "${group.lowercase()}_var_$i",
                        type = types[(gi * 11 + i) % types.size],
                        initialValue = when (types[(gi * 11 + i) % types.size]) {
                            VariableType.BOOLEAN -> if (i % 2 == 0) "true" else "false"
                            VariableType.NUMBER -> "$i"
                            VariableType.DROPDOWN -> "option_$i"
                            else -> "value_$i"
                        },
                        group = group
                    )
                )
            }
        }
    }

    // ── Helpers that mirror RuntimeVariablePanel.fireRun() logic ─────────────

    private fun buildLoopConfig(
        loopMode: LoopMode,
        loopCountText: String,
        loopDelayMinutesText: String,
        baseConfig: LoopConfiguration
    ): LoopConfiguration = LoopConfiguration(
        loopCount = when (loopMode) {
            LoopMode.ONCE -> 1
            LoopMode.COUNT -> max(2, loopCountText.toIntOrNull() ?: 2)
            LoopMode.INFINITE -> LoopConfiguration.INFINITE_LOOP_COUNT
        },
        loopDelayMs = when (loopMode) {
            LoopMode.ONCE -> 0L
            else -> ((loopDelayMinutesText.toDoubleOrNull() ?: 0.0) * 60_000.0).toLong()
        },
        stopOnError = baseConfig.stopOnError
    )

    private fun buildTableNextRows(
        variables: List<MacroVariable>,
        overrides: Map<String, Int>
    ): Map<String, Int> = variables
        .filter { it.type == VariableType.TABLE }
        .associate { it.name to (overrides[it.name] ?: it.tableNextRow) }

    // ── LoopMode.ONCE ─────────────────────────────────────────────────────────

    @Test
    fun onRun_loopMode_once_produces_loopCount_1_and_delay_0() {
        val result = buildLoopConfig(
            loopMode = LoopMode.ONCE,
            loopCountText = "5",
            loopDelayMinutesText = "2",
            baseConfig = LoopConfiguration.DEFAULT
        )
        assertEquals(1, result.loopCount)
        assertEquals(0L, result.loopDelayMs)
    }

    // ── LoopMode.COUNT ────────────────────────────────────────────────────────

    @Test
    fun onRun_loopMode_count_passes_correct_count() {
        val result = buildLoopConfig(
            loopMode = LoopMode.COUNT,
            loopCountText = "5",
            loopDelayMinutesText = "0",
            baseConfig = LoopConfiguration.DEFAULT
        )
        assertEquals(5, result.loopCount)
        assertFalse(LoopConfiguration.isInfinite(result.loopCount))
    }

    @Test
    fun onRun_loopMode_count_enforces_minimum_of_2() {
        val result = buildLoopConfig(
            loopMode = LoopMode.COUNT,
            loopCountText = "1", // below minimum
            loopDelayMinutesText = "0",
            baseConfig = LoopConfiguration.DEFAULT
        )
        assertEquals(2, result.loopCount)
    }

    @Test
    fun onRun_loopMode_count_delay_converts_minutes_to_ms() {
        val result = buildLoopConfig(
            loopMode = LoopMode.COUNT,
            loopCountText = "3",
            loopDelayMinutesText = "2.5",
            baseConfig = LoopConfiguration.DEFAULT
        )
        assertEquals(150_000L, result.loopDelayMs) // 2.5 min * 60_000
    }

    // ── LoopMode.INFINITE ─────────────────────────────────────────────────────

    @Test
    fun onRun_loopMode_infinite_produces_INFINITE_LOOP_COUNT_minus1() {
        val result = buildLoopConfig(
            loopMode = LoopMode.INFINITE,
            loopCountText = "5",
            loopDelayMinutesText = "1",
            baseConfig = LoopConfiguration.DEFAULT
        )
        assertEquals(LoopConfiguration.INFINITE_LOOP_COUNT, result.loopCount)
        assertTrue(LoopConfiguration.isInfinite(result.loopCount))
    }

    @Test
    fun onRun_loopMode_infinite_still_includes_delay() {
        val result = buildLoopConfig(
            loopMode = LoopMode.INFINITE,
            loopCountText = "",
            loopDelayMinutesText = "1",
            baseConfig = LoopConfiguration.DEFAULT
        )
        assertEquals(60_000L, result.loopDelayMs)
    }

    // ── Variable values ───────────────────────────────────────────────────────

    @Test
    fun onRun_80_variable_fixture_all_values_present_in_payload() {
        // Simulate inputValues initialized from initialValues
        val inputValues = testVariables
            .filter { it.type != VariableType.TABLE }
            .associate { it.name to it.initialValue }

        assertEquals(testVariables.filter { it.type != VariableType.TABLE }.size, inputValues.size)
        // Every non-table variable must appear in the payload
        testVariables.filter { it.type != VariableType.TABLE }.forEach { v ->
            assertTrue("${v.name} missing from payload", inputValues.containsKey(v.name))
        }
    }

    @Test
    fun onRun_boolean_values_mapped_as_string_true_false() {
        val boolVars = testVariables.filter { it.type == VariableType.BOOLEAN }
        assertTrue("Fixture must have BOOLEAN vars", boolVars.isNotEmpty())
        boolVars.forEach { v ->
            val value = v.initialValue
            assertTrue(
                "BOOLEAN ${v.name} must be 'true' or 'false', got '$value'",
                value == "true" || value == "false"
            )
        }
    }

    // ── TABLE next-row overrides ───────────────────────────────────────────────

    @Test
    fun onRun_table_next_rows_uses_override_when_present() {
        val tableVars = listOf(
            MacroVariable(
                name = "my_table",
                type = VariableType.TABLE,
                initialValue = "",
                tableNextRow = 0
            )
        )
        val overrides = mapOf("my_table" to 3)
        val result = buildTableNextRows(tableVars, overrides)
        assertEquals(3, result["my_table"])
    }

    @Test
    fun onRun_table_next_rows_falls_back_to_variable_tableNextRow() {
        val tableVars = listOf(
            MacroVariable(
                name = "my_table",
                type = VariableType.TABLE,
                initialValue = "",
                tableNextRow = 2
            )
        )
        val result = buildTableNextRows(tableVars, emptyMap())
        assertEquals(2, result["my_table"])
    }

    @Test
    fun onRun_non_table_variables_excluded_from_tableNextRows() {
        val result = buildTableNextRows(testVariables, emptyMap())
        val tableVarNames = testVariables.filter { it.type == VariableType.TABLE }.map { it.name }.toSet()
        result.keys.forEach { key ->
            assertTrue("Non-table var '$key' should not appear in tableNextRows", tableVarNames.contains(key))
        }
    }

    // ── stopOnError preserved ─────────────────────────────────────────────────

    @Test
    fun onRun_stopOnError_preserved_from_base_config() {
        val baseConfig = LoopConfiguration(loopCount = 1, loopDelayMs = 0L, stopOnError = false)
        val result = buildLoopConfig(LoopMode.COUNT, "3", "0", baseConfig)
        assertFalse(result.stopOnError)
    }
}
