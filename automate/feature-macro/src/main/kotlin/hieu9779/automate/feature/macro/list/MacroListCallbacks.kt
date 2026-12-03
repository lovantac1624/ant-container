package hieu9779.automate.feature.macro.list

import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroGroup

/**
 * Grouped callbacks for MacroList UI actions.
 * Reduces parameter count from 25+ individual lambdas to a single data object.
 *
 * Usage in layouts: `callbacks.onToggleViewMode()`, `callbacks.onRunMacro(id)`, etc.
 */
data class MacroListCallbacks(
    // Search
    val onSearchQueryChanged: (String) -> Unit,

    // Macro actions
    val onRunMacro: (String) -> Unit,
    val onToggleEnabled: (String, Boolean) -> Unit,
    val onShowDeleteDialog: (Macro) -> Unit,
    val onShowMoveGroupSheet: (Macro) -> Unit,

    // View
    val onToggleViewMode: () -> Unit,
    val onToggleGroupExpanded: (String) -> Unit,

    // Group management
    val onShowAddGroupDialog: () -> Unit,
    val onShowEditGroupDialog: (MacroGroup) -> Unit,
    val onMoveGroupUp: (String) -> Unit,
    val onMoveGroupDown: (String) -> Unit,
    val onPublishGroup: (MacroGroup) -> Unit,
    val onPublishUpdate: (MacroGroup) -> Unit,
    val onViewTemplates: (MacroGroup?) -> Unit,
    val onRunGroup: (MacroGroup) -> Unit,
    val onResetPublishState: (MacroGroup) -> Unit,
    val onConfigureThreshold: (MacroGroup) -> Unit,
    val onConfigureExtraDelay: (MacroGroup) -> Unit,
    val onNavigateToGroupDetail: (String) -> Unit,
    val onDeleteImportedGroup: (MacroGroup) -> Unit,

    // Duplicate
    val onDuplicateMacro: (Macro) -> Unit,

    // General
    val onRefresh: () -> Unit
)

/**
 * Navigation callbacks for MacroList.
 * These come from the parent (MainScreen/NavigationGraph) and trigger navigation.
 */
data class MacroListNavigation(
    val onNavigateToBuilder: (macroId: String?) -> Unit,
    val onStartFloatingBuilder: () -> Unit,
    val onNavigateToHistory: () -> Unit
)
