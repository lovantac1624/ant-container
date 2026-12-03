package hieu9779.automate.feature.overlay.builder.templates

import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.VariableOperation
import hieu9779.automate.feature.overlay.builder.BuilderActionItem
import java.util.UUID

// ============================================================================
// BUILDER ACTION TEMPLATES
// Pre-built action sequences that users can insert into their macros.
// Reduces learning curve and speeds up common automation patterns.
// ============================================================================

/**
 * A pre-built action sequence template.
 *
 * @param id Unique identifier
 * @param name Display name
 * @param description What the template does
 * @param icon Emoji or icon hint for display
 * @param category Template category for grouping
 * @param actions Factory function producing fresh action items (new UUIDs each time)
 */
data class ActionTemplate(
    val id: String,
    val name: String,
    val description: String,
    val icon: String,
    val category: TemplateCategory,
    val actions: () -> List<BuilderActionItem>
)

enum class TemplateCategory(val displayName: String) {
    BASIC("Basic"),
    LOOP("Loops & Iteration"),
    CONDITIONAL("Advanced")
}

/**
 * Registry of all pre-built action templates.
 */
object ActionTemplates {

    val all: List<ActionTemplate> by lazy {
        listOf(
            tapAndWait,
            tapLoop,
            scrollFindTap,
            countedLoop,
            multiTapSequence,
            waitAndBack
        )
    }

    fun getByCategory(category: TemplateCategory): List<ActionTemplate> =
        all.filter { it.category == category }

    // ====================================================================
    // BASIC TEMPLATES
    // ====================================================================

    /** Tap a template image, then wait for result */
    val tapAndWait = ActionTemplate(
        id = "tap_and_wait",
        name = "Tap & Wait",
        description = "Tap a target, then wait for result to appear",
        icon = "👆",
        category = TemplateCategory.BASIC,
        actions = {
            listOf(
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.TapCoordinate(
                        x = 540, y = 960,
                        delay = 0, postDelay = 500
                    ),
                    description = "Tap target (edit coordinates)"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.Wait(durationMs = 2000),
                    description = "Wait for result (2s)"
                )
            )
        }
    )

    /** Simple back navigation */
    val waitAndBack = ActionTemplate(
        id = "wait_and_back",
        name = "Wait & Go Back",
        description = "Wait briefly, then press the back button",
        icon = "⬅️",
        category = TemplateCategory.BASIC,
        actions = {
            listOf(
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.Wait(durationMs = 1000),
                    description = "Wait 1 second"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.GoBack(),
                    description = "Go Back"
                )
            )
        }
    )

    /** Multiple taps in sequence */
    val multiTapSequence = ActionTemplate(
        id = "multi_tap_sequence",
        name = "Multi-Tap Sequence",
        description = "Tap 3 different targets with waits between",
        icon = "🎯",
        category = TemplateCategory.BASIC,
        actions = {
            listOf(
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.TapCoordinate(x = 270, y = 480),
                    description = "Tap #1 (edit coordinates)"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.Wait(durationMs = 1000),
                    description = "Wait 1s"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.TapCoordinate(x = 540, y = 960),
                    description = "Tap #2 (edit coordinates)"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.Wait(durationMs = 1000),
                    description = "Wait 1s"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.TapCoordinate(x = 810, y = 1440),
                    description = "Tap #3 (edit coordinates)"
                )
            )
        }
    )

    // ====================================================================
    // LOOP TEMPLATES
    // ====================================================================

    /** Tap inside a loop */
    val tapLoop = ActionTemplate(
        id = "tap_loop",
        name = "Tap Loop",
        description = "Repeatedly tap a target N times with delay between taps",
        icon = "🔁",
        category = TemplateCategory.LOOP,
        actions = {
            val loopId = UUID.randomUUID().toString()
            listOf(
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.LoopStart(
                        loopId = loopId,
                        maxLoopCount = 5
                    ),
                    description = "Loop 5 times"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.TapCoordinate(
                        x = 540, y = 960,
                        delay = 0, postDelay = 500
                    ),
                    description = "Tap target (edit coordinates)"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.Wait(durationMs = 2000),
                    description = "Wait between taps"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.LoopEnd(loopStartId = loopId),
                    description = "End Loop"
                )
            )
        }
    )

    /** Counted loop with a variable counter */
    val countedLoop = ActionTemplate(
        id = "counted_loop",
        name = "Counted Loop with Variable",
        description = "Loop with a counter variable that increments each iteration",
        icon = "🔢",
        category = TemplateCategory.LOOP,
        actions = {
            val loopId = UUID.randomUUID().toString()
            listOf(
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.SetVariable(
                        variableName = "counter",
                        value = "0",
                        operation = VariableOperation.SET
                    ),
                    description = "Initialize counter = 0"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.LoopStart(
                        loopId = loopId,
                        maxLoopCount = 10
                    ),
                    description = "Loop 10 times"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.TapCoordinate(x = 540, y = 960),
                    description = "Your action here"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.SetVariable(
                        variableName = "counter",
                        value = "1",
                        operation = VariableOperation.ADD
                    ),
                    description = "counter += 1"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.LoopEnd(loopStartId = loopId),
                    description = "End Loop"
                )
            )
        }
    )

    // ====================================================================
    // ADVANCED TEMPLATES
    // ====================================================================

    /** Scroll down, find text, tap it */
    val scrollFindTap = ActionTemplate(
        id = "scroll_find_tap",
        name = "Scroll → Find → Tap",
        description = "Scroll down the screen, find text, then tap on it",
        icon = "📜",
        category = TemplateCategory.CONDITIONAL,
        actions = {
            listOf(
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.Swipe(
                        fromX = 540, fromY = 1600,
                        toX = 540, toY = 400,
                        duration = 300
                    ),
                    description = "Scroll down"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.Wait(durationMs = 1000),
                    description = "Wait for scroll to settle"
                ),
                BuilderActionItem(
                    id = UUID.randomUUID().toString(),
                    action = MacroAction.TapText(
                        text = "Target Text",
                        timeout = 5000
                    ),
                    description = "Find and tap 'Target Text'"
                )
            )
        }
    )
}
