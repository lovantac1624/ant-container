package hieu9779.automate.feature.overlay.builder.screens

import android.util.Log
import androidx.compose.runtime.*
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroAction
import hieu9779.automate.core.domain.model.MacroCondition
import hieu9779.automate.core.domain.model.Region
import hieu9779.automate.core.domain.model.withConditions
import hieu9779.automate.feature.overlay.builder.*
import hieu9779.automate.feature.overlay.builder.components.BuilderTab
import hieu9779.automate.feature.overlay.builder.screens.tabs.ActionsTabContent
import hieu9779.automate.feature.overlay.builder.screens.tabs.ConfigTabContent
import hieu9779.automate.feature.overlay.builder.screens.tabs.VariablesTabContent
import hieu9779.automate.feature.overlay.builder.templates.TemplatePicker
import hieu9779.automate.feature.overlay.builder.utils.ConditionTreeHelper

/**
 * Router for builder screens.
 * Handles screen-specific state collection and rendering.
 */
@Composable
fun BuilderScreenRouter(
    currentScreen: BuilderScreen,
    viewModel: FloatingBuilderViewModel,
    selectedTab: BuilderTab,
    onCaptureClick: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onTestAction: (BuilderActionItem) -> Unit,
    onPickLocation: (PickTarget) -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onCaptureForSwipePath: ((android.graphics.Bitmap?) -> Unit) -> Unit = { it(null) },
    onQuickTest: ((Macro) -> Unit)? = null,
    onCloseClick: () -> Unit
) {
    when (currentScreen) {
        BuilderScreen.MAIN -> TabBasedMainScreen(
            viewModel = viewModel,
            selectedTab = selectedTab,
            onFocusChange = onFocusChange,
            onTestAction = onTestAction,
            onQuickTest = onQuickTest,
            onCloseClick = onCloseClick
        )
        
        BuilderScreen.ADD_ACTION -> AddActionScreen(viewModel = viewModel)
        
        BuilderScreen.EDIT_ACTION -> EditActionScreen(
            viewModel = viewModel,
            onFocusChange = onFocusChange,
            onPickLocation = onPickLocation,
            onPickRegion = onPickRegion,
            onCaptureForSwipePath = onCaptureForSwipePath
        )
        
        BuilderScreen.MACRO_SELECT -> MacroSelectScreen(viewModel = viewModel)
        
        BuilderScreen.VARIABLES -> VariablesScreen(
            viewModel = viewModel,
            onFocusChange = onFocusChange
        )
        
        BuilderScreen.TEMPLATE_SELECT -> TemplateSelectScreen(
            viewModel = viewModel,
            onCaptureClick = onCaptureClick
        )
        
        BuilderScreen.ACTION_TEMPLATES -> TemplatePicker(
            onBack = { viewModel.setScreen(BuilderScreen.ADD_ACTION) },
            onTemplateSelected = { template ->
                viewModel.insertActions(template.actions())
                viewModel.setScreen(BuilderScreen.MAIN)
            }
        )
    }
}

