package hieu9779.automate.feature.macro.list

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import hieu9779.automate.core.domain.model.Macro
import hieu9779.automate.core.domain.model.MacroGroup
import hieu9779.automate.core.ui.components.navigation.GlassTopBar
import hieu9779.automate.core.ui.components.buttons.GradientFab
import hieu9779.automate.core.ui.components.feedback.SkeletonMacroList
import hieu9779.automate.core.ui.components.feedback.rememberHaptic
import hieu9779.automate.core.ui.theme.Dimens
import hieu9779.automate.core.ui.util.AdaptiveLayout
import hieu9779.automate.core.ui.util.ScreenSizeUtils
import hieu9779.automate.feature.macro.R
import hieu9779.automate.feature.macro.list.components.*
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacroListScreen(
    onNavigateToBuilder: (macroId: String?) -> Unit,
    onStartFloatingBuilder: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onRunMacro: (String) -> Unit,
    onNavigateToPublishGroup: (groupId: String) -> Unit = {},  // Navigate to Publish Group screen
    onNavigateToPublishUpdate: (groupId: String) -> Unit = {},  // Navigate to Publish Update screen
    onNavigateToTemplates: (groupId: String?) -> Unit = {},  // Navigate to Templates filtered by group
    onNavigateToGroupDetail: (sourceGroupId: String) -> Unit = {},  // Navigate to Gallery GroupDetail for updates
    onRunGroup: (macroId: String, groupThreshold: Float?, sourceScreenWidth: Int?, sourceScreenHeight: Int?, extraPostDelay: Long) -> Unit = { _, _, _, _, _ -> },  // Run imported group's main macro with threshold and extra delay
    viewModel: MacroListViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val haptic = rememberHaptic()
    var showDeleteDialog by remember { mutableStateOf<Macro?>(null) }
    var showMoveGroupSheet by remember { mutableStateOf<Macro?>(null) }
    var showDeleteImportedGroupDialog by remember { mutableStateOf<MacroGroup?>(null) }
    val moveGroupSheetState = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()

    // Create grouped callbacks to reduce parameter passing
    val navigation = MacroListNavigation(
        onNavigateToBuilder = onNavigateToBuilder,
        onStartFloatingBuilder = onStartFloatingBuilder,
        onNavigateToHistory = onNavigateToHistory
    )

    val callbacks = MacroListCallbacks(
        onSearchQueryChanged = viewModel::onSearchQueryChanged,
        onRunMacro = onRunMacro,
        onToggleEnabled = viewModel::toggleMacroEnabled,
        onShowDeleteDialog = { showDeleteDialog = it },
        onShowMoveGroupSheet = { showMoveGroupSheet = it },
        onToggleViewMode = viewModel::toggleViewMode,
        onToggleGroupExpanded = viewModel::toggleGroupExpanded,
        onShowAddGroupDialog = viewModel::showAddGroupDialog,
        onShowEditGroupDialog = viewModel::showEditGroupDialog,
        onMoveGroupUp = viewModel::moveGroupUp,
        onMoveGroupDown = viewModel::moveGroupDown,
        onPublishGroup = { group -> onNavigateToPublishGroup(group.id) },
        onPublishUpdate = { group -> onNavigateToPublishUpdate(group.id) },
        onViewTemplates = { group -> onNavigateToTemplates(group?.id) },
        onRunGroup = { group ->
            val effectiveExtraDelay = if (group.extraPostDelayEnabled) group.extraPostDelay else 0L
            timber.log.Timber.d("MacroListScreen: onRunGroup called for group '${group.name}', macroId=${group.mainMacroId}, customThreshold=${group.customThreshold}, sourceScreen=${group.sourceScreenWidth}x${group.sourceScreenHeight}, extraPostDelay=${effectiveExtraDelay}ms")
            group.mainMacroId?.let { onRunGroup(it, group.customThreshold, group.sourceScreenWidth, group.sourceScreenHeight, effectiveExtraDelay) }
        },
        onResetPublishState = { group -> viewModel.resetGroupPublishState(group.id) },
        onConfigureThreshold = viewModel::showThresholdConfigDialog,
        onConfigureExtraDelay = viewModel::showExtraDelayConfigDialog,
        onNavigateToGroupDetail = onNavigateToGroupDetail,
        onDeleteImportedGroup = { showDeleteImportedGroupDialog = it },
        onDuplicateMacro = viewModel::duplicateMacro,
        onRefresh = viewModel::refresh
    )

    val context = LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.toastMessage.collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    AdaptiveLayout(
        compact = {
            MacroListPhoneLayout(
                uiState = uiState,
                searchQuery = searchQuery,
                callbacks = callbacks,
                navigation = navigation
            )
        },
        medium = {
            MacroListTabletLayout(
                uiState = uiState,
                searchQuery = searchQuery,
                callbacks = callbacks,
                navigation = navigation,
                columns = 2
            )
        },
        expanded = {
            MacroListTabletLayout(
                uiState = uiState,
                searchQuery = searchQuery,
                callbacks = callbacks,
                navigation = navigation,
                columns = 3
            )
        }
    )

    // Delete Confirmation Dialog
    showDeleteDialog?.let { macro ->
        DeleteConfirmationDialog(
            macroName = macro.name,
            onConfirm = {
                haptic.warning()
                viewModel.deleteMacro(macro)
                showDeleteDialog = null
            },
            onDismiss = { showDeleteDialog = null }
        )
    }

    // Add Group Dialog - capture screen size for cross-device scaling
    if (uiState.showAddGroupDialog) {
        val screenSize = remember { ScreenSizeUtils.getRealScreenSize(context) }
        AddGroupDialog(
            onDismiss = viewModel::hideAddGroupDialog,
            onCreate = { name, icon, color, description ->
                viewModel.createGroup(
                    name = name,
                    icon = icon,
                    color = color,
                    description = description,
                    sourceScreenWidth = screenSize.x,
                    sourceScreenHeight = screenSize.y
                )
            }
        )
    }

    // Edit Group Dialog
    uiState.editingGroup?.let { group ->
        EditGroupDialog(
            group = group,
            onDismiss = viewModel::hideEditGroupDialog,
            onSave = viewModel::updateGroup,
            onDelete = { viewModel.deleteGroup(group.id) }
        )
    }

    // Move to Group Bottom Sheet
    showMoveGroupSheet?.let { macro ->
        SelectGroupBottomSheet(
            groups = uiState.groups,
            currentGroupId = macro.groupId,
            macroName = macro.name,
            sheetState = moveGroupSheetState,
            onDismiss = {
                scope.launch { moveGroupSheetState.hide() }
                showMoveGroupSheet = null
            },
            onGroupSelected = { groupId ->
                viewModel.assignMacroToGroup(macro.id, groupId)
                scope.launch { moveGroupSheetState.hide() }
                showMoveGroupSheet = null
            }
        )
    }

    // Threshold Configuration Dialog (Imported Groups)
    uiState.thresholdConfigGroup?.let { group ->
        ThresholdConfigDialog(
            group = group,
            onDismiss = viewModel::hideThresholdConfigDialog,
            onSave = { threshold -> viewModel.updateGroupThreshold(group.id, threshold) }
        )
    }

    // Extra Post Delay Configuration Dialog (Imported Groups)
    uiState.extraDelayConfigGroup?.let { group ->
        ExtraDelayConfigDialog(
            group = group,
            onDismiss = viewModel::hideExtraDelayConfigDialog,
            onSave = { enabled, delayMs -> viewModel.updateGroupExtraDelay(group.id, enabled, delayMs) }
        )
    }

    // Delete Imported Group Confirmation Dialog
    showDeleteImportedGroupDialog?.let { group ->
        val macroCount = uiState.groupedMacros[group.id]?.size ?: 0
        DeleteImportedGroupDialog(
            groupName = group.name,
            macroCount = macroCount,
            onDismiss = { showDeleteImportedGroupDialog = null },
            onConfirm = {
                haptic.warning()
                viewModel.deleteGroup(group.id, deleteContents = true)
                showDeleteImportedGroupDialog = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MacroListPhoneLayout(
    uiState: MacroListUiState,
    searchQuery: String,
    callbacks: MacroListCallbacks,
    navigation: MacroListNavigation
) {
    Scaffold(
        topBar = {
            GlassTopBar(
                title = stringResource(R.string.macro_list_title),
                actions = {
                    // Add Group button
                    IconButton(onClick = callbacks.onShowAddGroupDialog) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = "Add Group")
                    }
                    // View mode toggle
                    IconButton(onClick = callbacks.onToggleViewMode) {
                        Icon(
                            imageVector = if (uiState.viewMode == ViewMode.GROUPED)
                                Icons.AutoMirrored.Filled.ViewList else Icons.Default.FolderOpen,
                            contentDescription = "Toggle view mode"
                        )
                    }
                    IconButton(onClick = navigation.onNavigateToHistory) {
                        Icon(Icons.Default.History, contentDescription = stringResource(R.string.macro_history_desc))
                    }
                }
            )
        },
        floatingActionButton = {
            GradientFab(
                onClick = navigation.onStartFloatingBuilder,
                icon = Icons.Default.Add,
                contentDescription = stringResource(R.string.macro_create_new)
            )
        }
    ) { paddingValues ->
        val focusManager = LocalFocusManager.current

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    focusManager.clearFocus()
                }
        ) {
            // D1: Greeting header
            GreetingHeader(
                macroCount = uiState.allMacros.size,
                modifier = Modifier.padding(
                    start = Dimens.Spacing.md,
                    end = Dimens.Spacing.md,
                    top = Dimens.Spacing.sm
                )
            )

            // D1: Stats bar (3 glass cards)
            StatsBar(
                macros = uiState.allMacros,
                modifier = Modifier.padding(
                    horizontal = Dimens.Spacing.md,
                    vertical = Dimens.Spacing.xs
                )
            )

            // Search Bar
            SearchBar(
                query = searchQuery,
                onQueryChange = callbacks.onSearchQueryChanged,
                modifier = Modifier.padding(Dimens.Spacing.md)
            )

            // Macro List with Pull to Refresh
            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = callbacks.onRefresh,
                modifier = Modifier.fillMaxSize()
            ) {
                when {
                    uiState.isLoading -> {
                        // Skeleton loading state
                        SkeletonMacroList(
                            modifier = Modifier.padding(Dimens.Spacing.md),
                            count = 5
                        )
                    }

                    uiState.allMacros.isEmpty() -> {
                        EmptyState(
                            onCreateMacro = navigation.onStartFloatingBuilder
                        )
                    }

                    uiState.viewMode == ViewMode.ALL -> {
                        if (uiState.filteredMacros.isEmpty()) {
                            // All macros are imported — switch to grouped view
                            GroupedMacroList(
                                uiState = uiState,
                                onNavigateToBuilder = navigation.onNavigateToBuilder,
                                onShowDeleteDialog = callbacks.onShowDeleteDialog,
                                onShowMoveGroupSheet = callbacks.onShowMoveGroupSheet,
                                onToggleEnabled = callbacks.onToggleEnabled,
                                onRunMacro = callbacks.onRunMacro,
                                onToggleGroupExpanded = callbacks.onToggleGroupExpanded,
                                onShowEditGroupDialog = callbacks.onShowEditGroupDialog,
                                onMoveGroupUp = callbacks.onMoveGroupUp,
                                onMoveGroupDown = callbacks.onMoveGroupDown,
                                onPublishGroup = callbacks.onPublishGroup,
                                onPublishUpdate = callbacks.onPublishUpdate,
                                onViewTemplates = callbacks.onViewTemplates,
                                onRunGroup = callbacks.onRunGroup,
                                onResetPublishState = callbacks.onResetPublishState,
                                onConfigureThreshold = callbacks.onConfigureThreshold,
                                onConfigureExtraDelay = callbacks.onConfigureExtraDelay,
                                onNavigateToGroupDetail = callbacks.onNavigateToGroupDetail,
                                onDeleteImportedGroup = callbacks.onDeleteImportedGroup,
                                onDuplicateMacro = callbacks.onDuplicateMacro
                            )
                        } else {
                            MacroList(
                            macros = uiState.filteredMacros,
                            onMacroClick = { navigation.onNavigateToBuilder(it.id) },
                            onMacroDelete = { callbacks.onShowDeleteDialog(it) },
                            onMacroMoveToGroup = { callbacks.onShowMoveGroupSheet(it) },
                            onToggleEnabled = callbacks.onToggleEnabled,
                            onRunMacro = { callbacks.onRunMacro(it.id) },
                            onDuplicateMacro = callbacks.onDuplicateMacro
                        )
                        }
                    }

                    else -> {
                        GroupedMacroList(
                            uiState = uiState,
                            onNavigateToBuilder = navigation.onNavigateToBuilder,
                            onShowDeleteDialog = callbacks.onShowDeleteDialog,
                            onShowMoveGroupSheet = callbacks.onShowMoveGroupSheet,
                            onToggleEnabled = callbacks.onToggleEnabled,
                            onRunMacro = callbacks.onRunMacro,
                            onToggleGroupExpanded = callbacks.onToggleGroupExpanded,
                            onShowEditGroupDialog = callbacks.onShowEditGroupDialog,
                            onMoveGroupUp = callbacks.onMoveGroupUp,
                            onMoveGroupDown = callbacks.onMoveGroupDown,
                            onPublishGroup = callbacks.onPublishGroup,
                            onPublishUpdate = callbacks.onPublishUpdate,
                            onViewTemplates = callbacks.onViewTemplates,
                            onRunGroup = callbacks.onRunGroup,
                            onResetPublishState = callbacks.onResetPublishState,
                            onConfigureThreshold = callbacks.onConfigureThreshold,
                            onConfigureExtraDelay = callbacks.onConfigureExtraDelay,
                            onNavigateToGroupDetail = callbacks.onNavigateToGroupDetail,
                            onDeleteImportedGroup = callbacks.onDeleteImportedGroup,
                            onDuplicateMacro = callbacks.onDuplicateMacro
                        )
                    }
                }
            }
        }
    }
}
@Composable
private fun GroupedMacroList(
    uiState: MacroListUiState,
    onNavigateToBuilder: (macroId: String?) -> Unit,
    onShowDeleteDialog: (Macro) -> Unit,
    onShowMoveGroupSheet: (Macro) -> Unit,
    onToggleEnabled: (String, Boolean) -> Unit,
    onRunMacro: (String) -> Unit,
    onToggleGroupExpanded: (String) -> Unit,
    onShowEditGroupDialog: (hieu9779.automate.core.domain.model.MacroGroup) -> Unit,
    onMoveGroupUp: (String) -> Unit,
    onMoveGroupDown: (String) -> Unit,
    onPublishGroup: (hieu9779.automate.core.domain.model.MacroGroup) -> Unit,
    onPublishUpdate: (hieu9779.automate.core.domain.model.MacroGroup) -> Unit = {},
    onViewTemplates: (hieu9779.automate.core.domain.model.MacroGroup?) -> Unit = {},
    onRunGroup: (hieu9779.automate.core.domain.model.MacroGroup) -> Unit = {},
    onResetPublishState: (hieu9779.automate.core.domain.model.MacroGroup) -> Unit = {},
    onConfigureThreshold: (hieu9779.automate.core.domain.model.MacroGroup) -> Unit = {},
    onConfigureExtraDelay: (hieu9779.automate.core.domain.model.MacroGroup) -> Unit = {},
    onNavigateToGroupDetail: (sourceGroupId: String) -> Unit = {},
    onDeleteImportedGroup: (hieu9779.automate.core.domain.model.MacroGroup) -> Unit = {},
    onDuplicateMacro: (Macro) -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Dimens.Spacing.md),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Render groups in order
        uiState.groups.forEachIndexed { index, group ->
            val macrosInGroup = uiState.groupedMacros[group.id] ?: emptyList()

            item(key = "group_${group.id}") {
                // Own-published groups (cross-device sync) lookup by published_id;
                // foreign imports lookup by source_group_id. Either may have an update.
                val sourceId = group.sourceGroupId
                val ownPublishedId = group.publishedId
                    ?.takeIf { group.sourceGroupId == null && group.isPublished }
                val updateKey = sourceId ?: ownPublishedId
                val hasUpdate = updateKey != null &&
                    uiState.groupUpdates.containsKey(updateKey)
                GroupSection(
                    group = group,
                    macros = macrosInGroup,
                    isExpanded = uiState.expandedGroupIds.contains(group.id),
                    isFirst = index == 0,
                    isLast = index == uiState.groups.size - 1,
                    hasUpdate = hasUpdate,
                    onToggleExpand = { onToggleGroupExpanded(group.id) },
                    onUpdateClick = if (hasUpdate && updateKey != null) {
                        { onNavigateToGroupDetail(updateKey) }
                    } else null,
                    onEditGroup = if (group.canEdit) {{ onShowEditGroupDialog(group) }} else null,
                    onMoveUp = { onMoveGroupUp(group.id) },
                    onMoveDown = { onMoveGroupDown(group.id) },
                    onPublishGroup = if (group.canEdit) {{ onPublishGroup(group) }} else null,
                    onPublishUpdate = if (group.isPublished == true) {{ onPublishUpdate(group) }} else null,
                    onViewTemplates = { onViewTemplates(group) },
                    onRunGroup = if (group.isImported && group.mainMacroId != null) {{ onRunGroup(group) }} else null,
                    onResetPublishState = if (group.isPublished == true && !group.isImported) {{ onResetPublishState(group) }} else null,
                    onConfigureThreshold = if (group.isImported) {{ onConfigureThreshold(group) }} else null,
                    onConfigureExtraDelay = if (group.isImported) {{ onConfigureExtraDelay(group) }} else null,
                    onDeleteImportedGroup = if (group.isImported) {{ onDeleteImportedGroup(group) }} else null,
                    onMacroClick = { onNavigateToBuilder(it.id) },
                    onMacroDelete = { onShowDeleteDialog(it) },
                    onMacroMoveToGroup = { onShowMoveGroupSheet(it) },
                    onToggleMacroEnabled = onToggleEnabled,
                    onRunMacro = { onRunMacro(it.id) },
                    onDuplicateMacro = onDuplicateMacro
                )
            }
        }

        // Uncategorized macros (null groupId)
        val uncategorizedMacros = uiState.groupedMacros[null] ?: emptyList()
        if (uncategorizedMacros.isNotEmpty()) {
            item(key = "group_uncategorized") {
                GroupSection(
                    group = null,
                    macros = uncategorizedMacros,
                    isExpanded = uiState.expandedGroupIds.contains("uncategorized"),
                    isFirst = uiState.groups.isEmpty(),
                    isLast = true,
                    onToggleExpand = { onToggleGroupExpanded("uncategorized") },
                    onEditGroup = null,
                    onMoveUp = null,
                    onMoveDown = null,
                    onPublishGroup = null,  // Can't publish Uncategorized group
                    onPublishUpdate = null,  // Can't publish update on Uncategorized
                    onViewTemplates = { onViewTemplates(null) },  // View uncategorized templates
                    onRunGroup = null,  // Can't run Uncategorized group
                    onMacroClick = { onNavigateToBuilder(it.id) },
                    onMacroDelete = { onShowDeleteDialog(it) },
                    onMacroMoveToGroup = { onShowMoveGroupSheet(it) },
                    onToggleMacroEnabled = onToggleEnabled,
                    onRunMacro = { onRunMacro(it.id) },
                    onDuplicateMacro = onDuplicateMacro
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MacroListTabletLayout(
    uiState: MacroListUiState,
    searchQuery: String,
    callbacks: MacroListCallbacks,
    navigation: MacroListNavigation,
    columns: Int
) {
    Scaffold(
        topBar = {
            GlassTopBar(
                title = stringResource(R.string.macro_list_title),
                actions = {
                    // Add Group button
                    IconButton(onClick = callbacks.onShowAddGroupDialog) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = "Add Group")
                    }
                    // View mode toggle
                    IconButton(onClick = callbacks.onToggleViewMode) {
                        Icon(
                            imageVector = if (uiState.viewMode == ViewMode.GROUPED)
                                Icons.AutoMirrored.Filled.ViewList else Icons.Default.FolderOpen,
                            contentDescription = "Toggle view mode"
                        )
                    }
                    IconButton(onClick = navigation.onNavigateToHistory) {
                        Icon(Icons.Default.History, contentDescription = stringResource(R.string.macro_history_desc))
                    }
                }
            )
        },
        floatingActionButton = {
            GradientFab(
                onClick = navigation.onStartFloatingBuilder,
                icon = Icons.Default.Add,
                contentDescription = stringResource(R.string.macro_create_new)
            )
        }
    ) { paddingValues ->
        val focusManager = LocalFocusManager.current

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    focusManager.clearFocus()
                }
        ) {
            // Search Bar
            SearchBar(
                query = searchQuery,
                onQueryChange = callbacks.onSearchQueryChanged,
                modifier = Modifier.padding(Dimens.Spacing.md)
            )

            // Macro Grid/List with Pull to Refresh
            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = callbacks.onRefresh,
                modifier = Modifier.fillMaxSize()
            ) {
                when {
                    uiState.isLoading -> {
                        // Skeleton loading state
                        SkeletonMacroList(
                            modifier = Modifier.padding(Dimens.Spacing.md),
                            count = 5
                        )
                    }

                    uiState.filteredMacros.isEmpty() -> {
                        EmptyState(
                            onCreateMacro = navigation.onStartFloatingBuilder
                        )
                    }

                    uiState.viewMode == ViewMode.ALL -> {
                        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                            columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(columns),
                            contentPadding = PaddingValues(Dimens.Spacing.md),
                            horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing.md),
                            verticalArrangement = Arrangement.spacedBy(Dimens.Spacing.md),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(
                                items = uiState.filteredMacros,
                                key = { it.id }
                            ) { macro ->
                                MacroItemCard(
                                    macro = macro,
                                    onClick = { navigation.onNavigateToBuilder(macro.id) },
                                    onDelete = { callbacks.onShowDeleteDialog(macro) },
                                    onMoveToGroup = { callbacks.onShowMoveGroupSheet(macro) },
                                    onToggleEnabled = { enabled -> callbacks.onToggleEnabled(macro.id, enabled) },
                                    onRun = { callbacks.onRunMacro(macro.id) },
                                    onDuplicate = { callbacks.onDuplicateMacro(macro) }
                                )
                            }
                        }
                    }

                    else -> {
                        GroupedMacroList(
                            uiState = uiState,
                            onNavigateToBuilder = navigation.onNavigateToBuilder,
                            onShowDeleteDialog = callbacks.onShowDeleteDialog,
                            onShowMoveGroupSheet = callbacks.onShowMoveGroupSheet,
                            onToggleEnabled = callbacks.onToggleEnabled,
                            onRunMacro = callbacks.onRunMacro,
                            onToggleGroupExpanded = callbacks.onToggleGroupExpanded,
                            onShowEditGroupDialog = callbacks.onShowEditGroupDialog,
                            onMoveGroupUp = callbacks.onMoveGroupUp,
                            onMoveGroupDown = callbacks.onMoveGroupDown,
                            onPublishGroup = callbacks.onPublishGroup,
                            onPublishUpdate = callbacks.onPublishUpdate,
                            onViewTemplates = callbacks.onViewTemplates,
                            onRunGroup = callbacks.onRunGroup,
                            onConfigureThreshold = callbacks.onConfigureThreshold,
                            onConfigureExtraDelay = callbacks.onConfigureExtraDelay,
                            onNavigateToGroupDetail = callbacks.onNavigateToGroupDetail,
                            onDeleteImportedGroup = callbacks.onDeleteImportedGroup,
                            onDuplicateMacro = callbacks.onDuplicateMacro
                        )
                    }
                }
            }
        }
    }
}
