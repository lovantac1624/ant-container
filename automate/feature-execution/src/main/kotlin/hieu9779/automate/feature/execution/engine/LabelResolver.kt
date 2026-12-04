package hieu9779.automate.feature.execution.engine

import hieu9779.automate.core.domain.model.MacroAction

/**
 * Resolves [MacroAction.GoTo] targets in a macro's action list.
 *
 * The engine executes the macro's own (unflattened) action list — RunMacro
 * sub-macros run in their own nested loop with their own list — so labels
 * are resolved in exactly the list the currently executing loop iterates,
 * mirroring how LoopController resolves LoopStart/LoopEnd indices in
 * `macro.actions`. First match wins; names are compared trimmed.
 */
object LabelResolver {
    /** Index of the first [MacroAction.Label] named [label], or -1. */
    fun findLabelIndex(actions: List<MacroAction>, label: String): Int {
        val target = label.trim()
        if (target.isEmpty()) return -1
        return actions.indexOfFirst { it is MacroAction.Label && it.name.trim() == target }
    }
}