@Composable
private fun TabBasedMainScreen(
    viewModel: FloatingBuilderViewModel,
    selectedTab: BuilderTab,
    onFocusChange: (Boolean) -> Unit,
    onTestAction: (BuilderActionItem) -> Unit,
    onQuickTest: ((Macro) -> Unit)? = null,
    onCloseClick: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val templates by viewModel.templates.collectAsState()
    val macros by viewModel.macros.collectAsState()
    val groups by viewModel.groups.collectAsState()
    val clipboard by viewModel.clipboard.collectAsState()
    val scrollPosition by viewModel.scrollPosition.collectAsState()
    val canUndo by viewModel.canUndo.collectAsState()
    val canRedo by viewModel.canRedo.collectAsState()
    val isPlayingTest by viewModel.isPlayingTest.collectAsState()

    when (selectedTab) {
        BuilderTab.ACTIONS -> ActionsTabContent(
            uiState = uiState,
            templates = templates,
            macros = macros,
            clipboard = clipboard,
            scrollPosition = scrollPosition,
            onScrollPositionChange = { viewModel.updateScrollPosition(it) },
            onAddActionClick = {
                viewModel.setPendingInsertionIndex(null)
                viewModel.setScreen(BuilderScreen.ADD_ACTION)
            },
            onEditActionClick = { item ->
                viewModel.setEditingActionItem(item)
                viewModel.setScreen(BuilderScreen.EDIT_ACTION)
            },
            onDeleteActionClick = { id -> viewModel.removeAction(id) },
            onTestActionClick = { item -> onTestAction(item) },
            onInsertAbove = { index ->
                viewModel.setPendingInsertionIndex(index)
                viewModel.setScreen(BuilderScreen.ADD_ACTION)
            },
            onInsertBelow = { index ->
                viewModel.setPendingInsertionIndex(index + 1)
                viewModel.setScreen(BuilderScreen.ADD_ACTION)
            },
            onDuplicate = { id -> viewModel.duplicateAction(id) },
            onCopy = { item -> viewModel.copyAction(item) },
            onPasteAbove = { index -> viewModel.pasteAction(index) },
            onPasteBelow = { index -> viewModel.pasteAction(index + 1) },
            onReorder = { from, to -> viewModel.reorderActions(from, to) },
            isPlayingTest = isPlayingTest,
            onPlayAllClick = {
                // Host Quick Test route when provided (the
                // VD-embedded Studio runs the editor buffer through
                // its in-window execution control); the ViewModel's
                // direct engine test otherwise (standalone builder,
                // floating overlay builder).
                if (onQuickTest != null) {
                    viewModel.buildQuickTestMacro()?.let { testMacro ->
                        onQuickTest(testMacro)
                    }
                } else {
                    viewModel.playAllActions()
                }
            },
            onStopTestClick = { viewModel.stopTest() },
            onSaveClick = {
                viewModel.saveMacro()
                onCloseClick()
            }
        )

        BuilderTab.CONFIG -> ConfigTabContent(
            uiState = uiState,
            groups = groups,
            onNameChange = { viewModel.updateMacroName(it) },
            onGroupChange = { viewModel.updateGroupId(it) },
            onLoopConfigChange = { viewModel.updateLoopConfig(it) },
            onFocusChange = onFocusChange,
            onSaveClick = {
                viewModel.saveMacro()
                onCloseClick()
            },
            canUndo = canUndo,
            canRedo = canRedo,
            onUndo = { viewModel.undo() },
            onRedo = { viewModel.redo() }
        )

        BuilderTab.VARIABLES -> VariablesTabContent(
            uiState = uiState,
            onAddVariable = { viewModel.addVariable(it) },
            onRemoveVariable = { viewModel.removeVariable(it) },
            onUpdateVariable = { oldName, newVar -> viewModel.updateVariable(oldName, newVar) },
            onReorderVariables = { from, to -> viewModel.reorderVariables(from, to) },
            onReorderGroups = { from, to -> viewModel.reorderGroups(from, to) },
            onRenameGroup = { oldName, newName -> viewModel.renameGroup(oldName, newName) },
            onDeleteGroup = { viewModel.deleteGroup(it) },
            onFocusChange = onFocusChange,
            checkVariableUsage = { viewModel.checkVariableUsage(it) }
        )
    }
}

@Composable
private fun AddActionScreen(viewModel: FloatingBuilderViewModel) {
    AddActionContent(
        onBack = { viewModel.setScreen(BuilderScreen.MAIN) },
        onTemplatesClick = { viewModel.setScreen(BuilderScreen.ACTION_TEMPLATES) },
        onActionSelected = { type ->
            when (type) {
                ActionType.TEMPLATE -> {
                    viewModel.setScreen(BuilderScreen.TEMPLATE_SELECT)
                    viewModel.setPendingTemplateActionId(null)
                    viewModel.setEditingActionItem(null)
                }
                ActionType.RUN_MACRO -> {
                    viewModel.setScreen(BuilderScreen.MACRO_SELECT)
                }
                ActionType.HOME, ActionType.RECENTS -> { /* Not supported */ }
                else -> {
                    viewModel.addDefaultAction(type)
                    viewModel.setScreen(BuilderScreen.MAIN)
                }
            }
        }
    )
}

