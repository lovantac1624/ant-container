package hieu9779.automate.feature.execution.ui

/** Tab selection for the RuntimeVariablePanel tabbed layout. */
internal enum class PanelTab { VARIABLES, CONFIGURATION }

/**
 * Loop-mode selection for the "⚙️ Configuration" tab.
 *
 * Maps to [hieu9779.automate.core.domain.model.LoopConfiguration.loopCount]:
 *  - ONCE → loopCount = 1
 *  - COUNT → loopCount = user-entered Int (≥ 2)
 *  - INFINITE → loopCount = -1
 */
internal enum class LoopMode { ONCE, COUNT, INFINITE }
