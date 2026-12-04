package hieu9779.automate.core.domain.model

/**
 * Extension function to update conditions on any MacroAction subtype.
 * Eliminates the 16-branch when block duplicated across 3 files.
 */
fun MacroAction.withConditions(conditions: List<MacroCondition>): MacroAction {
    return when (this) {
        is MacroAction.TapOnTemplate -> copy(conditions = conditions)
        is MacroAction.TapText -> copy(conditions = conditions)
        is MacroAction.FindTextToCoordinate -> copy(conditions = conditions)
        is MacroAction.ReadText -> copy(conditions = conditions)
        is MacroAction.TapCoordinate -> copy(conditions = conditions)
        is MacroAction.Wait -> copy(conditions = conditions)
        is MacroAction.Swipe -> copy(conditions = conditions)
        is MacroAction.GoBack -> copy(conditions = conditions)
        is MacroAction.SetVariable -> copy(conditions = conditions)
        is MacroAction.PasteVariable -> copy(conditions = conditions)
        is MacroAction.EndMacro -> copy(conditions = conditions)
        is MacroAction.LoopStart -> copy(conditions = conditions)
        is MacroAction.LoopEnd -> copy(conditions = conditions)
        is MacroAction.LoopTable -> copy(conditions = conditions)
        is MacroAction.RunMacro -> copy(conditions = conditions)
        is MacroAction.FindTemplate -> copy(conditions = conditions)
        is MacroAction.FindAllTemplates -> copy(conditions = conditions)
        is MacroAction.SetCoordinate -> copy(conditions = conditions)
        is MacroAction.ClearTable -> copy(conditions = conditions)
        is MacroAction.CustomSwipe -> copy(conditions = conditions)
        is MacroAction.HttpRequest -> copy(conditions = conditions)
        is MacroAction.LongPress -> copy(conditions = conditions)
        is MacroAction.DoubleTap -> copy(conditions = conditions)
        is MacroAction.TypeText -> copy(conditions = conditions)
        is MacroAction.PressKeyAction -> copy(conditions = conditions)
        is MacroAction.LaunchApp -> copy(conditions = conditions)
        is MacroAction.FindColor -> copy(conditions = conditions)
        is MacroAction.Label -> copy(conditions = conditions)
        is MacroAction.GoTo -> copy(conditions = conditions)
    }
}