@Composable
private fun EditActionScreen(
    viewModel: FloatingBuilderViewModel,
    onFocusChange: (Boolean) -> Unit,
    onPickLocation: (PickTarget) -> Unit,
    onPickRegion: ((android.graphics.Rect) -> Unit) -> Unit,
    onCaptureForSwipePath: ((android.graphics.Bitmap?) -> Unit) -> Unit = { it(null) }
) {
    val editingActionItem by viewModel.editingActionItem.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val templates by viewModel.templates.collectAsState()
    
    Log.d("ConditionDebug", "BuilderScreenRouter recompose: editingActionItem?.conditions=${editingActionItem?.action?.conditions}")
    
    if (editingActionItem != null) {
        val action = editingActionItem!!.action
        LaunchedEffect(action) {
            if (action is MacroAction.RunMacro) {
                viewModel.loadTargetMacro(action.macroId)
            }
        }
        val targetMacro by viewModel.targetMacro.collectAsState()
        
        EditActionContent(
            action = editingActionItem!!,
            targetMacro = targetMacro,
            templates = templates,
            variables = uiState.variables,
            defaultPadding = uiState.defaultTemplatePadding,
            onBack = {
                viewModel.setScreen(BuilderScreen.MAIN)
                viewModel.setEditingActionItem(null)
            },
            onUpdate = { updatedAction ->
                viewModel.updateAction(updatedAction)
                viewModel.setEditingActionItem(null)
                viewModel.setScreen(BuilderScreen.MAIN)
            },
            onActionModified = { modifiedAction ->
                Log.d("ConditionDebug", "BuilderScreenRouter onActionModified: conditions=${modifiedAction.action.conditions}")
                viewModel.setEditingActionItem(modifiedAction)
            },
            onChangeTemplate = {
                viewModel.setPendingTemplateActionId(editingActionItem!!.id)
                viewModel.setScreen(BuilderScreen.TEMPLATE_SELECT)
            },
            onFocusChange = onFocusChange,
            onPickLocation = { target ->
                viewModel.setPickTarget(target)
                onPickLocation(target)
            },
            onPickRegion = onPickRegion,
            onCaptureForSwipePath = onCaptureForSwipePath,
            onPickTemplateForCondition = { path ->
                viewModel.setEditingConditionPath(path)
                viewModel.setScreen(BuilderScreen.TEMPLATE_SELECT)
            },
            onCopyCondition = { condition ->
                viewModel.copyCondition(condition)
            },
            onPasteCondition = { currentConditions ->
                viewModel.pasteCondition(currentConditions)
            },
            onGetCopiedCondition = {
                viewModel.getCopiedCondition()
            },
            onAddVariable = { viewModel.addVariable(it) },
            onPickRegionForCondition = { path, _ ->
                onPickRegion { rect ->
                    val currentItem = editingActionItem
                    if (currentItem != null) {
                        val currentAction = currentItem.action
                        val newRegion = Region(rect.left, rect.top, rect.width(), rect.height())
                        
                        // Get the templateId from the condition being updated
                        var conditionTemplateId: String? = null
                        val updatedConditions = ConditionTreeHelper.updateCondition(
                            currentAction.conditions,
                            path
                        ) { condition ->
                            if (condition is MacroCondition.TemplateVisible) {
                                conditionTemplateId = condition.templateId
                                condition.copy(searchRegion = newRegion)
                            } else {
                                condition
                            }
                        }
                        
                        // Also sync action's searchRegion if it's TapOnTemplate or FindTemplate with same templateId
                        val updatedAction = when {
                            currentAction is MacroAction.TapOnTemplate && 
                                conditionTemplateId != null && 
                                currentAction.templateId == conditionTemplateId -> {
                                currentAction.copy(conditions = updatedConditions, searchRegion = newRegion)
                            }
                            currentAction is MacroAction.FindTemplate && 
                                conditionTemplateId != null && 
                                currentAction.templateId == conditionTemplateId -> {
                                currentAction.copy(conditions = updatedConditions, searchRegion = newRegion)
                            }
                            else -> currentAction.withConditions(updatedConditions)
                        }
                        
                        viewModel.setEditingActionItem(currentItem.copy(action = updatedAction))
                    }
                }
            }
        )
    } else {
        // Fallback if state is lost
        LaunchedEffect(Unit) { viewModel.setScreen(BuilderScreen.MAIN) }
    }
}

@Composable
private fun MacroSelectScreen(viewModel: FloatingBuilderViewModel) {
    val macros by viewModel.macros.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    
    MacroSelectionContent(
        macros = macros,
        currentMacroId = uiState.macroId,
        onBack = { viewModel.setScreen(BuilderScreen.ADD_ACTION) },
        onMacroSelected = { selectedMacro ->
            viewModel.addAction(MacroAction.RunMacro(macroId = selectedMacro.id))
            viewModel.setScreen(BuilderScreen.MAIN)
        }
    )
}

@Composable
private fun VariablesScreen(
    viewModel: FloatingBuilderViewModel,
    onFocusChange: (Boolean) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    
    VariablesContent(
        variables = uiState.variables,
        variableGroupOrder = uiState.variableGroupOrder,
        onBack = { viewModel.setScreen(BuilderScreen.MAIN) },
        onAddVariable = { viewModel.addVariable(it) },
        onRemoveVariable = { viewModel.removeVariable(it) },
        onUpdateVariable = { oldName, newVar -> viewModel.updateVariable(oldName, newVar) },
        onReorderVariables = { from, to -> viewModel.reorderVariables(from, to) },
        onReorderGroups = { from, to -> viewModel.reorderGroups(from, to) },
        onRenameGroup = { oldName, newName -> viewModel.renameGroup(oldName, newName) },
        onDeleteGroup = { viewModel.deleteGroup(it) },
        onFocusChange = onFocusChange,
        checkUsage = { viewModel.checkVariableUsage(it) }
    )
}

@Composable
private fun TemplateSelectScreen(
    viewModel: FloatingBuilderViewModel,
    onCaptureClick: () -> Unit
) {
    val templates by viewModel.templates.collectAsState()
    val editingConditionPath by viewModel.editingConditionPath.collectAsState()
    
    TemplateSelectionContent(
        templates = templates,
        onBack = {
            if (editingConditionPath != null) {
                viewModel.setEditingConditionPath(null)
                viewModel.setScreen(BuilderScreen.EDIT_ACTION)
            } else if (viewModel.getPendingTemplateActionId() != null) {
                viewModel.setScreen(BuilderScreen.EDIT_ACTION)
            } else {
                viewModel.setScreen(BuilderScreen.ADD_ACTION)
                viewModel.setEditingActionItem(null)
            }
        },
        onTemplateSelected = { template ->
            viewModel.onTemplateSelectedFromList(template)
        },
        onCaptureNew = {
            if (editingConditionPath != null) {
                onCaptureClick()
            } else if (viewModel.getPendingTemplateActionId() != null) {
                onCaptureClick()
            } else {
                viewModel.setEditingActionItem(null)
                onCaptureClick()
            }
        }
    )
}


